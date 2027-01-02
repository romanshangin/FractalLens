package com.shangin.fractal.scene;

import com.shangin.fractal.coloring.ColorStop;
import com.shangin.fractal.coloring.OrbitTrap;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FractalSceneJsonTest {

    @Test
    void repeatedSaveAndRestoreOfANavigatedSceneKeepsItsPrecision() {
        Viewport viewport = new Viewport("-0.743643887037151", "0.13182590420533", "3");
        for (int n = 0; n < 150; n++) viewport = viewport.zoomAt(421, 271, 1000, 700, 0.8);
        FractalScene scene = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE).withViewport(viewport);
        int precision = scene.viewport().mathContext().getPrecision();
        for (int cycle = 0; cycle < 10; cycle++) {
            FractalScene restored = FractalSceneJson.read(FractalSceneJson.write(scene));
            assertEquals(scene.viewport(), restored.viewport());
            scene = restored.withViewport(restored.viewport().zoomAt(500, 350, 1000, 700, 1.0));
        }
        assertEquals(precision, scene.viewport().mathContext().getPrecision());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(PalettePreset.class)
    void roundTripsEveryPalettePresetAndItsStops(PalettePreset preset) {
        FractalScene scene = FractalScene.create(FractalPreset.MANDELBROT, preset);
        assertEquals(scene, FractalSceneJson.read(FractalSceneJson.write(scene)));
    }

    @Test
    void roundTripsEverySceneSettingWithoutLosingDecimalCoordinates() {
        String real = "-0.743643887037151000000000000000000000000000000000000000000001";
        String imaginary = "0.131825904205330000000000000000000000000000000000000000000007";
        String scale = "1.2E-75";
        FractalScene scene = new FractalScene(
                FractalPreset.JULIA,
                new Viewport(real, imaginary, scale),
                new IterationSettings(725, 83),
                new ColoringSettings(
                        PalettePreset.PLASMA,
                        List.of(new ColorStop(0.0, 0xFF010203),
                                new ColorStop(0.375, 0x80112233),
                                new ColorStop(1.0, 0xFFFFFFFF)),
                        19.25,
                        -0.125,
                        true,
                        OrbitTrap.UNIT_CIRCLE,
                        0xFF203040),
                new AntialiasSettings(InteractiveRenderMode.FAST),
                new JuliaParameters(0.285, 0.01));

        String json = FractalSceneJson.write(scene);
        FractalScene restored = FractalSceneJson.read(json);

        assertEquals(scene, restored);
        assertTrue(json.contains("\"centerReal\": \"" + real + "\""));
        assertTrue(json.contains("\"centerImaginary\": \"" + imaginary + "\""));
        assertTrue(json.contains("\"scale\": \"" + scale + "\""));
        assertTrue(json.contains("\"juliaParameters\": {\"real\": 0.285, \"imaginary\": 0.01}"));
        assertTrue(json.contains("\"interiorColor\": \"#FF203040\""));
        assertTrue(json.contains("\"samplingPattern\": \"REGULAR\""),
                "Earlier version 2 readers require the sampling pattern field");
    }

    @Test
    void scenesWithoutInteriorColorKeepTheBlackInteriorAndInvalidColorsAreRejected() {
        FractalScene scene = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE);
        String json = FractalSceneJson.write(scene.withColoring(scene.coloring().withInteriorColor(0xFF00FF00)));
        String withoutInterior = json.replaceAll(",\\s*\"interiorColor\": \"#[0-9A-F]{8}\"", "");
        assertFalse(withoutInterior.contains("interiorColor"));

        assertEquals(scene, FractalSceneJson.read(withoutInterior));
        assertEquals(0xFF000000, FractalSceneJson.read(withoutInterior).coloring().interiorColor());
        assertEquals(0xFF00FF00, FractalSceneJson.read(json).coloring().interiorColor());
        assertThrows(IllegalArgumentException.class,
                () -> FractalSceneJson.read(json.replace("#FF00FF00", "#8000FF00")));
        assertThrows(IllegalArgumentException.class,
                () -> FractalSceneJson.read(json.replace("\"#FF00FF00\"", "\"green\"")));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(InteractiveRenderMode.class)
    void roundTripsEveryStandardZoomModeByStableName(InteractiveRenderMode mode) {
        FractalScene scene = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE)
                .withAntialiasing(new AntialiasSettings(mode));
        String json = FractalSceneJson.write(scene);

        assertTrue(json.contains("\"schemaVersion\": 2"));
        assertTrue(json.contains("\"renderMode\": \"" + mode.name() + "\""));
        assertEquals(scene, FractalSceneJson.read(json));
    }

    @Test
    void keepsEarlierRenderModeIdentifiersAndDefault() {
        // Scenes written before Base only existed must keep their presentation.
        assertEquals(InteractiveRenderMode.REFINED, new AntialiasSettings().renderMode());
        String fast = FractalSceneJson.write(FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE)
                .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.FAST)));
        assertTrue(fast.contains("\"renderMode\": \"FAST\""));
        assertEquals(InteractiveRenderMode.REFINED, FractalSceneJson.read(fast.replace(
                "\"renderMode\": \"FAST\"", "\"renderMode\": \"REFINED\"")).antialiasing().renderMode());
        assertThrows(IllegalArgumentException.class, () -> FractalSceneJson.read(fast.replace(
                "\"renderMode\": \"FAST\"", "\"renderMode\": \"Base only\"")));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(InteractiveRenderMode.class)
    void roundTripsEveryDeepZoomModeIndependentlyOfTheStandardMode(InteractiveRenderMode mode) {
        FractalScene scene = FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE)
                .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.FAST, mode));
        String json = FractalSceneJson.write(scene);

        assertTrue(json.contains("\"renderMode\": \"FAST\""));
        assertTrue(json.contains("\"deepZoomRenderMode\": \"" + mode.name() + "\""));
        assertEquals(scene, FractalSceneJson.read(json));
    }

    @Test
    void scenesWithoutDeepZoomModeKeepDeepZoomAntialiasingOff() {
        String json = FractalSceneJson.write(FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE)
                .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.FAST, InteractiveRenderMode.REFINED)));
        String older = json.replace(",\n    \"deepZoomRenderMode\": \"REFINED\"", "");
        assertFalse(older.contains("deepZoomRenderMode"), "The fixture must remove the field");

        AntialiasSettings restored = FractalSceneJson.read(older).antialiasing();
        assertEquals(InteractiveRenderMode.FAST, restored.renderMode());
        assertEquals(InteractiveRenderMode.BASE_ONLY, restored.deepZoomRenderMode());
        assertEquals(InteractiveRenderMode.BASE_ONLY, new AntialiasSettings().deepZoomRenderMode());
        assertThrows(IllegalArgumentException.class, () -> FractalSceneJson.read(json.replace(
                "\"deepZoomRenderMode\": \"REFINED\"", "\"deepZoomRenderMode\": \"Antialiased display\"")));
        assertThrows(IllegalArgumentException.class, () -> FractalSceneJson.read(json.replace(
                "\"deepZoomRenderMode\": \"REFINED\"", "\"deepZoomRenderMode\": true")));
    }

    @Test
    void readsLegacySamplingPatternsAndRejectsUnknownOnes() {
        String regular = FractalSceneJson.write(FractalScene.create(FractalPreset.MANDELBROT, PalettePreset.ICE)
                .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.FAST)));
        String samplingField = "\"samplingPattern\": \"REGULAR\",\n";
        assertTrue(regular.contains(samplingField));
        FractalScene expected = FractalSceneJson.read(regular);

        assertEquals(expected, FractalSceneJson.read(regular.replace(
                samplingField, "\"samplingPattern\": \"DETERMINISTIC_JITTER\",\n")));
        assertEquals(expected, FractalSceneJson.read(regular.replace(samplingField, "")));
        assertThrows(IllegalArgumentException.class, () -> FractalSceneJson.read(regular.replace(
                samplingField, "\"samplingPattern\": \"STOCHASTIC\",\n")));
        assertThrows(IllegalArgumentException.class, () -> FractalSceneJson.read(regular.replace(
                samplingField, "\"samplingPattern\": 1,\n")));
    }

    @Test
    void readsOlderVersionTwoWithoutJuliaParametersUsingDefaults() {
        String versionTwo = """
                {
                  "schemaVersion": 2,
                  "fractal": "JULIA",
                  "viewport": {
                    "centerReal": "0",
                    "centerImaginary": "0",
                    "scale": "4"
                  },
                  "iterations": {
                    "baseIterations": 410,
                    "iterationsPerZoomLevel": 60
                  },
                  "coloring": {
                    "palette": "GRAYSCALE",
                    "paletteStops": [
                      {"position": 0.0, "color": "#FF000000"},
                      {"position": 1.0, "color": "#FFFFFFFF"}
                    ],
                    "colorScale": 12.5,
                    "offset": 0.25,
                    "histogramColoring": false,
                    "orbitTrap": "NONE"
                  },
                  "antialiasing": {
                    "samplingPattern": "REGULAR",
                    "renderMode": "REFINED"
                  }
                }
                """;

        FractalScene restored = FractalSceneJson.read(versionTwo);

        assertEquals(FractalPreset.JULIA, restored.fractal());
        assertEquals(new IterationSettings(410, 60), restored.iterations());
        assertEquals(new JuliaParameters(), restored.juliaParameters());
    }

    @Test
    void migratesVersionOneDefaultsToTheCurrentSceneModel() {
        String versionOne = """
                {
                  "schemaVersion": 1,
                  "fractal": "BURNING_SHIP",
                  "viewport": {
                    "centerReal": "-1.75",
                    "centerImaginary": "-0.04",
                    "scale": "0.00000000000000000009"
                  },
                  "iterations": {
                    "baseIterations": 410,
                    "iterationsPerZoomLevel": 60
                  },
                  "coloring": {
                    "palette": "FIRE",
                    "colorScale": 12.5,
                    "offset": 0.25
                  }
                }
                """;

        FractalScene migrated = FractalSceneJson.read(versionOne);

        assertEquals(FractalPreset.BURNING_SHIP, migrated.fractal());
        assertEquals(new Viewport("-1.75", "-0.04", "9E-20"), migrated.viewport());
        assertEquals(new IterationSettings(410, 60), migrated.iterations());
        assertEquals(PalettePreset.FIRE.stops(), migrated.coloring().paletteStops());
        assertEquals(false, migrated.coloring().histogramColoring());
        assertEquals(OrbitTrap.NONE, migrated.coloring().orbitTrap());
        assertEquals(new AntialiasSettings(), migrated.antialiasing());
        assertTrue(FractalSceneJson.write(migrated).contains("\"schemaVersion\": 2"));
    }

    @Test
    void rejectsMalformedAndUnsupportedDocuments() {
        assertThrows(IllegalArgumentException.class, () -> FractalSceneJson.read("{not-json}"));
        assertThrows(IllegalArgumentException.class,
                () -> FractalSceneJson.read("{\"schemaVersion\":2,\"schemaVersion\":2}"));
        assertThrows(IllegalArgumentException.class,
                () -> FractalSceneJson.read("{\"schemaVersion\":99}"));
        assertThrows(IllegalArgumentException.class,
                () -> FractalSceneJson.read("{\"schemaVersion\":2,\"fractal\":\"UNKNOWN\"}"));
    }

    @Test
    void roundingErrorsOfNavigationAreOptionalAndRoundTrip() {
        FractalScene exact = FractalScene.create(com.shangin.fractal.formula.FractalPreset.NOVA_CUBIC_V1,
                com.shangin.fractal.coloring.PalettePreset.ICE);
        String exactJson = FractalSceneJson.write(exact);
        assertFalse(exactJson.contains("Error"), exactJson);
        assertEquals(0, FractalSceneJson.read(exactJson).viewport().centerError().real().signum());

        var view = exact.viewport().withSameSpacing(601, 599, new java.math.BigDecimal("1.794")).shiftedByPixels(1, 2, 801, 598);
        String json = FractalSceneJson.write(exact.withViewport(view));
        var restored = FractalSceneJson.read(json).viewport();
        assertEquals(1, view.centerError().real().signum());
        assertEquals(view.centerError(), restored.centerError());
        assertEquals(0, view.scaleError().compareTo(restored.scaleError()));
        assertEquals(json, FractalSceneJson.write(FractalSceneJson.read(json)));

        String field = "\"centerRealError\": \"";
        assertThrows(IllegalArgumentException.class, () -> FractalSceneJson.read(json.replace(field, field + "-")));
        assertThrows(IllegalArgumentException.class, () -> FractalSceneJson.read(json.replace(field, field + "x")));

        // Damaged exponents would make every later addition slow or overflow.
        String complete = FractalSceneJson.write(exact.withViewport(Viewport.restored(view.center(), view.scaleExact(),
                new com.shangin.fractal.math.PreciseComplex("1e-34", "1e-34"), new java.math.BigDecimal("1e-34"))));
        for (String name : new String[] {"centerRealError", "centerImaginaryError", "scaleError"}) {
            for (String damaged : new String[] {"1e20000000", "1e-20000000", "1e2147483647", "1e-2147483647"}) {
                String text = complete.replaceFirst("\"" + name + "\": \"[^\"]+\"", "\"" + name + "\": \"" + damaged + "\"");
                assertNotEquals(complete, text);
                assertThrows(IllegalArgumentException.class, () -> FractalSceneJson.read(text), name + " " + damaged);
            }
        }
        // The error of a very deep view is smaller than its scale and stays readable.
        var deep = Viewport.restored(new com.shangin.fractal.math.PreciseComplex("0", "1e-9000"),
                new java.math.BigDecimal("1e-9000"), new com.shangin.fractal.math.PreciseComplex("0", "1e-9040"),
                new java.math.BigDecimal("1e-9040"));
        assertEquals(deep, FractalSceneJson.read(FractalSceneJson.write(exact.withViewport(deep))).viewport());
    }

    @Test
    void lyapunovParametersAreRequiredOnlyForThatFractalAndRejectedWhenInvalid() {
        var ice = com.shangin.fractal.coloring.PalettePreset.ICE;
        var parameters = new LyapunovParameters("BBBBBBAAAAAA", 50, 90);
        var lyapunov = FractalScene.create(com.shangin.fractal.formula.FractalPreset.LYAPUNOV_V1, ice);
        var mandelbrot = FractalScene.create(com.shangin.fractal.formula.FractalPreset.MANDELBROT, ice);
        for (var scene : java.util.List.of(lyapunov, lyapunov.withLyapunovParameters(parameters),
                mandelbrot, mandelbrot.withLyapunovParameters(parameters))) {
            assertEquals(scene, FractalSceneJson.read(FractalSceneJson.write(scene)));
        }
        assertFalse(FractalSceneJson.write(mandelbrot).contains("lyapunov"));

        String json = FractalSceneJson.write(lyapunov.withLyapunovParameters(parameters));
        for (String[] damage : new String[][] {
                {"\"lyapunovParameters\"", "\"other\""}, {"BBBBBBAAAAAA", "BBBBBB"}, {"BBBBBBAAAAAA", "ABX"},
                {"\"warmupIterations\": 50", "\"warmupIterations\": 0"},
                {"\"warmupIterations\": 50", "\"warmupIterations\": 1.5"},
                {"\"measuredIterations\": 90", "\"measuredIterations\": 10001"},
                {", \"measuredIterations\": 90", ""}}) {
            String text = json.replace(damage[0], damage[1]);
            assertNotEquals(json, text);
            assertThrows(IllegalArgumentException.class, () -> FractalSceneJson.read(text), damage[1]);
        }
    }

    @Test
    void fernParametersAreRequiredOnlyForThatFractalAndRejectedWhenInvalid() {
        var ice = com.shangin.fractal.coloring.PalettePreset.ICE;
        var parameters = new FernParameters(1_000_000_000_000_000L, 2_147_483_647);
        var fern = FractalScene.create(com.shangin.fractal.formula.FractalPreset.BARNSLEY_FERN_V1, ice);
        var mandelbrot = FractalScene.create(com.shangin.fractal.formula.FractalPreset.MANDELBROT, ice);
        for (var scene : java.util.List.of(fern, fern.withFernParameters(parameters),
                mandelbrot, mandelbrot.withFernParameters(parameters))) {
            assertEquals(scene, FractalSceneJson.read(FractalSceneJson.write(scene)));
        }
        assertFalse(FractalSceneJson.write(mandelbrot).contains("fern"));

        String json = FractalSceneJson.write(fern.withFernParameters(parameters));
        for (String[] damage : new String[][] {
                {"\"fernParameters\"", "\"other\""}, {"1000000000000000", "1000000000000001"},
                {"1000000000000000", "0"}, {"1000000000000000", "1.5"}, {"1000000000000000", "\"1000\""},
                {"2147483647", "2147483648"}, {"2147483647", "-1"}, {"\"seed\"", "\"random\""}}) {
            String text = json.replace(damage[0], damage[1]);
            assertNotEquals(json, text);
            assertThrows(IllegalArgumentException.class, () -> FractalSceneJson.read(text), damage[1]);
        }
    }

    @Test
    void lSystemParametersAreRequiredOnlyForThatFractalAndRejectedWhenInvalid() {
        var ice = com.shangin.fractal.coloring.PalettePreset.ICE;
        var parameters = new LSystemParameters("X", "X=F+[[X]-X]-F[-FX]+X,F=FF", 7, 25.7, 64.3);
        var system = FractalScene.create(com.shangin.fractal.formula.FractalPreset.L_SYSTEM_V1, ice);
        var mandelbrot = FractalScene.create(com.shangin.fractal.formula.FractalPreset.MANDELBROT, ice);
        for (var scene : java.util.List.of(system, system.withLSystemParameters(parameters),
                system.withLSystemParameters(new LSystemParameters("F", "", 0, 1e-7, -0.0)),
                mandelbrot, mandelbrot.withLSystemParameters(parameters))) {
            assertEquals(scene, FractalSceneJson.read(FractalSceneJson.write(scene)));
        }
        assertFalse(FractalSceneJson.write(mandelbrot).contains("lSystem"));

        String json = FractalSceneJson.write(system.withLSystemParameters(parameters));
        for (String[] damage : new String[][] {
                {"\"lSystemParameters\"", "\"other\""}, {"\"axiom\": \"X\"", "\"axiom\": \"\""},
                {"\"axiom\": \"X\"", "\"axiom\": 1"}, {"[[X]", "[[X"}, {",F=FF", ",F=F F"}, {",F=FF", ",X=FF"},
                {"\"generations\": 7", "\"generations\": 51"}, {"\"generations\": 7", "\"generations\": 1.5"},
                {"\"generations\": 7", "\"generations\": 30"}, {"\"generations\": 7", "\"generations\": 0"},
                {"25.7", "0"}, {"25.7", "181"}, {"64.3", "360"}, {"64.3", "-1"}, {"\"startAngle\"", "\"start\""}}) {
            String text = json.replace(damage[0], damage[1]);
            assertNotEquals(json, text);
            assertThrows(IllegalArgumentException.class, () -> FractalSceneJson.read(text), damage[1]);
        }
    }

    @Test
    void negativeZeroIsWrittenAsTheZeroItReadsBackAs() {
        FractalScene scene = FractalScene.create(com.shangin.fractal.formula.FractalPreset.JULIA,
                com.shangin.fractal.coloring.PalettePreset.ICE)
                .withColoring(new ColoringSettings(com.shangin.fractal.coloring.PalettePreset.ICE, 1.0, -0.0))
                .withJuliaParameters(new JuliaParameters(-0.0, -0.0));
        String json = FractalSceneJson.write(scene);

        assertFalse(json.contains("-0.0"), json);
        assertEquals(json, FractalSceneJson.write(FractalSceneJson.read(json)));
    }
}
