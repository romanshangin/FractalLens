package com.shangin.fractal.formula;

/** Places a colored sample that did not escape, such as a converged orbit, in the smooth-value plane shared with escaping orbits. */
public interface Convergence {
    double paletteValue(int steps);
}
