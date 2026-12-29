// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private const val MOTION_STAGE_SIZE = 360
private const val PAGER_HEIGHT = 200
private const val MOTION_ITEM_HEIGHT = 120
private const val HALF_STAGE_WIDTH = 180f
private const val MOTION_SETTLE_TIMEOUT_MS = 5_000L

@RunWith(AndroidJUnit4::class)
class NativeMotionAndMorphTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun circularPagerDepthBackdropCoverFlowAndMorphContainerRenderAndSwitchModes() {
        val pagerState = ParchmentState()
        val morphState = ParchmentState()
        val modeState = mutableStateOf(ParchmentMorphMode.LIST)
        val backState = ParchmentBackReturnState()

        withMotionRecomposer(
            motionScale = SwitchableMotionScale(1f),
            widthPx = 320,
            heightPx = 480,
            content = {
                StageTenShowcase(
                    pagerState = pagerState,
                    morphState = morphState,
                    mode = modeState.value,
                    backState = backState,
                )
            },
        ) { host ->
            awaitFrames(3)
            runOnMain {
                val root = findRootForTest(host).semanticsOwner.unmergedRootSemanticsNode
                val pagerNode = findNodeByTag(root, "pager")
                val collection = pagerNode.config[SemanticsProperties.CollectionInfo]
                assertEquals(5, collection.columnCount)
                assertEquals(5, pagerState.layoutInfo.totalItemsCount)
                assertTrue(pagerState.layoutInfo.visibleItemsInfo.isNotEmpty())
                val listVisible = morphState.layoutInfo.visibleItemsInfo
                assertTrue("Initial LIST mode must render visible items", listVisible.isNotEmpty())
                assertEquals(
                    "Initial LIST mode must lay out a single column",
                    1,
                    listVisible.map { it.offset.x }.distinct().size,
                )

                modeState.value = ParchmentMorphMode.GRID
                Snapshot.sendApplyNotifications()
            }
            awaitFrames(3)
            runOnMain {
                val gridVisible = morphState.layoutInfo.visibleItemsInfo
                assertTrue("GRID mode must render visible items after recomposition", gridVisible.isNotEmpty())
                val distinctColumns = gridVisible.map { it.offset.x }.distinct()
                assertEquals(
                    "GRID mode must lay out 2 distinct columns, got x=$distinctColumns",
                    2,
                    distinctColumns.size,
                )
            }
        }
    }

    @Test
    fun stageTenSurfacesRenderSafelyInPreviewInspectionMode() {
        activity.scenario.onActivity { screen ->
            val view = ComposeView(screen)
            view.setContent {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    val pagerState = rememberParchmentState()
                    val morphState = rememberParchmentState()
                    val backState = rememberParchmentBackReturnState()
                    StageTenShowcase(
                        pagerState = pagerState,
                        morphState = morphState,
                        mode = ParchmentMorphMode.LIST,
                        backState = backState,
                    )
                }
            }
            screen.setContentView(view, ViewGroup.LayoutParams(320, 480))
            view.measure(
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            assertTrue(view.measuredWidth > 0)
            assertTrue(view.measuredHeight > 0)
        }
    }

    @Test
    fun rtlLazyParchmentPagerMirrorsLayoutBoundsAndRespondsToSwipe() {
        val ltrState = ParchmentState()
        verifyPagerDirectionBoundsAndSwipe(LayoutDirection.Ltr, ltrState)

        val rtlState = ParchmentState()
        verifyPagerDirectionBoundsAndSwipe(LayoutDirection.Rtl, rtlState)
    }

    @Test
    fun scrolledCoverFlow3DImageParallaxAndDepthBackdropApplyRealTransforms() {
        val listState = ParchmentState()
        val motionScale = SwitchableMotionScale(1f)
        val trackers = MotionTransformTrackers()
        withMotionRecomposer(
            motionScale = motionScale,
            widthPx = MOTION_STAGE_SIZE,
            heightPx = MOTION_STAGE_SIZE,
            content = { ScrolledMotionHarness(listState, trackers) },
        ) { host ->
            awaitFrames(3)
            dispatchTouchSwipe(host, Offset(180f, 320f), Offset(180f, 60f), steps = 5, stepMs = 12L)
            awaitCondition("Scrolled motion list settles past 120px") {
                !listState.isScrollInProgress && listState.scrollOffsetPixels >= 120L
            }
            awaitFrames(3)

            verifyFullMotionTransforms(listState, trackers)

            runOnMain { motionScale.setScale(0f) }
            awaitFrames(4)
            verifyReducedMotionTransformReset(listState, trackers)
        }
    }

    private fun verifyPagerDirectionBoundsAndSwipe(
        direction: LayoutDirection,
        pagerState: ParchmentState,
    ) {
        val isRtl = direction == LayoutDirection.Rtl
        withMotionRecomposer(
            motionScale = SwitchableMotionScale(1f),
            widthPx = MOTION_STAGE_SIZE,
            heightPx = PAGER_HEIGHT,
            content = {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    LazyParchmentPager(
                        modifier = Modifier.fillMaxSize(),
                        state = pagerState,
                        overscrollEffect = null,
                    ) {
                        items(5, key = { it.toLong() + 1L }) { Box(Modifier.fillMaxSize()) }
                    }
                }
            },
        ) { host ->
            awaitFrames(3)
            runOnMain { assertTrue(pagerState.dispatchRawDelta(100f) > 0f) }
            awaitFrames(2)
            val visible = pagerState.layoutInfo.visibleItemsInfo
            val page0 = visible.first { it.index == 0 }
            val page1 = visible.first { it.index == 1 }
            if (isRtl) {
                assertTrue(
                    "RTL page 1 enters from left of page 0: ${page1.offset.x} < ${page0.offset.x}",
                    page1.offset.x < page0.offset.x,
                )
            } else {
                assertTrue(
                    "LTR page 0 sits left of page 1: ${page0.offset.x} < ${page1.offset.x}",
                    page0.offset.x < page1.offset.x,
                )
            }

            runOnMain { runBlocking { pagerState.scrollToItem(0) } }
            awaitFrames(2)
            assertEquals(0, pagerState.firstVisibleItemIndex)

            val forwardStart = if (isRtl) Offset(50f, 100f) else Offset(310f, 100f)
            val forwardEnd = if (isRtl) Offset(310f, 100f) else Offset(50f, 100f)
            dispatchTouchSwipe(host, forwardStart, forwardEnd, steps = 5, stepMs = 12L)
            awaitCondition("$direction pager forward swipe settles on page 1") {
                !pagerState.isScrollInProgress && pagerState.firstVisibleItemIndex == 1
            }

            dispatchTouchSwipe(host, forwardEnd, forwardStart, steps = 5, stepMs = 12L)
            awaitCondition("$direction pager reverse swipe settles on page 0") {
                !pagerState.isScrollInProgress && pagerState.firstVisibleItemIndex == 0
            }
        }
    }

    private fun verifyFullMotionTransforms(
        listState: ParchmentState,
        trackers: MotionTransformTrackers,
    ) {
        runOnMain {
            val scrolledPx = listState.scrollOffsetPixels.toFloat()
            val y0 = checkNotNull(trackers.backdropCoords[0]).positionInRoot().y
            val y1 = checkNotNull(trackers.backdropCoords[1]).positionInRoot().y
            assertEquals("Depth backdrop layer 0 pinned", 0f, y0, 1.5f)
            assertEquals("Depth backdrop layer 1 moves at 0.5x", -scrolledPx * 0.5f, y1, 3f)

            val visible = listState.layoutInfo.visibleItemsInfo
            assertTrue("Expected at least 3 visible items, got ${visible.size}", visible.size >= 3)
            val viewportMid = MOTION_STAGE_SIZE * 0.5f
            val sortedByCenter = visible.sortedBy { abs(it.offset.y + it.size.height * 0.5f - viewportMid) }
            val centerIdx = sortedByCenter.first().index
            val edgeIdx = sortedByCenter.last().index
            val centerWidth = unclippedBoundsInRoot(checkNotNull(trackers.coverFlowCoords[centerIdx])).width
            val edgeWidth = unclippedBoundsInRoot(checkNotNull(trackers.coverFlowCoords[edgeIdx])).width
            assertTrue(
                "CoverFlow3D shrinks edge card ($edgeWidth) vs center ($centerWidth)",
                edgeWidth < centerWidth - 4f,
            )

            val topItem = visible.first()
            val bottomItem = visible.last()
            val topBounds = unclippedBoundsInRoot(checkNotNull(trackers.parallaxCoords[topItem.index]))
            val bottomBounds = unclippedBoundsInRoot(checkNotNull(trackers.parallaxCoords[bottomItem.index]))
            val topShift = topBounds.center.y - (topItem.offset.y + topItem.size.height * 0.5f)
            val bottomShift = bottomBounds.center.y - (bottomItem.offset.y + bottomItem.size.height * 0.5f)
            assertTrue(
                "Image parallax overscans height (${topBounds.height} > $MOTION_ITEM_HEIGHT)",
                topBounds.height > MOTION_ITEM_HEIGHT + 20f,
            )
            assertTrue(
                "Top item parallax shifts opposite bottom ($topShift > $bottomShift)",
                topShift > bottomShift + 10f,
            )
        }
    }

    private fun verifyReducedMotionTransformReset(
        listState: ParchmentState,
        trackers: MotionTransformTrackers,
    ) {
        runOnMain {
            val y1 = checkNotNull(trackers.backdropCoords[1]).positionInRoot().y
            assertEquals("Reduced motion freezes depth backdrop layer 1 at 0", 0f, y1, 1.5f)

            val visible = listState.layoutInfo.visibleItemsInfo
            val edgeItem = visible.last()
            val edgeWidth = unclippedBoundsInRoot(checkNotNull(trackers.coverFlowCoords[edgeItem.index])).width
            assertEquals("Reduced motion resets CoverFlow3D scale to identity", HALF_STAGE_WIDTH, edgeWidth, 1.5f)

            val edgeImage = unclippedBoundsInRoot(checkNotNull(trackers.parallaxCoords[edgeItem.index]))
            val expectedCenterY = edgeItem.offset.y + edgeItem.size.height * 0.5f
            assertEquals(
                "Reduced motion resets image parallax height",
                MOTION_ITEM_HEIGHT.toFloat(),
                edgeImage.height,
                1.5f,
            )
            assertEquals(
                "Reduced motion resets image parallax translation",
                expectedCenterY,
                edgeImage.center.y,
                1.5f,
            )
        }
    }

    @Composable
    private fun ScrolledMotionHarness(
        listState: ParchmentState,
        trackers: MotionTransformTrackers,
    ) {
        val density = LocalDensity.current
        val itemHeightDp = with(density) { MOTION_ITEM_HEIGHT.toDp() }
        val backdropLayers =
            ParchmentDepthLayerList.of(
                ParchmentDepthLayer(0f),
                ParchmentDepthLayer(0.5f),
            )
        val coverFlow3D = ParchmentMotionPresets.coverFlow3D()
        Box(Modifier.fillMaxSize()) {
            ParchmentDepthBackdrop(
                state = listState,
                layers = backdropLayers,
                orientation = Orientation.Vertical,
                modifier = Modifier.fillMaxSize(),
            ) { layerIndex ->
                Box(Modifier.fillMaxSize().onPlaced { trackers.backdropCoords[layerIndex] = it })
            }
            LazyParchmentList(
                state = listState,
                overscrollEffect = null,
                modifier = Modifier.fillMaxSize(),
            ) {
                items(12, key = { it.toLong() + 1L }) { index ->
                    Row(Modifier.fillMaxWidth().height(itemHeightDp)) {
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .parchmentSpatialMotion(listState, index, coverFlow3D),
                        ) {
                            Box(Modifier.fillMaxSize().onPlaced { trackers.coverFlowCoords[index] = it })
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .parchmentImageParallax(listState, index, speed = 0.5f, maxTravelPx = 40f),
                        ) {
                            Box(Modifier.fillMaxSize().onPlaced { trackers.parallaxCoords[index] = it })
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun StageTenShowcase(
        pagerState: ParchmentState,
        morphState: ParchmentState,
        mode: ParchmentMorphMode,
        backState: ParchmentBackReturnState,
    ) {
        val targetRect = Rect(20f, 20f, 120f, 120f)
        Column(Modifier.fillMaxSize().parchmentBackReturnTransition(backState, targetRect)) {
            PagerBackdropShowcase(pagerState)
            MorphModeShowcase(mode, morphState)
        }
    }

    @Composable
    private fun PagerBackdropShowcase(pagerState: ParchmentState) {
        val layers =
            ParchmentDepthLayerList.of(
                ParchmentDepthLayer(0f),
                ParchmentDepthLayer(0.25f),
                ParchmentDepthLayer(0.5f),
            )
        val coverFlow = ParchmentMotionPresets.coverFlow()
        Box(Modifier.fillMaxWidth().height(180.dp)) {
            ParchmentDepthBackdrop(
                state = pagerState,
                layers = layers,
                modifier = Modifier.fillMaxSize(),
            ) { _ ->
                Box(Modifier.fillMaxSize())
            }
            LazyParchmentPager(
                modifier = Modifier.fillMaxSize().testTag("pager"),
                state = pagerState,
                circular = true,
            ) {
                items(5, key = { it.toLong() + 1L }) { index ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .parchmentCardTransform(pagerState, index, coverFlow)
                            .parchmentImageParallax(pagerState, index),
                    )
                }
            }
        }
    }

    @Composable
    private fun MorphModeShowcase(
        mode: ParchmentMorphMode,
        morphState: ParchmentState,
    ) {
        ParchmentMorphContainer(
            mode = mode,
            state = morphState,
            modifier = Modifier.fillMaxWidth().height(200.dp),
        ) { activeMode ->
            if (activeMode == ParchmentMorphMode.LIST) {
                LazyParchmentList(
                    modifier = Modifier.fillMaxSize(),
                    state = morphState,
                    overscrollEffect = null,
                ) {
                    items(10, key = { it.toLong() + 100L }) { _ ->
                        Box(Modifier.fillMaxWidth().height(40.dp).animateMorphBounds())
                    }
                }
            } else {
                LazyParchmentGrid(
                    columns = ParchmentGridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    state = morphState,
                    overscrollEffect = null,
                ) {
                    items(10, key = { it.toLong() + 100L }) { _ ->
                        Box(Modifier.fillMaxWidth().height(40.dp).animateMorphBounds())
                    }
                }
            }
        }
    }

    private fun withMotionRecomposer(
        motionScale: SwitchableMotionScale,
        widthPx: Int,
        heightPx: Int,
        content: @Composable () -> Unit,
        block: (ComposeView) -> Unit,
    ) {
        val recomposerJob = Job()
        val context = AndroidUiDispatcher.Main + motionScale + recomposerJob
        val recomposer = Recomposer(context)
        var runner: Job? = null
        lateinit var host: ComposeView
        try {
            runOnMain {
                runner = CoroutineScope(context).launch { recomposer.runRecomposeAndApplyChanges() }
                activity.scenario.onActivity { screen ->
                    val view = ComposeView(screen)
                    view.setParentCompositionContext(recomposer)
                    view.setContent(content)
                    screen.setContentView(view, ViewGroup.LayoutParams(widthPx, heightPx))
                    host = view
                }
            }
            block(host)
        } finally {
            runOnMain {
                recomposer.cancel()
                runner?.cancel()
                recomposerJob.cancel()
            }
        }
    }

    private fun dispatchTouchSwipe(
        view: View,
        start: Offset,
        end: Offset,
        steps: Int,
        stepMs: Long,
    ) {
        runOnMain {
            val downTime = SystemClock.uptimeMillis()
            sendTouch(view, downTime, downTime, MotionEvent.ACTION_DOWN, start)
            for (step in 1..steps) {
                val frac = step.toFloat() / steps.toFloat()
                val pt = Offset(start.x + (end.x - start.x) * frac, start.y + (end.y - start.y) * frac)
                sendTouch(view, downTime, downTime + step * stepMs, MotionEvent.ACTION_MOVE, pt)
            }
            sendTouch(view, downTime, downTime + (steps + 1) * stepMs, MotionEvent.ACTION_UP, end)
            Snapshot.sendApplyNotifications()
        }
    }

    private fun sendTouch(
        view: View,
        downTime: Long,
        eventTime: Long,
        action: Int,
        point: Offset,
    ) {
        val event = MotionEvent.obtain(downTime, eventTime, action, point.x, point.y, 0)
        try {
            view.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    private fun awaitCondition(
        description: String,
        predicate: () -> Boolean,
    ) {
        val deadline = SystemClock.uptimeMillis() + MOTION_SETTLE_TIMEOUT_MS
        var satisfied = false
        while (!satisfied && SystemClock.uptimeMillis() < deadline) {
            awaitFrames(1)
            runOnMain { satisfied = predicate() }
        }
        assertTrue(description, satisfied)
    }

    private fun awaitFrames(count: Int) {
        repeat(count) {
            val latch = CountDownLatch(1)
            runOnMain { Choreographer.getInstance().postFrameCallback { latch.countDown() } }
            assertTrue("Timed out waiting for frame", latch.await(5, TimeUnit.SECONDS))
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    private fun runOnMain(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }

    private fun findRootForTest(view: View): RootForTest {
        if (view is RootForTest) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val child = view.getChildAt(index)
                val found = runCatching { findRootForTest(child) }.getOrNull()
                if (found != null) return found
            }
        }
        error("No RootForTest found under $view")
    }

    private fun findNodeByTag(
        node: SemanticsNode,
        tag: String,
    ): SemanticsNode {
        if (node.config.contains(SemanticsProperties.TestTag) &&
            node.config[SemanticsProperties.TestTag] == tag
        ) {
            return node
        }
        for (child in node.children) {
            val found = runCatching { findNodeByTag(child, tag) }.getOrNull()
            if (found != null) return found
        }
        error("No semantics node with tag $tag")
    }
}

private class MotionTransformTrackers {
    val backdropCoords: MutableMap<Int, LayoutCoordinates> = HashMap()
    val coverFlowCoords: MutableMap<Int, LayoutCoordinates> = HashMap()
    val parallaxCoords: MutableMap<Int, LayoutCoordinates> = HashMap()
}

private fun unclippedBoundsInRoot(coords: LayoutCoordinates): Rect {
    val w = coords.size.width.toFloat()
    val h = coords.size.height.toFloat()
    val p0 = coords.localToRoot(Offset(0f, 0f))
    val p1 = coords.localToRoot(Offset(w, 0f))
    val p2 = coords.localToRoot(Offset(0f, h))
    val p3 = coords.localToRoot(Offset(w, h))
    return Rect(
        left = minOf(p0.x, p1.x, p2.x, p3.x),
        top = minOf(p0.y, p1.y, p2.y, p3.y),
        right = maxOf(p0.x, p1.x, p2.x, p3.x),
        bottom = maxOf(p0.y, p1.y, p2.y, p3.y),
    )
}

private class SwitchableMotionScale(
    initialScale: Float = 1f,
) : MotionDurationScale {
    private val scaleState = mutableFloatStateOf(initialScale)

    override val scaleFactor: Float
        get() = scaleState.floatValue

    fun setScale(value: Float) {
        scaleState.floatValue = value
        Snapshot.sendApplyNotifications()
    }
}
