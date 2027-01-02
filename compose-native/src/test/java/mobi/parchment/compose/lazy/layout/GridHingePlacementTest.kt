// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRange
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.createFakeLazyMeasureScope
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import mobi.parchment.widget.foldable.HingeSpanPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

public class GridHingePlacementTest {
    @Test
    public fun fullBannersUsePhysicalPanesAndLogicalColumnsWhenDirectionChanges() {
        val lookup = PaneBanners()
        HingeGrid(3, lookup).use { grid ->
            grid.lanes = 6
            grid.padding = PaddingValues(start = 10.dp, end = 30.dp)
            grid.hinge = book(170, 190)
            grid.measure(LayoutDirection.Ltr, width = 540)
            grid.assertBounds(0, 10, 170)
            grid.assertBounds(1, 190, 510)
            grid.assertBounds(2, 10, 510)
            grid.assertCell(0, row = 0, column = 0, span = 2)
            grid.assertCell(1, row = 0, column = 2, span = 4)
            grid.assertCell(2, row = 1, column = 0, span = 6)
            assertEquals(2, grid.controller.lineCount)

            grid.measure(LayoutDirection.Rtl, width = 540)
            grid.assertBounds(0, 30, 170)
            grid.assertBounds(1, 190, 530)
            grid.assertBounds(2, 30, 530)
            grid.assertCell(0, row = 0, column = 4, span = 2)
            grid.assertCell(1, row = 1, column = 0, span = 4)
            grid.assertCell(2, row = 2, column = 0, span = 6)
            assertEquals(3, grid.controller.lineCount)
            assertEquals(6, lookup.policyReads)
        }
    }

    @Test
    public fun symmetricCreaseStillRequiresRepackingWhenDirectionChanges() {
        HingeGrid(3, PaneBanners()).use { grid ->
            grid.hinge = book(250, 250)
            grid.measure(LayoutDirection.Ltr)
            grid.assertCell(0, row = 0, column = 0, span = 2)
            grid.measure(LayoutDirection.Rtl)
            grid.assertCell(0, row = 0, column = 2, span = 2)
            grid.assertBounds(0, 0, 250)
            grid.assertBounds(1, 250, 500)
        }
    }

    @Test
    public fun movingAndRemovingTheHingeRefreshesSpansAndMeasuredBands() {
        val lookup = PaneBanners()
        HingeGrid(3, lookup).use { grid ->
            grid.hinge = book(120, 140)
            grid.measure()
            val bands = grid.controller.currentBandExtents
            grid.hinge = book(120, 140)
            grid.measure()
            assertSame(bands, grid.controller.currentBandExtents)
            assertEquals(3, lookup.policyReads)
            grid.assertBounds(0, 0, 120)
            grid.assertCell(0, row = 0, column = 0, span = 1)

            grid.hinge = book(124, 144)
            grid.measure()
            assertNotSame(bands, grid.controller.currentBandExtents)
            grid.assertBounds(0, 0, 124)
            grid.assertCell(0, row = 0, column = 0, span = 1)

            grid.hinge = book(320, 340)
            grid.measure()
            grid.assertBounds(0, 0, 320)
            grid.assertCell(0, row = 0, column = 0, span = 3)
            grid.assertCell(1, row = 0, column = 3, span = 1)

            val reads = lookup.policyReads
            grid.hinge = ParchmentHingeBounds.None
            grid.measure()
            grid.assertBounds(0, 0, 500)
            grid.assertCell(1, row = 1, column = 0, span = 4)
            assertEquals(3, grid.controller.lineCount)
            assertEquals(reads, lookup.policyReads)
        }
    }

    @Test
    public fun adaptiveColumnsResolveTheSplitAfterPaddingAndResize() {
        for (direction in LayoutDirection.entries) {
            val lookup = PaneBanners()
            HingeGrid(3, lookup).use { grid ->
                grid.minLanePx = 100
                grid.hinge = book(200, 220)
                grid.padding = PaddingValues.Absolute(left = 50.dp, right = 10.dp)
                grid.measure(direction, width = 520)
                grid.assertBounds(0, 50, 200)
                assertEquals(4, grid.controller.breadthUnits)
                assertEquals(1, grid.controller.collectionItemInfo(0).columnSpan)

                grid.padding = PaddingValues.Absolute(left = 10.dp, right = 50.dp)
                grid.measure(direction, width = 520)
                grid.assertBounds(0, 10, 200)
                assertEquals(2, grid.controller.collectionItemInfo(0).columnSpan)

                grid.measure(direction, width = 360)
                grid.assertBounds(1, 220, 310)
                assertEquals(2, grid.controller.breadthUnits)
                assertEquals(1, grid.controller.collectionItemInfo(0).columnSpan)

                val reads = lookup.policyReads
                grid.measure(direction, width = 240)
                assertEquals(1, grid.controller.breadthUnits)
                grid.assertBounds(0, 10, 190)
                assertEquals(reads, lookup.policyReads)
            }
        }
    }

