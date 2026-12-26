package com.shangin.fractal.math;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Immutable mapping between the complex plane and pixels. The authoritative
 * center and scale are decimal values; double-returning methods are adapters
 * for hardware-precision renderers and presentation code.
 */
public final class Viewport {

    // Covers PreciseRenderGrid's pixel-depth budget (24 guards plus up to six dimension
    // digits), so navigated views keep one render context and reference-orbit key.
    private static final int GUARD_DIGITS = 30;
    private static final int MINIMUM_PRECISION = 34;
    private static final MathContext ERROR_CONTEXT = new MathContext(3, RoundingMode.UP);
    private static final PreciseComplex EXACT = new PreciseComplex(BigDecimal.ZERO, BigDecimal.ZERO);
    /** The decimal places and digits of a stored error that are still cheap to calculate with. */
    private static final int MAXIMUM_ERROR_DIGITS = 100_000;
    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    private final PreciseComplex center;
    private final BigDecimal scale;
    private final MathContext mathContext;
    /** Bounds the accumulated rounding of navigation arithmetic. Supplied values are exact. */
    private final PreciseComplex centerError;
    private final BigDecimal scaleError;

    public Viewport(double centerReal, double centerImaginary, double scale) {
        this(PreciseComplex.of(centerReal, centerImaginary), finitePositive(scale));
    }

    public Viewport(String centerReal, String centerImaginary, String scale) {
        this(new PreciseComplex(centerReal, centerImaginary), new BigDecimal(scale));
    }

    public Viewport(PreciseComplex center, BigDecimal scale) {
        this(center, scale, null, EXACT, BigDecimal.ZERO);
    }

    private Viewport(PreciseComplex center, BigDecimal scale, MathContext inherited,
                     PreciseComplex centerError, BigDecimal scaleError) {
        this.center = Objects.requireNonNull(center, "Center must not be null");
        Objects.requireNonNull(scale, "Scale must not be null");
        if (scale.signum() <= 0) {
            throw new IllegalArgumentException("Scale must be positive");
        }
        this.scale = scale.stripTrailingZeros();
        this.mathContext = inherited == null ? precisionFor(center, this.scale) : inherited;
        this.centerError = new PreciseComplex(
                withinStoredRange(centerError.real()), withinStoredRange(centerError.imaginary()));
        this.scaleError = withinStoredRange(scaleError);
    }

    /** Keeps a calculated error readable after saving: a smaller one is rounded up, a larger one is capped. */
    private static BigDecimal withinStoredRange(BigDecimal error) {
        if (error.signum() == 0) return BigDecimal.ZERO;
        long exponent = (long) error.precision() - error.scale();
        if (exponent <= -MAXIMUM_ERROR_DIGITS) return BigDecimal.ONE.movePointLeft(MAXIMUM_ERROR_DIGITS);
        if (exponent > MAXIMUM_ERROR_DIGITS) return BigDecimal.ONE.scaleByPowerOfTen(MAXIMUM_ERROR_DIGITS);
        return error.scale() > MAXIMUM_ERROR_DIGITS
                ? error.setScale(MAXIMUM_ERROR_DIGITS, RoundingMode.UP) : error;
    }

    /** Restores a stored view together with the rounding errors that navigation measured for it. */
    public static Viewport restored(PreciseComplex center, BigDecimal scale,
                                    PreciseComplex centerError, BigDecimal scaleError) {
        checkStoredError(centerError.real());
        checkStoredError(centerError.imaginary());
        checkStoredError(scaleError);
        return new Viewport(center, scale, null, centerError, scaleError);
    }

    private static void checkStoredError(BigDecimal error) {
        if (error.signum() < 0) throw new IllegalArgumentException("Viewport rounding errors must not be negative");
        // Exact sums of values with distant exponents take time and memory in proportion to the distance.
        if (Math.abs((long) error.scale()) > MAXIMUM_ERROR_DIGITS || error.precision() > MAXIMUM_ERROR_DIGITS) {
            throw new IllegalArgumentException("Viewport rounding error is out of range");
        }
    }

