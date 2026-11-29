package com.shangin.fractal.export;

import com.shangin.fractal.export.JuliaVideoPngExport.Progress;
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

    interface FrameWriter {
        int completedCount();
        int nextMissing(int from);
        void begin() throws IOException;
        void writeFrame(int frame, int[] pixels) throws IOException, InterruptedException;
    }

    static void render(JuliaVideo video, FrameWriter writer,
                       Supplier<AdaptivePngExportService> rendererFactory,
                       BooleanSupplier cancelled, Consumer<Progress> onProgress)
            throws IOException, InterruptedException {
        boolean antialias = video.quality() == VideoRenderQuality.ANTIALIASED;
        var target = new RenderTarget(video.width(), video.height());
        var stop = new AtomicBoolean();
        Thread coordinator = Thread.currentThread();
        BooleanSupplier shouldStop = () -> stop.get() || coordinator.isInterrupted()
                || Thread.currentThread().isInterrupted() || cancelled.getAsBoolean();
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

    private static void renderSequence(JuliaVideoTimeline timeline, RenderTarget target, boolean antialias,
                                       FrameWriter writer, AdaptivePngExportService renderer,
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

    static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) throw new CancellationException();
    }
}
