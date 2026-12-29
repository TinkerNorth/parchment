// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.content.res.Resources
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.internal.core.ParchmentA11y
import mobi.parchment.compose.lazy.internal.interactions.GestureInteractions
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

private const val HASH_MULTIPLIER = 31
private const val ACTION_MOVE_EARLIER = "Move earlier"
private const val ACTION_MOVE_LATER = "Move later"
private const val ACTION_SWIPE_START = "Swipe start"
private const val ACTION_SWIPE_END = "Swipe end"
private const val MAX_CUSTOM_ACTIONS = 4
private const val MODE_IDLE = 0
private const val MODE_PENDING = 1
private const val MODE_DRAG = 2
private const val MODE_SWIPE = 3
internal const val DRAG_LIFT_Z_INDEX: Float = 100f
internal const val DRAG_LIFT_SCALE: Float = 1.03f
internal const val DRAG_LIFT_ELEVATION_DP: Int = 8

/**
 * Attaches opt-in drag-to-reorder, RTL-aware horizontal swipe actions, automatic drag lift
 * elevation and z-order boosting, graphicsLayer translation, and TalkBack custom accessibility
 * actions to an item inside a native Parchment lazy layout.
 *
 * Pointer input sessions are keyed strictly on stable [key] (never [index]) so live insertions or
 * removals above an item never cancel an active drag or swipe.
 *
 * @param key Stable 64-bit key of the item.
 * @param index Current zero-based index of the item within the layout.
 * @param gestureState Hoisted [ParchmentItemGestureState] tracking active drag and swipe state.
 * @param config Immutable [ParchmentItemGestureConfig] enabling drag/swipe and thresholds.
 * @param callbacks Action callbacks invoked on reorder swaps and committed swipes.
 * @return A [Modifier] attaching the item gesture node.
 */
public fun Modifier.parchmentItemGestures(
    key: Long,
    index: Int,
    gestureState: ParchmentItemGestureState,
    config: ParchmentItemGestureConfig = ParchmentItemGestureConfig.None,
    callbacks: ParchmentItemGestureCallbacks = ParchmentItemGestureCallbacks.None,
): Modifier = this.then(ParchmentItemGestureElement(key, index, gestureState, config, callbacks))

internal fun GraphicsLayerScope.applyItemGestureLayerTransform(
    key: Long,
    gestureState: ParchmentItemGestureState,
) {
    val isDragging = gestureState.activeDragKey == key
    val isSwiping = gestureState.activeSwipeKey == key
    val reduced = gestureState.reducedMotion
    val dragX = if (isDragging && !reduced) gestureState.dragOffsetX else 0f
    val dragY = if (isDragging && !reduced) gestureState.dragOffsetY else 0f
    val swipeShift = if (isSwiping && !reduced) gestureState.swipeOffsetPx else 0f
    translationX = if (isDragging) dragX else swipeShift
    translationY = dragY
    val liftScale = if (isDragging && !reduced) DRAG_LIFT_SCALE else 1f
    scaleX = liftScale
    scaleY = liftScale
    shadowElevation = if (isDragging && !reduced) DRAG_LIFT_ELEVATION_DP.dp.toPx() else 0f
}

internal fun buildGestureAccessibilityActions(
    key: Long,
    index: Int,
    gestureState: ParchmentItemGestureState,
    config: ParchmentItemGestureConfig,
    callbacks: ParchmentItemGestureCallbacks,
): List<CustomAccessibilityAction> {
    val node = ParchmentItemGestureNode(key, index, gestureState, config, callbacks)
    return node.buildAccessibilityActions(null)
}

