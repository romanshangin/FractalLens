package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.config.JuliaClickSpeed;
import com.shangin.fractal.render.FractalColorizer;
import com.shangin.fractal.render.MandelbrotBoundaryDistance;
import com.shangin.fractal.render.SamplePlane;
import com.shangin.fractal.render.ScenePreviewRenderer;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.ColoringSettings;
import com.shangin.fractal.scene.IterationSettings;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.render.RenderGrid;
import com.shangin.fractal.scene.JuliaParameters;
import javafx.animation.AnimationTimer;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

/** A floating parameter map. All gesture and publication decisions run on the FX thread. */
final class JuliaExplorer extends Stage {
    static final String TITLE = "Explore Julia Parameters…";
    static final int WIDTH = 360;
    static final int HEIGHT = 247;
    private static final RenderGrid GRID = RenderGrid.from(FractalPreset.MANDELBROT.defaultViewport(), WIDTH, HEIGHT);
    /**
     * Click pacing, boundary slowdown and the reach of off-map constants are tuned in points of
     * the original 280-point-wide map. Measuring them in that unit keeps the speed in the
     * parameter plane when the map is drawn at another size.
     */
    private static final int PACING_WIDTH = 280;
    private static final double PACING_UNIT = RenderGrid.from(
            FractalPreset.MANDELBROT.defaultViewport(), PACING_WIDTH, 192).realStep();
    /** Pacing points per point of this map. */
    static final double PACING_POINTS_PER_MAP_POINT = GRID.realStep() / PACING_UNIT;
    private static final int BOUNDARY_FIELD_RANGE =
            (int) Math.ceil(JuliaFramePacing.BOUNDARY_RANGE / PACING_POINTS_PER_MAP_POINT);
    private final FractalView view;
    private final Pane map;
    private final JuliaVideoPathEditor pathEditor;
    private Runnable historyChanged = () -> {};
    private final Circle marker = new Circle(5, Color.ORANGERED);
    private final Label realCoordinate = new Label();
    private final Label imaginaryCoordinate = new Label();
    private final DecimalFormat coordinateFormat = new DecimalFormat("0.000", DecimalFormatSymbols.getInstance(Locale.ROOT));
    // One image for the window's lifetime: thumbnail colors are written into it in place.
    private final WritableImage thumbnail = new WritableImage(WIDTH, HEIGHT);
    private final FractalColorizer colorizer = new FractalColorizer();
    private SamplePlane thumbnailSamples;
    private MandelbrotBoundaryDistance boundary;
    private ColoringSettings thumbnailColoring;
    private JuliaParameters displayed;
    private JuliaParameters submitted;
    private JuliaParameters desired;
    private JuliaParameters pressedPoint;
    private final JuliaFramePacing pacing = new JuliaFramePacing();
    private static final double DRAG_THRESHOLD = 4;
    /** A drag closes this fraction of the remaining distance every {@link #DRAG_STEP_NANOS}. */
    static final double DRAG_FRACTION = 0.05;
    /** One 120 Hz frame: a drag's motion follows time, not the rate at which frames render. */
    static final long DRAG_STEP_NANOS = 8_333_333;
    private long previousFrameTime;
    private double unitsPerPoint;
    private double pressX;
    private double pressY;
    private boolean dragged;
    private boolean replacePrevious;
    private boolean editing;
    private boolean finish;
    private JuliaParameters committed;
    private final Label pauseReason = new Label();
    private final ToggleButton exploreMode = new ToggleButton("Explore");
    private final ToggleButton pathMode = new ToggleButton("Path");
    private final HBox modeBar = new HBox(exploreMode, pathMode);
    private final VBox exploreDetails;
    private double titleBarHeight = Double.NaN;
    private final HBox speedRow;

    private final AnimationTimer timer = new AnimationTimer() {
        @Override public void handle(long now) {
            advanceFrame(now);
        }
    };

    void advanceFrame(long now) {
        boolean idle = view.isLatencyIdle();
        if (!idle && (!replacePrevious || view.hasPendingMainViewRender())) return;
        if (idle && !view.showsExplorerPoint(submitted)) {
            view.renderExplorerPoint(submitted);
            return;
        }
        if (desired.equals(submitted)) {
            if (!idle) return;
            if (finish) commit();
            else {
                previousFrameTime = 0;
                timer.stop();
            }
            return;
        }
        JuliaParameters next = dragged ? nextDragPoint(now) : nextClickPoint(now, idle);
        if (next.equals(submitted)) return;
        replacePrevious = false;
        // A synchronous GPU refusal can reset the gesture inside renderExplorerPoint.
        submitted = next;
        view.renderExplorerPoint(next);
    }

