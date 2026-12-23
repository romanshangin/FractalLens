package com.shangin.fractal.ui;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.scene.layout.Background;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shows one view over the whole area, or two side by side with an outline around the active
 * one. The outline overlays the outer two points of the canvas and takes no input.
 */
final class ComparisonPane extends StackPane {
    /** Whole points, so both canvases start on a physical pixel at every display scale. */
    static final int GAP = 2;

    private final List<FractalView> views = new ArrayList<>();
    private final Region activeOutline = new Region();
    private FractalView active;

    ComparisonPane(FractalView view) {
        views.add(view);
        active = view;
        activeOutline.setId("active-view-outline");
        activeOutline.setMouseTransparent(true);
        var accent = Platform.getPreferences().accentColorProperty();
        activeOutline.styleProperty().bind(Bindings.createStringBinding(() -> outlineStyle(accent.get()), accent));
        getChildren().addAll(view, activeOutline);
        update();
    }

    /** The shown views from left to right. */
    List<FractalView> views() {
        return List.copyOf(views);
    }

    FractalView active() {
        return active;
    }

    /** Width of the left or right half when {@code width} is shared by two views. */
    static double halfWidth(double width, boolean left) {
        double available = Math.max(0, width - GAP);
        double leftWidth = Math.floor(available / 2);
        return left ? leftWidth : available - leftWidth;
    }

    void addRight(FractalView view) {
        if (views.size() != 1) throw new IllegalStateException("Two views are already shown");
        views.add(view);
        getChildren().add(1, view);
        update();
    }

    /** Removes one of two views; the other one takes the whole area and becomes active. */
    void remove(FractalView view) {
        if (views.size() != 2 || !views.remove(view)) throw new IllegalStateException("View cannot be removed");
        getChildren().remove(view);
        active = views.getFirst();
        update();
    }

    void setActive(FractalView view) {
        if (!views.contains(view)) throw new IllegalArgumentException("View is not shown");
        active = view;
        update();
    }

    private void update() {
        boolean comparing = views.size() == 2;
        activeOutline.setVisible(comparing);
        // The scene fill behind the gap is white.
        setBackground(comparing ? Background.fill(Color.BLACK) : null);
        views.getFirst().setAccessibleText(comparing ? "Left fractal canvas" : "Fractal canvas");
        if (comparing) views.getLast().setAccessibleText("Right fractal canvas");
        requestLayout();
    }

    @Override
    protected void layoutChildren() {
        double width = getWidth();
        double height = getHeight();
        if (views.size() == 1) {
            views.getFirst().resizeRelocate(0, 0, width, height);
            return;
        }
        double left = halfWidth(width, true);
        views.getFirst().resizeRelocate(0, 0, left, height);
        views.getLast().resizeRelocate(left + GAP, 0, halfWidth(width, false), height);
        activeOutline.resizeRelocate(active.getLayoutX(), 0, active.getWidth(), height);
    }

    private static String outlineStyle(Color accent) {
        return String.format(Locale.ROOT, "-fx-border-color: rgb(%d,%d,%d); -fx-border-width: 2;",
                Math.round(accent.getRed() * 255), Math.round(accent.getGreen() * 255),
                Math.round(accent.getBlue() * 255));
    }
}
