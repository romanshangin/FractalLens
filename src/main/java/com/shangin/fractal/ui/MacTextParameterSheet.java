package com.shangin.fractal.ui;

import javafx.stage.Window;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/** Native editor using the same rules as the JavaFX form. The text drafts arrive joined in the second argument. */
final class MacTextParameterSheet<T> extends MacParameterSheet<T> {
    private final TextParameterCheck<T> check;

    static <T> MacTextParameterSheet<T> show(Window owner, TextParameterForm<T> form, T current, Consumer<T> apply) {
        var sheet = new MacTextParameterSheet<>(owner, form, apply);
        List<String> texts = form.drafts().apply(current);
        List<String> defaults = form.defaultDrafts();
        List<SettingsWindow.Field> fields = IntStream.range(0, texts.size())
                .<SettingsWindow.Field>mapToObj(i -> new SettingsWindow.TextField("",
                        form.fieldIds().get(i), form.labels().get(i), "", texts.get(i), defaults.get(i)))
                .toList();
        sheet.showChoicesNative(form.title(), form.hint(), fields,
                new int[0], defaults, form.error(), "Reset to Defaults", "Apply");
        return sheet;
    }

    private MacTextParameterSheet(Window owner, TextParameterForm<T> form, Consumer<T> apply) {
        super(owner, apply);
        check = new TextParameterCheck<>(form);
    }

    @Override int invalidField(String choices, String texts) {
        return check.invalidField(drafts(texts));
    }

    @Override T parse(String choices, String texts) {
        return check.parse(drafts(texts));
    }

    @Override int submit(String choices, String texts) {
        return check.submit(drafts(texts), this::resubmit);
    }

    @Override void draftsReset() {
        check.cancel();
    }

    static List<String> drafts(String texts) {
        return List.of(texts.split(THIRD_DRAFT_SEPARATOR, -1));
    }
}
