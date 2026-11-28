package com.shangin.fractal.scene;

import java.util.Arrays;
import java.util.List;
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
    /** Power of two dividing every coordinate, so the spline never overflows on finite paths. */
    private final double scale;
    /**
     * A coordinate shared by every point, or NaN. It is returned unchanged, since dividing it by
     * {@link #scale} could lose bits that a constant coordinate keeps exactly.
     */
    private final double constantReal;
    private final double constantImaginary;
    private final double[] controlReal;
    private final double[] controlImaginary;
    private final double[] knots;
    private final double[] travel;

    private JuliaVideoTimeline(JuliaVideo video, BoundaryField field) {
        this.video = video;
        List<JuliaParameters> points = video.path().points();
        int count = points.size();
        scale = normalizingScale(points);
        constantReal = constant(points, true);
        constantImaginary = constant(points, false);
        // Mirrored phantom points at both ends: P(-1) = P(0) + (P(0) - P(1)), P(n) likewise.
        controlReal = new double[count + 2];
        controlImaginary = new double[count + 2];
        for (int index = 0; index < count; index++) {
            controlReal[index + 1] = points.get(index).real() / scale;
            controlImaginary[index + 1] = points.get(index).imaginary() / scale;
        }
        controlReal[0] = controlReal[1] + (controlReal[1] - controlReal[2]);
        controlImaginary[0] = controlImaginary[1] + (controlImaginary[1] - controlImaginary[2]);
        controlReal[count + 1] = controlReal[count] + (controlReal[count] - controlReal[count - 1]);
        controlImaginary[count + 1] = controlImaginary[count] + (controlImaginary[count] - controlImaginary[count - 1]);
        knots = new double[count + 2];
        for (int index = 1; index < knots.length; index++) {
            double chord = StrictMath.hypot(controlReal[index] - controlReal[index - 1],
                    controlImaginary[index] - controlImaginary[index - 1]);
            knots[index] = knots[index - 1] + StrictMath.sqrt(chord);
        }
        requireFiniteCurve();
        travel = travelTable(field);
        if (!Double.isFinite(travel[travel.length - 1]) || travel[travel.length - 1] <= 0) {
            throw new IllegalArgumentException(
                    "The path's points are too far apart or too close together to interpolate");
        }
    }

    private static double constant(List<JuliaParameters> points, boolean real) {
        double first = real ? points.getFirst().real() : points.getFirst().imaginary();
        for (JuliaParameters point : points) {
            if ((real ? point.real() : point.imaginary()) != first) return Double.NaN;
        }
        return first;
    }

    // The original coordinate of a normalized value: the shared value when the axis is constant.
    private double original(double normalized, double constant) {
        return Double.isNaN(constant) ? normalized * scale : constant;
    }

    /**
     * The power of two that brings the largest coordinate below 2, or 1 for paths already that
     * small. Dividing by it is exact except for coordinates far below the path's own size.
     */
    private static double normalizingScale(List<JuliaParameters> points) {
        double largest = 0;
        for (JuliaParameters point : points) {
            largest = Math.max(largest, Math.max(Math.abs(point.real()), Math.abs(point.imaginary())));
        }
        int exponent = Math.getExponent(largest);
        return exponent > 0 ? Math.scalb(1.0, exponent) : 1.0;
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
        return parameterOf(sampleParameter(target));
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

    /** Relative margin over a segment's computed extremum, covering rounding near it. */
    private static final double EXTREMUM_MARGIN = 1e-9;

    /**
     * Rejects a curve that leaves the finite range anywhere, not only at table samples. On each
     * segment every coordinate is a cubic in the local parameter; its extrema lie at the ends or
     * where the derivative, recovered from four evaluations, vanishes.
     */
    private void requireFiniteCurve() {
        int segments = video.path().points().size() - 1;
        if (segments == 1) return; // The bounded interpolation never leaves the segment's ends.
        for (int segment = 0; segment < segments; segment++) {
            double[][] samples = new double[4][];
            for (int node = 0; node < 4; node++) samples[node] = pointAt(segment + node / 3.0);
            for (int axis = 0; axis < 2; axis++) {
                if (!Double.isNaN(axis == 0 ? constantReal : constantImaginary)) continue;
                double largest = Math.max(Math.abs(samples[0][axis]), Math.abs(samples[3][axis]));
                for (double local : stationaryPoints(samples[0][axis], samples[1][axis],
                        samples[2][axis], samples[3][axis])) {
                    largest = Math.max(largest, Math.abs(pointAt(segment + local)[axis]));
                }
                if (!Double.isFinite(largest * (1 + EXTREMUM_MARGIN) * scale)) {
                    throw new IllegalArgumentException("The path leaves the finite Julia parameter range");
                }
            }
        }
    }

    /**
     * Local parameters in (0, 1) where the cubic through values at 0, 1/3, 2/3 and 1 has zero
     * slope. With {@code s = 3u} and forward differences, the slope is zero where
     * {@code d3/2 s² + (d2 - d3) s + (d1 - d2/2 + d3/3) = 0}.
     */
    static double[] stationaryPoints(double v0, double v1, double v2, double v3) {
        double d1 = v1 - v0;
        double d2 = v2 - 2 * v1 + v0;
        double d3 = v3 - 3 * v2 + 3 * v1 - v0;
        double a = d3 / 2;
        double b = d2 - d3;
        double c = d1 - d2 / 2 + d3 / 3;
        double[] roots;
        double discriminant = b * b - 4 * a * c;
        if (a == 0) {
            roots = b == 0 ? new double[0] : new double[] {-c / b};
        } else if (discriminant < 0) {
            roots = new double[0];
        } else {
            // The cancellation-free form, also for a leading coefficient that is nearly zero.
            double q = -(b + Math.copySign(StrictMath.sqrt(discriminant), b)) / 2;
            roots = q == 0 ? new double[] {0} : new double[] {q / a, c / q};
        }
        return java.util.Arrays.stream(roots).map(s -> s / 3)
                .filter(local -> local > 0 && local < 1).toArray();
    }

    private double[] travelTable(BoundaryField field) {
        int segments = video.path().points().size() - 1;
        double[] table = new double[segments * SAMPLES_PER_SEGMENT + 1];
        double previousReal = controlReal[1];
        double previousImaginary = controlImaginary[1];
        JuliaVideoTiming.BoundaryFieldSettings settings = field == null ? null : field.settings();
        for (int sample = 1; sample < table.length; sample++) {
            double[] point = pointAt((double) sample / SAMPLES_PER_SEGMENT);
            if (!Double.isFinite(original(point[0], constantReal))
                    || !Double.isFinite(original(point[1], constantImaginary))) {
                throw new IllegalArgumentException("The path leaves the finite Julia parameter range");
            }
            // Lengths stay in normalized units: timing only uses their ratios.
            double length = StrictMath.hypot(point[0] - previousReal, point[1] - previousImaginary);
            double step = length;
            if (settings != null) {
                // Midpoints are formed in normalized units, where the sum cannot overflow.
                double midReal = original((previousReal + point[0]) / 2, constantReal);
                double midImaginary = original((previousImaginary + point[1]) / 2, constantImaginary);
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

    private JuliaParameters parameterOf(double parameter) {
        double[] normalized = pointAt(parameter);
        double[] point = {original(normalized[0], constantReal), original(normalized[1], constantImaginary)};
        if (!Double.isFinite(point[0]) || !Double.isFinite(point[1])) {
            throw new IllegalArgumentException("The path leaves the finite Julia parameter range");
        }
        return new JuliaParameters(point[0] + 0.0, point[1] + 0.0);
    }

    /**
     * Interpolates from {@code from} toward {@code to}. One rounded difference scaled by the
     * weight keeps the result monotone in the weight, and a weight in [0, 1] stays within the two
     * values. Normalized coordinates are small, so the difference cannot overflow.
     */
    private static double lerp(double from, double to, double weight) {
        if (from == to) return from;
        double value = from + (to - from) * weight;
        if (weight < 0 || weight > 1) return value;
        return Math.clamp(value, Math.min(from, to), Math.max(from, to));
    }

    // Barry-Goldman evaluation of segment floor(parameter) at its local fraction.
    private double[] pointAt(double parameter) {
        int segments = video.path().points().size() - 1;
        int segment = Math.min((int) parameter, segments - 1);
        double local = parameter - segment;
        if (segments == 1) {
            return new double[] {
                    lerp(controlReal[1], controlReal[2], local),
                    lerp(controlImaginary[1], controlImaginary[2], local)};
        }
        int i0 = segment;
        int i1 = segment + 1;
        int i2 = segment + 2;
        int i3 = segment + 3;
        double t0 = knots[i0];
        double t1 = knots[i1];
        double t2 = knots[i2];
        double t3 = knots[i3];
        double t = t1 + (t2 - t1) * local;
        // Normalized weights first, then coordinates, so large coordinates never meet knot
        // differences in a product before the division.
        double w01 = (t - t0) / (t1 - t0);
        double w23 = (t - t2) / (t3 - t2);
        double w02 = (t - t0) / (t2 - t0);
        double w13 = (t - t1) / (t3 - t1);
        double[] result = new double[2];
        for (int axis = 0; axis < 2; axis++) {
            double[] values = axis == 0 ? controlReal : controlImaginary;
            double a1 = lerp(values[i0], values[i1], w01);
            double a2 = lerp(values[i1], values[i2], local);
            double a3 = lerp(values[i2], values[i3], w23);
            double b1 = lerp(a1, a2, w02);
            double b2 = lerp(a2, a3, w13);
            result[axis] = lerp(b1, b2, local);
        }
        return result;
    }
}
