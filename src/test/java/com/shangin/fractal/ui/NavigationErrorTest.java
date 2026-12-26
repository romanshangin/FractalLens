package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.PreciseComplex;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.render.RenderGrid;
import com.shangin.fractal.render.RenderPriority;
import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.FractalSceneJson;
import com.shangin.fractal.scene.JourneyVideo;
import com.shangin.fractal.scene.VideoRenderQuality;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every calculated view must report an error that covers its distance from exact navigation. */
class NavigationErrorTest {
    private static final MathContext EXACT = new MathContext(120, RoundingMode.HALF_EVEN);
    private static final FractalPreset PRESET = FractalPreset.NOVA_CUBIC_V1;

    /** The same navigation in 120-digit arithmetic. */
    private record Ideal(BigDecimal real, BigDecimal imaginary, BigDecimal scale) {
        static Ideal of(Viewport view) {
            return new Ideal(view.center().real(), view.center().imaginary(), view.scaleExact());
        }

        static BigDecimal homeScale(int width, int height) {
            BigDecimal fitted = BigDecimal.valueOf(PRESET.defaultWidth()).multiply(BigDecimal.valueOf(height - 1L))
                    .divide(BigDecimal.valueOf(width - 1L), EXACT);
            return fitted.max(BigDecimal.valueOf(PRESET.defaultHeight()));
        }

        Ideal moved(BigDecimal pixelsLeft, BigDecimal pixelsUp, int height) {
            BigDecimal step = scale.divide(BigDecimal.valueOf(height - 1L), EXACT);
            return new Ideal(real.subtract(step.multiply(pixelsLeft), EXACT),
                    imaginary.add(step.multiply(pixelsUp), EXACT), scale);
        }

        /** A pan in pixels, held inside the home view unless the center is already outside. */
        Ideal panned(long dx, long dy, BigDecimal home, int width, int height) {
            Ideal requested = moved(BigDecimal.valueOf(dx), BigDecimal.valueOf(dy), height);
            BigDecimal limitY = home.subtract(scale).divide(BigDecimal.TWO, EXACT);
            BigDecimal limitX = limitY.multiply(BigDecimal.valueOf(width - 1L))
                    .divide(BigDecimal.valueOf(height - 1L), EXACT);
            PreciseComplex middle = PRESET.defaultViewport().center();
            return new Ideal(held(requested.real, real, middle.real(), limitX),
                    held(requested.imaginary, imaginary, middle.imaginary(), limitY), scale);
        }

        private static BigDecimal held(BigDecimal requested, BigDecimal current, BigDecimal middle, BigDecimal limit) {
            return requested.max(middle.subtract(limit).min(current)).min(middle.add(limit).max(current));
        }

        /** The middle of a journey: a geometric scale, and a center that follows the change of scale. */
        Ideal halfway(Ideal to) {
            BigDecimal span = scale.multiply(to.scale).sqrt(EXACT);
            BigDecimal difference = to.scale.subtract(scale);
            BigDecimal weight = difference.abs().compareTo(new BigDecimal("1e-60")) < 0 ? new BigDecimal("0.5")
                    : span.subtract(scale).divide(difference, EXACT);
            return new Ideal(mix(real, to.real, weight), mix(imaginary, to.imaginary, weight), span);
        }

        Ideal zoomed(int x, int y, int width, int height, BigDecimal factor) {
            BigDecimal half = new BigDecimal("0.5");
            BigDecimal kept = BigDecimal.ONE.subtract(factor);
            Ideal shifted = moved(BigDecimal.valueOf(width - 1L).multiply(half).subtract(BigDecimal.valueOf(x)).multiply(kept),
                    BigDecimal.valueOf(height - 1L).multiply(half).subtract(BigDecimal.valueOf(y)).multiply(kept), height);
            return new Ideal(shifted.real, shifted.imaginary, scale.multiply(factor, EXACT));
        }
    }

