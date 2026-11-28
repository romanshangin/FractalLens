package com.shangin.fractal.gpu;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkBufferCreateInfo;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkMappedMemoryRange;
import org.lwjgl.vulkan.VkMemoryAllocateInfo;
import org.lwjgl.vulkan.VkMemoryRequirements;
import org.lwjgl.vulkan.VkPhysicalDevice;
import org.lwjgl.vulkan.VkPhysicalDeviceMemoryProperties;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.Objects;

import static org.lwjgl.vulkan.VK10.*;

/**
 * Persistently mapped storage buffer in host-visible memory, shared by the Vulkan kernels.
 *
 * <p>Coherent memory is preferred; otherwise {@link #flush()} and {@link #invalidate()}
 * make host writes visible to the device and device writes visible to the host. Each
 * kernel keeps its own allocation budget and passes the bytes its other buffers already
 * hold. A failure at any allocation step releases everything created so far. Instances
 * are not thread-safe; the owning kernel serializes access and drains its fence before
 * closing a buffer.
 */
final class VulkanHostBuffer implements AutoCloseable {
    private final Api api;
    private final int bytes;
    private long handle, memory, allocationBytes;
    private ByteBuffer mapped;
    private boolean coherent;

    private VulkanHostBuffer(Api api, int bytes) {
        this.api = api;
        this.bytes = bytes;
    }

    /**
     * Creates, binds and maps a storage buffer of {@code bytes}.
     *
     * @param label         subsystem name used in failure messages, for example {@code "resident"}
     * @param budget        the kernel's allocation budget; zero or negative refuses every allocation
     * @param residentBytes allocation bytes the kernel's other live buffers already hold
     * @throws GpuException when Vulkan fails, the budget is exceeded or no host-visible memory exists
     */
    static VulkanHostBuffer allocate(Api api, int bytes, String label, long budget, long residentBytes) {
        Objects.requireNonNull(api, "api");
        if (bytes < 1) throw new IllegalArgumentException("Buffer size must be positive");
        VulkanHostBuffer buffer = new VulkanHostBuffer(api, bytes);
        try {
            buffer.handle = api.createBuffer(bytes, label);
            Requirements requirements = api.requirements(buffer.handle);
            buffer.allocationBytes = requirements.size();
            if (!fits(budget, residentBytes, buffer.allocationBytes)) {
                throw new GpuException(capitalize(label) + " allocation budget exceeded", false);
            }
            int[] flags = api.memoryTypeFlags();
            int selected = selectMemoryType(requirements.memoryTypeBits(), flags);
            if (selected < 0) throw new GpuException("No host-visible " + label + " memory", false);
            buffer.coherent = (flags[selected] & VK_MEMORY_PROPERTY_HOST_COHERENT_BIT) != 0;
            buffer.memory = api.allocateMemory(buffer.allocationBytes, selected, label);
            api.bindMemory(buffer.handle, buffer.memory, label);
            buffer.mapped = api.map(buffer.memory, bytes, label).order(ByteOrder.nativeOrder());
            return buffer;
        } catch (RuntimeException | LinkageError failure) {
            buffer.close();
            throw failure;
        }
    }

    /**
     * Returns the allocation size a buffer of {@code bytes} would need, without allocating memory.
     * The temporary buffer handle is destroyed before returning.
     */
    static long allocationBytes(Api api, int bytes, String label) {
        if (bytes < 1) throw new IllegalArgumentException("Buffer size must be positive");
        long probe = api.createBuffer(bytes, label);
        try {
            return api.requirements(probe).size();
        } finally {
            api.destroyBuffer(probe);
        }
    }

    /** Sum of the allocation bytes of the non-null buffers. */
    static long totalAllocationBytes(VulkanHostBuffer... buffers) {
        long total = 0;
        for (VulkanHostBuffer buffer : buffers) if (buffer != null) total += buffer.allocationBytes;
        return total;
    }

    static boolean fits(long budget, long residentBytes, long allocationBytes) {
        return budget > 0 && residentBytes + allocationBytes <= budget;
    }

    /**
     * Picks a host-visible memory type allowed by {@code typeBits}: the first coherent one,
     * or otherwise the last host-visible one. Returns -1 when none exists.
     */
    static int selectMemoryType(int typeBits, int[] propertyFlags) {
        int selected = -1;
        for (int i = 0; i < propertyFlags.length && i < Integer.SIZE; i++) {
            int flags = propertyFlags[i];
            if ((typeBits & (1 << i)) != 0 && (flags & VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT) != 0) {
                selected = i;
                if ((flags & VK_MEMORY_PROPERTY_HOST_COHERENT_BIT) != 0) break;
            }
        }
        return selected;
    }

    int bytes() { return bytes; }
    long handle() { return handle; }
    long allocationBytes() { return allocationBytes; }
    boolean coherent() { return coherent; }
    IntBuffer ints() { return mapped.asIntBuffer(); }
    FloatBuffer floats() { return mapped.asFloatBuffer(); }

