// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.observeScroll
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.compose.lazy.internal.focus.ItemElement
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.FakeMonotonicFrameClock
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

public class ColdForwardMeasureTest {
    @Test
    public fun forwardScrollIntoAnUnmeasuredRowKeepsTheRequestedEdgeOnTheFirstFrame() {
        for (kind in ForwardKind.entries) {
            checkEdge(kind, 16)
            checkEdge(kind, 480)
        }
    }

    private fun checkEdge(
        kind: ForwardKind,
        height: Int,
    ) {
        ForwardHost(kind, TestRowHeights(height)).use { host ->
            host.move(300)
            assertEquals(300L, host.state.scrollOffsetPixels)
            host.assertRowAt(3, -12)
            if (height == 16) host.assertRowAt(4, 4)
            host.assertMeasuredOnce()
        }
    }

    @Test
    public fun coldShortTailFillsFromThePrecedingRowAfterTheMaximumShrinks() {
        for (kind in ForwardKind.entries) {
            ForwardHost(kind, TestRowHeights(16, count = 2), count = 5).use { host ->
                host.move(300, expected = 256)
                assertEquals(256L, host.state.scrollOffsetPixels)
                host.assertRowAt(2, -64)
                host.assertRowAt(3, 32)
                host.assertRowAt(4, 48)
                host.assertMeasuredOnce()
            }
        }
    }

    @Test
    public fun skippedShortRowsDoNotBecomeTheVisibleAnchorOrRemeasureTheFocusPin() {
        for (kind in ForwardKind.entries) {
            ForwardHost(kind, TestRowHeights(1, count = 16)).use { host ->
                host.pin(3)
                host.move(300)
                assertEquals(15 * kind.lanes, host.state.anchor?.position)
                host.assertRowAt(15, 0)
                host.assertMeasuredOnce()
            }
        }
    }

    @Test
    public fun customEstimatesCorrectTheVisibleAnchorWithoutWalkingTheWholeDataset() {
        for (kind in listOf(ForwardKind.COLUMN, ForwardKind.RTL_SHELF)) {
            ForwardHost(kind, TestRowHeights(1, count = 16), estimate = 480).use { host ->
                host.move(1296)
                assertEquals(1296L, host.state.scrollOffsetPixels)
                assertEquals(21, host.state.anchor?.position)
                host.assertRowAt(21, -32)
                host.assertMeasuredOnce()
            }
            ForwardHost(kind, TestRowHeights(1, count = 16), count = 1000, estimate = 50_000).use { host ->
                val before = host.state.scrollOffsetPixels
                val consumed = host.dispatch(150_095f)
                assertEquals((host.state.scrollOffsetPixels - before).toFloat(), consumed, 0f)
                assertTrue(consumed in 1f..150_095f)
                assertTrue(host.measuredCount < 150)
                host.assertRowAt(checkNotNull(host.state.anchor).position, 0)
                host.assertMeasuredOnce()
            }
        }
    }

    @Test
    public fun evenAShortStepBackfillsEveryExposedPredecessorAndReturnsTheUnusedDistance() {
        for (kind in ForwardKind.entries) {
            ForwardHost(kind, TestRowHeights(1, count = 4), count = 7).use { host ->
                host.resize(288)
                assertEquals(0.25f, host.state.dispatchRawDelta(0.25f), 0f)
                var consumed = 0f
                runBlocking { host.state.scroll { consumed = scrollBy(127f) } }
                assertEquals(3.75f, consumed, 0f)
                assertEquals(4L, host.state.scrollOffsetPixels)
                assertEquals(0.0, host.state.scrollEngine.fraction, 0.0)
                host.assertRowAt(0, -4)
                host.assertRowAt(6, 287)
                host.assertStable()
            }
        }
    }

    @Test
    public fun collapsedEndRevealsMoreThanOneUnmeasuredPredecessor() {
        for (kind in ForwardKind.entries) {
            ForwardHost(kind, TestRowHeights(1, count = 4), count = 7).use { host ->
                host.move(588, expected = 228)
                host.assertRowAt(2, -36)
                host.assertRowAt(6, 63)
                host.assertStable()
                host.move(12, expected = 0)
                host.move(-12)
                host.assertRowAt(2, -24)
            }
        }
    }

