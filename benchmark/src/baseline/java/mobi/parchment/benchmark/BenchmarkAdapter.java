// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.widget.BaseAdapter;
import mobi.parchment.widget.adapterview.AbstractAdapterView;

abstract class BenchmarkAdapter extends BaseAdapter {
    static void configure(final AbstractAdapterView<?, ?> view) {}

    final void changed(final int position) {
        notifyDataSetChanged();
    }
}
