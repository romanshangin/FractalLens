package com.shangin.fractal.ui;

import com.shangin.fractal.ui.JuliaVideoExportSettings.Draft;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Form;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Selection;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JuliaVideoExportSettingsTest {
    @Test void durationAlwaysComesBetweenFormatAndResolution() {
        var fields = new Form(Draft.DEFAULT).fields(false);
        var choices = fields.stream().filter(SettingsWindow.ChoiceField.class::isInstance)
                .map(SettingsWindow.ChoiceField.class::cast).map(SettingsWindow.ChoiceField::selected).toList();
        var format = (SettingsWindow.ChoiceField) fields.getFirst();
        for (int index = 0; index < format.choices().size(); index++) {
            var indices = new java.util.ArrayList<>(choices);
            indices.set(0, index);
            var selection = new Selection(indices);
            var labels = fields.stream().filter(field -> selection.visible(field.id()))
                    .map(SettingsWindow.Field::label).limit(5).toList();
            assertEquals(List.of("Format", "Duration (seconds)", "Resolution", "Frame rate (fps)", "Quality"),
                    labels, format.choices().get(index));
        }
    }
}
