// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.widget.AdapterView;

/**
 * Receives deterministic single-winner autoplay focus updates, pre-buffer candidate hints, and
 * high-velocity suppression transitions from {@link ActivePlaybackFocusController}.
 */
public interface OnActivePlaybackItemListener {
    /**
     * Called when the active playback item, next pre-buffer candidate, or high-velocity suppression
     * state changes.
     *
     * @param activePosition adapter position of the active playback winner, or {@link
     *     AdapterView#INVALID_POSITION} when paused or no item qualifies
     * @param activeStableId stable item ID of the active winner, or {@link
     *     AdapterView#INVALID_ROW_ID} when unavailable or paused
     * @param nextCandidatePosition adapter position of the nearest eligible item ahead in the
     *     scroll direction for pre-buffering, or {@link AdapterView#INVALID_POSITION} when none
     * @param nextCandidateStableId stable item ID of the next pre-buffer candidate, or {@link
     *     AdapterView#INVALID_ROW_ID} when unavailable
     * @param scrollingTooFast {@code true} when live scroll speed exceeds {@link
     *     PlaybackFocusConfig#getMaxScrollVelocityPxPerSec()} and switching is suppressed
     */
    void onActivePlaybackItemChanged(
            int activePosition,
            long activeStableId,
            int nextCandidatePosition,
            long nextCandidateStableId,
            boolean scrollingTooFast);
}
