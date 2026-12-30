package com.shangin.fractal.render;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.scene.ColoringSettings;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.FractalSceneJson;
import com.shangin.fractal.scene.IterationSettings;
import com.shangin.fractal.scene.LyapunovParameters;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class LyapunovRenderTest {
    private static final FractalPreset PRESET = FractalPreset.LYAPUNOV_V1;
    private static final FractalScene SCENE = FractalScene.create(PRESET, PalettePreset.ICE);

    @Test
    void restoredFrameMatchesIndependentDecimalOrbits() throws InterruptedException {
        // Exponents of x ← rx(1 − x) with 1100 decimal digits, 1500 + 102 steps of BBA. Rate A
        // grows to the right from 2.05 and rate B upward to 3.95, both in steps of 0.3. The long
        // warm-up outlasts chaotic transients, whose length depends on rounding.
        double[][] expected = {
                {0.3039169295, -0.0220857008, 0.3321618309, 0.3410601019, 0.4814638374, 0.5266498527, -0.0263208347},
                {-0.0633473746, -0.4292734028, -0.2054775740, -0.1181447576, 0.2516594650, 0.2560601650, 0.3332885176},
                {-1.2534108072, -0.9106759802, -0.0640411627, -0.2133820624, -0.5202395834, -0.0083512712, 0.2403454753},
                {-1.4139248098, -0.4684418518, -0.1509049043, -0.0277794164, -0.3803293018, -0.0406416474, -0.0396957165},
                {-1.5571472570, -0.6080770600, -0.3393193567, -0.2257149697, -0.2507817148, -1.2383303995, 0.1769336494},
                {-2.3006308220, -0.8904180911, -0.7124284822, -1.0365177856, -0.3478385164, -0.1785455973, -0.0514465149},
                {-2.3089426342, -1.7092360933, -1.5472649583, -1.0079969554, -0.6205047511, -0.0014622227, -0.4520065877}
        };
        var original = SCENE.withViewport(new Viewport("2.95", "3.05", "1.8"))
                .withLyapunovParameters(new LyapunovParameters("BBA", 1500, 100));
        var scene = FractalSceneJson.read(FractalSceneJson.write(original));
        assertEquals(original, scene);
        try (var backend = new DirectDoubleRenderBackend()) {
            var frame = backend.render(RenderFrame.create(job(scene, 7, 7)), () -> false, ignored -> {}, null);
            assertTrue(frame.isComplete());
            var data = frame.samplePlane();
            for (int i = 0; i < data.size(); i++) {
                double exponent = expected[i / 7][i % 7];
                assertEquals(1602, data.iterations(i));
                assertEquals(exponent < 0, data.escaped(i), "Pixel " + i);
                if (data.escaped(i)) {
                    assertEquals(120 * -2 * exponent / (1 - 2 * exponent), data.smoothIterations(i), 1e-6, "Pixel " + i);
                }
            }
        }
    }

    @Test
    void stepCountsComeFromTheParametersAtEveryZoom() {
        var home = PRESET.defaultViewport().scaleExact();
        var deep = new BigDecimal("1e-9");
        var custom = SCENE.withIterations(new IterationSettings(5000, 100));
        assertEquals(600, custom.maxIterations(home, home));
        assertEquals(600, custom.maxIterations(home, deep));
        assertEquals(202, SCENE.withLyapunovParameters(new LyapunovParameters("BBA", 100, 100)).maxIterations(home, home));
        var mandelbrot = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE);
        assertEquals(mandelbrot.iterations().maxIterations(home, deep), mandelbrot.maxIterations(home, deep));
    }

    @Test
    void everyParameterSeparatesCachedFrames() {
        var changes = List.of(LyapunovParameters.DEFAULT, new LyapunovParameters("BA", 200, 400),
                new LyapunovParameters("AAB", 200, 400), new LyapunovParameters("AB", 201, 399),
                new LyapunovParameters("AB", 200, 399));
        for (var first : changes) for (var second : changes) {
            var a = job(SCENE.withLyapunovParameters(first), 40, 30);
            var b = job(SCENE.withLyapunovParameters(second), 40, 30);
            assertEquals(first.equals(second), a.formula().equals(b.formula()), first + " and " + second);
            assertEquals(first.equals(second), a.formula().drawsSameSetAs(b.formula()));
            assertEquals(first.equals(second),
                    PersistentFrameStore.keyText(a).equals(PersistentFrameStore.keyText(b)));
        }
        assertEquals(FormulaDefinition.forPreset(PRESET, OrbitTrap.NONE), FormulaDefinition.forScene(SCENE));
    }

    @Test
    void orbitTrapsAreAlwaysOff() {
        var trapped = new ColoringSettings(PalettePreset.FIRE, PalettePreset.FIRE.stops(), 0.01, 0.2, true,
                OrbitTrap.CROSS, 0xFF102030);
        var expected = new ColoringSettings(PalettePreset.FIRE, PalettePreset.FIRE.stops(), 0.01, 0.2, true,
                OrbitTrap.NONE, 0xFF102030);
        var mandelbrot = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE).withColoring(trapped);
        assertEquals(trapped, mandelbrot.coloring());
        assertEquals(expected, mandelbrot.withFractal(PRESET, PRESET.defaultViewport()).coloring());
        assertEquals(expected, SCENE.withColoring(trapped).coloring());
        String json = FractalSceneJson.write(SCENE).replace("\"orbitTrap\": \"NONE\"", "\"orbitTrap\": \"POINT\"");
        assertNotEquals(FractalSceneJson.write(SCENE), json);
        assertEquals(SCENE, FractalSceneJson.read(json));
    }

    @Test
    void cancellationDoesNotPublishAPartialRow() {
        var checks = new AtomicInteger();
        var data = new FractalData(1280, 800, 600);
        var grid = RenderGrid.from(PRESET.defaultViewport(), 1280, 800);
        assertFalse(FormulaDefinition.forScene(SCENE).createDirectCalculator().calculateTile(
                data, grid, 0, 1280, 0, 800, 600,
                () -> checks.incrementAndGet() == 3, (x, y) -> false, region -> fail("Partial row")));
    }

    private static RenderJob job(FractalScene scene, int width, int height) {
        return new RenderJob(FormulaDefinition.forScene(scene), scene.viewport(), width, height,
                scene.maxIterations(PRESET.defaultViewport().scaleExact(), scene.viewport().scaleExact()));
    }
}
