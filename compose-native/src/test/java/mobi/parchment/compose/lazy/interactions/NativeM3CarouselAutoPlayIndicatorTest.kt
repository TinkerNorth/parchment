// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.unpackFloat1
import androidx.compose.ui.util.unpackFloat2
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mobi.parchment.compose.lazy.FLAG_DRAG_PAUSED
import mobi.parchment.compose.lazy.FLAG_LIFECYCLE_ACTIVE
import mobi.parchment.compose.lazy.IndicatorMath
import mobi.parchment.compose.lazy.ParchmentAutoPlayController
import mobi.parchment.compose.lazy.ParchmentAutoPlayLoopMode
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentCarouselItemInfo
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentIndicatorColors
import mobi.parchment.compose.lazy.ParchmentIndicatorDimensions
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.computeCarouselContentShiftPx
import mobi.parchment.compose.lazy.computeMaskClipFadeAlpha
import mobi.parchment.compose.lazy.computeNextAutoPlayStep
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.layout.CarouselEngineCache
import mobi.parchment.compose.lazy.internal.layout.CarouselItemInfoStore
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.nearestCarouselFocalDelta
import mobi.parchment.compose.lazy.internal.layout.resolveTapToFocusIndex
import mobi.parchment.compose.lazy.resolveActiveAutoPlayIndex
import mobi.parchment.compose.lazy.testing.FakeMonotonicFrameClock
import mobi.parchment.engine.CarouselEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

public class NativeM3CarouselAutoPlayIndicatorTest {
    @Test
    public fun carouselSurfaceHeroAndMultiBrowseMatchLegacyAndWrapCircularly() {
        val specHero = CarouselEngine.create(400, 8, 180, 48, ParchmentCarouselPreset.HERO.enginePreset, 6, false)
        assertEquals(1, specHero.largeCount())
        assertTrue(specHero.fullWidth() > 0)
        assertTrue(specHero.maxScroll() > 0L)
        assertFalse(specHero.isCircular())

        val specMulti =
            CarouselEngine.create(600, 8, 180, 48, ParchmentCarouselPreset.MULTI_BROWSE.enginePreset, 8, false)
        assertTrue(specMulti.largeCount() >= 2)

        val circularHero = CarouselEngine.create(400, 8, 180, 48, ParchmentCarouselPreset.HERO.enginePreset, 5, true)
        assertTrue(circularHero.isCircular())
        assertEquals(5L * circularHero.step().toLong(), circularHero.periodLength())
        val lastItemFocal = circularHero.centerScrollOffset() + 4L * circularHero.step().toLong()
        val firstSlot = circularHero.firstSlot(lastItemFocal)
        assertEquals(4, Math.floorMod(firstSlot, 5L).toInt())
        assertEquals(0, Math.floorMod(firstSlot + 1L, 5L).toInt())
        val packed0 = circularHero.slotBounds(firstSlot, lastItemFocal)
        val packed1 = circularHero.slotBounds(firstSlot + 1L, lastItemFocal)
        val width0 = CarouselEngine.unpackSlotEnd(packed0) - CarouselEngine.unpackSlotStart(packed0)
        assertEquals(circularHero.fullWidth(), width0)
        assertTrue(CarouselEngine.unpackSlotEnd(packed1) - CarouselEngine.unpackSlotStart(packed1) > 0)

        assertEquals(lastItemFocal + circularHero.step().toLong(), circularHero.nearestFocalScroll(0, lastItemFocal))
        val center = circularHero.centerScrollOffset()
        assertEquals(center - circularHero.step().toLong(), circularHero.nearestFocalScroll(4, center))
    }

