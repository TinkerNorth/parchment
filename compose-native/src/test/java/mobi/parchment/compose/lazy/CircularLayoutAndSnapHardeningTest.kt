// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RulerScope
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
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.SemanticsCore
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutController
import mobi.parchment.compose.lazy.internal.layout.SnapDeltaOptions
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.internal.layout.computeSnapDelta
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class CircularLayoutAndSnapHardeningTest {
    @Test
    public fun circularLeadingPaddingBackfillsWrappedTrailingItemOnPixel8ShelfFrameZero() {
        val spec =
            CircularListHarnessSpec(
                count = 8,
                orientation = Orientation.Horizontal,
                circular = true,
                spacingPx = 32,
                contentPadding = PaddingValues(horizontal = 256.dp),
            )
        val harness = createCircularListHarness(spec)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 525 }
            harness.measure(scope, Constraints.fixed(1038, 400))

            val visible = harness.state.layoutInfo.visibleItemsInfo
            assertEquals(listOf(7, 0, 1), visible.map { it.index })
            assertEquals(-301, visible[0].offset.x)
            assertEquals(224, visible[0].offset.x + visible[0].size.width)
            assertEquals(256, visible[1].offset.x)
            assertEquals(813, visible[2].offset.x)

            // Scrolling backward by 1px shifts item 7 smoothly without 1-frame pop-in.
            val consumed = harness.state.scrollEngine.consume(-1f)
            assertEquals(-1f, consumed, 0.01f)
            harness.measure(scope, Constraints.fixed(1038, 400))
            val afterScroll = harness.state.layoutInfo.visibleItemsInfo
            assertEquals(7, afterScroll[0].index)
            assertEquals(-300, afterScroll[0].offset.x)
            assertEquals(257, afterScroll[1].offset.x)
        } finally {
            harness.close()
        }
    }

    @Test
    public fun circularListHonorsClipToPaddingAndCandidateOverscan() {
        val spec =
            CircularListHarnessSpec(
                count = 8,
                orientation = Orientation.Horizontal,
                circular = true,
                spacingPx = 32,
                contentPadding = PaddingValues(horizontal = 256.dp),
            )
        val clipped = createCircularListHarness(spec, clipToPadding = true)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 525 }
            clipped.measure(scope, Constraints.fixed(1038, 400))
            assertEquals(
                listOf(0),
                clipped.state.layoutInfo.visibleItemsInfo
                    .map { it.index },
            )
        } finally {
            clipped.close()
        }

        val overscanned = createCircularListHarness(spec, clipToPadding = false)
        try {
            overscanned.state.candidateOverscanPx = 600
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 525 }
            overscanned.measure(scope, Constraints.fixed(1038, 400))
            val indices =
                overscanned.state.layoutInfo.visibleItemsInfo
                    .map { it.index }
            assertTrue("Expected backfilled item 6 in overscan window, got $indices", 6 in indices)
            assertTrue("Expected trailing item 2 in overscan window, got $indices", 2 in indices)
        } finally {
            overscanned.close()
        }
    }

    @Test
    public fun circularListEliminatesTrailingGapPhantomItem() {
        val spec =
            CircularListHarnessSpec(
                count = 3,
                orientation = Orientation.Horizontal,
                circular = true,
                spacingPx = 32,
                extentProvider = circularFixedExtentProvider(525),
            )
        val harness = createCircularListHarness(spec)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 525 }
            harness.measure(scope, Constraints.fixed(1038, 400))
            val period = 3L * (525L + 32L)
            val nearWrapOffset = CircularVirtualSpace.circularCenterOffset(period) + period - 21L
            harness.state.scrollEngine.setOffsetSilently(nearWrapOffset)
            harness.measure(scope, Constraints.fixed(1038, 400))
            val visible = harness.state.layoutInfo.visibleItemsInfo
            assertEquals(listOf(0, 1), visible.map { it.index })
            assertEquals(21, visible[0].offset.x)
            assertEquals(0, harness.state.firstVisibleItemIndex)
        } finally {
            harness.close()
        }
    }

    @Test
    public fun listLayoutControllerExposesCircularSemanticsAndSnapsAcrossWrapSeam() {
        val spec =
            CircularListHarnessSpec(
                count = 8,
                orientation = Orientation.Horizontal,
                circular = true,
                spacingPx = 32,
                contentPadding = PaddingValues(horizontal = 256.dp),
                extentProvider = circularFixedExtentProvider(525),
            )
        val harness = createCircularListHarness(spec)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 525 }
            harness.measure(scope, Constraints.fixed(1038, 400))

            assertTrue(harness.controller.isCircular)
            assertEquals(8L * 557L, harness.controller.circularPeriod)
            val axisRange = SemanticsCore.createScrollAxisRange(harness.controller)
            assertEquals((8L * 557L).toFloat(), axisRange.maxValue(), 0.01f)
            assertEquals(0f, axisRange.value(), 0.01f)

            val snap = ParchmentSnapFlingBehavior(harness.state, SnapAlignment.CENTER, maxCellsPerFling = 1)
            runCircularReducedMotionFling(snap, harness.state, initialVelocity = -2_000f) {
                harness.measure(scope, Constraints.fixed(1038, 400))
            }
            val centeredBack =
                harness.state.layoutInfo.visibleItemsInfo
                    .minBy { abs(it.offset.x - 256) }
            assertEquals(7, centeredBack.index)
            assertEquals(256, centeredBack.offset.x)

            runCircularReducedMotionFling(snap, harness.state, initialVelocity = 2_000f) {
                harness.measure(scope, Constraints.fixed(1038, 400))
            }
            val centeredFwd =
                harness.state.layoutInfo.visibleItemsInfo
                    .minBy { abs(it.offset.x - 256) }
            assertEquals(0, centeredFwd.index)
            assertEquals(256, centeredFwd.offset.x)
        } finally {
            harness.close()
        }
    }

    @Test
    public fun listLayoutControllerClearsCircularSemanticsOnEmptyAndSupportsRtlCircularSnapCtor() {
        val spec =
            CircularListHarnessSpec(
                count = 4,
                orientation = Orientation.Horizontal,
                circular = true,
                spacingPx = 16,
                extentProvider = circularFixedExtentProvider(200),
            )
        val harness = createCircularListHarness(spec)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 200 }
            harness.measure(scope, Constraints.fixed(600, 300))
            assertTrue(harness.controller.isCircular)
            assertEquals(4L * 216L, harness.controller.circularPeriod)

            val rtlCircularSnap =
                ParchmentSnapFlingBehavior(
                    state = harness.state,
                    alignment = SnapAlignment.CENTER,
                    maxCellsPerFling = 1,
                    isCircular = true,
                    layoutDirection = LayoutDirection.Rtl,
                )
            assertNotNull(rtlCircularSnap)

            harness.providerState.value = buildCircularHardeningListProvider(harness.tracker, 0)
            harness.measure(scope, Constraints.fixed(600, 300))
            assertFalse(harness.controller.isCircular)
            assertEquals(0L, harness.controller.circularPeriod)
        } finally {
            harness.close()
        }
    }

    @Test
    public fun twoItemCircularShelfForwardFlingUnwrapsCleanly() {
        val spec =
            CircularListHarnessSpec(
                count = 2,
                orientation = Orientation.Horizontal,
                circular = true,
                spacingPx = 0,
                extentProvider = circularFixedExtentProvider(1038),
            )
        val shelf = createCircularListHarness(spec)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 1038 }
            shelf.measure(scope, Constraints.fixed(1038, 400))
            val options =
                SnapDeltaOptions(
                    layoutDirection = LayoutDirection.Ltr,
                    isCircular = true,
                    targetResolver = shelf.controller,
                    currentScrollOffset = shelf.state.scrollOffsetPixels,
                )
            val forward = computeSnapDelta(shelf.state.layoutInfo, SnapAlignment.CENTER, 800.0, 1, options)
            assertEquals(1038.0, forward, 0.01)
            val backward = computeSnapDelta(shelf.state.layoutInfo, SnapAlignment.CENTER, -800.0, 1, options)
            assertEquals(-1038.0, backward, 0.01)
        } finally {
            shelf.close()
        }
    }

    @Test
    public fun threeItemCircularFastFlingSearchesPastHalfCountAndUnwrapsMultiPeriod() {
        val spec =
            CircularListHarnessSpec(
                count = 3,
                orientation = Orientation.Horizontal,
                circular = true,
                spacingPx = 32,
                contentPadding = PaddingValues(horizontal = 256.dp),
                extentProvider = circularFixedExtentProvider(525),
            )
        val shelf = createCircularListHarness(spec)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 525 }
            shelf.measure(scope, Constraints.fixed(1038, 400))
            val options =
                SnapDeltaOptions(
                    isCircular = true,
                    targetResolver = shelf.controller,
                    currentScrollOffset = shelf.state.scrollOffsetPixels,
                )
            val fastForward = computeSnapDelta(shelf.state.layoutInfo, SnapAlignment.CENTER, 1038.0, 0, options)
            assertEquals(1114.0, fastForward, 0.01)

            val multiPeriod = computeSnapDelta(shelf.state.layoutInfo, SnapAlignment.CENTER, 2300.0, 0, options)
            assertEquals(2228.0, multiPeriod, 0.01)

            val fastBackward = computeSnapDelta(shelf.state.layoutInfo, SnapAlignment.CENTER, -1038.0, 0, options)
            assertEquals(-1114.0, fastBackward, 0.01)
        } finally {
            shelf.close()
        }
    }

    @Test
    public fun offscreenVariableHeightSnapUsesTargetExtentForExactCenterAlignment() {
        val heights = intArrayOf(100, 100, 100, 100, 100, 100, 600, 100)
        val spec =
            CircularListHarnessSpec(
                count = heights.size,
                orientation = Orientation.Vertical,
                circular = false,
                spacingPx = 0,
                extentProvider = circularArrayExtentProvider(heights),
            )
        val list = createCircularListHarness(spec)
        try {
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = true) { idx -> heights[idx] }
            list.measure(scope, Constraints.fixed(300, 600))
            val options =
                SnapDeltaOptions(
                    isCircular = false,
                    targetResolver = list.controller,
                    currentScrollOffset = list.state.scrollOffsetPixels,
                )
            // Item 6 starts at y=600 with height=600 in a 600px viewport -> exact center scroll is 600 (not 350).
            val delta = computeSnapDelta(list.state.layoutInfo, SnapAlignment.CENTER, 620.0, 0, options)
            assertEquals(600.0, delta, 0.01)
        } finally {
            list.close()
        }
    }
}

