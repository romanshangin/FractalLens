package com.shangin.fractal.render;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PaletteEdgeThresholds;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.coloring.SmoothPaletteColoring;
import com.shangin.fractal.export.InteractiveAntialiasService;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.formula.FractalSample;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.MandelbrotPerturbationRenderBackend.PreciseSampler;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Workloads and tile samplers shared by the interleaved deep-orbit benchmark and its tests. */
final class DeepInterleavedWorkloads {
    static final List<String> IDS = List.of("glitch-aa", "tip-base", "short-aa", "bla-base", "glitch-base");

    private DeepInterleavedWorkloads() {}

    /** Pixels of one tile in raster order with the side of each pixel's sample grid. */
    record Tile(int[] x, int[] y, int[] gridSize, int sampleCount) {}

    record Workload(String id, RenderJob job, List<Tile> tiles) {
        long sampleCount() { return tiles.stream().mapToLong(Tile::sampleCount).sum(); }
    }

    static Workload create(String id, int width, int height) throws Exception {
        return switch (id) {
            case "glitch-aa" -> antialiasing(id, fixture("deep-glitch-aa", width, height));
            // Odd dimensions put a pixel column exactly on c = -2, whose escape decisions the primary
            // reference cannot settle, so it needs recovery references and exact iteration.
            case "tip-base" -> fixedGrid(id, mandelbrot("-2", "0", "1e-30", width | 1, height | 1, 2688), 1);
            case "short-aa" -> fixedGrid(id, mandelbrot("0.26", "0", "1e-13", width, height, 2488), 2);
            case "bla-base" -> fixedGrid(id, fixture("deep-bla", width, height), 1);
            case "glitch-base" -> fixedGrid(id, fixture("deep-glitch", width, height), 1);
            default -> throw new IllegalArgumentException("Unknown workload: " + id);
        };
    }

    static RenderJob mandelbrot(String real, String imaginary, String scale, int width, int height, int cap) {
        return new RenderJob(FormulaDefinition.forPreset(FractalPreset.MANDELBROT, OrbitTrap.NONE),
                new Viewport(real, imaginary, scale), width, height, cap);
    }

    private static RenderJob fixture(String id, int width, int height) {
        return BaselineFixtures.matrix(width, height).stream().filter(f -> f.id().equals(id))
                .findFirst().orElseThrow().steps().getFirst().job();
    }

    private static Workload fixedGrid(String id, RenderJob job, int gridSize) {
        List<Tile> tiles = new ArrayList<>();
        for (RenderRegion region : MandelbrotPerturbationRenderBackend.orderedTiles(job)) {
            List<int[]> pixels = new ArrayList<>();
            for (int y = region.y(); y < region.y() + region.height(); y++) {
                for (int x = region.x(); x < region.x() + region.width(); x++) {
                    pixels.add(new int[]{x, y, gridSize});
                }
            }
            tiles.add(tile(pixels));
        }
        return new Workload(id, job, List.copyOf(tiles));
    }

    /** The candidates, sample grids and tile order of the production deep AA pass with the ICE palette. */
    private static Workload antialiasing(String id, RenderJob job) throws Exception {
        RenderFrame frame = RenderFrame.create(job);
        try (MandelbrotPerturbationRenderBackend backend = new MandelbrotPerturbationRenderBackend()) {
            backend.render(frame, () -> false, ignored -> {}, null);
        }
        SamplePlane data = frame.samplePlane();
        SmoothPaletteColoring coloring = new SmoothPaletteColoring(PalettePreset.ICE.palette());
        double threshold = PaletteEdgeThresholds.phaseThreshold(coloring.palette(), true);
        Method strength = antialiasMethod("phaseEdgeStrength");
        Method gridSize = antialiasMethod("deepSampleGridSize");
        List<Tile> tiles = new ArrayList<>();
        for (Object entry : (List<?>) antialiasMethod("orderedTiles").invoke(
                null, frame, RefinedPixelSnapshot.empty(job.width(), job.height()))) {
            RenderRegion region = (RenderRegion) entry;
            List<int[]> pixels = new ArrayList<>();
            for (int y = region.y(); y < region.y() + region.height(); y++) {
                for (int x = region.x(); x < region.x() + region.width(); x++) {
                    if ((float) (double) strength.invoke(null, data, coloring, x, y) > threshold) {
                        pixels.add(new int[]{x, y, (int) gridSize.invoke(null, data, x, y)});
                    }
                }
            }
            tiles.add(tile(pixels));
        }
        return new Workload(id, job, List.copyOf(tiles));
    }

