package com.shangin.fractal.scene;

import com.shangin.fractal.scene.JuliaVideoTiming.BoundaryFieldSettings;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.DoubleBinaryOperator;

import static com.shangin.fractal.scene.JuliaVideoFixtures.c;
import static com.shangin.fractal.scene.JuliaVideoFixtures.path;
import static com.shangin.fractal.scene.JuliaVideoFixtures.threePointVideo;
import static com.shangin.fractal.scene.JuliaVideoFixtures.video;
import static org.junit.jupiter.api.Assertions.*;

class JuliaVideoTimelineTest {
    private static final BoundaryFieldSettings FIELD = new BoundaryFieldSettings(64, 48, 100, 8, 0.1);

    @Test
    void holdsUseSegmentTimeAndConstantSpeedEndsAtTheCorner() {
        var path = new JuliaVideoPath(List.of(c(0, 0), c(1, 0), c(1, 1)),
                JuliaPathInterpolation.CENTRIPETAL_CATMULL_ROM, JuliaVideoPath.Playback.ONE_WAY,
                List.of(new JuliaVideoPath.Segment(true, JuliaVideoPath.Pace.CONSTANT, 50),
                        new JuliaVideoPath.Segment(true, JuliaVideoPath.Pace.EASE, 0),
                        JuliaVideoPath.Segment.DEFAULT));
        var timeline = JuliaVideoTimeline.of(video(path, "1", 41));
        for (int i = 0; i <= 10; i++) assertEquals(path.first(), timeline.parameterAt(i));
        for (int i = 11; i <= 20; i++) {
            assertEquals((i - 10) / 10.0, timeline.parameterAt(i).real(), 1e-14);
            assertEquals(0, timeline.parameterAt(i).imaginary());
        }
        assertEquals(JuliaVideoTimeline.ease(0.05), timeline.parameterAt(21).imaginary(), 1e-14);
        assertEquals(path.last(), timeline.parameterAt(40));
        assertThrows(IllegalArgumentException.class,
                () -> new JuliaVideoPath.Segment(false, JuliaVideoPath.Pace.AUTO, 100));
    }

    @Test
    void constantSpeedIgnoresBoundarySlowdownOnlyOnThatSegment() {
        var path = new JuliaVideoPath(List.of(c(0, 0), c(1, 0), c(2, 0)),
                JuliaPathInterpolation.CENTRIPETAL_CATMULL_ROM, JuliaVideoPath.Playback.ONE_WAY,
                List.of(new JuliaVideoPath.Segment(true, JuliaVideoPath.Pace.CONSTANT, 0),
                        new JuliaVideoPath.Segment(true, JuliaVideoPath.Pace.AUTO, 0),
                        JuliaVideoPath.Segment.DEFAULT));
        var timeline = JuliaVideoTimeline.of(video(path, JuliaVideoTiming.boundarySlowdown(FIELD), "1", 23),
                field(FIELD, (x, y) -> 0));
        assertEquals(0.5, timeline.parameterAt(1).real(), 1e-14);
        assertEquals(1, timeline.parameterAt(2).real(), 1e-14);
        assertEquals(1.5, timeline.parameterAt(12).real(), 1e-14);
    }

    @Test
    void mixedSegmentsSurviveManifestRoundTripAtEveryFrame() {
        var motion = List.of(new JuliaVideoPath.Segment(true, JuliaVideoPath.Pace.CONSTANT, 25),
                new JuliaVideoPath.Segment(false, JuliaVideoPath.Pace.EASE, 10),
                new JuliaVideoPath.Segment(true, JuliaVideoPath.Pace.AUTO, 50));
        for (var mode : JuliaVideoPath.Playback.values()) {
            var path = new JuliaVideoPath(List.of(c(0, 0), c(1, 0), c(1, 1)),
                    JuliaPathInterpolation.CENTRIPETAL_CATMULL_ROM, mode, motion);
            assertEquals(c(0.5, 0), path.outline().get(16));
            assertNotEquals(1, path.outline().get(48).real());
            var preview = JuliaVideoTimeline.of(video(path, "1", 51));
            String json = JuliaVideoJobManifest.create(preview.video(), null).write();
            assertTrue(json.contains("\"schemaVersion\": 6"));
            var export = JuliaVideoTimeline.of(JuliaVideoJobManifest.read(json).video());
            assertEquals(path, export.video().path());
            for (int i = 0; i < preview.frameCount(); i++) {
                assertEquals(preview.parameterAt(i), export.parameterAt(i));
            }
            assertThrows(IllegalArgumentException.class, () -> JuliaVideoJobManifest.read(
                    json.replace("\"holdPercent\": 25", "\"holdPercent\": -1")));
        }
    }