    @Test
    public fun nonClampingStepsPreserveSubpixelsAcrossADisjointWindow() {
        for (kind in ForwardKind.entries) {
            ForwardHost(kind, TestRowHeights(16)).use { host ->
                assertEquals(300.25f, host.state.dispatchRawDelta(300.25f), 0f)
                assertEquals(0.25, host.state.scrollEngine.fraction, 0.0)
                assertEquals(0.25f, host.state.dispatchRawDelta(0.25f), 0f)
                assertEquals(301L, host.state.scrollOffsetPixels)
                host.assertRowAt(3, -13)
            }
        }
    }

    @Test
    public fun aBackwardViewportFromAGapFillsBothEdges() {
        checkAdjacent(-3, -120)
    }

    @Test
    public fun aBackwardStepShorterThanTheViewportCanStartInsideAGap() {
        checkAdjacent(-3, -119)
    }

    @Test
    public fun aLongerBackwardStepCanStillShowPartOfThePreviousRow() {
        checkAdjacent(8, -121)
    }

    private fun checkAdjacent(
        offset: Int,
        delta: Int,
    ) {
        val rows = TestRowHeights(24, count = 500, first = 0, spacing = 6)
        for (kind in ForwardKind.entries) {
            ForwardHost(kind, rows, count = 500).use { host ->
                host.resize(120)
                host.jump(200, offset)
                host.assertRowAt(200, -offset)
                host.move(delta)
                // The viewport reaches back four 30 px steps from the original row.
                val top = -offset - delta
                host.assertRowAt(196, top - 120)
                host.assertRowAt(199, top - 30)
                if (top < 120) host.assertRowAt(200, top)
                host.assertMeasuredOnce()
                assertTrue(host.measuredCount <= 6 * kind.lanes)
                host.assertStable()
            }
        }
    }

    @Test
    public fun aColdBackwardStepBeyondTheViewportCannotMoveTheSameRowsForward() {
        val rows = TestRowHeights(24, count = 500, first = 0)
        for (kind in ForwardKind.entries) {
            ForwardHost(kind, rows, count = 500).use { host ->
                host.resize(120)
                for ((index, distance) in listOf(119, 120, 121, 211).withIndex()) {
                    val start = (index + 1) * 100
                    val row = start - distance / 24
                    host.jump(start, 0)
                    host.move(-distance)
                    host.assertRowAt(row, distance % 24)
                    host.assertMeasuredOnce()
                    host.assertStable()
                    host.move(1)
                    host.assertRowAt(row, distance % 24 - 1)
                }
            }
        }
    }

    @Test
    public fun aCollapsedEstimateCannotPullABackwardDragPastItsStartingRow() {
        val rows = TestRowHeights(1, count = 50_000, first = 0)
        ForwardHost(ForwardKind.COLUMN, rows, count = 50_000, estimate = 50_000).use { host ->
            host.jump(48_000, 0)
            val consumed = host.dispatch(-45_000.25f)
            assertTrue(consumed in -45_000f..-64f)
            assertEquals(48_000 + consumed.toInt(), host.state.firstVisibleItemIndex)
            assertEquals(-0.25, host.state.scrollEngine.fraction, 0.0)
            assertEquals(host.state.scrollEngine.lastConsumedPixels - 0.25f, consumed, 0f)
            assertTrue(host.measuredCount <= 2 * (96 + 64))
            host.assertMeasuredOnce()
            host.assertStable()
        }
    }

    @Test
    public fun disjointBackwardScrollUsesTheLandingRowInsteadOfTheOldOffscreenAnchor() {
        for (kind in ForwardKind.entries) {
            ForwardHost(kind, TestRowHeights(1, count = 16)).use { host ->
                host.jump(26, 0)
                host.move(300 - 26 * 96)
                assertEquals(300L, host.state.scrollOffsetPixels)
                host.assertRowAt(15, 0)
                host.assertStable()
            }
        }
    }

