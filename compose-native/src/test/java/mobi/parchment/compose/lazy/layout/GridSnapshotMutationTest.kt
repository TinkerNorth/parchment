// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRange
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.buildIntervalSnapshot
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.createFakeLazyMeasureScope
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

public class GridSnapshotMutationTest {
    private val initial = (100L until 140L).toList()
    private val replaced = initial.map { if (it == 106L) 906L else it }
    private val swapped =
        initial.map {
            when (it) {
                106L -> 115L
                115L -> 106L
                else -> it
            }
        }

    @Test
    public fun regularGridRechecksInteriorSpansAfterReplacementAndTailEdits() {
        verifyGeometry(GridKind.VARIABLE)
    }

    @Test
    public fun masonryRechecksPackedRatiosAfterReplacementAndTailEdits() {
        verifyGeometry(GridKind.MASONRY)
    }

    @Test
    public fun justifiedRechecksRowDependenciesAfterReplacementAndTailEdits() {
        verifyGeometry(GridKind.JUSTIFIED)
    }

    private fun verifyGeometry(kind: GridKind) {
        for (next in listOf(replaced, replaced + 140L, swapped.dropLast(1) + listOf(140L, 139L), initial + 140L)) {
            val special = next[6]
            val expected = MutationGrid(kind).use { it.load(next, special) }
            MutationGrid(kind).use { grid ->
                grid.load(initial, if (special == 106L) null else special)
                assertEquals(expected, grid.load(next, special))
                assertEquals(expected, grid.measure())
                grid.scrollTo(30)
                assertEquals(expected, grid.scrollTo(0))
            }
        }
    }

    @Test
    public fun replacingOneMemberDiscardsTheMeasuredMaximumOfItsOffscreenBand() {
        for (kind in listOf(GridKind.UNIFORM, GridKind.VARIABLE)) {
            for (next in listOf(replaced, replaced + 140L, swapped, listOf(98L, 99L) + replaced)) {
                MutationGrid(kind, tall = 106L).use { grid ->
                    grid.load(initial)
                    grid.scrollTo(0, height = 96)
                    assertEquals(480, grid.bands.extentOf(3))
                    grid.load(next, height = 96)
                    assertEquals(96, grid.bands.extentOf(if (next.first() == 98L) 4 else 3))
                    val visible = grid.scrollTo(10, height = 96)
                    assertEquals(0, visible.first().offset.y)
                }
            }
        }
    }

    @Test
    public fun appendingToAPartialBandDropsOnlyItsMeasurement() {
        MutationGrid(GridKind.UNIFORM, tall = 106L).use { grid ->
            grid.load(initial.take(7))
            val bands = grid.bands
            assertEquals(480, bands.extentOf(3))
            grid.load(initial, height = 96)
            assertSame(bands, grid.bands)
            assertEquals(96, grid.bands.extentOf(3))
        }
    }

    @Test
    public fun completingTheBandBeingReadPreservesItsSignedEdgeAndMeasuresEachMemberOnce() {
        for (kind in listOf(GridKind.UNIFORM, GridKind.VARIABLE)) {
            for (height in listOf(40, 480, 640)) {
                for (count in listOf(8, 10, 27)) {
                    verifyPartialBand(kind, height, count)
                }
            }
        }
    }

    private fun verifyPartialBand(
        kind: GridKind,
        height: Int,
        count: Int,
    ) {
        MutationGrid(kind, tall = 106L).use { grid ->
            grid.memberHeight = height
            grid.load(initial.take(7), height = 96)
            grid.scrollTo(6, height = 96)
            grid.state.scrollEngine.setOffsetSilently(488L)
            val before = grid.measure(96).single()
            assertEquals(-200, before.offset.y)
            val next = initial.take(count)
            val visible = grid.load(next, height = 96)
            assertEquals(before, visible.first())
            assertEquals(listOf(6, 7), grid.measured)
            assertEquals(maxOf(height, 480), grid.bands.extentOf(3))
            assertEquals(visible, grid.measure(96))
            grid.scrollTo(0, height = 96)
            grid.load(next.map { if (it == 107L) 907L else it }, height = 96)
            assertEquals(96, grid.bands.extentOf(3))
        }
    }

    @Test
    public fun coldStartInsideATallTailUsesItsMeasuredHeightBeforeClamping() {
        val state = ParchmentState(initialFirstVisibleItemIndex = 6, initialFirstVisibleItemScrollOffset = 200)
        MutationGrid(GridKind.VARIABLE, tall = 106L, state = state).use { grid ->
            grid.prefetch()
            val first = grid.load(initial.take(7), height = 96).single()
            assertEquals(-200, first.offset.y)
            assertEquals(listOf(6), grid.measured)
            assertEquals(first, grid.load(initial, height = 96).first())
            assertEquals(ParchmentWorkingRange(8, 9, 1), grid.range)
        }
    }

