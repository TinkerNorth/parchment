// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import mobi.parchment.compose.lazy.internal.core.PackedTileLimit
import mobi.parchment.engine.PatternViewportEngine
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition

private const val HASH_MULTIPLIER = 31

/**
 * Immutable tile group within a repeating [ParchmentPattern].
 *
 * @param items ordered tile definitions for one group
 */
@Immutable
public class ParchmentPatternGroup(
    items: List<GridPatternItemDefinition>,
) {
    private val copiedItems: List<GridPatternItemDefinition> = items.toList()

    init {
        require(copiedItems.isNotEmpty()) { "A pattern group requires at least one tile definition." }
    }

    /** Immutable list of tile definitions belonging to this pattern group. */
    public val items: List<GridPatternItemDefinition>
        get() = copiedItems

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentPatternGroup) return false
        return samePatternTiles(copiedItems, other.copiedItems)
    }

    override fun hashCode(): Int = hashPatternTiles(copiedItems)

    override fun toString(): String = "ParchmentPatternGroup(size=${copiedItems.size})"
}

/**
 * Immutable pattern specification describing one or more repeating tile groups for
 * [LazyParchmentPattern] or [LazyHorizontalParchmentPattern].
 *
 * @param orientation axis along which the layout scrolls
 * @param copiedGroups tile groups in their repeating order
 */
@Immutable
public class ParchmentPattern private constructor(
    public val orientation: Orientation,
    private val copiedGroups: List<ParchmentPatternGroup>,
) {
    public constructor(
        items: List<GridPatternItemDefinition>,
        orientation: Orientation = Orientation.Vertical,
    ) : this(orientation, listOf(ParchmentPatternGroup(items)))

    internal val template: PatternViewportEngine.Template =
        buildPatternTemplate(
            vertical = orientation == Orientation.Vertical,
            groups = copiedGroups,
        )

    /** Immutable ordered list of repeating tile groups. */
    public val groups: List<ParchmentPatternGroup>
        get() = copiedGroups

    /** Tile definitions of the first repeating group. */
    public val items: List<GridPatternItemDefinition>
        get() = copiedGroups.first().items

    /** Total tile capacity across one cycle of all declared groups. */
    public val capacity: Int
        get() = template.capacity()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentPattern) return false
        return orientation == other.orientation && copiedGroups == other.copiedGroups
    }

    override fun hashCode(): Int {
        var result = orientation.hashCode()
        for (group in copiedGroups) {
            result = HASH_MULTIPLIER * result + group.hashCode()
        }
        return result
    }

    override fun toString(): String =
        "ParchmentPattern(orientation=$orientation, groups=${copiedGroups.size}, " +
            "capacity=$capacity)"

    public companion object {
        /**
         * Creates a vertical single-group [ParchmentPattern] from [items].
         *
         * @param items ordered tile definitions for one group
         * @return a vertically scrolling pattern that repeats the group
         */
        public fun vertical(items: List<GridPatternItemDefinition>): ParchmentPattern =
            ParchmentPattern(items = items, orientation = Orientation.Vertical)

        /**
         * Creates a horizontal single-group [ParchmentPattern] from [items].
         *
         * @param items ordered tile definitions for one group
         * @return a horizontally scrolling pattern that repeats the group
         */
        public fun horizontal(items: List<GridPatternItemDefinition>): ParchmentPattern =
            ParchmentPattern(items = items, orientation = Orientation.Horizontal)

        /**
         * Creates a multi-group [ParchmentPattern] from non-empty [groups] along [orientation].
         *
         * @param groups nonempty sequence of repeating tile groups
         * @param orientation axis along which the layout scrolls
         * @return a pattern that cycles through the groups in order
         */
        public fun groups(
            groups: List<ParchmentPatternGroup>,
            orientation: Orientation = Orientation.Vertical,
        ): ParchmentPattern {
            require(groups.isNotEmpty()) { "A pattern requires at least one group." }
            return ParchmentPattern(orientation, groups.toList())
        }
    }
}

/**
 * DSL builder for constructing immutable multi-group [ParchmentPattern] specifications.
 *
 * @param orientation axis along which the layout scrolls
 */
@Stable
public class ParchmentPatternBuilder(
    private val orientation: Orientation = Orientation.Vertical,
) {
    private val builtGroups: MutableList<ParchmentPatternGroup> = ArrayList()

    /**
     * Appends a repeating tile group from [items].
     *
     * @param items ordered tile definitions for one group
     */
    public fun group(items: List<GridPatternItemDefinition>) {
        builtGroups.add(ParchmentPatternGroup(items))
    }

    /**
     * Appends a repeating tile group from vararg [items].
     *
     * @param items ordered tile definitions for one group
     */
    public fun group(vararg items: GridPatternItemDefinition) {
        builtGroups.add(ParchmentPatternGroup(items.toList()))
    }

    /**
     * Finalizes and validates the immutable [ParchmentPattern].
     *
     * @return an immutable pattern containing the groups added to this builder
     */
    public fun build(): ParchmentPattern = ParchmentPattern.groups(builtGroups, orientation)
}

/**
 * Builds an immutable multi-group [ParchmentPattern] using [ParchmentPatternBuilder].
 *
 * @param orientation axis along which the layout scrolls
 * @param block builder that adds the repeating tile groups
 * @return a pattern with the requested axis and group order
 */
public fun parchmentPattern(
    orientation: Orientation = Orientation.Vertical,
    block: ParchmentPatternBuilder.() -> Unit,
): ParchmentPattern {
    val builder = ParchmentPatternBuilder(orientation)
    builder.block()
    return builder.build()
}

private fun buildPatternTemplate(
    vertical: Boolean,
    groups: List<ParchmentPatternGroup>,
): PatternViewportEngine.Template {
    val groupSpecs =
        List(groups.size) { groupIndex ->
            val items = groups[groupIndex].items
            val tiles =
                List(items.size) { tileIndex ->
                    val tile = items[tileIndex]
                    PatternViewportEngine.TileSpec(tile.top, tile.left, tile.height, tile.width)
                }
            PatternViewportEngine.GroupSpec.of(vertical, tiles, PackedTileLimit)
        }
    return PatternViewportEngine.Template.of(vertical, groupSpecs)
}

private fun samePatternTiles(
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

private fun hashPatternTiles(tiles: List<GridPatternItemDefinition>): Int {
    var result = 1
    for (item in tiles) {
        result = HASH_MULTIPLIER * result + item.top
        result = HASH_MULTIPLIER * result + item.left
        result = HASH_MULTIPLIER * result + item.height
        result = HASH_MULTIPLIER * result + item.width
    }
    return result
}