    /**
     * Whether a coordinate is only what rounding left of an exact zero. It must also be invisible
     * at this scale: errors of a wide view outlast a deep zoom, where they span whole pixels.
     */
    public static boolean isRoundingResidue(BigDecimal coordinate, BigDecimal error, BigDecimal scale) {
        return coordinate.abs().compareTo(error) <= 0
                && coordinate.abs().compareTo(scale.movePointLeft(15)) <= 0;
    }

    /**
     * A view at values calculated outside this class, with bounds for their rounding. A center
     * within its bound is only the residue of cancelled terms, so it becomes an exact zero.
     */
    public static Viewport calculated(PreciseComplex center, BigDecimal scale,
                                      PreciseComplex centerError, BigDecimal scaleError) {
        boolean realResidue = isRoundingResidue(center.real(), centerError.real(), scale);
        boolean imaginaryResidue = isRoundingResidue(center.imaginary(), centerError.imaginary(), scale);
        return new Viewport(
                new PreciseComplex(realResidue ? BigDecimal.ZERO : center.real(),
                        imaginaryResidue ? BigDecimal.ZERO : center.imaginary()), scale, null,
                new PreciseComplex(realResidue ? BigDecimal.ZERO : centerError.real(),
                        imaginaryResidue ? BigDecimal.ZERO : centerError.imaginary()), scaleError);
    }

    /** A view at a supplied center, magnified {@code zoom} times relative to the home view. */
    public Viewport withSuppliedZoom(PreciseComplex nextCenter, Viewport home, BigDecimal zoom, MathContext context) {
        BigDecimal zoomedScale = home.scale.divide(zoom, context);
        BigDecimal error = errorOf(zoomedScale, BigDecimal.ZERO, home.scale, zoom,
                home.scaleError.divide(zoom, ERROR_CONTEXT));
        Viewport next = withSuppliedValues(nextCenter, zoomedScale);
        return next.withScaleError(error.max(next.scaleError));
    }

    /** A view at supplied values. Those equal to this view's keep their rounding error, others are exact. */
    public Viewport withSuppliedValues(PreciseComplex nextCenter, BigDecimal nextScale) {
        return new Viewport(nextCenter, nextScale, null, new PreciseComplex(
                nextCenter.real().compareTo(center.real()) == 0 ? centerError.real() : BigDecimal.ZERO,
                nextCenter.imaginary().compareTo(center.imaginary()) == 0 ? centerError.imaginary() : BigDecimal.ZERO),
                nextScale.compareTo(scale) == 0 ? scaleError : BigDecimal.ZERO);
    }

    /**
     * Carries the existing working precision into coordinates calculated from this view. A changed
     * value counts as rounded in its last digits, because its arithmetic is not known here.
     */
    public Viewport withCalculatedValues(PreciseComplex nextCenter, BigDecimal nextScale) {
        BigDecimal relativeError = scaleError.divide(scale, ERROR_CONTEXT);
        return withCalculatedValues(nextCenter, nextScale, new PreciseComplex(
                assumedError(center.real(), nextCenter.real(), centerError.real(), relativeError),
                assumedError(center.imaginary(), nextCenter.imaginary(), centerError.imaginary(), relativeError)))
                .withScaleError(assumedError(scale, nextScale, scaleError, relativeError));
    }

    /**
     * Like {@link #withCalculatedValues(PreciseComplex, BigDecimal)}, for a scale that was derived
     * from {@code reference} and so also carries its relative error.
     */
    public Viewport withScaleFrom(Viewport reference, BigDecimal nextScale) {
        Viewport next = withCalculatedValues(center, nextScale);
        return next.withScaleError(next.scaleError.add(nextScale.multiply(reference.scaleError)
                .divide(reference.scale, ERROR_CONTEXT), ERROR_CONTEXT));
    }

