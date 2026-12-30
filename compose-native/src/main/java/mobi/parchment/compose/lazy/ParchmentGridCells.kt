// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Lane sizing rule for [LazyParchmentGrid] and [LazyParchmentMasonryGrid].
 */
@Immutable
public sealed class ParchmentGridCells {
    /**
     * Fixed positive lane [count] sizing rule.
     *
     * @param count positive number of lanes across the viewport
     */
    @Immutable
    public class Fixed(
        public val count: Int,
    ) : ParchmentGridCells() {
        init {
            require(count > 0) { "Grid column count must be positive." }
        }

        override fun equals(other: Any?): Boolean = this === other || (other is Fixed && count == other.count)

        override fun hashCode(): Int = count

        override fun toString(): String = "ParchmentGridCells.Fixed(count=$count)"
    }

    /**
     * Adaptive lane sizing rule fitting as many lanes of at least [minSize] as possible.
     *
     * @param minSize minimum target lane size used to choose the number of lanes
     */
    @Immutable
    public class Adaptive(
        public val minSize: Dp,
    ) : ParchmentGridCells() {
        init {
            require(minSize > 0.dp) { "Adaptive minimum lane size must be positive." }
        }

        override fun equals(other: Any?): Boolean = this === other || (other is Adaptive && minSize == other.minSize)

        override fun hashCode(): Int = minSize.hashCode()

        override fun toString(): String = "ParchmentGridCells.Adaptive(minSize=$minSize)"
    }
}
