// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import android.os.Bundle
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.MutableSpatialPose
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.layout.BaseParchmentLayoutController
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
import mobi.parchment.compose.lazy.internal.motion.CardTransformNode
import mobi.parchment.compose.lazy.internal.motion.populateSpatialPose
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.DeterministicComposeFuzzHarness
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.TestNoopRemeasurement
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.compose.lazy.testing.fakeMeasurableFor
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class NativeMeasureRestoreTest {
    private val ids = (100L until 140L).toList()

    @Test
    fun cullingUsesProjectedEdgesAndRespectsLivePaddingChanges() {
        val state = ParchmentState()
        val padding = PaddingValues(top = 56.dp, bottom = 38.dp)
        RestoreHost(Surface.LIST, state).use { host ->
            host.measure(ids, padding = padding)
            val unclipped = state.layoutInfo
            assertTrue(placesCard(state, translation = -96f))
            assertTrue(placesCard(state, translation = 206f))
            host.measure(ids, padding = padding, clipped = true)
            assertFalse(placesCard(state, translation = -96f))
            assertFalse(placesCard(state, translation = 206f))
            assertTrue(placesCard(state, translation = -95f))
            assertTrue(placesCard(state, translation = 205f))
            assertFalse(placesCard(state, translation = 0f, alpha = 0f))
            assertFalse(unclipped == state.layoutInfo)
            assertFalse(unclipped.hashCode() == state.layoutInfo.hashCode())
        }
    }

    @Test
    fun projectedCardsUnderCrossAxisInsetsAreCulledOnlyWithClipping() {
        val state = ParchmentState()
        val padding = PaddingValues(start = 20.dp, end = 30.dp)
        RestoreHost(Surface.LIST, state).use { host ->
            host.measure(ids, width = 146, padding = padding)
            assertTrue(placesCard(state, 0f, horizontal = -96f))
            assertTrue(placesCard(state, 0f, horizontal = 96f))
            host.measure(ids, width = 146, padding = padding, clipped = true)
            assertFalse(placesCard(state, 0f, horizontal = -96f))
            assertFalse(placesCard(state, 0f, horizontal = 96f))
            assertTrue(placesCard(state, 0f, horizontal = 95f))
        }
    }

    private fun placesCard(
        state: ParchmentState,
        translation: Float,
        alpha: Float = 1f,
        horizontal: Float = 0f,
    ): Boolean {
        val policy =
            ParchmentSpatialMotionPolicy {
                translationY = translation
                translationX = horizontal
                this.alpha = alpha
            }
        val card = FakePlaceable(96, 96)
        val measurable = fakeMeasurableFor(card)
        val node = CardTransformNode(state, 0, policy, 0, cullOffscreen = true)
        val result = with(node) { FakeMeasureScope().measure(measurable, Constraints.fixed(96, 96)) }
        result.placeChildren()
        return card.placedAt != null
    }

    @Test
    fun measuredPaddingRestrictsMotionVisibilityOnlyWhenClipped() {
        for (surface in listOf(Surface.LIST, Surface.GRID, Surface.MASONRY, Surface.JUSTIFIED, Surface.PATTERN)) {
            val state = ParchmentState()
            RestoreHost(surface, state).use { host ->
                val padding = PaddingValues(top = 56.dp, bottom = 38.dp)
                host.measure(ids, padding = padding)
                state.scrollEngine.jumpTo(40L)
                for (clipped in listOf(false, true, false)) {
                    host.measure(ids, padding = padding, clipped = clipped)
                    assertMotionVisibility(state.layoutInfo, surface, clipped)
                }
            }
        }
    }

    private fun assertMotionVisibility(
        info: ParchmentLayoutInfo,
        surface: Surface,
        clipped: Boolean,
    ) {
        val first = info.visibleItemsInfo.first()
        val pose = requireNotNull(ParchmentMotionPose.compute(info, first.index))
        val expected = if (clipped) 56f / 96f else 1f
        assertEquals(surface.name, expected, pose.visibleFraction, 0.001f)
        val cached = MutableSpatialPose()
        populateSpatialPose(info, first, 0f, cached)
        assertEquals(surface.name, expected, cached.visibleFraction, 0.001f)
    }

    @Test
    fun listSurvivesLoadingAndCollapsedMeasuresUntilLiveClear() = verifyRestore(Surface.LIST)

    @Test
    fun gridSurvivesLoadingAndCollapsedMeasuresUntilLiveClear() = verifyRestore(Surface.GRID)

    @Test
    fun masonrySurvivesLoadingAndCollapsedMeasuresUntilLiveClear() = verifyRestore(Surface.MASONRY)

    @Test
    fun justifiedSurvivesLoadingAndCollapsedMeasuresUntilLiveClear() = verifyRestore(Surface.JUSTIFIED)

    @Test
    fun patternSurvivesLoadingAndCollapsedMeasuresUntilLiveClear() = verifyRestore(Surface.PATTERN)

    @Test
    fun finitePagerSurvivesLoadingAndCollapsedMeasuresUntilLiveClear() = verifyRestore(Surface.PAGER)

    @Test
    fun carouselSurvivesLoadingAndCollapsedMeasuresUntilLiveClear() = verifyRestore(Surface.CAROUSEL)

    @Test
    fun listJumpKeepsTheRequestedEdgeWhenTheTargetMeasuresShorterOrTaller() = verifyMeasuredJump(Surface.LIST)

    @Test
    fun gridJumpKeepsTheRequestedEdgeWhenTheTargetBandMeasuresShorterOrTaller() = verifyMeasuredJump(Surface.GRID)

    @Test
    fun listJumpsCompensateForMeasurementsBeforeTheRequestedItem() = verifySignedJumps(Surface.LIST)

    @Test
    fun gridJumpsCompensateForMeasurementsBeforeTheRequestedBand() = verifySignedJumps(Surface.GRID)

    private fun verifySignedJumps(surface: Surface) {
        for (extent in listOf(64, 144)) {
            val state = ParchmentState()
            state.candidateOverscanPx = 96
            RestoreHost(surface, state, itemExtent = extent).use { host ->
                host.measure(ids)
                for ((index, offset) in listOf(24 to -7, 12 to 7)) {
                    runBlocking { state.scrollToItem(index, offset) }
                    repeat(2) {
                        host.measure(ids)
                        val target = state.layoutInfo.visibleItemsInfo.single { it.index == index }
                        assertEquals(surface.name, -offset, target.offset.y)
                    }
                }
            }
        }
    }

    @Test
    fun fixedGeometryDoesNotApplyMeasuredContentHeightToTheJump() {
        for (surface in Surface.entries - setOf(Surface.LIST, Surface.GRID)) {
            verifyMeasuredJump(surface)
        }
    }

    private fun verifyMeasuredJump(surface: Surface) {
        for (extent in listOf(64, 144)) {
            val state = ParchmentState()
            RestoreHost(surface, state, itemExtent = extent).use { host ->
                host.measure(ids)
                runBlocking { state.scrollToItem(12, 7) }
                repeat(2) {
                    host.measure(ids)
                    assertEquals(surface.name, ParchmentAnchor(112L, 12, -7), state.anchor)
                }
            }
        }
    }

    @Test
    fun savedListAnchorSurvivesFirstMeasurementAndRebuild() = verifyMeasuredRestore(Surface.LIST)

    @Test
    fun savedGridAnchorSurvivesFirstMeasurementAndRebuild() = verifyMeasuredRestore(Surface.GRID)

    private fun verifyMeasuredRestore(surface: Surface) {
        for (extent in listOf(64, 144)) {
            val queued = roundTrip(ParchmentState(12, 7))
            val restored = savedState(surface)
            for (state in listOf(queued, restored)) {
                RestoreHost(surface, state, itemExtent = extent).use { host ->
                    host.measure(emptyList())
                    host.measure(ids, height = 0)
                    host.measure(ids)
                    assertEquals(surface.name, ParchmentAnchor(112L, 12, -7), state.anchor)
                    host.measure(ids, width = 120)
                    assertEquals(surface.name, ParchmentAnchor(112L, 12, -7), state.anchor)
                }
            }
        }
    }

    @Test
    fun circularControllersResumeAtTheSavedKeyAndRestartInTheMiddleAfterClear() {
        for (surface in listOf(Surface.LIST, Surface.PATTERN, Surface.PAGER, Surface.CAROUSEL)) {
            verifyRestore(surface, circular = true)
        }
    }

    @Test
    fun sameCountReorderWhileCollapsedRestoresTheLiveKey() {
        val moved = ids.toMutableList()
        moved.add(16, moved.removeAt(12))
        for (surface in Surface.entries) {
            verifyMovedAnchor(moved, surface, circular = false)
        }
        for (surface in listOf(Surface.LIST, Surface.PATTERN, Surface.PAGER, Surface.CAROUSEL)) {
            verifyMovedAnchor(moved, surface, circular = true)
        }
    }

    private fun verifyMovedAnchor(
        moved: List<Long>,
        surface: Surface,
        circular: Boolean,
    ) {
        val state = ParchmentState()
        RestoreHost(surface, state, circular).use { host ->
            host.measure(ids)
            runBlocking { state.scrollToItem(12, 7) }
            host.measure(ids)
            host.measure(moved, height = 0)
            host.measure(moved)
            assertEquals(surface.name, ParchmentAnchor(112L, 16, -7), state.anchor)
        }
    }

    @Test
    fun constructorAndQueuedCommandsSurviveLoadingAndZeroViewport() {
        for (surface in Surface.entries) {
            val state = ParchmentState(7, 3)
            RestoreHost(surface, state).use { host ->
                host.measure(emptyList())
                host.measure(ids, width = 0)
                host.measure(ids)
                assertEquals(surface.name, 7, state.firstVisibleItemIndex)
                assertEquals(3, state.firstVisibleItemScrollOffset)
                host.measure(ids, height = 0)
                runBlocking { state.scrollToItem(11, 5) }
                host.measure(ids)
                assertEquals(surface.name, 11, state.firstVisibleItemIndex)
                assertEquals(5, state.firstVisibleItemScrollOffset)
                host.measure(emptyList())
                runBlocking { state.scrollToItem(15, 1) }
                host.measure(emptyList())
                host.measure(ids)
                assertEquals(surface.name, 15, state.firstVisibleItemIndex)
            }
        }
    }

    @Test
    fun detachedJumpOrAnimationSupersedesSavedAnchorEvenWhenTargetIsZero() {
        for (animate in listOf(false, true)) {
            for (index in listOf(0, 17)) {
                val state = savedState(Surface.LIST)
                runBlocking {
                    if (animate) state.animateScrollToItem(index) else state.scrollToItem(index)
                }
                assertNull(state.anchor)
                val restored = roundTrip(state)
                RestoreHost(Surface.LIST, restored).use { it.measure(ids) }
                assertEquals(index, restored.firstVisibleItemIndex)
                assertEquals(0, restored.firstVisibleItemScrollOffset)
            }
        }
    }

    @Test
    fun explicitJumpDuringLoadingWinsOverRestoreAcrossSecondSave() {
        for (index in listOf(0, 23)) {
            val state = savedState(Surface.PAGER)
            RestoreHost(Surface.PAGER, state).use {
                it.measure(emptyList())
                runBlocking { state.animateScrollToItem(index, 0) }
                it.measure(emptyList())
            }
            val restored = roundTrip(state)
            RestoreHost(Surface.PAGER, restored).use { it.measure(ids) }
            assertEquals(index, restored.firstVisibleItemIndex)
        }
    }

    @Test
    fun corruptBundleClampsOrdinalsAndPreservesSignedEdges() {
        val bundle =
            Bundle().apply {
                putInt("index", -2)
                putBoolean("has_anchor", true)
                putLong("anchor_id", 101L)
                putInt("anchor_position", -5)
                putInt("anchor_edge", -8)
            }
        val state = requireNotNull(ParchmentState.Saver.restore(bundle))
        assertEquals(0, state.firstVisibleItemIndex)
        assertEquals(ParchmentAnchor(101L, 0, -8), state.anchor)
    }

    @Test
    fun repeatedLoadingCollapsedAndSavedFramesPreserveLongPixelsAndSignedAnchors() {
        val collapsed = ParchmentLayoutInfo(emptyList(), 0L, 0L, 1_000_000, IntSize.Zero, Orientation.Vertical)
        DeterministicComposeFuzzHarness.runCorpus("NativeMeasureRestoreTest", 15_000) { session, steps ->
            val source = ParchmentState()
            val pixels = 12_000_000_000L + session.nextInt(10_000)
            val index = session.nextInt(1_000_000)
            val anchor = ParchmentAnchor(session.nextLong(), index, session.nextInt(-100, 101))
            source.scrollEngine.updateBounds(pixels)
            source.scrollEngine.jumpTo(pixels)
            source.applyMeasureResult(collapsed, index, 0, anchor)
            var state = roundTrip(source)
            repeat(steps) { step ->
                val action = session.nextInt(5)
                session.recordOp(step, "restore action $action")
                when (action) {
                    0 -> state.applyEmptyMeasure(ParchmentLayoutInfo.Empty)
                    1 -> state.applyEmptyMeasure(collapsed)
                    2 -> state = roundTrip(state)
                    3 -> assertEquals(0f, state.dispatchRawDelta(session.nextFloatSigned(100f)), 0f)
                    else -> {
                        state.prepareForMeasure()
                        assertEquals(pixels, state.scrollOffsetPixels)
                        assertEquals(anchor, state.anchor)
                        state.applyMeasureResult(collapsed, index, 0, anchor)
                        state.applyEmptyMeasure(ParchmentLayoutInfo.Empty)
                        assertEmpty(state)
                        state = roundTrip(source)
                    }
                }
                assertTrue(state.scrollOffsetPixels in 0L..state.scrollEngine.maximum)
            }
        }
    }

    @Test
    fun finitePagerResolvesAnchorAgainstNewStrideOnFirstMeasure() {
        val state = savedState(Surface.PAGER)
        RestoreHost(Surface.PAGER, state).use { it.measure(ids, height = 200) }
        assertEquals(12 * 200L + 7L, state.scrollOffsetPixels)
        assertEquals(ParchmentAnchor(112L, 12, -7), state.anchor)
    }

    @Test
    fun paddingThatConsumesEitherAxisDefersRestoreUntilGeometryIsUsable() {
        for (surface in Surface.entries.filterNot { it == Surface.CAROUSEL }) {
            val state = savedState(surface)
            val anchor = state.anchor
            val offset = state.scrollOffsetPixels
            RestoreHost(surface, state).use { host ->
                host.measure(ids, padding = PaddingValues(vertical = 150.dp))
                assertCollapsed(state, anchor, offset)
                host.measure(ids, padding = PaddingValues(horizontal = 48.dp))
                assertCollapsed(state, anchor, offset)
                host.measure(ids)
                assertEquals(surface.name, anchor, state.anchor)
            }
        }
    }

    @Test
    fun followingShortAppendsFillsTheFirstWindowWithoutMeasuringAnyRowTwice() {
        val rows = List(1_500) { it.toLong() }
        val appended = rows + (1_500L until 1_506L)
        val state = ParchmentState(rows.lastIndex)
        RestoreHost(Surface.LIST, state, followTail = 48, itemExtent = 48).use { host ->
            host.measure(rows, height = 256)
            repeat(2) {
                host.measure(appended, height = 256)
                assertEquals((1_500..1_505).toList(), state.layoutInfo.visibleItemsInfo.map { it.index })
                assertEquals(32, state.firstVisibleItemScrollOffset)
                assertEquals(6, host.measured.size)
                assertFalse(state.canScrollForward)
            }
            runBlocking { state.scrollToItem(1_494) }
            host.measure(appended, height = 256)
            host.measure(appended + 1_506L, height = 256)
            assertEquals(1_494, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
        }
    }

    @Test
    fun idleListNearTailFollowsImeResizeAndPaddingAcrossCollapsedFrame() {
        val state = ParchmentState()
        RestoreHost(Surface.LIST, state, followTail = 24).use { host ->
            host.measure(ids)
            state.scrollEngine.jumpTo(state.scrollEngine.maximum - 24)
            host.measure(ids)
            host.measure(ids, height = 0)
            host.measure(ids, height = 240)
            assertEquals(state.scrollEngine.maximum, state.scrollOffsetPixels)
            host.measure(ids, height = 240, padding = PaddingValues(bottom = 100.dp))
            assertEquals(state.scrollEngine.maximum, state.scrollOffsetPixels)
        }
    }

    @Test
    fun shrinkingViewportRespectsActiveScrollOptOutAndReadersAwayFromTail() {
        for (threshold in listOf(0, 24)) {
            val state = ParchmentState()
            RestoreHost(Surface.LIST, state, followTail = threshold).use { host ->
                host.measure(ids)
                val oldOffset = state.scrollEngine.maximum - if (threshold == 0) 0 else 25
                state.scrollEngine.jumpTo(oldOffset)
                host.measure(ids)
                host.measure(ids, height = 240)
                assertEquals(oldOffset, state.scrollOffsetPixels)
                val tail = state.scrollEngine.maximum
                state.scrollEngine.jumpTo(tail)
                host.measure(ids, height = 240)
                runBlocking { state.scroll { host.measure(ids, height = 180) } }
                assertEquals(tail, state.scrollOffsetPixels)
                val nextTail = state.scrollEngine.maximum
                state.scrollEngine.jumpTo(nextTail)
                host.measure(ids, height = 180)
                runBlocking { state.scroll { host.measure(ids + 140L, height = 100) } }
                assertEquals(nextTail, state.scrollOffsetPixels)
            }
        }
    }

    private fun verifyRestore(
        surface: Surface,
        circular: Boolean = false,
    ) {
        val loading = savedState(surface, circular)
        val anchor = requireNotNull(loading.anchor)
        val savedPixels = loading.scrollOffsetPixels
        RestoreHost(surface, loading, circular).use { host ->
            host.measure(ids, height = 0)
            assertCollapsed(loading, anchor, savedPixels)
            host.measure(emptyList(), width = 0)
            assertEmpty(loading)
            host.measure(emptyList())
            assertEmpty(loading)
        }
        val restored = roundTrip(loading)
        assertEquals(savedPixels, restored.scrollOffsetPixels)
        val moved = listOf(99L) + ids
        RestoreHost(surface, restored, circular).use { host ->
            host.measure(emptyList())
            host.measure(moved, height = 0)
            host.measure(moved)
            val expected = ParchmentAnchor(112L, 13, -7)
            assertEquals(surface.name, expected, restored.anchor)
            val offset = restored.scrollOffsetPixels
            val maximum = restored.scrollEngine.maximum
            host.measure(moved, width = 0)
            assertCollapsed(restored, expected, offset, moved.size)
            assertEquals(maximum, restored.scrollEngine.maximum)
            host.measure(moved)
            assertEquals(offset, restored.scrollOffsetPixels)
            host.measure(emptyList(), height = 0)
            assertEmpty(restored)
            host.measure(ids)
            assertEquals(0, restored.firstVisibleItemIndex)
            if (circular) assertTrue(restored.canScrollBackward) else assertEquals(0L, restored.scrollOffsetPixels)
        }
    }

    private fun savedState(
        surface: Surface,
        circular: Boolean = false,
    ): ParchmentState {
        val state = ParchmentState()
        RestoreHost(surface, state, circular).use { host ->
            host.measure(ids)
            runBlocking { state.scrollToItem(12, 7) }
            host.measure(ids)
            assertEquals(surface.name, ParchmentAnchor(112L, 12, -7), state.anchor)
        }
        return roundTrip(state)
    }

    private fun roundTrip(state: ParchmentState): ParchmentState {
        val bundle = with(ParchmentState.Saver) { AlwaysAllowSaverScope.save(state) }
        return requireNotNull(ParchmentState.Saver.restore(requireNotNull(bundle)))
    }

    private fun assertEmpty(state: ParchmentState) {
        assertEquals(0L, state.scrollOffsetPixels)
        assertEquals(0L, state.scrollEngine.maximum)
        assertEquals(0, state.firstVisibleItemIndex)
        assertEquals(0, state.layoutInfo.totalItemsCount)
        assertNull(state.anchor)
        assertFalse(state.canScrollForward)
        assertFalse(state.canScrollBackward)
    }

    private fun assertCollapsed(
        state: ParchmentState,
        anchor: ParchmentAnchor?,
        offset: Long,
        count: Int = ids.size,
    ) {
        assertEquals(anchor, state.anchor)
        assertEquals(offset, state.scrollOffsetPixels)
        assertEquals(count, state.layoutInfo.totalItemsCount)
        assertTrue(state.layoutInfo.visibleItemsInfo.isEmpty())
        assertEquals(0f, state.dispatchRawDelta(3f), 0f)
        assertEquals(offset, state.scrollOffsetPixels)
    }
}

private enum class Surface { LIST, GRID, MASONRY, JUSTIFIED, PATTERN, PAGER, CAROUSEL }

private class RestoreHost(
    private val surface: Surface,
    private val state: ParchmentState,
    private val circular: Boolean = false,
    private val followTail: Int = 0,
    itemExtent: Int = 96,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var currentIds: List<Long> = emptyList()
    private val tracker = StickyPinTracker()
    private val list = mutableStateOf(ListItemProvider.collect(tracker) {})
    private val patterns = mutableStateOf(PatternItemProvider.collect {})
    private val carousel = mutableStateOf(MaskedCarouselItemProvider(patterns.value, RectangleShape))
    val measured = mutableListOf<Int>()
    private val measureScope =
        createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = true) {
            measured.add(it)
            itemExtent
        }
    private val pattern = parchmentPattern(Orientation.Vertical) { group(GridPatternItemDefinition(0, 0, 1, 1)) }
    private val ratios = ItemAspectRatios { 1f }
    private val controller: BaseParchmentLayoutController =
        when (surface) {
            Surface.LIST -> ListLayoutController(state, list, tracker, scope, null)
            Surface.GRID -> GridLayoutController(state, patterns, scope, null)
            Surface.MASONRY, Surface.JUSTIFIED -> SpatialGridController(state, patterns, scope, null)
            Surface.PATTERN -> PatternLayoutController(state, patterns, scope, null)
            Surface.PAGER -> PagerLayoutController(state, patterns, scope, null)
            Surface.CAROUSEL -> CarouselLayoutController(state, carousel, scope, null)
        }

    init {
        state.scrollEngine.onRemeasurementAvailable(TestNoopRemeasurement())
        state.attach(controller, controller)
    }

    fun measure(
        ids: List<Long>,
        width: Int = 96,
        height: Int = 300,
        padding: PaddingValues = PaddingValues(),
        clipped: Boolean = false,
    ) {
        if (currentIds != ids) {
            currentIds = ids
            list.value = ListItemProvider.collect(tracker) { items(ids, key = { it }) { _ -> } }
            patterns.value = PatternItemProvider.collect { items(ids, key = { it }) { _ -> } }
            carousel.value = MaskedCarouselItemProvider(patterns.value, RectangleShape)
        }
        when (controller) {
            is ListLayoutController -> {
                val flags = ListLayoutFlags(false, circular)
                val config = ListLayoutConfig(Orientation.Vertical, 0, null, followTail, padding, flags)
                controller.sync(config, clip = clipped, inspection = true, disableAnimations = true)
            }
            is GridLayoutController ->
                controller.sync(
                    GridLayoutConfig(1, 0, 0, 0, null, padding),
                    GridLayoutFlags(clipToPadding = clipped, isInspection = true),
                )
            is SpatialGridController ->
                controller.sync(
                    SpatialGridConfig(surface == Surface.MASONRY, ratios, 1, 96, 0, 0),
                    SpatialGridFlags(padding, false, clipped, true, true),
                )
            is PatternLayoutController -> {
                val flags = PatternLayoutFlags(false, clipped, circular)
                controller.sync(PatternLayoutConfig(pattern, 0, 1f, padding, flags), true, true)
            }
            is PagerLayoutController ->
                controller.sync(PagerLayoutConfig(Orientation.Vertical, circular, 0, padding, true))
            is CarouselLayoutController -> {
                val options = ParchmentCarouselOptions(Orientation.Vertical, circular)
                val config = CarouselLayoutConfig(ParchmentCarouselPreset.FULL_SCREEN, 96, 0, 0, true)
                controller.sync(config.withOptions(options))
            }
        }
        measured.clear()
        with(controller) { measureScope.measure(Constraints.fixed(width, height)) }.placeChildren()
    }

    override fun close() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}
