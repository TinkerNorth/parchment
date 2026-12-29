// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.View
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.CriticalSpringDriver
import mobi.parchment.compose.lazy.internal.core.ViewportItemMetrics

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_SWIPE_THRESHOLD_DP = 72
private const val DEFAULT_AUTO_SCROLL_ZONE_DP = 56
private const val DEFAULT_MAX_AUTO_SCROLL_SPEED_DP = 640
private const val DEFAULT_MAX_AUTO_SCROLL_SPEED_PX = 640f
private const val MAX_AUTO_SCROLL_FRAME_NANOS = 32_000_000L
private const val NANOS_PER_SECOND = 1_000_000_000f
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
    public var hapticController: ParchmentHapticDetentController? = null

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
        val item = info.visibleItemsInfo.firstOrNull { it.key == key }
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
        activeAutoScrollZonePx = autoScrollZonePx.coerceAtLeast(0f)
        activeDragOnMove = onMove
        val info = state.layoutInfo
        val currentItem = info.visibleItemsInfo.firstOrNull { it.key == key }
        if (currentItem == null) {
            clearDragState()
            return
        }
        val centerX = currentItem.offset.x.toFloat() + dragOffsetX + currentItem.size.width.toFloat() * HALF
        val centerY = currentItem.offset.y.toFloat() + dragOffsetY + currentItem.size.height.toFloat() * HALF
        activeDragMainCenterPx = if (info.orientation == Orientation.Vertical) centerY else centerX
        evaluateDragSwap(info, key, currentItem, onMove)
    }

    internal fun stepDragAutoScroll(deltaNanos: Long): Float {
        val key = activeDragKey
        val info = state.layoutInfo
        val currentItem = if (key != null) info.visibleItemsInfo.firstOrNull { it.key == key } else null
        if (key != null && currentItem == null) {
            clearDragState()
        }
        if (key == null || currentItem == null) return 0f
        val vertical = info.orientation == Orientation.Vertical
        val pointerMain =
            resolveDragMainCenter(currentItem, vertical, activeDragMainCenterPx, dragOffsetX, dragOffsetY)
        val rawDelta =
            computeFrameAutoScrollDelta(
                info = info,
                pointerMain = pointerMain,
                zonePx = activeAutoScrollZonePx,
                maxSpeedPxPerSec = activeMaxAutoScrollSpeedPxPerSec,
                deltaNanos = deltaNanos,
            )
        var consumed = 0f
        if (rawDelta != 0f) {
            val mirrored =
                CircularVirtualSpace.isEffectiveReverseScrolling(
                    info.orientation,
                    info.reverseLayout,
                    activeDragLayoutDirection,
                )
            val signedDelta = if (mirrored) -rawDelta else rawDelta
            consumed = state.dispatchRawDelta(signedDelta)
            if (consumed != 0f) {
                val visualShift = if (mirrored) -consumed else consumed
                dragOffsetX += if (vertical) 0f else visualShift
                dragOffsetY += if (vertical) visualShift else 0f
                evaluateDragSwap(state.layoutInfo, key, currentItem, activeDragOnMove)
            }
        }
        return consumed
    }

    internal suspend fun runDragAutoScrollLoop() {
        var lastFrameNanos = CriticalSpringDriver.NO_FRAME_NANOS
        while (activeDragKey != null) {
            val frameNanos = withFrameNanos { it }
            val deltaNanos =
                if (lastFrameNanos != CriticalSpringDriver.NO_FRAME_NANOS) {
                    (frameNanos - lastFrameNanos).coerceAtLeast(0L)
                } else {
                    0L
                }
            val consumed = stepDragAutoScroll(deltaNanos)
            check(consumed.isFinite())
            lastFrameNanos = frameNanos
        }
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
        activeSwipeKey = key
        val isRtl = layoutDirection == LayoutDirection.Rtl
        val allowNegative = if (isRtl) allowEnd else allowStart
        val allowPositive = if (isRtl) allowStart else allowEnd
        val min = if (allowNegative) Float.NEGATIVE_INFINITY else 0f
        val max = if (allowPositive) Float.POSITIVE_INFINITY else 0f
        val next = (swipeOffsetPx + deltaPx).coerceIn(min, max)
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
        activeSwipeKey = null
        swipeOffsetPx = 0f
        swipeThresholdTriggered = false
        val visible = state.layoutInfo.visibleItemsInfo
        val resolvedIndex = visible.firstOrNull { it.key == key }?.index ?: index
        val logicalOffset = if (layoutDirection == LayoutDirection.Rtl) -offset else offset
        if (logicalOffset <= -thresholdPx) {
            hapticController?.dispatch(hapticHostView, ParchmentHapticDetentType.CONFIRM)
            callbacks.onSwipeStart?.invoke(resolvedIndex, key)
        } else if (logicalOffset >= thresholdPx) {
            hapticController?.dispatch(hapticHostView, ParchmentHapticDetentType.CONFIRM)
            callbacks.onSwipeEnd?.invoke(resolvedIndex, key)
        }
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
    }
}

private fun resolveDragMainCenter(
    item: ParchmentItemInfo,
    vertical: Boolean,
    trackedCenter: Float,
    dragOffsetX: Float,
    dragOffsetY: Float,
): Float =
    when {
        trackedCenter.isFinite() -> trackedCenter
        vertical -> item.offset.y.toFloat() + dragOffsetY + item.size.height.toFloat() * HALF
        else -> item.offset.x.toFloat() + dragOffsetX + item.size.width.toFloat() * HALF
    }

private fun computeFrameAutoScrollDelta(
    info: ParchmentLayoutInfo,
    pointerMain: Float,
    zonePx: Float,
    maxSpeedPxPerSec: Float,
    deltaNanos: Long,
): Float {
    if (deltaNanos <= 0L) return 0f
    val viewportExtent = ViewportItemMetrics.viewportMainExtent(info)
    val speed = computeQuadraticEdgeAutoScrollSpeed(pointerMain, viewportExtent, zonePx, maxSpeedPxPerSec)
    val dtSec = deltaNanos.coerceIn(0L, MAX_AUTO_SCROLL_FRAME_NANOS).toFloat() / NANOS_PER_SECOND
    return speed * dtSec
}

internal fun computeQuadraticEdgeAutoScrollSpeed(
    positionPx: Float,
    viewportExtentPx: Int,
    zonePx: Float,
    maxSpeedPxPerSec: Float,
): Float {
    val invalid =
        zonePx <= 0f || viewportExtentPx <= 0 || maxSpeedPxPerSec <= 0f || !positionPx.isFinite()
    if (invalid) return 0f
    val viewportFloat = viewportExtentPx.toFloat()
    val effectiveZone = minOf(zonePx, viewportFloat * HALF)
    return when {
        positionPx < effectiveZone -> {
            val dist = positionPx.coerceAtLeast(0f)
            val ratio = ((effectiveZone - dist) / effectiveZone).coerceIn(0f, 1f)
            -maxSpeedPxPerSec * ratio * ratio
        }
        positionPx > viewportFloat - effectiveZone -> {
            val dist = (viewportFloat - positionPx).coerceAtLeast(0f)
            val ratio = ((effectiveZone - dist) / effectiveZone).coerceIn(0f, 1f)
            maxSpeedPxPerSec * ratio * ratio
        }
        else -> 0f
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
    LaunchedEffect(gestureState, gestureState.activeDragKey) {
        if (gestureState.activeDragKey != null) {
            gestureState.runDragAutoScrollLoop()
        }
    }
    return gestureState
}
