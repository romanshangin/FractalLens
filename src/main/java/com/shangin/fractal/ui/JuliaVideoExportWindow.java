package com.shangin.fractal.ui;

import com.shangin.fractal.export.JuliaVideoGpuDraft;
import com.shangin.fractal.export.JuliaVideoMp4Export;
import com.shangin.fractal.export.JuliaVideoGifExport;
import com.shangin.fractal.export.VideoExportProgress;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Draft;
import com.shangin.fractal.ui.JuliaVideoExportSettings.InvalidInput;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Window;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static com.shangin.fractal.ui.JuliaVideoExportSettings.CONFIRM;
import static com.shangin.fractal.ui.JuliaVideoExportSettings.HINT;
import static com.shangin.fractal.ui.JuliaVideoExportSettings.TITLE;

/** Owns one export at a time for a main window. All window state belongs to the FX thread. */
final class JuliaVideoExportWindow {
    /** @param gpu the GPU that renders Fast GPU drafts of the main window's scene */
    record JobSnapshot(FractalScene scene, JuliaVideoPath path, JuliaVideoTiming timing, JuliaVideoGpuDraft.Gpu gpu) {
        JobSnapshot(FractalScene scene, JuliaVideoPath path, JuliaVideoTiming timing) {
            this(scene, path, timing, JuliaVideoGpuDraft.Gpu.UNAVAILABLE);
        }

        JuliaVideo validate(Draft draft) {
            return draft.validatedVideo(scene, path, timing, gpu);
        }

        List<SettingsWindow.Field> fields(Draft draft) {
            return draft.fields(gpu.isAvailableSnapshot());
        }

        String summary(Draft draft) {
            try {
                return JuliaVideoExportSettings.summary(validate(draft), draft);
            } catch (InvalidInput incomplete) {
                return "Enter valid export settings to estimate the output.";
            }
        }
    }

    private final Window owner;
    private final JuliaVideoPathDraft timing;
    private Draft draft = Draft.DEFAULT;
    private File folder;
    private ExportRun active;

    /**
     * @param timing the main window's path draft, which holds the duration and frame rate shared
     *               with Path: the settings open with them and write accepted values back
     */
    JuliaVideoExportWindow(Window owner, JuliaVideoPathDraft timing) {
        this.owner = owner;
        this.timing = timing;
        owner.showingProperty().addListener((observable, wasShowing, showing) -> {
            if (!showing && active != null) active.cancel();
        });
    }

    void show(JobSnapshot job) {
        if (!owner.isShowing() || MacParameterSheet.hasOpenSheet(owner)) return;
        if (active != null) {
            active.focus();
            return;
        }
        if (job.scene().coloring().dependsOnCompletedFrame()) {
            FractalDialogs.message(owner, TITLE, JuliaVideoExportSettings.HISTOGRAM_ERROR);
            return;
        }
        showSettings(job, "");
    }

    @SuppressWarnings("resource") // The active native sheet owns its session.
    private void showSettings(JobSnapshot job, String failure) {
        String hint = failure.isEmpty() ? HINT : failure + "\n\n" + HINT;
        draft = draft.withTiming(timing.duration(), timing.frameRate());
        if (!FractalDialogs.nativeDialog(() -> MacJuliaVideoSheet.show(owner, job, draft, hint,
                accepted -> chooseDestination(job, accepted)))) {
            Dialog<Draft> dialog = settingsDialog(owner, job, draft, hint);
            dialog.setOnHidden(event -> {
                if (dialog.getResult() != null && owner.isShowing()) {
                    Platform.runLater(() -> chooseDestination(job, dialog.getResult()));
                }
            });
            dialog.show();
        }
    }

    private void chooseDestination(JobSnapshot job, Draft accepted) {
        if (!owner.isShowing() || active != null) return;
        accept(accepted);
        File selected;
        try {
            selected = chooseFile();
        } catch (IllegalArgumentException unavailable) {
            folder = null;
            if (owner.isShowing()) showSettings(job, "The previously selected folder could not be opened.");
            return;
        }
        if (!owner.isShowing()) return;
        if (selected == null) {
            showSettings(job, "");
            return;
        }
        String extension = draft.mp4() ? ".mp4" : ".gif";
        if (!selected.getName().toLowerCase(Locale.ROOT).endsWith(extension)) {
            showSettings(job, "Choose a filename ending in " + extension + ".");
            return;
        }
        start(job, draft, selected.toPath());
    }

    private File chooseFile() {
        var chooser = new FileChooser();
        chooser.setTitle("Save Julia Video");
        String name = draft.fastGpuDraft() ? "Julia draft" : "Julia";
        chooser.setInitialFileName(name + (draft.mp4() ? ".mp4" : ".gif"));
        chooser.getExtensionFilters().add(draft.mp4() ? new FileChooser.ExtensionFilter("MP4 video", "*.mp4")
                : new FileChooser.ExtensionFilter("GIF animation", "*.gif"));
        if (folder != null && folder.isDirectory()) chooser.setInitialDirectory(folder);
        return chooser.showSaveDialog(owner);
    }

