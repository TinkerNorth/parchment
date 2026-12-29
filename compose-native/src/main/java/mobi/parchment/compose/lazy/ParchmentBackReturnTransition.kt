// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private const val DEFAULT_BACK_RETURN_CORNER_DP = 24
private const val MIN_RETURN_SCALE = 0.2f
private const val FALLBACK_RETURN_SCALE = 0.85f
private const val HALF = 0.5f
private const val CORNER_QUANTIZE_STEPS = 2f

internal class BackReturnGeometry(
    @JvmField val scaleX: Float,
    @JvmField val scaleY: Float,
    @JvmField val translationX: Float,
    @JvmField val translationY: Float,
    @JvmField val cornerRadiusPx: Float,
    @JvmField val alpha: Float = 1f,
)

internal class BackReturnShapeCache {
    private var lastRadiusPx: Float = Float.NaN
    private var cachedShape: RoundedCornerShape? = null

    fun shapeFor(radiusPx: Float): RoundedCornerShape? {
        val quantized =
            if (radiusPx > 0f && radiusPx.isFinite()) {
                (radiusPx * CORNER_QUANTIZE_STEPS).roundToInt().toFloat() / CORNER_QUANTIZE_STEPS
            } else {
                0f
            }
        return if (quantized <= 0f) {
            null
        } else {
            val existing = cachedShape
            if (existing != null && lastRadiusPx == quantized) {
                existing
            } else {
                val created = RoundedCornerShape(quantized)
                lastRadiusPx = quantized
                cachedShape = created
                created
            }
        }
    }
}

internal fun computeBackReturnGeometry(
    progress: Float,
    sourceSize: IntSize,
    targetRect: Rect?,
    maxCornerRadiusPx: Float,
    reducedMotion: Boolean = false,
): BackReturnGeometry {
    val clamped = progress.coerceIn(0f, 1f)
    return when {
        clamped <= 0f -> BackReturnGeometry(1f, 1f, 0f, 0f, 0f, alpha = 1f)
        reducedMotion -> BackReturnGeometry(1f, 1f, 0f, 0f, 0f, alpha = if (clamped >= 1f) 0f else 1f)
        targetRect != null && sourceSize.width > 0 && sourceSize.height > 0 -> {
            val corner = maxCornerRadiusPx.coerceAtLeast(0f) * clamped
            val targetScaleX = (targetRect.width / sourceSize.width.toFloat()).coerceIn(MIN_RETURN_SCALE, 1f)
            val targetScaleY = (targetRect.height / sourceSize.height.toFloat()).coerceIn(MIN_RETURN_SCALE, 1f)
            val scaleX = 1f + (targetScaleX - 1f) * clamped
            val scaleY = 1f + (targetScaleY - 1f) * clamped
            val deltaX = (targetRect.center.x - sourceSize.width.toFloat() * HALF) * clamped
            val deltaY = (targetRect.center.y - sourceSize.height.toFloat() * HALF) * clamped
            BackReturnGeometry(scaleX, scaleY, deltaX, deltaY, corner)
        }
        else -> {
            val corner = maxCornerRadiusPx.coerceAtLeast(0f) * clamped
            val scale = 1f + (FALLBACK_RETURN_SCALE - 1f) * clamped
            BackReturnGeometry(scale, scale, 0f, 0f, corner)
        }
    }
}

/**
 * Applies a progress-driven predictive-back return transition (scale, translation toward
 * [targetRect], and progressive corner rounding) inside a graphics layer during placement.
 *
 * @param backState progress and completion state for the current gesture
 * @param targetRect destination bounds in root coordinates, or null for a centered scale
 * @param maxCornerRadius corner radius at full progress
 * @return a modifier that transforms the content without moving its layout slot
 */
public fun Modifier.parchmentBackReturnTransition(
    backState: ParchmentBackReturnState,
    targetRect: Rect? = null,
    maxCornerRadius: Dp = DEFAULT_BACK_RETURN_CORNER_DP.dp,
): Modifier {
    require(maxCornerRadius >= 0.dp) { "maxCornerRadius must be nonnegative." }
    return this.then(BackReturnElement(backState, targetRect, maxCornerRadius))
}

private const val ELEMENT_HASH_MULTIPLIER = 31

private class BackReturnElement(
    private val backState: ParchmentBackReturnState,
    private val targetRect: Rect?,
    private val maxCornerRadius: Dp,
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

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is BackReturnElement &&
            backState == other.backState &&
            targetRect == other.targetRect &&
            maxCornerRadius == other.maxCornerRadius
    }

    override fun hashCode(): Int {
        var result = backState.hashCode()
        result = ELEMENT_HASH_MULTIPLIER * result + (targetRect?.hashCode() ?: 0)
        return ELEMENT_HASH_MULTIPLIER * result + maxCornerRadius.hashCode()
    }
}

private class BackReturnNode(
    private var backState: ParchmentBackReturnState,
    private var targetRect: Rect?,
    private var maxCornerRadius: Dp,
) : Modifier.Node(),
    LayoutModifierNode,
    LayoutAwareModifierNode {
    private val shapeCache = BackReturnShapeCache()
    private var origin = Offset.Zero

    override fun onPlaced(coordinates: LayoutCoordinates) {
        // This node owns the untransformed slot above the child's return layer.
        origin = coordinates.positionInRoot()
    }

    fun updateTarget(
        nextBackState: ParchmentBackReturnState,
        nextTargetRect: Rect?,
        nextMaxCornerRadius: Dp,
    ) {
        val changed =
            backState !== nextBackState ||
                targetRect != nextTargetRect ||
                maxCornerRadius != nextMaxCornerRadius
        backState = nextBackState
        targetRect = nextTargetRect
        maxCornerRadius = nextMaxCornerRadius
        if (changed && isAttached) {
            invalidatePlacement()
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        val sourceSize = IntSize(placeable.width, placeable.height)
        return layout(placeable.width, placeable.height) {
            val localTarget = targetRect?.translate(-origin)
            placeable.placeWithLayer(0, 0) {
                val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
                val maxCornerPx = maxCornerRadius.toPx()
                val geometry =
                    computeBackReturnGeometry(
                        progress = backState.progress,
                        sourceSize = sourceSize,
                        targetRect = localTarget,
                        maxCornerRadiusPx = maxCornerPx,
                        reducedMotion = reduced,
                    )
                scaleX = geometry.scaleX
                scaleY = geometry.scaleY
                translationX = geometry.translationX
                translationY = geometry.translationY
                alpha = geometry.alpha
                val resolvedShape = shapeCache.shapeFor(geometry.cornerRadiusPx)
                clip = resolvedShape != null
                shape = resolvedShape ?: RectangleShape
            }
        }
    }
}