    @Test
    public fun tallerNewMemberDoesNotShiftAReaderNearTheTopOfTheBand() {
        MutationGrid(GridKind.UNIFORM, tall = 106L).use { grid ->
            grid.memberHeight = 640
            grid.load(initial.take(7), height = 96)
            grid.scrollTo(6, height = 96)
            grid.state.scrollEngine.setOffsetSilently(300L)
            val first = grid.measure(96).single()
            assertEquals(-12, first.offset.y)
            assertEquals(first, grid.load(initial, height = 96).first())
            assertEquals(listOf(6, 7), grid.measured)
        }
    }

    @Test
    public fun completingTheVisibleTailKeepsTheReaderInThePrecedingBand() {
        for (fold in listOf(false, true)) {
            MutationGrid(GridKind.UNIFORM, tall = 106L).use { grid ->
                grid.load(initial.take(7), height = 400)
                grid.state.scrollEngine.setOffsetSilently(210L)
                val first = grid.measure(400).first()
                assertEquals(104L, first.key)
                assertEquals(-18, first.offset.y)
                if (fold) grid.fold()
                val after = grid.load(initial.take(8), height = 400).first()
                assertEquals(first.key, after.key)
                assertEquals(first.offset.y, after.offset.y)
                assertEquals(listOf(4, 5, 6, 7), grid.measured.sorted())
                assertEquals(210L, grid.state.scrollOffsetPixels)
            }
        }
    }

    @Test
    public fun changingTheHingeAndExtendingTheBandKeepsTheTallMemberInView() {
        MutationGrid(GridKind.VARIABLE, tall = 106L).use { grid ->
            grid.load(initial.take(7), height = 96)
            grid.scrollTo(6, height = 96)
            grid.state.scrollEngine.setOffsetSilently(488L)
            grid.measure(96)
            grid.fold()
            val visible = grid.load(initial, height = 96)
            assertEquals(106L, visible.first().key)
            assertEquals(-200, visible.first().offset.y)
            assertEquals(80, visible.first().size.width)
            assertEquals(92, visible.last().size.width)
            assertEquals(listOf(6, 7), grid.measured)
            assertEquals(visible, grid.measure(96))
        }
    }

    @Test
    public fun offsetPastTheTargetBandDoesNotMeasureTheInterveningDataset() {
        val state = ParchmentState(6, Int.MAX_VALUE)
        MutationGrid(GridKind.UNIFORM, state = state).use { grid ->
            grid.loadLazy(1_000_000)
            assertEquals(999_988, state.firstVisibleItemIndex)
            assertTrue(grid.measured.size < 20)
            assertTrue(grid.keys < 100)
        }
    }

    @Test
    public fun insertingABannerBeforeATallFooterDropsTheOldSharedBand() {
        MutationGrid(GridKind.VARIABLE, tall = 107L).use { grid ->
            grid.load(initial.take(8))
            assertEquals(480, grid.bands.extentOf(3))
            grid.load(initial.take(7) + listOf(906L, 107L), specialKey = 906L, height = 96)
            assertEquals(96, grid.bands.extentOf(3))
        }
    }

    @Test
    public fun tailEvictionCanRemoveOnlyTheTallMemberOfABand() {
        MutationGrid(GridKind.UNIFORM, tall = 107L).use { grid ->
            grid.load(initial.take(10))
            val bands = grid.bands
            assertEquals(480, bands.extentOf(3))
            grid.load(listOf(98L, 99L) + initial.take(7), height = 96)
            assertSame(bands, grid.bands)
            assertEquals(96, grid.bands.extentOf(4))
        }
    }

    @Test
    public fun justifiedAppendRevalidatesLookaheadBeyondTheLastPackedTile() {
        val next = replaced + 140L
        val expected = MutationGrid(GridKind.JUSTIFIED).use { it.load(next, 906L) }
        MutationGrid(GridKind.JUSTIFIED).use { grid ->
            val short = grid.load(initial, height = 192)
            assertTrue(short.last().index < 6)
            assertTrue(grid.lookups > 6)
            assertEquals(expected, grid.load(next, 906L))
        }
    }

    @Test
    public fun changedRatioReplacesStationarySpatialPrefetch() {
        MutationGrid(GridKind.MASONRY).use { grid ->
            grid.prefetch()
            grid.load(initial, height = 288)
            assertEquals(ParchmentWorkingRange(6, 7, 1), grid.range)
            val changed = initial.map { if (it == 102L) 902L else it }
            grid.load(changed + 140L, specialKey = 902L, height = 288)
            assertEquals(ParchmentWorkingRange(5, 6, 1), grid.range)
        }
    }

