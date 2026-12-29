// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import android.widget.AdapterView
import mobi.parchment.widget.adapterview.PlaybackFocusConfig

/**
 * Immutable snapshot of deterministic single-winner autoplay focus emitted by
 * [activePlaybackFocus].
 *
 * @property activePosition adapter position of the active playback winner, or
 *   [AdapterView.INVALID_POSITION] when paused or no item qualifies
 * @property activeStableId stable item ID of the active playback winner, or
 *   [AdapterView.INVALID_ROW_ID] when unavailable or paused
 * @property nextCandidatePosition adapter position of the nearest eligible item ahead in the
 *   scroll direction for pre-buffering, or [AdapterView.INVALID_POSITION] when none
 * @property nextCandidateStableId stable item ID of the next pre-buffer candidate, or
 *   [AdapterView.INVALID_ROW_ID] when unavailable
 * @property isScrollingTooFast `true` when live scroll velocity exceeds
 *   [PlaybackFocusConfig.getMaxScrollVelocityPxPerSec] and switching is suppressed
 */
public class PlaybackFocusState(
    public val activePosition: Int = AdapterView.INVALID_POSITION,
    public val activeStableId: Long = AdapterView.INVALID_ROW_ID,
    public val nextCandidatePosition: Int = AdapterView.INVALID_POSITION,
    public val nextCandidateStableId: Long = AdapterView.INVALID_ROW_ID,
    public val isScrollingTooFast: Boolean = false,
) {
    /** Whether a valid adapter position is currently selected for active playback. */
    public val hasActiveItem: Boolean
        get() = activePosition != AdapterView.INVALID_POSITION

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PlaybackFocusState) return false
        return activePosition == other.activePosition &&
            activeStableId == other.activeStableId &&
            nextCandidatePosition == other.nextCandidatePosition &&
            nextCandidateStableId == other.nextCandidateStableId &&
            isScrollingTooFast == other.isScrollingTooFast
    }

    override fun hashCode(): Int {
        var result = activePosition
        result = 31 * result + activeStableId.hashCode()
        result = 31 * result + nextCandidatePosition
        result = 31 * result + nextCandidateStableId.hashCode()
        result = 31 * result + isScrollingTooFast.hashCode()
        return result
    }

    override fun toString(): String =
        "PlaybackFocusState(" +
            "activePosition=$activePosition, " +
            "activeStableId=$activeStableId, " +
            "nextCandidatePosition=$nextCandidatePosition, " +
            "nextCandidateStableId=$nextCandidateStableId, " +
            "isScrollingTooFast=$isScrollingTooFast" +
            ")"

    public companion object {
        /** Paused / empty playback focus state with no active winner or pre-buffer candidate. */
        public val EMPTY: PlaybackFocusState = PlaybackFocusState()
    }
}