    @Test
    void theFirstAndLastFramesShowTheEndPointsExactly() {
        JuliaVideoTimeline timeline = JuliaVideoTimeline.of(threePointVideo());

        assertEquals(150, timeline.frameCount());
        assertEquals(c(-0.8, 0.156), timeline.parameterAt(0));
        assertEquals(c(0.285, 0.01), timeline.parameterAt(149));
        assertEquals(c(0.285, 0.01), timeline.sceneAt(149).juliaParameters());
        assertThrows(IndexOutOfBoundsException.class, () -> timeline.parameterAt(150));
    }

    @Test
    void twoPointsGiveAStraightSegment() {
        JuliaVideoTimeline timeline = JuliaVideoTimeline.of(video(path(c(-1, -0.5), c(1, 0.5)), "2", 25));

        double previous = -1;
        for (int frame = 0; frame < timeline.frameCount(); frame++) {
            JuliaParameters point = timeline.parameterAt(frame);
            assertEquals(point.real() / 2, point.imaginary(), 1e-15, "Frame " + frame + " leaves the line");
            assertTrue(point.real() >= previous, "Frame " + frame + " moves backward");
            previous = point.real();
        }
    }

    @Test
    void aFrameLandingExactlyOnATableSampleStaysOnThePath() {
        // Three frames: the middle one targets exactly half the travel time, a table sample.
        JuliaVideoTimeline timeline = JuliaVideoTimeline.of(video(path(c(0, 0), c(1, 0)), "1", 3));

        assertEquals(3, timeline.frameCount());
        assertEquals(c(0, 0), timeline.parameterAt(0));
        assertEquals(0.5, timeline.parameterAt(1).real(), 1e-15);
        assertEquals(0.0, timeline.parameterAt(1).imaginary());
        assertEquals(c(1, 0), timeline.parameterAt(2));
    }

    @Test
    void theMapOutlinePassesThroughEachKeyframeAndFollowsTheSameCurve() {
        JuliaVideoPath path = path(c(-1, 0), c(0, 1), c(1, 0));
        var outline = path.outline();
        assertEquals(path.first(), outline.getFirst());
        assertEquals(path.points().get(1), outline.get(outline.size() / 2));
        assertEquals(path.last(), outline.getLast());
        assertTrue(outline.stream().anyMatch(point -> point.real() < 0 && point.imaginary() > 1 + point.real()),
                "The outline must curve away from a straight line joining the keyframes");

        var timeline = JuliaVideoTimeline.of(video(path, "1", 120));
        for (int frame = 0; frame < timeline.frameCount(); frame++) {
            JuliaParameters point = timeline.parameterAt(frame);
            assertTrue(outline.stream().anyMatch(sample -> Math.hypot(sample.real() - point.real(),
                    sample.imaginary() - point.imaginary()) < 0.035));
        }
    }

    @Test
    void framesStayBetweenTheEndsOfAStraightPathAtEveryFrameCount() {
        for (int fps = 1; fps <= 120; fps++) {
            JuliaVideoTimeline timeline = JuliaVideoTimeline.of(video(path(c(0, 0), c(1, 0)), "1", fps));
            for (int frame = 0; frame < timeline.frameCount(); frame++) {
                double real = timeline.parameterAt(frame).real();
                assertTrue(real >= 0 && real <= 1, fps + " fps, frame " + frame + ": " + real);
            }
        }
    }

    @Test
    void framesOfAOneUlpSegmentStayOnItAndMoveForward() {
        double from = 0.1;
        double to = Math.nextUp(0.1);
        for (int fps = 1; fps <= 120; fps++) {
            JuliaVideoTimeline timeline = JuliaVideoTimeline.of(video(path(c(from, 0), c(to, 0)), "1", fps));
            double previous = from;
            for (int frame = 0; frame < timeline.frameCount(); frame++) {
                double real = timeline.parameterAt(frame).real();
                assertTrue(real >= previous && real <= to, fps + " fps, frame " + frame + ": " + real);
                previous = real;
            }
        }
    }

