package com.shangin.fractal.scene;

import java.util.Arrays;
import java.util.List;

/** The spatial curve shared by the path editor and the frame timeline. */
final class JuliaVideoSpline {
    private final int segments;
    private final List<JuliaVideoPath.Segment> motion;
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

    JuliaVideoSpline(JuliaVideoPath path) {
        List<JuliaParameters> points = path.points();
        int count = points.size();
        segments = path.segments();
        motion = path.motion();
        scale = normalizingScale(points);
        constantReal = constant(points, true);
        constantImaginary = constant(points, false);
        controlReal = new double[segments + 3];
        controlImaginary = new double[segments + 3];
        // Periodic controls wrap both sides of the seam: last, first, ..., last, first, second.
        for (int index = 0; index < controlReal.length; index++) {
            if (!path.periodicSpline() && (index == 0 || index == count + 1)) continue;
            JuliaParameters point = points.get(Math.floorMod(index - 1, count));
            controlReal[index] = point.real() / scale;
            controlImaginary[index] = point.imaginary() / scale;
        }
        if (!path.periodicSpline()) {
            for (double[] axis : List.of(controlReal, controlImaginary)) {
                axis[0] = axis[1] + (axis[1] - axis[2]);
                axis[count + 1] = axis[count] + (axis[count] - axis[count - 1]);
            }
        }
        knots = new double[controlReal.length];
        for (int index = 1; index < knots.length; index++) {
            double chord = StrictMath.hypot(controlReal[index] - controlReal[index - 1],
                    controlImaginary[index] - controlImaginary[index - 1]);
            knots[index] = knots[index - 1] + StrictMath.sqrt(chord);
        }
        requireFiniteCurve();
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

    /** Relative margin over a segment's computed extremum, covering rounding near it. */
    private static final double EXTREMUM_MARGIN = 1e-9;

    /**
     * Rejects a curve that leaves the finite range anywhere, not only at table samples. On each
     * segment every coordinate is a cubic in the local parameter; its extrema lie at the ends or
     * where the derivative, recovered from four evaluations, vanishes.
     */
    private void requireFiniteCurve() {
        if (segments == 1) return; // The bounded interpolation never leaves the segment's ends.
        for (int segment = 0; segment < segments; segment++) {
            if (motion.get(segment).linear()) continue;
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
        return Arrays.stream(roots).map(s -> s / 3)
                .filter(local -> local > 0 && local < 1).toArray();
    }

    JuliaParameters parameterOf(double parameter) {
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
    double[] pointAt(double parameter) {
        int segment = Math.min((int) parameter, segments - 1);
        double local = parameter - segment;
        if (segments == 1 || motion.get(segment).linear()) {
            return new double[] {
                    lerp(controlReal[segment + 1], controlReal[segment + 2], local),
                    lerp(controlImaginary[segment + 1], controlImaginary[segment + 2], local)};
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

    double firstReal() {
        return controlReal[1];
    }

    double firstImaginary() {
        return controlImaginary[1];
    }

    double originalReal(double normalized) {
        return original(normalized, constantReal);
    }

    double originalImaginary(double normalized) {
        return original(normalized, constantImaginary);
    }
}
