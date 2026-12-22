package com.shangin.fractal.ui;

import com.shangin.fractal.app.FractalLauncher;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.FractalRenderService;
import com.shangin.fractal.render.RenderBudget;
import com.shangin.fractal.scene.AntialiasSettings;
import com.shangin.fractal.scene.ColoringSettings;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.InteractiveRenderMode;
import com.shangin.fractal.scene.IterationSettings;
import com.shangin.fractal.scene.JuliaParameters;
import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Scene;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.ZoomEvent;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Drives the comparison-mode workload: the production handlers of one {@link FractalView}
 * alone, or of several views side by side with the same gestures at the same time. The views share one
 * {@link RenderBudget}.
 * Input is synthetic JavaFX dispatch and times end at software publication and post-layout
 * boundaries, so hardware input delivery and panel scanout are excluded.
 */
public final class ComparisonBudgetBenchmark {
    private static final String PREFIX = "fractal.comparison.";
    private static final int STEP_MILLIS = 16;
    /** Lets the zoom's debounced render start before the drag supersedes it. */
    private static final int INTERRUPT_MILLIS = 150;
    private static final List<String> STEPS = List.of("pinch-in", "drag", "zoom-then-drag");
    private static final Set<String> PUBLICATIONS =
            Set.of("preview_publish", "base_publish", "aa_publish", "complete");
    /**
     * Thread name prefixes of everything that calculates or colors samples for a view on the CPU.
     * Coordinators calculate reference orbits and join parallel coloring. The first match counts.
     */
    private static final List<String> POOLS = List.of("fractal-worker-", "mandelbrot-perturbation-",
            "julia-deep-", "fractal-aa-worker-", "fractal-wide-preview",
            "fractal-render-", "fractal-aa-", "fractal-recolor", "ForkJoinPool.commonPool-");
    /** Shared by the whole JVM, so its threads outlive the views. */
    private static final String COMMON_POOL = "ForkJoinPool.commonPool-";
    private static volatile Throwable failure;

    private final List<String> names = List.of(System.getProperty(PREFIX + "views", "mandelbrot").split(","));
    private final List<FractalView> views = new ArrayList<>();
    /** Publications of each view that the next post-layout pulse makes visible. */
    private final List<List<InteractionLatency.Event>> pendingPulse = new ArrayList<>();
    private final List<String> rows = new ArrayList<>();
    private Stage stage;

    public static void main(String[] args) {
        FractalLauncher.launch(BenchmarkApplication.class, args);
        if (failure != null) throw new IllegalStateException("Comparison budget benchmark failed", failure);
    }

    private static FractalScene scene(String name) {
        return switch (name) {
            case "mandelbrot" -> scene(FractalPreset.MANDELBROT,
                    new Viewport("-0.743643887037151", "0.13182590420533", "0.024"),
                    new IterationSettings(1000, 0), InteractiveRenderMode.REFINED);
            case "julia" -> scene(FractalPreset.JULIA, new Viewport("0.2", "0.1", "0.6"),
                    new IterationSettings(1000, 0), InteractiveRenderMode.FAST);
            case "deep" -> scene(FractalPreset.MANDELBROT,
                    new Viewport("-0.8317528516858322713653476366999", "0.207813754242134522471317257011028", "1.6E-13"),
                    new IterationSettings(300, 50), InteractiveRenderMode.REFINED);
            default -> throw new IllegalArgumentException("Unknown view " + name);
        };
    }

    private static FractalScene scene(FractalPreset preset, Viewport viewport, IterationSettings iterations,
                                      InteractiveRenderMode mode) {
        return new FractalScene(preset, viewport, iterations, new ColoringSettings(PalettePreset.ICE),
                new AntialiasSettings(mode), new JuliaParameters(-0.8, 0.156));
    }

