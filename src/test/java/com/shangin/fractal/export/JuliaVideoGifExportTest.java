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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.FileImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class JuliaVideoGifExportTest {
    private static final String GIF_METADATA = "javax_imageio_gif_image_1.0";

    @TempDir Path temporary;
    private final JuliaVideoGifExport exporter = new JuliaVideoGifExport();

    @Test
    void baseFramesMatchTheCpuBasePassBeforeEncodingInTimelineOrder() throws Exception {
        var video = video(VideoRenderQuality.BASE, 4);
        var timeline = JuliaVideoTimeline.of(video);
        var progress = new ArrayList<VideoExportProgress>();

        List<int[]> frames = renderFrames(video, progress::add);

        assertEquals(List.of(0, 1, 2, 3, 4), progress.stream().map(VideoExportProgress::completedFrames).toList());
        assertTrue(progress.stream().allMatch(value -> value.totalFrames() == 4));
        assertEquals(Optional.empty(), progress.getFirst().remaining());
        assertTrue(progress.get(1).remaining().orElseThrow().isPositive());
        assertEquals(Optional.of(Duration.ZERO), progress.getLast().remaining());
        int[] previous = null;
        try (var backend = new DirectDoubleRenderBackend()) {
            for (int index = 0; index < video.frameCount(); index++) {
                FractalScene scene = timeline.sceneAt(index);
                int iterations = scene.iterations().maxIterations(
                        scene.fractal().defaultViewport().scaleExact(), scene.viewport().scaleExact());
                var job = new RenderJob(FormulaDefinition.forScene(scene), scene.viewport(),
                        video.width(), video.height(), iterations);
                var samples = backend.render(RenderFrame.create(job), () -> false, ignored -> {}, null).samplePlane();
                int[] expected = AdaptivePngExportService.colorBaseFrame(samples, scene.coloring().createStrategy(samples));
                assertArrayEquals(expected, frames.get(index));
                assertFalse(Arrays.equals(previous, frames.get(index)));
                previous = frames.get(index);
            }
        }
    }

    @Test
    void antialiasedFramesMatchStandaloneExportWithInteractiveAaOff() throws Exception {
        verifyStandaloneFrames(video(VideoRenderQuality.ANTIALIASED, 3));
    }

    @Test
    void deepZoomFramesMatchStandaloneExportOnTheSamePreciseGrid() throws Exception {
        var standard = video(VideoRenderQuality.ANTIALIASED, 2);
        var scene = standard.baseScene().withViewport(new Viewport(
                "2.00000000000000000000000000000000000001", "-0.00000000000000000000000000000000000003", "1e-80"));
        verifyStandaloneFrames(new JuliaVideo(scene, standard.path(), standard.timing(), standard.durationSeconds(),
                standard.framesPerSecond(), 19, 16, standard.quality(), standard.format()));
    }

    private void verifyStandaloneFrames(JuliaVideo video) throws Exception {
        List<int[]> frames = renderFrames(video, ignored -> {});
        var timeline = JuliaVideoTimeline.of(video);
        try (var png = new AdaptivePngExportService()) {
            for (int index = 0; index < video.frameCount(); index++) {
                Path expected = temporary.resolve("standalone.png");
                var completion = new CompletableFuture<Path>();
                png.export(timeline.sceneAt(index), new RenderTarget(video.width(), video.height()), expected,
                        completion::complete, completion::completeExceptionally);
                completion.get(10, TimeUnit.SECONDS);
                var image = ImageIO.read(expected.toFile());
                assertArrayEquals(image.getRGB(0, 0, video.width(), video.height(), null, 0, video.width()),
                        opaque(frames.get(index)));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(JuliaVideoPath.Playback.class)
    void theGifLoopsForeverWithTimelineDelaysAndCarriesTheManifest(JuliaVideoPath.Playback mode) throws Exception {
        var base = video(VideoRenderQuality.ANTIALIASED, 1);
        var path = mode == JuliaVideoPath.Playback.ONE_WAY ? base.path()
                : JuliaVideoPath.of(List.of(base.path().first(), new JuliaParameters(-0.4, 0.6), base.path().last()), mode);
        var timing = mode == JuliaVideoPath.Playback.ONE_WAY ? base.timing()
                : JuliaVideoTiming.boundarySlowdown(new JuliaVideoTiming.BoundaryFieldSettings(44, 32, 60, 4, 0.1));
        var video = new JuliaVideo(base.baseScene(), path, timing, new BigDecimal("0.2"), 30,
                base.width(), base.height(), base.quality(), base.format());
        Path file = temporary.resolve("Julia.gif");
        List<int[]> rendered = renderFrames(video, ignored -> {});

        exporter.export(video, file, () -> false, ignored -> {});

        try (var input = ImageIO.createImageInputStream(file.toFile())) {
            ImageReader reader = ImageIO.getImageReadersByFormatName("gif").next();
            reader.setInput(input);
            assertEquals(6, reader.getNumImages(true));
            var delays = new ArrayList<Integer>();
            for (int index = 0; index < 6; index++) {
                BufferedImage image = reader.read(index);
                assertEquals(video.width(), image.getWidth());
                assertEquals(video.height(), image.getHeight());
                assertCloseColors(rendered.get(index), image);
                var tree = (IIOMetadataNode) reader.getImageMetadata(index).getAsTree(GIF_METADATA);
                delays.add(Integer.parseInt(child(tree, "GraphicControlExtension").getAttribute("delayTime")));
                if (index > 0) {
                    assertNull(child(tree, "CommentExtensions"));
                    assertNull(child(tree, "ApplicationExtensions"));
                }
            }
            assertEquals(List.of(3, 4, 3, 3, 4, 3), delays);
            assertEquals(JuliaVideoGifExport.playbackSeconds(video),
                    delays.stream().mapToInt(Integer::intValue).sum() / 100.0);
            var first = (IIOMetadataNode) reader.getImageMetadata(0).getAsTree(GIF_METADATA);
            var loop = child(child(first, "ApplicationExtensions"), "ApplicationExtension");
            assertEquals("NETSCAPE", loop.getAttribute("applicationID"));
            assertEquals("2.0", loop.getAttribute("authenticationCode"));
            assertArrayEquals(new byte[] {1, 0, 0}, (byte[]) loop.getUserObject());
            String comment = child(child(first, "CommentExtensions"), "CommentExtension").getAttribute("value");
            String json = new String(comment.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
            var manifest = JuliaVideoJobManifest.read(json);
            assertEquals(JuliaVideoJobManifest.create(video, AdaptivePngExportService.ALGORITHM_VERSION).write(),
                    manifest.write());
            reader.dispose();
        }
    }

    @Test
    void delaysAddUpToTheTimelineAndPlayersNeverSeeLessThanTwoCentiseconds() {
        for (int fps = 1; fps <= VideoFormat.GIF.maxFramesPerSecond(); fps++) {
            int frames = 3 * fps + 7;
            int total = 0;
            for (int frame = 0; frame < frames; frame++) {
                int delay = GifSequenceWriter.delayCentiseconds(frame, fps);
                assertTrue(delay >= 2, fps + " fps, frame " + frame);
                total += delay;
            }
            assertEquals(Math.round(frames * 100.0 / fps), total, fps + " fps");
        }
        assertEquals(100, GifSequenceWriter.delayCentiseconds(0, 1));
        assertEquals(2, GifSequenceWriter.delayCentiseconds(17, 50));
    }

    @Test
    void playbackTimeIsTheSumOfTheEncodedDelays() {
        var base = video(VideoRenderQuality.BASE, 2);
        var video = new JuliaVideo(base.baseScene(), base.path(), base.timing(), new BigDecimal("1.05"), 30,
                base.width(), base.height(), base.quality(), base.format());
        int total = 0;
        for (int frame = 0; frame < video.frameCount(); frame++) {
            total += GifSequenceWriter.delayCentiseconds(frame, 30);
        }

        assertEquals(32, video.frameCount());
        assertEquals(107, total, "The timeline's 1.0666… seconds rounds to whole hundredths");
        assertEquals(1.07, JuliaVideoGifExport.playbackSeconds(video));
    }

    @Test
    void boundarySlowdownGivesIdenticalFilesOnRepeatedJobs() throws Exception {
        var base = video(VideoRenderQuality.BASE, 5);
        var timing = JuliaVideoTiming.boundarySlowdown(new JuliaVideoTiming.BoundaryFieldSettings(44, 32, 60, 4, 0.1));
        var video = new JuliaVideo(base.baseScene(), base.path(), timing, base.durationSeconds(),
                base.framesPerSecond(), base.width(), base.height(), base.quality(), base.format());
        Path first = temporary.resolve("first.gif");
        Path second = temporary.resolve("second.gif");

        exporter.export(video, first, () -> false, ignored -> {});
        exporter.export(video, second, () -> false, ignored -> {});

        assertArrayEquals(Files.readAllBytes(first), Files.readAllBytes(second));
        assertTrue(new String(Files.readAllBytes(first), StandardCharsets.ISO_8859_1).contains("BOUNDARY_SLOWDOWN"));
    }

    @Test
    void storageChecksIncludeTheCurrentFrameAndKeepTheFileReserve() throws Exception {
        var free = new AtomicInteger(99);
        assertThrows(IOException.class, () ->
                JuliaVideoStorage.check(temporary, 3, remaining -> 10 + 30L * remaining, free::get));
        free.set(100);
        var storage = JuliaVideoStorage.check(temporary, 3, remaining -> 10 + 30L * remaining, free::get);
        var writer = storage.guard((frame, pixels) -> {});
        writer.writeFrame(0, new int[0]);
        free.set(70);
        writer.writeFrame(1, new int[0]);
        free.set(39);
        assertThrows(IOException.class, () -> writer.writeFrame(2, new int[0]));
    }

    @Test
    void compressedGifCanFinishWithOnlyTheLastFrameBudgetFree() throws Exception {
        var base = video(VideoRenderQuality.BASE, 30);
        var video = new JuliaVideo(base.baseScene(), base.path(), base.timing(), BigDecimal.ONE,
                30, 640, 480, base.quality(), base.format());
        var destination = temporary.resolve("Julia.gif");
        var completed = new AtomicInteger();
        long full = JuliaVideoGifExport.estimatedBytes(video);
        long last = JuliaVideoGifExport.estimatedBytes(video.width(), video.height(), 1);

        exporter.export(video, null, destination, () -> false, update -> completed.set(update.completedFrames()),
                () -> completed.get() == 29 ? last : full);

        assertEquals(30, completed.get());
        assertTrue(Files.size(destination) < full - last, "The old whole-file check would refuse the last frame");
        assertNoStaging();
    }

    @Test
    void lossOfSpaceAfterOneFramePreservesTheOriginalAndRemovesStaging() throws Exception {
        var video = video(VideoRenderQuality.BASE, 3);
        var destination = Files.writeString(temporary.resolve("Julia.gif"), "original");
        var completed = new AtomicInteger();
        var failure = assertThrows(IOException.class, () -> exporter.export(
                video, null, destination, () -> false, update -> completed.set(update.completedFrames()),
                () -> completed.get() == 0 ? Long.MAX_VALUE : 1));
        assertTrue(failure.getMessage().contains("free space"), failure.getMessage());
        assertEquals(1, completed.get());
        assertEquals("original", Files.readString(destination));
        assertNoStaging();
    }

    @Test
    void anExistingFileIsReplacedOnlyByACompleteGif() throws Exception {
        var video = video(VideoRenderQuality.BASE, 3);
        Path file = Files.writeString(temporary.resolve("Julia.gif"), "earlier");

        assertThrows(IllegalStateException.class, () -> exporter.export(video, file, () -> false, progress -> {
            if (progress.completedFrames() == 2) throw new IllegalStateException("Progress failed");
        }));
        assertEquals("earlier", Files.readString(file));
        assertNoStaging();

        exporter.export(video, file, () -> false, ignored -> {});
        try (var input = ImageIO.createImageInputStream(file.toFile())) {
            ImageReader reader = ImageIO.getImageReadersByFormatName("gif").next();
            reader.setInput(input);
            assertEquals(3, reader.getNumImages(true));
            reader.dispose();
        }
        assertNoStaging();
    }

    @Test
    void rejectsUnsupportedSettingsAndDestinationsBeforeWritingAnything() throws Exception {
        Path file = temporary.resolve("invalid.gif");
        assertThrows(IllegalArgumentException.class, () -> exporter.export(
                video(VideoRenderQuality.FAST_GPU_DRAFT, 3), file, () -> false, ignored -> {}));
        var gif = video(VideoRenderQuality.BASE, 2);
        var mp4 = new JuliaVideo(gif.baseScene(), gif.path(), gif.timing(), gif.durationSeconds(),
                gif.framesPerSecond(), 68, 38, gif.quality(), VideoFormat.MP4_H264);
        assertThrows(IllegalArgumentException.class, () -> exporter.export(mp4, file, () -> false, ignored -> {}));
        assertThrows(IOException.class, () -> exporter.export(
                gif, temporary.resolve("missing").resolve("Julia.gif"), () -> false, ignored -> {}));
        Path folder = Files.createDirectory(temporary.resolve("folder.gif"));
        assertThrows(IOException.class, () -> exporter.export(gif, folder, () -> false, ignored -> {}));

        assertTrue(Files.isDirectory(folder));
        try (var files = Files.list(temporary)) {
            assertEquals(List.of(folder), files.toList());
        }
    }

    @Test
    void cancellationWaitsForTheRenderAheadAndPublishesNothing() throws Exception {
        var aheadStarted = new CountDownLatch(1);
        var cancellationObserved = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var published = new CountDownLatch(1);
        var cancelled = new AtomicBoolean();
        var calls = new AtomicInteger();
        Path file = Files.writeString(temporary.resolve("cancelled.gif"), "earlier");
        var video = video(VideoRenderQuality.BASE, 4);
        var controlled = new JuliaVideoGifExport(() -> new AdaptivePngExportService(new RenderBackend() {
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
                    controlled.export(video, file, cancelled::get, progress -> {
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
            } finally {
                release.countDown();
            }
            completion.get(10, TimeUnit.SECONDS);
        }
        assertEquals("earlier", Files.readString(file));
        assertNoStaging();
    }

    @Test
    void cancellationDuringFrameEncodingAbortsTheWriterAndKeepsTheExistingFile() throws Exception {
        var base = video(VideoRenderQuality.BASE, 3);
        var video = new JuliaVideo(base.baseScene(), base.path(), base.timing(), base.durationSeconds(),
                base.framesPerSecond(), 512, 512, base.quality(), base.format());
        Path file = Files.writeString(temporary.resolve("Julia.gif"), "earlier");
        var armed = new AtomicBoolean();
        var cancelled = new AtomicBoolean();
        var streams = new ArrayList<RecordingStream>();
        BooleanSupplier cancellation = () -> {
            // Cancel from inside the JDK writer's progress callback, after the palette of frame 1 is built.
            if (armed.get() && insideEncoderCallback() && cancelled.compareAndSet(false, true)) {
                streams.getFirst().markCancelled();
            }
            return cancelled.get();
        };
        var controlled = new JuliaVideoGifExport(AdaptivePngExportService::new, (staging, manifest, stop) -> {
            var stream = new RecordingStream(staging, () -> false);
            streams.add(stream);
            return GifSequenceWriter.open(stream, manifest, stop);
        });

        assertThrows(CancellationException.class, () -> controlled.export(video, file, cancellation, progress -> {
            if (progress.completedFrames() == 1) armed.set(true);
        }));

        assertTrue(cancelled.get(), "The encoder callback observed the cancellation");
        var stream = streams.getFirst();
        assertTrue(stream.bytesBeforeCancellation() > 0, "Frame 0 was encoded before the cancellation");
        // The JDK writer reports imageStarted before writing any block of the frame, so an abort there
        // writes nothing; without the abort the rest of frame 1 would follow.
        assertEquals(0, stream.bytesAfterCancellation());
        assertEquals("earlier", Files.readString(file));
        assertNoStaging();
    }

    @Test
    void aWriteFailureAfterTheFirstFrameKeepsTheExistingFileAndRemovesStaging() throws Exception {
        assertWriteFailureKeepsExistingFile(1);
    }

    @Test
    void aTrailerWriteFailureKeepsTheExistingFileAndRemovesStaging() throws Exception {
        assertWriteFailureKeepsExistingFile(3);
    }

    private void assertWriteFailureKeepsExistingFile(int failAfterFrames) throws Exception {
        var video = video(VideoRenderQuality.BASE, 3);
        Path file = Files.writeString(temporary.resolve("Julia.gif"), "earlier");
        var failing = new AtomicBoolean();
        var opened = new AtomicInteger();
        var controlled = new JuliaVideoGifExport(AdaptivePngExportService::new, (staging, manifest, stop) -> {
            opened.incrementAndGet();
            return GifSequenceWriter.open(new RecordingStream(staging, failing::get), manifest, stop);
        });

        IOException failure = assertThrows(IOException.class, () -> controlled.export(video, file, () -> false,
                progress -> {
                    if (progress.completedFrames() == failAfterFrames) failing.set(true);
                }));

        Throwable cause = failure;
        while (cause != null && !"Injected write failure".equals(cause.getMessage())) cause = cause.getCause();
        assertNotNull(cause, "The injected failure is reported: " + failure);
        assertEquals(1, opened.get());
        assertEquals("earlier", Files.readString(file));
        assertNoStaging();
    }

    private static boolean insideEncoderCallback() {
        String listener = GifSequenceWriter.class.getName() + "$CancellationProgress";
        return StackWalker.getInstance().walk(frames -> frames.anyMatch(f -> f.getClassName().equals(listener)));
    }

    /** A file output that counts bytes around a cancellation and can fail every later write. */
    private static final class RecordingStream extends FileImageOutputStream {
        private final BooleanSupplier failing;
        private long written;
        private long atCancellation = -1;

        RecordingStream(Path file, BooleanSupplier failing) throws IOException {
            super(file.toFile());
            this.failing = failing;
        }

        void markCancelled() {
            atCancellation = written;
        }

        long bytesBeforeCancellation() {
            return atCancellation;
        }

        long bytesAfterCancellation() {
            return written - atCancellation;
        }

        @Override public void write(int value) throws IOException {
            check();
            super.write(value);
            written++;
        }

        @Override public void write(byte[] bytes, int offset, int length) throws IOException {
            check();
            super.write(bytes, offset, length);
            written += length;
        }

        private void check() throws IOException {
            if (failing.getAsBoolean()) throw new IOException("Injected write failure");
        }
    }

    @Test
    void cancellationStopsFurtherFramesAndTheTrailer() throws Exception {
        var video = video(VideoRenderQuality.BASE, 4);
        var cancelled = new AtomicBoolean();
        Path file = temporary.resolve("encoding-cancel.gif");
        try (var writer = GifSequenceWriter.open(file, JuliaVideoJobManifest.create(video, null), cancelled::get)) {
            int[] pixels = new int[video.width() * video.height()];
            writer.writeFrame(0, pixels);
            cancelled.set(true);
            assertThrows(CancellationException.class, () -> writer.writeFrame(1, pixels));
            assertThrows(CancellationException.class, () -> writer.finish(1));
        }
    }

    @Test
    void framesMustArriveInOrderAndAllBeforeTheTrailer() throws Exception {
        var video = video(VideoRenderQuality.BASE, 3);
        try (var writer = GifSequenceWriter.open(temporary.resolve("order.gif"),
                JuliaVideoJobManifest.create(video, null), () -> false)) {
            int[] pixels = new int[video.width() * video.height()];
            assertThrows(IllegalStateException.class, () -> writer.writeFrame(1, pixels));
            writer.writeFrame(0, pixels);
            assertThrows(IllegalStateException.class, () -> writer.finish(3));
        }
    }

    /** Runs the CPU export pipeline with a writer that keeps the rendered frames before encoding. */
    private static List<int[]> renderFrames(JuliaVideo video, Consumer<VideoExportProgress> onProgress)
            throws IOException, InterruptedException {
        return renderFrames(video, JuliaVideoFramePipeline.cpu(video, AdaptivePngExportService::new), onProgress);
    }

    /** Runs the export pipeline with {@code renderers} and keeps the frames before encoding. */
    static List<int[]> renderFrames(JuliaVideo video, Supplier<JuliaVideoFramePipeline.FrameRenderer> renderers,
                                    Consumer<VideoExportProgress> onProgress)
            throws IOException, InterruptedException {
        var frames = new ArrayList<int[]>();
        JuliaVideoFramePipeline.render(video, (frame, pixels) -> {
            assertEquals(frames.size(), frame);
            frames.add(pixels.clone());
        }, renderers, () -> false, onProgress);
        assertEquals(video.frameCount(), frames.size());
        return frames;
    }

    /** Every frame of a GIF as ARGB pixels. */
    static List<int[]> decodeFrames(Path file) throws IOException {
        try (var input = ImageIO.createImageInputStream(file.toFile())) {
            ImageReader reader = ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(input);
                var frames = new ArrayList<int[]>();
                for (int index = 0; index < reader.getNumImages(true); index++) {
                    BufferedImage image = reader.read(index);
                    frames.add(image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth()));
                }
                return frames;
            } finally {
                reader.dispose();
            }
        }
    }

    /** The job manifest stored in the first frame's comment extension. */
    static JuliaVideoJobManifest embeddedManifest(Path file) throws IOException {
        try (var input = ImageIO.createImageInputStream(file.toFile())) {
            ImageReader reader = ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(input);
                var first = (IIOMetadataNode) reader.getImageMetadata(0).getAsTree(GIF_METADATA);
                String comment = child(child(first, "CommentExtensions"), "CommentExtension").getAttribute("value");
                return JuliaVideoJobManifest.read(
                        new String(comment.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8));
            } finally {
                reader.dispose();
            }
        }
    }

    /** Premultiplied opaque pixels read back from a PNG as ARGB with full alpha. */
    private static int[] opaque(int[] pixels) {
        return Arrays.stream(pixels).map(pixel -> pixel | 0xFF000000).toArray();
    }

    /** A frame with at most 256 colors is stored exactly; others are quantized close to the input. */
    private static void assertCloseColors(int[] expected, BufferedImage decoded) {
        int width = decoded.getWidth();
        int[] actual = decoded.getRGB(0, 0, width, decoded.getHeight(), null, 0, width);
        int[] rgb = opaque(expected);
        if (Arrays.stream(rgb).distinct().count() <= 256) {
            assertArrayEquals(rgb, actual);
            return;
        }
        long error = 0;
        for (int index = 0; index < rgb.length; index++) {
            for (int shift = 0; shift < 24; shift += 8) {
                error += Math.abs(((rgb[index] >> shift) & 0xFF) - ((actual[index] >> shift) & 0xFF));
            }
        }
        assertTrue(error <= 8L * 3 * rgb.length, "Mean channel error " + (double) error / (3 * rgb.length));
    }

    private static IIOMetadataNode child(IIOMetadataNode parent, String name) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node.getNodeName().equals(name)) return (IIOMetadataNode) node;
        }
        return null;
    }

    private void assertNoStaging() throws IOException {
        try (var files = Files.list(temporary)) {
            assertTrue(files.noneMatch(path -> path.getFileName().toString().startsWith(".fractallens-gif-")));
        }
    }

    private static JuliaVideo video(VideoRenderQuality quality, int frameCount) {
        var scene = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE)
                .withViewport(new Viewport("-0.0123456789012345678901", "0.1", "1.7"))
                .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.BASE_ONLY))
                .withIterations(new IterationSettings(75, 19));
        var path = new JuliaVideoPath(List.of(new JuliaParameters(-0.8, 0.156), new JuliaParameters(0.285, 0.01)));
        return new JuliaVideo(scene, path, JuliaVideoTiming.uniform(), BigDecimal.valueOf(frameCount),
                1, 67, 38, quality, VideoFormat.GIF);
    }
}
