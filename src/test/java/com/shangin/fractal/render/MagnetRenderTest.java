package com.shangin.fractal.render;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.FractalSceneJson;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class MagnetRenderTest {
    private static final FractalPreset PRESET = FractalPreset.MAGNET_I_V1;
    private static final FractalScene SCENE = FractalScene.create(PRESET, PalettePreset.ICE);

    @Test
    void restoredFrameMatchesIndependentDecimalOrbits() throws InterruptedException {
        // Direct z recurrence with 80 decimal digits, step 0.25. Negative counts denote escape,
        // positive counts convergence, 60 unresolved and 0 the pole.
        int[][] expected = {
                {9, -11, 60, 60, 60, 60, 60, 12, 60, 60, 10, -12, 16},
                {10, 60, 60, 60, 60, 60, 60, 60, 60, -12, -6, 15, -13},
                {9, 60, 60, 60, 60, 60, 60, 60, 9, 12, -4, -3, -4},
                {9, -16, 60, 60, 60, 60, 60, 60, 34, -5, -1, -2, -3},
                {9, 11, 60, 60, 60, 60, 60, 8, 1, -2, 0, -1, -2}
        };
        var original = SCENE.withViewport(new Viewport("1", "0", "2"));
        var scene = FractalSceneJson.read(FractalSceneJson.write(original));
        assertEquals(original, scene);
        var job = new RenderJob(FormulaDefinition.forScene(scene), scene.viewport(), 13, 9, 60);
        try (var backend = new DirectDoubleRenderBackend()) {
            var frame = backend.render(RenderFrame.create(job), () -> false, ignored -> {}, null);
            assertTrue(frame.isComplete());
            var data = frame.samplePlane();
            for (int i = 0; i < data.size(); i++) {
                int row = i / 13;
                int n = expected[Math.min(row, 8 - row)][i % 13];
                assertEquals(Math.abs(n), data.iterations(i), "Pixel " + i);
                assertEquals(n != 0 && n != 60, data.escaped(i), "Pixel " + i);
                if (data.escaped(i)) {
                    double value = data.smoothIterations(i) - (n < 0 ? 72 : 0);
                    int steps = Math.abs(n);
                    assertTrue(value >= 48.0 * (steps - 1) / (steps + 11)
                            && value <= 48.0 * steps / (steps + 12), "Pixel " + i);
                }
            }
        }
    }

    @Test
    void nearZeroTheFirstDenominatorLimitsPrecision() {
        assertTrue(PRESET.hasSufficientDirectPrecision(new Viewport("0", "0", "1e-11"), 800, 600));
        assertFalse(PRESET.hasSufficientDirectPrecision(new Viewport("0", "0", "1e-12"), 800, 600));
        assertFalse(PRESET.supportsDeepZoom());
    }

    @Test
    void cancellationDoesNotPublishAPartialRow() {
        var checks = new AtomicInteger();
        var data = new FractalData(1280, 800, 300);
        var grid = RenderGrid.from(PRESET.defaultViewport(), 1280, 800);
        assertFalse(FormulaDefinition.forScene(SCENE).createDirectCalculator().calculateTile(
                data, grid, 0, 1280, 0, 800, 300,
                () -> checks.incrementAndGet() == 3, (x, y) -> false, region -> fail("Partial row")));
    }
}
