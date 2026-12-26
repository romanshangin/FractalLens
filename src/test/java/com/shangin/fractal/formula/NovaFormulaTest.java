package com.shangin.fractal.formula;

import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.FractalSceneJson;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.NovaParameters;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class NovaFormulaTest {
    private final NovaFormula formula = new NovaFormula(1);

    @Test
    void convergedOrbitsEndAtAFixedPointOfTheMap() {
        for (double[] c : new double[][]{{0.5, 0}, {-1.5, 0.4}, {0.2, -0.7}, {3, 2}, {-0.35, 0.6}}) {
            for (double relaxation : new double[]{0.5, 1, 1.5}) {
                var sample = new NovaFormula(relaxation).calculate(c[0], c[1], 2000);
                assertTrue(sample.escaped(), c[0] + " " + c[1] + " R=" + relaxation);
                // A fixed point satisfies R(z³ − 1) = 3cz². Expand it without the formula's reciprocal.
                double x = sample.zr();
                double y = sample.zi();
                double squareReal = x * x - y * y;
                double squareImaginary = 2 * x * y;
                double residualReal = relaxation * (squareReal * x - squareImaginary * y - 1)
                        - 3 * (c[0] * squareReal - c[1] * squareImaginary);
                double residualImaginary = relaxation * (squareReal * y + squareImaginary * x)
                        - 3 * (c[0] * squareImaginary + c[1] * squareReal);
                assertEquals(0, Math.hypot(residualReal, residualImaginary), 1e-5 * (1 + x * x + y * y));
            }
        }
    }

    @Test
    void attractingCyclesStayUnresolvedAndThePoleStopsTheOrbit() {
        var cycle = formula.calculate(-0.442, 0, 5000);
        assertFalse(cycle.escaped());
        assertEquals(5000, cycle.iterations());
        assertEquals(5000, cycle.smoothIterations());
        // The first step maps 1 to 1 + c = 0, where the map has a pole.
        var pole = formula.calculate(-1, 0, 100);
        assertFalse(pole.escaped());
        assertEquals(1, pole.iterations());
        for (double c : new double[]{1e-160, 1e10, 1e200, -1e300}) {
            var sample = formula.calculate(c, c, 100);
            assertTrue(Double.isFinite(sample.smoothIterations()), "c = " + c);
            assertFalse(Double.isNaN(sample.zr()), "c = " + c);
        }
    }

    @Test
    void shortFirstStepNextToARepellingFixedPointIsNotConvergence() {
        // For R = 2.5 the multiplier at z = 1 is −1.5, so the orbit leaves although |c| is below the tolerance.
        var sample = new NovaFormula(2.5).calculate(1e-9, 0, 20);
        assertFalse(sample.escaped());
        assertTrue(formula.calculate(1e-9, 0, 20).escaped());
    }

    @Test
    void passingNextToThePoleKeepsTheParameter() {
        // At R = 3 the map is 1/z² + c. The orbit reaches 1e19 at step 4 and must return to c.
        // An 80-digit calculation settles after 49 steps.
        var sample = new NovaFormula(3).calculate(-1.9155402626, 0, 300);
        assertTrue(sample.escaped());
        assertEquals(49, sample.iterations());
    }

    @Test
    void repellingFixedPointStaysUnresolvedAtTheSmallestRenderableOffsets() {
        // For R = 2.01 every step is 1.01 times the one before, far below the rounding of values near 1.
        var slowlyRepelling = new NovaFormula(2.01);
        for (double c : new double[]{3.6e-15, -3.6e-15, 2.7e-15, 1e-14, 1e-12, 1e-10,
                1e-32, 1e-150, -1e-160, 1e-162, 1e-200, 1e-300, -1e-300, 1e-307}) {
            assertFalse(slowlyRepelling.calculate(c, 0, 300).escaped(), "c = " + c);
            assertFalse(slowlyRepelling.calculate(0, c, 300).escaped(), "c = " + c + "i");
            assertTrue(new NovaFormula(1.99).calculate(c, 0, 300).escaped(), "c = " + c);
        }
    }

    @Test
    void smoothValueIsContinuousAcrossStepBands() {
        double previous = Double.NaN;
        int previousSteps = 0;
        int bands = 0;
        for (double c = 0.3; c < 1.5; c += 1e-5) {
            var sample = formula.calculate(c, 0.2, 500);
            assertTrue(sample.escaped());
            double value = sample.smoothIterations();
            assertTrue(value >= sample.iterations() - 1 && value <= sample.iterations());
            if (!Double.isNaN(previous)) assertEquals(previous, value, 0.01, "c = " + c);
            if (previousSteps != 0 && previousSteps != sample.iterations()) bands++;
            previous = value;
            previousSteps = sample.iterations();
        }
        assertTrue(bands >= 2, "Bands: " + bands);
    }

    @Test
    void conjugateParametersShareTheirSamples() {
        assertTrue(formula.hasConjugateSymmetry());
        for (var trap : OrbitTrap.values()) {
            for (int i = 0; i < 400; i++) {
                double real = -1.5 + (i % 20) * 0.093;
                double imaginary = 0.013 + (i / 20) * 0.041;
                var upper = formula.calculate(real, imaginary, 200, trap);
                var lower = formula.calculate(real, -imaginary, 200, trap);
                assertEquals(upper.iterations(), lower.iterations());
                assertEquals(upper.escaped(), lower.escaped());
                assertEquals(upper.smoothIterations(), lower.smoothIterations());
                assertEquals(upper.orbitTrapDistance(), lower.orbitTrapDistance());
            }
        }
    }

    @Test
    void trapsMeasureIteratedPointsOnly() {
        // z0 = 1 lies on the unit circle. After one step the orbit is at 1 + c.
        assertEquals(0.5, formula.calculate(0.5, 0, 1, OrbitTrap.UNIT_CIRCLE).orbitTrapDistance(), 1e-15);
        assertTrue(Double.isNaN(formula.calculate(0.5, 0, 1).orbitTrapDistance()));
    }

    @ParameterizedTest
    @ValueSource(doubles = {0, 0.0999, 3.0001, -1, Double.NaN, Double.POSITIVE_INFINITY})
    void rejectsRelaxationOutsideTheSupportedRange(double relaxation) {
        assertThrows(IllegalArgumentException.class, () -> new NovaFormula(relaxation));
        assertThrows(IllegalArgumentException.class, () -> new NovaParameters(relaxation));
    }

    @Test
    void rejectsInvalidCoordinatesAndLimits() {
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(Double.NaN, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(0, Double.POSITIVE_INFINITY, 1));
        assertThrows(IllegalArgumentException.class, () -> formula.calculate(0, 0, 0));
    }

    @Test
    void sceneKeepsItsRelaxationAcrossFractalsAndJson() {
        var initial = FractalScene.create(FractalPreset.NOVA_CUBIC_V1, PalettePreset.ICE);
        var edited = initial.withNovaParameters(new NovaParameters(1.25));
        assertEquals(new JuliaParameters(), edited.juliaParameters());
        String json = FractalSceneJson.write(edited);
        assertEquals(edited, FractalSceneJson.read(json));
        assertThrows(IllegalArgumentException.class,
                () -> FractalSceneJson.read(json.replace("novaParameters", "other")));
        assertThrows(IllegalArgumentException.class, () -> FractalSceneJson.read(json.replace("1.25", "3.5")));

        var other = edited.withFractal(FractalPreset.MANDELBROT, FractalPreset.MANDELBROT.defaultViewport());
        assertEquals(other, FractalSceneJson.read(FractalSceneJson.write(other)));
        var plain = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE);
        assertFalse(FractalSceneJson.write(plain).contains("nova"));
        assertEquals(NovaParameters.DEFAULT, FractalSceneJson.read(FractalSceneJson.write(plain)).novaParameters());
    }
}
