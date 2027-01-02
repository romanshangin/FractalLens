package com.shangin.fractal.ui;

import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.PreciseComplex;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.RenderTarget;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Objects;
import java.util.Optional;

/**
 * Maintains the current viewport and applies bounded, precision-safe pan,
 * zoom, resize, and grid-snapping operations.
 */
public final class FractalCamera {

    private static final BigDecimal ZOOM_IN_FACTOR = new BigDecimal("0.8");
    private static final BigDecimal ZOOM_OUT_FACTOR = new BigDecimal("1.25");

    private Viewport viewport;
    private FractalPreset preset;
    private int viewportWidth = -1;
    private int viewportHeight = -1;
    private boolean preserveViewportAtInitialSize;

    public FractalCamera(FractalPreset preset) {
        this.preset = Objects.requireNonNull(preset, "Preset must not be null");
        this.viewport = preset.defaultViewport();
    }

    public FractalCamera(FractalPreset preset, Viewport restoredViewport) {
        this.preset = Objects.requireNonNull(preset, "Preset must not be null");
        this.viewport = Objects.requireNonNull(restoredViewport, "Viewport must not be null");
        this.preserveViewportAtInitialSize = true;
    }

    public Viewport viewport() {
        return viewport;
    }

    public void setPreset(
            FractalPreset preset,
            int width,
            int height) {
        this.preset = Objects.requireNonNull(preset, "Preset must not be null");
        preserveViewportAtInitialSize = false;
        reset(width, height);
    }

    /** Replaces center and scale together without passing through a home frame. */
    public void goTo(Viewport destination, int width, int height, int renderWidth, int renderHeight) {
        validateDimensions(width, height);
        validateDimensions(renderWidth, renderHeight);
        Objects.requireNonNull(destination);
        if (mustRemainInDirectPrecision(destination, renderWidth, renderHeight)) {
            throw new IllegalArgumentException("Destination exceeds this fractal's precision limit");
        }
        viewport = destination;
        viewportWidth = width;
        viewportHeight = height;
        preserveViewportAtInitialSize = false;
    }

    /**
     * The viewport at an exact center and a zoom relative to the fitted home view;
     * a {@code null} zoom keeps the current scale exactly.
     */
    public Viewport destination(PreciseComplex center, BigDecimal zoom, int width, int height) {
        validateDimensions(width, height);
        Objects.requireNonNull(center);
        if (zoom == null) return viewport.withSuppliedValues(center, viewport.scaleExact());
        if (zoom.signum() <= 0) throw new IllegalArgumentException("Zoom must be positive");
        Viewport home = defaultViewport(width, height);
        // Quotient digits are relative, so the home precision already bounds the scale error;
        // keeping at least the zoom's own digits must not add to them on every Go to.
        MathContext context = new MathContext(Math.max(home.mathContext().getPrecision(),
                zoom.precision()), home.mathContext().getRoundingMode());
        return viewport.withSuppliedZoom(center, home, zoom, context);
    }

    /** Whether a destination is renderable by this preset's backends at the given render size. */
    public boolean canGoTo(Viewport destination, int renderWidth, int renderHeight) {
        validateDimensions(renderWidth, renderHeight);
        return !mustRemainInDirectPrecision(Objects.requireNonNull(destination), renderWidth, renderHeight);
    }

    /**
     * Replaces a view that the direct backend cannot render. It zooms out around the center just
     * enough, at most to the home scale; if the center itself is too far away for that scale, it
     * returns to the home view, which is always renderable. A wider render grid can include
     * coordinates that need more precision than the same view needed before, as can a scene
     * restored in a wider window. Returns whether the view changed.
     */
    boolean moveToRenderable(int width, int height, int renderWidth, int renderHeight) {
        if (canGoTo(viewport, renderWidth, renderHeight)) return false;
        Viewport home = defaultViewport(width, height);
        // Doubles cannot separate pixels below this scale, so the search never starts deeper.
        BigDecimal scale = viewport.scaleExact().max(home.scaleExact().movePointLeft(18));
        while (scale.compareTo(home.scaleExact()) < 0) {
            scale = scale.multiply(ZOOM_OUT_FACTOR, viewport.mathContext()).min(home.scaleExact());
            Viewport candidate = viewport.withScaleFrom(home, scale);
            if (canGoTo(candidate, renderWidth, renderHeight)) {
                viewport = candidate;
                return true;
            }
        }
        viewport = home;
        return true;
    }

    private enum Plane {
        PARAMETER, REFLECTED_PARAMETER, INITIAL_VALUE, LOGISTIC_RATES, ATTRACTOR, TURTLE
    }

