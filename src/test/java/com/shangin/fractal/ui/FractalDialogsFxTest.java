package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.ColorStop;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.scene.AntialiasSettings;
import com.shangin.fractal.scene.FernParameters;
import com.shangin.fractal.scene.InteractiveRenderMode;
import com.shangin.fractal.scene.IterationSettings;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.LSystemParameters;
import com.shangin.fractal.scene.LyapunovParameters;
import com.shangin.fractal.scene.NovaParameters;
import com.shangin.fractal.scene.WidePreviewSettings;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.PixelFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
class FractalDialogsFxTest {
    private Stage owner;
    private TextField ownerField;

    @BeforeAll static void start() throws Exception {
        var ready = new CountDownLatch(1);
        Platform.startup(() -> { Platform.setImplicitExit(false); ready.countDown(); });
        assertTrue(ready.await(10, TimeUnit.SECONDS));
    }
    @AfterAll static void stop() { Platform.exit(); }
    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
    @BeforeEach void owner() throws Exception {
        fx(() -> {
            ownerField = new TextField("Owner focus");
            owner = new Stage();
            owner.setScene(new Scene(new StackPane(ownerField), 640, 440));
            owner.show(); owner.toFront(); ownerField.requestFocus(); return null;
        });
    }
    @AfterEach void closeOwner() throws Exception { fx(() -> { owner.close(); return null; }); }

    private static Button primary(Dialog<?> dialog) {
        return dialog.getDialogPane().getButtonTypes().stream()
                .map(type -> (Button) dialog.getDialogPane().lookupButton(type))
                .filter(Button::isDefaultButton).findFirst().orElseThrow();
    }

