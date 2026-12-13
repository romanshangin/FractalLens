package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.export.JuliaVideoGifExport;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.scene.AntialiasSettings;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.InteractiveRenderMode;
import com.shangin.fractal.scene.IterationSettings;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTimeline;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.VideoFormat;
import com.shangin.fractal.scene.VideoRenderQuality;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import javax.imageio.metadata.IIOMetadataNode;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JuliaVideoPlaybackClockTest {
    private static final double NANOSECOND = 1e-9;
    private static final long MILLISECOND = 1_000_000L;

    @TempDir Path temporary;

    @Test
    void previewFramesAreDueAtTheExportedTimestampsAndEndAtTheActualDuration() {
        for (int fps : List.of(1, 7, 24, 25, 30, 50, 60, 120)) {
            for (String duration : List.of("5", "1.05", "0.5", "2.345", "0.01", "0.123456789")) {
                JuliaVideo video = video(duration, fps, VideoFormat.MP4_H264);
                int frames = video.frameCount();
                String label = duration + " s at " + fps + " fps";
                for (int frame = 0; frame < frames; frame++) {
                    long start = JuliaVideoPlaybackClock.startNanos(frame, fps);
                    // MP4 presentation times are exactly i / fps; the decoded files are checked against them.
                    assertEquals(video.timestampSeconds(frame), start * NANOSECOND, NANOSECOND, label);
                    assertEquals(frame, JuliaVideoPlaybackClock.frameAt(start, frames, fps), label);
                    if (frame > 0) assertEquals(frame - 1, JuliaVideoPlaybackClock.frameAt(start - 1, frames, fps));
                }
                long end = JuliaVideoPlaybackClock.startNanos(frames, fps);
                assertEquals(video.actualDurationSeconds(), end * NANOSECOND, NANOSECOND, label);
                assertFalse(JuliaVideoPlaybackClock.finished(end - 1, frames, fps), label);
                assertTrue(JuliaVideoPlaybackClock.finished(end, frames, fps), label);
                assertEquals(frames - 1, JuliaVideoPlaybackClock.frameAt(end, frames, fps), "The last frame stays");
                if (fps <= VideoFormat.GIF.maxFramesPerSecond()) {
                    // GIF delays are whole hundredths, so its playing time agrees to half a hundredth.
                    assertEquals(JuliaVideoGifExport.playbackSeconds(video(duration, fps, VideoFormat.GIF)),
                            end * NANOSECOND, 0.005 + NANOSECOND, label);
                }
            }
        }
    }

    @Test
    void aLaggingPreviewSkipsToTheFrameDueWithoutLosingTime() {
        // 1.05 s at 30 fps: 32 frames, whose last is due at 31/30 s.
        assertEquals(0, JuliaVideoPlaybackClock.frameAt(0, 32, 30));
        assertEquals(0, JuliaVideoPlaybackClock.frameAt(-5, 32, 30));
        assertEquals(15, JuliaVideoPlaybackClock.frameAt(500_000_000L, 32, 30), "A stall jumps ahead");
        assertEquals(31, JuliaVideoPlaybackClock.frameAt(Long.MAX_VALUE, 32, 30));
        assertTrue(JuliaVideoPlaybackClock.finished(Long.MAX_VALUE, 32, 30));
        assertFalse(JuliaVideoPlaybackClock.finished(0, 32, 30));
        assertEquals(33_333_334, JuliaVideoPlaybackClock.frameNanos(30));
        assertThrows(IllegalArgumentException.class, () -> JuliaVideoPlaybackClock.frameAt(0, 0, 30));
        assertThrows(IllegalArgumentException.class, () -> JuliaVideoPlaybackClock.frameAt(0, 2, 0));
        assertThrows(IllegalArgumentException.class, () -> JuliaVideoPlaybackClock.startNanos(-1, 30));
        assertThrows(IllegalArgumentException.class, () -> new JuliaVideoPlaybackClock(1, 30));
    }

    @Test
    void aTimelyLastFrameStopsAtTheActualDuration() {
        // 0.55 s at 10 fps: 6 frames due every 100 ms, playback lasts 600 ms.
        var clock = new JuliaVideoPlaybackClock(6, 10);
        long origin = 5_000_000_000L;
        assertEquals(0, clock.pulse(origin, true), "The first frame is shown at once");
        assertEquals(JuliaVideoPlaybackClock.NONE, clock.pulse(origin + 10 * MILLISECOND, false),
                "The clock waits for the first frame");
        long start = origin + 30 * MILLISECOND;
        assertEquals(JuliaVideoPlaybackClock.NONE, clock.pulse(start, true), "The first frame is visible: t = 0");
        assertEquals(1, clock.pulse(start + 100 * MILLISECOND, true));
        assertEquals(JuliaVideoPlaybackClock.NONE, clock.pulse(start + 150 * MILLISECOND, true));
        assertEquals(5, clock.pulse(start + 500 * MILLISECOND, true), "The last frame is due at 500 ms");
        assertEquals(JuliaVideoPlaybackClock.NONE, clock.pulse(start + 520 * MILLISECOND, true));
        assertEquals(JuliaVideoPlaybackClock.NONE, clock.pulse(start + 600 * MILLISECOND - 1, true),
                "The last frame stays for the rest of its interval");
        assertEquals(JuliaVideoPlaybackClock.FINISHED, clock.pulse(start + 600 * MILLISECOND, true),
                "Playback stops at frameCount / fps, not one interval after the last frame appeared");
    }

    @Test
    void aLateLastFrameStaysForOneFullIntervalFromWhenItAppears() {
        var clock = new JuliaVideoPlaybackClock(6, 10);
        assertEquals(0, clock.pulse(0, true));
        assertEquals(JuliaVideoPlaybackClock.NONE, clock.pulse(MILLISECOND, true));
        assertEquals(2, clock.pulse(201 * MILLISECOND, true));
        // The frame 2 render is slow; frames 3 and 4 are skipped without losing time.
        assertEquals(JuliaVideoPlaybackClock.NONE, clock.pulse(450 * MILLISECOND, false));
        assertEquals(5, clock.pulse(520 * MILLISECOND, true), "The last frame is never skipped");
        // The last frame becomes visible only after the 600 ms duration.
        assertEquals(JuliaVideoPlaybackClock.NONE, clock.pulse(650 * MILLISECOND, false));
        long visible = 700 * MILLISECOND;
        assertEquals(JuliaVideoPlaybackClock.NONE, clock.pulse(visible, true));
        assertEquals(JuliaVideoPlaybackClock.NONE,
                clock.pulse(visible + JuliaVideoPlaybackClock.frameNanos(10) - 1, true));
        assertEquals(JuliaVideoPlaybackClock.FINISHED,
                clock.pulse(visible + JuliaVideoPlaybackClock.frameNanos(10), true));
    }

    @Test
    void previewFrameStartsMatchTheEncodedGifDelays() throws Exception {
        // A fractional duration and a frame rate whose intervals are not whole hundredths.
        for (var timing : List.of(new Object[]{"1.05", 30}, new Object[]{"0.9", 7}, new Object[]{"0.37", 50})) {
            JuliaVideo video = video((String) timing[0], (Integer) timing[1], VideoFormat.GIF);
            int fps = video.framesPerSecond();
            Path file = temporary.resolve("Julia-" + fps + ".gif");
            new JuliaVideoGifExport().export(video, file, () -> false, ignored -> {});
            try (var input = ImageIO.createImageInputStream(file.toFile())) {
                var reader = ImageIO.getImageReadersByFormatName("gif").next();
                reader.setInput(input);
                int frames = reader.getNumImages(true);
                assertEquals(video.frameCount(), frames);
                int startCentiseconds = 0;
                for (int frame = 0; frame < frames; frame++) {
                    double preview = JuliaVideoPlaybackClock.startNanos(frame, fps) * NANOSECOND;
                    assertEquals(preview, startCentiseconds / 100.0, 0.005 + NANOSECOND, "Frame " + frame);
                    var tree = (IIOMetadataNode) reader.getImageMetadata(frame).getAsTree("javax_imageio_gif_image_1.0");
                    var control = (IIOMetadataNode) tree.getElementsByTagName("GraphicControlExtension").item(0);
                    startCentiseconds += Integer.parseInt(control.getAttribute("delayTime"));
                }
                assertEquals(JuliaVideoPlaybackClock.startNanos(frames, fps) * NANOSECOND,
                        startCentiseconds / 100.0, 0.005 + NANOSECOND, "The playing time");
                reader.dispose();
            }
        }
    }

    private static JuliaVideo video(String duration, int fps, VideoFormat format) {
        var scene = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE)
                .withViewport(new Viewport("0", "0", "3"))
                .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.BASE_ONLY))
                .withIterations(new IterationSettings(20, 19));
        var path = new JuliaVideoPath(List.of(new JuliaParameters(-0.8, 0.156), new JuliaParameters(0.285, 0.01)));
        return new JuliaVideo(scene, path, JuliaVideoTiming.uniform(), new BigDecimal(duration), fps,
                JuliaVideo.MIN_SIDE, JuliaVideo.MIN_SIDE, VideoRenderQuality.BASE, format);
    }

    @Test
    void latePulsesCannotSkipTheReversal() {
        var base = video("1", 10, VideoFormat.GIF);
        var path = JuliaVideoPath.of(base.path().points(), JuliaVideoPath.Playback.PING_PONG);
        var video = new JuliaVideo(base.baseScene(), path, base.timing(), base.durationSeconds(), 10,
                16, 16, base.quality(), base.format());
        var clock = new JuliaVideoPlaybackClock(JuliaVideoTimeline.of(video));
        assertEquals(0, clock.pulse(0, true));
        assertEquals(JuliaVideoPlaybackClock.NONE, clock.pulse(1, true));
        assertEquals(5, clock.pulse(800_000_000, true));
        assertEquals(JuliaVideoPlaybackClock.NONE, clock.pulse(850_000_000, false));
        assertEquals(9, clock.pulse(950_000_000, true));
    }
}
