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
import java.util.UUID

private const val HASH_MULTIPLIER = 31
private const val NO_POSITION = -1
private const val FULL_INDEX_THRESHOLD = 256
private const val NEIGHBORHOOD_RADIUS = 64
private const val NEIGHBORHOOD_EDGE_PROBE = 64
private const val FNV_OFFSET_BASIS = -3750763034362895579L
private const val FNV_PRIME = 1099511628211L
private const val DOMAIN_CHAR_SEQUENCE = 0x535452494E475F4BL
private const val DOMAIN_UUID = 0x555549445F4B4559L
private const val DOMAIN_ENUM = 0x454E554D5F4B4559L
private const val DOMAIN_OBJECT = 0x4F424A5F4B455931L
private const val GOLDEN_GAMMA = -7046029254386353131L
private const val SPLITMIX_MUL_1 = -4658895280553007687L
private const val SPLITMIX_MUL_2 = -7723592293110705685L
private const val SHIFT_30 = 30
private const val SHIFT_27 = 27
private const val SHIFT_31 = 31
private const val LOW_INT_MASK = 0xFFFF_FFFFL

/**
 * Converts a stable key, including a Paging placeholder, into a primitive `Long` for Parchment
 * snapshots and anchors. Prefer a unique numeric ID when one is available.
 *
 * `Long`, `Int`, `Short`, and `Byte` values pass through directly as their numeric `Long` value.
 * Character sequences, UUIDs and enum values use separate hash domains. Other objects use
 * their runtime class name and `hashCode()`, which must stay stable across process recreation.
 * Hashes can collide, including with numeric IDs. Ensure the resulting keys are unique within
 * each snapshot and use explicit IDs for objects with identity-based or colliding hashes.
 *
 * @param key non-null stable item key
 * @return deterministic 64-bit stable key
 */
public fun parchmentStableKey(key: Any): Long =
    when (key) {
        is Long -> key
        is Int -> key.toLong()
        is Short -> key.toLong()
        is Byte -> key.toLong()
        is CharSequence -> hashCharSequenceKey(key)
        is UUID -> mix64(DOMAIN_UUID xor key.mostSignificantBits xor (key.leastSignificantBits * GOLDEN_GAMMA))
        is Enum<*> -> {
            val classHash = fnv1a64(DOMAIN_ENUM, key.javaClass.name)
            mix64(classHash xor (key.ordinal.toLong() * GOLDEN_GAMMA))
        }
        else -> {
            val classHash = fnv1a64(DOMAIN_OBJECT, key.javaClass.name)
            val hashBits = key.hashCode().toLong() and LOW_INT_MASK
            mix64(classHash xor (hashBits * GOLDEN_GAMMA))
        }
    }

private fun hashCharSequenceKey(value: CharSequence): Long {
    var hash = FNV_OFFSET_BASIS xor DOMAIN_CHAR_SEQUENCE
    hash = (hash xor value.length.toLong()) * FNV_PRIME
    for (i in 0 until value.length) {
        hash = (hash xor value[i].code.toLong()) * FNV_PRIME
    }
    return mix64(hash)
}

private fun fnv1a64(
    domain: Long,
    text: String,
): Long {
    var hash = FNV_OFFSET_BASIS xor domain
    for (i in 0 until text.length) {
        hash = (hash xor text[i].code.toLong()) * FNV_PRIME
    }
    return hash
}

private fun mix64(seed: Long): Long {
    var z = seed
    z = (z xor (z ushr SHIFT_30)) * SPLITMIX_MUL_1
    z = (z xor (z ushr SHIFT_27)) * SPLITMIX_MUL_2
    return z xor (z ushr SHIFT_31)
}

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

    /**
     * Returns the unique stable 64-bit ID for [position].
     *
     * @param position zero-based position in this snapshot
     * @return the stable ID used for reverse lookup and restoration
     */
    public fun idAt(position: Int): Long
}

internal fun ParchmentSnapshot.findStableIdNear(
    itemId: Long,
    position: Int,
): Int {
    val ids = if (this is SnapshotItemProvider) snapshot else this
    return if (ids is SegmentedSnapshot) {
        ids.positionForStableIdNear(itemId, position)
    } else {
        ids.positionForStableId(itemId)
    }
}

