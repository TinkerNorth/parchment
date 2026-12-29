// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import androidx.compose.runtime.Immutable
import mobi.parchment.widget.adapterview.WorkingRangeSpec

private const val PREFETCH_HASH_MULTIPLIER = 31
private const val MAX_ITEM_PREFETCH_COUNT = 2

/**
 * Immutable opt-in prefetch and concentric working-range configuration for a Parchment Compose
 * View-bridge host controller.
 *
 * Prefetching is disabled by default (`null` or [Disabled]) so hosts perform zero speculative work
 * unless explicitly configured.
 *
 * @property itemPrefetchCount number of adjacent items to prefetch in `0..2`
 * @property workingRangeSpec concentric working-range specification for preload, display, and trailing zones
 */
@Immutable
public class ParchmentHostPrefetchConfig(
    public val itemPrefetchCount: Int = 0,
    public val workingRangeSpec: WorkingRangeSpec = WorkingRangeSpec.DEFAULT,
) {
    init {
        require(itemPrefetchCount in 0..MAX_ITEM_PREFETCH_COUNT) {
            "itemPrefetchCount must be in 0..$MAX_ITEM_PREFETCH_COUNT, got $itemPrefetchCount"
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentHostPrefetchConfig) return false
        return itemPrefetchCount == other.itemPrefetchCount &&
            workingRangeSpec == other.workingRangeSpec
    }

    override fun hashCode(): Int {
        var result = itemPrefetchCount
        result = PREFETCH_HASH_MULTIPLIER * result + workingRangeSpec.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentHostPrefetchConfig(itemPrefetchCount=$itemPrefetchCount, workingRangeSpec=$workingRangeSpec)"

    public companion object {
        /** Explicitly disabled prefetch configuration using default working-range bounds. */
        public val Disabled: ParchmentHostPrefetchConfig = ParchmentHostPrefetchConfig()
    }
}
