// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.collection.MutableLongSet
import androidx.compose.runtime.Immutable

/**
 * Immutable set of stable item keys with primitive membership lookup. Iteration preserves
 * the first occurrence of each key. As for any [Set], equality ignores iteration order.
 */
@Immutable
public class ParchmentKeySet : AbstractSet<Long> {
    private val membership: MutableLongSet
    private val order: LongArray
    internal val ordered: List<Long>

    /**
     * Creates an immutable copy of [keys] in insertion order.
     *
     * @param keys Stable item keys, with duplicates ignored.
     */
    public constructor(vararg keys: Long) : this(keys, copy = true)

    private constructor(source: LongArray, copy: Boolean) {
        val keys = if (copy) source.copyOf() else source
        membership = MutableLongSet(keys.size)
        var count = 0
        for (key in keys) {
            if (membership.add(key)) keys[count++] = key
        }
        order = if (count == keys.size) keys else keys.copyOf(count)
        ordered = order.asList()
    }

    override val size: Int
        get() = order.size

    override fun contains(element: Long): Boolean = element in membership

    override fun iterator(): Iterator<Long> = ordered.iterator()

    internal fun sameOrder(other: ParchmentKeySet): Boolean = order.contentEquals(other.order)

    internal fun interface Source {
        fun keyAt(index: Int): Long
    }

    internal fun append(
        count: Int,
        source: Source,
    ): ParchmentKeySet {
        val next = order.copyOf(size + count)
        for (i in 0 until count) next[size + i] = source.keyAt(i)
        return ParchmentKeySet(next, copy = false)
    }

    internal fun excluding(removed: MutableLongSet): ParchmentKeySet {
        val retained = order.count { it !in removed }
        if (retained == size) return this
        val next = LongArray(retained)
        var count = 0
        for (key in order) {
            if (key !in removed) next[count++] = key
        }
        return ParchmentKeySet(next, copy = false)
    }

    public companion object {
        /**
         * Copies [keys] without requiring a spread at the call site.
         *
         * @param keys Stable item keys in iteration order.
         * @return An immutable set retaining each key once.
         */
        public fun from(keys: LongArray): ParchmentKeySet = ParchmentKeySet(keys, copy = true)
    }
}
