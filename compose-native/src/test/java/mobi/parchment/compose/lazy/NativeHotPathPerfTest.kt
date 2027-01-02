// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.RulerScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.internal.core.AnimationFrameContext
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.MeasuredTilePlacement
import mobi.parchment.compose.lazy.internal.core.ParchmentItemAnimator
import mobi.parchment.compose.lazy.internal.core.ParchmentPrefetcher
import mobi.parchment.compose.lazy.internal.core.PrefetchWindow
import mobi.parchment.compose.lazy.internal.core.VisibleItemAnimationInput
import mobi.parchment.compose.lazy.internal.layout.ListMeasuredRow
import mobi.parchment.compose.lazy.internal.layout.placeListRows
import mobi.parchment.compose.lazy.internal.motion.CardTransformNode
import mobi.parchment.compose.lazy.internal.motion.DirectLayerTransformPolicy
import mobi.parchment.compose.lazy.internal.motion.applyScopeToLayer
import mobi.parchment.engine.GridSpanEngine
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

public class NativeHotPathPerfTest {
    @Test
    public fun transformResultFlattenedFieldsAndPresetDirectParity() {
        val built =
            ParchmentTransformResult.Identity
                .withScale(-2f, 0.75f)
                .withAlpha(1.5f)
                .withZIndex(3f)
                .withTranslation(12f, -8f)
                .withRotation(10f, -20f, 5f)
                .withCameraDistance(0.25f)
        assertEquals(0f, built.scaleX, 0f)
        assertEquals(0.75f, built.scaleY, 0f)
        assertEquals(1f, built.alpha, 0f)
        assertEquals(3f, built.zIndex, 0f)
        assertEquals(12f, built.translationX, 0f)
        assertEquals(-8f, built.translationY, 0f)
        assertEquals(10f, built.rotationX, 0f)
        assertEquals(-20f, built.rotationY, 0f)
        assertEquals(5f, built.rotationZ, 0f)
        assertEquals(1f, built.cameraDistance, 0f)

        val duplicate =
            ParchmentTransformResult.Identity
                .withScale(0f, 0.75f)
                .withAlpha(1f)
                .withZIndex(3f)
                .withTranslation(12f, -8f)
                .withRotation(10f, -20f, 5f)
                .withCameraDistance(1f)
        assertEquals(built, duplicate)
        assertEquals(built.hashCode(), duplicate.hashCode())
        assertEquals(built.toString(), duplicate.toString())

        val presets =
            listOf(
                ParchmentMotionPresets.arcPath(arcRadiusPx = 400f, maxRotationDeg = 18f),
                ParchmentMotionPresets.coverFlow(maxRotationYDeg = 35f, minScale = 0.8f, minAlpha = 0.5f),
                ParchmentMotionPresets.stackedCards(visibleDepth = 4, scaleStep = 0.06f, offsetStepPx = 24f),
            )
        val poses =
            listOf(
                ParchmentMotionPose(0, -120f, -0.6f, 0.7f, 400, reducedMotion = false),
                ParchmentMotionPose(1, 0f, 0f, 1f, 400, reducedMotion = false),
                ParchmentMotionPose(2, 100f, 0.5f, 0.8f, 400, reducedMotion = false),
            )
        for (policy in presets) {
            assertTrue(policy is DirectLayerTransformPolicy)
            val direct = policy as DirectLayerTransformPolicy
            for (pose in poses) {
                val expected = policy.evaluate(pose)
                val layer = GraphicsLayerScope()
                val scratch = MutableSpatialPose()
                scratch.centerDistancePx = pose.centerDistancePx
                scratch.normalizedProgress = pose.normalizedProgress
                val transform = ParchmentMotionTransformScope()
                with(direct) { transform.evaluateDirect(scratch) }
                applyScopeToLayer(layer, transform)
                assertEquals(expected.zIndex, transform.zIndex, 0f)
                assertLayerMatchesResult(expected, layer)
            }
        }
    }

