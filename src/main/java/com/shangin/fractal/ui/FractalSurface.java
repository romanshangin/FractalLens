package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.ColoringStrategy;
import com.shangin.fractal.coloring.HistogramPaletteColoring;
import com.shangin.fractal.coloring.Palette;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.*;
import com.shangin.fractal.scene.ColoringSettings;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.InteractiveRenderMode;
import com.shangin.fractal.scene.WidePreviewSettings;
import com.shangin.fractal.scene.IterationSettings;
import com.shangin.fractal.scene.JuliaParameters;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Rectangle2D;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Affine;
import javafx.stage.Window;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * JavaFX surface that owns display buffers, applies interaction previews, and
 * publishes progressively colored regions to a PixelBuffer-backed image.
 */
public final class FractalSurface extends Region {

    private final InteractionLatency latency = new InteractionLatency();
    /** Receives the scene of every frame that becomes the displayed image, exact or approximate. */
    private Consumer<FractalScene> framePublished = ignored -> {};
    private Runnable setReplaced = () -> {};

    public InteractionLatency latency() { return latency; }

    private final ImageView widePreviewImageView = new ImageView();
    private final Affine widePreviewTransform = new Affine();
    private WidePreviewSnapshot widePreviewSnapshot;
    private Consumer<WidePreviewSnapshot> previewChanged = ignored -> {};

    void setOnWidePreviewChanged(Consumer<WidePreviewSnapshot> listener) {
        previewChanged = Objects.requireNonNull(listener);
    }
    private javafx.scene.image.WritableImage widePreviewImage;
    private int[] widePreviewUpload;
    private RenderJob widePreviewTarget;
    private ColoringSettings widePreviewColoring;
    private IterationSettings widePreviewIterations;
    private WidePreviewSettings widePreviewSettings;

    private final Affine previewTransform = new Affine();
    private final Affine retainedPreviewTransform = new Affine();
    private final Affine progressivePreviewTransform = new Affine();
    private final ImageView baseImageView = new ImageView();
    private final ImageView retainedImageView = new ImageView();
    private final ImageView progressiveImageView = new ImageView();
    private final FractalColorizer colorizer = new FractalColorizer();

    private SurfaceBuffer stagingFrame;
    private SurfaceBuffer displayedFrame;
    private SurfaceBuffer retainedProgressFrame;
    private ValidityMask stagingRefinementValidity;
    private ValidityMask displayedRefinementValidity;
    private ValidityMask retainedProgressRefinementValidity;
    private RenderFrame stagingRenderFrame;
    private RenderFrame displayedRenderFrame;
    private RenderFrame retainedProgressRenderFrame;
    private FractalScene displayedScene;
    private Viewport displayedViewport;
    private Viewport previewTargetViewport;
    private boolean initialResizePreview;

    private Runnable renderScaleChangedHandler = () -> {};
    private Window observedWindow;
    private final ChangeListener<Window> windowListener =
            (observable, oldWindow, newWindow) -> observeWindow(newWindow);
    private final ChangeListener<Number> outputScaleListener =
            (observable, oldScale, newScale) -> updateWindowScale();

    private final ChangeListener<Boolean> windowFocusListener = (observable, wasFocused, focused) -> {
        if (focused) repaintVisibleLayers();
    };

    private int renderWidth;
    private int renderHeight;
    private double outputScaleX = 1.0;
    private double outputScaleY = 1.0;

    public FractalSurface() {
        setMinSize(0, 0);
        configureImageViews();
        configureClip();
        configureHiDpi();
        getChildren().addAll(baseImageView, retainedImageView, progressiveImageView, widePreviewImageView);
    }

    /** Keeps presentation-only reserve pixels only while their formula and colors remain compatible. */
    public void prepareWidePreview(RenderJob target, ColoringSettings coloring,
                                   IterationSettings iterations, WidePreviewSettings settings) {
        if (widePreviewTarget != null && (!widePreviewTarget.formula().equals(target.formula())
                || !Objects.equals(widePreviewIterations, iterations)
                || !Objects.equals(widePreviewColoring, coloring)
                || !Objects.equals(widePreviewSettings, settings))) {
            clearWidePreview();
        }
        widePreviewTarget = target;
        widePreviewColoring = coloring;
        widePreviewIterations = iterations;
        widePreviewSettings = settings;
        projectWidePreview(target.viewport(), target.width(), target.height());
    }

