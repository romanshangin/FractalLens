package com.shangin.fractal.render;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.RunnableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.IntConsumer;

/**
 * The CPU workers and cache memory that the views of one window share. Each view opens a
 * {@link Share}; its base, deep zoom, antialiasing and coloring work runs on the same
 * {@code processors - 1} threads as that of the other views.
 *
 * <p>A free worker takes its next task from the view with the fewest running tasks, so
 * views that render together get equal numbers of workers and a view alone gets all of
 * them. Running tasks are never preempted: submit one task per tile, not one per worker.
 * Threads start on demand and stop once every executor of every share has terminated.
 */
public final class RenderBudget {

    private final int workerCount;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition work = lock.newCondition();
    private final Condition terminated = lock.newCondition();
    /** Guarded by {@link #lock}, like all scheduling state below. */
    private final List<Share> openShares = new ArrayList<>();
    /** Shares that may still have tasks: a closed share stays until its executors terminate. */
    private final List<Share> scheduledShares = new ArrayList<>();
    private int threads;
    private long threadSequence;
    private long serveSequence;
    /** Navigation previews of all views together use one thread. */
    private final Semaphore previewPermit = new Semaphore(1, true);

    public RenderBudget() {
        this(Math.max(1, Runtime.getRuntime().availableProcessors() - 1));
    }

    public RenderBudget(int workerCount) {
        if (workerCount < 1) throw new IllegalArgumentException("Worker count must be at least 1");
        this.workerCount = workerCount;
    }

    public int workerCount() {
        return workerCount;
    }

    /** Adds a view and shrinks the cache limits of the views already open. */
    public Share openShare() {
        Share share = new Share();
        lock.lock();
        try {
            openShares.add(share);
        } finally {
            lock.unlock();
        }
        viewsChanged();
        return share;
    }

    private void viewsChanged() {
        List<Share> shares;
        lock.lock();
        try {
            shares = List.copyOf(openShares);
        } finally {
            lock.unlock();
        }
        for (Share share : shares) share.notifyViews();
    }

    private int openViews() {
        lock.lock();
        try {
            return Math.max(1, openShares.size());
        } finally {
            lock.unlock();
        }
    }

    /** Caller owns the lock. The least recently served view wins a tie. */
    private Task nextTask() {
        Share best = null;
        for (Share share : scheduledShares) {
            if (share.urgent.isEmpty() && share.tasks.isEmpty()) continue;
            if (best == null || share.running < best.running
                    || share.running == best.running && share.lastServed < best.lastServed) {
                best = share;
            }
        }
        if (best == null) return null;
        best.lastServed = ++serveSequence;
        return best.urgent.isEmpty() ? best.tasks.poll() : best.urgent.poll();
    }

    private void runWorker() {
        while (true) {
            Task task;
            lock.lock();
            try {
                while ((task = nextTask()) == null) {
                    if (scheduledShares.isEmpty()) {
                        threads--;
                        return;
                    }
                    work.awaitUninterruptibly();
                }
                task.owner.started();
            } finally {
                lock.unlock();
            }
            try {
                task.command.run();
            } catch (Throwable error) {
                // Submitted tasks report through their futures; only execute() reaches this.
                Thread thread = Thread.currentThread();
                thread.getUncaughtExceptionHandler().uncaughtException(thread, error);
            } finally {
                lock.lock();
                try {
                    task.owner.finished();
                } finally {
                    lock.unlock();
                }
            }
        }
    }

    private record Task(ShareExecutor owner, Runnable command) {}

    /** One view's part of the budget. Closing it stops its work and returns its cache memory. */
    public final class Share implements AutoCloseable {
        private final ArrayDeque<Task> urgent = new ArrayDeque<>();
        private final ArrayDeque<Task> tasks = new ArrayDeque<>();
        private final Set<ShareExecutor> executors = new HashSet<>();
        private int running;
        private long lastServed;
        private boolean closed;
        private final List<Runnable> viewListeners = new ArrayList<>();
        private final ShareExecutor coloring = new ShareExecutor(this, true);

        private Share() {}

