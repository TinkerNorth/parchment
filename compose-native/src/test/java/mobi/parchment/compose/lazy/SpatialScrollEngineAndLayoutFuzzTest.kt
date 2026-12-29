// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.ViewGroup
import androidx.compose.ui.layout.Remeasurement
import mobi.parchment.widget.adapterview.CarouselSurface
import mobi.parchment.widget.adapterview.CarouselSurfaceSpec
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider
import mobi.parchment.widget.adapterview.listview.ListExtentSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM deterministic fuzzer for `:parchment-compose-native` core 64-bit scroll, extent-tree,
 * and carousel focal geometry invariants (10,000+ steps, zero Robolectric).
 *
 * TODO(Wave C2): Once the 3-way `PendingRestoreState` machine and `ParchmentState.Saver`
 * hardening land in Wave C2, expand this suite to assert that restored scroll offset/anchor
 * survives transient `0px`-viewport and initial `itemCount == 0` frames and that `Saver.restore()`
 * clamps negative `KEY_INDEX` and clears stale `anchor` when `pendingTarget` is set.
 */
internal class SpatialScrollEngineAndLayoutFuzzTest {
    private class CountingRemeasurement : Remeasurement {
        var count: Int = 0

        override fun forceRemeasure() {
            count++
        }
    }

    private class ScrollFuzzState(
        val engine: SpatialScrollEngine,
        val host: CountingRemeasurement,
    ) {
        var fakeNanos: Long = 1_000_000_000L
        var attached: Boolean = true
        var boundsEnforced: Boolean = true
    }

    private class ExtentFuzzState(
        val spacing: Int,
        val defaultExtent: Int,
    ) {
        var surface: ListExtentSurface = ListExtentSurface(0, spacing, null, true, defaultExtent)
        val oracle: ArrayList<Int> = ArrayList()
    }

    @Test
    fun spatialScrollEngine64BitInvariantsAcross12000Steps() {
        DeterministicComposeFuzzHarness.runCorpus(
            testName = "SpatialScrollEngineFuzz",
            totalSteps = 12_000,
        ) { session, steps ->
            val engine = SpatialScrollEngine()
            val host = CountingRemeasurement()
            val fuzz = ScrollFuzzState(engine, host)
            engine.velocityClockNanos = { fuzz.fakeNanos }
            engine.onRemeasurementAvailable(host)
            engine.updateBounds(10_000L)

            for (step in 0 until steps) {
                fuzz.fakeNanos += (1L + session.nextInt(30).toLong()) * 1_000_000L
                stepScrollEngine(session, step, fuzz)
                assertScrollEngineInvariants(fuzz)
            }
        }
    }

    @Test
    fun listExtentSurfaceMatchesOracleAcross12000Steps() {
        DeterministicComposeFuzzHarness.runCorpus(
            testName = "ListExtentSurfaceFuzz",
            totalSteps = 12_000,
        ) { session, steps ->
            val fuzz =
                ExtentFuzzState(
                    spacing = session.nextInt(0, 25),
                    defaultExtent = 64 + session.nextInt(64),
                )
            for (step in 0 until steps) {
                stepExtentSurface(session, step, fuzz)
                assertExtentSurfaceInvariants(fuzz)
            }
        }
    }

    @Test
    fun listExtentSurfacePrefixModeAndMillionItemsPreserve64BitInvariants() {
        val provider =
            object : ItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    viewport: ViewGroup?,
                    vertical: Boolean,
                ): Int = 3_000

