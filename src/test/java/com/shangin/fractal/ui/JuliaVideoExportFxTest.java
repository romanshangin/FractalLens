package com.shangin.fractal.ui;

import com.shangin.fractal.export.JuliaVideoMp4Export;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTiming;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
class JuliaVideoExportFxTest {
    @TempDir Path destination;
    private Stage owner;

    @BeforeAll static void startFx() throws Exception {
        var ready = new CountDownLatch(1);
        Platform.startup(() -> { Platform.setImplicitExit(false); ready.countDown(); });
        assertTrue(ready.await(10, TimeUnit.SECONDS));
    }

    @AfterAll static void stopFx() { Platform.exit(); }

    @BeforeEach void showOwner() throws Exception {
        owner = fx(() -> {
            var stage = new Stage();
            stage.setScene(new Scene(new StackPane(), 640, 440));
            stage.show();
            return stage;
        });
    }

    @AfterEach void closeOwner() throws Exception {
        fx(() -> { owner.close(); return null; });
    }

    @Test void fallbackKeepsInvalidDraftsAndUpdatesRoundedDuration() throws Exception {
        fx(() -> {
            var dialog = JuliaVideoExportWindow.settingsDialog(owner, job(JuliaVideoTiming.uniform()),
                    JuliaVideoExportSettings.Draft.DEFAULT, JuliaVideoExportSettings.HINT);
            dialog.show();
            try {
                var pane = dialog.getDialogPane();
                var size = (MenuButton) pane.lookup("#video-size");
                var format = (MenuButton) pane.lookup("#video-format");
                var quality = (MenuButton) pane.lookup("#video-quality");
                var width = (TextField) pane.lookup("#video-width");
                var duration = (TextField) pane.lookup("#video-duration");
                var summary = (Label) pane.lookup("#video-export-estimate");
                var error = (Label) pane.lookup("#dialog-validation-error");
                var submit = (Button) pane.lookupButton(pane.getButtonTypes().getLast());
                assertTrue(submit.isDefaultButton());
                assertTrue(((Button) pane.lookupButton(ButtonType.CANCEL)).isCancelButton());
                assertEquals(!JuliaVideoMp4Export.unavailableReason().isEmpty(),
                        format.getItems().get(1).isDisable());
                assertTrue(quality.getItems().getLast().isDisable());
                assertTrue(width.isDisabled());
                size.getItems().getLast().fire();
                assertFalse(width.isDisabled());
                width.setText("16");
                duration.setText("0");
                submit.fire();
                assertTrue(dialog.isShowing());
                assertEquals("0", duration.getSelectedText());
                assertTrue(error.getText().contains("duration"));
                duration.setText("1.05");
                var fps = (TextField) pane.lookup("#video-fps");
                fps.setText("60");
                submit.fire();
                assertTrue(dialog.isShowing());
                assertEquals("60", fps.getSelectedText());
                assertTrue(error.getText().contains("1 to 50 for GIF"), error.getText());
                fps.setText("30");
                assertFalse(error.isVisible());
                assertTrue(summary.getText().contains("32 frames · 1.07 seconds"));
                submit.fire();
                assertFalse(dialog.isShowing());
                assertEquals("1.05", dialog.getResult().duration());
                assertEquals("16", dialog.getResult().width());
            } finally {
                dialog.close();
            }
            return null;
        });
    }

    @Test void mp4CompressionFollowsFormatAndValidatesDrafts() throws Exception {
        assumeTrue(JuliaVideoMp4Export.unavailableReason().isEmpty());
        fx(() -> {
            var dialog = JuliaVideoExportWindow.settingsDialog(owner, job(JuliaVideoTiming.uniform()),
                    JuliaVideoExportSettings.Draft.DEFAULT, JuliaVideoExportSettings.HINT);
            dialog.show();
            try {
                var pane = dialog.getDialogPane();
                var format = (MenuButton) pane.lookup("#video-format");
                var codec = (MenuButton) pane.lookup("#video-codec");
                var bitrate = (TextField) pane.lookup("#video-bitrate");
                var submit = (Button) pane.lookupButton(pane.getButtonTypes().getLast());
                assertTrue(codec.isDisabled());
                assertTrue(bitrate.isDisabled());
                assertNull(pane.lookup("#video-mode"), "GIF and MP4 both save a single file");
                assertTrue(((Label) pane.lookup("#video-export-estimate")).getText().contains("for GIF"));
                format.getItems().get(1).fire();
                assertFalse(codec.isDisabled());
                assertFalse(bitrate.isDisabled());
                codec.getItems().get(1).fire();
                bitrate.setText("0");
                submit.fire();
                assertTrue(dialog.isShowing());
                assertEquals("0", bitrate.getSelectedText());
                bitrate.setText("12");
                assertTrue(((Label) pane.lookup("#video-export-estimate")).getText().contains("for MP4"));
                submit.fire();
                assertFalse(dialog.isShowing());
                assertEquals(1, dialog.getResult().codec());
                assertEquals(12_000_000, dialog.getResult().averageBitrate());
            } finally {
                dialog.close();
            }
            return null;
        });
    }

