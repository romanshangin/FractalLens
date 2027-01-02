package com.shangin.fractal.ui;

import com.shangin.fractal.app.BookmarkStore;
import com.shangin.fractal.render.RenderTarget;

import com.shangin.fractal.coloring.ColorStop;
import com.shangin.fractal.coloring.InteriorColor;
import javafx.scene.control.Control;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.NovaParameters;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Button;
import javafx.scene.control.Alert;
import javafx.collections.FXCollections;
import javafx.scene.control.ComboBox;
import javafx.css.PseudoClass;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.Map;
import java.util.IdentityHashMap;
import javafx.stage.Modality;

/** Focused editors reached from the menu bar; none occupies canvas space. */
final class FractalDialogs {
    private FractalDialogs() {}

    private static final Map<Window, MacNoticeSheet> HELP = new IdentityHashMap<>();
    private static final Map<Window, Dialog<Void>> HELP_FALLBACK = new IdentityHashMap<>();
    private static final Map<Window, Runnable> PALETTES = new IdentityHashMap<>();

    static boolean nativeDialog(Runnable show) {
        if (!MacParameterSheet.isAvailable()) return false;
        try {
            show.run();
            return true;
        } catch (LinkageError | RuntimeException error) {
            System.getLogger(FractalDialogs.class.getName()).log(System.Logger.Level.WARNING,
                    "Native dialog unavailable; using JavaFX dialog", error);
            return false;
        }
    }

    /** The native sheet's single validation message; the JavaFX dialog names the failing rule. */
    static final String COORDINATE_ERROR = "Enter numbers for the coordinates and a zoom of at least 1 "
            + "that this fractal can render precisely. Scientific notation, such as 1.5e-12, is supported.";
    private static final String COORDINATE_NUMBER_ERROR =
            "Enter a number for each coordinate. Scientific notation, such as 1.5e-12, is supported.";
    private static final String ZOOM_NUMBER_ERROR =
            "Enter a zoom of at least 1. Scientific notation, such as 1e30, is supported.";
    private static final String ZOOM_PRECISION_ERROR = "This fractal cannot render this zoom precisely. "
            + "Enter a smaller zoom; deep zoom is available for Mandelbrot and Julia.";

    /**
     * Go to Coordinates. Both editors apply through {@link CoordinateEditor#submit} while
     * still open, so a failed Go keeps the draft and a successful one applies exactly once.
     */
    @SuppressWarnings("resource") // ACTIVE owns the asynchronous sheet until completion or owner closure.
    static void coordinates(Window owner, CoordinateText shown, boolean deepZoom, CoordinateEditor editor) {
        if (MacParameterSheet.hasOpenSheet(owner)) return;
        if (!nativeDialog(() -> MacFormSheet.coordinates(owner, shown, coordinateHint(deepZoom), editor)))
            coordinateDialog(owner, shown, deepZoom, editor).showAndWait();
    }

    static String coordinateHint(boolean deepZoom) {
        return "Enter the center and the zoom relative to the initial view."
                + (deepZoom ? " High-precision deep zoom is active." : "");
    }

    static final String PALETTE_HINT = "Choose colors and their positions along the gradient, from 0 to 1, "
            + "and the color of points that belong to the set. Orbit Trap coloring keeps its own colors.";

    static void palette(Window owner, List<ColorStop> stops, int interiorColor, Consumer<PaletteEdit> apply) {
        if (MacParameterSheet.hasOpenSheet(owner) || PALETTES.containsKey(owner)) return;
        if (!nativeDialog(() -> {
            var sheet = MacPaletteSheet.show(owner, stops, interiorColor, apply);
            PALETTES.put(owner, sheet::close);
            sheet.onClosed(() -> PALETTES.remove(owner));
        })) {
            var dialog = paletteDialog(owner, stops, interiorColor);
            PALETTES.put(owner, dialog::close);
            dialog.setOnHidden(event -> {
                PALETTES.remove(owner);
                if (owner.isShowing() && dialog.getResult() != null) apply.accept(dialog.getResult());
            });
            dialog.show();
        }
    }

    @SuppressWarnings("resource") // ACTIVE owns the asynchronous sheet until completion or owner closure.
    static void exportSize(Window owner, RenderTarget target, Consumer<RenderTarget> apply) {
        if (MacParameterSheet.hasOpenSheet(owner)) return;
        if (!nativeDialog(() -> MacFormSheet.export(owner, target, apply)))
            exportSizeDialog(owner, target).showAndWait().ifPresent(apply);
    }

    @SuppressWarnings("resource") // ACTIVE owns the asynchronous alert until completion or owner closure.
    static void message(Window owner, String title, String detail) {
        MacParameterSheet.whenAvailable(owner, () -> {
            if (!nativeDialog(() -> MacNoticeSheet.show(owner, title, detail, false, false, ignored -> {})))
                messageDialog(owner, Alert.AlertType.ERROR, title, title, detail).show();
        });
    }

