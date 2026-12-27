// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo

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

private fun Placeable.PlacementScope.placeSingleAnimated(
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

private fun Placeable.PlacementScope.placeExtraAnimated(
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

internal data class CardSurfaceDrawElement(
    val state: ParchmentState,
    val itemIndex: Int,
    val policy: Any,
) : ModifierNodeElement<CardSurfaceDrawNode>() {
    override fun create(): CardSurfaceDrawNode = CardSurfaceDrawNode(state, itemIndex, policy)

    override fun update(node: CardSurfaceDrawNode) {
        node.updateTarget(state, itemIndex, policy)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentSurfaceShading"
        properties["itemIndex"] = itemIndex
        properties["policy"] = policy
    }
}

internal class CardSurfaceDrawNode(
    private var state: ParchmentState,
    private var itemIndex: Int,
    private var policy: Any,
) : Modifier.Node(),
    DrawModifierNode {
    private val reusableScope: ParchmentMotionTransformScope = ParchmentMotionTransformScope()
    private val reusablePose: MutableSpatialPose = MutableSpatialPose()

    fun updateTarget(
        nextState: ParchmentState,
        nextItemIndex: Int,
        nextPolicy: Any,
    ) {
        val changed = state !== nextState || itemIndex != nextItemIndex || policy != nextPolicy
        state = nextState
        itemIndex = nextItemIndex
        policy = nextPolicy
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
            return
        }
        populateSpatialPose(info, item, velocityPxPerSec = 0f, target = reusablePose)
        evaluatePolicyIntoScope(policy, reusablePose, reusableScope)
        if (reusableScope.visible) {
            drawContent()
            drawSurfaceShading(reusableScope, info.orientation == Orientation.Horizontal)
        }
    }
}

private fun ContentDrawScope.drawSurfaceShading(
    scope: ParchmentMotionTransformScope,
    horizontal: Boolean,
) {
    val dim = if (scope.dimAlpha.isFinite()) scope.dimAlpha.coerceIn(0f, 1f) else 0f
    if (dim > 0f) {
        drawRect(color = Color.Black, alpha = dim)
    }
    val spec = if (scope.specularIntensity.isFinite()) scope.specularIntensity.coerceIn(0f, 1f) else 0f
    if (spec > 0f && size.width > 0f && size.height > 0f) {
        val w = size.width
        val h = size.height
        val alpha1 = spec * SPECULAR_BAND_1_WEIGHT
        val alpha2 = spec * SPECULAR_BAND_2_WEIGHT
        val alpha3 = spec * SPECULAR_BAND_3_WEIGHT
        if (horizontal) {
            drawRect(Color.White, Offset(w * SPECULAR_BAND_1_OFFSET, 0f), Size(w * SPECULAR_BAND_1_SPAN, h), alpha1)
            drawRect(Color.White, Offset(w * SPECULAR_BAND_2_OFFSET, 0f), Size(w * SPECULAR_BAND_2_SPAN, h), alpha2)
            drawRect(Color.White, Offset(w * SPECULAR_BAND_3_OFFSET, 0f), Size(w * SPECULAR_BAND_3_SPAN, h), alpha3)
        } else {
            drawRect(Color.White, Offset(0f, h * SPECULAR_BAND_1_OFFSET), Size(w, h * SPECULAR_BAND_1_SPAN), alpha1)
            drawRect(Color.White, Offset(0f, h * SPECULAR_BAND_2_OFFSET), Size(w, h * SPECULAR_BAND_2_SPAN), alpha2)
            drawRect(Color.White, Offset(0f, h * SPECULAR_BAND_3_OFFSET), Size(w, h * SPECULAR_BAND_3_SPAN), alpha3)
        }
    }
}
