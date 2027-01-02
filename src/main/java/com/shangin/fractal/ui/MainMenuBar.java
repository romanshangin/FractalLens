package com.shangin.fractal.ui;

import com.shangin.fractal.app.BookmarkStore;
import com.shangin.fractal.coloring.ColorStop;
import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.config.JuliaClickSpeed;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.formula.FractalDestination;
import com.shangin.fractal.scene.FernParameters;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.LSystemParameters;
import com.shangin.fractal.scene.LyapunovParameters;
import com.shangin.fractal.scene.NovaParameters;
import com.shangin.fractal.scene.WidePreviewSettings;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCharacterCombination;
import javafx.scene.input.KeyCombination;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Native macOS menus, with an in-window fallback on other desktop platforms. */
final class MainMenuBar extends MenuBar {
    private final SceneActions sceneActions;
    private final SceneGalleryWindow gallery;
    private final javafx.event.EventHandler<javafx.stage.WindowEvent> hiddenHandler = event -> close();
    private final ToggleGroup fractals = new ToggleGroup();
    private MenuItem undo;
    private MenuItem redo;
    private Scene observedScene;
    private TextInputControl observedTextInput;
    private final InvalidationListener textHistoryListener = observable -> updateHistoryAvailability();
    private final ChangeListener<Node> focusListener = (observable, oldValue, newValue) -> updateHistoryAvailability();
    private final ChangeListener<Scene> sceneListener = (observable, oldValue, newValue) -> observeActiveScene();
    private final InvalidationListener windowFocusListener = observable -> observeActiveScene();
    private final java.util.Set<Window> observedWindows = new java.util.HashSet<>();
    private final ListChangeListener<Window> windowsListener = change -> {
        while (change.next()) {
            for (Window window : change.getRemoved()) unobserveWindow(window);
            for (Window window : change.getAddedSubList()) observeWindow(window);
        }
        observeActiveScene();
    };
    private final Stage stage;
    /** The active view: every command acts on it when it runs. */
    private FractalView fractalView;
    private final Map<FractalView, ViewState> viewStates = new IdentityHashMap<>();
    private Consumer<FractalView> viewRequested = view -> {};
    private Runnable openSecondView = () -> {};
    private Runnable closeActiveView = () -> {};
    private final MenuItem openSecond = command("Open Second View", null, () -> openSecondView.run());
    private final MenuItem closeActive = command("Close Active View", null, () -> closeActiveView.run());
    private Predicate<Boolean> linkRequested = linked -> false;
    static final String LINK_NAVIGATION = "Link Navigation";
    private final CheckMenuItem linkNavigation = new CheckMenuItem(LINK_NAVIGATION);
    private final MenuItem export;
    private final Menu goTo = new Menu("Go to");
    private final Menu color = new Menu("Color");
    private final Menu render = new Menu("Render");
    private final CheckMenuItem animation = new CheckMenuItem("Animate Palette");
    private final CheckMenuItem histogram = new CheckMenuItem("Histogram Coloring");
    static final String EDIT_NOVA_TITLE = "Edit Nova Parameters…";
    static final String EDIT_LYAPUNOV_TITLE = "Edit Lyapunov Parameters…";
    static final String EDIT_FERN_TITLE = "Edit Barnsley Fern Parameters…";
    static final String EDIT_L_SYSTEM_TITLE = "Edit L-system Parameters…";
    static final String JULIA_GPU_TITLE = "Julia GPU";
    private final CheckMenuItem juliaGpu = new CheckMenuItem(JULIA_GPU_TITLE);
    private final ToggleGroup palettes = new ToggleGroup();
    private final ToggleGroup orbitTraps = new ToggleGroup();
    private List<ColorStop> paletteStops;
    private OrbitTrap orbitTrap;
    private boolean deepZoom;
    private boolean exporting;
    private boolean rendering = true;
    private FractalPreset currentFractal;
    private JuliaExplorer explorer;
    private JourneyWindow journey;
    private MacJuliaSheet juliaSheet;
    private MacNovaSheet novaSheet;
    private MacTextParameterSheet<LyapunovParameters> lyapunovSheet;
    private MacTextParameterSheet<FernParameters> fernSheet;
    private MacTextParameterSheet<LSystemParameters> lSystemSheet;
    private final Menu orbitTrapMenu;
    private MacSettingsSheet settingsSheet;
    private final MenuItem fileSettings;
    private MacApplicationMenuCommand applicationMenuSettings;
    private boolean closed;
    private Consumer<WidePreviewSettings> widePreviewChanged = settings -> {};
    private JuliaClickSpeed juliaClickSpeed = JuliaClickSpeed.DEFAULT;
    private Consumer<JuliaClickSpeed> juliaClickSpeedChanged = speed -> {};