internal class CircularListHarnessSpec(
    val count: Int,
    val orientation: Orientation,
    val circular: Boolean,
    val spacingPx: Int = 0,
    val contentPadding: PaddingValues = PaddingValues(0.dp),
    val extentProvider: ParchmentItemExtentProvider? = null,
)

internal class CircularListTestHarness(
    val state: ParchmentState,
    val tracker: StickyPinTracker,
    val providerState: MutableState<ListItemProvider>,
    val controller: ListLayoutController,
    private val scope: CoroutineScope,
) {
    fun measure(
        measureScope: LazyLayoutMeasureScope,
        constraints: Constraints,
    ) {
        with(controller) { measureScope.measure(constraints) }.placeChildren()
    }

    fun close() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

internal class CircularPagerTestHarness(
    val state: ParchmentState,
    val controller: PagerLayoutController,
    private val scope: CoroutineScope,
) {
    fun measure(
        measureScope: LazyLayoutMeasureScope,
        constraints: Constraints,
    ) {
        with(controller) { measureScope.measure(constraints) }.placeChildren()
    }

    fun close() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }
}

internal fun createCircularListHarness(
    spec: CircularListHarnessSpec,
    reverseLayout: Boolean = false,
    clipToPadding: Boolean = false,
    existingState: ParchmentState? = null,
): CircularListTestHarness {
    val state = existingState ?: ParchmentState()
    val tracker = StickyPinTracker()
    val providerState = mutableStateOf(buildCircularHardeningListProvider(tracker, spec.count))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = ListLayoutController(state, providerState, tracker, scope, graphicsContext = null)
    state.scrollEngine.onRemeasurementAvailable(noopCircularHardeningRemeasurement())
    state.attach(controller, controller)
    val flags = ListLayoutFlags(reverseLayout = reverseLayout, circular = spec.circular)
    val config =
        ListLayoutConfig(
            orientation = spec.orientation,
            spacingPx = spec.spacingPx,
            extentProvider = spec.extentProvider,
            followTailPx = 0,
            contentPadding = spec.contentPadding,
            flags = flags,
        )
    controller.sync(config, clip = clipToPadding, inspection = true, disableAnimations = true)
    return CircularListTestHarness(state, tracker, providerState, controller, scope)
}

