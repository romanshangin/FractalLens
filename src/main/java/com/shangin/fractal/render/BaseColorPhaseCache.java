package com.shangin.fractal.render;

import com.shangin.fractal.coloring.SmoothColorLookup;
import com.shangin.fractal.coloring.SmoothPaletteColoring;

import java.util.function.IntConsumer;

/** Compact palette-independent smooth phases for every base-frame pixel. */
public final class BaseColorPhaseCache {

    private final short[] phases;
    private final long[] escaped;
    private final double colorScale;

    private BaseColorPhaseCache(short[] phases, long[] escaped, double colorScale) {
        this.phases = phases;
        this.escaped = escaped;
        this.colorScale = colorScale;
    }

    public static BaseColorPhaseCache create(
            SamplePlane data,
            SmoothPaletteColoring coloring
    ) {
        return create(data, coloring, ParallelRanges.COMMON_POOL);
    }

    public static BaseColorPhaseCache create(
            SamplePlane data,
            SmoothPaletteColoring coloring,
            ParallelRanges ranges
    ) {
        short[] phases = new short[data.size()];
        long[] escaped = new long[(data.size() + Long.SIZE - 1) / Long.SIZE];
        forEachWord(escaped.length, ranges, wordIndex -> {
            int from = wordIndex * Long.SIZE;
            int to = Math.min(data.size(), from + Long.SIZE);
            long ready = 0L;
            for (int index = from; index < to; index++) {
                if (data.escaped(index)) {
                    phases[index] = SmoothColorLookup.encode(
                            coloring.basePhase(data.smoothIterations(index)));
                    ready |= 1L << (index - from);
                }
            }
            escaped[wordIndex] = ready;
        });
        return new BaseColorPhaseCache(phases, escaped, coloring.colorScale());
    }

    private static void forEachWord(int words, ParallelRanges ranges, IntConsumer body) {
        ranges.run(words, (from, to) -> {
            for (int word = from; word < to; word++) body.accept(word);
        });
    }

    public boolean matches(SmoothPaletteColoring coloring) {
        return Double.compare(colorScale, coloring.colorScale()) == 0;
    }

    public int size() { return phases.length; }

    public int gpuWordCount() { return (phases.length + 1) / 2 + (phases.length + 31) / 32; }

    /** Packed uint words avoid requiring native 16-bit or 64-bit shader storage. */
    public void writeGpuWords(java.nio.IntBuffer target) {
        for (int i = 0; i < phases.length; i += 2) {
            target.put(Short.toUnsignedInt(phases[i])
                    | (i + 1 < phases.length ? Short.toUnsignedInt(phases[i + 1]) << 16 : 0));
        }
        for (int i = 0; i < (phases.length + 31) / 32; i++) {
            target.put((int) (escaped[i / 2] >>> ((i & 1) * 32)));
        }
    }

    public void recolorInto(int[] colors, SmoothColorLookup lookup) {
        recolorInto(colors, lookup, ParallelRanges.COMMON_POOL);
    }

    public void recolorInto(int[] colors, SmoothColorLookup lookup, ParallelRanges ranges) {
        int interior = lookup.interiorColor();
        forEachWord(escaped.length, ranges, wordIndex -> {
            int from = wordIndex * Long.SIZE;
            int to = Math.min(phases.length, from + Long.SIZE);
            long ready = escaped[wordIndex];
            for (int index = from; index < to; index++) {
                colors[index] = (ready & 1L << (index - from)) != 0
                        ? lookup.color(phases[index])
                        : interior;
            }
        });
    }
}