    @Test
    public fun defaultPolicyKeepsPartialAndFullSpansAcrossTheFold() {
        val lookup = GridSpanSizeLookup { position, lanes -> if (position == 2) lanes else position + 1 }
        for (direction in LayoutDirection.entries) {
            HingeGrid(3, lookup).use { grid ->
                grid.hinge = book(240, 260)
                grid.measure(direction)
                grid.assertBounds(1, 124, 376)
                grid.assertBounds(2, 0, 500)
                grid.assertCell(1, row = 0, column = 1, span = 2)
                grid.assertCell(2, row = 1, column = 0, span = 4)
            }
        }
    }

    @Test
    public fun narrowPanesShareTheirLastPixelWithoutPlacingInsideTheHinge() {
        for (direction in LayoutDirection.entries) {
            for (reverse in listOf(false, true)) {
                HingeGrid(6, null).use { grid ->
                    grid.lanes = 6
                    grid.gap = Int.MAX_VALUE
                    grid.hinge = book(2, 4)
                    grid.measure(direction, width = 48, reverse = reverse)
                    assertEquals(6, grid.items.size)
                    grid.assertInsidePanes(width = 48)
                    grid.gap = 0
                    grid.hinge = book(1, 3)
                    grid.measure(direction, width = 4, reverse = reverse)
                    assertEquals(listOf(0, 0, 0, 3, 3, 3), grid.items.map { it.offset.x }.sorted())
                    assertTrue(grid.items.all { it.size.width == 1 })
                }
            }
        }
    }

    @Test
    public fun oversizedCrossingSpanAndTrailingPixelStayInBounds() {
        val lookup = GridSpanSizeLookup { index, lanes -> if (index == 0) lanes - 1 else 1 }
        HingeGrid(2, lookup).use { grid ->
            grid.lanes = 50_000
            grid.gap = 50_000
            grid.hinge = book(539, 541)
            grid.measure(LayoutDirection.Ltr, width = 1080)
            grid.assertBounds(0, 0, 1080)
            grid.assertBounds(1, 1079, 1080)
            grid.measure(LayoutDirection.Rtl, width = 1080)
            grid.assertBounds(0, 0, 1080)
            grid.assertBounds(1, 0, 1)
        }
    }

    @Test
    public fun appendRechecksCachedPoliciesAndPrependRebuildsWithTheSameSplit() {
        val lookup = PaneBanners()
        HingeGrid(3, lookup).use { grid ->
            grid.hinge = book(120, 140)
            grid.measure()
            val bands = grid.controller.currentBandExtents
            grid.replaceItems(0, 6)
            grid.measure()
            assertSame(bands, grid.controller.currentBandExtents)
            assertEquals(9, lookup.policyReads)
            grid.measure()
            assertEquals(9, lookup.policyReads)
            grid.assertBounds(4, 140, 500)
            grid.replaceItems(-3, 9)
            grid.measure()
            grid.assertBounds(0, 0, 120)
            grid.assertBounds(1, 140, 500)
            grid.assertCell(3, row = 2, column = 0, span = 1)
            assertEquals(6, grid.controller.lineCount)
        }
    }

    @Test
    public fun appendingAndChangingOnlyTheHingePolicyRepacksTheExistingBand() {
        val lookup = PaneBanners()
        HingeGrid(6, lookup).use { grid ->
            grid.hinge = book(120, 140)
            grid.measure()
            grid.assertBounds(0, 0, 120)
            lookup.firstCrossesHinge = true
            grid.replaceItems(0, 7)
            grid.measure()
            grid.assertBounds(0, 0, 500)
            grid.assertCell(1, row = 1, column = 1, span = 3)
        }
    }