    private Plane plane() {
        return switch (preset) {
            case MANDELBROT, MULTIBROT_CUBIC, TRICORN, NOVA_CUBIC_V1, MAGNET_I_V1 -> Plane.PARAMETER;
            case BURNING_SHIP -> Plane.REFLECTED_PARAMETER;
            case JULIA, NEWTON_CUBIC_V1, BURNING_SHIP_JULIA -> Plane.INITIAL_VALUE;
            case LYAPUNOV_V1 -> Plane.LOGISTIC_RATES;
            case BARNSLEY_FERN_V1 -> Plane.ATTRACTOR;
            case L_SYSTEM_V1 -> Plane.TURTLE;
        };
    }

    /**
     * Preflight a proposed move before either camera or its history is updated.
     * Both grids use physical render samples. The source proposal may also be
     * its current viewport when first linking the views.
     */
    Optional<Viewport> linkedDestinationFrom(
            FractalCamera source, Viewport proposal, RenderTarget sourceGrid, RenderTarget targetGrid
    ) {
        if (plane() != source.plane()
                || !source.canGoTo(proposal, sourceGrid.width(), sourceGrid.height())) {
            return Optional.empty();
        }

        Viewport mapped = proposal;
        if (sourceGrid.height() != targetGrid.height()) {
            // Scale spans the outer sample centers. Round only the final quotient.
            BigDecimal scale = proposal.scaleExact()
                    .multiply(BigDecimal.valueOf(targetGrid.height() - 1L))
                    .divide(BigDecimal.valueOf(sourceGrid.height() - 1L), proposal.mathContext());
            mapped = proposal.withSameSpacing(sourceGrid.height(), targetGrid.height(), scale);
        }
        return canGoTo(mapped, targetGrid.width(), targetGrid.height())
                ? Optional.of(mapped) : Optional.empty();
    }

    /** Installs a viewport already checked for this preset, or returns to an earlier one. */
    void moveTo(Viewport destination) {
        viewport = Objects.requireNonNull(destination);
        if (viewportWidth < 2 || viewportHeight < 2) preserveViewportAtInitialSize = true;
    }

    /** Installs an already validated scene snapshot without coordinate rounding. */
    void restore(FractalPreset preset, Viewport viewport, int width, int height) {
        this.preset = Objects.requireNonNull(preset);
        this.viewport = Objects.requireNonNull(viewport);
        viewportWidth = width;
        viewportHeight = height;
        preserveViewportAtInitialSize = width < 2 || height < 2;
    }

    public Viewport defaultViewport(
            int width,
            int height
    ) {
        return preset.defaultViewport().fit(
                preset.defaultWidth(),
                preset.defaultHeight(),
                width,
                height);
    }

    public void reset(
            int width,
            int height) {
        viewport = defaultViewport(width, height);
        viewportWidth = width;
        viewportHeight = height;
        preserveViewportAtInitialSize = false;
    }

    /** Zooms toward a logical screen point, entering Mandelbrot deep zoom when needed. */
    public boolean zoomIn(
            double x,
            double y,
            int logicalWidth,
            int logicalHeight,
            int renderWidth,
            int renderHeight
    ) {
        validateDimensions(renderWidth, renderHeight);
        Viewport requestedViewport = viewport.zoomAt(
                BigDecimal.valueOf(x), BigDecimal.valueOf(y),
                logicalWidth, logicalHeight, ZOOM_IN_FACTOR);
        if (mustRemainInDirectPrecision(requestedViewport, renderWidth, renderHeight)) {
            return false;
        }
        viewport = requestedViewport;
        return true;
    }

    public boolean zoomOut(
            double x,
            double y,
            int logicalWidth,
            int logicalHeight
    ) {
        Viewport defaultViewport = defaultViewport(logicalWidth, logicalHeight);

        if (viewport.scaleExact().compareTo(defaultViewport.scaleExact()) >= 0) {
            return false;
        }

        BigDecimal requestedScale = viewport.scaleExact().multiply(
                ZOOM_OUT_FACTOR, viewport.mathContext());

        if (requestedScale.compareTo(defaultViewport.scaleExact()) >= 0) {
            viewport = defaultViewport;
            return true;
        }

        viewport = viewport.zoomAt(
                BigDecimal.valueOf(x), BigDecimal.valueOf(y),
                logicalWidth, logicalHeight, ZOOM_OUT_FACTOR);
        return true;
    }

