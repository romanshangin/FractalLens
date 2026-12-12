package com.shangin.fractal.ui;

import com.shangin.fractal.ui.JuliaVideoPathDraft.CoordinateEdit;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Two full-precision fields sharing a single pending edit on the selected keyframe. */
final class JuliaKeyframeFields extends VBox {
    private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");
    private final TextField real = new TextField();
    private final TextField imaginary = new TextField();
    private final Label message = new Label();
    private final JuliaVideoPathDraft draft;
    private boolean loading;

    JuliaKeyframeFields(JuliaVideoPathDraft draft, Runnable changed, Runnable applied) {
        super(4);
        this.draft = draft;
        getChildren().addAll(row("Re", real, "real"), row("Im", imaginary, "imaginary"), message);
        message.setId("julia-video-coordinate-message");
        message.setWrapText(true);
        message.setMinHeight(USE_PREF_SIZE);
        for (TextField field : new TextField[]{real, imaginary}) {
            field.textProperty().addListener((observable, before, after) -> {
                if (loading) return;
                draft.editCoordinates(real.getText(), imaginary.getText());
                validateEdit();
                changed.run();
            });
            field.setOnAction(event -> {
                if (draft.edit() == null) return;
                if (!validateEdit()) {
                    (JuliaParameterInput.isFiniteComponent(real.getText()) ? imaginary : real).requestFocus();
                    return;
                }
                draft.set(draft.selected(), JuliaParameterInput.parse(real.getText(), imaginary.getText()));
                applied.run();
            });
        }
    }

    private static HBox row(String caption, TextField field, String component) {
        var label = new Label(caption);
        label.setMinWidth(24);
        label.setLabelFor(field);
        label.getStyleClass().add("coordinate-caption");
        field.setId("julia-video-" + component);
        field.setAccessibleText("Keyframe " + component + " coordinate");
        HBox.setHgrow(field, Priority.ALWAYS);
        var row = new HBox(6, label, field);
        row.setAlignment(Pos.BASELINE_LEFT);
        return row;
    }

    void load() {
        CoordinateEdit text = draft.edit();
        if (text == null && draft.selected() >= 0) text = CoordinateEdit.of(draft.point(draft.selected()));
        loading = true;
        try {
            real.setText(text == null ? "" : text.real());
            imaginary.setText(text == null ? "" : text.imaginary());
        } finally {
            loading = false;
        }
        validateEdit();
    }

    private boolean validateEdit() {
        boolean editing = draft.edit() != null;
        boolean badReal = editing && !JuliaParameterInput.isFiniteComponent(real.getText());
        boolean badImaginary = editing && !JuliaParameterInput.isFiniteComponent(imaginary.getText());
        real.pseudoClassStateChanged(INVALID, badReal);
        imaginary.pseudoClassStateChanged(INVALID, badImaginary);
        boolean valid = !badReal && !badImaginary;
        message.getStyleClass().setAll("label", valid ? "path-status" : "field-error");
        message.setText(valid ? "Enter to apply both coordinates. Escape to revert."
                : "Enter finite numbers for Re and Im. Escape to revert.");
        message.setManaged(editing);
        message.setVisible(editing);
        return valid;
    }
}
