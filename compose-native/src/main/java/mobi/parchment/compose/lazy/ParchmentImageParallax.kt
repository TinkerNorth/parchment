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

private const val DEFAULT_IMAGE_PARALLAX_SPEED = 0.8f
private const val DEFAULT_IMAGE_PARALLAX_MAX_TRAVEL_PX = 48f

/**
 * Computes clamped per-item image parallax translation in pixels:
 * `((speed - 1f) * centerDistancePx).coerceIn(-maxTravelPx, maxTravelPx)`, or `0f` under
 * reduced motion.
 */
public fun computeImageParallaxOffsetPx(
    centerDistancePx: Float,
    speed: Float,
    maxTravelPx: Float,
    reducedMotion: Boolean = false,
): Float {
    require(speed.isFinite()) { "Parallax speed must be finite." }
    require(maxTravelPx >= 0f && maxTravelPx.isFinite()) { "maxTravelPx must be finite and nonnegative." }
    if (reducedMotion || maxTravelPx == 0f) return 0f
    return ((speed - 1f) * centerDistancePx).coerceIn(-maxTravelPx, maxTravelPx)
}

/**
 * Applies per-item viewport-center image parallax inside a clipped graphics layer during
 * placement without recomposing item content, snapping to `0f` when `MotionDurationScale == 0f`.
 */
public fun Modifier.parchmentImageParallax(
    state: ParchmentState,
    itemIndex: Int,
    speed: Float = DEFAULT_IMAGE_PARALLAX_SPEED,
    maxTravelPx: Float = DEFAULT_IMAGE_PARALLAX_MAX_TRAVEL_PX,
): Modifier {
    require(speed.isFinite()) { "Parallax speed must be finite." }
    require(maxTravelPx >= 0f && maxTravelPx.isFinite()) { "maxTravelPx must be finite and nonnegative." }
    return this.then(ImageParallaxElement(state, itemIndex, speed, maxTravelPx))
}

private data class ImageParallaxElement(
    val state: ParchmentState,
    val itemIndex: Int,
    val speed: Float,
    val maxTravelPx: Float,
) : ModifierNodeElement<ImageParallaxNode>() {
    override fun create(): ImageParallaxNode = ImageParallaxNode(state, itemIndex, speed, maxTravelPx)

    override fun update(node: ImageParallaxNode) {
        node.updateTarget(state, itemIndex, speed, maxTravelPx)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentImageParallax"
        properties["itemIndex"] = itemIndex
        properties["speed"] = speed
        properties["maxTravelPx"] = maxTravelPx
    }
}

private class ImageParallaxNode(
    private var state: ParchmentState,
    private var itemIndex: Int,
    private var speed: Float,
    private var maxTravelPx: Float,
) : Modifier.Node(),
    LayoutModifierNode {
    fun updateTarget(
        nextState: ParchmentState,
        nextItemIndex: Int,
        nextSpeed: Float,
        nextMaxTravelPx: Float,
    ) {
        state = nextState
        itemIndex = nextItemIndex
        speed = nextSpeed
        maxTravelPx = nextMaxTravelPx
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
                val info = state.layoutInfo
                val pose = ParchmentMotionPose.compute(info, itemIndex, reduced)
                val offset =
                    if (pose != null) {
                        computeImageParallaxOffsetPx(pose.centerDistancePx, speed, maxTravelPx, reduced)
                    } else {
                        0f
                    }
                clip = true
                if (info.orientation == Orientation.Vertical) {
                    translationY = offset
                    translationX = 0f
                } else {
                    translationX = offset
                    translationY = 0f
                }
            }
        }
    }
}