    @Test void bookmarkFallbackUsesCharacterLimitAndPreservesInvalidDraft() throws Exception {
        var dialog = fx(() -> FractalDialogs.bookmarkNameDialog(owner));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                var name = field(dialog, "bookmark-name");
                assertSame(name, dialog.getDialogPane().getScene().getFocusOwner());
                String invalid = "🌌".repeat(81);
                name.setText(invalid);
                primary(dialog).fire();
                assertTrue(dialog.isShowing());
                assertEquals(invalid, name.getText());
                assertEquals(com.shangin.fractal.app.BookmarkStore.NAME_ERROR,
                        ((Label) dialog.getDialogPane().lookup("#dialog-validation-error")).getText());
                name.setText("🌌".repeat(80));
                name.fireEvent(new ActionEvent());
                assertFalse(dialog.isShowing());
                assertEquals("🌌".repeat(80), dialog.getResult());
                return null;
            });
        } finally { fx(() -> { dialog.close(); return null; }); }
    }
    private static TextField field(Dialog<?> dialog, String id) {
        return (TextField) dialog.getDialogPane().lookup("#" + id);
    }
    private static void escape(Dialog<?> dialog) {
        dialog.getDialogPane().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE,
                false, false, false, false));
    }
    private static void snapshot(Dialog<?> dialog, String name) throws Exception {
        var pane = dialog.getDialogPane();
        pane.applyCss(); pane.layout();
        var image = pane.snapshot(null, null);
        int width = (int) image.getWidth(), height = (int) image.getHeight();
        int[] pixels = new int[width * height];
        image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
        var output = new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        output.setRGB(0, 0, width, height, pixels, 0, width);
        Path directory = Path.of("target/dialog-qa");
        Files.createDirectories(directory);
        javax.imageio.ImageIO.write(output, "png", directory.resolve(name + ".png").toFile());
    }

    @Test void coordinatesThemeFocusOrderValidationAndExactResult() throws Exception {
        var editor = new RecordingCoordinateEditor(target -> target.zoom() == null
                || target.zoom().compareTo(new BigDecimal("1E12")) <= 0);
        var dialog = fx(() -> FractalDialogs.coordinateDialog(owner, new CoordinateText("-0.75", "0", "1.25"),
                false, editor));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                var pane = dialog.getDialogPane();
                var real = field(dialog, "coordinate-real");
                var imaginary = field(dialog, "coordinate-imaginary");
                var zoom = field(dialog, "coordinate-zoom");
                assertEquals("1.25", zoom.getText());
                assertTrue(zoom.isEditable());
                assertSame(real, pane.getScene().getFocusOwner());
                assertEquals(real.getText(), real.getSelectedText());
                pane.getScene().getPreferences().setColorScheme(ColorScheme.LIGHT);
                pane.applyCss(); pane.layout();
                assertEquals(Color.web("#f5f5f5"), pane.getBackground().getFills().getFirst().getFill());
                assertEquals(Color.WHITE, real.getBackground().getFills().getFirst().getFill());
                Button go = primary(dialog);
                Color actualAccent = (Color) go.getBackground().getFills().getFirst().getFill();
                Color systemAccent = Platform.getPreferences().getAccentColor();
                assertEquals(systemAccent.getRed(), actualAccent.getRed(), 1.0 / 255);
                assertEquals(systemAccent.getGreen(), actualAccent.getGreen(), 1.0 / 255);
                assertEquals(systemAccent.getBlue(), actualAccent.getBlue(), 1.0 / 255);
                var cancel = (Button) pane.lookupButton(ButtonType.CANCEL);
                assertTrue(go.localToScene(go.getBoundsInLocal()).getMinX()
                        > cancel.localToScene(cancel.getBoundsInLocal()).getMinX());
                assertTrue(cancel.isCancelButton());
                snapshot(dialog, "coordinates-light");

                pane.getScene().getPreferences().setColorScheme(ColorScheme.DARK);
                pane.applyCss();
                assertEquals(Color.web("#292929"), pane.getBackground().getFills().getFirst().getFill());
                real.setText("bad value");
                real.fireEvent(new ActionEvent());
                assertTrue(dialog.isShowing());
                assertTrue(pane.lookup("#dialog-validation-error").isVisible());
                assertSame(real, pane.getScene().getFocusOwner());
                assertEquals("bad value", real.getText());
                snapshot(dialog, "coordinates-dark-validation");
                var error = pane.lookup("#dialog-validation-error");
                assertTrue(go.localToScene(go.getBoundsInLocal()).getMinY()
                        - error.localToScene(error.getBoundsInLocal()).getMaxY() >= 16,
                        "Wrapped validation text must leave space above the actions");

                real.setText("-0.743643887037151000000000000000000001");
                imaginary.setText("1.25e-30");
                assertFalse(pane.lookup("#dialog-validation-error").isVisible());
                for (String invalid : List.of("0.5", "zoom", "1e13")) {
                    zoom.setText(invalid);
                    zoom.fireEvent(new ActionEvent());
                    assertTrue(dialog.isShowing(), invalid);
                    assertSame(zoom, pane.getScene().getFocusOwner());
                    assertEquals(invalid, zoom.getText());
                    assertTrue(((Label) pane.lookup("#dialog-validation-error")).getText()
                            .contains(invalid.equals("1e13") ? "precisely" : "at least 1"), invalid);
                }
                zoom.setText("1e12");
                assertFalse(pane.lookup("#dialog-validation-error").isVisible());
                assertTrue(editor.applied.isEmpty(), "Failed or live validation must not apply");
                imaginary.fireEvent(new ActionEvent());
                assertFalse(dialog.isShowing());
                assertEquals(List.of(new CoordinateTarget(new BigDecimal(real.getText()),
                        new BigDecimal(imaginary.getText()), new BigDecimal("1e12"))), editor.applied);
                return null;
            });
            fx(() -> { assertSame(ownerField, owner.getScene().getFocusOwner()); return null; });
        } finally { fx(() -> { dialog.close(); return null; }); }
    }

    @Test void paletteCommitsDraftAndRejectsInvalidTextWithoutLosingIt() throws Exception {
        var dialog = fx(() -> FractalDialogs.paletteDialog(owner, List.of(
                new ColorStop(0, 0xff000000), new ColorStop(1, 0xffffffff)), 0xFF000000));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                var editor = (PaletteStopEditor) ((ScrollPane) dialog.getDialogPane().lookup(".scroll-pane")).getContent();
                TextField position = editor.initialFocus();
                var focusedSpinner = assertInstanceOf(Spinner.class, dialog.getDialogPane().getScene().getFocusOwner());
                assertSame(position, focusedSpinner.getEditor());
                assertEquals(position.getText(), position.getSelectedText());
                dialog.getDialogPane().getScene().getPreferences().setColorScheme(ColorScheme.LIGHT);
                snapshot(dialog, "palette-light");
                for (String invalid : List.of("NaN", "Infinity", "1.1", "-0.1", "bad", "")) {
                    position.setText(invalid);
                    position.fireEvent(new ActionEvent());
                    assertTrue(dialog.isShowing(), invalid);
                    assertEquals(invalid, position.getText());
                    assertTrue(dialog.getDialogPane().lookup("#dialog-validation-error").isVisible());
                }
                // Spinner's focus-loss commit must not revert invalid text to the previous value.
                position.setText("invalid draft");
                primary(dialog).requestFocus();
                assertEquals("invalid draft", position.getText());
                dialog.getDialogPane().getScene().getPreferences().setColorScheme(ColorScheme.DARK);
                snapshot(dialog, "palette-dark-validation");
                position.setText("0.375");
                primary(dialog).fire(); // Apply without pressing Enter or leaving the editor first.
                assertFalse(dialog.isShowing());
                assertEquals(.375, dialog.getResult().stops().getFirst().position(), 1e-12);
                return null;
            });
        } finally { fx(() -> { dialog.close(); return null; }); }
    }

    @Test void paletteEditsTheOpaqueInteriorColorWithItsStopsAndCancelDiscardsIt() throws Exception {
        var stops = List.of(new ColorStop(0, 0xff102030), new ColorStop(1, 0xffffffff));
        var dialog = fx(() -> FractalDialogs.paletteDialog(owner, stops, 0xFF336699));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                var pane = dialog.getDialogPane();
                var interior = (ColorPicker) pane.lookup("#palette-interior");
                assertEquals(Color.rgb(0x33, 0x66, 0x99), interior.getValue());
                pane.getScene().getPreferences().setColorScheme(ColorScheme.LIGHT);
                snapshot(dialog, "palette-interior-light");
                pane.getScene().getPreferences().setColorScheme(ColorScheme.DARK);
                snapshot(dialog, "palette-interior-dark");
                interior.setValue(Color.rgb(0x20, 0xC0, 0x40, 0.25));
                primary(dialog).fire();
                assertEquals(new PaletteEdit(stops, 0xFF20C040), dialog.getResult(),
                        "Apply returns the stops with the interior color, always opaque");
                return null;
            });
        } finally { fx(() -> { dialog.close(); return null; }); }

        var cancelled = fx(() -> FractalDialogs.paletteDialog(owner, stops, 0xFF336699));
        try {
            fx(() -> { cancelled.show(); return null; });
            fx(() -> {
                ((ColorPicker) cancelled.getDialogPane().lookup("#palette-interior")).setValue(Color.WHITE);
                escape(cancelled);
                return null;
            });
            fx(() -> { assertFalse(cancelled.isShowing()); assertNull(cancelled.getResult()); return null; });
        } finally { fx(() -> { cancelled.close(); return null; }); }
    }

    @Test void palettePreviewRetainsLastValidGradientUntilAllDraftsAreCorrected() throws Exception {
        var dialog = fx(() -> FractalDialogs.paletteDialog(owner, List.of(
                new ColorStop(0, 0xff000000), new ColorStop(1, 0xffffffff)), 0xFF000000));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                var pane = dialog.getDialogPane();
                var editor = (PaletteStopEditor) ((ScrollPane) pane.lookup(".scroll-pane")).getContent();
                var preview = (javafx.scene.image.ImageView) pane.lookup("#palette-preview");
                var picker = (ColorPicker) editor.lookup(".color-picker");
                var position = editor.initialFocus();
                int[] validPixels = palettePreviewPixels(preview);
                for (String invalid : List.of("invalid", "NaN", "Infinity", "-0.1", "1.1", "")) {
                    position.setText(invalid);
                    primary(dialog).fire();
                    picker.setValue(Color.RED);
                    picker.fireEvent(new ActionEvent());
                    assertEquals(invalid, position.getText());
                    assertFalse(editor.hasValidEdits());
                    assertTrue(pane.lookup("#dialog-validation-error").isVisible());
                    assertArrayEquals(validPixels, palettePreviewPixels(preview),
                            "Changing color with an invalid position must retain the last valid gradient");
                }
                editor.getChildren().stream().filter(Button.class::isInstance)
                        .map(Button.class::cast).findFirst().orElseThrow().fire();
                assertArrayEquals(validPixels, palettePreviewPixels(preview),
                        "Adding a stop must not publish an invalid draft");
                var rows = (javafx.scene.layout.VBox) editor.getChildren().getFirst();
                var addedRow = (javafx.scene.layout.HBox) rows.getChildren().getLast();
                ((Button) addedRow.getChildren().getLast()).fire();
                assertArrayEquals(validPixels, palettePreviewPixels(preview),
                        "Removing a stop must not publish a remaining invalid draft");

                position.setText("0.25");
                assertFalse(pane.lookup("#dialog-validation-error").isVisible());
                var expected = com.shangin.fractal.coloring.GradientPalette.cached(List.of(
                        new ColorStop(.25, 0xffff0000), new ColorStop(1, 0xffffffff)));
                int[] expectedPixels = java.util.stream.IntStream.range(0, 400)
                        .map(i -> expected.color(i / 399.0)).toArray();
                assertArrayEquals(expectedPixels, palettePreviewPixels(preview));
                picker.setValue(Color.BLUE);
                picker.fireEvent(new ActionEvent());
                var correctedPalette = com.shangin.fractal.coloring.GradientPalette.cached(List.of(
                        new ColorStop(.25, 0xff0000ff), new ColorStop(1, 0xffffffff)));
                assertArrayEquals(java.util.stream.IntStream.range(0, 400)
                        .map(i -> correctedPalette.color(i / 399.0)).toArray(), palettePreviewPixels(preview),
                        "Color changes must use the current valid position draft before Apply");
                primary(dialog).fire();
                assertFalse(dialog.isShowing());
                assertEquals(List.of(new ColorStop(.25, 0xff0000ff), new ColorStop(1, 0xffffffff)),
                        dialog.getResult().stops());
                return null;
            });
        } finally { fx(() -> { dialog.close(); return null; }); }
    }

    private static int[] palettePreviewPixels(javafx.scene.image.ImageView preview) {
        int[] pixels = new int[400];
        preview.getImage().getPixelReader().getPixels(0, 0, 400, 1,
                PixelFormat.getIntArgbInstance(), pixels, 0, 400);
        return pixels;
    }

    @Test void exportEditorHighlightsOnlyTheInvalidFieldInLightAndDark() throws Exception {
        var dialog = fx(() -> FractalDialogs.exportSizeDialog(owner, new com.shangin.fractal.render.RenderTarget(640, 440)));
        var invalid = javafx.css.PseudoClass.getPseudoClass("invalid");
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                dialog.getDialogPane().getScene().getPreferences().setColorScheme(ColorScheme.LIGHT);
                snapshot(dialog, "export-light");
                field(dialog, "export-width").setText("1");
                primary(dialog).fire();
                assertTrue(dialog.isShowing());
                return null;
            });
            // The window grows for the error message on a later pulse.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (fx(() -> dialog.getDialogPane().getHeight() + 0.5
                    < dialog.getDialogPane().prefHeight(dialog.getDialogPane().getWidth()))) {
                assertTrue(System.nanoTime() < deadline, "The dialog must grow for the validation message");
                Thread.sleep(20);
            }
            fx(() -> {
                var pane = dialog.getDialogPane();
                TextField width = field(dialog, "export-width");
                TextField height = field(dialog, "export-height");
                javafx.scene.paint.Paint error = null;
                for (ColorScheme scheme : List.of(ColorScheme.LIGHT, ColorScheme.DARK)) {
                    pane.getScene().getPreferences().setColorScheme(scheme);
                    pane.applyCss();
                    assertTrue(width.getPseudoClassStates().contains(invalid), scheme.name());
                    assertFalse(height.getPseudoClassStates().contains(invalid), scheme.name());
                    error = borderColor(width);
                    assertNotEquals(borderColor(height), error, scheme.name());
                    snapshot(dialog, "export-" + scheme.name().toLowerCase(java.util.Locale.ROOT) + "-validation");
                }
                width.setText("640");
                pane.applyCss();
                assertFalse(width.getPseudoClassStates().contains(invalid));
                assertNotEquals(error, borderColor(width), "A corrected draft loses the highlight");
                assertFalse(pane.lookup("#dialog-validation-error").isVisible());
                return null;
            });
        } finally {
            fx(() -> { dialog.close(); return null; });
        }
    }

    private static javafx.scene.paint.Paint borderColor(TextField field) {
        var border = field.getBorder();
        return border == null || border.getStrokes().isEmpty() ? null : border.getStrokes().getFirst().getTopStroke();
    }

    @Test void juliaEditorResetsBothFieldsAndAppliesOnlyValidValues() throws Exception {
        JuliaParameters custom = new JuliaParameters(-0.4, 0.6);
        var dialog = fx(() -> FractalDialogs.juliaParametersDialog(owner, custom, new JuliaParameters()));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                var pane = dialog.getDialogPane();
                TextField real = field(dialog, "julia-real");
                TextField imaginary = field(dialog, "julia-imaginary");
                assertSame(real, pane.getScene().getFocusOwner());
                assertEquals("-0.4", real.getText());
                assertEquals("0.6", imaginary.getText());
                pane.getScene().getPreferences().setColorScheme(ColorScheme.LIGHT);
                snapshot(dialog, "julia-light");
                real.setText("NaN");
                imaginary.setText("1e309");
                primary(dialog).fire();
                assertTrue(dialog.isShowing());
                assertEquals("NaN", real.getText());
                assertEquals("1e309", imaginary.getText());
                assertTrue(pane.lookup("#dialog-validation-error").isVisible());
                pane.getScene().getPreferences().setColorScheme(ColorScheme.DARK);
                snapshot(dialog, "julia-dark-validation");
                real.setText(" -4e-1 ");
                primary(dialog).fire();
                assertTrue(dialog.isShowing());
                assertSame(imaginary, pane.getScene().getFocusOwner());
                assertNull(real.getAccessibleHelp());
                assertEquals("Enter a finite number.", imaginary.getAccessibleHelp());
                assertEquals("1e309", imaginary.getText());
                Button reset = pane.getButtonTypes().stream()
                        .filter(type -> "Reset to Defaults".equals(type.getText()))
                        .map(type -> (Button) pane.lookupButton(type)).findFirst().orElseThrow();
                reset.fire();
                assertTrue(dialog.isShowing());
                assertEquals("-0.8", real.getText());
                assertEquals("0.156", imaginary.getText());
                assertFalse(pane.lookup("#dialog-validation-error").isVisible());
                primary(dialog).fire();
                assertEquals(new JuliaParameters(), dialog.getResult());
                return null;
            });
        } finally { fx(() -> { dialog.close(); return null; }); }

        var cancelled = fx(() -> FractalDialogs.juliaParametersDialog(owner, custom, new JuliaParameters()));
        try {
            fx(() -> { cancelled.show(); return null; });
            fx(() -> {
                Button reset = cancelled.getDialogPane().getButtonTypes().stream()
                        .filter(type -> "Reset to Defaults".equals(type.getText()))
                        .map(type -> (Button) cancelled.getDialogPane().lookupButton(type))
                        .findFirst().orElseThrow();
                reset.fire();
                ((Button) cancelled.getDialogPane().lookupButton(ButtonType.CANCEL)).fire();
                assertNull(cancelled.getResult());
                return null;
            });
        } finally { fx(() -> { cancelled.close(); return null; }); }
    }

    @Test void juliaEditorResetsToTheDefaultsOfItsFamily() throws Exception {
        var defaults = JuliaParameters.defaultFor(com.shangin.fractal.formula.FractalPreset.BURNING_SHIP_JULIA);
        var dialog = fx(() -> FractalDialogs.juliaParametersDialog(owner, new JuliaParameters(-0.4, 0.6), defaults));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                var pane = dialog.getDialogPane();
                pane.getButtonTypes().stream().filter(type -> "Reset to Defaults".equals(type.getText()))
                        .map(type -> (Button) pane.lookupButton(type)).findFirst().orElseThrow().fire();
                assertEquals("-0.75", field(dialog, "julia-real").getText());
                assertEquals("-1.1", field(dialog, "julia-imaginary").getText());
                primary(dialog).fire();
                assertEquals(defaults, dialog.getResult());
                return null;
            });
        } finally { fx(() -> { dialog.close(); return null; }); }
    }

    @Test void novaEditorValidatesTheRangeKeepsTheDraftAndResets() throws Exception {
        var dialog = fx(() -> FractalDialogs.novaParametersDialog(owner, new NovaParameters(1.5)));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                TextField relaxation = field(dialog, "nova-relaxation");
                assertEquals("1.5", relaxation.getText());
                for (String invalid : List.of("", "text", "NaN", "0", "3.01")) {
                    relaxation.setText(invalid);
                    primary(dialog).fire();
                    assertTrue(dialog.isShowing(), invalid);
                    assertEquals(invalid, relaxation.getText());
                    assertNull(dialog.getResult());
                }
                var pane = dialog.getDialogPane();
                pane.getButtonTypes().stream().filter(type -> "Reset to Defaults".equals(type.getText()))
                        .map(type -> (Button) pane.lookupButton(type)).findFirst().orElseThrow().fire();
                assertEquals("1.0", relaxation.getText());
                assertTrue(dialog.isShowing());
                relaxation.setText(" 0.5 ");
                primary(dialog).fire();
                assertEquals(new NovaParameters(0.5), dialog.getResult());
                return null;
            });
        } finally { fx(() -> { dialog.close(); return null; }); }
    }

    @Test void lyapunovEditorValidatesEveryFieldKeepsDraftsAndResets() throws Exception {
        var dialog = fx(() -> FractalDialogs.textParametersDialog(owner, LyapunovParameterInput.FORM,
                new LyapunovParameters("BBA", 50, 90)));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                var ids = LyapunovParameterInput.FIELD_IDS;
                var inputs = ids.stream().map(id -> field(dialog, id)).toList();
                var texts = List.of("BBA", "50", "90");
                assertEquals(texts, inputs.stream().map(TextField::getText).toList());
                for (int i = 0; i < inputs.size(); i++) {
                    for (String invalid : List.of("", "text", "0", "ABC")) {
                        inputs.get(i).setText(invalid);
                        primary(dialog).fire();
                        assertTrue(dialog.isShowing(), invalid);
                        assertEquals(invalid, inputs.get(i).getText());
                        assertTrue(inputs.get(i).isFocused(), "The invalid field takes focus");
                        assertEquals(LyapunovParameterInput.ERROR, inputs.get(i).getAccessibleHelp());
                        assertNull(dialog.getResult());
                    }
                    inputs.get(i).setText(texts.get(i));
                    assertNull(inputs.get(i).getAccessibleHelp(), "A corrected field clears its error");
                }
                var pane = dialog.getDialogPane();
                pane.getButtonTypes().stream().filter(type -> "Reset to Defaults".equals(type.getText()))
                        .map(type -> (Button) pane.lookupButton(type)).findFirst().orElseThrow().fire();
                assertEquals(List.of("AB", "200", "400"), inputs.stream().map(TextField::getText).toList());
                assertTrue(dialog.isShowing());
                inputs.getFirst().setText(" aab ");
                primary(dialog).fire();
                assertEquals(new LyapunovParameters("AAB", 200, 400), dialog.getResult());
                return null;
            });
        } finally { fx(() -> { dialog.close(); return null; }); }
    }

    @Test void fernEditorValidatesBothFieldsKeepsDraftsAndResets() throws Exception {
        var dialog = fx(() -> FractalDialogs.textParametersDialog(owner, FernParameterInput.FORM,
                new FernParameters(2500, 8)));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                var inputs = FernParameterInput.FIELD_IDS.stream().map(id -> field(dialog, id)).toList();
                var texts = List.of("2500", "8");
                assertEquals(texts, inputs.stream().map(TextField::getText).toList());
                for (int i = 0; i < inputs.size(); i++) {
                    for (String invalid : List.of("", "text", "-1", "1.5")) {
                        inputs.get(i).setText(invalid);
                        primary(dialog).fire();
                        assertTrue(dialog.isShowing(), invalid);
                        assertEquals(invalid, inputs.get(i).getText());
                        assertTrue(inputs.get(i).isFocused(), "The invalid field takes focus");
                        assertEquals(FernParameterInput.ERROR, inputs.get(i).getAccessibleHelp());
                        assertNull(dialog.getResult());
                    }
                    inputs.get(i).setText(texts.get(i));
                }
                var pane = dialog.getDialogPane();
                pane.getButtonTypes().stream().filter(type -> "Reset to Defaults".equals(type.getText()))
                        .map(type -> (Button) pane.lookupButton(type)).findFirst().orElseThrow().fire();
                assertEquals(List.of("1e12", "1"), inputs.stream().map(TextField::getText).toList());
                inputs.getFirst().setText(" 3e6 ");
                primary(dialog).fire();
                assertEquals(new FernParameters(3_000_000, 1), dialog.getResult());
                return null;
            });
        } finally { fx(() -> { dialog.close(); return null; }); }
    }

    @Test void lSystemEditorValidatesEveryFieldKeepsDraftsAndResets() throws Exception {
        var dialog = fx(() -> FractalDialogs.textParametersDialog(owner, LSystemParameterInput.FORM,
                new LSystemParameters("F--F--F", "F=F+F--F+F", 4, 60, 15)));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                var inputs = LSystemParameterInput.FIELD_IDS.stream().map(id -> field(dialog, id)).toList();
                var texts = List.of("F--F--F", "F=F+F--F+F", "4", "60", "15");
                assertEquals(texts, inputs.stream().map(TextField::getText).toList());
                for (int i = 0; i < inputs.size(); i++) {
                    for (String invalid : i == 2 ? List.of("", "-1", "1.5", "40") : List.of("F]", "-1", "400")) {
                        inputs.get(i).setText(invalid);
                        primary(dialog).fire();
                        assertTrue(dialog.isShowing(), invalid);
                        assertEquals(invalid, inputs.get(i).getText());
                        assertTrue(inputs.get(i).isFocused(), "The invalid field takes focus");
                        assertEquals(LSystemParameterInput.ERROR, inputs.get(i).getAccessibleHelp());
                        assertNull(dialog.getResult());
                    }
                    inputs.get(i).setText(texts.get(i));
                }
                var pane = dialog.getDialogPane();
                pane.getButtonTypes().stream().filter(type -> "Reset to Defaults".equals(type.getText()))
                        .map(type -> (Button) pane.lookupButton(type)).findFirst().orElseThrow().fire();
                assertEquals(LSystemParameterInput.FORM.defaultDrafts(),
                        inputs.stream().map(TextField::getText).toList());
                // Only the figure, built in the background, shows that this path is retraced.
                inputs.get(1).setText("F=F++F");
                inputs.get(2).setText("16");
                primary(dialog).fire();
                return null;
            });
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!LSystemParameterInput.ERROR.equals(fx(() -> field(dialog, "l-system-generations").getAccessibleHelp()))) {
                assertTrue(System.nanoTime() < deadline, "The retraced path must be rejected");
                Thread.sleep(5);
            }
            fx(() -> {
                assertTrue(dialog.isShowing());
                field(dialog, "l-system-rules").setText("F=F+G, G=F-G");
                field(dialog, "l-system-generations").setText(" 9 ");
                primary(dialog).fire();
                return null;
            });
            while (fx(dialog::isShowing)) {
                assertTrue(System.nanoTime() < deadline, "The corrected path must be applied");
                Thread.sleep(5);
            }
            assertEquals(new LSystemParameters("F", "F=F+G,G=F-G", 9, 90, 0), fx(dialog::getResult));
        } finally { fx(() -> { dialog.close(); return null; }); }
    }

    @Test void settingsShowRenderAndNavigationSections() throws Exception {
        var current = new SettingsWindow.Values(new IterationSettings(420, 70),
                new AntialiasSettings(InteractiveRenderMode.REFINED, InteractiveRenderMode.BASE_ONLY), false);
        var dialog = fx(() -> FractalDialogs.settingsDialog(owner, current));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                var pane = dialog.getDialogPane();
                assertEquals("Settings", ((Stage) pane.getScene().getWindow()).getTitle());
                assertTrue(pane.lookupAll(".dialog-section").stream()
                        .anyMatch(node -> "Render Settings".equals(((Label) node).getText())));
                assertTrue(pane.lookupAll(".dialog-section").stream()
                        .anyMatch(node -> "Navigation".equals(((Label) node).getText())));
                var standard = settingsChoice(pane, SettingsWindow.STANDARD_ID);
                var deep = settingsChoice(pane, SettingsWindow.DEEP_ID);
                var wide = settingsChoice(pane, SettingsWindow.WIDE_PREVIEW_ID);
                assertEquals(List.of("Off", "On"), wide.getItems());
                assertEquals("Off", wide.getValue());
                TextField base = field(dialog, SettingsWindow.BASE_ITERATIONS_ID);
                TextField zoom = field(dialog, SettingsWindow.ZOOM_ITERATIONS_ID);
                assertEquals("420", base.getText());
                assertEquals("70", zoom.getText());
                assertSame(base, pane.getScene().getFocusOwner(), "Base iterations is the first field");
                var titles = List.of("Base only", "Base, then antialiasing", "Antialiased display");
                assertEquals(titles, standard.getItems());
                assertEquals(titles, deep.getItems());
                assertEquals("Antialiased display", standard.getValue());
                assertEquals("Base only", deep.getValue());
                assertFalse(deep.isDisabled(), "The deep zoom mode is editable at any zoom");
                pane.getScene().getPreferences().setColorScheme(ColorScheme.LIGHT);
                snapshot(dialog, "settings-light");
                pane.getScene().getPreferences().setColorScheme(ColorScheme.DARK);
                pane.applyCss();
                assertEquals(Color.web("#292929"), pane.getBackground().getFills().getFirst().getFill());
                snapshot(dialog, "settings-dark");
                for (var node : pane.lookupAll(".label")) {
                    if (node instanceof Label label && label.getLabelFor() instanceof javafx.scene.control.Control) {
                        assertEquals(label.prefWidth(-1), label.getWidth(), 0.5,
                                "Field labels must not be truncated: " + label.getText());
                    }
                }
                standard.getSelectionModel().select("Base only");
                deep.getSelectionModel().select("Antialiased display");
                wide.getSelectionModel().select("On");
                settingsChoice(pane, SettingsWindow.WIDE_PREVIEW_EXTENT_ID).getSelectionModel().select(2);
                settingsChoice(pane, SettingsWindow.WIDE_PREVIEW_QUALITY_ID).getSelectionModel().select(2);
                base.setText("500");
                zoom.setText("0");
                primary(dialog).fire();
                assertFalse(dialog.isShowing());
                assertEquals(new SettingsWindow.Values(new IterationSettings(500, 0),
                        new AntialiasSettings(InteractiveRenderMode.BASE_ONLY, InteractiveRenderMode.REFINED), true, 3.0, 4),
                        dialog.getResult());
                return null;
            });
        } finally { fx(() -> { dialog.close(); return null; }); }
    }

    @Test void settingsEnterAppliesAndEscapeOrCancelDiscardDraft() throws Exception {
        var current = new SettingsWindow.Values(
                new AntialiasSettings(InteractiveRenderMode.FAST, InteractiveRenderMode.BASE_ONLY), false);
        for (String dismissal : List.of("escape", "cancel", "enter")) {
            var dialog = fx(() -> FractalDialogs.settingsDialog(owner, current));
            try {
                fx(() -> { dialog.show(); return null; });
                fx(() -> {
                    var pane = dialog.getDialogPane();
                    settingsChoice(pane, SettingsWindow.STANDARD_ID).getSelectionModel().select("Antialiased display");
                    settingsChoice(pane, SettingsWindow.DEEP_ID).getSelectionModel().select("Base, then antialiasing");
                    settingsChoice(pane, SettingsWindow.WIDE_PREVIEW_ID).getSelectionModel().select("On");
                    settingsChoice(pane, SettingsWindow.WIDE_PREVIEW_EXTENT_ID).getSelectionModel().select(3);
                    settingsChoice(pane, SettingsWindow.WIDE_PREVIEW_QUALITY_ID).getSelectionModel().select(0);
                    switch (dismissal) {
                        case "escape" -> escape(dialog);
                        case "cancel" -> ((Button) pane.lookupButton(ButtonType.CANCEL)).fire();
                        default -> pane.getScene().getFocusOwner().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED,
                                "\r", "", KeyCode.ENTER, false, false, false, false));
                    }
                    assertFalse(dialog.isShowing(), dismissal);
                    assertEquals(dismissal.equals("enter")
                            ? new SettingsWindow.Values(new AntialiasSettings(
                                    InteractiveRenderMode.REFINED, InteractiveRenderMode.FAST), true, 4.0, 16) : null,
                            dialog.getResult(), dismissal);
                    return null;
                });
            } finally { fx(() -> { dialog.close(); return null; }); }
        }
    }

    @Test void settingsResetToDefaultsChangesOnlyTheDraft() throws Exception {
        var current = new SettingsWindow.Values(new IterationSettings(420, 70),
                new AntialiasSettings(InteractiveRenderMode.FAST, InteractiveRenderMode.REFINED),
                !WidePreviewSettings.DEFAULT.enabled(), 4.0, 2);
        var dialog = fx(() -> FractalDialogs.settingsDialog(owner, current));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                var pane = dialog.getDialogPane();
                var reset = pane.getButtonTypes().stream()
                        .filter(type -> SettingsWindow.RESET_TITLE.equals(type.getText())).findFirst().orElseThrow();
                ((Button) pane.lookupButton(reset)).fire();
                assertTrue(dialog.isShowing(), "Reset must not close the window");
                var standard = settingsChoice(pane, SettingsWindow.STANDARD_ID);
                assertEquals("Antialiased display", standard.getValue());
                assertEquals("Base only", settingsChoice(pane, SettingsWindow.DEEP_ID).getValue());
                assertEquals(WidePreviewSettings.DEFAULT.enabled() ? "On" : "Off",
                        settingsChoice(pane, SettingsWindow.WIDE_PREVIEW_ID).getValue());
                TextField base = field(dialog, SettingsWindow.BASE_ITERATIONS_ID);
                assertEquals("300", base.getText());
                assertEquals("50", field(dialog, SettingsWindow.ZOOM_ITERATIONS_ID).getText());
                assertSame(base, pane.getScene().getFocusOwner());
                primary(dialog).fire();
                assertEquals(SettingsWindow.Values.defaults(), dialog.getResult());
                return null;
            });
        } finally { fx(() -> { dialog.close(); return null; }); }
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<String> settingsChoice(DialogPane pane, String id) {
        return (ComboBox<String>) pane.lookup("#" + id);
    }

    @Test void settingsValidationKeepsWrappedHintsFullyVisible() throws Exception {
        var dialog = fx(() -> FractalDialogs.settingsDialog(owner, SettingsWindow.Values.defaults()));
        try {
            fx(() -> { dialog.show(); return null; });
            // A requested window height reaches the scene on a later pulse; each check waits for it.
            double[] initial = fx(() -> {
                var scene = dialog.getDialogPane().getScene();
                var window = scene.getWindow();
                double[] size = {window.getWidth(), window.getHeight(), window.getHeight() - scene.getHeight()};
                assertNoTruncatedLabels(dialog.getDialogPane(), "initial");
                field(dialog, SettingsWindow.BASE_ITERATIONS_ID).setText("0");
                primary(dialog).fire();
                assertTrue(dialog.isShowing());
                assertTrue(dialog.getDialogPane().lookup("#dialog-validation-error").isVisible());
                return size;
            });
            awaitValidationResize(dialog, initial[2]);
            fx(() -> {
                var pane = dialog.getDialogPane();
                var window = pane.getScene().getWindow();
                assertNoTruncatedLabels(pane, "invalid");
                assertTrue(window.getHeight() >= initial[1], "The message must not shrink the window");
                field(dialog, SettingsWindow.BASE_ITERATIONS_ID).fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED,
                        "\r", "", KeyCode.ENTER, false, false, false, false));
                assertTrue(dialog.isShowing(), "Enter with the invalid draft keeps the window open");
                field(dialog, SettingsWindow.BASE_ITERATIONS_ID).setText("300");
                assertFalse(pane.lookup("#dialog-validation-error").isVisible());
                return null;
            });
            awaitValidationResize(dialog, initial[2]);
            fx(() -> {
                var window = dialog.getDialogPane().getScene().getWindow();
                assertNoTruncatedLabels(dialog.getDialogPane(), "corrected");
                assertEquals(initial[0], window.getWidth(), 0.5, "Validation keeps the window width");
                field(dialog, SettingsWindow.BASE_ITERATIONS_ID).setText("0");
                primary(dialog).fire();
                var reset = dialog.getDialogPane().getButtonTypes().stream()
                        .filter(type -> SettingsWindow.RESET_TITLE.equals(type.getText())).findFirst().orElseThrow();
                ((Button) dialog.getDialogPane().lookupButton(reset)).fire();
                return null;
            });
            awaitValidationResize(dialog, initial[2]);
            fx(() -> {
                var window = dialog.getDialogPane().getScene().getWindow();
                assertNoTruncatedLabels(dialog.getDialogPane(), "reset");
                assertEquals(initial[0], window.getWidth(), 0.5);
                return null;
            });
        } finally { fx(() -> { dialog.close(); return null; }); }
    }

    /**
     * Waits until the scene has received the requested window height and that height fits the content.
     * The window reports a requested height at once, so the scene alone can still match the old state.
     */
    private static void awaitValidationResize(Dialog<?> dialog, double frame) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (true) {
            double[] heights = fx(() -> {
                var pane = dialog.getDialogPane();
                var scene = pane.getScene();
                return new double[] {scene.getWindow().getHeight() - frame, scene.getHeight(),
                        pane.prefHeight(pane.getWidth())};
            });
            if (Math.abs(heights[0] - heights[1]) <= 1 && Math.abs(heights[1] - heights[2]) <= 1) return;
            assertTrue(System.nanoTime() < deadline, () -> "The window did not reach its validation height:"
                    + " requested " + heights[0] + ", scene " + heights[1] + ", content " + heights[2]);
            Thread.sleep(5);
        }
    }

    /** Fails when a laid-out label shows less than its text, for example with an ellipsis. */
    private static void assertNoTruncatedLabels(DialogPane pane, String state) {
        pane.applyCss();
        pane.layout();
        for (var node : pane.lookupAll(".label")) {
            if (node instanceof Label label && label.isVisible() && !label.getText().isEmpty()
                    && label.lookup(".text") instanceof javafx.scene.text.Text shown) {
                assertEquals(label.getText().replaceAll("\\s+", " "), shown.getText().replaceAll("\\s+", " "),
                        state + ": label is truncated");
            }
        }
    }

    @Test void settingsKeepInvalidIterationDraftsUntilCorrectedOrReset() throws Exception {
        var current = new SettingsWindow.Values(new IterationSettings(420, 70),
                new AntialiasSettings(InteractiveRenderMode.FAST, InteractiveRenderMode.BASE_ONLY), false);
        var dialog = fx(() -> FractalDialogs.settingsDialog(owner, current));
        try {
            fx(() -> { dialog.show(); return null; });
            fx(() -> {
                var pane = dialog.getDialogPane();
                TextField base = field(dialog, SettingsWindow.BASE_ITERATIONS_ID);
                TextField zoom = field(dialog, SettingsWindow.ZOOM_ITERATIONS_ID);
                settingsChoice(pane, SettingsWindow.STANDARD_ID).getSelectionModel().select("Base only");
                base.setText("420");
                zoom.setText("-1");
                primary(dialog).fire();
                assertTrue(dialog.isShowing(), "An invalid draft keeps the window open");
                assertEquals("-1", zoom.getText());
                assertEquals("Base only", settingsChoice(pane, SettingsWindow.STANDARD_ID).getValue());
                var error = (Label) pane.lookup("#dialog-validation-error");
                assertTrue(error.isVisible());
                assertEquals(SettingsWindow.ITERATION_ERROR, error.getText());
                assertSame(zoom, pane.getScene().getFocusOwner(), "Focus moves to the invalid field");
                pane.getScene().getPreferences().setColorScheme(ColorScheme.DARK);
                snapshot(dialog, "settings-dark-validation");
                base.setText("not a number");
                zoom.setText("70");
                zoom.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "\r", "", KeyCode.ENTER, false, false, false, false));
                assertTrue(dialog.isShowing(), "Enter in a field validates before applying");
                assertSame(base, pane.getScene().getFocusOwner());
                base.setText("500");
                assertFalse(error.isVisible(), "Correcting the draft clears the error");
                base.setText("0");
                primary(dialog).fire();
                assertTrue(error.isVisible());
                Button reset = pane.getButtonTypes().stream()
                        .filter(type -> SettingsWindow.RESET_TITLE.equals(type.getText()))
                        .map(type -> (Button) pane.lookupButton(type)).findFirst().orElseThrow();
                reset.fire();
                assertEquals("300", base.getText());
                assertEquals("50", zoom.getText());
                assertFalse(error.isVisible());
                base.setText("640");
                primary(dialog).fire();
                assertFalse(dialog.isShowing());
                assertEquals(new IterationSettings(640, 50), dialog.getResult().iterations());
                return null;
            });
        } finally { fx(() -> { dialog.close(); return null; }); }
    }

    @Test void escapeCancelsInvalidDraftAndHelpAndMessagesShareTheme() throws Exception {
        var coordinates = new RecordingCoordinateEditor(target -> true);
        var coordinate = fx(() -> FractalDialogs.coordinateDialog(owner, new CoordinateText("-0.75", "0", "1"),
                false, coordinates));
        fx(() -> { coordinate.show(); return null; });
        fx(() -> {
            field(coordinate, "coordinate-real").setText("invalid");
            primary(coordinate).fire();
            escape(coordinate);
            assertFalse(coordinate.isShowing());
            assertNull(coordinate.getResult());
            assertTrue(coordinates.applied.isEmpty());
            return null;
        });
        for (var type : Alert.AlertType.values()) {
            if (type != Alert.AlertType.ERROR && type != Alert.AlertType.INFORMATION) continue;
            var alert = fx(() -> FractalDialogs.messageDialog(owner, type, "Export", "PNG image saved",
                    "/Users/example/Pictures/fractal.png"));
            try {
                fx(() -> { alert.show(); return null; });
                fx(() -> {
                    alert.getDialogPane().getScene().getPreferences().setColorScheme(ColorScheme.DARK);
                    assertTrue(primary(alert).isCancelButton());
                    snapshot(alert, "alert-" + type);
                    escape(alert);
                    assertFalse(alert.isShowing()); return null;
                });
            } finally { fx(() -> { alert.close(); return null; }); }
        }
        var help = fx(() -> FractalDialogs.helpDialog(owner));
        try {
            fx(() -> { help.show(); return null; });
            fx(() -> {
                help.getDialogPane().getScene().getPreferences().setColorScheme(ColorScheme.LIGHT);
                snapshot(help, "help-light");
                assertTrue(primary(help).isCancelButton());
                escape(help); assertFalse(help.isShowing()); return null;
            });
        } finally { fx(() -> { help.close(); return null; }); }
    }
}
