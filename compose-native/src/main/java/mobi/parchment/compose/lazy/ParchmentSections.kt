// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnedItemList
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

private const val HASH_MULTIPLIER = 31
private const val PARENT_STICKY_Z_INDEX = 2f
private const val CHILD_STICKY_Z_INDEX = 1f

/**
 * Non-interactive section decoration slots drawn strictly in the draw phase for a section inside
 * [LazyParchmentList] or [LazyParchmentShelf].
 *
 * Decorations contribute no semantics nodes and intercept no pointer or focus input.
 */
@Immutable
public class ParchmentSectionDecoration(
    public val background: (DrawScope.(IntOffset, IntSize) -> Unit)? = null,
    public val overlay: (DrawScope.(IntOffset, IntSize) -> Unit)? = null,
    public val divider: (DrawScope.(IntOffset, IntSize) -> Unit)? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentSectionDecoration) return false
        return background == other.background && overlay == other.overlay && divider == other.divider
    }

    override fun hashCode(): Int {
        var result = background.hashCode()
        result = HASH_MULTIPLIER * result + overlay.hashCode()
        result = HASH_MULTIPLIER * result + divider.hashCode()
        return result
    }

    override fun toString(): String = "ParchmentSectionDecoration()"

    public companion object {
        /** Empty section decoration with no background, overlay, or divider slots. */
        public val None: ParchmentSectionDecoration = ParchmentSectionDecoration()
    }
}

internal class StickyHeaderEntry(
    @JvmField val position: Int,
    @JvmField val level: Int,
)

internal class SectionDecorationRange(
    @JvmField val startIndex: Int,
    @JvmField val endIndex: Int,
    @JvmField val decoration: ParchmentSectionDecoration,
)

internal class StickyPinTracker {
    var pinnedParentIndex: Int by mutableIntStateOf(-1)
    var pinnedParentKey: Long by mutableLongStateOf(0L)
    var parentPinProgress: Float by mutableFloatStateOf(0f)
    var parentPushProgress: Float by mutableFloatStateOf(0f)

    var pinnedChildIndex: Int by mutableIntStateOf(-1)
    var pinnedChildKey: Long by mutableLongStateOf(0L)
    var childPinProgress: Float by mutableFloatStateOf(0f)
    var childPushProgress: Float by mutableFloatStateOf(0f)

    var activePinnedInsetPx: Int = 0
    private var previousExpandedChildren: HashMap<Long, IntRange>? = null
    private var previousSnapshot: ParchmentSnapshot? = null
    private var pendingHeaderFocusKey: Long = 0L
    private var hasPendingHeaderFocus: Boolean = false

    fun syncAccordionSections(
        current: ParchmentSnapshot,
        expandedChildren: HashMap<Long, IntRange>?,
        pinnedItems: LazyLayoutPinnedItemList?,
    ) {
        val prevMap = previousExpandedChildren
        val prevSnap = previousSnapshot
        if (prevMap != null && prevSnap != null && pinnedItems != null) {
            Snapshot.withoutReadObservation {
                detectCollapsedFocusedSection(current, prevSnap, prevMap, expandedChildren, pinnedItems)
            }
        }
        previousExpandedChildren = expandedChildren
        previousSnapshot = current
    }

    private fun detectCollapsedFocusedSection(
        current: ParchmentSnapshot,
        prevSnap: ParchmentSnapshot,
        prevMap: HashMap<Long, IntRange>,
        expandedChildren: HashMap<Long, IntRange>?,
        pinnedItems: LazyLayoutPinnedItemList,
    ) {
        if (pinnedItems.isEmpty()) return
        for ((sectionKey, childRange) in prevMap) {
            val stillHasHeader = current.positionForStableId(sectionKey) >= 0
            val nowCollapsed = expandedChildren == null || sectionKey !in expandedChildren
            if (!stillHasHeader || !nowCollapsed) continue
            for (i in 0 until pinnedItems.size) {
                val pinnedKey = pinnedItems[i].key
                val prevIdx = if (pinnedKey is Long) prevSnap.positionForStableId(pinnedKey) else pinnedItems[i].index
                val removed = pinnedKey !is Long || current.positionForStableId(pinnedKey) < 0
                if (prevIdx in childRange && removed) {
                    pendingHeaderFocusKey = sectionKey
                    hasPendingHeaderFocus = true
                    return
                }
            }
        }
    }

