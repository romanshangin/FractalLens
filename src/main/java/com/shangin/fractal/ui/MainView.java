package com.shangin.fractal.ui;

import com.shangin.fractal.app.FractalViewStore;
import com.shangin.fractal.app.LastSessionStore;
import com.shangin.fractal.app.PreferencesStore;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.config.JuliaClickSpeed;
import com.shangin.fractal.controller.FractalRenderController;
import com.shangin.fractal.export.AdaptivePngExportService;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.render.FractalRenderService;
import com.shangin.fractal.render.PersistentFrameStore;
import com.shangin.fractal.render.RenderBudget;
import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.render.ViewAdmission;
import javafx.event.EventHandler;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.WidePreviewSettings;
import javafx.application.Platform;
import javafx.scene.control.MenuBar;
import javafx.animation.PauseTransition;
import javafx.util.Duration;
import javafx.stage.WindowEvent;
import javafx.scene.control.skin.MenuBarSkin;
import javafx.scene.layout.BorderPane;
import javafx.scene.input.GestureEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Supplier;

public class MainView extends BorderPane {

    private final Stage stage;
    private final EventHandler<WindowEvent> closeRequestHandler = event -> {
        if (!confirmClose()) event.consume();
    };
    private final EventHandler<WindowEvent> shownHandler;
    private final ComparisonPane comparison;
    private final LinkedNavigation linkedNavigation;
    private final RenderBudget budget;
    private ViewAdmission admission;
    private boolean admissionQueued;
    private Supplier<FractalView> secondViewFactory = this::createSecondView;
    /** The view that shows the status of the PNG export it started. */
    private FractalView exportView;
    private String exportStatus = "";
    private final JuliaVideoJobs juliaVideoJobs = new JuliaVideoJobs();
    /** The Julia project of the last view closed with one, kept until this window closes. */
    private JuliaVideoProject closedViewProject;
    private final MainMenuBar menuBar;
    private final LastSessionStore sessionStore;
    private final PreferencesStore preferences;
    private final FractalViewStore fractalViews;
    private boolean closed;
    private boolean exporting;
    private long exportRequest;
    private final PauseTransition exportStatusTimeout = new PauseTransition(Duration.seconds(4));
    private boolean confirmingClose;
    private static final String SECOND_VIEW_UNAVAILABLE = "Second view unavailable";
    private static final String FRAME_STORE_DIRECTORY = "frame-cache";
    private final AdaptivePngExportService exportService =
            new AdaptivePngExportService();

    /** Stores completed frames in the platform cache directory. */
    public MainView(Stage stage) {
        this(stage, LastSessionStore.systemDefault(), LastSessionStore.defaultFrameCacheDirectory());
    }

    /** Stores completed frames beside the given session, keeping a test's data in one place. */
    MainView(Stage stage, LastSessionStore sessionStore) {
        this(stage, sessionStore, sessionStore.path().resolveSibling(FRAME_STORE_DIRECTORY));
    }

    private MainView(Stage stage, LastSessionStore sessionStore, Path frameCacheDirectory) {
        this(stage, sessionStore, createRenderService(frameCacheDirectory));
    }

    /**
     * Completed frames are stored so a restored or revisited view is shown without
     * recalculation; {@code -Dfractal.frameStore.enabled=false} disables it.
     */
    private static FractalRenderService createRenderService(Path frameCacheDirectory) {
        if (!Boolean.parseBoolean(System.getProperty("fractal.frameStore.enabled", "true"))) {
            return new FractalRenderService();
        }
        return FractalRenderService.withPersistentFrames(new PersistentFrameStore(frameCacheDirectory));
    }

    MainView(Stage stage, LastSessionStore sessionStore, FractalRenderService renderService) {
        this(stage, sessionStore, renderService, null);
    }

