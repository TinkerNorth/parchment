// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.layout.BaseParchmentLayoutController
import mobi.parchment.compose.lazy.internal.layout.CarouselItemInfoStore
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.MaskedCarouselItemProvider
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

public class ItemPlacementRebaseTest {
    @Test
    public fun circularModeChangesKeepTheSameKeyInPlace() {
        forEachSurface {
            measure(true)
            measure(false)
            assertStationary()
            measure(true)
            assertStationary()
            assertScroll()
        }
    }

    @Test
    public fun shrinkingCircularGeometryPastTheOldCenterKeepsTheAnchorVisible() {
        forEachSurface {
            measure(true)
            measure(true, 179)
            assertStationary()
        }
    }

    @Test
    public fun onePixelResizeWithNewCarouselProviderKeepsTheAnchorVisible() {
        for (axis in Orientation.entries) {
            Host(Surface.CAROUSEL, axis, LayoutDirection.Ltr).use {
                it.measure(true)
                it.measure(true, 359)
                it.assertStationary()
            }
        }
    }

    @Test
    public fun shrinkingFiniteItemsAtTheTailDoesNotAnimateTheBoundsCorrection() {
        forEachSurface(index = 4095) {
            measure(false)
            measure(false, 359)
            assertStationary()
        }
    }

    @Test
    public fun reorderingVisibleKeysStillAnimatesPlacement() {
        forEachSurface {
            measure(false, cells = 3)
            val before = target(2L)
            swapNeighbors()
            measure(false, cells = 3)
            val after = target(2L)
            assertNotEquals(before, after)
            assertEquals(before, placed(2L))
            advance(200)
            assertEquals(after, placed(2L))
        }
    }

    @Test
    public fun jumpingAfterATailRemovalPlacesRetainedKeysImmediately() {
        forEachSurface(index = 5) {
            measure(false, cells = 3)
            removeLast()
            jump(4)
            measure(false, cells = 3)
            assertEquals(target(5L), placed(5L))
            assertEquals(target(6L), placed(6L))
        }
    }

    @Test
    public fun jumpingDuringAReorderAnimatesOnlyTheSwap() {
        forEachSurface {
            measure(true, cells = 3)
            val anchor = target(1L)
            val before = target(2L)
            swapNeighbors()
            jump(1, 48)
            measure(true, cells = 3)
            val shift = target(1L) - anchor
            assertNotEquals(IntOffset.Zero, shift)
            assertEquals(target(1L), placed(1L))
            assertEquals(before + shift, placed(2L))
            assertNotEquals(target(2L), placed(2L))
            advance(200)
            assertEquals(target(2L), placed(2L))
        }
    }

    @Test
    public fun shrinkingHalfwayBetweenPagesPlacesTheNewWindowImmediately() {
        forEachSurface(surfaces = listOf(Surface.PAGER, Surface.CAROUSEL)) {
            measure(true)
            jump(1, 180)
            measure(true)
            measure(true, 180)
            assertEquals(target(2L), placed(2L))
            advance(100)
            assertEquals(target(2L), placed(2L))
        }
    }

    @Test
    public fun resizingThePagerStillAnimatesASwapOfItsNeighbors() {
        Host(Surface.PAGER, Orientation.Horizontal, LayoutDirection.Ltr).use {
            it.includeNeighbors()
            it.measure(false)
            it.jump(1, 160)
            it.measure(false)
            it.swapNeighbors()
            it.measure(false, 180)
            assertEquals(it.target(1L), it.placed(1L))
            assertEquals(it.target(3L), it.placed(2L))
            assertEquals(it.target(2L), it.placed(3L))
            it.advance(200)
            assertEquals(it.target(2L), it.placed(2L))
        }
    }

    private fun forEachSurface(
        index: Int = 1,
        surfaces: List<Surface> = listOf(Surface.LIST, Surface.PATTERN, Surface.CAROUSEL),
        block: Host.() -> Unit,
    ) {
        for (surface in surfaces) {
            for (axis in Orientation.entries) {
                for (direction in LayoutDirection.entries) {
                    Host(surface, axis, direction, index).use(block)
                }
            }
        }
    }

    private enum class Surface { LIST, PATTERN, CAROUSEL, PAGER }