    @Test
    void aFiniteSegmentNearTheTopOfTheRangeIsTimed() {
        JuliaVideoTimeline timeline = JuliaVideoTimeline.of(video(path(c(1e308, 0), c(1.1e308, 0)), "1", 30));

        assertEquals(c(1e308, 0), timeline.parameterAt(0));
        assertEquals(c(1.1e308, 0), timeline.parameterAt(29));
        double middle = timeline.parameterAt(15).real();
        assertTrue(middle > 1e308 && middle < 1.1e308, "Middle frame: " + middle);
    }

    @Test
    void curvesNearTheTopOfTheRangeAreTimedInBothModes() {
        java.util.List<double[]> fieldInputs = new java.util.ArrayList<>();
        JuliaVideoTimeline.BoundaryField recording = field(FIELD, (real, imaginary) -> {
            fieldInputs.add(new double[] {real, imaginary});
            return 4;
        });
        for (JuliaVideoPath path : List.of(
                path(c(1e308, 0), c(1.1e308, 0)),
                path(c(1e308, 0), c(1.1e308, 0), c(1.2e308, 0)))) {
            JuliaVideoTimeline uniform = JuliaVideoTimeline.of(video(path, "1", 30));
            JuliaVideoTimeline slowdown = JuliaVideoTimeline.of(
                    video(path, JuliaVideoTiming.boundarySlowdown(FIELD), "1", 30), recording);
            for (JuliaVideoTimeline timeline : List.of(uniform, slowdown)) {
                double previous = path.first().real();
                for (int frame = 0; frame < timeline.frameCount(); frame++) {
                    double real = timeline.parameterAt(frame).real();
                    assertTrue(real >= previous && real <= path.last().real(), path + " frame " + frame + ": " + real);
                    previous = real;
                }
                assertEquals(path.last(), timeline.parameterAt(timeline.frameCount() - 1));
            }
        }
        assertFalse(fieldInputs.isEmpty());
        for (double[] input : fieldInputs) {
            assertTrue(input[0] >= 1e308 && input[0] <= 1.2e308 && input[1] == 0,
                    "The boundary field sampled " + input[0] + ", " + input[1]);
        }
    }

    @Test
    void aCoordinateSharedByEveryPointIsKeptExactly() {
        double tiny = Double.MIN_VALUE;
        JuliaVideoTimeline segment = JuliaVideoTimeline.of(video(path(c(4, tiny), c(5, tiny)), "1", 3));
        assertEquals(c(4.5, tiny), segment.parameterAt(1));

        JuliaVideoTimeline curve = JuliaVideoTimeline.of(video(path(c(tiny, 4), c(tiny, 6), c(tiny, 5)), "1", 30));
        for (int frame = 0; frame < curve.frameCount(); frame++) {
            assertEquals(tiny, curve.parameterAt(frame).real(), "Frame " + frame);
        }
    }

    @Test
    void aCurveLeavingTheRangeBetweenTableSamplesIsRejectedWhenBuilt() {
        // The bulge around the corner exceeds the largest finite value only between samples.
        double h = 1.673715261132872e308;
        JuliaVideo bulging = video(path(c(h, 0), c(h, h), c(0, h)), "30", 120);
        assertEquals(3_600, bulging.frameCount());
        assertThrows(IllegalArgumentException.class, () -> JuliaVideoTimeline.of(bulging));
    }

    @Test
    void everyFrameOfAnAcceptedCurveNearTheTopOfTheRangeIsFinite() {
        double h = 1.6e308;
        JuliaVideoTimeline timeline = JuliaVideoTimeline.of(video(path(c(h, 0), c(h, h), c(0, h)), "30", 120));
        double largest = 0;
        for (int frame = 0; frame < timeline.frameCount(); frame++) {
            JuliaParameters point = timeline.parameterAt(frame);
            largest = Math.max(largest, Math.max(point.real(), point.imaginary()));
        }
        assertTrue(largest > h, "The curve bulges past the corner: " + largest);
    }

