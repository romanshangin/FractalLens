package com.shangin.fractal.ui;

import com.shangin.fractal.formula.LyapunovFormula;
import com.shangin.fractal.scene.LyapunovParameters;

import java.util.List;
import java.util.Locale;

/** Texts and input rules of the Lyapunov parameter editor. */
final class LyapunovParameterInput {
    static final List<String> FIELD_IDS = List.of("lyapunov-sequence", "lyapunov-warmup", "lyapunov-measured");
    static final String ERROR = "Enter 2 to 32 letters A and B, using both, and whole counts from 1 to 10000.";
    static final TextParameterForm<LyapunovParameters> FORM = new TextParameterForm<>("Lyapunov Parameters",
            "The sequence alternates the horizontal rate A and the vertical rate B. "
                    + "Measured iterations are rounded up to whole sequences. "
                    + "These counts replace the iteration limit in Settings.",
            List.of("Sequence", "Warm-up iterations", "Measured iterations"), FIELD_IDS, ERROR,
            LyapunovParameters.DEFAULT, LyapunovParameterInput::drafts, LyapunovParameterInput::invalidField,
            LyapunovParameterInput::parse, 0);

    private LyapunovParameterInput() {}

    static List<String> drafts(LyapunovParameters parameters) {
        return List.of(parameters.sequence(), Integer.toString(parameters.warmupIterations()),
                Integer.toString(parameters.measuredIterations()));
    }

    static int invalidField(List<String> drafts) {
        if (drafts.size() != FIELD_IDS.size()) return 1;
        if (!LyapunovFormula.isValidSequence(sequence(drafts))) return 1;
        for (int i = 1; i <= 2; i++) {
            try {
                if (!LyapunovFormula.isValidIterationCount(Integer.parseInt(drafts.get(i).trim()))) return i + 1;
            } catch (NumberFormatException invalid) {
                return i + 1;
            }
        }
        return 0;
    }

    static LyapunovParameters parse(List<String> drafts) {
        return new LyapunovParameters(sequence(drafts), Integer.parseInt(drafts.get(1).trim()),
                Integer.parseInt(drafts.get(2).trim()));
    }

    private static String sequence(List<String> drafts) {
        return drafts.getFirst().trim().toUpperCase(Locale.ROOT);
    }
}
