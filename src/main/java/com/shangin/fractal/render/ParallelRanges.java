package com.shangin.fractal.render;

import java.util.stream.IntStream;

/**
 * Splits short index loops, such as coloring a frame, over several threads. The call
 * returns after every index is processed, and its writes are then visible to the caller.
 */
@FunctionalInterface
public interface ParallelRanges {

    /** Processes {@code [from, to)}; ranges of one run never overlap. */
    @FunctionalInterface
    interface Body {
        void run(int from, int to);
    }

    /** Runs on the JVM's common pool, for work outside the {@link RenderBudget} of a view. */
    ParallelRanges COMMON_POOL = (length, body) -> {
        int chunks = chunks(length, Runtime.getRuntime().availableProcessors());
        IntStream.range(0, chunks).parallel().forEach(
                chunk -> body.run(bound(length, chunks, chunk), bound(length, chunks, chunk + 1)));
    };

    void run(int length, Body body);

    /** Several chunks per thread, so one delayed thread does not hold back the whole loop. */
    static int chunks(int length, int threads) {
        return (int) Math.min(length, threads * 4L);
    }

    static int bound(int length, int chunks, int chunk) {
        return (int) ((long) length * chunk / chunks);
    }
}
