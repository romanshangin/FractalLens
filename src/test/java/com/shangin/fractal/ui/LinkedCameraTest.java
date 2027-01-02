package com.shangin.fractal.ui;

import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.RenderTarget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.util.Set;

import static com.shangin.fractal.formula.FractalPreset.*;
import static org.junit.jupiter.api.Assertions.*;

class LinkedCameraTest {

    private static final RenderTarget SMALL = new RenderTarget(601, 401);
    private static final RenderTarget LARGE = new RenderTarget(1720, 1920);

    @ParameterizedTest
    @EnumSource(FractalPreset.class)
    void onlyMatchingCoordinatePlanesCanLink(FractalPreset from) {
        var groups = Set.of(Set.of(MANDELBROT, MULTIBROT_CUBIC, TRICORN, NOVA_CUBIC_V1, MAGNET_I_V1),
                Set.of(BURNING_SHIP), Set.of(LYAPUNOV_V1), Set.of(BARNSLEY_FERN_V1), Set.of(L_SYSTEM_V1),
                Set.of(JULIA, NEWTON_CUBIC_V1, BURNING_SHIP_JULIA));
        var source = new FractalCamera(from);
        var before = source.viewport();
        var proposed = before.zoom(new BigDecimal("0.25"));
        for (var to : FractalPreset.values()) {
            var target = new FractalCamera(to);
            var original = target.viewport();
            var result = target.linkedDestinationFrom(source, proposed, SMALL, LARGE);
            boolean compatible = groups.stream().anyMatch(pair -> pair.contains(from) && pair.contains(to));
            assertEquals(compatible, result.isPresent(), from + " to " + to);
            result.ifPresent(view -> assertEquals(proposed.center(), view.center()));
            assertSame(original, target.viewport());
            assertSame(before, source.viewport());
        }
    }

    @Test
    void physicalSpacingSurvivesDifferentAspectRatiosAndSampleParity() {
        var source = new FractalCamera(MANDELBROT);
        var target = new FractalCamera(TRICORN);
        var proposal = new Viewport("-0.5", "0.125", "0.4");
        var mapped = target.linkedDestinationFrom(source, proposal, SMALL, LARGE).orElseThrow();
        assertEquals(new Viewport("-0.5", "0.125", "1.919"), mapped);
        // Offset (+10, -5) from each grid center, including the even grid's half sample.
        assertEquals(0, proposal.realAtExact(BigDecimal.valueOf(310), 601, 401).compareTo(
                mapped.realAtExact(new BigDecimal("869.5"), 1720, 1920)));
        assertEquals(0, proposal.imaginaryAtExact(BigDecimal.valueOf(195), 401).compareTo(
                mapped.imaginaryAtExact(new BigDecimal("954.5"), 1920)));
        assertEquals(proposal, source.linkedDestinationFrom(target, mapped, LARGE, SMALL).orElseThrow());
    }

    @ParameterizedTest
    @EnumSource(value = FractalPreset.class, names = {"MANDELBROT", "JULIA"})
    void deepZoomKeepsDecimalCenterAndRoundsOnlyOnce(FractalPreset preset) {
        var source = new FractalCamera(preset);
        var target = new FractalCamera(preset);
        var proposal = new Viewport("-0.74364388703715100000000000000000000000000000001",
                "0.13182590420533000000000000000000000000000000003", "1e-400");
        var mapped = target.linkedDestinationFrom(source, proposal, LARGE, SMALL).orElseThrow();
        assertEquals(proposal.center(), mapped.center());
        var expected = new BigDecimal("4e-398").divide(BigDecimal.valueOf(1919), proposal.mathContext());
        assertEquals(0, expected.compareTo(mapped.scaleExact()));
        // The smaller grid crosses one decimal depth boundary. Repeated
        // transfers must not add guard digits again or drift by a sample.
        var context = new Viewport(mapped.center(), expected).mathContext();
        var step = proposal.imaginaryUnitsPerPixelExact(LARGE.height());
        for (int i = 0; i < 20; i++) {
            assertEquals(context, mapped.mathContext());
            var restored = source.linkedDestinationFrom(target, mapped, SMALL, LARGE).orElseThrow();
            assertEquals(proposal.center(), restored.center());
            assertTrue(restored.scaleExact().subtract(proposal.scaleExact()).abs()
                    .compareTo(step.movePointLeft(20)) < 0);
            mapped = target.linkedDestinationFrom(source, restored, LARGE, SMALL).orElseThrow();
        }
        assertSame(proposal, target.linkedDestinationFrom(source, proposal, LARGE,
                new RenderTarget(901, 1920)).orElseThrow());
    }

    @Test
    void tricornPrecisionUsesItsOwnGridInBothDirections() {
        var mandelbrot = new FractalCamera(MANDELBROT);
        var tricorn = new FractalCamera(TRICORN);
        var narrow = new RenderTarget(601, 401);
        var wide = new RenderTarget(1720, 401);
        // At 2e-15 per pixel only the wide grid crosses real = 1,
        // dropping from 18 to 9 ULPs per pixel below Tricorn's minimum of 16.
        var proposal = new Viewport("0.999999999999", "0", "8e-13");

        assertEquals(proposal, tricorn.linkedDestinationFrom(mandelbrot, proposal, wide, narrow).orElseThrow());
        assertTrue(tricorn.linkedDestinationFrom(mandelbrot, proposal, narrow, wide).isEmpty());
        assertEquals(proposal, mandelbrot.linkedDestinationFrom(tricorn, proposal, narrow, wide).orElseThrow());
        assertTrue(mandelbrot.linkedDestinationFrom(tricorn, proposal, wide, narrow).isEmpty());
    }

    @Test
    void eitherDirectOnlyCameraCanVetoADeepMove() {
        var deep = new FractalCamera(MANDELBROT);
        var direct = new FractalCamera(TRICORN);
        var proposal = new Viewport("1", "0", "1e-60");
        var left = deep.viewport();
        var right = direct.viewport();
        assertTrue(direct.linkedDestinationFrom(deep, proposal, SMALL, LARGE).isEmpty());
        assertTrue(deep.linkedDestinationFrom(direct, proposal, LARGE, SMALL).isEmpty());
        assertSame(left, deep.viewport());
        assertSame(right, direct.viewport());
    }
}
