// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints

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

private class CardTransformNode(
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
        state = nextState
        itemIndex = nextItemIndex
        policy = nextPolicy
        candidateOverscanPx = nextOverscanPx
        cullOffscreen = nextCullOffscreen
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
            val info = state.layoutInfo
            val result =
                if (reduced) {
                    ParchmentTransformResult.Identity
                } else {
                    val pose = ParchmentMotionPose.compute(info, itemIndex, reducedMotion = false)
                    if (pose != null) policy.evaluate(pose) else ParchmentTransformResult.Identity
                }
            if (shouldCullCard(info, placeable.width, placeable.height, result, reduced)) {
                return@layout
            }
            placeable.placeWithLayer(0, 0, zIndex = result.zIndex) {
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
        }
    }

    private fun shouldCullCard(
        info: ParchmentLayoutInfo,
        width: Int,
        height: Int,
        result: ParchmentTransformResult,
        reduced: Boolean,
    ): Boolean {
        val viewport = info.viewportSize
        val active = cullOffscreen && !reduced
        val hasViewport = viewport.width > 0 && viewport.height > 0
        val item =
            if (active && hasViewport) {
                info.visibleItemsInfo.firstOrNull { it.index == itemIndex }
            } else {
                null
            }
        return if (item == null) {
            false
        } else {
            val vertical = info.orientation == Orientation.Vertical
            val startPx = if (vertical) item.offset.y else item.offset.x
            val extentPx = if (vertical) height else width
            val vpExtentPx = if (vertical) viewport.height else viewport.width
            val admitted =
                ParchmentProjectedBounds.isAdmittedCandidate(
                    itemStartPx = startPx,
                    itemExtentPx = extentPx,
                    viewportExtentPx = vpExtentPx,
                    candidateOverscanPx = candidateOverscanPx,
                )
            val projected =
                ParchmentProjectedBounds.project(
                    itemLeft = item.offset.x.toFloat(),
                    itemTop = item.offset.y.toFloat(),
                    itemWidth = width.toFloat(),
                    itemHeight = height.toFloat(),
                    transform = result,
                )
            val visibleAfterProjection =
                ParchmentProjectedBounds.isVisibleAfterProjection(
                    projectedBounds = projected,
                    viewportWidth = viewport.width.toFloat(),
                    viewportHeight = viewport.height.toFloat(),
                    alpha = result.alpha,
                )
            !admitted || !visibleAfterProjection
        }
    }
}
