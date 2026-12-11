package com.shangin.fractal.export;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.gpu.GpuCapabilityReport;
import com.shangin.fractal.gpu.GpuJuliaPreviewRequest;
import com.shangin.fractal.gpu.GpuJuliaPreviewResult;
import com.shangin.fractal.gpu.GpuNumericCapability;
import com.shangin.fractal.gpu.GpuRuntime;
import com.shangin.fractal.gpu.GpuRuntimeFactory;
import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.scene.AntialiasSettings;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.InteractiveRenderMode;
import com.shangin.fractal.scene.IterationSettings;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoJobManifest;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTimeline;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.VideoFormat;
import com.shangin.fractal.scene.VideoRenderQuality;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Compares a Fast GPU draft on the real GPU with the CPU Base frames of the same timeline: spatial
 * differences per frame and temporal flicker (frame-to-frame changes the CPU reference does not
 * have), with and without the bright-point filter. Prints one summary line per variant; results
 * apply only to the device, driver and platform that ran them.
 */
@EnabledIfSystemProperty(named = "fractal.gpu.nativeSmoke", matches = "true")
class JuliaVideoGpuDraftNativeTest {
    private static final int WIDTH = 640;
    private static final int HEIGHT = 360;
    private static final int FRAMES = 48;
    /** A change of a pixel's mean RGB channel the eye reads as a flash between two frames. */
    private static final int FLASH = 64;
    /** A change small enough to call the CPU pixel steady. */
    private static final int STEADY = 8;

    @TempDir Path temporary;

    @Test
    void draftFramesTrackTheCpuReferenceAndTheirFlickerIsMeasured() throws Exception {
        try (GpuRuntime runtime = GpuRuntimeFactory.createDefault()) {
            if (Boolean.getBoolean("fractal.gpu.expectUnavailable")) {
                assertFalse(runtime.isUsableFor(GpuNumericCapability.FLOAT32));
                return;
            }
            assertTrue(runtime.isUsableFor(GpuNumericCapability.FLOAT32), runtime.capabilityReport().toString());
            JuliaVideoGpuDraft.Gpu gpu = gpu(runtime);
            JuliaVideo video = video();
            var timeline = JuliaVideoTimeline.of(video);
            int[][] cpu = new int[FRAMES][];
            try (var renderer = new AdaptivePngExportService()) {
                var target = new RenderTarget(WIDTH, HEIGHT);
                for (int frame = 0; frame < FRAMES; frame++) {
                    cpu[frame] = renderer.renderVideoFrame(timeline.sceneAt(frame), target, false, () -> false);
                }
            }
            for (boolean filter : new boolean[]{false, true}) {
                Path file = temporary.resolve("draft-" + filter + ".gif");
                var draft = new JuliaVideoGpuDraft(gpu, filter);
                long started = System.nanoTime();
                new JuliaVideoGifExport().export(video, draft, file, () -> false, ignored -> {});
                long elapsed = System.nanoTime() - started;
                var manifest = JuliaVideoGifExportTest.embeddedManifest(file);
                assertEquals(VideoRenderQuality.FAST_GPU_DRAFT, manifest.video().quality());
                assertEquals(FRAMES, JuliaVideoGifExportTest.decodeFrames(file).size());
                // Compare the draft frames before GIF quantization, which would add its own palette error.
                Metrics metrics = compare(cpu,
                        JuliaVideoGifExportTest.renderFrames(video, () -> draft.renderer(video), ignored -> {}));
                System.out.printf(Locale.ROOT, "Julia GPU draft %dx%d, %d frames, filter=%s, device=%s: "
                                + "within1=%.4f (min %.4f) over32=%.4f meanAbs=%.3f "
                                + "flickerExcess=%.3f flashPixels=%.5f (cpu %.5f) export=%.1f ms%n",
                        WIDTH, HEIGHT, FRAMES, filter, manifest.gpuDraft().device(), metrics.within1,
                        metrics.minWithin1, metrics.over32, metrics.meanAbs, metrics.flickerExcess,
                        metrics.gpuFlashes, metrics.cpuFlashes, elapsed / 1e6);
                // Approximate draft: most pixels match the CPU reference, boundary pixels may differ.
                assertTrue(metrics.minWithin1 >= 0.9, "Least matching frame: " + metrics.minWithin1);
            }
        }
    }

