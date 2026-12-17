package com.shangin.fractal.export;

import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.VideoFormat;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Renders one frame of a Julia parameter video exactly as its export does, before encoding. */
public final class JuliaVideoFramePreview {
    private JuliaVideoFramePreview() {}

    /**
     * The row-major RGB pixels, with an opaque alpha, that the export of {@code video} passes to its
     * encoder for {@code frame}. Blocks while it builds the timeline and renders; call from a
     * background thread. Cancellation or interruption returns only after all render work has stopped.
     *
     * @param gpuDraft the draft renderer for Fast GPU draft quality, otherwise {@code null}
     * @throws CancellationException on cooperative cancellation
     * @throws IllegalArgumentException on settings the export refuses
     */
    public static int[] render(JuliaVideo video, JuliaVideoGpuDraft gpuDraft, int frame, BooleanSupplier cancelled)
            throws IOException, InterruptedException {
        Objects.checkIndex(frame, video.frameCount());
        Objects.requireNonNull(cancelled);
        JuliaVideoGpuDraft.requireDraft(video, gpuDraft);
        if (video.format() == VideoFormat.GIF) JuliaVideoGifExport.validateSize(video);
        else JuliaVideoMp4Export.validateSize(video);
        int[] pixels = JuliaVideoFramePipeline.renderFrame(video, frame,
                JuliaVideoFramePipeline.renderers(video, gpuDraft, AdaptivePngExportService::new), cancelled);
        // Encoders ignore alpha.
        for (int i = 0; i < pixels.length; i++) pixels[i] |= 0xff000000;
        return pixels;
    }
}
