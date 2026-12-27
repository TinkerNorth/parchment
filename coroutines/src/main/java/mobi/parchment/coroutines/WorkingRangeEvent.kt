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
    public data class SnapshotChanged(
        public val snapshot: WorkingRangeSnapshot,
    ) : WorkingRangeEvent

    /**
     * Emitted when adapter [position] enters speculative working-range [tier].
     *
     * @property position adapter position entering [tier]
     * @property tier speculative working-range tier entered
     */
    public data class ItemEntered(
        public val position: Int,
        public val tier: WorkingRangeTier,
    ) : WorkingRangeEvent

    /**
     * Emitted when adapter [position] exits speculative working-range [tier].
     *
     * @property position adapter position exiting [tier]
     * @property tier speculative working-range tier exited
     */
    public data class ItemExited(
        public val position: Int,
        public val tier: WorkingRangeTier,
    ) : WorkingRangeEvent
}
