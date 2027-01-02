package com.shangin.fractal.ui;

import com.shangin.fractal.formula.BarnsleyFernFormula;
import com.shangin.fractal.scene.FernParameters;

import java.math.BigDecimal;
import java.util.List;

/** Texts and input rules of the Barnsley fern parameter editor. */
final class FernParameterInput {
    static final List<String> FIELD_IDS = List.of("fern-points", "fern-seed");
    static final String ERROR = "Enter a whole number of points from 1 to 1e15 and a whole seed from 0 to 2147483647.";
    static final TextParameterForm<FernParameters> FORM = new TextParameterForm<>("Barnsley Fern Parameters",
            "More points keep the fern solid at a higher zoom. The seed selects another random cloud, "
                    + "which shows when few points are visible.",
            List.of("Points", "Seed"), FIELD_IDS, ERROR, FernParameters.DEFAULT,
            FernParameterInput::drafts, FernParameterInput::invalidField, FernParameterInput::parse, 0);

    private FernParameterInput() {}

    static List<String> drafts(FernParameters parameters) {
        return List.of(points(parameters.points()), Integer.toString(parameters.seed()));
    }

    /** Six or more trailing zeros become an exponent, as in {@code 25e11}. */
    private static String points(long points) {
        BigDecimal stripped = BigDecimal.valueOf(points).stripTrailingZeros();
        return stripped.scale() <= -6 ? stripped.unscaledValue() + "e" + -stripped.scale() : Long.toString(points);
    }

    static int invalidField(List<String> drafts) {
        if (drafts.size() != FIELD_IDS.size()) return 1;
        try {
            if (!BarnsleyFernFormula.isValidPointCount(points(drafts))) return 1;
        } catch (ArithmeticException | NumberFormatException invalid) {
            return 1;
        }
        try {
            return BarnsleyFernFormula.isValidSeed(seed(drafts)) ? 0 : 2;
        } catch (NumberFormatException invalid) {
            return 2;
        }
    }

    static FernParameters parse(List<String> drafts) {
        return new FernParameters(points(drafts), seed(drafts));
    }

    private static long points(List<String> drafts) {
        return new BigDecimal(drafts.getFirst().trim()).longValueExact();
    }

    private static int seed(List<String> drafts) {
        return Integer.parseInt(drafts.get(1).trim());
    }
}
