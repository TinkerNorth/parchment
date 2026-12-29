// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.SoundEffectConstants
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.CriticalSpringDriver
import mobi.parchment.compose.lazy.internal.core.ParchmentA11y
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.compose.lazy.internal.interactions.GestureInteractions
import kotlin.math.abs
import kotlin.math.hypot

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_LASSO_AUTO_SCROLL_ZONE_DP = 56
private const val DEFAULT_LASSO_MAX_SPEED_DP = 640
private const val MAX_LASSO_FRAME_NANOS = 32_000_000L
private const val NANOS_PER_SECOND = 1_000_000_000f

/**
 * Immutable configuration for 2D long-press drag range selection ([Modifier.parchmentDragRangeSelect]).
 *
 * @property autoScrollZone Proximity band in [Dp] near leading and trailing viewport edges that
 * triggers continuous quadratic edge auto-scrolling while dragging a selection lasso.
 * @property maxAutoScrollSpeed Peak edge auto-scroll speed in [Dp] per second at the viewport edge.
 * @property enabled Whether drag range selection gestures are active.
 */
@Immutable
public class ParchmentDragRangeSelectConfig(
    public val autoScrollZone: Dp = DEFAULT_LASSO_AUTO_SCROLL_ZONE_DP.dp,
    public val maxAutoScrollSpeed: Dp = DEFAULT_LASSO_MAX_SPEED_DP.dp,
    public val enabled: Boolean = true,
) {
    init {
        require(autoScrollZone >= 0.dp) { "autoScrollZone must be nonnegative." }
        require(maxAutoScrollSpeed >= 0.dp) { "maxAutoScrollSpeed must be nonnegative." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentDragRangeSelectConfig) return false
        return autoScrollZone == other.autoScrollZone &&
            maxAutoScrollSpeed == other.maxAutoScrollSpeed &&
            enabled == other.enabled
    }

    override fun hashCode(): Int {
        var result = autoScrollZone.hashCode()
        result = HASH_MULTIPLIER * result + maxAutoScrollSpeed.hashCode()
        result = HASH_MULTIPLIER * result + enabled.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentDragRangeSelectConfig(autoScrollZone=$autoScrollZone, " +
            "maxAutoScrollSpeed=$maxAutoScrollSpeed, enabled=$enabled)"

    public companion object {
        /** Default drag range selection configuration with 56dp auto-scroll zone and 640dp/s peak speed. */
        public val Default: ParchmentDragRangeSelectConfig = ParchmentDragRangeSelectConfig()
    }
}

/**
 * Attaches 2D long-press drag-to-range-select lasso support to a native Parchment lazy layout.
 *
 * Long-pressing an item anchors a selection session toggling that item's selection state; dragging
 * across visible 1D or 2D items continuously applies the target selection state across the
 * inclusive span between the anchor and current item while rolling back items outside the active
 * span to their pre-lasso selection snapshot. Holding near the leading or trailing viewport edge
 * smoothly auto-scrolls on VSync with quadratic proximity ramping and updates live accessibility
 * state descriptions.
 *
 * @param state Hoisted [ParchmentState] driving the lazy layout.
 * @param selectionState Hoisted [ParchmentSelectionState] updated during the lasso gesture.
 * @param orderedKeys Provider returning the collection's ordered stable 64-bit item keys.
 * @param config Tuning parameters controlling edge auto-scroll zone, peak speed, and enabled state.
 * @param onSelectionChanged Optional callback invoked with the updated selected item count when
 * selection changes during the lasso gesture.
 * @return A [Modifier] attaching the drag range selection node.
 */
public fun Modifier.parchmentDragRangeSelect(
    state: ParchmentState,
    selectionState: ParchmentSelectionState,
    orderedKeys: () -> List<Long>,
    config: ParchmentDragRangeSelectConfig = ParchmentDragRangeSelectConfig.Default,
    onSelectionChanged: ((Int) -> Unit)? = null,
): Modifier =
    this.then(
        ParchmentDragRangeSelectElement(
            state = state,
            selectionState = selectionState,
            orderedKeys = orderedKeys,
            config = config,
            onSelectionChanged = onSelectionChanged,
        ),
    )

internal class LassoSession(
    @JvmField val anchorIndex: Int,
    @JvmField val anchorKey: Long,
    @JvmField val targetSelected: Boolean,
    @JvmField val preLassoSelection: Set<Long>,
) {
    @JvmField var currentIndex: Int = anchorIndex

    @JvmField var previousSpanMin: Int = -1

    @JvmField var previousSpanMax: Int = -1
}

internal fun applyLassoSpan(
    session: LassoSession,
    selectionState: ParchmentSelectionState,
    orderedKeys: List<Long>,
    currentIndex: Int,
): Boolean {
    if (orderedKeys.isEmpty()) return false
    val lastIdx = orderedKeys.lastIndex
    val anchor = session.anchorIndex.coerceIn(0, lastIdx)
    val cur = currentIndex.coerceIn(0, lastIdx)
    val spanMin = minOf(anchor, cur)
    val spanMax = maxOf(anchor, cur)
    val unchangedSpan = spanMin == session.previousSpanMin && spanMax == session.previousSpanMax
    var changed = false
    if (!unchangedSpan) {
        changed = rollbackOutsideLassoSpan(session, selectionState, orderedKeys, spanMin, spanMax)
        for (index in spanMin..spanMax) {
            val key = orderedKeys[index]
            if (selectionState.isSelected(key) != session.targetSelected) {
                selectionState.setSelected(key, session.targetSelected)
                changed = true
            }
        }
        session.currentIndex = cur
        session.previousSpanMin = spanMin
        session.previousSpanMax = spanMax
    }
    return changed
}

private fun rollbackOutsideLassoSpan(
    session: LassoSession,
    selectionState: ParchmentSelectionState,
    orderedKeys: List<Long>,
    spanMin: Int,
    spanMax: Int,
): Boolean {
    if (session.previousSpanMin < 0) return false
    val lastIdx = orderedKeys.lastIndex
    val prevMin = session.previousSpanMin.coerceIn(0, lastIdx)
    val prevMax = session.previousSpanMax.coerceIn(0, lastIdx)
    var changed = false
    for (index in prevMin..prevMax) {
        if (index !in spanMin..spanMax) {
            val key = orderedKeys[index]
            val restored = key in session.preLassoSelection
            if (selectionState.isSelected(key) != restored) {
                selectionState.setSelected(key, restored)
                changed = true
            }
        }
    }
    return changed
}

internal fun resolveLassoItemAt(
    info: ParchmentLayoutInfo,
    pointerX: Float,
    pointerY: Float,
): ParchmentItemInfo? {
    val visible = info.visibleItemsInfo
    if (visible.isEmpty() || !pointerX.isFinite() || !pointerY.isFinite()) return null
    var bestItem: ParchmentItemInfo? = null
    var bestDistSq = Float.POSITIVE_INFINITY
    for (index in visible.indices) {
        val item = visible[index]
        val left = item.offset.x.toFloat()
        val top = item.offset.y.toFloat()
        val right = left + item.size.width.toFloat()
        val bottom = top + item.size.height.toFloat()
        val dx = (left - pointerX).coerceAtLeast(0f) + (pointerX - right).coerceAtLeast(0f)
        val dy = (top - pointerY).coerceAtLeast(0f) + (pointerY - bottom).coerceAtLeast(0f)
        val distSq = dx * dx + dy * dy
        if (distSq < bestDistSq) {
            bestDistSq = distSq
            bestItem = item
            if (distSq == 0f) break
        }
    }
    return bestItem
}

private class LassoAutoScrollParams(
    val pointerPosition: Offset,
    val zonePx: Float,
    val maxSpeedPxPerSec: Float,
    val layoutDirection: LayoutDirection,
)

private fun stepLassoAutoScroll(
    state: ParchmentState,
    deltaNanos: Long,
    params: LassoAutoScrollParams,
): Boolean {
    val info = state.layoutInfo
    val vertical = info.orientation == Orientation.Vertical
    val viewportExtent = if (vertical) info.viewportSize.height else info.viewportSize.width
    val pointerMain = if (vertical) params.pointerPosition.y else params.pointerPosition.x
    val speed =
        computeQuadraticEdgeAutoScrollSpeed(
            positionPx = pointerMain,
            viewportExtentPx = viewportExtent,
            zonePx = params.zonePx,
            maxSpeedPxPerSec = params.maxSpeedPxPerSec,
        )
    if (speed == 0f) return false
    val dtSec = deltaNanos.coerceIn(0L, MAX_LASSO_FRAME_NANOS).toFloat() / NANOS_PER_SECOND
    val rawDelta = speed * dtSec
    val mirrored =
        CircularVirtualSpace.isEffectiveReverseScrolling(info.orientation, info.reverseLayout, params.layoutDirection)
    val signedDelta = if (mirrored) -rawDelta else rawDelta
    val consumed = state.dispatchRawDelta(signedDelta)
    return consumed != 0f
}

private class ParchmentDragRangeSelectElement(
    val state: ParchmentState,
    val selectionState: ParchmentSelectionState,
    val orderedKeys: () -> List<Long>,
    val config: ParchmentDragRangeSelectConfig,
    val onSelectionChanged: ((Int) -> Unit)?,
) : ModifierNodeElement<ParchmentDragRangeSelectNode>() {
    override fun create(): ParchmentDragRangeSelectNode =
        ParchmentDragRangeSelectNode(
            state = state,
            selectionState = selectionState,
            orderedKeys = orderedKeys,
            config = config,
            onSelectionChanged = onSelectionChanged,
        )

    override fun update(node: ParchmentDragRangeSelectNode) {
        node.updateTarget(state, selectionState, orderedKeys, config, onSelectionChanged)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentDragRangeSelect"
        properties["enabled"] = config.enabled
        properties["autoScrollZone"] = config.autoScrollZone
        properties["maxAutoScrollSpeed"] = config.maxAutoScrollSpeed
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentDragRangeSelectElement) return false
        val statesMatch = state == other.state && selectionState == other.selectionState && config == other.config
        return statesMatch && orderedKeys == other.orderedKeys && onSelectionChanged == other.onSelectionChanged
    }

    override fun hashCode(): Int {
        var result = state.hashCode()
        result = HASH_MULTIPLIER * result + selectionState.hashCode()
        result = HASH_MULTIPLIER * result + orderedKeys.hashCode()
        result = HASH_MULTIPLIER * result + config.hashCode()
        return HASH_MULTIPLIER * result + (onSelectionChanged?.hashCode() ?: 0)
    }
}

internal class ParchmentDragRangeSelectNode(
    @JvmField var state: ParchmentState,
    @JvmField var selectionState: ParchmentSelectionState,
    @JvmField var orderedKeys: () -> List<Long>,
    @JvmField var config: ParchmentDragRangeSelectConfig,
    @JvmField var onSelectionChanged: ((Int) -> Unit)?,
) : Modifier.Node(),
    PointerInputModifierNode,
    KeyInputModifierNode,
    SemanticsModifierNode,
    CompositionLocalConsumerModifierNode {
    private var trackedPointerId: PointerId? = null
    private var downPosition: Offset = Offset.Zero
    private var lastPointerPosition: Offset = Offset.Zero
    private var lassoSession: LassoSession? = null

    @JvmField var keyboardSession: LassoSession? = null

    @JvmField var keyboardCursorIndex: Int = -1
    private var longPressJob: Job? = null
    private var autoScrollJob: Job? = null

    fun updateTarget(
        nextState: ParchmentState,
        nextSelectionState: ParchmentSelectionState,
        nextOrderedKeys: () -> List<Long>,
        nextConfig: ParchmentDragRangeSelectConfig,
        nextOnSelectionChanged: ((Int) -> Unit)?,
    ) {
        val stateSwapped = state !== nextState || selectionState !== nextSelectionState
        state = nextState
        selectionState = nextSelectionState
        orderedKeys = nextOrderedKeys
        config = nextConfig
        onSelectionChanged = nextOnSelectionChanged
        if (!nextConfig.enabled || stateSwapped) {
            resetSession()
        }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        if (lassoSession != null || keyboardSession != null) {
            val resources = if (isAttached) currentValueOf(LocalContext).resources else null
            val selectedCount = selectionState.count
            stateDescription =
                ParchmentA11y.quantityString(
                    resources = resources,
                    resId = R.plurals.parchment_compose_selected_count,
                    quantity = selectedCount,
                    fallback = "$selectedCount selected",
                )
        }
    }

    override fun onPreKeyEvent(event: KeyEvent): Boolean = false

    override fun onKeyEvent(event: KeyEvent): Boolean = handleDragRangeKeyEvent(this, event)

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (!config.enabled) return
        val session = lassoSession
        if (session != null && pass == PointerEventPass.Initial) {
            val tracked = pointerEvent.changes.firstOrNull { it.id == trackedPointerId }
            if (tracked == null || !tracked.pressed) {
                tracked?.consume()
                resetSession()
            } else {
                tracked.consume()
                lastPointerPosition = tracked.position
                val hit = resolveLassoItemAt(state.layoutInfo, lastPointerPosition.x, lastPointerPosition.y)
                if (hit != null && applyLassoSpan(session, selectionState, orderedKeys(), hit.index)) {
                    invalidateSemantics()
                    onSelectionChanged?.invoke(selectionState.count)
                }
            }
        } else if (session == null && pass == PointerEventPass.Main) {
            handleIdlePointerEvent(pointerEvent)
        }
    }

    override fun onCancelPointerInput() = resetSession()

    override fun onDetach() = resetSession()

    private fun handleIdlePointerEvent(pointerEvent: PointerEvent) {
        val changes = pointerEvent.changes
        val activeId = trackedPointerId
        if (activeId == null) {
            val down = changes.firstOrNull { it.pressed && !it.previousPressed }
            if (down != null && changes.size == 1) {
                trackedPointerId = down.id
                downPosition = down.position
                lastPointerPosition = down.position
                val timeoutMs = currentValueOf(LocalViewConfiguration).longPressTimeoutMillis
                longPressJob?.cancel()
                longPressJob =
                    coroutineScope.launch {
                        delay(timeoutMs)
                        activateLasso()
                    }
            }
            return
        }
        val tracked = changes.firstOrNull { it.id == activeId }
        val touchSlop = currentValueOf(LocalViewConfiguration).touchSlop
        val movedPastSlop =
            tracked != null &&
                hypot(tracked.position.x - downPosition.x, tracked.position.y - downPosition.y) > touchSlop
        val pointerInterrupted = tracked == null || !tracked.pressed || tracked.isConsumed
        if (pointerInterrupted || changes.size > 1 || movedPastSlop) {
            resetSession()
        } else {
            lastPointerPosition = tracked.position
        }
    }

    private fun activateLasso() {
        if (!isAttached || !config.enabled || trackedPointerId == null) return
        val anchorItem = resolveLassoItemAt(state.layoutInfo, lastPointerPosition.x, lastPointerPosition.y)
        if (anchorItem == null) {
            resetSession()
            return
        }
        val session =
            LassoSession(
                anchorIndex = anchorItem.index,
                anchorKey = anchorItem.key,
                targetSelected = !selectionState.isSelected(anchorItem.key),
                preLassoSelection = selectionState.selectedKeys.toHashSet(),
            )
        lassoSession = session
        GestureInteractions.applyDragLassoHit(this, session, lastPointerPosition, invalidate = false)
        invalidateSemantics()
        autoScrollJob?.cancel()
        autoScrollJob =
            coroutineScope.launch {
                var lastNanos = CriticalSpringDriver.NO_FRAME_NANOS
                while (lassoSession === session && isAttached) {
                    val frameNanos = withFrameNanos { it }
                    val elapsed =
                        if (lastNanos != CriticalSpringDriver.NO_FRAME_NANOS) frameNanos - lastNanos else 0L
                    lastNanos = frameNanos
                    if (elapsed > 0L) {
                        val density = requireDensity()
                        val params =
                            LassoAutoScrollParams(
                                pointerPosition = lastPointerPosition,
                                zonePx = with(density) { config.autoScrollZone.toPx() },
                                maxSpeedPxPerSec = with(density) { config.maxAutoScrollSpeed.toPx() },
                                layoutDirection = requireLayoutDirection(),
                            )
                        if (stepLassoAutoScroll(state, elapsed, params)) {
                            GestureInteractions.applyDragLassoHit(
                                this@ParchmentDragRangeSelectNode,
                                session,
                                lastPointerPosition,
                                true,
                            )
                        }
                    }
                }
            }
    }

    private fun resetSession() {
        longPressJob?.cancel()
        longPressJob = null
        autoScrollJob?.cancel()
        autoScrollJob = null
        val wasActive = lassoSession != null || keyboardSession != null
        lassoSession = null
        keyboardSession = null
        keyboardCursorIndex = -1
        trackedPointerId = null
        if (wasActive && isAttached) {
            invalidateSemantics()
        }
    }
}

