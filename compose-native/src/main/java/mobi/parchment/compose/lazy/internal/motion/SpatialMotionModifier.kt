// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.motion

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.ParchmentMotionTransformScope
import mobi.parchment.compose.lazy.ParchmentProjectedBounds
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentZIndexProvider
import mobi.parchment.compose.lazy.chainZIndexParentData

private const val HASH_MULTIPLIER = 31
internal const val FOCUS_Z_INDEX_BOOST: Float = 50f
private const val BAND_1_OFFSET = 0.08f
private const val BAND_1_SPAN = 0.22f
private const val BAND_1_WEIGHT = 0.35f
private const val BAND_2_OFFSET = 0.14f
private const val BAND_2_SPAN = 0.10f
private const val BAND_2_WEIGHT = 0.55f
private const val BAND_3_OFFSET = 0.24f
private const val BAND_3_SPAN = 0.14f
private const val BAND_3_WEIGHT = 0.22f

internal class CardTransformElement(
    private val state: ParchmentState,
    private val itemIndex: Int,
    private val policy: Any,
    private val candidateOverscanPx: Int,
    private val cullOffscreen: Boolean,
    private val clipShape: Shape? = null,
) : ModifierNodeElement<CardTransformNode>() {
    override fun create(): CardTransformNode =
        CardTransformNode(
            state,
            itemIndex,
            policy,
            candidateOverscanPx,
            cullOffscreen,
            clipShape,
        )

    override fun update(node: CardTransformNode) {
        node.clipShape = clipShape
        node.updateTarget(state, itemIndex, policy, candidateOverscanPx, cullOffscreen)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentCardTransform"
        properties["itemIndex"] = itemIndex
        properties["policy"] = policy
        properties["candidateOverscanPx"] = candidateOverscanPx
        properties["cullOffscreen"] = cullOffscreen
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CardTransformElement) return false
        val targetMatch = state == other.state && itemIndex == other.itemIndex && policy == other.policy
        return targetMatch &&
            candidateOverscanPx == other.candidateOverscanPx &&
            cullOffscreen == other.cullOffscreen &&
            clipShape == other.clipShape
    }

    override fun hashCode(): Int {
        var result = state.hashCode()
        result = HASH_MULTIPLIER * result + itemIndex
        result = HASH_MULTIPLIER * result + policy.hashCode()
        result = HASH_MULTIPLIER * result + candidateOverscanPx
        result = HASH_MULTIPLIER * result + cullOffscreen.hashCode()
        return HASH_MULTIPLIER * result + (clipShape?.hashCode() ?: 0)
    }
}

internal class CardTransformNode(
    private var state: ParchmentState,
    private var itemIndex: Int,
    private var policy: Any,
    private var candidateOverscanPx: Int,
    private var cullOffscreen: Boolean,
    internal var clipShape: Shape? = null,
) : Modifier.Node(),
    LayoutModifierNode,
    ParentDataModifierNode,
    FocusEventModifierNode,
    FocusPropertiesModifierNode,
    ParchmentZIndexProvider {
    private val transformLayer: GraphicsLayerScope.() -> Unit = {
        val scope = currentScope(encodeSignedDensity(density, isRtl))
        applyScopeToLayer(this, scope ?: IDENTITY_SCOPE, clipShape)
    }
    private var lastLayoutDirection: LayoutDirection = LayoutDirection.Ltr
    private var lastDensity: Float = 1f
    private var isFocused: Boolean = false
    private var appliedClipShape: Shape? = clipShape

    fun updateTarget(
        nextState: ParchmentState,
        nextItemIndex: Int,
        nextPolicy: Any,
        nextOverscanPx: Int,
        nextCullOffscreen: Boolean,
    ) {
        val zOrderTargetChanged = state !== nextState || itemIndex != nextItemIndex || policy != nextPolicy
        val changed =
            zOrderTargetChanged ||
                candidateOverscanPx != nextOverscanPx ||
                cullOffscreen != nextCullOffscreen ||
                appliedClipShape != clipShape
        val previousState = state
        state = nextState
        itemIndex = nextItemIndex
        policy = nextPolicy
        candidateOverscanPx = nextOverscanPx
        cullOffscreen = nextCullOffscreen
        appliedClipShape = clipShape
        if (changed && isAttached) {
            invalidatePlacement()
            if (zOrderTargetChanged) {
                notifyParentZIndexChanged(previousState, nextState)
            }
        }
    }

    override fun onFocusEvent(focusState: FocusState) {
        val nextFocused = focusState.isFocused || focusState.hasFocus
        if (isFocused != nextFocused) {
            isFocused = nextFocused
            if (isAttached) {
                notifyParentZIndexChanged(state, state)
            }
        }
    }

    override fun onDetach() {
        if (isFocused) {
            isFocused = false
            notifyParentZIndexChanged(state, state)
        }
    }

    private val isRtl: Boolean
        get() =
            (if (isAttached) requireLayoutDirection() else lastLayoutDirection) == LayoutDirection.Rtl

    private val signedDensity: Float
        get() =
            encodeSignedDensity(if (isAttached) requireDensity().density else lastDensity, isRtl)

    private val reducedMotion: Boolean
        get() =
            isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f

    private fun currentScope(density: Float): ParchmentMotionTransformScope? {
        val info = if (reducedMotion) null else state.layoutInfo
        val item = info?.findVisibleItem(itemIndex) ?: return null
        return resolveMotionFrameCache(state).evaluateCached(info, item, policy, readLiveScrollVelocity(state), density)
    }

    override fun applyFocusProperties(focusProperties: FocusProperties) {
        val scope = Snapshot.withoutReadObservation { currentScope(signedDensity) }
        if (scope?.visible == false) focusProperties.canFocus = false
    }

    override fun Density.modifyParentData(parentData: Any?): Any =
        chainZIndexParentData(
            parentData = parentData,
            provider = this@CardTransformNode,
        )

    override fun resolveZIndex(): Float {
        check(state.scrollEngine.zOrderRevision >= 0)
        val scope = Snapshot.withoutReadObservation { currentScope(signedDensity) }
        return when {
            scope != null -> effectiveZ(scope)
            reducedMotion && isFocused -> FOCUS_Z_INDEX_BOOST
            else -> 0f
        }
    }

    private fun effectiveZ(scope: ParchmentMotionTransformScope): Float {
        val z = if (scope.zIndex.isFinite()) scope.zIndex else 0f
        return if (isFocused && scope.visible) z + FOCUS_Z_INDEX_BOOST else z
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        lastLayoutDirection = layoutDirection
        lastDensity = density
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            if (cullOffscreen) {
                placeWithCulling(placeable)
            } else {
                placeable.placeWithLayer(0, 0, layerBlock = transformLayer)
            }
        }
    }

    private fun Placeable.PlacementScope.placeWithCulling(placeable: Placeable) {
        val info = state.layoutInfo
        val item = if (reducedMotion) null else info.findVisibleItem(itemIndex)
        val scope =
            if (item == null) {
                IDENTITY_SCOPE
            } else {
                val density = signedDensity
                val cache = resolveMotionFrameCache(state)
                val transform = cache.evaluateCached(info, item, policy, readLiveScrollVelocity(state), density)
                val visible =
                    ParchmentProjectedBounds.isScopeVisibleAfterProjection(
                        origin = Offset(item.offset.x.toFloat(), item.offset.y.toFloat()),
                        size = Size(placeable.width.toFloat(), placeable.height.toFloat()),
                        scope = transform,
                        signedDensity = density,
                        info = info,
                    )
                if (!visible) return
                transform
            }
        placeable.placeWithLayer(0, 0, zIndex = effectiveZ(scope), layerBlock = transformLayer)
    }
}

