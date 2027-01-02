package com.shangin.fractal.render;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.formula.BurningShipJuliaFormula;
import com.shangin.fractal.formula.JuliaFormula;
import com.shangin.fractal.formula.FractalFormula;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.formula.PixelAreaFormula;
import com.shangin.fractal.formula.NewtonFormula;
import com.shangin.fractal.formula.NovaFormula;
import com.shangin.fractal.scene.FernParameters;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.LSystemParameters;
import com.shangin.fractal.scene.LyapunovParameters;

import java.util.HashMap;
import java.util.Objects;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Backend-neutral identity and immutable parameters of a fractal formula.
 * The factory is consumed by the direct-double backend; other backends can
 * select their own implementation from {@link #id()} and {@link #preset()}.
 */
public final class FormulaDefinition {

    private final String id;
    private final FractalPreset preset;
    private final OrbitTrap orbitTrap;
    private final Map<String, Double> parameters;
    private final Supplier<FractalFormula> factory;
    private final Object equalityKey;

    private FormulaDefinition(
            String id,
            FractalPreset preset,
            OrbitTrap orbitTrap,
            Map<String, Double> parameters,
            Supplier<FractalFormula> factory,
            Object equalityKey
    ) {
        this.id = Objects.requireNonNull(id);
        this.preset = preset;
        this.orbitTrap = Objects.requireNonNull(orbitTrap);
        this.parameters = Map.copyOf(parameters);
        this.factory = Objects.requireNonNull(factory);
        this.equalityKey = Objects.requireNonNull(equalityKey);
    }

    public static FormulaDefinition forPreset(
            FractalPreset preset,
            OrbitTrap orbitTrap
    ) {
        Objects.requireNonNull(preset);
        Map<String, Double> parameters = switch (preset) {
            case JULIA -> Map.of("cReal", -0.8, "cImaginary", 0.156);
            case BURNING_SHIP_JULIA -> Map.of("cReal", BurningShipJuliaFormula.DEFAULT_REAL,
                    "cImaginary", BurningShipJuliaFormula.DEFAULT_IMAGINARY);
            case MULTIBROT_CUBIC -> Map.of("power", 3.0);
            case NEWTON_CUBIC_V1 -> switch (orbitTrap) {
                case CROSS, UNIT_CIRCLE -> Map.of("trapRootRadius", NewtonFormula.TRAP_ROOT_RADIUS);
                case NONE, POINT -> Map.of();
            };
            case NOVA_CUBIC_V1 -> Map.of("relaxation", NovaFormula.DEFAULT_RELAXATION);
            case LYAPUNOV_V1 -> lyapunovKey(LyapunovParameters.DEFAULT);
            case BARNSLEY_FERN_V1 -> fernKey(FernParameters.DEFAULT);
            case L_SYSTEM_V1 -> lSystemKey(LSystemParameters.DEFAULT);
            default -> Map.of();
        };
        return new FormulaDefinition(
                preset.name(), preset, orbitTrap, parameters,
                preset::createFormula, preset);
    }

    public static FormulaDefinition forScene(FractalScene scene) {
        Objects.requireNonNull(scene);
        if (scene.fractal() == FractalPreset.NOVA_CUBIC_V1) {
            double relaxation = scene.novaParameters().relaxation();
            return new FormulaDefinition(
                    scene.fractal().name(), scene.fractal(), scene.coloring().orbitTrap(),
                    Map.of("relaxation", relaxation), () -> new NovaFormula(relaxation), scene.fractal());
        }
        if (scene.fractal() == FractalPreset.LYAPUNOV_V1) {
            return new FormulaDefinition(
                    scene.fractal().name(), scene.fractal(), scene.coloring().orbitTrap(),
                    lyapunovKey(scene.lyapunovParameters()), scene.lyapunovParameters()::createFormula,
                    scene.fractal());
        }
        if (scene.fractal() == FractalPreset.BARNSLEY_FERN_V1) {
            return new FormulaDefinition(
                    scene.fractal().name(), scene.fractal(), scene.coloring().orbitTrap(),
                    fernKey(scene.fernParameters()), scene.fernParameters()::createFormula,
                    scene.fractal());
        }
        if (scene.fractal() == FractalPreset.L_SYSTEM_V1) {
            return new FormulaDefinition(
                    scene.fractal().name(), scene.fractal(), scene.coloring().orbitTrap(),
                    lSystemKey(scene.lSystemParameters()), once(scene.lSystemParameters()::createFormula),
                    scene.fractal());
        }
        if (!scene.fractal().usesJuliaParameters()) {
            return forPreset(scene.fractal(), scene.coloring().orbitTrap());
        }
        double real = scene.activeJuliaParameters().real();
        double imaginary = scene.activeJuliaParameters().imaginary();
        return new FormulaDefinition(
                scene.fractal().name(), scene.fractal(), scene.coloring().orbitTrap(),
                Map.of("cReal", real, "cImaginary", imaginary),
                () -> scene.fractal() == FractalPreset.BURNING_SHIP_JULIA
                        ? new BurningShipJuliaFormula(real, imaginary) : new JuliaFormula(real, imaginary),
                scene.fractal());
    }

    /** Every antialiasing tile asks for a calculator; an L-system builds its figure for the first only. */
    private static Supplier<FractalFormula> once(Supplier<FractalFormula> factory) {
        return new Supplier<>() {
            private FractalFormula formula;

            @Override
            public synchronized FractalFormula get() {
                if (formula == null) formula = factory.get();
                return formula;
            }
        };
    }

    /**
     * The sequence is a number whose binary digits after the leading one are its symbols, with
     * B as one. At most 33 digits, so distinct sequences stay distinct as doubles.
     */
    private static Map<String, Double> lyapunovKey(LyapunovParameters parameters) {
        long sequence = Long.parseLong("1" + parameters.sequence().replace('A', '0').replace('B', '1'), 2);
        return Map.of("sequence", (double) sequence,
                "warmupIterations", (double) parameters.warmupIterations(),
                "measuredIterations", (double) parameters.measuredIterations());
    }

    private static Map<String, Double> fernKey(FernParameters parameters) {
        return Map.of("points", (double) parameters.points(), "seed", (double) parameters.seed());
    }

    /**
     * The texts as whole numbers of six characters each, which a double holds exactly. A line
     * break separates the axiom from the rules, so different texts always have different numbers.
     */
    private static Map<String, Double> lSystemKey(LSystemParameters parameters) {
        Map<String, Double> key = new HashMap<>();
        key.put("generations", (double) parameters.generations());
        key.put("turnAngle", parameters.turnAngle());
        key.put("startAngle", parameters.startAngle());
        String text = parameters.axiom() + "\n" + parameters.rules();
        for (int start = 0; start < text.length(); start += 6) {
            long number = 0;
            for (int i = start; i < Math.min(start + 6, text.length()); i++) number = number << 8 | text.charAt(i);
            key.put("text" + start / 6, (double) number);
        }
        return key;
    }

    /** Compatibility factory for tests and extension formulas outside presets. */
    public static FormulaDefinition custom(
            FractalFormula formula,
            OrbitTrap orbitTrap
    ) {
        Objects.requireNonNull(formula);
        return new FormulaDefinition(
                formula.getClass().getName(), null, orbitTrap, Map.of(),
                () -> formula, formula);
    }

    public String id() {
        return id;
    }

    public FractalPreset preset() {
        return preset;
    }

    public OrbitTrap orbitTrap() {
        return orbitTrap;
    }

    public Map<String, Double> parameters() {
        return parameters;
    }

    /** Whether samples depend on the edges of a pixel instead of its center. */
    boolean measuresPixelArea() {
        // Planned for every pan on the UI thread, so a preset answers without building its formula.
        return preset == null ? factory.get() instanceof PixelAreaFormula : preset.measuresPixelArea();
    }

    public FractalCalculator createDirectCalculator() {
        return new FractalCalculator(factory.get(), orbitTrap, this);
    }

    /**
     * Whether both draw the same set: the same fractal with the same constants. The orbit
     * trap, including the constants that only shape it, colors that set without changing it.
     */
    public boolean drawsSameSetAs(FormulaDefinition other) {
        return id.equals(other.id)
                && equalityKey == other.equalityKey
                && (preset == FractalPreset.NEWTON_CUBIC_V1 || parameters.equals(other.parameters));
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof FormulaDefinition definition)) {
            return false;
        }
        return id.equals(definition.id)
                && orbitTrap == definition.orbitTrap
                && parameters.equals(definition.parameters)
                && equalityKey == definition.equalityKey;
    }

    @Override
    public int hashCode() {
        return 31 * (31 * (31 * id.hashCode() + orbitTrap.hashCode())
                + parameters.hashCode()) + System.identityHashCode(equalityKey);
    }
}
