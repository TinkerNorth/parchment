// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import mobi.parchment.compose.lazy.internal.interactions.PinchZoomElement
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private const val DEFAULT_TIER_1 = 1
private const val DEFAULT_TIER_2 = 2
private const val DEFAULT_TIER_3 = 3
private const val DEFAULT_TIER_4 = 4
private const val DEFAULT_TIER_5 = 5
private const val DEFAULT_INITIAL_PINCH_COLUMNS = DEFAULT_TIER_3
private const val MIN_TIER_COUNT = 2
private const val MIN_SAVED_LIST_SIZE = 3
private const val HALF = 0.5f
private const val PINCH_TIER_SCALE_FACTOR = 1.5
private const val VISUAL_SCALE_DAMPING = 0.85
private const val OVERSCROLL_DAMPING = 0.35f
private const val MAX_OVERSCROLL_TIERS = 0.45f
private const val MIN_VISUAL_SCALE = 0.72f
private const val MAX_VISUAL_SCALE = 1.28f

/**
 * Sorted, immutable zoom stops. Duplicate column counts collapse into one tier.
 *
 * @param counts Sorted copy of the supplied column counts.
 * @param normalize Whether duplicate counts need to be removed.
 */
@Immutable
public class ParchmentPinchColumnTiers private constructor(
    private val counts: IntArray,
    normalize: Boolean,
) : AbstractList<Int>(),
    RandomAccess {
    /** Copies and normalizes the supplied zoom stops.
     *
     * @param columns Positive column counts in any order.
     */
    public constructor(vararg columns: Int) : this(columns.sortedArray(), normalize = true)

    override val size: Int = if (normalize) compactTiers(counts) else counts.size

    override fun get(index: Int): Int {
        if (index !in indices) throw IndexOutOfBoundsException("Tier index $index is outside $indices.")
        return counts[index]
    }

    internal fun closestIndex(columns: Int): Int {
        var best = 0
        var distance = abs(counts[0].toLong() - columns)
        for (index in 1 until size) {
            val candidate = abs(counts[index].toLong() - columns)
            if (candidate < distance) {
                best = index
                distance = candidate
            }
        }
        return best
    }

    public companion object {
        /** Default stops from one through five columns. */
        public val Default: ParchmentPinchColumnTiers =
            ParchmentPinchColumnTiers(DEFAULT_TIER_1, DEFAULT_TIER_2, DEFAULT_TIER_3, DEFAULT_TIER_4, DEFAULT_TIER_5)

        internal fun restore(saved: Any): ParchmentPinchZoomState? {
            if (saved !is List<*> || saved.size < MIN_SAVED_LIST_SIZE) return null
            val tier = saved[0]
            val counts = validatedCounts(saved)
            return if (tier is Int && counts != null && tier in counts.indices) {
                ParchmentPinchZoomState(ParchmentPinchColumnTiers(counts, normalize = false), counts[tier])
            } else {
                null
            }
        }

        private fun validatedCounts(saved: List<*>): IntArray? {
            val counts = IntArray(saved.size - 1)
            var previous = 0
            for (index in counts.indices) {
                val count = saved[index + 1]
                if (count !is Int || count <= previous) return null
                counts[index] = count
                previous = count
            }
            return counts
        }
    }
}

private fun compactTiers(sorted: IntArray): Int {
    require(sorted.size >= MIN_TIER_COUNT && sorted[0] > 0) {
        "At least two positive column counts are required."
    }
    var count = 1
    for (index in 1 until sorted.size) {
        if (sorted[index] != sorted[count - 1]) sorted[count++] = sorted[index]
    }
    require(count >= MIN_TIER_COUNT) { "Column tiers must include at least two distinct values." }
    return count
}

/**
 * Hoistable, saveable state driving Google Photos-style continuous pinch-to-zoom column morphing
 * across ordered discrete [columnTiers].
 *
 * Lower tier indices represent zoomed-in views with fewer, larger columns; higher tier indices
 * represent zoomed-out views with more, smaller columns.
 *
 * @param columnTiers positive column counts defining zoom stops (must contain at least 2 distinct
 *   positive values; sorted ascending and deduplicated automatically)
 * @param initialColumns preferred initial column count snapped to the closest entry in
 *   [columnTiers]
 */