    private void start(Stage stage) {
        this.stage = stage;
        String[] size = System.getProperty(PREFIX + "size", "600x760").split("x");
        HBox root = new HBox();
        RenderBudget budget = new RenderBudget();
        for (String name : names) {
            FractalView view = new FractalView(scene(name), true,
                    new FractalRenderService(budget.openShare()));
            view.setMinSize(Integer.parseInt(size[0]), Integer.parseInt(size[1]));
            view.setPrefSize(Integer.parseInt(size[0]), Integer.parseInt(size[1]));
            view.setMaxSize(Integer.parseInt(size[0]), Integer.parseInt(size[1]));
            views.add(view);
            pendingPulse.add(new ArrayList<>());
        }
        root.getChildren().addAll(views);
        Scene scene = new Scene(root);
        scene.addPostLayoutPulseListener(() -> {
            for (int i = 0; i < views.size(); i++) {
                for (var event : pendingPulse.get(i)) views.get(i).latency().observed(event, "_post_layout");
                pendingPulse.get(i).clear();
            }
        });
        stage.setTitle("FractalLens — Comparison Budget Benchmark");
        stage.setScene(scene);
        stage.setResizable(false);
        stage.setAlwaysOnTop(true);
        stage.show();
        stage.toFront();
        new Thread(() -> run(size), "comparison-budget-driver").start();
    }

    private void run(String[] size) {
        Path output = Path.of(System.getProperty(PREFIX + "output", "target/comparison-budget.csv"));
        boolean resources = Boolean.getBoolean(PREFIX + "resources");
        ResourceSampler sampler = new ResourceSampler();
        try {
            int samples = Integer.getInteger(PREFIX + "samples", 7);
            int warmups = Integer.getInteger(PREFIX + "warmup", 1);
            if (samples < 1 || warmups < 0) throw new IllegalArgumentException("Invalid sample counts");
            if (resources) sampler.start();
            awaitIdle();
            for (FractalView view : views) {
                String actual = fx(() -> view.getWidth() + "x" + view.getHeight());
                if (!actual.equals(Double.parseDouble(size[0]) + "x" + Double.parseDouble(size[1]))) {
                    throw new IllegalStateException("View did not reach " + String.join("x", size) + "; it is " + actual);
                }
            }
            rows.add("# Java=" + System.getProperty("java.version") + "; JavaFX=" + System.getProperty("javafx.runtime.version")
                    + "; os=" + System.getProperty("os.name") + " " + System.getProperty("os.version")
                    + "; arch=" + System.getProperty("os.arch")
                    + "; processors=" + Runtime.getRuntime().availableProcessors()
                    + "; maxHeap=" + Runtime.getRuntime().maxMemory()
                    + "; outputScale=" + fx(() -> stage.getOutputScaleX()) + "; resources=" + resources);
            rows.add("view,step,phase,trial,input,render,stage,nanos,duration_nanos");
            for (int trial = -warmups; trial < samples; trial++) {
                // A distinct start per trial, so no trial returns to a frame an earlier one cached.
                BigDecimal offset = new BigDecimal("0.0137").multiply(BigDecimal.valueOf(trial + warmups));
                fx(() -> {
                    for (int i = 0; i < views.size(); i++) {
                        Viewport start = scene(names.get(i)).viewport();
                        views.get(i).goTo(start.pan(start.scaleExact().multiply(offset), BigDecimal.ZERO));
                    }
                    return null;
                });
                awaitIdle();
                for (String step : STEPS) step(step, trial);
            }
            if (resources) {
                sampler.finish(rows);
                rows.add("# live_heap_bytes=" + liveHeap());
            }
        } catch (Throwable error) {
            failure = error;
            error.printStackTrace();
            rows.add("# FAILED: " + error);
        } finally {
            sampler.executor.shutdownNow();
            try {
                long closing = System.nanoTime();
                fx(() -> { views.forEach(FractalView::close); return null; });
                if (failure == null) awaitWorkerExit(closing + TimeUnit.SECONDS.toNanos(30));
                rows.add("# workers_exited_after_close_nanos=" + (System.nanoTime() - closing));
                if (output.toAbsolutePath().getParent() != null) Files.createDirectories(output.toAbsolutePath().getParent());
            } catch (Exception error) {
                if (failure == null) failure = error;
                error.printStackTrace();
                rows.add("# FAILED: " + error);
            }
            try { Files.write(output, rows); }
            catch (Exception error) { failure = error; error.printStackTrace(); }
            Platform.runLater(() -> { stage.close(); Platform.exit(); });
        }
    }

