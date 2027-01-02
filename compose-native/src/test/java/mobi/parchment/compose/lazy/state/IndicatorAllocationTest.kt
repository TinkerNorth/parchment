// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import mobi.parchment.compose.lazy.IndicatorMath
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.hapticSignal
import mobi.parchment.compose.lazy.imageDistanceFromCenter
import mobi.parchment.compose.lazy.testing.minimumAllocatedBytes
import org.junit.Assert.assertEquals
import org.junit.Test

public class IndicatorAllocationTest {
    @Test
    public fun hapticSignalOnlyChangesOnBoundaryOrScrollActivity() {
        val state = ParchmentState()
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(777, 777L, IntOffset.Zero, IntSize(300, 300))),
                viewportStartOffset = 0L,
                viewportEndOffset = 300L,
                totalItemsCount = 1000,
                viewportSize = IntSize(300, 300),
                orientation = Orientation.Vertical,
            )
        state.applyMeasureResult(info, firstIndex = 777, firstOffset = 0, nextAnchor = null)
        state.scrollEngine.updateBounds(10_000L)
        val signal = hapticSignal(state)
        state.scrollEngine.jumpTo(1L)
        assertEquals(777.inv(), signal)
        assertEquals(signal, hapticSignal(state))
        state.applyMeasureResult(ParchmentLayoutInfo.Empty, firstIndex = 0, firstOffset = 0, nextAnchor = null)
        assertEquals(Int.MIN_VALUE, hapticSignal(state))
    }

    @Test
    public fun imageParallaxUsesScalarCenterDistanceWithoutAllocatingAPose() {
        var sum = 0f
        val bytes =
            minimumAllocatedBytes(4096) {
                sum += imageDistanceFromCenter(it % 100, 200, 300)
            }
        assertEquals(-17920f, sum, 0f)
        assertEquals(0L, bytes)
    }

    @Test
    public fun circularProgressPreservesTheFirstSubpixelOnLargeCollections() {
        val progress = IndicatorMath.normalizePageProgress(0.001f, 100_000, true)
        assertEquals(0.001f, progress.fraction, 0.00001f)
    }

    @Test
    public fun scanningProgressForSemanticsDoesNotAllocateBeyondTheIntegerCache() {
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(ParchmentItemInfo(777, 777L, IntOffset(-240, 0), IntSize(300, 300))),
                viewportStartOffset = 233340L,
                viewportEndOffset = 233640L,
                totalItemsCount = 100_000,
                viewportSize = IntSize(300, 300),
                orientation = Orientation.Horizontal,
            )
        var sum = 0
        val allocated =
            minimumAllocatedBytes(4096) {
                val progress = IndicatorMath.resolveProgressFromLayoutInfo(info, true)
                sum += IndicatorMath.resolveActiveSegmentIndex(progress, true)
            }
        assertEquals(778 * 4096 * 8, sum)
        assertEquals(0L, allocated)
    }
}
