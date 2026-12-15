package com.shangin.fractal.render;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.scene.ColoringSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class NewtonRenderTest {
    private static final FormulaDefinition NEWTON =
            FormulaDefinition.forPreset(FractalPreset.NEWTON_CUBIC_V1, OrbitTrap.NONE);

    @Test
    void completeFrameMatchesIndependentCubicResidualFixture() throws InterruptedException {
        // z -= (z³ - 1)/(3z²), |z³ - 1| < 1e-10 on [-1,1]² at quarter-unit intervals.
        String[] expected = {
                "UUUUUULUR", "UUUUUULRR", "UUUUULURR", "UUUUULRRR", "RRRR.RRRR",
                "LLLLLURRR", "LLLLLULRR", "LLLLLLURR", "LLLLLLULR"
        };
        var job = new RenderJob(NEWTON, new Viewport("0", "0", "2"), 9, 9, 60);
        try (var backend = new DirectDoubleRenderBackend()) {
            var frame = backend.render(RenderFrame.create(job), () -> false, ignored -> {}, null);
            assertTrue(frame.isComplete());
            var data = frame.samplePlane();
            var colors = new ColoringSettings(PalettePreset.ICE);
            var pixels = IntBuffer.allocate(data.size());
            new FractalColorizer().color(data, pixels, colors.createStrategy());
            for (int i = 0; i < data.size(); i++) {
                double value = data.smoothIterations(i);
                char basin = !data.escaped(i) ? '.' : value < 40 ? 'R' : value < 84 ? 'U' : 'L';
                assertEquals(expected[i / 9].charAt(i % 9), basin, "Pixel " + i);
            }
            assertEquals(colors.interiorColor(), pixels.get(40));
            assertNotEquals(pixels.get(4), pixels.get(76));
            assertNotEquals(pixels.get(44), pixels.get(4));
            assertNotEquals(pixels.get(44), pixels.get(76));
            var other = FormulaDefinition.forPreset(FractalPreset.MULTIBROT_CUBIC, OrbitTrap.NONE);
            assertFalse(new FrameReusePlanner().plan(frame,
                    new RenderJob(other, job.viewport(), 9, 9, 60)).reused());
        }
    }

    @ParameterizedTest
    @EnumSource(value = OrbitTrap.class, names = "NONE", mode = EnumSource.Mode.EXCLUDE)
    void everyBasinRetainsVisibleStructureUnderEachTrap(OrbitTrap trap) throws InterruptedException {
        var preset = FractalPreset.NEWTON_CUBIC_V1;
        var job = new RenderJob(FormulaDefinition.forPreset(preset, trap), preset.defaultViewport(), 1280, 800, 300);
        var colors = new ColoringSettings(PalettePreset.ICE, PalettePreset.ICE.stops(),
                ColoringSettings.DEFAULT_COLOR_SCALE, 0, false, trap);
        try (var backend = new DirectDoubleRenderBackend()) {
            var frame = backend.render(RenderFrame.create(job), () -> false, ignored -> {}, null);
            assertTrue(frame.isComplete());
            var data = frame.samplePlane();
            var pixels = IntBuffer.allocate(data.size());
            new FractalColorizer().color(data, pixels, colors.createStrategy());
            var real = new ColorCounts();
            var upper = new ColorCounts();
            var lower = new ColorCounts();
            for (int i = 0; i < data.size(); i++) {
                if (!data.escaped(i)) continue;
                double value = data.smoothIterations(i);
                var basin = value < 40 ? real : value < 84 ? upper : lower;
                basin.add(pixels.get(i));
            }
            // A varied frame can still hide an entirely flat real basin under Cross.
            for (var counts : List.of(real, upper, lower)) {
                assertTrue(counts.frequencies.size() >= 100, counts::toString);
                assertTrue(counts.peak * 2 < counts.size, counts::toString);
            }
        }
    }

    private static final class ColorCounts {
        final Map<Integer, Integer> frequencies = new HashMap<>();
        int peak;
        int size;

        void add(int color) {
            size++;
            peak = Math.max(peak, frequencies.merge(color, 1, Integer::sum));
        }

        @Override
        public String toString() {
            return frequencies.size() + " colors, peak " + peak + "/" + size;
        }
    }

    @Test
    void cancellationStopsWithinTheFirstRowWithoutPublishingIt() {
        var checks = new AtomicInteger();
        var data = new FractalData(1280, 800, 300);
        var grid = RenderGrid.from(FractalPreset.NEWTON_CUBIC_V1.defaultViewport(), 1280, 800);
        assertFalse(NEWTON.createDirectCalculator().calculateTile(data, grid, 0, 1280, 0, 800, 300,
                () -> checks.incrementAndGet() == 3, (x, y) -> false, region -> fail("Partial row")));
        assertTrue(data.escaped(7));
        assertFalse(data.escaped(8));
    }
}
