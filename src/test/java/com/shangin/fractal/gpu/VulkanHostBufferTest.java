package com.shangin.fractal.gpu;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.vulkan.VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT;
import static org.lwjgl.vulkan.VK10.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
import static org.lwjgl.vulkan.VK10.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT;

class VulkanHostBufferTest {
    private static final int VISIBLE = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT;
    private static final int COHERENT = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
    private static final int DEVICE = VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT;

    enum Step { CREATE, REQUIREMENTS, BUDGET, MEMORY_TYPE, ALLOCATE, BIND, MAP }

    @ParameterizedTest
    @EnumSource(Step.class)
    void partialAllocationFailureReleasesEverythingCreatedSoFar(Step step) {
        FakeApi api = new FakeApi();
        api.failAt = step;
        long budget = step == Step.BUDGET ? 600 + FakeApi.ALIGNMENT - 1 : 1 << 20;
        if (step == Step.MEMORY_TYPE) api.memoryTypes = new int[]{DEVICE};

        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> VulkanHostBuffer.allocate(api, 512, "resident", budget, 600));

        if (step == Step.BUDGET) assertEquals("Resident allocation budget exceeded", failure.getMessage());
        if (step == Step.MEMORY_TYPE) assertEquals("No host-visible resident memory", failure.getMessage());
        api.assertNothingLive();
        assertTrue(api.mappedMemory.isEmpty(), "A failed allocation must not leave memory mapped");
        List<String> expected = switch (step) {
            case CREATE -> List.of();
            case REQUIREMENTS, BUDGET, MEMORY_TYPE, ALLOCATE -> List.of("destroyBuffer");
            case BIND, MAP -> List.of("destroyBuffer", "freeMemory");
        };
        assertEquals(expected, api.releases, "Each created handle must be released exactly once");
    }

    @Test
    void successfulAllocationMapsAndCloseReleasesOnceInOrder() {
        FakeApi api = new FakeApi();
        VulkanHostBuffer buffer = VulkanHostBuffer.allocate(api, 64, "palette", 1 << 20, 0);

        assertEquals(64, buffer.bytes());
        assertEquals(FakeApi.ALIGNMENT, buffer.allocationBytes());
        assertNotEquals(0, buffer.handle());
        buffer.ints().put(15, 42);
        assertEquals(42, buffer.ints().get(15));
        assertEquals(16, buffer.floats().capacity());

        buffer.close();
        buffer.close();
        api.assertNothingLive();
        assertEquals(List.of("unmap", "destroyBuffer", "freeMemory"), api.releases);
    }

    @Test
    void budgetCountsOtherResidentBuffersAndAcceptsExactFit() {
        FakeApi api = new FakeApi();
        long budget = 3 * FakeApi.ALIGNMENT;
        VulkanHostBuffer first = VulkanHostBuffer.allocate(api, 1, "Mandelbrot", budget, 0);
        VulkanHostBuffer second = VulkanHostBuffer.allocate(api, 1, "Mandelbrot", budget,
                VulkanHostBuffer.totalAllocationBytes(first, null));
        VulkanHostBuffer third = VulkanHostBuffer.allocate(api, 1, "Mandelbrot", budget,
                VulkanHostBuffer.totalAllocationBytes(first, second));
        GpuException refused = assertThrows(GpuException.class, () -> VulkanHostBuffer.allocate(api, 1,
                "Mandelbrot", budget, VulkanHostBuffer.totalAllocationBytes(first, second, third)));
        assertEquals("Mandelbrot allocation budget exceeded", refused.getMessage());
        assertFalse(refused.deviceLost());
        assertEquals(3, api.liveBuffers.size(), "The refused buffer must be destroyed");

        first.close();
        second.close();
        third.close();
        api.assertNothingLive();
    }

    @Test
    void nonPositiveBudgetRefusesEveryAllocation() {
        FakeApi api = new FakeApi();
        assertThrows(GpuException.class, () -> VulkanHostBuffer.allocate(api, 1, "Julia preview", 0, 0));
        assertThrows(GpuException.class, () -> VulkanHostBuffer.allocate(api, 1, "Julia preview", -1, 0));
        api.assertNothingLive();
    }

    @Test
    void coherentMemorySkipsFlushAndInvalidate() {
        FakeApi api = new FakeApi();
        api.memoryTypes = new int[]{DEVICE, COHERENT};
        try (VulkanHostBuffer buffer = VulkanHostBuffer.allocate(api, 4, "palette", 1 << 20, 0)) {
            assertTrue(buffer.coherent());
            buffer.flush();
            buffer.invalidate();
        }
        assertEquals(List.of(), api.synchronizations);
    }

    @Test
    void nonCoherentMemoryFlushesWritesAndInvalidatesReads() {
        FakeApi api = new FakeApi();
        api.memoryTypes = new int[]{VISIBLE};
        try (VulkanHostBuffer buffer = VulkanHostBuffer.allocate(api, 4, "palette", 1 << 20, 0)) {
            assertFalse(buffer.coherent());
            buffer.flush();
            buffer.invalidate();
        }
        assertEquals(List.of("flush", "invalidate"), api.synchronizations);
    }

    @Test
    void memoryTypeSelectionPrefersFirstAllowedCoherentType() {
        assertEquals(2, VulkanHostBuffer.selectMemoryType(0b1111, new int[]{DEVICE, VISIBLE, COHERENT, COHERENT}));
        assertEquals(3, VulkanHostBuffer.selectMemoryType(0b1011, new int[]{DEVICE, VISIBLE, COHERENT, COHERENT}),
                "Types excluded by the requirement bits must be skipped");
        assertEquals(2, VulkanHostBuffer.selectMemoryType(0b0111, new int[]{VISIBLE, DEVICE, VISIBLE}),
                "Without coherent memory the last allowed host-visible type is used");
        assertEquals(-1, VulkanHostBuffer.selectMemoryType(0b0011, new int[]{DEVICE, DEVICE, COHERENT}));
    }

    @Test
    void allocationProbeDestroysItsBufferEvenWhenRequirementsFail() {
        FakeApi api = new FakeApi();
        assertEquals(FakeApi.ALIGNMENT, VulkanHostBuffer.allocationBytes(api, 8, "Julia preview"));
        api.assertNothingLive();
        api.failAt = Step.REQUIREMENTS;
        assertThrows(GpuException.class, () -> VulkanHostBuffer.allocationBytes(api, 8, "Julia preview"));
        api.assertNothingLive();
        assertTrue(api.allocatedMemory.isEmpty(), "A probe must never allocate memory");
    }

    /** Records live handles and fails one chosen step, mimicking a failing Vulkan driver. */
    private static final class FakeApi implements VulkanHostBuffer.Api {
        static final long ALIGNMENT = 256;
        Step failAt;
        int[] memoryTypes = {DEVICE, COHERENT};
        long nextHandle = 1;
        final Set<Long> liveBuffers = new HashSet<>();
        final Set<Long> liveMemory = new HashSet<>();
        final Set<Long> mappedMemory = new HashSet<>();
        final Set<Long> allocatedMemory = new HashSet<>();
        final List<String> releases = new ArrayList<>();
        final List<String> synchronizations = new ArrayList<>();

        private void maybeFail(Step step) {
            if (failAt == step) throw new GpuException(step + " failed with VkResult -2", false);
        }

        @Override public long createBuffer(int bytes, String label) {
            maybeFail(Step.CREATE);
            long handle = nextHandle++;
            liveBuffers.add(handle);
            return handle;
        }

        @Override public VulkanHostBuffer.Requirements requirements(long buffer) {
            assertTrue(liveBuffers.contains(buffer));
            maybeFail(Step.REQUIREMENTS);
            return new VulkanHostBuffer.Requirements(ALIGNMENT, -1);
        }

        @Override public int[] memoryTypeFlags() { return memoryTypes.clone(); }

        @Override public long allocateMemory(long size, int memoryType, String label) {
            maybeFail(Step.ALLOCATE);
            long memory = nextHandle++;
            liveMemory.add(memory);
            allocatedMemory.add(memory);
            return memory;
        }

        @Override public void bindMemory(long buffer, long memory, String label) {
            assertTrue(liveBuffers.contains(buffer) && liveMemory.contains(memory));
            maybeFail(Step.BIND);
        }

        @Override public ByteBuffer map(long memory, int bytes, String label) {
            maybeFail(Step.MAP);
            mappedMemory.add(memory);
            return ByteBuffer.allocateDirect(bytes);
        }

        @Override public void flush(long memory) { synchronizations.add("flush"); }
        @Override public void invalidate(long memory) { synchronizations.add("invalidate"); }

        @Override public void unmap(long memory) {
            assertTrue(mappedMemory.remove(memory), "Unmapping memory that is not mapped");
            releases.add("unmap");
        }

        @Override public void destroyBuffer(long buffer) {
            assertTrue(liveBuffers.remove(buffer), "Destroying a buffer twice or one never created");
            releases.add("destroyBuffer");
        }

        @Override public void freeMemory(long memory) {
            assertFalse(mappedMemory.contains(memory), "Freeing memory that is still mapped");
            assertTrue(liveMemory.remove(memory), "Freeing memory twice or memory never allocated");
            releases.add("freeMemory");
        }

        void assertNothingLive() {
            assertEquals(Set.of(), liveBuffers, "Leaked buffers");
            assertEquals(Set.of(), liveMemory, "Leaked memory");
        }
    }
}
