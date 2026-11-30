// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.database.DataSetObserver;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.ListAdapter;
import androidx.annotation.MainThread;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Presents a sequence of platform adapters as one adapter with isolated row types. */
public final class SectionAdapter extends IncrementalAdapter {
    private final boolean[] mUsedTypes;
    private final boolean mSharedStableIds;
    private final List<Section> mSections = new ArrayList<>();
    private final Map<View, Type> mBindings = new WeakHashMap<>();
    private int mObservers;
    private WeakReference<SectionAdapter> mOwner = new WeakReference<>(null);
    private boolean mNeedsFullRefresh;

    /**
     * Reserves the maximum number of active row types. In shared-ID mode, all sections must supply
     * stable IDs that are unique across the entire composite.
     */
    public SectionAdapter(final int viewTypeCapacity, final boolean sharedStableIds) {
        if (viewTypeCapacity < 1) throw new IllegalArgumentException("Empty view type capacity");
        mUsedTypes = new boolean[viewTypeCapacity];
        mSharedStableIds = sharedStableIds;
    }

    @MainThread
    public void insertSection(final int index, final Adapter adapter) {
        if (index < 0 || index > mSections.size()) throw new IndexOutOfBoundsException();
        final SectionAdapter root = root();
        final Set<Adapter> installed = Collections.newSetFromMap(new IdentityHashMap<>());
        addTree(root, installed);
        if (!addTree(adapter, installed))
            throw new IllegalArgumentException("Repeated section or cycle");
        if (adapter instanceof SectionAdapter && ((SectionAdapter) adapter).mOwner.get() != null) {
            throw new IllegalArgumentException("Nested composite already has a parent");
        }
        final long total = root.rowCountBefore(null) + rowCount(adapter);
        if (total > Integer.MAX_VALUE) throw new IllegalArgumentException("Too many combined rows");
        if (mSharedStableIds && !adapter.hasStableIds()) {
            throw new IllegalArgumentException("Shared IDs require a stable adapter");
        }
        final Section section =
                new Section(this, adapter, allocateTypes(adapter.getViewTypeCount()));
        mSections.add(index, section);
        if (adapter instanceof SectionAdapter) {
            ((SectionAdapter) adapter).mOwner = new WeakReference<>(this);
        }
        if (mObservers > 0) section.observe();
        notifyItemRangeInserted(offsetOf(section), adapter.getCount());
    }

    @MainThread
    public void removeSection(final int index) {
        final Section section = mSections.get(index);
        final long previousTotal = rowCountBefore(null);
        final long start = rowCountBefore(section);
        final long count = rowCount(section.mAdapter);
        if (mObservers > 0) section.mAdapter.unregisterDataSetObserver(section);
        mSections.remove(index);
        if (section.mAdapter instanceof SectionAdapter) {
            ((SectionAdapter) section.mAdapter).mOwner.clear();
        }
        for (final Type type : section.mTypes) mUsedTypes[type.mIndex] = false;
        if (previousTotal > Integer.MAX_VALUE || mNeedsFullRefresh) {
            mNeedsFullRefresh = previousTotal - count > Integer.MAX_VALUE;
            if (!mNeedsFullRefresh) notifyDataSetChanged();
        } else {
            notifyItemRangeRemoved((int) start, (int) count);
        }
    }

    private SectionAdapter root() {
        SectionAdapter current = this;
        SectionAdapter owner = mOwner.get();
        while (owner != null) {
            current = owner;
            owner = current.mOwner.get();
        }
        return current;
    }

    private static boolean addTree(final Adapter adapter, final Set<Adapter> installed) {
        if (!installed.add(adapter)) return false;
        if (adapter instanceof SectionAdapter) {
            final SectionAdapter composite = (SectionAdapter) adapter;
            for (final Section section : composite.mSections) {
                if (!addTree(section.mAdapter, installed)) return false;
            }
        }
        return true;
    }

    private Type[] allocateTypes(final int count) {
        if (count < 1 || count > mUsedTypes.length)
            throw new IllegalArgumentException("Insufficient view type capacity");
        final Type[] types = new Type[count];
        int found = 0;
        for (int index = 0; index < mUsedTypes.length && found < count; index++) {
            if (!mUsedTypes[index]) types[found++] = new Type(index);
        }
        if (found < count) throw new IllegalArgumentException("Insufficient view type capacity");
        for (final Type type : types) mUsedTypes[type.mIndex] = true;
        return types;
    }

    @Override
    public void registerDataSetObserver(final DataSetObserver observer) {
        if (mObservers == 0) getCount();
        super.registerDataSetObserver(observer);
        mObservers++;
        if (mObservers == 1) {
            for (final Section section : mSections) section.observe();
        }
    }

    @Override
    public void unregisterDataSetObserver(final DataSetObserver observer) {
        super.unregisterDataSetObserver(observer);
        mObservers--;
        if (mObservers == 0) {
            for (final Section section : mSections)
                section.mAdapter.unregisterDataSetObserver(section);
        }
    }

    @Override
    public int getCount() {
        return offsetOf(null);
    }

    private int offsetOf(final Section target) {
        final long offset = rowCountBefore(target);
        if (offset > Integer.MAX_VALUE) throw new IllegalStateException("Too many combined rows");
        return (int) offset;
    }

    private static long rowCount(final Adapter adapter) {
        if (adapter instanceof SectionAdapter)
            return ((SectionAdapter) adapter).rowCountBefore(null);
        return adapter.getCount();
    }