                override fun getItemExtentPrefix(
                    exclusiveEnd: Int,
                    viewport: ViewGroup?,
                    vertical: Boolean,
                ): Long = exclusiveEnd.toLong() * 3_000L
            }

        val surface = ListExtentSurface(1_000_000, 12, provider, true, 3_000)
        val expectedTotal = 1_000_000L * 3_000L + 999_999L * 12L
        assertTrue("Expected 64-bit total > Int.MAX_VALUE", expectedTotal > Int.MAX_VALUE.toLong())
        assertEquals(expectedTotal, surface.totalContentExtent())
        assertEquals(750_000, surface.firstIndexAt(surface.startOf(750_000)))
        assertTrue(surface.observeMeasured(750_000, 3_420))
        assertEquals(3_420, surface.extentOf(750_000))
        assertEquals(expectedTotal + 420L, surface.totalContentExtent())
        surface.splicePrependAndTrim(16, 8)
        assertEquals(1_000_008, surface.itemCount)
        assertEquals(3_420, surface.extentOf(750_016))
    }

    @Test
    fun carouselSurfaceFocalDeltaInvariantsAcrossAllPresets() {
        val presets = MaskedCarouselView.Preset.entries
        DeterministicComposeFuzzHarness.runCorpus(
            testName = "CarouselSurfaceFuzz",
            totalSteps = 4_000,
        ) { session, steps ->
            for (step in 0 until steps) {
                val preset = presets[session.nextInt(presets.size)]
                val circular = session.nextBoolean()
                val count = session.nextInt(0, 24)
                val surface =
                    CarouselSurface(
                        spec =
                            CarouselSurfaceSpec(
                                viewportExtentPx = 240 + session.nextInt(1_200),
                                spacingPx = session.nextInt(0, 32),
                                preferredCardExtentPx = 120 + session.nextInt(480),
                                previewPx = session.nextInt(0, 160),
                                preset = preset,
                                circular = circular,
                            ),
                        itemCount = count,
                    )
                val currentScroll =
                    if (surface.maxScroll > 0L) {
                        session.nextInt(0, minOf(surface.maxScroll, 50_000L).toInt() + 1).toLong()
                    } else {
                        0L
                    }
                val projected = session.nextFloatSigned(1_600f).toDouble()
                val velocity = session.nextFloatSigned(4_000f)
                session.recordOp(
                    step,
                    "carousel(preset=$preset, circular=$circular, count=$count, scroll=$currentScroll)",
                )

                val delta = nearestCarouselFocalDelta(surface, currentScroll, projected, velocity)
                assertTrue("Focal delta must be finite: $delta", delta.isFinite())
                if (!surface.isCircular && surface.maxScroll > 0L) {
                    val target = currentScroll + delta
                    assertTrue(
                        "Finite carousel target $target outside [0, ${surface.maxScroll}]",
                        target >= -1.0 && target <= surface.maxScroll.toDouble() + 1.0,
                    )
                }
            }
        }
    }

    private fun stepScrollEngine(
        session: DeterministicComposeFuzzHarness.FuzzSession,
        step: Int,
        fuzz: ScrollFuzzState,
    ) {
        val op = session.nextInt(100)
        when {
            op < 50 -> stepConsumeDelta(session, step, fuzz)
            op < 65 -> stepUpdateBounds(session, step, fuzz)
            op < 75 -> stepJumpTo(session, step, fuzz)
            op < 83 -> {
                val target = session.nextInt(-100, 50_000).toLong()
                session.recordOp(step, "setOffsetSilently($target)")
                fuzz.engine.setOffsetSilently(target)
                fuzz.boundsEnforced = true
            }
            op < 90 -> {
                // TODO(Wave C2): Assert PendingRestoreState holds saved offset across
                // transient empty/0px passes before updateBounds() commits.
                val saved = if (session.nextBoolean()) session.nextInt(-100, 50_000).toLong() else 12_000_000_000L
                session.recordOp(step, "restoreSavedOffset($saved)")
                fuzz.engine.restoreSavedOffset(saved)
                fuzz.boundsEnforced = false
            }
            op < 96 -> stepToggleHost(step, fuzz)
            else -> {
                session.recordOp(step, "velocitySample(op=$op)")
                val velocity = fuzz.engine.velocityTracker.current(session.nextBoolean(), fuzz.fakeNanos)
                assertTrue("Velocity must remain finite: $velocity", velocity.isFinite())
                assertTrue("Velocity exceeded cap: $velocity", velocity in -50_000f..50_000f)
                fuzz.engine.notifyZOrderChanged()
            }
        }
    }

    private fun stepConsumeDelta(
        session: DeterministicComposeFuzzHarness.FuzzSession,
        step: Int,
        fuzz: ScrollFuzzState,
    ) {
        val delta =
            when (session.nextInt(10)) {
                0 -> Float.NaN
                1 -> Float.POSITIVE_INFINITY
                2 -> Float.NEGATIVE_INFINITY
                3 -> 0f
                else -> session.nextFloatSigned(2_500f)
            }
        session.recordOp(step, "consume($delta)")
        val consumed = fuzz.engine.consume(delta)
        assertTrue("Consumed delta must be finite: $consumed", consumed.isFinite())
        if (!fuzz.attached || !delta.isFinite()) {
            assertEquals(0f, consumed, 0f)
        }
    }

    private fun stepUpdateBounds(
        session: DeterministicComposeFuzzHarness.FuzzSession,
        step: Int,
        fuzz: ScrollFuzzState,
    ) {
        val nextMax =
            when (session.nextInt(6)) {
                0 -> 0L
                1 -> -500L
                2 -> 50_000_000_000L + session.nextInt(10_000).toLong()
                else -> session.nextInt(1_000_000).toLong()
            }
        session.recordOp(step, "updateBounds($nextMax)")
        fuzz.engine.updateBounds(nextMax)
        fuzz.boundsEnforced = true
    }

    private fun stepJumpTo(
        session: DeterministicComposeFuzzHarness.FuzzSession,
        step: Int,
        fuzz: ScrollFuzzState,
    ) {
        val target =
            if (session.nextBoolean()) {
                session.nextInt(-200, 100_000).toLong()
            } else {
                fuzz.engine.maximum / 2L + session.nextInt(-500, 501).toLong()
            }
        session.recordOp(step, "jumpTo($target)")
        fuzz.engine.jumpTo(target)
        fuzz.boundsEnforced = true
    }

    private fun stepToggleHost(
        step: Int,
        fuzz: ScrollFuzzState,
    ) {
        fuzz.attached = !fuzz.attached
        sessionOpHost(step, fuzz)
    }

    private fun sessionOpHost(
        step: Int,
        fuzz: ScrollFuzzState,
    ) {
        if (fuzz.attached) {
            fuzz.engine.onRemeasurementAvailable(fuzz.host)
        } else {
            fuzz.engine.detachHost()
        }
        assertTrue("Step must remain nonnegative", step >= 0)
    }

    private fun assertScrollEngineInvariants(fuzz: ScrollFuzzState) {
        val engine = fuzz.engine
        assertTrue("Offset must be nonnegative: ${engine.offset}", engine.offset >= 0L)
        assertTrue("Maximum must be nonnegative: ${engine.maximum}", engine.maximum >= 0L)
        assertTrue("Fraction must be finite: ${engine.fraction}", engine.fraction.isFinite())
        if (fuzz.boundsEnforced) {
            assertTrue("Offset ${engine.offset} out of 0..${engine.maximum}", engine.offset in 0L..engine.maximum)
            assertEquals(
                fuzz.attached && (engine.offset < engine.maximum || engine.fraction < 0.0),
                engine.canScrollForward(),
            )
            assertEquals(
                fuzz.attached && (engine.offset > 0L || engine.fraction > 0.0),
                engine.canScrollBackward(),
            )
        }
        if (!fuzz.attached) {
            assertFalse(engine.canScrollForward())
            assertFalse(engine.canScrollBackward())
        }
    }

    private fun stepExtentSurface(
        session: DeterministicComposeFuzzHarness.FuzzSession,
        step: Int,
        fuzz: ExtentFuzzState,
    ) {
        val op = session.nextInt(100)
        val oracle = fuzz.oracle
        when {
            oracle.isEmpty() || (op < 30 && oracle.size < 1_500) -> {
                val delta = session.nextInt(1, minOf(40, 1_500 - oracle.size) + 1)
                session.recordOp(step, "appendItems($delta)")
                assertTrue(fuzz.surface.canAppend(delta))
                fuzz.surface.appendItems(delta)
                repeat(delta) { oracle.add(fuzz.defaultExtent) }
            }
            op < 52 && oracle.size < 1_500 -> stepPrependAndTrim(session, step, fuzz)
            op < 78 -> {
                val pos = session.nextInt(oracle.size)
                val measured = 24 + session.nextInt(240)
                session.recordOp(step, "observeMeasured($pos, $measured)")
                val changed = fuzz.surface.observeMeasured(pos, measured)
                assertEquals(oracle[pos] != measured, changed)
                oracle[pos] = measured
            }
            op < 96 -> queryAndVerifyExtentPosition(session, step, fuzz)
            else -> {
                session.recordOp(step, "reset()")
                fuzz.surface = ListExtentSurface(0, fuzz.spacing, null, true, fuzz.defaultExtent)
                oracle.clear()
            }
        }
    }

    private fun stepPrependAndTrim(
        session: DeterministicComposeFuzzHarness.FuzzSession,
        step: Int,
        fuzz: ExtentFuzzState,
    ) {
        val oracle = fuzz.oracle
        val prepend = session.nextInt(1, minOf(24, 1_500 - oracle.size) + 1)
        val trim =
            if (session.nextBoolean()) {
                session.nextInt(0, minOf(16, oracle.size + prepend) + 1)
            } else {
                0
            }
        session.recordOp(step, "splicePrependAndTrim($prepend, $trim)")
        assertTrue(fuzz.surface.canSplicePrepend(prepend, trim))
        fuzz.surface.splicePrependAndTrim(prepend, trim)
        val next = ArrayList<Int>(oracle.size + prepend - trim)
        repeat(prepend) { next.add(fuzz.defaultExtent) }
        next.addAll(oracle)
        while (next.size > oracle.size + prepend - trim) {
            next.removeAt(next.size - 1)
        }
        oracle.clear()
        oracle.addAll(next)
    }

    private fun queryAndVerifyExtentPosition(
        session: DeterministicComposeFuzzHarness.FuzzSession,
        step: Int,
        fuzz: ExtentFuzzState,
    ) {
        val pos = session.nextInt(fuzz.oracle.size)
        session.recordOp(step, "query($pos)")
        var expectedStart = 0L
        for (i in 0 until pos) {
            expectedStart += fuzz.oracle[i].toLong() + fuzz.spacing.toLong()
        }
        assertEquals(expectedStart, fuzz.surface.startOf(pos))
        assertEquals(fuzz.oracle[pos], fuzz.surface.extentOf(pos))
        assertEquals(pos, fuzz.surface.firstIndexAt(expectedStart))
        assertEquals(pos, fuzz.surface.firstIndexAt(expectedStart + fuzz.oracle[pos] - 1L))
    }

    private fun assertExtentSurfaceInvariants(fuzz: ExtentFuzzState) {
        val oracle = fuzz.oracle
        assertEquals(oracle.size, fuzz.surface.itemCount)
        assertEquals(0L, fuzz.surface.startOf(0))
        val expectedTotal =
            if (oracle.isEmpty()) {
                0L
            } else {
                var sum = 0L
                for (h in oracle) sum += h.toLong()
                sum + (oracle.size - 1).toLong() * fuzz.spacing.toLong()
            }
        assertEquals(expectedTotal, fuzz.surface.totalContentExtent())
    }
}
