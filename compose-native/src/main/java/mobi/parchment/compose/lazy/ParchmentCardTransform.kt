// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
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

private const val HASH_MULTIPLIER = 31
private const val HALF_CARD_EXTENT = 0.5f
private const val MIN_LAYER_CAMERA_DISTANCE = 1f
private const val CAMERA_DISTANCE_UNIT_PX = 72f
private const val CAMERA_CLEARANCE_BOUNDS_FACTOR = 1.6f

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
) : ModifierNodeElement<CardTransformNode>() {
    override fun create(): CardTransformNode =
        CardTransformNode(
            state,
            itemIndex,
            policy,
            candidateOverscanPx,
            cullOffscreen,
        )

    override fun update(node: CardTransformNode) {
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
        return targetMatch && candidateOverscanPx == other.candidateOverscanPx && cullOffscreen == other.cullOffscreen
    }

    override fun hashCode(): Int {
        var result = state.hashCode()
        result = HASH_MULTIPLIER * result + itemIndex
        result = HASH_MULTIPLIER * result + policy.hashCode()
        result = HASH_MULTIPLIER * result + candidateOverscanPx
        return HASH_MULTIPLIER * result + cullOffscreen.hashCode()
    }
}

internal class CardTransformNode(
    private var state: ParchmentState,
    private var itemIndex: Int,
    private var policy: Any,
    private var candidateOverscanPx: Int,
    private var cullOffscreen: Boolean,
) : Modifier.Node(),
    LayoutModifierNode,
    ParentDataModifierNode,
    ParchmentZIndexProvider {
    private val reusableScope: ParchmentMotionTransformScope = ParchmentMotionTransformScope()
    private val reusablePose: MutableSpatialPose = MutableSpatialPose()
    private var lastLayoutDirection: LayoutDirection = LayoutDirection.Ltr
    private var lastDensity: Float = 1f

    fun updateTarget(
        nextState: ParchmentState,
        nextItemIndex: Int,
        nextPolicy: Any,
        nextOverscanPx: Int,
        nextCullOffscreen: Boolean,
    ) {
        val zOrderTargetChanged = state !== nextState || itemIndex != nextItemIndex || policy != nextPolicy
        val changed =
            zOrderTargetChanged || candidateOverscanPx != nextOverscanPx || cullOffscreen != nextCullOffscreen
        val previousState = state
        state = nextState
        itemIndex = nextItemIndex
        policy = nextPolicy
        candidateOverscanPx = nextOverscanPx
        cullOffscreen = nextCullOffscreen
        if (changed && isAttached) {
            invalidatePlacement()
            if (zOrderTargetChanged) {
                notifyParentZIndexChanged(previousState, nextState)
            }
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
        val resolved =
            if (info == null || item == null) {
                0f
            } else {
                val velocity = Snapshot.withoutReadObservation { readLiveScrollVelocity(state) }
                reusablePose.density = sanitizeDensity(currentDensity())
                populateSpatialPose(
                    info = info,
                    item = item,
                    velocityPxPerSec = velocity,
                    target = reusablePose,
                    isRtl = currentIsRtl(),
                )
                val current = policy
                if (current is DirectLayerTransformPolicy) {
                    current.resolveZIndex(reusablePose)
                } else {
                    evaluatePolicyIntoScope(current, reusablePose, reusableScope)
                    reusableScope.zIndex
                }
            }
        return if (resolved.isFinite()) resolved else 0f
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
                if (isCardVisibleForPlacement()) {
                    placeable.placeWithLayer(0, 0) {
                        applyDeferredLayerTransform()
                    }
                }
            } else {
                placeWithCulling(placeable)
            }
        }
    }

    private fun isCardVisibleForPlacement(): Boolean {
        val currentPolicy = policy
        val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        val info = if (currentPolicy is DirectLayerTransformPolicy || reduced) null else state.layoutInfo
        val item = info?.findVisibleItem(itemIndex)
        return if (info == null || item == null) {
            true
        } else {
            reusablePose.density = sanitizeDensity(currentDensity())
            populateSpatialPose(
                info = info,
                item = item,
                velocityPxPerSec = readLiveScrollVelocity(state),
                target = reusablePose,
                isRtl = currentIsRtl(),
            )
            evaluatePolicyIntoScope(currentPolicy, reusablePose, reusableScope)
            reusableScope.visible
        }
    }

    private fun GraphicsLayerScope.applyDeferredLayerTransform() {
        val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        val info = if (reduced) null else state.layoutInfo
        val item = info?.findVisibleItem(itemIndex)
        if (info == null || item == null) {
            CardTransformHelpers.applyTransformResult(this, ParchmentTransformResult.Identity)
            return
        }
        val velocity = readLiveScrollVelocity(state)
        reusablePose.density = sanitizeDensity(density)
        populateSpatialPose(
            info = info,
            item = item,
            velocityPxPerSec = velocity,
            target = reusablePose,
            isRtl = currentIsRtl(),
        )
        val currentPolicy = policy
        if (currentPolicy is DirectLayerTransformPolicy) {
            CardTransformHelpers.applyTransformResult(this, ParchmentTransformResult.Identity)
            currentPolicy.applyDirect(this, reusablePose)
        } else {
            evaluatePolicyIntoScope(currentPolicy, reusablePose, reusableScope)
            CardTransformHelpers.applyScopeToLayer(this, reusableScope)
        }
    }

    private fun Placeable.PlacementScope.placeWithCulling(placeable: Placeable) {
        val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        val info = state.layoutInfo
        val item = if (reduced) null else info.findVisibleItem(itemIndex)
        val density = currentDensity()
        val result =
            if (item != null) {
                reusablePose.density = sanitizeDensity(density)
                populateSpatialPose(
                    info = info,
                    item = item,
                    velocityPxPerSec = readLiveScrollVelocity(state),
                    target = reusablePose,
                    isRtl = currentIsRtl(),
                )
                evaluatePolicyIntoScope(policy, reusablePose, reusableScope)
                ParchmentTransformResult(reusableScope)
            } else {
                ParchmentTransformResult.Identity
            }
        val culled = item != null && (!result.visible || shouldCullCard(info, item, placeable, result, density))
        if (!culled) {
            placeable.placeWithLayer(0, 0, zIndex = result.zIndex) {
                CardTransformHelpers.applyTransformResult(this, result)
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

    private fun currentIsRtl(): Boolean {
        val direction = if (isAttached) requireLayoutDirection() else lastLayoutDirection
        return direction == LayoutDirection.Rtl
    }

    private fun currentDensity(): Float = if (isAttached) requireDensity().density else lastDensity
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
        layer.clip = scope.clip
    }

    fun applyTransformResult(
        layer: GraphicsLayerScope,
        result: ParchmentTransformResult,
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
        layer.clip = result.clip
    }
}
