// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnableItem
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnedItemList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import mobi.parchment.compose.lazy.internal.core.ParchmentItemMeasure
import mobi.parchment.compose.lazy.internal.focus.parchmentItemFocusAndSemantics

private const val NO_POSITION = -1

/**
 * DSL marker isolating Parchment lazy scope builders.
 */
@DslMarker
public annotation class ParchmentScopeMarker

/**
 * Receiver scope used to declare keyed items and immutable snapshots for Parchment pattern layouts.
 */
@ParchmentScopeMarker
@Stable
public interface ParchmentPatternScope {
    /**
     * Adds a single item with optional stable [key] and [contentType].
     *
     * @param key stable item ID, or null to use its absolute position
     * @param contentType optional reuse category for compatible item content
     * @param content composable content for this item
     */
    public fun item(
        key: Long? = null,
        contentType: Any? = null,
        content: @Composable ParchmentItemScope.() -> Unit,
    )

    /**
     * Adds [count] indexed items with optional stable [key] and [contentType] providers.
     *
     * @param count number of positions in this segment
     * @param key stable ID provider, or null to use absolute positions
     * @param contentType reuse category for each index
     * @param itemContent content to compose for each position
     */
    public fun items(
        count: Int,
        key: ((index: Int) -> Long)? = null,
        contentType: (index: Int) -> Any? = { null },
        itemContent: @Composable ParchmentItemScope.(index: Int) -> Unit,
    )

    /**
     * Binds an immutable [snapshot] providing O(1) stable-ID lookup without rebuilding keys.
     *
     * @param snapshot immutable data and stable ID lookup for the segment
     * @param contentType reuse category for each snapshot position
     * @param itemContent content to compose for each position
     */
    public fun snapshot(
        snapshot: ParchmentSnapshot,
        contentType: (position: Int) -> Any? = { null },
        itemContent: @Composable ParchmentItemScope.(position: Int) -> Unit,
    )
}

// The pattern and deck DSLs share these adapters. Keep a missing key provider null so that
// each segment falls back to its absolute position, including after earlier segments.
@PublishedApi
internal fun <T> List<T>.itemKey(key: ((T) -> Long)?): ((Int) -> Long)? {
    if (key == null) return null
    return { index -> key(this[index]) }
}

@PublishedApi
internal fun <T> List<T>.indexedItemKey(key: ((Int, T) -> Long)?): ((Int) -> Long)? {
    if (key == null) return null
    return { index -> key(index, this[index]) }
}

/**
 * Convenience overload adding all elements of [items] with optional stable [key] and [contentType].
 *
 * @param T element type in the source list
 * @param items source elements in display order
 * @param key stable ID provider, or null to use absolute positions
 * @param contentType reuse category for each element
 * @param itemContent content to compose for each element
 */
public inline fun <T> ParchmentPatternScope.items(
    items: List<T>,
    noinline key: ((item: T) -> Long)? = null,
    crossinline contentType: (item: T) -> Any? = { null },
    crossinline itemContent: @Composable ParchmentItemScope.(item: T) -> Unit,
) {
    items(
        count = items.size,
        key = items.itemKey(key),
        contentType = { index -> contentType(items[index]) },
    ) { index ->
        itemContent(items[index])
    }
}

/**
 * Convenience overload adding all elements of [items] along with their ordinal indices.
 *
 * @param T element type in the source list
 * @param items source elements in display order
 * @param key stable ID provider, or null to use absolute positions
 * @param contentType reuse category for each element
 * @param itemContent content to compose for each element
 */
public inline fun <T> ParchmentPatternScope.itemsIndexed(
    items: List<T>,
    noinline key: ((index: Int, item: T) -> Long)? = null,
    crossinline contentType: (index: Int, item: T) -> Any? = { _, _ -> null },
    crossinline itemContent: @Composable ParchmentItemScope.(index: Int, item: T) -> Unit,
) {
    items(
        count = items.size,
        key = items.indexedItemKey(key),
        contentType = { index -> contentType(index, items[index]) },
    ) { index ->
        itemContent(index, items[index])
    }
}

internal class PatternSegment(
    @JvmField val startIndex: Int,
    @JvmField val count: Int,
    @JvmField val keyProvider: ((Int) -> Long)?,
    @JvmField val contentType: (Int) -> Any?,
    @JvmField val itemContent: @Composable ParchmentItemScope.(Int) -> Unit,
    @JvmField val backingSnapshot: ParchmentSnapshot? = null,
)

