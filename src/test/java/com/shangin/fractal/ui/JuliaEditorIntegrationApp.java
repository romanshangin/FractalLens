package com.shangin.fractal.ui;

import com.shangin.fractal.app.FractalFxApplication;
import com.shangin.fractal.app.FractalLauncher;
import com.shangin.fractal.app.LastSessionStore;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.export.JuliaVideoMp4Export;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.DirectDoubleRenderBackend;
import com.shangin.fractal.render.FormulaDefinition;
import com.shangin.fractal.render.FractalColorizer;
import com.shangin.fractal.render.JuliaVideoBoundaryField;
import com.shangin.fractal.render.RenderFrame;
import com.shangin.fractal.render.RenderJob;
import com.shangin.fractal.scene.AntialiasSettings;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.InteractiveRenderMode;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoPath.Pace;
import com.shangin.fractal.scene.JuliaVideoPath.Segment;
import com.shangin.fractal.scene.JuliaVideoTimeline;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Draft;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The two application runs of {@link JuliaEditorIntegrationFxTest}: {@code edit} records and saves a
 * project, {@code export} reopens it in a new JVM, previews a frame and exports it.
 */
public final class JuliaEditorIntegrationApp extends FractalFxApplication {
    static final String PROJECT = "saved.fljp";
    static final String EDITED = "edited.fljp";
    private static final String OVERLAY = "overlay.txt";
    private static final FractalScene SCENE = FractalScene.create(FractalPreset.JULIA, PalettePreset.FIRE)
            .withViewport(new Viewport("0.125", "-0.0625", "2.5"))
            .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.BASE_ONLY));
    private static final FractalScene OTHER_SCENE = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE)
            .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.BASE_ONLY));
    /** Two reversals on a line, then a leg away from it, so curving that leg changes the outline. */
    private static final List<JuliaParameters> STROKE = List.of(JuliaExplorer.point(10, 80),
            JuliaExplorer.point(210, 80), JuliaExplorer.point(30, 80), JuliaExplorer.point(280, 80),
            JuliaExplorer.point(60, 190));
    private static final int CORNER = 4;
    private static final int FRAMES = 144;
    private static final int EDITED_FRAMES = 96;

    private static volatile Throwable failure;

    private Stage stage;
    private MainView root;
    private FractalView view;
    private JuliaExplorer explorer;
    private Scene panel;
    private JuliaVideoPathDraft draft;
    private JuliaVideoExportWindow export;
    private Path directory;
    private boolean mp4;

    /** Arguments: {@code edit} or {@code export}, {@code gif} or {@code mp4}, the exchange directory and AppKit use. */
    public static void main(String[] args) throws Exception {
        var session = LastSessionStore.systemDefault();
        if (args[0].equals("edit")) {
            session.save(SCENE);
        } else {
            // The restarted application must take the scene from the project, not from the last session.
            session.save(OTHER_SCENE);
            // Open Project needs the system panel. Recover Last Session loads a file the same way without it.
            Files.copy(Path.of(args[2], PROJECT), session.path().resolveSibling("last-julia.fljp"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        FractalLauncher.launch(JuliaEditorIntegrationApp.class, args);
        if (failure != null) throw new AssertionError(failure);
    }

    @Override public void start(Stage stage) {
        super.start(stage);
        this.stage = stage;
        root = (MainView) stage.getScene().getRoot();
        view = (FractalView) ((StackPane) root.getCenter()).getChildren().getFirst();
        var arguments = getParameters().getRaw();
        mp4 = arguments.get(1).equals("mp4");
        directory = Path.of(arguments.get(2));
        Thread.ofPlatform().daemon(true).name("Editor integration").start(() -> {
            try {
                await(() -> fx(() -> view.isLatencyIdle() && view.hasExportableFrame()));
                assertEquals(Boolean.parseBoolean(arguments.get(3)), fx(MacParameterSheet::isAvailable),
                        "The run must use the UI backend under test");
                draft = fx(view::juliaVideoPathDraft);
                export = fx(() -> view.juliaVideoExport(stage));
                if (arguments.getFirst().equals("edit")) editAndSave();
                else reopenAndExport();
                System.out.println("Exercise completed: " + arguments.getFirst());
            } catch (Throwable error) {
                failure = error;
            } finally {
                Platform.runLater(() -> {
                    Window.getWindows().stream().filter(window -> window != stage).toList().forEach(Window::hide);
                    stage.close();
                });
            }
        });
    }

    private void editAndSave() throws Exception {
        assertEquals(SCENE, fx(view::sceneSnapshot));
        openPath();
        boolean sceneUndo = fx(view::canUndo);

        change(this::recordStroke);
        assertEquals(STROKE, fx(draft::points));
        assertEquals(new Segment(true, Pace.AUTO, 0), fx(draft::selectedMotion));

        select(1);
        var copy = STROKE.get(1);
        change(() -> keyframe("Duplicate").fire());
        change(() -> keyframe("Move Later").fire());
        var ordered = List.of(STROKE.get(0), copy, STROKE.get(2), copy, STROKE.get(3), STROKE.get(4));
        assertEquals(ordered, fx(draft::points));
        assertEquals(3, fx(draft::selected));

        select(CORNER);
        change(() -> option("Hold at Start", "25%").fire());
        var linear = fx(this::overlay);
        change(() -> option("Outgoing Segment", "Curved").fire());
        assertNotEquals(linear, fx(this::overlay), "Curving the corner must redraw the outline");
        fx(() -> { button("undo").fire(); return null; });
        assertEquals(new Segment(true, Pace.AUTO, 25), fx(draft::selectedMotion));
        assertEquals(linear, fx(this::overlay));
        fx(() -> { button("redo").fire(); return null; });
        var motion = new ArrayList<Segment>(Collections.nCopies(6, new Segment(true, Pace.AUTO, 0)));
        motion.set(CORNER, new Segment(false, Pace.AUTO, 25));
        assertEquals(motion, fx(draft::motion));

        fx(() -> {
            @SuppressWarnings("unchecked")
            var playback = (ChoiceBox<JuliaVideoPath.Playback>) panel.lookup("#julia-video-playback");
            playback.setValue(JuliaVideoPath.Playback.PING_PONG);
            ((CheckBox) panel.lookup("#julia-video-boundary-slowdown")).fire();
            ((TextField) panel.lookup("#julia-video-duration")).setText("6");
            return null;
        });
        var form = exportForm(true);
        assertEquals("6", form.draft().duration());
        assertEquals("24", form.draft().frameRate());
        assertTrue(form.estimate().startsWith(FRAMES + " frames · "), form.estimate());
        var project = fx(() -> {
            // Continue… accepts the settings in the same way before it opens the system save panel.
            export.accept(form.draft());
            assertEquals("seconds at 24 fps", ((Label) panel.lookup("#julia-video-frame-rate")).getText());
            assertEquals(SCENE, view.sceneSnapshot());
            assertEquals(sceneUndo, view.canUndo(), "Path edits stay out of the scene history");
            return export.project(view.sceneSnapshot());
        });
        project.save(directory.resolve(PROJECT));
        Files.writeString(directory.resolve(OVERLAY), Arrays.toString(fx(this::overlay).array()));
    }

    private void reopenAndExport() throws Exception {
        assertEquals(OTHER_SCENE, fx(view::sceneSnapshot));
        openPath();
        assertTrue(fx(draft::isEmpty));
        fx(() -> {
            ((MenuButton) panel.lookup("#julia-video-project")).getItems().stream()
                    .filter(item -> "Recover Last Session".equals(item.getText())).findFirst().orElseThrow().fire();
            return null;
        });
        await(() -> fx(() -> JuliaGpuModeFxTest.projectConfirmation(explorer) != null));
        fx(() -> { JuliaGpuModeFxTest.confirmProject(explorer); return null; });
        await(() -> fx(() -> view.isLatencyIdle() && SCENE.equals(view.sceneSnapshot())));

        var project = JuliaVideoProject.read(directory.resolve(PROJECT));
        fx(() -> {
            assertEquals(project, export.project(view.sceneSnapshot()));
            assertEquals(Files.readString(directory.resolve(OVERLAY)), Arrays.toString(overlay().array()));
            assertEquals("Point 5 of 6", ((Label) panel.lookup("#julia-video-path-status")).getText());
            assertEquals("6", ((TextField) panel.lookup("#julia-video-duration")).getText());
            assertEquals("seconds at 24 fps", ((Label) panel.lookup("#julia-video-frame-rate")).getText());
            assertTrue(((CheckBox) panel.lookup("#julia-video-boundary-slowdown")).isSelected());
            assertEquals(JuliaVideoPath.Playback.PING_PONG,
                    ((ChoiceBox<?>) panel.lookup("#julia-video-playback")).getValue());
            assertTrue(button("undo").isDisabled() && button("redo").isDisabled(), "Path history starts empty");
            return null;
        });
        inspectFrames(project);
        exportCancelAndRetry(project);

        // The project replaced the scene in one step, and nothing after it added another.
        fx(() -> {
            explorer.close();
            view.undoScene();
            assertEquals(OTHER_SCENE, view.sceneSnapshot());
            return null;
        });
    }

    /** Scrubs to the hold and the reversal and compares the 100% frame with a separate CPU render. */
    private void inspectFrames(JuliaVideoProject project) throws Exception {
        boolean sceneUndo = fx(view::canUndo);
        var job = fx(this::job);
        var video = job.validate(project.form().selected());
        var timeline = timeline(video);
        var corner = STROKE.get(3);
        assertEquals(FRAMES, timeline.frameCount());
        int hold = 0;
        while (!timeline.parameterAt(hold).equals(corner)) hold++;
        assertEquals(corner, timeline.parameterAt(hold + 1), "The hold spans several frames");
        int reversal = FRAMES / 2;
        assertEquals(STROKE.getLast(), timeline.parameterAt(reversal));
        for (int frame : new int[]{hold, hold + 1, reversal - 1, reversal, reversal + 1, FRAMES - 1, 0}) {
            fx(() -> {
                var slider = (Slider) panel.lookup("#julia-video-scrub");
                assertEquals(FRAMES - 1, slider.getMax());
                slider.setValue(frame);
                assertEquals(String.format(Locale.ROOT, "%.3f s", frame / 24.0),
                        ((Label) panel.lookup("#julia-video-time")).getText());
                return null;
            });
            awaitShown(timeline.parameterAt(frame));
            if (frame != hold && frame != reversal) continue;
            fx(() -> { button("export-frame").fire(); return null; });
            String status = String.format(Locale.ROOT, "Frame %d of %d · %.3f s · %d × %d · Standard · 100%%, "
                    + "before encoding", frame + 1, FRAMES, frame / 24.0, video.width(), video.height());
            await(() -> fx(() -> JuliaVideoExportFxTest.frameStatus().equals(status)));
            assertArrayEquals(standardPixels(timeline.sceneAt(frame), video), fx(() -> JuliaVideoExportFxTest.pixels(
                    (ImageView) JuliaVideoExportFxTest.frameStage().getScene().lookup("#video-frame-image"))),
                    "Frame " + frame);
            assertEquals(timeline.parameterAt(frame), fx(view::displayedJuliaPoint),
                    "The frame preview leaves the scrubbed frame in the main view");
        }
        fx(() -> {
            JuliaVideoExportFxTest.frameStage().close();
            assertEquals("Stop", button("preview").getText());
            button("preview").fire();
            return null;
        });
        awaitShown(SCENE.juliaParameters());
        fx(() -> {
            assertEquals(SCENE, view.sceneSnapshot());
            assertEquals(sceneUndo, view.canUndo());
            assertEquals(project, export.project(view.sceneSnapshot()));
            return null;
        });
    }

    private void exportCancelAndRetry(JuliaVideoProject project) throws Exception {
        var file = directory.resolve(mp4 ? "Julia.mp4" : "Julia.gif");
        String saved = (mp4 ? "MP4 video" : "GIF animation") + " saved as " + file.getFileName() + ".";
        var submitted = exportForm(false);
        assertEquals(project.form().selected(), submitted.draft(), "The restored settings open in the form");
        var first = start(submitted, FRAMES, file, ignored -> {
            // Move the reversal point and shorten the draft.
            var map = explorer.map();
            var end = STROKE.getLast();
            double x = JuliaExplorer.mapX(end);
            double y = JuliaExplorer.mapY(end);
            map.fireEvent(pointer(MouseEvent.MOUSE_PRESSED, x, y, true, false));
            map.fireEvent(pointer(MouseEvent.MOUSE_DRAGGED, x + 90, y - 20, true, false));
            map.fireEvent(pointer(MouseEvent.MOUSE_RELEASED, x + 90, y - 20, false, false));
            ((TextField) panel.lookup("#julia-video-duration")).setText("4");
            assertNotEquals(project.points(), draft.points());
        });
        await(() -> fx(() -> first.status().equals(saved)));
        first.assertTotals(FRAMES);
        fx(first::close);
        byte[] published = Files.readAllBytes(file);
        // The parent process decodes this copy. The retry replaces the original.
        Files.write(directory.resolve("first-" + file.getFileName()), published);

        var edited = fx(() -> export.project(view.sceneSnapshot()));
        edited.save(directory.resolve(EDITED));
        var resubmitted = exportForm(false);
        var cancelled = start(resubmitted, EDITED_FRAMES, file, progress -> {
            ((Button) progress.pane.lookupButton(ButtonType.CANCEL)).fire();
            assertEquals("Cancelling…", progress.status());
        });
        await(() -> fx(() -> !cancelled.window.isShowing()));
        assertArrayEquals(published, Files.readAllBytes(file), "Cancellation keeps the published file");
        assertNoStaging();
        assertEquals(edited, fx(() -> export.project(view.sceneSnapshot())));
        // The draft still accepts edits.
        change(() -> keyframe("Duplicate").fire());
        fx(() -> { button("undo").fire(); return null; });
        assertEquals(edited, fx(() -> export.project(view.sceneSnapshot())));

        var retry = start(exportForm(false), EDITED_FRAMES, file, ignored -> {});
        await(() -> fx(() -> retry.status().equals(saved)));
        retry.assertTotals(EDITED_FRAMES);
        fx(retry::close);
        assertFalse(Arrays.equals(published, Files.readAllBytes(file)));
        assertNoStaging();
    }

    private boolean hasStagedOutput() throws IOException {
        try (var folders = Files.newDirectoryStream(directory, ".fractallens-*")) {
            for (var folder : folders) {
                var output = folder.resolve(mp4 ? "video.mp4" : "video.gif");
                if (Files.exists(output) && Files.size(output) > 0) return true;
            }
        }
        return false;
    }

    private void assertNoStaging() throws Exception {
        try (var files = Files.list(directory)) {
            assertEquals(List.of(), files.filter(path -> path.getFileName().toString().startsWith(".")).toList());
        }
    }

    // Path editor

    private void openPath() throws Exception {
        fx(() -> {
            ((MainMenuBar) root.getTop()).getMenus().stream().flatMap(menu -> menu.getItems().stream())
                    .filter(item -> JuliaExplorer.TITLE.equals(item.getText())).findFirst().orElseThrow().fire();
            explorer = Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                    .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            panel = explorer.getScene();
            ((ToggleButton) panel.lookup("#julia-mode-path")).fire();
            return null;
        });
        await(() -> fx(view::isLatencyIdle));
    }

    /** What the editor and main view show for one state of the draft. */
    private record Shown(List<JuliaParameters> points, List<Segment> motion, int selected, String status,
                         List<JuliaParameters> frames, IntBuffer overlay, JuliaParameters mainView) {}

    private Shown shown() throws Exception {
        awaitShown(fx(() -> draft.selected() < 0 ? view.sceneSnapshot().juliaParameters()
                : draft.point(draft.selected())));
        var path = fx(draft::path);
        List<JuliaParameters> frames = new ArrayList<>();
        if (path != null) {
            var timeline = timeline(fx(this::job).validate(new Draft(5, 0, 0, 0, "160", "120", "6", "24", "20")));
            for (int frame = 0; frame < timeline.frameCount(); frame++) frames.add(timeline.parameterAt(frame));
        }
        return fx(() -> new Shown(draft.points(), draft.motion(), draft.selected(),
                ((Label) panel.lookup("#julia-video-path-status")).getText(), frames, overlay(),
                view.displayedJuliaPoint()));
    }

    /** Applies one edit, then checks that Undo and Redo restore everything shown on each side of it. */
    private void change(Runnable edit) throws Exception {
        var before = shown();
        fx(() -> { edit.run(); return null; });
        var after = shown();
        assertNotEquals(before, after);
        fx(() -> { button("undo").fire(); return null; });
        assertEquals(before, shown());
        fx(() -> { button("redo").fire(); return null; });
        assertEquals(after, shown());
    }

    private void recordStroke() {
        var map = explorer.map();
        for (int leg = 0; leg < STROKE.size(); leg++) {
            double x = JuliaExplorer.mapX(STROKE.get(leg));
            double y = JuliaExplorer.mapY(STROKE.get(leg));
            if (leg == 0) {
                map.fireEvent(pointer(MouseEvent.MOUSE_PRESSED, x, y, true, true));
                continue;
            }
            double fromX = JuliaExplorer.mapX(STROKE.get(leg - 1));
            double fromY = JuliaExplorer.mapY(STROKE.get(leg - 1));
            for (int step = 1; step <= 100; step++) {
                map.fireEvent(pointer(MouseEvent.MOUSE_DRAGGED, fromX + (x - fromX) * step / 100,
                        fromY + (y - fromY) * step / 100, true, true));
            }
        }
        var end = STROKE.getLast();
        map.fireEvent(pointer(MouseEvent.MOUSE_RELEASED, JuliaExplorer.mapX(end), JuliaExplorer.mapY(end),
                false, true));
    }

    private MouseEvent pointer(javafx.event.EventType<MouseEvent> type, double x, double y, boolean down, boolean alt) {
        return JuliaGpuModeFxTest.pointer(explorer.map(), type, x, y, down, false, alt);
    }

    private void select(int index) throws Exception {
        fx(() -> {
            while (draft.selected() > index) button("previous").fire();
            while (draft.selected() < index) button("next").fire();
            return null;
        });
        awaitShown(fx(() -> draft.point(index)));
    }

    private Button button(String id) {
        return (Button) panel.lookup("#julia-video-" + id);
    }

    private MenuItem keyframe(String text) {
        return item(((MenuButton) panel.lookup("#julia-video-keyframes")).getItems(), text);
    }

    private MenuItem option(String menu, String text) {
        return item(((Menu) keyframe(menu)).getItems(), text);
    }

    private static MenuItem item(List<MenuItem> items, String text) {
        var item = items.stream().filter(candidate -> text.equals(candidate.getText())).findFirst().orElseThrow();
        assertFalse(item.isDisable(), text);
        return item;
    }

    private IntBuffer overlay() {
        var image = ((Canvas) panel.lookup("#julia-video-path")).snapshot(null, null);
        int width = (int) image.getWidth();
        int[] pixels = new int[width * (int) image.getHeight()];
        image.getPixelReader().getPixels(0, 0, width, (int) image.getHeight(), PixelFormat.getIntArgbInstance(),
                pixels, 0, width);
        return IntBuffer.wrap(pixels);
    }

    private void awaitShown(JuliaParameters point) throws Exception {
        try {
            await(() -> fx(() -> view.isLatencyIdle() && point.equals(view.displayedJuliaPoint())));
        } catch (AssertionError timeout) {
            throw new AssertionError(fx(() -> "Expected " + point + ", displayed " + view.displayedJuliaPoint()
                    + ", committed " + view.sceneSnapshot().juliaParameters() + ", idle " + view.isLatencyIdle()
                    + ", pending main render " + view.hasPendingMainViewRender()
                    + ", path frame " + (explorer != null && explorer.showsTransientPathFrame())), timeout);
        }
    }

    // Export

    private record ExportForm(Draft draft, String estimate) {}

    /** Opens the settings with Export…, optionally chooses this test's output, and reads them before cancelling. */
    private ExportForm exportForm(boolean choose) throws Exception {
        fx(() -> { button("export").fire(); return null; });
        ExportForm form;
        if (fx(MacParameterSheet::isAvailable)) {
            form = fx(() -> {
                var sheet = assertInstanceOf(MacJuliaVideoSheet.class, AppKitParameterProbe.activeSheet(stage));
                if (choose) {
                    for (var choice : choices().entrySet()) {
                        AppKitParameterProbe.select(AppKitParameterProbe.choice(sheet,
                                JuliaExportEstimateFxTest.CHOICES.indexOf(choice.getKey())), choice.getValue());
                    }
                    AppKitParameterProbe.action(sheet, "choiceChanged");
                    for (var text : texts().entrySet()) {
                        AppKitParameterProbe.setText(AppKitParameterProbe.textField(sheet,
                                JuliaExportEstimateFxTest.TEXTS.indexOf(text.getKey())), text.getValue());
                    }
                    AppKitParameterProbe.action(sheet, "choiceChanged");
                }
                var selected = new ArrayList<Integer>();
                var texts = new ArrayList<String>();
                boolean both = JuliaVideoMp4Export.unavailableReason().isEmpty();
                for (int i = 0; i < (both ? JuliaExportEstimateFxTest.CHOICES.size() : 5); i++) {
                    selected.add(AppKitParameterProbe.selectedIndex(AppKitParameterProbe.choice(sheet, i)));
                }
                for (int i = 0; i < (both ? JuliaExportEstimateFxTest.TEXTS.size() : 4); i++) {
                    texts.add(AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, i)));
                }
                String estimate = AppKitParameterProbe.text(sheet, "estimate");
                AppKitParameterProbe.action(sheet, "cancel");
                return new ExportForm(new JuliaVideoExportSettings.Selection(selected).draft(texts), estimate);
            });
            await(() -> fx(() -> !MacParameterSheet.hasOpenSheet(stage)));
        } else {
            form = fx(() -> {
                var pane = pane("#video-duration");
                if (choose) {
                    for (var choice : choices().entrySet()) {
                        ((MenuButton) pane.lookup("#video-" + choice.getKey())).getItems()
                                .get(choice.getValue()).fire();
                    }
                    for (var text : texts().entrySet()) {
                        ((TextField) pane.lookup("#video-" + text.getKey())).setText(text.getValue());
                    }
                }
                var selected = new ArrayList<Integer>();
                var texts = new ArrayList<String>();
                for (String id : JuliaExportEstimateFxTest.CHOICES) {
                    if (pane.lookup("#video-" + id) instanceof MenuButton choice) {
                        selected.add(choice.getItems().stream().map(MenuItem::getText).toList()
                                .indexOf(choice.getText()));
                    }
                }
                for (String id : JuliaExportEstimateFxTest.TEXTS) {
                    if (pane.lookup("#video-" + id) instanceof TextField text) texts.add(text.getText());
                }
                String estimate = ((Label) pane.lookup("#video-export-estimate")).getText();
                ((Button) pane.lookupButton(ButtonType.CANCEL)).fire();
                return new ExportForm(new JuliaVideoExportSettings.Selection(selected).draft(texts), estimate);
            });
        }
        var job = fx(this::job);
        assertEquals(JuliaVideoExportSettings.summary(job.validate(form.draft()), form.draft()), form.estimate());
        return form;
    }

    private Map<String, Integer> choices() {
        // A custom 480 × 270 MP4 or the matching GIF preset, both at 24 fps in Standard quality.
        return mp4 ? Map.of("format", 1, "mp4-size", 4, "mp4-rate", 0, "mp4-quality", 0)
                : Map.of("format", 0, "size", 0, "rate", 3, "quality", 0);
    }

    private Map<String, String> texts() {
        return mp4 ? Map.of("mp4-width", "480", "mp4-height", "270", "bitrate", "8") : Map.of();
    }

    /** The snapshot the editor submits. */
    private JuliaVideoExportWindow.JobSnapshot job() {
        return new JuliaVideoExportWindow.JobSnapshot(view.sceneSnapshot(), draft.path(),
                draft.boundarySlowdown() ? JuliaSegmentFixture.TIMING : JuliaVideoTiming.uniform(),
                view.juliaVideoDraftGpu());
    }

    /**
     * Starts an export and runs {@code during} once its output is being written. Both happen in one FX action:
     * a whole MP4 export takes less than half a second, so a delayed FX queue could otherwise miss it.
     */
    private Progress start(ExportForm form, int frames, Path file, Consumer<Progress> during) throws Exception {
        assertTrue(form.estimate().startsWith(frames + " frames · "), form.estimate());
        return fx(() -> {
            export.start(job(), form.draft(), file);
            var progress = new Progress(pane("#video-export-progress-status"));
            assertEquals("Preparing " + frames + " frames…", progress.status());
            await(this::hasStagedOutput);
            during.accept(progress);
            return progress;
        });
    }

    /** What one export's progress window shows. FX thread only, apart from the final totals. */
    private static final class Progress {
        private static final Pattern FRAMES = Pattern.compile("(\\d+) of (\\d+) frames complete");
        private final DialogPane pane;
        private final Window window;
        private final List<Integer> completed = new ArrayList<>();
        private final List<Integer> totals = new ArrayList<>();
        private boolean finalized;

        Progress(DialogPane pane) {
            this.pane = pane;
            window = pane.getScene().getWindow();
            label().textProperty().addListener((observable, before, text) -> {
                if (text.equals("Finalizing MP4…")) finalized = true;
                var frames = FRAMES.matcher(text);
                if (!frames.matches()) return;
                completed.add(Integer.parseInt(frames.group(1)));
                totals.add(Integer.parseInt(frames.group(2)));
            });
        }

        private Label label() { return (Label) pane.lookup("#video-export-progress-status"); }
        String status() { return label().getText(); }

        void assertTotals(int frames) throws Exception {
            fx(() -> {
                // A short MP4 export can reach "Finalizing MP4…" before the first refresh.
                if (totals.isEmpty()) assertTrue(finalized);
                else assertEquals(List.of(frames), totals.stream().distinct().toList());
                assertEquals(completed.stream().sorted().distinct().toList(), completed);
                return null;
            });
        }

        Void close() {
            ((Button) pane.lookupButton(ButtonType.CANCEL)).fire();
            assertFalse(window.isShowing());
            return null;
        }
    }

    private static DialogPane pane(String content) {
        return Window.getWindows().stream().filter(Window::isShowing).map(window -> window.getScene().getRoot())
                .filter(DialogPane.class::isInstance).map(DialogPane.class::cast)
                .filter(pane -> pane.lookup(content) != null).findFirst().orElseThrow();
    }

    // References shared with the decoding checks

    static JuliaVideoTimeline timeline(JuliaVideo video) throws InterruptedException {
        var settings = video.timing().boundaryField();
        return JuliaVideoTimeline.of(video,
                settings == null ? null : JuliaVideoBoundaryField.compute(settings, () -> false));
    }

    /** The Standard CPU frame, rendered without the export pipeline. */
    static int[] standardPixels(FractalScene scene, JuliaVideo video) throws Exception {
        int iterations = scene.iterations().maxIterations(
                scene.fractal().defaultViewport().scaleExact(), scene.viewport().scaleExact());
        var job = new RenderJob(FormulaDefinition.forScene(scene), scene.viewport(), video.width(), video.height(),
                iterations);
        try (var backend = new DirectDoubleRenderBackend()) {
            var samples = backend.render(RenderFrame.create(job), () -> false, ignored -> {}, null).samplePlane();
            int[] pixels = new int[video.width() * video.height()];
            new FractalColorizer().color(samples, IntBuffer.wrap(pixels), scene.coloring().createStrategy(samples));
            for (int i = 0; i < pixels.length; i++) pixels[i] |= 0xff000000;
            return pixels;
        }
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < end) {
            if (condition.call()) return;
            Thread.sleep(10);
        }
        fail("Timed out waiting for the editor state");
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
