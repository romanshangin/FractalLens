package com.shangin.fractal.formula;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LSystemFormulaTest {
    private static final String TAIL = "TTTTTTTTTTTTTT" + "TTTTTTTTTTTTTT" + "TTTTTTTTTTTTTT" + "TTTTTTTTTTTTTT"
            + "TTTTTTTTTTTTTT" + "TTTTTTTTTTTTTT" + "TTTTTTTTTTTTTT" + "TTTTTTTTTTTTTT" + "TTTTTTTTTTTTTT"
            + "TTTTTTTTTTTTTT";
    private static final String BRANCHES = "[X][X][X][X][X][X][X][X]" + "[X][X][X][X][X][X][X][X]"
            + "[X][X][X][X][X][X][X][X]";
    private static final String TWIGS = "[W][W][W][W][W][W][W][W]" + "[W][W][W][W][W][W][W][W]"
            + "[W][W][W][W][W][W][W][W]" + "[W][W][W][W][W][W][W]";
    private static final String PLANT = "X=F+[[X]-X]-F[-FX]+X,F=FF";

    /** Lines of the figure as {x, y, endX, endY}, drawn by expanding the whole text. */
    private static List<double[]> draw(String axiom, String rules, int generations, double turn, double start) {
        String text = axiom;
        for (int i = 0; i < generations; i++) {
            var next = new StringBuilder();
            for (char symbol : text.toCharArray()) {
                String replacement = String.valueOf(symbol);
                for (String rule : rules.split(",")) {
                    if (rule.startsWith(symbol + "=")) replacement = rule.substring(2);
                }
                next.append(replacement);
            }
            text = next.toString();
        }
        var lines = new ArrayList<double[]>();
        var open = new ArrayDeque<double[]>();
        double x = 0, y = 0, heading = start;
        double minX = 0, maxX = 0, minY = 0, maxY = 0;
        for (char symbol : text.toCharArray()) {
            switch (symbol) {
                case '+' -> heading += turn;
                case '-' -> heading -= turn;
                case '[' -> open.push(new double[] {x, y, heading});
                case ']' -> {
                    double[] state = open.pop();
                    x = state[0];
                    y = state[1];
                    heading = state[2];
                }
                case 'F', 'G', 'f' -> {
                    double endX = x + Math.cos(Math.toRadians(heading)), endY = y + Math.sin(Math.toRadians(heading));
                    if (symbol != 'f') lines.add(new double[] {x, y, endX, endY});
                    x = endX;
                    y = endY;
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
                default -> { }
            }
        }
        double scale = 2 / Math.max(maxX - minX, maxY - minY), centerX = (minX + maxX) / 2, centerY = (minY + maxY) / 2;
        for (double[] line : lines) {
            for (int i = 0; i < 4; i++) line[i] = (line[i] - (i % 2 == 0 ? centerX : centerY)) * scale;
        }
        return lines;
    }

    /** Whether a line meets a closed box, by clipping it. */
    private static boolean meets(double[] line, double left, double right, double bottom, double top) {
        double from = 0, to = 1;
        double[][] sides = {{line[0], line[2] - line[0], left, right}, {line[1], line[3] - line[1], bottom, top}};
        for (double[] side : sides) {
            if (side[1] == 0) {
                if (side[0] < side[2] || side[0] > side[3]) return false;
                continue;
            }
            double first = (side[2] - side[0]) / side[1], second = (side[3] - side[0]) / side[1];
            from = Math.max(from, Math.min(first, second));
            to = Math.min(to, Math.max(first, second));
        }
        return from <= to;
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "F | F=F+G,G=F-G | 9 | 90 | 0",
            "F--F--F | F=F+F--F+F | 3 | 60 | 0",
            "X | " + PLANT + " | 4 | 25 | 65",
            "F | F=F[+F]F[-F]F | 4 | 25.7 | 90",
            "A | A=+BF-AFA-FB+,B=-AF+BFB+FA- | 4 | 90 | 0",
            "F-G-G | F=F-G+F+G-F,G=GG | 4 | 120 | 60",
            "F+F+F+F | F=F+f-FF+F+FF+Ff+FF-f+FF-F-FF-Ff-FFF,f=ffffff | 2 | 90 | 12.5",
            "X | X=F[+X][-X] | 7 | 30 | 90",
            "F | F=F | 50 | 90 | 30"})
    void everyPixelShowsTheFirstLineOfTheExpandedText(String axiom, String rules, int generations,
                                                      double turn, double start) {
        var formula = new LSystemFormula(axiom, rules, generations, turn, start);
        var lines = draw(axiom, rules, generations, turn, start);
        assertEquals(lines.size(), formula.lines());
        for (double[] view : new double[][] {{0.0123, -0.0071, 2.3}, {0.31, 0.17, 0.4}}) {
            int size = 90, colored = 0;
            double pixel = view[2] / size;
            for (int i = 0; i < size * size; i++) {
                double left = view[0] - view[2] / 2 + i % size * pixel, right = left + pixel;
                double bottom = view[1] - view[2] / 2 + i / size * pixel, top = bottom + pixel;
                int line = formula.firstLine(left, right, bottom, top, pixel, pixel);
                // Small parts of the path may be drawn up to a quarter of a pixel away.
                double margin = pixel * 0.2501;
                int certain = first(lines, left + margin, right - margin, bottom + margin, top - margin);
                int possible = first(lines, left - margin, right + margin, bottom - margin, top + margin);
                if (certain >= 0) assertTrue(line >= 0, "Missing line " + certain + " in pixel " + i);
                if (line < 0) continue;
                colored++;
                assertTrue(possible >= 0 && line >= possible, "Line " + line + " in pixel " + i);
                if (certain >= 0 && !isPoint(pixel, lines)) {
                    assertTrue(line <= certain, line + " hides " + certain + " in pixel " + i);
                }
                if (!isPoint(pixel, lines)) {
                    assertTrue(meets(lines.get(line), left - margin, right + margin, bottom - margin, top + margin),
                            "Line " + line + " is not in pixel " + i);
                }
            }
            if (view[2] > 2) assertTrue(colored > size / 2, "Colored pixels: " + colored);
        }
    }

    /** Whether a node of several lines can be as small as a point, which then has the first line's index. */
    private static boolean isPoint(double pixel, List<double[]> lines) {
        double[] line = lines.getFirst();
        return Math.hypot(line[2] - line[0], line[3] - line[1]) <= pixel / 4;
    }

    private static int first(List<double[]> lines, double left, double right, double bottom, double top) {
        for (int i = 0; i < lines.size(); i++) if (meets(lines.get(i), left, right, bottom, top)) return i;
        return -1;
    }

    /** A line on an edge or through corners belongs to exactly one side and has no gaps. */
    @Test
    void linesOnPixelEdgesAndCornersStayOnePixelWide() {
        double pixel = 1.0 / 64;
        var horizontal = new LSystemFormula("FF", "", 0, 90, 0);
        var vertical = new LSystemFormula("FF", "", 0, 90, 90);
        var diagonal = new LSystemFormula("FF", "", 0, 90, 45);
        for (int across = -63; across < 63; across++) {
            int rows = 0, columns = 0, steps = 0;
            for (int along = -8; along < 8; along++) {
                if (horizontal.firstLine(across * pixel, (across + 1) * pixel, along * pixel, (along + 1) * pixel,
                        pixel, pixel) >= 0) rows++;
                if (vertical.firstLine(along * pixel, (along + 1) * pixel, across * pixel, (across + 1) * pixel,
                        pixel, pixel) >= 0) columns++;
                if (diagonal.firstLine(across * pixel, (across + 1) * pixel, (across + along) * pixel,
                        (across + along + 1) * pixel, pixel, pixel) >= 0) steps++;
            }
            assertEquals(1, rows, "Column " + across);
            assertEquals(1, columns, "Row " + across);
            assertEquals(1, steps, "Diagonal " + across);
        }
    }

    @Test
    void slantedLinesHaveNoGapsAtAnyZoom() {
        for (double angle : new double[] {1e-9, 0.3, 17, 44.9, 45, 45.1}) {
            var formula = new LSystemFormula("F", "F=FF", 12, 90, angle);
            double slope = Math.tan(Math.toRadians(angle));
            for (double pixel : new double[] {0.01, 1e-4, 1e-9, 0x1p16 * 0x1p-52}) {
                for (int column = -40; column < 40; column++) {
                    double left = column * pixel;
                    int row = (int) Math.floor((left + pixel / 2) * slope / pixel);
                    boolean found = false;
                    for (int y = row - 2; y <= row + 2; y++) {
                        found |= formula.firstLine(left, (column + 1) * pixel, y * pixel, (y + 1) * pixel,
                                pixel, pixel) >= 0;
                    }
                    assertTrue(found, angle + " degrees, pixel " + pixel + ", column " + column);
                }
            }
        }
    }

    @Test
    void theFigureFillsTheSquareWhateverItsLength() {
        for (int generations : new int[] {0, 1, 5, 20}) {
            var dragon = new LSystemFormula("F", "F=F+G,G=F-G", generations, 90, 0);
            assertEquals(1 << generations, dragon.lines());
            double big = 10;
            assertTrue(dragon.firstLine(-1.001, -0.999, -big, big, 0.002, 0.002) >= 0
                    || dragon.firstLine(-big, big, -1.001, -0.999, 0.002, 0.002) >= 0);
            assertTrue(dragon.firstLine(0.999, 1.001, -big, big, 0.002, 0.002) >= 0
                    || dragon.firstLine(-big, big, 0.999, 1.001, 0.002, 0.002) >= 0);
            for (double[] beyond : new double[][] {{-big, -1.001, -big, big}, {1.001, big, -big, big},
                    {-big, big, -big, -1.001}, {-big, big, 1.001, big}}) {
                assertEquals(-1, dragon.firstLine(beyond[0], beyond[1], beyond[2], beyond[3], 0.002, 0.002));
            }
        }
    }

    /** Almost every step of an arc is a corner of its hull, so building it must not keep them all. */
    @Test
    void memoryForAnArcDoesNotGrowWithItsLength() throws Exception {
        buildArcBytes(20);
        long shorter = buildArcBytes(12), longer = buildArcBytes(20);
        assertTrue(longer < 4 * shorter, "A path 256 times longer took " + longer + " bytes instead of " + shorter);
    }

    private static long buildArcBytes(int generations) throws Exception {
        long before = allocatedBytes();
        new LSystemFormula("F", "F=F+F", generations, 1e-4, 0);
        return allocatedBytes() - before;
    }

    private static long allocatedBytes() throws Exception {
        return (long) java.lang.management.ManagementFactory.getPlatformMBeanServer().invoke(
                new javax.management.ObjectName("java.lang:type=Threading"), "getThreadAllocatedBytes",
                new Object[] {Thread.currentThread().threadId()}, new String[] {"long"});
    }

    @Test
    void longArcsKeepTheirExactBounds() {
        for (int generations : new int[] {12, 16, 20}) {
            int steps = 1 << generations;
            var arc = new LSystemFormula("F", "F=F+F", generations, 1e-4, 0);
            assertEquals(steps, arc.lines());
            // The chord of n steps that turn by a has the length sin(na/2)/sin(a/2); all of it heads to the right.
            double turn = Math.toRadians(1e-4);
            double radius = 0.5 / Math.sin(turn / 2);
            double startX = -radius * Math.sin(turn / 2), startY = radius * Math.cos(turn / 2);
            double maxX = 0, maxY = 0;
            var points = new double[steps + 1][];
            for (int i = 0; i <= steps; i++) {
                points[i] = new double[] {radius * Math.sin((i - 0.5) * turn) - startX,
                        startY - radius * Math.cos((i - 0.5) * turn)};
                maxX = Math.max(maxX, points[i][0]);
                maxY = Math.max(maxY, points[i][1]);
            }
            double scale = 2 / Math.max(maxX, maxY), pixel = 1e-4;
            for (int i = 0; i <= steps; i += steps / 64) {
                double x = (points[i][0] - maxX / 2) * scale, y = (points[i][1] - maxY / 2) * scale;
                assertTrue(arc.firstLine(x - pixel, x + pixel, y - pixel, y + pixel, pixel, pixel) >= 0,
                        generations + " generations, step " + i);
            }
        }
    }

    /** The tip of a narrow hull lies beyond its neighboring corners, not beside them. */
    @ParameterizedTest
    @CsvSource({"FF, 'F=X-F,X=FFF', 9, 0.01", "FF--, 'F=F-XFFXF,X=FF[]', 5, 0.01"})
    void narrowFiguresKeepEveryLineAndTheirExactBounds(String axiom, String rules, int generations, double turn) {
        var formula = new LSystemFormula(axiom, rules, generations, turn, 0);
        var lines = draw(axiom, rules, generations, turn, 0);
        assertEquals(lines.size(), formula.lines());
        double pixel = 1e-3 * Math.hypot(lines.getFirst()[2] - lines.getFirst()[0],
                lines.getFirst()[3] - lines.getFirst()[1]);
        for (int i = 0; i < lines.size(); i++) {
            double[] line = lines.get(i);
            for (double along : new double[] {0.001, 0.5, 0.999}) {
                double x = line[0] + along * (line[2] - line[0]), y = line[1] + along * (line[3] - line[1]);
                assertTrue(formula.firstLine(x - pixel / 2, x + pixel / 2, y - pixel / 2, y + pixel / 2,
                        pixel, pixel) >= 0, "Line " + i + " at " + along);
            }
        }
    }

    @Test
    void linesAreCountedWithoutBuildingTheFigure() {
        for (String[] system : new String[][] {{"F", "F=F+G,G=F-G"}, {"X", PLANT}, {"FfG", "F=Ff,f=fF"}}) {
            for (int generations : new int[] {1, 2, 7}) {
                assertEquals(new LSystemFormula(system[0], system[1], generations, 25, 0).lines(),
                        LSystemFormula.lines(system[0], system[1], generations));
            }
        }
    }

    /** Turns add up as decimals, so even 2^50 of them leave the exact heading. */
    @Test
    void longTurnsStayExact() {
        BigDecimal turned = new BigDecimal(BigInteger.TWO.pow(50).subtract(BigInteger.ONE))
                .multiply(new BigDecimal("25.7")).remainder(BigDecimal.valueOf(360));
        double angle = turned.doubleValue();
        boolean left = angle <= 180;
        var turns = new LSystemFormula("F[AF]F", "A=A+A", 50, 25.7, 0);
        var direct = new LSystemFormula(left ? "F[+F]F" : "F[-F]F", "", 0, left ? angle : 360 - angle, 0);
        int lines = 0;
        for (int i = 0; i < 200 * 200; i++) {
            double x = -1 + i % 200 * 0.01, y = -1 + i / 200 * 0.01;
            int line = direct.firstLine(x, x + 0.01, y, y + 0.01, 0.01, 0.01);
            assertEquals(line, turns.firstLine(x, x + 0.01, y, y + 0.01, 0.01, 0.01), "Pixel " + i);
            if (line >= 0) lines++;
        }
        assertTrue(lines > 200, "Pixels: " + lines);
    }

    @Test
    void colorsFollowThePathFromItsStartToItsEnd() {
        var line = new LSystemFormula("F", "F=FF", 10, 90, 0);
        double previous = 59;
        for (int i = 0; i < 100; i++) {
            var sample = line.calculate(-0.99 + i * 0.02, 0, 300);
            assertTrue(sample.escaped());
            assertTrue(sample.smoothIterations() > previous && sample.smoothIterations() < 130);
            previous = sample.smoothIterations();
            // The iteration limit of the caller does not change the sample.
            assertEquals(sample, line.calculate(-0.99 + i * 0.02, 0, 1));
        }
        assertEquals(60 + 70 * 512 / 1024.0, line.calculate(0.001, 0, 1).smoothIterations(), 0.2);
        for (double[] empty : new double[][] {{0, 0.5}, {-1e300, 0}, {0, 1e300}}) {
            assertFalse(line.calculate(empty[0], empty[1], 300).escaped());
        }
    }

    @Test
    void rejectsInvalidTexts() {
        for (String axiom : List.of("", "F F", "F1", "[F", "F]", "]F[", "F=F", "F,F", "Ф", "F\n",
                "F".repeat(LSystemFormula.MAX_AXIOM_LENGTH + 1))) {
            assertFalse(LSystemFormula.isValidAxiom(axiom), axiom);
            assertThrows(IllegalArgumentException.class, () -> new LSystemFormula(axiom, "", 1, 90, 0), axiom);
        }
        for (String rules : List.of("F", "=F", "+=F", "F=F,", ",F=F", "F=F,F=G", "FF=F", "F=[F", "F=F]", "F==F",
                "F=F;G=F", "F=" + "F".repeat(LSystemFormula.MAX_RULES_LENGTH - 1))) {
            assertFalse(LSystemFormula.isValidRules(rules), rules);
            assertThrows(IllegalArgumentException.class, () -> new LSystemFormula("F", rules, 1, 90, 0), rules);
        }
        for (String rules : List.of("", "X=", "z=Z,Z=z", "F=[+F][-F]")) {
            assertTrue(LSystemFormula.isValidRules(rules), rules);
        }
    }

    @Test
    void rejectsInvalidNumbersAndPathsBeyondTheLimits() {
        for (int generations : new int[] {-1, 51}) {
            assertThrows(IllegalArgumentException.class, () -> new LSystemFormula("F", "", generations, 90, 0));
        }
        for (double angle : new double[] {-1, 0, 180.1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> new LSystemFormula("F", "", 1, angle, 0));
        }
        for (double angle : new double[] {-1, 360, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> new LSystemFormula("F", "", 1, 90, angle));
        }
        // No lines at all, or only after the last replacement.
        assertThrows(IllegalArgumentException.class, () -> new LSystemFormula("X", "X=F", 0, 90, 0));
        assertEquals(1, new LSystemFormula("X", "X=F", 1, 90, 0).lines());
        assertThrows(IllegalArgumentException.class, () -> new LSystemFormula("f+f", "", 0, 90, 0));
        // Moves count as steps too, and no expansion is ever built.
        assertEquals(1 << 20, new LSystemFormula("F", "F=FF", 20, 90, 0).lines());
        for (String rules : List.of("F=FF", "F=Ff,f=ff", "F=" + "F".repeat(400))) {
            assertThrows(IllegalArgumentException.class, () -> new LSystemFormula("F", rules, 50, 90, 0), rules);
        }
        // The same four lines again and again.
        assertEquals(64, new LSystemFormula("F", "F=F+F", 6, 90, 0).lines());
        assertThrows(IllegalArgumentException.class, () -> new LSystemFormula("F", "F=F+F", 20, 90, 0));
    }

    /** Neither a low average density, as with a long tail, nor few lines in one place are enough. */
    @ParameterizedTest
    @CsvSource({
            // A unit square drawn 2^18 times, with one tail of 140 lines.
            "F[+S], 'F=F+F,S=" + TAIL + ",T=G', 20",
            // 2^15 unit squares, where every level of eight copies has its own tail.
            "A, 'A=BBBBBBBB[+G],B=CCCCCCCC[+G],C=DDDDDDDD[+G],D=EEEEEEEE[+G],E=HHHHHHHH[+G],H=F+F+F+F+,G=GG', 11",
            // Deep nesting, where the nodes above the lines are most of the work.
            "U, 'F=G,G=C,C=D,D=E,E=FG,X=GX,W=" + BRANCHES + ",U=" + TWIGS + "', 48"})
    void rejectsPathsThatNeedTooMuchWorkInOnePlace(String axiom, String rules, int generations) {
        assertTrue(LSystemFormula.isValidLength(axiom, rules, generations));
        var error = assertThrows(IllegalArgumentException.class,
                () -> new LSystemFormula(axiom, rules, generations, 90, 0));
        assertEquals("L-system path draws too many lines in one place", error.getMessage());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "F | F=F+G,G=F-G | 20 | 90",
            "F--F--F | F=F+F--F+F | 9 | 60",
            "X | " + PLANT + " | 8 | 25",
            "F | F=FF+[+F-F-F]-[-F+F+F] | 5 | 22.5",
            "X | X=F[+X][-X] | 12 | 30",
            "A | A=+BF-AFA-FB+,B=-AF+BFB+FA- | 10 | 90"})
    void usualSystemsAreNotTooCrowded(String axiom, String rules, int generations, double turn) {
        assertTrue(new LSystemFormula(axiom, rules, generations, turn, 0).lines() > 4000);
    }

    /** The limit is checked on a few squares only, but it holds for every pixel. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "F | F=F+G,G=F-G | 20 | 90",
            "F | F=FF+[+F-F-F]-[-F+F+F] | 5 | 22.5",
            "X | X=F[+X][-X] | 14 | 30",
            "fF-- | F=[F+-Ff] | 14 | 137.5",
            "F+ | F=-F-F+ | 14 | 90",
            "F | F=F+F | 18 | 0.1"})
    void noPixelExaminesMoreNodesThanTheLimit(String axiom, String rules, int generations, double turn) {
        var formula = new LSystemFormula(axiom, rules, generations, turn, 0);
        var random = new java.util.Random(7);
        double centerX = 0, centerY = 0;
        for (double size = 4; size > 1e-7; size /= 2) {
            int most = -1;
            double nextX = 0, nextY = 0;
            // Follows the place with the most work from large pixels to small ones, also around the figure.
            for (int i = 0; i < 40; i++) {
                double x = centerX + (random.nextDouble() - 0.5) * size * 1.5;
                double y = centerY + (random.nextDouble() - 0.5) * size * 1.5;
                int nodes = formula.examinedNodes(x - size / 2, x + size / 2, y - size / 2, y + size / 2, size, size);
                assertTrue(nodes <= LSystemFormula.MAX_EXAMINED_NODES, "Pixel of " + size + " at " + x + ", " + y);
                if (nodes > most) {
                    most = nodes;
                    nextX = x;
                    nextY = y;
                }
            }
            centerX = nextX;
            centerY = nextY;
        }
    }

    @Test
    void rejectsInvalidAreasAndAcceptsExtremeOnes() {
        var formula = new LSystemFormula("F", "F=F+G,G=F-G", 10, 90, 0);
        for (double size : new double[] {-1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> formula.calculateArea(0, size, 0, 1, 1, 1, 1));
            assertThrows(IllegalArgumentException.class, () -> formula.calculateArea(0, 1, 0, size, 1, 1, 1));
            assertThrows(IllegalArgumentException.class, () -> formula.calculateArea(0, 1, 0, 1, size, 1, 1));
            assertThrows(IllegalArgumentException.class, () -> formula.calculateArea(0, 1, 0, 1, 1, size, 1));
        }
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(Double.NaN, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(0, 0, 0));
        double huge = Double.MAX_VALUE;
        assertEquals(0, formula.firstLine(-huge, huge, -huge, huge, huge, huge));
        assertEquals(-1, formula.firstLine(1e300, huge, -huge, huge, huge, huge));
        assertTrue(formula.firstLine(0, 1e-300, 0, 1e-300, 1e-300, 1e-300) >= -1);
    }
}
