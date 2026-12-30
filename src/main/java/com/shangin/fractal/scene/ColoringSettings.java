package com.shangin.fractal.scene;

import com.shangin.fractal.coloring.ColoringStrategy;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.coloring.SmoothPaletteColoring;
import com.shangin.fractal.coloring.HistogramPaletteColoring;
import com.shangin.fractal.coloring.ColorStop;
import com.shangin.fractal.coloring.GradientPalette;
import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.OrbitTrapColoring;
import com.shangin.fractal.coloring.InteriorColor;
import com.shangin.fractal.render.SamplePlane;

import java.util.Objects;

/**
 * Immutable parameters used to construct a coloring strategy.
 *
 * @param interiorColor opaque ARGB color of points that never escape; orbit-trap coloring
 *                      keeps its own color for points without trap data and ignores it
 */
public record ColoringSettings(
        PalettePreset palette,
        java.util.List<ColorStop> paletteStops,
        double colorScale,
        double offset,
        boolean histogramColoring,
        OrbitTrap orbitTrap,
        int interiorColor
) {
    public static final double DEFAULT_COLOR_SCALE = SmoothPaletteColoring.DEFAULT_COLOR_SCALE;

    public ColoringSettings {
        Objects.requireNonNull(palette);
        paletteStops = java.util.List.copyOf(paletteStops);
        Objects.requireNonNull(orbitTrap);
        if (paletteStops.size() < 2) {
            throw new IllegalArgumentException("Palette requires at least two color stops");
        }

        if (!Double.isFinite(colorScale) || colorScale <= 0.0) {
            throw new IllegalArgumentException("Color scale must be positive and finite");
        }
        if (!Double.isFinite(offset)) {
            throw new IllegalArgumentException("Color offset must be finite");
        }
        InteriorColor.requireOpaque(interiorColor);
    }

    public ColoringSettings(
            PalettePreset palette, java.util.List<ColorStop> paletteStops, double colorScale, double offset,
            boolean histogramColoring, OrbitTrap orbitTrap
    ) {
        this(palette, paletteStops, colorScale, offset, histogramColoring, orbitTrap, InteriorColor.DEFAULT);
    }

    /** The preset's gradient and interior color with default scale and offset. */
    public ColoringSettings(PalettePreset palette) {
        this(palette, palette.stops(), DEFAULT_COLOR_SCALE, 0.0, false, OrbitTrap.NONE, palette.interiorColor());
    }

    public ColoringSettings(PalettePreset palette, double colorScale, double offset) {
        this(palette, palette.stops(), colorScale, offset, false, OrbitTrap.NONE, palette.interiorColor());
    }

    public ColoringSettings(
            PalettePreset palette, double colorScale, double offset, boolean histogramColoring
    ) {
        this(palette, palette.stops(), colorScale, offset, histogramColoring, OrbitTrap.NONE,
                palette.interiorColor());
    }

    /** These settings with another interior color. */
    public ColoringSettings withInteriorColor(int color) {
        return new ColoringSettings(palette, paletteStops, colorScale, offset, histogramColoring, orbitTrap, color);
    }

    /** These settings with the orbit trap off. */
    public ColoringSettings withoutOrbitTrap() {
        return orbitTrap == OrbitTrap.NONE ? this : new ColoringSettings(palette, paletteStops, colorScale, offset,
                histogramColoring, OrbitTrap.NONE, interiorColor);
    }

    private GradientPalette createPalette() {
        return GradientPalette.cached(paletteStops);
    }

    public ColoringStrategy createStrategy() {
        if (orbitTrap != OrbitTrap.NONE) {
            return new OrbitTrapColoring(createPalette(), offset);
        }
        return new SmoothPaletteColoring(
                createPalette(),
                colorScale,
                offset,
                interiorColor
        );
    }

    /**
     * Whether colors depend on the whole completed frame (histogram coloring), so pixels
     * colored progressively with {@link #createStrategy()} must be colored again on completion.
     */
    public boolean dependsOnCompletedFrame() {
        return orbitTrap == OrbitTrap.NONE && histogramColoring;
    }

    /**
     * Coloring for pixels shown before their frame completes: progressive tiles, reused
     * pixels and wide-preview pixels. Histogram coloring uses the distribution of
     * {@code completedReference}, the last completed frame's histogram mapping, with this
     * palette and offset, so interaction keeps the colors of that frame until the new
     * frame completes and {@link #createStrategy(SamplePlane)} colors it again. Without a
     * usable reference, and for frame-independent colorings, this is {@link #createStrategy()}.
     */
    public ColoringStrategy createProgressiveStrategy(HistogramPaletteColoring completedReference) {
        if (dependsOnCompletedFrame() && completedReference != null) {
            ColoringStrategy carried = completedReference.forProgressivePixels(
                    createPalette(), offset, interiorColor, colorScale);
            if (carried != null) return carried;
        }
        return createStrategy();
    }

    /** Builds the optional second-pass mapping once the whole frame is available. */
    public ColoringStrategy createStrategy(SamplePlane data) {
        return dependsOnCompletedFrame()
                ? new HistogramPaletteColoring(createPalette(), offset, interiorColor, data)
                : createStrategy();
    }
}
