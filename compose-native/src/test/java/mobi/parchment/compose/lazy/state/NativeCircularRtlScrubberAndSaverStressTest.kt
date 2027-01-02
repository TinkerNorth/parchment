// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import android.os.Bundle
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentSection
import mobi.parchment.compose.lazy.ParchmentSectionList
import mobi.parchment.compose.lazy.ParchmentSectionScrubber
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.SegmentedSnapshot
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.MeasuredPage
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutController
import mobi.parchment.compose.lazy.internal.layout.PagerMeasureFrame
import mobi.parchment.compose.lazy.internal.layout.PagerViewportSpec
import mobi.parchment.compose.lazy.internal.layout.PagerWindowCore
import mobi.parchment.compose.lazy.internal.layout.SnapDeltaOptions
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.internal.layout.circularCenterSlot
import mobi.parchment.compose.lazy.internal.layout.circularDataIndex
import mobi.parchment.compose.lazy.internal.layout.computeSnapDelta
import mobi.parchment.compose.lazy.internal.layout.nearestCircularSlot
import mobi.parchment.compose.lazy.internal.layout.resolvePagerHorizontalX
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.FakeMonotonicFrameClock
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.createFakeLazyMeasureScope
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import mobi.parchment.engine.CarouselEngine
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeCircularRtlScrubberAndSaverStressTest {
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
            state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
            state.attach(controller, controller)
            val cfg = ListLayoutConfig(Orientation.Vertical, 0, null, 0, PaddingValues(), ListLayoutFlags(false))
            controller.sync(cfg, clip = false, inspection = true, disableAnimations = true)
            val measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr, heightForIndex)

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

            verifyOversizedSnapFling(state, controller, measureScope)
        } finally {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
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
                MeasuredPage(0, 10L, mainStart = 24, crossStart = 0, placeable = FakePlaceable(336, 240)),
                MeasuredPage(1, 11L, mainStart = 376, crossStart = 0, placeable = FakePlaceable(336, 240)),
            )
        PagerWindowCore.publishInfo(directState, config, frame, pages, isRtl = true)
        val directVisible = directState.layoutInfo.visibleItemsInfo
        assertEquals(2, directVisible.size)
        assertEquals(resolvePagerHorizontalX(24, 336, 400, isRtl = true), directVisible[0].offset.x)
        assertEquals(40, directVisible[0].offset.x)
        assertEquals(resolvePagerHorizontalX(376, 336, 400, isRtl = true), directVisible[1].offset.x)
        assertEquals(-312, directVisible[1].offset.x)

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
        val resolver = createLinearScrollResolver(state, itemCount = 60, itemExtent = 100)
        val remeasurement = attachLinearRemeasurement(state, resolver)
        state.scrollEngine.updateBounds(5_600L)
        state.attach(resolver, resolver)
        remeasurement.forceRemeasure()

        val selected = ArrayList<Long>()
        try {
            withComposeNativeHost(
                width = 80,
                height = 240,
                content = {
                    ParchmentSectionScrubber(
                        sections = sections,
                        state = state,
                        modifier = Modifier.fillMaxSize(),
                        onSectionSelected = { check(selected.add(it.key)) },
                    )
                },
            ) { host ->
                dispatchTap(host.view, x = 40f, y = 12f)
                host.stepFrames(1)
                assertEquals(listOf(1L), selected)
                assertEquals(0, state.firstVisibleItemIndex)

                runBlocking { state.scrollToItem(40) }
                host.stepFrames(1)
                assertEquals(40, state.firstVisibleItemIndex)
                assertEquals(2, sections.indexForPosition(state.firstVisibleItemIndex))

                dispatchTap(host.view, x = 40f, y = 12f)
                host.stepFrames(1)
                assertEquals("Repeat tap on section 0 must not be suppressed", listOf(1L, 1L), selected)
                assertEquals(0, state.firstVisibleItemIndex)
                assertEquals(0L, state.scrollOffsetPixels)
            }
        } finally {
            state.detach(resolver)
        }
    }

    @Test
    public fun stateAndSelectionSaversStayWithinParcelBudgetAtMillionAndHundredThousandScale() {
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
        val stateBundle = requireNotNull(with(ParchmentState.Saver) { AlwaysAllowSaverScope.save(deepState) })
        val (stateBytes, unparceledStateBundle) = roundTripBundleThroughParcel(stateBundle)
        assertTrue("ParchmentState Parcel budget must be < 4 KB, got $stateBytes bytes", stateBytes < 4_096)
        val restoredState = requireNotNull(ParchmentState.Saver.restore(unparceledStateBundle))
        assertEquals(999_999, restoredState.firstVisibleItemIndex)
        assertEquals(42, restoredState.firstVisibleItemScrollOffset)
        assertEquals(deepOffset, restoredState.scrollOffsetPixels)
        assertEquals(deepAnchor, restoredState.anchor)

        val hundredThousand = 100_000
        val snapshot = ConstantTimeStridedSnapshot(hundredThousand, baseId = 500_000L, stride = 3L)
        val selection = ParchmentSelectionState()
        selection.selectRange(snapshot, fromKey = snapshot.idAt(0), toKey = snapshot.idAt(hundredThousand - 1))
        assertEquals(hundredThousand, selection.count)
        assertFalse(selection.isRestoreRequired)

        val selectionBundle =
            requireNotNull(with(ParchmentSelectionState.Saver) { AlwaysAllowSaverScope.save(selection) })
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
}

