package com.shangin.fractal.ui;

import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideoPath;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JuliaVideoPathDraftTest {
    private static final JuliaParameters A = new JuliaParameters(-0.8, 0.156);
    private static final JuliaParameters B = new JuliaParameters(0.285, 0.01);
    private static final JuliaParameters C = new JuliaParameters(-0.4, 0.6);

    @Test
    void keepsOrderedPointsSelectionAndMotionOptions() {
        var draft = new JuliaVideoPathDraft();
        assertTrue(draft.isEmpty());
        assertEquals(-1, draft.selected());
        assertNull(draft.path());

        draft.add(A);
        assertEquals(0, draft.selected(), "An added point is selected");
        assertNull(draft.path(), "One point is not a path");
        draft.add(B);
        draft.add(C);
        draft.select(1);
        draft.set(1, new JuliaParameters(0.3, 0.02));
        draft.setBoundarySlowdown(true);

        assertEquals(List.of(A, new JuliaParameters(0.3, 0.02), C), draft.points());
        assertEquals(1, draft.selected());
        assertTrue(draft.boundarySlowdown());
        assertEquals(draft.points(), draft.path().points());
    }

    @Test
    void signedZerosCoincideButAdjacentDoublesSurviveEditing() {
        var draft = new JuliaVideoPathDraft();
        draft.add(new JuliaParameters(-0.0, 0.0));
        draft.add(new JuliaParameters(0.0, -0.0));
        assertNull(draft.path());
        var adjacent = new JuliaParameters(Double.MIN_VALUE, -0.0);
        draft.set(1, adjacent);
        assertEquals(Double.MIN_VALUE, draft.path().last().real());
        var text = JuliaVideoPathDraft.CoordinateEdit.of(adjacent);
        assertEquals(adjacent, JuliaParameterInput.parse(text.real(), text.imaginary()));
        draft.editCoordinates("bad", "-0");
        assertEquals("bad", draft.edit().real());
        assertEquals(adjacent, draft.point(1));
        draft.set(1, draft.point(0));
        assertNull(draft.edit());
        assertNull(draft.path());
    }

    @Test
    void coincidentPointsAreNotYetAPath() {
        var draft = new JuliaVideoPathDraft();
        draft.add(A);
        draft.add(A);
        assertNull(draft.path());
        draft.add(B);
        assertEquals(List.of(A, B), draft.path().points());
    }

    @Test
    void removingAndClearingDropTheSelectionButKeepMotionOptions() {
        var draft = new JuliaVideoPathDraft();
        draft.add(A);
        draft.add(B);
        draft.add(C);
        draft.select(0);
        draft.removeSelected();
        assertEquals(List.of(B, C), draft.points());
        assertEquals(-1, draft.selected());
        draft.removeSelected();
        assertEquals(2, draft.size(), "Without a selection nothing is removed");

        draft.setBoundarySlowdown(true);
        draft.clearPoints();
        assertTrue(draft.isEmpty());
        assertEquals(-1, draft.selected());
        assertTrue(draft.boundarySlowdown());
    }

    @Test
    void anExportedPathIsASnapshotThatLaterEditsDoNotChange() {
        var draft = new JuliaVideoPathDraft();
        draft.add(A);
        draft.add(B);
        JuliaVideoPath exported = draft.path();
        List<JuliaParameters> points = draft.points();

        draft.set(0, C);
        draft.clearPoints();

        assertEquals(List.of(A, B), exported.points());
        assertEquals(List.of(A, B), points, "Returned points are a copy");
    }

    @Test
    void rejectsInvalidSelectionAndPointsBeyondTheLimit() {
        var draft = new JuliaVideoPathDraft();
        assertThrows(IndexOutOfBoundsException.class, () -> draft.select(0));
        assertThrows(NullPointerException.class, () -> draft.add(null));
        for (int index = 0; index < JuliaVideoPath.MAX_POINTS; index++) draft.add(new JuliaParameters(index, 0));
        assertThrows(IllegalStateException.class, () -> draft.add(A));
        assertEquals(JuliaVideoPath.MAX_POINTS, draft.size());
    }

    @Test
    void keepsThePreviewDurationTextAcrossClearing() {
        var draft = new JuliaVideoPathDraft();
        assertEquals(JuliaVideoPathDraft.DEFAULT_PREVIEW_DURATION, draft.previewDuration());
        draft.add(A);
        // An invalid entry is kept as typed so it stays correctable.
        draft.setPreviewDuration("0.");
        draft.clearPoints();
        assertEquals("0.", draft.previewDuration());
        assertThrows(NullPointerException.class, () -> draft.setPreviewDuration(null));
    }
}
