package com.shangin.fractal.gpu;

import java.util.function.IntPredicate;

/**
 * CPU reference for the bright-point pass of the Julia preview kernel
 * ({@code julia-bright-filter.comp}): dims isolated near-white escaped pixels. Interior
 * pixels keep their color however light the interior color is. The GPU pass must match
 * it bit for bit. Callers apply it themselves when a result reports that the GPU pass
 * did not run.
 */
public final class JuliaBrightPointFilter {
    /** Identifies the filter rule; change it whenever a filtered frame could change. */
    public static final String ALGORITHM = "julia-bright-points/v1";
    private static final int WHITE_CHANNEL_THRESHOLD = 224;
    private static final int ISOLATION_CONTRAST = 32;
    private static final int RETAINED_CONTRAST = 16;

    private JuliaBrightPointFilter() {}

    /** @param escaped whether the pixel at an index escaped; only escaped pixels are dimmed */
    public static void apply(int[] source, int[] destination, int width, int height, IntPredicate escaped) {
        // Read the original neighborhood even when another pixel has already been dimmed.
        System.arraycopy(source, 0, destination, 0, source.length);
        for (int y = 1; y < height - 1; y++) {
            int end = y * width + width - 1;
            for (int index = y * width + 1; index < end; index++) {
                int color = source[index];
                if (!escaped.test(index)) continue;
                int red = (color >>> 16) & 255;
                int green = (color >>> 8) & 255;
                int blue = color & 255;
                if (red < WHITE_CHANNEL_THRESHOLD || green < WHITE_CHANNEL_THRESHOLD
                        || blue < WHITE_CHANNEL_THRESHOLD) continue;

                int center = luminance(color);
                int brightestNeighbor = luminance(source[index - width - 1]);
                brightestNeighbor = Math.max(brightestNeighbor, luminance(source[index - width]));
                brightestNeighbor = Math.max(brightestNeighbor, luminance(source[index - width + 1]));
                brightestNeighbor = Math.max(brightestNeighbor, luminance(source[index - 1]));
                brightestNeighbor = Math.max(brightestNeighbor, luminance(source[index + 1]));
                brightestNeighbor = Math.max(brightestNeighbor, luminance(source[index + width - 1]));
                brightestNeighbor = Math.max(brightestNeighbor, luminance(source[index + width]));
                brightestNeighbor = Math.max(brightestNeighbor, luminance(source[index + width + 1]));
                if (center - brightestNeighbor < ISOLATION_CONTRAST) continue;

                int limit = brightestNeighbor + RETAINED_CONTRAST;
                destination[index] = (color & 0xff000000)
                        | (red * limit / center << 16)
                        | (green * limit / center << 8)
                        | (blue * limit / center);
            }
        }
    }

    private static int luminance(int color) {
        return (54 * ((color >>> 16) & 255) + 183 * ((color >>> 8) & 255) + 19 * (color & 255)) >>> 8;
    }
}