    MainMenuBar(Stage stage, FractalView initialView, FractalScene initialScene,
                Runnable onExport) {
        this(stage, initialView, initialScene, onExport, BookmarkStore.systemDefault());
    }

    MainMenuBar(Stage stage, FractalView initialView, FractalScene initialScene,
                Runnable onExport, BookmarkStore bookmarks) {
        this.stage = stage;
        // Commands read the field when they run, because the active view changes.
        fractalView = initialView;
        sceneActions = new SceneActions(stage, this::activeView, bookmarks, this::parameterSheetOpen);
        gallery = new SceneGalleryWindow(stage, this::activeView, this::parameterSheetOpen);
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN, hiddenHandler);
        FractalPreset initialFractal = initialScene.fractal();
        currentFractal = initialFractal;
        PalettePreset initialPalette = initialScene.coloring().palette();
        this.paletteStops = initialScene.coloring().paletteStops();
        this.orbitTrap = initialScene.coloring().orbitTrap();
        setUseSystemMenuBar(true);
        export = command("Export PNG…", shortcut(KeyCode.E, KeyCombination.SHIFT_DOWN), onExport);
        export.setDisable(true);
        // Settings stay available while rendering; applying them restarts the render.
        // On macOS they move to the application menu once it can host them.
        fileSettings = command(SettingsWindow.MENU_TITLE, shortcut(KeyCode.COMMA), this::showSettings);
        // No Close Window: the single main window closes with the application (Quit).
        Menu file = new Menu("File", null, export, command("Journey Video…", null, () -> {
            if (closed || parameterSheetOpen()) return;
            journey().show();
        }), new SeparatorMenuItem(), fileSettings);
        if (!System.getProperty("os.name", "").startsWith("Mac")) {
            file.getItems().addAll(new SeparatorMenuItem(), command("Quit", shortcut(KeyCode.Q), this::requestWindowClose));
        }
        Menu view = new Menu("View", null,
                command("Zoom In", new KeyCharacterCombination("+", KeyCombination.SHORTCUT_DOWN),
                        () -> fractalView.zoom(true)),
                command("Zoom Out", shortcut(KeyCode.MINUS), () -> fractalView.zoom(false)),
                command("Reset View", shortcut(KeyCode.DIGIT0), () -> fractalView.resetView()),
                new SeparatorMenuItem(),
                command("Go to Coordinates…", shortcut(KeyCode.L), this::showCoordinates));
        MenuItem fullScreen = command("Enter Full Screen",
                new KeyCodeCombination(KeyCode.F, KeyCombination.SHORTCUT_DOWN, KeyCombination.CONTROL_DOWN),
                () -> stage.setFullScreen(!stage.isFullScreen()));
        stage.fullScreenProperty().addListener((observable, oldValue, active) ->
                fullScreen.setText(active ? "Exit Full Screen" : "Enter Full Screen"));
        closeActive.setDisable(true);
        linkNavigation.setOnAction(event ->
                linkNavigation.setSelected(linkRequested.test(linkNavigation.isSelected())));
        view.getItems().addAll(new SeparatorMenuItem(), openSecond, closeActive, linkNavigation, new SeparatorMenuItem(), fullScreen);
        Menu fractal = choices("Fractal", FractalPreset.values(), initialFractal, fractals, preset -> {
            currentFractal = preset;
            fractalView.setFractal(preset);
            updateDestinations(preset);
        });
        Menu palette = choices("Palette", PalettePreset.values(), initialPalette, palettes, preset -> {
            paletteStops = preset.stops();
            fractalView.setPalette(preset);
        });
        if (!paletteStops.equals(initialPalette.stops())) {
            palettes.selectToggle(null);
        }
        orbitTrapMenu = choices("Orbit Trap", OrbitTrap.values(), orbitTrap, orbitTraps, selected -> {
            orbitTrap = selected;
            fractalView.setOrbitTrap(selected);
            updateAvailability();
        });
        animation.setOnAction(event -> fractalView.setColorCycling(animation.isSelected()));
        histogram.setSelected(initialScene.coloring().histogramColoring());
        histogram.setOnAction(event -> {
            fractalView.setHistogramColoring(histogram.isSelected());
            updateAvailability();
        });
        color.getItems().setAll(palette,
                command("Edit Palette…", shortcut(KeyCode.P, KeyCombination.SHIFT_DOWN), this::showPalette),
                new SeparatorMenuItem(), orbitTrapMenu, histogram, animation,
                new SeparatorMenuItem(), command("Reset Colors to Defaults", null, this::resetColors));
        juliaGpu.setOnAction(event -> {
            fractalView.setJuliaGpu(juliaGpu.isSelected());
            updateAvailability();
        });
        render.getItems().setAll(command("Edit Julia Parameters…", null, this::showJuliaParameters),
                command(EDIT_NOVA_TITLE, null, this::showNovaParameters),
                command(EDIT_LYAPUNOV_TITLE, null, this::showLyapunovParameters),
                command(EDIT_FERN_TITLE, null, this::showFernParameters),
                command(EDIT_L_SYSTEM_TITLE, null, this::showLSystemParameters),
                command(JuliaExplorer.TITLE, null, () -> {
                    if (explorer != null && explorer.isShowing() && explorer.view() == fractalView) {
                        explorer.toFront();
                        explorer.requestFocus();
                        if (explorer.isPaused()) fractalView.retryJuliaExplorer();
                        return;
                    }
                    if (currentFractal == FractalPreset.JULIA && !parameterSheetOpen()) {
                        if (!fractalView.supportsJuliaExplorer()) {
                            FractalDialogs.message(stage, "Julia Parameter Map unavailable",
                                    "Choose a Julia view with palette coloring, without Histogram Coloring or an "
                                            + "orbit trap, outside deep zoom to explore the parameter map.");
                            return;
                        }
                        // One map per window: closing it settles the point of the other view.
                        if (explorer != null && explorer.isShowing()) explorer.close();
                        FractalView mapped = fractalView;
                        explorer = new JuliaExplorer(stage, mapped, juliaClickSpeed, speed -> {
                            juliaClickSpeed = speed;
                            juliaClickSpeedChanged.accept(speed);
                        });
                        explorer.focusedProperty().addListener((observable, before, focused) -> {
                            if (focused) viewRequested.accept(mapped);
                        });
                        explorer.setOnHistoryChanged(this::updateHistoryAvailability);
                        explorer.show();
                        fractalView.startJuliaExplorerRender();
                        juliaGpu.setSelected(fractalView.juliaGpu());
                    }
                }), new SeparatorMenuItem(), juliaGpu);
        Menu window = new Menu("Window", null,
                command("Minimize", shortcut(KeyCode.M), () -> stage.setIconified(true)),
                command("Zoom", null, () -> stage.setMaximized(!stage.isMaximized())));
        Menu help = new Menu("Help", null, command("FractalLens Help", null, () -> FractalDialogs.help(stage)));
        updateDestinations(initialFractal);
        view.getItems().addAll(new SeparatorMenuItem(),
                command("Copy Scene Preset", shortcut(KeyCode.C, KeyCombination.SHIFT_DOWN), sceneActions::copyPreset),
                command("Apply Scene Preset from Clipboard", shortcut(KeyCode.V, KeyCombination.SHIFT_DOWN), sceneActions::pastePreset));
        getMenus().setAll(file, editMenu(), view, fractal, goTo, sceneActions.bookmarksMenu(), color, render, window, help);
        Window.getWindows().addListener(windowsListener);
        // Observe the owner before it is shown, then any separate dialog windows.
        observeWindow(stage);
        Window.getWindows().forEach(this::observeWindow);
        observeActiveScene();
        addView(initialView);
        stage.sceneProperty().addListener((observable, oldScene, scene) -> {
            if (scene != null) {
                // Also accept the unshifted +/= key and the numeric keypad.
                scene.getAccelerators().put(shortcut(KeyCode.EQUALS, KeyCombination.SHIFT_ANY),
                        () -> fractalView.zoom(true));
                scene.getAccelerators().put(shortcut(KeyCode.ADD), () -> fractalView.zoom(true));
                scene.getAccelerators().put(shortcut(KeyCode.SUBTRACT), () -> fractalView.zoom(false));
            }
        });
        file.setOnShowing(event -> updateAvailability());
        updateAvailability();
        attachApplicationMenuSettings(file);
        if (applicationMenuSettings == null && System.getProperty("os.name", "").startsWith("Mac")) {
            // Glass installs the application menu with the first shown window; retry then.
            stage.focusedProperty().addListener(new ChangeListener<>() {
                @Override public void changed(javafx.beans.value.ObservableValue<? extends Boolean> observable,
                                              Boolean oldValue, Boolean focused) {
                    if (!focused) return;
                    attachApplicationMenuSettings(file);
                    if (applicationMenuSettings != null || closed) observable.removeListener(this);
                }
            });
        }
    }

    /** Menu state that a view reports only when it changes. */
    private static final class ViewState {
        private boolean rendering = true;
        private boolean deepZoom;
    }

    private FractalView activeView() {
        return fractalView;
    }

    /** Observes a view; only the active one is shown in the menus. */
    void addView(FractalView view) {
        ViewState state = new ViewState();
        viewStates.put(view, state);
        view.setOnSceneChanged(scene -> {
            syncExplorer(view, scene);
            if (view == fractalView) syncScene(scene);
        });
        view.setOnDeepZoomChanged(active -> {
            state.deepZoom = active;
            if (view != fractalView) return;
            deepZoom = active;
            updateAvailability();
        });
        view.setOnRenderingChanged(active -> {
            state.rendering = active;
            if (view != fractalView) return;
            rendering = active;
            updateAvailability();
        });
        view.setOnColorCyclingStopped(() -> {
            if (view == fractalView) animation.setSelected(false);
        });
        view.setOnJuliaGpuChanged(enabled -> {
            if (view != fractalView) return;
            juliaGpu.setSelected(enabled);
            updateAvailability();
        });
        updateViewCommands();
    }

    /** Directs every command to {@code view} and shows its state. */
    void setActiveView(FractalView view) {
        ViewState state = viewStates.get(view);
        if (state == null) throw new IllegalArgumentException("View is not observed");
        fractalView = view;
        rendering = state.rendering;
        deepZoom = state.deepZoom;
        animation.setSelected(view.isColorCycling());
        juliaGpu.setSelected(view.juliaGpu());
        syncScene(view.sceneSnapshot());
    }

    /** Closes the parameter map of {@code view}, if it is open, and keeps the point it shows. */
    void closeParameterMap(FractalView view) {
        if (explorer != null && explorer.view() == view && explorer.isShowing()) explorer.close();
    }

    /** Stops observing an inactive view that is about to close, with its parameter map. */
    void removeView(FractalView view) {
        if (view == fractalView) throw new IllegalArgumentException("The active view cannot be removed");
        if (explorer != null && explorer.view() == view) {
            if (explorer.isShowing()) explorer.closeWithoutCommit();
            explorer = null;
        }
        viewStates.remove(view);
        updateViewCommands();
    }

    private void updateViewCommands() {
        openSecond.setDisable(viewStates.size() > 1);
        closeActive.setDisable(viewStates.size() < 2);
        linkNavigation.setDisable(viewStates.size() < 2);
    }

    /** {@code onRequested} receives the chosen state and returns the one that applies. */
    void configureLinkedNavigation(Predicate<Boolean> onRequested) {
        linkRequested = java.util.Objects.requireNonNull(onRequested);
    }

    /** Shows that linking ended without the command, for example with a closed view. */
    void showNavigationUnlinked() {
        linkNavigation.setSelected(false);
    }

    /** {@code onRequested} receives the view whose parameter map takes focus. */
    void configureViews(Runnable onOpenSecond, Runnable onCloseActive, Consumer<FractalView> onRequested) {
        openSecondView = java.util.Objects.requireNonNull(onOpenSecond);
        closeActiveView = java.util.Objects.requireNonNull(onCloseActive);
        viewRequested = java.util.Objects.requireNonNull(onRequested);
    }

    /** Moves Settings… to the macOS application menu when Glass lets it host the command. */
    private void attachApplicationMenuSettings(Menu file) {
        if (closed || applicationMenuSettings != null) return;
        applicationMenuSettings = MacApplicationMenuCommand.attach(SettingsWindow.MENU_TITLE, ",", stage,
                this::showSettings);
        if (applicationMenuSettings == null) return;
        int index = file.getItems().indexOf(fileSettings);
        // Remove the command with the separator that preceded it.
        file.getItems().remove(index - 1, index + 1);
    }

    private void updateDestinations(FractalPreset preset) {
        goTo.getItems().setAll(command(SceneGalleryWindow.MENU_TITLE,
                shortcut(KeyCode.G, KeyCombination.SHIFT_DOWN), gallery::show), new SeparatorMenuItem());
        goTo.getItems().addAll(FractalDestination.forPreset(preset).stream()
                .map(destination -> command(destination.name(), null,
                        () -> fractalView.goTo(destination.viewport())))
                .toList());
    }

    SceneGalleryWindow gallery() { return gallery; }

    JourneyWindow journey() {
        if (journey == null) journey = new JourneyWindow(stage, () -> fractalView.sceneSnapshot());
        return journey;
    }

    private void requestWindowClose() {
        var request = new javafx.stage.WindowEvent(stage, javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST);
        stage.fireEvent(request);
        if (!request.isConsumed()) stage.close();
    }

    void setExportInProgress(boolean active) {
        exporting = active;
        export.setText(active ? "Cancel Export PNG" : "Export PNG…");
        updateAvailability();
    }

    private void updateAvailability() {
        // Keep the menu containers enabled. AppKit validation can disable their
        // children without changing JavaFX properties, leaving stale native state
        // when only the parent is re-enabled after rendering.
        setCommandsDisabled(color, rendering);
        setCommandsDisabled(orbitTrapMenu, rendering || !currentFractal.supportsOrbitTraps());
        setCommandsDisabled(render, rendering);
        export.setDisable(!exporting && !fractalView.canExportPng());
        animation.setDisable(rendering || histogram.isSelected() || orbitTrap != OrbitTrap.NONE);
        render.getItems().stream()
                .filter(item -> JuliaExplorer.TITLE.equals(item.getText()))
                .forEach(item -> item.setDisable(rendering || currentFractal != FractalPreset.JULIA));
        render.getItems().stream()
                .filter(item -> "Edit Julia Parameters…".equals(item.getText()))
                .forEach(item -> item.setDisable(rendering || !currentFractal.usesJuliaParameters()));
        render.getItems().stream()
                .filter(item -> EDIT_NOVA_TITLE.equals(item.getText()))
                .forEach(item -> item.setDisable(rendering || currentFractal != FractalPreset.NOVA_CUBIC_V1));
        render.getItems().stream()
                .filter(item -> EDIT_LYAPUNOV_TITLE.equals(item.getText()))
                .forEach(item -> item.setDisable(rendering || currentFractal != FractalPreset.LYAPUNOV_V1));
        render.getItems().stream()
                .filter(item -> EDIT_FERN_TITLE.equals(item.getText()))
                .forEach(item -> item.setDisable(rendering || currentFractal != FractalPreset.BARNSLEY_FERN_V1));
        render.getItems().stream()
                .filter(item -> EDIT_L_SYSTEM_TITLE.equals(item.getText()))
                .forEach(item -> item.setDisable(rendering || currentFractal != FractalPreset.L_SYSTEM_V1));
        // A mode switch, not a scene edit: available whenever Julia is shown and the GPU works.
        juliaGpu.setDisable(currentFractal != FractalPreset.JULIA
                || !juliaGpu.isSelected() && !fractalView.isJuliaGpuAvailable());
    }

    private static void setCommandsDisabled(Menu menu, boolean disabled) {
        for (MenuItem item : menu.getItems()) {
            if (item instanceof Menu submenu) {
                setCommandsDisabled(submenu, disabled);
            } else if (!(item instanceof SeparatorMenuItem)) {
                item.setDisable(disabled);
            }
        }
    }

    /** Receives explicit wide-preview changes made in Settings, for persistence. */
    void setOnWidePreviewChanged(Consumer<WidePreviewSettings> handler) {
        widePreviewChanged = java.util.Objects.requireNonNull(handler);
    }

    void configureJuliaClickSpeed(JuliaClickSpeed initialSpeed, Consumer<JuliaClickSpeed> onChange) {
        juliaClickSpeed = initialSpeed;
        juliaClickSpeedChanged = onChange;
    }

    private void showSettings() {
        if (parameterSheetOpen()) return;
        FractalScene scene = fractalView.sceneSnapshot();
        var current = new SettingsWindow.Values(scene.iterations(), scene.antialiasing(),
                fractalView.widePreviewSettings());
        if (MacSettingsSheet.isAvailable()) {
            try {
                settingsSheet = MacSettingsSheet.show(stage, current, this::applySettings);
                return;
            } catch (LinkageError | RuntimeException error) {
                System.getLogger(MainMenuBar.class.getName()).log(System.Logger.Level.WARNING,
                        "Native settings sheet unavailable; using JavaFX dialog", error);
            }
        }
        FractalDialogs.settings(stage, current).ifPresent(this::applySettings);
    }

    private void applySettings(SettingsWindow.Values values) {
        // The preview is display-only; switching it never restarts the exact render.
        if (!values.previewSettings().equals(fractalView.widePreviewSettings())) {
            fractalView.setWidePreviewSettings(values.previewSettings());
            widePreviewChanged.accept(values.previewSettings());
        }
        fractalView.setRenderSettings(values.iterations(), values.antialiasing());
    }

    private void showJuliaParameters() {
        if (!currentFractal.usesJuliaParameters()) return;
        if (parameterSheetOpen()) return;
        JuliaParameters current = fractalView.sceneSnapshot().activeJuliaParameters();
        JuliaParameters defaults = JuliaParameters.defaultFor(currentFractal);
        if (MacJuliaSheet.isAvailable()) {
            try {
                juliaSheet = MacJuliaSheet.show(stage, current, defaults, fractalView::setJuliaParameters);
                return;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                System.getLogger(MainMenuBar.class.getName()).log(System.Logger.Level.WARNING,
                        "Native Julia sheet unavailable; using JavaFX dialog", error);
            }
        }
        FractalDialogs.juliaParameters(stage, current, defaults)
                .ifPresent(fractalView::setJuliaParameters);
    }

    private void showNovaParameters() {
        if (currentFractal != FractalPreset.NOVA_CUBIC_V1 || parameterSheetOpen()) return;
        NovaParameters current = fractalView.sceneSnapshot().novaParameters();
        if (MacNovaSheet.isAvailable()) {
            try {
                novaSheet = MacNovaSheet.show(stage, current, fractalView::setNovaParameters);
                return;
            } catch (LinkageError | RuntimeException error) {
                System.getLogger(MainMenuBar.class.getName()).log(System.Logger.Level.WARNING,
                        "Native Nova sheet unavailable; using JavaFX dialog", error);
            }
        }
        FractalDialogs.novaParameters(stage, current).ifPresent(fractalView::setNovaParameters);
    }

    private void showLyapunovParameters() {
        if (currentFractal != FractalPreset.LYAPUNOV_V1 || parameterSheetOpen()) return;
        LyapunovParameters current = fractalView.sceneSnapshot().lyapunovParameters();
        if (MacTextParameterSheet.isAvailable()) {
            try {
                lyapunovSheet = MacTextParameterSheet.show(stage, LyapunovParameterInput.FORM, current,
                        fractalView::setLyapunovParameters);
                return;
            } catch (LinkageError | RuntimeException error) {
                System.getLogger(MainMenuBar.class.getName()).log(System.Logger.Level.WARNING,
                        "Native Lyapunov sheet unavailable; using JavaFX dialog", error);
            }
        }
        FractalDialogs.textParameters(stage, LyapunovParameterInput.FORM, current)
                .ifPresent(fractalView::setLyapunovParameters);
    }

    private void showFernParameters() {
        if (currentFractal != FractalPreset.BARNSLEY_FERN_V1 || parameterSheetOpen()) return;
        FernParameters current = fractalView.sceneSnapshot().fernParameters();
        if (MacTextParameterSheet.isAvailable()) {
            try {
                fernSheet = MacTextParameterSheet.show(stage, FernParameterInput.FORM, current,
                        fractalView::setFernParameters);
                return;
            } catch (LinkageError | RuntimeException error) {
                System.getLogger(MainMenuBar.class.getName()).log(System.Logger.Level.WARNING,
                        "Native Barnsley fern sheet unavailable; using JavaFX dialog", error);
            }
        }
        FractalDialogs.textParameters(stage, FernParameterInput.FORM, current)
                .ifPresent(fractalView::setFernParameters);
    }

    private void showLSystemParameters() {
        if (currentFractal != FractalPreset.L_SYSTEM_V1 || parameterSheetOpen()) return;
        LSystemParameters current = fractalView.sceneSnapshot().lSystemParameters();
        if (MacTextParameterSheet.isAvailable()) {
            try {
                lSystemSheet = MacTextParameterSheet.show(stage, LSystemParameterInput.FORM, current,
                        fractalView::setLSystemParameters);
                return;
            } catch (LinkageError | RuntimeException error) {
                System.getLogger(MainMenuBar.class.getName()).log(System.Logger.Level.WARNING,
                        "Native L-system sheet unavailable; using JavaFX dialog", error);
            }
        }
        FractalDialogs.textParameters(stage, LSystemParameterInput.FORM, current)
                .ifPresent(fractalView::setLSystemParameters);
    }

    boolean parameterSheetOpen() {
        return MacParameterSheet.hasOpenSheet(stage)
                || juliaSheet != null && juliaSheet.isOpen()
                || novaSheet != null && novaSheet.isOpen()
                || lyapunovSheet != null && lyapunovSheet.isOpen()
                || fernSheet != null && fernSheet.isOpen()
                || lSystemSheet != null && lSystemSheet.isOpen()
                || settingsSheet != null && settingsSheet.isOpen()
                || sceneActions.hasOpenSheet();
    }

    private void showCoordinates() {
        FractalDialogs.coordinates(stage, fractalView.coordinateText(), deepZoom, fractalView.coordinateEditor());
    }

    private void resetColors() {
        fractalView.resetColorsToDefaults();
        var defaults = fractalView.sceneSnapshot().coloring();
        paletteStops = defaults.paletteStops();
        orbitTrap = defaults.orbitTrap();
        palettes.selectToggle(palettes.getToggles().get(defaults.palette().ordinal()));
        orbitTraps.selectToggle(orbitTraps.getToggles().get(orbitTrap.ordinal()));
        histogram.setSelected(defaults.histogramColoring());
        animation.setSelected(false);
        updateAvailability();
    }

    private void showPalette() {
        FractalView view = fractalView;
        var shown = view.sceneSnapshot().coloring();
        FractalDialogs.palette(stage, shown.paletteStops(), shown.interiorColor(), edit -> {
            var current = view.sceneSnapshot().coloring();
            if (edit.stops().equals(current.paletteStops()) && edit.interiorColor() == current.interiorColor()) return;
            // The scene change updates the palette selection in the menu.
            view.setPaletteStops(edit.stops(), edit.interiorColor());
        });
    }

    private static <T> Menu choices(String title, T[] values, T initial, ToggleGroup group,
                                    Consumer<T> onSelected) {
        Menu menu = new Menu(title);
        for (T value : values) {
            RadioMenuItem item = new RadioMenuItem(value.toString());
            item.setToggleGroup(group);
            item.setSelected(value == initial);
            item.setOnAction(event -> {
                // Selecting the active radio item must not clear the current setting.
                item.setSelected(true);
                onSelected.accept(value);
            });
            menu.getItems().add(item);
        }
        return menu;
    }

    private Menu editMenu() {
        undo = command("Undo", shortcut(KeyCode.Z), () -> {
            TextInputControl input = focusedTextInput();
            JuliaVideoPathEditor path = focusedPath();
            if (input != null) input.undo();
            else if (path != null) path.undo();
            else fractalView.undoScene();
        });
        redo = command("Redo", shortcut(KeyCode.Z, KeyCombination.SHIFT_DOWN), () -> {
            TextInputControl input = focusedTextInput();
            JuliaVideoPathEditor path = focusedPath();
            if (input != null) input.redo();
            else if (path != null) path.redo();
            else fractalView.redoScene();
        });
        MenuItem cut = textCommand("Cut", KeyCode.X, TextInputControl::cut);
        MenuItem copy = textCommand("Copy", KeyCode.C, TextInputControl::copy);
        MenuItem paste = textCommand("Paste", KeyCode.V, TextInputControl::paste);
        MenuItem selectAll = textCommand("Select All", KeyCode.A, TextInputControl::selectAll);
        Menu menu = new Menu("Edit", null, undo, redo, new SeparatorMenuItem(), cut, copy, paste,
                new SeparatorMenuItem(), selectAll);
        menu.setOnShowing(event -> {
            TextInputControl input = focusedTextInput();
            boolean editable = input != null && input.isEditable();
            boolean selected = input != null && input.getSelection().getLength() > 0;
            updateHistoryAvailability();
            cut.setDisable(!editable || !selected);
            copy.setDisable(!selected);
            paste.setDisable(!editable);
            selectAll.setDisable(input == null);
        });
        undo.setDisable(!fractalView.canUndo());
        redo.setDisable(!fractalView.canRedo());
        return menu;
    }

    void close() {
        stage.removeEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN, hiddenHandler);
        Window.getWindows().removeListener(windowsListener);
        java.util.List.copyOf(observedWindows).forEach(this::unobserveWindow);
        if (observedScene != null) observedScene.focusOwnerProperty().removeListener(focusListener);
        observeTextInput(null);
        FractalDialogs.close(stage);
        sceneActions.close();
        gallery.close();
        if (journey != null) journey.close();
        if (explorer != null) explorer.closeWithoutCommit();
        if (juliaSheet != null) juliaSheet.close();
        if (novaSheet != null) novaSheet.close();
        if (lyapunovSheet != null) lyapunovSheet.close();
        if (fernSheet != null) fernSheet.close();
        if (lSystemSheet != null) lSystemSheet.close();
        if (settingsSheet != null) settingsSheet.close();
        closed = true;
        if (applicationMenuSettings != null) applicationMenuSettings.detach();
    }

    private void syncExplorer(FractalView view, FractalScene scene) {
        if (explorer == null || explorer.view() != view || !explorer.isShowing()) return;
        if (scene.fractal() == FractalPreset.JULIA) explorer.syncScene(scene);
        else explorer.closeWithoutCommit();
    }

    private void syncScene(FractalScene scene) {
        currentFractal = scene.fractal();
        paletteStops = scene.coloring().paletteStops();
        orbitTrap = scene.coloring().orbitTrap();
        fractals.selectToggle(fractals.getToggles().get(scene.fractal().ordinal()));
        palettes.selectToggle(paletteStops.equals(scene.coloring().palette().stops())
                ? palettes.getToggles().get(scene.coloring().palette().ordinal()) : null);
        orbitTraps.selectToggle(orbitTraps.getToggles().get(orbitTrap.ordinal()));
        histogram.setSelected(scene.coloring().histogramColoring());
        updateHistoryAvailability();
        updateDestinations(scene.fractal());
        updateAvailability();
    }

    private void observeWindow(Window window) {
        if (!observedWindows.add(window)) return;
        window.sceneProperty().addListener(sceneListener);
        window.focusedProperty().addListener(windowFocusListener);
    }

    private void unobserveWindow(Window window) {
        observedWindows.remove(window);
        window.sceneProperty().removeListener(sceneListener);
        window.focusedProperty().removeListener(windowFocusListener);
    }

    private void observeActiveScene() {
        Scene scene = Window.getWindows().stream().filter(Window::isFocused)
                .map(Window::getScene).filter(java.util.Objects::nonNull)
                .findFirst().orElse(stage.getScene());
        observeScene(scene);
    }

    private void observeScene(Scene scene) {
        if (observedScene != null) observedScene.focusOwnerProperty().removeListener(focusListener);
        observedScene = scene;
        if (scene != null) scene.focusOwnerProperty().addListener(focusListener);
        updateHistoryAvailability();
    }

    private void observeTextInput(TextInputControl input) {
        if (observedTextInput == input) return;
        if (observedTextInput != null) {
            observedTextInput.undoableProperty().removeListener(textHistoryListener);
            observedTextInput.redoableProperty().removeListener(textHistoryListener);
            observedTextInput.editableProperty().removeListener(textHistoryListener);
        }
        observedTextInput = input;
        if (input != null) {
            input.undoableProperty().addListener(textHistoryListener);
            input.redoableProperty().addListener(textHistoryListener);
            input.editableProperty().addListener(textHistoryListener);
        }
    }

    private JuliaVideoPathEditor focusedPath() {
        return explorer == null ? null : explorer.focusedPath();
    }

    private void updateHistoryAvailability() {
        TextInputControl input = focusedTextInput();
        observeTextInput(input);
        JuliaVideoPathEditor path = focusedPath();
        if (input != null) {
            undo.setDisable(!input.isEditable() || !input.isUndoable());
            redo.setDisable(!input.isEditable() || !input.isRedoable());
        } else if (path != null) {
            undo.setDisable(!path.canUndo());
            redo.setDisable(!path.canRedo());
        } else {
            undo.setDisable(!fractalView.canUndo());
            redo.setDisable(!fractalView.canRedo());
        }
    }

    private static MenuItem textCommand(String title, KeyCode key, Consumer<TextInputControl> action) {
        return command(title, shortcut(key), () -> withTextInput(action));
    }

    private static void withTextInput(Consumer<TextInputControl> action) {
        TextInputControl input = focusedTextInput();
        if (input != null) {
            action.accept(input);
        }
    }

    private static TextInputControl focusedTextInput() {
        for (Window window : Window.getWindows()) {
            if (window.isFocused() && window.getScene() != null
                    && window.getScene().getFocusOwner() instanceof TextInputControl input) {
                return input;
            }
        }
        return null;
    }

    private static MenuItem command(String title, KeyCombination keys, Runnable action) {
        MenuItem item = new MenuItem(title);
        item.setAccelerator(keys);
        item.setOnAction(event -> action.run());
        return item;
    }

    private static KeyCombination shortcut(KeyCode key, KeyCombination.Modifier... modifiers) {
        KeyCombination.Modifier[] all = new KeyCombination.Modifier[modifiers.length + 1];
        all[0] = KeyCombination.SHORTCUT_DOWN;
        System.arraycopy(modifiers, 0, all, 1, modifiers.length);
        return new KeyCodeCombination(key, all);
    }
}
