// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.internal.core.StateFrameCache
import mobi.parchment.compose.lazy.internal.motion.CardSurfaceDrawElement
import kotlin.math.abs

private const val HASH_MULTIPLIER = 31
private const val HALF_CARD_EXTENT = 0.5f
private const val MIN_LAYER_CAMERA_DISTANCE = 1f
private const val CAMERA_DISTANCE_UNIT_PX = 72f
private const val CAMERA_CLEARANCE_BOUNDS_FACTOR = 1.6f
private const val INITIAL_SPATIAL_CACHE_CAPACITY = 16
internal const val FOCUS_Z_INDEX_BOOST: Float = 50f

/**
 * Applies a [ParchmentCardTransformPolicy] to an item inside its graphics layer and z-order during
 * placement without recomposing item content. Cuts cleanly to [ParchmentTransformResult.Identity]
 * when `MotionDurationScale == 0f`.
 *
 * When [cullOffscreen] is `true`, items whose projected 3D bounds via [ParchmentProjectedBounds]
 * lie completely outside the viewport (or evaluate to `alpha <= 0f`) skip layer placement cleanly.
 */
public fun Modifier.parchmentCardTransform(
    state: ParchmentState,
    itemIndex: Int,
    policy: ParchmentCardTransformPolicy,
    candidateOverscanPx: Int = 0,
    cullOffscreen: Boolean = false,
): Modifier {
    require(candidateOverscanPx >= 0) { "candidateOverscanPx must be nonnegative." }
    val transform = this.then(CardTransformElement(state, itemIndex, policy, candidateOverscanPx, cullOffscreen))
    return if (policy is DirectLayerTransformPolicy) {
        transform
    } else {
        transform.then(CardSurfaceDrawElement(state, itemIndex, policy))
    }
}

internal class CardTransformElement(
    val state: ParchmentState,
    val itemIndex: Int,
    val policy: Any,
    val candidateOverscanPx: Int,
    val cullOffscreen: Boolean,
    val clipShape: Shape? = null,
) : ModifierNodeElement<CardTransformNode>() {
    override fun create(): CardTransformNode =
        CardTransformNode(
            state,
            itemIndex,
            policy,
            candidateOverscanPx,
            cullOffscreen,
            clipShape,
        )

    override fun update(node: CardTransformNode) {
        node.clipShape = clipShape
        node.updateTarget(state, itemIndex, policy, candidateOverscanPx, cullOffscreen)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentCardTransform"
        properties["itemIndex"] = itemIndex
        properties["policy"] = policy
        properties["candidateOverscanPx"] = candidateOverscanPx
        properties["cullOffscreen"] = cullOffscreen
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CardTransformElement) return false
        val targetMatch = state == other.state && itemIndex == other.itemIndex && policy == other.policy
        return targetMatch &&
            candidateOverscanPx == other.candidateOverscanPx &&
            cullOffscreen == other.cullOffscreen &&
            clipShape == other.clipShape
    }

    override fun hashCode(): Int {
        var result = state.hashCode()
        result = HASH_MULTIPLIER * result + itemIndex
        result = HASH_MULTIPLIER * result + policy.hashCode()
        result = HASH_MULTIPLIER * result + candidateOverscanPx
        result = HASH_MULTIPLIER * result + cullOffscreen.hashCode()
        return HASH_MULTIPLIER * result + (clipShape?.hashCode() ?: 0)
    }
}