    void start(JobSnapshot job, Draft accepted, Path destination) {
        if (active != null || !owner.isShowing()) return;
        accept(accepted);
        folder = destination.toAbsolutePath().getParent().toFile();
        JuliaVideo video = job.validate(accepted);
        active = new ExportRun(job, video, destination, accepted);
        active.start();
    }

    // Accepted settings become the window's draft and Path's shared timing.
    private void accept(Draft accepted) {
        draft = accepted;
        timing.setTiming(accepted.duration(), accepted.frameRate());
    }

    static Dialog<Draft> settingsDialog(Window owner, JobSnapshot job, Draft initial, String hint) {
        var dialog = new Dialog<Draft>();
        dialog.setTitle(TITLE);
        var grid = new GridPane(12, 8);
        var choices = new ArrayList<SettingChoice>();
        var texts = new ArrayList<TextField>();
        int row = 0;
        for (var field : job.fields(initial)) {
            if (field.id().equals("video-codec")) {
                var group = new Label(field.section());
                grid.add(group, 0, row++, 2, 1);
            }
            switch (field) {
                case SettingsWindow.ChoiceField option -> {
                    var choice = new SettingChoice(option);
                    choices.add(choice);
                    addRow(grid, row++, option.label(), choice);
                }
                case SettingsWindow.TextField input -> {
                    var text = new TextField(input.text());
                    text.setId(input.id());
                    text.setPrefColumnCount(10);
                    texts.add(text);
                    addRow(grid, row++, input.label(), text);
                }
            }
            if (!field.hint().isEmpty()) {
                var detail = wrapped(field.hint(), "dialog-hint");
                detail.setPrefWidth(300);
                grid.add(detail, 1, row++);
            }
        }

        var summary = wrapped("", "dialog-hint");
        summary.setId("video-export-estimate");
        var error = wrapped("", "dialog-error");
        error.setId("dialog-validation-error");
        error.setVisible(false);
        error.setManaged(false);
        var content = new VBox(12, wrapped(hint, "dialog-hint"), grid, summary, error);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().setPrefWidth(550);
        DialogAppearance.install(dialog, owner, choices::getFirst);
        var confirm = new ButtonType(CONFIRM, ButtonBar.ButtonData.OK_DONE);
        var primary = DialogAppearance.buttons(dialog, confirm, ButtonType.CANCEL);

        Runnable update = () -> {
            Draft draft = readDraft(choices, texts);
            texts.get(0).setDisable(!draft.customSize());
            texts.get(1).setDisable(!draft.customSize());
            choices.get(2).setDisable(!draft.fastGpuDraft());
            if (choices.size() > 4) {
                choices.get(4).setDisable(!draft.mp4());
                texts.get(4).setDisable(!draft.mp4());
            }
            summary.setText(job.summary(draft));
            if (error.isVisible()) {
                try {
                    job.validate(draft);
                    FractalDialogs.clearError(dialog, error);
                } catch (InvalidInput invalid) {
                    FractalDialogs.showError(dialog, error, invalid.getMessage());
                }
            }
        };
        choices.forEach(choice -> choice.selectedProperty().addListener(ignored -> update.run()));
        texts.forEach(text -> text.textProperty().addListener(ignored -> update.run()));
        primary.addEventFilter(ActionEvent.ACTION, event -> {
            try {
                job.validate(readDraft(choices, texts));
            } catch (InvalidInput invalid) {
                event.consume();
                FractalDialogs.showError(dialog, error, invalid.getMessage());
                if (invalid.input() == null) choices.getFirst().requestFocus();
                else {
                    var field = texts.get(invalid.input().ordinal());
                    field.requestFocus();
                    field.selectAll();
                }
            }
        });
        dialog.setResultConverter(button -> button == confirm ? readDraft(choices, texts) : null);
        update.run();
        return dialog;
    }

    private static Draft readDraft(List<SettingChoice> choices, List<TextField> texts) {
        return Draft.from(choices.stream().map(choice -> choice.selectedProperty().get()).toList(),
                texts.stream().map(TextField::getText).toList());
    }

    private static void addRow(GridPane grid, int row, String caption, Node control) {
        var label = new Label(caption);
        label.setLabelFor(control);
        grid.addRow(row, label, control);
    }

    private static Label wrapped(String text, String style) {
        var label = new Label(text);
        label.getStyleClass().add(style);
        label.setWrapText(true);
        label.setMinWidth(0);
        label.setMinHeight(Region.USE_PREF_SIZE);
        label.setMaxWidth(Double.MAX_VALUE);
        return label;
    }

    private static final class SettingChoice extends MenuButton {
        private final ReadOnlyIntegerWrapper selected = new ReadOnlyIntegerWrapper();

        SettingChoice(SettingsWindow.ChoiceField option) {
            setId(option.id());
            select(option, option.selected());
            for (int i = 0; i < option.choices().size(); i++) {
                int index = i;
                var item = new MenuItem(option.choices().get(index));
                item.setOnAction(event -> select(option, index));
                getItems().add(item);
            }
            for (String unavailable : option.unavailable()) {
                var item = new MenuItem(unavailable);
                item.setDisable(true);
                getItems().add(item);
            }
        }

