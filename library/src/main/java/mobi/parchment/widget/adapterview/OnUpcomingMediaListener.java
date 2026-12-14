// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Owns speculative media work for the target until its matching cancellation. */
public interface OnUpcomingMediaListener {
    /**
     * Called when an upcoming tile enters the prefetch forecast.
     *
     * @param target stable media identity and target pixel size to prepare
     */
    void onMediaRequested(MediaTarget target);

    /**
     * Called when a previously requested media target is no longer forecast.
     *
     * @param target previously requested media target to cancel
     */
    void onMediaCancelled(MediaTarget target);
}
