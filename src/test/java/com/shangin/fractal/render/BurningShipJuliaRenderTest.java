package com.shangin.fractal.render;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaParameters;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class BurningShipJuliaRenderTest {
    private static final FractalPreset PRESET = FractalPreset.BURNING_SHIP_JULIA;
    private static final FormulaDefinition FORMULA = FormulaDefinition.forPreset(PRESET, OrbitTrap.NONE);

    @Test
    void completeFrameMatchesIndependentDecimalFixture() throws InterruptedException {
        // Iterations of (x² - y² - 0.75, 2|xy| - 1.1) at 0.3 spacing, computed with 80 decimal digits.
        int[][] upperHalf = {
                {0, 1, 2, 3, 2, 1, 1, 1, 2, 3, 2, 1, 0},
                {0, 2, 2, 8, 14, 10, 2, 10, 14, 8, 2, 2, 0},
                {1, 22, 7, 9, 28, 24, 3, 24, 28, 9, 7, 22, 1},
                {1, 32, 12, 8, 35, 13, 35, 13, 35, 8, 12, 32, 1},
                {1, 2, 17, 2, 3, 6, 36, 6, 3, 2, 17, 2, 1}
        };
        var job = new RenderJob(FORMULA, new Viewport("0", "0", "2.4"), 13, 9, 60);
        try (var backend = new DirectDoubleRenderBackend()) {
            var frame = backend.render(RenderFrame.create(job), () -> false, ignored -> {}, null);
            assertTrue(frame.isComplete());
            var data = frame.samplePlane();
            for (int i = 0; i < data.size(); i++) {
                int row = i / 13;
                int expected = upperHalf[Math.min(row, 8 - row)][i % 13];
                assertEquals(expected, data.iterations(i), "Pixel " + i);
                assertEquals(expected < 60, data.escaped(i), "Pixel " + i);
            }
            var scene = FractalScene.create(PRESET, PalettePreset.ICE);
            for (var other : new FormulaDefinition[]{
                    FormulaDefinition.forScene(scene.withActiveJuliaParameters(new JuliaParameters(-0.75, 1.1))),
                    FormulaDefinition.forScene(scene.withFractal(FractalPreset.JULIA, job.viewport())
                            .withJuliaParameters(scene.burningShipJuliaParameters()))}) {
                assertFalse(new FrameReusePlanner().plan(frame,
                        new RenderJob(other, job.viewport(), 13, 9, 60)).reused());
            }
        }
    }

    @Test
    void precisionGateAccountsForTheVanishingDerivativeAtTheOrigin() {
        String scale = "1e-6";
        assertTrue(PRESET.hasSufficientDirectPrecision(new Viewport("0.5", "0.5", scale), 800, 600));
        assertFalse(PRESET.hasSufficientDirectPrecision(new Viewport("0", "0", scale), 800, 600));
        assertFalse(PRESET.supportsDeepZoom());
    }

    @Test
    void cancellationStopsWithinTheFirstRowWithoutPublishingIt() {
        var checks = new AtomicInteger();
        var data = new FractalData(1280, 800, 300);
        var grid = RenderGrid.from(PRESET.defaultViewport(), 1280, 800);
        assertFalse(FORMULA.createDirectCalculator().calculateTile(data, grid, 0, 1280, 0, 800, 300,
                () -> checks.incrementAndGet() == 3, (x, y) -> false, region -> fail("Partial row")));
    }
}
