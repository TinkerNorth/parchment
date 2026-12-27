// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints

private const val HALF_CARD_EXTENT = 0.5f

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
    return this.then(CardTransformElement(state, itemIndex, policy, candidateOverscanPx, cullOffscreen))
}

private data class CardTransformElement(
    val state: ParchmentState,
    val itemIndex: Int,
    val policy: ParchmentCardTransformPolicy,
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
    private var policy: ParchmentCardTransformPolicy,
    private var candidateOverscanPx: Int,
    private var cullOffscreen: Boolean,
) : Modifier.Node(),
    LayoutModifierNode {
    fun updateTarget(
        nextState: ParchmentState,
        nextItemIndex: Int,
        nextPolicy: ParchmentCardTransformPolicy,
        nextOverscanPx: Int,
        nextCullOffscreen: Boolean,
    ) {
        val changed =
            state !== nextState ||
                itemIndex != nextItemIndex ||
                policy != nextPolicy ||
                candidateOverscanPx != nextOverscanPx ||
                cullOffscreen != nextCullOffscreen
        state = nextState
        itemIndex = nextItemIndex
        policy = nextPolicy
        candidateOverscanPx = nextOverscanPx
        cullOffscreen = nextCullOffscreen
        if (changed && isAttached) {
            invalidatePlacement()
        }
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
        val vertical = info.orientation == Orientation.Vertical
        val itemStart = if (vertical) item.offset.y else item.offset.x
        val itemExtent = if (vertical) item.size.height else item.size.width
        val viewportExtent = if (vertical) info.viewportSize.height else info.viewportSize.width
        val currentPolicy = policy
        if (currentPolicy is DirectLayerTransformPolicy) {
            val safeViewport = viewportExtent.coerceAtLeast(1)
            val safeExtent = itemExtent.coerceAtLeast(1)
            val viewportCenter = safeViewport.toFloat() * HALF_CARD_EXTENT
            val centerDistance = itemStart.toFloat() + safeExtent.toFloat() * HALF_CARD_EXTENT - viewportCenter
            val progress = (centerDistance / maxOf(viewportCenter, 1f)).coerceIn(-1f, 1f)
            applyTransformResult(ParchmentTransformResult.Identity)
            currentPolicy.applyDirect(this, centerDistance, progress)
        } else {
            val pose =
                ParchmentMotionPose.computeForBounds(
                    itemIndex = itemIndex,
                    itemStartPx = itemStart,
                    itemExtentPx = itemExtent,
                    viewportExtentPx = viewportExtent,
                    reducedMotion = false,
                )
            applyTransformResult(currentPolicy.evaluate(pose))
        }
    }

    private fun Placeable.PlacementScope.placeWithCulling(placeable: Placeable) {
        val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        val info = state.layoutInfo
        val item = if (reduced) null else info.findVisibleItem(itemIndex)
        val result =
            if (item != null) {
                val vertical = info.orientation == Orientation.Vertical
                val itemStart = if (vertical) item.offset.y else item.offset.x
                val itemExtent = if (vertical) item.size.height else item.size.width
                val viewportExtent = if (vertical) info.viewportSize.height else info.viewportSize.width
                val pose =
                    ParchmentMotionPose.computeForBounds(
                        itemIndex = itemIndex,
                        itemStartPx = itemStart,
                        itemExtentPx = itemExtent,
                        viewportExtentPx = viewportExtent,
                        reducedMotion = false,
                    )
                policy.evaluate(pose)
            } else {
                ParchmentTransformResult.Identity
            }
        if (item != null && shouldCullCard(info, item, placeable, result)) {
            return
        }
        placeable.placeWithLayer(0, 0, zIndex = result.zIndex) {
            applyTransformResult(result)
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
}

private fun GraphicsLayerScope.applyTransformResult(result: ParchmentTransformResult) {
    scaleX = result.scaleX
    scaleY = result.scaleY
    alpha = result.alpha
    translationX = result.translationX
    translationY = result.translationY
    rotationX = result.rotationX
    rotationY = result.rotationY
    rotationZ = result.rotationZ
    cameraDistance = result.cameraDistance
}
