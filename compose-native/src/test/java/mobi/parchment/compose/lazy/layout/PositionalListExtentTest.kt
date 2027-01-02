// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.buildIntervalSnapshot
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

public class PositionalListExtentTest {
    @Test
    public fun prependRebasesAbsoluteMeasurementsEvenWhenTheResidualBecomesZero() {
        for (size in listOf(1, 24, 36, 120)) {
            val surface = ListExtentSurface(4, 4, Estimates(), true)
            assertEquals(size != 120, surface.observeMeasured(0, size))
            surface.spliceInsertAt(0, 1, 1)
            checkSteps(surface, 120, size, 120, 36)
            assertFalse(surface.observeMeasured(1, size))
            surface.spliceInsertAt(0, 1, 1)
            checkSteps(surface, 120, 36, size, 36)
        }
    }

    @Test
    public fun headerAndMergedSeparatorKeepOnlySurvivingMeasurements() {
        for (prefix in listOf(true, false)) {
            val surface = ListExtentSurface(7, 4, Estimates(prefix), false)
            surface.observeMeasured(0, 24)
            surface.observeMeasured(1, 72)
            surface.observeMeasured(2, 120)
            surface.observeMeasured(6, 60)
            surface.spliceInsertAt(1, 1, 1)
            checkSteps(surface, 24, 36, 72, 120, 120, 36, 120)
            surface.spliceInsertAt(0, 1, 1, replaceLeading = true)
            checkSteps(surface, 120, 36, 120, 72, 120, 36, 120)
            surface.truncateTail(4)
            surface.insertItemsBeforeTail(0, 2)
            checkSteps(surface, 120, 36, 120, 72, 120, 36)
        }
    }

    @Test
    public fun shiftedFooterUsesItsMeasurementOrTheNewPositionalEstimate() {
        for (prefix in listOf(false, true)) {
            val estimates = Estimates(prefix)
            val surface = ListExtentSurface(10_000, 4, estimates, true)
            surface.observeMeasured(0, 1)
            surface.observeMeasured(9_999, 24)
            estimates.scalarCalls = 0
            surface.insertItemsBeforeTail(2, 1)
            assertEquals(1, surface.extentOf(0))
            assertEquals(120, surface.extentOf(9_998))
            assertEquals(36, surface.extentOf(9_999))
            assertEquals(24, surface.extentOf(10_000))
            assertTrue(estimates.scalarCalls <= 3)
            estimates.scalarCalls = 0
            surface.insertItemsBeforeTail(0, 6)
            assertEquals(if (prefix) 0 else 6, estimates.scalarCalls)
        }
    }

    @Test
    public fun missingInteriorPrefixBuildsScalarIndexOnceAndReplaysMeasuredRows() {
        val estimates = Estimates(missing = 2)
        val surface = ListExtentSurface(8, 4, estimates, true)
        surface.observeMeasured(6, 60)
        surface.observeMeasured(4, 120)
        assertEquals(164L, surface.startOf(2))
        checkSteps(surface, 120, 36, 120, 36, 120, 36, 60, 36)
        assertEquals(8, estimates.scalarCalls)
        surface.spliceInsertAt(0, 1, 1)
        checkSteps(surface, 120, 36, 120, 36, 120, 120, 120, 60)
    }

    @Test
    public fun aMissingPrefixRestartsTheSearchOrExtentReadAgainstScalarSizes() {
        val search = Estimates(missing = 2, scalar = 10)
        val surface = ListExtentSurface(8, 4, search, true)
        assertEquals(6, surface.firstIndexAt(90))
        assertEquals(8, search.scalarCalls)
        val sizes = ListExtentSurface(8, 4, Estimates(missing = 1, scalar = 0), true)
        assertEquals(96, sizes.extentOf(1))
        assertEquals(796L, sizes.totalContentExtent())
    }

    @Test
    public fun missingPrefixOnAppendOrRebaseRetainsEarlierMeasurements() {
        for (missing in listOf(4, 7)) {
            val estimates = Estimates(missing = missing)
            val surface = ListExtentSurface(6, 4, estimates, false)
            surface.observeMeasured(0, 24)
            surface.observeMeasured(2, 72)
            surface.spliceInsertAt(0, 1)
            checkSteps(surface, 120, 24, 120, 72, 120, 36, 120)
            assertEquals(7, estimates.scalarCalls)
        }
    }

