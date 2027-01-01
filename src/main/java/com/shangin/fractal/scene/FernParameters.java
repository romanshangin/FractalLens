package com.shangin.fractal.scene;

import com.shangin.fractal.formula.BarnsleyFernFormula;

/** Immutable size and seed of the Barnsley fern's point cloud, edited as part of a reproducible scene. */
public record FernParameters(long points, int seed) {
    public static final FernParameters DEFAULT =
            new FernParameters(BarnsleyFernFormula.DEFAULT_POINTS, BarnsleyFernFormula.DEFAULT_SEED);

    public FernParameters {
        // The formula owns the accepted ranges.
        new BarnsleyFernFormula(points, seed);
    }

    public BarnsleyFernFormula createFormula() {
        return new BarnsleyFernFormula(points, seed);
    }
}