internal class PatternContentCollector : ParchmentPatternScope {
    private val segments = mutableListOf<PatternSegment>()
    private var totalCount = 0

    val currentCount: Int
        get() = totalCount

    override fun item(
        key: Long?,
        contentType: Any?,
        content: @Composable ParchmentItemScope.() -> Unit,
    ) {
        val start = totalCount
        segments +=
            PatternSegment(
                startIndex = start,
                count = 1,
                keyProvider = if (key != null) { _ -> key } else null,
                contentType = { contentType },
                itemContent = { content() },
            )
        totalCount = start + 1
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Long)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable ParchmentItemScope.(index: Int) -> Unit,
    ) {
        require(count >= 0) { "Item count must be nonnegative." }
        if (count == 0) return
        val start = totalCount
        segments +=
            PatternSegment(
                startIndex = start,
                count = count,
                keyProvider = key,
                contentType = contentType,
                itemContent = itemContent,
            )
        totalCount = start + count
    }

    override fun snapshot(
        snapshot: ParchmentSnapshot,
        contentType: (position: Int) -> Any?,
        itemContent: @Composable ParchmentItemScope.(position: Int) -> Unit,
    ) {
        val count = snapshot.itemCount
        require(count >= 0) { "Snapshot item count must be nonnegative." }
        if (count == 0) return
        val start = totalCount
        segments +=
            PatternSegment(
                startIndex = start,
                count = count,
                keyProvider = { pos -> snapshot.idAt(pos) },
                contentType = contentType,
                itemContent = itemContent,
                backingSnapshot = snapshot,
            )
        totalCount = start + count
    }

    fun build(pinnedItems: LazyLayoutPinnedItemList? = null): PatternItemProvider {
        val copied = segments.toList()
        val snapshot = resolveSnapshot(copied, totalCount)
        return PatternItemProvider(copied, snapshot, pinnedItems)
    }

    private fun resolveSnapshot(
        copied: List<PatternSegment>,
        count: Int,
    ): ParchmentSnapshot {
        val direct = if (copied.size == 1) copied[0].backingSnapshot else null
        return when {
            count == 0 -> EMPTY_INTERVAL_SNAPSHOT
            direct != null -> direct
            else -> SegmentedSnapshot(copied, count)
        }
    }
}

@JvmDefaultWithoutCompatibility
internal interface SnapshotItemProvider :
    LazyLayoutItemProvider,
    ParchmentSnapshot {
    val snapshot: ParchmentSnapshot
}

@Immutable
internal class PatternItemProvider(
    private val segments: List<PatternSegment>,
    override val snapshot: ParchmentSnapshot,
    private val pinnedItems: LazyLayoutPinnedItemList? = null,
) : SnapshotItemProvider,
    ParchmentSnapshot by snapshot {
    override val itemCount: Int
        get() = snapshot.itemCount

    override fun getKey(index: Int): Any = snapshot.idAt(index)

    override fun getIndex(key: Any): Int = if (key is Long) snapshot.positionForStableId(key) else NO_POSITION

    override fun getContentType(index: Int): Any? {
        val segment = findSegment(segments, index)
        return segment.contentType(index - segment.startIndex)
    }

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        val segment = findSegment(segments, index)
        val pinned = pinnedItems
        if (pinned != null) {
            LazyLayoutPinnableItem(key, index, pinned) {
                val measure = remember { ParchmentItemMeasure() }
                Layout(
                    content = { segment.itemContent(ParchmentItemScopeImpl, index - segment.startIndex) },
                    modifier = Modifier.parchmentItemFocusAndSemantics(key, index, measure),
                    measurePolicy = measure,
                )
            }
        } else {
            segment.itemContent(ParchmentItemScopeImpl, index - segment.startIndex)
        }
    }

    companion object {
        fun collect(
            pinnedItems: LazyLayoutPinnedItemList? = null,
            content: ParchmentPatternScope.() -> Unit,
        ): PatternItemProvider {
            val collector = PatternContentCollector()
            collector.content()
            return collector.build(pinnedItems)
        }
    }
}

internal fun findSegment(
    segments: List<PatternSegment>,
    position: Int,
): PatternSegment {
    var low = 0
    var high = segments.lastIndex
    while (low <= high) {
        val mid = (low + high) ushr 1
        val segment = segments[mid]
        when {
            position < segment.startIndex -> high = mid - 1
            position >= segment.startIndex + segment.count -> low = mid + 1
            else -> return segment
        }
    }
    throw IndexOutOfBoundsException("Index $position is outside declared item segments.")
}
