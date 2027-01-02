// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentViewabilityConfig
import mobi.parchment.compose.lazy.ParchmentViewabilityEvent
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType
import mobi.parchment.compose.lazy.ParchmentViewabilityTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.minimumAllocatedBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

internal class ViewabilityKeySnapshotTest {
    @Test
    fun visibleKeysRetainSetSemanticsAndMapOrderAcrossWindowSizes() {
        for (size in listOf(1, 4, 31, 32, 33, 2_048)) {
            val keys = LongArray(size) { it.toLong() + 1_000 }
            longArrayOf(0, -1, Long.MIN_VALUE, Long.MAX_VALUE).copyInto(keys, endIndex = minOf(size, 4))
            val expected = keys.toSet()
            val tracker = ParchmentViewabilityTracker()
            tracker.evaluateLayoutInfo(frame(keys), 0L) {}
            val saved = tracker.visibleKeys
            assertEquals(expected, saved)
            assertEquals(saved, expected)
            assertEquals(expected.hashCode(), saved.hashCode())
            assertEquals(keys.toList(), saved.toList())
            val erased: Set<Any?> = saved
            assertFalse(null in erased)
            assertFalse(0 in erased)
            val iterator = saved.iterator()
            assertEquals(expected.first(), iterator.next())
            assertThrows(UnsupportedOperationException::class.java) {
                checkNotNull(MutableIterator::class.java.cast(iterator)).remove()
            }
            assertThrows(UnsupportedOperationException::class.java) {
                checkNotNull(MutableSet::class.java.cast(saved)).clear()
            }
            tracker.evaluateLayoutInfo(frame(keys.reversedArray()), 1L) {}
            assertSame(saved, tracker.visibleKeys)
            tracker.evaluateLayoutInfo(ParchmentLayoutInfo.Empty, 2L) {}
            assertTrue(tracker.visibleKeys.isEmpty())
            assertEquals(expected, saved)
        }
    }

    @Test
    fun visibleKeysKeepIterationOrderAcrossBothPackedWordsAndTheArrayFallback() {
        for (size in listOf(11, 12, 13, 23, 24, 25)) {
            val keys = LongArray(size) { index -> Long.MAX_VALUE - (index * 7 % 32) }
            val expected = keys.toList()
            val tracker = ParchmentViewabilityTracker()
            tracker.evaluateLayoutInfo(frame(keys), 0L) {}
            val visible = tracker.visibleKeys
            assertEquals(expected, visible.toList())
            assertEquals(keys.toSet().hashCode(), visible.hashCode())
            assertFalse(Long.MIN_VALUE in visible)
        }
    }

    @Test
    fun independentSmallWindowsCompareAsUnorderedSetsWithoutBoxing() {
        fun snapshot(keys: LongArray): Set<Long> {
            val tracker = ParchmentViewabilityTracker()
            tracker.evaluateLayoutInfo(frame(keys), 0L) {}
            return tracker.visibleKeys
        }

        val keys = LongArray(24) { it + 10_000L }
        val first = snapshot(keys)
        val equivalent = snapshot(keys.reversedArray())
        val replacement = snapshot(keys.copyOf().also { it[0] = Long.MIN_VALUE })
        val subset = snapshot(keys.copyOf(keys.size - 1))
        assertNotSame(first, equivalent)
        assertEquals(first, equivalent)
        assertEquals(equivalent, first)
        assertEquals(keys.toSet().hashCode(), equivalent.hashCode())
        assertNotEquals(first, replacement)
        assertNotEquals(replacement, first)
        assertNotEquals(first, subset)
        assertNotEquals(subset, first)
        assertTrue(first.containsAll(listOf(keys[0], keys[0])))
        assertTrue(first.containsAll(subset))
        assertFalse(subset.containsAll(first))

        val bytes =
            minimumAllocatedBytes(4_096) {
                check(first == equivalent && first != replacement)
                check(first.hashCode() == equivalent.hashCode())
            }
        assertEquals(0L, bytes)
    }

    @Test
    fun oldSnapshotRetainsKeysThroughSameSizeReplacementResizeAndFlush() {
        val tracker = ParchmentViewabilityTracker()
        val keys = LongArray(32) { it + 10_000L }
        tracker.evaluateLayoutInfo(frame(keys), 0L) {}
        val saved = tracker.visibleKeys
        val snapshot = Snapshot.takeSnapshot()
        try {
            keys[0] = Long.MAX_VALUE
            tracker.evaluateLayoutInfo(frame(keys), 1L) {}
            assertEquals(keys.toSet(), tracker.visibleKeys)
            tracker.evaluateLayoutInfo(frame(keys + Long.MIN_VALUE), 2L) {}
            tracker.flushExits(3L) {}
            assertTrue(tracker.visibleKeys.isEmpty())
            assertSame(saved, snapshot.enter { tracker.visibleKeys })
            assertEquals((10_000L..10_031L).toSet(), saved)
        } finally {
            snapshot.dispose()
        }
    }

    @Test
    fun replacingOneOfTwentyFourLargeKeysDoesNotReboxTheWindow() {
        val frames = Array(2) { offset -> frame(LongArray(24) { it + 10_000L + offset }) }
        val tracker = ParchmentViewabilityTracker()
        val iterations = 4_096
        val allocated =
            minimumAllocatedBytes(iterations) {
                tracker.evaluateLayoutInfo(frames[it and 1], 0L) {}
            }
        // Allow a fresh key array, one active entry and both immutable transition events.
        assertTrue("${allocated / iterations} bytes per replacement", allocated <= 512L * iterations)
    }

