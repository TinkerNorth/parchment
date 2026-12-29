// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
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
    val actions = ArrayList<CustomAccessibilityAction>(MAX_CUSTOM_ACTIONS)
    val onMove = callbacks.onMove
    if (config.dragEnabled && onMove != null) {
        val stateCount = gestureState.state.totalItemsCount
        val totalCount = if (stateCount > 0) stateCount else gestureState.state.currentItemCount()
        if (index > 0) {
            actions.add(
                CustomAccessibilityAction(ACTION_MOVE_EARLIER) {
                    onMove(index, index - 1)
                    true
                },
            )
        }
        if (index + 1 < totalCount) {
            actions.add(
                CustomAccessibilityAction(ACTION_MOVE_LATER) {
                    onMove(index, index + 1)
                    true
                },
            )
        }
    }
    val onSwipeStart = callbacks.onSwipeStart
    if (config.swipeStartEnabled && onSwipeStart != null) {
        actions.add(
            CustomAccessibilityAction(ACTION_SWIPE_START) {
                onSwipeStart(index, key)
                true
            },
        )
    }
    val onSwipeEnd = callbacks.onSwipeEnd
    if (config.swipeEndEnabled && onSwipeEnd != null) {
        actions.add(
            CustomAccessibilityAction(ACTION_SWIPE_END) {
                onSwipeEnd(index, key)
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
    private var itemKey: Long,
    private var itemIndex: Int,
    private var gestureState: ParchmentItemGestureState,
    private var config: ParchmentItemGestureConfig,
    private var callbacks: ParchmentItemGestureCallbacks,
) : Modifier.Node(),
    LayoutModifierNode,
    ParentDataModifierNode,
    PointerInputModifierNode,
    SemanticsModifierNode,
    CompositionLocalConsumerModifierNode {
    private var gestureMode: Int = MODE_IDLE
    private var trackedPointerId: PointerId? = null
    private var totalDx: Float = 0f
    private var totalDy: Float = 0f
    private var longPressJob: Job? = null

    fun updateTarget(
        nextKey: Long,
        nextIndex: Int,
        nextGestureState: ParchmentItemGestureState,
        nextConfig: ParchmentItemGestureConfig,
        nextCallbacks: ParchmentItemGestureCallbacks,
    ) {
        val keyChanged = itemKey != nextKey
        if (keyChanged || gestureState !== nextGestureState || isGestureModeDisabled(gestureMode, nextConfig)) {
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
        val actions = buildGestureAccessibilityActions(itemKey, itemIndex, gestureState, config, callbacks)
        if (actions.isNotEmpty()) {
            customActions = actions
        }
    }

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
                handleActiveEvent(pointerEvent)
            }
        } else if (pass == PointerEventPass.Final && gestureMode == MODE_PENDING) {
            val tracked = findTrackedChange(pointerEvent, trackedPointerId)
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
                        activateLongPressDrag()
                    }
            }
            return
        }
        val tracked = findTrackedChange(pointerEvent, trackedPointerId)
        if (tracked == null || isPendingInterrupted(pointerEvent, tracked)) {
            onCancelPointerInput()
        } else {
            val delta = tracked.position - tracked.previousPosition
            totalDx += delta.x
            totalDy += delta.y
            val touchSlop = currentValueOf(LocalViewConfiguration).touchSlop
            val swipeAllowed =
                (config.swipeStartEnabled || config.swipeEndEnabled) && gestureState.activeDragKey == null
            if (swipeAllowed && isHorizontalSlopExceeded(totalDx, totalDy, touchSlop)) {
                longPressJob?.cancel()
                longPressJob = null
                tracked.consume()
                gestureMode = MODE_SWIPE
                gestureState.hapticHostView = currentValueOf(LocalView)
                gestureState.activeSwipeThresholdPx = with(requireDensity()) { config.swipeThreshold.toPx() }
                applySwipeStep(
                    gestureState = gestureState,
                    itemKey = itemKey,
                    deltaPx = totalDx - sign(totalDx) * touchSlop,
                    config = config,
                    layoutDirection = requireLayoutDirection(),
                )
            } else if (hypot(totalDx, totalDy) > touchSlop) {
                onCancelPointerInput()
            }
        }
    }

    private fun handleActiveEvent(pointerEvent: PointerEvent) {
        val tracked = findTrackedChange(pointerEvent, trackedPointerId)
        val activeState = gestureState
        if (gestureMode == MODE_DRAG) {
            if (tracked == null || !tracked.pressed || tracked.isConsumed) {
                if (tracked != null && !tracked.pressed && !tracked.isConsumed) tracked.consume()
                onCancelPointerInput()
            } else {
                val amount = tracked.position - tracked.previousPosition
                tracked.consume()
                activeState.hapticHostView = currentValueOf(LocalView)
                activeState.activeDragLayoutDirection = requireLayoutDirection()
                val zonePx = with(requireDensity()) { config.autoScrollZone.toPx() }
                activeState.advanceDrag2D(itemKey, amount.x, amount.y, zonePx, callbacks.onMove)
            }
            return
        }
        if (tracked == null || tracked.isConsumed) {
            onCancelPointerInput()
        } else if (!tracked.pressed) {
            tracked.consume()
            activeState.hapticHostView = currentValueOf(LocalView)
            val thresholdPx = with(requireDensity()) { config.swipeThreshold.toPx() }
            activeState.finishSwipe(itemKey, itemIndex, thresholdPx, callbacks, requireLayoutDirection())
            gestureMode = MODE_IDLE
            trackedPointerId = null
        } else {
            val dragAmount = tracked.position.x - tracked.previousPosition.x
            tracked.consume()
            activeState.hapticHostView = currentValueOf(LocalView)
            activeState.activeSwipeThresholdPx = with(requireDensity()) { config.swipeThreshold.toPx() }
            applySwipeStep(
                gestureState = activeState,
                itemKey = itemKey,
                deltaPx = dragAmount,
                config = config,
                layoutDirection = requireLayoutDirection(),
            )
        }
    }

    private fun activateLongPressDrag() {
        val ready = isAttached && gestureMode == MODE_PENDING && config.dragEnabled
        if (!ready || trackedPointerId == null) return
        val activeState = gestureState
        activeState.hapticHostView = currentValueOf(LocalView)
        val zonePx = with(requireDensity()) { config.autoScrollZone.toPx() }
        activeState.beginDrag(itemKey, zonePx, requireLayoutDirection(), callbacks.onMove)
        if (activeState.activeDragKey == itemKey) {
            gestureMode = MODE_DRAG
        } else {
            onCancelPointerInput()
        }
    }
}

