package com.shangin.fractal.export;

import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.scene.JourneyVideo;
import com.shangin.fractal.scene.VideoRenderQuality;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static com.shangin.fractal.export.JuliaVideoFramePipeline.checkCancelled;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Blocking project I/O and offline CPU export. Call from a background thread. */
public final class JourneyExport {
    private JourneyExport() {}

    public static void save(JourneyVideo video, Path path) throws IOException {
        Path destination = path.toAbsolutePath();
        try (var staging = new StagedFile(destination.getParent(), ".journey-", "project.flj")) {
            Files.writeString(staging.file(), video.write());
            staging.publish(destination);
        }
    }

    public static JourneyVideo open(Path path) throws IOException {
        try (var input = Files.newInputStream(path)) {
            byte[] bytes = input.readNBytes(JourneyVideo.MAX_BYTES + 1);
            if (bytes.length > JourneyVideo.MAX_BYTES) throw new IOException("Journey exceeds 1 MiB.");
            return JourneyVideo.read(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    public static void validateSize(JourneyVideo video) {
        // Include the cached record buffer alongside the encoder and render-ahead arrays.
        AdaptivePngExportService.validateTarget(new RenderTarget(video.width(), video.height()), 76);
    }

    /**
     * Two renderable keyframes can still have an unrenderable camera position between them, for example
     * at the critical point of Burning Ship Julia, or need a wider frame than the window they came from.
     */
    static void validatePrecision(JourneyVideo video, BooleanSupplier cancelled) {
        for (int index = 0; index < video.frameCount(); index++) {
            checkCancelled(cancelled);
            var preset = video.fractalAt(index);
            if (preset.supportsDeepZoom()) continue;
            var viewport = video.sceneAt(index, cancelled).viewport();
            if (!preset.hasSufficientDirectPrecision(viewport, video.width(), video.height())) {
                throw new IllegalArgumentException("Frame " + (index + 1) + " of " + video.frameCount()
                        + " exceeds the precision limit of " + preset
                        + ". Use wider keyframes or a different camera path.");
            }
        }
    }

    public static void export(JourneyVideo video, Path path, BooleanSupplier cancelled,
                              Consumer<VideoExportProgress> progress) throws IOException, InterruptedException {
        validateSize(video);
        Path destination = path.toAbsolutePath().normalize();
        Path parent = destination.getParent();
        if (parent == null || !destination.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".gif")
                || !Files.isDirectory(parent)
                || (Files.exists(destination, NOFOLLOW_LINKS) && !Files.isRegularFile(destination, NOFOLLOW_LINKS)))
            throw new IOException("Choose a GIF file in an existing folder.");
        var stop = new AtomicBoolean();
        Thread coordinator = Thread.currentThread();
        BooleanSupplier abort = () -> stop.get() || cancelled.getAsBoolean()
                || coordinator.isInterrupted() || Thread.currentThread().isInterrupted();
        checkCancelled(abort);
        validatePrecision(video, abort);
        String project = video.write();
        int count = video.frameCount();
        var target = new RenderTarget(video.width(), video.height());
        boolean aa = video.quality() == VideoRenderQuality.ANTIALIASED;
        long budget = JuliaVideoGifExport.estimatedBytes(video.width(), video.height(), count);
        try (var staging = new StagedFile(parent, ".journey-", "video.gif")) {
            try (var cache = new JourneyFrames(destination, project, video.width() * video.height(), count, budget);
                 var writer = GifSequenceWriter.openJourney(staging.file(), video, project, abort);
                 var renderer = new AdaptivePngExportService();
                 var worker = Executors.newSingleThreadExecutor()) {
                try {
                    progress.accept(new VideoExportProgress(0, count, java.util.Optional.empty()));
                    JuliaVideoFramePipeline.renderSequence(count, writer, index -> {
                        checkCancelled(abort);
                        int[] saved = cache.load(index);
                        if (saved != null) return saved;
                        var pixels = renderer.renderVideoFrame(video.sceneAt(index, abort), target, aa, abort);
                        checkCancelled(abort);
                        cache.save(index, pixels);
                        return pixels;
                    }, worker, abort, progress);
                    checkCancelled(abort);
                    writer.finish(count);
                } finally {
                    stop.set(true);
                }
            }
            checkCancelled(() -> cancelled.getAsBoolean() || coordinator.isInterrupted());
            staging.publish(destination);
        }
    }
}
