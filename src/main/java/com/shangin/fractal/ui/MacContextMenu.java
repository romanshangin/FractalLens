package com.shangin.fractal.ui;

import javafx.application.Platform;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.function.IntConsumer;

/** One AppKit tracking session. All entry points and disposal belong to the FX thread. */
final class MacContextMenu implements AutoCloseable {
    private long handle;
    private boolean closed;
    private final IntConsumer completion;

    private static final class Library {
        static final boolean AVAILABLE = load();
        private static boolean load() {
            if (!System.getProperty("os.name", "").startsWith("Mac")) return false;
            try (var source = MacContextMenu.class.getResourceAsStream("native/libfractal-menu.dylib")) {
                if (source == null) throw new IOException("Packaged AppKit menu library is missing");
                var library = Files.createTempFile("fractallens-menu-", ".dylib");
                library.toFile().deleteOnExit();
                Files.copy(source, library, StandardCopyOption.REPLACE_EXISTING);
                System.load(library.toAbsolutePath().toString());
                return true;
            } catch (IOException | LinkageError | RuntimeException error) {
                System.getLogger(MacContextMenu.class.getName()).log(System.Logger.Level.WARNING,
                        "Native canvas menu unavailable; using JavaFX menu", error);
                return false;
            }
        }
    }

    static boolean isAvailable() { return Library.AVAILABLE; }

    static boolean configureUtilityWindow(Window window, Window owner) {
        if (!isAvailable()) return false;
        try {
            configureUtilityWindow(windowHandle(window), windowHandle(owner));
            return true;
        } catch (LinkageError | RuntimeException error) {
            System.getLogger(MacContextMenu.class.getName()).log(System.Logger.Level.WARNING,
                    "Using JavaFX utility window defaults", error);
            return false;
        }
    }

    private static native void configureUtilityWindow(long handle, long owner);

    /**
     * Paints the content area black behind the JavaFX layer, which can lag a resized window by
     * a frame. The window background stays unchanged because AppKit tints the title bar with it.
     */
    static void darkenContentBackground(Window window) {
        if (!isAvailable()) return;
        try {
            darkenContentBackground(windowHandle(window));
        } catch (LinkageError | RuntimeException error) {
            System.getLogger(MacContextMenu.class.getName()).log(System.Logger.Level.WARNING,
                    "Using the default window content background", error);
        }
    }

    /** Content background for tests as sRGB ARGB, or 0 when none is set. */
    static int contentBackground(Window window) { return contentBackground(windowHandle(window)); }

    private static native void darkenContentBackground(long handle);
    private static native int contentBackground(long handle);

    static long windowHandle(Window window) {
        requireFxThread();
        if (!isAvailable()) throw new IllegalStateException("Native window bridge is unavailable");
        long windowHandle = nativeWindowHandle(window);
        if (windowHandle == 0) throw new IllegalStateException("Window has no native handle");
        return windowHandle;
    }

    /** Completion receives the selected item index, or {@code -1} when tracking ends without selection. */
    static MacContextMenu show(Window window, double sceneX, double sceneY, List<String> titles,
                               IntConsumer completion) throws ReflectiveOperationException {
        if (titles.isEmpty()) throw new IllegalArgumentException("Native menu needs at least one item");
        long windowHandle = windowHandle(window);
        var session = new MacContextMenu(completion);
        session.handle = session.open(windowHandle, sceneX, sceneY, titles.toArray(String[]::new));
        if (session.handle == 0) throw new IllegalStateException("Cannot create native menu");
        return session;
    }

    private MacContextMenu(IntConsumer completion) { this.completion = completion; }

    // Called by AppKit after tracking has finished. Never run application commands in JNI.
    @SuppressWarnings("unused")
    private void completed(int selected) {
        Platform.runLater(() -> {
            if (closed) return;
            close();
            completion.accept(selected);
        });
    }

    @Override public void close() {
        requireFxThread();
        if (closed) return;
        closed = true;
        if (handle != 0) {
            dispose(handle);
            handle = 0;
        }
    }

    private static void requireFxThread() {
        if (!Platform.isFxApplicationThread()) throw new IllegalStateException("FX thread required");
    }

    private native long open(long window, double x, double y, String[] titles);
    private static native long nativeWindowHandle(Window window);
    private static native void dispose(long handle);
}
