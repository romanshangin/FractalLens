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
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static com.shangin.fractal.export.JuliaVideoFramePipeline.checkCancelled;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/** Offline CPU export to a single macOS AVFoundation MP4 file. */
public final class JuliaVideoMp4Export {
    private JuliaVideoMp4Export() {}

    public static String unavailableReason() {
        return MacMp4Writer.unavailableReason();
    }

    public static void validateSize(JuliaVideo video) {
        // Account for the render-ahead ARGB array and the BGRA pixel buffer queued for encoding.
        AdaptivePngExportService.validateTarget(new RenderTarget(video.width(), video.height()),
                64 + 2 * Integer.BYTES);
    }

    public static long estimatedBytes(JuliaVideo video, int averageBitrate) {
        // The target bitrate is approximate; leave space for the MP4 container and manifest.
        return (long) Math.ceil(video.actualDurationSeconds() * averageBitrate / Byte.SIZE) + 2_097_152;
    }

    /** Runs on a background caller. Cancellation drains rendering and encoding before removing staging files. */
    public static void export(JuliaVideo video, Path requested, int averageBitrate, BooleanSupplier cancelled,
                              Consumer<JuliaVideoPngExport.Progress> onProgress)
            throws IOException, InterruptedException {
        export(video, null, requested, averageBitrate, cancelled, onProgress);
    }

    /**
     * Exports like {@link #export(JuliaVideo, Path, int, BooleanSupplier, Consumer)}, rendering
     * {@link VideoRenderQuality#FAST_GPU_DRAFT} frames with {@code gpuDraft}. A draft refuses an
     * unsupported frame before rendering and fails, preserving an existing destination, when the
     * GPU becomes unavailable.
     *
     * @param gpuDraft the draft renderer for Fast GPU draft quality, otherwise {@code null}
     */
    public static void export(JuliaVideo video, JuliaVideoGpuDraft gpuDraft, Path requested, int averageBitrate,
                              BooleanSupplier cancelled, Consumer<JuliaVideoPngExport.Progress> onProgress)
            throws IOException, InterruptedException {
        Objects.requireNonNull(video);
        Objects.requireNonNull(cancelled);
        Objects.requireNonNull(onProgress);
        if (video.format() == VideoFormat.PNG_SEQUENCE) {
            throw new IllegalArgumentException("MP4 export requires an MP4 format");
        }
        JuliaVideoGpuDraft.requireDraft(video, gpuDraft);
        String unavailable = unavailableReason();
        if (!unavailable.isEmpty()) throw new IOException(unavailable);
        validateSize(video);
        String aa = video.quality() == VideoRenderQuality.ANTIALIASED
                ? AdaptivePngExportService.ALGORITHM_VERSION : null;
        BooleanSupplier shouldStop = () -> Thread.currentThread().isInterrupted() || cancelled.getAsBoolean();
        var manifest = new JuliaVideoJobManifest(video, JuliaVideoTimeline.ALGORITHM, aa, averageBitrate,
                gpuDraft == null ? null : gpuDraft.manifestEntry(shouldStop));
        checkCancelled(shouldStop);
        Path destination = requested.toAbsolutePath().normalize();
        Path parent = destination.getParent();
        if (parent == null || !Files.isDirectory(parent)
                || (Files.exists(destination, NOFOLLOW_LINKS) && !Files.isRegularFile(destination, NOFOLLOW_LINKS))) {
            throw new IOException("Choose an MP4 file in an existing folder.");
        }
        if (estimatedBytes(video, averageBitrate) > Files.getFileStore(parent).getUsableSpace()) {
            throw new IOException("The estimated MP4 size exceeds the space available in the destination folder.");
        }
        try (var staging = new Staging(parent)) {
            // Open and preflight the chosen settings before computing the timeline or rendering any frames.
            try (var writer = MacMp4Writer.open(staging.file, manifest, shouldStop)) {
                JuliaVideoFramePipeline.render(video, writer, gpuDraft != null ? () -> gpuDraft.renderer(video)
                        : JuliaVideoFramePipeline.cpu(video, AdaptivePngExportService::new), shouldStop, onProgress);
                writer.finish(video.frameCount());
            }
            checkCancelled(shouldStop);
            Files.move(staging.file, destination, ATOMIC_MOVE, REPLACE_EXISTING);
        }
    }

    private static final class Staging implements AutoCloseable {
        private final Path directory;
        private final Path file;

        Staging(Path parent) throws IOException {
            directory = Files.createTempDirectory(parent, ".fractallens-mp4-");
            file = directory.resolve("video.mp4");
        }

        @Override public void close() throws IOException {
            try {
                Files.deleteIfExists(file);
            } finally {
                Files.delete(directory);
            }
        }
    }
}
