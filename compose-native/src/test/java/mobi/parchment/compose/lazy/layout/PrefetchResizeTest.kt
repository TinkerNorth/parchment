// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRange
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.ParchmentPrefetcher
import mobi.parchment.compose.lazy.internal.core.PrefetchWindow
import mobi.parchment.compose.lazy.internal.layout.BaseParchmentLayoutController
import mobi.parchment.compose.lazy.internal.layout.CarouselItemInfoStore
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.MaskedCarouselItemProvider
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Test

public class PrefetchResizeTest {
    @Test
    public fun stationaryListTracksBothEdgesOfAResize() {
        for (axis in Orientation.entries) checkResize(Surface.LIST, axis)
    }

    @Test
    public fun stationaryGridTracksBothEdgesOfAResize() {
        checkResize(Surface.GRID, Orientation.Vertical)
    }

    @Test
    public fun stationaryCarouselTracksBothEdgesOfAResize() {
        for (axis in Orientation.entries) checkResize(Surface.CAROUSEL, axis)
    }

    private fun checkResize(
        surface: Surface,
        axis: Orientation,
    ) {
        Host(surface, axis).use {
            it.measure(100)
            it.assertRange(1, 2)
            it.measure(200)
            it.assertRange(2, 3)
            it.measure(100)
            it.assertRange(1, 2)
            it.measure(800)
            it.assertEmpty()
            it.measure(100)
            it.assertRange(1, 2)
            assertEquals(listOf(1, 2, 3, 1, 1, 2), it.entered)
        }
    }

    @Test
    public fun remeasuringChangedRowsAndCountsRefreshesTheSameViewport() {
        Host(Surface.LIST, Orientation.Vertical).use {
            it.measure(117)
            it.assertRange(2, 3)
            it.rowHeight = 50
            it.measure(117)
            it.assertRange(3, 4)
            it.rowHeight = 100
            it.measure(117)
            it.assertRange(2, 3)
            it.count.intValue = 1
            it.measure(117)
            it.assertEmpty()
            it.count.intValue = 8
            it.measure(117)
            it.assertRange(2, 3)
        }
    }

    @Test
    public fun aLookaheadLargerThanTheRemainingIndicesStopsAtTheTail() {
        Host(Surface.LIST, Orientation.Vertical).use {
            val observer = it.state.prefetchConfig.workingRangeObserver
            it.state.prefetchConfig = ParchmentPrefetchConfig(Int.MAX_VALUE, observer)
            it.measure(200)
            it.assertRange(2, 7)
        }
    }

    @Test
    public fun anAppendAndJumpUseTheSameDirectionAsAnImmediateJump() {
        for (surface in Surface.entries) {
            Host(surface, Orientation.Vertical).use {
                it.count.intValue = 18
                it.measure(100)
                it.jump(9)
                it.assertRange(10, 11)
                it.count.intValue++
                it.jump(4)
                it.assertRange(2, 3, -1)
                it.measure(100)
                it.assertRange(2, 3, -1)
                it.jump(3)
                it.assertRange(1, 2, -1)
                it.count.intValue++
                it.jump(9)
                it.assertRange(10, 11)
                it.measure(100)
                it.assertRange(10, 11)
            }
        }
    }

    @Test
    public fun aDeferredJumpWithinOneRowUsesTheResolvedOffset() {
        Host(Surface.LIST, Orientation.Vertical).use {
            it.measure(100)
            it.jump(4, 80)
            it.assertRange(6, 7)
            it.count.intValue++
            it.jump(4, 20)
            it.assertRange(2, 3, -1)
            it.measure(100)
            it.assertRange(2, 3, -1)
        }
    }

    @Test
    public fun aPageResizeDoesNotReverseAJumpTowardAnEarlierIndex() {
        Host(Surface.PAGER, Orientation.Horizontal).use {
            it.measure(100)
            it.jump(5)
            it.assertRange(6, 7)
            it.count.intValue++
            it.jump(3, main = 200)
            assertEquals(600L, it.state.scrollOffsetPixels)
            it.assertRange(1, 2, -1)
            it.count.intValue++
            it.jump(3, main = 300)
            it.assertRange(1, 2, -1)
            it.measure(300)
            it.assertRange(1, 2, -1)
            it.jump(4, main = 300)
            it.assertRange(5, 6)
        }
    }

    @Test
    public fun stationaryPagerResumesAfterInspection() {
        for (axis in Orientation.entries) checkInspection(Surface.PAGER, axis)
    }

