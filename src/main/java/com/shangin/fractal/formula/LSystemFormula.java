package com.shangin.fractal.formula;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The path of a turtle that follows a Lindenmayer system: an axiom whose letters are replaced by
 * their rules a fixed number of times. {@code F} and {@code G} draw a line of length one,
 * {@code f} moves without drawing, {@code +} and {@code -} turn left and right, and brackets
 * return to where they opened. Other letters only take part in the rules. The figure is scaled
 * to fit the square from −1 to 1. A pixel has the color of the first line that crosses it.
 *
 * <p>The expanded text is never built. Every letter with a number of remaining replacements is
 * one node, shared by all its occurrences, which knows its children and a circle around its
 * part of the path. A pixel descends only into nodes whose circle reaches it. Nodes no larger than a
 * quarter of a pixel are drawn as one point, which moves a line by no more than that.
 */
public final class LSystemFormula implements PixelAreaFormula {
    public static final String DEFAULT_AXIOM = "F";
    public static final String DEFAULT_RULES = "F=F+G,G=F-G";
    public static final int DEFAULT_GENERATIONS = 20;
    public static final double DEFAULT_TURN_ANGLE = 90.0;
    public static final double DEFAULT_START_ANGLE = 0.0;
    public static final int MAX_AXIOM_LENGTH = 100;
    public static final int MAX_RULES_LENGTH = 500;
    public static final int MAX_GENERATIONS = 50;
    /** Lines and moves of the whole path. This bounds the work of any single pixel. */
    public static final int MAX_STEPS = 2_000_000;
    /**
     * Nodes that a single pixel may examine, at any place and zoom. Most curves need a few
     * hundred. A path that repeats the same lines needs as many as it has repeats.
     */
    public static final int MAX_EXAMINED_NODES = 32_768;

    /** Nodes no larger than this part of a pixel are not split. */
    private static final double NODE_PIXELS = 0.25;
    /**
     * Binary64 spacings at 1 in the smallest allowed pixel, so that no line is drawn more than about
     * a quarter of a pixel away because of rounding. The path to a line has at most 51 levels. At
     * level k the rounded rotation is off by up to 4k·2^-53 and moves the next start, which
     * lies within √2 sizes of the figure, by as much. All levels together stay below 7600·2^-53 sizes,
     * and the bounds of the figure, which place its center, have the same limit. At a size of 2 both
     * add up to less than 2^14 spacings. The smallest pixel is still far below the shortest step.
     */
    static final double MIN_ULPS_PER_PIXEL = 0x1p16;
    /** The same limit for one position, relative to half the size of the figure. */
    private static final double ROUNDING = 0x1p13 * 0x1p-52;
    /** Pixel of the home view in a frame about 1000 pixels high. */
    private static final double DEFAULT_PIXEL = 0.002;
    private static final BigDecimal FULL_TURN = BigDecimal.valueOf(360);
    private static final BigDecimal RIGHT_ANGLE = BigDecimal.valueOf(90);
    private static final BigDecimal HALF_RIGHT_ANGLE = BigDecimal.valueOf(45);

    /** Colors by the place along the path, from 60 at its start to 130 at its end, clear of the dark start of a palette. */
    private record Place(double along) implements Convergence {
        @Override
        public double paletteValue(int steps) {
            return 60.0 + 70.0 * along;
        }
    }

    /**
     * Part of the path in its own frame, which starts at the origin and heads along x.
     *
     * @param lines drawn lines, including those of all children
     * @param radius of the circle that holds every line and move
     * @param children parts that draw something, in drawing order, or null for a single line
     */
    private record Node(int lines, double centerX, double centerY, double radius, Child[] children) {}

    /** A node placed in its parent, after the given number of the parent's lines. */
    private record Child(Node node, double x, double y, double cos, double sin, int firstLine) {}

    /**
     * What a node does to the turtle, with an outline of its path, needed only to build its parents.
     *
     * @param pieces parts that the outline simplifies, or an empty list when it is exact
     */
    private record Part(Node node, Precise endX, Precise endY, BigDecimal turn, Outline outline,
                        List<Piece> pieces) {}

    /** A part placed in its parent. Unlike children, pieces include parts that only move. */
    private record Piece(Part part, double x, double y, double cos, double sin) {}

    /** Corners of a convex hull. Points of the path lie at most the error outside. */
    private record Outline(double[][] corners, double error) {}

