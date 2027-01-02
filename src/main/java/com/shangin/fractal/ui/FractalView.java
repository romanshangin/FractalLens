package com.shangin.fractal.ui;

import com.shangin.fractal.export.JuliaVideoGpuDraft;
import com.shangin.fractal.coloring.Palette;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.coloring.ColorStop;
import com.shangin.fractal.coloring.GradientPalette;
import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.controller.FractalRenderController;
import com.shangin.fractal.controller.RenderStatus;
import com.shangin.fractal.export.AdaptivePngExportService;
import com.shangin.fractal.export.ExportFileName;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.PreciseComplex;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.CompletedRender;
import com.shangin.fractal.render.RenderPriority;
import com.shangin.fractal.render.FractalRenderService;
import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.scene.ColoringSettings;
import com.shangin.fractal.scene.FernParameters;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.SceneHistory;
import com.shangin.fractal.scene.IterationSettings;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.LSystemParameters;
import com.shangin.fractal.scene.LyapunovParameters;
import com.shangin.fractal.scene.NovaParameters;
import com.shangin.fractal.scene.AntialiasSettings;
import com.shangin.fractal.scene.WidePreviewSettings;
import com.shangin.fractal.scene.InteractiveRenderMode;
import javafx.animation.PauseTransition;
import javafx.animation.AnimationTimer;
import javafx.geometry.Point2D;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.StackPane;
import javafx.stage.Window;
import javafx.util.Duration;

import java.nio.file.Path;
import java.math.BigDecimal;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Interactive fractal viewport that translates resize, scroll, and drag events
 * into camera updates and debounced render requests.
 */
public class FractalView extends StackPane {

    // Keep the preview responsive, but wait until native window resizing settles
    // before spending work on a render that would immediately be superseded.
    private static final Duration RESIZE_SETTLE_DELAY = Duration.millis(75);
    private final PauseTransition resizeRender = new PauseTransition(RESIZE_SETTLE_DELAY);
    private boolean resizePending;
    /** Whether the last completed frame shows the home view, at the size it was rendered for. */
    private boolean homeFrameCompleted;
    private boolean resizeKeepsExplorerFrame;
    private boolean navigationKeepsExplorerFrame;
    private JuliaExplorer juliaExplorer;
    private JuliaVideoExportWindow juliaVideoExport;
    private JuliaVideoJobs juliaVideoJobs = new JuliaVideoJobs();
    final JuliaProjectFiles juliaProjects = new JuliaProjectFiles();
    private JuliaVideoFraming framing;
    private final JuliaVideoPathDraft juliaVideoPathDraft = new JuliaVideoPathDraft();
    /**
     * Whether the latest parameter map renders its frames with the CPU preview because the
     * GPU kernel could not render the view when it opened. Kept after the map closes for
     * its final commit.
     */
    private boolean explorerOnCpu;
    /** True while a map's settled point starts its exact render, also after the map closed. */
    private boolean settlingExplorer;
    /**
     * The settled point of a map gesture whose exact frame has not completed yet. A main-view
     * render that interrupts it, such as a resize, renders the point exactly in its place, even
     * in the Julia GPU mode.
     */
    private JuliaParameters pendingExactPoint;

    // Coalesce wheel events, but flush immediately when a pinch gesture finishes.
    private static final double SWIPE_PAN_FRACTION = 0.2;
    private final PauseTransition interactionDebounce = new PauseTransition();
    private final InteractionRenderDebouncer interactionRender = new InteractionRenderDebouncer(
            delayMs -> {
                interactionDebounce.stop();
                interactionDebounce.setDuration(Duration.millis(delayMs));
                interactionDebounce.playFromStart();
            },
            interactionDebounce::stop,
            this::finishInteraction
    );
    private double lastDragX;
    private double lastDragY;
    private boolean panning;
    private boolean panChanged;

    private final boolean loadingScreenEnabled;
    private LoadingScreen loadingScreen;
    /** Present while the view is paused. */
    private PausedScreen pausedScreen;
    private Runnable renderSizeChangedHandler = () -> {};
    /** Present in a window that can show two views. */
    private LinkedNavigation linkedNavigation;
    /** The canvas already follows a linked gesture that is not rendered and recorded here yet. */
    private boolean linkedMovePending;

    private final RenderModeIndicator modeIndicator = new RenderModeIndicator();
    private Consumer<Boolean> deepZoomChangedHandler = ignored -> {};
    private final FractalSurface fractalSurface = new FractalSurface();
    private final FractalRenderController renderController;
    private final FractalCamera camera;
    private final FractalContextMenu contextMenu;
    private FractalScene scene;
    private final SceneHistory history;
    /** The last view of each fractal that was left; the active fractal's view is the scene's. */
    private final Map<FractalPreset, Viewport> rememberedViews = new EnumMap<>(FractalPreset.class);
    private Consumer<FractalScene> sceneChangedHandler = ignored -> {};
    private boolean restoringScene;
    private boolean resizingScene;
    private boolean continuousGesture;
    private RenderPriority renderPriority = RenderPriority.center();
    private Consumer<Viewport> viewportChangedHandler = ignored -> {};
    private Consumer<Boolean> renderingChangedHandler = ignored -> {};
    private Runnable colorCyclingStoppedHandler = () -> {};
    private boolean rendering;
    private boolean colorCyclePaused;
    private boolean colorCycling;
    private long lastCycleTick;
    private long lastRecolorTick;
    private double colorCycleOffset;
    private static final long RECOLOR_INTERVAL_NANOS = 33_333_333L;
    private static final double COLOR_CYCLE_SECONDS = 12.0;
    private final AnimationTimer colorCycleTimer = new AnimationTimer() {
        @Override
        public void handle(long now) {
            advanceColorCycle(now);
        }
    };

    static final String OPEN_JULIA_SET_HERE = "Open Julia Set Here";
    static final String OPEN_JULIA_SET_AT_SAME_ZOOM = "Open Julia Set Here at Same Zoom";

    private Viewport panSourceViewport;
    private Viewport trackpadPanSourceViewport;
    private boolean trackpadScrollActive;

    public FractalView(
            FractalPreset initialFractal,
            PalettePreset initialPalette
    ) {
        this(FractalScene.create(initialFractal, initialPalette),
                true, false);
    }

    FractalView(FractalPreset initialFractal, PalettePreset initialPalette, boolean loadingScreenEnabled) {
        this(FractalScene.create(initialFractal, initialPalette), loadingScreenEnabled, false);
    }

    public FractalView(FractalScene restoredScene) {
        this(restoredScene, true, true);
    }

    FractalView(FractalScene initialScene, boolean restored) {
        this(initialScene, true, restored);
    }

    FractalView(FractalScene initialScene, boolean restored, FractalRenderService renderService) {
        this(initialScene, true,
                restored, renderService);
    }

    FractalView(FractalScene initialScene, boolean restored, FractalRenderService renderService,
                FractalRenderController.RecolorOperation recolorOperation) {
        this(initialScene, true, restored, surface -> recolorOperation == null
                ? new FractalRenderController(surface, renderService)
                : new FractalRenderController(surface, renderService, recolorOperation));
    }

    private FractalView(
            FractalScene initialScene,
            boolean loadingScreenEnabled,
            boolean restored
    ) {
        this(initialScene, loadingScreenEnabled, restored, new FractalRenderService());
    }

    private FractalView(
            FractalScene initialScene,
            boolean loadingScreenEnabled,
            boolean restored,
            FractalRenderService renderService
    ) {
        this(initialScene, loadingScreenEnabled, restored, surface -> new FractalRenderController(surface, renderService));
    }

    FractalView(FractalScene initialScene, boolean loadingScreenEnabled, boolean restored,
                Function<FractalSurface, FractalRenderController> controllerFactory) {
        renderController = controllerFactory.apply(fractalSurface);
        this.loadingScreenEnabled = loadingScreenEnabled;
        scene = java.util.Objects.requireNonNull(initialScene, "Initial scene must not be null");
        history = new SceneHistory(scene);
        showIterations(scene.iterations().baseIterations());
        camera = restored
                ? new FractalCamera(scene.fractal(), scene.viewport())
                : new FractalCamera(scene.fractal());
        colorCycleOffset = scene.coloring().offset();
        configurePalette(scene.coloring().paletteStops());
        configureResize();
        configureZoom();
        configurePan();
        configureTrackpadGestures();
        contextMenu = new FractalContextMenu(this, this::contextCommands);
        setFocusTraversable(true);
        setAccessibleText("Fractal canvas");
        setAccessibleHelp("Use arrow keys to pan, Page Up and Page Down to zoom, or Home to reset. Drag to pan, scroll to zoom, or pinch on a trackpad.");
        setOnKeyPressed(event -> {
            if (event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
                return;
            }
            switch (event.getCode()) {
                case LEFT -> panBySwipe(SWIPE_PAN_FRACTION, 0.0);
                case RIGHT -> panBySwipe(-SWIPE_PAN_FRACTION, 0.0);
                case UP -> panBySwipe(0.0, SWIPE_PAN_FRACTION);
                case DOWN -> panBySwipe(0.0, -SWIPE_PAN_FRACTION);
                case PAGE_UP -> zoom(true);
                case PAGE_DOWN -> zoom(false);
                case HOME -> resetView();
                default -> { return; }
            }
            event.consume();
        });
        getChildren().addAll(fractalSurface, modeIndicator);
        StackPane.setAlignment(modeIndicator, javafx.geometry.Pos.BOTTOM_LEFT);
        StackPane.setMargin(modeIndicator, new javafx.geometry.Insets(12));
        // The status stays visible above the loading screen, which can last long in deep zoom.
        modeIndicator.setViewOrder(-1);
        showLoadingScreen(false);
        renderController.setOnRenderStatusChanged(status -> {
            modeIndicator.setRenderStatus(status);
            if (status.state() == RenderStatus.State.COMPLETE && hasExportableFrame()) pendingExactPoint = null;
            if (status.state() == RenderStatus.State.FAILED && juliaExplorer != null) {
                juliaExplorer.pauseAfterRenderFailure();
            }
            // A failed frame, including a failed Julia GPU palette frame, ends palette animation
            // instead of retrying every tick.
            if (status.state() == RenderStatus.State.FAILED && colorCycling) stopColorCyclingForSceneChange();
            if (loadingScreen != null && (status.state() == RenderStatus.State.COMPLETE
                    || status.state() == RenderStatus.State.FAILED)) {
                // On failure expose the existing error indicator instead of leaving a stuck splash.
                if (status.state() == RenderStatus.State.FAILED) fractalSurface.dropUnfinishedFramesOfAnotherSet();
                closeLoadingScreen();
            }
        });
        // Progressive tiles of another fractal, Julia constant, Nova relaxation, Lyapunov,
        // fern or L-system parameters never appear over the previous one's image. Julia GPU and map frames replace it whole instead.
        fractalSurface.setOnSetReplaced(() -> showLoadingScreen(true));
        fractalSurface.setOnWidePreviewChanged(modeIndicator::setWidePreview);
        // The map's marker follows the displayed frame: a map frame, or the exact frame a
        // gesture settles on or a CPU map's Undo/Redo restores.
        fractalSurface.setOnFramePublished(published -> {
            homeFrameCompleted = camera.isDefaultView() && published.viewport().equals(camera.viewport());
            if (juliaExplorer != null && published.fractal() == FractalPreset.JULIA) {
                juliaExplorer.showPublishedPoint(published.juliaParameters());
            }
        });
        renderController.setOnRenderProgressChanged(modeIndicator::setProgress);
        renderController.setOnZoomChanged(modeIndicator::setZoom);
        renderController.setOnIterationsChanged(this::showIterations);
        renderController.setOnDeepZoomChanged(active -> {
            modeIndicator.setDeepZoom(active);
            deepZoomChangedHandler.accept(active);
        });
        interactionDebounce.setOnFinished(event -> interactionRender.finish());
        fractalSurface.setOnOutputScaleChanged(this::scheduleResize);
        renderController.setOnRenderingChanged(this::renderingChanged);
        colorCycleTimer.start();
    }

