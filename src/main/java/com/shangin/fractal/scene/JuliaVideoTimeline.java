package com.shangin.fractal.scene;

import java.util.Arrays;
import java.util.Objects;

/**
 * Deterministic frame index → Julia constant mapping of a {@link JuliaVideo}, shared by preview
 * and export. Building it renders nothing; boundary slowdown only reads a boundary field that
 * the caller computed from the job's {@link JuliaVideoTiming.BoundaryFieldSettings}.
 *
 * <p>The path is a centripetal Catmull-Rom spline; two points give a straight segment, evaluated
 * as a weighted sum of its ends. It is sampled at {@value #SAMPLES_PER_SEGMENT}
 * points per segment to build a cumulative travel-time table: path length, divided by the
 * boundary speed for boundary slowdown. Frame {@code i} of {@code N} reaches the eased fraction
 * {@code ease(i / (N - 1))} of the total travel time; the table is inverted by linear
 * interpolation between samples. Coordinates are divided by a power of two that brings them
 * below 2 before any spline or length arithmetic, so a curve that stays finite is timed
 * without overflow. Only {@code +}, {@code -}, {@code *}, {@code /}, power-of-two scaling and
 * {@link StrictMath} are used, so the same job gives the same constants on every platform once
 * the boundary field agrees.
 */
public final class JuliaVideoTimeline {
    /**
     * Identifies this algorithm (spline, sampling, easing, slowdown) in job manifests; change it
     * whenever any frame's constant could change.
     */
    public static final String ALGORITHM = "centripetal-catmull-rom/arc-length-256/ease-0.15/v1";
    static final int SAMPLES_PER_SEGMENT = 256;
    /** Fraction of the motion time spent accelerating at the start, and braking at the end. */
    static final double EASE_FRACTION = 0.15;

    /** A Mandelbrot boundary distance field computed for a job. */
    public interface BoundaryField {
        /** The settings this field was computed with. */
        JuliaVideoTiming.BoundaryFieldSettings settings();

        /**
         * Distance of {@code (real, imaginary)} from the Mandelbrot set's boundary in field grid
         * pixels, between 0 and the settings' range.
         */
        double pixels(double real, double imaginary);
    }

    private final JuliaVideo video;
    private final JuliaVideoSpline spline;
    private final double[] travel;

    private JuliaVideoTimeline(JuliaVideo video, BoundaryField field) {
        this.video = video;
        spline = new JuliaVideoSpline(video.path());
        travel = travelTable(field);
        if (!Double.isFinite(travel[travel.length - 1]) || travel[travel.length - 1] <= 0) {
            throw new IllegalArgumentException(
                    "The path's points are too far apart or too close together to interpolate");
        }
    }

    /**
     * Builds the timeline of a {@link JuliaVideoTiming.Mode#UNIFORM} video.
     *
     * @throws IllegalArgumentException if the video uses boundary slowdown, or the path's
     *                                  curve leaves the finite binary64 range
     */
    public static JuliaVideoTimeline of(JuliaVideo video) {
        return of(video, null);
    }

    /**
     * Builds the timeline of {@code video}. Boundary slowdown needs the field computed from the
     * job's own settings, never another field such as the explorer's thumbnail.
     *
     * @param field the job's boundary field for boundary slowdown, otherwise {@code null}
     * @throws IllegalArgumentException if the field is missing, unexpected or computed with
     *                                  other settings, or the curve leaves the finite range
     */
    public static JuliaVideoTimeline of(JuliaVideo video, BoundaryField field) {
        Objects.requireNonNull(video, "Video must not be null");
        JuliaVideoTiming timing = video.timing();
        if (timing.mode() == JuliaVideoTiming.Mode.BOUNDARY_SLOWDOWN) {
            if (field == null) throw new IllegalArgumentException("Boundary slowdown needs the job's boundary field");
            if (!timing.boundaryField().equals(field.settings())) {
                throw new IllegalArgumentException("The boundary field was computed with other settings");
            }
        } else if (field != null) {
            throw new IllegalArgumentException("Uniform timing takes no boundary field");
        }
        return new JuliaVideoTimeline(video, field);
    }

