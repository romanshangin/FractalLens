package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.ColorStop;
import com.shangin.fractal.coloring.InteriorColor;

import java.util.List;

/** The result of Edit Palette: the gradient's stops and the opaque interior color shown with them. */
record PaletteEdit(List<ColorStop> stops, int interiorColor) {
    PaletteEdit {
        stops = List.copyOf(stops);
        if (stops.size() < 2) throw new IllegalArgumentException("Palette requires at least two color stops");
        InteriorColor.requireOpaque(interiorColor);
    }
}