    @Test
    public fun projectedBoundsUnrolledCornersMatchMatrixOracleAcrossRotations() {
        val transforms =
            listOf(
                ParchmentTransformResult.Identity.withScale(0.8f, 1.2f).withTranslation(15f, -25f),
                ParchmentTransformResult.Identity.withRotation(rotationX = 25f).withCameraDistance(10f),
                ParchmentTransformResult.Identity.withRotation(rotationY = -35f).withCameraDistance(12f),
                ParchmentTransformResult.Identity.withRotation(rotationZ = 18f),
                ParchmentTransformResult.Identity
                    .withScale(0.85f, 0.9f)
                    .withTranslation(-12f, 34f)
                    .withRotation(rotationX = 20f, rotationY = -30f, rotationZ = 15f)
                    .withCameraDistance(10f),
            )
        for (transform in transforms) {
            val actual = ParchmentProjectedBounds.project(40f, 60f, 200f, 120f, transform)
            val expected = projectReferenceOracle(40f, 60f, 200f, 120f, transform)
            assertEquals(expected.left, actual.left, 1e-3f)
            assertEquals(expected.top, actual.top, 1e-3f)
            assertEquals(expected.right, actual.right, 1e-3f)
            assertEquals(expected.bottom, actual.bottom, 1e-3f)
        }
        val offscreen = ParchmentTransformResult.Identity.withTranslation(translationY = 900f)
        val offscreenBounds = ParchmentProjectedBounds.project(0f, 0f, 100f, 100f, offscreen)
        assertFalse(ParchmentProjectedBounds.isVisibleAfterProjection(offscreenBounds, 400f, 400f, offscreen.alpha))
    }

