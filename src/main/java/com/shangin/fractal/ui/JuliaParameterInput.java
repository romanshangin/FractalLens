package com.shangin.fractal.ui;

import com.shangin.fractal.scene.JuliaParameters;

/** Shared input rules for the AppKit and JavaFX Julia parameter editors. */
final class JuliaParameterInput {
    private JuliaParameterInput() {}

    static boolean isFiniteComponent(String draft) {
        try {
            return Double.isFinite(parseComponent(draft));
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    static JuliaParameters parse(String real, String imaginary) {
        return new JuliaParameters(parseComponent(real), parseComponent(imaginary));
    }

    private static double parseComponent(String draft) {
        return Double.parseDouble(draft.trim());
    }
}
