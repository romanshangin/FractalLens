package com.shangin.fractal.ui;

import com.shangin.fractal.render.JuliaVideoBoundaryField;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoPath.Pace;
import com.shangin.fractal.scene.JuliaVideoPath.Segment;
import com.shangin.fractal.scene.JuliaVideoTimeline;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.VideoFormat;
import com.shangin.fractal.scene.VideoRenderQuality;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Window;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * The map's Path mode: edits keyframes, shows the selected or edited keyframe in the main view
 * and plays a transient preview, all without changing the committed scene.
 */
final class JuliaVideoPathEditor {
    private static final int POINT_RADIUS = 5;
    private static final int HIT_RADIUS = 8;
    private static final double SELECTION_RING_RADIUS = 7.5;
    private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");

    private final FractalView view;
    private final Runnable focusMap;
    private final Canvas overlay = new Canvas(JuliaExplorer.WIDTH, JuliaExplorer.HEIGHT);
    private final TextField duration = new TextField();
    private final Label durationError = new Label();
    private final Label frameRate = new Label();
    private final Slider scrub = new Slider(0, 1, 0);
    private final Label time = new Label();
    private boolean updatingSlider;
    private boolean seeking;
    private PreviewTiming previewTiming;
    private final Button preview = new Button("Preview");
    private final Button export = new Button("Export…");
    private final Button exportFrame = new Button("Frame…");
    private final Button previous = new Button("‹");
    private final Button next = new Button("›");
    private final Button add = new Button("Add current");
    private final Button remove = new Button("Remove");
    private final MenuItem insert = new MenuItem("Insert Current After Selection");
    private final MenuItem duplicate = new MenuItem("Duplicate");
    private final MenuItem earlier = new MenuItem("Move Earlier");
    private final MenuItem later = new MenuItem("Move Later");
    private final MenuItem reverse = new MenuItem("Reverse Path");
    private final MenuItem start = new MenuItem("Start Here");
    private final Menu shape = new Menu("Outgoing Segment");
    private final Menu pace = new Menu("Speed");
    private final Menu hold = new Menu("Hold at Start");
    private final MenuButton keyframes = new MenuButton("Keyframes", null,
            insert, duplicate, earlier, later, reverse, start, new SeparatorMenuItem(), shape, pace, hold);
    private final JuliaKeyframeFields coordinates;
    private final Label guidance = new Label();
    private final Button undo = historyButton("↶", "Undo", "undo");
    private final Button redo = historyButton("↷", "Redo", "redo");
    private final Button clear = new Button("Clear Path");
    private final ChoiceBox<JuliaVideoPath.Playback> mode = new ChoiceBox<>();
    private final CheckBox slowdown = new CheckBox("Slow near boundary");
    private final Label status = new Label();
    private final VBox details;
    private final HBox actions;
    private final JuliaVideoPathDraft draft;
    private boolean active;
    private Runnable contentChanged = () -> {};
    private JuliaVideoPath path;
    private JuliaDragRecording recording;
    private boolean dragging;
    private double pressX;
    private double pressY;
    private JuliaParameters anchor;
    private String curveError;

    private Thread preparation;
    private JuliaVideoTimeline timeline;
    private JuliaVideoPlaybackClock playback;

    /** A keyframe or scrub position waiting to replace the main view frame. */
    private JuliaParameters keyframe;
    /** Whether the main view may show a keyframe or preview frame instead of the committed scene. */
    private boolean transientFrame;

    private final AnimationTimer timer = new AnimationTimer() {
        @Override public void handle(long now) {
            if (playback != null) advance(now);
            else showKeyframe();
        }
    };

