package com.shangin.fractal.render;

import com.shangin.fractal.formula.FractalSample;
import com.shangin.fractal.render.DeepInterleavedWorkloads.InterleavedTile;
import com.shangin.fractal.render.DeepInterleavedWorkloads.Tile;
import com.shangin.fractal.render.DeepInterleavedWorkloads.Workload;
import com.shangin.fractal.render.DeepOrbitAccess.Reference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Compares the benchmark-only interleaved kernel with the production scalar perturbation loop. */
class DeepInterleavedOrbitKernelTest {
    private static final BooleanSupplier NEVER = () -> false;
    private static final RenderJob GLITCH = DeepInterleavedWorkloads.mandelbrot(
            "-0.8317528516858322713653476366999", "0.207813754242134522471317257011028", "1.6e-13", 65, 33, 2488);
    private static final RenderJob TIP = DeepInterleavedWorkloads.mandelbrot("-2", "0", "1e-30", 65, 33, 2688);

    private record Orbit(double real, double imaginary, boolean onReference) {}

    private record Result(boolean reliable, int iterations, boolean escaped, long zr, long zi, int rebases) {
        static Result of(boolean reliable, int iterations, boolean escaped, double zr, double zi, int rebases) {
            // The scalar loop returns no sample for an unreliable orbit.
            return reliable ? new Result(true, iterations, escaped, Double.doubleToRawLongBits(zr),
                    Double.doubleToRawLongBits(zi), rebases) : new Result(false, iterations, false, 0, 0, rebases);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 31, 32, 33, 180, 1700, 2488})
    void matchesTheScalarLoopForEveryCapAndBoundRequirement(int cap) {
        Reference reference = Reference.create(GLITCH);
        List<Orbit> orbits = orbits(GLITCH, reference);
        for (boolean requireErrorBound : new boolean[]{false, true}) {
            List<Result> results = assertMatchesScalar(reference, orbits, requireErrorBound, cap);
            if (cap == 2488 && !requireErrorBound) {
                assertTrue(results.stream().anyMatch(r -> r.rebases() > 0), "the fixture must rebase");
                assertTrue(results.stream().anyMatch(Result::escaped), "the fixture must escape");
            }
            if (cap == 2488 && requireErrorBound) {
                // Only the reference point itself has no error that could grow.
                assertEquals(1, results.stream().filter(Result::reliable).count(),
                        "every other orbit must lose its error bound");
            }
        }
    }

    @Test
    void glitchesAndTheReferenceEndStopOrbitsInsideTheLanes() {
        Reference reference = Reference.create(GLITCH);
        List<Orbit> orbits = orbits(GLITCH, reference);
        int prefixEnd = assertMatchesScalar(reference, orbits, true, 2488).stream()
                .filter(r -> !r.reliable()).mapToInt(Result::iterations).max().orElseThrow();

        List<Result> glitched = assertMatchesScalar(reference.altered(9e5, reference.lastValidIteration()),
                orbits, false, 2488);
        assertTrue(glitched.stream().anyMatch(r -> !r.reliable() && r.iterations() > prefixEnd),
                "a glitch must end an orbit in the lanes");

        int end = prefixEnd + 101;
        List<Result> ended = assertMatchesScalar(reference.altered(1.0, end), orbits, false, 2488);
        assertTrue(ended.stream().anyMatch(r -> !r.reliable() && r.iterations() >= end),
                "the reference end must stop an orbit in the lanes");
        assertMatchesScalar(reference.altered(1.0, 20), orbits, false, 2488);
    }

    @Test
    void settlesDecisionsNearTheRadiusLikeTheScalarLoop() {
        Reference tip = Reference.create(TIP);
        List<Orbit> orbits = orbits(TIP, tip);
        assertTrue(orbits.stream().anyMatch(Orbit::onReference), "the fixture must contain the reference point");
        List<Result> results = assertMatchesScalar(tip, orbits, false, 2688);
        assertTrue(results.stream().anyMatch(r -> !r.reliable()), "the fixture must leave escapes uncertain");
        assertMatchesScalar(tip, orbits, true, 2688);
    }

