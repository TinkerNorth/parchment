// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.testing

/**
 * Pure-JVM deterministic fuzz harness backed by SplitMix64 and a fixed 64-step ring-buffered
 * operation trace for instant seed replay in `:parchment-compose-native`.
 *
 * Override locally with `-Dparchment.fuzz.seed=<hex>` and `-Dparchment.fuzz.steps=<N>`.
 */
internal object DeterministicComposeFuzzHarness {
    const val SEED_PROPERTY: String = "parchment.fuzz.seed"
    const val STEPS_PROPERTY: String = "parchment.fuzz.steps"
    private const val TRACE_CAPACITY: Int = 64

    private val defaultSeeds: LongArray =
        longArrayOf(
            0x50415243484D454EL,
            0x7F4A7C159E3779B9L,
            0x6C62272E07BB0142L,
            0x2545F4914F6CDD1DL,
            0x5851F42D4C957F2DL,
            0x14057B7EF767814FL,
            0x4F1BBCDC2E1B2138L,
            0x369DEA0F31A53F85L,
        )

    fun seeds(): LongArray {
        val raw = System.getProperty(SEED_PROPERTY)?.trim().orEmpty()
        if (raw.isEmpty()) return defaultSeeds.copyOf()
        val cleaned = raw.removePrefix("0x").removePrefix("0X")
        return longArrayOf(java.lang.Long.parseUnsignedLong(cleaned, 16))
    }

    fun steps(defaultSteps: Int): Int {
        val raw = System.getProperty(STEPS_PROPERTY)?.trim().orEmpty()
        if (raw.isEmpty()) return defaultSteps
        val parsed = raw.toInt()
        require(parsed > 0) { "$STEPS_PROPERTY must be > 0, got $parsed" }
        return parsed
    }

    fun runCorpus(
        testName: String,
        totalSteps: Int,
        body: (session: FuzzSession, steps: Int) -> Unit,
    ) {
        val corpus = seeds()
        val effectiveSteps = steps(totalSteps)
        val perSeed = maxOf(1, (effectiveSteps + corpus.size - 1) / corpus.size)
        for (seed in corpus) {
            val session = FuzzSession(testName, seed)
            try {
                body(session, perSeed)
            } catch (failure: Throwable) {
                throw session.wrapFailure(failure)
            }
        }
    }

    internal class FuzzSession(
        private val testName: String,
        val seed: Long,
    ) {
        private val trace: Array<String?> = arrayOfNulls(TRACE_CAPACITY)
        private var state: Long = seed
        private var stepIndex: Int = 0
        private var traceCount: Int = 0

        fun recordOp(
            step: Int,
            op: String,
        ) {
            stepIndex = step
            trace[traceCount and (TRACE_CAPACITY - 1)] = "#$step: $op"
            traceCount++
        }

        fun nextLong(): Long {
            state += -0x61C8864680B583EBL
            var z = state
            z = (z xor (z ushr 30)) * -0x40A7B892E31B1A47L
            z = (z xor (z ushr 27)) * -0x6B2FB644ECCEEE15L
            return z xor (z ushr 31)
        }

        fun nextInt(bound: Int): Int {
            require(bound > 0) { "bound must be positive: $bound" }
            val remainder = java.lang.Long.remainderUnsigned(nextLong(), bound.toLong())
            return remainder.toInt()
        }

        fun nextInt(
            origin: Int,
            bound: Int,
        ): Int {
            require(bound > origin) { "bound <= origin: $origin..$bound" }
            return origin + nextInt(bound - origin)
        }

        fun nextBoolean(): Boolean = (nextLong() and 1L) != 0L

        fun nextFloatSigned(magnitude: Float): Float {
            val unit = ((nextLong() ushr 40).toFloat() / 16_777_216f) * 2f - 1f
            return unit * magnitude
        }

        internal fun wrapFailure(cause: Throwable): AssertionError {
            val hexSeed = java.lang.Long.toHexString(seed)
            val sb = StringBuilder(512)
            sb.append("Deterministic compose fuzz failure in ")
            sb.append(testName)
            sb.append(" at step=")
            sb.append(stepIndex)
            sb.append(" seed=0x")
            sb.append(hexSeed)
            sb.append('\n')
            sb.append("Replay with: ./gradlew -p examples/compose ")
            sb.append(":parchment-compose-native:testDebugUnitTest --tests '*")
            sb.append(testName)
            sb.append("*' -D")
            sb.append(SEED_PROPERTY)
            sb.append('=')
            sb.append(hexSeed)
            sb.append('\n')
            sb.append("Recent operations (up to ")
            sb.append(TRACE_CAPACITY)
            sb.append("):\n")
            val count = minOf(traceCount, TRACE_CAPACITY)
            val start = traceCount - count
            for (i in 0 until count) {
                sb.append("  ").append(trace[(start + i) and (TRACE_CAPACITY - 1)]).append('\n')
            }
            sb.append("Cause: ").append(cause)
            return AssertionError(sb.toString()).apply { initCause(cause) }
        }
    }
}
