// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.motion.CardSurfaceDrawNode
import mobi.parchment.compose.lazy.internal.motion.CardTransformNode
import mobi.parchment.compose.lazy.internal.motion.notifyParentZIndexChanged
import mobi.parchment.compose.lazy.internal.motion.readLiveScrollVelocity
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.TestLifecycleOwner
import mobi.parchment.compose.lazy.testing.fakeMeasurableFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class SpatialMotionNodesAndPolicyTest {
    @Test
    public fun cardSurfaceDrawNodeUsesSrcAtopSaveLayerAndSkipsLayerWhenFlat() {
        val state = ParchmentState()
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(0, 1L, IntOffset(100, 0), IntSize(200, 100))),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 1,
                viewportSize = IntSize(400, 100),
                orientation = Orientation.Horizontal,
            )
        state.applyMeasureResult(info, firstIndex = 0, firstOffset = 0, nextAnchor = null)

        val shadedPolicy =
            ParchmentSpatialMotionPolicy {
                dimAlpha = 0.30f
                specularIntensity = 0.14f
                visible = true
            }
        val shadedNode = CardSurfaceDrawNode(state, itemIndex = 0, policy = shadedPolicy)
        val shadedRecorder = LayerTrackingDrawRecorder()
        shadedRecorder.runDraw { with(shadedNode) { draw() } }
        assertEquals(1, shadedRecorder.saveLayerCount)
        assertEquals(shadedRecorder.saveCount + shadedRecorder.saveLayerCount, shadedRecorder.restoreCount)
        assertEquals(1, shadedRecorder.drawContentCalls)
        assertEquals(4, shadedRecorder.rectBlendModes.size)
        assertTrue(shadedRecorder.rectBlendModes.all { it == BlendMode.SrcAtop })

        val flatPolicy =
            ParchmentSpatialMotionPolicy {
                dimAlpha = 0f
                specularIntensity = 0f
                visible = true
            }
        val flatNode = CardSurfaceDrawNode(state, itemIndex = 0, policy = flatPolicy)
        val flatRecorder = LayerTrackingDrawRecorder()
        flatRecorder.runDraw { with(flatNode) { draw() } }
        assertEquals(0, flatRecorder.saveLayerCount)
        assertEquals(flatRecorder.saveCount, flatRecorder.restoreCount)
        assertEquals(1, flatRecorder.drawContentCalls)
        assertTrue(flatRecorder.rectBlendModes.isEmpty())
    }

    @Test
    public fun unifiedScrollVelocityMatchesAcrossZIndexLayerAndSurfaceDrawNodes() {
        val state = createScrollStateWithSingleItem()
        var clockNanos = 1_000_000_000L
        state.scrollEngine.velocityClockNanos = { clockNanos }

        val observedZVelocity = ArrayList<Float>()
        val observedLayerVelocity = ArrayList<Float>()
        val observedDrawVelocity = ArrayList<Float>()
        val velocityPolicy = ParchmentSpatialMotionPolicy { pose -> zIndex = pose.scrollVelocityPxPerSecond }
        val cardNode = CardTransformNode(state, itemIndex = 0, policy = velocityPolicy, 0, cullOffscreen = false)
        val drawNode = CardSurfaceDrawNode(state, itemIndex = 0, policy = velocityPolicy)

        runBlocking {
            state.scroll {
                assertEquals(20f, scrollBy(20f), 1e-4f)
                clockNanos += 20_000_000L
                assertEquals(50f, scrollBy(50f), 1e-4f)

                assertEquals(2_500f, state.scrollEngine.scrollVelocityPxPerSec, 1e-1f)
                assertTrue(observedZVelocity.add(cardNode.resolveZIndex()))

                val placeable = FakePlaceable(200, 100)
                val measureScope = FakeMeasureScope(parentWidth = 1_038)
                val measureResult =
                    with(cardNode) { measureScope.measure(fakeMeasurableFor(placeable), Constraints()) }
                measureResult.placeChildren()
                val layerPolicy =
                    ParchmentSpatialMotionPolicy { pose ->
                        assertTrue(observedLayerVelocity.add(pose.scrollVelocityPxPerSecond))
                    }
                cardNode.updateTarget(state, 0, layerPolicy, 0, nextCullOffscreen = false)
                requireNotNull(placeable.layerBlock).invoke(GraphicsLayerScope())

                val drawSpyPolicy =
                    ParchmentSpatialMotionPolicy { pose ->
                        assertTrue(observedDrawVelocity.add(pose.scrollVelocityPxPerSecond))
                    }
                drawNode.updateTarget(state, 0, drawSpyPolicy)
                LayerTrackingDrawRecorder().runDraw { with(drawNode) { draw() } }
            }
        }

        assertEquals(listOf(2_500f), observedZVelocity)
        assertEquals(listOf(2_500f), observedLayerVelocity)
        assertEquals(listOf(2_500f), observedDrawVelocity)
        assertEquals(0f, readLiveScrollVelocity(state), 1e-4f)
        assertEquals(0f, state.scrollEngine.scrollVelocityPxPerSec, 1e-4f)
    }

    @Test
    public fun livePolicySwapRefreshesZIndexAndInvalidatesParentZOrderWithoutSynchronousRemeasure() {
        val remeasurement = FakeRemeasurement()
        val state = createScrollStateWithSingleItem(host = remeasurement)
        val policyA = ParchmentSpatialMotionPolicy { zIndex = 1.5f }
        val policyB = ParchmentSpatialMotionPolicy { zIndex = 9.25f }
        val cardNode = CardTransformNode(state, itemIndex = 0, policy = policyA, 0, cullOffscreen = false)
        assertEquals(1.5f, cardNode.resolveZIndex(), 1e-4f)
        cardNode.updateTarget(state, 0, policyB, 0, nextCullOffscreen = false)
        assertEquals(9.25f, cardNode.resolveZIndex(), 1e-4f)

        val beforeRevision = state.scrollEngine.zOrderRevision
        notifyParentZIndexChanged(state, state)
        assertEquals(beforeRevision + 1, state.scrollEngine.zOrderRevision)
        assertEquals(
            "Z-order invalidation must not invoke host.forceRemeasure() synchronously during SubcomposeLayout reuse",
            0,
            remeasurement.remeasureCount,
        )
    }

    @Test
    public fun lazyParchmentShelfAndGridInsideBoxWithConstraintsSurviveLiveConfigSwapsWithoutCrash() {
        verifyBoxWithConstraintsLiveConfigSwaps()
    }

    private fun createScrollStateWithSingleItem(host: Remeasurement = FakeRemeasurement()): ParchmentState {
        val state = ParchmentState()
        state.scrollEngine.onRemeasurementAvailable(host)
        state.scrollEngine.updateBounds(5_000L)
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(0, 1L, IntOffset(100, 0), IntSize(200, 100))),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 5,
                viewportSize = IntSize(400, 100),
                orientation = Orientation.Horizontal,
            )
        state.applyMeasureResult(info, firstIndex = 0, firstOffset = 0, nextAnchor = null)
        return state
    }
}