private fun isGestureModeDisabled(
    mode: Int,
    config: ParchmentItemGestureConfig,
): Boolean {
    val swipeEnabled = config.swipeStartEnabled || config.swipeEndEnabled
    return when (mode) {
        MODE_DRAG -> !config.dragEnabled
        MODE_SWIPE -> !swipeEnabled
        else -> !config.dragEnabled && !swipeEnabled
    }
}

private fun isPendingInterrupted(
    pointerEvent: PointerEvent,
    tracked: PointerInputChange,
): Boolean = !tracked.pressed || tracked.isConsumed || pointerEvent.changes.size > 1

private fun findTrackedChange(
    pointerEvent: PointerEvent,
    pointerId: PointerId?,
): PointerInputChange? = pointerEvent.changes.firstOrNull { it.id == pointerId }

private fun isHorizontalSlopExceeded(
    totalDx: Float,
    totalDy: Float,
    touchSlop: Float,
): Boolean {
    val absX = abs(totalDx)
    return absX > touchSlop && absX > abs(totalDy)
}

private fun applySwipeStep(
    gestureState: ParchmentItemGestureState,
    itemKey: Long,
    deltaPx: Float,
    config: ParchmentItemGestureConfig,
    layoutDirection: LayoutDirection,
) {
    if (deltaPx != 0f) {
        gestureState.updateSwipe(
            key = itemKey,
            deltaPx = deltaPx,
            allowStart = config.swipeStartEnabled,
            allowEnd = config.swipeEndEnabled,
            layoutDirection = layoutDirection,
        )
    }
}