    @Test
    public fun cardTransformNodeDefersLayoutInfoReadsWhenNotCulling() {
        val state = ParchmentState()
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(0, 1L, IntOffset(0, 200), IntSize(200, 100))),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 5,
                viewportSize = IntSize(200, 400),
                orientation = Orientation.Vertical,
            )
        state.applyMeasureResult(info, firstIndex = 0, firstOffset = 0, nextAnchor = null)

        val coverFlow = ParchmentMotionPresets.coverFlow(maxRotationYDeg = 30f, minScale = 0.8f, minAlpha = 0.5f)
        val node = CardTransformNode(state, itemIndex = 0, policy = coverFlow, 0, cullOffscreen = false)
        val placeable = RecordingHotPathPlaceable(200, 100)
        val measureScope = FakeHotPathMeasureScope()
        val result = with(node) { measureScope.measure(RecordingHotPathMeasurable(placeable), Constraints()) }

        val placementReads = ArrayList<Any>()
        Snapshot.observe(readObserver = { placementReads += it }) { result.placeChildren() }
        assertEquals("Placement must not read state.layoutInfo when !cullOffscreen", 0, placementReads.size)
        assertNotNull("placeWithLayer block should be recorded", placeable.lastLayerBlock)

        val layerReads = ArrayList<Any>()
        val scope = GraphicsLayerScope()
        val recordedLayerBlock = requireNotNull(placeable.lastLayerBlock)
        Snapshot.observe(readObserver = { layerReads += it }) { recordedLayerBlock.invoke(scope) }
        assertTrue("Layer block must read state.layoutInfo", layerReads.isNotEmpty())
        val expected = coverFlow.evaluate(ParchmentMotionPose.computeForBounds(0, 200, 100, 400))
        assertLayerMatchesResult(expected, scope)

        val cullPolicy = ParchmentCardTransformPolicy { ParchmentTransformResult.Identity.withTranslation(0f, 5_000f) }
        val cullNode = CardTransformNode(state, itemIndex = 0, policy = cullPolicy, 0, cullOffscreen = true)
        val culledPlaceable = RecordingHotPathPlaceable(200, 100)
        val cullMeasurable = RecordingHotPathMeasurable(culledPlaceable)
        val cullResult = with(cullNode) { measureScope.measure(cullMeasurable, Constraints()) }
        cullResult.placeChildren()
        assertEquals(0, culledPlaceable.placeCount)
        assertNull(culledPlaceable.lastLayerBlock)
    }

    @Test
    public fun gestureAccessibilityActionsObserveTotalCountWithoutLayoutInfoReads() {
        val state = ParchmentState()
        val gestureState = ParchmentItemGestureState(state)
        val config = ParchmentItemGestureConfig(dragEnabled = true)
        val callbacks = ParchmentItemGestureCallbacks(onMove = { _, _ -> })
        state.applyMeasureResult(syntheticVerticalInfo(scrollOffset = 0L, totalCount = 10), 0, 0, null)

        val observedReads = LinkedHashSet<Any>()
        val actions =
            Snapshot.observe(readObserver = { observedReads += it }) {
                buildGestureAccessibilityActions(1L, index = 2, gestureState, config, callbacks)
            }
        assertEquals(2, actions.size)
        assertTrue(observedReads.isNotEmpty())

        var invalidated = false
        val handle =
            Snapshot.registerApplyObserver { changed, _ ->
                if (changed.any { it in observedReads }) invalidated = true
            }
        try {
            Snapshot.withMutableSnapshot {
                state.applyMeasureResult(syntheticVerticalInfo(scrollOffset = 48L, totalCount = 10), 0, 48, null)
            }
            assertFalse("Scrolling with unchanged totalItemsCount must not invalidate semantics", invalidated)

            Snapshot.withMutableSnapshot {
                state.applyMeasureResult(syntheticVerticalInfo(scrollOffset = 48L, totalCount = 11), 0, 48, null)
            }
            assertTrue("Changing totalItemsCount must invalidate semantics readers", invalidated)
        } finally {
            handle.dispose()
        }
    }

    @Test
    public fun itemAnimatorLongMapSwapAndFastPathPlacementAvoidFrameRevisionReads() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val animator = ParchmentItemAnimator(scope, graphicsContext = null)
            assertFalse(animator.hasActiveAnimations)

            val primary = RecordingHotPathPlaceable(100, 50)
            val extra = RecordingHotPathPlaceable(40, 20)
            val placementScope = FakeHotPathPlacementScope()
            val fastReads = ArrayList<Any>()
            Snapshot.observe(readObserver = { fastReads += it }) {
                with(placementScope) {
                    LayoutPlacementCore.placeAnimatedItems(
                        this,
                        listOf(MeasuredTilePlacement(1L, primary, IntOffset(10, 20), listOf(extra))),
                        animator,
                    )
                    placeListRows(
                        listOf(ListMeasuredRow(0, 1L, primary, IntOffset(30, 40), zIndex = 2f, listOf(extra))),
                        animator,
                    )
                }
            }
            assertEquals("Fast path must skip reading frameRevision when idle", 0, fastReads.size)
            assertEquals(2, primary.placeCount)
            assertEquals(2, extra.placeCount)
            assertEquals(IntOffset(30, 40), primary.lastOffset)
            assertEquals(2f, primary.lastZIndex, 0f)
            assertNull(primary.lastLayerBlock)

            val spec = ParchmentItemAnimationSpec(tween(100), tween(100), tween(100))
            val frame1 = AnimationFrameContext(0L, IntOffset.Zero, false) { it == 10L || it == 20L }
            animator.prepareFrame(
                listOf(
                    VisibleItemAnimationInput(10L, IntOffset(0, 0), IntSize(100, 50), spec),
                    VisibleItemAnimationInput(20L, IntOffset(0, 60), IntSize(100, 50), spec),
                ),
                frame1,
            )
            assertTrue(animator.hasActiveAnimations)

            val frame2 = AnimationFrameContext(20L, IntOffset(0, -20), false) { it == 20L }
            animator.prepareFrame(
                listOf(VisibleItemAnimationInput(20L, IntOffset(0, 40), IntSize(100, 50), spec)),
                frame2,
            )
            assertEquals(IntOffset(0, -20), animator.lastRemovedStartOffset)
            assertEquals(IntOffset(0, 40), animator.placementFor(20L, IntOffset(0, 40)).offset)
            animator.releaseAll()
            assertFalse(animator.hasActiveAnimations)
        } finally {
            scope.cancel()
        }
    }

    @Test
    public fun listExtentSurfaceAppendItemsPreservesMeasuredHeightsAndMatchesRebuild() {
        val incremental = ListExtentSurface(itemCount = 10, spacingPx = 8, provider = null, true, defaultExtentPx = 60)
        assertTrue(incremental.observeMeasured(0, 140))
        assertTrue(incremental.observeMeasured(3, 95))
        assertTrue(incremental.observeMeasured(7, 210))
        assertTrue(incremental.observeMeasured(9, 44))

        assertTrue(incremental.canInsertItemsBeforeTail(0, 5))
        incremental.insertItemsBeforeTail(0, 5)
        assertEquals(15, incremental.itemCount)
        assertTrue(incremental.observeMeasured(12, 180))

        incremental.insertItemsBeforeTail(0, 85)
        assertEquals(100, incremental.itemCount)

        val rebuilt = ListExtentSurface(itemCount = 100, spacingPx = 8, provider = null, true, defaultExtentPx = 60)
        assertTrue(rebuilt.observeMeasured(0, 140))
        assertTrue(rebuilt.observeMeasured(3, 95))
        assertTrue(rebuilt.observeMeasured(7, 210))
        assertTrue(rebuilt.observeMeasured(9, 44))
        assertTrue(rebuilt.observeMeasured(12, 180))

        assertEquals(rebuilt.totalContentExtent(), incremental.totalContentExtent())
        for (idx in intArrayOf(0, 1, 3, 4, 7, 9, 10, 12, 13, 15, 50, 99, 100)) {
            assertEquals("startOf($idx)", rebuilt.startOf(idx), incremental.startOf(idx))
        }
        assertEquals(140, incremental.extentOf(0))
        assertEquals(210, incremental.extentOf(7))
        assertEquals(180, incremental.extentOf(12))
        assertEquals(60, incremental.extentOf(99))

        val prefixProvider =
            object : ParchmentItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    vertical: Boolean,
                ): Int = 50

                override fun getItemExtentPrefix(
                    count: Int,
                    vertical: Boolean,
                ): Long = count.toLong() * 50L
            }
        val prefixSurface = ListExtentSurface(itemCount = 10, spacingPx = 4, provider = prefixProvider, vertical = true)
        assertTrue(prefixSurface.observeMeasured(2, 120))
        assertTrue(prefixSurface.canInsertItemsBeforeTail(0, 40))
        prefixSurface.insertItemsBeforeTail(0, 40)
        assertEquals(50, prefixSurface.itemCount)
        assertEquals(120, prefixSurface.extentOf(2))
        assertEquals(50L * 54L + 70L - 4L, prefixSurface.totalContentExtent())
    }

    @Test
    public fun gridSpanSurfaceAppendPreservationAndClosedFormLaneGeometry() {
        val lookup = GridSpanSizeLookup { pos, lanes -> if (pos % 5 == 0) lanes else 1 }
        val spanLookup =
            object : GridSpanEngine.SpanLookup {
                override fun getSpanSize(
                    position: Int,
                    laneCount: Int,
                ): Int = lookup.getSpanSize(position, laneCount)

                override fun getHingeSpanPolicy(
                    position: Int,
                    laneCount: Int,
                ): Int = GridSpanEngine.HINGE_SPAN_ACROSS
            }
        val surface = GridSpanEngine.fixed(223, 7, 4, spanLookup)
        assertEquals(4, surface.laneCount())
        assertEquals(223, surface.laneLeft(3) + surface.spanWidth(3, 1))
        for (lane in 0 until 3) {
            assertEquals(surface.laneLeft(lane) + surface.spanWidth(lane, 1) + 7, surface.laneLeft(lane + 1))
        }
        assertEquals(223, surface.spanWidth(0, 4))

        val bands10 = surface.bandCount(10)
        val bandSurface = ListExtentSurface(bands10, spacingPx = 6, provider = null, vertical = true, 80)
        assertTrue(bandSurface.observeMeasured(0, 150))
        assertTrue(bandSurface.observeMeasured(1, 110))

        val bands50 = surface.bandCount(50)
        assertTrue(bands50 > bands10)
        bandSurface.insertItemsBeforeTail(0, bands50 - bands10)
        assertEquals(bands50, bandSurface.itemCount)
        assertEquals(150, bandSurface.extentOf(0))
        assertEquals(110, bandSurface.extentOf(1))
        assertEquals(0, surface.band(0))
        assertEquals(1, surface.band(1))
        assertEquals(2, surface.band(5))
        assertEquals(5, surface.firstInBand(2, 50))
    }

    @Test
    public fun prefetcherFastPathsEmptyCancelSuppressesUnchangedRangeAndEvictsHandles() {
        val prefetcher = ParchmentPrefetcher()
        var notifications = 0
        var lastEntered = IntArray(0)
        var lastExited = IntArray(0)
        var lastRange = ParchmentWorkingRange.Empty
        val config =
            ParchmentPrefetchConfig(
                lookaheadCount = 3,
                workingRangeObserver = { entered, exited, range ->
                    notifications++
                    lastEntered = entered.sortedArray()
                    lastExited = exited.sortedArray()
                    lastRange = range
                },
            )

        // Empty-map fast path on scrollDelta == 0L and repeated cancelAll().
        prefetcher.update(PrefetchWindow(0L, firstVisible = 0, lastVisible = 4, itemCount = 20), config) { null }
        prefetcher.cancelAll()
        assertEquals(0, notifications)
        assertEquals(0, prefetcher.activeHandleCount)

        // Initial forward scroll schedules 5, 6, 7.
        prefetcher.update(PrefetchWindow(24L, firstVisible = 0, lastVisible = 4, itemCount = 20), config) { null }
        assertEquals(1, notifications)
        assertEquals(3, prefetcher.activeHandleCount)
        assertArrayEquals(intArrayOf(5, 6, 7), lastEntered)
        val stableRange = prefetcher.currentWorkingRange
        assertEquals(ParchmentWorkingRange(5, 7, 1), stableRange)

        // Same visible window with continued forward scroll must suppress emission and reuse working range instance.
        prefetcher.update(PrefetchWindow(12L, firstVisible = 0, lastVisible = 4, itemCount = 20), config) { null }
        assertEquals(1, notifications)
        assertSame(stableRange, prefetcher.currentWorkingRange)

        // Stationary update after index 5 enters viewport evicts handle 5 via MutableIntObjectMap.
        prefetcher.update(PrefetchWindow(0L, firstVisible = 1, lastVisible = 5, itemCount = 20), config) { null }
        assertEquals(2, notifications)
        assertEquals(2, prefetcher.activeHandleCount)
        assertArrayEquals(intArrayOf(), lastEntered)
        assertArrayEquals(intArrayOf(5), lastExited)
        assertEquals(ParchmentWorkingRange(6, 7, 1), lastRange)
    }
}