    @Test
    public fun stationaryListGridAndCarouselResumeAfterInspection() {
        for (surface in listOf(Surface.LIST, Surface.GRID, Surface.CAROUSEL)) {
            checkInspection(surface, Orientation.Vertical)
        }
    }

    private fun checkInspection(
        surface: Surface,
        axis: Orientation,
    ) {
        Host(surface, axis).use {
            it.measure(100)
            it.assertRange(1, 2)
            it.measure(100, inspection = true)
            it.assertEmpty()
            it.measure(100)
            it.assertRange(1, 2)
            it.measure(100, cross = 200)
            it.measure(100, cross = 200)
            it.assertRange(1, 2)
            assertEquals(listOf(1, 2, 1, 2), it.entered)
        }
    }

    @Test
    public fun disablingLookaheadNotifiesTheObserverAndReenablingSeedsAtRest() {
        Host(Surface.LIST, Orientation.Vertical).use {
            it.measure(100)
            it.assertRange(1, 2)
            val config = it.state.prefetchConfig
            it.state.prefetchConfig = ParchmentPrefetchConfig.Disabled
            it.measure(100)
            it.assertEmpty()
            it.state.prefetchConfig = config
            it.measure(100)
            it.assertRange(1, 2)
        }
    }

    @Test
    public fun premeasurementsAreReplacedOnlyWhenTheirBoundsChange() {
        for (bounded in listOf(true, false)) {
            val prefetcher = ParchmentPrefetcher()
            val requested = mutableListOf<Constraints>()
            val window = PrefetchWindow(0, 0, 0, 8)

            fun measure(
                width: Int,
                height: Int,
            ) {
                prefetcher.onMeasure(width, height, bounded, layoutChanged = false)
                prefetcher.update(window) {
                    val constraints = if (bounded) Constraints.fixed(width, height) else Constraints.fixedWidth(width)
                    requested += constraints
                    constraints
                }
            }
            measure(100, 100)
            assertEquals(2, requested.size)
            measure(100, 200)
            assertEquals(if (bounded) 4 else 2, requested.size)
            measure(150, 200)
            measure(150, 200)
            assertEquals(if (bounded) 6 else 4, requested.size)
            assertEquals(150, requested.last().maxWidth)
            assertEquals(if (bounded) 200 else Constraints.Infinity, requested.last().maxHeight)
        }
    }

    @Test
    public fun stationaryCountChangesKeepDirectionAndReuseOverlappingRequests() {
        val prefetcher = ParchmentPrefetcher()
        val requested = mutableListOf<Int>()

        fun update(
            delta: Long,
            count: Int,
        ) {
            val window = PrefetchWindow(delta, 4, 5, 10)
            prefetcher.update(window, ParchmentPrefetchConfig(count)) {
                requested += it
                null
            }
        }
        update(-1L, 2)
        update(0L, 1)
        assertEquals(ParchmentWorkingRange(3, 3, -1), prefetcher.currentWorkingRange)
        update(0L, 3)
        assertEquals(ParchmentWorkingRange(1, 3, -1), prefetcher.currentWorkingRange)
        assertEquals(listOf(2, 3, 1, 2), requested)
    }

    @Test
    public fun replacingAnObserverTransfersTheCurrentRangeWithoutNewRequests() {
        val prefetcher = ParchmentPrefetcher()
        val requested = mutableListOf<Int>()
        val events = mutableListOf<String>()
        for (name in listOf("a", "b")) {
            val config =
                ParchmentPrefetchConfig(2) { entered, exited, _ ->
                    events += "$name +${entered.sorted()} -${exited.sorted()}"
                }
            prefetcher.update(PrefetchWindow(0, 0, 0, 10, initialBind = true), config) {
                requested += it
                null
            }
        }
        prefetcher.cancelAll()
        assertEquals(listOf(1, 2), requested)
        assertEquals(listOf("a +[1, 2] -[]", "a +[] -[1, 2]", "b +[1, 2] -[]", "b +[] -[1, 2]"), events)
    }

    private enum class Surface { LIST, GRID, CAROUSEL, PAGER, PATTERN, SPATIAL }