    @SuppressWarnings("resource") // ACTIVE owns the asynchronous alert until completion or owner closure.
    static void confirmExportClose(Window owner, Consumer<Boolean> result) {
        MacParameterSheet.whenAvailable(owner, () -> {
            if (!nativeDialog(() -> MacNoticeSheet.show(owner, "Close FractalLens?",
                    "A PNG export is still in progress. Closing will cancel it.", true, false, result))) {
                var dialog = exportCloseDialog(owner);
                dialog.setOnHidden(event -> result.accept(dialog.getResult() != null
                        && dialog.getResult().getButtonData() == ButtonData.YES));
                dialog.show();
            }
        });
    }

    static Dialog<RenderTarget> exportSizeDialog(
            Window owner, RenderTarget current) {
        Dialog<RenderTarget> dialog = new Dialog<>();
        dialog.setTitle("Export PNG");
        TextField width = new TextField(Integer.toString(current.width()));
        TextField height = new TextField(Integer.toString(current.height()));
        width.setId("export-width");
        height.setId("export-height");
        GridPane fields = new GridPane(12, 12);
        fields.addRow(0, label("Width (pixels)", width), width);
        fields.addRow(1, label("Height (pixels)", height), height);
        Label hint = new Label("Render a scene snapshot at independent dimensions. "
                + "The center and vertical span stay fixed; width changes the horizontal span. "
                + "Adaptive antialiasing is included. Cancel Export PNG stops the export.");
        hint.setWrapText(true);
        hint.getStyleClass().add("dialog-hint");
        Label error = errorLabel();
        Label estimate = new Label();
        estimate.setId("export-size-estimate");
        estimate.setWrapText(true);
        estimate.getStyleClass().add("dialog-hint");
        Runnable updateEstimate = () -> estimate.setText(ExportTargetInput.estimate(width.getText(), height.getText()));
        for (TextField field : List.of(width, height)) {
            field.textProperty().addListener(ignored -> {
                updateEstimate.run();
                if (error.isVisible()) validateExportTarget(dialog, width, height, error, false);
            });
        }
        updateEstimate.run();
        VBox content = new VBox(14, hint, fields, estimate, error);
        content.getStyleClass().add("dialog-body");
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().setPrefWidth(480);
        ButtonType export = new ButtonType("Export…", ButtonData.OK_DONE);
        DialogAppearance.install(dialog, owner, () -> width);
        Button confirm = DialogAppearance.buttons(dialog, export, ButtonType.CANCEL);
        confirm.addEventFilter(ActionEvent.ACTION, event -> {
            if (!validateExportTarget(dialog, width, height, error, true)) event.consume();
        });
        width.setOnAction(event -> { confirm.fire(); event.consume(); });
        height.setOnAction(event -> { confirm.fire(); event.consume(); });
        dialog.setResultConverter(button -> button == export
                ? ExportTargetInput.parse(width.getText(), height.getText()) : null);
        return dialog;
    }

    private static boolean validateExportTarget(Dialog<?> dialog, TextField width, TextField height,
                                                Label error, boolean focus) {
        int invalidIndex = ExportTargetInput.invalidField(width.getText(), height.getText());
        List<TextField> fields = List.of(width, height);
        for (int i = 0; i < fields.size(); i++) {
            boolean invalid = invalidIndex == i + 1;
            fields.get(i).pseudoClassStateChanged(PseudoClass.getPseudoClass("invalid"), invalid);
            fields.get(i).setAccessibleHelp(invalid ? ExportTargetInput.ERROR : null);
        }
        if (invalidIndex == 0) {
            clearError(dialog, error);
            return true;
        }
        showError(dialog, error, ExportTargetInput.ERROR);
        TextField firstInvalid = fields.get(invalidIndex - 1);
        if (focus) { firstInvalid.requestFocus(); firstInvalid.selectAll(); }
        return false;
    }

