// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.EMPTY_INTERVAL_SNAPSHOT
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.buildIntervalSnapshot
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.ParchmentPrefetcher
import mobi.parchment.compose.lazy.internal.core.PrefetchWindow
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.core.SpatialScrollEngine
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class ParchmentCoreStateTest {
    @Test
    public fun intervalSnapshotProvidesO1LookupAndRejectsDuplicateKeys() {
        val snapshot = buildIntervalSnapshot(5) { index -> 100L + index * 10L }
        assertEquals(5, snapshot.itemCount)
        assertEquals(120L, snapshot.idAt(2))
        assertEquals(0, snapshot.positionForStableId(100L))
        assertEquals(4, snapshot.positionForStableId(140L))
        assertEquals(-1, snapshot.positionForStableId(999L))

        try {
            buildIntervalSnapshot(4) { index -> if (index == 3) 10L else index.toLong() * 10L }
            fail("Expected duplicate stable key to fail fast")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("Duplicate stable key 10"))
        }
    }

    @Test
    public fun patternScopeDirectSnapshotAvoidsReindexingAndPreservesLookup() {
        val sparseCount = 262_144
        val sparse =
            object : ParchmentSnapshot {
                override val itemCount: Int = sparseCount

                override fun idAt(position: Int): Long = position.toLong() * 2L + 1L

                override fun positionForStableId(stableId: Long): Int {
                    if (stableId < 1L || (stableId and 1L) == 0L) return -1
                    val candidate = ((stableId - 1L) / 2L).toInt()
                    return if (candidate in 0 until sparseCount) candidate else -1
                }
            }
        val provider =
            PatternItemProvider.collect {
                snapshot(sparse) { _ -> }
            }
        assertEquals(sparseCount, provider.itemCount)
        assertEquals(524_287L, provider.getKey(sparseCount - 1))
        assertEquals(sparseCount - 1, provider.getIndex(524_287L))
        assertEquals(-1, provider.getIndex(2L))
    }

    @Test
    public fun anchorResolvesStableIdFallsBackToOrdinalAndRoundTripsBundle() {
        val snapshot = buildIntervalSnapshot(4) { index -> (index + 10).toLong() }
        val moved = ParchmentAnchor(itemId = 12L, position = 0, edgeFromPadding = -17)
        assertEquals(2, moved.positionIn(snapshot))
        assertNull(moved.positionIn(null))

        val deleted = ParchmentAnchor(itemId = 999L, position = 10, edgeFromPadding = -5)
        assertEquals(3, deleted.positionIn(snapshot))
        assertEquals(-1, deleted.positionIn(EMPTY_INTERVAL_SNAPSHOT))

        val saved = with(ParchmentAnchor) { AlwaysAllowSaverScope.save(moved) }
        val restored = ParchmentAnchor.restore(saved)
        assertEquals(moved, restored)
    }

    @Test
    public fun stateSaverRoundTripsPosition64BitOffsetAndAnchor() {
        val state = ParchmentState(initialFirstVisibleItemIndex = 12, initialFirstVisibleItemScrollOffset = -24)
        val largeOffset = Int.MAX_VALUE.toLong() + 500_000L
        state.scrollEngine.updateBounds(largeOffset + 10_000L)
        state.scrollEngine.jumpTo(largeOffset)
        val anchor = ParchmentAnchor(itemId = 88_001L, position = 42, edgeFromPadding = -19)
        state.applyMeasureResult(
            info = ParchmentLayoutInfo.Empty,
            firstIndex = 42,
            firstOffset = -19,
            nextAnchor = anchor,
        )

        val saved = with(ParchmentState.Saver) { AlwaysAllowSaverScope.save(state) }
        assertNotNull(saved)
        val restored = ParchmentState.Saver.restore(saved!!)
        assertNotNull(restored)
        assertEquals(42, restored!!.firstVisibleItemIndex)
        assertEquals(-19, restored.firstVisibleItemScrollOffset)
        assertEquals(largeOffset, restored.scrollOffsetPixels)
        assertEquals(anchor, restored.anchor)
        assertNull(restored.pendingTarget)
    }

    @Test
    public fun sixtyFourBitScrollEngineAccumulatesSubpixelsBeyondIntMaxValue() {
        val engine = SpatialScrollEngine()
        val host = FakeRemeasurement()
        engine.onRemeasurementAvailable(host)
        val base = Int.MAX_VALUE.toLong() + 1_000_000L
        engine.updateBounds(base + 1_000L)
        engine.jumpTo(base)
        assertEquals(base, engine.offset)
        assertTrue(engine.canScrollForward)
        assertTrue(engine.canScrollBackward)

        val before = host.remeasureCount
        // Four 0.25px increments accumulate to exactly +1px without losing precision past Int.MAX_VALUE.
        repeat(4) {
            val consumed = engine.consume(0.25f)
            assertEquals(0.25f, consumed, 1e-5f)
        }
        assertEquals(base + 1L, engine.offset)
        assertEquals(before + 1, host.remeasureCount)
        assertTrue(engine.lastScrolledForward)
        assertFalse(engine.lastScrolledBackward)

        // Reverse subpixel accumulation moves back cleanly to base.
        repeat(4) {
            val consumed = engine.consume(-0.25f)
            assertEquals(-0.25f, consumed, 1e-5f)
        }
        assertEquals(base, engine.offset)
        assertTrue(engine.lastScrolledBackward)
    }

    @Test
    public fun singleOwnerAttachGuardRejectsConcurrentSecondHostAndAllowsReattach() {
        val state = ParchmentState()
        val resolver =
            object : ScrollTargetResolver {
                override val viewportExtent: Int = 600
                override val itemCount: Int = 1_000_000

                override fun scrollOffsetForItem(
                    index: Int,
                    edgeFromPadding: Int,
                ): Long = (index.toLong() * 5_000L - edgeFromPadding).coerceAtLeast(0L)
            }
        val firstOwner = Any()
        val secondOwner = Any()
        state.attach(firstOwner, resolver)
        state.attach(firstOwner, resolver)

        try {
            state.attach(secondOwner, resolver)
            fail("Expected single-owner attach guard to fail")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("one layout"))
        }

        // Stale detach from non-owner does not detach active owner.
        state.detach(secondOwner)
        try {
            state.attach(secondOwner, resolver)
            fail("Expected active owner to remain attached")
        } catch (_: IllegalStateException) {
            // Expected.
        }

        // Detaching active owner allows successor to attach cleanly.
        state.detach(firstOwner)
        state.attach(secondOwner, resolver)
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.scrollEngine.updateBounds(5_000_000_000L)

        runBlocking {
            state.scrollToItem(index = 600_000, scrollOffset = 0)
        }
        assertEquals(3_000_000_000L, state.scrollOffsetPixels)
    }

    @Test
    public fun contentPaddingResolvesForVerticalHorizontalRtlAndReverseLayout() {
        val density = Density(density = 2f)
        val padding = PaddingValues(start = 10.dp, top = 20.dp, end = 30.dp, bottom = 40.dp)

        val verticalLtr =
            LayoutPlacementCore.resolveContentPadding(
                density,
                padding,
                Orientation.Vertical,
                LayoutDirection.Ltr,
                false,
            )
        assertEquals(40, verticalLtr.beforePx)
        assertEquals(80, verticalLtr.afterPx)
        assertEquals(20, verticalLtr.crossStartPx)
        assertEquals(60, verticalLtr.crossEndPx)

        val verticalReversed =
            LayoutPlacementCore.resolveContentPadding(
                density,
                padding,
                Orientation.Vertical,
                LayoutDirection.Ltr,
                true,
            )
        assertEquals(80, verticalReversed.beforePx)
        assertEquals(40, verticalReversed.afterPx)

        val horizontalRtl =
            LayoutPlacementCore.resolveContentPadding(
                density,
                padding,
                Orientation.Horizontal,
                LayoutDirection.Rtl,
                false,
            )
        assertEquals(20, horizontalRtl.beforePx)
        assertEquals(60, horizontalRtl.afterPx)
        assertEquals(40, horizontalRtl.crossStartPx)
        assertEquals(80, horizontalRtl.crossEndPx)

        val horizontalRtlReversed =
            LayoutPlacementCore.resolveContentPadding(
                density,
                padding,
                Orientation.Horizontal,
                LayoutDirection.Rtl,
                true,
            )
        assertEquals(60, horizontalRtlReversed.beforePx)
        assertEquals(20, horizontalRtlReversed.afterPx)
    }

    @Test
    public fun prefetcherTracksDirectionCancelsOnReversalAndClearsOnDispose() {
        val prefetcher = ParchmentPrefetcher()
        val config = ParchmentPrefetchConfig(lookaheadCount = 2)
        val requested = mutableListOf<Int>()
        prefetcher.update(
            window = PrefetchWindow(scrollDelta = 40L, firstVisible = 0, lastVisible = 5, itemCount = 20),
            config = config,
        ) { index ->
            requested += index
            Constraints.fixed(100, 100)
        }
        assertEquals(listOf(6, 7), requested)

        // Scrolling backward immediately reverses lookahead to indices preceding firstVisible.
        requested.clear()
        prefetcher.update(
            window = PrefetchWindow(scrollDelta = -40L, firstVisible = 4, lastVisible = 9, itemCount = 20),
            config = config,
        ) { index ->
            requested += index
            Constraints.fixed(100, 100)
        }
        assertEquals(listOf(2, 3), requested)

        // Disposing clears tracked handles so subsequent scroll schedules fresh requests.
        prefetcher.cancelAll()
        requested.clear()
        prefetcher.update(
            window = PrefetchWindow(scrollDelta = -10L, firstVisible = 4, lastVisible = 9, itemCount = 20),
            config = config,
        ) { index ->
            requested += index
            Constraints.fixed(100, 100)
        }
        assertEquals(listOf(2, 3), requested)
    }
}