    private long rowCountBefore(final Section target) {
        long offset = 0;
        for (final Section section : mSections) {
            if (section == target) break;
            offset += rowCount(section.mAdapter);
        }
        return offset;
    }

    private boolean consumePendingRefresh() {
        if (rowCountBefore(null) > Integer.MAX_VALUE) {
            mNeedsFullRefresh = true;
            throw new IllegalStateException("Too many combined rows");
        }
        final boolean refresh = mNeedsFullRefresh;
        mNeedsFullRefresh = false;
        return refresh;
    }

    private Section sectionAt(final int position) {
        if (position < 0) throw new IndexOutOfBoundsException();
        int local = position;
        for (final Section section : mSections) {
            final int count = section.mAdapter.getCount();
            if (local < count) return section;
            local -= count;
        }
        throw new IndexOutOfBoundsException();
    }

    @Override
    public Object getItem(final int position) {
        final Section section = sectionAt(position);
        return section.mAdapter.getItem(position - offsetOf(section));
    }

    @Override
    public long getItemId(final int position) {
        final Section section = sectionAt(position);
        return section.mAdapter.getItemId(position - offsetOf(section));
    }

    @Override
    public boolean hasStableIds() {
        return mSharedStableIds;
    }

    @Override
    public int getViewTypeCount() {
        return mUsedTypes.length;
    }

    @Override
    public int getItemViewType(final int position) {
        final Section section = sectionAt(position);
        final int local = position - offsetOf(section);
        final int type = section.mAdapter.getItemViewType(local);
        return type < 0 ? type : section.mTypes[type].mIndex;
    }

    @Override
    public boolean areAllItemsEnabled() {
        for (final Section section : mSections) {
            final Adapter adapter = section.mAdapter;
            if (adapter instanceof ListAdapter && !((ListAdapter) adapter).areAllItemsEnabled())
                return false;
        }
        return true;
    }

    @Override
    public boolean isEnabled(final int position) {
        final Section section = sectionAt(position);
        final Adapter adapter = section.mAdapter;
        if (!(adapter instanceof ListAdapter)) return true;
        return ((ListAdapter) adapter).isEnabled(position - offsetOf(section));
    }

    @Override
    public View getView(final int position, final View view, final ViewGroup parent) {
        return getView(position, view, parent, null);
    }

    @Override
    public View getView(
            final int position, final View view, final ViewGroup parent, final Object payload) {
        final Section section = sectionAt(position);
        final int local = position - offsetOf(section);
        final Adapter adapter = section.mAdapter;
        final int localType = adapter.getItemViewType(local);
        final Type type = localType < 0 ? null : section.mTypes[localType];
        final View recycled = type != null && mBindings.get(view) == type ? view : null;
        final View bound;
        if (payload != null && recycled != null && adapter instanceof IncrementalAdapter) {
            bound = ((IncrementalAdapter) adapter).getView(local, recycled, parent, payload);
        } else {
            bound = adapter.getView(local, recycled, parent);
        }
        mBindings.put(bound, type);
        return bound;
    }

    private static final class Type {
        private final int mIndex;

        private Type(final int index) {
            mIndex = index;
        }
    }

    private static final class Section extends ItemUpdateObserver {
        private final SectionAdapter mParent;
        private final Adapter mAdapter;
        private final Type[] mTypes;
        private int mPreviousCount;

        private Section(final SectionAdapter parent, final Adapter adapter, final Type[] types) {
            mParent = parent;
            mAdapter = adapter;
            mTypes = types;
        }

        private void observe() {
            mPreviousCount = mAdapter.getCount();
            mAdapter.registerDataSetObserver(this);
        }

        @Override
        public void onChanged() {
            mPreviousCount = mAdapter.getCount();
            mParent.consumePendingRefresh();
            mParent.notifyDataSetChanged();
        }

        @Override
        public void onInvalidated() {
            onChanged();
        }

        @Override
        void onItemsUpdated(final AdapterUpdate update) {
            final int previous = mPreviousCount;
            mPreviousCount = mAdapter.getCount();
            if ((update.changesStructure() || mParent.mNeedsFullRefresh)
                    && mParent.consumePendingRefresh()) {
                mParent.notifyDataSetChanged();
                return;
            }
            final int offset = mParent.offsetOf(this);
            mParent.dispatchUpdate(new SectionUpdate(offset, previous, mPreviousCount, update));
        }
    }

    private static final class SectionUpdate implements AdapterUpdate {
        private final int mStart;
        private final int mPrevious;
        private final int mNext;
        private final AdapterUpdate mChild;

        private SectionUpdate(
                final int start, final int previous, final int next, final AdapterUpdate update) {
            mStart = start;
            mPrevious = previous;
            mNext = next;
            mChild = update;
        }

        @Override
        public boolean changesStructure() {
            return mChild.changesStructure();
        }

        @Override
        public int mapPosition(final int previous) {
            final int local = previous - mStart;
            if (local < 0) return previous;
            if (local >= mPrevious) return previous + (mNext - mPrevious);
            final int next = mChild.mapPosition(local);
            return next < 0 ? next : mStart + next;
        }

        @Override
        public Object payloadAt(final int position) {
            final int local = position - mStart;
            if (local < 0 || local >= mNext) return UNCHANGED;
            return mChild.payloadAt(local);
        }
    }
}
