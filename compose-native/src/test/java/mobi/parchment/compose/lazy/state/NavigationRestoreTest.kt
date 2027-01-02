// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentScrollOutcome
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.core.observeScroll
import mobi.parchment.compose.lazy.internal.layout.BaseParchmentLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.internal.motion.MultiLayerParallaxCache
import mobi.parchment.compose.lazy.internal.motion.MultiLayerStageParams
import mobi.parchment.compose.lazy.internal.motion.ParallaxSceneEntry
import mobi.parchment.compose.lazy.internal.motion.ParallaxStageResolver
import mobi.parchment.compose.lazy.internal.motion.StageForeground
import mobi.parchment.compose.lazy.internal.motion.measureMultiLayerStage
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.revealItem
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.axisScope
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.compose.lazy.testing.createFakeSubcomposeScope
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class NavigationRestoreTest {
    private val ids = (100L until 140L).toList()
    private val moved = ids.toMutableList().apply { add(16, removeAt(12)) }
    private val circular = listOf(Kind.LIST, Kind.SHELF, Kind.PATTERN, Kind.PAGER)

    @Test
    fun leavingCircularModeKeepsTheMeasuredKeyAndEdge() {
        for (kind in circular) {
            Host(kind).use { host ->
                host.circular = true
                host.load(ids)
                host.jump(12, 7)
                val saved = roundTrip(host.state)
                host.circular = false
                host.measure()
                Host(kind, saved).use { fresh ->
                    fresh.load(ids)
                    assertEquals(kind.name, ParchmentAnchor(112L, 12, -7), fresh.state.anchor)
                    assertEquals(kind.name, fresh.state.anchor, host.state.anchor)
                    assertEquals(kind.name, fresh.state.scrollOffsetPixels, host.state.scrollOffsetPixels)
                }
                host.circular = true
                host.measure()
                assertEquals(kind.name, ParchmentAnchor(112L, 12, -7), host.state.anchor)
            }
        }
    }

    @Test
    fun leavingCircularModeThroughZeroSizeUsesTheMovedKey() {
        for (kind in circular) {
            Host(kind).use { host ->
                host.circular = true
                host.load(ids)
                host.jump(12, 7)
                host.size = 0
                host.circular = false
                host.load(moved)
                host.size = 288
                host.measure()
                assertEquals(kind.name, ParchmentAnchor(112L, 16, -7), host.state.anchor)
            }
        }
    }

    @Test
    fun livePagerReorderMatchesRestoreOnEitherSideOfThePageStart() {
        for (ring in listOf(false, true)) {
            for (offset in listOf(-7, 7)) {
                verifyPagerReorder(ring, offset)
            }
        }
    }

    private fun verifyPagerReorder(
        ring: Boolean,
        offset: Int,
    ) {
        Host(Kind.PAGER).use { host ->
            host.circular = ring
            host.load(ids)
            host.jump(12, offset)
            val saved = roundTrip(host.state)
            host.load(moved)
            Host(Kind.PAGER, saved).use { fresh ->
                fresh.circular = ring
                fresh.load(moved)
                assertEquals(ParchmentAnchor(112L, 16, -offset), fresh.state.anchor)
                assertEquals(fresh.state.anchor, host.state.anchor)
            }
        }
    }

    @Test
    fun dragUsesTheMovedKeyBeforeItsFirstRemeasure() {
        for (ring in listOf(false, true)) {
            Host(Kind.PAGER).use { host ->
                host.circular = ring
                host.load(ids)
                host.jump(12, 7)
                runBlocking {
                    host.state.scroll(MutatePriority.UserInput) {
                        host.rows = moved
                        assertEquals(24f, scrollBy(24f), 0f)
                        host.assertEdge(16, 31)
                        host.rows = ids
                        assertEquals(-48f, scrollBy(-48f), 0f)
                        host.assertEdge(12, -17)
                    }
                }
            }
        }
    }

    @Test
    fun dragUsesTheNewPageSizeWhenTheViewportChangesBeforeMeasurement() {
        Host(Kind.PAGER).use { host ->
            host.load(ids)
            host.jump(12, 7)
            host.size = 144
            assertEquals(7f, host.state.dispatchRawDelta(7f), 0f)
            host.assertEdge(12, 14)
            assertEquals(12 * 144L + 14L, host.state.scrollOffsetPixels)
        }
    }

    @Test
    fun rawDeltaClampsToTheNewBoundsAndCanLeaveTheOldEnd() {
        Host(Kind.PAGER).use { host ->
            host.load(ids)
            host.jump(12, -7)
            host.rows = ids.toMutableList().apply { add(removeAt(12)) }
            assertEquals(7f, host.state.dispatchRawDelta(24f), 0f)
            host.assertEdge(ids.lastIndex, 0)
            host.rows = ids
            assertEquals(7f, host.state.dispatchRawDelta(7f), 0f)
            host.assertEdge(12, 7)
            host.rows = ids.toMutableList().apply { add(0, removeAt(12)) }
            assertEquals(-7f, host.state.dispatchRawDelta(-24f), 0f)
            host.assertEdge(0, 0)
        }
    }

    @Test
    fun measuredPagesRetainFractionalInputAndSkipUnneededLayout() {
        Host(Kind.PAGER).use { host ->
            host.load(ids)
            val initial = host.requests
            assertEquals(0f, host.state.dispatchRawDelta(-24f), 0f)
            assertEquals(0.25f, host.state.dispatchRawDelta(0.25f), 0f)
            assertEquals(initial, host.requests)
            assertEquals(0.25, host.state.scrollEngine.fraction, 0.0)
            host.defer = true
            assertEquals(24f, host.state.dispatchRawDelta(24f), 0f)
            assertEquals(initial + 1, host.requests)
            host.defer = false
            host.measure()
            host.assertEdge(0, 24)
            assertEquals(0.25, host.state.scrollEngine.fraction, 0.0)
        }
    }

    @Test
    fun deferredDragSurvivesResizeAndReorderWithoutAnotherScrollEvent() {
        for (ring in listOf(false, true)) {
            val host = Host(Kind.PAGER)
            host.circular = ring
            host.load(ids)
            host.jump(12, 7)
            val events = mutableListOf<Long>()
            val subscription = host.state.scrollEngine.observeScroll(events::add)
            try {
                host.defer = true
                assertEquals(24f, host.state.dispatchRawDelta(24f), 0f)
                assertEquals(-5.25f, host.state.dispatchRawDelta(-5.25f), 0f)
                host.rows = moved
                assertEquals(0f, host.state.dispatchRawDelta(8f), 0f)
                host.defer = false
                host.size = 144
                host.measure()
                host.assertEdge(16, 26)
                assertEquals(-0.25, host.state.scrollEngine.fraction, 0.0)
                host.load(ids)
                host.assertEdge(12, 26)
                assertEquals(listOf(24L, -5L), events)
            } finally {
                subscription.dispose()
                host.close()
            }
        }
    }

    @Test
    fun aFreshDragStartsAfterDeferredInputOnTheMovedPage() {
        val host = Host(Kind.PAGER)
        try {
            host.load(ids)
            host.jump(12, 7)
            host.defer = true
            assertEquals(24f, host.state.dispatchRawDelta(24f), 0f)
            host.rows = moved
            host.defer = false
            assertEquals(-8f, host.state.dispatchRawDelta(-8f), 0f)
            host.assertEdge(16, 23)
            assertEquals(-8L, host.state.scrollEngine.lastConsumedPixels)
        } finally {
            host.close()
        }
    }

    @Test
    fun rejectedCommandsKeepDeferredMotionThroughAResize() {
        val host = Host(Kind.PAGER)
        try {
            host.load(ids)
            host.jump(12, 7)
            host.defer = true
            assertEquals(24.25f, host.state.dispatchRawDelta(24.25f), 0f)
            runBlocking {
                val result = host.state.revealItem(-1L, animate = false)
                assertEquals(ParchmentScrollOutcome.TARGET_REMOVED, result)
                assertEquals(-8f, host.state.dispatchRawDelta(-8f), 0f)
                host.state.scroll(MutatePriority.UserInput) {
                    val blocked = launch { host.state.scrollToItem(5) }
                    blocked.join()
                    assertTrue(blocked.isCancelled)
                }
            }
            host.size = 144
            host.load(moved)
            host.assertEdge(16, 23)
            assertEquals(0.25, host.state.scrollEngine.fraction, 0.0)
        } finally {
            host.close()
        }
    }

    @Test
    fun queuedJumpDiscardsEarlierDeferredMotionOnResize() {
        val host = Host(Kind.PAGER)
        try {
            host.load(ids)
            host.jump(12, 7)
            host.defer = true
            assertEquals(24.25f, host.state.dispatchRawDelta(24.25f), 0f)
            host.rows = moved
            host.jump(5, 3)
            host.size = 144
            host.measure()
            host.assertEdge(5, 3)
            assertEquals(0.0, host.state.scrollEngine.fraction, 0.0)
        } finally {
            host.close()
        }
    }

    @Test
    fun aJumpAndAnEmptyResetEachDiscardDeferredMotion() {
        val host = Host(Kind.PAGER)
        try {
            host.load(ids)
            host.jump(12, 7)
            host.defer = true
            assertEquals(24.25f, host.state.dispatchRawDelta(24.25f), 0f)
            host.jump(5, 3)
            host.size = 144
            host.load(moved)
            host.assertEdge(5, 3)
            assertEquals(0.0, host.state.scrollEngine.fraction, 0.0)
            assertEquals(24.25f, host.state.dispatchRawDelta(24.25f), 0f)
            host.load(emptyList())
            host.circular = true
            host.load(ids)
            host.assertEdge(0, 0)
            assertEquals(0.0, host.state.scrollEngine.fraction, 0.0)
        } finally {
            host.close()
        }
    }

    @Test
    fun unmeasuredEditsCannotConsumeInputOrReplayItAfterReset() {
        Host(Kind.PAGER).use { host ->
            host.load(ids)
            host.jump(12, 7)
            host.defer = true
            host.rows = moved
            assertEquals(0f, host.state.dispatchRawDelta(24f), 0f)
            host.defer = false
            host.measure()
            host.assertEdge(16, 7)
            host.rows = emptyList()
            assertEquals(0f, host.state.dispatchRawDelta(-24f), 0f)
            assertEquals(0L, host.state.scrollOffsetPixels)
            host.load(ids)
            host.assertEdge(0, 0)
        }
    }

    @Test
    fun deferredDragKeepsOnlyThePixelsAcceptedAtThePreviousEnd() {
        val host = Host(Kind.PAGER)
        try {
            host.load(ids)
            host.jump(ids.lastIndex, -7)
            host.defer = true
            assertEquals(7f, host.state.dispatchRawDelta(24f), 0f)
            val reordered = ids.toMutableList()
            val key = reordered.removeAt(ids.lastIndex)
            reordered.add(12, key)
            host.load(reordered)
            host.assertEdge(12, 0)
        } finally {
            host.close()
        }
    }

    @Test
    fun reorderedBoundsClampDeferredPixelsAndFractions() {
        for (delta in listOf(-24.25f, -7.25f, 7.25f, 24.25f)) {
            val destination = if (delta > 0f) ids.lastIndex else 0
            val edge = if (delta > 0f) -7 else 7
            val host = Host(Kind.PAGER)
            try {
                host.load(ids)
                host.jump(12, edge)
                host.defer = true
                assertEquals(delta, host.state.dispatchRawDelta(delta), 0f)
                val reordered = ids.toMutableList()
                val key = reordered.removeAt(12)
                reordered.add(destination, key)
                host.load(reordered)
                host.assertEdge(destination, 0)
                assertEquals(0.0, host.state.scrollEngine.fraction, 0.0)
            } finally {
                host.close()
            }
        }
    }

    @Test
    fun indexInputWinsOverTheMovedReadingKey() {
        Host(Kind.PAGER).use { host ->
            host.load(ids)
            host.jump(12, 7)
            host.rows = moved
            host.defer = true
            assertTrue(host.scrollToIndex(4))
            host.defer = false
            host.measure()
            host.assertEdge(4, 0)
            host.size = 144
            assertTrue(host.scrollToIndex(12))
            host.assertEdge(12, 0)
        }
    }

    @Test
    fun currentCircularJumpUsesNearestOccurrenceAcrossTheSeam() {
        for (kind in circular) {
            Host(kind).use { host ->
                host.circular = true
                host.load(ids)
                val origin = host.state.scrollOffsetPixels
                host.jump(ids.lastIndex, 0)
                val distance = if (kind == Kind.PAGER) host.size else 96
                assertEquals(kind.name, origin - distance, host.state.scrollOffsetPixels)
            }
        }
    }

    @Test
    fun filterAndJumpToStartWinsOverClampedOldAnchor() = verifyBeforeMeasure(ids.take(8), 0, 0)

    @Test
    fun appendAndJumpBeyondOldCountUsesNewBounds() = verifyBeforeMeasure(ids + (140L until 180L), 65, 5)

    @Test
    fun reorderAndJumpWithPreviousItemVisibleUsesTheNewOrdinal() = verifyBeforeMeasure(moved, 4, -5)

    @Test
    fun prependAndJumpWinsOverReadingAnchor() = verifyBeforeMeasure(listOf(98L, 99L) + ids, 4, 5)

    @Test
    fun circularReorderAndJumpWinsOverReadingAnchor() = verifyBeforeMeasure(moved, 4, 5, ring = true)

    private fun verifyBeforeMeasure(
        rows: List<Long>,
        index: Int,
        offset: Int,
        ring: Boolean = false,
    ) {
        val kinds = if (ring) circular else Kind.entries
        for (kind in kinds) {
            Host(kind).use { host ->
                host.circular = ring
                host.load(ids)
                host.jump(12, 7)
                host.rows = rows
                host.jump(index, offset)
                host.assertEdge(index, offset)
                host.measure()
                host.assertEdge(index, offset)
                assertEquals(2, host.state.scrollCommandGeneration)
                assertNull(host.state.pendingTarget)
                assertEquals(-1, host.state.pendingJumpIndex)
            }
        }
    }

    @Test
    fun latestJumpSurvivesDeferredRemeasureAndSave() {
        for (kind in Kind.entries) {
            val saved =
                Host(kind).use { host ->
                    host.load(ids)
                    host.jump(12, 7)
                    host.defer = true
                    host.rows = moved
                    host.jump(5, 12)
                    host.jump(23, -8)
                    roundTrip(host.state)
                }
            Host(kind, saved).use { host ->
                host.load(emptyList())
                host.size = 0
                host.load(moved)
                host.size = 288
                host.measure()
                host.assertEdge(23, -8)
            }
        }
    }

    @Test
    fun jumpIntoCollapsedViewportSurvivesEmptyDataAndRestoresOnce() {
        for (kind in Kind.entries) {
            Host(kind).use { host ->
                host.load(ids)
                host.jump(12, 7)
                host.size = 0
                host.jump(8, 7)
                host.load(emptyList())
                host.size = 288
                host.load(moved)
                host.assertEdge(8, 7)
                host.load(listOf(99L) + moved)
                host.assertEdge(9, 7)
            }
        }
    }

    @Test
    fun sameProviderGenerationChangeUsesNewEstimates() {
        for (kind in listOf(Kind.LIST, Kind.SHELF)) {
            Host(kind).use { host ->
                host.estimates = Estimates()
                host.load(ids)
                host.jump(12, 7)
                host.extent = 144
                requireNotNull(host.estimates).value = host.extent
                host.jump(24, 5)
                host.assertEdge(24, 5)
                assertEquals(24 * 144L + 5, host.state.scrollOffsetPixels)
            }
        }
    }

    @Test
    fun jumpAtModeChangeUsesCurrentOrdinalAndSignedEdge() {
        for (kind in circular) {
            Host(kind).use { host ->
                host.load(ids)
                host.jump(12, 7)
                host.circular = true
                host.jump(4, -5)
                host.assertEdge(4, -5)
                host.circular = false
                host.jump(8, 6)
                host.assertEdge(8, 6)
            }
        }
    }

    @Test
    fun jumpBeforeResizeUsesNewViewport() {
        Host(Kind.PAGER).use { host ->
            host.load(ids)
            host.jump(12, 7)
            host.size = 216
            host.jump(8, -5)
            host.assertEdge(8, -5)
        }
    }

    @Test
    fun jumpBeatsFollowTailAndLaterOrdinaryAppendStillFollows() {
        Host(Kind.LIST).use { host ->
            host.followTail = 24
            host.load(ids)
            host.jump(ids.lastIndex, 0)
            host.rows = ids + (140L until 180L)
            host.jump(37, 5)
            host.assertEdge(37, 5)
            host.jump(host.rows.lastIndex, 0)
            host.load(host.rows + 180L)
            assertEquals(host.state.scrollEngine.maximum, host.state.scrollOffsetPixels)
        }
    }

    @Test
    fun sameSnapshotJumpSavedBeforeRemeasureSupersedesPublishedKey() {
        for (kind in Kind.entries) {
            Host(kind).use { host ->
                host.load(ids)
                host.jump(12, 7)
                host.defer = true
                host.jump(4, -5)
                Host(kind, roundTrip(host.state)).use { restored ->
                    restored.load(moved)
                    restored.assertEdge(4, -5)
                }
            }
        }
    }

    @Test
    fun freshProviderJumpReplacesAnimationWithoutReplayingEitherCommand() {
        val clock = BroadcastFrameClock()
        Host(Kind.LIST).use { host ->
            host.load(ids)
            runBlocking(clock) {
                val job = launch { host.state.animateScrollToItem(14) }
                repeat(5) { frame ->
                    yield()
                    clock.sendFrame(frame * 16_000_000L)
                }
                yield()
                assertTrue(host.state.scrollOffsetPixels > 0L)
                host.rows = moved
                host.state.scrollToItem(4, 5)
                job.join()
                assertTrue(job.isCancelled)
            }
            host.assertEdge(4, 5)
            assertNull(host.state.scrollEngine.animationOwner)
            host.load(listOf(99L) + moved)
            host.assertEdge(5, 5)
        }
    }

    @Test
    fun animateToAppendedPageFromPreviousEndRefreshesBoundsFirst() {
        val clock = BroadcastFrameClock()
        Host(Kind.PAGER).use { host ->
            host.load(ids)
            host.jump(ids.lastIndex, 0)
            host.rows = ids + (140L until 180L)
            runBlocking(clock) {
                val job = launch { host.state.animateScrollToItem(65, 5) }
                repeat(90) { frame ->
                    yield()
                    clock.sendFrame(frame * 16_000_000L)
                }
                yield()
                assertTrue(job.isCompleted)
            }
            host.assertEdge(65, 5)
            assertNull(host.state.scrollEngine.animationOwner)
        }
    }

    @Test
    fun revealIgnoresStaleVisibilityWhenThePreviouslyVisibleKeyMovesAway() {
        for (kind in Kind.entries) {
            Host(kind).use { host ->
                host.load(ids)
                host.jump(12, 0)
                host.rows = moved
                val result = runBlocking { host.state.revealItem(112L, animate = false) }
                assertEquals(kind.name, ParchmentScrollOutcome.COMPLETED, result)
                host.assertEdge(16, 0)
            }
        }
    }

    @Test
    fun revealingANewKeyBeforeMeasureUsesTheNewCount() {
        for (kind in Kind.entries) {
            Host(kind).use { host ->
                host.load(ids)
                host.jump(12, 7)
                host.rows = ids + (140L until 180L)
                val result = runBlocking { host.state.revealItem(165L, animate = false) }
                assertEquals(kind.name, ParchmentScrollOutcome.COMPLETED, result)
                host.assertEdge(65, 0)
            }
        }
    }

    @Test
    fun parallaxJumpBeforeRebuildingForegroundUsesTheNewStrip() {
        val state = ParchmentState()
        val resolver = ParallaxStageResolver(state)
        val scope = createFakeSubcomposeScope(ArrayList())
        val cache = MultiLayerParallaxCache()
        val size = Constraints.fixed(96, 288)

        fun measure(rows: List<Long>) {
            val scenes = rows.map { ParallaxSceneEntry(it, 96) }
            val foreground = StageForeground(scenes, 0, PaddingValues())
            val params = MultiLayerStageParams(foreground, emptyList(), ParallaxOptions.DEFAULT, false, false)
            scope.measureMultiLayerStage(size, params, resolver, cache, {}).placeChildren()
        }
        state.attach(resolver, resolver)
        try {
            measure(ids)
            runBlocking { state.scrollToItem(12, 7) }
            measure(ids)
            assertEquals(ParchmentAnchor(112L, 12, -7), state.anchor)
            runBlocking { state.scrollToItem(65, 5) }
            measure(ids + (140L until 180L))
            assertEquals(ParchmentAnchor(165L, 65, -5), state.anchor)
        } finally {
            state.detach(resolver)
        }
    }

    private fun roundTrip(state: ParchmentState): ParchmentState {
        val bundle = with(ParchmentState.Saver) { AlwaysAllowSaverScope.save(state) }
        return requireNotNull(ParchmentState.Saver.restore(requireNotNull(bundle)))
    }

    internal enum class Kind { LIST, SHELF, GRID, MASONRY, JUSTIFIED, PATTERN, PAGER }

    internal class Estimates : ParchmentItemExtentProvider {
        var value = 96
        var onGenerationRead: (() -> Unit)? = null

        override fun getItemExtent(
            position: Int,
            vertical: Boolean,
        ): Int = value

        override fun getItemExtentGeneration(vertical: Boolean): Long {
            onGenerationRead?.invoke()
            return value.toLong()
        }
    }

    internal class Host(
        private val kind: Kind,
        val state: ParchmentState = ParchmentState(),
        val direction: LayoutDirection = LayoutDirection.Ltr,
    ) : Remeasurement,
        AutoCloseable {
        var rows by mutableStateOf(emptyList<Long>())
        var size = 288
        var breadth = 96
        var followTail = 0
        var prepend: PrependAnchorOptions = PrependAnchorCore.DEFAULT_OPTIONS
        var extent = 96
        var spacing = 0
        var estimates: Estimates? = null
        var circular = false
        var defer = false
        var requests = 0
        var padding = PaddingValues()
        var clip = false
        var reverse = false
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        private val tracker = StickyPinTracker()
        private val list =
            derivedStateOf {
                ListItemProvider.collect(tracker, state.pinnedItems) { items(rows, key = { it }) { _ -> } }
            }
        private val patterns =
            derivedStateOf {
                PatternItemProvider.collect(state.pinnedItems) { items(rows, key = { it }) { _ -> } }
            }
        private val vertical = kind != Kind.SHELF
        private val orientation = if (vertical) Orientation.Vertical else Orientation.Horizontal
        private val measureScope = createCircularAxisMeasureScope(direction, vertical) { extent }
        private val pattern = parchmentPattern(orientation) { group(GridPatternItemDefinition(0, 0, 1, 1)) }
        var ratios = ItemAspectRatios { 1f }
        val controller: BaseParchmentLayoutController =
            when (kind) {
                Kind.LIST, Kind.SHELF -> ListLayoutController(state, list, tracker, scope, null)
                Kind.GRID -> GridLayoutController(state, patterns, scope, null)
                Kind.MASONRY, Kind.JUSTIFIED -> SpatialGridController(state, patterns, scope, null)
                Kind.PATTERN -> PatternLayoutController(state, patterns, scope, null)
                Kind.PAGER -> PagerLayoutController(state, patterns, scope, null)
            }

        init {
            state.prefetchConfig = ParchmentPrefetchConfig.Disabled
            state.attach(controller, controller)
            state.scrollEngine.layoutDirection = direction
            state.scrollEngine.onRemeasurementAvailable(this)
        }

        override fun forceRemeasure() {
            requests++
            if (!defer) measure()
        }

        fun load(ids: List<Long>) {
            rows = ids
            measure()
        }

        fun scrollToIndex(index: Int): Boolean = controller.scrollToIndex(index)

        fun jump(
            index: Int,
            offset: Int,
        ) = runBlocking { state.scrollToItem(index, offset) }

        fun assertEdge(
            index: Int,
            offset: Int,
        ) {
            val items = state.layoutInfo.visibleItemsInfo
            val target = items.singleOrNull { it.index == index }
            assertTrue("$kind expected $index in ${items.map { it.index }}", target != null)
            assertEquals(kind.name, rows[index], requireNotNull(target).key)
            assertEquals(kind.name, -offset, if (vertical) target.offset.y else target.offset.x)
        }

        fun measure() = measureWithoutPlacement().placeChildren()

        fun measureWithoutPlacement(lookahead: Boolean = false): MeasureResult {
            when (controller) {
                is ListLayoutController -> {
                    val flags = ListLayoutFlags(reverse, circular, prepend)
                    val config = ListLayoutConfig(orientation, spacing, estimates, followTail, padding, flags)
                    controller.sync(config, clip = clip, inspection = false, disableAnimations = true)
                }
                is GridLayoutController ->
                    controller.sync(
                        GridLayoutConfig(1, 0, 0, 0, null, padding),
                        GridLayoutFlags(animationsDisabled = true, prependOptions = prepend),
                    )
                is SpatialGridController ->
                    controller.sync(
                        SpatialGridConfig(kind == Kind.MASONRY, ratios, 1, 96, 0, 0),
                        SpatialGridFlags(padding, false, false, false, true, prepend),
                    )
                is PatternLayoutController -> {
                    val flags = PatternLayoutFlags(false, false, circular, prepend)
                    controller.sync(PatternLayoutConfig(pattern, 0, 1f, padding, flags), false, true)
                }
                is PagerLayoutController ->
                    controller.sync(PagerLayoutConfig(orientation, circular, 0, padding, false), true)
            }
            val bounds = if (vertical) Constraints.fixed(breadth, size) else Constraints.fixed(size, breadth)
            val current =
                if (lookahead) {
                    FakeMeasureScope(direction, density = 1f, isLookingAhead = true, parentWidth = 1038)
                        .axisScope(vertical) { extent }
                } else {
                    measureScope
                }
            return with(controller) { current.measure(bounds) }
        }

        override fun close() {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
        }
    }
}