    @Test
    public fun stationaryPrefetchFollowsTheRepackedFirstBand() {
        HingeGrid(6, PaneBanners()).use { grid ->
            grid.measure(height = 40)
            assertEquals(ParchmentWorkingRange(1, 2, 1), grid.controller.prefetcher.currentWorkingRange)
            grid.hinge = book(180, 200)
            grid.measure(height = 40)
            assertEquals(listOf(0, 1), grid.items.map { it.index })
            assertEquals(ParchmentWorkingRange(2, 3, 1), grid.controller.prefetcher.currentWorkingRange)
            grid.measure(height = 120)
            grid.assertBounds(2, 0, 500)
            grid.assertBounds(3, 0, 180)
            grid.lookup = GridSpanSizeLookup { _, lanes -> lanes }
            grid.measure(height = 40)
            assertEquals(ParchmentWorkingRange(1, 2, 1), grid.controller.prefetcher.currentWorkingRange)
            grid.lookup = PaneBanners()
            grid.measure(height = 40)
            assertEquals(ParchmentWorkingRange(2, 3, 1), grid.controller.prefetcher.currentWorkingRange)
            grid.hinge = ParchmentHingeBounds.None
            grid.measure(height = 40)
            assertEquals(ParchmentWorkingRange(1, 2, 1), grid.controller.prefetcher.currentWorkingRange)
        }
    }

    private fun book(
        left: Int,
        right: Int,
    ): ParchmentHingeBounds = ParchmentHingeBounds(left, 0, right, 600, isVerticalHinge = true, isSeparating = true)
}

private class PaneBanners : GridSpanSizeLookup {
    var firstCrossesHinge = false
    var policyReads = 0
        private set

    override fun getSpanSize(
        position: Int,
        laneCount: Int,
    ): Int = laneCount

    override fun getHingeSpanPolicy(
        position: Int,
        laneCount: Int,
    ): HingeSpanPolicy {
        policyReads++
        if (position == 0 && firstCrossesHinge) return HingeSpanPolicy.SPAN_ACROSS
        return when (position % 3) {
            0 -> HingeSpanPolicy.LEFT_PANE_ONLY
            1 -> HingeSpanPolicy.RIGHT_PANE_ONLY
            else -> HingeSpanPolicy.SPAN_ACROSS
        }
    }
}

private class HingeGrid(
    count: Int,
    var lookup: GridSpanSizeLookup?,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val state = ParchmentState()
    private val provider = mutableStateOf(itemsFrom(0, count))
    val controller = GridLayoutController(state, provider, scope, graphicsContext = null)
    val items: List<ParchmentItemInfo>
        get() = state.layoutInfo.visibleItemsInfo
    var lanes = 4
    var minLanePx = 0
    var gap = 8
    var padding = PaddingValues(0.dp)
    var hinge = ParchmentHingeBounds.None

    init {
        state.attach(controller, controller)
    }

    private fun itemsFrom(
        firstKey: Long,
        count: Int,
    ): PatternItemProvider = PatternItemProvider.collect { items(count, key = { firstKey + it }) { _ -> } }

    fun replaceItems(
        firstKey: Long,
        count: Int,
    ) {
        provider.value = itemsFrom(firstKey, count)
    }

    fun measure(
        direction: LayoutDirection = LayoutDirection.Ltr,
        width: Int = 500,
        height: Int = 200,
        reverse: Boolean = false,
    ) {
        val config = GridLayoutConfig(lanes, minLanePx, gap, 0, lookup, padding).withHingeBounds(hinge)
        controller.sync(config, GridLayoutFlags(reverseLayout = reverse, animationsDisabled = true))
        val measureScope = createFakeLazyMeasureScope(direction) { 40 }
        with(controller) { measureScope.measure(Constraints.fixed(width, height)) }.placeChildren()
    }

    fun assertInsidePanes(width: Int) {
        for (item in items) {
            val left = item.offset.x
            val right = left + item.size.width
            assertTrue(left >= 0 && right <= width && right > left)
            assertTrue(right <= hinge.leftPx || left >= hinge.rightPx)
        }
    }

    fun assertBounds(
        index: Int,
        left: Int,
        right: Int,
    ) {
        val item = items.single { it.index == index }
        assertEquals(left, item.offset.x)
        assertEquals(right, item.offset.x + item.size.width)
    }

    fun assertCell(
        index: Int,
        row: Int,
        column: Int,
        span: Int,
    ) {
        val cell = controller.collectionItemInfo(index)
        assertEquals(row, cell.rowIndex)
        assertEquals(column, cell.columnIndex)
        assertEquals(span, cell.columnSpan)
    }

    override fun close() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}
