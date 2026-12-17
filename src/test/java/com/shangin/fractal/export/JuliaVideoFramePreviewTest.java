package com.shangin.fractal.export;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.gpu.FakeJuliaPreviewRuntime;
import com.shangin.fractal.gpu.GpuCapabilityReport;
import com.shangin.fractal.gpu.GpuJuliaPreviewRequest;
import com.shangin.fractal.gpu.GpuJuliaPreviewResult;
import com.shangin.fractal.gpu.GpuNumericCapability;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.VideoFormat;
import com.shangin.fractal.scene.VideoRenderQuality;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class JuliaVideoFramePreviewTest {
    private final FakeJuliaPreviewRuntime runtime = new FakeJuliaPreviewRuntime();
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private boolean cancelDuringRender;
    private final JuliaVideoGpuDraft draft = new JuliaVideoGpuDraft(new JuliaVideoGpuDraft.Gpu() {
        @Override public boolean isAvailableSnapshot() {
            return runtime.isUsableSnapshotFor(GpuNumericCapability.FLOAT32);
        }

        @Override public GpuCapabilityReport capabilityReport() { return runtime.capabilityReport(); }

        @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request)
                throws InterruptedException {
            if (cancelDuringRender) cancelled.set(true);
            return runtime.renderJuliaPreview(request);
        }
    }, false);

    @ParameterizedTest
    @EnumSource(VideoRenderQuality.class)
    void everyFrameEqualsTheOneTheExportPassesToItsEncoder(VideoRenderQuality quality) throws Exception {
        var timing = JuliaVideoTiming.boundarySlowdown(
                new JuliaVideoTiming.BoundaryFieldSettings(44, 32, 60, 4, 0.1));
        var video = video(quality, timing, 0.285);
        var gpuDraft = quality == VideoRenderQuality.FAST_GPU_DRAFT ? draft : null;
        List<int[]> exported = JuliaVideoGifExportTest.renderFrames(video,
                JuliaVideoFramePipeline.renderers(video, gpuDraft, AdaptivePngExportService::new), ignored -> {});

        for (int frame = 0; frame < video.frameCount(); frame++) {
            int[] expected = Arrays.stream(exported.get(frame)).map(pixel -> pixel | 0xff000000).toArray();
            assertArrayEquals(expected, JuliaVideoFramePreview.render(video, gpuDraft, frame, () -> false),
                    "frame " + frame);
        }
        assertFalse(Arrays.equals(exported.get(0), exported.get(2)));
    }

    @Test
    void cancellationDuringARenderDiscardsTheFrame() {
        cancelDuringRender = true;
        assertThrows(CancellationException.class, () -> JuliaVideoFramePreview.render(
                video(VideoRenderQuality.FAST_GPU_DRAFT, JuliaVideoTiming.uniform(), 0.285), draft, 1, cancelled::get));
        assertEquals(1, runtime.rendered());
    }

    @Test
    void settingsTheExportRefusesAreRefusedBeforeRendering() {
        // Only a later frame leaves the kernel's range, so the export would refuse the whole job.
        var refused = video(VideoRenderQuality.FAST_GPU_DRAFT, JuliaVideoTiming.uniform(), 5);
        var failure = assertThrows(IllegalArgumentException.class,
                () -> JuliaVideoFramePreview.render(refused, draft, 0, () -> false));
        assertTrue(failure.getMessage().contains("cannot be rendered as a Fast GPU draft"), failure.getMessage());
        var video = video(VideoRenderQuality.BASE, JuliaVideoTiming.uniform(), 0.285);
        assertThrows(IllegalArgumentException.class, () -> JuliaVideoFramePreview.render(video, draft, 0, () -> false));
        assertThrows(IndexOutOfBoundsException.class,
                () -> JuliaVideoFramePreview.render(video, null, video.frameCount(), () -> false));
        assertEquals(0, runtime.rendered());
    }

    private static JuliaVideo video(VideoRenderQuality quality, JuliaVideoTiming timing, double lastReal) {
        var path = JuliaVideoPath.of(List.of(new JuliaParameters(-0.8, 0.156), new JuliaParameters(-0.4, 0.6),
                new JuliaParameters(lastReal, 0.01)), JuliaVideoPath.Playback.PING_PONG);
        return new JuliaVideo(FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE), path, timing,
                BigDecimal.valueOf(5), 1, 46, 38, quality, VideoFormat.GIF);
    }
}
