package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.controller.FractalRenderController;
import com.shangin.fractal.export.InteractiveAntialiasService;
import com.shangin.fractal.gpu.PaletteRecolorBackend;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.render.FractalColorizer;
import com.shangin.fractal.render.FractalRenderService;
import com.shangin.fractal.render.RenderFrame;
import com.shangin.fractal.scene.*;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Choosing an interior color, or a preset with its own interior color, recolors the shown frame
 * in place and is one undoable scene change.
 */
@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
@Tag("parallel-desktop")
class InteriorColorFxTest {

    private static final int TEAL = 0xFF108080;

    @BeforeAll
    static void start() throws Exception {
        var ready = new CountDownLatch(1);
        Platform.startup(() -> { Platform.setImplicitExit(false); ready.countDown(); });
        assertTrue(ready.await(15, TimeUnit.SECONDS));
    }

    @AfterAll
    static void stop() { Platform.exit(); }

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

    @Test
    void theShownFrameTakesTheInteriorColorWithoutRecalculationAndUndoRestoresBlack() throws Exception {
        var recolors = new AtomicInteger();
        FractalRenderController.RecolorOperation counting = (service, frame, coloring, colors, backend) -> {
            recolors.incrementAndGet();
            return service.recolorCachedInto(frame, coloring, colors, backend);
        };
        var scene = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE)
                .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.BASE_ONLY));
        Object[] ui = fx(() -> {
            var view = new FractalView(scene, false, new FractalRenderService(), counting);
            view.setWidePreviewSettings(WidePreviewSettings.DISABLED);
            var stage = new Stage();
            stage.setScene(new Scene(view, 160, 100));
            stage.show();
            return new Object[]{view, stage};
        });
        var view = (FractalView) ui[0];
        try {
            var surface = (FractalSurface) fx(() -> field(view, "fractalSurface"));
            var controller = (FractalRenderController) fx(() -> field(view, "renderController"));
            awaitCompletedFrame(view, surface);
            RenderFrame calculated = fx(() -> surface.completedRender().frame());

            fx(() -> { view.setPaletteStops(scene.coloring().paletteStops(), TEAL); return null; });
            awaitRecolorIdle(controller);

            assertEquals(TEAL, fx(() -> view.sceneSnapshot().coloring().interiorColor()));
            assertTrue(recolors.get() > 0, "The interior color is applied by recoloring");
            assertSame(calculated, fx(() -> surface.completedRender().frame()),
                    "The frame is recolored, not calculated again");
            assertShowsInterior(view, surface, controller, TEAL, true);

            fx(() -> { view.undoScene(); return null; });
            awaitCompletedFrame(view, surface);
            awaitRecolorIdle(controller);
            assertEquals(0xFF000000, fx(() -> view.sceneSnapshot().coloring().interiorColor()));
            assertShowsInterior(view, surface, controller, 0xFF000000, false);

            fx(() -> { view.redoScene(); return null; });
            awaitCompletedFrame(view, surface);
            awaitRecolorIdle(controller);
            assertShowsInterior(view, surface, controller, TEAL, false);

            fx(() -> { view.setPalette(PalettePreset.PORCELAIN); return null; });
            awaitRecolorIdle(controller);
            assertEquals(new ColoringSettings(PalettePreset.PORCELAIN), fx(() -> view.sceneSnapshot().coloring()));
            assertShowsInterior(view, surface, controller, 0xFFFFFFFF, true);

            fx(() -> { view.setPalette(PalettePreset.ICE); return null; });
            awaitRecolorIdle(controller);
            assertShowsInterior(view, surface, controller, 0xFF000000, true);
        } finally {
            fx(() -> { view.close(); ((Stage) ui[1]).close(); return null; });
        }
    }

    /**
     * A recolored frame matches a fresh recolor of its base phases (base-only frames have no AA
     * samples); a frame rendered again after undo or redo matches direct coloring of its samples.
     */
    private static void assertShowsInterior(FractalView view, FractalSurface surface,
                                            FractalRenderController controller, int interior,
                                            boolean recolored) throws Exception {
        RenderFrame frame = fx(() -> surface.completedRender().frame());
        ColoringSettings coloring = fx(() -> view.sceneSnapshot().coloring());
        assertEquals(coloring, fx(() -> surface.completedRender().scene().coloring()));
        int[] expected = new int[frame.samplePlane().size()];
        if (recolored) {
            new InteractiveAntialiasService().recolorCachedInto(frame, coloring.createStrategy(frame.samplePlane()),
                    expected, (PaletteRecolorBackend) field(controller, "paletteRecolorBackend"));
        } else {
            new FractalColorizer().color(frame.samplePlane(), java.nio.IntBuffer.wrap(expected),
                    coloring.createStrategy(frame.samplePlane()));
        }
        int[] shown = fx(() -> pixels(visibleImage(surface)));
        assertArrayEquals(expected, shown, "The shown pixels are colored with the scene's coloring");
        int interiorPixels = 0;
        for (int index = 0; index < shown.length; index++) {
            if (!frame.samplePlane().escaped(index)) {
                assertEquals(interior, shown[index], "Interior pixel " + index);
                interiorPixels++;
            }
        }
        assertTrue(interiorPixels > 0, "The default Mandelbrot view shows the set");
    }

    private static void awaitCompletedFrame(FractalView view, FractalSurface surface) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (fx(() -> surface.completedRender() == null || (boolean) field(view, "rendering"))) {
            assertTrue(System.nanoTime() < deadline, "The initial frame must complete");
            Thread.sleep(10);
        }
    }

    /**
     * Waits until the recolor executor ran every palette task and the FX thread handled
     * what they posted, without queueing a task that could displace a pending one.
     */
    private static void awaitRecolorIdle(FractalRenderController controller) throws Exception {
        var executor = (ThreadPoolExecutor) field(controller, "recolorExecutor");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        int idleChecks = 0;
        while (idleChecks < 2) {
            assertTrue(System.nanoTime() < deadline, "Palette work must settle");
            boolean idle = executor.getActiveCount() == 0 && executor.getQueue().isEmpty();
            fx(() -> null);
            idleChecks = idle ? idleChecks + 1 : 0;
            if (!idle) Thread.sleep(5);
        }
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
}