    /** Applies a continuous scale factor around a logical screen point. */
    public boolean zoomBy(
            double x,
            double y,
            double scaleFactor,
            int logicalWidth,
            int logicalHeight,
            int renderWidth,
            int renderHeight
    ) {
        validateDimensions(logicalWidth, logicalHeight);
        validateDimensions(renderWidth, renderHeight);

        if (!Double.isFinite(scaleFactor) || scaleFactor <= 0.0) {
            throw new IllegalArgumentException("Zoom scale factor must be positive and finite");
        }

        if (scaleFactor == 1.0) {
            return false;
        }

        Viewport defaultViewport = defaultViewport(logicalWidth, logicalHeight);
        // As in zoomOut: a view that followed another fractal can already be beyond its home scale.
        if (scaleFactor > 1.0 && viewport.scaleExact().compareTo(defaultViewport.scaleExact()) >= 0) {
            return false;
        }
        BigDecimal exactFactor = BigDecimal.valueOf(scaleFactor);
        BigDecimal requestedScale = viewport.scaleExact().multiply(
                exactFactor, viewport.mathContext());

        if (scaleFactor > 1.0
                && requestedScale.compareTo(defaultViewport.scaleExact()) >= 0) {
            viewport = defaultViewport;
            return true;
        }

        Viewport requestedViewport = viewport.zoomAt(
                BigDecimal.valueOf(x),
                BigDecimal.valueOf(y),
                logicalWidth,
                logicalHeight,
                exactFactor
        );
        if (scaleFactor < 1.0
                && mustRemainInDirectPrecision(requestedViewport, renderWidth, renderHeight)) {
            return false;
        }
        viewport = requestedViewport;
        return true;
    }

