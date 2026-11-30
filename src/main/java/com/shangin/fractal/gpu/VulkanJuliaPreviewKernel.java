package com.shangin.fractal.gpu;

import com.shangin.fractal.coloring.GradientPalette;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import java.io.IOException;
import java.nio.*;
import java.nio.charset.StandardCharsets;

import static org.lwjgl.util.shaderc.Shaderc.*;
import static org.lwjgl.vulkan.VK10.*;

/**
 * Approximate whole-frame Julia preview: one dispatch calculates and colors
 * every pixel, an optional second dispatch in the same submission dims isolated
 * bright points, and only ARGB crosses back to the host. Owned and serialized by
 * the GPU runtime; it never participates in certified backend selection.
 */
final class VulkanJuliaPreviewKernel implements AutoCloseable {
    private static final int LOCAL_SIZE = 8;
    /**
     * Axes, palette, colors, the bright-point output (allocated only while filtering) and
     * the escape bitset (allocated only while the bright-point output does not fit).
     */
    private static final int DESCRIPTORS = 5;
    private static final int FILTERED = 3;
    private static final int ESCAPE_BITS = 4;
    private static final int PUSH_CONSTANT_BYTES = 52;
    private static final int PALETTE_WORDS = 65_536;
    private final VkDevice device;
    private final VkPhysicalDevice physical;
    private final VkQueue queue;
    private final int family;
    private final VulkanHostBuffer[] buffers = new VulkanHostBuffer[DESCRIPTORS];
    private final long budget = Long.getLong("fractal.gpu.juliaPreview.maxBytes", 128L * 1024 * 1024);
    private long maxStorage;
    private int maxGroupsX, maxGroupsY;
    private long descriptorLayout, descriptorPool, descriptorSet, pipelineLayout, pipeline, filterPipeline;
    private long commandPool, fence;
    private VkCommandBuffer command;
    private boolean closed, deviceLost;
    private GradientPalette residentPalette;
    /** Size of a filtered-output buffer the budget refused; such frames are returned unfiltered. */
    private int refusedFilteredBytes;

    private VulkanJuliaPreviewKernel(VkDevice device, VkPhysicalDevice physical, VkQueue queue, int family) {
        this.device = device;
        this.physical = physical;
        this.queue = queue;
        this.family = family;
    }

    static VulkanJuliaPreviewKernel open(VkDevice device, VkPhysicalDevice physical, VkQueue queue, int family) {
        var kernel = new VulkanJuliaPreviewKernel(device, physical, queue, family);
        try {
            kernel.initialize();
            return kernel;
        } catch (RuntimeException | LinkageError failure) {
            kernel.close();
            throw failure;
        }
    }

