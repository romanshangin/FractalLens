package com.shangin.fractal.ui;

import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaPathInterpolation;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoPath.Segment;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * The Julia video path a main window keeps for its session, independently of the parameter
 * map: the ordered keyframes, the selected keyframe, the motion options and the timing that
 * Preview and Export share. The duration and frame rate are kept as entered text, so an invalid
 * entry stays correctable. Closing and reopening the map, switching away from Julia and back, or
 * recovering from a render failure therefore keeps the draft. Other export settings belong to the
 * window's {@link JuliaVideoExportWindow}, which outlives the map in the same way and writes accepted
 * timing back here. Exports copy the path into an immutable {@link JuliaVideoPath}, so later edits
 * never reach a running export. FX thread only.
 */
final class JuliaVideoPathDraft {
    private static final int HISTORY_LIMIT = 100;
    private record State(List<JuliaParameters> points, List<Segment> motion, int selected) {}
    private record Change(State before, State after) {}

    private final ArrayDeque<Change> undo = new ArrayDeque<>();
    private final ArrayDeque<Change> redo = new ArrayDeque<>();
    private State dragStart;
    private final List<JuliaParameters> points = new ArrayList<>();
    private final List<Segment> motion = new ArrayList<>();
    private int selected = -1;
    private CoordinateEdit edit;
    private JuliaVideoPath.Playback playback = JuliaVideoPath.Playback.ONE_WAY;
    private boolean boundarySlowdown;
    private String duration = JuliaVideoExportSettings.Draft.DEFAULT.duration();
    private String frameRate = JuliaVideoExportSettings.Draft.DEFAULT.frameRate();
    private Runnable timingChanged = () -> {};

    /** Unapplied text belongs to the selected point and survives recreating the panel. */
    record CoordinateEdit(String real, String imaginary) {
        static CoordinateEdit of(JuliaParameters point) {
            return new CoordinateEdit(Double.toString(point.real()), Double.toString(point.imaginary()));
        }
    }

    void restore(JuliaVideoProject project) {
        undo.clear();
        redo.clear();
        dragStart = null;
        points.clear();
        points.addAll(project.points());
        motion.clear();
        motion.addAll(project.motion());
        selected = project.selected();
        edit = project.edit();
        playback = project.playback();
        boundarySlowdown = project.slowdown();
        duration = project.form().selected().duration();
        frameRate = project.form().selected().frameRate();
    }

    CoordinateEdit edit() { return edit; }

    void editCoordinates(String real, String imaginary) {
        var entered = new CoordinateEdit(real, imaginary);
        edit = entered.equals(CoordinateEdit.of(point(selected))) ? null : entered;
    }

    void revertEdit() { edit = null; }

    /** The duration in seconds shared by Preview and Export, as entered. */
    String duration() {
        return duration;
    }

    /** The target frame rate shared by Preview and Export, as entered in the export settings. */
    String frameRate() {
        return frameRate;
    }

    /** Sets the duration as edited in Path. */
    void setDuration(String text) {
        duration = Objects.requireNonNull(text);
    }

    /**
     * Sets the timing accepted in the export settings and tells the current Path editor, if any,
     * to show it.
     */
    void setTiming(String duration, String frameRate) {
        Objects.requireNonNull(duration);
        Objects.requireNonNull(frameRate);
        if (duration.equals(this.duration) && frameRate.equals(this.frameRate)) return;
        this.duration = duration;
        this.frameRate = frameRate;
        timingChanged.run();
    }

    /** Replaces the action that runs after {@link #setTiming} changes the timing. */
    void setOnTimingChanged(Runnable action) {
        timingChanged = Objects.requireNonNull(action);
    }

    List<JuliaParameters> points() {
        return List.copyOf(points);
    }

    int size() {
        return points.size();
    }

    boolean isEmpty() {
        return points.isEmpty();
    }

    JuliaParameters point(int index) {
        return points.get(index);
    }

    private State snapshot() {
        return new State(points(), motion(), selected);
    }

    /** Start before inserting a new point or just after picking an existing one. */
    void beginDrag() {
        endDrag();
        dragStart = snapshot();
    }

    void endDrag() {
        if (dragStart == null) return;
        State before = dragStart;
        dragStart = null;
        record(before);
    }

    private State beforeChange() {
        return dragStart == null ? snapshot() : dragStart;
    }

    private void record(State before) {
        if (dragStart != null || (before.selected() == selected && before.points().equals(points)
                && before.motion().equals(motion))) return;
        undo.addLast(new Change(before, snapshot()));
        if (undo.size() > HISTORY_LIMIT) undo.removeFirst();
        redo.clear();
    }

    boolean canUndo() { return dragStart == null && edit == null && !undo.isEmpty(); }
    boolean canRedo() { return dragStart == null && edit == null && !redo.isEmpty(); }

    void undo() {
        if (!canUndo()) return;
        Change change = undo.removeLast();
        redo.addLast(change);
        apply(change.before());
    }

