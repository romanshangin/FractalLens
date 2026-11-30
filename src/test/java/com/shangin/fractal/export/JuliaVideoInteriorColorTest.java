package com.shangin.fractal.export;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoJobManifest;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTimeline;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.VideoFormat;
import com.shangin.fractal.scene.VideoRenderQuality;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JuliaVideoInteriorColorTest {

    private static final int TEAL = 0xFF108080;

    private static JuliaVideo video(int interiorColor) {
        FractalScene base = FractalScene.create(FractalPreset.JULIA, PalettePreset.FIRE);
        base = base.withColoring(base.coloring().withInteriorColor(interiorColor));
        // Both constants lie in the main cardioid, so every frame has a filled interior.
        var path = new JuliaVideoPath(List.of(new JuliaParameters(-0.1, 0.1), new JuliaParameters(0.2, -0.3)));
        return new JuliaVideo(base, path, JuliaVideoTiming.uniform(), BigDecimal.ONE, 2, 48, 32,
                VideoRenderQuality.BASE, VideoFormat.PNG_SEQUENCE);
    }

    @Test
    void everyFrameAndTheResumableManifestTakeTheInteriorColorFromTheScene() throws Exception {
        JuliaVideo teal = video(TEAL);
        JuliaVideo black = video(0xFF000000);
        JuliaVideoTimeline tealTimeline = JuliaVideoTimeline.of(teal);
        JuliaVideoTimeline blackTimeline = JuliaVideoTimeline.of(black);
        assertEquals(TEAL, JuliaVideoJobManifest.read(JuliaVideoJobManifest.create(teal, null).write())
                .video().baseScene().coloring().interiorColor());
        var target = new RenderTarget(teal.width(), teal.height());

        try (var renderer = new AdaptivePngExportService()) {
            for (int frame : new int[] {0, tealTimeline.frameCount() - 1}) {
                assertEquals(TEAL, tealTimeline.sceneAt(frame).coloring().interiorColor());
                int[] tealPixels = renderer.renderVideoFrame(tealTimeline.sceneAt(frame), target, false, () -> false);
                int[] blackPixels = renderer.renderVideoFrame(blackTimeline.sceneAt(frame), target, false, () -> false);
                int interior = 0;
                for (int index = 0; index < tealPixels.length; index++) {
                    if (tealPixels[index] != blackPixels[index]) {
                        assertEquals(0xFF000000, blackPixels[index], "frame " + frame + " pixel " + index);
                        assertEquals(TEAL, tealPixels[index], "frame " + frame + " pixel " + index);
                        interior++;
                    }
                }
                assertTrue(interior > tealPixels.length / 20, "frame " + frame + " shows the interior");
            }
        }
    }
}