    private void step(String step, int trial) throws Exception {
        fx(() -> {
            for (int i = 0; i < views.size(); i++) {
                List<InteractionLatency.Event> pending = pendingPulse.get(i);
                pending.clear();
                views.get(i).latency().arm(event -> {
                    if (PUBLICATIONS.contains(event.stage())) pending.add(event);
                });
            }
            return null;
        });
        perform(step);
        awaitIdle();
        Thread.sleep(50);
        List<List<InteractionLatency.Event>> recorded = fx(() ->
                views.stream().map(view -> view.latency().stop()).toList());
        for (int i = 0; i < views.size(); i++) {
            var events = recorded.get(i);
            long lastInput = events.stream().filter(e -> e.stage().startsWith("input_"))
                    .mapToLong(InteractionLatency.Event::input).max().orElseThrow();
            if (events.stream().noneMatch(e -> e.stage().equals("complete") && e.input() == lastInput)) {
                throw new IllegalStateException(names.get(i) + "/" + step + " did not complete its last input");
            }
            String prefix = names.get(i) + "," + step + "," + (trial < 0 ? "warmup" : "sample") + "," + trial + ",";
            for (var event : events) {
                rows.add(prefix + event.input() + "," + event.render() + "," + event.stage() + ","
                        + event.nanos() + "," + event.durationNanos());
            }
        }
        if (trial == 0) {
            for (int i = 0; i < views.size(); i++) {
                FractalView view = views.get(i);
                rows.add("# fixture=" + names.get(i) + "/" + step + "; " + fx(view::latencyFixture));
            }
        }
    }

    private void perform(String step) throws Exception {
        switch (step) {
            case "pinch-in" -> pinch(1.03);
            case "drag" -> drag(16, 10);
            case "zoom-then-drag" -> {
                for (int i = 0; i < 3; i++) {
                    each(view -> wheel(view, 40));
                    Thread.sleep(STEP_MILLIS);
                }
                Thread.sleep(INTERRUPT_MILLIS);
                drag(-16, -10);
            }
            default -> throw new IllegalArgumentException("Unknown step " + step);
        }
    }

    private void pinch(double factor) throws Exception {
        each(view -> zoom(view, ZoomEvent.ZOOM_STARTED, 1));
        for (int i = 0; i < 6; i++) {
            each(view -> zoom(view, ZoomEvent.ZOOM, factor));
            Thread.sleep(STEP_MILLIS);
        }
        each(view -> zoom(view, ZoomEvent.ZOOM_FINISHED, 1));
    }

    private void drag(int dx, int dy) throws Exception {
        each(view -> mouse(view, MouseEvent.MOUSE_PRESSED, 0, 0, true));
        for (int i = 1; i <= 6; i++) {
            int step = i;
            each(view -> mouse(view, MouseEvent.MOUSE_DRAGGED, dx * step, dy * step, true));
            Thread.sleep(STEP_MILLIS);
        }
        each(view -> mouse(view, MouseEvent.MOUSE_RELEASED, dx * 6, dy * 6, false));
    }

    /** Sends one gesture update to every view in the same FX task. */
    private void each(java.util.function.Consumer<FractalView> action) throws Exception {
        fx(() -> { views.forEach(action); return null; });
    }

    /** Synthetic events without a pick result carry scene coordinates. */
    private static Point2D center(FractalView view) {
        return view.localToScene(view.getWidth() / 2, view.getHeight() / 2);
    }