    private record Metrics(double within1, double minWithin1, double over32, double meanAbs,
                           double flickerExcess, double gpuFlashes, double cpuFlashes) {}

    private static Metrics compare(int[][] cpu, List<int[]> frames) {
        long pixels = (long) WIDTH * HEIGHT;
        long within1 = 0, over32 = 0, absolute = 0, gpuFlashes = 0, cpuFlashes = 0;
        double minWithin1 = 1, excess = 0;
        int[] previous = null;
        for (int frame = 0; frame < FRAMES; frame++) {
            int[] gpu = frames.get(frame);
            long frameWithin1 = 0;
            for (int i = 0; i < gpu.length; i++) {
                int maximum = maximumChannelError(cpu[frame][i], gpu[i]);
                if (maximum <= 1) frameWithin1++;
                if (maximum > 32) over32++;
                absolute += channelErrorSum(cpu[frame][i], gpu[i]);
                if (previous != null) {
                    // Summed channel changes; the thresholds are mean levels, so they scale by three.
                    int gpuChange = channelErrorSum(previous[i], gpu[i]);
                    int cpuChange = channelErrorSum(cpu[frame - 1][i], cpu[frame][i]);
                    excess += Math.max(0, gpuChange - cpuChange) / 3.0;
                    if (gpuChange >= 3 * FLASH && cpuChange <= 3 * STEADY) gpuFlashes++;
                    if (cpuChange >= 3 * FLASH) cpuFlashes++;
                }
            }
            within1 += frameWithin1;
            minWithin1 = Math.min(minWithin1, (double) frameWithin1 / pixels);
            previous = gpu;
        }
        long transitions = pixels * (FRAMES - 1);
        return new Metrics((double) within1 / (pixels * FRAMES), minWithin1, (double) over32 / (pixels * FRAMES),
                absolute / (3.0 * pixels * FRAMES), excess / transitions,
                (double) gpuFlashes / transitions, (double) cpuFlashes / transitions);
    }

    private static int maximumChannelError(int expected, int actual) {
        int maximum = 0;
        for (int shift = 0; shift < 24; shift += 8) {
            maximum = Math.max(maximum, Math.abs(((expected >>> shift) & 255) - ((actual >>> shift) & 255)));
        }
        return maximum;
    }

    /** Absolute differences of the red, green and blue channels, summed before any averaging. */
    static int channelErrorSum(int expected, int actual) {
        int sum = 0;
        for (int shift = 0; shift < 24; shift += 8) {
            sum += Math.abs(((expected >>> shift) & 255) - ((actual >>> shift) & 255));
        }
        return sum;
    }

    private static JuliaVideo video() {
        var scene = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE)
                .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.BASE_ONLY))
                .withIterations(new IterationSettings(300, 0));
        // Dendrite to basilica-like sets across the main cardioid boundary, then into the seahorse valley.
        var path = new JuliaVideoPath(List.of(new JuliaParameters(-0.8, 0.156), new JuliaParameters(-0.75, 0.05),
                new JuliaParameters(-0.123, 0.745), new JuliaParameters(0.285, 0.01)));
        return new JuliaVideo(scene, path, JuliaVideoTiming.uniform(), BigDecimal.valueOf(FRAMES), 1,
                WIDTH, HEIGHT, VideoRenderQuality.FAST_GPU_DRAFT, VideoFormat.GIF);
    }

    private static JuliaVideoGpuDraft.Gpu gpu(GpuRuntime runtime) {
        return new JuliaVideoGpuDraft.Gpu() {
            @Override public boolean isAvailableSnapshot() {
                return runtime.isUsableSnapshotFor(GpuNumericCapability.FLOAT32);
            }
            @Override public GpuCapabilityReport capabilityReport() { return runtime.capabilityReport(); }
            @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request)
                    throws InterruptedException {
                return runtime.renderJuliaPreview(request);
            }
        };
    }
}