    private static Tile tile(List<int[]> pixels) {
        return new Tile(pixels.stream().mapToInt(p -> p[0]).toArray(), pixels.stream().mapToInt(p -> p[1]).toArray(),
                pixels.stream().mapToInt(p -> p[2]).toArray(), pixels.stream().mapToInt(p -> p[2] * p[2]).sum());
    }

    private static Method antialiasMethod(String name) {
        Method method = Arrays.stream(InteractiveAntialiasService.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(name)).findFirst().orElseThrow();
        method.setAccessible(true);
        return method;
    }

    /** Walks the sample coordinates of a tile with the decimal arithmetic of the production AA pass. */
    static final class Cursor {
        private final Tile tile;
        private final PreciseRenderGrid grid;
        private int pixel = -1;
        private int subsample;
        private int subsamples;
        private BigDecimal centerReal;
        private BigDecimal centerImaginary;
        int index = -1;
        BigDecimal real;
        BigDecimal imaginary;

        Cursor(Tile tile, PreciseRenderGrid grid) {
            this.tile = tile;
            this.grid = grid;
        }

        boolean next() {
            if (++subsample >= subsamples) {
                if (pixel + 1 >= tile.x().length) {
                    return false;
                }
                pixel++;
                subsample = 0;
                subsamples = tile.gridSize()[pixel] * tile.gridSize()[pixel];
                centerReal = grid.realAt(tile.x()[pixel]);
                centerImaginary = grid.imaginaryAt(tile.y()[pixel]);
            }
            int side = tile.gridSize()[pixel];
            double offsetX = ((subsample % side + 0.5) / side) - 0.5;
            double offsetY = ((subsample / side + 0.5) / side) - 0.5;
            real = centerReal.add(grid.realStep().multiply(BigDecimal.valueOf(offsetX), grid.mathContext()),
                    grid.mathContext());
            imaginary = centerImaginary.subtract(
                    grid.imaginaryStep().multiply(BigDecimal.valueOf(offsetY), grid.mathContext()),
                    grid.mathContext());
            index++;
            return true;
        }
    }

    /** Samples a tile with the production sampler. Returns null when cancelled. */
    static FractalSample[] sampleScalar(Tile tile, PreciseRenderGrid grid, PreciseSampler sampler,
                                        BooleanSupplier cancelled) {
        FractalSample[] samples = new FractalSample[tile.sampleCount()];
        Cursor cursor = new Cursor(tile, grid);
        while (cursor.next()) {
            if (cancelled.getAsBoolean()) {
                return null;
            }
            FractalSample sample = sampler.sample(cursor.real, cursor.imaginary, cancelled);
            if (sample == null) {
                return null;
            }
            samples[cursor.index] = sample;
        }
        return samples;
    }

    /**
     * Samples a tile as {@link PreciseSampler#sample} does, except that primary scalar orbits run
     * through the interleaved kernel.
     */
    static class InterleavedTile implements DeepInterleavedOrbitKernel.Source, DeepInterleavedOrbitKernel.Sink {
        private final Tile tile;
        private final PreciseRenderGrid grid;
        private final PreciseSampler sampler;
        private final DeepOrbitAccess.SamplerState state;
        private final BooleanSupplier cancelled;
        private final Cursor cursor;
        private final FractalSample[] samples;
        private final BigDecimal[] reals;
        private final BigDecimal[] imaginaries;
        private double deltaReal;
        private double deltaImaginary;
        private boolean onReference;
        private boolean stopped;

        InterleavedTile(Tile tile, PreciseRenderGrid grid, PreciseSampler sampler,
                        DeepOrbitAccess.SamplerState state, BooleanSupplier cancelled) {
            this.tile = tile;
            this.grid = grid;
            this.sampler = sampler;
            this.state = state;
            this.cancelled = cancelled;
            cursor = new Cursor(tile, grid);
            samples = new FractalSample[tile.sampleCount()];
            reals = new BigDecimal[tile.sampleCount()];
            imaginaries = new BigDecimal[tile.sampleCount()];
        }