    @Test
    public fun aDistantBackwardJumpKeepsItsLandingWhenColdRowsShrink() {
        for (kind in ForwardKind.entries) {
            ForwardHost(kind, TestRowHeights(16, count = 5)).use { host ->
                // Row 8 starts 72 px below the leading edge. Rows 3 through 7 are 16 px each.
                repeat(2) {
                    host.jump(50, -(42 * 96 + 72))
                    host.assertRowAt(3, -8)
                    host.assertRowAt(7, 56)
                    assertEquals(5 * kind.lanes, host.measuredCount)
                    host.assertMeasuredOnce()
                    host.assertStable()
                }
            }
        }
    }

    @Test
    public fun aColdBackwardJumpThatReachesTheStartFillsPastTheEstimatedWindow() {
        val rows = TestRowHeights(8, count = 3, first = 0, tailHeight = 128)
        for (kind in ForwardKind.entries) {
            val state = ParchmentState(5 * kind.lanes, -452)
            ForwardHost(kind, rows, state = state).use { host ->
                assertEquals(0L, state.scrollOffsetPixels)
                host.assertRowAt(0, 0)
                host.assertRowAt(3, 24)
                assertEquals(4 * kind.lanes, host.measuredCount)
                host.assertMeasuredOnce()
                host.assertStable()
            }
        }
    }

    @Test
    public fun anOverestimatedPredecessorCannotMoveABackwardJumpPastTheRequest() {
        val rows = TestRowHeights(24, count = 500, first = 0)
        for (kind in listOf(ForwardKind.COLUMN, ForwardKind.RTL_SHELF)) {
            ForwardHost(kind, rows, count = 500, estimate = 1_024).use { host ->
                repeat(2) {
                    host.jump(100, -300)
                    host.assertRowAt(87, -12)
                    host.assertRowAt(90, 60)
                    host.assertMeasuredOnce()
                    host.assertStable()
                }
            }
        }
    }

    @Test
    public fun aFarBackwardJumpLimitsSkippedRowsWhenAnEstimateCollapses() {
        val rows = TestRowHeights(1, count = 50_000, first = 0)
        ForwardHost(ForwardKind.COLUMN, rows, count = 50_000, estimate = 50_000).use { host ->
            host.jump(48_000, -45_000)
            assertTrue(host.measuredCount <= 96 + 64)
            host.assertMeasuredOnce()
            val visible = host.state.layoutInfo.visibleItemsInfo
            assertEquals(64, visible.size)
            assertTrue(visible.last().index < 48_000)
            assertEquals(0, visible.first().offset.y)
            assertEquals(63, visible.last().offset.y)
            host.assertStable()
        }
    }

    @Test
    public fun aBackwardJumpStopsAfterConsecutiveEmptyRows() {
        val rows = TestRowHeights(0, count = 1_000, first = 0)
        ForwardHost(ForwardKind.COLUMN, rows, count = 1_000, estimate = 1).use { host ->
            host.jump(900, -300)
            assertTrue(host.measuredCount <= 64)
            host.assertMeasuredOnce()
            host.assertStable()
        }
    }

    @Test
    public fun aDistantForwardJumpIncludesTheLeadingOverscanInItsLanding() {
        for (kind in listOf(ForwardKind.COLUMN, ForwardKind.RTL_SHELF)) {
            ForwardHost(kind, TestRowHeights(16, count = 8)).use { host ->
                host.state.candidateOverscanPx = 104
                repeat(2) {
                    host.jump(0, 3 * 96 + 104)
                    host.assertRowAt(3, -104)
                    host.assertRowAt(9, -8)
                    host.assertMeasuredOnce()
                    host.assertStable()
                }
            }
        }
    }

    @Test
    public fun overlappingBackwardScrollMeasuresPredecessorsWithoutMovingTheVisibleAnchor() {
        for (kind in ForwardKind.entries) {
            ForwardHost(kind, TestRowHeights(1, count = 16)).use { host ->
                host.jump(19, 0)
                host.move(-12)
                host.assertRowAt(7, 0)
                host.assertRowAt(19, 12)
                host.assertStable()
            }
        }
    }