    /** Makes host writes visible to the device; a no-op for coherent memory. */
    void flush() { if (!coherent) api.flush(memory); }

    /** Makes device writes visible to the host; a no-op for coherent memory. */
    void invalidate() { if (!coherent) api.invalidate(memory); }

    /** Unmaps and releases the buffer and its memory. Idempotent. */
    @Override
    public void close() {
        if (mapped != null) { api.unmap(memory); mapped = null; }
        if (handle != 0) { api.destroyBuffer(handle); handle = 0; }
        if (memory != 0) { api.freeMemory(memory); memory = 0; }
    }

    private static String capitalize(String label) {
        return label.isEmpty() ? label : Character.toUpperCase(label.charAt(0)) + label.substring(1);
    }

    record Requirements(long size, int memoryTypeBits) { }

    /** Vulkan operations the buffer needs; a seam so allocation failures can be tested without a GPU. */
    interface Api {
        long createBuffer(int bytes, String label);
        Requirements requirements(long buffer);
        int[] memoryTypeFlags();
        long allocateMemory(long size, int memoryType, String label);
        void bindMemory(long buffer, long memory, String label);
        ByteBuffer map(long memory, int bytes, String label);
        void flush(long memory);
        void invalidate(long memory);
        void unmap(long memory);
        void destroyBuffer(long buffer);
        void freeMemory(long memory);

        static Api of(VkDevice device, VkPhysicalDevice physical) {
            return new LwjglApi(device, physical);
        }
    }

    private record LwjglApi(VkDevice device, VkPhysicalDevice physical) implements Api {
        @Override
        public long createBuffer(int bytes, String label) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                LongBuffer out = stack.callocLong(1);
                check(vkCreateBuffer(device, VkBufferCreateInfo.calloc(stack).sType$Default().size(bytes)
                        .usage(VK_BUFFER_USAGE_STORAGE_BUFFER_BIT).sharingMode(VK_SHARING_MODE_EXCLUSIVE),
                        null, out), "create " + label + " buffer");
                return out.get(0);
            }
        }

        @Override
        public Requirements requirements(long buffer) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkMemoryRequirements requirements = VkMemoryRequirements.calloc(stack);
                vkGetBufferMemoryRequirements(device, buffer, requirements);
                return new Requirements(requirements.size(), requirements.memoryTypeBits());
            }
        }

        @Override
        public int[] memoryTypeFlags() {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkPhysicalDeviceMemoryProperties properties = VkPhysicalDeviceMemoryProperties.calloc(stack);
                vkGetPhysicalDeviceMemoryProperties(physical, properties);
                int[] flags = new int[properties.memoryTypeCount()];
                for (int i = 0; i < flags.length; i++) flags[i] = properties.memoryTypes(i).propertyFlags();
                return flags;
            }
        }

        @Override
        public long allocateMemory(long size, int memoryType, String label) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                LongBuffer out = stack.callocLong(1);
                check(vkAllocateMemory(device, VkMemoryAllocateInfo.calloc(stack).sType$Default()
                        .allocationSize(size).memoryTypeIndex(memoryType), null, out),
                        "allocate " + label + " memory");
                return out.get(0);
            }
        }

        @Override
        public void bindMemory(long buffer, long memory, String label) {
            check(vkBindBufferMemory(device, buffer, memory, 0), "bind " + label + " memory");
        }

        @Override
        public ByteBuffer map(long memory, int bytes, String label) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer pointer = stack.mallocPointer(1);
                check(vkMapMemory(device, memory, 0, VK_WHOLE_SIZE, 0, pointer), "map " + label + " memory");
                return MemoryUtil.memByteBuffer(pointer.get(0), bytes);
            }
        }

        @Override public void flush(long memory) { synchronize(memory, true); }
        @Override public void invalidate(long memory) { synchronize(memory, false); }
        @Override public void unmap(long memory) { vkUnmapMemory(device, memory); }
        @Override public void destroyBuffer(long buffer) { vkDestroyBuffer(device, buffer, null); }
        @Override public void freeMemory(long memory) { vkFreeMemory(device, memory, null); }

        private void synchronize(long memory, boolean flush) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkMappedMemoryRange.Buffer range = VkMappedMemoryRange.calloc(1, stack);
                range.get(0).sType$Default().memory(memory).offset(0).size(VK_WHOLE_SIZE);
                check(flush ? vkFlushMappedMemoryRanges(device, range) : vkInvalidateMappedMemoryRanges(device, range),
                        flush ? "flush memory" : "invalidate memory");
            }
        }

        private static void check(int result, String operation) {
            if (result != VK_SUCCESS) throw new GpuException(operation + " failed with VkResult " + result,
                    result == VK_ERROR_DEVICE_LOST);
        }
    }
}
