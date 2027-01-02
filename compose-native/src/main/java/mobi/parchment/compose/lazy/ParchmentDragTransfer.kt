// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import mobi.parchment.compose.lazy.internal.interactions.DragHostOriginElement
import mobi.parchment.compose.lazy.internal.interactions.ParchmentDragSourceElement
import mobi.parchment.compose.lazy.internal.interactions.ParchmentDropTargetElement
import mobi.parchment.compose.lazy.internal.interactions.RegisteredDropZone

private const val HASH_MULTIPLIER = 31
private const val HALF = 0.5f

/**
 * Immutable payload identifying an item currently being dragged across native Parchment
 * collections.
 *
 * @property sourceCollectionId Identifier of the source collection where the drag originated.
 * @property itemKey Stable 64-bit key of the dragged item.
 * @property sourceIndex Original index of the dragged item inside the source collection.
 */
@Immutable
public class ParchmentDragPayload(
    public val sourceCollectionId: Any,
    public val itemKey: Long,
    public val sourceIndex: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentDragPayload) return false
        return sourceCollectionId == other.sourceCollectionId &&
            itemKey == other.itemKey &&
            sourceIndex == other.sourceIndex
    }

    override fun hashCode(): Int {
        var result = sourceCollectionId.hashCode()
        result = HASH_MULTIPLIER * result + itemKey.hashCode()
        result = HASH_MULTIPLIER * result + sourceIndex
        return result
    }

    override fun toString(): String =
        "ParchmentDragPayload(source=$sourceCollectionId, key=$itemKey, " +
            "sourceIndex=$sourceIndex)"
}

/**
 * Hoisted state coordinator for opt-in cross-collection drag-and-drop item transfers.
 *
 * Tracks the active [ParchmentDragPayload], root-coordinate pointer position for [ParchmentDragHost]
 * overlays, registered drop zones via [Modifier.parchmentDropTarget], and live hovered target
 * resolution across collections.
 */
@Stable
public class ParchmentCrossCollectionDragState {
    private val dropZones = ArrayList<RegisteredDropZone>()

    /** Currently dragged item payload, or `null` when idle. */
    public var activePayload: ParchmentDragPayload? by mutableStateOf(null)
        private set

    /** Identifier of the collection currently hovered by the active drag, or `null`. */
    public var hoveredCollectionId: Any? by mutableStateOf(null)
        private set

    /** Candidate drop index within [hoveredCollectionId], or `-1` when none. */
    public var hoveredTargetIndex: Int by mutableIntStateOf(-1)
        private set

    /** Latest active drag pointer coordinate in window root space, or [Offset.Zero] when idle. */
    public var dragPositionInRoot: Offset by mutableStateOf(Offset.Zero)
        private set

    /** Whether a cross-collection drag transfer is currently active. */
    public val isDragging: Boolean
        get() = activePayload != null

    internal var hostOriginInRoot: Offset by mutableStateOf(Offset.Zero)

    /**
     * Begins a cross-collection drag transfer for [itemKey] from [sourceCollectionId] at [sourceIndex].
     *
     * @param sourceCollectionId Identifier of the source collection.
     * @param itemKey Stable 64-bit key of the dragged item.
     * @param sourceIndex Original item index in the source collection.
     */
    public fun beginTransfer(
        sourceCollectionId: Any,
        itemKey: Long,
        sourceIndex: Int,
    ) {
        activePayload = ParchmentDragPayload(sourceCollectionId, itemKey, sourceIndex)
        hoveredCollectionId = sourceCollectionId
        hoveredTargetIndex = sourceIndex
    }

    /**
     * Updates the hovered [targetCollectionId] and candidate [targetIndex] while a transfer is active.
     *
     * @param targetCollectionId Identifier of the hovered target collection.
     * @param targetIndex Candidate insertion index inside [targetCollectionId].
     */
    public fun updateTarget(
        targetCollectionId: Any,
        targetIndex: Int,
    ) {
        if (activePayload == null) return
        hoveredCollectionId = targetCollectionId
        hoveredTargetIndex = targetIndex
    }

