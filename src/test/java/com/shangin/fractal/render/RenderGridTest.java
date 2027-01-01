package com.shangin.fractal.render;

import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class RenderGridTest {

    @Test
    void centeredGridShouldHaveExactConjugateRows() {
        RenderGrid grid = RenderGrid.from(
                new Viewport(-0.75, 0.0, 2.4),
                17,
                9
        );

        assertTrue(grid.isConjugateSymmetric(9));

        RenderGrid fullHdGrid = RenderGrid.from(
                new Viewport(-0.75, 0.0, 2.4),
                1920,
                1080
        );

        assertTrue(fullHdGrid.isConjugateSymmetric(1080));
    }

    @Test
    void verticallyShiftedGridShouldNotHaveConjugateRows() {
        RenderGrid grid = RenderGrid.from(
                new Viewport(-0.75, 0.1, 2.4),
                17,
                9
        );

        assertFalse(grid.isConjugateSymmetric(9));
    }

    @Test
    void identicalViewportsShouldHaveZeroShift() {
        Viewport viewport =
                FractalPreset.MANDELBROT
                        .defaultViewport();

        Optional<PixelShift> result =
                PixelShiftCalculator.calculate(
                        viewport,
                        viewport,
                        1000,
                        700
                );

        assertTrue(result.isPresent());

        assertEquals(
                new PixelShift(0, 0),
                result.get()
        );
    }

    @Test
    void shiftedRenderGridShouldPreserveExactCoordinates() {
        int width = 2000;
        int height = 1408;

        Viewport viewport =
                FractalPreset.MANDELBROT
                        .defaultViewport();

        RenderGrid sourceGrid =
                RenderGrid.from(
                        viewport,
                        width,
                        height
                );

        PixelShift shift =
                new PixelShift(
                        340,
                        424
                );

        RenderGrid targetGrid =
                sourceGrid.shifted(shift);

        assertCoordinatesMatchExactly(
                sourceGrid,
                targetGrid,
                shift,
                width,
                height
        );
    }

    @Test
    void preciseGridShouldKeepAdjacentDeepPixelsDistinct() {
        Viewport viewport = new Viewport(
                "-0.7436438870371510000000000000000000000001",
                "0.1318259042053300000000000000000000000002",
                "1e-80");

        PreciseRenderGrid grid = PreciseRenderGrid.from(viewport, 1920, 1080);

        BigDecimal first = grid.realAt(1000);
        BigDecimal next = grid.realAt(1001);
        assertTrue(first.compareTo(next) < 0);
        assertEquals(first.doubleValue(), next.doubleValue());
    }

    private static void assertCoordinatesMatchExactly(
            RenderGrid sourceGrid,
            RenderGrid targetGrid,
            PixelShift shift,
            int width,
            int height
    ) {
        int sourceXFrom =
                Math.max(
                        0,
                        -shift.dx()
                );

        int sourceXTo =
                Math.min(
                        width,
                        width - shift.dx()
                );

        int sourceYFrom =
                Math.max(
                        0,
                        -shift.dy()
                );

        int sourceYTo =
                Math.min(
                        height,
                        height - shift.dy()
                );

        assertTrue(sourceXFrom < sourceXTo);
        assertTrue(sourceYFrom < sourceYTo);

        for (int sourceX = sourceXFrom;
             sourceX < sourceXTo;
             sourceX++) {

            int targetX =
                    sourceX + shift.dx();

            double sourceReal =
                    sourceGrid.realAt(sourceX);

            double targetReal =
                    targetGrid.realAt(targetX);

            assertEquals(
                    Double.doubleToLongBits(sourceReal),
                    Double.doubleToLongBits(targetReal),
                    "Real coordinate differs at sourceX="
                            + sourceX
                            + ", targetX="
                            + targetX
            );
        }

        for (int sourceY = sourceYFrom;
             sourceY < sourceYTo;
             sourceY++) {

            int targetY =
                    sourceY + shift.dy();

            double sourceImaginary =
                    sourceGrid.imaginaryAt(sourceY);

            double targetImaginary =
                    targetGrid.imaginaryAt(targetY);

            assertEquals(
                    Double.doubleToLongBits(sourceImaginary),
                    Double.doubleToLongBits(targetImaginary),
                    "Imaginary coordinate differs at sourceY="
                            + sourceY
                            + ", targetY="
                            + targetY
            );
        }
    }

    @Test
    void preciseGridNeverUsesAViewportContextBelowItsPixelDepthBudget() {
        // Seven dimension digits exceed the viewport guard budget, so the grid must raise precision.
        Viewport viewport = new Viewport("0.1", "0", "1e-80");
        int width = 1_000_000;
        var grid = PreciseRenderGrid.from(viewport, width, 2);
        int budget = 80 + 1 + Integer.toString(width).length() + 24;

        assertTrue(viewport.mathContext().getPrecision() < budget, "Fixture must start below the grid budget");
        assertTrue(grid.mathContext().getPrecision() >= budget,
                "Grid arithmetic at pixel depth must not inherit a smaller viewport context");
    }

    @Test
    void pixelsOnTheAxesHaveExactZeroCoordinatesAtEveryFrameSize() {
        for (String scale : new String[]{"2.16e-12", "2.4", "1e-7"}) {
            for (int size = 3; size < 1300; size += 2) {
                var centered = RenderGrid.from(new Viewport("0", "0", scale), size, 601);
                assertEquals(0.0, centered.realAt(size / 2), scale + ", width " + size);
                assertTrue(centered.realAt(size / 2 - 1) < 0 && centered.realAt(size / 2 + 1) > 0);

                var tall = RenderGrid.from(new Viewport("0", "0", scale), 601, size);
                assertEquals(0.0, tall.imaginaryAt(size / 2), scale + ", height " + size);
                assertEquals(0.0, tall.shifted(new PixelShift(7, -1)).realAt(300 + 7), scale + ", height " + size);
            }
        }
    }

    @Test
    void tinyCoordinatesNextToTheAxesAreCorrectlyRounded() {
        for (String offset : new String[]{"1e-28", "1e-32", "1e-35", "1e-60", "1e-300"}) {
            for (String sign : new String[]{"", "-"}) {
                String center = sign + offset;
                double expected = Double.parseDouble(center);
                for (int size : new int[]{599, 601, 799, 801, 803, 1079, 1919}) {
                    String name = center + ", size " + size;
                    var wide = RenderGrid.from(new Viewport(center, center, "2.16e-12"), size, 601);
                    assertEquals(expected, wide.realAt(size / 2), name);
                    assertEquals(expected, wide.shifted(new PixelShift(-5, 3)).realAt(size / 2 - 5), name);
                    var tall = RenderGrid.from(new Viewport(center, center, "2.16e-12"), 801, size);
                    assertEquals(expected, tall.imaginaryAt(size / 2), name);
                    assertEquals(expected, tall.shifted(new PixelShift(-5, 3)).imaginaryAt(size / 2 + 3), name);
                }
            }
        }
    }

    @Test
    void axisLinesAwayFromTheCenterAreCorrectlyRounded() {
        // Spacing 0.004: the axes cross column 400 + 125 and row 300 + 50.
        for (String[] center : new String[][]{{"-0.5", "0.2"}, {"-0.49999999999999999999999", "0.20000000000000000000001"}}) {
            var grid = RenderGrid.from(new Viewport(center[0], center[1], "2.4"), 801, 601);
            double expected = center[0].length() == 4 ? 0.0 : 1e-23;
            assertEquals(expected, grid.realAt(525));
            assertEquals(expected, grid.imaginaryAt(350));
        }
    }

    @Test
    void axisSearchAcceptsExtremeViewports() {
        // Exponents this far apart must not be aligned digit by digit.
        assertEquals(0.0, RenderGrid.from(new Viewport("1e-1000000000", "0", "2"), 801, 601).realAt(400));
        var deep = RenderGrid.from(new Viewport("-0.75", "0.1", "1e-400"), 801, 601);
        assertEquals(-0.75, deep.realAt(400));
        assertEquals(0.1, deep.imaginaryAt(300));
    }

    @Test
    void pannedAxesKeepExactZeroCoordinatesUpToTheFrameEdge() {
        // 2.4 / 598 has no finite decimal, so every panned center is rounded.
        for (String scale : new String[]{"2.4", "2.16e-12"}) {
            var home = new Viewport("0", "0", scale);
            for (int dx = -400; dx <= 400; dx++) {
                int dy = Math.clamp(dx, -299, 299);
                var view = home.shiftedByPixels(dx / 3, dy / 3, 801, 599)
                        .shiftedByPixels(dx - dx / 3, dy - dy / 3, 801, 599);
                var grid = RenderGrid.from(view, 801, 599);
                assertEquals(0.0, grid.realAt(400 + dx), scale + ", shift " + dx);
                assertEquals(0.0, grid.imaginaryAt(299 + dy), scale + ", shift " + dy);
                var back = view.shiftedByPixels(-dx, -dy, 801, 599);
                assertEquals(0, back.center().real().signum());
                assertEquals(0, back.center().imaginary().signum());
            }
        }
    }

    @Test
    void panningThereAndBackKeepsExactOffsets() {
        // The spacing is exactly 0.004 in the first frame and has no finite decimal in the second.
        for (int height : new int[]{601, 599}) {
            for (String offset : new String[]{"1e-32", "-1e-32", "3e-30"}) {
                double expected = Double.parseDouble(offset);
                double tolerance = height == 601 ? 0.0 : 1e-35;
                for (int dx : new int[]{1, -1, 7, 100, -250}) {
                    String name = offset + ", height " + height + ", shift " + dx;
                    int middle = height / 2;
                    var view = new Viewport(offset, offset, "2.4");
                    var panned = view.shiftedByPixels(dx, -dx, 801, height);
                    var grid = RenderGrid.from(panned, 801, height);
                    assertEquals(expected, grid.realAt(400 + dx), Math.max(tolerance, Math.abs(dx) * tolerance), name);
                    assertEquals(expected, grid.imaginaryAt(middle - dx), Math.max(tolerance, Math.abs(dx) * tolerance), name);

                    var back = panned.shiftedByPixels(-dx, dx, 801, height);
                    assertEquals(expected, back.centerReal(), Math.abs(dx) * tolerance, name);
                    assertEquals(expected, back.centerImaginary(), Math.abs(dx) * tolerance, name);
                }
            }
        }
        // The same view entered as text.
        assertEquals(1e-32, RenderGrid.from(new Viewport("-0.00399999999999999999999999999999", "0", "2.4"), 801, 601)
                .realAt(401));
    }

    @Test
    void gridsBeyondTheDoubleRangeCanBeCreated() {
        for (String scale : new String[] {"1e400", "1e-400"}) {
            var grid = RenderGrid.from(new Viewport("0", "0", scale), 41, 31);
            assertEquals(scale.equals("1e400") ? Double.POSITIVE_INFINITY : 0.0, grid.realStep());
        }
    }
}
