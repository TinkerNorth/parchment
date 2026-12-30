// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.View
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.compose.lazy.internal.interactions.EdgeAutoScroller
import mobi.parchment.compose.lazy.internal.interactions.ParchmentGridNavigation

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_SWIPE_THRESHOLD_DP = 72
private const val DEFAULT_AUTO_SCROLL_ZONE_DP = 56
private const val DEFAULT_MAX_AUTO_SCROLL_SPEED_DP = 640
private const val DEFAULT_MAX_AUTO_SCROLL_SPEED_PX = 640f
private const val HALF = 0.5f

/**
 * Configuration for opt-in 1D/2D item drag-to-reorder and horizontal swipe actions.
 *
 * @property dragEnabled Whether long-press drag-to-reorder is enabled.
 * @property swipeStartEnabled Whether logical start-direction swipe actions are enabled.
 * @property swipeEndEnabled Whether logical end-direction swipe actions are enabled.
 * @property swipeThreshold Horizontal displacement in [Dp] required to commit a swipe action.
 * @property autoScrollZone Edge proximity band in [Dp] that triggers VSync drag auto-scrolling.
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
        require(swipeThreshold.value.isFinite() && swipeThreshold > 0.dp) { "swipeThreshold must be positive." }
        require(autoScrollZone.value.isFinite() && autoScrollZone >= 0.dp) { "autoScrollZone must be nonnegative." }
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
 * Action callbacks for [parchmentItemGestures].
 *
 * @property onMove Callback invoked with source and target indices when a dragged item swaps slots.
 * @property onSwipeStart Callback invoked with live item index and key when a start-direction swipe commits.
 * @property onSwipeEnd Callback invoked with live item index and key when an end-direction swipe commits.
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
 *
 * @property state Hoisted [ParchmentState] driving the enclosing native Parchment lazy layout.
 * @property reducedMotion Whether reduced-motion scale (`MotionDurationScale == 0f`) is active.
 */
