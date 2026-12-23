package com.shangin.fractal.ui;

import com.shangin.fractal.app.LastSessionStore;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.FractalRenderService;
import com.shangin.fractal.render.RenderBudget;
import com.shangin.fractal.render.ViewAdmission;
import com.shangin.fractal.scene.AntialiasSettings;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.InteractiveRenderMode;
import com.shangin.fractal.scene.IterationSettings;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideoTiming;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Opt-in integration checks of two independent views in the main window. */
@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
class ComparisonViewsFxTest {
    /** Every pixel stays inside the set, so the frame cannot finish before the test cancels it. */
    private static final FractalScene ENDLESS = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE)
            .withJuliaParameters(new JuliaParameters(-0.1, 0.1))
            .withViewport(new Viewport("0", "0", "0.01"))
            .withIterations(new IterationSettings(5_000_000, 0));

    @TempDir
    Path directory;
    private Stage stage;
    private MainView main;
    private RenderBudget budget;
    private LastSessionStore session;
    /** Runs on the recolor thread of the first view before each recolor. */
    private volatile Runnable beforeRecolor = () -> {};

    @BeforeAll
    static void startFx() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        Platform.startup(() -> { Platform.setImplicitExit(false); started.countDown(); });
        assertTrue(started.await(10, TimeUnit.SECONDS));
    }

    @AfterAll
    static void stopFx() { Platform.exit(); }

    @BeforeEach
    void showMainWindow() throws Exception {
        session = new LastSessionStore(directory.resolve("last-session.json"));
        budget = new RenderBudget();
        stage = fx(Stage::new);
        main = fx(() -> new MainView(stage, session, new FractalRenderService(budget.openShare()),
                (service, frame, coloring, colors, backend) -> {
                    beforeRecolor.run();
                    return service.recolorCachedInto(frame, coloring, colors, backend);
                }));
        fx(() -> {
            // Independent of the heap this machine gives the test process.
            main.setAdmission(new ViewAdmission(0, Long.MAX_VALUE, 4));
            stage.setScene(new Scene(main, 640, 360));
            stage.show();
            return null;
        });
        awaitIdle(views().getFirst());
    }

    @AfterEach
    void closeMainWindow() throws Exception {
        fx(() -> { main.close(); stage.close(); return null; });
        await("Workers must drain after close", () -> liveWorkers() == 0);
    }

    @Test
    void eachViewKeepsItsOwnSceneAndHistory() throws Exception {
        FractalView left = views().getFirst();
        FractalScene original = fx(left::sceneSnapshot);
        FractalView right = open();
        assertSame(right, active());
        assertEquals(fx(left::sceneSnapshot), fx(right::sceneSnapshot), "The second view starts at the active scene");
        FractalScene leftScene = fx(left::sceneSnapshot);
        assertEquals(original.withViewport(leftScene.viewport()), leftScene);

        fx(() -> { item("Fractal", "Julia").fire(); return null; });
        awaitIdle(right);
        fx(() -> {
            right.setJuliaParameters(new JuliaParameters(0.285, 0.01));
            item("Color", "Palette", PalettePreset.values()[1].toString()).fire();
            right.setAntialiasSettings(new AntialiasSettings(InteractiveRenderMode.REFINED));
            return null;
        });
        awaitIdle(right);
        assertEquals(leftScene, fx(left::sceneSnapshot), "Changes to one view must not reach the other");
        assertFalse(fx(left::canUndo));
        assertTrue(fx(right::canUndo));

        press(left);
        assertSame(left, active());
        assertTrue(fx(() -> item("Edit", "Undo").isDisable()), "The menu shows the history of the active view");
        fx(() -> { left.zoom(true); return null; });
        awaitIdle(left);
        FractalScene rightScene = fx(right::sceneSnapshot);
        fx(() -> { item("Edit", "Undo").fire(); return null; });
        awaitIdle(left);
        assertEquals(leftScene, fx(left::sceneSnapshot));
        assertEquals(rightScene, fx(right::sceneSnapshot));

        press(right);
        assertFalse(fx(() -> item("Edit", "Undo").isDisable()));
        fx(() -> { item("Edit", "Undo").fire(); return null; });
        awaitIdle(right);
        assertNotEquals(rightScene, fx(right::sceneSnapshot));
        assertEquals(leftScene, fx(left::sceneSnapshot));
    }

    @Test
    void settingsOfEitherViewDoNotReachTheOther() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = open();
        for (FractalView changed : List.of(left, right)) {
            FractalView other = changed == left ? right : left;
            FractalScene kept = fx(other::sceneSnapshot);
            boolean undo = fx(other::canUndo);
            int[] pixels = shownPixels(other);
            press(changed);
            fx(() -> { item("Fractal", "Julia").fire(); return null; });
            awaitIdle(changed);
            fx(() -> {
                changed.setJuliaParameters(new JuliaParameters(0.285, 0.01));
                item("Color", "Palette", PalettePreset.FIRE.toString()).fire();
                changed.setAntialiasSettings(new AntialiasSettings(InteractiveRenderMode.REFINED));
                return null;
            });
            awaitIdle(changed);
            FractalScene scene = fx(changed::sceneSnapshot);
            assertEquals(FractalPreset.JULIA, scene.fractal());
            assertEquals(new JuliaParameters(0.285, 0.01), scene.juliaParameters());
            assertEquals(kept, fx(other::sceneSnapshot));
            assertEquals(undo, fx(other::canUndo));
            assertArrayEquals(pixels, shownPixels(other));
        }
    }

    @Test
    void aFractalChosenWhileTheNewViewIsStillResizingCanBeUndone() throws Exception {
        fx(() -> {
            item("View", "Open Second View").fire();
            // Lay the view out, but change it before its first size settles.
            main.applyCss();
            main.layout();
            item("Fractal", "Julia").fire();
            return null;
        });
        FractalView right = active();
        awaitIdle(right);
        assertEquals(FractalPreset.JULIA, fx(right::sceneSnapshot).fractal());
        assertFalse(fx(() -> item("Edit", "Undo").isDisable()));
        fx(() -> { item("Edit", "Undo").fire(); return null; });
        awaitIdle(right);
        assertEquals(FractalPreset.MANDELBROT, fx(right::sceneSnapshot).fractal());
        assertFalse(fx(() -> item("Edit", "Redo").isDisable()));
    }

    @Test
    void navigationKeysReachOnlyTheActiveView() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = open();
        for (FractalView target : List.of(left, right)) {
            FractalView other = target == left ? right : left;
            press(target);
            for (KeyCode key : List.of(KeyCode.PAGE_UP, KeyCode.LEFT, KeyCode.HOME)) {
                FractalScene before = fx(target::sceneSnapshot);
                FractalScene kept = fx(other::sceneSnapshot);
                fx(() -> {
                    Event.fireEvent(stage.getScene().getFocusOwner(), new KeyEvent(KeyEvent.KEY_PRESSED,
                            KeyEvent.CHAR_UNDEFINED, key.getName(), key, false, false, false, false));
                    return null;
                });
                awaitIdle(target);
                assertNotEquals(before.viewport(), fx(target::sceneSnapshot).viewport(), key.toString());
                assertEquals(kept, fx(other::sceneSnapshot), key.toString());
            }
        }
    }

    @Test
    void eachCanvasShowsOnlyItsOwnLatestSceneWhileBothRender() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = open();
        FractalScene leftScene = FractalScene.create(FractalPreset.TRICORN, PalettePreset.FIRE);
        FractalScene rightScene = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE);
        fx(() -> { left.applyScene(ENDLESS); right.applyScene(ENDLESS); return null; });
        await("Both views must render", () -> !left.isLatencyIdle() && !right.isLatencyIdle());
        assertTrue(liveWorkers() <= budget.workerCount(), "Both views share one set of workers");
        fx(() -> { left.applyScene(leftScene); right.applyScene(rightScene); return null; });
        awaitIdle(left);
        awaitIdle(right);
        assertEquals(leftScene.fractal(), fx(left::sceneSnapshot).fractal());
        assertEquals(rightScene.fractal(), fx(right::sceneSnapshot).fractal());
        int[] leftShown = shownPixels(left);
        int[] rightShown = shownPixels(right);

        // Calculate each frame again while the other view is paused.
        press(right);
        setOnlyOneFits(true);
        press(left);
        awaitIdle(left);
        assertArrayEquals(leftShown, shownPixels(left));
        press(right);
        awaitIdle(right);
        assertArrayEquals(rightShown, shownPixels(right));
    }

    /** The pixels on the canvas itself, without the status badge. */
    private static int[] shownPixels(FractalView view) throws Exception {
        awaitPulse();
        return fx(() -> {
            var image = surface(view).snapshot(null, null);
            int width = (int) image.getWidth();
            int height = (int) image.getHeight();
            int[] pixels = new int[width * height];
            image.getPixelReader().getPixels(0, 0, width, height,
                    javafx.scene.image.PixelFormat.getIntArgbInstance(), pixels, 0, width);
            return pixels;
        });
    }

    @Test
    void aZoomedSceneOpensWithTheSameIterationLimitAndImage() throws Exception {
        FractalView left = views().getFirst();
        fx(() -> { left.setFractal(FractalPreset.JULIA); return null; });
        awaitIdle(left);
        for (int step = 0; step < 2; step++) {
            fx(() -> { left.zoom(true); return null; });
            awaitIdle(left);
        }
        String before = fx(left::latencyFixture);
        FractalView right = open();
        String shown = fx(left::latencyFixture);
        assertEquals(iterations(before), iterations(shown), "Resizing keeps the limit of the original view");
        assertEquals(shown, fx(right::latencyFixture), "Both views calculate the same frame");
        fx(() -> {
            var leftFrame = surface(left).completedRender().frame();
            var rightFrame = surface(right).completedRender().frame();
            var leftSamples = leftFrame.samplePlane();
            var rightSamples = rightFrame.samplePlane();
            var leftColors = surface(left).refinedPixelSnapshot(leftFrame);
            var rightColors = surface(right).refinedPixelSnapshot(rightFrame);
            int different = 0;
            for (int index = 0; index < leftSamples.size(); index++) {
                int x = index % leftSamples.width();
                int y = index / leftSamples.width();
                assertEquals(leftSamples.escaped(index), rightSamples.escaped(index), "Pixel " + x + ", " + y);
                assertEquals(leftSamples.iterations(index), rightSamples.iterations(index), "Pixel " + x + ", " + y);
                if (leftColors.color(x, y) != rightColors.color(x, y)) different++;
            }
            // The left view crops samples of its wider grid, whose rounded coordinates can differ in the
            // last bit. That recolors a few pixels beside the set; another limit changes thousands.
            assertTrue(different <= leftSamples.size() / 10_000, different + " pixels differ");
            return null;
        });

        // The limit is inherited only by the first frame.
        for (FractalView view : List.of(left, right)) {
            fx(() -> { view.zoom(true); return null; });
            awaitIdle(view);
        }
        assertEquals(fx(left::latencyFixture), fx(right::latencyFixture));
    }

    private static FractalSurface surface(FractalView view) {
        return (FractalSurface) view.getChildren().stream().filter(FractalSurface.class::isInstance)
                .findFirst().orElseThrow();
    }

    private static String iterations(String fixture) {
        return fixture.substring(fixture.indexOf("iterations="));
    }

    @Test
    void gesturesActivateTheViewTheyNavigateButMomentumDoesNot() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = open();
        scroll(left, true);
        assertSame(right, active());
        scroll(left, false);
        assertSame(left, active());
        assertSame(left, fx(() -> stage.getScene().getFocusOwner()), "Keyboard actions follow the active view");
    }

    @Test
    void switchingViewsKeepsAnUnfinishedRender() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = open();
        FractalScene slow = ENDLESS.withIterations(new IterationSettings(20_000, 0));
        fx(() -> { right.applyScene(slow); return null; });
        await("The right view must start rendering", () -> !right.isLatencyIdle());
        press(left);
        assertFalse(fx(right::isLatencyIdle), "Switching must not wait for or stop the render");
        assertTrue(fx(() -> !item("Color", "Edit Palette…").isDisable()), "The menu shows the idle active view");
        awaitIdle(right);
        assertEquals(slow, fx(right::sceneSnapshot));
        assertSame(left, active());
    }

    @Test
    void eitherViewClosesWhileItRenders() throws Exception {
        for (boolean closeLeft : new boolean[] {true, false}) {
            FractalView left = views().getFirst();
            FractalView right = open();
            FractalView closing = closeLeft ? left : right;
            FractalView remaining = closeLeft ? right : left;
            FractalScene kept = fx(remaining::sceneSnapshot);
            press(closing);
            fx(() -> { closing.applyScene(ENDLESS); return null; });
            await("The closing view must render", () -> !closing.isLatencyIdle());

            fx(() -> { item("View", "Close Active View").fire(); return null; });
            assertEquals(List.of(remaining), views());
            assertSame(remaining, active());
            await("The remaining view takes the whole area", () -> remaining.getWidth() == main.getWidth());
            awaitIdle(remaining);
            await("Workers of the closed view must stop", () -> liveWorkers() <= budget.workerCount());
            assertEquals(kept.fractal(), fx(remaining::sceneSnapshot).fractal());
            assertFalse(fx(() -> item("View", "Open Second View").isDisable()));
            assertTrue(fx(() -> item("View", "Close Active View").isDisable()));
        }
    }

    @Test
    void theInactiveViewPausesWhileTheWindowIsTooLargeForBoth() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = open();
        fx(() -> { left.setFractal(FractalPreset.TRICORN); return null; });
        awaitIdle(left);
        press(right);
        FractalScene leftScene = fx(left::sceneSnapshot);
        FractalScene rightScene = fx(right::sceneSnapshot);
        WeakReference<Object> frame = completedFrame(left);
        double width = fx(stage::getWidth);
        limitToCurrentSize();
        assertFalse(fx(left::isPaused), "Both views fit at the current size");

        resizeWindow(width + 200);
        await("The inactive view must pause", left::isPaused);
        awaitIdle(right);
        assertFalse(fx(right::isPaused));
        assertSame(right, active());
        assertEquals(PausedScreen.TITLE + ". " + PausedScreen.REASON,
                fx(() -> left.lookup("#paused-view").getAccessibleText()));
        assertFalse(fx(left::hasCompletedFrame));
        assertTrue(fx(left::isLatencyIdle), "A paused view renders nothing after the resize");
        await("The paused view must release its frame", () -> {
            System.gc();
            return frame.get() == null;
        });

        resizeWindow(width);
        await("The view must resume when both fit again", () -> !left.isPaused());
        awaitIdle(left);
        awaitIdle(right);
        assertSame(right, active());
        assertEquals(leftScene, fx(left::sceneSnapshot));
        assertEquals(rightScene, fx(right::sceneSnapshot));
        fx(() -> { left.undoScene(); return null; });
        awaitIdle(left);
        assertEquals(FractalPreset.MANDELBROT, fx(left::sceneSnapshot).fractal(), "The history is kept");
    }

    @Test
    void choosingThePausedViewPausesTheOtherOne() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = open();
        setOnlyOneFits(true);
        assertTrue(fx(left::isPaused));
        FractalScene kept = fx(right::sceneSnapshot);

        press(left);
        assertSame(left, active());
        assertFalse(fx(left::isPaused));
        assertTrue(fx(right::isPaused));
        assertSame(left, fx(() -> stage.getScene().getFocusOwner()));
        awaitIdle(left);
        assertFalse(fx(right::hasCompletedFrame));
        assertEquals(kept, fx(right::sceneSnapshot));

        fx(() -> { item("View", "Close Active View").fire(); return null; });
        assertEquals(List.of(right), views());
        assertFalse(fx(right::isPaused), "The remaining view renders");
        await("The remaining view takes the whole area", () -> right.getWidth() == main.getWidth());
        awaitIdle(right);
    }

    @Test
    void aRunningRenderStopsForThePauseAndRestartsAfterIt() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = open();
        FractalScene slow = ENDLESS.withIterations(new IterationSettings(20_000, 0));
        fx(() -> { left.applyScene(slow); return null; });
        await("The left view must render", () -> !left.isLatencyIdle());
        fx(() -> {
            assertSame(right, ((ComparisonPane) main.getCenter()).active());
            main.setAdmission(new ViewAdmission(0, 1024, 4));
            assertTrue(left.isPaused());
            assertTrue(left.isLatencyIdle());
            return null;
        });
        await("Workers must drain", () -> Thread.getAllStackTraces().entrySet().stream()
                .filter(thread -> thread.getKey().getName().startsWith("fractal-worker-"))
                .noneMatch(thread -> thread.getKey().getState() == Thread.State.RUNNABLE));
        assertFalse(fx(left::hasCompletedFrame), "A cancelled render must not publish to a paused view");
        setOnlyOneFits(false);
        awaitIdle(left);
        assertEquals(slow, fx(left::sceneSnapshot));
    }

    @Test
    void aRecolorStillRunningAtThePauseLeavesNoFrameBehind() throws Exception {
        FractalView left = views().getFirst();
        open();
        awaitIdle(left);
        WeakReference<Object> frame = completedFrame(left);
        var reached = new CountDownLatch(1);
        var proceed = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        beforeRecolor = () -> {
            reached.countDown();
            try {
                assertTrue(proceed.await(15, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                throw new AssertionError(interrupted);
            }
            finished.countDown();
        };
        fx(() -> { left.setPalette(PalettePreset.FIRE); return null; });
        assertTrue(reached.await(15, TimeUnit.SECONDS), "The recolor must be running");
        setOnlyOneFits(true);
        assertTrue(fx(left::isPaused));
        proceed.countDown();
        assertTrue(finished.await(15, TimeUnit.SECONDS));
        await("The recolor must not keep the released frame", () -> {
            System.gc();
            return frame.get() == null;
        });
    }

    @Test
    void aResumedViewShowsTheSameFrame() throws Exception {
        FractalView left = views().getFirst();
        fx(() -> { left.setFractal(FractalPreset.JULIA); return null; });
        awaitIdle(left);
        for (int step = 0; step < 2; step++) {
            fx(() -> { left.zoom(true); return null; });
            awaitIdle(left);
        }
        open();
        // Calculate the frame afresh: opening the second view cropped the samples of a wider one.
        setOnlyOneFits(true);
        setOnlyOneFits(false);
        awaitIdle(left);
        String fixture = fx(left::latencyFixture);
        var before = colors(left);
        setOnlyOneFits(true);
        setOnlyOneFits(false);
        awaitIdle(left);
        assertEquals(fixture, fx(left::latencyFixture), "The iteration limit that resizing kept is kept again");
        assertArrayEquals(before, colors(left));
    }

    @Test
    void aZoomWaitingToRenderKeepsItsIterationLimitThroughAPause() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = open();
        press(left);
        String start = fx(left::latencyFixture);
        fx(() -> { left.zoom(true); left.zoom(true); return null; });
        awaitIdle(left);
        String zoomed = fx(left::latencyFixture);
        assertNotEquals(iterations(start), iterations(zoomed));
        fx(() -> { left.undoScene(); return null; });
        awaitIdle(left);

        fx(() -> {
            left.zoom(true);
            left.zoom(true);
            assertFalse(left.isLatencyIdle(), "The zoom waits to render");
            main.setAdmission(new ViewAdmission(0, 1024, 4));
            return null;
        });
        press(right);
        assertTrue(fx(left::isPaused));
        setOnlyOneFits(false);
        awaitIdle(left);
        assertEquals(zoomed, fx(left::latencyFixture));
    }

    @Test
    void pausingAViewClosesItsParameterMap() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = openJuliaMap();
        JuliaExplorer map = map();
        assertSame(right, map.view());
        FractalScene scene = fx(right::sceneSnapshot);
        press(left);
        setOnlyOneFits(true);
        assertTrue(fx(right::isPaused));
        assertFalse(fx(map::isShowing));
        assertSame(left, active());
        assertEquals(scene, fx(right::sceneSnapshot));
    }

    private static WeakReference<Object> completedFrame(FractalView view) throws Exception {
        return fx(() -> new WeakReference<>(surface(view).completedRender().frame()));
    }

    private static int[] colors(FractalView view) throws Exception {
        return fx(() -> {
            var frame = surface(view).completedRender().frame();
            var pixels = surface(view).refinedPixelSnapshot(frame);
            int width = frame.request().width();
            int[] colors = new int[width * frame.request().height()];
            for (int index = 0; index < colors.length; index++) colors[index] = pixels.color(index % width, index / width);
            return colors;
        });
    }

    private void setOnlyOneFits(boolean onlyOne) throws Exception {
        fx(() -> { main.setAdmission(new ViewAdmission(0, onlyOne ? 1024 : Long.MAX_VALUE, 4)); return null; });
    }

    /** Admits two views of the current size and little more. */
    private void limitToCurrentSize() throws Exception {
        fx(() -> {
            long pixels = 0;
            for (FractalView view : ((ComparisonPane) main.getCenter()).views()) {
                pixels += view.renderPixels(view.getWidth(), view.getHeight());
            }
            main.setAdmission(new ViewAdmission(0, (pixels + 1000) * 256 / 3 * 4, 4));
            return null;
        });
    }

    private void resizeWindow(double width) throws Exception {
        fx(() -> { stage.setWidth(width); return null; });
        await("The window must resize", () -> Math.abs(stage.getWidth() - width) < 1
                && Math.abs(main.getWidth() - stage.getScene().getWidth()) < 1);
        awaitPulse();
    }

    @Test
    void refusalLeavesTheRunningViewUntouched() throws Exception {
        FractalView view = views().getFirst();
        AtomicInteger created = new AtomicInteger();
        fx(() -> {
            view.applyScene(ENDLESS);
            main.setAdmission(new ViewAdmission(0, 1024, 4));
            main.setSecondViewFactory(() -> { created.incrementAndGet(); throw new AssertionError(); });
            return null;
        });
        await("The view must render", () -> !view.isLatencyIdle());
        FractalScene scene = fx(view::sceneSnapshot);
        double width = fx(view::getWidth);
        fx(() -> { item("View", "Open Second View").fire(); return null; });
        assertEquals(0, created.get(), "Refusal comes before anything is created");
        assertEquals(List.of(view), views());
        assertEquals(scene, fx(view::sceneSnapshot));
        assertEquals(width, fx(view::getWidth));
        assertFalse(fx(view::isLatencyIdle), "The running render continues");
        assertTrue(fx(view::canUndo));
    }

    @Test
    void failedCreationReturnsToTheOriginalView() throws Exception {
        FractalView view = views().getFirst();
        FractalScene scene = fx(view::sceneSnapshot);
        fx(() -> {
            main.setSecondViewFactory(() -> { throw new IllegalStateException("Expected by the test"); });
            item("View", "Open Second View").fire();
            return null;
        });
        assertEquals(List.of(view), views());
        assertSame(view, active());
        assertEquals(scene, fx(view::sceneSnapshot));
        fx(() -> { view.zoom(true); return null; });
        awaitIdle(view);
        assertNotEquals(scene, fx(view::sceneSnapshot));
    }

    @Test
    void theActiveSceneIsRestoredAfterRestart() throws Exception {
        FractalView right = open();
        fx(() -> { right.setFractal(FractalPreset.TRICORN); return null; });
        awaitIdle(right);
        FractalScene scene = fx(right::sceneSnapshot);
        fx(() -> { main.close(); return null; });
        assertEquals(scene, session.load().orElseThrow());
    }

    @Test
    void loadingOneViewDoesNotCoverTheOther() throws Exception {
        open();
        FractalView right = active();
        fx(() -> { right.applyScene(ENDLESS); return null; });
        // Two pulses are enough for the native material to attach in a single view.
        for (int pulse = 0; pulse < 3; pulse++) awaitPulse();
        assertTrue(fx(() -> right.getChildren().stream().filter(LoadingScreen.class::isInstance)
                .map(LoadingScreen.class::cast).noneMatch(LoadingScreen::hasNativeMaterial)));
    }

    @Test
    void theParameterMapBelongsToOneViewAndClosesWithIt() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = open();
        for (FractalView view : List.of(left, right)) {
            fx(() -> { view.setFractal(FractalPreset.JULIA); return null; });
            awaitIdle(view);
        }
        fx(() -> { item("Render", JuliaExplorer.TITLE).fire(); return null; });
        JuliaExplorer rightMap = map();
        assertSame(right, rightMap.view());
        awaitIdle(right);

        press(left);
        fx(() -> { left.setFractal(FractalPreset.MANDELBROT); return null; });
        awaitIdle(left);
        assertTrue(fx(rightMap::isShowing), "Another fractal in the left view must not close the right view's map");
        fx(() -> { left.setFractal(FractalPreset.JULIA); return null; });
        awaitIdle(left);
        fx(() -> { item("Render", JuliaExplorer.TITLE).fire(); return null; });
        assertFalse(fx(rightMap::isShowing));
        JuliaExplorer leftMap = map();
        assertSame(left, leftMap.view());

        press(left);
        fx(() -> { item("View", "Close Active View").fire(); return null; });
        assertFalse(fx(leftMap::isShowing));
        assertEquals(List.of(right), views());
        awaitIdle(right);
    }

    @Test
    void aClosedViewWithAParameterMapIsReleased() throws Exception {
        WeakReference<FractalView> closed = openMapAndCloseSecondView();
        await("The closed view must become unreachable", () -> {
            System.gc();
            return closed.get() == null;
        });
    }

    /** Keeps strong references out of the frame of the test that waits for the collection. */
    private WeakReference<FractalView> openMapAndCloseSecondView() throws Exception {
        FractalView right = openJuliaMap();
        fx(() -> { item("View", "Close Active View").fire(); return null; });
        awaitIdle(views().getFirst());
        return new WeakReference<>(right);
    }

    @Test
    void viewsShareOneExportAndOneFramePreview() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = open();
        var job = JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform());
        var endless = new JuliaVideoExportSettings.Draft(5, 0, 0, 0, "640", "480", "600", "20", "20");
        Path first = directory.resolve("first.gif");
        Path second = directory.resolve("second.gif");
        fx(() -> {
            var exporting = left.juliaVideoExport(stage);
            var refused = right.juliaVideoExport(stage);
            exporting.start(job, endless, first);
            refused.start(job, endless, second);
            refused.previewFrame(job, 0);
            assertTrue(left.isExportingVideo());
            assertFalse(right.isExportingVideo());
            assertEquals(1, windowsTitled(JuliaVideoExportSettings.TITLE));
            assertEquals(0, windowsTitled(JuliaVideoFrameWindow.TITLE));
            // The view without the export can close; the export continues.
            item("View", "Close Active View").fire();
            assertEquals(List.of(left), ((ComparisonPane) main.getCenter()).views());
            assertTrue(left.isExportingVideo());
            left.juliaVideoExport(stage).close();
            return null;
        });
        await("The cancelled export must end", () -> !left.isExportingVideo());
        assertFalse(Files.exists(first));
        assertFalse(Files.exists(second));
    }

    @Test
    void closingAViewClosesTheResultsOfAllItsExports() throws Exception {
        FractalView right = open();
        var job = JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform());
        var quick = new JuliaVideoExportSettings.Draft(5, 0, 0, 0, "32", "24", "0.1", "20", "20");
        for (String name : List.of("first.gif", "second.gif")) {
            fx(() -> { right.juliaVideoExport(stage).start(job, quick, directory.resolve(name)); return null; });
            await("The export must finish", () -> !right.isExportingVideo());
            assertTrue(Files.exists(directory.resolve(name)));
            assertEquals(1, fx(() -> windowsTitled(JuliaVideoExportSettings.TITLE)), "A new export replaces the last result");
        }
        fx(() -> { item("View", "Close Active View").fire(); return null; });
        assertEquals(0, fx(() -> windowsTitled(JuliaVideoExportSettings.TITLE)));
    }

    @Test
    void aCancelledExportKeepsTheViewChosenMeanwhile() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = open();
        press(left);
        var job = JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform());
        var endless = new JuliaVideoExportSettings.Draft(5, 0, 0, 0, "640", "480", "600", "20", "20");
        fx(() -> { left.juliaVideoExport(stage).start(job, endless, directory.resolve("Julia.gif")); return null; });
        awaitPulse();
        press(right);
        fx(() -> { stage.requestFocus(); return null; });
        await("The main window must have focus", stage::isFocused);
        assertSame(right, active());
        fx(() -> {
            var progress = javafx.stage.Window.getWindows().stream()
                    .map(window -> window.getScene().getRoot())
                    .filter(root -> root.lookup("#video-export-progress-status") != null)
                    .map(javafx.scene.control.DialogPane.class::cast).findFirst().orElseThrow();
            ((javafx.scene.control.Button) progress.lookupButton(javafx.scene.control.ButtonType.CANCEL)).fire();
            return null;
        });
        await("The cancelled export must close its window",
                () -> !left.isExportingVideo() && windowsTitled(JuliaVideoExportSettings.TITLE) == 0);
        awaitPulse();
        assertTrue(fx(stage::isFocused));
        assertSame(right, active());
        assertSame(right, fx(() -> stage.getScene().getFocusOwner()));
    }

    @Test
    void closingAViewClosesItsFramePreviewOnly() throws Exception {
        FractalView left = views().getFirst();
        FractalView right = open();
        var job = JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform());
        fx(() -> {
            right.juliaVideoExport(stage).previewFrame(job, 0);
            left.juliaVideoExport(stage).previewFrame(job, 1);
            assertEquals(1, windowsTitled(JuliaVideoFrameWindow.TITLE), "Both views use one preview");
            item("View", "Close Active View").fire();
            assertEquals(1, windowsTitled(JuliaVideoFrameWindow.TITLE), "The preview belongs to the left view");
            left.juliaVideoExport(stage).close();
            assertEquals(0, windowsTitled(JuliaVideoFrameWindow.TITLE));
            return null;
        });
    }

    @Test
    void closingOneViewLeavesRecoveryToTheMainWindow() throws Exception {
        Path recovery = session.path().resolveSibling("last-julia.fljp");
        Files.writeString(recovery, "earlier recovery");
        FractalView right = openJuliaMap();
        JuliaParameters point = new JuliaParameters(-0.62, 0.38);
        fx(() -> {
            // Entering Path makes this scene part of the project.
            ((javafx.scene.control.ToggleButton) mapOnFx().getScene().lookup("#julia-mode-path")).fire();
            right.juliaVideoPathDraft().add(point);
            item("View", "Close Active View").fire();
            return null;
        });
        awaitRecoveryWriters();
        assertEquals("earlier recovery", Files.readString(recovery));

        fx(() -> { main.close(); return null; });
        awaitRecoveryWriters();
        assertEquals(List.of(point), JuliaVideoProject.read(recovery).points(), "The closed view's draft is kept");
    }

    @Test
    void theActiveViewsProjectWinsRecovery() throws Exception {
        FractalView left = views().getFirst();
        fx(() -> { left.setFractal(FractalPreset.JULIA); return null; });
        awaitIdle(left);
        FractalView right = open();
        JuliaParameters leftPoint = new JuliaParameters(-0.62, 0.38);
        fx(() -> {
            for (FractalView view : List.of(left, right)) view.juliaVideoExport(stage);
            left.juliaVideoPathDraft().add(leftPoint);
            right.juliaVideoPathDraft().add(new JuliaParameters(0.285, 0.01));
            return null;
        });
        press(left);
        fx(() -> { main.close(); return null; });
        awaitRecoveryWriters();
        assertEquals(List.of(leftPoint),
                JuliaVideoProject.read(session.path().resolveSibling("last-julia.fljp")).points());
    }

    private static void awaitRecoveryWriters() throws Exception {
        await("Recovery must be written", () -> Thread.getAllStackTraces().keySet().stream()
                .noneMatch(thread -> thread.getName().startsWith("Julia project writer-")));
    }

    private static long windowsTitled(String title) {
        return javafx.stage.Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                .filter(window -> title.equals(window.getTitle())).count();
    }

    /** Opens a second view on a Julia scene with its parameter map. */
    private FractalView openJuliaMap() throws Exception {
        FractalView right = open();
        fx(() -> { right.setFractal(FractalPreset.JULIA); return null; });
        awaitIdle(right);
        fx(() -> { item("Render", JuliaExplorer.TITLE).fire(); return null; });
        awaitIdle(right);
        return right;
    }

    private static JuliaExplorer map() throws Exception {
        return fx(ComparisonViewsFxTest::mapOnFx);
    }

    private static JuliaExplorer mapOnFx() {
        return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
    }

    private FractalView open() throws Exception {
        fx(() -> { item("View", "Open Second View").fire(); return null; });
        List<FractalView> views = views();
        assertEquals(2, views.size());
        await("Both views must be laid out", () -> views.stream().allMatch(view -> view.getWidth() == 319));
        for (FractalView view : views) awaitIdle(view);
        return views.getLast();
    }

    private static void press(FractalView view) throws Exception {
        fx(() -> {
            var at = view.localToScene(view.getWidth() / 2, view.getHeight() / 2);
            for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED)) {
                Event.fireEvent(view, new MouseEvent(type, at.getX(), at.getY(), 0, 0, MouseButton.PRIMARY, 1,
                        false, false, false, false, type == MouseEvent.MOUSE_PRESSED,
                        false, false, false, false, true, null));
            }
            return null;
        });
    }

    private static void scroll(FractalView view, boolean inertia) throws Exception {
        fx(() -> {
            var at = view.localToScene(view.getWidth() / 2, view.getHeight() / 2);
            Event.fireEvent(view, new ScrollEvent(ScrollEvent.SCROLL, at.getX(), at.getY(), 0, 0,
                    false, false, false, false, false, inertia, 5, 0, 5, 0,
                    ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
            return null;
        });
    }

    private List<FractalView> views() throws Exception {
        return fx(() -> ((ComparisonPane) main.getCenter()).views());
    }

    private FractalView active() throws Exception {
        return fx(() -> ((ComparisonPane) main.getCenter()).active());
    }

    /** A menu command by its path, for example a palette inside a submenu. */
    private MenuItem item(String menu, String... path) {
        List<? extends MenuItem> items = ((MainMenuBar) main.getTop()).getMenus();
        MenuItem found = find(items, menu);
        for (String title : path) found = find(((javafx.scene.control.Menu) found).getItems(), title);
        return found;
    }

    private static MenuItem find(List<? extends MenuItem> items, String title) {
        return items.stream().filter(item -> title.equals(item.getText())).findFirst().orElseThrow();
    }

    private static long liveWorkers() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().startsWith("fractal-worker-")).count();
    }

    private static void awaitIdle(FractalView view) throws Exception {
        await("The view did not become idle", () -> view.isLatencyIdle() && view.hasCompletedFrame());
    }

    private static void awaitPulse() throws Exception {
        CountDownLatch pulse = new CountDownLatch(1);
        fx(() -> {
            new javafx.animation.AnimationTimer() {
                @Override public void handle(long now) { stop(); pulse.countDown(); }
            }.start();
            return null;
        });
        assertTrue(pulse.await(5, TimeUnit.SECONDS));
    }

    private static void await(String message, BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!fx(condition::getAsBoolean)) {
            assertTrue(System.nanoTime() < deadline, message);
            Thread.sleep(5);
        }
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }
}
