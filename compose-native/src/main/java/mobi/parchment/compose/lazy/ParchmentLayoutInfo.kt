// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

private const val HASH_MULTIPLIER = 31

/**
 * Immutable layout measurement for one visible item inside a native Parchment lazy layout.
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
internal class ParchmentAxisConfig(
    val orientation: Orientation,
    val reverseLayout: Boolean = false,
    val beforeContentPadding: Int = 0,
    val afterContentPadding: Int = 0,
    val viewportOriginPx: Int = 0,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentAxisConfig) return false
        return orientation == other.orientation &&
            reverseLayout == other.reverseLayout &&
            beforeContentPadding == other.beforeContentPadding &&
            afterContentPadding == other.afterContentPadding &&
            viewportOriginPx == other.viewportOriginPx
    }

    override fun hashCode(): Int {
        var result = orientation.hashCode()
        result = HASH_MULTIPLIER * result + reverseLayout.hashCode()
        result = HASH_MULTIPLIER * result + beforeContentPadding
        result = HASH_MULTIPLIER * result + afterContentPadding
        result = HASH_MULTIPLIER * result + viewportOriginPx
        return result
    }

    companion object {
        val Default: ParchmentAxisConfig = ParchmentAxisConfig(Orientation.Vertical)
    }
}

/**
 * Immutable snapshot of the visible items and 64-bit viewport bounds from the most recent measure
 * pass.
 */
@Immutable
public class ParchmentLayoutInfo internal constructor(
    public val visibleItemsInfo: List<ParchmentItemInfo>,
    public val viewportStartOffset: Long,
    public val viewportEndOffset: Long,
    public val totalItemsCount: Int,
    public val viewportSize: IntSize,
    private val axisConfig: ParchmentAxisConfig,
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
