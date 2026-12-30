package com.shangin.fractal.ui;

import com.shangin.fractal.export.JuliaVideoMp4Export;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoJobManifest;
import com.shangin.fractal.scene.JuliaVideoTimeline;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.ImageIO;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * JULIA-INTEGRATION acceptance: one recorded path through editing, an application restart, frame preview,
 * export, cancellation and retry. {@link JuliaEditorIntegrationApp} drives the application in two JVMs.
 * This process then decodes both published files and compares them with the saved projects.
 */
@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
@Tag("parallel-desktop")
class JuliaEditorIntegrationFxTest {
    @ParameterizedTest
    @ValueSource(strings = {"gif", "mp4"})
    void recordedPathSurvivesRestartPreviewExportAndRetry(String format, @TempDir Path temporary) throws Exception {
        boolean mp4 = format.equals("mp4");
        assumeTrue(!mp4 || JuliaVideoMp4Export.unavailableReason().isEmpty());
        boolean appKit = OS.MAC.isCurrentOs() && !Boolean.getBoolean("fractal.fallback.tests");
        Path home = Files.createDirectory(temporary.resolve("home"));
        Path output = Files.createDirectory(temporary.resolve("output"));
        for (String run : List.of("edit", "export")) {
            JuliaProjectRestartFxTest.launch(JuliaEditorIntegrationApp.class, home, 240, run, format, output.toString(),
                    Boolean.toString(appKit));
        }

        var submitted = expected(output.resolve(JuliaEditorIntegrationApp.PROJECT));
        var edited = expected(output.resolve(JuliaEditorIntegrationApp.EDITED));
        assertEquals(144, submitted.video().frameCount());
        assertEquals(96, edited.video().frameCount());
        assertNotEquals(submitted.video().path(), edited.video().path());
        assertFrames(submitted, output.resolve("first-Julia." + format), temporary);
        assertFrames(edited, output.resolve("Julia." + format), temporary);
    }

    private static JuliaVideoTimeline expected(Path file) throws Exception {
        var project = JuliaVideoProject.read(file);
        var path = new JuliaVideoPathDraft();
        path.restore(project);
        assertTrue(project.slowdown());
        return JuliaEditorIntegrationApp.timeline(new JuliaVideoExportWindow.JobSnapshot(project.scene(), path.path(),
                JuliaSegmentFixture.TIMING).validate(project.form().selected()));
    }

    private static void assertFrames(JuliaVideoTimeline timeline, Path file, Path temporary) throws Exception {
        JuliaVideo video = timeline.video();
        var references = new ArrayList<int[]>();
        for (int frame = 0; frame < video.frameCount(); frame++) {
            references.add(JuliaEditorIntegrationApp.standardPixels(timeline.sceneAt(frame), video));
        }
        double worst = 0;
        try (var decoded = file.toString().endsWith(".mp4") ? new Mp4(file, video, temporary) : new Gif(file)) {
            assertEquals(video, decoded.manifest().video(), "The file carries the submitted job");
            assertEquals(video.frameCount(), decoded.frameCount());
            for (int frame = 0; frame < video.frameCount(); frame++) {
                int[] actual = decoded.frame(frame);
                double error = meanColorError(references.get(frame), actual);
                worst = Math.max(worst, error);
                assertTrue(error < 12, file.getFileName() + " frame " + frame + ": mean RGB error " + error);
                for (int other = 0; other < references.size(); other++) {
                    // Holds and the return leg repeat frames.
                    if (Arrays.equals(references.get(other), references.get(frame))) continue;
                    if (colorErrorExceeds(references.get(other), actual, error)) continue;
                    fail(file.getFileName() + " frame " + frame + " (" + error + ") matches frame " + other
                            + " (" + meanColorError(references.get(other), actual) + ")");
                }
            }
        }
        System.out.printf(Locale.ROOT, "%s: %d frames, largest mean RGB error %.2f%n",
                file.getFileName(), video.frameCount(), worst);
    }

    private static double meanColorError(int[] expected, int[] actual) {
        assertEquals(expected.length, actual.length);
        long error = 0;
        for (int i = 0; i < expected.length; i++) error += colorError(expected[i], actual[i]);
        return (double) error / (3 * expected.length);
    }

    /** Whether {@link #meanColorError} is above the limit; stops at the pixel that settles it. */
    private static boolean colorErrorExceeds(int[] expected, int[] actual, double limit) {
        assertEquals(expected.length, actual.length);
        long error = 0;
        for (int i = 0; i < expected.length; i++) {
            error += colorError(expected[i], actual[i]);
            if ((double) error / (3 * expected.length) > limit) return true;
        }
        return false;
    }

