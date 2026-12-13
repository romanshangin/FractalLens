package com.shangin.fractal.scene;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.shangin.fractal.scene.JuliaVideoFixtures.JULIA;
import static com.shangin.fractal.scene.JuliaVideoFixtures.c;
import static com.shangin.fractal.scene.JuliaVideoFixtures.path;
import static com.shangin.fractal.scene.JuliaVideoFixtures.threePointVideo;
import static org.junit.jupiter.api.Assertions.*;

class JuliaVideoJobManifestTest {
    private static final String AA = "adaptive-test/v1";

    @Test
    void aManifestRoundTripsUnchanged() {
        JuliaVideoJobManifest manifest = JuliaVideoJobManifest.create(antialiasedSlowdown(VideoFormat.GIF), AA);
        String json = manifest.write();
        JuliaVideoJobManifest read = JuliaVideoJobManifest.read(json);

        assertEquals(json, read.write());
        assertEquals(manifest.video().path(), read.video().path());
        assertEquals(manifest.video().timing(), read.video().timing());
        assertEquals(manifest.video().durationSeconds(), read.video().durationSeconds());
        assertEquals(manifest.video().baseScene().coloring(), read.video().baseScene().coloring());
        assertEquals(JuliaVideoTimeline.ALGORITHM, read.timelineAlgorithm());
        assertEquals(AA, read.antialiasAlgorithm());
        assertTrue(json.contains("\"frameCount\": 32"), json);
        assertTrue(json.contains("\"durationSeconds\": \"1.05\""), json);
    }

    @Test
    void pathConstantsRoundTripBitForBit() {
        JuliaParameters awkward = c(0.1 + 0.2, -Math.ulp(1.0));
        JuliaVideo video = new JuliaVideo(JULIA, path(c(-0.8, 0.156), awkward), JuliaVideoTiming.uniform(),
                BigDecimal.ONE, 30, 640, 360, VideoRenderQuality.BASE, VideoFormat.GIF);

        JuliaVideoJobManifest read = JuliaVideoJobManifest.read(JuliaVideoJobManifest.create(video, null).write());

        JuliaParameters last = read.video().path().last();
        assertEquals(Double.doubleToRawLongBits(awkward.real()), Double.doubleToRawLongBits(last.real()));
        assertEquals(Double.doubleToRawLongBits(awkward.imaginary()), Double.doubleToRawLongBits(last.imaginary()));
        assertNull(read.antialiasAlgorithm());
        assertEquals(JuliaVideoTimeline.of(video).parameterAt(15), JuliaVideoTimeline.of(read.video()).parameterAt(15));
    }

    @Test
    void readingIgnoresFormattingAndFieldsTheSchemaDoesNotDefine() {
        String written = JuliaVideoJobManifest.create(gif(threePointVideo()), null).write();
        String reformatted = written.replace("\n", "\n\n").replace(": ", " :  ");
        String withUnknownField = written.replaceFirst("\\{", "{\"note\": \"written by a tool\",");

        assertEquals(written, JuliaVideoJobManifest.read(reformatted).write());
        assertEquals(written, JuliaVideoJobManifest.read(withUnknownField).write());
    }

    @Test
    void onlyMp4RecordsAnEncoderBitrate() {
        JuliaVideo gif = gif(threePointVideo());

        assertEquals(0, JuliaVideoJobManifest.create(gif, null).averageBitrate());
        assertFalse(JuliaVideoJobManifest.create(gif, null).write().contains("averageBitrate"));
        assertThrows(IllegalArgumentException.class,
                () -> new JuliaVideoJobManifest(gif, JuliaVideoTimeline.ALGORITHM, null, 20_000_000));
        assertEquals(JuliaVideoJobManifest.DEFAULT_MP4_BITRATE,
                JuliaVideoJobManifest.create(threePointVideo(), null).averageBitrate());
    }