    /** A calculated center whose coordinates were held at the border of {@code bounds} where flagged. */
    public Viewport withHeldCenter(PreciseComplex nextCenter, Viewport bounds, boolean realHeld,
                                   boolean imaginaryHeld, int width, int height) {
        validateDimensions(width, height);
        // A border is the edge of the bounds less half of this view, each rounded in its own context.
        BigDecimal vertical = bounds.scaleError.add(scaleError, ERROR_CONTEXT).add(
                bounds.center.real().abs().max(bounds.center.imaginary().abs()).max(bounds.scale)
                        .scaleByPowerOfTen(2 - bounds.mathContext.getPrecision()), ERROR_CONTEXT);
        BigDecimal horizontal = vertical.multiply(BigDecimal.valueOf(Math.max(width, height) - 1L))
                .divide(BigDecimal.valueOf(height - 1L), ERROR_CONTEXT);
        BigDecimal relativeError = scaleError.divide(scale, ERROR_CONTEXT);
        BigDecimal realError = assumedError(center.real(), nextCenter.real(), centerError.real(), relativeError);
        BigDecimal imaginaryError = assumedError(
                center.imaginary(), nextCenter.imaginary(), centerError.imaginary(), relativeError);
        return withCalculatedValues(nextCenter, scale, new PreciseComplex(
                realHeld ? realError.add(horizontal, ERROR_CONTEXT) : realError,
                imaginaryHeld ? imaginaryError.add(vertical, ERROR_CONTEXT) : imaginaryError));
    }

    private Viewport withCalculatedValues(PreciseComplex nextCenter, BigDecimal nextScale, PreciseComplex error) {
        int depth = Math.max(0, nextScale.scale() - nextScale.precision() + 1);
        int integerDigits = Math.max(integerDigits(nextCenter.real()), integerDigits(nextCenter.imaginary()));
        // Computed coordinates already contain guard digits. Add guards only for
        // newly reached depth, not again to the previous result on each gesture.
        MathContext context = new MathContext(Math.max(mathContext.getPrecision(),
                integerDigits + depth + GUARD_DIGITS), RoundingMode.HALF_EVEN);
        // Navigation back onto an axis can leave only the error of the cancelled terms.
        boolean realResidue = isRoundingResidue(nextCenter.real(), error.real(), nextScale);
        boolean imaginaryResidue = isRoundingResidue(nextCenter.imaginary(), error.imaginary(), nextScale);
        return new Viewport(
                new PreciseComplex(realResidue ? BigDecimal.ZERO : nextCenter.real(),
                        imaginaryResidue ? BigDecimal.ZERO : nextCenter.imaginary()),
                nextScale, context,
                new PreciseComplex(realResidue ? BigDecimal.ZERO : error.real(),
                        imaginaryResidue ? BigDecimal.ZERO : error.imaginary()),
                nextScale.compareTo(scale) == 0 ? scaleError : BigDecimal.ZERO);
    }

    private BigDecimal assumedError(BigDecimal previous, BigDecimal next, BigDecimal error, BigDecimal relativeError) {
        if (next.compareTo(previous) == 0) return error;
        // The change was measured in units of the scale, so it carries the relative error of the scale.
        return error.add(next.subtract(previous).abs().multiply(relativeError), ERROR_CONTEXT).add(previous.abs().max(next.abs()).max(scale)
                .scaleByPowerOfTen(2 - mathContext.getPrecision()), ERROR_CONTEXT);
    }

    /**
     * Bounds the distance of a calculated value from {@code previous + numerator / denominator}.
     * It is zero if the arithmetic was exact and the previous value was.
     */
    private static BigDecimal errorOf(BigDecimal calculated, BigDecimal previous, BigDecimal numerator,
                                      BigDecimal denominator, BigDecimal previousError) {
        return calculated.multiply(denominator).subtract(numerator)
                .subtract(previous.multiply(denominator), ERROR_CONTEXT).abs()
                .divide(denominator, ERROR_CONTEXT).add(previousError, ERROR_CONTEXT);
    }