/**
 * A reading position anchored by stable item identity, ordinal fallback, and signed leading edge
 * relative to the viewport's content padding.
 *
 * @param itemId stable ID to locate after the data changes
 * @param position last known index, used if the item disappears
 * @param edgeFromPadding signed leading distance from the padded edge in pixels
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
     *
     * @param snapshot current data, or null while it is unavailable
     * @return the matching index or clamped fallback, -1 for empty data, or null while loading
     */
    public fun positionIn(snapshot: ParchmentSnapshot?): Int? {
        if (snapshot == null) return null
        val count = snapshot.itemCount
        require(count >= 0) { "Negative snapshot size." }
        val found = snapshot.findStableIdNear(itemId, position)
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
internal class IntervalSnapshot(
    private val ids: LongArray,
    private val indexById: LongIntMap,
) : ParchmentSnapshot {
    override val itemCount: Int
        get() = ids.size

    override fun idAt(position: Int): Long = ids[position]

    override fun positionForStableId(stableId: Long): Int = indexById.getOrDefault(stableId, NO_POSITION)
}

internal val EMPTY_INTERVAL_SNAPSHOT: IntervalSnapshot = IntervalSnapshot(LongArray(0), MutableLongIntMap(0))

internal fun buildIntervalSnapshot(
    count: Int,
    idAt: (Int) -> Long,
): IntervalSnapshot {
    require(count >= 0) { "Snapshot item count must be nonnegative." }
    if (count == 0) return EMPTY_INTERVAL_SNAPSHOT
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

@Immutable
internal class SegmentedSnapshot(
    private val segments: List<PatternSegment>,
    override val itemCount: Int,
) : ParchmentSnapshot {
    private val backingSegments: List<PatternSegment>
    private val totalCustomKeyCount: Int

    @Volatile
    private var customKeyIndex: LongIntMap? = null

    @Volatile
    private var lastHitPosition: Int = 0

    init {
        var backing: ArrayList<PatternSegment>? = null
        var customCount = 0
        for (index in segments.indices) {
            val segment = segments[index]
            if (segment.backingSnapshot != null) {
                val list = backing ?: ArrayList<PatternSegment>().also { backing = it }
                list += segment
            } else if (segment.keyProvider != null) {
                customCount += segment.count
            }
        }
        backingSegments = backing ?: emptyList()
        totalCustomKeyCount = customCount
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

    override fun positionForStableId(stableId: Long): Int = positionForStableIdNear(stableId, lastHitPosition)

    internal fun positionForStableIdNear(
        stableId: Long,
        hintPosition: Int,
    ): Int {
        val backingHit = findBackingPosition(stableId)
        val customHit =
            if (backingHit == NO_POSITION && totalCustomKeyCount > 0) {
                lookupCustomKey(stableId, hintPosition)
            } else {
                NO_POSITION
            }
        return when {
            backingHit != NO_POSITION -> backingHit
            customHit != NO_POSITION -> {
                lastHitPosition = customHit
                customHit
            }
            else -> findOrdinalPosition(stableId)
        }
    }

    private fun lookupCustomKey(
        stableId: Long,
        hintPosition: Int,
    ): Int {
        val built = customKeyIndex
        return if (built != null) {
            built.getOrDefault(stableId, NO_POSITION)
        } else {
            val localHit =
                if (totalCustomKeyCount > FULL_INDEX_THRESHOLD) {
                    probeCustomKeyNeighborhood(stableId, hintPosition)
                } else {
                    NO_POSITION
                }
            if (localHit != NO_POSITION) localHit else getOrBuildCustomKeyIndex().getOrDefault(stableId, NO_POSITION)
        }
    }

    private fun probeCustomKeyNeighborhood(
        stableId: Long,
        hintPosition: Int,
    ): Int {
        if (itemCount <= 0) return NO_POSITION
        val clampedHint = hintPosition.coerceIn(0, itemCount - 1)
        val hintStart = (clampedHint - NEIGHBORHOOD_RADIUS).coerceAtLeast(0)
        val hintEnd = minOf(itemCount - 1, clampedHint + NEIGHBORHOOD_RADIUS)
        var hit = scanCustomKeyRange(stableId, hintStart, hintEnd)
        if (hit == NO_POSITION) {
            val headEnd = minOf(itemCount - 1, NEIGHBORHOOD_EDGE_PROBE - 1)
            hit = scanCustomKeyRange(stableId, 0, headEnd)
        }
        if (hit == NO_POSITION) {
            val tailStart = (itemCount - NEIGHBORHOOD_EDGE_PROBE).coerceAtLeast(0)
            hit = scanCustomKeyRange(stableId, tailStart, itemCount - 1)
        }
        return hit
    }

    private fun scanCustomKeyRange(
        stableId: Long,
        startPos: Int,
        endInclusive: Int,
    ): Int {
        var hit = NO_POSITION
        var pos = startPos
        while (pos <= endInclusive && hit == NO_POSITION) {
            val segment = findSegment(segments, pos)
            val segEnd = minOf(endInclusive, segment.startIndex + segment.count - 1)
            val provider = if (segment.backingSnapshot == null) segment.keyProvider else null
            if (provider != null) {
                hit = scanCustomSegment(segment, provider, pos, segEnd, stableId)
            }
            pos = segEnd + 1
        }
        return hit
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
        val map = MutableLongIntMap(totalCustomKeyCount)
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

private fun scanCustomSegment(
    segment: PatternSegment,
    provider: (Int) -> Long,
    startPos: Int,
    endInclusive: Int,
    stableId: Long,
): Int {
    var cur = startPos
    while (cur <= endInclusive) {
        if (provider(cur - segment.startIndex) == stableId) return cur
        cur++
    }
    return NO_POSITION
}
