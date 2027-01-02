package com.shangin.fractal.render;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Experimental deep Mandelbrot kernel that advances two or four independent perturbation orbits
 * of one reference in a single loop, refilling a lane as soon as its orbit ends. It is
 * benchmark-only and not part of the production render path.
 *
 * <p>Every orbit gives the result of the production {@code perturbScalar}: the same reliability,
 * iterations, rebases, escape flag and bits of {@code z}. An orbit first runs a scalar copy of
 * that loop while its error bound is informative. A lost bound never returns, so the lanes need
 * only the untracked step, in the same operation order and without FMA.</p>
 *
 * <p>Lane state is in locals only inside the hot loop. One shared routine settles and refills
 * finished lanes through arrays, because refill code at every lane site regressed the
 * direct-double kernel on short orbits.</p>
 */
final class DeepInterleavedOrbitKernel {
    private static final double ESCAPE_RADIUS_SQUARED = 4.0;
    private static final double UNIT_ROUNDOFF = 0x1p-53;
    private static final double STATE_ROUNDING = 16.0 * UNIT_ROUNDOFF;
    private static final double ESCAPE_DECISION_ROUNDING = 4.0 * UNIT_ROUNDOFF;
    private static final double INFORMATIVE_STATE_ERROR = 1e-6;
    private static final int CANCELLATION_CHECK_INTERVAL = 32;
    private static final int ESCAPED = 1;
    private static final int UNCERTAIN_ESCAPE = 2;

    /** Supplies orbits. {@link #advance} moves to the next one and returns false when none is left. */
    interface Source {
        boolean advance();
        int index();
        double deltaCReal();
        double deltaCImaginary();
        boolean onReference();
    }

    /** Receives each finished orbit, in completion order. */
    interface Sink {
        /** Returns false when the work is cancelled. */
        boolean accept(int index, boolean reliable, int iterations, boolean escaped,
                       double zr, double zi, int rebases);
    }

    private final int lanes;

    DeepInterleavedOrbitKernel(int lanes) {
        if (lanes != 2 && lanes != 4) {
            throw new IllegalArgumentException("Supported lane counts are 2 and 4");
        }
        this.lanes = lanes;
    }

    /**
     * Runs every orbit of {@code source}. Returns false when cancelled, in which case the orbits
     * still in flight never reach {@code sink}.
     */
    boolean run(DeepOrbitAccess.Reference reference, boolean requireErrorBound, int maxIterations,
                Source source, Sink sink, BooleanSupplier cancelled) {
        Lanes state = new Lanes(lanes, Objects.requireNonNull(reference), requireErrorBound, maxIterations,
                Objects.requireNonNull(source), Objects.requireNonNull(sink), Objects.requireNonNull(cancelled));
        for (int lane = 0; lane < lanes; lane++) {
            if (!state.load(lane)) {
                return false;
            }
        }
        if (state.exhausted) {
            return state.finishRemaining();
        }
        return lanes == 2 ? runTwoLanes(state, maxIterations, cancelled) : runFourLanes(state, maxIterations, cancelled);
    }

