package com.shangin.fractal.render;

import com.shangin.fractal.formula.DistanceEstimatingFormula;
import com.shangin.fractal.formula.DistanceSample;
import com.shangin.fractal.formula.FractalFormula;
import com.shangin.fractal.formula.FractalSample;
import com.shangin.fractal.formula.PixelAreaFormula;
import com.shangin.fractal.coloring.OrbitTrap;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Evaluates a fractal formula over pixel regions mapped by a render grid. */
public class FractalCalculator {

    private final FractalFormula formula;
    private final OrbitTrap orbitTrap;
    private final FormulaDefinition formulaDefinition;
    private static final int CANCELLATION_CHECK_INTERVAL = 8;

    public FractalCalculator(FractalFormula formula) {
        this(formula, OrbitTrap.NONE);
    }

    public FractalCalculator(FractalFormula formula, OrbitTrap orbitTrap) {
        this(formula, orbitTrap, FormulaDefinition.custom(formula, orbitTrap));
    }

    FractalCalculator(
            FractalFormula formula,
            OrbitTrap orbitTrap,
            FormulaDefinition formulaDefinition
    ) {
        this.formula = formula;
        this.orbitTrap = java.util.Objects.requireNonNull(orbitTrap);
        this.formulaDefinition = java.util.Objects.requireNonNull(formulaDefinition);
    }

    FormulaDefinition formulaDefinition() {
        return formulaDefinition;
    }

    /** Returns whether rows mirrored around the real axis share their samples. */
    public boolean hasConjugateSymmetry() {
        return formula.hasConjugateSymmetry();
    }

    /** Evaluates one coordinate for off-screen and adaptive sampling pipelines. */
    public FractalSample calculateSample(
            double real,
            double imaginary,
            int maxIterations
    ) {
        return formula.calculate(real, imaginary, maxIterations, orbitTrap);
    }

    /**
     * Evaluates an antialiasing sample of one pixel. The offsets are parts of a pixel from its
     * center, to the right and down. A formula of the pixel area gets the moved pixel.
     */
    public FractalSample calculateSample(
            RenderGrid grid,
            int x,
            int y,
            double offsetX,
            double offsetY,
            int maxIterations
    ) {
        if (formula instanceof PixelAreaFormula area) {
            return calculateArea(area, grid, x, y, offsetX, offsetY, maxIterations);
        }
        return calculateSample(grid.realAt(x) + offsetX * grid.realStep(),
                grid.imaginaryAt(y) - offsetY * grid.imaginaryStep(), maxIterations);
    }

    private static FractalSample calculateArea(PixelAreaFormula formula, RenderGrid grid, int x, int y,
                                               double offsetX, double offsetY, int maxIterations) {
        return formula.calculateArea(grid.leftEdgeAt(x, offsetX), grid.leftEdgeAt(x + 1, offsetX),
                grid.topEdgeAt(y + 1, offsetY), grid.topEdgeAt(y, offsetY),
                grid.realStep(), grid.imaginaryStep(), maxIterations);
    }

    public boolean supportsDistanceEstimation() {
        return formula instanceof DistanceEstimatingFormula;
    }

    public DistanceSample calculateDistanceSample(
            double real,
            double imaginary,
            int maxIterations
    ) {
        if (!(formula instanceof DistanceEstimatingFormula distanceFormula)) {
            throw new UnsupportedOperationException("Formula does not support distance estimation");
        }
        return distanceFormula.calculateDistance(real, imaginary, maxIterations);
    }

    public FractalData calculate(
            int width,
            int height,
            RenderGrid renderGrid,
            int maxIterations
    ) {
        FractalData fractalData = new FractalData(
                width,
                height,
                maxIterations);

        calculateTile(
                fractalData,
                renderGrid,
                0,
                width,
                0,
                height,
                maxIterations,
                () -> false);

        return fractalData;
    }

    boolean calculateTile(
            SamplePlane fractalData,
            RenderGrid renderGrid,
            int xFrom,
            int xTo,
            int yFrom,
            int yTo,
            int maxIterations,
            BooleanSupplier cancelled
    ) {
        return calculateTile(
                fractalData,
                renderGrid,
                xFrom,
                xTo,
                yFrom,
                yTo,
                maxIterations,
                cancelled,
                (x, y) -> false,
                ignored -> {}
        );
    }

    boolean calculateTile(
            SamplePlane fractalData,
            RenderGrid renderGrid,
            int xFrom,
            int xTo,
            int yFrom,
            int yTo,
            int maxIterations,
            BooleanSupplier cancelled,
            PixelReady ready,
            Consumer<RenderRegion> rowCompleted
    ) {
        for (int y = yFrom; y < yTo; y++) {

            if (cancelled.getAsBoolean()) {
                return false;
            }

            double imaginary = renderGrid.imaginaryAt(y);

            for (int x = xFrom; x < xTo; x++) {

                if (ready.test(x, y)) {
                    continue;
                }

                if (((x - xFrom) & (CANCELLATION_CHECK_INTERVAL - 1)) == 0  && cancelled.getAsBoolean()) {
                    return false;
                }

                double real = renderGrid.realAt(x);

                FractalSample sample = formula instanceof PixelAreaFormula area
                        ? calculateArea(area, renderGrid, x, y, 0.0, 0.0, maxIterations)
                        : calculateSample(real, imaginary, maxIterations);

                fractalData.set(x, y, sample);
            }

            rowCompleted.accept(
                    new RenderRegion(
                            xFrom,
                            y,
                            xTo - xFrom,
                            1
                    )
            );
        }

        return true;
    }
}
