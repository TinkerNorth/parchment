// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Remeasurement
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
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.SemanticsCore
import mobi.parchment.compose.lazy.internal.layout.CarouselEngineCache
import mobi.parchment.compose.lazy.internal.layout.CarouselFocalSnapFlingBehavior
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutController
import mobi.parchment.compose.lazy.internal.layout.MaskedCarouselItemProvider
import mobi.parchment.compose.lazy.internal.layout.MeasuredPage
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PagerMeasureFrame
import mobi.parchment.compose.lazy.internal.layout.PagerRestoreRequest
import mobi.parchment.compose.lazy.internal.layout.PagerViewportSpec
import mobi.parchment.compose.lazy.internal.layout.PagerWindowCore
import mobi.parchment.compose.lazy.internal.layout.SnapDeltaOptions
import mobi.parchment.compose.lazy.internal.layout.circularCenterSlot
import mobi.parchment.compose.lazy.internal.layout.circularTotalSlots
import mobi.parchment.compose.lazy.internal.layout.computeSnapDelta
import mobi.parchment.compose.lazy.internal.layout.resolveOffscreenFocusX
import mobi.parchment.compose.lazy.internal.layout.resolvePagerFocusMainStart
import mobi.parchment.compose.lazy.internal.layout.resolvePagerHorizontalX
import mobi.parchment.compose.lazy.internal.layout.resolvePagerPageOffset
import mobi.parchment.compose.lazy.internal.layout.restoreCarouselScrollOffset
import mobi.parchment.compose.lazy.internal.layout.restorePagerScrollOffset
import mobi.parchment.compose.lazy.internal.motion.MultiLayerParallaxCache
import mobi.parchment.compose.lazy.internal.motion.ParallaxPlaneStrip
import mobi.parchment.compose.lazy.internal.motion.ParallaxSceneEntry
import mobi.parchment.compose.lazy.internal.motion.PreparedParallaxLayer
import mobi.parchment.compose.lazy.internal.motion.StageViewport
import mobi.parchment.compose.lazy.internal.motion.findVisibleParallaxSceneRange
import mobi.parchment.compose.lazy.internal.motion.publishParallaxForegroundState
import mobi.parchment.compose.lazy.internal.motion.restoreParallaxScrollOffset
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeCarouselPagerSnapParallaxHardeningTest {
    @Test
    public fun peekingPagerFlingForwardAndBackwardSnapsFromCenteredAnchor() {
        val visible =
            listOf(
                ParchmentItemInfo(index = 4, key = 4L, offset = IntOffset(-252, 0), size = IntSize(300, 400)),
                ParchmentItemInfo(index = 5, key = 5L, offset = IntOffset(48, 0), size = IntSize(300, 400)),
                ParchmentItemInfo(index = 6, key = 6L, offset = IntOffset(348, 0), size = IntSize(300, 400)),
            )
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo = visible,
                viewportStartOffset = 1_500L,
                viewportEndOffset = 1_896L,
                totalItemsCount = 10,
                viewportSize = IntSize(396, 400),
                axisConfig =
                    ParchmentAxisConfig(
                        orientation = Orientation.Horizontal,
                        reverseLayout = false,
                        beforeContentPadding = 48,
                        afterContentPadding = 48,
                    ),
            )
        val center = SnapAlignment(0.5, 0.5)

        val forwardDelta = computeSnapDelta(info, center, projectedDelta = 260.0, maxCellsPerFling = 1)
        assertEquals("Forward fling must snap to page 6, not deadlock on page 4", 300.0, forwardDelta, 0.001)

        val backwardDelta = computeSnapDelta(info, center, projectedDelta = -260.0, maxCellsPerFling = 1)
        assertEquals("Backward fling must snap to page 4", -300.0, backwardDelta, 0.001)

        val gentleDelta = computeSnapDelta(info, center, projectedDelta = 20.0, maxCellsPerFling = 1)
        assertEquals("Gentle release stays centered on page 5", 0.0, gentleDelta, 0.001)
    }

    @Test
    public fun snapDeltaRespectsReverseLayoutAndHorizontalRtlDirection() {
        val center = SnapAlignment(0.5, 0.5)
        val reversedVertical =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(index = 0, key = 0L, offset = IntOffset(0, 200), size = IntSize(200, 100)),
                        ParchmentItemInfo(index = 1, key = 1L, offset = IntOffset(0, 100), size = IntSize(200, 100)),
                        ParchmentItemInfo(index = 2, key = 2L, offset = IntOffset(0, 0), size = IntSize(200, 100)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 300L,
                totalItemsCount = 10,
                viewportSize = IntSize(200, 300),
                axisConfig = ParchmentAxisConfig(orientation = Orientation.Vertical, reverseLayout = true),
            )
        assertEquals(100.0, computeSnapDelta(reversedVertical, center, 100.0, maxCellsPerFling = 1), 0.001)
        assertEquals(-100.0, computeSnapDelta(reversedVertical, center, -100.0, maxCellsPerFling = 1), 0.001)

        val rtlHorizontal =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(index = 0, key = 0L, offset = IntOffset(50, 0), size = IntSize(300, 200)),
                        ParchmentItemInfo(index = 1, key = 1L, offset = IntOffset(-250, 0), size = IntSize(300, 200)),
                    ),
                viewportStartOffset = 50L,
                viewportEndOffset = 350L,
                totalItemsCount = 6,
                viewportSize = IntSize(300, 200),
                axisConfig = ParchmentAxisConfig(orientation = Orientation.Horizontal, reverseLayout = false),
            )
        val rtlOptions = SnapDeltaOptions(layoutDirection = LayoutDirection.Rtl)
        assertEquals(250.0, computeSnapDelta(rtlHorizontal, center, 300.0, 1, rtlOptions), 0.001)
        assertEquals(-50.0, computeSnapDelta(rtlHorizontal, center, -100.0, 1, rtlOptions), 0.001)
    }

    @Test
    public fun snapDeltaAppliesWrapStepOnlyInCircularMode() {
        val leading = SnapAlignment(0.0, 0.0)
        val fourItems =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(index = 0, key = 0L, offset = IntOffset(0, 0), size = IntSize(100, 100)),
                        ParchmentItemInfo(index = 1, key = 1L, offset = IntOffset(100, 0), size = IntSize(100, 100)),
                        ParchmentItemInfo(index = 2, key = 2L, offset = IntOffset(200, 0), size = IntSize(100, 100)),
                        ParchmentItemInfo(index = 3, key = 3L, offset = IntOffset(300, 0), size = IntSize(100, 100)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 4,
                viewportSize = IntSize(400, 100),
                axisConfig = ParchmentAxisConfig(orientation = Orientation.Horizontal),
            )
        val finite = SnapDeltaOptions(isCircular = false)
        val circular = SnapDeltaOptions(isCircular = true)
        assertEquals(100.0, computeSnapDelta(fourItems, leading, 320.0, maxCellsPerFling = 1, finite), 0.001)
        assertEquals(300.0, computeSnapDelta(fourItems, leading, 320.0, maxCellsPerFling = 1, circular), 0.001)
    }

    @Test
    public fun unboundedSnapFlingCoastsPastInitialWindowAndSnapsCleanly() {
        runBlocking {
            val state = ParchmentState()
            publishSyntheticVerticalList(state, scrollY = 0.0, itemHeight = 100, viewportHeight = 300, totalItems = 60)
            var currentScroll = 0.0
            var firstFrameScroll = 0f
            var frameCalls = 0
            val snap = ParchmentSnapFlingBehavior(state, alignment = SnapAlignment(0.0, 0.0), maxCellsPerFling = 0)
            val remaining =
                withContext(SnapTestFrameClock(stepNanos = 16_000_000L)) {
                    val scope =
                        object : ScrollScope {
                            override fun scrollBy(pixels: Float): Float {
                                frameCalls++
                                if (frameCalls == 1) firstFrameScroll = pixels
                                currentScroll += pixels.toDouble()
                                publishSyntheticVerticalList(state, currentScroll, 100, 300, 60)
                                return pixels
                            }
                        }
                    with(snap) { scope.performFling(initialVelocity = 6_000f) }
                }
            assertEquals(0f, remaining, 1e-4f)
            assertTrue("First frame must deliver scroll without double-frame stall", firstFrameScroll > 0f)
            assertTrue("Unbounded fling must coast well past the initial 300px window", currentScroll > 800.0)
            val remainder = abs(currentScroll % 100.0)
            assertTrue("Landing must snap to 100px boundary, got $currentScroll", remainder < 1.5 || remainder > 98.5)
        }
    }

    @Test
    public fun snapFlingReturnsResidualVelocityOnAnimatedAndReducedMotionStall() {
        runBlocking {
            val state = ParchmentState()
            publishSyntheticVerticalList(state, scrollY = 0.0, itemHeight = 100, viewportHeight = 300, totalItems = 60)
            val wallScope =
                object : ScrollScope {
                    override fun scrollBy(pixels: Float): Float = 0f
                }
            val unboundedSnap =
                ParchmentSnapFlingBehavior(state, alignment = SnapAlignment(0.0, 0.0), maxCellsPerFling = 0)
            val stalledVelocity =
                withContext(SnapTestFrameClock(stepNanos = 16_000_000L)) {
                    with(unboundedSnap) { wallScope.performFling(initialVelocity = 4_000f) }
                }
            assertTrue("Boundary stall must return positive residual velocity", stalledVelocity > 100f)

            val reducedSnap =
                ParchmentSnapFlingBehavior(state, alignment = SnapAlignment(0.5, 0.5), maxCellsPerFling = 1)
            val zeroMotion =
                object : MotionDurationScale {
                    override val scaleFactor: Float = 0f
                }
            val reducedStall =
                withContext(zeroMotion) {
                    with(reducedSnap) { wallScope.performFling(initialVelocity = 2_000f) }
                }
            assertTrue("Reduced-motion boundary stall must return residual velocity", reducedStall > 0f)
        }
    }

    @Test
    public fun pagerScrollOffsetUsesPositiveSignAndSupportsCircularShortestPath() {
        val center = circularCenterSlot(5)
        val period = 5L * 300L
        val maxScroll = (circularTotalSlots(5) - 1L) * 300L
        assertEquals(
            (center + 2L) * 300L + 100L,
            CircularVirtualSpace.nearestCircularOffset(
                currentOffset = center * 300L,
                periodLength = period,
                targetInPeriod = 2L * 300L + 100L,
                maxScroll = maxScroll,
            ),
        )
    }

    @Test
    public fun pagerPublishMirrorsRtlOffsetsClampsFirstOffsetAndRestoresAnchor() {
        val state = ParchmentState()
        val provider = PatternItemProvider.collect { items(5, key = { it.toLong() + 10L }) {} }
        val config = PagerLayoutConfig(Orientation.Horizontal, false, 0, PaddingValues(0.dp), false)
        val viewport = PagerViewportSpec(400, 200, mainExtent = 400, pageMain = 300, pageCross = 200, stride = 300)
        val padding = ResolvedContentPadding(beforePx = 50, afterPx = 50, crossStartPx = 0, crossEndPx = 0)
        val frame = PagerMeasureFrame(provider, viewport, padding, currentOffset = 0L, effectiveCircular = false)
        val focusExtra =
            MeasuredPage(2, 12L, 400, 0, StubPlaceable(300, 200)).also { it.isFocusExtra = true }
        val pages =
            listOf(
                MeasuredPage(0, 10L, mainStart = 60, crossStart = 0, placeable = StubPlaceable(300, 200)),
                MeasuredPage(1, 11L, mainStart = 360, crossStart = 0, placeable = StubPlaceable(300, 200)),
                focusExtra,
            )
        PagerWindowCore.publishInfo(state, config, frame, pages, isRtl = true)

        val visible = state.layoutInfo.visibleItemsInfo
        assertEquals(2, visible.size)
        assertEquals(resolvePagerHorizontalX(60, 300, 400, isRtl = true), visible[0].offset.x)
        assertEquals(resolvePagerHorizontalX(360, 300, 400, isRtl = true), visible[1].offset.x)
        assertEquals("firstVisibleItemScrollOffset must clamp to >= 0", 0, state.firstVisibleItemScrollOffset)

        val rotateState = ParchmentState()
        val rotateProvider = PatternItemProvider.collect { items(6, key = { it.toLong() + 100L }) {} }
        rotateState.scrollEngine.updateBounds(5L * 600L)
        rotateState.applyMeasureResult(
            info = ParchmentLayoutInfo.Empty,
            firstIndex = 2,
            firstOffset = 0,
            nextAnchor = ParchmentAnchor(itemId = 103L, position = 3, edgeFromPadding = 0),
        )
        val restore = PagerRestoreRequest(6, 600L, effectiveCircular = false, circularInitialized = false, true)
        assertFalse(restorePagerScrollOffset(rotateState, rotateProvider, restore))
        assertEquals(1_800L, rotateState.scrollOffsetPixels)
    }

    @Test
    public fun pagerFocusPlacementRespectsLeadingTrailingRtlAndReverseLayout() {
        val leadingMain = resolvePagerFocusMainStart(isLeading = true, pageMainExtent = 300, viewportMainExtent = 400)
        val trailingMain = resolvePagerFocusMainStart(isLeading = false, pageMainExtent = 300, viewportMainExtent = 400)
        assertEquals(-300, leadingMain)
        assertEquals(400, trailingMain)

        val hSize = IntSize(300, 200)
        val hViewport = IntSize(400, 200)
        val ltr = 0
        val rtl = PagerWindowCore.AXIS_RTL
        assertEquals(IntOffset(-300, 0), resolvePagerPageOffset(leadingMain, 0, hSize, hViewport, ltr))
        assertEquals(IntOffset(400, 0), resolvePagerPageOffset(leadingMain, 0, hSize, hViewport, rtl))
        assertEquals(IntOffset(-300, 0), resolvePagerPageOffset(trailingMain, 0, hSize, hViewport, rtl))

        val vReversed = PagerWindowCore.AXIS_VERTICAL or PagerWindowCore.AXIS_REVERSE
        assertEquals(
            IntOffset(0, 200),
            resolvePagerPageOffset(leadingMain, 0, IntSize(400, 300), IntSize(400, 200), vReversed),
        )
    }

    @Test
    public fun carouselCacheReusesSurfaceRestoresAnchorAndMirrorsFocus() {
        val cache = CarouselEngineCache()
        val configA = CarouselLayoutConfig(ParchmentCarouselPreset.HERO, 180, 48, 8, isInspection = false)
        val first = cache.resolve(widthPx = 400, config = configA, itemCount = 8)
        assertSame(first, cache.resolve(widthPx = 400, config = configA, itemCount = 8))

        val resized = cache.resolve(widthPx = 600, config = configA, itemCount = 8)
        assertNotSame(first, resized)
        val multiConfig = CarouselLayoutConfig(ParchmentCarouselPreset.MULTI_BROWSE, 180, 48, 8, false)
        assertNotSame(resized, cache.resolve(widthPx = 600, config = multiConfig, itemCount = 8))

        val state = ParchmentState()
        val snapshot = buildIntervalSnapshot(8) { idx -> (idx + 100).toLong() }
        state.scrollEngine.updateBounds(resized.maxScroll())
        state.applyMeasureResult(
            info = ParchmentLayoutInfo.Empty,
            firstIndex = 3,
            firstOffset = 0,
            nextAnchor = ParchmentAnchor(itemId = 103L, position = 3, edgeFromPadding = 0),
        )
        restoreCarouselScrollOffset(state, snapshot, resized, reusable = false)
        assertEquals(resized.focalScroll(3), state.scrollOffsetPixels)

        assertEquals(-200, resolveOffscreenFocusX(true, itemWidth = 200, viewportWidth = 400, isRtl = false))
        assertEquals(400, resolveOffscreenFocusX(false, itemWidth = 200, viewportWidth = 400, isRtl = false))
        assertEquals(400, resolveOffscreenFocusX(true, itemWidth = 200, viewportWidth = 400, isRtl = true))
        assertEquals(-200, resolveOffscreenFocusX(false, itemWidth = 200, viewportWidth = 400, isRtl = true))
    }

    @Test
    public fun carouselFocalSnapReturnsResidualVelocityOnBoundaryStall() {
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val carouselState = ParchmentState()
                val provider =
                    mutableStateOf(
                        MaskedCarouselItemProvider(
                            PatternItemProvider.collect { items(6, key = { it.toLong() }) {} },
                            RectangleShape,
                        ),
                    )
                val controller = CarouselLayoutController(carouselState, provider, scope, graphicsContext = null)
                carouselState.scrollEngine.onRemeasurementAvailable(noopRemeasurement())
                carouselState.scrollEngine.updateBounds(1_000L)
                val info =
                    ParchmentLayoutInfo(
                        visibleItemsInfo = listOf(ParchmentItemInfo(0, 0L, IntOffset(0, 0), IntSize(300, 200))),
                        viewportStartOffset = 0L,
                        viewportEndOffset = 400L,
                        totalItemsCount = 6,
                        viewportSize = IntSize(400, 200),
                        axisConfig = ParchmentAxisConfig(Orientation.Horizontal),
                    )
                carouselState.applyMeasureResult(info, firstIndex = 0, firstOffset = 0, nextAnchor = null)
                val fling = CarouselFocalSnapFlingBehavior(carouselState, controller, densityDpi = 160f)
                val wallScope =
                    object : ScrollScope {
                        override fun scrollBy(pixels: Float): Float = 0f
                    }
                val residual = with(fling) { wallScope.performFling(initialVelocity = -1_800f) }
                assertEquals(-1_800f, residual, 1e-4f)
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    public fun parallaxBinarySearchMatchesLinearScanAcrossTenThousandScenes() {
        val sceneHeights = intArrayOf(80, 115, 150, 185, 220, 255, 290)
        val entries = List(10_000) { idx -> ParallaxSceneEntry(idx.toLong() + 1L, sceneHeights[idx % 7]) }
        val strip = ParallaxPlaneStrip(viewportPx = 600, gapPx = 12, scenes = entries)
        val viewportHeight = 600
        val probeOrigins =
            longArrayOf(
                -1_000L,
                -600L,
                -1L,
                0L,
                1L,
                strip.starts[1],
                strip.starts[500] - 3L,
                strip.starts[5_000],
                strip.starts[9_999],
                strip.totalHeight - 10L,
                strip.totalHeight,
                strip.totalHeight + 500L,
            )
        for (origin in probeOrigins) {
            for (subpixel in doubleArrayOf(-0.75, 0.0, 0.5)) {
                val expected = linearVisibleParallaxRange(strip, origin, subpixel, viewportHeight)
                val actual = findVisibleParallaxSceneRange(strip, origin, subpixel, viewportHeight)
                assertEquals("Mismatch at origin=$origin subpixel=$subpixel", expected, actual)
            }
        }
        val gappedStrip =
            ParallaxPlaneStrip(
                viewportPx = 100,
                gapPx = 500,
                scenes = listOf(ParallaxSceneEntry(1L, 100), ParallaxSceneEntry(2L, 100)),
            )
        assertEquals(IntRange.EMPTY, findVisibleParallaxSceneRange(gappedStrip, 200L, 0.0, viewportHeight = 100))
    }

    @Test
    public fun parallaxCachesReuseSurfacesAndRestoreAnchorOnPrepend() {
        val fgEntries = listOf(ParallaxSceneEntry(100L, 500), ParallaxSceneEntry(200L, 500))
        val bgEntries = listOf(ParallaxSceneEntry(10L, 400), ParallaxSceneEntry(20L, 400))
        val multiCache = MultiLayerParallaxCache()
        val viewport = IntSize(300, 400)
        val fg1 = multiCache.foregroundCache.resolve(viewport, gapPx = 0, entries = fgEntries)
        assertSame(fg1, multiCache.foregroundCache.resolve(viewport, gapPx = 0, entries = fgEntries))
        assertNotSame(fg1, multiCache.foregroundCache.resolve(IntSize(300, 800), gapPx = 0, entries = fgEntries))

        val bgLayer = PreparedParallaxLayer(layerId = 0, depthFactor = 0.5f, entries = bgEntries, gapPx = 0) {}
        val s1 = multiCache.resolveLayerSurface(0, fg1, viewport, bgLayer, ParallaxOptions.DEFAULT)
        assertSame(s1, multiCache.resolveLayerSurface(0, fg1, viewport, bgLayer, ParallaxOptions.DEFAULT))
        val smooth = ParallaxOptions.Builder().curve(ParallaxOptions.Curve.SMOOTHSTEP).build()
        assertNotSame(s1, multiCache.resolveLayerSurface(0, fg1, viewport, bgLayer, smooth))

        val state = ParchmentState()
        state.scrollEngine.updateBounds(fg1.maximumScroll)
        state.scrollEngine.setOffsetSilently(580L)
        publishParallaxForegroundState(
            state = state,
            fgStrip = fg1,
            fgInfos = listOf(ParchmentItemInfo(1, 200L, IntOffset(0, -80), IntSize(300, 500))),
            offset = 580L,
            viewport = StageViewport(IntSize(300, 400), IntSize(300, 400), ParchmentAxisConfig.Default, 0),
        )
        assertEquals(80, state.firstVisibleItemScrollOffset)
        assertEquals(ParchmentAnchor(200L, 1, -80), state.anchor)

        val prependedScenes =
            listOf(
                ParallaxSceneEntry(50L, 300),
                ParallaxSceneEntry(100L, 500),
                ParallaxSceneEntry(200L, 500),
            )
        val prepended = ParallaxPlaneStrip(viewportPx = 400, gapPx = 0, scenes = prependedScenes)
        state.scrollEngine.updateBounds(prepended.maximumScroll)
        restoreParallaxScrollOffset(state, prepended, geometryChanged = true)
        assertEquals(880L, state.scrollOffsetPixels)
    }

    @Test
    public fun semanticsHandlesHorizontalRtlScrollDirectionAndAxisRange() {
        val v = Orientation.Vertical
        val h = Orientation.Horizontal
        assertFalse(CircularVirtualSpace.isEffectiveReverseScrolling(v, reverseLayout = false, LayoutDirection.Ltr))
        assertFalse(CircularVirtualSpace.isEffectiveReverseScrolling(v, reverseLayout = false, LayoutDirection.Rtl))
        assertTrue(CircularVirtualSpace.isEffectiveReverseScrolling(v, reverseLayout = true, LayoutDirection.Ltr))
        assertTrue(CircularVirtualSpace.isEffectiveReverseScrolling(v, reverseLayout = true, LayoutDirection.Rtl))
        assertFalse(CircularVirtualSpace.isEffectiveReverseScrolling(h, reverseLayout = false, LayoutDirection.Ltr))
        assertTrue(CircularVirtualSpace.isEffectiveReverseScrolling(h, reverseLayout = false, LayoutDirection.Rtl))
        assertTrue(CircularVirtualSpace.isEffectiveReverseScrolling(h, reverseLayout = true, LayoutDirection.Ltr))
        assertFalse(CircularVirtualSpace.isEffectiveReverseScrolling(h, reverseLayout = true, LayoutDirection.Rtl))

        val state = ParchmentState()
        state.scrollEngine.onRemeasurementAvailable(noopRemeasurement())
        state.scrollEngine.updateBounds(1_000L)
        val surface = FakeSemanticsSurface(state, Orientation.Horizontal, false, isCircular = false, 0L)

        assertTrue(
            SemanticsCore.scrollSurfaceByDelta(surface, x = -120f, y = 0f, layoutDirection = LayoutDirection.Rtl),
        )
        assertEquals(120L, state.scrollOffsetPixels)
        runBlocking {
            val rtlOffset = Offset(-80f, 0f)
            val consumedRtl =
                SemanticsCore.scrollSurfaceByOffset(surface, rtlOffset, layoutDirection = LayoutDirection.Rtl)
            assertEquals(-80f, consumedRtl.x, 1e-4f)
            assertEquals(200L, state.scrollOffsetPixels)
            val ltrOffset = Offset(50f, 0f)
            val consumedLtr =
                SemanticsCore.scrollSurfaceByOffset(surface, ltrOffset, layoutDirection = LayoutDirection.Ltr)
            assertEquals(50f, consumedLtr.x, 1e-4f)
            assertEquals(250L, state.scrollOffsetPixels)
        }
        val ltrRange =
            SemanticsCore.createScrollAxisRange(surface, layoutDirection = LayoutDirection.Ltr, isCircular = false)
        assertFalse(ltrRange.reverseScrolling)
        assertEquals(250f, ltrRange.value(), 1e-4f)
        assertEquals(1_000f, ltrRange.maxValue(), 1e-4f)
        val rtlRange =
            SemanticsCore.createScrollAxisRange(surface, layoutDirection = LayoutDirection.Rtl, isCircular = false)
        assertTrue(rtlRange.reverseScrolling)
    }

    @Test
    public fun semanticsClampsCircularScrollAxisRangeToSingleCycle() {
        val period = 1_500L
        val circularState = ParchmentState()
        circularState.scrollEngine.onRemeasurementAvailable(noopRemeasurement())
        circularState.scrollEngine.updateBounds(CircularVirtualSpace.circularVirtualMaxScroll(period))
        circularState.scrollEngine.jumpTo(CircularVirtualSpace.circularCenterOffset(period) + 375L)

        val explicitSurface = FakeSemanticsSurface(circularState, Orientation.Horizontal, false, true, period)
        val circularRange = SemanticsCore.createScrollAxisRange(explicitSurface, layoutDirection = LayoutDirection.Rtl)
        assertTrue(circularRange.reverseScrolling)
        assertEquals(375f, circularRange.value(), 1e-4f)
        assertEquals(1_500f, circularRange.maxValue(), 1e-4f)

        val inferredSurface = FakeSemanticsSurface(circularState, Orientation.Vertical, false, true, 0L)
        val inferredRange = SemanticsCore.createScrollAxisRange(inferredSurface, isCircular = true)
        assertEquals(375f, inferredRange.value(), 1e-4f)
        assertEquals(1_500f, inferredRange.maxValue(), 1e-4f)
    }
}

