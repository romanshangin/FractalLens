package com.shangin.fractal.ui;

import com.shangin.fractal.export.JourneyExport;
import com.shangin.fractal.export.VideoExportProgress;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JourneyVideo;
import com.shangin.fractal.scene.VideoRenderQuality;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** A modeless editor so navigation in the owner remains available between captures. */
final class JourneyWindow {
    static final String TITLE = "Journey Video";
    private final Stage window = new Stage();
    private final ListView<FractalScene> frames = new ListView<>();
    private final TextField seconds = field("5");
    private final TextField fps = field("24");
    private final TextField width = field("640");
    private final TextField height = field("360");
    private final CheckBox aa = new CheckBox("Antialias");
    private final Label status = new Label();
    private final Button cancel = new Button("Cancel Export");
    private final VBox editor;
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private boolean closed;

    JourneyWindow(Stage owner, Supplier<FractalScene> snapshot) {
        window.initOwner(owner);
        window.setTitle(TITLE);
        frames.setPrefHeight(160);
        frames.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(FractalScene scene, boolean empty) {
                super.updateItem(scene, empty);
                if (empty) {
                    setText(null);
                    return;
                }
                var view = scene.viewport();
                setText(String.format(Locale.ROOT, "%d.  %s   ·   span %.6g   ·   (%.7g, %.7g)", getIndex() + 1,
                        scene.fractal(), view.scaleExact(), view.center().real(), view.center().imaginary()));
            }
        });
        var add = new Button("Add Current View");
        add.setOnAction(event -> {
            var scene = snapshot.get();
            if (scene.coloring().dependsOnCompletedFrame()) {
                status.setText("Turn off histogram coloring before adding this view.");
                return;
            }
            if (frames.getItems().size() >= JourneyVideo.MAX_SCENES) {
                status.setText("A journey can contain up to 256 keyframes.");
                return;
            }
            frames.getItems().add(scene);
            frames.getSelectionModel().selectLast();
            frames.scrollTo(frames.getItems().size() - 1);
            status.setText("");
        });
        var remove = new Button("Remove");
        remove.disableProperty().bind(frames.getSelectionModel().selectedIndexProperty().lessThan(0));
        remove.setOnAction(event -> frames.getItems().remove(frames.getSelectionModel().getSelectedIndex()));
        var open = new Button("Open…");
        var save = new Button("Save As…");
        var export = new Button("Export GIF…");
        open.setOnAction(event -> choose(true, false));
        save.setOnAction(event -> choose(false, false));
        export.setOnAction(event -> choose(false, true));
        editor = new VBox(10, new Label("Navigate in the main window and add at least two views in order."),
                frames, new HBox(8, add, remove, open, save),
                new HBox(8, new Label("Seconds"), seconds, new Label("FPS"), fps, aa),
                new HBox(8, new Label("Width"), width, new Label("Height"), height, export));
        var summary = new Label();
        Runnable update = () -> {
            try {
                var video = draft();
                long bytes = (4L * video.width() * video.height() + 32) * video.frameCount();
                summary.setText(String.format(Locale.ROOT, "%d frames   ·   %.2f s   ·   %.1f MiB for cached frames",
                        video.frameCount(), Math.round(video.frameCount() * 100.0 / video.fps()) / 100.0,
                        bytes / 1048576.0));
            } catch (IllegalArgumentException invalid) {
                summary.setText("Add views and enter valid settings to see the file estimate.");
            }
        };
        for (var field : java.util.List.of(seconds, fps, width, height))
            field.textProperty().addListener(observable -> update.run());
        frames.getItems().addListener((javafx.beans.InvalidationListener) observable -> update.run());
        update.run();
        status.setMinHeight(44);
        cancel.setDisable(true);
        cancel.setOnAction(event -> {
            cancelled.set(true);
            cancel.setDisable(true);
            status.setText("Cancelling…");
        });
        status.setWrapText(true);
        status.setPrefWidth(440);
        var root = new VBox(10, editor, summary, new Label("Keep the .frames file beside the GIF to resume. Delete it when done."),
                cancel, status);
        root.getStyleClass().add("journey-editor");
        window.setScene(new Scene(root));
        DialogAppearance.install(window);
        window.setResizable(false);
        window.getScene().setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                if (cancel.isDisabled()) window.hide();
                else cancel.fire();
            }
        });
        window.setOnCloseRequest(event -> {
            if (!cancel.isDisabled()) {
                event.consume();
                cancel.fire();
            }
        });
    }

    private static TextField field(String value) {
        var field = new TextField(value);
        field.setPrefColumnCount(6);
        return field;
    }

    void show() {
        window.show();
        window.toFront();
    }

    void close() {
        closed = true;
        cancelled.set(true);
        window.hide();
    }

    private JourneyVideo draft() {
        return new JourneyVideo(frames.getItems(), new BigDecimal(seconds.getText().trim()),
                Integer.parseInt(fps.getText().trim()), Integer.parseInt(width.getText().trim()),
                Integer.parseInt(height.getText().trim()),
                aa.isSelected() ? VideoRenderQuality.ANTIALIASED : VideoRenderQuality.BASE);
    }

    /**
     * An owned chooser is a sheet on macOS, much wider than this narrow window. Without an owner AppKit
     * shows a standalone application-modal panel instead.
     */
    static boolean sheetOwnerAllowed(String osName) {
        return !osName.startsWith("Mac");
    }

    private void choose(boolean opening, boolean exporting) {
        try {
            var video = opening ? null : draft();
            if (exporting) JourneyExport.validateSize(Objects.requireNonNull(video));
            String extension = exporting ? ".gif" : ".flj";
            var chooser = new FileChooser();
            chooser.setTitle(opening ? "Open Journey" : exporting ? "Export Journey GIF" : "Save Journey");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                    exporting ? "GIF" : "FractalLens Journey", "*" + extension));
            if (!opening) chooser.setInitialFileName(System.getProperty("os.name", "").startsWith("Mac")
                    ? "Journey" : "Journey" + extension);
            var owner = sheetOwnerAllowed(System.getProperty("os.name", "")) ? window : null;
            var file = opening ? chooser.showOpenDialog(owner) : chooser.showSaveDialog(owner);
            if (file == null || closed) return;
            if (!file.getName().toLowerCase(Locale.ROOT).endsWith(extension))
                throw new IllegalArgumentException("Choose a file ending in " + extension);
            Path path = file.toPath();
            if (opening) {
                start(false, "Journey opened.", () -> JourneyExport.open(path));
            } else if (exporting) {
                startExport((stop, progress) -> JourneyExport.export(video, path, stop, progress));
            } else {
                start(false, "Journey saved.", () -> {
                    JourneyExport.save(video, path);
                    return null;
                });
            }
        } catch (NumberFormatException invalid) {
            status.setText("Enter decimal seconds and whole numbers for FPS, width and height.");
        } catch (IllegalArgumentException invalid) {
            status.setText(invalid.getMessage());
        }
    }

    @FunctionalInterface
    interface ExportOperation {
        void run(BooleanSupplier stop, Consumer<VideoExportProgress> progress) throws Exception;
    }

    Thread startExport(ExportOperation export) {
        return start(true, "GIF saved.", () -> {
            export.run(cancelled::get, progress -> Platform.runLater(() -> {
                if (!closed && !cancelled.get())
                    status.setText("Frames encoded: " + progress.completedFrames() + " / " + progress.totalFrames());
            }));
            return null;
        });
    }

    private Thread start(boolean exporting, String success, Callable<JourneyVideo> operation) {
        editor.setDisable(true);
        cancel.setDisable(!exporting);
        cancelled.set(false);
        status.setText(exporting ? "Preparing GIF…" : "Working…");
        return Thread.ofPlatform().daemon(false).name("journey-io").start(() -> {
            JourneyVideo loaded = null;
            String message = "The journey worker failed.";
            try {
                loaded = operation.call();
                message = success;
            } catch (CancellationException | InterruptedException stopped) {
                if (stopped instanceof InterruptedException) Thread.currentThread().interrupt();
                message = exporting ? "Cancelled. Export again in the same folder to resume." : "Cancelled.";
            } catch (Exception failure) {
                String detail = failure.getLocalizedMessage();
                if (detail == null || detail.isBlank()) detail = failure.getClass().getSimpleName();
                message = "Journey failed: " + detail;
            } finally {
                JourneyVideo result = loaded;
                String outcome = message;
                Platform.runLater(() -> finish(result, outcome));
            }
        });
    }

    private void finish(JourneyVideo loaded, String message) {
        if (closed) return;
        if (loaded != null) {
            frames.getItems().setAll(loaded.scenes());
            seconds.setText(loaded.seconds().toPlainString());
            fps.setText(Integer.toString(loaded.fps()));
            width.setText(Integer.toString(loaded.width()));
            height.setText(Integer.toString(loaded.height()));
            aa.setSelected(loaded.quality() == VideoRenderQuality.ANTIALIASED);
        }
        editor.setDisable(false);
        cancel.setDisable(true);
        status.setText(message);
    }
}
