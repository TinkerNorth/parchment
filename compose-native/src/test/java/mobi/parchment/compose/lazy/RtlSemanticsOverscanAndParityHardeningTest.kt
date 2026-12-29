// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.BeyondBoundsLayout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RulerScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import mobi.parchment.compose.lazy.internal.focus.BeyondBoundsNavigator
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.compose.lazy.internal.focus.ParchmentBeyondBoundsNode
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutController
import mobi.parchment.compose.lazy.internal.layout.PagerWindowCore
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.internal.motion.ParallaxPlaneStrip
import mobi.parchment.compose.lazy.internal.motion.ParallaxSceneEntry
import mobi.parchment.compose.lazy.internal.motion.ParallaxStageResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class RtlSemanticsOverscanAndParityHardeningTest {
    @Test
    public fun pageIndicatorSemanticsUsesLocalLayoutDirectionInRtl() {
        val state = ParchmentState()
        // Horizontal RTL page 1 (second page) of 5: item 1 sits at x=100..400 (right-aligned in 400px viewport).
        val rtlInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(1, 1L, IntOffset(100, 0), IntSize(300, 200)),
                        ParchmentItemInfo(2, 2L, IntOffset(-200, 0), IntSize(300, 200)),
                    ),
                viewportStartOffset = 300L,
                viewportEndOffset = 700L,
                totalItemsCount = 5,
                viewportSize = IntSize(400, 200),
                axisConfig = ParchmentAxisConfig(Orientation.Horizontal, reverseLayout = false),
            )
        state.applyMeasureResult(rtlInfo, firstIndex = 1, firstOffset = 0, nextAnchor = null)

        withParityComposeHost(width = 400, height = 100, layoutDirection = LayoutDirection.Rtl, content = {
            ParchmentPageIndicator(
                state = state,
                modifier = Modifier.testTag("rtl-indicator"),
            )
        }) { host ->
            val node = findParitySemanticsByTag(host.view, "rtl-indicator")
            val desc = node.config[SemanticsProperties.ContentDescription].single()
            assertEquals("Page 2 of 5", desc)
        }
    }

    @Test
    public fun semanticsElementInvalidatesOnDynamicConfigChangesAndParallaxForegroundIsReactive() {
        val state = ParchmentState()
        val surface = MutableTestSemanticsSurface(state)
        val orientationState = mutableStateOf(Orientation.Vertical)
        val reverseState = mutableStateOf(false)

        withParityComposeHost(width = 300, height = 300, layoutDirection = LayoutDirection.Ltr, content = {
            surface.orientation = orientationState.value
            surface.reverseLayout = reverseState.value
            Box(with(FocusNav) { Modifier.fillMaxSize().testTag("sem-box").applySemantics(surface) })
        }) { host ->
            val before = findParitySemanticsByTag(host.view, "sem-box")
            assertTrue(before.config.contains(SemanticsProperties.VerticalScrollAxisRange))
            assertFalse(before.config.contains(SemanticsProperties.HorizontalScrollAxisRange))
            assertFalse(before.config[SemanticsProperties.VerticalScrollAxisRange].reverseScrolling)

            orientationState.value = Orientation.Horizontal
            reverseState.value = true
            host.stepFrames(2)
            val after = findParitySemanticsByTag(host.view, "sem-box")
            assertTrue(after.config.contains(SemanticsProperties.HorizontalScrollAxisRange))
            assertFalse(after.config.contains(SemanticsProperties.VerticalScrollAxisRange))
            assertTrue(after.config[SemanticsProperties.HorizontalScrollAxisRange].reverseScrolling)
        }

        // ParallaxStageResolver.foreground is snapshot-backed so rowCount updates reactively.
        val resolver = ParallaxStageResolver(ParchmentState())
        val observedReads = ArrayList<Any>()
        val snapshot = Snapshot.takeSnapshot(readObserver = { observedReads.add(it) })
        val observedRows =
            try {
                snapshot.enter { resolver.lineCount }
            } finally {
                snapshot.dispose()
            }
        assertEquals(0, observedRows)
        assertTrue("Expected snapshot read on ParallaxStageResolver.foreground", observedReads.isNotEmpty())

        val strip =
            ParallaxPlaneStrip(
                viewportPx = 400,
                gapPx = 0,
                scenes = listOf(ParallaxSceneEntry(1L, 300), ParallaxSceneEntry(2L, 300)),
            )
        resolver.update(strip, 400)
        assertEquals(2, resolver.lineCount)
    }

    @Test
    public fun segmentedSnapshotPrefersExplicitKeysAndAvoidsUnkeyedStickyFooterCollisionAtZero() {
        val tracker = StickyPinTracker()
        val provider =
            ListItemProvider.collect(tracker) {
                stickyHeader { _ -> }
                items(count = 5, key = { it.toLong() }) { _ -> }
                sectionFooter {}
            }
        assertEquals(7, provider.itemCount)
        // Must NOT throw "Duplicate stable key 0" and must resolve key 0L to explicit keyed item at index 1.
        assertEquals(1, provider.positionForStableId(0L))
        assertEquals(2, provider.positionForStableId(1L))
        assertEquals(5, provider.positionForStableId(4L))
        // Unkeyed footer at ordinal 6 resolves cleanly via ordinal fallback when no explicit key == 6L.
        assertEquals(6, provider.positionForStableId(6L))

        // Unkeyed footer at ordinal 2 coexisting with keyed item having id == 2L resolves to keyed item.
        val footerCollision =
            ListItemProvider.collect(tracker) {
                items(count = 2, key = { (it + 1).toLong() }) { _ -> }
                sectionFooter {}
            }
        assertEquals(1, footerCollision.positionForStableId(2L))
    }

    @Test
    public fun listCandidateOverscanExcludesPreViewportItemsFromFirstVisibleAndAnchor() {
        val listState = ParchmentState()
        listState.candidateOverscanPx = 200
        val listScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val stickyTracker = StickyPinTracker()
        val listProvider =
            mutableStateOf(
                ListItemProvider.collect(stickyTracker) { items(20, key = { it.toLong() }) {} },
            )
        val listController = ListLayoutController(listState, listProvider, stickyTracker, listScope, null)
        listState.scrollEngine.onRemeasurementAvailable(noopParityRemeasurement())
        listState.attach(listController, listController)
        try {
            val config =
                ListLayoutConfig(
                    orientation = Orientation.Vertical,
                    spacingPx = 0,
                    extentProvider = null,
                    followTailPx = 0,
                    contentPadding = PaddingValues(),
                    flags = ListLayoutFlags(reverseLayout = false),
                )
            listController.sync(config, clip = false, inspection = true, disableAnimations = true)
            val mScope = createParityMeasureScope(100)
            with(listController) { mScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            listState.scrollEngine.jumpTo(500L)
            with(listController) { mScope.measure(Constraints.fixed(300, 300)) }.placeChildren()

            assertTrue(
                "Overscan should still admit pre-viewport item 3 in visibleItemsInfo",
                listState.layoutInfo.visibleItemsInfo.any { it.index == 3 },
            )
            assertEquals(5, listState.firstVisibleItemIndex)
            assertEquals(0, listState.firstVisibleItemScrollOffset)
            assertEquals(5, listState.anchor?.position)
            assertEquals(0, listState.anchor?.edgeFromPadding)
        } finally {
            listController.dispose()
            listState.detach(listController)
            listScope.cancel()
        }
    }

    @Test
    public fun pagerCandidateOverscanExcludesPreViewportItemsFromFirstVisibleAndAnchor() {
        val pagerState = ParchmentState()
        pagerState.candidateOverscanPx = 400
        val pagerScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val pagerProvider = mutableStateOf(PatternItemProvider.collect { items(5, key = { it.toLong() + 10L }) {} })
        val pagerController = PagerLayoutController(pagerState, pagerProvider, pagerScope, null)
        pagerState.scrollEngine.onRemeasurementAvailable(noopParityRemeasurement())
        pagerState.attach(pagerController, pagerController)
        try {
            pagerController.sync(PagerLayoutConfig(Orientation.Horizontal, false, 0, PaddingValues(), false), true)
            val mScope = createParityMeasureScope(400)
            with(pagerController) { mScope.measure(Constraints.fixed(400, 300)) }.placeChildren()
            pagerState.scrollEngine.jumpTo(800L)
            with(pagerController) { mScope.measure(Constraints.fixed(400, 300)) }.placeChildren()

            assertEquals(listOf(1, 2, 3), pagerState.layoutInfo.visibleItemsInfo.map { it.index })
            assertEquals(2, pagerState.firstVisibleItemIndex)
            assertEquals(0, pagerState.firstVisibleItemScrollOffset)
            assertEquals(2, pagerState.anchor?.position)
        } finally {
            pagerController.dispose()
            pagerState.detach(pagerController)
            pagerScope.cancel()
        }
    }

    @Test
    public fun scrollOutcomeMirrorsContentPaddingUnderReverseLayoutAndHorizontalRtl() {
        val reversedState = ParchmentState()
        reversedState.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        // Physical content window for reverseLayout (before=80 bottom, after=20 top) is y=[20..320].
                        ParchmentItemInfo(0, 1L, IntOffset(0, 220), IntSize(300, 100)),
                        ParchmentItemInfo(1, 2L, IntOffset(0, 330), IntSize(300, 60)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 2,
                viewportSize = IntSize(300, 400),
                axisConfig = ParchmentAxisConfig(Orientation.Vertical, true, beforeContentPadding = 80, 20),
            ),
            firstIndex = 0,
            firstOffset = 0,
            nextAnchor = null,
        )
        assertTrue(reversedState.isItemCompletelyVisible(1L))
        assertFalse(reversedState.isItemVisibleInViewport(2L))

        val rtlState = createHorizontalRtlState()
        assertTrue(rtlState.isItemCompletelyVisible(10L))
        assertFalse(rtlState.isItemVisibleInViewport(20L))
    }

    @Test
    public fun dragHostOverlayUsesAbsoluteTopLeftAndBeyondBoundsPreservesLogicalOrder() {
        val dragState = ParchmentCrossCollectionDragState()
        dragState.beginTransfer("src", itemKey = 1L, sourceIndex = 0)
        dragState.updatePointerPosition(Offset(60f, 50f))
        var overlayParentPos = Offset(-1f, -1f)
        withParityComposeHost(width = 400, height = 200, layoutDirection = LayoutDirection.Rtl, content = {
            val sizeDp = with(LocalDensity.current) { 40.toDp() }
            ParchmentDragHost(
                dragState = dragState,
                modifier = Modifier.fillMaxSize(),
                dragOverlay = {
                    Box(Modifier.size(sizeDp).onGloballyPositioned { overlayParentPos = it.positionInParent() })
                },
            ) {
                Box(Modifier.fillMaxSize())
            }
        }) {
            assertEquals("Overlay base alignment must be physical TopLeft in RTL", 0f, overlayParentPos.x, 0.5f)
            assertEquals(0f, overlayParentPos.y, 0.5f)
        }

        val dummyNav =
            object : BeyondBoundsNavigator {
                override fun <T> searchBeyondBounds(
                    forward: Boolean,
                    focusedBounds: () -> Rect?,
                    block: () -> T?,
                ): T? = null
            }
        val revVertNode = ParchmentBeyondBoundsNode(dummyNav, Orientation.Vertical, reverseLayout = true)
        assertEquals(true, revVertNode.resolveForward(BeyondBoundsLayout.LayoutDirection.After, LayoutDirection.Ltr))
        assertEquals(false, revVertNode.resolveForward(BeyondBoundsLayout.LayoutDirection.Before, LayoutDirection.Ltr))
        assertEquals(false, revVertNode.resolveForward(BeyondBoundsLayout.LayoutDirection.Below, LayoutDirection.Ltr))
        assertEquals(true, revVertNode.resolveForward(BeyondBoundsLayout.LayoutDirection.Above, LayoutDirection.Ltr))

        val rtlHorizNode = ParchmentBeyondBoundsNode(dummyNav, Orientation.Horizontal, reverseLayout = false)
        assertEquals(true, rtlHorizNode.resolveForward(BeyondBoundsLayout.LayoutDirection.After, LayoutDirection.Rtl))
        assertEquals(false, rtlHorizNode.resolveForward(BeyondBoundsLayout.LayoutDirection.Before, LayoutDirection.Rtl))
        assertEquals(false, rtlHorizNode.resolveForward(BeyondBoundsLayout.LayoutDirection.Right, LayoutDirection.Rtl))
        assertEquals(true, rtlHorizNode.resolveForward(BeyondBoundsLayout.LayoutDirection.Left, LayoutDirection.Rtl))
    }

    @Test
    public fun morphContainerAndSlotDecorationHonorHorizontalRtlLayoutDirection() {
        val rtlState = createHorizontalRtlState()
        val rtlAnchor = synthesizeLeadingAnchor(rtlState.layoutInfo, LayoutDirection.Rtl)
        assertNotNull(rtlAnchor)
        assertEquals(10L, rtlAnchor!!.itemId)
        assertEquals(0, rtlAnchor.edgeFromPadding)

        val morphMode = mutableStateOf(ParchmentMorphMode.LIST)
        var observedMode: ParchmentMorphMode? = null
        withParityComposeHost(width = 400, height = 200, layoutDirection = LayoutDirection.Rtl, content = {
            ParchmentMorphContainer(mode = morphMode.value, state = rtlState) { active ->
                observedMode = currentMode
                Box(Modifier.fillMaxSize().testTag("morph-$active"))
            }
        }) { host ->
            assertEquals(ParchmentMorphMode.LIST, observedMode)
            morphMode.value = ParchmentMorphMode.GRID
            host.stepFrames(2)
            assertEquals(ParchmentMorphMode.GRID, observedMode)
            assertEquals(10L, rtlState.anchor?.itemId)
        }

        var capturedSlot: ParchmentSlotDecorationState? = null
        val decoration = ParchmentSlotDecoration { slotState -> capturedSlot = slotState }
        withParityComposeHost(width = 400, height = 200, layoutDirection = LayoutDirection.Rtl, content = {
            Box(Modifier.fillMaxSize().parchmentSlotDecoration(rtlState, itemIndex = 0, itemKey = 10L, decoration))
        }) { host ->
            val bmp = android.graphics.Bitmap.createBitmap(400, 200, android.graphics.Bitmap.Config.ARGB_8888)
            host.view.draw(android.graphics.Canvas(bmp))
            val expectedPose =
                requireNotNull(ParchmentMotionPose.compute(rtlState.layoutInfo, 0, reducedMotion = false, isRtl = true))
            val actualSlot = requireNotNull(capturedSlot)
            assertEquals(expectedPose.normalizedProgress, actualSlot.progress, 1e-4f)
        }
    }

    @Test
    public fun gridControllerUpwardHealRespectsProgrammaticJumpGeneration() {
        val gridState = ParchmentState()
        val gridScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val gridProvider = mutableStateOf(PatternItemProvider.collect { items(30, key = { it.toLong() }) {} })
        val gridController = GridLayoutController(gridState, gridProvider, gridScope, null)
        gridState.scrollEngine.onRemeasurementAvailable(noopParityRemeasurement())
        gridState.attach(gridController, gridController)
        try {
            gridController.sync(
                GridLayoutConfig(1, 0, 0, 0, null, PaddingValues()),
                GridLayoutFlags(isInspection = true, animationsDisabled = true),
            )
            val mScope = createParityMeasureScope(120)
            with(gridController) { mScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            gridState.scrollEngine.jumpTo(600L)
            with(gridController) { mScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            // Simulate programmatic jump upward (negative lastConsumedPixels + programmaticJumpGeneration++).
            gridState.scrollEngine.consume(-20f)
            gridState.programmaticJumpGeneration++
            val beforeOffset = gridState.scrollOffsetPixels
            with(gridController) { mScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            assertEquals(beforeOffset, gridState.scrollOffsetPixels)
        } finally {
            gridController.dispose()
            gridState.detach(gridController)
            gridScope.cancel()
        }
    }

    @Test
    public fun pinchZoomRebasesSpanOnPointerCountChangeAndCircularMathSaturatesSafely() {
        val zoomHostState = ParchmentState()
        val zoomState = ParchmentPinchZoomState(intArrayOf(1, 2, 3, 4), initialColumns = 2)
        val pinchNode = PinchZoomNode(zoomHostState, zoomState, enabled = true, onTierChanged = null)
        val bounds = IntSize(400, 400)
        pinchNode.onPointerEvent(
            PointerEvent(listOf(testPointer(1L, Offset(150f, 200f), true), testPointer(2L, Offset(250f, 200f), true))),
            PointerEventPass.Initial,
            bounds,
        )
        assertEquals(1f, zoomState.visualScale, 1e-4f)
        pinchNode.onPointerEvent(
            PointerEvent(
                listOf(
                    testPointer(1L, Offset(150f, 200f), true),
                    testPointer(2L, Offset(250f, 200f), true),
                    testPointer(3L, Offset(390f, 390f), true),
                ),
            ),
            PointerEventPass.Initial,
            bounds,
        )
        assertEquals(1f, zoomState.visualScale, 1e-4f)
        assertEquals(2, zoomState.columnCount)
        pinchNode.onPointerEvent(
            PointerEvent(
                listOf(
                    testPointer(1L, Offset(150f, 200f), true),
                    testPointer(2L, Offset(250f, 200f), true),
                    testPointer(3L, Offset(390f, 390f), false),
                ),
            ),
            PointerEventPass.Initial,
            bounds,
        )
        assertEquals(1f, zoomState.visualScale, 1e-4f)
        assertEquals(2, zoomState.columnCount)

        val hugePeriod = Long.MAX_VALUE / 4L
        val maxScroll = CircularVirtualSpace.circularVirtualMaxScroll(hugePeriod)
        assertTrue("Expected positive non-overflow maxScroll, got $maxScroll", maxScroll > 0L)
        assertEquals(hugePeriod * 4L, maxScroll)
        assertEquals(hugePeriod * 2L, CircularVirtualSpace.circularCenterOffset(hugePeriod))
        val nearest = CircularVirtualSpace.nearestCircularOffset(maxScroll - 10L, hugePeriod, 0L, maxScroll)
        assertTrue("Expected nearestCircularOffset within [0..maxScroll]", nearest in 0L..maxScroll)

        val surface = ListExtentSurface(itemCount = 50, spacingPx = 0, provider = null, vertical = true)
        assertEquals(49, surface.firstIndexAt(Long.MAX_VALUE))

        val hugePrefixProvider =
            object : ParchmentItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    vertical: Boolean,
                ): Int = 100

                override fun getItemExtentPrefix(
                    count: Int,
                    vertical: Boolean,
                ): Long = count.toLong() * 100L
            }
        val prefixSurface =
            ListExtentSurface(itemCount = 20, spacingPx = 0, provider = hugePrefixProvider, vertical = true)
        assertEquals(19, prefixSurface.firstIndexAt(Long.MAX_VALUE))
    }

    @Test
    public fun pagerAxisExtentCoercesUnboundedFallbackToMinExtent() {
        assertEquals(
            500,
            PagerWindowCore.resolveAxisExtent(
                bounded = false,
                maxExtent = Constraints.Infinity,
                previewFallback = 360,
                isInspection = false,
                minExtent = 500,
            ),
        )
        assertEquals(
            500,
            PagerWindowCore.resolveAxisExtent(
                bounded = false,
                maxExtent = Constraints.Infinity,
                previewFallback = 360,
                isInspection = true,
                minExtent = 500,
            ),
        )
    }

    @Test
    public fun hapticsDetentsSkipsIdleProgrammaticJumpAndFiresDuringActiveScroll() {
        val hapticState = ParchmentState()
        val hapticCfg =
            ParchmentHapticDetentConfig(enabled = true, minIntervalMillis = 0L, maxVelocityPxPerSec = 100_000f)
        hapticState.applyMeasureResult(pageInfo(0), firstIndex = 0, firstOffset = 0, nextAnchor = null)
        val feedbackCalls = ArrayList<Int>()
        withParityComposeHost(width = 300, height = 300, layoutDirection = LayoutDirection.Ltr, content = {
            val baseView = LocalView.current
            val spyView =
                androidx.compose.runtime.remember(baseView) {
                    createHapticSpyView(baseView, feedbackCalls)
                }
            CompositionLocalProvider(LocalView provides spyView) {
                Box(Modifier.fillMaxSize().parchmentHapticDetents(hapticState, hapticCfg))
            }
        }) { host ->
            // Idle programmatic jump (isScrollInProgress == false): must NOT emit SNAP_TICK.
            hapticState.applyMeasureResult(pageInfo(1), firstIndex = 1, firstOffset = 0, nextAnchor = null)
            host.stepFrames(2)
            assertFalse(hapticState.isScrollInProgress)
            assertTrue("Expected zero SNAP_TICK feedback while idle, got $feedbackCalls", feedbackCalls.isEmpty())

            // Active scroll (isScrollInProgress == true): boundary crossing emits SNAP_TICK.
            val gate = CompletableDeferred<Unit>()
            val entered = CompletableDeferred<Unit>()
            val job =
                host.scope.launch {
                    hapticState.scroll {
                        entered.complete(Unit)
                        gate.await()
                    }
                }
            host.stepFrames(2)
            assertTrue(entered.isCompleted)
            assertTrue(hapticState.isScrollInProgress)
            hapticState.applyMeasureResult(pageInfo(2), firstIndex = 2, firstOffset = 0, nextAnchor = null)
            host.stepFrames(2)
            assertTrue("Expected SNAP_TICK feedback during active scroll", feedbackCalls.isNotEmpty())
            gate.complete(Unit)
            host.stepFrames(2)
            job.cancel()
            assertFalse(hapticState.isScrollInProgress)
            assertNull(hapticState.anchor)
        }
    }

    private fun createHorizontalRtlState(): ParchmentState =
        ParchmentState().apply {
            scrollEngine.layoutDirection = LayoutDirection.Rtl
            applyMeasureResult(
                ParchmentLayoutInfo(
                    visibleItemsInfo =
                        listOf(
                            // Horizontal RTL (before=80 right, after=20 left) physical content window is x=[20..320].
                            ParchmentItemInfo(0, 10L, IntOffset(220, 0), IntSize(100, 200)),
                            ParchmentItemInfo(1, 20L, IntOffset(330, 0), IntSize(60, 200)),
                        ),
                    viewportStartOffset = 0L,
                    viewportEndOffset = 400L,
                    totalItemsCount = 2,
                    viewportSize = IntSize(400, 200),
                    axisConfig = ParchmentAxisConfig(Orientation.Horizontal, false, beforeContentPadding = 80, 20),
                ),
                firstIndex = 0,
                firstOffset = 0,
                nextAnchor = null,
            )
        }
}