    private void showLoadingScreen(boolean sceneReplacement) {
        if ((loadingScreenEnabled || sceneReplacement) && loadingScreen == null && !isPaused()) {
            loadingScreen = new LoadingScreen(modeIndicator::raiseNative);
            // Keep the surface managed so layout and rendering proceed at the real window size.
            fractalSurface.setVisible(false);
            getChildren().add(loadingScreen);
        }
    }

    private void closeLoadingScreen() {
        loadingScreen.close();
        getChildren().remove(loadingScreen);
        loadingScreen = null;
        fractalSurface.setVisible(true);
    }

    /**
     * Stops rendering and releases the view's frames, buffers and cached samples, behind a screen
     * that explains it. The scene, its history and its iteration limit stay, and scene changes and
     * resizes are recorded without rendering until {@link #resume}.
     */
    void pause() {
        if (isPaused()) return;
        dismissContextMenu();
        stopColorCyclingForSceneChange();
        if (loadingScreen != null) closeLoadingScreen();
        pausedScreen = new PausedScreen();
        getChildren().add(pausedScreen);
        modeIndicator.setPaused(true);
        // A deferred zoom decides the iteration limit, and a deferred pan the grid, of the next render.
        interactionRender.finish();
        cancelSceneInteraction();
        recordScene();
        recalculate(true);
        renderController.suspend();
    }

    /** Renders a paused view again at its current size, behind the loading screen. */
    void resume() {
        if (!isPaused()) return;
        pausedScreen.close();
        getChildren().remove(pausedScreen);
        pausedScreen = null;
        modeIndicator.setPaused(false);
        showLoadingScreen(true);
        // The pause usually ends with a resize, so allocate buffers only once the size settles.
        scheduleResize();
    }

    boolean isPaused() {
        return pausedScreen != null;
    }

    /** Runs when a change of size or display scale is about to change {@link #renderPixels}. */
    void setOnRenderSizeChanged(Runnable handler) {
        renderSizeChangedHandler = java.util.Objects.requireNonNull(handler);
    }

    public InteractionLatency latency() { return fractalSurface.latency(); }

    boolean isLatencyIdle() {
        return !rendering && !resizePending && !panning && !linkedMovePending && !interactionRender.hasPendingRender();
    }

    String latencyFixture() {
        CompletedRender completed = fractalSurface.completedRender();
        if (completed == null) return "incomplete";
        var request = completed.frame().request();
        return "width=" + request.width() + "; height=" + request.height()
                + "; viewport=" + request.viewport() + "; iterations=" + request.maxIterations();
    }

    /**
     * Switches to another fractal at the view it was last left at, when that view is
     * still renderable at the current size; otherwise, and when the active fractal is
     * selected again, at its home view.
     */
    public void setFractal(FractalPreset preset) {
        Viewport remembered = preset == scene.fractal() ? null : rememberedViews.get(preset);
        switchFractal(preset, scene.juliaParameters(), remembered);
    }

    /** The last view of every fractal, including the active one, for saving across restarts. */
    Map<FractalPreset, Viewport> fractalViews() {
        Map<FractalPreset, Viewport> views = new EnumMap<>(FractalPreset.class);
        views.putAll(rememberedViews);
        views.put(scene.fractal(), camera.viewport());
        return views;
    }

    /** Installs views saved by an earlier run; the active fractal keeps its restored scene view. */
    void restoreFractalViews(Map<FractalPreset, Viewport> views) {
        views.forEach((preset, viewport) -> {
            if (preset != scene.fractal()) rememberedViews.put(preset, java.util.Objects.requireNonNull(viewport));
        });
    }

    /**
     * Opens the Julia set for an exact Mandelbrot point at Julia's initial view, as one
     * history step from the source scene. A selection taken from an earlier view is
     * ignored, so a stale menu command can never replace a newer scene.
     */
    void openJuliaAt(Viewport sourceViewport, PreciseComplex point) {
        openJulia(sourceViewport, point, false);
    }

    /**
     * Opens the Julia set for an exact Mandelbrot point at the source's exact scale,
     * centered on {@code z = c} for the rounded binary64 constant, where Julia's local
     * structure resembles the Mandelbrot set around {@code c}. Centering on the exact
     * selection instead would drift from {@code z = c} by up to half a ULP of {@code c},
     * many screens away at deep zoom.
     */
    void openJuliaAtSameZoom(Viewport sourceViewport, PreciseComplex point) {
        openJulia(sourceViewport, point, true);
    }

    private void openJulia(Viewport sourceViewport, PreciseComplex point, boolean sameZoom) {
        dismissContextMenu();
        if (scene.fractal() != FractalPreset.MANDELBROT || !camera.viewport().equals(sourceViewport)) return;
        JuliaParameters julia = JuliaParameters.nearest(point);
        Viewport destination = sameZoom ? sourceViewport.withSuppliedValues(new PreciseComplex(
                new BigDecimal(julia.real()), new BigDecimal(julia.imaginary())), sourceViewport.scaleExact()) : null;
        switchFractal(FractalPreset.JULIA, julia, destination);
    }

    /**
     * A {@code null} destination opens the preset's initial view, as does a destination
     * beyond the preset's precision limit at the current render size.
     */
    private void switchFractal(FractalPreset preset, JuliaParameters juliaParameters, Viewport destination) {
        dismissContextMenu();
        int width = (int) getWidth();
        int height = (int) getHeight();

        if (width < 2 || height < 2) {
            return;
        }

        recordBeforeReplacement();
        stopColorCyclingForSceneChange();
        cancelSceneInteraction();
        renderController.cancelCurrent();
        showLoadingScreen(true);
        rememberProjectScene();
        rememberedViews.put(scene.fractal(), camera.viewport());
        resizeKeepsExplorerFrame = false;
        camera.setPreset(preset, width, height);
        if (destination != null && camera.canGoTo(destination, renderGridWidth(), renderGridHeight())) {
            camera.goTo(destination, width, height, renderGridWidth(), renderGridHeight());
        }
        scene = scene.withFractal(preset, camera.viewport()).withJuliaParameters(juliaParameters);
        resetPriority();
        recalculate();
        linkedMoveSettled(false, LinkedNavigation.Step.REPLACEMENT);
    }

    /** The exact coordinate displayed at a canvas point, or {@code null} before layout. */
    PreciseComplex coordinateAt(double x, double y) {
        double width = fractalSurface.getWidth();
        double height = fractalSurface.getHeight();
        if ((int) width < 2 || (int) height < 2) return null;
        return camera.pointAt(x, y, width, height, renderGridWidth(), renderGridHeight());
    }

    List<FractalContextMenu.Command> contextCommands(Point2D point) {
        var copy = new FractalContextMenu.Command(
                FractalContextMenu.COPY_COORDINATES_AND_ZOOM, this::copyCoordinatesAndZoom);
        if (point == null || scene.fractal() != FractalPreset.MANDELBROT) return List.of(copy);
        Viewport source = camera.viewport();
        PreciseComplex selected = coordinateAt(point.getX(), point.getY());
        if (selected == null) return List.of(copy);
        return List.of(copy,
                new FractalContextMenu.Command(OPEN_JULIA_SET_HERE, () -> openJuliaAt(source, selected)),
                new FractalContextMenu.Command(OPEN_JULIA_SET_AT_SAME_ZOOM,
                        () -> openJuliaAtSameZoom(source, selected)));
    }

    /**
     * A destination is a scene replacement, including cancellation of queued gestures.
     * It is refused with an explanation when a linked view cannot show it.
     */
    public void goTo(Viewport destination) {
        int width = (int) getWidth();
        int height = (int) getHeight();
        if (width < 2 || height < 2 || !linkAcceptsDestination(destination)) return;
        recordBeforeReplacement();
        camera.goTo(destination, width, height, renderGridWidth(), renderGridHeight());
        dismissContextMenu();
        stopColorCyclingForSceneChange();
        cancelSceneInteraction();
        renderController.cancelCurrent();
        showLoadingScreen(true);
        scene = scene.withViewport(camera.viewport());
        resetPriority();
        recalculate();
    }

