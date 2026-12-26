package com.shangin.fractal.render;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.PreciseComplex;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.FractalSceneJson;
import com.shangin.fractal.scene.JourneyVideo;
import com.shangin.fractal.scene.NovaParameters;
import com.shangin.fractal.scene.VideoRenderQuality;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class NovaRenderTest {
    private static final FractalPreset PRESET = FractalPreset.NOVA_CUBIC_V1;
    private static final FractalScene SCENE = FractalScene.create(PRESET, PalettePreset.ICE);

    @Test
    void completeFramesMatchIndependentDecimalFixtures() throws InterruptedException {
        // Steps to convergence at 0.2 spacing, computed with 80 decimal digits and complex division.
        // 60 marks points that do not settle within the limit.
        int[][] standard = {
                {45, 45, 44, 44, 43, 43, 41, 41, 42, 46, 51, 50, 47},
                {45, 45, 45, 44, 44, 43, 40, 39, 38, 45, 60, 56, 46},
                {46, 46, 46, 44, 45, 47, 46, 37, 60, 60, 60, 45, 41},
                {46, 46, 47, 49, 52, 55, 54, 60, 32, 19, 24, 31, 36},
                {46, 47, 60, 60, 60, 60, 60, 60, 16, 8, 18, 27, 34}
        };
        int[][] relaxed = {
                {28, 27, 27, 25, 25, 24, 22, 22, 22, 27, 40, 60, 37},
                {28, 28, 28, 26, 26, 25, 23, 22, 21, 28, 60, 44, 30},
                {29, 30, 30, 31, 31, 29, 23, 18, 60, 60, 29, 22, 21},
                {30, 31, 33, 37, 42, 41, 31, 20, 60, 26, 14, 14, 16},
                {31, 60, 60, 60, 60, 60, 60, 60, 60, 18, 8, 10, 13}
        };
        var standardJob = job(SCENE);
        var relaxedJob = job(SCENE.withNovaParameters(new NovaParameters(1.5)));
        try (var backend = new DirectDoubleRenderBackend()) {
            var frame = assertFrame(backend, standardJob, standard);
            assertFrame(backend, relaxedJob, relaxed);
            assertFalse(new FrameReusePlanner().plan(frame, relaxedJob).reused());
            assertEquals(FormulaDefinition.forPreset(PRESET, OrbitTrap.NONE), standardJob.formula());
        }
    }

    @Test
    void centerPixelDoesNotDependOnTheFrameSize() throws InterruptedException {
        // At c = 0 the start z = 1 is a fixed point, but for R > 2 any other c nearby is repelled from it.
        var formula = FormulaDefinition.forScene(SCENE.withNovaParameters(new NovaParameters(2.01)));
        try (var backend = new DirectDoubleRenderBackend()) {
            for (int[] size : new int[][]{{799, 601}, {801, 601}, {803, 601}, {801, 599}, {801, 603}}) {
                var job = new RenderJob(formula, new Viewport("0", "0", "2.16e-12"), size[0], size[1], 20);
                var data = backend.render(RenderFrame.create(job), () -> false, ignored -> {}, null).samplePlane();
                int center = size[1] / 2 * size[0] + size[0] / 2;
                String name = size[0] + "x" + size[1];
                assertTrue(data.escaped(center), name);
                assertEquals(2, data.iterations(center), name);
                assertFalse(data.escaped(center - 1), name);
                assertFalse(data.escaped(center + size[0]), name);

                for (String[] c : new String[][]{{"1e-32", "0"}, {"-1e-35", "0"}, {"0", "1e-32"}, {"0", "-1e-35"}}) {
                    var offset = new RenderJob(formula, new Viewport(c[0], c[1], "2.16e-12"), size[0], size[1], 20);
                    assertFalse(backend.render(RenderFrame.create(offset), () -> false, ignored -> {}, null)
                            .samplePlane().escaped(center), name + " at " + String.join(", ", c));
                }
            }
        }
    }

    @Test
    void reuseNeverKeepsTheCenterPixelOfAnotherTypedCenter() throws InterruptedException {
        var formula = FormulaDefinition.forScene(SCENE.withNovaParameters(new NovaParameters(2.01)));
        String[][] centers = {{"0", "0"}, {"1e-32", "0"}, {"-1e-35", "0"}, {"0", "1e-32"}, {"0", "-1e-300"}};
        try (var backend = new DirectDoubleRenderBackend()) {
            for (String[] from : centers) {
                var source = backend.render(RenderFrame.create(centered(formula, from)), () -> false, ignored -> {}, null);
                for (String[] to : centers) {
                    var job = centered(formula, to);
                    var plan = new FrameReusePlanner().plan(source, job);
                    assertEquals(from == to, plan.reused(), String.join(",", from) + " to " + String.join(",", to));
                    var frame = plan.frame().isComplete() ? plan.frame()
                            : backend.render(plan.frame(), () -> false, ignored -> {}, null);
                    int center = 300 * 801 + 400;
                    assertEquals(to == centers[0], frame.samplePlane().escaped(center), String.join(",", to));
                }
            }
        }
    }

    @Test
    void pannedFramesMatchFreshRendersNextToTheAxes() throws InterruptedException {
        var formula = FormulaDefinition.forScene(SCENE.withNovaParameters(new NovaParameters(2.01)));
        // Most spacings have no finite decimal, so panned centers are rounded.
        int[][] shifts = {{-1, 0}, {3, 2}, {-1, -1}, {-2, -1}, {7, -5}, {-6, 5}, {0, 1}, {-1, -2}, {1, 1}};
        try (var backend = new DirectDoubleRenderBackend()) {
            for (String scale : new String[]{"1.8", "2.6", "1e-7", "2.16e-12"}) {
                for (String real : new String[]{"0", "1e-300", "1e-32"}) {
                    var view = new Viewport(real, "0", scale);
                    var frame = render(backend, RenderFrame.create(new RenderJob(formula, view, 41, 29, 20)));
                    for (int i = 0; i < 45; i++) {
                        int[] shift = shifts[i % shifts.length];
                        view = view.shiftedByPixels(shift[0], shift[1], 41, 29);
                        var job = new RenderJob(formula, view, 41, 29, 20);
                        var plan = new FrameReusePlanner().plan(frame, job);
                        String name = real + ", scale " + scale + ", pan " + i;
                        if (real.equals("0")) assertTrue(plan.reused(), name);
                        frame = render(backend, plan.frame());
                        assertSameSettling(render(backend, RenderFrame.create(job)), frame, name);
                    }
                }
            }
        }
    }

    @Test
    void resizedFramesMatchFreshRendersNextToTheAxes() throws InterruptedException {
        var formula = FormulaDefinition.forScene(SCENE.withNovaParameters(new NovaParameters(2.01)));
        try (var backend = new DirectDoubleRenderBackend()) {
            for (String scale : new String[]{"1.8", "2.16e-12"}) {
                for (String from : new String[]{"0", "1e-300"}) {
                    var view = new Viewport(from, "0", scale);
                    var source = render(backend, RenderFrame.create(new RenderJob(formula, view, 61, 31, 20)));
                    var step = view.imaginaryUnitsPerPixelExact(31);
                    for (String to : new String[]{"0", "1e-300", "-1e-300", "1e-35"}) {
                        for (int height : new int[]{33, 35, 47, 61}) {
                            var resized = new Viewport(new PreciseComplex(to, "0"), step.multiply(
                                    BigDecimal.valueOf(height - 1L), view.mathContext()));
                            var job = new RenderJob(formula, resized, 61, height, 20);
                            var plan = new FrameReusePlanner().plan(source, job);
                            String name = from + " to " + to + ", scale " + scale + ", height " + height;
                            assertEquals(from.equals(to), plan.reused(), name);
                            assertSameSettling(render(backend, RenderFrame.create(job)), render(backend, plan.frame()), name);
                        }
                    }
                }
            }
        }
    }

    @Test
    void restoredScenesRenderTheSamePixels() throws InterruptedException {
        var nova = SCENE.withNovaParameters(new NovaParameters(2.01));
        try (var backend = new DirectDoubleRenderBackend()) {
            for (String real : new String[]{"0", "1e-32", "-3e-33"}) {
                for (int height : new int[]{591, 599, 601}) {
                    var view = new Viewport(real, "0", "1.8");
                    for (int i = 0; i < 154; i++) view = view.shiftedByPixels(1, i % 3 - 1, 801, height);
                    var scene = nova.withViewport(view);
                    var restored = FractalSceneJson.read(FractalSceneJson.write(scene));
                    assertEquals(FractalSceneJson.write(scene), FractalSceneJson.write(restored));
                    String name = real + ", height " + height;
                    var before = RenderGrid.from(view, 801, height);
                    var after = RenderGrid.from(restored.viewport(), 801, height);
                    assertEquals(before.realAxisColumn(), after.realAxisColumn(), name);
                    assertEquals(before.imaginaryAxisRow(), after.imaginaryAxisRow(), name);
                    if (!real.equals("0") && height == 599) continue; // One nonzero frame per case is enough.
                    var expected = freshSamples(backend, scene, height);
                    var actual = freshSamples(backend, restored, height);
                    for (int i = 0; i < expected.size(); i++) {
                        assertEquals(expected.iterations(i), actual.iterations(i), name + ", pixel " + i);
                        assertEquals(expected.escaped(i), actual.escaped(i), name + ", pixel " + i);
                    }
                }
            }
        }
    }

    @Test
    void everyFrameOfAStillJourneyIsTheSame() throws InterruptedException {
        var view = new Viewport("0", "0", "1.8").shiftedByPixels(1, 0, 801, 599);
        var scene = SCENE.withNovaParameters(new NovaParameters(2.01)).withViewport(view);
        var video = new JourneyVideo(List.of(scene, scene), BigDecimal.ONE, 4, 802, 600, VideoRenderQuality.BASE);
        try (var backend = new DirectDoubleRenderBackend()) {
            var first = freshSamples(backend, video.sceneAt(0), 599);
            assertTrue(first.escaped(299 * 801 + 401));
            for (int frame = 1; frame < video.frameCount(); frame++) {
                assertEquals(video.sceneAt(0), video.sceneAt(frame), "Frame " + frame);
                var samples = freshSamples(backend, video.sceneAt(frame), 599);
                for (int i = 0; i < first.size(); i++) {
                    assertEquals(first.iterations(i), samples.iterations(i), "Frame " + frame + ", pixel " + i);
                    assertEquals(first.escaped(i), samples.escaped(i), "Frame " + frame + ", pixel " + i);
                }
            }
        }
        // A still axis keeps its error while the other one and the scale move.
        var lowered = scene.withViewport(view.withSuppliedValues(
                new PreciseComplex(view.center().real(), new BigDecimal("0.25")), new BigDecimal("0.9")));
        var middle = new JourneyVideo(List.of(scene, lowered), BigDecimal.ONE, 4, 802, 600, VideoRenderQuality.BASE)
                .sceneAt(1).viewport();
        assertEquals(view.center().real(), middle.center().real());
        assertEquals(view.centerError().real(), middle.centerError().real());
        assertEquals(1, middle.centerError().imaginary().signum());

        // One third of the way from -0.1 to 0.2 the center pixel is c = 0, which converges at once.
        var left = scene.withViewport(new Viewport("-0.1", "0", "1.8"));
        var right = scene.withViewport(new Viewport("0.2", "0", "1.8"));
        var crossing = new JourneyVideo(List.of(left, right), BigDecimal.ONE, 4, 802, 602, VideoRenderQuality.BASE);
        try (var backend = new DirectDoubleRenderBackend()) {
            assertTrue(freshSamples(backend, crossing.sceneAt(1), 601).escaped(300 * 801 + 400));
        }
    }

    private static SamplePlane freshSamples(DirectDoubleRenderBackend backend, FractalScene scene, int height)
            throws InterruptedException {
        return render(backend, RenderFrame.create(new RenderJob(
                FormulaDefinition.forScene(scene), scene.viewport(), 801, height, 20))).samplePlane();
    }

    private static RenderFrame render(DirectDoubleRenderBackend backend, RenderFrame frame) throws InterruptedException {
        return frame.isComplete() ? frame : backend.render(frame, () -> false, ignored -> {}, null);
    }

    /** Compares the lines next to the axes. Elsewhere reused coordinates may round differently. */
    private static void assertSameSettling(RenderFrame fresh, RenderFrame reused, String name) {
        int width = fresh.job().width();
        var grid = fresh.renderGrid();
        for (int i = 0; i < fresh.samplePlane().size(); i++) {
            double real = grid.realAt(i % width);
            double imaginary = grid.imaginaryAt(i / width);
            if (Math.max(Math.abs(real), Math.abs(imaginary)) > grid.realStep() / 2) continue;
            assertEquals(real == 0, reused.renderGrid().realAt(i % width) == 0, name);
            assertEquals(imaginary == 0, reused.renderGrid().imaginaryAt(i / width) == 0, name);
            assertEquals(fresh.samplePlane().escaped(i), reused.samplePlane().escaped(i), name);
            assertEquals(fresh.samplePlane().iterations(i), reused.samplePlane().iterations(i), name);
        }
    }

    private static RenderJob centered(FormulaDefinition formula, String[] center) {
        return new RenderJob(formula, new Viewport(center[0], center[1], "2.16e-12"), 801, 601, 20);
    }

    private static RenderJob job(FractalScene scene) {
        return new RenderJob(FormulaDefinition.forScene(scene), new Viewport("-0.55", "0", "1.6"), 13, 9, 60);
    }

    private static RenderFrame assertFrame(DirectDoubleRenderBackend backend, RenderJob job, int[][] upperHalf)
            throws InterruptedException {
        var frame = backend.render(RenderFrame.create(job), () -> false, ignored -> {}, null);
        assertTrue(frame.isComplete());
        var data = frame.samplePlane();
        for (int i = 0; i < data.size(); i++) {
            int row = i / 13;
            int expected = upperHalf[Math.min(row, 8 - row)][i % 13];
            assertEquals(expected, data.iterations(i), "Pixel " + i);
            assertEquals(expected < 60, data.escaped(i), "Pixel " + i);
        }
        return frame;
    }

    @Test
    void precisionGateUsesTheSpacingOfOrbitValuesNearOne() {
        // Coordinates near zero are far denser than the orbit values 1 + c that must stay distinct.
        assertTrue(PRESET.hasSufficientDirectPrecision(new Viewport("0", "0", "1e-10"), 800, 600));
        assertFalse(PRESET.hasSufficientDirectPrecision(new Viewport("0", "0", "1e-13"), 800, 600));
        assertFalse(PRESET.supportsDeepZoom());
    }

    @Test
    void cancellationStopsWithinTheFirstRowWithoutPublishingIt() {
        var checks = new AtomicInteger();
        var data = new FractalData(1280, 800, 300);
        var grid = RenderGrid.from(PRESET.defaultViewport(), 1280, 800);
        assertFalse(FormulaDefinition.forScene(SCENE).createDirectCalculator().calculateTile(
                data, grid, 0, 1280, 0, 800, 300,
                () -> checks.incrementAndGet() == 3, (x, y) -> false, region -> fail("Partial row")));
    }
}
