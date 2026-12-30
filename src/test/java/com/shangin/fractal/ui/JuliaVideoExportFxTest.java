package com.shangin.fractal.ui;

import com.shangin.fractal.export.JuliaVideoFramePreview;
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
import com.shangin.fractal.render.JuliaVideoBoundaryField;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideoJobManifest;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.JuliaVideoTimeline;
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
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
@Tag("parallel-desktop")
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
                String reason = JuliaVideoMp4Export.unavailableReason();
                if (Boolean.getBoolean("fractal.fallback.tests")) assertFalse(reason.isBlank());
                assertEquals(!reason.isEmpty(), format.getItems().get(1).isDisable());
                if (!reason.isEmpty()) {
                    assertTrue(pane.lookupAll(".dialog-hint").stream()
                            .anyMatch(node -> node instanceof Label label && label.isVisible()
                                    && reason.equals(label.getText())));
                }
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

    @ParameterizedTest
    @EnumSource(JuliaVideoPath.Playback.class)
    void reorderedGifKeepsItsFrameOrderDuringEdits(JuliaVideoPath.Playback mode) throws Exception {
        assertExportOrder(mode, false, false);
    }

    @ParameterizedTest
    @EnumSource(JuliaVideoPath.Playback.class)
    void reorderedMp4KeepsItsFrameOrderDuringEdits(JuliaVideoPath.Playback mode) throws Exception {
        assumeTrue(JuliaVideoMp4Export.unavailableReason().isEmpty());
        assertExportOrder(mode, true, false);
    }

    @ParameterizedTest
    @EnumSource(JuliaVideoPath.Playback.class)
    void mixedSegmentGif(JuliaVideoPath.Playback mode) throws Exception {
        assertExportOrder(mode, false, true);
    }

    @ParameterizedTest
    @EnumSource(JuliaVideoPath.Playback.class)
    void mixedSegmentMp4(JuliaVideoPath.Playback mode) throws Exception {
        assumeTrue(JuliaVideoMp4Export.unavailableReason().isEmpty());
        assertExportOrder(mode, true, true);
    }

    private void assertExportOrder(JuliaVideoPath.Playback mode, boolean mp4, boolean mixed) throws Exception {
        var path = mixed ? JuliaSegmentFixture.draft(mode) : new JuliaVideoPathDraft();
        if (!mixed) {
            var first = JuliaExplorer.point(55, 50);
            var middle = JuliaExplorer.point(120, 42);
            var last = JuliaExplorer.point(224, 86);
            path.add(last);
            path.add(middle);
            path.add(first);
            path.reverse();
            path.setPlayback(mode);
            path.setTiming("0.5", "24");
            assertEquals(JuliaVideoPath.of(List.of(first, middle, last), mode), path.path());
        }
        var timing = mixed ? JuliaSegmentFixture.TIMING : JuliaVideoTiming.uniform();
        assertExportOrder(path, mp4, timing);
    }

    @ParameterizedTest
    @EnumSource(JuliaStrokeFixture.class)
    void recordedStrokeGif(JuliaStrokeFixture stroke) throws Exception {
        assertExportOrder(stroke.recorded(), false, JuliaVideoTiming.uniform());
    }

    @ParameterizedTest
    @EnumSource(JuliaStrokeFixture.class)
    void recordedStrokeMp4(JuliaStrokeFixture stroke) throws Exception {
        assumeTrue(JuliaVideoMp4Export.unavailableReason().isEmpty());
        assertExportOrder(stroke.recorded(), true, JuliaVideoTiming.uniform());
    }

    private void assertExportOrder(JuliaVideoPathDraft path, boolean mp4, JuliaVideoTiming timing) throws Exception {
        var runtime = new FakeJuliaPreviewRuntime();
        var rendered = new java.util.concurrent.CopyOnWriteArrayList<JuliaParameters>();
        runtime.setOnFrame(rendered::add);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var gpu = blockingGpu(runtime, started, release, new AtomicInteger(), new AtomicInteger());
        var snapshot = new JuliaVideoExportWindow.JobSnapshot(job(timing).scene(), path.path(), timing, gpu);
        var settings = new JuliaVideoExportSettings.Draft(mp4 ? 4 : 5, 2, mp4 ? 1 : 0, 0,
                "160", "120", path.duration(), path.frameRate(), "8");
        var timeline = JuliaVideoTimeline.of(snapshot.validate(settings),
                timing.boundaryField() != null ? JuliaVideoBoundaryField.compute(timing.boundaryField(), () -> false) : null);
        var file = destination.resolve(mp4 ? "Julia.mp4" : "Julia.gif");
        try {
            fx(() -> {
                new JuliaVideoExportWindow(owner, path).start(snapshot, settings, file);
                return null;
            });
            assertTrue(started.await(10, TimeUnit.SECONDS));
            fx(() -> {
                path.reverse();
                assertEquals(snapshot.path().last(), path.path().first());
                return null;
            });
        } finally {
            release.countDown();
        }
        String saved = mp4 ? "MP4 video saved as Julia.mp4." : "GIF animation saved as Julia.gif.";
        awaitPane(dialog -> progressText(dialog).equals(saved));
        assertEquals(timeline.frameCount(), rendered.size());
        for (int index = 0; index < timeline.frameCount(); index++) {
            var point = timeline.parameterAt(index);
            assertEquals(new JuliaParameters((float) point.real(), (float) point.imaginary()), rendered.get(index),
                    "Draft FP32 request for frame " + index);
        }
    }

    @Test void progressShowsThroughputAndEtaWhileTheSecondFrameIsPending() throws Exception {
        var started = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        var gpu = blockingGpu(new FakeJuliaPreviewRuntime(), started, release, new AtomicInteger(), new AtomicInteger());
        var draft = new JuliaVideoExportSettings.Draft(5, 2, 0, 0, "32", "24", "0.1", "20", "20");
        try {
            fx(() -> {
                exportWindow(draft).start(job(JuliaVideoTiming.uniform(), gpu), draft, destination.resolve("Julia.gif"));
                return null;
            });
            assertTrue(started.await(10, TimeUnit.SECONDS));
            var pane = awaitPane(dialog -> progressText(dialog).equals("1 of 2 frames complete"));
            fx(() -> {
                var speed = (Label) pane.lookup("#video-export-speed");
                assertTrue(speed.getText().contains("frames/s · About "), speed.getText());
                assertTrue(speed.getText().endsWith(" remaining"));
                assertTrue(speed.getWidth() >= speed.prefWidth(-1) - 1);
                return null;
            });
        } finally {
            release.countDown();
        }
        var finished = awaitPane(dialog -> progressText(dialog).equals("GIF animation saved as Julia.gif."));
        assertTrue(fx(() -> ((Label) finished.lookup("#video-export-speed")).getText().endsWith("frames/s")));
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

    @Test void framePreviewShowsThePreEncodingPixelsAtOneImagePixelPerScreenPixel() throws Exception {
        var job = job(JuliaVideoTiming.uniform());
        var draft = new JuliaVideoExportSettings.Draft(5, 1, 0, 0, "48", "32", "0.5", "10", "20");
        var export = fx(() -> exportWindow(draft));
        int[] expected = JuliaVideoFramePreview.render(job.validate(draft), null, 3, () -> false);

        fx(() -> { export.previewFrame(job, 3); return null; });
        awaitFrameStatus("Frame 4 of 5 · 0.300 s · 48 × 32 · High · 100%, before encoding");
        Stage stage = fx(() -> {
            var window = frameStage();
            assertSame(owner, window.getOwner());
            assertEquals(javafx.stage.Modality.NONE, window.getModality());
            var view = (ImageView) window.getScene().lookup("#video-frame-image");
            assertFalse(view.isSmooth());
            // In physical pixels; ImageView rounds its logical bounds to float, inexact at fractional scales.
            assertEquals(48, view.getBoundsInParent().getWidth() * window.getOutputScaleX(), 1e-4);
            assertEquals(32, view.getBoundsInParent().getHeight() * window.getOutputScaleY(), 1e-4);
            assertArrayEquals(expected, pixels(view));
            return window;
        });

        fx(() -> { owner.close(); return null; });
        assertFalse(fx(stage::isShowing));
    }

    @Test void aNewerFrameReplacesOneStillRenderingInTheSameWindow() throws Exception {
        var runtime = new FakeJuliaPreviewRuntime();
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var active = new AtomicInteger();
        var mostActive = new AtomicInteger();
        var gpu = blockingGpu(runtime, started, release, active, mostActive);
        var job = job(JuliaVideoTiming.uniform(), gpu);
        var draft = new JuliaVideoExportSettings.Draft(5, 2, 0, 0, "32", "24", "0.5", "10", "20");
        var export = fx(() -> exportWindow(draft));
        int[] expected = JuliaVideoFramePreview.render(job.validate(draft),
                new JuliaVideoGpuDraft(fakeGpu(runtime), false), 4, () -> false);
        try {
            fx(() -> { export.previewFrame(job, 1); return null; });
            assertTrue(started.await(10, TimeUnit.SECONDS));
            fx(() -> {
                export.previewFrame(job, 4);
                assertNull(((ImageView) frameStage().getScene().lookup("#video-frame-image")).getImage());
                return null;
            });
        } finally {
            release.countDown();
        }
        awaitFrameStatus("Frame 5 of 5 · 0.400 s · 32 × 24 · Draft (GPU) · 100%, before encoding");
        assertArrayEquals(expected, fx(() ->
                pixels((ImageView) frameStage().getScene().lookup("#video-frame-image"))));
        assertEquals(1, mostActive.get(), "The superseded frame stops before the next one renders");
    }

    @Test void startingAnExportCancelsAFrameStillRenderingAndBlocksNewOnes() throws Exception {
        var runtime = new FakeJuliaPreviewRuntime();
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var active = new AtomicInteger();
        var mostActive = new AtomicInteger();
        var job = job(JuliaVideoTiming.uniform(), blockingGpu(runtime, started, release, active, mostActive));
        var draft = new JuliaVideoExportSettings.Draft(5, 2, 0, 0, "32", "24", "0.5", "10", "20");
        var export = fx(() -> exportWindow(draft));
        try {
            fx(() -> { export.previewFrame(job, 1); return null; });
            assertTrue(started.await(10, TimeUnit.SECONDS));
            fx(() -> {
                export.start(job, draft, destination.resolve("Julia.gif"));
                assertEquals("Frame preview cancelled.", frameStatus());
                export.previewFrame(job, 2);
                assertEquals("Frame preview cancelled.", frameStatus());
                return null;
            });
        } finally {
            release.countDown();
        }
        awaitPane(dialog -> progressText(dialog).equals("GIF animation saved as Julia.gif."));
        assertEquals(1, mostActive.get(), "The export waits for the cancelled frame");
        assertEquals("Frame preview cancelled.", fx(JuliaVideoExportFxTest::frameStatus));
    }

    @Test void aRefusedRequestStillCancelsTheFrameRenderingBeforeIt() throws Exception {
        var runtime = new FakeJuliaPreviewRuntime();
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var job = job(JuliaVideoTiming.uniform(),
                blockingGpu(runtime, started, release, new AtomicInteger(), new AtomicInteger()));
        // The draft kernel needs both parts of the constant within ±4.
        var refused = new JuliaVideoExportWindow.JobSnapshot(job.scene(), new JuliaVideoPath(
                List.of(new JuliaParameters(-0.7, 0.2), new JuliaParameters(5, 0.8))), job.timing(), job.gpu());
        var draft = new JuliaVideoExportSettings.Draft(5, 2, 0, 0, "32", "24", "0.5", "10", "20");
        var export = fx(() -> exportWindow(draft));
        try {
            fx(() -> { export.previewFrame(job, 1); return null; });
            assertTrue(started.await(10, TimeUnit.SECONDS));
            fx(() -> { export.previewFrame(refused, 1); return null; });
        } finally {
            release.countDown();
        }
        await(() -> Thread.getAllStackTraces().keySet().stream()
                .noneMatch(thread -> thread.getName().equals("Julia video frame")));
        // Runs after anything the finished worker queued.
        fx(() -> {
            assertEquals("Frame preview cancelled.", frameStatus());
            assertNull(((ImageView) frameStage().getScene().lookup("#video-frame-image")).getImage());
            return null;
        });
    }

    @Test void aFrameTheExportCannotRenderReportsTheReason() throws Exception {
        var runtime = new FakeJuliaPreviewRuntime();
        runtime.setEmptyResult(true);
        var job = job(JuliaVideoTiming.uniform(), fakeGpu(runtime));
        var draft = new JuliaVideoExportSettings.Draft(5, 2, 0, 0, "32", "24", "0.5", "10", "20");
        fx(() -> { exportWindow(draft).previewFrame(job, 0); return null; });
        await(() -> fx(() -> frameStatus().startsWith("Could not render frame 1 of 5. The GPU became unavailable")));
    }

    /** An export window whose last accepted settings are {@code draft}. */
    private JuliaVideoExportWindow exportWindow(JuliaVideoExportSettings.Draft draft) {
        var window = new JuliaVideoExportWindow(owner, new JuliaVideoPathDraft());
        window.accept(draft);
        return window;
    }

    /** Holds renders from the countdown reaching zero until {@code release} and records how many run at once. */
    private static JuliaVideoGpuDraft.Gpu blockingGpu(FakeJuliaPreviewRuntime runtime, CountDownLatch started,
                                                     CountDownLatch release, AtomicInteger active,
                                                     AtomicInteger mostActive) {
        var delegate = fakeGpu(runtime);
        return new JuliaVideoGpuDraft.Gpu() {
            @Override public boolean isAvailableSnapshot() { return delegate.isAvailableSnapshot(); }
            @Override public GpuCapabilityReport capabilityReport() { return delegate.capabilityReport(); }
            @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request)
                    throws InterruptedException {
                mostActive.accumulateAndGet(active.incrementAndGet(), Math::max);
                started.countDown();
                try {
                    if (started.getCount() == 0) release.await();
                    return delegate.render(request);
                } finally {
                    active.decrementAndGet();
                }
            }
        };
    }

    static Stage frameStage() {
        return Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                .filter(stage -> stage.getTitle() != null && stage.getTitle().equals(JuliaVideoFrameWindow.TITLE))
                .findFirst().orElseThrow();
    }

    static String frameStatus() {
        return ((Label) frameStage().getScene().lookup("#video-frame-status")).getText();
    }

    private static void awaitFrameStatus(String text) throws Exception {
        await(() -> fx(() -> frameStatus().equals(text)));
    }

    static int[] pixels(ImageView view) {
        var shown = view.getImage();
        int width = (int) shown.getWidth();
        int[] result = new int[width * (int) shown.getHeight()];
        shown.getPixelReader().getPixels(0, 0, width, (int) shown.getHeight(),
                javafx.scene.image.PixelFormat.getIntArgbInstance(), result, 0, width);
        return result;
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
    static JuliaVideoJobManifest gifManifest(Path file) throws IOException {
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
