package com.shangin.fractal.render;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.scene.ColoringSettings;
import com.shangin.fractal.scene.FernParameters;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.LSystemParameters;
import com.shangin.fractal.scene.LyapunovParameters;
import com.shangin.fractal.scene.NovaParameters;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;

class FormulaDefinitionTest {

    @ParameterizedTest
    @EnumSource(FractalPreset.class)
    void anOrbitTrapColorsTheSameSet(FractalPreset fractal) {
        for (OrbitTrap trap : OrbitTrap.values()) {
            assertTrue(FormulaDefinition.forPreset(fractal, OrbitTrap.NONE)
                    .drawsSameSetAs(FormulaDefinition.forPreset(fractal, trap)), trap.name());
        }
    }

    @Test
    void constantsAndFractalsDefineDifferentSets() {
        FractalScene julia = scene(FractalPreset.JULIA);
        FractalScene shipJulia = scene(FractalPreset.BURNING_SHIP_JULIA);
        FractalScene nova = scene(FractalPreset.NOVA_CUBIC_V1);
        var constant = new JuliaParameters(-0.4, 0.156);

        assertSameSet(true, julia, julia.withColoring(new ColoringSettings(PalettePreset.FIRE)));
        assertSameSet(false, julia, julia.withActiveJuliaParameters(constant));
        assertSameSet(false, shipJulia, shipJulia.withActiveJuliaParameters(constant));
        assertSameSet(false, julia.withActiveJuliaParameters(constant), shipJulia.withActiveJuliaParameters(constant));
        assertSameSet(false, nova, nova.withNovaParameters(new NovaParameters(1.5)));
        assertSameSet(false, scene(FractalPreset.MANDELBROT), scene(FractalPreset.TRICORN));
        // Parameters of another fractal are kept in the scene but change nothing on screen.
        assertSameSet(true, julia, julia.withNovaParameters(new NovaParameters(1.5)));
        assertSameSet(true, nova, nova.withLyapunovParameters(new LyapunovParameters("BBA", 10, 20)));
        assertSameSet(true, nova, nova.withFernParameters(new FernParameters(10, 20)));
        assertSameSet(true, nova, nova.withLSystemParameters(new LSystemParameters("FF", "", 1, 30, 0)));
    }

    @Test
    void presetsKnowWhetherTheirFormulasMeasureAreas() {
        for (var preset : FractalPreset.values()) {
            assertEquals(preset.createFormula() instanceof com.shangin.fractal.formula.PixelAreaFormula,
                    FormulaDefinition.forPreset(preset, OrbitTrap.NONE).measuresPixelArea(), preset.toString());
        }
    }

    private static void assertSameSet(boolean expected, FractalScene first, FractalScene second) {
        var a = FormulaDefinition.forScene(first);
        var b = FormulaDefinition.forScene(second);
        assertEquals(expected, a.drawsSameSetAs(b));
        assertEquals(expected, b.drawsSameSetAs(a));
    }

    private static FractalScene scene(FractalPreset fractal) {
        return FractalScene.create(fractal, PalettePreset.ICE);
    }
}