private fun noopRemeasurement(): Remeasurement =
    object : Remeasurement {
        override fun forceRemeasure() = Unit
    }

private fun publishSyntheticVerticalList(
    state: ParchmentState,
    scrollY: Double,
    itemHeight: Int,
    viewportHeight: Int,
    totalItems: Int,
) {
    val offset = scrollY.toLong().coerceIn(0L, (totalItems - 3).toLong() * itemHeight.toLong())
    val first = (offset / itemHeight).toInt().coerceIn(0, totalItems - 1)
    val last = ((offset + viewportHeight) / itemHeight).toInt().coerceIn(first, totalItems - 1)
    val items =
        (first..last).map { idx ->
            ParchmentItemInfo(
                index = idx,
                key = idx.toLong(),
                offset = IntOffset(0, (idx.toLong() * itemHeight.toLong() - offset).toInt()),
                size = IntSize(200, itemHeight),
            )
        }
    val info =
        ParchmentLayoutInfo(
            visibleItemsInfo = items,
            viewportStartOffset = offset,
            viewportEndOffset = offset + viewportHeight,
            totalItemsCount = totalItems,
            viewportSize = IntSize(200, viewportHeight),
            axisConfig = ParchmentAxisConfig(orientation = Orientation.Vertical),
        )
    state.applyMeasureResult(info, first, 0, null)
}

