// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot

internal class RegisteredDropZone(
    val collectionId: Any,
    var boundsInRoot: Rect,
    var state: ParchmentState,
    var onTransfer: ((payload: ParchmentDragPayload, targetIndex: Int) -> Unit)?,
)

internal data class DragHostOriginElement(
    val dragState: ParchmentCrossCollectionDragState,
) : ModifierNodeElement<DragHostOriginNode>() {
    override fun create(): DragHostOriginNode = DragHostOriginNode(dragState)

    override fun update(node: DragHostOriginNode) {
        node.dragState = dragState
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentDragHostOrigin"
    }
}

internal class DragHostOriginNode(
    var dragState: ParchmentCrossCollectionDragState,
) : Modifier.Node(),
    GlobalPositionAwareModifierNode {
    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (coordinates.isAttached) {
            dragState.hostOriginInRoot = coordinates.positionInRoot()
        }
    }
}

internal data class ParchmentDragSourceElement(
    val dragState: ParchmentCrossCollectionDragState,
    val collectionId: Any,
    val itemKey: Long,
    val index: Int,
    val enabled: Boolean,
) : ModifierNodeElement<ParchmentDragSourceNode>() {
    override fun create(): ParchmentDragSourceNode =
        ParchmentDragSourceNode(
            dragState = dragState,
            collectionId = collectionId,
            itemKey = itemKey,
            index = index,
            enabled = enabled,
        )

    override fun update(node: ParchmentDragSourceNode) {
        node.updateTarget(dragState, collectionId, itemKey, index, enabled)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentDragSource"
        properties["collectionId"] = collectionId
        properties["itemKey"] = itemKey
        properties["index"] = index
        properties["enabled"] = enabled
    }
}

internal class ParchmentDragSourceNode(
    private var dragState: ParchmentCrossCollectionDragState,
    private var collectionId: Any,
    private var itemKey: Long,
    private var index: Int,
    private var enabled: Boolean,
) : Modifier.Node(),
    PointerInputModifierNode,
    GlobalPositionAwareModifierNode,
    CompositionLocalConsumerModifierNode {
    private var layoutCoordinates: LayoutCoordinates? = null
    private var trackedPointerId: PointerId? = null
    private var downLocalPosition: Offset = Offset.Zero
    private var lastLocalPosition: Offset = Offset.Zero
    private var dragActive: Boolean = false
    private var longPressJob: Job? = null

    fun updateTarget(
        nextDragState: ParchmentCrossCollectionDragState,
        nextCollectionId: Any,
        nextItemKey: Long,
        nextIndex: Int,
        nextEnabled: Boolean,
    ) {
        val identityChanged =
            dragState !== nextDragState || collectionId != nextCollectionId || itemKey != nextItemKey
        if (identityChanged || !nextEnabled) {
            cancelActivePointerDrag()
        }
        dragState = nextDragState
        collectionId = nextCollectionId
        itemKey = nextItemKey
        index = nextIndex
        enabled = nextEnabled
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        layoutCoordinates = coordinates
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (pass != PointerEventPass.Main || !enabled) return
        if (dragActive) {
            handleActiveDragEvent(pointerEvent)
        } else {
            handleIdleDragEvent(pointerEvent)
        }
    }

    override fun onCancelPointerInput() {
        cancelActivePointerDrag()
    }

    override fun onDetach() {
        cancelActivePointerDrag()
        layoutCoordinates = null
    }

    private fun handleIdleDragEvent(pointerEvent: PointerEvent) {
        val changes = pointerEvent.changes
        val activeId = trackedPointerId
        if (activeId == null) {
            val down = changes.firstOrNull { it.pressed && !it.previousPressed && !it.isConsumed }
            if (down != null && changes.size == 1 && !dragState.isDragging) {
                trackedPointerId = down.id
                downLocalPosition = down.position
                lastLocalPosition = down.position
                val timeoutMs = currentValueOf(LocalViewConfiguration).longPressTimeoutMillis
                longPressJob?.cancel()
                longPressJob =
                    coroutineScope.launch {
                        delay(timeoutMs)
                        startTransfer()
                    }
            }
            return
        }
        val tracked = changes.firstOrNull { it.id == activeId }
        val touchSlop = currentValueOf(LocalViewConfiguration).touchSlop
        val movedPastSlop =
            tracked != null &&
                hypot(tracked.position.x - downLocalPosition.x, tracked.position.y - downLocalPosition.y) > touchSlop
        val pointerInterrupted = tracked == null || !tracked.pressed || tracked.isConsumed
        if (pointerInterrupted || changes.size > 1 || movedPastSlop) {
            cancelActivePointerDrag()
        } else {
            lastLocalPosition = tracked.position
        }
    }

    private fun handleActiveDragEvent(pointerEvent: PointerEvent) {
        val activeId = trackedPointerId
        val tracked = pointerEvent.changes.firstOrNull { it.id == activeId }
        if (tracked == null || !tracked.pressed) {
            tracked?.consume()
            dragActive = false
            trackedPointerId = null
            longPressJob?.cancel()
            longPressJob = null
            val committed = dragState.commitActiveDropZone()
            check(committed || !dragState.isDragging)
        } else {
            tracked.consume()
            lastLocalPosition = tracked.position
            dragState.updatePointerPosition(resolvePositionInRoot(tracked.position))
        }
    }

    private fun startTransfer() {
        val ready = isAttached && enabled && trackedPointerId != null
        if (!ready || dragState.isDragging) return
        dragActive = true
        dragState.beginTransfer(collectionId, itemKey, index)
        dragState.updatePointerPosition(resolvePositionInRoot(lastLocalPosition))
    }

    private fun resolvePositionInRoot(localPosition: Offset): Offset {
        val coords = layoutCoordinates
        return if (coords != null && coords.isAttached) {
            coords.localToRoot(localPosition)
        } else {
            localPosition
        }
    }

    private fun cancelActivePointerDrag() {
        longPressJob?.cancel()
        longPressJob = null
        trackedPointerId = null
        if (dragActive) {
            dragActive = false
            val payload = dragState.activePayload
            if (payload != null && payload.sourceCollectionId == collectionId && payload.itemKey == itemKey) {
                dragState.cancelTransfer()
            }
        }
    }
}

