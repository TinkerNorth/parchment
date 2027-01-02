// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.observeScroll
import mobi.parchment.compose.lazy.internal.layout.BaseParchmentLayoutController
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.state.NavigationRestoreTest.Host
import mobi.parchment.compose.lazy.state.NavigationRestoreTest.Kind
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class UnplacedRestoreTest {
    private val rows = (100L until 140L).toList()
    private val layouts = listOf(Kind.LIST, Kind.SHELF, Kind.GRID, Kind.MASONRY, Kind.JUSTIFIED, Kind.PATTERN)

    @Test
    fun anOversizedMeasureBeforePlacementCannotClipTheSavedTail() {
        for (kind in layouts) {
            Host(kind, saved(kind)).use { host ->
                val state = host.state
                val events = mutableListOf<Long>()
                val subscription = state.scrollEngine.observeScroll(events::add)
                try {
                    host.rows = rows
                    host.size = 483
                    host.measureWithoutPlacement()
                    // The provisional geometry is available to the parent.
                    assertEquals(kind.name, 3357L, state.scrollOffsetPixels)
                    host.size = 288
                    host.measure()
                    host.assertEdge(37, 0)
                    host.assertEdge(39, -192)
                    assertEquals(kind.name, 3552L, state.scrollOffsetPixels)
                    assertFalse(kind.name, state.canScrollForward)
                    assertTrue(kind.name, events.isEmpty())
                    assertEquals(0f, state.dispatchRawDelta(1f), 0f)
                    assertEquals(-1f, state.dispatchRawDelta(-1f), 0f)
                    host.assertEdge(36, 95)
                    assertEquals(kind.name, listOf(-1L), events)
                } finally {
                    subscription.dispose()
                }
            }
        }
    }

    @Test
    fun aRealPlacementCommitsTheClampedEdgeForFutureResizes() {
        for (kind in layouts) {
            Host(kind, saved(kind)).use { host ->
                host.size = 483
                host.load(rows)
                for (height in listOf(288, 360, 240)) {
                    host.size = height
                    host.measure()
                    host.assertEdge(34, 93)
                    assertTrue(kind.name, host.state.canScrollForward)
                }
            }
        }
    }

    @Test
    fun provisionalMeasuresLookaheadAndLatePlacementCannotReplaceTheOriginalKey() {
        for (kind in layouts) {
            Host(kind, saved(kind, 36, 37)).use { host ->
                host.rows = rows
                host.size = 483
                host.measureWithoutPlacement(lookahead = true).placeChildren()
                host.size = 429
                val old = host.measureWithoutPlacement()
                host.size = 410
                host.measureWithoutPlacement()
                old.placeChildren()
                host.size = 288
                host.load(listOf(99L) + rows)
                host.assertEdge(37, 37)
                assertEquals(kind.name, ParchmentAnchor(136L, 37, -37), host.state.anchor)
            }
        }
    }

    @Test
    fun savingAgainBeforePlacementKeepsBothInitialAndRestoredPositions() {
        for (kind in layouts) {
            verifyResave(kind, ParchmentState(36, 37))
            verifyResave(kind, saved(kind, 36, 37))
        }
    }

    private fun verifyResave(
        kind: Kind,
        initial: ParchmentState,
    ) {
        Host(kind, initial).use { host ->
            host.rows = rows
            host.size = 483
            host.measureWithoutPlacement()
            Host(kind, roundTrip(initial)).use { second ->
                second.load(rows)
                second.assertEdge(36, 37)
            }
            host.size = 0
            host.measure()
            host.load(emptyList())
        }
        Host(kind, roundTrip(initial)).use { fresh ->
            fresh.load(rows)
            fresh.assertEdge(36, 37)
        }
    }

    @Test
    fun aJumpOrAcceptedDragBetweenMeasuresTakesPrecedence() {
        for (kind in layouts) {
            Host(kind, saved(kind)).use { host ->
                host.rows = rows
                host.size = 483
                host.measureWithoutPlacement()
                host.jump(5, 16)
                host.size = 288
                host.measure()
                host.assertEdge(5, 16)
            }
            Host(kind, saved(kind)).use { host ->
                host.rows = rows
                host.size = 483
                host.measureWithoutPlacement()
                assertEquals(-0.25f, host.state.dispatchRawDelta(-0.25f), 0f)
                host.size = 288
                host.measure()
                host.assertEdge(34, 93)
                assertEquals(-0.25, host.state.scrollEngine.fraction, 0.0)
            }
        }
    }

    @Test
    fun restoringADeferredDragStartsFromTheEndOfThePlacedViewport() {
        for (kind in listOf(Kind.LIST, Kind.SHELF, Kind.GRID)) {
            val restored =
                Host(kind).use { host ->
                    host.load(rows)
                    host.defer = true
                    host.jump(39, 0)
                    assertEquals(-17f, host.state.dispatchRawDelta(-17f), 0f)
                    roundTrip(host.state)
                }
            Host(kind, restored).use { host ->
                host.rows = rows
                host.size = 483
                host.measureWithoutPlacement()
                host.size = 288
                host.measure()
                host.assertEdge(36, 79)
            }
        }
    }

    @Test
    fun refusedInputAndARepeatedMeasureDoNotConsumeTheSavedPosition() {
        for (kind in layouts) {
            Host(kind, saved(kind, 36, 37)).use { host ->
                host.rows = rows
                host.size = 483
                host.measureWithoutPlacement()
                assertFalse(host.scrollToIndex(-1))
                for (delta in listOf(0f, 0.25f, Float.NaN)) {
                    assertEquals(0f, host.state.dispatchRawDelta(delta), 0f)
                    host.measureWithoutPlacement()
                }
                host.size = 288
                host.measure()
                host.assertEdge(36, 37)
                assertEquals(0.25f, host.state.dispatchRawDelta(0.25f), 0f)
                host.measure()
                assertEquals(0.25, host.state.scrollEngine.fraction, 0.0)
            }
        }
    }

    @Test
    fun followingTheTailStartsOnlyAfterTheFirstPlacement() {
        for (kind in listOf(Kind.LIST, Kind.SHELF)) {
            Host(kind, saved(kind, 36, 37)).use { host ->
                host.followTail = 8
                host.rows = rows
                host.size = 483
                host.measureWithoutPlacement()
                host.size = 288
                host.measure()
                host.assertEdge(36, 37)
                host.jump(39, 0)
                host.size = 192
                host.measure()
                host.assertEdge(38, 0)
            }
        }
    }

    @Test
    fun aWiderLookaheadWithShorterRowsDoesNotChangeThePlacedTail() {
        for (kind in listOf(Kind.LIST, Kind.SHELF, Kind.GRID)) {
            Host(kind).use { host ->
                host.breadth = 120
                host.load(rows)
                host.jump(39, 0)
                host.assertEdge(39, -192)
                repeat(2) {
                    host.breadth = 168
                    host.extent = 48
                    host.measureWithoutPlacement(lookahead = true).placeChildren()
                    host.assertEdge(39, -240)
                    host.breadth = 120
                    host.extent = 96
                    host.measure()
                    host.assertEdge(39, -192)
                }
            }
        }
    }

    @Test
    fun paddingAloneCanChangeThePredictedViewport() {
        for (kind in layouts) {
            val inset = if (kind == Kind.SHELF) PaddingValues(end = 96.dp) else PaddingValues(bottom = 96.dp)
            Host(kind).use { host ->
                host.padding = inset
                host.load(rows)
                host.jump(39, 0)
                host.assertEdge(39, -96)
                assertEquals(-0.25f, host.state.dispatchRawDelta(-0.25f), 0f)
                repeat(2) {
                    host.padding = PaddingValues()
                    host.measureWithoutPlacement(lookahead = true).placeChildren()
                    host.assertEdge(39, -192)
                    host.padding = inset
                    host.measure()
                    host.assertEdge(39, -96)
                    assertEquals(kind.name, -0.25, host.state.scrollEngine.fraction, 0.0)
                }
            }
        }
    }

    @Test
    fun thePlacedViewportOwnsTheAnimatedTailAndKeyboardFocus() {
        val state = saved(Kind.LIST)
        val target = FocusRequester()
        var focused = false
        val tops = mutableListOf<Float>()
        val passes = mutableListOf<Int>()
        withComposeNativeHost(96, 288, content = {
            val rowHeight = with(LocalDensity.current) { 96.toDp() }
            LookaheadScope {
                Layout(content = {
                    LazyParchmentList(state = state) {
                        items(rows, key = { it }) { id ->
                            val last =
                                if (id == rows.last()) {
                                    Modifier
                                        .onGloballyPositioned { tops.add(it.positionInRoot().y) }
                                        .focusRequester(target)
                                        .onFocusChanged { focused = it.isFocused }
                                        .focusable()
                                } else {
                                    Modifier
                                }
                            Box(Modifier.height(rowHeight).animateItem().then(last))
                        }
                    }
                }) { children, constraints ->
                    val height = if (isLookingAhead) 483 else constraints.maxHeight
                    passes.add(height)
                    val child = children.single().measure(Constraints.fixed(96, height))
                    layout(96, 288) { child.place(0, 0) }
                }
            }
        }) { host ->
            assertTrue(passes.toString(), 483 in passes && 288 in passes)
            assertTrue("Last row was never placed", tops.isNotEmpty())
            assertEquals(192f, tops.first(), 0f)
            assertEquals(3552L, state.scrollOffsetPixels)
            val animator = (state.targetResolver as BaseParchmentLayoutController).animator
            val layer = requireNotNull(animator.placementFor(rows.last(), IntOffset.Zero).layer)
            assertTrue(target.requestFocus())
            host.stepFrames(4)
            assertTrue(focused)
            assertEquals(192f, tops.last(), 0f)
            assertFalse(state.canScrollForward)
            assertSame(layer, animator.placementFor(rows.last(), IntOffset.Zero).layer)
            assertFalse(layer.isReleased)
            assertEquals(-1f, state.dispatchRawDelta(-1f), 0f)
            host.stepFrames(3)
            assertEquals(193f, tops.last(), 0f)
            runBlocking { state.scrollToItem(10, 37) }
            host.stepFrames(3)
            assertEquals(997L, state.scrollOffsetPixels)
            runBlocking { state.scrollToItem(39) }
            host.stepFrames(3)
            assertEquals(3552L, state.scrollOffsetPixels)
            assertEquals(192f, tops.last(), 0f)
        }
    }

    private fun saved(
        kind: Kind,
        index: Int = 39,
        offset: Int = 0,
    ): ParchmentState =
        Host(kind).use { host ->
            host.load(rows)
            host.jump(index, offset)
            roundTrip(host.state)
        }

    private fun roundTrip(state: ParchmentState): ParchmentState {
        val bundle = with(ParchmentState.Saver) { AlwaysAllowSaverScope.save(state) }
        return requireNotNull(ParchmentState.Saver.restore(requireNotNull(bundle)))
    }
}
