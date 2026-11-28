package com.shangin.fractal.scene;

import java.util.Objects;

/**
 * How a Julia parameter video moves along its path. Motion is uniform by path length with eased
 * start and end; {@link Mode#BOUNDARY_SLOWDOWN} also slows it near the Mandelbrot set's boundary,
 * using a field computed from {@link #boundaryField()} for the job.
 *
 * @param boundaryField the field recorded in the job for {@link Mode#BOUNDARY_SLOWDOWN};
 *                      {@code null} for {@link Mode#UNIFORM}
 */
public record JuliaVideoTiming(Mode mode, BoundaryFieldSettings boundaryField) {
    public enum Mode {
        /** Uniform speed by path length, eased at both ends. */
        UNIFORM,
        /** As {@link #UNIFORM}, slower where {@code c} is close to the Mandelbrot boundary. */
        BOUNDARY_SLOWDOWN
    }

    public JuliaVideoTiming {
        Objects.requireNonNull(mode, "Timing mode must not be null");
        if ((mode == Mode.BOUNDARY_SLOWDOWN) == (boundaryField == null)) {
            throw new IllegalArgumentException("A boundary field is required for, and only for, boundary slowdown");
        }
    }

    public static JuliaVideoTiming uniform() {
        return new JuliaVideoTiming(Mode.UNIFORM, null);
    }

    public static JuliaVideoTiming boundarySlowdown(BoundaryFieldSettings field) {
        return new JuliaVideoTiming(Mode.BOUNDARY_SLOWDOWN, Objects.requireNonNull(field, "Field must not be null"));
    }

    /**
     * Parameters of the Mandelbrot boundary field behind boundary slowdown. The field samples the
     * Mandelbrot home view ({@link com.shangin.fractal.formula.FractalPreset#MANDELBROT}) on a
     * {@code width × height} grid, at least 1.1 times as wide as high so it covers the whole set,
     * with {@code iterations} iterations. Within {@code range} grid
     * pixels of the boundary the speed falls in proportion to the distance, down to
     * {@code minimumSpeed} of the cruise speed on the boundary itself.
     */
    public record BoundaryFieldSettings(int width, int height, int iterations, int range, double minimumSpeed) {
        public static final int MAX_SIDE = 4_096;
        public static final int MAX_ITERATIONS = 100_000;
        /** Widest slowdown band; the distance search per pixel grows with its square. */
        public static final int MAX_RANGE = 64;
        /** Twice the explorer map's resolution, so the slowdown band has the same width on the plane. */
        public static final BoundaryFieldSettings DEFAULT = new BoundaryFieldSettings(560, 384, 1_000, 16, 0.1);

        public BoundaryFieldSettings {
            if (width < 2 || height < 2 || width > MAX_SIDE || height > MAX_SIDE) {
                throw new IllegalArgumentException("Boundary field size must be 2 to " + MAX_SIDE + " pixels per side");
            }
            if (iterations < 1 || iterations > MAX_ITERATIONS) {
                throw new IllegalArgumentException("Boundary field iterations must be 1 to " + MAX_ITERATIONS);
            }
            // The home view is 2.4 high; at least 2.64 wide it covers the set's real extent
            // [-2, 0.25] around its center -0.75 with a margin, so points beyond it are outside.
            if ((long) width * 10 < (long) height * 11) {
                throw new IllegalArgumentException("Boundary field width must be at least 1.1 times its height");
            }
            if (range < 1 || range > Math.min(MAX_RANGE, Math.min(width, height))) {
                throw new IllegalArgumentException("Boundary field range must be 1 to " + MAX_RANGE
                        + " pixels and at most the shorter side");
            }
            if (!(minimumSpeed > 0 && minimumSpeed <= 1)) {
                throw new IllegalArgumentException("Minimum speed must be greater than 0 and at most 1");
            }
        }
    }
}
