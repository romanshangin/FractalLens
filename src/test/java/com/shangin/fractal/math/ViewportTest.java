package com.shangin.fractal.math;

import com.shangin.fractal.formula.FractalPreset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ViewportTest {
    private static final double DELTA = 1e-10;

    @ParameterizedTest
    @ValueSource(doubles = {Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY})
    void nonFiniteCoordinatesAreRejectedOnEitherAxis(double value) {
        assertThrows(IllegalArgumentException.class, () -> new Viewport(value, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new Viewport(0, value, 1));
    }

    @ParameterizedTest
    @ValueSource(doubles = {0, -1, Double.NaN, Double.POSITIVE_INFINITY})
    void invalidScaleAndPrecisionThresholdCannotEnableRendering(double value) {
        assertThrows(IllegalArgumentException.class, () -> new Viewport(0, 0, value));
        Viewport view = new Viewport(0, 0, 2);
        assertFalse(view.hasSufficientPrecision(800, 600, value));
    }

    @Test
    void pixelMappingRequiresAnIntervalOnEachAxis() {
        Viewport view = new Viewport(0, 0, 2);
        assertThrows(IllegalArgumentException.class, () -> view.realAt(0, 1, 2));
        assertThrows(IllegalArgumentException.class, () -> view.realAt(0, 2, 1));
        assertThrows(IllegalArgumentException.class, () -> view.imaginaryAt(0, 1));
        assertThrows(IllegalArgumentException.class, () -> view.imaginaryUnitsPerPixel(1));
    }

    @Test
    void decimalZoomRequiresPositiveFactorsAtTheCenterAndCursor() {
        Viewport view = new Viewport(0, 0, 2);
        assertThrows(IllegalArgumentException.class, () -> view.zoom(BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () ->
                view.zoomAt(BigDecimal.ONE, BigDecimal.ONE, 3, 3, BigDecimal.ONE.negate()));
    }

    @Test
    void deepZoomRatioAndCoordinateRoundTripSurviveDoubleUnderflow() {
        Viewport reference = new Viewport("0", "0", "2e-400");
        Viewport view = new Viewport("-0.7500000000000000000000001", "3e-405", "5e-401");
        assertEquals(4.0, view.zoomFactorFrom(reference));
        assertFalse(view.hasSufficientPrecision(800, 600, 1));
        assertEquals(view, view.snapToPixelGrid(reference, 800, 600));

        Viewport restored = new Viewport(view.center().realText(), view.center().imaginaryText(), "50e-402");
        assertEquals(view, restored);
        assertEquals(view.hashCode(), restored.hashCode());
    }

    @Test
    void repeatedZoomsDoNotAddAnotherGuardBudgetOnEveryGesture() {
        Viewport viewport = new Viewport("0.00005452997649", "-0.00002039968643", "0.001");
        for (int n = 0; n < 500; n++) {
            viewport = viewport.zoomAt(421, 271, 1000, 700, 0.99);
        }
        assertTrue(viewport.mathContext().getPrecision() < 64,
                "Navigation must not accumulate thousands of guard digits");
    }

    @Test
    void rewrappingComputedValuesDoesNotAddAnotherGuardBudget() {
        Viewport viewport = new Viewport("-0.743643887037151", "0.13182590420533", "3");
        for (int n = 0; n < 120; n++) {
            viewport = viewport.zoomAt(421, 271, 1000, 700, 0.8);
        }
        int navigated = viewport.mathContext().getPrecision();
        // Session restore, bookmarks and history rebuild views from stored decimal text.
        for (int cycle = 0; cycle < 10; cycle++) {
            viewport = new Viewport(viewport.center().real().toPlainString(),
                    viewport.center().imaginary().toPlainString(), viewport.scaleExact().toPlainString());
            viewport = viewport.zoomAt(500, 350, 1000, 700, 1.0);
        }
        assertEquals(navigated, viewport.mathContext().getPrecision(),
                "Restoring computed coordinates must not grow the working precision");
    }

    @Test
    void longExactInputsKeepEveryDigitAndAtLeastTheirPrecision() {
        String real = "-0.7436438870371510000000000000000000000000000000000000000000000000000000000000000001";
        Viewport viewport = new Viewport(real, "0.25", "2.4");

        assertEquals(new BigDecimal(real), viewport.center().real());
        assertTrue(viewport.mathContext().getPrecision() >= new BigDecimal(real).precision());
        assertEquals(new BigDecimal(real).add(new BigDecimal("0.01")),
                viewport.pan(new BigDecimal("0.01"), BigDecimal.ZERO).center().real(),
                "A pan must keep the last input digit exact");
    }

    @Test
    void leftPixelShouldMapToMinReal() {
        Viewport viewport = new Viewport(-0.75, 0.0, 2.0);

        // 1200 horizontal intervals span twice the 600 vertical intervals.
        assertEquals(-2.75, viewport.realAt(0, 1201, 601), DELTA);
    }

    @Test
    void rightPixelShouldMapToMaxReal() {
        Viewport viewport = new Viewport(0.0, 0.0, 2.0);

        double real = viewport.realAt(999, 1000, 1000);

        assertEquals(1.0, real, DELTA);
    }

    @Test
    void topPixelShouldMapToMaxImaginary() {
        Viewport viewport = new Viewport(0.0, 0.0, 2.4);

        double imaginary = viewport.imaginaryAt(0, 700);

        assertEquals(1.2, imaginary, DELTA);
    }

    @Test
    void bottomPixelShouldMapToMinImaginary() {
        Viewport viewport = new Viewport(0.0, 0.0, 2.4);

        double imaginary = viewport.imaginaryAt(699, 700);

        assertEquals(-1.2, imaginary, DELTA);
    }

    @Test
    void zoomShouldChangeScaleButKeepCenter() {
        Viewport viewport = new Viewport(-0.75, 0.0, 2.4);

        Viewport zoomed = viewport.zoom(0.5);

        assertEquals(-0.75, zoomed.centerReal(), DELTA);

        assertEquals(0.0, zoomed.centerImaginary(), DELTA);

        assertEquals(1.2, zoomed.scale(), DELTA);
        assertEquals(1.2, zoomed.visibleHeight(), DELTA);
    }

    @Test
    void panShouldMoveCenterButKeepScale() {
        Viewport viewport = new Viewport(-0.75, 0.0, 2.4);

        Viewport moved = viewport.pan(0.1, -0.2);

        assertEquals(-0.65, moved.centerReal(), DELTA);

        assertEquals(-0.2, moved.centerImaginary(), DELTA);

        assertEquals(2.4, moved.scale(), DELTA);
    }

    @Test
    void visibleWidthShouldRespectAspectRatio() {
        Viewport viewport = new Viewport(0.0, 0.0, 2.4);

        double width = viewport.visibleWidth(1000, 500);

        assertEquals(2.4 * 999 / 499, width, DELTA);
        assertEquals(viewport.imaginaryUnitsPerPixel(500),
                viewport.realUnitsPerPixel(1000, 500), DELTA);
    }

    @Test
    void fitShouldPreserveContentWidthInNarrowWindow() {
        Viewport viewport = new Viewport(0.0, 0.0, 2.4);

        Viewport fitted = viewport.fit(3.5, 2.4, 500, 1000);

        double visibleWidth = fitted.visibleWidth(500, 1000);

        assertEquals(3.5, visibleWidth, DELTA);
    }

    @Test
    void zoomShouldKeepPointUnderCursor() {
        Viewport viewport = new Viewport(0.0, 0.0, 2.4);

        int width = 1000;
        int height = 700;

        double x = 750;
        double y = 200;

        double realBefore = viewport.realAt(x, width, height);

        double imaginaryBefore = viewport.imaginaryAt(y, height);

        Viewport zoomed = viewport.zoomAt(x, y, width, height, 0.5);

        double realAfter = zoomed.realAt(x, width, height);

        double imaginaryAfter = zoomed.imaginaryAt(y, height);

        assertEquals(realBefore, realAfter, DELTA);

        assertEquals(imaginaryBefore, imaginaryAfter, DELTA);
    }

    @Test
    void zoomInShouldDecreaseScale() {
        Viewport viewport = new Viewport(0.0, 0.0, 2.4);

        Viewport zoomed = viewport.zoomAt(500, 350, 1000, 700, 0.5);

        assertEquals(1.2, zoomed.scale(), DELTA);
    }

    @Test
    void realMappingShouldBeReversible() {
        Viewport viewport = FractalPreset.MANDELBROT.defaultViewport();

        int width = 1000;
        int height = 700;

        double[] positions = {
                0.0,
                1.0,
                100.0,
                499.5,
                999.0};

        for (double x : positions) {
            double real = viewport.realAt(
                    x,
                    width,
                    height);

            double restoredX = viewport.xAt(
                            real,
                            width,
                            height);

            assertEquals(
                    x,
                    restoredX,
                    1e-9
            );
        }
    }

    @Test
    void imaginaryMappingShouldBeReversible() {
        Viewport viewport = FractalPreset.MANDELBROT.defaultViewport();

        int height = 700;

        double[] positions = {
                0.0,
                1.0,
                100.0,
                349.5,
                699.0
        };

        for (double y : positions) {
            double imaginary = viewport.imaginaryAt(
                    y,
                    height);

            double restoredY = viewport.yAt(
                    imaginary,
                    height);

            assertEquals(
                    y,
                    restoredY,
                    1e-9
            );
        }
    }

    @Test
    void deepPixelShiftShouldRemainVisibleInExactCoordinates() {
        Viewport viewport = new Viewport(
                "-0.7436438870371510000000000000000000000001",
                "0.1318259042053300000000000000000000000002",
                "1e-80");

        Viewport shifted = viewport.shiftedByPixels(1, -1, 1920, 1080);

        assertEquals(viewport.centerReal(), shifted.centerReal());
        assertNotEquals(viewport.center().real(), shifted.center().real());
        assertNotEquals(viewport.center().imaginary(), shifted.center().imaginary());
        assertTrue(shifted.scaleExact().signum() > 0);
    }

    @Test
    void zoomAroundCursorShouldPreserveExactCoordinateBelowDoublePrecision() {
        Viewport viewport = new Viewport(
                "-0.7436438870371510000000000000000000000001",
                "0.1318259042053300000000000000000000000002",
                "1e-70");
        BigDecimal x = new BigDecimal("731.25");
        BigDecimal y = new BigDecimal("411.75");
        BigDecimal realBefore = viewport.realAtExact(x, 1200, 800);
        BigDecimal imaginaryBefore = viewport.imaginaryAtExact(y, 800);

        Viewport zoomed = viewport.zoomAt(x, y, 1200, 800, new BigDecimal("0.8"));

        BigDecimal tolerance = viewport.scaleExact().movePointLeft(15);
        assertTrue(realBefore.subtract(zoomed.realAtExact(x, 1200, 800)).abs()
                .compareTo(tolerance) < 0);
        assertTrue(imaginaryBefore.subtract(zoomed.imaginaryAtExact(y, 800)).abs()
                .compareTo(tolerance) < 0);
    }
}