    private record State(Precise x, Precise y, BigDecimal heading) {}

    private record Direction(Precise cos, Precise sin) {}

    /** The unevaluated sum of two doubles, with about 106 bits. Sums of many steps lose nothing visible. */
    private record Precise(double high, double low) {
        static final Precise ZERO = new Precise(0, 0), ONE = new Precise(1, 0);
        /** π/180. */
        static final Precise RADIAN = new Precise(0.017453292519943295, 2.9486522708701687e-19);

        static Precise of(BigDecimal value) {
            double high = value.doubleValue();
            return new Precise(high, value.subtract(new BigDecimal(high)).doubleValue());
        }

        /** For |high| ≥ |low|. */
        private static Precise normalized(double high, double low) {
            double sum = high + low;
            return new Precise(sum, low - (sum - high));
        }

        Precise plus(Precise other) {
            double sum = high + other.high, added = sum - high;
            double rest = (high - (sum - added)) + (other.high - added);
            return normalized(sum, rest + (low + other.low));
        }

        Precise times(Precise other) {
            double product = high * other.high;
            return normalized(product, Math.fma(high, other.high, -product) + (high * other.low + low * other.high));
        }

        Precise dividedBy(int divisor) {
            double quotient = high / divisor;
            return normalized(quotient, (Math.fma(-quotient, divisor, high) + low) / divisor);
        }

        Precise negated() {
            return new Precise(-high, -low);
        }
    }

    private record Key(char symbol, int generations) {}

    /** A pixel in units of the line length. */
    private record Pixel(double left, double right, double bottom, double top, double smallestNode) {}

    private static final Node LINE = new Node(1, 0.5, 0.0, 0.5, null);

    private final Node root;
    private final double startCos, startSin;
    /** Lines per unit of the plane, and the center of the figure in lines. */
    private final double unit, centerX, centerY;

    public LSystemFormula(String axiom, String rules, int generations, double turnAngle, double startAngle) {
        if (!isValidAxiom(axiom) || !isValidRules(rules)) {
            throw new IllegalArgumentException("L-system requires letters, + and -, and paired brackets");
        }
        if (!isValidGenerations(generations) || !isValidTurnAngle(turnAngle) || !isValidStartAngle(startAngle)) {
            throw new IllegalArgumentException("L-system requires 0 to 50 generations, a turn angle above 0 and "
                    + "up to 180 degrees and a start angle from 0 to below 360 degrees");
        }
        Map<Character, String> productions = productions(rules);
        long steps = count(axiom, productions, generations, "FGf");
        if (steps > MAX_STEPS) {
            throw new IllegalArgumentException("L-system path is longer than " + MAX_STEPS + " steps");
        }
        Part figure = new Builder(productions, BigDecimal.valueOf(turnAngle)).sequence(axiom, generations);
        if (figure.node().lines() == 0) throw new IllegalArgumentException("L-system draws no lines");

        Direction start = direction(BigDecimal.valueOf(startAngle));
        startCos = start.cos().high();
        startSin = start.sin().high();
        double maxX = farthest(figure, startCos, -startSin), minX = -farthest(figure, -startCos, startSin);
        double maxY = farthest(figure, startSin, startCos), minY = -farthest(figure, -startSin, -startCos);
        double size = Math.max(maxX - minX, maxY - minY);
        root = figure.node();
        unit = size / 2;
        centerX = (minX + maxX) / 2;
        centerY = (minY + maxY) / 2;
        if (isCrowded(centerX, centerY, size)) {
            throw new IllegalArgumentException("L-system path draws too many lines in one place");
        }
    }

    /** What a search for lines examines when it finds none. */
    private static final class Work {
        /** All nodes, including those that turn out not to reach the area. */
        private int nodes;
        /** At most this many nodes lie within those that reach the area but are too small to be split. */
        private long undivided;
    }