    fun isPendingHeaderFocus(sectionKey: Long): Boolean = hasPendingHeaderFocus && pendingHeaderFocusKey == sectionKey

    fun clearPendingHeaderFocus(sectionKey: Long) {
        if (hasPendingHeaderFocus && pendingHeaderFocusKey == sectionKey) {
            hasPendingHeaderFocus = false
        }
    }

    fun stateFor(
        index: Int,
        key: Long,
        level: Int,
    ): StickyHeaderState =
        if (level == 0) {
            val active = pinnedParentIndex == index && pinnedParentKey == key
            StickyHeaderState(
                key = key,
                index = index,
                pinProgress = if (active) parentPinProgress else 0f,
                parentHeaderIndex = index,
                childHeaderIndex = if (active) pinnedChildIndex else -1,
                pushProgress = if (active) parentPushProgress else 0f,
            )
        } else {
            val active = pinnedChildIndex == index && pinnedChildKey == key
            StickyHeaderState(
                key = key,
                index = index,
                pinProgress = if (active) childPinProgress else 0f,
                parentHeaderIndex = pinnedParentIndex,
                childHeaderIndex = index,
                pushProgress = if (active) childPushProgress else 0f,
            )
        }

    fun clearParent() {
        pinnedParentIndex = -1
        parentPinProgress = 0f
        parentPushProgress = 0f
        activePinnedInsetPx = 0
    }

    fun clearChild() {
        pinnedChildIndex = -1
        childPinProgress = 0f
        childPushProgress = 0f
    }
}

internal fun buildParentHeaderSlots(entries: List<StickyHeaderEntry>): IntArray {
    var count = 0
    for (slot in entries.indices) {
        if (entries[slot].level == 0) count++
    }
    if (count == 0) return IntArray(0)
    val slots = IntArray(count)
    var cursor = 0
    for (slot in entries.indices) {
        if (entries[slot].level == 0) {
            slots[cursor++] = slot
        }
    }
    return slots
}

internal fun LazyLayoutMeasureScope.applyNestedStickyHeaders(
    state: ParchmentState,
    pass: ListMeasurePass,
    tracker: StickyPinTracker,
    offset: Long,
) {
    val entries = pass.provider.stickyEntries
    val parentSlots = pass.provider.parentHeaderSlots
    val enabled = entries.isNotEmpty() && !pass.config.circular
    val parentSlotIdx =
        if (enabled) {
            findActiveParentSlotIndex(entries, parentSlots, offset) { pos -> pass.surface.startOf(pos) }
        } else {
            -1
        }
    if (parentSlotIdx < 0) {
        tracker.clearParent()
        tracker.clearChild()
    } else {
        val parentSlot = parentSlots[parentSlotIdx]
        val parentPos = entries[parentSlot].position
        val nextParentSlot = if (parentSlotIdx + 1 < parentSlots.size) parentSlots[parentSlotIdx + 1] else entries.size
        val nextParentPos = if (nextParentSlot < entries.size) entries[nextParentSlot].position else -1
        val parentBounds = StickyHeaderBounds(parentPos, nextParentPos, pass.padding.beforePx)
        val parentEnd = pinParentHeader(state, pass, tracker, parentBounds, offset)
        val thresholdOffset = offset + (parentEnd - pass.padding.beforePx).coerceAtLeast(0).toLong()
        val childSlot =
            findActiveChildHeaderSlot(
                entries = entries,
                startSlot = parentSlot + 1,
                endExclusiveSlot = nextParentSlot,
                thresholdOffset = thresholdOffset,
                startOf = { pos -> pass.surface.startOf(pos) },
            )
        if (childSlot < 0) {
            tracker.clearChild()
            tracker.activePinnedInsetPx = if (tracker.parentPinProgress > 0f) parentEnd.coerceAtLeast(0) else 0
        } else {
            val childPos = entries[childSlot].position
            val nextBoundaryPos = if (childSlot + 1 < entries.size) entries[childSlot + 1].position else -1
            val childEnd =
                pinChildHeader(state, pass, tracker, StickyHeaderBounds(childPos, nextBoundaryPos, parentEnd), offset)
            tracker.activePinnedInsetPx =
                when {
                    tracker.childPinProgress > 0f -> childEnd.coerceAtLeast(0)
                    tracker.parentPinProgress > 0f -> parentEnd.coerceAtLeast(0)
                    else -> 0
                }
        }
    }
}

