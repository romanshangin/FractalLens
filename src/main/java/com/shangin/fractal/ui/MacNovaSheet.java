package com.shangin.fractal.ui;

import com.shangin.fractal.scene.NovaParameters;
import javafx.stage.Window;

import java.util.List;
import java.util.function.Consumer;

/** Native editor using the same range as the JavaFX form. The only text draft arrives second. */
final class MacNovaSheet extends MacParameterSheet<NovaParameters> {
    static MacNovaSheet show(Window owner, NovaParameters current, Consumer<NovaParameters> apply) {
        var sheet = new MacNovaSheet(owner, apply);
        String defaultText = Double.toString(NovaParameters.DEFAULT.relaxation());
        sheet.showChoicesNative(NovaParameterInput.TITLE, NovaParameterInput.HINT,
                List.of(new SettingsWindow.TextField("", NovaParameterInput.FIELD_ID, NovaParameterInput.LABEL, "",
                        Double.toString(current.relaxation()), defaultText)),
                new int[0], List.of(defaultText), NovaParameterInput.ERROR, "Reset to Defaults", "Apply");
        return sheet;
    }

    private MacNovaSheet(Window owner, Consumer<NovaParameters> apply) { super(owner, apply); }

    @Override int invalidField(String choices, String relaxation) {
        return NovaParameterInput.isValid(relaxation) ? 0 : 1;
    }

    @Override NovaParameters parse(String choices, String relaxation) {
        return NovaParameterInput.parse(relaxation);
    }
}
