package com.shangin.fractal.render;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.scene.ColoringSettings;
import com.shangin.fractal.scene.WidePreviewSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class RenderBudgetTest {

    @Test
    void sharesTogetherNeverRunMoreTasksThanTheBudgetHasWorkers() throws Exception {
        var budget = new RenderBudget(3);
        var running = new AtomicInteger();
        var peak = new AtomicInteger();
        try (var first = budget.openShare(); var second = budget.openShare()) {
            List<Future<?>> futures = new ArrayList<>();
            var executors = List.of(first.newExecutor(), first.newExecutor(), second.newExecutor());
            for (int i = 0; i < 300; i++) {
                futures.add(executors.get(i % 3).submit(() -> {
                    peak.accumulateAndGet(running.incrementAndGet(), Math::max);
                    Thread.yield();
                    running.decrementAndGet();
                }));
            }
            for (Future<?> future : futures) future.get();
        }
        assertTrue(peak.get() <= 3, "Peak " + peak);
    }

    @Test
    void freedWorkersGoToTheViewWithFewerRunningTasks() throws Exception {
        var budget = new RenderBudget(4);
        try (var busy = budget.openShare(); var late = budget.openShare()) {
            var started = new Semaphore(0);
            var finish = new Semaphore(0);
            var busyStarted = new AtomicInteger();
            var lateStarted = new AtomicInteger();
            ExecutorService busyWorkers = busy.newExecutor();
            ExecutorService lateWorkers = late.newExecutor();
            for (int i = 0; i < 20; i++) busyWorkers.submit(blocking(busyStarted, started, finish));
            started.acquire(4);
            assertEquals(4, busyStarted.get(), "A view alone uses every worker");

            for (int i = 0; i < 20; i++) lateWorkers.submit(blocking(lateStarted, started, finish));
            finish.release(2);
            started.acquire(2);
            assertEquals(2, lateStarted.get(), "The late view catches up before the queued one continues");
            assertEquals(4, busyStarted.get());
            finish.release(1000);
        }
    }

    private static Runnable blocking(AtomicInteger count, Semaphore started, Semaphore finish) {
        return () -> {
            count.incrementAndGet();
            started.release();
            finish.acquireUninterruptibly();
        };
    }

    @Test
    void closingOneShareInterruptsOnlyItsTasksAndLeavesTheWorkerUsable() throws Exception {
        var budget = new RenderBudget(1);
        try (var kept = budget.openShare()) {
            var closing = budget.openShare();
            ExecutorService closingWorkers = closing.newExecutor();
            var entered = new CountDownLatch(1);
            var interrupted = new CompletableFuture<Boolean>();
            closingWorkers.submit(() -> {
                entered.countDown();
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException exception) {
                    // Leaves the flag set, as cancelled tile calculations do.
                    Thread.currentThread().interrupt();
                    interrupted.complete(true);
                }
            });
            var dropped = new AtomicInteger();
            closingWorkers.submit(dropped::incrementAndGet);
            Future<Boolean> next = kept.newExecutor().submit(() -> Thread.currentThread().isInterrupted());
            entered.await();
            closing.close();
            closing.close();

            assertTrue(interrupted.get());
            assertFalse(next.get(), "An interrupt must not reach another view's task");
            assertTrue(closingWorkers.awaitTermination(10, TimeUnit.SECONDS));
            assertTrue(closingWorkers.isTerminated());
            assertEquals(0, dropped.get());
            assertThrows(RejectedExecutionException.class, () -> closingWorkers.submit(() -> {}));
            assertThrows(RejectedExecutionException.class, () -> closing.newExecutor().submit(() -> {}));
        }
    }

    @Test
    void workersStopAfterTheLastShareAndStartAgainForANewOne() throws Exception {
        var budget = new RenderBudget(2);
        for (int round = 0; round < 2; round++) {
            Thread worker;
            try (var share = budget.openShare()) {
                worker = share.newExecutor().submit(Thread::currentThread).get();
                assertTrue(worker.isDaemon());
            }
            assertTrue(worker.join(java.time.Duration.ofSeconds(10)));
        }
    }

    @Test
    void rangesVisitEveryIndexOnceEvenWhileWorkersAreBusyOrTheShareIsClosed() throws Exception {
        var budget = new RenderBudget(2);
        var share = budget.openShare();
        assertVisitsOnce(share.ranges());

        var started = new Semaphore(0);
        var finish = new Semaphore(0);
        ExecutorService workers = share.newExecutor();
        for (int i = 0; i < 2; i++) workers.submit(blocking(new AtomicInteger(), started, finish));
        started.acquire(2);
        assertVisitsOnce(share.ranges());
        finish.release(2);

        share.close();
        assertVisitsOnce(share.ranges());
        assertVisitsOnce(ParallelRanges.COMMON_POOL);
    }

    private static void assertVisitsOnce(ParallelRanges ranges) {
        for (int length : new int[]{0, 1, 7, 10_001}) {
            var visits = new AtomicIntegerArray(length);
            ranges.run(length, (from, to) -> {
                for (int i = from; i < to; i++) visits.incrementAndGet(i);
            });
            for (int i = 0; i < length; i++) assertEquals(1, visits.get(i));
        }
    }

    @Test
    void finishedRangesLeaveNothingQueuedWhileWorkersAreBusy() throws Exception {
        try (var share = new RenderBudget(1).openShare()) {
            var started = new Semaphore(0);
            var finish = new Semaphore(0);
            ExecutorService workers = share.newExecutor();
            workers.submit(blocking(new AtomicInteger(), started, finish));
            started.acquire();
            Future<?> tile = workers.submit(() -> {});
            for (int i = 0; i < 32; i++) assertVisitsOnce(share.ranges());
            assertEquals(1, share.queuedTasks(), "Only the tile may wait; a finished loop must release its arrays");
            finish.release();
            tile.get();
        }
    }

    @Test
    void aDelayedViewNotificationUsesTheCurrentNumberOfViews() {
        var budget = new RenderBudget(1);
        List<Runnable> delayed = new ArrayList<>();
        List<Integer> views = new ArrayList<>();
        try (var first = budget.openShare()) {
            var closing = budget.openShare();
            first.onViewsChanged(delayed::add, views::add);
            closing.close();
            try (var _ = budget.openShare()) {
                delayed.forEach(Runnable::run);
                assertEquals(List.of(2, 2, 2), views, "The close must not restore the full limit after the reopening");
            }
        }
    }

    @Test
    void rangesReportAFailureAndKeepTheCallersInterrupt() {
        try (var share = new RenderBudget(2).openShare()) {
            var failure = assertThrows(IllegalStateException.class, () -> share.ranges().run(100, (from, to) -> {
                throw new IllegalStateException("range");
            }));
            assertEquals("range", failure.getMessage());
            Thread.currentThread().interrupt();
            assertVisitsOnce(share.ranges());
            assertTrue(Thread.interrupted());
        }
    }

    @Test
    void openViewsDivideTheCacheLimits() {
        var budget = new RenderBudget(1);
        List<Integer> views = new ArrayList<>();
        var first = budget.openShare();
        first.onViewsChanged(views::add);
        var second = budget.openShare();
        List<Integer> secondViews = new ArrayList<>();
        second.onViewsChanged(secondViews::add);
        second.close();
        second.close();
        first.close();
        assertEquals(List.of(1, 2, 1), views);
        assertEquals(List.of(2), secondViews);
    }

    @Test
    void navigationPreviewsOfTwoViewsTakeTurns() throws Exception {
        var permit = new Semaphore(1, true);
        var entered = new Semaphore(0);
        var proceed = new Semaphore(0);
        var active = new AtomicInteger();
        var peak = new AtomicInteger();
        var visible = job(FractalPreset.MANDELBROT, new Viewport(-0.75, 0, 2.4), 80, 60);
        RenderBackend backend = new RenderBackend() {
            @Override
            public RenderFrame render(RenderFrame frame, BooleanSupplier cancelled,
                                      Consumer<RenderRegion> region, Consumer<TileTimingStats> timing) {
                peak.accumulateAndGet(active.incrementAndGet(), Math::max);
                entered.release();
                proceed.acquireUninterruptibly();
                var all = new RenderRegion(0, 0, frame.job().width(), frame.job().height());
                frame.validity().markReady(all);
                active.decrementAndGet();
                return frame;
            }

            @Override
            public void close() {}
        };
        var published = new Semaphore(0);
        try (var first = new WidePreviewService(Runnable::run, () -> backend, permit);
             var second = new WidePreviewService(Runnable::run, () -> backend, permit)) {
            var coloring = new ColoringSettings(PalettePreset.ICE);
            first.request(visible, coloring, WidePreviewSettings.CANDIDATE, ignored -> published.release(), error -> {});
            entered.acquire();
            second.request(visible, coloring, WidePreviewSettings.CANDIDATE, ignored -> published.release(), error -> {});
            while (!permit.hasQueuedThreads()) Thread.onSpinWait();
            assertEquals(0, entered.availablePermits(), "The second preview waits for the first");
            proceed.release(2);
            entered.acquire();
            published.acquire(2);
        }
        assertEquals(1, peak.get());
    }

    @Test
    void viewsRenderingTogetherProduceTheFramesOfAStandaloneRender() throws Exception {
        List<RenderJob> jobs = List.of(
                job(FractalPreset.MANDELBROT, new Viewport("-0.743643887037151", "0.13182590420533", "0.024"), 160, 120),
                job(FractalPreset.MANDELBROT, new Viewport("-0.743643887037151", "0.13182590420533", "1e-20"), 96, 64),
                job(FractalPreset.JULIA, new Viewport("0.2", "0.1", "0.6"), 160, 120),
                job(FractalPreset.JULIA, new Viewport("0.2", "0.1", "1e-20"), 40, 30));
        var budget = new RenderBudget(3);
        List<FractalRenderService> services = new ArrayList<>();
        try {
            List<CompletableFuture<RenderFrame>> frames = new ArrayList<>();
            for (RenderJob job : jobs) {
                var service = new FractalRenderService(budget.openShare());
                services.add(service);
                frames.add(render(service, job));
            }
            for (int i = 0; i < jobs.size(); i++) {
                try (var standalone = new FractalRenderService()) {
                    assertSameSamples(render(standalone, jobs.get(i)).get(), frames.get(i).get());
                }
            }
        } finally {
            services.forEach(FractalRenderService::close);
        }
    }

    @Test
    void closingOneViewMidRenderLeavesTheOtherRenderIntact() throws Exception {
        var budget = new RenderBudget(2);
        var closing = new FractalRenderService(budget.openShare());
        try (var kept = new FractalRenderService(budget.openShare())) {
            // An interior view at a high limit cannot finish before it is closed.
            RenderFrame abandoned = RenderFrame.create(new RenderJob(
                    FormulaDefinition.forPreset(FractalPreset.BURNING_SHIP, OrbitTrap.NONE),
                    new Viewport(0, 0, 0.01), 400, 400, 50_000_000));
            var callbacks = new AtomicInteger();
            closing.render(abandoned, Runnable::run, progress -> {}, frame -> callbacks.incrementAndGet(),
                    error -> callbacks.incrementAndGet());
            RenderJob job = job(FractalPreset.MANDELBROT, new Viewport("-0.743643887037151", "0.13182590420533", "0.024"), 160, 120);
            CompletableFuture<RenderFrame> frame = render(kept, job);
            closing.close();
            try (var standalone = new FractalRenderService()) {
                assertSameSamples(render(standalone, job).get(), frame.get());
            }
            assertEquals(0, callbacks.get());
            assertFalse(abandoned.isComplete());
        }
    }

    private static RenderJob job(FractalPreset preset, Viewport viewport, int width, int height) {
        return new RenderJob(FormulaDefinition.forPreset(preset, OrbitTrap.NONE), viewport, width, height, 300);
    }

    private static CompletableFuture<RenderFrame> render(FractalRenderService service, RenderJob job) {
        var result = new CompletableFuture<RenderFrame>();
        service.render(RenderFrame.create(job), Runnable::run, progress -> {}, result::complete,
                result::completeExceptionally);
        return result;
    }

    private static void assertSameSamples(RenderFrame expected, RenderFrame actual) {
        assertTrue(actual.isComplete());
        SamplePlane left = expected.samplePlane(), right = actual.samplePlane();
        assertEquals(left.size(), right.size());
        for (int i = 0; i < left.size(); i++) {
            assertEquals(left.iterations(i), right.iterations(i));
            assertEquals(left.escaped(i), right.escaped(i));
            assertEquals(left.smoothIterations(i), right.smoothIterations(i));
        }
    }
}
