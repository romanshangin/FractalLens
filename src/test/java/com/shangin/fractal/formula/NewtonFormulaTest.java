package com.shangin.fractal.formula;

import com.shangin.fractal.coloring.OrbitTrap;
import org.junit.jupiter.api.Test;

import static com.shangin.fractal.formula.NewtonFormula.Root.*;
import static org.junit.jupiter.api.Assertions.*;

class NewtonFormulaTest {
    private final NewtonFormula formula = new NewtonFormula();

    @Test
    void identifiesEachStartingRootAndChecksTheLastAllowedStep() {
        double height = Math.sqrt(3) / 2;
        assertEquals(UPPER, formula.calculate(-0.5, height, 1).convergence());
        assertEquals(LOWER, formula.calculate(-0.5, -height, 1).convergence());
        var start = formula.calculate(1, 0, 1);
        assertEquals(REAL, start.convergence());
        assertEquals(0, start.iterations());
        var last = formula.calculate(-0.5, 0, 1, OrbitTrap.POINT);
        assertEquals(REAL, last.convergence());
        assertEquals(1, last.iterations());
        assertEquals(0.5, last.orbitTrapDistance());
        assertNotEquals(start.smoothIterations(), last.smoothIterations());
        assertEquals(0, formula.calculate(1 + 5e-9, 0, 2).iterations());
        assertEquals(1, formula.calculate(1 + 2e-8, 0, 2).iterations());
    }

    @Test
    void trappedRootsDoNotEraseTheInitialDistanceOrEarlierCloseVisits() {
        // Starting inside the exclusion disk must still give a usable trap value.
        var cross = formula.calculate(1, 0.125, 30, OrbitTrap.CROSS);
        assertEquals(REAL, cross.convergence());
        assertEquals(0.125, cross.orbitTrapDistance());
        assertEquals(0, formula.calculate(1, 0, 30, OrbitTrap.UNIT_CIRCLE).orbitTrapDistance());

        // 2 -> 17/12 -> inside the disk around 1. Keep the intermediate visit.
        var circle = formula.calculate(2, 0, 30, OrbitTrap.UNIT_CIRCLE);
        assertEquals(5.0 / 12, circle.orbitTrapDistance(), 1e-14);
        assertEquals(1, formula.calculate(2, 0, 30, OrbitTrap.POINT).orbitTrapDistance(), 1e-8);
    }

    @Test
    void rejectsInvalidInputsAndLeavesSingularOrUnresolvedPointsUncolored() {
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(Double.NaN, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(1, Double.POSITIVE_INFINITY, 1));
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(1, 0, 0));
        for (double x : new double[]{0, 1e-160, 1e-149, 2, Double.MAX_VALUE}) {
            var sample = formula.calculate(x, 0, 1);
            assertEquals(NONE, sample.convergence());
            assertFalse(sample.escaped());
            assertEquals(x <= 1e-150 ? 0 : 1, sample.iterations());
            assertTrue(Double.isFinite(sample.zr()));
            assertTrue(Double.isFinite(sample.smoothIterations()));
        }
        assertEquals(REAL, formula.calculate(2, 0, 20).convergence());
    }
}
