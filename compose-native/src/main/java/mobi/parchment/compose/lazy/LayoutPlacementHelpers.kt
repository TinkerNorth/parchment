// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.LayoutDirection

private const val SPECULAR_BAND_1_OFFSET = 0.08f
private const val SPECULAR_BAND_1_SPAN = 0.22f
private const val SPECULAR_BAND_1_WEIGHT = 0.35f
private const val SPECULAR_BAND_2_OFFSET = 0.14f
private const val SPECULAR_BAND_2_SPAN = 0.10f
private const val SPECULAR_BAND_2_WEIGHT = 0.55f
private const val SPECULAR_BAND_3_OFFSET = 0.24f
private const val SPECULAR_BAND_3_SPAN = 0.14f
private const val SPECULAR_BAND_3_WEIGHT = 0.22f

internal fun resolvePlacedZIndex(
    placeable: Placeable,
    baseZIndex: Float = 0f,
): Float {
    val dynamicZ = extractZIndexProvider(placeable.parentData)?.resolveZIndex() ?: 0f
    return baseZIndex + dynamicZ
}

internal fun Placeable.PlacementScope.placeAnimatedItems(
    placed: List<MeasuredTilePlacement>,
    animator: ParchmentItemAnimator,
) {
    if (!animator.hasActiveAnimations) {
        for (index in placed.indices) {
            val item = placed[index]
            val z = resolvePlacedZIndex(item.placeable)
            item.placeable.place(item.offset, zIndex = z)
            val extras = item.extraPlaceables ?: continue
            for (i in extras.indices) {
                extras[i].place(item.offset, zIndex = z)
            }
        }
        return
    }
    val revision = animator.frameRevision
    check(revision >= 0)
    for (index in placed.indices) {
        val item = placed[index]
        val z = resolvePlacedZIndex(item.placeable)
        val animated = animator.placementFor(item.key, item.offset)
        placeSingleAnimated(item.placeable, animated, z)
        val extras = item.extraPlaceables ?: continue
        for (i in extras.indices) {
            placeExtraAnimated(extras[i], animated, z)
        }
    }
}

internal fun Placeable.PlacementScope.placeSingleAnimated(
    placeable: Placeable,
    animated: ItemAnimationPlacement,
    zIndex: Float,
) {
    val layer = animated.layer
    if (layer != null) {
        layer.alpha = animated.alpha
        placeable.placeWithLayer(animated.offset, layer, zIndex = zIndex)
    } else if (animated.alpha < 1f) {
        placeable.placeWithLayer(animated.offset, zIndex = zIndex) { alpha = animated.alpha }
    } else {
        placeable.place(animated.offset, zIndex = zIndex)
    }
}

internal fun Placeable.PlacementScope.placeExtraAnimated(
    placeable: Placeable,
    animated: ItemAnimationPlacement,
    zIndex: Float,
) {
    if (animated.alpha < 1f) {
        placeable.placeWithLayer(animated.offset, zIndex = zIndex) { alpha = animated.alpha }
    } else {
        placeable.place(animated.offset, zIndex = zIndex)
    }
}

private const val ELEMENT_HASH_MULTIPLIER = 31

internal class CardSurfaceDrawElement(
    private val state: ParchmentState,
    private val itemIndex: Int,
    private val policy: Any,
    private val clipShape: Shape? = null,
) : ModifierNodeElement<CardSurfaceDrawNode>() {
    override fun create(): CardSurfaceDrawNode = CardSurfaceDrawNode(state, itemIndex, policy, clipShape)

    override fun update(node: CardSurfaceDrawNode) {
        node.updateTarget(state, itemIndex, policy, clipShape)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentSurfaceShading"
        properties["itemIndex"] = itemIndex
        properties["policy"] = policy
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is CardSurfaceDrawElement &&
            state == other.state &&
            itemIndex == other.itemIndex &&
            policy == other.policy &&
            clipShape == other.clipShape
    }

    override fun hashCode(): Int {
        var result = state.hashCode()
        result = ELEMENT_HASH_MULTIPLIER * result + itemIndex
        result = ELEMENT_HASH_MULTIPLIER * result + policy.hashCode()
        return ELEMENT_HASH_MULTIPLIER * result + (clipShape?.hashCode() ?: 0)
    }
}

