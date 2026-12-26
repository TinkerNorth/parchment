// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints

/**
 * Multi-layer parallax backdrop driven by [state]'s 64-bit consumed scroll offset during
 * placement without recomposing layer content. Freezes cleanly when `MotionDurationScale == 0f`.
 */
@Composable
public fun ParchmentDepthBackdrop(
    state: ParchmentState,
    layers: ParchmentDepthLayerList,
    modifier: Modifier = Modifier,
    orientation: Orientation = Orientation.Vertical,
    layerContent: @Composable (layerIndex: Int) -> Unit,
) {
    Box(modifier = modifier.clipToBounds()) {
        for (index in 0 until layers.size) {
            Box(
                modifier =
                    Modifier
                        .matchParentSize()
                        .then(DepthLayerOffsetElement(state, layers[index], orientation)),
            ) {
                layerContent(index)
            }
        }
    }
}

private data class DepthLayerOffsetElement(
    val state: ParchmentState,
    val layer: ParchmentDepthLayer,
    val orientation: Orientation,
) : ModifierNodeElement<DepthLayerOffsetNode>() {
    override fun create(): DepthLayerOffsetNode = DepthLayerOffsetNode(state, layer, orientation)

    override fun update(node: DepthLayerOffsetNode) {
        node.updateTarget(state, layer, orientation)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentDepthLayer"
        properties["speed"] = layer.speed
        properties["phaseWrapPx"] = layer.phaseWrapPx
        properties["orientation"] = orientation
    }
}

private class DepthLayerOffsetNode(
    private var state: ParchmentState,
    private var layer: ParchmentDepthLayer,
    private var orientation: Orientation,
) : Modifier.Node(),
    LayoutModifierNode {
    fun updateTarget(
        nextState: ParchmentState,
        nextLayer: ParchmentDepthLayer,
        nextOrientation: Orientation,
    ) {
        state = nextState
        layer = nextLayer
        orientation = nextOrientation
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
                val travel = layer.resolveOffsetPx(state.scrollOffsetPixels, reduced)
                if (orientation == Orientation.Vertical) {
                    translationY = -travel
                    translationX = 0f
                } else {
                    translationX = -travel
                    translationY = 0f
                }
            }
        }
    }
}
