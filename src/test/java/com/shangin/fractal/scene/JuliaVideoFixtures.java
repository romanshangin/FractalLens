package com.shangin.fractal.scene;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;

import java.math.BigDecimal;
import java.util.List;

/** Shared fixtures for Julia parameter video model tests. */
final class JuliaVideoFixtures {
    static final FractalScene JULIA = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE);

    private JuliaVideoFixtures() {}

    static JuliaParameters c(double real, double imaginary) {
        return new JuliaParameters(real, imaginary);
    }

    static JuliaVideoPath path(JuliaParameters... points) {
        return new JuliaVideoPath(List.of(points));
    }

    static JuliaVideo video(JuliaVideoPath path, String duration, int fps) {
        return video(path, JuliaVideoTiming.uniform(), duration, fps);
    }

    static JuliaVideo video(JuliaVideoPath path, JuliaVideoTiming timing, String duration, int fps) {
        return new JuliaVideo(JULIA, path, timing, new BigDecimal(duration), fps, 1920, 1080,
                VideoRenderQuality.BASE, VideoFormat.PNG_SEQUENCE);
    }

    static JuliaVideo threePointVideo() {
        return video(path(c(-0.8, 0.156), c(-0.4, 0.6), c(0.285, 0.01)), "5", 30);
    }
}