    @Test
    void measuredErrorsCoverRandomNavigation() {
        var random = new Random(17);
        for (int chain = 0; chain < 300; chain++) {
            int width = 401 + random.nextInt(900);
            int height = 301 + random.nextInt(700);
            var camera = new FractalCamera(PRESET);
            camera.reset(width, height);
            BigDecimal home = Ideal.homeScale(width, height);
            var ideal = new Ideal(camera.viewport().center().real(), camera.viewport().center().imaginary(), home);
            check(ideal, camera.viewport(), "home " + chain);
            for (int action = 0; action < 12; action++) {
                String name;
                Viewport before = camera.viewport();
                switch (random.nextInt(6)) {
                    case 0 -> {
                        int dx = random.nextInt(201) - 100;
                        int dy = random.nextInt(201) - 100;
                        name = "pan " + dx + "," + dy;
                        camera.pan(dx, dy, width, height);
                        camera.snapToRenderGrid(before, width, height);
                        // Preset bounds may shorten the pan, but it stays a whole number of pixels.
                        ideal = ideal.moved(pixels(before.center().real(), camera.viewport().center().real(), before, height),
                                pixels(camera.viewport().center().imaginary(), before.center().imaginary(), before, height),
                                height);
                    }
                    case 1 -> {
                        int x = random.nextInt(width);
                        int y = random.nextInt(height);
                        name = "zoom " + x + "," + y;
                        camera.zoomBy(x, y, 0.7, width, height, width, height);
                        ideal = ideal.zoomed(x, y, width, height, new BigDecimal("0.7"));
                    }
                    case 2 -> {
                        int next = 301 + random.nextInt(700);
                        name = "resize " + height + " to " + next;
                        if (camera.isDefaultView()) {
                            camera.resize(width, next, height, next);
                            home = Ideal.homeScale(width, next);
                            ideal = new Ideal(ideal.real, ideal.imaginary, home);
                        } else {
                            camera.resize(width, next, height, next);
                            ideal = new Ideal(ideal.real, ideal.imaginary, ideal.scale.multiply(BigDecimal.valueOf(next - 1L))
                                    .divide(BigDecimal.valueOf(height - 1L), EXACT));
                        }
                        height = next;
                    }
                    case 3 -> {
                        BigDecimal zoom = BigDecimal.valueOf(2 + random.nextInt(40));
                        var center = new PreciseComplex(BigDecimal.valueOf(random.nextInt(9) - 4, 1), BigDecimal.ZERO);
                        name = "go to " + center + " at " + zoom;
                        camera.goTo(camera.destination(center, zoom, width, height), width, height, width, height);
                        ideal = new Ideal(center.real(), center.imaginary(),
                                Ideal.homeScale(width, height).divide(zoom, EXACT));
                    }
                    case 4 -> {
                        int dx = random.nextInt(61) - 30;
                        int dy = random.nextInt(61) - 30;
                        name = "free pan " + dx + "," + dy;
                        camera.pan(dx, dy, width, height);
                        ideal = ideal.panned(dx, dy, Ideal.homeScale(width, height), width, height);
                    }
                    default -> {
                        name = "JSON";
                        var scene = FractalScene.create(PRESET, PalettePreset.ICE).withViewport(before);
                        camera.moveTo(FractalSceneJson.read(FractalSceneJson.write(scene)).viewport());
                    }
                }
                name = "chain " + chain + ", action " + action + ": " + name;
                check(ideal, camera.viewport(), name);
                int linkedHeight = 301 + random.nextInt(700);
                var linked = new FractalCamera(PRESET).linkedDestinationFrom(camera, camera.viewport(),
                        new RenderTarget(width, height, RenderPriority.center()),
                        new RenderTarget(width, linkedHeight, RenderPriority.center())).orElseThrow();
                check(new Ideal(ideal.real, ideal.imaginary, ideal.scale.multiply(BigDecimal.valueOf(linkedHeight - 1L))
                        .divide(BigDecimal.valueOf(height - 1L), EXACT)), linked, name + ", linked view");
            }
        }
    }

    @Test
    void zoomingOutToARenderableViewReportsItsRounding() {
        for (int width = 401; width < 1400; width += 37) {
            // The taller window is narrower than the preset, so its home scale is a rounded quotient.
            for (int height : new int[] {301, 1501}) zoomsOutToARenderableView(width, height);
        }
    }

    private static void zoomsOutToARenderableView(int width, int height) {
        var camera = new FractalCamera(PRESET);
        camera.reset(width, height);
        BigDecimal home = Ideal.homeScale(width, height);
        camera.moveTo(new Viewport("0.3", "-0.1", "1e-30"));
        assertTrue(camera.moveToRenderable(width, height, width, height));
        // The search starts at the home scale over 1e18 and zooms out by 1.25.
        BigDecimal scale = home.movePointLeft(18);
        while (scale.multiply(new BigDecimal("1.1")).compareTo(camera.viewport().scaleExact()) < 0) {
            scale = scale.multiply(new BigDecimal("1.25"), EXACT);
        }
        check(new Ideal(new BigDecimal("0.3"), new BigDecimal("-0.1"), scale.min(home)), camera.viewport(),
                "window " + width + "x" + height);
    }