@Stable
public class ParchmentPinchZoomState(
    public val columnTiers: ParchmentPinchColumnTiers = ParchmentPinchColumnTiers.Default,
    initialColumns: Int = DEFAULT_INITIAL_PINCH_COLUMNS,
) {
    private val initialTierIndex: Int = columnTiers.closestIndex(initialColumns)

    // A compact window may lack the selected stop. Preserve it until the next user change.
    internal var preferredColumns: Int by mutableIntStateOf(initialColumns.coerceAtLeast(1))
        private set

    private var tierIndexState: Int by mutableIntStateOf(initialTierIndex)
    private var zoomProgressState: Float by mutableFloatStateOf(initialTierIndex.toFloat())
    private var visualScaleState: Float by mutableFloatStateOf(1f)
    private var pivotFractionXState: Float by mutableFloatStateOf(HALF)
    private var pivotFractionYState: Float by mutableFloatStateOf(HALF)
    private var isPinchingState: Boolean by mutableStateOf(false)
    private var focalItemKeyState: Long? by mutableStateOf(null)
    private var boundaryOverscroll: Float = 0f

    /** Active discrete column count from [columnTiers] at [tierIndex]. */
    public val columnCount: Int
        get() = columnTiers[tierIndexState]

    /** Active zero-based index into [columnTiers]. */
    public val tierIndex: Int
        get() = tierIndexState

    /** Continuous fractional tier index in `0f..(columnTiers.lastIndex)` during pinch gestures. */
    public val zoomProgress: Float
        get() = zoomProgressState

    /** Live active-pinch visual layer scale factor, settling smoothly back to `1f` at rest. */
    public val visualScale: Float
        get() = visualScaleState

    /** Normalized horizontal transform pivot in `[0f, 1f]`, defaulting to `0.5f`. */
    public val pivotFractionX: Float
        get() = pivotFractionXState

    /** Normalized vertical transform pivot in `[0f, 1f]`, defaulting to `0.5f`. */
    public val pivotFractionY: Float
        get() = pivotFractionYState

    /** Whether a two-finger pinch gesture is currently active. */
    public val isPinching: Boolean
        get() = isPinchingState

    /** Stable key of the focal item anchored beneath the pinch centroid, or `null` at rest. */
    public val focalItemKey: Long?
        get() = focalItemKeyState

    /** `true` when zooming in to fewer, larger columns (`tierIndex > 0`) is possible. */
    public val canZoomIn: Boolean
        get() = tierIndexState > 0

    /** `true` when zooming out to more, smaller columns (`tierIndex < columnTiers.lastIndex`) is possible. */
    public val canZoomOut: Boolean
        get() = tierIndexState < columnTiers.lastIndex

    /**
     * Steps one tier closer to fewer, larger columns (decrements [tierIndex]).
     *
     * @return `true` if [tierIndex] changed, `false` if already at the most zoomed-in tier
     */
    public fun zoomIn(): Boolean = applyDiscreteTier(tierIndexState - 1)

    /**
     * Steps one tier farther to more, smaller columns (increments [tierIndex]).
     *
     * @return `true` if [tierIndex] changed, `false` if already at the most zoomed-out tier
     */
    public fun zoomOut(): Boolean = applyDiscreteTier(tierIndexState + 1)

    /**
     * Selects the tier in [columnTiers] closest to positive [columns].
     *
     * @param columns desired positive column count
     * @return `true` if the active tier changed, `false` if [columns] is non-positive or unchanged
     */
    public fun setColumnCount(columns: Int): Boolean {
        val targetTier = if (columns > 0) columnTiers.closestIndex(columns) else tierIndexState
        return applyDiscreteTier(targetTier)
    }

    internal fun beginPinch(
        focalKey: Long?,
        pivotX: Float,
        pivotY: Float,
    ) {
        isPinchingState = true
        focalItemKeyState = focalKey
        pivotFractionXState = pivotX.coerceIn(0f, 1f)
        pivotFractionYState = pivotY.coerceIn(0f, 1f)
        boundaryOverscroll = 0f
    }

    internal fun updatePinchScale(
        scaleFactor: Float,
        pivotX: Float,
        pivotY: Float,
        reducedMotion: Boolean = false,
    ): Boolean {
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return false
        pivotFractionXState = pivotX.coerceIn(0f, 1f)
        pivotFractionYState = pivotY.coerceIn(0f, 1f)
        val tierDelta = -(ln(scaleFactor.toDouble()) / ln(PINCH_TIER_SCALE_FACTOR)).toFloat()
        val maxTier = columnTiers.lastIndex.toFloat()
        val rawProgress = zoomProgressState + tierDelta
        val clampedProgress = rawProgress.coerceIn(0f, maxTier)
        val overscrollDelta = rawProgress - clampedProgress
        boundaryOverscroll =
            if (overscrollDelta != 0f) {
                (boundaryOverscroll + overscrollDelta * OVERSCROLL_DAMPING)
                    .coerceIn(-MAX_OVERSCROLL_TIERS, MAX_OVERSCROLL_TIERS)
            } else {
                0f
            }
        zoomProgressState = clampedProgress
        val nextTier = clampedProgress.roundToInt().coerceIn(0, columnTiers.lastIndex)
        val tierChanged = nextTier != tierIndexState
        if (tierChanged) {
            tierIndexState = nextTier
            preferredColumns = columnTiers[nextTier]
        }
        visualScaleState =
            if (reducedMotion) 1f else computeLiveVisualScale(tierIndexState, clampedProgress, boundaryOverscroll)
        return tierChanged
    }

    internal fun endPinch(settleImmediately: Boolean) {
        isPinchingState = false
        boundaryOverscroll = 0f
        if (settleImmediately) {
            finishSettle()
        }
    }

    internal fun applySettlingScale(
        scale: Float,
        progress: Float,
    ) {
        visualScaleState = scale.coerceIn(MIN_VISUAL_SCALE, MAX_VISUAL_SCALE)
        zoomProgressState = progress.coerceIn(0f, columnTiers.lastIndex.toFloat())
    }

    internal fun finishSettle() {
        isPinchingState = false
        boundaryOverscroll = 0f
        visualScaleState = 1f
        zoomProgressState = tierIndexState.toFloat()
        focalItemKeyState = null
    }

    private fun applyDiscreteTier(targetTier: Int): Boolean {
        val clamped = targetTier.coerceIn(0, columnTiers.lastIndex)
        val changed = clamped != tierIndexState
        if (changed) {
            tierIndexState = clamped
            preferredColumns = columnTiers[clamped]
            zoomProgressState = clamped.toFloat()
            visualScaleState = 1f
            boundaryOverscroll = 0f
            isPinchingState = false
            focalItemKeyState = null
        }
        return changed
    }

    public companion object {
        /** Saveable [Saver] preserving [columnTiers] and the active [tierIndex] across process death. */
        public val Saver: Saver<ParchmentPinchZoomState, Any> =
            Saver(
                save = { value ->
                    val payload = ArrayList<Int>(value.columnTiers.size + 1)
                    payload.add(value.tierIndex)
                    payload.addAll(value.columnTiers)
                    payload
                },
                restore = ParchmentPinchColumnTiers::restore,
            )
    }
}

