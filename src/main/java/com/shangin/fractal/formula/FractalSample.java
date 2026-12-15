package com.shangin.fractal.formula;

/** The escaped mask selects palette pixels, including resolved Newton basins. */
public record FractalSample(
        int iterations,
        boolean escaped,
        double zr,
        double zi,
        double smoothingPower,
        double orbitTrapDistance,
        NewtonFormula.Root root)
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
        java.util.Objects.requireNonNull(root);
        if (root != NewtonFormula.Root.NONE && !escaped) {
            throw new IllegalArgumentException("A resolved basin requires a colored sample");
        }
        if (!Double.isFinite(smoothingPower) || smoothingPower <= 1.0) {
            throw new IllegalArgumentException("Smoothing power must be finite and greater than 1");
        }
        if (Double.isInfinite(orbitTrapDistance) || orbitTrapDistance < 0.0) {
            throw new IllegalArgumentException("Orbit-trap distance must be non-negative or unavailable");
        }
    }

    public double smoothIterations() {
        if (root != NewtonFormula.Root.NONE) {
            return root.paletteValue(iterations);
        }
        if (!escaped) {
            return iterations;
        }
        double modulus = Math.sqrt(zr * zr + zi * zi);

        return iterations + 1.0
                - Math.log(Math.log(modulus)) / Math.log(smoothingPower);
    }
}