    @Test
    void panHeldAtTheHomeBorderReportsItsRounding() {
        for (String zoom : List.of("3", "1e5", "7e9")) {
            for (int width = 401; width < 1400; width += 37) {
                var camera = new FractalCamera(PRESET);
                camera.reset(width, 1501);
                BigDecimal home = Ideal.homeScale(width, 1501);
                BigDecimal scale = home.divide(new BigDecimal(zoom), EXACT);
                camera.goTo(camera.destination(camera.viewport().center(), new BigDecimal(zoom), width, 1501),
                        width, 1501, width, 1501);
                var ideal = new Ideal(camera.viewport().center().real(), camera.viewport().center().imaginary(), scale);
                camera.pan(-1e12, 1e12, width, 1501);
                ideal = ideal.panned(-1_000_000_000_000L, 1_000_000_000_000L, home, width, 1501);
                check(ideal, camera.viewport(), "zoom " + zoom + ", width " + width);
            }
        }
    }

    @Test
    void deepZoomBesideAnAxisKeepsThePointUnderTheCursor() {
        for (int row = 330; row < 345; row++) {
            var camera = new FractalCamera(FractalPreset.MANDELBROT);
            camera.reset(801, 599);
            Viewport home = camera.viewport();
            camera.goTo(home.shiftedByPixels(0, 37, 801, 599).zoom(0.5), 801, 599, 801, 599);
            for (int step = 0; step < 300; step++) {
                Viewport before = camera.viewport();
                // The axis is below the center first; later the cursor stays a little beside it.
                double y = step < 1 ? row : before.yAtExact(new BigDecimal("3e-36"), 599).doubleValue();
                if (y < 0 || y > 598) y = Math.clamp(y, 0, 598);
                BigDecimal cursor = BigDecimal.valueOf(y);
                BigDecimal point = before.imaginaryAtExact(cursor, 599);
                Viewport after = before.zoomAt(BigDecimal.valueOf(400), cursor, 801, 599, new BigDecimal("0.7"));
                BigDecimal moved = after.imaginaryAtExact(cursor, 599).subtract(point).abs();
                assertTrue(moved.compareTo(after.scaleExact().movePointLeft(6)) < 0,
                        "row " + row + ", step " + step + ": moved by " + moved + " at scale " + after.scaleExact());
                camera.moveTo(after);
            }
        }
    }

    @Test
    void anUnreasonableStoredErrorCannotMoveTheView() {
        var stored = Viewport.restored(new PreciseComplex("0.1", "0.2"), BigDecimal.ONE,
                new PreciseComplex("5", "5"), new BigDecimal("5"));
        var panned = stored.shiftedByPixels(1, 1, 101, 101);
        assertEquals(0, panned.center().real().compareTo(new BigDecimal("0.09")));
        assertEquals(0, panned.center().imaginary().compareTo(new BigDecimal("0.21")));
    }

    @Test
    void journeyBetweenNavigatedKeyframesReportsTheirRounding() {
        var random = new Random(29);
        var scene = FractalScene.create(PRESET, PalettePreset.ICE);
        for (int route = 0; route < 600; route++) {
            int width = 401 + random.nextInt(900);
            int height = 301 + random.nextInt(700);
            var views = new Viewport[2];
            var ideals = new Ideal[2];
            // Every third route has equal scales, and every third nearly equal ones.
            BigDecimal shared = BigDecimal.valueOf(1 + random.nextInt(12));
            for (int i = 0; i < 2; i++) {
                var camera = new FractalCamera(PRESET);
                camera.reset(width, height);
                BigDecimal zoom = route % 3 == 0 ? BigDecimal.valueOf(1 + random.nextInt(12)) : shared;
                camera.goTo(camera.destination(new PreciseComplex(decimal(random), decimal(random)), zoom, width, height),
                        width, height, width, height);
                ideals[i] = new Ideal(camera.viewport().center().real(), camera.viewport().center().imaginary(),
                        Ideal.homeScale(width, height).divide(zoom, EXACT));
                if (i == 1 && route % 3 == 1) {
                    // There and back the scale can change in its last digits.
                    camera.moveTo(sameSpacing(sameSpacing(camera.viewport(), height, height + 60), height + 60, height));
                } else if (random.nextBoolean()) {
                    int x = random.nextInt(width);
                    int y = random.nextInt(height);
                    camera.moveTo(camera.viewport().zoomAt(x, y, width, height, 0.7));
                    ideals[i] = ideals[i].zoomed(x, y, width, height, new BigDecimal("0.7"));
                }
                views[i] = camera.viewport();
            }
            var video = new JourneyVideo(List.of(scene.withViewport(views[0]), scene.withViewport(views[1])),
                    BigDecimal.ONE, 5, 64, 64, VideoRenderQuality.BASE);
            check(ideals[0].halfway(ideals[1]), video.sceneAt(2).viewport(),
                    "route " + route + " " + views[0] + " " + views[1]);
        }

        // The center passes c = 0 exactly halfway between zoom 9 and zoom 1.
        var camera = new FractalCamera(PRESET);
        camera.reset(801, 601);
        var from = camera.destination(new PreciseComplex("-0.1", "0"), new BigDecimal("9"), 801, 601);
        var to = camera.destination(new PreciseComplex("0.3", "0"), BigDecimal.ONE, 801, 601);
        var crossing = new JourneyVideo(List.of(scene.withViewport(from), scene.withViewport(to)),
                BigDecimal.ONE, 5, 802, 602, VideoRenderQuality.BASE);
        assertEquals(0, crossing.sceneAt(2).viewport().center().real().signum());
    }

