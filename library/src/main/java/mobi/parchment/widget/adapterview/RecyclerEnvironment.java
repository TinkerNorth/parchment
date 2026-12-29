// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;

/** Narrow callbacks supplied by {@link AdapterViewManager} to its Layer-2 cache/prefetch units. */
interface RecyclerEnvironment {
    View takePoolContent(View row);

    View adapterContent(View view);

    View bindView(
            int position,
            View convert,
            ViewGroup parent,
            int widthSpec,
            int heightSpec,
            AdapterViewManager.BindingGeneration generation,
            AdapterViewManager.BindingMode mode,
            Object prepared);

    boolean tracksLayoutDirection();

    long nanoTime();

    boolean exactItemDimensions();

    void installStrategy(AdapterBindingStrategy strategy);
}
