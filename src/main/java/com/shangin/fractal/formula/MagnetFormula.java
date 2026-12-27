package com.shangin.fractal.formula;

import com.shangin.fractal.coloring.OrbitTrap;

import java.util.Objects;

/** Magnet Type I parameter plane, z₀ = 0, z ← ((z² + c − 1)/(2z + c − 2))². */
public final class MagnetFormula implements FractalFormula {
    private static final double TOLERANCE_SQUARED = 1e-16;
    private static final double POLE_THRESHOLD = 4 * Math.ulp(2.0);
    private static final int ESCAPE_OFFSET = 72;

    private record Crossing(double fraction, int offset) implements Convergence {
        @Override
        public double paletteValue(int steps) {
            // Keep fractional steps monotone inside disjoint bands regardless of the iteration cap.
            double time = steps - 1 + fraction;
            return offset + 48 * time / (time + 12);
        }
    }

    @Override
    public boolean hasConjugateSymmetry() {
        return true;
    }

    @Override
    public FractalSample calculate(double real, double imaginary, int maxIterations) {
        return calculate(real, imaginary, maxIterations, OrbitTrap.NONE);
    }

    @Override
    public FractalSample calculate(double real, double imaginary, int maxIterations, OrbitTrap trap) {
        Objects.requireNonNull(trap);
        if (!Double.isFinite(real) || !Double.isFinite(imaginary) || maxIterations <= 0) {
            throw new IllegalArgumentException("Magnet requires finite coordinates and a positive step limit");
        }
        double radius = Math.max(16, 2 * Math.hypot(real, imaginary) + 4);
        double escapeSquared = radius * radius;
        // Work in w = z − 1 so convergence does not require subtracting nearly equal values.
        double x = -1;
        double y = 0;
        double distance = 1;
        double norm = 0;
        double closest = Double.NaN;
        int steps = 0;
        while (steps < maxIterations) {
            double a = 2 * x + real;
            double b = 2 * y + imaginary;
            double scale = Math.max(Math.abs(a), Math.abs(b));
            if (scale < POLE_THRESHOLD) break;

            // Divide w² by 2w + c. Normalize very large denominators before squaring.
            double u = x * x - y * y;
            double v = 2 * x * y;
            if (scale > 1e150) {
                a /= scale;
                b /= scale;
                u /= scale;
                v /= scale;
            }
            double divisor = a * a + b * b;
            double p = (u * a + v * b) / divisor;
            double q = (v * a - u * b) / divisor;
            // z' = (1 + p + iq)²
            x = p * (2 + p) - q * q;
            y = 2 * (1 + p) * q;
            steps++;
            if (trap != OrbitTrap.NONE) {
                double d = trap.distance(1 + x, y);
                closest = steps == 1 ? d : Math.min(closest, d);
            }

            double previousDistance = distance;
            double previousNorm = norm;
            distance = x * x + y * y;
            norm = (1 + x) * (1 + x) + y * y;
            if (distance <= TOLERANCE_SQUARED) {
                return new FractalSample(steps, true, 1 + x, y, 2, closest,
                        new Crossing(crossing(previousDistance, TOLERANCE_SQUARED, distance), 0));
            }
            if (norm >= escapeSquared) {
                return new FractalSample(steps, true, 1 + x, y, 2, closest,
                        new Crossing(crossing(Math.max(1, previousNorm), escapeSquared, norm), ESCAPE_OFFSET));
            }
        }
        return new FractalSample(steps, false, 1 + x, y, 2, closest);
    }

    private static double crossing(double before, double threshold, double after) {
        return Math.log(threshold / before) / Math.log(after / before);
    }
}