private fun LazyLayoutMeasureScope.pinParentHeader(
    state: ParchmentState,
    pass: ListMeasurePass,
    tracker: StickyPinTracker,
    bounds: StickyHeaderBounds,
    offset: Long,
): Int {
    val headerPos = bounds.headerPos
    val headerKey = pass.provider.idAt(headerPos)
    val resolved = with(bounds) { resolve(state, pass) }
    if (resolved == null) {
        tracker.clearParent()
        return bounds.pinEdgePx
    }
    val headerExtent = (if (pass.vertical) resolved.height else resolved.width).coerceAtLeast(1)
    val nextHeaderEdge =
        if (bounds.nextBoundaryPos >= 0) {
            (pass.surface.startOf(bounds.nextBoundaryPos) - offset + pass.padding.beforePx.toLong()).toInt()
        } else {
            Int.MAX_VALUE
        }
    val pinnedMain = minOf(bounds.pinEdgePx, nextHeaderEdge - headerExtent)
    val distancePinned = (offset - pass.surface.startOf(headerPos)).coerceAtLeast(0L)
    val rawProgress = (distancePinned.toFloat() / headerExtent.toFloat()).coerceIn(0f, 1f)
    val pushOut = ((bounds.pinEdgePx - pinnedMain).toFloat() / headerExtent.toFloat()).coerceIn(0f, 1f)
    val visibleRatio = (1f - pushOut).coerceIn(0f, 1f)
    tracker.pinnedParentIndex = headerPos
    tracker.pinnedParentKey = headerKey
    tracker.parentPinProgress = (rawProgress * visibleRatio).coerceIn(0f, 1f)
    tracker.parentPushProgress = pushOut

    val pinnedOffset = pass.itemOffset(layoutDirection, pinnedMain, resolved.width, resolved.height)
    val overlay =
        ListMeasuredRow(headerPos, headerKey, resolved.primary, pinnedOffset, PARENT_STICKY_Z_INDEX, resolved.extras)
    if (resolved.existingIndex >= 0) pass.rows[resolved.existingIndex] = overlay else pass.rows.add(overlay)
    val size = IntSize(resolved.width, resolved.height)
    updatePinnedItemInfo(pass.infos, ParchmentItemInfo(headerPos, headerKey, pinnedOffset, size))
    return pinnedMain + headerExtent
}

private class ResolvedStickyHeader(
    val existingIndex: Int,
    val primary: Placeable,
    val extras: List<Placeable>?,
    val width: Int,
    val height: Int,
)

private class StickyHeaderBounds(
    val headerPos: Int,
    val nextBoundaryPos: Int,
    val pinEdgePx: Int,
) {
    fun LazyLayoutMeasureScope.resolve(
        state: ParchmentState,
        pass: ListMeasurePass,
    ): ResolvedStickyHeader? {
        val existingIndex = pass.rows.indexOfFirst { it.position == headerPos }
        return if (existingIndex >= 0) {
            val row = pass.rows[existingIndex]
            ResolvedStickyHeader(existingIndex, row.placeable, row.extraPlaceables, row.width, row.height)
        } else {
            val measured = measureItemSafely(headerPos, pass.childConstraints)
            val primary = measured.primary
            if (primary != null) {
                val measuredMain = if (pass.vertical) measured.height else measured.width
                if (measuredMain > 0 && pass.surface.observeMeasured(headerPos, measuredMain)) {
                    val totalSpan = pass.surface.totalContentExtent() + pass.padding.beforePx + pass.padding.afterPx
                    state.scrollEngine.updateBounds((totalSpan - pass.viewportMain).coerceAtLeast(0L))
                }
                ResolvedStickyHeader(-1, primary, measured.extras, measured.width, measured.height)
            } else {
                null
            }
        }
    }
}