    @Test
    public fun backwardMeasurementCarriesTheFractionAcrossAdjustedRowsAndClampsAtTheStart() {
        for (kind in ForwardKind.entries) {
            val target = ParchmentState(12 * kind.lanes, 0)
            ForwardHost(kind, TestRowHeights(1, count = 12, first = 0), state = target).use { host ->
                assertEquals(-1.25f, target.dispatchRawDelta(-1.25f), 0f)
                assertEquals(-0.25, target.scrollEngine.fraction, 0.0)
                assertEquals(-10.75f, target.dispatchRawDelta(-11f), 0f)
                assertEquals(0L, target.scrollOffsetPixels)
                assertEquals(0.0, target.scrollEngine.fraction, 0.0)
                host.assertRowAt(12, 12)
                host.assertStable()
            }
        }
    }

    @Test
    public fun overscanIncludesRowsBeforeTheLandingItemWithoutChangingTheirScrollDistance() {
        for (kind in listOf(ForwardKind.COLUMN, ForwardKind.RTL_SHELF)) {
            ForwardHost(kind, TestRowHeights(8, count = 20)).use { host ->
                host.state.candidateOverscanPx = 192
                host.move(1071)
                assertEquals(1071L, host.state.scrollOffsetPixels)
                host.assertStable()
            }
        }
    }

    @Test
    public fun finalGlideCorrectionKeepsTheSignedOffsetWhenTheTargetIsTallerThanEstimated() {
        for (kind in ForwardKind.entries) {
            for (edge in listOf(-7, 7)) {
                ForwardHost(kind, TestRowHeights(480, count = 50)).use { host ->
                    host.resize(384)
                    val glideClock =
                        FakeMonotonicFrameClock(stepNanos = 16_666_667L, advanceBeforeFrame = true) { frame ->
                            check(frame < 500)
                        }
                    runBlocking(glideClock) { host.state.animateScrollToItem(42 * kind.lanes, edge) }
                    host.assertRowAt(42, -edge)
                    host.assertStable()
                }
            }
        }
    }

    @Test
    public fun measuringAnOffscreenStickyHeaderKeepsTheSettledWindowAndDistance() {
        for (kind in listOf(ForwardKind.COLUMN, ForwardKind.RTL_SHELF)) {
            ForwardHost(kind, TestRowHeights(1), count = 12, sticky = true).use { host ->
                host.move(394)
                host.assertRowAt(3, 0)
                host.assertRowAt(4, -10)
                host.assertStable()
                host.resize(160)
                host.move(582)
                assertEquals(976L, host.state.scrollOffsetPixels)
                host.assertStable()
            }
        }
    }

    @Test
    public fun anObserverCanStartAClampedScrollDuringAnOrdinaryStep() {
        for (kind in ForwardKind.entries) {
            ForwardHost(kind, TestRowHeights(1, count = 4), count = 7).use { host ->
                val events = mutableListOf<Long>()
                val observer =
                    host.state.scrollEngine.observeScroll {
                        events.add(it)
                        if (it == 1L) assertEquals(227f, host.state.dispatchRawDelta(587f), 0f)
                    }
                assertEquals(1f, host.state.dispatchRawDelta(1f), 0f)
                observer.dispose()
                assertEquals(listOf(1L, 227L), events)
                assertEquals(228L, host.state.scrollOffsetPixels)
                host.assertRowAt(2, -36)
                host.assertStable()
            }
        }
    }

    @Test
    public fun anEmptyLandingRowDoesNotHideAClampedTailOrExceedTheZeroProgressLimit() {
        for (kind in listOf(ForwardKind.COLUMN, ForwardKind.RTL_SHELF)) {
            ForwardHost(kind, TestRowHeights(0, tailHeight = 1), count = 12).use { host ->
                host.resize(160)
                host.move(289, expected = 232)
                host.assertRowAt(2, -40)
                host.assertRowAt(11, 159)
                host.assertStable()
            }
            ForwardHost(kind, TestRowHeights(0, count = 200), count = 500, estimate = 1).use { host ->
                host.move(98)
                assertEquals(64, host.measuredCount)
                host.assertStable()
            }
        }
    }

    @Test
    public fun aFarSignedJumpMeasuresTheOriginalRowOnlyOnceEvenWhenPinned() {
        for (sticky in listOf(false, true)) {
            ForwardHost(ForwardKind.COLUMN, TestRowHeights(48), count = 10_000, sticky = sticky).use { host ->
                if (!sticky) host.pin(3)
                host.jump(3, Int.MAX_VALUE)
                host.assertRowAt(9_999, -32)
                host.assertMeasuredOnce()
                assertTrue(host.measuredCount <= 2)
                host.jump(3, Int.MIN_VALUE)
                host.assertRowAt(0, 0)
                host.assertMeasuredOnce()
                assertTrue(host.measuredCount <= 2)
            }
        }
    }

