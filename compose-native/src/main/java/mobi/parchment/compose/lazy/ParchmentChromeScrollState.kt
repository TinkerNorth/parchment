// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val DEFAULT_COLLAPSE_RANGE_DP = 160
private const val DEFAULT_HIDE_THRESHOLD_DP = 24
private const val DEFAULT_SHOW_THRESHOLD_DP = 16
private const val DEFAULT_HEADER_PARALLAX_FACTOR = 0.5f
private const val SNAP_MIDPOINT = 0.5f

/**
 * Scroll-linked state tracking collapsing hero progress and hysteretic floating-chrome visibility
 * driven by a 64-bit [ParchmentState] scroll offset without recomposing list items.
 *
 * @param state hoistable [ParchmentState] providing the 64-bit scroll offset
 * @param collapseRangePx positive finite pixel distance over which [collapseProgress] advances
 *   from `0f` (expanded) to `1f` (fully collapsed)
 * @param hideThresholdPx nonnegative finite cumulative downward scroll distance in pixels required
 *   to hide floating chrome while scrolled past the top edge
 * @param showThresholdPx nonnegative finite cumulative upward scroll distance in pixels required
 *   to reveal floating chrome again
 */
@Stable
public class ParchmentChromeScrollState(
    private val state: ParchmentState,
    public val collapseRangePx: Float,
    public val hideThresholdPx: Float,
    public val showThresholdPx: Float,
) {
    init {
        require(collapseRangePx.isFinite() && collapseRangePx > 0f) {
            "collapseRangePx must be finite and positive."
        }
        require(hideThresholdPx.isFinite() && hideThresholdPx >= 0f) {
            "hideThresholdPx must be finite and nonnegative."
        }
        require(showThresholdPx.isFinite() && showThresholdPx >= 0f) {
            "showThresholdPx must be finite and nonnegative."
        }
    }

    private val initialOffset: Long = state.scrollOffsetPixels.coerceAtLeast(0L)
    private var collapseProgressState: Float by mutableFloatStateOf(
        computeCollapseProgress(initialOffset, collapseRangePx),
    )
    private var floatingChromeVisibleState: Boolean by mutableStateOf(true)
    private var lastScrollOffset: Long = initialOffset
    private var downwardAccumulatedPx: Double = 0.0
    private var upwardAccumulatedPx: Double = 0.0

    /** Normalized hero collapse progress in `[0f, 1f]` driven by 64-bit scroll offset. */
    public val collapseProgress: Float
        get() = collapseProgressState

    /** Current vertical header offset in pixels (`-collapseRangePx * collapseProgress`). */
    public val headerOffsetPx: Float
        get() = if (collapseProgressState == 0f) 0f else -collapseRangePx * collapseProgressState

    /**
     * Hysteretic visibility state for floating chrome such as FABs or bottom bars.
     *
     * Hides after cumulative downward scroll reaches [hideThresholdPx] past offset `0`, and
     * reveals after cumulative upward scroll reaches [showThresholdPx] or upon returning to `0L`.
     */
    public val isFloatingChromeVisible: Boolean
        get() = floatingChromeVisibleState

    /**
     * Updates [collapseProgress], [headerOffsetPx], and [isFloatingChromeVisible] deterministically
     * from a 64-bit cumulative [scrollOffsetPixels] sample.
     *
     * @param scrollOffsetPixels current 64-bit cumulative scroll offset in pixels
     */
    public fun updateFromScrollOffset(scrollOffsetPixels: Long) {
        val clampedOffset = scrollOffsetPixels.coerceAtLeast(0L)
        collapseProgressState = computeCollapseProgress(clampedOffset, collapseRangePx)
        val delta = clampedOffset - lastScrollOffset
        lastScrollOffset = clampedOffset
        when {
            clampedOffset == 0L -> {
                floatingChromeVisibleState = true
                downwardAccumulatedPx = 0.0
                upwardAccumulatedPx = 0.0
            }
            delta > 0L -> {
                upwardAccumulatedPx = 0.0
                downwardAccumulatedPx += delta.toDouble()
                if (downwardAccumulatedPx >= hideThresholdPx.toDouble()) {
                    floatingChromeVisibleState = false
                }
            }
            delta < 0L -> {
                downwardAccumulatedPx = 0.0
                upwardAccumulatedPx += (-delta).toDouble()
                if (upwardAccumulatedPx >= showThresholdPx.toDouble()) {
                    floatingChromeVisibleState = true
                }
            }
        }
    }

    /**
     * Snaps [collapseProgress] to `0f` if currently below `0.5f`, or to `1f` otherwise.
     *
     * @return the snapped target collapse progress (`0f` or `1f`)
     */
    public fun snapToNearestEdge(): Float {
        val target = if (collapseProgressState < SNAP_MIDPOINT) 0f else 1f
        collapseProgressState = target
        return target
    }

    /** Resets collapse progress, hysteresis accumulators, and floating chrome visibility. */
    public fun reset() {
        collapseProgressState = 0f
        floatingChromeVisibleState = true
        lastScrollOffset = state.scrollOffsetPixels.coerceAtLeast(0L)
        downwardAccumulatedPx = 0.0
        upwardAccumulatedPx = 0.0
    }
}