    /** The same center and sample spacing on a grid of another height. */
    public Viewport withSameSpacing(int height, int nextHeight, BigDecimal nextScale) {
        if (height < 2 || nextHeight < 2) throw new IllegalArgumentException("Both heights must be at least 2");
        BigDecimal intervals = BigDecimal.valueOf(height - 1L);
        BigDecimal nextIntervals = BigDecimal.valueOf(nextHeight - 1L);
        BigDecimal error = errorOf(nextScale, BigDecimal.ZERO, scale.multiply(nextIntervals), intervals,
                scaleError.multiply(nextIntervals).divide(intervals, ERROR_CONTEXT));
        return withCalculatedValues(center, nextScale).withScaleError(error);
    }

    private Viewport withScaleError(BigDecimal error) {
        return new Viewport(center, scale, mathContext, centerError, error);
    }

    /** Bounds the rounding of {@code scale * factor}, including the error this scale already has. */
    private BigDecimal zoomedScaleError(BigDecimal zoomedScale, BigDecimal factor) {
        return errorOf(zoomedScale, BigDecimal.ZERO, scale.multiply(factor), BigDecimal.ONE,
                scaleError.multiply(factor));
    }

    private static BigDecimal finitePositive(double value) {
        if (!Double.isFinite(value) || value <= 0.0) {
            throw new IllegalArgumentException("Scale must be positive and finite");
        }
        return BigDecimal.valueOf(value);
    }

    private static MathContext precisionFor(PreciseComplex center, BigDecimal scale) {
        int integerDigits = Math.max(
                integerDigits(center.real()), integerDigits(center.imaginary()));
        int scaleDepth = Math.max(0, -scale.precision() + scale.scale() + 1);
        int retainedDigits = Math.max(
                Math.max(center.real().precision(), center.imaginary().precision()),
                scale.precision());
        // Retained digits keep exact inputs; guards are for depth only, so values
        // computed in a guarded context do not gain another budget when re-wrapped.
        int precision = Math.max(MINIMUM_PRECISION,
                Math.max(integerDigits + scaleDepth + GUARD_DIGITS, retainedDigits));
        return new MathContext(precision, RoundingMode.HALF_EVEN);
    }

    private static int integerDigits(BigDecimal value) {
        return Math.max(1, value.precision() - value.scale());
    }

    private static void validateDimensions(int width, int height) {
        if (width < 2 || height < 2) {
            throw new IllegalArgumentException("Width and height must be at least 2");
        }
    }

    public PreciseComplex center() { return center; }
    public BigDecimal scaleExact() { return scale; }
    public MathContext mathContext() { return mathContext; }
    /** Bounds the rounding error of a center calculated by navigation, or zero. */
    public PreciseComplex centerError() { return centerError; }
    /** Bounds the rounding error of a scale calculated by navigation, or zero. */
    public BigDecimal scaleError() { return scaleError; }

    public double centerReal() { return center.real().doubleValue(); }
    public double centerImaginary() { return center.imaginary().doubleValue(); }
    public double scale() { return scale.doubleValue(); }

    public BigDecimal visibleHeightExact() { return scale; }

    public BigDecimal visibleWidthExact(int width, int height) {
        validateDimensions(width, height);
        // Scale spans sample centers (0 .. size - 1) on both axes.
        return imaginaryUnitsPerPixelExact(height)
                .multiply(BigDecimal.valueOf(width - 1L), mathContext);
    }

    public BigDecimal minRealExact(int width, int height) {
        return center.real().subtract(
                visibleWidthExact(width, height).divide(TWO, mathContext), mathContext);
    }

    public BigDecimal maxRealExact(int width, int height) {
        return center.real().add(
                visibleWidthExact(width, height).divide(TWO, mathContext), mathContext);
    }

    public BigDecimal minImaginaryExact() {
        return center.imaginary().subtract(scale.divide(TWO, mathContext), mathContext);
    }

    public BigDecimal maxImaginaryExact() {
        return center.imaginary().add(scale.divide(TWO, mathContext), mathContext);
    }

    public BigDecimal realUnitsPerPixelExact(int width, int height) {
        validateDimensions(width, height);
        return imaginaryUnitsPerPixelExact(height);
    }

    public BigDecimal imaginaryUnitsPerPixelExact(int height) {
        if (height < 2) throw new IllegalArgumentException("Height must be at least 2");
        return scale.divide(BigDecimal.valueOf(height - 1L), mathContext);
    }

