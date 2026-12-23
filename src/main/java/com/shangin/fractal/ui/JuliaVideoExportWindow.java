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
import com.shangin.fractal.ui.JuliaVideoExportSettings.Form;
import com.shangin.fractal.ui.JuliaVideoExportSettings.InvalidInput;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Selection;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.value.ChangeListener;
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
import javafx.scene.control.CheckBox;
import javafx.scene.layout.HBox;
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

        List<SettingsWindow.Field> fields(Form form) {
            return form.fields(gpu.isAvailableSnapshot());
        }

        String summary(Draft draft) {
            try {
                return JuliaVideoExportSettings.summary(validate(draft), draft);
            } catch (InvalidInput incomplete) {
                return "Enter valid export settings to estimate the output.";
            }
        }
    }

    private final JuliaVideoFraming framing;
    private final Window owner;
    private final JuliaVideoPathDraft timing;
    private Form form = new Form(Draft.DEFAULT);
    private File folder;
    private final JuliaVideoJobs jobs;
    private final ChangeListener<Boolean> ownerShowing;
    /** This window's last export, which may have finished; its progress window can still be open. */
    private ExportRun run;
    private boolean closed;

    /**
     * @param timing the main window's path draft, which holds the duration and frame rate shared
     *               with Path: the settings open with them and write accepted values back
     */
    JuliaVideoExportWindow(Window owner, JuliaVideoPathDraft timing) {
        this(owner, timing, null, new JuliaVideoJobs());
    }

    /** @param jobs the export and frame preview shared by every view of the main window */
    JuliaVideoExportWindow(Window owner, JuliaVideoPathDraft timing, JuliaVideoFraming framing, JuliaVideoJobs jobs) {
        this.framing = framing;
        this.jobs = jobs;
        this.owner = owner;
        this.timing = timing;
        ownerShowing = (observable, wasShowing, showing) -> {
            if (!showing && isExporting()) run.cancel();
        };
        owner.showingProperty().addListener(ownerShowing);
    }

    boolean isExporting() {
        return run != null && !run.finished;
    }

    /** Cancels an export and frame preview started here and releases the main window. */
    void close() {
        if (closed) return;
        closed = true;
        owner.showingProperty().removeListener(ownerShowing);
        if (isExporting()) run.cancel();
        else if (run != null) run.dialog.close();
        jobs.closeFrame(this);
    }

    JuliaVideoProject project(FractalScene scene) {
        return JuliaVideoProject.capture(scene, timing, form);
    }

    void restoreProject(JuliaVideoProject project) {
        form = project.form();
        timing.restore(project);
    }

    void show(JobSnapshot job) {
        if (closed || !owner.isShowing() || MacParameterSheet.hasOpenSheet(owner)) return;
        if (jobs.focusExport()) return;
        if (job.scene().coloring().dependsOnCompletedFrame()) {
            FractalDialogs.message(owner, TITLE, JuliaVideoExportSettings.HISTOGRAM_ERROR);
            return;
        }
        form = form.withTiming(timing.duration(), timing.frameRate());
        showSettings(job, "");
    }

    /**
     * Renders {@code frame} of the job at the size and quality of the last accepted export settings
     * and shows it at 100%. While an export runs, focuses its progress instead: both could
     * exceed the memory budget checked for each.
     */
    void previewFrame(JobSnapshot job, int frame) {
        if (closed || !owner.isShowing() || MacParameterSheet.hasOpenSheet(owner)) return;
        if (jobs.focusExport()) return;
        // A refused request supersedes the frame still rendering as well.
        jobs.cancelFrame();
        Draft draft = form.withTiming(timing.duration(), timing.frameRate()).selected();
        JuliaVideo video;
        try {
            video = job.validate(draft);
        } catch (IllegalArgumentException refused) {
            FractalDialogs.message(owner, JuliaVideoFrameWindow.TITLE, refused.getMessage());
            return;
        }
        jobs.frameWindow(owner, this).show(video, draft.gpuDraft(job.gpu()), frame);
    }

    @SuppressWarnings("resource") // The active native sheet owns its session.
    private void showSettings(JobSnapshot job, String failure) {
        String hint = failure.isEmpty() ? HINT : failure + "\n\n" + HINT;
        if (!FractalDialogs.nativeDialog(() -> MacJuliaVideoSheet.show(owner, job, form, hint, framing,
                accepted -> chooseDestination(job, accepted)))) {
            Dialog<Draft> dialog = settingsDialog(owner, job, form, hint, framing);
            dialog.setOnHidden(event -> {
                if (dialog.getResult() != null && owner.isShowing()) {
                    Platform.runLater(() -> chooseDestination(job, dialog.getResult()));
                }
            });
            dialog.show();
        }
    }

    private void chooseDestination(JobSnapshot job, Draft accepted) {
        if (closed || !owner.isShowing() || jobs.focusExport()) return;
        accept(accepted);
        File selected;
        try {
            selected = chooseFile(accepted);
        } catch (IllegalArgumentException unavailable) {
            folder = null;
            if (owner.isShowing()) showSettings(job, "The previously selected folder could not be opened.");
            return;
        }
        if (closed || !owner.isShowing()) return;
        if (selected == null) {
            showSettings(job, "");
            return;
        }
        String extension = accepted.mp4() ? ".mp4" : ".gif";
        if (!selected.getName().toLowerCase(Locale.ROOT).endsWith(extension)) {
            showSettings(job, "Choose a filename ending in " + extension + ".");
            return;
        }
        start(job, accepted, selected.toPath());
    }

    private File chooseFile(Draft draft) {
        var chooser = new FileChooser();
        chooser.setTitle("Save Julia Animation");
        String name = draft.fastGpuDraft() ? "Julia draft" : "Julia";
        chooser.setInitialFileName(name + (draft.mp4() ? ".mp4" : ".gif"));
        chooser.getExtensionFilters().add(draft.mp4() ? new FileChooser.ExtensionFilter("MP4 video", "*.mp4")
                : new FileChooser.ExtensionFilter("GIF animation", "*.gif"));
        if (folder != null && folder.isDirectory()) chooser.setInitialDirectory(folder);
        return chooser.showSaveDialog(owner);
    }

    void start(JobSnapshot job, Draft accepted, Path destination) {
        if (closed || !owner.isShowing() || jobs.focusExport()) return;
        accept(accepted);
        folder = destination.toAbsolutePath().getParent().toFile();
        JuliaVideo video = job.validate(accepted);
        // Only the last result stays open, so closing this view can close it.
        if (run != null) run.dialog.close();
        run = new ExportRun(job, video, destination, accepted);
        jobs.begin(run);
        run.start();
    }

    // Accepted settings become the window's draft and Path's shared timing.
    void accept(Draft accepted) {
        form = form.accepted(accepted);
        timing.setTiming(accepted.duration(), accepted.frameRate());
    }

    static Dialog<Draft> settingsDialog(Window owner, JobSnapshot job, Form initial, String hint) {
        return settingsDialog(owner, job, initial, hint, null);
    }

    static Dialog<Draft> settingsDialog(Window owner, JobSnapshot job, Form initial, String hint,
                                        JuliaVideoFraming framing) {
        var dialog = new Dialog<Draft>();
        if (framing != null) dialog.setOnHiding(event -> framing.setVisible(false));
        dialog.setTitle(TITLE);
        var grid = new VBox(8);
        var choices = new ArrayList<SettingChoice>();
        var texts = new ArrayList<TextField>();
        var rows = new ArrayList<VBox>();
        var advanced = new CheckBox("Advanced");
        advanced.setId("video-advanced");
        var fields = job.fields(initial);
        for (var field : fields) {
            if (field.id().equals("video-codec")) grid.getChildren().add(advanced);
            Node control = switch (field) {
                case SettingsWindow.ChoiceField option -> {
                    var choice = new SettingChoice(option);
                    choices.add(choice);
                    yield choice;
                }
                case SettingsWindow.TextField input -> {
                    var text = new TextField(input.text());
                    text.setId(input.id());
                    text.setPrefColumnCount(10);
                    texts.add(text);
                    yield text;
                }
            };
            var label = new Label(field.label());
            label.setLabelFor(control);
            label.setMinWidth(205);
            var line = new HBox(12, label, control);
            line.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            var row = new VBox(4, line);
            if (!field.hint().isEmpty()) row.getChildren().add(wrapped(field.hint(), "dialog-hint"));
            rows.add(row);
            grid.getChildren().add(row);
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
            var selection = selection(choices);
            Draft draft = selection.draft(texts.stream().map(TextField::getText).toList());
            showRow(advanced, draft.mp4());
            for (int i = 0; i < rows.size(); i++) {
                String id = fields.get(i).id();
                boolean compression = id.equals("video-codec") || id.equals("video-bitrate");
                boolean visible = selection.visible(id) && (!compression || advanced.isSelected());
                showRow(rows.get(i), visible);
                rows.get(i).setDisable(!visible);
            }
            if (framing != null) framing.update(draft);
            summary.setText(job.summary(draft));
            if (error.isVisible()) {
                try {
                    job.validate(draft);
                    FractalDialogs.clearError(dialog, error);
                } catch (InvalidInput invalid) {
                    FractalDialogs.showError(dialog, error, invalid.getMessage());
                }
            }
            FractalDialogs.resizeForValidation(dialog);
        };
        advanced.selectedProperty().addListener(ignored -> update.run());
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
                    if (invalid.input() == JuliaVideoExportSettings.Input.BITRATE) advanced.setSelected(true);
                    var field = texts.get(invalid.input().index(selection(choices).mp4()) - 1);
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
        return selection(choices).draft(texts.stream().map(TextField::getText).toList());
    }

    private static Selection selection(List<SettingChoice> choices) {
        return new Selection(choices.stream().map(choice -> choice.selectedProperty().get()).toList());
    }

    private static void showRow(Node row, boolean visible) {
        row.setVisible(visible);
        row.setManaged(visible);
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

    private record Sample(VideoExportProgress progress, long elapsedNanos) {}

    private final class ExportRun implements JuliaVideoJobs.Export {
        private final JobSnapshot job;
        private final JuliaVideo video;
        private final Path destination;
        private final Draft accepted;
        private final Dialog<ButtonType> dialog = new Dialog<>();
        private final Label status;
        private final ProgressBar progress = new ProgressBar();
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final Label speed = new Label();
        private long startedNanos; // Export coordinator only.
        private final AtomicReference<Sample> latest = new AtomicReference<>();
        private final Timeline refresh = new Timeline(new KeyFrame(Duration.millis(150), event -> updateProgress()));
        private boolean finished;

        ExportRun(JobSnapshot job, JuliaVideo video, Path destination, Draft accepted) {
            this.job = job;
            this.video = video;
            this.destination = destination;
            this.accepted = accepted;
            status = wrapped("Preparing " + video.frameCount() + " frames…", "dialog-hint");
            status.setId("video-export-progress-status");
            speed.setId("video-export-speed");
            speed.getStyleClass().add("dialog-hint");
            progress.setId("video-export-progress-bar");
            progress.setMaxWidth(Double.MAX_VALUE);
            dialog.setTitle(TITLE);
            dialog.getDialogPane().setPrefWidth(460);
            dialog.getDialogPane().setContent(new VBox(8, status, speed, progress));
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
            Thread frameRender = jobs.cancelFrame();
            // Keep destination cleanup alive if the last application window closes during cancellation.
            Thread.ofPlatform().daemon(false).name("Julia video export").start(() -> {
                String message = null;
                boolean stopped = false;
                boolean succeeded = false;
                try {
                    if (frameRender != null) frameRender.join();
                    JuliaVideoGpuDraft gpuDraft = accepted.gpuDraft(job.gpu());
                    if (accepted.mp4()) {
                        JuliaVideoMp4Export.export(video, gpuDraft, destination, accepted.averageBitrate(),
                                cancelled::get, this::sample);
                    } else {
                        new JuliaVideoGifExport().export(video, gpuDraft, destination, cancelled::get,
                                this::sample);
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

        @Override public void focus() {
            if (dialog.isShowing()) dialog.getDialogPane().getScene().getWindow().requestFocus();
        }

        void cancel() {
            cancelled.set(true);
            refresh.stop();
            speed.setText("");
            status.setText("Cancelling…");
            dialog.getDialogPane().lookupButton(ButtonType.CANCEL).setDisable(true);
        }

        private void sample(VideoExportProgress update) {
            long now = System.nanoTime();
            if (update.completedFrames() == 0) startedNanos = now;
            latest.set(new Sample(update, now - startedNanos));
        }

        private void updateProgress() {
            var sample = latest.getAndSet(null);
            if (sample == null) return;
            var update = sample.progress();
            progress.setProgress((double) update.completedFrames() / update.totalFrames());
            if (update.completedFrames() == 0 || sample.elapsedNanos() <= 0) return;
            double rate = update.completedFrames() * 1e9 / sample.elapsedNanos();
            String average = rate < 0.01 ? "<0.01" : String.format(Locale.ROOT, "%.2f", rate);
            String remaining = update.remaining().filter(java.time.Duration::isPositive).map(time -> {
                String estimate = time.toHours() > 0 ? time.toHours() + " h " + time.toMinutesPart() + " m"
                        : time.toSeconds() == 0 ? "<1 s" : time.toMinutesPart() + " m " + time.toSecondsPart() + " s";
                return " · About " + estimate + " remaining";
            }).orElse("");
            speed.setText("Average: " + average + " frames/s" + remaining);
            if (accepted.mp4() && update.completedFrames() == update.totalFrames()) {
                status.setText("Finalizing MP4…");
            } else {
                status.setText(update.completedFrames() + " of " + update.totalFrames() + " frames complete");
            }
        }

        private void finish(String error, boolean stopped) {
            finished = true;
            refresh.stop();
            jobs.end(this);
            if (!closed && owner.isShowing() && error == null && !stopped) {
                updateProgress();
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
            if (error != null && !closed) {
                MacParameterSheet.whenAvailable(owner, () -> {
                    if (!closed && !jobs.isExporting()) showSettings(job, "Could not export to " + destination + ".\n" + error);
                });
            }
        }
    }
}
