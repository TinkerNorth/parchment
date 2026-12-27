// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.drawscope.DrawScope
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
    val position: Int,
    val level: Int,
)

internal class SectionDecorationRange(
    val startIndex: Int,
    val endIndex: Int,
    val decoration: ParchmentSectionDecoration,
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
    }

    fun clearChild() {
        pinnedChildIndex = -1
        childPinProgress = 0f
        childPushProgress = 0f
    }
}

internal fun LazyLayoutMeasureScope.applyNestedStickyHeaders(
    pass: ListMeasurePass,
    tracker: StickyPinTracker,
    offset: Long,
) {
    val entries = pass.provider.stickyEntries
    val enabled = entries.isNotEmpty() && pass.vertical && !pass.config.circular
    val parentSlot = if (enabled) findActiveHeaderSlot(entries, level = 0, pass = pass, offset = offset) else -1
    if (parentSlot < 0) {
        tracker.clearParent()
        tracker.clearChild()
    } else {
        val parentPos = entries[parentSlot].position
        val nextParentPos = findNextHeaderPosition(entries, afterSlot = parentSlot, maxLevel = 0)
        val parentBottom = pinParentHeader(pass, tracker, parentPos, nextParentPos, offset)
        val thresholdOffset = offset + (parentBottom - pass.padding.beforePx).coerceAtLeast(0).toLong()
        val childSlot = findActiveChildHeaderSlot(entries, parentSlot, nextParentPos, pass, thresholdOffset)
        if (childSlot < 0) {
            tracker.clearChild()
        } else {
            val childPos = entries[childSlot].position
            val nextBoundaryPos = findNextHeaderPosition(entries, afterSlot = childSlot, maxLevel = 1)
            pinChildHeader(pass, tracker, StickyHeaderBounds(childPos, nextBoundaryPos, parentBottom), offset)
        }
    }
}

private fun LazyLayoutMeasureScope.pinParentHeader(
    pass: ListMeasurePass,
    tracker: StickyPinTracker,
    headerPos: Int,
    nextParentPos: Int,
    offset: Long,
): Int {
    val headerKey = pass.provider.idAt(headerPos)
    val existingIndex = pass.rows.indexOfFirst { it.position == headerPos }
    val placeable =
        if (existingIndex >= 0) {
            pass.rows[existingIndex].placeable
        } else {
            compose(headerPos).single().measure(pass.childConstraints)
        }
    val headerHeight = placeable.height.coerceAtLeast(1)
    val nextHeaderEdge =
        if (nextParentPos >= 0) {
            (pass.surface.startOf(nextParentPos) - offset + pass.padding.beforePx.toLong()).toInt()
        } else {
            Int.MAX_VALUE
        }
    val pinnedMain = minOf(pass.padding.beforePx, nextHeaderEdge - headerHeight)
    val distancePinned = (offset - pass.surface.startOf(headerPos)).coerceAtLeast(0L)
    val rawProgress = (distancePinned.toFloat() / headerHeight.toFloat()).coerceIn(0f, 1f)
    val pushOut = ((pass.padding.beforePx - pinnedMain).toFloat() / headerHeight.toFloat()).coerceIn(0f, 1f)
    val visibleRatio = (1f - pushOut).coerceIn(0f, 1f)
    tracker.pinnedParentIndex = headerPos
    tracker.pinnedParentKey = headerKey
    tracker.parentPinProgress = (rawProgress * visibleRatio).coerceIn(0f, 1f)
    tracker.parentPushProgress = pushOut

    val pinnedOffset = pass.itemOffset(layoutDirection, pinnedMain, placeable)
    val overlay = ListMeasuredRow(headerPos, headerKey, placeable, pinnedOffset, zIndex = PARENT_STICKY_Z_INDEX)
    if (existingIndex >= 0) pass.rows[existingIndex] = overlay else pass.rows.add(overlay)
    return pinnedMain + headerHeight
}

private class StickyHeaderBounds(
    val headerPos: Int,
    val nextBoundaryPos: Int,
    val pinEdgePx: Int,
)

