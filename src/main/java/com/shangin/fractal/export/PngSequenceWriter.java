package com.shangin.fractal.export;

import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoJobManifest;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;

/** Owns the destination lock and publishes only complete files. */
final class PngSequenceWriter implements JuliaVideoFramePipeline.FrameWriter, AutoCloseable {
    private static final String MANIFEST = "manifest.json";
    private static final String LOCK = ".fractallens.lock";
    private static final String STAGING_PREFIX = ".fractallens-stage-";
    private static final Pattern STAGING_NAME = Pattern.compile("\\.fractallens-stage-[0-9]+\\.tmp");
    private static final Pattern FRAME_NAME = Pattern.compile("frame-([0-9]{6})\\.png");
    private static final long PNG_SIGNATURE = 0x89504e470d0a1a0aL;
    private static final int IHDR = 0x49484452;
    private static final int IDAT = 0x49444154;
    private static final int IEND = 0x49454e44;

    private final Path directory;
    private final JuliaVideoJobManifest job;
    private final FileChannel lock;
    private final BooleanSupplier cancelled;
    private final BitSet complete = new BitSet();
    private boolean manifestPublished;

    private PngSequenceWriter(Path directory, JuliaVideoJobManifest job, FileChannel lock,
                              boolean resume, BooleanSupplier cancelled) {
        this.directory = directory;
        this.job = job;
        this.lock = lock;
        this.manifestPublished = resume;
        this.cancelled = cancelled;
    }

    static PngSequenceWriter open(Path requested, JuliaVideoJobManifest job, boolean resume,
                                  BooleanSupplier cancelled) throws IOException {
        Path directory = requested.toAbsolutePath().normalize();
        checkCancelled(cancelled);
        if (!resume && Files.notExists(directory, NOFOLLOW_LINKS)) Files.createDirectory(directory);
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) {
            throw new IOException("PNG sequence destination must be a directory: " + directory);
        }
        if (resume && !Files.isRegularFile(directory.resolve(MANIFEST), NOFOLLOW_LINKS)) {
            throw new IOException("No PNG sequence manifest in " + directory);
        }
        if (!resume) {
            try (var entries = Files.newDirectoryStream(directory)) {
                for (Path entry : entries) {
                    checkCancelled(cancelled);
                    if (!isOsMetadata(entry, entry.getFileName().toString())) {
                        throw new IOException("A new PNG sequence needs an empty directory: " + directory);
                    }
                }
            }
        }

