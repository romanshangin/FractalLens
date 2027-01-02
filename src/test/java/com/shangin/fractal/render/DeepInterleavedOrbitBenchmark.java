package com.shangin.fractal.render;

import com.shangin.fractal.formula.FractalSample;
import com.shangin.fractal.render.DeepInterleavedWorkloads.InterleavedTile;
import com.shangin.fractal.render.DeepInterleavedWorkloads.Tile;
import com.shangin.fractal.render.DeepInterleavedWorkloads.Workload;

import javax.management.JMException;
import javax.management.ObjectName;
import java.io.PrintWriter;
import java.lang.management.ManagementFactory;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/**
 * Headless sampling passes for the interleaved deep-orbit screen. One JVM measures one variant.
 * With {@code deepInterleave.mode=verify} it instead compares every primary call and final sample
 * of both lane counts with the production scalar loop.
 */
public final class DeepInterleavedOrbitBenchmark {
    private static final int WORKERS = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);

    private DeepInterleavedOrbitBenchmark() {}

    private enum Variant {
        scalar(0), repeat(0), lanes2(2), lanes4(4);

        final int lanes;

        Variant(int lanes) { this.lanes = lanes; }
    }

    public static void main(String[] args) throws Exception {
        String[] size = System.getProperty("deepInterleave.size", "480x270").split("x");
        List<Workload> workloads = new ArrayList<>();
        ExecutorService workers = Executors.newFixedThreadPool(WORKERS, runnable -> {
            Thread thread = new Thread(runnable, "deep-interleave");
            thread.setDaemon(true);
            return thread;
        });
        Path lockPath = Path.of(System.getProperty("java.io.tmpdir"), "fractallens-baseline-benchmark.lock");
        try (var channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.tryLock()) {
            if (lock == null) throw new IllegalStateException("Another baseline benchmark is running");
            for (String id : System.getProperty("deepInterleave.workloads",
                    String.join(",", DeepInterleavedWorkloads.IDS)).split(",")) {
                workloads.add(DeepInterleavedWorkloads.create(
                        id, Integer.parseInt(size[0]), Integer.parseInt(size[1])));
            }
            if (System.getProperty("deepInterleave.mode", "time").equals("verify")) {
                for (Workload workload : workloads) verify(workload, workers);
            } else {
                time(workloads, workers);
            }
        } finally {
            workers.shutdownNow();
        }
    }

    private static void time(List<Workload> workloads, ExecutorService workers) throws Exception {
        Variant variant = Variant.valueOf(System.getProperty("deepInterleave.variant", "scalar"));
        int warmups = Integer.getInteger("deepInterleave.warmups", 1);
        int samples = Integer.getInteger("deepInterleave.samples", 3);
        int cancelTrials = Integer.getInteger("deepInterleave.cancelTrials", 0);
        Path output = Path.of(System.getProperty("deepInterleave.output"));
        try (var csv = new PrintWriter(Files.newBufferedWriter(output, StandardOpenOption.CREATE_NEW))) {
            csv.println("workload,width,height,variant,phase,run,pass_ms,first_tile_ms,cancel_tail_ms,completed_tiles,"
                    + "tiles,samples,fingerprint,allocated_bytes,gc_ms");
            for (Workload workload : workloads) {
                for (int run = -warmups - 1; run < samples; run++) {
                    write(csv, workload, variant, run < -warmups ? "cold" : run < 0 ? "warmup" : "sample", run,
                            pass(workload, variant, workers, 0));
                }
                if (workload.id().equals("glitch-aa")) {
                    for (int trial = 0; trial < cancelTrials; trial++) {
                        write(csv, workload, variant, "cancel_first", trial, pass(workload, variant, workers, 1));
                        write(csv, workload, variant, "cancel_half", trial,
                                pass(workload, variant, workers, workload.tiles().size() / 2));
                    }
                }
            }
            if (csv.checkError()) throw new java.io.IOException("Failed to write samples");
        }
    }

    private static void write(PrintWriter csv, Workload workload, Variant variant, String phase, int run, Pass pass) {
        csv.printf(Locale.ROOT, "%s,%d,%d,%s,%s,%d,%.6f,%.6f,%.6f,%d,%d,%d,%016x,%d,%d%n",
                workload.id(), workload.job().width(), workload.job().height(), variant, phase, run,
                pass.nanos() / 1e6, pass.firstTile() / 1e6, pass.cancelTail() < 0 ? -1.0 : pass.cancelTail() / 1e6,
                pass.completedTiles(), workload.tiles().size(), workload.sampleCount(),
                pass.cancelTail() < 0 ? fingerprint(pass.results()) : 0L, pass.allocatedBytes(), pass.gcMillis());
        csv.flush();
    }

    record Pass(FractalSample[][] results, long nanos, long firstTile, long cancelTail, int completedTiles,
                long allocatedBytes, long gcMillis) {}

    /** One sampling pass. A positive {@code cancelAfterTiles} cancels it once that many tiles are complete. */
    private static Pass pass(Workload workload, Variant variant, ExecutorService workers, int cancelAfterTiles)
            throws Exception {
        PreciseRenderGrid grid = workload.job().preciseGrid();
        FractalSample[][] results = new FractalSample[workload.tiles().size()][];
        // The same generation test as the production AA service.
        AtomicLong generation = new AtomicLong();
        BooleanSupplier cancelled = () -> generation.get() != 0L || Thread.currentThread().isInterrupted();
        AtomicLong first = new AtomicLong(-1L);
        AtomicLong cancelledAt = new AtomicLong(-1L);
        AtomicInteger completed = new AtomicInteger();
        DeepInterleavedOrbitKernel kernel = variant.lanes == 0 ? null : new DeepInterleavedOrbitKernel(variant.lanes);
        long gcBefore = BaselineBenchmark.gcMillis();
        long allocatedBefore = allocatedBytes();
        long start = System.nanoTime();
        var sampler = MandelbrotPerturbationRenderBackend.createPreciseSampler(workload.job(), cancelled).orElseThrow();
        DeepOrbitAccess.SamplerState state = kernel == null ? null : DeepOrbitAccess.SamplerState.of(sampler);
        List<Future<?>> tasks = new ArrayList<>();
        for (int index = 0; index < results.length; index++) {
            int tileIndex = index;
            tasks.add(workers.submit(() -> {
                if (cancelled.getAsBoolean()) return;
                Tile tile = workload.tiles().get(tileIndex);
                FractalSample[] samples = kernel == null
                        ? DeepInterleavedWorkloads.sampleScalar(tile, grid, sampler, cancelled)
                        : new InterleavedTile(tile, grid, sampler, state, cancelled).sample(kernel);
                if (samples == null || cancelled.getAsBoolean()) return;
                results[tileIndex] = samples;
                // A tile without samples says nothing about the latency of sampled work.
                if (samples.length > 0) first.compareAndSet(-1L, System.nanoTime());
                if (completed.incrementAndGet() == cancelAfterTiles) {
                    cancelledAt.set(System.nanoTime());
                    generation.incrementAndGet();
                }
            }));
        }
        for (Future<?> task : tasks) task.get();
        long end = System.nanoTime();
        return new Pass(results, end - start, first.get() - start,
                cancelAfterTiles == 0 ? -1L : end - cancelledAt.get(), completed.get(),
                allocatedBytes() - allocatedBefore, BaselineBenchmark.gcMillis() - gcBefore);
    }

    /** Read as an attribute because this module does not require {@code jdk.management}. */
    private static long allocatedBytes() throws JMException {
        return (long) ManagementFactory.getPlatformMBeanServer().getAttribute(
                new ObjectName(ManagementFactory.THREAD_MXBEAN_NAME), "TotalThreadAllocatedBytes");
    }

    private static long fingerprint(FractalSample[][] results) {
        long hash = 0xcbf29ce484222325L;
        for (FractalSample[] tile : results) {
            for (FractalSample sample : tile) {
                hash = (hash ^ sample.iterations()) * 0x100000001b3L;
                hash = (hash ^ (sample.escaped() ? 1 : 0)) * 0x100000001b3L;
                hash = (hash ^ Double.doubleToRawLongBits(sample.zr())) * 0x100000001b3L;
                hash = (hash ^ Double.doubleToRawLongBits(sample.zi())) * 0x100000001b3L;
            }
        }
        return hash;
    }

    /** Totals of one verified workload, equal for the scalar loop and both lane counts. */
    record Verification(long samples, long primaryCalls, long iterations, long rebases, long unreliable,
                        long escaped, long recoveryReferences, boolean blaTable) {}

    static Verification verify(Workload workload, ExecutorService workers) throws Exception {
        PreciseRenderGrid grid = workload.job().preciseGrid();
        BooleanSupplier never = () -> false;
        var scalarSampler = MandelbrotPerturbationRenderBackend.createPreciseSampler(workload.job(), never).orElseThrow();
        Verification previous = null;
        for (int lanes : new int[]{2, 4}) {
            var sampler = MandelbrotPerturbationRenderBackend.createPreciseSampler(workload.job(), never).orElseThrow();
            var state = DeepOrbitAccess.SamplerState.of(sampler);
            DeepInterleavedOrbitKernel kernel = new DeepInterleavedOrbitKernel(lanes);
            AtomicLong[] totals = new AtomicLong[5];
            for (int i = 0; i < totals.length; i++) totals[i] = new AtomicLong();
            List<Future<?>> tasks = new ArrayList<>();
            for (Tile tile : workload.tiles()) {
                tasks.add(workers.submit(() -> {
                    FractalSample[] actual = new ComparedTile(
                            workload, tile, grid, sampler, state, totals).sample(kernel);
                    FractalSample[] expected = DeepInterleavedWorkloads.sampleScalar(tile, grid, scalarSampler, never);
                    for (int i = 0; i < expected.length; i++) {
                        if (!DeepInterleavedWorkloads.identical(expected[i], actual[i])) {
                            throw new AssertionError(workload.id() + " lanes " + lanes + " sample " + i
                                    + ": expected " + expected[i] + " but was " + actual[i]);
                        }
                    }
                }));
            }
            for (Future<?> task : tasks) task.get();
            Verification current = new Verification(workload.sampleCount(), totals[0].get(), totals[1].get(),
                    totals[2].get(), totals[3].get(), totals[4].get(), sampler.recoveryReferenceBuildCount(),
                    state.hasBlaTable());
            if (previous != null && (previous.primaryCalls() != current.primaryCalls()
                    || previous.iterations() != current.iterations())) {
                throw new AssertionError("Lane counts did different work");
            }
            previous = current;
        }
        System.out.println("Verified " + workload.id() + " " + workload.job().width() + "x" + workload.job().height()
                + " " + previous);
        return previous;
    }

    /** Compares every primary result with the production scalar loop before recovery. */
    private static final class ComparedTile extends InterleavedTile {
        private final Workload workload;
        private final DeepOrbitAccess.SamplerState state;
        private final AtomicLong[] totals;
        private final double[][] inputs;
        private final boolean[] onReference;

        ComparedTile(Workload workload, Tile tile, PreciseRenderGrid grid,
                     MandelbrotPerturbationRenderBackend.PreciseSampler sampler,
                     DeepOrbitAccess.SamplerState state, AtomicLong[] totals) {
            super(tile, grid, sampler, state, () -> false);
            this.workload = workload;
            this.state = state;
            this.totals = totals;
            inputs = new double[tile.sampleCount()][];
            onReference = new boolean[tile.sampleCount()];
        }

        @Override
        public boolean advance() {
            if (!super.advance()) return false;
            inputs[index()] = new double[]{deltaCReal(), deltaCImaginary()};
            onReference[index()] = onReference();
            return true;
        }

        @Override
        public boolean accept(int index, boolean reliable, int iterations, boolean escaped,
                              double zr, double zi, int rebases) {
            Object expected = DeepOrbitAccess.perturbScalar(state.primary(), inputs[index][0], inputs[index][1],
                    onReference[index], false, workload.job().maxIterations(), () -> false);
            FractalSample sample = DeepOrbitAccess.sample(expected);
            if (DeepOrbitAccess.reliable(expected) != reliable || DeepOrbitAccess.iterations(expected) != iterations
                    || DeepOrbitAccess.rebases(expected) != rebases
                    || reliable && !DeepInterleavedWorkloads.identical(
                            sample, new FractalSample(iterations, escaped, zr, zi))) {
                throw new AssertionError(workload.id() + " primary orbit " + index + ": expected " + expected
                        + " but was " + reliable + " " + iterations + " " + escaped + " " + zr + " " + zi + " " + rebases);
            }
            totals[0].incrementAndGet();
            totals[1].addAndGet(iterations);
            totals[2].addAndGet(rebases);
            if (!reliable) totals[3].incrementAndGet();
            if (escaped) totals[4].incrementAndGet();
            return super.accept(index, reliable, iterations, escaped, zr, zi, rebases);
        }
    }
}
