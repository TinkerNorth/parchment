// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

private const val ACTION_MOVE_EARLIER = "Move earlier"
private const val ACTION_MOVE_LATER = "Move later"
private const val ACTION_SWIPE_START = "Swipe start"
private const val ACTION_SWIPE_END = "Swipe end"
private const val MAX_CUSTOM_ACTIONS = 4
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

internal data class ParchmentItemGestureElement(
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
}

internal class ParchmentItemGestureNode(
    private var itemKey: Long,
    private var itemIndex: Int,
    private var gestureState: ParchmentItemGestureState,
    private var config: ParchmentItemGestureConfig,
    private var callbacks: ParchmentItemGestureCallbacks,
) : DelegatingNode(),
    LayoutModifierNode,
    ParentDataModifierNode,
    SemanticsModifierNode,
    CompositionLocalConsumerModifierNode {
    private var gesturePointerNode: SuspendingPointerInputModifierNode? = null

    fun updateTarget(
        nextKey: Long,
        nextIndex: Int,
        nextGestureState: ParchmentItemGestureState,
        nextConfig: ParchmentItemGestureConfig,
        nextCallbacks: ParchmentItemGestureCallbacks,
    ) {
        val keyChanged = itemKey != nextKey
        val semanticsChanged =
            keyChanged || itemIndex != nextIndex || config != nextConfig || callbacks != nextCallbacks
        itemKey = nextKey
        itemIndex = nextIndex
        gestureState = nextGestureState
        config = nextConfig
        callbacks = nextCallbacks
        if (keyChanged) {
            gesturePointerNode?.resetPointerInputHandler()
        }
        syncPointerDelegates()
        if (semanticsChanged && isAttached) {
            invalidateSemantics()
        }
    }

    override fun onAttach() {
        syncPointerDelegates()
    }

    override fun onDetach() {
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

    private fun syncPointerDelegates() {
        val anyEnabled = config.dragEnabled || config.swipeStartEnabled || config.swipeEndEnabled
        if (anyEnabled) {
            if (gesturePointerNode == null) {
                gesturePointerNode = delegate(createGesturePointerNode())
            }
        } else {
            gesturePointerNode?.let { undelegate(it) }
            gesturePointerNode = null
        }
    }

    private fun createGesturePointerNode(): SuspendingPointerInputModifierNode =
        SuspendingPointerInputModifierNode {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val dragEnabled = config.dragEnabled
                val swipeEnabled = config.swipeStartEnabled || config.swipeEndEnabled
                if (!dragEnabled && !swipeEnabled) return@awaitEachGesture
                if (!dragEnabled) {
                    val initialDelta = awaitSwipeOnly(down, gestureState)
                    if (initialDelta != null) {
                        trackSwipe(down.id, initialDelta)
                    }
                } else {
                    when (val outcome = awaitPendingDragOrSwipe(down, swipeEnabled, gestureState)) {
                        PendingGestureOutcome.Drag -> trackDrag(down.id)
                        is PendingGestureOutcome.Swipe -> trackSwipe(down.id, outcome.initialDeltaX)
                        PendingGestureOutcome.Cancelled -> Unit
                    }
                }
            }
        }

    private suspend fun AwaitPointerEventScope.trackDrag(pointerId: PointerId) {
        val activeState = gestureState
        activeState.hapticHostView = currentValueOf(LocalView)
        val zonePx = with(requireDensity()) { config.autoScrollZone.toPx() }
        activeState.beginDrag(itemKey, zonePx, requireLayoutDirection(), callbacks.onMove)
        if (activeState.activeDragKey != itemKey) return
        try {
            val completed =
                drag(pointerId) { change ->
                    val amount = change.positionChange()
                    change.consume()
                    val liveState = gestureState
                    liveState.hapticHostView = currentValueOf(LocalView)
                    liveState.activeDragLayoutDirection = requireLayoutDirection()
                    val liveZonePx = with(requireDensity()) { config.autoScrollZone.toPx() }
                    liveState.advanceDrag2D(itemKey, amount.x, amount.y, liveZonePx, callbacks.onMove)
                }
            if (completed) {
                consumeCompletedUpChanges(currentEvent)
            }
        } finally {
            gestureState.endDrag(itemKey)
        }
    }

    private suspend fun AwaitPointerEventScope.trackSwipe(
        pointerId: PointerId,
        initialDeltaX: Float,
    ) {
        val activeState = gestureState
        activeState.hapticHostView = currentValueOf(LocalView)
        activeState.activeSwipeThresholdPx = with(requireDensity()) { config.swipeThreshold.toPx() }
        if (initialDeltaX != 0f) {
            activeState.updateSwipe(
                key = itemKey,
                deltaPx = initialDeltaX,
                allowStart = config.swipeStartEnabled,
                allowEnd = config.swipeEndEnabled,
                layoutDirection = requireLayoutDirection(),
            )
        }
        var completed = false
        try {
            completed =
                horizontalDrag(pointerId) { change ->
                    val dragAmount = change.positionChange().x
                    change.consume()
                    val liveState = gestureState
                    liveState.hapticHostView = currentValueOf(LocalView)
                    liveState.activeSwipeThresholdPx = with(requireDensity()) { config.swipeThreshold.toPx() }
                    liveState.updateSwipe(
                        key = itemKey,
                        deltaPx = dragAmount,
                        allowStart = config.swipeStartEnabled,
                        allowEnd = config.swipeEndEnabled,
                        layoutDirection = requireLayoutDirection(),
                    )
                }
        } finally {
            val liveState = gestureState
            liveState.hapticHostView = currentValueOf(LocalView)
            val thresholdPx =
                if (completed) {
                    with(requireDensity()) { config.swipeThreshold.toPx() }
                } else {
                    Float.MAX_VALUE
                }
            liveState.finishSwipe(itemKey, itemIndex, thresholdPx, callbacks, requireLayoutDirection())
        }
    }
}

