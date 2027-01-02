// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.focus.ItemElement
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.compose.lazy.testing.createFakeLazyMeasureScope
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

    @Test
    fun theFirstJumpResolvesTheMeasuredTailAfterTheCountChanges() {
        for (oldCount in listOf(9_900, 10_000, 10_100)) {
            verifyTail(oldCount, 144, 7, 9_998, listOf(-7, 145))
            verifyTail(oldCount, 144, -9, 9_998, listOf(-143, 9, 161))
            verifyTail(oldCount, 48, 0, 9_997, listOf(-16, 40, 96, 152, 208))
        }
    }

    private fun verifyTail(
        oldCount: Int,
        height: Int,
        offset: Int,
        target: Int,
        expected: List<Int>,
    ) {
        val spec = CircularListHarnessSpec(oldCount, Orientation.Vertical, circular = false, spacingPx = 8)
        val host = createCircularListHarness(spec)
        val measured = mutableListOf<Int>()
        val scope =
            createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = true) {
                measured.add(it)
                height
            }
        val state = host.state
        val bounds = Constraints.fixed(192, 256)
        try {
            host.measure(scope, bounds)
            if (oldCount != 10_000) host.providerState.value = buildCircularHardeningListProvider(host.tracker, 10_000)
            repeat(2) { attempt ->
                val previous = state.layoutInfo
                measured.clear()
                runBlocking { state.scrollToItem(target, offset) }
                host.measure(scope, bounds)
                val items = state.layoutInfo.visibleItemsInfo
                assertEquals((10_000 - expected.size until 10_000).toList(), items.map { it.index })
                assertEquals(expected, items.map { it.offset.y })
                assertEquals(items.map { it.index }, measured.sorted())
                if (attempt > 0) assertEquals(previous, state.layoutInfo)
            }
        } finally {
            host.close()
        }
    }

    @Test
    fun gridAnchorSkipsSpacingAndFullyHiddenTiles() {
        for (reverse in listOf(false, true)) {
            for (clip in listOf(false, true)) {
                checkGridEdge(reverse, clip)
            }
        }
    }

    private fun checkGridEdge(
        reverse: Boolean,
        clip: Boolean,
    ) {
        val state = ParchmentState()
        val host = GridControllerHarness(state, mutableStateOf((100L..139L).toList())) {}
        val config = GridLayoutConfig(2, 0, 0, 8, null, PaddingValues(8.dp))
        val scope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { if (it == 1) 137 else 96 }
        val bounds = Constraints.fixed(192, 192)
        val boundary = if (clip) 8 else 0
        try {
            with(host.controller) {
                sync(config, GridLayoutFlags(reverse, clip, animationsDisabled = true))
                scope.measure(bounds).placeChildren()
                state.scrollEngine.setOffsetSilently(145L - boundary)
                scope.measure(bounds).placeChildren()
                assertEquals(2, state.firstVisibleItemIndex)
                assertEquals(0, state.firstVisibleItemScrollOffset)
                assertEquals(ParchmentAnchor(102L, 2, boundary), state.anchor)

                // Only the taller second tile crosses the edge by one pixel.
                state.scrollEngine.setOffsetSilently(144L - boundary)
                scope.measure(bounds).placeChildren()
                assertEquals(1, state.firstVisibleItemIndex)
                assertEquals(144 - boundary, state.firstVisibleItemScrollOffset)
                assertEquals(ParchmentAnchor(101L, 1, boundary - 144), state.anchor)
            }
        } finally {
            host.dispose()
        }
    }

    @Test
    fun savedKeysKeepTheirSignedEdgeAfterMovingToANewColdTail() {
        verifySavedTail(1_498, 0, 244)
        verifySavedTail(1_495, 101, 254)
    }

    private fun verifySavedTail(
        target: Int,
        offset: Int,
        height: Int,
    ) {
        val spec = CircularListHarnessSpec(1_500, Orientation.Vertical, circular = false)
        val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = true) { height }
        val bounds = Constraints.fixed(192, 300)
        val host = createCircularListHarness(spec)
        val restored =
            try {
                host.measure(scope, bounds)
                runBlocking { host.state.scrollToItem(target, offset) }
                host.measure(scope, bounds)
                val bundle = with(ParchmentState.Saver) { AlwaysAllowSaverScope.save(host.state) }
                requireNotNull(ParchmentState.Saver.restore(requireNotNull(bundle)))
            } finally {
                host.close()
            }
        val fresh = createCircularListHarness(spec, existingState = restored)
        try {
            fresh.providerState.value =
                ListItemProvider.collect(fresh.tracker) {
                    item(key = -1L) {}
                    items(1_500, key = { 100L + it }) {}
                }
            fresh.measure(scope, bounds)
            assertEquals(ParchmentAnchor(100L + target, target + 1, -offset), restored.anchor)
            val first = restored.layoutInfo.visibleItemsInfo.first()
            assertEquals(-offset, first.offset.y)
        } finally {
            fresh.close()
        }
    }

    @Test
    fun anUnavailablePrefixAtTheTargetOrSearchPivotKeepsTheRequestedRow() {
        checkUnavailablePrefix(750)
        checkUnavailablePrefix(1_201)
    }

    @Test
    fun aMissingPrefixAtAnOffscreenPinKeepsTheVisibleRowAndOffset() {
        checkUnavailablePrefix(40, pinned = true)
    }

    @Test
    fun missingNestedHeaderPrefixKeepsTheJumpAndTheActiveChild() {
        val estimates = missingPrefixEstimates(41)
        val spec = CircularListHarnessSpec(1_500, Orientation.Vertical, false, extentProvider = estimates)
        val host = createCircularListHarness(spec)
        val scope =
            createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = true) {
                if (it == 40 || it == 41) 24 else 144
            }
        val bounds = Constraints.fixed(192, 120)
        try {
            host.providerState.value =
                ListItemProvider.collect(host.tracker) {
                    items(40, key = { it.toLong() }) {}
                    stickyHeader(40L) {}
                    nestedStickyHeader(41L) {}
                    items(1_457, key = { 42L + it }) {}
                    nestedStickyHeader(1_499L) {}
                }
            host.measure(scope, bounds)
            runBlocking { host.state.scrollToItem(1_200, 20) }
            // The child lookup switches to individual estimates after the target has been placed.
            repeat(2) {
                host.measure(scope, bounds)
                assertEquals(ParchmentAnchor(1_200L, 1_200, -20), host.state.anchor)
                val visible = host.state.layoutInfo.visibleItemsInfo
                assertEquals(listOf(40, 41, 1_200), visible.map { it.index })
            }
        } finally {
            host.close()
        }
    }

    private fun missingPrefixEstimates(missing: Int): ParchmentItemExtentProvider =
        object : ParchmentItemExtentProvider {
            override fun getItemExtent(
                position: Int,
                vertical: Boolean,
            ): Int = 32

            override fun getItemExtentPrefix(
                count: Int,
                vertical: Boolean,
            ): Long = if (count == missing) -1L else 96L * count
        }

    private fun checkUnavailablePrefix(
        missing: Int,
        pinned: Boolean = false,
    ) {
        val estimates = missingPrefixEstimates(missing)
        val spec = CircularListHarnessSpec(1_500, Orientation.Vertical, false, extentProvider = estimates)
        val host = createCircularListHarness(spec)
        val measured = mutableListOf<Int>()
        val scope =
            createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = true) {
                measured.add(it)
                144
            }
        val bounds = Constraints.fixed(192, 120)
        try {
            host.measure(scope, bounds)
            if (pinned) {
                // The retained offscreen row first needs its prefix after the viewport is measured.
                val node = ItemElement(host.controller, 140L, 40, null).create()
                host.state.focusMemory.setRestorationEnabled(true)
                host.state.focusMemory.onFocusChanged(140L, node, true)
                host.state.focusMemory.onFocusChanged(140L, node, false)
            }
            runBlocking { host.state.scrollToItem(1_200, 20) }
            repeat(2) {
                measured.clear()
                host.measure(scope, bounds)
                assertEquals(if (pinned) listOf(1_200, 40) else listOf(1_200), measured)
                assertEquals(ParchmentAnchor(1_300L, 1_200, -20), host.state.anchor)
                val visible = host.state.layoutInfo.visibleItemsInfo
                assertEquals(-20, visible.single().offset.y)
            }
        } finally {
            host.close()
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
