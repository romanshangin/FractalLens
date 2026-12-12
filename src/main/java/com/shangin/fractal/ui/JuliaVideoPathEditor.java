package com.shangin.fractal.ui;

import com.shangin.fractal.config.JuliaClickSpeed;
import com.shangin.fractal.render.JuliaVideoBoundaryField;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTimeline;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.VideoFormat;
import com.shangin.fractal.scene.VideoRenderQuality;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Window;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Supplier;

/** Edits map keyframes and plays a transient preview without changing the committed scene. */
final class JuliaVideoPathEditor {
    private static final int PREVIEW_SECONDS = 5;
    private static final int PREVIEW_FPS = 30;
    private static final int POINT_RADIUS = 5;
    private static final int HIT_RADIUS = 8;
    private static final double SELECTION_RING_RADIUS = 7.5;

    private final FractalView view;
    private final Supplier<JuliaClickSpeed> moveSpeed;
    private final Canvas overlay = new Canvas(JuliaExplorer.WIDTH, JuliaExplorer.HEIGHT);
    private final ToggleButton mode = new ToggleButton("Edit path");
    private final Button preview = new Button("Preview");
    private final Button export = new Button("Export…");
    private final Button remove = new Button("Remove point");
    private final Button clear = new Button("Clear Path");
    private final CheckBox slowdown = new CheckBox("Slow near boundary");
    private final Label status = new Label();
    private final VBox controls;
    private final JuliaVideoPathDraft draft;
    private JuliaVideoPath path;
    private boolean dragging;
    private double grabX;
    private double grabY;

    private Thread preparation;
    private JuliaVideoTimeline timeline;
    private int submittedFrame = -1;
    private long lastPlaybackPulseNanos;
    private double elapsedTimelineNanos;
    private long lastFrameVisibleNanos;

    private final AnimationTimer timer = new AnimationTimer() {
        @Override public void handle(long now) {
            advance(now);
        }
    };

    JuliaVideoPathEditor(FractalView view, JuliaVideoPathDraft draft, JuliaVideoExportWindow exportWindow,
                         Supplier<JuliaClickSpeed> moveSpeed) {
        this.view = view;
        this.draft = draft;
        this.moveSpeed = moveSpeed;
        overlay.setId("julia-video-path");
        overlay.setMouseTransparent(true);
        overlay.setVisible(false);
        mode.setId("julia-video-edit-path");
        preview.setId("julia-video-preview");
        export.setId("julia-video-export");
        remove.setId("julia-video-remove-point");
        clear.setId("julia-video-clear-path");
        slowdown.setId("julia-video-boundary-slowdown");
        slowdown.setSelected(draft.boundarySlowdown());
        slowdown.selectedProperty().addListener((observable, before, enabled) -> draft.setBoundarySlowdown(enabled));
        status.setId("julia-video-path-status");
        status.setWrapText(true);
        status.setMaxWidth(JuliaExplorer.WIDTH);
        var buttons = new HBox(8, remove, preview, export);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var options = new HBox(8, slowdown, spacer, clear);
        options.setAlignment(Pos.CENTER_LEFT);
        controls = new VBox(6, buttons, options, status);
        controls.setVisible(false);
        controls.setManaged(false);
        preview.setOnAction(event -> {
            if (isPreviewing()) stop(true);
            else preparePreview();
        });
        preview.setTooltip(new Tooltip("Play the path at the selected move speed."));
        export.setOnAction(event -> exportWindow.show(
                new JuliaVideoExportWindow.JobSnapshot(view.sceneSnapshot(), path, timing(),
                        view.juliaVideoDraftGpu())));
        remove.setOnAction(event -> removeSelected());
        clear.setOnAction(event -> confirmClear());
        refresh();
    }

    ToggleButton modeButton() { return mode; }
    VBox controls() { return controls; }
    Canvas overlay() { return overlay; }
    boolean isActive() { return mode.isSelected(); }
    boolean isPreviewing() { return preparation != null || timeline != null; }

    void modeChanged() {
        if (!isActive()) stop(true);
        dragging = false;
        overlay.setVisible(isActive());
        controls.setVisible(isActive());
        controls.setManaged(isActive());
    }

    void press(double x, double y) {
        if (isPreviewing()) return;
        int hit = hit(x, y);
        if (hit >= 0) draft.select(hit);
        else if (draft.size() < JuliaVideoPath.MAX_POINTS) draft.add(JuliaExplorer.point(x, y));
        else draft.select(-1);
        dragging = draft.selected() >= 0;
        if (dragging) {
            JuliaParameters point = draft.point(draft.selected());
            grabX = JuliaExplorer.mapX(point) - x;
            grabY = JuliaExplorer.mapY(point) - y;
        }
        refresh();
    }

    void drag(double x, double y) {
        if (!dragging) return;
        draft.set(draft.selected(), JuliaExplorer.point(x + grabX, y + grabY));
        refresh();
    }

    void release() {
        dragging = false;
    }

    void removeSelected() {
        if (draft.selected() < 0 || isPreviewing()) return;
        draft.removeSelected();
        dragging = false;
        refresh();
    }

    /** Asks before clearing a nonempty path; cancelling keeps every keyframe and the selection. */
    private void confirmClear() {
        if (draft.isEmpty() || isPreviewing()) return;
        dragging = false;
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
        draft.clearPoints();
        dragging = false;
        refresh();
    }