private fun LazyLayoutMeasureScope.pinChildHeader(
    pass: ListMeasurePass,
    tracker: StickyPinTracker,
    bounds: StickyHeaderBounds,
    offset: Long,
) {
    val childPos = bounds.headerPos
    val nextBoundaryPos = bounds.nextBoundaryPos
    val pinEdgePx = bounds.pinEdgePx
    val childKey = pass.provider.idAt(childPos)
    val existingIndex = pass.rows.indexOfFirst { it.position == childPos }
    val placeable =
        if (existingIndex >= 0) {
            pass.rows[existingIndex].placeable
        } else {
            compose(childPos).single().measure(pass.childConstraints)
        }
    val childHeight = placeable.height.coerceAtLeast(1)
    val nextEdge =
        if (nextBoundaryPos >= 0) {
            (pass.surface.startOf(nextBoundaryPos) - offset + pass.padding.beforePx.toLong()).toInt()
        } else {
            Int.MAX_VALUE
        }
    val pinnedMain = minOf(pinEdgePx, nextEdge - childHeight)
    val naturalCoord = (pass.surface.startOf(childPos) - offset + pass.padding.beforePx.toLong()).toInt()
    val distancePinned = (pinEdgePx - naturalCoord).coerceAtLeast(0)
    val rawProgress = (distancePinned.toFloat() / childHeight.toFloat()).coerceIn(0f, 1f)
    val pushOut = ((pinEdgePx - pinnedMain).toFloat() / childHeight.toFloat()).coerceIn(0f, 1f)
    val visibleRatio = (1f - pushOut).coerceIn(0f, 1f)
    tracker.pinnedChildIndex = childPos
    tracker.pinnedChildKey = childKey
    tracker.childPinProgress = (rawProgress * visibleRatio).coerceIn(0f, 1f)
    tracker.childPushProgress = pushOut

    val pinnedOffset = pass.itemOffset(layoutDirection, pinnedMain, placeable)
    val overlay = ListMeasuredRow(childPos, childKey, placeable, pinnedOffset, zIndex = CHILD_STICKY_Z_INDEX)
    if (existingIndex >= 0) pass.rows[existingIndex] = overlay else pass.rows.add(overlay)
}

private fun findActiveHeaderSlot(
    entries: List<StickyHeaderEntry>,
    level: Int,
    pass: ListMeasurePass,
    offset: Long,
): Int {
    var active = -1
    for (slot in entries.indices) {
        val entry = entries[slot]
        if (entry.level == level) {
            if (pass.surface.startOf(entry.position) <= offset) {
                active = slot
            } else {
                break
            }
        }
    }
    return active
}

private fun findNextHeaderPosition(
    entries: List<StickyHeaderEntry>,
    afterSlot: Int,
    maxLevel: Int,
): Int {
    for (slot in (afterSlot + 1) until entries.size) {
        if (entries[slot].level <= maxLevel) return entries[slot].position
    }
    return -1
}

private fun findActiveChildHeaderSlot(
    entries: List<StickyHeaderEntry>,
    parentSlot: Int,
    nextParentPos: Int,
    pass: ListMeasurePass,
    thresholdOffset: Long,
): Int {
    var active = -1
    for (slot in (parentSlot + 1) until entries.size) {
        val entry = entries[slot]
        if (nextParentPos >= 0 && entry.position >= nextParentPos) break
        if (entry.level == 1 && pass.surface.startOf(entry.position) <= thresholdOffset) {
            active = slot
        }
    }
    return active
}

internal fun DrawScope.drawSectionDecorations(
    layoutInfo: ParchmentLayoutInfo,
    ranges: List<SectionDecorationRange>,
    backgroundPass: Boolean,
) {
    if (ranges.isEmpty() || layoutInfo.visibleItemsInfo.isEmpty()) return
    val vertical = layoutInfo.orientation == Orientation.Vertical
    for (range in ranges) {
        val bounds = computeSectionBounds(layoutInfo.visibleItemsInfo, range.startIndex, range.endIndex, vertical)
        if (bounds == null) continue
        val (origin, size) = bounds
        if (backgroundPass) {
            range.decoration.background?.invoke(this, origin, size)
        } else {
            range.decoration.divider?.invoke(this, origin, size)
            range.decoration.overlay?.invoke(this, origin, size)
        }
    }
}

private fun computeSectionBounds(
    visible: List<ParchmentItemInfo>,
    startIndex: Int,
    endIndex: Int,
    vertical: Boolean,
): Pair<IntOffset, IntSize>? {
    var minX = Int.MAX_VALUE
    var minY = Int.MAX_VALUE
    var maxX = Int.MIN_VALUE
    var maxY = Int.MIN_VALUE
    var found = false
    for (item in visible) {
        if (item.index in startIndex..endIndex) {
            found = true
            minX = minOf(minX, item.offset.x)
            minY = minOf(minY, item.offset.y)
            maxX = maxOf(maxX, item.offset.x + item.size.width)
            maxY = maxOf(maxY, item.offset.y + item.size.height)
        }
    }
    if (!found) return null
    val width = (maxX - minX).coerceAtLeast(if (vertical) 0 else 1)
    val height = (maxY - minY).coerceAtLeast(if (vertical) 1 else 0)
    return IntOffset(minX, minY) to IntSize(width, height)
}
