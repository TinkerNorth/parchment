// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import mobi.parchment.widget.adapterview.WorkingRangeSnapshot
import mobi.parchment.widget.adapterview.WorkingRangeTier

/**
 * Structured working-range observation event emitted by [workingRangeEvents].
 */
public sealed interface WorkingRangeEvent {
    /**
     * Emitted when the collection's committed working-range bounds or scroll direction change.
     *
     * @property snapshot immutable snapshot of the active concentric working ranges
     */
    public class SnapshotChanged(
        public val snapshot: WorkingRangeSnapshot,
    ) : WorkingRangeEvent {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is SnapshotChanged) return false
            return snapshot == other.snapshot
        }

        override fun hashCode(): Int = snapshot.hashCode()

        override fun toString(): String = "SnapshotChanged(snapshot=$snapshot)"
    }

    /**
     * Emitted when adapter [position] enters speculative working-range [tier].
     *
     * @property position adapter position entering [tier]
     * @property tier speculative working-range tier entered
     */
    public class ItemEntered(
        public val position: Int,
        public val tier: WorkingRangeTier,
    ) : WorkingRangeEvent {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ItemEntered) return false
            return position == other.position && tier == other.tier
        }

        override fun hashCode(): Int = 31 * position + tier.hashCode()

        override fun toString(): String = "ItemEntered(position=$position, tier=$tier)"
    }

    /**
     * Emitted when adapter [position] exits speculative working-range [tier].
     *
     * @property position adapter position exiting [tier]
     * @property tier speculative working-range tier exited
     */
    public class ItemExited(
        public val position: Int,
        public val tier: WorkingRangeTier,
    ) : WorkingRangeEvent {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ItemExited) return false
            return position == other.position && tier == other.tier
        }

        override fun hashCode(): Int = 31 * position + tier.hashCode()

        override fun toString(): String = "ItemExited(position=$position, tier=$tier)"
    }
}
