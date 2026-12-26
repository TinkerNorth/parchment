// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

private const val DEFAULT_BACK_RETURN_CORNER_DP = 24
private const val MIN_RETURN_SCALE = 0.2f
private const val FALLBACK_RETURN_SCALE = 0.85f
private const val HALF = 0.5f

internal class BackReturnGeometry(
    val scaleX: Float,
    val scaleY: Float,
    val translationX: Float,
    val translationY: Float,
    val cornerRadiusPx: Float,
)

internal fun computeBackReturnGeometry(
    progress: Float,
    sourceSize: IntSize,
    targetRect: Rect?,
    maxCornerRadiusPx: Float,
    reducedMotion: Boolean = false,
): BackReturnGeometry {
    val clamped = progress.coerceIn(0f, 1f)
    if (clamped <= 0f || (reducedMotion && clamped < 1f)) {
        return BackReturnGeometry(1f, 1f, 0f, 0f, 0f)
    }
    val corner = maxCornerRadiusPx.coerceAtLeast(0f) * clamped
    return if (targetRect != null && sourceSize.width > 0 && sourceSize.height > 0) {
        val targetScaleX = (targetRect.width / sourceSize.width.toFloat()).coerceIn(MIN_RETURN_SCALE, 1f)
        val targetScaleY = (targetRect.height / sourceSize.height.toFloat()).coerceIn(MIN_RETURN_SCALE, 1f)
        val scaleX = 1f + (targetScaleX - 1f) * clamped
        val scaleY = 1f + (targetScaleY - 1f) * clamped
        val deltaX = (targetRect.center.x - sourceSize.width.toFloat() * HALF) * clamped
        val deltaY = (targetRect.center.y - sourceSize.height.toFloat() * HALF) * clamped
        BackReturnGeometry(scaleX, scaleY, deltaX, deltaY, corner)
    } else {
        val scale = 1f + (FALLBACK_RETURN_SCALE - 1f) * clamped
        BackReturnGeometry(scale, scale, 0f, 0f, corner)
    }
}

/**
 * Applies a progress-driven predictive-back return transition (scale, translation toward
 * [targetRect], and progressive corner rounding) inside a graphics layer during placement.
 */
public fun Modifier.parchmentBackReturnTransition(
    backState: ParchmentBackReturnState,
    targetRect: Rect? = null,
    maxCornerRadius: Dp = DEFAULT_BACK_RETURN_CORNER_DP.dp,
): Modifier {
    require(maxCornerRadius >= 0.dp) { "maxCornerRadius must be nonnegative." }
    return this.then(BackReturnElement(backState, targetRect, maxCornerRadius))
}

private data class BackReturnElement(
    val backState: ParchmentBackReturnState,
    val targetRect: Rect?,
    val maxCornerRadius: Dp,
) : ModifierNodeElement<BackReturnNode>() {
    override fun create(): BackReturnNode = BackReturnNode(backState, targetRect, maxCornerRadius)

    override fun update(node: BackReturnNode) {
        node.updateTarget(backState, targetRect, maxCornerRadius)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentBackReturnTransition"
        properties["targetRect"] = targetRect
        properties["maxCornerRadius"] = maxCornerRadius
    }
}

private class BackReturnNode(
    private var backState: ParchmentBackReturnState,
    private var targetRect: Rect?,
    private var maxCornerRadius: Dp,
) : Modifier.Node(),
    LayoutModifierNode {
    fun updateTarget(
        nextBackState: ParchmentBackReturnState,
        nextTargetRect: Rect?,
        nextMaxCornerRadius: Dp,
    ) {
        backState = nextBackState
        targetRect = nextTargetRect
        maxCornerRadius = nextMaxCornerRadius
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        val sourceSize = IntSize(placeable.width, placeable.height)
        val maxCornerPx = maxCornerRadius.toPx()
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
                val geometry =
                    computeBackReturnGeometry(
                        progress = backState.progress,
                        sourceSize = sourceSize,
                        targetRect = targetRect,
                        maxCornerRadiusPx = maxCornerPx,
                        reducedMotion = reduced,
                    )
                scaleX = geometry.scaleX
                scaleY = geometry.scaleY
                translationX = geometry.translationX
                translationY = geometry.translationY
                clip = geometry.cornerRadiusPx > 0f
                if (geometry.cornerRadiusPx > 0f) {
                    shape = RoundedCornerShape(geometry.cornerRadiusPx)
                }
            }
        }
    }
}
