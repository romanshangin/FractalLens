package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.render.FractalCalculator;
import com.shangin.fractal.render.RenderFrame;
import com.shangin.fractal.render.RenderRegion;
import com.shangin.fractal.render.RenderRequest;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.InteractiveRenderMode;
import javafx.application.Platform;
import javafx.beans.Observable;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Each pipeline needs a fresh toolkit fork. Exercise the window property without stealing desktop focus. */
@EnabledOnOs(OS.MAC)
@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
class MacEs2FocusFxTest {
    @Test
    void onlyEs2InvalidatesAttachedImagesOnFocusGain() throws Exception {
        String order = System.getProperty("fractal.test.focusOrder");
        if (order != null) System.setProperty("prism.order", order);
        var check = new FutureTask<Void>(() -> {
            Object pipeline = Class.forName("com.sun.prism.GraphicsPipeline").getMethod("getPipeline").invoke(null);
            String active = pipeline.getClass().getSimpleName();
            System.out.println("Focus repaint pipeline: " + active);
            if (order != null) assertEquals(System.getProperty("fractal.test.expectedPipeline"), active);
            checkLayers(active.equals("ES2Pipeline") ? 1 : 0);
            return null;
        });
        Platform.startup(check);
        try {
            check.get(15, TimeUnit.SECONDS);
        } finally {
            Platform.exit();
        }
    }

    private static void checkLayers(int updates) throws Exception {
        var surface = new FractalSurface();
        var root = new StackPane(surface);
        var window = new Stage();
        var scene = new Scene(root, 80, 60);
        window.setScene(scene);
        surface.resizeBuffer(80, 60);
        var state = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE);
        int[] colors = new int[surface.renderWidth() * surface.renderHeight()];
        java.util.Arrays.fill(colors, 0xff123456);
        var request = new RenderRequest(new FractalCalculator(state.fractal().createFormula()),
                state.viewport(), surface.renderWidth(), surface.renderHeight(), 20);
        var frame = RenderFrame.create(request);
        var region = new RenderRegion(0, 0, surface.renderWidth(), surface.renderHeight());
        frame.validity().markReady(region);
        surface.beginProgressiveRender(frame, null, InteractiveRenderMode.REFINED);
        surface.beginRefinedRender(frame);
        surface.displayRefinedTile(frame, region, colors);
        surface.completeProgressiveRender(frame, state);
        Image base = image(surface, 0);
        var baseUpdates = invalidations(base);
        surface.setOnFramePublished(ignored -> fail("Focus must not publish another scene"));
        focus(window, true);
        assertEquals(updates, baseUpdates.get());
        assertSame(frame, surface.completedRender().frame());
        int[] actual = new int[colors.length];
        base.getPixelReader().getPixels(0, 0, region.width(), region.height(),
                PixelFormat.getIntArgbPreInstance(), actual, 0, region.width());
        assertArrayEquals(colors, actual);
        focus(window, false);
        assertEquals(updates, baseUpdates.get());

        surface.beginProgressiveRender(RenderFrame.create(request), null, InteractiveRenderMode.BASE_ONLY);
        Image previous = image(surface, 2);
        var retained = invalidations(previous);
        var next = RenderFrame.create(request);
        surface.beginProgressiveRender(next, null, InteractiveRenderMode.BASE_ONLY);
        assertSame(previous, image(surface, 1));
        var progress = invalidations(image(surface, 2));
        int before = retained.get();
        var replacement = new Stage();
        window.setScene(null);
        replacement.setScene(scene);
        focus(window, true);
        assertEquals(updates, baseUpdates.get(), "Detached window");
        focus(replacement, true);
        assertEquals(2 * updates, baseUpdates.get());
        assertEquals(before + updates, retained.get());
        assertEquals(updates, progress.get());
        assertSame(base, image(surface, 0));
        focus(replacement, false);
        surface.beginProgressiveRender(next, null, InteractiveRenderMode.REFINED);
        assertNull(image(surface, 2));
        focus(replacement, true);
        assertEquals(updates, progress.get(), "Hidden base pass");
        root.getChildren().clear();
        focus(replacement, false);
        focus(replacement, true);
        assertEquals(3 * updates, baseUpdates.get(), "Detached surface");
        replacement.setScene(null);
    }

    private static Image image(FractalSurface surface, int layer) {
        return ((ImageView) surface.getChildrenUnmodifiable().get(layer)).getImage();
    }

    private static void focus(Window window, boolean focused) throws Exception {
        Class.forName("com.sun.javafx.stage.WindowHelper").getMethod("setFocused", Window.class, boolean.class)
                .invoke(null, window, focused);
        assertEquals(focused, window.isFocused());
    }

    // PixelBuffer.updateBuffer invalidates the platform image even when no pixel value changes.
    private static AtomicInteger invalidations(Image image) throws Exception {
        Object accessor = Class.forName("com.sun.javafx.tk.Toolkit").getMethod("getImageAccessor").invoke(null);
        Observable property = (Observable) Class.forName("com.sun.javafx.tk.Toolkit$ImageAccessor")
                .getMethod("getImageProperty", Image.class).invoke(accessor, image);
        var count = new AtomicInteger();
        property.addListener(ignored -> count.incrementAndGet());
        return count;
    }
}