private class RecordingLayerCanvas(
    private val delegate: Canvas,
) : Canvas by delegate {
    var saveCount: Int = 0
        private set
    var saveLayerCount: Int = 0
        private set
    var restoreCount: Int = 0
        private set
    val rectBlendModes: MutableList<BlendMode> = ArrayList()

    override fun save() {
        saveCount++
        delegate.save()
    }

    override fun saveLayer(
        bounds: Rect,
        paint: Paint,
    ) {
        saveLayerCount++
        delegate.saveLayer(bounds, paint)
    }

    override fun restore() {
        restoreCount++
        delegate.restore()
    }

    override fun drawRect(
        rect: Rect,
        paint: Paint,
    ) {
        drawRect(rect.left, rect.top, rect.right, rect.bottom, paint)
    }

    override fun drawRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        paint: Paint,
    ) {
        assertTrue(rectBlendModes.add(paint.blendMode))
        delegate.drawRect(left, top, right, bottom, paint)
    }
}

private class LayerTrackingDrawRecorder(
    private val delegate: CanvasDrawScope = CanvasDrawScope(),
    private val canvas: RecordingLayerCanvas = RecordingLayerCanvas(Canvas(android.graphics.Canvas())),
) : ContentDrawScope,
    DrawScope by delegate {
    var drawContentCalls: Int = 0
        private set

    val saveCount: Int
        get() = canvas.saveCount

    val saveLayerCount: Int
        get() = canvas.saveLayerCount

    val restoreCount: Int
        get() = canvas.restoreCount

    val rectBlendModes: List<BlendMode>
        get() = canvas.rectBlendModes

    override fun drawContent() {
        drawContentCalls++
    }

    fun runDraw(block: ContentDrawScope.() -> Unit) {
        delegate.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(200f, 100f)) {
            this@LayerTrackingDrawRecorder.block()
        }
    }
}

