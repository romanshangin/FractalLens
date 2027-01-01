package com.shangin.fractal.formula;

/**
 * A formula that measures the area of a pixel instead of an orbit at its center. Neighboring
 * pixels must pass the same value for the edge they share, so that together they leave no gap,
 * and all pixels of a grid must pass the same nominal size. The edges are rounded, so their
 * difference may vary between pixels.
 */
public interface PixelAreaFormula extends FractalFormula {

    /** The left and bottom edges belong to the area, the right and top ones to its neighbors. */
    FractalSample calculateArea(
            double left,
            double right,
            double bottom,
            double top,
            double pixelWidth,
            double pixelHeight,
            int maxIterations
    );
}
