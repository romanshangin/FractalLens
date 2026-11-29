package com.shangin.fractal.scene;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Keyframe points of a Julia parameter video: the Julia constant {@code c} passes through each
 * point in order. Consecutive coincident points are merged, so every stored point differs from
 * its neighbors, and signed zero is stored as {@code +0.0}. Points may lie anywhere in the finite
 * binary64 range, including outside the Mandelbrot map.
 */
public record JuliaVideoPath(List<JuliaParameters> points, JuliaPathInterpolation interpolation) {
    /** Most keyframe points one path may hold. */
    public static final int MAX_POINTS = 1_024;

    public JuliaVideoPath {
        Objects.requireNonNull(points, "Points must not be null");
        Objects.requireNonNull(interpolation, "Interpolation must not be null");
        if (points.size() > MAX_POINTS) {
            throw new IllegalArgumentException("A path holds at most " + MAX_POINTS + " points");
        }
        List<JuliaParameters> merged = new ArrayList<>(points.size());
        for (JuliaParameters point : points) {
            Objects.requireNonNull(point, "Points must not contain null");
            // Signed zero is normalized so the manifest's decimal text reads back the same point.
            JuliaParameters normalized = new JuliaParameters(point.real() + 0.0, point.imaginary() + 0.0);
            if (merged.isEmpty() || !coincident(merged.getLast(), normalized)) merged.add(normalized);
        }
        if (merged.size() < 2) {
            throw new IllegalArgumentException("A path needs at least two distinct points");
        }
        points = List.copyOf(merged);
    }

    /** A centripetal Catmull-Rom path through {@code points}. */
    public JuliaVideoPath(List<JuliaParameters> points) {
        this(points, JuliaPathInterpolation.CENTRIPETAL_CATMULL_ROM);
    }

    /** Samples every spline segment for drawing, independently of the video's timing. */
    public List<JuliaParameters> outline() {
        var spline = new JuliaVideoSpline(this);
        int samplesPerSegment = 32;
        int lastSample = (points.size() - 1) * samplesPerSegment;
        var outline = new ArrayList<JuliaParameters>(lastSample + 1);
        outline.add(first());
        for (int sample = 1; sample < lastSample; sample++) {
            outline.add(sample % samplesPerSegment == 0 ? points.get(sample / samplesPerSegment)
                    : spline.parameterOf((double) sample / samplesPerSegment));
        }
        outline.add(last());
        return List.copyOf(outline);
    }

    public JuliaParameters first() {
        return points.getFirst();
    }

    public JuliaParameters last() {
        return points.getLast();
    }

    // Numeric comparison: +0.0 and -0.0 are the same Julia constant.
    private static boolean coincident(JuliaParameters a, JuliaParameters b) {
        return a.real() == b.real() && a.imaginary() == b.imaginary();
    }
}