    @Test
    public fun carouselSurfaceCenteredHeroProducesSymmetricLeadingAndTrailingPreviews() {
        val centered =
            CarouselEngine.create(400, 8, 180, 48, ParchmentCarouselPreset.CENTERED_HERO.enginePreset, 5, false)
        assertEquals(1, centered.largeCount())
        assertEquals(288, centered.fullWidth())
        assertEquals(296, centered.step())
        assertEquals(4L * 296L, centered.maxScroll())

        // Frame 0: hero anchored at leading edge + two trailing previews, zero dead space.
        assertEquals(0, centered.start(0, 0L))
        assertEquals(288, centered.end(0, 0L))
        assertEquals(296, centered.start(1, 0L))
        assertEquals(344, centered.end(1, 0L))
        assertEquals(352, centered.start(2, 0L))
        assertEquals(400, centered.end(2, 0L))

        // Interior frames 1..3: symmetric leading (48px) and trailing (48px) previews around centered hero (288px).
        for (focal in 1..3) {
            val scroll = centered.focalScroll(focal)
            val leadingWidth = centered.end(focal - 1, scroll) - centered.start(focal - 1, scroll)
            val heroStart = centered.start(focal, scroll)
            val heroEnd = centered.end(focal, scroll)
            val trailingWidth = centered.end(focal + 1, scroll) - centered.start(focal + 1, scroll)
            assertEquals(leadingWidth, trailingWidth)
            assertEquals(48, leadingWidth)
            assertEquals(288, heroEnd - heroStart)
            assertEquals(200, (heroStart + heroEnd) / 2)
            assertEquals(8, heroStart - centered.end(focal - 1, scroll))
            assertEquals(8, centered.start(focal + 1, scroll) - heroEnd)
        }

        // Mid-scroll subpixel gap remains constant and terminal frame aligns hero to trailing edge.
        val midScroll = centered.focalScroll(1) + centered.step() / 2L
        assertEquals(8, centered.start(2, midScroll) - centered.end(1, midScroll))
        val endScroll = centered.focalScroll(4)
        assertEquals(48, centered.end(2, endScroll) - centered.start(2, endScroll))
        assertEquals(48, centered.end(3, endScroll) - centered.start(3, endScroll))
        assertEquals(112, centered.start(4, endScroll))
        assertEquals(400, centered.end(4, endScroll))
    }

    @Test
    public fun carouselSurfaceCenteredHeroHandlesCircularAndSmallCounts() {
        val centeredPreset = ParchmentCarouselPreset.CENTERED_HERO.enginePreset
        val circularCentered = CarouselEngine.create(400, 8, 180, 48, centeredPreset, 3, true)
        assertTrue(circularCentered.isCircular())
        val centerScroll = circularCentered.centerScrollOffset()
        val centerSlot = centerScroll / circularCentered.step().toLong()
        val prevBounds = circularCentered.slotBounds(centerSlot - 1L, centerScroll)
        val heroBounds = circularCentered.slotBounds(centerSlot, centerScroll)
        val nextBounds = circularCentered.slotBounds(centerSlot + 1L, centerScroll)
        assertEquals(2, Math.floorMod(centerSlot - 1L, 3L).toInt())
        assertEquals(0, Math.floorMod(centerSlot, 3L).toInt())
        assertEquals(1, Math.floorMod(centerSlot + 1L, 3L).toInt())
        assertEquals(48, CarouselEngine.unpackSlotEnd(prevBounds) - CarouselEngine.unpackSlotStart(prevBounds))
        assertEquals(288, CarouselEngine.unpackSlotEnd(heroBounds) - CarouselEngine.unpackSlotStart(heroBounds))
        assertEquals(48, CarouselEngine.unpackSlotEnd(nextBounds) - CarouselEngine.unpackSlotStart(nextBounds))

        val empty = CarouselEngine.create(400, 8, 180, 48, centeredPreset, 0, false)
        assertEquals(0, empty.fullWidth())
        assertEquals(0L, empty.maxScroll())
        val single = CarouselEngine.create(400, 8, 180, 48, centeredPreset, 1, false)
        assertEquals(400, single.fullWidth())
        assertEquals(0L, single.maxScroll())
        val pair = CarouselEngine.create(400, 8, 180, 48, centeredPreset, 2, false)
        assertTrue(pair.fullWidth() > 300)
        assertEquals(pair.step().toLong(), pair.maxScroll())
    }