    /**
     * The exact coordinate shown at a logical point of a surface that stretches the
     * render grid over {@code logicalWidth x logicalHeight}. Render sample {@code i}
     * covers logical {@code [i, i + 1) * logical / render}, so its center is under
     * {@code (i + 0.5) * logical / render}; points between sample centers interpolate
     * and points beyond the outer centers clamp to the edge samples. The mapping uses
     * decimal arithmetic in the viewport's working precision, independent of the
     * display's output scale except through the render-grid size.
     */
    public PreciseComplex pointAt(
            double x,
            double y,
            double logicalWidth,
            double logicalHeight,
            int renderWidth,
            int renderHeight
    ) {
        validateDimensions(renderWidth, renderHeight);
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Point must be finite");
        }
        if (!Double.isFinite(logicalWidth) || !Double.isFinite(logicalHeight)
                || logicalWidth <= 0.0 || logicalHeight <= 0.0) {
            throw new IllegalArgumentException("Logical size must be positive and finite");
        }
        MathContext context = viewport.mathContext();
        BigDecimal half = new BigDecimal("0.5");
        BigDecimal sampleX = BigDecimal.valueOf(x).multiply(BigDecimal.valueOf(renderWidth))
                .divide(BigDecimal.valueOf(logicalWidth), context).subtract(half);
        BigDecimal sampleY = BigDecimal.valueOf(y).multiply(BigDecimal.valueOf(renderHeight))
                .divide(BigDecimal.valueOf(logicalHeight), context).subtract(half);
        return new PreciseComplex(
                viewport.realAtExact(sampleX, renderWidth, renderHeight),
                viewport.imaginaryAtExact(sampleY, renderHeight));
    }

    /** Only formulas with a dedicated precise backend may cross the double limit. */
    private boolean mustRemainInDirectPrecision(
            Viewport candidate,
            int renderWidth,
            int renderHeight
    ) {
        return !preset.supportsDeepZoom()
                && !preset.hasSufficientDirectPrecision(candidate, renderWidth, renderHeight);
    }

    private void validateDimensions(
            int width,
            int height
    ) {
        if (width < 2 || height < 2) {
            throw new IllegalArgumentException("Dimensions must be at least 2");
        }
    }

    public void resize(
            int width,
            int height
    ) {
        resize(width, height, viewportHeight, height);
    }

    public boolean isDefaultView() {
        return viewportWidth < 2 || viewportHeight < 2
                // Panning back home may leave a rounding error at the same coordinates.
                || viewport.hasSameCoordinates(defaultViewport(viewportWidth, viewportHeight));
    }

    /** Keeps sample spacing in a navigated view; fits the preset only at home. */
    public void resize(int width, int height, int oldRenderHeight, int newRenderHeight) {
        validateDimensions(width, height);
        if (viewportWidth < 2 || viewportHeight < 2) {
            if (preserveViewportAtInitialSize) {
                viewportWidth = width;
                viewportHeight = height;
                preserveViewportAtInitialSize = false;
            } else {
                reset(width, height);
            }
            return;
        }

        if (width == viewportWidth && height == viewportHeight
                && oldRenderHeight == newRenderHeight) {
            return;
        }

        if (isDefaultView()) {
            viewport = defaultViewport(width, height);
        } else if (oldRenderHeight >= 2) {
            BigDecimal step = viewport.imaginaryUnitsPerPixelExact(oldRenderHeight);
            viewport = viewport.withSameSpacing(oldRenderHeight, newRenderHeight, step.multiply(
                    BigDecimal.valueOf(newRenderHeight - 1L), viewport.mathContext()));
        }
        viewportWidth = width;
        viewportHeight = height;
    }

    /**
     * Pans in screen pixels while keeping the viewport within preset bounds. A center that is
     * already outside, as after following another fractal, pans back gradually without a jump.
     */
    public boolean pan(
            double deltaX,
            double deltaY,
            int width,
            int height
    ) {
        Viewport defaultViewport = defaultViewport(width, height);

        MathContext context = viewport.mathContext();
        BigDecimal deltaReal = viewport.visibleWidthExact(width, height)
                .multiply(BigDecimal.valueOf(-deltaX), context)
                .divide(BigDecimal.valueOf(width - 1L), context);
        BigDecimal deltaImaginary = viewport.visibleHeightExact()
                .multiply(BigDecimal.valueOf(deltaY), context)
                .divide(BigDecimal.valueOf(height - 1L), context);

        BigDecimal requestedCenterReal = viewport.center().real().add(deltaReal, context);
        BigDecimal requestedCenterImaginary = viewport.center().imaginary().add(deltaImaginary, context);

        BigDecimal halfWidth = viewport.visibleWidthExact(width, height)
                .divide(BigDecimal.valueOf(2), context);
        BigDecimal halfHeight = viewport.visibleHeightExact()
                .divide(BigDecimal.valueOf(2), context);

        BigDecimal minCenterReal = defaultViewport.minRealExact(width, height).add(halfWidth, context);
        BigDecimal maxCenterReal = defaultViewport.maxRealExact(width, height).subtract(halfWidth, context);
        BigDecimal minCenterImaginary = defaultViewport.minImaginaryExact().add(halfHeight, context);
        BigDecimal maxCenterImaginary = defaultViewport.maxImaginaryExact().subtract(halfHeight, context);

        PreciseComplex center = viewport.center();
        BigDecimal newCenterReal = requestedCenterReal.max(minCenterReal.min(center.real()))
                .min(maxCenterReal.max(center.real()));
        BigDecimal newCenterImaginary = requestedCenterImaginary.max(minCenterImaginary.min(center.imaginary()))
                .min(maxCenterImaginary.max(center.imaginary()));

        PreciseComplex newCenter = new PreciseComplex(newCenterReal, newCenterImaginary);
        if (newCenter.equals(viewport.center())) {
            return false;
        }

        // A coordinate that neither moved as requested nor stayed was held at the home border.
        viewport = viewport.withHeldCenter(newCenter, defaultViewport,
                newCenterReal.compareTo(requestedCenterReal) != 0 && newCenterReal.compareTo(center.real()) != 0,
                newCenterImaginary.compareTo(requestedCenterImaginary) != 0
                        && newCenterImaginary.compareTo(center.imaginary()) != 0,
                width, height);

        return true;
    }

    /** Moves the viewport center to explicit complex-plane coordinates. */
    public boolean setCenter(
            double centerReal,
            double centerImaginary,
            int width,
            int height
    ) {
        validateDimensions(width, height);

        if (!Double.isFinite(centerReal) || !Double.isFinite(centerImaginary)) {
            throw new IllegalArgumentException("Center coordinates must be finite");
        }

        return setCenter(PreciseComplex.of(centerReal, centerImaginary), width, height);
    }

    public boolean setCenter(
            PreciseComplex center,
            int width,
            int height
    ) {
        validateDimensions(width, height);
        Objects.requireNonNull(center);
        if (center.equals(viewport.center())) {
            return false;
        }

        viewport = viewport.withSuppliedValues(center, viewport.scaleExact());
        return true;
    }

    /** Aligns the current viewport with an earlier frame for exact pixel reuse. */
    public void snapToRenderGrid(
            Viewport reference,
            int renderWidth,
            int renderHeight
    ) {
        viewport =
                viewport.snapToPixelGrid(
                        reference,
                        renderWidth,
                        renderHeight
                );
    }


}
