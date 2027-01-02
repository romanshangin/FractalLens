package com.shangin.fractal.scene;

import com.shangin.fractal.formula.LSystemFormula;

/**
 * Immutable texts, number of replacements and angles in degrees of an L-system, edited as part
 * of a reproducible scene. The rules have the form {@code F=F+G,G=F-G}.
 */
public record LSystemParameters(String axiom, String rules, int generations, double turnAngle, double startAngle) {
    public static final LSystemParameters DEFAULT = new LSystemParameters(LSystemFormula.DEFAULT_AXIOM,
            LSystemFormula.DEFAULT_RULES, LSystemFormula.DEFAULT_GENERATIONS,
            LSystemFormula.DEFAULT_TURN_ANGLE, LSystemFormula.DEFAULT_START_ANGLE);

    public LSystemParameters {
        // Negative zero would be unequal to the zero it is saved as.
        startAngle += 0.0;
        // The formula owns the accepted values.
        new LSystemFormula(axiom, rules, generations, turnAngle, startAngle);
    }

    /** Drawn lines, counted without building the figure. */
    public int lines() {
        return LSystemFormula.lines(axiom, rules, generations);
    }

    public LSystemFormula createFormula() {
        return new LSystemFormula(axiom, rules, generations, turnAngle, startAngle);
    }
}
