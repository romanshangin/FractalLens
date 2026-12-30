package com.shangin.fractal.ui;

import com.shangin.fractal.scene.LyapunovParameters;
import javafx.stage.Window;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/** Native editor using the same rules as the JavaFX form. The text drafts arrive joined in the second argument. */
final class MacLyapunovSheet extends MacParameterSheet<LyapunovParameters> {
    static MacLyapunovSheet show(Window owner, LyapunovParameters current, Consumer<LyapunovParameters> apply) {
        var sheet = new MacLyapunovSheet(owner, apply);
        List<String> texts = LyapunovParameterInput.drafts(current);
        List<String> defaults = LyapunovParameterInput.drafts(LyapunovParameters.DEFAULT);
        List<SettingsWindow.Field> fields = IntStream.range(0, texts.size())
                .<SettingsWindow.Field>mapToObj(i -> new SettingsWindow.TextField("",
                        LyapunovParameterInput.FIELD_IDS.get(i), LyapunovParameterInput.LABELS.get(i), "",
                        texts.get(i), defaults.get(i)))
                .toList();
        sheet.showChoicesNative(LyapunovParameterInput.TITLE, LyapunovParameterInput.HINT, fields,
                new int[0], defaults, LyapunovParameterInput.ERROR, "Reset to Defaults", "Apply");
        return sheet;
    }

    private MacLyapunovSheet(Window owner, Consumer<LyapunovParameters> apply) { super(owner, apply); }

    @Override int invalidField(String choices, String texts) {
        return LyapunovParameterInput.invalidField(drafts(texts));
    }

    @Override LyapunovParameters parse(String choices, String texts) {
        return LyapunovParameterInput.parse(drafts(texts));
    }

    static List<String> drafts(String texts) {
        return List.of(texts.split(THIRD_DRAFT_SEPARATOR, -1));
    }
}
