// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class GridJumpMeasureTest {
    @Test
    public fun theFirstAttachedJumpAlignsTheTargetEvenWhenTheEstimatedTailIsTooShort() {
        verifyJump(9_950, 294, 0, 9_948..9_971)
    }

    @Test
    public fun signedOffsetsUseTheRequestedBandOnTheFirstFrame() {
        verifyJump(9_950, 294, -31, 9_945..9_971)
        verifyJump(9_950, 294, 31, 9_948..9_971)
    }

    @Test
    public fun theLastIncompleteBandFillsFromItsMeasuredPredecessors() {
        verifyJump(9_999, 64, 0, 9_915..9_999)
        verifyJump(9_999, 294, 0, 9_978..9_999)
    }

    @Test
    public fun unclippedPaddingIncludesThePartiallyVisibleBandAtTheLeadingEdge() {
        verifyJump(9_999, 45, 0, 9_897..9_999, inset = 120)
    }

    @Test
    public fun aLargeOffsetFillsOnlyTheLandingWindowEvenWithShortFinalBands() {
        verifyJump(123, 64, Int.MAX_VALUE, 9_915..9_999)
    }

    @Test
    public fun theTargetMayStillBeVisibleInsideLargeUnclippedTrailingPadding() {
        verifyJump(9_950, 294, -980, 9_927..9_953, inset = 1000)
    }

    private fun verifyJump(
        target: Int,
        height: Int,
        offset: Int,
        expected: IntRange,
        inset: Int = 0,
    ) {
        val step = height + 21L
        val inner = 2_400L - 2L * inset
        val maximum = 3_334L * step - 21L - inner
        val scroll = minOf(target / 3L * step + offset, maximum)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val state = ParchmentState()
        val tiles = PatternItemProvider.collect { items(10_000, key = { it.toLong() }) { _ -> } }
        val controller = GridLayoutController(state, mutableStateOf(tiles), scope, null)
        val measured = mutableListOf<Int>()
        val measureScope =
            createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = true) {
                measured.add(it)
                height
            }
        val host =
            object : Remeasurement {
                override fun forceRemeasure() {
                    with(controller) { measureScope.measure(Constraints.fixed(1080, 2400)) }.placeChildren()
                }
            }
        try {
            val padding = PaddingValues(top = inset.dp, bottom = inset.dp)
            val config = GridLayoutConfig(3, 0, 21, 21, null, padding)
            controller.sync(config, GridLayoutFlags(animationsDisabled = true))
            state.attach(controller, controller)
            state.scrollEngine.onRemeasurementAvailable(host)
            host.forceRemeasure()
            runBlocking { state.scrollToItem(5_000) }
            repeat(2) { attempt ->
                val previous = state.layoutInfo
                measured.clear()
                runBlocking { state.scrollToItem(target, offset) }
                val items = state.layoutInfo.visibleItemsInfo
                assertEquals(expected.first, state.firstVisibleItemIndex)
                assertEquals(expected.toList(), measured.sorted())
                assertEquals(expected.toList(), items.map { it.index })
                for (item in items) {
                    val start = item.index / 3L * step + inset
                    assertEquals(start - scroll, item.offset.y.toLong())
                    assertTrue(item.offset.y < 2400 && item.offset.y + item.size.height > 0)
                }
                if (attempt > 0) assertEquals(previous, state.layoutInfo)
            }
        } finally {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
        }
    }
}