    /**
     * Registers or updates a coordinate-space drop zone for [collectionId].
     *
     * @param collectionId Unique identifier of the collection acting as a drop target.
     * @param boundsInRoot Bounding rectangle of the collection viewport in window root coordinates.
     * @param state Hoisted [ParchmentState] whose layout snapshot resolves local item drop indices.
     * @param onTransfer Optional callback invoked when an active drag drops onto this zone.
     */
    public fun registerDropZone(
        collectionId: Any,
        boundsInRoot: Rect,
        state: ParchmentState,
        onTransfer: ((payload: ParchmentDragPayload, targetIndex: Int) -> Unit)? = null,
    ) {
        for (i in dropZones.indices) {
            val existing = dropZones[i]
            if (existing.collectionId == collectionId) {
                existing.boundsInRoot = boundsInRoot
                existing.state = state
                existing.onTransfer = onTransfer
                return
            }
        }
        dropZones.add(RegisteredDropZone(collectionId, boundsInRoot, state, onTransfer))
    }

    /**
     * Unregisters a previously registered drop zone for [collectionId].
     *
     * @param collectionId Unique identifier of the drop target collection to remove.
     */
    public fun unregisterDropZone(collectionId: Any) {
        for (i in dropZones.indices) {
            if (dropZones[i].collectionId == collectionId) {
                dropZones.removeAt(i)
                break
            }
        }
        if (hoveredCollectionId == collectionId) {
            hoveredCollectionId = null
            hoveredTargetIndex = -1
        }
    }

    /**
     * Updates [dragPositionInRoot] and hit-tests all registered drop zones to refresh
     * [hoveredCollectionId] and [hoveredTargetIndex].
     *
     * @param positionInRoot Current pointer coordinate in window root space.
     */
    public fun updatePointerPosition(positionInRoot: Offset) {
        dragPositionInRoot = positionInRoot
        val payload = activePayload ?: return
        var matchedZone: RegisteredDropZone? = null
        for (i in dropZones.indices) {
            val zone = dropZones[i]
            if (zone.boundsInRoot.contains(positionInRoot)) {
                matchedZone = zone
                break
            }
        }
        if (matchedZone != null) {
            val localX = positionInRoot.x - matchedZone.boundsInRoot.left
            val localY = positionInRoot.y - matchedZone.boundsInRoot.top
            hoveredCollectionId = matchedZone.collectionId
            hoveredTargetIndex =
                resolveDropZoneTargetIndex(matchedZone.state.layoutInfo, payload.itemKey, localX, localY)
        } else {
            hoveredCollectionId = null
            hoveredTargetIndex = -1
        }
    }

    /**
     * Commits the active transfer to [onTransfer] and clears transfer state.
     *
     * @param onTransfer Callback invoked with the payload, target collection ID, and target index.
     * @return `true` if a valid transfer was committed, or `false` if no valid target was hovered.
     */
    public fun commitTransfer(
        onTransfer: (
            payload: ParchmentDragPayload,
            targetCollectionId: Any,
            targetIndex: Int,
        ) -> Unit,
    ): Boolean {
        val payload = activePayload
        val targetCollection = hoveredCollectionId
        val targetIndex = hoveredTargetIndex
        cancelTransfer()
        val valid = payload != null && targetCollection != null && targetIndex >= 0
        if (valid) {
            onTransfer(checkNotNull(payload), checkNotNull(targetCollection), targetIndex)
        }
        return valid
    }

    /** Cancels any active transfer and clears hovered target and root pointer state. */
    public fun cancelTransfer() {
        activePayload = null
        hoveredCollectionId = null
        hoveredTargetIndex = -1
        dragPositionInRoot = Offset.Zero
    }

    internal fun commitActiveDropZone(): Boolean {
        val targetId = hoveredCollectionId
        var matchedCallback: ((ParchmentDragPayload, Int) -> Unit)? = null
        if (targetId != null) {
            for (i in dropZones.indices) {
                val zone = dropZones[i]
                if (zone.collectionId == targetId) {
                    matchedCallback = zone.onTransfer
                    break
                }
            }
        }
        val callback = matchedCallback
        return if (callback != null) {
            commitTransfer { payload, _, targetIndex -> callback(payload, targetIndex) }
        } else {
            cancelTransfer()
            false
        }
    }
}

/**
 * Remembers a hoisted [ParchmentCrossCollectionDragState] across recompositions.
 *
 * @return A remembered [ParchmentCrossCollectionDragState] instance.
 */
@Composable
public fun rememberParchmentCrossCollectionDragState(): ParchmentCrossCollectionDragState =
    remember {
        ParchmentCrossCollectionDragState()
    }

/**
 * Root coordinate-space container hosting cross-collection drag-and-drop transfers and rendering
 * an optional floating [dragOverlay] positioned inside `graphicsLayer` with zero recomposition
 * during pointer movement.
 *
 * @param dragState Hoisted [ParchmentCrossCollectionDragState] coordinating sources and targets.
 * @param modifier Optional [Modifier] applied to the host container.
 * @param dragOverlay Optional floating ghost composable rendered centered under the active drag pointer.
 * @param content Host subtree containing source and target native Parchment lazy layouts.
 */