        ReadOnlyIntegerProperty selectedProperty() { return selected.getReadOnlyProperty(); }

        private void select(SettingsWindow.ChoiceField option, int index) {
            setText(option.choices().get(index));
            selected.set(index);
        }
    }

    private final class ExportRun {
        private final JobSnapshot job;
        private final JuliaVideo video;
        private final Path destination;
        private final Draft accepted;
        private final Dialog<ButtonType> dialog = new Dialog<>();
        private final Label status;
        private final ProgressBar progress = new ProgressBar();
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicReference<VideoExportProgress> latest = new AtomicReference<>();
        private final Timeline refresh = new Timeline(new KeyFrame(Duration.millis(150), event -> updateProgress()));
        private boolean finished;

        ExportRun(JobSnapshot job, JuliaVideo video, Path destination, Draft accepted) {
            this.job = job;
            this.video = video;
            this.destination = destination;
            this.accepted = accepted;
            status = wrapped("Preparing " + video.frameCount() + " frames…", "dialog-hint");
            status.setId("video-export-progress-status");
            progress.setId("video-export-progress-bar");
            progress.setMaxWidth(Double.MAX_VALUE);
            dialog.setTitle(TITLE);
            dialog.getDialogPane().setPrefWidth(460);
            dialog.getDialogPane().setContent(new VBox(12, status, progress));
            DialogAppearance.install(dialog, owner, Modality.NONE,
                    () -> dialog.getDialogPane().lookupButton(ButtonType.CANCEL));
            var cancel = DialogAppearance.buttons(dialog, ButtonType.CANCEL);
            cancel.setDefaultButton(false);
            cancel.addEventFilter(ActionEvent.ACTION, event -> {
                if (!finished) {
                    event.consume();
                    cancel();
                }
            });
            dialog.setOnCloseRequest(event -> {
                if (!finished && owner.isShowing()) {
                    event.consume();
                    cancel();
                }
            });
            dialog.setOnHidden(event -> {
                if (!finished) cancel();
            });
            refresh.setCycleCount(Timeline.INDEFINITE);
        }

        void start() {
            dialog.show();
            refresh.play();
            // Keep destination cleanup alive if the last application window closes during cancellation.
            Thread.ofPlatform().daemon(false).name("Julia video export").start(() -> {
                String message = null;
                boolean stopped = false;
                boolean succeeded = false;
                try {
                    JuliaVideoGpuDraft gpuDraft = accepted.gpuDraft(job.gpu());
                    if (accepted.mp4()) {
                        JuliaVideoMp4Export.export(video, gpuDraft, destination, accepted.averageBitrate(),
                                cancelled::get, latest::set);
                    } else {
                        new JuliaVideoGifExport().export(video, gpuDraft, destination, cancelled::get,
                                latest::set);
                    }
                    succeeded = true;
                } catch (CancellationException cancelledExport) {
                    stopped = true;
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    stopped = true;
                } catch (IOException | RuntimeException failure) {
                    message = failure.getLocalizedMessage();
                    if (message == null || message.isBlank()) message = failure.getClass().getSimpleName();
                } finally {
                    String error = succeeded || stopped || message != null ? message : "The export worker failed.";
                    boolean cancelledExport = stopped;
                    Platform.runLater(() -> finish(error, cancelledExport));
                }
            });
        }

        void focus() {
            if (dialog.isShowing()) dialog.getDialogPane().getScene().getWindow().requestFocus();
        }

        void cancel() {
            cancelled.set(true);
            refresh.stop();
            status.setText("Cancelling…");
            dialog.getDialogPane().lookupButton(ButtonType.CANCEL).setDisable(true);
        }

        private void updateProgress() {
            var update = latest.getAndSet(null);
            if (update == null) return;
            progress.setProgress((double) update.completedFrames() / update.totalFrames());
            String remaining = update.remaining().map(time -> {
                String estimate = time.toHours() > 0 ? time.toHours() + " h " + time.toMinutesPart() + " m"
                        : time.toMinutesPart() + " m " + time.toSecondsPart() + " s";
                return " · About " + estimate + " remaining";
            }).orElse("");
            if (accepted.mp4() && update.completedFrames() == update.totalFrames()) {
                status.setText("Finalizing MP4…");
            } else {
                status.setText(update.completedFrames() + " of " + update.totalFrames() + " frames complete"
                        + remaining);
            }
        }

        private void finish(String error, boolean stopped) {
            finished = true;
            refresh.stop();
            active = null;
            if (owner.isShowing() && error == null && !stopped) {
                progress.setProgress(1);
                status.setText((accepted.mp4() ? "MP4 video" : "GIF animation") + " saved as "
                        + destination.getFileName() + ".");
                var close = (Button) dialog.getDialogPane().lookupButton(ButtonType.CANCEL);
                close.setText("Close");
                close.setDisable(false);
                close.setDefaultButton(true);
                return;
            }
            dialog.close();
            if (error != null) {
                MacParameterSheet.whenAvailable(owner, () -> {
                    if (active == null) showSettings(job, "Could not export to " + destination + ".\n" + error);
                });
            }
        }
    }
}
