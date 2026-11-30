package com.shangin.fractal.coloring;

import com.shangin.fractal.formula.FractalSample;
import com.shangin.fractal.render.FractalData;
import com.shangin.fractal.scene.ColoringSettings;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InteriorColorTest {

    private static final int TEAL = 0xFF108080;

    private static FractalData mixedFrame() {
        FractalData data = new FractalData(4, 1, 500);
        data.set(0, new FractalSample(12, true, 12.4, 0.0));
        data.set(1, new FractalSample(500, false, 0.0, 0.0));
        data.set(2, new FractalSample(80, true, 80.7, 0.0));
        data.set(3, new FractalSample(500, false, 0.0, 0.0));
        return data;
    }

    @Test
    void everyPaletteStrategyColorsInteriorPointsAndKeepsEscapedColors() {
        FractalData data = mixedFrame();
        Palette palette = PalettePreset.FIRE.palette();
        ColoringStrategy[][] pairs = {
                {new SmoothPaletteColoring(palette, 0.02, 0.3), new SmoothPaletteColoring(palette, 0.02, 0.3, TEAL)},
                {new PaletteColoring(palette), new PaletteColoring(palette, TEAL)},
                {new HistogramPaletteColoring(palette, 0.3, data),
                        new HistogramPaletteColoring(palette, 0.3, TEAL, data)},
        };
        for (ColoringStrategy[] pair : pairs) {
            for (int index = 0; index < data.size(); index++) {
                int black = pair[0].color(data.iterations(index), data.smoothIterations(index),
                        data.escaped(index), data.maxIterations());
                int custom = pair[1].color(data.iterations(index), data.smoothIterations(index),
                        data.escaped(index), data.maxIterations());
                if (data.escaped(index)) {
                    assertEquals(black, custom, pair[1].getClass().getSimpleName() + " escaped pixel " + index);
                } else {
                    assertEquals(InteriorColor.DEFAULT, black);
                    assertEquals(TEAL, custom, pair[1].getClass().getSimpleName() + " interior pixel " + index);
                }
            }
        }
    }

    @Test
    void settingsCarryTheInteriorColorIntoEveryStrategyExceptOrbitTraps() {
        FractalData data = mixedFrame();
        ColoringSettings smooth = new ColoringSettings(PalettePreset.ICE).withInteriorColor(TEAL);
        assertEquals(InteriorColor.DEFAULT, new ColoringSettings(PalettePreset.ICE).interiorColor());
        assertEquals(TEAL, smooth.createStrategy().color(500, 0.0, false, 500));
        assertEquals(TEAL, smooth.createStrategy(data).color(500, 0.0, false, 500));

        ColoringSettings histogram = new ColoringSettings(PalettePreset.ICE,
                PalettePreset.ICE.stops(), smooth.colorScale(), 0.0, true, OrbitTrap.NONE, TEAL);
        assertEquals(TEAL, histogram.createStrategy(data).color(500, 0.0, false, 500));
        var completed = (HistogramPaletteColoring) histogram.withInteriorColor(InteriorColor.DEFAULT)
                .createStrategy(data);
        assertEquals(TEAL, histogram.createProgressiveStrategy(completed).color(500, 0.0, false, 500),
                "Progressive pixels use the new interior color, not the completed frame's");

        ColoringSettings trap = new ColoringSettings(PalettePreset.ICE, PalettePreset.ICE.stops(),
                smooth.colorScale(), 0.0, false, OrbitTrap.POINT, TEAL);
        ColoringSettings blackTrap = trap.withInteriorColor(InteriorColor.DEFAULT);
        for (double distance : new double[] {Double.NaN, 0.25}) {
            for (boolean escaped : new boolean[] {false, true}) {
                assertEquals(blackTrap.createStrategy().color(40, 40.5, escaped, 500, distance),
                        trap.createStrategy().color(40, 40.5, escaped, 500, distance),
                        "Orbit trap coloring ignores the interior color");
            }
        }
    }

    @Test
    void rejectsTranslucentInteriorColors() {
        ColoringSettings settings = new ColoringSettings(PalettePreset.ICE);
        assertThrows(IllegalArgumentException.class, () -> settings.withInteriorColor(0x80FF0000));
        assertThrows(IllegalArgumentException.class,
                () -> new SmoothPaletteColoring(PalettePreset.ICE.palette(), 0.02, 0.0, 0x00000000));
        assertEquals(0xFFFF0000, settings.withInteriorColor(0xFFFF0000).interiorColor());
    }
}