internal class CardSurfaceDrawNode(
    private var state: ParchmentState,
    private var itemIndex: Int,
    private var policy: Any,
    private var clipShape: Shape? = null,
) : Modifier.Node(),
    DrawModifierNode {
    private var layerPaint: Paint? = null
    private var cachedClipPath: Path? = null
    private var cachedPathSize: Size = Size.Unspecified
    private var cachedPathDensity: Float = Float.NaN
    private var cachedPathDirection: LayoutDirection = LayoutDirection.Ltr
    private var cachedPathShape: Shape? = null

    fun updateTarget(
        nextState: ParchmentState,
        nextItemIndex: Int,
        nextPolicy: Any,
        nextClipShape: Shape? = clipShape,
    ) {
        val changed =
            state !== nextState || itemIndex != nextItemIndex || policy != nextPolicy || clipShape != nextClipShape
        state = nextState
        itemIndex = nextItemIndex
        policy = nextPolicy
        clipShape = nextClipShape
        if (changed && isAttached) {
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val reduced = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        val info = if (reduced || policy is DirectLayerTransformPolicy) null else state.layoutInfo
        val item = info?.findVisibleItem(itemIndex)
        if (info == null || item == null) {
            drawContent()
        } else {
            val velocity = readLiveScrollVelocity(state)
            val signedDensity = encodeSignedDensity(density, layoutDirection == LayoutDirection.Rtl)
            val scope =
                state.scrollEngine.spatialEvalCache.evaluateCached(info, item, policy, velocity, signedDensity)
            if (scope.visible) {
                drawVisibleContentWithShading(scope, info.orientation == Orientation.Horizontal)
            }
        }
    }

    private fun ContentDrawScope.drawVisibleContentWithShading(
        scope: ParchmentMotionTransformScope,
        horizontal: Boolean,
    ) {
        val dim = if (scope.dimAlpha.isFinite()) scope.dimAlpha.coerceIn(0f, 1f) else 0f
        val spec =
            if (scope.specularIntensity.isFinite()) {
                scope.specularIntensity.coerceIn(0f, 1f)
            } else {
                0f
            }
        val hasShading = (dim > 0f || spec > 0f) && size.width > 0f && size.height > 0f
        val activeShape = clipShape
        when {
            !hasShading -> drawContent()
            activeShape != null || scope.clip -> drawClippedSrcOverShading(dim, spec, horizontal, activeShape)
            else -> {
                val paint = layerPaint ?: Paint().also { layerPaint = it }
                val canvas = drawContext.canvas
                canvas.saveLayer(Rect(Offset.Zero, size), paint)
                try {
                    drawContent()
                    drawSurfaceShading(dim, spec, horizontal, BlendMode.SrcAtop)
                } finally {
                    canvas.restore()
                }
            }
        }
    }

    private fun ContentDrawScope.drawClippedSrcOverShading(
        dim: Float,
        spec: Float,
        horizontal: Boolean,
        activeShape: Shape?,
    ) {
        drawContent()
        val clipOutlinePath =
            if (activeShape != null && activeShape !== RectangleShape) {
                resolveClipPath(activeShape)
            } else {
                null
            }
        if (clipOutlinePath != null) {
            clipPath(clipOutlinePath) {
                drawSurfaceShading(dim, spec, horizontal, BlendMode.SrcOver)
            }
        } else {
            clipRect {
                drawSurfaceShading(dim, spec, horizontal, BlendMode.SrcOver)
            }
        }
    }

    private fun ContentDrawScope.resolveClipPath(shape: Shape): Path? {
        val matches =
            cachedPathShape == shape &&
                cachedPathSize == size &&
                cachedPathDensity == density &&
                cachedPathDirection == layoutDirection
        if (matches) return cachedClipPath
        val outline = shape.createOutline(size, layoutDirection, this)
        val path =
            if (outline is Outline.Rectangle) {
                null
            } else {
                (cachedClipPath ?: Path()).apply {
                    reset()
                    addOutline(outline)
                }
            }
        cachedClipPath = path
        cachedPathSize = size
        cachedPathDensity = density
        cachedPathDirection = layoutDirection
        cachedPathShape = shape
        return path
    }
}

private fun DrawScope.drawSurfaceShading(
    dim: Float,
    spec: Float,
    horizontal: Boolean,
    blendMode: BlendMode,
) {
    if (dim > 0f) {
        drawRect(color = Color.Black, alpha = dim, blendMode = blendMode)
    }
    if (spec > 0f && size.width > 0f && size.height > 0f) {
        val w = size.width
        val h = size.height
        val alpha1 = spec * SPECULAR_BAND_1_WEIGHT
        val alpha2 = spec * SPECULAR_BAND_2_WEIGHT
        val alpha3 = spec * SPECULAR_BAND_3_WEIGHT
        if (horizontal) {
            drawRect(
                color = Color.White,
                topLeft = Offset(w * SPECULAR_BAND_1_OFFSET, 0f),
                size = Size(w * SPECULAR_BAND_1_SPAN, h),
                alpha = alpha1,
                blendMode = blendMode,
            )
            drawRect(
                color = Color.White,
                topLeft = Offset(w * SPECULAR_BAND_2_OFFSET, 0f),
                size = Size(w * SPECULAR_BAND_2_SPAN, h),
                alpha = alpha2,
                blendMode = blendMode,
            )
            drawRect(
                color = Color.White,
                topLeft = Offset(w * SPECULAR_BAND_3_OFFSET, 0f),
                size = Size(w * SPECULAR_BAND_3_SPAN, h),
                alpha = alpha3,
                blendMode = blendMode,
            )
        } else {
            drawRect(
                color = Color.White,
                topLeft = Offset(0f, h * SPECULAR_BAND_1_OFFSET),
                size = Size(w, h * SPECULAR_BAND_1_SPAN),
                alpha = alpha1,
                blendMode = blendMode,
            )
            drawRect(
                color = Color.White,
                topLeft = Offset(0f, h * SPECULAR_BAND_2_OFFSET),
                size = Size(w, h * SPECULAR_BAND_2_SPAN),
                alpha = alpha2,
                blendMode = blendMode,
            )
            drawRect(
                color = Color.White,
                topLeft = Offset(0f, h * SPECULAR_BAND_3_OFFSET),
                size = Size(w, h * SPECULAR_BAND_3_SPAN),
                alpha = alpha3,
                blendMode = blendMode,
            )
        }
    }
}
