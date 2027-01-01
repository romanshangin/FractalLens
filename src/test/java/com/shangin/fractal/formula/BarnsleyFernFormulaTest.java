package com.shangin.fractal.formula;

import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.PixelShift;
import com.shangin.fractal.render.RenderGrid;
import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

class BarnsleyFernFormulaTest {
    /** A binary fraction, so that the edges of neighboring pixels are exactly equal. */
    private static final double PIXEL = 0.125;
    private static final int COLUMNS = 48, ROWS = 84, PARTS = 16;
    private static final double LEFT = -3, BOTTOM = -0.25;

    private static long[] counts(BarnsleyFernFormula formula) {
        return counts(formula, 1);
    }

    /** Points of every pixel divided into the given number of parts in each direction. */
    private static long[] counts(BarnsleyFernFormula formula, int parts) {
        double size = PIXEL / parts;
        int columns = COLUMNS * parts;
        long[] counts = new long[columns * ROWS * parts];
        for (int i = 0; i < counts.length; i++) {
            double left = LEFT + i % columns * size, bottom = BOTTOM + i / columns * size;
            counts[i] = formula.count(left, left + size, bottom, bottom + size, size, size);
        }
        return counts;
    }

    /** Points of one pixel, extended on every side by the margin in parts or reduced by a negative one. */
    private static long around(long[] counts, int pixel, int margin) {
        int columns = COLUMNS * PARTS;
        int left = pixel % COLUMNS * PARTS, bottom = pixel / COLUMNS * PARTS;
        long sum = 0;
        for (int y = Math.max(0, bottom - margin); y < Math.min(ROWS * PARTS, bottom + PARTS + margin); y++) {
            for (int x = Math.max(0, left - margin); x < Math.min(columns, left + PARTS + margin); x++) {
                sum += counts[y * columns + x];
            }
        }
        return sum;
    }

    private static long sum(long[] counts) {
        long sum = 0;
        for (long count : counts) sum += count;
        return sum;
    }

    /** One step of the textbook chaos game. */
    private static double[] step(double x, double y, double choice) {
        if (choice < 0.01) return new double[] {0, 0.16 * y};
        if (choice < 0.86) return new double[] {0.85 * x + 0.04 * y, -0.04 * x + 0.85 * y + 1.6};
        if (choice < 0.93) return new double[] {0.2 * x - 0.26 * y, 0.23 * x + 0.22 * y + 1.6};
        return new double[] {-0.15 * x + 0.28 * y, 0.26 * x + 0.24 * y + 0.44};
    }

    @Test
    void densityMatchesAnIndependentChaosGame() {
        int steps = 4_000_000;
        var random = new SplittableRandom(7);
        long[] reference = new long[COLUMNS * ROWS];
        double[] point = {0, 0};
        for (int i = 0; i < steps; i++) {
            point = step(point[0], point[1], random.nextDouble());
            assertTrue(point[0] > BarnsleyFernFormula.MIN_X && point[0] < BarnsleyFernFormula.MAX_X
                    && point[1] >= BarnsleyFernFormula.MIN_Y && point[1] < BarnsleyFernFormula.MAX_Y);
            reference[(int) ((point[1] - BOTTOM) / PIXEL) * COLUMNS + (int) ((point[0] - LEFT) / PIXEL)]++;
        }
        // A point is placed within a quarter of a part, so points near an edge may be on either side.
        long[] counts = counts(new BarnsleyFernFormula(1_000_000_000_000L, 1), PARTS);
        for (int i = 0; i < reference.length; i++) {
            double least = around(counts, i, -1) * 1e-12 * steps;
            double most = around(counts, i, 1) * 1e-12 * steps;
            // Consecutive steps are correlated, which widens the spread of a count.
            assertTrue(reference[i] >= least - 12 - 8 * Math.sqrt(least)
                    && reference[i] <= most + 12 + 8 * Math.sqrt(most),
                    "Pixel " + i + ": " + reference[i] + " outside " + least + " to " + most);
        }
    }

    @Test
    void everyPointIsCountedExactlyOnce() {
        for (long points : new long[] {1, 2, 999, 1_000_003, 1_000_000_000_000L, BarnsleyFernFormula.MAX_POINTS}) {
            for (int seed : new int[] {0, 1, Integer.MAX_VALUE}) {
                assertEquals(points, sum(counts(new BarnsleyFernFormula(points, seed))), points + ", seed " + seed);
            }
        }
    }