    @Test
    void stationaryPointsOfACubicAreFound() {
        // u ↦ (u - 0.25)² sampled at 0, 1/3, 2/3, 1 has its minimum at 0.25.
        java.util.function.DoubleUnaryOperator square = u -> (u - 0.25) * (u - 0.25);
        double[] roots = JuliaVideoSpline.stationaryPoints(square.applyAsDouble(0), square.applyAsDouble(1 / 3.0),
                square.applyAsDouble(2 / 3.0), square.applyAsDouble(1));
        assertEquals(1, roots.length);
        assertEquals(0.25, roots[0], 1e-12);

        // u ↦ u³ - 1.5u² + 0.5u = u (u - 0.5)(u - 1) has two stationary points inside (0, 1).
        java.util.function.DoubleUnaryOperator cubic = u -> u * u * u - 1.5 * u * u + 0.5 * u;
        double[] both = JuliaVideoSpline.stationaryPoints(cubic.applyAsDouble(0), cubic.applyAsDouble(1 / 3.0),
                cubic.applyAsDouble(2 / 3.0), cubic.applyAsDouble(1));
        assertEquals(2, both.length);
        assertEquals(0.5 - Math.sqrt(3) / 6, Math.min(both[0], both[1]), 1e-12);
        assertEquals(0.5 + Math.sqrt(3) / 6, Math.max(both[0], both[1]), 1e-12);

        assertEquals(0, JuliaVideoSpline.stationaryPoints(0, 1, 2, 3).length, "A line has none");
    }

    @Test
    void aCurveOfLargeFiniteCoordinatesIsTimed() {
        JuliaVideoTimeline timeline = JuliaVideoTimeline.of(
                video(path(c(1e210, 0), c(1.1e210, 0), c(1.2e210, 0)), "1", 30));

        double previous = 1e210;
        for (int frame = 0; frame < timeline.frameCount(); frame++) {
            JuliaParameters point = timeline.parameterAt(frame);
            assertTrue(point.real() >= previous && point.real() <= 1.2e210, "Frame " + frame + ": " + point);
            assertEquals(0.0, point.imaginary());
            previous = point.real();
        }
        assertEquals(c(1.2e210, 0), timeline.parameterAt(timeline.frameCount() - 1));
    }

    @Test
    void motionIsUniformByPathLengthBetweenEasedEnds() {
        // Unevenly spaced keyframes on a line: uniform speed must not depend on the spacing.
        JuliaVideoTimeline timeline = JuliaVideoTimeline.of(
                video(path(c(0, 0), c(0.1, 0), c(0.3, 0), c(2, 0)), "4", 50));
        int frames = timeline.frameCount();
        double cruise = step(timeline, frames / 2);

        for (int frame = (int) (frames * 0.2); frame < frames * 0.8; frame++) {
            assertEquals(cruise, step(timeline, frame), cruise * 0.01, "Frame " + frame + " changes speed");
        }
        assertTrue(step(timeline, 1) < cruise * 0.05, "The motion starts slowly");
        assertTrue(step(timeline, frames - 1) < cruise * 0.05, "The motion stops slowly");
    }

    @Test
    void theCurvePassesThroughInteriorKeyframes() {
        JuliaVideoTimeline timeline = JuliaVideoTimeline.of(video(
                path(c(-1, 0), c(0, 1), c(1, 0)), "10", 120));
        double nearest = Double.POSITIVE_INFINITY;
        for (int frame = 0; frame < timeline.frameCount(); frame++) {
            JuliaParameters point = timeline.parameterAt(frame);
            nearest = Math.min(nearest, Math.hypot(point.real(), point.imaginary() - 1));
        }
        // Frames are about 0.003 apart along a path about 3 long.
        assertTrue(nearest < 0.002, "Closest frame to the middle keyframe: " + nearest);
    }

    @Test
    void repeatedBuildsGiveBitwiseIdenticalConstants() {
        JuliaVideoTimeline first = JuliaVideoTimeline.of(threePointVideo());
        JuliaVideoTimeline second = JuliaVideoTimeline.of(threePointVideo());

        for (int frame = 0; frame < first.frameCount(); frame++) {
            JuliaParameters a = first.parameterAt(frame);
            JuliaParameters b = second.parameterAt(frame);
            assertEquals(Double.doubleToRawLongBits(a.real()), Double.doubleToRawLongBits(b.real()));
            assertEquals(Double.doubleToRawLongBits(a.imaginary()), Double.doubleToRawLongBits(b.imaginary()));
        }
    }

