package com.shangin.fractal.export;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.DirectDoubleRenderBackend;
import com.shangin.fractal.render.FormulaDefinition;
import com.shangin.fractal.render.RenderBackend;
import com.shangin.fractal.render.RenderFrame;
import com.shangin.fractal.render.RenderJob;
import com.shangin.fractal.render.RenderRegion;
import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.render.TileTimingStats;
import com.shangin.fractal.scene.AntialiasSettings;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.IterationSettings;
import com.shangin.fractal.scene.InteractiveRenderMode;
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
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class JuliaVideoPngExportTest {
    @TempDir Path temporary;
    private final JuliaVideoPngExport exporter = new JuliaVideoPngExport();

    @Test
    void baseSequenceMatchesCpuBasePassInTimelineOrder() throws Exception {
        var video = video(VideoRenderQuality.BASE, 4);
        var timeline = JuliaVideoTimeline.of(video);
        Path directory = temporary.resolve("base");
        var progress = new ArrayList<JuliaVideoPngExport.Progress>();

        exporter.export(video, directory, false, () -> false, progress::add);

        assertEquals(List.of(0, 1, 2, 3, 4), progress.stream().map(JuliaVideoPngExport.Progress::completedFrames).toList());
        assertTrue(progress.stream().allMatch(value -> value.totalFrames() == 4));
        assertEquals(Optional.empty(), progress.getFirst().remaining());
        assertTrue(progress.get(1).remaining().orElseThrow().isPositive());
        assertEquals(Optional.of(Duration.ZERO), progress.getLast().remaining());
        var expectedManifest = JuliaVideoJobManifest.create(video, null);
        assertTrue(expectedManifest.canResume(manifest(directory)));
        int[] previous = null;
        try (var backend = new DirectDoubleRenderBackend()) {
            for (int index = 0; index < video.frameCount(); index++) {
                FractalScene scene = timeline.sceneAt(index);
                int iterations = scene.iterations().maxIterations(
                        scene.fractal().defaultViewport().scaleExact(), scene.viewport().scaleExact());
                var job = new RenderJob(FormulaDefinition.forScene(scene), scene.viewport(),
                        video.width(), video.height(), iterations);
                var samples = backend.render(RenderFrame.create(job), () -> false, ignored -> {}, null).samplePlane();
                var colors = AdaptivePngExportService.colorBaseFrame(samples, scene.coloring().createStrategy(samples));
                Path expected = temporary.resolve("expected-base.png");
                PngExporter.write(expected, video.width(), video.height(), colors);
                int[] actual = readPixels(frame(directory, index), video);
                assertArrayEquals(readPixels(expected, video), actual);
                assertFalse(Arrays.equals(previous, actual));
                previous = actual;
            }
        }
    }

    @Test
    void antialiasedSequenceMatchesStandaloneExportWithInteractiveAaOff() throws Exception {
        var video = video(VideoRenderQuality.ANTIALIASED, 3);
        Path directory = temporary.resolve("aa");

        exporter.export(video, directory, false, () -> false, ignored -> {});

        assertEquals(AdaptivePngExportService.ALGORITHM_VERSION, manifest(directory).antialiasAlgorithm());
        verifyStandaloneFrames(video, directory);
    }

    @Test
    void deepZoomSequenceMatchesStandaloneExportOnTheSamePreciseGrid() throws Exception {
        var standard = video(VideoRenderQuality.ANTIALIASED, 2);
        var scene = standard.baseScene().withViewport(new Viewport(
                "2.00000000000000000000000000000000000001", "-0.00000000000000000000000000000000000003", "1e-80"));
        var video = new JuliaVideo(scene, standard.path(), standard.timing(), standard.durationSeconds(),
                standard.framesPerSecond(), 19, 16, standard.quality(), standard.format());
        Path directory = temporary.resolve("deep");

        exporter.export(video, directory, false, () -> false, ignored -> {});

        assertEquals(scene.viewport(), manifest(directory).video().baseScene().viewport());
        verifyStandaloneFrames(video, directory);
    }

    private void verifyStandaloneFrames(JuliaVideo video, Path directory) throws Exception {
        var timeline = JuliaVideoTimeline.of(video);
        try (var png = new AdaptivePngExportService()) {
            for (int index = 0; index < video.frameCount(); index++) {
                Path expected = temporary.resolve("standalone.png");
                var completion = new CompletableFuture<Path>();
                png.export(timeline.sceneAt(index), new RenderTarget(video.width(), video.height()), expected,
                        completion::complete, completion::completeExceptionally);
                completion.get(10, TimeUnit.SECONDS);
                assertArrayEquals(readPixels(expected, video), readPixels(frame(directory, index), video));
            }
        }
    }

    @Test
    void boundarySlowdownUsesTheRecordedFieldOnRepeatedJobs() throws Exception {
        var base = video(VideoRenderQuality.BASE, 5);
        var timing = JuliaVideoTiming.boundarySlowdown(new JuliaVideoTiming.BoundaryFieldSettings(44, 32, 60, 4, 0.1));
        var video = new JuliaVideo(base.baseScene(), base.path(), timing, base.durationSeconds(),
                base.framesPerSecond(), base.width(), base.height(), base.quality(), base.format());
        Path first = temporary.resolve("first");
        Path second = temporary.resolve("second");
        exporter.export(video, first, false, () -> false, ignored -> {});
        exporter.export(video, second, false, () -> false, ignored -> {});
        assertEquals(timing, manifest(first).video().timing());
        for (int index = 0; index < video.frameCount(); index++) {
            assertArrayEquals(Files.readAllBytes(frame(first, index)), Files.readAllBytes(frame(second, index)));
        }
    }

    @Test
    void resumeKeepsCompleteFramesAndRebuildsMissingOrDamagedFrames() throws Exception {
        var video = video(VideoRenderQuality.BASE, 4);
        Path directory = temporary.resolve("resume");
        exporter.export(video, directory, false, () -> false, ignored -> {});
        var stamp = FileTime.from(Instant.parse("2000-01-01T00:00:00Z"));
        Files.setLastModifiedTime(frame(directory, 0), stamp);
        byte[] expectedSecond = Files.readAllBytes(frame(directory, 1));
        byte[] expectedThird = Files.readAllBytes(frame(directory, 2));
        byte[] expectedLast = Files.readAllBytes(frame(directory, 3));
        Files.write(frame(directory, 1), Arrays.copyOf(expectedSecond, expectedSecond.length - 12));
        byte[] badCrc = expectedThird.clone();
        badCrc[badCrc.length - 1] ^= 1;
        Files.write(frame(directory, 2), badCrc);
        Files.delete(frame(directory, 3));
        Path staging = Files.writeString(directory.resolve(".fractallens-stage-123.tmp"), "unfinished");

        var progress = new ArrayList<JuliaVideoPngExport.Progress>();
        exporter.export(video, directory, true, () -> false, progress::add);

        assertEquals(List.of(1, 2, 3, 4), progress.stream().map(JuliaVideoPngExport.Progress::completedFrames).toList());
        assertEquals(stamp, Files.getLastModifiedTime(frame(directory, 0)));
        assertArrayEquals(expectedSecond, Files.readAllBytes(frame(directory, 1)));
        assertArrayEquals(expectedThird, Files.readAllBytes(frame(directory, 2)));
        assertArrayEquals(expectedLast, Files.readAllBytes(frame(directory, 3)));
        assertFalse(Files.exists(staging));
        progress.clear();
        exporter.export(video, directory, true, () -> false, progress::add);
        assertEquals(List.of(new JuliaVideoPngExport.Progress(4, 4, Optional.of(Duration.ZERO))), progress);
    }

    @Test
    void resumeIgnoresOsMetadataAndPreservesCompletedFrames() throws Exception {
        var video = video(VideoRenderQuality.BASE, 3);
        Path directory = temporary.resolve("resume-with-metadata");
        exporter.export(video, directory, false, () -> false, ignored -> {});
        Files.delete(frame(directory, 2));
        var metadata = writeOsMetadata(directory);
        var progress = new ArrayList<JuliaVideoPngExport.Progress>();

        exporter.export(video, directory, true, () -> false, progress::add);

        assertEquals(List.of(2, 3), progress.stream().map(JuliaVideoPngExport.Progress::completedFrames).toList());
        assertTrue(Files.isRegularFile(frame(directory, 2)));
        for (Path file : metadata) assertEquals("metadata", Files.readString(file));
    }

    @Test
    void newSequenceAcceptsDirectoryContainingOnlyOsMetadata() throws Exception {
        var video = video(VideoRenderQuality.BASE, 3);
        Path directory = Files.createDirectory(temporary.resolve("new-with-metadata"));
        var metadata = writeOsMetadata(directory);

        exporter.export(video, directory, false, () -> false, ignored -> {});

        assertTrue(Files.isRegularFile(frame(directory, 2)));
        for (Path file : metadata) assertEquals("metadata", Files.readString(file));
    }

    @Test
    void rejectsUnknownHiddenFileAndMetadataNamedDirectoryOnResume() throws Exception {
        var video = video(VideoRenderQuality.BASE, 3);
        Path directory = temporary.resolve("unexpected-resume-entries");
        exporter.export(video, directory, false, () -> false, ignored -> {});
        Path unrelated = Files.writeString(directory.resolve(".unrelated"), "keep");

        assertThrows(IOException.class, () -> exporter.export(video, directory, true, () -> false, ignored -> {}));
        assertEquals("keep", Files.readString(unrelated));
        Files.delete(unrelated);
        Path impostor = Files.createDirectory(directory.resolve(".DS_Store"));
        assertThrows(IOException.class, () -> exporter.export(video, directory, true, () -> false, ignored -> {}));
        assertTrue(Files.isDirectory(impostor));
    }

    private static List<Path> writeOsMetadata(Path directory) throws IOException {
        var paths = new ArrayList<Path>();
        for (String name : List.of(".DS_Store", "._frame-000000.png", "Thumbs.db", "DESKTOP.INI")) {
            paths.add(Files.writeString(directory.resolve(name), "metadata"));
        }
        return paths;
    }

    @Test
    void rejectsNewAndIncompatibleJobsInAnExistingSequenceWithoutChangingIt() throws Exception {
        Path directory = temporary.resolve("existing");
        var longer = video(VideoRenderQuality.BASE, 4);
        var shorter = video(VideoRenderQuality.BASE, 3);
        exporter.export(longer, directory, false, () -> false, ignored -> {});
        byte[] manifest = Files.readAllBytes(directory.resolve("manifest.json"));
        byte[] last = Files.readAllBytes(frame(directory, 3));

        assertThrows(IOException.class, () -> exporter.export(shorter, directory, false, () -> false, ignored -> {}));
        assertThrows(IOException.class, () -> exporter.export(shorter, directory, true, () -> false, ignored -> {}));
        assertThrows(IOException.class, () -> exporter.export(
                video(VideoRenderQuality.ANTIALIASED, 4), directory, true, () -> false, ignored -> {}));

        assertArrayEquals(manifest, Files.readAllBytes(directory.resolve("manifest.json")));
        assertArrayEquals(last, Files.readAllBytes(frame(directory, 3)));
    }

    @Test
    void rejectsUnsupportedQualityAndUnrelatedFilesBeforePublishingAnything() throws Exception {
        Path invalid = temporary.resolve("invalid");
        assertThrows(IllegalArgumentException.class, () -> exporter.export(
                video(VideoRenderQuality.FAST_GPU_DRAFT, 3), invalid, false, () -> false, ignored -> {}));
        assertFalse(Files.exists(invalid));

        Path directory = Files.createDirectory(temporary.resolve("nonempty"));
        Path other = Files.writeString(directory.resolve("unrelated.txt"), "keep");
        var job = video(VideoRenderQuality.BASE, 3);
        assertThrows(IOException.class, () -> exporter.export(job, directory, false, () -> false, ignored -> {}));
        assertThrows(IOException.class, () -> exporter.export(job, directory, true, () -> false, ignored -> {}));
        assertEquals("keep", Files.readString(other));
        try (var files = Files.list(directory)) {
            assertEquals(List.of(other), files.toList());
        }
    }

    @Test
    void publicationFailurePreservesCompletedFramesAndRemovesStaging() throws Exception {
        Path directory = temporary.resolve("write-failure");
        var video = video(VideoRenderQuality.BASE, 4);
        Path blocked = frame(directory, 1);
        IOException error = assertThrows(IOException.class, () ->
                exporter.export(video, directory, false, () -> false, progress -> {
                    if (progress.completedFrames() == 1) assertDoesNotThrow(() -> Files.createDirectory(blocked));
                }));

        assertTrue(error.getMessage().contains(blocked.getFileName().toString()));
        assertTrue(Files.isRegularFile(frame(directory, 0)));
        assertTrue(Files.isDirectory(blocked));
        assertFalse(Files.exists(frame(directory, 2)));
        assertNoStaging(directory);
        Files.delete(blocked);
        exporter.export(video, directory, true, () -> false, ignored -> {});
        assertTrue(Files.isRegularFile(frame(directory, 3)));
    }

    @Test
    void cancellationWaitsForTheRenderAheadAndKeepsOnlyPublishedFrames() throws Exception {
        var aheadStarted = new CountDownLatch(1);
        var cancellationObserved = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var published = new CountDownLatch(1);
        var cancelled = new AtomicBoolean();
        var calls = new AtomicInteger();
        Path directory = temporary.resolve("cancelled");
        var video = video(VideoRenderQuality.BASE, 4);
        var controlled = new JuliaVideoPngExport(() -> new AdaptivePngExportService(new RenderBackend() {
            private final DirectDoubleRenderBackend backend = new DirectDoubleRenderBackend();

            @Override
            public RenderFrame render(RenderFrame frame, BooleanSupplier stop, Consumer<RenderRegion> progress,
                                      Consumer<TileTimingStats> timing) throws InterruptedException {
                if (calls.incrementAndGet() == 2) {
                    aheadStarted.countDown();
                    assertTrue(published.await(10, TimeUnit.SECONDS));
                    assertTrue(stop.getAsBoolean());
                    cancellationObserved.countDown();
                    assertTrue(release.await(10, TimeUnit.SECONDS));
                    return frame;
                }
                return backend.render(frame, stop, progress, timing);
            }

            @Override
            public void close() {
                backend.close();
            }
        }));

        try (var caller = Executors.newSingleThreadExecutor()) {
            var completion = caller.submit(() -> assertThrows(CancellationException.class, () ->
                    controlled.export(video, directory, false, cancelled::get, progress -> {
                        if (progress.completedFrames() == 1) {
                            assertDoesNotThrow(() -> assertTrue(aheadStarted.await(10, TimeUnit.SECONDS)));
                            cancelled.set(true);
                            published.countDown();
                        }
                    })));
            try {
                assertTrue(cancellationObserved.await(10, TimeUnit.SECONDS));
                assertFalse(completion.isDone());
                assertEquals(2, calls.get());
                assertTrue(Files.isRegularFile(frame(directory, 0)));
                assertFalse(Files.exists(frame(directory, 1)));
                assertThrows(IOException.class,
                        () -> exporter.export(video, directory, true, () -> false, ignored -> {}));
            } finally {
                release.countDown();
            }
            completion.get(10, TimeUnit.SECONDS);
        }
        assertNoStaging(directory);
        exporter.export(video, directory, true, () -> false, ignored -> {});
        assertTrue(Files.isRegularFile(frame(directory, 3)));
    }

    @Test
    void cancelDuringEncodingRemovesTemporaryFrame() throws Exception {
        var video = video(VideoRenderQuality.BASE, 4);
        var inFrame = new AtomicBoolean();
        Path directory = temporary.resolve("encoding-cancel");
        try (var writer = PngSequenceWriter.open(directory, JuliaVideoJobManifest.create(video, null),
                false, () -> inFrame.get() && stagingHasEncodedBytes(directory))) {
            writer.begin();
            int[] pixels = new int[video.width() * video.height()];
            writer.writeFrame(0, pixels);
            inFrame.set(true);
            assertThrows(CancellationException.class, () -> writer.writeFrame(1, pixels));
            assertEquals(1, writer.completedCount());
        }
        assertTrue(Files.isRegularFile(directory.resolve("manifest.json")));
        assertTrue(Files.isRegularFile(frame(directory, 0)));
        assertFalse(Files.exists(frame(directory, 1)));
        assertNoStaging(directory);
    }

    private static boolean stagingHasEncodedBytes(Path directory) {
        return assertDoesNotThrow(() -> {
            try (var staged = Files.newDirectoryStream(directory, ".fractallens-stage-*.tmp")) {
                for (Path file : staged) {
                    if (Files.size(file) > 0) return true;
                }
                return false;
            }
        });
    }

    private static int[] readPixels(Path file, JuliaVideo video) throws IOException {
        var image = ImageIO.read(file.toFile());
        assertEquals(video.width(), image.getWidth());
        assertEquals(video.height(), image.getHeight());
        return image.getRGB(0, 0, video.width(), video.height(), null, 0, video.width());
    }

    private static JuliaVideoJobManifest manifest(Path directory) throws IOException {
        return JuliaVideoJobManifest.read(Files.readString(directory.resolve("manifest.json")));
    }

    private static void assertNoStaging(Path directory) throws IOException {
        try (var files = Files.list(directory)) {
            assertTrue(files.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")));
        }
    }

    private static Path frame(Path directory, int i) {
        return directory.resolve(String.format(Locale.ROOT, "frame-%06d.png", i));
    }

    private static JuliaVideo video(VideoRenderQuality quality, int frameCount) {
        var scene = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE)
                .withViewport(new Viewport("-0.0123456789012345678901", "0.1", "1.7"))
                .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.BASE_ONLY))
                .withIterations(new IterationSettings(75, 19));
        var path = new JuliaVideoPath(List.of(new JuliaParameters(-0.8, 0.156), new JuliaParameters(0.285, 0.01)));
        return new JuliaVideo(scene, path, JuliaVideoTiming.uniform(), BigDecimal.valueOf(frameCount),
                1, 67, 38, quality, VideoFormat.PNG_SEQUENCE);
    }
}
