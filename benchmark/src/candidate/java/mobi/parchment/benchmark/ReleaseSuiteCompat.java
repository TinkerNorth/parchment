// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.EdgeEffect;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.CollectionEdgeEffectFactory;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.ShelfStateStore;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;

final class ReleaseSuiteCompat {
    static final String ARTIFACT_TRACK = BuildConfig.ARTIFACT_TRACK;

    private ReleaseSuiteCompat() {}

    static boolean supportsEdgeStretch() {
        return true;
    }

    static void installEdgeTracker(
            final AbstractAdapterView<?, ?> view, final EdgeStretchTracker tracker) {
        view.setEdgeEffectFactory(new CandidateEdgeFactory(tracker));
    }

    static boolean supportsAdaptiveLanes() {
        return true;
    }

    static void configureAdaptiveGrid(
            final TrackedViews.TrackedGridView grid, final int minLanePx) {
        grid.setMinLaneSize(minLanePx);
    }

    static boolean supportsPinnedSectionHeaders() {
        return true;
    }

    static boolean installPinnedSectionHeaders(
            final TrackedViews.TrackedGridPatternView view, final int headerHeightPx) {
        view.setSectionLayoutLookup(new PinnedRowsLookup(headerHeightPx));
        return true;
    }

    static boolean supportsShelfStateStore() {
        return true;
    }

    static ShelfBridge createShelfBridge() {
        return new CandidateShelfBridge();
    }

    static boolean supportsLogicalRtl() {
        return true;
    }

    static boolean enableLogicalDirection(final TrackedViews.TrackedListView view) {
        view.setUseLogicalDirection(true);
        return true;
    }

    static boolean supportsBoundedExtentRecovery() {
        return true;
    }

    static BaseAdapter createVariableExtentAdapter(
            final VariableExtentSpec spec, final SuiteCounters counters, final boolean usePrefix) {
        return new CandidateVariableAdapter(spec, counters, usePrefix);
    }

    private static final class CandidateEdgeFactory implements CollectionEdgeEffectFactory {
        private final EdgeStretchTracker mTracker;

        CandidateEdgeFactory(final EdgeStretchTracker tracker) {
            mTracker = tracker;
        }

        @Override
        public EdgeEffect createEdgeEffect(
                final AbstractAdapterView<?, ?> view, final int direction) {
            final int start = Gravity.getAbsoluteGravity(Gravity.START, view.getLayoutDirection());
            return mTracker.createEffect(view.getContext(), direction == start);
        }
    }

    private static final class PinnedRowsLookup implements SectionLayoutLookup<Adapter> {
        private final SectionLayout mLayout;

        PinnedRowsLookup(final int headerHeightPx) {
            mLayout = SectionLayout.rows().withPinnedHeader(headerHeightPx);
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            return mLayout;
        }
    }

    private static final class CandidateShelfBridge implements ShelfBridge {
        private final ShelfStateStore mStore = new ShelfStateStore();

        @Override
        public void bind(
                final long shelfKey,
                final TrackedViews.TrackedListView shelf,
                final BaseAdapter adapter) {
            mStore.bind(shelfKey, shelf, adapter);
        }

        @Override
        public boolean release(final long shelfKey, final TrackedViews.TrackedListView shelf) {
            // ShelfStateStore saves on actual detach. Check the outer adapter independently of
            // the tag used to locate the visible shelf when the drag ends.
            if (!(shelf.getParent() instanceof TrackedViews.TrackedListView)) return false;
            final TrackedViews.TrackedListView outer =
                    (TrackedViews.TrackedListView) shelf.getParent();
            final int position = outer.getPositionForView(shelf);
            return position >= 0
                    && position < outer.getCount()
                    && outer.getItemIdAtPosition(position) == shelfKey;
        }
    }

    private static final class CandidateVariableAdapter extends IncrementalAdapter
            implements ItemExtentProvider {
        private final VariableExtentSpec mSpec;
        private final SuiteCounters mCounters;
        private final boolean mUsePrefix;

        CandidateVariableAdapter(
                final VariableExtentSpec spec,
                final SuiteCounters counters,
                final boolean usePrefix) {
            mSpec = spec;
            mCounters = counters;
            mUsePrefix = usePrefix;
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
        public long getItemExtentPrefix(
                final int exclusiveEnd, final ViewGroup viewport, final boolean vertical) {
            if (!mUsePrefix) {
                return -1L;
            }
            return mSpec.reportedPrefix(exclusiveEnd, mCounters);
        }

        @Override
        public long getItemExtentGeneration() {
            return mSpec.generation();
        }
    }
}