@Composable
public fun ParchmentDragHost(
    dragState: ParchmentCrossCollectionDragState,
    modifier: Modifier = Modifier,
    dragOverlay: (@Composable (ParchmentDragPayload) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.then(DragHostOriginElement(dragState))) {
        content()
        val payload = dragState.activePayload
        if (payload != null && dragOverlay != null) {
            Box(
                modifier =
                    Modifier
                        .align(AbsoluteAlignment.TopLeft)
                        .graphicsLayer {
                            val pos = dragState.dragPositionInRoot
                            val origin = dragState.hostOriginInRoot
                            translationX = pos.x - origin.x - size.width * HALF
                            translationY = pos.y - origin.y - size.height * HALF
                        },
            ) {
                dragOverlay(payload)
            }
        }
    }
}

/**
 * Marks an item inside a collection as a long-press drag source for cross-collection transfers.
 *
 * @param dragState Shared [ParchmentCrossCollectionDragState] hosted by an enclosing [ParchmentDragHost].
 * @param collectionId Unique identifier of the source collection containing this item.
 * @param itemKey Stable 64-bit key of the item.
 * @param index Current item index inside the source collection.
 * @param enabled Whether drag initiation is enabled for this item.
 * @return A [Modifier] attaching the cross-collection drag source node.
 */
public fun Modifier.parchmentDragSource(
    dragState: ParchmentCrossCollectionDragState,
    collectionId: Any,
    itemKey: Long,
    index: Int,
    enabled: Boolean = true,
): Modifier = this.then(ParchmentDragSourceElement(dragState, collectionId, itemKey, index, enabled))

/**
 * Registers a native Parchment lazy layout viewport as a coordinate-space drop target for
 * cross-collection drag transfers.
 *
 * @param dragState Shared [ParchmentCrossCollectionDragState] hosted by an enclosing [ParchmentDragHost].
 * @param collectionId Unique identifier of this target collection.
 * @param state Hoisted [ParchmentState] of the target layout used to hit-test local item insertion slots.
 * @param onTransfer Callback invoked when a dragged item is released over this collection.
 * @return A [Modifier] attaching the cross-collection drop target node.
 */
public fun Modifier.parchmentDropTarget(
    dragState: ParchmentCrossCollectionDragState,
    collectionId: Any,
    state: ParchmentState,
    onTransfer: (payload: ParchmentDragPayload, targetIndex: Int) -> Unit,
): Modifier = this.then(ParchmentDropTargetElement(dragState, collectionId, state, onTransfer))

internal fun resolveDropZoneTargetIndex(
    layoutInfo: ParchmentLayoutInfo,
    draggedKey: Long,
    localX: Float,
    localY: Float,
): Int {
    if (layoutInfo.visibleItemsInfo.isEmpty()) return 0
    val resolved = resolveDropTargetIndex2D(layoutInfo, draggedKey, localX, localY)
    return if (resolved >= 0) {
        resolved
    } else {
        layoutInfo.totalItemsCount.coerceAtLeast(layoutInfo.visibleItemsInfo.size)
    }
}

internal fun resolveDropTargetIndex2D(
    layoutInfo: ParchmentLayoutInfo,
    draggedKey: Long,
    draggedCenterX: Float,
    draggedCenterY: Float,
): Int {
    for (item in layoutInfo.visibleItemsInfo) {
        if (item.key == draggedKey) continue
        val left = item.offset.x.toFloat()
        val right = left + item.size.width.toFloat()
        val top = item.offset.y.toFloat()
        val bottom = top + item.size.height.toFloat()
        if (draggedCenterX in left..right && draggedCenterY in top..bottom) {
            return item.index
        }
    }
    var nearestIndex = -1
    var nearestDistSq = Float.POSITIVE_INFINITY
    for (item in layoutInfo.visibleItemsInfo) {
        if (item.key == draggedKey) continue
        val cx = item.offset.x.toFloat() + item.size.width.toFloat() * HALF
        val cy = item.offset.y.toFloat() + item.size.height.toFloat() * HALF
        val dx = draggedCenterX - cx
        val dy = draggedCenterY - cy
        val distSq = dx * dx + dy * dy
        val maxRadius = maxOf(item.size.width, item.size.height).toFloat()
        if (distSq < nearestDistSq && distSq <= maxRadius * maxRadius) {
            nearestDistSq = distSq
            nearestIndex = item.index
        }
    }
    return nearestIndex
}
