package com.shangin.fractal.export;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Releases a system encoder that can block for as long as its driver stalls. The release runs on its own
 * daemon thread and is never abandoned: the caller only stops waiting for it, and whatever the encoder
 * may still write must stay in place until {@link #completion()}.
 */
final class EncoderRelease {
    private static final AtomicInteger STALLED = new AtomicInteger();

    private final Runnable release;
    private final Duration grace;
    private final CompletableFuture<Void> completion = new CompletableFuture<>();

    EncoderRelease(Runnable release, Duration grace) {
        this.release = release;
        this.grace = grace;
    }

    /** Whether a release that outlived its caller's wait is still running in this process. */
    static boolean anyStalled() {
        return STALLED.get() > 0;
    }

    /** Completes once the encoder has stopped and its resources are released. */
    CompletableFuture<Void> completion() {
        return completion;
    }

    /**
     * Starts the release and waits for it, even if interrupted, for at most the grace period. Call once.
     *
     * @throws IOException when the encoder is still running; the release then continues in the background
     */
    void run() throws IOException {
        Thread.ofPlatform().daemon(true).name("Video encoder release").start(() -> {
            try {
                release.run();
                completion.complete(null);
            } catch (Throwable failure) {
                completion.completeExceptionally(failure);
            }
        });
        long deadline = System.nanoTime() + grace.toNanos();
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    completion.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                    return;
                } catch (InterruptedException retry) {
                    interrupted = true;
                }
            }
        } catch (TimeoutException stalled) {
            STALLED.incrementAndGet();
            completion.whenComplete((ignored, failure) -> STALLED.decrementAndGet());
            throw new IOException("The system video encoder did not stop.", stalled);
        } catch (ExecutionException failed) {
            throw new IOException("Could not release the system video encoder", failed.getCause());
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
