package com.shangin.fractal.scene;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Immutable mathematical and visual state of one reproducible fractal view. Fractals without
 * orbit traps always have the trap off.
 */
public record FractalScene(
        FractalPreset fractal,
        Viewport viewport,
        IterationSettings iterations,
        ColoringSettings coloring,
        AntialiasSettings antialiasing,
        JuliaParameters juliaParameters,
        JuliaParameters burningShipJuliaParameters,
        NovaParameters novaParameters,
        LyapunovParameters lyapunovParameters,
        FernParameters fernParameters,
        LSystemParameters lSystemParameters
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
        Objects.requireNonNull(lyapunovParameters);
        Objects.requireNonNull(fernParameters);
        Objects.requireNonNull(lSystemParameters);
        if (!fractal.supportsOrbitTraps()) coloring = coloring.withoutOrbitTrap();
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
                NovaParameters.DEFAULT, LyapunovParameters.DEFAULT, FernParameters.DEFAULT,
                LSystemParameters.DEFAULT);
    }

    /** The constant of the current fractal; each Julia-family preset keeps its own. */
    public JuliaParameters activeJuliaParameters() {
        return fractal == FractalPreset.BURNING_SHIP_JULIA ? burningShipJuliaParameters : juliaParameters;
    }

    public FractalScene withActiveJuliaParameters(JuliaParameters parameters) {
        if (fractal == FractalPreset.BURNING_SHIP_JULIA) {
            return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                    juliaParameters, parameters, novaParameters, lyapunovParameters, fernParameters,
                    lSystemParameters);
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
                juliaParameters, burningShipJuliaParameters, novaParameters, lyapunovParameters, fernParameters,
                lSystemParameters);
    }

    public FractalScene withFractal(
            FractalPreset fractal,
            Viewport viewport
    ) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, novaParameters, lyapunovParameters, fernParameters,
                lSystemParameters);
    }

    public FractalScene withColoring(ColoringSettings coloring) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, novaParameters, lyapunovParameters, fernParameters,
                lSystemParameters);
    }

    public FractalScene withAntialiasing(AntialiasSettings antialiasing) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, novaParameters, lyapunovParameters, fernParameters,
                lSystemParameters);
    }

    public FractalScene withIterations(IterationSettings iterations) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, novaParameters, lyapunovParameters, fernParameters,
                lSystemParameters);
    }

    public FractalScene withJuliaParameters(JuliaParameters parameters) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                parameters, burningShipJuliaParameters, novaParameters, lyapunovParameters, fernParameters,
                lSystemParameters);
    }

    public FractalScene withNovaParameters(NovaParameters parameters) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, parameters, lyapunovParameters, fernParameters,
                lSystemParameters);
    }

    public FractalScene withLyapunovParameters(LyapunovParameters parameters) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, novaParameters, parameters, fernParameters,
                lSystemParameters);
    }

    public FractalScene withFernParameters(FernParameters parameters) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, novaParameters, lyapunovParameters, parameters,
                lSystemParameters);
    }

    public FractalScene withLSystemParameters(LSystemParameters parameters) {
        return new FractalScene(fractal, viewport, iterations, coloring, antialiasing,
                juliaParameters, burningShipJuliaParameters, novaParameters, lyapunovParameters, fernParameters,
                parameters);
    }

    /**
     * The steps per pixel at a scale. Lyapunov uses its own counts, and the fern and L-systems
     * have none, so they stay the same at every zoom.
     */
    public int maxIterations(BigDecimal defaultScale, BigDecimal currentScale) {
        return switch (fractal) {
            case LYAPUNOV_V1 -> lyapunovParameters.totalIterations();
            case BARNSLEY_FERN_V1, L_SYSTEM_V1 -> 1;
            default -> iterations.maxIterations(defaultScale, currentScale);
        };
    }
}
