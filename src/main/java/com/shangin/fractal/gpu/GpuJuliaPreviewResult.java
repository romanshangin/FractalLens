package com.shangin.fractal.gpu;

import java.util.function.IntPredicate;

/**
 * Completed approximate preview frame. Times are host wall clock; dispatch
 * covers command encoding, submission and the fence wait, not a device query.
 * {@code brightPointsFiltered} is false when the request asked for the
 * bright-point pass but its output buffer did not fit the memory budget; the
 * caller must then apply {@link JuliaBrightPointFilter} itself with
 * {@link #escapedPixels()}, from {@code escapeBits}: one bit per pixel, set
 * when the pixel escaped; {@code escapeBits} is {@code null} for a filtered frame.
 * When even that bitset did not fit, the kernel dispatches nothing:
 * {@code rendered} is false, {@code colors} are untouched, and the caller must
 * render the frame another way, such as on the CPU.
 */
public record GpuJuliaPreviewResult(
        int[] colors,
        long setupNanos,
        long uploadNanos,
        long dispatchNanos,
        long readbackNanos,
        long totalNanos,
        long nativeBytes,
        boolean brightPointsFiltered,
        int[] escapeBits,
        boolean rendered
) {
    public GpuJuliaPreviewResult(int[] colors, long setupNanos, long uploadNanos, long dispatchNanos,
                                 long readbackNanos, long totalNanos, long nativeBytes,
                                 boolean brightPointsFiltered) {
        this(colors, setupNanos, uploadNanos, dispatchNanos, readbackNanos, totalNanos, nativeBytes,
                brightPointsFiltered, null);
    }

    public GpuJuliaPreviewResult(int[] colors, long setupNanos, long uploadNanos, long dispatchNanos,
                                 long readbackNanos, long totalNanos, long nativeBytes,
                                 boolean brightPointsFiltered, int[] escapeBits) {
        this(colors, setupNanos, uploadNanos, dispatchNanos, readbackNanos, totalNanos, nativeBytes,
                brightPointsFiltered, escapeBits, true);
    }

    /** A filtered frame without room for the bright-point pass or its escape bits: nothing was dispatched. */
    static GpuJuliaPreviewResult notRendered(int[] colors, long setupNanos, long nativeBytes) {
        return new GpuJuliaPreviewResult(colors, setupNanos, 0, 0, 0, setupNanos, nativeBytes, false, null, false);
    }

    /** Whether each pixel escaped, for filtering a frame the GPU pass did not filter. */
    public IntPredicate escapedPixels() {
        if (escapeBits == null) throw new IllegalStateException("The frame carries no escape flags");
        int[] bits = escapeBits;
        return index -> (bits[index >>> 5] & 1 << (index & 31)) != 0;
    }

    /** Words of an escape bitset for {@code pixels} pixels. */
    static int escapeWords(int pixels) {
        return (pixels + 31) >>> 5;
    }

    static int escapeWords(long pixels) {
        return Math.toIntExact((pixels + 31) >>> 5);
    }
}
