// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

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
 */
public fun Modifier.parchmentCardTransform(
    state: ParchmentState,
    itemIndex: Int,
    policy: ParchmentCardTransformPolicy,
): Modifier = this.then(CardTransformElement(state, itemIndex, policy))

private data class CardTransformElement(
    val state: ParchmentState,
    val itemIndex: Int,
    val policy: ParchmentCardTransformPolicy,
) : ModifierNodeElement<CardTransformNode>() {
    override fun create(): CardTransformNode = CardTransformNode(state, itemIndex, policy)

    override fun update(node: CardTransformNode) {
        node.updateTarget(state, itemIndex, policy)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentCardTransform"
        properties["itemIndex"] = itemIndex
        properties["policy"] = policy
    }
}

private class CardTransformNode(
    private var state: ParchmentState,
    private var itemIndex: Int,
    private var policy: ParchmentCardTransformPolicy,
) : Modifier.Node(),
    LayoutModifierNode {
    fun updateTarget(
        nextState: ParchmentState,
        nextItemIndex: Int,
        nextPolicy: ParchmentCardTransformPolicy,
    ) {
        state = nextState
        itemIndex = nextItemIndex
        policy = nextPolicy
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
            val result =
                if (reduced) {
                    ParchmentTransformResult.Identity
                } else {
                    val pose = ParchmentMotionPose.compute(state.layoutInfo, itemIndex, reducedMotion = false)
                    if (pose != null) policy.evaluate(pose) else ParchmentTransformResult.Identity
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
}