private const val LIVE_HOST_INITIAL_WIDTH: Int = 400
private const val LIVE_HOST_RESIZED_WIDTH: Int = 480
private const val LIVE_HOST_COMPACT_WIDTH: Int = 360
private const val LIVE_HOST_HEIGHT: Int = 600
private const val LIVE_CARD_WIDTH_PX: Int = 120
private const val LIVE_TILE_HEIGHT_PX: Int = 60
private const val LIVE_SHELF_ITEMS: Int = 8
private const val LIVE_GRID_ITEMS: Int = 12
private const val LIVE_GRID_KEY_BASE: Long = 100L
private const val LIVE_INITIAL_COLUMNS: Int = 2
private const val LIVE_SWAP_COLUMNS: Int = 4
private const val LIVE_RESIZE_COLUMNS: Int = 3
private const val LIVE_EXTRA_PAD_PX: Int = 20
private const val LIVE_RESIZE_GRID_PAD_PX: Int = 15
private const val LIVE_INITIAL_SHELF_PAD_PX: Int = 140
private const val LIVE_SWAP_SHELF_PAD_PX: Int = 160
private const val LIVE_RESIZE_SHELF_PAD_PX: Int = 200
private const val LIVE_INITIAL_TILE_W_PX: Int = 200
private const val LIVE_SWAP_TILE_W_PX: Int = 90
private const val LIVE_RESIZE_TILE_W_PX: Int = 150
private const val LIVE_COMPACT_TILE_W_PX: Int = 110
private const val SPATIAL_FRAME_STEP_NANOS: Long = 16_000_000L

private class LiveBoxConfigState {
    var circular: Boolean by mutableStateOf(false)
    var shelfExtraPadPx: Int by mutableIntStateOf(0)
    var columnCount: Int by mutableIntStateOf(LIVE_INITIAL_COLUMNS)
    var gridPadPx: Int by mutableIntStateOf(0)
}

private data class ShelfConfigExpectation(
    val circular: Boolean,
    val paddingPx: Int,
    val viewportWidthPx: Int,
)

private data class GridConfigExpectation(
    val columns: Int,
    val paddingPx: Int,
    val tileWidthPx: Int,
)

private fun verifyBoxWithConstraintsLiveConfigSwaps() {
    val config = LiveBoxConfigState()
    val shelfState = ParchmentState()
    val gridState = ParchmentState()

    withSpatialRobolectricComposeHost(
        width = LIVE_HOST_INITIAL_WIDTH,
        height = LIVE_HOST_HEIGHT,
        content = { LiveBoxConfigContent(config, shelfState, gridState) },
    ) { host ->
        val listController = checkNotNull(shelfState.targetResolver as? ListLayoutController)
        val gridController = checkNotNull(gridState.targetResolver as? GridLayoutController)

        assertEquals(0, listController.layoutConfigVersion)
        assertEquals(0, gridController.layoutConfigVersion)
        assertLiveShelfAndGridConfig(
            shelfState = shelfState,
            gridState = gridState,
            expectedShelf = ShelfConfigExpectation(false, LIVE_INITIAL_SHELF_PAD_PX, LIVE_HOST_INITIAL_WIDTH),
            expectedGrid = GridConfigExpectation(LIVE_INITIAL_COLUMNS, 0, LIVE_INITIAL_TILE_W_PX),
        )
        verifyLiveConfigSwapSequence(host, config, shelfState, gridState)
    }
}