private fun createHapticSpyView(
    baseView: View,
    feedbackCalls: MutableList<Int>,
): View =
    object : View(baseView.context) {
        override fun performHapticFeedback(feedbackConstant: Int): Boolean {
            feedbackCalls.add(feedbackConstant)
            return true
        }

        override fun performHapticFeedback(
            feedbackConstant: Int,
            flags: Int,
        ): Boolean {
            feedbackCalls.add(feedbackConstant)
            return true
        }
    }.apply { isHapticFeedbackEnabled = true }

private fun pageInfo(index: Int): ParchmentLayoutInfo =
    ParchmentLayoutInfo(
        visibleItemsInfo = listOf(ParchmentItemInfo(index, index.toLong(), IntOffset(0, 0), IntSize(300, 300))),
        viewportStartOffset = index.toLong() * 300L,
        viewportEndOffset = (index + 1).toLong() * 300L,
        totalItemsCount = 10,
        viewportSize = IntSize(300, 300),
        axisConfig = ParchmentAxisConfig(Orientation.Vertical),
    )

private fun testPointer(
    id: Long,
    position: Offset,
    pressed: Boolean,
): PointerInputChange =
    PointerInputChange(
        id = PointerId(id),
        uptimeMillis = 100L,
        position = position,
        pressed = pressed,
        pressure = if (pressed) 1f else 0f,
        previousUptimeMillis = 84L,
        previousPosition = position,
        previousPressed = pressed,
        isInitiallyConsumed = false,
    )