    /** Go to Coordinates text for the live view, rounded against its actual render grid. */
    CoordinateText coordinateText() {
        Viewport viewport = camera.viewport();
        BigDecimal zoom = camera.defaultViewport(Math.max(2, (int) getWidth()), Math.max(2, (int) getHeight()))
                .scaleExact().divide(viewport.scaleExact(), viewport.mathContext());
        return CoordinateText.of(viewport, renderGridWidth(), renderGridHeight(), zoom);
    }

    /** Go to Coordinates against the live view; see {@link CoordinateEditor}. */
    CoordinateEditor coordinateEditor() {
        return new CoordinateEditor() {
            @Override public int invalidField(CoordinateText shown, String real, String imaginary, String zoom) {
                return resolveCoordinates(shown, real, imaginary, zoom).invalidField();
            }

            @Override public int submit(CoordinateText shown, String real, String imaginary, String zoom) {
                var resolved = resolveCoordinates(shown, real, imaginary, zoom);
                if (resolved.destination() != null) {
                    // An untouched zoom keeps the exact scale and only moves the center;
                    // a new zoom replaces the view like a bookmark.
                    Viewport destination = resolved.destination();
                    if (resolved.target().zoom() == null)
                        setCenter(destination.center().real(), destination.center().imaginary());
                    else goTo(destination);
                }
                return resolved.invalidField();
            }
        };
    }

    /** A resolved Go to request: a destination to apply, none for a no-op, or an invalid field. */
    private record ResolvedCoordinates(int invalidField, CoordinateTarget target, Viewport destination) {
        static ResolvedCoordinates invalid(int field) { return new ResolvedCoordinates(field, null, null); }
    }

    // Everything that can fail runs here, before any scene mutation.
    private ResolvedCoordinates resolveCoordinates(CoordinateText shown, String real, String imaginary, String zoom) {
        int invalid = CoordinateTarget.invalidField(shown, real, imaginary, zoom);
        if (invalid != 0) return ResolvedCoordinates.invalid(invalid);
        try {
            CoordinateTarget target = CoordinateTarget.parse(shown, real, imaginary, zoom);
            int width = (int) getWidth();
            int height = (int) getHeight();
            if (target.unchanged() || width < 2 || height < 2) return new ResolvedCoordinates(0, target, null);
            Viewport destination = camera.destination(
                    target.center(camera.viewport().center()), target.zoom(), width, height);
            if (!camera.canGoTo(destination, renderGridWidth(), renderGridHeight()) || !linkAccepts(destination))
                return ResolvedCoordinates.invalid(3);
            return new ResolvedCoordinates(0, target, destination);
        } catch (RuntimeException error) {
            System.getLogger(FractalView.class.getName())
                    .log(System.Logger.Level.WARNING, "Cannot resolve Go to Coordinates", error);
            return ResolvedCoordinates.invalid(3);
        }
    }

    // The actual render grid; before the first render, the grid this window will render.
    private int renderGridWidth() {
        int rendered = fractalSurface.renderWidth();
        return rendered >= 2 ? rendered : fractalSurface.renderWidthFor(Math.max(2, (int) getWidth()));
    }

    private int renderGridHeight() {
        int rendered = fractalSurface.renderHeight();
        return rendered >= 2 ? rendered : fractalSurface.renderHeightFor(Math.max(2, (int) getHeight()));
    }

    private void dismissContextMenu() {
        if (contextMenu != null) contextMenu.hide();
    }

    private void copyCoordinatesAndZoom() {
        ClipboardContent content = new ClipboardContent();
        content.putString(coordinateText().clipboard());
        Clipboard.getSystemClipboard().setContent(content);
    }

    public void resetView() {
        dismissContextMenu();
        int width = (int) getWidth();
        int height = (int) getHeight();

        if (width < 2 || height < 2 || !linkAcceptsDestination(camera.defaultViewport(width, height))) {
            return;
        }

        recordBeforeReplacement();
        stopColorCyclingForSceneChange();
        cancelSceneInteraction();
        renderController.cancelCurrent();
        showLoadingScreen(true);
        camera.reset(width, height);
        scene = scene.withViewport(camera.viewport());
        resetPriority();
        fractalSurface.showPreview(camera.viewport());
        recalculate();
    }

    /** Menu and keyboard zoom use the same precision limits as pointer gestures. */
    public void zoom(boolean in) {
        dismissContextMenu();
        int width = (int) getWidth();
        int height = (int) getHeight();
        int renderWidth = fractalSurface.renderWidth();
        int renderHeight = fractalSurface.renderHeight();
        if (width < 2 || height < 2 || renderWidth < 2 || renderHeight < 2) {
            return;
        }
        double centerX = (width - 1) / 2.0;
        double centerY = (height - 1) / 2.0;
        boolean changed = in
                ? moveCamera(() -> camera.zoomIn(centerX, centerY, width, height, renderWidth, renderHeight))
                : zoomOutCamera(() -> camera.zoomOut(centerX, centerY, width, height),
                        centerX, centerY, width, height);
        if (changed) {
            resetPriority();
            cameraChanged();
        }
    }

    public void setCenter(double centerReal, double centerImaginary) {
        dismissContextMenu();
        int width = (int) getWidth();
        int height = (int) getHeight();

        if (width < 2 || height < 2) {
            return;
        }

        if (!moveCamera(() -> camera.setCenter(centerReal, centerImaginary, width, height))) {
            viewportChangedHandler.accept(camera.viewport());
            return;
        }

        stopColorCyclingForSceneChange();
        resetPriority();
        cameraChanged();
    }

    public void setCenter(BigDecimal centerReal, BigDecimal centerImaginary) {
        dismissContextMenu();
        int width = (int) getWidth();
        int height = (int) getHeight();

        if (width < 2 || height < 2) {
            return;
        }

        if (!moveCamera(() -> camera.setCenter(
                new com.shangin.fractal.math.PreciseComplex(centerReal, centerImaginary),
                width, height))) {
            viewportChangedHandler.accept(camera.viewport());
            return;
        }

        stopColorCyclingForSceneChange();
        resetPriority();
        cameraChanged();
    }


    private void configurePalette(PalettePreset preset) {
        Palette palette = preset.palette();
        fractalSurface.setPreviewBackground(palette);
    }

    private void configurePalette(List<ColorStop> stops) {
        fractalSurface.setPreviewBackground(GradientPalette.cached(stops));
    }

    public void setPalette(PalettePreset preset) {
        dismissContextMenu();
        ColoringSettings settings = new ColoringSettings(
                preset, preset.stops(), scene.coloring().colorScale(), scene.coloring().offset(),
                scene.coloring().histogramColoring(), scene.coloring().orbitTrap(),
                preset.interiorColor());
        boolean mapOpen = juliaExplorer != null;
        changeScene(scene.withColoring(settings));
        colorCycleOffset = settings.offset();
        configurePalette(preset);
        renderPaletteChange(settings, mapOpen);
    }

    void setIterations(IterationSettings settings) {
        dismissContextMenu();
        changeScene(scene.withIterations(settings));
        renderController.cancelCurrent();
        fractalSurface.invalidateRefinement();
        recalculate();
    }

    void setJuliaExplorer(JuliaExplorer explorer) {
        if (explorer == null && juliaExplorer != null) {
            resizeKeepsExplorerFrame |= resizePending;
            navigationKeepsExplorerFrame |= hasDeferredNavigationRender();
        }
        juliaExplorer = explorer;
        renderController.setExplorerRecovery(explorer == null ? null : this::recoverExplorerOnCpu);
        modeIndicator.setJuliaExplorerOpen(explorer != null);
    }

    private void recoverExplorerOnCpu() {
        switchExplorerToCpu();
        retryJuliaExplorer();
    }

    private void switchExplorerToCpu() {
        explorerOnCpu = true;
        JuliaParameters point = juliaExplorer.stopAtVisiblePoint();
        if (!scene.juliaParameters().equals(point)) commitExplorerPoint(point);
    }

    void retryJuliaExplorer() {
        renderController.cancelCurrent();
        recalculate(true);
    }

    private void rememberProjectScene() {
        if (juliaVideoExport != null && scene.fractal() == FractalPreset.JULIA && supportsJuliaExplorer()) {
            juliaProjects.remember(sceneSnapshot());
        }
    }

    void applyProjectScene(FractalScene replacement) {
        if (!supportsJuliaExplorer(replacement, false) && !supportsJuliaExplorer(replacement, true)) {
            throw new IllegalArgumentException("This project cannot be explored at the current window size.");
        }
        applyScene(replacement);
    }

    /** Whether the parameter map can open for the current scene, on the GPU or on the CPU. */
    boolean supportsJuliaExplorer() {
        FractalScene current = sceneSnapshot();
        return supportsJuliaExplorer(current, false) || supportsJuliaExplorer(current, true);
    }

    /** Whether the open map's engine supports the candidate scene. */
    private boolean supportsJuliaExplorer(FractalScene candidate) {
        return supportsJuliaExplorer(candidate, explorerOnCpu);
    }

    private boolean supportsJuliaExplorer(FractalScene candidate, boolean cpu) {
        if (fractalSurface.renderWidth() < 2 || fractalSurface.renderHeight() < 2) return false;
        return supportsJuliaExplorer(candidate,
                new RenderTarget(fractalSurface.renderWidth(), fractalSurface.renderHeight()),
                camera.defaultViewport((int) getWidth(), (int) getHeight()), false, cpu);
    }

    private boolean supportsJuliaExplorer(FractalScene candidate, RenderTarget target, Viewport defaultViewport,
                                          boolean preserveIterationLimit, boolean cpu) {
        return cpu ? renderController.supportsJuliaExplorerOnCpu(candidate, target, defaultViewport, preserveIterationLimit)
                : renderController.supportsJuliaExplorer(candidate, target, defaultViewport, preserveIterationLimit);
    }