private fun handleDragRangeKeyEvent(
    node: ParchmentDragRangeSelectNode,
    event: KeyEvent,
): Boolean {
    val keys = if (node.config.enabled && event.type == KeyEventType.KeyDown) node.orderedKeys() else emptyList()
    if (keys.isEmpty()) return false
    val key = event.key
    val direction = FocusNav.mapDirectionKeyToFocus(key)
    return when {
        key == Key.Spacebar || key == Key.ButtonX -> {
            val index = resolveKeyboardFocusIndex(node.state, keys, node.keyboardCursorIndex)
            node.selectionState.toggle(keys[index])
            node.keyboardSession = null
            node.keyboardCursorIndex = index
            if (node.isAttached) {
                val hostView = node.currentValueOf(LocalView)
                if (hostView.isSoundEffectsEnabled) hostView.playSoundEffect(SoundEffectConstants.CLICK)
            }
            node.invalidateSemantics()
            node.onSelectionChanged?.invoke(node.selectionState.count)
            true
        }
        event.isShiftPressed && direction != null -> extendDragRange(node, key, direction, keys)
        direction != null -> {
            val hadSession = node.keyboardSession != null
            node.keyboardSession = null
            node.keyboardCursorIndex = -1
            if (hadSession && node.isAttached) node.invalidateSemantics()
            false
        }
        else -> false
    }
}

