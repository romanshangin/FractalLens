package com.shangin.fractal.render;

import com.shangin.fractal.controller.FractalRenderController;
import com.shangin.fractal.render.ViewAdmission.Decision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ViewAdmissionTest {
    private static final long MIB = 1024L * 1024L;

    @Test
    void admitsUpToThreeQuartersOfTheHeap() {
        // 75% of 4 GiB less 1120 MiB of caches leaves 1952 MiB, or 7,995,392 pixels of 256 bytes.
        var admission = new ViewAdmission(1120 * MIB, 4096 * MIB, 11);
        assertEquals(Decision.ADMITTED, admission.decide(2L * 1720 * 1920));
        assertEquals(Decision.ADMITTED, admission.decide(7_995_392));
        assertEquals(Decision.NOT_ENOUGH_MEMORY, admission.decide(7_995_393));
    }

    @Test
    void refusesWhenTheCachesAloneExceedTheHeapShare() {
        var admission = new ViewAdmission(1120 * MIB, 1024 * MIB, 11);
        assertEquals(Decision.NOT_ENOUGH_MEMORY, admission.decide(0));
    }

    @Test
    void needsOneWorkerForEachView() {
        assertEquals(Decision.ADMITTED, new ViewAdmission(0, 4096 * MIB, 2).decide(100));
        assertEquals(Decision.NOT_ENOUGH_PROCESSORS, new ViewAdmission(0, 4096 * MIB, 1).decide(100));
    }

    @Test
    void hugePixelCountsDoNotOverflow() {
        assertEquals(Decision.NOT_ENOUGH_MEMORY,
                new ViewAdmission(0, 4096 * MIB, 11).decide(Long.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> new ViewAdmission(0, 4096 * MIB, 11).decide(-1));
    }

    @Test
    void processLimitsUseTheSharedWorkersAndTheDocumentedCacheTotal() {
        var admission = ViewAdmission.of(new RenderBudget(3), FractalRenderController.cacheLimitBytes());
        assertEquals(3, admission.workers());
        assertEquals(Runtime.getRuntime().maxMemory(), admission.maxHeapBytes());
        assertEquals(1120 * MIB, admission.cacheBytes());
    }
}
