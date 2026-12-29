// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RulerScope
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.layout.CarouselItemInfoStore
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS
import mobi.parchment.compose.lazy.internal.layout.MaskedCarouselItemProvider
import mobi.parchment.compose.lazy.internal.layout.MeasuredPage
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutController
import mobi.parchment.compose.lazy.internal.layout.PagerMeasureFrame
import mobi.parchment.compose.lazy.internal.layout.PagerViewportSpec
import mobi.parchment.compose.lazy.internal.layout.PagerWindowCore
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SnapDeltaOptions
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.internal.layout.circularCenterSlot
import mobi.parchment.compose.lazy.internal.layout.circularDataIndex
import mobi.parchment.compose.lazy.internal.layout.computeSnapDelta
import mobi.parchment.compose.lazy.internal.layout.nearestCircularSlot
import mobi.parchment.compose.lazy.internal.layout.resolvePagerHorizontalX
import mobi.parchment.engine.CarouselEngine
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeRealWorldStressAndBoundaryTest {
    private val alwaysAllowSaverScope = SaverScope { true }

    @Test
    public fun scaleExtremesTransitionCleanlyAcrossSurfacesControllersAndState() {
        verifyListExtentSurfaceScaleTransitions()
        verifyListControllerScaleTransitions()
        verifyGridControllerScaleTransitions()
        verifySpatialControllerScaleTransitions()
        verifyCarouselAndStateScaleTransitions()
    }

    @Test
    public fun zeroPixelItemsAreBoundedByMaxConsecutiveZeroExtentLimit() {
        val count = 500
        verifyZeroHeightMeasureBounded(count = count, circular = false)
        verifyZeroHeightMeasureBounded(count = count, circular = true)

        // Interleaving a positive-height item at index 20 resets consecutive zero-extent runs cleanly.
        val state = ParchmentState()
        val tracker = StickyPinTracker()
        val providerState =
            mutableStateOf(
                ListItemProvider.collect(tracker) {
                    items(count = 200, key = { it.toLong() }) { _ -> }
                },
            )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = ListLayoutController(state, providerState, tracker, scope, graphicsContext = null)
        try {
            state.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
            state.attach(controller, controller)
            val cfg =
                ListLayoutConfig(
                    orientation = Orientation.Vertical,
                    spacingPx = 0,
                    extentProvider = OnePixelExtentProvider,
                    followTailPx = 0,
                    contentPadding = PaddingValues(),
                    flags = ListLayoutFlags(false),
                )
            controller.sync(cfg, clip = false, inspection = true, disableAnimations = true)
            val measureScope =
                createStressMeasureScope(LayoutDirection.Ltr) { index ->
                    if (index == 20) 500 else 0
                }
            val result = with(controller) { measureScope.measure(Constraints.fixed(300, 400)) }
            result.placeChildren()
            assertTrue(state.layoutInfo.visibleItemsInfo.any { it.index == 20 && it.size.height == 500 })
            assertEquals(21, state.layoutInfo.visibleItemsInfo.size)
        } finally {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
        }
    }

    @Test
    public fun oversizedItemsLargerThanViewportWorkWithStickyHeadersAndSnapFling() {
        val state = ParchmentState()
        val tracker = StickyPinTracker()
        val providerState =
            mutableStateOf(
                ListItemProvider.collect(tracker) {
                    stickyHeader(key = 1_000L) { _ -> }
                    items(count = 3, key = { idx -> 100L + idx }) { _ -> }
                    stickyHeader(key = 2_000L) { _ -> }
                    items(count = 3, key = { idx -> 200L + idx }) { _ -> }
                },
            )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = ListLayoutController(state, providerState, tracker, scope, graphicsContext = null)
        val heightForIndex: (Int) -> Int = { index -> if (index == 0 || index == 4) 60 else 1_200 }
        try {
            state.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
            state.attach(controller, controller)
            val cfg = ListLayoutConfig(Orientation.Vertical, 0, null, 0, PaddingValues(), ListLayoutFlags(false))
            controller.sync(cfg, clip = false, inspection = true, disableAnimations = true)
            val measureScope = createStressMeasureScope(LayoutDirection.Ltr, heightForIndex)

            for (targetOffset in longArrayOf(0L, 200L, 600L, 1_100L, 1_500L)) {
                state.scrollEngine.setOffsetSilently(targetOffset)
                with(controller) { measureScope.measure(Constraints.fixed(300, 400)) }.placeChildren()
                val visible = state.layoutInfo.visibleItemsInfo
                assertTrue("Expected visible items at offset $targetOffset", visible.isNotEmpty())
                assertTrue(visible.all { it.size.height > 0 })
                if (targetOffset >= 200L) {
                    assertEquals(0, tracker.pinnedParentIndex)
                    assertTrue(tracker.parentPinProgress in 0f..1f)
                }
            }

            // Snap fling over 1200px items in 400px viewport settles cleanly with finite deltas.
            verifyOversizedSnapFling(state, controller, measureScope)
        } finally {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
        }
    }

    @Test
    public fun hugeContentPaddingExceedingViewportNeverThrowsOrProducesNegativeBounds() {
        val mainOverflow = PaddingValues(top = 260.dp, bottom = 260.dp)
        val crossOverflow = PaddingValues(start = 200.dp, end = 200.dp)
        for (padding in listOf(mainOverflow, crossOverflow)) {
            for (clip in listOf(false, true)) {
                verifyListWithPadding(padding, clip)
                verifyGridWithPadding(padding, clip)
                verifySpatialWithPadding(padding, clip)
                verifyPagerWithPadding(padding)
            }
        }
    }

    @Test
    public fun circularWrapWithOneTwoAndThreeVariableItemsAcrossSurfacesMathAndPager() {
        verifyCircularListAndExtentSurface()
        verifyCircularCarouselOneTwoThree()
        verifyCircularMathEdges()
        verifyCircularPagerOneTwoThree()
    }

    @Test
    public fun rtlLazyParchmentPagerMirrorsItemInfoHorizontalOffsets() {
        // 1. Direct publishPagerInfo / resolvePagerHorizontalX check.
        val directState = ParchmentState()
        val provider = PatternItemProvider.collect { items(4, key = { 10L + it }) {} }
        val config =
            PagerLayoutConfig(
                orientation = Orientation.Horizontal,
                circular = false,
                spacingPx = 16,
                contentPadding = PaddingValues(start = 24.dp, end = 40.dp),
                isInspection = false,
            )
        val viewport = PagerViewportSpec(400, 240, mainExtent = 400, pageMain = 336, pageCross = 240, stride = 352)
        val padding = ResolvedContentPadding(beforePx = 24, afterPx = 40, crossStartPx = 0, crossEndPx = 0)
        val frame = PagerMeasureFrame(provider, viewport, padding, currentOffset = 0L, effectiveCircular = false)
        val pages =
            listOf(
                MeasuredPage(0, 10L, mainStart = 24, crossStart = 0, placeable = StressPlaceable(336, 240)),
                MeasuredPage(1, 11L, mainStart = 376, crossStart = 0, placeable = StressPlaceable(336, 240)),
            )
        PagerWindowCore.publishInfo(directState, config, frame, pages, isRtl = true)
        val directVisible = directState.layoutInfo.visibleItemsInfo
        assertEquals(2, directVisible.size)
        assertEquals(resolvePagerHorizontalX(24, 336, 400, isRtl = true), directVisible[0].offset.x)
        assertEquals(40, directVisible[0].offset.x)
        assertEquals(resolvePagerHorizontalX(376, 336, 400, isRtl = true), directVisible[1].offset.x)
        assertEquals(-312, directVisible[1].offset.x)

        // 2. Full PagerLayoutController measure pass comparing LTR vs RTL horizontal layouts.
        verifyPagerControllerRtlPass(reverseLayout = false)
        verifyPagerControllerRtlPass(reverseLayout = true)
    }

    @Test
    public fun sectionScrubberRepeatTapOnSectionZeroWorksAfterIndependentScrollToSectionTwo() {
        val sections =
            ParchmentSectionList.of(
                ParchmentSection(1L, "A", 0),
                ParchmentSection(2L, "B", 20),
                ParchmentSection(3L, "C", 40),
            )
        val state = ParchmentState()
        val resolver =
            object : ScrollTargetResolver, Remeasurement {
                override val viewportExtent: Int = 400
                override val itemCount: Int = 60

                override fun scrollOffsetForItem(
                    index: Int,
                    edgeFromPadding: Int,
                ): Long = (index.toLong() * 100L + edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)

                override fun forceRemeasure() {
                    val idx = (state.scrollOffsetPixels / 100L).toInt().coerceIn(0, itemCount - 1)
                    val item = ParchmentItemInfo(idx, idx.toLong(), IntOffset.Zero, IntSize(300, 100))
                    val info =
                        ParchmentLayoutInfo(
                            visibleItemsInfo = listOf(item),
                            viewportStartOffset = state.scrollOffsetPixels,
                            viewportEndOffset = state.scrollOffsetPixels + 400L,
                            totalItemsCount = itemCount,
                            viewportSize = IntSize(300, 400),
                            axisConfig = ParchmentAxisConfig(Orientation.Vertical),
                        )
                    state.applyMeasureResult(info, idx, 0, ParchmentAnchor(idx.toLong(), idx, 0))
                }
            }
        state.scrollEngine.onRemeasurementAvailable(resolver)
        state.scrollEngine.updateBounds(5_600L)
        state.attach(resolver, resolver)
        resolver.forceRemeasure()

        val selected = ArrayList<Long>()
        val host = ScrubberComposeHost.create()
        try {
            host.view.setContent {
                ParchmentSectionScrubber(
                    sections = sections,
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                    onSectionSelected = { section ->
                        val added = selected.add(section.key)
                        check(added)
                    },
                )
            }
            measureAndLayoutView(host.view, width = 80, height = 240)

            // 1. Tap section 0 at top of scrubber rail.
            dispatchTap(host.view, x = 40f, y = 12f)
            assertEquals(listOf(1L), selected)
            assertEquals(0, state.firstVisibleItemIndex)

            // 2. Independently scroll list to section 2 (position 40).
            runBlocking { state.scrollToItem(40) }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(40, state.firstVisibleItemIndex)
            assertEquals(2, sections.indexForPosition(state.firstVisibleItemIndex))

            // 3. Repeat tap on section 0 MUST fire again and jump state back to section 0!
            dispatchTap(host.view, x = 40f, y = 12f)
            assertEquals("Repeat tap on section 0 must not be suppressed", listOf(1L, 1L), selected)
            assertEquals(0, state.firstVisibleItemIndex)
            assertEquals(0L, state.scrollOffsetPixels)
        } finally {
            host.close()
            state.detach(resolver)
        }
    }

    @Test
    public fun stateAndSelectionSaversStayWithinParcelBudgetAtMillionAndHundredThousandScale() {
        // 1. ParchmentState.Saver at 1,000,000-item deep offset: Parcel size strictly < 4 KB.
        val deepState = ParchmentState(initialFirstVisibleItemIndex = 999_999, initialFirstVisibleItemScrollOffset = 42)
        val deepOffset = 100_000_000L
        deepState.scrollEngine.updateBounds(deepOffset + 50_000L)
        deepState.scrollEngine.jumpTo(deepOffset)
        val deepAnchor = ParchmentAnchor(itemId = 999_999L, position = 999_999, edgeFromPadding = -42)
        deepState.applyMeasureResult(
            info = ParchmentLayoutInfo.Empty,
            firstIndex = 999_999,
            firstOffset = 42,
            nextAnchor = deepAnchor,
        )
        val stateBundle = requireNotNull(with(ParchmentState.Saver) { alwaysAllowSaverScope.save(deepState) })
        val (stateBytes, unparceledStateBundle) = roundTripBundleThroughParcel(stateBundle)
        assertTrue("ParchmentState Parcel budget must be < 4 KB, got $stateBytes bytes", stateBytes < 4_096)
        val restoredState = requireNotNull(ParchmentState.Saver.restore(unparceledStateBundle))
        assertEquals(999_999, restoredState.firstVisibleItemIndex)
        assertEquals(42, restoredState.firstVisibleItemScrollOffset)
        assertEquals(deepOffset, restoredState.scrollOffsetPixels)
        assertEquals(deepAnchor, restoredState.anchor)

        // 2. ParchmentSelectionState.Saver with 100,000 selected keys bounds Parcel cleanly and flags restore.
        val hundredThousand = 100_000
        val snapshot = ConstantTimeStridedSnapshot(hundredThousand, baseId = 500_000L, stride = 3L)
        val selection = ParchmentSelectionState()
        selection.selectRange(snapshot, fromKey = snapshot.idAt(0), toKey = snapshot.idAt(hundredThousand - 1))
        assertEquals(hundredThousand, selection.count)
        assertFalse(selection.isRestoreRequired)

        val selectionBundle =
            requireNotNull(with(ParchmentSelectionState.Saver) { alwaysAllowSaverScope.save(selection) })
        val (selectionBytes, unparceledSelectionBundle) = roundTripBundleThroughParcel(selectionBundle)
        assertTrue(
            "Bounded 100k selection Parcel must stay compact (< 8 KB), got $selectionBytes bytes",
            selectionBytes < 8_192,
        )
        val restoredSelection = requireNotNull(ParchmentSelectionState.Saver.restore(unparceledSelectionBundle))
        assertEquals(ParchmentSelectionState.DEFAULT_MAX_SAVED_KEYS, restoredSelection.count)
        assertTrue("Truncated 100k selection must mark isRestoreRequired = true", restoredSelection.isRestoreRequired)
        assertEquals(snapshot.idAt(0), restoredSelection.selectedKeys.first())
        assertEquals(
            snapshot.idAt(ParchmentSelectionState.DEFAULT_MAX_SAVED_KEYS - 1),
            restoredSelection.selectedKeys.last(),
        )
    }

    @Test
    public fun segmentedSnapshotServesMillionItemsWithO1LookupAndZeroFullMaterialization() {
        val million = 1_000_000
        val ordinal = PatternItemProvider.collect { items(million) { _ -> } }
        assertTrue(ordinal.snapshot is SegmentedSnapshot)
        assertEquals(million, ordinal.itemCount)
        for (probe in intArrayOf(0, 1, 500_000, 999_998, 999_999)) {
            assertEquals(probe.toLong(), ordinal.idAt(probe))
            assertEquals(probe, ordinal.positionForStableId(probe.toLong()))
        }
        assertEquals(-1, ordinal.positionForStableId(-1L))
        assertEquals(-1, ordinal.positionForStableId(million.toLong()))

        val backing = ConstantTimeStridedSnapshot(million, baseId = 5_000_000L, stride = 7L)
        val mixed =
            PatternItemProvider.collect {
                item(key = -10L) {}
                snapshot(backing) { _ -> }
                item(key = -20L) {}
            }
        assertEquals(million + 2, mixed.itemCount)
        assertEquals(0, backing.idAtCalls)
        assertEquals(0, backing.positionLookupCalls)

        assertEquals(-10L, mixed.idAt(0))
        assertEquals(5_000_000L, mixed.idAt(1))
        assertEquals(5_000_000L + 999_999L * 7L, mixed.idAt(million))
        assertEquals(-20L, mixed.idAt(million + 1))
        assertEquals("idAt must be O(1) without scanning backing snapshot", 2, backing.idAtCalls)

        assertEquals(500_001, mixed.positionForStableId(5_000_000L + 500_000L * 7L))
        assertEquals(1, mixed.positionForStableId(5_000_000L))
        assertEquals(million, mixed.positionForStableId(5_000_000L + 999_999L * 7L))
        assertEquals("positionForStableId must hit backing snapshot in O(1)", 3, backing.positionLookupCalls)
        assertEquals(0, mixed.positionForStableId(-10L))
        assertEquals(million + 1, mixed.positionForStableId(-20L))
        assertEquals(-1, mixed.positionForStableId(5_000_001L))
    }

    @Test
    public fun computeSnapDeltaMaxOnePageDoesNotDoubleAdvanceAfterHalfwayDrag() {
        val pageExtent = 360
        val forwardDragged =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 1L, IntOffset(-236, 0), IntSize(pageExtent, 200)),
                        ParchmentItemInfo(1, 2L, IntOffset(124, 0), IntSize(pageExtent, 200)),
                    ),
                viewportStartOffset = 236L,
                viewportEndOffset = 596L,
                totalItemsCount = 5,
                viewportSize = IntSize(pageExtent, 200),
                orientation = Orientation.Horizontal,
            )
        val ltrResolver =
            object : ScrollTargetResolver {
                override val viewportExtent: Int = pageExtent
                override val itemCount: Int = 5

                override fun scrollOffsetForItem(
                    index: Int,
                    edgeFromPadding: Int,
                ): Long = (index * pageExtent + edgeFromPadding).toLong()
            }
        val forwardDelta =
            computeSnapDelta(
                info = forwardDragged,
                alignment = SnapAlignment.CENTER,
                projectedDelta = 2_500.0,
                maxCellsPerFling = 1,
                options = SnapDeltaOptions(LayoutDirection.Ltr, false, ltrResolver, 236L),
            )
        assertEquals("Forward fling past 50% must land on page 1 (+124px), not page 2", 124.0, forwardDelta, 0.5)

        val backwardDragged =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(1, 2L, IntOffset(-124, 0), IntSize(pageExtent, 200)),
                        ParchmentItemInfo(2, 3L, IntOffset(236, 0), IntSize(pageExtent, 200)),
                    ),
                viewportStartOffset = 484L,
                viewportEndOffset = 844L,
                totalItemsCount = 5,
                viewportSize = IntSize(pageExtent, 200),
                orientation = Orientation.Horizontal,
            )
        val backwardDelta =
            computeSnapDelta(
                info = backwardDragged,
                alignment = SnapAlignment.CENTER,
                projectedDelta = -2_500.0,
                maxCellsPerFling = 1,
                options = SnapDeltaOptions(LayoutDirection.Ltr, false, ltrResolver, 484L),
            )
        assertEquals("Backward fling past 50% must land on page 1 (-124px), not page 0", -124.0, backwardDelta, 0.5)
    }

    @Test
    public fun layoutControllersRemeasureOnDynamicConfigChangesWithoutRedundantPasses() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            verifyGridAndSpatialControllerConfigSync(scope)
            verifyListPagerPatternAndCarouselConfigSync(scope)
        } finally {
            scope.cancel()
        }
    }
}

