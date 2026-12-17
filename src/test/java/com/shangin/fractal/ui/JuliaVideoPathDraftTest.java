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
    void outgoingMotionFollowsThePointAndOnlyActiveSegmentsReachExport() {
        var draft = new JuliaVideoPathDraft();
        draft.add(A);
        draft.add(B);
        draft.add(C);
        draft.select(1);
        var motion = new JuliaVideoPath.Segment(true, JuliaVideoPath.Pace.EASE, 25);
        draft.setMotion(motion);
        var snapshot = draft.path();
        draft.insertAfterSelected(B);
        assertTrue(draft.hasOutgoingSegment(draft.path()));
        assertEquals(snapshot, draft.path());
        draft.select(1);
        assertFalse(draft.hasOutgoingSegment(draft.path()));
        draft.undo();
        draft.moveSelectedTo(2);
        assertFalse(draft.path().customized());
        draft.setPlayback(JuliaVideoPath.Playback.CLOSED_PATH);
        assertEquals(motion, draft.path().motion().getLast());
        draft.startAtSelected();
        assertEquals(motion, draft.path().motion().getFirst());
        draft.reverse();
        assertEquals(motion, draft.path().motion().getLast());
        draft.clearPoints();
        draft.undo();
        assertEquals(motion, draft.selectedMotion());
        assertEquals(motion, snapshot.motion().get(1));
    }

    @Test
    void orderEditsRestoreTheExactOccurrenceAndKeepTheExportSnapshot() {
        var draft = new JuliaVideoPathDraft();
        draft.add(A);
        draft.add(B);
        draft.add(C);
        draft.select(1);
        var exported = draft.path();
        draft.insertAfterSelected(B);
        assertEquals(List.of(A, B, B, C), draft.points());
        assertEquals(exported, draft.path());
        draft.moveSelectedTo(1);
        assertEquals(1, draft.selected());
        draft.undo();
        assertEquals(2, draft.selected());
        draft.redo();
        assertEquals(1, draft.selected());
        draft.moveSelectedTo(0);
        draft.reverse();
        assertEquals(List.of(C, B, A, B), draft.path().points());
        assertEquals(3, draft.selected());
        draft.undo();
        assertEquals(List.of(B, A, B, C), draft.points());
        assertEquals(0, draft.selected());
        draft.redo();
        draft.startAtSelected();
        assertEquals(3, draft.selected());
        draft.setPlayback(JuliaVideoPath.Playback.CLOSED_PATH);
        draft.startAtSelected();
        assertEquals(0, draft.selected());
        assertEquals(List.of(B, C, B, A), draft.path().points());
        draft.undo();
        assertEquals(3, draft.selected());
        assertEquals(List.of(C, B, A, B), draft.points());
        draft.redo();
        assertEquals(B, draft.path().first());
        assertEquals(List.of(A, B, C), exported.points());
    }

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
    void removingSelectsTheNextPointAndClearingKeepsMotionOptions() {
        var draft = new JuliaVideoPathDraft();
        draft.add(A);
        draft.add(B);
        draft.add(C);
        draft.select(0);
        draft.removeSelected();
        assertEquals(List.of(B, C), draft.points());
        assertEquals(0, draft.selected());
        draft.select(-1);
        draft.removeSelected();
        assertEquals(2, draft.size(), "Without a selection nothing is removed");

        draft.setBoundarySlowdown(true);
        draft.clearPoints();
        assertTrue(draft.isEmpty());
        assertEquals(-1, draft.selected());
        assertTrue(draft.boundarySlowdown());
    }

    @Test
    void undoAndRedoRestoreBothSelectionsEvenAfterNavigation() {
        var draft = new JuliaVideoPathDraft();
        draft.add(A);
        draft.add(B);
        draft.add(C);
        draft.select(2);
        draft.removeSelected();
        draft.select(0);
        draft.undo();
        assertEquals(List.of(A, B, C), draft.points());
        assertEquals(2, draft.selected());
        draft.select(0);
        draft.redo();
        assertEquals(List.of(A, B), draft.points());
        assertEquals(1, draft.selected());
        draft.clearPoints();
        draft.setDuration("bad");
        draft.undo();
        assertEquals(1, draft.selected());
        assertEquals("bad", draft.duration());
        draft.redo();
        assertTrue(draft.isEmpty());
        assertEquals(-1, draft.selected());
    }

    @Test
    void insertAndDragIsOneStepAndANoOpPreservesRedo() {
        var draft = new JuliaVideoPathDraft();
        draft.add(A);
        draft.beginDrag();
        draft.add(B);
        draft.set(1, C);
        assertFalse(draft.canUndo());
        draft.endDrag();
        draft.undo();
        assertEquals(List.of(A), draft.points());
        assertEquals(0, draft.selected());
        draft.beginDrag();
        draft.set(0, B);
        draft.set(0, A);
        draft.endDrag();
        draft.editCoordinates("bad", "0");
        draft.redo();
        assertEquals(List.of(A), draft.points());
        draft.revertEdit();
        draft.redo();
        assertEquals(List.of(A, C), draft.points());
        assertEquals(1, draft.selected());
        draft.undo();
        draft.set(0, C);
        assertFalse(draft.canRedo());
        draft.undo();
        draft.undo();
        assertTrue(draft.isEmpty());
        assertFalse(draft.canUndo());
    }

    @Test
    void onlyTheLastHundredEditsRemainUndoable() {
        var draft = new JuliaVideoPathDraft();
        draft.add(A);
        for (int i = 1; i <= 100; i++) draft.set(0, new JuliaParameters(i, 0));
        for (int i = 0; i < 100; i++) {
            assertTrue(draft.canUndo());
            draft.undo();
        }
        assertEquals(List.of(A), draft.points());
        assertFalse(draft.canUndo());
        for (int i = 0; i < 100; i++) draft.redo();
        assertEquals(new JuliaParameters(100, 0), draft.point(0));
        assertFalse(draft.canRedo());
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
        assertThrows(IllegalStateException.class, () -> draft.insertAfterSelected(A));
        assertEquals(JuliaVideoPath.MAX_POINTS, draft.size());
    }

    @Test
    void keepsTheSharedTimingTextAcrossClearing() {
        var draft = new JuliaVideoPathDraft();
        assertEquals("5", draft.duration(), "Preview and Export start with 5 seconds");
        assertEquals(JuliaVideoExportSettings.Draft.DEFAULT.duration(), draft.duration());
        assertEquals(JuliaVideoExportSettings.Draft.DEFAULT.frameRate(), draft.frameRate());
        draft.add(A);
        // An invalid entry is kept as typed so it stays correctable.
        draft.setDuration("0.");
        draft.clearPoints();
        assertEquals("0.", draft.duration());
        assertThrows(NullPointerException.class, () -> draft.setDuration(null));
    }

    @Test
    void acceptedExportTimingReplacesTheSharedTimingAndNotifiesOnlyOnChange() {
        var draft = new JuliaVideoPathDraft();
        var notified = new int[1];
        draft.setOnTimingChanged(() -> notified[0]++);
        draft.setTiming("2.5", "24");
        assertEquals("2.5", draft.duration());
        assertEquals("24", draft.frameRate());
        assertEquals(1, notified[0]);
        draft.setTiming("2.5", "24");
        assertEquals(1, notified[0], "Unchanged timing needs no refresh");
        draft.setDuration("3");
        assertEquals(1, notified[0], "Path's own edits are already shown");
        var replaced = new int[1];
        draft.setOnTimingChanged(() -> replaced[0]++);
        draft.setTiming("3", "60");
        assertEquals(1, notified[0], "Only the latest editor follows the timing");
        assertEquals(1, replaced[0]);
        assertThrows(NullPointerException.class, () -> draft.setTiming(null, "30"));
        assertThrows(NullPointerException.class, () -> draft.setOnTimingChanged(null));
    }
}
