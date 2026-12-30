package com.shangin.fractal.ui;

import com.shangin.fractal.export.JuliaVideoGpuDraft;
import com.shangin.fractal.export.JuliaVideoMp4Export;
import com.shangin.fractal.gpu.FakeJuliaPreviewRuntime;
import com.shangin.fractal.gpu.GpuCapabilityReport;
import com.shangin.fractal.gpu.GpuJuliaPreviewRequest;
import com.shangin.fractal.gpu.GpuJuliaPreviewResult;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Draft;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Form;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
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
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** UX-16 acceptance: displayed estimates, live progress and recovery from a really full volume. */
@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
@Tag("parallel-desktop")
class JuliaExportEstimateFxTest {
    private static final long FILE_ALLOWANCE = 2 * 1024 * 1024;
    private static final Pattern FRAMES = Pattern.compile("(\\d+) of (\\d+) frames complete");
    private static final Pattern SPEED = Pattern.compile(
            "Average: ([0-9.]+) frames/s(?: · About (?:(\\d+) m (\\d+) s|(<1 s)) remaining)?");

    /** Control IDs without their prefix, in form order. */
    static final List<String> CHOICES = List.of("format", "size", "rate", "quality", "bright-points",
            "mp4-size", "mp4-rate", "mp4-quality", "mp4-bright-points", "codec");
    static final List<String> TEXTS = List.of("duration", "width", "height", "fps",
            "mp4-width", "mp4-height", "mp4-fps", "bitrate");