    private static void wheel(FractalView view, double dy) {
        Point2D at = center(view);
        Event.fireEvent(view, new ScrollEvent(ScrollEvent.SCROLL, at.getX(), at.getY(), 0, 0,
                false, false, false, false, false, false, 0, dy, 0, dy,
                ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
    }

    private static void zoom(FractalView view, EventType<ZoomEvent> type, double factor) {
        Point2D at = center(view);
        Event.fireEvent(view, new ZoomEvent(type, at.getX(), at.getY(), 0, 0,
                false, false, false, false, false, false, factor, factor, null));
    }

    private static void mouse(FractalView view, EventType<MouseEvent> type, int dx, int dy, boolean down) {
        Point2D at = center(view);
        Event.fireEvent(view, new MouseEvent(type, at.getX() + dx, at.getY() + dy, 0, 0,
                MouseButton.PRIMARY, 1, false, false, false, false, down, false, false, false, false, true, null));
    }

    private void awaitIdle() throws Exception {
        // Includes debounce even when a render has not started yet.
        Thread.sleep(160);
        CompletableFuture<Void> idle = new CompletableFuture<>();
        Platform.runLater(() -> new AnimationTimer() {
            @Override public void handle(long now) {
                try {
                    if (views.stream().allMatch(view -> view.hasCompletedFrame() && view.isLatencyIdle())) {
                        idle.complete(null);
                    }
                } catch (Throwable error) {
                    idle.completeExceptionally(error);
                }
                if (idle.isDone()) stop();
            }
        }.start());
        try {
            idle.get(120, TimeUnit.SECONDS);
        } catch (TimeoutException expired) {
            idle.cancel(false);
            throw new IllegalStateException("Renderer did not settle", expired);
        }
    }

    /** Joins every thread the closed views own; the common pool belongs to the JVM. */
    private static void awaitWorkerExit(long deadline) throws InterruptedException {
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            String pool = pool(thread.getName());
            if (pool == null || pool.equals(COMMON_POOL)) continue;
            if (!thread.join(Duration.ofNanos(Math.max(1, deadline - System.nanoTime())))) {
                throw new IllegalStateException("Worker survived close: " + thread.getName());
            }
        }
    }

    private static String pool(String threadName) {
        return POOLS.stream().filter(threadName::startsWith).findFirst().orElse(null);
    }

    private static long liveHeap() throws InterruptedException {
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(200);
        }
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    private static Map<String, Integer> count(boolean runnableOnly) {
        var threads = ManagementFactory.getThreadMXBean();
        Map<String, Integer> counts = new TreeMap<>();
        for (String pool : POOLS) counts.put(pool, 0);
        for (var info : threads.getThreadInfo(threads.getAllThreadIds())) {
            if (info == null || runnableOnly && info.getThreadState() != Thread.State.RUNNABLE) continue;
            String pool = pool(info.getThreadName());
            if (pool != null) counts.merge(pool, 1, Integer::sum);
        }
        return counts;
    }

    /** Samples runnable calculation threads and used heap; enabled only in resource runs. */
    private static final class ResourceSampler {
        private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "comparison-resource-sampler");
            thread.setDaemon(true);
            return thread;
        });
        private ScheduledFuture<?> sampling;
        private final Map<String, Integer> peakRunnable = new TreeMap<>();
        private final Map<String, Integer> peakLive = new TreeMap<>();
        private int peakTotalRunnable;
        private int peakTotalLive;
        private long peakHeap;
        private long count;

        private void start() {
            sampling = executor.scheduleWithFixedDelay(this::sample, 0, 2, TimeUnit.MILLISECONDS);
        }

        private void sample() {
            peakTotalRunnable = Math.max(peakTotalRunnable, peak(count(true), peakRunnable));
            peakTotalLive = Math.max(peakTotalLive, peak(count(false), peakLive));
            peakHeap = Math.max(peakHeap, ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
            count++;
        }

        private static int peak(Map<String, Integer> sample, Map<String, Integer> peaks) {
            sample.forEach((pool, value) -> peaks.merge(pool, value, Math::max));
            return sample.values().stream().mapToInt(Integer::intValue).sum();
        }

        private void finish(List<String> rows) throws InterruptedException {
            // A sampler that failed is done before it is stopped; its peaks would be incomplete.
            if (sampling.isDone()) throw new IllegalStateException("Resource sampling stopped early");
            executor.shutdown();
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) throw new IllegalStateException("Resource sampler did not stop");
            rows.add(String.format(Locale.ROOT, "# resource_samples=%d; peak_runnable_workers=%d; peak_live_workers=%d; peak_heap_bytes=%d",
                    count, peakTotalRunnable, peakTotalLive, peakHeap));
            rows.add("# peak_runnable_by_pool=" + peakRunnable + "; peak_live_by_pool=" + peakLive);
        }
    }

    private static <T> T fx(Callable<T> operation) throws Exception {
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try { result.complete(operation.call()); }
            catch (Throwable error) { result.completeExceptionally(error); }
        });
        return result.get(60, TimeUnit.SECONDS);
    }

    /** JavaFX lifecycle adapter; the outer main class must remain plain Java. */
    public static final class BenchmarkApplication extends Application {
        @Override
        public void start(Stage stage) {
            new ComparisonBudgetBenchmark().start(stage);
        }
    }
}
