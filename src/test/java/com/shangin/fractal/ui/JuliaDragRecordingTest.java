package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaVideo;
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
