package com.shangin.fractal.ui;

import javafx.scene.canvas.Canvas;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

import java.util.function.IntSupplier;

/** A non-interactive guide above the live surface, visible only during export settings. */
final class JuliaVideoFraming extends Region {
    private final IntSupplier gridWidth;
    private final IntSupplier gridHeight;
    private final Canvas guide = new Canvas();
    private double aspect;

    JuliaVideoFraming(IntSupplier gridWidth, IntSupplier gridHeight) {
        this.gridWidth = gridWidth;
        this.gridHeight = gridHeight;
        setId("julia-video-framing");
        setMouseTransparent(true);
        setVisible(false);
        setMinSize(0, 0);
        setPrefSize(0, 0);
        getChildren().add(guide);
        visibleProperty().addListener((observable, before, visible) -> {
            if (!visible) {
                guide.setWidth(0);
                guide.setHeight(0);
            }
        });
    }

    // PreciseRenderGrid spans the intervals between the first and last sample centers.
    static double spanRatio(int width, int height) {
        return (width - 1.0) / (height - 1.0);
    }

    void update(JuliaVideoExportSettings.Draft draft) {
        try {
            aspect = draft.outputAspect();
            setVisible(true);
            requestLayout();
        } catch (JuliaVideoExportSettings.InvalidInput incomplete) {
            setVisible(false);
        }
    }

    @Override protected void layoutChildren() {
        double width = getWidth();
        double height = getHeight();
        if (!isVisible() || width < 2 || height < 2) return;
        int columns = gridWidth.getAsInt();
        double live = spanRatio(columns, gridHeight.getAsInt());
        double left = Math.max(0, (width - width / columns) * (1 - aspect / live) / 2);
        guide.setWidth(width);
        guide.setHeight(height);
        var g = guide.getGraphicsContext2D();
        g.clearRect(0, 0, width, height);
        g.setFill(Color.rgb(0, 0, 0, 0.58));
        g.fillRect(0, 0, left, height);
        g.fillRect(width - left, 0, left, height);
        g.setStroke(Color.BLACK);
        g.setLineWidth(3);
        g.strokeRect(left + 0.5, 0.5, width - 1 - 2 * left, height - 1);
        g.setStroke(Color.GOLD);
        g.setLineWidth(1);
        if (aspect <= live) {
            g.strokeRect(left + 0.5, 0.5, width - 1 - 2 * left, height - 1);
        } else {
            g.strokeLine(0, 0.5, width, 0.5);
            g.strokeLine(0, height - 0.5, width, height - 0.5);
        }

        // Both rectangles share the same center and vertical span, even for a wider export.
        double h = Math.min(56, 136 / Math.max(live, aspect));
        double center = 92;
        double top = height - 118;
        g.setFill(Color.rgb(0, 0, 0, 0.82));
        g.fillRoundRect(12, top - 10, 160, 86, 12, 12);
        g.setFill(Color.GRAY);
        g.fillRect(center - live * h / 2, top, live * h, h);
        g.strokeRect(center - aspect * h / 2, top, aspect * h, h);
        g.setFill(Color.WHITE);
        g.fillText("View", 39, top + 70);
        g.setFill(Color.GOLD);
        g.fillText("Export", 102, top + 70);
    }
}
