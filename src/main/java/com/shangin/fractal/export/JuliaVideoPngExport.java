package com.shangin.fractal.export;

import com.shangin.fractal.render.JuliaVideoBoundaryField;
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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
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

    /** Counts frames already published or kept on resume. The estimate starts after a new frame completes. */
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
        Objects.requireNonNull(video);
        Objects.requireNonNull(destination);
        Objects.requireNonNull(cancelled);
        Objects.requireNonNull(onProgress);
        if (video.format() != VideoFormat.PNG_SEQUENCE || video.quality() == VideoRenderQuality.FAST_GPU_DRAFT) {
            throw new IllegalArgumentException("CPU video export requires PNG sequence and Base or Antialiased quality");
        }

        boolean antialias = video.quality() == VideoRenderQuality.ANTIALIASED;
        var target = new RenderTarget(video.width(), video.height());
        validateSize(video);
        var manifest = JuliaVideoJobManifest.create(video, antialias ? AdaptivePngExportService.ALGORITHM_VERSION : null);

        var stop = new AtomicBoolean();
        Thread coordinator = Thread.currentThread();
        BooleanSupplier shouldStop = () -> stop.get() || coordinator.isInterrupted()
                || Thread.currentThread().isInterrupted() || cancelled.getAsBoolean();
        try (var writer = PngSequenceWriter.open(destination, manifest, resume, shouldStop)) {
            int total = video.frameCount();
            int alreadyComplete = writer.completedCount();
            if (alreadyComplete == total) {
                checkCancelled(shouldStop);
                onProgress.accept(new Progress(total, total, Optional.of(Duration.ZERO)));
                return;
            }

            var settings = video.timing().boundaryField();
            var field = settings == null ? null : JuliaVideoBoundaryField.compute(settings, shouldStop);
            checkCancelled(shouldStop);
            var timeline = JuliaVideoTimeline.of(video, field);
            checkCancelled(shouldStop);
            writer.begin();
            onProgress.accept(new Progress(alreadyComplete, total, Optional.empty()));

            try (var renderer = rendererFactory.get(); var worker = Executors.newSingleThreadExecutor()) {
                try {
                    renderSequence(timeline, target, antialias, writer, renderer, worker,
                            alreadyComplete, shouldStop, onProgress);
                } finally {
                    // Signal the producer before joining it, including when publication or a callback fails.
                    stop.set(true);
                }
            }
        }
    }

    /** Checks the CPU PNG sequence frame size against its working memory budget. */
    public static void validateSize(JuliaVideo video) {
        // A second ARGB render output may be ready while the current frame is being encoded.
        AdaptivePngExportService.validateTarget(new RenderTarget(video.width(), video.height()), 64 + Integer.BYTES);
    }

    private static void renderSequence(JuliaVideoTimeline timeline, RenderTarget target, boolean antialias,
                                       PngSequenceWriter writer, AdaptivePngExportService renderer,
                                       ExecutorService worker, int alreadyComplete, BooleanSupplier cancelled,
                                       Consumer<Progress> onProgress) throws IOException, InterruptedException {
        int total = timeline.frameCount();
        int completed = alreadyComplete;
        long start = System.nanoTime();
        checkCancelled(cancelled);
        int frame = writer.nextMissing(0);
        Future<int[]> pending = submit(worker, renderer, timeline, target, antialias, frame, cancelled);
        while (true) {
            int[] pixels = awaitFrame(pending);
            checkCancelled(cancelled);
            int next = writer.nextMissing(frame + 1);
            // Submit at most one frame ahead. Render completion can never build up an unbounded queue.
            if (next < total) pending = submit(worker, renderer, timeline, target, antialias, next, cancelled);
            writer.writeFrame(frame, pixels);
            completed++;
            checkCancelled(cancelled);
            long elapsed = System.nanoTime() - start;
            long remaining = (long) ((double) elapsed / (completed - alreadyComplete) * (total - completed));
            onProgress.accept(new Progress(completed, total, Optional.of(Duration.ofNanos(remaining))));
            if (next >= total) return;
            frame = next;
        }
    }

    private static Future<int[]> submit(ExecutorService worker, AdaptivePngExportService renderer,
                                        JuliaVideoTimeline timeline, RenderTarget target, boolean antialias,
                                        int frame, BooleanSupplier cancelled) {
        return worker.submit(() -> renderer.renderVideoFrame(timeline.sceneAt(frame), target, antialias, cancelled));
    }

    private static int[] awaitFrame(Future<int[]> pending) throws IOException, InterruptedException {
        try {
            return pending.get();
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof ExecutionException workerFailure) cause = workerFailure.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            if (cause instanceof InterruptedException interrupted) throw interrupted;
            throw new IOException("Could not render a Julia video frame", cause);
        }
    }

    private static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) throw new CancellationException();
    }
}
