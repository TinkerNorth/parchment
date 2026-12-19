// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.os.Parcelable;
import android.util.LongSparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import java.util.WeakHashMap;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;

final class ReleaseSuiteCompat {
    static final String ARTIFACT_TRACK = BuildConfig.ARTIFACT_TRACK;

    private ReleaseSuiteCompat() {}

    static boolean supportsEdgeStretch() {
        return false;
    }

    static void installEdgeTracker(
            final AbstractAdapterView<?, ?> view, final EdgeStretchTracker tracker) {
        tracker.markUnsupported();
    }

    static boolean supportsAdaptiveLanes() {
        return false;
    }

    static void configureAdaptiveGrid(
            final TrackedViews.TrackedGridView grid, final int minLanePx) {}

    static int resolvedLaneCount(final TrackedViews.TrackedGridView grid, final int fallbackLanes) {
        return fallbackLanes;
    }

    static boolean supportsPinnedSectionHeaders() {
        return false;
    }

    static boolean installPinnedSectionHeaders(
            final TrackedViews.TrackedGridPatternView view, final int headerHeightPx) {
        return false;
    }

    static boolean supportsShelfStateStore() {
        return false;
    }

    static ShelfBridge createShelfBridge() {
        return new BaselineShelfBridge();
    }

    static boolean supportsLogicalRtl() {
        return false;
    }

    static boolean enableLogicalDirection(final TrackedViews.TrackedListView view) {
        return false;
    }

    static boolean supportsBoundedExtentRecovery() {
        return false;
    }

    static BaseAdapter createVariableExtentAdapter(
            final VariableExtentSpec spec, final SuiteCounters counters, final boolean usePrefix) {
        return new BaselineVariableAdapter(spec, counters);
    }

    private static final class BaselineShelfBridge implements ShelfBridge {
        private final LongSparseArray<Parcelable> mStates = new LongSparseArray<>();
        private final WeakHashMap<TrackedViews.TrackedListView, Long> mOwners = new WeakHashMap<>();
        private Parcelable mInitialState;

        @Override
        public void bind(
                final long shelfKey,
                final TrackedViews.TrackedListView shelf,
                final BaseAdapter adapter) {
            final Long priorKey = mOwners.get(shelf);
            final boolean sameShelf =
                    priorKey != null
                            && priorKey.longValue() == shelfKey
                            && shelf.getAdapter() == adapter;
            if (sameShelf) {
                return;
            }
            if (priorKey != null) {
                mStates.put(priorKey.longValue(), shelf.saveViewState());
            }
            mOwners.put(shelf, shelfKey);
            shelf.setAdapter(adapter);
            if (mInitialState == null) {
                mInitialState = shelf.saveViewState();
            }
            final Parcelable saved = mStates.get(shelfKey);
            if (saved != null) {
                shelf.restoreViewState(saved);
            } else if (mInitialState != null) {
                shelf.restoreViewState(mInitialState);
            }
        }

        @Override
        public void onShelfDetaching(
                final long shelfKey, final TrackedViews.TrackedListView shelf) {
            final Long ownerKey = mOwners.get(shelf);
            if (ownerKey != null && ownerKey.longValue() == shelfKey) {
                mStates.put(shelfKey, shelf.saveViewState());
            }
        }
    }

    private static final class BaselineVariableAdapter extends IncrementalAdapter
            implements ItemExtentProvider {
        private final VariableExtentSpec mSpec;
        private final SuiteCounters mCounters;

        BaselineVariableAdapter(final VariableExtentSpec spec, final SuiteCounters counters) {
            mSpec = spec;
            mCounters = counters;
        }

        @Override
        public int getCount() {
            return mSpec.count();
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return mSpec.bindRow(convertView, parent, position, mCounters, false);
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            return mSpec.reportedExtent(position, mCounters);
        }

        @Override
        public long getItemExtentGeneration() {
            return mSpec.generation();
        }
    }
}
