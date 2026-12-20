package com.shangin.fractal.export;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.gpu.FakeJuliaPreviewRuntime;
import com.shangin.fractal.gpu.GpuCapabilityReport;
import com.shangin.fractal.gpu.GpuJuliaPreviewRequest;
import com.shangin.fractal.gpu.GpuJuliaPreviewResult;
import com.shangin.fractal.gpu.JuliaBrightPointFilter;
import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoJobManifest;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.VideoFormat;
import com.shangin.fractal.scene.VideoRenderQuality;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Scanner;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.MAC)
@EnabledIfSystemProperty(named = "fractal.mp4.tests", matches = "true")
class JuliaVideoMp4ExportTest {
    private static final int BITRATE = 8_000_000;
    @TempDir static Path tools;
    @TempDir Path temporary;

    @BeforeAll static void compileReader() throws Exception {
        assertEquals("", JuliaVideoMp4Export.unavailableReason());
        run("xcrun", "--sdk", "macosx", "clang", "-mmacosx-version-min=11.0",
                "-fobjc-arc", "-Wno-deprecated-declarations",
                "-framework", "Foundation", "-framework", "AVFoundation", "-framework", "CoreMedia",
                "-framework", "CoreVideo", "src/test/macos/ReadMp4.m", "-o", tools.resolve("read-mp4").toString());
    }

    @ParameterizedTest
    @EnumSource(JuliaVideoPath.Playback.class)
    void decodesH264WithTheSharedTimeline(JuliaVideoPath.Playback mode) throws Exception {
        var video = video(VideoFormat.MP4_H264, VideoRenderQuality.BASE);
        if (mode != JuliaVideoPath.Playback.ONE_WAY) {
            var path = JuliaVideoPath.of(List.of(video.path().first(), new JuliaParameters(-0.4, 0.6),
                    video.path().last()), mode);
            var timing = JuliaVideoTiming.boundarySlowdown(new JuliaVideoTiming.BoundaryFieldSettings(44, 32, 60, 4, 0.1));
            video = new JuliaVideo(video.baseScene(), path, timing, video.durationSeconds(), video.framesPerSecond(),
                    video.width(), video.height(), video.quality(), video.format());
        }
        verifyDecodedVideo(video, 0x61766331); // avc1
    }

    @Test void decodesHevcWithTheSharedTimeline() throws Exception {
        verifyDecodedVideo(video(VideoFormat.MP4_HEVC, VideoRenderQuality.ANTIALIASED), 0x68766331); // hvc1
    }

    @Test
    void mp4CanFinishWithOnlyOneFrameAtTargetBitrateAndContainerReserveFree() throws Exception {
        var video = video(VideoFormat.MP4_H264, VideoRenderQuality.BASE);
        var destination = temporary.resolve("Julia.mp4");
        var completed = new AtomicInteger();
        long last = Math.ceilDiv(BITRATE, Byte.SIZE * video.framesPerSecond()) + 2_097_152L;

        JuliaVideoMp4Export.export(video, null, destination, BITRATE, () -> false,
                update -> completed.set(update.completedFrames()),
                () -> completed.get() == video.frameCount() - 1 ? last : Long.MAX_VALUE);

        assertEquals(video.frameCount(), completed.get());
        assertTrue(Files.size(destination) > 0);
        assertOnlyDestination(destination);
    }

    @Test
    void lossOfSpaceAfterOneFramePreservesTheOriginalAndRemovesStaging() throws Exception {
        var video = video(VideoFormat.MP4_H264, VideoRenderQuality.BASE);
        var destination = Files.writeString(temporary.resolve("Julia.mp4"), "original");
        var completed = new AtomicInteger();
        var failure = assertThrows(IOException.class, () -> JuliaVideoMp4Export.export(
                video, null, destination, BITRATE, () -> false, update -> completed.set(update.completedFrames()),
                () -> completed.get() == 0 ? Long.MAX_VALUE : 1));
        assertTrue(failure.getMessage().contains("free space"), failure.getMessage());
        assertEquals(1, completed.get());
        assertEquals("original", Files.readString(destination));
        assertOnlyDestination(destination);
    }

    @Test void cancellationOrFailurePreservesTheDestinationAndRemovesStaging() throws Exception {
        var video = video(VideoFormat.MP4_H264, VideoRenderQuality.BASE);
        Path destination = Files.writeString(temporary.resolve("Julia.mp4"), "original data");
        var cancelled = new AtomicBoolean();
        assertThrows(CancellationException.class, () -> JuliaVideoMp4Export.export(video, destination,
                BITRATE, cancelled::get, progress -> cancelled.set(progress.completedFrames() == 1)));
        assertEquals("original data", Files.readString(destination));
        var failure = new IllegalStateException("Progress failed");
        assertSame(failure, assertThrows(IllegalStateException.class, () -> JuliaVideoMp4Export.export(video,
                destination, BITRATE, () -> false, progress -> {
                    if (progress.completedFrames() == 2) throw failure;
                })));
        assertEquals("original data", Files.readString(destination));
        assertOnlyDestination(destination);
    }