/**
 * Saves the user's chosen column count independently of the window configuration. After resize
 * or recreation, the nearest available stop wins, preferring fewer columns on ties.
 *
 * @param columnTiers Stops available in the current window.
 * @param initialColumns Preferred count when no selection has been saved.
 * @return Zoom state for the current stops.
 */
@Composable
public fun rememberParchmentPinchZoomState(
    columnTiers: ParchmentPinchColumnTiers = ParchmentPinchColumnTiers.Default,
    initialColumns: Int = DEFAULT_INITIAL_PINCH_COLUMNS,
): ParchmentPinchZoomState {
    val saver =
        remember(columnTiers) {
            Saver<ParchmentPinchZoomState, Any>(
                save = { it.preferredColumns },
                restore = { value ->
                    if (value is Int && value > 0) ParchmentPinchZoomState(columnTiers, value) else null
                },
            )
        }
    var saved by rememberSaveable(stateSaver = saver) {
        mutableStateOf(ParchmentPinchZoomState(columnTiers, initialColumns))
    }
    val current = saved
    if (current.columnTiers == columnTiers) return current
    val adapted = remember(current, columnTiers) { ParchmentPinchZoomState(columnTiers, current.preferredColumns) }
    SideEffect { saved = adapted }
    return adapted
}

/**
 * Attaches multi-touch Google Photos-style pinch-to-zoom column morphing, focal-item viewport
 * anchoring, critically-damped release settling, and TalkBack `"Zoom in"` / `"Zoom out"` custom
 * actions to a Parchment grid or masonry layout without intercepting single-finger scrolling.
 *
 * @param state [ParchmentState] of the attached lazy layout used for focal-item anchoring
 * @param zoomState [ParchmentPinchZoomState] tracking active column tier and live visual scale
 * @param enabled whether pinch gestures and zoom accessibility actions are active
 * @param onTierChanged optional callback invoked with the newly selected column count on each tier
 *   crossing
 * @return modified [Modifier]
 */
public fun Modifier.parchmentPinchToZoom(
    state: ParchmentState,
    zoomState: ParchmentPinchZoomState,
    enabled: Boolean = true,
    onTierChanged: ((Int) -> Unit)? = null,
): Modifier = this.then(PinchZoomElement(state, zoomState, enabled, onTierChanged))

private fun computeLiveVisualScale(
    tierIndex: Int,
    clampedProgress: Float,
    overscroll: Float,
): Float {
    val effectiveOffset = (tierIndex.toFloat() - clampedProgress - overscroll).toDouble()
    val raw = PINCH_TIER_SCALE_FACTOR.pow(effectiveOffset * VISUAL_SCALE_DAMPING).toFloat()
    return raw.coerceIn(MIN_VISUAL_SCALE, MAX_VISUAL_SCALE)
}