    @Test
    fun unreadVisibleKeysMaterializeLazilyInsideFrozenSnapshotAndCacheInstance() {
        val tracker = ParchmentViewabilityTracker()
        val initialKeys = LongArray(24) { it + 10_000L }
        tracker.evaluateLayoutInfo(frame(initialKeys), 0L) {}
        val snapshot = Snapshot.takeSnapshot()
        try {
            val nextKeys = LongArray(24) { it + 10_003L }
            tracker.evaluateLayoutInfo(frame(nextKeys), 1L) {}
            assertEquals(nextKeys.toSet(), tracker.visibleKeys)
            val frozenFirst = snapshot.enter { tracker.visibleKeys }
            val frozenSecond = snapshot.enter { tracker.visibleKeys }
            assertSame(frozenFirst, frozenSecond)
            assertEquals(initialKeys.toSet(), frozenFirst)
            assertEquals(initialKeys.toList(), frozenFirst.toList())
        } finally {
            snapshot.dispose()
        }
    }

    @Test
    fun denseKeysStayImmutableAcrossSignedBoundariesAndRepeatedEntryReuse() {
        val tracker = ParchmentViewabilityTracker()
        val saved = mutableListOf<Pair<Set<Long>, List<Long>>>()
        for (edge in listOf(Long.MIN_VALUE, -1L, 0L, Long.MAX_VALUE)) {
            for (distance in listOf(1L, 4L, 8L, 255L, 256L, 257L)) {
                val keys = LongArray(32) { edge + distance * it }
                val expected = keys.toList()
                tracker.evaluateLayoutInfo(frame(keys), 0L) {}
                val snapshot = tracker.visibleKeys
                assertEquals(expected, snapshot.toList())
                assertEquals(expected.toSet().hashCode(), snapshot.hashCode())
                val absent = edge + 32L * distance
                assertFalse(absent in snapshot)
                saved.add(snapshot to expected)
                tracker.evaluateLayoutInfo(ParchmentLayoutInfo.Empty, 1L) {}
            }
        }
        for ((snapshot, expected) in saved) {
            assertEquals(expected, snapshot.toList())
            assertEquals(expected.toSet(), snapshot)
        }
    }

    @Test
    fun replacingOneRowOfDenseKeysKeepsBothSnapshotAndTransitionEvents() {
        val frames =
            Array(2) { offset ->
                val firstKey = 10_000L + (3L * offset)
                frame(LongArray(24) { firstKey + it })
            }
        val tracker = ParchmentViewabilityTracker()
        val iterations = 4_096
        val allocated =
            minimumAllocatedBytes(iterations) {
                tracker.evaluateLayoutInfo(frames[it and 1], 0L) {}
            }
        assertTrue("${allocated / iterations} bytes per row", allocated <= 448L * iterations)
    }

    @Test
    fun recycledEntriesRestartDwellAndKeepPublishedEventsIndependent() {
        val tracker = ParchmentViewabilityTracker(ParchmentViewabilityConfig(impressionDwellMillis = 5L))
        val events = mutableListOf<ParchmentViewabilityEvent>()
        val first = frame(longArrayOf(10, 11, 12, 13))
        val next = frame(longArrayOf(14, 15, 16, 17))
        tracker.evaluateLayoutInfo(first, 0L, events::add)
        tracker.evaluateDwell(5L, events::add)
        tracker.evaluateLayoutInfo(ParchmentLayoutInfo.Empty, 6L, events::add)
        val published = events.toList()
        events.clear()
        tracker.evaluateLayoutInfo(next, 100L, events::add)
        tracker.evaluateDwell(104L, events::add)
        assertEquals(4, events.size)
        assertTrue(events.all { it.type == ParchmentViewabilityEventType.ENTERED && it.dwellMillis == 0L })
        tracker.evaluateDwell(105L, events::add)
        tracker.flushExits(107L, events::add)
        assertEquals(12, events.size)
        assertEquals(12, published.size)
        for (index in 0..3) {
            val previous = published.filter { it.index == index }
            val current = events.filter { it.index == index }
            assertEquals(listOf(0L, 5L, 6L), previous.map { it.dwellMillis })
            assertEquals(listOf(0L, 5L, 7L), current.map { it.dwellMillis })
            assertTrue(previous.all { it.key == 10L + index })
            assertTrue(current.all { it.key == 14L + index })
            assertEquals(ParchmentViewabilityEventType.IMPRESSION_COMMITTED, current[1].type)
            assertEquals(ParchmentViewabilityEventType.EXITED, current[2].type)
        }
    }

    @Test
    fun compactWindowsKeepMapOrderAcrossGapsWordBoundariesAndSignedWrap() {
        for (size in 4..25) {
            for (span in listOf(31L, 32L, 255L)) {
                val keys = LongArray(size) { Long.MAX_VALUE - 10 + if (it == 0) span else it - 1L }
                val expected = keys.toList()
                val tracker = ParchmentViewabilityTracker()
                tracker.evaluateLayoutInfo(frame(keys), 1L) {}
                val snapshot = tracker.visibleKeys
                tracker.flushExits(2L) {}
                assertEquals(expected, snapshot.toList())
                assertEquals(keys.toSet(), snapshot)
                assertEquals(snapshot, keys.toSet())
                for (offset in -1L..33L) {
                    val key = Long.MAX_VALUE - 10 + offset
                    assertEquals(key in keys, key in snapshot)
                }
            }
        }
    }

    private fun frame(keys: LongArray): ParchmentLayoutInfo {
        val items = keys.mapIndexed { index, key -> ParchmentItemInfo(index, key, IntOffset(0, index), IntSize(1, 1)) }
        return ParchmentLayoutInfo(items, 0, keys.size.toLong(), keys.size, IntSize(1, keys.size), Orientation.Vertical)
    }
}
