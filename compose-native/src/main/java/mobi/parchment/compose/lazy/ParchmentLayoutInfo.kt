// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding

private const val HASH_MULTIPLIER = 31

/**
 * Immutable layout measurement for one visible item inside a native Parchment lazy layout.
 *
 * @param index zero-based adapter index
 * @param key stable item identifier
 * @param offset top-left position in viewport pixels before applying item transforms
 * @param size measured width and height in pixels
 */
@Immutable
public class ParchmentItemInfo(
    public val index: Int,
    public val key: Long,
    public val offset: IntOffset,
    public val size: IntSize,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentItemInfo) return false
        return index == other.index &&
            key == other.key &&
            offset == other.offset &&
            size == other.size
    }

    override fun hashCode(): Int {
        var result = index
        result = HASH_MULTIPLIER * result + key.hashCode()
        result = HASH_MULTIPLIER * result + offset.hashCode()
        result = HASH_MULTIPLIER * result + size.hashCode()
        return result
    }

    override fun toString(): String = "ParchmentItemInfo(index=$index, key=$key, offset=$offset, size=$size)"
}

@Immutable
internal class ParchmentAxisConfig private constructor(
    @JvmField val orientation: Orientation,
    @JvmField val reverseLayout: Boolean,
    mainPadding: IntOffset,
    @JvmField val viewportOriginPx: Int,
    @JvmField val clipToPadding: Boolean,
    val crossPadding: IntOffset,
) {
    @JvmField val beforeContentPadding: Int = mainPadding.x

    @JvmField val afterContentPadding: Int = mainPadding.y

    constructor(
        orientation: Orientation,
        reverseLayout: Boolean = false,
        beforeContentPadding: Int = 0,
        afterContentPadding: Int = 0,
        viewportOriginPx: Int = 0,
        clipToPadding: Boolean = false,
    ) : this(
        orientation,
        reverseLayout,
        IntOffset(beforeContentPadding, afterContentPadding),
        viewportOriginPx,
        clipToPadding,
        IntOffset.Zero,
    )

    constructor(
        orientation: Orientation,
        reverseLayout: Boolean,
        padding: ResolvedContentPadding,
        clipToPadding: Boolean,
    ) : this(
        orientation,
        reverseLayout,
        IntOffset(padding.beforePx, padding.afterPx),
        viewportOriginPx = 0,
        clipToPadding = clipToPadding,
        crossPadding = if (clipToPadding) IntOffset(padding.crossStartPx, padding.crossEndPx) else IntOffset.Zero,
    )

    fun physicalMainPadding(isRtl: Boolean): IntOffset {
        val mirrored = reverseLayout xor (isRtl && orientation == Orientation.Horizontal)
        val before = beforeContentPadding.coerceAtLeast(0)
        val after = afterContentPadding.coerceAtLeast(0)
        return if (mirrored) IntOffset(after, before) else IntOffset(before, after)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentAxisConfig) return false
        return orientation == other.orientation &&
            reverseLayout == other.reverseLayout &&
            beforeContentPadding == other.beforeContentPadding &&
            afterContentPadding == other.afterContentPadding &&
            viewportOriginPx == other.viewportOriginPx &&
            clipToPadding == other.clipToPadding &&
            crossPadding == other.crossPadding
    }

    override fun hashCode(): Int {
        var result = orientation.hashCode()
        result = HASH_MULTIPLIER * result + reverseLayout.hashCode()
        result = HASH_MULTIPLIER * result + beforeContentPadding
        result = HASH_MULTIPLIER * result + afterContentPadding
        result = HASH_MULTIPLIER * result + viewportOriginPx
        result = HASH_MULTIPLIER * result + clipToPadding.hashCode()
        result = HASH_MULTIPLIER * result + crossPadding.hashCode()
        return result
    }

    companion object {
        val Default: ParchmentAxisConfig = ParchmentAxisConfig(Orientation.Vertical)
    }
}

/**
 * Immutable snapshot of the visible items and 64-bit viewport bounds from the most recent measure
 * pass.
 *
 * @param visibleItemsInfo measured item slots in the current layout window
 * @param viewportStartOffset logical scroll offset in pixels at the viewport start
 * @param viewportEndOffset logical scroll offset in pixels at the viewport end
 * @param totalItemsCount number of items in the full data set
 * @param viewportSize measured width and height in pixels
 * @param axisConfig orientation, reversal, insets and clipping used for this measurement
 */
