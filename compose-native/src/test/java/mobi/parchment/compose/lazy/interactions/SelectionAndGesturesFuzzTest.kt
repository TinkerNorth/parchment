// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ParchmentItemGestureCallbacks
import mobi.parchment.compose.lazy.ParchmentItemGestureState
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentKeySet
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.interactions.EdgeAutoScroller
import mobi.parchment.compose.lazy.internal.interactions.LassoSession
import mobi.parchment.compose.lazy.internal.interactions.ParchmentGridNavigation
import mobi.parchment.compose.lazy.testing.DeterministicComposeFuzzHarness
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

internal class SelectionAndGesturesFuzzTest {
    @Test
    fun edgeClockHasOneSubscriberOnlyWhileThePointerCanScroll() {
        val frames = BroadcastFrameClock()
        val scope = CoroutineScope(frames + Dispatchers.Unconfined)
        val elapsed = mutableListOf<Long>()
        val edge =
            EdgeAutoScroller {
                elapsed.add(it)
                if (elapsed.size == 1) 1f else 0f
            }
        try {
            edge.update(scope, 0f)
            assertFalse(frames.hasAwaiters)
            repeat(3) { edge.update(scope, 1f) }
            assertTrue(frames.hasAwaiters)
            frames.sendFrame(50L)
            frames.sendFrame(50L)
            frames.sendFrame(100L)
            frames.sendFrame(130L)
            assertEquals(listOf(50L, 30L), elapsed)
            assertFalse(frames.hasAwaiters)
            edge.update(scope, -1f)
            assertTrue(frames.hasAwaiters)
            edge.update(scope, 0f)
            assertFalse(frames.hasAwaiters)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun sharedGridNavigationRespectsAxisLanesReverseAndRtl() {
        for (vertical in listOf(true, false)) {
            val tiles =
                List(8) { index ->
                    val row = index / 3
                    val column = index % 3
                    val main = row * 100
                    val cross = column * 100
                    val offset = if (vertical) IntOffset(cross, main) else IntOffset(main, cross)
                    ParchmentItemInfo(index, index.toLong(), offset, IntSize(100, 100))
                }
            val orientation = if (vertical) Orientation.Vertical else Orientation.Horizontal
            val info = ParchmentLayoutInfo(tiles, 0, 300, 8, IntSize(300, 300), orientation)
            val grid = ParchmentGridNavigation
            assertEquals(if (vertical) 3 else 1, grid.step(info, 0, 1, reversed = false, rtl = false))
            assertEquals(if (vertical) -3 else 1, grid.step(info, 0, 1, reversed = true, rtl = true))
            assertEquals(if (vertical) -1 else -3, grid.step(info, 1, 0, reversed = true, rtl = true))
        }
        assertEquals(0, ParchmentGridNavigation.step(layout(0), 1, 0, reversed = false, rtl = false))
    }

    @Test
    fun keySetCopiesInputsAndDefendsTheOrderedViewAndIterator() {
        val source = longArrayOf(3L, Long.MIN_VALUE, 3L, Long.MAX_VALUE)
        val keys = ParchmentKeySet.from(source)
        source.fill(0)
        assertEquals(listOf(3L, Long.MIN_VALUE, Long.MAX_VALUE), keys.toList())
        assertEquals(ParchmentKeySet(Long.MAX_VALUE, 3, Long.MIN_VALUE), keys)
        assertTrue(Long.MIN_VALUE in keys)
        assertFalse(0L in keys)
        val iterator = keys.iterator()
        assertEquals(3L, iterator.next())
        assertThrows(UnsupportedOperationException::class.java) {
            checkNotNull(MutableIterator::class.java.cast(iterator)).remove()
        }
        assertThrows(UnsupportedOperationException::class.java) {
            checkNotNull(MutableSet::class.java.cast(keys)).clear()
        }
        assertEquals(3, keys.size)
    }

    @Test
    fun lassoPublishesOneSnapshotForThousandsOfKeysAndNoneForRepeatedSpan() {
        val selection = ParchmentSelectionState()
        val keys = List(2_048) { it.toLong() }
        val session = LassoSession(0, 0L, true, selection.keySet)
        var writes = 0
        Snapshot.observe(readObserver = null, writeObserver = { writes++ }) {
            assertTrue(session.apply(selection, keys, keys.lastIndex))
        }
        assertEquals(keys, selection.selectedKeys)
        assertEquals(1, writes)
        val published = selection.selectedKeys
        assertFalse(session.apply(selection, keys, keys.lastIndex))
        assertSame(published, selection.selectedKeys)
    }

    @Test
    fun keyMembershipRemainsConsistentWithSnapshotOrderWhenAnEditIsAbandoned() {
        val selection = ParchmentSelectionState(longArrayOf(4, 7))
        val edit = Snapshot.takeMutableSnapshot()
        try {
            edit.enter {
                selection.toggle(4)
                assertEquals(listOf(7L), selection.selectedKeys)
            }
        } finally {
            edit.dispose()
        }
        assertEquals(listOf(4L, 7L), selection.selectedKeys)
        assertTrue(selection.isSelected(4L))
    }

    @Test
    fun liveLassoMatchesOrderedOracleAcrossInsertsRemovalsAndReordering() {
        DeterministicComposeFuzzHarness.runCorpus("SelectionAndGesturesFuzzTest", 12_000) { random, count ->
            val initial = ParchmentKeySet(Long.MIN_VALUE, 19L, 2L, 8L, 3L, Long.MAX_VALUE)
            val selection = ParchmentSelectionState(initial.toLongArray(), initialRestoreRequired = true)
            val keys = MutableList(21) { it.toLong() }
            var anchor = keys[random.nextInt(keys.size)]
            var session = LassoSession(keys.indexOf(anchor), anchor, anchor !in initial, initial)
            repeat(count) { step ->
                when (random.nextInt(4)) {
                    0 -> keys.add(0, random.nextLong())
                    1 -> if (keys.size > 1) keys.removeAt(random.nextInt(keys.size))
                    2 -> keys.reverse()
                    else -> keys.add(0, keys.removeAt(random.nextInt(keys.size)))
                }
                val end = random.nextInt(keys.size)
                val start = keys.indexOf(anchor)
                random.recordOp(step, "anchor=$anchor start=$start end=$end keys=$keys")
                val expected = LinkedHashSet(initial)
                if (start >= 0) {
                    val range = keys.subList(minOf(start, end), maxOf(start, end) + 1)
                    if (anchor in initial) expected.removeAll(range.toSet()) else expected.addAll(range)
                }
                session.apply(selection, keys, end)
                assertEquals(expected.toList(), selection.selectedKeys)
                assertTrue(selection.isRestoreRequired)
                if (start < 0 || random.nextInt(8) == 0) {
                    anchor = keys[random.nextInt(keys.size)]
                    session = LassoSession(keys.indexOf(anchor), anchor, anchor !in initial, initial)
                }
            }
        }
    }

    @Test
    fun postScrollSwapUsesFreshBoundsAndCancelsWhenKeyDisappears() {
        val state = ParchmentState()
        state.applyMeasureResult(layout(0), 0, 0, null)
        state.scrollEngine.updateBounds(500L)
        var removed = false
        state.scrollEngine.onRemeasurementAvailable(
            FakeRemeasurement {
                val info = if (removed) ParchmentLayoutInfo.Empty else layout(state.scrollOffsetPixels.toInt())
                state.applyMeasureResult(info, 0, 0, null)
            },
        )
        val moves = mutableListOf<Pair<Int, Int>>()
        val gestures = ParchmentItemGestureState(state)
        gestures.activeMaxAutoScrollSpeedPxPerSec = 1_000f
        gestures.beginDrag(2L, 60f)
        gestures.advanceDrag2D(2L, 0f, 35f, 60f) { from, to -> moves.add(from to to) }
        assertEquals(9f, gestures.stepDragAutoScroll(16_000_000L), 0.01f)
        assertTrue("center=285, next item starts at 291", moves.isEmpty())
        assertEquals(9f, gestures.stepDragAutoScroll(16_000_000L), 0.01f)
        assertEquals(listOf(2 to 3), moves)
        removed = true
        gestures.stepDragAutoScroll(16_000_000L)
        assertNull(gestures.activeDragKey)
    }

    @Test
    fun swipeNeverDispatchesToRemovedRow() {
        val state = ParchmentState()
        state.applyMeasureResult(layout(0), 0, 0, null)
        val gestures = ParchmentItemGestureState(state)
        gestures.updateSwipe(2L, 100f, false, true)
        state.applyMeasureResult(ParchmentLayoutInfo.Empty, 0, 0, null)
        val callback = ParchmentItemGestureCallbacks(onSwipeEnd = { _, _ -> error("Removed key committed") })
        gestures.finishSwipe(2L, index = 2, thresholdPx = 50f, callbacks = callback)
        assertNull(gestures.activeSwipeKey)
        assertEquals(0f, gestures.swipeOffsetPx, 0f)
    }

    @Test
    fun invalidAndOverflowingCoordinatesNeverPoisonTheNextGesture() {
        val state = ParchmentState()
        state.applyMeasureResult(layout(0), 0, 0, null)
        val gestures = ParchmentItemGestureState(state)
        val extremes = floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.MAX_VALUE)
        DeterministicComposeFuzzHarness.runCorpus("SelectionAndGesturesFuzzTest", 12_000) { random, count ->
            repeat(count) { step ->
                val dx = if (random.nextBoolean()) random.nextFloatSigned(100f) else extremes[random.nextInt(4)]
                val dy = if (random.nextBoolean()) random.nextFloatSigned(100f) else extremes[random.nextInt(4)]
                random.recordOp(step, "dx=$dx dy=$dy")
                gestures.beginDrag(2L)
                repeat(2) { gestures.advanceDrag2D(2L, dx, dy, 60f, null) }
                assertTrue(gestures.dragOffsetX.isFinite() && gestures.dragOffsetY.isFinite())
                gestures.endDrag(2L)
                repeat(2) { gestures.updateSwipe(2L, dx, true, true) }
                assertTrue(gestures.swipeOffsetPx.isFinite())
                gestures.finishSwipe(2L, 2, 50f, ParchmentItemGestureCallbacks.None)
                assertNull(gestures.activeSwipeKey)
            }
        }
    }

    private fun layout(scroll: Int): ParchmentLayoutInfo =
        ParchmentLayoutInfo(
            visibleItemsInfo =
                List(4) {
                    ParchmentItemInfo(it, it.toLong(), IntOffset(0, it * 100 - scroll), IntSize(200, 100))
                },
            viewportStartOffset = scroll.toLong(),
            viewportEndOffset = scroll + 300L,
            totalItemsCount = 10,
            viewportSize = IntSize(200, 300),
            orientation = Orientation.Vertical,
        )
}
