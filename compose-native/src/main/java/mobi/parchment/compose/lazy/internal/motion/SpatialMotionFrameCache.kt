// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.motion

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.geometry.Size
import mobi.parchment.compose.lazy.DirectMotionPolicy
import mobi.parchment.compose.lazy.MutableSpatialPose
import mobi.parchment.compose.lazy.ParchmentCardTransformPolicy
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentMotionTransformScope
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentTransformResult
import mobi.parchment.compose.lazy.internal.core.StateFrameCache
import kotlin.math.abs

private const val HALF_CARD_EXTENT = 0.5f
private const val MIN_LAYER_CAMERA_DISTANCE = 1f
private const val CAMERA_DISTANCE_UNIT_PX = 72f
private const val CAMERA_CLEARANCE_BOUNDS_FACTOR = 1.6f
private const val INITIAL_SPATIAL_CACHE_CAPACITY = 16
private const val MAX_SPATIAL_CACHE_CAPACITY = 128

internal fun readLiveScrollVelocity(state: ParchmentState): Float {
    val tracker = state.scrollEngine.velocityTracker
    return tracker.current(state.isScrollInProgress)
}

internal fun resolveSafeLayerCameraDistance(
    requestedCameraDistance: Float,
    density: Float,
    layerSize: Size,
): Float = resolveSafeLayerCameraDistance(requestedCameraDistance, density, layerSize.width, layerSize.height)

internal fun resolveSafeLayerCameraDistance(
    requestedCameraDistance: Float,
    density: Float,
    layerWidthPx: Float,
    layerHeightPx: Float,
): Float {
    val safeRequested =
        if (requestedCameraDistance.isFinite()) {
            requestedCameraDistance.coerceAtLeast(MIN_LAYER_CAMERA_DISTANCE)
        } else {
            MIN_LAYER_CAMERA_DISTANCE
        }
    val safeDensity = if (density.isFinite() && density > 1f) density else 1f
    val densityScaled = safeRequested * safeDensity
    val safeW = if (layerWidthPx.isFinite() && layerWidthPx > 0f) layerWidthPx else 0f
    val safeH = if (layerHeightPx.isFinite() && layerHeightPx > 0f) layerHeightPx else 0f
    val minSafeForBounds = (maxOf(safeW, safeH) * CAMERA_CLEARANCE_BOUNDS_FACTOR) / CAMERA_DISTANCE_UNIT_PX
    return maxOf(densityScaled, minSafeForBounds)
}

internal fun sanitizeDensity(density: Float): Float = if (density.isFinite() && density > 1f) density else 1f

internal fun encodeSignedDensity(
    density: Float,
    isRtl: Boolean,
): Float {
    val safe = sanitizeDensity(density)
    return if (isRtl) -safe else safe
}

internal fun resolveMotionFrameCache(state: ParchmentState): SpatialMotionFrameCache {
    val existing = state.scrollEngine.motionFrameCache
    if (existing is SpatialMotionFrameCache) return existing
    val created = SpatialMotionFrameCache()
    state.scrollEngine.motionFrameCache = created
    return created
}

internal class SpatialMotionFrameCache : StateFrameCache {
    private var cachedInfo: ParchmentLayoutInfo? = null
    private var cachedVelocity: Float = Float.NaN
    private var count: Int = 0
    private var lastHitSlot: Int = -1
    private var evictionSlot: Int = 0
    private var indices: IntArray = IntArray(INITIAL_SPATIAL_CACHE_CAPACITY)
    private var policies: Array<Any?> = arrayOfNulls(INITIAL_SPATIAL_CACHE_CAPACITY)
    private var signedDensities: FloatArray = FloatArray(INITIAL_SPATIAL_CACHE_CAPACITY)
    private var scopes: Array<ParchmentMotionTransformScope?> = arrayOfNulls(INITIAL_SPATIAL_CACHE_CAPACITY)
    private val reusablePose: MutableSpatialPose = MutableSpatialPose()

    fun evaluateCached(
        info: ParchmentLayoutInfo,
        item: ParchmentItemInfo,
        policy: Any,
        velocity: Float,
        signedDensity: Float,
    ): ParchmentMotionTransformScope {
        if (cachedInfo !== info || cachedVelocity != velocity) {
            clear()
            cachedInfo = info
            cachedVelocity = velocity
        } else {
            val hit = findSlot(item.index, policy, signedDensity)
            if (hit >= 0) {
                lastHitSlot = hit
                return checkNotNull(scopes[hit])
            }
        }
        val slot = ensureSlot()
        val scope = scopes[slot] ?: ParchmentMotionTransformScope().also { scopes[slot] = it }
        reusablePose.density = abs(signedDensity)
        populateSpatialPose(info, item, velocity, reusablePose, isRtl = signedDensity < 0f)
        evaluatePolicyIntoScope(policy, reusablePose, scope)
        indices[slot] = item.index
        policies[slot] = policy
        signedDensities[slot] = signedDensity
        lastHitSlot = slot
        count = maxOf(count, slot + 1)
        return scope
    }