    @Test void progressFinishesAnActualExport() throws Exception {
        fx(() -> {
            new JuliaVideoExportWindow(owner).start(job(JuliaVideoTiming.uniform()), shortDraft(),
                    destination.resolve("Julia.gif"));
            return null;
        });
        var pane = awaitPane(dialog -> progressText(dialog).equals("GIF animation saved as Julia.gif."));
        try (var input = ImageIO.createImageInputStream(destination.resolve("Julia.gif").toFile())) {
            var reader = ImageIO.getImageReadersByFormatName("gif").next();
            reader.setInput(input);
            assertEquals(2, reader.getNumImages(true));
            reader.dispose();
        }
        try (var files = Files.list(destination)) {
            assertEquals(List.of(destination.resolve("Julia.gif")), files.toList(), "No staging files remain");
        }
        fx(() -> {
            var close = (Button) pane.lookupButton(ButtonType.CANCEL);
            assertEquals("Close", close.getText());
            Window window = pane.getScene().getWindow();
            close.fire();
            assertFalse(window.isShowing());
            return null;
        });
    }

    @Test void mp4ProgressFinishesAfterPublishingTheFile() throws Exception {
        assumeTrue(JuliaVideoMp4Export.unavailableReason().isEmpty());
        Path output = destination.resolve("Julia.mp4");
        var draft = new JuliaVideoExportSettings.Draft(4, 0, 1, 0, "160", "120", "0.2", "24", "8");
        fx(() -> {
            new JuliaVideoExportWindow(owner).start(job(JuliaVideoTiming.uniform()), draft, output);
            return null;
        });
        awaitPane(dialog -> progressText(dialog).equals("MP4 video saved as Julia.mp4."));
        assertTrue(Files.size(output) > 0);
    }

    @Test void cancelClosesProgressAndLeavesTheOwnerOpen() throws Exception {
        var timing = JuliaVideoTiming.boundarySlowdown(JuliaVideoTiming.BoundaryFieldSettings.DEFAULT);
        var draft = new JuliaVideoExportSettings.Draft(4, 0, 0, 0, "320", "240", "5", "30", "20");
        Path output = Files.writeString(destination.resolve("Julia.gif"), "earlier");
        Window progress = fx(() -> {
            new JuliaVideoExportWindow(owner).start(job(timing), draft, output);
            var pane = findPane(dialog -> !progressText(dialog).isEmpty());
            assertNotNull(pane);
            ((Button) pane.lookupButton(ButtonType.CANCEL)).fire();
            assertEquals("Cancelling…", progressText(pane));
            assertTrue(pane.getScene().getWindow().isShowing());
            return pane.getScene().getWindow();
        });
        await(() -> fx(() -> !progress.isShowing()));
        assertTrue(fx(owner::isShowing));
        assertEquals("earlier", Files.readString(output), "Cancellation keeps the existing file");
        await(() -> {
            try (var files = Files.list(destination)) {
                return files.toList().equals(List.of(output));
            }
        });
    }

    @Test void aRefusedDestinationReopensTheSettingsWithTheSubmittedDraft() throws Exception {
        Path existing = Files.writeString(destination.resolve("keep.txt"), "existing data");
        Path folder = Files.createDirectory(destination.resolve("Julia.gif"));
        var draft = shortDraft();
        fx(() -> {
            new JuliaVideoExportWindow(owner).start(job(JuliaVideoTiming.uniform()), draft, folder);
            return null;
        });
        if (fx(MacParameterSheet::isAvailable)) {
            await(() -> fx(() -> MacParameterSheet.hasOpenSheet(owner)));
            fx(() -> {
                var sheet = assertInstanceOf(MacJuliaVideoSheet.class, AppKitParameterProbe.activeSheet(owner));
                assertEquals("0.1", AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, 2)));
                assertEquals("32", AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, 0)));
                AppKitParameterProbe.action(sheet, "cancel");
                return null;
            });
        } else {
            var pane = awaitPane(dialog -> dialog.lookup("#video-duration") != null);
            fx(() -> {
                assertEquals("0.1", ((TextField) pane.lookup("#video-duration")).getText());
                assertEquals("32", ((TextField) pane.lookup("#video-width")).getText());
                ((Button) pane.lookupButton(ButtonType.CANCEL)).fire();
                return null;
            });
        }
        assertEquals("existing data", Files.readString(existing));
        assertTrue(Files.isDirectory(folder));
        try (var files = Files.list(destination)) {
            assertEquals(2, files.count(), "The refused export leaves no staging files");
        }
    }

    private static JuliaVideoExportSettings.Draft shortDraft() {
        return new JuliaVideoExportSettings.Draft(4, 0, 0, 0, "32", "24", "0.1", "20", "20");
    }

    static JuliaVideoExportWindow.JobSnapshot job(JuliaVideoTiming timing) {
        var scene = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE);
        var path = new JuliaVideoPath(List.of(new JuliaParameters(-0.7, 0.2), new JuliaParameters(-0.1, 0.8)));
        return new JuliaVideoExportWindow.JobSnapshot(scene, path, timing);
    }

    private static String progressText(DialogPane dialog) {
        var label = (Label) dialog.lookup("#video-export-progress-status");
        return label == null ? "" : label.getText();
    }

    private static DialogPane findPane(Predicate<DialogPane> condition) {
        return Window.getWindows().stream().filter(Window::isShowing)
                .map(window -> window.getScene().getRoot()).filter(DialogPane.class::isInstance)
                .map(DialogPane.class::cast).filter(condition).findFirst().orElse(null);
    }

    private static DialogPane awaitPane(Predicate<DialogPane> condition) throws Exception {
        DialogPane[] result = new DialogPane[1];
        await(() -> (result[0] = fx(() -> findPane(condition))) != null);
        return result[0];
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < end) {
            if (condition.call()) return;
            Thread.sleep(20);
        }
        fail("Timed out waiting for export window state");
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
