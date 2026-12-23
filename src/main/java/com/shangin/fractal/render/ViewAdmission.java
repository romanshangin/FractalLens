package com.shangin.fractal.render;

/**
 * Decides whether two views fit in this process before anything is created for the second
 * one. The rule and its allowance are documented in {@code benchmarks/COMPARISON_BUDGET.md}.
 *
 * @param cacheBytes cache limits of both views together, which share the limits of one view
 * @param maxHeapBytes maximum heap of the process
 * @param workers calculation threads that both views share
 */
public record ViewAdmission(long cacheBytes, long maxHeapBytes, int workers) {

    /** Planning allowance for sample frames and display buffers, not a measurement. */
    static final long BYTES_PER_RENDER_PIXEL = 256;
    /** One worker for each view. */
    static final int MIN_WORKERS = 2;

    public enum Decision { ADMITTED, NOT_ENOUGH_MEMORY, NOT_ENOUGH_PROCESSORS }

    public ViewAdmission {
        if (cacheBytes < 0 || maxHeapBytes < 1 || workers < 1) {
            throw new IllegalArgumentException("Invalid admission limits");
        }
    }

    /** The limits of this process for views that share {@code budget}. */
    public static ViewAdmission of(RenderBudget budget, long cacheBytes) {
        return new ViewAdmission(cacheBytes, Runtime.getRuntime().maxMemory(), budget.workerCount());
    }

    /** @param renderPixels physical render pixels of both views together */
    public Decision decide(long renderPixels) {
        if (renderPixels < 0) throw new IllegalArgumentException("Render pixels must not be negative");
        if (workers < MIN_WORKERS) return Decision.NOT_ENOUGH_PROCESSORS;
        long allowedForPixels = maxHeapBytes - maxHeapBytes / 4 - cacheBytes;
        // Dividing the allowance instead of multiplying the pixels cannot overflow.
        return allowedForPixels >= 0 && renderPixels <= allowedForPixels / BYTES_PER_RENDER_PIXEL
                ? Decision.ADMITTED : Decision.NOT_ENOUGH_MEMORY;
    }
}