/**
 * Remembers a [ParchmentChromeScrollState] synchronized to [state] via `snapshotFlow` inside a
 * `LaunchedEffect` so list items never recompose as collapsing hero headers or floating chrome
 * respond to scroll changes.
 *
 * @param state hoistable [ParchmentState] whose 64-bit scroll offset drives chrome progress
 * @param collapseRange positive distance over which the hero header collapses completely
 * @param hideThreshold nonnegative downward scroll distance required to hide floating chrome
 * @param showThreshold nonnegative upward scroll distance required to reveal floating chrome
 * @return a remembered [ParchmentChromeScrollState] observing [state]
 */
@Composable
public fun rememberParchmentChromeScrollState(
    state: ParchmentState,
    collapseRange: Dp = DEFAULT_COLLAPSE_RANGE_DP.dp,
    hideThreshold: Dp = DEFAULT_HIDE_THRESHOLD_DP.dp,
    showThreshold: Dp = DEFAULT_SHOW_THRESHOLD_DP.dp,
): ParchmentChromeScrollState {
    require(collapseRange > 0.dp && collapseRange.value.isFinite()) {
        "collapseRange must be finite and positive."
    }
    require(hideThreshold >= 0.dp && hideThreshold.value.isFinite()) {
        "hideThreshold must be finite and nonnegative."
    }
    require(showThreshold >= 0.dp && showThreshold.value.isFinite()) {
        "showThreshold must be finite and nonnegative."
    }
    val density = LocalDensity.current
    val collapseRangePx = with(density) { collapseRange.toPx() }
    val hideThresholdPx = with(density) { hideThreshold.toPx() }
    val showThresholdPx = with(density) { showThreshold.toPx() }
    val chromeState =
        remember(state, collapseRangePx, hideThresholdPx, showThresholdPx) {
            ParchmentChromeScrollState(
                state = state,
                collapseRangePx = collapseRangePx,
                hideThresholdPx = hideThresholdPx,
                showThresholdPx = showThresholdPx,
            )
        }
    LaunchedEffect(state, chromeState) {
        snapshotFlow { state.scrollOffsetPixels }.collect { offset ->
            chromeState.updateFromScrollOffset(offset)
        }
    }
    return chromeState
}

/**
 * Applies scroll-linked vertical parallax translation and optional alpha fade strictly inside the
 * placement and graphics-layer phase using a zero-`composed` `ModifierNodeElement`.
 *
 * @param chromeState [ParchmentChromeScrollState] supplying [ParchmentChromeScrollState.headerOffsetPx]
 *   and [ParchmentChromeScrollState.collapseProgress]
 * @param parallaxFactor finite multiplier applied to [ParchmentChromeScrollState.headerOffsetPx]
 * @param fadeContent whether alpha fades linearly from `1f` to `0f` as collapse progresses
 * @return a [Modifier] transforming the header strictly in placement/layer phase
 */
public fun Modifier.parchmentCollapsingHeader(
    chromeState: ParchmentChromeScrollState,
    parallaxFactor: Float = DEFAULT_HEADER_PARALLAX_FACTOR,
    fadeContent: Boolean = true,
): Modifier {
    require(parallaxFactor.isFinite()) { "parallaxFactor must be finite." }
    return this.then(CollapsingHeaderElement(chromeState, parallaxFactor, fadeContent))
}

private fun computeCollapseProgress(
    scrollOffsetPixels: Long,
    collapseRangePx: Float,
): Float =
    if (scrollOffsetPixels <= 0L) {
        0f
    } else {
        (scrollOffsetPixels.toDouble() / collapseRangePx.toDouble()).coerceIn(0.0, 1.0).toFloat()
    }

private const val ELEMENT_HASH_MULTIPLIER = 31

private class CollapsingHeaderElement(
    private val chromeState: ParchmentChromeScrollState,
    private val parallaxFactor: Float,
    private val fadeContent: Boolean,
) : ModifierNodeElement<CollapsingHeaderNode>() {
    override fun create(): CollapsingHeaderNode = CollapsingHeaderNode(chromeState, parallaxFactor, fadeContent)

    override fun update(node: CollapsingHeaderNode) {
        node.updateTarget(chromeState, parallaxFactor, fadeContent)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentCollapsingHeader"
        properties["parallaxFactor"] = parallaxFactor
        properties["fadeContent"] = fadeContent
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is CollapsingHeaderElement &&
            chromeState == other.chromeState &&
            parallaxFactor == other.parallaxFactor &&
            fadeContent == other.fadeContent
    }

    override fun hashCode(): Int {
        var result = chromeState.hashCode()
        result = ELEMENT_HASH_MULTIPLIER * result + parallaxFactor.hashCode()
        return ELEMENT_HASH_MULTIPLIER * result + fadeContent.hashCode()
    }
}

private class CollapsingHeaderNode(
    private var chromeState: ParchmentChromeScrollState,
    private var parallaxFactor: Float,
    private var fadeContent: Boolean,
) : Modifier.Node(),
    LayoutModifierNode {
    fun updateTarget(
        nextChromeState: ParchmentChromeScrollState,
        nextParallaxFactor: Float,
        nextFadeContent: Boolean,
    ) {
        val changed =
            chromeState !== nextChromeState ||
                parallaxFactor != nextParallaxFactor ||
                fadeContent != nextFadeContent
        chromeState = nextChromeState
        parallaxFactor = nextParallaxFactor
        fadeContent = nextFadeContent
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
                translationY = chromeState.headerOffsetPx * parallaxFactor
                alpha = if (fadeContent) (1f - chromeState.collapseProgress).coerceIn(0f, 1f) else 1f
            }
        }
    }
}