    private class Host(
        surface: Surface,
        private val axis: Orientation,
    ) : AutoCloseable {
        val state = ParchmentState()
        val entered = mutableListOf<Int>()
        private val active = mutableSetOf<Int>()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        private val vertical = axis == Orientation.Vertical
        var rowHeight = 100
        val count = mutableIntStateOf(8)
        private val measureScope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical) { rowHeight }
        private val tiles =
            derivedStateOf { PatternItemProvider.collect { items(count.intValue, key = { it.toLong() }) {} } }
        private val pattern = parchmentPattern(axis) { group(GridPatternItemDefinition(0, 0, 1, 1)) }
        private val ratios = ItemAspectRatios { 1f }
        private val options = ParchmentCarouselOptions(axis)
        private val extent = ParchmentItemExtentProvider { _, _ -> rowHeight }
        private val controller: BaseParchmentLayoutController =
            when (surface) {
                Surface.LIST -> {
                    val tracker = StickyPinTracker()
                    val rows =
                        derivedStateOf {
                            ListItemProvider.collect(tracker) { items(count.intValue, key = { it.toLong() }) {} }
                        }
                    ListLayoutController(state, rows, tracker, scope, null)
                }
                Surface.GRID -> GridLayoutController(state, tiles, scope, null)
                Surface.CAROUSEL -> {
                    val store = CarouselItemInfoStore()
                    val cards =
                        derivedStateOf {
                            MaskedCarouselItemProvider(tiles.value, RectangleShape, options, store, state.pinnedItems)
                        }
                    CarouselLayoutController(state, cards, scope, null, store)
                }
                Surface.PAGER -> PagerLayoutController(state, tiles, scope, null)
                Surface.PATTERN -> PatternLayoutController(state, tiles, scope, null)
                Surface.SPATIAL -> SpatialGridController(state, tiles, scope, null)
            }

        init {
            state.attach(controller, controller)
            state.prefetchConfig =
                ParchmentPrefetchConfig(2) { added, removed, _ ->
                    for (index in removed) check(active.remove(index))
                    for (index in added) check(active.add(index))
                    entered.addAll(added.sorted())
                }
        }

        fun jump(
            index: Int,
            offset: Int = 0,
            main: Int = 100,
        ) {
            state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement { measure(main) })
            runBlocking { state.scrollToItem(index, offset) }
            assertEquals(index, state.firstVisibleItemIndex)
        }

        fun measure(
            main: Int,
            cross: Int = 100,
            inspection: Boolean = false,
        ) {
            val padding = PaddingValues()
            when (controller) {
                is ListLayoutController -> {
                    val config = ListLayoutConfig(axis, 0, extent, 0, padding, ListLayoutFlags(false))
                    controller.sync(config, false, inspection, true)
                }
                is GridLayoutController -> {
                    val flags = GridLayoutFlags(isInspection = inspection, animationsDisabled = true)
                    controller.sync(GridLayoutConfig(1, 0, 0, 0, null, padding), flags)
                }
                is CarouselLayoutController -> {
                    val preset = ParchmentCarouselPreset.UNCONTAINED
                    controller.sync(CarouselLayoutConfig(preset, 100, 0, 0, inspection, true).withOptions(options))
                }
                is PatternLayoutController -> {
                    val flags = PatternLayoutFlags(true, true)
                    controller.sync(PatternLayoutConfig(pattern, 0, 1f, padding, flags), inspection, true)
                }
                is SpatialGridController -> {
                    val flags = SpatialGridFlags(padding, true, true, inspection, true)
                    controller.sync(SpatialGridConfig(true, ratios, 1, 100, 0, 0), flags)
                }
                is PagerLayoutController -> {
                    controller.sync(PagerLayoutConfig(axis, false, 0, padding, inspection), true)
                }
            }
            val bounds = if (vertical) Constraints.fixed(cross, main) else Constraints.fixed(main, cross)
            with(controller) { measureScope.measure(bounds) }.placeChildren()
        }

        fun assertRange(
            first: Int,
            last: Int,
            direction: Int = 1,
        ) {
            val expected = ParchmentWorkingRange(first, last, direction)
            assertEquals(controller.javaClass.simpleName, expected, controller.prefetcher.currentWorkingRange)
            assertEquals((first..last).toSet(), active)
        }

        fun assertEmpty() {
            assertEquals(ParchmentWorkingRange.Empty, controller.prefetcher.currentWorkingRange)
            assertEquals(emptySet<Int>(), active)
        }

        override fun close() {
            try {
                controller.dispose()
                assertEmpty()
            } finally {
                state.detach(controller)
                scope.cancel()
            }
        }
    }
}
