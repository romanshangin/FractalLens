package com.shangin.fractal.export;

import com.shangin.fractal.render.JuliaVideoBoundaryField;
import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoTimeline;
import com.shangin.fractal.scene.VideoRenderQuality;

import java.io.IOException;
import java.time.Duration;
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

/** Shares the bounded CPU rendering pipeline between the file formats. */
final class JuliaVideoCpuExport {
    private JuliaVideoCpuExport() {}

    /** Receives every frame exactly once, in timeline order, on the coordinating thread. */
    interface FrameWriter {
        void writeFrame(int frame, int[] pixels) throws IOException, InterruptedException;
    }

    static void render(JuliaVideo video, FrameWriter writer,
                       Supplier<AdaptivePngExportService> rendererFactory,
                       BooleanSupplier cancelled, Consumer<VideoExportProgress> onProgress)
            throws IOException, InterruptedException {
        boolean antialias = video.quality() == VideoRenderQuality.ANTIALIASED;
        var target = new RenderTarget(video.width(), video.height());
        var stop = new AtomicBoolean();
        Thread coordinator = Thread.currentThread();
        BooleanSupplier shouldStop = () -> stop.get() || coordinator.isInterrupted()
                || Thread.currentThread().isInterrupted() || cancelled.getAsBoolean();
        int total = video.frameCount();

        var settings = video.timing().boundaryField();
        var field = settings == null ? null : JuliaVideoBoundaryField.compute(settings, shouldStop);
        checkCancelled(shouldStop);
        var timeline = JuliaVideoTimeline.of(video, field);
        checkCancelled(shouldStop);
        onProgress.accept(new VideoExportProgress(0, total, Optional.empty()));

        try (var renderer = rendererFactory.get(); var worker = Executors.newSingleThreadExecutor()) {
            try {
                renderSequence(timeline, target, antialias, writer, renderer, worker, shouldStop, onProgress);
            } finally {
                // Signal the producer before joining it, including when publication or a callback fails.
                stop.set(true);
            }
        }
    }

    private static void renderSequence(JuliaVideoTimeline timeline, RenderTarget target, boolean antialias,
                                       FrameWriter writer, AdaptivePngExportService renderer,
                                       ExecutorService worker, BooleanSupplier cancelled,
                                       Consumer<VideoExportProgress> onProgress) throws IOException, InterruptedException {
        int total = timeline.frameCount();
        long start = System.nanoTime();
        checkCancelled(cancelled);
        Future<int[]> pending = submit(worker, renderer, timeline, target, antialias, 0, cancelled);
        for (int frame = 0; frame < total; frame++) {
            int[] pixels = awaitFrame(pending);
            checkCancelled(cancelled);
            // Submit at most one frame ahead. Render completion can never build up an unbounded queue.
            if (frame + 1 < total) {
                pending = submit(worker, renderer, timeline, target, antialias, frame + 1, cancelled);
            }
            writer.writeFrame(frame, pixels);
            int completed = frame + 1;
            checkCancelled(cancelled);
            long elapsed = System.nanoTime() - start;
            long remaining = (long) ((double) elapsed / completed * (total - completed));
            onProgress.accept(new VideoExportProgress(completed, total, Optional.of(Duration.ofNanos(remaining))));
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

    static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) throw new CancellationException();
    }
}
