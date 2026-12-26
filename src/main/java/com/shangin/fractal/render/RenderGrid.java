package com.shangin.fractal.render;

import com.shangin.fractal.math.Viewport;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

public record RenderGrid(
        double originReal,
        double originImaginary,
        double realStep,
        double imaginaryStep,
        long offsetX,
        long offsetY,
        int conjugateHeight,
        PreciseRenderGrid preciseGrid,
        AxisLine realAxisColumn,
        AxisLine imaginaryAxisRow
) {
    /**
     * The one grid column or row next to a coordinate axis, where the origin and the step cancel
     * and leave only their rounding error. It carries the correctly rounded coordinate instead.
     * The index counts from the grid origin, so it does not depend on the grid offset.
     */
    public record AxisLine(long index, double coordinate) {
        private static final MathContext ERROR_CONTEXT = new MathContext(3, RoundingMode.UP);
        static final AxisLine NONE = new AxisLine(Long.MIN_VALUE, Double.NaN);

        /**
         * Finds the line of a grid whose coordinates are {@code origin + index * step}, which is
         * {@code center + (2 * index - (size - 1)) * scale / (2 * (height - 1))} exactly.
         */
        private static AxisLine find(double origin, double step, BigDecimal center, BigDecimal scale,
                                     BigDecimal centerError, BigDecimal scaleError, int size, int height) {
            double nearest = Math.rint(-origin / step);
            if (!(Math.abs(nearest) < 1L << 52)) return NONE;
            // The origin, the step and their product are together off by less than 4 ulp. An origin
            // on the axis is itself only a rounding error, so the step then sets the magnitude.
            double magnitude = Math.max(Math.abs(origin), Math.abs(step));
            if (Math.abs(origin + nearest * step) > 4.0 * Math.ulp(magnitude)) return NONE;
            long index = (long) nearest;
            BigDecimal denominator = BigDecimal.valueOf(2L * (height - 1L));
            long halfSteps = 2L * index - (size - 1L);
            // Both products are exact, so the rounded sum is zero only if the coordinate is zero.
            BigDecimal numerator = center.multiply(denominator).add(
                    scale.multiply(BigDecimal.valueOf(halfSteps)), MathContext.DECIMAL128);
            BigDecimal coordinate = numerator.divide(denominator, MathContext.DECIMAL128);
            // The center line has the center's own coordinate. On any other line an axis can be hidden
            // behind the rounding of the center and the scale. Exact input has no such error.
            BigDecimal error = centerError.add(scaleError.multiply(BigDecimal.valueOf(Math.abs(halfSteps)))
                    .divide(denominator, ERROR_CONTEXT), ERROR_CONTEXT);
            if (halfSteps != 0 && Viewport.isRoundingResidue(coordinate, error, scale.abs())) {
                return new AxisLine(index, 0.0);
            }
            return new AxisLine(index, coordinate.doubleValue());
        }
    }

    public RenderGrid(
            double originReal,
            double originImaginary,
            double realStep,
            double imaginaryStep,
            long offsetX,
            long offsetY,
            int conjugateHeight
    ) {
        this(originReal, originImaginary, realStep, imaginaryStep,
                offsetX, offsetY, conjugateHeight, null, AxisLine.NONE, AxisLine.NONE);
    }

    public static RenderGrid from(
            Viewport viewport,
            int width,
            int height
    ) {
        Objects.requireNonNull(viewport);

        PreciseRenderGrid precise = PreciseRenderGrid.from(viewport, width, height);

        double originReal = precise.originReal().doubleValue();
        double originImaginary = precise.originImaginary().doubleValue();
        double realStep = precise.realStep().doubleValue();
        double imaginaryStep = precise.imaginaryStep().doubleValue();
        BigDecimal scale = viewport.scaleExact();

        return new RenderGrid(
                originReal,
                originImaginary,
                realStep,
                imaginaryStep,
                0,
                0,
                precise.conjugateHeight(),
                precise,
                AxisLine.find(originReal, realStep, viewport.center().real(), scale,
                        viewport.centerError().real(), viewport.scaleError(), width, height),
                // Rows run down, against the imaginary axis.
                AxisLine.find(originImaginary, -imaginaryStep, viewport.center().imaginary(), scale.negate(),
                        viewport.centerError().imaginary(), viewport.scaleError(), height, height));
    }

    public double realAt(int x) {
        long gridX = (long) x + offsetX;

        if (gridX == realAxisColumn.index()) return realAxisColumn.coordinate();
        return originReal + gridX * realStep;
    }

    public double imaginaryAt(int y) {
        long gridY = (long) y + offsetY;

        if (conjugateHeight > 0
                && gridY >= (conjugateHeight + 1L) / 2L
                && gridY < conjugateHeight) {
            return -rawImaginaryAt(conjugateHeight - 1L - gridY);
        }

        return rawImaginaryAt(gridY);
    }

    private double rawImaginaryAt(long gridY) {
        if (gridY == imaginaryAxisRow.index()) return imaginaryAxisRow.coordinate();
        return originImaginary - gridY * imaginaryStep;
    }

    /**
     * Whether this grid has the coordinates of another grid of the same view at the lines next
     * to the axes inside a frame. Elsewhere grids differ only by their double rounding error,
     * but next to an axis even a tiny difference separates zero from nonzero, which must
     * always agree. The tolerance applies to two nonzero coordinates.
     */
    boolean matchesNextToAxes(RenderGrid other, int width, int height,
                              double realTolerance, double imaginaryTolerance) {
        for (RenderGrid grid : new RenderGrid[]{this, other}) {
            long x = grid.realAxisColumn.index() - grid.offsetX;
            if (grid.realAxisColumn != AxisLine.NONE && x >= 0 && x < width
                    && !matches(realAt((int) x), other.realAt((int) x), realTolerance)) return false;
            long y = grid.imaginaryAxisRow.index() - grid.offsetY;
            if (grid.imaginaryAxisRow != AxisLine.NONE && y >= 0 && y < height
                    && !matches(imaginaryAt((int) y), other.imaginaryAt((int) y), imaginaryTolerance)) return false;
        }
        return true;
    }

    private static boolean matches(double first, double second, double tolerance) {
        return first == second || first != 0.0 && second != 0.0 && tolerance > 0.0
                && Math.abs(first - second) <= tolerance + Math.ulp(first);
    }

    /** Returns whether every render row has an exact conjugate mirror row. */
    public boolean isConjugateSymmetric(int height) {
        if (height < 1) {
            throw new IllegalArgumentException("Height must be positive");
        }

        double firstRow = imaginaryAt(0);
        double lastRow = imaginaryAt(height - 1);
        double gridMagnitude = Math.max(
                Math.max(Math.abs(firstRow), Math.abs(lastRow)),
                Math.abs(imaginaryStep * Math.max(1, height - 1))
        );
        double tolerance = 8.0 * Math.ulp(gridMagnitude == 0.0 ? 1.0 : gridMagnitude);

        for (int y = 0; y < (height + 1) / 2; y++) {
            double first = imaginaryAt(y);
            double mirror = imaginaryAt(height - 1 - y);

            if (Math.abs(first + mirror) > tolerance) {
                return false;
            }
        }

        return true;
    }

    public RenderGrid shifted(PixelShift shift) {
        Objects.requireNonNull(shift);

        return new RenderGrid(
                originReal,
                originImaginary,
                realStep,
                imaginaryStep,
                offsetX - shift.dx(),
                offsetY - shift.dy(),
                conjugateHeight,
                preciseGrid == null ? null : preciseGrid.shifted(shift),
                realAxisColumn,
                imaginaryAxisRow);
    }
}
