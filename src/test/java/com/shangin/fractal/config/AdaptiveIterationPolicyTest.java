package com.shangin.fractal.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AdaptiveIterationPolicyTest {
    private final AdaptiveIterationPolicy policy = new AdaptiveIterationPolicy(50);

    @ParameterizedTest
    @CsvSource({"2.4, 300", "1.2, 350", "0.6, 400", "3.0, 300", "0.9, 370"})
    void zoomAddsFiftyIterationsPerDoublingWithoutDroppingBelowBase(double scale, int expected) {
        assertEquals(expected, policy.maxIterations(300, 2.4, scale));
    }

    @Test
    void rejectsNegativeIterationsPerLevel() {
        assertThrows(IllegalArgumentException.class, () -> new AdaptiveIterationPolicy(-1));
    }

    @ParameterizedTest
    @CsvSource({"0, 1, 1", "300, 0, 1", "300, 1, 0", "300, -1, 1", "300, 1, -1"})
    void bothPrecisionModesRejectInvalidInputs(int base, int initial, int current) {
        assertThrows(IllegalArgumentException.class, () -> policy.maxIterations(base, initial, current));
        assertThrows(IllegalArgumentException.class, () ->
                policy.maxIterations(base, BigDecimal.valueOf(initial), BigDecimal.valueOf(current)));
    }

    @Test
    void decimalZoomBelowDoubleRangeStillAddsIterations() {
        // 400 * log2(10) * 50 rounds down to 66438 additional iterations.
        assertEquals(66738, policy.maxIterations(300, BigDecimal.ONE, new BigDecimal("1e-400")));
    }

    @Test
    void decimalZoomSaturatesInsteadOfOverflowingTheIterationLimit() {
        assertEquals(Integer.MAX_VALUE,
                policy.maxIterations(Integer.MAX_VALUE - 1, BigDecimal.ONE, new BigDecimal("0.5")));
    }
}