internal fun createCircularPagerHarness(
    count: Int,
    circular: Boolean,
    spacingPx: Int,
): CircularPagerTestHarness {
    val state = ParchmentState()
    val providerState = mutableStateOf(PatternItemProvider.collect { items(count, key = { 100L + it }) {} })
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val controller = PagerLayoutController(state, providerState, scope, graphicsContext = null)
    state.scrollEngine.onRemeasurementAvailable(noopCircularHardeningRemeasurement())
    state.attach(controller, controller)
    val config =
        PagerLayoutConfig(
            orientation = Orientation.Horizontal,
            circular = circular,
            spacingPx = spacingPx,
            contentPadding = PaddingValues(0.dp),
            isInspection = true,
        )
    controller.sync(config, disableAnimations = true)
    return CircularPagerTestHarness(state, controller, scope)
}

internal fun buildCircularHardeningListProvider(
    tracker: StickyPinTracker,
    count: Int,
): ListItemProvider =
    ListItemProvider.collect(tracker) {
        items(count = count, key = { idx -> 100L + idx.toLong() }) { _ -> }
    }

internal fun circularFixedExtentProvider(extentPx: Int): ParchmentItemExtentProvider =
    object : ParchmentItemExtentProvider {
        override fun getItemExtent(
            position: Int,
            vertical: Boolean,
        ): Int = extentPx

        override fun getItemExtentPrefix(
            count: Int,
            vertical: Boolean,
        ): Long = count.toLong() * extentPx.toLong()
    }

