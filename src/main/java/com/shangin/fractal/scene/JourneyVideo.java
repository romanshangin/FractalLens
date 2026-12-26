package com.shangin.fractal.scene;

import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.PreciseComplex;
import com.shangin.fractal.math.Viewport;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

import static com.shangin.fractal.scene.FractalSceneJson.*;

/** Equal-time camera segments with each captured scene pinned to a distinct output frame. */
public record JourneyVideo(List<FractalScene> scenes, BigDecimal seconds, int fps, int width, int height,
                           VideoRenderQuality quality) {
    public static final int MAX_BYTES = 1_048_576;
    public static final int MAX_SCENES = 256;

    public JourneyVideo {
        scenes = List.copyOf(scenes);
        if (scenes.size() < 2 || scenes.size() > MAX_SCENES)
            throw new IllegalArgumentException("Capture 2 to 256 keyframes.");
        if (seconds.signum() <= 0 || seconds.compareTo(JuliaVideo.MAX_DURATION_SECONDS) > 0
                || seconds.stripTrailingZeros().scale() > JuliaVideo.MAX_DURATION_SCALE)
            throw new IllegalArgumentException("Duration must be positive, up to 3600 seconds with at most 9 decimals.");
        seconds = seconds.stripTrailingZeros();
        if (fps < 1 || fps > VideoFormat.GIF.maxFramesPerSecond())
            throw new IllegalArgumentException("Use 1 to 50 frames per second.");
        if (Math.min(width, height) < JuliaVideo.MIN_SIDE || Math.max(width, height) > JuliaVideo.MAX_SIDE)
            throw new IllegalArgumentException("Use 16 to 8192 pixels per side.");
        if (quality != VideoRenderQuality.BASE && quality != VideoRenderQuality.ANTIALIASED)
            throw new IllegalArgumentException("Choose Base or Antialiased quality.");
        if (JuliaVideo.frameCount(seconds, fps) < scenes.size())
            throw new IllegalArgumentException("Increase duration or frame rate to include every keyframe.");
        for (var scene : scenes) {
            if (scene.coloring().dependsOnCompletedFrame())
                throw new IllegalArgumentException("Turn off histogram coloring before capturing a keyframe.");
            var view = scene.viewport();
            checkDecimal(view.center().real());
            checkDecimal(view.center().imaginary());
            checkDecimal(view.scaleExact());
        }
        scenes = scenes.stream().map(JourneyVideo::canonicalCamera).toList();
    }

    private static final MathContext ERROR_CONTEXT = new MathContext(3, RoundingMode.UP);

    // Zooming out can retain a deeper working context. Only serialized values may affect cached pixels.
    private static FractalScene canonicalCamera(FractalScene scene) {
        var view = scene.viewport();
        var restored = view.withSuppliedValues(view.center(), view.scaleExact());
        return restored.mathContext().equals(view.mathContext()) ? scene : scene.withViewport(restored);
    }

    private static void checkDecimal(BigDecimal value) {
        if (Math.abs((long) value.scale()) > 8192 || value.precision() > 8192)
            throw new IllegalArgumentException("Camera coordinates exceed the journey precision limit.");
    }

    public int frameCount() {
        return JuliaVideo.frameCount(seconds, fps);
    }

    private int anchor(int index) {
        int segments = scenes.size() - 1;
        return (index * (frameCount() - 1) + segments / 2) / segments;
    }

    /** The fractal of {@link #sceneAt(int)} without computing its camera, which is costly in deep zoom. */
    public FractalPreset fractalAt(int frame) {
        Objects.checkIndex(frame, frameCount());
        int right = 1;
        while (frame > anchor(right)) right++;
        return scenes.get(frame == anchor(right) ? right : right - 1).fractal();
    }

    public FractalScene sceneAt(int frame) {
        return sceneAt(frame, () -> false);
    }

    public FractalScene sceneAt(int frame, BooleanSupplier cancelled) {
        Objects.checkIndex(frame, frameCount());
        int right = 1;
        while (frame > anchor(right)) right++;
        int start = anchor(right - 1);
        int end = anchor(right);
        var a = scenes.get(right - 1);
        var b = scenes.get(right);
        if (frame == end) return b;
        if (frame == start || a.fractal() != b.fractal()) return a;
        int step = frame - start;
        int length = end - start;
        var scene = a.withViewport(camera(a.viewport(), b.viewport(), step, length, cancelled));
        double t = (double) step / length;
        if (a.fractal().usesJuliaParameters()) {
            var from = a.activeJuliaParameters();
            var to = b.activeJuliaParameters();
            scene = scene.withActiveJuliaParameters(new JuliaParameters(mix(from.real(), to.real(), t),
                    mix(from.imaginary(), to.imaginary(), t)));
        }
        if (a.fractal() == FractalPreset.NOVA_CUBIC_V1) {
            scene = scene.withNovaParameters(new NovaParameters(
                    mix(a.novaParameters().relaxation(), b.novaParameters().relaxation(), t)));
        }
        var color = a.coloring();
        var next = b.coloring();
        if (!color.equals(next)) {
            scene = scene.withColoring(new ColoringSettings(color.palette(), color.paletteStops(),
                    mix(color.colorScale(), next.colorScale(), t), mix(color.offset(), next.offset(), t),
                    color.histogramColoring(), color.orbitTrap(), color.interiorColor()));
        }
        return scene;
    }

    private static double mix(double a, double b, double t) {
        if (a == b) return a;
        return Math.signum(a) == Math.signum(b) ? a + (b - a) * t : a * (1 - t) + b * t;
    }

    private static Viewport camera(Viewport a, Viewport b, int step, int length, BooleanSupplier cancelled) {
        // Anchor at the tighter end to avoid subtracting nearly equal wide-view coordinates.
        if (a.scaleExact().compareTo(b.scaleExact()) > 0) {
            return camera(b, a, length - step, length, cancelled);
        }
        var mc = new MathContext(Math.max(a.mathContext().getPrecision(), b.mathContext().getPrecision()) + 10,
                RoundingMode.HALF_EVEN);
        BigDecimal span = a.scaleExact();
        BigDecimal difference = b.scaleExact().subtract(span);
        BigDecimal weight;
        if (difference.signum() == 0) {
            weight = BigDecimal.valueOf(step).divide(BigDecimal.valueOf(length), mc);
        } else {
            // Evaluate ratio^(step/length) by binary fractional powers, never converting a view to double.
            // Subtraction loses leading digits for two nearly identical spans. Preserve
            // those digits until the relative displacement has been computed.
            int lost = Math.max(0, exponent(span) - exponent(difference));
            var work = new MathContext(mc.getPrecision() + lost, RoundingMode.HALF_EVEN);
            var root = b.scaleExact().divide(span, work);
            int remainder = step;
            for (int bit = 0; remainder != 0 && bit < 4 * mc.getPrecision(); bit++) {
                if (cancelled.getAsBoolean()) throw new CancellationException();
                root = root.sqrt(work);
                if (root.compareTo(BigDecimal.ONE) == 0) break;
                remainder *= 2;
                if (remainder >= length) {
                    span = span.multiply(root, work);
                    remainder -= length;
                }
            }
            weight = span.subtract(a.scaleExact()).divide(difference, mc);
            span = span.round(mc);
        }
        var x = a.center();
        var y = b.center();
        var center = new PreciseComplex(
                x.real().add(y.real().subtract(x.real()).multiply(weight, mc), mc),
                x.imaginary().add(y.imaginary().subtract(x.imaginary()).multiply(weight, mc), mc));
        // The weight takes a few rounded operations per bit of precision; the guard digits of mc absorb them.
        var rounding = BigDecimal.ONE.scaleByPowerOfTen(7 - mc.getPrecision());
        BigDecimal relativeA = a.scaleError().divide(a.scaleExact(), ERROR_CONTEXT);
        BigDecimal relativeB = b.scaleError().divide(b.scaleExact(), ERROR_CONTEXT);
        BigDecimal spanError = a.scaleExact().compareTo(b.scaleExact()) == 0
                ? a.scaleError().max(b.scaleError())
                : span.multiply(relativeA.max(relativeB).add(rounding, ERROR_CONTEXT), ERROR_CONTEXT);
        // The weight depends only on the ratio r of the scales and changes by less than the relative
        // change of r, even for nearly equal scales, where its slope in ln r tends to t(t - 1)/2.
        BigDecimal weightError = relativeA.add(relativeB, ERROR_CONTEXT);
        return Viewport.calculated(center, span, new PreciseComplex(
                mixedError(x.real(), y.real(), a.centerError().real(), b.centerError().real(), rounding, weightError),
                mixedError(x.imaginary(), y.imaginary(), a.centerError().imaginary(),
                        b.centerError().imaginary(), rounding, weightError)), spanError);
    }

    /** A coordinate that does not move keeps its own error, so still frames stay identical. */
    private static BigDecimal mixedError(BigDecimal from, BigDecimal to, BigDecimal fromError, BigDecimal toError,
                                         BigDecimal rounding, BigDecimal weightError) {
        BigDecimal error = fromError.max(toError);
        return from.compareTo(to) == 0 ? error
                : error.add(from.abs().add(to.abs()).multiply(rounding), ERROR_CONTEXT)
                        .add(to.subtract(from).abs().multiply(weightError), ERROR_CONTEXT);
    }

    private static int exponent(BigDecimal value) {
        return value.precision() - value.scale();
    }

    public String write() {
        var json = new StringBuilder("{\"journeyVersion\":1,\"seconds\":").append(seconds)
                .append(",\"fps\":").append(fps).append(",\"width\":").append(width)
                .append(",\"height\":").append(height).append(",\"quality\":").append(quoted(quality.name()))
                .append(",\"scenes\":[");
        // Scene JSON contains only ASCII. Stop before accumulating an oversized project.
        for (int i = 0; i < scenes.size(); i++) {
            if (i > 0) json.append(',');
            String scene = FractalSceneJson.write(scenes.get(i));
            if (json.length() + scene.length() + 2 > MAX_BYTES)
                throw new IllegalArgumentException("Journey exceeds 1 MiB.");
            json.append(scene);
        }
        return json.append("]}").toString();
    }

    public static JourneyVideo read(String json) {
        if (json.length() > MAX_BYTES) throw new IllegalArgumentException("Journey exceeds 1 MiB.");
        var root = object(parse(json), "journey");
        if (integer(required(root, "journeyVersion"), "version") != 1)
            throw new IllegalArgumentException("Unsupported journey version.");
        if (!(required(root, "seconds") instanceof BigDecimal duration))
            throw new IllegalArgumentException("Invalid duration.");
        var list = array(required(root, "scenes"), "scenes");
        if (list.size() > MAX_SCENES) throw new IllegalArgumentException("Too many keyframes.");
        return new JourneyVideo(list.stream().map(item -> readObject(object(item, "scene"))).toList(),
                duration, integer(required(root, "fps"), "fps"), integer(required(root, "width"), "width"),
                integer(required(root, "height"), "height"),
                VideoRenderQuality.valueOf(string(required(root, "quality"), "quality")));
    }
}
