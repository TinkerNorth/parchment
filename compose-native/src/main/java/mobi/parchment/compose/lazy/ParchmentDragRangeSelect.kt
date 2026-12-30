// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.SoundEffectConstants
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isFinite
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import mobi.parchment.compose.lazy.internal.core.ParchmentA11y
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.compose.lazy.internal.interactions.EdgeAutoScroller
import mobi.parchment.compose.lazy.internal.interactions.GestureInteractions
import mobi.parchment.compose.lazy.internal.interactions.LassoSession
import mobi.parchment.compose.lazy.internal.interactions.locate
import kotlin.math.hypot
import mobi.parchment.compose.lazy.library.R as NativeR

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_LASSO_AUTO_SCROLL_ZONE_DP = 56
private const val DEFAULT_LASSO_MAX_SPEED_DP = 640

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
        require(autoScrollZone.value.isFinite() && autoScrollZone >= 0.dp) { "autoScrollZone must be nonnegative." }
        require(maxAutoScrollSpeed.value.isFinite() && maxAutoScrollSpeed >= 0.dp) {
            "maxAutoScrollSpeed must be finite and nonnegative."
        }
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

/** Controls one in-progress pointer or keyboard range selection, for example from a back handler. */
@Stable
public class ParchmentDragRangeSelectState internal constructor() {
    internal var owner: ParchmentDragRangeSelectNode? by mutableStateOf(null)

    internal val committedKeys: ParchmentKeySet?
        get() = owner?.session?.preLassoSelection

    /** Whether a preview can be cancelled. */
    public val isActive: Boolean
        get() = owner != null

