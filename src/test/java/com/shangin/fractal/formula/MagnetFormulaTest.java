package com.shangin.fractal.formula;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.coloring.SmoothPaletteColoring;
import com.shangin.fractal.coloring.OrbitTrap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MagnetFormulaTest {
    private final MagnetFormula formula = new MagnetFormula();

    @Test
    void slowConvergenceAndNearbyEscapeStayInSeparateBands() {
        var slow = formula.calculate(0.845151, 1.5, 300);
        var escape = formula.calculate(0.85, 1.5, 300);
        assertTrue(slow.iterations() > 16 && Math.hypot(slow.zr() - 1, slow.zi()) <= 1e-8);
        assertTrue(Math.hypot(escape.zr(), escape.zi()) >= 16);
        assertTrue(slow.smoothIterations() < 48);
        assertTrue(escape.smoothIterations() >= 72);
        assertEquals(slow.smoothIterations(), formula.calculate(0.845151, 1.5, 1000).smoothIterations());
        var ice = new SmoothPaletteColoring(PalettePreset.ICE.palette());
        int first = ice.color(slow.iterations(), slow.smoothIterations(), true, 300);
        int second = ice.color(escape.iterations(), escape.smoothIterations(), true, 300);
        int contrast = 0;
        for (int shift : new int[]{0, 8, 16}) {
            contrast = Math.max(contrast, Math.abs(((first >> shift) & 255) - ((second >> shift) & 255)));
        }
        assertTrue(contrast > 3, "Default ICE must separate this boundary pair");
    }

    @Test
    void distinguishesConvergenceEscapeAndFixedZeroOnTheLastStep() {
        var one = formula.calculate(1.5, 0, 1, OrbitTrap.POINT);
        assertTrue(one.escaped());
        assertEquals(1, one.zr());
        assertEquals(1, one.orbitTrapDistance());
        assertEquals(0, one.smoothIterations());

        var far = formula.calculate(2.25, 0, 1);
        assertTrue(far.escaped());
        assertEquals(25, far.zr());
        double time = Math.log(16) / Math.log(25);
        assertEquals(72 + 48 * time / (time + 12), far.smoothIterations(), 1e-14);

        var zero = formula.calculate(1, 0, 40);
        assertFalse(zero.escaped());
        assertEquals(40, zero.iterations());
        assertEquals(0, zero.zr());
    }

    @Test
    void poleStopsBeforeDivisionButNearbyPixelsEscape() {
        for (double c : new double[]{2, Math.nextDown(2.0), Math.nextUp(2.0)}) {
            var pole = formula.calculate(c, 0, 30, OrbitTrap.CROSS);
            assertFalse(pole.escaped());
            assertEquals(0, pole.iterations());
            assertTrue(Double.isNaN(pole.orbitTrapDistance()));
        }
        var near = formula.calculate(2, 1e-14, 30);
        assertTrue(near.escaped());
        assertEquals(1, near.iterations());
        assertTrue(Double.isFinite(near.smoothIterations()));
    }

    @Test
    void conjugateOrbitsKeepTheSameTrapAndColor() {
        for (OrbitTrap trap : OrbitTrap.values()) {
            var upper = formula.calculate(2.25, 0.75, 30, trap);
            var lower = formula.calculate(2.25, -0.75, 30, trap);
            assertEquals(15, upper.iterations());
            assertEquals(upper.zr(), lower.zr());
            assertEquals(upper.zi(), -lower.zi());
            assertEquals(upper.smoothIterations(), lower.smoothIterations());
            assertEquals(upper.orbitTrapDistance(), lower.orbitTrapDistance());
        }
    }

    @Test
    void largeFiniteParametersApproachOneAndInvalidInputsFail() {
        var sample = formula.calculate(Double.MAX_VALUE, Double.MAX_VALUE, 1);
        assertTrue(sample.escaped());
        assertEquals(1, sample.zr());
        assertTrue(Double.isFinite(sample.smoothIterations()));
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(Double.NaN, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(0, Double.NEGATIVE_INFINITY, 1));
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(0, 0, 0));
    }
}
