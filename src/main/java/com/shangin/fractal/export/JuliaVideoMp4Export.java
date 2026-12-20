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
        return estimatedBytes(video.frameCount(), video.framesPerSecond(), averageBitrate);
    }

    private static long estimatedBytes(int frames, int fps, int averageBitrate) {
        // The target bitrate is approximate; leave space for the MP4 container and manifest.
        return Math.ceilDiv((long) frames * averageBitrate, (long) fps * Byte.SIZE) + 2_097_152;
    }

    /**
     * Runs on a background caller. Cancellation drains rendering and encoding before removing staging files.
     * If the system encoder stalls, the caller returns after a bounded wait, the staging files stay until
     * the encoder stops, and further exports are refused meanwhile.
     */
    public static void export(JuliaVideo video, Path requested, int averageBitrate, BooleanSupplier cancelled,
                              Consumer<VideoExportProgress> onProgress)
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
                              BooleanSupplier cancelled, Consumer<VideoExportProgress> onProgress)
            throws IOException, InterruptedException {
        export(video, gpuDraft, requested, averageBitrate, cancelled, onProgress, null);
    }

    static void export(JuliaVideo video, JuliaVideoGpuDraft gpuDraft, Path requested, int averageBitrate,
                       BooleanSupplier cancelled, Consumer<VideoExportProgress> onProgress,
                       JuliaVideoStorage.Space space)
            throws IOException, InterruptedException {
        Objects.requireNonNull(video);
        Objects.requireNonNull(cancelled);
        Objects.requireNonNull(onProgress);
        if (video.format() == VideoFormat.GIF) {
            throw new IllegalArgumentException("MP4 export requires an MP4 format");
        }
        JuliaVideoGpuDraft.requireDraft(video, gpuDraft);
        String unavailable = unavailableReason();
        if (!unavailable.isEmpty()) throw new IOException(unavailable);
        if (EncoderRelease.anyStalled()) {
            throw new IOException("The macOS video encoder is still stopping an earlier export. "
                    + "Try again later, or restart FractalLens.");
        }
        validateSize(video);
        String aa = video.quality() == VideoRenderQuality.ANTIALIASED
                ? AdaptivePngExportService.ALGORITHM_VERSION : null;
        BooleanSupplier shouldStop = () -> Thread.currentThread().isInterrupted() || cancelled.getAsBoolean();
        var manifest = new JuliaVideoJobManifest(video, JuliaVideoTimeline.algorithmFor(video), aa, averageBitrate,
                gpuDraft == null ? null : gpuDraft.manifestEntry(shouldStop));
        checkCancelled(shouldStop);
        Path destination = requested.toAbsolutePath().normalize();
        Path parent = destination.getParent();
        if (parent == null || !Files.isDirectory(parent)
                || (Files.exists(destination, NOFOLLOW_LINKS) && !Files.isRegularFile(destination, NOFOLLOW_LINKS))) {
            throw new IOException("Choose an MP4 file in an existing folder.");
        }
        var storage = JuliaVideoStorage.check(parent, video.frameCount(),
                remaining -> estimatedBytes(remaining, video.framesPerSecond(), averageBitrate), space);
        try (var staging = new StagedFile(parent, ".fractallens-mp4-", "video.mp4")) {
            // Open and preflight the chosen settings before computing the timeline or rendering any frames.
            try (var writer = MacMp4Writer.open(staging.file(), manifest, shouldStop)) {
                staging.retainUntil(writer.released());
                JuliaVideoFramePipeline.render(video, storage.guard(writer),
                        JuliaVideoFramePipeline.renderers(video, gpuDraft, AdaptivePngExportService::new), shouldStop, onProgress);
                writer.finish(video.frameCount());
            }
            checkCancelled(shouldStop);
            staging.publish(destination);
        }
    }
}
