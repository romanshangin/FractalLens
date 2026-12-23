package com.shangin.fractal.ui;

import com.shangin.fractal.export.JuliaVideoFramePreview;
import com.shangin.fractal.export.JuliaVideoGpuDraft;
import com.shangin.fractal.scene.JuliaVideo;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.geometry.Insets;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shows one frame of a video job as it goes to the encoder, one image pixel per screen pixel.
 * All state belongs to the FX thread; frames render on one background thread at a time.
 */
final class JuliaVideoFrameWindow {
    static final String TITLE = "Export Frame Preview";

    private final Window owner;
    private final Stage stage = new Stage();
    private final Label status = new Label();
    private final ImageView image = new ImageView();
    private AtomicBoolean cancelled = new AtomicBoolean(true);
    private Thread worker;

    JuliaVideoFrameWindow(Window owner) {
        this.owner = owner;
        status.setId("video-frame-status");
        status.setWrapText(true);
        status.setPadding(new Insets(0, 20, 12, 20));
        image.setId("video-frame-image");
        // Neighboring pixels must not blend, or the frame would differ from the encoder's input.
        image.setSmooth(false);
        image.setPreserveRatio(true);
        var scroll = new ScrollPane(image);
        scroll.setPannable(true);
        var root = new BorderPane(scroll);
        root.setTop(status);
        stage.initOwner(owner);
        stage.setTitle(TITLE);
        stage.setScene(new Scene(root));
        DialogAppearance.install(stage);
        stage.getScene().addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ESCAPE) return;
            event.consume();
            stage.close();
        });
        InvalidationListener scaleChanged = ignored -> fitToScreenPixels();
        stage.outputScaleXProperty().addListener(scaleChanged);
        stage.setOnHidden(event -> {
            cancelRendering();
            image.setImage(null);
        });
    }

    /** Replaces the shown frame. An earlier frame still rendering is cancelled and never appears. */
    void show(JuliaVideo video, JuliaVideoGpuDraft gpuDraft, int frame) {
        Thread previous = cancelRendering();
        var stop = new AtomicBoolean();
        cancelled = stop;
        image.setImage(null);
        String position = "Frame " + (frame + 1) + " of " + video.frameCount();
        status.setText("Rendering " + position.toLowerCase(Locale.ROOT) + "…");
        if (!stage.isShowing()) sizeFor(video);
        stage.show();
        stage.toFront();
        worker = Thread.ofPlatform().daemon(true).name("Julia video frame").start(() -> {
            int[] pixels = null;
            String failure = "The frame worker failed.";
            try {
                // Two frames at once could exceed the memory budget checked for each.
                if (previous != null) previous.join();
                pixels = JuliaVideoFramePreview.render(video, gpuDraft, frame, stop::get);
            } catch (CancellationException | InterruptedException superseded) {
                return;
            } catch (IOException | RuntimeException failed) {
                failure = failed.getLocalizedMessage();
                if (failure == null || failure.isBlank()) failure = failed.getClass().getSimpleName();
            } finally {
                int[] result = pixels;
                String error = failure;
                Thread finished = Thread.currentThread();
                Platform.runLater(() -> {
                    // A kept thread would retain the job, and with it the renderer of a closed view.
                    if (worker == finished) worker = null;
                    if (!stop.get()) finish(video, frame, position, result, error);
                });
            }
        });
    }

    private void finish(JuliaVideo video, int frame, String position, int[] pixels, String failure) {
        if (pixels == null) {
            status.setText("Could not render " + position.toLowerCase(Locale.ROOT) + ". " + failure);
            return;
        }
        var rendered = new WritableImage(video.width(), video.height());
        rendered.getPixelWriter().setPixels(0, 0, video.width(), video.height(),
                PixelFormat.getIntArgbInstance(), pixels, 0, video.width());
        image.setImage(rendered);
        fitToScreenPixels();
        String quality = switch (video.quality()) {
            case BASE -> "Standard";
            case ANTIALIASED -> "High";
            case FAST_GPU_DRAFT -> "Draft (GPU)";
        };
        status.setText(String.format(Locale.ROOT, "%s · %.3f s · %d × %d · %s · 100%%, before encoding", position,
                (double) frame / video.framesPerSecond(), video.width(), video.height(), quality));
    }

    /**
     * Stops the frame in progress, keeping a finished one.
     *
     * @return the thread still draining the cancelled render, or {@code null}
     */
    Thread cancelRendering() {
        if (worker != null && !cancelled.get()) status.setText("Frame preview cancelled.");
        cancelled.set(true);
        return worker;
    }

    void close() {
        stage.close();
    }

    private void fitToScreenPixels() {
        if (image.getImage() != null) image.setFitWidth(image.getImage().getWidth() / stage.getOutputScaleX());
    }

    private void sizeFor(JuliaVideo video) {
        var screens = Screen.getScreensForRectangle(owner.getX(), owner.getY(), owner.getWidth(), owner.getHeight());
        Screen screen = screens.isEmpty() ? Screen.getPrimary() : screens.getFirst();
        Rectangle2D bounds = screen.getVisualBounds();
        // Leaves room for the caption, title bar and scroll bars; a larger frame scrolls.
        stage.setWidth(Math.clamp(video.width() / screen.getOutputScaleX() + 20, 420, bounds.getWidth() * 0.9));
        stage.setHeight(Math.clamp(video.height() / screen.getOutputScaleY() + 110, 240, bounds.getHeight() * 0.9));
    }
}