    public BigDecimal realAtExact(BigDecimal x, int width, int height) {
        validateDimensions(width, height);
        BigDecimal clamped = x.max(BigDecimal.ZERO).min(BigDecimal.valueOf(width - 1L));
        return minRealExact(width, height).add(
                clamped.multiply(realUnitsPerPixelExact(width, height), mathContext),
                mathContext);
    }

    public BigDecimal imaginaryAtExact(BigDecimal y, int height) {
        if (height < 2) throw new IllegalArgumentException("Height must be at least 2");
        BigDecimal clamped = y.max(BigDecimal.ZERO).min(BigDecimal.valueOf(height - 1L));
        return maxImaginaryExact().subtract(
                clamped.multiply(imaginaryUnitsPerPixelExact(height), mathContext),
                mathContext);
    }

    public double visibleHeight() { return visibleHeightExact().doubleValue(); }
    public double visibleWidth(int width, int height) { return visibleWidthExact(width, height).doubleValue(); }
    public double minReal(int width, int height) { return minRealExact(width, height).doubleValue(); }
    public double maxReal(int width, int height) { return maxRealExact(width, height).doubleValue(); }
    public double minImaginary() { return minImaginaryExact().doubleValue(); }
    public double maxImaginary() { return maxImaginaryExact().doubleValue(); }
    public double realAt(int x, int width, int height) { return realAtExact(BigDecimal.valueOf(x), width, height).doubleValue(); }
    public double imaginaryAt(int y, int height) { return imaginaryAtExact(BigDecimal.valueOf(y), height).doubleValue(); }
    public double realAt(double x, int width, int height) { return realAtExact(BigDecimal.valueOf(x), width, height).doubleValue(); }
    public double imaginaryAt(double y, int height) { return imaginaryAtExact(BigDecimal.valueOf(y), height).doubleValue(); }
    public double realUnitsPerPixel(int width, int height) { return realUnitsPerPixelExact(width, height).doubleValue(); }
    public double imaginaryUnitsPerPixel(int height) { return imaginaryUnitsPerPixelExact(height).doubleValue(); }

    public double xAt(double real, int width, int height) {
        return xAtExact(BigDecimal.valueOf(real), width, height).doubleValue();
    }

    public BigDecimal xAtExact(BigDecimal real, int width, int height) {
        return real.subtract(minRealExact(width, height), mathContext)
                .divide(realUnitsPerPixelExact(width, height), mathContext);
    }

    public double yAt(double imaginary, int height) {
        return yAtExact(BigDecimal.valueOf(imaginary), height).doubleValue();
    }

    public BigDecimal yAtExact(BigDecimal imaginary, int height) {
        return maxImaginaryExact().subtract(imaginary, mathContext)
                .divide(imaginaryUnitsPerPixelExact(height), mathContext);
    }

    public Viewport zoom(double factor) { return zoom(finitePositive(factor)); }

    public Viewport zoom(BigDecimal factor) {
        Objects.requireNonNull(factor);
        if (factor.signum() <= 0) throw new IllegalArgumentException("Zoom factor must be positive");
        BigDecimal zoomedScale = scale.multiply(factor, mathContext);
        return withCalculatedValues(center, zoomedScale).withScaleError(zoomedScaleError(zoomedScale, factor));
    }

    public Viewport pan(double deltaReal, double deltaImaginary) {
        return pan(BigDecimal.valueOf(deltaReal), BigDecimal.valueOf(deltaImaginary));
    }

    public Viewport pan(BigDecimal deltaReal, BigDecimal deltaImaginary) {
        BigDecimal real = center.real().add(deltaReal, mathContext);
        BigDecimal imaginary = center.imaginary().add(deltaImaginary, mathContext);
        return withCalculatedValues(new PreciseComplex(real, imaginary), scale, new PreciseComplex(
                errorOf(real, center.real(), deltaReal, BigDecimal.ONE, centerError.real()),
                errorOf(imaginary, center.imaginary(), deltaImaginary, BigDecimal.ONE, centerError.imaginary())));
    }

