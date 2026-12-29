// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Bundle
import androidx.collection.LongIntMap
import androidx.collection.MutableLongIntMap
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import mobi.parchment.widget.adapterview.StableIdLookup

private const val HASH_MULTIPLIER = 31
private const val NO_POSITION = -1

/**
 * One immutable snapshot of keyed items backed by O(1) stable-ID lookup.
 *
 * Implementations must keep [itemCount], [idAt], and [positionForStableId] mutually consistent for
 * the lifetime of the snapshot.
 */
@Immutable
public interface ParchmentSnapshot : StableIdLookup {
    /** Total number of items in this immutable snapshot. */
    public val itemCount: Int

    /** Returns the unique stable 64-bit ID for [position]. */
    public fun idAt(position: Int): Long
}

/**
 * A reading position anchored by stable item identity, ordinal fallback, and signed leading edge
 * relative to the viewport's content padding.
 */
@Immutable
public class ParchmentAnchor(
    public val itemId: Long,
    public val position: Int,
    public val edgeFromPadding: Int,
) {
    init {
        require(position >= 0) { "An anchor requires a nonnegative position." }
    }

    /**
     * Resolves this anchor inside [snapshot].
     *
     * Returns `null` while [snapshot] is absent and `-1` when [snapshot] is empty.
     */
    public fun positionIn(snapshot: ParchmentSnapshot?): Int? {
        if (snapshot == null) return null
        val count = snapshot.itemCount
        require(count >= 0) { "Negative snapshot size." }
        val found = snapshot.positionForStableId(itemId)
        return if (found == NO_POSITION) {
            minOf(position, count - 1)
        } else {
            require(found in 0 until count) { "Stable ID lookup returned an out-of-range position." }
            require(snapshot.idAt(found) == itemId) { "Stable ID lookup and snapshot order disagree." }
            found
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentAnchor) return false
        return itemId == other.itemId &&
            position == other.position &&
            edgeFromPadding == other.edgeFromPadding
    }

    override fun hashCode(): Int {
        var result = itemId.hashCode()
        result = HASH_MULTIPLIER * result + position
        result = HASH_MULTIPLIER * result + edgeFromPadding
        return result
    }

    override fun toString(): String {
        val body = "itemId=$itemId, position=$position, edgeFromPadding=$edgeFromPadding"
        return "ParchmentAnchor($body)"
    }

    public companion object : Saver<ParchmentAnchor, Bundle> {
        private const val KEY_ID = "id"
        private const val KEY_POSITION = "position"
        private const val KEY_EDGE = "edge"

        override fun SaverScope.save(value: ParchmentAnchor): Bundle {
            val bundle = Bundle()
            bundle.putLong(KEY_ID, value.itemId)
            bundle.putInt(KEY_POSITION, value.position)
            bundle.putInt(KEY_EDGE, value.edgeFromPadding)
            return bundle
        }

        override fun restore(value: Bundle): ParchmentAnchor =
            ParchmentAnchor(
                itemId = value.getLong(KEY_ID),
                position = value.getInt(KEY_POSITION),
                edgeFromPadding = value.getInt(KEY_EDGE),
            )
    }
}

@Immutable
internal class IntervalSnapshot private constructor(
    private val ids: LongArray,
    private val indexById: LongIntMap,
) : ParchmentSnapshot {
    override val itemCount: Int
        get() = ids.size

    override fun idAt(position: Int): Long = ids[position]

    override fun positionForStableId(stableId: Long): Int = indexById.getOrDefault(stableId, NO_POSITION)

    companion object {
        val Empty: IntervalSnapshot = IntervalSnapshot(LongArray(0), MutableLongIntMap(0))

        fun build(
            count: Int,
            idAt: (Int) -> Long,
        ): IntervalSnapshot {
            require(count >= 0) { "Snapshot item count must be nonnegative." }
            if (count == 0) return Empty
            val ids = LongArray(count)
            val indexById = MutableLongIntMap(count)
            for (index in 0 until count) {
                val id = idAt(index)
                require(!indexById.containsKey(id)) {
                    "Duplicate stable key $id at positions ${indexById[id]} and $index."
                }
                ids[index] = id
                indexById[id] = index
            }
            return IntervalSnapshot(ids, indexById)
        }
    }
}

@Immutable
internal class SegmentedSnapshot(
    private val segments: List<PatternSegment>,
    override val itemCount: Int,
) : ParchmentSnapshot {
    private val backingSegments: List<PatternSegment>
    private val hasCustomKeySegments: Boolean

    @Volatile
    private var customKeyIndex: LongIntMap? = null

    init {
        var backing: ArrayList<PatternSegment>? = null
        var custom = false
        for (index in segments.indices) {
            val segment = segments[index]
            if (segment.backingSnapshot != null) {
                val list = backing ?: ArrayList<PatternSegment>().also { backing = it }
                list += segment
            } else if (segment.keyProvider != null) {
                custom = true
            }
        }
        backingSegments = backing ?: emptyList()
        hasCustomKeySegments = custom
    }

    override fun idAt(position: Int): Long {
        val segment = findSegment(segments, position)
        val local = position - segment.startIndex
        val backing = segment.backingSnapshot
        val provider = segment.keyProvider
        return when {
            backing != null -> backing.idAt(local)
            provider != null -> provider(local)
            else -> position.toLong()
        }
    }

    override fun positionForStableId(stableId: Long): Int {
        val backingHit = findBackingPosition(stableId)
        val customHit =
            if (backingHit == NO_POSITION && hasCustomKeySegments) {
                getOrBuildCustomKeyIndex().getOrDefault(stableId, NO_POSITION)
            } else {
                NO_POSITION
            }
        return when {
            backingHit != NO_POSITION -> backingHit
            customHit != NO_POSITION -> customHit
            else -> findOrdinalPosition(stableId)
        }
    }

    private fun findOrdinalPosition(stableId: Long): Int {
        if (stableId !in 0L until itemCount.toLong()) return NO_POSITION
        val position = stableId.toInt()
        val segment = findSegment(segments, position)
        val isOrdinal = segment.backingSnapshot == null && segment.keyProvider == null
        return if (isOrdinal) position else NO_POSITION
    }

    private fun findBackingPosition(stableId: Long): Int {
        for (index in backingSegments.indices) {
            val segment = backingSegments[index]
            val backing = segment.backingSnapshot ?: continue
            val local = backing.positionForStableId(stableId)
            if (local in 0 until segment.count) {
                return segment.startIndex + local
            }
        }
        return NO_POSITION
    }

    private fun getOrBuildCustomKeyIndex(): LongIntMap {
        customKeyIndex?.let { return it }
        var totalCustom = 0
        for (index in segments.indices) {
            val segment = segments[index]
            if (segment.backingSnapshot == null && segment.keyProvider != null) {
                totalCustom += segment.count
            }
        }
        val map = MutableLongIntMap(totalCustom)
        for (index in segments.indices) {
            val segment = segments[index]
            val provider = segment.keyProvider
            if (segment.backingSnapshot == null && provider != null) {
                indexCustomSegment(segment, provider, map)
            }
        }
        customKeyIndex = map
        return map
    }

    private fun indexCustomSegment(
        segment: PatternSegment,
        provider: (Int) -> Long,
        map: MutableLongIntMap,
    ) {
        for (local in 0 until segment.count) {
            val id = provider(local)
            val globalPos = segment.startIndex + local
            require(!map.containsKey(id)) {
                "Duplicate stable key $id at positions ${map[id]} and $globalPos."
            }
            map[id] = globalPos
        }
    }
}
