package com.shangin.fractal.controller;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.coloring.SmoothPaletteColoring;
import com.shangin.fractal.export.JuliaVideoGpuDraft;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.gpu.FakeJuliaPreviewRuntime;
import com.shangin.fractal.gpu.GpuCapabilityReport;
import com.shangin.fractal.gpu.GpuJuliaPreviewRequest;
import com.shangin.fractal.gpu.GpuJuliaPreviewResult;
import com.shangin.fractal.gpu.GpuNumericCapability;
import com.shangin.fractal.gpu.GpuRuntimeState;
import com.shangin.fractal.render.FormulaDefinition;
import com.shangin.fractal.render.RenderGrid;
import com.shangin.fractal.render.RenderJob;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class JuliaVideoDraftAccessTest {
    private final FakeJuliaPreviewRuntime runtime = new FakeJuliaPreviewRuntime();
    private final JuliaVideoDraftAccess access = new JuliaVideoDraftAccess(new JuliaVideoGpuDraft.Gpu() {
        @Override public boolean isAvailableSnapshot() {
            return runtime.isUsableSnapshotFor(GpuNumericCapability.FLOAT32);
        }
        @Override public GpuCapabilityReport capabilityReport() { return runtime.capabilityReport(); }
        @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request)
                throws InterruptedException {
            return runtime.renderJuliaPreview(request);
        }
    });

    @Test
    void closingDuringAnExportFrameReturnsAtOnceAndRunsTheCallbackAfterTheFrame() throws Exception {
        runtime.setGated(true);
        var frame = CompletableFuture.supplyAsync(() -> {
            try {
                return access.render(request());
            } catch (InterruptedException interrupted) {
                throw new IllegalStateException(interrupted);
            }
        });
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (runtime.started() == 0) {
            assertTrue(System.nanoTime() < deadline, "The export frame did not start");
            Thread.onSpinWait();
        }
        var closes = new AtomicInteger();
        var closingThread = new AtomicReference<Thread>();
        access.close(() -> {
            closes.incrementAndGet();
            closingThread.set(Thread.currentThread());
        });
        // The owner returned without waiting; the frame still holds the runtime.
        assertEquals(0, closes.get());
        assertFalse(access.isAvailableSnapshot());
        access.close(closes::incrementAndGet);

        runtime.release();
        assertTrue(frame.get(10, TimeUnit.SECONDS).isPresent());
        assertEquals(1, closes.get());
        assertNotSame(Thread.currentThread(), closingThread.get());
        // Later calls never reach the closed runtime.
        assertTrue(access.render(request()).isEmpty());
        assertEquals(GpuRuntimeState.UNAVAILABLE, access.capabilityReport().state());
        assertEquals(1, runtime.calls());
    }

    @Test
    void capabilityQueriesReleaseTheRuntimeAndCannotReopenClosedAccess() {
        assertEquals(GpuRuntimeState.AVAILABLE, access.capabilityReport().state());
        runtime.setAvailable(false);
        assertFalse(access.isAvailableSnapshot());
        assertEquals(GpuRuntimeState.UNAVAILABLE, access.capabilityReport().state());

        var closes = new AtomicInteger();
        access.close(closes::incrementAndGet);
        assertEquals(1, closes.get());
        runtime.setAvailable(true);
        assertEquals(GpuRuntimeState.UNAVAILABLE, access.capabilityReport().state());
        assertFalse(access.isAvailableSnapshot());
    }

    @Test
    void closingWithoutAFrameRunsTheCallbackAtOnce() {
        var closes = new AtomicInteger();
        assertTrue(access.isAvailableSnapshot());
        access.close(closes::incrementAndGet);
        assertEquals(1, closes.get());
        assertFalse(access.isAvailableSnapshot());
    }

    private static GpuJuliaPreviewRequest request() {
        var job = new RenderJob(FormulaDefinition.forPreset(FractalPreset.JULIA, OrbitTrap.NONE),
                FractalPreset.JULIA.defaultViewport(), 16, 12, 100);
        return new GpuJuliaPreviewRequest(job, RenderGrid.from(job.viewport(), 16, 12),
                new SmoothPaletteColoring(PalettePreset.ICE.palette()), new int[16 * 12]);
    }
}