    override fun clear() {
        cachedInfo = null
        cachedVelocity = Float.NaN
        policies.fill(null, 0, count)
        count = 0
        evictionSlot = 0
        lastHitSlot = -1
    }

    private fun findSlot(
        index: Int,
        policy: Any,
        density: Float,
    ): Int {
        val direct = index - indices[0]
        return when {
            matches(lastHitSlot, index, policy, density) -> lastHitSlot
            matches(direct, index, policy, density) -> direct
            else -> {
                var slot = 0
                while (slot < count && !matches(slot, index, policy, density)) slot++
                if (slot < count) slot else -1
            }
        }
    }

    private fun matches(
        slot: Int,
        index: Int,
        policy: Any,
        density: Float,
    ): Boolean =
        slot in 0 until count &&
            indices[slot] == index &&
            policies[slot] === policy &&
            signedDensities[slot] == density

    private fun ensureSlot(): Int {
        if (count == MAX_SPATIAL_CACHE_CAPACITY) {
            val slot = evictionSlot
            evictionSlot = (evictionSlot + 1) % MAX_SPATIAL_CACHE_CAPACITY
            return slot
        }
        val slot = count
        if (slot >= indices.size) {
            val nextSize = indices.size * 2
            indices = indices.copyOf(nextSize)
            policies = policies.copyOf(nextSize)
            signedDensities = signedDensities.copyOf(nextSize)
            scopes = scopes.copyOf(nextSize)
        }
        return slot
    }
}

internal fun populateSpatialPose(
    info: ParchmentLayoutInfo,
    item: ParchmentItemInfo,
    velocityPxPerSec: Float,
    target: MutableSpatialPose,
    isRtl: Boolean = false,
) {
    val vertical = info.orientation == Orientation.Vertical
    val itemStart = if (vertical) item.offset.y else item.offset.x
    val itemExtent = if (vertical) item.size.height else item.size.width
    val viewportExtent = if (vertical) info.viewportSize.height else info.viewportSize.width
    val safeViewport = viewportExtent.coerceAtLeast(1)
    val safeExtent = itemExtent.coerceAtLeast(1)
    val axis = info.axisConfig
    val padding = axis.physicalMainPadding(isRtl)
    val totalPad = padding.x.toLong() + padding.y
    val paddedExtent = (safeViewport - totalPad).coerceAtLeast(1L).toInt()
    val viewportCenter =
        if (totalPad < safeViewport) {
            padding.x.toFloat() + paddedExtent.toFloat() * HALF_CARD_EXTENT
        } else {
            safeViewport.toFloat() * HALF_CARD_EXTENT
        }
    val halfPadded = maxOf(paddedExtent.toFloat() * HALF_CARD_EXTENT, 1f)
    val centerDistance = itemStart.toFloat() + safeExtent.toFloat() * HALF_CARD_EXTENT - viewportCenter
    val progress = (centerDistance / halfPadded).coerceIn(-1f, 1f)
    val overlapStart = maxOf(itemStart, if (axis.clipToPadding) padding.x else 0)
    val end = viewportExtent - if (axis.clipToPadding) padding.y else 0
    val overlapEnd = minOf(itemStart.toLong() + itemExtent, end.toLong())
    val visiblePixels = (overlapEnd - overlapStart).coerceAtLeast(0L)
    target.itemIndex = item.index
    target.centerDistancePx = centerDistance
    target.normalizedProgress = progress
    target.visibleFraction = (visiblePixels.toFloat() / safeExtent.toFloat()).coerceIn(0f, 1f)
    target.viewportExtentPx = paddedExtent
    target.reducedMotion = false
    target.orientation = info.orientation
    target.itemExtentPx = itemExtent.coerceAtLeast(0)
    target.scrollVelocityPxPerSecond = if (velocityPxPerSec.isFinite()) velocityPxPerSec else 0f
    target.isRtl = isRtl
    target.reverseLayout = info.reverseLayout
}

internal fun evaluatePolicyIntoScope(
    policy: Any,
    pose: MutableSpatialPose,
    target: ParchmentMotionTransformScope,
) {
    target.reset()
    if (policy is DirectMotionPolicy) {
        with(policy) { target.evaluateDirect(pose) }
        return
    }
    val immutablePose = ParchmentMotionPose(pose)
    when (policy) {
        is ParchmentSpatialMotionPolicy -> with(policy) { target.evaluate(immutablePose) }
        is ParchmentCardTransformPolicy -> target.copyFrom(policy.evaluate(immutablePose))
    }
}

internal fun ParchmentMotionTransformScope.copyFrom(result: ParchmentTransformResult) {
    scaleX = result.scaleX
    scaleY = result.scaleY
    alpha = result.alpha
    zIndex = result.zIndex
    translationX = result.translationX
    translationY = result.translationY
    rotationX = result.rotationX
    rotationY = result.rotationY
    rotationZ = result.rotationZ
    cameraDistance = result.cameraDistance
    transformOrigin = result.transformOrigin
    shadowElevation = result.shadowElevation
    clip = result.clip
    dimAlpha = result.dimAlpha
    specularIntensity = result.specularIntensity
    visible = result.visible
}
