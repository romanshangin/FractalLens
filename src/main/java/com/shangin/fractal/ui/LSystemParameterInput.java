package com.shangin.fractal.ui;

import com.shangin.fractal.formula.LSystemFormula;
import com.shangin.fractal.scene.LSystemParameters;

import java.math.BigDecimal;
import java.util.List;

/** Texts and input rules of the L-system parameter editor. */
final class LSystemParameterInput {
    static final List<String> FIELD_IDS = List.of(
            "l-system-axiom", "l-system-rules", "l-system-generations", "l-system-turn", "l-system-start");
    static final String ERROR = "Use letters, + and -, and paired [ ], with rules such as F=F+G, G=F-G. "
            + "Enter 0 to 50 generations that draw at least one line and up to 2 million steps, with no more than "
            + "thousands of lines in one place, a turn angle up to 180 and a start angle below 360 degrees.";
    static final TextParameterForm<LSystemParameters> FORM = new TextParameterForm<>("L-system Parameters",
            "Each generation replaces the letters by their rules. F and G draw a line, f moves without drawing, "
                    + "+ and - turn left and right, and [ ] makes a branch. Other letters only take part in the rules.",
            List.of("Axiom", "Rules", "Generations", "Turn angle (°)", "Start angle (°)"), FIELD_IDS, ERROR,
            LSystemParameters.DEFAULT, LSystemParameterInput::drafts, LSystemParameterInput::invalidField,
            LSystemParameterInput::parse, 3);

    private LSystemParameterInput() {}

    static List<String> drafts(LSystemParameters parameters) {
        return List.of(parameters.axiom(), parameters.rules().replace(",", ", "),
                Integer.toString(parameters.generations()),
                angle(parameters.turnAngle()), angle(parameters.startAngle()));
    }

    private static String angle(double degrees) {
        String text = Double.toString(degrees);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }

    /** Everything except lines that crowd in one place, which only {@link #parse} finds. */
    static int invalidField(List<String> drafts) {
        if (drafts.size() != FIELD_IDS.size()) return 1;
        if (!LSystemFormula.isValidAxiom(symbols(drafts.get(0)))) return 1;
        if (!LSystemFormula.isValidRules(symbols(drafts.get(1)))) return 2;
        try {
            if (!LSystemFormula.isValidGenerations(Integer.parseInt(drafts.get(2).trim()))) return 3;
        } catch (NumberFormatException invalid) {
            return 3;
        }
        try {
            if (!LSystemFormula.isValidTurnAngle(degrees(drafts.get(3)))) return 4;
        } catch (NumberFormatException invalid) {
            return 4;
        }
        try {
            if (!LSystemFormula.isValidStartAngle(degrees(drafts.get(4)))) return 5;
        } catch (NumberFormatException invalid) {
            return 5;
        }
        // Each value is valid alone. The generations decide whether the path is empty or too long.
        return LSystemFormula.isValidLength(symbols(drafts.get(0)), symbols(drafts.get(1)),
                Integer.parseInt(drafts.get(2).trim())) ? 0 : 3;
    }

    /** Builds the figure, which can take longer than a display frame, to reject a path with too many lines in one place. */
    static LSystemParameters parse(List<String> drafts) {
        return new LSystemParameters(symbols(drafts.get(0)), symbols(drafts.get(1)),
                Integer.parseInt(drafts.get(2).trim()), degrees(drafts.get(3)), degrees(drafts.get(4)));
    }

    private static double degrees(String draft) {
        return new BigDecimal(draft.trim()).doubleValue();
    }

    /** Spaces have no meaning in an axiom or a rule. */
    private static String symbols(String text) {
        return text.replaceAll("\\s", "");
    }
}
