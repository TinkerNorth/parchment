// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs;

import android.widget.TextView;

import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.PrependAnchorPolicy;
import mobi.parchment.widget.adapterview.listview.ListView;

import java.util.List;

public final class PrependAnchorSetup {
    public static void bind(ListView<?> feed, TextView newItems) {
        feed.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        feed.setOnPrependAnchorListener(
                (count, firstNewPosition) -> newItems.setText(Integer.toString(count)));
    }

    // Pass the mutable backing list used by the adapter and a separate batch of new rows.
    public static <T> void prepend(IncrementalAdapter adapter, List<T> rows, List<T> incoming) {
        rows.addAll(0, incoming);
        adapter.notifyItemRangeInserted(0, incoming.size());
    }
}