private fun verifyLiveConfigSwapSequence(
    host: SpatialRobolectricHost,
    config: LiveBoxConfigState,
    shelfState: ParchmentState,
    gridState: ParchmentState,
) {
    val listController = checkNotNull(shelfState.targetResolver as? ListLayoutController)
    val gridController = checkNotNull(gridState.targetResolver as? GridLayoutController)

    val listV0 = listController.layoutConfigVersion
    val gridV0 = gridController.layoutConfigVersion
    config.circular = true
    config.shelfExtraPadPx = LIVE_EXTRA_PAD_PX
    config.columnCount = LIVE_SWAP_COLUMNS
    config.gridPadPx = LIVE_EXTRA_PAD_PX
    host.stepFrames(frameCount = 2)

    assertTrue(listController === shelfState.targetResolver)
    assertTrue(gridController === gridState.targetResolver)
    assertTrue(listController.layoutConfigVersion > listV0)
    assertTrue(gridController.layoutConfigVersion > gridV0)
    assertLiveShelfAndGridConfig(
        shelfState = shelfState,
        gridState = gridState,
        expectedShelf = ShelfConfigExpectation(true, LIVE_SWAP_SHELF_PAD_PX, LIVE_HOST_INITIAL_WIDTH),
        expectedGrid = GridConfigExpectation(LIVE_SWAP_COLUMNS, LIVE_EXTRA_PAD_PX, LIVE_SWAP_TILE_W_PX),
    )

    val listV1 = listController.layoutConfigVersion
    val gridV1 = gridController.layoutConfigVersion
    config.circular = false
    config.columnCount = LIVE_RESIZE_COLUMNS
    config.gridPadPx = LIVE_RESIZE_GRID_PAD_PX
    host.resize(LIVE_HOST_RESIZED_WIDTH, LIVE_HOST_HEIGHT)
    host.stepFrames(frameCount = 2)

    assertTrue(listController.layoutConfigVersion > listV1)
    assertTrue(gridController.layoutConfigVersion > gridV1)
    assertLiveShelfAndGridConfig(
        shelfState = shelfState,
        gridState = gridState,
        expectedShelf = ShelfConfigExpectation(false, LIVE_RESIZE_SHELF_PAD_PX, LIVE_HOST_RESIZED_WIDTH),
        expectedGrid = GridConfigExpectation(LIVE_RESIZE_COLUMNS, LIVE_RESIZE_GRID_PAD_PX, LIVE_RESIZE_TILE_W_PX),
    )

    val listV2 = listController.layoutConfigVersion
    host.resize(LIVE_HOST_COMPACT_WIDTH, LIVE_HOST_HEIGHT)
    host.stepFrames(frameCount = 2)

    assertTrue(listController.layoutConfigVersion > listV2)
    assertLiveShelfAndGridConfig(
        shelfState = shelfState,
        gridState = gridState,
        expectedShelf = ShelfConfigExpectation(false, LIVE_INITIAL_SHELF_PAD_PX, LIVE_HOST_COMPACT_WIDTH),
        expectedGrid = GridConfigExpectation(LIVE_RESIZE_COLUMNS, LIVE_RESIZE_GRID_PAD_PX, LIVE_COMPACT_TILE_W_PX),
    )
}

@Composable
private fun LiveBoxConfigContent(
    config: LiveBoxConfigState,
    shelfState: ParchmentState,
    gridState: ParchmentState,
) {
    val density = LocalDensity.current
    val cardWidth = with(density) { LIVE_CARD_WIDTH_PX.toDp() }
    val tileHeight = with(density) { LIVE_TILE_HEIGHT_PX.toDp() }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val centeredPad = ((maxWidth - cardWidth) / 2).coerceAtLeast(0.dp)
        val horizontalPad = centeredPad + with(density) { config.shelfExtraPadPx.toDp() }
        val gridPadding = PaddingValues(all = with(density) { config.gridPadPx.toDp() })
        Column(modifier = Modifier.fillMaxSize()) {
            LazyParchmentShelf(
                modifier = Modifier.fillMaxWidth().weight(1f),
                state = shelfState,
                contentPadding = PaddingValues(horizontal = horizontalPad),
                circular = config.circular,
                overscrollEffect = null,
            ) {
                items(count = LIVE_SHELF_ITEMS, key = { it.toLong() + 1L }) {
                    Box(Modifier.width(cardWidth).fillMaxHeight())
                }
            }
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(config.columnCount),
                modifier = Modifier.fillMaxWidth().weight(1f),
                state = gridState,
                contentPadding = gridPadding,
                overscrollEffect = null,
            ) {
                items(count = LIVE_GRID_ITEMS, key = { LIVE_GRID_KEY_BASE + it.toLong() }) {
                    Box(Modifier.fillMaxWidth().height(tileHeight))
                }
            }
        }
    }
}

