package com.shangin.fractal.ui;

import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideoPath;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The Julia video path a main window keeps for its session, independently of the parameter
 * map: the ordered keyframes, the selected keyframe, the motion options and the text of Path's
 * preview duration, kept as entered so an invalid entry stays correctable. Closing and
 * reopening the map, switching away from Julia and back, or recovering from a render failure
 * therefore keeps the draft. Export settings, including the export's own duration, belong to the
 * window's {@link JuliaVideoExportWindow}, which outlives the map in the same way. Exports copy the path
 * into an immutable {@link JuliaVideoPath}, so later edits never reach a running export.
 * FX thread only.
 */
final class JuliaVideoPathDraft {
    private final List<JuliaParameters> points = new ArrayList<>();
    private int selected = -1;
    private CoordinateEdit edit;
    private boolean boundarySlowdown;
    private String previewDuration = DEFAULT_PREVIEW_DURATION;

    /** Unapplied text belongs to the selected point and survives recreating the panel. */
    record CoordinateEdit(String real, String imaginary) {
        static CoordinateEdit of(JuliaParameters point) {
            return new CoordinateEdit(Double.toString(point.real()), Double.toString(point.imaginary()));
        }
    }

    CoordinateEdit edit() { return edit; }

    void editCoordinates(String real, String imaginary) {
        var entered = new CoordinateEdit(real, imaginary);
        edit = entered.equals(CoordinateEdit.of(point(selected))) ? null : entered;
    }

    void revertEdit() { edit = null; }

    /** Path's preview duration in seconds until the user edits it. */
    static final String DEFAULT_PREVIEW_DURATION = "5";

    String previewDuration() {
        return previewDuration;
    }

    void setPreviewDuration(String text) {
        previewDuration = Objects.requireNonNull(text);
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

    /** Appends a keyframe and selects it. */
    void add(JuliaParameters point) {
        if (points.size() >= JuliaVideoPath.MAX_POINTS) {
            throw new IllegalStateException("A path holds at most " + JuliaVideoPath.MAX_POINTS + " points");
        }
        points.add(Objects.requireNonNull(point));
        select(points.size() - 1);
    }

    void set(int index, JuliaParameters point) {
        points.set(index, Objects.requireNonNull(point));
        if (index == selected) revertEdit();
    }

    /** Removes the selected keyframe, if any, and clears the selection. */
    void removeSelected() {
        if (selected < 0) return;
        points.remove(selected);
        select(-1);
    }

    /** Removes every keyframe. The motion options stay for the next path. */
    void clearPoints() {
        points.clear();
        select(-1);
    }

    int selected() {
        return selected;
    }

    void select(int index) {
        if (index < -1 || index >= points.size()) throw new IndexOutOfBoundsException(index);
        if (selected != index) revertEdit();
        selected = index;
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
        return new JuliaVideoPath(points);
    }
}
