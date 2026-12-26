package com.shangin.fractal.scene;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SceneHistoryTest {
    private final FractalScene initial = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE);

    @Test void restoresCompleteSceneAndExactDecimals() {
        var history = new SceneHistory(initial);
        var next = initial.withFractal(FractalPreset.JULIA,
                new Viewport("-0.743643887037151123456789", "0.131825904205330987654321", "1e-80"))
                .withIterations(new IterationSettings(400, 70))
                .withJuliaParameters(new JuliaParameters(-0.4, 0.6))
                .withColoring(new ColoringSettings(PalettePreset.FIRE))
                .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.FAST));
        history.record(next);
        assertEquals(initial, history.undo());
        assertEquals(next, history.redo());
        assertEquals(next, FractalSceneJson.read(FractalSceneJson.write(next)));
    }

    @Test void duplicateAndTransientUpdatesDoNotAddActionsOrClearRedo() {
        var history = new SceneHistory(initial);
        history.record(initial);
        assertFalse(history.canUndo());
        var next = initial.withIterations(new IterationSettings(400, 70));
        history.record(next);
        history.record(next);
        assertEquals(initial, history.undo());
        var resized = initial.withViewport(new Viewport("-0.5", "0", "2"));
        history.replaceCurrent(resized);
        assertTrue(history.canRedo());
        assertEquals(next, history.redo());
        assertEquals(resized, history.undo());
    }

    @Test void scenesThatDifferOnlyInRoundingErrorAreSeparateActions() {
        // The error decides whether a coordinate next to an axis is zero, so the pixels differ.
        var panned = initial.withViewport(new Viewport("0", "0", "1.8").shiftedByPixels(1, 0, 801, 599));
        var typed = initial.withViewport(new Viewport(panned.viewport().center(), panned.viewport().scaleExact()));
        assertNotEquals(panned, typed);
        assertTrue(panned.viewport().hasSameCoordinates(typed.viewport()));
        var restored = FractalSceneJson.read(FractalSceneJson.write(panned));
        assertEquals(panned, restored);
        assertEquals(panned.hashCode(), restored.hashCode());

        var history = new SceneHistory(panned);
        history.record(restored);
        assertFalse(history.canUndo());
        history.record(typed);
        assertTrue(history.canUndo());
        assertEquals(panned.viewport().centerError(), history.undo().viewport().centerError());
        assertEquals(typed.viewport().centerError(), history.redo().viewport().centerError());
    }

    @Test void adjacentScenesAreReadWithoutChangingHistory() {
        var history = new SceneHistory(initial);
        assertNull(history.previous());
        assertNull(history.next());
        var next = initial.withIterations(new IterationSettings(400, 70));
        history.record(next);
        assertEquals(initial, history.previous());
        assertNull(history.next());
        assertEquals(next, history.current());
        history.undo();
        assertNull(history.previous());
        assertEquals(next, history.next());
        assertEquals(initial, history.current());
    }

    @Test void newActionAfterUndoDiscardsRedo() {
        var history = new SceneHistory(initial);
        history.record(initial.withIterations(new IterationSettings(400, 70)));
        history.undo();
        var branch = initial.withColoring(new ColoringSettings(PalettePreset.FIRE));
        history.record(branch);
        assertFalse(history.canRedo());
        assertEquals(branch, history.redo());
        assertEquals(initial, history.undo());
        assertEquals(initial, history.undo());
    }

    @Test void retainsAtMostOneHundredActions() {
        var history = new SceneHistory(initial);
        for (int i = 1; i <= 110; i++) history.record(initial.withIterations(new IterationSettings(i, 0)));
        int count = 0;
        FractalScene oldest = null;
        while (history.canUndo()) { oldest = history.undo(); count++; }
        assertEquals(100, count);
        assertEquals(10, oldest.iterations().baseIterations());
    }
}
