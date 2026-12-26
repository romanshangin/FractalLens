package com.shangin.fractal.formula;

import com.shangin.fractal.coloring.OrbitTrap;

import java.util.Objects;

/**
 * Parameter plane of the relaxed Newton map z − R(z³ − 1)/(3z²) + c, with z0 = 1 and the pixel as c.
 * The fixed points move with c, so convergence is a vanishing step rather than a known root.
 */
public final class NovaFormula implements FractalFormula {
    public static final double DEFAULT_RELAXATION = 1.0;
    /** Slower relaxation cannot settle within ordinary iteration limits. */
    public static final double MIN_RELAXATION = 0.1;
    /** At 3 the linear term vanishes and the map becomes 1/z² + c. */
    public static final double MAX_RELAXATION = 3.0;

    private static final double TOLERANCE_SQUARED = 1e-16;
    /** Squared steps below this lose digits to underflow. */
    private static final double SMALLEST_EXACT_SQUARE = 1e-290;
    /** Around z = 1 the step is computed from z − 1. The disk stays away from the pole. */
    private static final double LOCAL_RADIUS_SQUARED = 0.25;

    /** Fraction of the final step at which the step length crossed the tolerance. */
    private record Settled(double fraction) implements Convergence {
        @Override
        public double paletteValue(int steps) {
            return steps - 1 + fraction;
        }
    }

    private final double relaxation;

    public NovaFormula(double relaxation) {
        if (!isValidRelaxation(relaxation)) {
            throw new IllegalArgumentException("Nova relaxation must be between 0.1 and 3");
        }
        this.relaxation = relaxation;
    }

    public static boolean isValidRelaxation(double relaxation) {
        return relaxation >= MIN_RELAXATION && relaxation <= MAX_RELAXATION;
    }

    /** z0 and R are real, so conjugate parameters have conjugate orbits. */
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
            throw new IllegalArgumentException("Nova requires finite coordinates and a positive step limit");
        }
        double third = relaxation / 3.0;
        // Exact subtraction first: the coefficient keeps its relative precision as R approaches 3.
        double linear = (3.0 - relaxation) / 3.0;
        double x = 1.0;
        double y = 0.0;
        // z − 1, kept separately because small offsets are lost once added to 1.
        double offsetX = 0.0;
        double offsetY = 0.0;
        double norm = 1.0;
        double closest = Double.POSITIVE_INFINITY;
        double previousStep = 0.0;
        double previousLength = 0.0;
        int steps = 0;
        // The pole has no image. An orbit that lands on it stays unresolved.
        while (steps < maxIterations && norm > 1e-300) {
            // Square the reciprocal to avoid forming |z|⁴.
            double a = x / norm;
            double b = y / norm;
            double inverseReal = a * a - b * b;
            double inverseImaginary = -2.0 * a * b;
            double dx;
            double dy;
            if (offsetX * offsetX + offsetY * offsetY < LOCAL_RADIUS_SQUARED) {
                // z³ − 1 = w(3 + 3w + w²) with w = z − 1, so a short step keeps its relative precision.
                double p = 1.0 + offsetX + (offsetX * offsetX - offsetY * offsetY) / 3.0;
                double q = offsetY + 2.0 * offsetX * offsetY / 3.0;
                double productReal = offsetX * p - offsetY * q;
                double productImaginary = offsetX * q + offsetY * p;
                dx = real - relaxation * (productReal * inverseReal - productImaginary * inverseImaginary);
                dy = imaginary - relaxation * (productReal * inverseImaginary + productImaginary * inverseReal);
                offsetX += dx;
                offsetY += dy;
                x = 1.0 + offsetX;
                y = offsetY;
            } else {
                // Form the new value directly: next to the pole z is huge, and adding a step to it would lose c.
                double nextX = linear * x + third * inverseReal + real;
                double nextY = linear * y + third * inverseImaginary + imaginary;
                dx = nextX - x;
                dy = nextY - y;
                x = nextX;
                y = nextY;
                offsetX = x - 1.0;
                offsetY = y;
            }
            norm = x * x + y * y;
            steps++;
            if (trap != OrbitTrap.NONE) closest = Math.min(closest, trap.distance(x, y));

            // Relative for large |z|, where neighboring doubles are further apart than the tolerance.
            double scale = Math.max(1.0, norm);
            double step = (dx * dx + dy * dy) / scale;
            // Near c = 0 the first step is only c, even where the fixed point repels (R > 2),
            // so a short step counts only when it does not exceed the one before it.
            boolean shrinking = step <= previousStep;
            if (step < SMALLEST_EXACT_SQUARE) {
                // Squares of steps below about 1e−154 underflow, so compare the lengths themselves.
                double length = Math.hypot(dx, dy) / Math.sqrt(scale);
                shrinking = previousStep >= SMALLEST_EXACT_SQUARE || length <= previousLength;
                previousLength = length;
            }
            if (steps > 1 && step <= TOLERANCE_SQUARED && shrinking) {
                return sample(steps, true, x, y, closest, new Settled(crossing(previousStep, step)));
            }
            previousStep = step;
        }
        return sample(steps, false, x, y, closest, NewtonFormula.Root.NONE);
    }

    /** Log-linear position of the tolerance between two squared steps, continuous across bands. */
    private static double crossing(double previous, double current) {
        if (current == 0.0 || previous <= TOLERANCE_SQUARED) return 0.0;
        double start = Math.log(previous / TOLERANCE_SQUARED);
        double end = Math.log(current / TOLERANCE_SQUARED);
        return start / (start - end);
    }

    private static FractalSample sample(int steps, boolean converged, double x, double y,
                                        double closest, Convergence convergence) {
        return new FractalSample(steps, converged, x, y, 3.0,
                Double.isFinite(closest) ? closest : Double.NaN, convergence);
    }
}
