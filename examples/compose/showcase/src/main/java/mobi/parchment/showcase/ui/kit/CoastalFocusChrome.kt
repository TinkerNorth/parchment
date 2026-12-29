// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import android.view.SoundEffectConstants
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens

private const val TV_FOCUS_STROKE_DP: Float = 3f
private const val TV_FOCUS_SCALE: Float = 1.04f
private const val TV_FOCUS_Z_INDEX: Float = 8f
private const val HALF: Float = 0.5f
private const val HASH_PRIME: Int = 31

/**
 * Zero-recomposition Compose [IndicationNodeFactory] installed via `LocalIndication` so every
 * press and hover share the same palette. The focus modifier alone owns the focus ring.
 */
@Immutable
internal class CoastalFocusIndication(
    private val haloColor: Color,
    private val pressedHaloColor: Color,
    private val focusWashColor: Color,
    private val cornerRadius: Dp,
    private val strokeWidth: Dp = TV_FOCUS_STROKE_DP.dp,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        CoastalFocusIndicationNode(
            interactionSource = interactionSource,
            haloColor = haloColor,
            pressedHaloColor = pressedHaloColor,
            focusWashColor = focusWashColor,
            cornerRadius = cornerRadius,
            strokeWidth = strokeWidth,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CoastalFocusIndication) return false
        return haloColor == other.haloColor &&
            pressedHaloColor == other.pressedHaloColor &&
            focusWashColor == other.focusWashColor &&
            cornerRadius == other.cornerRadius &&
            strokeWidth == other.strokeWidth
    }

    override fun hashCode(): Int {
        var result = haloColor.hashCode()
        result = HASH_PRIME * result + pressedHaloColor.hashCode()
        result = HASH_PRIME * result + focusWashColor.hashCode()
        result = HASH_PRIME * result + cornerRadius.hashCode()
        return HASH_PRIME * result + strokeWidth.hashCode()
    }
}