    private static Viewport sameSpacing(Viewport view, int from, int to) {
        return view.withSameSpacing(from, to, view.imaginaryUnitsPerPixelExact(from)
                .multiply(BigDecimal.valueOf(to - 1L), view.mathContext()));
    }

    @Test
    void movingJourneyReportsItsRounding() {
        var random = new Random(23);
        var scene = FractalScene.create(PRESET, PalettePreset.ICE);
        for (int route = 0; route < 300; route++) {
            var from = new Viewport(decimal(random), decimal(random), BigDecimal.valueOf(1 + random.nextInt(18), 1).toString());
            var to = new Viewport(decimal(random), decimal(random), random.nextBoolean()
                    ? from.scaleExact().toString() : BigDecimal.valueOf(1 + random.nextInt(18), 1).toString());
            var video = new JourneyVideo(List.of(scene.withViewport(from), scene.withViewport(to)),
                    BigDecimal.ONE, 5, 64, 64, VideoRenderQuality.BASE);
            check(Ideal.of(from).halfway(Ideal.of(to)), video.sceneAt(2).viewport(), "route " + route + " " + from + " " + to);
        }
        // One third of the way from -0.1 to 0.2 is the axis itself.
        var crossing = new JourneyVideo(List.of(scene.withViewport(new Viewport("-0.1", "0", "1.8")),
                scene.withViewport(new Viewport("0.2", "0", "1.8"))), BigDecimal.ONE, 4, 802, 602, VideoRenderQuality.BASE);
        assertEquals(0, crossing.sceneAt(1).viewport().center().real().signum());
    }

    @Test
    void axisStaysExactAfterResizeThenPanAndAfterGoToAZoom() {
        var camera = new FractalCamera(PRESET);
        camera.moveTo(new Viewport("-0.3", "0", "0.9"));
        camera.resize(801, 661);
        camera.resize(801, 601, 661, 601);
        Viewport resized = camera.viewport();
        assertEquals(0.0, RenderGrid.from(resized, 801, 601).realAxisColumn().coordinate());
        camera.pan(-51, 0, 801, 601);
        camera.snapToRenderGrid(resized, 801, 601);
        assertEquals(0.0, RenderGrid.from(camera.viewport(), 801, 601).realAxisColumn().coordinate());

        camera.reset(1281, 721);
        var destination = camera.destination(new PreciseComplex("-0.2", "0"), new BigDecimal("7"), 1281, 721);
        assertEquals(0.0, RenderGrid.from(destination, 1281, 721).realAxisColumn().coordinate());
    }

    private static void check(Ideal ideal, Viewport view, String name) {
        covered(ideal.real, view.center().real(), view.centerError().real(), name + ", real");
        covered(ideal.imaginary, view.center().imaginary(), view.centerError().imaginary(), name + ", imaginary");
        covered(ideal.scale, view.scaleExact(), view.scaleError(), name + ", scale");
    }

    private static void covered(BigDecimal ideal, BigDecimal actual, BigDecimal error, String name) {
        BigDecimal distance = ideal.subtract(actual, EXACT).abs();
        // The reference itself is rounded after 120 digits.
        assertTrue(distance.compareTo(error.add(new BigDecimal("1e-100"))) <= 0,
                name + ": off by " + distance.round(new MathContext(3)) + ", reported " + error);
        assertTrue(error.compareTo(new BigDecimal("1e-28")) < 0, name + ": the error must stay small: " + error);
    }

    private static BigDecimal pixels(BigDecimal from, BigDecimal to, Viewport view, int height) {
        return from.subtract(to).multiply(BigDecimal.valueOf(height - 1L))
                .divide(view.scaleExact(), EXACT).setScale(0, RoundingMode.HALF_EVEN);
    }

    private static BigDecimal mix(BigDecimal from, BigDecimal to, BigDecimal weight) {
        return from.add(to.subtract(from).multiply(weight), EXACT);
    }

    private static String decimal(Random random) {
        return BigDecimal.valueOf(random.nextInt(13) - 6, 1).toString();
    }
}
