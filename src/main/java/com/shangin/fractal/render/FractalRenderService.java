package com.shangin.fractal.render;

import com.shangin.fractal.gpu.GpuCapabilityReport;
import com.shangin.fractal.gpu.GpuRuntime;
import com.shangin.fractal.gpu.GpuRuntimeFactory;
import com.shangin.fractal.gpu.PaletteRecolorBackend;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * Owns the asynchronous render lifecycle, cancels superseded generations, and
 * batches worker progress before dispatching callbacks on a caller-provided executor.
 */
public final class FractalRenderService implements AutoCloseable {

    private final ExecutorService coordinator;
    private final RenderBackend backend;
    private final GpuRuntime gpuRuntime;
    private final RenderBudget.Share share;
    private final AtomicLong generation = new AtomicLong();
    private Future<?> currentRender;
    private RenderDiagnostics currentDiagnostics;
    private Consumer<RenderDiagnostics> diagnosticsListener;

    /** Opt-in only: called at submission; completion includes actual worker exits. */
    public synchronized void setDiagnosticsListener(Consumer<RenderDiagnostics> listener) {
        diagnosticsListener = listener;
    }

    private static final long PROGRESS_INTERVAL_MS = 16;

    private final ScheduledExecutorService progressScheduler;

    public FractalRenderService() {
        this(new RenderBudget().openShare());
    }

    /** The default backends on the workers of {@code share}, which this service owns and closes. */
    public FractalRenderService(RenderBudget.Share share) {
        this(GpuRuntimeFactory.createDefault(), share);
    }

    private FractalRenderService(GpuRuntime runtime, RenderBudget.Share share) {
        this(defaultBackend(runtime, share), runtime, progressScheduler(), share);
    }

    private static RenderBackend defaultBackend(GpuRuntime runtime, RenderBudget.Share share) {
        var perturbation = new MandelbrotPerturbationRenderBackend(share.newExecutor(), share.workerCount());
        share.onViewsChanged(views -> perturbation.limitReferenceCache(
                MandelbrotPerturbationRenderBackend.DEFAULT_REFERENCE_CACHE_BYTES / views));
        RenderBackend cpu = new PrecisionSelectingRenderBackend(
                new DirectDoubleRenderBackend(new ParallelFractalCalculator(share.newExecutor())),
                new PrecisionSelectingRenderBackend(perturbation,
                        new JuliaDeepZoomRenderBackend(share.newExecutor())));
        return Boolean.getBoolean("fractal.gpu.mandelbrot.enabled")
                ? new com.shangin.fractal.gpu.GpuMandelbrotRenderBackend(runtime, cpu) : cpu;
    }

    public FractalRenderService(RenderBackend backend) {
        this(backend, GpuRuntimeFactory.createDefault());
    }

    /**
     * The default backends, restoring empty frames from {@code store} and storing the
     * frames they complete. The service owns the store and closes it.
     */
    public static FractalRenderService withPersistentFrames(PersistentFrameStore store) {
        Objects.requireNonNull(store);
        GpuRuntime runtime = GpuRuntimeFactory.createDefault();
        RenderBudget.Share share = new RenderBudget().openShare();
        return new FractalRenderService(new PersistentFrameRenderBackend(defaultBackend(runtime, share), store),
                runtime, progressScheduler(), share);
    }

    /**
     * The runtime is owned here rather than by the controller or JavaFX surface.
     * Explicitly injected backends retain their selection policy.
     */
    public FractalRenderService(RenderBackend backend, GpuRuntime gpuRuntime) {
        this(backend, gpuRuntime, progressScheduler(), new RenderBudget().openShare());
    }

    private static ScheduledExecutorService progressScheduler() {
        return Executors.newSingleThreadScheduledExecutor(daemonThreadFactory("fractal-progress"));
    }

    FractalRenderService(RenderBackend backend, ScheduledExecutorService progressScheduler) {
        this(backend, GpuRuntimeFactory.createDefault(), progressScheduler, new RenderBudget().openShare());
    }

    private FractalRenderService(
            RenderBackend backend,
            GpuRuntime gpuRuntime,
            ScheduledExecutorService progressScheduler,
            RenderBudget.Share share
    ) {
        coordinator = Executors.newSingleThreadExecutor(daemonThreadFactory("fractal-render"));
        this.progressScheduler = Objects.requireNonNull(progressScheduler);
        this.backend = Objects.requireNonNull(backend);
        this.gpuRuntime = Objects.requireNonNull(gpuRuntime);
        this.share = Objects.requireNonNull(share);
    }

