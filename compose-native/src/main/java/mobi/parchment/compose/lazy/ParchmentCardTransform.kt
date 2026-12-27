// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density

private const val HALF_CARD_EXTENT = 0.5f
private const val MIN_LAYER_CAMERA_DISTANCE = 1f
private const val MIN_VELOCITY_DT_NANOS = 1_000_000L
private const val NANOS_PER_SECOND = 1_000_000_000f
private const val MAX_VELOCITY_PX_PER_SEC = 50_000f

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

internal data class CardTransformElement(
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
    private var lastObservedScrollOffset: Long = Long.MIN_VALUE
    private var lastObservedNanos: Long = 0L
    private var lastScrollVelocityPxPerSec: Float = 0f

    fun updateTarget(
        nextState: ParchmentState,
        nextItemIndex: Int,
        nextPolicy: Any,
        nextOverscanPx: Int,
        nextCullOffscreen: Boolean,
    ) {
        val stateChanged = state !== nextState || itemIndex != nextItemIndex
        val policyChanged = policy != nextPolicy || candidateOverscanPx != nextOverscanPx
        val changed = stateChanged || policyChanged || cullOffscreen != nextCullOffscreen
        state = nextState
        itemIndex = nextItemIndex
        policy = nextPolicy
        candidateOverscanPx = nextOverscanPx
        cullOffscreen = nextCullOffscreen
        if (changed && isAttached) {
            invalidatePlacement()
        }
    }

    override fun Density.modifyParentData(parentData: Any?): Any =
        chainZIndexParentData(
            parentData = parentData,
            provider = this@CardTransformNode,
        )

    override fun resolveZIndex(): Float {
        val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        val info = if (reduced) null else Snapshot.withoutReadObservation { state.layoutInfo }
        val item = info?.findVisibleItem(itemIndex)
        if (info == null || item == null) return 0f
        populateSpatialPose(info, item, velocityPxPerSec = 0f, target = reusablePose)
        val current = policy
        val resolved =
            if (current is DirectLayerTransformPolicy) {
                current.resolveZIndex(reusablePose.normalizedProgress)
            } else {
                evaluatePolicyIntoScope(current, reusablePose, reusableScope)
                reusableScope.zIndex
            }
        return if (resolved.isFinite()) resolved else 0f
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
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
            applyTransformResult(ParchmentTransformResult.Identity)
            return
        }
        val currentPolicy = policy
        if (currentPolicy is DirectLayerTransformPolicy) {
            populateSpatialPose(info, item, velocityPxPerSec = 0f, target = reusablePose)
            applyTransformResult(ParchmentTransformResult.Identity)
            currentPolicy.applyDirect(this, reusablePose.centerDistancePx, reusablePose.normalizedProgress)
        } else {
            populateSpatialPose(info, item, sampleScrollVelocity(), reusablePose)
            evaluatePolicyIntoScope(currentPolicy, reusablePose, reusableScope)
            applyScopeToLayer(reusableScope)
        }
    }

    private fun Placeable.PlacementScope.placeWithCulling(placeable: Placeable) {
        val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        val info = state.layoutInfo
        val item = if (reduced) null else info.findVisibleItem(itemIndex)
        val result =
            if (item != null) {
                populateSpatialPose(info, item, sampleScrollVelocity(), reusablePose)
                evaluatePolicyIntoScope(policy, reusablePose, reusableScope)
                ParchmentTransformResult(reusableScope)
            } else {
                ParchmentTransformResult.Identity
            }
        val culled = item != null && (!result.visible || shouldCullCard(info, item, placeable, result))
        if (!culled) {
            placeable.placeWithLayer(0, 0, zIndex = result.zIndex) {
                applyTransformResult(result)
            }
        }
    }

    private fun shouldCullCard(
        info: ParchmentLayoutInfo,
        item: ParchmentItemInfo,
        placeable: Placeable,
        result: ParchmentTransformResult,
    ): Boolean {
        val viewport = info.viewportSize
        if (viewport.width <= 0 || viewport.height <= 0) return false
        val vertical = info.orientation == Orientation.Vertical
        val startPx = if (vertical) item.offset.y else item.offset.x
        val extentPx = if (vertical) placeable.height else placeable.width
        val vpExtentPx = if (vertical) viewport.height else viewport.width
        val effectiveOverscanPx = maxOf(candidateOverscanPx, state.candidateOverscanPx)
        val admitted =
            ParchmentProjectedBounds.isAdmittedCandidate(
                itemStartPx = startPx,
                itemExtentPx = extentPx,
                viewportExtentPx = vpExtentPx,
                candidateOverscanPx = effectiveOverscanPx,
            )
        val projected =
            ParchmentProjectedBounds.project(
                itemLeft = item.offset.x.toFloat(),
                itemTop = item.offset.y.toFloat(),
                itemWidth = placeable.width.toFloat(),
                itemHeight = placeable.height.toFloat(),
                transform = result,
            )
        val visibleAfterProjection =
            ParchmentProjectedBounds.isVisibleAfterProjection(
                projectedBounds = projected,
                viewportWidth = viewport.width.toFloat(),
                viewportHeight = viewport.height.toFloat(),
                alpha = result.alpha,
            )
        return !admitted || !visibleAfterProjection
    }

    private fun sampleScrollVelocity(): Float {
        val currentOffset = state.scrollOffsetPixels
        val nowNanos = System.nanoTime()
        if (lastObservedScrollOffset == Long.MIN_VALUE) {
            lastObservedScrollOffset = currentOffset
            lastObservedNanos = nowNanos
            lastScrollVelocityPxPerSec = 0f
        } else if (currentOffset != lastObservedScrollOffset) {
            val dtNanos = nowNanos - lastObservedNanos
            val deltaPx = (currentOffset - lastObservedScrollOffset).toFloat()
            if (dtNanos >= MIN_VELOCITY_DT_NANOS) {
                val velocity = deltaPx * NANOS_PER_SECOND / dtNanos.toFloat()
                lastScrollVelocityPxPerSec = velocity.coerceIn(-MAX_VELOCITY_PX_PER_SEC, MAX_VELOCITY_PX_PER_SEC)
            }
            lastObservedScrollOffset = currentOffset
            lastObservedNanos = nowNanos
        } else if (!state.isScrollInProgress) {
            lastScrollVelocityPxPerSec = 0f
        }
        return lastScrollVelocityPxPerSec
    }
}

