// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.SoundEffectConstants
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import kotlin.math.roundToInt

internal const val TV_OVERSCAN_HORIZONTAL_DP: Int = 48
internal const val TV_OVERSCAN_VERTICAL_DP: Int = 27
internal const val TV_TEXT_SCALE: Float = 1.12f
internal const val TV_PIVOT_FRACTION: Float = 0.25f

private const val TV_FOCUS_STROKE_DP: Float = 3f
private const val TV_FOCUS_SCALE: Float = 1.04f
private const val TV_FOCUS_Z_INDEX: Float = 8f
private const val HALF: Float = 0.5f
private const val HASH_PRIME: Int = 31

@Immutable
internal data class ShowcaseTvConfig(
    val isTv: Boolean = false,
    val overscanHorizontalDp: Int = 0,
    val overscanVerticalDp: Int = 0,
    val textScale: Float = 1f,
) {
    companion object {
        val Phone: ShowcaseTvConfig =
            ShowcaseTvConfig(
                isTv = false,
                overscanHorizontalDp = 0,
                overscanVerticalDp = 0,
                textScale = 1f,
            )

        val Tv: ShowcaseTvConfig =
            ShowcaseTvConfig(
                isTv = true,
                overscanHorizontalDp = TV_OVERSCAN_HORIZONTAL_DP,
                overscanVerticalDp = TV_OVERSCAN_VERTICAL_DP,
                textScale = TV_TEXT_SCALE,
            )

        fun television(context: Context): ShowcaseTvConfig {
            val resources = context.resources
            val density = resources.displayMetrics.density
            return Tv.copy(
                overscanHorizontalDp = (resources.getDimension(R.dimen.coastal_tv_overscan_h) / density).roundToInt(),
                overscanVerticalDp = (resources.getDimension(R.dimen.coastal_tv_overscan_v) / density).roundToInt(),
            )
        }
    }
}

internal val LocalShowcaseTvConfig: ProvidableCompositionLocal<ShowcaseTvConfig> =
    staticCompositionLocalOf { ShowcaseTvConfig.Phone }

@Stable
internal class ShowcaseTvFocusHost {
    var modalDepth: Int by mutableIntStateOf(0)
        private set

    val railControlsRequester: FocusRequester = FocusRequester()
    var railControlsAttached: Boolean = false

    val stageContentRequester: FocusRequester = FocusRequester()
    var stageContentAttached: Boolean = false

    val stagePrimaryRequester: FocusRequester = FocusRequester()
    var stagePrimaryAttached: Boolean = false

    var controlsOpenedFromTrigger: Boolean = false
    private var hasSavedStageFocus: Boolean = false
    private var lastFocusedStageNode: FocusRequesterModifierNode? = null
    private var savedControlsReturnNode: FocusRequesterModifierNode? = null

    val isModalActive: Boolean
        get() = modalDepth > 0

    fun pushModal() {
        modalDepth++
    }

    fun popModal() {
        modalDepth = (modalDepth - 1).coerceAtLeast(0)
    }

    fun onStageItemFocused(node: FocusRequesterModifierNode) {
        if (!isModalActive) {
            lastFocusedStageNode = node
        }
    }

    fun onStageItemDetached(node: FocusRequesterModifierNode) {
        if (lastFocusedStageNode === node) lastFocusedStageNode = null
        if (savedControlsReturnNode === node) savedControlsReturnNode = null
    }

    fun captureStageFocusBeforeControls() {
        savedControlsReturnNode = lastFocusedStageNode
        hasSavedStageFocus = stageContentAttached && stageContentRequester.saveFocusedChild()
    }

    fun restoreStageFocusAfterControls(): Boolean {
        val savedNode = savedControlsReturnNode
        savedControlsReturnNode = null
        val restoredNode = savedNode != null && savedNode.node.isAttached && savedNode.requestFocus()
        val restoredGroup =
            !restoredNode && hasSavedStageFocus && stageContentAttached && stageContentRequester.restoreFocusedChild()
        hasSavedStageFocus = false
        return if (restoredNode || restoredGroup) true else requestStageContentFocus()
    }

