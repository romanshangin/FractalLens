package com.shangin.fractal.export;

import com.shangin.fractal.scene.JuliaVideoJobManifest;
import com.shangin.fractal.scene.VideoFormat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.BooleanSupplier;

import static com.shangin.fractal.export.JuliaVideoCpuExport.checkCancelled;

/** Owns a single AVAssetWriter on the export caller. */
final class MacMp4Writer implements JuliaVideoCpuExport.FrameWriter, AutoCloseable {
    private final BooleanSupplier cancelled;
    private long handle;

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
                    if (bridgeVersion() == 1) return "";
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
    }

    @Override public int completedCount() { return 0; }
    @Override public int nextMissing(int from) { return from; }
    @Override public void begin() {}

    @Override public void writeFrame(int frame, int[] pixels) throws IOException, InterruptedException {
        do {
            checkCancelled(cancelled);
            if (appendNative(handle, frame, pixels)) return;
            Thread.sleep(5);
        } while (true);
    }

    void finish(int frames) throws IOException, InterruptedException {
        checkCancelled(cancelled);
        finishNative(handle, frames);
        while (!finishedNative(handle)) {
            checkCancelled(cancelled);
            Thread.sleep(5);
        }
        checkCancelled(cancelled);
    }

    @Override public void close() {
        if (handle != 0) {
            closeNative(handle);
            handle = 0;
        }
    }

    private static native int bridgeVersion();
    private static native long openNative(String path, boolean hevc, int width, int height, int fps,
                                          int averageBitrate, String manifest) throws IOException;
    private static native boolean appendNative(long handle, int frame, int[] pixels) throws IOException;
    private static native void finishNative(long handle, int frames) throws IOException;
    private static native boolean finishedNative(long handle) throws IOException;
    private static native void closeNative(long handle);
}
