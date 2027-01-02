package com.shangin.fractal.formula;

import com.shangin.fractal.math.Viewport;
import java.util.List;

/** Curated views. Scale is the vertical complex-plane span, not a renderer-specific zoom. */
public record FractalDestination(String name, Viewport viewport) {
    private static FractalDestination point(String name, String real, String imaginary, String span) {
        return new FractalDestination(name, new Viewport(real, imaginary, span));
    }

    /** Sources and framing decisions are documented in docs/architecture/FRACTAL_DESTINATIONS.md. */
    public static List<FractalDestination> forPreset(FractalPreset preset) {
        return switch (preset) {
            case MANDELBROT -> List.of(
                    point("Seahorse Valley", "-0.75", "0.1", "0.15"),
                    point("Elephant Valley", "0.271787", "-0.005557", "0.0021"),
                    point("Seahorse", "-0.741444", "0.168525", "0.016"));
            case JULIA -> List.of(
                    point("Dragon — Lower Branch", "0", "-0.6", "0.4"),
                    point("Dragon — Spiral", "-0.1", "-0.45", "0.14"),
                    point("Dragon — Spiral Detail", "-0.035", "-0.493", "0.014"));
            case MULTIBROT_CUBIC -> List.of(
                    point("Right Cusp", "0.3849001794597505", "0", "0.12"),
                    point("Upper Period-2 Island", "0", "1", "0.5"),
                    point("Upper Antenna", "0", "1.08", "0.08"));
            case BURNING_SHIP -> List.of(
                    point("Little Ship", "-1.75", "0.035", "0.09"),
                    point("Ship Detail", "-1.7443359375", "0.017451171875", "0.008"),
                    point("Coastal Ridges", "-0.75", "1.15", "0.3"));
            case NEWTON_CUBIC_V1 -> List.of(
                    point("Central Junction", "0", "0", "0.8"),
                    point("Western Junction", "-0.7937005259840997", "0", "0.25"),
                    point("Upper Junction", "0.3968502629920499", "0.6873648184993013", "0.08"));
            case BURNING_SHIP_JULIA -> List.of(
                    point("Central Cross", "0", "0", "0.6"),
                    point("Upper Wreath", "0.8", "1", "0.4"),
                    point("Diamond Window", "0.45", "0.35", "0.3"));
            case NOVA_CUBIC_V1 -> List.of(
                    point("Central Disc", "-0.442", "0", "0.22"),
                    point("Upper Chain", "-0.4", "0.42", "0.25"),
                    point("Western Antenna", "-0.65", "0", "0.3"));
            case MAGNET_I_V1 -> List.of(
                    point("Upper Crown", "0.65", "1.15", "0.65"),
                    point("Eastern Islands", "2.05", "0.65", "0.6"),
                    point("Western Rim", "-0.25", "0.5", "0.4"));
            case LYAPUNOV_V1 -> List.of(
                    point("Upper Swallow", "2.9", "3.77", "0.25"),
                    point("Eastern Swallow", "3.79", "2.86", "0.3"),
                    point("Leaf", "2.6", "2.7", "1"));
            case BARNSLEY_FERN_V1 -> List.of(
                    point("Right Frond", "1.5", "3.5", "1"),
                    point("Nested Fronds", "1.5", "3.5", "0.02"),
                    point("Tip", "1.9", "9.3", "1.5"));
            case L_SYSTEM_V1 -> List.of(
                    point("Last Curls", "-0.7", "-0.35", "0.6"),
                    point("Inlets", "0.02", "-0.1", "0.6"),
                    point("Single Lines", "-0.518", "0.3207", "0.03"));
            case TRICORN -> List.of(
                    point("Western Branch", "-1.25", "0", "0.625"),
                    point("Western Miniature", "-1.756", "0", "0.1"),
                    point("Antenna Detail", "-1.9412", "0", "0.008333333333333333"),
                    point("Off-axis Branch", "-0.85", "0.145", "0.08333333333333333"));
        };
    }
}
