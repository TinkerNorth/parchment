// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.widget.BaseAdapter;

interface ShelfBridge {
    void bind(long shelfKey, TrackedViews.TrackedListView shelf, BaseAdapter adapter);

    void onShelfDetaching(long shelfKey, TrackedViews.TrackedListView shelf);
}