private fun LazyLayoutMeasureScope.pinChildHeader(
    state: ParchmentState,
    pass: ListMeasurePass,
    tracker: StickyPinTracker,
    bounds: StickyHeaderBounds,
    offset: Long,
): Int {
    val childPos = bounds.headerPos
    val nextBoundaryPos = bounds.nextBoundaryPos
    val pinEdgePx = bounds.pinEdgePx
    val childKey = pass.provider.idAt(childPos)
    val resolved = with(bounds) { resolve(state, pass) }
    if (resolved == null) {
        tracker.clearChild()
        return pinEdgePx
    }
    val childExtent = (if (pass.vertical) resolved.height else resolved.width).coerceAtLeast(1)
    val nextEdge =
        if (nextBoundaryPos >= 0) {
            (pass.surface.startOf(nextBoundaryPos) - offset + pass.padding.beforePx.toLong()).toInt()
        } else {
            Int.MAX_VALUE
        }
    val pinnedMain = minOf(pinEdgePx, nextEdge - childExtent)
    val naturalCoord = (pass.surface.startOf(childPos) - offset + pass.padding.beforePx.toLong()).toInt()
    val distancePinned = (pinEdgePx - naturalCoord).coerceAtLeast(0)
    val rawProgress = (distancePinned.toFloat() / childExtent.toFloat()).coerceIn(0f, 1f)
    val pushOut = ((pinEdgePx - pinnedMain).toFloat() / childExtent.toFloat()).coerceIn(0f, 1f)
    val visibleRatio = (1f - pushOut).coerceIn(0f, 1f)
    tracker.pinnedChildIndex = childPos
    tracker.pinnedChildKey = childKey
    tracker.childPinProgress = (rawProgress * visibleRatio).coerceIn(0f, 1f)
    tracker.childPushProgress = pushOut

    val pinnedOffset = pass.itemOffset(layoutDirection, pinnedMain, resolved.width, resolved.height)
    val overlay =
        ListMeasuredRow(childPos, childKey, resolved.primary, pinnedOffset, CHILD_STICKY_Z_INDEX, resolved.extras)
    if (resolved.existingIndex >= 0) pass.rows[resolved.existingIndex] = overlay else pass.rows.add(overlay)
    val size = IntSize(resolved.width, resolved.height)
    updatePinnedItemInfo(pass.infos, ParchmentItemInfo(childPos, childKey, pinnedOffset, size))
    return pinnedMain + childExtent
}

