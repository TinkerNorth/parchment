// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.collection.MutableLongObjectMap
import androidx.collection.MutableLongSet
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

private const val HASH_MULTIPLIER = 31
internal const val DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR: Float = 0.5f
internal const val DEFAULT_MASK_FADE_START_FRACTION: Float = 0.4f
private const val HALF_DIVISOR = 2
private const val INFO_STORE_PRUNE_THRESHOLD = 64

private val DefaultCarouselItemInfoState: State<ParchmentCarouselItemInfo> =
    mutableStateOf(ParchmentCarouselItemInfo.Default)

/**
 * Immutable per-card clipping progress emitted by [LazyParchmentCarousel] without recomposing
 * item content when observed inside draw or graphics-layer phases.
 *
 * @property maskFraction normalized clipped fraction in `[0f, 1f]` (`0f` unmasked, `1f` collapsed)
 * @property focalFraction normalized exposed fraction in `[0f, 1f]` (`1f` focal, `0f` collapsed)
 * @property exposedExtentPx currently visible clipped main-axis extent of the card in pixels
 * @property fullExtentPx full unclipped main-axis extent of the card in pixels
 */
@Immutable
public class ParchmentCarouselItemInfo(
    public val maskFraction: Float,
    public val focalFraction: Float,
    public val exposedExtentPx: Int,
    public val fullExtentPx: Int,
) {
    init {
        require(maskFraction.isFinite() && maskFraction in 0f..1f) {
            "maskFraction must be finite and in [0f, 1f]."
        }
        require(focalFraction.isFinite() && focalFraction in 0f..1f) {
            "focalFraction must be finite and in [0f, 1f]."
        }
        require(exposedExtentPx >= 0) { "exposedExtentPx must be nonnegative." }
        require(fullExtentPx >= 0) { "fullExtentPx must be nonnegative." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentCarouselItemInfo &&
            maskFraction == other.maskFraction &&
            focalFraction == other.focalFraction &&
            exposedExtentPx == other.exposedExtentPx &&
            fullExtentPx == other.fullExtentPx
    }

    override fun hashCode(): Int {
        var result = maskFraction.hashCode()
        result = HASH_MULTIPLIER * result + focalFraction.hashCode()
        result = HASH_MULTIPLIER * result + exposedExtentPx
        return HASH_MULTIPLIER * result + fullExtentPx
    }

    override fun toString(): String =
        "ParchmentCarouselItemInfo(maskFraction=$maskFraction, focalFraction=$focalFraction, " +
            "exposedExtentPx=$exposedExtentPx, fullExtentPx=$fullExtentPx)"

    public companion object {
        /** Default unmasked item info returned outside a carousel measure pass. */
        public val Default: ParchmentCarouselItemInfo =
            ParchmentCarouselItemInfo(
                maskFraction = 0f,
                focalFraction = 1f,
                exposedExtentPx = 0,
                fullExtentPx = 0,
            )

        internal fun fromExtents(
            exposedExtentPx: Int,
            fullExtentPx: Int,
        ): ParchmentCarouselItemInfo {
            val safeExposed = exposedExtentPx.coerceAtLeast(0)
            val safeFull = fullExtentPx.coerceAtLeast(0)
            val focal =
                if (safeFull <= 0) {
                    0f
                } else {
                    (safeExposed.toFloat() / safeFull.toFloat()).coerceIn(0f, 1f)
                }
            val mask = (1f - focal).coerceIn(0f, 1f)
            return ParchmentCarouselItemInfo(
                maskFraction = mask,
                focalFraction = focal,
                exposedExtentPx = safeExposed,
                fullExtentPx = safeFull,
            )
        }
    }
}

/**
 * Immutable behavioral options for [LazyParchmentCarousel].
 *
 * @property orientation primary scroll axis ([Orientation.Horizontal] or [Orientation.Vertical])
 * @property circular whether the carousel wraps infinitely around both ends
 * @property itemMaskParallaxFactor content alignment factor inside clipped card windows (`0f`
 *     leading-pinned, `0.5f` centered crop, `1f` viewport-fixed reveal)
 * @property tapToFocus whether tapping a cropped non-focal preview card smoothly animates it to
 *     its focal offset
 * @property focusToFocus whether moving Compose focus (such as Android TV D-pad or keyboard focus)
 *     onto a cropped or off-focal card smoothly animates it to its full focal slot
 */
@Immutable
public class ParchmentCarouselOptions(
    public val orientation: Orientation = Orientation.Horizontal,
    public val circular: Boolean = false,
    public val itemMaskParallaxFactor: Float = DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR,
    public val tapToFocus: Boolean = false,
    public val focusToFocus: Boolean = true,
) {
    /**
     * Binary-compatibility constructor for callers compiled before [focusToFocus] was added.
     *
     * @param orientation primary scroll axis
     * @param circular whether the carousel wraps infinitely around both ends
     * @param itemMaskParallaxFactor content alignment factor inside clipped card windows
     * @param tapToFocus whether tapping a cropped non-focal preview card animates it to focal
     */
    @Deprecated(
        message = "Binary compatibility constructor for callers compiled before focusToFocus was added.",
        level = DeprecationLevel.HIDDEN,
    )
    public constructor(
        orientation: Orientation = Orientation.Horizontal,
        circular: Boolean = false,
        itemMaskParallaxFactor: Float = DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR,
        tapToFocus: Boolean = false,
    ) : this(
        orientation = orientation,
        circular = circular,
        itemMaskParallaxFactor = itemMaskParallaxFactor,
        tapToFocus = tapToFocus,
        focusToFocus = true,
    )

    init {
        require(itemMaskParallaxFactor.isFinite() && itemMaskParallaxFactor in 0f..1f) {
            "itemMaskParallaxFactor must be finite and in [0f, 1f]."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentCarouselOptions &&
            orientation == other.orientation &&
            circular == other.circular &&
            itemMaskParallaxFactor == other.itemMaskParallaxFactor &&
            tapToFocus == other.tapToFocus &&
            focusToFocus == other.focusToFocus
    }

    override fun hashCode(): Int {
        var result = orientation.hashCode()
        result = HASH_MULTIPLIER * result + circular.hashCode()
        result = HASH_MULTIPLIER * result + itemMaskParallaxFactor.hashCode()
        result = HASH_MULTIPLIER * result + tapToFocus.hashCode()
        return HASH_MULTIPLIER * result + focusToFocus.hashCode()
    }

    override fun toString(): String =
        "ParchmentCarouselOptions(orientation=$orientation, circular=$circular, " +
            "itemMaskParallaxFactor=$itemMaskParallaxFactor, tapToFocus=$tapToFocus, " +
            "focusToFocus=$focusToFocus)"

    public companion object {
        /** Default horizontal, finite, centered-crop carousel options. */
        public val Default: ParchmentCarouselOptions = ParchmentCarouselOptions()
    }
}

/**
 * CompositionLocal carrying the live [State] of [ParchmentCarouselItemInfo] for the enclosing
 * [LazyParchmentCarousel] card.
 *
 * Reading the `State` holder in composition and deferring `.value` reads to draw or
 * `graphicsLayer` blocks avoids recompositions during scrolling.
 */
public val LocalParchmentCarouselItemInfo: ProvidableCompositionLocal<State<ParchmentCarouselItemInfo>> =
    staticCompositionLocalOf { DefaultCarouselItemInfoState }

/**
 * Receiver scope for [LazyParchmentCarousel] items exposing live mask/focal metrics and
 * zero-recomposition mask fade modifiers.
 */
@Stable
public interface ParchmentCarouselItemScope : ParchmentItemScope {
    /**
     * Live [State] holding the enclosing card's [ParchmentCarouselItemInfo]. Read `.value` inside
     * draw or `graphicsLayer` scopes for zero-recomposition scroll updates.
     */
    public val carouselItemInfo: State<ParchmentCarouselItemInfo>

    /**
     * Fades this element's alpha from `1f` down to [minAlpha] as [carouselItemInfo]'s
     * `maskFraction` rises above [startMaskFraction], strictly inside graphics-layer placement
     * without recomposing item content.
     *
     * @param minAlpha target opacity in `[0f, 1f]` when completely masked
     * @param startMaskFraction mask fraction in `[0f, 1f]` at which fading begins
     * @return modified [Modifier] applying draw/layer-phase mask fade
     */
    public fun Modifier.maskClipFade(
        minAlpha: Float = 0f,
        startMaskFraction: Float = DEFAULT_MASK_FADE_START_FRACTION,
    ): Modifier
}

/**
 * Returns the live [State] of [ParchmentCarouselItemInfo] for the enclosing
 * [LazyParchmentCarousel] item without subscribing composition to per-frame scroll updates.
 *
 * @return live [State] holder updated during carousel measure passes
 */
@Composable
public fun rememberCarouselItemInfo(): State<ParchmentCarouselItemInfo> = LocalParchmentCarouselItemInfo.current

/**
 * Remembers a [ParchmentCarouselItemScope] bound to the enclosing [LazyParchmentCarousel] item's
 * live [ParchmentCarouselItemInfo] state.
 *
 * @return scoped [ParchmentCarouselItemScope] for the current carousel card
 */
@Composable
public fun rememberParchmentCarouselItemScope(): ParchmentCarouselItemScope {
    val infoState = LocalParchmentCarouselItemInfo.current
    return remember(infoState) { ParchmentCarouselItemScopeImpl(infoState) }
}

/**
 * Fades this element's alpha from `1f` down to [minAlpha] as the enclosing carousel card's
 * `maskFraction` exceeds [startMaskFraction], reading [LocalParchmentCarouselItemInfo] strictly
 * during graphics-layer placement so scrolling triggers zero recompositions.
 *
 * @param minAlpha target opacity in `[0f, 1f]` when completely masked
 * @param startMaskFraction mask fraction in `[0f, 1f]` at which fading begins
 * @return modified [Modifier] applying draw/layer-phase mask fade
 */
public fun Modifier.maskClipFade(
    minAlpha: Float = 0f,
    startMaskFraction: Float = DEFAULT_MASK_FADE_START_FRACTION,
): Modifier {
    require(minAlpha.isFinite() && minAlpha in 0f..1f) { "minAlpha must be finite and in [0f, 1f]." }
    require(startMaskFraction.isFinite() && startMaskFraction in 0f..1f) {
        "startMaskFraction must be finite and in [0f, 1f]."
    }
    return this.then(
        MaskClipFadeElement(
            explicitInfo = null,
            minAlpha = minAlpha,
            startMaskFraction = startMaskFraction,
        ),
    )
}

internal fun computeMaskClipFadeAlpha(
    maskFraction: Float,
    minAlpha: Float,
    startMaskFraction: Float,
): Float {
    val clampedMask = if (maskFraction.isFinite()) maskFraction.coerceIn(0f, 1f) else 0f
    val clampedMin = minAlpha.coerceIn(0f, 1f)
    val clampedStart = startMaskFraction.coerceIn(0f, 1f)
    return when {
        clampedMask >= 1f -> clampedMin
        clampedMask <= clampedStart -> 1f
        else -> {
            val t = ((clampedMask - clampedStart) / (1f - clampedStart)).coerceIn(0f, 1f)
            (1f - t * (1f - clampedMin)).coerceIn(clampedMin, 1f)
        }
    }
}

internal fun computeCarouselContentShiftPx(
    fullExtentPx: Int,
    exposedExtentPx: Int,
    parallaxFactor: Float,
): Int {
    val cropped = (fullExtentPx - exposedExtentPx).coerceAtLeast(0)
    if (cropped == 0) return 0
    val factor = parallaxFactor.coerceIn(0f, 1f)
    return when (factor) {
        0f -> 0
        DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR -> -(cropped / HALF_DIVISOR)
        1f -> -cropped
        else -> -(cropped.toFloat() * factor).roundToInt()
    }
}

internal suspend fun AwaitPointerEventScope.awaitCarouselTapWithinSlop(
    down: PointerInputChange,
    slop: Float,
): PointerInputChange? {
    if (down.isConsumed || currentEvent.changes.size > 1) return null
    var upChange: PointerInputChange? = null
    var valid = true
    while (valid && upChange == null) {
        val event = awaitPointerEvent(pass = PointerEventPass.Main)
        val change = event.changes.firstOrNull { it.id == down.id }
        val movedPastSlop = change != null && (change.position - down.position).getDistance() > slop
        when {
            event.changes.size > 1 || change == null || change.isConsumed || movedPastSlop -> valid = false
            !change.pressed -> upChange = change
        }
    }
    return if (valid) upChange else null
}

internal class ParchmentCarouselItemScopeImpl(
    override val carouselItemInfo: State<ParchmentCarouselItemInfo>,
) : ParchmentCarouselItemScope,
    ParchmentItemScope by ParchmentItemScopeImpl {
    override fun Modifier.maskClipFade(
        minAlpha: Float,
        startMaskFraction: Float,
    ): Modifier {
        require(minAlpha.isFinite() && minAlpha in 0f..1f) { "minAlpha must be finite and in [0f, 1f]." }
        require(startMaskFraction.isFinite() && startMaskFraction in 0f..1f) {
            "startMaskFraction must be finite and in [0f, 1f]."
        }
        return this.then(MaskClipFadeElement(carouselItemInfo, minAlpha, startMaskFraction))
    }
}

internal class CarouselItemInfoStore {
    private val states = MutableLongObjectMap<MutableState<ParchmentCarouselItemInfo>>()

    @JvmField var focusController: CarouselLayoutController? = null

    fun stateFor(key: Long): State<ParchmentCarouselItemInfo> {
        val existing = states[key]
        if (existing != null) return existing
        val created = mutableStateOf(ParchmentCarouselItemInfo.Default)
        states[key] = created
        return created
    }

    fun update(
        key: Long,
        exposedExtentPx: Int,
        fullExtentPx: Int,
    ) {
        Snapshot.withoutReadObservation {
            val existing = states[key]
            if (existing == null) {
                states[key] = mutableStateOf(ParchmentCarouselItemInfo.fromExtents(exposedExtentPx, fullExtentPx))
            } else {
                val current = existing.value
                if (current.exposedExtentPx != exposedExtentPx || current.fullExtentPx != fullExtentPx) {
                    existing.value = ParchmentCarouselItemInfo.fromExtents(exposedExtentPx, fullExtentPx)
                }
            }
        }
    }

    fun pruneOutside(activeKeys: MutableLongSet) {
        if (states.size <= INFO_STORE_PRUNE_THRESHOLD) return
        states.removeIf { key, _ -> key !in activeKeys }
    }

    fun clear() {
        states.clear()
        focusController = null
    }
}

private const val ELEMENT_HASH_MULTIPLIER = 31

private class MaskClipFadeElement(
    private val explicitInfo: State<ParchmentCarouselItemInfo>?,
    private val minAlpha: Float,
    private val startMaskFraction: Float,
) : ModifierNodeElement<MaskClipFadeNode>() {
    override fun create(): MaskClipFadeNode = MaskClipFadeNode(explicitInfo, minAlpha, startMaskFraction)

    override fun update(node: MaskClipFadeNode) {
        node.updateParams(explicitInfo, minAlpha, startMaskFraction)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "maskClipFade"
        properties["minAlpha"] = minAlpha
        properties["startMaskFraction"] = startMaskFraction
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is MaskClipFadeElement &&
            explicitInfo == other.explicitInfo &&
            minAlpha == other.minAlpha &&
            startMaskFraction == other.startMaskFraction
    }

    override fun hashCode(): Int {
        var result = explicitInfo?.hashCode() ?: 0
        result = ELEMENT_HASH_MULTIPLIER * result + minAlpha.hashCode()
        return ELEMENT_HASH_MULTIPLIER * result + startMaskFraction.hashCode()
    }
}

private class MaskClipFadeNode(
    private var explicitInfo: State<ParchmentCarouselItemInfo>?,
    private var minAlpha: Float,
    private var startMaskFraction: Float,
) : Modifier.Node(),
    LayoutModifierNode,
    CompositionLocalConsumerModifierNode {
    fun updateParams(
        nextExplicitInfo: State<ParchmentCarouselItemInfo>?,
        nextMinAlpha: Float,
        nextStartMaskFraction: Float,
    ) {
        val changed =
            explicitInfo !== nextExplicitInfo ||
                minAlpha != nextMinAlpha ||
                startMaskFraction != nextStartMaskFraction
        explicitInfo = nextExplicitInfo
        minAlpha = nextMinAlpha
        startMaskFraction = nextStartMaskFraction
        if (changed && isAttached) {
            invalidatePlacement()
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val explicit = explicitInfo
                val infoState =
                    when {
                        explicit != null -> explicit
                        isAttached -> currentValueOf(LocalParchmentCarouselItemInfo)
                        else -> DefaultCarouselItemInfoState
                    }
                alpha = computeMaskClipFadeAlpha(infoState.value.maskFraction, minAlpha, startMaskFraction)
            }
        }
    }
}
