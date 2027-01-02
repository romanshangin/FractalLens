package com.shangin.fractal.render;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.formula.LSystemFormula;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.scene.ColoringSettings;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.FractalSceneJson;
import com.shangin.fractal.scene.LSystemParameters;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class LSystemRenderTest {
    private static final FractalPreset PRESET = FractalPreset.L_SYSTEM_V1;
    private static final FractalScene SCENE = FractalScene.create(PRESET, PalettePreset.ICE);
    private static final LSystemParameters PLANT =
            new LSystemParameters("X", "X=F+[[X]-X]-F[-FX]+X,F=FF", 6, 25.7, 65);
    private static final LSystemParameters SNOWFLAKE = new LSystemParameters("F--F--F", "F=F+F--F+F", 5, 60, 0);

    @Test
    void restoredFramesShowTheLinesOfTheirOwnPixels() throws InterruptedException {
        try (var backend = new DirectDoubleRenderBackend()) {
            for (String scale : new String[] {"2.2", "0.3"}) {
                var scene = FractalSceneJson.read(FractalSceneJson.write(
                        SCENE.withLSystemParameters(PLANT).withViewport(new Viewport("-0.4", "0.1", scale))));
                var frame = render(backend, RenderFrame.create(job(scene, 97, 61)));
                var grid = frame.renderGrid();
                var formula = PLANT.createFormula();
                int colored = 0;
                for (int i = 0; i < 97 * 61; i++) {
                    int x = i % 97, y = i / 97;
                    var expected = formula.calculateArea(grid.leftEdgeAt(x, 0), grid.leftEdgeAt(x + 1, 0),
                            grid.topEdgeAt(y + 1, 0), grid.topEdgeAt(y, 0),
                            grid.realStep(), grid.imaginaryStep(), 1);
                    assertEquals(expected.escaped(), frame.samplePlane().escaped(i), "Pixel " + i);
                    if (!expected.escaped()) continue;
                    assertEquals(expected.smoothIterations(), frame.samplePlane().smoothIterations(i), 1e-4);
                    colored++;
                }
                assertTrue(colored > 300, "Colored pixels: " + colored);
            }
        }
    }

    @Test
    void pannedAndResizedFramesMatchFreshOnes() throws InterruptedException {
        try (var backend = new DirectDoubleRenderBackend()) {
            for (var parameters : List.of(LSystemParameters.DEFAULT, PLANT, SNOWFLAKE)) {
                for (String scale : new String[] {"2.2", "0.05"}) {
                    var scene = SCENE.withLSystemParameters(parameters);
                    var view = new Viewport("0", "0", scale);
                    int width = 161, height = 120;
                    var frame = render(backend, RenderFrame.create(job(scene.withViewport(view), width, height)));
                    for (int[] step : new int[][] {{-1, 0, 161, 120}, {7, -5, 161, 120}, {0, 0, 151, 108},
                            {-60, 45, 151, 108}, {0, 0, 181, 134}, {0, 0, 181, 134}}) {
                        view = view.shiftedByPixels(step[0], step[1], width, height);
                        view = view.withSameSpacing(height, step[3], view.imaginaryUnitsPerPixelExact(height)
                                .multiply(BigDecimal.valueOf(step[3] - 1), view.mathContext()));
                        width = step[2];
                        height = step[3];
                        var job = job(scene.withViewport(view), width, height);
                        var plan = new FrameReusePlanner().plan(frame, job);
                        assertTrue(plan.reused(), parameters + ", " + scale + ", step " + java.util.Arrays.toString(step));
                        frame = plan.frame().isComplete() ? plan.frame() : render(backend, plan.frame());
                        var fresh = render(backend, RenderFrame.create(job)).samplePlane();
                        for (int i = 0; i < fresh.size(); i++) {
                            assertEquals(fresh.escaped(i), frame.samplePlane().escaped(i), "Pixel " + i);
                            assertEquals(fresh.smoothIterations(i), frame.samplePlane().smoothIterations(i));
                        }
                    }
                }
            }
        }
    }

    /** Loaded scenes can have any scale that the direct backend accepts. */
    @Test
    void extremeScalesRender() throws InterruptedException {
        try (var backend = new DirectDoubleRenderBackend()) {
            for (String scale : new String[] {"1e270", "1e305", "1.5e308"}) {
                var frame = render(backend, RenderFrame.create(
                        job(SCENE.withViewport(new Viewport("0", "0", scale)), 100, 75)));
                int colored = 0;
                for (int i = 0; i < 100 * 75; i++) if (frame.samplePlane().escaped(i)) colored++;
                // A figure smaller than a quarter of a pixel is one point.
                assertEquals(1, colored, scale);
            }
            var closest = new Viewport("0.5", "0.25", "3e-9");
            assertTrue(PRESET.hasSufficientDirectPrecision(closest, 300, 200));
            assertTrue(backend.supports(job(SCENE.withViewport(closest), 300, 200)));
            assertFalse(PRESET.hasSufficientDirectPrecision(new Viewport("0", "0", "2.8e-9"), 300, 200));
        }
    }

    @Test
    void theIterationLimitIsFixedAndEveryParameterSeparatesCachedFrames() {
        var home = PRESET.defaultViewport().scaleExact();
        assertEquals(1, SCENE.maxIterations(home, home));
        assertEquals(1, SCENE.maxIterations(home, new BigDecimal("1e-9")));
        var changes = List.of(LSystemParameters.DEFAULT, new LSystemParameters("F", "F=F+G,G=F-G", 19, 90, 0),
                new LSystemParameters("F", "F=F+G,G=F-G", 20, 89, 0),
                new LSystemParameters("F", "F=F+G,G=F-G", 20, 90, 1),
                new LSystemParameters("F", "F=F+G,G=F+G", 1, 90, 0), new LSystemParameters("F", "", 1, 90, 0),
                new LSystemParameters("FFFFFF", "", 1, 90, 0), new LSystemParameters("FFFFFFF", "", 1, 90, 0),
                new LSystemParameters("GFFFFFF", "", 1, 90, 0), PLANT, SNOWFLAKE);
        for (var first : changes) for (var second : changes) {
            var a = job(SCENE.withLSystemParameters(first), 40, 30);
            var b = job(SCENE.withLSystemParameters(second), 40, 30);
            assertEquals(first.equals(second), a.formula().equals(b.formula()), first + " and " + second);
            assertEquals(first.equals(second), a.formula().drawsSameSetAs(b.formula()));
            assertEquals(first.equals(second),
                    PersistentFrameStore.keyText(a).equals(PersistentFrameStore.keyText(b)));
        }
        assertEquals(FormulaDefinition.forPreset(PRESET, OrbitTrap.NONE), FormulaDefinition.forScene(SCENE));
        assertEquals(((LSystemFormula) PRESET.createFormula()).lines(),
                LSystemParameters.DEFAULT.createFormula().lines());
    }

    @Test
    void orbitTrapsAreAlwaysOff() {
        var trapped = new ColoringSettings(PalettePreset.FIRE, PalettePreset.FIRE.stops(), 0.01, 0.2, true,
                OrbitTrap.CROSS, 0xFF102030);
        assertEquals(trapped.withoutOrbitTrap(), SCENE.withColoring(trapped).coloring());
    }

    @Test
    void cancellationDoesNotPublishAPartialRow() {
        var checks = new AtomicInteger();
        var grid = RenderGrid.from(PRESET.defaultViewport(), 1280, 800);
        assertFalse(FormulaDefinition.forScene(SCENE).createDirectCalculator().calculateTile(
                new FractalData(1280, 800, 1), grid, 0, 1280, 0, 800, 1,
                () -> checks.incrementAndGet() == 3, (x, y) -> false, region -> fail("Partial row")));
    }

    private static RenderFrame render(RenderBackend backend, RenderFrame frame) throws InterruptedException {
        return backend.render(frame, () -> false, ignored -> {}, null);
    }

    private static RenderJob job(FractalScene scene, int width, int height) {
        return new RenderJob(FormulaDefinition.forScene(scene), scene.viewport(), width, height,
                scene.maxIterations(PRESET.defaultViewport().scaleExact(), scene.viewport().scaleExact()));
    }
}