    /**
     * Starts the opened map: on the GPU, in the Julia GPU mode, when the kernel supports the
     * view; otherwise on the CPU, keeping the frame on screen until the first gesture.
     */
    void startJuliaExplorerRender() {
        explorerOnCpu = !supportsJuliaExplorer(sceneSnapshot(), false);
        if (explorerOnCpu) return;
        renderController.setJuliaGpu(true);
        renderExplorerPoint(sceneSnapshot().juliaParameters());
    }

    /** Whether the latest parameter map renders on the CPU. */
    boolean explorerOnCpu() {
        return explorerOnCpu;
    }

    void observeExplorerFrame(JuliaFramePacing pacing) {
        fractalSurface.observeJuliaFrame(pacing);
    }

    JuliaParameters displayedJuliaPoint() {
        return fractalSurface.displayedJuliaPoint();
    }

    boolean showsApproximateJuliaPoint(JuliaParameters point) {
        return fractalSurface.showsApproximateJuliaPoint(point);
    }

    boolean showsExplorerPoint(JuliaParameters point) {
        return renderController.showsExplorerFrame(sceneSnapshot().withJuliaParameters(point));
    }

    void renderExplorerPoint(JuliaParameters point) {
        if (!isJuliaVideoPreviewActive()) stopColorCyclingForSceneChange();
        renderController.cancelCurrent();
        var target = new RenderTarget(fractalSurface.renderWidth(), fractalSurface.renderHeight(), renderPriority);
        var defaultViewport = camera.defaultViewport((int) getWidth(), (int) getHeight());
        FractalScene pointScene = sceneSnapshot().withJuliaParameters(point);
        if (explorerOnCpu) renderController.renderJuliaExplorerPointOnCpu(pointScene, target, defaultViewport);
        else renderController.renderJuliaExplorerPoint(pointScene, target, defaultViewport);
    }

    /** Replaces a transient keyframe or video preview frame with the unchanged, committed Julia scene. */
    void restoreAfterJuliaVideoPreview() {
        if (scene.fractal() != FractalPreset.JULIA || hasPendingMainViewRender()) return;
        if (explorerOnCpu) renderSettledExplorerPoint();
        else {
            renderController.cancelCurrent();
            recalculate(false, true);
        }
    }

    /**
     * Cancels a map frame in flight without rendering another, because a main-window render that
     * waits to start (a resize or deferred navigation) replaces it. A main-view render in flight
     * is kept.
     */
    void cancelExplorerPointForPendingMainViewRender() {
        if (rendering && (resizePending || hasDeferredNavigationRender())
                && !renderController.isRenderingExplorerMainView()) {
            renderController.cancelCurrent();
        }
    }

    private boolean hasDeferredNavigationRender() {
        return interactionRender.hasPendingRender() || panning && panChanged || linkedMovePending;
    }

    /** A seek may need a boundary field before it can replace the previous transient frame. */
    void cancelExplorerPointForSeek() {
        if (rendering && !hasPendingMainViewRender()) renderController.cancelCurrent();
    }

    boolean hasPendingMainViewRender() {
        return resizePending || hasDeferredNavigationRender() || renderController.isRenderingExplorerMainView();
    }

    void commitExplorerPoint(JuliaParameters point) {
        changeScene(sceneSnapshot().withJuliaParameters(point));
    }

    /**
     * Records the map's settled point. The map has shown approximate frames, so the exact CPU
     * frame of the point (with the selected display quality) renders next; the last map frame
     * stays on screen until then.
     */
    void settleExplorerPoint(JuliaParameters point) {
        commitExplorerPoint(point);
        if (scene.fractal() != FractalPreset.JULIA) return;
        pendingExactPoint = point;
        // A queued resize or navigation renders the point exactly itself, at its own view.
        if (resizePending || hasDeferredNavigationRender()) renderController.cancelCurrent();
        else renderSettledExplorerPoint();
    }

    private void renderSettledExplorerPoint() {
        renderController.cancelCurrent();
        fractalSurface.invalidateRefinement();
        settlingExplorer = true;
        try {
            recalculate();
        } finally {
            settlingExplorer = false;
        }
    }

    /** Whether the committed Julia point still waits for its exact frame and no new gesture replaced it. */
    private boolean awaitsExactPoint() {
        return pendingExactPoint != null && scene.fractal() == FractalPreset.JULIA
                && pendingExactPoint.equals(scene.juliaParameters())
                && (juliaExplorer == null || !juliaExplorer.isEditing());
    }

    void setJuliaParameters(JuliaParameters parameters) {
        dismissContextMenu();
        changeScene(scene.withActiveJuliaParameters(parameters));
        if (scene.fractal().usesJuliaParameters()) {
            renderController.cancelCurrent();
            fractalSurface.invalidateRefinement();
            recalculate();
        }
    }

    /** The fern and L-systems have no iteration limit; the badge shows the number of points or lines. */
    private void showIterations(int iterations) {
        switch (scene.fractal()) {
            case BARNSLEY_FERN_V1 -> modeIndicator.setPoints(scene.fernParameters().points());
            case L_SYSTEM_V1 -> modeIndicator.setLines(scene.lSystemParameters().lines());
            default -> modeIndicator.setIterations(iterations);
        }
    }

    void setNovaParameters(NovaParameters parameters) {
        dismissContextMenu();
        changeScene(scene.withNovaParameters(parameters));
        if (scene.fractal() == FractalPreset.NOVA_CUBIC_V1) {
            renderController.cancelCurrent();
            fractalSurface.invalidateRefinement();
            recalculate();
        }
    }

    void setLyapunovParameters(LyapunovParameters parameters) {
        dismissContextMenu();
        changeScene(scene.withLyapunovParameters(parameters));
        if (scene.fractal() == FractalPreset.LYAPUNOV_V1) {
            renderController.cancelCurrent();
            fractalSurface.invalidateRefinement();
            recalculate();
        }
    }

    void setFernParameters(FernParameters parameters) {
        dismissContextMenu();
        changeScene(scene.withFernParameters(parameters));
        if (scene.fractal() == FractalPreset.BARNSLEY_FERN_V1) {
            renderController.cancelCurrent();
            fractalSurface.invalidateRefinement();
            recalculate();
        }
    }

    void setLSystemParameters(LSystemParameters parameters) {
        dismissContextMenu();
        changeScene(scene.withLSystemParameters(parameters));
        if (scene.fractal() == FractalPreset.L_SYSTEM_V1) {
            renderController.cancelCurrent();
            fractalSurface.invalidateRefinement();
            recalculate();
        }
    }

    public void setPaletteStops(List<ColorStop> stops) {
        setPaletteStops(stops, scene.coloring().interiorColor());
    }

    /**
     * Applies an edited palette: its stops and interior color. The frame is recolored without
     * being calculated again when the coloring allows it.
     */
    public void setPaletteStops(List<ColorStop> stops, int interiorColor) {
        dismissContextMenu();
        ColoringSettings current = scene.coloring();
        ColoringSettings settings = new ColoringSettings(
                current.palette(), stops, current.colorScale(), current.offset(),
                current.histogramColoring(), current.orbitTrap(), interiorColor);
        boolean mapOpen = juliaExplorer != null;
        changeScene(scene.withColoring(settings));
        configurePalette(stops);
        renderPaletteChange(settings, mapOpen);
    }

    private void renderPaletteChange(ColoringSettings settings, boolean mapOpen) {
        renderController.cancelRecolor();
        // Any exact CPU render still running starts again with the palette, also with a map open.
        if (renderController.isRenderingCpuFrame()) {
            restartCpuFrame(settings);
        } else if (mapOpen || awaitsExactPoint() || settings.histogramColoring()
                || settings.orbitTrap() != OrbitTrap.NONE) {
            renderController.cancelCurrent();
            fractalSurface.invalidateRefinement();
            recalculate();
        } else {
            renderController.recolor(settings, () -> sceneChangedHandler.accept(sceneSnapshot()));
        }
    }

    /**
     * Starts the unfinished CPU frame again with the scene's new palette, reusing its base and
     * antialiasing samples, so no tile of the previous palette follows. The view did not move,
     * so the frame keeps its iteration limit, which a resize may have preserved, and stays on
     * the CPU if a CPU parameter map put it there.
     */
    private void restartCpuFrame(ColoringSettings settings) {
        renderController.keepIterationLimit(sceneSnapshot(),
                camera.defaultViewport((int) getWidth(), (int) getHeight()), true);
        renderController.cancelForPaletteChange(settings);
        recalculate(false, explorerOnCpu);
    }

    void resetColorsToDefaults() {
        stopColorCyclingForSceneChange();
        ColoringSettings defaults = new ColoringSettings(PalettePreset.ICE);
        changeScene(scene.withColoring(defaults));
        colorCycleOffset = defaults.offset();
        configurePalette(defaults.paletteStops());
        renderController.cancelRecolor();
        renderController.cancelCurrent();
        fractalSurface.invalidateRefinement();
        recalculate();
    }

    public void setOrbitTrap(OrbitTrap orbitTrap) {
        stopColorCyclingForSceneChange();
        ColoringSettings current = scene.coloring();
        changeScene(scene.withColoring(new ColoringSettings(
                current.palette(), current.paletteStops(), current.colorScale(), current.offset(),
                current.histogramColoring(), orbitTrap, current.interiorColor())));
        renderController.cancelCurrent();
        fractalSurface.invalidateRefinement();
        recalculate();
    }