    /**
     * Whether a pixel could examine too many nodes. This covers all pixels with a center in the
     * given square and a side up to that of the square. Pixels with a center outside the figure
     * examine no more than those with the nearest center inside.
     */
    private boolean isCrowded(double x, double y, double side) {
        // Every pixel of more than half the side lies within this area and splits no smaller nodes.
        var area = new Pixel(x - side, x + side, y - side, y + side, NODE_PIXELS * side / 2);
        Work work = work(area);
        if (work.nodes > MAX_EXAMINED_NODES) return true;
        // Smaller pixels examine a part of these nodes and of those within the undivided ones.
        // No node is shorter than a line, so below that length every node is split already.
        if (area.smallestNode < 1 || work.nodes + work.undivided <= MAX_EXAMINED_NODES) return false;
        double half = side / 2, quarter = side / 4;
        return isCrowded(x - quarter, y - quarter, half) || isCrowded(x + quarter, y - quarter, half)
                || isCrowded(x - quarter, y + quarter, half) || isCrowded(x + quarter, y + quarter, half);
    }

    private Work work(Pixel area) {
        var work = new Work();
        examine(work, area, root, 0, 0, startCos, startSin, unit * ROUNDING);
        return work;
    }

    /** Follows {@link #firstLine} for an area without lines, until the limit is exceeded. */
    private static void examine(Work work, Pixel area, Node node, double x, double y, double cos, double sin,
                                double rounding) {
        if (++work.nodes > MAX_EXAMINED_NODES) return;
        double centerX = x + (cos * node.centerX - sin * node.centerY);
        double centerY = y + (sin * node.centerX + cos * node.centerY);
        if (!reaches(node, centerX, centerY, area, rounding)) return;
        if (node.children == null || 2 * node.radius <= area.smallestNode) {
            // Every node splits into at least two or is a line.
            work.undivided += 2L * (node.lines - 1);
            return;
        }
        for (Child child : node.children) {
            examine(work, area, child.node, x + (cos * child.x - sin * child.y), y + (sin * child.x + cos * child.y),
                    cos * child.cos - sin * child.sin, sin * child.cos + cos * child.sin, rounding);
            if (work.nodes > MAX_EXAMINED_NODES) return;
        }
    }

    /** Nodes that the search for a pixel examines at most, or a number above the limit. */
    int examinedNodes(double left, double right, double bottom, double top, double pixelWidth, double pixelHeight) {
        return work(pixel(left, right, bottom, top, pixelWidth, pixelHeight)).nodes;
    }

    /** How far the path reaches in a direction. */
    private static double farthest(Part part, double x, double y) {
        return farthest(part, x, y, 0, Double.NEGATIVE_INFINITY);
    }

    /**
     * Looks inside a part only when its simplified outline could hide a farther point. Such parts
     * have more steps than an outline has corners, so there are few of them.
     */
    private static double farthest(Part part, double x, double y, double start, double known) {
        double reach = Double.NEGATIVE_INFINITY;
        for (double[] corner : part.outline().corners()) {
            reach = Math.max(reach, start + (x * corner[0] + y * corner[1]));
        }
        double farthest = Math.max(known, reach);
        if (reach + part.outline().error() <= farthest) return farthest;
        for (Piece piece : part.pieces()) {
            farthest = farthest(piece.part(), x * piece.cos() + y * piece.sin(), y * piece.cos() - x * piece.sin(),
                    start + (x * piece.x() + y * piece.y()), farthest);
        }
        return farthest;
    }

    public static boolean isValidAxiom(String axiom) {
        return !axiom.isEmpty() && axiom.length() <= MAX_AXIOM_LENGTH && isValidText(axiom);
    }

    /** Comma-separated rules such as {@code F=F+G,G=F-G}, one per letter. The text may be empty. */
    public static boolean isValidRules(String rules) {
        if (rules.length() > MAX_RULES_LENGTH) return false;
        if (rules.isEmpty()) return true;
        long letters = 0;
        for (String rule : rules.split(",", -1)) {
            if (rule.length() < 2 || !isLetter(rule.charAt(0)) || rule.charAt(1) != '='
                    || !isValidText(rule.substring(2))) return false;
            long letter = 1L << rule.charAt(0) - 'A';
            if ((letters & letter) != 0) return false;
            letters |= letter;
        }
        return true;
    }

    public static boolean isValidGenerations(int generations) {
        return generations >= 0 && generations <= MAX_GENERATIONS;
    }

    public static boolean isValidTurnAngle(double degrees) {
        return degrees > 0.0 && degrees <= 180.0;
    }

    public static boolean isValidStartAngle(double degrees) {
        return degrees >= 0.0 && degrees < 360.0;
    }

