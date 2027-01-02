// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentZIndexProvider
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.computeTapToFocusDelta
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.MeasuredTilePlacement
import mobi.parchment.compose.lazy.internal.core.ParchmentItemAnimator
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutController
import mobi.parchment.compose.lazy.internal.layout.MaskedCarouselItemProvider
import mobi.parchment.compose.lazy.internal.layout.SnapDeltaOptions
import mobi.parchment.compose.lazy.internal.layout.circularCenterSlot
import mobi.parchment.compose.lazy.internal.layout.circularTotalSlots
import mobi.parchment.compose.lazy.internal.layout.computeSnapDelta
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.FakeMonotonicFrameClock
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.FakePlacementScope
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class CircularPagerAndPatternHardeningTest {
    @Test
    public fun rtlCircularShelfRecordsLogicalEdgeAndRoundTripsSaveRestoreWithoutJump() {
        val spec =
            CircularListHarnessSpec(
                count = 8,
                orientation = Orientation.Horizontal,
                circular = true,
                spacingPx = 32,
                extentProvider = circularFixedExtentProvider(525),
            )
        val rtlHarness = createCircularListHarness(spec)
        try {
            val rtlScope = createCircularAxisMeasureScope(LayoutDirection.Rtl, vertical = false) { 525 }
            rtlHarness.measure(rtlScope, Constraints.fixed(1038, 400))
            val item0 =
                rtlHarness.state.layoutInfo.visibleItemsInfo
                    .first()
            assertEquals(0, item0.index)
            assertEquals(513, item0.offset.x)
            assertEquals(0, rtlHarness.state.firstVisibleItemScrollOffset)
            assertEquals(0, rtlHarness.state.anchor?.edgeFromPadding)

            val savedBundle = with(ParchmentState.Saver) { AlwaysAllowSaverScope.save(rtlHarness.state) }
            val restoredState = requireNotNull(ParchmentState.Saver.restore(requireNotNull(savedBundle)))
            val restored = createCircularListHarness(spec, existingState = restoredState)
            try {
                restored.measure(rtlScope, Constraints.fixed(1038, 400))
                val restoredItem0 =
                    restored.state.layoutInfo.visibleItemsInfo
                        .first()
                assertEquals(0, restoredItem0.index)
                assertEquals(513, restoredItem0.offset.x)
                assertEquals(0, restored.state.anchor?.edgeFromPadding)
            } finally {
                restored.close()
            }
        } finally {
            rtlHarness.close()
        }
    }

    @Test
    public fun reverseLayoutCircularListRecordsLogicalEdgeAndRestoresCleanly() {
        val spec =
            CircularListHarnessSpec(
                count = 8,
                orientation = Orientation.Vertical,
                circular = true,
                spacingPx = 32,
                extentProvider = circularFixedExtentProvider(525),
            )
        val revHarness = createCircularListHarness(spec, reverseLayout = true)
        try {
            val revScope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = true) { 525 }
            revHarness.measure(revScope, Constraints.fixed(400, 1038))
            val first =
                revHarness.state.layoutInfo.visibleItemsInfo
                    .first()
            assertEquals(0, first.index)
            assertEquals(513, first.offset.y)
            assertEquals(0, revHarness.state.firstVisibleItemScrollOffset)
            assertEquals(0, revHarness.state.anchor?.edgeFromPadding)

            val savedBundle = with(ParchmentState.Saver) { AlwaysAllowSaverScope.save(revHarness.state) }
            val restoredState = requireNotNull(ParchmentState.Saver.restore(requireNotNull(savedBundle)))
            val restored = createCircularListHarness(spec, reverseLayout = true, existingState = restoredState)
            try {
                restored.measure(revScope, Constraints.fixed(400, 1038))
                assertEquals(
                    0,
                    restored.state.layoutInfo.visibleItemsInfo
                        .first()
                        .index,
                )
                assertEquals(
                    513,
                    restored.state.layoutInfo.visibleItemsInfo
                        .first()
                        .offset.y,
                )
            } finally {
                restored.close()
            }
        } finally {
            revHarness.close()
        }
    }

    @Test
    public fun circularDatasetCountChangePreservesAnchorWithoutTeleport() {
        val spec =
            CircularListHarnessSpec(
                count = 8,
                orientation = Orientation.Horizontal,
                circular = true,
                spacingPx = 32,
                extentProvider = circularFixedExtentProvider(525),
            )
        val harness = createCircularListHarness(spec)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 525 }
            harness.measure(scope, Constraints.fixed(1038, 400))

            val consumed = harness.state.scrollEngine.consume(557f)
            assertEquals(557f, consumed, 0.01f)
            harness.measure(scope, Constraints.fixed(1038, 400))
            assertEquals(1, harness.state.firstVisibleItemIndex)
            assertEquals(
                0,
                harness.state.layoutInfo.visibleItemsInfo
                    .first()
                    .offset.x,
            )

            // Grow 8 -> 10 items (APPENDED): Item 1 remains anchored at x = 0 without teleporting to Item 3.
            harness.providerState.value = buildCircularHardeningListProvider(harness.tracker, 10)
            harness.measure(scope, Constraints.fixed(1038, 400))
            assertEquals(1, harness.state.firstVisibleItemIndex)
            assertEquals(
                0,
                harness.state.layoutInfo.visibleItemsInfo
                    .first()
                    .offset.x,
            )

            // Shrink 10 -> 6 items (REBUILT): Item 1 still remains anchored at x = 0.
            harness.providerState.value = buildCircularHardeningListProvider(harness.tracker, 6)
            harness.measure(scope, Constraints.fixed(1038, 400))
            assertEquals(1, harness.state.firstVisibleItemIndex)
            assertEquals(
                0,
                harness.state.layoutInfo.visibleItemsInfo
                    .first()
                    .offset.x,
            )
        } finally {
            harness.close()
        }
    }

    @Test
    public fun centeredCircularShelfDatasetGrowthPreservesCenteredAnchor() {
        val spec =
            CircularListHarnessSpec(
                count = 8,
                orientation = Orientation.Horizontal,
                circular = true,
                spacingPx = 32,
                contentPadding = PaddingValues(horizontal = 256.dp),
                extentProvider = circularFixedExtentProvider(525),
            )
        val centered = createCircularListHarness(spec)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 525 }
            centered.measure(scope, Constraints.fixed(1038, 400))
            assertEquals(
                listOf(7, 0, 1),
                centered.state.layoutInfo.visibleItemsInfo
                    .map { it.index },
            )

            centered.providerState.value = buildCircularHardeningListProvider(centered.tracker, 10)
            centered.measure(scope, Constraints.fixed(1038, 400))
            val afterGrow = centered.state.layoutInfo.visibleItemsInfo
            assertEquals(listOf(9, 0, 1), afterGrow.map { it.index })
            assertEquals(-301, afterGrow[0].offset.x)
            assertEquals(256, afterGrow[1].offset.x)
        } finally {
            centered.close()
        }
    }

    @Test
    public fun circularBackwardScrollHealCompensatesWithoutPlus429Jump() {
        val spec =
            CircularListHarnessSpec(
                count = 8,
                orientation = Orientation.Horizontal,
                circular = true,
                spacingPx = 32,
                extentProvider = null,
            )
        val harness = createCircularListHarness(spec)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 525 }
            harness.measure(scope, Constraints.fixed(1038, 400))
            assertEquals(
                0,
                harness.state.layoutInfo.visibleItemsInfo
                    .first()
                    .index,
            )
            assertEquals(
                0,
                harness.state.layoutInfo.visibleItemsInfo
                    .first()
                    .offset.x,
            )

            // Backward scroll -200px heals unmeasured items 6 & 7 (+429px each) without shoving Item 0 offscreen.
            val consumed = harness.state.scrollEngine.consume(-200f)
            assertEquals(-200f, consumed, 0.01f)
            harness.measure(scope, Constraints.fixed(1038, 400))

            val afterBack = harness.state.layoutInfo.visibleItemsInfo
            assertEquals(listOf(7, 0, 1), afterBack.map { it.index })
            assertEquals(-357, afterBack[0].offset.x)
            assertEquals(200, afterBack[1].offset.x)
            assertEquals(757, afterBack[2].offset.x)

            // Next measure pass without scroll stays locked to the exact same coordinates.
            harness.measure(scope, Constraints.fixed(1038, 400))
            val stable = harness.state.layoutInfo.visibleItemsInfo
            assertEquals(listOf(7, 0, 1), stable.map { it.index })
            assertEquals(-357, stable[0].offset.x)
            assertEquals(200, stable[1].offset.x)
        } finally {
            harness.close()
        }
    }

    @Test
    public fun circularAnimateScrollToItemSurvivesMidAnimationPeriodRebase() {
        val spec =
            CircularListHarnessSpec(
                count = 8,
                orientation = Orientation.Horizontal,
                circular = true,
                spacingPx = 32,
                extentProvider = null,
            )
        val harness = createCircularListHarness(spec)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 525 }
            harness.state.scrollEngine.onRemeasurementAvailable(
                FakeRemeasurement { harness.measure(scope, Constraints.fixed(1038, 400)) },
            )
            harness.measure(scope, Constraints.fixed(1038, 400))
            runBlocking {
                withContext(FakeMonotonicFrameClock(stepNanos = 16_000_000L)) {
                    harness.state.animateScrollToItem(index = 4, scrollOffset = 0)
                }
            }
            harness.measure(scope, Constraints.fixed(1038, 400))
            val landed =
                harness.state.layoutInfo.visibleItemsInfo
                    .first()
            assertEquals(4, landed.index)
            assertEquals(0, landed.offset.x)
        } finally {
            harness.close()
        }
    }

    @Test
    public fun twoItemCircularPagerBackwardFlingUnwrapsCleanly() {
        val pager = createCircularPagerHarness(count = 2, circular = true, spacingPx = 0)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 1038 }
            pager.measure(scope, Constraints.fixed(1038, 400))
            val options =
                SnapDeltaOptions(
                    layoutDirection = LayoutDirection.Ltr,
                    isCircular = true,
                    targetResolver = pager.controller,
                    currentScrollOffset = pager.state.scrollOffsetPixels,
                )
            val backward = computeSnapDelta(pager.state.layoutInfo, SnapAlignment.CENTER, -800.0, 1, options)
            assertEquals(-1038.0, backward, 0.01)
            val forward = computeSnapDelta(pager.state.layoutInfo, SnapAlignment.CENTER, 800.0, 1, options)
            assertEquals(1038.0, forward, 0.01)
        } finally {
            pager.close()
        }
    }

    @Test
    public fun pagerOverscanShortestWrapPathAndCircularBackwardFocusWrapAtIndexZero() {
        val pager = createCircularPagerHarness(count = 5, circular = true, spacingPx = 0)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 1038 }
            pager.measure(scope, Constraints.fixed(1038, 400))
            assertEquals(
                listOf(0),
                pager.state.layoutInfo.visibleItemsInfo
                    .map { it.index },
            )

            pager.state.candidateOverscanPx = 1038
            pager.measure(scope, Constraints.fixed(1038, 400))
            val withOverscan = pager.state.layoutInfo.visibleItemsInfo
            assertEquals(listOf(4, 0, 1), withOverscan.map { it.index })
            assertEquals(-1038, withOverscan[0].offset.x)
            assertEquals(0, withOverscan[1].offset.x)
            assertEquals(1038, withOverscan[2].offset.x)

            pager.state.candidateOverscanPx = 0
            pager.measure(scope, Constraints.fixed(1038, 400))
            val beforeWrapOffset = pager.state.scrollOffsetPixels
            val composedDuringSearch = ArrayList<Int>()
            val trackingScope =
                createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { idx ->
                    composedDuringSearch.add(idx)
                    1038
                }
            val remeasureHost = FakeRemeasurement { pager.measure(trackingScope, Constraints.fixed(1038, 400)) }
            pager.state.scrollEngine.onRemeasurementAvailable(remeasureHost)
            val wrapped =
                pager.controller.searchBeyondBounds(
                    forward = false,
                    focusedBounds = { Rect(0f, 0f, 1038f, 400f) },
                    block = { "wrapped-to-4" },
                )
            assertEquals("wrapped-to-4", wrapped)
            assertTrue("Expected index 4 composed during backward circular search", 4 in composedDuringSearch)
            assertEquals(
                "searchBeyondBounds must not synchronously jumpTo; BringIntoView drives smooth scroll",
                beforeWrapOffset,
                pager.state.scrollOffsetPixels,
            )
        } finally {
            pager.close()
        }

        val centerSlot = circularCenterSlot(3)
        val stride = 1038
        val period = 3L * stride.toLong()
        val maxScroll = (circularTotalSlots(3) - 1L) * stride.toLong()
        val resolved =
            CircularVirtualSpace.nearestCircularOffset(
                currentOffset = centerSlot * stride.toLong() + 900L,
                periodLength = period,
                targetInPeriod = 2L * stride.toLong(),
                maxScroll = maxScroll,
            )
        assertEquals(centerSlot * stride.toLong() + 2L * stride.toLong(), resolved)
    }

    @Test
    public fun patternPlaceMeasuredTilesAppliesDynamicZIndex() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val animator = ParchmentItemAnimator(scope, graphicsContext = null)
            val zProvider = ParchmentZIndexProvider { 7.5f }
            val placeable = FakePlaceable(width = 120, height = 120, parentData = zProvider)
            val placements = listOf(MeasuredTilePlacement(1L, placeable, IntOffset(10, 20)))
            LayoutPlacementCore.placeAnimatedItems(
                FakePlacementScope(parentWidth = 1038, parentLayoutDirection = LayoutDirection.Ltr),
                placements,
                animator,
            )
            assertEquals(7.5f, placeable.zIndex, 1e-4f)
            animator.releaseAll()
        } finally {
            scope.cancel()
        }
    }

    @Test
    public fun carouselOffscreenTapToFocusUsesFocalScrollWithoutDoubleOffset() {
        val carouselScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val state = ParchmentState()
        val provider =
            mutableStateOf(
                MaskedCarouselItemProvider(
                    PatternItemProvider.collect { items(10, key = { it.toLong() }) {} },
                    RectangleShape,
                ),
            )
        val controller = CarouselLayoutController(state, provider, carouselScope, graphicsContext = null)
        try {
            state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
            state.attach(controller, controller)
            val config =
                CarouselLayoutConfig(
                    preset = ParchmentCarouselPreset.HERO,
                    preferredWidthPx = 600,
                    previewPx = 100,
                    spacingPx = 16,
                    isInspection = true,
                )
            controller.sync(config)
            val measureScope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 600 }
            with(controller) { measureScope.measure(Constraints.fixed(1000, 400)) }.placeChildren()

            val engine = requireNotNull(controller.currentEngine)
            val offscreenIndex = 8
            val expectedDelta = (engine.focalScroll(offscreenIndex) - state.scrollOffsetPixels).toDouble()
            val actualDelta = computeTapToFocusDelta(state, offscreenIndex, SnapAlignment.CENTER)
            assertNotNull(actualDelta)
            assertEquals(expectedDelta, requireNotNull(actualDelta), 0.01)
        } finally {
            controller.dispose()
            state.detach(controller)
            carouselScope.cancel()
        }
    }
}
