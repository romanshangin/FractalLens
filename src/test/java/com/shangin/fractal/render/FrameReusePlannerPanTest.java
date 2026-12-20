package com.shangin.fractal.render;

import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

class FrameReusePlannerPanTest {

    private static final int WIDTH = 1000;
    private static final int HEIGHT = 700;
    private static final int MAX_ITERATIONS = 300;

    private FractalCalculator calculator;
    private ParallelFractalCalculator parallelCalculator;
    private FrameReusePlanner planner;

    private Viewport sourceViewport;
    private RenderRequest sourceRequest;

    @BeforeEach
    void setUp() {
        FractalPreset preset = FractalPreset.MANDELBROT;

        calculator = new FractalCalculator(preset.createFormula());

        parallelCalculator = new ParallelFractalCalculator(4);

        planner = new FrameReusePlanner();

        sourceViewport = preset.defaultViewport();

        sourceRequest = new RenderRequest(calculator, sourceViewport, WIDTH, HEIGHT, MAX_ITERATIONS);
    }

    @AfterEach
    void tearDown() {
        parallelCalculator.close();
    }

    @ParameterizedTest(name = "Pan #{0} by ({1}, {2}) reuses {3} pixels")
    @CsvSource({
            "1, 50, 0, 665000",
            "2, 100, 0, 630000",
            "3, 200, 0, 560000",
            "4, 400, 0, 420000",
            "5, 0, 50, 650000",
            "6, 0, 100, 600000",
            "7, 0, 200, 500000",
            "8, 100, 100, 540000",
            "9, 300, 200, 350000",
            "10, -100, 0, 630000"
    })
    void panReusesOverlappingPixels(int testNumber, int dx, int dy, int expectedReusablePixels)
            throws InterruptedException {
        /* Calculate the source frame before starting the reuse measurement. */
        RenderFrame sourceFrame = RenderFrame.create(sourceRequest);

        parallelCalculator.calculate(sourceFrame, () -> false, region -> {
        });

        assertTrue(sourceFrame.isComplete());

        /* Shift the target viewport by an exact number of pixels. */
        Viewport targetViewport = sourceViewport.shiftedByPixels(dx, dy, WIDTH, HEIGHT);

        RenderRequest targetRequest = new RenderRequest(calculator, targetViewport, WIDTH, HEIGHT, MAX_ITERATIONS);

        /* Measure only target-frame creation and reusable data transfer. */
        long start = System.nanoTime();

        RenderFrame targetFrame = planner.createFrame(sourceFrame, targetRequest);

        long elapsedNanos = System.nanoTime() - start;

        int actualReusablePixels = targetFrame.validity().readyPixelCount();

        int totalPixels = WIDTH * HEIGHT;

        double reusePercent = actualReusablePixels * 100.0 / totalPixels;

        double reuseMs = elapsedNanos / 1_000_000.0;

        /* Verify the reported reuse. */
        assertEquals(expectedReusablePixels, actualReusablePixels);

        assertFalse(targetFrame.isComplete());

        /* The theoretical overlap must match the planner result. */
        int expectedFromFormula = (WIDTH - Math.abs(dx)) * (HEIGHT - Math.abs(dy));

        assertEquals(expectedFromFormula, actualReusablePixels);

        System.out.printf("PAN #%02d " + "shift=(%4d,%4d) " + "reused=%7d/%7d " + "(%6.2f%%) " + "dataReuse=%8.3f ms%n", testNumber, dx, dy, actualReusablePixels, totalPixels, reusePercent, reuseMs);
    }
}
