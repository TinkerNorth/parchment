// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.collection.MutableLongObjectMap
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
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
            val active = MutableLongObjectMap<Unit>()
            keys.forEach { active[it] = Unit }
            val expected = buildSet { active.forEachKey { add(it) } }
            val tracker = ParchmentViewabilityTracker()
            tracker.evaluateLayoutInfo(frame(keys), 0L) {}
            val saved = tracker.visibleKeys
            assertEquals(expected, saved)
            assertEquals(saved, expected)
            assertEquals(expected.hashCode(), saved.hashCode())
            assertEquals(expected.toList(), saved.toList())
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

    private fun frame(keys: LongArray): ParchmentLayoutInfo {
        val items = keys.mapIndexed { index, key -> ParchmentItemInfo(index, key, IntOffset(0, index), IntSize(1, 1)) }
        return ParchmentLayoutInfo(items, 0, keys.size.toLong(), keys.size, IntSize(1, keys.size), Orientation.Vertical)
    }
}
