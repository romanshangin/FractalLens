package com.shangin.fractal.ui;

import com.shangin.fractal.scene.JuliaVideoTimeline;

/**
 * Plays a live Julia video preview with the timestamps of the exported video: frame {@code i} of
 * {@code frameCount} is due at {@code i / fps} seconds, as in MP4 presentation times, and playback
 * lasts the video's actual duration {@code frameCount / fps}. Integer arithmetic keeps fractional
 * frame intervals, such as 1/30 s, from drifting.
 *
 * <p>The clock starts once the first frame is visible and keeps running while later frames
 * render, so a slow renderer skips intermediate frames instead of stretching the playback. Both
 * endpoints are always shown. Playback finishes at the actual duration once the last frame is
 * visible; a last frame that becomes visible only after that stays for one frame interval from
 * the pulse that finds it visible. One instance plays once. FX thread only.
 */
final class JuliaVideoPlaybackClock {
    static final long NANOS_PER_SECOND = 1_000_000_000L;
    /** {@link #pulse} result: no new frame is due. */
    static final int NONE = -1;
    /** {@link #pulse} result: playback has finished. */
    static final int FINISHED = -2;

    private final int frameCount;
    private final int framesPerSecond;
    private final int turnaround;
    private int submitted = -1;
    private boolean started;
    private long lastPulseNanos;
    private long elapsedNanos;
    private boolean lastShown;
    private long lastShownNanos;
    private boolean lastLate;

    JuliaVideoPlaybackClock(int frameCount, int framesPerSecond) {
        this(frameCount, framesPerSecond, -1);
    }

    JuliaVideoPlaybackClock(JuliaVideoTimeline timeline) {
        this(timeline.frameCount(), timeline.video().framesPerSecond(), timeline.turnaroundFrame());
    }

    private JuliaVideoPlaybackClock(int frameCount, int framesPerSecond, int turnaround) {
        this.turnaround = turnaround;
        check(frameCount, framesPerSecond);
        if (frameCount < 2) throw new IllegalArgumentException("A video has at least two frames");
        this.frameCount = frameCount;
        this.framesPerSecond = framesPerSecond;
    }

    /**
     * Advances to the animation pulse at {@code nowNanos} and returns the frame to show now,
     * {@link #NONE} or {@link #FINISHED}. The caller shows a returned frame at once.
     *
     * @param ready whether the frame last returned is visible and the view can take another
     */
    int pulse(long nowNanos, boolean ready) {
        if (started) elapsedNanos += nowNanos - lastPulseNanos;
        if (started || ready && submitted >= 0) {
            started = true;
            lastPulseNanos = nowNanos;
        }
        if (!ready) return NONE;
        int last = frameCount - 1;
        if (submitted == last) {
            if (!lastShown) {
                lastShown = true;
                lastShownNanos = nowNanos;
                lastLate = finished(elapsedNanos, frameCount, framesPerSecond);
            }
            boolean done = lastLate ? nowNanos - lastShownNanos >= frameNanos(framesPerSecond)
                    : finished(elapsedNanos, frameCount, framesPerSecond);
            return done ? FINISHED : NONE;
        }
        int frame = frameAt(elapsedNanos, frameCount, framesPerSecond);
        if (submitted < turnaround && frame > turnaround) frame = turnaround;
        if (frame <= submitted) return NONE;
        submitted = frame;
        return frame;
    }

    /**
     * The latest frame due after {@code elapsedNanos}, at most the last frame. A preview that
     * falls behind jumps to this frame and so skips intermediate frames without losing time.
     */
    static int frameAt(long elapsedNanos, int frameCount, int framesPerSecond) {
        check(frameCount, framesPerSecond);
        if (elapsedNanos <= 0) return 0;
        return (int) Math.min(frameCount - 1, scaled(elapsedNanos, framesPerSecond) / NANOS_PER_SECOND);
    }

    /** Whether {@code elapsedNanos} has reached the actual duration {@code frameCount / fps}. */
    static boolean finished(long elapsedNanos, int frameCount, int framesPerSecond) {
        check(frameCount, framesPerSecond);
        return elapsedNanos > 0 && scaled(elapsedNanos, framesPerSecond) >= frameCount * NANOS_PER_SECOND;
    }

    /** The first nanosecond at which {@code frame} is due: {@code ceil(frame / fps)} in nanoseconds. */
    static long startNanos(int frame, int framesPerSecond) {
        if (frame < 0) throw new IllegalArgumentException("Frame must not be negative");
        check(1, framesPerSecond);
        return Math.ceilDiv(frame * NANOS_PER_SECOND, framesPerSecond);
    }

    /** The interval between frames, rounded up to whole nanoseconds. */
    static long frameNanos(int framesPerSecond) {
        return startNanos(1, framesPerSecond);
    }

    private static long scaled(long elapsedNanos, int framesPerSecond) {
        return elapsedNanos > Long.MAX_VALUE / framesPerSecond ? Long.MAX_VALUE : elapsedNanos * framesPerSecond;
    }

    private static void check(int frameCount, int framesPerSecond) {
        if (frameCount < 1) throw new IllegalArgumentException("A video has at least one frame");
        if (framesPerSecond < 1) throw new IllegalArgumentException("Frame rate must be positive");
    }
}
