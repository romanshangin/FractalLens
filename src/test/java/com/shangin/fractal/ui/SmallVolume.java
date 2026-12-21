package com.shangin.fractal.ui;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;

/** A mounted 32 MiB macOS disk image whose real free space a test controls with a ballast file. */
final class SmallVolume implements AutoCloseable {
    private static final int BLOCK = 4096;
    private final Path mount;
    private final Path ballast;

    SmallVolume(Path directory) throws IOException, InterruptedException {
        Path image = directory.resolve("small.dmg");
        mount = Files.createDirectory(directory.resolve("small-volume"));
        run("hdiutil", "create", "-quiet", "-size", "32m", "-fs", "HFS+", "-volname", "FractalLensTest",
                image.toString());
        run("hdiutil", "attach", "-quiet", "-nobrowse", "-mountpoint", mount.toString(), image.toString());
        ballast = mount.resolve("ballast.bin");
    }

    Path resolve(String name) { return mount.resolve(name); }

    long usable() throws IOException { return Files.getFileStore(mount).getUsableSpace(); }

    /** Writes ballast until at most {@code target} bytes, within one block, remain usable. */
    void leave(long target) throws IOException {
        try (var channel = FileChannel.open(ballast, CREATE, WRITE, APPEND)) {
            for (long excess = usable() - target; excess > 0; excess = usable() - target) {
                channel.write(ByteBuffer.allocate((int) Math.clamp(excess, BLOCK, 1 << 20)));
                channel.force(true);
            }
        }
    }

    void freeUp() throws IOException { Files.deleteIfExists(ballast); }

    @Override public void close() throws IOException, InterruptedException {
        run("hdiutil", "detach", "-quiet", "-force", mount.toString());
    }

    private static void run(String... command) throws IOException, InterruptedException {
        var process = new ProcessBuilder(command).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException(command[0] + " " + command[1] + " timed out");
        }
        if (process.exitValue() != 0) {
            throw new IOException(command[0] + " " + command[1] + " exited with " + process.exitValue());
        }
    }
}