    /** The JavaFX Go to Coordinates editor; its result is Go after an applied or no-op Go, else empty. */
    static Dialog<ButtonType> coordinateDialog(Window owner, CoordinateText shown, boolean deepZoom,
                                               CoordinateEditor editor) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Go to Coordinates");
        TextField real = new TextField(shown.real());
        TextField imaginary = new TextField(shown.imaginary());
        TextField scale = new TextField(shown.zoom());
        real.setId("coordinate-real");
        imaginary.setId("coordinate-imaginary");
        scale.setId("coordinate-zoom");
        real.setPromptText("For example, -0.75");
        imaginary.setPromptText("For example, 0");
        scale.setPromptText("For example, 1e12");
        GridPane fields = new GridPane(12, 12);
        fields.addRow(0, label("Real", real), real);
        fields.addRow(1, label("Imaginary", imaginary), imaginary);
        fields.addRow(2, label("Zoom ×", scale), scale);
        List<TextField> inputs = List.of(real, imaginary, scale);
        for (Node field : inputs) {
            GridPane.setHgrow(field, Priority.ALWAYS);
        }
        Label hint = new Label(coordinateHint(deepZoom));
        hint.setWrapText(true);
        hint.getStyleClass().add("dialog-hint");
        Label error = errorLabel();
        VBox content = new VBox(14, hint, fields, error);
        content.getStyleClass().add("dialog-body");
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().setPrefWidth(480);
        ButtonType go = new ButtonType("Go", ButtonData.OK_DONE);
        DialogAppearance.install(dialog, owner, () -> real);
        Button confirm = DialogAppearance.buttons(dialog, go, ButtonType.CANCEL);
        // Go applies here, before the dialog closes; a failure keeps it open with the draft.
        confirm.addEventFilter(ActionEvent.ACTION, event -> {
            int invalid = editor.submit(shown, real.getText(), imaginary.getText(), scale.getText());
            if (!showCoordinateValidation(dialog, inputs, invalid, error, true)) event.consume();
        });
        for (TextField field : inputs) {
            field.setOnAction(event -> { confirm.fire(); event.consume(); });
            field.textProperty().addListener(ignored -> {
                if (error.isVisible()) showCoordinateValidation(dialog, inputs,
                        editor.invalidField(shown, real.getText(), imaginary.getText(), scale.getText()),
                        error, false);
            });
        }
        dialog.setResultConverter(button -> button == go ? go : null);
        return dialog;
    }

    static Optional<JuliaParameters> juliaParameters(Window owner, JuliaParameters current,
                                                     JuliaParameters defaults) {
        return juliaParametersDialog(owner, current, defaults).showAndWait();
    }

    static Optional<NovaParameters> novaParameters(Window owner, NovaParameters current) {
        return novaParametersDialog(owner, current).showAndWait();
    }

    static Dialog<NovaParameters> novaParametersDialog(Window owner, NovaParameters current) {
        Dialog<NovaParameters> dialog = new Dialog<>();
        dialog.setTitle(NovaParameterInput.TITLE);
        Label hint = new Label(NovaParameterInput.HINT);
        hint.setWrapText(true);
        hint.getStyleClass().add("dialog-hint");
        TextField relaxation = new TextField(Double.toString(current.relaxation()));
        relaxation.setId(NovaParameterInput.FIELD_ID);
        GridPane fields = new GridPane(12, 12);
        fields.addRow(0, label(NovaParameterInput.LABEL, relaxation), relaxation);
        GridPane.setHgrow(relaxation, Priority.ALWAYS);
        Label error = errorLabel();
        VBox content = new VBox(14, hint, fields, error);
        content.getStyleClass().add("dialog-body");
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().setPrefWidth(480);
        ButtonType reset = new ButtonType("Reset to Defaults", ButtonData.OTHER);
        ButtonType apply = new ButtonType("Apply", ButtonData.OK_DONE);
        DialogAppearance.install(dialog, owner, () -> relaxation);
        Button confirm = DialogAppearance.buttons(dialog, apply, reset, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(reset).addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            relaxation.setText(Double.toString(NovaParameters.DEFAULT.relaxation()));
            validateNovaParameters(dialog, relaxation, error);
            relaxation.requestFocus();
            relaxation.selectAll();
        });
        confirm.addEventFilter(ActionEvent.ACTION, event -> {
            if (validateNovaParameters(dialog, relaxation, error)) return;
            event.consume();
            relaxation.requestFocus();
            relaxation.selectAll();
        });
        relaxation.setOnAction(event -> { confirm.fire(); event.consume(); });
        relaxation.textProperty().addListener(ignored -> {
            if (error.isVisible()) validateNovaParameters(dialog, relaxation, error);
        });
        dialog.setResultConverter(button -> button == apply ? NovaParameterInput.parse(relaxation.getText()) : null);
        return dialog;
    }

    private static boolean validateNovaParameters(Dialog<?> dialog, TextField relaxation, Label error) {
        boolean valid = NovaParameterInput.isValid(relaxation.getText());
        relaxation.pseudoClassStateChanged(PseudoClass.getPseudoClass("invalid"), !valid);
        relaxation.setAccessibleHelp(valid ? null : NovaParameterInput.ERROR);
        if (valid) clearError(dialog, error);
        else showError(dialog, error, NovaParameterInput.ERROR);
        return valid;
    }

    static <T> Optional<T> textParameters(Window owner, TextParameterForm<T> form, T current) {
        return textParametersDialog(owner, form, current).showAndWait();
    }

    static <T> Dialog<T> textParametersDialog(Window owner, TextParameterForm<T> form, T current) {
        Dialog<T> dialog = new Dialog<>();
        dialog.setTitle(form.title());
        Label hint = new Label(form.hint());
        hint.setWrapText(true);
        hint.getStyleClass().add("dialog-hint");
        GridPane fields = new GridPane(12, 12);
        List<TextField> inputs = new ArrayList<>();
        List<String> texts = form.drafts().apply(current);
        for (int i = 0; i < texts.size(); i++) {
            TextField input = new TextField(texts.get(i));
            input.setId(form.fieldIds().get(i));
            fields.addRow(i, label(form.labels().get(i), input), input);
            GridPane.setHgrow(input, Priority.ALWAYS);
            inputs.add(input);
        }
        Label error = errorLabel();
        var check = new TextParameterCheck<>(form);
        Supplier<List<String>> drafts = () -> inputs.stream().map(TextField::getText).toList();
        VBox content = new VBox(14, hint, fields, error);
        content.getStyleClass().add("dialog-body");
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().setPrefWidth(480);
        ButtonType reset = new ButtonType("Reset to Defaults", ButtonData.OTHER);
        ButtonType apply = new ButtonType("Apply", ButtonData.OK_DONE);
        DialogAppearance.install(dialog, owner, inputs::getFirst);
        Button confirm = DialogAppearance.buttons(dialog, apply, reset, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(reset).addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            List<String> defaults = form.defaultDrafts();
            for (int i = 0; i < inputs.size(); i++) inputs.get(i).setText(defaults.get(i));
            // Also when the drafts were the defaults already, which is no edit.
            check.cancel();
            showInvalidField(dialog, form, inputs, error, check.invalidField(drafts.get()), false);
            inputs.getFirst().requestFocus();
            inputs.getFirst().selectAll();
        });
        confirm.addEventFilter(ActionEvent.ACTION, event -> {
            int invalid = check.submit(drafts.get(), () -> { if (dialog.isShowing()) confirm.fire(); });
            if (invalid != 0) event.consume();
            if (invalid != TextParameterCheck.PENDING) {
                showInvalidField(dialog, form, inputs, error, invalid, true);
            }
        });
        for (TextField input : inputs) {
            input.setOnAction(event -> { confirm.fire(); event.consume(); });
            input.textProperty().addListener(ignored -> {
                int invalid = check.invalidField(drafts.get());
                if (error.isVisible()) showInvalidField(dialog, form, inputs, error, invalid, false);
            });
        }
        dialog.setResultConverter(button -> button == apply ? check.parse(drafts.get()) : null);
        return dialog;
    }

    private static void showInvalidField(Dialog<?> dialog, TextParameterForm<?> form, List<TextField> inputs,
                                         Label error, int invalidIndex, boolean focus) {
        for (int i = 0; i < inputs.size(); i++) {
            boolean invalid = invalidIndex == i + 1;
            inputs.get(i).pseudoClassStateChanged(PseudoClass.getPseudoClass("invalid"), invalid);
            inputs.get(i).setAccessibleHelp(invalid ? form.error() : null);
        }
        if (invalidIndex == 0) {
            clearError(dialog, error);
            return;
        }
        showError(dialog, error, form.error());
        if (focus) {
            inputs.get(invalidIndex - 1).requestFocus();
            inputs.get(invalidIndex - 1).selectAll();
        }
    }

    static Optional<SettingsWindow.Values> settings(Window owner, SettingsWindow.Values current) {
        return settingsDialog(owner, current).showAndWait();
    }

    static Dialog<SettingsWindow.Values> settingsDialog(Window owner, SettingsWindow.Values current) {
        Dialog<SettingsWindow.Values> dialog = new Dialog<>();
        dialog.setTitle(SettingsWindow.TITLE);
        Label hint = new Label(SettingsWindow.HINT);
        hint.setWrapText(true);
        hint.getStyleClass().add("dialog-hint");
        VBox content = new VBox(10, hint);
        List<ComboBox<String>> choices = new ArrayList<>();
        List<TextField> texts = new ArrayList<>();
        List<Control> controls = new ArrayList<>();
        GridPane section = null;
        String sectionTitle = null;
        for (SettingsWindow.Field field : SettingsWindow.fields(current)) {
            if (!field.section().equals(sectionTitle)) {
                sectionTitle = field.section();
                section = new GridPane(12, 4);
                Label title = new Label(sectionTitle);
                title.getStyleClass().add("dialog-section");
                VBox.setMargin(title, new javafx.geometry.Insets(8, 0, 0, 0));
                content.getChildren().addAll(title, section);
            }
            Control control = switch (field) {
                case SettingsWindow.ChoiceField choiceField -> {
                    ComboBox<String> choice = new ComboBox<>(FXCollections.observableArrayList(choiceField.choices()));
                    choice.getSelectionModel().select(choiceField.selected());
                    choices.add(choice);
                    yield choice;
                }
                case SettingsWindow.TextField textField -> {
                    TextField text = new TextField(textField.text());
                    text.setPromptText(textField.defaultText());
                    texts.add(text);
                    yield text;
                }
            };
            control.setId(field.id());
            control.setMaxWidth(Double.MAX_VALUE);
            GridPane.setHgrow(control, Priority.ALWAYS);
            Label fieldHint = new Label(field.hint());
            fieldHint.setWrapText(true);
            fieldHint.getStyleClass().add("dialog-hint");
            Label fieldLabel = label(field.label(), control);
            // The wrapping hint shares the grid; keep the label column from collapsing.
            fieldLabel.setMinWidth(Region.USE_PREF_SIZE);
            int row = section.getRowCount();
            section.addRow(row, fieldLabel, control);
            section.add(fieldHint, 1, row + 1);
            GridPane.setMargin(fieldHint, new javafx.geometry.Insets(0, 0, 8, 0));
            controls.add(control);
        }
        Label error = errorLabel();
        content.getChildren().add(error);
        content.getStyleClass().add("dialog-body");
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().setPrefWidth(520);
        ButtonType reset = new ButtonType(SettingsWindow.RESET_TITLE, ButtonData.OTHER);
        ButtonType apply = new ButtonType("Apply", ButtonData.OK_DONE);
        DialogAppearance.install(dialog, owner, controls::getFirst);
        Button confirm = DialogAppearance.buttons(dialog, apply, reset, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(reset).addEventFilter(ActionEvent.ACTION, event -> {
            // Reset only changes the draft; Apply still decides whether the scene changes.
            event.consume();
            int[] defaults = SettingsWindow.defaultSelection();
            for (int index = 0; index < choices.size(); index++) {
                choices.get(index).getSelectionModel().select(defaults[index]);
            }
            List<String> defaultTexts = SettingsWindow.defaultTexts();
            for (int index = 0; index < texts.size(); index++) {
                texts.get(index).setText(defaultTexts.get(index));
            }
            validateSettingsTexts(dialog, texts, error, false);
            controls.getFirst().requestFocus();
            if (controls.getFirst() instanceof TextField first) first.selectAll();
        });
        confirm.addEventFilter(ActionEvent.ACTION, event -> {
            if (!validateSettingsTexts(dialog, texts, error, true)) event.consume();
        });
        for (TextField text : texts) {
            text.setOnAction(event -> { confirm.fire(); event.consume(); });
            text.textProperty().addListener(ignored -> {
                if (error.isVisible()) validateSettingsTexts(dialog, texts, error, false);
            });
        }
        dialog.setResultConverter(button -> button == apply
                ? SettingsWindow.selection(choices.stream()
                        .mapToInt(choice -> choice.getSelectionModel().getSelectedIndex()).toArray(),
                        texts.stream().map(TextField::getText).toList())
                : null);
        return dialog;
    }

    private static boolean validateSettingsTexts(Dialog<?> dialog, List<TextField> texts, Label error,
                                                 boolean focus) {
        int invalid = SettingsWindow.invalidText(texts.stream().map(TextField::getText).toList());
        for (int index = 0; index < texts.size(); index++) {
            boolean marked = index + 1 == invalid;
            texts.get(index).pseudoClassStateChanged(PseudoClass.getPseudoClass("invalid"), marked);
            texts.get(index).setAccessibleHelp(marked ? SettingsWindow.textHelp(index + 1) : null);
        }
        if (invalid == 0) {
            clearError(dialog, error);
            return true;
        }
        showError(dialog, error, SettingsWindow.ITERATION_ERROR);
        TextField firstInvalid = texts.get(invalid - 1);
        if (focus) { firstInvalid.requestFocus(); firstInvalid.selectAll(); }
        return false;
    }

    static Dialog<JuliaParameters> juliaParametersDialog(Window owner, JuliaParameters current,
                                                         JuliaParameters defaults) {
        Dialog<JuliaParameters> dialog = new Dialog<>();
        dialog.setTitle("Julia Parameters");
        TextField real = new TextField(Double.toString(current.real()));
        TextField imaginary = new TextField(Double.toString(current.imaginary()));
        real.setId("julia-real");
        imaginary.setId("julia-imaginary");
        GridPane fields = new GridPane(12, 12);
        fields.addRow(0, label("Real", real), real);
        fields.addRow(1, label("Imaginary", imaginary), imaginary);
        GridPane.setHgrow(real, Priority.ALWAYS);
        GridPane.setHgrow(imaginary, Priority.ALWAYS);
        Label error = errorLabel();
        VBox content = new VBox(14, fields, error);
        content.getStyleClass().add("dialog-body");
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().setPrefWidth(480);
        ButtonType reset = new ButtonType("Reset to Defaults", ButtonData.OTHER);
        ButtonType apply = new ButtonType("Apply", ButtonData.OK_DONE);
        DialogAppearance.install(dialog, owner, () -> real);
        Button confirm = DialogAppearance.buttons(dialog, apply, reset, ButtonType.CANCEL);
        Button resetButton = (Button) dialog.getDialogPane().lookupButton(reset);
        resetButton.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            real.setText(Double.toString(defaults.real()));
            imaginary.setText(Double.toString(defaults.imaginary()));
            validateJuliaParameters(dialog, real, imaginary, error, false);
            real.requestFocus();
            real.selectAll();
        });
        confirm.addEventFilter(ActionEvent.ACTION, event -> {
            if (!validateJuliaParameters(dialog, real, imaginary, error, true)) event.consume();
        });
        real.setOnAction(event -> { confirm.fire(); event.consume(); });
        imaginary.setOnAction(event -> { confirm.fire(); event.consume(); });
        for (TextField field : List.of(real, imaginary)) {
            field.textProperty().addListener(ignored -> {
                if (error.isVisible()) validateJuliaParameters(dialog, real, imaginary, error, false);
            });
        }
        dialog.setResultConverter(button -> button == apply
                ? JuliaParameterInput.parse(real.getText(), imaginary.getText()) : null);
        return dialog;
    }

    static Optional<PaletteEdit> palette(Window owner, List<ColorStop> stops, int interiorColor) {
        return paletteDialog(owner, stops, interiorColor).showAndWait();
    }

    static Dialog<PaletteEdit> paletteDialog(Window owner, List<ColorStop> stops, int interiorColor) {
        Dialog<PaletteEdit> dialog = new Dialog<>();
        dialog.setTitle("Edit Palette");
        var preview = new javafx.scene.image.ImageView();
        preview.setId("palette-preview");
        preview.setFitWidth(400);
        preview.setFitHeight(28);
        Consumer<List<ColorStop>> updatePreview = values -> {
            var palette = com.shangin.fractal.coloring.GradientPalette.cached(values);
            var image = new javafx.scene.image.WritableImage(400, 1);
            for (int i = 0; i < 400; i++) image.getPixelWriter().setArgb(i, 0, palette.color(i / 399.0));
            preview.setImage(image);
        };
        updatePreview.accept(stops);
        PaletteStopEditor editor = new PaletteStopEditor(stops, ignored -> {});
        ScrollPane scroll = new ScrollPane(editor);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setPrefViewportHeight(Math.min(280, Math.max(150, stops.size() * 46 + 42)));
        Label hint = new Label(PALETTE_HINT);
        hint.setWrapText(true);
        hint.getStyleClass().add("dialog-hint");
        javafx.scene.control.ColorPicker interior =
                new javafx.scene.control.ColorPicker(PaletteStopEditor.toColor(interiorColor));
        interior.setId("palette-interior");
        Label interiorLabel = label("Interior color", interior);
        javafx.scene.layout.HBox interiorRow = new javafx.scene.layout.HBox(12, interiorLabel, interior);
        interiorRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        Label error = errorLabel();
        VBox content = new VBox(14, hint, preview, scroll, interiorRow, error);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        content.getStyleClass().add("dialog-body");
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().setPrefWidth(460);
        ButtonType apply = new ButtonType("Apply", ButtonData.OK_DONE);
        DialogAppearance.install(dialog, owner, editor::initialFocus);
        Button confirm = DialogAppearance.buttons(dialog, apply, ButtonType.CANCEL);
        editor.setOnConfirm(confirm::fire);
        confirm.addEventFilter(ActionEvent.ACTION, event -> {
            TextField invalid = editor.commitEdits();
            if (invalid != null) {
                event.consume();
                showError(dialog, error, "Enter a position from 0 to 1 for every color stop.");
                invalid.requestFocus();
                invalid.selectAll();
            }
        });
        editor.setOnValidationChanged(() -> {
            if (editor.hasValidEdits()) {
                updatePreview.accept(editor.previewStops());
                if (error.isVisible()) clearError(dialog, error);
            }
        });
        // The interior color is opaque; the picker's custom colors may carry alpha.
        dialog.setResultConverter(button -> button == apply ? new PaletteEdit(editor.getStops(),
                0xFF000000 | PaletteStopEditor.toArgb(interior.getValue())) : null);
        dialog.initModality(Modality.NONE);
        return dialog;
    }

    static final String HELP_TEXT = "Explore the fractal\n\n"
                + "Drag to move. Use arrow keys to pan, Page Up and Page Down to zoom, and Home to reset the view.\n"
                + "Scroll with a mouse to zoom toward the pointer.\n"
                + "On a trackpad, pinch to zoom and scroll with two fingers to pan.\n\n"
                + "Use View to zoom, reset the view, enter coordinates and zoom, or go full screen.\n"
                + "View → Open Second View shows a second, independent view beside the first. "
                + "View → Link Navigation pans and zooms both views together. "
                + "The outlined view is active: menus, keyboard and Undo act on it. "
                + "When the window becomes too large to render both, the other view pauses until both fit again "
                + "or you click it.\n"
                + "Choose a formula in Fractal, then use Go to for interesting places in that fractal.\n"
                + "Go to → Interesting Places… shows curated places in every fractal with previews; "
                + "open one to switch to it, and Undo to return.\n"
                + "Each fractal returns to the view it was last left at, also after a restart; "
                + "choosing the active fractal again resets its view.\n"
                + "Choose a palette in Color. Edit Palette also sets the color of points that belong to the set; "
                + "Orbit Trap coloring keeps its own colors.\n"
                + "For Julia, edit both constant components in Render; Reset to Defaults restores -0.8 and 0.156 before Apply.\n"
                + "For Nova, edit the relaxation in Render, from 0.1 to 3.\n"
                + "For Lyapunov, edit the sequence of A and B and both iteration counts in Render. "
                + "Real is the rate A and Imaginary the rate B. Colors show stable orbits; "
                + "chaotic and unbounded ones use the interior color. "
                + "The iteration limit in Settings and Orbit Trap do not apply.\n"
                + "For Barnsley Fern, edit the number of points and the seed in Render. Colors show how densely the points "
                + "lie, and the interior color is the background. When the fern breaks up into dots at a high zoom, "
                + "add points, up to 1e15. The iteration limit in Settings and Orbit Trap do not apply.\n"
                + "For L-system, edit the axiom, rules, generations and angles in Render. Colors follow the path from "
                + "its start to its end, and the interior color is the background. Where lines overlap, the one "
                + "drawn first is visible. The iteration limit in Settings and Orbit Trap do not apply.\n"
                + "Render → Julia GPU renders Julia on the GPU in one fast pass. The image is approximate "
                + "near the set boundary and cannot be exported; turn it off for the exact image.\n"
                + "In Mandelbrot, right-click a point and choose Open Julia Set Here to open the Julia set for that point; "
                + "Open Julia Set Here at Same Zoom centers it on that point at the current zoom. "
                + "Undo returns to the Mandelbrot view.\n"
                + "Animate Palette is available when Histogram Coloring and Orbit Trap are off.\n\n"
                + "Use File → Export PNG… to save the rendered image.\n\n"
                + "Render status\n\n"
                + "The badge in the bottom-left corner shows the rendering mode and the state of the current frame. "
                + "Hover over it to see the zoom and the iteration limit, the number of points for Barnsley Fern "
                + "or the number of lines for L-system.\n"
                + "Standard (blue dot): standard-precision rendering.\n"
                + "Deep Zoom (coral dot): high-precision rendering for deep magnification "
                + "of Mandelbrot or Julia.\n"
                + "Waiting: no frame has been rendered yet.\n"
                + "Rendering N%: the frame is being calculated. "
                + "The percentage covers the whole frame, including any antialiasing pass.\n"
                + "Complete and a time: the frame, including antialiasing, finished in the time shown.\n"
                + "Interrupted: the render was cancelled before it finished.\n"
                + "Failed: the render stopped with an error.\n"
                + "Paused: the view waits because there is not enough memory to render both views.\n"
                + "During PNG export the badge also shows the export progress and its result.\n\n"
                + "Render Settings\n\n"
                + "Use Settings… (FractalLens → Settings… on macOS, File → Settings… elsewhere) "
                + "to set the iteration limit: base iterations at the initial view, "
                + "plus additional iterations each time the zoom doubles.\n"
                + "There you also choose how frames are presented, separately for standard and deep zoom:\n"
                + "Base only: only the base render is calculated; antialiasing is off.\n"
                + "Base, then antialiasing: the base render is shown first, "
                + "then an antialiasing pass smooths it.\n"
                + "Antialiased display: only finished antialiased tiles are displayed.\n"
                + "Deep zoom antialiasing is precise and can take much longer than the base render.\n\n"
                + "Navigation\n\n"
                + "Wide preview in Settings… fills edges uncovered by panning or zooming out "
                + "with a coarse preview calculated in the background beyond the window. "
                + "It uses extra CPU time and memory, is replaced by the final image, and is never exported. "
                + "This choice applies to the application and is not saved with scenes.";

    static void close(Window owner) {
        var help = HELP.remove(owner);
        if (help != null) help.close();
        var fallbackHelp = HELP_FALLBACK.remove(owner);
        if (fallbackHelp != null) fallbackHelp.close();
        var palette = PALETTES.remove(owner);
        if (palette != null) palette.run();
        MacParameterSheet.closeOwner(owner);
    }

    @SuppressWarnings("resource") // HELP retains the panel; onClosed removes an already disposed session.
    static void help(Window owner) {
        var existing = HELP.get(owner);
        if (existing != null && existing.isOpen() || HELP_FALLBACK.containsKey(owner)) return;
        if (!nativeDialog(() -> {
            var help = MacNoticeSheet.show(owner, "FractalLens Help", HELP_TEXT, false, true, ignored -> {});
            HELP.put(owner, help);
            help.onClosed(() -> HELP.remove(owner));
        })) {
            var dialog = helpDialog(owner);
            HELP_FALLBACK.put(owner, dialog);
            dialog.setOnHidden(event -> HELP_FALLBACK.remove(owner));
            dialog.show();
        }
    }

    static Dialog<Void> helpDialog(Window owner) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("FractalLens Help");
        Label content = new Label(HELP_TEXT);
        content.setWrapText(true);
        content.getStyleClass().add("dialog-body");
        // Like the native panel, the text scrolls instead of growing past the screen.
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setPrefViewportHeight(420);
        dialog.getDialogPane().setContent(scroll);
        dialog.getDialogPane().setPrefWidth(520);
        DialogAppearance.install(dialog, owner, () -> dialog.getDialogPane().lookupButton(ButtonType.CLOSE));
        DialogAppearance.buttons(dialog, ButtonType.CLOSE);
        dialog.initModality(Modality.NONE);
        return dialog;
    }

    static Dialog<String> bookmarkNameDialog(Window owner) {
        Dialog<String> dialog = new Dialog<>();
        dialog.setTitle("Add Bookmark");
        dialog.setHeaderText("Save the current scene");
        TextField name = new TextField();
        name.setId("bookmark-name");
        name.setPromptText("Bookmark name (existing names are replaced)");
        Label error = errorLabel();
        VBox content = new VBox(14, name, error);
        content.getStyleClass().add("dialog-body");
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().setPrefWidth(480);
        ButtonType save = new ButtonType("Save", ButtonData.OK_DONE);
        DialogAppearance.install(dialog, owner, () -> name);
        Button confirm = DialogAppearance.buttons(dialog, save, ButtonType.CANCEL);
        confirm.addEventFilter(ActionEvent.ACTION, event -> {
            try {
                BookmarkStore.validateName(name.getText());
                clearError(dialog, error);
            } catch (IllegalArgumentException exception) {
                showError(dialog, error, exception.getMessage());
                name.requestFocus();
                event.consume();
            }
        });
        name.setOnAction(event -> { confirm.fire(); event.consume(); });
        dialog.setResultConverter(button -> button == save
                ? BookmarkStore.validateName(name.getText()) : null);
        return dialog;
    }

    static Alert exportCloseDialog(Window owner) {
        ButtonType close = new ButtonType("Yes, Close", ButtonData.YES);
        ButtonType stay = new ButtonType("No, Return", ButtonData.CANCEL_CLOSE);
        Alert dialog = new Alert(Alert.AlertType.CONFIRMATION);
        dialog.setTitle("Close FractalLens?");
        dialog.setHeaderText("Close FractalLens?");
        dialog.setContentText("A PNG export is still in progress. Closing will cancel it.");
        dialog.getDialogPane().setPrefWidth(480);
        DialogAppearance.install(dialog, owner, () -> dialog.getDialogPane().lookupButton(stay));
        DialogAppearance.buttons(dialog, stay, close);
        return dialog;
    }

    static Alert messageDialog(Window owner, Alert.AlertType type, String title, String header, String message) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(header);
        alert.setContentText(message);
        alert.getDialogPane().setPrefWidth(480);
        DialogAppearance.install(alert, owner, () -> alert.getDialogPane().lookupButton(ButtonType.OK));
        DialogAppearance.buttons(alert, ButtonType.OK);
        return alert;
    }

    private static Label errorLabel() {
        Label error = new Label();
        error.setId("dialog-validation-error");
        error.getStyleClass().add("dialog-error");
        error.setWrapText(true);
        error.setMinHeight(Region.USE_PREF_SIZE);
        error.setVisible(false);
        error.setManaged(false);
        return error;
    }

    private static boolean showCoordinateValidation(Dialog<?> dialog, List<TextField> fields, int invalidIndex,
                                                    Label error, boolean focus) {
        for (int i = 0; i < fields.size(); i++) {
            boolean invalid = i + 1 == invalidIndex;
            fields.get(i).pseudoClassStateChanged(PseudoClass.getPseudoClass("invalid"), invalid);
            fields.get(i).setAccessibleHelp(invalid ? (i < 2
                    ? "Enter a number; scientific notation is supported."
                    : "Enter a zoom of at least 1 that this fractal can render precisely.") : null);
        }
        if (invalidIndex == 0) {
            clearError(dialog, error);
            return true;
        }
        showError(dialog, error, invalidIndex < 3 ? COORDINATE_NUMBER_ERROR
                : CoordinateTarget.isZoom(fields.get(2).getText()) ? ZOOM_PRECISION_ERROR : ZOOM_NUMBER_ERROR);
        TextField firstInvalid = fields.get(invalidIndex - 1);
        if (focus) { firstInvalid.requestFocus(); firstInvalid.selectAll(); }
        return false;
    }

    private static boolean validateJuliaParameters(Dialog<?> dialog, TextField real, TextField imaginary,
                                                    Label error, boolean focus) {
        TextField firstInvalid = null;
        for (TextField field : List.of(real, imaginary)) {
            boolean invalid = !JuliaParameterInput.isFiniteComponent(field.getText());
            field.pseudoClassStateChanged(PseudoClass.getPseudoClass("invalid"), invalid);
            field.setAccessibleHelp(invalid ? "Enter a finite number." : null);
            if (invalid && firstInvalid == null) firstInvalid = field;
        }
        if (firstInvalid == null) {
            clearError(dialog, error);
            return true;
        }
        showError(dialog, error, "Enter finite real and imaginary values.");
        if (focus) { firstInvalid.requestFocus(); firstInvalid.selectAll(); }
        return false;
    }

    static void showError(Dialog<?> dialog, Label error, String message) {
        boolean changed = !error.isVisible();
        error.setText(message);
        error.setVisible(true);
        error.setManaged(true);
        if (changed) resizeForValidation(dialog);
    }

    static void clearError(Dialog<?> dialog, Label error) {
        boolean changed = error.isVisible();
        error.setVisible(false);
        error.setManaged(false);
        if (changed) resizeForValidation(dialog);
    }

    static void resizeForValidation(Dialog<?> dialog) {
        if (!dialog.isShowing()) return;
        // Establish the wrapped label's width before measuring the window.
        var pane = dialog.getDialogPane();
        pane.applyCss();
        pane.layout();
        // Only the height follows the message. sizeToScene() would also recompute the width
        // from unwrapped preferred sizes, which can narrow a form of wrapping hints until its
        // labels are ellipsized; measuring at the current width keeps every hint wrapped.
        // The scene receives a requested window size only on a later pulse, so the window
        // frame height is measured once, while the window and its scene still agree.
        Window window = pane.getScene().getWindow();
        double frame = (double) pane.getProperties().computeIfAbsent(VALIDATION_FRAME_HEIGHT,
                key -> window.getHeight() - pane.getScene().getHeight());
        window.setHeight(pane.prefHeight(pane.getWidth()) + frame);
    }

    private static final Object VALIDATION_FRAME_HEIGHT = new Object();

    private static Label label(String text, Node field) {
        Label label = new Label(text);
        label.setLabelFor(field);
        return label;
    }

}
