package com.shangin.fractal.export;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/**
 * A video file written in a hidden folder beside its destination. Only {@link #publish(Path)}
 * replaces the destination, so cancellation or failure leaves an existing file untouched.
 */
final class StagedFile implements AutoCloseable {
    private final Path directory;
    private final Path file;

    StagedFile(Path parent, String prefix, String name) throws IOException {
        directory = Files.createTempDirectory(parent, prefix);
        file = directory.resolve(name);
    }

    Path file() {
        return file;
    }

    void publish(Path destination) throws IOException {
        Files.move(file, destination, ATOMIC_MOVE, REPLACE_EXISTING);
    }

    @Override public void close() throws IOException {
        try {
            Files.deleteIfExists(file);
        } finally {
            Files.delete(directory);
        }
    }
}
