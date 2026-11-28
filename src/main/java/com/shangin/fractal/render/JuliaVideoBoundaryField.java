package com.shangin.fractal.render;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.IterationSettings;
import com.shangin.fractal.scene.JuliaVideoTiming.BoundaryFieldSettings;
import com.shangin.fractal.scene.JuliaVideoTimeline;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * The Mandelbrot boundary field of a Julia parameter video job, computed from the settings the
 * job records rather than taken from the explorer's thumbnail, so repeated exports time their
 * frames identically.
 */
public final class JuliaVideoBoundaryField implements JuliaVideoTimeline.BoundaryField {
    private final BoundaryFieldSettings settings;
    private final MandelbrotBoundaryDistance distance;

    private JuliaVideoBoundaryField(BoundaryFieldSettings settings, MandelbrotBoundaryDistance distance) {
        this.settings = settings;
        this.distance = distance;
    }

    /**
     * Renders the Mandelbrot home view at the settings' size and iteration count, which also
     * bound the exterior distance estimate. Blocks the calling thread; never call it on the
     * JavaFX Application Thread.
     *
     * @return the field, or {@code null} when {@code cancelled} reported cancellation first
     */
    public static JuliaVideoBoundaryField compute(BoundaryFieldSettings settings, BooleanSupplier cancelled)
            throws InterruptedException {
        Objects.requireNonNull(settings, "Settings must not be null");
        Objects.requireNonNull(cancelled, "Cancellation must not be null");
        FractalScene map = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE)
                .withIterations(new IterationSettings(settings.iterations(), 0));
        SamplePlane samples;
        try (var renderer = new ScenePreviewRenderer()) {
            samples = renderer.renderSamples(map, settings.width(), settings.height(), cancelled);
        }
        if (samples == null) return null;
        return of(settings, samples, cancelled);
    }

    /** Builds the distance field from the completed map {@code samples}, or {@code null} once cancelled. */
    static JuliaVideoBoundaryField of(BoundaryFieldSettings settings, SamplePlane samples, BooleanSupplier cancelled) {
        // The map render may finish just after a cancellation request; the distance pass is long too.
        if (cancelled.getAsBoolean()) return null;
        RenderGrid grid = RenderGrid.from(FractalPreset.MANDELBROT.defaultViewport(), settings.width(), settings.height());
        MandelbrotBoundaryDistance distance = MandelbrotBoundaryDistance.of(
                samples, grid, settings.range(), settings.iterations(), cancelled);
        if (distance == null || cancelled.getAsBoolean()) return null;
        return new JuliaVideoBoundaryField(settings, distance);
    }

    @Override
    public BoundaryFieldSettings settings() {
        return settings;
    }

    @Override
    public double pixels(double real, double imaginary) {
        return distance.pixels(real, imaginary);
    }
}