private sealed interface PendingGestureOutcome {
    data object Drag : PendingGestureOutcome

    data class Swipe(
        val initialDeltaX: Float,
    ) : PendingGestureOutcome

    data object Cancelled : PendingGestureOutcome
}

private suspend fun AwaitPointerEventScope.awaitPendingDragOrSwipe(
    down: PointerInputChange,
    swipeEnabled: Boolean,
    gestureState: ParchmentItemGestureState,
): PendingGestureOutcome {
    if (down.isConsumed || currentEvent.changes.size > 1) {
        return PendingGestureOutcome.Cancelled
    }
    val touchSlop = viewConfiguration.touchSlop
    val resolved =
        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            awaitPendingMotionLoop(down.id, swipeEnabled, touchSlop, gestureState)
        }
    return resolved ?: PendingGestureOutcome.Drag
}

private suspend fun AwaitPointerEventScope.awaitSwipeOnly(
    down: PointerInputChange,
    gestureState: ParchmentItemGestureState,
): Float? {
    if (gestureState.activeDragKey != null) return null
    var initialDeltaX = 0f
    val dragStart =
        awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
            if (gestureState.activeDragKey == null) {
                change.consume()
                initialDeltaX = overSlop
            }
        }
    return if (dragStart != null && gestureState.activeDragKey == null) initialDeltaX else null
}

private fun consumeCompletedUpChanges(event: PointerEvent) {
    event.changes.forEach { change ->
        if (change.changedToUp()) change.consume()
    }
}

private suspend fun AwaitPointerEventScope.awaitPendingMotionLoop(
    pointerId: PointerId,
    swipeEnabled: Boolean,
    touchSlop: Float,
    gestureState: ParchmentItemGestureState,
): PendingGestureOutcome {
    var totalDx = 0f
    var totalDy = 0f
    var outcome: PendingGestureOutcome? = null
    while (outcome == null) {
        val event = awaitPointerEvent(PointerEventPass.Main)
        val change = event.changes.firstOrNull { it.id == pointerId }
        val interrupted = change == null || !change.pressed || change.isConsumed || event.changes.size > 1
        if (interrupted) {
            outcome = PendingGestureOutcome.Cancelled
        } else {
            val delta = change.position - change.previousPosition
            totalDx += delta.x
            totalDy += delta.y
            val canSwipe = swipeEnabled && gestureState.activeDragKey == null
            outcome = classifyPendingSlop(change, Offset(totalDx, totalDy), canSwipe, touchSlop)
            if (outcome == null && isConsumedOnFinalPass(pointerId)) {
                outcome = PendingGestureOutcome.Cancelled
            }
        }
    }
    return outcome
}

private suspend fun AwaitPointerEventScope.isConsumedOnFinalPass(pointerId: PointerId): Boolean {
    val finalChange = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == pointerId }
    return finalChange == null || finalChange.isConsumed
}

private fun classifyPendingSlop(
    change: PointerInputChange,
    total: Offset,
    canSwipe: Boolean,
    touchSlop: Float,
): PendingGestureOutcome? {
    val absX = abs(total.x)
    val absY = abs(total.y)
    return when {
        canSwipe && absX > touchSlop && absX > absY -> {
            change.consume()
            PendingGestureOutcome.Swipe(total.x - sign(total.x) * touchSlop)
        }
        hypot(total.x, total.y) > touchSlop -> PendingGestureOutcome.Cancelled
        else -> null
    }
}