    MainView(Stage stage, LastSessionStore sessionStore, FractalRenderService renderService,
             FractalRenderController.RecolorOperation recolorOperation) {
        this.stage = stage;
        this.sessionStore = java.util.Objects.requireNonNull(sessionStore);
        InitialScene initial = loadInitialScene(sessionStore);
        FractalScene initialScene = initial.scene();
        budget = renderService.share().budget();
        admission = ViewAdmission.of(budget, FractalRenderController.cacheLimitBytes());
        FractalView fractalView = recolorOperation == null
                ? new FractalView(initialScene, initial.restored(), renderService)
                : new FractalView(initialScene, initial.restored(), renderService, recolorOperation);
        comparison = new ComparisonPane(fractalView);
        linkedNavigation = new LinkedNavigation(comparison, this::navigationUnlinked, this::linkedMoveRefused);
        exportView = fractalView;
        configureView(fractalView);
        preferences = PreferencesStore.besides(sessionStore);
        restoreWidePreview();
        fractalViews = FractalViewStore.besides(sessionStore);
        restoreFractalViews();
        menuBar = new MainMenuBar(stage, fractalView, initialScene, this::exportPng);
        menuBar.configureViews(this::openSecondView, this::closeActiveView, this::activate);
        menuBar.configureLinkedNavigation(this::setNavigationLinked);
        menuBar.setOnWidePreviewChanged(settings -> {
            // An application preference, unlike the settings of a scene.
            comparison.views().forEach(view -> view.setWidePreviewSettings(settings));
            saveWidePreview(settings);
        });
        menuBar.configureJuliaClickSpeed(restoreJuliaClickSpeed(), this::saveJuliaClickSpeed);
        if (System.getProperty("os.name", "").startsWith("Mac")) {
            // Glass falls back to this menu while no stage is focused, including
            // the activation gap when returning from another macOS Space.
            MenuBarSkin.setDefaultSystemMenuBar(menuBar);
        }
        // JavaFX gives this bar zero height when macOS installs it in the system menu bar.
        setTop(menuBar);
        setCenter(comparison);
        exportStatusTimeout.setOnFinished(event -> showExportStatus(""));
        stage.addEventHandler(WindowEvent.WINDOW_CLOSE_REQUEST, closeRequestHandler);
        shownHandler = event -> MacContextMenu.darkenContentBackground(stage);
        stage.addEventHandler(WindowEvent.WINDOW_SHOWN, shownHandler);
        stage.setTitle("FractalLens");
    }

    /** Directs application focus to the canvas that owns keyboard navigation. */
    @Override
    public void requestFocus() {
        activeView().requestFocus();
    }

    private FractalView activeView() {
        return comparison.active();
    }

