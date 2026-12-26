package com.shangin.fractal.formula;

/** The escaped mask selects palette pixels, including converged orbits. */
public record FractalSample(
        int iterations,
        boolean escaped,
        double zr,
        double zi,
        double smoothingPower,
        double orbitTrapDistance,
        Convergence convergence)
{
    public FractalSample(int iterations, boolean escaped, double zr, double zi,
                         double smoothingPower, double orbitTrapDistance) {
        this(iterations, escaped, zr, zi, smoothingPower, orbitTrapDistance, NewtonFormula.Root.NONE);
    }

    public FractalSample(int iterations, boolean escaped, double zr, double zi) {
        this(iterations, escaped, zr, zi, 2.0, Double.NaN);
    }

    public FractalSample(
            int iterations, boolean escaped, double zr, double zi, double smoothingPower
    ) {
        this(iterations, escaped, zr, zi, smoothingPower, Double.NaN);
    }

    public FractalSample {
        java.util.Objects.requireNonNull(convergence);
        if (convergence != NewtonFormula.Root.NONE && !escaped) {
            throw new IllegalArgumentException("A converged orbit requires a colored sample");
        }
        if (!Double.isFinite(smoothingPower) || smoothingPower <= 1.0) {
            throw new IllegalArgumentException("Smoothing power must be finite and greater than 1");
        }
        if (Double.isInfinite(orbitTrapDistance) || orbitTrapDistance < 0.0) {
            throw new IllegalArgumentException("Orbit-trap distance must be non-negative or unavailable");
        }
    }

    public double smoothIterations() {
        if (convergence != NewtonFormula.Root.NONE) {
            return convergence.paletteValue(iterations);
        }
        if (!escaped) {
            return iterations;
        }
        double squaredModulus = zr * zr + zi * zi;
        double logModulus = Double.isInfinite(squaredModulus)
                ? logLargeModulus() : Math.log(Math.sqrt(squaredModulus));

        return iterations + 1.0
                - Math.log(logModulus) / Math.log(smoothingPower);
    }

    /** Finite even when the squared modulus, or the orbit itself, leaves the binary64 range. */
    private double logLargeModulus() {
        double real = Math.min(Math.abs(zr), Double.MAX_VALUE);
        double imaginary = Math.min(Math.abs(zi), Double.MAX_VALUE);
        return Math.log(Math.hypot(real * 0.5, imaginary * 0.5)) + Math.log(2.0);
    }
}
