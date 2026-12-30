package com.shangin.fractal.ui;

import com.shangin.fractal.formula.LyapunovFormula;
import com.shangin.fractal.scene.LyapunovParameters;

import java.util.List;
import java.util.Locale;

/** Shared texts and input rules for the AppKit and JavaFX Lyapunov parameter editors. */
final class LyapunovParameterInput {
    static final String TITLE = "Lyapunov Parameters";
    static final List<String> LABELS = List.of("Sequence", "Warm-up iterations", "Measured iterations");
    static final List<String> FIELD_IDS = List.of("lyapunov-sequence", "lyapunov-warmup", "lyapunov-measured");
    static final String HINT = "The sequence alternates the horizontal rate A and the vertical rate B. "
            + "Measured iterations are rounded up to whole sequences. "
            + "These counts replace the iteration limit in Settings.";
    static final String ERROR = "Enter 2 to 32 letters A and B, using both, and whole counts from 1 to 10000.";

    private LyapunovParameterInput() {}

    /** Drafts in the order of {@link #LABELS}. */
    static List<String> drafts(LyapunovParameters parameters) {
        return List.of(parameters.sequence(), Integer.toString(parameters.warmupIterations()),
                Integer.toString(parameters.measuredIterations()));
    }

    /**
     * Returns zero for valid drafts, otherwise the one-based index of the first invalid one.
     * Another number of drafts means that text pasted into a native field held the separator
     * of the packed drafts. Its field is unknown, so the first one is reported.
     */
    static int invalidField(List<String> drafts) {
        if (drafts.size() != LABELS.size()) return 1;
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
