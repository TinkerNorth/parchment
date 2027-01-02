// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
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
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.createFakeLazyMeasureScope
import mobi.parchment.engine.CarouselEngine
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

public class NativeRealWorldStressAndBoundaryTest {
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
            state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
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
                createFakeLazyMeasureScope(LayoutDirection.Ltr) { index ->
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

private fun attachCountingRemeasurement(state: ParchmentState): FakeRemeasurement {
    val host = FakeRemeasurement()
    state.scrollEngine.onRemeasurementAvailable(host)
    return host
}

private fun verifyGridAndSpatialControllerConfigSync(scope: CoroutineScope) {
    val provider = mutableStateOf(PatternItemProvider.collect { items(10) { _ -> } })
    val gridState = ParchmentState()
    val gridHost = attachCountingRemeasurement(gridState)
    val grid = GridLayoutController(gridState, provider, scope, graphicsContext = null)
    val gridFlags = GridLayoutFlags(isInspection = true, animationsDisabled = true)
    grid.sync(GridLayoutConfig(2, 0, 0, 0, null, PaddingValues(0.dp)), gridFlags)
    assertEquals(0, grid.layoutConfigVersion)
    grid.sync(GridLayoutConfig(2, 0, 0, 0, null, PaddingValues(0.dp)), gridFlags)
    assertEquals(0, grid.layoutConfigVersion)
    grid.sync(GridLayoutConfig(1, 0, 0, 0, null, PaddingValues(0.dp)), gridFlags)
    assertEquals(1, grid.layoutConfigVersion)
    assertEquals(0, gridHost.remeasureCount)
    grid.dispose()

    val spatialState = ParchmentState()
    val spatialHost = attachCountingRemeasurement(spatialState)
    val spatial = SpatialGridController(spatialState, provider, scope, graphicsContext = null)
    val ratios = ItemAspectRatios { 1f }
    val spatialFlags = SpatialGridFlags(PaddingValues(0.dp), false, false, true, true)
    spatial.sync(SpatialGridConfig(true, ratios, 2, 0, 0, 0), spatialFlags)
    spatial.sync(SpatialGridConfig(true, ratios, 2, 0, 0, 0), spatialFlags)
    assertEquals(0, spatial.layoutConfigVersion)
    spatial.sync(SpatialGridConfig(true, ratios, 3, 0, 0, 0), spatialFlags)
    assertEquals(1, spatial.layoutConfigVersion)
    assertEquals(0, spatialHost.remeasureCount)
    spatial.dispose()
}

private fun verifyListPagerPatternAndCarouselConfigSync(scope: CoroutineScope) {
    val patternProvider = mutableStateOf(PatternItemProvider.collect { items(6) { _ -> } })
    val stickyTracker = StickyPinTracker()
    val listProvider = mutableStateOf(ListItemProvider.collect(stickyTracker) { items(6) { _ -> } })

    val listState = ParchmentState()
    val listHost = attachCountingRemeasurement(listState)
    val list = ListLayoutController(listState, listProvider, stickyTracker, scope, graphicsContext = null)
    val listCfgA = ListLayoutConfig(Orientation.Vertical, 0, null, 0, PaddingValues(0.dp), ListLayoutFlags(false))
    val listCfgB = ListLayoutConfig(Orientation.Vertical, 12, null, 0, PaddingValues(0.dp), ListLayoutFlags(false))
    list.sync(listCfgA, clip = false, inspection = true, disableAnimations = true)
    list.sync(listCfgA, clip = false, inspection = true, disableAnimations = true)
    assertEquals(0, list.layoutConfigVersion)
    list.sync(listCfgB, clip = false, inspection = true, disableAnimations = true)
    assertEquals(1, list.layoutConfigVersion)
    assertEquals(0, listHost.remeasureCount)
    list.dispose()

    val pagerState = ParchmentState()
    val pagerHost = attachCountingRemeasurement(pagerState)
    val pager = PagerLayoutController(pagerState, patternProvider, scope, graphicsContext = null)
    pager.sync(PagerLayoutConfig(Orientation.Horizontal, false, 0, PaddingValues(0.dp), true))
    pager.sync(PagerLayoutConfig(Orientation.Horizontal, false, 0, PaddingValues(0.dp), true))
    assertEquals(0, pager.layoutConfigVersion)
    pager.sync(PagerLayoutConfig(Orientation.Horizontal, true, 8, PaddingValues(0.dp), true))
    assertEquals(1, pager.layoutConfigVersion)
    assertEquals(0, pagerHost.remeasureCount)
    pager.dispose()

    val patternState = ParchmentState()
    val patternHost = attachCountingRemeasurement(patternState)
    val pattern = PatternLayoutController(patternState, patternProvider, scope, graphicsContext = null)
    val pat = parchmentPattern(Orientation.Vertical) { group(GridPatternItemDefinition(0, 0, 1, 1)) }
    pattern.sync(PatternLayoutConfig(pat, 0, 1f, PaddingValues(0.dp), PatternLayoutFlags(false, false)), true, true)
    pattern.sync(PatternLayoutConfig(pat, 0, 1f, PaddingValues(0.dp), PatternLayoutFlags(false, false)), true, true)
    assertEquals(0, pattern.layoutConfigVersion)
    pattern.sync(PatternLayoutConfig(pat, 8, 1f, PaddingValues(0.dp), PatternLayoutFlags(false, false)), true, true)
    assertEquals(1, pattern.layoutConfigVersion)
    assertEquals(0, patternHost.remeasureCount)
    pattern.dispose()

    val carouselState = ParchmentState()
    val carouselHost = attachCountingRemeasurement(carouselState)
    val infoStore = CarouselItemInfoStore()
    val carouselProvider =
        mutableStateOf(
            MaskedCarouselItemProvider(
                patternProvider.value,
                RectangleShape,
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
    assertEquals(0, carouselHost.remeasureCount)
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
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
        val cfg = ListLayoutConfig(Orientation.Vertical, 0, null, 0, PaddingValues(), ListLayoutFlags(false))
        controller.sync(cfg, clip = false, inspection = true, disableAnimations = true)
        val measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { 100 }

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
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
        val cfg = GridLayoutConfig(fixedLanes = 2, 0, 0, verticalSpacingPx = 16, null, PaddingValues())
        val flags = GridLayoutFlags(false, false, isInspection = true, animationsDisabled = true)
        controller.sync(cfg, flags)
        val measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { 100 }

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
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
        controller.sync(
            SpatialGridConfig(true, ratios, fixedLanes = 2, 0, 0, 0),
            SpatialGridFlags(PaddingValues(), false, false, isInspection = true, animationsDisabled = true),
        )
        val measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { 150 }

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
    state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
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
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
        val flags = ListLayoutFlags(reverseLayout = false, circular = circular)
        val cfg = ListLayoutConfig(Orientation.Vertical, 0, OnePixelExtentProvider, 0, PaddingValues(), flags)
        controller.sync(cfg, clip = false, inspection = true, disableAnimations = true)
        val measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { 0 }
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

private fun assertNonNegativeBounds(state: ParchmentState) {
    assertTrue(state.scrollEngine.maximum >= 0L)
    assertTrue(state.scrollOffsetPixels >= 0L)
}

private fun verifyListWithPadding(
    padding: PaddingValues,
    clip: Boolean,
) {
    val state = ParchmentState()
    val tracker = StickyPinTracker()
    val provider = mutableStateOf(buildOrdinalListProvider(tracker, 20))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = ListLayoutController(state, provider, tracker, scope, null)
    try {
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
        val cfg = ListLayoutConfig(Orientation.Vertical, 8, null, 0, padding, ListLayoutFlags(false))
        controller.sync(cfg, clip = clip, inspection = true, disableAnimations = true)
        val measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { 100 }
        with(controller) { measureScope.measure(Constraints.fixed(300, 400)) }.placeChildren()
        assertNonNegativeBounds(state)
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
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = GridLayoutController(state, mutableStateOf(ordinalPatterns(20)), scope, null)
    try {
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
        controller.sync(
            GridLayoutConfig(fixedLanes = 2, 0, 8, 8, null, padding),
            GridLayoutFlags(false, clip, isInspection = true, animationsDisabled = true),
        )
        val measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { 100 }
        with(controller) { measureScope.measure(Constraints.fixed(300, 400)) }.placeChildren()
        assertNonNegativeBounds(state)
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
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = SpatialGridController(state, mutableStateOf(ordinalPatterns(20)), scope, null)
    try {
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
        controller.sync(
            SpatialGridConfig(true, ItemAspectRatios { 1.0f }, fixedLanes = 2, 0, 8, 8),
            SpatialGridFlags(padding, false, clip, isInspection = true, animationsDisabled = true),
        )
        val measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { 120 }
        with(controller) { measureScope.measure(Constraints.fixed(300, 400)) }.placeChildren()
        assertNonNegativeBounds(state)
    } finally {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

private fun verifyPagerWithPadding(padding: PaddingValues) {
    val state = ParchmentState()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = PagerLayoutController(state, mutableStateOf(ordinalPatterns(5)), scope, null)
    try {
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
        controller.sync(PagerLayoutConfig(Orientation.Vertical, false, 8, padding, isInspection = true), true)
        val measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { 200 }
        with(controller) { measureScope.measure(Constraints.fixed(300, 400)) }.placeChildren()
        assertNonNegativeBounds(state)
    } finally {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

private fun buildOrdinalListProvider(
    tracker: StickyPinTracker,
    count: Int,
): ListItemProvider = ListItemProvider.collect(tracker) { items(count) { _ -> } }

private fun ordinalPatterns(count: Int): PatternItemProvider = PatternItemProvider.collect { items(count) { _ -> } }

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