    @Test
    void aManifestThatReadersWouldRefuseIsNotCreated() {
        java.util.List<com.shangin.fractal.coloring.ColorStop> stops = new java.util.ArrayList<>();
        for (int index = 0; index < 40_000; index++) {
            stops.add(new com.shangin.fractal.coloring.ColorStop(index / 40_000.0, 0xFF000000 | index));
        }
        FractalScene heavy = JULIA.withColoring(new ColoringSettings(com.shangin.fractal.coloring.PalettePreset.ICE,
                stops, 1.0, 0.0, false, com.shangin.fractal.coloring.OrbitTrap.NONE));
        JuliaVideo video = new JuliaVideo(heavy, threePointVideo().path(), JuliaVideoTiming.uniform(),
                BigDecimal.ONE, 30, 640, 360, VideoRenderQuality.BASE, VideoFormat.GIF);

        assertThrows(IllegalArgumentException.class, () -> JuliaVideoJobManifest.create(video, null));
    }

    @Test
    void aSceneTheSceneReaderWouldRefuseIsNotStored() {
        java.util.List<com.shangin.fractal.coloring.ColorStop> stops = new java.util.ArrayList<>();
        for (int index = 0; index <= 4_096; index++) {
            stops.add(new com.shangin.fractal.coloring.ColorStop(index / 4_096.0, 0xFF000000 | index));
        }
        FractalScene tooManyStops = JULIA.withColoring(new ColoringSettings(com.shangin.fractal.coloring.PalettePreset.ICE,
                stops, 1.0, 0.0, false, com.shangin.fractal.coloring.OrbitTrap.NONE));
        JuliaVideo video = new JuliaVideo(tooManyStops, threePointVideo().path(), JuliaVideoTiming.uniform(),
                BigDecimal.ONE, 30, 640, 360, VideoRenderQuality.BASE, VideoFormat.GIF);

        assertThrows(IllegalArgumentException.class, () -> JuliaVideoJobManifest.create(video, null));
    }

    @Test
    void aJobWithNegativeZeroColorOffsetReadsBackFromItsOwnManifest() {
        FractalScene negativeZero = JULIA.withColoring(new ColoringSettings(
                com.shangin.fractal.coloring.PalettePreset.ICE, 1.0, -0.0));
        JuliaVideo video = new JuliaVideo(negativeZero, threePointVideo().path(), JuliaVideoTiming.uniform(),
                BigDecimal.ONE, 30, 640, 360, VideoRenderQuality.BASE, VideoFormat.GIF);
        JuliaVideoJobManifest job = JuliaVideoJobManifest.create(video, null);

        assertTrue(job.write().contains("\"offset\": 0.0,"), job.write());
        assertEquals(job.write(), JuliaVideoJobManifest.read(job.write()).write());
    }

    @Test
    void theSizeLimitCountsUtf8Bytes() {
        // 600,000 two-byte characters: under 1 MiB in UTF-16 units, about 1.2 MB in UTF-8.
        String wide = "\u00e9".repeat(600_000);
        assertThrows(IllegalArgumentException.class,
                () -> new JuliaVideoJobManifest(threePointVideo(), wide, null));

        String written = JuliaVideoJobManifest.create(threePointVideo(), null).write();
        String widened = written.replace(JuliaVideoTimeline.ALGORITHM, wide);
        assertTrue(widened.length() < 1_048_576);
        assertThrows(IllegalArgumentException.class, () -> JuliaVideoJobManifest.read(widened));
    }

    @Test
    void identifiersThatUtf8CannotStoreAreRejected() {
        String loneSurrogate = "adaptive-\uD800/v1";
        JuliaVideo antialiased = withQuality(threePointVideo(), VideoRenderQuality.ANTIALIASED);

        assertThrows(IllegalArgumentException.class, () -> JuliaVideoJobManifest.create(antialiased, loneSurrogate));
        assertThrows(IllegalArgumentException.class,
                () -> new JuliaVideoJobManifest(threePointVideo(), "timeline-\uDC00", null));
        assertDoesNotThrow(() -> JuliaVideoJobManifest.create(antialiased, "adaptive-\uD83D\uDE00/v1"),
                "A surrogate pair is valid text");

        String written = JuliaVideoJobManifest.create(antialiased, AA).write();
        assertThrows(IllegalArgumentException.class,
                () -> JuliaVideoJobManifest.read(written.replace(AA, "adaptive-\\uD800/v1")),
                "An escaped lone surrogate is rejected on read too");
    }

