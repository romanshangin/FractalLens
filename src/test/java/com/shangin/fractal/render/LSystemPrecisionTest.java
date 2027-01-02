package com.shangin.fractal.render;

import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.formula.LSystemFormula;
import com.shangin.fractal.math.Viewport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Rounding must not move a line to another pixel at any zoom that navigation allows. */
class LSystemPrecisionTest {
    private static final FractalPreset PRESET = FractalPreset.L_SYSTEM_V1;
    private static final int SIZE = 201;

    /** The closest view around the origin that the preset accepts at this size. */
    private static Viewport closest() {
        double accepted = 2.2, rejected = 1e-300;
        while (rejected < accepted * (1 - 1e-6)) {
            double middle = Math.sqrt(accepted) * Math.sqrt(rejected);
            if (PRESET.hasSufficientDirectPrecision(view(middle), SIZE, SIZE)) accepted = middle;
            else rejected = middle;
        }
        return view(accepted);
    }

    private static Viewport view(double scale) {
        return new Viewport("0", "0", Double.toString(scale));
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 20, 490})
    void equivalentStraightLinesPassThroughTheCenterAtTheZoomLimit(int length) {
        String steps = "F".repeat(length);
        var grid = RenderGrid.from(closest(), SIZE, SIZE);
        for (double angle : new double[] {24.7, 0.1, 33.3, 71.9}) {
            for (var formula : List.of(new LSystemFormula("A", "A=+" + steps, 1, angle, 0),
                    new LSystemFormula("A", "A=" + steps, 1, 90, angle),
                    new LSystemFormula("+A", "A=" + steps, 1, angle, 0))) {
                assertCenter(formula, grid, angle + " degrees, " + length);
            }
        }
    }

    /** Every generation adds a rotation, and the last system has more than a million steps. */
    @Test
    void nestedRotationsKeepStraightLinesOnTheCenterAtTheZoomLimit() {
        var grid = RenderGrid.from(closest(), SIZE, SIZE);
        for (double angle : new double[] {24.7, 0.1, 33.3, 71.9}) {
            assertCenter(new LSystemFormula("F".repeat(99), "F=+F-", 50, angle, 0), grid, angle + " degrees, 50 levels");
            assertCenter(new LSystemFormula("FF", "F=+FF-", 19, angle, 0), grid, angle + " degrees, 2^20 steps");
        }
    }

    private static void assertCenter(LSystemFormula formula, RenderGrid grid, String message) {
        var calculator = new FractalCalculator(formula);
        assertTrue(calculator.calculateSample(grid, SIZE / 2, SIZE / 2, 0, 0, 1).escaped(), message);
    }

    @Test
    void theZoomLimitShowsMuchLessThanTheShortestStep() {
        // The longest figure is a straight line of all allowed steps, each this long in the plane.
        double step = 2.0 / LSystemFormula.MAX_STEPS;
        assertTrue(closest().scaleExact().doubleValue() < step / 100);
    }
}
