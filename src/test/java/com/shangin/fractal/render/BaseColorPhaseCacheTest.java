package com.shangin.fractal.render;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.coloring.SmoothColorLookup;
import com.shangin.fractal.coloring.SmoothPaletteColoring;
import com.shangin.fractal.formula.FractalSample;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BaseColorPhaseCacheTest {

    @Test
    void cachedBasePhasesMatchDirectColoringAcrossAnimatedOffset() {
        FractalData data = new FractalData(4, 1, 20_001_000);
        data.set(0, new FractalSample(20_000_001, true, 4.0, 0.0));
        data.set(1, new FractalSample(812, true, 8.0, 1.0));
        data.set(2, new FractalSample(300, false, 0.0, 0.0));
        data.set(3, new FractalSample(47, true, 3.0, 2.0));
        var phaseSource = new SmoothPaletteColoring(PalettePreset.ICE.palette(), 0.0075, 0.0);
        var animated = new SmoothPaletteColoring(PalettePreset.FIRE.palette(), 0.0075, 1.371);
        BaseColorPhaseCache cache = BaseColorPhaseCache.create(data, phaseSource);
        int[] actual = new int[data.size()];

        cache.recolorInto(actual, new SmoothColorLookup(animated));

        for (int index = 0; index < data.size(); index++) {
            assertEquals(
                    animated.color(
                            data.iterations(index), data.smoothIterations(index),
                            data.escaped(index), data.maxIterations()),
                    actual[index]
            );
        }
        assertTrue(cache.matches(animated));
    }

    @Test
    void recoloringFillsInteriorPixelsWithTheLookupsInteriorColor() {
        FractalData data = new FractalData(3, 1, 400);
        data.set(0, new FractalSample(30, true, 30.5, 0.0));
        data.set(1, new FractalSample(400, false, 0.0, 0.0));
        data.set(2, new FractalSample(90, true, 90.5, 0.0));
        var black = new SmoothPaletteColoring(PalettePreset.ICE.palette(), 0.0075, 0.2);
        var white = new SmoothPaletteColoring(PalettePreset.ICE.palette(), 0.0075, 0.2, 0xFFFFFFFF);
        BaseColorPhaseCache cache = BaseColorPhaseCache.create(data, black);
        int[] blackColors = new int[3];
        int[] whiteColors = new int[3];

        cache.recolorInto(blackColors, new SmoothColorLookup(black));
        cache.recolorInto(whiteColors, new SmoothColorLookup(white));

        assertEquals(0xFF000000, blackColors[1]);
        assertEquals(0xFFFFFFFF, whiteColors[1]);
        assertEquals(blackColors[0], whiteColors[0]);
        assertEquals(blackColors[2], whiteColors[2]);
        assertTrue(cache.matches(white), "The interior color does not invalidate cached phases");
    }
}