    /** Uploads a separate low-resolution raster underneath all exact/AA images. */
    public void displayWidePreview(WidePreviewSnapshot snapshot) {
        if (widePreviewTarget == null || !widePreviewSettings.enabled()
                || !snapshot.plan().settings().equals(widePreviewSettings)) return;
        RenderJob source = snapshot.plan().job();
        if (!source.formula().equals(widePreviewTarget.formula())) return;
        if (widePreviewImage == null || widePreviewImage.getWidth() != source.width()
                || widePreviewImage.getHeight() != source.height()) {
            widePreviewImage = new javafx.scene.image.WritableImage(source.width(), source.height());
            widePreviewUpload = new int[source.width() * source.height()];
        }
        snapshot.copyColorsInto(widePreviewUpload);
        widePreviewImage.getPixelWriter().setPixels(0, 0, source.width(), source.height(),
                javafx.scene.image.PixelFormat.getIntArgbInstance(), widePreviewUpload, 0, source.width());
        widePreviewSnapshot = snapshot;
        previewChanged.accept(snapshot);
        widePreviewImageView.setImage(widePreviewImage);
        projectWidePreview(widePreviewTarget.viewport(), widePreviewTarget.width(), widePreviewTarget.height());
    }

    public void clearWidePreview() {
        widePreviewSnapshot = null;
        previewChanged.accept(null);
        widePreviewImageView.setImage(null);
    }

    private void projectWidePreview(Viewport target, int width, int height) {
        if (widePreviewSnapshot == null || getWidth() < 2 || getHeight() < 2) return;
        RenderJob source = widePreviewSnapshot.plan().job();
        applyPreviewTransform(widePreviewTransform, source.viewport(), target,
                source.width(), source.height(), width, height, getWidth(), getHeight());
    }

    /**
     * Runs before a progressive frame of another fractal, Julia constant, Nova relaxation,
     * Lyapunov, fern or L-system parameters than an image on this surface is prepared, so the
     * owner can cover the old image.
     */
    void setOnSetReplaced(Runnable listener) {
        setReplaced = Objects.requireNonNull(listener);
    }

    private boolean showsAnotherSet(FormulaDefinition formula) {
        return displayedFrame != null && !FormulaDefinition.forScene(displayedScene).drawsSameSetAs(formula)
                || drawsAnotherSet(stagingRenderFrame, formula)
                || drawsAnotherSet(retainedProgressRenderFrame, formula);
    }

    private static boolean drawsAnotherSet(RenderFrame frame, FormulaDefinition formula) {
        return frame != null && !frame.request().formula().drawsSameSetAs(formula);
    }

    /**
     * After a failed render, drops unfinished images of another set than the completed frame,
     * or than the latest unfinished one when no frame has completed, so revealing the surface
     * never shows two sets at once.
     */
    void dropUnfinishedFramesOfAnotherSet() {
        FormulaDefinition kept = displayedFrame != null ? FormulaDefinition.forScene(displayedScene)
                : stagingRenderFrame != null ? stagingRenderFrame.request().formula() : null;
        if (kept == null) return;
        if (drawsAnotherSet(stagingRenderFrame, kept)) {
            progressiveImageView.setImage(null);
            stagingRenderFrame = null;
        }
        if (drawsAnotherSet(retainedProgressRenderFrame, kept)) {
            retainedImageView.setImage(null);
            retainedProgressFrame = null;
            retainedProgressRenderFrame = null;
            retainedProgressRefinementValidity = null;
        }
    }

    /** Prepares the staging buffer for a new progressive frame. */
    public void beginProgressiveRender(
            RenderFrame renderFrame,
            RenderFrame plannerSourceFrame,
            InteractiveRenderMode renderMode
    ) {
        Objects.requireNonNull(renderMode);

        if (renderWidth < 2 || renderHeight < 2) {
            return;
        }

        if (showsAnotherSet(renderFrame.request().formula())) setReplaced.run();

        if (ProgressiveFrameRetention.shouldReplaceRetained(
                stagingRenderFrame,
                renderFrame,
                progressiveImageView.getImage() != null,
                plannerSourceFrame,
                retainedProgressRenderFrame
        )) {
            retainVisibleProgress();
            stagingFrame = null;
            stagingRefinementValidity = null;
        } else if (stagingRenderFrame != null && stagingRenderFrame != renderFrame) {
            progressiveImageView.setImage(null);
        }

        int width = renderFrame.request().width();
        int height = renderFrame.request().height();
        if (stagingFrame == null || !stagingFrame.matches(width, height)) {
            stagingFrame = new SurfaceBuffer(width, height);
            stagingRefinementValidity = new ValidityMask(width, height);
        }

        if (stagingRenderFrame != renderFrame) {
            stagingFrame.clear();
            stagingRefinementValidity.clear();
        }

        stagingRenderFrame = renderFrame;
        progressivePreviewTransform.setToIdentity();
        progressiveImageView.setImage(
                !initialResizePreview && InteractiveRenderPresentation.showsBaseProgress(renderMode)
                        ? stagingFrame.image()
                        : null
        );
    }

    private void configureImageViews() {
        configureImageView(widePreviewImageView);
        widePreviewImageView.setMouseTransparent(true);
        widePreviewImageView.setViewOrder(1);
        widePreviewImageView.getTransforms().add(widePreviewTransform);
        configureImageView(baseImageView);
        configureImageView(retainedImageView);
        configureImageView(progressiveImageView);

        baseImageView
                .getTransforms()
                .add(previewTransform);

        retainedImageView
                .getTransforms()
                .add(retainedPreviewTransform);

        progressiveImageView
                .getTransforms()
                .add(progressivePreviewTransform);

        progressiveImageView.setMouseTransparent(true);
        retainedImageView.setMouseTransparent(true);
    }

