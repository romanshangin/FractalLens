package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTimeline;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.VideoFormat;
import com.shangin.fractal.scene.VideoRenderQuality;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JuliaDragRecordingTest {
    @Test
    void playbackFollowsBothCollinearReversals() {
        var stroke = new JuliaDragRecording();
        for (int x : new int[]{10, 210, 30, 310}) stroke.sample(x, 80);
        var draft = new JuliaVideoPathDraft();
        draft.appendRecording(stroke);
        assertEquals(List.of(JuliaExplorer.point(10, 80), JuliaExplorer.point(210, 80),
                JuliaExplorer.point(30, 80), JuliaExplorer.point(310, 80)), draft.points());
        assertEquals(3, stroke.finish(3).size());
        var scene = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE);
        // Both turns fall in the cruise phase, at (0.075 + 0.85 * distance / 660) * 1320.
        var timeline = JuliaVideoTimeline.of(new JuliaVideo(scene, draft.path(), JuliaVideoTiming.uniform(),
                new BigDecimal("13.21"), 100, 640, 480, VideoRenderQuality.BASE, VideoFormat.MP4_H264));
        assertEquals(210, JuliaExplorer.mapX(timeline.parameterAt(439)), 1e-8);
        assertEquals(30, JuliaExplorer.mapX(timeline.parameterAt(745)), 1e-8);
        double previous = 10;
        double distance = 0;
        for (int i = 0; i < timeline.frameCount(); i++) {
            var point = timeline.parameterAt(i);
            double x = JuliaExplorer.mapX(point);
            distance += Math.abs(x - previous);
            previous = x;
            assertEquals(80, JuliaExplorer.mapY(point), 1e-8);
        }
        assertEquals(660, distance, 1e-8);
    }

    @Test
    void compactionPreservesNearlyStraightReversalsEvenWithSmallSteps() {
        var stroke = new JuliaDragRecording();
        stroke.sample(310, 80);
        stroke.sample(110, 80.1);
        for (int i = 1; i <= 240; i++) stroke.sample(110 + i * 0.75, 80);
        for (int i = 1; i <= 280; i++) stroke.sample(290 - i, 80);
        assertTrue(stroke.trace().size() < 512);
        assertEquals(List.of(JuliaExplorer.point(310, 80), JuliaExplorer.point(110, 80.1),
                JuliaExplorer.point(290, 80), JuliaExplorer.point(10, 80)), stroke.finish(64));
    }

    @Test
    void subToleranceBacktrackingDoesNotSpendKeyframes() {
        var stroke = new JuliaDragRecording();
        for (double x : new double[]{10, 210, 209.5, 310}) stroke.sample(x, 80);
        assertEquals(List.of(JuliaExplorer.point(10, 80), JuliaExplorer.point(310, 80)), stroke.finish(64));
    }

    @Test
    void playbackFollowsBothLegsWithoutRoundingTheCorner() {
        var stroke = new JuliaDragRecording();
        for (int i = 0; i <= 100; i++) stroke.sample(10 + i, 10);
        for (int i = 0; i <= 100; i++) stroke.sample(110, 10 + i);
        var draft = new JuliaVideoPathDraft();
        draft.appendRecording(stroke);
        assertEquals(List.of(JuliaExplorer.point(10, 10), JuliaExplorer.point(110, 10),
                JuliaExplorer.point(110, 110)), draft.points());
        var scene = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE);
        var timeline = JuliaVideoTimeline.of(new JuliaVideo(scene, draft.path(), JuliaVideoTiming.uniform(),
                BigDecimal.ONE, 41, 640, 480, VideoRenderQuality.BASE, VideoFormat.MP4_H264));
        assertEquals(draft.point(0), timeline.parameterAt(0));
        assertEquals(draft.point(2), timeline.parameterAt(40));
        for (int i = 0; i <= 40; i++) {
            var point = timeline.parameterAt(i);
            if (i <= 20) assertEquals(10, JuliaExplorer.mapY(point), 1e-8);
            if (i >= 20) assertEquals(110, JuliaExplorer.mapX(point), 1e-8);
        }
    }

    @Test
    void longStrokeKeepsExactEndpointsAcrossBufferCompactionsAndPointLimits() {
        var stroke = new JuliaDragRecording();
        for (int i = 0; i < 4096; i++) stroke.sample(i % 300, i % 2 * 200);
        assertTrue(stroke.trace().size() <= 512);
        assertEquals(64, stroke.finish(1024).size());
        assertEquals(JuliaExplorer.point(0, 0), stroke.finish(1024).getFirst());
        assertEquals(JuliaExplorer.point(195, 200), stroke.finish(1024).getLast());
        assertEquals(List.of(JuliaExplorer.point(0, 0), JuliaExplorer.point(195, 200)), stroke.finish(2));
        assertTrue(stroke.finish(1).isEmpty());
    }

    @Test
    void recordingUsesOnlyRemainingSlotsAndCannotReplaceAnExistingPoint() {
        var draft = new JuliaVideoPathDraft();
        for (int i = 0; i < JuliaVideoPath.MAX_POINTS - 2; i++) draft.add(JuliaExplorer.point(i % 300, 15));
        var original = draft.points();
        var stroke = new JuliaDragRecording();
        stroke.sample(10, 80);
        stroke.sample(210, 80);
        stroke.sample(210, 180);
        draft.appendRecording(stroke);
        assertEquals(JuliaVideoPath.MAX_POINTS, draft.size());
        assertEquals(original, draft.points().subList(0, original.size()));
        assertEquals(List.of(JuliaExplorer.point(10, 80), JuliaExplorer.point(210, 180)),
                draft.points().subList(original.size(), draft.size()));
        draft.undo();
        assertEquals(original, draft.points());
        draft.add(JuliaExplorer.point(50, 50));
        var oneSlot = draft.points();
        draft.appendRecording(stroke);
        assertEquals(oneSlot, draft.points());
        draft.undo();
        assertEquals(original, draft.points());
    }

    @Test
    void preservesBacktrackingAndIgnoresAStationaryClick() {
        var stroke = new JuliaDragRecording();
        stroke.sample(0, 0);
        stroke.sample(-5, -5);
        assertTrue(stroke.finish(64).isEmpty());
        stroke.sample(100, 0);
        stroke.sample(0, 0);
        assertEquals(List.of(JuliaExplorer.point(0, 0), JuliaExplorer.point(100, 0),
                JuliaExplorer.point(0, 0)), stroke.finish(64));
    }
}
