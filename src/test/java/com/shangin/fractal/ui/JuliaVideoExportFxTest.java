package com.shangin.fractal.ui;

import com.shangin.fractal.export.JuliaVideoGpuDraft;
import com.shangin.fractal.export.JuliaVideoMp4Export;
import com.shangin.fractal.gpu.FakeJuliaPreviewRuntime;
import com.shangin.fractal.gpu.GpuCapabilityReport;
import com.shangin.fractal.gpu.GpuJuliaPreviewRequest;
import com.shangin.fractal.gpu.GpuJuliaPreviewResult;
import com.shangin.fractal.gpu.GpuNumericCapability;
import com.shangin.fractal.gpu.JuliaBrightPointFilter;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideoJobManifest;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.VideoRenderQuality;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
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
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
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

    @Test void framingFollowsCustomSampleSpansAndClosesWithSettings() throws Exception {
        fx(() -> {
            var guide = new JuliaVideoFraming(() -> 601, () -> 401);
            var root = (StackPane) owner.getScene().getRoot();
            root.getChildren().add(guide);
            var dialog = JuliaVideoExportWindow.settingsDialog(owner, job(JuliaVideoTiming.uniform()),
                    new JuliaVideoExportSettings.Form(JuliaVideoExportSettings.Draft.GIF),
                    JuliaVideoExportSettings.HINT, guide);
            dialog.show();
            try {
                var pane = dialog.getDialogPane();
                ((MenuButton) pane.lookup("#video-size")).getItems().getLast().fire();
                var width = (TextField) pane.lookup("#video-width");
                var height = (TextField) pane.lookup("#video-height");
                width.clear();
                assertFalse(guide.isVisible());
                height.setText("21");
                width.setText("31");
                assertTrue(guide.isVisible());
                var snapshot = new javafx.scene.SnapshotParameters();
                snapshot.setFill(javafx.scene.paint.Color.TRANSPARENT);
                root.layout();
                assertEquals(0, guide.snapshot(snapshot, null).getPixelReader().getColor(5, 50).getOpacity());
                width.setText("16");
                // 15/20 spans exactly half of 600/400. The outer quarters are shaded.
                var pixels = guide.snapshot(snapshot, null).getPixelReader();
                int edge = (int) (guide.getWidth() / 4);
                assertTrue(pixels.getColor(edge - 2, 50).getOpacity() > 0.5);
                assertEquals(0, pixels.getColor(edge + 2, 50).getOpacity());
                assertTrue(pixels.getColor(3 * edge + 2, 50).getOpacity() > 0.5);
                width.setText("61");
                assertEquals(0, guide.snapshot(snapshot, null).getPixelReader().getColor(5, 50).getOpacity());
                ((Button) pane.lookupButton(ButtonType.CANCEL)).fire();
                assertFalse(guide.isVisible());
            } finally {
                dialog.close();
            }
            return null;
        });
    }

    @Test void fallbackKeepsInvalidDraftsAndUpdatesRoundedDuration() throws Exception {
        fx(() -> {
            var dialog = JuliaVideoExportWindow.settingsDialog(owner, job(JuliaVideoTiming.uniform()),
                    new JuliaVideoExportSettings.Form(JuliaVideoExportSettings.Draft.GIF), JuliaVideoExportSettings.HINT);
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
                assertSame(duration, pane.getScene().getFocusOwner());
                assertEquals("0", duration.getSelectedText());
                assertTrue(error.getText().contains("duration"));
                duration.setText("1.05");
                var fps = (TextField) pane.lookup("#video-fps");
                assertTrue(fps.isDisabled());
                ((MenuButton) pane.lookup("#video-rate")).getItems().getLast().fire();
                fps.setText("60");
                submit.fire();
                assertTrue(dialog.isShowing());
                assertSame(fps, pane.getScene().getFocusOwner());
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

    @Test void fastGpuDraftIsOfferedWithAGpuAndExportsLabeledFrames() throws Exception {
        var runtime = new FakeJuliaPreviewRuntime();
        var job = job(JuliaVideoTiming.uniform(), fakeGpu(runtime));
        JuliaVideoExportSettings.Draft accepted = fx(() -> {
            var dialog = JuliaVideoExportWindow.settingsDialog(owner, job,
                    new JuliaVideoExportSettings.Form(JuliaVideoExportSettings.Draft.GIF), JuliaVideoExportSettings.HINT);
            dialog.show();
            try {
                var pane = dialog.getDialogPane();
                var quality = (MenuButton) pane.lookup("#video-quality");
                var brightPoints = (MenuButton) pane.lookup("#video-bright-points");
                var summary = (Label) pane.lookup("#video-export-estimate");
                assertEquals(3, quality.getItems().size());
                assertTrue(quality.getItems().stream().noneMatch(MenuItem::isDisable));
                assertTrue(brightPoints.isDisabled());
                quality.getItems().get(2).fire();
                assertEquals("Draft (GPU)", quality.getText());
                assertFalse(brightPoints.isDisabled());
                assertTrue(summary.getText().endsWith("· Approximate GPU draft"), summary.getText());
                brightPoints.getItems().get(1).fire();
                ((MenuButton) pane.lookup("#video-size")).getItems().getLast().fire();
                ((TextField) pane.lookup("#video-width")).setText("32");
                ((TextField) pane.lookup("#video-height")).setText("24");
                ((TextField) pane.lookup("#video-duration")).setText("0.1");
                ((TextField) pane.lookup("#video-fps")).setText("20");
                ((Button) pane.lookupButton(pane.getButtonTypes().getLast())).fire();
                assertFalse(dialog.isShowing());
                return dialog.getResult();
            } finally {
                dialog.close();
            }
        });
        assertTrue(accepted.fastGpuDraft());
        assertEquals(1, accepted.brightPoints());

        fx(() -> {
            new JuliaVideoExportWindow(owner, new JuliaVideoPathDraft()).start(job, accepted, destination.resolve("Julia draft.gif"));
            return null;
        });
        awaitPane(dialog -> progressText(dialog).equals("GIF animation saved as Julia draft.gif."));
        var manifest = gifManifest(destination.resolve("Julia draft.gif"));
        assertEquals(VideoRenderQuality.FAST_GPU_DRAFT, manifest.video().quality());
        assertEquals(JuliaBrightPointFilter.ALGORITHM, manifest.gpuDraft().brightPointFilter());
        assertEquals(2, runtime.rendered());
        assertTrue(runtime.lastFilterBrightPoints());
    }

    @Test void reopeningRestoresBothFormatsAndIgnoresHiddenCustomFields() throws Exception {
        assumeTrue(JuliaVideoMp4Export.unavailableReason().isEmpty());
        fx(() -> {
            var gif = new JuliaVideoExportSettings.Draft(2, 1, 0, 0, "bad", "bad", "2", "17", "20");
            var mp4 = new JuliaVideoExportSettings.Draft(0, 0, 1, 1, "bad", "bad", "3", "60", "8");
            var form = new JuliaVideoExportSettings.Form(gif).accepted(mp4);
            var job = job(JuliaVideoTiming.uniform());
            var dialog = JuliaVideoExportWindow.settingsDialog(owner, job, form, JuliaVideoExportSettings.HINT);
            dialog.show();
            try {
                var pane = dialog.getDialogPane();
                var format = (MenuButton) pane.lookup("#video-format");
                assertEquals("MP4", format.getText());
                assertEquals("720p (1280 × 720)", ((MenuButton) pane.lookup("#video-mp4-size")).getText());
                assertEquals("60", ((MenuButton) pane.lookup("#video-mp4-rate")).getText());
                assertEquals("Standard", ((MenuButton) pane.lookup("#video-mp4-quality")).getText());
                var summary = (Label) pane.lookup("#video-export-estimate");
                assertTrue(summary.getText().contains("180 frames"));
                format.getItems().getFirst().fire();
                assertEquals("800 × 450", ((MenuButton) pane.lookup("#video-size")).getText());
                assertEquals("High", ((MenuButton) pane.lookup("#video-quality")).getText());
                assertEquals("Custom", ((MenuButton) pane.lookup("#video-rate")).getText());
                var fps = (TextField) pane.lookup("#video-fps");
                assertFalse(fps.isDisabled());
                assertEquals("17", fps.getText());
                assertTrue(summary.getText().contains("51 frames"));
                fps.setText("bad");
                ((MenuButton) pane.lookup("#video-rate")).getItems().get(2).fire();
                assertTrue(fps.isDisabled());
                format.getItems().get(1).fire();
                assertTrue(summary.getText().contains("180 frames"));
                format.getItems().getFirst().fire();
                ((Button) pane.lookupButton(pane.getButtonTypes().getLast())).fire();
                var video = job.validate(dialog.getResult());
                assertEquals(800, video.width());
                assertEquals(450, video.height());
                assertEquals(60, video.frameCount());
                assertEquals(VideoRenderQuality.ANTIALIASED, video.quality());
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
                    new JuliaVideoExportSettings.Form(JuliaVideoExportSettings.Draft.GIF), JuliaVideoExportSettings.HINT);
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
                var advanced = (javafx.scene.control.CheckBox) pane.lookup("#video-advanced");
                assertTrue(advanced.isVisible());
                assertTrue(codec.isDisabled());
                assertEquals("30", ((MenuButton) pane.lookup("#video-mp4-rate")).getText());
                assertEquals("20", bitrate.getText());
                advanced.fire();
                assertFalse(codec.isDisabled());
                assertFalse(bitrate.isDisabled());
                codec.getItems().get(1).fire();
                bitrate.setText("0");
                advanced.fire();
                format.getItems().getFirst().fire();
                assertFalse(advanced.isVisible());
                assertEquals("20", ((MenuButton) pane.lookup("#video-rate")).getText());
                assertTrue(((Label) pane.lookup("#video-export-estimate")).getText().contains("100 frames"));
                format.getItems().get(1).fire();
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
            new JuliaVideoExportWindow(owner, new JuliaVideoPathDraft()).start(job(JuliaVideoTiming.uniform()), shortDraft(),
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
            new JuliaVideoExportWindow(owner, new JuliaVideoPathDraft()).start(job(JuliaVideoTiming.uniform()), draft, output);
            return null;
        });
        awaitPane(dialog -> progressText(dialog).equals("MP4 video saved as Julia.mp4."));
        assertTrue(Files.size(output) > 0);
    }

    @Test void cancelClosesProgressAndLeavesTheOwnerOpen() throws Exception {
        var timing = JuliaVideoTiming.boundarySlowdown(JuliaVideoTiming.BoundaryFieldSettings.DEFAULT);
        var draft = new JuliaVideoExportSettings.Draft(5, 0, 0, 0, "320", "240", "5", "30", "20");
        Path output = Files.writeString(destination.resolve("Julia.gif"), "earlier");
        Window progress = fx(() -> {
            new JuliaVideoExportWindow(owner, new JuliaVideoPathDraft()).start(job(timing), draft, output);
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
            new JuliaVideoExportWindow(owner, new JuliaVideoPathDraft()).start(job(JuliaVideoTiming.uniform()), draft, folder);
            return null;
        });
        if (fx(MacParameterSheet::isAvailable)) {
            await(() -> fx(() -> MacParameterSheet.hasOpenSheet(owner)));
            fx(() -> {
                var sheet = assertInstanceOf(MacJuliaVideoSheet.class, AppKitParameterProbe.activeSheet(owner));
                assertEquals("0.1", AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, 0)));
                assertEquals("32", AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, 1)));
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
        return new JuliaVideoExportSettings.Draft(5, 0, 0, 0, "32", "24", "0.1", "20", "20");
    }

    static JuliaVideoExportWindow.JobSnapshot job(JuliaVideoTiming timing) {
        return job(timing, JuliaVideoGpuDraft.Gpu.UNAVAILABLE);
    }

    static JuliaVideoExportWindow.JobSnapshot job(JuliaVideoTiming timing, JuliaVideoGpuDraft.Gpu gpu) {
        var scene = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE);
        var path = new JuliaVideoPath(List.of(new JuliaParameters(-0.7, 0.2), new JuliaParameters(-0.1, 0.8)));
        return new JuliaVideoExportWindow.JobSnapshot(scene, path, timing, gpu);
    }

    /** A GPU backed by the hardware-independent fake runtime. */
    static JuliaVideoGpuDraft.Gpu fakeGpu(FakeJuliaPreviewRuntime runtime) {
        return new JuliaVideoGpuDraft.Gpu() {
            @Override public boolean isAvailableSnapshot() {
                return runtime.isUsableSnapshotFor(GpuNumericCapability.FLOAT32);
            }
            @Override public GpuCapabilityReport capabilityReport() { return runtime.capabilityReport(); }
            @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request)
                    throws InterruptedException {
                return runtime.renderJuliaPreview(request);
            }
        };
    }

    /** The job manifest stored in a GIF's first comment extension. */
    private static JuliaVideoJobManifest gifManifest(Path file) throws IOException {
        try (var input = ImageIO.createImageInputStream(file.toFile())) {
            var reader = ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(input);
                var tree = (org.w3c.dom.Element) reader.getImageMetadata(0).getAsTree("javax_imageio_gif_image_1.0");
                var comment = (org.w3c.dom.Element) tree.getElementsByTagName("CommentExtension").item(0);
                return JuliaVideoJobManifest.read(new String(comment.getAttribute("value")
                        .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1), java.nio.charset.StandardCharsets.UTF_8));
            } finally {
                reader.dispose();
            }
        }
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
