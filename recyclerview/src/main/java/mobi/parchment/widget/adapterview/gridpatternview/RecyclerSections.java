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

    private RecyclerSections(
            final List<? extends RecyclerView.Adapter<?>> children,
            final int[] starts,
            final PatternChapterIndex index) {
        mChildren = children;
        mStarts = starts;
        mIndex = index;
    }

    /** A lookup or child count can reconfigure the manager before this snapshot is complete. */
    static final class Read {
        boolean mCancelled;

        RecyclerSections read(
                final RecyclerView.Adapter<?> adapter,
                final SectionLayoutLookup<? super RecyclerView.Adapter<?>> lookup,
                final PatternChapterIndex.Template fallback,
                final int count) {
            mCancelled = false;
            if (adapter == null || lookup == null) return null;
            if (adapter.getItemCount() != count || mCancelled) return null;
            final List<? extends RecyclerView.Adapter<?>> children =
                    adapter instanceof ConcatAdapter
                            ? ((ConcatAdapter) adapter).getAdapters()
                            : Collections.singletonList(adapter);
            final int[] counts = new int[children.size()];
            final SectionLayout[] layouts = new SectionLayout[counts.length];
            final int[] starts = new int[counts.length + 1];
            for (int section = 0; section < counts.length && !mCancelled; section++) {
                final RecyclerView.Adapter<?> child = children.get(section);
                counts[section] = child.getItemCount();
                starts[section + 1] = starts[section] + counts[section];
                if (!mCancelled && counts[section] > 0) layouts[section] = lookup.layoutFor(child);
            }
            if (mCancelled || starts[counts.length] != count) return null;
            return new RecyclerSections(
                    children, starts, PatternChapterIndex.sections(fallback, counts, layouts));
        }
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
            final int found = findItemId(child, count, local, id);
            return found == RecyclerView.NO_POSITION ? mapped : start(section) + found;
        }
        return start(section) + Math.min(local, count - 1);
    }

    static int findItemId(
            final RecyclerView.Adapter<?> adapter,
            final int count,
            final int candidate,
            final long id) {
        if (candidate >= 0 && candidate < count && adapter.getItemId(candidate) == id)
            return candidate;
        // A full refresh supplies no positional map for a stable ID.
        for (int i = 0; i < count; i++) {
            if (adapter.getItemId(i) == id) return i;
        }
        return RecyclerView.NO_POSITION;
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