internal fun updatePinnedItemInfo(
    infos: MutableList<ParchmentItemInfo>,
    pinned: ParchmentItemInfo,
) {
    var low = 0
    var high = infos.lastIndex
    while (low <= high) {
        val mid = (low + high) ushr 1
        val midIndex = infos[mid].index
        if (midIndex == pinned.index) {
            infos[mid] = pinned
            return
        } else if (midIndex < pinned.index) {
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    infos.add(low, pinned)
}

internal fun findActiveParentSlotIndex(
    entries: List<StickyHeaderEntry>,
    parentSlots: IntArray,
    offset: Long,
    startOf: (Int) -> Long,
): Int {
    if (parentSlots.isEmpty()) return -1
    var low = 0
    var high = parentSlots.lastIndex
    var active = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        val position = entries[parentSlots[mid]].position
        if (startOf(position) <= offset) {
            active = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return active
}

internal fun findActiveChildHeaderSlot(
    entries: List<StickyHeaderEntry>,
    startSlot: Int,
    endExclusiveSlot: Int,
    thresholdOffset: Long,
    startOf: (Int) -> Long,
): Int {
    if (startSlot >= endExclusiveSlot) return -1
    var low = startSlot
    var high = endExclusiveSlot - 1
    var active = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (startOf(entries[mid].position) <= thresholdOffset) {
            active = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return active
}

internal fun findFirstDecorationRangeIndex(
    ranges: List<SectionDecorationRange>,
    targetIndex: Int,
    startFrom: Int = 0,
): Int {
    var low = startFrom.coerceAtLeast(0)
    var high = ranges.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (ranges[mid].endIndex < targetIndex) {
            low = mid + 1
        } else {
            high = mid
        }
    }
    return low
}

internal fun DrawScope.drawSectionDecorations(
    layoutInfo: ParchmentLayoutInfo,
    ranges: List<SectionDecorationRange>,
    backgroundPass: Boolean,
) {
    val visible = layoutInfo.visibleItemsInfo
    if (ranges.isEmpty() || visible.isEmpty()) return
    val vertical = layoutInfo.orientation == Orientation.Vertical
    if (SectionDecorationDrawer.isSorted(visible)) {
        SectionDecorationDrawer.drawSorted(this, visible, ranges, vertical, backgroundPass)
    } else {
        SectionDecorationDrawer.drawUnsorted(this, visible, ranges, vertical, backgroundPass)
    }
}

private object SectionDecorationDrawer {
    fun isSorted(visible: List<ParchmentItemInfo>): Boolean {
        for (i in 1 until visible.size) {
            if (visible[i].index < visible[i - 1].index) return false
        }
        return true
    }

    fun drawSorted(
        drawScope: DrawScope,
        visible: List<ParchmentItemInfo>,
        ranges: List<SectionDecorationRange>,
        vertical: Boolean,
        backgroundPass: Boolean,
    ) {
        val lastVisibleIndex = visible[visible.lastIndex].index
        var itemCursor = 0
        var rangeCursor = 0
        while (itemCursor < visible.size && rangeCursor < ranges.size) {
            rangeCursor = findFirstDecorationRangeIndex(ranges, visible[itemCursor].index, rangeCursor)
            if (rangeCursor >= ranges.size || ranges[rangeCursor].startIndex > lastVisibleIndex) break
            val range = ranges[rangeCursor]
            while (itemCursor < visible.size && visible[itemCursor].index < range.startIndex) {
                itemCursor++
            }
            var minX = Int.MAX_VALUE
            var minY = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            var maxY = Int.MIN_VALUE
            var found = false
            while (itemCursor < visible.size && visible[itemCursor].index <= range.endIndex) {
                val item = visible[itemCursor]
                found = true
                minX = minOf(minX, item.offset.x)
                minY = minOf(minY, item.offset.y)
                maxX = maxOf(maxX, item.offset.x + item.size.width)
                maxY = maxOf(maxY, item.offset.y + item.size.height)
                itemCursor++
            }
            if (found) {
                val origin = IntOffset(minX, minY)
                val size = IntSize(axisSize(maxX - minX, !vertical), axisSize(maxY - minY, vertical))
                emitDecoration(drawScope, range.decoration, origin, size, backgroundPass)
            }
            rangeCursor++
        }
    }

    fun drawUnsorted(
        drawScope: DrawScope,
        visible: List<ParchmentItemInfo>,
        ranges: List<SectionDecorationRange>,
        vertical: Boolean,
        backgroundPass: Boolean,
    ) {
        var minVisible = visible[0].index
        var maxVisible = minVisible
        for (i in 1 until visible.size) {
            val idx = visible[i].index
            if (idx < minVisible) minVisible = idx
            if (idx > maxVisible) maxVisible = idx
        }
        var rangeCursor = findFirstDecorationRangeIndex(ranges, minVisible)
        while (rangeCursor < ranges.size && ranges[rangeCursor].startIndex <= maxVisible) {
            val range = ranges[rangeCursor]
            var minX = Int.MAX_VALUE
            var minY = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            var maxY = Int.MIN_VALUE
            var found = false
            for (i in visible.indices) {
                val item = visible[i]
                if (item.index in range.startIndex..range.endIndex) {
                    found = true
                    minX = minOf(minX, item.offset.x)
                    minY = minOf(minY, item.offset.y)
                    maxX = maxOf(maxX, item.offset.x + item.size.width)
                    maxY = maxOf(maxY, item.offset.y + item.size.height)
                }
            }
            if (found) {
                val origin = IntOffset(minX, minY)
                val size = IntSize(axisSize(maxX - minX, !vertical), axisSize(maxY - minY, vertical))
                emitDecoration(drawScope, range.decoration, origin, size, backgroundPass)
            }
            rangeCursor++
        }
    }

    private fun axisSize(
        span: Int,
        minOne: Boolean,
    ): Int = span.coerceAtLeast(if (minOne) 1 else 0)

    private fun emitDecoration(
        drawScope: DrawScope,
        decoration: ParchmentSectionDecoration,
        origin: IntOffset,
        size: IntSize,
        backgroundPass: Boolean,
    ) {
        if (backgroundPass) {
            decoration.background?.invoke(drawScope, origin, size)
        } else {
            decoration.divider?.invoke(drawScope, origin, size)
            decoration.overlay?.invoke(drawScope, origin, size)
        }
    }
}
