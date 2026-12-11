package com.shangin.fractal.export;

import com.shangin.fractal.coloring.ColoringStrategy;
import com.shangin.fractal.coloring.GradientPalette;
import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.SmoothPaletteColoring;
import com.shangin.fractal.gpu.GpuCapabilityReport;
import com.shangin.fractal.gpu.GpuDevice;
import com.shangin.fractal.gpu.GpuJuliaPreviewRequest;
import com.shangin.fractal.gpu.GpuJuliaPreviewResult;
import com.shangin.fractal.gpu.GpuNumericCapability;
import com.shangin.fractal.gpu.GpuPlatform;
import com.shangin.fractal.gpu.GpuRuntimeState;
import com.shangin.fractal.gpu.JuliaBrightPointFilter;
import com.shangin.fractal.render.FormulaDefinition;
import com.shangin.fractal.render.FractalRenderService;
import com.shangin.fractal.render.RenderGrid;
import com.shangin.fractal.render.RenderJob;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoJobManifest;
import com.shangin.fractal.scene.JuliaVideoTimeline;
import com.shangin.fractal.scene.VideoRenderQuality;

import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * Fast GPU draft frames of a Julia parameter video: the approximate FP32 Julia preview kernel
 * with smooth palette coloring, optionally with its bright-point filter. Draft frames are
 * labeled approximate in the job manifest and need not match PNG export. The draft never falls
 * back to the CPU: an unsupported frame is refused before rendering, and a GPU that becomes
 * unavailable stops the job with an error.
 */
public final class JuliaVideoGpuDraft {
    /** The GPU runtime a draft renders with. */
    public interface Gpu {
        /** Whether the kernel can run now; never waits for GPU work, so the JavaFX thread may call it. */
        boolean isAvailableSnapshot();

        /** The runtime's current state and device; may wait for GPU work in progress. */
        GpuCapabilityReport capabilityReport();

        /** Renders one frame synchronously; empty when the runtime is unavailable or became unavailable. */
        Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request) throws InterruptedException;

