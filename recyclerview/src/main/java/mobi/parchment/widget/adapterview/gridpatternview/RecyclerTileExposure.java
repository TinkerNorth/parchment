// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.view.View;
import androidx.recyclerview.widget.RecyclerView;
import mobi.parchment.widget.adapterview.OnTileExposureListener;
import mobi.parchment.widget.adapterview.TileExposureBridge;
import mobi.parchment.widget.adapterview.TileExposureSubscription;

/** Continuous geometric visibility of attached AndroidX adapter holders. */
public final class RecyclerTileExposure {
    private RecyclerTileExposure() {}

    /**
     * Observes continuous visible exposure of attached RecyclerView holders.
     *
     * @param host RecyclerView to observe
     * @param minimumFraction minimum visible area fraction in {@code (0, 1]}
     * @param dwellMillis minimum continuous exposure duration in milliseconds
     * @param listener callback notified when a tile meets the exposure threshold
     * @return subscription handle used to stop observation
     */
    public static TileExposureSubscription observe(
            final RecyclerView host,
            final double minimumFraction,
            final long dwellMillis,
            final OnTileExposureListener listener) {
        return TileExposureBridge.observe(
                host, new Rows(host), minimumFraction, dwellMillis, listener);
    }

    private static final class Rows extends RecyclerView.AdapterDataObserver
            implements TileExposureBridge.Source {
        private final RecyclerView mHost;
        private RecyclerView.Adapter<?> mWatched;
        private long mRevision;

        Rows(final RecyclerView host) {
            mHost = host;
        }

        @Override
        public Object adapter() {
            final RecyclerView.Adapter<?> current = mHost.getAdapter();
            if (current != mWatched) {
                release();
                mWatched = current;
                if (current != null) current.registerAdapterDataObserver(this);
            }
            return current;
        }

        @Override
        public long revision() {
            return mRevision;
        }

        @Override
        public boolean ready() {
            return mHost.isLaidOut()
                    && !mHost.isLayoutRequested()
                    && !mHost.isComputingLayout()
                    && !mHost.hasPendingAdapterUpdates();
        }

        @Override
        public View pinned() {
            final RecyclerView.LayoutManager layout = mHost.getLayoutManager();
            return layout instanceof PatternLayoutManager
                    ? ((PatternLayoutManager) layout).pinnedExposureView()
                    : null;
        }

        @Override
        public int position(final View row) {
            return mHost.getChildAdapterPosition(row);
        }

        @Override
        public Long stableId(final View row) {
            // Unused because supportsPrimitiveStableIds() always routes lookups through
            // hasStableIds() and stableIdValue(View).
            return null;
        }

        @Override
        public boolean supportsPrimitiveStableIds() {
            return true;
        }

        @Override
        public boolean hasStableIds() {
            return mWatched != null && mWatched.hasStableIds();
        }

        @Override
        public long stableIdValue(final View row) {
            return mHost.getChildViewHolder(row).getItemId();
        }

        @Override
        public View content(final View row) {
            return row;
        }

        @Override
        public void release() {
            if (mWatched != null) mWatched.unregisterAdapterDataObserver(this);
            mWatched = null;
        }

        @Override
        public void onChanged() {
            mRevision++;
        }

        @Override
        public void onItemRangeChanged(final int start, final int count, final Object payload) {
            mRevision++;
        }

        @Override
        public void onItemRangeInserted(final int start, final int count) {
            mRevision++;
        }

        @Override
        public void onItemRangeRemoved(final int start, final int count) {
            mRevision++;
        }

        @Override
        public void onItemRangeMoved(final int from, final int to, final int count) {
            mRevision++;
        }
    }
}
