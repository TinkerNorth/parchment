// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import mobi.parchment.compose.lazy.MutableSpatialPose
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentMotionTransformScope
import mobi.parchment.compose.lazy.ParchmentProjectedBounds
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentTransformResult
import mobi.parchment.compose.lazy.internal.motion.CardTransformNode
import mobi.parchment.compose.lazy.internal.motion.SpatialMotionFrameCache
import mobi.parchment.compose.lazy.internal.motion.evaluatePolicyIntoScope
import mobi.parchment.compose.lazy.internal.motion.populateSpatialPose
import mobi.parchment.compose.lazy.internal.motion.resolveMotionFrameCache
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.fakeMeasurableFor
import mobi.parchment.compose.lazy.testing.minimumAllocatedBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

internal class SpatialMotionAllocationTest {
    private val item = ParchmentItemInfo(0, 1L, IntOffset(42, 0), IntSize(160, 100))
    private val info = ParchmentLayoutInfo(listOf(item), 0, 320, 1, IntSize(320, 100), Orientation.Horizontal)

    @Test
    fun overscanAndFarCandidateEdgesStayInRangeNearTheIntegerLimit() {
        assertTrue(ParchmentProjectedBounds.isAdmittedCandidate(0, 1, 300, Int.MAX_VALUE))
        assertTrue(ParchmentProjectedBounds.isAdmittedCandidate(Int.MAX_VALUE - 1, 50, Int.MAX_VALUE, 0))
    }

    @Test
    fun farEdgePoseClipsBeforeNarrowingTheOverlapToPixels() {
        val pose = ParchmentMotionPose.computeForBounds(0, Int.MAX_VALUE - 1, 50, Int.MAX_VALUE)
        assertEquals(1f / 50f, pose.visibleFraction, 0f)
    }

    @Test
    fun publicProjectionAllocatesOnlyTheReturnedBounds() {
        val transform = ParchmentTransformResult.Identity.withRotation(15f, 35f, 18f)
        var result: ParchmentProjectedBounds? = null
        val bounds =
            minimumAllocatedBytes(4096) {
                result = ParchmentProjectedBounds(it.toFloat(), 0f, 4f, 8f)
            }
        val publicProjection =
            minimumAllocatedBytes(4096) {
                result = ParchmentProjectedBounds.project(it.toFloat(), 0f, 4f, 8f, transform)
            }
        assertTrue(requireNotNull(result).left > 4000f)
        assertEquals(bounds, publicProjection)
    }

    @Test
    fun asymmetricClipEdgesMirrorAcrossHorizontalRtlAndReverseLayouts() {
        val scope = ParchmentMotionTransformScope()
        for (rtl in listOf(false, true)) {
            for (reverse in listOf(false, true)) {
                val axis = ParchmentAxisConfig(Orientation.Horizontal, reverse, 80, 20, clipToPadding = true)
                val layout = ParchmentLayoutInfo(listOf(item), 0, 320, 1, info.viewportSize, axis)
                val mirrored = rtl xor reverse
                val fraction = if (mirrored) 1f else 122f / 160f
                val pose = checkNotNull(ParchmentMotionPose.compute(layout, 0, isRtl = rtl))
                assertEquals(fraction, pose.visibleFraction, 0f)
                val density = if (rtl) -1f else 1f
                val size = Size(80f, 100f)
                val start =
                    ParchmentProjectedBounds.isScopeVisibleAfterProjection(
                        Offset.Zero,
                        size,
                        scope,
                        density,
                        layout,
                    )
                val end =
                    ParchmentProjectedBounds.isScopeVisibleAfterProjection(
                        Offset(240f, 0f),
                        size,
                        scope,
                        density,
                        layout,
                    )
                assertEquals(mirrored, start)
                assertEquals(!mirrored, end)
            }
        }
    }

