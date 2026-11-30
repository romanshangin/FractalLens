package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.ColorStop;
import com.shangin.fractal.coloring.GradientPalette;
import javafx.stage.Window;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * AppKit color wells and editable positions, plus a color well for the interior color; no
 * draft is applied before validation. Native callbacks pass the stop colors, then the
 * interior color after {@link #THIRD_DRAFT_SEPARATOR}.
 */
final class MacPaletteSheet extends MacParameterSheet<PaletteEdit> {
    private MacPaletteSheet(Window owner, Consumer<PaletteEdit> apply) { super(owner, apply); }

    static MacPaletteSheet show(Window owner, List<ColorStop> stops, int interiorColor,
                                Consumer<PaletteEdit> apply) {
        var sheet = new MacPaletteSheet(owner, apply);
        sheet.showPaletteNative(FractalDialogs.PALETTE_HINT,
                stops.stream().map(stop -> Double.toString(stop.position())).collect(Collectors.joining("\n")),
                stops.stream().map(stop -> Integer.toString(stop.color())).collect(Collectors.joining("\n")),
                Integer.toString(interiorColor), "Enter a position from 0 to 1 for every color stop.");
        return sheet;
    }

    /** The stop colors of a native draft, without the interior color. */
    private static String stopColors(String colors) {
        int separator = colors.indexOf(THIRD_DRAFT_SEPARATOR);
        return separator < 0 ? colors : colors.substring(0, separator);
    }

    /** The opaque interior color of a native draft; the color panel may offer alpha. */
    private static int interiorColor(String colors) {
        int separator = colors.indexOf(THIRD_DRAFT_SEPARATOR);
        if (separator < 0) throw new IllegalArgumentException("Palette draft has no interior color");
        return 0xFF000000 | Integer.parseInt(colors.substring(separator + 1));
    }

    @Override int invalidField(String positions, String colorDrafts) {
        String colors = stopColors(colorDrafts);
        String[] drafts = positions.split("\n", -1);
        if (drafts.length < 2 || drafts.length != colors.split("\n", -1).length) return 1;
        for (int i = 0; i < drafts.length; i++) {
            try { position(drafts[i]); }
            catch (NumberFormatException invalid) { return i + 1; }
        }
        return 0;
    }

    private static double position(String draft) {
        var value = new BigDecimal(draft.trim());
        if (value.signum() < 0 || value.compareTo(BigDecimal.ONE) > 0)
            throw new NumberFormatException("Position must be from 0 to 1");
        return value.doubleValue();
    }

    @Override PaletteEdit parse(String positions, String colors) {
        if (invalidField(positions, colors) != 0) throw new IllegalArgumentException("Invalid palette drafts");
        return new PaletteEdit(stops(positions, stopColors(colors)), interiorColor(colors));
    }

    private static List<ColorStop> stops(String positions, String colors) {
        String[] drafts = positions.split("\n", -1);
        String[] argb = colors.split("\n", -1);
        var stops = new ArrayList<ColorStop>();
        for (int i = 0; i < drafts.length; i++)
            stops.add(new ColorStop(position(drafts[i]), Integer.parseInt(argb[i])));
        return List.copyOf(stops);
    }

    @SuppressWarnings("unused") // JNI: preview uses the same OKLab interpolation as rendering.
    private int[] preview(String positions, String colors) {
        if (invalidField(positions, colors) != 0) return new int[0];
        var palette = GradientPalette.cached(stops(positions, stopColors(colors)));
        int[] pixels = new int[400];
        for (int i = 0; i < pixels.length; i++) pixels[i] = palette.color(i / (pixels.length - 1.0));
        return pixels;
    }

    @SuppressWarnings("unused") // JNI: share the existing add-stop operation with the fallback.
    private String addedStop(String positions, String colors) {
        if (invalidField(positions, colors) != 0) return "";
        var stop = PaletteStopOperations.createAddedStop(stops(positions, stopColors(colors)));
        return stop.position() + "\n" + stop.color();
    }
}
