// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import org.json.JSONException;
import org.json.JSONObject;

abstract class BenchmarkAdapter extends BaseAdapter {
    static final int DEFAULT_CACHE_SIZE = 0;

    static Cards.PlatformAdapter indexedAdapter(final Cards cards) {
        throw new UnsupportedOperationException(
                "Indexed paired benchmark requires the candidate library");
    }

    static FrameLayout pairedStage(
            final Context context, final String arm, final View front, final View back) {
        throw new UnsupportedOperationException("Paired benchmark requires the candidate library");
    }

    static int effectiveCacheSize(final int requested) {
        return DEFAULT_CACHE_SIZE;
    }

    static void configure(
            final AbstractAdapterView<?, ?> view, final int cacheSize, final int prefetchCount) {}

    static void recordCache(final AdapterViewManager manager, final JSONObject result)
            throws ReflectiveOperationException, JSONException {
        result.put("bound_cards", 0);
        int scrap = 0;
        for (final Object pool : PageControlSnapshot.entries(manager, "mViews")) {
            scrap += ((java.util.Collection<?>) pool).size();
        }
        result.put("scrap_cards", scrap);
    }

    final void changed(final int position, final Object payload) {
        notifyDataSetChanged();
    }
}