@Stable
public class ParchmentItemGestureState(
    public val state: ParchmentState,
    public val reducedMotion: Boolean = false,
) {
    /** Optional velocity-aware haptic detent controller fired on drag pickup, swap, and swipe commit. */
    public var hapticController: ParchmentHapticDetentController? by mutableStateOf(null)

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

    internal var activeAutoScrollZonePx: Float = 0f
    internal var activeMaxAutoScrollSpeedPxPerSec: Float = DEFAULT_MAX_AUTO_SCROLL_SPEED_PX
    internal var activeDragMainCenterPx: Float = Float.NaN
    internal var activeDragLayoutDirection: LayoutDirection = LayoutDirection.Ltr
    internal var activeSwipeThresholdPx: Float = 0f
    internal var hapticHostView: View? = null

    private val edge = EdgeAutoScroller { stepDragAutoScroll(it) }
    private var activeDragOnMove: ((Int, Int) -> Unit)? = null
    private var swipeThresholdTriggered: Boolean = false

    internal fun beginDrag(
        key: Long,
        autoScrollZonePx: Float = 0f,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        onMove: ((Int, Int) -> Unit)? = null,
    ) {
        if ((activeDragKey != null && activeDragKey != key) || activeSwipeKey != null) return
        activeDragKey = key
        dragOffsetX = 0f
        dragOffsetY = 0f
        activeAutoScrollZonePx = autoScrollZonePx.coerceAtLeast(0f)
        activeDragLayoutDirection = layoutDirection
        activeDragOnMove = onMove
        val info = state.layoutInfo
        val item = info.visibleKey(key)
        activeDragMainCenterPx =
            if (item != null) {
                val vertical = info.orientation == Orientation.Vertical
                if (vertical) {
                    item.offset.y.toFloat() + item.size.height.toFloat() * HALF
                } else {
                    item.offset.x.toFloat() + item.size.width.toFloat() * HALF
                }
            } else {
                Float.NaN
            }
        hapticController?.dispatch(hapticHostView, ParchmentHapticDetentType.DRAG_START)
    }

    internal fun advanceDrag2D(
        key: Long,
        deltaX: Float,
        deltaY: Float,
        autoScrollZonePx: Float,
        onMove: ((Int, Int) -> Unit)?,
    ) {
        val nextX = dragOffsetX + deltaX
        val nextY = dragOffsetY + deltaY
        if (activeDragKey != key || !nextX.isFinite() || !nextY.isFinite()) return
        dragOffsetX = nextX
        dragOffsetY = nextY
        activeAutoScrollZonePx = autoScrollZonePx.coerceAtLeast(0f)
        activeDragOnMove = onMove
        val info = state.layoutInfo
        val currentItem = info.visibleKey(key)
        if (currentItem == null) {
            clearDragState()
            return
        }
        val centerX = currentItem.offset.x.toFloat() + dragOffsetX + currentItem.size.width.toFloat() * HALF
        val centerY = currentItem.offset.y.toFloat() + dragOffsetY + currentItem.size.height.toFloat() * HALF
        activeDragMainCenterPx = if (info.orientation == Orientation.Vertical) centerY else centerX
        evaluateDragSwap(info, key, currentItem, onMove)
    }

    internal fun updateEdge(scope: CoroutineScope) {
        if (activeDragKey != null) edge.update(scope, edgeSpeed)
    }

    private val edgeSpeed: Float
        get() =
            EdgeAutoScroller.speed(
                state,
                activeDragMainCenterPx,
                activeAutoScrollZonePx,
                activeMaxAutoScrollSpeedPxPerSec,
            )

    internal fun stepDragAutoScroll(deltaNanos: Long): Float {
        val key = activeDragKey
        if (key == null || state.layoutInfo.visibleKey(key) == null) {
            if (key != null) clearDragState()
            return 0f
        }
        val consumed = EdgeAutoScroller.scroll(state, activeDragLayoutDirection, edgeSpeed, deltaNanos)
        if (consumed != 0f && activeDragKey == key) {
            val info = state.layoutInfo
            val latestItem = info.visibleKey(key)
            if (latestItem == null) {
                clearDragState()
            } else {
                if (info.orientation == Orientation.Vertical) dragOffsetY += consumed else dragOffsetX += consumed
                evaluateDragSwap(info, key, latestItem, activeDragOnMove)
            }
        }
        return consumed
    }

    internal fun endDrag(key: Long) {
        if (activeDragKey == key) {
            clearDragState()
        }
    }

    internal fun updateSwipe(
        key: Long,
        deltaPx: Float,
        allowStart: Boolean,
        allowEnd: Boolean,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        if (activeDragKey != null || (activeSwipeKey != null && activeSwipeKey != key)) return
        val candidate = swipeOffsetPx + deltaPx
        if (!candidate.isFinite()) return
        if (activeSwipeKey == null) activeSwipeKey = key
        val isRtl = layoutDirection == LayoutDirection.Rtl
        val allowNegative = if (isRtl) allowEnd else allowStart
        val allowPositive = if (isRtl) allowStart else allowEnd
        val min = if (allowNegative) Float.NEGATIVE_INFINITY else 0f
        val max = if (allowPositive) Float.POSITIVE_INFINITY else 0f
        val next = candidate.coerceIn(min, max)
        swipeOffsetPx = next
        val threshold = activeSwipeThresholdPx
        if (threshold > 0f && !swipeThresholdTriggered && kotlin.math.abs(next) >= threshold) {
            swipeThresholdTriggered = true
            hapticController?.dispatch(hapticHostView, ParchmentHapticDetentType.SWIPE_THRESHOLD)
        }
    }

    internal fun finishSwipe(
        key: Long,
        index: Int,
        thresholdPx: Float,
        callbacks: ParchmentItemGestureCallbacks,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        if (activeSwipeKey != key) return
        val offset = swipeOffsetPx
        val host = hapticHostView
        cancelSwipe(key)
        if (thresholdPx <= 0f || !thresholdPx.isFinite() || kotlin.math.abs(offset) < thresholdPx) return
        val info = state.layoutInfo
        val visible = info.findVisibleItem(index)?.takeIf { it.key == key } ?: info.visibleKey(key)
        val resolvedIndex = visible?.index ?: state.targetResolver?.indexForKey(key) ?: -1
        val start = (offset < 0f) xor (layoutDirection == LayoutDirection.Rtl)
        val action = if (start) callbacks.onSwipeStart else callbacks.onSwipeEnd
        if (action != null && resolvedIndex in 0 until state.currentItemCount) {
            hapticController?.dispatch(host, ParchmentHapticDetentType.CONFIRM)
            action(resolvedIndex, key)
        }
    }

    internal fun cancelSwipe(key: Long) {
        if (activeSwipeKey != key) return
        activeSwipeKey = null
        swipeOffsetPx = 0f
        swipeThresholdTriggered = false
        activeSwipeThresholdPx = 0f
        hapticHostView = null
    }

    private fun evaluateDragSwap(
        info: ParchmentLayoutInfo,
        key: Long,
        currentItem: ParchmentItemInfo,
        onMove: ((Int, Int) -> Unit)?,
    ) {
        val centerX = currentItem.offset.x.toFloat() + dragOffsetX + currentItem.size.width.toFloat() * HALF
        val centerY = currentItem.offset.y.toFloat() + dragOffsetY + currentItem.size.height.toFloat() * HALF
        val target = resolveDragTarget(info, key, centerX, centerY)
        if (target >= 0 && target != currentItem.index) {
            hapticController?.dispatch(hapticHostView, ParchmentHapticDetentType.SNAP_TICK)
            onMove?.invoke(currentItem.index, target)
            dragOffsetX = 0f
            dragOffsetY = 0f
        }
    }

    private fun clearDragState() {
        activeDragKey = null
        dragOffsetX = 0f
        dragOffsetY = 0f
        activeAutoScrollZonePx = 0f
        activeDragMainCenterPx = Float.NaN
        activeDragOnMove = null
        edge.stop()
        hapticHostView = null
    }
}