    @Test
    public fun carouselSurfaceUncontainedAndFullScreenSupportVerticalAndCircularModes() {
        val uncontainedPreset = ParchmentCarouselPreset.UNCONTAINED.enginePreset
        val fullScreenPreset = ParchmentCarouselPreset.FULL_SCREEN.enginePreset
        val uncontained = CarouselEngine.create(400, 8, 180, 48, uncontainedPreset, 5, false)
        assertEquals(180, uncontained.fullWidth())
        assertEquals(188, uncontained.step())
        assertEquals(2, uncontained.largeCount())
        assertEquals(5L * 180L + 4L * 8L - 400L, uncontained.maxScroll())
        assertEquals(0, uncontained.first(0L))
        assertEquals(3, uncontained.endExclusive(0L))
        assertEquals(180, uncontained.end(0, 0L) - uncontained.start(0, 0L))
        assertEquals(376, uncontained.start(2, 0L))
        assertEquals(556, uncontained.end(2, 0L))
        assertEquals(20.0, nearestCarouselFocalDelta(uncontained, uncontained.maxScroll() - 20L, 0.0, 0f), 1e-6)

        val circularUncontained = CarouselEngine.create(400, 8, 180, 48, uncontainedPreset, 6, true)
        assertTrue(circularUncontained.isCircular())
        assertEquals(6L * 188L, circularUncontained.periodLength())

        val verticalReels = CarouselEngine.create(800, 0, 180, 48, fullScreenPreset, 4, false)
        assertEquals(800, verticalReels.fullWidth())
        assertEquals(1, verticalReels.largeCount())
        assertEquals(2_400L, verticalReels.maxScroll())
        assertEquals(-400, verticalReels.start(0, 400L))
        assertEquals(400, verticalReels.end(0, 400L))
        assertEquals(400, verticalReels.start(1, 400L))
        assertEquals(1_200, verticalReels.end(1, 400L))

        val circularStories = CarouselEngine.create(800, 16, 180, 48, fullScreenPreset, 2, true)
        assertTrue(circularStories.isCircular())
        val snapDelta = nearestCarouselFocalDelta(circularStories, circularStories.centerScrollOffset(), 500.0, 400f)
        assertEquals(816.0, snapDelta, 1e-6)

        val cache = CarouselEngineCache()
        val finiteCfg =
            CarouselLayoutConfig(
                preset = ParchmentCarouselPreset.FULL_SCREEN,
                preferredWidthPx = 180,
                previewPx = 48,
                spacingPx = 0,
                isInspection = false,
            ).withOptions(ParchmentCarouselOptions(orientation = Orientation.Vertical, circular = false))
        val circularCfg =
            CarouselLayoutConfig(
                preset = ParchmentCarouselPreset.FULL_SCREEN,
                preferredWidthPx = 180,
                previewPx = 48,
                spacingPx = 0,
                isInspection = false,
            ).withOptions(ParchmentCarouselOptions(orientation = Orientation.Vertical, circular = true))
        val s1 = cache.resolve(800, finiteCfg, 4)
        assertSame(s1, cache.resolve(800, finiteCfg, 4))
        assertNotSame(s1, cache.resolve(800, circularCfg, 4))
    }

