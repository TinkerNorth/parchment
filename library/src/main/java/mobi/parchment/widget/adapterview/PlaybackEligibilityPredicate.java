// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.widget.AdapterView;

/**
 * Filter predicate identifying which adapter items are eligible for autoplay playback focus (for
 * example, video tiles in a mixed photo/video feed).
 */
public interface PlaybackEligibilityPredicate {
    /**
     * Returns whether the adapter item at {@code position} is eligible to become the active
     * playback item or pre-buffer candidate.
     *
     * @param position adapter item position
     * @param stableId adapter stable item ID, or {@link AdapterView#INVALID_ROW_ID} when the
     *     adapter does not provide stable IDs
     * @return {@code true} if the item is eligible for playback
     */
    boolean isEligibleForPlayback(int position, long stableId);
}