private fun linearVisibleParallaxRange(
    strip: ParallaxPlaneStrip,
    origin: Long,
    subpixel: Double,
    viewportHeight: Int,
): IntRange {
    var first = -1
    var last = -1
    for (i in strip.entries.indices) {
        val top = strip.starts[i] - origin
        val extent = strip.entries[i].heightPx
        val visible = top + extent + subpixel > 0.0 && top + subpixel < viewportHeight
        if (visible) {
            if (first < 0) first = i
            last = i
        }
    }
    return if (first < 0) IntRange.EMPTY else first..last
}

private class SnapTestFrameClock(
    private val stepNanos: Long,
) : MonotonicFrameClock {
    private var nowNanos: Long = 0L

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        val current = nowNanos
        nowNanos += stepNanos
        return onFrame(current)
    }
}

private class StubPlaceable(
    width: Int,
    height: Int,
) : Placeable() {
    init {
        measuredSize = IntSize(width, height)
    }

    override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

    override fun placeAt(
        position: IntOffset,
        zIndex: Float,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) = Unit
}

private class FakeSemanticsSurface(
    override val scrollHostState: ParchmentState,
    override val orientation: Orientation,
    override val reverseLayout: Boolean,
    override val isCircular: Boolean,
    override val circularPeriod: Long,
) : ParchmentSemantics {
    override val lineCount: Int = 10
    override val breadthUnits: Int = 1
    override val viewportExtent: Int = 400
    override val scrollOffset: Long
        get() = scrollHostState.scrollOffsetPixels
    override val maxScrollOffset: Long
        get() = scrollHostState.scrollEngine.maximum

    override fun indexForKey(key: Any): Int = -1

    override fun scrollToIndex(position: Int): Boolean = false
}