    @Test
    fun customPolicyReceivesOneImmutablePosePerEvaluation() {
        var latest: ParchmentMotionPose? = null
        val policy = ParchmentSpatialMotionPolicy { pose -> latest = pose }
        val pose = MutableSpatialPose()
        val scope = ParchmentMotionTransformScope()
        val bytesPerPose =
            minimumAllocatedBytes(4096) {
                latest = ParchmentMotionPose(it, 0f, 0f, 1f, 400, false)
            }
        val actual =
            minimumAllocatedBytes(4096) {
                populateSpatialPose(info, item, it.toFloat(), pose, isRtl = true)
                evaluatePolicyIntoScope(policy, pose, scope)
            }
        assertTrue("Allocation counter must detect a fresh immutable pose", bytesPerPose > 0)
        assertEquals(bytesPerPose, actual)
        assertEquals(4095f, requireNotNull(latest).scrollVelocityPxPerSecond, 0f)
        assertTrue(requireNotNull(latest).isRtl)
    }

    @Test
    fun warmedCullingPlacementReusesItsProjectionAndLayerBlock() {
        assertAllocationFree(ParchmentMotionPresets.coverFlow3D(), cull = true)
        assertAllocationFree(ParchmentMotionPresets.cylindricalWheel(), cull = true)
        assertAllocationFree(ParchmentMotionPresets.cardCube(), cull = true)
        assertAllocationFree(ParchmentMotionPresets.bookFlip(), cull = true)
        assertAllocationFree(ParchmentMotionPresets.accordionFold(), cull = true)
        assertAllocationFree(ParchmentMotionPresets.helixDepthWheel(), cull = true)
        assertAllocationFree(ParchmentMotionPresets.cardDeckStack(), cull = true)
    }

    @Test
    fun directLayerPresetsAlsoSupportAllocationFreeCulling() {
        assertAllocationFree(ParchmentMotionPresets.coverFlow(), cull = true)
        assertAllocationFree(ParchmentMotionPresets.arcPath(300f), cull = true)
        assertAllocationFree(ParchmentMotionPresets.stackedCards(), cull = true)
    }

    @Test
    fun deferredPlacementReusesItsLayerBlock() {
        assertAllocationFree(ParchmentMotionPresets.cardCube(), cull = false)
    }

    private fun assertAllocationFree(
        policy: Any,
        cull: Boolean,
    ) {
        val state = ParchmentState()
        state.applyMeasureResult(info, 0, 0, null)
        val node = CardTransformNode(state, 0, policy, 0, cullOffscreen = cull)
        val placed = FakePlaceable(160, 100)
        val measurable = fakeMeasurableFor(placed)
        val layer = GraphicsLayerScope()
        val result = with(node) { FakeMeasureScope().measure(measurable, Constraints.fixed(160, 100)) }
        val cache = resolveMotionFrameCache(state)
        val allocated =
            minimumAllocatedBytes(4096) {
                cache.clear()
                result.placeChildren()
                checkNotNull(placed.layerBlock).invoke(layer)
            }
        assertTrue(placed.placeCount > 0)
        assertEquals(policy.javaClass.simpleName, 0L, allocated)
    }

    @Test
    fun cacheBoundsGrowthKeepsRecentHitsAndInvalidatesOnVelocityOrDensityChange() {
        val cache = SpatialMotionFrameCache()
        var count = 0
        val policy = ParchmentSpatialMotionPolicy { count++ }
        val scopes = HashSet<ParchmentMotionTransformScope>()
        for (index in 0 until 1024) {
            val next = ParchmentItemInfo(index, index.toLong(), item.offset, item.size)
            val scope = cache.evaluateCached(info, next, policy, 0f, 1f)
            scopes.add(scope)
            assertSame(scope, cache.evaluateCached(info, next, policy, 0f, 1f))
        }
        assertEquals(1024, count)
        assertTrue("Unexpected retained scopes: ${scopes.size}", scopes.size <= 128)
        val ltr = cache.evaluateCached(info, item, policy, 1f, 1f)
        val rtl = cache.evaluateCached(info, item, policy, 1f, -1f)
        assertNotSame(ltr, rtl)
        assertSame(ltr, cache.evaluateCached(info, item, policy, 1f, 1f))
        cache.clear()
        cache.evaluateCached(info, item, policy, 1f, 1f)
        assertEquals(1027, count)
    }
}
