// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.ViewGroup;
import androidx.recyclerview.widget.LinearLayoutManager;
import java.util.Collections;
import java.util.List;

final class SuiteHostFixtures {
    private SuiteHostFixtures() {}

    static TrackedViews.TrackedRecyclerView createLinearRecycler(
            final Context context,
            final SuiteCounters counters,
            final int orientation,
            final ReleaseSuiteConfig config) {
        final TrackedViews.TrackedRecyclerView recycler =
                new TrackedViews.TrackedRecyclerView(context);
        recycler.setCounters(counters);
        final LinearLayoutManager layout = new LinearLayoutManager(context, orientation, false);
        layout.setItemPrefetchEnabled(config.mPrefetchCount > 0);
        recycler.setLayoutManager(layout);
        recycler.setItemViewCacheSize(config.mCacheSize);
        recycler.setItemAnimator(null);
        return recycler;
    }

    static TrackedViews.SuiteCardView findVisibleCardByItemId(
            final ViewGroup host, final long itemId) {
        for (final TrackedViews.SuiteCardView card : SuiteFixtures.visibleCards(host)) {
            if (card.mItemId == itemId) {
                return card;
            }
        }
        return null;
    }

    static TrackedViews.SuiteCardView firstVisibleVerticalCard(final ViewGroup host) {
        final List<TrackedViews.SuiteCardView> visible = SuiteFixtures.visibleCards(host);
        if (visible.isEmpty()) {
            return null;
        }
        Collections.sort(visible, new SuiteFixtures.TopEdgeAscendingComparator());
        return visible.get(0);
    }
}