private val IDENTITY_SCOPE = ParchmentMotionTransformScope()

internal fun notifyParentZIndexChanged(
    previousState: ParchmentState,
    nextState: ParchmentState,
) {
    nextState.scrollEngine.notifyZOrderChanged()
    if (previousState !== nextState) {
        previousState.scrollEngine.notifyZOrderChanged()
    }
}

internal fun applyScopeToLayer(
    layer: GraphicsLayerScope,
    scope: ParchmentMotionTransformScope,
    clipShape: Shape? = null,
) {
    layer.scaleX = scope.scaleX.coerceAtLeast(0f)
    layer.scaleY = scope.scaleY.coerceAtLeast(0f)
    layer.alpha = if (scope.visible) scope.alpha.coerceIn(0f, 1f) else 0f
    layer.translationX = scope.translationX
    layer.translationY = scope.translationY
    layer.rotationX = scope.rotationX
    layer.rotationY = scope.rotationY
    layer.rotationZ = scope.rotationZ
    layer.transformOrigin = scope.transformOrigin
    layer.cameraDistance = resolveSafeLayerCameraDistance(scope.cameraDistance, layer.density, layer.size)
    layer.shadowElevation = if (scope.shadowElevation.isFinite()) scope.shadowElevation.coerceAtLeast(0f) else 0f
    if (clipShape != null) {
        layer.shape = clipShape
        layer.clip = true
    } else {
        layer.clip = scope.clip
    }
}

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
        result = HASH_MULTIPLIER * result + itemIndex
        result = HASH_MULTIPLIER * result + policy.hashCode()
        return HASH_MULTIPLIER * result + (clipShape?.hashCode() ?: 0)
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
    private var layerBounds: Rect = Rect.Zero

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
            val scope = resolveMotionFrameCache(state).evaluateCached(info, item, policy, velocity, signedDensity)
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
        when {
            !hasShading -> drawContent()
            clipShape != null -> {
                // The preceding transform layer clips content and shading to the same explicit shape.
                drawContent()
                drawSurfaceShading(dim, spec, horizontal, BlendMode.SrcOver)
            }
            else -> {
                val paint = layerPaint ?: Paint().also { layerPaint = it }
                val canvas = drawContext.canvas
                if (layerBounds.size != size) layerBounds = Rect(Offset.Zero, size)
                canvas.saveLayer(layerBounds, paint)
                try {
                    drawContent()
                    drawSurfaceShading(dim, spec, horizontal, BlendMode.SrcAtop)
                } finally {
                    canvas.restore()
                }
            }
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
            drawSpecularBand(horizontal, BAND_1_OFFSET, BAND_1_SPAN, spec * BAND_1_WEIGHT, blendMode)
            drawSpecularBand(horizontal, BAND_2_OFFSET, BAND_2_SPAN, spec * BAND_2_WEIGHT, blendMode)
            drawSpecularBand(horizontal, BAND_3_OFFSET, BAND_3_SPAN, spec * BAND_3_WEIGHT, blendMode)
        }
    }

    private fun DrawScope.drawSpecularBand(
        horizontal: Boolean,
        start: Float,
        span: Float,
        alpha: Float,
        blendMode: BlendMode,
    ) {
        val offset = if (horizontal) Offset(size.width * start, 0f) else Offset(0f, size.height * start)
        val band = if (horizontal) Size(size.width * span, size.height) else Size(size.width, size.height * span)
        drawRect(Color.White, topLeft = offset, size = band, alpha = alpha, blendMode = blendMode)
    }
}