    void redo() {
        if (!canRedo()) return;
        Change change = redo.removeLast();
        undo.addLast(change);
        apply(change.after());
    }

    private void apply(State state) {
        points.clear();
        points.addAll(state.points());
        motion.clear();
        motion.addAll(state.motion());
        selected = state.selected();
    }

    List<Segment> motion() {
        return List.copyOf(motion);
    }

    // Only the last point of a coincident run owns its outgoing segment.
    boolean hasOutgoingSegment(JuliaVideoPath path) {
        if (selected < 0 || path == null) return false;
        int segment = 0;
        for (int i = 0; i <= selected; i++) {
            if (i + 1 < size() && JuliaVideoPath.coincident(point(i), point(i + 1))) {
                if (i == selected) return false;
            } else if (i < selected) {
                segment++;
            }
        }
        return segment < path.segments();
    }

    Segment selectedMotion() {
        return selected < 0 ? Segment.DEFAULT : motion.get(selected);
    }

    void setMotion(Segment segment) {
        State before = beforeChange();
        motion.set(selected, Objects.requireNonNull(segment));
        record(before);
    }

    /** Appends a keyframe and selects it. */
    void add(JuliaParameters point) {
        insert(size(), point);
    }

    /** Commit a complete stroke as one edit, keeping the previous selection for Undo. */
    void appendRecording(JuliaDragRecording stroke) {
        var recorded = stroke.finish(JuliaVideoPath.MAX_POINTS - size());
        if (recorded.isEmpty()) return;
        State before = snapshot();
        points.addAll(recorded);
        motion.addAll(Collections.nCopies(recorded.size(), new Segment(true, JuliaVideoPath.Pace.AUTO, 0)));
        select(size() - 1);
        record(before);
    }

    void insertAfterSelected(JuliaParameters point) {
        if (selected >= 0) insert(selected + 1, point);
    }

    private void insert(int index, JuliaParameters point) {
        if (points.size() >= JuliaVideoPath.MAX_POINTS) {
            throw new IllegalStateException("A path holds at most " + JuliaVideoPath.MAX_POINTS + " points");
        }
        State before = beforeChange();
        points.add(index, Objects.requireNonNull(point));
        boolean duplicate = index > 0 && JuliaVideoPath.coincident(point(index - 1), point);
        motion.add(index, duplicate ? motion.get(index - 1) : Segment.DEFAULT);
        select(index);
        record(before);
    }

    void moveSelectedTo(int index) {
        if (selected < 0 || index < 0 || index >= size() || index == selected) return;
        State before = beforeChange();
        points.add(index, points.remove(selected));
        motion.add(index, motion.remove(selected));
        select(index);
        record(before);
    }

    void reverse() {
        State before = beforeChange();
        Collections.reverse(points);
        Collections.reverse(motion);
        if (selected >= 0) select(size() - 1 - selected);
        record(before);
    }

    void startAtSelected() {
        if (playback != JuliaVideoPath.Playback.CLOSED_PATH || selected <= 0) return;
        State before = beforeChange();
        Collections.rotate(points, -selected);
        Collections.rotate(motion, -selected);
        select(0);
        record(before);
    }

    void set(int index, JuliaParameters point) {
        State before = beforeChange();
        points.set(index, Objects.requireNonNull(point));
        if (index == selected) revertEdit();
        record(before);
    }

    /** Removes the selected keyframe, if any, and selects the nearest survivor. */
    void removeSelected() {
        if (selected < 0) return;
        State before = beforeChange();
        points.remove(selected);
        motion.remove(selected);
        revertEdit();
        select(Math.min(selected, size() - 1));
        record(before);
    }

    /** Removes every keyframe. The motion options stay for the next path. */
    void clearPoints() {
        State before = beforeChange();
        points.clear();
        motion.clear();
        select(-1);
        record(before);
    }

    int selected() {
        return selected;
    }

    void select(int index) {
        if (index < -1 || index >= points.size()) throw new IndexOutOfBoundsException(index);
        if (selected != index) revertEdit();
        selected = index;
    }

    JuliaVideoPath.Playback playback() {
        return playback;
    }

    void setPlayback(JuliaVideoPath.Playback playback) {
        this.playback = Objects.requireNonNull(playback);
    }

    boolean boundarySlowdown() {
        return boundarySlowdown;
    }

    void setBoundarySlowdown(boolean enabled) {
        boundarySlowdown = enabled;
    }

    /** The path through the keyframes, or {@code null} until two distinct points exist. */
    JuliaVideoPath path() {
        if (points.size() < 2) return null;
        // Match JuliaVideoPath: signed zeros coincide, adjacent doubles do not.
        JuliaParameters first = points.getFirst();
        if (points.stream().allMatch(p -> p.real() == first.real() && p.imaginary() == first.imaginary())) {
            return null;
        }
        return new JuliaVideoPath(points, JuliaPathInterpolation.CENTRIPETAL_CATMULL_ROM,
                playback, motion);
    }
}