        /** The budget this share belongs to, for opening another view on it. */
        public RenderBudget budget() {
            return RenderBudget.this;
        }

        public int workerCount() {
            return workerCount;
        }

        /**
         * An executor on the shared workers with its own lifecycle: shutting it down neither
         * affects other executors nor stops the workers.
         */
        public ExecutorService newExecutor() {
            return new ShareExecutor(this, false);
        }

        /**
         * Runs loops on the shared workers ahead of this view's queued tiles. The caller
         * takes part, so a loop finishes even while every worker is busy or after close.
         */
        public ParallelRanges ranges() {
            return this::runRanges;
        }

        /**
         * Calls {@code listener} now and whenever the number of open views changes, on the
         * thread that opened or closed a view. Each view may use its cache limits divided
         * by that number.
         */
        public void onViewsChanged(IntConsumer listener) {
            Objects.requireNonNull(listener);
            onViewsChanged(Runnable::run, listener);
        }

        /**
         * Calls {@code listener} through {@code executor}, for state confined to one thread.
         * A delayed call passes the number of views open when it runs, not when it was queued.
         */
        public void onViewsChanged(Executor executor, IntConsumer listener) {
            Objects.requireNonNull(executor);
            Objects.requireNonNull(listener);
            Runnable notification = () -> executor.execute(() -> listener.accept(openViews()));
            synchronized (viewListeners) {
                viewListeners.add(notification);
                notification.run();
            }
        }

        private void notifyViews() {
            // Reading the count inside the monitor makes the last notification the current one.
            synchronized (viewListeners) {
                viewListeners.forEach(Runnable::run);
            }
        }

        /** Tasks waiting for a worker, for tests. */
        int queuedTasks() {
            lock.lock();
            try {
                return urgent.size() + tasks.size();
            } finally {
                lock.unlock();
            }
        }

        /** Held by a navigation preview while it calculates or colors. */
        Semaphore previewPermit() {
            return previewPermit;
        }

        private void runRanges(int length, ParallelRanges.Body body) {
            Objects.requireNonNull(body);
            if (length <= 0) return;
            int chunks = ParallelRanges.chunks(length, workerCount);
            AtomicInteger next = new AtomicInteger();
            AtomicReference<Throwable> failure = new AtomicReference<>();
            CountDownLatch done = new CountDownLatch(chunks);
            Runnable claimChunks = () -> {
                int chunk;
                while ((chunk = next.getAndIncrement()) < chunks) {
                    try {
                        if (failure.get() == null) {
                            body.run(ParallelRanges.bound(length, chunks, chunk),
                                    ParallelRanges.bound(length, chunks, chunk + 1));
                        }
                    } catch (Throwable error) {
                        failure.compareAndSet(null, error);
                    } finally {
                        done.countDown();
                    }
                }
            };
            coloring.offer(claimChunks, Math.min(workerCount, chunks - 1));
            claimChunks.run();
            awaitUninterruptibly(done);
            // Helpers that never started would keep the body and its arrays reachable.
            coloring.withdraw(claimChunks);
            switch (failure.get()) {
                case null -> { }
                case RuntimeException error -> throw error;
                case Error error -> throw error;
                case Throwable error -> throw new IllegalStateException(error);
            }
        }

        /** Idempotent. Stops every executor of this share. */
        @Override
        public void close() {
            lock.lock();
            try {
                if (closed) return;
                closed = true;
                openShares.remove(this);
                for (ShareExecutor executor : List.copyOf(executors)) executor.shutdownNow();
            } finally {
                lock.unlock();
            }
            viewsChanged();
        }
    }

