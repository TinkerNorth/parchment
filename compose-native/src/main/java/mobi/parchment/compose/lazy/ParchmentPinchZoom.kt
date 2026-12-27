// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

private val DEFAULT_PINCH_COLUMN_TIERS: IntArray =
    intArrayOf(
        DEFAULT_TIER_1,
        DEFAULT_TIER_2,
        DEFAULT_TIER_3,
        DEFAULT_TIER_4,
        DEFAULT_TIER_5,
    )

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
    columnTiers: IntArray,
    initialColumns: Int = DEFAULT_INITIAL_PINCH_COLUMNS,
) {
    private val normalizedTiers: List<Int> = normalizeColumnTiers(columnTiers)
    private val initialTierIndex: Int = findClosestTierIndex(normalizedTiers, initialColumns)

    private var tierIndexState: Int by mutableIntStateOf(initialTierIndex)
    private var zoomProgressState: Float by mutableFloatStateOf(initialTierIndex.toFloat())
    private var visualScaleState: Float by mutableFloatStateOf(1f)
    private var pivotFractionXState: Float by mutableFloatStateOf(HALF)
    private var pivotFractionYState: Float by mutableFloatStateOf(HALF)
    private var isPinchingState: Boolean by mutableStateOf(false)
    private var focalItemKeyState: Long? by mutableStateOf(null)
    private var boundaryOverscroll: Float = 0f

    /** Sorted, deduplicated list of available column-count tiers from zoomed-in to zoomed-out. */
    public val columnTiers: List<Int>
        get() = normalizedTiers

    /** Active discrete column count from [columnTiers] at [tierIndex]. */
    public val columnCount: Int
        get() = normalizedTiers[tierIndexState]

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
        get() = tierIndexState < normalizedTiers.lastIndex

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
        val targetTier = if (columns > 0) findClosestTierIndex(normalizedTiers, columns) else tierIndexState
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
    ): Boolean {
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return false
        pivotFractionXState = pivotX.coerceIn(0f, 1f)
        pivotFractionYState = pivotY.coerceIn(0f, 1f)
        val tierDelta = -(ln(scaleFactor.toDouble()) / ln(PINCH_TIER_SCALE_FACTOR)).toFloat()
        val maxTier = normalizedTiers.lastIndex.toFloat()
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
        val nextTier = clampedProgress.roundToInt().coerceIn(0, normalizedTiers.lastIndex)
        val tierChanged = nextTier != tierIndexState
        if (tierChanged) {
            tierIndexState = nextTier
        }
        visualScaleState = computeLiveVisualScale(tierIndexState, clampedProgress, boundaryOverscroll)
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
        zoomProgressState = progress.coerceIn(0f, normalizedTiers.lastIndex.toFloat())
    }

    internal fun finishSettle() {
        isPinchingState = false
        boundaryOverscroll = 0f
        visualScaleState = 1f
        zoomProgressState = tierIndexState.toFloat()
        focalItemKeyState = null
    }

    private fun applyDiscreteTier(targetTier: Int): Boolean {
        val clamped = targetTier.coerceIn(0, normalizedTiers.lastIndex)
        val changed = clamped != tierIndexState
        if (changed) {
            tierIndexState = clamped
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
            listSaver(
                save = { value ->
                    val payload = ArrayList<Int>(value.columnTiers.size + 1)
                    payload.add(value.tierIndex)
                    payload.addAll(value.columnTiers)
                    payload
                },
                restore = { saved ->
                    if (saved.size < MIN_SAVED_LIST_SIZE) {
                        null
                    } else {
                        val savedTierIndex = saved[0]
                        val tiers = IntArray(saved.size - 1) { idx -> saved[idx + 1] }
                        val clamped = savedTierIndex.coerceIn(0, tiers.lastIndex)
                        ParchmentPinchZoomState(tiers, tiers[clamped])
                    }
                },
            )
    }
}

/**
 * Remembers and saves a [ParchmentPinchZoomState] configured with [columnTiers] and
 * [initialColumns].
 *
 * @param columnTiers ordered column-count tiers (at least 2 distinct positive values)
 * @param initialColumns initial target column count snapped to the closest entry in [columnTiers]
 * @return remembered, saveable [ParchmentPinchZoomState]
 */
@Composable
public fun rememberParchmentPinchZoomState(
    columnTiers: IntArray = DEFAULT_PINCH_COLUMN_TIERS,
    initialColumns: Int = DEFAULT_INITIAL_PINCH_COLUMNS,
): ParchmentPinchZoomState {
    val normalized = normalizeColumnTiers(columnTiers)
    return rememberSaveable(normalized, saver = ParchmentPinchZoomState.Saver) {
        ParchmentPinchZoomState(columnTiers = columnTiers, initialColumns = initialColumns)
    }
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

private fun normalizeColumnTiers(columnTiers: IntArray): List<Int> {
    require(columnTiers.size >= MIN_TIER_COUNT) {
        "columnTiers must contain at least $MIN_TIER_COUNT column counts."
    }
    for (index in columnTiers.indices) {
        require(columnTiers[index] > 0) {
            "All columnTiers entries must be positive; found ${columnTiers[index]}."
        }
    }
    val sorted = columnTiers.copyOf()
    sorted.sort()
    val deduped = ArrayList<Int>(sorted.size)
    for (index in sorted.indices) {
        val value = sorted[index]
        if (deduped.isEmpty() || deduped[deduped.lastIndex] != value) {
            deduped.add(value)
        }
    }
    require(deduped.size >= MIN_TIER_COUNT) {
        "columnTiers must contain at least $MIN_TIER_COUNT distinct positive column counts."
    }
    return deduped
}

private fun findClosestTierIndex(
    tiers: List<Int>,
    targetColumns: Int,
): Int {
    var bestIndex = 0
    var bestDistance = abs(tiers[0] - targetColumns)
    for (index in 1 until tiers.size) {
        val distance = abs(tiers[index] - targetColumns)
        if (distance < bestDistance) {
            bestDistance = distance
            bestIndex = index
        }
    }
    return bestIndex
}

private fun computeLiveVisualScale(
    tierIndex: Int,
    clampedProgress: Float,
    overscroll: Float,
): Float {
    val effectiveOffset = (tierIndex.toFloat() - clampedProgress - overscroll).toDouble()
    val raw = PINCH_TIER_SCALE_FACTOR.pow(effectiveOffset * VISUAL_SCALE_DAMPING).toFloat()
    return raw.coerceIn(MIN_VISUAL_SCALE, MAX_VISUAL_SCALE)
}
