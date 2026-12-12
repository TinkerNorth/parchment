// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Owns speculative media work for the target until its matching cancellation. */
public interface OnUpcomingMediaListener {
    void onMediaRequested(MediaTarget target);

    void onMediaCancelled(MediaTarget target);
}