    @Test
    public fun aSignedJumpCanReachTheLastPixelOfARowTallerThanTheViewport() {
        for (kind in listOf(ForwardKind.COLUMN, ForwardKind.RTL_SHELF)) {
            ForwardHost(kind, TestRowHeights(480)).use { host ->
                host.jump(3, 479)
                host.assertRowAt(3, -479)
                host.assertRowAt(4, 1)
                host.assertMeasuredOnce()
                host.assertStable()
            }
        }
    }

    @Test
    public fun aViewportOfSkippedOnePixelRowsStillBackfillsTheShortTail() {
        val rows = TestRowHeights(1, count = 1_500, first = 0)
        ForwardHost(ForwardKind.COLUMN, rows, count = 1_500).use { host ->
            host.resize(600)
            host.jump(1_200, 500)
            host.assertRowAt(900, 0)
            host.assertRowAt(1_499, 599)
            assertEquals(600, host.measuredCount)
            host.assertMeasuredOnce()
            host.assertStable()
        }
    }

    @Test
    public fun aLocalForwardJumpCanCrossTwoViewportsOfOnePixelRows() {
        val rows = TestRowHeights(1, count = 1_500, first = 0)
        for (kind in ForwardKind.entries) {
            ForwardHost(kind, rows, count = 1_500, estimate = 1).use { host ->
                host.resize(120)
                host.jump(300, 240)
                host.assertRowAt(540, 0)
                host.assertRowAt(659, 119)
                host.assertMeasuredOnce()
                assertTrue(host.measuredCount <= 360 * kind.lanes)
                host.assertStable()
            }
        }
    }

    @Test
    public fun aFarJumpIntoAnOverestimateLimitsSkippedRowsBeforePlacingTheWindow() {
        val rows = TestRowHeights(1, count = 50_000, first = 0)
        ForwardHost(ForwardKind.COLUMN, rows, count = 50_000, estimate = 50_000).use { host ->
            host.jump(300, 45_000)
            assertTrue(host.measuredCount <= 1 + 96 + 64)
            host.assertMeasuredOnce()
            val visible = host.state.layoutInfo.visibleItemsInfo
            assertEquals(64, visible.size)
            assertEquals(0, visible.first().offset.y)
            assertEquals(63, visible.last().offset.y)
            host.assertStable()
        }
    }

    @Test
    public fun signedJumpsAndUpwardHealingStillPreserveTheirOriginalTarget() {
        for (kind in ForwardKind.entries) {
            val target = ParchmentState(3 * kind.lanes, 7)
            ForwardHost(kind, TestRowHeights(480), state = target).use { host ->
                host.assertRowAt(3, -7)
            }
            ForwardHost(kind, TestRowHeights(480)).use { host ->
                host.jump(4, 7)
                host.assertRowAt(4, -7)
                host.move(-31)
                host.assertRowAt(4, 24)
                host.jump(4, -7)
                host.assertRowAt(4, 7)
            }
        }
    }
}

private enum class ForwardKind(
    val lanes: Int,
) {
    COLUMN(1),
    RTL_SHELF(1),
    GRID(2),
    CUSTOM_GRID(2),
}

private class TestRowHeights(
    private val height: Int,
    private val count: Int = 1,
    private val first: Int = 3,
    private val tailHeight: Int = 96,
    val spacing: Int = 0,
) {
    fun heightOf(row: Int): Int =
        when {
            row < first -> 96
            row < first + count -> height
            else -> tailHeight
        }
}

