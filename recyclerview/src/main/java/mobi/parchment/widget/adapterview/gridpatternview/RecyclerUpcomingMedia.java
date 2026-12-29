// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import androidx.recyclerview.widget.RecyclerView;
import mobi.parchment.widget.adapterview.MediaForecastBridge;
import mobi.parchment.widget.adapterview.MediaForecastSubscription;
import mobi.parchment.widget.adapterview.OnUpcomingMediaListener;

/** Publishes the upcoming stable media targets selected by a patterned RecyclerView. */
public final class RecyclerUpcomingMedia {
    private RecyclerUpcomingMedia() {}

    /**
     * Observes upcoming stable media targets forecast by a patterned RecyclerView.
     *
     * @param host RecyclerView using a {@link PatternLayoutManager}
     * @param listener callback notified when forecast media targets change
     * @return subscription handle used to stop observation
     */
    public static MediaForecastSubscription observe(
            final RecyclerView host, final OnUpcomingMediaListener listener) {
        return MediaForecastBridge.observe(host, new Rows(host), listener);
    }

    private static final class Rows extends RecyclerView.OnScrollListener
            implements MediaForecastBridge.Source,
                    RecyclerView.LayoutManager.LayoutPrefetchRegistry {
        private final RecyclerView mHost;
        private final int[] mPositions = new int[2];
        private int mCount;
        private MediaForecastSubscription mWatch;

        Rows(final RecyclerView host) {
            mHost = host;
        }

        @Override
        public void start(final MediaForecastSubscription watch) {
            mWatch = watch;
            mHost.addOnScrollListener(this);
        }

        @Override
        public void stop() {
            mHost.removeOnScrollListener(this);
            mWatch = null;
        }

        @Override
        public void onScrolled(final RecyclerView host, final int dx, final int dy) {
            MediaForecastBridge.changed(mWatch, dx != 0 ? dx : dy);
        }

        @Override
        public Object adapter() {
            return mHost.getAdapter();
        }

        @Override
        public void addPosition(final int position, final int distance) {
            if (mCount < mPositions.length) mPositions[mCount++] = position;
        }

        @Override
        public boolean collect(final int direction, final MediaForecastSubscription sink) {
            final RecyclerView.LayoutManager manager = mHost.getLayoutManager();
            final RecyclerView.Adapter<?> adapter = mHost.getAdapter();
            if (!(manager instanceof PatternLayoutManager)
                    || adapter == null
                    || !adapter.hasStableIds()) return false;
            final PatternLayoutManager pattern = (PatternLayoutManager) manager;
            final long version = pattern.itemVersion();
            mCount = 0;
            if (!pattern.mediaPositions(mHost, direction, this)) return false;
            for (int i = 0; i < mCount; i++) {
                final int position = mPositions[i];
                final int width = pattern.mediaTileWidth(position);
                final int height = pattern.mediaTileHeight(position);
                final long id = adapter.getItemId(position);
                if (mHost.getAdapter() != adapter
                        || mHost.getLayoutManager() != manager
                        || mHost.hasPendingAdapterUpdates()
                        || version != pattern.itemVersion()) return false;
                MediaForecastBridge.offer(sink, position, id, width, height);
            }
            return true;
        }
    }
}
