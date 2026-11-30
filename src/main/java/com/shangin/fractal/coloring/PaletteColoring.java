package com.shangin.fractal.coloring;

public class PaletteColoring implements ColoringStrategy {

    private final Palette palette;
    private final int interiorColor;

    public PaletteColoring(Palette palette) {
        this(palette, InteriorColor.DEFAULT);
    }

    /** @param interiorColor opaque ARGB color of points that never escape */
    public PaletteColoring(Palette palette, int interiorColor) {
        this.palette = palette;
        this.interiorColor = InteriorColor.requireOpaque(interiorColor);
    }

    @Override
    public int color(
            int iterations,
            double smoothIterations,
            boolean escaped,
            int maxIterations
    ) {
        if (!escaped) {
            return interiorColor;
        }

        double position = (double) iterations / maxIterations;

        return palette.color(position);
    }
}
