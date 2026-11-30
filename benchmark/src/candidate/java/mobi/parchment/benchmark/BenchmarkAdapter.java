// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.IncrementalAdapter;

abstract class BenchmarkAdapter extends IncrementalAdapter {
    static void configure(final AbstractAdapterView<?, ?> view) {
        view.setItemViewCacheSize(2);
        view.setItemPrefetchEnabled(true);
    }

    final void changed(final int position) {
        notifyItemRangeChanged(position, 1, null);
    }
}