@Stable
private class CoastalFocusIndicationNode(
    private val interactionSource: InteractionSource,
    private val haloColor: Color,
    private val pressedHaloColor: Color,
    private val focusWashColor: Color,
    private val cornerRadius: Dp,
    private val strokeWidth: Dp,
) : Modifier.Node(),
    DrawModifierNode {
    private var isPressed: Boolean = false
    private var isHovered: Boolean = false

    override fun onAttach() {
        coroutineScope.launch {
            var pressCount = 0
            var hoverCount = 0
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> pressCount++
                    is PressInteraction.Release, is PressInteraction.Cancel ->
                        pressCount = (pressCount - 1).coerceAtLeast(0)
                    is HoverInteraction.Enter -> hoverCount++
                    is HoverInteraction.Exit -> hoverCount = (hoverCount - 1).coerceAtLeast(0)
                }
                val nextPressed = pressCount > 0
                val nextHovered = hoverCount > 0
                if (nextPressed != isPressed || nextHovered != isHovered) {
                    isPressed = nextPressed
                    isHovered = nextHovered
                    invalidateDraw()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (isPressed || isHovered) {
            drawCoastalFocusOverlay(
                washColor = focusWashColor,
                ringColor = if (isPressed) pressedHaloColor else haloColor,
                cornerRadiusPx = cornerRadius.toPx(),
                strokeWidthPx = strokeWidth.toPx(),
            )
        }
    }
}

/**
 * Zero-recomposition 10-foot focus chrome providing a 3dp high-contrast halo, subtle wash, GPU
 * 1.04x focus lift + z-index elevation (only in TV or non-touch keyboard mode so phone touch never
 * leaves scaled cards behind), and optional navigation sound cues.
 */
internal fun Modifier.coastalTvFocusable(
    cornerRadius: Dp = SHOWCASE_CARD_CORNER_DP.dp,
    makeFocusable: Boolean = false,
    scaleOnFocus: Boolean = true,
    trackStageRestore: Boolean = true,
    onFocused: (() -> Unit)? = null,
): Modifier {
    val chrome = this.then(CoastalTvFocusElement(cornerRadius, scaleOnFocus, trackStageRestore, onFocused))
    return if (makeFocusable) chrome.focusable() else chrome
}

@Immutable
private data class CoastalTvFocusElement(
    val cornerRadius: Dp,
    val scaleOnFocus: Boolean,
    val trackStageRestore: Boolean,
    val onFocused: (() -> Unit)?,
) : ModifierNodeElement<CoastalTvFocusNode>() {
    override fun create(): CoastalTvFocusNode =
        CoastalTvFocusNode(
            cornerRadius = cornerRadius,
            scaleOnFocus = scaleOnFocus,
            trackStageRestore = trackStageRestore,
            onFocused = onFocused,
        )

    override fun update(node: CoastalTvFocusNode) {
        node.updateParams(cornerRadius, scaleOnFocus, trackStageRestore, onFocused)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "coastalTvFocusable"
        properties["cornerRadius"] = cornerRadius
        properties["scaleOnFocus"] = scaleOnFocus
        properties["trackStageRestore"] = trackStageRestore
    }
}

@Stable
private class CoastalTvFocusNode(
    private var cornerRadius: Dp,
    private var scaleOnFocus: Boolean,
    private var trackStageRestore: Boolean,
    private var onFocused: (() -> Unit)?,
) : Modifier.Node(),
    FocusEventModifierNode,
    FocusRequesterModifierNode,
    LayoutModifierNode,
    DrawModifierNode,
    CompositionLocalConsumerModifierNode {
    private var isFocused: Boolean = false
    private var registeredFocusHost: ShowcaseTvFocusHost? = null

    fun updateParams(
        nextCornerRadius: Dp,
        nextScaleOnFocus: Boolean,
        nextTrackStageRestore: Boolean,
        nextOnFocused: (() -> Unit)?,
    ) {
        val visualChanged = cornerRadius != nextCornerRadius || scaleOnFocus != nextScaleOnFocus
        cornerRadius = nextCornerRadius
        scaleOnFocus = nextScaleOnFocus
        trackStageRestore = nextTrackStageRestore
        onFocused = nextOnFocused
        if (visualChanged && isAttached) {
            invalidatePlacement()
            invalidateDraw()
        }
    }

    override fun onFocusEvent(focusState: FocusState) {
        val nextFocused = focusState.isFocused
        if (isFocused == nextFocused) return
        isFocused = nextFocused
        if (isAttached) {
            invalidatePlacement()
            invalidateDraw()
            if (nextFocused) {
                if (trackStageRestore) {
                    val host = currentValueOf(LocalShowcaseTvFocusHost)
                    registeredFocusHost = host
                    host.onStageItemFocused(this)
                }
                val tvMode = currentValueOf(LocalShowcaseTvConfig).isTv
                val nonTouch = currentValueOf(LocalInputModeManager).inputMode != InputMode.Touch
                if (tvMode || nonTouch) {
                    currentValueOf(LocalShowcaseTvAudio).playNavigation(
                        view = currentValueOf(LocalView),
                        effect = SoundEffectConstants.NAVIGATION_DOWN,
                    )
                }
                onFocused?.invoke()
            }
        }
    }

    override fun onDetach() {
        isFocused = false
        registeredFocusHost?.onStageItemDetached(this)
        registeredFocusHost = null
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val activeLift = shouldLiftOnFocus()
            val z = if (activeLift) TV_FOCUS_Z_INDEX else 0f
            val scale = if (activeLift && scaleOnFocus && !isReducedMotion()) TV_FOCUS_SCALE else 1f
            if (activeLift) {
                placeable.placeWithLayer(0, 0, zIndex = z) {
                    scaleX = scale
                    scaleY = scale
                }
            } else {
                placeable.place(0, 0)
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (shouldLiftOnFocus()) {
            val tokens = currentValueOf(LocalCoastalTokens)
            drawCoastalFocusOverlay(
                washColor = tokens.colors.surfaces.focus,
                ringColor = tokens.colors.ink.accent,
                cornerRadiusPx = cornerRadius.toPx(),
                strokeWidthPx = TV_FOCUS_STROKE_DP.dp.toPx(),
            )
        }
    }

    private fun shouldLiftOnFocus(): Boolean {
        if (!isFocused || !isAttached) return false
        val tvMode = currentValueOf(LocalShowcaseTvConfig).isTv
        val nonTouch = currentValueOf(LocalInputModeManager).inputMode != InputMode.Touch
        return tvMode || nonTouch
    }

    private fun isReducedMotion(): Boolean {
        val scale = if (isAttached) coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor else null
        return scale == 0f
    }
}

private fun ContentDrawScope.drawCoastalFocusOverlay(
    washColor: Color,
    ringColor: Color,
    cornerRadiusPx: Float,
    strokeWidthPx: Float,
) {
    val maxRadius = minOf(size.width, size.height) * HALF
    val clampedRadius = cornerRadiusPx.coerceIn(0f, maxRadius)
    val radius = CornerRadius(clampedRadius, clampedRadius)
    drawRoundRect(color = washColor, cornerRadius = radius)
    val inset = strokeWidthPx * HALF
    val strokeW = (size.width - strokeWidthPx).coerceAtLeast(0f)
    val strokeH = (size.height - strokeWidthPx).coerceAtLeast(0f)
    val innerRadius = (clampedRadius - inset).coerceAtLeast(0f)
    drawRoundRect(
        color = ringColor,
        topLeft = Offset(inset, inset),
        size = Size(strokeW, strokeH),
        cornerRadius = CornerRadius(innerRadius, innerRadius),
        style = Stroke(width = strokeWidthPx),
    )
}
