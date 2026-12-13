// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;

/** Receives a committed viewport after layout or motion on the main looper. */
public interface OnViewportChangedListener {
    /**
     * The host is the native collection or RecyclerView that produced this snapshot. A listener
     * observing multiple collections can use it to route each update. If a pattern manager moves
     * between RecyclerViews, the next callback identifies its new host.
     *
     * @param host collection view that produced the snapshot
     * @param state committed viewport geometry and motion snapshot
     */
    void onViewportChanged(View host, ViewportState state);
}