    public void setColorCycling(boolean enabled) {
        dismissContextMenu();
        if (enabled && (scene.coloring().histogramColoring()
                || scene.coloring().orbitTrap() != OrbitTrap.NONE)) {
            colorCycling = false;
            renderController.cancelRecolor();
            renderController.setColorCycling(false, scene.coloring());
            colorCyclingStoppedHandler.run();
            return;
        }
        if (!enabled) {
            colorCycling = false;
            lastCycleTick = 0L;
            renderController.cancelRecolor();
            renderController.setColorCycling(false, scene.coloring());
            colorCycleOffset = scene.coloring().offset();
            return;
        }
        colorCycling = true;
        renderController.setColorCycling(true, scene.coloring());
        colorCycleOffset = scene.coloring().offset();
        lastCycleTick = 0L;
    }

    public void setHistogramColoring(boolean enabled) {
        stopColorCyclingForSceneChange();
        ColoringSettings current = scene.coloring();
        ColoringSettings settings = new ColoringSettings(
                current.palette(), current.paletteStops(), current.colorScale(), current.offset(),
                enabled, current.orbitTrap(), current.interiorColor());
        changeScene(scene.withColoring(settings));
        renderController.cancelCurrent();
        fractalSurface.invalidateRefinement();
        recalculate();
    }

    public void setOnColorCyclingStopped(Runnable handler) {
        colorCyclingStoppedHandler = java.util.Objects.requireNonNull(handler);
    }

    private void stopColorCyclingForSceneChange() {
        dismissContextMenu();
        if (!colorCycling) {
            return;
        }
        colorCycling = false;
        lastCycleTick = 0L;
        renderController.cancelRecolor();
        renderController.setColorCycling(false, scene.coloring());
        colorCycleOffset = scene.coloring().offset();
        colorCyclingStoppedHandler.run();
    }

    void pauseColorCycleForJuliaVideoPreview() {
        if (!colorCycling) return;
        renderController.cancelRecolor();
        colorCycleOffset = scene.coloring().offset();
        lastCycleTick = 0L;
    }

    private boolean isJuliaVideoPreviewActive() {
        return juliaExplorer != null && juliaExplorer.showsTransientPathFrame();
    }

    private void advanceColorCycle(long now) {
        if (!colorCycling || rendering || colorCyclePaused || !fractalSurface.hasCompletedFrame()
                || isJuliaVideoPreviewActive() || juliaExplorer != null && juliaExplorer.isEditing()) {
            lastCycleTick = 0L;
            return;
        }
        if (lastCycleTick == 0L) {
            lastCycleTick = now;
            return;
        }
        double elapsedSeconds = (now - lastCycleTick) / 1_000_000_000.0;
        lastCycleTick = now;
        double offset = (colorCycleOffset
                + elapsedSeconds * 2.0 / COLOR_CYCLE_SECONDS) % 2.0;
        colorCycleOffset = offset;
        ColoringSettings settings = new ColoringSettings(
                scene.coloring().palette(), scene.coloring().paletteStops(),
                scene.coloring().colorScale(), offset,
                scene.coloring().histogramColoring(), scene.coloring().orbitTrap(),
                scene.coloring().interiorColor());
        if (now - lastRecolorTick >= RECOLOR_INTERVAL_NANOS) {
            lastRecolorTick = now;
            renderController.recolor(settings, () -> {
                if (hasSameAnimationBase(scene.coloring(), settings)) {
                    scene = scene.withColoring(settings);
                    history.replaceCurrent(sceneSnapshot());
                }
            });
        }
    }

    private static boolean hasSameAnimationBase(
            ColoringSettings current,
            ColoringSettings applied
    ) {
        return current.palette() == applied.palette()
                && current.paletteStops().equals(applied.paletteStops())
                && Double.compare(current.colorScale(), applied.colorScale()) == 0
                && current.histogramColoring() == applied.histogramColoring()
                && current.orbitTrap() == applied.orbitTrap()
                && current.interiorColor() == applied.interiorColor();
    }

    private void renderingChanged(boolean active) {
        rendering = active;
        if (active) {
            lastCycleTick = 0L;
            colorCycleOffset = scene.coloring().offset();
            colorCyclePaused = true;
        } else {
            colorCyclePaused = false;
            // An ordinary GPU render can complete on the CPU if the runtime refuses the job.
            if (juliaExplorer != null && !explorerOnCpu && !renderController.juliaGpu()) {
                explorerOnCpu = true;
            }
        }
        renderingChangedHandler.accept(active);
    }

    public void setInteractiveRenderMode(InteractiveRenderMode renderMode) {
        setAntialiasSettings(new AntialiasSettings(renderMode, scene.antialiasing().deepZoomRenderMode()));
    }

    /** Applies the standard and deep zoom presentations as one undoable scene change. */
    /**
     * Applies the scene's render settings from Settings as one scene change, so one undo
     * step restores both and only one render restarts. Unchanged settings do nothing.
     */
    void setRenderSettings(IterationSettings iterations, AntialiasSettings antialiasing) {
        java.util.Objects.requireNonNull(iterations);
        java.util.Objects.requireNonNull(antialiasing);
        boolean iterationsChanged = !iterations.equals(scene.iterations());
        if (!iterationsChanged && antialiasing.equals(scene.antialiasing())) return;
        stopColorCyclingForSceneChange();
        changeScene(scene.withIterations(iterations).withAntialiasing(antialiasing));
        renderController.cancelCurrent();
        // New iteration limits change exact pixels; antialiasing alone keeps the base frame.
        if (iterationsChanged) fractalSurface.invalidateRefinement();
        recalculate();
    }

    public void setAntialiasSettings(AntialiasSettings antialiasing) {
        java.util.Objects.requireNonNull(antialiasing);
        if (antialiasing.equals(scene.antialiasing())) return;
        stopColorCyclingForSceneChange();
        changeScene(scene.withAntialiasing(antialiasing));
        renderController.cancelCurrent();
        recalculate();
    }

    /**
     * Switches the display-only wide navigation preview. It is not part of the scene: it
     * changes no exact pixels, history, completion or export, so it does not restart rendering.
     */
    public void setWidePreviewEnabled(boolean enabled) {
        WidePreviewSettings current = widePreviewSettings();
        setWidePreviewSettings(new WidePreviewSettings(enabled, current.extent(), current.pixelStep(),
                current.sampleLimit(), current.workMillis()));
    }

    public void setWidePreviewSettings(WidePreviewSettings settings) {
        renderController.setWidePreviewSettings(settings);
    }

    public WidePreviewSettings widePreviewSettings() {
        return renderController.widePreviewSettings();
    }

    public boolean widePreviewEnabled() {
        return renderController.widePreviewSettings().enabled();
    }

    public void setOnRenderingChanged(Consumer<Boolean> handler) {
        renderingChangedHandler = java.util.Objects.requireNonNull(handler);
    }

    public void setOnRenderError(Consumer<Throwable> handler) {
        renderController.setOnRenderError(handler);
    }

    private void configureResize() {
        resizeRender.setOnFinished(event -> {
            layout();
            if (resizePending) {
                resizeAndRender();
            }
        });

        widthProperty().addListener(
                (observable, oldValue, newValue)
                        -> scheduleResize());

        heightProperty().addListener(
                (observable, oldValue, newValue)
                        -> scheduleResize());
    }

    private void configureZoom() {
        setOnScrollStarted(event -> {
            continuousGesture = true;
            trackpadScrollActive = true;
            event.consume();
        });

        setOnScrollFinished(event -> {
            latency().boundary("scroll_finished");
            trackpadScrollActive = false;
            continuousGesture = false;
            interactionRender.finish();
            recordNavigation();
            event.consume();
        });

        setOnScroll(event -> {
            latency().input("scroll");
            if (trackpadScrollActive || event.isInertia() || event.getDeltaX() != 0.0) {
                panByTrackpadScroll(event);
                event.consume();
                return;
            }

            double x = event.getX();
            double y = event.getY();

            double surfaceWidth = fractalSurface.getWidth();
            double surfaceHeight = fractalSurface.getHeight();

            int logicalWidth = (int) surfaceWidth;
            int logicalHeight = (int) surfaceHeight;

            int renderWidth = fractalSurface.renderWidth();
            int renderHeight = fractalSurface.renderHeight();

            if (logicalWidth < 2 || logicalHeight < 2 || renderWidth < 2 || renderHeight < 2) {
                return;
            }

            double deltaY = event.getDeltaY();

            if (deltaY == 0.0) {
                return;
            }

            boolean changed = deltaY > 0
                    ? moveCamera(() -> camera.zoomIn(x, y, logicalWidth, logicalHeight, renderWidth, renderHeight))
                    : zoomOutCamera(() -> camera.zoomOut(x, y, logicalWidth, logicalHeight),
                            x, y, logicalWidth, logicalHeight);

            if (!changed) {
                event.consume();
                return;
            }

            renderPriority = new RenderPriority(
                    Math.clamp(x / surfaceWidth, 0.0, 1.0),
                    Math.clamp(y / surfaceHeight, 0.0, 1.0));

            cameraChanged();
            event.consume();
        });
    }

    private void panByTrackpadScroll(javafx.scene.input.ScrollEvent event) {
        int width = (int) getWidth();
        int height = (int) getHeight();

        if (width < 2 || height < 2
                || (event.getDeltaX() == 0.0 && event.getDeltaY() == 0.0)) {
            return;
        }

        Viewport sourceViewport = camera.viewport();
        if (!moveCamera(() -> camera.pan(event.getDeltaX(), event.getDeltaY(), width, height))) {
            return;
        }

        if (trackpadPanSourceViewport == null) {
            trackpadPanSourceViewport = sourceViewport;
            cancelNavigationRender();
            renderController.cancelCurrent();
            colorCyclePaused = true;
        }

        stopColorCyclingForSceneChange();
        resetPriority();
        fractalSurface.showPreview(camera.viewport());
        linkedMoveShown();
        interactionRender.requestPanRender();
    }

    private void finishInteraction(boolean preserveIterationLimit) {
        if (trackpadPanSourceViewport != null) {
            snapToRenderGrid(trackpadPanSourceViewport);
            trackpadPanSourceViewport = null;
        }

        renderAfterNavigation(preserveIterationLimit);
    }