        /** Returns null when cancelled. */
        FractalSample[] sample(DeepInterleavedOrbitKernel kernel) {
            if (state.hasBlaTable()) {
                return sampleScalar(tile, grid, sampler, cancelled);
            }
            boolean complete = kernel.run(state.primary(), false, state.job().maxIterations(), this, this, cancelled);
            return complete && !stopped ? samples : null;
        }

        @Override
        public boolean advance() {
            while (!stopped && cursor.next()) {
                if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                    stopped = true;
                    break;
                }
                BigDecimal real = cursor.real;
                BigDecimal imaginary = cursor.imaginary;
                BigDecimal exactReal = real.subtract(state.primary().cReal(), state.mathContext());
                BigDecimal exactImaginary = imaginary.subtract(state.primary().cImaginary(), state.mathContext());
                deltaReal = exactReal.doubleValue();
                deltaImaginary = exactImaginary.doubleValue();
                if (DeepOrbitAccess.losesPixelResolution(exactReal, deltaReal, state.realStep())
                        || DeepOrbitAccess.losesPixelResolution(
                                exactImaginary, deltaImaginary, state.imaginaryStep())) {
                    stopped = !store(cursor.index, sampler.sample(real, imaginary, cancelled));
                    continue;
                }
                if (MandelbrotPerturbationRenderBackend.isSafelyInsideKnownInterior(
                        state.primary().cReal().doubleValue() + deltaReal,
                        state.primary().cImaginary().doubleValue() + deltaImaginary)) {
                    store(cursor.index, new FractalSample(state.job().maxIterations(), false, 0.0, 0.0));
                    continue;
                }
                onReference = exactReal.signum() == 0 && exactImaginary.signum() == 0;
                reals[cursor.index] = real;
                imaginaries[cursor.index] = imaginary;
                return true;
            }
            return false;
        }

        @Override public int index() { return cursor.index; }
        @Override public double deltaCReal() { return deltaReal; }
        @Override public double deltaCImaginary() { return deltaImaginary; }
        @Override public boolean onReference() { return onReference; }

        @Override
        public boolean accept(int index, boolean reliable, int iterations, boolean escaped,
                              double zr, double zi, int rebases) {
            return store(index, reliable ? new FractalSample(iterations, escaped, zr, zi) : recover(index));
        }

        /** The production order after an unreliable primary result: lattice reference, then exact iteration. */
        private FractalSample recover(int index) {
            BigDecimal real = reals[index];
            BigDecimal imaginary = imaginaries[index];
            double fromPrimaryReal = real.subtract(state.primary().cReal(), state.mathContext()).doubleValue();
            double fromPrimaryImaginary = imaginary.subtract(
                    state.primary().cImaginary(), state.mathContext()).doubleValue();
            Object reference = state.recovery().reference(fromPrimaryReal, fromPrimaryImaginary, cancelled);
            if (reference != null) {
                Object result = DeepOrbitAccess.perturbFromRecovery(reference, real, imaginary, state, cancelled);
                if (DeepOrbitAccess.reliable(result)) {
                    return DeepOrbitAccess.sample(result);
                }
            }
            return DeepOrbitAccess.highPrecision(real, imaginary, state, cancelled);
        }

        private boolean store(int index, FractalSample sample) {
            samples[index] = sample;
            return sample != null;
        }

        FractalSample[] samples() { return samples; }
    }

    /** Equal iterations, escape flag and bits of z, which determine every derived value. */
    static boolean identical(FractalSample expected, FractalSample actual) {
        return expected.iterations() == actual.iterations() && expected.escaped() == actual.escaped()
                && Double.doubleToRawLongBits(expected.zr()) == Double.doubleToRawLongBits(actual.zr())
                && Double.doubleToRawLongBits(expected.zi()) == Double.doubleToRawLongBits(actual.zi())
                && expected.smoothingPower() == actual.smoothingPower()
                && Double.compare(expected.orbitTrapDistance(), actual.orbitTrapDistance()) == 0
                && expected.convergence().equals(actual.convergence());
    }
}