private class MutableTestSemanticsSurface(
    override val scrollHostState: ParchmentState,
) : ParchmentSemantics {
    override var orientation: Orientation = Orientation.Vertical
    override var reverseLayout: Boolean = false
    override val lineCount: Int = 10
    override val breadthUnits: Int = 1
    override val viewportExtent: Int = 300
    override val scrollOffset: Long = 0L
    override val maxScrollOffset: Long = 1_000L

    override fun indexForKey(key: Any): Int = -1

    override fun scrollToIndex(position: Int): Boolean = false
}

private class ParityLifecycleOwner :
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

private class ParityComposeHost(
    val view: ComposeView,
    val scope: CoroutineScope,
    private val width: Int,
    private val height: Int,
    private val frameClock: BroadcastFrameClock,
) {
    private var frameTimeNanos: Long = 0L

    fun stepFrames(count: Int) {
        repeat(count) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
            frameTimeNanos += 16_000_000L
            frameClock.sendFrame(frameTimeNanos)
            shadowOf(Looper.getMainLooper()).idle()
            view.forceLayout()
            view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, width, height)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}

private class ParityMainDispatcher : CoroutineDispatcher() {
    private val handler = Handler(Looper.getMainLooper())

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        handler.post(block)
    }
}

private fun withParityComposeHost(
    width: Int,
    height: Int,
    layoutDirection: LayoutDirection,
    content: @Composable () -> Unit,
    block: (ParityComposeHost) -> Unit,
) {
    val activityController = Robolectric.buildActivity(Activity::class.java).setup()
    val activity = activityController.get()
    val composeView = ComposeView(activity)
    val owner = ParityLifecycleOwner()
    val frameClock = BroadcastFrameClock()
    val durationScale =
        object : MotionDurationScale {
            override val scaleFactor: Float = 1f
        }
    val hostContext = ParityMainDispatcher() + frameClock + durationScale
    val recomposer = Recomposer(hostContext)
    val scope = CoroutineScope(SupervisorJob() + hostContext)
    val recomposeJob = scope.launch { recomposer.runRecomposeAndApplyChanges() }
    try {
        val decor = activity.window.decorView
        decor.setViewTreeLifecycleOwner(owner)
        decor.setViewTreeSavedStateRegistryOwner(owner)
        composeView.setParentCompositionContext(recomposer)
        activity.setContentView(composeView, ViewGroup.LayoutParams(width, height))
        composeView.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                content()
            }
        }
        val host = ParityComposeHost(composeView, scope, width, height, frameClock)
        host.stepFrames(2)
        block(host)
    } finally {
        composeView.disposeComposition()
        recomposer.cancel()
        recomposeJob.cancel()
        scope.cancel()
        owner.destroy()
        activityController.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}

