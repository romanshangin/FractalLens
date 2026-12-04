package com.shangin.fractal.export;

import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoJobManifest;
import com.shangin.fractal.scene.JuliaVideoTimeline;
import com.shangin.fractal.scene.VideoFormat;
import com.shangin.fractal.scene.VideoRenderQuality;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Offline CPU export of a Julia parameter video to an ordered PNG sequence. */
public final class JuliaVideoPngExport {
    private final Supplier<AdaptivePngExportService> rendererFactory;

    public JuliaVideoPngExport() {
        this(AdaptivePngExportService::new);
    }

    JuliaVideoPngExport(Supplier<AdaptivePngExportService> rendererFactory) {
        this.rendererFactory = rendererFactory;
    }

    /** Counts frames accepted by the writer or kept on resume. The estimate starts after a new frame completes. */
    public record Progress(int completedFrames, int totalFrames, Optional<Duration> remaining) {}

    /**
     * Exports on the calling thread and a dedicated render worker. Call from a background thread.
     * Progress runs on the caller. The cancellation supplier must be thread-safe and stay true once
     * cancelled. Cancellation or interruption returns only after all render work has stopped.
     * A frame that finishes its atomic publication during cancellation remains available for resume.
     *
     * @param resume true to reuse complete frames under an identical manifest, false for a directory
     *               that is empty apart from recognized OS metadata (created if missing and its parent exists)
     * @throws CancellationException on cooperative cancellation
     * @throws IllegalArgumentException on unsupported format, quality or render settings
     */
    public void export(JuliaVideo video, Path destination, boolean resume, BooleanSupplier cancelled,
                       Consumer<Progress> onProgress) throws IOException, InterruptedException {
        export(video, null, destination, resume, cancelled, onProgress);
    }

    /**
     * Exports like {@link #export(JuliaVideo, Path, boolean, BooleanSupplier, Consumer)}, rendering
     * {@link VideoRenderQuality#FAST_GPU_DRAFT} frames with {@code gpuDraft}. A draft refuses an
     * unsupported frame before the destination is prepared and stops with an error, keeping the
     * completed frames, when the GPU becomes unavailable.
     *
     * @param gpuDraft the draft renderer for Fast GPU draft quality, otherwise {@code null}
     */
    public void export(JuliaVideo video, JuliaVideoGpuDraft gpuDraft, Path destination, boolean resume,
                       BooleanSupplier cancelled, Consumer<Progress> onProgress)
            throws IOException, InterruptedException {
        Objects.requireNonNull(video);
        Objects.requireNonNull(destination);
        Objects.requireNonNull(cancelled);
        Objects.requireNonNull(onProgress);
        if (video.format() != VideoFormat.PNG_SEQUENCE) {
            throw new IllegalArgumentException("PNG sequence export requires the PNG sequence format");
        }
        JuliaVideoGpuDraft.requireDraft(video, gpuDraft);

        boolean antialias = video.quality() == VideoRenderQuality.ANTIALIASED;
        validateSize(video);
        BooleanSupplier shouldStop = () -> Thread.currentThread().isInterrupted() || cancelled.getAsBoolean();
        var manifest = gpuDraft != null
                ? new JuliaVideoJobManifest(video, JuliaVideoTimeline.ALGORITHM, null, 0,
                        gpuDraft.manifestEntry(shouldStop))
                : JuliaVideoJobManifest.create(video, antialias ? AdaptivePngExportService.ALGORITHM_VERSION : null);
        JuliaVideoTimeline timeline = null;
        if (gpuDraft != null) {
            // Refuse an unsupported frame before the writer creates the directory or its lock file.
            timeline = JuliaVideoFramePipeline.timeline(video, shouldStop);
            try (var renderer = gpuDraft.renderer(video)) {
                renderer.prepare(timeline, shouldStop);
            }
        }
        try (var writer = PngSequenceWriter.open(destination, manifest, resume, shouldStop)) {
            JuliaVideoFramePipeline.render(video, timeline, writer, gpuDraft != null ? () -> gpuDraft.renderer(video)
                    : JuliaVideoFramePipeline.cpu(video, rendererFactory), shouldStop, onProgress);
        }
    }

    /** Checks the CPU PNG sequence frame size against its working memory budget. */
    public static void validateSize(JuliaVideo video) {
        // A second ARGB render output may be ready while the current frame is being encoded.
        AdaptivePngExportService.validateTarget(new RenderTarget(video.width(), video.height()), 64 + Integer.BYTES);
    }
}
