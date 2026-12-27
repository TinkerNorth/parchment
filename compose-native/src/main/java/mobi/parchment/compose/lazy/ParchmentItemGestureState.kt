// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_SWIPE_THRESHOLD_DP = 72
private const val DEFAULT_AUTO_SCROLL_ZONE_DP = 56
private const val AUTO_SCROLL_STEP_PX = 16f
private const val HALF = 0.5f

/**
 * Configuration for opt-in 1D/2D item drag-to-reorder and horizontal swipe actions.
 */
@Immutable
public class ParchmentItemGestureConfig(
    public val dragEnabled: Boolean = false,
    public val swipeStartEnabled: Boolean = false,
    public val swipeEndEnabled: Boolean = false,
    public val swipeThreshold: Dp = DEFAULT_SWIPE_THRESHOLD_DP.dp,
    public val autoScrollZone: Dp = DEFAULT_AUTO_SCROLL_ZONE_DP.dp,
) {
    init {
        require(swipeThreshold > 0.dp) { "swipeThreshold must be positive." }
        require(autoScrollZone >= 0.dp) { "autoScrollZone must be nonnegative." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentItemGestureConfig) return false
        val flagsMatch =
            dragEnabled == other.dragEnabled &&
                swipeStartEnabled == other.swipeStartEnabled &&
                swipeEndEnabled == other.swipeEndEnabled
        return flagsMatch && swipeThreshold == other.swipeThreshold && autoScrollZone == other.autoScrollZone
    }

    override fun hashCode(): Int {
        var result = dragEnabled.hashCode()
        result = HASH_MULTIPLIER * result + swipeStartEnabled.hashCode()
        result = HASH_MULTIPLIER * result + swipeEndEnabled.hashCode()
        result = HASH_MULTIPLIER * result + swipeThreshold.hashCode()
        result = HASH_MULTIPLIER * result + autoScrollZone.hashCode()
        return result
    }

    public companion object {
        /** Disabled gesture configuration with drag and swipe turned off. */
        public val None: ParchmentItemGestureConfig = ParchmentItemGestureConfig()
    }
}

/**
 * Action callbacks for [Modifier.parchmentItemGestures].
 */
@Immutable
public class ParchmentItemGestureCallbacks(
    public val onMove: ((fromIndex: Int, toIndex: Int) -> Unit)? = null,
    public val onSwipeStart: ((index: Int, key: Long) -> Unit)? = null,
    public val onSwipeEnd: ((index: Int, key: Long) -> Unit)? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentItemGestureCallbacks) return false
        return onMove == other.onMove && onSwipeStart == other.onSwipeStart && onSwipeEnd == other.onSwipeEnd
    }

    override fun hashCode(): Int {
        var result = onMove.hashCode()
        result = HASH_MULTIPLIER * result + onSwipeStart.hashCode()
        result = HASH_MULTIPLIER * result + onSwipeEnd.hashCode()
        return result
    }

    public companion object {
        /** Empty gesture callbacks with no reorder or swipe handlers. */
        public val None: ParchmentItemGestureCallbacks = ParchmentItemGestureCallbacks()
    }
}

/**
 * Hoisted 2D drag and horizontal swipe transient visual state paired with a [ParchmentState].
 */