    @Test
    void boundarySlowdownSlowsTheMotionWhereTheFieldIsClose() {
        // A synthetic boundary on the imaginary axis: slower within 0.1 of it, slowest within 0.01.
        JuliaVideoTimeline.BoundaryField field = field(FIELD, (real, imaginary) -> Math.min(8, Math.abs(real) * 80));
        JuliaVideo video = video(path(c(-2, 0), c(2, 0)), JuliaVideoTiming.boundarySlowdown(FIELD), "4", 50);
        JuliaVideoTimeline timeline = JuliaVideoTimeline.of(video, field);
        int frames = timeline.frameCount();

        int crossing = 0;
        while (timeline.parameterAt(crossing).real() < 0) crossing++;
        double nearBoundary = step(timeline, crossing);
        double far = step(timeline, (int) (frames * 0.25));
        assertTrue(nearBoundary < far * 0.2, nearBoundary + " is not much slower than " + far);
        assertTrue(nearBoundary > far * 0.05, "The minimum speed keeps the motion going: " + nearBoundary);
        assertEquals(c(2, 0), timeline.parameterAt(frames - 1));

        JuliaVideoTimeline repeated = JuliaVideoTimeline.of(video, field);
        for (int frame = 0; frame < frames; frame++) {
            assertEquals(timeline.parameterAt(frame), repeated.parameterAt(frame));
        }
    }

    @Test
    void boundarySlowdownNeedsTheJobsOwnField() {
        JuliaVideo slowdown = video(path(c(-2, 0), c(2, 0)), JuliaVideoTiming.boundarySlowdown(FIELD), "1", 30);
        JuliaVideo uniform = video(path(c(-2, 0), c(2, 0)), "1", 30);
        JuliaVideoTimeline.BoundaryField jobField = field(FIELD, (real, imaginary) -> 8);
        JuliaVideoTimeline.BoundaryField otherField = field(BoundaryFieldSettings.DEFAULT, (real, imaginary) -> 8);

        assertThrows(IllegalArgumentException.class, () -> JuliaVideoTimeline.of(slowdown));
        assertThrows(IllegalArgumentException.class, () -> JuliaVideoTimeline.of(slowdown, otherField),
                "A field computed with other settings, such as the explorer's thumbnail, is refused");
        assertThrows(IllegalArgumentException.class, () -> JuliaVideoTimeline.of(uniform, jobField));
        assertDoesNotThrow(() -> JuliaVideoTimeline.of(slowdown, jobField));
    }

    @Test
    void aFieldWithoutNearbyBoundaryTimesLikeUniformMotion() {
        JuliaVideoTimeline.BoundaryField far = field(FIELD, (real, imaginary) -> FIELD.range());
        JuliaVideoTimeline slowdown = JuliaVideoTimeline.of(
                video(threePointVideo().path(), JuliaVideoTiming.boundarySlowdown(FIELD), "5", 30), far);
        JuliaVideoTimeline uniform = JuliaVideoTimeline.of(threePointVideo());

        for (int frame = 0; frame < uniform.frameCount(); frame++) {
            assertEquals(uniform.parameterAt(frame), slowdown.parameterAt(frame));
        }
    }

    @Test
    void speedIsProportionalToTheBoundaryDistanceWithinTheRange() {
        assertEquals(1.0, JuliaVideoTimeline.speed(FIELD, 8));
        assertEquals(1.0, JuliaVideoTimeline.speed(FIELD, Double.POSITIVE_INFINITY));
        assertEquals(0.5, JuliaVideoTimeline.speed(FIELD, 4));
        assertEquals(0.1, JuliaVideoTimeline.speed(FIELD, 0));
        assertThrows(IllegalArgumentException.class, () -> JuliaVideoTimeline.speed(FIELD, Double.NaN));
    }

    @Test
    void easingIsMonotoneSymmetricAndContinuous() {
        assertEquals(0.0, JuliaVideoTimeline.ease(0));
        assertEquals(1.0, JuliaVideoTimeline.ease(1));
        assertEquals(0.5, JuliaVideoTimeline.ease(0.5), 1e-15);
        double previous = 0;
        for (int step = 1; step <= 1_000; step++) {
            double progress = step / 1_000.0;
            double eased = JuliaVideoTimeline.ease(progress);
            assertTrue(eased > previous, "Not increasing at " + progress);
            assertTrue(eased - previous < 0.0013, "Jump at " + progress);
            assertEquals(1, eased + JuliaVideoTimeline.ease(1 - progress), 1e-12, "Asymmetric at " + progress);
            previous = eased;
        }
        double ramp = JuliaVideoTimeline.EASE_FRACTION;
        assertEquals(JuliaVideoTimeline.ease(Math.nextDown(ramp)), JuliaVideoTimeline.ease(ramp), 1e-12);
    }

