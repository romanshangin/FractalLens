package com.shangin.fractal.export;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/**
 * A video file written in a hidden folder beside its destination. Only {@link #publish(Path)}
 * replaces the destination, so cancellation or failure leaves an existing file untouched.
 */
final class StagedFile implements AutoCloseable {
    private final Path directory;
    private final Path file;
    private CompletableFuture<?> writer = CompletableFuture.completedFuture(null);

    StagedFile(Path parent, String prefix, String name) throws IOException {
        directory = Files.createTempDirectory(parent, prefix);
        file = directory.resolve(name);
    }

    Path file() {
        return file;
    }

    /** Keeps the file past {@link #close()} until {@code writer} completes, as it may still be written. */
    void retainUntil(CompletableFuture<?> writer) {
        this.writer = writer;
    }

    void publish(Path destination) throws IOException {
        Files.move(file, destination, ATOMIC_MOVE, REPLACE_EXISTING);
    }

    /** Removes the staging folder, or leaves that to the writer's completion if it is still running. */
    @Override public void close() throws IOException {
        if (writer.isDone()) {
            remove();
            return;
        }
        var log = System.getLogger(StagedFile.class.getName());
        log.log(System.Logger.Level.WARNING, "The video encoder is still running; keeping {0} until it stops",
                directory);
        writer.whenComplete((ignored, failure) -> {
            try {
                remove();
            } catch (IOException cleanup) {
                log.log(System.Logger.Level.WARNING, "Cannot remove the video staging folder", cleanup);
            }
        });
    }

    private void remove() throws IOException {
        try {
            Files.deleteIfExists(file);
        } finally {
            Files.delete(directory);
        }
    }
}
