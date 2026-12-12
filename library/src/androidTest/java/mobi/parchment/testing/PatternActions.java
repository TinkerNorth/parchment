// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.testing;

import android.os.SystemClock;
import android.view.View;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.espresso.UiController;
import androidx.test.espresso.ViewAction;
import mobi.parchment.widget.adapterview.StableIdLookup;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.RecyclerTileExposure;

/** Optional Espresso companion for consumers of Parchment's patterned RecyclerView. */
public final class PatternActions {
    private PatternActions() {}

    /** Seeks with a PatternLayoutManager and checks the arriving tile’s stable ID. */
    public static ViewAction scrollToStableId(final long id, final long timeoutMillis) {
        return new Seek(id, timeoutMillis);
    }

    /** Waits for RecyclerView to lay out its pending updates and come to rest. */
    public static ViewAction awaitSettled(final long timeoutMillis) {
        return new Rest(timeoutMillis);
    }

    /** Waits for the stable holder to meet the visible fraction for a continuous dwell. */
    public static ViewAction awaitVisibleTile(
            final long id,
            final double fraction,
            final long dwellMillis,
            final long timeoutMillis) {
        return new Exposure(id, fraction, dwellMillis, timeoutMillis);
    }

    private static final class Seek extends ParchmentActions.Action {
        private static final int MAX_BATCH_ROWS = 1024;
        private static final long MAX_BATCH_MILLIS = 4;
        private final long mId;

        Seek(final long id, final long timeout) {
            super(RecyclerView.class, "Scroll the pattern to stable item " + id, timeout);
            mId = id;
        }

        @Override
        ParchmentActions.Result begin(final UiController ui, final View view, final long deadline) {
            final RecyclerView host = (RecyclerView) view;
            final RecyclerView.LayoutManager layout = host.getLayoutManager();
            if (!(layout instanceof PatternLayoutManager))
                throw fail(host, "A PatternLayoutManager is required");
            final RecyclerView.Adapter<?> adapter = host.getAdapter();
            if (adapter == null || !adapter.hasStableIds())
                throw fail(host, "The adapter must supply stable IDs");
            final int position = positionFor(ui, host, layout, adapter, deadline);
            if (host.getAdapter() != adapter || host.getLayoutManager() != layout)
                throw fail(host, "The collection changed during stable item lookup");
            if (position < 0 || SystemClock.uptimeMillis() >= deadline)
                throw fail(
                        host, "Stable item " + mId + " was unavailable within the lookup deadline");
            final Arrival arrival = new Arrival(mId);
            if (!((PatternLayoutManager) layout).smoothScrollToPosition(position, arrival.mReceipt))
                throw fail(host, "The pattern rejected position " + position);
            arrival.mTile.watch(RecyclerTileExposure.observe(host, 0, 0, arrival.mTile));
            return arrival;
        }

        private int positionFor(
                final UiController ui,
                final RecyclerView host,
                final RecyclerView.LayoutManager layout,
                final RecyclerView.Adapter<?> adapter,
                final long deadline) {
            if (adapter instanceof StableIdLookup) {
                final int position = ((StableIdLookup) adapter).positionForStableId(mId);
                return position >= 0
                                && position < adapter.getItemCount()
                                && adapter.getItemId(position) == mId
                        ? position
                        : RecyclerView.NO_POSITION;
            }
            final int count = adapter.getItemCount();
            long batchStart = SystemClock.uptimeMillis();
            for (int i = 0; i < count; i++) {
                final long now = SystemClock.uptimeMillis();
                if (now >= deadline) break;
                if (now - batchStart >= MAX_BATCH_MILLIS || (i > 0 && i % MAX_BATCH_ROWS == 0)) {
                    ui.loopMainThreadForAtLeast(1);
                    batchStart = SystemClock.uptimeMillis();
                    if (batchStart >= deadline
                            || !host.isAttachedToWindow()
                            || host.getLayoutManager() != layout) break;
                }
                if (host.getAdapter() != adapter || i >= adapter.getItemCount()) break;
                if (adapter.getItemId(i) == mId) return i;
            }
            return RecyclerView.NO_POSITION;
        }
    }

    private static final class Arrival implements ParchmentActions.Result {
        private final ParchmentActions.Receipt mReceipt = new ParchmentActions.Receipt();
        private final ParchmentActions.Visible mTile;

        Arrival(final long id) {
            mTile = new ParchmentActions.Visible(id);
        }

        @Override
        public boolean done() {
            return mReceipt.done() && mTile.done();
        }

        @Override
        public String failure() {
            return mReceipt.failure();
        }

        @Override
        public String status() {
            return mReceipt.done() ? mTile.status() : mReceipt.status();
        }

        @Override
        public void close() {
            mTile.close();
        }
    }

    private static final class Rest extends ParchmentActions.Action {
        Rest(final long timeout) {
            super(RecyclerView.class, "Wait for the RecyclerView to settle", timeout);
        }

        @Override
        ParchmentActions.Result begin(final UiController ui, final View view, final long deadline) {
            return new Resting((RecyclerView) view);
        }
    }

    private static final class Resting implements ParchmentActions.Result {
        private final RecyclerView mHost;

        Resting(final RecyclerView host) {
            mHost = host;
        }

        @Override
        public boolean done() {
            return mHost.isLaidOut()
                    && !mHost.isLayoutRequested()
                    && !mHost.hasPendingAdapterUpdates()
                    && !mHost.isComputingLayout()
                    && mHost.getScrollState() == RecyclerView.SCROLL_STATE_IDLE;
        }

        @Override
        public String status() {
            return "RecyclerView scroll state "
                    + mHost.getScrollState()
                    + ", pending updates "
                    + mHost.hasPendingAdapterUpdates();
        }
    }

    private static final class Exposure extends ParchmentActions.Action {
        private final long mId;
        private final double mFraction;
        private final long mDwell;

        Exposure(final long id, final double fraction, final long dwell, final long timeout) {
            super(
                    RecyclerView.class,
                    ParchmentActions.exposureDescription(id, fraction, dwell),
                    timeout);
            mId = id;
            mFraction = fraction;
            mDwell = dwell;
        }

        @Override
        ParchmentActions.Result begin(final UiController ui, final View view, final long deadline) {
            final RecyclerView host = (RecyclerView) view;
            final RecyclerView.Adapter<?> adapter = host.getAdapter();
            if (adapter != null && !adapter.hasStableIds())
                throw fail(host, "The adapter must supply stable IDs");
            final ParchmentActions.Visible result = new ParchmentActions.Visible(mId);
            result.watch(RecyclerTileExposure.observe(host, mFraction, mDwell, result));
            return result;
        }
    }
}