private fun circularArrayExtentProvider(extents: IntArray): ParchmentItemExtentProvider =
    object : ParchmentItemExtentProvider {
        override fun getItemExtent(
            position: Int,
            vertical: Boolean,
        ): Int = extents[position]
    }

private fun runCircularReducedMotionFling(
    snap: ParchmentSnapFlingBehavior,
    state: ParchmentState,
    initialVelocity: Float,
    remeasure: () -> Unit,
) {
    val zeroMotion =
        object : MotionDurationScale {
            override val scaleFactor: Float = 0f
        }
    runBlocking {
        withContext(zeroMotion) {
            val scrollScope =
                object : ScrollScope {
                    override fun scrollBy(pixels: Float): Float {
                        val consumed = state.scrollEngine.consume(pixels)
                        remeasure()
                        return consumed
                    }
                }
            val residual = with(snap) { scrollScope.performFling(initialVelocity) }
            assertEquals(0f, residual, 1e-3f)
        }
    }
}

internal fun noopCircularHardeningRemeasurement(): Remeasurement =
    object : Remeasurement {
        override fun forceRemeasure() = Unit
    }

internal class CircularDeterministicTestClock(
    private val stepNanos: Long,
) : MonotonicFrameClock {
    private var nowNanos: Long = 0L

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        val current = nowNanos
        nowNanos += stepNanos
        return onFrame(current)
    }
}

