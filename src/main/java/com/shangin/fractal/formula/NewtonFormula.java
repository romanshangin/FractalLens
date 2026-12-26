package com.shangin.fractal.formula;

import com.shangin.fractal.coloring.OrbitTrap;

import java.util.Objects;

/** Newton iteration for z³ − 1 with the pixel as z0. Conjugation exchanges two basins. */
public final class NewtonFormula implements FractalFormula {
    private static final double ROOT_HEIGHT = Math.sqrt(3.0) / 2.0;
    private static final double TOLERANCE_SQUARED = 1e-16;

    /** Ignore the final quadratic approach to roots that lie on the selected trap. */
    public static final double TRAP_ROOT_RADIUS = 0.25;

    public enum Root implements Convergence {
        NONE(0), REAL(4), UPPER(48), LOWER(92);

        private final int bandStart;

        Root(int bandStart) {
            this.bandStart = bandStart;
        }

        // Disjoint bands in the shared smooth-value plane, independent of the iteration cap.
        @Override
        public double paletteValue(int steps) {
            return bandStart + 36.0 * steps / (steps + 8.0);
        }
    }

    @Override
    public FractalSample calculate(double real, double imaginary, int maxIterations) {
        return calculate(real, imaginary, maxIterations, OrbitTrap.NONE);
    }

    @Override
    public FractalSample calculate(double real, double imaginary, int maxIterations, OrbitTrap trap) {
        Objects.requireNonNull(trap);
        if (!Double.isFinite(real) || !Double.isFinite(imaginary) || maxIterations <= 0) {
            throw new IllegalArgumentException("Newton requires finite coordinates and a positive step limit");
        }
        double x = real;
        double y = imaginary;
        double closest = Double.POSITIVE_INFINITY;
        int steps = 0;
        while (true) {
            if (trap != OrbitTrap.NONE && (steps == 0 || !nearTrappedRoot(x, y, trap))) {
                closest = Math.min(closest, trap.distance(x, y));
            }
            Root root = identify(x, y, TOLERANCE_SQUARED);
            double norm = x * x + y * y;
            if (root != Root.NONE || steps == maxIterations || norm <= 1e-300) {
                return new FractalSample(steps, root != Root.NONE, x, y, 3.0,
                        Double.isFinite(closest) ? closest : Double.NaN, root);
            }

            // (2z + 1/z²) / 3. Square the reciprocal to avoid forming |z|⁴.
            // For overflowing norms its correction is negligible at binary64 precision.
            double a = x / norm;
            double b = y / norm;
            x = (2.0 / 3.0) * x + (a * a - b * b) / 3.0;
            y = (2.0 / 3.0) * y - (2.0 / 3.0) * a * b;
            steps++;
        }
    }

    private static boolean nearTrappedRoot(double x, double y, OrbitTrap trap) {
        if (trap == OrbitTrap.POINT) return false;
        Root nearby = identify(x, y, TRAP_ROOT_RADIUS * TRAP_ROOT_RADIUS);
        return trap == OrbitTrap.CROSS ? nearby == Root.REAL : nearby != Root.NONE;
    }

    private static Root identify(double x, double y, double radiusSquared) {
        double dx = x - 1.0;
        if (dx * dx + y * y <= radiusSquared) return Root.REAL;
        dx = x + 0.5;
        double dy = Math.abs(y) - ROOT_HEIGHT;
        if (dx * dx + dy * dy <= radiusSquared) {
            return y > 0 ? Root.UPPER : Root.LOWER;
        }
        return Root.NONE;
    }
}
