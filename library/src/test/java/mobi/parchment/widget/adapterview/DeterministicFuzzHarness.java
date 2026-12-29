// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Pure-JVM deterministic fuzz harness backed by SplitMix64 and a fixed 64-step ring-buffered
 * operation trace for instant seed replay.
 *
 * <p>Override the corpus locally via {@code -Dparchment.fuzz.seed=<hex>} and step count via {@code
 * -Dparchment.fuzz.steps=<N>}.
 */
public final class DeterministicFuzzHarness {
    public static final String SEED_PROPERTY = "parchment.fuzz.seed";
    public static final String STEPS_PROPERTY = "parchment.fuzz.steps";
    private static final int TRACE_CAPACITY = 64;

    private static final long[] DEFAULT_SEEDS =
            new long[] {
                0x50415243484D454EL,
                0x1337C0DEBEEFCAFFL,
                0x9E3779B97F4A7C15L,
                0xD1B54A32D192ED03L,
                0xA24BAED4963EE407L,
                0x9FB21C651E98DF25L,
                0x2545F4914F6CDD1DL,
                0x6C62272E07BB0142L,
            };

    private DeterministicFuzzHarness() {}

    /** Returns the active seed corpus (single seed when {@code -Dparchment.fuzz.seed} is set). */
    public static long[] seeds() {
        final String raw = System.getProperty(SEED_PROPERTY);
        if (raw == null || raw.trim().isEmpty()) {
            return DEFAULT_SEEDS.clone();
        }
        final String cleaned = raw.trim().replace("0x", "").replace("0X", "");
        return new long[] {Long.parseUnsignedLong(cleaned, 16)};
    }

    /** Returns the configured total step count or {@code defaultSteps}. */
    public static int steps(final int defaultSteps) {
        final String raw = System.getProperty(STEPS_PROPERTY);
        if (raw == null || raw.trim().isEmpty()) {
            return defaultSteps;
        }
        final int parsed = Integer.parseInt(raw.trim());
        if (parsed <= 0) {
            throw new IllegalArgumentException(STEPS_PROPERTY + " must be > 0, got " + parsed);
        }
        return parsed;
    }

    /**
     * Runs {@code body} across every active seed with step-indexed replay diagnostics on failure.
     */
    public static void runCorpus(final String testName, final int totalSteps, final SeedCase body) {
        final long[] corpus = seeds();
        final int effectiveSteps = steps(totalSteps);
        final int perSeed = Math.max(1, (effectiveSteps + corpus.length - 1) / corpus.length);
        for (int i = 0; i < corpus.length; i++) {
            final long seed = corpus[i];
            final Session session = new Session(testName, seed);
            try {
                body.run(session, perSeed);
            } catch (final Throwable failure) {
                throw session.wrapFailure(failure);
            }
        }
    }

    /** Functional body invoked once per deterministic seed. */
    public interface SeedCase {
        void run(Session session, int steps);
    }

    /** Deterministic SplitMix64 generator plus 64-entry ring-buffered operation trace. */
    public static final class Session {
        private final String mTestName;
        private final long mSeed;
        private final String[] mTrace = new String[TRACE_CAPACITY];
        private long mState;
        private int mStep;
        private int mTraceCount;

        Session(final String testName, final long seed) {
            mTestName = testName;
            mSeed = seed;
            mState = seed;
        }

        public long seed() {
            return mSeed;
        }

        public int currentStep() {
            return mStep;
        }

        public void recordOp(final int step, final String op) {
            mStep = step;
            mTrace[mTraceCount & (TRACE_CAPACITY - 1)] = "#" + step + ": " + op;
            mTraceCount++;
        }

        public long nextLong() {
            long z = (mState += 0x9E3779B97F4A7C15L);
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }

        public int nextInt(final int bound) {
            if (bound <= 0) {
                throw new IllegalArgumentException("bound must be positive: " + bound);
            }
            return (int) Long.remainderUnsigned(nextLong(), bound);
        }

        public int nextInt(final int origin, final int bound) {
            if (bound <= origin) {
                throw new IllegalArgumentException("bound <= origin: " + origin + ".." + bound);
            }
            return origin + nextInt(bound - origin);
        }

        public boolean nextBoolean() {
            return (nextLong() & 1L) != 0L;
        }

        AssertionError wrapFailure(final Throwable cause) {
            final String hexSeed = Long.toHexString(mSeed);
            final StringBuilder sb = new StringBuilder(512);
            sb.append("Deterministic fuzz failure in ")
                    .append(mTestName)
                    .append(" at step=")
                    .append(mStep)
                    .append(" seed=0x")
                    .append(hexSeed)
                    .append('\n')
                    .append("Replay with: ./gradlew :library:testDebugUnitTest --tests '*")
                    .append(mTestName)
                    .append("*' -D")
                    .append(SEED_PROPERTY)
                    .append('=')
                    .append(hexSeed)
                    .append('\n')
                    .append("Recent operations (up to ")
                    .append(TRACE_CAPACITY)
                    .append("):\n");
            final int count = Math.min(mTraceCount, TRACE_CAPACITY);
            final int start = mTraceCount - count;
            for (int i = 0; i < count; i++) {
                sb.append("  ").append(mTrace[(start + i) & (TRACE_CAPACITY - 1)]).append('\n');
            }
            sb.append("Cause: ").append(cause);
            final AssertionError error = new AssertionError(sb.toString());
            error.initCause(cause);
            return error;
        }
    }
}
