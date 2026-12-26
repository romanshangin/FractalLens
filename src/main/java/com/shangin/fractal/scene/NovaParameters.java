package com.shangin.fractal.scene;

import com.shangin.fractal.formula.NovaFormula;

/** Immutable relaxation of the Nova map, edited as part of a reproducible scene. */
public record NovaParameters(double relaxation) {
    public static final NovaParameters DEFAULT = new NovaParameters(NovaFormula.DEFAULT_RELAXATION);

    public NovaParameters {
        if (!NovaFormula.isValidRelaxation(relaxation)) {
            throw new IllegalArgumentException("Nova relaxation must be between 0.1 and 3");
        }
    }
}
