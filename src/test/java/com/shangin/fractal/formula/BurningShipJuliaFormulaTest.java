package com.shangin.fractal.formula;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.render.FormulaDefinition;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.FractalSceneJson;
import com.shangin.fractal.scene.JuliaParameters;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BurningShipJuliaFormulaTest {
    @Test
    void foldsMixedSignsAndDetectsEscapeOnTheLastStep() {
        var formula = new BurningShipJuliaFormula(0.5, -0.25);
        // (-1, 0.5) -> (1.25, 0.75) -> (1.5, 1.625)
        var expected = new FractalSample(2, true, 1.5, 1.625);
        assertEquals(expected, formula.calculate(-1, 0.5, 2));
        assertEquals(expected, formula.calculate(1, -0.5, 2));
        assertEquals(0.75, formula.calculate(-1, 0.5, 2, OrbitTrap.CROSS).orbitTrapDistance());
        assertEquals(0, formula.calculate(3, 0, 2).iterations());
    }

    @Test
    void largeConstantKeepsFixedPointOutsideRadiusTwo() {
        assertEquals(new FractalSample(20, false, 3, 0),
                new BurningShipJuliaFormula(-6, 0).calculate(3, 0, 20));
        assertThrows(IllegalArgumentException.class, () -> new BurningShipJuliaFormula(Double.NaN, 0));
    }

    @Test
    void finiteConstantCanCancelASquareAboveTheBinary64Range() {
        var formula = new BurningShipJuliaFormula(-0x1.ep1023, -0x1p1023);
        assertEquals(new FractalSample(1, false, 0, 0), formula.calculate(0x1p512, 0x1p510, 1));
    }

    @Test
    void hugeConstantsKeepFiniteSmoothValuesAndPaletteColors() {
        var sample = new BurningShipJuliaFormula(1e200, 0).calculate(0, 0, 10);
        assertEquals(1, sample.iterations());
        assertEquals(2 - Math.log(200 * Math.log(10)) / Math.log(2), sample.smoothIterations(), 1e-12);
        var coloring = new com.shangin.fractal.scene.ColoringSettings(PalettePreset.ICE).createStrategy();
        assertNotEquals(coloring.color(1, Double.NEGATIVE_INFINITY, true, 10),
                coloring.color(1, sample.smoothIterations(), true, 10));
        var limit = new BurningShipJuliaFormula(-Double.MAX_VALUE, -Double.MAX_VALUE).calculate(0, 0, 10);
        assertTrue(limit.escaped());
        assertTrue(Double.isFinite(limit.smoothIterations()));
        assertTrue(Double.isFinite(new FractalSample(1, true,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY).smoothIterations()));
    }

    @Test
    void sceneKeepsBothConstantsAndKeysOnlyTheActiveFormula() {
        var initial = FractalScene.create(FractalPreset.BURNING_SHIP_JULIA, PalettePreset.ICE);
        var edited = initial.withActiveJuliaParameters(new JuliaParameters(0.5, -0.25));
        var julia = edited.withFractal(FractalPreset.JULIA, edited.viewport());
        assertEquals(initial.juliaParameters(), julia.activeJuliaParameters());
        String json = FractalSceneJson.write(edited);
        assertEquals(edited, FractalSceneJson.read(json));
        // The active constant is never guessed.
        assertThrows(IllegalArgumentException.class,
                () -> FractalSceneJson.read(json.replace("burningShipJuliaParameters", "other")));
        assertEquals(edited, FractalSceneJson.read(FractalSceneJson.write(julia))
                .withFractal(initial.fractal(), initial.viewport()));
        assertFalse(FractalSceneJson.write(initial.withFractal(FractalPreset.JULIA, initial.viewport()))
                .contains("burningShip"));
        assertEquals(FormulaDefinition.forPreset(initial.fractal(), OrbitTrap.NONE), FormulaDefinition.forScene(initial));
        assertNotEquals(FormulaDefinition.forScene(initial), FormulaDefinition.forScene(edited));
        assertNotEquals(FormulaDefinition.forScene(edited), FormulaDefinition.forScene(julia));
    }
}
