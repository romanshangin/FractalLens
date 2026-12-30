package com.shangin.fractal.formula;

/**
 * Markus–Lyapunov plane of the logistic map x ← r·x(1 − x), with x₀ = 1/2. The pixel supplies
 * r = a (horizontal) and r = b (vertical), taken in the order of a repeating symbol sequence.
 * Pixels are classified by the mean of ln|r(1 − 2x)| after a warm-up.
 */
public final class LyapunovFormula implements FractalFormula {
    public static final String DEFAULT_SEQUENCE = "AB";
    public static final int DEFAULT_WARMUP_ITERATIONS = 200;
    public static final int DEFAULT_MEASURED_ITERATIONS = 400;
    public static final int MAX_SEQUENCE_LENGTH = 32;
    public static final int MAX_ITERATIONS = 10_000;

    /** Exponents closer to zero are neutral: rounding could decide their sign. */
    private static final double NEUTRAL_EXPONENT = 1e-12;
    private static final double LN_2 = StrictMath.log(2.0);
    /** Range of the running product and of each multiplier, so that their product cannot over- or underflow. */
    private static final double SMALLEST_FACTOR = 1e-100;
    private static final double LARGEST_FACTOR = 1e100;

    /** Colors stable orbits by their exponent alone: 0 at neutral, 60 at −1/2 and 120 when superstable. */
    private record Stability(double exponent) implements Convergence {
        @Override
        public double paletteValue(int steps) {
            return 120.0 * (1.0 - 1.0 / (1.0 - 2.0 * exponent));
        }
    }

    private final long secondSymbols;
    private final int sequenceLength;
    private final int warmupIterations;
    private final int totalIterations;

    public LyapunovFormula(String sequence, int warmupIterations, int measuredIterations) {
        if (!isValidSequence(sequence)) {
            throw new IllegalArgumentException("Lyapunov sequence must be 2 to 32 letters A and B, using both");
        }
        if (!isValidIterationCount(warmupIterations) || !isValidIterationCount(measuredIterations)) {
            throw new IllegalArgumentException("Lyapunov iteration counts must be between 1 and 10000");
        }
        long symbols = 0;
        for (int i = 0; i < sequence.length(); i++) {
            if (sequence.charAt(i) == 'B') symbols |= 1L << i;
        }
        secondSymbols = symbols;
        sequenceLength = sequence.length();
        this.warmupIterations = warmupIterations;
        totalIterations = totalIterations(sequence, warmupIterations, measuredIterations);
    }

    /** Both letters are required, otherwise one axis would have no effect. */
    public static boolean isValidSequence(String sequence) {
        return sequence.length() <= MAX_SEQUENCE_LENGTH
                && sequence.indexOf('A') >= 0 && sequence.indexOf('B') >= 0
                && sequence.chars().allMatch(symbol -> symbol == 'A' || symbol == 'B');
    }

    /** At least one warm-up step: the start is the critical point, whose multiplier is zero everywhere. */
    public static boolean isValidIterationCount(int iterations) {
        return iterations >= 1 && iterations <= MAX_ITERATIONS;
    }

    /**
     * Map steps per pixel. The measurement is rounded up to whole sequences, so that surplus
     * symbols do not bias the exponent and with it the boundary of the stable regions.
     */
    public static int totalIterations(String sequence, int warmupIterations, int measuredIterations) {
        return warmupIterations + Math.ceilDiv(measuredIterations, sequence.length()) * sequence.length();
    }

    /** The step count belongs to this formula, so {@code maxIterations} is only validated. */
    @Override
    public FractalSample calculate(double real, double imaginary, int maxIterations) {
        if (!Double.isFinite(real) || !Double.isFinite(imaginary) || maxIterations <= 0) {
            throw new IllegalArgumentException("Lyapunov requires finite coordinates and a positive step limit");
        }
        double exponent = exponent(real, imaginary);
        return exponent < -NEUTRAL_EXPONENT
                ? new FractalSample(totalIterations, true, 0.0, 0.0, 2.0, Double.NaN, new Stability(exponent))
                : new FractalSample(totalIterations, false, 0.0, 0.0);
    }

    /** The mean logarithm of the multipliers, or NaN when the orbit is unbounded. */
    double exponent(double a, double b) {
        // Every sequence uses both symbols, so a zero rate sends the orbit to 0 with a zero multiplier.
        if (a == 0.0 || b == 0.0) return Double.NEGATIVE_INFINITY;
        // Beyond this |x| every step at least doubles it: |r||x|(|x| − 1) ≥ 2|x|.
        double bound = 1.0 + 2.0 / Math.min(Math.abs(a), Math.abs(b));
        double x = 0.5;
        // The product of the multipliers is product · 2^exponent. One logarithm per pixel is enough.
        double product = 1.0;
        long exponent = 0;
        int symbol = 0;
        for (int n = 0; n < totalIterations; n++) {
            double rate = (secondSymbols >>> symbol & 1L) == 0L ? a : b;
            if (++symbol == sequenceLength) symbol = 0;
            if (n >= warmupIterations) {
                double multiplier = Math.abs(rate * (1.0 - 2.0 * x));
                if (multiplier < SMALLEST_FACTOR || multiplier > LARGEST_FACTOR) {
                    // The rate gives up its exponent first, since this multiplier may already be rounded to zero.
                    int shift = Math.getExponent(rate);
                    multiplier = Math.abs(Math.scalb(rate, -shift) * (1.0 - 2.0 * x));
                    exponent += shift;
                }
                product *= multiplier;
                if (product < SMALLEST_FACTOR || product > LARGEST_FACTOR) {
                    int shift = Math.getExponent(product);
                    product = Math.scalb(product, -shift);
                    exponent += shift;
                }
            }
            // x(1 − x) first: it never rounds above 1/4, so rates up to 4 keep x within [0, 1].
            x = rate * (x * (1.0 - x));
            if (!(Math.abs(x) <= bound)) return Double.NaN;
        }
        // StrictMath gives the same exponent on every platform.
        return (StrictMath.log(product) + exponent * LN_2) / (totalIterations - warmupIterations);
    }
}
