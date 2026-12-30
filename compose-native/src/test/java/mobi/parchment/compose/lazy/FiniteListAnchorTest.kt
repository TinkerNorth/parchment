// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class FiniteListAnchorTest {
    @Test
    fun spacingAtTheWindowEdgeDoesNotAnchorAnOffscreenRow() {
        for (reverse in listOf(false, true)) {
            checkBoundary(Orientation.Vertical, reverse, clip = false)
            checkBoundary(Orientation.Horizontal, reverse, clip = false)
        }
    }

    @Test
    fun clippedPaddingMovesTheBoundaryToTheInnerEdge() {
        for (reverse in listOf(false, true)) {
            checkBoundary(Orientation.Vertical, reverse, clip = true)
            checkBoundary(Orientation.Horizontal, reverse, clip = true)
        }
    }

    private fun checkBoundary(
        orientation: Orientation,
        reverse: Boolean,
        clip: Boolean,
    ) {
        val spec =
            CircularListHarnessSpec(
                count = 20,
                orientation = orientation,
                circular = false,
                spacingPx = 8,
                contentPadding = PaddingValues(8.dp),
            )
        val host = createCircularListHarness(spec, reverseLayout = reverse, clipToPadding = clip)
        val vertical = orientation == Orientation.Vertical
        val direction = if (vertical) LayoutDirection.Ltr else LayoutDirection.Rtl
        val scope = createCircularAxisMeasureScope(direction, vertical) { if (it == 10) 137 else 96 }
        val bounds = Constraints.fixed(192, 192)
        val state = host.state
        val boundary = if (clip) 8 else 0
        try {
            host.measure(scope, bounds)
            runBlocking { state.scrollToItem(11, -boundary) }
            host.measure(scope, bounds)
            assertEquals(11, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
            assertEquals(ParchmentAnchor(111L, 11, boundary), state.anchor)
            val target = state.layoutInfo.visibleItemsInfo.single { it.index == 11 }
            val mirrored = reverse xor !vertical
            val expected = if (mirrored) 192 - 96 - 8 - boundary else 8 + boundary
            assertEquals(expected, if (vertical) target.offset.y else target.offset.x)

            // One pixel of row 10 now extends past the leading edge.
            runBlocking { state.scrollToItem(11, -boundary - 1) }
            host.measure(scope, bounds)
            assertEquals(10, state.firstVisibleItemIndex)
            assertEquals(137 + 8 - boundary - 1, state.firstVisibleItemScrollOffset)
            assertEquals(ParchmentAnchor(110L, 10, boundary + 1 - 137 - 8), state.anchor)
        } finally {
            host.close()
        }
    }
}
