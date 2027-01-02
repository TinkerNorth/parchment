// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import android.os.Bundle
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.IndicatorMath
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.layout.CarouselItemInfoStore
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutController
import mobi.parchment.compose.lazy.internal.layout.MaskedCarouselItemProvider
import mobi.parchment.compose.lazy.internal.layout.resolveTapToFocusIndex
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.TestNoopRemeasurement
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.engine.CarouselEngine
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class CarouselReflowTest {
    private val ring = ParchmentCarouselOptions(circular = true)

    @Test
    fun lastShortIntervalAdvancesAtItsOwnMidpointAndRetainsTheItemCount() {
        for (count in listOf(2, 6)) {
            CarouselHost(count, ParchmentCarouselPreset.UNCONTAINED, spacing = 20).use { host ->
                host.measure(1000)
                val base = count - 2
                for (offset in listOf(0, 9, 10, 20)) {
                    host.jump(base, offset)
                    val progress = IndicatorMath.resolveProgress(host.state, false)
                    assertEquals(count, progress.pageCount)
                    assertEquals(base + offset / 20f, progress.exactPage, 0.00001f)
                    assertEquals(host.focalIndex, IndicatorMath.resolveActiveSegmentIndex(progress, false))
                }
            }
        }
    }

    @Test
    fun aLargePageNumberDoesNotAdvanceOnePixelBeforeTheMidpoint() {
        CarouselHost(100_000, ParchmentCarouselPreset.UNCONTAINED, spacing = 20).use { host ->
            host.measure(540)
            for (pixels in listOf(239, 240)) {
                host.jump(99_998, pixels)
                val progress = IndicatorMath.resolveProgress(host.state, false)
                assertEquals(host.focalIndex, IndicatorMath.resolveActiveSegmentIndex(progress, false))
            }
        }
    }

    @Test
    fun progressDistinguishesNoTravelWholeStepsAndCircularFallback() {
        CarouselHost(3, ParchmentCarouselPreset.UNCONTAINED, spacing = 20).use { host ->
            host.measure(1020)
            host.jump(1)
            assertEquals(1f, IndicatorMath.resolveProgress(host.state, false).exactPage, 0f)
        }
        CarouselHost(2, ParchmentCarouselPreset.UNCONTAINED, spacing = 20, options = ring).use { host ->
            host.measure(1020)
            assertEquals(0f, IndicatorMath.resolveProgress(host.state, true).exactPage, 0f)
            host.measure(1000)
            host.jump(0, 10)
            assertEquals(0.5f, IndicatorMath.resolveProgress(host.state, true).exactPage, 0f)
            host.measure(500)
            host.jump(1, 260)
            val progress = IndicatorMath.resolveProgress(host.state, true)
            assertEquals(1.5f, progress.exactPage, 0f)
            assertEquals(0, IndicatorMath.resolveActiveSegmentIndex(progress, true))
        }
    }

    @Test
    fun duplicatePreviewMountsTheLargerMaskAndBreaksTiesTowardTheLaterSlot() {
        for (axis in Orientation.entries) {
            for (direction in LayoutDirection.entries) {
                val options = ParchmentCarouselOptions(axis, circular = true)
                CarouselHost(3, ParchmentCarouselPreset.CENTERED_HERO, options, direction, 8).use { host ->
                    host.measure(400)
                    host.jump(0, 74)
                    host.checkPreview(0, 36)
                    host.jump(0, 148)
                    host.checkPreview(376, 24)
                    host.jump(0, 222)
                    host.checkPreview(364, 36)
                }
            }
        }
    }

    @Test
    fun successfulWrapSearchStillChoosesTheRequestedSide() {
        for (forward in listOf(false, true)) {
            CarouselHost(3, ParchmentCarouselPreset.CENTERED_HERO, options = ring, spacing = 8).use { host ->
                host.measure(400)
                host.jump(0, 222)
                val found =
                    host.controller.searchBeyondBounds(forward, { null }, 3) {
                        if (host.state.layoutInfo.findVisibleItem(2) == null) true else null
                    }
                assertEquals(true, found)
                if (forward) host.checkPreview(364, 36) else host.checkPreview(0, 12)
            }
        }
    }

    @Test
    fun shrinkAndExpansionScaleTheSignedDisplacementIncludingSpacing() {
        for (axis in Orientation.entries) {
            for (circular in listOf(false, true)) {
                val options = ParchmentCarouselOptions(axis, circular)
                CarouselHost(10, options = options, direction = LayoutDirection.Rtl, spacing = 12).use { host ->
                    host.measure(1080)
                    host.jump(3, 455)
                    host.measure(360)
                    assertEquals(ParchmentAnchor(3L, 3, -155), host.state.anchor)
                    host.jump(3, -155)
                    host.measure(1080)
                    assertEquals(ParchmentAnchor(3L, 3, 455), host.state.anchor)
                }
            }
        }
    }

    @Test
    fun roundingTowardAnAdjacentPageKeepsTheSavedFullScreenCardInFocus() {
        CarouselHost(10).use { host ->
            for (sign in listOf(-1, 1)) {
                host.measure(1080)
                host.jump(3, 539 * sign)
                host.measure(360)
                assertEquals(3, host.focalIndex)
                assertEquals(ParchmentAnchor(3L, 3, -179 * sign), host.state.anchor)
            }
        }
    }

    @Test
    fun aGapWiderThanTheResizedViewportCannotHideTheSavedCard() {
        CarouselHost(10, options = ring, spacing = 50).use { host ->
            host.measure(1080)
            host.jump(3, 539)
            host.measure(40)
            assertEquals(ParchmentAnchor(3L, 3, -39), host.state.anchor)
            host.measure(1)
            assertEquals(ParchmentAnchor(3L, 3, 0), host.state.anchor)
        }
    }

    @Test
    fun sameCountReorderKeepsAStableKeyInLiveAndCollapsedCarousels() {
        for (circular in listOf(false, true)) {
            CarouselHost(10, options = ParchmentCarouselOptions(circular = circular)).use { host ->
                host.measure(1080)
                host.jump(3, 450)
                host.reverse()
                host.measure(1080)
                assertEquals(ParchmentAnchor(3L, 6, -450), host.state.anchor)
                host.measure(0)
                host.reverse()
                host.measure(360)
                assertEquals(ParchmentAnchor(3L, 3, -150), host.state.anchor)
            }
        }
    }

    @Test
    fun savedStepSurvivesASecondSaveBeforeReorderedDataLoads() {
        val source = ParchmentState(3, 450)
        CarouselHost(10, state = source).use { it.measure(1080) }
        val restored = roundTrip(source)
        CarouselHost(0, state = restored).use { it.measure(360) }
        CarouselHost(10, state = roundTrip(restored)).use { host ->
            host.reverse()
            host.measure(360)
            assertEquals(ParchmentAnchor(3L, 6, -150), host.state.anchor)
        }
    }

    @Test
    fun olderBundlesRetainSignedPixelsWhenPossibleAndKeepTheKeyAfterShrink() {
        for (edge in listOf(7, -450)) {
            val bundle =
                Bundle().apply {
                    putBoolean("has_anchor", true)
                    putLong("anchor_id", 3L)
                    putInt("anchor_position", 3)
                    putInt("anchor_edge", edge)
                }
            val restored = checkNotNull(ParchmentState.Saver.restore(bundle))
            CarouselHost(10, state = restored).use { host ->
                host.measure(360)
                assertEquals(ParchmentAnchor(3L, 3, maxOf(edge, -179)), restored.anchor)
            }
        }
    }

    @Test
    fun dragAfterReorderMovesFromTheRestoredFocalCard() {
        for (options in listOf(ParchmentCarouselOptions.Default, ring)) {
            CarouselHost(10, options = options).use { host ->
                host.measure(288)
                host.jump(3, 7)
                host.reverse()
                assertEquals(24f, host.state.dispatchRawDelta(24f), 0f)
                assertEquals(ParchmentAnchor(3L, 6, -31), host.state.anchor)
                host.reverse()
                assertEquals(-48f, host.state.dispatchRawDelta(-48f), 0f)
                assertEquals(ParchmentAnchor(3L, 3, 17), host.state.anchor)
            }
        }
    }

    @Test
    fun deferredDragAddsPixelsAfterTheFocalEdgeScales() {
        for (options in listOf(ParchmentCarouselOptions.Default, ring)) {
            val host = CarouselHost(10, options = options)
            try {
                host.measure(288)
                host.jump(3, 8)
                host.defer = true
                assertEquals(24.25f, host.state.dispatchRawDelta(24.25f), 0f)
                host.reverse()
                host.defer = false
                host.measure(144)
                assertEquals(ParchmentAnchor(3L, 6, -28), host.state.anchor)
                assertEquals(0.25, host.state.scrollEngine.fraction, 0.0)
                host.measure(288)
                assertEquals(ParchmentAnchor(3L, 6, -56), host.state.anchor)
            } finally {
                host.close()
            }
        }
    }

    @Test
    fun aDeferredJumpKeepsTheDragAcrossResizeAndSaving() {
        for (options in listOf(ParchmentCarouselOptions.Default, ring)) {
            val preset = ParchmentCarouselPreset.CENTERED_HERO
            CarouselHost(10, preset, options).use { host ->
                host.measure(400)
                host.defer = true
                host.jump(3, 7)
                assertEquals(5.25f, host.state.dispatchRawDelta(5.25f), 0f)
                val saved = roundTrip(host.state)
                val expected = ParchmentAnchor(3L, 3, -12)
                host.defer = false
                host.measure(288)
                assertEquals(expected, host.state.anchor)
                assertEquals(0.25, host.state.scrollEngine.fraction, 0.0)
                CarouselHost(10, preset, options, state = roundTrip(saved)).use { restored ->
                    restored.measure(288)
                    assertEquals(expected, restored.state.anchor)
                }
            }
        }
    }

    @Test
    fun queuedPixelCommandsWinOverResizeAndReorder() {
        CarouselHost(10).use { host ->
            host.measure(1080)
            host.jump(3, 450)
            host.measure(0)
            host.jump(5, 101)
            host.reverse()
            host.measure(360)
            assertEquals(ParchmentAnchor(4L, 5, -101), host.state.anchor)
            host.reverse()
            host.measure(1080)
            host.jump(3, 450)
            host.state.scrollEngine.onRemeasurementAvailable(TestNoopRemeasurement())
            host.reverse()
            host.jump(7, -101)
            host.measure(360)
            assertEquals(ParchmentAnchor(2L, 7, 101), host.state.anchor)
        }
    }

    @Test
    fun publicJumpLeavesTheLastEpochBoundaryForTheRequestedCard() {
        CarouselHost(3, options = ring, spacing = 8).use { host ->
            host.measure(400)
            host.jump(0, Int.MAX_VALUE)
            assertEquals(host.engine.maxScroll(), host.state.scrollOffsetPixels)
            host.jump(1)
            assertEquals(host.engine.maxScroll() - 816, host.state.scrollOffsetPixels)
            assertEquals(1, host.focalIndex)
        }
    }

    private fun roundTrip(state: ParchmentState): ParchmentState {
        val bundle = with(ParchmentState.Saver) { AlwaysAllowSaverScope.save(state) }
        return checkNotNull(ParchmentState.Saver.restore(checkNotNull(bundle)))
    }
}

