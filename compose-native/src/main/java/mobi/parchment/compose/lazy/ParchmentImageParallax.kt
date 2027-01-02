// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import mobi.parchment.compose.lazy.internal.core.numericHash

private const val DEFAULT_IMAGE_PARALLAX_SPEED = 0.8f
private const val DEFAULT_IMAGE_PARALLAX_MAX_TRAVEL_PX = 48f
private const val PARALLAX_OVERSCAN_EDGES = 2f
private const val HALF = 0.5f

/**
 * Computes clamped per-item image parallax translation in pixels:
 * `((speed - 1f) * centerDistancePx).coerceIn(-maxTravelPx, maxTravelPx)`, or `0f` under
 * reduced motion.
 *
 * @param centerDistancePx signed distance from item center to viewport center
 * @param speed parallax multiplier, where one follows the item
 * @param maxTravelPx maximum absolute translation in pixels
 * @param reducedMotion whether to keep the image stationary
 * @return clamped image translation in pixels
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

internal fun computeImageParallaxScale(
    extentPx: Int,
    maxTravelPx: Float,
    reducedMotion: Boolean = false,
): Float {
    require(maxTravelPx >= 0f && maxTravelPx.isFinite()) { "maxTravelPx must be finite and nonnegative." }
    if (reducedMotion || maxTravelPx == 0f || extentPx <= 0) return 1f
    val extent = extentPx.toFloat()
    return (extent + PARALLAX_OVERSCAN_EDGES * maxTravelPx) / extent
}

/**
 * Applies per-item viewport-center image parallax inside a clipped graphics layer during
 * placement without recomposing item content, snapping to `0f` when `MotionDurationScale == 0f`.
 *
 * @param state scroll state supplying visible item bounds
 * @param itemIndex index of the image's parent row
 * @param speed parallax multiplier, where one follows the item
 * @param maxTravelPx maximum absolute translation in pixels
 * @return a clipped modifier with overscan to avoid exposing the image edges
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

private const val ELEMENT_HASH_MULTIPLIER = 31

private class ImageParallaxElement(
    private val state: ParchmentState,
    private val itemIndex: Int,
    private val speed: Float,
    private val maxTravelPx: Float,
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

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ImageParallaxElement &&
            state == other.state &&
            itemIndex == other.itemIndex &&
            speed == other.speed &&
            maxTravelPx == other.maxTravelPx
    }

    override fun hashCode(): Int {
        var result = state.hashCode()
        result = ELEMENT_HASH_MULTIPLIER * result + itemIndex
        result = ELEMENT_HASH_MULTIPLIER * result + speed.numericHash()
        return ELEMENT_HASH_MULTIPLIER * result + maxTravelPx.numericHash()
    }
}

private class ImageParallaxNode(
    private var state: ParchmentState,
    private var itemIndex: Int,
    private var speed: Float,
    private var maxTravelPx: Float,
) : Modifier.Node(),
    LayoutModifierNode,
    DrawModifierNode {
    fun updateTarget(
        nextState: ParchmentState,
        nextItemIndex: Int,
        nextSpeed: Float,
        nextMaxTravelPx: Float,
    ) {
        val changed =
            state !== nextState ||
                itemIndex != nextItemIndex ||
                speed != nextSpeed ||
                maxTravelPx != nextMaxTravelPx
        state = nextState
        itemIndex = nextItemIndex
        speed = nextSpeed
        maxTravelPx = nextMaxTravelPx
        if (changed && isAttached) {
            invalidatePlacement()
        }
    }

    override fun ContentDrawScope.draw() {
        clipRect {
            this@draw.drawContent()
        }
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
                val vertical = info.orientation == Orientation.Vertical
                val item = if (reduced) null else info.findVisibleItem(itemIndex)
                val offset =
                    if (item != null) {
                        val itemStart = if (vertical) item.offset.y else item.offset.x
                        val itemExtent = if (vertical) item.size.height else item.size.width
                        val viewportExtent = if (vertical) info.viewportSize.height else info.viewportSize.width
                        val center = imageDistanceFromCenter(itemStart, itemExtent, viewportExtent)
                        computeImageParallaxOffsetPx(center, speed, maxTravelPx, reducedMotion = false)
                    } else {
                        0f
                    }
                val axisExtent = if (vertical) placeable.height else placeable.width
                val scale = computeImageParallaxScale(axisExtent, maxTravelPx, reducedMotion = reduced)
                clip = false
                scaleX = scale
                scaleY = scale
                if (vertical) {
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

internal fun imageDistanceFromCenter(
    itemStart: Int,
    itemExtent: Int,
    viewportExtent: Int,
): Float = itemStart.toFloat() + itemExtent.coerceAtLeast(1) * HALF - viewportExtent.coerceAtLeast(1) * HALF