    /** Reference orbit cache limit of all views of a budget together. */
    public static long cacheLimitBytes() {
        return MandelbrotPerturbationRenderBackend.DEFAULT_REFERENCE_CACHE_BYTES;
    }

    /** The view's part of the render budget, for its other calculation work; closed with this service. */
    public RenderBudget.Share share() {
        return share;
    }

    /**
     * Antialiasing stored in an earlier launch with {@code frame}, when the latest render
     * restored that frame from the persistent frame store; handed out once.
     */
    public Optional<RetainedRefinement> takeRestoredRefinement(RenderFrame frame) {
        return backend instanceof PersistentFrameRenderBackend persistent
                ? persistent.takeRestoredRefinement(frame) : Optional.empty();
    }

    /** Stores a completed frame's finished antialiasing, when this service persists frames. */
    public void saveRefinementWhenSettled(RenderFrame frame, RetainedRefinement refinement) {
        if (backend instanceof PersistentFrameRenderBackend persistent) {
            persistent.saveRefinementWhenSettled(frame, refinement);
        }
    }

    /** Safe diagnostic snapshot for UI/logging; contains no native handles. */
    public GpuCapabilityReport gpuCapabilityReport() {
        return gpuRuntime.capabilityReport();
    }

    /**
     * Whether the runtime can currently run the approximate Julia preview kernel. Never
     * waits for native work, so the JavaFX thread may call it; the answer can be stale
     * and {@link #renderJuliaPreview} re-checks it.
     */
    public boolean isJuliaPreviewAvailable() {
        return gpuRuntime.isUsableSnapshotFor(com.shangin.fractal.gpu.GpuNumericCapability.FLOAT32);
    }

    /**
     * Runs the approximate Julia preview kernel synchronously; empty requests the CPU path.
     * The colors are a transient approximate frame, never a CPU-reference result.
     */
    public Optional<com.shangin.fractal.gpu.GpuJuliaPreviewResult> renderJuliaPreview(
            com.shangin.fractal.gpu.GpuJuliaPreviewRequest request) throws InterruptedException {
        return gpuRuntime.renderJuliaPreview(Objects.requireNonNull(request));
    }

    /**
     * Prepares the Julia preview kernel with a frame whose colors are discarded; see
     * {@link com.shangin.fractal.gpu.GpuRuntime#warmUpJuliaPreview}.
     */
    public boolean warmUpJuliaPreview(com.shangin.fractal.gpu.GpuJuliaPreviewRequest request)
            throws InterruptedException {
        return gpuRuntime.warmUpJuliaPreview(Objects.requireNonNull(request));
    }

    /** Shares the runtime-owned palette backend without exposing native handles. */
    public PaletteRecolorBackend paletteRecolorBackend() {
        return new PaletteRecolorBackend(gpuRuntime);
    }