private fun ParchmentItemGestureNode.buildAccessibilityActions(resources: Resources?): List<CustomAccessibilityAction> {
    val actions = ArrayList<CustomAccessibilityAction>(MAX_CUSTOM_ACTIONS)
    val onMove = callbacks.onMove
    if (config.dragEnabled && onMove != null) {
        val stateCount = gestureState.state.totalItemsCount
        val totalCount = if (stateCount > 0) stateCount else gestureState.state.currentItemCount()
        if (itemIndex > 0) {
            val label = ParchmentA11y.string(resources, R.string.parchment_compose_move_earlier, ACTION_MOVE_EARLIER)
            actions.add(
                CustomAccessibilityAction(label) {
                    onMove(itemIndex, itemIndex - 1)
                    true
                },
            )
        }
        if (itemIndex + 1 < totalCount) {
            val label = ParchmentA11y.string(resources, R.string.parchment_compose_move_later, ACTION_MOVE_LATER)
            actions.add(
                CustomAccessibilityAction(label) {
                    onMove(itemIndex, itemIndex + 1)
                    true
                },
            )
        }
    }
    val onSwipeStart = callbacks.onSwipeStart
    if (config.swipeStartEnabled && onSwipeStart != null) {
        val label = ParchmentA11y.string(resources, R.string.parchment_compose_swipe_start, ACTION_SWIPE_START)
        actions.add(
            CustomAccessibilityAction(label) {
                onSwipeStart(itemIndex, itemKey)
                true
            },
        )
    }
    val onSwipeEnd = callbacks.onSwipeEnd
    if (config.swipeEndEnabled && onSwipeEnd != null) {
        val label = ParchmentA11y.string(resources, R.string.parchment_compose_swipe_end, ACTION_SWIPE_END)
        actions.add(
            CustomAccessibilityAction(label) {
                onSwipeEnd(itemIndex, itemKey)
                true
            },
        )
    }
    return actions
}

internal class ParchmentItemGestureElement(
    val key: Long,
    val index: Int,
    val gestureState: ParchmentItemGestureState,
    val config: ParchmentItemGestureConfig,
    val callbacks: ParchmentItemGestureCallbacks,
) : ModifierNodeElement<ParchmentItemGestureNode>() {
    override fun create(): ParchmentItemGestureNode =
        ParchmentItemGestureNode(
            itemKey = key,
            itemIndex = index,
            gestureState = gestureState,
            config = config,
            callbacks = callbacks,
        )

    override fun update(node: ParchmentItemGestureNode) {
        node.updateTarget(key, index, gestureState, config, callbacks)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentItemGestures"
        properties["key"] = key
        properties["index"] = index
        properties["dragEnabled"] = config.dragEnabled
        properties["swipeStartEnabled"] = config.swipeStartEnabled
        properties["swipeEndEnabled"] = config.swipeEndEnabled
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentItemGestureElement) return false
        val identityMatch = key == other.key && index == other.index && gestureState == other.gestureState
        return identityMatch && config == other.config && callbacks == other.callbacks
    }

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = HASH_MULTIPLIER * result + index
        result = HASH_MULTIPLIER * result + gestureState.hashCode()
        result = HASH_MULTIPLIER * result + config.hashCode()
        return HASH_MULTIPLIER * result + callbacks.hashCode()
    }
}