    private void configureView(FractalView view) {
        view.setOnRenderError(this::renderFailed);
        view.juliaProjects.setRecoveryFile(sessionStore.path().resolveSibling("last-julia.fljp"));
        view.setJuliaVideoJobs(juliaVideoJobs);
        view.setOnRenderSizeChanged(this::queueAdmission);
        view.setLinkedNavigation(linkedNavigation);
        view.focusedProperty().addListener((observable, before, focused) -> {
            if (focused) activate(view);
        });
        // The view that a gesture navigates owns the next keyboard action and undo.
        view.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> activate(view));
        view.addEventFilter(GestureEvent.ANY, event -> {
            // Momentum can outlast the gesture, after another view was chosen.
            if (!(event instanceof ScrollEvent scroll && scroll.isInertia())) activate(view);
        });
    }

    /**
     * Directs menus, keyboard and history to {@code view}. Rendering of either view continues,
     * unless only one fits in memory: then this view resumes and the other one pauses.
     */
    private void activate(FractalView view) {
        if (closed || view == activeView() || !comparison.views().contains(view)) return;
        linkedNavigation.settle();
        select(view);
        admitViews();
    }

    /** Turns linking on or off on request; returns whether the views are linked afterwards. */
    private boolean setNavigationLinked(boolean linked) {
        if (closed || comparison.views().size() < 2 || menuBar.parameterSheetOpen()) return linkedNavigation.isLinked();
        if (!linked) linkedNavigation.unlink();
        else if (!linkedNavigation.link()) {
            showError("Views cannot be linked", "The other view cannot show the location of the active view. "
                    + "Mandelbrot, Multibrot, Tricorn, Nova and Magnet Type I can be linked with each other, as can Julia, Newton and Burning Ship Julia. "
                    + "Burning Ship, Lyapunov, Barnsley Fern and L-system link only with themselves. Only Mandelbrot and Julia support deep zoom, "
                    + "Mandelbrot without an orbit trap.");
        }
        return linkedNavigation.isLinked();
    }

    private void navigationUnlinked() {
        menuBar.showNavigationUnlinked();
    }

    private void linkedMoveRefused() {
        showError("Location unavailable", "The linked view cannot show this location. "
                + "Turn off View > " + MainMenuBar.LINK_NAVIGATION + " to go there.");
    }

    private void select(FractalView view) {
        comparison.setActive(view);
        menuBar.setActiveView(view);
        view.requestFocus();
    }

    /**
     * Repeats the admission check after a resize or a move to another display, once for all views
     * and outside their layout. Views allocate for a new size only after a settle delay, so a view
     * that no longer fits pauses first.
     */
    private void queueAdmission() {
        if (admissionQueued) return;
        admissionQueued = true;
        Platform.runLater(() -> {
            admissionQueued = false;
            admitViews();
        });
    }

    /** Pauses the inactive view while both do not fit; the active view always renders. */
    private void admitViews() {
        if (closed) return;
        FractalView active = activeView();
        boolean bothFit = comparison.views().size() < 2 || decideTwoViews() == ViewAdmission.Decision.ADMITTED;
        for (FractalView view : comparison.views()) {
            if (view == active || bothFit || view.isPaused()) continue;
            menuBar.closeParameterMap(view);
            view.pause();
        }
        for (FractalView view : comparison.views()) {
            if (view == active || bothFit) view.resume();
        }
    }

    /** Whether two views fit side by side in the current window. */
    private ViewAdmission.Decision decideTwoViews() {
        double width = comparison.getWidth();
        double height = comparison.getHeight();
        return admission.decide(activeView().renderPixels(ComparisonPane.halfWidth(width, true), height)
                + activeView().renderPixels(ComparisonPane.halfWidth(width, false), height));
    }

    /** Shows the active scene a second time beside it, or explains why there is no room for it. */
    private void openSecondView() {
        if (closed || comparison.views().size() > 1 || menuBar.parameterSheetOpen()) return;
        FractalView source = activeView();
        switch (decideTwoViews()) {
            case NOT_ENOUGH_MEMORY -> {
                showError(SECOND_VIEW_UNAVAILABLE, "There is not enough memory for a second view at this "
                        + "window size. A smaller window may help.");
                return;
            }
            case NOT_ENOUGH_PROCESSORS -> {
                showError(SECOND_VIEW_UNAVAILABLE,
                        "This computer does not have enough processor capacity for a second view.");
                return;
            }
            case ADMITTED -> { }
        }
        FractalView second = null;
        try {
            second = secondViewFactory.get();
            configureView(second);
            second.setWidePreviewSettings(source.widePreviewSettings());
            second.restoreFractalViews(source.fractalViews());
            menuBar.addView(second);
            comparison.addRight(second);
            activate(second);
        } catch (RuntimeException | LinkageError | OutOfMemoryError error) {
            System.getLogger(MainView.class.getName()).log(System.Logger.Level.ERROR,
                    "Could not open a second view", error);
            if (second != null) discard(second, source);
            showError(SECOND_VIEW_UNAVAILABLE, "The second view could not be opened.");
        }
    }

    private FractalView createSecondView() {
        FractalView source = activeView();
        RenderBudget.Share share = budget.openShare();
        FractalRenderService service = null;
        try {
            // The frame store belongs to the first view's service; this view keeps frames in memory only.
            service = new FractalRenderService(share);
            // A home view refits to the narrower canvas; any other view keeps its exact scale.
            FractalView second = new FractalView(source.sceneSnapshot(), !source.showsDefaultView(), service);
            second.inheritIterationLimit(source);
            return second;
        } catch (RuntimeException | LinkageError | OutOfMemoryError error) {
            if (service != null) service.close();
            share.close();
            throw error;
        }
    }

    private void closeActiveView() {
        if (closed || comparison.views().size() < 2 || menuBar.parameterSheetOpen()) return;
        FractalView closing = activeView();
        if (closing.isExportingVideo()) {
            showError("View cannot be closed", "A Julia video export of this view is still running. "
                    + "Wait for it to finish or cancel it first.");
            return;
        }
        FractalView remaining = comparison.views().stream().filter(view -> view != closing).findFirst().orElseThrow();
        discard(closing, remaining);
    }

    /** Closes one view, if it is shown, and leaves {@code remaining} active. */
    private void discard(FractalView closing, FractalView remaining) {
        // The remaining view completes a linked gesture that the closing one started.
        linkedNavigation.unlink();
        // Not activate(): it could pause the view that is about to close.
        if (remaining != activeView()) select(remaining);
        menuBar.removeView(closing);
        if (comparison.views().contains(closing)) comparison.remove(closing);
        if (exportView == closing) {
            exportView = remaining;
            remaining.setExportStatus(exportStatus);
        }
        JuliaVideoProject project = closing.closeKeepingJuliaProject();
        if (project != null) closedViewProject = project;
        admitViews();
        remaining.requestFocus();
    }

    /** Replaces the limits of this process, for tests, and applies them to the open views. */
    void setAdmission(ViewAdmission limits) {
        admission = java.util.Objects.requireNonNull(limits);
        admitViews();
    }

    /** Replaces the creation of the second view, for tests. */
    void setSecondViewFactory(Supplier<FractalView> factory) {
        secondViewFactory = java.util.Objects.requireNonNull(factory);
    }

    private static InitialScene loadInitialScene(LastSessionStore sessionStore) {
        try {
            return sessionStore.load()
                    .map(scene -> new InitialScene(scene, true))
                    .orElseGet(MainView::defaultInitialScene);
        } catch (IOException exception) {
            System.err.println("Could not restore the last FractalLens session: "
                    + exception.getMessage());
            return defaultInitialScene();
        }
    }

    /** An explicit saved choice wins; without one the application default applies. */
    private void restoreWidePreview() {
        try {
            activeView().setWidePreviewSettings(preferences.widePreviewSettings());
        } catch (IOException exception) {
            System.err.println("Could not read FractalLens preferences: " + exception.getMessage());
        }
    }

    private void saveWidePreview(WidePreviewSettings settings) {
        try {
            preferences.saveWidePreview(settings);
        } catch (IOException exception) {
            System.err.println("Could not save FractalLens preferences: " + exception.getMessage());
        }
    }

    private JuliaClickSpeed restoreJuliaClickSpeed() {
        try {
            return preferences.juliaClickSpeed();
        } catch (IOException exception) {
            System.err.println("Could not read the Julia map click speed: " + exception.getMessage());
            return JuliaClickSpeed.DEFAULT;
        }
    }

    private void saveJuliaClickSpeed(JuliaClickSpeed speed) {
        try {
            preferences.saveJuliaClickSpeed(speed);
        } catch (IOException exception) {
            System.err.println("Could not save the Julia map click speed: " + exception.getMessage());
        }
    }

    private void restoreFractalViews() {
        try {
            activeView().restoreFractalViews(fractalViews.load());
        } catch (IOException exception) {
            System.err.println("Could not restore FractalLens fractal views: " + exception.getMessage());
        }
    }

    private static InitialScene defaultInitialScene() {
        return new InitialScene(
                FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE), false);
    }

    private record InitialScene(FractalScene scene, boolean restored) {}

    private void exportPng() {
        if (exporting) {
            exportRequest++;
            exportService.cancelCurrent();
            setExporting(false);
            setExportStatus("PNG export cancelled.");
            return;
        }
        if (!activeView().canExportPng()) {
            showError(
                    "Export unavailable",
                    activeView().showsJuliaGpuFrame()
                            ? "Julia GPU images are approximate. Turn off Render > Julia GPU to export."
                            : "Wait for the first image to finish rendering before exporting."
            );
            return;
        }

        FractalScene snapshot = activeView().sceneSnapshot();
        FractalDialogs.exportSize(getScene().getWindow(), activeView().exportTarget(),
                dimensions -> chooseExportFile(snapshot, dimensions));
    }

    private void chooseExportFile(FractalScene snapshot, RenderTarget dimensions) {
        if (closed || !stage.isShowing() || exporting) return;
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export PNG");
        chooser.setInitialFileName(activeView().suggestedExportFileName());
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("PNG image", "*.png")
        );

        File selected = chooser.showSaveDialog(getScene().getWindow());

        if (selected == null) {
            return;
        }

        Path target = withPngExtension(selected.toPath());

        startExport(snapshot, dimensions, target);
    }

    void startExport(FractalScene snapshot, RenderTarget dimensions, Path target) {
        long request = ++exportRequest;
        if (exportView != activeView()) showExportStatus("");
        exportView = activeView();
        setExporting(true);
        setExportStatus("Export PNG 0%");
        try {
            exportService.export(snapshot, dimensions, target,
                    percent -> Platform.runLater(() -> {
                        if (request == exportRequest && exporting && !closed) {
                            setExportStatus("Export PNG " + percent + "%");
                        }
                    }),
                    completedPath -> Platform.runLater(() -> {
                        if (request == exportRequest) exportCompleted(completedPath);
                    }),
                    exception -> Platform.runLater(() -> {
                        if (request == exportRequest) exportFailed(target, exception);
                    }));
        } catch (RuntimeException exception) {
            exportFailed(target, exception);
        }
    }

    private void setExporting(boolean active) {
        exporting = active;
        menuBar.setExportInProgress(active);
    }

    private void setExportStatus(String message) {
        exportStatusTimeout.stop();
        showExportStatus(message);
        if (!exporting) exportStatusTimeout.playFromStart();
    }

    private void showExportStatus(String message) {
        exportStatus = message;
        exportView.setExportStatus(message);
    }

    private boolean confirmClose() {
        if (!exporting || closed) return true;
        if (confirmingClose) return false;
        confirmingClose = true;
        FractalDialogs.confirmExportClose(getScene().getWindow(), accepted -> {
            confirmingClose = false;
            if (accepted && !closed && stage.isShowing()) {
                close();
                stage.close();
            }
        });
        return false;
    }

    static Path withPngExtension(Path path) {
        String fileName = path.getFileName().toString();

        if (fileName.toLowerCase(Locale.ROOT).endsWith(".png")) {
            return path;
        }

        return path.resolveSibling(fileName + ".png");
    }

    private void showError(String title, String message) {
        FractalDialogs.message(getScene().getWindow(), title, message);
    }

    private void exportCompleted(Path path) {
        if (closed) {
            return;
        }
        setExporting(false);

        setExportStatus("PNG saved");
    }

    private void exportFailed(Path target, Throwable exception) {
        if (closed) {
            return;
        }
        setExporting(false);
        setExportStatus("PNG export failed.");
        showError("Export failed", exportFailureMessage(target, exception));
    }

    /**
     * Describes a failed export in terms of the file the user chose. File system exceptions
     * name the internal staging file, so their path is never shown.
     */
    static String exportFailureMessage(Path target, Throwable exception) {
        Throwable cause = exception instanceof UncheckedIOException unchecked
                && unchecked.getCause() != null ? unchecked.getCause() : exception;
        Path folder = target.toAbsolutePath().getParent();
        String reason = switch (cause) {
            case AccessDeniedException ignored ->
                    "FractalLens does not have permission to write to the folder \"" + folder
                            + "\". Choose another folder.";
            case NoSuchFileException ignored ->
                    "The folder \"" + folder + "\" does not exist.";
            case FileSystemException fileSystem -> sentence(fileSystem.getReason(),
                    "A file system error occurred.");
            default -> sentence(cause.getMessage(), "An unexpected error occurred.");
        };
        return "The PNG image could not be saved as \"" + target.getFileName() + "\". " + reason;
    }

    private static String sentence(String text, String fallback) {
        if (text == null || text.isBlank()) return fallback;
        String trimmed = text.strip();
        String capitalized = Character.toUpperCase(trimmed.charAt(0)) + trimmed.substring(1);
        return capitalized.endsWith(".") ? capitalized : capitalized + ".";
    }

    private void renderFailed(Throwable exception) {
        if (closed) return;
        String detail = exception.getMessage();
        showError("Render failed", detail == null || detail.isBlank()
                ? "The image could not be rendered. Try changing the view or settings."
                : "The image could not be rendered: " + detail);
    }

    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        stage.removeEventHandler(WindowEvent.WINDOW_CLOSE_REQUEST, closeRequestHandler);
        stage.removeEventHandler(WindowEvent.WINDOW_SHOWN, shownHandler);
        exportStatusTimeout.stop();
        exportRequest++;
        if (System.getProperty("os.name", "").startsWith("Mac")) {
            MenuBarSkin.setDefaultSystemMenuBar(new MenuBar());
        }
        try {
            sessionStore.save(activeView().sceneSnapshot());
        } catch (IOException exception) {
            System.err.println("Could not save the last FractalLens session: "
                    + exception.getMessage());
        }
        try {
            fractalViews.save(activeView().fractalViews());
        } catch (IOException exception) {
            System.err.println("Could not save FractalLens fractal views: " + exception.getMessage());
        }
        exportService.close();
        menuBar.close();
        // One recovery file and one write: the active view's Julia project, then the other
        // view's, then that of a view closed earlier.
        FractalView active = activeView();
        JuliaVideoProject project = active.closeKeepingJuliaProject();
        for (FractalView view : comparison.views()) {
            if (view == active) continue;
            JuliaVideoProject other = view.closeKeepingJuliaProject();
            if (project == null) project = other;
        }
        active.juliaProjects.saveRecovery(project == null ? closedViewProject : project);
    }
}