    public Viewport fit(double contentWidth, double contentHeight, int pixelWidth, int pixelHeight) {
        validateDimensions(pixelWidth, pixelHeight);
        BigDecimal width = finitePositive(contentWidth);
        BigDecimal height = finitePositive(contentHeight);
        BigDecimal windowAspect = BigDecimal.valueOf(pixelWidth - 1L)
                .divide(BigDecimal.valueOf(pixelHeight - 1L), mathContext);
        BigDecimal contentAspect = width.divide(height, mathContext);
        boolean fitsWidth = windowAspect.compareTo(contentAspect) < 0;
        BigDecimal fittedScale = fitsWidth ? width.divide(windowAspect, mathContext) : height;
        return withCalculatedValues(center, fittedScale).withScaleError(fitsWidth
                ? errorOf(fittedScale, BigDecimal.ZERO, width.multiply(BigDecimal.valueOf(pixelHeight - 1L)),
                        BigDecimal.valueOf(pixelWidth - 1L), BigDecimal.ZERO)
                : BigDecimal.ZERO);
    }

    public Viewport zoomAt(double x, double y, int width, int height, double factor) {
        return zoomAt(BigDecimal.valueOf(x), BigDecimal.valueOf(y), width, height,
                finitePositive(factor));
    }

    public Viewport zoomAt(
            BigDecimal x, BigDecimal y, int width, int height, BigDecimal factor) {
        Objects.requireNonNull(factor);
        if (factor.signum() <= 0) throw new IllegalArgumentException("Zoom factor must be positive");
        BigDecimal targetReal = realAtExact(x, width, height);
        BigDecimal targetImaginary = imaginaryAtExact(y, height);
        BigDecimal newReal = targetReal.add(
                center.real().subtract(targetReal, mathContext).multiply(factor, mathContext),
                mathContext);
        BigDecimal newImaginary = targetImaginary.add(
                center.imaginary().subtract(targetImaginary, mathContext).multiply(factor, mathContext),
                mathContext);
        // The new center is center + (1 - factor) * (2 * x - (width - 1)) * scale / (2 * (height - 1)).
        BigDecimal change = BigDecimal.ONE.subtract(factor).multiply(scale);
        BigDecimal lastX = BigDecimal.valueOf(width - 1L);
        BigDecimal lastY = BigDecimal.valueOf(height - 1L);
        BigDecimal halfStepsX = x.max(BigDecimal.ZERO).min(lastX).multiply(TWO).subtract(lastX);
        BigDecimal halfStepsY = lastY.subtract(y.max(BigDecimal.ZERO).min(lastY).multiply(TWO));
        BigDecimal denominator = lastY.multiply(TWO);
        // The error of the old scale moves the new center by the same share.
        BigDecimal shareOfScaleError = BigDecimal.ONE.subtract(factor).abs().multiply(scaleError)
                .divide(denominator, ERROR_CONTEXT);
        BigDecimal realError = centerError.real().add(
                shareOfScaleError.multiply(halfStepsX.abs()), ERROR_CONTEXT);
        BigDecimal imaginaryError = centerError.imaginary().add(
                shareOfScaleError.multiply(halfStepsY.abs()), ERROR_CONTEXT);
        BigDecimal zoomedScale = scale.multiply(factor, mathContext);
        return withCalculatedValues(new PreciseComplex(newReal, newImaginary), zoomedScale, new PreciseComplex(
                errorOf(newReal, center.real(), change.multiply(halfStepsX), denominator, realError),
                errorOf(newImaginary, center.imaginary(), change.multiply(halfStepsY), denominator, imaginaryError)))
                .withScaleError(zoomedScaleError(zoomedScale, factor));
    }