    private static void awaitUninterruptibly(CountDownLatch latch) {
        boolean interrupted = false;
        while (true) {
            try {
                latch.await();
                break;
            } catch (InterruptedException exception) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    private final class ShareExecutor extends AbstractExecutorService {
        private final Share share;
        private final boolean urgent;
        private final Set<Thread> runners = new HashSet<>();
        private int queued;
        private boolean shutdown;

        ShareExecutor(Share share, boolean urgent) {
            this.share = share;
            this.urgent = urgent;
            lock.lock();
            try {
                if (share.closed) {
                    shutdown = true;
                    return;
                }
                share.executors.add(this);
                if (!scheduledShares.contains(share)) scheduledShares.add(share);
            } finally {
                lock.unlock();
            }
        }

        @Override
        protected <T> RunnableFuture<T> newTaskFor(Callable<T> callable) {
            RunnableFuture<T> tracked = RenderDiagnostics.trackedTask(callable);
            return tracked != null ? tracked : super.newTaskFor(callable);
        }

        @Override
        public void execute(Runnable command) {
            Objects.requireNonNull(command);
            RenderDiagnostics.submitted(command);
            if (!offer(command, 1)) throw new RejectedExecutionException("Render executor is shut down");
        }

        /** Queues {@code count} runs of {@code command}, or none after shutdown. */
        boolean offer(Runnable command, int count) {
            lock.lock();
            try {
                if (shutdown) return false;
                for (int i = 0; i < count; i++) {
                    (urgent ? share.urgent : share.tasks).add(new Task(this, command));
                    queued++;
                    if (threads < workerCount) startThread();
                    else work.signal();
                }
                return true;
            } finally {
                lock.unlock();
            }
        }

        /** Removes the runs of {@code command} that have not started. */
        void withdraw(Runnable command) {
            lock.lock();
            try {
                Iterator<Task> waiting = (urgent ? share.urgent : share.tasks).iterator();
                while (waiting.hasNext()) {
                    Task task = waiting.next();
                    if (task.owner != this || task.command != command) continue;
                    waiting.remove();
                    queued--;
                }
                terminateIfDrained();
            } finally {
                lock.unlock();
            }
        }

        private void startThread() {
            Thread thread = new Thread(RenderBudget.this::runWorker, "fractal-worker-" + ++threadSequence);
            thread.setDaemon(true);
            thread.start();
            threads++;
        }

        /** Caller owns the lock and runs on the worker. */
        private void started() {
            queued--;
            share.running++;
            runners.add(Thread.currentThread());
        }

        /** Caller owns the lock and runs on the worker. */
        private void finished() {
            share.running--;
            runners.remove(Thread.currentThread());
            // An interrupt aimed at this task must not reach the next one.
            boolean _ = Thread.interrupted();
            terminateIfDrained();
        }

        private boolean drained() {
            return shutdown && queued == 0 && runners.isEmpty();
        }

        private void terminateIfDrained() {
            if (!drained()) return;
            share.executors.remove(this);
            terminated.signalAll();
            if (share.executors.isEmpty()) scheduledShares.remove(share);
            if (scheduledShares.isEmpty()) work.signalAll();
        }

        @Override
        public void shutdown() {
            lock.lock();
            try {
                shutdown = true;
                terminateIfDrained();
            } finally {
                lock.unlock();
            }
        }

        @Override
        public List<Runnable> shutdownNow() {
            lock.lock();
            try {
                shutdown = true;
                List<Runnable> dropped = new ArrayList<>();
                Iterator<Task> tasks = (urgent ? share.urgent : share.tasks).iterator();
                while (tasks.hasNext()) {
                    Task task = tasks.next();
                    if (task.owner != this) continue;
                    tasks.remove();
                    dropped.add(task.command);
                }
                queued = 0;
                runners.forEach(Thread::interrupt);
                terminateIfDrained();
                return dropped;
            } finally {
                lock.unlock();
            }
        }

        @Override
        public boolean isShutdown() {
            lock.lock();
            try {
                return shutdown;
            } finally {
                lock.unlock();
            }
        }

        @Override
        public boolean isTerminated() {
            lock.lock();
            try {
                return drained();
            } finally {
                lock.unlock();
            }
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
            long remaining = unit.toNanos(timeout);
            lock.lockInterruptibly();
            try {
                while (!drained()) {
                    if (remaining <= 0) return false;
                    remaining = terminated.awaitNanos(remaining);
                }
                return true;
            } finally {
                lock.unlock();
            }
        }
    }
}