    @Test
    @Timeout(20)
    void writerFinishesWhenFramesArriveAsFastAsTheEncoderAcceptsThem() throws Exception {
        var sample = video(VideoFormat.MP4_H264, VideoRenderQuality.BASE);
        var video = new JuliaVideo(sample.baseScene(), sample.path(), sample.timing(), BigDecimal.ONE,
                120, 640, 360, sample.quality(), sample.format());
        Path staging = temporary.resolve("staging.mp4");
        var pixels = new int[video.width() * video.height()];
        Arrays.fill(pixels, 0xff123456);
        try (var writer = MacMp4Writer.open(staging, JuliaVideoJobManifest.create(video, null),
                Thread.currentThread()::isInterrupted)) {
            for (int frame = 0; frame < video.frameCount(); frame++) writer.writeFrame(frame, pixels);
            writer.finish(video.frameCount());
        }
        assertTrue(Files.size(staging) > 0);
    }

    /**
     * The encoder can replace and free the adaptor's pool on its own thread while a frame is allocated,
     * which crashed the JVM. The library below removes that pool for the rest of this test process, so a
     * frame can only come from a pool the writer owns.
     */
    @Test void framesNeverComeFromTheAdaptorPoolThatTheEncoderCanFree() throws Exception {
        Path library = tools.resolve("libwithout-adaptor-pool.dylib");
        run("xcrun", "--sdk", "macosx", "clang", "-dynamiclib", "-mmacosx-version-min=11.0", "-fobjc-arc",
                "-framework", "Foundation", "-framework", "AVFoundation", "-framework", "CoreVideo",
                "src/test/macos/WithoutAdaptorPool.m", "-o", library.toString());
        System.load(library.toString());
        verifyDecodedVideo(video(VideoFormat.MP4_H264, VideoRenderQuality.BASE), 0x61766331); // avc1
    }