    @Test
    void theLargestPathRoundTrips() {
        java.util.List<JuliaParameters> points = new java.util.ArrayList<>();
        for (int index = 0; index < JuliaVideoPath.MAX_POINTS; index++) {
            points.add(c(-Math.PI * index, Math.E / (index + 1)));
        }
        JuliaVideo video = new JuliaVideo(JULIA, new JuliaVideoPath(points), JuliaVideoTiming.uniform(),
                new BigDecimal("3599.123456789"), 120, 8_192, 8_192, VideoRenderQuality.BASE, VideoFormat.MP4_H264);
        JuliaVideoJobManifest manifest = JuliaVideoJobManifest.create(video, null);

        assertEquals(manifest.write(), JuliaVideoJobManifest.read(manifest.write()).write());
    }

    @Test
    void theAntialiasingAlgorithmIsRecordedForAndOnlyForAntialiasedVideo() {
        JuliaVideo antialiased = withQuality(threePointVideo(), VideoRenderQuality.ANTIALIASED);

        assertThrows(IllegalArgumentException.class, () -> JuliaVideoJobManifest.create(antialiased, null));
        assertThrows(IllegalArgumentException.class, () -> JuliaVideoJobManifest.create(antialiased, " "));
        assertThrows(IllegalArgumentException.class, () -> JuliaVideoJobManifest.create(threePointVideo(), AA));
        assertThrows(IllegalArgumentException.class, () -> new JuliaVideoJobManifest(threePointVideo(), "", null));
    }

    @Test
    void readingRejectsOtherVersionsKindsAndInconsistentManifests() {
        String json = JuliaVideoJobManifest.create(antialiasedSlowdown(VideoFormat.GIF), AA).write();

        assertRejected(json.replace("\"schemaVersion\": 3,\n  \"kind\"", "\"schemaVersion\": 2,\n  \"kind\""));
        assertRejected(json.replace(JuliaVideoJobManifest.KIND, "journeyVideoJob"));
        assertRejected(json.replace("\"frameCount\": 32", "\"frameCount\": 31"));
        assertRejected(json.replace("\"antialiasAlgorithm\": \"" + AA + "\"", "\"antialiasAlgorithm\": null"));
        assertRejected(json.replace("\"mode\": \"BOUNDARY_SLOWDOWN\"", "\"mode\": \"UNIFORM\""));
        assertRejected(json.replace("\"durationSeconds\": \"1.05\"", "\"durationSeconds\": \"soon\""));
        assertRejected(json.replace("\"format\": \"GIF\"", "\"format\": \"PNG_SEQUENCE\""));
        assertRejected(json.replace("\"framesPerSecond\": 30", "\"framesPerSecond\": 60")
                .replace("\"frameCount\": 32", "\"frameCount\": 63"));
        String mp4 = JuliaVideoJobManifest.create(antialiasedSlowdown(VideoFormat.MP4_H264), AA).write();
        assertRejected(mp4.replace("\"width\": 1920", "\"width\": 1921"));
        assertRejected(mp4.replace("\"schemaVersion\": 2,", "\"schemaVersion\": 1,")
                .replace("\"format\": \"MP4_H264\"", "\"format\": \"PNG_SEQUENCE\""));
        assertRejected("{\"schemaVersion\": 1, \"kind\": \"" + JuliaVideoJobManifest.KIND + "\"}");
        assertRejected("[]");
        assertRejected("x".repeat(1_048_577));
    }

    @Test
    void aPathOfOneDistinctPointIsRejectedOnRead() {
        String json = JuliaVideoJobManifest.create(threePointVideo(), null).write();
        String collapsed = json.replaceAll("\\{\"real\": [^}]*}", "{\"real\": 0.25, \"imaginary\": 0.0}");

        assertRejected(collapsed);
    }