    private static ThreadFactory daemonThreadFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger();

        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + counter.incrementAndGet());

            thread.setDaemon(true);

            return thread;
        };
    }

    /** Starts a render without collecting diagnostic timing information. */
    public void render(
            RenderFrame frame,
            Executor callbackExecutor,
            Consumer<RenderProgressBatch> onProgress,
            Consumer<RenderFrame> onSuccess,
            Consumer<Throwable> onError
    ) {
        submitRender(
                frame,
                false,
                callbackExecutor,
                onProgress,
                null,
                null,
                onSuccess,
                onError
        );
    }

    /**
     * Starts a render without diagnostic timings that, when this service persists frames and
     * {@code readStoredSamples} is set, also reads the AA samples stored for the frame once it
     * completes, for {@link #takeRestoredRefinement}. A cancelled render reads nothing.
     */
    public void render(
            RenderFrame frame,
            boolean readStoredSamples,
            Executor callbackExecutor,
            Consumer<RenderProgressBatch> onProgress,
            Consumer<RenderFrame> onSuccess,
            Consumer<Throwable> onError
    ) {
        submitRender(frame, readStoredSamples, callbackExecutor, onProgress, null, null, onSuccess, onError);
    }

    /** Starts a render and reports calculation and per-tile timings. */
    public synchronized void render(
            RenderFrame frame,
            Executor callbackExecutor,
            Consumer<RenderProgressBatch> onProgress,
            LongConsumer onCalculationComplete,
            Consumer<TileTimingStats> onTileTimingComplete,
            Consumer<RenderFrame> onSuccess,
            Consumer<Throwable> onError
    ) {
        Objects.requireNonNull(onCalculationComplete);
        Objects.requireNonNull(onTileTimingComplete);

        submitRender(
                frame,
                false,
                callbackExecutor,
                onProgress,
                onCalculationComplete,
                onTileTimingComplete,
                onSuccess,
                onError
        );
    }

    private synchronized void submitRender(
            RenderFrame frame,
            boolean readStoredSamples,
            Executor callbackExecutor,
            Consumer<RenderProgressBatch> onProgress,
            LongConsumer onCalculationComplete,
            Consumer<TileTimingStats> onTileTimingComplete,
            Consumer<RenderFrame> onSuccess,
            Consumer<Throwable> onError
    ) {
        markCancellationRequested();
        long renderId = generation.incrementAndGet();

        cancelCurrentFuture();

        RenderDiagnostics diagnostics = RenderDiagnostics.enabled() && diagnosticsListener != null
                ? new RenderDiagnostics(renderId) : null;
        currentDiagnostics = diagnostics;
        if (diagnostics != null) diagnosticsListener.accept(diagnostics);
        Runnable operation = () -> executeRender(renderId, frame, readStoredSamples, callbackExecutor, onProgress,
                onCalculationComplete, onTileTimingComplete, onSuccess, onError, diagnostics);
        if (diagnostics == null) currentRender = coordinator.submit(operation);
        else {
            var task = diagnostics.coordinatorTask(operation);
            currentRender = task;
            coordinator.execute(task);
        }
    }

    /** Cancels the active generation and suppresses any pending callbacks. */
    public synchronized void cancelCurrent() {
        markCancellationRequested();
        generation.incrementAndGet();

        cancelCurrentFuture();
    }

    private void executeRender(
            long renderId,
            RenderFrame frame,
            boolean readStoredSamples,
            Executor callbackExecutor,
            Consumer<RenderProgressBatch> onProgress,
            LongConsumer onCalculationComplete,
            Consumer<TileTimingStats> onTileTimingComplete,
            Consumer<RenderFrame> onSuccess,
            Consumer<Throwable> onError,
            RenderDiagnostics diagnostics
    ) {
        ProgressBatcher progressBatcher =
                new ProgressBatcher(
                        renderId,
                        frame,
                        callbackExecutor,
                        onProgress
                );

        try {

            long calculationStart = onCalculationComplete == null
                    ? 0L
                    : System.nanoTime();

            RenderFrame resultFrame;

            java.util.function.BooleanSupplier cancelled = diagnostics == null ? () -> shouldCancel(renderId) : () -> {
                boolean value = shouldCancel(renderId);
                if (value) diagnostics.cancellationObserved();
                return value;
            };
            RenderDiagnostics.mark("backend_start");
            try {
                resultFrame = backend.render(frame, cancelled, progressBatcher::add, onTileTimingComplete);
            } finally {
                if (diagnostics != null) diagnostics.backendExited();
            }

            if (shouldCancel(renderId)) {
                progressBatcher.cancel();
                return;
            }

            if (!resultFrame.isComplete()) {
                throw new IllegalStateException(
                        "Completed render contains invalid pixels"
                );
            }

            if (readStoredSamples && backend instanceof PersistentFrameRenderBackend persistent) {
                persistent.readStoredSamples(resultFrame, cancelled);
                if (shouldCancel(renderId)) {
                    progressBatcher.cancel();
                    return;
                }
            }

            if (onCalculationComplete != null) {
                onCalculationComplete.accept(
                        System.nanoTime() - calculationStart
                );
            }

            progressBatcher.finish(() -> onSuccess.accept(resultFrame));

        } catch (InterruptedException e) {
            RenderDiagnostics.mark("coordinator_interrupt_observed");
            progressBatcher.cancel();

            Thread.currentThread().interrupt();

        } catch (RuntimeException e) {
            progressBatcher.cancel();

            if (shouldCancel(renderId)) {
                return;
            }

            callbackExecutor.execute(() -> {
                if (isCurrent(renderId)) {
                    onError.accept(e);
                }
            });
        }
    }

    private void markCancellationRequested() {
        // Record before invalidating the generation: workers can observe that immediately.
        if (currentRender != null && !currentRender.isDone() && currentDiagnostics != null) currentDiagnostics.cancelled();
    }

    private void cancelCurrentFuture() {
        Future<?> render = currentRender;
        currentRender = null;

        if (render != null && !render.isDone()) {
            render.cancel(true);
        }
        currentDiagnostics = null;
    }

    private boolean isCurrent(long renderId) {
        return renderId == generation.get();
    }

    private boolean shouldCancel(long renderId) {
        return !isCurrent(renderId) || Thread.currentThread().isInterrupted();
    }

    /** Whether the configured backends can render the job; selection is cheap and side-effect free. */
    public boolean supports(RenderJob job) {
        return backend.supports(Objects.requireNonNull(job));
    }

    @Override
    public synchronized void close() {
        markCancellationRequested();
        generation.incrementAndGet();

        cancelCurrentFuture();

        coordinator.shutdownNow();
        progressScheduler.shutdownNow();

        try {
            backend.close();
        } finally {
            try {
                gpuRuntime.close();
            } finally {
                share.close();
            }
        }
    }

    private final class ProgressBatcher {

        private final long renderId;
        private final Executor callbackExecutor;
        private final Consumer<RenderProgressBatch> onProgress;

        private final ConcurrentLinkedQueue<RenderRegion> pendingRegions =
                new ConcurrentLinkedQueue<>();

        private final AtomicBoolean flushScheduled =
                new AtomicBoolean();

        private final AtomicBoolean firstFlush = new AtomicBoolean(true);

        private final RenderFrame renderFrame;

        private boolean finished;

        private ProgressBatcher(
                long renderId,
                RenderFrame renderFrame,
                Executor callbackExecutor,
                Consumer<RenderProgressBatch> onProgress
        ) {
            this.renderId = renderId;
            this.renderFrame = Objects.requireNonNull(renderFrame);
            this.callbackExecutor = callbackExecutor;
            this.onProgress = onProgress;
        }

        void add(RenderRegion region) {
            if (shouldCancel(renderId)) {
                return;
            }

            pendingRegions.add(region);

            scheduleFlush();
        }

        private void scheduleFlush() {
            if (!flushScheduled.compareAndSet(
                    false,
                    true
            )) {
                return;
            }

            progressScheduler.schedule(
                    this::flush,
                    // Do not hold the first ready pixels for a batching interval.
                    firstFlush.getAndSet(false) ? 0L : PROGRESS_INTERVAL_MS,
                    TimeUnit.MILLISECONDS
            );
        }

        private synchronized void flush() {
            flushScheduled.set(false);

            if (finished || !isCurrent(renderId)) {
                pendingRegions.clear();
                return;
            }

            List<RenderRegion> regions =
                    drainRegions();

            if (!regions.isEmpty()) {
                dispatchProgress(regions);
            }

            if (!pendingRegions.isEmpty()) {
                scheduleFlush();
            }
        }

        private void dispatchProgress(
                List<RenderRegion> regions
        ) {
            RenderProgressBatch progress =
                    new RenderProgressBatch(
                            renderFrame,
                            regions
                    );

            callbackExecutor.execute(() -> {
                if (isCurrent(renderId)) {
                    onProgress.accept(progress);
                }
            });
        }

        private List<RenderRegion> drainRegions() {
            List<RenderRegion> regions =
                    new ArrayList<>();

            RenderRegion region;

            while ((region = pendingRegions.poll()) != null) {
                regions.add(region);
            }

            return regions;
        }

        synchronized void finish(Runnable onFinished) {
            if (finished) {
                return;
            }

            finished = true;

            List<RenderRegion> regions = drainRegions();

            callbackExecutor.execute(() -> {
                if (!isCurrent(renderId)) {
                    return;
                }

                if (!regions.isEmpty()) {
                    onProgress.accept(
                            new RenderProgressBatch(
                                    renderFrame,
                                    regions
                            )
                    );
                }
                onFinished.run();
            });
        }

        synchronized void cancel() {
            finished = true;
            pendingRegions.clear();
        }
    }

}
