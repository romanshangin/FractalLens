package com.shangin.fractal.ui;

import com.shangin.fractal.formula.NovaFormula;
import com.shangin.fractal.scene.NovaParameters;

/** Shared texts and input rules for the AppKit and JavaFX Nova parameter editors. */
final class NovaParameterInput {
    static final String TITLE = "Nova Parameters";
    static final String LABEL = "Relaxation";
    static final String FIELD_ID = "nova-relaxation";
    static final String HINT = "Set the relaxation R of the Newton step, from 0.1 to 3.";
    static final String ERROR = "Enter a relaxation from 0.1 to 3.";

    private NovaParameterInput() {}

    static boolean isValid(String draft) {
        try {
            return NovaFormula.isValidRelaxation(Double.parseDouble(draft.trim()));
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    static NovaParameters parse(String draft) {
        return new NovaParameters(Double.parseDouble(draft.trim()));
    }
}