    private static int colorError(int expected, int actual) {
        int error = 0;
        for (int shift = 0; shift < 24; shift += 8) {
            error += Math.abs(((actual >>> shift) & 255) - ((expected >>> shift) & 255));
        }
        return error;
    }

    private interface Decoded extends AutoCloseable {
        JuliaVideoJobManifest manifest() throws Exception;
        int frameCount() throws Exception;
        int[] frame(int index) throws Exception;
        @Override default void close() throws Exception {}
    }

    private static final class Gif implements Decoded {
        private final Path file;
        private final List<int[]> frames = new ArrayList<>();

        Gif(Path file) throws Exception {
            this.file = file;
            try (var input = ImageIO.createImageInputStream(file.toFile())) {
                var reader = ImageIO.getImageReadersByFormatName("gif").next();
                try {
                    reader.setInput(input);
                    for (int i = 0; i < reader.getNumImages(true); i++) {
                        var image = reader.read(i);
                        frames.add(image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth()));
                    }
                } finally {
                    reader.dispose();
                }
            }
        }

        @Override public JuliaVideoJobManifest manifest() throws Exception {
            return JuliaVideoExportFxTest.gifManifest(file);
        }
        @Override public int frameCount() { return frames.size(); }
        @Override public int[] frame(int index) { return frames.get(index); }
    }

    /** Decodes with AVFoundation through the reader the MP4 export tests use. */
    private static final class Mp4 implements Decoded {
        private final JuliaVideo video;
        private final Path manifest;
        private final FileChannel pixels;

        Mp4(Path file, JuliaVideo video, Path temporary) throws Exception {
            this.video = video;
            manifest = temporary.resolve("manifest.json");
            Path reader = temporary.resolve("read-mp4");
            if (Files.notExists(reader)) {
                run(temporary, "xcrun", "--sdk", "macosx", "clang", "-mmacosx-version-min=11.0", "-fobjc-arc",
                        "-Wno-deprecated-declarations", "-framework", "Foundation", "-framework", "AVFoundation",
                        "-framework", "CoreMedia", "-framework", "CoreVideo", "src/test/macos/ReadMp4.m",
                        "-o", reader.toString());
            }
            Path decoded = temporary.resolve("decoded.bgra");
            try (var info = new Scanner(run(temporary, reader.toString(), file.toString(), manifest.toString(),
                    decoded.toString()))) {
                info.nextInt(); // Codec
                assertEquals(video.actualDurationSeconds(), seconds(info), 1e-9);
                for (int frame = 0; frame < video.frameCount(); frame++) {
                    assertEquals(video.width(), info.nextInt());
                    assertEquals(video.height(), info.nextInt());
                    assertEquals(video.timestampSeconds(frame), seconds(info), 1e-9);
                }
                assertFalse(info.hasNext());
            }
            pixels = FileChannel.open(decoded);
        }

        @Override public JuliaVideoJobManifest manifest() throws Exception {
            return JuliaVideoJobManifest.read(Files.readString(manifest));
        }

        @Override public int frameCount() throws Exception {
            long frameBytes = 4L * video.width() * video.height();
            assertEquals(0, pixels.size() % frameBytes);
            return (int) (pixels.size() / frameBytes);
        }

        @Override public int[] frame(int index) throws Exception {
            int[] frame = new int[video.width() * video.height()];
            var bytes = ByteBuffer.allocate(4 * frame.length).order(ByteOrder.LITTLE_ENDIAN);
            while (bytes.hasRemaining()) {
                assertTrue(pixels.read(bytes, 4L * frame.length * index + bytes.position()) > 0);
            }
            bytes.flip().asIntBuffer().get(frame);
            return frame;
        }

        @Override public void close() throws Exception { pixels.close(); }

        private static double seconds(Scanner info) {
            return (double) info.nextLong() / info.nextInt();
        }

        private static String run(Path temporary, String... command) throws Exception {
            Path log = temporary.resolve("process.log");
            Process process = new ProcessBuilder(command).redirectErrorStream(true)
                    .redirectOutput(log.toFile()).start();
            try {
                assertTrue(process.waitFor(60, TimeUnit.SECONDS), "The MP4 reader timed out");
                assertEquals(0, process.exitValue(), Files.readString(log));
                return Files.readString(log);
            } finally {
                process.destroyForcibly();
            }
        }
    }
}
