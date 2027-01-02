package com.shangin.fractal.export;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.PreciseComplex;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.scene.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class JourneyExportTest {
    @TempDir Path folder;
    private final FractalScene first = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE);
    private final FractalScene last = first.withViewport(new Viewport("-0.6", "0.15", "0.6"));

    private JourneyVideo journey(FractalScene... scenes) {
        return new JourneyVideo(List.of(scenes), BigDecimal.ONE, 3, 16, 16, VideoRenderQuality.ANTIALIASED);
    }

    @Test
    void exactAnchorsGeometricScaleAndReversibleDeepCamera() {
        var a = first.withViewport(new Viewport("-0.75", "0", "4e-400"));
        var b = last.withViewport(new Viewport("-0.75", "3e-400", "1e-400"));
        var video = journey(a, b);
        assertSame(a, video.sceneAt(0));
        assertSame(b, video.sceneAt(2));
        assertTrue(video.sceneAt(1).viewport().hasSameCoordinates(new Viewport("-0.75", "2e-400", "2e-400")),
                video.sceneAt(1).viewport().toString());
        assertEquals(video.sceneAt(1), journey(b, a).sceneAt(1));
        assertEquals(video, JourneyVideo.read(video.write()));
        assertThrows(IndexOutOfBoundsException.class, () -> video.sceneAt(3));
    }

    @Test
    void retainedNavigationPrecisionDoesNotChangeFramesAfterReopening() {
        var deep = new Viewport("0", "0", "1e-80");
        var wide = deep.withCalculatedValues(first.viewport().center(), first.viewport().scaleExact());
        assertNotEquals(first.viewport().mathContext(), wide.mathContext());
        var video = new JourneyVideo(List.of(first.withViewport(wide), last), BigDecimal.ONE,
                4, 32, 32, VideoRenderQuality.BASE);
        var reopened = JourneyVideo.read(video.write());
        for (int i = 0; i < 4; i++) {
            assertEquals(reopened.sceneAt(i), video.sceneAt(i));
            assertEquals(reopened.sceneAt(i).viewport().mathContext(), video.sceneAt(i).viewport().mathContext());
        }
    }

    @Test
    void unevenSegmentsPinAllAnchorsAndAllowCancellationDuringInterpolation() {
        var middle = first.withViewport(new Viewport("0", "0", "1.2"));
        var video = new JourneyVideo(List.of(first, middle, last), new BigDecimal("0.55"),
                10, 32, 32, VideoRenderQuality.BASE);
        assertEquals(6, video.frameCount());
        assertSame(middle, video.sceneAt(3));
        assertSame(last, video.sceneAt(5));
        assertThrows(CancellationException.class, () -> video.sceneAt(1, () -> true));
        assertEquals(video.sceneAt(2), JourneyVideo.read(video.write()).sceneAt(2));
    }

    @Test
    void cutsBetweenFormulasAndInterpolatesJuliaAndPaletteParameters() {
        var a = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE)
                .withJuliaParameters(new JuliaParameters(0, 0));
        var b = a.withJuliaParameters(new JuliaParameters(1, -1))
                .withColoring(new ColoringSettings(PalettePreset.ICE, 2, 1));
        assertSame(first, journey(first, a).sceneAt(1));
        assertSame(a, journey(first, a, b).sceneAt(1));
        var middle = journey(a, b).sceneAt(1);
        assertEquals(new JuliaParameters(0.5, -0.5), middle.juliaParameters());
        assertEquals(0.5, middle.coloring().offset());
    }

    @Test
    void interpolatesOnlyTheActiveBurningShipJuliaConstant() {
        var a = FractalScene.create(FractalPreset.BURNING_SHIP_JULIA, PalettePreset.ICE)
                .withActiveJuliaParameters(new JuliaParameters(0, 0));
        var b = a.withActiveJuliaParameters(new JuliaParameters(1, -1));
        var video = journey(a, b);
        assertEquals(new JuliaParameters(0.5, -0.5), video.sceneAt(1).burningShipJuliaParameters());
        assertEquals(a.juliaParameters(), video.sceneAt(1).juliaParameters());
        assertEquals(video, JourneyVideo.read(video.write()));
    }

    @Test
    void interpolatesTheNovaRelaxation() {
        var a = FractalScene.create(FractalPreset.NOVA_CUBIC_V1, PalettePreset.ICE);
        var b = a.withNovaParameters(new com.shangin.fractal.scene.NovaParameters(2));
        var video = journey(a, b);
        assertEquals(1.5, video.sceneAt(1).novaParameters().relaxation());
        assertEquals(video, JourneyVideo.read(video.write()));
    }

    @Test
    void lyapunovParametersChangeOnlyAtTheNextKeyframe() {
        var a = FractalScene.create(FractalPreset.LYAPUNOV_V1, PalettePreset.ICE);
        var parameters = new com.shangin.fractal.scene.LyapunovParameters("BBA", 50, 90);
        var video = journey(a, a.withLyapunovParameters(parameters));
        assertEquals(a.lyapunovParameters(), video.sceneAt(1).lyapunovParameters());
        assertEquals(parameters, video.sceneAt(video.frameCount() - 1).lyapunovParameters());
        assertEquals(video, JourneyVideo.read(video.write()));
    }

    @Test
    void fernParametersChangeOnlyAtTheNextKeyframe() {
        var a = FractalScene.create(FractalPreset.BARNSLEY_FERN_V1, PalettePreset.ICE);
        var parameters = new com.shangin.fractal.scene.FernParameters(5000, 3);
        var video = journey(a, a.withFernParameters(parameters));
        assertEquals(a.fernParameters(), video.sceneAt(1).fernParameters());
        assertEquals(parameters, video.sceneAt(video.frameCount() - 1).fernParameters());
        assertEquals(video, JourneyVideo.read(video.write()));
    }

    @Test
    void lSystemParametersChangeOnlyAtTheNextKeyframe() {
        var a = FractalScene.create(FractalPreset.L_SYSTEM_V1, PalettePreset.ICE);
        var parameters = new com.shangin.fractal.scene.LSystemParameters("F--F--F", "F=F+F--F+F", 4, 60, 15);
        var video = journey(a, a.withLSystemParameters(parameters));
        assertEquals(a.lSystemParameters(), video.sceneAt(1).lSystemParameters());
        assertEquals(parameters, video.sceneAt(video.frameCount() - 1).lSystemParameters());
        assertEquals(video, JourneyVideo.read(video.write()));
    }

    @Test
    void rejectsAnUnrenderableCameraPathBeforeWritingAnything() throws Exception {
        var scene = FractalScene.create(FractalPreset.BURNING_SHIP_JULIA, PalettePreset.ICE);
        var a = scene.withViewport(new Viewport("-0.0003", "0", "0.00012"));
        var b = scene.withViewport(new Viewport("0.0003", "0", "0.00012"));
        for (var end : List.of(a, b)) {
            assertTrue(end.fractal().hasSufficientDirectPrecision(end.viewport(), 800, 600));
        }
        var video = new JourneyVideo(List.of(a, b), BigDecimal.ONE, 20, 800, 600, VideoRenderQuality.BASE);
        var output = Files.writeString(folder.resolve("path.gif"), "old");
        var failure = assertThrows(IllegalArgumentException.class,
                () -> JourneyExport.export(video, output, () -> false, ignored -> fail("No frame may be rendered")));
        assertTrue(failure.getMessage().matches("Frame \\d+ of 20 exceeds the precision limit of Burning Ship Julia\\..*"),
                failure.getMessage());
        assertEquals("old", Files.readString(output));
        try (var files = Files.list(folder)) {
            assertEquals(List.of(output), files.toList());
        }
        assertThrows(CancellationException.class,
                () -> JourneyExport.export(video, output, () -> true, ignored -> {}));
    }

    @Test
    void precisionCheckSkipsTheCameraOfDeepZoomFractals() {
        var deep = first.withViewport(new Viewport("-0.75", "0", "1e-400"));
        var direct = FractalScene.create(FractalPreset.BURNING_SHIP_JULIA, PalettePreset.ICE);
        var mixed = new JourneyVideo(List.of(first, deep, direct, direct, last), BigDecimal.ONE,
                20, 16, 16, VideoRenderQuality.BASE);
        for (int i = 0; i < mixed.frameCount(); i++) {
            assertEquals(mixed.sceneAt(i).fractal(), mixed.fractalAt(i), "Frame " + i);
        }
        assertThrows(IndexOutOfBoundsException.class, () -> mixed.fractalAt(20));

        // Camera interpolation polls for cancellation too, so one poll per frame means it never ran.
        var video = new JourneyVideo(List.of(first, deep), BigDecimal.ONE, 20, 16, 16, VideoRenderQuality.BASE);
        var polls = new java.util.concurrent.atomic.AtomicInteger();
        JourneyExport.validatePrecision(video, () -> { polls.incrementAndGet(); return false; });
        assertEquals(video.frameCount(), polls.get());
        polls.set(0);
        video.sceneAt(1, () -> { polls.incrementAndGet(); return false; });
        assertTrue(polls.get() > 0);
    }

    @Test
    void largestStoredErrorsDoNotSlowTheCameraDown() {
        for (String error : List.of("1e100000", "1e-100000")) {
            var a = first.withViewport(Viewport.restored(new PreciseComplex("0", "0"), BigDecimal.ONE,
                    new PreciseComplex(error, error), new BigDecimal(error)));
            var b = first.withViewport(new Viewport("0.5", "0", "2"));
            var video = new JourneyVideo(List.of(a, b), BigDecimal.TEN, 30, 16, 16, VideoRenderQuality.BASE);
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(20), () -> {
                for (int frame = 0; frame < video.frameCount(); frame++) video.sceneAt(frame);
            });
        }
        // The relative error grows with the scale, which must not take the result out of the stored range.
        var damagedScale = first.withViewport(Viewport.restored(new PreciseComplex("0", "0"), new BigDecimal("1e-400"),
                new PreciseComplex("0", "0"), new BigDecimal("1e99998")));
        var middle = journey(damagedScale, first.withViewport(new Viewport("0.5", "0", "2"))).sceneAt(1);
        assertEquals(middle, com.shangin.fractal.scene.FractalSceneJson.read(
                com.shangin.fractal.scene.FractalSceneJson.write(middle)));

        var project = journey(first.withViewport(first.viewport().shiftedByPixels(1, 0, 801, 598)), last).write();
        var damaged = project.replaceFirst("centerRealError\\\\?\": *\\\\?\"[^\"\\\\]+", "centerRealError\": \"1e20000000");
        assertNotEquals(project, damaged);
        assertThrows(IllegalArgumentException.class, () -> JourneyVideo.read(damaged));
    }

    @Test
    void rejectsBadTimingDimensionsAndVersions() {
        assertThrows(IllegalArgumentException.class, () -> journey(first));
        assertThrows(IllegalArgumentException.class, () -> journey(first, last, first, last));
        var video = journey(first, last);
        for (String invalid : List.of("\"journeyVersion\":2", "\"fps\":51", "\"seconds\":0", "\"width\":15",
                "\"quality\":\"FAST_GPU_DRAFT\"")) {
            String key = invalid.substring(0, invalid.indexOf(':') + 1);
            assertThrows(IllegalArgumentException.class, () -> JourneyVideo.read(
                    video.write().replaceFirst(key + "[^,]+", invalid)));
        }
    }

    @Test
    void resumeAfterCancellationAndCompareDecodedFramesToStandalonePng() throws Exception {
        var video = journey(first, last);
        var project = folder.resolve("camera.flj");
        JourneyExport.save(video, project);
        assertEquals(video, JourneyExport.open(project));
        var output = Files.writeString(folder.resolve("camera.gif"), "old");
        var stop = new AtomicBoolean();
        assertThrows(CancellationException.class, () -> JourneyExport.export(video, output, stop::get,
                p -> stop.set(p.completedFrames() == 1)));
        assertEquals("old", Files.readString(output));
        try (var cache = new JourneyFrames(output, video.write(), 256, 3, 0)) {
            assertNotNull(cache.load(0));
        }
        JourneyExport.export(JourneyExport.open(project), output, () -> false, ignored -> {});
        var reader = ImageIO.getImageReadersByFormatName("gif").next();
        try (var stream = ImageIO.createImageInputStream(output.toFile()); var png = new AdaptivePngExportService()) {
            reader.setInput(stream);
            assertEquals(3, reader.getNumImages(true));
            int duration = 0;
            for (int i = 0; i < 3; i++) {
                var meta = (javax.imageio.metadata.IIOMetadataNode) reader.getImageMetadata(i)
                        .getAsTree("javax_imageio_gif_image_1.0");
                duration += Integer.parseInt(meta.getElementsByTagName("GraphicControlExtension")
                        .item(0).getAttributes().getNamedItem("delayTime").getNodeValue());
                var done = new CompletableFuture<Path>();
                png.export(video.sceneAt(i), new RenderTarget(16, 16), folder.resolve(i + ".png"),
                        done::complete, done::completeExceptionally);
                var expected = ImageIO.read(done.get(10, TimeUnit.SECONDS).toFile());
                var actual = reader.read(i);
                assertArrayEquals(expected.getRGB(0, 0, 16, 16, null, 0, 16),
                        actual.getRGB(0, 0, 16, 16, null, 0, 16));
            }
            assertEquals(100, duration);
        } finally {
            reader.dispose();
        }
    }

    @Test
    void oversizedProjectCannotReplaceAnExistingFile() throws IOException {
        var scene = first.withViewport(new Viewport("0." + "1".repeat(5000), "0", "1"));
        var video = new JourneyVideo(java.util.Collections.nCopies(256, scene), BigDecimal.TEN,
                30, 16, 16, VideoRenderQuality.BASE);
        var path = Files.writeString(folder.resolve("existing.flj"), "original");
        assertThrows(IllegalArgumentException.class, () -> JourneyExport.save(video, path));
        assertEquals("original", Files.readString(path));
    }

    @Test
    void framesOfEarlierAlgorithmVersionsAreNotReused() throws IOException {
        var project = journey(first, last).write();
        try (var cache = new JourneyFrames(folder.resolve("versioned.gif"), project, 256, 3, 0)) {
            assertNull(cache.load(0));
        }
        // The header is hashed into the file name and every record checksum.
        try (var files = Files.list(folder)) {
            assertTrue(Files.readString(files.findFirst().orElseThrow()).startsWith("FractalLens CPU journey v3 "),
                    "Version 2 frames can hold pixels of rounded coordinates next to the axes");
        }
    }

    @Test
    void truncatedRecordRetainsEarlierFramesAndCanBeRepaired() throws IOException {
        var output = folder.resolve("resume.gif");
        var project = journey(first, last).write();
        int[] pixels = new int[256];
        pixels[0] = 0xff123456;
        try (var cache = new JourneyFrames(output, project, 256, 3, 0)) {
            cache.save(0, pixels);
            cache.save(1, pixels);
        }
        try (var files = Files.list(folder);
             var file = java.nio.channels.FileChannel.open(files.findFirst().orElseThrow(),
                     java.nio.file.StandardOpenOption.WRITE)) {
            file.truncate(file.size() - 1);
        }
        try (var cache = new JourneyFrames(output, project, 256, 3, 0)) {
            assertArrayEquals(pixels, cache.load(0));
            assertNull(cache.load(1));
            cache.save(1, pixels);
            assertArrayEquals(pixels, cache.load(1));
        }
    }

    @Test
    void rejectsCorruptAndIncompatibleFramesAndPreservesDestinationOnIoFailure() throws Exception {
        var output = Files.writeString(folder.resolve("test.gif"), "old");
        var job = journey(first, last).write();
        try (var cache = new JourneyFrames(output, job, 256, 3, 0)) {
            cache.save(0, new int[256]);
            assertNotNull(cache.load(0));
        }
        try (var files = Files.list(folder)) {
            Path file = files.filter(p -> p.toString().endsWith(".frames")).findFirst().orElseThrow();
            try (var cache = new JourneyFrames(output, journey(last, first).write(), 256, 3, 0)) {
                assertNull(cache.load(0));
            }
            var data = Files.readAllBytes(file);
            data[data.length - 1] ^= 1;
            Files.write(file, data);
            try (var cache = new JourneyFrames(output, job, 256, 3, 0)) {
                assertNull(cache.load(0));
            }
            Files.writeString(file, "bad header");
            assertThrows(IOException.class, () -> JourneyExport.export(journey(first, last), output,
                    () -> false, ignored -> {}));
            assertEquals("old", Files.readString(output));
        }
    }
}