    private void renderAfterNavigation(boolean preserveIterationLimit) {
        boolean keepExplorerFrame = navigationKeepsExplorerFrame;
        navigationKeepsExplorerFrame = false;
        recalculate(preserveIterationLimit, keepExplorerFrame);
    }

    private void configureTrackpadGestures() {
        setOnZoomStarted(event -> {
            continuousGesture = true;
            interactionRender.zoomStarted();
            event.consume();
        });

        setOnZoomFinished(event -> {
            latency().boundary("pinch_finished");
            continuousGesture = false;
            interactionRender.zoomFinished();
            recordNavigation();
            event.consume();
        });

        setOnZoom(event -> {
            latency().input("pinch");
            double surfaceWidth = fractalSurface.getWidth();
            double surfaceHeight = fractalSurface.getHeight();
            int logicalWidth = (int) surfaceWidth;
            int logicalHeight = (int) surfaceHeight;
            int renderWidth = fractalSurface.renderWidth();
            int renderHeight = fractalSurface.renderHeight();

            if (logicalWidth < 2 || logicalHeight < 2
                    || renderWidth < 2 || renderHeight < 2) {
                return;
            }

            double zoomFactor = event.getZoomFactor();
            if (!Double.isFinite(zoomFactor) || zoomFactor <= 0.0) {
                return;
            }

            BooleanSupplier pinch = () -> camera.zoomBy(
                    event.getX(),
                    event.getY(),
                    1.0 / zoomFactor,
                    logicalWidth,
                    logicalHeight,
                    renderWidth,
                    renderHeight
            );
            boolean changed = zoomFactor >= 1.0 ? moveCamera(pinch)
                    : zoomOutCamera(pinch, event.getX(), event.getY(), logicalWidth, logicalHeight);

            if (changed) {
                renderPriority = new RenderPriority(
                        Math.clamp(event.getX() / surfaceWidth, 0.0, 1.0),
                        Math.clamp(event.getY() / surfaceHeight, 0.0, 1.0)
                );
                cameraChanged();
            }

            event.consume();
        });

        setOnSwipeLeft(event -> {
            panBySwipe(-SWIPE_PAN_FRACTION, 0.0);
            event.consume();
        });
        setOnSwipeRight(event -> {
            panBySwipe(SWIPE_PAN_FRACTION, 0.0);
            event.consume();
        });
        setOnSwipeUp(event -> {
            panBySwipe(0.0, -SWIPE_PAN_FRACTION);
            event.consume();
        });
        setOnSwipeDown(event -> {
            panBySwipe(0.0, SWIPE_PAN_FRACTION);
            event.consume();
        });
    }

    private void panBySwipe(double horizontalFraction, double verticalFraction) {
        int width = (int) getWidth();
        int height = (int) getHeight();
        int renderWidth = fractalSurface.renderWidth();
        int renderHeight = fractalSurface.renderHeight();

        if (width < 2 || height < 2 || renderWidth < 2 || renderHeight < 2) {
            return;
        }

        Viewport sourceViewport = camera.viewport();
        boolean changed = moveCamera(() -> camera.pan(
                horizontalFraction * width,
                verticalFraction * height,
                width,
                height
        ));

        if (!changed) {
            return;
        }

        stopColorCyclingForSceneChange();
        cancelNavigationRender();
        renderController.cancelCurrent();
        fractalSurface.showPreview(camera.viewport());
        snapToRenderGrid(sourceViewport);
        resetPriority();
        recalculate(true);
    }

    private void scheduleResize() {
        latency().input("resize");
        dismissContextMenu();
        resizePending = true;
        resizeKeepsExplorerFrame |= juliaExplorer != null || navigationKeepsExplorerFrame;
        recordScene();
        stopColorCyclingForSceneChange();
        cancelSceneInteraction();
        renderController.cancelCurrent();
        colorCyclePaused = true;
        resizeRender.playFromStart();
        requestLayout();
        renderSizeChangedHandler.run();
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        if (resizePending && fractalSurface.renderHeight() >= 2) {
            showResizePreview();
        }
    }

    private void showResizePreview() {
        int width = (int) getWidth();
        int height = (int) getHeight();
        if (width < 2 || height < 2) return;
        boolean home = camera.isDefaultView();
        if (home && homeFrameCompleted) {
            fractalSurface.showInitialResizePreview();
            return;
        }
        int oldHeight = fractalSurface.renderHeight();
        int newWidth = fractalSurface.renderWidthFor(width);
        int newHeight = fractalSurface.renderHeightFor(height);
        // The home view refits the new size; any other place keeps its sample spacing.
        // Until the home frame completes, the last frame still shows the place left for home.
        Viewport preview = home ? camera.defaultViewport(width, height)
                : camera.viewport().withSameSpacing(oldHeight, newHeight,
                        camera.viewport().imaginaryUnitsPerPixelExact(oldHeight).multiply(
                                BigDecimal.valueOf(newHeight - 1L), camera.viewport().mathContext()));
        fractalSurface.showResizePreview(preview, newWidth, newHeight);
    }

    private void resizeAndRender() {
        int width = (int) getWidth();
        int height = (int) getHeight();

        if (width < 2 || height < 2) {
            return;
        }

        // A new view has no render grid until its first size settles, so a scene chosen before that
        // is not in the history yet and the resize below would replace the scene it came from.
        if (!continuousGesture) history.record(sceneSnapshot());
        int oldRenderHeight = fractalSurface.renderHeight();
        boolean resizeDefaultView = camera.isDefaultView();
        if (oldRenderHeight >= 2) {
            showResizePreview();
        }
        fractalSurface.resizeBuffer(width, height);
        if (framing != null && framing.isVisible()) framing.requestLayout();
        camera.resize(width, height, oldRenderHeight, fractalSurface.renderHeight());
        resizePending = false;
        boolean keepExplorerFrame = resizeKeepsExplorerFrame;
        resizeKeepsExplorerFrame = false;
        resetPriority();
        resizingScene = true;
        try {
            recalculate(!resizeDefaultView, keepExplorerFrame);
        } finally {
            resizingScene = false;
        }
        if (linkedNavigation != null) linkedNavigation.resized();
    }

    private void recalculate() {
        recalculate(false);
    }

    private void recalculate(boolean preserveIterationLimit) {
        recalculate(preserveIterationLimit, false);
    }

    private void recalculate(boolean preserveIterationLimit, boolean keepExplorerFrame) {
        int logicalWidth = (int) getWidth();
        int logicalHeight = (int) getHeight();

        if (logicalWidth < 2 || logicalHeight < 2) {
            return;
        }

        int renderWidth = fractalSurface.renderWidth();
        int renderHeight = fractalSurface.renderHeight();

        if (renderWidth < 2 || renderHeight < 2) {
            return;
        }

        boolean adjusted = camera.moveToRenderable(logicalWidth, logicalHeight, renderWidth, renderHeight);
        // The preview on screen may still show the view that cannot be rendered.
        if (adjusted) fractalSurface.showPreview(camera.viewport());

        Viewport defaultViewport =
                camera.defaultViewport(
                        logicalWidth,
                        logicalHeight
                );

        RenderTarget target = new RenderTarget(renderWidth, renderHeight, renderPriority);
        scene = scene.withViewport(camera.viewport());
        if (juliaExplorer != null && scene.fractal() == FractalPreset.JULIA) {
            boolean supported = supportsJuliaExplorer(scene, target, defaultViewport, preserveIterationLimit, explorerOnCpu);
            if (!supported && !explorerOnCpu) {
                supported = supportsJuliaExplorer(scene, target, defaultViewport, preserveIterationLimit, true);
                if (supported) explorerOnCpu = true;
            }
            if (!supported) scene = scene.withJuliaParameters(juliaExplorer.stopAtVisiblePoint());
            // Replacing a failed preview with its exact frame is not a retry of playback.
            if (!settlingExplorer || !juliaExplorer.isPaused()) juliaExplorer.setPreviewSupported(supported);
        }
        if (resizingScene || restoringScene && adjusted) history.replaceCurrent(scene);
        else if (!restoringScene && !continuousGesture) history.record(scene);
        sceneChangedHandler.accept(scene);
        viewportChangedHandler.accept(scene.viewport());
        if (isPaused()) {
            renderController.keepIterationLimit(scene, defaultViewport, preserveIterationLimit);
            return;
        }

        JuliaExplorer explorer = juliaExplorer;
        // keepExplorerFrame: a resize or navigation requested while the map was open and
        // rendered after it closed belongs to that map, as does a closed map's settled point.
        if (awaitsExactPoint()
                || explorerOnCpu && (explorer != null || settlingExplorer || keepExplorerFrame)) {
            // The main view renders exactly on the CPU, even in the Julia GPU mode, with the
            // point on screen while the map is editing.
            FractalScene rendered = explorer != null && scene.fractal() == FractalPreset.JULIA
                    ? scene.withJuliaParameters(explorer.prepareForMainViewRender()) : scene;
            renderController.renderOnCpu(rendered, target, defaultViewport, preserveIterationLimit);
        } else if (explorer != null || keepExplorerFrame && scene.fractal() == FractalPreset.JULIA
                && renderController.juliaGpu()) {
            JuliaParameters point = explorer != null ? explorer.prepareForMainViewRender() : scene.juliaParameters();
            renderController.renderJuliaExplorerMainView(scene.withJuliaParameters(point), target, defaultViewport,
                    preserveIterationLimit, () -> {
                        if (explorer != null && explorer == juliaExplorer && !explorer.isPaused()) {
                            switchExplorerToCpu();
                        }
                    });
        } else {
            renderController.render(scene, target, defaultViewport, preserveIterationLimit);
        }
        // A restored scene reports itself, and a resize waits for the size of both views.
        if (!restoringScene && !resizingScene) {
            linkedMoveSettled(preserveIterationLimit, continuousGesture
                    ? LinkedNavigation.Step.GESTURE : LinkedNavigation.Step.NAVIGATION);
        }
    }