    /** Checks whether the precise grid can be represented by distinct doubles. */
    public boolean hasSufficientPrecision(int width, int height, double minUlpsPerPixel) {
        validateDimensions(width, height);
        if (!Double.isFinite(minUlpsPerPixel) || minUlpsPerPixel <= 0.0) return false;
        double stepReal = realUnitsPerPixel(width, height);
        double stepImaginary = imaginaryUnitsPerPixel(height);
        if (!(stepReal > 0.0) || !(stepImaginary > 0.0)
                || !Double.isFinite(stepReal) || !Double.isFinite(stepImaginary)) return false;
        double realUlp = Math.max(Math.ulp(minReal(width, height)), Math.ulp(maxReal(width, height)));
        double imaginaryUlp = Math.max(Math.ulp(minImaginary()), Math.ulp(maxImaginary()));
        return stepReal / realUlp >= minUlpsPerPixel
                && stepImaginary / imaginaryUlp >= minUlpsPerPixel;
    }

    public Viewport shiftedByPixels(int shiftX, int shiftY, int width, int height) {
        return shiftedByPixels(BigDecimal.valueOf(shiftX), BigDecimal.valueOf(shiftY), width, height);
    }

    private Viewport shiftedByPixels(BigDecimal shiftX, BigDecimal shiftY, int width, int height) {
        validateDimensions(width, height);
        BigDecimal realShift = realUnitsPerPixelExact(width, height)
                .multiply(shiftX, mathContext);
        BigDecimal imaginaryShift = imaginaryUnitsPerPixelExact(height)
                .multiply(shiftY, mathContext);
        BigDecimal real = center.real().subtract(realShift, mathContext);
        BigDecimal imaginary = center.imaginary().add(imaginaryShift, mathContext);
        BigDecimal intervals = BigDecimal.valueOf(height - 1L);
        // Each pixel of the shift moves the center by its share of the scale error.
        BigDecimal pixelError = scaleError.divide(intervals, ERROR_CONTEXT);
        return withCalculatedValues(new PreciseComplex(real, imaginary), scale, new PreciseComplex(
                errorOf(real, center.real(), shiftX.multiply(scale).negate(), intervals,
                        centerError.real().add(pixelError.multiply(shiftX.abs()), ERROR_CONTEXT)),
                errorOf(imaginary, center.imaginary(), shiftY.multiply(scale), intervals,
                        centerError.imaginary().add(pixelError.multiply(shiftY.abs()), ERROR_CONTEXT))));
    }

    public Viewport snapToPixelGrid(Viewport reference, int width, int height) {
        Objects.requireNonNull(reference);
        if (reference.scale.compareTo(scale) != 0) return this;
        BigDecimal rawShiftX = reference.center.real().subtract(center.real(), mathContext)
                .divide(reference.realUnitsPerPixelExact(width, height), mathContext);
        BigDecimal rawShiftY = center.imaginary().subtract(reference.center.imaginary(), mathContext)
                .divide(reference.imaginaryUnitsPerPixelExact(height), mathContext);
        // Clamping a deep viewport back into preset bounds can move it far more
        // than Integer.MAX_VALUE pixels. Grid alignment is a coordinate operation;
        // only the later overlap/reuse planner needs bounded integer offsets.
        BigDecimal shiftX = rawShiftX.setScale(0, RoundingMode.HALF_UP);
        BigDecimal shiftY = rawShiftY.setScale(0, RoundingMode.HALF_UP);
        return reference.shiftedByPixels(shiftX, shiftY, width, height);
    }

    public double zoomFactorFrom(Viewport defaultViewport) {
        Objects.requireNonNull(defaultViewport);
        return defaultViewport.scale.divide(scale, mathContext).doubleValue();
    }

    /** Whether both views have the same center and scale, whatever their rounding errors. */
    public boolean hasSameCoordinates(Viewport other) {
        return center.equals(other.center) && scale.compareTo(other.scale) == 0;
    }

    /** Rounding errors count, because they decide which coordinates next to the axes are zero. */
    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof Viewport viewport)) return false;
        return hasSameCoordinates(viewport) && centerError.equals(viewport.centerError)
                && scaleError.compareTo(viewport.scaleError) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(center, scale.stripTrailingZeros(), centerError, scaleError.stripTrailingZeros());
    }

    @Override
    public String toString() {
        return "Viewport[center=" + center + ", scale=" + scale + ']';
    }
}