private fun attachCountingHost(state: ParchmentState): IntArray {
    val count = intArrayOf(0)
    state.scrollEngine.onRemeasurementAvailable(
        object : Remeasurement {
            override fun forceRemeasure() {
                count[0]++
            }
        },
    )
    return count
}

private fun verifyGridAndSpatialControllerConfigSync(scope: CoroutineScope) {
    val provider = mutableStateOf(PatternItemProvider.collect { items(10) { _ -> } })
    val gridState = ParchmentState()
    val gridCount = attachCountingHost(gridState)
    val grid = GridLayoutController(gridState, provider, scope, graphicsContext = null)
    val gridFlags = GridLayoutFlags(isInspection = true, animationsDisabled = true)
    grid.sync(GridLayoutConfig(2, 0, 0, 0, null, PaddingValues(0.dp)), gridFlags)
    assertEquals(0, grid.layoutConfigVersion)
    grid.sync(GridLayoutConfig(2, 0, 0, 0, null, PaddingValues(0.dp)), gridFlags)
    assertEquals(0, grid.layoutConfigVersion)
    grid.sync(GridLayoutConfig(1, 0, 0, 0, null, PaddingValues(0.dp)), gridFlags)
    assertEquals(1, grid.layoutConfigVersion)
    assertEquals(0, gridCount[0])
    grid.dispose()

    val spatialState = ParchmentState()
    val spatialCount = attachCountingHost(spatialState)
    val spatial = SpatialGridController(spatialState, provider, scope, graphicsContext = null)
    val ratios = ItemAspectRatios { 1f }
    val spatialFlags = SpatialGridFlags(PaddingValues(0.dp), false, false, true, true)
    spatial.sync(SpatialGridConfig(true, ratios, 2, 0, 0, 0), spatialFlags)
    spatial.sync(SpatialGridConfig(true, ratios, 2, 0, 0, 0), spatialFlags)
    assertEquals(0, spatial.layoutConfigVersion)
    spatial.sync(SpatialGridConfig(true, ratios, 3, 0, 0, 0), spatialFlags)
    assertEquals(1, spatial.layoutConfigVersion)
    assertEquals(0, spatialCount[0])
    spatial.dispose()
}

