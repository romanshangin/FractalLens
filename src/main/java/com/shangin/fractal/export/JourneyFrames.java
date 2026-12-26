package com.shangin.fractal.export;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.*;

/** One fixed-size record per frame. A torn write invalidates only that frame. */
final class JourneyFrames implements AutoCloseable {
    private final FileChannel channel;
    private final byte[] header;
    private final int pixels;
    private final ByteBuffer record;

    JourneyFrames(Path destination, String project, int pixels, int count, long gifBudget) throws IOException {
        this.pixels = pixels;
        // Version 2: smooth values stay finite when the squared modulus of the escaped orbit overflows.
        // Version 3: pixels next to the axes have correctly rounded coordinates, also between keyframes.
        header = ("FractalLens CPU journey v3 " + AdaptivePngExportService.ALGORITHM_VERSION
                + "\n" + project + "\n").getBytes(StandardCharsets.UTF_8);
        String id = HexFormat.of().formatHex(sha().digest(header));
        Path file = destination.resolveSibling("Journey-" + id + ".frames");
        record = ByteBuffer.allocate(pixels * Integer.BYTES + 32);
        channel = FileChannel.open(file, CREATE, READ, WRITE, NOFOLLOW_LINKS);
        try {
            if (channel.tryLock() == null) throw new IOException("Journey is already rendering.");
            if (channel.size() == 0) {
                write(header);
            } else {
                var existing = ByteBuffer.allocate(header.length);
                if (!read(existing) || !MessageDigest.isEqual(header, existing.array()))
                    throw new IOException("Invalid journey cache header. Move the .frames file and retry.");
            }
            long missing = Math.max(0, offset(count) - channel.size());
            if (missing + gifBudget > Files.getFileStore(file).getUsableSpace())
                throw new IOException("Insufficient space for the GIF and resumable frames.");
        } catch (IOException | RuntimeException | Error error) {
            channel.close();
            throw error;
        }
    }

    private static MessageDigest sha() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private long offset(int index) {
        return header.length + (long) index * record.capacity();
    }

    private byte[] checksum(int index) {
        var digest = sha();
        digest.update(header);
        digest.update(ByteBuffer.allocate(4).putInt(index).array());
        digest.update(record.array(), 0, pixels * Integer.BYTES);
        return digest.digest();
    }

    int[] load(int index) throws IOException {
        if (channel.size() < offset(index + 1)) return null;
        channel.position(offset(index));
        if (!read(record.clear())) return null;
        var stored = new byte[32];
        record.get(pixels * Integer.BYTES, stored);
        if (!MessageDigest.isEqual(checksum(index), stored)) return null;
        int[] result = new int[pixels];
        record.flip().asIntBuffer().get(result);
        return result;
    }

    void save(int index, int[] data) throws IOException {
        record.clear().asIntBuffer().put(data);
        record.put(pixels * Integer.BYTES, checksum(index));
        channel.position(offset(index));
        write(record.array());
    }

    private boolean read(ByteBuffer buffer) throws IOException {
        while (buffer.hasRemaining()) if (channel.read(buffer) < 0) return false;
        return true;
    }

    private void write(byte[] bytes) throws IOException {
        // The stream completes short writes; closing it would close the locked channel.
        Channels.newOutputStream(channel).write(bytes);
    }

    @Override public void close() throws IOException {
        channel.close();
    }
}
