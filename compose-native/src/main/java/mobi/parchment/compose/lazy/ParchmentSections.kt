// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

private const val HASH_MULTIPLIER = 31

/**
 * Immutable section descriptor used by [ParchmentSectionList] and [ParchmentSectionScrubber].
 *
 * @property key unique stable 64-bit section identifier
 * @property label human-readable label announced by accessibility services and scrubber UI
 * @property firstPosition zero-based first item index belonging to this section, or negative when
 *   the section currently contains no items
 */
@Immutable
public class ParchmentSection(
    public val key: Long,
    public val label: String,
    public val firstPosition: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentSection &&
            key == other.key &&
            firstPosition == other.firstPosition &&
            label == other.label
    }

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = HASH_MULTIPLIER * result + label.hashCode()
        return HASH_MULTIPLIER * result + firstPosition
    }

    override fun toString(): String = "ParchmentSection(key=$key, label=$label, firstPosition=$firstPosition)"
}

/**
 * Non-interactive section decoration slots drawn strictly in the draw phase for a section inside
 * [LazyParchmentList] or [LazyParchmentShelf].
 *
 * Decorations contribute no semantics nodes and intercept no pointer or focus input.
 *
 * @param background optional drawing behind the section content
 * @param overlay optional drawing above the section content
 * @param divider optional drawing along the section boundary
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
