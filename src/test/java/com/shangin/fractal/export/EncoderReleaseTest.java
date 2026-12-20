package com.shangin.fractal.export;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class EncoderReleaseTest {
    private static final Duration LONG = Duration.ofSeconds(20);
    @TempDir Path folder;

    @Test
    void aStalledEncoderKeepsItsStagingFileUntilItStops() throws Exception {
        Path destination = Files.writeString(folder.resolve("Julia.mp4"), "original");
        var unblock = new CountDownLatch(1);
        var releasing = new AtomicReference<Thread>();
        var staging = new StagedFile(folder, ".staging-", "video.mp4");
        Files.writeString(staging.file(), "partial");
        var release = new EncoderRelease(() -> {
            releasing.set(Thread.currentThread());
            awaitUninterruptibly(unblock);
        }, Duration.ofMillis(50));
        staging.retainUntil(release.completion());
        try {
            assertThrows(IOException.class, release::run);
            staging.close();
            assertTrue(EncoderRelease.anyStalled());
            assertTrue(releasing.get().isDaemon(), "A stalled encoder must not keep the application alive");
            assertEquals("partial", Files.readString(staging.file()));
            assertEquals("original", Files.readString(destination));
        } finally {
            unblock.countDown();
        }
        releasing.get().join(); // Removal and the stall count are updated on the releasing thread.
        assertFalse(EncoderRelease.anyStalled());
        assertOnly(destination);
    }

    @Test
    void aPromptReleaseRemovesStagingBeforeTheCallerContinues() throws Exception {
        var staging = new StagedFile(folder, ".staging-", "video.mp4");
        Files.writeString(staging.file(), "partial");
        var release = new EncoderRelease(() -> { }, LONG);
        staging.retainUntil(release.completion());
        release.run();
        staging.close();
        assertFalse(EncoderRelease.anyStalled());
        assertOnly();
    }

    @Test
    void anInterruptedCallerStillWaitsForTheEncoderAndStaysInterrupted() throws Exception {
        var unblock = new CountDownLatch(1);
        var release = new EncoderRelease(() -> awaitUninterruptibly(unblock), LONG);
        var interrupted = new CompletableFuture<Boolean>();
        var caller = Thread.ofPlatform().daemon().start(() -> {
            Thread.currentThread().interrupt();
            try {
                release.run();
                interrupted.complete(Thread.currentThread().isInterrupted());
            } catch (Throwable failure) {
                interrupted.completeExceptionally(failure);
            }
        });
        // The caller clears its interrupt and parks again instead of returning.
        while (caller.isInterrupted() || caller.getState() != Thread.State.TIMED_WAITING) {
            assertTrue(caller.isAlive(), "The caller returned before the encoder stopped");
            Thread.onSpinWait();
        }
        unblock.countDown();
        assertTrue(interrupted.get(20, TimeUnit.SECONDS));
    }

    private void assertOnly(Path... expected) throws IOException {
        try (var entries = Files.list(folder)) {
            assertEquals(List.of(expected), entries.toList());
        }
    }

    private static void awaitUninterruptibly(CountDownLatch latch) {
        while (true) {
            try {
                latch.await();
                return;
            } catch (InterruptedException ignored) {
                // Native AVFoundation calls ignore Java interruption as well.
            }
        }
    }
}
