// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.widget.BaseAdapter;

interface ShelfBridge {
    void bind(long shelfKey, TrackedViews.TrackedListView shelf, BaseAdapter adapter);

    /** Reports whether this drag ended on the shelf that owns the requested key. */
    boolean release(long shelfKey, TrackedViews.TrackedListView shelf);
}
