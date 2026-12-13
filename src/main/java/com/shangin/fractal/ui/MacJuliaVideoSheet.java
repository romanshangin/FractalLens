package com.shangin.fractal.ui;

import com.shangin.fractal.ui.JuliaVideoExportSettings.Draft;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Form;
import com.shangin.fractal.ui.JuliaVideoExportSettings.InvalidInput;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Selection;
import javafx.application.Platform;
import javafx.stage.Window;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

final class MacJuliaVideoSheet extends MacParameterSheet<Draft> {
    private final JuliaVideoExportWindow.JobSnapshot job;

    private List<SettingsWindow.Field> fields;
    private JuliaVideoFraming framing;

    static MacJuliaVideoSheet show(Window owner, JuliaVideoExportWindow.JobSnapshot job, Form form,
                                   String hint, JuliaVideoFraming framing, Consumer<Draft> apply) {
        var sheet = new MacJuliaVideoSheet(owner, job, apply);
        sheet.framing = framing;
        if (framing != null) sheet.onClosed(() -> framing.setVisible(false));
        sheet.fields = job.fields(form);
        sheet.showChoicesNative(JuliaVideoExportSettings.TITLE, hint, sheet.fields,
                new int[sheet.fields.size()], sheet.fields.stream().filter(SettingsWindow.TextField.class::isInstance)
                        .map(SettingsWindow.TextField.class::cast).map(SettingsWindow.TextField::text).toList(),
                "", "", JuliaVideoExportSettings.CONFIRM, true);
        return sheet;
    }

    private MacJuliaVideoSheet(Window owner, JuliaVideoExportWindow.JobSnapshot job, Consumer<Draft> apply) {
        super(owner, apply);
        this.job = job;
    }

    private Selection selection(String first) {
        return new Selection(Arrays.stream(first.split(",", -1)).map(Integer::parseInt).toList());
    }

    // Called synchronously by the AppKit sheet, in the same order as openChoices.
    private String visibleRows(String first, String second) {
        var selection = selection(first);
        var mask = new StringBuilder();
        for (var field : fields) mask.append(selection.visible(field.id()) ? '1' : '0');
        return mask.toString();
    }

    @Override Draft parse(String first, String second) {
        return selection(first).draft(
                List.of(second.split(THIRD_DRAFT_SEPARATOR, -1)));
    }

    @Override int invalidField(String first, String second) {
        try {
            job.validate(parse(first, second));
            return 0;
        } catch (InvalidInput invalid) {
            return invalid.input() == null ? -1 : invalid.input().index(selection(first).mp4());
        }
    }

    @Override String validationMessage(String first, String second) {
        try {
            job.validate(parse(first, second));
            return "";
        } catch (InvalidInput invalid) {
            return invalid.getMessage();
        }
    }

    @Override String estimate(String first, String second) {
        Draft draft = parse(first, second);
        Platform.runLater(() -> {
            if (isOpen() && framing != null) framing.update(draft);
        });
        return job.summary(draft);
    }
}