internal class CardTransformNode(
    private var state: ParchmentState,
    private var itemIndex: Int,
    private var policy: Any,
    private var candidateOverscanPx: Int,
    private var cullOffscreen: Boolean,
    internal var clipShape: Shape? = null,
) : Modifier.Node(),
    LayoutModifierNode,
    ParentDataModifierNode,
    FocusEventModifierNode,
    FocusPropertiesModifierNode,
    ParchmentZIndexProvider {
    private val reusablePose: MutableSpatialPose = MutableSpatialPose()
    private var lastLayoutDirection: LayoutDirection = LayoutDirection.Ltr
    private var lastDensity: Float = 1f
    private var isFocused: Boolean = false
    private var appliedClipShape: Shape? = clipShape

    fun updateTarget(
        nextState: ParchmentState,
        nextItemIndex: Int,
        nextPolicy: Any,
        nextOverscanPx: Int,
        nextCullOffscreen: Boolean,
    ) {
        val zOrderTargetChanged = state !== nextState || itemIndex != nextItemIndex || policy != nextPolicy
        val changed =
            zOrderTargetChanged ||
                candidateOverscanPx != nextOverscanPx ||
                cullOffscreen != nextCullOffscreen ||
                appliedClipShape != clipShape
        val previousState = state
        state = nextState
        itemIndex = nextItemIndex
        policy = nextPolicy
        candidateOverscanPx = nextOverscanPx
        cullOffscreen = nextCullOffscreen
        appliedClipShape = clipShape
        if (changed && isAttached) {
            invalidatePlacement()
            if (zOrderTargetChanged) {
                notifyParentZIndexChanged(previousState, nextState)
            }
        }
    }

    override fun onFocusEvent(focusState: FocusState) {
        val nextFocused = focusState.isFocused || focusState.hasFocus
        if (isFocused != nextFocused) {
            isFocused = nextFocused
            if (isAttached) {
                notifyParentZIndexChanged(state, state)
            }
        }
    }

    override fun onDetach() {
        if (isFocused) {
            isFocused = false
            notifyParentZIndexChanged(state, state)
        }
    }

    override fun applyFocusProperties(focusProperties: FocusProperties) {
        val currentPolicy = policy
        val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        if (reduced || currentPolicy is DirectLayerTransformPolicy) return
        val info = Snapshot.withoutReadObservation { state.layoutInfo }
        val item = info.findVisibleItem(itemIndex) ?: return
        val velocity = Snapshot.withoutReadObservation { readLiveScrollVelocity(state) }
        val densityVal = if (isAttached) requireDensity().density else lastDensity
        val rtlVal = (if (isAttached) requireLayoutDirection() else lastLayoutDirection) == LayoutDirection.Rtl
        val signedDensity = encodeSignedDensity(densityVal, rtlVal)
        val cache = resolveMotionFrameCache(state)
        val scope = cache.evaluateCached(info, item, currentPolicy, velocity, signedDensity)
        if (!scope.visible) {
            focusProperties.canFocus = false
        }
    }

    override fun Density.modifyParentData(parentData: Any?): Any =
        chainZIndexParentData(
            parentData = parentData,
            provider = this@CardTransformNode,
        )

    override fun resolveZIndex(): Float {
        val revision = state.scrollEngine.zOrderRevision
        check(revision >= 0)
        val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        val info = if (reduced) null else Snapshot.withoutReadObservation { state.layoutInfo }
        val item = info?.findVisibleItem(itemIndex)
        return when {
            reduced -> if (isFocused) FOCUS_Z_INDEX_BOOST else 0f
            info == null || item == null -> 0f
            else -> {
                val velocity = Snapshot.withoutReadObservation { readLiveScrollVelocity(state) }
                val densityVal = if (isAttached) requireDensity().density else lastDensity
                val rtlVal = (if (isAttached) requireLayoutDirection() else lastLayoutDirection) == LayoutDirection.Rtl
                val current = policy
                val resolved: Float
                val isVisible: Boolean
                if (current is DirectLayerTransformPolicy) {
                    reusablePose.density = sanitizeDensity(densityVal)
                    populateSpatialPose(info, item, velocity, reusablePose, isRtl = rtlVal)
                    resolved = current.resolveZIndex(reusablePose)
                    isVisible = true
                } else {
                    val signedDensity = encodeSignedDensity(densityVal, rtlVal)
                    val scope =
                        resolveMotionFrameCache(state).evaluateCached(info, item, current, velocity, signedDensity)
                    resolved = scope.zIndex
                    isVisible = scope.visible
                }
                val safeZ = if (resolved.isFinite()) resolved else 0f
                if (isFocused && isVisible) safeZ + FOCUS_Z_INDEX_BOOST else safeZ
            }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        lastLayoutDirection = layoutDirection
        lastDensity = density
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            if (!cullOffscreen) {
                placeable.placeWithLayer(0, 0) {
                    applyDeferredLayerTransform()
                }
            } else {
                placeWithCulling(placeable)
            }
        }
    }

    private fun GraphicsLayerScope.applyDeferredLayerTransform() {
        val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        val info = if (reduced) null else state.layoutInfo
        val item = info?.findVisibleItem(itemIndex)
        if (info == null || item == null) {
            CardTransformHelpers.applyTransformResult(this, ParchmentTransformResult.Identity, clipShape)
            return
        }
        val velocity = readLiveScrollVelocity(state)
        val rtlVal = (if (isAttached) requireLayoutDirection() else lastLayoutDirection) == LayoutDirection.Rtl
        val currentPolicy = policy
        if (currentPolicy is DirectLayerTransformPolicy) {
            reusablePose.density = sanitizeDensity(density)
            populateSpatialPose(info, item, velocity, reusablePose, isRtl = rtlVal)
            CardTransformHelpers.applyTransformResult(this, ParchmentTransformResult.Identity, clipShape)
            currentPolicy.applyDirect(this, reusablePose)
        } else {
            val signedDensity = encodeSignedDensity(density, rtlVal)
            val scope =
                resolveMotionFrameCache(state).evaluateCached(info, item, currentPolicy, velocity, signedDensity)
            CardTransformHelpers.applyScopeToLayer(this, scope, clipShape)
        }
    }

    private fun Placeable.PlacementScope.placeWithCulling(placeable: Placeable) {
        val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        val info = state.layoutInfo
        val item = if (reduced) null else info.findVisibleItem(itemIndex)
        val densityVal = if (isAttached) requireDensity().density else lastDensity
        val rtlVal = (if (isAttached) requireLayoutDirection() else lastLayoutDirection) == LayoutDirection.Rtl
        val result =
            if (item != null) {
                val signedDensity = encodeSignedDensity(densityVal, rtlVal)
                val scope =
                    resolveMotionFrameCache(state).evaluateCached(
                        info = info,
                        item = item,
                        policy = policy,
                        velocity = readLiveScrollVelocity(state),
                        signedDensity = signedDensity,
                    )
                ParchmentTransformResult(scope)
            } else {
                ParchmentTransformResult.Identity
            }
        val culled = item != null && (!result.visible || shouldCullCard(info, item, placeable, result, densityVal))
        if (!culled) {
            val effectiveZ = if (isFocused && result.visible) result.zIndex + FOCUS_Z_INDEX_BOOST else result.zIndex
            placeable.placeWithLayer(0, 0, zIndex = effectiveZ) {
                CardTransformHelpers.applyTransformResult(this, result, clipShape)
            }
        }
    }

    private fun shouldCullCard(
        info: ParchmentLayoutInfo,
        item: ParchmentItemInfo,
        placeable: Placeable,
        result: ParchmentTransformResult,
        density: Float,
    ): Boolean {
        val viewport = info.viewportSize
        if (viewport.width <= 0 || viewport.height <= 0) return false
        val left = item.offset.x.toFloat()
        val top = item.offset.y.toFloat()
        val projected =
            ParchmentProjectedBounds.project(
                bounds = Rect(left, top, left + placeable.width.toFloat(), top + placeable.height.toFloat()),
                transform = result,
                density = density,
            )
        val visibleAfterProjection =
            ParchmentProjectedBounds.isVisibleAfterProjection(
                projectedBounds = projected,
                viewportWidth = viewport.width.toFloat(),
                viewportHeight = viewport.height.toFloat(),
                alpha = result.alpha,
            )
        return !visibleAfterProjection
    }
}

