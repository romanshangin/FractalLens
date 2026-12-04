package com.shangin.fractal.ui;

import com.shangin.fractal.ui.JuliaVideoExportSettings.Draft;
import com.shangin.fractal.ui.JuliaVideoExportSettings.InvalidInput;
import javafx.stage.Window;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

final class MacJuliaVideoSheet extends MacParameterSheet<Draft> {
    private final JuliaVideoExportWindow.JobSnapshot job;

    static MacJuliaVideoSheet show(Window owner, JuliaVideoExportWindow.JobSnapshot job, Draft draft,
                                   String hint, Consumer<Draft> apply) {
        var sheet = new MacJuliaVideoSheet(owner, job, apply);
        sheet.showChoicesNative(JuliaVideoExportSettings.TITLE, hint, job.fields(draft),
                new int[]{Draft.DEFAULT.size(), 0, 0, 0, 0, 0},
                List.of(Draft.DEFAULT.width(), Draft.DEFAULT.height(), Draft.DEFAULT.duration(),
                        Draft.DEFAULT.frameRate(), Draft.DEFAULT.bitrate()),
                "", "", JuliaVideoExportSettings.CONFIRM, true);
        return sheet;
    }

    private MacJuliaVideoSheet(Window owner, JuliaVideoExportWindow.JobSnapshot job, Consumer<Draft> apply) {
        super(owner, apply);
        this.job = job;
    }

    @Override Draft parse(String first, String second) {
        return Draft.from(Arrays.stream(first.split(",", -1)).map(Integer::parseInt).toList(),
                List.of(second.split(THIRD_DRAFT_SEPARATOR, -1)));
    }

    @Override int invalidField(String first, String second) {
        try {
            job.validate(parse(first, second));
            return 0;
        } catch (InvalidInput invalid) {
            return invalid.input() == null ? -1 : invalid.input().index();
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
        return job.summary(parse(first, second));
    }
}