    void setLinkedNavigation(LinkedNavigation navigation) {
        linkedNavigation = java.util.Objects.requireNonNull(navigation);
    }

    boolean isResizePending() {
        return resizePending;
    }

    /**
     * Where this view would follow a move of {@code source}, or empty if either view could not
     * show its place: the cameras check coordinates, the render backends also formula and
     * coloring, as in {@link #applyScene}. Changes nothing.
     */
    Optional<Viewport> linkedDestinationFrom(FractalView source, Viewport proposal) {
        RenderTarget sourceGrid = source.renderGrid();
        RenderTarget grid = renderGrid();
        return camera.linkedDestinationFrom(source.camera, proposal, sourceGrid, grid)
                .filter(destination -> source.renderController.supports(source.scene.withViewport(proposal), sourceGrid)
                        && renderController.supports(scene.withViewport(destination), grid));
    }

    private RenderTarget renderGrid() {
        return new RenderTarget(renderGridWidth(), renderGridHeight());
    }

    private boolean linkAccepts(Viewport proposal) {
        return linkedNavigation == null || linkedNavigation.accepts(this, proposal);
    }

    /** As {@link #linkAccepts}, for a chosen destination, whose refusal is explained. */
    private boolean linkAcceptsDestination(Viewport destination) {
        if (linkAccepts(destination)) return true;
        linkedNavigation.refused();
        return false;
    }

    /** Applies a camera change unless this or a linked view cannot show it; then nothing changes. */
    private boolean moveCamera(BooleanSupplier change) {
        Viewport before = camera.viewport();
        if (!change.getAsBoolean()) return false;
        if (staysRenderable(before, camera.viewport()) && linkAccepts(camera.viewport())) return true;
        camera.moveTo(before);
        return false;
    }

    /**
     * Zooming out can bring in coordinates that need more precision, for example the critical point
     * of Burning Ship Julia. Refusing that step would trap the view, so it continues around the same
     * point to the first scale that this and a linked view can render.
     */
    private boolean zoomOutCamera(BooleanSupplier step, double x, double y, int width, int height) {
        // Only the active linked view navigates; another scale would not make the other one eligible.
        boolean canContinue = linkAccepts(camera.viewport());
        return moveCamera(() -> {
            if (!step.getAsBoolean()) return false;
            // Each step ends at a wider view, at most the home view.
            boolean widened = true;
            while (widened && canContinue && !canShow(camera.viewport())) {
                widened = camera.zoomOut(x, y, width, height);
            }
            return true;
        });
    }

    private boolean canShow(Viewport viewport) {
        return camera.canGoTo(viewport, renderGridWidth(), renderGridHeight()) && linkAccepts(viewport);
    }

    /**
     * A pan keeps the scale but can still leave the direct precision range, for example toward
     * the critical point of Burning Ship Julia. A view already outside it may still move.
     */
    private boolean staysRenderable(Viewport before, Viewport after) {
        int width = renderGridWidth();
        int height = renderGridHeight();
        return camera.canGoTo(after, width, height) || !camera.canGoTo(before, width, height);
    }

    private void snapToRenderGrid(Viewport reference) {
        // The unaligned viewport was accepted already and only reuses fewer pixels.
        moveCamera(() -> {
            camera.snapToRenderGrid(reference, fractalSurface.renderWidth(), fractalSurface.renderHeight());
            return true;
        });
    }

    private void linkedMoveShown() {
        if (linkedNavigation != null) linkedNavigation.moving(this);
    }

    private void linkedMoveSettled(boolean preserveIterationLimit, LinkedNavigation.Step step) {
        if (linkedNavigation != null) linkedNavigation.settled(this, preserveIterationLimit, step);
    }

    private void recordNavigation() {
        recordScene();
        linkedMoveSettled(true, LinkedNavigation.Step.NAVIGATION);
    }

    /** Records the place an unfinished gesture reached, in both linked views, before it is replaced. */
    private void recordBeforeReplacement() {
        history.record(sceneSnapshot());
        if (linkedNavigation != null) linkedNavigation.replacing(this);
    }

    /** Records the place shown by {@link #previewLinkedMove}; its render still waits. */
    void recordLinkedMove() {
        history.record(sceneSnapshot());
    }

    /** Renders and records a gesture that is still waiting, in this view and in a linked one. */
    void settleNavigation() {
        interactionRender.finish();
        recordNavigation();
    }

    /** Shows the place a linked view is moving to; the render waits until that move settles. */
    void previewLinkedMove(Viewport destination) {
        if (camera.viewport().equals(destination)) return;
        beginLinkedMove();
        camera.moveTo(destination);
        fractalSurface.showPreview(destination);
    }

    private void beginLinkedMove() {
        if (linkedMovePending) return;
        stopColorCyclingForSceneChange();
        cancelNavigationRender();
        renderController.cancelCurrent();
        colorCyclePaused = true;
        linkedMovePending = true;
    }

    /**
     * Renders the settled place of a linked view and records it according to {@code step}.
     * Undo and redo step through this history too when its adjacent entry is the same move;
     * otherwise, for example after a palette change here, they add a step and lose nothing.
     */
    void followLinkedMove(Viewport destination, boolean preserveIterationLimit, LinkedNavigation.Step step) {
        if (!linkedMovePending && camera.viewport().equals(destination)) {
            if (step == LinkedNavigation.Step.NAVIGATION) recordScene();
            return;
        }
        if (step == LinkedNavigation.Step.UNDO || step == LinkedNavigation.Step.REDO) recordScene();
        boolean unrecorded = linkedMovePending;
        beginLinkedMove();
        camera.moveTo(destination);
        FractalScene followed = sceneSnapshot();
        switch (step) {
            case GESTURE -> { }
            case UNDO -> {
                if (followed.equals(history.previous())) history.undo();
                else history.record(followed);
            }
            case REDO -> {
                if (followed.equals(history.next())) history.redo();
                else history.record(followed);
            }
            case RESIZE -> {
                if (unrecorded) history.record(followed);
                else history.replaceCurrent(followed);
            }
            case NAVIGATION, REPLACEMENT -> history.record(followed);
        }
        renderLinkedMove(preserveIterationLimit);
    }

    /** Renders a linked move whose source can no longer settle it. */
    void finishLinkedMove() {
        if (!linkedMovePending) return;
        history.record(sceneSnapshot());
        renderLinkedMove(true);
    }

    private void renderLinkedMove(boolean preserveIterationLimit) {
        linkedMovePending = false;
        resetPriority();
        fractalSurface.showPreview(camera.viewport());
        // The history is already up to date, and a follower reports no move of its own.
        restoringScene = true;
        try {
            renderAfterNavigation(preserveIterationLimit);
        } finally {
            restoringScene = false;
        }
    }

    private void recordScene() {
        history.record(sceneSnapshot());
        sceneChangedHandler.accept(sceneSnapshot());
    }

    private void changeScene(FractalScene next) {
        FractalScene previous = sceneSnapshot();
        recordBeforeReplacement();
        next = next.withViewport(previous.viewport());
        // Include the point already on screen in the same history entry as the edit
        // that requires CPU rendering. An explicit change to c owns its own value.
        if (juliaExplorer != null && juliaExplorer.isEditing()
                && next.juliaParameters().equals(previous.juliaParameters())
                && !supportsJuliaExplorer(next)) {
            next = next.withJuliaParameters(juliaExplorer.stopAtVisiblePoint());
        }
        scene = next;
        recordScene();
    }

    void setOnSceneChanged(Consumer<FractalScene> handler) {
        sceneChangedHandler = java.util.Objects.requireNonNull(handler);
    }

    boolean canUndo() { return history.canUndo() || !history.current().equals(sceneSnapshot()); }
    boolean canRedo() { return history.canRedo() && history.current().equals(sceneSnapshot()); }

    void undoScene() {
        recordScene();
        if (!history.canUndo()) return;
        restoreScene(history.undo());
        linkedMoveSettled(false, LinkedNavigation.Step.UNDO);
    }

    void redoScene() {
        recordScene();
        if (!history.canRedo()) return;
        restoreScene(history.redo());
        linkedMoveSettled(false, LinkedNavigation.Step.REDO);
    }

    void applyScene(FractalScene replacement) {
        java.util.Objects.requireNonNull(replacement);
        // Validate sharing against the selected formula's existing precision gate before mutation.
        FractalCamera candidate = new FractalCamera(replacement.fractal(), replacement.viewport());
        int renderWidth = fractalSurface.renderWidthFor((int) getWidth());
        int renderHeight = fractalSurface.renderHeightFor((int) getHeight());
        candidate.goTo(replacement.viewport(), Math.max(2, (int) getWidth()),
                Math.max(2, (int) getHeight()), renderWidth, renderHeight);
        // The camera checks coordinates only; the backends also depend on formula and coloring,
        // for example deep Mandelbrot rendering has no orbit traps.
        if (!renderController.supports(replacement,
                new RenderTarget(Math.max(2, renderWidth), Math.max(2, renderHeight)))) {
            throw new IllegalArgumentException(
                    "This scene cannot be rendered: its formula and coloring are not supported "
                            + "at this zoom and render size.");
        }
        recordBeforeReplacement();
        history.record(replacement);
        restoreScene(replacement);
        linkedMoveSettled(false, LinkedNavigation.Step.REPLACEMENT);
    }

    private void cancelNavigationRender() {
        interactionRender.cancel();
        navigationKeepsExplorerFrame = false;
    }

    private void cancelSceneInteraction() {
        cancelNavigationRender();
        linkedMovePending = false;
        continuousGesture = false;
        trackpadScrollActive = false;
        trackpadPanSourceViewport = null;
        panSourceViewport = null;
        panning = false;
        panChanged = false;
    }