private fun assertLayerMatchesResult(
    expected: ParchmentTransformResult,
    actual: GraphicsLayerScope,
) {
    assertEquals(expected.scaleX, actual.scaleX, 1e-5f)
    assertEquals(expected.scaleY, actual.scaleY, 1e-5f)
    assertEquals(expected.alpha, actual.alpha, 1e-5f)
    assertEquals(expected.translationX, actual.translationX, 1e-4f)
    assertEquals(expected.translationY, actual.translationY, 1e-4f)
    assertEquals(expected.rotationX, actual.rotationX, 1e-4f)
    assertEquals(expected.rotationY, actual.rotationY, 1e-4f)
    assertEquals(expected.rotationZ, actual.rotationZ, 1e-4f)
    assertEquals(expected.cameraDistance, actual.cameraDistance, 1e-4f)
}

private fun projectReferenceOracle(
    itemLeft: Float,
    itemTop: Float,
    itemWidth: Float,
    itemHeight: Float,
    transform: ParchmentTransformResult,
): ParchmentProjectedBounds {
    val halfW = itemWidth * 0.5f
    val halfH = itemHeight * 0.5f
    val cx = itemLeft + halfW
    val cy = itemTop + halfH
    val degToRad = (PI / 180.0).toFloat()
    val cosX = cos(transform.rotationX * degToRad)
    val sinX = sin(transform.rotationX * degToRad)
    val cosY = cos(transform.rotationY * degToRad)
    val sinY = sin(transform.rotationY * degToRad)
    val cosZ = cos(transform.rotationZ * degToRad)
    val sinZ = sin(transform.rotationZ * degToRad)
    val cameraZ = max(transform.cameraDistance, 1f) * 72f
    val corners = arrayOf(-halfW to -halfH, halfW to -halfH, halfW to halfH, -halfW to halfH)
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    for ((lx, ly) in corners) {
        val sx = lx * transform.scaleX
        val sy = ly * transform.scaleY
        val y1 = sy * cosX
        val z1 = sy * sinX
        val x2 = sx * cosY + z1 * sinY
        val z2 = -sx * sinY + z1 * cosY
        val x3 = x2 * cosZ - y1 * sinZ
        val y3 = x2 * sinZ + y1 * cosZ
        val denom = max(0.05f, 1f - z2 / cameraZ)
        val px = cx + x3 / denom + transform.translationX
        val py = cy + y3 / denom + transform.translationY
        minX = min(minX, px)
        minY = min(minY, py)
        maxX = max(maxX, px)
        maxY = max(maxY, py)
    }
    return ParchmentProjectedBounds(minX, minY, maxX, maxY)
}