private fun extendDragRange(
    node: ParchmentDragRangeSelectNode,
    key: Key,
    direction: FocusDirection,
    keys: List<Long>,
): Boolean {
    val layoutDirection = if (node.isAttached) node.requireLayoutDirection() else LayoutDirection.Ltr
    val step = resolveRangeKeyStep(key, node.state.layoutInfo, layoutDirection)
    if (step == 0) return false
    val session =
        node.keyboardSession ?: run {
            val anchor = resolveKeyboardFocusIndex(node.state, keys, node.keyboardCursorIndex)
            node.keyboardCursorIndex = anchor
            LassoSession(
                anchorIndex = anchor,
                anchorKey = keys[anchor],
                targetSelected = true,
                preLassoSelection = node.selectionState.selectedKeys.toHashSet(),
            ).also { node.keyboardSession = it }
        }
    val nextIndex = (node.keyboardCursorIndex + step).coerceIn(0, keys.lastIndex)
    node.keyboardCursorIndex = nextIndex
    if (applyLassoSpan(session, node.selectionState, keys, nextIndex)) {
        node.invalidateSemantics()
        node.onSelectionChanged?.invoke(node.selectionState.count)
    }
    if (node.isAttached) {
        val moved = node.currentValueOf(LocalFocusManager).moveFocus(direction)
        if (!moved) {
            // Keep range selection anchored cleanly at viewport/collection boundary.
        }
    }
    return true
}

