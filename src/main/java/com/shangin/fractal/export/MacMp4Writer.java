package com.shangin.fractal.export;

import com.shangin.fractal.scene.JuliaVideoJobManifest;
import com.shangin.fractal.scene.VideoFormat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

import static com.shangin.fractal.export.JuliaVideoFramePipeline.checkCancelled;

/** Owns a single AVAssetWriter on the export caller. */
final class MacMp4Writer implements JuliaVideoFramePipeline.FrameWriter, AutoCloseable {
    // Outlasting this wait is safe: the release then continues in the background.
    private static final Duration CLOSE_GRACE = Duration.ofSeconds(10);

    private final BooleanSupplier cancelled;
    private final EncoderRelease release;
    private final long handle;
    private boolean closed;

    private static final class Library {
        static final String UNAVAILABLE = load();

        private static String load() {
            if (!System.getProperty("os.name", "").startsWith("Mac")) {
                return "MP4 export requires the macOS AVFoundation encoder.";
            }
            try (var source = MacMp4Writer.class.getResourceAsStream("native/libfractal-video.dylib")) {
                if (source == null) return "The native MP4 encoder bridge is missing.";
                Path library = Files.createTempFile("fractallens-video-", ".dylib");
                try {
                    Files.copy(source, library, StandardCopyOption.REPLACE_EXISTING);
                    System.load(library.toAbsolutePath().toString());
                    if (bridgeVersion() == 2) return "";
                    return "The native MP4 encoder bridge is incompatible.";
                } finally {
                    try {
                        Files.delete(library);
                    } catch (IOException cleanup) {
                        library.toFile().deleteOnExit();
                    }
                }
            } catch (IOException | LinkageError | RuntimeException failure) {
                System.getLogger(MacMp4Writer.class.getName()).log(System.Logger.Level.WARNING,
                        "Cannot load the native MP4 encoder bridge", failure);
                return "The native MP4 encoder bridge could not be loaded.";
            }
        }
    }

    static String unavailableReason() { return Library.UNAVAILABLE; }

    static MacMp4Writer open(Path path, JuliaVideoJobManifest manifest, BooleanSupplier cancelled)
            throws IOException {
        var video = manifest.video();
        return new MacMp4Writer(openNative(path.toString(), video.format() == VideoFormat.MP4_HEVC,
                video.width(), video.height(), video.framesPerSecond(), manifest.averageBitrate(),
                manifest.write()), cancelled);
    }

    private MacMp4Writer(long handle, BooleanSupplier cancelled) {
        this.handle = handle;
        this.cancelled = cancelled;
        release = new EncoderRelease(() -> closeNative(handle), CLOSE_GRACE);
    }

    @Override public void writeFrame(int frame, int[] pixels) throws IOException {
        do {
            checkCancelled(cancelled);
        } while (!appendOrAwaitInput(handle, frame, pixels));
    }

    void finish(int frames) throws IOException {
        checkCancelled(cancelled);
        finishNative(handle, frames);
        do {
            checkCancelled(cancelled);
        } while (!awaitFinished(handle));
        checkCancelled(cancelled);
    }

    /** Completes once AVFoundation has stopped writing the file. Until then the file must stay in place. */
    CompletableFuture<Void> released() {
        return release.completion();
    }

    /**
     * Stops AVFoundation and frees the native session. Both cancelling and draining a started finalization
     * block while the system encoder stalls, so they run on their own thread with a bounded wait.
     *
     * @throws IOException when the encoder is still running; {@link #released()} then completes later
     */
    @Override public void close() throws IOException {
        if (!closed) {
            closed = true;
            release.run();
        }
    }

    private static native int bridgeVersion();
    private static native long openNative(String path, boolean hevc, int width, int height, int fps,
                                          int averageBitrate, String manifest) throws IOException;
    private static native boolean appendOrAwaitInput(long handle, int frame, int[] pixels) throws IOException;
    private static native void finishNative(long handle, int frames) throws IOException;
    private static native boolean awaitFinished(long handle) throws IOException;
    private static native void closeNative(long handle);
}