        Path lockPath = directory.resolve(LOCK);
        // A copied sequence may omit the hidden lock file. Check compatibility before creating it.
        if (resume && Files.notExists(lockPath, NOFOLLOW_LINKS)) verifyManifest(directory, job);
        FileChannel channel = resume ? FileChannel.open(lockPath, CREATE, WRITE, NOFOLLOW_LINKS)
                : FileChannel.open(lockPath, CREATE_NEW, WRITE, NOFOLLOW_LINKS);
        var writer = new PngSequenceWriter(directory, job, channel, resume, cancelled);
        try {
            writer.lockDirectory();
            writer.inspectDestination(resume);
            return writer;
        } catch (IOException | RuntimeException | Error failure) {
            try {
                writer.close();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private void lockDirectory() throws IOException {
        try {
            if (lock.tryLock() != null) return;
        } catch (OverlappingFileLockException busy) {
            throw new IOException("A PNG sequence job is already using " + directory, busy);
        }
        throw new IOException("A PNG sequence job is already using " + directory);
    }

    private void inspectDestination(boolean resume) throws IOException {
        if (resume) verifyManifest(directory, job);
        try (var entries = Files.newDirectoryStream(directory)) {
            for (Path entry : entries) {
                checkCancelled(cancelled);
                String name = entry.getFileName().toString();
                if (name.equals(LOCK) || (resume && name.equals(MANIFEST)) || isOsMetadata(entry, name)) continue;

                if (resume && Files.isRegularFile(entry, NOFOLLOW_LINKS)) {
                    var match = FRAME_NAME.matcher(name);
                    if (match.matches()) {
                        int frame = Integer.parseInt(match.group(1));
                        if (frame < job.video().frameCount()) {
                            if (isCompletePng(entry)) complete.set(frame);
                            continue;
                        }
                    }
                    if (STAGING_NAME.matcher(name).matches()) continue;
                }
                throw new IOException("Unexpected file in PNG sequence destination: " + entry);
            }
        }
        if (resume) {
            try (var staged = Files.newDirectoryStream(directory, STAGING_PREFIX + "*.tmp")) {
                for (Path entry : staged) {
                    checkCancelled(cancelled);
                    if (STAGING_NAME.matcher(entry.getFileName().toString()).matches()
                            && Files.isRegularFile(entry, NOFOLLOW_LINKS)) Files.delete(entry);
                }
            }
        }
        int remaining = job.video().frameCount() - complete.cardinality();
        long frameBytes = job.video().estimatedPngSequenceBytes() / job.video().frameCount();
        long required = frameBytes * remaining;
        long available = Files.getFileStore(directory).getUsableSpace();
        if (required > available) {
            throw new IOException("The remaining PNG frames may need up to " + required
                    + " bytes, but only " + available + " bytes are available in " + directory);
        }
    }

    private static boolean isOsMetadata(Path entry, String name) {
        return (name.equals(".DS_Store") || (name.startsWith("._") && name.length() > 2)
                || name.equalsIgnoreCase("Thumbs.db") || name.equalsIgnoreCase("desktop.ini"))
                && Files.isRegularFile(entry, NOFOLLOW_LINKS);
    }

    private static void verifyManifest(Path directory, JuliaVideoJobManifest job) throws IOException {
        try (var input = Files.newInputStream(directory.resolve(MANIFEST), NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(JuliaVideoJobManifest.MAX_JSON_BYTES + 1);
            if (bytes.length > JuliaVideoJobManifest.MAX_JSON_BYTES) {
                throw new IOException("PNG sequence manifest exceeds 1 MiB in " + directory);
            }
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            if (!job.canResume(JuliaVideoJobManifest.read(json))) {
                throw new IOException("Incompatible PNG sequence manifest in " + directory);
            }
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid PNG sequence manifest in " + directory, invalid);
        }
    }

    @Override public void begin() throws IOException {
        if (manifestPublished) return;
        Path staging = Files.createTempFile(directory, STAGING_PREFIX, ".tmp");
        try {
            Files.writeString(staging, job.write());
            checkCancelled(cancelled);
            Files.move(staging, directory.resolve(MANIFEST), ATOMIC_MOVE);
            manifestPublished = true;
        } finally {
            Files.deleteIfExists(staging);
        }
    }

    @Override public int completedCount() {
        return complete.cardinality();
    }

    @Override public int nextMissing(int from) {
        return complete.nextClearBit(from);
    }

    @Override public void writeFrame(int frame, int[] pixels) throws IOException {
        checkCancelled(cancelled);
        Path target = directory.resolve(String.format(Locale.ROOT, "frame-%06d.png", frame));
        Path staging = Files.createTempFile(directory, STAGING_PREFIX, ".tmp");
        try {
            JuliaVideo video = job.video();
            PngExporter.write(staging, video.width(), video.height(), pixels, cancelled);
            checkCancelled(cancelled);
            Files.move(staging, target, ATOMIC_MOVE, REPLACE_EXISTING);
            complete.set(frame);
        } catch (IOException failure) {
            throw new IOException("Could not publish PNG sequence frame " + target, failure);
        } finally {
            Files.deleteIfExists(staging);
        }
    }

    // Published frames use the JDK PNG writer. Check the header and every chunk's CRC through IEND
    // so a truncated or damaged frame is rendered again without decoding all its pixels.
    private boolean isCompletePng(Path entry) throws IOException {
        try (var input = new DataInputStream(new BufferedInputStream(Files.newInputStream(entry, NOFOLLOW_LINKS)))) {
            if (input.readLong() != PNG_SIGNATURE) return false;
            var crc = new CRC32();
            byte[] chunk = new byte[8192];
            boolean header = false;
            boolean imageData = false;
            while (true) {
                checkCancelled(cancelled);
                int length = input.readInt();
                input.readFully(chunk, 0, 4);
                int type = ByteBuffer.wrap(chunk).getInt();
                if (length < 0 || (!header && (type != IHDR || length != 13))) return false;

                crc.reset();
                crc.update(chunk, 0, 4);
                int remaining = length;
                while (remaining > 0) {
                    checkCancelled(cancelled);
                    int read = Math.min(remaining, chunk.length);
                    input.readFully(chunk, 0, read);
                    crc.update(chunk, 0, read);
                    remaining -= read;
                }
                if (crc.getValue() != Integer.toUnsignedLong(input.readInt())) return false;

                if (!header) {
                    var dimensions = ByteBuffer.wrap(chunk);
                    if (dimensions.getInt() != job.video().width() || dimensions.getInt() != job.video().height()) {
                        return false;
                    }
                    header = true;
                } else if (type == IHDR) {
                    return false;
                }
                if (type == IDAT && length > 0) imageData = true;
                if (type == IEND) return imageData && length == 0 && input.read() == -1;
            }
        } catch (EOFException truncated) {
            return false;
        }
    }

    private static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) throw new CancellationException();
    }

    @Override
    public void close() throws IOException {
        try {
            lock.close();
        } finally {
            if (!manifestPublished) Files.deleteIfExists(directory.resolve(LOCK));
        }
    }
}