    @Test
    public fun parallaxFactorItemInfoAndMaskClipFadeContractsHold() {
        assertEquals(0, computeCarouselContentShiftPx(200, exposedExtentPx = 50, parallaxFactor = 0f))
        assertEquals(-75, computeCarouselContentShiftPx(200, exposedExtentPx = 50, parallaxFactor = 0.5f))
        assertEquals(-150, computeCarouselContentShiftPx(200, exposedExtentPx = 50, parallaxFactor = 1f))
        assertEquals(0, computeCarouselContentShiftPx(200, exposedExtentPx = 200, parallaxFactor = 1f))

        // Viewport-fixed reveal invariance at factor = 1f as card grows from trailing edge.
        val viewportOriginA = 350 + computeCarouselContentShiftPx(200, exposedExtentPx = 50, parallaxFactor = 1f)
        val viewportOriginB = 320 + computeCarouselContentShiftPx(200, exposedExtentPx = 80, parallaxFactor = 1f)
        assertEquals(viewportOriginA, viewportOriginB)

        val focalInfo = ParchmentCarouselItemInfo.fromExtents(exposedExtentPx = 300, fullExtentPx = 300)
        assertEquals(0f, focalInfo.maskFraction, 1e-6f)
        assertEquals(1f, focalInfo.focalFraction, 1e-6f)
        val halfInfo = ParchmentCarouselItemInfo.fromExtents(exposedExtentPx = 150, fullExtentPx = 300)
        assertEquals(0.5f, halfInfo.maskFraction, 1e-6f)
        assertEquals(0.5f, halfInfo.focalFraction, 1e-6f)
        assertEquals(halfInfo, ParchmentCarouselItemInfo(0.5f, 0.5f, 150, 300))
        val collapsedInfo = ParchmentCarouselItemInfo.fromExtents(exposedExtentPx = 0, fullExtentPx = 300)
        assertEquals(1f, collapsedInfo.maskFraction, 1e-6f)
        assertEquals(0f, collapsedInfo.focalFraction, 1e-6f)
        assertThrows(IllegalArgumentException::class.java) { ParchmentCarouselItemInfo(-0.1f, 1f, 0, 100) }
        assertThrows(IllegalArgumentException::class.java) { ParchmentCarouselOptions(itemMaskParallaxFactor = 1.5f) }

        val store = CarouselItemInfoStore()
        val holder = store.stateFor(42L)
        store.update(42L, exposedExtentPx = 120, fullExtentPx = 300)
        assertSame(holder, store.stateFor(42L))
        assertEquals(0.6f, holder.value.maskFraction, 1e-5f)
        assertEquals(0.4f, holder.value.focalFraction, 1e-5f)

        assertEquals(1f, computeMaskClipFadeAlpha(0f, minAlpha = 0f, startMaskFraction = 0.4f), 1e-6f)
        assertEquals(1f, computeMaskClipFadeAlpha(0.4f, minAlpha = 0f, startMaskFraction = 0.4f), 1e-6f)
        assertEquals(0.5f, computeMaskClipFadeAlpha(0.7f, minAlpha = 0f, startMaskFraction = 0.4f), 1e-5f)
        assertEquals(0f, computeMaskClipFadeAlpha(1f, minAlpha = 0f, startMaskFraction = 0.4f), 1e-6f)
        assertEquals(0.6f, computeMaskClipFadeAlpha(0.75f, minAlpha = 0.2f, startMaskFraction = 0.5f), 1e-5f)
        assertEquals(0.2f, computeMaskClipFadeAlpha(1f, minAlpha = 0.2f, startMaskFraction = 1f), 1e-6f)
    }

    @Test
    public fun tapToFocusResolvesCroppedPreviewCardsInHorizontalAndVerticalAxes() {
        val hInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 0L, IntOffset(0, 0), IntSize(288, 200)),
                        ParchmentItemInfo(1, 1L, IntOffset(296, 0), IntSize(48, 200)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 5,
                viewportSize = IntSize(400, 200),
                axisConfig = ParchmentAxisConfig(Orientation.Horizontal),
            )
        assertEquals(-1, resolveTapToFocusIndex(hInfo, Offset(140f, 100f), fullExtentPx = 288))
        assertEquals(-1, resolveTapToFocusIndex(hInfo, Offset(292f, 100f), fullExtentPx = 288))
        assertEquals(1, resolveTapToFocusIndex(hInfo, Offset(320f, 100f), fullExtentPx = 288))

