package com.shangin.fractal.ui;

import javafx.application.Platform;

import java.util.List;

/**
 * Decides whether an open editor may apply its drafts. A form whose parsing can take long parses
 * them on a background thread, and the editor applies that result instead of parsing again.
 * All methods run on the JavaFX thread.
 */
final class TextParameterCheck<T> {
    /** The drafts are being parsed; the editor stays open until the retry. No field has this index. */
    static final int PENDING = Integer.MIN_VALUE;

    private final TextParameterForm<T> form;
    /** Drafts that are being parsed or have been parsed, or null. */
    private List<String> checked;
    private boolean pending;
    private T result;

    TextParameterCheck(TextParameterForm<T> form) {
        this.form = form;
    }

    /**
     * Zero when the drafts can be applied, the one-based index of an invalid field, or
     * {@link #PENDING}. After that the retry runs once, unless the drafts are edited before, and
     * submits the same drafts again to get the answer.
     */
    int submit(List<String> drafts, Runnable retry) {
        int invalid = invalidField(drafts);
        if (invalid != 0 || form.parseField() == 0) return invalid;
        if (checked == null) start(drafts, retry);
        if (pending) return PENDING;
        return result == null ? form.parseField() : 0;
    }

    /** The quick part of the rules, for drafts that may have been edited. */
    int invalidField(List<String> drafts) {
        if (!drafts.equals(checked)) cancel();
        return form.invalidField().applyAsInt(drafts);
    }

    /** Parameters from drafts that {@link #submit} accepted. */
    T parse(List<String> drafts) {
        return result != null && drafts.equals(checked) ? result : form.parse().apply(drafts);
    }

    /** Forgets the drafts, so that a running parse has no effect. */
    void cancel() {
        checked = null;
        pending = false;
        result = null;
    }

    private void start(List<String> drafts, Runnable retry) {
        checked = drafts;
        pending = true;
        Thread.ofPlatform().daemon().name("parameter-check").start(() -> {
            T parsed = null;
            try {
                parsed = form.parse().apply(drafts);
            } catch (IllegalArgumentException invalid) {
                // Reported at the field of the form.
            } finally {
                T value = parsed;
                Platform.runLater(() -> {
                    // The same list, not equal drafts: those may belong to a later check.
                    if (checked != drafts) return;
                    pending = false;
                    result = value;
                    retry.run();
                });
            }
        });
    }
}
