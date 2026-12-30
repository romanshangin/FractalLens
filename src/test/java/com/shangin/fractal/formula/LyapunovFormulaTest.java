package com.shangin.fractal.formula;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LyapunovFormulaTest {
    private static final double TOLERANCE = 1e-12;

    private static LyapunovFormula formula(String sequence, int warmup, int measured) {
        return new LyapunovFormula(sequence, warmup, measured);
    }

    private static double value(double exponent) {
        return 120 * -2 * exponent / (1 - 2 * exponent);
    }

    @Test
    void equalRatesGiveTheKnownExponentsOfTheLogisticMap() {
        var formula = formula("AB", 2000, 400);
        // Fixed point 1 − 1/r with multiplier 2 − r.
        assertEquals(Math.log(0.5), formula.exponent(2.5, 2.5), TOLERANCE);
        // Two-cycle with multiplier 4 + 2r − r².
        assertEquals(Math.log(0.16) / 2, formula.exponent(3.2, 3.2), TOLERANCE);
        // 1/2 → 1 → 0, a repelling fixed point.
        assertEquals(Math.log(4), formula.exponent(4, 4), TOLERANCE);
        // The rates r and 2 − r are conjugate.
        assertEquals(Math.log(0.5), formula.exponent(-0.5, -0.5), TOLERANCE);
        assertTrue(formula.exponent(3.9, 3.9) > 0.4);
    }

    @Test
    void symbolsFollowTheSequenceAndSurplusStepsCompleteIt() {
        // The orbit settles on 0, where the multipliers are the rates themselves.
        double expected = (2 * Math.log(0.25) + Math.log(0.5)) / 3;
        for (int warmup : new int[] {1000, 1001, 1002}) {
            for (int measured : new int[] {1, 3, 4, 100}) {
                assertEquals(expected, formula("BBA", warmup, measured).exponent(0.5, 0.25), TOLERANCE);
            }
        }
        assertEquals(1006, formula("BBA", 1000, 4).calculate(0.5, 0.25, 1).iterations());
        assertNotEquals(formula("BBA", 200, 300).exponent(3.1, 3.7), formula("BBA", 200, 300).exponent(3.7, 3.1));
    }

    @Test
    void stableOrbitsAreColoredByTheirExponentAndChaosIsInterior() {
        var formula = formula("AB", 2000, 400);
        var stable = formula.calculate(2.5, 2.5, 300);
        assertTrue(stable.escaped());
        assertEquals(2400, stable.iterations());
        assertEquals(value(Math.log(0.5)), stable.smoothIterations(), 1e-9);
        // The start is the superstable fixed point of r = 2.
        var superstable = formula.calculate(2, 2, 300);
        assertTrue(superstable.escaped());
        assertEquals(120, superstable.smoothIterations());
        assertEquals(120, formula.calculate(3, 0, 300).smoothIterations());
        assertFalse(formula.calculate(4, 4, 300).escaped());
        // The iteration limit of the caller does not change the sample.
        assertEquals(stable, formula.calculate(2.5, 2.5, 7));
    }

    @Test
    void neutralOrbitsAreNotStable() {
        // 1/2 → 1 → 0 for a = 4, then the multipliers 4 and 1/4 cancel.
        assertEquals(0, formula("AB", 200, 400).exponent(4, 0.25), TOLERANCE);
        assertFalse(formula("AB", 200, 400).calculate(4, 0.25, 300).escaped());
    }

    @Test
    void unboundedOrbitsAreInteriorAndExtremeRatesStayFinite() {
        var formula = formula("AB", 200, 400);
        double[][] unbounded = {{4.5, 3.5}, {-3, -3}, {1e200, 1e200}, {Double.MAX_VALUE, -Double.MAX_VALUE}};
        for (double[] rates : unbounded) {
            assertTrue(Double.isNaN(formula.exponent(rates[0], rates[1])), rates[0] + ", " + rates[1]);
            assertFalse(formula.calculate(rates[0], rates[1], 300).escaped());
        }
        // The product of the multipliers leaves the binary64 range many times over.
        assertEquals(Math.log(1e-30), formula("AB", 10, 10_000).exponent(1e-30, 1e-30), 1e-9);
    }

    @Test
    void singleMultipliersNearTheBinary64LimitsKeepTheExponentFinite() {
        // The orbit settles on 0, where the multipliers are the rates themselves.
        double[][] extreme = {{1e-90, 1e-250}, {1e-310, 1e-310}, {1e-250, 1e210}, {Double.MIN_VALUE, 1e-300}};
        for (double[] rates : extreme) {
            double expected = (Math.log(rates[0]) + Math.log(rates[1])) / 2;
            assertEquals(expected, formula("AB", 200, 400).exponent(rates[0], rates[1]), 1e-9,
                    rates[0] + ", " + rates[1]);
        }
        // One step from 1/2 leaves 1 − 2x = 2⁻⁵³. Its product with the next rate is below the smallest double.
        double a = Math.nextDown(2.0);
        double expected = (Math.log(1e-310) - 53 * Math.log(2) + Math.log(a)) / 2;
        assertEquals(expected, formula("AB", 1, 2).exponent(a, 1e-310), 1e-9);
    }

    @Test
    void rejectsInvalidParametersAndCoordinates() {
        for (String sequence : new String[] {"", "A", "AA", "BB", "ab", "ABC", "A B", "AB".repeat(17)}) {
            assertThrows(IllegalArgumentException.class, () -> formula(sequence, 1, 1), sequence);
        }
        for (int count : new int[] {-1, 0, 10_001}) {
            assertThrows(IllegalArgumentException.class, () -> formula("AB", count, 1));
            assertThrows(IllegalArgumentException.class, () -> formula("AB", 1, count));
        }
        var longest = formula("AB".repeat(16), 10_000, 10_000);
        assertEquals(20_016, longest.calculate(3, 3, 1).iterations());
        assertThrows(IllegalArgumentException.class, () -> longest.calculate(Double.NaN, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> longest.calculate(0, Double.POSITIVE_INFINITY, 1));
        assertThrows(IllegalArgumentException.class, () -> longest.calculate(3, 3, 0));
    }
}