internal fun populateSpatialPose(
    info: ParchmentLayoutInfo,
    item: ParchmentItemInfo,
    velocityPxPerSec: Float,
    target: MutableSpatialPose,
) {
    val vertical = info.orientation == Orientation.Vertical
    val itemStart = if (vertical) item.offset.y else item.offset.x
    val itemExtent = if (vertical) item.size.height else item.size.width
    val viewportExtent = if (vertical) info.viewportSize.height else info.viewportSize.width
    val safeViewport = viewportExtent.coerceAtLeast(1)
    val safeExtent = itemExtent.coerceAtLeast(1)
    val viewportCenter = safeViewport.toFloat() * HALF_CARD_EXTENT
    val centerDistance = itemStart.toFloat() + safeExtent.toFloat() * HALF_CARD_EXTENT - viewportCenter
    val progress = (centerDistance / maxOf(viewportCenter, 1f)).coerceIn(-1f, 1f)
    val overlapStart = maxOf(itemStart, 0)
    val overlapEnd = minOf(itemStart + itemExtent, safeViewport)
    val visiblePixels = (overlapEnd - overlapStart).coerceAtLeast(0)
    target.itemIndex = item.index
    target.centerDistancePx = centerDistance
    target.normalizedProgress = progress
    target.visibleFraction = (visiblePixels.toFloat() / safeExtent.toFloat()).coerceIn(0f, 1f)
    target.viewportExtentPx = safeViewport
    target.reducedMotion = false
    target.orientation = info.orientation
    target.itemExtentPx = itemExtent.coerceAtLeast(0)
    target.scrollVelocityPxPerSecond = velocityPxPerSec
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
        )
    if (policy is ParchmentSpatialMotionPolicy) {
        with(policy) { target.evaluate(immutablePose) }
    } else if (policy is ParchmentCardTransformPolicy) {
        copyTransformResultToScope(policy.evaluate(immutablePose), target)
    }
}

private fun copyTransformResultToScope(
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

private fun GraphicsLayerScope.applyScopeToLayer(scope: ParchmentMotionTransformScope) {
    scaleX = scope.scaleX.coerceAtLeast(0f)
    scaleY = scope.scaleY.coerceAtLeast(0f)
    alpha = if (scope.visible) scope.alpha.coerceIn(0f, 1f) else 0f
    translationX = scope.translationX
    translationY = scope.translationY
    rotationX = scope.rotationX
    rotationY = scope.rotationY
    rotationZ = scope.rotationZ
    transformOrigin = scope.transformOrigin
    cameraDistance = scope.cameraDistance.coerceAtLeast(MIN_LAYER_CAMERA_DISTANCE)
    shadowElevation = if (scope.shadowElevation.isFinite()) scope.shadowElevation.coerceAtLeast(0f) else 0f
    clip = scope.clip
}

private fun GraphicsLayerScope.applyTransformResult(result: ParchmentTransformResult) {
    scaleX = result.scaleX
    scaleY = result.scaleY
    alpha = if (result.visible) result.alpha else 0f
    translationX = result.translationX
    translationY = result.translationY
    rotationX = result.rotationX
    rotationY = result.rotationY
    rotationZ = result.rotationZ
    transformOrigin = result.transformOrigin
    cameraDistance = result.cameraDistance
    shadowElevation = result.shadowElevation
    clip = result.clip
}