    @Test
    public fun alignedPrependAndAppendKeepCompleteMeasuredBandsAcrossFurtherEdits() {
        MutationGrid(GridKind.UNIFORM, tall = 106L).use { grid ->
            grid.load(initial)
            val bands = grid.bands
            val head = listOf(98L, 99L)
            grid.load(head + initial, height = 96)
            assertSame(bands, grid.bands)
            assertEquals(480, bands.extentOf(4))
            grid.load(head + initial + 140L, height = 96)
            assertSame(bands, grid.bands)
            assertEquals(480, bands.extentOf(4))
            grid.load(head + replaced + 140L, height = 96)
            assertEquals(96, grid.bands.extentOf(4))
        }
    }

    @Test
    public fun unchangedFramesAndAppendingToALargeLazyDatasetOnlyReadCachedGeometry() {
        for (kind in GridKind.entries) {
            MutationGrid(kind).use { grid ->
                val count = if (kind == GridKind.VARIABLE) 100_000 else 1_000_000
                grid.loadLazy(count)
                val cold = grid.lookups
                grid.measure()
                assertEquals(cold, grid.lookups)
                grid.loadLazy(count + 20)
                assertTrue(grid.keys < 100)
                assertTrue(grid.lookups - cold <= cold + 20)
            }
        }
    }
}

private enum class GridKind {
    UNIFORM,
    VARIABLE,
    MASONRY,
    JUSTIFIED,
}

private class MutationGrid(
    kind: GridKind,
    private val tall: Long? = null,
    val state: ParchmentState = ParchmentState(),
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val provider = mutableStateOf(PatternItemProvider.collect {})
    private var special: Long? = null
    var lookups = 0
    var keys = 0
    private val spans = GridSpanSizeLookup { index, lanes -> if (isSpecial(index)) lanes else 1 }
    private val ratios = ItemAspectRatios { index -> if (isSpecial(index)) 0.5f else 1f }
    private val regular = GridLayoutController(state, provider, scope, null)
    private val controller =
        when (kind) {
            GridKind.UNIFORM, GridKind.VARIABLE -> {
                val lookup = if (kind == GridKind.VARIABLE) spans else null
                val config = GridLayoutConfig(2, 0, 0, 0, lookup, PaddingValues())
                regular.sync(config, GridLayoutFlags(animationsDisabled = true))
                regular
            }
            GridKind.MASONRY, GridKind.JUSTIFIED -> {
                val spatial = SpatialGridController(state, provider, scope, null)
                spatial.sync(
                    SpatialGridConfig(kind == GridKind.MASONRY, ratios, 2, 96, 0, 0),
                    SpatialGridFlags(PaddingValues(), false, false, false, true),
                )
                spatial
            }
        }
    var memberHeight = 96
    val measured = mutableListOf<Int>()
    private val measureScope =
        createFakeLazyMeasureScope(LayoutDirection.Ltr) {
            measured.add(it)
            when (provider.value.idAt(it)) {
                tall -> 480
                107L -> memberHeight
                else -> 96
            }
        }

    val bands get() = checkNotNull(regular.currentBandExtents)
    val range get() = controller.prefetcher.currentWorkingRange

    fun prefetch() {
        state.prefetchConfig = ParchmentPrefetchConfig.Default
    }

    fun fold() {
        val bounds = ParchmentHingeBounds(80, 0, 100, 96, isVerticalHinge = true, isSeparating = true)
        val config = GridLayoutConfig(2, 0, 0, 0, spans, PaddingValues()).withHingeBounds(bounds)
        regular.sync(config, GridLayoutFlags(animationsDisabled = true))
    }

    init {
        state.prefetchConfig = ParchmentPrefetchConfig.Disabled
        state.attach(controller, controller)
    }

    private fun isSpecial(index: Int): Boolean {
        lookups++
        return special != null && provider.value.idAt(index) == special
    }

    fun load(
        ids: List<Long>,
        specialKey: Long? = null,
        height: Int = 576,
    ): List<ParchmentItemInfo> {
        special = specialKey
        val data = buildIntervalSnapshot(ids.size, ids::get)
        provider.value = PatternItemProvider.collect { snapshot(data) { _ -> } }
        return measure(height)
    }

    private fun countKey(index: Int): Long {
        keys++
        return index.toLong()
    }

    fun loadLazy(count: Int) {
        provider.value =
            PatternItemProvider.collect {
                items(count, key = ::countKey) { _ -> }
            }
        measure()
    }

    fun scrollTo(
        target: Int,
        height: Int = 576,
    ): List<ParchmentItemInfo> {
        state.scrollEngine.setOffsetSilently(checkNotNull(controller.scrollOffsetForItem(target, 0)))
        return measure(height)
    }

    fun measure(height: Int = 576): List<ParchmentItemInfo> {
        measured.clear()
        with(controller) { measureScope.measure(Constraints.fixed(192, height)) }.placeChildren()
        return state.layoutInfo.visibleItemsInfo
    }

    override fun close() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}