    /** Restores the selection and its ordering before this preview. Does nothing while idle. */
    public fun cancel() {
        owner?.cancelSession()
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
 * state descriptions. Release the pointer or press Enter to commit. Back, Escape, detachment,
 * disabling the modifier, or [ParchmentDragRangeSelectState.cancel] restores the original order.
 * Access the active preview through [ParchmentSelectionState.rangeSelectState].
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

internal class ParchmentDragRangeSelectElement(
    @JvmField val state: ParchmentState,
    @JvmField val selectionState: ParchmentSelectionState,
    @JvmField val orderedKeys: () -> List<Long>,
    @JvmField val config: ParchmentDragRangeSelectConfig,
    @JvmField val onSelectionChanged: ((Int) -> Unit)?,
) : ModifierNodeElement<ParchmentDragRangeSelectNode>() {
    override fun create(): ParchmentDragRangeSelectNode = ParchmentDragRangeSelectNode(this)

    override fun update(node: ParchmentDragRangeSelectNode) {
        node.updateTarget(this)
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
        return statesMatch &&
            orderedKeys == other.orderedKeys &&
            onSelectionChanged == other.onSelectionChanged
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
    @JvmField var target: ParchmentDragRangeSelectElement,
) : Modifier.Node(),
    PointerInputModifierNode,
    KeyInputModifierNode,
    SemanticsModifierNode,
    CompositionLocalConsumerModifierNode {
    @JvmField var session: LassoSession? = null
    private val pointer = RangePointer(this)
    private var handledKey: Key? = null

    fun updateTarget(next: ParchmentDragRangeSelectElement) {
        val replaced =
            target.state !== next.state ||
                target.selectionState !== next.selectionState
        if (!next.config.enabled || replaced) cancelSession()
        target = next
        val active = session ?: return
        refresh(active)
        pointer.updateEdge()
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        if (session != null) {
            val resources = if (isAttached) currentValueOf(LocalContext).resources else null
            val selectedCount = target.selectionState.count
            stateDescription =
                ParchmentA11y.quantityString(
                    resources = resources,
                    resId = NativeR.plurals.parchment_compose_selected_count,
                    quantity = selectedCount,
                    fallback = "$selectedCount selected",
                )
        }
    }

    override fun onPreKeyEvent(event: KeyEvent): Boolean {
        val release = event.type == KeyEventType.KeyUp && event.key == handledKey
        if (release) handledKey = null
        if (session == null || event.type != KeyEventType.KeyDown) return release
        val handled =
            when (event.key) {
                Key.Back, Key.Escape, Key.ButtonB -> {
                    cancelSession()
                    true
                }
                Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.ButtonA -> {
                    commitSession()
                    true
                }
                else -> false
            }
        if (handled && isAttached) handledKey = event.key
        return handled
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!target.config.enabled || event.type != KeyEventType.KeyDown || pointer.tracking) return false
        val direction = FocusNav.mapDirectionKeyToFocus(event.key)
        return when {
            event.key == Key.Spacebar || event.key == Key.ButtonX -> toggleFocusedKey()
            direction != null && event.isShiftPressed -> extendRange(event.key, direction)
            else -> {
                if (direction != null) commitSession()
                false
            }
        }
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (!target.config.enabled) return
        pointer.handle(pointerEvent, pass)
    }

    override fun onCancelPointerInput() = cancelSession()

    override fun onDetach() {
        handledKey = null
        cancelSession()
    }

    override fun onReset() {
        handledKey = null
        cancelSession()
    }

    fun cancelSession() {
        val active = session
        endSession()
        if (active != null && target.selectionState.publish(active.preLassoSelection)) notifyChange()
    }

    fun endSession() {
        pointer.stop()
        if (session != null) {
            session = null
            val state = target.selectionState.rangeSelectState
            if (state.owner === this) state.owner = null
            if (isAttached) invalidateSemantics()
        }
    }
}

private fun ParchmentDragRangeSelectNode.toggleFocusedKey(): Boolean {
    commitSession()
    val keys = target.orderedKeys()
    if (keys.isEmpty()) return false
    val index = resolveKeyboardFocusIndex(target.state, keys)
    target.selectionState.toggle(keys[index])
    val host = currentValueOf(LocalView)
    if (host.isSoundEffectsEnabled) host.playSoundEffect(SoundEffectConstants.CLICK)
    notifyChange()
    return true
}

private fun ParchmentDragRangeSelectNode.extendRange(
    key: Key,
    direction: FocusDirection,
): Boolean {
    val step = GestureInteractions.resolveItemMoveDelta(key, target.state.layoutInfo, requireLayoutDirection())
    val keys = target.orderedKeys()
    if (keys.isEmpty() || step == 0) {
        if (keys.isEmpty()) cancelSession()
        return false
    }
    val active =
        session ?: run {
            val index = resolveKeyboardFocusIndex(target.state, keys)
            start(index, keys[index], keyboard = true)
        }
    val cursor = keys.locate(active.currentIndex, active.cursorKey)
    if (cursor < 0) {
        cancelSession()
    } else {
        val index = (cursor.toLong() + step).coerceIn(0L, keys.lastIndex.toLong()).toInt()
        preview(active, keys, index)
        if (session === active) currentValueOf(LocalFocusManager).moveFocus(direction)
    }
    return true
}

private fun ParchmentDragRangeSelectNode.start(
    index: Int,
    key: Long,
    keyboard: Boolean,
): LassoSession {
    target.selectionState.rangeSelectState.cancel()
    val previous = target.selectionState.keySet
    val active = LassoSession(index, key, keyboard || key !in previous, previous)
    session = active
    target.selectionState.rangeSelectState.owner = this
    invalidateSemantics()
    return active
}

private fun ParchmentDragRangeSelectNode.refresh(active: LassoSession) {
    val keys = target.orderedKeys()
    preview(active, keys, keys.locate(active.currentIndex, active.cursorKey))
}

private fun ParchmentDragRangeSelectNode.preview(
    active: LassoSession,
    keys: List<Long>,
    index: Int,
) {
    if (index < 0) {
        cancelSession()
    } else {
        val changed = active.apply(target.selectionState, keys, index)
        if (active.anchorIndex < 0) endSession()
        if (changed) notifyChange()
    }
}

private fun ParchmentDragRangeSelectNode.commitSession() {
    session?.let(::refresh)
    endSession()
}

private fun ParchmentDragRangeSelectNode.notifyChange() {
    if (isAttached) invalidateSemantics()
    target.onSelectionChanged?.invoke(target.selectionState.count)
}

private fun resolveKeyboardFocusIndex(
    state: ParchmentState,
    keys: List<Long>,
): Int {
    val pinned = state.pinnedItems
    for (i in pinned.size - 1 downTo 0) {
        val entry = pinned[i]
        val pinnedKey = entry.key as? Long
        val matchedIndex = if (pinnedKey != null) keys.indexOf(pinnedKey) else entry.index
        if (matchedIndex in keys.indices) return matchedIndex
    }
    return state.firstVisibleItemIndex.coerceIn(0, keys.lastIndex)
}

private class RangePointer(
    private val node: ParchmentDragRangeSelectNode,
) {
    private var trackedPointerId: PointerId? = null
    private var downPosition = Offset.Zero
    private var position = Offset.Zero
    private var longPressJob: Job? = null
    private val edge = EdgeAutoScroller { stepAutoScroll(it) }

    val tracking: Boolean
        get() = trackedPointerId != null

    fun stop() {
        longPressJob?.cancel()
        longPressJob = null
        edge.stop()
        trackedPointerId = null
    }

    fun handle(
        event: PointerEvent,
        pass: PointerEventPass,
    ) {
        val active = node.session
        if (tracking && active != null) {
            if (pass == PointerEventPass.Initial) handleActivePointer(event, active)
        } else if (pass == PointerEventPass.Main) {
            handleIdlePointer(event)
        }
    }

    private fun handleActivePointer(
        event: PointerEvent,
        active: LassoSession,
    ) {
        val tracked = event.changes.singleOrNull()
        val lost = tracked == null || tracked.id != trackedPointerId
        if (lost || tracked.isConsumed || !tracked.position.isFinite) {
            node.cancelSession()
            return
        }
        tracked.consume()
        if (!tracked.pressed) {
            node.commitSession()
        } else {
            position = tracked.position
            applyHit(active)
            updateEdge()
        }
    }

    private fun handleIdlePointer(event: PointerEvent) {
        val change = event.changes.singleOrNull()
        if (trackedPointerId == null) {
            val down = change != null && change.pressed && !change.previousPressed
            if (down && change.position.isFinite) {
                node.commitSession()
                trackedPointerId = change.id
                downPosition = change.position
                position = change.position
                longPressJob = GestureInteractions.scheduleLongPress(node, ::activateLasso)
            }
            return
        }
        val lost = change == null || change.id != trackedPointerId || !change.pressed
        val interrupted = lost || change.isConsumed || !change.position.isFinite
        if (interrupted || movedPastSlop(change.position)) {
            node.cancelSession()
        } else {
            position = change.position
        }
    }

    private fun movedPastSlop(next: Offset): Boolean =
        hypot(next.x - downPosition.x, next.y - downPosition.y) > node.currentValueOf(LocalViewConfiguration).touchSlop

    private fun activateLasso() {
        if (!node.isAttached || trackedPointerId == null) return
        val item = resolveLassoItemAt(node.target.state.layoutInfo, position.x, position.y)
        if (item == null) {
            node.cancelSession()
            return
        }
        val active = node.start(item.index, item.key, keyboard = false)
        node.refresh(active)
        updateEdge()
    }

    private fun applyHit(active: LassoSession) {
        val item = resolveLassoItemAt(node.target.state.layoutInfo, position.x, position.y)
        if (item == null) {
            node.cancelSession()
        } else {
            val keys = node.target.orderedKeys()
            node.preview(active, keys, keys.locate(item.index, item.key))
        }
    }

    private fun edgeSpeed(): Float {
        val vertical = node.target.state.layoutInfo.orientation == Orientation.Vertical
        return with(node.requireDensity()) {
            EdgeAutoScroller.speed(
                node.target.state,
                if (vertical) position.y else position.x,
                node.target.config.autoScrollZone
                    .toPx(),
                node.target.config.maxAutoScrollSpeed
                    .toPx(),
            )
        }
    }

    fun updateEdge() {
        if (node.session != null && trackedPointerId != null) edge.update(node.coroutineScope, edgeSpeed())
    }

    private fun stepAutoScroll(elapsed: Long): Float {
        val active = node.session ?: return 0f
        val consumed =
            EdgeAutoScroller.scroll(node.target.state, node.requireLayoutDirection(), edgeSpeed(), elapsed)
        if (consumed != 0f && node.session === active) applyHit(active)
        return consumed
    }
}