    JuliaVideoPathEditor(FractalView view, JuliaVideoPathDraft draft, JuliaVideoExportWindow exportWindow,
                         Runnable focusMap) {
        this.focusMap = focusMap;
        this.view = view;
        this.draft = draft;
        overlay.setId("julia-video-path");
        overlay.setMouseTransparent(true);
        overlay.setVisible(false);
        preview.setId("julia-video-preview");
        export.setId("julia-video-export");
        remove.setId("julia-video-remove-point");
        clear.setId("julia-video-clear-path");
        var playbackLabel = new Label("Playback");
        playbackLabel.getStyleClass().add("speed-label");
        playbackLabel.setLabelFor(mode);
        mode.setId("julia-video-playback");
        mode.setAccessibleText(playbackLabel.getText());
        mode.getItems().setAll(JuliaVideoPath.Playback.values());
        mode.setValue(draft.playback());
        mode.setTooltip(new Tooltip("Duration covers one full cycle, including the return trip."));
        mode.valueProperty().addListener((observable, before, after) -> {
            draft.setPlayback(after);
            refresh();
        });
        keyframes.setId("julia-video-keyframes");
        editAction(insert, () -> draft.insertAfterSelected(view.sceneSnapshot().juliaParameters()));
        editAction(duplicate, () -> draft.insertAfterSelected(draft.point(draft.selected())));
        editAction(earlier, () -> draft.moveSelectedTo(draft.selected() - 1));
        editAction(later, () -> draft.moveSelectedTo(draft.selected() + 1));
        editAction(reverse, draft::reverse);
        motionOption(shape, "Curved", false, s -> new Segment(false, s.pace(), s.holdPercent()));
        motionOption(shape, "Linear", true, s -> new Segment(true, s.pace(), s.holdPercent()));
        for (Pace speed : Pace.values()) {
            String label = switch (speed) {
                case AUTO -> "Automatic";
                case CONSTANT -> "Constant";
                case EASE -> "Ease In and Out";
            };
            motionOption(pace, label, speed, s -> new Segment(s.linear(), speed, s.holdPercent()));
        }
        for (int percent : List.of(0, 10, 25, 50)) {
            motionOption(hold, percent + "%", percent, s -> new Segment(s.linear(), s.pace(), percent));
        }
        editAction(start, draft::startAtSelected);
        var motion = new HBox(6, playbackLabel, mode, keyframes);
        motion.setAlignment(Pos.BASELINE_LEFT);
        slowdown.setId("julia-video-boundary-slowdown");
        slowdown.setSelected(draft.boundarySlowdown());
        slowdown.selectedProperty().addListener((observable, before, enabled) -> draft.setBoundarySlowdown(enabled));
        status.setId("julia-video-path-status");
        status.setWrapText(true);
        status.setMinHeight(Region.USE_PREF_SIZE);
        status.getStyleClass().add("path-status");
        HBox.setHgrow(status, Priority.ALWAYS);
        status.setMaxWidth(Double.MAX_VALUE);
        previous.setId("julia-video-previous");
        previous.setAccessibleText("Previous point");
        previous.setOnAction(event -> select(draft.selected() - 1));
        next.setId("julia-video-next");
        next.setAccessibleText("Next point");
        next.setOnAction(event -> select(draft.selected() + 1));
        add.setId("julia-video-add-current");
        add.setTooltip(new Tooltip("Append the current Julia parameters."));
        add.setOnAction(event -> {
            release();
            draft.add(view.sceneSnapshot().juliaParameters());
            refresh();
            requestKeyframe(true);
        });
        remove.setAccessibleText("Remove point");
        coordinates = new JuliaKeyframeFields(draft, this::updateControls, () -> {
            refresh();
            requestKeyframe(true);
        });
        guidance.setId("julia-video-guidance");
        guidance.getStyleClass().add("path-status");
        guidance.setWrapText(true);
        guidance.setMinHeight(Region.USE_PREF_SIZE);
        var selection = new HBox(6, previous, status, next, add, remove);
        selection.setAlignment(Pos.CENTER_LEFT);

        var durationLabel = new Label("Duration");
        durationLabel.getStyleClass().add("speed-label");
        durationLabel.setLabelFor(duration);
        duration.setId("julia-video-duration");
        duration.setAccessibleText("Duration in seconds");
        duration.setPrefColumnCount(5);
        duration.setText(draft.duration());
        duration.textProperty().addListener((observable, before, after) -> {
            draft.setDuration(after);
            updateControls();
        });
        frameRate.setId("julia-video-frame-rate");
        frameRate.getStyleClass().add("coordinate-caption");
        var timing = new HBox(6, durationLabel, duration, frameRate);
        timing.setAlignment(Pos.BASELINE_LEFT);
        durationError.setId("julia-video-duration-error");
        durationError.getStyleClass().add("field-error");
        durationError.setWrapText(true);
        durationError.setMinHeight(Region.USE_PREF_SIZE);

        scrub.setId("julia-video-scrub");
        scrub.setAccessibleText("Preview time");
        scrub.setBlockIncrement(1);
        scrub.setTooltip(new Tooltip("Drag or use the arrow keys to inspect a frame. Stop or Escape restores the view."));
        scrub.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(scrub, Priority.ALWAYS);
        scrub.valueProperty().addListener((observable, before, after) -> {
            if (!updatingSlider && Math.round(before.doubleValue()) != Math.round(after.doubleValue())) seek();
        });
        // The thumb starts at zero even when the main window shows a different keyframe.
        scrub.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (!seeking && event.getButton() == MouseButton.PRIMARY) seek();
        });
        scrub.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (!seeking && event.getCode() == KeyCode.HOME) seek();
        });
        time.setId("julia-video-time");
        time.getStyleClass().add("coordinate-caption");
        time.setMinWidth(90);
        exportFrame.setId("julia-video-export-frame");
        exportFrame.setMinWidth(Region.USE_PREF_SIZE);
        exportFrame.setAccessibleText("Preview export frame");
        exportFrame.setTooltip(new Tooltip("Render this frame at the size and quality of the last accepted "
                + "export settings and show it at 100%."));
        var seekBar = new HBox(8, scrub, time, exportFrame);
        seekBar.setAlignment(Pos.CENTER_LEFT);

        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var options = new HBox(6, slowdown, spacer, undo, redo, clear);
        options.setAlignment(Pos.CENTER_LEFT);
        export.getStyleClass().add("primary");
        var projects = view.juliaProjects.menu(() -> exportWindow.project(view.sceneSnapshot()), project -> {
            if (!active) return;
            view.juliaProjects.replace(exportWindow.project(view.sceneSnapshot()), project,
                    view::applyProjectScene, exportWindow);
            release();
            mode.setValue(draft.playback());
            slowdown.setSelected(draft.boundarySlowdown());
            duration.setText(draft.duration());
            refresh();
        });
        var gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        actions = new HBox(8, projects, gap, preview, export);
        actions.setAlignment(Pos.CENTER_RIGHT);
        details = new VBox(6, selection, coordinates, guidance, motion, timing, durationError, seekBar, options);
        show(false);
        status.textProperty().addListener((observable, before, after) -> contentChanged.run());
        preview.setOnAction(event -> {
            if (isPreviewing()) stop(true);
            else if (previewTiming != null) preparePreview(previewTiming);
        });
        preview.setTooltip(new Tooltip());
        export.setOnAction(event -> exportWindow.show(jobSnapshot()));
        exportFrame.setOnAction(event ->
                exportWindow.previewFrame(jobSnapshot(), (int) Math.round(scrub.getValue())));
        remove.setOnAction(event -> removeSelected());
        undo.setOnAction(event -> undo());
        redo.setOnAction(event -> redo());
        clear.setOnAction(event -> confirmClear());
        // Only the latest editor of the draft follows timing accepted in the export settings.
        draft.setOnTimingChanged(this::loadTiming);
        refresh();
    }

    private JuliaVideoExportWindow.JobSnapshot jobSnapshot() {
        return new JuliaVideoExportWindow.JobSnapshot(view.sceneSnapshot(), path, timing(), view.juliaVideoDraftGpu());
    }

    /** Shows the shared duration and frame rate, as accepted in the export settings. */
    private void loadTiming() {
        if (seeking) stop(true);
        duration.setText(draft.duration());
        updateControls();
    }

    /** Selected-point, timing and boundary controls shown below the map in Path mode. */
    VBox details() { return details; }
    /** Preview and Export, which the panel shows at its bottom in Path mode. */
    HBox actions() { return actions; }
    Canvas overlay() { return overlay; }
    /** Runs after the status text or the controls change, which can change the rows' height. */
    void setOnContentChanged(Runnable action) { contentChanged = action; }
    boolean isActive() { return active; }
    boolean isPreviewing() { return preparation != null || timeline != null; }

    /** Whether the main view shows, or is about to show, a frame of the draft instead of the committed scene. */
    boolean showsTransientFrame() { return transientFrame || keyframe != null || isPreviewing(); }

    /**
     * Switches between Path mode and Explore mode. Leaving Path stops a preview, restores the
     * committed view and keeps the draft.
     */
    void setActive(boolean active) {
        if (this.active == active) return;
        this.active = active;
        if (!active) stop(true);
        else view.juliaProjects.remember(view.sceneSnapshot());
        release();
        show(active);
    }

    private void show(boolean visible) {
        overlay.setVisible(visible);
        details.setVisible(visible);
        details.setManaged(visible);
    }

    boolean revertPendingEdit() {
        if (recording != null) {
            release();
            return true;
        }
        if (!active || draft.edit() == null) return false;
        draft.revertEdit();
        coordinates.load();
        updateControls();
        return true;
    }

    private void select(int index) {
        release();
        draft.select(index);
        refresh();
        requestKeyframe(true);
    }

    void press(double x, double y, boolean record) {
        if (isPreviewing() || draft.edit() != null) return;
        release();
        if (record) {
            if (draft.size() > JuliaVideoPath.MAX_POINTS - 2) return;
            recording = new JuliaDragRecording();
            recording.sample(x, y);
            details.setDisable(true);
            actions.setDisable(true);
            contentChanged.run();
            return;
        }
        int hit = hit(x, y);
        if (hit < 0 && draft.size() >= JuliaVideoPath.MAX_POINTS) return;
        if (hit >= 0) draft.select(hit);
        draft.beginDrag();
        dragging = true;
        if (hit < 0) draft.add(JuliaExplorer.point(x, y));
        refresh();
        requestKeyframe(true);
        anchor = draft.point(draft.selected());
        pressX = x;
        pressY = y;
    }

    void drag(double x, double y, boolean fine) {
        if (recording != null) {
            recording.sample(x, y);
            drawOverlay(recording.trace());
            return;
        }
        if (!dragging || draft.edit() != null) return;
        double scale = fine ? 0.1 : 1;
        var moved = JuliaExplorer.point(JuliaExplorer.mapX(anchor) + (x - pressX) * scale,
                JuliaExplorer.mapY(anchor) + (y - pressY) * scale);
        // Do not round-trip an untouched component through canvas coordinates.
        draft.set(draft.selected(), new JuliaParameters(x == pressX ? anchor.real() : moved.real(),
                y == pressY ? anchor.imaginary() : moved.imaginary()));
        refresh();
        requestKeyframe(false);
    }

    void releaseAt(double x, double y) {
        if (recording == null) {
            release();
            return;
        }
        recording.sample(x, y);
        int before = draft.size();
        draft.appendRecording(recording);
        release();
        if (draft.size() != before) requestKeyframe(true);
    }

    // Only a pointer release commits a recording. Escape, pause and detachment discard it.
    void release() {
        if (recording != null) {
            recording = null;
            details.setDisable(false);
            actions.setDisable(false);
            refresh();
            return;
        }
        if (!dragging) return;
        dragging = false;
        draft.endDrag();
        updateHistoryButtons();
        contentChanged.run();
    }

    private void motionOption(Menu menu, String label, Object value, UnaryOperator<Segment> update) {
        var item = new RadioMenuItem(label);
        item.setUserData(value);
        item.setToggleGroup(menu.getItems().isEmpty() ? new ToggleGroup()
                : ((RadioMenuItem) menu.getItems().getFirst()).getToggleGroup());
        menu.getItems().add(item);
        editAction(item, () -> {
            if (!menu.isDisable()) draft.setMotion(update.apply(draft.selectedMotion()));
        });
    }

    private static void selectOption(Menu menu, Object value, boolean disabled) {
        menu.setDisable(disabled);
        for (var item : menu.getItems()) {
            ((RadioMenuItem) item).setSelected(item.getUserData().equals(value));
        }
    }

    private void editAction(MenuItem item, Runnable change) {
        item.setOnAction(event -> {
            if (!active || keyframes.isDisabled() || item.isDisable()) return;
            change.run();
            refresh();
            requestKeyframe(true);
        });
    }

    private static Button historyButton(String symbol, String action, String id) {
        var button = new Button(symbol);
        button.setId("julia-video-" + id);
        button.setAccessibleText(action + " path edit");
        button.setTooltip(new Tooltip(button.getAccessibleText()));
        return button;
    }

    boolean canUndo() { return !details.isDisabled() && !isPreviewing() && draft.canUndo(); }
    boolean canRedo() { return !details.isDisabled() && !isPreviewing() && draft.canRedo(); }

    void undo() {
        if (!canUndo()) return;
        draft.undo();
        refresh();
        requestKeyframe(true);
    }

    void redo() {
        if (!canRedo()) return;
        draft.redo();
        refresh();
        requestKeyframe(true);
    }

    private void updateHistoryButtons() {
        boolean disableKeyframes = dragging || isPreviewing() || draft.edit() != null || draft.selected() < 0;
        // Otherwise traversal into Duration redirects the next Redo to text history.
        if (disableKeyframes && keyframes.isFocused()) focusMap.run();
        keyframes.setDisable(disableKeyframes);
        undo.setDisable(isPreviewing() || !draft.canUndo());
        redo.setDisable(isPreviewing() || !draft.canRedo());
    }

    void removeSelected() {
        if (recording != null || draft.selected() < 0 || isPreviewing() || draft.edit() != null) return;
        release();
        draft.removeSelected();
        refresh();
        requestKeyframe(true);
    }

    /** Asks before clearing a nonempty path; cancelling keeps every keyframe and the selection. */
    private void confirmClear() {
        if (draft.isEmpty() || isPreviewing()) return;
        release();
        var dialog = clearDialog(clear.getScene().getWindow());
        dialog.setOnHidden(event -> {
            if (dialog.getResult() != null && dialog.getResult().getButtonData() == ButtonBar.ButtonData.YES) {
                clearPath();
            }
        });
        dialog.show();
    }

    private static Alert clearDialog(Window owner) {
        var clearPath = new ButtonType("Clear Path", ButtonBar.ButtonData.YES);
        var keep = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        var dialog = new Alert(Alert.AlertType.CONFIRMATION);
        dialog.setTitle("Clear Path?");
        dialog.setHeaderText("Clear Path?");
        dialog.setContentText("All keyframes of the video path will be removed. "
                + "A video that is already exporting is not affected.");
        dialog.getDialogPane().setPrefWidth(420);
        DialogAppearance.install(dialog, owner, () -> dialog.getDialogPane().lookupButton(keep));
        DialogAppearance.buttons(dialog, keep, clearPath);
        return dialog;
    }

    void clearPath() {
        if (isPreviewing()) return;
        release();
        draft.clearPoints();
        refresh();
        requestKeyframe(true);
    }

    private int hit(double x, double y) {
        int nearest = -1;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (int index = draft.size() - 1; index >= 0; index--) {
            JuliaParameters point = draft.point(index);
            double distance = Math.hypot(JuliaExplorer.mapX(point) - x, JuliaExplorer.mapY(point) - y);
            if (distance <= HIT_RADIUS && (distance < nearestDistance
                    || distance == nearestDistance && index == draft.selected())) {
                nearest = index;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    private void refresh() {
        coordinates.load();
        path = draft.path();
        curveError = null;
        List<JuliaParameters> outline = List.of();
        if (path != null) {
            try {
                outline = path.outline();
            } catch (IllegalArgumentException invalidCurve) {
                // Finite keyframes can still produce a spline outside the finite range.
                path = null;
                curveError = invalidCurve.getMessage();
            }
        }
        drawOverlay(outline);
        showEditingStatus();
        updateControls();
    }

    private void showEditingStatus() {
        status.setText(draft.selected() < 0 ? draft.size() + " points"
                : "Point " + (draft.selected() + 1) + " of " + draft.size());
        guidance.setText(curveError == null ? "Click the map to add at least two distinct points." : curveError);
        guidance.setVisible(path == null);
        guidance.setManaged(path == null);
    }

    private void drawOverlay(List<JuliaParameters> outline) {
        GraphicsContext graphics = overlay.getGraphicsContext2D();
        graphics.clearRect(0, 0, overlay.getWidth(), overlay.getHeight());
        if (!outline.isEmpty()) {
            // Canvas stores path coordinates as floats. Break the stroke at unprojectable samples.
            boolean connected = false;
            graphics.beginPath();
            for (JuliaParameters point : outline) {
                double x = JuliaExplorer.mapX(point);
                double y = JuliaExplorer.mapY(point);
                if (!Float.isFinite((float) x) || !Float.isFinite((float) y)) {
                    connected = false;
                    continue;
                }
                if (connected) graphics.lineTo(x, y);
                else graphics.moveTo(x, y);
                connected = true;
            }
            graphics.setStroke(Color.BLACK);
            graphics.setLineWidth(4);
            graphics.stroke();
            graphics.setStroke(Color.WHITE);
            graphics.setLineWidth(2);
            graphics.stroke();
        }
        graphics.setStroke(Color.BLACK);
        graphics.setLineWidth(1);
        int selected = draft.selected();
        // Draw the selected marker last even when a duplicate shares its coordinates.
        for (int step = 0; step <= draft.size(); step++) {
            if (step == selected) continue;
            int index = step == draft.size() ? selected : step;
            if (index < 0) break;
            JuliaParameters point = draft.point(index);
            double x = JuliaExplorer.mapX(point);
            double y = JuliaExplorer.mapY(point);
            double margin = SELECTION_RING_RADIUS + 2;
            if (x < -margin || x > overlay.getWidth() + margin || y < -margin || y > overlay.getHeight() + margin) {
                continue;
            }
            double left = x - POINT_RADIUS;
            double top = y - POINT_RADIUS;
            graphics.setFill(index == selected ? Color.GOLD : Color.WHITE);
            graphics.fillOval(left, top, POINT_RADIUS * 2, POINT_RADIUS * 2);
            graphics.strokeOval(left, top, POINT_RADIUS * 2, POINT_RADIUS * 2);
            if (index == selected) drawSelectionRing(graphics, point);
        }
    }

    // Stays visible around the live Julia marker when both share the same center.
    private static void drawSelectionRing(GraphicsContext graphics, JuliaParameters point) {
        double left = JuliaExplorer.mapX(point) - SELECTION_RING_RADIUS;
        double top = JuliaExplorer.mapY(point) - SELECTION_RING_RADIUS;
        double diameter = SELECTION_RING_RADIUS * 2;
        graphics.setLineWidth(4);
        graphics.strokeOval(left, top, diameter, diameter);
        graphics.setStroke(Color.GOLD);
        graphics.setLineWidth(2);
        graphics.strokeOval(left, top, diameter, diameter);
    }

    private void updateControls() {
        previewTiming = validateTiming();
        if (draft.edit() != null) release();
        boolean locked = isPreviewing() || draft.edit() != null;
        coordinates.setDisable(isPreviewing() || draft.selected() < 0);
        previous.setDisable(locked || draft.selected() <= 0);
        next.setDisable(locked || draft.selected() + 1 >= draft.size());
        boolean full = draft.size() >= JuliaVideoPath.MAX_POINTS;
        add.setDisable(locked || full);
        insert.setDisable(full);
        duplicate.setDisable(full);
        earlier.setDisable(draft.selected() <= 0);
        later.setDisable(draft.selected() + 1 >= draft.size());
        reverse.setDisable(draft.size() < 2);
        boolean noSegment = !draft.hasOutgoingSegment(path);
        var motion = draft.selectedMotion();
        selectOption(shape, motion.linear(), noSegment);
        selectOption(pace, motion.pace(), noSegment);
        selectOption(hold, motion.holdPercent(), noSegment);
        start.setDisable(draft.playback() != JuliaVideoPath.Playback.CLOSED_PATH || draft.selected() <= 0);
        preview.setDisable(!isPreviewing() && (locked || path == null || previewTiming == null));
        preview.setText(isPreviewing() ? "Stop" : "Preview");
        preview.getTooltip().setText(isPreviewing() ? "Restore the main view."
                : "Play the path in the main window with the video's duration and frame rate.");
        export.setDisable(path == null || locked && !seeking);
        scrub.setDisable(path == null || previewTiming == null || locked && !seeking);
        exportFrame.setDisable(scrub.isDisable());
        if (!isPreviewing()) {
            updatingSlider = true;
            scrub.setValue(0);
            boolean valid = path != null && previewTiming != null;
            scrub.setMax(valid ? JuliaVideo.frameCount(previewTiming.seconds(), previewTiming.fps()) - 1 : 1);
            time.setText(valid ? "0.000 s" : "—");
            updatingSlider = false;
        }
        mode.setDisable(locked);
        slowdown.setDisable(isPreviewing());
        duration.setDisable(isPreviewing());
        remove.setDisable(draft.selected() < 0 || locked);
        updateHistoryButtons();
        clear.setDisable(draft.isEmpty() || locked);
        contentChanged.run();
    }

    private record PreviewTiming(BigDecimal seconds, int fps) {}

    /** Keep the fps caption visible while editing duration, and show duration errors first. */
    private PreviewTiming validateTiming() {
        Integer fps = null;
        String error = null;
        try {
            fps = JuliaVideoExportSettings.previewFramesPerSecond(draft.frameRate());
        } catch (JuliaVideoExportSettings.InvalidInput invalid) {
            error = invalid.getMessage();
        }
        frameRate.setText(fps == null ? "seconds" : "seconds at " + fps + " fps");
        BigDecimal seconds = null;
        try {
            seconds = JuliaVideoExportSettings.seconds(duration.getText());
        } catch (JuliaVideoExportSettings.InvalidInput invalid) {
            error = invalid.getMessage();
        }
        durationError.setText(error);
        durationError.setVisible(error != null);
        durationError.setManaged(error != null);
        duration.pseudoClassStateChanged(INVALID, error != null);
        return seconds != null && fps != null ? new PreviewTiming(seconds, fps) : null;
    }

    private JuliaVideoTiming timing() {
        return draft.boundarySlowdown()
                ? JuliaVideoTiming.boundarySlowdown(JuliaVideoTiming.BoundaryFieldSettings.DEFAULT)
                : JuliaVideoTiming.uniform();
    }

    private void showTime(int frame, int fps) {
        time.setText(String.format(java.util.Locale.ROOT, "%.3f s", (double) frame / fps));
    }

    private void seek() {
        PreviewTiming validated = previewTiming;
        if (!active || scrub.isDisabled() || validated == null) return;
        if (!seeking) {
            seeking = true;
            preparePreview(validated);
        }
        int frame = (int) Math.round(scrub.getValue());
        showTime(frame, validated.fps());
        if (timeline != null) {
            // Let the current frame finish even when input arrives faster than the CPU can render.
            requestPoint(timeline.parameterAt(frame), false);
        }
    }

    private void preparePreview(PreviewTiming validated) {
        release();
        // A keyframe not yet submitted would follow the preview's first frame. Replace a keyframe
        // frame in flight with that first frame now, so it cannot appear once playback starts.
        keyframe = null;
        timer.stop();
        if (transientFrame && !view.isLatencyIdle()) {
            if (view.hasPendingMainViewRender()) view.cancelExplorerPointForPendingMainViewRender();
            else if (seeking) view.cancelExplorerPointForSeek();
            else view.renderExplorerPoint(path.first());
        }
        JuliaVideo video = previewVideo(validated);
        preparation = Thread.ofVirtual().unstarted(() -> buildTimeline(video));
        view.pauseColorCycleForJuliaVideoPreview();
        updateControls();
        status.setText("Preparing preview…");
        preparation.start();
    }

    private JuliaVideo previewVideo(PreviewTiming validated) {
        // The export's duration, frame rate and timing give the same frames and timestamps; the
        // live view supplies its own render size. Size, quality and format do not affect the
        // timeline, and MP4 admits every frame rate the export settings accept for any format.
        // Preview is enabled only while the shared frame rate is valid.
        return new JuliaVideo(view.sceneSnapshot(), path, timing(), validated.seconds(),
                validated.fps(), JuliaVideo.MIN_SIDE, JuliaVideo.MIN_SIDE, VideoRenderQuality.BASE,
                VideoFormat.MP4_H264);
    }

    private void buildTimeline(JuliaVideo video) {
        Thread worker = Thread.currentThread();
        try {
            JuliaVideoTiming.BoundaryFieldSettings settings = video.timing().boundaryField();
            var field = settings == null ? null : JuliaVideoBoundaryField.compute(settings, worker::isInterrupted);
            if (worker.isInterrupted() || settings != null && field == null) return;
            var result = JuliaVideoTimeline.of(video, field);
            Platform.runLater(() -> {
                if (preparation != worker) return;
                preparation = null;
                timeline = result;
                if (seeking) {
                    status.setText("Scrubbing…");
                    seek();
                    return;
                }
                playback = new JuliaVideoPlaybackClock(result);
                status.setText("Previewing path…");
                timer.start();
            });
        } catch (InterruptedException cancelled) {
            worker.interrupt();
        } catch (RuntimeException failure) {
            Platform.runLater(() -> {
                if (preparation != worker) return;
                stop(true);
                status.setText("Could not prepare the path preview.");
            });
        }
    }

    /** Plays the timeline on the export's clock; see {@link JuliaVideoPlaybackClock}. */
    private void advance(long now) {
        int frame = playback.pulse(now, !view.hasPendingMainViewRender() && view.isLatencyIdle());
        if (frame == JuliaVideoPlaybackClock.FINISHED) {
            stop(true);
            return;
        }
        if (frame < 0) return;
        updatingSlider = true;
        scrub.setValue(frame);
        updatingSlider = false;
        showTime(frame, timeline.video().framesPerSecond());
        JuliaParameters point = timeline.parameterAt(frame);
        transientFrame = true;
        if (!view.showsExplorerPoint(point)) view.renderExplorerPoint(point);
    }

    /**
     * Shows the selected keyframe in the main view, or the committed scene once nothing is
     * selected. With {@code replace}, as for a new selection, the keyframe renders at once and
     * cancels the frame in flight, so a frame of an earlier selection is never published after it.
     * Without it, as during a drag, a frame of the same keyframe in flight finishes first and the
     * latest position follows on a later pulse. While a main-window render waits to start, an
     * earlier keyframe frame in flight is cancelled and nothing is sent: that render goes first and
     * supersedes the keyframe.
     */
    private void requestKeyframe(boolean replace) {
        if (!active || isPreviewing()) return;
        if (draft.selected() < 0) {
            stop(true);
            return;
        }
        requestPoint(draft.point(draft.selected()), replace);
    }

    private void requestPoint(JuliaParameters point, boolean replace) {
        keyframe = point;
        if (view.hasPendingMainViewRender()) {
            view.cancelExplorerPointForPendingMainViewRender();
            timer.start();
        } else if (replace) submitKeyframe();
        else timer.start();
    }

    private void showKeyframe() {
        if (keyframe == null) {
            timer.stop();
            return;
        }
        // A pending main-window render goes first; once started, it supersedes the keyframe.
        if (view.hasPendingMainViewRender() || !view.isLatencyIdle()) return;
        submitKeyframe();
    }

    private void submitKeyframe() {
        JuliaParameters point = keyframe;
        keyframe = null;
        timer.stop();
        if (view.isLatencyIdle() && view.showsExplorerPoint(point)) return;
        view.pauseColorCycleForJuliaVideoPreview();
        transientFrame = true;
        // Rendering cancels a frame in flight, even one of the same point.
        view.renderExplorerPoint(point);
    }

    /**
     * Ends keyframe display and playback. A main-view render can interrupt display while the
     * pointer is still dragging a point. Only the gesture owner ends that edit. Returns whether the main view may show a frame of the
     * draft and need restoration; with {@code restore}, restores the committed scene itself.
     */
    boolean stop(boolean restore) {
        boolean shown = transientFrame;
        keyframe = null;
        transientFrame = false;
        timer.stop();
        if (isPreviewing()) {
            if (preparation != null) preparation.interrupt();
            preparation = null;
            timeline = null;
            playback = null;
            seeking = false;
            updateControls();
            showEditingStatus();
        }
        if (restore && shown) view.restoreAfterJuliaVideoPreview();
        return shown;
    }
}
