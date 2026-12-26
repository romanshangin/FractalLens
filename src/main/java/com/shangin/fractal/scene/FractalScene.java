package com.shangin.fractal.scene;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;

import java.util.Objects;

/** Immutable mathematical and visual state of one reproducible fractal view. */
public record FractalScene(
        FractalPreset fractal,
        Viewport viewport,
        IterationSettings iterations,
        ColoringSettings coloring,
        AntialiasSettings antialiasing,
        JuliaParameters juliaParameters,
        JuliaParameters burningShipJuliaParameters,
        NovaParameters novaParameters
) {
    public FractalScene {
        Objects.requireNonNull(fractal);
        Objects.requireNonNull(viewport);
        Objects.requireNonNull(iterations);
        Objects.requireNonNull(coloring);
        Objects.requireNonNull(antialiasing);
        Objects.requireNonNull(juliaParameters);
        Objects.requireNonNull(burningShipJuliaParameters);
        Objects.requireNonNull(novaParameters);
    }

    public FractalScene(
            FractalPreset fractal,
            Viewport viewport,
            IterationSettings iterations,
            ColoringSettings coloring
    ) {
        this(fractal, viewport, iterations, coloring, new AntialiasSettings(), new JuliaParameters());
    }

    public FractalScene(
            FractalPreset fractal,
            Viewport viewport,
            IterationSettings iterations,
            ColoringSettings coloring,
            AntialiasSettings antialiasing
    ) {
        this(fractal, viewport, iterations, coloring, antialiasing, new JuliaParameters());
    }

    public FractalScene(FractalPreset fractal, Viewport viewport, IterationSettings iterations,
                        ColoringSettings coloring, AntialiasSettings antialiasing, JuliaParameters julia) {
        this(fractal, viewport, iterations, coloring, antialiasing, julia, JuliaParameters.BURNING_SHIP_DEFAULT,
                NovaParameters.DEFAULT);
    }

    /** The constant of the current fractal; each Julia-family preset keeps its own. */
    public JuliaParameters activeJuliaParameters() {
        return fractal == FractalPreset.BURNING_SHIP_JULIA ? burningShipJuliaParameters : juliaParameters;
    }

    public FractalScene withActiveJuliaParameters(JuliaParameters parameters) {
        if (fractal == FractalPreset.BURNING_SHIP_JULIA) {
            return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                    juliaParameters, parameters, novaParameters);
        }
        return withJuliaParameters(parameters);
    }

    public static FractalScene create(
            FractalPreset fractal,
            PalettePreset palette
    ) {
        return new FractalScene(
                fractal,
                fractal.defaultViewport(),
                new IterationSettings(),
                new ColoringSettings(palette),
                new AntialiasSettings(),
                new JuliaParameters()
        );
    }

    public FractalScene withViewport(Viewport viewport) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, novaParameters);
    }

    public FractalScene withFractal(
            FractalPreset fractal,
            Viewport viewport
    ) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, novaParameters);
    }

    public FractalScene withColoring(ColoringSettings coloring) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, novaParameters);
    }

    public FractalScene withAntialiasing(AntialiasSettings antialiasing) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, novaParameters);
    }

    public FractalScene withIterations(IterationSettings iterations) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, novaParameters);
    }

    public FractalScene withJuliaParameters(JuliaParameters parameters) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                parameters, burningShipJuliaParameters, novaParameters);
    }

    public FractalScene withNovaParameters(NovaParameters parameters) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, parameters);
    }
}
