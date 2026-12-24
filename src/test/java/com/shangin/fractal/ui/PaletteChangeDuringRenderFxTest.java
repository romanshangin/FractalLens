package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.ColorStop;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.controller.FractalRenderController;
import com.shangin.fractal.controller.RenderStatus;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.PreciseComplex;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.*;
import com.shangin.fractal.scene.*;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** A palette chosen during an ordinary CPU render must reach the completed frame without mixing with the previous one. */
@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
class PaletteChangeDuringRenderFxTest {

    private static final Viewport ZOOMED = new Viewport(
            new PreciseComplex(new BigDecimal("-0.745"), new BigDecimal("0.11")), new BigDecimal("0.02"));

    @BeforeAll
    static void start() throws Exception {
        var ready = new CountDownLatch(1);
        Platform.startup(() -> { Platform.setImplicitExit(false); ready.countDown(); });
        assertTrue(ready.await(15, TimeUnit.SECONDS));
    }

    @AfterAll
    static void stop() { Platform.exit(); }

    @ParameterizedTest
    @CsvSource({"BASE_ONLY,false", "BASE_ONLY,true", "FAST,false", "FAST,true", "REFINED,false", "REFINED,true"})
    void theCompletedFrameUsesThePaletteChosenDuringItsRender(InteractiveRenderMode mode, boolean custom)
            throws Exception {
        try (var window = new Window(mode)) {
            window.startHeldRender(() -> window.view.applyScene(window.view.sceneSnapshot().withViewport(ZOOMED)));
            window.changePalette(custom);
            window.backend.release();
            window.awaitComplete();
            window.assertShowsStandaloneRender();
        }
    }