private fun verifyListPagerPatternAndCarouselConfigSync(scope: CoroutineScope) {
    val patternProvider = mutableStateOf(PatternItemProvider.collect { items(6) { _ -> } })
    val stickyTracker = StickyPinTracker()
    val listProvider = mutableStateOf(ListItemProvider.collect(stickyTracker) { items(6) { _ -> } })

    val listState = ParchmentState()
    val listCount = attachCountingHost(listState)
    val list = ListLayoutController(listState, listProvider, stickyTracker, scope, graphicsContext = null)
    val listCfgA = ListLayoutConfig(Orientation.Vertical, 0, null, 0, PaddingValues(0.dp), ListLayoutFlags(false))
    val listCfgB = ListLayoutConfig(Orientation.Vertical, 12, null, 0, PaddingValues(0.dp), ListLayoutFlags(false))
    list.sync(listCfgA, clip = false, inspection = true, disableAnimations = true)
    list.sync(listCfgA, clip = false, inspection = true, disableAnimations = true)
    assertEquals(0, list.layoutConfigVersion)
    list.sync(listCfgB, clip = false, inspection = true, disableAnimations = true)
    assertEquals(1, list.layoutConfigVersion)
    assertEquals(0, listCount[0])
    list.dispose()

    val pagerState = ParchmentState()
    val pagerCount = attachCountingHost(pagerState)
    val pager = PagerLayoutController(pagerState, patternProvider, scope, graphicsContext = null)
    pager.sync(PagerLayoutConfig(Orientation.Horizontal, false, 0, PaddingValues(0.dp), true))
    pager.sync(PagerLayoutConfig(Orientation.Horizontal, false, 0, PaddingValues(0.dp), true))
    assertEquals(0, pager.layoutConfigVersion)
    pager.sync(PagerLayoutConfig(Orientation.Horizontal, true, 8, PaddingValues(0.dp), true))
    assertEquals(1, pager.layoutConfigVersion)
    assertEquals(0, pagerCount[0])
    pager.dispose()

    val patternState = ParchmentState()
    val patternCount = attachCountingHost(patternState)
    val pattern = PatternLayoutController(patternState, patternProvider, scope, graphicsContext = null)
    val pat = parchmentPattern(Orientation.Vertical) { group(GridPatternItemDefinition(0, 0, 1, 1)) }
    pattern.sync(PatternLayoutConfig(pat, 0, 1f, PaddingValues(0.dp), PatternLayoutFlags(false, false)), true, true)
    pattern.sync(PatternLayoutConfig(pat, 0, 1f, PaddingValues(0.dp), PatternLayoutFlags(false, false)), true, true)
    assertEquals(0, pattern.layoutConfigVersion)
    pattern.sync(PatternLayoutConfig(pat, 8, 1f, PaddingValues(0.dp), PatternLayoutFlags(false, false)), true, true)
    assertEquals(1, pattern.layoutConfigVersion)
    assertEquals(0, patternCount[0])
    pattern.dispose()

    val carouselState = ParchmentState()
    val carouselCount = attachCountingHost(carouselState)
    val infoStore = CarouselItemInfoStore()
    val carouselProvider =
        mutableStateOf(
            MaskedCarouselItemProvider(
                patternProvider.value,
                androidx.compose.ui.graphics.RectangleShape,
                ParchmentCarouselOptions.Default,
                infoStore,
            ),
        )
    val carousel = CarouselLayoutController(carouselState, carouselProvider, scope, null, infoStore)
    carousel.sync(CarouselLayoutConfig(ParchmentCarouselPreset.HERO, 180, 48, 0, true))
    carousel.sync(CarouselLayoutConfig(ParchmentCarouselPreset.HERO, 180, 48, 0, true))
    assertEquals(0, carousel.layoutConfigVersion)
    carousel.sync(CarouselLayoutConfig(ParchmentCarouselPreset.CENTERED_HERO, 180, 48, 0, true))
    assertEquals(1, carousel.layoutConfigVersion)
    assertEquals(0, carouselCount[0])
    carousel.dispose()
}