internal fun notifyParentZIndexChanged(
    previousState: ParchmentState,
    nextState: ParchmentState,
) {
    nextState.scrollEngine.notifyZOrderChanged()
    if (previousState !== nextState) {
        previousState.scrollEngine.notifyZOrderChanged()
    }
}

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
            cachedInfo = info
            cachedVelocity = velocity
            count = 0
        } else {
            for (i in 0 until count) {
                val match =
                    indices[i] == item.index &&
                        policies[i] === policy &&
                        signedDensities[i] == signedDensity
                val hit = if (match) scopes[i] else null
                if (hit != null) return hit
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
        count = slot + 1
        return scope
    }

    override fun clear() {
        cachedInfo = null
        cachedVelocity = Float.NaN
        count = 0
        policies.fill(null)
    }

    private fun ensureSlot(): Int {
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
    val leadingPad = info.beforeContentPadding.coerceAtLeast(0)
    val trailingPad = info.afterContentPadding.coerceAtLeast(0)
    val totalPad = leadingPad + trailingPad
    val paddedExtent = (safeViewport - totalPad).coerceAtLeast(1)
    val mirrored = if (vertical) info.reverseLayout else (isRtl xor info.reverseLayout)
    val physicalStartPad = if (mirrored) trailingPad else leadingPad
    val viewportCenter =
        if (totalPad < safeViewport) {
            physicalStartPad.toFloat() + paddedExtent.toFloat() * HALF_CARD_EXTENT
        } else {
            safeViewport.toFloat() * HALF_CARD_EXTENT
        }
    val halfPadded = maxOf(paddedExtent.toFloat() * HALF_CARD_EXTENT, 1f)
    val centerDistance = itemStart.toFloat() + safeExtent.toFloat() * HALF_CARD_EXTENT - viewportCenter
    val progress = (centerDistance / halfPadded).coerceIn(-1f, 1f)
    val overlapStart = maxOf(itemStart, 0)
    val overlapEnd = minOf(itemStart + itemExtent, safeViewport)
    val visiblePixels = (overlapEnd - overlapStart).coerceAtLeast(0)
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
    if (policy is DirectSpatialMotionPolicy) {
        with(policy) { target.evaluateDirect(pose) }
        return
    }
    val immutablePose =
        ParchmentMotionPose(
            itemIndex = pose.itemIndex,
            centerDistancePx = pose.centerDistancePx,
            normalizedProgress = pose.normalizedProgress,
            visibleFraction = pose.visibleFraction,
            viewportExtentPx = pose.viewportExtentPx,
            reducedMotion = pose.reducedMotion,
        ).withContext(
            orientation = pose.orientation,
            itemExtentPx = pose.itemExtentPx,
            scrollVelocityPxPerSecond = pose.scrollVelocityPxPerSecond,
            isRtl = pose.isRtl,
            reverseLayout = pose.reverseLayout,
        )
    if (policy is ParchmentSpatialMotionPolicy) {
        with(policy) { target.evaluate(immutablePose) }
    } else if (policy is ParchmentCardTransformPolicy) {
        CardTransformHelpers.copyTransformResultToScope(policy.evaluate(immutablePose), target)
    }
}

private object CardTransformHelpers {
    fun copyTransformResultToScope(
        result: ParchmentTransformResult,
        target: ParchmentMotionTransformScope,
    ) {
        target.scaleX = result.scaleX
        target.scaleY = result.scaleY
        target.alpha = result.alpha
        target.zIndex = result.zIndex
        target.translationX = result.translationX
        target.translationY = result.translationY
        target.rotationX = result.rotationX
        target.rotationY = result.rotationY
        target.rotationZ = result.rotationZ
        target.cameraDistance = result.cameraDistance
        target.transformOrigin = result.transformOrigin
        target.shadowElevation = result.shadowElevation
        target.clip = result.clip
        target.dimAlpha = result.dimAlpha
        target.specularIntensity = result.specularIntensity
        target.visible = result.visible
    }

    fun applyScopeToLayer(
        layer: GraphicsLayerScope,
        scope: ParchmentMotionTransformScope,
        clipShape: Shape? = null,
    ) {
        layer.scaleX = scope.scaleX.coerceAtLeast(0f)
        layer.scaleY = scope.scaleY.coerceAtLeast(0f)
        layer.alpha = if (scope.visible) scope.alpha.coerceIn(0f, 1f) else 0f
        layer.translationX = scope.translationX
        layer.translationY = scope.translationY
        layer.rotationX = scope.rotationX
        layer.rotationY = scope.rotationY
        layer.rotationZ = scope.rotationZ
        layer.transformOrigin = scope.transformOrigin
        layer.cameraDistance = resolveSafeLayerCameraDistance(scope.cameraDistance, layer.density, layer.size)
        layer.shadowElevation = if (scope.shadowElevation.isFinite()) scope.shadowElevation.coerceAtLeast(0f) else 0f
        if (clipShape != null) {
            layer.shape = clipShape
            layer.clip = true
        } else {
            layer.clip = scope.clip
        }
    }

    fun applyTransformResult(
        layer: GraphicsLayerScope,
        result: ParchmentTransformResult,
        clipShape: Shape? = null,
    ) {
        layer.scaleX = result.scaleX
        layer.scaleY = result.scaleY
        layer.alpha = if (result.visible) result.alpha else 0f
        layer.translationX = result.translationX
        layer.translationY = result.translationY
        layer.rotationX = result.rotationX
        layer.rotationY = result.rotationY
        layer.rotationZ = result.rotationZ
        layer.transformOrigin = result.transformOrigin
        layer.cameraDistance = resolveSafeLayerCameraDistance(result.cameraDistance, layer.density, layer.size)
        layer.shadowElevation = result.shadowElevation
        if (clipShape != null) {
            layer.shape = clipShape
            layer.clip = true
        } else {
            layer.clip = result.clip
        }
    }
}