    @Test
    void renderGridsCountEveryPointExactlyOnce() {
        var formula = new BarnsleyFernFormula(1_000_000_000_000L, 1);
        for (int width : new int[] {796, 798, 800, 801, 802}) {
            assertEquals(1_000_000_000_000L, sum(formula, RenderGrid.from(
                    new Viewport("0", "5", "10.6"), width, 600), width, 600, 0, 0), "Width " + width);
        }
        var grid = RenderGrid.from(new Viewport("0.24", "5", "10.6"), 640, 401);
        // Every antialiasing sample of a pixel sees the whole cloud too, and so does a panned grid.
        for (double offset : new double[] {-0.375, -0.125, 0, 0.5}) {
            assertEquals(1_000_000_000_000L, sum(formula, grid, 640, 401, offset, -offset), "Offset " + offset);
        }
        for (var shift : new PixelShift[] {new PixelShift(1, 0), new PixelShift(-57, 6), new PixelShift(101, -7)}) {
            assertEquals(1_000_000_000_000L, sum(formula, grid.shifted(shift), 640, 401, 0, 0), shift.toString());
        }
    }

    @Test
    void roundedPixelSizesDoNotChangeTheTotal() {
        // The rounded width of a pixel differs between columns of these grids.
        for (long points : new long[] {1_000_000, 1_000_000_000_000L}) {
            var formula = new BarnsleyFernFormula(points, 1);
            assertEquals(points, sum(formula, RenderGrid.from(
                    new Viewport("0", "5", "10.8117098496"), 100, 67), 100, 67, 0, 0));
            assertEquals(points, sum(formula, RenderGrid.from(
                    new Viewport("0", "5", "11.1393374208"), 100, 69), 100, 69, 0, 0));
        }
        var formula = new BarnsleyFernFormula(1_000_000_000_000L, 1);
        var random = new SplittableRandom(3);
        for (int i = 0; i < 1500; i++) {
            int height = random.nextInt(40, 90);
            var view = new Viewport(Double.toString(random.nextDouble(-0.5, 0.5)), "5",
                    Double.toString(random.nextDouble(10.6, 12)));
            assertEquals(1_000_000_000_000L, sum(formula, RenderGrid.from(view, 100, height), 100, height, 0, 0),
                    view + ", height " + height);
        }
    }

    @Test
    void edgesThroughTheBasesOfStemsLoseNoPoints() {
        // Copies of the stem start exactly at these heights, and the bounds of their nodes do too.
        double[] bases = {0, 0.44, 1.6, 0.85 * 1.6 + 1.6, 0.22 * 1.6 + 1.6, 0.24 * 1.6 + 0.44};
        var edges = new java.util.TreeSet<Double>(java.util.List.of(-1.0, 4.0, 6.0, 8.0, 11.0));
        for (double base : bases) {
            double below = base, above = base;
            edges.add(base);
            for (int i = 0; i < 3; i++) {
                edges.add(below = Math.nextDown(below));
                edges.add(above = Math.nextUp(above));
            }
        }
        for (double size : new double[] {0.001, 0.01, 1}) {
            var formula = new BarnsleyFernFormula(BarnsleyFernFormula.MAX_POINTS, 1);
            for (double split : new double[] {0, 0.064, -0.416, 0.448}) {
                long sum = 0;
                Double bottom = null;
                for (double top : edges) {
                    if (bottom != null) {
                        sum += formula.count(-3, split, bottom, top, size, size)
                                + formula.count(split, 3, bottom, top, size, size);
                    }
                    bottom = top;
                }
                assertEquals(BarnsleyFernFormula.MAX_POINTS, sum, "Size " + size + ", split " + split);
            }
        }
    }

    private static long sum(BarnsleyFernFormula formula, RenderGrid grid, int width, int height,
                            double offsetX, double offsetY) {
        return java.util.stream.IntStream.range(0, width * height).parallel().mapToLong(i -> {
            int x = i % width, y = i / width;
            return formula.count(grid.leftEdgeAt(x, offsetX), grid.leftEdgeAt(x + 1, offsetX),
                    grid.topEdgeAt(y + 1, offsetY), grid.topEdgeAt(y, offsetY),
                    grid.realStep(), grid.imaginaryStep());
        }).sum();
    }

    @Test
    void zoomMovesPointsByNoMoreThanAQuarterOfAPixel() {
        var cloud = new BarnsleyFernFormula(1000, 5);
        long[] zoomed = counts(cloud, PARTS);
        assertEquals(1000, sum(zoomed));
        // A quarter of a pixel, and a quarter of a part for the zoomed cloud.
        int margin = PARTS / 4 + 1;
        assertEquals(0, outside(counts(cloud), zoomed, margin));
        // The check tells a different cloud of the same density apart.
        int others = outside(counts(new BarnsleyFernFormula(1000, 6)), zoomed, margin);
        assertTrue(others > 100, "Pixels: " + others);
    }