    @Test
    void gifAndInteriorColorsOtherThanBlackNeedAVersionEarlierReadersReject() {
        for (VideoFormat format : VideoFormat.values()) {
            JuliaVideo black = antialiasedSlowdown(format);
            JuliaVideo teal = withInteriorColor(black, 0xFF108080);
            String blackJson = JuliaVideoJobManifest.create(black, AA).write();
            String tealJson = JuliaVideoJobManifest.create(teal, AA).write();
            int blackVersion = format == VideoFormat.GIF ? 3 : 2;

            assertTrue(blackJson.contains("\"schemaVersion\": " + blackVersion + ","), format.name());
            assertTrue(tealJson.contains("\"schemaVersion\": 3,"), format.name());
            assertEquals(blackJson, JuliaVideoJobManifest.read(blackJson).write());
            assertEquals(tealJson, JuliaVideoJobManifest.read(tealJson).write());
            assertEquals(0xFF108080, JuliaVideoJobManifest.read(tealJson).video().baseScene().coloring().interiorColor());
            assertRejected(tealJson.replace("\"schemaVersion\": 3,", "\"schemaVersion\": 2,"));
            assertRejected(blackJson.replace("\"schemaVersion\": " + blackVersion + ",", "\"schemaVersion\": 4,"));
            if (blackVersion != 3) {
                assertRejected(blackJson.replace("\"schemaVersion\": " + blackVersion + ",", "\"schemaVersion\": 3,"));
            }
        }
    }

    @Test
    void aFastGpuDraftRecordsItsGpuInAVersionEarlierReadersReject() {
        var filtered = new JuliaVideoJobManifest.GpuDraft("kernel-test/v1", "filter-test/v1", "Test GPU (Vulkan 1.2)", "id-a");
        var kept = new JuliaVideoJobManifest.GpuDraft("kernel-test/v1", null, "Test GPU (Vulkan 1.2)", "id-a");
        for (VideoFormat format : VideoFormat.values()) {
            JuliaVideo draft = withQuality(antialiasedSlowdown(format), VideoRenderQuality.FAST_GPU_DRAFT);
            int bitrate = format == VideoFormat.GIF ? 0 : JuliaVideoJobManifest.DEFAULT_MP4_BITRATE;
            for (var gpu : java.util.List.of(filtered, kept)) {
                var manifest = new JuliaVideoJobManifest(draft, JuliaVideoTimeline.ALGORITHM, null, bitrate, gpu);
                String json = manifest.write();
                assertTrue(json.contains("\"schemaVersion\": 4,"), format.name());
                assertTrue(json.contains("\"renderQuality\": \"FAST_GPU_DRAFT\""));
                assertTrue(json.contains("\"device\": \"Test GPU (Vulkan 1.2)\""));
                assertEquals(manifest, JuliaVideoJobManifest.read(json));
                assertEquals(json, JuliaVideoJobManifest.read(json).write());
                for (int earlier = 1; earlier < 4; earlier++) {
                    assertRejected(json.replace("\"schemaVersion\": 4,", "\"schemaVersion\": " + earlier + ","));
                }
                assertRejected(json.replaceAll("\"gpuDraft\": \\{[^}]*},\n", ""));
            }
            assertThrows(IllegalArgumentException.class,
                    () -> new JuliaVideoJobManifest(draft, JuliaVideoTimeline.ALGORITHM, null, bitrate, null));
            assertThrows(IllegalArgumentException.class,
                    () -> new JuliaVideoJobManifest(draft, JuliaVideoTimeline.ALGORITHM, AA, bitrate, kept));
            assertThrows(IllegalArgumentException.class, () -> new JuliaVideoJobManifest(
                    antialiasedSlowdown(format), JuliaVideoTimeline.ALGORITHM, AA, bitrate, kept));
        }
        assertThrows(IllegalArgumentException.class, () -> new JuliaVideoJobManifest.GpuDraft(" ", null, "GPU", "id"));
        assertThrows(IllegalArgumentException.class, () -> new JuliaVideoJobManifest.GpuDraft("kernel", "", "GPU", "id"));
        assertThrows(IllegalArgumentException.class, () -> new JuliaVideoJobManifest.GpuDraft("kernel", null, null, "id"));

        JuliaVideo gif = withQuality(antialiasedSlowdown(VideoFormat.GIF), VideoRenderQuality.FAST_GPU_DRAFT);
        var job = new JuliaVideoJobManifest(gif, JuliaVideoTimeline.ALGORITHM, null, 0, kept);
        for (var other : java.util.List.of(filtered,
                new JuliaVideoJobManifest.GpuDraft("kernel-test/v1", null, "Other GPU (Vulkan 1.3)", "id-b"),
                new JuliaVideoJobManifest.GpuDraft("kernel-test/v1", null, "Test GPU (Vulkan 1.2)", "id-b"))) {
            // The filter, another GPU, or a GPU or driver with the same name each record another job.
            var otherJob = new JuliaVideoJobManifest(gif, JuliaVideoTimeline.ALGORITHM, null, 0, other);
            assertNotEquals(job, JuliaVideoJobManifest.read(otherJob.write()));
            assertNotEquals(job.write(), otherJob.write());
        }
        assertThrows(IllegalArgumentException.class,
                () -> new JuliaVideoJobManifest.GpuDraft("kernel", null, "GPU", " "));
    }

