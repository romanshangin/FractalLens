package com.shangin.fractal.scene;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.shangin.fractal.scene.JuliaVideoFixtures.JULIA;
import static com.shangin.fractal.scene.JuliaVideoFixtures.c;
import static com.shangin.fractal.scene.JuliaVideoFixtures.path;
import static com.shangin.fractal.scene.JuliaVideoFixtures.video;
import static org.junit.jupiter.api.Assertions.*;

class JuliaVideoTest {
    private static final JuliaVideoPath LINE = path(c(-0.8, 0.156), c(0.285, 0.01));

    @Test
    void fiveSecondsAtThirtyFramesPerSecondGiveOneHundredFiftyFrames() {
        JuliaVideo video = video(LINE, "5", 30);

        assertEquals(150, video.frameCount());
        assertEquals(0.0, video.timestampSeconds(0));
        assertEquals(149.0 / 30, video.timestampSeconds(149));
        assertEquals(5.0, video.actualDurationSeconds(), "The last frame stays until the end of the fifth second");
        assertThrows(IndexOutOfBoundsException.class, () -> video.timestampSeconds(150));
        assertThrows(IndexOutOfBoundsException.class, () -> video.timestampSeconds(-1));
    }

    @Test
    void theActualDurationFollowsTheRoundedFrameCount() {
        JuliaVideo video = video(LINE, "1.05", 30);

        assertEquals(32, video.frameCount(), "31.5 frames round half up");
        assertEquals(32.0 / 30, video.actualDurationSeconds());
    }

    @Test
    void theFrameCountRoundsHalfUpFromTheDecimalDuration() {
        // 0.25 × 30 = 7.5 exactly; binary floating point would not decide this reliably.
        assertEquals(8, video(LINE, "0.25", 30).frameCount());
        assertEquals(7, video(LINE, "0.2499", 30).frameCount());
        assertEquals(24, video(LINE, "1", 24).frameCount());
    }

    @Test
    void aVideoHasAtLeastTwoFrames() {
        JuliaVideo video = video(LINE, "0.01", 30);

        assertEquals(2, video.frameCount());
        assertEquals(2.0 / 30, video.actualDurationSeconds());
    }

    @Test
    void theDurationIsLimitedToNanosecondPrecision() {
        assertEquals(2, video(LINE, "0.000000001", 30).frameCount());
        assertDoesNotThrow(() -> video(LINE, "1.100000000000", 30), "Trailing zeros do not count");
        assertThrows(IllegalArgumentException.class, () -> video(LINE, "1.0000000001", 30));
        assertThrows(IllegalArgumentException.class, () -> video(LINE, "1E-1050000", 30));
    }

    @Test
    void equalDurationsWrittenDifferentlyDescribeTheSameVideo() {
        assertEquals(video(LINE, "5", 30), video(LINE, "5.000", 30));
        assertEquals(new BigDecimal("3600"), video(LINE, "3600.0", 1).durationSeconds());
        assertEquals("3600", video(LINE, "36E2", 1).durationSeconds().toPlainString());
    }

    @Test
    void theBaseSceneCarriesThePathsFirstPoint() {
        JuliaVideo video = video(LINE, "5", 30);

        assertEquals(c(-0.8, 0.156), video.baseScene().juliaParameters());
        assertEquals(c(0.3, 0.5), video.sceneFor(c(0.3, 0.5)).juliaParameters());
        assertSame(JULIA.viewport(), video.sceneFor(c(0.3, 0.5)).viewport(), "Only the constant changes");
    }

    @Test
    void onlyJuliaScenesWithoutHistogramColoringAreAccepted() {
        FractalScene mandelbrot = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE);
        assertThrows(IllegalArgumentException.class, () -> withScene(mandelbrot));

        ColoringSettings histogram = new ColoringSettings(PalettePreset.ICE, 1.0, 0.0, true);
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class,
                () -> withScene(JULIA.withColoring(histogram)));
        assertTrue(rejected.getMessage().contains("Histogram"), rejected.getMessage());

        ColoringSettings orbitTrapOverHistogram = new ColoringSettings(PalettePreset.ICE,
                PalettePreset.ICE.stops(), 1.0, 0.0, true, OrbitTrap.POINT);
        assertDoesNotThrow(() -> withScene(JULIA.withColoring(orbitTrapOverHistogram)),
                "An orbit trap overrides the histogram flag, so each frame's colors are its own");
    }

    @Test
    void frameRateAndDurationAreBounded() {
        assertThrows(IllegalArgumentException.class, () -> video(LINE, "5", 0));
        assertThrows(IllegalArgumentException.class, () -> video(LINE, "5", 121));
        assertDoesNotThrow(() -> video(LINE, "5", 120));
        assertThrows(IllegalArgumentException.class, () -> video(LINE, "0", 30));
        assertThrows(IllegalArgumentException.class, () -> video(LINE, "-1", 30));
        assertThrows(IllegalArgumentException.class, () -> video(LINE, "3600.001", 30));
        assertDoesNotThrow(() -> video(LINE, "3600", 120));
    }

    @Test
    void outputSizeIsBoundedAndMp4NeedsEvenDimensions() {
        assertThrows(IllegalArgumentException.class, () -> withSize(15, 100, VideoFormat.PNG_SEQUENCE));
        assertThrows(IllegalArgumentException.class, () -> withSize(100, 8_193, VideoFormat.PNG_SEQUENCE));
        assertDoesNotThrow(() -> withSize(8_192, 8_192, VideoFormat.PNG_SEQUENCE));
        assertDoesNotThrow(() -> withSize(1_921, 1_081, VideoFormat.PNG_SEQUENCE));
        assertThrows(IllegalArgumentException.class, () -> withSize(1_921, 1_080, VideoFormat.MP4_H264));
        assertThrows(IllegalArgumentException.class, () -> withSize(1_920, 1_081, VideoFormat.MP4_HEVC));
        assertDoesNotThrow(() -> withSize(3_840, 2_160, VideoFormat.MP4_HEVC));
    }

    @Test
    void pngSequenceStorageIsEstimatedConservatively() {
        JuliaVideo video = withSize(1_920, 1_080, VideoFormat.PNG_SEQUENCE);
        long frame = 1_920L * 1_080 * 4 + 1_080 + 4_096;

        assertEquals(frame * 150, video.estimatedPngSequenceBytes());
        assertDoesNotThrow(() -> video.requireStorage(frame * 150));
        assertThrows(IllegalArgumentException.class, () -> video.requireStorage(frame * 150 - 1));

        JuliaVideo mp4 = withSize(1_920, 1_080, VideoFormat.MP4_H264);
        assertThrows(IllegalStateException.class, mp4::estimatedPngSequenceBytes);
        assertDoesNotThrow(() -> mp4.requireStorage(0), "MP4 storage depends on encoder settings");
    }

    private static JuliaVideo withScene(FractalScene scene) {
        return new JuliaVideo(scene, LINE, JuliaVideoTiming.uniform(), BigDecimal.ONE, 30, 640, 360,
                VideoRenderQuality.BASE, VideoFormat.PNG_SEQUENCE);
    }

    private static JuliaVideo withSize(int width, int height, VideoFormat format) {
        return new JuliaVideo(JULIA, LINE, JuliaVideoTiming.uniform(), BigDecimal.valueOf(5), 30, width, height,
                VideoRenderQuality.ANTIALIASED, format);
    }
}