    @Test
    void theRestartedRenderShowsNoPixelsOfThePreviousPalette() throws Exception {
        try (var window = new Window(InteractiveRenderMode.BASE_ONLY)) {
            window.startHeldRender(() -> window.view.applyScene(window.view.sceneSnapshot().withViewport(ZOOMED)));
            window.awaitProgressPixels();
            window.startHeldRender(() -> window.view.setPalette(PalettePreset.FIRE));
            window.awaitProgressPixels();
            int[] partial = fx(() -> pixels(window.progressImage()));
            window.backend.release();
            window.awaitComplete();
            int[] expected = window.assertShowsStandaloneRender();
            for (int i = 0; i < partial.length; i++) {
                if (partial[i] != 0) assertEquals(expected[i], partial[i], "Partial pixel " + i);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"BASE_ONLY,false", "FAST,false", "REFINED,false", "BASE_ONLY,true"})
    void nothingVisibleKeepsThePreviousPaletteWhileTheFrameIsCalculated(InteractiveRenderMode mode, boolean histogram)
            throws Exception {
        try (var window = new Window(mode)) {
            if (histogram) {
                fx(() -> { window.view.setHistogramColoring(true); return null; });
                window.awaitComplete();
            }
            // The second zoom keeps the partial first one visible above the completed frame.
            window.startHeldRender(() -> window.view.applyScene(window.view.sceneSnapshot().withViewport(
                    new Viewport(ZOOMED.center(), new BigDecimal("0.04")))));
            if (mode != InteractiveRenderMode.REFINED) window.awaitProgressPixels();
            window.startHeldRender(() -> window.view.applyScene(window.view.sceneSnapshot().withViewport(ZOOMED)));
            assertTrue(fx(window::showsIce), "The fixture must show the previous palette before the change");
            window.startHeldRender(() -> {
                window.view.setPalette(PalettePreset.FIRE);
                assertFalse(window.showsIce(), "The change must reach every visible image at once");
            });
            if (mode != InteractiveRenderMode.REFINED) window.awaitProgressPixels();
            assertFalse(fx(window::showsIce));
            window.backend.release();
            window.awaitCompleteWithoutIce();
            window.assertShowsStandaloneRender();
        }
    }

    @ParameterizedTest
    @CsvSource({"FAST", "REFINED"})
    void aPaletteChangeDuringAntialiasingNeverMixesPalettes(InteractiveRenderMode mode) throws Exception {
        try (var window = new Window(mode)) {
            window.enlarge();
            fx(() -> { window.view.applyScene(window.view.sceneSnapshot().withViewport(ZOOMED)); return null; });
            await(() -> fx(() -> {
                var frame = (RenderFrame) field(field(window.view, "renderController"), "activeFrame");
                boolean antialiasing = (boolean) field(window.view, "rendering") && frame.isComplete()
                        && (mode == InteractiveRenderMode.REFINED ? window.progressImage() != null
                        : window.surface.completedRender().frame() == frame);
                if (antialiasing) {
                    window.view.setPalette(PalettePreset.FIRE);
                    assertFalse(window.showsIce());
                }
                return antialiasing;
            }));
            window.awaitCompleteWithoutIce();
            window.assertShowsStandaloneRender();
        }
    }

    /** The settled point's exact frame is on screen but still antialiased when a zoom replaces its render. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aZoomFromASettledMapPointKeepsNoPreviousPalette(boolean mapOpen) throws Exception {
        try (var window = new Window(InteractiveRenderMode.FAST)) {
            window.enlarge();
            fx(() -> {
                window.view.applyScene(FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE)
                        .withAntialiasing(window.view.sceneSnapshot().antialiasing()));
                return null;
            });
            window.awaitComplete();
            JuliaExplorer map = mapOpen ? fx(() -> {
                var explorer = new JuliaExplorer(window.stage, window.view);
                explorer.show();
                window.view.startJuliaExplorerRender();
                assertTrue(window.view.explorerOnCpu());
                return explorer;
            }) : null;
            try {
                var point = JuliaExplorer.point(143, 90);
                fx(() -> {
                    if (map == null) {
                        window.view.settleExplorerPoint(point);
                        return null;
                    }
                    var root = map.map();
                    root.fireEvent(JuliaGpuModeFxTest.pointer(root, MouseEvent.MOUSE_PRESSED, 100, 90, true, false, false));
                    root.fireEvent(JuliaGpuModeFxTest.pointer(root, MouseEvent.MOUSE_DRAGGED, 163, 90, true, false, false));
                    root.fireEvent(JuliaGpuModeFxTest.pointer(root, MouseEvent.MOUSE_RELEASED, 143, 90, false, false, false));
                    return null;
                });
                await(() -> fx(() -> {
                    var completed = window.surface.completedRender();
                    return completed != null && completed.scene().juliaParameters().equals(point);
                }));
                window.startHeldRender(() -> {
                    try {
                        assertNotNull(field(window.view, "pendingExactPoint"), "The point must still be antialiased");
                    } catch (Exception error) {
                        throw new AssertionError(error);
                    }
                    var scene = window.view.sceneSnapshot();
                    window.view.applyScene(scene.withViewport(
                            new Viewport(scene.viewport().center(), new BigDecimal("0.5"))));
                });
                assertTrue(fx(window::showsIce));
                window.startHeldRender(() -> {
                    window.view.setPalette(PalettePreset.FIRE);
                    assertFalse(window.showsIce(), "The change must reach every visible image at once");
                });
                window.backend.release();
                window.awaitCompleteWithoutIce();
                window.assertShowsStandaloneRender();
            } finally {
                if (map != null) fx(() -> { map.close(); return null; });
            }
        }
    }

    /** A steep palette samples more candidates of the completed frame; a smoother one needs none of them. */
    @Test
    void aSmootherPaletteReplacesTheSamplingPassOfASteeperOne() throws Exception {
        try (var window = new Window(InteractiveRenderMode.FAST)) {
            window.enlarge();
            fx(() -> { window.view.applyScene(window.view.sceneSnapshot().withViewport(ZOOMED)); return null; });
            window.awaitComplete();
            var steep = List.of(new ColorStop(0, 0xFF000010), new ColorStop(0.3, 0xFF001060),
                    new ColorStop(0.305, 0xFF80C0FF), new ColorStop(1, 0xFF0020A0));
            fx(() -> { window.view.setPaletteStops(steep); return null; });
            await(() -> fx(() -> {
                boolean sampling = (boolean) field(window.view, "rendering")
                        && window.surface.completedRender().scene().coloring().paletteStops().equals(steep);
                if (sampling) window.view.setPalette(PalettePreset.FIRE);
                return sampling;
            }));
            await(() -> fx(() -> window.view.isLatencyIdle() && window.surface.completedRender().scene().coloring()
                    .paletteStops().equals(PalettePreset.FIRE.stops())));
            window.assertShowsStandaloneRender(1);
        }
    }

    @Test
    void theLatestOfSeveralPaletteChangesWins() throws Exception {
        try (var window = new Window(InteractiveRenderMode.FAST)) {
            window.startHeldRender(() -> window.view.applyScene(window.view.sceneSnapshot().withViewport(ZOOMED)));
            fx(() -> {
                window.view.setPalette(PalettePreset.OCEAN);
                window.view.setPaletteStops(PalettePreset.ICE.stops(), 0xFF102030);
                window.view.setPalette(PalettePreset.FIRE);
                return null;
            });
            window.backend.release();
            window.awaitComplete();
            window.assertShowsStandaloneRender();
        }
    }

    @Test
    void theRestartedRenderKeepsTheIterationLimitOfAResize() throws Exception {
        try (var window = new Window(InteractiveRenderMode.BASE_ONLY)) {
            fx(() -> { window.view.applyScene(window.view.sceneSnapshot().withViewport(ZOOMED)); return null; });
            window.awaitComplete();
            int limit = fx(() -> window.surface.completedRender().frame().request().maxIterations());
            window.startHeldRender(() -> window.stage.setHeight(window.stage.getHeight() * 3));
            window.changePalette(false);
            window.backend.release();
            window.awaitComplete();
            var completed = fx(window.surface::completedRender);
            assertEquals(limit, completed.frame().request().maxIterations());
            assertEquals(PalettePreset.FIRE.stops(), completed.scene().coloring().paletteStops());
        }
    }

    @ParameterizedTest
    @CsvSource({"BASE_ONLY", "FAST", "REFINED"})
    void aCompletedFrameIsRecoloredWithoutRecalculation(InteractiveRenderMode mode) throws Exception {
        try (var window = new Window(mode)) {
            int calls = window.backend.calls.get();
            RenderFrame frame = fx(() -> window.surface.completedRender().frame());
            window.changePalette(false);
            await(() -> fx(() -> window.surface.completedRender().scene().coloring()
                    .equals(window.view.sceneSnapshot().coloring())));
            window.awaitComplete();
            assertEquals(calls, window.backend.calls.get());
            assertSame(frame, fx(() -> window.surface.completedRender().frame()));
            // Recoloring looks colors up by phase, which may round a channel differently.
            window.assertShowsStandaloneRender(1);
        }
    }

    private static final class Window implements AutoCloseable {
        final HeldBackend backend = new HeldBackend();
        Stage stage;
        FractalView view;
        FractalSurface surface;

        Window(InteractiveRenderMode mode) throws Exception {
            var scene = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE)
                    .withAntialiasing(new AntialiasSettings(mode));
            fx(() -> {
                view = new FractalView(scene, false, new FractalRenderService(backend));
                view.setWidePreviewSettings(WidePreviewSettings.DISABLED);
                surface = (FractalSurface) field(view, "fractalSurface");
                stage = new Stage();
                stage.setScene(new Scene(view, 240, 160));
                stage.show();
                return null;
            });
            awaitComplete();
        }

        /** Runs an action whose render stops after part of the frame has been calculated. */
        void startHeldRender(Runnable action) throws Exception {
            var held = backend.hold();
            fx(() -> { action.run(); return null; });
            assertTrue(held.await(15, TimeUnit.SECONDS), "The render must stop part way");
            assertTrue(fx(() -> (boolean) field(view, "rendering")));
        }

        void changePalette(boolean custom) throws Exception {
            fx(() -> {
                if (custom) view.setPaletteStops(PalettePreset.FIRE.stops(), 0xFF204060);
                else view.setPalette(PalettePreset.FIRE);
                return null;
            });
        }

        void awaitComplete() throws Exception {
            await(() -> fx(() -> view.isLatencyIdle() && view.hasExportableFrame()));
        }

        /** Makes the antialiasing pass long enough to change the palette while it runs. */
        void enlarge() throws Exception {
            int width = fx(surface::renderWidth);
            fx(() -> { stage.setWidth(1200); stage.setHeight(800); return null; });
            await(() -> fx(() -> surface.renderWidth() > width));
            awaitComplete();
        }

        /** Whether any visible pixel is bluer than red, which no Fire color or blend of them is. */
        boolean showsIce() {
            for (int pixel : pixels(surface.snapshot(null, null))) {
                if ((pixel & 0xFF) > (pixel >>> 16 & 0xFF) + 2) return true;
            }
            return false;
        }

        void awaitCompleteWithoutIce() throws Exception {
            await(() -> fx(() -> {
                assertFalse(showsIce(), "A visible pixel keeps the previous palette");
                return view.isLatencyIdle() && view.hasExportableFrame();
            }));
        }

        Image progressImage() throws Exception { return ((ImageView) field(surface, "progressiveImageView")).getImage(); }

        void awaitProgressPixels() throws Exception {
            await(() -> fx(() -> {
                Image image = progressImage();
                if (image == null) return false;
                for (int pixel : pixels(image)) if (pixel != 0) return true;
                return false;
            }));
        }

        /** Compares the visible pixels with a separate CPU render of the current scene and returns them. */
        int[] assertShowsStandaloneRender() throws Exception { return assertShowsStandaloneRender(0); }

        int[] assertShowsStandaloneRender(int channelTolerance) throws Exception {
            var scene = fx(view::sceneSnapshot);
            assertEquals(PalettePreset.FIRE.stops(), scene.coloring().paletteStops());
            assertEquals(scene, fx(() -> surface.completedRender().scene()));
            int width = fx(surface::renderWidth), height = fx(surface::renderHeight);
            var defaultViewport = fx(() -> ((FractalCamera) field(view, "camera"))
                    .defaultViewport((int) view.getWidth(), (int) view.getHeight()));
            var status = new AtomicReference<RenderStatus>();
            var reference = fx(FractalSurface::new);
            var controller = fx(() -> new FractalRenderController(reference,
                    new FractalRenderService(new DirectDoubleRenderBackend())));
            try {
                fx(() -> {
                    controller.setWidePreviewSettings(WidePreviewSettings.DISABLED);
                    controller.setOnRenderStatusChanged(status::set);
                    reference.resize(width, height);
                    reference.resizeBuffer(width, height);
                    controller.render(scene, new RenderTarget(width, height, RenderPriority.center()), defaultViewport);
                    return null;
                });
                await(() -> status.get().state() == RenderStatus.State.COMPLETE);
                int[] expected = fx(() -> pixels(visibleImage(reference)));
                int[] actual = fx(() -> pixels(visibleImage(surface)));
                if (channelTolerance == 0) assertArrayEquals(expected, actual);
                assertEquals(expected.length, actual.length);
                for (int i = 0; i < expected.length; i++) {
                    for (int shift = 0; shift < 32; shift += 8) {
                        assertEquals(expected[i] >>> shift & 0xFF, actual[i] >>> shift & 0xFF, channelTolerance,
                                "Pixel " + i);
                    }
                }
                return expected;
            } finally {
                fx(() -> { controller.close(); return null; });
            }
        }

        @Override public void close() throws Exception {
            backend.release();
            fx(() -> { view.close(); stage.close(); return null; });
        }
    }

