package com.shangin.fractal.ui;

import java.util.List;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/**
 * Texts and input rules of a fractal parameter editor with text fields, shared by its AppKit
 * and JavaFX presentations. Drafts, labels and field IDs are in the same order.
 *
 * @param drafts field texts of valid parameters
 * @param invalidField zero for valid drafts, otherwise the one-based index of the first invalid
 *         one. Another number of drafts means that text pasted into a native field held the
 *         separator of the packed drafts. Its field is unknown, so the first one is reported.
 *         It runs on the JavaFX thread after every edit and must be quick.
 * @param parse parameters from valid drafts
 * @param parseField zero when parsing is quick and accepts all drafts without an invalid field.
 *         Otherwise parsing can take long and runs on a background thread, and drafts that it
 *         rejects with an {@link IllegalArgumentException} are reported at this field.
 */
record TextParameterForm<T>(String title, String hint, List<String> labels, List<String> fieldIds, String error,
                            T defaults, Function<T, List<String>> drafts, ToIntFunction<List<String>> invalidField,
                            Function<List<String>, T> parse, int parseField) {
    List<String> defaultDrafts() {
        return drafts.apply(defaults);
    }
}
