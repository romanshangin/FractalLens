package com.shangin.fractal.export;

import com.shangin.fractal.render.JuliaVideoBoundaryField;
import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.scene.FractalScene;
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

/** Shares the bounded frame rendering pipeline between the file formats and render qualities. */
final class JuliaVideoFramePipeline {
    private JuliaVideoFramePipeline() {}

    /** Renders the frames of one job on the pipeline's single render worker. */
    interface FrameRenderer extends AutoCloseable {
        /**
         * Checks the whole timeline before any frame renders.
         *
         * @throws CancellationException when {@code cancelled} becomes true during the check
         */
        default void prepare(JuliaVideoTimeline timeline, BooleanSupplier cancelled) {}

        /** ARGB pixels of one frame, owned by the caller. */
        int[] render(FractalScene scene, BooleanSupplier cancelled) throws Exception;

        @Override void close();

        /** CPU frames of the standalone PNG export: its base pass, and adaptive AA with {@code antialias}. */
        static FrameRenderer cpu(AdaptivePngExportService renderer, RenderTarget target, boolean antialias) {
            return new FrameRenderer() {
                @Override public int[] render(FractalScene scene, BooleanSupplier cancelled) throws Exception {
                    return renderer.renderVideoFrame(scene, target, antialias, cancelled);
                }

                @Override public void close() {
                    renderer.close();
                }
            };
        }
    }

    /** CPU frames for the video's Base or Antialiased quality. */
    static Supplier<FrameRenderer> cpu(JuliaVideo video, Supplier<AdaptivePngExportService> rendererFactory) {
        var target = new RenderTarget(video.width(), video.height());
        boolean antialias = video.quality() == VideoRenderQuality.ANTIALIASED;
        return () -> FrameRenderer.cpu(rendererFactory.get(), target, antialias);
    }

    /** Receives every frame exactly once, in timeline order, on the coordinating thread. */
    interface FrameWriter {
        void writeFrame(int frame, int[] pixels) throws IOException, InterruptedException;
    }

    /**
     * The video's timeline, after computing its boundary field when the timing needs one.
     * Blocks; call off the JavaFX thread.
     */
    static JuliaVideoTimeline timeline(JuliaVideo video, BooleanSupplier cancelled) throws InterruptedException {
        var settings = video.timing().boundaryField();
        var field = settings == null ? null : JuliaVideoBoundaryField.compute(settings, cancelled);
        checkCancelled(cancelled);
        var timeline = JuliaVideoTimeline.of(video, field);
        checkCancelled(cancelled);
        return timeline;
    }

    static void render(JuliaVideo video, FrameWriter writer, Supplier<FrameRenderer> rendererFactory,
                       BooleanSupplier cancelled, Consumer<VideoExportProgress> onProgress)
            throws IOException, InterruptedException {
        render(video, null, writer, rendererFactory, cancelled, onProgress);
    }

    /** @param timeline the video's timeline if the caller already built it, otherwise {@code null} */
    static void render(JuliaVideo video, JuliaVideoTimeline timeline, FrameWriter writer,
                       Supplier<FrameRenderer> rendererFactory, BooleanSupplier cancelled,
                       Consumer<VideoExportProgress> onProgress) throws IOException, InterruptedException {
        var stop = new AtomicBoolean();
        Thread coordinator = Thread.currentThread();
        BooleanSupplier shouldStop = () -> stop.get() || coordinator.isInterrupted()
                || Thread.currentThread().isInterrupted() || cancelled.getAsBoolean();
        int total = video.frameCount();

        if (timeline == null) timeline = timeline(video, shouldStop);
        else if (!timeline.video().equals(video)) throw new IllegalArgumentException("The timeline is another video's");

        try (var renderer = rendererFactory.get(); var worker = Executors.newSingleThreadExecutor()) {
            try {
                renderer.prepare(timeline, shouldStop);
                checkCancelled(shouldStop);
                onProgress.accept(new VideoExportProgress(0, total, Optional.empty()));
                renderSequence(timeline, writer, renderer, worker, shouldStop, onProgress);
            } finally {
                // Signal the producer before joining it, including when publication or a callback fails.
                stop.set(true);
            }
        }
    }

    private static void renderSequence(JuliaVideoTimeline timeline, FrameWriter writer, FrameRenderer renderer,
                                       ExecutorService worker, BooleanSupplier cancelled,
                                       Consumer<VideoExportProgress> onProgress) throws IOException, InterruptedException {
        int total = timeline.frameCount();
        long start = System.nanoTime();
        checkCancelled(cancelled);
        Future<int[]> pending = submit(worker, renderer, timeline, 0, cancelled);
        for (int frame = 0; frame < total; frame++) {
            int[] pixels = awaitFrame(pending);
            checkCancelled(cancelled);
            // Submit at most one frame ahead. Render completion can never build up an unbounded queue.
            if (frame + 1 < total) pending = submit(worker, renderer, timeline, frame + 1, cancelled);
            writer.writeFrame(frame, pixels);
            int completed = frame + 1;
            checkCancelled(cancelled);
            long elapsed = System.nanoTime() - start;
            long remaining = (long) ((double) elapsed / completed * (total - completed));
            onProgress.accept(new VideoExportProgress(completed, total, Optional.of(Duration.ofNanos(remaining))));
        }
    }

    private static Future<int[]> submit(ExecutorService worker, FrameRenderer renderer,
                                        JuliaVideoTimeline timeline, int frame, BooleanSupplier cancelled) {
        return worker.submit(() -> renderer.render(timeline.sceneAt(frame), cancelled));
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
            if (cause instanceof IOException io) throw io;
            throw new IOException("Could not render a Julia video frame", cause);
        }
    }

    static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) throw new CancellationException();
    }
}
