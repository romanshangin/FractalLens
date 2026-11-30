package com.shangin.fractal.coloring;

public class SmoothPaletteColoring implements ColoringStrategy {

    public static final double DEFAULT_COLOR_SCALE = 0.0075;

    private final Palette palette;
    private final double colorScale;
    private final double offset;
    private final int interiorColor;

    public SmoothPaletteColoring(Palette palette) {
        this(palette, DEFAULT_COLOR_SCALE, 0.0);
    }

    public SmoothPaletteColoring(
            Palette palette,
            double colorScale,
            double offset
    ) {
        this(palette, colorScale, offset, InteriorColor.DEFAULT);
    }

    /** @param interiorColor opaque ARGB color of points that never escape */
    public SmoothPaletteColoring(
            Palette palette,
            double colorScale,
            double offset,
            int interiorColor
    ) {
        this.palette = palette;
        this.colorScale = colorScale;
        this.offset = offset;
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

        return colorFromBasePhase(basePhase(smoothIterations));
    }

    /** Palette-independent phase before the animated offset is applied. */
    public double basePhase(double smoothIterations) {
        double phase = smoothIterations * colorScale;
        return phase - Math.floor(phase / 2.0) * 2.0;
    }

    /** Colors a cached base phase using this strategy's current offset. */
    public int colorFromBasePhase(double basePhase) {
        return palette.color(palettePositionFromBasePhase(basePhase));
    }

    public double palettePositionFromBasePhase(double basePhase) {
        double phase = basePhase + offset;
        double wrapped = phase - Math.floor(phase / 2.0) * 2.0;
        return wrapped <= 1.0
                ? wrapped
                : 2.0 - wrapped;
    }

    public Palette palette() { return palette; }

    public double offset() { return offset; }

    /** Opaque ARGB color of points that never escape. */
    public int interiorColor() { return interiorColor; }

    public double colorScale() {
        return colorScale;
    }
}
