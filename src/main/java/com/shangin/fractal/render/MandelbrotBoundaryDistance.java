package com.shangin.fractal.render;

import com.shangin.fractal.formula.MandelbrotFormula;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Estimates how far a Mandelbrot parameter lies from the set's boundary, in pixels of a sampled
 * grid. Outside the set it uses the exterior distance estimate, which also sees filaments thinner
 * than a pixel; inside, where that estimate is unavailable, it uses the distance to the nearest
 * escaping sample of the grid. Distances are capped at {@link #range()}.
 */
public final class MandelbrotBoundaryDistance {
    private static final int EXTERIOR_ITERATIONS = 1_000;
    /** Neighbor tests between cancellation checks. */
    static final int CANCELLATION_CHECK_WORK = 65_536;
    private final MandelbrotFormula formula = new MandelbrotFormula();
    private final RenderGrid grid;
    private final int width;
    private final int height;
    private final int range;
    private final int exteriorIterations;
    private final float[] interior;

    private MandelbrotBoundaryDistance(RenderGrid grid, int width, int height, int range,
                                       int exteriorIterations, float[] interior) {
        this.grid = grid;
        this.exteriorIterations = exteriorIterations;
        this.width = width;
        this.height = height;
        this.range = range;
        this.interior = interior;
    }

    /**
     * Builds the interior distance field from a completed Mandelbrot sample plane rendered on
     * {@code grid}. Points beyond the plane count as escaping.
     */
    public static MandelbrotBoundaryDistance of(SamplePlane samples, RenderGrid grid, int range) {
        return of(samples, grid, range, EXTERIOR_ITERATIONS, () -> false);
    }

    /**
     * As {@link #of(SamplePlane, RenderGrid, int)}, with {@code exteriorIterations} iterations
     * for the exterior distance estimate. {@code cancelled} is checked after at most
     * {@value #CANCELLATION_CHECK_WORK} neighbor tests, or one search row when that row is longer.
     *
     * @return the field, or {@code null} when {@code cancelled} reported cancellation
     */
    public static MandelbrotBoundaryDistance of(SamplePlane samples, RenderGrid grid, int range,
                                                int exteriorIterations, BooleanSupplier cancelled) {
        Objects.requireNonNull(samples);
        Objects.requireNonNull(grid);
        Objects.requireNonNull(cancelled);
        if (range < 1) throw new IllegalArgumentException("Range must be positive");
        if (exteriorIterations < 1) throw new IllegalArgumentException("Exterior iterations must be positive");
        int width = samples.width();
        int height = samples.height();
        float[] interior = new float[width * height];
        CancellationBudget budget = new CancellationBudget(cancelled);
        if (budget.cancelled()) return null;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = y * width + x;
                if (samples.escaped(index)) continue;
                float distance = nearestEscaped(samples, x, y, range, budget);
                if (Float.isNaN(distance)) return null;
                interior[index] = distance;
            }
            if (budget.spend(width)) return null;
        }
        return new MandelbrotBoundaryDistance(grid, width, height, range, exteriorIterations, interior);
    }

    // The boundary lies between a sample and its escaping neighbor, half a pixel from the sample.
    // Returns NaN once cancelled.
    private static float nearestEscaped(SamplePlane samples, int x, int y, int range, CancellationBudget budget) {
        int nearest = (range + 1) * (range + 1);
        for (int dy = -range; dy <= range; dy++) {
            if (budget.spend(2 * range + 1)) return Float.NaN;
            for (int dx = -range; dx <= range; dx++) {
                int squared = dx * dx + dy * dy;
                if (squared >= nearest) continue;
                int nx = x + dx;
                int ny = y + dy;
                boolean outside = nx < 0 || ny < 0 || nx >= samples.width() || ny >= samples.height();
                if (outside || samples.escaped(ny * samples.width() + nx)) nearest = squared;
            }
        }
        return (float) Math.min(range, Math.sqrt(nearest) - 0.5);
    }

    /** Checks cancellation after a bounded amount of work, so long searches stop promptly. */
    private static final class CancellationBudget {
        private final BooleanSupplier cancelled;
        private long work;

        private CancellationBudget(BooleanSupplier cancelled) {
            this.cancelled = cancelled;
        }

        private boolean cancelled() {
            return cancelled.getAsBoolean();
        }

        // Records work and reports cancellation once enough work has accumulated since the last check.
        private boolean spend(int amount) {
            work += amount;
            if (work < CANCELLATION_CHECK_WORK) return false;
            work = 0;
            return cancelled.getAsBoolean();
        }
    }

    /**
     * Distance from {@code (real, imaginary)} to the set's boundary in grid pixels, at most
     * {@link #range()}. Where the exterior estimate is unavailable, a point beyond the grid adds
     * its distance from the grid's edge, so a grid covering the whole set never slows points far
     * outside it.
     */
    public double pixels(double real, double imaginary) {
        var exterior = formula.calculateDistance(real, imaginary, exteriorIterations);
        if (exterior.hasDistance()) return Math.min(range, exterior.distance() / grid.realStep());
        double gridX = (real - grid.originReal()) / grid.realStep();
        double gridY = (grid.originImaginary() - imaginary) / grid.imaginaryStep();
        double x = Math.clamp(gridX, 0, width - 1);
        double y = Math.clamp(gridY, 0, height - 1);
        double beyond = Math.hypot(gridX - x, gridY - y);
        if (!(beyond < range)) return range;
        int left = Math.min((int) x, width - 2);
        int top = Math.min((int) y, height - 2);
        double fx = x - left;
        double fy = y - top;
        double upper = interior[top * width + left] * (1 - fx) + interior[top * width + left + 1] * fx;
        double lower = interior[(top + 1) * width + left] * (1 - fx) + interior[(top + 1) * width + left + 1] * fx;
        return Math.min(range, upper * (1 - fy) + lower * fy + beyond);
    }

    public int range() {
        return range;
    }
}
