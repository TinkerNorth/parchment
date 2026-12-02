// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import org.json.JSONException;
import org.json.JSONObject;

abstract class BenchmarkAdapter extends IncrementalAdapter {
    static final int DEFAULT_CACHE_SIZE = 2;

    static int effectiveCacheSize(final int requested) {
        return requested;
    }

    static void configure(
            final AbstractAdapterView<?, ?> view, final int cacheSize, final int prefetchCount) {
        view.setItemViewCacheSize(cacheSize);
        view.setItemPrefetchCount(prefetchCount);
    }

    static void recordCache(final AdapterViewManager manager, final JSONObject result)
            throws ReflectiveOperationException, JSONException {
        result.put("bound_cards", PageControlSnapshot.entries(manager, "mBound").size());
        int scrap = 0;
        for (final Object pool : PageControlSnapshot.entries(manager, "mScrap")) {
            scrap += PageControlSnapshot.entries(pool, "mViews").size();
        }
        result.put("scrap_cards", scrap);
    }

    final void changed(final int position, final Object payload) {
        notifyItemRangeChanged(position, 1, payload);
    }
}
