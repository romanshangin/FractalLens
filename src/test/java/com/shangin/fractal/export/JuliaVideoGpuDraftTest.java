package com.shangin.fractal.export;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.gpu.FakeJuliaPreviewRuntime;
import com.shangin.fractal.gpu.GpuCapabilityReport;
import com.shangin.fractal.gpu.GpuDevice;
import com.shangin.fractal.gpu.GpuJuliaPreviewRequest;
import com.shangin.fractal.gpu.GpuJuliaPreviewResult;
import com.shangin.fractal.gpu.GpuNumericCapability;
import com.shangin.fractal.gpu.JuliaBrightPointFilter;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.scene.AntialiasSettings;
import com.shangin.fractal.scene.ColoringSettings;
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
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class JuliaVideoGpuDraftTest {
    @TempDir Path temporary;
    private final FakeJuliaPreviewRuntime runtime = new FakeJuliaPreviewRuntime();
    private final AtomicInteger renders = new AtomicInteger();
    /** Frames the GPU renders before it becomes unavailable. */
    private volatile int availableFrames = Integer.MAX_VALUE;
    private final JuliaVideoGpuDraft.Gpu gpu = new JuliaVideoGpuDraft.Gpu() {
        @Override public boolean isAvailableSnapshot() {
            return runtime.isUsableSnapshotFor(GpuNumericCapability.FLOAT32);
        }

        @Override public GpuCapabilityReport capabilityReport() {
            return runtime.capabilityReport();
        }

        @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request)
                throws InterruptedException {
            if (renders.incrementAndGet() > availableFrames) runtime.setEmptyResult(true);
            return runtime.renderJuliaPreview(request);
        }
    };

    @Test
    void aDraftSequenceHoldsGpuFramesInTimelineOrderAndIsLabeledApproximate() throws Exception {
        var video = video(scene(), path(-0.8, 0.156, 0.285, 0.01), 4, VideoFormat.PNG_SEQUENCE);
        Path directory = temporary.resolve("draft");

        new JuliaVideoPngExport().export(video, new JuliaVideoGpuDraft(gpu, false), directory, false,
                () -> false, ignored -> {});

        var timeline = JuliaVideoTimeline.of(video);
        for (int frame = 0; frame < video.frameCount(); frame++) {
            int expected = FakeJuliaPreviewRuntime.expectedColor(video.baseScene().coloring(),
                    timeline.sceneAt(frame).juliaParameters().real());
            int[] pixels = readPixels(frame(directory, frame), video);
            assertTrue(Arrays.stream(pixels).allMatch(pixel -> pixel == expected), "frame " + frame);
        }
        assertEquals(video.frameCount(), runtime.rendered());
        assertFalse(runtime.lastFilterBrightPoints());
        var manifest = JuliaVideoJobManifest.read(Files.readString(directory.resolve("manifest.json")));
        assertEquals(VideoRenderQuality.FAST_GPU_DRAFT, manifest.video().quality());
        assertEquals(new JuliaVideoJobManifest.GpuDraft(GpuJuliaPreviewRequest.ALGORITHM, null, "fake (Vulkan 1.1)",
                        "vendor=0x0000;device=0x0000;driver=0x00000000;vulkan=1.1"),
                manifest.gpuDraft());
        assertNull(manifest.antialiasAlgorithm());

        // The same job on the same GPU resumes; complete frames are not rendered again.
        new JuliaVideoPngExport().export(video, new JuliaVideoGpuDraft(gpu, false), directory, true,
                () -> false, ignored -> {});
        assertEquals(video.frameCount(), runtime.rendered());
        // A changed filter is another job, refused before any frame renders.
        assertThrows(IOException.class, () -> new JuliaVideoPngExport().export(video,
                new JuliaVideoGpuDraft(gpu, true), directory, true, () -> false, ignored -> {}));
        assertEquals(video.frameCount(), runtime.calls());
    }

    @Test
    void theBrightPointFilterRunsOnTheGpuOrWithItsEscapeFlagsOnTheCpu() throws Exception {
        runtime.showIsolatedBrightPixel();
        var video = video(scene(), path(-0.8, 0.156, 0.285, 0.01), 2, VideoFormat.PNG_SEQUENCE);
        int[] raw = new int[video.width() * video.height()];
        Arrays.fill(raw, 0xff202020);
        raw[video.width() + 1] = 0xffffffff;
        int[] expected = new int[raw.length];
        JuliaBrightPointFilter.apply(raw, expected, video.width(), video.height(), index -> true);
        assertNotEquals(raw[video.width() + 1], expected[video.width() + 1]);

        for (boolean gpuFilter : new boolean[]{true, false}) {
            runtime.refuseGpuFilter(!gpuFilter);
            Path directory = temporary.resolve("filtered-" + gpuFilter);
            new JuliaVideoPngExport().export(video, new JuliaVideoGpuDraft(gpu, true), directory, false,
                    () -> false, ignored -> {});
            assertTrue(runtime.lastFilterBrightPoints());
            assertArrayEquals(expected, readPixels(frame(directory, 1), video), "GPU filter " + gpuFilter);
            var manifest = JuliaVideoJobManifest.read(Files.readString(directory.resolve("manifest.json")));
            assertEquals(JuliaBrightPointFilter.ALGORITHM, manifest.gpuDraft().brightPointFilter());
        }
    }

    @Test
    void aGpuThatBecomesUnavailableStopsTheJobKeepingCompletedFramesWithoutCpuFrames() throws Exception {
        availableFrames = 2;
        var video = video(scene(), path(-0.8, 0.156, 0.285, 0.01), 5, VideoFormat.PNG_SEQUENCE);
        Path directory = temporary.resolve("lost");

        var failure = assertThrows(IOException.class, () -> new JuliaVideoPngExport().export(video,
                new JuliaVideoGpuDraft(gpu, false), directory, false, () -> false, ignored -> {}));

        assertTrue(failure.getMessage().contains("not continued on the CPU"), failure.getMessage());
        assertTrue(Files.isRegularFile(frame(directory, 0)));
        assertTrue(Files.isRegularFile(frame(directory, 1)));
        assertFalse(Files.exists(frame(directory, 2)));
        assertFalse(Files.exists(frame(directory, 3)));
        try (var files = Files.list(directory)) {
            assertTrue(files.noneMatch(file -> file.getFileName().toString().endsWith(".tmp")));
        }
        assertEquals(2, runtime.rendered());
    }

    @Test
    void anUnsupportedFrameIsRefusedBeforeTheDestinationIsPrepared() throws Exception {
        // The path ends outside the GPU range; the export checks every frame before it opens the sequence.
        var outside = video(scene(), path(-0.8, 0.156, 4.5, 0.0), 3, VideoFormat.PNG_SEQUENCE);
        var draft = new JuliaVideoGpuDraft(gpu, false);
        assertTrue(draft.unsupportedReason(outside).contains("±4"), draft.unsupportedReason(outside));
        Path directory = temporary.resolve("outside");

        var refused = assertThrows(IllegalArgumentException.class, () -> new JuliaVideoPngExport().export(
                outside, draft, directory, false, () -> false, ignored -> {}));

        assertTrue(refused.getMessage().startsWith("Frame 3 of 3 cannot be rendered"), refused.getMessage());
        assertFalse(Files.exists(directory), "A refused job creates no directory or lock file");
        assertEquals(0, runtime.calls());
    }

    @Test
    void aCurveThatLeavesTheRangeBetweenKeyframesIsFoundAndTheCheckStopsOnCancellation() throws Exception {
        // Every keyframe is within ±4; the spline overshoots to about 4.14 between the last two.
        var path = new JuliaVideoPath(List.of(new JuliaParameters(0, 0), new JuliaParameters(3.9, 0),
                new JuliaParameters(3.9, 3)));
        var video = new JuliaVideo(scene(), path, JuliaVideoTiming.uniform(), BigDecimal.valueOf(60), 1, 32, 18,
                VideoRenderQuality.FAST_GPU_DRAFT, VideoFormat.PNG_SEQUENCE);
        var draft = new JuliaVideoGpuDraft(gpu, false);
        assertEquals("", draft.unsupportedReason(video));
        var timeline = JuliaVideoTimeline.of(video);

        try (var renderer = draft.renderer(video)) {
            var checks = new AtomicInteger();
            // Cancelled after the first frame's check: the pass stops instead of reaching the overshoot.
            assertThrows(CancellationException.class,
                    () -> renderer.prepare(timeline, () -> checks.incrementAndGet() > 1));
            assertEquals(2, checks.get());
            var refused = assertThrows(IllegalArgumentException.class, () -> renderer.prepare(timeline, () -> false));
            assertTrue(refused.getMessage().matches("Frame [1-5][0-9] of 60 cannot be rendered .*±4\\."),
                    refused.getMessage());
        }
        Path directory = temporary.resolve("overshoot");
        assertThrows(IllegalArgumentException.class, () -> new JuliaVideoPngExport().export(video, draft,
                directory, false, () -> false, ignored -> {}));
        assertFalse(Files.exists(directory));
        assertEquals(0, runtime.calls());
    }

    @Test
    void cancellationBeforeOrDuringTheDeviceQueryWinsOverAnUnavailableGpu() {
        runtime.setAvailable(false);
        var video = video(scene(), path(-0.8, 0.156, 0.285, 0.01), 3, VideoFormat.PNG_SEQUENCE);
        Path directory = temporary.resolve("cancelled-early");
        assertThrows(CancellationException.class, () -> new JuliaVideoPngExport().export(video,
                new JuliaVideoGpuDraft(gpu, false), directory, false, () -> true, ignored -> {}));

        // Cancelled while the query waits for GPU work, before it reports the GPU unavailable.
        var cancelled = new AtomicBoolean();
        var waiting = new JuliaVideoGpuDraft.Gpu() {
            @Override public boolean isAvailableSnapshot() { return false; }
            @Override public GpuCapabilityReport capabilityReport() {
                cancelled.set(true);
                return runtime.capabilityReport();
            }
            @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request) {
                throw new AssertionError("No frame renders after cancellation");
            }
        };
        assertThrows(CancellationException.class, () -> new JuliaVideoPngExport().export(video,
                new JuliaVideoGpuDraft(waiting, false), directory, false, cancelled::get, ignored -> {}));
        assertFalse(Files.exists(directory));
        // Without cancellation the same state is the stated error.
        var unavailable = assertThrows(IOException.class, () -> new JuliaVideoPngExport().export(video,
                new JuliaVideoGpuDraft(gpu, false), directory, false, () -> false, ignored -> {}));
        assertTrue(unavailable.getMessage().startsWith(JuliaVideoGpuDraft.UNAVAILABLE), unavailable.getMessage());
    }

    @Test
    void aSequenceResumesOnlyOnTheSameDeviceAndDriver() throws Exception {
        var video = video(scene(), path(-0.8, 0.156, 0.285, 0.01), 3, VideoFormat.PNG_SEQUENCE);
        Path directory = temporary.resolve("devices");
        new JuliaVideoPngExport().export(video, new JuliaVideoGpuDraft(gpu, false), directory, false,
                () -> false, ignored -> {});
        Files.delete(frame(directory, 2));
        var report = runtime.capabilityReport();
        GpuDevice first = report.selectedDevice().orElseThrow();
        for (GpuDevice other : List.of(
                withIds(first, first.deviceId() + 1, first.driverVersion()),
                withIds(first, first.deviceId(), first.driverVersion() + 1))) {
            assertEquals(first.name(), other.name());
            assertEquals(first.apiVersion(), other.apiVersion());
            assertNotEquals(JuliaVideoGpuDraft.manifestEntry(first, false),
                    JuliaVideoGpuDraft.manifestEntry(other, false));
            var otherGpu = new JuliaVideoGpuDraft.Gpu() {
                @Override public boolean isAvailableSnapshot() { return true; }
                @Override public GpuCapabilityReport capabilityReport() {
                    return new GpuCapabilityReport(report.platform(), report.state(), List.of(other),
                            Optional.of(other), report.detail());
                }
                @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request)
                        throws InterruptedException {
                    return gpu.render(request);
                }
            };
            assertThrows(IOException.class, () -> new JuliaVideoPngExport().export(video,
                    new JuliaVideoGpuDraft(otherGpu, false), directory, true, () -> false, ignored -> {}));
            assertFalse(Files.exists(frame(directory, 2)));
        }
        new JuliaVideoPngExport().export(video, new JuliaVideoGpuDraft(gpu, false), directory, true,
                () -> false, ignored -> {});
        assertTrue(Files.isRegularFile(frame(directory, 2)));
        assertEquals(4, runtime.rendered());
    }

    private static GpuDevice withIds(GpuDevice device, int deviceId, long driverVersion) {
        return new GpuDevice(device.name(), device.apiVersion(), device.vendorId(), deviceId,
                device.computeQueueFamily(), device.maxComputeWorkGroupInvocations(),
                device.maxStorageBufferBytes(), device.numericCapabilities(), driverVersion);
    }

    @Test
    void unsupportedSettingsAreExplainedWithoutWaitingForTheGpu() {
        var draft = new JuliaVideoGpuDraft(gpu, false);
        var path = path(-0.8, 0.156, 0.285, 0.01);
        assertEquals("", draft.unsupportedReason(video(scene(), path, 2, VideoFormat.MP4_H264)));
        var coloring = scene().coloring();
        var trap = scene().withColoring(new ColoringSettings(coloring.palette(),
                coloring.paletteStops(), coloring.colorScale(), coloring.offset(), false, OrbitTrap.values()[1],
                coloring.interiorColor()));
        assertTrue(draft.unsupportedReason(video(trap, path, 2, VideoFormat.PNG_SEQUENCE)).contains("Orbit trap"));
        var deep = scene().withIterations(new IterationSettings(GpuJuliaPreviewRequest.MAX_ITERATIONS + 1, 0));
        assertTrue(draft.unsupportedReason(video(deep, path, 2, VideoFormat.PNG_SEQUENCE)).contains("iterations"));
        var tiny = scene().withViewport(new Viewport("0.1", "0.1", "1e-12"));
        assertTrue(draft.unsupportedReason(video(tiny, path, 2, VideoFormat.PNG_SEQUENCE)).contains("precision"));
        runtime.setAvailable(false);
        assertEquals(JuliaVideoGpuDraft.UNAVAILABLE, draft.unsupportedReason(video(scene(), path, 2,
                VideoFormat.PNG_SEQUENCE)));
        assertFalse(draft.isAvailable());
    }

    @Test
    void qualityAndRendererMustAgree() {
        var base = video(scene(), path(-0.8, 0.156, 0.285, 0.01), 2, VideoFormat.PNG_SEQUENCE);
        var withoutGpu = new JuliaVideo(base.baseScene(), base.path(), base.timing(), base.durationSeconds(),
                base.framesPerSecond(), base.width(), base.height(), VideoRenderQuality.BASE, base.format());
        Path directory = temporary.resolve("mismatch");
        assertThrows(IllegalArgumentException.class, () -> new JuliaVideoPngExport().export(withoutGpu,
                new JuliaVideoGpuDraft(gpu, false), directory, false, () -> false, ignored -> {}));
        assertThrows(IllegalArgumentException.class, () -> new JuliaVideoPngExport().export(base, null,
                directory, false, () -> false, ignored -> {}));
        assertFalse(Files.exists(directory));
    }

    @Test
    void cancellationDuringAGpuFrameDiscardsItAndKeepsEarlierFrames() throws Exception {
        var video = video(scene(), path(-0.8, 0.156, 0.285, 0.01), 4, VideoFormat.PNG_SEQUENCE);
        Path directory = temporary.resolve("cancelled");
        var cancelled = new AtomicBoolean();
        var finished = new CompletableFuture<Throwable>();
        runtime.setGated(true);
        Thread.ofPlatform().start(() -> {
            try {
                new JuliaVideoPngExport().export(video, new JuliaVideoGpuDraft(gpu, false), directory, false,
                        cancelled::get, ignored -> {});
                finished.complete(null);
            } catch (Throwable failure) {
                finished.complete(failure);
            }
        });
        runtime.release();
        // The first frame is published while the second runs ahead and waits in the GPU.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!Files.exists(frame(directory, 0)) || runtime.started() < 2) {
            assertTrue(System.nanoTime() < deadline, "The first frame was not published");
            Thread.onSpinWait();
        }
        cancelled.set(true);
        runtime.release();

        assertInstanceOf(CancellationException.class, finished.get(10, TimeUnit.SECONDS));
        assertTrue(Files.isRegularFile(frame(directory, 0)));
        assertFalse(Files.exists(frame(directory, 1)));
        assertEquals(2, runtime.calls());
    }

    private static FractalScene scene() {
        return FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE)
                .withViewport(new Viewport("0", "0", "3"))
                .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.BASE_ONLY))
                .withIterations(new IterationSettings(120, 0));
    }

    private static JuliaVideoPath path(double real0, double imaginary0, double real1, double imaginary1) {
        return new JuliaVideoPath(List.of(new JuliaParameters(real0, imaginary0),
                new JuliaParameters(real1, imaginary1)));
    }

    private static JuliaVideo video(FractalScene scene, JuliaVideoPath path, int frames, VideoFormat format) {
        return new JuliaVideo(scene, path, JuliaVideoTiming.uniform(), BigDecimal.valueOf(frames), 1, 32, 18,
                VideoRenderQuality.FAST_GPU_DRAFT, format);
    }

    private static int[] readPixels(Path file, JuliaVideo video) throws IOException {
        var image = ImageIO.read(file.toFile());
        assertEquals(video.width(), image.getWidth());
        assertEquals(video.height(), image.getHeight());
        return image.getRGB(0, 0, video.width(), video.height(), null, 0, video.width());
    }

    private static Path frame(Path directory, int frame) {
        return directory.resolve(String.format(Locale.ROOT, "frame-%06d.png", frame));
    }
}