internal class CircularHardeningPlacementScope(
    override val parentLayoutDirection: LayoutDirection,
) : Placeable.PlacementScope() {
    override val parentWidth: Int = 1038
}

internal class CircularHardeningMeasureScope(
    override val layoutDirection: LayoutDirection,
    override val density: Float,
    override val isLookingAhead: Boolean = false,
) : MeasureScope {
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
                CircularHardeningPlacementScope(layoutDirection).placementBlock()
            }
        }
}

internal fun createCircularAxisMeasureScope(
    layoutDirection: LayoutDirection,
    vertical: Boolean,
    density: Float = 1f,
    parentData: Any? = null,
    mainExtentForIndex: (Int) -> Int,
): LazyLayoutMeasureScope {
    val scope = CircularHardeningMeasureScope(layoutDirection, density)
    return scope.axisScope(vertical, parentData, mainExtentForIndex)
}

internal fun CircularHardeningMeasureScope.axisScope(
    vertical: Boolean,
    parentData: Any? = null,
    mainExtentForIndex: (Int) -> Int,
): LazyLayoutMeasureScope {
    val delegate = this
    return Proxy.newProxyInstance(
        LazyLayoutMeasureScope::class.java.classLoader,
        arrayOf(LazyLayoutMeasureScope::class.java),
    ) { _, method, args ->
        val safeArgs = args ?: emptyArray()
        if (method.name == "compose" && safeArgs.size == 1 && safeArgs[0] is Int) {
            listOf(CircularHardeningMeasurable(mainExtentForIndex(safeArgs[0] as Int), vertical, parentData))
        } else {
            val target = delegate.javaClass.getMethod(method.name, *method.parameterTypes)
            target.invoke(delegate, *safeArgs)
        }
    } as LazyLayoutMeasureScope
}

internal class CircularHardeningMeasurable(
    private val mainExtent: Int,
    private val vertical: Boolean,
    override val parentData: Any? = null,
) : Measurable {
    override fun measure(constraints: Constraints): Placeable {
        val width =
            when {
                constraints.hasFixedWidth -> constraints.maxWidth
                !vertical -> mainExtent.coerceIn(constraints.minWidth, constraints.maxWidth)
                constraints.hasBoundedWidth -> constraints.maxWidth
                else -> constraints.minWidth
            }
        val height =
            when {
                constraints.hasFixedHeight -> constraints.maxHeight
                vertical -> mainExtent.coerceIn(constraints.minHeight, constraints.maxHeight)
                constraints.hasBoundedHeight -> constraints.maxHeight
                else -> constraints.minHeight
            }
        return CircularHardeningPlaceable(width, height, parentData)
    }

    override fun minIntrinsicWidth(height: Int): Int = if (vertical) 0 else mainExtent

    override fun maxIntrinsicWidth(height: Int): Int = if (vertical) 0 else mainExtent

    override fun minIntrinsicHeight(width: Int): Int = if (vertical) mainExtent else 0

    override fun maxIntrinsicHeight(width: Int): Int = if (vertical) mainExtent else 0
}

internal class CircularHardeningPlaceable(
    width: Int,
    height: Int,
    override val parentData: Any? = null,
) : Placeable() {
    var lastPlacedZIndex: Float = Float.NaN
        private set

    init {
        measurementConstraints = Constraints.fixed(width, height)
        measuredSize = IntSize(width, height)
    }

    override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

    override fun placeAt(
        position: IntOffset,
        zIndex: Float,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        lastPlacedZIndex = zIndex
    }
}
