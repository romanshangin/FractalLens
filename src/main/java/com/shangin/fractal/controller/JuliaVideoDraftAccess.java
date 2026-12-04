package com.shangin.fractal.controller;

import com.shangin.fractal.export.JuliaVideoGpuDraft;
import com.shangin.fractal.gpu.GpuCapabilityReport;
import com.shangin.fractal.gpu.GpuJuliaPreviewRequest;
import com.shangin.fractal.gpu.GpuJuliaPreviewResult;

import java.util.Objects;
import java.util.Optional;

/**
 * The render service's GPU as Fast GPU draft exports use it. Export threads call the shared
 * runtime outside {@link JuliaGpuRenderer}, so the controller cannot tell from that renderer
 * alone whether closing the service would wait for a GPU frame. This access counts the calls in
 * progress: {@link #close} never waits for them and runs its callback once the last one returns.
 */
final class JuliaVideoDraftAccess implements JuliaVideoGpuDraft.Gpu {
    private final JuliaVideoGpuDraft.Gpu gpu;
    private int calls;
    private boolean closed;
    private Runnable afterCalls;

    JuliaVideoDraftAccess(JuliaVideoGpuDraft.Gpu gpu) {
        this.gpu = Objects.requireNonNull(gpu);
    }

    @Override public synchronized boolean isAvailableSnapshot() {
        return !closed && gpu.isAvailableSnapshot();
    }

    @Override public GpuCapabilityReport capabilityReport() {
        if (!enter()) return JuliaVideoGpuDraft.Gpu.UNAVAILABLE.capabilityReport();
        try {
            return gpu.capabilityReport();
        } finally {
            exit();
        }
    }

    @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request)
            throws InterruptedException {
        if (!enter()) return Optional.empty();
        try {
            return gpu.render(request);
        } finally {
            exit();
        }
    }

    /**
     * Refuses further calls without waiting for the ones in progress. Runs {@code afterCalls}
     * at once when no call runs, otherwise on the thread of the call that returns last. Runs it
     * at most once.
     */
    void close(Runnable afterCalls) {
        Objects.requireNonNull(afterCalls);
        synchronized (this) {
            if (closed) return;
            closed = true;
            if (calls > 0) {
                this.afterCalls = afterCalls;
                return;
            }
        }
        afterCalls.run();
    }

    private synchronized boolean enter() {
        if (closed) return false;
        calls++;
        return true;
    }

    private void exit() {
        Runnable deferred;
        synchronized (this) {
            if (--calls > 0 || afterCalls == null) return;
            deferred = afterCalls;
            afterCalls = null;
        }
        try {
            deferred.run();
        } catch (RuntimeException failure) {
            // The export's own result must not be replaced by a failure of the owner's cleanup.
            System.getLogger(JuliaVideoDraftAccess.class.getName()).log(System.Logger.Level.WARNING,
                    "Closing the render service after a Fast GPU draft frame failed", failure);
        }
    }
}