    @Test
    void interiorOrbitsReachTheCapAndEveryBatchSizeCompletes() {
        RenderJob interior = DeepInterleavedWorkloads.mandelbrot("-1.7548776662466927", "0", "1e-13", 9, 5, 2000);
        Reference reference = Reference.create(interior);
        List<Orbit> orbits = orbits(interior, reference);
        assertTrue(assertMatchesScalar(reference, orbits, false, 2000).stream()
                .allMatch(r -> r.reliable() && !r.escaped() && r.iterations() == 2000));
        for (int count = 0; count <= 9; count++) {
            assertMatchesScalar(reference, orbits.subList(0, count), false, 2000);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"glitch-aa", "tip-base", "short-aa", "bla-base", "glitch-base"})
    void tileSamplesMatchTheProductionSampler(String id) throws Exception {
        Workload workload = DeepInterleavedWorkloads.create(id, 128, 72);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            var totals = DeepInterleavedOrbitBenchmark.verify(workload, workers);
            assertEquals(id.equals("bla-base"), totals.blaTable());
            if (totals.blaTable()) assertEquals(0, totals.primaryCalls());
            else assertTrue(totals.primaryCalls() > 0);
            if (id.equals("tip-base")) {
                assertTrue(totals.unreliable() > 0);
                assertTrue(totals.recoveryReferences() > 0, "the fixture must build recovery references");
            }
            if (id.equals("short-aa")) {
                assertEquals(0, totals.unreliable());
                assertTrue(totals.iterations() < 100 * totals.primaryCalls());
            }
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void scaledDeltasUseTheProductionSampler() {
        RenderJob job = DeepInterleavedWorkloads.mandelbrot("2", "0", "1e-400", 9, 5, 137);
        Tile tile = new Tile(new int[]{0, 4, 8, 3}, new int[]{0, 2, 4, 1}, new int[]{1, 2, 1, 2}, 10);
        var sampler = MandelbrotPerturbationRenderBackend.createPreciseSampler(job, NEVER).orElseThrow();
        FractalSample[] expected = DeepInterleavedWorkloads.sampleScalar(tile, job.preciseGrid(), sampler, NEVER);
        FractalSample[] actual = new InterleavedTile(tile, job.preciseGrid(), sampler,
                DeepOrbitAccess.SamplerState.of(sampler), NEVER).sample(new DeepInterleavedOrbitKernel(4));
        for (int i = 0; i < expected.length; i++) {
            assertTrue(DeepInterleavedWorkloads.identical(expected[i], actual[i]), "sample " + i);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 4})
    void cancellationStopsAtTheNextPollAndReportsOnlyExactOrbits(int lanes) {
        Reference reference = Reference.create(GLITCH);
        List<Orbit> orbits = orbits(GLITCH, reference).subList(0, 24);
        List<Result> expected = scalar(reference, orbits, false, 2488);
        AtomicInteger polls = new AtomicInteger();
        assertTrue(run(lanes, reference, orbits, false, 2488, () -> polls.incrementAndGet() < 0, new Result[24]));
        int total = polls.get();
        int longest = expected.stream().mapToInt(Result::iterations).max().orElseThrow();
        assertTrue(total >= longest / 32, "every 32 steps must poll");
        for (int allowed = 0; allowed < total; allowed += 7) {
            polls.set(0);
            int limit = allowed;
            Result[] results = new Result[orbits.size()];
            assertFalse(run(lanes, reference, orbits, false, 2488,
                    () -> polls.incrementAndGet() > limit, results), "cancelled at poll " + limit);
            assertEquals(limit + 1, polls.get(), "no work may follow the cancelled poll");
            for (int i = 0; i < results.length; i++) {
                if (results[i] != null) assertEquals(expected.get(i), results[i], "orbit " + i);
            }
        }
    }

    @Test
    void interruptionAndACancelledTileReturnNoSamples() {
        Reference reference = Reference.create(GLITCH);
        List<Orbit> orbits = orbits(GLITCH, reference).subList(0, 8);
        Thread.currentThread().interrupt();
        try {
            assertFalse(run(4, reference, orbits, false, 2488, NEVER, new Result[8]));
        } finally {
            assertTrue(Thread.interrupted(), "the interrupt must stay set");
        }
        Tile tile = new Tile(new int[]{0, 30, 64}, new int[]{0, 16, 32}, new int[]{4, 4, 4}, 48);
        var sampler = MandelbrotPerturbationRenderBackend.createPreciseSampler(GLITCH, NEVER).orElseThrow();
        AtomicInteger polls = new AtomicInteger();
        assertNull(new InterleavedTile(tile, GLITCH.preciseGrid(), sampler, DeepOrbitAccess.SamplerState.of(sampler),
                () -> polls.incrementAndGet() > 200).sample(new DeepInterleavedOrbitKernel(4)));
    }

    private static List<Orbit> orbits(RenderJob job, Reference reference) {
        PreciseRenderGrid grid = job.preciseGrid();
        List<Orbit> orbits = new ArrayList<>();
        for (int y = 0; y < job.height(); y++) {
            for (int x = 0; x < job.width(); x++) {
                var real = grid.realAt(x).subtract(reference.cReal(), grid.mathContext());
                var imaginary = grid.imaginaryAt(y).subtract(reference.cImaginary(), grid.mathContext());
                orbits.add(new Orbit(real.doubleValue(), imaginary.doubleValue(),
                        real.signum() == 0 && imaginary.signum() == 0));
            }
        }
        return orbits;
    }

    private static List<Result> assertMatchesScalar(Reference reference, List<Orbit> orbits,
                                                    boolean requireErrorBound, int cap) {
        List<Result> expected = scalar(reference, orbits, requireErrorBound, cap);
        for (int lanes : new int[]{2, 4}) {
            Result[] actual = new Result[orbits.size()];
            assertTrue(run(lanes, reference, orbits, requireErrorBound, cap, NEVER, actual));
            for (int i = 0; i < actual.length; i++) {
                assertEquals(expected.get(i), actual[i], lanes + " lanes, cap " + cap + ", orbit " + i);
            }
        }
        return expected;
    }

    private static List<Result> scalar(Reference reference, List<Orbit> orbits, boolean requireErrorBound, int cap) {
        return orbits.stream().map(orbit -> {
            Object result = DeepOrbitAccess.perturbScalar(reference, orbit.real(), orbit.imaginary(),
                    orbit.onReference(), requireErrorBound, cap, NEVER);
            FractalSample sample = DeepOrbitAccess.sample(result);
            return Result.of(DeepOrbitAccess.reliable(result), DeepOrbitAccess.iterations(result),
                    sample != null && sample.escaped(), sample == null ? 0 : sample.zr(),
                    sample == null ? 0 : sample.zi(), DeepOrbitAccess.rebases(result));
        }).toList();
    }

    private static boolean run(int lanes, Reference reference, List<Orbit> orbits, boolean requireErrorBound,
                               int cap, BooleanSupplier cancelled, Result[] results) {
        var source = new DeepInterleavedOrbitKernel.Source() {
            private int index = -1;

            @Override public boolean advance() {
                if (index + 1 >= orbits.size()) return false;
                index++;
                return true;
            }
            @Override public int index() { return index; }
            @Override public double deltaCReal() { return orbits.get(index).real(); }
            @Override public double deltaCImaginary() { return orbits.get(index).imaginary(); }
            @Override public boolean onReference() { return orbits.get(index).onReference(); }
        };
        return new DeepInterleavedOrbitKernel(lanes).run(reference, requireErrorBound, cap, source,
                (index, reliable, iterations, escaped, zr, zi, rebases) -> {
                    assertNull(results[index], "an orbit must be reported once");
                    results[index] = Result.of(reliable, iterations, escaped, zr, zi, rebases);
                    return true;
                }, cancelled);
    }
}