private fun findParitySemanticsByTag(
    view: View,
    tag: String,
): SemanticsNode {
    val root = findParityRootForTest(view).semanticsOwner.unmergedRootSemanticsNode
    return findParityTagRecursive(root, tag) ?: error("Semantics node with tag '$tag' not found")
}

private fun findParityRootForTest(view: View): RootForTest {
    if (view is RootForTest) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            val found = runCatching { findParityRootForTest(view.getChildAt(i)) }.getOrNull()
            if (found != null) return found
        }
    }
    error("No RootForTest found")
}

private fun findParityTagRecursive(
    node: SemanticsNode,
    tag: String,
): SemanticsNode? {
    var found: SemanticsNode? =
        if (node.config.contains(SemanticsProperties.TestTag) && node.config[SemanticsProperties.TestTag] == tag) {
            node
        } else {
            null
        }
    for (child in node.children) {
        if (found != null) break
        found = findParityTagRecursive(child, tag)
    }
    return found
}

private fun noopParityRemeasurement(): Remeasurement =
    object : Remeasurement {
        override fun forceRemeasure() = Unit
    }

private fun createParityMeasureScope(itemExtent: Int): LazyLayoutMeasureScope {
    val delegate = ParityTestMeasureScope()
    return Proxy.newProxyInstance(
        LazyLayoutMeasureScope::class.java.classLoader,
        arrayOf(LazyLayoutMeasureScope::class.java),
    ) { _, method, args ->
        val safeArgs = args ?: emptyArray()
        if (method.name == "compose" && safeArgs.size == 1 && safeArgs[0] is Int) {
            listOf(ParityFixedMeasurable(itemExtent))
        } else {
            delegate.javaClass.getMethod(method.name, *method.parameterTypes).invoke(delegate, *safeArgs)
        }
    } as LazyLayoutMeasureScope
}