private fun assertLiveShelfAndGridConfig(
    shelfState: ParchmentState,
    gridState: ParchmentState,
    expectedShelf: ShelfConfigExpectation,
    expectedGrid: GridConfigExpectation,
) {
    val listController = checkNotNull(shelfState.targetResolver as? ListLayoutController)
    val gridController = checkNotNull(gridState.targetResolver as? GridLayoutController)
    assertEquals(expectedShelf.circular, listController.isCircular)
    if (expectedShelf.circular) {
        assertTrue(listController.circularPeriod > 0L)
    } else {
        assertEquals(0L, listController.circularPeriod)
    }
    assertEquals(expectedShelf.viewportWidthPx, shelfState.layoutInfo.viewportSize.width)
    assertEquals(expectedShelf.paddingPx, shelfState.layoutInfo.beforeContentPadding)
    assertEquals(expectedShelf.paddingPx, shelfState.layoutInfo.afterContentPadding)
    assertTrue(shelfState.layoutInfo.visibleItemsInfo.isNotEmpty())

    assertEquals(expectedGrid.columns, gridController.breadthUnits)
    assertEquals(expectedGrid.paddingPx, gridState.layoutInfo.beforeContentPadding)
    assertEquals(expectedGrid.paddingPx, gridState.layoutInfo.afterContentPadding)
    assertTrue(gridState.layoutInfo.visibleItemsInfo.isNotEmpty())
    assertEquals(
        expectedGrid.tileWidthPx,
        gridState.layoutInfo.visibleItemsInfo
            .first()
            .size.width,
    )
}

private class SpatialRobolectricHost(
    private val view: ComposeView,
    private var width: Int,
    private var height: Int,
    private val frameClock: BroadcastFrameClock,
) {
    private var frameTimeNanos: Long = 0L

    fun stepFrames(frameCount: Int) {
        repeat(frameCount) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
            frameTimeNanos += SPATIAL_FRAME_STEP_NANOS
            frameClock.sendFrame(frameTimeNanos)
            shadowOf(Looper.getMainLooper()).idle()
            measureAndLayoutSpatialView(view, width, height)
        }
    }

    fun resize(
        nextWidth: Int,
        nextHeight: Int,
    ) {
        width = nextWidth
        height = nextHeight
        view.layoutParams = FrameLayout.LayoutParams(nextWidth, nextHeight)
        measureAndLayoutSpatialView(view, nextWidth, nextHeight)
    }
}

private class SpatialMainLooperDispatcher : CoroutineDispatcher() {
    private val handler = Handler(Looper.getMainLooper())

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        handler.post(block)
    }
}

private fun withSpatialRobolectricComposeHost(
    width: Int,
    height: Int,
    content: @Composable () -> Unit,
    block: (SpatialRobolectricHost) -> Unit,
) {
    val activityController = Robolectric.buildActivity(Activity::class.java).setup()
    val composeView = ComposeView(activityController.get())
    val owner = TestLifecycleOwner()
    val frameClock = BroadcastFrameClock()
    val durationScale =
        object : MotionDurationScale {
            override val scaleFactor: Float = 1f
        }
    val hostContext = SpatialMainLooperDispatcher() + frameClock + durationScale
    val recomposer = Recomposer(hostContext)
    val recomposeScope = CoroutineScope(SupervisorJob() + hostContext)
    val recomposeJob = recomposeScope.launch { recomposer.runRecomposeAndApplyChanges() }
    try {
        val decor = activityController.get().window.decorView
        decor.setViewTreeLifecycleOwner(owner)
        decor.setViewTreeSavedStateRegistryOwner(owner)
        composeView.setParentCompositionContext(recomposer)
        activityController.get().setContentView(composeView, FrameLayout.LayoutParams(width, height))
        composeView.setContent(content)
        val host = SpatialRobolectricHost(composeView, width, height, frameClock)
        measureAndLayoutSpatialView(composeView, width, height)
        host.stepFrames(frameCount = 2)
        block(host)
    } finally {
        composeView.disposeComposition()
        recomposer.cancel()
        recomposeJob.cancel()
        recomposeScope.cancel()
        owner.destroy()
        activityController.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}

private fun measureAndLayoutSpatialView(
    view: View,
    width: Int,
    height: Int,
) {
    view.forceLayout()
    val wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
    val hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
    view.measure(wSpec, hSpec)
    view.layout(0, 0, width, height)
    view.draw(android.graphics.Canvas())
    shadowOf(Looper.getMainLooper()).idle()
}