    private static JuliaVideo withInteriorColor(JuliaVideo video, int interiorColor) {
        FractalScene scene = video.baseScene().withColoring(video.baseScene().coloring().withInteriorColor(interiorColor));
        return new JuliaVideo(scene, video.path(), video.timing(), video.durationSeconds(), video.framesPerSecond(),
                video.width(), video.height(), video.quality(), video.format());
    }

    private static void assertRejected(String json) {
        assertThrows(IllegalArgumentException.class, () -> JuliaVideoJobManifest.read(json));
    }

    private static JuliaVideo antialiasedSlowdown(VideoFormat format) {
        return new JuliaVideo(JULIA, threePointVideo().path(),
                JuliaVideoTiming.boundarySlowdown(JuliaVideoTiming.BoundaryFieldSettings.DEFAULT),
                new BigDecimal("1.05"), 30, 1920, 1080, VideoRenderQuality.ANTIALIASED, format);
    }

    private static JuliaVideo gif(JuliaVideo video) {
        return new JuliaVideo(video.baseScene(), video.path(), video.timing(), video.durationSeconds(),
                video.framesPerSecond(), video.width(), video.height(), video.quality(), VideoFormat.GIF);
    }

    private static JuliaVideo withQuality(JuliaVideo video, VideoRenderQuality quality) {
        return new JuliaVideo(video.baseScene(), video.path(), video.timing(), video.durationSeconds(),
                video.framesPerSecond(), video.width(), video.height(), quality, video.format());
    }

    @Test
    void cyclicPathsRequireExplicitPlaybackAndANewSchema() {
        var points = threePointVideo().path().points();
        for (var mode : JuliaVideoPath.Playback.values()) {
            var video = JuliaVideoFixtures.video(JuliaVideoPath.of(points, mode), "1", 10);
            var json = JuliaVideoJobManifest.create(video, null).write();
            var read = JuliaVideoJobManifest.read(json);
            assertEquals(video.path(), read.video().path());
            assertEquals(json, read.write());
            if (mode == JuliaVideoPath.Playback.ONE_WAY) {
                assertFalse(json.contains("playback"));
                assertTrue(json.startsWith("{\n  \"schemaVersion\": 2,"));
                assertEquals("centripetal-catmull-rom/arc-length-256/ease-0.15/v1", read.timelineAlgorithm());
            } else {
                assertTrue(json.startsWith("{\n  \"schemaVersion\": 5,"));
                assertNotEquals(JuliaVideoTimeline.ALGORITHM, read.timelineAlgorithm());
                assertRejected(json.replace("\"playback\"", "\"missing\""));
                assertRejected(json.replace(mode.name(), "UNKNOWN"));
                assertRejected(json.replace(mode.name(), "ONE_WAY"));
                assertRejected(json.replace("\"schemaVersion\": 5", "\"schemaVersion\": 2"));
            }
        }
    }
}