internal class ParchmentItemGestureNode(
    @JvmField var itemKey: Long,
    @JvmField var itemIndex: Int,
    @JvmField var gestureState: ParchmentItemGestureState,
    @JvmField var config: ParchmentItemGestureConfig,
    @JvmField var callbacks: ParchmentItemGestureCallbacks,
) : Modifier.Node(),
    LayoutModifierNode,
    ParentDataModifierNode,
    PointerInputModifierNode,
    KeyInputModifierNode,
    SemanticsModifierNode,
    CompositionLocalConsumerModifierNode {
    @JvmField var gestureMode: Int = MODE_IDLE
    var trackedPointerId: PointerId? = null

    @JvmField var totalDx: Float = 0f

    @JvmField var totalDy: Float = 0f

    @JvmField var longPressJob: Job? = null

    fun updateTarget(
        nextKey: Long,
        nextIndex: Int,
        nextGestureState: ParchmentItemGestureState,
        nextConfig: ParchmentItemGestureConfig,
        nextCallbacks: ParchmentItemGestureCallbacks,
    ) {
        val keyChanged = itemKey != nextKey
        val swipeEnabled = nextConfig.swipeStartEnabled || nextConfig.swipeEndEnabled
        val modeDisabled =
            when (gestureMode) {
                MODE_DRAG -> !nextConfig.dragEnabled
                MODE_SWIPE -> !swipeEnabled
                else -> !nextConfig.dragEnabled && !swipeEnabled
            }
        if (keyChanged || gestureState !== nextGestureState || modeDisabled) {
            onCancelPointerInput()
        }
        val semanticsChanged =
            keyChanged || itemIndex != nextIndex || config != nextConfig || callbacks != nextCallbacks
        itemKey = nextKey
        itemIndex = nextIndex
        gestureState = nextGestureState
        config = nextConfig
        callbacks = nextCallbacks
        if (semanticsChanged && isAttached) {
            invalidateSemantics()
        }
    }

    override fun onDetach() {
        onCancelPointerInput()
        if (gestureState.activeDragKey == itemKey) {
            gestureState.endDrag(itemKey)
        }
        if (gestureState.activeSwipeKey == itemKey) {
            gestureState.finishSwipe(itemKey, itemIndex, Float.MAX_VALUE, callbacks)
        }
    }

    override fun Density.modifyParentData(parentData: Any?): Any {
        val previousProvider = extractZIndexProvider(parentData)
        val provider =
            ParchmentZIndexProvider {
                val baseZ = previousProvider?.resolveZIndex() ?: 0f
                val dragBoost = if (gestureState.activeDragKey == itemKey) DRAG_LIFT_Z_INDEX else 0f
                baseZ + dragBoost
            }
        return chainZIndexParentData(parentData, provider)
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                applyItemGestureLayerTransform(itemKey, gestureState)
            }
        }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        val resources = if (isAttached) currentValueOf(LocalContext).resources else null
        val actions = buildAccessibilityActions(resources)
        if (actions.isNotEmpty()) {
            customActions = actions
        }
    }

    override fun onPreKeyEvent(event: KeyEvent): Boolean = false

    override fun onKeyEvent(event: KeyEvent): Boolean =
        GestureInteractions.handleItemGestureKeyEvent(
            node = this,
            event = event,
            layoutDirection = if (isAttached) requireLayoutDirection() else LayoutDirection.Ltr,
            hostView = if (isAttached) currentValueOf(LocalView) else null,
        )

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        val anyEnabled = config.dragEnabled || config.swipeStartEnabled || config.swipeEndEnabled
        if (!anyEnabled) return
        if (pass == PointerEventPass.Main) {
            if (gestureMode <= MODE_PENDING) {
                handleIdleOrPendingEvent(pointerEvent)
            } else {
                handleActiveGesturePointerEvent(this, pointerEvent)
            }
        } else if (pass == PointerEventPass.Final && gestureMode == MODE_PENDING) {
            val tracked = pointerEvent.changes.firstOrNull { it.id == trackedPointerId }
            if (tracked == null || (tracked.previousPressed && tracked.isConsumed)) {
                onCancelPointerInput()
            }
        }
    }

    override fun onCancelPointerInput() {
        longPressJob?.cancel()
        longPressJob = null
        val previousMode = gestureMode
        gestureMode = MODE_IDLE
        trackedPointerId = null
        totalDx = 0f
        totalDy = 0f
        if (previousMode == MODE_DRAG) {
            gestureState.endDrag(itemKey)
        } else if (previousMode == MODE_SWIPE) {
            val direction = if (isAttached) requireLayoutDirection() else LayoutDirection.Ltr
            gestureState.finishSwipe(itemKey, itemIndex, Float.MAX_VALUE, callbacks, direction)
        }
    }

    private fun handleIdleOrPendingEvent(pointerEvent: PointerEvent) {
        if (gestureMode == MODE_IDLE) {
            val changes = pointerEvent.changes
            val down = if (changes.size == 1) changes[0].takeIf { it.pressed && !it.previousPressed } else null
            if (down == null) return
            trackedPointerId = down.id
            totalDx = 0f
            totalDy = 0f
            gestureMode = MODE_PENDING
            if (config.dragEnabled) {
                val timeoutMs = currentValueOf(LocalViewConfiguration).longPressTimeoutMillis
                longPressJob?.cancel()
                longPressJob =
                    coroutineScope.launch {
                        delay(timeoutMs)
                        activatePendingLongPressDrag(this@ParchmentItemGestureNode)
                    }
            }
            return
        }
        handlePendingPointerMove(this, pointerEvent)
    }
}

private fun activatePendingLongPressDrag(node: ParchmentItemGestureNode) {
    val active = node.isAttached && node.gestureMode == MODE_PENDING && node.config.dragEnabled
    if (!active || node.trackedPointerId == null) return
    node.gestureState.hapticHostView = node.currentValueOf(LocalView)
    val zonePx = with(node.requireDensity()) { node.config.autoScrollZone.toPx() }
    node.gestureState.beginDrag(node.itemKey, zonePx, node.requireLayoutDirection(), node.callbacks.onMove)
    if (node.gestureState.activeDragKey == node.itemKey) {
        node.gestureMode = MODE_DRAG
    } else {
        node.onCancelPointerInput()
    }
}

