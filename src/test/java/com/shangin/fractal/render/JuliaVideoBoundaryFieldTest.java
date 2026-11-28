package com.shangin.fractal.render;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTimeline;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.JuliaVideoTiming.BoundaryFieldSettings;
import com.shangin.fractal.scene.VideoFormat;
import com.shangin.fractal.scene.VideoRenderQuality;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JuliaVideoBoundaryFieldTest {
    private static final BoundaryFieldSettings SETTINGS = new BoundaryFieldSettings(280, 192, 500, 8, 0.1);

    @Test
    void repeatedFieldsGiveIdenticalBoundarySlowdown() throws InterruptedException {
        // From inside the main cardioid across its cusp at 0.25, which lies near the end.
        JuliaVideo video = new JuliaVideo(FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE),
                new JuliaVideoPath(List.of(new JuliaParameters(-0.25, 0), new JuliaParameters(0.3, 0))),
                JuliaVideoTiming.boundarySlowdown(SETTINGS), BigDecimal.valueOf(2), 30, 320, 240,
                VideoRenderQuality.BASE, VideoFormat.PNG_SEQUENCE);
        JuliaVideoBoundaryField first = JuliaVideoBoundaryField.compute(SETTINGS, () -> false);
        JuliaVideoBoundaryField second = JuliaVideoBoundaryField.compute(SETTINGS, () -> false);
        assertNotNull(first);
        assertEquals(SETTINGS, first.settings());

        JuliaVideoTimeline a = JuliaVideoTimeline.of(video, first);
        JuliaVideoTimeline b = JuliaVideoTimeline.of(video, second);
        for (int frame = 0; frame < a.frameCount(); frame++) {
            assertEquals(a.parameterAt(frame), b.parameterAt(frame), "Frame " + frame);
        }

        JuliaVideoTimeline uniform = JuliaVideoTimeline.of(new JuliaVideo(video.baseScene(), video.path(),
                JuliaVideoTiming.uniform(), video.durationSeconds(), 30, 320, 240,
                VideoRenderQuality.BASE, VideoFormat.PNG_SEQUENCE));
        int middle = a.frameCount() / 2;
        // Slowing near the end leaves more of the duration for the inner part, crossed at full speed.
        assertTrue(a.parameterAt(middle).real() > uniform.parameterAt(middle).real() + 0.05,
                a.parameterAt(middle) + " is not ahead of " + uniform.parameterAt(middle));
    }

    @Test
    void theFieldMeasuresDistanceInItsOwnGridPixels() throws InterruptedException {
        JuliaVideoBoundaryField field = JuliaVideoBoundaryField.compute(SETTINGS, () -> false);

        assertEquals(8, field.pixels(0, 0), "The cardioid's center is far inside");
        assertEquals(8, field.pixels(1.2, 0), "Far outside the set");
        assertTrue(field.pixels(0.25, 0) < 1.5, "The cusp lies on the boundary: " + field.pixels(0.25, 0));
    }

    @Test
    void cancellationReturnsNoField() throws InterruptedException {
        assertNull(JuliaVideoBoundaryField.compute(SETTINGS, () -> true));
    }

    @Test
    void cancellationRequestedAsTheMapCompletesReturnsNoField() throws InterruptedException {
        SamplePlane map;
        try (var renderer = new ScenePreviewRenderer()) {
            map = renderer.renderSamples(FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE)
                    .withIterations(new com.shangin.fractal.scene.IterationSettings(SETTINGS.iterations(), 0)),
                    SETTINGS.width(), SETTINGS.height(), () -> false);
        }

        assertNull(JuliaVideoBoundaryField.of(SETTINGS, map, () -> true));
        assertNotNull(JuliaVideoBoundaryField.of(SETTINGS, map, () -> false));
    }

    @Test
    void theDistancePassChecksCancellationAfterBoundedWork() throws InterruptedException {
        SamplePlane map;
        try (var renderer = new ScenePreviewRenderer()) {
            map = renderer.renderSamples(FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE),
                    SETTINGS.width(), SETTINGS.height(), () -> false);
        }
        RenderGrid grid = RenderGrid.from(FractalPreset.MANDELBROT.defaultViewport(), SETTINGS.width(), SETTINGS.height());
        int range = BoundaryFieldSettings.MAX_RANGE;
        java.util.concurrent.atomic.AtomicInteger checks = new java.util.concurrent.atomic.AtomicInteger();

        // Cancelled at the second check: the first is before any work, the second after one budget.
        assertNull(MandelbrotBoundaryDistance.of(map, grid, range, 100, () -> checks.incrementAndGet() > 1));
        assertEquals(2, checks.get());

        // A complete pass checks often enough that no check covers more than one budget of work.
        checks.set(0);
        assertNotNull(MandelbrotBoundaryDistance.of(map, grid, range, 100, () -> { checks.incrementAndGet(); return false; }));
        long interior = 0;
        for (int index = 0; index < map.size(); index++) if (!map.escaped(index)) interior++;
        long work = interior * (2L * range + 1) * (2L * range + 1) + (long) map.width() * map.height();
        assertTrue(checks.get() >= work / (MandelbrotBoundaryDistance.CANCELLATION_CHECK_WORK + 2L * range + 1),
                checks.get() + " checks for " + work + " neighbor tests");
    }

    @Test
    void pointsFarBeyondTheGridGetTheFullRange() throws InterruptedException {
        // One iteration leaves the exterior estimate unavailable almost everywhere.
        BoundaryFieldSettings coarse = new BoundaryFieldSettings(280, 192, 1, 8, 0.1);
        JuliaVideoBoundaryField field = JuliaVideoBoundaryField.compute(coarse, () -> false);
        JuliaVideoBoundaryField standard = JuliaVideoBoundaryField.compute(BoundaryFieldSettings.DEFAULT, () -> false);

        assertEquals(8, field.pixels(10, 0));
        assertEquals(8, field.pixels(-1e6, 3e5));
        assertEquals(16, standard.pixels(1e308, 0));
        assertEquals(16, standard.pixels(-1e308, -1e308));
    }

    @Test
    void theFieldGridCoversTheWholeSet() {
        assertThrows(IllegalArgumentException.class, () -> new BoundaryFieldSettings(210, 192, 100, 8, 0.1));
        assertDoesNotThrow(() -> new BoundaryFieldSettings(212, 192, 100, 8, 0.1));
    }

    @Test
    void theSlowdownBandIsLimited() {
        assertThrows(IllegalArgumentException.class, () -> new BoundaryFieldSettings(4_096, 2_048, 1_000,
                BoundaryFieldSettings.MAX_RANGE + 1, 0.1));
        assertDoesNotThrow(() -> new BoundaryFieldSettings(4_096, 2_048, 1_000, BoundaryFieldSettings.MAX_RANGE, 0.1));
    }
}
