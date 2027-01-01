package com.shangin.fractal.formula;

/**
 * Density of a seeded point cloud on the attractor of Barnsley's fern, an iterated function
 * system of four weighted affine maps. A sample counts the points inside the pixel around it.
 *
 * <p>The cloud is never stored. Each composition of maps (a node) holds a known number of points
 * and splits them among its four children by weight, with rounding drawn from a generator seeded
 * by the node's path. A count descends only into nodes that cross the edge of the pixel, so
 * tiles, pan, zoom and antialiasing samples show one cloud. Nodes smaller than a quarter of a
 * pixel are not split, which moves a point by no more than that.
 */
public final class BarnsleyFernFormula implements PixelAreaFormula {
    public static final long DEFAULT_POINTS = 1_000_000_000_000L;
    public static final int DEFAULT_SEED = 1;
    /** Every count up to here is an exact binary64 value. */
    public static final long MAX_POINTS = 1_000_000_000_000_000L;

    /** x ← a·x + b·y, y ← c·x + d·y + f; taken with the probability in the last column. */
    private static final double[][] MAPS = {
            {0.0, 0.0, 0.0, 0.16, 0.0, 0.01},
            {0.85, 0.04, -0.04, 0.85, 1.6, 0.85},
            {0.2, -0.26, 0.23, 0.22, 1.6, 0.07},
            {-0.15, 0.28, 0.26, 0.24, 0.44, 0.07}};
    /** Probability of each map or an earlier one. */
    private static final double[] CUMULATIVE = {0.01, 0.86, 0.93, 1.0};

    /** Bounds of the attractor, rounded outward. */
    static final double MIN_X = -2.1821, MAX_X = 2.6559, MIN_Y = 0.0, MAX_Y = 9.9984;
    private static final double CENTER_X = (MIN_X + MAX_X) / 2, CENTER_Y = (MIN_Y + MAX_Y) / 2;
    private static final double HALF_WIDTH = (MAX_X - MIN_X) / 2, HALF_HEIGHT = (MAX_Y - MIN_Y) / 2;
    private static final double AREA = (MAX_X - MIN_X) * (MAX_Y - MIN_Y);

    /** Nodes no larger than this part of a pixel are not split. */
    private static final double NODE_PIXELS = 0.25;
    /** About the spacing of doubles in the cloud. It also bounds the recursion to fewer than 250 levels. */
    private static final double SMALLEST_NODE = 1e-15;
    /** Pixel of the home view in a frame about 1000 pixels high. */
    private static final double DEFAULT_PIXEL = 0.01;

    /** Colors by the density relative to a uniform cloud in the same bounds: 60 when equal. */
    private record Density(double relative) implements Convergence {
        @Override
        public double paletteValue(int steps) {
            return 120.0 * (1.0 - 1.0 / (1.0 + relative));
        }
    }

    private record Pixel(double left, double right, double bottom, double top, double nodeWidth, double nodeHeight) {}

    private final long points;
    private final int seed;

    public BarnsleyFernFormula(long points, int seed) {
        if (!isValidPointCount(points) || !isValidSeed(seed)) {
            throw new IllegalArgumentException("Fern requires 1 to 10^15 points and a non-negative seed");
        }
        this.points = points;
        this.seed = seed;
    }

    public static boolean isValidPointCount(long points) {
        return points >= 1 && points <= MAX_POINTS;
    }

    public static boolean isValidSeed(int seed) {
        return seed >= 0;
    }

    /** The density around a single coordinate, in a pixel of the default size. */
    @Override
    public FractalSample calculate(double real, double imaginary, int maxIterations) {
        return calculateArea(real - DEFAULT_PIXEL / 2, real + DEFAULT_PIXEL / 2,
                imaginary - DEFAULT_PIXEL / 2, imaginary + DEFAULT_PIXEL / 2,
                DEFAULT_PIXEL, DEFAULT_PIXEL, maxIterations);
    }