private fun verifyListExtentSurfaceScaleTransitions() {
    val counts = intArrayOf(0, 1, 2, 100_000, 0, 25)
    for (count in counts) {
        val surface =
            ListExtentSurface(
                itemCount = count,
                spacingPx = 4,
                provider = null,
                vertical = true,
                defaultExtentPx = 100,
            )
        assertEquals(count, surface.itemCount)
        if (count == 0) {
            assertEquals(0L, surface.totalContentExtent())
            assertEquals(0, surface.firstIndexAt(5_500_000L))
        } else {
            assertTrue(surface.totalContentExtent() >= 100L)
            val lastIdx = count - 1
            assertEquals(lastIdx, surface.firstIndexAt(surface.startOf(lastIdx)))
            if (count == 100_000) {
                assertTrue(surface.totalContentExtent() > 10_000_000L)
                assertTrue(surface.observeMeasured(75_000, 240))
                assertEquals(240, surface.extentOf(75_000))
            }
        }
    }
}

private fun verifyListControllerScaleTransitions() {
    val state = ParchmentState()
    val tracker = StickyPinTracker()
    val providerState = mutableStateOf(buildOrdinalListProvider(tracker, 0))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = ListLayoutController(state, providerState, tracker, scope, graphicsContext = null)
    try {
        state.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
        state.attach(controller, controller)
        val cfg = ListLayoutConfig(Orientation.Vertical, 0, null, 0, PaddingValues(), ListLayoutFlags(false))
        controller.sync(cfg, clip = false, inspection = true, disableAnimations = true)
        val measureScope = createStressMeasureScope(LayoutDirection.Ltr) { 100 }

        fun stepTo(count: Int) {
            providerState.value = buildOrdinalListProvider(tracker, count)
            with(controller) { measureScope.measure(Constraints.fixed(300, 500)) }.placeChildren()
        }

        stepTo(0)
        assertEmptyState(state)
        stepTo(1)
        assertEquals(1, state.layoutInfo.totalItemsCount)
        stepTo(2)
        assertEquals(2, state.layoutInfo.totalItemsCount)
        stepTo(100_000)
        runBlocking { state.scrollToItem(60_000) }
        assertTrue("Expected deep list scroll > 5M px", state.scrollOffsetPixels > 5_000_000L)
        stepTo(100_000)
        assertTrue(state.firstVisibleItemIndex >= 55_000)
        assertTrue(state.layoutInfo.visibleItemsInfo.isNotEmpty())
        assertTrue(state.layoutInfo.visibleItemsInfo.all { it.index >= 0 })

        // Empty directly from > 5,000,000px deep scroll -> clamp to 0L and drop stale anchor!
        stepTo(0)
        assertEmptyState(state)
        stepTo(25)
        assertEquals(0L, state.scrollOffsetPixels)
        assertEquals(0, state.firstVisibleItemIndex)
        assertTrue(state.layoutInfo.visibleItemsInfo.isNotEmpty())
        assertTrue(state.layoutInfo.visibleItemsInfo.all { it.index in 0 until 25 })
    } finally {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

private fun verifyGridControllerScaleTransitions() {
    val state = ParchmentState()
    val providerState = mutableStateOf(ordinalPatterns(0))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = GridLayoutController(state, providerState, scope, graphicsContext = null)
    try {
        state.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
        state.attach(controller, controller)
        val cfg = GridLayoutConfig(fixedLanes = 2, 0, 0, verticalSpacingPx = 16, null, PaddingValues())
        val flags = GridLayoutFlags(false, false, isInspection = true, animationsDisabled = true)
        controller.sync(cfg, flags)
        val measureScope = createStressMeasureScope(LayoutDirection.Ltr) { 100 }

        fun stepTo(count: Int) {
            providerState.value = ordinalPatterns(count)
            with(controller) { measureScope.measure(Constraints.fixed(300, 500)) }.placeChildren()
        }

        stepTo(0)
        assertEmptyState(state)
        stepTo(1)
        stepTo(2)
        stepTo(100_000)
        runBlocking { state.scrollToItem(96_000) }
        assertTrue(
            "Expected deep grid scroll > 5M px, got ${state.scrollOffsetPixels}",
            state.scrollOffsetPixels > 5_000_000L,
        )
        stepTo(100_000)
        assertTrue(state.firstVisibleItemIndex >= 90_000)
        assertTrue(state.layoutInfo.visibleItemsInfo.isNotEmpty())
        assertTrue(state.layoutInfo.visibleItemsInfo.all { it.index >= 0 })

        stepTo(0)
        assertEmptyState(state)
        stepTo(25)
        assertEquals(0L, state.scrollOffsetPixels)
        assertEquals(0, state.firstVisibleItemIndex)
        assertTrue(state.layoutInfo.visibleItemsInfo.isNotEmpty())
        assertTrue(state.layoutInfo.visibleItemsInfo.all { it.index in 0 until 25 })
    } finally {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

private fun verifySpatialControllerScaleTransitions() {
    val state = ParchmentState()
    val providerState = mutableStateOf(ordinalPatterns(0))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = SpatialGridController(state, providerState, scope, graphicsContext = null)
    val ratios = ItemAspectRatios { 1.0f }
    try {
        state.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
        state.attach(controller, controller)
        controller.sync(
            SpatialGridConfig(true, ratios, fixedLanes = 2, 0, 0, 0),
            SpatialGridFlags(PaddingValues(), false, false, isInspection = true, animationsDisabled = true),
        )
        val measureScope = createStressMeasureScope(LayoutDirection.Ltr) { 150 }

        fun remeasure() {
            with(controller) { measureScope.measure(Constraints.fixed(300, 500)) }.placeChildren()
        }

        fun stepTo(count: Int) {
            providerState.value = ordinalPatterns(count)
            remeasure()
        }

        stepTo(0)
        assertEmptyState(state)
        stepTo(1)
        stepTo(2)
        stepTo(100_000)
        runBlocking { state.scrollToItem(75_000) }
        assertTrue("Expected deep spatial scroll > 5M px", state.scrollOffsetPixels > 5_000_000L)
        remeasure()
        assertTrue(state.firstVisibleItemIndex >= 70_000)
        assertTrue(state.layoutInfo.visibleItemsInfo.isNotEmpty())
        assertTrue(state.layoutInfo.visibleItemsInfo.all { it.index >= 0 })

        stepTo(0)
        assertEmptyState(state)
        stepTo(25)
        assertEquals(0L, state.scrollOffsetPixels)
        assertEquals(0, state.firstVisibleItemIndex)
        assertTrue(state.layoutInfo.visibleItemsInfo.isNotEmpty())
        assertTrue(state.layoutInfo.visibleItemsInfo.all { it.index in 0 until 25 })
    } finally {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

private fun verifyCarouselAndStateScaleTransitions() {
    for (preset in ParchmentCarouselPreset.entries) {
        verifyCarouselPresetScale(preset)
    }

    val state = ParchmentState()
    state.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
    state.scrollEngine.updateBounds(10_000_000L)
    state.scrollEngine.jumpTo(7_500_000L)
    state.applyMeasureResult(
        info = ParchmentLayoutInfo.Empty,
        firstIndex = 75_000,
        firstOffset = 12,
        nextAnchor = ParchmentAnchor(75_000L, 75_000, -12),
    )
    state.scrollEngine.updateBounds(0L)
    state.applyMeasureResult(ParchmentLayoutInfo.Empty, firstIndex = 0, firstOffset = 0, nextAnchor = null)
    assertEmptyState(state)
}

private fun verifyCarouselPresetScale(preset: ParchmentCarouselPreset) {
    for (count in intArrayOf(0, 1, 2, 100_000, 0, 25)) {
        val surface = CarouselEngine.create(400, 8, 180, 48, preset.enginePreset, count, false)
        if (count == 0) {
            assertEquals(0L, surface.maxScroll())
            assertEquals(0L, surface.clamp(6_000_000L))
            assertEquals(0L, surface.focalScroll(0))
        } else {
            assertTrue(surface.fullWidth() > 0)
            assertTrue(surface.maxScroll() >= 0L)
            if (count == 100_000) {
                val deep = surface.focalScroll(50_000)
                assertTrue("Expected deep carousel offset > 5M px for $preset", deep > 5_000_000L)
                assertTrue(surface.firstSlot(deep) >= 0L)
                assertTrue(surface.endExclusiveSlot(deep) > surface.firstSlot(deep))
            }
        }
    }
}

private fun assertEmptyState(state: ParchmentState) {
    assertEquals(0L, state.scrollOffsetPixels)
    assertEquals(0L, state.scrollEngine.maximum)
    assertEquals(0, state.firstVisibleItemIndex)
    assertEquals(0, state.firstVisibleItemScrollOffset)
    assertNull(state.anchor)
    assertTrue(state.layoutInfo.visibleItemsInfo.isEmpty())
    assertEquals(0, state.layoutInfo.totalItemsCount)
    assertFalse(state.canScrollForward)
    assertFalse(state.canScrollBackward)
}

private fun verifyZeroHeightMeasureBounded(
    count: Int,
    circular: Boolean,
) {
    val state = ParchmentState()
    val tracker = StickyPinTracker()
    val providerState = mutableStateOf(buildOrdinalListProvider(tracker, count))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = ListLayoutController(state, providerState, tracker, scope, graphicsContext = null)
    try {
        state.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
        state.attach(controller, controller)
        val flags = ListLayoutFlags(reverseLayout = false, circular = circular)
        val cfg = ListLayoutConfig(Orientation.Vertical, 0, OnePixelExtentProvider, 0, PaddingValues(), flags)
        controller.sync(cfg, clip = false, inspection = true, disableAnimations = true)
        val measureScope = createStressMeasureScope(LayoutDirection.Ltr) { 0 }
        with(controller) { measureScope.measure(Constraints.fixed(300, 400)) }.placeChildren()
        val visibleCount = state.layoutInfo.visibleItemsInfo.size
        assertEquals(
            "Zero-height measure (circular=$circular) must stop at exact cap $MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS",
            MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS,
            visibleCount,
        )
    } finally {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

private fun verifyOversizedSnapFling(
    state: ParchmentState,
    controller: ListLayoutController,
    measureScope: LazyLayoutMeasureScope,
) {
    state.scrollEngine.setOffsetSilently(300L)
    with(controller) { measureScope.measure(Constraints.fixed(300, 400)) }.placeChildren()
    for (alignment in listOf(SnapAlignment(0.0, 0.0), SnapAlignment(0.5, 0.5), SnapAlignment(1.0, 1.0))) {
        val delta = computeSnapDelta(state.layoutInfo, alignment, projectedDelta = 250.0, maxCellsPerFling = 1)
        assertTrue("Oversized item snap delta must be finite", delta.isFinite())
    }
    val snap = ParchmentSnapFlingBehavior(state, alignment = SnapAlignment(0.0, 0.0), maxCellsPerFling = 1)
    runBlocking {
        val residual =
            withContext(DeterministicFrameClock()) {
                val scrollScope =
                    object : ScrollScope {
                        override fun scrollBy(pixels: Float): Float {
                            val consumed = state.scrollEngine.consume(pixels)
                            with(controller) { measureScope.measure(Constraints.fixed(300, 400)) }.placeChildren()
                            return consumed
                        }
                    }
                with(snap) { scrollScope.performFling(initialVelocity = 1_400f) }
            }
        assertTrue("Oversized item snap fling residual must be finite", residual.isFinite())
        assertTrue("Offset must remain non-negative", state.scrollOffsetPixels >= 0L)
    }
}

private fun verifyListWithPadding(
    padding: PaddingValues,
    clip: Boolean,
) {
    val state = ParchmentState()
    val tracker = StickyPinTracker()
    val providerState = mutableStateOf(buildOrdinalListProvider(tracker, 20))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = ListLayoutController(state, providerState, tracker, scope, graphicsContext = null)
    try {
        state.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
        state.attach(controller, controller)
        val cfg = ListLayoutConfig(Orientation.Vertical, 8, null, 0, padding, ListLayoutFlags(false))
        controller.sync(cfg, clip = clip, inspection = true, disableAnimations = true)
        val measureScope = createStressMeasureScope(LayoutDirection.Ltr) { 100 }
        with(controller) { measureScope.measure(Constraints.fixed(300, 400)) }.placeChildren()
        assertTrue(state.scrollEngine.maximum >= 0L)
        assertTrue(state.scrollOffsetPixels >= 0L)
    } finally {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

private fun verifyGridWithPadding(
    padding: PaddingValues,
    clip: Boolean,
) {
    val state = ParchmentState()
    val providerState = mutableStateOf(ordinalPatterns(20))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = GridLayoutController(state, providerState, scope, graphicsContext = null)
    try {
        state.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
        state.attach(controller, controller)
        controller.sync(
            GridLayoutConfig(fixedLanes = 2, 0, 8, 8, null, padding),
            GridLayoutFlags(false, clip, isInspection = true, animationsDisabled = true),
        )
        val measureScope = createStressMeasureScope(LayoutDirection.Ltr) { 100 }
        with(controller) { measureScope.measure(Constraints.fixed(300, 400)) }.placeChildren()
        assertTrue(state.scrollEngine.maximum >= 0L)
        assertTrue(state.scrollOffsetPixels >= 0L)
    } finally {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

private fun verifySpatialWithPadding(
    padding: PaddingValues,
    clip: Boolean,
) {
    val state = ParchmentState()
    val providerState = mutableStateOf(ordinalPatterns(20))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = SpatialGridController(state, providerState, scope, graphicsContext = null)
    try {
        state.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
        state.attach(controller, controller)
        controller.sync(
            SpatialGridConfig(true, ItemAspectRatios { 1.0f }, fixedLanes = 2, 0, 8, 8),
            SpatialGridFlags(padding, false, clip, isInspection = true, animationsDisabled = true),
        )
        val measureScope = createStressMeasureScope(LayoutDirection.Ltr) { 120 }
        with(controller) { measureScope.measure(Constraints.fixed(300, 400)) }.placeChildren()
        assertTrue(state.scrollEngine.maximum >= 0L)
        assertTrue(state.scrollOffsetPixels >= 0L)
    } finally {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

private fun verifyPagerWithPadding(padding: PaddingValues) {
    val state = ParchmentState()
    val providerState = mutableStateOf(ordinalPatterns(5))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = PagerLayoutController(state, providerState, scope, graphicsContext = null)
    try {
        state.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
        state.attach(controller, controller)
        controller.sync(PagerLayoutConfig(Orientation.Vertical, false, 8, padding, isInspection = true), true)
        val measureScope = createStressMeasureScope(LayoutDirection.Ltr) { 200 }
        with(controller) { measureScope.measure(Constraints.fixed(300, 400)) }.placeChildren()
        assertTrue(state.scrollEngine.maximum >= 0L)
        assertTrue(state.scrollOffsetPixels >= 0L)
    } finally {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

private fun verifyCircularListAndExtentSurface() {
    val variableHeights = intArrayOf(90, 170, 250)
    for (count in intArrayOf(1, 2, 3)) {
        verifyCircularListForCount(count, variableHeights)
    }
}

private fun verifyCircularListForCount(
    count: Int,
    variableHeights: IntArray,
) {
    val state = ParchmentState()
    val tracker = StickyPinTracker()
    val providerState = mutableStateOf(buildOrdinalListProvider(tracker, count))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = ListLayoutController(state, providerState, tracker, scope, graphicsContext = null)
    try {
        state.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
        state.attach(controller, controller)
        val flags = ListLayoutFlags(reverseLayout = false, circular = true)
        val cfg = ListLayoutConfig(Orientation.Vertical, 10, null, 0, PaddingValues(), flags)
        controller.sync(cfg, clip = false, inspection = true, disableAnimations = true)
        val measureScope = createStressMeasureScope(LayoutDirection.Ltr) { idx -> variableHeights[idx % 3] }
        with(controller) { measureScope.measure(Constraints.fixed(300, 600)) }.placeChildren()

        val visible = state.layoutInfo.visibleItemsInfo
        assertEquals(count, visible.size)
        assertTrue(visible.all { it.index in 0 until count })
        if (count == 1) {
            assertEquals(0L, state.scrollEngine.maximum)
        } else {
            val surface = requireNotNull(controller.currentExtentSurface)
            val period = (surface.totalContentExtent() + 10L).coerceAtLeast(1L)
            val expectedPeriod = (0 until count).sumOf { variableHeights[it].toLong() + 10L }
            assertEquals(expectedPeriod, period)
            assertTrue(state.scrollEngine.maximum >= period * 1_000L)
            // Scroll backward across wrap seam from index 0 to index (count - 1).
            val consumed = state.scrollEngine.consume(-50f)
            assertEquals(-50f, consumed, 0.01f)
            with(controller) { measureScope.measure(Constraints.fixed(300, 600)) }.placeChildren()
            val firstVisible = state.layoutInfo.visibleItemsInfo.first()
            assertEquals(count - 1, firstVisible.index)
        }
    } finally {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

private fun verifyCircularCarouselOneTwoThree() {
    for (preset in ParchmentCarouselPreset.entries) {
        for (count in intArrayOf(1, 2, 3)) {
            val surface = CarouselEngine.create(400, 8, 180, 48, preset.enginePreset, count, true)
            assertEquals(count, surface.itemCount())
            if (count == 1) {
                assertFalse("Single item carousel must not activate circular wrap for $preset", surface.isCircular())
                assertEquals(0L, surface.maxScroll())
            } else {
                val focal = surface.nearestFocalScroll(count - 1, surface.centerScrollOffset())
                assertTrue(focal in 0L..surface.maxScroll())
                val first = surface.firstSlot(focal)
                val end = surface.endExclusiveSlot(focal)
                assertTrue(end >= first)
            }
        }
    }
}

private fun verifyCircularMathEdges() {
    assertEquals(0L, CircularVirtualSpace.circularVirtualMaxScroll(0L))
    assertEquals(0L, CircularVirtualSpace.circularCenterOffset(0L))
    assertEquals(0L, CircularVirtualSpace.wrapCircularPosition(42L, 0L))
    assertEquals(0L, CircularVirtualSpace.nearestCircularOffset(10L, 0L, 5L, 100L))

    for (period in longArrayOf(1L, 280L, 540L)) {
        val max = CircularVirtualSpace.circularVirtualMaxScroll(period)
        val center = CircularVirtualSpace.circularCenterOffset(period)
        assertEquals(0L, CircularVirtualSpace.wrapCircularPosition(center, period))
        assertEquals(period - 1L, CircularVirtualSpace.wrapCircularPosition(center - 1L, period))
        val nearestForward = CircularVirtualSpace.nearestCircularOffset(center + period - 1L, period, 0L, max)
        assertTrue(abs(nearestForward - (center + period - 1L)) <= 1L)
    }
}

private fun verifyCircularPagerOneTwoThree() {
    for (count in intArrayOf(1, 2, 3)) {
        verifyCircularPagerForCount(count)
    }
}

private fun verifyCircularPagerForCount(count: Int) {
    val state = ParchmentState()
    val providerState = mutableStateOf(ordinalPatterns(count))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = PagerLayoutController(state, providerState, scope, graphicsContext = null)
    try {
        state.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
        state.attach(controller, controller)
        controller.sync(PagerLayoutConfig(Orientation.Horizontal, true, 0, PaddingValues(), true), true)
        val measureScope = createStressMeasureScope(LayoutDirection.Ltr) { 200 }
        with(controller) { measureScope.measure(Constraints.fixed(300, 200)) }.placeChildren()

        if (count == 1) {
            assertFalse(controller.isCircular)
            assertEquals(0L, controller.circularPeriod)
            assertEquals(0L, state.scrollEngine.maximum)
        } else {
            assertTrue(controller.isCircular)
            assertEquals(count.toLong() * 300L, controller.circularPeriod)
            val centerSlot = circularCenterSlot(count)
            assertEquals(0, circularDataIndex(centerSlot, count))
            assertEquals(count - 1, circularDataIndex(centerSlot - 1L, count))
            val targetSlot = nearestCircularSlot(centerSlot, count - 1, count)
            val expectedSlot = if (count == 2) centerSlot + 1L else centerSlot - 1L
            assertEquals(expectedSlot, targetSlot)
            assertEquals(count - 1, circularDataIndex(targetSlot, count))
            val offsetTarget = requireNotNull(controller.scrollOffsetForItem(count - 1, 0))
            val expectedOffset =
                CircularVirtualSpace.nearestCircularOffset(
                    currentOffset = centerSlot * 300L,
                    periodLength = count.toLong() * 300L,
                    targetInPeriod = (count - 1).toLong() * 300L,
                    maxScroll = state.scrollEngine.maximum,
                )
            assertEquals(expectedOffset, offsetTarget)
        }
    } finally {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

private fun verifyPagerControllerRtlPass(reverseLayout: Boolean) {
    val ltrState = ParchmentState()
    val rtlState = ParchmentState()
    val provider = mutableStateOf(PatternItemProvider.collect { items(4, key = { 10L + it }) {} })
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val ltrController = PagerLayoutController(ltrState, provider, scope, graphicsContext = null)
    val rtlController = PagerLayoutController(rtlState, provider, scope, graphicsContext = null)
    try {
        val cfg =
            PagerLayoutConfig(
                orientation = Orientation.Horizontal,
                circular = false,
                spacingPx = 16,
                contentPadding = PaddingValues(start = 20.dp, end = 60.dp),
                isInspection = true,
                reverseLayout = reverseLayout,
            )
        ltrState.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
        rtlState.scrollEngine.onRemeasurementAvailable(NoopRemeasurement())
        ltrState.attach(ltrController, ltrController)
        rtlState.attach(rtlController, rtlController)
        ltrController.sync(cfg, disableAnimations = true)
        rtlController.sync(cfg, disableAnimations = true)

        with(ltrController) {
            createStressMeasureScope(LayoutDirection.Ltr) { 200 }.measure(Constraints.fixed(400, 200))
        }.placeChildren()
        with(rtlController) {
            createStressMeasureScope(LayoutDirection.Rtl) { 200 }.measure(Constraints.fixed(400, 200))
        }.placeChildren()

        val ltrItem0 = ltrState.layoutInfo.visibleItemsInfo.first()
        val rtlItem0 = rtlState.layoutInfo.visibleItemsInfo.first()
        assertEquals(320, ltrItem0.size.width)
        assertEquals(320, rtlItem0.size.width)
        assertEquals(400 - ltrItem0.offset.x - ltrItem0.size.width, rtlItem0.offset.x)
    } finally {
        ltrController.dispose()
        rtlController.dispose()
        ltrState.detach(ltrController)
        rtlState.detach(rtlController)
        scope.cancel()
    }
}

private fun buildOrdinalListProvider(
    tracker: StickyPinTracker,
    count: Int,
): ListItemProvider = ListItemProvider.collect(tracker) { items(count) { _ -> } }

private fun ordinalPatterns(count: Int): PatternItemProvider = PatternItemProvider.collect { items(count) { _ -> } }

private fun roundTripBundleThroughParcel(bundle: Bundle): Pair<Int, Bundle> {
    val parcel = Parcel.obtain()
    return try {
        parcel.writeBundle(bundle)
        val byteSize = parcel.dataSize()
        parcel.setDataPosition(0)
        val restored = requireNotNull(parcel.readBundle(bundle.javaClass.classLoader))
        byteSize to restored
    } finally {
        parcel.recycle()
    }
}

private fun measureAndLayoutView(
    view: View,
    width: Int,
    height: Int,
) {
    val wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
    val hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
    view.measure(wSpec, hSpec)
    view.layout(0, 0, width, height)
    shadowOf(Looper.getMainLooper()).idle()
}

private fun dispatchTap(
    view: View,
    x: Float,
    y: Float,
) {
    val downTime = SystemClock.uptimeMillis()
    val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
    val up = MotionEvent.obtain(downTime, downTime + 20L, MotionEvent.ACTION_UP, x, y, 0)
    try {
        val handledDown = view.dispatchTouchEvent(down)
        shadowOf(Looper.getMainLooper()).idle()
        val handledUp = view.dispatchTouchEvent(up)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Expected scrubber tap to be dispatched", handledDown || handledUp)
    } finally {
        down.recycle()
        up.recycle()
    }
}

private object OnePixelExtentProvider : ParchmentItemExtentProvider {
    override fun getItemExtent(
        position: Int,
        vertical: Boolean,
    ): Int = 1

    override fun getItemExtentPrefix(
        count: Int,
        vertical: Boolean,
    ): Long = count.toLong()
}

private class NoopRemeasurement : Remeasurement {
    override fun forceRemeasure() = Unit
}

private class DeterministicFrameClock(
    private val stepNanos: Long = 16_000_000L,
) : MonotonicFrameClock {
    private var nowNanos: Long = 0L

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        val current = nowNanos
        nowNanos += stepNanos
        return onFrame(current)
    }
}

private class ConstantTimeStridedSnapshot(
    override val itemCount: Int,
    private val baseId: Long,
    private val stride: Long,
) : ParchmentSnapshot {
    var idAtCalls: Int = 0
        private set
    var positionLookupCalls: Int = 0
        private set

    override fun idAt(position: Int): Long {
        idAtCalls++
        return baseId + position.toLong() * stride
    }

    override fun positionForStableId(stableId: Long): Int {
        positionLookupCalls++
        val shifted = stableId - baseId
        if (shifted < 0L || shifted % stride != 0L) return -1
        val candidate = shifted / stride
        return if (candidate in 0L until itemCount.toLong()) candidate.toInt() else -1
    }
}

private class ScrubberLooperDispatcher : CoroutineDispatcher() {
    private val handler = Handler(Looper.getMainLooper())

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        handler.post(block)
    }
}

private class ScrubberComposeHost private constructor(
    val view: ComposeView,
    private val activityController: org.robolectric.android.controller.ActivityController<Activity>,
    private val owner: RobolectricComposeOwner,
    private val recomposer: Recomposer,
    private val scope: CoroutineScope,
) {
    fun close() {
        view.disposeComposition()
        recomposer.cancel()
        scope.cancel()
        owner.destroy()
        activityController.close()
        shadowOf(Looper.getMainLooper()).idle()
    }

    companion object {
        fun create(): ScrubberComposeHost {
            val controller = Robolectric.buildActivity(Activity::class.java).setup()
            val composeView = ComposeView(controller.get())
            val owner = RobolectricComposeOwner()
            val hostContext = ScrubberLooperDispatcher() + BroadcastFrameClock()
            val recomposer = Recomposer(hostContext)
            val scope = CoroutineScope(SupervisorJob() + hostContext)
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
            val decor = controller.get().window.decorView
            decor.setViewTreeLifecycleOwner(owner)
            decor.setViewTreeSavedStateRegistryOwner(owner)
            composeView.setParentCompositionContext(recomposer)
            controller.get().setContentView(composeView)
            return ScrubberComposeHost(composeView, controller, owner, recomposer, scope)
        }
    }
}

private class RobolectricComposeOwner :
    LifecycleOwner,
    SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = registry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    init {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

private class StressPlacementScope(
    override val parentLayoutDirection: LayoutDirection,
) : Placeable.PlacementScope() {
    override val parentWidth: Int = 400
}

private class StressMeasureScope(
    override val layoutDirection: LayoutDirection,
) : MeasureScope {
    override val density: Float = 1f
    override val fontScale: Float = 1f

    override fun layout(
        width: Int,
        height: Int,
        alignmentLines: Map<AlignmentLine, Int>,
        rulers: (RulerScope.() -> Unit)?,
        placementBlock: Placeable.PlacementScope.() -> Unit,
    ): MeasureResult =
        object : MeasureResult {
            override val width: Int = width
            override val height: Int = height
            override val alignmentLines: Map<AlignmentLine, Int> = alignmentLines

            override fun placeChildren() {
                StressPlacementScope(layoutDirection).placementBlock()
            }
        }
}

private fun createStressMeasureScope(
    layoutDirection: LayoutDirection,
    heightForIndex: (Int) -> Int,
): LazyLayoutMeasureScope {
    val delegate = StressMeasureScope(layoutDirection)
    return Proxy.newProxyInstance(
        LazyLayoutMeasureScope::class.java.classLoader,
        arrayOf(LazyLayoutMeasureScope::class.java),
    ) { _, method, args ->
        val safeArgs = args ?: emptyArray()
        if (method.name == "compose" && safeArgs.size == 1 && safeArgs[0] is Int) {
            listOf(StressMeasurable(heightForIndex(safeArgs[0] as Int)))
        } else {
            val target = delegate.javaClass.getMethod(method.name, *method.parameterTypes)
            target.invoke(delegate, *safeArgs)
        }
    } as LazyLayoutMeasureScope
}

private class StressMeasurable(
    private val preferredHeight: Int,
) : Measurable {
    override val parentData: Any? = null

    override fun measure(constraints: Constraints): Placeable {
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        val height =
            if (constraints.hasFixedHeight) {
                constraints.maxHeight
            } else {
                preferredHeight.coerceIn(constraints.minHeight, constraints.maxHeight)
            }
        return StressPlaceable(width, height)
    }

    override fun minIntrinsicWidth(height: Int): Int = 0

    override fun maxIntrinsicWidth(height: Int): Int = 0

    override fun minIntrinsicHeight(width: Int): Int = preferredHeight

    override fun maxIntrinsicHeight(width: Int): Int = preferredHeight
}

private class StressPlaceable(
    width: Int,
    height: Int,
) : Placeable() {
    init {
        measurementConstraints = Constraints.fixed(width, height)
        measuredSize = IntSize(width, height)
    }

    override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

    override fun placeAt(
        position: IntOffset,
        zIndex: Float,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) = Unit
}