@Stable
public class ParchmentItemGestureState(
    public val state: ParchmentState,
    public val reducedMotion: Boolean = false,
) {
    /** Stable key of the item currently being dragged, or `null` when idle. */
    public var activeDragKey: Long? by mutableStateOf(null)
        private set

    /** Live horizontal drag translation in pixels for [activeDragKey]. */
    public var dragOffsetX: Float by mutableFloatStateOf(0f)
        private set

    /** Live vertical drag translation in pixels for [activeDragKey]. */
    public var dragOffsetY: Float by mutableFloatStateOf(0f)
        private set

    /** Live main-axis drag translation in pixels matching [state]'s layout orientation. */
    public val dragOffsetPx: Float
        get() = if (state.layoutInfo.orientation == Orientation.Vertical) dragOffsetY else dragOffsetX

    /** Stable key of the item currently being horizontally swiped, or `null` when idle. */
    public var activeSwipeKey: Long? by mutableStateOf(null)
        private set

    /** Live horizontal swipe displacement in pixels for [activeSwipeKey]. */
    public var swipeOffsetPx: Float by mutableFloatStateOf(0f)
        private set

    internal fun beginDrag(key: Long) {
        activeDragKey = key
        dragOffsetX = 0f
        dragOffsetY = 0f
    }

    internal fun advanceDrag(
        key: Long,
        deltaPx: Float,
        autoScrollZonePx: Float,
        onMove: ((Int, Int) -> Unit)?,
    ) {
        val vertical = state.layoutInfo.orientation == Orientation.Vertical
        val dx = if (vertical) 0f else deltaPx
        val dy = if (vertical) deltaPx else 0f
        advanceDrag2D(key, dx, dy, autoScrollZonePx, onMove)
    }

    internal fun advanceDrag2D(
        key: Long,
        deltaX: Float,
        deltaY: Float,
        autoScrollZonePx: Float,
        onMove: ((Int, Int) -> Unit)?,
    ) {
        if (activeDragKey != key) return
        dragOffsetX += deltaX
        dragOffsetY += deltaY
        val info = state.layoutInfo
        val currentItem = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        val centerX = currentItem.offset.x.toFloat() + dragOffsetX + currentItem.size.width.toFloat() * HALF
        val centerY = currentItem.offset.y.toFloat() + dragOffsetY + currentItem.size.height.toFloat() * HALF
        val target = resolveDragTarget(info, key, centerX, centerY)
        if (target >= 0 && target != currentItem.index) {
            onMove?.invoke(currentItem.index, target)
            dragOffsetX = 0f
            dragOffsetY = 0f
        }
        val mainCenter = if (info.orientation == Orientation.Vertical) centerY else centerX
        triggerDragAutoScroll(state, info, mainCenter, autoScrollZonePx)
    }

    internal fun endDrag(key: Long) {
        if (activeDragKey == key) {
            activeDragKey = null
            dragOffsetX = 0f
            dragOffsetY = 0f
        }
    }

    internal fun updateSwipe(
        key: Long,
        deltaPx: Float,
        allowStart: Boolean,
        allowEnd: Boolean,
    ) {
        activeSwipeKey = key
        val next = swipeOffsetPx + deltaPx
        val min = if (allowStart) Float.NEGATIVE_INFINITY else 0f
        val max = if (allowEnd) Float.POSITIVE_INFINITY else 0f
        swipeOffsetPx = next.coerceIn(min, max)
    }

    internal fun finishSwipe(
        key: Long,
        index: Int,
        thresholdPx: Float,
        callbacks: ParchmentItemGestureCallbacks,
    ) {
        if (activeSwipeKey != key) return
        val offset = swipeOffsetPx
        activeSwipeKey = null
        swipeOffsetPx = 0f
        if (offset <= -thresholdPx) {
            callbacks.onSwipeStart?.invoke(index, key)
        } else if (offset >= thresholdPx) {
            callbacks.onSwipeEnd?.invoke(index, key)
        }
    }
}

private fun resolveDragTarget(
    info: ParchmentLayoutInfo,
    key: Long,
    centerX: Float,
    centerY: Float,
): Int {
    val vertical = info.orientation == Orientation.Vertical
    return if (isMultiColumnLayout(info)) {
        resolveDropTargetIndex2D(info, key, centerX, centerY)
    } else {
        resolveDropTargetIndex(info, key, if (vertical) centerY else centerX)
    }
}

private fun triggerDragAutoScroll(
    state: ParchmentState,
    info: ParchmentLayoutInfo,
    mainCenter: Float,
    autoScrollZonePx: Float,
) {
    val vertical = info.orientation == Orientation.Vertical
    val viewportExtent = if (vertical) info.viewportSize.height else info.viewportSize.width
    if (autoScrollZonePx <= 0f || viewportExtent <= 0) return
    val autoDelta =
        when {
            mainCenter < autoScrollZonePx -> -AUTO_SCROLL_STEP_PX
            mainCenter > viewportExtent - autoScrollZonePx -> AUTO_SCROLL_STEP_PX
            else -> 0f
        }
    if (autoDelta != 0f) {
        val consumed = state.dispatchRawDelta(autoDelta)
        check(consumed.isFinite())
    }
}

private fun isMultiColumnLayout(info: ParchmentLayoutInfo): Boolean {
    val visible = info.visibleItemsInfo
    val vertical = info.orientation == Orientation.Vertical
    val firstCross = visible.firstOrNull()?.let { if (vertical) it.offset.x else it.offset.y }
    var multiColumn = false
    for (i in 1 until visible.size) {
        val cross = if (vertical) visible[i].offset.x else visible[i].offset.y
        if (cross != firstCross) {
            multiColumn = true
            break
        }
    }
    return multiColumn
}

internal fun resolveDropTargetIndex(
    layoutInfo: ParchmentLayoutInfo,
    draggedKey: Long,
    draggedCenterPx: Float,
): Int {
    val vertical = layoutInfo.orientation == Orientation.Vertical
    for (item in layoutInfo.visibleItemsInfo) {
        if (item.key == draggedKey) continue
        val start = if (vertical) item.offset.y.toFloat() else item.offset.x.toFloat()
        val end = start + (if (vertical) item.size.height else item.size.width).toFloat()
        if (draggedCenterPx in start..end) return item.index
    }
    return -1
}

/** Remembers a [ParchmentItemGestureState] bound to [state] and the active reduced-motion scale. */
@Composable
public fun rememberParchmentItemGestureState(state: ParchmentState): ParchmentItemGestureState {
    val scope = rememberCoroutineScope()
    val reducedMotion = (scope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
    return remember(state, reducedMotion) { ParchmentItemGestureState(state, reducedMotion) }
}