        /** A GPU that is never available, for windows without a render service. */
        Gpu UNAVAILABLE = new Gpu() {
            @Override public boolean isAvailableSnapshot() { return false; }
            @Override public GpuCapabilityReport capabilityReport() {
                return new GpuCapabilityReport(GpuPlatform.current(), GpuRuntimeState.UNAVAILABLE,
                        java.util.List.of(), Optional.empty(), "No GPU runtime is attached.");
            }
            @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request) {
                return Optional.empty();
            }
        };

        /** The runtime of a render service; the service keeps owning it. */
        static Gpu of(FractalRenderService service) {
            Objects.requireNonNull(service);
            return new Gpu() {
                @Override public boolean isAvailableSnapshot() { return service.isJuliaPreviewAvailable(); }
                @Override public GpuCapabilityReport capabilityReport() { return service.gpuCapabilityReport(); }
                @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request)
                        throws InterruptedException {
                    return service.renderJuliaPreview(request);
                }
            };
        }
    }

    static final String UNAVAILABLE = "Fast GPU draft needs an available GPU runtime; "
            + "GPU rendering is off or unsupported on this computer.";

    private final Gpu gpu;
    private final boolean filterBrightPoints;

    public JuliaVideoGpuDraft(Gpu gpu, boolean filterBrightPoints) {
        this.gpu = Objects.requireNonNull(gpu);
        this.filterBrightPoints = filterBrightPoints;
    }

    public boolean filterBrightPoints() {
        return filterBrightPoints;
    }

    /** Whether the GPU can render a draft now; safe on the JavaFX thread. */
    public boolean isAvailable() {
        return gpu.isAvailableSnapshot();
    }

    /**
     * Why a draft of this video cannot be rendered, checked at the path's keyframes and without
     * waiting for GPU work, or an empty string. The export checks every frame of the timeline
     * and the device's limits again before rendering.
     */
    public String unsupportedReason(JuliaVideo video) {
        Objects.requireNonNull(video);
        if (!gpu.isAvailableSnapshot()) return UNAVAILABLE;
        String settings = settingsReason(video, Long.MAX_VALUE);
        if (!settings.isEmpty()) return settings;
        for (JuliaParameters point : video.path().points()) {
            String constant = constantReason(point);
            if (!constant.isEmpty()) return constant;
        }
        return "";
    }

    /**
     * The manifest entry naming the kernel, filter and current device. Waits for GPU work in progress;
     * cancellation before or during that wait wins over the GPU's state.
     *
     * @throws CancellationException when {@code cancelled} is true before or after the query
     */
    JuliaVideoJobManifest.GpuDraft manifestEntry(BooleanSupplier cancelled) throws IOException {
        JuliaVideoFramePipeline.checkCancelled(cancelled);
        GpuCapabilityReport report = gpu.capabilityReport();
        JuliaVideoFramePipeline.checkCancelled(cancelled);
        return manifestEntry(device(report), filterBrightPoints);
    }

    /**
     * The manifest entry for frames of {@code device}. Its identity holds the vendor and device IDs,
     * the driver version and the Vulkan version, so the job records which GPU and driver drew its
     * frames even when names coincide. These identify a model and driver, not one computer.
     */
    static JuliaVideoJobManifest.GpuDraft manifestEntry(GpuDevice device, boolean filterBrightPoints) {
        String identity = String.format(java.util.Locale.ROOT, "vendor=0x%04x;device=0x%04x;driver=0x%08x;vulkan=%s",
                device.vendorId(), device.deviceId(), device.driverVersion(), device.apiVersion());
        return new JuliaVideoJobManifest.GpuDraft(GpuJuliaPreviewRequest.ALGORITHM,
                filterBrightPoints ? JuliaBrightPointFilter.ALGORITHM : null,
                device.name() + " (Vulkan " + device.apiVersion() + ")", identity);
    }

    /** Draft frames for {@code video}; its timeline is checked frame by frame before rendering. */
    JuliaVideoFramePipeline.FrameRenderer renderer(JuliaVideo video) {
        Objects.requireNonNull(video);
        return new JuliaVideoFramePipeline.FrameRenderer() {
            @Override public void prepare(JuliaVideoTimeline timeline, BooleanSupplier cancelled) {
                // Everything but the constant is the same in every frame and is checked once.
                String settings = settingsReason(video, deviceLimit());
                if (!settings.isEmpty()) {
                    throw new IllegalArgumentException("The video cannot be rendered as a Fast GPU draft: " + settings);
                }
                for (int frame = 0; frame < timeline.frameCount(); frame++) {
                    JuliaVideoFramePipeline.checkCancelled(cancelled);
                    String reason = constantReason(timeline.parameterAt(frame));
                    if (!reason.isEmpty()) {
                        throw new IllegalArgumentException("Frame " + (frame + 1) + " of " + timeline.frameCount()
                                + " cannot be rendered as a Fast GPU draft: " + reason);
                    }
                }
            }

            @Override public int[] render(FractalScene scene, BooleanSupplier cancelled)
                    throws IOException, InterruptedException {
                return renderFrame(video, scene, cancelled);
            }

            @Override public void close() {
                // The render service owns the runtime.
            }
        };
    }

    private int[] renderFrame(JuliaVideo video, FractalScene scene, BooleanSupplier cancelled)
            throws IOException, InterruptedException {
        JuliaVideoFramePipeline.checkCancelled(cancelled);
        RenderJob job = job(scene, video);
        int[] colors = new int[video.width() * video.height()];
        Optional<GpuJuliaPreviewResult> result = gpu.render(new GpuJuliaPreviewRequest(job, grid(job),
                smooth(scene).orElseThrow(), colors, filterBrightPoints));
        // A frame that finishes after cancellation is discarded, as is the unavailable result of a closing runtime.
        JuliaVideoFramePipeline.checkCancelled(cancelled);
        if (result.isEmpty()) {
            throw new IOException("The GPU became unavailable during the Fast GPU draft ("
                    + gpu.capabilityReport().detail() + "). The draft is not continued on the CPU.");
        }
        if (!result.get().rendered()) {
            throw new IOException("A Fast GPU draft frame did not fit the GPU memory budget.");
        }
        if (filterBrightPoints && !result.get().brightPointsFiltered()) {
            // The kernel had room only for the escape flags; this is the same filter, on the CPU.
            int[] filtered = new int[colors.length];
            JuliaBrightPointFilter.apply(colors, filtered, video.width(), video.height(),
                    result.get().escapedPixels());
            return filtered;
        }
        return colors;
    }

    private static GpuDevice device(GpuCapabilityReport report) throws IOException {
        if (!report.supports(GpuNumericCapability.FLOAT32)) {
            String detail = report.detail();
            throw new IOException(detail.isEmpty() ? UNAVAILABLE : UNAVAILABLE + " " + detail);
        }
        return report.selectedDevice().orElseThrow(() -> new IOException(UNAVAILABLE));
    }

    private long deviceLimit() {
        return gpu.capabilityReport().selectedDevice().map(GpuDevice::maxStorageBufferBytes)
                .filter(bytes -> bytes > 0).orElse(Long.MAX_VALUE);
    }

    /**
     * Checks what every frame shares: coloring, iteration limit, memory and the single-precision
     * grid, using the base scene. Its constant, the path's first point, is checked as well.
     */
    private String settingsReason(JuliaVideo video, long maxStorageBufferBytes) {
        FractalScene scene = video.baseScene();
        if (scene.coloring().orbitTrap() != OrbitTrap.NONE) return "Orbit trap coloring is not supported.";
        Optional<SmoothPaletteColoring> coloring = smooth(scene);
        if (coloring.isEmpty() || !(coloring.get().palette() instanceof GradientPalette)) {
            return "It needs smooth gradient palette coloring.";
        }
        RenderJob job = job(scene, video);
        if (job.maxIterations() > GpuJuliaPreviewRequest.MAX_ITERATIONS) {
            return "It supports at most " + GpuJuliaPreviewRequest.MAX_ITERATIONS + " iterations.";
        }
        if (!GpuJuliaPreviewRequest.fitsMemoryBudget(video.width(), video.height(), filterBrightPoints,
                maxStorageBufferBytes)) {
            return "The frame size exceeds the GPU memory budget of "
                    + GpuJuliaPreviewRequest.memoryBudgetBytes() / (1024 * 1024) + " MiB.";
        }
        if (GpuJuliaPreviewRequest.supports(job, grid(job), coloring.get())) return "";
        String constant = constantReason(scene.juliaParameters());
        if (!constant.isEmpty()) return constant;
        return "The view or palette needs more precision than the GPU's single-precision draft provides.";
    }

    /** The kernel's range for the constant, the only property that differs between frames. */
    private static String constantReason(JuliaParameters c) {
        if (Math.abs(c.real()) <= GpuJuliaPreviewRequest.MAX_CONSTANT
                && Math.abs(c.imaginary()) <= GpuJuliaPreviewRequest.MAX_CONSTANT) {
            return "";
        }
        return "The path reaches c = " + c.real() + " + " + c.imaginary()
                + "i; the GPU draft needs both parts within ±4.";
    }

    private static RenderJob job(FractalScene scene, JuliaVideo video) {
        return new RenderJob(FormulaDefinition.forScene(scene), scene.viewport(), video.width(), video.height(),
                scene.iterations().maxIterations(scene.fractal().defaultViewport().scaleExact(),
                        scene.viewport().scaleExact()));
    }

    private static RenderGrid grid(RenderJob job) {
        return RenderGrid.from(job.viewport(), job.width(), job.height());
    }

    private static Optional<SmoothPaletteColoring> smooth(FractalScene scene) {
        if (scene.coloring().histogramColoring()) return Optional.empty();
        ColoringStrategy strategy = scene.coloring().createStrategy();
        return strategy instanceof SmoothPaletteColoring smooth ? Optional.of(smooth) : Optional.empty();
    }

    static void requireDraft(JuliaVideo video, JuliaVideoGpuDraft draft) {
        if ((video.quality() == VideoRenderQuality.FAST_GPU_DRAFT) == (draft == null)) {
            throw new IllegalArgumentException("Fast GPU draft quality needs exactly one GPU draft renderer");
        }
    }
}