    private int hit(double x, double y) {
        int nearest = -1;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (int index = draft.size() - 1; index >= 0; index--) {
            JuliaParameters point = draft.point(index);
            double distance = Math.hypot(JuliaExplorer.mapX(point) - x, JuliaExplorer.mapY(point) - y);
            if (distance <= HIT_RADIUS && distance < nearestDistance) {
                nearest = index;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    private void refresh() {
        path = draft.path();
        drawOverlay();
        updateControls();
        showEditingStatus();
    }

    private void showEditingStatus() {
        if (path == null) status.setText("Click the map to add at least two distinct points.");
        else if (draft.selected() >= 0) {
            status.setText("Point " + (draft.selected() + 1) + " of " + draft.size());
        }
        else status.setText("Click to add a point. Drag to move it.");
    }

    private void drawOverlay() {
        GraphicsContext graphics = overlay.getGraphicsContext2D();
        graphics.clearRect(0, 0, overlay.getWidth(), overlay.getHeight());
        if (path != null) {
            List<JuliaParameters> outline = path.outline();
            JuliaParameters first = outline.getFirst();
            graphics.beginPath();
            graphics.moveTo(JuliaExplorer.mapX(first), JuliaExplorer.mapY(first));
            for (int index = 1; index < outline.size(); index++) {
                JuliaParameters point = outline.get(index);
                graphics.lineTo(JuliaExplorer.mapX(point), JuliaExplorer.mapY(point));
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
        for (int index = 0; index < draft.size(); index++) {
            JuliaParameters point = draft.point(index);
            double left = JuliaExplorer.mapX(point) - POINT_RADIUS;
            double top = JuliaExplorer.mapY(point) - POINT_RADIUS;
            graphics.setFill(index == selected ? Color.GOLD : Color.WHITE);
            graphics.fillOval(left, top, POINT_RADIUS * 2, POINT_RADIUS * 2);
            graphics.strokeOval(left, top, POINT_RADIUS * 2, POINT_RADIUS * 2);
        }
        if (selected >= 0) drawSelectionRing(graphics, draft.point(selected));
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
        preview.setDisable(path == null);
        preview.setText(isPreviewing() ? "Stop" : "Preview");
        export.setDisable(path == null || isPreviewing());
        slowdown.setDisable(isPreviewing());
        remove.setDisable(draft.selected() < 0 || isPreviewing());
        clear.setDisable(draft.isEmpty() || isPreviewing());
    }

    private JuliaVideoTiming timing() {
        return draft.boundarySlowdown()
                ? JuliaVideoTiming.boundarySlowdown(JuliaVideoTiming.BoundaryFieldSettings.DEFAULT)
                : JuliaVideoTiming.uniform();
    }

    private void preparePreview() {
        dragging = false;
        // The live view supplies its own render size. Output settings do not affect the timeline.
        JuliaVideo video = new JuliaVideo(view.sceneSnapshot(), path, timing(), BigDecimal.valueOf(PREVIEW_SECONDS),
                PREVIEW_FPS, JuliaVideo.MIN_SIDE, JuliaVideo.MIN_SIDE, VideoRenderQuality.BASE,
                VideoFormat.GIF);
        preparation = Thread.ofVirtual().unstarted(() -> buildTimeline(video));
        view.pauseColorCycleForJuliaVideoPreview();
        updateControls();
        status.setText("Preparing preview…");
        preparation.start();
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
                status.setText("Previewing path…");
                timer.start();
            });
        } catch (InterruptedException cancelled) {
            worker.interrupt();
        } catch (RuntimeException failure) {
            Platform.runLater(() -> {
                if (preparation != worker) return;
                stop(false);
                status.setText("Could not prepare the path preview.");
            });
        }
    }

    private void advance(long now) {
        boolean ready = !view.hasPendingMainViewRender() && view.isLatencyIdle();
        int last = timeline.frameCount() - 1;
        if (submittedFrame >= 0 && submittedFrame < last) {
            // Start the clock once the first frame is ready. Advance it even while later renders
            // are busy, applying a speed change only to elapsed time since the previous pulse.
            if (lastPlaybackPulseNanos != 0) {
                elapsedTimelineNanos += (now - lastPlaybackPulseNanos) * moveSpeed.get().multiplier();
            }
            if (lastPlaybackPulseNanos != 0 || ready) lastPlaybackPulseNanos = now;
        }
        if (!ready) return;
        long frameNanos = 1_000_000_000L / timeline.video().framesPerSecond();
        if (submittedFrame == last) {
            if (lastFrameVisibleNanos == 0) lastFrameVisibleNanos = now;
            if (now - lastFrameVisibleNanos >= frameNanos) stop(true);
            return;
        }

        // Keep up with elapsed time by skipping intermediate samples and always show both endpoints.
        int frame = (int) Math.min(last, elapsedTimelineNanos / frameNanos);
        if (frame <= submittedFrame) return;
        submittedFrame = frame;
        JuliaParameters point = timeline.parameterAt(frame);
        if (!view.showsExplorerPoint(point)) view.renderExplorerPoint(point);
    }

    /** Returns whether playback sent a frame and the live view may need restoration. */
    boolean stop(boolean restore) {
        if (!isPreviewing()) return false;
        if (preparation != null) preparation.interrupt();
        preparation = null;
        timeline = null;
        timer.stop();
        boolean sentFrame = submittedFrame >= 0;
        submittedFrame = -1;
        lastPlaybackPulseNanos = lastFrameVisibleNanos = 0;
        elapsedTimelineNanos = 0;
        updateControls();
        showEditingStatus();
        if (restore && sentFrame) view.restoreAfterJuliaVideoPreview();
        return sentFrame;
    }
}