    @TempDir Path temporary;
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
        fx(() -> { FractalDialogs.close(owner); owner.close(); return null; });
    }

    /** The settings controls by their position among choices and text fields. */
    private interface Controls {
        void choose(int choice, int item) throws Exception;
        void type(int text, String value) throws Exception;
        String estimate() throws Exception;
    }

    @Test void javaFxEstimateFollowsEverySetting() throws Exception {
        fx(() -> {
            var dialog = JuliaVideoExportWindow.settingsDialog(owner,
                    JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform()), new Form(Draft.GIF), "");
            dialog.show();
            try {
                var pane = dialog.getDialogPane();
                assertEstimates(new Controls() {
                    @Override public void choose(int choice, int item) {
                        ((MenuButton) pane.lookup("#video-" + CHOICES.get(choice))).getItems().get(item).fire();
                    }
                    @Override public void type(int text, String value) {
                        ((TextField) pane.lookup("#video-" + TEXTS.get(text))).setText(value);
                    }
                    @Override public String estimate() {
                        return ((Label) pane.lookup("#video-export-estimate")).getText();
                    }
                });
            } finally {
                dialog.close();
            }
            return null;
        });
    }

    @Test void nativeEstimateFollowsEverySetting() throws Exception {
        boolean available = fx(MacParameterSheet::isAvailable);
        assumeTrue(available);
        fx(() -> {
            var sheet = MacJuliaVideoSheet.show(owner, JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform()),
                    new Form(Draft.GIF), "", null, ignored -> {});
            try {
                assertEstimates(new Controls() {
                    @Override public void choose(int choice, int item) throws Exception {
                        AppKitParameterProbe.select(AppKitParameterProbe.choice(sheet, choice), item);
                        AppKitParameterProbe.action(sheet, "choiceChanged");
                    }
                    @Override public void type(int text, String value) throws Exception {
                        AppKitParameterProbe.setText(AppKitParameterProbe.textField(sheet, text), value);
                        AppKitParameterProbe.action(sheet, "choiceChanged");
                    }
                    @Override public String estimate() throws Exception {
                        return AppKitParameterProbe.text(sheet, "estimate");
                    }
                });
            } finally {
                sheet.close();
            }
            return null;
        });
    }

    private static void assertEstimates(Controls controls) throws Exception {
        assertEquals(gifSummary(100, "5.00", 640, 360), controls.estimate());
        controls.type(0, "8");
        assertEquals(gifSummary(160, "8.00", 640, 360), controls.estimate());
        controls.choose(2, 5);
        assertEquals(gifSummary(240, "8.00", 640, 360), controls.estimate());
        controls.choose(1, 4);
        assertEquals(gifSummary(240, "8.00", 1280, 720), controls.estimate());
        controls.choose(1, 5);
        controls.type(1, "333");
        controls.type(2, "217");
        assertEquals(gifSummary(240, "8.00", 333, 217), controls.estimate());

        if (!JuliaVideoMp4Export.unavailableReason().isEmpty()) return;
        controls.choose(0, 1);
        // The duration is shared with GIF. The MP4 defaults are 1080p, 30 fps and 20 Mbps.
        assertEquals(mp4Summary(240, 30, 20), controls.estimate());
        controls.type(0, "12");
        assertEquals(mp4Summary(360, 30, 20), controls.estimate());
        controls.choose(6, 4);
        assertEquals(mp4Summary(720, 60, 20), controls.estimate());
        controls.type(7, "65");
        assertEquals(mp4Summary(720, 60, 65), controls.estimate());
        // The target bitrate sets MP4 storage, so the resolution must not change it.
        controls.choose(5, 3);
        assertEquals(mp4Summary(720, 60, 65), controls.estimate());
    }

    // The documented bounds, written out independently of the production arithmetic.
    private static long gifFrameBytes(int width, int height) {
        long data = (long) Math.ceil(width * height * 12 / 8.0);
        return data + (long) Math.ceil(data / 255.0) + 1024;
    }

    private static String gifSummary(int frames, String seconds, int width, int height) {
        return summary(frames, seconds, "Up to", frames * gifFrameBytes(width, height) + FILE_ALLOWANCE, "GIF");
    }

    private static long mp4Bytes(int frames, int fps, int megabits) {
        return (long) Math.ceil(frames / (double) fps * megabits * 1e6 / 8) + FILE_ALLOWANCE;
    }

    private static String mp4Summary(int frames, int fps, int megabits) {
        return summary(frames, String.format(Locale.ROOT, "%.3f", frames / (double) fps), "About",
                mp4Bytes(frames, fps, megabits), "MP4");
    }

    private static String summary(int frames, String seconds, String bound, long bytes, String format) {
        double mebibytes = bytes / 1048576.0;
        return frames + " frames · " + seconds + " seconds · " + bound + " " + (mebibytes >= 1024
                ? String.format(Locale.ROOT, "%.2f GiB", mebibytes / 1024)
                : String.format(Locale.ROOT, "%.2f MiB", mebibytes)) + " for " + format;
    }

    private record Shown(long nanos, int completed, double rate, double remainingSeconds) {
        /** Seconds by which the two-decimal speed can misstate the time of {@code count} frames. */
        double speedError(int count) { return count / (rate - 0.005) - count / rate; }
        double elapsedError() { return speedError(completed); }
    }

    /** Records what the progress window shows after each refresh. FX thread only. */
    private static final class ProgressLog {
        final List<Shown> frames = new ArrayList<>();
        final List<String> statuses = new ArrayList<>();
        final List<String> malformed = new ArrayList<>();
        final DialogPane pane;
        String finalizingSpeed;

        ProgressLog(DialogPane pane) {
            this.pane = pane;
            label("status").textProperty().addListener((observable, old, text) -> {
                statuses.add(text);
                if (text.equals("Finalizing MP4…")) finalizingSpeed = speed();
                Matcher count = FRAMES.matcher(text);
                if (!count.matches()) return;
                Matcher speed = SPEED.matcher(speed());
                if (!speed.matches()) {
                    // An assertion here would only reach the FX thread's exception handler.
                    malformed.add(speed());
                    return;
                }
                double remaining = speed.group(2) != null
                        ? Integer.parseInt(speed.group(2)) * 60 + Integer.parseInt(speed.group(3)) : 0;
                frames.add(new Shown(System.nanoTime(), Integer.parseInt(count.group(1)),
                        Double.parseDouble(speed.group(1)), remaining));
            });
        }

        private Label label(String name) {
            return (Label) pane.lookup(name.equals("status") ? "#video-export-progress-status" : "#video-export-speed");
        }

        String status() { return label("status").getText(); }
        String speed() { return label("speed").getText(); }
        double bar() { return ((ProgressBar) pane.lookup("#video-export-progress-bar")).getProgress(); }
    }

    /** A CPU export that takes several seconds on a desktop. */
    private static Draft longDraft(boolean mp4) {
        return mp4 ? new Draft(0, 0, 1, 0, "1280", "720", "10", "30", "8")
                : new Draft(1, 0, 0, 0, "640", "360", "10", "30", "20");
    }

    private ProgressLog start(JuliaVideoExportWindow window, JuliaVideoExportWindow.JobSnapshot job, Draft draft,
                              Path file) throws Exception {
        return fx(() -> {
            window.start(job, draft, file);
            return new ProgressLog(progressPane());
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void progressMatchesElapsedTimeThroughSuccess(boolean mp4) throws Exception {
        assumeEncoder(mp4);
        Path file = temporary.resolve(mp4 ? "Julia.mp4" : "Julia.gif");
        var draft = longDraft(mp4);
        var job = JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform());
        var log = start(new JuliaVideoExportWindow(owner, new JuliaVideoPathDraft()), job, draft, file);
        String saved = (mp4 ? "MP4 video saved as " : "GIF animation saved as ") + file.getFileName() + ".";
        await(() -> fx(() -> log.status().equals(saved)), 180);
        long finished = System.nanoTime();

        fx(() -> {
            var shown = log.frames;
            assertEquals(List.of(), log.malformed);
            assertTrue(shown.size() >= 10, "Only " + shown.size() + " updates were shown");
            for (int i = 1; i < shown.size(); i++) {
                assertTrue(shown.get(i).completed() > shown.get(i - 1).completed(), "Completed frames must grow");
            }
            // Count / average speed is the elapsed time behind each update. Compare its growth with the wall
            // clock: an update waits at most one 150 ms refresh, plus FX scheduling and rounding.
            var first = shown.getFirst();
            for (var update : shown) {
                double wall = (update.nanos() - first.nanos()) / 1e9;
                double implied = update.completed() / update.rate() - first.completed() / first.rate();
                assertEquals(wall, implied, 0.5 + first.elapsedError() + update.elapsedError(), update::toString);
                // The label truncates to whole seconds.
                double expected = (300 - update.completed()) / update.rate();
                assertEquals(expected, update.remainingSeconds(), 1.1 + update.speedError(300 - update.completed()),
                        update::toString);
            }
            if (mp4) {
                assertEquals(List.of("Finalizing MP4…", saved),
                        log.statuses.subList(log.statuses.size() - 2, log.statuses.size()));
            }
            if (mp4) assertEquals(log.finalizingSpeed, log.speed(), "Finalization must not change the average");
            assertEquals(1, log.bar());
            assertTrue(log.speed().matches("Average: [0-9.]+ frames/s"), log.speed());
            assertEquals("Close", ((Button) log.pane.lookupButton(ButtonType.CANCEL)).getText());

            var middle = shown.stream().filter(update -> update.completed() >= 150).findFirst().orElseThrow();
            double left = (finished - middle.nanos()) / 1e9;
            // Frame cost varies along the path, so only a misleading estimate fails.
            assertTrue(middle.remainingSeconds() < 2 * left + 1 && left < 2 * middle.remainingSeconds() + 2,
                    middle + " preceded " + left + " s");
            System.out.printf(Locale.ROOT, "%s: %d updates, %s, %.0f s shown and %.2f s actual at frame %d, "
                            + "%,d of %,d estimated bytes%n", mp4 ? "MP4" : "GIF", shown.size(), log.speed(),
                    middle.remainingSeconds(), left, middle.completed(), Files.size(file),
                    mp4 ? mp4Bytes(300, 30, 8) : 300 * gifFrameBytes(640, 360) + FILE_ALLOWANCE);
            return null;
        });
        if (!mp4) {
            assertEquals(300, gifFrames(file));
            assertTrue(Files.size(file) <= 300 * gifFrameBytes(640, 360) + FILE_ALLOWANCE);
        }
        assertOnly(temporary, file);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void speedExcludesPreparationAndFinalization(boolean mp4) throws Exception {
        assumeEncoder(mp4);
        Path file = temporary.resolve(mp4 ? "Julia.mp4" : "Julia.gif");
        var draft = mp4 ? new Draft(4, 2, 1, 0, "160", "120", "2", "20", "8")
                : new Draft(5, 2, 0, 0, "160", "120", "2", "20", "20");
        var firstRender = new AtomicLong();
        var gpu = new GatedGpu(Integer.MAX_VALUE) {
            @Override public GpuCapabilityReport capabilityReport() {
                // The export worker reads the device while preparing the job.
                if (!Platform.isFxApplicationThread()) pause(2000);
                return super.capabilityReport();
            }
            @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request)
                    throws InterruptedException {
                firstRender.compareAndSet(0, System.nanoTime());
                pause(50);
                return super.render(request);
            }
        };
        long submitted = System.nanoTime();
        var log = start(new JuliaVideoExportWindow(owner, new JuliaVideoPathDraft()), job(gpu), draft, file);
        await(() -> fx(() -> log.status().endsWith(" saved as " + file.getFileName() + ".")), 30);

        fx(() -> {
            assertEquals(List.of(), log.malformed);
            assertTrue(firstRender.get() - submitted >= 2_000_000_000L, "Preparation must be long enough to notice");
            assertTrue(log.frames.size() >= 5, log.frames::toString);
            for (var update : log.frames) {
                double rendering = (update.nanos() - firstRender.get()) / 1e9;
                assertEquals(rendering, update.completed() / update.rate(), 0.5 + update.elapsedError(),
                        update::toString);
            }
            if (mp4) assertEquals(log.finalizingSpeed, log.speed(), "Finalization must not change the average");
            return null;
        });
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void cancellingALongerExportClearsItsEstimateAndKeepsTheFile(boolean mp4) throws Exception {
        assumeEncoder(mp4);
        Path file = Files.writeString(temporary.resolve(mp4 ? "Julia.mp4" : "Julia.gif"), "earlier");
        var log = start(new JuliaVideoExportWindow(owner, new JuliaVideoPathDraft()),
                JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform()), longDraft(mp4), file);
        await(() -> fx(() -> !log.frames.isEmpty() && log.frames.getLast().completed() >= 30), 60);
        Window window = fx(() -> {
            var shown = log.pane.getScene().getWindow();
            ((Button) log.pane.lookupButton(ButtonType.CANCEL)).fire();
            assertEquals("Cancelling…", log.status());
            assertEquals("", log.speed());
            return shown;
        });
        await(() -> fx(() -> !window.isShowing()), 20);
        assertEquals("Cancelling…", fx(log::status), "No later progress replaces the cancellation");
        assertEquals("earlier", Files.readString(file));
        assertOnly(temporary, file);
        assertFalse(fx(() -> MacParameterSheet.hasOpenSheet(owner)), "Cancellation is not an error");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @EnabledOnOs(OS.MAC)
    void aFullVolumeIsRefusedBeforeRendering(boolean mp4) throws Exception {
        assumeEncoder(mp4);
        try (var volume = new SmallVolume(temporary)) {
            var file = Files.writeString(volume.resolve(mp4 ? "Julia.mp4" : "Julia.gif"), "earlier");
            var draft = spaceDraft(mp4);
            long estimate = spaceEstimate(mp4, FRAMES_PER_JOB);
            volume.leave(estimate - 100_000);
            var gpu = new GatedGpu(Integer.MAX_VALUE);
            var window = new JuliaVideoExportWindow(owner, new JuliaVideoPathDraft());
            start(window, job(gpu), draft, file);

            assertSettingsReopened(draft, file);
            assertEquals(0, gpu.renders.get(), "No frame may render");
            assertEquals("earlier", Files.readString(file));
            assertNoStaging(file.getParent());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @EnabledOnOs(OS.MAC)
    void spaceLostDuringExportKeepsTheFileAndAllowsARetry(boolean mp4) throws Exception {
        assumeEncoder(mp4);
        try (var volume = new SmallVolume(temporary)) {
            var file = Files.writeString(volume.resolve(mp4 ? "Julia.mp4" : "Julia.gif"), "earlier");
            var draft = spaceDraft(mp4);
            var gpu = new GatedGpu(3);
            var window = new JuliaVideoExportWindow(owner, new JuliaVideoPathDraft());
            try {
                var log = start(window, job(gpu), draft, file);
                await(() -> fx(() -> log.status().equals("3 of 10 frames complete")), 20);
                volume.leave(spaceEstimate(mp4, 7) - 100_000);
            } finally {
                gpu.release.countDown();
            }
            var reopened = assertSettingsReopened(draft, file);
            assertEquals("earlier", Files.readString(file));
            assertNoStaging(file.getParent());

            volume.freeUp();
            int before = gpu.renders.get();
            var retry = start(window, job(gpu), reopened, file);
            await(() -> fx(() -> retry.status().endsWith(" saved as " + file.getFileName() + ".")), 30);
            assertEquals(FRAMES_PER_JOB, gpu.renders.get() - before, "The retry starts from the first frame");
            if (!mp4) assertEquals(FRAMES_PER_JOB, gifFrames(file));
            assertTrue(Files.size(file) > "earlier".length());
            assertNoStaging(file.getParent());
        }
    }

    @Test
    @EnabledOnOs(OS.MAC)
    void gifFinishesWithRoomOnlyForTheRemainingFrames() throws Exception {
        try (var volume = new SmallVolume(temporary)) {
            var file = volume.resolve("Julia.gif");
            var gpu = new GatedGpu(5);
            ProgressLog log;
            try {
                log = start(new JuliaVideoExportWindow(owner, new JuliaVideoPathDraft()), job(gpu),
                        spaceDraft(false), file);
                await(() -> fx(() -> log.status().equals("5 of 10 frames complete")), 20);
                long written = stagedBytes(file.getParent());
                long remaining = spaceEstimate(false, 5);
                volume.leave(remaining + 200_000);
                long usable = volume.usable();
                assertTrue(usable >= remaining, usable + " < " + remaining);
                assertTrue(usable < spaceEstimate(false, FRAMES_PER_JOB) - written,
                        "The initial estimate minus the bytes written must not fit");
            } finally {
                gpu.release.countDown();
            }
            await(() -> fx(() -> log.status().equals("GIF animation saved as Julia.gif.")), 20);
            assertEquals(FRAMES_PER_JOB, gifFrames(file));
            assertNoStaging(file.getParent());
        }
    }

    private static final int FRAMES_PER_JOB = 10;

    /** Ten draft frames of one second, so a test double can hold the export between frames. */
    private static Draft spaceDraft(boolean mp4) {
        // Every choice differs from the defaults, so a lost one is visible in the reopened settings.
        return mp4 ? new Draft(4, 2, 1, 1, "640", "480", "1", "10", "100", 1)
                : new Draft(5, 2, 0, 0, "640", "480", "1", "10", "20", 1);
    }

    private static long spaceEstimate(boolean mp4, int frames) {
        return mp4 ? mp4Bytes(frames, 10, 100) : frames * gifFrameBytes(640, 480) + FILE_ALLOWANCE;
    }

    private static JuliaVideoExportWindow.JobSnapshot job(GatedGpu gpu) {
        return JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform(), gpu);
    }

    /** Counts frames and holds the one at index {@code held} until released. */
    private static class GatedGpu implements JuliaVideoGpuDraft.Gpu {
        final AtomicInteger renders = new AtomicInteger();
        final CountDownLatch release = new CountDownLatch(1);
        private final JuliaVideoGpuDraft.Gpu delegate = JuliaVideoExportFxTest.fakeGpu(new FakeJuliaPreviewRuntime());
        private final int held;

        GatedGpu(int held) { this.held = held; }

        @Override public boolean isAvailableSnapshot() { return delegate.isAvailableSnapshot(); }
        @Override public GpuCapabilityReport capabilityReport() { return delegate.capabilityReport(); }
        @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request)
                throws InterruptedException {
            if (renders.getAndIncrement() == held) release.await();
            return delegate.render(request);
        }
    }

    /** Checks the message and every setting of the reopened form, dismisses it and returns its draft. */
    private Draft assertSettingsReopened(Draft submitted, Path file) throws Exception {
        String error = "Could not export to " + file + ".\nNot enough free space for the estimated export. "
                + "Free up space or choose another destination.";
        var selected = new ArrayList<Integer>();
        var texts = new ArrayList<String>();
        if (fx(MacParameterSheet::isAvailable)) {
            await(() -> fx(() -> MacParameterSheet.hasOpenSheet(owner)), 20);
            fx(() -> {
                var sheet = assertInstanceOf(MacJuliaVideoSheet.class, AppKitParameterProbe.activeSheet(owner));
                var labels = AppKitParameterProbe.labelTexts(sheet, false);
                assertTrue(labels.stream().anyMatch(text -> text.startsWith(error)), labels::toString);
                for (int i = 0; i < CHOICES.size(); i++) {
                    selected.add(AppKitParameterProbe.selectedIndex(AppKitParameterProbe.choice(sheet, i)));
                }
                for (int i = 0; i < TEXTS.size(); i++) {
                    texts.add(AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, i)));
                }
                AppKitParameterProbe.action(sheet, "cancel");
                return null;
            });
            await(() -> fx(() -> !MacParameterSheet.hasOpenSheet(owner)), 20);
        } else {
            await(() -> fx(() -> settingsPane() != null), 20);
            fx(() -> {
                var pane = settingsPane();
                assertTrue(pane.lookupAll(".dialog-hint").stream().anyMatch(node -> node instanceof Label label
                        && label.getText().startsWith(error)));
                // Without the encoder the form has no MP4 controls.
                for (String id : CHOICES) {
                    if (pane.lookup("#video-" + id) instanceof MenuButton choice) {
                        selected.add(choice.getItems().stream().map(MenuItem::getText).toList()
                                .indexOf(choice.getText()));
                    }
                }
                for (String id : TEXTS) {
                    if (pane.lookup("#video-" + id) instanceof TextField text) texts.add(text.getText());
                }
                ((Button) pane.lookupButton(ButtonType.CANCEL)).fire();
                return null;
            });
        }
        var reopened = new JuliaVideoExportSettings.Selection(selected).draft(texts);
        assertEquals(submitted, reopened);
        return reopened;
    }

    private static void assumeEncoder(boolean mp4) {
        assumeTrue(!mp4 || JuliaVideoMp4Export.unavailableReason().isEmpty());
    }

    private static int gifFrames(Path file) throws IOException {
        try (var input = ImageIO.createImageInputStream(file.toFile())) {
            var reader = ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(input);
                return reader.getNumImages(true);
            } finally {
                reader.dispose();
            }
        }
    }

    private static void assertOnly(Path directory, Path file) throws Exception {
        await(() -> {
            try (var files = Files.list(directory)) { return files.toList().equals(List.of(file)); }
        }, 10);
    }

    private static void assertNoStaging(Path directory) throws Exception {
        await(() -> {
            try (var files = Files.list(directory)) {
                return files.noneMatch(path -> path.getFileName().toString().startsWith(".fractallens-"));
            }
        }, 10);
    }

    private static long stagedBytes(Path directory) throws IOException {
        try (var files = Files.newDirectoryStream(directory, ".fractallens-*")) {
            return Files.size(files.iterator().next().resolve("video.gif"));
        }
    }

    private static DialogPane progressPane() { return pane("#video-export-progress-status"); }

    private static DialogPane settingsPane() { return pane("#video-duration"); }

    private static DialogPane pane(String content) {
        return Window.getWindows().stream().filter(Window::isShowing).map(window -> window.getScene().getRoot())
                .filter(DialogPane.class::isInstance).map(DialogPane.class::cast)
                .filter(pane -> pane.lookup(content) != null
                        && !((Button) pane.lookupButton(ButtonType.CANCEL)).getText().equals("Close"))
                .findFirst().orElse(null);
    }

    private static void await(Callable<Boolean> condition, int seconds) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (System.nanoTime() < end) {
            if (condition.call()) return;
            Thread.sleep(20);
        }
        fail("Timed out waiting for the export state");
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