    private void retainVisibleProgress() {
        retainedProgressFrame = stagingFrame;
        retainedProgressRenderFrame = stagingRenderFrame;
        retainedProgressRefinementValidity = stagingRefinementValidity;
        retainedPreviewTransform.setToTransform(progressivePreviewTransform);
        retainedImageView.setImage(initialResizePreview ? null : stagingFrame.image());
        progressiveImageView.setImage(null);
    }

    private void configureImageView(
            ImageView imageView
    ) {
        imageView.setManaged(false);
        imageView.setPreserveRatio(false);
        imageView.setSmooth(false);

        imageView.fitWidthProperty()
                .bind(widthProperty());

        imageView.fitHeightProperty()
                .bind(heightProperty());
    }

    /** Colors and publishes regions completed by the background renderer. */
    public void displayProgress(
            RenderProgressBatch progress,
            ColoringStrategy coloring,
            InteractiveRenderMode renderMode
    ) {
        Objects.requireNonNull(renderMode);

        if (!InteractiveRenderPresentation.showsBaseProgress(renderMode)) {
            return;
        }

        if (stagingFrame == null) {
            return;
        }

        RenderFrame renderFrame = progress.frame();

        if (stagingRenderFrame != renderFrame) {
            return;
        }

        SamplePlane data = renderFrame.samplePlane();

        if (data.width() != stagingFrame.width() || data.height() != stagingFrame.height()) {
            return;
        }

        if (progress.regions().isEmpty()) {
            return;
        }

        ValidityMask refinementToPreserve = stagingRefinementValidity.readyPixelCount() == 0
                ? null
                : stagingRefinementValidity;
        for (RenderRegion region : progress.regions()) {
            colorizer.colorRegion(
                    data,
                    stagingFrame.intBuffer(),
                    coloring,
                    region,
                    refinementToPreserve
            );
        }

        Rectangle2D dirtyRegion = dirtyRegion(progress.regions());

        stagingFrame.pixelBuffer().updateBuffer(
                pixelBuffer -> dirtyRegion
        );
        if (progressiveImageView.getImage() == stagingFrame.image()) latency.mark("base_publish");

    }

    private static Rectangle2D dirtyRegion(
            List<RenderRegion> regions
    ) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;

        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;

        for (RenderRegion region : regions) {
            minX = Math.min(minX, region.x());

            minY = Math.min(minY, region.y());

            maxX = Math.max(maxX, region.x() + region.width());

            maxY = Math.max(maxY, region.y() + region.height());
        }