    /** The point count belongs to this formula, so {@code maxIterations} is only validated. */
    @Override
    public FractalSample calculateArea(double left, double right, double bottom, double top,
                                       double pixelWidth, double pixelHeight, int maxIterations) {
        if (!Double.isFinite(left) || !Double.isFinite(right) || !Double.isFinite(bottom) || !Double.isFinite(top)
                || left > right || bottom > top || maxIterations <= 0
                || !(pixelWidth > 0.0 && pixelWidth < Double.POSITIVE_INFINITY)
                || !(pixelHeight > 0.0 && pixelHeight < Double.POSITIVE_INFINITY)) {
            throw new IllegalArgumentException("Fern requires a finite area and a positive step limit");
        }
        long count = count(left, right, bottom, top, pixelWidth, pixelHeight);
        if (count == 0) return new FractalSample(1, false, 0.0, 0.0);
        double relative = count / (double) points * (AREA / (right - left) / (top - bottom));
        return new FractalSample(1, true, 0.0, 0.0, 2.0, Double.NaN, new Density(relative));
    }

    /**
     * Points in a pixel. Its left and bottom edges belong to it. Every pixel of a grid must
     * split the same nodes, so that decision uses the nominal size and not the rounded edges.
     */
    long count(double left, double right, double bottom, double top, double pixelWidth, double pixelHeight) {
        var pixel = new Pixel(left, right, bottom, top, Math.max(NODE_PIXELS * pixelWidth, SMALLEST_NODE),
                Math.max(NODE_PIXELS * pixelHeight, SMALLEST_NODE));
        return count(pixel, 1, 0, 0, 1, 0, 0, MIN_X, MAX_X, MIN_Y, MAX_Y, points, mix(seed));
    }

    /**
     * Points of one node in the pixel. The node is the image of the fern under (a b; c d) + (e, f)
     * and lies within the given bounds of its parent. Clamping to them keeps rounding from moving
     * a node, or the point that places it, out of a box by which a pixel has skipped the parent.
     */
    private static long count(Pixel pixel, double a, double b, double c, double d, double e, double f,
                              double minX, double maxX, double minY, double maxY,
                              long points, long random) {
        double centerX = a * CENTER_X + b * CENTER_Y + e;
        double centerY = c * CENTER_X + d * CENTER_Y + f;
        double halfWidth = Math.abs(a) * HALF_WIDTH + Math.abs(b) * HALF_HEIGHT;
        double halfHeight = Math.abs(c) * HALF_WIDTH + Math.abs(d) * HALF_HEIGHT;
        double left = Math.clamp(centerX - halfWidth, minX, maxX);
        double right = Math.clamp(centerX + halfWidth, minX, maxX);
        double bottom = Math.clamp(centerY - halfHeight, minY, maxY);
        double top = Math.clamp(centerY + halfHeight, minY, maxY);
        if (right < pixel.left || left >= pixel.right || top < pixel.bottom || bottom >= pixel.top) return 0;
        if (left >= pixel.left && right < pixel.right && bottom >= pixel.bottom && top < pixel.top) return points;
        if (2 * halfWidth <= pixel.nodeWidth && 2 * halfHeight <= pixel.nodeHeight) {
            // The stem base (0, 0) is on the fern, so its image is a point of this node. Every pixel
            // places the node by that one point, which counts it exactly once.
            double x = Math.clamp(e, left, right);
            double y = Math.clamp(f, bottom, top);
            return x >= pixel.left && x < pixel.right && y >= pixel.bottom && y < pixel.top ? points : 0;
        }
        // One draw rounds all four shares: each is within one point of its expectation and on
        // average equal to it, and together they are exactly the points of this node.
        double rounding = (mix(random) >>> 11) * 0x1p-53;
        long sum = 0;
        long assigned = 0;
        for (int i = 0; i < MAPS.length; i++) {
            long upTo = i == MAPS.length - 1 ? points
                    : Math.min(points, (long) (points * CUMULATIVE[i] + rounding));
            long share = upTo - assigned;
            assigned = upTo;
            if (share == 0) continue;
            double[] map = MAPS[i];
            sum += count(pixel, a * map[0] + b * map[2], a * map[1] + b * map[3],
                    c * map[0] + d * map[2], c * map[1] + d * map[3],
                    b * map[4] + e, d * map[4] + f, left, right, bottom, top,
                    share, mix(random + (i + 1) * 0x9e3779b97f4a7c15L));
        }
        return sum;
    }

    /** The SplitMix64 output function. */
    private static long mix(long value) {
        value = (value ^ value >>> 30) * 0xbf58476d1ce4e5b9L;
        value = (value ^ value >>> 27) * 0x94d049bb133111ebL;
        return value ^ value >>> 31;
    }
}