@Immutable
public class ParchmentLayoutInfo internal constructor(
    public val visibleItemsInfo: List<ParchmentItemInfo>,
    public val viewportStartOffset: Long,
    public val viewportEndOffset: Long,
    public val totalItemsCount: Int,
    public val viewportSize: IntSize,
    internal val axisConfig: ParchmentAxisConfig,
) {
    public constructor(
        visibleItemsInfo: List<ParchmentItemInfo>,
        viewportStartOffset: Long,
        viewportEndOffset: Long,
        totalItemsCount: Int,
        viewportSize: IntSize,
        orientation: Orientation,
    ) : this(
        visibleItemsInfo = visibleItemsInfo.toList(),
        viewportStartOffset = viewportStartOffset,
        viewportEndOffset = viewportEndOffset,
        totalItemsCount = totalItemsCount,
        viewportSize = viewportSize,
        axisConfig = ParchmentAxisConfig(orientation = orientation),
    )

    /** Primary scroll orientation of the layout. */
    public val orientation: Orientation
        get() = axisConfig.orientation

    /** Whether items are laid out and scrolled in reverse direction. */
    public val reverseLayout: Boolean
        get() = axisConfig.reverseLayout

    /** Leading main-axis content padding in pixels. */
    public val beforeContentPadding: Int
        get() = axisConfig.beforeContentPadding

    /** Trailing main-axis content padding in pixels. */
    public val afterContentPadding: Int
        get() = axisConfig.afterContentPadding

    internal val viewportOriginPx: Int
        get() = axisConfig.viewportOriginPx

    internal fun findVisibleItem(index: Int): ParchmentItemInfo? {
        val items = visibleItemsInfo
        if (items.isEmpty()) return null
        val direct = items.getOrNull(index - items[0].index)
        return when {
            direct != null && direct.index == index -> direct
            else -> binarySearchVisibleItem(items, index) ?: linearScanVisibleItem(items, index)
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentLayoutInfo) return false
        return visibleItemsInfo == other.visibleItemsInfo &&
            viewportStartOffset == other.viewportStartOffset &&
            viewportEndOffset == other.viewportEndOffset &&
            totalItemsCount == other.totalItemsCount &&
            viewportSize == other.viewportSize &&
            axisConfig == other.axisConfig
    }

    override fun hashCode(): Int {
        var result = visibleItemsInfo.hashCode()
        result = HASH_MULTIPLIER * result + viewportStartOffset.hashCode()
        result = HASH_MULTIPLIER * result + viewportEndOffset.hashCode()
        result = HASH_MULTIPLIER * result + totalItemsCount
        result = HASH_MULTIPLIER * result + viewportSize.hashCode()
        result = HASH_MULTIPLIER * result + axisConfig.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentLayoutInfo(visibleItems=${visibleItemsInfo.size}, " +
            "viewportStartOffset=$viewportStartOffset, viewportEndOffset=$viewportEndOffset, " +
            "totalItemsCount=$totalItemsCount, viewportSize=$viewportSize, orientation=$orientation)"

    public companion object {
        /** Empty layout snapshot emitted before the first measure pass. */
        public val Empty: ParchmentLayoutInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo = emptyList(),
                viewportStartOffset = 0L,
                viewportEndOffset = 0L,
                totalItemsCount = 0,
                viewportSize = IntSize.Zero,
                axisConfig = ParchmentAxisConfig.Default,
            )
    }
}

private fun binarySearchVisibleItem(
    items: List<ParchmentItemInfo>,
    index: Int,
): ParchmentItemInfo? {
    var low = 0
    var high = items.lastIndex
    while (low <= high) {
        val mid = (low + high) ushr 1
        val candidate = items[mid]
        when {
            candidate.index < index -> low = mid + 1
            candidate.index > index -> high = mid - 1
            else -> return candidate
        }
    }
    return null
}

private fun linearScanVisibleItem(
    items: List<ParchmentItemInfo>,
    index: Int,
): ParchmentItemInfo? {
    for (i in items.indices) {
        val item = items[i]
        if (item.index == index) return item
    }
    return null
}