internal fun ParchmentItemGestureState.advanceDrag(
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

private fun ParchmentLayoutInfo.visibleKey(key: Long): ParchmentItemInfo? {
    for (index in visibleItemsInfo.indices) {
        val item = visibleItemsInfo[index]
        if (item.key == key) return item
    }
    return null
}

private fun resolveDragTarget(
    info: ParchmentLayoutInfo,
    key: Long,
    centerX: Float,
    centerY: Float,
): Int {
    val vertical = info.orientation == Orientation.Vertical
    return if (ParchmentGridNavigation.laneCount(info) > 1) {
        resolveDropTargetIndex2D(info, key, centerX, centerY)
    } else {
        resolveDropTargetIndex(info, key, if (vertical) centerY else centerX)
    }
}

internal fun resolveDropTargetIndex(
    layoutInfo: ParchmentLayoutInfo,
    draggedKey: Long,
    draggedCenterPx: Float,
): Int {
    val vertical = layoutInfo.orientation == Orientation.Vertical
    for (index in layoutInfo.visibleItemsInfo.indices) {
        val item = layoutInfo.visibleItemsInfo[index]
        if (item.key == draggedKey) continue
        val start = if (vertical) item.offset.y.toFloat() else item.offset.x.toFloat()
        val end = start + (if (vertical) item.size.height else item.size.width).toFloat()
        if (draggedCenterPx in start..end) return item.index
    }
    return -1
}

/**
 * Remembers a [ParchmentItemGestureState] bound to [state], the active reduced-motion scale,
 * and continuous VSync edge auto-scrolling during active drags.
 *
 * @param state Hoisted [ParchmentState] driving the native Parchment lazy layout.
 * @return A remembered [ParchmentItemGestureState] instance.
 */
@Composable
public fun rememberParchmentItemGestureState(state: ParchmentState): ParchmentItemGestureState =
    rememberParchmentItemGestureState(state = state, hapticController = null)

/**
 * Remembers a [ParchmentItemGestureState] bound to [state], optional [hapticController],
 * reduced-motion scale, and continuous VSync edge auto-scrolling during active drags.
 *
 * @param state Hoisted [ParchmentState] driving the native Parchment lazy layout.
 * @param hapticController Optional [ParchmentHapticDetentController] triggered on pickup, swap, and swipe commit.
 * @return A remembered [ParchmentItemGestureState] instance.
 */
@Composable
public fun rememberParchmentItemGestureState(
    state: ParchmentState,
    hapticController: ParchmentHapticDetentController?,
): ParchmentItemGestureState {
    val scope = rememberCoroutineScope()
    val reducedMotion = (scope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
    val density = LocalDensity.current
    val maxSpeedPx = with(density) { DEFAULT_MAX_AUTO_SCROLL_SPEED_DP.dp.toPx() }
    val gestureState = remember(state, reducedMotion) { ParchmentItemGestureState(state, reducedMotion) }
    gestureState.activeMaxAutoScrollSpeedPxPerSec = maxSpeedPx
    gestureState.hapticController = hapticController
    return gestureState
}
