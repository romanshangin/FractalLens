package com.shangin.fractal.formula;

import com.shangin.fractal.coloring.OrbitTrap;

/** Dynamical plane of the component-wise folded quadratic map, in mathematical coordinates. */
public final class BurningShipJuliaFormula implements FractalFormula {
    public static final double DEFAULT_REAL = -0.75;
    public static final double DEFAULT_IMAGINARY = -1.1;

    private final double cReal;
    private final double cImaginary;
    private final double escapeRadius;

    public BurningShipJuliaFormula(double cReal, double cImaginary) {
        if (!Double.isFinite(cReal) || !Double.isFinite(cImaginary)) {
            throw new IllegalArgumentException("Burning Ship Julia parameters must be finite");
        }
        this.cReal = cReal;
        this.cImaginary = cImaginary;
        // Folding preserves modulus. Outside R, |z|^2 - |c| > |z|.
        // Halving first keeps the norm representable for all finite components.
        double halfNorm = Math.hypot(cReal * 0.5, cImaginary * 0.5);
        escapeRadius = halfNorm <= 1 ? 2 : 1 + Math.sqrt(halfNorm) * Math.sqrt(2);
    }

    @Override
    public FractalSample calculate(double real, double imaginary, int maxIterations) {
        return calculate(real, imaginary, maxIterations, OrbitTrap.NONE);
    }

    @Override
    public FractalSample calculate(double real, double imaginary, int maxIterations, OrbitTrap trap) {
        double zr = real;
        double zi = imaginary;
        double distance = Double.POSITIVE_INFINITY;
        int iterations = 0;
        while (true) {
            boolean escaped = escapeRadius == 2 ? zr * zr + zi * zi > 4 : Math.hypot(zr, zi) > escapeRadius;
            if (escaped || iterations >= maxIterations) {
                return MandelbrotFormula.trappedSample(iterations, escaped, zr, zi, 2, distance);
            }
            if (escapeRadius > 0x1p510 && Math.max(Math.abs(zr), Math.abs(zi)) > 0x1p510) {
                // Form z² + c in quarter units so finite cancellations survive intermediate overflow.
                double halfReal = zr * 0.5;
                double halfImaginary = zi * 0.5;
                zr = 4 * (halfReal * halfReal - halfImaginary * halfImaginary + 0.25 * cReal);
                zi = 4 * (2 * Math.abs(halfReal) * Math.abs(halfImaginary) + 0.25 * cImaginary);
            } else {
                double nextReal = zr * zr - zi * zi + cReal;
                zi = 2 * Math.abs(zr) * Math.abs(zi) + cImaginary;
                zr = nextReal;
            }
            if (trap != OrbitTrap.NONE) distance = Math.min(distance, trap.distance(zr, zi));
            iterations++;
        }
    }
}
