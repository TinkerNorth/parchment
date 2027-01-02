// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutController
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import org.junit.Assert.assertEquals
import org.junit.Test

public class PagerPlacementRebaseTest {
    @Test
    public fun changingCircularModeDoesNotAnimateTheDistanceToTheVirtualCenter() {
        for (axis in Orientation.entries) {
            for (direction in LayoutDirection.entries) {
                checkRebase(axis, direction, 2400, false)
            }
        }
    }

    @Test
    public fun onePixelResizeKeepsTheAnchoredPageInPlace() {
        for (axis in Orientation.entries) {
            for (direction in LayoutDirection.entries) {
                checkRebase(axis, direction, 2399, true)
            }
        }
    }

    private fun checkRebase(
        axis: Orientation,
        direction: LayoutDirection,
        nextExtent: Int,
        circular: Boolean,
    ) {
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + clock)
        val state = ParchmentState(2)

        fun pages(count: Int) = PatternItemProvider.collect { items(count, key = { it.toLong() }) {} }
        val provider = mutableStateOf(pages(4))
        val controller = PagerLayoutController(state, provider, scope, null)
        val vertical = axis == Orientation.Vertical
        val spec = ParchmentItemAnimationSpec(null, tween(200), null)
        val host = createCircularAxisMeasureScope(direction, vertical, parentData = spec) { 0 }
        state.prefetchConfig = ParchmentPrefetchConfig.Disabled
        state.scrollEngine.layoutDirection = direction
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
        try {
            fun measure(
                extent: Int,
                wrap: Boolean,
            ) {
                controller.sync(PagerLayoutConfig(axis, wrap, 0, PaddingValues(0.dp), false))
                val bounds = if (vertical) Constraints.fixed(300, extent) else Constraints.fixed(extent, 300)
                with(controller) { host.measure(bounds) }.placeChildren()
            }
            measure(2400, true)
            measure(nextExtent, circular)
            val item = state.layoutInfo.visibleItemsInfo.single()
            assertEquals(2, item.index)
            assertEquals(IntOffset.Zero, item.offset)
            for (millis in listOf(0L, 16L, 100L, 200L)) {
                clock.sendFrame(millis * 1_000_000)
                val placement = controller.animator.placementFor(2L, item.offset)
                assertEquals("$axis $direction at $millis ms", item.offset, placement.offset)
            }

            assertEquals(48f, state.dispatchRawDelta(48f), 0f)
            measure(nextExtent, circular)
            assertEquals(48, state.firstVisibleItemScrollOffset)
            val moved = state.layoutInfo.visibleItemsInfo.single { it.index == 2 }
            val placed = controller.animator.placementFor(2L, moved.offset)
            assertEquals(moved.offset, placed.offset)

            provider.value = pages(5)
            runBlocking { state.scrollToItem(2, 96) }
            measure(nextExtent, circular)
            assertEquals(96, state.firstVisibleItemScrollOffset)
            val jumped = state.layoutInfo.visibleItemsInfo.single { it.index == 2 }
            assertEquals(jumped.offset, controller.animator.placementFor(2L, jumped.offset).offset)
        } finally {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
        }
    }
}
