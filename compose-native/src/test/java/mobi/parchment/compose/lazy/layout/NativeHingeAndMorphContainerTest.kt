// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import android.graphics.Rect
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.MorphTransitionState
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentHingePaneSplit
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentMorphScope
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.MaskedCarouselItemProvider
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.internal.motion.ParallaxSceneEntry
import mobi.parchment.compose.lazy.internal.motion.ParallaxStageResolver
import mobi.parchment.compose.lazy.internal.motion.StageForeground
import mobi.parchment.compose.lazy.internal.motion.StageLayoutParams
import mobi.parchment.compose.lazy.internal.motion.StageRenderers
import mobi.parchment.compose.lazy.internal.motion.StageSlotKey
import mobi.parchment.compose.lazy.internal.motion.TwoPlaneParallaxCache
import mobi.parchment.compose.lazy.internal.motion.measureParallaxStage
import mobi.parchment.compose.lazy.internal.motion.resolveTabletopStageSplit
import mobi.parchment.compose.lazy.isItemCompletelyVisible
import mobi.parchment.compose.lazy.isItemVisibleInViewport
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.preserveMorphAnchorOnModeSwitch
import mobi.parchment.compose.lazy.restoreMorphSubpixelOffset
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.createFakeLazyMeasureScope
import mobi.parchment.compose.lazy.testing.createFakeSubcomposeScope
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import mobi.parchment.widget.foldable.FoldHingeBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeHingeAndMorphContainerTest {
    @Test
    public fun hingeBoundsComputesBookPaneSplitsAndPassthroughForFlatAndCrease() {
        val none = ParchmentHingeBounds.None
        assertTrue(none.isEmpty)
        assertEquals(0, none.widthPx)
        assertEquals(0, none.heightPx)
        assertEquals(SnapAlignment.CENTER, none.preferredSnapAlignment(1000, 1200))

        val noneSplit = none.computeBookPaneSplit(hostWidthPx = 1000, totalLanes = 4, spacingPx = 12)
        assertFalse(noneSplit.isSplit)
        assertEquals(4, noneSplit.leftLaneCount)
        assertEquals(0, noneSplit.rightLaneCount)
        assertEquals(1000, noneSplit.leftPaneWidthPx)

        val symmetric = ParchmentHingeBounds(480, 0, 520, 1200, isVerticalHinge = true, isSeparating = true)
        assertFalse(symmetric.isEmpty)
        assertEquals(40, symmetric.widthPx)
        assertEquals(1200, symmetric.heightPx)
        val bookSplit = symmetric.computeBookPaneSplit(hostWidthPx = 1000, totalLanes = 4, spacingPx = 10)
        assertTrue(bookSplit.isSplit)
        assertEquals(2, bookSplit.leftLaneCount)
        assertEquals(2, bookSplit.rightLaneCount)
        assertEquals(480, bookSplit.leftPaneWidthPx)
        assertEquals(520, bookSplit.rightPaneStartPx)
        assertEquals(480, bookSplit.rightPaneWidthPx)

        val crease = ParchmentHingeBounds(500, 0, 500, 1200, isVerticalHinge = true, isSeparating = true)
        assertFalse(crease.isEmpty)
        assertEquals(
            ParchmentHingePaneSplit(1, 1, 500, 500, 500, isSplit = true),
            crease.computeBookPaneSplit(1000, 2, 8),
        )
    }

    @Test
    public fun hingeBoundsHandlesAsymmetricBookNonSeparatingAndTabletopSnapAlignment() {
        val asymmetric = ParchmentHingeBounds(320, 0, 360, 1200, isVerticalHinge = true, isSeparating = true)
        val asymSplit = asymmetric.computeBookPaneSplit(hostWidthPx = 1000, totalLanes = 3, spacingPx = 0)
        assertTrue(asymSplit.isSplit)
        assertEquals(1, asymSplit.leftLaneCount)
        assertEquals(2, asymSplit.rightLaneCount)

        val nonSeparating = ParchmentHingeBounds(480, 0, 520, 1200, isVerticalHinge = true, isSeparating = false)
        assertFalse(nonSeparating.computeBookPaneSplit(1000, 4, 10).isSplit)
        assertFalse(asymmetric.computeBookPaneSplit(1000, 1, 10).isSplit)

        val tabletop = ParchmentHingeBounds(0, 480, 1200, 520, isVerticalHinge = false, isSeparating = true)
        assertFalse(tabletop.isEmpty)
        assertFalse(tabletop.computeBookPaneSplit(1200, 4, 10).isSplit)
        val tabletopSnap = tabletop.preferredSnapAlignment(1200, 1000)
        assertNotEquals(SnapAlignment.CENTER, tabletopSnap)
        assertEquals(
            SnapAlignment.forHinge(FoldHingeBounds(Rect(0, 480, 1200, 520), false, true), 1200, 1000),
            tabletopSnap,
        )
    }

    @Test
    public fun gridLayoutControllerAvoidsVerticalHingeInBookPostureForLtrAndRtl() {
        val hinge = ParchmentHingeBounds(480, 0, 520, 800, isVerticalHinge = true, isSeparating = true)
        verifyBookHingeGridPlacement(hinge, LayoutDirection.Ltr)
        verifyBookHingeGridPlacement(hinge, LayoutDirection.Rtl)
    }

    @Test
    public fun parallaxStageSplitsUpperHeroAndLowerInteractivePaneInTabletopPosture() {
        val tabletop = ParchmentHingeBounds(0, 480, 1000, 520, isVerticalHinge = false, isSeparating = true)
        val split = resolveTabletopStageSplit(tabletop, stageHeightPx = 1000)
        assertNotNull(split)
        assertEquals(480, split!!.upperPaneHeightPx)
        assertEquals(520, split.lowerPaneTopPx)
        assertEquals(480, split.lowerPaneHeightPx)
        assertNull(resolveTabletopStageSplit(ParchmentHingeBounds.None, stageHeightPx = 1000))

        val state = ParchmentState()
        val resolver = ParallaxStageResolver(state)
        val cache = TwoPlaneParallaxCache()
        state.attach(resolver, resolver)
        val fgEntries = listOf(ParallaxSceneEntry(1L, 300), ParallaxSceneEntry(2L, 300), ParallaxSceneEntry(3L, 300))
        val bgEntries = listOf(ParallaxSceneEntry(10L, 600), ParallaxSceneEntry(20L, 600), ParallaxSceneEntry(30L, 600))
        val renderers = StageRenderers(reducedMotion = false, backgroundContent = {}, foregroundContent = {})
        val placedPositions = ArrayList<Pair<Int, Int>>()
        val subcomposeScope = createFakeSubcomposeScope(placedPositions)

        val tabletopParams = buildStageParams(fgEntries, bgEntries, tabletop)
        with(subcomposeScope) {
            measureParallaxStage(Constraints.fixed(1000, 1000), tabletopParams, resolver, cache, renderers)
        }.placeChildren()
        val bgClip0 = cache.paneClips[StageSlotKey(decorative = true, sceneId = 10L)]
        val bgClip1 = cache.paneClips[StageSlotKey(decorative = true, sceneId = 20L)]
        assertNotNull(bgClip0)
        assertNotNull(bgClip1)
        // Background hero layers stay strictly clipped inside the upper pane [0..480] above hinge.topPx.
        assertEquals(480f, bgClip0!!.bottomPx, 0.0001f)
        assertTrue(bgClip1!!.bottomPx < 480f)
        val tabletopFirst = state.layoutInfo.visibleItemsInfo.first()
        assertEquals(520, tabletopFirst.offset.y)
        assertTrue(state.isItemCompletelyVisible(1L))
        assertTrue(state.isItemVisibleInViewport(2L))
        assertEquals(480, state.layoutInfo.viewportSize.height)

        state.scrollEngine.setOffsetSilently(100L)
        with(subcomposeScope) {
            measureParallaxStage(Constraints.fixed(1000, 1000), tabletopParams, resolver, cache, renderers)
        }.placeChildren()
        val fgClip = cache.paneClips[StageSlotKey(decorative = false, sceneId = 1L)]
        assertNotNull(fgClip)
        assertEquals(100f, fgClip!!.topPx, 0.0001f)
        assertEquals(300f, fgClip.bottomPx, 0.0001f)

        state.scrollEngine.setOffsetSilently(0L)
        val flatParams = buildStageParams(fgEntries, bgEntries, ParchmentHingeBounds.None)
        with(subcomposeScope) {
            measureParallaxStage(Constraints.fixed(1000, 1000), flatParams, resolver, cache, renderers)
        }.placeChildren()
        val flatFirst = state.layoutInfo.visibleItemsInfo.first()
        assertEquals(0, flatFirst.offset.y)
        assertEquals(1000, state.layoutInfo.viewportSize.height)
        state.detach(resolver)
    }

    @Test
    public fun morphContainerPreservesLeadingAnchorKeySubpixelAndScopeStateAcrossAllFiveModes() {
        val transitionState = MorphTransitionState(ParchmentMorphMode.LIST)
        val lookahead = createStubLookaheadScope()
        val animatedScope = ParchmentMorphScope(lookahead, isReducedMotion = false, transitionState)
        val reducedScope = ParchmentMorphScope(lookahead, isReducedMotion = true, transitionState)
        assertEquals(ParchmentMorphMode.LIST, animatedScope.currentMode)
        assertFalse(animatedScope.isTransitioning)

        val state = ParchmentState()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        val ctx =
            MorphTestContext(
                state = state,
                transitionState = transitionState,
                ids = (1000L until 1040L).toList(),
                scope = scope,
                measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { 100 },
            )
        try {
            measureInitialListState(ctx)
            assertEquals(ParchmentAnchor(1012L, 12, -20), state.anchor)
            assertEquals(0.35, state.scrollEngine.fraction, 0.001)

            val toGrid = preserveMorphAnchorOnModeSwitch(state, transitionState, ParchmentMorphMode.GRID, false)
            assertEquals(ParchmentMorphMode.GRID, animatedScope.currentMode)
            assertTrue(animatedScope.isTransitioning)
            assertFalse(reducedScope.isTransitioning)
            assertEquals(1012L, toGrid.anchor?.itemId)
            assertNull(state.pendingTarget)

            verifyMorphTargetGrid(ctx, toGrid.subpixelFraction, expectedKey = 1012L)
            verifyMorphTargetSpatial(ctx, ParchmentMorphMode.MASONRY)
            verifyMorphTargetSpatial(ctx, ParchmentMorphMode.JUSTIFIED)
            verifyMorphTargetCarousel(ctx)
        } finally {
            scope.cancel()
        }
    }

    @Test
    public fun morphAnchorSynthesizesKeyFromVisibleItemsWhenAnchorMissing() {
        val syntheticState = ParchmentState()
        val syntheticInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(7, 777L, IntOffset(0, -14), IntSize(300, 100))),
                viewportStartOffset = 714L,
                viewportEndOffset = 1_314L,
                totalItemsCount = 20,
                viewportSize = IntSize(300, 600),
                axisConfig = ParchmentAxisConfig(Orientation.Vertical, beforeContentPadding = 10),
            )
        syntheticState.applyMeasureResult(syntheticInfo, 7, 24, nextAnchor = null)
        val transition = MorphTransitionState(ParchmentMorphMode.LIST)
        val synthesized =
            preserveMorphAnchorOnModeSwitch(syntheticState, transition, ParchmentMorphMode.GRID, reducedMotion = true)
        assertEquals(ParchmentAnchor(777L, 7, -24), synthesized.anchor)
        assertEquals(ParchmentAnchor(777L, 7, -24), syntheticState.anchor)
        assertFalse(transition.isTransitioning)
    }

    private fun verifyBookHingeGridPlacement(
        hinge: ParchmentHingeBounds,
        direction: LayoutDirection,
    ) {
        val fullSpanLookup = GridSpanSizeLookup { position, lanes -> if (position == 0) lanes else 1 }
        val state = ParchmentState()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val remeasurement = FakeRemeasurement()
        try {
            val providerState =
                mutableStateOf(
                    PatternItemProvider.collect {
                        items((0L until 13L).toList(), key = { it }) { _ -> }
                    },
                )
            val controller = GridLayoutController(state, providerState, scope, graphicsContext = null)
            state.scrollEngine.onRemeasurementAvailable(remeasurement)
            state.attach(controller, controller)

            val padding = PaddingValues(horizontal = 20.dp)
            val flags = GridLayoutFlags(isInspection = true, animationsDisabled = true)
            controller.sync(GridLayoutConfig(4, 0, 10, 8, fullSpanLookup, padding).withHingeBounds(hinge), flags)
            val measureScope = createFakeLazyMeasureScope(direction) { 100 }
            with(controller) { measureScope.measure(Constraints.fixed(1000, 600)) }.placeChildren()

            assertBookGridTilesAvoidHinge(state.layoutInfo.visibleItemsInfo, hinge, direction)

            val beforeVersion = controller.layoutConfigVersion
            val flatConfig =
                GridLayoutConfig(4, 0, 10, 8, fullSpanLookup, padding).withHingeBounds(ParchmentHingeBounds.None)
            controller.sync(flatConfig, flags)
            assertEquals(beforeVersion + 1, controller.layoutConfigVersion)
            assertEquals(0, remeasurement.remeasureCount)
            with(controller) { measureScope.measure(Constraints.fixed(1000, 600)) }.placeChildren()
            val flatVisible = state.layoutInfo.visibleItemsInfo
            val flatCardWidths = flatVisible.filter { it.index > 0 }.map { it.size.width }
            assertTrue(flatCardWidths.all { it > 220 })

            controller.dispose()
            state.detach(controller)
        } finally {
            scope.cancel()
        }
    }

    private fun assertBookGridTilesAvoidHinge(
        visible: List<ParchmentItemInfo>,
        hinge: ParchmentHingeBounds,
        direction: LayoutDirection,
    ) {
        assertTrue(visible.size >= 9)
        val header = visible.first { it.index == 0 }
        assertEquals(20, header.offset.x)
        assertEquals(960, header.size.width)

        var leftCount = 0
        var rightCount = 0
        for (card in visible.filter { it.index > 0 }) {
            val left = card.offset.x
            val right = card.offset.x + card.size.width
            val inLeftPane = right <= hinge.leftPx && left >= 20
            val inRightPane = left >= hinge.rightPx && right <= 980
            assertTrue(
                "Card ${card.index} [$left..$right] overlapped hinge [${hinge.leftPx}..${hinge.rightPx}] in $direction",
                inLeftPane || inRightPane,
            )
            if (inLeftPane) leftCount++ else rightCount++
        }
        assertTrue(leftCount > 0 && rightCount > 0)
    }

    private fun buildStageParams(
        fgEntries: List<ParallaxSceneEntry>,
        bgEntries: List<ParallaxSceneEntry>,
        hinge: ParchmentHingeBounds,
    ): StageLayoutParams =
        StageLayoutParams(
            foreground = StageForeground(fgEntries, 0, PaddingValues(0.dp)),
            bgEntries = bgEntries,
            bgGapPx = 0,
            options = ParallaxOptions.DEFAULT,
            isInspection = true,
        ).withHingeBounds(hinge)

    private fun measureInitialListState(ctx: MorphTestContext) {
        val tracker = StickyPinTracker()
        val provider = mutableStateOf(ListItemProvider.collect(tracker) { items(ctx.ids, key = { it }) { _ -> } })
        val controller = ListLayoutController(ctx.state, provider, tracker, ctx.scope, graphicsContext = null)
        ctx.state.attach(controller, controller)
        val extentProvider =
            object : ParchmentItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    vertical: Boolean,
                ): Int = 100
            }
        controller.sync(
            ListLayoutConfig(Orientation.Vertical, 0, extentProvider, 0, PaddingValues(), ListLayoutFlags(false)),
            clip = false,
            inspection = true,
            disableAnimations = true,
        )
        ctx.state.scrollEngine.updateBounds(3_400L)
        ctx.state.scrollEngine.setOffsetSilently(1_220L)
        assertEquals(0.35f, ctx.state.dispatchRawDelta(0.35f), 0.001f)
        with(controller) { ctx.measureScope.measure(Constraints.fixed(300, 600)) }.placeChildren()
        controller.dispose()
        ctx.state.detach(controller)
    }

    private fun verifyMorphTargetGrid(
        ctx: MorphTestContext,
        subpixelFraction: Double,
        expectedKey: Long,
    ) {
        val provider = mutableStateOf(PatternItemProvider.collect { items(ctx.ids, key = { it }) { _ -> } })
        val controller = GridLayoutController(ctx.state, provider, ctx.scope, graphicsContext = null)
        ctx.state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        ctx.state.attach(controller, controller)
        controller.sync(
            GridLayoutConfig(2, 0, 0, 0, null, PaddingValues()),
            GridLayoutFlags(isInspection = true, animationsDisabled = true),
        )
        with(controller) { ctx.measureScope.measure(Constraints.fixed(300, 600)) }.placeChildren()
        restoreMorphSubpixelOffset(ctx.state, subpixelFraction)
        val gridVisible = ctx.state.layoutInfo.visibleItemsInfo
        assertTrue(gridVisible.any { it.key == expectedKey })
        assertEquals(subpixelFraction, ctx.state.scrollEngine.fraction, 0.001)
        controller.dispose()
        ctx.state.detach(controller)
    }

    private fun verifyMorphTargetSpatial(
        ctx: MorphTestContext,
        targetMode: ParchmentMorphMode,
    ) {
        val previousKey = ctx.state.anchor!!.itemId
        val snapshot = preserveMorphAnchorOnModeSwitch(ctx.state, ctx.transitionState, targetMode, false)
        assertEquals(targetMode, ctx.transitionState.currentMode)
        val provider = mutableStateOf(PatternItemProvider.collect { items(ctx.ids, key = { it }) { _ -> } })
        val controller = SpatialGridController(ctx.state, provider, ctx.scope, graphicsContext = null)
        ctx.state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        ctx.state.attach(controller, controller)
        val config =
            if (targetMode == ParchmentMorphMode.MASONRY) {
                SpatialGridConfig(true, ItemAspectRatios { 1f }, 2, 0, 0, 0)
            } else {
                SpatialGridConfig(false, ItemAspectRatios { 1f }, 0, 120, 0, 0)
            }
        controller.sync(
            config,
            SpatialGridFlags(PaddingValues(), false, false, isInspection = true, animationsDisabled = true),
        )
        with(controller) { ctx.measureScope.measure(Constraints.fixed(300, 600)) }.placeChildren()
        restoreMorphSubpixelOffset(ctx.state, snapshot.subpixelFraction)
        val visibleItems = ctx.state.layoutInfo.visibleItemsInfo
        assertTrue(visibleItems.any { it.key == previousKey })
        assertEquals(snapshot.subpixelFraction, ctx.state.scrollEngine.fraction, 0.001)
        controller.dispose()
        ctx.state.detach(controller)
    }

    private fun verifyMorphTargetCarousel(ctx: MorphTestContext) {
        val previousKey = ctx.state.anchor!!.itemId
        val snapshot =
            preserveMorphAnchorOnModeSwitch(ctx.state, ctx.transitionState, ParchmentMorphMode.CAROUSEL, false)
        assertEquals(ParchmentMorphMode.CAROUSEL, ctx.transitionState.currentMode)
        val delegate = PatternItemProvider.collect { items(ctx.ids, key = { it }) { _ -> } }
        val provider = mutableStateOf(MaskedCarouselItemProvider(delegate, RectangleShape))
        val controller = CarouselLayoutController(ctx.state, provider, ctx.scope, graphicsContext = null)
        ctx.state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        ctx.state.attach(controller, controller)
        controller.sync(
            CarouselLayoutConfig(
                preset = ParchmentCarouselPreset.HERO,
                preferredWidthPx = 220,
                previewPx = 40,
                spacingPx = 8,
                isInspection = true,
                animationsDisabled = true,
            ),
        )
        with(controller) { ctx.measureScope.measure(Constraints.fixed(300, 220)) }.placeChildren()
        restoreMorphSubpixelOffset(ctx.state, snapshot.subpixelFraction)
        val visibleItems = ctx.state.layoutInfo.visibleItemsInfo
        assertTrue(visibleItems.any { it.key == previousKey })
        assertEquals(snapshot.subpixelFraction, ctx.state.scrollEngine.fraction, 0.001)
        controller.dispose()
        ctx.state.detach(controller)
    }
}

private class MorphTestContext(
    val state: ParchmentState,
    val transitionState: MorphTransitionState,
    val ids: List<Long>,
    val scope: CoroutineScope,
    val measureScope: LazyLayoutMeasureScope,
)

private fun createStubLookaheadScope(): LookaheadScope =
    Proxy.newProxyInstance(
        LookaheadScope::class.java.classLoader,
        arrayOf(LookaheadScope::class.java),
    ) { _, _, _ -> null } as LookaheadScope