    @Test
    @Timeout(value = 45, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void repeatedCancellationDuringFinalizationDiscardsTheStagingFile() throws Exception {
        var sample = video(VideoFormat.MP4_H264, VideoRenderQuality.BASE);
        var video = new JuliaVideo(sample.baseScene(), sample.path(), sample.timing(), sample.durationSeconds(),
                sample.framesPerSecond(), 640, 360, sample.quality(), sample.format());
        Path destination = Files.writeString(temporary.resolve("Julia.mp4"), "original data");
        Thread coordinator = Thread.currentThread();
        for (int round = 0; round < 30; round++) {
            var lastFrameWritten = new AtomicBoolean();
            var checksAfterLastFrame = new AtomicInteger();
            assertThrows(CancellationException.class, () -> JuliaVideoMp4Export.export(video, destination, BITRATE,
                    // After the last progress update, the first coordinator check precedes finishNative
                    // and the second follows its request to AVFoundation.
                    () -> Thread.currentThread() == coordinator && lastFrameWritten.get()
                            && checksAfterLastFrame.incrementAndGet() >= 2,
                    progress -> lastFrameWritten.set(progress.completedFrames() == video.frameCount())));
            assertEquals("original data", Files.readString(destination));
            assertOnlyDestination(destination);
        }
    }

    /** Holds AVFoundation's cancellation or finalization signal, as a stalled hardware encoder does. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aStalledEncoderReleasesTheCallerAndKeepsStagingUntilItStops(boolean finalizing) throws Exception {
        var video = video(VideoFormat.MP4_H264, VideoRenderQuality.BASE);
        Path destination = Files.writeString(temporary.resolve("Julia.mp4"), "original data");
        Path hold = tools.resolve("hold-encoder");
        Path library = tools.resolve("libstall-mp4-writer.dylib");
        if (!Files.exists(library)) {
            run("xcrun", "--sdk", "macosx", "clang", "-dynamiclib", "-mmacosx-version-min=11.0", "-fobjc-arc",
                    "-DHOLD_FILE=\"" + hold + "\"", "-framework", "Foundation", "-framework", "AVFoundation",
                    "src/test/macos/StallMp4Writer.m", "-o", library.toString());
        }
        System.load(library.toString());
        Thread coordinator = Thread.currentThread();
        var lastProgress = new AtomicInteger();
        var checksAfterLastFrame = new AtomicInteger();
        Files.createFile(hold);
        try {
            assertThrows(CancellationException.class, () -> JuliaVideoMp4Export.export(video, destination, BITRATE,
                    // The second coordinator check after the last frame follows finishNative.
                    () -> finalizing ? Thread.currentThread() == coordinator
                            && lastProgress.get() == video.frameCount() && checksAfterLastFrame.incrementAndGet() >= 2
                            : lastProgress.get() == 1,
                    progress -> lastProgress.set(progress.completedFrames())));
            assertTrue(EncoderRelease.anyStalled());
            assertEquals("original data", Files.readString(destination));
            try (var entries = Files.list(temporary)) {
                assertEquals(2, entries.count(), "The staging folder must outlive the stalled encoder");
            }
            var refused = assertThrows(IOException.class, () -> JuliaVideoMp4Export.export(video, destination,
                    BITRATE, () -> false, ignored -> {}));
            assertTrue(refused.getMessage().contains("still stopping"), refused.getMessage());
        } finally {
            Files.delete(hold);
        }
        while (EncoderRelease.anyStalled() || temporary.toFile().list().length > 1) Thread.sleep(10);
        assertEquals("original data", Files.readString(destination));
        JuliaVideoMp4Export.export(video, destination, BITRATE, () -> false, ignored -> {});
        assertOnlyDestination(destination);
    }

    @Test void aFastGpuDraftEmbedsItsGpuManifestAndALostGpuPreservesTheDestination() throws Exception {
        var runtime = new FakeJuliaPreviewRuntime();
        var renders = new AtomicInteger();
        var lostAfter = new AtomicInteger(Integer.MAX_VALUE);
        JuliaVideoGpuDraft.Gpu gpu = new JuliaVideoGpuDraft.Gpu() {
            @Override public boolean isAvailableSnapshot() { return true; }
            @Override public GpuCapabilityReport capabilityReport() {
                return runtime.capabilityReport();
            }
            @Override public Optional<GpuJuliaPreviewResult> render(
                    GpuJuliaPreviewRequest request) throws InterruptedException {
                if (renders.incrementAndGet() > lostAfter.get()) runtime.setEmptyResult(true);
                return runtime.renderJuliaPreview(request);
            }
        };
        var video = video(VideoFormat.MP4_HEVC, VideoRenderQuality.FAST_GPU_DRAFT);
        Path destination = temporary.resolve("Julia draft.mp4");
        JuliaVideoMp4Export.export(video, new JuliaVideoGpuDraft(gpu, true), destination, BITRATE,
                () -> false, ignored -> {});

        Path manifestPath = temporary.resolve("manifest.json");
        Path decoded = temporary.resolve("decoded.bgra");
        String info = run(tools.resolve("read-mp4").toString(), destination.toString(),
                manifestPath.toString(), decoded.toString());
        var manifest = JuliaVideoJobManifest.read(Files.readString(manifestPath));
        assertEquals(video, manifest.video());
        assertEquals(new JuliaVideoJobManifest.GpuDraft(GpuJuliaPreviewRequest.ALGORITHM,
                JuliaBrightPointFilter.ALGORITHM, "fake (Vulkan 1.1)",
                "vendor=0x0000;device=0x0000;driver=0x00000000;vulkan=1.1"), manifest.gpuDraft());
        var timeline = JuliaVideoFramePipeline.timeline(video, () -> false);
        var pixels = ByteBuffer.wrap(Files.readAllBytes(decoded)).order(ByteOrder.LITTLE_ENDIAN);
        try (var reader = new Scanner(info)) {
            assertEquals(0x68766331, reader.nextInt()); // hvc1
            assertEquals(video.actualDurationSeconds(), readSeconds(reader), 1e-9);
            int[] actual = new int[video.width() * video.height()];
            for (int frame = 0; frame < video.frameCount(); frame++) {
                assertEquals(video.width(), reader.nextInt());
                assertEquals(video.height(), reader.nextInt());
                assertEquals(video.timestampSeconds(frame), readSeconds(reader), 1e-9);
                for (int i = 0; i < actual.length; i++) actual[i] = pixels.getInt();
                int[] expected = new int[actual.length];
                Arrays.fill(expected, FakeJuliaPreviewRuntime.expectedColor(
                        video.baseScene().coloring(), timeline.sceneAt(frame).juliaParameters().real()));
                double error = meanColorError(expected, actual);
                assertTrue(error < 12, "Mean absolute RGB error for draft frame " + frame + ": " + error);
            }
        }
        Files.delete(manifestPath);
        Files.delete(decoded);

        byte[] published = Files.readAllBytes(destination);
        renders.set(0);
        lostAfter.set(2);
        var lost = assertThrows(IOException.class, () -> JuliaVideoMp4Export.export(video,
                new JuliaVideoGpuDraft(gpu, true), destination, BITRATE, () -> false, ignored -> {}));
        assertTrue(lost.getMessage().contains("not continued on the CPU"), lost.getMessage());
        assertArrayEquals(published, Files.readAllBytes(destination));
        assertOnlyDestination(destination);

        // Cancellation before the device query wins over a GPU that is unavailable meanwhile.
        runtime.setAvailable(false);
        assertThrows(CancellationException.class, () -> JuliaVideoMp4Export.export(video,
                new JuliaVideoGpuDraft(gpu, true), destination, BITRATE, () -> true, ignored -> {}));
        assertArrayEquals(published, Files.readAllBytes(destination));
        assertOnlyDestination(destination);
    }

    private void verifyDecodedVideo(JuliaVideo video, int codec) throws Exception {
        Path destination = Files.writeString(temporary.resolve("Julia – render.mp4"), "replace on success");
        var progress = new ArrayList<Integer>();
        JuliaVideoMp4Export.export(video, destination, BITRATE, () -> false,
                update -> progress.add(update.completedFrames()));
        assertEquals(List.of(0, 1, 2, 3, 4, 5), progress);
        assertOnlyDestination(destination);

        Path manifestPath = temporary.resolve("manifest.json");
        Path decoded = temporary.resolve("decoded.bgra");
        String info = run(tools.resolve("read-mp4").toString(), destination.toString(),
                manifestPath.toString(), decoded.toString());
        var manifest = JuliaVideoJobManifest.read(Files.readString(manifestPath));
        assertEquals(video, manifest.video());
        assertEquals(BITRATE, manifest.averageBitrate());
        boolean aa = video.quality() == VideoRenderQuality.ANTIALIASED;
        assertEquals(aa ? AdaptivePngExportService.ALGORITHM_VERSION : null, manifest.antialiasAlgorithm());

        var timeline = JuliaVideoFramePipeline.timeline(video, () -> false);
        var target = new RenderTarget(video.width(), video.height());
        var pixels = ByteBuffer.wrap(Files.readAllBytes(decoded)).order(ByteOrder.LITTLE_ENDIAN);
        try (var reader = new Scanner(info); var renderer = new AdaptivePngExportService()) {
            assertEquals(codec, reader.nextInt());
            assertEquals(video.actualDurationSeconds(), readSeconds(reader), 1e-9);
            var references = new ArrayList<int[]>(video.frameCount());
            for (int frame = 0; frame < video.frameCount(); frame++) {
                references.add(renderer.renderVideoFrame(timeline.sceneAt(frame), target, aa, () -> false));
            }
            int[] actual = new int[video.width() * video.height()];
            for (int frame = 0; frame < video.frameCount(); frame++) {
                assertEquals(video.width(), reader.nextInt());
                assertEquals(video.height(), reader.nextInt());
                // Adjacent presentation times and the asset duration also verify the last frame's hold time.
                assertEquals(video.timestampSeconds(frame), readSeconds(reader), 1e-9);
                for (int i = 0; i < actual.length; i++) actual[i] = pixels.getInt();
                double error = meanColorError(references.get(frame), actual);
                assertTrue(error < 12, "Mean absolute RGB error for frame " + frame + ": " + error);
                for (int other = 0; other < references.size(); other++) {
                    if (other == frame) continue;
                    double wrongFrameError = meanColorError(references.get(other), actual);
                    assertTrue(error < wrongFrameError, "Decoded frame " + frame + " matches frame " + other);
                }
            }
            assertFalse(reader.hasNext());
            assertFalse(pixels.hasRemaining());
        }
    }

    private static double meanColorError(int[] expected, int[] actual) {
        long error = 0;
        for (int i = 0; i < expected.length; i++) {
            for (int shift = 0; shift < 24; shift += 8) {
                error += Math.abs(((actual[i] >>> shift) & 255) - ((expected[i] >>> shift) & 255));
            }
        }
        return (double) error / (3 * expected.length);
    }

    private static double readSeconds(Scanner reader) {
        return (double) reader.nextLong() / reader.nextInt();
    }

    private void assertOnlyDestination(Path destination) throws IOException {
        try (var entries = Files.list(temporary)) {
            assertEquals(List.of(destination), entries.toList());
        }
    }

    private static JuliaVideo video(VideoFormat format, VideoRenderQuality quality) {
        var scene = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE);
        var path = new JuliaVideoPath(List.of(new JuliaParameters(-0.8, 0.156), new JuliaParameters(0.285, 0.01)));
        return new JuliaVideo(scene, path, JuliaVideoTiming.uniform(), new BigDecimal("0.2"), 24,
                160, 120, quality, format);
    }

    private static String run(String... command) throws Exception {
        Path output = Files.createTempFile(tools, "process-", ".log");
        Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "MP4 reader command timed out");
            String text = Files.readString(output);
            assertEquals(0, process.exitValue(), text);
            return text;
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor();
            }
            Files.delete(output);
        }
    }
}