    fun requestRailControlsFocus(): Boolean = if (railControlsAttached) railControlsRequester.requestFocus() else false

    fun requestStageContentFocus(): Boolean =
        when {
            stagePrimaryAttached && stagePrimaryRequester.requestFocus() -> true
            stageContentAttached -> stageContentRequester.requestFocus()
            else -> false
        }
}

internal val LocalShowcaseTvFocusHost: ProvidableCompositionLocal<ShowcaseTvFocusHost> =
    staticCompositionLocalOf { ShowcaseTvFocusHost() }

internal fun resolveShowcaseTvConfig(
    context: Context,
    tvModeOverride: Boolean? = null,
): ShowcaseTvConfig {
    if (tvModeOverride != null) {
        return if (tvModeOverride) ShowcaseTvConfig.television(context) else ShowcaseTvConfig.Phone
    }
    val uiModeType = context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
    val isTelevisionUi = uiModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    return if (isTelevisionUi || hasLeanback) ShowcaseTvConfig.television(context) else ShowcaseTvConfig.Phone
}

@Immutable
internal object ShowcaseTvKeys {
    fun isNextModeKey(key: Key): Boolean = key == Key.ButtonR1 || key == Key.ChannelUp

    fun isPrevModeKey(key: Key): Boolean = key == Key.ButtonL1 || key == Key.ChannelDown

    fun isMenuKey(key: Key): Boolean = key == Key.Menu || key == Key.ButtonStart

    fun isBackKey(key: Key): Boolean = key == Key.Escape || key == Key.ButtonB

    fun isConfirmKey(key: Key): Boolean =
        key == Key.DirectionCenter ||
            key == Key.Enter ||
            key == Key.NumPadEnter ||
            key == Key.ButtonA
}

internal fun FocusRequester.requestFocusIfAttached(attached: Boolean) {
    if (attached && !requestFocus()) {
        return
    }
}

internal fun Modifier.showcaseKeyDownHandler(onKeyDown: (Key) -> Boolean): Modifier =
    onKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) onKeyDown(event.key) else false
    }

internal fun Modifier.showcasePreviewKeyDownHandler(onKeyDown: (Key) -> Boolean): Modifier =
    onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) onKeyDown(event.key) else false
    }

internal fun Modifier.tvFocusBlocked(blocked: Boolean): Modifier =
    if (blocked) {
        this
            .focusProperties {
                canFocus = false
                onEnter = { cancelFocusChange() }
            }.focusGroup()
    } else {
        this
    }

internal fun Modifier.tvFocusTrapGroup(): Modifier =
    this
        .focusProperties {
            onExit = { cancelFocusChange() }
        }.focusGroup()

/**
 * Zero-recomposition Compose [IndicationNodeFactory] installed via `LocalIndication` so every
 * clickable button, chip, and card draws a high-contrast 3dp Coastal focus halo and focus wash
 * strictly in the draw phase without triggering recompositions.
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
    private var isFocused: Boolean = false
    private var isPressed: Boolean = false
    private var isHovered: Boolean = false

    override fun onAttach() {
        coroutineScope.launch {
            var focusCount = 0
            var pressCount = 0
            var hoverCount = 0
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is FocusInteraction.Focus -> focusCount++
                    is FocusInteraction.Unfocus -> focusCount = (focusCount - 1).coerceAtLeast(0)
                    is PressInteraction.Press -> pressCount++
                    is PressInteraction.Release, is PressInteraction.Cancel ->
                        pressCount = (pressCount - 1).coerceAtLeast(0)
                    is HoverInteraction.Enter -> hoverCount++
                    is HoverInteraction.Exit -> hoverCount = (hoverCount - 1).coerceAtLeast(0)
                }
                val nextFocused = focusCount > 0
                val nextPressed = pressCount > 0
                val nextHovered = hoverCount > 0
                if (nextFocused != isFocused || nextPressed != isPressed || nextHovered != isHovered) {
                    isFocused = nextFocused
                    isPressed = nextPressed
                    isHovered = nextHovered
                    invalidateDraw()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (isFocused || isPressed || isHovered) {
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
        if (isFocused && isAttached) {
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
