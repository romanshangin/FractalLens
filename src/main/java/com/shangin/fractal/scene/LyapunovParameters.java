package com.shangin.fractal.scene;

import com.shangin.fractal.formula.LyapunovFormula;

/**
 * Immutable symbol sequence and step counts of the Lyapunov plane, edited as part of a
 * reproducible scene. They replace the scene's iteration settings for that fractal.
 */
public record LyapunovParameters(String sequence, int warmupIterations, int measuredIterations) {
    public static final LyapunovParameters DEFAULT = new LyapunovParameters(LyapunovFormula.DEFAULT_SEQUENCE,
            LyapunovFormula.DEFAULT_WARMUP_ITERATIONS, LyapunovFormula.DEFAULT_MEASURED_ITERATIONS);

    public LyapunovParameters {
        // The formula owns the accepted ranges.
        new LyapunovFormula(sequence, warmupIterations, measuredIterations);
    }

    public LyapunovFormula createFormula() {
        return new LyapunovFormula(sequence, warmupIterations, measuredIterations);
    }

    public int totalIterations() {
        return LyapunovFormula.totalIterations(sequence, warmupIterations, measuredIterations);
    }
}
