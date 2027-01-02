package com.shangin.fractal.formula;

import com.shangin.fractal.math.Viewport;

import java.util.function.Supplier;

public enum FractalPreset {

    MANDELBROT(
            "Mandelbrot",
            MandelbrotFormula::new,
            new Viewport("-0.75", "0", "2.4"),
            3.5,
            2.4,
            16.0),

    JULIA(
            "Julia",
            () -> new JuliaFormula(-0.8, 0.156),
            new Viewport("0", "0", "2.4"),
            3.0,
            2.4,
            256.0),

    MULTIBROT_CUBIC(
            "Multibrot (z³)",
            () -> new MultibrotFormula(3),
            new Viewport("0", "0", "2.4"),
            3.0,
            2.4,
            16.0),

    BURNING_SHIP(
            "Burning Ship",
            BurningShipFormula::new,
            new Viewport("-0.5", "0.5", "2.5"),
            3.5,
            2.5,
            16.0),

    TRICORN(
            "Tricorn",
            TricornFormula::new,
            new Viewport("0", "0", "2.5"),
            3.5,
            2.5,
            16.0),

    NEWTON_CUBIC_V1(
            "Newton (z³ − 1)",
            NewtonFormula::new,
            new Viewport("0", "0", "3"),
            3.0,
            3.0,
            16.0),

    BURNING_SHIP_JULIA(
            "Burning Ship Julia",
            () -> new BurningShipJuliaFormula(BurningShipJuliaFormula.DEFAULT_REAL,
                    BurningShipJuliaFormula.DEFAULT_IMAGINARY),
            new Viewport("0", "0", "2.6"),
            3.5,
            2.6,
            256.0),

    NOVA_CUBIC_V1(
            "Nova (z³ − 1)",
            () -> new NovaFormula(NovaFormula.DEFAULT_RELAXATION),
            new Viewport("-0.55", "0", "1.8"),
            2.6,
            1.8,
            16.0),

    MAGNET_I_V1(
            "Magnet Type I",
            MagnetFormula::new,
            new Viewport("1.3", "0", "4.5"),
            4.5,
            4.5,
            16.0),

    LYAPUNOV_V1(
            "Lyapunov",
            () -> new LyapunovFormula(LyapunovFormula.DEFAULT_SEQUENCE,
                    LyapunovFormula.DEFAULT_WARMUP_ITERATIONS, LyapunovFormula.DEFAULT_MEASURED_ITERATIONS),
            new Viewport("3", "3", "2"),
            2.0,
            2.0,
            16.0),

    BARNSLEY_FERN_V1(
            "Barnsley Fern",
            () -> new BarnsleyFernFormula(BarnsleyFernFormula.DEFAULT_POINTS, BarnsleyFernFormula.DEFAULT_SEED),
            new Viewport("0.24", "5", "10.6"),
            5.4,
            10.6,
            16.0),

    L_SYSTEM_V1(
            "L-system",
            () -> new LSystemFormula(LSystemFormula.DEFAULT_AXIOM, LSystemFormula.DEFAULT_RULES,
                    LSystemFormula.DEFAULT_GENERATIONS, LSystemFormula.DEFAULT_TURN_ANGLE,
                    LSystemFormula.DEFAULT_START_ANGLE),
            new Viewport("0", "0", "2.2"),
            2.2,
            2.2,
            LSystemFormula.MIN_ULPS_PER_PIXEL);

    private final String displayName;
    private final Supplier<FractalFormula> formulaSupplier;
    private final Viewport defaultViewport;
    private final double defaultWidth;
    private final double defaultHeight;
    private final double minimumUlpsPerPixel;

    FractalPreset(
            String displayName,
            Supplier<FractalFormula> formulaSupplier,
            Viewport defaultViewport,
            double defaultWidth,
            double defaultHeight,
            double minimumUlpsPerPixel
    ) {
        this.displayName = displayName;
        this.formulaSupplier = formulaSupplier;
        this.defaultViewport = defaultViewport;
        this.defaultWidth = defaultWidth;
        this.defaultHeight = defaultHeight;
        this.minimumUlpsPerPixel = minimumUlpsPerPixel;
    }

    public FractalFormula createFormula() {
        return formulaSupplier.get();
    }

    public Viewport defaultViewport() {
        return defaultViewport;
    }

    public double defaultWidth() {
        return defaultWidth;
    }

    public double defaultHeight() {
        return defaultHeight;
    }

    /** Whether the formula iterates from the pixel with an editable fixed constant. */
    public boolean usesJuliaParameters() {
        return this == JULIA || this == BURNING_SHIP_JULIA;
    }

    public boolean supportsDeepZoom() {
        return this == MANDELBROT || this == JULIA;
    }

    /** Whether the formula is a {@link PixelAreaFormula}. */
    public boolean measuresPixelArea() {
        return this == BARNSLEY_FERN_V1 || this == L_SYSTEM_V1;
    }

    /** Traps measure orbits in the complex plane; the Lyapunov orbit is a single real number, and the fern and L-systems have none. */
    public boolean supportsOrbitTraps() {
        return this != LYAPUNOV_V1 && this != BARNSLEY_FERN_V1 && this != L_SYSTEM_V1;
    }

    /** Includes the first Julia-family orbit step, whose derivative vanishes near z0 = 0. */
    public boolean hasSufficientDirectPrecision(Viewport viewport, int width, int height) {
        if (!viewport.hasSufficientPrecision(width, height, minimumUlpsPerPixel)) return false;
        double step = Math.min(viewport.realUnitsPerPixel(width, height), viewport.imaginaryUnitsPerPixel(height));
        // Magnet starts with the denominator c − 2.
        if (this == MAGNET_I_V1) return step / Math.ulp(2.0) >= minimumUlpsPerPixel;
        // Every fern point is computed with offsets up to the height of the fern.
        if (this == BARNSLEY_FERN_V1) return step / Math.ulp(BarnsleyFernFormula.MAX_Y) >= minimumUlpsPerPixel;
        // The figure fills [-1, 1], and a position in it adds up the rounding of every generation.
        if (this == L_SYSTEM_V1) return step / Math.ulp(1.0) >= minimumUlpsPerPixel;
        // Nova adds c to values near 1, so tiny coordinates need the spacing of doubles at 1.
        if (this == NOVA_CUBIC_V1) return step / Math.ulp(1.0) >= minimumUlpsPerPixel;
        if (!usesJuliaParameters()) return true;
        double nearestReal = Math.max(0.0, Math.abs(viewport.centerReal())
                - viewport.visibleWidth(width, height) * 0.5);
        double nearestImaginary = Math.max(0.0, Math.abs(viewport.centerImaginary()) - viewport.scale() * 0.5);
        double firstStepSeparation = step * Math.max(step, 2.0 * Math.hypot(nearestReal, nearestImaginary));
        double maxCoordinate = Math.max(Math.abs(viewport.minReal(width, height)),
                Math.max(Math.abs(viewport.maxReal(width, height)),
                        Math.max(Math.abs(viewport.minImaginary()), Math.abs(viewport.maxImaginary()))));
        // Orbit values include c even when initial coordinates are tiny.
        double orbitUlp = Math.ulp(Math.max(1.0, 2.0 * maxCoordinate * maxCoordinate));
        return Math.min(step, firstStepSeparation) / orbitUlp >= minimumUlpsPerPixel;
    }

    /** Precision reserve required before allowing another hardware-double zoom. */
    public double minimumUlpsPerPixel() {
        return minimumUlpsPerPixel;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
