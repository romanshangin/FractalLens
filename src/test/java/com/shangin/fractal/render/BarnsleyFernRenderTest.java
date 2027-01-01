package com.shangin.fractal.render;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.BarnsleyFernFormula;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.scene.ColoringSettings;
import com.shangin.fractal.scene.FernParameters;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.FractalSceneJson;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class BarnsleyFernRenderTest {
    private static final FractalPreset PRESET = FractalPreset.BARNSLEY_FERN_V1;
    private static final FractalScene SCENE = FractalScene.create(PRESET, PalettePreset.ICE);

    @Test
    void restoredFramesCountThePointsOfTheirOwnPixels() throws InterruptedException {
        var original = SCENE.withFernParameters(new FernParameters(3_000_000, 9));
        try (var backend = new DirectDoubleRenderBackend()) {
            for (String scale : new String[] {"10.6", "0.7"}) {
                var scene = FractalSceneJson.read(FractalSceneJson.write(
                        original.withViewport(new Viewport("0.9", "4.1", scale))));
                var frame = render(backend, RenderFrame.create(job(scene, 97, 61)));
                var grid = frame.renderGrid();
                var formula = new BarnsleyFernFormula(3_000_000, 9);
                int occupied = 0;
                for (int y = 0; y < 61; y++) for (int x = 0; x < 97; x++) {
                    int i = y * 97 + x;
                    var expected = formula.calculateArea(grid.leftEdgeAt(x, 0), grid.leftEdgeAt(x + 1, 0),
                            grid.topEdgeAt(y + 1, 0), grid.topEdgeAt(y, 0),
                            grid.realStep(), grid.imaginaryStep(), 1);
                    assertEquals(expected.escaped(), frame.samplePlane().escaped(i), "Pixel " + i);
                    if (!expected.escaped()) continue;
                    assertEquals(expected.smoothIterations(), frame.samplePlane().smoothIterations(i), 1e-4);
                    occupied++;
                }
                assertTrue(occupied > 400, "Occupied pixels: " + occupied);
            }
        }
    }

    @Test
    void pannedFramesReusePixelsOfTheSameCloud() throws InterruptedException {
        // Few points, so that a moved or redrawn cloud could not go unnoticed.
        var scene = SCENE.withFernParameters(new FernParameters(50_000, 3));
        int[][] shifts = {{-1, 0}, {3, 2}, {7, -5}, {-6, 5}, {0, -9}, {40, 30}, {0, 0}};
        try (var backend = new DirectDoubleRenderBackend()) {
            for (String scale : new String[] {"10.6", "0.7"}) {
                var view = new Viewport("0.9", "4.1", scale);
                var frame = render(backend, RenderFrame.create(job(scene.withViewport(view), 81, 61)));
                for (int[] shift : shifts) {
                    view = view.shiftedByPixels(shift[0], shift[1], 81, 61);
                    var job = job(scene.withViewport(view), 81, 61);
                    var plan = new FrameReusePlanner().plan(frame, job);
                    assertTrue(plan.reused());
                    frame = plan.frame().isComplete() ? plan.frame() : render(backend, plan.frame());
                    var fresh = render(backend, RenderFrame.create(job)).samplePlane();
                    for (int i = 0; i < fresh.size(); i++) {
                        assertEquals(fresh.escaped(i), frame.samplePlane().escaped(i), "Pixel " + i);
                        assertEquals(fresh.smoothIterations(i), frame.samplePlane().smoothIterations(i), 1e-4);
                    }
                }
            }
        }
    }

    /** The stem is a line exactly at x = 0, where the edge of two columns can be as well. */
    @Test
    void theStemStaysVisibleAtEveryWidthAndAfterPanning() throws InterruptedException {
        try (var backend = new DirectDoubleRenderBackend()) {
            for (int width = 796; width <= 804; width++) {
                for (int height : new int[] {599, 600, 601}) {
                    var job = job(SCENE.withViewport(new Viewport("0", "5", "10.6")), width, height);
                    assertStem(render(backend, RenderFrame.create(job)), width + " × " + height);
                }
            }
            var view = new Viewport("0", "5", "10.6");
            var frame = render(backend, RenderFrame.create(job(SCENE.withViewport(view), 800, 600)));
            // The stem stays inside the frame, up to a few columns from its sides.
            for (int[] shift : new int[][] {{1, 0}, {-3, 2}, {396, 0}, {3, -5}, {-400, 0}, {-390, 3}}) {
                view = view.shiftedByPixels(shift[0], shift[1], 800, 600);
                var job = job(SCENE.withViewport(view), 800, 600);
                var plan = new FrameReusePlanner().plan(frame, job);
                assertTrue(plan.reused());
                frame = render(backend, plan.frame());
                assertStem(frame, "Shift " + shift[0] + ", " + shift[1]);
                var fresh = render(backend, RenderFrame.create(job)).samplePlane();
                for (int i = 0; i < fresh.size(); i++) {
                    assertEquals(fresh.escaped(i), frame.samplePlane().escaped(i), "Pixel " + i);
                }
            }
        }
    }

    @Test
    void theStemKeepsItsColumnWhenTheAxisIsNextToAnEdge() throws InterruptedException {
        try (var backend = new DirectDoubleRenderBackend()) {
            for (String center : new String[] {"2e-15", "-2e-15", "1e-15", "3e-16", "-3e-16", "1e-20", "0"}) {
                var view = new Viewport(center, "5", "10.6");
                var frame = render(backend, RenderFrame.create(job(SCENE.withViewport(view), 800, 600)));
                for (int shift : new int[] {-300, 1, 450, -152}) {
                    view = view.shiftedByPixels(shift, 0, 800, 600);
                    var job = job(SCENE.withViewport(view), 800, 600);
                    var plan = new FrameReusePlanner().plan(frame, job);
                    assertTrue(plan.reused());
                    frame = render(backend, plan.frame());
                    var fresh = render(backend, RenderFrame.create(job)).samplePlane();
                    for (int i = 0; i < fresh.size(); i++) {
                        assertEquals(fresh.escaped(i), frame.samplePlane().escaped(i),
                                "Center " + center + ", shift " + shift + ", pixel " + i);
                    }
                }
            }
        }
    }

    /** Point (0.064, 2.96) is the base of a stem with many points, here on a corner of a pixel. */
    @Test
    void pannedAndResizedFramesMatchFreshOnesAwayFromTheAxes() throws InterruptedException {
        try (var backend = new DirectDoubleRenderBackend()) {
            var view = new Viewport("0.064", "2.96", "6");
            var frame = render(backend, RenderFrame.create(job(SCENE.withViewport(view), 800, 600)));
            int width = 800, height = 600;
            // Each step pans and then changes the size at the same pixel spacing.
            for (int[] step : new int[][] {{0, -5, 800, 600}, {3, 0, 800, 600}, {-120, 77, 800, 600},
                    {117, -72, 860, 634}, {0, 0, 790, 588}, {11, 4, 800, 600}}) {
                view = view.shiftedByPixels(step[0], step[1], width, height);
                view = view.withSameSpacing(height, step[3], view.imaginaryUnitsPerPixelExact(height)
                        .multiply(BigDecimal.valueOf(step[3] - 1), view.mathContext()));
                width = step[2];
                height = step[3];
                var job = job(SCENE.withViewport(view), width, height);
                var plan = new FrameReusePlanner().plan(frame, job);
                assertTrue(plan.reused());
                frame = render(backend, plan.frame());
                var fresh = render(backend, RenderFrame.create(job)).samplePlane();
                for (int i = 0; i < fresh.size(); i++) {
                    assertEquals(fresh.escaped(i), frame.samplePlane().escaped(i), "Pixel " + i);
                    assertEquals(fresh.smoothIterations(i), frame.samplePlane().smoothIterations(i), "Pixel " + i);
                }
            }
        }
    }

    @Test
    void everyEdgeIsIndependentOfTheNavigationHistory() {
        var random = new java.util.SplittableRandom(11);
        String[] centers = {"0", "0.064", "2.96", "1.6", "0.44", "-0.25", "0.1", "2e-15", "5"};
        String[] scales = {"6", "10.6", "1", "0.3", "0.0007", "1e-9", "3e-11"};
        for (int i = 0; i < 1500; i++) {
            String x = i % 3 == 0 ? Double.toString(random.nextDouble(-2, 3)) : centers[random.nextInt(centers.length)];
            String y = i % 3 == 0 ? Double.toString(random.nextDouble(0, 10)) : centers[random.nextInt(centers.length)];
            var view = new Viewport(x, y, scales[random.nextInt(scales.length)]);
            int width = random.nextInt(40, 90), height = random.nextInt(40, 70);
            String message = view + ", " + width + " × " + height;
            var panned = RenderGrid.from(view, width, height);
            for (int step = 0; step < 4; step++) {
                var shift = new PixelShift(random.nextInt(-60, 61), random.nextInt(-60, 61));
                view = view.shiftedByPixels(shift.dx(), shift.dy(), width, height);
                panned = panned.shifted(shift);
                var fresh = RenderGrid.from(view, width, height);
                assertTrue(panned.matchesEdges(fresh, 1e-30, 1e-30), message);
                for (double offset : new double[] {0, -0.375, -0.125, 0.125, 0.4375}) {
                    for (int line = 0; line <= width; line++) {
                        assertEquals(fresh.leftEdgeAt(line, offset), panned.leftEdgeAt(line, offset), message);
                    }
                    for (int line = 0; line <= height; line++) {
                        assertEquals(fresh.topEdgeAt(line, offset), panned.topEdgeAt(line, offset), message);
                    }
                }
            }
        }
    }

    /** Loaded scenes can have any scale that the direct backend accepts. */
    @Test
    void extremeScalesKeepFiniteEdgesAndRender() throws InterruptedException {
        try (var backend = new DirectDoubleRenderBackend()) {
            for (String scale : new String[] {"1e270", "1e299", "1e300", "1e305", "1e307", "1.5e308", "1.79e308"}) {
                var scene = FractalSceneJson.read(FractalSceneJson.write(
                        SCENE.withViewport(new Viewport("0", "5", scale))));
                // Square, so that the view itself stays within the range of double.
                for (int width : new int[] {600, 800}) {
                    var job = job(scene, width, 600);
                    if (!backend.supports(job)) {
                        assertEquals("1.79e308", scale);
                        continue;
                    }
                    var frame = render(backend, RenderFrame.create(job));
                    var grid = frame.renderGrid();
                    for (double offset : new double[] {0, -0.375, 0.4375}) {
                        for (int x = 0; x < width; x++) {
                            assertTrue(grid.leftEdgeAt(x, offset) < grid.leftEdgeAt(x + 1, offset), scale);
                        }
                        for (int y = 0; y < 600; y++) {
                            assertTrue(grid.topEdgeAt(y, offset) > grid.topEdgeAt(y + 1, offset), scale);
                        }
                        assertTrue(Double.isFinite(grid.leftEdgeAt(0, offset)), scale);
                        assertTrue(Double.isFinite(grid.leftEdgeAt(width, offset)), scale);
                        assertTrue(Double.isFinite(grid.topEdgeAt(0, offset)), scale);
                        assertTrue(Double.isFinite(grid.topEdgeAt(600, offset)), scale);
                    }
                    int occupied = 0;
                    for (int i = 0; i < width * 600; i++) {
                        assertTrue(Double.isFinite(frame.samplePlane().smoothIterations(i)), scale);
                        if (frame.samplePlane().escaped(i)) occupied++;
                    }
                    // A fern smaller than a quarter of a pixel is drawn whole at its base.
                    assertEquals(1, occupied, scale + ", width " + width);
                }
            }
        }
    }

    @Test
    void reuseRequiresTheAxisAtTheSamePlaceBetweenTheEdges() throws InterruptedException {
        try (var backend = new DirectDoubleRenderBackend()) {
            // An edge or a column center on the axis, and an axis elsewhere in a pixel.
            for (int width : new int[] {800, 801}) for (String center : new String[] {"0", "0.24", "0.0044"}) {
                var view = new Viewport(center, "5", "10.6");
                var frame = render(backend, RenderFrame.create(job(SCENE.withViewport(view), width, 600)));
                var panned = job(SCENE.withViewport(view.shiftedByPixels(-37, 4, width, 600)), width, 600);
                assertTrue(new FrameReusePlanner().plan(frame, panned).reused(), width + ", " + center);
                // A supplied center less than a millionth of a pixel away can move the stem over an edge.
                var supplied = new Viewport(new BigDecimal(center).add(new BigDecimal("1e-9")).toString(),
                        "5", "10.6");
                assertFalse(new FrameReusePlanner().plan(frame,
                        job(SCENE.withViewport(supplied), width, 600)).reused(), width + ", " + center);
            }
        }
    }

    private static void assertStem(RenderFrame frame, String message) {
        var grid = frame.renderGrid();
        int width = frame.request().width();
        int rows = 0;
        for (int y = 0; y < frame.request().height(); y++) {
            // Below the lowest fronds.
            if (grid.imaginaryAt(y) < 0.02 || grid.imaginaryAt(y) > 0.38) continue;
            int columns = 0;
            for (int x = 0; x < width; x++) {
                if (!frame.samplePlane().escaped(y * width + x)) continue;
                assertTrue(Math.abs(grid.realAt(x)) < grid.realStep(), message);
                columns++;
            }
            assertEquals(1, columns, message + ", row " + y);
            rows++;
        }
        assertTrue(rows >= 19, message + ", rows: " + rows);
    }

    @Test
    void theIterationLimitIsFixedAndEveryParameterSeparatesCachedFrames() {
        var home = PRESET.defaultViewport().scaleExact();
        assertEquals(1, SCENE.maxIterations(home, home));
        assertEquals(1, SCENE.maxIterations(home, new BigDecimal("1e-9")));
        var changes = List.of(FernParameters.DEFAULT, new FernParameters(1_000_000_000_001L, 1),
                new FernParameters(BarnsleyFernFormula.MAX_POINTS, 1),
                new FernParameters(BarnsleyFernFormula.MAX_POINTS - 1, 1),
                new FernParameters(BarnsleyFernFormula.DEFAULT_POINTS, 2));
        for (var first : changes) for (var second : changes) {
            var a = job(SCENE.withFernParameters(first), 40, 30);
            var b = job(SCENE.withFernParameters(second), 40, 30);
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
