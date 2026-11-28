package com.shangin.fractal.scene;

import com.shangin.fractal.formula.FractalPreset;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Immutable description of a Julia parameter video: the base Julia scene keeps its view,
 * formula, palette and iteration limit, and only the constant {@code c} moves along
 * {@link #path()}. The stored base scene carries the path's first point as its Julia constant.
 *
 * <p>The frame count is {@code round(duration × fps)} (half up, at least 2). Frame {@code i}
 * has timestamp {@code i / fps} and stays on screen until {@code (i + 1) / fps}, so the actual
 * duration is {@code frameCount / fps}; frame 0 shows the first point and the last frame shows
 * the last point.
 *
 * @param durationSeconds requested duration as entered, kept as a decimal so rounding the frame
 *                        count does not depend on binary floating point; at most
 *                        {@value #MAX_DURATION_SCALE} decimal places
 */
public record JuliaVideo(
        FractalScene baseScene,
        JuliaVideoPath path,
        JuliaVideoTiming timing,
        BigDecimal durationSeconds,
        int framesPerSecond,
        int width,
        int height,
        VideoRenderQuality quality,
        VideoFormat format
) {
    public static final int MIN_FRAMES_PER_SECOND = 1;
    public static final int MAX_FRAMES_PER_SECOND = 120;
    public static final BigDecimal MAX_DURATION_SECONDS = BigDecimal.valueOf(3_600);
    /** Most fractional digits of the duration: nanoseconds, so its decimal text stays short. */
    public static final int MAX_DURATION_SCALE = 9;
    public static final int MIN_SIDE = 16;
    /** Largest side; the memory budget of a single frame is checked again before rendering. */
    public static final int MAX_SIDE = 8_192;
    /** An upper bound for one PNG frame: 4 bytes per pixel, filter bytes and container overhead. */
    private static final long PNG_FRAME_OVERHEAD_BYTES = 4_096;

    public JuliaVideo {
        Objects.requireNonNull(baseScene, "Base scene must not be null");
        Objects.requireNonNull(path, "Path must not be null");
        Objects.requireNonNull(timing, "Timing must not be null");
        Objects.requireNonNull(durationSeconds, "Duration must not be null");
        Objects.requireNonNull(quality, "Render quality must not be null");
        Objects.requireNonNull(format, "Format must not be null");
        if (baseScene.fractal() != FractalPreset.JULIA) {
            throw new IllegalArgumentException("A Julia parameter video needs a Julia scene");
        }
        if (baseScene.coloring().dependsOnCompletedFrame()) {
            throw new IllegalArgumentException(
                    "Histogram coloring is not available for video: each frame would normalize its colors separately");
        }
        if (durationSeconds.signum() <= 0 || durationSeconds.compareTo(MAX_DURATION_SECONDS) > 0) {
            throw new IllegalArgumentException("Duration must be greater than 0 and at most "
                    + MAX_DURATION_SECONDS + " seconds");
        }
        if (framesPerSecond < MIN_FRAMES_PER_SECOND || framesPerSecond > MAX_FRAMES_PER_SECOND) {
            throw new IllegalArgumentException("Frame rate must be " + MIN_FRAMES_PER_SECOND + " to "
                    + MAX_FRAMES_PER_SECOND + " frames per second");
        }
        if (width < MIN_SIDE || height < MIN_SIDE || width > MAX_SIDE || height > MAX_SIDE) {
            throw new IllegalArgumentException("Output size must be " + MIN_SIDE + " to " + MAX_SIDE
                    + " pixels per side");
        }
        if (format.requiresEvenDimensions() && (width % 2 != 0 || height % 2 != 0)) {
            throw new IllegalArgumentException("MP4 output needs an even width and height");
        }
        baseScene = baseScene.withJuliaParameters(path.first());
        // Normalize so equal durations entered as 5 and 5.0 describe the same job.
        durationSeconds = durationSeconds.stripTrailingZeros();
        if (durationSeconds.scale() < 0) durationSeconds = durationSeconds.setScale(0, RoundingMode.UNNECESSARY);
        if (durationSeconds.scale() > MAX_DURATION_SCALE) {
            throw new IllegalArgumentException("Duration is limited to " + MAX_DURATION_SCALE + " decimal places");
        }
    }

    /** {@code round(duration × fps)}, half up, and at least 2. */
    public int frameCount() {
        BigDecimal frames = durationSeconds.multiply(BigDecimal.valueOf(framesPerSecond))
                .setScale(0, RoundingMode.HALF_UP);
        return Math.max(2, frames.intValueExact());
    }

    /** {@code frameCount / fps} seconds: the playing time after rounding the frame count. */
    public double actualDurationSeconds() {
        return (double) frameCount() / framesPerSecond;
    }

    /** {@code frame / fps} seconds. */
    public double timestampSeconds(int frame) {
        Objects.checkIndex(frame, frameCount());
        return (double) frame / framesPerSecond;
    }

    /** The base scene with the Julia constant of {@code c}. */
    public FractalScene sceneFor(JuliaParameters c) {
        return baseScene.withJuliaParameters(Objects.requireNonNull(c, "Julia constant must not be null"));
    }

    /**
     * A conservative storage estimate for a PNG sequence: uncompressed pixels plus overhead
     * for every frame. MP4 storage depends on encoder settings and is not estimated here.
     *
     * @throws IllegalStateException for MP4 formats
     */
    public long estimatedPngSequenceBytes() {
        if (format != VideoFormat.PNG_SEQUENCE) {
            throw new IllegalStateException("Only PNG sequence storage is estimated");
        }
        long frameBytes = (long) width * height * 4 + height + PNG_FRAME_OVERHEAD_BYTES;
        return frameBytes * frameCount();
    }

    /**
     * Rejects a PNG sequence that may not fit in {@code usableBytes}; MP4 formats are not checked.
     *
     * @throws IllegalArgumentException if the estimate exceeds the usable space
     */
    public void requireStorage(long usableBytes) {
        if (format != VideoFormat.PNG_SEQUENCE) return;
        long required = estimatedPngSequenceBytes();
        if (required > usableBytes) {
            throw new IllegalArgumentException("The PNG sequence may need up to " + required
                    + " bytes, but only " + usableBytes + " bytes are available");
        }
    }
}