    private class Host(
        surface: Surface,
        private val axis: Orientation,
        direction: LayoutDirection,
        index: Int = 1,
    ) : AutoCloseable {
        private val clock = BroadcastFrameClock()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + clock)
        private val state = ParchmentState(index)
        private val key = index.toLong()
        private val padding = PaddingValues(0.dp)
        private val vertical = axis == Orientation.Vertical
        private val keys = mutableStateOf(List(maxOf(8, index + 1)) { it.toLong() })
        private val tracker = StickyPinTracker()
        private val store = CarouselItemInfoStore()
        private val rows = derivedStateOf { ListItemProvider.collect(tracker) { items(keys.value, key = { it }) {} } }
        private val tiles = derivedStateOf { PatternItemProvider.collect { items(keys.value, key = { it }) {} } }
        private val pattern = parchmentPattern(axis) { group(GridPatternItemDefinition(0, 0, 1, 1)) }
        private var options = ParchmentCarouselOptions(axis)
        private val cards = mutableStateOf(maskedItems())
        private var extent = 360
        private val estimates = ParchmentItemExtentProvider { _, _ -> extent }
        private val spec = ParchmentItemAnimationSpec(null, tween(200), null)
        private val measureScope = createCircularAxisMeasureScope(direction, vertical, parentData = spec) { extent }
        private var millis = 1000L
        private val controller: BaseParchmentLayoutController =
            when (surface) {
                Surface.LIST -> ListLayoutController(state, rows, tracker, scope, null)
                Surface.PATTERN -> PatternLayoutController(state, tiles, scope, null)
                Surface.PAGER -> PagerLayoutController(state, tiles, scope, null)
                Surface.CAROUSEL -> CarouselLayoutController(state, cards, scope, null, store)
            }

        init {
            state.prefetchConfig = ParchmentPrefetchConfig.Disabled
            state.scrollEngine.layoutDirection = direction
            state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
            state.attach(controller, controller)
        }

        private fun maskedItems(): MaskedCarouselItemProvider =
            MaskedCarouselItemProvider(tiles.value, RectangleShape, options, store, state.pinnedItems)

        fun includeNeighbors() {
            state.candidateOverscanPx = 720
        }

        fun jump(
            index: Int,
            offset: Int = 0,
        ) {
            runBlocking { state.scrollToItem(index, offset) }
        }

        fun removeLast() {
            keys.value = keys.value.dropLast(1)
            cards.value = maskedItems()
        }

        fun swapNeighbors() {
            keys.value =
                keys.value.toMutableList().apply {
                    this[2] = 3L
                    this[3] = 2L
                }
            cards.value = maskedItems()
        }

        fun measure(
            circular: Boolean,
            pixels: Int = extent,
            cells: Int = 1,
        ) {
            if (controller is CarouselLayoutController && (circular != options.circular || pixels != extent)) {
                options = ParchmentCarouselOptions(axis, circular)
                cards.value = maskedItems()
            }
            extent = pixels
            when (controller) {
                is ListLayoutController -> {
                    val flags = ListLayoutFlags(false, circular)
                    controller.sync(ListLayoutConfig(axis, 0, estimates, 0, padding, flags), false, false, false)
                }
                is PatternLayoutController -> {
                    val flags = PatternLayoutFlags(false, false, circular)
                    controller.sync(PatternLayoutConfig(pattern, 0, 1f, padding, flags), false, false)
                }
                is PagerLayoutController -> controller.sync(PagerLayoutConfig(axis, circular, 0, padding, false))
                is CarouselLayoutController -> {
                    val preset =
                        if (cells == 1) ParchmentCarouselPreset.FULL_SCREEN else ParchmentCarouselPreset.UNCONTAINED
                    controller.sync(CarouselLayoutConfig(preset, pixels, 48, 0, false).withOptions(options))
                }
            }
            val main = pixels * cells
            val bounds = if (vertical) Constraints.fixed(pixels, main) else Constraints.fixed(main, pixels)
            with(controller) { measureScope.measure(bounds) }.placeChildren()
        }

        fun target(id: Long): IntOffset =
            state.layoutInfo.visibleItemsInfo
                .single { it.key == id }
                .offset

        fun placed(id: Long): IntOffset = controller.animator.placementFor(id, target(id)).offset

        fun advance(duration: Long) {
            clock.sendFrame(millis * 1_000_000)
            millis += duration
            clock.sendFrame(millis * 1_000_000)
            millis++
        }

        fun assertStationary() {
            assertEquals(IntOffset.Zero, target(key))
            assertEquals(IntOffset.Zero, placed(key))
            advance(100)
            assertEquals(IntOffset.Zero, placed(key))
        }

        fun assertScroll() {
            assertEquals(48f, state.dispatchRawDelta(48f), 0f)
            measure(true)
            assertNotEquals(IntOffset.Zero, target(key))
            assertEquals(target(key), placed(key))
        }

        override fun close() {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
        }
    }
}
