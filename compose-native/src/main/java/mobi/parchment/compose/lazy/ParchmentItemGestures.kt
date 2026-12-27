// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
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
    private var dragPointerNode: SuspendingPointerInputModifierNode? = null
    private var swipePointerNode: SuspendingPointerInputModifierNode? = null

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
            dragPointerNode?.resetPointerInputHandler()
            swipePointerNode?.resetPointerInputHandler()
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
        if (config.dragEnabled) {
            if (dragPointerNode == null) {
                dragPointerNode = delegate(createDragPointerNode())
            }
        } else {
            dragPointerNode?.let { undelegate(it) }
            dragPointerNode = null
        }
        val swipeActive = config.swipeStartEnabled || config.swipeEndEnabled
        if (swipeActive) {
            if (swipePointerNode == null) {
                swipePointerNode = delegate(createSwipePointerNode())
            }
        } else {
            swipePointerNode?.let { undelegate(it) }
            swipePointerNode = null
        }
    }

    private fun createDragPointerNode(): SuspendingPointerInputModifierNode =
        SuspendingPointerInputModifierNode {
            detectDragGesturesAfterLongPress(
                onDragStart = {
                    val activeState = gestureState
                    activeState.hapticHostView = currentValueOf(LocalView)
                    val zonePx = with(requireDensity()) { config.autoScrollZone.toPx() }
                    activeState.beginDrag(itemKey, zonePx, requireLayoutDirection(), callbacks.onMove)
                },
                onDragEnd = { gestureState.endDrag(itemKey) },
                onDragCancel = { gestureState.endDrag(itemKey) },
                onDrag = { change, amount ->
                    change.consume()
                    val activeState = gestureState
                    activeState.hapticHostView = currentValueOf(LocalView)
                    activeState.activeDragLayoutDirection = requireLayoutDirection()
                    val zonePx = with(requireDensity()) { config.autoScrollZone.toPx() }
                    activeState.advanceDrag2D(itemKey, amount.x, amount.y, zonePx, callbacks.onMove)
                },
            )
        }

    private fun createSwipePointerNode(): SuspendingPointerInputModifierNode =
        SuspendingPointerInputModifierNode {
            detectHorizontalDragGestures(
                onDragStart = {
                    val activeState = gestureState
                    activeState.hapticHostView = currentValueOf(LocalView)
                    activeState.activeSwipeThresholdPx = with(requireDensity()) { config.swipeThreshold.toPx() }
                },
                onDragEnd = {
                    val activeState = gestureState
                    activeState.hapticHostView = currentValueOf(LocalView)
                    val thresholdPx = with(requireDensity()) { config.swipeThreshold.toPx() }
                    activeState.finishSwipe(itemKey, itemIndex, thresholdPx, callbacks, requireLayoutDirection())
                },
                onDragCancel = {
                    gestureState.finishSwipe(itemKey, itemIndex, Float.MAX_VALUE, callbacks, requireLayoutDirection())
                },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    val activeState = gestureState
                    activeState.hapticHostView = currentValueOf(LocalView)
                    activeState.activeSwipeThresholdPx = with(requireDensity()) { config.swipeThreshold.toPx() }
                    activeState.updateSwipe(
                        key = itemKey,
                        deltaPx = dragAmount,
                        allowStart = config.swipeStartEnabled,
                        allowEnd = config.swipeEndEnabled,
                        layoutDirection = requireLayoutDirection(),
                    )
                },
            )
        }
}