    private void restoreScene(FractalScene replacement) {
        rememberProjectScene();
        dismissContextMenu();
        stopColorCyclingForSceneChange();
        cancelSceneInteraction();
        if (juliaExplorer != null && replacement.fractal() == FractalPreset.JULIA) {
            juliaExplorer.resetToParameters(replacement.juliaParameters());
        }
        renderController.cancelCurrent();
        // AA pixels stay valid when only the antialiasing modes differ, so the controller
        // can change the presentation in place and keep finished AA work.
        if (!replacement.withAntialiasing(scene.antialiasing()).equals(sceneSnapshot())) {
            fractalSurface.invalidateRefinement();
        }
        // Restored snapshots own their scale; an earlier resize must not rescale them.
        resizeRender.stop();
        resizePending = false;
        resizeKeepsExplorerFrame = false;
        fractalSurface.resizeBuffer((int) getWidth(), (int) getHeight());
        if (scene.fractal() != replacement.fractal()) {
            rememberedViews.put(scene.fractal(), camera.viewport());
            showLoadingScreen(true);
        }
        scene = replacement;
        camera.restore(scene.fractal(), scene.viewport(), (int) getWidth(), (int) getHeight());
        colorCycleOffset = scene.coloring().offset();
        configurePalette(scene.coloring().paletteStops());
        resetPriority();
        fractalSurface.showPreview(camera.viewport());
        sceneChangedHandler.accept(scene);
        restoringScene = true;
        try {
            recalculate();
        } finally {
            restoringScene = false;
        }
    }

    /** Lets the first frame of this new view use the iteration limit that {@code source} keeps when resized. */
    void inheritIterationLimit(FractalView source) {
        renderController.inheritIterationLimit(source.renderController, scene);
    }

    /** Whether the frame shows the fractal's home view, which refits on resize. */
    boolean showsDefaultView() {
        return camera.isDefaultView();
    }

    boolean isColorCycling() {
        return colorCycling;
    }

    /** Whether a Julia video export started from this view is still running. */
    boolean isExportingVideo() {
        return juliaVideoExport != null && juliaVideoExport.isExporting();
    }

    /** Physical pixels a canvas of this logical size renders on the current display. */
    long renderPixels(double width, double height) {
        return (long) fractalSurface.renderWidthFor((int) width) * fractalSurface.renderHeightFor((int) height);
    }

    /** Closes the view and saves its Julia project for recovery. */
    public void close() {
        juliaProjects.saveRecovery(closeKeepingJuliaProject());
    }

    /** Closes the view; returns its unsaved Julia project, or {@code null} without one. */
    JuliaVideoProject closeKeepingJuliaProject() {
        rememberProjectScene();
        JuliaVideoProject project = juliaProjects.close(juliaVideoExport);
        if (juliaVideoExport != null) juliaVideoExport.close();
        if (loadingScreen != null) loadingScreen.close();
        if (pausedScreen != null) pausedScreen.close();
        modeIndicator.close();
        contextMenu.close();
        cancelNavigationRender();
        resizeRender.stop();
        colorCycleTimer.stop();
        renderController.close();
        return project;
    }

    /** Shares the export and frame preview of the main window. Call before the first use of either. */
    void setJuliaVideoJobs(JuliaVideoJobs jobs) {
        juliaVideoJobs = java.util.Objects.requireNonNull(jobs);
    }

    JuliaVideoExportWindow juliaVideoExport(Window mainWindow) {
        if (juliaVideoExport == null) {
            framing = new JuliaVideoFraming(this::renderGridWidth, this::renderGridHeight);
            framing.visibleProperty().addListener((observable, before, visible) -> {
                if (visible) getChildren().add(framing);
                else getChildren().remove(framing);
            });
            juliaVideoExport = new JuliaVideoExportWindow(mainWindow, juliaVideoPathDraft, framing, juliaVideoJobs);
        }
        return juliaVideoExport;
    }

    /** The Julia video path this view keeps for the session, whether or not the parameter map is open. */
    JuliaVideoPathDraft juliaVideoPathDraft() {
        return juliaVideoPathDraft;
    }

    /** The GPU this view renders with, for Fast GPU draft videos of its scene. */
    JuliaVideoGpuDraft.Gpu juliaVideoDraftGpu() {
        return renderController.juliaVideoDraftGpu();
    }

    FractalScene sceneSnapshot() {
        return scene.withViewport(camera.viewport());
    }

    public boolean hasCompletedFrame() {
        return fractalSurface.hasCompletedFrame();
    }

    /** Export needs exact samples; an approximate Julia GPU frame has none. */
    public boolean hasExportableFrame() {
        return fractalSurface.completedRender() != null;
    }

    /** Whether the visible frame is an approximate Julia GPU frame. */
    public boolean showsJuliaGpuFrame() {
        return renderController.showsJuliaGpuFrame();
    }

    public boolean isJuliaGpuAvailable() {
        return renderController.isJuliaGpuAvailable();
    }

    public boolean juliaGpu() {
        return renderController.juliaGpu();
    }

    /** Receives false when a GPU refusal turns the Julia GPU mode off. */
    void setOnJuliaGpuChanged(Consumer<Boolean> handler) {
        renderController.setOnJuliaGpuChanged(handler);
    }

    /**
     * Renders supported Julia scenes only with the approximate GPU kernel. The mode is a
     * display setting: it is not part of the scene, history or saved session.
     */
    public void setJuliaGpu(boolean enabled) {
        if (enabled == renderController.juliaGpu()) return;
        dismissContextMenu();
        stopColorCyclingForSceneChange();
        renderController.setJuliaGpu(enabled);
        if (!enabled) {
            if (juliaExplorer != null && !explorerOnCpu) {
                switchExplorerToCpu();
            }
            resizeKeepsExplorerFrame = false;
            navigationKeepsExplorerFrame = false;
        }
        if (scene.fractal() == FractalPreset.JULIA) {
            renderController.cancelCurrent();
            fractalSurface.invalidateRefinement();
            // The same scene in another renderer: keep its iteration limit, which a resize
            // may have preserved, so the switch changes only how the frame is rendered.
            recalculate(true);
        }
    }

    void setExportStatus(String message) {
        modeIndicator.setExportStatus(message);
    }

    boolean canExportPng() {
        return hasExportableFrame() || renderController.showsExplorerFrame(sceneSnapshot());
    }

    RenderTarget exportTarget() {
        CompletedRender completed = fractalSurface.completedRender();
        if (completed != null) return new RenderTarget(completed.frame().job().width(), completed.frame().job().height());
        if (canExportPng()) return new RenderTarget(fractalSurface.renderWidth(), fractalSurface.renderHeight());
        throw new IllegalStateException("No completed frame is available");
    }

    public void exportAntialiasedPng(
            AdaptivePngExportService exportService,
            Path path,
            Consumer<Path> onSuccess,
            Consumer<Throwable> onError
    ) {
        CompletedRender completed = fractalSurface.completedRender();

        if (completed == null) {
            throw new IllegalStateException("No completed frame is available");
        }

        exportService.export(
                completed.frame(),
                completed.scene().coloring().createStrategy(completed.frame().samplePlane()),
                path,
                onSuccess,
                onError
        );
    }

    public String suggestedExportFileName() {
        CompletedRender completed = fractalSurface.completedRender();

        if (completed == null && !canExportPng()) return "fractal.png";

        FractalScene completedScene = completed == null ? sceneSnapshot() : completed.scene();
        Viewport viewport = completedScene.viewport();

        return ExportFileName.create(
                completedScene.fractal().toString(),
                completedScene.coloring().palette().toString(),
                viewport.centerReal(),
                viewport.centerImaginary()
        );
    }

    private void cameraChanged() {
        dismissContextMenu();
        stopColorCyclingForSceneChange();
        fractalSurface.showPreview(camera.viewport());
        linkedMoveShown();
        renderController.cancelCurrent();
        colorCyclePaused = true;
        interactionRender.requestZoomRender();
        sceneChangedHandler.accept(sceneSnapshot());
    }

    private void configurePan() {
        setOnMousePressed(event -> {
            if (!event.isPrimaryButtonDown()) {
                return;
            }
            requestFocus();
            panSourceViewport = camera.viewport();

            lastDragX = event.getX();
            lastDragY = event.getY();
            panning = true;
            colorCyclePaused = true;
            panChanged = false;
            event.consume();
        });

        setOnMouseDragged(event -> {
            latency().input("drag");
            if (!panning || !event.isPrimaryButtonDown()) {
                return;
            }

            int width = (int) getWidth();
            int height = (int) getHeight();

            if (width < 2 || height < 2) {
                return;
            }

            double deltaX = event.getX() - lastDragX;
            double deltaY = event.getY() - lastDragY;

            lastDragX = event.getX();
            lastDragY = event.getY();

            boolean changed = moveCamera(() -> camera.pan(deltaX, deltaY, width, height));

            if (!changed) {
                event.consume();
                return;
            }

            if (!panChanged) {
                stopColorCyclingForSceneChange();
                cancelNavigationRender();
                renderController.cancelCurrent();
                panChanged = true;
            }

            fractalSurface.showPreview(camera.viewport());
            linkedMoveShown();
            event.consume();
        });

        setOnMouseReleased(event -> {
            latency().boundary("drag_released");
            if (!panning) {
                return;
            }
            panning = false;
            if (panChanged) {
                snapToRenderGrid(panSourceViewport);

                resetPriority();
                renderAfterNavigation(true);
            } else {
                colorCyclePaused = false;
                lastCycleTick = 0L;
            }
            event.consume();
        });
    }

    public void setOnZoomChanged(
            Consumer<BigDecimal> handler
    ) {
        renderController.setOnZoomChanged(value -> {
            modeIndicator.setZoom(value);
            handler.accept(value);
        });
    }

    public void setOnDeepZoomChanged(Consumer<Boolean> handler) {
        deepZoomChangedHandler = java.util.Objects.requireNonNull(handler);
    }

    public void setOnViewportChanged(Consumer<Viewport> handler) {
        viewportChangedHandler = java.util.Objects.requireNonNull(handler);
        viewportChangedHandler.accept(camera.viewport());
    }

    private void resetPriority() {
        renderPriority = RenderPriority.center();
    }
}
