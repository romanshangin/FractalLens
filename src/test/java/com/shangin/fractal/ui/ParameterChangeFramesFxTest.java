package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.PreciseComplex;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.*;
import com.shangin.fractal.scene.*;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** No visible frame combines two Julia constants, Nova relaxations, Lyapunov sequences, fern clouds or L-systems; other changes stay progressive. */
@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
@Tag("parallel-desktop")
class ParameterChangeFramesFxTest {

    @BeforeAll
    static void start() throws Exception {
        var ready = new CountDownLatch(1);
        Platform.startup(() -> { Platform.setImplicitExit(false); ready.countDown(); });
        assertTrue(ready.await(15, TimeUnit.SECONDS));
    }

    @AfterAll
    static void stop() { Platform.exit(); }

    @ParameterizedTest
    @EnumSource(InteractiveRenderMode.class)
    void switchingToMagnetNeverExposesPixelsFromBothSets(InteractiveRenderMode mode) throws Exception {
        try (var window = new Window(FractalPreset.MANDELBROT, mode)) {
            window.assertReplacedWithoutMixing(() -> window.view.setFractal(FractalPreset.MAGNET_I_V1), mode);
            assertEquals(FractalPreset.MAGNET_I_V1, fx(window.view::sceneSnapshot).fractal());
        }
    }

    @ParameterizedTest
    @CsvSource({
            "NOVA_CUBIC_V1,BASE_ONLY", "NOVA_CUBIC_V1,FAST", "NOVA_CUBIC_V1,REFINED",
            "JULIA,BASE_ONLY", "JULIA,FAST", "JULIA,REFINED", "BURNING_SHIP_JULIA,BASE_ONLY",
            "LYAPUNOV_V1,BASE_ONLY", "LYAPUNOV_V1,FAST", "LYAPUNOV_V1,REFINED",
            "BARNSLEY_FERN_V1,BASE_ONLY", "BARNSLEY_FERN_V1,FAST", "BARNSLEY_FERN_V1,REFINED",
            "L_SYSTEM_V1,BASE_ONLY", "L_SYSTEM_V1,FAST", "L_SYSTEM_V1,REFINED"})
    void anAppliedParameterNeverMixesWithThePreviousFrame(FractalPreset fractal, InteractiveRenderMode mode)
            throws Exception {
        try (var window = new Window(fractal, mode)) {
            window.assertReplacedWithoutMixing(() -> window.applyOtherParameter(), mode);
        }
    }

    @ParameterizedTest
    @EnumSource(value = FractalPreset.class, names = {"NOVA_CUBIC_V1", "JULIA", "LYAPUNOV_V1", "BARNSLEY_FERN_V1",
            "L_SYSTEM_V1"})
    void undoRedoAndSceneReplacementNeverMixParameters(FractalPreset fractal) throws Exception {
        try (var window = new Window(fractal, InteractiveRenderMode.BASE_ONLY)) {
            FractalScene original = fx(window.view::sceneSnapshot);
            fx(() -> { window.applyOtherParameter(); return null; });
            window.awaitComplete();
            window.dropCachedFrames();
            window.assertReplacedWithoutMixing(window.view::undoScene, InteractiveRenderMode.BASE_ONLY);
            window.dropCachedFrames();
            window.assertReplacedWithoutMixing(window.view::redoScene, InteractiveRenderMode.BASE_ONLY);
            window.dropCachedFrames();
            // Bookmarks, shared presets and Interesting Places replace the scene this way.
            window.assertReplacedWithoutMixing(() -> window.view.applyScene(original), InteractiveRenderMode.BASE_ONLY);
        }
    }

    @Test
    void aSecondChangeDuringTheRenderStaysCovered() throws Exception {
        try (var window = new Window(FractalPreset.NOVA_CUBIC_V1, InteractiveRenderMode.BASE_ONLY)) {
            window.startHeldRender(() -> window.applyOtherParameter());
            window.awaitProgressPixels();
            window.startHeldRender(() -> window.view.setNovaParameters(new NovaParameters(0.7)));
            window.awaitProgressPixels();
            assertTrue(fx(window::covered));
            window.backend.release();
            window.awaitComplete();
            assertFalse(fx(window::covered));
        }
    }

    @Test
    void aFailedRenderShowsOnlyThePreviousFrameAndTheNextRenderIsCovered() throws Exception {
        try (var window = new Window(FractalPreset.JULIA, InteractiveRenderMode.BASE_ONLY)) {
            int[] before = fx(window::canvas);
            window.startHeldRender(() -> window.applyOtherParameter());
            window.awaitProgressPixels();
            window.backend.fail();
            await(() -> fx(() -> window.badge().getText().contains("Failed")));
            assertFalse(fx(window::covered), "A failure must not leave the loading screen");
            assertArrayEquals(before, fx(window::canvas), "Only the complete previous frame may remain");

            window.dropCachedFrames();
            window.startHeldRender(() -> window.view.zoom(true));
            window.awaitProgressPixels();
            assertTrue(fx(window::covered), "The previous constant's frame must not preview the new one");
            window.backend.release();
            window.awaitComplete();
            assertFalse(fx(window::covered));
        }
    }