    private static boolean runTwoLanes(Lanes state, int maxIterations, BooleanSupplier cancelled) {
        double[] referenceReals = state.reference.real();
        double[] referenceImaginaries = state.reference.imaginary();
        double[] thresholds = state.reference.glitchThresholds();
        int referenceLimit = state.reference.lastValidIteration();
        for (;;) {
            double dr0 = state.deltaReal[0], di0 = state.deltaImaginary[0], zr0 = state.zr[0], zi0 = state.zi[0];
            double cr0 = state.cReal[0], ci0 = state.cImaginary[0];
            int ref0 = state.referenceIteration[0], rebases0 = state.rebases[0];
            double dr1 = state.deltaReal[1], di1 = state.deltaImaginary[1], zr1 = state.zr[1], zi1 = state.zi[1];
            double cr1 = state.cReal[1], ci1 = state.cImaginary[1];
            int ref1 = state.referenceIteration[1], rebases1 = state.rebases[1];
            // Every lane advances by the same steps, so the earliest cap bounds them all.
            int remaining = state.stepsToCap(maxIterations);
            int executed = 0;
            boolean finished = false;
            while (!finished) {
                int steps = Math.min(CANCELLATION_CHECK_INTERVAL, remaining - executed);
                steps = Math.min(steps, referenceLimit - ref0);
                steps = Math.min(steps, referenceLimit - ref1);
                if (steps <= 0) {
                    break;
                }
                if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                    return false;
                }
                int step = 0;
                while (step < steps && !finished) {
                    double rr0 = referenceReals[ref0], ri0 = referenceImaginaries[ref0];
                    double rr1 = referenceReals[ref1], ri1 = referenceImaginaries[ref1];
                    double nr0 = 2.0 * (rr0 * dr0 - ri0 * di0) + dr0 * dr0 - di0 * di0 + cr0;
                    double ni0 = 2.0 * (rr0 * di0 + ri0 * dr0) + 2.0 * dr0 * di0 + ci0;
                    double nr1 = 2.0 * (rr1 * dr1 - ri1 * di1) + dr1 * dr1 - di1 * di1 + cr1;
                    double ni1 = 2.0 * (rr1 * di1 + ri1 * dr1) + 2.0 * dr1 * di1 + ci1;
                    dr0 = nr0;
                    di0 = ni0;
                    ref0++;
                    zr0 = referenceReals[ref0] + nr0;
                    zi0 = referenceImaginaries[ref0] + ni0;
                    dr1 = nr1;
                    di1 = ni1;
                    ref1++;
                    zr1 = referenceReals[ref1] + nr1;
                    zi1 = referenceImaginaries[ref1] + ni1;
                    step++;
                    double m0 = zr0 * zr0 + zi0 * zi0;
                    boolean small0 = m0 < nr0 * nr0 + ni0 * ni0;
                    boolean bounded0 = m0 <= ESCAPE_RADIUS_SQUARED;
                    boolean ended0 = !bounded0 | (!small0 & m0 < thresholds[ref0]);
                    double m1 = zr1 * zr1 + zi1 * zi1;
                    boolean small1 = m1 < nr1 * nr1 + ni1 * ni1;
                    boolean bounded1 = m1 <= ESCAPE_RADIUS_SQUARED;
                    boolean ended1 = !bounded1 | (!small1 & m1 < thresholds[ref1]);
                    finished = ended0 | ended1;
                    if (small0 & bounded0) {
                        dr0 = zr0;
                        di0 = zi0;
                        ref0 = 0;
                        rebases0++;
                    }
                    if (small1 & bounded1) {
                        dr1 = zr1;
                        di1 = zi1;
                        ref1 = 0;
                        rebases1++;
                    }
                }
                executed += step;
            }
            state.store(0, dr0, di0, zr0, zi0, ref0, rebases0, executed);
            state.store(1, dr1, di1, zr1, zi1, ref1, rebases1, executed);
            if (!state.settle()) {
                return false;
            }
            if (state.exhausted) {
                return state.finishRemaining();
            }
        }
    }

    private static boolean runFourLanes(Lanes state, int maxIterations, BooleanSupplier cancelled) {
        double[] referenceReals = state.reference.real();
        double[] referenceImaginaries = state.reference.imaginary();
        double[] thresholds = state.reference.glitchThresholds();
        int referenceLimit = state.reference.lastValidIteration();
        for (;;) {
            double dr0 = state.deltaReal[0], di0 = state.deltaImaginary[0], zr0 = state.zr[0], zi0 = state.zi[0];
            double cr0 = state.cReal[0], ci0 = state.cImaginary[0];
            int ref0 = state.referenceIteration[0], rebases0 = state.rebases[0];
            double dr1 = state.deltaReal[1], di1 = state.deltaImaginary[1], zr1 = state.zr[1], zi1 = state.zi[1];
            double cr1 = state.cReal[1], ci1 = state.cImaginary[1];
            int ref1 = state.referenceIteration[1], rebases1 = state.rebases[1];
            double dr2 = state.deltaReal[2], di2 = state.deltaImaginary[2], zr2 = state.zr[2], zi2 = state.zi[2];
            double cr2 = state.cReal[2], ci2 = state.cImaginary[2];
            int ref2 = state.referenceIteration[2], rebases2 = state.rebases[2];
            double dr3 = state.deltaReal[3], di3 = state.deltaImaginary[3], zr3 = state.zr[3], zi3 = state.zi[3];
            double cr3 = state.cReal[3], ci3 = state.cImaginary[3];
            int ref3 = state.referenceIteration[3], rebases3 = state.rebases[3];
            // Every lane advances by the same steps, so the earliest cap bounds them all.
            int remaining = state.stepsToCap(maxIterations);
            int executed = 0;
            boolean finished = false;
            while (!finished) {
                int steps = Math.min(CANCELLATION_CHECK_INTERVAL, remaining - executed);
                steps = Math.min(steps, referenceLimit - ref0);
                steps = Math.min(steps, referenceLimit - ref1);
                steps = Math.min(steps, referenceLimit - ref2);
                steps = Math.min(steps, referenceLimit - ref3);
                if (steps <= 0) {
                    break;
                }
                if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                    return false;
                }
                int step = 0;
                while (step < steps && !finished) {
                    double rr0 = referenceReals[ref0], ri0 = referenceImaginaries[ref0];
                    double rr1 = referenceReals[ref1], ri1 = referenceImaginaries[ref1];
                    double rr2 = referenceReals[ref2], ri2 = referenceImaginaries[ref2];
                    double rr3 = referenceReals[ref3], ri3 = referenceImaginaries[ref3];
                    double nr0 = 2.0 * (rr0 * dr0 - ri0 * di0) + dr0 * dr0 - di0 * di0 + cr0;
                    double ni0 = 2.0 * (rr0 * di0 + ri0 * dr0) + 2.0 * dr0 * di0 + ci0;
                    double nr1 = 2.0 * (rr1 * dr1 - ri1 * di1) + dr1 * dr1 - di1 * di1 + cr1;
                    double ni1 = 2.0 * (rr1 * di1 + ri1 * dr1) + 2.0 * dr1 * di1 + ci1;
                    double nr2 = 2.0 * (rr2 * dr2 - ri2 * di2) + dr2 * dr2 - di2 * di2 + cr2;
                    double ni2 = 2.0 * (rr2 * di2 + ri2 * dr2) + 2.0 * dr2 * di2 + ci2;
                    double nr3 = 2.0 * (rr3 * dr3 - ri3 * di3) + dr3 * dr3 - di3 * di3 + cr3;
                    double ni3 = 2.0 * (rr3 * di3 + ri3 * dr3) + 2.0 * dr3 * di3 + ci3;
                    dr0 = nr0;
                    di0 = ni0;
                    ref0++;
                    zr0 = referenceReals[ref0] + nr0;
                    zi0 = referenceImaginaries[ref0] + ni0;
                    dr1 = nr1;
                    di1 = ni1;
                    ref1++;
                    zr1 = referenceReals[ref1] + nr1;
                    zi1 = referenceImaginaries[ref1] + ni1;
                    dr2 = nr2;
                    di2 = ni2;
                    ref2++;
                    zr2 = referenceReals[ref2] + nr2;
                    zi2 = referenceImaginaries[ref2] + ni2;
                    dr3 = nr3;
                    di3 = ni3;
                    ref3++;
                    zr3 = referenceReals[ref3] + nr3;
                    zi3 = referenceImaginaries[ref3] + ni3;
                    step++;
                    double m0 = zr0 * zr0 + zi0 * zi0;
                    boolean small0 = m0 < nr0 * nr0 + ni0 * ni0;
                    boolean bounded0 = m0 <= ESCAPE_RADIUS_SQUARED;
                    boolean ended0 = !bounded0 | (!small0 & m0 < thresholds[ref0]);
                    double m1 = zr1 * zr1 + zi1 * zi1;
                    boolean small1 = m1 < nr1 * nr1 + ni1 * ni1;
                    boolean bounded1 = m1 <= ESCAPE_RADIUS_SQUARED;
                    boolean ended1 = !bounded1 | (!small1 & m1 < thresholds[ref1]);
                    double m2 = zr2 * zr2 + zi2 * zi2;
                    boolean small2 = m2 < nr2 * nr2 + ni2 * ni2;
                    boolean bounded2 = m2 <= ESCAPE_RADIUS_SQUARED;
                    boolean ended2 = !bounded2 | (!small2 & m2 < thresholds[ref2]);
                    double m3 = zr3 * zr3 + zi3 * zi3;
                    boolean small3 = m3 < nr3 * nr3 + ni3 * ni3;
                    boolean bounded3 = m3 <= ESCAPE_RADIUS_SQUARED;
                    boolean ended3 = !bounded3 | (!small3 & m3 < thresholds[ref3]);
                    finished = ended0 | ended1 | ended2 | ended3;
                    if (small0 & bounded0) {
                        dr0 = zr0;
                        di0 = zi0;
                        ref0 = 0;
                        rebases0++;
                    }
                    if (small1 & bounded1) {
                        dr1 = zr1;
                        di1 = zi1;
                        ref1 = 0;
                        rebases1++;
                    }
                    if (small2 & bounded2) {
                        dr2 = zr2;
                        di2 = zi2;
                        ref2 = 0;
                        rebases2++;
                    }
                    if (small3 & bounded3) {
                        dr3 = zr3;
                        di3 = zi3;
                        ref3 = 0;
                        rebases3++;
                    }
                }
                executed += step;
            }
            state.store(0, dr0, di0, zr0, zi0, ref0, rebases0, executed);
            state.store(1, dr1, di1, zr1, zi1, ref1, rebases1, executed);
            state.store(2, dr2, di2, zr2, zi2, ref2, rebases2, executed);
            state.store(3, dr3, di3, zr3, zi3, ref3, rebases3, executed);
            if (!state.settle()) {
                return false;
            }
            if (state.exhausted) {
                return state.finishRemaining();
            }
        }
    }

    /** Lane state exchanged with the hot loop, the tracked prefix and the scalar tail. */
    private static final class Lanes {
        final double[] deltaReal, deltaImaginary, zr, zi, cReal, cImaginary;
        final int[] iteration, referenceIteration, rebases;
        private final int[] index;
        private final boolean[] live;
        final DeepOrbitAccess.Reference reference;
        private final boolean requireErrorBound;
        private final int maxIterations;
        private final Source source;
        private final Sink sink;
        private final BooleanSupplier cancelled;
        /** Set once the source has no orbit for a free lane. */
        boolean exhausted;

        Lanes(int lanes, DeepOrbitAccess.Reference reference, boolean requireErrorBound, int maxIterations,
              Source source, Sink sink, BooleanSupplier cancelled) {
            deltaReal = new double[lanes];
            deltaImaginary = new double[lanes];
            zr = new double[lanes];
            zi = new double[lanes];
            cReal = new double[lanes];
            cImaginary = new double[lanes];
            iteration = new int[lanes];
            referenceIteration = new int[lanes];
            rebases = new int[lanes];
            index = new int[lanes];
            live = new boolean[lanes];
            this.reference = reference;
            this.requireErrorBound = requireErrorBound;
            this.maxIterations = maxIterations;
            this.source = source;
            this.sink = sink;
            this.cancelled = cancelled;
        }

        int stepsToCap(int cap) {
            int steps = Integer.MAX_VALUE;
            for (int laneIteration : iteration) {
                steps = Math.min(steps, cap - laneIteration);
            }
            return steps;
        }

        void store(int lane, double dr, double di, double real, double imaginary, int referencePosition,
                   int rebaseCount, int executed) {
            deltaReal[lane] = dr;
            deltaImaginary[lane] = di;
            zr[lane] = real;
            zi[lane] = imaginary;
            referenceIteration[lane] = referencePosition;
            rebases[lane] = rebaseCount;
            iteration[lane] += executed;
        }

        /** Reports and refills every finished lane. Returns false when cancelled. */
        boolean settle() {
            for (int lane = 0; lane < live.length; lane++) {
                if (finished(lane) && (!report(lane) || !load(lane))) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Whether the orbit ended. A rebase leaves the reference position at zero, whose glitch
         * threshold is zero, so repeating the tests of the last step gives its decision.
         */
        private boolean finished(int lane) {
            double magnitudeSquared = zr[lane] * zr[lane] + zi[lane] * zi[lane];
            return !(magnitudeSquared <= ESCAPE_RADIUS_SQUARED)
                    || magnitudeSquared < reference.glitchThresholds()[referenceIteration[lane]]
                    || iteration[lane] >= maxIterations
                    || referenceIteration[lane] >= reference.lastValidIteration();
        }

        /** Same order of decisions as the scalar loop: non-finite, escape, glitch, cap, reference end. */
        private boolean report(int lane) {
            live[lane] = false;
            if (stopped()) {
                return false;
            }
            double magnitudeSquared = zr[lane] * zr[lane] + zi[lane] * zi[lane];
            boolean escaped = magnitudeSquared > ESCAPE_RADIUS_SQUARED;
            boolean reliable = Double.isFinite(magnitudeSquared) && (escaped
                    || !(magnitudeSquared < reference.glitchThresholds()[referenceIteration[lane]])
                    && iteration[lane] >= maxIterations);
            return sink.accept(index[lane], reliable, iteration[lane], escaped && reliable,
                    zr[lane], zi[lane], rebases[lane]);
        }

        /** Runs prefixes until an orbit needs the lane or the source is exhausted. Returns false when cancelled. */
        boolean load(int lane) {
            while (source.advance()) {
                if (!prefix(lane)) {
                    return false;
                }
                if (live[lane]) {
                    return true;
                }
            }
            exhausted = true;
            return !stopped();
        }

        /** Finishes the orbits left in the lanes one by one. */
        boolean finishRemaining() {
            for (int lane = 0; lane < live.length; lane++) {
                if (live[lane] && (!finishScalar(lane) || !report(lane))) {
                    return false;
                }
            }
            return true;
        }

        private boolean stopped() {
            return cancelled.getAsBoolean() || Thread.currentThread().isInterrupted();
        }

        /**
         * The production scalar loop while the error bound is informative. Either reports the
         * finished orbit or leaves it live in {@code lane}. Returns false when cancelled.
         */
        private boolean prefix(int lane) {
            double[] referenceReals = reference.real();
            double[] referenceImaginaries = reference.imaginary();
            double[] thresholds = reference.glitchThresholds();
            int referenceLimit = reference.lastValidIteration();
            int orbit = source.index();
            double deltaCReal = source.deltaCReal();
            double deltaCImaginary = source.deltaCImaginary();
            boolean onReference = source.onReference();
            double deltaCMagnitude = Math.abs(deltaCReal) + Math.abs(deltaCImaginary);
            double dr = 0.0;
            double di = 0.0;
            double real = 0.0;
            double imaginary = 0.0;
            double absoluteState = 0.0;
            double deltaError = 0.0;
            double stateError = 0.0;
            int count = 0;
            int position = 0;
            int rebaseCount = 0;
            while (count < maxIterations) {
                if ((count & (CANCELLATION_CHECK_INTERVAL - 1)) == 0 && stopped()) {
                    return false;
                }
                if (position >= referenceLimit) {
                    return sink.accept(orbit, false, count, false, real, imaginary, rebaseCount);
                }
                double referenceReal = referenceReals[position];
                double referenceImaginary = referenceImaginaries[position];
                double referenceAbs = Math.abs(referenceReal) + Math.abs(referenceImaginary);
                double deltaAbs = Math.abs(dr) + Math.abs(di);
                deltaError = (2.0 * (absoluteState + stateError) + deltaError) * deltaError
                        + STATE_ROUNDING * ((2.0 * referenceAbs + deltaAbs) * deltaAbs + deltaCMagnitude);
                double nextReal = 2.0 * (referenceReal * dr - referenceImaginary * di)
                        + dr * dr - di * di + deltaCReal;
                double nextImaginary = 2.0 * (referenceReal * di + referenceImaginary * dr)
                        + 2.0 * dr * di + deltaCImaginary;
                dr = nextReal;
                di = nextImaginary;
                count++;
                position++;
                double nextReferenceReal = referenceReals[position];
                double nextReferenceImaginary = referenceImaginaries[position];
                real = nextReferenceReal + dr;
                imaginary = nextReferenceImaginary + di;
                double magnitudeSquared = real * real + imaginary * imaginary;
                if (!Double.isFinite(magnitudeSquared)) {
                    return sink.accept(orbit, false, count, false, real, imaginary, rebaseCount);
                }
                boolean escaped = magnitudeSquared > ESCAPE_RADIUS_SQUARED;
                absoluteState = Math.abs(real) + Math.abs(imaginary);
                stateError = deltaError + UNIT_ROUNDOFF * (Math.abs(nextReferenceReal)
                        + Math.abs(nextReferenceImaginary) + absoluteState);
                boolean errorBounded = stateError <= INFORMATIVE_STATE_ERROR * Math.max(1.0, absoluteState);
                if (!errorBounded && requireErrorBound) {
                    return sink.accept(orbit, false, count, false, real, imaginary, rebaseCount);
                }
                if (errorBounded && Math.abs(magnitudeSquared - 4.0)
                        <= 5.0 * stateError + ESCAPE_DECISION_ROUNDING * magnitudeSquared) {
                    int decision = DeepOrbitAccess.nearRadiusDecision(
                            reference.orbit(), position, dr, di, deltaError, onReference);
                    if (decision == UNCERTAIN_ESCAPE) {
                        return sink.accept(orbit, false, count, false, real, imaginary, rebaseCount);
                    }
                    escaped = decision == ESCAPED;
                }
                if (escaped) {
                    return !stopped() && sink.accept(orbit, true, count, true, real, imaginary, rebaseCount);
                }
                if (magnitudeSquared < dr * dr + di * di) {
                    dr = real;
                    di = imaginary;
                    deltaError = stateError;
                    position = 0;
                    rebaseCount++;
                } else if (magnitudeSquared < thresholds[position]) {
                    return sink.accept(orbit, false, count, false, real, imaginary, rebaseCount);
                }
                if (!errorBounded) {
                    if (count < maxIterations && position >= referenceLimit) {
                        return sink.accept(orbit, false, count, false, real, imaginary, rebaseCount);
                    }
                    if (count < maxIterations) {
                        enter(lane, orbit, deltaCReal, deltaCImaginary, dr, di, real, imaginary,
                                count, position, rebaseCount);
                        return true;
                    }
                }
            }
            return !stopped() && sink.accept(orbit, true, count, false, real, imaginary, rebaseCount);
        }

        private void enter(int lane, int orbit, double deltaCReal, double deltaCImaginary, double dr, double di,
                           double real, double imaginary, int count, int position, int rebaseCount) {
            index[lane] = orbit;
            cReal[lane] = deltaCReal;
            cImaginary[lane] = deltaCImaginary;
            iteration[lane] = count;
            store(lane, dr, di, real, imaginary, position, rebaseCount, 0);
            live[lane] = true;
        }

        /** The untracked production step for one lane, to the end of its orbit. */
        private boolean finishScalar(int lane) {
            double[] referenceReals = reference.real();
            double[] referenceImaginaries = reference.imaginary();
            double[] thresholds = reference.glitchThresholds();
            int referenceLimit = reference.lastValidIteration();
            double dr = deltaReal[lane], di = deltaImaginary[lane], real = zr[lane], imaginary = zi[lane];
            double deltaCReal = cReal[lane], deltaCImaginary = cImaginary[lane];
            int position = referenceIteration[lane], rebaseCount = rebases[lane];
            int executed = 0;
            int remaining = maxIterations - iteration[lane];
            while (executed < remaining && position < referenceLimit) {
                if ((executed & (CANCELLATION_CHECK_INTERVAL - 1)) == 0 && stopped()) {
                    return false;
                }
                double referenceReal = referenceReals[position];
                double referenceImaginary = referenceImaginaries[position];
                double nextReal = 2.0 * (referenceReal * dr - referenceImaginary * di)
                        + dr * dr - di * di + deltaCReal;
                double nextImaginary = 2.0 * (referenceReal * di + referenceImaginary * dr)
                        + 2.0 * dr * di + deltaCImaginary;
                dr = nextReal;
                di = nextImaginary;
                executed++;
                position++;
                real = referenceReals[position] + dr;
                imaginary = referenceImaginaries[position] + di;
                double magnitudeSquared = real * real + imaginary * imaginary;
                if (!(magnitudeSquared <= ESCAPE_RADIUS_SQUARED)) {
                    break;
                }
                if (magnitudeSquared < dr * dr + di * di) {
                    dr = real;
                    di = imaginary;
                    position = 0;
                    rebaseCount++;
                } else if (magnitudeSquared < thresholds[position]) {
                    break;
                }
            }
            store(lane, dr, di, real, imaginary, position, rebaseCount, executed);
            return true;
        }
    }
}