        val vInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(2, 2L, IntOffset(0, 0), IntSize(200, 48)),
                        ParchmentItemInfo(3, 3L, IntOffset(0, 56), IntSize(200, 288)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 5,
                viewportSize = IntSize(200, 400),
                axisConfig = ParchmentAxisConfig(Orientation.Vertical),
            )
        assertEquals(2, resolveTapToFocusIndex(vInfo, Offset(100f, 24f), fullExtentPx = 288))
        assertEquals(-1, resolveTapToFocusIndex(vInfo, Offset(100f, 200f), fullExtentPx = 288))
    }

    @Test
    public fun autoPlayStepMachineHandlesWrapPingPongStopAndCenteredHeroActiveIndex() {
        val wrap0 = computeNextAutoPlayStep(0, itemCount = 3, ParchmentAutoPlayLoopMode.WRAP, direction = 1)
        assertEquals(1, wrap0.nextIndex)
        assertFalse(wrap0.reachedStop)
        val wrapEnd = computeNextAutoPlayStep(2, itemCount = 3, ParchmentAutoPlayLoopMode.WRAP, direction = 1)
        assertEquals(0, wrapEnd.nextIndex)
        assertFalse(wrapEnd.reachedStop)

        var idx = 0
        var dir = 1
        val trace = ArrayList<Int>()
        repeat(6) {
            val step = computeNextAutoPlayStep(idx, itemCount = 3, ParchmentAutoPlayLoopMode.PING_PONG, dir)
            idx = step.nextIndex
            dir = step.nextDirection
            trace.add(idx)
            assertFalse(step.reachedStop)
        }
        assertEquals(listOf(1, 2, 1, 0, 1, 2), trace)

        val stop1 = computeNextAutoPlayStep(1, itemCount = 3, ParchmentAutoPlayLoopMode.STOP, 1)
        assertEquals(2, stop1.nextIndex)
        assertFalse(stop1.reachedStop)
        val stopEnd = computeNextAutoPlayStep(2, itemCount = 3, ParchmentAutoPlayLoopMode.STOP, 1)
        assertEquals(2, stopEnd.nextIndex)
        assertTrue(stopEnd.reachedStop)

        val centeredState = ParchmentState()
        centeredState.applyMeasureResult(
            info =
                ParchmentLayoutInfo(
                    visibleItemsInfo =
                        listOf(
                            ParchmentItemInfo(0, 0L, IntOffset(0, 0), IntSize(48, 200)),
                            ParchmentItemInfo(1, 1L, IntOffset(56, 0), IntSize(288, 200)),
                            ParchmentItemInfo(2, 2L, IntOffset(352, 0), IntSize(48, 200)),
                        ),
                    viewportStartOffset = 296L,
                    viewportEndOffset = 696L,
                    totalItemsCount = 5,
                    viewportSize = IntSize(400, 200),
                    axisConfig = ParchmentAxisConfig(Orientation.Horizontal),
                ),
            firstIndex = 0,
            firstOffset = 0,
            nextAnchor = null,
        )
        assertEquals(1, resolveActiveAutoPlayIndex(centeredState))
    }

    @Test
    public fun autoPlayControllerRespectsPauseDragLifecycleReducedMotionAndTicksLoop() {
        runBlocking {
            val state = ParchmentState()
            val resolver = SyntheticPageResolver(state, itemCount = 3, pageExtent = 400)
            state.scrollEngine.onRemeasurementAvailable(resolver)
            state.scrollEngine.updateBounds(800L)
            state.attach(resolver, resolver)
            resolver.publishPage(0)

            val controller =
                ParchmentAutoPlayController(
                    state = state,
                    intervalMillis = 1_000L,
                    enabled = true,
                    loopMode = ParchmentAutoPlayLoopMode.STOP,
                    resumeDelayMillis = 200L,
                )
            assertFalse(controller.isPaused)
            controller.pause()
            assertTrue(controller.isPaused)
            controller.togglePaused()
            assertFalse(controller.isPaused)
            controller.setFlag(FLAG_DRAG_PAUSED, active = true, cancelJob = true, resetProgress = true)
            assertTrue(controller.isPaused)
            assertEquals(0f, controller.progress, 1e-6f)
            controller.setFlag(FLAG_DRAG_PAUSED, active = false, cancelJob = false)
            controller.syncConfig(1_000L, true, ParchmentAutoPlayLoopMode.STOP, 200L, reducedMotion = true)
            assertTrue(controller.isPaused)
            controller.syncConfig(1_000L, true, ParchmentAutoPlayLoopMode.STOP, 200L, reducedMotion = false)
            controller.setFlag(FLAG_LIFECYCLE_ACTIVE, active = false, cancelJob = true)
            assertTrue(controller.isPaused)
            controller.setFlag(FLAG_LIFECYCLE_ACTIVE, active = true, cancelJob = false)

            val clock = FakeMonotonicFrameClock(stepNanos = 250_000_000L)
            withContext(clock) { controller.runAutoPlayLoop() }
            assertEquals(2, resolveActiveAutoPlayIndex(state))
            assertTrue(controller.isPaused)
            assertEquals(1f, controller.progress, 1e-6f)

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + clock)
            try {
                controller.syncConfig(1_000L, true, ParchmentAutoPlayLoopMode.WRAP, 200L, reducedMotion = false)
                controller.bindScope(scope)
                controller.advanceNow()
                assertEquals(0f, controller.progress, 1e-6f)
                assertEquals(0, resolveActiveAutoPlayIndex(state))
            } finally {
                controller.bindScope(null)
                scope.cancel()
            }
        }
    }

    @Test
    public fun pageIndicatorWormAndExpandingPillInterpolateSmoothly() {
        val worm0 = IndicatorMath.computeWormSpan(basePage = 1, fraction = 0f, dotSizePx = 10f, spacingPx = 6f)
        assertEquals(16f, unpackFloat1(worm0), 1e-5f)
        assertEquals(26f, unpackFloat2(worm0), 1e-5f)
        val wormMid = IndicatorMath.computeWormSpan(basePage = 1, fraction = 0.5f, dotSizePx = 10f, spacingPx = 6f)
        assertEquals(16f, unpackFloat1(wormMid), 1e-5f)
        assertEquals(42f, unpackFloat2(wormMid), 1e-5f)
        val wormEnd = IndicatorMath.computeWormSpan(basePage = 1, fraction = 1f, dotSizePx = 10f, spacingPx = 6f)
        assertEquals(32f, unpackFloat1(wormEnd), 1e-5f)
        assertEquals(42f, unpackFloat2(wormEnd), 1e-5f)

        val expectedTotal = 24f + 4 * 8f
        for (rawPage in listOf(0f, 0.25f, 1.5f, 3.75f, 4f)) {
            val prog = IndicatorMath.normalizePageProgress(rawPage, pageCount = 5, circular = false)
            var sum = 0f
            for (i in 0 until 5) {
                sum += IndicatorMath.computeExpandingPillWidth(i, prog, circular = false, 8f, 24f)
            }
            assertEquals(expectedTotal, sum, 1e-4f)
        }
        val circularWrap = IndicatorMath.normalizePageProgress(4.4f, pageCount = 5, circular = true)
        assertEquals(8f + 16f * 0.6f, IndicatorMath.computeExpandingPillWidth(4, circularWrap, true, 8f, 24f), 1e-4f)
        assertEquals(8f + 16f * 0.4f, IndicatorMath.computeExpandingPillWidth(0, circularWrap, true, 8f, 24f), 1e-4f)
        assertEquals(8f, IndicatorMath.computeExpandingPillWidth(2, circularWrap, true, 8f, 24f), 1e-4f)

        val colors = ParchmentIndicatorColors(Color.White, Color.Gray)
        assertEquals(colors, ParchmentIndicatorColors(Color.White, Color.Gray))
        assertNotEquals(colors, ParchmentIndicatorColors.Default)
        val dims = ParchmentIndicatorDimensions(6.dp, 4.dp, 18.dp, 3.dp, maxVisibleDots = 5)
        assertEquals(dims, ParchmentIndicatorDimensions(6.dp, 4.dp, 18.dp, 3.dp, 5))
        assertThrows(IllegalArgumentException::class.java) { ParchmentIndicatorDimensions(maxVisibleDots = 3) }
        assertThrows(IllegalArgumentException::class.java) { ParchmentIndicatorDimensions(maxVisibleDots = 11) }
        assertThrows(IllegalArgumentException::class.java) {
            ParchmentIndicatorDimensions(dotSize = 10.dp, activeIndicatorWidth = 6.dp)
        }
    }

    @Test
    public fun pageIndicatorScrollingDotsAndSegmentedBarHandleHundredThousandItemsAndRtl() {
        val startProg = IndicatorMath.normalizePageProgress(0f, pageCount = 100_000, circular = false)
        val startWin = IndicatorMath.computeScrollingDotWindow(startProg, circular = false, maxVisibleDots = 7)
        assertFalse(startWin.hasMoreLeading)
        assertTrue(startWin.hasMoreTrailing)
        assertTrue((startWin.lastVirtualIndex - startWin.firstVirtualIndex + 1) <= 10)
        assertEquals(1f, IndicatorMath.computeScrollingDotScale(3f, startWin.halfWindow, hasMoreOnSide = false), 1e-5f)

        val midProg = IndicatorMath.normalizePageProgress(50_000.4f, pageCount = 100_000, circular = false)
        val midWin = IndicatorMath.computeScrollingDotWindow(midProg, circular = false, maxVisibleDots = 7)
        assertTrue(midWin.hasMoreLeading && midWin.hasMoreTrailing)
        assertTrue((midWin.lastVirtualIndex - midWin.firstVirtualIndex + 1) <= 10)
        assertEquals(1f, IndicatorMath.computeScrollingDotScale(0f, 3f, hasMoreOnSide = true), 1e-5f)
        assertEquals(1f, IndicatorMath.computeScrollingDotScale(1f, 3f, hasMoreOnSide = true), 1e-5f)
        val penultimateScale = IndicatorMath.computeScrollingDotScale(2f, 3f, hasMoreOnSide = true)
        val outerScale = IndicatorMath.computeScrollingDotScale(3f, 3f, hasMoreOnSide = true)
        assertTrue(penultimateScale in outerScale..1f)
        assertEquals(0.45f, outerScale, 1e-5f)
        assertEquals(0f, IndicatorMath.computeScrollingDotScale(4f, 3f, hasMoreOnSide = true), 1e-5f)

        val circularMid = IndicatorMath.normalizePageProgress(99_999.8f, pageCount = 100_000, circular = true)
        val circularWin = IndicatorMath.computeScrollingDotWindow(circularMid, circular = true, maxVisibleDots = 7)
        assertTrue(circularWin.hasMoreLeading && circularWin.hasMoreTrailing)
        assertTrue((circularWin.lastVirtualIndex - circularWin.firstVirtualIndex + 1) <= 10)

        assertEquals(1f, IndicatorMath.computeSegmentedBarFill(0, activeIndex = 2, autoPlayProgress = 0.35f), 1e-6f)
        assertEquals(1f, IndicatorMath.computeSegmentedBarFill(1, activeIndex = 2, autoPlayProgress = 0.35f), 1e-6f)
        assertEquals(0.35f, IndicatorMath.computeSegmentedBarFill(2, activeIndex = 2, autoPlayProgress = 0.35f), 1e-6f)
        assertEquals(0f, IndicatorMath.computeSegmentedBarFill(3, activeIndex = 2, autoPlayProgress = 0.35f), 1e-6f)
        assertEquals(0f, IndicatorMath.computeSegmentedBarFill(2, activeIndex = 2, autoPlayProgress = Float.NaN), 1e-6f)
        val nearWrap = IndicatorMath.normalizePageProgress(4.8f, 5, circular = true)
        assertEquals(0, IndicatorMath.resolveActiveSegmentIndex(nearWrap, circular = true))

        val peekingRtl =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 0L, IntOffset(127, 0), IntSize(300, 200)),
                        ParchmentItemInfo(1, 1L, IntOffset(-173, 0), IntSize(300, 200)),
                    ),
                viewportStartOffset = 75L,
                viewportEndOffset = 475L,
                totalItemsCount = 5,
                viewportSize = IntSize(400, 200),
                axisConfig = ParchmentAxisConfig(Orientation.Horizontal, beforeContentPadding = 48),
            )
        val rtlProg = IndicatorMath.resolveProgressFromLayoutInfo(peekingRtl, circular = false, LayoutDirection.Rtl)
        assertEquals(0.25f, rtlProg.exactPage, 1e-4f)
    }
}

private class SyntheticPageResolver(
    private val state: ParchmentState,
    override val itemCount: Int,
    private val pageExtent: Int,
) : ScrollTargetResolver,
    Remeasurement {
    override val viewportExtent: Int = pageExtent

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long = (index.coerceIn(0, itemCount - 1).toLong() * pageExtent.toLong() + edgeFromPadding.toLong())

    override fun forceRemeasure() {
        val page = (state.scrollOffsetPixels / pageExtent.toLong()).toInt().coerceIn(0, itemCount - 1)
        publishPage(page)
    }

    fun publishPage(page: Int) {
        val offset = page.toLong() * pageExtent.toLong()
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(
                            index = page,
                            key = page.toLong(),
                            offset = IntOffset(0, 0),
                            size = IntSize(pageExtent, pageExtent),
                        ),
                    ),
                viewportStartOffset = offset,
                viewportEndOffset = offset + pageExtent.toLong(),
                totalItemsCount = itemCount,
                viewportSize = IntSize(pageExtent, pageExtent),
                axisConfig = ParchmentAxisConfig(Orientation.Horizontal),
            )
        state.applyMeasureResult(info, firstIndex = page, firstOffset = 0, nextAnchor = null)
    }
}