    /** Every bracket closes within its own text, so a letter stands for one connected piece of the path. */
    private static boolean isValidText(String text) {
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char symbol = text.charAt(i);
            if (symbol == '[') depth++;
            else if (symbol == ']' && --depth < 0) return false;
            else if (symbol != ']' && symbol != '+' && symbol != '-' && !isLetter(symbol)) return false;
        }
        return depth == 0;
    }

    private static boolean isLetter(char symbol) {
        return symbol >= 'A' && symbol <= 'Z' || symbol >= 'a' && symbol <= 'z';
    }

    private static Map<Character, String> productions(String rules) {
        Map<Character, String> productions = new HashMap<>();
        if (!rules.isEmpty()) {
            for (String rule : rules.split(",", -1)) productions.put(rule.charAt(0), rule.substring(2));
        }
        return productions;
    }

    /** Whether a system of valid texts draws a line and stays within the steps, without building its figure. */
    public static boolean isValidLength(String axiom, String rules, int generations) {
        return lines(axiom, rules, generations) > 0
                && count(axiom, productions(rules), generations, "FGf") <= MAX_STEPS;
    }

    /** Drawn lines of a valid system, without building its figure. */
    public static int lines(String axiom, String rules, int generations) {
        return (int) count(axiom, productions(rules), generations, "FG");
    }

    /** How many of the counted symbols the text has after all replacements, or a number above the limit. */
    private static long count(String axiom, Map<Character, String> productions, int generations, String counted) {
        long[] counts = new long[128];
        for (int i = 0; i < counted.length(); i++) counts[counted.charAt(i)] = 1;
        for (int generation = 0; generation < generations; generation++) {
            long[] next = counts.clone();
            for (var production : productions.entrySet()) {
                next[production.getKey()] = sum(production.getValue(), counts);
            }
            counts = next;
        }
        return sum(axiom, counts);
    }

    private static long sum(String text, long[] counts) {
        long sum = 0;
        for (int i = 0; i < text.length(); i++) sum = Math.min(sum + counts[text.charAt(i)], MAX_STEPS + 1L);
        return sum;
    }

    /** Cosine and sine of an exact decimal angle: exact for multiples of a right angle, and equal on diagonals. */
    private static Direction direction(BigDecimal degrees) {
        BigDecimal angle = degrees.remainder(FULL_TURN);
        if (angle.signum() < 0) angle = angle.add(FULL_TURN);
        int quarter = angle.divideToIntegralValue(RIGHT_ANGLE).intValue();
        BigDecimal rest = angle.subtract(RIGHT_ANGLE.multiply(BigDecimal.valueOf(quarter)));
        int diagonal = rest.compareTo(HALF_RIGHT_ANGLE);
        Precise radians = Precise.of(diagonal > 0 ? RIGHT_ANGLE.subtract(rest) : rest).times(Precise.RADIAN);
        Precise cos = series(Precise.ONE, radians, 0);
        Precise sin = diagonal == 0 ? cos : series(radians, radians, 1);
        if (diagonal > 0) {
            Precise other = cos;
            cos = sin;
            sin = other;
        }
        return switch (quarter) {
            case 0 -> new Direction(cos, sin);
            case 1 -> new Direction(sin.negated(), cos);
            case 2 -> new Direction(cos.negated(), sin.negated());
            default -> new Direction(sin, cos.negated());
        };
    }

    /** The Taylor series of the cosine from power 0, or of the sine from power 1, up to π/4. */
    private static Precise series(Precise first, Precise radians, int power) {
        Precise square = radians.times(radians).negated();
        Precise term = first, sum = first;
        for (int i = power; i < 28; i += 2) {
            term = term.times(square).dividedBy((i + 1) * (i + 2));
            sum = sum.plus(term);
        }
        return sum;
    }

    /** Builds every needed node once. */
    private static final class Builder {
        /** Longer outlines are simplified, so that arcs do not keep every step. */
        private static final int MAX_CORNERS = 32;
        private static final Part NOTHING = new Part(new Node(0, 0, 0, 0, new Child[0]),
                Precise.ZERO, Precise.ZERO, BigDecimal.ZERO, new Outline(new double[0][], 0), List.of());
        private static final Part MOVE = step(NOTHING.node());
        private static final Part DRAWN = step(LINE);

        private final Map<Character, String> productions;
        private final BigDecimal turnAngle;
        private final Map<Key, Part> parts = new HashMap<>();

        Builder(Map<Character, String> productions, BigDecimal turnAngle) {
            this.productions = productions;
            this.turnAngle = turnAngle;
        }

        private static Part step(Node node) {
            return new Part(node, Precise.ONE, Precise.ZERO, BigDecimal.ZERO,
                    new Outline(new double[][] {{0, 0}, {1, 0}}, 0), List.of());
        }

        private Part part(char symbol, int generations) {
            String production = generations == 0 ? null : productions.get(symbol);
            if (production == null) {
                return switch (symbol) {
                    case 'F', 'G' -> DRAWN;
                    case 'f' -> MOVE;
                    default -> NOTHING;
                };
            }
            var key = new Key(symbol, generations);
            Part known = parts.get(key);
            if (known == null) {
                known = sequence(production, generations - 1);
                parts.put(key, known);
            }
            return known;
        }

        /** The path of a text whose letters have the given number of replacements left. */
        Part sequence(String text, int generations) {
            var children = new ArrayList<Child>();
            var pieces = new ArrayList<Piece>();
            var points = new ArrayList<double[]>();
            var open = new ArrayDeque<State>();
            var turtle = new State(Precise.ZERO, Precise.ZERO, BigDecimal.ZERO);
            BigDecimal heading = turtle.heading;
            Direction direction = direction(heading);
            int lines = 0;
            double error = 0;
            for (int i = 0; i < text.length(); i++) {
                char symbol = text.charAt(i);
                switch (symbol) {
                    case '+' -> turtle = new State(turtle.x, turtle.y, turned(turtle.heading, turnAngle));
                    case '-' -> turtle = new State(turtle.x, turtle.y, turned(turtle.heading, turnAngle.negate()));
                    case '[' -> open.push(turtle);
                    case ']' -> turtle = open.pop();
                    default -> {
                        Part part = part(symbol, generations);
                        // Parts without a step only turn.
                        if (part.outline().corners().length > 0) {
                            if (!turtle.heading.equals(heading)) {
                                heading = turtle.heading;
                                direction = direction(heading);
                            }
                            var piece = new Piece(part, turtle.x.high(), turtle.y.high(),
                                    direction.cos().high(), direction.sin().high());
                            pieces.add(piece);
                            addCorners(piece, points);
                            error = Math.max(error, part.outline().error());
                            if (part.node().lines() > 0) {
                                children.add(child(piece, lines));
                                lines += part.node().lines();
                            }
                            turtle = new State(moved(turtle.x, direction.cos(), part.endX(),
                                            direction.sin().negated(), part.endY()),
                                    moved(turtle.y, direction.sin(), part.endX(), direction.cos(), part.endY()),
                                    turtle.heading);
                        }
                        turtle = new State(turtle.x, turtle.y, turned(turtle.heading, part.turn()));
                    }
                }
            }
            Outline outline = simplified(hull(points), error);
            return new Part(node(lines, outline, children), turtle.x, turtle.y, turtle.heading, outline,
                    outline.error() > 0 ? List.copyOf(pieces) : List.of());
        }

        private static Precise moved(Precise from, Precise a, Precise x, Precise b, Precise y) {
            return from.plus(a.times(x).plus(b.times(y)));
        }

        private static void addCorners(Piece piece, List<double[]> points) {
            for (double[] corner : piece.part().outline().corners()) {
                points.add(new double[] {piece.x() + (piece.cos() * corner[0] - piece.sin() * corner[1]),
                        piece.y() + (piece.sin() * corner[0] + piece.cos() * corner[1])});
            }
        }

        /** Skips nodes with a single child, so that a path never has more nodes than twice its lines. */
        private static Child child(Piece piece, int firstLine) {
            Node node = piece.part().node();
            double x = piece.x(), y = piece.y(), cos = piece.cos(), sin = piece.sin();
            if (node.children() == null || node.children().length > 1) {
                return new Child(node, x, y, cos, sin, firstLine);
            }
            Child only = node.children()[0];
            return new Child(only.node(), x + (cos * only.x() - sin * only.y()), y + (sin * only.x() + cos * only.y()),
                    cos * only.cos() - sin * only.sin(), sin * only.cos() + cos * only.sin(), firstLine);
        }

        private static BigDecimal turned(BigDecimal heading, BigDecimal turn) {
            return heading.add(turn).remainder(FULL_TURN);
        }

        /**
         * The center of the bounding box always lies within the convex hull, and so within the
         * circle of every parent. A node drawn as that point cannot be missed by skipping a parent.
         */
        private static Node node(int lines, Outline outline, List<Child> children) {
            if (lines == 0) return NOTHING.node();
            double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
            for (double[] corner : outline.corners()) {
                minX = Math.min(minX, corner[0]);
                maxX = Math.max(maxX, corner[0]);
                minY = Math.min(minY, corner[1]);
                maxY = Math.max(maxY, corner[1]);
            }
            double x = (minX + maxX) / 2, y = (minY + maxY) / 2, radius = 0;
            for (double[] corner : outline.corners()) {
                radius = Math.max(radius, Math.hypot(corner[0] - x, corner[1] - y));
            }
            return new Node(lines, x, y, radius + outline.error(), children.toArray(Child[]::new));
        }

        /** Corners of the convex hull, by Andrew's monotone chain. */
        private static double[][] hull(List<double[]> points) {
            if (points.size() < 3) return points.toArray(double[][]::new);
            points.sort((a, b) -> a[0] != b[0] ? Double.compare(a[0], b[0]) : Double.compare(a[1], b[1]));
            double[][] hull = new double[2 * points.size()][];
            int size = 0;
            for (int pass = 0, lower = 0; pass < 2; pass++, lower = size - 1) {
                for (int i = 0; i < points.size(); i++) {
                    double[] point = points.get(pass == 0 ? i : points.size() - 1 - i);
                    while (size >= lower + 2 && cross(hull[size - 2], hull[size - 1], point) <= 0) size--;
                    if (size == 0 || hull[size - 1][0] != point[0] || hull[size - 1][1] != point[1]) {
                        hull[size++] = point;
                    }
                }
            }
            // The chain ends where it began.
            return Arrays.copyOf(hull, Math.max(1, size - 1));
        }

        private static double cross(double[] a, double[] b, double[] c) {
            return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
        }

        /**
         * From a point to a segment. The tip of a narrow hull can lie far beyond the end of the
         * segment but close to the line through it.
         */
        private static double distance(double[] point, double[] from, double[] to) {
            double x = to[0] - from[0], y = to[1] - from[1];
            double along = ((point[0] - from[0]) * x + (point[1] - from[1]) * y) / (x * x + y * y);
            double nearest = Math.clamp(along, 0.0, 1.0);
            return Math.hypot(point[0] - (from[0] + nearest * x), point[1] - (from[1] + nearest * y));
        }

        /**
         * Drops corners until few enough remain. Every pass takes up to a quarter of them, never two
         * neighbors, and of those the closest to the segment between their neighbors. The rest are
         * still points of the path, and the error adds up the largest distance of every pass.
         */
        private static Outline simplified(double[][] corners, double error) {
            while (corners.length > MAX_CORNERS) {
                int count = corners.length;
                double[] distances = new double[count / 2];
                for (int i = 0; i < distances.length; i++) {
                    double[] before = corners[2 * i], after = corners[(2 * i + 2) % count];
                    distances[i] = distance(corners[2 * i + 1], before, after);
                }
                double[] sorted = distances.clone();
                Arrays.sort(sorted);
                int dropped = Math.min(count - MAX_CORNERS, (count + 3) / 4);
                double limit = sorted[dropped - 1];
                var kept = new ArrayList<double[]>(count);
                for (int i = 0; i < count; i++) {
                    if (i % 2 == 1 && dropped > 0 && distances[i / 2] <= limit) dropped--;
                    else kept.add(corners[i]);
                }
                corners = kept.toArray(double[][]::new);
                error += limit;
            }
            return new Outline(corners, error);
        }
    }

    /** Drawn lines of the whole figure. */
    public int lines() {
        return root.lines();
    }

    /** The line around a single coordinate, in a pixel of the default size. */
    @Override
    public FractalSample calculate(double real, double imaginary, int maxIterations) {
        return calculateArea(real - DEFAULT_PIXEL / 2, real + DEFAULT_PIXEL / 2,
                imaginary - DEFAULT_PIXEL / 2, imaginary + DEFAULT_PIXEL / 2,
                DEFAULT_PIXEL, DEFAULT_PIXEL, maxIterations);
    }

    /** The generations belong to this formula, so {@code maxIterations} is only validated. */
    @Override
    public FractalSample calculateArea(double left, double right, double bottom, double top,
                                       double pixelWidth, double pixelHeight, int maxIterations) {
        if (!Double.isFinite(left) || !Double.isFinite(right) || !Double.isFinite(bottom) || !Double.isFinite(top)
                || left > right || bottom > top || maxIterations <= 0
                || !(pixelWidth > 0.0 && pixelWidth < Double.POSITIVE_INFINITY)
                || !(pixelHeight > 0.0 && pixelHeight < Double.POSITIVE_INFINITY)) {
            throw new IllegalArgumentException("L-system requires a finite area and a positive step limit");
        }
        int line = firstLine(left, right, bottom, top, pixelWidth, pixelHeight);
        return line < 0 ? new FractalSample(1, false, 0.0, 0.0)
                : new FractalSample(1, true, 0.0, 0.0, 2.0, Double.NaN, new Place(line / (double) root.lines()));
    }

    /**
     * The index of the first line in a pixel, or −1. The left and bottom edges belong to the pixel.
     * Every pixel of a grid must draw the same nodes as points, so that decision uses the
     * nominal size and not the rounded edges.
     */
    int firstLine(double left, double right, double bottom, double top, double pixelWidth, double pixelHeight) {
        return firstLine(pixel(left, right, bottom, top, pixelWidth, pixelHeight), root, 0, 0, startCos, startSin, unit * ROUNDING);
    }

    private Pixel pixel(double left, double right, double bottom, double top, double pixelWidth, double pixelHeight) {
        // Scaling the edges instead of the figure keeps the positions of right-angled paths whole numbers.
        return new Pixel(left * unit + centerX, right * unit + centerX,
                bottom * unit + centerY, top * unit + centerY,
                NODE_PIXELS * Math.min(pixelWidth, pixelHeight) * unit);
    }

    /** Whether the circle of a node with this center touches the pixel, with room for rounding. */
    private static boolean reaches(Node node, double centerX, double centerY, Pixel pixel, double rounding) {
        double distanceX = Math.max(0, Math.max(pixel.left - centerX, centerX - pixel.right));
        double distanceY = Math.max(0, Math.max(pixel.bottom - centerY, centerY - pixel.top));
        double reach = node.radius + rounding;
        return distanceX * distanceX + distanceY * distanceY <= reach * reach;
    }

    private static int firstLine(Pixel pixel, Node node, double x, double y, double cos, double sin,
                                 double rounding) {
        double centerX = x + (cos * node.centerX - sin * node.centerY);
        double centerY = y + (sin * node.centerX + cos * node.centerY);
        if (2 * node.radius <= pixel.smallestNode) {
            return centerX >= pixel.left && centerX < pixel.right
                    && centerY >= pixel.bottom && centerY < pixel.top ? 0 : -1;
        }
        if (!reaches(node, centerX, centerY, pixel, rounding)) return -1;
        if (node.children == null) return crosses(pixel, x, y, cos, sin) ? 0 : -1;
        for (Child child : node.children) {
            int line = firstLine(pixel, child.node,
                    x + (cos * child.x - sin * child.y), y + (sin * child.x + cos * child.y),
                    cos * child.cos - sin * child.sin, sin * child.cos + cos * child.sin, rounding);
            if (line >= 0) return child.firstLine + line;
        }
        return -1;
    }

    /**
     * Whether a line of length one from (x, y) crosses the pixel. Pixels on both sides of a corner
     * compute the same value there, so they agree on which side of it the line passes.
     */
    private static boolean crosses(Pixel pixel, double x, double y, double cos, double sin) {
        double endX = x + cos, endY = y + sin;
        if (Math.max(x, endX) < pixel.left || Math.min(x, endX) >= pixel.right
                || Math.max(y, endY) < pixel.bottom || Math.min(y, endY) >= pixel.top) return false;
        if (cos == 0.0 || sin == 0.0) return true;
        double right = ((sin > 0 ? pixel.right : pixel.left) - x) * sin
                - ((cos > 0 ? pixel.bottom : pixel.top) - y) * cos;
        double left = ((sin > 0 ? pixel.left : pixel.right) - x) * sin
                - ((cos > 0 ? pixel.top : pixel.bottom) - y) * cos;
        return right > 0 && left < 0;
    }
}
