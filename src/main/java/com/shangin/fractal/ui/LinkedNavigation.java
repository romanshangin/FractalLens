package com.shangin.fractal.ui;

import com.shangin.fractal.math.Viewport;

import java.util.Objects;
import java.util.Optional;

/**
 * Keeps the two compared views at the same place while linking is on. The view that the user
 * navigates reports its moves here; the other one follows and never reports back, so a move
 * cannot return to its source. Only viewports are transferred. Used on the FX thread.
 */
final class LinkedNavigation {
    /** What a settled move does to the history of the view that follows it. */
    enum Step {
        /** A gesture still runs: render, but record nothing yet. */
        GESTURE,
        /** Navigation, or a change that did not move the view: at most one new step. */
        NAVIGATION,
        /** Another fractal or scene, which ends linking if the other view cannot follow. */
        REPLACEMENT,
        UNDO,
        REDO,
        /** A resize, which is not a step: the current one is corrected. */
        RESIZE
    }

    private final ComparisonPane comparison;
    private final Runnable onEnded;
    private final Runnable onRefused;
    private boolean linked;

    /**
     * {@code onEnded} runs whenever linking turns off; {@code onRefused} when an explicit
     * destination, unlike a gesture at its limit, needs an explanation.
     */
    LinkedNavigation(ComparisonPane comparison, Runnable onEnded, Runnable onRefused) {
        this.comparison = Objects.requireNonNull(comparison);
        this.onEnded = Objects.requireNonNull(onEnded);
        this.onRefused = Objects.requireNonNull(onRefused);
    }

    boolean isLinked() {
        return linked;
    }

    /** Moves the inactive view to the active one, or changes nothing and returns false. */
    boolean link() {
        if (linked) return true;
        FractalView source = comparison.active();
        FractalView target = other(source);
        if (target == null) return false;
        Optional<Viewport> destination = target.linkedDestinationFrom(source, source.sceneSnapshot().viewport());
        if (destination.isEmpty()) return false;
        source.settleNavigation();
        target.settleNavigation();
        linked = true;
        settled(source, false, Step.NAVIGATION);
        return linked;
    }

    /** Completes the current move in both views, then lets them navigate independently. */
    void unlink() {
        settle();
        end();
    }

    /** Completes an unfinished gesture of the active view before another view takes over. */
    void settle() {
        if (linked) comparison.active().settleNavigation();
    }

    /**
     * Checks a move before either view or history changes. Only the active view navigates:
     * scroll momentum left in the other one must not pull the active view away.
     */
    boolean accepts(FractalView source, Viewport proposal) {
        FractalView target = linked ? other(source) : null;
        return target == null
                || source == comparison.active() && target.linkedDestinationFrom(source, proposal).isPresent();
    }

    void refused() {
        onRefused.run();
    }

    /** Shows an accepted move in the other view while the gesture continues. */
    void moving(FractalView source) {
        FractalView target = linked ? other(source) : null;
        if (target == null || source != comparison.active()) return;
        target.linkedDestinationFrom(source, source.sceneSnapshot().viewport()).ifPresent(target::previewLinkedMove);
    }

    /** Keeps both histories in step when the source records an unfinished gesture as its own step. */
    void replacing(FractalView source) {
        FractalView target = linked ? other(source) : null;
        if (target != null && source == comparison.active()) target.recordLinkedMove();
    }

    /** Renders and records the source's current viewport in the other view, or ends linking. */
    void settled(FractalView source, boolean preserveIterationLimit, Step step) {
        FractalView target = linked ? other(source) : null;
        if (target == null) return;
        if (source != comparison.active() && (step == Step.GESTURE || step == Step.NAVIGATION)) return;
        target.linkedDestinationFrom(source, source.sceneSnapshot().viewport()).ifPresentOrElse(
                destination -> target.followLinkedMove(destination, preserveIterationLimit, step), this::end);
    }

    /** Realigns the views once both have their new size: each fits its own home view to it. */
    void resized() {
        FractalView source = comparison.active();
        FractalView target = linked ? other(source) : null;
        if (target == null || source.isResizePending() || target.isResizePending()) return;
        settled(source, !source.showsDefaultView(), Step.RESIZE);
    }

    private void end() {
        if (!linked) return;
        linked = false;
        comparison.views().forEach(FractalView::finishLinkedMove);
        onEnded.run();
    }

    private FractalView other(FractalView view) {
        var views = comparison.views();
        if (views.size() != 2 || !views.contains(view)) return null;
        return views.getFirst() == view ? views.getLast() : views.getFirst();
    }
}