        return new Rectangle2D(
                minX,
                minY,
                maxX - minX,
                maxY - minY
        );
    }

    public void completeProgressiveRender(
            RenderFrame renderFrame,
            FractalScene scene
    ) {

        if (stagingFrame == null || stagingRenderFrame != renderFrame) {
            return;
        }

        promoteStagingFrame(renderFrame, scene);
    }

    /**
     * Shows a complete approximate frame from the Julia GPU kernel. It has no samples,
     * so {@link #completedRender()} stays empty: the frame is never recolored from
     * samples, refined, reused for pan or exported. Returns false, showing nothing,
     * when the surface was resized after the frame was requested.
     */
    public boolean displayApproximateFrame(FractalScene scene, int width, int height, int[] colors) {
        Objects.requireNonNull(scene);
        Objects.requireNonNull(colors);
        if (width != renderWidth || height != renderHeight || colors.length != (long) width * height) {
            return false;
        }
        if (stagingFrame == null || !stagingFrame.matches(width, height)) {
            stagingFrame = new SurfaceBuffer(width, height);
            stagingRefinementValidity = new ValidityMask(width, height);
        }
        long copyStart = System.nanoTime();
        stagingFrame.publish(colors);
        long copied = System.nanoTime();
        latency.measured("approximate_copy", copied, copied - copyStart);
        stagingRefinementValidity.clear();
        promoteStagingFrame(null, scene);
        latency.frame("approximate_publish");
        return true;
    }

    void setOnFramePublished(Consumer<FractalScene> listener) {
        framePublished = Objects.requireNonNull(listener);
    }

    /** Shows preserved refined pixels and prepares the overlay for new AA tiles. */
    public void beginRefinedRender(RenderFrame frame) {
        if (stagingFrame == null || stagingRenderFrame != frame) {
            return;
        }
        stagingFrame.clearExcept(stagingRefinementValidity);
        progressivePreviewTransform.setToIdentity();
        progressiveImageView.setImage(initialResizePreview ? null : stagingFrame.image());
    }

    private void promoteStagingFrame(
            RenderFrame renderFrame,
            FractalScene scene
    ) {
        SurfaceBuffer oldDisplayed =
                displayedFrame;
        ValidityMask oldDisplayedValidity = displayedRefinementValidity;

        displayedFrame =
                stagingFrame;
        displayedRefinementValidity = stagingRefinementValidity;

        stagingFrame =
                oldDisplayed;
        stagingRefinementValidity = oldDisplayedValidity;

        displayedRenderFrame = renderFrame;
        displayedScene = Objects.requireNonNull(scene);
        displayedViewport = scene.viewport();
        stagingRenderFrame = null;

        baseImageView.setImage(
                displayedFrame.image()
        );

        resetPreview();

        progressiveImageView.setImage(null);
        retainedImageView.setImage(null);
        retainedProgressFrame = null;
        retainedProgressRenderFrame = null;
        retainedProgressRefinementValidity = null;
        latency.mark("frame_promoted");
        framePublished.accept(scene);
    }

    public void resizeBuffer(
            int logicalWidth,
            int logicalHeight
    ) {
        // Update dimensions even when the spare buffer happens to match.
        // Keep visible progress until beginProgressiveRender can retain/copy it.
        renderWidth = renderWidthFor(logicalWidth);
        renderHeight = renderHeightFor(logicalHeight);
    }

    // Equal parity keeps the center on the same sample grid during resize.
    public int renderWidthFor(int logicalWidth) {
        return Math.max(2, 2 * (int) Math.ceil(logicalWidth * outputScaleX / 2));
    }

    public int renderHeightFor(int logicalHeight) {
        return Math.max(2, 2 * (int) Math.ceil(logicalHeight * outputScaleY / 2));
    }

    public int renderWidth() {
        return renderWidth;
    }

    public int renderHeight() {
        return renderHeight;
    }

    void observeJuliaFrame(JuliaFramePacing pacing) {
        if (displayedFrame != null) {
            pacing.observe(displayedFrame.intBuffer().array(), displayedFrame.width(), displayedFrame.height());
        }
    }

    boolean showsApproximateJuliaPoint(JuliaParameters point) {
        JuliaParameters displayed = displayedJuliaPoint();
        return displayedRenderFrame == null && displayed != null && displayed.equals(point);
    }

    JuliaParameters displayedJuliaPoint() {
        return displayedFrame != null && displayedScene.fractal() == FractalPreset.JULIA
                ? displayedScene.juliaParameters() : null;
    }

    public boolean hasCompletedFrame() {
        return displayedFrame != null;
    }

    /** Drops every image and display buffer; only the background stays until the next render. */
    public void releaseFrames() {
        resetPreview();
        baseImageView.setImage(null);
        retainedImageView.setImage(null);
        progressiveImageView.setImage(null);
        clearWidePreview();
        widePreviewImage = null;
        widePreviewUpload = null;
        widePreviewTarget = null;
        stagingFrame = null;
        displayedFrame = null;
        retainedProgressFrame = null;
        stagingRefinementValidity = null;
        displayedRefinementValidity = null;
        retainedProgressRefinementValidity = null;
        stagingRenderFrame = null;
        displayedRenderFrame = null;
        retainedProgressRenderFrame = null;
        displayedScene = null;
        displayedViewport = null;
    }

    public CompletedRender completedRender() {
        if (displayedRenderFrame == null || displayedScene == null) {
            return null;
        }

        return new CompletedRender(displayedScene, displayedRenderFrame);
    }

    /** Sample completion alone does not guarantee that AA colors were published. */
    public boolean hasCompleteRefinement(RenderFrame frame) {
        return stagingRenderFrame == frame && stagingRefinementValidity != null
                && stagingRefinementValidity.isComplete();
    }

    /**
     * Applies one refined tile only when it belongs to the visible frame.
     * Returns the number of newly refined pixels, or zero when the tile is stale.
     */
    public int applyAntialiasing(
            RenderFrame frame,
            RenderRegion region,
            int[] colors
    ) {
        if (displayedRenderFrame != frame || displayedFrame == null) {
            return 0;
        }
        applyTile(displayedFrame, region, colors);
        int refined = displayedRefinementValidity.markReadyCountingNew(region);
        latency.mark("aa_publish");
        return refined;
    }

    /**
     * Publishes one quality-mode AA tile into the current staging frame.
     * Returns the number of newly refined pixels, or zero when the tile is stale.
     */
    public int displayRefinedTile(
            RenderFrame frame,
            RenderRegion region,
            int[] colors
    ) {
        if (stagingRenderFrame != frame || stagingFrame == null) {
            return 0;
        }
        applyTile(stagingFrame, region, colors);
        int refined = stagingRefinementValidity.markReadyCountingNew(region);
        latency.mark("aa_publish");
        return refined;
    }

    /** Number of {@code frame}'s pixels that already show AA colors, without copying them. */
    public int refinedPixelCount(RenderFrame frame) {
        if (stagingRenderFrame == frame && stagingFrame != null && stagingRefinementValidity != null) {
            return stagingRefinementValidity.readyPixelCount();
        }
        if (displayedRenderFrame == frame && displayedFrame != null && displayedRefinementValidity != null) {
            return displayedRefinementValidity.readyPixelCount();
        }
        return 0;
    }

    /** Copies current refined colors and their validity for background AA reuse. */
    public RefinedPixelSnapshot refinedPixelSnapshot(RenderFrame frame) {
        if (stagingRenderFrame == frame
                && stagingFrame != null
                && stagingRefinementValidity != null) {
            return new RefinedPixelSnapshot(
                    stagingFrame.width(),
                    stagingFrame.height(),
                    stagingFrame.intBuffer().array(),
                    stagingRefinementValidity
            );
        }
        if (displayedRenderFrame == frame
                && displayedFrame != null
                && displayedRefinementValidity != null) {
            return new RefinedPixelSnapshot(
                    displayedFrame.width(),
                    displayedFrame.height(),
                    displayedFrame.intBuffer().array(),
                    displayedRefinementValidity
            );
        }
        return RefinedPixelSnapshot.empty(frame.request().width(), frame.request().height());
    }

    private static void applyTile(
            SurfaceBuffer buffer,
            RenderRegion region,
            int[] colors
    ) {
        Objects.requireNonNull(region);
        Objects.requireNonNull(colors);

        if (region.x() < 0
                || region.y() < 0
                || region.x() + region.width() > buffer.width()
                || region.y() + region.height() > buffer.height()
                || colors.length != region.width() * region.height()) {
            throw new IllegalArgumentException("AA tile dimensions do not match frame");
        }

        int[] target = buffer.intBuffer().array();
        for (int row = 0; row < region.height(); row++) {
            System.arraycopy(
                    colors,
                    row * region.width(),
                    target,
                    (region.y() + row) * buffer.width() + region.x(),
                    region.width()
            );
        }
        buffer.pixelBuffer().updateBuffer(ignored -> new Rectangle2D(
                region.x(),
                region.y(),
                region.width(),
                region.height()
        ));
    }

    private void resetPreview() {
        initialResizePreview = false;
        previewTransform.setToIdentity();
        retainedPreviewTransform.setToIdentity();
        progressivePreviewTransform.setToIdentity();
        previewTargetViewport = null;
    }

    public void setOutputScale(
            double outputScaleX,
            double outputScaleY)
    {
        if (!Double.isFinite(outputScaleX)
                || outputScaleX <= 0.0
                || !Double.isFinite(outputScaleY)
                || outputScaleY <= 0.0) {

            throw new IllegalArgumentException("Output scale must be positive and finite");
        }

        this.outputScaleX = outputScaleX;
        this.outputScaleY = outputScaleY;
    }

    /** Transforms the last completed image as an immediate pan/zoom preview. */
    public void showPreview(Viewport targetViewport) {
        initialResizePreview = false;
        showPreview(targetViewport, renderWidth, renderHeight);
    }

    /** Keep one full-window image until a refitted overview is ready to replace it. */
    public void showInitialResizePreview() {
        if (displayedFrame == null) {
            return;
        }
        resetPreview();
        initialResizePreview = true;
        // ImageView fit dimensions follow the surface, so this stretches without
        // accumulating projections from intermediate window aspect ratios.
        baseImageView.setImage(displayedFrame.image());
        retainedImageView.setImage(null);
        progressiveImageView.setImage(null);
    }

    /** Projects every visible layer using its own source dimensions. */
    public void showResizePreview(Viewport targetViewport, int targetWidth, int targetHeight) {
        initialResizePreview = false;
        showPreview(targetViewport, targetWidth, targetHeight);
        // A resized image is presentation only, never evidence of computed samples.
        previewTargetViewport = null;
    }

    private void showPreview(Viewport targetViewport, int targetWidth, int targetHeight) {

        double width = getWidth();
        double height = getHeight();

        if (width < 2 || height < 2 || renderWidth < 2 || renderHeight < 2) {
            return;
        }

        previewTargetViewport = targetViewport;
        projectWidePreview(targetViewport, targetWidth, targetHeight);

        if (displayedViewport != null) {
            applyPreviewTransform(
                previewTransform,
                displayedViewport,
                targetViewport,
                displayedFrame.width(),
                displayedFrame.height(),
                targetWidth,
                targetHeight,
                width,
                height
            );
        }

        if (stagingRenderFrame != null) {
            applyPreviewTransform(
                    progressivePreviewTransform,
                    stagingRenderFrame.request().viewport(),
                    targetViewport,
                    stagingRenderFrame.request().width(),
                    stagingRenderFrame.request().height(),
                    targetWidth,
                    targetHeight,
                    width,
                    height
            );
        }

        if (retainedProgressRenderFrame != null) {
            applyPreviewTransform(
                    retainedPreviewTransform,
                    retainedProgressRenderFrame.request().viewport(),
                    targetViewport,
                    retainedProgressRenderFrame.request().width(),
                    retainedProgressRenderFrame.request().height(),
                    targetWidth,
                    targetHeight,
                    width,
                    height
            );
        }
        if (displayedViewport != null || stagingRenderFrame != null || retainedProgressRenderFrame != null) {
            latency.preview();
        }
    }

    /** Returns the display-only area covered by a scaled zoom-out preview. */
    public Optional<RenderRegion> approximatePreviewCoverage(Viewport targetViewport) {
        Objects.requireNonNull(targetViewport);

        if (!targetViewport.equals(previewTargetViewport)
                || displayedViewport == null
                || displayedFrame == null
                || renderWidth < 2
                || renderHeight < 2) {
            return Optional.empty();
        }

        return FrameReprojection.approximateCoverage(
                displayedViewport,
                targetViewport,
                renderWidth,
                renderHeight
        );
    }

    private static void applyPreviewTransform(
            Affine transform,
            Viewport source,
            Viewport targetViewport,
            int sourceWidth,
            int sourceHeight,
            int targetWidth,
            int targetHeight,
            double displayWidth,
            double displayHeight
    ) {
        ViewportProjection projection = ViewportProjection.betweenImageBounds(
                source, targetViewport,
                sourceWidth, sourceHeight,
                targetWidth, targetHeight,
                displayWidth, displayHeight);

        transform.setToIdentity();
        transform.setMxx(projection.scaleX());
        transform.setMyy(projection.scaleY());
        transform.setTx(projection.translateX());
        transform.setTy(projection.translateY());
    }

    public void recolor(
            ColoringStrategy coloring,
            ColoringSettings settings
    ) {
        if (displayedRenderFrame == null || displayedFrame == null) {
            return;
        }

        colorizer.color(displayedRenderFrame.samplePlane(), displayedFrame.intBuffer(), coloring);
        invalidateRefinement();

        if (displayedScene != null) {
            displayedScene = displayedScene.withColoring(settings);
        }

        displayedFrame.update();
    }

    /** Replaces the visible frame's colors with its base colors and drops its AA pixels. */
    public void showBaseColors(RenderFrame frame, ColoringStrategy coloring, FractalScene scene) {
        if (displayedRenderFrame != frame || displayedFrame == null) {
            return;
        }
        colorizer.color(frame.samplePlane(), displayedFrame.intBuffer(), coloring);
        invalidateRefinement();
        displayedScene = Objects.requireNonNull(scene);
        displayedFrame.update();
    }

    /** Puts AA pixels hidden by Base only back on the visible frame, with their validity. */
    public void restoreRefinement(RenderFrame frame, RefinedPixelSnapshot refined) {
        if (displayedRenderFrame != frame || displayedFrame == null || displayedRefinementValidity == null
                || refined.width() != displayedFrame.width() || refined.height() != displayedFrame.height()) {
            return;
        }
        int[] pixels = displayedFrame.intBuffer().array();
        int width = refined.width();
        for (int y = 0; y < refined.height(); y++) {
            for (int x = 0; x < width; x++) {
                if (refined.isRefined(x, y)) {
                    pixels[y * width + x] = refined.color(x, y);
                }
            }
        }
        displayedRefinementValidity.copyFrom(refined.validity());
        displayedFrame.update();
    }

    /**
     * Puts AA pixels retained for a cached frame on the staging frame prepared for its
     * reuse, with their validity, so later base coloring preserves them and the AA pass
     * skips them. Returns false, changing nothing, unless {@code frame} is being staged
     * at the snapshot's size.
     */
    public boolean restoreStagingRefinement(RenderFrame frame, RefinedPixelSnapshot refined) {
        Objects.requireNonNull(refined);
        if (stagingRenderFrame != frame || stagingFrame == null || stagingRefinementValidity == null
                || refined.width() != stagingFrame.width() || refined.height() != stagingFrame.height()) {
            return false;
        }
        int[] pixels = stagingFrame.intBuffer().array();
        int width = refined.width();
        for (int y = 0; y < refined.height(); y++) {
            for (int x = 0; x < width; x++) {
                if (refined.isRefined(x, y)) {
                    pixels[y * width + x] = refined.color(x, y);
                }
            }
        }
        stagingRefinementValidity.copyFrom(refined.validity());
        stagingFrame.update();
        return true;
    }

    /** Records that the visible frame now presents {@code scene}, which differs only in antialiasing. */
    public void completePresentationChange(RenderFrame frame, FractalScene scene) {
        if (displayedRenderFrame == frame) {
            displayedScene = Objects.requireNonNull(scene);
        }
    }

    /**
     * Atomically publishes a background-computed palette frame.
     *
     * @return false when {@code frame} is not the displayed frame yet, so nothing was published
     */
    public boolean applyRecolor(
            RenderFrame frame,
            int[] colors,
            ColoringSettings settings
    ) {
        if (displayedRenderFrame != frame || displayedFrame == null
                || colors.length != displayedFrame.width() * displayedFrame.height()) {
            return false;
        }
        displayedFrame.publish(colors);
        if (displayedScene != null) {
            displayedScene = displayedScene.withColoring(settings);
        }
        return true;
    }

    /**
     * Shows the displayed frame and the partial frame kept above it in a new palette, from
     * their base samples and without AA pixels. An approximate GPU frame has no samples and
     * keeps its colors.
     *
     * @param completedHistogram the last completed frame's histogram mapping, or {@code null}
     */
    public void recolorVisibleFrames(ColoringSettings settings, HistogramPaletteColoring completedHistogram) {
        invalidateRefinement();
        ColoringStrategy coloring = settings.createProgressiveStrategy(completedHistogram);
        if (displayedRenderFrame != null) {
            recolorBase(displayedFrame, displayedRenderFrame, coloring);
            displayedScene = displayedScene.withColoring(settings);
        }
        if (retainedProgressRenderFrame != null) {
            recolorBase(retainedProgressFrame, retainedProgressRenderFrame, coloring);
        }
    }

    private void recolorBase(SurfaceBuffer buffer, RenderFrame frame, ColoringStrategy coloring) {
        SamplePlane data = frame.samplePlane();
        if (!buffer.matches(data.width(), data.height())) return;
        colorizer.colorReadyPixelsInParallel(
                data, buffer.intBuffer(), coloring, frame.validity(), ParallelRanges.COMMON_POOL);
        buffer.update();
    }

    /**
     * Stops protecting the AA pixels on {@code frame}'s staging frame, so base coloring
     * replaces them and the next AA pass recalculates them. Other frames keep theirs.
     */
    public void dropStagingRefinement(RenderFrame frame) {
        if (stagingRenderFrame == frame && stagingRefinementValidity != null) {
            stagingRefinementValidity.clear();
        }
    }

    public void invalidateRefinement() {
        if (displayedRefinementValidity != null) {
            displayedRefinementValidity.clear();
        }
        if (stagingRefinementValidity != null) {
            stagingRefinementValidity.clear();
        }
        // A retained preview can be reused later, so its AA pixels must not stay protected.
        if (retainedProgressRefinementValidity != null) {
            retainedProgressRefinementValidity.clear();
        }
    }

    public void setPreviewBackground(Palette palette) {
        int argb = palette.middleColor();

        Color color = toFxColor(argb);

        setBackground(new Background(new BackgroundFill(color, CornerRadii.EMPTY, Insets.EMPTY)));
    }

    private static Color toFxColor(int argb) {
        int alpha = (argb >>> 24) & 0xFF;
        int red = (argb >>> 16) & 0xFF;
        int green = (argb >>> 8) & 0xFF;
        int blue = argb & 0xFF;

        return Color.rgb(
                red,
                green,
                blue,
                alpha / 255.0
        );
    }

    private void configureClip() {
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
    }

    private void configureHiDpi() {
        sceneProperty().addListener((observable, oldScene, newScene) -> {
            // Scene and Window properties own strong listeners. A removed surface
            // must release both subscriptions, including when its scene becomes null.
            if (oldScene != null) oldScene.windowProperty().removeListener(windowListener);
            observeWindow(null);
            if (newScene != null) {
                newScene.windowProperty().addListener(windowListener);
                observeWindow(newScene.getWindow());
            }
        });
    }

    private void observeWindow(Window window) {
        if (observedWindow == window) return;
        if (observedWindow != null) {
            observedWindow.outputScaleXProperty().removeListener(outputScaleListener);
            observedWindow.outputScaleYProperty().removeListener(outputScaleListener);
            observedWindow.focusedProperty().removeListener(windowFocusListener);
        }
        observedWindow = window;
        if (window != null) {
            window.outputScaleXProperty().addListener(outputScaleListener);
            window.outputScaleYProperty().addListener(outputScaleListener);
            if (usesMacEs2()) window.focusedProperty().addListener(windowFocusListener);
            updateWindowScale();
        }
    }

    private static boolean usesMacEs2() {
        if (!System.getProperty("os.name", "").startsWith("Mac")) return false;
        // prism.order is a preference list. Only the installed pipeline identifies an ES2 fallback.
        try {
            // Every launcher declares --add-exports=javafx.graphics/com.sun.prism=com.shangin.fractal;
            // without it this lookup fails and the catch below keeps ordinary JavaFX painting.
            //noinspection Java9ReflectionClassVisibility
            Object pipeline = Class.forName("com.sun.prism.GraphicsPipeline").getMethod("getPipeline").invoke(null);
            return pipeline != null && pipeline.getClass().getName().equals("com.sun.prism.es2.ES2Pipeline");
        } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
            // Custom launches without the qualified Prism export retain ordinary JavaFX painting.
            return false;
        }
    }

    // ES2 can leave a stale drawable after off-Space completion. Dirty only attached images
    // on the FX thread, without requesting a render or promoting any in-flight frame.
    private void repaintVisibleLayers() {
        for (SurfaceBuffer buffer : new SurfaceBuffer[]{displayedFrame, retainedProgressFrame, stagingFrame}) {
            if (buffer != null && (baseImageView.getImage() == buffer.image()
                    || retainedImageView.getImage() == buffer.image()
                    || progressiveImageView.getImage() == buffer.image())) {
                buffer.update();
            }
        }
    }

    private void updateWindowScale() {
        if (observedWindow == null) return;
        setOutputScale(observedWindow.getOutputScaleX(), observedWindow.getOutputScaleY());
        renderScaleChangedHandler.run();
    }

    public void setOnOutputScaleChanged(Runnable handler) {
        renderScaleChangedHandler =
                Objects.requireNonNull(handler);
    }

    public void displayReadyPixels(
            RenderFrame frame,
            ColoringStrategy coloring
    ) {
        displayReadyPixels(frame, coloring, false);
    }

    /** Colors ready base samples without overwriting shifted AA pixels. */
    public void displayReadyPixelsPreservingRefinement(
            RenderFrame frame,
            ColoringStrategy coloring
    ) {
        displayReadyPixels(frame, coloring, true);
    }

    private void displayReadyPixels(
            RenderFrame frame,
            ColoringStrategy coloring,
            boolean preserveRefinement
    ) {
        if (stagingFrame == null || stagingRenderFrame != frame) {
            return;
        }

        SamplePlane data = frame.samplePlane();
        ValidityMask validity = frame.validity();

        if (data.width() != stagingFrame.width()
                || data.height() != stagingFrame.height()) {
            return;
        }

        colorizer.colorReadyPixels(
                data,
                stagingFrame.intBuffer(),
                coloring,
                validity,
                preserveRefinement ? stagingRefinementValidity : null
        );

        stagingFrame.update();
        if (latency.isEnabled() && validity.readyPixelCount() > 0
                && progressiveImageView.getImage() == stagingFrame.image()) {
            latency.mark("base_publish");
        }
    }

    /** Keeps a visible partial render when its samples are shifted by a pan. */
    public boolean reuseProgressivePixels(
            RenderFrame sourceFrame,
            RenderFrame targetFrame,
            PixelShift shift,
            ColoringStrategy coloring,
            boolean includeRawReadyPixels
    ) {
        Objects.requireNonNull(coloring);

        if (stagingFrame == null || stagingRenderFrame != sourceFrame) {
            return false;
        }

        if (!stagingFrame.matches(targetFrame.request().width(), targetFrame.request().height())) {
            retainVisibleProgress();
            stagingFrame = null;
            stagingRefinementValidity = null;
            stagingRenderFrame = null;
            return false;
        }

        if (!stagingFrame.shiftInPlace(shift)) {
            stagingRefinementValidity.clear();
            return false;
        }
        stagingRefinementValidity.copyShiftedFrom(stagingRefinementValidity, shift);

        stagingRenderFrame = targetFrame;

        /*
         * A cancelled tile can contain complete rows that are valid but have
         * not produced a tile-level progress event yet. Recolor every reused
         * valid sample so those rows are present in the shifted image before
         * the resumed renderer skips them.
         */
        if (includeRawReadyPixels) {
            displayReadyPixelsPreservingRefinement(targetFrame, coloring);
        }

        return true;
    }

    /** Copies shifted refined pixels from a visible source selected by the planner. */
    public boolean reuseDisplayedPixels(
            RenderFrame sourceFrame,
            PixelShift shift
    ) {
        if (stagingFrame == null) {
            return false;
        }

        ProgressiveFrameRetention.SourceSlot sourceSlot =
                ProgressiveFrameRetention.reusableSource(
                        sourceFrame,
                        displayedRenderFrame,
                        retainedProgressRenderFrame
                );
        SurfaceBuffer sourceSurface;
        ValidityMask sourceValidity;

        if (sourceSlot == ProgressiveFrameRetention.SourceSlot.DISPLAYED) {
            sourceSurface = displayedFrame;
            sourceValidity = displayedRefinementValidity;
        } else if (sourceSlot == ProgressiveFrameRetention.SourceSlot.RETAINED) {
            sourceSurface = retainedProgressFrame;
            sourceValidity = retainedProgressRefinementValidity;
        } else {
            return false;
        }

        if (sourceSurface == null || sourceValidity == null) {
            return false;
        }

        Rectangle2D dirtyRegion =
                stagingFrame.copyShiftedFrom(
                        sourceSurface,
                        shift);

        if (dirtyRegion == null) {
            return false;
        }

        stagingFrame.pixelBuffer()
                .updateBuffer(
                        ignored -> dirtyRegion
                );

        stagingRefinementValidity.copyShiftedFrom(
                sourceValidity,
                shift
        );

        return true;
    }
}
