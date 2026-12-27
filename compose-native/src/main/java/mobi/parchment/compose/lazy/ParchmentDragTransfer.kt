// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

private const val HASH_MULTIPLIER = 31
private const val HALF = 0.5f

/**
 * Immutable payload identifying an item currently being dragged across native Parchment
 * collections.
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
 */
@Stable
public class ParchmentCrossCollectionDragState {
    /** Currently dragged item payload, or `null` when idle. */
    public var activePayload: ParchmentDragPayload? by mutableStateOf(null)
        private set

    /** Identifier of the collection currently hovered by the active drag, or `null`. */
    public var hoveredCollectionId: Any? by mutableStateOf(null)
        private set

    /** Candidate drop index within [hoveredCollectionId], or `-1` when none. */
    public var hoveredTargetIndex: Int by mutableIntStateOf(-1)
        private set

    /** Begins a cross-collection drag transfer for [itemKey] from [sourceCollectionId] at [sourceIndex]. */
    public fun beginTransfer(
        sourceCollectionId: Any,
        itemKey: Long,
        sourceIndex: Int,
    ) {
        activePayload = ParchmentDragPayload(sourceCollectionId, itemKey, sourceIndex)
        hoveredCollectionId = sourceCollectionId
        hoveredTargetIndex = sourceIndex
    }

    /** Updates the hovered [targetCollectionId] and candidate [targetIndex] while a transfer is active. */
    public fun updateTarget(
        targetCollectionId: Any,
        targetIndex: Int,
    ) {
        if (activePayload == null) return
        hoveredCollectionId = targetCollectionId
        hoveredTargetIndex = targetIndex
    }

    /** Commits the active transfer to [onTransfer] and clears transfer state; returns `true` if committed. */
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

    /** Cancels any active transfer and clears hovered target state. */
    public fun cancelTransfer() {
        activePayload = null
        hoveredCollectionId = null
        hoveredTargetIndex = -1
    }
}

/** Remembers a hoisted [ParchmentCrossCollectionDragState] across recompositions. */
@Composable
public fun rememberParchmentCrossCollectionDragState(): ParchmentCrossCollectionDragState =
    remember {
        ParchmentCrossCollectionDragState()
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
