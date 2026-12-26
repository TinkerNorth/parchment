// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.PatternGroupSpec

private const val HASH_MULTIPLIER = 31

/**
 * Immutable pattern specification describing one repeating tile group for [LazyParchmentPattern]
 * or [LazyHorizontalParchmentPattern].
 */
@Immutable
public class ParchmentPattern(
    items: List<GridPatternItemDefinition>,
    public val orientation: Orientation = Orientation.Vertical,
) {
    private val copiedItems: List<GridPatternItemDefinition> = items.toList()
    internal val groupSpec: PatternGroupSpec = PatternGroupSpec(orientation == Orientation.Vertical, copiedItems)

    public val items: List<GridPatternItemDefinition>
        get() = copiedItems

    public val capacity: Int
        get() = groupSpec.capacity

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentPattern) return false
        return orientation == other.orientation && sameTiles(copiedItems, other.copiedItems)
    }

    override fun hashCode(): Int {
        var result = orientation.hashCode()
        for (item in copiedItems) {
            result = HASH_MULTIPLIER * result + item.top
            result = HASH_MULTIPLIER * result + item.left
            result = HASH_MULTIPLIER * result + item.height
            result = HASH_MULTIPLIER * result + item.width
        }
        return result
    }

    private fun sameTiles(
        first: List<GridPatternItemDefinition>,
        second: List<GridPatternItemDefinition>,
    ): Boolean =
        first.size == second.size &&
            first.indices.all { index ->
                val a = first[index]
                val b = second[index]
                val sameOrigin = a.top == b.top && a.left == b.left
                val sameSize = a.height == b.height && a.width == b.width
                sameOrigin && sameSize
            }

    override fun toString(): String = "ParchmentPattern(orientation=$orientation, capacity=$capacity)"

    public companion object {
        public fun vertical(items: List<GridPatternItemDefinition>): ParchmentPattern =
            ParchmentPattern(items = items, orientation = Orientation.Vertical)

        public fun horizontal(items: List<GridPatternItemDefinition>): ParchmentPattern =
            ParchmentPattern(items = items, orientation = Orientation.Horizontal)
    }
}
