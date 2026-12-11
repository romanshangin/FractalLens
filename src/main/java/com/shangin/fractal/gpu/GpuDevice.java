package com.shangin.fractal.gpu;

import java.util.Objects;
import java.util.Set;

/**
 * Immutable description of a discovered physical device.
 *
 * @param driverVersion the driver's vendor-specific version number as Vulkan reports it, an
 *                      unsigned 32-bit value; zero when unknown
 */
public record GpuDevice(
        String name,
        String apiVersion,
        int vendorId,
        int deviceId,
        int computeQueueFamily,
        int maxComputeWorkGroupInvocations,
        long maxStorageBufferBytes,
        Set<GpuNumericCapability> numericCapabilities,
        long driverVersion
) {
    public GpuDevice(String name, String apiVersion, int vendorId, int deviceId, int computeQueueFamily,
                     int maxComputeWorkGroupInvocations, long maxStorageBufferBytes,
                     Set<GpuNumericCapability> numericCapabilities) {
        this(name, apiVersion, vendorId, deviceId, computeQueueFamily, maxComputeWorkGroupInvocations,
                maxStorageBufferBytes, numericCapabilities, 0);
    }

    public GpuDevice {
        name = Objects.requireNonNull(name).strip();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Device name must not be blank");
        }
        numericCapabilities = Set.copyOf(Objects.requireNonNull(numericCapabilities));
        apiVersion = Objects.requireNonNull(apiVersion);
        if (driverVersion < 0 || driverVersion > 0xFFFF_FFFFL) {
            throw new IllegalArgumentException("Driver version must be an unsigned 32-bit value");
        }
        if (computeQueueFamily < -1 || maxComputeWorkGroupInvocations < 0 || maxStorageBufferBytes < 0) {
            throw new IllegalArgumentException("Invalid compute limits");
        }
    }

    public boolean supports(GpuNumericCapability capability) {
        return computeQueueFamily >= 0 && numericCapabilities.contains(capability);
    }
}