private fun handlePendingPointerMove(
    node: ParchmentItemGestureNode,
    pointerEvent: PointerEvent,
) {
    val tracked = pointerEvent.changes.firstOrNull { it.id == node.trackedPointerId }
    val invalidPointer = tracked == null || !tracked.pressed || tracked.isConsumed
    if (invalidPointer || pointerEvent.changes.size > 1) {
        node.onCancelPointerInput()
        return
    }
    val delta = tracked.position - tracked.previousPosition
    node.totalDx += delta.x
    node.totalDy += delta.y
    val touchSlop = node.currentValueOf(LocalViewConfiguration).touchSlop
    val swipeEnabled = node.config.swipeStartEnabled || node.config.swipeEndEnabled
    val swipeAllowed = swipeEnabled && node.gestureState.activeDragKey == null
    val absX = abs(node.totalDx)
    if (swipeAllowed && absX > touchSlop && absX > abs(node.totalDy)) {
        beginHorizontalSwipe(node, tracked, touchSlop)
    } else if (hypot(node.totalDx, node.totalDy) > touchSlop) {
        node.onCancelPointerInput()
    }
}

private fun beginHorizontalSwipe(
    node: ParchmentItemGestureNode,
    tracked: PointerInputChange,
    touchSlop: Float,
) {
    node.longPressJob?.cancel()
    node.longPressJob = null
    tracked.consume()
    node.gestureMode = MODE_SWIPE
    node.gestureState.hapticHostView = node.currentValueOf(LocalView)
    node.gestureState.activeSwipeThresholdPx = with(node.requireDensity()) { node.config.swipeThreshold.toPx() }
    val swipeDelta = node.totalDx - sign(node.totalDx) * touchSlop
    if (swipeDelta != 0f) {
        node.gestureState.updateSwipe(
            key = node.itemKey,
            deltaPx = swipeDelta,
            allowStart = node.config.swipeStartEnabled,
            allowEnd = node.config.swipeEndEnabled,
            layoutDirection = node.requireLayoutDirection(),
        )
    }
}

private fun handleActiveGesturePointerEvent(
    node: ParchmentItemGestureNode,
    pointerEvent: PointerEvent,
) {
    val tracked = pointerEvent.changes.firstOrNull { it.id == node.trackedPointerId }
    if (node.gestureMode == MODE_DRAG) {
        handleActiveDragPointer(node, tracked)
    } else {
        handleActiveSwipePointer(node, tracked)
    }
}

private fun handleActiveDragPointer(
    node: ParchmentItemGestureNode,
    tracked: PointerInputChange?,
) {
    if (tracked == null || !tracked.pressed || tracked.isConsumed) {
        if (tracked != null && !tracked.pressed && !tracked.isConsumed) tracked.consume()
        node.onCancelPointerInput()
        return
    }
    val amount = tracked.position - tracked.previousPosition
    tracked.consume()
    val activeState = node.gestureState
    activeState.hapticHostView = node.currentValueOf(LocalView)
    activeState.activeDragLayoutDirection = node.requireLayoutDirection()
    val zonePx = with(node.requireDensity()) { node.config.autoScrollZone.toPx() }
    activeState.advanceDrag2D(node.itemKey, amount.x, amount.y, zonePx, node.callbacks.onMove)
}

private fun handleActiveSwipePointer(
    node: ParchmentItemGestureNode,
    tracked: PointerInputChange?,
) {
    val activeState = node.gestureState
    if (tracked == null || tracked.isConsumed) {
        node.onCancelPointerInput()
    } else if (!tracked.pressed) {
        tracked.consume()
        activeState.hapticHostView = node.currentValueOf(LocalView)
        val thresholdPx = with(node.requireDensity()) { node.config.swipeThreshold.toPx() }
        activeState.finishSwipe(
            key = node.itemKey,
            index = node.itemIndex,
            thresholdPx = thresholdPx,
            callbacks = node.callbacks,
            layoutDirection = node.requireLayoutDirection(),
        )
        node.gestureMode = MODE_IDLE
        node.trackedPointerId = null
    } else {
        val dragAmount = tracked.position.x - tracked.previousPosition.x
        tracked.consume()
        activeState.hapticHostView = node.currentValueOf(LocalView)
        activeState.activeSwipeThresholdPx = with(node.requireDensity()) { node.config.swipeThreshold.toPx() }
        if (dragAmount != 0f) {
            activeState.updateSwipe(
                key = node.itemKey,
                deltaPx = dragAmount,
                allowStart = node.config.swipeStartEnabled,
                allowEnd = node.config.swipeEndEnabled,
                layoutDirection = node.requireLayoutDirection(),
            )
        }
    }
}