private fun resolveKeyboardFocusIndex(
    state: ParchmentState,
    keys: List<Long>,
    fallbackCursor: Int,
): Int {
    val pinned = state.pinnedItems
    for (i in pinned.size - 1 downTo 0) {
        val entry = pinned[i]
        val pinnedKey = entry.key as? Long
        val matchedIndex = if (pinnedKey != null) keys.indexOf(pinnedKey) else entry.index
        if (matchedIndex in keys.indices) return matchedIndex
    }
    return if (fallbackCursor in keys.indices) {
        fallbackCursor
    } else {
        state.firstVisibleItemIndex.coerceIn(0, keys.lastIndex)
    }
}

internal fun resolveRangeKeyStep(
    key: Key,
    info: ParchmentLayoutInfo,
    layoutDirection: LayoutDirection,
): Int {
    val vertical = info.orientation == Orientation.Vertical
    val lanes = resolveVisibleLaneCount(info)
    val mainSign =
        if (CircularVirtualSpace.isEffectiveReverseScrolling(info.orientation, info.reverseLayout, layoutDirection)) {
            -1
        } else {
            1
        }
    val horizontalCrossSign = if (layoutDirection == LayoutDirection.Rtl) -1 else 1
    val rawVert =
        when (key) {
            Key.DirectionDown -> 1
            Key.DirectionUp -> -1
            else -> 0
        }
    val rawHoriz =
        when (key) {
            Key.DirectionRight -> 1
            Key.DirectionLeft -> -1
            else -> 0
        }
    val mainDelta = if (vertical) rawVert else rawHoriz
    val crossDelta = if (vertical) rawHoriz * horizontalCrossSign else rawVert
    return when {
        mainDelta != 0 -> mainDelta * lanes * mainSign
        lanes > 1 -> crossDelta
        else -> 0
    }
}

private fun resolveVisibleLaneCount(info: ParchmentLayoutInfo): Int {
    val visible = info.visibleItemsInfo
    if (visible.size <= 1) return 1
    val vertical = info.orientation == Orientation.Vertical
    val first = visible[0]
    val firstMain = if (vertical) first.offset.y else first.offset.x
    val tolerance = (if (vertical) first.size.height else first.size.width) / 2
    var count = 1
    for (i in 1 until visible.size) {
        val item = visible[i]
        val main = if (vertical) item.offset.y else item.offset.x
        if (abs(main - firstMain) <= tolerance) {
            count++
        } else {
            break
        }
    }
    return count.coerceAtLeast(1)
}