    /** Direct CPU rendering that can stop after its first tile until released or cancelled. */
    private static final class HeldBackend implements RenderBackend {
        private record Hold(CountDownLatch reached, CountDownLatch released) {}

        private final DirectDoubleRenderBackend direct = new DirectDoubleRenderBackend();
        private final AtomicReference<Hold> current = new AtomicReference<>();
        final AtomicInteger calls = new AtomicInteger();

        CountDownLatch hold() {
            var hold = new Hold(new CountDownLatch(1), new CountDownLatch(1));
            current.set(hold);
            return hold.reached();
        }

        void release() {
            Hold hold = current.getAndSet(null);
            if (hold != null) hold.released().countDown();
        }

        @Override
        public RenderFrame render(RenderFrame frame, BooleanSupplier cancelled, Consumer<RenderRegion> region,
                                  Consumer<TileTimingStats> timings) throws InterruptedException {
            calls.incrementAndGet();
            Hold hold = current.get();
            if (hold == null) return direct.render(frame, cancelled, region, timings);
            return direct.render(frame, cancelled, ready -> {
                region.accept(ready);
                if (!frame.isComplete()) hold.reached().countDown();
                try {
                    while (!hold.released().await(5, TimeUnit.MILLISECONDS) && !cancelled.getAsBoolean()) {
                        Thread.onSpinWait();
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }, timings);
        }

        @Override public boolean supports(RenderJob job) { return direct.supports(job); }
        @Override public void close() { direct.close(); }
    }

    private static Image visibleImage(FractalSurface surface) {
        return ((ImageView) surface.getChildrenUnmodifiable().getFirst()).getImage();
    }

    private static int[] pixels(Image image) {
        int width = (int) image.getWidth(), height = (int) image.getHeight();
        int[] pixels = new int[width * height];
        image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
        return pixels;
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!condition.call()) {
            assertTrue(System.nanoTime() < deadline, "Condition not reached");
            Thread.sleep(5);
        }
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }

    private static Object field(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
}