    public JuliaVideo video() {
        return video;
    }

    public int frameCount() {
        return video.frameCount();
    }

    /** The Julia constant of {@code frame}; the first and last frames give the path's end points exactly. */
    public JuliaParameters parameterAt(int frame) {
        int frames = frameCount();
        Objects.checkIndex(frame, frames);
        if (frame == 0) return video.path().first();
        if (frame == frames - 1) return video.path().last();
        double target = ease((double) frame / (frames - 1)) * travel[travel.length - 1];
        return spline.parameterOf(sampleParameter(target));
    }

    /** The base scene with the Julia constant of {@code frame}. */
    public FractalScene sceneAt(int frame) {
        return video.sceneFor(parameterAt(frame));
    }

    /**
     * Fraction of the travel time reached at {@code progress} of the motion: the speed rises
     * smoothly (smoothstep) over the first {@link #EASE_FRACTION}, stays constant, and falls
     * symmetrically over the last.
     */
    static double ease(double progress) {
        double ramp = EASE_FRACTION;
        double cruise = 1 - ramp;
        if (progress <= 0) return 0;
        if (progress >= 1) return 1;
        if (progress < ramp) return ramp * accelerated(progress / ramp) / cruise;
        if (progress > cruise) return 1 - ramp * accelerated((1 - progress) / ramp) / cruise;
        return (ramp / 2 + (progress - ramp)) / cruise;
    }

    // Integral of smoothstep from 0 to x; reaches 1/2 at x = 1.
    private static double accelerated(double x) {
        return x * x * x - x * x * x * x / 2;
    }

    private double[] travelTable(BoundaryField field) {
        int segments = video.path().points().size() - 1;
        double[] table = new double[segments * SAMPLES_PER_SEGMENT + 1];
        double previousReal = spline.firstReal();
        double previousImaginary = spline.firstImaginary();
        JuliaVideoTiming.BoundaryFieldSettings settings = field == null ? null : field.settings();
        for (int sample = 1; sample < table.length; sample++) {
            double[] point = spline.pointAt((double) sample / SAMPLES_PER_SEGMENT);
            if (!Double.isFinite(spline.originalReal(point[0]))
                    || !Double.isFinite(spline.originalImaginary(point[1]))) {
                throw new IllegalArgumentException("The path leaves the finite Julia parameter range");
            }
            // Lengths stay in normalized units: timing only uses their ratios.
            double length = StrictMath.hypot(point[0] - previousReal, point[1] - previousImaginary);
            double step = length;
            if (settings != null) {
                // Midpoints are formed in normalized units, where the sum cannot overflow.
                double midReal = spline.originalReal((previousReal + point[0]) / 2);
                double midImaginary = spline.originalImaginary((previousImaginary + point[1]) / 2);
                step = length / speed(settings, field.pixels(midReal, midImaginary));
            }
            table[sample] = table[sample - 1] + step;
            previousReal = point[0];
            previousImaginary = point[1];
        }
        return table;
    }

    /** Relative speed for a boundary distance: proportional within the range, never below the minimum. */
    static double speed(JuliaVideoTiming.BoundaryFieldSettings settings, double pixels) {
        if (Double.isNaN(pixels)) throw new IllegalArgumentException("The boundary field returned NaN");
        double proportional = pixels / settings.range();
        return Math.min(1, Math.max(settings.minimumSpeed(), proportional));
    }

    // Global sample parameter (segment index plus local fraction) where the travel time reaches target.
    private double sampleParameter(double target) {
        int found = Arrays.binarySearch(travel, target);
        if (found >= 0) return (double) found / SAMPLES_PER_SEGMENT;
        int upper = -found - 1;
        if (upper >= travel.length) return travel.length - 1;
        int lower = upper - 1;
        double span = travel[upper] - travel[lower];
        double fraction = span > 0 ? (target - travel[lower]) / span : 0;
        return (lower + fraction) / SAMPLES_PER_SEGMENT;
    }
}
