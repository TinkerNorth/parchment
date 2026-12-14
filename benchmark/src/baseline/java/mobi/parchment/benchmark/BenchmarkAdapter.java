// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxSceneMap;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import org.json.JSONException;
import org.json.JSONObject;

abstract class BenchmarkAdapter extends IncrementalAdapter {
    static final int DEFAULT_CACHE_SIZE = 2;

    static Cards.PlatformAdapter indexedAdapter(final Cards cards) {
        return new ExactCards(cards);
    }

    private static final class ExactCards extends Cards.PlatformAdapter
            implements FixedItemExtentProvider {
        private final Cards mCards;

        ExactCards(final Cards cards) {
            super(cards);
            mCards = cards;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            mCards.mMetadataReads++;
            return mCards.mListWidth;
        }
    }

    static FrameLayout pairedStage(
            final Context context, final String arm, final View front, final View back) {
        final FrameLayout stage;
        if ("foreground".equals(arm)) {
            stage = new FrameLayout(context);
        } else {
            final ParallaxView paired = new ParallaxView(context);
            final ParallaxOptions.Builder options = new ParallaxOptions.Builder();
            switch (arm) {
                case "static":
                    options.sceneMap(ParallaxSceneMap.byPosition(new int[Cards.COUNT]))
                            .interior(ParallaxOptions.Interior.LANDMARK)
                            .alignment(ParallaxOptions.Alignment.START);
                    break;
                case "isolated":
                    options.presentation(ParallaxOptions.Presentation.ONE_SCENE);
                    break;
                case "strip":
                    break;
                default:
                    throw new IllegalArgumentException("Unknown paired arm " + arm);
            }
            paired.setOptions(options.build());
            paired.addView(back, new FrameLayout.LayoutParams(-1, Cards.BREADTH));
            stage = paired;
        }
        final FrameLayout.LayoutParams frontBounds =
                new FrameLayout.LayoutParams(-1, Cards.BREADTH);
        frontBounds.topMargin = Cards.UNIT / 2;
        stage.addView(front, frontBounds);
        return stage;
    }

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
