// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.DisposableEffectResult
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.internal.core.Disposal
import mobi.parchment.compose.lazy.internal.core.observeScroll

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
) : NestedScrollConnection {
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

    private val physicalOffset: Long
        get() =
            if (state.layoutInfo.reverseLayout) {
                (state.scrollEngine.maximum - state.scrollOffsetPixels).coerceAtLeast(0L)
            } else {
                state.scrollOffsetPixels
            }

    private var overrideProgress by mutableFloatStateOf(Float.NaN)
    private var visible by mutableStateOf(true)
    private var lastScrollOffset = physicalOffset
    private var travel = 0.0
    private var beforeNestedScroll = Float.NaN
    private var observing = false

    /** Normalized hero collapse progress, read directly during placement or drawing. */
    public val collapseProgress: Float
        get() =
            if (overrideProgress.isNaN()) {
                computeCollapseProgress(physicalOffset, collapseRangePx)
            } else {
                overrideProgress
            }

    /** Current vertical header offset in pixels (`-collapseRangePx * collapseProgress`). */
    public val headerOffsetPx: Float
        get() = if (collapseProgress == 0f) 0f else -collapseRangePx * collapseProgress

    /**
     * Hysteretic visibility state for floating chrome such as FABs or bottom bars.
     *
     * Hides after cumulative downward scroll reaches [hideThresholdPx] past offset `0`, and
     * reveals after cumulative upward scroll reaches [showThresholdPx] or upon returning to `0L`.
     */
    public val isFloatingChromeVisible: Boolean
        get() = visible

    /**
     * Updates [collapseProgress], [headerOffsetPx], and [isFloatingChromeVisible] deterministically
     * from a 64-bit cumulative [scrollOffsetPixels] sample.
     *
     * @param scrollOffsetPixels current 64-bit cumulative scroll offset in pixels
     */
    public fun updateFromScrollOffset(scrollOffsetPixels: Long) {
        val clampedOffset = scrollOffsetPixels.coerceAtLeast(0L)
        overrideProgress = computeCollapseProgress(clampedOffset, collapseRangePx)
        recordTravel((clampedOffset - lastScrollOffset).toDouble(), clampedOffset == 0L)
        lastScrollOffset = clampedOffset
    }

    internal fun observe(): DisposableEffectResult {
        observing = true
        val subscription =
            state.scrollEngine.observeScroll { delta ->
                overrideProgress = Float.NaN
                lastScrollOffset = physicalOffset
                recordTravel((if (state.layoutInfo.reverseLayout) -delta else delta).toDouble(), lastScrollOffset == 0L)
            }
        return Disposal {
            subscription.dispose()
            observing = false
        }
    }

    private fun recordTravel(
        delta: Double,
        atTop: Boolean,
    ) {
        if (atTop) {
            visible = true
            travel = 0.0
        } else if (delta != 0.0) {
            val wasCollapsing = travel > 0.0
            val isCollapsing = delta > 0.0
            travel = if (wasCollapsing == isCollapsing) travel + delta else delta
            if (travel > 0.0 && travel >= hideThresholdPx) visible = false
            if (travel < 0.0 && -travel >= showThresholdPx) visible = true
        }
    }

    /**
     * Capture the header before an optional vertical nested scroll. Passing this state to
     * `Modifier.nestedScroll` lets the header reappear immediately on downward travel.
     * Neither phase consumes any of the child's scroll distance.
     */
    override fun onPreScroll(
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        beforeNestedScroll = collapseProgress
        return Offset.Zero
    }

    /** Apply the child's consumed travel, ignoring unconsumed overscroll and horizontal motion. */
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        val previous = beforeNestedScroll
        beforeNestedScroll = Float.NaN
        val delta = -consumed.y
        if (delta.isFinite() && delta != 0f) {
            val start = if (previous.isNaN()) collapseProgress else previous
            overrideProgress = (start + delta / collapseRangePx).coerceIn(0f, 1f)
            if (!observing) recordTravel(delta.toDouble(), overrideProgress == 0f)
        }
        return Offset.Zero
    }

    /**
     * Snaps [collapseProgress] to `0f` if currently below `0.5f`, or to `1f` otherwise.
     *
     * @return the snapped target collapse progress (`0f` or `1f`)
     */
    public fun snapToNearestEdge(): Float {
        val target = if (collapseProgress < SNAP_MIDPOINT) 0f else 1f
        overrideProgress = target
        return target
    }

    /** Resets collapse progress, hysteresis accumulators, and floating chrome visibility. */
    public fun reset() {
        overrideProgress = 0f
        visible = true
        lastScrollOffset = physicalOffset
        beforeNestedScroll = Float.NaN
        travel = 0.0
    }

    internal fun save(): DoubleArray = doubleArrayOf(overrideProgress.toDouble(), if (visible) 1.0 else 0.0, travel)

    internal fun restore(saved: DoubleArray) {
        if (saved.size != SAVED_FIELDS) return
        overrideProgress = saved[0].toFloat().coerceIn(0f, 1f)
        visible = saved[1] != 0.0
        travel = saved[2].takeIf { it.isFinite() } ?: 0.0
    }
}

private const val SAVED_FIELDS = 3

/**
 * Remembers scroll-linked chrome across recreation. The header reads the physical distance
 * from the top synchronously. Only actual scrolls and jumps change the floating controls,
 * so a keyboard resize or a corrected row estimate cannot impersonate a gesture.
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

    fun create() = ParchmentChromeScrollState(state, collapseRangePx, hideThresholdPx, showThresholdPx)
    val chromeState =
        rememberSaveable(
            state,
            collapseRangePx,
            hideThresholdPx,
            showThresholdPx,
            saver = Saver(save = { it.save() }, restore = { create().apply { restore(it) } }),
        ) { create() }
    DisposableEffect(chromeState) { chromeState.observe() }
    return chromeState
}

/**
 * Applies scroll-linked vertical parallax translation and optional alpha fade strictly inside the
 * graphics-layer phase, without recomposing children during scrolling.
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
    return graphicsLayer {
        translationY = chromeState.headerOffsetPx * parallaxFactor
        alpha = if (fadeContent) 1f - chromeState.collapseProgress else 1f
    }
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