private class ParityTestPlacementScope : Placeable.PlacementScope() {
    override val parentWidth: Int = 400
    override val parentLayoutDirection: LayoutDirection = LayoutDirection.Ltr
}

private class ParityTestMeasureScope : MeasureScope {
    override val density: Float = 1f
    override val fontScale: Float = 1f
    override val layoutDirection: LayoutDirection = LayoutDirection.Ltr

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
                ParityTestPlacementScope().placementBlock()
            }
        }
}

private class ParityFixedMeasurable(
    private val extentPx: Int,
) : Measurable {
    override val parentData: Any? = null

    override fun measure(constraints: Constraints): Placeable =
        object : Placeable() {
            init {
                val w = if (constraints.hasFixedWidth) constraints.maxWidth else extentPx
                val h = if (constraints.hasFixedHeight) constraints.maxHeight else extentPx
                measuredSize = IntSize(w.coerceAtLeast(1), h.coerceAtLeast(1))
            }

            override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

            override fun placeAt(
                position: IntOffset,
                zIndex: Float,
                layerBlock: (GraphicsLayerScope.() -> Unit)?,
            ) = Unit
        }

    override fun minIntrinsicWidth(height: Int): Int = extentPx

    override fun maxIntrinsicWidth(height: Int): Int = extentPx

    override fun minIntrinsicHeight(width: Int): Int = extentPx

    override fun maxIntrinsicHeight(width: Int): Int = extentPx
}