private class ForwardHost(
    private val kind: ForwardKind,
    rows: TestRowHeights,
    count: Int = 100,
    val state: ParchmentState = ParchmentState(),
    estimate: Int? = null,
    sticky: Boolean = false,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val vertical = kind != ForwardKind.RTL_SHELF
    private val direction = if (vertical) LayoutDirection.Ltr else LayoutDirection.Rtl
    private var bounds = if (vertical) Constraints.fixed(192, 64) else Constraints.fixed(64, 192)
    private val measured = mutableListOf<Int>()
    private val measureScope =
        createCircularAxisMeasureScope(direction, vertical) { index ->
            measured.add(index)
            rows.heightOf(index / kind.lanes)
        }
    private val controller =
        if (kind.lanes > 1) {
            val tiles = PatternItemProvider.collect { items(count * kind.lanes, key = { it.toLong() }) { _ -> } }
            val lookup = if (kind == ForwardKind.CUSTOM_GRID) GridSpanSizeLookup { _, _ -> 1 } else null
            val config = GridLayoutConfig(kind.lanes, 0, 0, rows.spacing, lookup, PaddingValues())
            GridLayoutController(state, mutableStateOf(tiles), scope, null).apply {
                sync(config, GridLayoutFlags(animationsDisabled = true))
            }
        } else {
            val spacing = rows.spacing
            val tracker = StickyPinTracker()
            val rows =
                ListItemProvider.collect(tracker) {
                    if (sticky) {
                        items(3, key = { it.toLong() }) { _ -> }
                        stickyHeader(3L) {}
                        items(count - 4, key = { it + 4L }) { _ -> }
                    } else {
                        items(count, key = { it.toLong() }) { _ -> }
                    }
                }
            val orientation = if (vertical) Orientation.Vertical else Orientation.Horizontal
            val provider = estimate?.let { ParchmentItemExtentProvider { _, _ -> it } }
            val config = ListLayoutConfig(orientation, spacing, provider, 0, PaddingValues(), ListLayoutFlags(false))
            ListLayoutController(state, mutableStateOf(rows), tracker, scope, null).apply {
                sync(config, false, false, true)
            }
        }

    init {
        state.prefetchConfig = ParchmentPrefetchConfig.Disabled
        state.attach(controller, controller)
        state.scrollEngine.layoutDirection = direction
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement { measure() })
        measure()
    }

    fun resize(viewport: Int) {
        measured.clear()
        bounds = if (vertical) Constraints.fixed(192, viewport) else Constraints.fixed(viewport, 192)
        measure()
    }

    private fun measure() {
        val start = measured.size
        with(controller) { measureScope.measure(bounds) }.placeChildren()
        val pass = measured.subList(start, measured.size)
        assertEquals(pass.distinct(), pass)
    }

    fun pin(row: Int) {
        val index = row * kind.lanes
        val key = index.toLong()
        val node = ItemElement(controller, key, index, null).create()
        state.focusMemory.setRestorationEnabled(true)
        state.focusMemory.onFocusChanged(key, node, true)
        state.focusMemory.onFocusChanged(key, node, false)
        assertEquals(index, FocusNav.collectPinnedIndices(state, controller).single())
    }

    fun jump(
        row: Int,
        offset: Int,
    ) {
        measured.clear()
        runBlocking { state.scrollToItem(row * kind.lanes, offset) }
    }

    fun dispatch(delta: Float): Float {
        measured.clear()
        return state.dispatchRawDelta(delta)
    }

    fun move(
        delta: Int,
        expected: Int = delta,
    ) {
        var observed = 0L
        val subscription = state.scrollEngine.observeScroll { observed += it }
        val consumed = dispatch(delta.toFloat())
        subscription.dispose()
        assertEquals(expected.toFloat(), consumed, 0f)
        assertEquals(expected.toLong(), observed)
        assertEquals(observed, state.scrollEngine.lastConsumedPixels)
    }

    fun assertStable() {
        measured.clear()
        val layout = state.layoutInfo
        val anchor = state.anchor
        measure()
        assertEquals(layout, state.layoutInfo)
        assertEquals(anchor, state.anchor)
    }

    fun assertRowAt(
        row: Int,
        expected: Int,
    ) {
        val item = state.layoutInfo.visibleItemsInfo.single { it.index == row * kind.lanes }
        val logical = if (vertical) item.offset.y else bounds.maxWidth - item.offset.x - item.size.width
        assertEquals(expected, logical)
    }

    val measuredCount: Int get() = measured.size

    fun assertMeasuredOnce() {
        assertEquals(measured.distinct(), measured)
    }

    override fun close() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}