    /** On a CPU map, leaving a transient path frame renders the committed point progressively. */
    @Test
    void returningFromAPathFrameToTheCommittedPointNeverMixesParameters() throws Exception {
        try (var window = new Window(FractalPreset.JULIA, InteractiveRenderMode.BASE_ONLY)) {
            JuliaExplorer map = fx(() -> {
                var explorer = new JuliaExplorer(window.stage, window.view);
                explorer.show();
                window.view.startJuliaExplorerRender();
                assertTrue(window.view.explorerOnCpu());
                return explorer;
            });
            try {
                var point = new JuliaParameters(-0.4, 0.156);
                fx(() -> { window.view.renderExplorerPoint(point); return null; });
                await(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsApproximateJuliaPoint(point)));
                assertFalse(fx(window::covered), "Map frames replace each other whole and need no cover");
                window.dropCachedFrames();
                window.assertReplacedWithoutMixing(window.view::restoreAfterJuliaVideoPreview,
                        InteractiveRenderMode.BASE_ONLY);
            } finally {
                fx(() -> { map.close(); return null; });
            }
        }
    }

    @ParameterizedTest
    @EnumSource(value = FractalPreset.class, names = {"NOVA_CUBIC_V1", "JULIA"})
    void navigationAndColorsKeepThePreviousFrameAsAPreview(FractalPreset fractal) throws Exception {
        try (var window = new Window(fractal, InteractiveRenderMode.BASE_ONLY)) {
            Viewport viewport = fx(() -> window.view.sceneSnapshot().viewport());
            window.assertKeepsPreview(() -> window.view.zoom(true));
            window.assertKeepsPreview(() -> window.view.setCenter(
                    viewport.center().real().add(new BigDecimal("0.1")), viewport.center().imaginary()));
            window.assertKeepsPreview(() -> window.view.applyScene(window.view.sceneSnapshot().withViewport(
                    new Viewport(new PreciseComplex(new BigDecimal("0.2"), new BigDecimal("0.1")),
                            new BigDecimal("1.5")))));
            window.assertKeepsPreview(() -> window.view.setOrbitTrap(OrbitTrap.POINT));
            fx(() -> {
                window.view.setOrbitTrap(OrbitTrap.NONE);
                return null;
            });
            window.awaitComplete();
            fx(() -> {
                window.view.setPalette(PalettePreset.FIRE);
                assertFalse(window.covered(), "Recoloring keeps the frame on screen");
                return null;
            });
            window.awaitComplete();
        }
    }

    private static final class Window implements AutoCloseable {
        final HeldBackend backend = new HeldBackend();
        Stage stage;
        FractalView view;
        FractalSurface surface;

        Window(FractalPreset fractal, InteractiveRenderMode mode) throws Exception {
            var scene = FractalScene.create(fractal, PalettePreset.ICE).withAntialiasing(new AntialiasSettings(mode));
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

        void applyOtherParameter() {
            if (view.sceneSnapshot().fractal() == FractalPreset.NOVA_CUBIC_V1) {
                view.setNovaParameters(new NovaParameters(1.5));
            } else if (view.sceneSnapshot().fractal() == FractalPreset.LYAPUNOV_V1) {
                view.setLyapunovParameters(new LyapunovParameters("BBBBBBAAAAAA", 200, 400));
            } else if (view.sceneSnapshot().fractal() == FractalPreset.BARNSLEY_FERN_V1) {
                view.setFernParameters(new FernParameters(2_000, 2));
            } else if (view.sceneSnapshot().fractal() == FractalPreset.L_SYSTEM_V1) {
                view.setLSystemParameters(new LSystemParameters("F--F--F", "F=F+F--F+F", 6, 60, 0));
            } else {
                view.setJuliaParameters(new JuliaParameters(-0.4, 0.156));
            }
        }

        /** Runs an action whose render stops after part of the frame has been calculated. */
        void startHeldRender(Runnable action) throws Exception {
            var held = backend.hold();
            fx(() -> { action.run(); return null; });
            assertTrue(held.await(15, TimeUnit.SECONDS), "The render must stop part way");
        }

        void assertReplacedWithoutMixing(Runnable change, InteractiveRenderMode mode) throws Exception {
            int[] before = fx(this::canvas);
            startHeldRender(change);
            if (mode != InteractiveRenderMode.REFINED) awaitProgressPixels();
            int[] partial = fx(this::canvas);
            boolean covered = fx(this::covered);
            backend.release();
            boolean[] revealedEarly = new boolean[1];
            await(() -> fx(() -> {
                revealedEarly[0] |= !covered() && (surface.completedRender() == null
                        || !surface.completedRender().scene().equals(view.sceneSnapshot()));
                return view.isLatencyIdle() && view.hasExportableFrame();
            }));
            int[] after = fx(this::canvas);
            int previous = 0, current = 0, differing = 0;
            for (int i = 0; i < before.length; i++) {
                if (before[i] == after[i]) continue;
                differing++;
                if (partial[i] == before[i]) previous++;
                if (partial[i] == after[i]) current++;
            }
            assertTrue(differing > before.length / 10, "The fixture parameters must give different frames");
            assertTrue(previous == 0 || current == 0,
                    "One frame shows " + previous + " previous and " + current + " new pixels");
            assertTrue(covered, "The loading screen must cover a parameter change");
            assertFalse(revealedEarly[0], "The canvas must stay covered until the new frame is on screen");
            assertFalse(fx(this::covered), "The completed frame must be revealed");
        }

        void assertKeepsPreview(Runnable change) throws Exception {
            startHeldRender(change);
            assertFalse(fx(this::covered), "The previous frame must stay visible as a preview");
            assertNotNull(fx(() -> ((ImageView) field(surface, "baseImageView")).getImage()));
            awaitProgressPixels();
            backend.release();
            awaitComplete();
        }

        /** Makes the next render calculate its samples instead of reusing a completed frame. */
        void dropCachedFrames() throws Exception {
            fx(() -> {
                ((RenderFrameCache) field(field(view, "renderController"), "frameCache")).clear();
                return null;
            });
        }

        boolean covered() {
            return view.getChildrenUnmodifiable().stream().anyMatch(LoadingScreen.class::isInstance)
                    && !surface.isVisible();
        }

        RenderModeIndicator badge() {
            return view.getChildrenUnmodifiable().stream().filter(RenderModeIndicator.class::isInstance)
                    .map(RenderModeIndicator.class::cast).findFirst().orElseThrow();
        }

        /** What the view paints in its upper half, above the status badge. */
        int[] canvas() {
            var image = view.snapshot(null, null);
            int width = (int) image.getWidth(), height = (int) image.getHeight() / 2;
            int[] pixels = new int[width * height];
            image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
            return pixels;
        }

        void awaitComplete() throws Exception {
            await(() -> fx(() -> view.isLatencyIdle() && view.hasExportableFrame()));
        }

        /** Waits until the unfinished frame has published pixels in the upper half. */
        void awaitProgressPixels() throws Exception {
            await(() -> fx(() -> {
                var image = ((ImageView) field(surface, "progressiveImageView")).getImage();
                if (image == null) return false;
                for (int y = 0; y < image.getHeight() / 2; y++) {
                    for (int x = 0; x < image.getWidth(); x++) {
                        if (image.getPixelReader().getArgb(x, y) != 0) return true;
                    }
                }
                return false;
            }));
        }

        @Override public void close() throws Exception {
            backend.release();
            fx(() -> { view.close(); stage.close(); return null; });
        }
    }

    /** Direct CPU rendering that stops after its first tiles until released, failed or cancelled. */
    private static final class HeldBackend implements RenderBackend {
        private record Hold(CountDownLatch reached, CompletableFuture<Void> released) {}

        private final DirectDoubleRenderBackend direct = new DirectDoubleRenderBackend();
        private final AtomicReference<Hold> current = new AtomicReference<>();

        CountDownLatch hold() {
            var hold = new Hold(new CountDownLatch(1), new CompletableFuture<>());
            current.set(hold);
            return hold.reached();
        }

        void release() {
            Hold hold = current.getAndSet(null);
            if (hold != null) hold.released().complete(null);
        }

        void fail() {
            current.getAndSet(null).released()
                    .completeExceptionally(new IllegalStateException("Controlled render failure"));
        }

        @Override
        public RenderFrame render(RenderFrame frame, BooleanSupplier cancelled, Consumer<RenderRegion> region,
                                  Consumer<TileTimingStats> timings) throws InterruptedException {
            Hold hold = current.get();
            if (hold == null) return direct.render(frame, cancelled, region, timings);
            RenderFrame rendered = direct.render(frame,
                    () -> cancelled.getAsBoolean() || hold.released().isCompletedExceptionally(), ready -> {
                region.accept(ready);
                if (!frame.isComplete()) hold.reached().countDown();
                while (!hold.released().isDone() && !cancelled.getAsBoolean()) {
                    java.util.concurrent.locks.LockSupport.parkNanos(1_000_000);
                }
            }, timings);
            if (hold.released().isCompletedExceptionally()) hold.released().join();
            return rendered;
        }

        @Override public boolean supports(RenderJob job) { return direct.supports(job); }
        @Override public void close() { direct.close(); }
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
