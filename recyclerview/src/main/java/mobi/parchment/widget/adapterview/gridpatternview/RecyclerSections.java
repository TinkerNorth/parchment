// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Collections;
import java.util.List;

/** Immediate adapter identities and their offsets at the time one pattern index was built. */
final class RecyclerSections {
    private final List<? extends RecyclerView.Adapter<?>> mChildren;
    private final int[] mStarts;
    final PatternChapterIndex mIndex;

    RecyclerSections(
            final RecyclerView.Adapter<?> adapter,
            final SectionLayoutLookup<? super RecyclerView.Adapter<?>> lookup,
            final PatternChapterIndex.Template fallback) {
        mChildren =
                adapter instanceof ConcatAdapter
                        ? ((ConcatAdapter) adapter).getAdapters()
                        : Collections.singletonList(adapter);
        final int[] counts = new int[mChildren.size()];
        final SectionLayout[] layouts = new SectionLayout[counts.length];
        mStarts = new int[counts.length + 1];
        for (int section = 0; section < counts.length; section++) {
            final RecyclerView.Adapter<?> child = mChildren.get(section);
            counts[section] = child.getItemCount();
            mStarts[section + 1] = mStarts[section] + counts[section];
        }
        for (int section = 0; section < counts.length; section++) {
            if (counts[section] != 0) layouts[section] = lookup.layoutFor(mChildren.get(section));
        }
        mIndex = PatternChapterIndex.sections(fallback, counts, layouts);
    }

    int sectionAt(final int position) {
        int low = 0;
        int high = mChildren.size();
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (mStarts[middle + 1] <= position) low = middle + 1;
            else high = middle;
        }
        return low;
    }

    RecyclerView.Adapter<?> child(final int section) {
        return mChildren.get(section);
    }

    int start(final int section) {
        return mStarts[section];
    }

    int count(final int section) {
        return mStarts[section + 1] - mStarts[section];
    }

    int restore(
            final RecyclerView.Adapter<?> child, final int local, final long id, final int mapped) {
        int section = 0;
        while (section < mChildren.size() && mChildren.get(section) != child) section++;
        if (section == mChildren.size() || count(section) == 0) return mapped;
        final int count = count(section);
        if (id != RecyclerView.NO_ID) {
            if (local < count && child.getItemId(local) == id) return start(section) + local;
            // A full data change has no positional map. Only this child's IDs are comparable.
            for (int index = 0; index < count; index++) {
                if (child.getItemId(index) == id) return start(section) + index;
            }
            return mapped;
        }
        return start(section) + Math.min(local, count - 1);
    }

    /** RecyclerView dispatches layout callbacks later than nested prefetch can observe new data. */
    static final class Watch extends RecyclerView.AdapterDataObserver {
        private RecyclerView.Adapter<?> mAdapter;

        boolean observes(final RecyclerView.Adapter<?> adapter) {
            return adapter != null && adapter == mAdapter;
        }

        void observe(final RecyclerView.Adapter<?> adapter) {
            if (mAdapter == adapter) return;
            if (mAdapter != null) mAdapter.unregisterAdapterDataObserver(this);
            mAdapter = adapter;
            if (adapter != null) adapter.registerAdapterDataObserver(this);
        }

        @Override
        public void onChanged() {
            observe(null);
        }

        @Override
        public void onItemRangeInserted(final int start, final int count) {
            observe(null);
        }

        @Override
        public void onItemRangeRemoved(final int start, final int count) {
            observe(null);
        }

        @Override
        public void onItemRangeMoved(final int from, final int to, final int count) {
            observe(null);
        }
    }
}