    @Test
    void curvesBeyondTheFiniteRangeAreRejected() {
        // The spline bulges outward around the corner, past the largest finite value.
        double max = Double.MAX_VALUE;
        JuliaVideo overflowing = video(path(c(max, 0), c(max, max), c(0, max)), "1", 30);
        assertThrows(IllegalArgumentException.class, () -> JuliaVideoTimeline.of(overflowing));

        JuliaVideo acrossTheRange = video(path(c(1e308, 0), c(-1e308, 0)), "1", 30);
        assertEquals(0.0, JuliaVideoTimeline.of(acrossTheRange).parameterAt(15).real(), 1e307);

        JuliaVideo outsideTheMap = video(path(c(-40, 25), c(60, -30), c(10, 10)), "1", 30);
        assertDoesNotThrow(() -> JuliaVideoTimeline.of(outsideTheMap).parameterAt(15));
    }

    private static double step(JuliaVideoTimeline timeline, int frame) {
        JuliaParameters a = timeline.parameterAt(frame - 1);
        JuliaParameters b = timeline.parameterAt(frame);
        return Math.hypot(b.real() - a.real(), b.imaginary() - a.imaginary());
    }

    private static JuliaVideoTimeline.BoundaryField field(BoundaryFieldSettings settings, DoubleBinaryOperator pixels) {
        return new JuliaVideoTimeline.BoundaryField() {
            @Override
            public BoundaryFieldSettings settings() {
                return settings;
            }

            @Override
            public double pixels(double real, double imaginary) {
                return pixels.applyAsDouble(real, imaginary);
            }
        };
    }

    @Test
    void reversalSamplesBothEndsOnceEvenForOddAndMinimalCycles() {
        for (var mode : List.of(JuliaVideoPath.Playback.PING_PONG, JuliaVideoPath.Playback.CLOSED_PATH)) {
            var line = JuliaVideoPath.of(List.of(c(0, 0), c(1, 0)), mode);
            for (int frames : new int[]{2, 3, 5, 8}) {
                var timeline = JuliaVideoTimeline.of(video(line, "1", frames));
                assertEquals(line.first(), timeline.parameterAt(0));
                assertEquals(line.last(), timeline.parameterAt(frames / 2));
                for (int i = 1; i < frames; i++) {
                    double x = timeline.parameterAt(i).real();
                    double previous = timeline.parameterAt(i - 1).real();
                    assertTrue(x > 0 && (i <= frames / 2 ? x > previous : x < previous));
                    if (frames % 2 == 0) assertEquals(timeline.parameterAt(i), timeline.parameterAt(frames - i));
                }
            }
        }
    }

    @Test
    void closedSplineWrapsThroughTheFirstPointWithContinuousMotion() {
        var start = c(1, 0);
        var path = JuliaVideoPath.of(List.of(start, c(0, 1), c(-1, 0), c(0, -1), start),
                JuliaVideoPath.Playback.CLOSED_PATH);
        assertEquals(4, path.points().size());
        assertEquals(start, path.outline().getLast());
        var loop = JuliaVideoTimeline.of(video(path, "10", 100));
        assertEquals(-1, loop.turnaroundFrame());
        assertEquals(-1, loop.parameterAt(500).real(), 1e-12);
        var before = loop.parameterAt(999);
        var after = loop.parameterAt(1);
        assertTrue(before.imaginary() < -0.005 && after.imaginary() > 0.005);
        assertEquals(-before.imaginary(), after.imaginary(), 1e-12);
        assertEquals(1, before.real(), 0.0001);
        assertEquals(1, after.real(), 0.0001);
    }

    @Test
    void boundarySlowdownIncludesTheClosingSegmentAndBothLegs() {
        var points = List.of(c(0, 0), c(1, 0), c(1, 1), c(0, 1));
        var field = field(FIELD, (x, y) -> x < 0 ? 0 : FIELD.range());
        var loop = JuliaVideoPath.of(points, JuliaVideoPath.Playback.CLOSED_PATH);
        var slow = JuliaVideoTiming.boundarySlowdown(FIELD);
        var timeline = JuliaVideoTimeline.of(video(loop, slow, "1", 100), field);
        assertTrue(timeline.parameterAt(50).real() < 0, "Most time is spent on the closing segment");
        var line = JuliaVideoPath.of(points.subList(0, 2), JuliaVideoPath.Playback.PING_PONG);
        var back = JuliaVideoTimeline.of(video(line, slow, "1", 100), field(FIELD, (x, y) -> x < 0.5 ? 0 : 8));
        assertTrue(back.parameterAt(25).real() < 0.3);
        assertEquals(back.parameterAt(25), back.parameterAt(75));
    }
}
