package com.shangin.fractal.coloring;

/** Color of points that never escape, such as the interior of the Mandelbrot set. */
public final class InteriorColor {

    /** Opaque black, the interior color before it became configurable. */
    public static final int DEFAULT = 0xFF000000;

    private InteriorColor() {}

    /**
     * Returns {@code argb} when it is fully opaque. Frames are opaque, and the antialiasing
     * averages treat interior samples as opaque, so a translucent interior is rejected.
     */
    public static int requireOpaque(int argb) {
        if (argb >>> 24 != 0xFF) {
            throw new IllegalArgumentException("Interior color must be opaque");
        }
        return argb;
    }
}
