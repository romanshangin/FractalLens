package com.shangin.fractal.export;

import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoJobManifest;
import com.shangin.fractal.scene.JuliaVideoTimeline;
import com.shangin.fractal.scene.VideoFormat;
import com.shangin.fractal.scene.VideoRenderQuality;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static com.shangin.fractal.export.JuliaVideoFramePipeline.checkCancelled;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Offline CPU export of a Julia parameter video to a single looping GIF file on every platform. */
public final class JuliaVideoGifExport {
    /** Header, trailer and the job manifest comment, which is at most 1 MiB. */
    private static final long FILE_OVERHEAD_BYTES = 2_097_152;
    /** Graphic control and image descriptors plus a local table of 256 RGB colors. */
    private static final long FRAME_OVERHEAD_BYTES = 1_024;

    /** Opens the encoder on the staging file; tests substitute a failing output. */
    interface WriterFactory {
        GifSequenceWriter open(Path file, JuliaVideoJobManifest manifest, BooleanSupplier cancelled)
                throws IOException;
    }

    private final Supplier<AdaptivePngExportService> rendererFactory;
    private final WriterFactory writerFactory;

    public JuliaVideoGifExport() {
        this(AdaptivePngExportService::new);
    }

    JuliaVideoGifExport(Supplier<AdaptivePngExportService> rendererFactory) {
        this(rendererFactory, GifSequenceWriter::open);
    }

    JuliaVideoGifExport(Supplier<AdaptivePngExportService> rendererFactory, WriterFactory writerFactory) {
        this.rendererFactory = rendererFactory;
        this.writerFactory = writerFactory;
    }

    /**
     * The playing time of the encoded GIF: the sum of its frame delays, {@code frameCount × 100 / fps}
     * rounded to whole hundredths of a second.
     */
    public static double playbackSeconds(JuliaVideo video) {
        return GifSequenceWriter.startCentiseconds(video.frameCount(), video.framesPerSecond()) / 100.0;
    }

    /** Checks the CPU GIF frame size against its working memory budget. */
    public static void validateSize(JuliaVideo video) {
        // The render-ahead ARGB array, plus the indexed copy and palette work of the GIF encoder.
        AdaptivePngExportService.validateTarget(new RenderTarget(video.width(), video.height()),
                64 + 2 * Integer.BYTES);
    }

    /**
     * An upper bound for the file: LZW never needs more than 12 bits per pixel, plus one length
     * byte per 255-byte data sub-block and fixed per-frame and per-file overhead.
     */
    public static long estimatedBytes(JuliaVideo video) {
        return estimatedBytes(video.width(), video.height(), video.frameCount());
    }

    static long estimatedBytes(int width, int height, int count) {
        long pixels = (long) width * height;
        long data = (pixels * 3 + 1) / 2;
        long frameBytes = data + (data + 254) / 255 + FRAME_OVERHEAD_BYTES;
        return frameBytes * count + FILE_OVERHEAD_BYTES;
    }

    /**
     * Exports on the calling thread and a dedicated render worker. Call from a background thread.
     * Progress runs on the caller. The cancellation supplier must be thread-safe and stay true once
     * cancelled. Cancellation or interruption returns only after all render work has stopped; the
     * GIF is written to a staging file and replaces {@code requested} only when complete, so
     * cancellation or failure leaves an existing file untouched.
     *
     * @throws CancellationException on cooperative cancellation
     * @throws IllegalArgumentException on unsupported format, quality or render settings
     */
    public void export(JuliaVideo video, Path requested, BooleanSupplier cancelled,
                       Consumer<VideoExportProgress> onProgress) throws IOException, InterruptedException {
        export(video, null, requested, cancelled, onProgress);
    }

    /**
     * Exports like {@link #export(JuliaVideo, Path, BooleanSupplier, Consumer)}, rendering
     * {@link VideoRenderQuality#FAST_GPU_DRAFT} frames with {@code gpuDraft}. A draft refuses an
     * unsupported frame before rendering and fails, preserving an existing destination, when the
     * GPU becomes unavailable.
     *
     * @param gpuDraft the draft renderer for Fast GPU draft quality, otherwise {@code null}
     */
    public void export(JuliaVideo video, JuliaVideoGpuDraft gpuDraft, Path requested, BooleanSupplier cancelled,
                       Consumer<VideoExportProgress> onProgress) throws IOException, InterruptedException {
        export(video, gpuDraft, requested, cancelled, onProgress, null);
    }

    void export(JuliaVideo video, JuliaVideoGpuDraft gpuDraft, Path requested, BooleanSupplier cancelled,
                Consumer<VideoExportProgress> onProgress,
                JuliaVideoStorage.Space space) throws IOException, InterruptedException {
        Objects.requireNonNull(video);
        Objects.requireNonNull(requested);
        Objects.requireNonNull(cancelled);
        Objects.requireNonNull(onProgress);
        if (video.format() != VideoFormat.GIF) {
            throw new IllegalArgumentException("GIF export requires the GIF format");
        }
        JuliaVideoGpuDraft.requireDraft(video, gpuDraft);
        validateSize(video);
        boolean antialias = video.quality() == VideoRenderQuality.ANTIALIASED;
        BooleanSupplier shouldStop = () -> Thread.currentThread().isInterrupted() || cancelled.getAsBoolean();
        var manifest = new JuliaVideoJobManifest(video, JuliaVideoTimeline.algorithmFor(video),
                antialias ? AdaptivePngExportService.ALGORITHM_VERSION : null, 0,
                gpuDraft == null ? null : gpuDraft.manifestEntry(shouldStop));
        checkCancelled(shouldStop);
        Path destination = requested.toAbsolutePath().normalize();
        Path parent = destination.getParent();
        if (parent == null || !Files.isDirectory(parent)
                || (Files.exists(destination, NOFOLLOW_LINKS) && !Files.isRegularFile(destination, NOFOLLOW_LINKS))) {
            throw new IOException("Choose a GIF file in an existing folder.");
        }
        var storage = JuliaVideoStorage.check(parent, video.frameCount(),
                remaining -> estimatedBytes(video.width(), video.height(), remaining), space);
        try (var staging = new StagedFile(parent, ".fractallens-gif-", "video.gif")) {
            try (var writer = writerFactory.open(staging.file(), manifest, shouldStop)) {
                JuliaVideoFramePipeline.render(video, storage.guard(writer),
                        JuliaVideoFramePipeline.renderers(video, gpuDraft, rendererFactory), shouldStop, onProgress);
                writer.finish(video.frameCount());
            }
            checkCancelled(shouldStop);
            staging.publish(destination);
        }
    }
}
