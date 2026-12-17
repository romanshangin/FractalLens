package com.shangin.fractal.export;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.IntToLongFunction;

/** Checks the destination volume on the export coordinator, never on the FX thread. */
record JuliaVideoStorage(int totalFrames, IntToLongFunction estimatedBytes, Space space) {
    @FunctionalInterface
    interface Space {
        long usable() throws IOException;
    }

    static JuliaVideoStorage check(Path parent, int totalFrames, IntToLongFunction estimatedBytes,
                                   Space override) throws IOException {
        Space space = override != null ? override : Files.getFileStore(parent)::getUsableSpace;
        var storage = new JuliaVideoStorage(totalFrames, estimatedBytes, space);
        storage.require(totalFrames);
        return storage;
    }

    private void require(int remainingFrames) throws IOException {
        if (space.usable() < estimatedBytes.applyAsLong(remainingFrames)) {
            throw new IOException("Not enough free space for the estimated export. "
                    + "Free up space or choose another destination.");
        }
    }

    JuliaVideoFramePipeline.FrameWriter guard(JuliaVideoFramePipeline.FrameWriter writer) {
        return (frame, pixels) -> {
            // The zero-based frame being handed to the encoder still needs space.
            require(totalFrames - frame);
            writer.writeFrame(frame, pixels);
        };
    }
}