private fun createLinearScrollResolver(
    state: ParchmentState,
    itemCount: Int,
    itemExtent: Int,
): ScrollTargetResolver =
    object : ScrollTargetResolver {
        override val viewportExtent: Int = 400
        override val itemCount: Int = itemCount

        override fun scrollOffsetForItem(
            index: Int,
            edgeFromPadding: Int,
        ): Long = (index.toLong() * itemExtent + edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)
    }

private fun attachLinearRemeasurement(
    state: ParchmentState,
    resolver: ScrollTargetResolver,
): FakeRemeasurement {
    val remeasurement =
        FakeRemeasurement {
            val idx = (state.scrollOffsetPixels / 100L).toInt().coerceIn(0, resolver.itemCount - 1)
            val item = ParchmentItemInfo(idx, idx.toLong(), IntOffset.Zero, IntSize(300, 100))
            val info =
                ParchmentLayoutInfo(
                    visibleItemsInfo = listOf(item),
                    viewportStartOffset = state.scrollOffsetPixels,
                    viewportEndOffset = state.scrollOffsetPixels + 400L,
                    totalItemsCount = resolver.itemCount,
                    viewportSize = IntSize(300, 400),
                    axisConfig = ParchmentAxisConfig(Orientation.Vertical),
                )
            state.applyMeasureResult(info, idx, 0, ParchmentAnchor(idx.toLong(), idx, 0))
        }
    state.scrollEngine.onRemeasurementAvailable(remeasurement)
    return remeasurement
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
            withContext(FakeMonotonicFrameClock()) {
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
    val providerState = mutableStateOf(ListItemProvider.collect(tracker) { items(count) { _ -> } })
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = ListLayoutController(state, providerState, tracker, scope, graphicsContext = null)
    try {
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
        val flags = ListLayoutFlags(reverseLayout = false, circular = true)
        val cfg = ListLayoutConfig(Orientation.Vertical, 10, null, 0, PaddingValues(), flags)
        controller.sync(cfg, clip = false, inspection = true, disableAnimations = true)
        val measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { idx -> variableHeights[idx % 3] }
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
    val providerState = mutableStateOf(PatternItemProvider.collect { items(count) { _ -> } })
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = PagerLayoutController(state, providerState, scope, graphicsContext = null)
    try {
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
        controller.sync(PagerLayoutConfig(Orientation.Horizontal, true, 0, PaddingValues(), true), true)
        val measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { 200 }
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
        ltrState.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        rtlState.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        ltrState.attach(ltrController, ltrController)
        rtlState.attach(rtlController, rtlController)
        ltrController.sync(cfg, disableAnimations = true)
        rtlController.sync(cfg, disableAnimations = true)

        with(ltrController) {
            createFakeLazyMeasureScope(LayoutDirection.Ltr) { 200 }.measure(Constraints.fixed(400, 200))
        }.placeChildren()
        with(rtlController) {
            createFakeLazyMeasureScope(LayoutDirection.Rtl) { 200 }.measure(Constraints.fixed(400, 200))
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
