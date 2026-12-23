package com.shangin.fractal.ui;

import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Draft;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Form;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ThreadFactory;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** Window-scoped project commands. Only immutable snapshots cross the FX thread boundary. */
final class JuliaProjectFiles {
    // The macOS FX thread can be a daemon. Keep the JVM alive through atomic replacement on exit.
    static final ThreadFactory WRITERS = Thread.ofPlatform().name("Julia project writer-", 0).daemon(false).factory();
    private static final ThreadFactory READERS = Thread.ofPlatform().name("Julia project reader").daemon(true).factory();

    private static final String EXTENSION = ".fljp";

    private Path recovery;
    private FractalScene lastScene;
    private JuliaVideoProject previous;
    private boolean busy;
    private boolean closed;

    void setRecoveryFile(Path file) {
        recovery = file;
    }

    void remember(FractalScene scene) {
        lastScene = scene;
    }

    MenuButton menu(Supplier<JuliaVideoProject> snapshot, Consumer<JuliaVideoProject> restore) {
        var open = new MenuItem("Open Project…");
        var save = new MenuItem("Save Project As…");
        var recover = new MenuItem("Recover Last Session");
        var undo = new MenuItem("Restore Previous Project");
        var menu = new MenuButton("Project", null, open, save, recover, undo);
        menu.setId("julia-video-project");
        menu.setOnShowing(event -> {
            open.setDisable(busy);
            save.setDisable(busy);
            recover.setDisable(busy || recovery == null);
            undo.setDisable(busy || previous == null);
        });
        save.setOnAction(event -> {
            Window owner = menu.getScene().getWindow();
            var file = chooseSaveFile(System.getProperty("os.name", ""),
                    chooser -> owner.isShowing() ? chooser.showSaveDialog(owner) : null,
                    () -> FractalDialogs.messageDialog(owner, Alert.AlertType.ERROR, "Save Julia Project",
                            "Invalid project filename", "Choose a filename ending in .fljp.").showAndWait());
            if (file != null) transfer(owner, file.toPath(), snapshot.get(), restore);
        });
        open.setOnAction(event -> {
            Window owner = menu.getScene().getWindow();
            var file = chooser("Open Julia Project").showOpenDialog(owner);
            if (file != null) transfer(owner, file.toPath(), null, restore);
        });
        recover.setOnAction(event -> transfer(menu.getScene().getWindow(), recovery, null, restore));
        undo.setOnAction(event -> confirm(menu.getScene().getWindow(), previous, restore));
        return menu;
    }

    static File chooseSaveFile(String osName, Function<FileChooser, File> choose, Runnable invalidName) {
        var chooser = saveChooser(osName);
        while (true) {
            File file = choose.apply(chooser);
            // Match the Open filter even on case-sensitive file systems.
            if (file == null || file.getName().endsWith(EXTENSION)) return file;

            // Only suggest the corrected name. The panel must confirm any overwrite at that path.
            invalidName.run();
            String stem = file.getName();
            int suffix = stem.length() - EXTENSION.length();
            if (stem.regionMatches(true, suffix, EXTENSION, 0, EXTENSION.length())) {
                stem = stem.substring(0, suffix);
            }
            chooser.setInitialDirectory(file.getParentFile());
            chooser.setInitialFileName(initialName(osName, stem));
        }
    }

    private static String initialName(String osName, String stem) {
        // The macOS save panel appends the extension from the filter to the initial name.
        return osName.startsWith("Mac") ? stem : stem + EXTENSION;
    }

    static FileChooser saveChooser(String osName) {
        var chooser = chooser("Save Julia Project");
        chooser.setInitialFileName(initialName(osName, "Julia"));
        return chooser;
    }

    private static FileChooser chooser(String title) {
        var chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Julia animation project", "*" + EXTENSION));
        return chooser;
    }

    private void transfer(Window owner, Path file, JuliaVideoProject save, Consumer<JuliaVideoProject> restore) {
        if (busy || closed) return;
        busy = true;
        ThreadFactory workers = save == null ? READERS : WRITERS;
        workers.newThread(() -> {
            try {
                if (save != null) save.save(file);
                var loaded = save == null ? JuliaVideoProject.read(file) : null;
                Platform.runLater(() -> {
                    busy = false;
                    if (loaded != null && !closed && owner.isShowing()) confirm(owner, loaded, restore);
                });
            } catch (IOException | RuntimeException error) {
                Platform.runLater(() -> {
                    busy = false;
                    if (!closed && owner.isShowing()) {
                        String title = save == null ? "Cannot Open Julia Project" : "Cannot Save Julia Project";
                        String detail = error instanceof java.nio.file.NoSuchFileException && file.equals(recovery)
                                ? "No previous Julia session is available." : error.getMessage();
                        FractalDialogs.message(owner, title, detail == null ? "Invalid project file." : detail);
                    } else {
                        System.err.println("Julia project operation failed: " + error.getMessage());
                    }
                });
            }
        }).start();
    }

    private void confirm(Window owner, JuliaVideoProject project, Consumer<JuliaVideoProject> restore) {
        var open = new ButtonType("Open", ButtonBar.ButtonData.YES);
        var cancel = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        var dialog = new Alert(Alert.AlertType.CONFIRMATION);
        dialog.setTitle("Open Julia Project");
        dialog.setHeaderText("Replace the current scene and path?");
        dialog.setContentText("Restore Previous Project keeps one copy of your current work in this window.");
        DialogAppearance.install(dialog, owner, () -> dialog.getDialogPane().lookupButton(cancel));
        DialogAppearance.buttons(dialog, cancel, open);
        dialog.setOnHidden(event -> {
            if (dialog.getResult() == open && !closed && owner.isShowing()) {
                try {
                    restore.accept(project);
                } catch (IllegalArgumentException unsupported) {
                    FractalDialogs.message(owner, "Cannot Open Julia Project", unsupported.getMessage());
                }
            }
        });
        dialog.show();
    }

    void replace(JuliaVideoProject current, JuliaVideoProject incoming, Consumer<FractalScene> applyScene,
                 JuliaVideoExportWindow export) {
        applyScene.accept(incoming.scene());
        previous = current;
        export.restoreProject(incoming);
        remember(incoming.scene());
    }

    /** Stops transfers; returns the project to recover later, or {@code null} for a blank draft. */
    JuliaVideoProject close(JuliaVideoExportWindow export) {
        if (closed) return null;
        closed = true;
        if (lastScene == null || export == null) return null;
        var project = export.project(lastScene);
        if (project.points().isEmpty() && project.form().equals(new Form(Draft.DEFAULT))
                && !project.slowdown() && project.playback() == JuliaVideoPath.Playback.ONE_WAY) return null;
        return project;
    }

    /** Replaces the recovery file in the background. Two calls could finish in either order. */
    void saveRecovery(JuliaVideoProject project) {
        if (recovery == null || project == null) return;
        Path target = recovery;
        WRITERS.newThread(() -> {
            try {
                Files.createDirectories(target.getParent());
                project.save(target);
            } catch (IOException | RuntimeException error) {
                System.err.println("Could not save the Julia session: " + error.getMessage());
            }
        }).start();
    }
}