    private static int outside(long[] counts, long[] zoomed, int margin) {
        int outside = 0;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] < around(zoomed, i, -margin) || counts[i] > around(zoomed, i, margin)) outside++;
        }
        return outside;
    }

    @Test
    void theSeedSelectsAReproducibleCloud() {
        long[] first = counts(new BarnsleyFernFormula(1000, 1));
        assertArrayEquals(first, counts(new BarnsleyFernFormula(1000, 1)));
        assertFalse(java.util.Arrays.equals(first, counts(new BarnsleyFernFormula(1000, 2))));
        // A fixture against changes of the generator, which would change saved scenes.
        long hash = 0;
        for (long count : first) hash = 31 * hash + count;
        assertEquals(FIXTURE, hash);
    }

    private static final long FIXTURE = -2_586_164_495_243_938_016L;

    @Test
    void theBoundsContainTheWholeFernAndAreTight() {
        for (double[] direction : new double[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            double bound = direction[0] > 0 ? BarnsleyFernFormula.MAX_X : direction[0] < 0 ? -BarnsleyFernFormula.MIN_X
                    : direction[1] > 0 ? BarnsleyFernFormula.MAX_Y : -BarnsleyFernFormula.MIN_Y;
            assertTrue(within(bound, direction[0], direction[1], 0), "Beyond " + bound);
            assertFalse(within(bound - 2e-4, direction[0], direction[1], 0), "Far from " + bound);
        }
    }

    /**
     * Whether p·(x, y) + offset stays within the bound on the whole fern, the union of its four
     * images. The fern holds (0, 0), and every map keeps the disc of radius 12 in itself.
     */
    private static boolean within(double bound, double x, double y, double offset) {
        if (offset > bound) return false;
        double radius = 12 * Math.hypot(x, y);
        // The stem base attains its bound exactly, so its images only approach it.
        if (offset + radius <= bound || radius < 1e-9) return true;
        return within(bound, 0, 0.16 * y, offset)
                && within(bound, 0.85 * x - 0.04 * y, 0.04 * x + 0.85 * y, offset + 1.6 * y)
                && within(bound, 0.2 * x + 0.23 * y, -0.26 * x + 0.22 * y, offset + 1.6 * y)
                && within(bound, -0.15 * x + 0.26 * y, 0.28 * x + 0.24 * y, offset + 0.44 * y);
    }

    @Test
    void colorsDependOnDensityAndNotOnTheNumberOfPoints() {
        var few = new BarnsleyFernFormula(1_000_000_000L, 1);
        var many = new BarnsleyFernFormula(1_000_000_000_000L, 1);
        var sample = few.calculate(0.5, 5, 300);
        assertTrue(sample.escaped());
        assertEquals(many.calculate(0.5, 5, 300).smoothIterations(), sample.smoothIterations(), 0.1);
        double relative = few.count(0.495, 0.505, 4.995, 5.005, 0.01, 0.01) / 1e9 / (0.01 * 0.01) * (4.838 * 9.9984);
        assertEquals(120 * relative / (1 + relative), sample.smoothIterations(), 1e-9);
        // The iteration limit of the caller does not change the sample.
        assertEquals(sample, few.calculate(0.5, 5, 1));
        for (double[] empty : new double[][] {{2, 1}, {-1e300, 0}, {0, 1e300}}) {
            assertFalse(few.calculate(empty[0], empty[1], 300).escaped());
        }
    }

    @Test
    void rejectsInvalidParametersAndCoordinates() {
        for (long points : new long[] {-1, 0, BarnsleyFernFormula.MAX_POINTS + 1, Long.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> new BarnsleyFernFormula(points, 1));
        }
        assertThrows(IllegalArgumentException.class, () -> new BarnsleyFernFormula(1, -1));
        var formula = new BarnsleyFernFormula(BarnsleyFernFormula.MAX_POINTS, 0);
        for (double size : new double[] {-1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> formula.calculateArea(0, size, 0, 1, 1, 1, 1));
            assertThrows(IllegalArgumentException.class, () -> formula.calculateArea(0, 1, 0, size, 1, 1, 1));
            assertThrows(IllegalArgumentException.class, () -> formula.calculateArea(0, 1, 0, 1, size, 1, 1));
            assertThrows(IllegalArgumentException.class, () -> formula.calculateArea(0, 1, 0, 1, 1, size, 1));
        }
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(Double.NaN, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(0, Double.POSITIVE_INFINITY, 1));
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(0, 0, 0));
        // The recursion stays bounded for any pixel size. All maps keep the stem base or the tip.
        assertTrue(formula.count(0, 1e-300, 0, 1e-300, 1e-300, 1e-300) >= 0);
    }
}