internal data class ParchmentDropTargetElement(
    val dragState: ParchmentCrossCollectionDragState,
    val collectionId: Any,
    val state: ParchmentState,
    val onTransfer: (payload: ParchmentDragPayload, targetIndex: Int) -> Unit,
) : ModifierNodeElement<ParchmentDropTargetNode>() {
    override fun create(): ParchmentDropTargetNode =
        ParchmentDropTargetNode(
            dragState = dragState,
            collectionId = collectionId,
            state = state,
            onTransfer = onTransfer,
        )

    override fun update(node: ParchmentDropTargetNode) {
        node.updateTarget(dragState, collectionId, state, onTransfer)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentDropTarget"
        properties["collectionId"] = collectionId
    }
}

internal class ParchmentDropTargetNode(
    private var dragState: ParchmentCrossCollectionDragState,
    private var collectionId: Any,
    private var state: ParchmentState,
    private var onTransfer: (payload: ParchmentDragPayload, targetIndex: Int) -> Unit,
) : Modifier.Node(),
    GlobalPositionAwareModifierNode {
    private var lastBoundsInRoot: Rect? = null

    fun updateTarget(
        nextDragState: ParchmentCrossCollectionDragState,
        nextCollectionId: Any,
        nextState: ParchmentState,
        nextOnTransfer: (payload: ParchmentDragPayload, targetIndex: Int) -> Unit,
    ) {
        val changedIdentity = dragState !== nextDragState || collectionId != nextCollectionId
        if (changedIdentity) {
            dragState.unregisterDropZone(collectionId)
        }
        dragState = nextDragState
        collectionId = nextCollectionId
        state = nextState
        onTransfer = nextOnTransfer
        val bounds = lastBoundsInRoot
        if (bounds != null && isAttached) {
            dragState.registerDropZone(collectionId, bounds, state, onTransfer)
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (!coordinates.isAttached) return
        val bounds = coordinates.boundsInRoot()
        lastBoundsInRoot = bounds
        dragState.registerDropZone(collectionId, bounds, state, onTransfer)
    }

    override fun onDetach() {
        dragState.unregisterDropZone(collectionId)
        lastBoundsInRoot = null
    }
}