    JuliaExplorer(Stage owner, FractalView view) {
        this(owner, view, JuliaClickSpeed.DEFAULT, speed -> {});
    }

    JuliaExplorer(Stage owner, FractalView view, JuliaClickSpeed clickSpeed,
                  Consumer<JuliaClickSpeed> onClickSpeedChanged) {
        this.view = view;
        var speedChoice = new ChoiceBox<JuliaClickSpeed>();
        speedChoice.setId("julia-click-speed");
        speedChoice.getItems().setAll(JuliaClickSpeed.values());
        speedChoice.setValue(clickSpeed);
        speedChoice.setOnAction(event -> onClickSpeedChanged.accept(speedChoice.getValue()));
        FractalScene initialScene = view.sceneSnapshot();
        committed = submitted = desired = initialScene.juliaParameters();
        thumbnailColoring = thumbnailColoring(initialScene.coloring());
        initStyle(StageStyle.UTILITY);
        initOwner(owner);
        setResizable(false);
        setTitle("Julia Parameter Map");
        fillThumbnail(thumbnailColoring.paletteStops().getFirst().color());
        var imageView = new ImageView(thumbnail);
        marker.setStroke(Color.WHITE);
        marker.setMouseTransparent(true);
        map = new Pane(imageView, marker);
        pathEditor = new JuliaVideoPathEditor(view, view.juliaVideoPathDraft(), view.juliaVideoExport(owner),
                map::requestFocus);
        map.getChildren().add(pathEditor.overlay());
        marker.setViewOrder(-1);
        map.setPrefSize(WIDTH, HEIGHT);
        map.setPickOnBounds(true);
        map.setAccessibleText("Mandelbrot parameter map");
        var mapHelp = new Tooltip(EXPLORE_HELP);
        Tooltip.install(map, mapHelp);
        var coordinates = new HBox(coordinate("Re", "Real coordinate", "julia-coordinate-real", realCoordinate),
                coordinate("Im", "Imaginary coordinate", "julia-coordinate-imaginary", imaginaryCoordinate));
        var framedMap = new StackPane(map);
        framedMap.getStyleClass().add("map-frame");
        showPublishedPoint(Objects.requireNonNullElse(view.displayedJuliaPoint(), submitted));

        var modes = new ToggleGroup();
        exploreMode.setId("julia-mode-explore");
        pathMode.setId("julia-mode-path");
        exploreMode.setAccessibleHelp("Move the Julia constant on the map.");
        pathMode.setAccessibleHelp("Edit the keyframes of a Julia animation path.");
        exploreMode.getStyleClass().addAll("segment", "first");
        pathMode.getStyleClass().addAll("segment", "last");
        exploreMode.setToggleGroup(modes);
        pathMode.setToggleGroup(modes);
        exploreMode.setSelected(true);
        // A segmented control always has one selected segment.
        modes.selectedToggleProperty().addListener((observable, before, after) -> {
            if (after == null) before.setSelected(true);
        });
        modeBar.setId("julia-mode");
        modeBar.getStyleClass().add("segmented-control");
        modeBar.setAccessibleText("Mode");
        modeBar.setMaxWidth(Region.USE_PREF_SIZE);
        var modeRow = new StackPane(modeBar);

        var speedLabel = new Label("Move speed");
        speedLabel.getStyleClass().add("speed-label");
        speedLabel.setLabelFor(speedChoice);
        speedChoice.setAccessibleText(speedLabel.getText());
        speedRow = new HBox(8, speedLabel, speedChoice);
        speedRow.setAlignment(Pos.CENTER_RIGHT);
        exploreDetails = new VBox(6, coordinates);

        pauseReason.setId("julia-map-pause");
        pauseReason.getStyleClass().add("speed-label");
        pauseReason.setWrapText(true);
        pauseReason.setVisible(false);
        var footer = new StackPane(speedRow, pathEditor.actions(), pauseReason);
        StackPane.setAlignment(pauseReason, Pos.CENTER_LEFT);
        boolean mac = System.getProperty("os.name", "").startsWith("Mac");
        var root = new VBox(8, modeRow, framedMap, exploreDetails, pathEditor.details(), footer) {
            @Override public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
                if (mac && attribute == AccessibleAttribute.CHILDREN) {
                    ObservableList<Node> children = FXCollections.observableArrayList();
                    collectAccessibleChildren(this, children);
                    return children;
                }
                return super.queryAccessibleAttribute(attribute, parameters);
            }
        };
        if (mac) {
            // Glass ignores ordinary layout parents. Give the floating tools a real AX
            // ancestor so resolving AXParent stops here instead of re-entering the view.
            root.setAccessibleRole(AccessibleRole.TOOL_BAR);
            root.setAccessibleText(getTitle());
        }
        // Only the map sets the panel's width, so switching modes keeps it.
        for (Region row : List.of(modeRow, exploreDetails, pathEditor.details(), footer)) {
            row.setMinWidth(0);
            row.setPrefWidth(0);
        }
        root.getStyleClass().add("julia-parameter-map");
        var scene = new Scene(root);
        scene.getStylesheets().add(Objects.requireNonNull(
                JuliaExplorer.class.getResource("julia-parameter-map.css")).toExternalForm());
        var appearance = scene.getPreferences();
        var platform = Platform.getPreferences();
        var dark = PseudoClass.getPseudoClass("dark");
        root.pseudoClassStateChanged(dark, appearance.getColorScheme() == ColorScheme.DARK);
        appearance.colorSchemeProperty().addListener((observable, before, after) ->
                root.pseudoClassStateChanged(dark, after == ColorScheme.DARK));
        root.styleProperty().bind(Bindings.createStringBinding(() -> accentStyle(platform.getAccentColor()),
                platform.accentColorProperty()));
        setScene(scene);
        setX(owner.getX() + 20);
        setY(owner.getY() + 60);
        updateLayout();
        pathEditor.setOnContentChanged(() -> {
            fitHeight();
            historyChanged.run();
        });
        modes.selectedToggleProperty().addListener((observable, before, after) -> {
            if (after == null || pathMode.isSelected() == pathEditor.isActive()) return;
            if (pathMode.isSelected()) {
                pressedPoint = null;
                if (editing) {
                    desired = displayed;
                    view.keepExplorerPointOnClose(desired);
                    commit();
                }
            }
            pathEditor.setActive(pathMode.isSelected());
            historyChanged.run();
            mapHelp.setText(pathEditor.isActive() ? PATH_HELP : EXPLORE_HELP);
            updateLayout();
            fitHeight();
        });
        map.setOnMousePressed(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            if (pathEditor.isActive()) {
                map.requestFocus();
                pathEditor.press(e.getX(), e.getY(), e.isAltDown());
                return;
            }
            view.latency().input("map_press");
            timer.stop();
            previousFrameTime = 0;
            pacing.reset(speedChoice.getValue());
            // Keep even a user-entered constant far outside the map reachable.
            unitsPerPoint = Math.max(PACING_UNIT,
                    Math.max(Math.abs(displayed.real()), Math.abs(displayed.imaginary())) / PACING_WIDTH);
            finish = false;
            pressedPoint = displayed;
            desired = displayed;
            replacePrevious = !editing;
            pressX = e.getX();
            pressY = e.getY();
            dragged = false;
        });
        map.setOnMouseDragged(e -> {
            if (!e.isPrimaryButtonDown()) return;
            if (pathEditor.isActive()) {
                pathEditor.drag(e.getX(), e.getY(), e.isShiftDown());
                return;
            }
            if (pressedPoint == null) return;
            view.latency().input("map_drag");
            if (!dragged && Math.hypot(e.getX() - pressX, e.getY() - pressY) < DRAG_THRESHOLD) return;
            dragged = true;
            editing = true;
            desired = dragPoint(e.getX(), e.getY(), e.isShiftDown());
            timer.start();
        });
        map.setOnMouseReleased(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            if (pathEditor.isActive()) {
                pathEditor.releaseAt(e.getX(), e.getY());
                return;
            }
            if (pressedPoint == null) return;
            view.latency().input("map_release");
            editing = true;
            desired = dragged ? dragPoint(e.getX(), e.getY(), e.isShiftDown()) : point(e.getX(), e.getY());
            finish = true;
            pressedPoint = null;
            timer.start();
        });
        getScene().setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                if (pathEditor.isPreviewing()) pathEditor.stop(true);
                else if (!pathEditor.revertPendingEdit()) close();
                e.consume();
            } else if (!isPaused() && pathEditor.isActive()
                    && !(getScene().getFocusOwner() instanceof javafx.scene.control.TextInputControl)) {
                if (e.getCode() == KeyCode.DELETE || e.getCode() == KeyCode.BACK_SPACE) {
                    pathEditor.removeSelected();
                    e.consume();
                } else if (e.getCode() == KeyCode.Z && e.isShortcutDown() && !e.isAltDown()) {
                    if (e.isShiftDown()) pathEditor.redo();
                    else pathEditor.undo();
                    e.consume();
                }
            }
        });
        Thread thumbnailLoader = Thread.ofVirtual().unstarted(this::loadThumbnail);
        // Glass on macOS can order the owner above its utility window. Without the bridge,
        // keep it raised only while the owner has focus. toFront() steals keyboard focus.
        ChangeListener<Boolean> raisePanel = (obs, old, focused) -> setAlwaysOnTop(focused);
        setOnShown(e -> {
            if (!MacContextMenu.configureUtilityWindow(this, owner) && System.getProperty("os.name").startsWith("Mac")) {
                owner.focusedProperty().addListener(raisePanel);
            }
            root.requestFocus();
            view.setJuliaExplorer(this);
            thumbnailLoader.start();
        });
        setOnHidden(e -> {
            owner.focusedProperty().removeListener(raisePanel);
            setAlwaysOnTop(false);
            thumbnailLoader.interrupt();
            timer.stop();
            pathEditor.release();
            boolean restorePreview = pathEditor.stop(false);
            view.setJuliaExplorer(null);
            if (restorePreview && owner.isShowing()) view.restoreAfterJuliaVideoPreview();
            if (editing && owner.isShowing()) {
                desired = displayed;
                view.keepExplorerPointOnClose(desired);
                commit();
            }
        });
    }

    // AppKit can re-enter Glass recursively while flattening ignored parents. Expose the
    // same visible controls directly, leaving each control in charge of its own subtree.
    private static void collectAccessibleChildren(Pane parent, ObservableList<Node> children) {
        for (Node child : parent.getChildren()) {
            if (!child.isVisible()) continue;
            var role = child.getAccessibleRole();
            if (role != AccessibleRole.PARENT && role != AccessibleRole.NODE) children.add(child);
            else if (child instanceof Pane layout) collectAccessibleChildren(layout, children);
        }
    }

    private static final String EXPLORE_HELP = "Click to move, drag to explore, or Shift-drag for fine adjustment.";
    private static final String PATH_HELP = "Click to add or select. Shift-drag for fine adjustment.\n"
            + "Option/Alt-drag to append a recorded path (at least two free points).";

    /** Shows the rows of the selected mode; a pause reason replaces the mode's bottom row. */
    private void updateLayout() {
        boolean path = pathEditor.isActive();
        boolean paused = isPaused();
        exploreDetails.setVisible(!path);
        exploreDetails.setManaged(!path);
        speedRow.setVisible(!path && !paused);
        pathEditor.actions().setVisible(path && !paused);
    }

    /**
     * Grows or shrinks the panel to the rows of the selected mode, keeping its width. The window
     * is not user-resizable, and sizeToScene() does not resize the shown panel on macOS.
     */
    private void fitHeight() {
        var scene = getScene();
        if (scene == null || !isShowing()) return;
        if (Double.isNaN(titleBarHeight)) titleBarHeight = getHeight() - scene.getHeight();
        // Styles such as an invalid field's border change the rows' height.
        scene.getRoot().applyCss();
        // The scene's height follows the window asynchronously, so aim at an absolute height.
        double height = Math.ceil(scene.getRoot().prefHeight(scene.getWidth())) + titleBarHeight;
        if (Math.abs(height - getHeight()) >= 0.5) setHeight(height);
    }

    static String accentStyle(Color accent) {
        double luminance = 0.2126 * linearComponent(accent.getRed())
                + 0.7152 * linearComponent(accent.getGreen()) + 0.0722 * linearComponent(accent.getBlue());
        // Choose the text color with the higher contrast against the menu highlight.
        return String.format(Locale.ROOT, "-fx-accent: rgb(%d,%d,%d); -fx-focused-text-base-color: %s;",
                Math.round(accent.getRed() * 255), Math.round(accent.getGreen() * 255),
                Math.round(accent.getBlue() * 255), luminance >= 0.17913 ? "black" : "white");
    }

    private static double linearComponent(double value) {
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private static HBox coordinate(String caption, String accessibleName, String id, Label value) {
        var label = new Label(caption);
        label.getStyleClass().add("coordinate-caption");
        label.setLabelFor(value);
        value.setId(id);
        value.getStyleClass().add("coordinate-value");
        value.setAccessibleHelp(accessibleName);
        var field = new HBox(6, label, value);
        field.setAlignment(Pos.BASELINE_LEFT);
        field.setPrefWidth(WIDTH / 2.0);
        field.setMinWidth(0);
        return field;
    }

    Pane map() {
        return map;
    }

    /** Follows a main-scene change: its Julia constant and the palette used for the map. */
    void syncScene(FractalScene scene) {
        if (!committed.equals(scene.juliaParameters())) resetToParameters(scene.juliaParameters());
        ColoringSettings coloring = thumbnailColoring(scene.coloring());
        if (!coloring.equals(thumbnailColoring)) {
            thumbnailColoring = coloring;
            colorThumbnail();
        }
    }

    // The thumbnail stops at 80 iterations, so it stretches the scene's color scale to show
    // the whole palette near the set's boundary. Any valid scene scale stays finite.
    private static final double THUMBNAIL_SCALE_FACTOR = 8;

    /**
     * The main scene's palette, color scale, offset and interior color, adapted to the thumbnail's iteration
     * limit, without frame-dependent (histogram) or orbit-trap coloring.
     */
    private static ColoringSettings thumbnailColoring(ColoringSettings scene) {
        return new ColoringSettings(scene.palette(), scene.paletteStops(),
                Math.min(scene.colorScale() * THUMBNAIL_SCALE_FACTOR, Double.MAX_VALUE),
                scene.offset(), false, OrbitTrap.NONE, scene.interiorColor());
    }

    ColoringSettings thumbnailColoring() {
        return thumbnailColoring;
    }

    boolean hasThumbnail() {
        return thumbnailSamples != null;
    }

    int thumbnailArgb(int x, int y) {
        return thumbnail.getPixelReader().getArgb(x, y);
    }

    boolean resetToParameters(JuliaParameters parameters) {
        boolean restorePreview = pathEditor.stop(false);
        timer.stop();
        editing = finish = false;
        pressedPoint = null;
        committed = submitted = desired = parameters;
        return restorePreview;
    }

    void pauseAfterRenderFailure() {
        if (editing && view.showsApproximateJuliaPoint(displayed)) {
            desired = displayed;
            commit(false);
        }
        FractalScene original = view.sceneSnapshot();
        boolean restorePreview = resetToParameters(original.juliaParameters());
        setPauseReason("Render failed. Retry via Render > Explore…");
        if (restorePreview) {
            // FAILED is published before the controller clears its busy state.
            Platform.runLater(() -> {
                if (getOwner().isShowing() && isPaused() && view.isLatencyIdle()
                        && original.equals(view.sceneSnapshot())) {
                    view.restoreAfterJuliaVideoPreview();
                }
            });
        }
    }

    void setPreviewSupported(boolean supported) {
        var coloring = view.sceneSnapshot().coloring();
        if (supported) setPauseReason(null);
        else if (coloring.histogramColoring()) setPauseReason("Paused. Turn off Histogram Coloring.");
        else if (coloring.orbitTrap() != OrbitTrap.NONE) setPauseReason("Paused. Turn off the orbit trap.");
        else setPauseReason("Paused. Zoom out to resume.");
    }

    private void setPauseReason(String reason) {
        boolean paused = reason != null;
        if (paused) pauseReason.setText(reason);
        if (paused == pauseReason.isVisible()) return;
        if (paused) pathEditor.release();
        pauseReason.setVisible(paused);
        map.setDisable(paused);
        modeBar.setDisable(paused);
        pathEditor.details().setDisable(paused);
        historyChanged.run();
        updateLayout();
    }

    /** The view this map edits. */
    FractalView view() {
        return view;
    }

    void setOnHistoryChanged(Runnable action) {
        historyChanged = action;
    }

    JuliaVideoPathEditor focusedPath() {
        return isFocused() && pathEditor.isActive() ? pathEditor : null;
    }

    boolean isPaused() {
        return pauseReason.isVisible();
    }

    boolean isEditing() {
        return editing;
    }

    boolean isPreviewingVideo() {
        return pathEditor.isPreviewing();
    }

    /** Whether the main view shows, or is about to show, a keyframe or preview frame of the path draft. */
    boolean showsTransientPathFrame() {
        return pathEditor.showsTransientFrame();
    }

    JuliaParameters stopAtVisiblePoint() {
        JuliaParameters point = editing ? displayed : committed;
        resetToParameters(point);
        return point;
    }

    JuliaParameters prepareForMainViewRender() {
        pathEditor.stop(false);
        submitted = editing ? displayed : committed;
        previousFrameTime = 0;
        replacePrevious = false;
        pacing.reset();
        return submitted;
    }

    void closeWithoutCommit() {
        pathEditor.stop(false);
        editing = false;
        close();
    }

    private static final int BOUNDARY_ITERATIONS = 1_000;

    private void loadThumbnail() {
        var scene = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE)
                .withIterations(new IterationSettings(80, 0));
        try (var renderer = new ScenePreviewRenderer()) {
            Thread worker = Thread.currentThread();
            SamplePlane samples = renderer.renderSamples(scene, WIDTH, HEIGHT, worker::isInterrupted);
            if (samples == null) return;
            // The boundary needs more iterations than the colors: slowly escaping points near
            // the set would otherwise widen its interior.
            SamplePlane boundarySamples = renderer.renderSamples(
                    scene.withIterations(new IterationSettings(BOUNDARY_ITERATIONS, 0)), WIDTH, HEIGHT, worker::isInterrupted);
            if (boundarySamples == null) return;
            var field = MandelbrotBoundaryDistance.of(boundarySamples, GRID, BOUNDARY_FIELD_RANGE);
            javafx.application.Platform.runLater(() -> {
                if (!isShowing()) return;
                thumbnailSamples = samples;
                boundary = field;
                colorThumbnail();
            });
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.CancellationException cancelled) {
            if (!Thread.currentThread().isInterrupted()) throw cancelled;
        }
    }

    /**
     * Distance from the Mandelbrot set's boundary in pacing points, at most
     * {@link JuliaFramePacing#BOUNDARY_RANGE}, whatever the gesture's scale; unknown, so not
     * limiting, until the thumbnail has loaded.
     */
    double boundaryDistance(JuliaParameters c) {
        if (boundary == null) return Double.POSITIVE_INFINITY;
        return Math.min(JuliaFramePacing.BOUNDARY_RANGE,
                boundary.pixels(c.real(), c.imaginary()) * PACING_POINTS_PER_MAP_POINT);
    }

    private void colorThumbnail() {
        if (thumbnailSamples == null) return;
        int[] pixels = new int[WIDTH * HEIGHT];
        colorizer.color(thumbnailSamples, java.nio.IntBuffer.wrap(pixels), thumbnailColoring.createStrategy(thumbnailSamples));
        thumbnail.getPixelWriter().setPixels(0, 0, WIDTH, HEIGHT, PixelFormat.getIntArgbInstance(), pixels, 0, WIDTH);
    }

    private void fillThumbnail(int argb) {
        int[] pixels = new int[WIDTH * HEIGHT];
        java.util.Arrays.fill(pixels, 0xff000000 | argb);
        thumbnail.getPixelWriter().setPixels(0, 0, WIDTH, HEIGHT, PixelFormat.getIntArgbInstance(), pixels, 0, WIDTH);
    }

    private void commit() {
        commit(true);
    }

    /** With {@code settle}, a CPU map then renders the exact frame of the point. */
    private void commit(boolean settle) {
        timer.stop();
        editing = finish = false;
        committed = submitted = desired;
        view.latency().boundary("map_committed");
        if (settle) view.settleExplorerPoint(desired);
        else view.commitExplorerPoint(desired);
    }

    private JuliaParameters dragPoint(double x, double y, boolean fine) {
        if (!fine) return point(x, y);
        return point(mapX(pressedPoint) + (x - pressX) * 0.1, mapY(pressedPoint) + (y - pressY) * 0.1);
    }

    static JuliaParameters point(double x, double y) {
        return new JuliaParameters(GRID.originReal() + GRID.realStep() * Math.clamp(x, 0, WIDTH - 1),
                GRID.originImaginary() - GRID.imaginaryStep() * Math.clamp(y, 0, HEIGHT - 1));
    }

    private JuliaParameters nextClickPoint(long now, boolean idle) {
        if (idle) view.observeExplorerFrame(pacing);
        if (previousFrameTime == 0) {
            previousFrameTime = now;
            return submitted;
        }
        long elapsed = now - previousFrameTime;
        previousFrameTime = now;
        double distance = distanceInPacingPoints(submitted, desired, unitsPerPoint);
        double advance = pacing.advance(distance, elapsed, boundaryDistance(submitted));
        if (advance == 0 && distance > 0) return submitted;
        return advance >= distance ? desired : interpolate(submitted, desired, advance / distance);
    }

    private JuliaParameters nextDragPoint(long now) {
        // The first frame of a motion counts as one step, so a drag responds at once.
        long elapsed = previousFrameTime == 0 ? DRAG_STEP_NANOS : now - previousFrameTime;
        previousFrameTime = now;
        return nextFramePoint(submitted, desired, unitsPerPoint, elapsed);
    }

    /**
     * The drag point after {@code elapsedNanos}: {@link #DRAG_FRACTION} of the remaining
     * distance per {@link #DRAG_STEP_NANOS}, compounded, so the motion takes the same time
     * at any frame rate. A longer frame counts as {@link JuliaFramePacing#MAX_FRAME_SECONDS},
     * so a stall does not become a jump.
     */
    static JuliaParameters nextFramePoint(JuliaParameters start, JuliaParameters target, double unitsPerPoint,
                                          long elapsedNanos) {
        // Finish at the exact target once the remaining distance is subpixel on the map.
        if (distanceInPacingPoints(start, target, unitsPerPoint) <= JuliaFramePacing.SNAP_DISTANCE) return target;
        double steps = Math.min(Math.max(0, elapsedNanos) * 1e-9, JuliaFramePacing.MAX_FRAME_SECONDS)
                / (DRAG_STEP_NANOS * 1e-9);
        return interpolate(start, target, dragFraction(steps));
    }

    /** Fraction of the remaining distance closed over {@code steps} drag steps. */
    static double dragFraction(double steps) {
        return 1 - Math.pow(1 - DRAG_FRACTION, steps);
    }

    private static double distanceInPacingPoints(JuliaParameters start, JuliaParameters target, double unitsPerPoint) {
        return Math.hypot((target.real() - start.real()) / unitsPerPoint,
                (target.imaginary() - start.imaginary()) / unitsPerPoint);
    }

    static JuliaParameters interpolate(JuliaParameters start, JuliaParameters end, double t) {
        if (t >= 1) return end;
        return new JuliaParameters(start.real() * (1 - t) + end.real() * t,
                start.imaginary() * (1 - t) + end.imaginary() * t);
    }

    static double mapX(JuliaParameters c) { return (c.real() - GRID.originReal()) / GRID.realStep(); }
    static double mapY(JuliaParameters c) { return (GRID.originImaginary() - c.imaginary()) / GRID.imaginaryStep(); }

    void showPublishedPoint(JuliaParameters c) {
        if (!c.equals(displayed)) {
            realCoordinate.setText(formatCoordinate(c.real()));
            imaginaryCoordinate.setText(formatCoordinate(c.imaginary()));
            displayed = c;
        }
        double x = mapX(c), y = mapY(c);
        marker.setVisible(x >= 0 && x < WIDTH && y >= 0 && y < HEIGHT);
        if (marker.isVisible()) {
            marker.setCenterX(x);
            marker.setCenterY(y);
        }
    }

    private String formatCoordinate(double value) {
        double magnitude = Math.abs(value);
        // Keep user-entered off-map constants readable in the fixed-width row.
        if (magnitude >= 1_000_000) return String.format(Locale.ROOT, "%.3e", value);
        return coordinateFormat.format(magnitude < 0.0005 ? 0 : value);
    }
}