private class CarouselHost(
    private val count: Int,
    preset: ParchmentCarouselPreset = ParchmentCarouselPreset.FULL_SCREEN,
    private val options: ParchmentCarouselOptions = ParchmentCarouselOptions.Default,
    private val direction: LayoutDirection = LayoutDirection.Ltr,
    spacing: Int = 0,
    val state: ParchmentState = ParchmentState(),
) : AutoCloseable,
    Remeasurement {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val store = CarouselItemInfoStore()
    private val vertical = options.orientation == Orientation.Vertical
    private val measureScope = createCircularAxisMeasureScope(direction, vertical) { 0 }
    private var ids = List(count) { it.toLong() }
    private val provider = mutableStateOf(providerFor(ids))
    private var extent = 0
    var defer = false
    val controller = CarouselLayoutController(state, provider, scope, null, store)

    val engine: CarouselEngine get() = checkNotNull(controller.currentEngine)
    val focalIndex: Int get() = engine.focalPosition(state.scrollOffsetPixels)

    init {
        controller.sync(CarouselLayoutConfig(preset, 500, 48, spacing, true).withOptions(options))
        state.attach(controller, controller)
        state.scrollEngine.layoutDirection = direction
        state.scrollEngine.onRemeasurementAvailable(this)
    }

    private fun providerFor(keys: List<Long>): MaskedCarouselItemProvider {
        val items = PatternItemProvider.collect { items(keys, key = { it }) { _ -> } }
        return MaskedCarouselItemProvider(items, RectangleShape, options, store, state.pinnedItems)
    }

    fun reverse() {
        ids = ids.reversed()
        provider.value = providerFor(ids)
    }

    fun measure(nextExtent: Int) {
        extent = nextExtent
        forceRemeasure()
    }

    override fun forceRemeasure() {
        if (defer) return
        val bounds = if (vertical) Constraints.fixed(100, extent) else Constraints.fixed(extent, 100)
        with(controller) { measureScope.measure(bounds) }.placeChildren()
    }

    fun jump(
        index: Int,
        pixels: Int = 0,
    ) {
        runBlocking { state.scrollToItem(index, pixels) }
    }

    fun checkPreview(
        start: Int,
        span: Int,
    ) {
        val item = state.layoutInfo.visibleItemsInfo.single { it.index == 2 }
        val physical = if (!vertical && direction == LayoutDirection.Rtl) extent - start - span else start
        assertEquals(physical, if (vertical) item.offset.y else item.offset.x)
        assertEquals(span, if (vertical) item.size.height else item.size.width)
        assertEquals(span, store.stateFor(2L).value.exposedExtentPx)
        val mid = physical + span / 2f
        val tap = if (vertical) Offset(50f, mid) else Offset(mid, 50f)
        assertEquals(2, resolveTapToFocusIndex(state.layoutInfo, tap, engine.fullWidth()))
    }

    override fun close() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}