    @Test
    public fun bulkReplacementKeepsOnlySurvivingMeasurementsAndRebasesOnce() {
        val size = 4_096
        val before = buildIntervalSnapshot(size) { it.toLong() }
        val after = buildIntervalSnapshot(size) { if (it % 2 == 0) it.toLong() else -it.toLong() }
        for (stride in listOf(1, 5)) {
            val estimates = Estimates()
            val surface = ListExtentSurface(size, 4, estimates, true, snapshot = before)
            for (i in 0 until size step stride) surface.observeMeasured(i, 24)
            estimates.prefixCalls = 0
            assertTrue(requireNotNull(surface.keys).update(after))
            assertTrue("Read ${estimates.prefixCalls} prefixes", estimates.prefixCalls <= size / stride + 2)
            val survivors = (0 until size step stride).filter { it % 2 == 0 }
            val estimated = (120L + 36L + 8L) * (size / 2)
            val measuredSavings = survivors.size * (120L - 24L)
            val expected = estimated - 4L - measuredSavings
            assertEquals(expected, surface.totalContentExtent())
            assertEquals(36, surface.extentOf(stride))
            assertEquals(24, surface.extentOf(2 * stride))

            val last = survivors.last()
            val replaced = buildIntervalSnapshot(size) { if (it == last) -it.toLong() else after.idAt(it) }
            estimates.prefixCalls = 0
            assertTrue(requireNotNull(surface.keys).update(replaced))
            assertTrue("Read ${estimates.prefixCalls} prefixes at tail", estimates.prefixCalls <= 2)
            assertEquals(expected + 120 - 24, surface.totalContentExtent())
            surface.spliceInsertAt(0, 1)
            assertEquals(24, surface.extentOf(2 * stride + 1))
            assertEquals(120, surface.extentOf(stride + 1))
        }
    }

    @Test
    public fun millionRowsUseOnlyMeasuredRangeEndpointsAndLogarithmicSeekProbes() {
        val estimates = Estimates()
        val surface = ListExtentSurface(1_000_000, 4, estimates, true)
        repeat(10_000) { surface.observeMeasured(it, 1) }
        surface.observeMeasured(999_998, 24)
        estimates.prefixCalls = 0
        surface.spliceInsertAt(0, 1, 1)
        assertEquals(124L + 50_000L, surface.startOf(10_001))
        assertEquals(24, surface.extentOf(999_999))
        assertEquals(0, surface.firstIndexAt(123L))
        assertEquals(10_000, surface.firstIndexAt(50_123L))
        assertTrue("Read ${estimates.prefixCalls} prefixes", estimates.prefixCalls <= 64)
        assertEquals(0, estimates.scalarCalls)
    }

    private fun checkSteps(
        surface: ListExtentSurface,
        vararg sizes: Int,
    ) {
        var start = 0L
        assertEquals(sizes.size, surface.itemCount)
        for (index in sizes.indices) {
            assertEquals("start $index", start, surface.startOf(index))
            assertEquals("extent $index", sizes[index], surface.extentOf(index))
            assertEquals("first $index", index, surface.firstIndexAt(start))
            start += sizes[index] + surface.spacingPx
            assertEquals("last $index", index, surface.firstIndexAt(start - 1))
        }
        assertEquals(start - surface.spacingPx, surface.totalContentExtent())
    }

    private class Estimates(
        private val prefix: Boolean = true,
        private val missing: Int = -1,
        private val scalar: Int? = null,
    ) : ParchmentItemExtentProvider {
        var scalarCalls = 0
        var prefixCalls = 0

        override fun getItemExtent(
            position: Int,
            vertical: Boolean,
        ): Int {
            scalarCalls++
            return scalar ?: if (position % 2 == 0) 120 else 36
        }

        override fun getItemExtentPrefix(
            count: Int,
            vertical: Boolean,
        ): Long {
            prefixCalls++
            return if (!prefix || count == missing) -1L else 156L * (count / 2) + 120L * (count % 2)
        }
    }
}