private fun syntheticVerticalInfo(
    scrollOffset: Long,
    totalCount: Int,
): ParchmentLayoutInfo =
    ParchmentLayoutInfo(
        visibleItemsInfo = listOf(ParchmentItemInfo(0, 1L, IntOffset(0, -scrollOffset.toInt()), IntSize(200, 100))),
        viewportStartOffset = scrollOffset,
        viewportEndOffset = scrollOffset + 400L,
        totalItemsCount = totalCount,
        viewportSize = IntSize(200, 400),
        orientation = Orientation.Vertical,
    )

internal class RecordingHotPathPlaceable(
    width: Int,
    height: Int,
) : Placeable() {
    var placeCount: Int = 0
        private set
    var lastOffset: IntOffset = IntOffset.Zero
        private set
    var lastZIndex: Float = 0f
        private set
    var lastLayerBlock: (GraphicsLayerScope.() -> Unit)? = null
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
        placeCount++
        lastOffset = position
        lastZIndex = zIndex
        lastLayerBlock = layerBlock
    }
}

internal class RecordingHotPathMeasurable(
    private val placeable: RecordingHotPathPlaceable,
) : Measurable {
    override val parentData: Any? = null

    override fun measure(constraints: Constraints): Placeable = placeable

    override fun minIntrinsicWidth(height: Int): Int = placeable.width

    override fun maxIntrinsicWidth(height: Int): Int = placeable.width

    override fun minIntrinsicHeight(width: Int): Int = placeable.height

    override fun maxIntrinsicHeight(width: Int): Int = placeable.height
}

private class FakeHotPathPlacementScope : Placeable.PlacementScope() {
    override val parentWidth: Int = 400
    override val parentLayoutDirection: LayoutDirection = LayoutDirection.Ltr
}

private class FakeHotPathMeasureScope : MeasureScope {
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
                FakeHotPathPlacementScope().placementBlock()
            }
        }
}
