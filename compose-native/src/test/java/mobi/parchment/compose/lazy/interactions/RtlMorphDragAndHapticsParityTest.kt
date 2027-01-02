// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import android.view.View
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.layout.BeyondBoundsLayout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentCrossCollectionDragState
import mobi.parchment.compose.lazy.ParchmentDragHost
import mobi.parchment.compose.lazy.ParchmentHapticDetentConfig
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMorphContainer
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentPinchColumnTiers
import mobi.parchment.compose.lazy.ParchmentPinchZoomState
import mobi.parchment.compose.lazy.ParchmentSlotDecoration
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.focus.BeyondBoundsNavigator
import mobi.parchment.compose.lazy.internal.focus.ParchmentBeyondBoundsNode
import mobi.parchment.compose.lazy.internal.interactions.PinchZoomNode
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.PagerWindowCore
import mobi.parchment.compose.lazy.itemKey
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentHapticDetents
import mobi.parchment.compose.lazy.parchmentSlotDecoration
import mobi.parchment.compose.lazy.synthesizeLeadingAnchor
import mobi.parchment.compose.lazy.testing.FakeMeasurable
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.fakeLazyLayoutMeasureScope
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class RtlMorphDragAndHapticsParityTest {
    @Test
    public fun dragHostOverlayUsesAbsoluteTopLeftAndBeyondBoundsPreservesLogicalOrder() {
        val dragState = ParchmentCrossCollectionDragState()
        dragState.beginTransfer("src", itemKey = 1L, sourceIndex = 0)
        dragState.updatePointerPosition(Offset(60f, 50f))
        var overlayParentPos = Offset(-1f, -1f)
        withComposeNativeHost(
            width = 400,
            height = 200,
            content = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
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
                }
            },
        ) {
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
        withComposeNativeHost(
            width = 400,
            height = 200,
            content = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ParchmentMorphContainer(mode = morphMode.value, state = rtlState) { active ->
                        observedMode = currentMode
                        Box(Modifier.fillMaxSize().testTag("morph-$active"))
                    }
                }
            },
        ) { host ->
            assertEquals(ParchmentMorphMode.LIST, observedMode)
            morphMode.value = ParchmentMorphMode.GRID
            host.stepFrames(2)
            assertEquals(ParchmentMorphMode.GRID, observedMode)
            assertEquals(10L, rtlState.anchor?.itemId)
        }

        var capturedProgress = Float.NaN
        val decoration = ParchmentSlotDecoration { slotState -> capturedProgress = slotState.progress }
        withComposeNativeHost(
            width = 400,
            height = 200,
            content = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .parchmentSlotDecoration(rtlState, itemIndex = 0, itemKey = 10L, decoration),
                    )
                }
            },
        ) { host ->
            val bmp = createBitmap(400, 200)
            host.view.draw(android.graphics.Canvas(bmp))
            val expectedPose =
                requireNotNull(ParchmentMotionPose.compute(rtlState.layoutInfo, 0, reducedMotion = false, isRtl = true))
            assertEquals(expectedPose.normalizedProgress, capturedProgress, 1e-4f)
        }
    }

    @Test
    public fun gridControllerUpwardHealRespectsProgrammaticJumpGeneration() {
        val gridState = ParchmentState()
        val gridScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val gridProvider = mutableStateOf(PatternItemProvider.collect { items(30, key = { it.toLong() }) {} })
        val gridController = GridLayoutController(gridState, gridProvider, gridScope, null)
        gridState.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        gridState.attach(gridController, gridController)
        try {
            gridController.sync(
                GridLayoutConfig(1, 0, 0, 0, null, PaddingValues()),
                GridLayoutFlags(isInspection = true, animationsDisabled = true),
            )
            val mScope =
                fakeLazyLayoutMeasureScope(FakeMeasureScope(parentWidth = 400)) {
                    listOf(
                        FakeMeasurable(width = 120, height = 120) { constraints ->
                            val w = if (constraints.hasFixedWidth) constraints.maxWidth else 120
                            val h = if (constraints.hasFixedHeight) constraints.maxHeight else 120
                            FakePlaceable(w.coerceAtLeast(1), h.coerceAtLeast(1))
                        },
                    )
                }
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
        val zoomState = ParchmentPinchZoomState(ParchmentPinchColumnTiers(1, 2, 3, 4), initialColumns = 2)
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
        lateinit var compositionScope: CoroutineScope
        withComposeNativeHost(
            width = 300,
            height = 300,
            content = {
                compositionScope = rememberCoroutineScope()
                val baseView = LocalView.current
                val spyView = remember(baseView) { createHapticSpyView(baseView, feedbackCalls) }
                CompositionLocalProvider(LocalView provides spyView) {
                    Box(Modifier.fillMaxSize().parchmentHapticDetents(hapticState, hapticCfg))
                }
            },
        ) { host ->
            // Idle programmatic jump (isScrollInProgress == false): must NOT emit SNAP_TICK.
            hapticState.applyMeasureResult(pageInfo(1), firstIndex = 1, firstOffset = 0, nextAnchor = null)
            host.stepFrames(2)
            assertFalse(hapticState.isScrollInProgress)
            assertTrue("Expected zero SNAP_TICK feedback while idle, got $feedbackCalls", feedbackCalls.isEmpty())

            // Active scroll (isScrollInProgress == true): boundary crossing emits SNAP_TICK.
            val gate = CompletableDeferred<Unit>()
            val entered = CompletableDeferred<Unit>()
            val job =
                compositionScope.launch {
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