    private void initialize() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPhysicalDeviceProperties properties = VkPhysicalDeviceProperties.calloc(stack);
            vkGetPhysicalDeviceProperties(physical, properties);
            VkPhysicalDeviceLimits limits = properties.limits();
            maxStorage = Integer.toUnsignedLong(limits.maxStorageBufferRange());
            maxGroupsX = limits.maxComputeWorkGroupCount(0);
            maxGroupsY = limits.maxComputeWorkGroupCount(1);
            if (limits.maxComputeWorkGroupInvocations() < LOCAL_SIZE * LOCAL_SIZE
                    || limits.maxComputeWorkGroupSize(0) < LOCAL_SIZE
                    || limits.maxComputeWorkGroupSize(1) < LOCAL_SIZE
                    || limits.maxPerStageDescriptorStorageBuffers() < DESCRIPTORS
                    || limits.maxDescriptorSetStorageBuffers() < DESCRIPTORS
                    || limits.maxPushConstantsSize() < PUSH_CONSTANT_BYTES) {
                throw new GpuException("Julia preview exceeds compute limits", false);
            }
            LongBuffer handle = stack.callocLong(1);
            VkDescriptorSetLayoutBinding.Buffer bindings = VkDescriptorSetLayoutBinding.calloc(DESCRIPTORS, stack);
            for (int i = 0; i < DESCRIPTORS; i++) {
                bindings.get(i).binding(i).descriptorCount(1)
                        .descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
            }
            check(vkCreateDescriptorSetLayout(device, VkDescriptorSetLayoutCreateInfo.calloc(stack)
                    .sType$Default().pBindings(bindings), null, handle), "preview descriptor layout");
            descriptorLayout = handle.get(0);
            VkPushConstantRange.Buffer ranges = VkPushConstantRange.calloc(1, stack);
            ranges.get(0).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT).offset(0).size(PUSH_CONSTANT_BYTES);
            check(vkCreatePipelineLayout(device, VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
                    .pSetLayouts(stack.longs(descriptorLayout)).pPushConstantRanges(ranges), null, handle),
                    "preview pipeline layout");
            pipelineLayout = handle.get(0);
            pipeline = createPipeline(stack, "julia-preview.comp");
            filterPipeline = createPipeline(stack, "julia-bright-filter.comp");

            VkDescriptorPoolSize.Buffer poolSizes = VkDescriptorPoolSize.calloc(1, stack);
            poolSizes.get(0).type(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(DESCRIPTORS);
            check(vkCreateDescriptorPool(device, VkDescriptorPoolCreateInfo.calloc(stack).sType$Default()
                    .maxSets(1).pPoolSizes(poolSizes), null, handle), "preview descriptor pool");
            descriptorPool = handle.get(0);
            check(vkAllocateDescriptorSets(device, VkDescriptorSetAllocateInfo.calloc(stack).sType$Default()
                    .descriptorPool(descriptorPool).pSetLayouts(stack.longs(descriptorLayout)), handle),
                    "preview descriptor set");
            descriptorSet = handle.get(0);
            check(vkCreateCommandPool(device, VkCommandPoolCreateInfo.calloc(stack).sType$Default()
                    .queueFamilyIndex(family).flags(VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT),
                    null, handle), "preview command pool");
            commandPool = handle.get(0);
            PointerBuffer pointer = stack.mallocPointer(1);
            check(vkAllocateCommandBuffers(device, VkCommandBufferAllocateInfo.calloc(stack).sType$Default()
                    .commandPool(commandPool).level(VK_COMMAND_BUFFER_LEVEL_PRIMARY).commandBufferCount(1),
                    pointer), "preview command buffer");
            command = new VkCommandBuffer(pointer.get(0), device);
            check(vkCreateFence(device, VkFenceCreateInfo.calloc(stack).sType$Default(), null, handle),
                    "preview fence");
            fence = handle.get(0);
        }
    }

    private long createPipeline(MemoryStack stack, String name) {
        long compiler = shaderc_compiler_initialize();
        if (compiler == 0) throw new GpuException("Cannot initialize shaderc", false);
        long result = 0, module = 0;
        try {
            String source;
            try (var input = VulkanJuliaPreviewKernel.class.getResourceAsStream(name)) {
                if (input == null) throw new GpuException("Missing " + name + " resource", false);
                source = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException failure) {
                throw new GpuException("Cannot read Julia preview shader " + name + ": " + failure.getMessage(), false);
            }
            result = shaderc_compile_into_spv(compiler, source, shaderc_compute_shader, name, "main", 0);
            if (result == 0 || shaderc_result_get_compilation_status(result) != shaderc_compilation_status_success) {
                throw new GpuException("Julia preview shader " + name + " compilation failed: "
                        + (result == 0 ? "no result" : shaderc_result_get_error_message(result)), false);
            }
            ByteBuffer code = CompiledShader.requireBytes(shaderc_result_get_bytes(result), name);
            LongBuffer handle = stack.callocLong(1);
            check(vkCreateShaderModule(device, VkShaderModuleCreateInfo.calloc(stack).sType$Default()
                    .pCode(code), null, handle), "preview shader module");
            module = handle.get(0);
            VkComputePipelineCreateInfo.Buffer info = VkComputePipelineCreateInfo.calloc(1, stack);
            info.get(0).sType$Default().layout(pipelineLayout);
            info.get(0).stage().sType$Default().stage(VK_SHADER_STAGE_COMPUTE_BIT)
                    .module(module).pName(stack.UTF8("main"));
            handle.put(0, 0);
            int status = vkCreateComputePipelines(device, VK_NULL_HANDLE, info, null, handle);
            long created = handle.get(0);
            if (status != VK_SUCCESS && created != 0) vkDestroyPipeline(device, created, null);
            check(status, "preview compute pipeline " + name);
            return created;
        } finally {
            if (module != 0) vkDestroyShaderModule(device, module, null);
            if (result != 0) shaderc_result_release(result);
            shaderc_compiler_release(compiler);
        }
    }

    synchronized GpuJuliaPreviewResult render(GpuJuliaPreviewRequest request) throws InterruptedException {
        if (closed) throw new IllegalStateException("Julia preview kernel is closed");
        if (deviceLost) throw new GpuException("Julia preview device lost", true);
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Julia preview cancelled");
        long started = System.nanoTime();
        try {
            int colorBytes = bytes(request.pixelCount());
            ensureBuffers(bytes((long) request.width() + request.height()), PALETTE_WORDS * Integer.BYTES,
                    colorBytes, request.filterBrightPoints() ? colorBytes : 0,
                    request.filterBrightPoints() ? bytes(GpuJuliaPreviewResult.escapeWords(request.pixelCount())) : 0);
            // The filtered output is optional: a frame that fits the budget only without it
            // is returned unfiltered with its escape bits, and the caller filters it on the CPU.
            boolean filtered = request.filterBrightPoints() && buffers[FILTERED] != null;
            boolean escapeBits = request.filterBrightPoints() && !filtered && buffers[ESCAPE_BITS] != null;
            if (request.filterBrightPoints() && !filtered && !escapeBits) {
                // Decided before any upload or dispatch, so the caller's CPU frame is the only render.
                long refused = System.nanoTime();
                return GpuJuliaPreviewResult.notRendered(request.colors(), refused - started,
                        VulkanHostBuffer.totalAllocationBytes(buffers));
            }
            if (escapeBits) {
                IntBuffer bits = buffers[ESCAPE_BITS].ints();
                bits.clear();
                while (bits.hasRemaining()) bits.put(0);
                buffers[ESCAPE_BITS].flush();
            }
            long allocated = System.nanoTime();
            request.writeAxes(buffers[0].floats());
            buffers[0].flush();
            if (residentPalette != request.palette()) {
                request.palette().writeLookup(buffers[1].ints());
                buffers[1].flush();
                residentPalette = request.palette();
            }
            long uploaded = System.nanoTime();
            dispatch(request, filtered ? 1 : escapeBits ? 2 : 0);
            long dispatched = System.nanoTime();
            // Cancellation after submission still drains the fence first; the output is then discarded.
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Julia preview cancelled");
            VulkanHostBuffer output = buffers[filtered ? FILTERED : 2];
            output.invalidate();
            output.ints().get(request.colors());
            int[] bits = null;
            if (escapeBits) {
                buffers[ESCAPE_BITS].invalidate();
                bits = new int[GpuJuliaPreviewResult.escapeWords(request.pixelCount())];
                buffers[ESCAPE_BITS].ints().get(bits);
            }
            long done = System.nanoTime();
            long nativeBytes = VulkanHostBuffer.totalAllocationBytes(buffers);
            return new GpuJuliaPreviewResult(request.colors(), allocated - started, uploaded - allocated,
                    dispatched - uploaded, done - dispatched, done - started, nativeBytes, filtered, bits);
        } catch (GpuException failure) {
            deviceLost |= failure.deviceLost();
            throw failure;
        }
    }

    private int bytes(long words) {
        long value = Math.multiplyExact(words, Integer.BYTES);
        if (words < 1 || value > maxStorage || value > Integer.MAX_VALUE) {
            throw new GpuException("Julia preview buffer exceeds storage/mapping limits", false);
        }
        return (int) value;
    }

    /**
     * Frees every buffer whose size changes before allocating any replacement, so the
     * budget only ever counts buffers the new frame keeps; otherwise a resize could count
     * the old, larger color buffer beside the new axes and refuse a frame that fits.
     * A size of zero means the frame does not use that buffer. The filtered output is
     * allocated only within the budget; otherwise it stays absent, and the escape bitset,
     * allocated last and also only within the budget, replaces it. Without room for either
     * nothing is dispatched and the caller renders that frame on the CPU; the runtime stays
     * available.
     */
    private void ensureBuffers(int... sizes) {
        for (int index = 0; index < DESCRIPTORS; index++) {
            if (buffers[index] != null && buffers[index].bytes() != sizes[index]) {
                buffers[index].close();
                buffers[index] = null;
                if (index == 1) residentPalette = null;
            }
        }
        if (sizes[FILTERED] != refusedFilteredBytes) refusedFilteredBytes = 0;
        // A retried filtered output must not be refused for the bitset it would replace.
        boolean retryFiltered = buffers[FILTERED] == null && sizes[FILTERED] > 0
                && sizes[FILTERED] != refusedFilteredBytes;
        if ((retryFiltered || sizes[ESCAPE_BITS] == 0) && buffers[ESCAPE_BITS] != null) {
            buffers[ESCAPE_BITS].close();
            buffers[ESCAPE_BITS] = null;
        }
        for (int index = 0; index < DESCRIPTORS; index++) {
            if (buffers[index] == null && sizes[index] > 0) {
                if (index == 1) residentPalette = null;
                if (index == FILTERED && (sizes[index] == refusedFilteredBytes || !fitsBudget(sizes[index]))) {
                    refusedFilteredBytes = sizes[index];
                    continue;
                }
                if (index == ESCAPE_BITS && (buffers[FILTERED] != null || !fitsBudget(sizes[index]))) continue;
                buffers[index] = newBuffer(sizes[index]);
            }
        }
        if (buffers[FILTERED] != null && buffers[ESCAPE_BITS] != null) {
            buffers[ESCAPE_BITS].close();
            buffers[ESCAPE_BITS] = null;
        }
    }

    /** Whether a buffer of {@code bytes} would fit the budget beside the allocated buffers. */
    private boolean fitsBudget(int bytes) {
        long allocationBytes = VulkanHostBuffer.allocationBytes(
                VulkanHostBuffer.Api.of(device, physical), bytes, "Julia preview");
        return VulkanHostBuffer.fits(budget, VulkanHostBuffer.totalAllocationBytes(buffers), allocationBytes);
    }

    /** @param escapeMode 0 without the bright-point pass, 1 with it, 2 returning escape bits instead */
    private void dispatch(GpuJuliaPreviewRequest request, int escapeMode) {
        boolean filtered = escapeMode == 1;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(DESCRIPTORS, stack);
            for (int i = 0; i < DESCRIPTORS; i++) {
                // Without filtering the unused output binding aliases the colors; no dispatch reads it.
                VulkanHostBuffer buffer = buffers[i] != null ? buffers[i] : buffers[2];
                VkDescriptorBufferInfo.Buffer info = VkDescriptorBufferInfo.calloc(1, stack);
                info.get(0).buffer(buffer.handle()).offset(0).range(buffer.bytes());
                writes.get(i).sType$Default().dstSet(descriptorSet).dstBinding(i)
                        .descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(1).pBufferInfo(info);
            }
            vkUpdateDescriptorSets(device, writes, null);
            check(vkResetCommandBuffer(command, 0), "reset preview command");
            check(vkBeginCommandBuffer(command, VkCommandBufferBeginInfo.calloc(stack).sType$Default()
                    .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "begin preview command");
            vkCmdBindPipeline(command, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
            vkCmdBindDescriptorSets(command, VK_PIPELINE_BIND_POINT_COMPUTE, pipelineLayout, 0,
                    stack.longs(descriptorSet), null);
            barrier(stack, VK_ACCESS_HOST_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT,
                    VK_PIPELINE_STAGE_HOST_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
            PaletteOffset o = request.offset();
            ByteBuffer constants = stack.calloc(PUSH_CONSTANT_BYTES);
            constants.asIntBuffer().put(new int[]{request.width(), request.height(), request.maxIterations(),
                    Float.floatToRawIntBits(request.colorScale()), Float.floatToRawIntBits(request.cReal()),
                    Float.floatToRawIntBits(request.cImaginary()), o.whole(), o.ascendingBias(), o.ascendingLast(),
                    o.descendingBias(), o.descendingLast(), request.interiorColor(), escapeMode});
            vkCmdPushConstants(command, pipelineLayout, VK_SHADER_STAGE_COMPUTE_BIT, 0, constants);
            int groupsX = (request.width() + LOCAL_SIZE - 1) / LOCAL_SIZE;
            int groupsY = (request.height() + LOCAL_SIZE - 1) / LOCAL_SIZE;
            if (groupsX > maxGroupsX || groupsY > maxGroupsY) {
                throw new GpuException("Julia preview dispatch exceeds group-count limits", false);
            }
            vkCmdDispatch(command, groupsX, groupsY, 1);
            if (filtered) {
                barrier(stack, VK_ACCESS_SHADER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT,
                        VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
                vkCmdBindPipeline(command, VK_PIPELINE_BIND_POINT_COMPUTE, filterPipeline);
                vkCmdPushConstants(command, pipelineLayout, VK_SHADER_STAGE_COMPUTE_BIT, 0, constants);
                vkCmdDispatch(command, groupsX, groupsY, 1);
            }
            barrier(stack, VK_ACCESS_SHADER_WRITE_BIT, VK_ACCESS_HOST_READ_BIT,
                    VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_HOST_BIT);
            check(vkEndCommandBuffer(command), "end preview command");
            check(vkResetFences(device, fence), "reset preview fence");
            VkSubmitInfo submit = VkSubmitInfo.calloc(stack).sType$Default()
                    .pCommandBuffers(stack.pointers(command.address()));
            check(vkQueueSubmit(queue, submit, fence), "submit preview command");
            // Never abandon a live submission, even on cancellation: drain before reuse/destruction.
            int status;
            do {
                status = vkWaitForFences(device, fence, true, 10_000_000L);
            } while (status == VK_TIMEOUT);
            check(status, "wait preview fence");
        }
    }

    private void barrier(MemoryStack stack, int sourceAccess, int destinationAccess,
                         int sourceStage, int destinationStage) {
        VkMemoryBarrier.Buffer barrier = VkMemoryBarrier.calloc(1, stack);
        barrier.get(0).sType$Default().srcAccessMask(sourceAccess).dstAccessMask(destinationAccess);
        vkCmdPipelineBarrier(command, sourceStage, destinationStage, 0, barrier, null, null);
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        // render drains every submitted fence, including cancellation. No work can outlive this lock.
        for (int i = 0; i < buffers.length; i++) {
            if (buffers[i] != null) { buffers[i].close(); buffers[i] = null; }
        }
        if (fence != 0) { vkDestroyFence(device, fence, null); fence = 0; }
        if (commandPool != 0) { vkDestroyCommandPool(device, commandPool, null); commandPool = 0; }
        if (pipeline != 0) { vkDestroyPipeline(device, pipeline, null); pipeline = 0; }
        if (filterPipeline != 0) { vkDestroyPipeline(device, filterPipeline, null); filterPipeline = 0; }
        if (pipelineLayout != 0) { vkDestroyPipelineLayout(device, pipelineLayout, null); pipelineLayout = 0; }
        if (descriptorPool != 0) { vkDestroyDescriptorPool(device, descriptorPool, null); descriptorPool = 0; }
        if (descriptorLayout != 0) { vkDestroyDescriptorSetLayout(device, descriptorLayout, null); descriptorLayout = 0; }
        residentPalette = null;
    }

    private VulkanHostBuffer newBuffer(int bytes) {
        return VulkanHostBuffer.allocate(VulkanHostBuffer.Api.of(device, physical), bytes, "Julia preview", budget,
                VulkanHostBuffer.totalAllocationBytes(buffers));
    }

    private static void check(int result, String operation) {
        if (result != VK_SUCCESS) throw new GpuException(operation + " failed with VkResult " + result,
                result == VK_ERROR_DEVICE_LOST);
    }
}
