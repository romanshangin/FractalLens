package com.shangin.fractal.ui;

import com.shangin.fractal.app.LastSessionStore;
import com.shangin.fractal.app.PreferencesStore;
import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.config.JuliaClickSpeed;
import com.shangin.fractal.controller.FractalRenderController;
import com.shangin.fractal.controller.RenderStatus;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.gpu.FakeJuliaPreviewRuntime;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.*;
import com.shangin.fractal.scene.*;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Render > Julia GPU: approximate GPU frames replace the CPU render for supported Julia scenes. */
@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
@Tag("parallel-desktop")
class JuliaGpuModeFxTest {
    private static final int WIDTH = 80;
    private static final int HEIGHT = 60;
    private static final FractalScene JULIA = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE)
            .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.BASE_ONLY));

    @BeforeAll
    static void startFx() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        Platform.startup(() -> { Platform.setImplicitExit(false); started.countDown(); });
        assertTrue(started.await(15, TimeUnit.SECONDS));
    }

    @AfterAll
    static void stopFx() {
        Platform.exit();
    }

    @Test
    void gpuModeShowsOnlyTheGpuFrameAndRecolorsItOnTheGpu() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            fixture.render(JULIA);
            int expected = FakeJuliaPreviewRuntime.expectedColor(JULIA.coloring(), -0.8);
            assertSolid(expected, fixture.displayed());
            assertEquals(0, fixture.backend.calls.get(), "GPU mode must not start the CPU render");
            assertEquals(1, fixture.runtime.calls());
            assertNull(fx(() -> fixture.surface.completedRender()), "A GPU frame has no exact samples");
            assertTrue(fx(() -> fixture.surface.hasCompletedFrame()));
            assertTrue(fx(() -> fixture.controller.showsJuliaGpuFrame()));
            assertEquals(RenderStatus.State.COMPLETE, fixture.status.get().state());

            ColoringSettings fire = new ColoringSettings(PalettePreset.values()[1]);
            CountDownLatch applied = new CountDownLatch(1);
            fixture.controller(controller -> controller.recolor(fire, applied::countDown));
            assertTrue(applied.await(15, TimeUnit.SECONDS));
            assertSolid(FakeJuliaPreviewRuntime.expectedColor(fire, -0.8), fixture.displayed());
            assertEquals(2, fixture.runtime.calls());
            assertEquals(0, fixture.backend.calls.get());

            // Turning the mode off renders the exact CPU frame again.
            fixture.controller(controller -> controller.setJuliaGpu(false));
            fixture.render(JULIA.withColoring(fire));
            assertEquals(1, fixture.backend.calls.get());
            assertNotNull(fx(() -> fixture.surface.completedRender()));
            assertFalse(fx(() -> fixture.controller.showsJuliaGpuFrame()));
            assertNotEquals(FakeJuliaPreviewRuntime.expectedColor(fire, -0.8), fixture.displayed()[0]);
        }
    }

    @Test
    void unsupportedScenesAndOtherFractalsStayOnCpu() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            var histogram = JULIA.withColoring(new ColoringSettings(PalettePreset.ICE,
                    com.shangin.fractal.coloring.SmoothPaletteColoring.DEFAULT_COLOR_SCALE, 0, true));
            fixture.render(histogram);
            fixture.render(FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE)
                    .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.BASE_ONLY)));
            // Neighboring pixels collapse to one FP32 coordinate here: the kernel refuses it.
            fixture.render(JULIA.withViewport(new Viewport("0.3", "0.2", "1e-9")));
            assertEquals(3, fixture.backend.calls.get());
            assertEquals(0, fixture.runtime.started());
            assertNotNull(fx(() -> fixture.surface.completedRender()));
        }
    }

    @Test
    void refusedKernelFallsBackToTheCpuFrameOnce() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            fixture.runtime.setEmptyResult(true);
            fixture.render(JULIA);
            assertEquals(1, fixture.runtime.calls());
            assertEquals(1, fixture.backend.calls.get());
            assertNotNull(fx(() -> fixture.surface.completedRender()));
            assertEquals(RenderStatus.State.COMPLETE, fixture.status.get().state());
            fixture.render(JULIA.withViewport(new Viewport("0.1", "0", "2.4")));
            assertEquals(1, fixture.runtime.calls(), "An unavailable kernel is not retried");
            assertEquals(2, fixture.backend.calls.get());
        }
    }

    @Test
    void kernelFailureFailsTheRender() throws Exception {
        try (var fixture = new Fixture()) {
            AtomicReference<Throwable> reported = new AtomicReference<>();
            fixture.controller(controller -> {
                controller.setJuliaGpu(true);
                controller.setOnRenderError(reported::set);
            });
            fixture.runtime.setFailure(new IllegalStateException("injected"));
            fixture.startRender(JULIA);
            // FAILED is published before the error handler runs in the same FX task.
            awaitCondition(() -> fixture.status.get().state() == RenderStatus.State.FAILED
                    && reported.get() != null);
            assertEquals("injected", reported.get().getMessage());
            assertEquals(0, fixture.backend.calls.get());
        }
    }

    @Test
    void afterAFailedSceneRenderPaletteChangesNeitherResubmitNorReportAgain() throws Exception {
        try (var fixture = new Fixture()) {
            AtomicInteger errors = new AtomicInteger();
            fixture.controller(controller -> {
                controller.setJuliaGpu(true);
                controller.setOnRenderError(error -> errors.incrementAndGet());
                controller.setColorCycling(true, JULIA.coloring());
            });
            fixture.runtime.setFailure(new IllegalStateException("injected"));
            fixture.startRender(JULIA);
            awaitCondition(() -> fixture.status.get().state() == RenderStatus.State.FAILED && errors.get() > 0);
            int started = fixture.runtime.started();
            // The failure persists: neither a palette change nor stopping the animation may
            // resubmit the failed scene and report the failure again.
            ColoringSettings fire = new ColoringSettings(PalettePreset.FIRE);
            fixture.controller(controller -> {
                controller.recolor(fire);
                controller.cancelRecolor();
                controller.setColorCycling(false, fire);
            });
            // A resubmission would reach the worker within milliseconds; wait for it to show.
            Thread.sleep(300);
            fx(() -> null);
            assertEquals(started, fixture.runtime.started(), "The failed scene was resubmitted to the GPU");
            assertEquals(1, errors.get());
            assertEquals(RenderStatus.State.FAILED, fixture.status.get().state());
            assertFalse(fx(() -> fixture.surface.hasCompletedFrame()), "A frame of the failed scene was shown");
            // The next render tries again.
            fixture.runtime.setFailure(null);
            fixture.render(JULIA.withColoring(fire));
            assertSolid(FakeJuliaPreviewRuntime.expectedColor(fire, -0.8), fixture.displayed());
        }
    }

    @Test
    void supersededGpuFrameIsNeverShown() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            fixture.runtime.setGated(true);
            fixture.startRender(JULIA);
            awaitCondition(() -> fixture.runtime.started() == 1);
            var replacement = JULIA.withJuliaParameters(new JuliaParameters(-0.123, 0.745));
            fixture.startRender(replacement);
            fixture.runtime.release();
            // The first frame finished after it was superseded; the second is still gated.
            awaitCondition(() -> fixture.runtime.started() == 2);
            fx(() -> null);
            fx(() -> null);
            int stale = FakeJuliaPreviewRuntime.expectedColor(JULIA.coloring(), -0.8);
            assertFalse(fx(() -> fixture.surface.hasCompletedFrame()) && fixture.displayed()[0] == stale,
                    "A superseded GPU frame was shown");
            assertEquals(RenderStatus.State.RENDERING, fixture.status.get().state());
            fixture.runtime.release();
            awaitCondition(() -> fixture.status.get().state() == RenderStatus.State.COMPLETE);
            assertSolid(FakeJuliaPreviewRuntime.expectedColor(JULIA.coloring(), -0.123), fixture.displayed());
        }
    }

    @Test
    void slowGpuStillShowsAnimatedPaletteFrames() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            fixture.render(JULIA);
            fixture.runtime.setGated(true);
            ColoringSettings ocean = new ColoringSettings(PalettePreset.OCEAN);
            ColoringSettings fire = new ColoringSettings(PalettePreset.FIRE);
            ColoringSettings plasma = new ColoringSettings(PalettePreset.PLASMA);
            CountDownLatch oceanShown = new CountDownLatch(1);
            CountDownLatch plasmaShown = new CountDownLatch(1);
            AtomicInteger fireShown = new AtomicInteger();
            // Palette ticks arrive faster than the GPU finishes a frame.
            fixture.controller(controller -> controller.recolor(ocean, oceanShown::countDown));
            awaitCondition(() -> fixture.runtime.started() == 2);
            fixture.controller(controller -> {
                controller.recolor(fire, fireShown::incrementAndGet);
                controller.recolor(plasma, plasmaShown::countDown);
            });
            fixture.runtime.release();
            assertTrue(oceanShown.await(15, TimeUnit.SECONDS), "The finished frame must be shown");
            assertSolid(FakeJuliaPreviewRuntime.expectedColor(ocean, -0.8), fixture.displayed());
            awaitCondition(() -> fixture.runtime.started() == 3);
            fixture.runtime.release();
            assertTrue(plasmaShown.await(15, TimeUnit.SECONDS));
            assertSolid(FakeJuliaPreviewRuntime.expectedColor(plasma, -0.8), fixture.displayed());
            assertEquals(3, fixture.runtime.calls(), "Only the latest queued palette is rendered");
            assertEquals(0, fireShown.get());
        }
    }

    @Test
    void stoppingAnimationDropsThePaletteFrameInFlight() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            fixture.render(JULIA);
            int shown = FakeJuliaPreviewRuntime.expectedColor(JULIA.coloring(), -0.8);
            fixture.runtime.setGated(true);
            AtomicInteger applied = new AtomicInteger();
            fixture.controller(controller -> controller.recolor(new ColoringSettings(PalettePreset.OCEAN),
                    applied::incrementAndGet));
            awaitCondition(() -> fixture.runtime.started() == 2);
            fixture.controller(FractalRenderController::cancelRecolor);
            fixture.runtime.release();
            awaitCondition(() -> fixture.runtime.calls() == 2);
            fx(() -> null);
            fx(() -> null);
            assertSolid(shown, fixture.displayed());
            assertEquals(0, applied.get());
        }
    }

    @Test
    void cancelledRequestThatHasNotStartedNeverRuns() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            fixture.runtime.setGated(true);
            fixture.startRender(JULIA);
            awaitCondition(() -> fixture.runtime.started() == 1);
            // Queued behind the running frame, then cancelled by switching the mode off.
            fixture.startRender(JULIA.withJuliaParameters(new JuliaParameters(-0.123, 0.745)));
            fixture.controller(controller -> controller.setJuliaGpu(false));
            fixture.startRender(JULIA);
            fixture.runtime.release();
            awaitCondition(() -> fixture.status.get().state() == RenderStatus.State.COMPLETE);
            awaitCondition(() -> fixture.runtime.calls() == 1);
            fx(() -> null);
            assertEquals(1, fixture.runtime.started(), "A cancelled queued request reached the GPU");
            assertNotNull(fx(() -> fixture.surface.completedRender()));
        }
    }

    @Test
    void closingNeverWaitsForTheGpuOnTheFxThread() throws Exception {
        var fixture = new Fixture();
        try {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            fixture.runtime.setGated(true);
            fixture.startRender(JULIA);
            awaitCondition(() -> fixture.runtime.started() == 1);
            long started = System.nanoTime();
            fixture.controller(FractalRenderController::close);
            assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(2),
                    "Closing waited for the running GPU frame on the FX thread");
            assertFalse(fixture.runtime.closed(), "The runtime closed under a running native call");
        } finally {
            fixture.runtime.release();
        }
        awaitCondition(fixture.runtime::closed);
        fixture.close();
    }

    @Test
    void animatingAndStoppingThePaletteOnAGpuFrameKeepsNavigationWorking() throws Exception {
        try (var window = new MainWindow()) {
            window.enableJuliaGpu();
            int framesBefore = window.runtime.calls();
            fx(() -> { window.view.setColorCycling(true); return null; });
            awaitCondition(() -> window.runtime.calls() >= framesBefore + 2);
            fx(() -> { window.view.setColorCycling(false); return null; });
            fx(() -> { window.view.setColorCycling(true); return null; });
            awaitCondition(() -> window.runtime.calls() >= framesBefore + 4);
            int beforeZoom = window.runtime.calls();
            fx(() -> { window.view.zoom(true); return null; });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame())
                    && window.runtime.calls() > beforeZoom);
            fx(() -> { window.view.setColorCycling(false); return null; });
            assertTrue(fx(window.view::showsJuliaGpuFrame));
        }
    }

    @Test
    void gpuRefusalTurnsTheModeOffInTheMenu() throws Exception {
        try (var window = new MainWindow()) {
            window.runtime.setEmptyResult(true);
            CheckMenuItem juliaGpu = window.juliaGpuItem();
            fx(() -> { juliaGpu.setSelected(true); juliaGpu.fire(); return null; });
            awaitCondition(() -> window.runtime.calls() >= 1
                    && fx(() -> window.view.hasExportableFrame() && window.view.isLatencyIdle()));
            assertFalse(fx(juliaGpu::isSelected), "The menu still shows the refused mode as active");
            assertTrue(fx(juliaGpu::isDisable), "The refused mode must not stay available");
            assertFalse(fx(window.view::juliaGpu));
            assertFalse(fx(() -> window.item("File", "Export PNG…").isDisable()));
        }
    }

    @Test
    void cpuFallbackAfterResizeKeepsTheGpuIterationLimit() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            FractalScene zoomed = JULIA.withViewport(new Viewport("0", "0", "1.2"));
            fixture.render(zoomed);
            int gpuLimit = fx(() -> fixture.lastIterations.get());
            Viewport widerDefault = new Viewport("0", "0", "1.2");
            int recalculated = zoomed.iterations().maxIterations(widerDefault.scaleExact(),
                    zoomed.viewport().scaleExact());
            assertNotEquals(recalculated, gpuLimit, "The fixture must change the recalculated limit");

            // A resize keeps the pixel scale and the limit; the GPU then refuses the kernel.
            fixture.runtime.setEmptyResult(true);
            fx(() -> {
                fixture.surface.resize(2 * WIDTH, 2 * HEIGHT);
                fixture.surface.resizeBuffer(2 * WIDTH, 2 * HEIGHT);
                return null;
            });
            fixture.startRender(zoomed, 2 * WIDTH, 2 * HEIGHT, widerDefault, true);
            awaitCondition(() -> fixture.status.get().state() == RenderStatus.State.COMPLETE
                    && fx(() -> fixture.surface.completedRender()) != null);
            assertEquals(gpuLimit, (int) fx(() -> fixture.surface.completedRender().frame().request().maxIterations()),
                    "The CPU fallback recalculated the iteration limit");
            assertEquals(1, fixture.backend.calls.get());
        }
    }

    @Test
    void panningOnTheGpuAfterAFailedPaletteFrameKeepsThePreservedLimit() throws Exception {
        try (var fixture = new Fixture()) {
            int preserved = resizeThenFailAPaletteFrame(fixture);
            // A pan keeps the pixel scale and the limit; the GPU works again.
            fixture.runtime.setFailure(null);
            fixture.startRender(ZOOMED.withViewport(ZOOMED.viewport().shiftedByPixels(5, 0, 2 * WIDTH, 2 * HEIGHT)),
                    2 * WIDTH, 2 * HEIGHT, WIDER_DEFAULT, true);
            awaitCondition(() -> fixture.status.get().state() == RenderStatus.State.COMPLETE);
            assertEquals(preserved, fixture.runtime.lastMaxIterations(), "The pan recalculated the limit");
        }
    }

    @Test
    void turningJuliaGpuOffAfterAFailedPaletteFrameKeepsThePreservedLimit() throws Exception {
        try (var fixture = new Fixture()) {
            int preserved = resizeThenFailAPaletteFrame(fixture);
            fixture.controller(controller -> controller.setJuliaGpu(false));
            fixture.startRender(ZOOMED, 2 * WIDTH, 2 * HEIGHT, WIDER_DEFAULT, true);
            awaitCondition(() -> fixture.status.get().state() == RenderStatus.State.COMPLETE
                    && fx(() -> fixture.surface.completedRender()) != null);
            assertEquals(preserved, (int) fx(() -> fixture.surface.completedRender().frame().request().maxIterations()),
                    "The CPU frame recalculated the limit");
        }
    }

    private static final FractalScene ZOOMED = JULIA.withViewport(new Viewport("0", "0", "1.2"));
    private static final Viewport WIDER_DEFAULT = new Viewport("0", "0", "1.2");

    /** GPU frame at a preserved limit after a resize, then a failed palette frame; returns that limit. */
    private static int resizeThenFailAPaletteFrame(Fixture fixture) throws Exception {
        fixture.controller(controller -> controller.setJuliaGpu(true));
        fixture.render(ZOOMED);
        int preserved = fixture.runtime.lastMaxIterations();
        int recalculated = ZOOMED.iterations().maxIterations(WIDER_DEFAULT.scaleExact(), ZOOMED.viewport().scaleExact());
        assertNotEquals(recalculated, preserved, "The fixture must change the recalculated limit");
        fx(() -> {
            fixture.surface.resize(2 * WIDTH, 2 * HEIGHT);
            fixture.surface.resizeBuffer(2 * WIDTH, 2 * HEIGHT);
            return null;
        });
        fixture.startRender(ZOOMED, 2 * WIDTH, 2 * HEIGHT, WIDER_DEFAULT, true);
        awaitCondition(() -> fixture.status.get().state() == RenderStatus.State.COMPLETE);
        assertEquals(preserved, fixture.runtime.lastMaxIterations());
        fixture.runtime.setFailure(new IllegalStateException("injected"));
        fixture.controller(controller -> controller.recolor(new ColoringSettings(PalettePreset.OCEAN)));
        awaitCondition(() -> fixture.status.get().state() == RenderStatus.State.FAILED);
        fx(() -> null);
        return preserved;
    }

    @Test
    void refusalOfASupersededRequestStillTurnsTheModeOff() throws Exception {
        try (var fixture = new Fixture()) {
            AtomicReference<Boolean> changed = new AtomicReference<>();
            fixture.controller(controller -> {
                controller.setJuliaGpu(true);
                controller.setOnJuliaGpuChanged(changed::set);
            });
            fixture.runtime.setGated(true);
            fixture.startRender(JULIA);
            awaitCondition(() -> fixture.runtime.started() == 1);
            fixture.runtime.setEmptyResult(true);
            // A resize starts: the running request is superseded before it reports the refusal.
            fixture.controller(FractalRenderController::cancelCurrent);
            fixture.runtime.release();
            awaitCondition(() -> Boolean.FALSE.equals(changed.get()));
            assertFalse(fx(() -> fixture.controller.juliaGpu()));
            assertEquals(0, fixture.backend.calls.get(), "The superseded scene must not render again");
            fixture.render(JULIA);
            assertEquals(1, fixture.backend.calls.get());
            assertEquals(1, fixture.runtime.started());
        }
    }

    @Test
    void failedPaletteFrameFailsOnceAndStopsRetrying() throws Exception {
        try (var fixture = new Fixture()) {
            AtomicInteger errors = new AtomicInteger();
            fixture.controller(controller -> {
                controller.setJuliaGpu(true);
                controller.setOnRenderError(error -> errors.incrementAndGet());
            });
            fixture.render(JULIA);
            fixture.runtime.setFailure(new IllegalStateException("injected"));
            fixture.controller(controller -> controller.recolor(new ColoringSettings(PalettePreset.OCEAN)));
            awaitCondition(() -> fixture.status.get().state() == RenderStatus.State.FAILED && errors.get() > 0);
            fx(() -> null);
            assertEquals(1, errors.get());
            int calls = fixture.runtime.calls();
            fixture.controller(controller -> {
                controller.recolor(new ColoringSettings(PalettePreset.FIRE));
                controller.recolor(new ColoringSettings(PalettePreset.PLASMA));
            });
            fx(() -> null);
            fx(() -> null);
            assertEquals(calls, fixture.runtime.started(), "A failed palette frame was retried");
            assertEquals(1, errors.get());
            assertEquals(RenderStatus.State.FAILED, fixture.status.get().state());
        }
    }

    @Test
    void paletteAnimationStopsWhenAGpuPaletteFrameFails() throws Exception {
        try (var window = new MainWindow()) {
            window.enableJuliaGpu();
            CheckMenuItem animation = (CheckMenuItem) fx(() -> window.item("Color", "Animate Palette"));
            int before = window.runtime.calls();
            fx(() -> { animation.setSelected(true); animation.fire(); return null; });
            awaitCondition(() -> window.runtime.calls() >= before + 2);
            window.runtime.setFailure(new IllegalStateException("injected"));
            awaitCondition(() -> !fx(animation::isSelected));
            int afterFailure = window.runtime.started();
            // Several animation ticks: none may reach the GPU again.
            Thread.sleep(300);
            fx(() -> null);
            assertEquals(afterFailure, window.runtime.started(), "Palette animation kept retrying the GPU");
        }
    }

    @Test
    void refusalAfterAStoppedAnimationRestoresTheShownSceneOnCpu() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            fixture.render(JULIA);
            fixture.runtime.setGated(true);
            fixture.controller(controller -> controller.recolor(new ColoringSettings(PalettePreset.OCEAN)));
            awaitCondition(() -> fixture.runtime.started() == 2);
            fixture.runtime.setEmptyResult(true);
            // Animate Palette stops while the palette frame runs; no render follows.
            fixture.controller(FractalRenderController::cancelRecolor);
            fixture.runtime.release();
            awaitCondition(() -> fixture.status.get().state() == RenderStatus.State.COMPLETE
                    && fx(() -> fixture.surface.completedRender()) != null);
            assertEquals(JULIA.coloring(), fx(() -> fixture.surface.completedRender().scene().coloring()),
                    "The CPU frame must show the palette that was on screen");
            assertFalse(fx(() -> fixture.controller.showsJuliaGpuFrame()));
            assertFalse(fx(() -> fixture.controller.juliaGpu()));
            assertEquals(1, fixture.backend.calls.get());
        }
    }

    @Test
    void refusedPaletteFrameRecordsItsPaletteAfterTheCpuFrame() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            fixture.render(JULIA);
            fixture.runtime.setEmptyResult(true);
            ColoringSettings shifted = new ColoringSettings(PalettePreset.ICE,
                    com.shangin.fractal.coloring.SmoothPaletteColoring.DEFAULT_COLOR_SCALE, 0.5);
            AtomicReference<ColoringSettings> shownWhenApplied = new AtomicReference<>();
            AtomicInteger applied = new AtomicInteger();
            fixture.controller(controller -> controller.recolor(shifted, () -> {
                applied.incrementAndGet();
                var completed = fixture.surface.completedRender();
                shownWhenApplied.set(completed == null ? null : completed.scene().coloring());
            }));
            awaitCondition(() -> applied.get() == 1);
            fx(() -> null);
            // Recorded once the CPU frame with that palette is on screen, not before.
            assertEquals(shifted, shownWhenApplied.get(), "The palette must be recorded with its CPU frame");
            awaitCondition(() -> fixture.status.get().state() == RenderStatus.State.COMPLETE);
            assertEquals(1, applied.get());
            assertEquals(1, fixture.backend.calls.get());
        }
    }

    @Test
    void refusedPaletteIsRecordedWhenTheBaseFrameShowsEvenIfAntialiasingIsCancelled() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            FractalScene antialiased = JULIA.withAntialiasing(new AntialiasSettings(InteractiveRenderMode.FAST));
            fixture.render(antialiased);
            fixture.runtime.setEmptyResult(true);
            ColoringSettings shifted = new ColoringSettings(PalettePreset.ICE,
                    com.shangin.fractal.coloring.SmoothPaletteColoring.DEFAULT_COLOR_SCALE, 0.5);
            AtomicInteger applied = new AtomicInteger();
            AtomicReference<RenderStatus.State> stateAtCancel = new AtomicReference<>();
            CountDownLatch cancelled = new CountDownLatch(1);
            fixture.controller(controller -> {
                controller.recolor(shifted, applied::incrementAndGet);
                // Polls on the FX thread: it cancels in the first task after the base CPU frame is
                // published, ahead of any antialiasing result posted later.
                Runnable[] poll = new Runnable[1];
                poll[0] = () -> {
                    if (fixture.surface.completedRender() == null) {
                        Platform.runLater(poll[0]);
                        return;
                    }
                    stateAtCancel.set(fixture.status.get().state());
                    controller.cancelCurrent();
                    cancelled.countDown();
                };
                Platform.runLater(poll[0]);
            });
            assertTrue(cancelled.await(15, TimeUnit.SECONDS));
            fx(() -> null);
            assertEquals(RenderStatus.State.RENDERING, stateAtCancel.get(),
                    "The fixture must cancel before antialiasing completes");
            assertEquals(shifted, fx(() -> fixture.surface.completedRender().scene().coloring()));
            assertEquals(1, applied.get(), "The palette shown on the base CPU frame was not recorded");
        }
    }

    @Test
    void parameterMapUsesCompactBadgeAndAllowsTheMainWindowToClose() throws Exception {
        try (var window = new MainWindow()) {
            var map = fx(() -> {
                window.item("Render", JuliaExplorer.TITLE).fire();
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                assertEquals(javafx.stage.StageStyle.UTILITY, map.getStyle());
                assertEquals(javafx.stage.Modality.NONE, map.getModality());
                assertSame(window.stage, map.getOwner());
                var badge = (RenderModeIndicator) window.view.getChildrenUnmodifiable().get(1);
                badge.setDeepZoom(true);
                badge.setRenderStatus(new RenderStatus(RenderStatus.State.RENDERING, 0));
                assertEquals("Standard", badge.getText());
                assertEquals("Standard", badge.getAccessibleText());
                assertNull(badge.getTooltip());
                var icons = (javafx.scene.layout.StackPane) badge.getGraphic();
                assertTrue(icons.getChildren().get(0).isVisible());
                assertFalse(icons.getChildren().get(1).isVisible());
                map.close();
                assertTrue(badge.getText().startsWith("Deep Zoom · Rendering"));
                assertNotNull(badge.getTooltip());

                window.item("Render", JuliaExplorer.TITLE).fire();
                var reopened = javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
                window.stage.fireEvent(new javafx.stage.WindowEvent(window.stage,
                        javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST));
                assertFalse(window.stage.isShowing());
                assertFalse(reopened.isShowing());
                return null;
            });
        }
    }

    @Test
    void mapClickSpeedPersistsAcrossApplicationWindows(@TempDir Path directory) throws Exception {
        var session = new LastSessionStore(directory.resolve("session.json"));
        session.save(JULIA);
        var preferences = PreferencesStore.besides(session);
        var expected = JuliaClickSpeed.DEFAULT;
        for (var scheme : ColorScheme.values()) {
            Stage stage = fx(Stage::new);
            MainView main = fx(() -> new MainView(stage, session,
                    new FractalRenderService(new CountingBackend(), new FakeJuliaPreviewRuntime())));
            try {
                var view = fx(() -> (FractalView) ((StackPane) main.getCenter()).getChildren().getFirst());
                fx(() -> {
                    stage.setScene(new Scene(main, 320, 240));
                    stage.show();
                    return null;
                });
                awaitCondition(() -> fx(() -> view.hasExportableFrame() && view.isLatencyIdle()));
                var openingSpeed = expected;
                var selectedSpeed = openingSpeed == JuliaClickSpeed.DEFAULT
                        ? JuliaClickSpeed.VERY_SLOW : JuliaClickSpeed.VERY_FAST;
                fx(() -> {
                    item((MainMenuBar) main.getTop(), "Render", JuliaExplorer.TITLE).fire();
                    var explorer = javafx.stage.Window.getWindows().stream()
                            .filter(JuliaExplorer.class::isInstance).map(JuliaExplorer.class::cast)
                            .findFirst().orElseThrow();
                    var scene = explorer.getScene();
                    scene.getPreferences().setColorScheme(scheme);
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    var speed = (ChoiceBox<?>) scene.lookup("#julia-click-speed");
                    assertTrue(speed.isVisible());
                    assertTrue(speed.getBoundsInParent().getWidth() > 0);
                    assertEquals(JuliaExplorer.HEIGHT, explorer.map().getHeight());
                    var real = (Label) scene.lookup("#julia-coordinate-real");
                    var imaginary = (Label) scene.lookup("#julia-coordinate-imaginary");
                    assertNotNull(real);
                    assertNotNull(imaginary);
                    assertEquals("-0.800", real.getText());
                    assertEquals("0.156", imaginary.getText());
                    assertCoordinateCaption(scene, "Re", real);
                    assertCoordinateCaption(scene, "Im", imaginary);
                    var mapBounds = explorer.map().localToScene(explorer.map().getLayoutBounds());
                    assertEquals(JuliaExplorer.WIDTH, mapBounds.getWidth());
                    assertTrue(mapBounds.getMinX() > 0 && mapBounds.getMaxX() < scene.getWidth());
                    var modeBar = scene.lookup("#julia-mode");
                    assertTrue(modeBar.localToScene(modeBar.getBoundsInLocal()).getMaxY() < mapBounds.getMinY());
                    assertTrue(((ToggleButton) scene.lookup("#julia-mode-explore")).isSelected());
                    var realBounds = real.localToScene(real.getBoundsInLocal());
                    assertTrue(realBounds.getMinY() > mapBounds.getMaxY());
                    assertTrue(imaginary.localToScene(imaginary.getBoundsInLocal()).getMinY() > mapBounds.getMaxY());
                    assertTrue(speed.localToScene(speed.getBoundsInLocal()).getMinY() > realBounds.getMaxY());
                    var panel = (VBox) scene.getRoot();
                    var panelColor = (Color) panel.getBackground().getFills().getFirst().getFill();
                    var numberColor = (Color) real.getTextFill();
                    assertEquals(scheme == ColorScheme.DARK, panelColor.getBrightness() < numberColor.getBrightness());
                    assertEquals("Move speed", speed.getAccessibleText());
                    assertEquals(java.util.List.of("Very slow", "Slow", "Default", "Fast", "Very fast"),
                            speed.getItems().stream().map(Object::toString).toList());
                    assertEquals(openingSpeed, speed.getValue());
                    speed.getSelectionModel().select(speed.getItems().indexOf(selectedSpeed));
                    assertEquals(JULIA, view.sceneSnapshot());
                    return null;
                });
                assertEquals(selectedSpeed, preferences.juliaClickSpeed());
                expected = selectedSpeed;
            } finally {
                fx(() -> {
                    main.close();
                    stage.close();
                    return null;
                });
            }
        }
    }

    private static void assertCoordinateCaption(Scene scene, String text, Label value) {
        var caption = scene.getRoot().lookupAll(".coordinate-caption").stream().map(Label.class::cast)
                .filter(label -> label.getText().equals(text)).findFirst().orElseThrow();
        assertSame(value, caption.getLabelFor());
    }

    @ParameterizedTest
    @CsvSource({"LIGHT, #ffcc00", "DARK, #ffd60a", "LIGHT, #001466", "DARK, #001466"})
    @Tag("exclusive-desktop")
    void parameterMapFocusAndPopupStayLegible(ColorScheme scheme, String accentHex) throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(explorer::isFocused));
            fx(() -> {
                var accent = Color.web(accentHex);
                var scene = explorer.getScene();
                var panel = (VBox) scene.getRoot();
                var speed = (ChoiceBox<?>) scene.lookup("#julia-click-speed");
                scene.getPreferences().setColorScheme(scheme);
                panel.styleProperty().unbind();
                panel.setStyle(JuliaExplorer.accentStyle(accent));
                panel.applyCss();
                panel.layout();

                var panelColor = (Color) panel.getBackground().getFills().getFirst().getFill();
                var buttonColor = (Color) speed.getBackground().getFills().getFirst().getFill();
                var keyboardFocus = scene.getFocusOwner();
                keyboardFocus.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB,
                        false, false, false, false));
                var explore = (ToggleButton) scene.lookup("#julia-mode-explore");
                var path = (ToggleButton) scene.lookup("#julia-mode-path");
                assertSame(explore, scene.getFocusOwner(), "Tab must reach the selected mode segment first");
                // The segments are one Tab stop: arrow keys switch between them.
                explore.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.RIGHT,
                        false, false, false, false));
                assertSame(path, scene.getFocusOwner(), "Right must move to the Path segment");
                assertTrue(path.isSelected(), "Right must choose Path");
                path.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.LEFT,
                        false, false, false, false));
                assertSame(explore, scene.getFocusOwner(), "Left must move back to the Explore segment");
                assertTrue(explore.isSelected(), "Left must choose Explore");
                keyboardFocus = explore;
                keyboardFocus.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB,
                        false, false, false, false));
                assertSame(speed, scene.getFocusOwner(), "Tab must reach the speed control");
                panel.applyCss();
                var strokes = speed.getBorder().getStrokes();
                var outer = strokes.getFirst();
                assertTrue(outer.getInsets().getTop() < 0, "Focus must have an outer outline");
                assertTrue(contrast((Color) outer.getTopStroke(), panelColor) >= 3);
                assertTrue(contrast((Color) outer.getTopStroke(), buttonColor) >= 3);
                assertEquals(accent, strokes.getLast().getTopStroke());

                speed.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.SPACE,
                        false, false, false, false));
                assertTrue(speed.isShowing(), "Space must open the speed choices");
                try {
                    var popup = Window.getWindows().stream().filter(PopupWindow.class::isInstance)
                            .map(PopupWindow.class::cast).filter(w -> w.getOwnerWindow() == explorer)
                            .filter(w -> w.getScene().getRoot().lookup(".menu-item") != null)
                            .findFirst().orElseThrow();
                    var popupRoot = popup.getScene().getRoot();
                    popup.getScene().getFocusOwner().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.DOWN,
                            false, false, false, false));
                    popupRoot.applyCss();
                    var activeRow = (Region) popup.getScene().getFocusOwner();
                    assertTrue(activeRow.getStyleClass().contains("menu-item"), "Down must focus a menu item");
                    var text = (Label) activeRow.lookup(".label");
                    var highlight = (Color) activeRow.getBackground().getFills().getFirst().getFill();
                    assertEquals(accent, highlight);
                    assertTrue(contrast((Color) text.getTextFill(), highlight) >= 4.5,
                            () -> "The focused menu item must be legible against " + highlight);
                } finally {
                    speed.hide();
                }
                speed.requestFocus();
                speed.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB,
                        false, false, false, false));
                assertSame(scene.lookup("#julia-mode-explore"), scene.getFocusOwner(),
                        "Tab must wrap from the speed control to the mode segments");
                return null;
            });
        }
    }

    private static double contrast(Color first, Color second) {
        double a = luminance(first);
        double b = luminance(second);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminance(Color color) {
        return 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen()) + 0.0722 * linear(color.getBlue());
    }

    private static double linear(double value) {
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    @Test
    void selectedClickSpeedChangesTheNextPublishedMarkerStep() throws Exception {
        double slow = firstClickMarkerStep(JuliaClickSpeed.VERY_SLOW);
        double fast = firstClickMarkerStep(JuliaClickSpeed.VERY_FAST);
        assertTrue(slow > 0, "The first published click frame must move the marker");
        assertEquals(slow * 16, fast, 1e-9);
    }

    @ParameterizedTest
    @EnumSource(JuliaClickSpeed.class)
    void clickSettlesWithinSnapDistanceAndDragKeepsItsFirstStep(JuliaClickSpeed speed) throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(() -> explorer.hasThumbnail() && window.view.isLatencyIdle()
                    && window.view.showsJuliaGpuFrame()));
            // A short click near the initial constant, then a horizontal drag of 40 map points.
            int x = 176, y = 107;
            var target = JuliaExplorer.point(x, y);
            var published = new ArrayList<JuliaParameters>();
            fx(() -> {
                var choice = (ChoiceBox<?>) explorer.getScene().lookup("#julia-click-speed");
                choice.getSelectionModel().select(choice.getItems().indexOf(speed));
                var marker = (javafx.scene.shape.Circle) explorer.map().getChildrenUnmodifiable().get(1);
                marker.centerXProperty().addListener((observable, before, after) ->
                        published.add(window.view.displayedJuliaPoint()));
                clickMap(explorer.map(), x, y);
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.sceneSnapshot().juliaParameters().equals(target)));
            fx(() -> {
                assertTrue(published.size() >= 2);
                assertEquals(target, published.getLast());
                var previous = published.get(published.size() - 2);
                double gap = Math.hypot(JuliaExplorer.mapX(previous) - x, JuliaExplorer.mapY(previous) - y);
                assertTrue(gap * JuliaExplorer.PACING_POINTS_PER_MAP_POINT <= JuliaFramePacing.SNAP_DISTANCE);
                published.clear();
                var map = explorer.map();
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, x, y, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, x + 40, y, true));
                return null;
            });
            awaitCondition(() -> fx(() -> !published.isEmpty()));
            fx(() -> {
                assertEquals(x + 2, JuliaExplorer.mapX(published.getFirst()), 1e-9);
                return null;
            });
        }
    }

    private static double firstClickMarkerStep(JuliaClickSpeed speed) throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(() -> explorer.hasThumbnail() && window.view.isLatencyIdle()
                    && window.view.showsJuliaGpuFrame()));
            var step = new java.util.concurrent.CompletableFuture<Double>();
            fx(() -> {
                assertEquals(JULIA, window.view.sceneSnapshot());
                var choice = (ChoiceBox<?>) explorer.getScene().lookup("#julia-click-speed");
                choice.getSelectionModel().select(choice.getItems().indexOf(speed));
                var map = explorer.map();
                var marker = (javafx.scene.shape.Circle) map.getChildrenUnmodifiable().get(1);
                double startX = marker.getCenterX();
                double targetX = startX + 60;
                double targetY = marker.getCenterY();
                marker.centerXProperty().addListener((observable, before, after) ->
                        step.complete(after.doubleValue() - startX));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, targetX, targetY, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, targetX, targetY, false));
                // Fix the first two pulse times in one FX turn. The render still publishes normally.
                long now = System.nanoTime();
                explorer.advanceFrame(now);
                explorer.advanceFrame(now + 16_666_667);
                return null;
            });
            return step.get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void parameterMapThumbnailUsesTheScenePaletteAndFollowsPaletteChanges() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = fx(() -> {
                window.item("Render", JuliaExplorer.TITLE).fire();
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            var imageView = fx(() -> (ImageView) explorer.map().getChildrenUnmodifiable().getFirst());
            Image initialImage = fx(imageView::getImage);
            assertNotNull(initialImage, "The map must show an image of its full size before the thumbnail is ready");
            assertEquals(JuliaExplorer.WIDTH, initialImage.getWidth());
            assertEquals(JuliaExplorer.HEIGHT, initialImage.getHeight());
            awaitCondition(() -> fx(explorer::hasThumbnail));
            fx(() -> {
                assertSame(initialImage, imageView.getImage(), "The thumbnail must be written into the shown image");
                assertEquals(PalettePreset.ICE.stops(), explorer.thumbnailColoring().paletteStops());
                return null;
            });
            assertThumbnailMatchesPreview(explorer);

            fx(() -> {
                window.view.setPalette(PalettePreset.FIRE);
                return null;
            });
            awaitCondition(() -> fx(() -> explorer.thumbnailColoring().paletteStops().equals(PalettePreset.FIRE.stops())));
            fx(() -> {
                assertTrue(explorer.isShowing());
                assertSame(initialImage, imageView.getImage());
                return null;
            });
            assertThumbnailMatchesPreview(explorer);
        }
    }

    @Test
    void applyingASceneWithTheLargestColorScaleKeepsRenderingWithTheMapOpen() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(explorer::hasThumbnail));
            var replacement = fx(() -> {
                var current = window.view.sceneSnapshot();
                var coloring = current.coloring();
                return current.withColoring(new ColoringSettings(coloring.palette(), coloring.paletteStops(),
                        3e307, coloring.offset(), false, OrbitTrap.NONE));
            });
            // Eight times the scale overflows a double; the map must not abort applying the scene.
            fx(() -> { window.view.applyScene(replacement); return null; });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()
                    && window.view.sceneSnapshot().equals(replacement)));
            fx(() -> {
                if (explorer.isShowing()) assertEquals(Double.MAX_VALUE, explorer.thumbnailColoring().colorScale());
                return null;
            });
        }
    }

    @Test
    void aPointFarOutsideTheMapMeasuresTheBoundaryInMapPoints() throws Exception {
        try (var window = new MainWindow()) {
            fx(() -> { window.view.setJuliaParameters(new JuliaParameters(4, 4)); return null; });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()));
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(explorer::hasThumbnail));
            fx(() -> {
                var map = explorer.map();
                // The press scales the gesture to reach (4, 4); the boundary must still be in map points.
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, JuliaExplorer.WIDTH - 1, 0, true));
                assertEquals(JuliaFramePacing.BOUNDARY_RANGE, explorer.boundaryDistance(new JuliaParameters(4, 4)));
                assertEquals(JuliaFramePacing.BOUNDARY_RANGE,
                        explorer.boundaryDistance(JuliaExplorer.point(JuliaExplorer.WIDTH - 1, 0)));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, JuliaExplorer.WIDTH - 1, 0, false));
                return null;
            });
        }
    }

    @Test
    void videoPathEnablesExportAndOpensItsSettings() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var export = (Button) scene.lookup("#julia-video-export");
                assertTrue(export.isDisabled());
                clickMap(explorer.map(), 55, 75);
                assertTrue(export.isDisabled());
                clickMap(explorer.map(), 185, 115);
                assertFalse(export.isDisabled());
                export.fire();
                if (MacParameterSheet.isAvailable()) {
                    var sheet = assertInstanceOf(MacJuliaVideoSheet.class, AppKitParameterProbe.activeSheet(window.stage));
                    AppKitParameterProbe.alertKey(sheet, "\u001b", (short) 53);
                } else {
                    var pane = Window.getWindows().stream().filter(Window::isShowing)
                            .map(shown -> shown.getScene().getRoot())
                            .filter(DialogPane.class::isInstance).map(DialogPane.class::cast)
                            .filter(dialog -> dialog.lookup("#video-duration") != null)
                            .findFirst().orElseThrow();
                    ((Button) pane.lookupButton(ButtonType.CANCEL)).fire();
                }
                return null;
            });
            awaitCondition(() -> fx(() -> !MacParameterSheet.hasOpenSheet(window.stage)));
            assertTrue(fx(explorer::isShowing));
        }
    }

    @Test
    void videoExportFinishesAfterTheParameterMapCloses(@TempDir Path destination) throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            var status = fx(() -> {
                var job = JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform());
                var draft = new JuliaVideoExportSettings.Draft(5, 0, 0, 0, "32", "24", "0.1", "20", "20");
                window.view.juliaVideoExport(window.stage).start(job, draft, destination.resolve("Julia.gif"));
                Label progress = Window.getWindows().stream().filter(Window::isShowing)
                        .map(shown -> shown.getScene().lookup("#video-export-progress-status"))
                        .filter(Label.class::isInstance).map(Label.class::cast)
                        .findFirst().orElseThrow();
                Stage progressWindow = (Stage) progress.getScene().getWindow();
                explorer.closeWithoutCommit();
                assertFalse(explorer.isShowing());
                assertTrue(progressWindow.isShowing(), "Closing the map must keep the progress window open");
                assertNotEquals("Cancelling…", progress.getText(), "Closing the map must keep the job running");
                assertSame(window.stage, progressWindow.getOwner());
                assertEquals(Modality.NONE, progressWindow.getModality());
                return progress;
            });
            awaitCondition(() -> fx(() -> status.getText().equals("GIF animation saved as Julia.gif.")));
            assertTrue(Files.size(destination.resolve("Julia.gif")) > 0);
            fx(() -> {
                var pane = (DialogPane) status.getScene().getRoot();
                ((Button) pane.lookupButton(ButtonType.CANCEL)).fire();
                return null;
            });
        }
    }

    @Test
    @EnabledOnOs(OS.MAC)
    void pathExposesTheThreeInputFieldsToAppKit() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            fx(() -> {
                var scene = explorer.getScene();
                // Glass may report a callback failure and still return a populated AX tree.
                var thread = Thread.currentThread();
                var original = thread.getUncaughtExceptionHandler();
                var errors = new ArrayList<Throwable>();
                thread.setUncaughtExceptionHandler((source, error) -> errors.add(error));
                try {
                    var exploreRoles = AppKitMenuProbe.toolbarChildRoles(explorer.getTitle());
                    assertTrue(exploreRoles.contains("AXPopUpButton"), exploreRoles::toString);
                    ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                    assertAccessiblePathFields(explorer);
                    clickMap(explorer.map(), 55, 50);
                    assertAccessiblePathFields(explorer);
                } catch (Throwable failure) {
                    errors.forEach(failure::addSuppressed);
                    throw failure;
                } finally {
                    thread.setUncaughtExceptionHandler(original);
                }
                if (!errors.isEmpty()) throw new AssertionError("Accessibility callback failed", errors.getFirst());
                // Native recursion is intermittent. Check the exposed children even on a warm JVM.
                var children = (List<?>) scene.getRoot().queryAccessibleAttribute(AccessibleAttribute.CHILDREN);
                for (String id : List.of("#julia-video-real", "#julia-video-imaginary", "#julia-video-duration")) {
                    assertTrue(children.contains(scene.lookup(id)), id + " must be directly accessible");
                }
                assertFalse(children.contains(scene.lookup("#julia-click-speed")));
                return null;
            });
        }
    }

    private static void assertAccessiblePathFields(JuliaExplorer explorer) {
        var roles = AppKitMenuProbe.toolbarChildRoles(explorer.getTitle());
        assertEquals(3, roles.stream().filter("AXTextField"::equals).count(), roles::toString);
    }

    @Test
    void keyframeFieldsApplyTogetherAndNavigateCoincidentAndOffMapPoints() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var draft = window.view.juliaVideoPathDraft();
                var current = window.view.sceneSnapshot().juliaParameters();
                var add = (Button) scene.lookup("#julia-video-add-current");
                var previous = (Button) scene.lookup("#julia-video-previous");
                var next = (Button) scene.lookup("#julia-video-next");
                var re = (TextField) scene.lookup("#julia-video-real");
                var im = (TextField) scene.lookup("#julia-video-imaginary");
                var preview = scene.lookup("#julia-video-preview");
                var export = scene.lookup("#julia-video-export");
                assertTrue(re.isDisabled() && im.isDisabled());
                add.fire();
                add.fire();
                assertEquals(List.of(current, current), draft.points());
                assertTrue(preview.isDisabled() && export.isDisabled());
                previous.fire();
                assertEquals(0, draft.selected());
                assertTrue(previous.isDisabled());
                re.requestFocus();
                re.selectAll();
                re.replaceSelection(" -3.1e2 ");
                im.setText("1e999");
                pressKey(re, KeyCode.ENTER);
                assertEquals(current, draft.point(0));
                assertTrue(treeVisible(scene.lookup("#julia-video-coordinate-message")));
                clickMap(explorer.map(), 80, 60);
                assertEquals("1e999", im.getText());
                assertEquals(" -3.1e2 ", re.getText());
                assertTrue(next.isDisabled());
                pressKey(im, KeyCode.ESCAPE);
                assertTrue(explorer.isShowing());
                assertEquals(Double.toString(current.real()), re.getText());
                assertEquals(Double.toString(current.imaginary()), im.getText());

                re.setText("-3.1e2");
                im.setText("-0");
                pressKey(im, KeyCode.ENTER);
                assertEquals(new JuliaParameters(-310, -0.0), draft.point(0));
                assertFalse(export.isDisabled() || preview.isDisabled());
                next.fire();
                assertEquals(1, draft.selected());
                re.setText(Double.toString(Math.nextUp(-310.0)));
                im.setText("0");
                pressKey(re, KeyCode.ENTER);
                previous.fire();
                assertEquals("-0.0", im.getText());
                next.fire();
                assertEquals(Double.toString(Math.nextUp(-310.0)), re.getText());
                assertFalse(export.isDisabled() || preview.isDisabled());
                re.setText("-310");
                pressKey(re, KeyCode.ENTER);
                assertTrue(export.isDisabled() && preview.isDisabled());
                assertTrue(treeVisible(scene.lookup("#julia-video-guidance")));
                re.requestFocus();
                re.selectAll();
                pressKey(re, KeyCode.DELETE);
                assertEquals(2, draft.size());
                pressKey(re, KeyCode.ESCAPE);
                explorer.map().requestFocus();
                pressKey(explorer.map(), KeyCode.DELETE);
                assertEquals(1, draft.size());
                assertEquals(0, draft.selected());
                assertEquals(current, window.view.sceneSnapshot().juliaParameters());
                return null;
            });
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"real", "imaginary"})
    void escapeAfterApplyingKeyframeCoordinatesClosesTheMap(String component) throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 55, 50);
                var field = (TextField) scene.lookup("#julia-video-" + component);
                field.requestFocus();
                field.setText("0.25");
                pressKey(field, KeyCode.ENTER);
                var point = window.view.juliaVideoPathDraft().point(0);
                assertEquals(0.25, component.equals("real") ? point.real() : point.imaginary());
                assertSame(field, scene.getFocusOwner());
                pressKey(field, KeyCode.ESCAPE);
                assertFalse(explorer.isShowing(), "Escape closes the map after Enter applied the edit");
                return null;
            });
        }
    }

    private static void pressKey(Node target, KeyCode code) {
        target.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    @Test
    void pendingCoordinatesSurviveReopeningAndAnOutOfRangeSplineCanBeCorrected() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 50, 50);
                clickMap(explorer.map(), 80, 90);
                clickMap(explorer.map(), 140, 140);
                ((TextField) scene.lookup("#julia-video-real")).setText("1e-");
                explorer.close();
                return null;
            });
            var reopened = openExplorer(window);
            fx(() -> {
                var scene = reopened.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var real = (TextField) scene.lookup("#julia-video-real");
                assertEquals("1e-", real.getText());
                assertTrue(scene.lookup("#julia-video-export").isDisabled());
                real.setText(Double.toString(Double.MAX_VALUE));
                pressKey(real, KeyCode.ENTER);
                assertTrue(treeVisible(scene.lookup("#julia-video-guidance")));
                assertTrue(scene.lookup("#julia-video-export").isDisabled());
                real.setText("0.25");
                pressKey(real, KeyCode.ENTER);
                assertFalse(scene.lookup("#julia-video-export").isDisabled());
                return null;
            });
        }
    }

    @Test
    void shiftDragUpdatesCoordinatesAndSplineBeforeRelease() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var map = explorer.map();
                clickMap(map, 50, 50);
                clickMap(map, 150, 50);
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 151, 50, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 251, 150, true, true));
                var expected = JuliaExplorer.point(160, 60);
                var re = (TextField) scene.lookup("#julia-video-real");
                var im = (TextField) scene.lookup("#julia-video-imaginary");
                var moved = JuliaParameterInput.parse(re.getText(), im.getText());
                assertEquals(expected.real(), moved.real(), 1e-15);
                assertEquals(expected.imaginary(), moved.imaginary(), 1e-15);
                assertEquals(moved, window.view.juliaVideoPathDraft().point(1));
                var overlay = (Canvas) scene.lookup("#julia-video-path");
                var snapshot = new SnapshotParameters();
                snapshot.setFill(Color.TRANSPARENT);
                var pixels = overlay.snapshot(snapshot, null).getPixelReader();
                assertEquals(Color.GOLD, pixels.getColor(160, 60));
                assertTrue(pixels.getColor(105, 55).getOpacity() > 0.9);
                assertEquals(0.0, pixels.getColor(105, 50).getOpacity());
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 251, 150, false));
                return null;
            });
        }
    }

    @Test
    void videoPathEditorSelectsTheNearestOfTwoOverlappingPoints() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var map = explorer.map();
                clickMap(map, 55, 50);
                clickMap(map, 90, 50);
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 90, 50, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 61, 50, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 61, 50, false));
                var status = (Label) scene.lookup("#julia-video-path-status");

                clickMap(map, 55, 50);
                assertEquals("Point 1 of 2", status.getText());
                ((Button) scene.lookup("#julia-video-remove-point")).fire();
                clickMap(map, 70, 50);
                assertEquals("Point 2 of 2", status.getText(), "Removing the first point must leave the second");
                var pixels = map.snapshot(null, null).getPixelReader();
                assertEquals(Color.WHITE, pixels.getColor(59, 50));
                return null;
            });
        }
    }

    @Test
    void projectRecoveryAcrossWindowsAndRestorePreviousDuringPreview(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("last-julia.fljp");
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            fx(() -> {
                window.view.juliaProjects.setRecoveryFile(file);
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                window.view.setJuliaParameters(new JuliaParameters(-0.62, 0.38));
                clickMap(explorer.map(), 45, 40);
                ((TextField) scene.lookup("#julia-video-duration")).setText("7.");
                ((TextField) scene.lookup("#julia-video-real")).setText("1e-");
                return null;
            });
        }
        awaitCondition(() -> java.nio.file.Files.exists(file));
        var saved = JuliaVideoProject.read(file);
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            var menu = fx(() -> {
                window.view.juliaProjects.setRecoveryFile(file);
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 90, 80);
                clickMap(explorer.map(), 200, 130);
                ((Button) scene.lookup("#julia-video-preview")).fire();
                var projects = (javafx.scene.control.MenuButton) scene.lookup("#julia-video-project");
                assertFalse(projects.isDisabled());
                projects.getItems().get(2).fire();
                return projects;
            });
            awaitCondition(() -> fx(() -> projectConfirmation(explorer) != null));
            fx(() -> {
                confirmProject(explorer);
                var scene = explorer.getScene();
                assertEquals("Preview", ((Button) scene.lookup("#julia-video-preview")).getText());
                assertEquals(new JuliaParameters(-0.62, 0.38), window.view.sceneSnapshot().juliaParameters());
                assertEquals(saved.points(), window.view.juliaVideoPathDraft().points());
                assertEquals("1e-", ((TextField) scene.lookup("#julia-video-real")).getText());
                assertEquals("7.", ((TextField) scene.lookup("#julia-video-duration")).getText());
                var export = window.view.juliaVideoExport(window.stage);
                var unsupported = JuliaVideoProject.capture(saved.scene().withViewport(
                        new Viewport("0", "0", "1e-100")), new JuliaVideoPathDraft(), saved.form());
                var current = export.project(window.view.sceneSnapshot());
                assertThrows(IllegalArgumentException.class, () -> window.view.juliaProjects.replace(
                        current, unsupported, window.view::applyProjectScene, export));
                assertEquals(current, export.project(window.view.sceneSnapshot()));
                menu.show();
                menu.hide();
                menu.getItems().get(3).fire();
                confirmProject(explorer);
                assertEquals(List.of(JuliaExplorer.point(90, 80), JuliaExplorer.point(200, 130)),
                        window.view.juliaVideoPathDraft().points());
                assertNull(window.view.juliaVideoPathDraft().edit());
                window.view.juliaProjects.setRecoveryFile(null);
                return null;
            });
        }
    }

    static DialogPane projectConfirmation(JuliaExplorer explorer) {
        return Window.getWindows().stream().filter(Window::isShowing)
                .filter(shown -> shown instanceof Stage stage && stage.getOwner() == explorer)
                .map(shown -> shown.getScene().getRoot())
                .filter(DialogPane.class::isInstance).map(DialogPane.class::cast)
                .filter(dialog -> "Replace the current scene and path?".equals(dialog.getHeaderText()))
                .findFirst().orElse(null);
    }

    static void confirmProject(JuliaExplorer explorer) {
        var pane = projectConfirmation(explorer);
        pane.getButtonTypes().stream().filter(type -> type.getText().equals("Open"))
                .map(type -> (Button) pane.lookupButton(type)).findFirst().orElseThrow().fire();
    }

    @Test
    void videoPathDraftSurvivesClosingTheMapAndSwitchingAwayFromJulia() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 45, 40);
                clickMap(explorer.map(), 230, 110);
                clickMap(explorer.map(), 120, 150);
                clickMap(explorer.map(), 230, 110);
                ((CheckBox) scene.lookup("#julia-video-boundary-slowdown")).setSelected(true);
                ((TextField) scene.lookup("#julia-video-duration")).setText("7.25");
                explorer.close();
                return null;
            });
            assertRestoredDraft(openExplorer(window), explorer);

            var reopened = openExplorer(window);
            fx(() -> {
                window.item("Fractal", "Mandelbrot").fire();
                assertFalse(reopened.isShowing(), "Leaving Julia must close the map");
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()));
            fx(() -> { window.item("Fractal", "Julia").fire(); return null; });
            // The map turned the Julia GPU mode on, so the returning Julia frame is not exportable.
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle()
                    && window.view.sceneSnapshot().fractal() == FractalPreset.JULIA));
            assertTrue(fx(window.view::showsJuliaGpuFrame));
            assertRestoredDraft(openExplorer(window), reopened);
        }
    }

    @Test
    void lastExportSettingsSurviveClosingTheMapAndSwitchingAwayFromJulia(@TempDir Path destination)
            throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            var status = fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 45, 40);
                clickMap(explorer.map(), 230, 110);
                var job = new JuliaVideoExportWindow.JobSnapshot(window.view.sceneSnapshot(),
                        window.view.juliaVideoPathDraft().path(), JuliaVideoTiming.uniform());
                var custom = new JuliaVideoExportSettings.Draft(5, 0, 0, 0, "40", "30", "0.3", "20", "20");
                window.view.juliaVideoExport(window.stage).start(job, custom, destination.resolve("Julia.gif"));
                var scene = explorer.getScene();
                assertEquals("0.3", ((TextField) scene.lookup("#julia-video-duration")).getText(),
                        "Accepted export timing is shown in the open Path editor");
                assertEquals("seconds at 20 fps", ((Label) scene.lookup("#julia-video-frame-rate")).getText());
                return Window.getWindows().stream().filter(Window::isShowing)
                        .map(shown -> shown.getScene().lookup("#video-export-progress-status"))
                        .filter(Label.class::isInstance).map(Label.class::cast)
                        .findFirst().orElseThrow();
            });
            awaitCondition(() -> fx(() -> status.getText().equals("GIF animation saved as Julia.gif.")));
            fx(() -> {
                ((Button) ((DialogPane) status.getScene().getRoot()).lookupButton(ButtonType.CANCEL)).fire();
                explorer.close();
                window.item("Fractal", "Mandelbrot").fire();
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()));
            fx(() -> { window.item("Fractal", "Julia").fire(); return null; });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle()
                    && window.view.sceneSnapshot().fractal() == FractalPreset.JULIA));

            var reopened = openExplorer(window);
            fx(() -> {
                assertNotSame(explorer, reopened);
                var scene = reopened.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var duration = (TextField) scene.lookup("#julia-video-duration");
                assertEquals("0.3", duration.getText(), "Path keeps the accepted export duration");
                assertEquals("seconds at 20 fps", ((Label) scene.lookup("#julia-video-frame-rate")).getText());
                // A Path edit is the duration the export settings open with.
                duration.setText("1.25");
                ((Button) scene.lookup("#julia-video-export")).fire();
                if (MacParameterSheet.isAvailable()) {
                    var sheet = assertInstanceOf(MacJuliaVideoSheet.class, AppKitParameterProbe.activeSheet(window.stage));
                    assertEquals("40", AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, 1)));
                    assertEquals("30", AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, 2)));
                    assertEquals("1.25", AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, 0)));
                    assertEquals("20", AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, 3)));
                    // Cancelled edits must not reach Path.
                    AppKitParameterProbe.select(AppKitParameterProbe.choice(sheet, 2), 3);
                    AppKitParameterProbe.action(sheet, "choiceChanged");
                    AppKitParameterProbe.setText(AppKitParameterProbe.textField(sheet, 0), "2.5");
                    assertEquals("2.5", AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, 0)));
                    assertEquals(3, AppKitParameterProbe.selectedIndex(AppKitParameterProbe.choice(sheet, 2)));
                    AppKitParameterProbe.action(sheet, "cancel");
                } else {
                    var pane = Window.getWindows().stream().filter(Window::isShowing)
                            .map(shown -> shown.getScene().getRoot())
                            .filter(DialogPane.class::isInstance).map(DialogPane.class::cast)
                            .filter(dialog -> dialog.lookup("#video-duration") != null)
                            .findFirst().orElseThrow();
                    assertEquals("40", ((javafx.scene.control.TextField) pane.lookup("#video-width")).getText());
                    assertEquals("30", ((javafx.scene.control.TextField) pane.lookup("#video-height")).getText());
                    assertEquals("1.25", ((javafx.scene.control.TextField) pane.lookup("#video-duration")).getText());
                    assertEquals("20", ((javafx.scene.control.TextField) pane.lookup("#video-fps")).getText());
                    // Cancelled edits must not reach Path.
                    ((javafx.scene.control.TextField) pane.lookup("#video-duration")).setText("2.5");
                    ((javafx.scene.control.MenuButton) pane.lookup("#video-rate")).getItems().get(3).fire();
                    ((Button) pane.lookupButton(ButtonType.CANCEL)).fire();
                }
                return null;
            });
            awaitCondition(() -> fx(() -> !MacParameterSheet.hasOpenSheet(window.stage)));
            fx(() -> {
                var scene = reopened.getScene();
                assertEquals("1.25", ((TextField) scene.lookup("#julia-video-duration")).getText(),
                        "Cancelling the export settings keeps Path's duration");
                assertEquals("seconds at 20 fps", ((Label) scene.lookup("#julia-video-frame-rate")).getText());
                assertEquals("1.25", window.view.juliaVideoPathDraft().duration());
                assertEquals("20", window.view.juliaVideoPathDraft().frameRate());
                return null;
            });
        }
    }

    /** The map is a new window that shows the earlier draft: three points, the second selected. */
    private static void assertRestoredDraft(JuliaExplorer explorer, JuliaExplorer closed) throws Exception {
        fx(() -> {
            assertNotSame(closed, explorer);
            var scene = explorer.getScene();
            var edit = (ToggleButton) scene.lookup("#julia-mode-path");
            if (!edit.isSelected()) edit.fire();
            assertTrue(((CheckBox) scene.lookup("#julia-video-boundary-slowdown")).isSelected());
            assertEquals("7.25", ((TextField) scene.lookup("#julia-video-duration")).getText(),
                    "The preview duration belongs to the session draft");
            assertEquals("Point 2 of 3", ((Label) scene.lookup("#julia-video-path-status")).getText());
            assertFalse(scene.lookup("#julia-video-export").isDisabled());
            var overlay = ((Canvas) scene.lookup("#julia-video-path")).snapshot(null, null).getPixelReader();
            assertEquals(Color.GOLD, overlay.getColor(230, 110));
            assertEquals(Color.WHITE, overlay.getColor(45, 40));
            assertEquals(Color.WHITE, overlay.getColor(120, 150));
            explorer.close();
            return null;
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void pathDragSurvivesPendingResizeOrGpuRefusal(boolean refuseGpu) throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
            var surface = fx(() -> (FractalSurface) window.view.getChildrenUnmodifiable().getFirst());
            int width = fx(surface::renderWidth);
            fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                if (refuseGpu) window.runtime.setEmptyResult(true);
                else window.stage.setWidth(window.stage.getWidth() + 40);
                return null;
            });
            awaitCondition(() -> fx(() -> {
                if (!refuseGpu && !window.view.hasPendingMainViewRender()) return false;
                var map = explorer.map();
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 45, 40, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 60, 70, true));
                return true;
            }));
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle()
                    && (refuseGpu ? window.view.explorerOnCpu() : surface.renderWidth() != width)));
            fx(() -> {
                var map = explorer.map();
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 120, 100, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 120, 100, false));
                var draft = window.view.juliaVideoPathDraft();
                var end = draft.point(0);
                assertEquals(120, JuliaExplorer.mapX(end), 1e-9);
                assertEquals(100, JuliaExplorer.mapY(end), 1e-9);
                boolean mac = System.getProperty("os.name").startsWith("Mac");
                map.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.Z, false, !mac, false, mac));
                assertTrue(draft.isEmpty(), "One shortcut undoes insertion and the entire drag");
                map.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.Z, true, !mac, false, mac));
                assertEquals(end, draft.point(0));
                return null;
            });
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"escape", "pause", "mode", "close"})
    void recordedStrokeCancellationPreservesHistory(String action) throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var map = explorer.map();
                clickMap(map, 20, 20);
                clickMap(map, 110, 130);
                ((Button) scene.lookup("#julia-video-undo")).fire();
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 40, 60, true, false, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 170, 60, true));
                switch (action) {
                    case "escape" -> pressKey(map, KeyCode.ESCAPE);
                    case "pause" -> {
                        explorer.setPreviewSupported(false);
                        explorer.setPreviewSupported(true);
                    }
                    case "mode" -> {
                        ((ToggleButton) scene.lookup("#julia-mode-explore")).fire();
                        ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                    }
                    case "close" -> explorer.close();
                    default -> throw new AssertionError(action);
                }
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 170, 120, false));
                return null;
            });
            var active = action.equals("close") ? openExplorer(window) : explorer;
            fx(() -> {
                var scene = active.getScene();
                var path = (ToggleButton) scene.lookup("#julia-mode-path");
                if (!path.isSelected()) path.fire();
                var draft = window.view.juliaVideoPathDraft();
                assertEquals(List.of(JuliaExplorer.point(20, 20)), draft.points());
                ((Button) scene.lookup("#julia-video-redo")).fire();
                assertEquals(List.of(JuliaExplorer.point(20, 20), JuliaExplorer.point(110, 130)), draft.points());
                ((Button) scene.lookup("#julia-video-undo")).fire();
                var map = active.map();
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 20, 20, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 70, 50, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 70, 50, false));
                assertEquals(List.of(JuliaExplorer.point(70, 50)), draft.points());
                return null;
            });
        }
    }

    @Test
    void optionDragAppendsOneEditableStrokeOnlyOnRelease() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                var map = explorer.map();
                var draft = window.view.juliaVideoPathDraft();
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 20, 20, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 20, 20, false));
                var original = draft.points();
                for (boolean cancel : List.of(true, false)) {
                    map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 45, 40, true, false, true));
                    map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 90, 40, true));
                    assertEquals(original, draft.points());
                    if (cancel) pressKey(map, KeyCode.ESCAPE);
                    map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 90, 100, false));
                    if (cancel) assertEquals(original, draft.points());
                }
                assertEquals(3, draft.selected());
                assertEquals(45, JuliaExplorer.mapX(draft.point(1)), 1e-8);
                assertEquals(40, JuliaExplorer.mapY(draft.point(2)), 1e-8);
                assertEquals(100, JuliaExplorer.mapY(draft.point(3)), 1e-8);
                var recorded = draft.points();
                var motion = draft.motion();
                ((Button) explorer.getScene().lookup("#julia-video-undo")).fire();
                assertEquals(original, draft.points());
                assertEquals(0, draft.selected());
                ((Button) explorer.getScene().lookup("#julia-video-redo")).fire();
                assertEquals(recorded, draft.points());
                assertEquals(motion, draft.motion());
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 90, 40, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 120, 40, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 120, 40, false));
                assertEquals(120, JuliaExplorer.mapX(draft.point(2)), 1e-8);
                return null;
            });
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void pausingOrClosingTheMapFinishesADragWithoutMouseRelease(boolean close) throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                var map = explorer.map();
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 45, 40, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 60, 70, true));
                var draft = window.view.juliaVideoPathDraft();
                assertFalse(draft.canUndo());
                if (close) explorer.close();
                else explorer.setPreviewSupported(false);
                assertTrue(draft.canUndo());
                draft.undo();
                assertTrue(draft.isEmpty());
                return null;
            });
        }
    }

    @Test
    @Tag("exclusive-desktop")
    void editMenuFollowsPathAndTextFocusWithoutChangingTheScene() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            fx(() -> { explorer.requestFocus(); return null; });
            awaitCondition(() -> fx(() -> explorer.isFocused() && window.view.isLatencyIdle()));
            fx(() -> {
                var original = window.view.sceneSnapshot();
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var undo = window.item("Edit", "Undo");
                var redo = window.item("Edit", "Redo");
                var draft = window.view.juliaVideoPathDraft();
                clickMap(explorer.map(), 45, 40);
                assertFalse(undo.isDisable());
                var field = (TextField) scene.lookup("#julia-video-real");
                field.requestFocus();
                String value = field.getText();
                field.appendText("x");
                undo.fire();
                assertEquals(value, field.getText());
                assertEquals(1, draft.size());
                explorer.map().requestFocus();
                assertFalse(undo.isDisable());
                undo.fire();
                assertTrue(draft.isEmpty());
                assertTrue(undo.isDisable());
                assertFalse(redo.isDisable());
                redo.fire();
                assertEquals(0, draft.selected());
                assertEquals(original, window.view.sceneSnapshot());
                return null;
            });
        }
    }

    @Test
    @Tag("exclusive-desktop")
    void keyboardRedoStillTargetsThePathAfterUndoDisablesKeyframes() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            fx(() -> { explorer.requestFocus(); return null; });
            awaitCondition(() -> fx(() -> explorer.isFocused() && window.view.isLatencyIdle()));
            var scene = fx(explorer::getScene);
            fx(() -> {
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 45, 40);
                var menu = (javafx.scene.control.MenuButton) scene.lookup("#julia-video-keyframes");
                menu.requestFocus();
                menu.getItems().get(1).fire();
                assertSame(menu, scene.getFocusOwner());
                var draft = window.view.juliaVideoPathDraft();
                assertEquals(2, draft.size());
                historyShortcut(scene, false);
                assertEquals(1, draft.size());
                historyShortcut(scene, false);
                assertTrue(draft.isEmpty());
                assertTrue(menu.isDisabled());
                return null;
            });
            // Let JavaFX finish focus traversal before sending Redo to the actual owner.
            awaitCondition(() -> fx(() -> scene.getFocusOwner() != null && !scene.getFocusOwner().isDisabled()));
            fx(() -> {
                assertSame(explorer.map(), scene.getFocusOwner());
                historyShortcut(scene, true);
                assertEquals(1, window.view.juliaVideoPathDraft().size(),
                        () -> "Redo was routed to " + scene.getFocusOwner());
                return null;
            });
        }
    }

    private static void historyShortcut(Scene scene, boolean redo) {
        boolean mac = System.getProperty("os.name").startsWith("Mac");
        scene.getFocusOwner().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.Z,
                redo, !mac, false, mac));
    }

    @Test
    void keyframeOrderSurvivesUndoRedoAndProjectReload(@TempDir Path directory) throws Exception {
        try (var window = new MainWindow()) {
            window.runtime.setAvailable(false);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            var scene = fx(explorer::getScene);
            var menu = fx(() -> {
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var playback = (ChoiceBox<?>) scene.lookup("#julia-video-playback");
                playback.getSelectionModel().select(playback.getItems().indexOf(JuliaVideoPath.Playback.CLOSED_PATH));
                var map = explorer.map();
                clickMap(map, 45, 40);
                clickMap(map, 140, 90);
                clickMap(map, 230, 110);
                var button = (MenuButton) scene.lookup("#julia-video-keyframes");
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 140, 90, true));
                assertTrue(button.isDisabled());
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 140, 90, false));
                return button;
            });
            var a = JuliaExplorer.point(45, 40);
            var b = JuliaExplorer.point(140, 90);
            var c = JuliaExplorer.point(230, 110);
            var current = fx(() -> window.view.sceneSnapshot().juliaParameters());
            record Step(String command, int selected, List<JuliaParameters> points) {}
            var before = new Step("", 1, List.of(a, b, c));
            for (var after : List.of(
                    new Step("Duplicate", 2, List.of(a, b, b, c)),
                    new Step("Insert Current After Selection", 3, List.of(a, b, b, current, c)),
                    new Step("Move Earlier", 2, List.of(a, b, current, b, c)),
                    new Step("Move Later", 3, List.of(a, b, b, current, c)),
                    new Step("Reverse Path", 1, List.of(c, current, b, b, a)),
                    new Step("Start Here", 0, List.of(current, b, b, a, c)))) {
                fx(() -> {
                    var command = menu.getItems().stream().filter(item -> after.command().equals(item.getText()))
                            .findFirst().orElseThrow();
                    assertFalse(menu.isDisabled() || command.isDisable(), after.command());
                    command.fire();
                    return null;
                });
                assertKeyframe(window, scene, after.points(), after.selected());
                fx(() -> { ((Button) scene.lookup("#julia-video-undo")).fire(); return null; });
                assertKeyframe(window, scene, before.points(), before.selected());
                fx(() -> { ((Button) scene.lookup("#julia-video-redo")).fire(); return null; });
                assertKeyframe(window, scene, after.points(), after.selected());
                before = after;
            }
            // Edit only the second occurrence of the coincident pair.
            fx(() -> {
                var next = (Button) scene.lookup("#julia-video-next");
                next.fire();
                next.fire();
                var real = (TextField) scene.lookup("#julia-video-real");
                real.setText("-0.5");
                pressKey(real, KeyCode.ENTER);
                return null;
            });
            assertKeyframe(window, scene, List.of(current, b, new JuliaParameters(-0.5, b.imaginary()), a, c), 2);
            var export = fx(() -> window.view.juliaVideoExport(window.stage));
            var project = fx(() -> export.project(window.view.sceneSnapshot()));
            var file = directory.resolve("reordered.fljp");
            project.save(file);
            var loaded = JuliaVideoProject.read(file);
            fx(() -> {
                ((Button) scene.lookup("#julia-video-remove-point")).fire();
                window.view.juliaProjects.replace(export.project(window.view.sceneSnapshot()), loaded,
                        window.view::applyProjectScene, export);
                assertEquals(project, export.project(window.view.sceneSnapshot()));
                return null;
            });
        }
    }

    private static void assertKeyframe(MainWindow window, Scene scene, List<JuliaParameters> points, int selected)
            throws Exception {
        var point = points.get(selected);
        fx(() -> {
            var draft = window.view.juliaVideoPathDraft();
            assertEquals(points, draft.points());
            assertEquals(selected, draft.selected());
            var overlay = (Canvas) scene.lookup("#julia-video-path");
            var pixels = overlay.snapshot(null, null).getPixelReader();
            assertEquals(Color.GOLD, pixels.getColor((int) Math.round(JuliaExplorer.mapX(point)),
                    (int) Math.round(JuliaExplorer.mapY(point))));
            return null;
        });
        awaitShown(window, point);
    }

    @Test
    void keyframeInsertionLocksAtCapacityAndUndoReenablesIt() throws Exception {
        try (var window = new MainWindow()) {
            var draft = fx(() -> {
                var path = window.view.juliaVideoPathDraft();
                while (path.size() < JuliaVideoPath.MAX_POINTS - 1) path.add(JuliaExplorer.point(45, 40));
                return path;
            });
            var explorer = openExplorer(window);
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var menu = (MenuButton) scene.lookup("#julia-video-keyframes");
                var insert = menu.getItems().get(0);
                var duplicate = menu.getItems().get(1);
                duplicate.fire();
                assertEquals(JuliaVideoPath.MAX_POINTS, draft.size());
                assertTrue(insert.isDisable() && duplicate.isDisable());
                ((Button) scene.lookup("#julia-video-undo")).fire();
                assertFalse(insert.isDisable() || duplicate.isDisable());
                insert.fire();
                assertEquals(JuliaVideoPath.MAX_POINTS, draft.size());
                assertTrue(insert.isDisable() && duplicate.isDisable());
                return null;
            });
        }
    }

    @Test
    void keyframeMenuKeepsSelectionAndRotatesOnlyClosedPaths() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var menu = (javafx.scene.control.MenuButton) scene.lookup("#julia-video-keyframes");
                var items = menu.getItems();
                var draft = window.view.juliaVideoPathDraft();
                assertTrue(menu.isDisabled());
                clickMap(explorer.map(), 45, 40);
                clickMap(explorer.map(), 230, 110);
                var first = draft.point(0);
                var last = draft.point(1);
                assertFalse(menu.isDisabled());
                assertTrue(items.get(3).isDisable());
                assertTrue(items.get(5).isDisable());
                items.get(2).fire();
                assertEquals(List.of(last, first), draft.points());
                assertTrue(items.get(2).isDisable());
                items.get(0).fire();
                var current = window.view.sceneSnapshot().juliaParameters();
                assertEquals(List.of(last, current, first), draft.points());
                assertEquals(1, draft.selected());
                ((Button) scene.lookup("#julia-video-undo")).fire();
                items.get(1).fire();
                items.get(2).fire();
                assertEquals(List.of(last, last, first), draft.points());
                assertEquals(0, draft.selected());
                var canvas = (Canvas) scene.lookup("#julia-video-path");
                assertEquals(Color.GOLD, canvas.snapshot(null, null).getPixelReader().getColor(230, 110));
                clickMap(explorer.map(), 230, 110);
                assertEquals(0, draft.selected(), "Pick the highlighted duplicate first");
                items.get(3).fire();
                var playback = (ChoiceBox<?>) scene.lookup("#julia-video-playback");
                playback.getSelectionModel().select(playback.getItems().indexOf(JuliaVideoPath.Playback.CLOSED_PATH));
                assertFalse(items.get(5).isDisable());
                items.get(5).fire();
                assertEquals(List.of(last, first, last), draft.points());
                assertEquals(0, draft.selected());
                ((TextField) scene.lookup("#julia-video-real")).appendText("x");
                assertTrue(menu.isDisabled());
                return null;
            });
        }
    }

    @Test
    void clearPathAsksFirstAndCancellingKeepsEveryEdit() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var clear = (Button) scene.lookup("#julia-video-clear-path");
                assertTrue(clear.isDisabled(), "An empty path has nothing to clear");
                clickMap(explorer.map(), 45, 40);
                assertFalse(clear.isDisabled(), "A single keyframe is already a nonempty path");
                clickMap(explorer.map(), 230, 110);
                var slowdown = (CheckBox) scene.lookup("#julia-video-boundary-slowdown");
                slowdown.setSelected(true);
                var duration = (TextField) scene.lookup("#julia-video-duration");
                duration.setText("3");
                var status = (Label) scene.lookup("#julia-video-path-status");

                clear.fire();
                var cancel = clearDialog(explorer);
                assertTrue(cancel.isDefaultButton(), "Return must keep the path");
                cancel.fire();
                assertEquals("Point 2 of 2", status.getText());
                assertFalse(scene.lookup("#julia-video-export").isDisabled());
                var overlay = ((Canvas) scene.lookup("#julia-video-path")).snapshot(null, null).getPixelReader();
                assertEquals(Color.GOLD, overlay.getColor(230, 110));
                assertEquals(Color.WHITE, overlay.getColor(45, 40));

                clear.fire();
                confirmClear(clearDialog(explorer));
                assertEquals("0 points", status.getText());
                assertTrue(scene.lookup("#julia-video-export").isDisabled());
                assertTrue(clear.isDisabled());
                assertTrue(slowdown.isSelected(), "Clearing the keyframes keeps the motion options");
                assertEquals("3", duration.getText(), "Clearing the keyframes keeps the preview duration");
                assertEquals(0, window.view.juliaVideoPathDraft().size());
                ((Button) scene.lookup("#julia-video-undo")).fire();
                assertEquals("Point 2 of 2", status.getText());
                assertFalse(scene.lookup("#julia-video-export").isDisabled());
                ((Button) scene.lookup("#julia-video-redo")).fire();
                assertEquals("0 points", status.getText());
                return null;
            });
        }
    }

    @Test
    void clearingThePathKeepsARunningExportSnapshot(@TempDir Path destination) throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            var status = fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 45, 40);
                clickMap(explorer.map(), 230, 110);
                var path = window.view.juliaVideoPathDraft().path();
                var points = path.points();
                var job = new JuliaVideoExportWindow.JobSnapshot(window.view.sceneSnapshot(), path,
                        JuliaVideoTiming.uniform());
                var draft = new JuliaVideoExportSettings.Draft(5, 0, 0, 0, "32", "24", "0.5", "20", "20");
                window.view.juliaVideoExport(window.stage).start(job, draft, destination.resolve("Julia.gif"));
                ((Button) scene.lookup("#julia-video-clear-path")).fire();
                confirmClear(clearDialog(explorer));
                assertEquals(0, window.view.juliaVideoPathDraft().size());
                assertEquals(points, job.path().points(), "Clearing the draft must not change the export's path");
                return Window.getWindows().stream().filter(Window::isShowing)
                        .map(shown -> shown.getScene().lookup("#video-export-progress-status"))
                        .filter(Label.class::isInstance).map(Label.class::cast)
                        .findFirst().orElseThrow();
            });
            awaitCondition(() -> fx(() -> status.getText().equals("GIF animation saved as Julia.gif.")));
            var reader = javax.imageio.ImageIO.getImageReadersByFormatName("gif").next();
            try (var input = javax.imageio.ImageIO.createImageInputStream(destination.resolve("Julia.gif").toFile())) {
                reader.setInput(input);
                assertEquals(10, reader.getNumImages(true), "The export renders its whole snapshot timeline");
            } finally {
                reader.dispose();
            }
            fx(() -> {
                ((Button) ((DialogPane) status.getScene().getRoot()).lookupButton(ButtonType.CANCEL)).fire();
                return null;
            });
        }
    }

    /** The Cancel button of the Clear Path confirmation the map shows. */
    private static Button clearDialog(JuliaExplorer explorer) {
        var pane = Window.getWindows().stream().filter(Window::isShowing)
                .filter(shown -> shown instanceof Stage stage && stage.getOwner() == explorer)
                .map(shown -> shown.getScene().getRoot())
                .filter(DialogPane.class::isInstance).map(DialogPane.class::cast)
                .filter(dialog -> "Clear Path?".equals(dialog.getHeaderText()))
                .findFirst().orElseThrow();
        return pane.getButtonTypes().stream().filter(type -> type.getText().equals("Cancel"))
                .map(type -> (Button) pane.lookupButton(type)).findFirst().orElseThrow();
    }

    private static void confirmClear(Button cancel) {
        var pane = (DialogPane) cancel.getScene().getRoot();
        pane.getButtonTypes().stream().filter(type -> type.getText().equals("Clear Path"))
                .map(type -> (Button) pane.lookupButton(type)).findFirst().orElseThrow().fire();
    }

    @Test
    void videoPathEditorHighlightsTheSelectedPointAroundTheLiveJuliaMarker() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                var current = window.view.displayedJuliaPoint();
                var map = explorer.map();
                double x = JuliaExplorer.mapX(current);
                double y = JuliaExplorer.mapY(current);
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                clickMap(map, x, y);
                var pixels = map.snapshot(null, null).getPixelReader();
                assertEquals(Color.ORANGERED, pixels.getColor((int) x, (int) y));
                var outline = pixels.getColor((int) x + 7, (int) y);
                // The map coordinates may put the outline between pixel centers.
                assertEquals(Color.GOLD.getRed(), outline.getRed(), 0.03);
                assertEquals(Color.GOLD.getGreen(), outline.getGreen(), 0.03);
                assertEquals(Color.GOLD.getBlue(), outline.getBlue(), 0.03);
                return null;
            });
        }
    }

    @Test
    void videoPathPreviewPausesPaletteAnimationAndDropsAnInFlightRecolor() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            var animation = (CheckMenuItem) fx(() -> window.item("Color", "Animate Palette"));
            var surface = fx(() -> (FractalSurface) window.view.getChildrenUnmodifiable().getFirst());
            Button play = fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 55, 75);
                clickMap(explorer.map(), 185, 115);
                ((CheckBox) explorer.getScene().lookup("#julia-video-boundary-slowdown")).setSelected(true);
                return (Button) explorer.getScene().lookup("#julia-video-preview");
            });
            // The selected keyframe pauses the animation. Restore the committed frame before starting it.
            awaitShown(window, JuliaExplorer.point(185, 115));
            fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-explore")).fire();
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                return null;
            });
            awaitShown(window, fx(() -> window.view.sceneSnapshot().juliaParameters()));

            int started = window.runtime.started();
            window.runtime.setGated(true);
            try {
                fx(() -> {
                    animation.setSelected(true);
                    animation.fire();
                    return null;
                });
                awaitCondition(() -> window.runtime.started() > started);
                FractalScene original = fx(() -> {
                    FractalScene before = window.view.sceneSnapshot();
                    play.fire();
                    return before;
                });
                window.runtime.release();
                awaitCondition(() -> window.runtime.started() > started + 1);
                fx(() -> {
                    assertEquals(original, window.view.sceneSnapshot(), "The cancelled recolor must not change the scene");
                    assertEquals(original.juliaParameters(), window.view.displayedJuliaPoint());
                    assertEquals(FakeJuliaPreviewRuntime.expectedColor(original.coloring(),
                            original.juliaParameters().real()), displayed(surface)[0]);
                    return null;
                });
                window.runtime.release();
                awaitCondition(() -> fx(() -> !original.juliaParameters().equals(window.view.displayedJuliaPoint())));
                awaitCondition(() -> window.runtime.started() > started + 2);
                fx(() -> {
                    assertTrue(animation.isSelected(), "Playback must suspend the animation without deselecting it");
                    assertEquals(original, window.view.sceneSnapshot());
                    JuliaParameters point = window.view.displayedJuliaPoint();
                    assertEquals(FakeJuliaPreviewRuntime.expectedColor(original.coloring(), point.real()),
                            displayed(surface)[0], "The preview frame must use the frozen palette");
                    play.fire();
                    assertEquals(original, window.view.sceneSnapshot());
                    return null;
                });
                window.runtime.setGated(false);
                window.runtime.release();
                awaitCondition(() -> fx(() -> original.juliaParameters().equals(window.view.displayedJuliaPoint())
                        && !original.coloring().equals(window.view.sceneSnapshot().coloring())));
                assertTrue(fx(animation::isSelected));
            } finally {
                window.runtime.setGated(false);
                window.runtime.release();
            }
        }
    }

    @ParameterizedTest
    @EnumSource(JuliaVideoPath.Playback.class)
    void videoPathEditorDrawsAndPlaysTheEditedTimelineWithoutChangingTheScene(JuliaVideoPath.Playback mode) throws Exception {
        try (var window = new MainWindow()) {
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            boolean couldUndo = fx(window.view::canUndo);
            var published = new ArrayList<JuliaParameters>();
            var first = JuliaExplorer.point(55, 50);
            var middle = JuliaExplorer.point(120, 42);
            var last = JuliaExplorer.point(224, 86);
            var settings = mode == JuliaVideoPath.Playback.ONE_WAY ? null : JuliaVideoTiming.BoundaryFieldSettings.DEFAULT;
            var timing = settings == null ? JuliaVideoTiming.uniform() : JuliaVideoTiming.boundarySlowdown(settings);
            var video = new JuliaVideo(original, JuliaVideoPath.of(List.of(first, middle, last), mode),
                    timing, BigDecimal.valueOf(5),
                    Integer.parseInt(JuliaVideoExportSettings.Draft.DEFAULT.frameRate()), 16, 16,
                    VideoRenderQuality.BASE, VideoFormat.GIF);
            var timeline = JuliaVideoTimeline.of(video,
                    settings == null ? null : JuliaVideoBoundaryField.compute(settings, () -> false));

            var preview = fx(() -> {
                var scene = explorer.getScene();
                var edit = (ToggleButton) scene.lookup("#julia-mode-path");
                edit.fire();
                var playback = (ChoiceBox<?>) scene.lookup("#julia-video-playback");
                assertEquals(JuliaVideoPath.Playback.ONE_WAY, playback.getValue());
                playback.getSelectionModel().select(playback.getItems().indexOf(mode));
                ((CheckBox) scene.lookup("#julia-video-boundary-slowdown")).setSelected(settings != null);
                var play = (Button) scene.lookup("#julia-video-preview");
                assertTrue(play.isDisabled());
                var map = explorer.map();
                clickMap(map, 224, 86);
                assertTrue(play.isDisabled());
                clickMap(map, 120, 75);
                clickMap(map, 55, 50);
                clickMap(map, 180, 175);
                ((Button) scene.lookup("#julia-video-remove-point")).fire();
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 120, 75, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 120, 42, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 120, 42, false));
                var menu = (javafx.scene.control.MenuButton) scene.lookup("#julia-video-keyframes");
                menu.getItems().get(4).fire();
                assertEquals(video.path(), window.view.juliaVideoPathDraft().path());
                var overlay = (Canvas) scene.lookup("#julia-video-path");
                assertTrue(overlay.isVisible());
                var snapshot = new SnapshotParameters();
                snapshot.setFill(Color.TRANSPARENT);
                var pixels = overlay.snapshot(snapshot, null).getPixelReader();
                assertEquals(Color.GOLD, pixels.getColor(120, 42), "The moved point is selected");
                assertEquals(0.0, pixels.getColor(120, 75).getOpacity(), "The old point was moved");
                assertEquals(0.0, pixels.getColor(180, 175).getOpacity(), "The removed point was erased");
                assertEquals(original, window.view.sceneSnapshot());
                assertFalse(play.isDisabled());
                window.view.setOnRenderingChanged(active -> {
                    if (!active) published.add(window.view.displayedJuliaPoint());
                });
                play.fire();
                assertTrue(playback.isDisabled());
                assertTrue(menu.isDisabled());
                return play;
            });
            awaitCondition(() -> fx(() -> "Preview".equals(preview.getText()) && window.view.isLatencyIdle()
                    && window.view.showsExplorerPoint(original.juliaParameters())));
            fx(() -> {
                var timelinePoints = new ArrayList<JuliaParameters>();
                for (int frame = 0; frame < timeline.frameCount(); frame++) timelinePoints.add(timeline.parameterAt(frame));
                // Replacing the keyframe frame in flight reports the committed frame still on screen.
                assertEquals(first, published.stream().filter(point -> !original.juliaParameters().equals(point))
                        .findFirst().orElseThrow(), "The keyframe frame in flight must not precede the preview");
                assertFalse(explorer.getScene().lookup("#julia-video-playback").isDisabled());
                assertTrue(published.contains(timelinePoints.getLast()), "The last sampled frame was published");
                if (mode == JuliaVideoPath.Playback.PING_PONG) {
                    assertTrue(published.contains(last), "The reversal was published");
                    assertTrue(published.indexOf(last) < published.lastIndexOf(timelinePoints.getLast()),
                            "The preview returned after the reversal");
                }
                assertTrue(published.size() > 3, "The live renderer published intermediate points");
                // Slow previews may skip frames. Match forward only, including the return leg.
                int next = 0;
                for (var point : published) {
                    if (original.juliaParameters().equals(point)) continue;
                    while (next < timelinePoints.size()) {
                        var expected = timelinePoints.get(next);
                        if (Math.hypot(point.real() - expected.real(), point.imaginary() - expected.imaginary()) < 1e-12) {
                            break;
                        }
                        next++;
                    }
                    assertTrue(next < timelinePoints.size(), "Preview out of export order at " + point);
                    next++;
                }
                assertEquals(original, window.view.sceneSnapshot());
                assertEquals(couldUndo, window.view.canUndo(), "The preview must not create history");
                return null;
            });
        }
    }

    @Test
    void sharedDurationAndFrameRateSetThePreviewWhateverTheMoveSpeed() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            var first = JuliaExplorer.point(55, 50);
            var last = JuliaExplorer.point(224, 86);
            var reachedEnd = new java.util.concurrent.CompletableFuture<Void>();
            var published = new ArrayList<JuliaParameters>();
            var committed = fx(() -> window.view.sceneSnapshot().juliaParameters());
            var started = fx(() -> {
                var scene = explorer.getScene();
                var choice = (ChoiceBox<?>) scene.lookup("#julia-click-speed");
                // At Very slow the former speed-scaled preview took about 20 seconds.
                choice.getSelectionModel().select(choice.getItems().indexOf(JuliaClickSpeed.VERY_SLOW));
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var duration = (TextField) scene.lookup("#julia-video-duration");
                assertEquals("5", duration.getText());
                assertEquals("seconds at " + JuliaVideoExportSettings.Draft.DEFAULT.frameRate() + " fps", ((Label) scene.lookup("#julia-video-frame-rate")).getText());
                // As if accepted in the export settings: Path shows the shared timing at once.
                window.view.juliaVideoPathDraft().setTiming("0.55", "10");
                assertEquals("0.55", duration.getText());
                assertEquals("seconds at 10 fps", ((Label) scene.lookup("#julia-video-frame-rate")).getText());
                clickMap(explorer.map(), 55, 50);
                clickMap(explorer.map(), 224, 86);
                window.view.setOnRenderingChanged(active -> {
                    if (active) return;
                    published.add(window.view.displayedJuliaPoint());
                    if (last.equals(window.view.displayedJuliaPoint())) reachedEnd.complete(null);
                });
                ((Button) scene.lookup("#julia-video-preview")).fire();
                assertTrue(duration.isDisabled(), "The duration is fixed while the preview plays");
                return System.nanoTime();
            });
            reachedEnd.get(4, TimeUnit.SECONDS);
            awaitCondition(() -> fx(() -> !explorer.isPreviewingVideo()));
            // round(0.55 × 10) = 6 frames: the last is due after 0.5 s and the playback lasts 0.6 s.
            // Very slow (0.25×) would stretch the playback to about 2 s.
            double seconds = (System.nanoTime() - started) * 1e-9;
            assertTrue(seconds >= 0.55, "The preview ended early: " + seconds + " s");
            assertTrue(seconds < 1.5, "The preview followed Move speed: " + seconds + " s");
            assertFalse(fx(() -> explorer.getScene().lookup("#julia-video-duration").isDisabled()));
            var video = new JuliaVideo(fx(window.view::sceneSnapshot), new JuliaVideoPath(List.of(first, last)),
                    JuliaVideoTiming.uniform(), new BigDecimal("0.55"), 10, 16, 16,
                    VideoRenderQuality.BASE, VideoFormat.GIF);
            var timeline = JuliaVideoTimeline.of(video);
            var frames = new ArrayList<JuliaParameters>();
            for (int frame = 0; frame < timeline.frameCount(); frame++) frames.add(timeline.parameterAt(frame));
            assertEquals(6, frames.size());
            assertTrue(published.contains(first), "The first endpoint was shown");
            assertTrue(published.stream().filter(point -> !point.equals(committed)).allMatch(frames::contains),
                    "Every preview frame is a frame of the 10 fps export timeline: " + published);
        }
    }

    @Test
    void exploreAndPathModesSwapTheirControlsAndKeepTheDraft() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            var original = fx(window.view::sceneSnapshot);
            fx(() -> {
                var scene = explorer.getScene();
                var explore = (ToggleButton) scene.lookup("#julia-mode-explore");
                var path = (ToggleButton) scene.lookup("#julia-mode-path");
                var speed = scene.lookup("#julia-click-speed");
                var real = scene.lookup("#julia-coordinate-real");
                var preview = (Button) scene.lookup("#julia-video-preview");
                var export = (Button) scene.lookup("#julia-video-export");
                var duration = (TextField) scene.lookup("#julia-video-duration");
                var slowdown = scene.lookup("#julia-video-boundary-slowdown");
                var status = (Label) scene.lookup("#julia-video-path-status");
                var overlay = (Canvas) scene.lookup("#julia-video-path");
                double width = explorer.getWidth();
                double rootWidth = scene.getRoot().prefWidth(-1);
                assertTrue(explore.isSelected());
                assertTrue(treeVisible(speed) && treeVisible(real));
                for (var node : List.of(preview, export, duration, slowdown, status, overlay)) {
                    assertFalse(treeVisible(node), node.getId() + " belongs to Path");
                }
                explore.fire();
                assertTrue(explore.isSelected(), "Choosing the selected segment keeps it selected");

                path.fire();
                assertTrue(path.isSelected() && !explore.isSelected());
                assertEquals(width, explorer.getWidth(), "Switching modes keeps the panel width");
                assertEquals(rootWidth, scene.getRoot().prefWidth(-1), "Path rows do not widen the panel");
                assertFalse(treeVisible(speed) || treeVisible(real), "Path replaces Re/Im and Move speed");
                for (var node : List.of(preview, export, duration, slowdown, status, overlay)) {
                    assertTrue(treeVisible(node), node.getId() + " is shown in Path");
                }
                assertTrue(export.getStyleClass().contains("primary"));
                assertFalse(preview.getStyleClass().contains("primary"));
                var guidance = (Label) scene.lookup("#julia-video-guidance");
                assertTrue(treeVisible(guidance));
                assertEquals("Click the map to add at least two distinct points.", guidance.getText());
                clickMap(explorer.map(), 55, 50);
                assertEquals("Point 1 of 1", status.getText());
                clickMap(explorer.map(), 55, 50);
                assertEquals("Point 1 of 1", status.getText(), "Clicking the only point selects it");
                assertTrue(treeVisible(guidance));
                clickMap(explorer.map(), 224, 86);
                assertFalse(treeVisible(guidance));
                assertEquals("Point 2 of 2", status.getText());
                assertFalse(preview.isDisabled() || export.isDisabled());

                duration.setText("0");
                var error = (Label) scene.lookup("#julia-video-duration-error");
                assertTrue(treeVisible(error));
                assertTrue(error.getText().startsWith("Enter a duration"));
                assertTrue(preview.isDisabled(), "An invalid duration cannot be previewed");
                assertEquals(width, explorer.getWidth(), "The error wraps within the panel width");
                return null;
            });
            awaitCondition(() -> fx(() -> {
                var scene = explorer.getScene();
                double rows = scene.getRoot().prefHeight(scene.getWidth());
                return scene.getHeight() >= rows - 0.5 && scene.getHeight() < rows + 1
                        && scene.lookup("#julia-video-duration-error").localToScene(
                                scene.lookup("#julia-video-duration-error").getLayoutBounds()).getMaxY() <= scene.getHeight();
            }));
            fx(() -> {
                var scene = explorer.getScene();
                var explore = (ToggleButton) scene.lookup("#julia-mode-explore");
                var path = (ToggleButton) scene.lookup("#julia-mode-path");
                var speed = scene.lookup("#julia-click-speed");
                var real = scene.lookup("#julia-coordinate-real");
                var preview = (Button) scene.lookup("#julia-video-preview");
                var duration = (TextField) scene.lookup("#julia-video-duration");
                var status = (Label) scene.lookup("#julia-video-path-status");
                var overlay = (Canvas) scene.lookup("#julia-video-path");
                var error = (Label) scene.lookup("#julia-video-duration-error");
                double width = explorer.getWidth();
                explore.fire();
                assertEquals(width, explorer.getWidth());
                assertTrue(treeVisible(speed) && treeVisible(real));
                assertFalse(treeVisible(overlay));
                path.fire();
                assertEquals("0", duration.getText(), "Switching modes keeps the duration draft");
                assertEquals("Point 2 of 2", status.getText(), "Switching modes keeps the path and selection");
                assertEquals(Color.GOLD, overlay.snapshot(null, null).getPixelReader().getColor(224, 86));
                duration.setText("2.5");
                assertFalse(treeVisible(error));
                assertFalse(preview.isDisabled());
                assertEquals(original, window.view.sceneSnapshot(), "Editing the path leaves the scene unchanged");
                return null;
            });
        }
    }

    private static boolean treeVisible(javafx.scene.Node node) {
        for (var current = node; current != null; current = current.getParent()) {
            if (!current.isVisible()) return false;
        }
        return true;
    }

    @ParameterizedTest
    @EnumSource(JuliaVideoPath.Playback.class)
    void mixedSegmentsMatchExportAfterRestart(JuliaVideoPath.Playback mode, @TempDir Path directory) throws Exception {
        var source = JuliaSegmentFixture.draft(mode);
        var path = source.path();
        assertEquals(3, path.points().size());
        assertEquals(new JuliaVideoPath.Segment(true, JuliaVideoPath.Pace.CONSTANT, 50), path.motion().getFirst());
        assertEquals(JuliaVideoPath.Pace.EASE, path.motion().get(1).pace());
        var video = new JuliaVideo(JULIA, path, JuliaSegmentFixture.TIMING, BigDecimal.valueOf(2), 16,
                160, 120, VideoRenderQuality.BASE, VideoFormat.GIF);
        var timeline = JuliaVideoTimeline.of(video,
                JuliaVideoBoundaryField.compute(video.timing().boundaryField(), () -> false));
        assertEquals(path.first(), timeline.parameterAt(1), "The first hold spans multiple frames");
        assertPlaybackAfterRestart(source, video, timeline, directory);
    }

    @ParameterizedTest
    @EnumSource(JuliaStrokeFixture.class)
    void recordedStrokeMatchesExportAfterRestart(JuliaStrokeFixture stroke, @TempDir Path directory) throws Exception {
        JuliaVideoPathDraft source;
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            var afterRedo = fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var map = explorer.map();
                var draft = window.view.juliaVideoPathDraft();
                var expected = stroke.seed();
                if (!expected.isEmpty()) clickMap(map, 20, 160);
                draft.setTiming(expected.duration(), expected.frameRate());
                var start = stroke.vertices.getFirst();
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, start.x(), start.y(), true, false, true));
                for (int i = 1; i < stroke.vertices.size(); i++) {
                    var from = stroke.vertices.get(i - 1);
                    var to = stroke.vertices.get(i);
                    for (int step = 1; step <= 300; step++) {
                        boolean end = i == stroke.vertices.size() - 1 && step == 300;
                        map.fireEvent(pointer(map, end ? MouseEvent.MOUSE_RELEASED : MouseEvent.MOUSE_DRAGGED,
                                from.x() + (to.x() - from.x()) * step / 300.0,
                                from.y() + (to.y() - from.y()) * step / 300.0, !end));
                    }
                }
                var points = new ArrayList<>(expected.points());
                for (var vertex : stroke.vertices) points.add(JuliaExplorer.point(vertex.x(), vertex.y()));
                assertEquals(points, draft.points());
                assertEquals(points.size() - 1, draft.selected());
                for (int i = expected.size(); i < draft.size(); i++) {
                    assertEquals(new JuliaVideoPath.Segment(true, JuliaVideoPath.Pace.AUTO, 0), draft.motion().get(i));
                }
                assertEquals(stroke.recorded().path(), draft.path());
                var corner = stroke.vertices.get(1);
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, corner.x(), corner.y(), true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, corner.x(), 100, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, corner.x(), 100, false));
                var edited = draft.points();
                assertEquals(100, JuliaExplorer.mapY(edited.get(expected.size() + 1)), 1e-8);
                var undo = (Button) scene.lookup("#julia-video-undo");
                undo.fire();
                assertEquals(points, draft.points());
                ((Button) scene.lookup("#julia-video-redo")).fire();
                assertEquals(edited, draft.points());
                return JuliaVideoProject.capture(JULIA, draft, new JuliaVideoExportSettings.Form(
                        JuliaVideoExportSettings.Draft.DEFAULT));
            });
            var editedFile = directory.resolve("edited.fljp");
            afterRedo.save(editedFile);
            var reopened = new JuliaVideoPathDraft();
            reopened.restore(JuliaVideoProject.read(editedFile));
            assertEquals(afterRedo.points(), reopened.points());
            assertEquals(afterRedo.selected(), reopened.selected());
            source = fx(() -> {
                ((Button) explorer.getScene().lookup("#julia-video-undo")).fire();
                var draft = window.view.juliaVideoPathDraft();
                assertEquals(stroke.recorded().path(), draft.path());
                return draft;
            });
        }
        var video = new JuliaVideo(JULIA, source.path(), JuliaVideoTiming.uniform(), BigDecimal.valueOf(2), 16,
                160, 120, VideoRenderQuality.BASE, VideoFormat.GIF);
        assertPlaybackAfterRestart(source, video, JuliaVideoTimeline.of(video), directory);
    }

    private void assertPlaybackAfterRestart(JuliaVideoPathDraft source, JuliaVideo video,
                                            JuliaVideoTimeline timeline, Path directory) throws Exception {
        var file = directory.resolve("motion.fljp");
        JuliaVideoProject.capture(JULIA, source, new JuliaVideoExportSettings.Form(
                JuliaVideoExportSettings.Draft.DEFAULT)).save(file);
        var project = JuliaVideoProject.read(file);
        var path = source.path();
        try (var window = new MainWindow()) {
            fx(() -> {
                var draft = window.view.juliaVideoPathDraft();
                draft.restore(project);
                assertEquals(source.motion(), draft.motion());
                assertEquals(path, draft.path());
                return null;
            });
            var explorer = openExplorer(window);
            var scene = fx(explorer::getScene);
            var slider = fx(() -> {
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var overlay = (Canvas) scene.lookup("#julia-video-path");
                var snapshot = new SnapshotParameters();
                snapshot.setFill(Color.TRANSPARENT);
                var pixels = overlay.snapshot(snapshot, null).getPixelReader();
                if (source.boundarySlowdown()) {
                    assertEquals(Color.WHITE, pixels.getColor(130, 60));
                } else {
                    for (int frame = 0; frame < timeline.frameCount(); frame++) {
                        var point = timeline.parameterAt(frame);
                        assertTrue(pixels.getColor((int) JuliaExplorer.mapX(point),
                                (int) JuliaExplorer.mapY(point)).getOpacity() > 0, "Off stroke at frame " + frame);
                    }
                }
                for (var point : path.outline()) {
                    assertTrue(pixels.getColor((int) JuliaExplorer.mapX(point),
                            (int) JuliaExplorer.mapY(point)).getOpacity() > 0, "Missing stroke at " + point);
                }
                return (Slider) scene.lookup("#julia-video-scrub");
            });
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            record Sample(int frame, String time, JuliaParameters point) {}
            var samples = new ArrayList<Sample>();
            var time = fx(() -> (Label) scene.lookup("#julia-video-time"));
            // The clock advances only after the previous frame is visible. Read it before
            // the time label changes, including the final reset and holds with no new render.
            javafx.beans.value.ChangeListener<Number> capture = (value, before, after) ->
                    samples.add(new Sample(before.intValue(), time.getText(), window.view.displayedJuliaPoint()));
            var play = fx(() -> {
                var button = (Button) scene.lookup("#julia-video-preview");
                slider.valueProperty().addListener(capture);
                button.fire();
                return button;
            });
            awaitCondition(() -> fx(() -> "Preview".equals(play.getText()) && window.view.isLatencyIdle()));
            fx(() -> {
                slider.valueProperty().removeListener(capture);
                assertTrue(samples.size() > 3);
                for (var sample : samples) {
                    assertEquals(timeline.parameterAt(sample.frame()), sample.point(), sample.toString());
                    assertEquals(frameTime(video, sample.frame()), sample.time());
                }
                assertEquals(video.frameCount() - 1, samples.getLast().frame());
                return null;
            });
            // Start at the end so even frame zero triggers a value change.
            for (int i = video.frameCount() - 1; i >= 0; i--) {
                int frame = i;
                fx(() -> {
                    slider.setValue(frame);
                    assertEquals(frameTime(video, frame), ((Label) scene.lookup("#julia-video-time")).getText());
                    return null;
                });
                awaitShown(window, timeline.parameterAt(frame));
            }
        }
    }

    private static String frameTime(JuliaVideo video, int frame) {
        return String.format(java.util.Locale.ROOT, "%.3f s", video.timestampSeconds(frame));
    }

    @Test
    void segmentMenuUpdatesScrubAndUndo() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            var expected = fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 45, 40);
                clickMap(explorer.map(), 230, 110);
                var draft = window.view.juliaVideoPathDraft();
                draft.setTiming("1", "11");
                var menu = (javafx.scene.control.MenuButton) scene.lookup("#julia-video-keyframes");
                var shape = (javafx.scene.control.Menu) menu.getItems().get(7);
                var pace = (javafx.scene.control.Menu) menu.getItems().get(8);
                var hold = (javafx.scene.control.Menu) menu.getItems().get(9);
                assertTrue(hold.isDisable());
                ((Button) scene.lookup("#julia-video-previous")).fire();
                assertFalse(hold.isDisable());
                shape.getItems().get(1).fire();
                pace.getItems().get(1).fire();
                hold.getItems().get(3).fire();
                var frozen = draft.path();
                ((Button) scene.lookup("#julia-video-undo")).fire();
                assertEquals(0, draft.selectedMotion().holdPercent());
                assertEquals(50, frozen.motion().getFirst().holdPercent());
                ((Button) scene.lookup("#julia-video-redo")).fire();
                assertEquals(frozen, draft.path());
                var video = new JuliaVideo(window.view.sceneSnapshot(), frozen, JuliaVideoTiming.uniform(),
                        BigDecimal.ONE, 11, 301, 201, VideoRenderQuality.BASE, VideoFormat.GIF);
                ((Slider) scene.lookup("#julia-video-scrub")).setValue(7);
                return JuliaVideoTimeline.of(video).parameterAt(7);
            });
            awaitShown(window, expected);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void scrubUsesExportFramesAndRestoresTheCommittedScene(boolean gpu) throws Exception {
        try (var window = new MainWindow()) {
            window.runtime.setAvailable(gpu);
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            boolean undo = fx(window.view::canUndo);
            var path = JuliaVideoPath.of(List.of(JuliaExplorer.point(45, 40), JuliaExplorer.point(230, 110)),
                    JuliaVideoPath.Playback.PING_PONG);
            var settings = JuliaVideoTiming.BoundaryFieldSettings.DEFAULT;
            var video = new JuliaVideo(original, path, JuliaVideoTiming.boundarySlowdown(settings),
                    new BigDecimal("1.05"), 10, 301, 201, VideoRenderQuality.BASE, VideoFormat.GIF);
            var timeline = JuliaVideoTimeline.of(video, JuliaVideoBoundaryField.compute(settings, () -> false));
            var slider = fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var scrub = (Slider) scene.lookup("#julia-video-scrub");
                assertTrue(scrub.isDisabled());
                clickMap(explorer.map(), 45, 40);
                clickMap(explorer.map(), 230, 110);
                window.view.juliaVideoPathDraft().setTiming("1.05", "10");
                ((CheckBox) scene.lookup("#julia-video-boundary-slowdown")).setSelected(true);
                var mode = (ChoiceBox<?>) scene.lookup("#julia-video-playback");
                mode.getSelectionModel().select(mode.getItems().indexOf(path.playback()));
                assertFalse(scrub.isDisabled());
                assertEquals(video.frameCount() - 1, scrub.getMax());
                scrub.setValue(2);
                scrub.setValue(4);
                scrub.setValue(7.8);
                return scrub;
            });
            awaitShown(window, timeline.parameterAt(8));
            fx(() -> {
                assertEquals("0.800 s", ((Label) explorer.getScene().lookup("#julia-video-time")).getText());
                assertFalse(explorer.getScene().lookup("#julia-video-export").isDisabled());
                slider.setValue(0);
                slider.setValue(3);
                slider.setValue(slider.getMax());
                return null;
            });
            awaitShown(window, timeline.parameterAt(video.frameCount() - 1));
            fx(() -> {
                ((Button) explorer.getScene().lookup("#julia-video-preview")).fire();
                assertEquals(0, slider.getValue());
                assertFalse(explorer.showsTransientPathFrame());
                return null;
            });
            awaitShown(window, original.juliaParameters());
            assertEquals(original, fx(window.view::sceneSnapshot));
            assertEquals(undo, fx(window.view::canUndo));
        }
    }

    @Test
    void frameButtonRendersTheScrubbedExportFrameAndKeepsScrubbing() throws Exception {
        try (var window = new MainWindow()) {
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            var draft = new JuliaVideoExportSettings.Draft(5, 1, 0, 0, "48", "32", "0.9", "10", "20");
            var path = new JuliaVideoPath(List.of(JuliaExplorer.point(45, 40), JuliaExplorer.point(230, 110)));
            var settings = JuliaVideoTiming.BoundaryFieldSettings.DEFAULT;
            var video = new JuliaVideo(original, path, JuliaVideoTiming.boundarySlowdown(settings),
                    new BigDecimal("0.9"), 10, 48, 32, VideoRenderQuality.ANTIALIASED, VideoFormat.GIF);
            var timeline = JuliaVideoTimeline.of(video, JuliaVideoBoundaryField.compute(settings, () -> false));
            var button = fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                var frame = (Button) scene.lookup("#julia-video-export-frame");
                assertTrue(frame.isDisabled());
                clickMap(explorer.map(), 45, 40);
                assertTrue(frame.isDisabled());
                clickMap(explorer.map(), 230, 110);
                window.view.juliaVideoExport(window.stage).accept(draft);
                ((CheckBox) scene.lookup("#julia-video-boundary-slowdown")).setSelected(true);
                assertFalse(frame.isDisabled());
                ((Slider) scene.lookup("#julia-video-scrub")).setValue(6);
                return frame;
            });
            awaitShown(window, timeline.parameterAt(6));
            fx(() -> {
                assertFalse(button.isDisabled());
                assertTrue(button.getWidth() >= button.prefWidth(-1), "The caption is not truncated");
                button.fire();
                return null;
            });
            awaitCondition(() -> fx(() -> JuliaVideoExportFxTest.frameStatus()
                    .equals("Frame 7 of 9 · 0.600 s · 48 × 32 · High · 100%, before encoding")));
            int[] expected = com.shangin.fractal.export.JuliaVideoFramePreview.render(video, null, 6, () -> false);
            fx(() -> {
                var image = (javafx.scene.image.ImageView) JuliaVideoExportFxTest.frameStage().getScene()
                        .lookup("#video-frame-image");
                assertArrayEquals(expected, JuliaVideoExportFxTest.pixels(image));
                assertTrue(explorer.isPreviewingVideo(), "The main window keeps the scrubbed frame");
                var preview = (Button) explorer.getScene().lookup("#julia-video-preview");
                preview.fire();
                preview.fire();
                assertTrue(button.isDisabled(), "Playback has no scrubbed frame");
                preview.fire();
                return null;
            });
            awaitShown(window, original.juliaParameters());
            assertEquals(original, fx(window.view::sceneSnapshot));
        }
    }

    @Test
    void invalidTimingDisablesSeekingUntilBothValuesAreValid() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 45, 40);
                clickMap(explorer.map(), 230, 110);
                var draft = window.view.juliaVideoPathDraft();
                var scrub = (Slider) scene.lookup("#julia-video-scrub");
                var preview = scene.lookup("#julia-video-preview");
                var error = (Label) scene.lookup("#julia-video-duration-error");
                var caption = (Label) scene.lookup("#julia-video-frame-rate");
                draft.setTiming("", "0");
                assertTrue(scrub.isDisabled() && preview.isDisabled());
                assertTrue(error.getText().startsWith("Enter a duration"));
                draft.setTiming("0.55", "0");
                assertTrue(scrub.isDisabled() && preview.isDisabled());
                assertTrue(error.getText().contains("frame rate"));
                assertEquals("seconds", caption.getText());
                draft.setTiming("", "10");
                assertTrue(scrub.isDisabled() && preview.isDisabled());
                assertEquals("seconds at 10 fps", caption.getText());
                draft.setTiming("0.55", "10");
                assertFalse(error.isVisible());
                assertFalse(scrub.isDisabled() || preview.isDisabled());
                assertEquals(5, scrub.getMax());
                scrub.setValue(1);
                assertEquals("0.100 s", ((Label) scene.lookup("#julia-video-time")).getText());
                scrub.setValue(0);
                return null;
            });
            awaitShown(window, JuliaExplorer.point(45, 40));
        }
    }

    @Test
    void continuousCpuScrubbingPublishesTheInFlightFrameThenOnlyTheLatestRequest() throws Exception {
        var backend = new CountingBackend();
        try (var window = new MainWindow(new JuliaCpuPreview(backend))) {
            window.runtime.setAvailable(false);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            assertTrue(fx(window.view::explorerOnCpu));
            var slider = fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 45, 40);
                clickMap(explorer.map(), 230, 110);
                window.view.juliaVideoPathDraft().setTiming("1", "10");
                return (Slider) scene.lookup("#julia-video-scrub");
            });
            awaitShown(window, JuliaExplorer.point(230, 110));
            var video = new JuliaVideo(fx(window.view::sceneSnapshot), fx(() -> window.view.juliaVideoPathDraft().path()),
                    JuliaVideoTiming.uniform(), BigDecimal.ONE, 10, 320, 240, VideoRenderQuality.BASE, VideoFormat.GIF);
            var timeline = JuliaVideoTimeline.of(video);
            var published = new ArrayList<JuliaParameters>();
            int calls = backend.calls.get();
            var gate = new CountDownLatch(1);
            backend.gate = gate;
            try {
                fx(() -> {
                    window.view.setOnRenderingChanged(active -> {
                        if (!active) published.add(window.view.displayedJuliaPoint());
                    });
                    slider.setValue(1);
                    return null;
                });
                awaitCondition(() -> backend.calls.get() > calls);
                // Input outruns the CPU regardless of the machine's render speed.
                fx(() -> {
                    for (int frame = 2; frame <= 8; frame++) slider.setValue(frame);
                    return null;
                });
            } finally {
                backend.gate = null;
                gate.countDown();
            }
            awaitShown(window, timeline.parameterAt(8));
            assertEquals(List.of(timeline.parameterAt(1), timeline.parameterAt(8)), fx(() -> List.copyOf(published)));
        }
    }

    @Test
    void resizeSupersedesScrubbingAndStopCancelsPendingPreparation() throws Exception {
        try (var window = new MainWindow()) {
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            var slider = fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 45, 40);
                clickMap(explorer.map(), 230, 110);
                ((CheckBox) scene.lookup("#julia-video-boundary-slowdown")).setSelected(true);
                var scrub = (Slider) scene.lookup("#julia-video-scrub");
                scrub.setValue(5);
                ((Button) scene.lookup("#julia-video-preview")).fire();
                assertFalse(explorer.showsTransientPathFrame());
                return scrub;
            });
            awaitShown(window, original.juliaParameters());
            fx(() -> { slider.setValue(slider.getMax()); return null; });
            awaitShown(window, JuliaExplorer.point(230, 110));
            fx(() -> {
                window.stage.setWidth(window.stage.getWidth() + 40);
                return null;
            });
            awaitShown(window, original.juliaParameters());
            assertFalse(fx(explorer::showsTransientPathFrame));
            assertEquals(0.0, fx(slider::getValue));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void switchingToExploreDuringPlaybackRestoresTheCommittedFrameAndKeepsTheDraft(boolean gpu) throws Exception {
        try (var window = new MainWindow()) {
            window.runtime.setAvailable(gpu);
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            boolean couldUndo = fx(window.view::canUndo);
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 45, 40);
                clickMap(explorer.map(), 230, 110);
                ((TextField) scene.lookup("#julia-video-duration")).setText("20");
                ((Button) scene.lookup("#julia-video-preview")).fire();
                return null;
            });
            // Switch only after playback has published a frame away from the committed point.
            awaitCondition(() -> fx(() -> explorer.isPreviewingVideo()
                    && !original.juliaParameters().equals(window.view.displayedJuliaPoint())));
            fx(() -> {
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-explore")).fire();
                assertFalse(explorer.isPreviewingVideo(), "Leaving Path must stop playback");
                assertTrue(explorer.isShowing());
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle()
                    && original.juliaParameters().equals(window.view.displayedJuliaPoint())));
            assertEquals(gpu, fx(window.view::showsJuliaGpuFrame));
            assertTrue(fx(window.view::canExportPng));
            if (!gpu) assertTrue(fx(window.view::hasExportableFrame));
            fx(() -> {
                assertEquals(original, window.view.sceneSnapshot(), "Playback must not change the scene");
                assertEquals(couldUndo, window.view.canUndo(), "Playback must not create history");
                assertMapCoordinates(explorer.map(), original.juliaParameters());
                var scene = explorer.getScene();
                ((ToggleButton) scene.lookup("#julia-mode-path")).fire();
                assertEquals("Point 2 of 2", ((Label) scene.lookup("#julia-video-path-status")).getText());
                assertEquals("20", ((TextField) scene.lookup("#julia-video-duration")).getText());
                assertEquals("Preview", ((Button) scene.lookup("#julia-video-preview")).getText());
                assertFalse(scene.lookup("#julia-video-preview").isDisabled());
                assertEquals(2, window.view.juliaVideoPathDraft().size());
                return null;
            });
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void closingVideoPathEditorRestoresTheCommittedFrameDuringPlayback(boolean gpu) throws Exception {
        try (var window = new MainWindow()) {
            window.runtime.setAvailable(gpu);
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 45, 40);
                clickMap(explorer.map(), 230, 110);
                ((CheckBox) explorer.getScene().lookup("#julia-video-boundary-slowdown")).setSelected(true);
                ((Button) explorer.getScene().lookup("#julia-video-preview")).fire();
                return null;
            });
            awaitCondition(() -> fx(() -> !original.juliaParameters().equals(window.view.displayedJuliaPoint())));
            fx(() -> {
                explorer.close();
                assertFalse(explorer.isShowing());
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle()
                    && original.juliaParameters().equals(window.view.displayedJuliaPoint())));
            assertEquals(gpu, fx(window.view::showsJuliaGpuFrame));
            assertTrue(fx(window.view::canExportPng));
            if (!gpu) assertTrue(fx(window.view::hasExportableFrame));
            assertEquals(original, fx(window.view::sceneSnapshot));
        }
    }

    @Test
    void cpuPreviewFailureRestoresCommittedPixelsAndKeepsDraftPausedUntilRetry() throws Exception {
        var failure = new IllegalStateException("injected CPU preview failure");
        var backend = new CountingBackend();
        try (var window = new MainWindow(new JuliaCpuPreview(backend))) {
            window.runtime.setAvailable(false);
            var surface = fx(() -> (FractalSurface) window.view.getChildrenUnmodifiable().getFirst());
            var original = fx(window.view::sceneSnapshot);
            var pixels = fx(() -> displayed(surface));
            var error = new AtomicReference<Throwable>();
            var map = openExplorer(window);
            fx(() -> {
                window.view.setOnRenderError(error::set);
                ((ToggleButton) map.getScene().lookup("#julia-mode-path")).fire();
                clickMap(map.map(), 45, 40);
                clickMap(map.map(), 230, 110);
                window.view.setOnRenderingChanged(active -> {
                    if (!active && !original.juliaParameters().equals(window.view.displayedJuliaPoint())) {
                        window.view.setOnRenderingChanged(ignored -> {});
                        backend.nextFailure.set(failure);
                    }
                });
                ((Button) map.getScene().lookup("#julia-video-preview")).fire();
                return null;
            });
            awaitCondition(() -> error.get() != null);
            assertSame(failure, error.get());
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()));
            fx(() -> {
                assertTrue(map.isShowing() && map.isPaused());
                assertFalse(map.isPreviewingVideo());
                var reason = (Label) map.getScene().lookup("#julia-map-pause");
                assertTrue(reason.isVisible());
                assertEquals("Render failed. Retry via Render > Explore…", reason.getText());
                assertEquals(original, window.view.sceneSnapshot());
                assertEquals(original.juliaParameters(), window.view.displayedJuliaPoint());
                assertArrayEquals(pixels, displayed(surface));
                return null;
            });
            assertSame(map, openExplorer(window));
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && !map.isPaused()));
            fx(() -> {
                assertFalse(map.map().isDisabled());
                assertFalse(map.getScene().lookup("#julia-video-export").isDisabled());
                var overlay = (Canvas) map.getScene().lookup("#julia-video-path");
                assertEquals(Color.GOLD, overlay.snapshot(null, null).getPixelReader().getColor(230, 110));
                ((Button) map.getScene().lookup("#julia-video-preview")).fire();
                return null;
            });
            awaitCondition(() -> fx(() -> map.isPreviewingVideo()
                    && !original.juliaParameters().equals(window.view.displayedJuliaPoint())));
        }
    }

    @Test
    void synchronousGpuLossDuringDragDoesNotReplayAbandonedPoint() throws Exception {
        try (var window = new MainWindow()) {
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
            var original = fx(window.view::displayedJuliaPoint);
            fx(() -> {
                var map = explorer.map();
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 100, 90, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 220, 90, true));
                window.runtime.setAvailable(false);
                explorer.advanceFrame(System.nanoTime());
                assertTrue(window.view.explorerOnCpu());
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()));
            double x = Math.rint(JuliaExplorer.mapX(original)) - 3;
            double y = Math.rint(JuliaExplorer.mapY(original));
            fx(() -> {
                assertEquals(original, window.view.displayedJuliaPoint());
                clickMap(explorer.map(), x, y);
                // The first click pulse sets the clock without submitting a frame.
                explorer.advanceFrame(System.nanoTime());
                assertTrue(window.view.isLatencyIdle(), "The abandoned drag point was resubmitted");
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()
                    && JuliaExplorer.point(x, y).equals(window.view.displayedJuliaPoint())));
        }
    }

    @Test
    void changingMainViewSettingsStopsVideoPreviewAndRendersTheNewScene() throws Exception {
        try (var window = new MainWindow()) {
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            var preview = fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 55, 75);
                clickMap(explorer.map(), 185, 115);
                var play = (Button) explorer.getScene().lookup("#julia-video-preview");
                play.fire();
                return play;
            });
            awaitCondition(() -> fx(() -> !original.juliaParameters().equals(window.view.displayedJuliaPoint())));
            var iterations = new IterationSettings(123, 0);
            fx(() -> {
                window.view.setIterations(iterations);
                assertEquals("Preview", preview.getText(), "A main-view render must stop playback");
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle()
                    && window.view.showsExplorerPoint(original.juliaParameters())));
            assertEquals(original.withIterations(iterations), fx(window.view::sceneSnapshot));
            assertEquals(123, window.runtime.lastMaxIterations());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theSelectedOrEditedKeyframeShowsInTheMainViewWithoutChangingTheScene(boolean gpu) throws Exception {
        try (var window = new MainWindow()) {
            window.runtime.setAvailable(gpu);
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            boolean couldUndo = fx(window.view::canUndo);
            var draft = fx(window.view::juliaVideoPathDraft);
            fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                assertEquals(original.juliaParameters(), window.view.displayedJuliaPoint(),
                        "Entering Path keeps the committed frame");
                clickMap(explorer.map(), 45, 40);
                clickMap(explorer.map(), 230, 110);
                return null;
            });
            awaitShown(window, JuliaExplorer.point(230, 110));
            fx(() -> {
                ((Button) explorer.getScene().lookup("#julia-video-previous")).fire();
                return null;
            });
            awaitShown(window, JuliaExplorer.point(45, 40));
            fx(() -> {
                var map = explorer.map();
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 45, 40, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 52, 55, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 60, 70, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 60, 70, false));
                return null;
            });
            var moved = fx(() -> draft.point(0));
            awaitShown(window, moved);
            fx(() -> {
                ((Button) explorer.getScene().lookup("#julia-video-undo")).fire();
                assertEquals(0, draft.selected());
                assertEquals(JuliaExplorer.point(45, 40), draft.point(0));
                return null;
            });
            awaitShown(window, JuliaExplorer.point(45, 40));
            fx(() -> {
                var scene = explorer.getScene();
                ((Button) scene.lookup("#julia-video-redo")).fire();
                assertEquals(moved, draft.point(0));
                ((TextField) scene.lookup("#julia-video-real")).setText("-0.5");
                assertTrue(scene.lookup("#julia-video-undo").isDisabled());
                var imaginary = (TextField) scene.lookup("#julia-video-imaginary");
                imaginary.setText("0.5");
                pressKey(imaginary, KeyCode.ENTER);
                return null;
            });
            awaitShown(window, new JuliaParameters(-0.5, 0.5));
            fx(() -> {
                assertEquals(original, window.view.sceneSnapshot(), "Showing a keyframe must not change the scene");
                assertEquals(couldUndo, window.view.canUndo(), "Showing a keyframe must not create history");
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-explore")).fire();
                return null;
            });
            awaitShown(window, original.juliaParameters());
            assertEquals(gpu, fx(window.view::showsJuliaGpuFrame));
            assertTrue(fx(window.view::canExportPng));
            fx(() -> {
                assertEquals(original, window.view.sceneSnapshot());
                assertEquals(couldUndo, window.view.canUndo());
                assertMapCoordinates(explorer.map(), original.juliaParameters());
                return null;
            });
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void removingTheLastSelectedKeyframeAndClosingTheMapRestoreTheCommittedFrame(boolean gpu) throws Exception {
        try (var window = new MainWindow()) {
            window.runtime.setAvailable(gpu);
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 230, 110);
                return null;
            });
            awaitShown(window, JuliaExplorer.point(230, 110));
            fx(() -> {
                ((Button) explorer.getScene().lookup("#julia-video-remove-point")).fire();
                return null;
            });
            awaitShown(window, original.juliaParameters());
            fx(() -> {
                clickMap(explorer.map(), 45, 40);
                return null;
            });
            awaitShown(window, JuliaExplorer.point(45, 40));
            fx(() -> {
                explorer.close();
                return null;
            });
            awaitShown(window, original.juliaParameters());
            assertEquals(gpu, fx(window.view::showsJuliaGpuFrame));
            assertEquals(original, fx(window.view::sceneSnapshot));
            assertEquals(1, fx(() -> window.view.juliaVideoPathDraft().size()));
        }
    }

    @Test
    void aNewKeyframeSelectionRejectsTheFrameInFlight() throws Exception {
        try (var window = new MainWindow()) {
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
            var first = JuliaExplorer.point(45, 40);
            var second = JuliaExplorer.point(230, 110);
            var published = new ArrayList<JuliaParameters>();
            fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                window.view.setOnRenderingChanged(active -> {
                    if (!active) published.add(window.view.displayedJuliaPoint());
                });
                return null;
            });
            int started = window.runtime.started();
            window.runtime.setGated(true);
            try {
                fx(() -> {
                    clickMap(explorer.map(), 45, 40);
                    return null;
                });
                awaitCondition(() -> window.runtime.started() > started);
                fx(() -> {
                    clickMap(explorer.map(), 230, 110);
                    // Hold the FX thread, so no pulse runs: the selection itself must have replaced
                    // the first frame, which returns while the second frame waits to start.
                    window.runtime.release();
                    awaitOnFxThread(() -> window.runtime.started() > started + 1,
                            "The second selection did not replace the frame in flight");
                    return null;
                });
                window.runtime.setGated(false);
                window.runtime.release();
                awaitShown(window, second);
            } finally {
                window.runtime.setGated(false);
                window.runtime.release();
                window.runtime.release();
            }
            fx(() -> {
                assertFalse(published.contains(first), "A frame of an earlier selection was published: " + published);
                assertEquals(original, window.view.sceneSnapshot());
                return null;
            });
        }
    }

    @Test
    void startingPreviewReplacesAKeyframeFrameInFlightWithTheFirstPreviewFrame() throws Exception {
        try (var window = new MainWindow()) {
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
            var middle = JuliaExplorer.point(120, 42);
            var play = fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 45, 40);
                clickMap(explorer.map(), 120, 42);
                clickMap(explorer.map(), 230, 110);
                return (Button) explorer.getScene().lookup("#julia-video-preview");
            });
            awaitShown(window, JuliaExplorer.point(230, 110));
            var published = new ArrayList<JuliaParameters>();
            int started = window.runtime.started();
            window.runtime.setGated(true);
            try {
                fx(() -> {
                    ((Button) explorer.getScene().lookup("#julia-video-previous")).fire();
                    return null;
                });
                awaitCondition(() -> window.runtime.started() > started);
                fx(() -> {
                    window.view.setOnRenderingChanged(active -> {
                        if (!active) published.add(window.view.displayedJuliaPoint());
                    });
                    play.fire();
                    // Without a pulse, only the start of playback can have replaced the keyframe frame.
                    window.runtime.release();
                    awaitOnFxThread(() -> window.runtime.started() > started + 1,
                            "Starting the preview did not replace the keyframe frame in flight");
                    return null;
                });
                window.runtime.setGated(false);
                window.runtime.release();
                awaitCondition(() -> fx(() -> "Preview".equals(play.getText()) && window.view.isLatencyIdle()
                        && window.view.showsExplorerPoint(original.juliaParameters())));
            } finally {
                window.runtime.setGated(false);
                window.runtime.release();
                window.runtime.release();
            }
            fx(() -> {
                assertTrue(published.contains(JuliaExplorer.point(230, 110)), "Playback reached its end");
                assertFalse(published.contains(middle),
                        "The keyframe frame in flight appeared after playback started: " + published);
                assertEquals(original, window.view.sceneSnapshot());
                return null;
            });
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aKeyframeSelectedWhileAResizeWaitsNeverAppearsBeforeTheResizeRender(boolean startPreview) throws Exception {
        try (var window = new MainWindow()) {
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
            var selected = JuliaExplorer.point(230, 110);
            var surface = fx(() -> (FractalSurface) window.view.getChildrenUnmodifiable().getFirst());
            int width = fx(surface::renderWidth);
            var published = new ArrayList<JuliaParameters>();
            fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 45, 40);
                return null;
            });
            awaitShown(window, JuliaExplorer.point(45, 40));
            var play = fx(() -> {
                window.view.setOnRenderingChanged(active -> {
                    if (!active) published.add(window.view.displayedJuliaPoint());
                });
                window.stage.setWidth(window.stage.getWidth() + 40);
                return (Button) explorer.getScene().lookup("#julia-video-preview");
            });
            var acted = new java.util.concurrent.atomic.AtomicBoolean();
            // Select and start playback while the resize still waits to render.
            awaitCondition(() -> fx(() -> {
                if (!window.view.hasPendingMainViewRender()) return false;
                if (acted.getAndSet(true)) return true;
                clickMap(explorer.map(), 230, 110);
                if (startPreview) play.fire();
                return true;
            }));
            awaitCondition(() -> fx(() -> surface.renderWidth() != width && window.view.isLatencyIdle()
                    && "Preview".equals(play.getText())));
            fx(() -> {
                assertFalse(published.contains(selected),
                        "A keyframe frame appeared before the pending resize render: " + published);
                assertEquals(original.juliaParameters(), window.view.displayedJuliaPoint(),
                        "The resize render supersedes the keyframe and the preview");
                assertFalse(explorer.showsTransientPathFrame());
                assertEquals(2, window.view.juliaVideoPathDraft().size());
                return null;
            });
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void leavingPathDuringAKeyframeRenderCancelsItAndRestoresTheCommittedFrame(boolean gpu) throws Exception {
        var backend = new CountingBackend();
        try (var window = new MainWindow(new JuliaCpuPreview(backend))) {
            window.runtime.setAvailable(gpu);
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            assertEquals(!gpu, fx(window.view::explorerOnCpu));
            var keyframe = JuliaExplorer.point(230, 110);
            var published = new ArrayList<JuliaParameters>();
            fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                window.view.setOnRenderingChanged(active -> {
                    if (!active) published.add(window.view.displayedJuliaPoint());
                });
                return null;
            });
            int started = window.runtime.started();
            int calls = backend.calls.get();
            var gate = new CountDownLatch(1);
            if (gpu) window.runtime.setGated(true);
            else backend.gate = gate;
            try {
                fx(() -> {
                    clickMap(explorer.map(), 230, 110);
                    return null;
                });
                awaitCondition(() -> gpu ? window.runtime.started() > started : backend.calls.get() > calls);
                fx(() -> {
                    assertFalse(window.view.isLatencyIdle(), "The keyframe frame is still rendering");
                    ((ToggleButton) explorer.getScene().lookup("#julia-mode-explore")).fire();
                    return null;
                });
            } finally {
                backend.gate = null;
                gate.countDown();
                window.runtime.setGated(false);
                window.runtime.release();
                window.runtime.release();
            }
            awaitShown(window, original.juliaParameters());
            assertEquals(gpu, fx(window.view::showsJuliaGpuFrame));
            assertTrue(fx(window.view::canExportPng));
            if (!gpu) assertTrue(fx(window.view::hasExportableFrame));
            fx(() -> {
                assertFalse(published.contains(keyframe), "The cancelled keyframe frame was published: " + published);
                assertEquals(original, window.view.sceneSnapshot());
                return null;
            });
        }
    }

    @Test
    void aMainViewRenderSupersedesTheShownKeyframe() throws Exception {
        try (var window = new MainWindow()) {
            var original = fx(window.view::sceneSnapshot);
            var explorer = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                clickMap(explorer.map(), 230, 110);
                return null;
            });
            awaitShown(window, JuliaExplorer.point(230, 110));
            var iterations = new IterationSettings(123, 0);
            fx(() -> {
                window.view.setIterations(iterations);
                assertFalse(explorer.showsTransientPathFrame(), "A main-view render ends the keyframe display");
                return null;
            });
            awaitShown(window, original.juliaParameters());
            assertEquals(original.withIterations(iterations), fx(window.view::sceneSnapshot));
            assertEquals(123, window.runtime.lastMaxIterations());
            fx(() -> {
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-explore")).fire();
                assertTrue(window.view.isLatencyIdle(), "Leaving Path after a superseding render renders nothing");
                return null;
            });
        }
    }

    /** Waits on the FX thread itself, so no pulse or queued FX work can run meanwhile. */
    private static void awaitOnFxThread(BooleanSupplier condition, String message) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) fail(message);
            Thread.sleep(2);
        }
    }

    private static void awaitShown(MainWindow window, JuliaParameters point) throws Exception {
        awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && point.equals(window.view.displayedJuliaPoint())));
    }

    private static void clickMap(Pane map, double x, double y) {
        map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, x, y, true));
        map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, x, y, false));
    }

    /**
     * Shortens a click's glide where the settled point only sets up the state under test. The default
     * pacing and every speed preset are covered by the tests that follow the marker.
     */
    private static void speedUpClicks(JuliaExplorer explorer) throws Exception {
        fx(() -> {
            var choice = (ChoiceBox<?>) explorer.getScene().lookup("#julia-click-speed");
            choice.getSelectionModel().select(choice.getItems().indexOf(JuliaClickSpeed.VERY_FAST));
            return null;
        });
    }

    private static JuliaExplorer openExplorer(MainWindow window) throws Exception {
        return fx(() -> {
            window.item("Render", JuliaExplorer.TITLE).fire();
            return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                    .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
        });
    }

    private static void assertThumbnailMatchesPreview(JuliaExplorer explorer) throws Exception {
        var coloring = fx(explorer::thumbnailColoring);
        int[] expected;
        try (var renderer = new com.shangin.fractal.render.ScenePreviewRenderer()) {
            expected = renderer.render(FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE)
                    .withIterations(new IterationSettings(80, 0)).withColoring(coloring),
                    JuliaExplorer.WIDTH, JuliaExplorer.HEIGHT, () -> false);
        }
        int[] actual = fx(() -> {
            int[] pixels = new int[JuliaExplorer.WIDTH * JuliaExplorer.HEIGHT];
            for (int y = 0; y < JuliaExplorer.HEIGHT; y++) {
                for (int x = 0; x < JuliaExplorer.WIDTH; x++) pixels[y * JuliaExplorer.WIDTH + x] = explorer.thumbnailArgb(x, y);
            }
            return pixels;
        });
        assertArrayEquals(expected, actual, "The thumbnail must use the scene palette");
    }

    @Test
    void parameterMapFollowsGpuFramesAndCommitsOneUndoableSceneOnTheExactFrame() throws Exception {
        try (var window = new MainWindow()) {
            window.runtime.showIsolatedBrightPixel();
            var initial = fx(window.view::sceneSnapshot);
            int cpuCalls = window.cpu.calls.get();
            var toggle = window.juliaGpuItem();
            assertFalse(fx(toggle::isSelected));
            var map = fx(() -> {
                window.item("Render", JuliaExplorer.TITLE).fire();
                assertTrue(toggle.isSelected());
                assertTrue(window.view.juliaGpu());
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow().map();
            });
            awaitCondition(() -> fx(() -> window.view.showsJuliaGpuFrame() && window.view.isLatencyIdle()));
            var surface = fx(() -> (FractalSurface) window.view.getChildrenUnmodifiable().getFirst());
            var imageView = fx(() -> (ImageView) surface.getChildrenUnmodifiable().getFirst());
            fx(() -> {
                assertEquals(surface.renderWidth(), imageView.getImage().getWidth());
                assertEquals(surface.renderHeight(), imageView.getImage().getHeight());
                assertEquals(0xff303030, imageView.getImage().getPixelReader().getArgb(1, 1));
                return null;
            });
            var dragPositions = new java.util.ArrayList<Double>();
            var marker = fx(() -> (javafx.scene.shape.Circle) map.getChildrenUnmodifiable().get(1));
            fx(() -> {
                dragPositions.add(marker.getCenterX());
                marker.centerXProperty().addListener((obs, before, after) -> dragPositions.add(after.doubleValue()));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 70, 60, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 220, 70, true));
                return null;
            });
            awaitCondition(() -> fx(() -> dragPositions.size() >= 4));
            fx(() -> {
                assertTrue(marker.getCenterX() < 220);
                assertMapCoordinates(map, JuliaExplorer.point(marker.getCenterX(), marker.getCenterY()));
                assertEquals(surface.renderWidth(), imageView.getImage().getWidth());
                assertEquals(surface.renderHeight(), imageView.getImage().getHeight());
                assertEquals(surface.getWidth(), imageView.getFitWidth());
                assertEquals(surface.getHeight(), imageView.getFitHeight());
                assertEquals(0xff303030, imageView.getImage().getPixelReader().getArgb(1, 1));
                assertEquals(0xff202020, imageView.getImage().getPixelReader().getArgb(2, 1));
                assertEquals(initial, window.view.sceneSnapshot());
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 150, 90, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 90, 75, false));
                return null;
            });
            var dragged = initial.withJuliaParameters(JuliaExplorer.point(90, 75));
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()
                    && window.view.sceneSnapshot().equals(dragged)));
            // The boundary slowdown starts with the thumbnail; the click below checks it.
            var explorer = (JuliaExplorer) fx(() -> map.getScene().getWindow());
            awaitCondition(() -> fx(explorer::hasThumbnail));
            var positions = new java.util.ArrayList<Double>();
            var lastAnimatedGpuCall = new AtomicInteger();
            fx(() -> {
                imageView.imageProperty().addListener((observable, before, after) -> {
                    if (window.view.sceneSnapshot().equals(dragged)) lastAnimatedGpuCall.set(window.runtime.calls());
                });
                int expectedWidth = surface.renderWidth();
                int expectedHeight = surface.renderHeight();
                assertEquals(dragged, surface.completedRender().scene(), "The settled point renders exactly");
                assertFalse(window.view.showsJuliaGpuFrame());
                assertTrue(window.view.juliaGpu(), "The Julia GPU mode stays on");
                assertEquals(cpuCalls + 1, window.cpu.calls.get(), "Only the settled point renders on the CPU");
                assertEquals(expectedWidth, window.view.exportTarget().width());
                assertEquals(expectedHeight, window.view.exportTarget().height());
                assertEquals(expectedWidth, imageView.getImage().getWidth());
                assertEquals(expectedHeight, imageView.getImage().getHeight());
                assertEquals(surface.getWidth(), imageView.getFitWidth());
                assertEquals(surface.getHeight(), imageView.getFitHeight());
                // The first frame closes one drag step; later ones as many as their frame time.
                double start = dragPositions.get(0);
                assertEquals(start + JuliaExplorer.DRAG_FRACTION * (220 - start), dragPositions.get(1), 1e-9);
                double longest = JuliaExplorer.dragFraction(
                        JuliaFramePacing.MAX_FRAME_SECONDS * 1e9 / JuliaExplorer.DRAG_STEP_NANOS);
                for (int i = 2; i <= 3; i++) {
                    double previous = dragPositions.get(i - 1);
                    double fraction = (dragPositions.get(i) - previous) / (220 - previous);
                    assertTrue(fraction > 0 && fraction <= longest + 1e-9, "Drag step " + i + ": " + fraction);
                }
                assertEquals(90, marker.getCenterX(), 1e-9);
                assertMapCoordinates(map, dragged.juliaParameters());
                marker.centerXProperty().addListener((obs, before, after) -> positions.add(after.doubleValue()));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 169, 110, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 170, 110, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 170, 110, false));
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()
                    && window.view.sceneSnapshot().equals(initial.withJuliaParameters(JuliaExplorer.point(170, 110)))));
            // The path crosses the main cardioid's edge. Each marker position is one advance of
            // the pacing from the previous one, which never covers more than the boundary speed
            // over the longest counted frame, however long the real frame took.
            fx(() -> {
                // Pacing points per map point along x on this line.
                double length = Math.hypot(80, 35) / 80 * JuliaExplorer.PACING_POINTS_PER_MAP_POINT;
                int nearBoundary = 0;
                double previous = 90;
                for (double x : positions) {
                    var start = JuliaExplorer.point(previous, 75 + (previous - 90) * 35 / 80);
                    double boundary = explorer.boundaryDistance(start);
                    if (boundary < 0.5) {
                        nearBoundary++;
                        double limit = Math.clamp(JuliaFramePacing.SPEED * boundary / JuliaFramePacing.BOUNDARY_RANGE,
                                JuliaFramePacing.BOUNDARY_SPEED, JuliaFramePacing.SPEED) * JuliaFramePacing.MAX_FRAME_SECONDS;
                        assertTrue((x - previous) * length <= limit + 1e-9, "A step " + boundary
                                + " points from the boundary moved " + (x - previous) * length + ", limit " + limit);
                    }
                    previous = x;
                }
                assertTrue(nearBoundary >= 10, "The click must pass close to the boundary, steps: " + nearBoundary);
                return null;
            });
            fx(() -> {
                assertEquals(cpuCalls + 2, window.cpu.calls.get(), "Only the settled point renders on the CPU");
                assertEquals(window.view.sceneSnapshot(), surface.completedRender().scene());
                Image exactFrame = imageView.getImage();
                assertEquals(lastAnimatedGpuCall.get(), window.runtime.calls(),
                        "Committing the point must not dispatch another GPU frame");
                double previous = 90;
                for (double x : positions) {
                    assertTrue(x >= previous - 1e-9, "A click must move steadily toward its target");
                    previous = x;
                }
                assertEquals(170, previous, 1e-9);
                assertMapCoordinates(map, JuliaExplorer.point(170, 110));
                assertTrue(positions.size() >= 5, "A click must advance through visible intermediate positions");
                ((Stage) map.getScene().getWindow()).close();
                assertSame(exactFrame, imageView.getImage());
                assertTrue(window.view.canExportPng());
                assertFalse(window.item("File", "Export PNG…").isDisable());
                window.view.undoScene();
                assertEquals(dragged, window.view.sceneSnapshot());
                window.view.undoScene();
                assertEquals(initial, window.view.sceneSnapshot());
                return null;
            });
        }
    }

    private static FractalSurface surface(MainWindow window) {
        return (FractalSurface) window.view.getChildrenUnmodifiable().getFirst();
    }

    /** Settles a gesture of a GPU map on the point and holds its exact frame until the returned gate opens. */
    private static CountDownLatch settleWithGatedExactFrame(MainWindow window, JuliaExplorer map, boolean drag,
                                                            double x, double y) throws Exception {
        awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
        var gate = new CountDownLatch(1);
        window.cpu.gate = gate;
        int cpuCalls = window.cpu.calls.get();
        fx(() -> {
            Pane root = map.map();
            root.fireEvent(pointer(root, MouseEvent.MOUSE_PRESSED, drag ? 100 : x, y, true));
            if (drag) root.fireEvent(pointer(root, MouseEvent.MOUSE_DRAGGED, x + 20, y, true));
            root.fireEvent(pointer(root, MouseEvent.MOUSE_RELEASED, x, y, false));
            return null;
        });
        awaitCondition(() -> fx(() -> !map.isEditing()
                && JuliaExplorer.point(x, y).equals(window.view.sceneSnapshot().juliaParameters())));
        awaitCondition(() -> window.cpu.calls.get() > cpuCalls);
        return gate;
    }

    private static void awaitExactFrame(MainWindow window) throws Exception {
        awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()));
        fx(() -> {
            assertEquals(window.view.sceneSnapshot(), surface(window).completedRender().scene());
            assertFalse(window.view.showsJuliaGpuFrame());
            return null;
        });
    }

    @ParameterizedTest
    @CsvSource({"false, BASE_ONLY", "true, BASE_ONLY", "false, FAST", "true, REFINED"})
    void settledGpuGestureKeepsItsPreviewUntilTheExactFrameReplacesIt(
            boolean drag, InteractiveRenderMode mode, @TempDir Path directory) throws Exception {
        try (var window = new MainWindow(); var reference = new Fixture()) {
            fx(() -> { window.view.setAntialiasSettings(new AntialiasSettings(mode)); return null; });
            awaitExactFrame(window);
            var initial = fx(window.view::sceneSnapshot);
            var map = openExplorer(window);
            speedUpClicks(map);
            var target = JuliaExplorer.point(143, 90);
            var gate = settleWithGatedExactFrame(window, map, drag, 143, 90);
            int gpuCalls = window.runtime.calls();
            var settled = initial.withJuliaParameters(target);
            fx(() -> {
                int preview = FakeJuliaPreviewRuntime.expectedColor(initial.coloring(), target.real());
                assertTrue(Arrays.stream(displayed(surface(window))).allMatch(pixel -> pixel == preview),
                        "The last GPU frame stays until exact pixels replace it");
                assertEquals(target, window.view.displayedJuliaPoint());
                assertEquals(settled, window.view.sceneSnapshot());
                assertFalse(window.view.hasExportableFrame());
                assertFalse(window.view.canExportPng());
                assertTrue(window.view.juliaGpu());
                return null;
            });
            gate.countDown();
            awaitExactFrame(window);
            assertEquals(gpuCalls, window.runtime.calls(), "Settling submits no GPU frame");

            int width = fx(() -> surface(window).renderWidth());
            int height = fx(() -> surface(window).renderHeight());
            fx(() -> {
                reference.surface.resize(width, height);
                reference.surface.resizeBuffer(width, height);
                return null;
            });
            int limit = fx(() -> surface(window).completedRender().frame().job().maxIterations());
            reference.startRender(settled, width, height, settled.viewport(), false);
            awaitCondition(() -> reference.status.get().state() == RenderStatus.State.COMPLETE);
            assertEquals(limit, reference.lastIterations.get());
            assertArrayEquals(reference.displayed(), fx(() -> displayed(surface(window))),
                    "The settled frame matches a standalone CPU render");

            Path png = directory.resolve("settled.png");
            var exported = new java.util.concurrent.CompletableFuture<Path>();
            try (var service = new com.shangin.fractal.export.AdaptivePngExportService()) {
                fx(() -> {
                    assertFalse(window.item("File", "Export PNG…").isDisable());
                    window.view.exportAntialiasedPng(service, png, exported::complete, exported::completeExceptionally);
                    return null;
                });
                exported.get(15, TimeUnit.SECONDS);
            }
            var image = javax.imageio.ImageIO.read(png.toFile());
            assertEquals(width, image.getWidth());
            assertEquals(height, image.getHeight());
            fx(() -> {
                window.view.undoScene();
                assertEquals(initial, window.view.sceneSnapshot(), "The gesture is one history entry");
                window.view.redoScene();
                assertEquals(settled, window.view.sceneSnapshot());
                return null;
            });
        }
    }

    @Test
    void aNewGestureCancelsTheExactFrameAndShowsNoStalePixels() throws Exception {
        try (var window = new MainWindow()) {
            var initial = fx(window.view::sceneSnapshot);
            var map = openExplorer(window);
            var first = JuliaExplorer.point(143, 90);
            var second = JuliaExplorer.point(170, 100);
            var gate = settleWithGatedExactFrame(window, map, true, 143, 90);
            var shown = new ArrayList<JuliaParameters>();
            int gpuCalls = window.runtime.calls();
            fx(() -> {
                var marker = (javafx.scene.shape.Circle) map.map().getChildrenUnmodifiable().get(1);
                marker.centerXProperty().addListener((obs, before, after) -> shown.add(window.view.displayedJuliaPoint()));
                Pane root = map.map();
                root.fireEvent(pointer(root, MouseEvent.MOUSE_PRESSED, 143, 90, true));
                root.fireEvent(pointer(root, MouseEvent.MOUSE_DRAGGED, 170, 100, true));
                return null;
            });
            awaitCondition(() -> fx(() -> shown.size() >= 2));
            // The cancelled exact render may finish now; its point must not come back.
            gate.countDown();
            window.cpu.gate = null;
            fx(() -> {
                assertTrue(window.runtime.calls() > gpuCalls, "The new gesture renders on the GPU");
                assertFalse(window.view.hasExportableFrame());
                assertEquals(first, window.view.sceneSnapshot().juliaParameters());
                Pane root = map.map();
                root.fireEvent(pointer(root, MouseEvent.MOUSE_RELEASED, 170, 100, false));
                return null;
            });
            awaitCondition(() -> fx(() -> second.equals(window.view.sceneSnapshot().juliaParameters())));
            awaitExactFrame(window);
            fx(() -> {
                assertFalse(shown.contains(first), "A frame of the abandoned point appeared");
                for (int i = 1; i < shown.size(); i++) {
                    assertTrue(shown.get(i).real() >= shown.get(i - 1).real() - 1e-12, "Frames went backwards");
                }
                assertEquals(second, window.view.displayedJuliaPoint());
                window.view.undoScene();
                assertEquals(first, window.view.sceneSnapshot().juliaParameters());
                window.view.undoScene();
                assertEquals(initial, window.view.sceneSnapshot());
                assertFalse(window.view.canUndo());
                return null;
            });
        }
    }

    @ParameterizedTest
    @CsvSource({"resize, false", "resize, true", "zoom, false", "zoom, true", "palette, false", "iterations, false"})
    void aMainViewChangeDuringTheExactFrameStaysExact(String change, boolean closeMap) throws Exception {
        try (var window = new MainWindow()) {
            var map = openExplorer(window);
            var gate = settleWithGatedExactFrame(window, map, true, 143, 90);
            int gpuCalls = window.runtime.calls();
            int width = fx(() -> surface(window).renderWidth());
            var before = fx(window.view::sceneSnapshot);
            fx(() -> {
                switch (change) {
                    case "resize" -> window.stage.setWidth(window.stage.getWidth() * 1.5);
                    case "zoom" -> window.view.zoom(true);
                    case "palette" -> window.view.setPalette(PalettePreset.FIRE);
                    default -> window.view.setIterations(new IterationSettings(123, 0));
                }
                if (closeMap) map.close();
                return null;
            });
            if (change.equals("resize")) awaitCondition(() -> fx(() -> surface(window).renderWidth() != width));
            else awaitCondition(() -> fx(() -> !before.equals(window.view.sceneSnapshot())));
            gate.countDown();
            awaitExactFrame(window);
            fx(() -> {
                assertEquals(gpuCalls, window.runtime.calls(), "The interrupted exact frame is not replaced by a GPU frame");
                assertTrue(window.view.juliaGpu());
                assertEquals(JuliaExplorer.point(143, 90), window.view.sceneSnapshot().juliaParameters());
                assertEquals(surface(window).renderWidth(),
                        surface(window).completedRender().frame().job().width());
                // With the exact frame delivered, the Julia GPU mode renders the main view again.
                window.view.setIterations(new IterationSettings(200, 0));
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aPaletteChangeAfterClosingTheMapReachesTheExactFrame(boolean custom) throws Exception {
        try (var window = new MainWindow(); var reference = new Fixture()) {
            var map = openExplorer(window);
            var gate = settleWithGatedExactFrame(window, map, true, 143, 90);
            int gpuCalls = window.runtime.calls();
            fx(() -> {
                map.close();
                if (custom) window.view.setPaletteStops(PalettePreset.FIRE.stops());
                else window.view.setPalette(PalettePreset.FIRE);
                return null;
            });
            gate.countDown();
            awaitExactFrame(window);
            assertEquals(gpuCalls, window.runtime.calls(), "The interrupted exact frame is not replaced by a GPU frame");

            var scene = fx(window.view::sceneSnapshot);
            assertEquals(JuliaExplorer.point(143, 90), scene.juliaParameters());
            assertEquals(PalettePreset.FIRE.stops(), scene.coloring().paletteStops());
            int width = fx(() -> surface(window).renderWidth());
            int height = fx(() -> surface(window).renderHeight());
            fx(() -> {
                reference.surface.resize(width, height);
                reference.surface.resizeBuffer(width, height);
                return null;
            });
            reference.startRender(scene, width, height, scene.viewport(), false);
            awaitCondition(() -> reference.status.get().state() == RenderStatus.State.COMPLETE);
            assertArrayEquals(reference.displayed(), fx(() -> displayed(surface(window))),
                    "The exact frame uses the new palette");
        }
    }

    @Test
    void closingTheMapDuringTheExactFrameLetsItFinish() throws Exception {
        try (var window = new MainWindow()) {
            var initial = fx(window.view::sceneSnapshot);
            var map = openExplorer(window);
            var gate = settleWithGatedExactFrame(window, map, true, 143, 90);
            int cpuCalls = window.cpu.calls.get();
            int gpuCalls = window.runtime.calls();
            fx(() -> { map.close(); return null; });
            gate.countDown();
            awaitExactFrame(window);
            fx(() -> {
                assertEquals(cpuCalls, window.cpu.calls.get(), "Closing the map does not restart the render");
                assertEquals(gpuCalls, window.runtime.calls());
                assertEquals(JuliaExplorer.point(143, 90), window.view.sceneSnapshot().juliaParameters());
                window.view.undoScene();
                assertEquals(initial, window.view.sceneSnapshot());
                return null;
            });
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aLateGpuRefusalOrExceptionDoesNotDisturbTheExactFrame(boolean refusal) throws Exception {
        try (var window = new MainWindow()) {
            var initial = fx(window.view::sceneSnapshot);
            var errors = new AtomicReference<Throwable>();
            var map = openExplorer(window);
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
            var marker = fx(() -> (javafx.scene.shape.Circle) map.map().getChildrenUnmodifiable().get(1));
            double initialX = fx(marker::getCenterX);
            fx(() -> {
                window.view.setOnRenderError(errors::set);
                Pane root = map.map();
                root.fireEvent(pointer(root, MouseEvent.MOUSE_PRESSED, initialX, 90, true));
                root.fireEvent(pointer(root, MouseEvent.MOUSE_DRAGGED, 220, 90, true));
                return null;
            });
            awaitCondition(() -> fx(() -> marker.getCenterX() > initialX));
            window.runtime.setGated(true);
            int started = window.runtime.started();
            JuliaParameters visible;
            try {
                awaitCondition(() -> window.runtime.started() > started);
                if (refusal) window.runtime.setEmptyResult(true);
                else window.runtime.setFailure(new IllegalStateException("injected map failure"));
                visible = fx(() -> {
                    var point = window.view.displayedJuliaPoint();
                    // The close commits the visible point while a GPU frame of the next one still runs.
                    map.close();
                    return point;
                });
            } finally {
                window.runtime.setGated(false);
                window.runtime.release();
            }
            awaitExactFrame(window);
            if (refusal) awaitCondition(() -> fx(() -> !window.view.juliaGpu()));
            fx(() -> {
                assertNull(errors.get());
                assertEquals(visible, window.view.sceneSnapshot().juliaParameters());
                assertEquals(visible, window.view.displayedJuliaPoint());
                assertNotEquals(initial.juliaParameters(), visible);
                window.view.undoScene();
                assertEquals(initial, window.view.sceneSnapshot());
                return null;
            });
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void anUnsupportedSceneDuringTheExactFramePausesTheMapAtTheSettledPoint(boolean histogram) throws Exception {
        try (var window = new MainWindow()) {
            var map = openExplorer(window);
            var gate = settleWithGatedExactFrame(window, map, true, 143, 90);
            var settled = fx(window.view::sceneSnapshot);
            fx(() -> {
                if (histogram) window.view.setHistogramColoring(true);
                else window.view.setOrbitTrap(OrbitTrap.POINT);
                return null;
            });
            gate.countDown();
            awaitExactFrame(window);
            fx(() -> {
                assertTrue(map.isPaused());
                assertEquals(settled.juliaParameters(), window.view.sceneSnapshot().juliaParameters());
                window.view.undoScene();
                assertEquals(settled, window.view.sceneSnapshot());
                return null;
            });
        }
    }

    @Test
    void aFailedExactFramePausesTheMapAndRetriesExactly() throws Exception {
        try (var window = new MainWindow()) {
            var errors = new AtomicReference<Throwable>();
            fx(() -> { window.view.setOnRenderError(errors::set); return null; });
            var map = openExplorer(window);
            window.cpu.nextFailure.set(new IllegalStateException("injected exact failure"));
            var gate = settleWithGatedExactFrame(window, map, true, 143, 90);
            int gpuCalls = window.runtime.calls();
            gate.countDown();
            awaitCondition(() -> fx(() -> map.isPaused() && window.view.isLatencyIdle()));
            assertNotNull(errors.get());
            assertFalse(fx(window.view::hasExportableFrame));
            fx(() -> { window.item("Render", JuliaExplorer.TITLE).fire(); return null; });
            awaitExactFrame(window);
            fx(() -> {
                assertFalse(map.isPaused());
                assertEquals(gpuCalls, window.runtime.calls());
                assertEquals(JuliaExplorer.point(143, 90), window.view.sceneSnapshot().juliaParameters());
                return null;
            });
        }
    }

    @Test
    void closingParameterMapImmediatelyAfterPublicationCommitsTheVisiblePoint() throws Exception {
        try (var window = new MainWindow()) {
            var initial = fx(window.view::sceneSnapshot);
            var map = fx(() -> {
                window.item("Render", JuliaExplorer.TITLE).fire();
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                window.view.setOnRenderingChanged(active -> {
                    // Close after GPU publication, before the animation timer moves the marker.
                    if (!active) map.hide();
                });
                var root = map.map();
                root.fireEvent(pointer(root, MouseEvent.MOUSE_PRESSED, 170, 110, true));
                root.fireEvent(pointer(root, MouseEvent.MOUSE_RELEASED, 170, 110, false));
                return null;
            });
            awaitCondition(() -> fx(() -> !map.isShowing() && window.view.isLatencyIdle()));
            fx(() -> {
                var committed = window.view.sceneSnapshot();
                assertNotEquals(initial.juliaParameters(), committed.juliaParameters());
                var surface = (FractalSurface) window.view.getChildrenUnmodifiable().getFirst();
                assertEquals(committed, surface.completedRender().scene());
                return null;
            });
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unsupportedColoringKeepsTheVisiblePointAndAddsOneUndoStep(boolean histogram) throws Exception {
        try (var window = new MainWindow()) {
            var initial = fx(window.view::sceneSnapshot);
            int cpuCalls = window.cpu.calls.get();
            var errors = new AtomicReference<Throwable>();
            var map = fx(() -> {
                window.view.setOnRenderError(errors::set);
                window.item("Render", JuliaExplorer.TITLE).fire();
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
            fx(() -> {
                window.view.setOnRenderingChanged(active -> {
                    if (active) return;
                    window.view.setOnRenderingChanged(ignored -> {});
                    if (histogram) {
                        var item = (CheckMenuItem) window.item("Color", "Histogram Coloring");
                        item.setSelected(true);
                        item.fire();
                    } else {
                        window.view.setOrbitTrap(OrbitTrap.POINT);
                    }
                });
                var root = map.map();
                root.fireEvent(pointer(root, MouseEvent.MOUSE_PRESSED, 170, 110, true));
                root.fireEvent(pointer(root, MouseEvent.MOUSE_RELEASED, 170, 110, false));
                return null;
            });
            awaitCondition(() -> fx(() -> map.isPaused() && window.view.isLatencyIdle()));
            fx(() -> {
                assertNull(errors.get());
                assertTrue(window.view.hasExportableFrame());
                assertFalse(window.view.showsJuliaGpuFrame());
                var surface = (FractalSurface) window.view.getChildrenUnmodifiable().getFirst();
                var scene = window.view.sceneSnapshot();
                assertEquals(histogram, scene.coloring().histogramColoring());
                assertEquals(histogram ? OrbitTrap.NONE : OrbitTrap.POINT, scene.coloring().orbitTrap());
                assertNotEquals(initial.juliaParameters(), scene.juliaParameters());
                assertEquals(scene, surface.completedRender().scene());
                return null;
            });
            assertTrue(window.cpu.calls.get() > cpuCalls);
            fx(() -> {
                var changed = window.view.sceneSnapshot();
                window.view.undoScene();
                assertEquals(initial, window.view.sceneSnapshot());
                window.view.redoScene();
                assertEquals(changed, window.view.sceneSnapshot());
                return null;
            });
        }
    }

    @Test
    void pressingAgainKeepsTheMarkerAndCoordinatesWithThePublishedFrame() throws Exception {
        try (var window = new MainWindow()) {
            var map = openExplorer(window).map();
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
            JuliaParameters initial = JULIA.juliaParameters();
            // The first drag frame closes one step's fraction, computed as the explorer does.
            var expected = JuliaExplorer.interpolate(initial, JuliaExplorer.point(220, 90), JuliaExplorer.dragFraction(1));
            int started = window.runtime.started();
            window.runtime.setGated(true);
            try {
                fx(() -> {
                    map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 70, 60, true));
                    map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 220, 90, true));
                    return null;
                });
                awaitCondition(() -> window.runtime.started() > started);
                fx(() -> {
                    map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 180, 100, true));
                    assertPublishedMapPoint(window, map, initial);
                    return null;
                });
            } finally {
                window.runtime.setGated(false);
                window.runtime.release();
            }
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                assertPublishedMapPoint(window, map, expected);
                assertEquals(JULIA, window.view.sceneSnapshot(), "The second press is still held");
                return null;
            });
        }
    }

    @Test
    void undoAndRedoKeepTheMarkerAndCoordinatesWithThePublishedFrame() throws Exception {
        try (var window = new MainWindow()) {
            var map = openExplorer(window).map();
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
            var initial = fx(window.view::sceneSnapshot);
            var next = new JuliaParameters(-0.25, -0.5);
            fx(() -> {
                window.view.applyScene(initial.withJuliaParameters(next));
                return null;
            });
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            assertMapHistoryRender(window, map, next, initial.juliaParameters(), window.view::undoScene);
            assertMapHistoryRender(window, map, initial.juliaParameters(), next, window.view::redoScene);
        }
    }

    private static void assertMapHistoryRender(MainWindow window, Pane map, JuliaParameters previous,
                                               JuliaParameters next, Runnable restore) throws Exception {
        int started = window.runtime.started();
        window.runtime.setGated(true);
        try {
            fx(() -> { restore.run(); return null; });
            awaitCondition(() -> window.runtime.started() > started);
            fx(() -> {
                assertEquals(next, window.view.sceneSnapshot().juliaParameters());
                assertPublishedMapPoint(window, map, previous);
                return null;
            });
        } finally {
            window.runtime.setGated(false);
            window.runtime.release();
        }
        awaitCondition(() -> fx(window.view::isLatencyIdle));
        fx(() -> { assertPublishedMapPoint(window, map, next); return null; });
    }

    private static void assertPublishedMapPoint(MainWindow window, Pane map, JuliaParameters expected) {
        assertTrue(window.view.showsApproximateJuliaPoint(expected), "The canvas must show the expected Julia point " + expected
                + ": " + expected + ", shown " + window.view.displayedJuliaPoint());
        var marker = (javafx.scene.shape.Circle) map.getChildrenUnmodifiable().get(1);
        assertTrue(marker.isVisible());
        var marked = JuliaExplorer.point(marker.getCenterX(), marker.getCenterY());
        assertEquals(expected.real(), marked.real(), 1e-12);
        assertEquals(expected.imaginary(), marked.imaginary(), 1e-12);
        assertMapCoordinates(map, expected);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void restoringASceneWithTheSameConstantCancelsTheMapDrag(boolean histogram) throws Exception {
        try (var window = new MainWindow()) {
            var initial = fx(window.view::sceneSnapshot);
            var replacement = initial.withColoring(new ColoringSettings(
                    PalettePreset.FIRE, PalettePreset.FIRE.stops(), initial.coloring().colorScale(),
                    initial.coloring().offset(), histogram, initial.coloring().orbitTrap()));
            var map = fx(() -> {
                window.item("Render", JuliaExplorer.TITLE).fire();
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
            var root = fx(() -> map.map());
            var marker = fx(() -> (javafx.scene.shape.Circle) root.getChildrenUnmodifiable().get(1));
            double initialX = fx(marker::getCenterX);
            fx(() -> {
                root.fireEvent(pointer(root, MouseEvent.MOUSE_PRESSED, initialX, marker.getCenterY(), true));
                root.fireEvent(pointer(root, MouseEvent.MOUSE_DRAGGED, 220, 90, true));
                return null;
            });
            awaitCondition(() -> fx(() -> marker.getCenterX() > initialX));
            fx(() -> {
                assertEquals(initial, window.view.sceneSnapshot(), "The drag must still be uncommitted");
                var published = JuliaExplorer.point(marker.getCenterX(), marker.getCenterY());
                window.view.applyScene(replacement);
                assertEquals(replacement, window.view.sceneSnapshot());
                assertTrue(map.isShowing());
                assertEquals(histogram, map.isPaused());
                if (!histogram) {
                    assertEquals(published, JuliaExplorer.point(marker.getCenterX(), marker.getCenterY()));
                    assertMapCoordinates(root, published);
                    root.fireEvent(pointer(root, MouseEvent.MOUSE_RELEASED, 220, 90, false));
                }
                return null;
            });
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                var surface = (FractalSurface) window.view.getChildrenUnmodifiable().getFirst();
                assertEquals(replacement, window.view.sceneSnapshot());
                if (histogram) {
                    assertEquals(replacement, surface.completedRender().scene());
                } else {
                    assertEquals(initialX, marker.getCenterX());
                    assertTrue(window.view.showsApproximateJuliaPoint(replacement.juliaParameters()));
                    assertEquals(FakeJuliaPreviewRuntime.expectedColor(
                            replacement.coloring(), replacement.juliaParameters().real()), displayed(surface)[0]);
                }
                return null;
            });
        }
    }

    @Test
    void gpuRefusalOfAMainWindowRenderFallsBackWhileTheMapIsOpen() throws Exception {
        try (var window = new MainWindow()) {
            int cpuCalls = window.cpu.calls.get();
            var errors = new AtomicReference<Throwable>();
            var map = fx(() -> {
                window.view.setOnRenderError(errors::set);
                window.item("Render", JuliaExplorer.TITLE).fire();
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
            var iterations = new IterationSettings(123, 0);
            window.runtime.setEmptyResult(true);
            fx(() -> {
                window.view.setIterations(iterations);
                return null;
            });
            awaitCondition(() -> fx(() -> map.isShowing() && window.view.isLatencyIdle()));
            fx(() -> {
                assertNull(errors.get());
                assertFalse(window.view.juliaGpu());
                var surface = (FractalSurface) window.view.getChildrenUnmodifiable().getFirst();
                assertEquals(iterations, surface.completedRender().scene().iterations());
                return null;
            });
            assertTrue(window.cpu.calls.get() > cpuCalls);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"refusal", "exception", "disable"})
    void mapKeepsDraftAndContinuesOnCpu(String cause) throws Exception {
        try (var window = new MainWindow()) {
            var map = openExplorer(window);
            speedUpClicks(map);
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.showsJuliaGpuFrame()));
            var initial = fx(window.view::sceneSnapshot);
            var errors = new AtomicReference<Throwable>();
            fx(() -> {
                window.view.setOnRenderError(errors::set);
                ((ToggleButton) map.getScene().lookup("#julia-mode-path")).fire();
                clickMap(map.map(), 50, 60);
                clickMap(map.map(), 120, 80);
                ((ToggleButton) map.getScene().lookup("#julia-mode-explore")).fire();
                if (cause.equals("disable")) {
                    var gpu = (CheckMenuItem) window.item("Render", MainMenuBar.JULIA_GPU_TITLE);
                    gpu.setSelected(false);
                    gpu.fire();
                } else {
                    if (cause.equals("refusal")) window.runtime.setEmptyResult(true);
                    else window.runtime.setFailure(new IllegalStateException("injected map failure"));
                    clickMap(map.map(), 170, 110);
                }
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.explorerOnCpu()
                    && window.view.hasExportableFrame()));
            fx(() -> {
                assertNull(errors.get());
                assertTrue(map.isShowing());
                assertFalse(window.view.juliaGpu());
                assertEquals(initial, window.view.sceneSnapshot());
                assertMapCoordinates(map.map(), initial.juliaParameters());
                ((ToggleButton) map.getScene().lookup("#julia-mode-path")).fire();
                assertFalse(map.getScene().lookup("#julia-video-export").isDisabled());
                ((ToggleButton) map.getScene().lookup("#julia-mode-explore")).fire();
                clickMap(map.map(), 160, 110);
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.hasExportableFrame() && window.view.isLatencyIdle()
                    && window.view.sceneSnapshot().juliaParameters().equals(JuliaExplorer.point(160, 110))));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @Tag("exclusive-desktop")
    void ownedMapSurvivesFocusClicksAndPause(boolean dark) throws Exception {
        try (var window = new MainWindow()) {
            var map = openExplorer(window);
            speedUpClicks(map);
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && map.isFocused() && mapVisible(map)));
            fx(() -> {
                map.getScene().getPreferences().setColorScheme(dark ? ColorScheme.DARK : ColorScheme.LIGHT);
                assertSame(window.stage, map.getOwner());
                assertEquals(Modality.NONE, map.getModality());
                assertEquals(javafx.stage.StageStyle.UTILITY, map.getStyle());
                assertFalse(map.isAlwaysOnTop());
                window.stage.toFront();
                window.stage.requestFocus();
                for (int i = 0; i < 3; ++i) {
                    window.view.fireEvent(pointer(window.view, MouseEvent.MOUSE_PRESSED, 15, 20, true));
                    window.view.fireEvent(pointer(window.view, MouseEvent.MOUSE_RELEASED, 15, 20, false));
                }
                return null;
            });
            awaitCondition(() -> fx(() -> window.stage.isFocused() && mapVisible(map)));
            var other = fx(() -> {
                var stage = new Stage();
                stage.setScene(new Scene(new Pane(), 160, 100));
                stage.show();
                stage.requestFocus();
                return stage;
            });
            try {
                awaitCondition(() -> fx(() -> other.isFocused() && !map.isAlwaysOnTop()));
            } finally {
                fx(() -> { other.close(); return null; });
            }
            assertSame(map, openExplorer(window));
            awaitCondition(() -> fx(() -> map.isFocused() && !map.isAlwaysOnTop()));
            fx(() -> {
                assertEquals(1, Window.getWindows().stream().filter(JuliaExplorer.class::isInstance).count());
                clickMap(map.map(), 145, 80);
                clickMap(map.map(), 160, 110);
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle()
                    && window.view.sceneSnapshot().juliaParameters().equals(JuliaExplorer.point(160, 110))));
            fx(() -> { window.view.setHistogramColoring(true); return null; });
            awaitCondition(() -> fx(() -> {
                var reason = map.getScene().lookup("#julia-map-pause");
                return window.view.isLatencyIdle() && reason.isVisible()
                        && reason.localToScene(reason.getLayoutBounds()).getMaxY() <= map.getScene().getHeight();
            }));
            fx(() -> {
                assertTrue(map.isShowing());
                assertTrue(map.map().isDisabled());
                var reason = (Label) map.getScene().lookup("#julia-map-pause");
                assertTrue(reason.isVisible() && reason.getText().contains("Histogram"));
                assertEquals(JuliaExplorer.HEIGHT, map.map().getHeight());
                assertTrue(reason.localToScene(reason.getLayoutBounds()).getMinY()
                        >= map.map().localToScene(map.map().getLayoutBounds()).getMaxY());
                window.view.setHistogramColoring(false);
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && !map.isPaused()));
            fx(() -> {
                assertFalse(map.map().isDisabled());
                map.map().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE,
                        false, false, false, false));
                assertFalse(map.isShowing());
                return null;
            });
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "fractal.fx.fullscreen", matches = "true")
    @Tag("exclusive-desktop")
    void mapRemainsVisibleAboveFullScreenOwner() throws Exception {
        try (var window = new MainWindow()) {
            var map = openExplorer(window);
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                window.stage.setFullScreenExitHint("");
                window.stage.requestFocus();
                window.stage.setFullScreen(true);
                return null;
            });
            awaitCondition(() -> fx(() -> window.stage.isFullScreen() && window.stage.getWidth() > 500
                    && window.view.isLatencyIdle() && window.stage.isFocused() && mapVisible(map)));
            assertSame(map, openExplorer(window));
            awaitCondition(() -> fx(() -> map.isFocused() && window.stage.isFullScreen() && mapVisible(map)));
            fx(() -> { window.stage.setFullScreen(false); return null; });
            awaitCondition(() -> fx(() -> !window.stage.isFullScreen() && window.stage.getWidth() < 500
                    && window.view.isLatencyIdle() && mapVisible(map)));
        }
    }

    private static boolean mapVisible(JuliaExplorer map) {
        return map.isShowing() && (!System.getProperty("os.name").startsWith("Mac")
                || AppKitMenuProbe.visibleAboveOwner(map.getTitle(), ((Stage) map.getOwner()).getTitle()));
    }

    @Test
    void parameterMapWithoutAGpuShowsCpuFramesAndSettlesOnTheExactFrame() throws Exception {
        try (var window = new MainWindow()) {
            window.runtime.setAvailable(false);
            var initial = fx(window.view::sceneSnapshot);
            int cpuCalls = window.cpu.calls.get();
            var toggle = window.juliaGpuItem();
            var map = fx(() -> {
                var item = window.item("Render", JuliaExplorer.TITLE);
                assertFalse(item.isDisable(), "The map does not need the GPU");
                item.fire();
                assertTrue(window.view.explorerOnCpu());
                assertFalse(window.view.juliaGpu(), "A CPU map leaves the Julia GPU mode off");
                assertFalse(toggle.isSelected());
                // The exact frame stays on screen until the first gesture.
                assertTrue(window.view.hasExportableFrame());
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow().map();
            });
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            assertEquals(cpuCalls, window.cpu.calls.get(), "Opening the map renders nothing");
            var dragPositions = new java.util.ArrayList<Double>();
            var marker = fx(() -> (javafx.scene.shape.Circle) map.getChildrenUnmodifiable().get(1));
            fx(() -> {
                marker.centerXProperty().addListener((obs, before, after) -> dragPositions.add(after.doubleValue()));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_PRESSED, 70, 60, true));
                map.fireEvent(pointer(map, MouseEvent.MOUSE_DRAGGED, 220, 70, true));
                return null;
            });
            // The marker follows published frames: CPU preview frames are shown during the drag.
            awaitCondition(() -> fx(() -> dragPositions.size() >= 3));
            fx(() -> {
                assertFalse(window.view.hasExportableFrame(), "A CPU map frame is approximate");
                assertFalse(window.view.showsJuliaGpuFrame());
                assertTrue(window.view.showsApproximateJuliaPoint(window.view.displayedJuliaPoint()));
                assertEquals(initial, window.view.sceneSnapshot());
                assertEquals(cpuCalls, window.cpu.calls.get(), "Map frames do not use the main render");
                map.fireEvent(pointer(map, MouseEvent.MOUSE_RELEASED, 90, 75, false));
                return null;
            });
            var dragged = initial.withJuliaParameters(JuliaExplorer.point(90, 75));
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()
                    && window.view.sceneSnapshot().equals(dragged)));
            fx(() -> {
                var surface = (FractalSurface) window.view.getChildrenUnmodifiable().getFirst();
                assertEquals(dragged, surface.completedRender().scene(), "The settled point renders exactly");
                assertTrue(window.cpu.calls.get() > cpuCalls);
                assertEquals(0, window.runtime.calls(), "Nothing reaches the GPU runtime");
                assertTrue(map.getScene().getWindow().isShowing(), "The map stays open");
                assertMapCoordinates(map, dragged.juliaParameters());
                window.view.undoScene();
                assertEquals(initial, window.view.sceneSnapshot());
                return null;
            });
            // The marker and coordinates follow the exact frame Undo and Redo render.
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()));
            fx(() -> {
                assertMapCoordinates(map, initial.juliaParameters());
                assertMarkerAt(marker, initial.juliaParameters());
                window.view.redoScene();
                assertEquals(dragged, window.view.sceneSnapshot());
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()));
            fx(() -> {
                assertMapCoordinates(map, dragged.juliaParameters());
                assertMarkerAt(marker, dragged.juliaParameters());
                return null;
            });
            // Resizing the main window renders it exactly and keeps a CPU map open.
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            var surface = fx(() -> (FractalSurface) window.view.getChildrenUnmodifiable().getFirst());
            int width = fx(surface::renderWidth);
            fx(() -> {
                window.stage.setWidth(window.stage.getWidth() + 40);
                return null;
            });
            awaitCondition(() -> fx(() -> surface.renderWidth() != width && window.view.isLatencyIdle()
                    && window.view.hasExportableFrame()));
            fx(() -> {
                assertEquals(surface.renderWidth(), surface.completedRender().frame().job().width());
                assertTrue(map.getScene().getWindow().isShowing());
                assertEquals(dragged.juliaParameters(), window.view.sceneSnapshot().juliaParameters());
                ((Stage) map.getScene().getWindow()).close();
                return null;
            });
        }
    }

    @Test
    void aCpuMapKeepsRenderingExactlyOnTheCpuAfterTheJuliaGpuModeIsTurnedOn() throws Exception {
        try (var window = new MainWindow()) {
            // Beyond the GPU kernel's iteration cap the map opens on the CPU although a GPU works.
            fx(() -> { window.view.setIterations(new IterationSettings(10_001, 0)); return null; });
            awaitCondition(() -> fx(() -> window.view.hasExportableFrame() && window.view.isLatencyIdle()));
            var toggle = window.juliaGpuItem();
            var map = fx(() -> {
                window.item("Render", JuliaExplorer.TITLE).fire();
                assertTrue(window.view.explorerOnCpu());
                assertFalse(window.view.juliaGpu());
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            // Back within the GPU's range, then the Julia GPU mode on: the CPU map's main view stays exact.
            fx(() -> { window.view.setIterations(new IterationSettings(300, 0)); return null; });
            awaitCondition(() -> fx(() -> window.view.hasExportableFrame() && window.view.isLatencyIdle()));
            fx(() -> {
                assertFalse(toggle.isDisable());
                toggle.setSelected(true);
                toggle.fire();
                assertTrue(window.view.juliaGpu());
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.hasExportableFrame() && window.view.isLatencyIdle()));
            var initial = fx(window.view::sceneSnapshot);
            fx(() -> {
                var root = map.map();
                root.fireEvent(pointer(root, MouseEvent.MOUSE_PRESSED, 70, 60, true));
                root.fireEvent(pointer(root, MouseEvent.MOUSE_DRAGGED, 150, 90, true));
                root.fireEvent(pointer(root, MouseEvent.MOUSE_RELEASED, 90, 75, false));
                return null;
            });
            var dragged = initial.withJuliaParameters(JuliaExplorer.point(90, 75));
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()
                    && window.view.sceneSnapshot().equals(dragged)));
            fx(() -> {
                var surface = (FractalSurface) window.view.getChildrenUnmodifiable().getFirst();
                assertEquals(dragged, surface.completedRender().scene(), "The settled point renders exactly");
                assertFalse(window.view.showsJuliaGpuFrame());
                assertEquals(0, window.runtime.calls(), "Neither map frames nor the exact frame use the GPU");
                assertTrue(map.isShowing());
                // Turning the mode off again does not close a CPU map.
                toggle.setSelected(false);
                toggle.fire();
                assertTrue(map.isShowing());
                map.close();
                return null;
            });
        }
    }

    @Test
    void closingACpuMapDuringAPendingResizeKeepsTheResizedFrameExactInTheJuliaGpuMode() throws Exception {
        try (var window = new MainWindow()) {
            fx(() -> { window.view.setIterations(new IterationSettings(10_001, 0)); return null; });
            awaitCondition(() -> fx(() -> window.view.hasExportableFrame() && window.view.isLatencyIdle()));
            var toggle = window.juliaGpuItem();
            var map = fx(() -> {
                window.item("Render", JuliaExplorer.TITLE).fire();
                assertTrue(window.view.explorerOnCpu());
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            fx(() -> { window.view.setIterations(new IterationSettings(300, 0)); return null; });
            awaitCondition(() -> fx(() -> window.view.hasExportableFrame() && window.view.isLatencyIdle()));
            fx(() -> { toggle.setSelected(true); toggle.fire(); return null; });
            awaitCondition(() -> fx(() -> window.view.hasExportableFrame() && window.view.isLatencyIdle()));
            var surface = fx(() -> (FractalSurface) window.view.getChildrenUnmodifiable().getFirst());
            int width = fx(surface::renderWidth);
            fx(() -> {
                var root = map.map();
                root.fireEvent(pointer(root, MouseEvent.MOUSE_PRESSED, 70, 60, true));
                root.fireEvent(pointer(root, MouseEvent.MOUSE_DRAGGED, 220, 70, true));
                return null;
            });
            // A CPU map frame is on screen mid-gesture.
            awaitCondition(() -> fx(() -> map.isEditing() && window.view.displayedJuliaPoint() != null
                    && !window.view.hasExportableFrame()));
            fx(() -> { window.stage.setWidth(window.stage.getWidth() + 40); return null; });
            // Close the map while the resize still waits to render.
            awaitCondition(() -> fx(() -> {
                if (!window.view.hasPendingMainViewRender()) return false;
                map.hide();
                return true;
            }));
            awaitCondition(() -> fx(() -> surface.renderWidth() != width && window.view.isLatencyIdle()
                    && window.view.hasExportableFrame()));
            fx(() -> {
                var committed = window.view.sceneSnapshot();
                assertEquals(committed, surface.completedRender().scene(), "The committed point renders exactly");
                assertEquals(surface.renderWidth(), surface.completedRender().frame().job().width());
                assertFalse(window.view.showsJuliaGpuFrame());
                assertEquals(0, window.runtime.calls(), "The deferred resize of a CPU map stays on the CPU");
                assertTrue(window.view.juliaGpu());
                return null;
            });
        }
    }

    @Test
    void closingACpuMapWhileEditingCommitsAndRendersTheVisiblePoint() throws Exception {
        try (var window = new MainWindow()) {
            window.runtime.setAvailable(false);
            var initial = fx(window.view::sceneSnapshot);
            var map = fx(() -> {
                window.item("Render", JuliaExplorer.TITLE).fire();
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            var published = new AtomicReference<JuliaParameters>();
            fx(() -> {
                window.view.setOnRenderingChanged(active -> {
                    // Close after the first CPU frame, before the click reaches its target.
                    if (!active && published.get() == null && window.view.displayedJuliaPoint() != null
                            && !window.view.hasExportableFrame()) {
                        published.set(window.view.displayedJuliaPoint());
                        map.hide();
                    }
                });
                var root = map.map();
                root.fireEvent(pointer(root, MouseEvent.MOUSE_PRESSED, 170, 110, true));
                root.fireEvent(pointer(root, MouseEvent.MOUSE_RELEASED, 170, 110, false));
                return null;
            });
            awaitCondition(() -> fx(() -> !map.isShowing() && window.view.isLatencyIdle()
                    && window.view.hasExportableFrame()));
            fx(() -> {
                window.view.setOnRenderingChanged(ignored -> {});
                var committed = window.view.sceneSnapshot();
                assertEquals(published.get(), committed.juliaParameters());
                assertNotEquals(initial.juliaParameters(), committed.juliaParameters());
                var surface = (FractalSurface) window.view.getChildrenUnmodifiable().getFirst();
                assertEquals(committed, surface.completedRender().scene());
                window.view.undoScene();
                assertEquals(initial, window.view.sceneSnapshot());
                return null;
            });
        }
    }

    private static void assertMarkerAt(javafx.scene.shape.Circle marker, JuliaParameters expected) {
        var shown = JuliaExplorer.point(marker.getCenterX(), marker.getCenterY());
        assertEquals(expected.real(), shown.real(), 1e-9);
        assertEquals(expected.imaginary(), shown.imaginary(), 1e-9);
    }

    private static void assertMapCoordinates(Node map, JuliaParameters expected) {
        var scene = map.getScene();
        var real = (Label) scene.lookup("#julia-coordinate-real");
        var imaginary = (Label) scene.lookup("#julia-coordinate-imaginary");
        assertEquals(String.format(Locale.ROOT, "%.3f", expected.real()), real.getText());
        assertEquals(String.format(Locale.ROOT, "%.3f", expected.imaginary()), imaginary.getText());
    }

    private static MouseEvent pointer(Node map, javafx.event.EventType<MouseEvent> type,
                                      double x, double y, boolean down) {
        return pointer(map, type, x, y, down, false);
    }

    private static MouseEvent pointer(Node map, javafx.event.EventType<MouseEvent> type,
                                      double x, double y, boolean down, boolean shift) {
        return pointer(map, type, x, y, down, shift, false);
    }

    static MouseEvent pointer(Node map, javafx.event.EventType<MouseEvent> type,
                              double x, double y, boolean down, boolean shift, boolean alt) {
        var scenePoint = map.localToScene(x, y);
        return new MouseEvent(type, scenePoint.getX(), scenePoint.getY(), x, y,
                MouseButton.PRIMARY, 1, shift, false, alt, false,
                down, false, false, false, false, true, null);
    }

    @ParameterizedTest
    @CsvSource({"true, false", "true, true", "false, false", "false, true"})
    void mainViewRenderPreservesTheFilteredMapFrame(boolean resize, boolean editing) throws Exception {
        try (var window = new MainWindow()) {
            window.runtime.showIsolatedBrightPixel();
            var initial = fx(window.view::sceneSnapshot);
            var map = fx(() -> {
                window.item("Render", JuliaExplorer.TITLE).fire();
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            speedUpClicks(map);
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.canExportPng()));
            var root = fx(() -> map.map());
            var marker = fx(() -> (javafx.scene.shape.Circle) root.getChildrenUnmodifiable().get(1));
            var surface = fx(() -> (FractalSurface) window.view.getChildrenUnmodifiable().getFirst());
            var imageView = fx(() -> (ImageView) surface.getChildrenUnmodifiable().getFirst());
            double initialX = fx(marker::getCenterX);
            double targetX = editing ? 220 : 143;
            var targetPoint = JuliaExplorer.point(targetX, 90);
            fx(() -> {
                root.fireEvent(pointer(root, MouseEvent.MOUSE_PRESSED, initialX, marker.getCenterY(), true));
                if (editing) root.fireEvent(pointer(root, MouseEvent.MOUSE_DRAGGED, targetX, 90, true));
                root.fireEvent(pointer(root, MouseEvent.MOUSE_RELEASED, targetX, 90, false));
                return null;
            });
            if (editing) {
                awaitCondition(() -> fx(() -> marker.getCenterX() > initialX));
            } else {
                awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.canExportPng()
                        && window.view.sceneSnapshot().juliaParameters().equals(targetPoint)));
            }
            var committedBeforeResize = fx(() -> window.view.sceneSnapshot().juliaParameters());
            var firstUpdatedPixel = new AtomicInteger();
            var firstUpdatedFrameUsesCommittedPoint = new AtomicReference<Boolean>();
            fx(() -> {
                int oldWidth = surface.renderWidth();
                imageView.imageProperty().addListener((obs, before, after) -> {
                    if (after != null && (!resize || after.getWidth() > oldWidth) && firstUpdatedFrameUsesCommittedPoint.get() == null) {
                        firstUpdatedPixel.set(after.getPixelReader().getArgb(1, 1));
                        firstUpdatedFrameUsesCommittedPoint.set(window.view.showsApproximateJuliaPoint(committedBeforeResize));
                    }
                });
                if (resize) {
                    window.stage.setWidth(window.stage.getWidth() * 1.5);
                } else {
                    window.view.setIterations(new IterationSettings(123, 0));
                }
                return null;
            });
            awaitCondition(() -> firstUpdatedFrameUsesCommittedPoint.get() != null);
            fx(() -> {
                assertEquals(!editing, firstUpdatedFrameUsesCommittedPoint.get());
                assertEquals(0xff303030, firstUpdatedPixel.get());
                assertTrue(map.isShowing());
                if (editing) {
                    assertEquals(initial.juliaParameters(), window.view.sceneSnapshot().juliaParameters());
                } else {
                    assertTrue(window.view.canExportPng());
                }
                return null;
            });
            if (editing) {
                awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.canExportPng()
                        && window.view.sceneSnapshot().juliaParameters().equals(targetPoint)));
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void escapeBeforeResizeDispatchKeepsThePointAndPng(boolean editing) throws Exception {
        try (var window = new MainWindow()) {
            window.runtime.showIsolatedBrightPixel();
            var initialPoint = fx(() -> window.view.sceneSnapshot().juliaParameters());
            var map = fx(() -> {
                window.item("Render", JuliaExplorer.TITLE).fire();
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.canExportPng()));
            var root = fx(() -> map.map());
            var marker = fx(() -> (javafx.scene.shape.Circle) root.getChildrenUnmodifiable().get(1));
            var surface = fx(() -> (FractalSurface) window.view.getChildrenUnmodifiable().getFirst());
            double initialX = fx(marker::getCenterX);
            if (editing) {
                fx(() -> {
                    root.fireEvent(pointer(root, MouseEvent.MOUSE_PRESSED, initialX, marker.getCenterY(), true));
                    root.fireEvent(pointer(root, MouseEvent.MOUSE_DRAGGED, 220, 90, true));
                    return null;
                });
                awaitCondition(() -> fx(() -> marker.getCenterX() > initialX));
            }
            var pointOnClose = new AtomicReference<JuliaParameters>();
            int oldWidth = fx(() -> {
                int width = surface.renderWidth();
                window.view.widthProperty().addListener((obs, before, after) -> {
                    if (!map.isShowing()) return;
                    // The resize listener has scheduled work, but the debounce has not dispatched it.
                    root.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED,
                            "", "", javafx.scene.input.KeyCode.ESCAPE, false, false, false, false));
                    pointOnClose.set(window.view.sceneSnapshot().juliaParameters());
                });
                window.stage.setWidth(window.stage.getWidth() * 1.5);
                return width;
            });
            awaitCondition(() -> fx(() -> !map.isShowing() && window.view.isLatencyIdle()
                    && surface.renderWidth() > oldWidth));
            fx(() -> {
                var image = ((ImageView) surface.getChildrenUnmodifiable().getFirst()).getImage();
                assertEquals(surface.renderWidth(), image.getWidth());
                assertEquals(!editing, initialPoint.equals(pointOnClose.get()));
                assertEquals(pointOnClose.get(), window.view.sceneSnapshot().juliaParameters());
                if (editing) {
                    assertEquals(window.view.sceneSnapshot(), surface.completedRender().scene());
                } else {
                    assertEquals(0xff303030, image.getPixelReader().getArgb(1, 1));
                    assertTrue(window.view.showsApproximateJuliaPoint(pointOnClose.get()));
                }
                assertTrue(window.view.canExportPng());
                return null;
            });
        }
    }

    @ParameterizedTest
    @CsvSource({"true, false", "false, false", "true, true"})
    void escapeBeforeQueuedNavigationKeepsTheMapPointAndPng(boolean zoom, boolean exceedsGpuLimit) throws Exception {
        try (var window = new MainWindow()) {
            window.runtime.showIsolatedBrightPixel();
            if (exceedsGpuLimit) {
                fx(() -> { window.view.setIterations(new IterationSettings(9990, 50)); return null; });
                awaitCondition(() -> fx(window.view::isLatencyIdle));
            } else if (!zoom) {
                // The home viewport cannot pan past the preset bounds.
                fx(() -> { window.view.zoom(true); return null; });
                awaitCondition(() -> fx(window.view::isLatencyIdle));
            }
            var initial = fx(window.view::sceneSnapshot);
            var errors = new AtomicReference<Throwable>();
            var map = fx(() -> {
                window.view.setOnRenderError(errors::set);
                window.item("Render", JuliaExplorer.TITLE).fire();
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.canExportPng()));
            var root = fx(() -> map.map());
            var marker = fx(() -> (javafx.scene.shape.Circle) root.getChildrenUnmodifiable().get(1));
            double initialX = fx(marker::getCenterX);
            fx(() -> {
                root.fireEvent(pointer(root, MouseEvent.MOUSE_PRESSED, initialX, marker.getCenterY(), true));
                root.fireEvent(pointer(root, MouseEvent.MOUSE_DRAGGED, 220, 90, true));
                return null;
            });
            awaitCondition(() -> fx(() -> marker.getCenterX() > initialX));
            var pointOnClose = fx(() -> {
                if (zoom) {
                    window.view.zoom(true);
                } else {
                    window.view.fireEvent(new ScrollEvent(ScrollEvent.SCROLL, 150, 100, 150, 100,
                            false, false, false, false, false, false, 25, 0, 25, 0,
                            ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                            ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
                }
                root.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED,
                        "", "", javafx.scene.input.KeyCode.ESCAPE, false, false, false, false));
                assertFalse(map.isShowing());
                assertNotEquals(initial.viewport(), window.view.sceneSnapshot().viewport());
                return window.view.sceneSnapshot().juliaParameters();
            });
            awaitCondition(() -> fx(window.view::isLatencyIdle));
            fx(() -> {
                assertNull(errors.get());
                var surface = (FractalSurface) window.view.getChildrenUnmodifiable().getFirst();
                var rendered = window.view.sceneSnapshot();
                assertNotEquals(initial.juliaParameters(), pointOnClose);
                assertEquals(pointOnClose, rendered.juliaParameters());
                assertTrue(window.view.canExportPng());
                assertEquals(rendered, surface.completedRender().scene());
                return null;
            });
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void gpuRefusalOnResizeRendersTheVisibleMapPointOnCpu(boolean escape) throws Exception {
        try (var window = new MainWindow()) {
            var initial = fx(window.view::sceneSnapshot);
            var errors = new AtomicReference<Throwable>();
            var map = fx(() -> {
                window.view.setOnRenderError(errors::set);
                window.item("Render", JuliaExplorer.TITLE).fire();
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.canExportPng()));
            var root = fx(() -> map.map());
            var marker = fx(() -> (javafx.scene.shape.Circle) root.getChildrenUnmodifiable().get(1));
            double initialX = fx(marker::getCenterX);
            fx(() -> {
                root.fireEvent(pointer(root, MouseEvent.MOUSE_PRESSED, initialX, marker.getCenterY(), true));
                root.fireEvent(pointer(root, MouseEvent.MOUSE_DRAGGED, 220, 90, true));
                return null;
            });
            awaitCondition(() -> fx(() -> marker.getCenterX() > initialX));
            int oldWidth = fx(() -> {
                var surface = (FractalSurface) window.view.getChildrenUnmodifiable().getFirst();
                int width = surface.renderWidth();
                window.runtime.refuseFramesWiderThan(width);
                if (escape) window.runtime.gateFramesWiderThan(width);
                window.stage.setWidth(window.stage.getWidth() * 1.5);
                return width;
            });
            if (escape) {
                try {
                    awaitCondition(() -> window.runtime.lastStartedWidth() > oldWidth);
                    fx(() -> {
                        root.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED,
                                "", "", javafx.scene.input.KeyCode.ESCAPE, false, false, false, false));
                        assertFalse(map.isShowing());
                        return null;
                    });
                } finally {
                    window.runtime.gateFramesWiderThan(Integer.MAX_VALUE);
                    window.runtime.release();
                }
            }
            awaitCondition(() -> fx(() -> !window.view.juliaGpu() && window.view.isLatencyIdle()));
            assertEquals(!escape, fx(map::isShowing));
            fx(() -> {
                assertNull(errors.get());
                var surface = (FractalSurface) window.view.getChildrenUnmodifiable().getFirst();
                var restored = window.view.sceneSnapshot();
                assertNotEquals(initial.juliaParameters(), restored.juliaParameters());
                assertEquals(restored, surface.completedRender().scene());
                assertTrue(window.view.canExportPng());
                return null;
            });
        }
    }

    @ParameterizedTest
    @CsvSource({"true, false", "true, true", "false, false", "false, true"})
    void gpuRefusalWhenChangingPaletteFallsBackToCpu(boolean mapOpen, boolean custom) throws Exception {
        try (var window = new MainWindow()) {
            var errors = new AtomicReference<Throwable>();
            var map = fx(() -> {
                window.view.setOnRenderError(errors::set);
                window.item("Render", JuliaExplorer.TITLE).fire();
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.canExportPng()));
            fx(() -> {
                if (!mapOpen) map.hide();
                window.runtime.setEmptyResult(true);
                if (custom) window.view.setPaletteStops(PalettePreset.FIRE.stops());
                else window.view.setPalette(PalettePreset.FIRE);
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && !window.view.juliaGpu()
                    && (window.view.hasExportableFrame() || errors.get() != null)));
            fx(() -> {
                assertNull(errors.get());
                assertEquals(mapOpen, map.isShowing());
                var surface = (FractalSurface) window.view.getChildrenUnmodifiable().getFirst();
                assertEquals(PalettePreset.FIRE.stops(), window.view.sceneSnapshot().coloring().paletteStops());
                assertEquals(window.view.sceneSnapshot(), surface.completedRender().scene());
                return null;
            });
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void palettePublicationAfterMapCloseReenablesTheExportCommand(boolean custom) throws Exception {
        try (var window = new MainWindow()) {
            var map = fx(() -> {
                window.item("Render", JuliaExplorer.TITLE).fire();
                return javafx.stage.Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .map(JuliaExplorer.class::cast).findFirst().orElseThrow();
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.canExportPng()));
            fx(() -> {
                map.hide();
                if (custom) window.view.setPaletteStops(PalettePreset.FIRE.stops());
                else window.view.setPalette(PalettePreset.FIRE);
                return null;
            });
            awaitCondition(() -> fx(window.view::canExportPng));
            fx(() -> {
                var export = window.item("File", "Export PNG…");
                assertNotNull(export.getAccelerator());
                assertFalse(export.isDisable(), "Publishing the palette must re-enable the export shortcut");
                return null;
            });
        }
    }

    @Test
    void switchingJuliaGpuKeepsTheIterationLimitAResizePreserved() throws Exception {
        try (var window = new MainWindow()) {
            FractalSurface surface = fx(() -> (FractalSurface) window.view.getChildrenUnmodifiable().stream()
                    .filter(FractalSurface.class::isInstance).findFirst().orElseThrow());
            for (int i = 0; i < 2; i++) {
                fx(() -> { window.view.zoom(true); return null; });
                awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()));
            }
            int widthBefore = fx(() -> surface.completedRender().frame().request().width());
            fx(() -> {
                window.stage.setWidth(window.stage.getWidth() * 1.5);
                window.stage.setHeight(window.stage.getHeight() * 1.5);
                return null;
            });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && surface.completedRender() != null
                    && surface.completedRender().frame().request().width() > widthBefore));
            int preserved = fx(() -> surface.completedRender().frame().request().maxIterations());
            int recalculated = fx(() -> {
                FractalScene scene = window.view.sceneSnapshot();
                Viewport defaultViewport = new FractalCamera(FractalPreset.JULIA)
                        .defaultViewport((int) window.view.getWidth(), (int) window.view.getHeight());
                return scene.iterations().maxIterations(defaultViewport.scaleExact(), scene.viewport().scaleExact());
            });
            assertNotEquals(recalculated, preserved, "The fixture must change the recalculated limit");

            window.enableJuliaGpu();
            assertEquals(preserved, window.runtime.lastMaxIterations(), "Turning Julia GPU on changed the limit");
            CheckMenuItem juliaGpu = window.juliaGpuItem();
            fx(() -> { juliaGpu.setSelected(false); juliaGpu.fire(); return null; });
            awaitCondition(() -> fx(() -> window.view.isLatencyIdle() && window.view.hasExportableFrame()));
            assertEquals(preserved, (int) fx(() -> surface.completedRender().frame().request().maxIterations()),
                    "Turning Julia GPU off changed the limit");
        }
    }

    @Test
    void stoppingAnimationKeepsAPaletteChosenWhileItsFrameRuns() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            fixture.render(JULIA);
            fixture.controller(controller -> controller.setColorCycling(true, JULIA.coloring()));
            fixture.runtime.setGated(true);
            ColoringSettings tick = new ColoringSettings(PalettePreset.ICE,
                    com.shangin.fractal.coloring.SmoothPaletteColoring.DEFAULT_COLOR_SCALE, 0.25);
            ColoringSettings fire = new ColoringSettings(PalettePreset.FIRE);
            fixture.controller(controller -> controller.recolor(tick));
            awaitCondition(() -> fixture.runtime.started() == 2);
            // The user picks Fire, then stops the animation while frames are still running:
            // the same calls FractalView makes for a palette choice and for stopping.
            fixture.controller(controller -> {
                controller.cancelRecolor();
                controller.recolor(fire);
                controller.cancelRecolor();
                controller.setColorCycling(false, fire);
            });
            fixture.runtime.setGated(false);
            fixture.runtime.release();
            int expected = FakeJuliaPreviewRuntime.expectedColor(fire, -0.8);
            awaitCondition(() -> fixture.displayed().length > 0 && fixture.displayed()[0] == expected);
            assertSolid(expected, fixture.displayed());
        }
    }

    @Test
    void stoppingAnimationAfterAPaletteChoiceShowsTheScenesPalette() throws Exception {
        try (var window = new MainWindow()) {
            window.enableJuliaGpu();
            FractalSurface surface = fx(() -> (FractalSurface) window.view.getChildrenUnmodifiable().stream()
                    .filter(FractalSurface.class::isInstance).findFirst().orElseThrow());
            CheckMenuItem animation = (CheckMenuItem) fx(() -> window.item("Color", "Animate Palette"));
            MenuItem fire = fx(() -> ((Menu) window.item("Color", "Palette")).getItems().stream()
                    .filter(item -> PalettePreset.FIRE.toString().equals(item.getText())).findFirst().orElseThrow());
            int before = window.runtime.calls();
            fx(() -> { animation.setSelected(true); animation.fire(); return null; });
            awaitCondition(() -> window.runtime.calls() >= before + 2);
            window.runtime.setGated(true);
            int started = window.runtime.started();
            awaitCondition(() -> window.runtime.started() > started);
            fx(() -> { ((javafx.scene.control.RadioMenuItem) fire).setSelected(true); fire.fire(); return null; });
            fx(() -> { animation.setSelected(false); animation.fire(); return null; });
            window.runtime.setGated(false);
            window.runtime.release();
            awaitCondition(() -> fx(() -> {
                int[] shown = displayed(surface);
                return shown.length > 0 && shown[0] == FakeJuliaPreviewRuntime.expectedColor(
                        window.view.sceneSnapshot().coloring(), -0.8);
            }));
            FractalScene scene = fx(window.view::sceneSnapshot);
            assertEquals(PalettePreset.FIRE, scene.coloring().palette());
            int expected = FakeJuliaPreviewRuntime.expectedColor(scene.coloring(), -0.8);
            int[] shown = fx(() -> displayed(surface));
            for (int pixel : shown) assertEquals(expected, pixel, "The frame does not show the scene's palette");
        }
    }

    private static int[] displayed(FractalSurface surface) {
        Image image = ((ImageView) surface.getChildrenUnmodifiable().getFirst()).getImage();
        if (image == null) return new int[0];
        int width = (int) image.getWidth(), height = (int) image.getHeight();
        int[] pixels = new int[width * height];
        image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
        return pixels;
    }

    /** A main window around the fake GPU runtime, showing Julia. */
    private static final class MainWindow implements AutoCloseable {
        final FakeJuliaPreviewRuntime runtime = new FakeJuliaPreviewRuntime();
        final CountingBackend cpu = new CountingBackend();
        Stage stage;
        FractalView view;
        MainMenuBar menuBar;

        MainWindow() throws Exception {
            this(null);
        }

        MainWindow(JuliaCpuPreview preview) throws Exception {
            var bookmarks = java.nio.file.Files.createTempDirectory("fractallens-julia-gpu-bookmarks");
            fx(() -> {
                stage = new Stage();
                stage.setTitle("Julia test owner");
                var service = new FractalRenderService(cpu, runtime);
                view = preview == null ? new FractalView(JULIA, false, service)
                        : new FractalView(JULIA, true, false,
                                surface -> new FractalRenderController(surface, service, preview));
                menuBar = new MainMenuBar(stage, view, JULIA, () -> {},
                        new com.shangin.fractal.app.BookmarkStore(bookmarks));
                BorderPane root = new BorderPane(view);
                root.setTop(menuBar);
                stage.setScene(new Scene(root, 320, 240));
                stage.show();
                return null;
            });
            awaitCondition(() -> fx(() -> view.hasExportableFrame() && view.isLatencyIdle()));
        }

        MenuItem item(String menu, String title) {
            return JuliaGpuModeFxTest.item(menuBar, menu, title);
        }

        CheckMenuItem juliaGpuItem() throws Exception {
            return (CheckMenuItem) fx(() -> item("Render", MainMenuBar.JULIA_GPU_TITLE));
        }

        void enableJuliaGpu() throws Exception {
            CheckMenuItem juliaGpu = juliaGpuItem();
            fx(() -> { juliaGpu.setSelected(true); juliaGpu.fire(); return null; });
            awaitCondition(() -> fx(() -> view.showsJuliaGpuFrame() && view.isLatencyIdle()));
        }

        @Override public void close() throws Exception {
            fx(() -> {
                if (menuBar != null) menuBar.close();
                if (view != null) view.close();
                if (stage != null) stage.close();
                return null;
            });
        }
    }

    @Test
    void aCompletedCpuJuliaViewWarmsTheKernelOnce() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.render(FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE));
            fixture.render(JULIA);
            awaitCondition(() -> fixture.runtime.warmUps() == 1);
            assertEquals(16, fixture.runtime.lastWarmUpWidth());
            assertEquals(16, fixture.runtime.lastWarmUpHeight());
            assertEquals(fixture.lastIterations.get(), fixture.runtime.lastWarmUpMaxIterations());
            assertTrue(fixture.runtime.lastWarmUpFilterBrightPoints());
            assertEquals(0, fixture.runtime.calls(), "the warm-up shows no frame");

            fixture.render(JULIA.withJuliaParameters(new JuliaParameters(-0.123, 0.745)));
            // The worker runs in order, so this frame follows any warm-up queued before it.
            fixture.controller(controller -> controller.setJuliaGpu(true));
            fixture.render(JULIA);
            assertEquals(1, fixture.runtime.calls());
            assertEquals(1, fixture.runtime.warmUps());
        }
    }

    @Test
    void aJuliaGpuFrameLeavesNoWarmUpForLaterCpuViews() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.controller(controller -> controller.setJuliaGpu(true));
            fixture.render(JULIA);
            fixture.controller(controller -> controller.setJuliaGpu(false));
            fixture.render(JULIA.withJuliaParameters(new JuliaParameters(-0.123, 0.745)));
            fixture.controller(controller -> controller.setJuliaGpu(true));
            fixture.render(JULIA);
            assertEquals(2, fixture.runtime.calls());
            assertEquals(0, fixture.runtime.warmUps());
        }
    }

    @Test
    void renderMenuTogglesJuliaGpuOnlyForJuliaAndDisablesExport() throws Exception {
        var runtime = new FakeJuliaPreviewRuntime();
        var backend = new CountingBackend();
        var bookmarks = java.nio.file.Files.createTempDirectory("fractallens-julia-gpu-bookmarks");
        Stage[] stage = new Stage[1];
        FractalView[] view = new FractalView[1];
        MainMenuBar[] menuBar = new MainMenuBar[1];
        try {
            fx(() -> {
                stage[0] = new Stage();
                view[0] = new FractalView(JULIA, false, new FractalRenderService(backend, runtime));
                menuBar[0] = new MainMenuBar(stage[0], view[0], JULIA, () -> {},
                        new com.shangin.fractal.app.BookmarkStore(bookmarks));
                BorderPane root = new BorderPane(view[0]);
                root.setTop(menuBar[0]);
                stage[0].setScene(new Scene(root, 320, 240));
                stage[0].show();
                return null;
            });
            awaitCondition(() -> fx(() -> view[0].hasExportableFrame()) && !fx(() -> item(menuBar[0],
                    "Render", MainMenuBar.JULIA_GPU_TITLE).isDisable()));
            CheckMenuItem juliaGpu = (CheckMenuItem) fx(() -> item(menuBar[0], "Render", MainMenuBar.JULIA_GPU_TITLE));
            MenuItem export = fx(() -> item(menuBar[0], "File", "Export PNG…"));
            assertFalse(fx(juliaGpu::isSelected));
            assertFalse(fx(export::isDisable));

            fx(() -> { juliaGpu.setSelected(true); juliaGpu.fire(); return null; });
            awaitCondition(() -> fx(() -> view[0].showsJuliaGpuFrame() && view[0].isLatencyIdle()));
            assertTrue(fx(juliaGpu::isSelected));
            assertTrue(fx(export::isDisable), "Approximate GPU frames cannot be exported");
            assertTrue(runtime.calls() >= 1);

            fx(() -> { juliaGpu.setSelected(false); juliaGpu.fire(); return null; });
            awaitCondition(() -> fx(() -> view[0].hasExportableFrame() && view[0].isLatencyIdle()));
            assertFalse(fx(export::isDisable));

            fx(() -> { view[0].setFractal(FractalPreset.MANDELBROT); return null; });
            awaitCondition(() -> fx(() -> view[0].hasExportableFrame() && view[0].isLatencyIdle()));
            assertTrue(fx(juliaGpu::isDisable), "Julia GPU applies only to Julia");

            // Without a usable GPU the switch is unavailable even for Julia.
            runtime.setAvailable(false);
            fx(() -> { view[0].setFractal(FractalPreset.JULIA); return null; });
            awaitCondition(() -> fx(() -> view[0].hasExportableFrame() && view[0].isLatencyIdle()));
            assertTrue(fx(juliaGpu::isDisable), "Julia GPU needs a usable GPU runtime");
        } finally {
            fx(() -> {
                if (menuBar[0] != null) menuBar[0].close();
                if (view[0] != null) view[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
        }
    }

    private static MenuItem item(MainMenuBar menuBar, String menu, String title) {
        return menuBar.getMenus().stream().filter(candidate -> menu.equals(candidate.getText()))
                .findFirst().orElseThrow().getItems().stream()
                .filter(candidate -> title.equals(candidate.getText()))
                .findFirst().orElseThrow();
    }

    private static void assertSolid(int expected, int[] pixels) {
        assertEquals(WIDTH * HEIGHT, pixels.length);
        for (int i = 0; i < pixels.length; i++) {
            if (pixels[i] != expected) fail("Pixel " + i + " is " + Integer.toHexString(pixels[i])
                    + ", expected " + Integer.toHexString(expected));
        }
    }

    /** Controller and surface around a counting CPU backend and the fake GPU runtime. */
    private static final class Fixture implements AutoCloseable {
        final FakeJuliaPreviewRuntime runtime = new FakeJuliaPreviewRuntime();
        final CountingBackend backend = new CountingBackend();
        final FractalSurface surface;
        final FractalRenderController controller;
        final AtomicReference<RenderStatus> status = new AtomicReference<>();
        final AtomicReference<Integer> lastIterations = new AtomicReference<>();

        Fixture() throws Exception {
            surface = fx(FractalSurface::new);
            controller = fx(() -> new FractalRenderController(surface, new FractalRenderService(backend, runtime)));
            fx(() -> {
                controller.setWidePreviewSettings(WidePreviewSettings.DISABLED);
                controller.setOnRenderStatusChanged(status::set);
                controller.setOnIterationsChanged(lastIterations::set);
                surface.resize(WIDTH, HEIGHT);
                surface.resizeBuffer(WIDTH, HEIGHT);
                return null;
            });
        }

        void controller(Consumer<FractalRenderController> action) throws Exception {
            fx(() -> { action.accept(controller); return null; });
        }

        void startRender(FractalScene scene) throws Exception {
            startRender(scene, WIDTH, HEIGHT, scene.fractal().defaultViewport(), false);
        }

        void startRender(FractalScene scene, int width, int height, Viewport defaultViewport,
                         boolean preserveIterationLimit) throws Exception {
            fx(() -> {
                controller.cancelCurrent();
                controller.render(scene, new RenderTarget(width, height, RenderPriority.center()),
                        defaultViewport, preserveIterationLimit);
                return null;
            });
        }

        void render(FractalScene scene) throws Exception {
            startRender(scene);
            awaitCondition(() -> status.get().state() == RenderStatus.State.COMPLETE);
            fx(() -> null);
        }

        int[] displayed() throws Exception {
            return fx(() -> {
                Image image = ((ImageView) surface.getChildrenUnmodifiable().getFirst()).getImage();
                if (image == null) return new int[0];
                int width = (int) image.getWidth(), height = (int) image.getHeight();
                int[] pixels = new int[width * height];
                image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(),
                        pixels, 0, width);
                return pixels;
            });
        }

        @Override public void close() throws Exception {
            fx(() -> { controller.close(); return null; });
        }
    }

    /** Direct CPU rendering that counts calculated frames. */
    private static final class CountingBackend implements RenderBackend {
        private final DirectDoubleRenderBackend direct = new DirectDoubleRenderBackend();
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<RuntimeException> nextFailure = new AtomicReference<>();
        /** While set, each render waits until the latch opens or its job is cancelled. */
        volatile CountDownLatch gate;

        @Override
        public RenderFrame render(RenderFrame frame, BooleanSupplier cancelled, Consumer<RenderRegion> region,
                                  Consumer<TileTimingStats> timings) throws InterruptedException {
            calls.incrementAndGet();
            CountDownLatch waitFor = gate;
            while (waitFor != null && !waitFor.await(5, TimeUnit.MILLISECONDS) && !cancelled.getAsBoolean()) {
                Thread.onSpinWait();
            }
            var failure = nextFailure.getAndSet(null);
            if (failure != null) throw failure;
            return direct.render(frame, cancelled, region, timings);
        }

        @Override public boolean supports(RenderJob job) { return direct.supports(job); }
        @Override public void close() { direct.close(); }
    }

    /** Polls from the test thread; {@code condition} reads FX state through {@link #fx}. */
    private static void awaitCondition(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            if (condition.call()) return;
            fx(() -> null);
        }
        throw new AssertionError("Condition not reached within 15 s");
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }
}
