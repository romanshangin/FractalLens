package com.shangin.fractal.ui;

import javafx.stage.Window;

/**
 * The one video export and the one frame preview of a main window, shared by its views. Each
 * render's memory admission assumes no other. All state belongs to the FX thread.
 */
final class JuliaVideoJobs {
    /** An export with a progress window. */
    interface Export {
        void focus();
    }

    private Export active;
    private JuliaVideoFrameWindow frameWindow;
    private Object frameSource;

    boolean isExporting() {
        return active != null;
    }

    /** Brings the progress of a running export to the front; returns whether there is one. */
    boolean focusExport() {
        if (active == null) return false;
        active.focus();
        return true;
    }

    void begin(Export export) {
        if (active != null) throw new IllegalStateException("An export is already running");
        active = export;
    }

    void end(Export export) {
        if (active == export) active = null;
    }

    /** The frame preview window, now showing frames of {@code source}. */
    JuliaVideoFrameWindow frameWindow(Window owner, Object source) {
        if (frameWindow == null) frameWindow = new JuliaVideoFrameWindow(owner);
        frameSource = source;
        return frameWindow;
    }

    /** Stops the frame in progress; returns the thread still draining it, or {@code null}. */
    Thread cancelFrame() {
        return frameWindow == null ? null : frameWindow.cancelRendering();
    }

    /** Closes the frame preview if it shows a frame of {@code source}. */
    void closeFrame(Object source) {
        if (frameSource != source) return;
        frameSource = null;
        frameWindow.close();
    }
}
