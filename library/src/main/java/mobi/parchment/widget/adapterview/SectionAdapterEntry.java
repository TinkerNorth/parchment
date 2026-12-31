// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.ViewGroup;
import android.widget.Adapter;

/**
 * Per-child entry and {@link ItemUpdateObserver} for {@link SectionAdapter}. Keeps zero subpackage
 * imports by delegating extent-provider inspection through {@link SectionAdapter}.
 */
final class SectionAdapterEntry extends ItemUpdateObserver {

    static final class Type {
        final int mIndex;
        final Type mWarmedTarget;

        Type(final int index) {
            this(index, null);
        }

        Type(final int index, final Type warmedTarget) {
            mIndex = index;
            mWarmedTarget = warmedTarget;
        }
    }

    final SectionAdapter mParent;
    final Adapter mAdapter;
    final Type[] mTypes;
    final int mKey;
    boolean mExpanded = true;
    SectionAdapter.CollapseMode mCollapseMode = SectionAdapter.CollapseMode.HIDE_ALL;
    int mPreviousCount;
    long mStart;
    private int mExtentCount;
    private long mChildGeneration;
    private int mFixedExtent;

    SectionAdapterEntry(
            final SectionAdapter parent, final Adapter adapter, final Type[] types, final int key) {
        mParent = parent;
        mAdapter = adapter;
        mTypes = types;
        mKey = key;
    }

    int visibleCountFor(final int rawCount) {
        if (mExpanded || rawCount <= 0) return rawCount;
        return mCollapseMode == SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER ? 1 : 0;
    }

    long visibleCountFor(final long rawCount) {
        if (mExpanded || rawCount <= 0L) return rawCount;
        return mCollapseMode == SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER ? 1L : 0L;
    }

    int lookupRevision() {
        return mAdapter instanceof IncrementalAdapter
                ? ((IncrementalAdapter) mAdapter).updateRevision()
                : liveVisibleCount();
    }

    int liveVisibleCount() {
        return visibleCountFor(mAdapter.getCount());
    }

    long liveVisibleRowCount() {
        return visibleCountFor(SectionAdapter.rowCount(mAdapter));
    }

    Type typeAt(final int local) {
        final int type = mAdapter.getItemViewType(local);
        return type < 0 ? null : mTypes[type];
    }

    int fixedExtent(final ViewGroup viewport, final boolean vertical) {
        return SectionAdapter.fixedExtentOf(mAdapter, viewport, vertical);
    }

    int itemExtent(final int local, final ViewGroup viewport, final boolean vertical) {
        return SectionAdapter.itemExtentOf(mAdapter, local, viewport, vertical);
    }

    boolean refreshExtentGeneration(
            final ViewGroup viewport,
            final boolean vertical,
            final SectionAdapter.Topology topology) {
        final int count = liveVisibleCount();
        if (!topology.isCurrent()) return false;
        final long generation = SectionAdapter.extentGenerationOf(mAdapter, viewport, vertical);
        if (!topology.isCurrent()) return false;
        final int fixed =
                viewport == null || count == 0 || mAdapter instanceof SectionAdapter
                        ? mFixedExtent
                        : fixedExtent(viewport, vertical);
        if (!topology.isCurrent()) return false;
        final boolean changed =
                count != mExtentCount || generation != mChildGeneration || fixed != mFixedExtent;
        mExtentCount = count;
        mChildGeneration = generation;
        mFixedExtent = fixed;
        return changed;
    }

    long extentPrefix(
            final int end,
            final ViewGroup viewport,
            final boolean vertical,
            final SectionAdapter.Topology topology) {
        return SectionAdapter.extentPrefixOf(mAdapter, end, viewport, vertical, topology);
    }

    int localPosition(final int position) {
        return (int) (position - mStart);
    }

    long observedCount() {
        if (mAdapter instanceof SectionAdapter) {
            return visibleCountFor(SectionAdapter.rowCount(mAdapter));
        }
        return mPreviousCount;
    }

    void reconcileCount() {
        final int current = liveVisibleCount();
        if (current == mPreviousCount) return;
        mPreviousCount = current;
        mParent.invalidateIndex();
    }

    void observe() {
        reconcileCount();
        mAdapter.registerDataSetObserver(this);
    }

    @Override
    public void onChanged() {
        final int previous = mPreviousCount;
        reconcileCount();
        if (!mExpanded && previous == 0 && mPreviousCount == 0) {
            if (mParent.needsFullRefresh() && mParent.consumePendingRefresh()) {
                mParent.notifyDataSetChanged();
            }
            return;
        }
        mParent.consumePendingRefresh();
        mParent.notifyDataSetChanged();
    }

    @Override
    public void onInvalidated() {
        onChanged();
    }

    @Override
    void onItemsUpdated(final AdapterUpdate update) {
        if (update == null) {
            onChanged();
            return;
        }
        final int previous = mPreviousCount;
        reconcileCount();
        if (previous == mPreviousCount && update.changesStructure()) mParent.invalidateIndex();
        if ((update.changesStructure() || mParent.needsFullRefresh())
                && mParent.consumePendingRefresh()) {
            mParent.notifyDataSetChanged();
            return;
        }
        if (!mExpanded) {
            final int next = mPreviousCount;
            if (mCollapseMode == SectionAdapter.CollapseMode.HIDE_ALL
                    || (previous == 0 && next == 0)) {
                return;
            }
            final int offset = mParent.offsetOf(this);
            if (previous == 0 && next == 1) {
                mParent.notifyItemRangeInserted(offset, 1);
                return;
            }
            if (previous == 1 && next == 0) {
                mParent.notifyItemRangeRemoved(offset, 1);
                return;
            }
            if (!update.changesStructure()) {
                if (update.changedStart() == 0 && update.changedEnd() > 0) {
                    mParent.notifyItemRangeChanged(offset, 1, update.payloadAt(0));
                }
                return;
            }
            if (update.mapPosition(0) != 0) {
                mParent.dispatchUpdate(new SectionAdapterUpdates.HeaderReplacedUpdate(offset));
            } else if (update.payloadAt(0) != AdapterUpdate.UNCHANGED) {
                mParent.notifyItemRangeChanged(offset, 1, update.payloadAt(0));
            }
            return;
        }
        final int offset = mParent.offsetOf(this);
        mParent.dispatchUpdate(
                new SectionAdapterUpdates.SectionUpdate(offset, previous, mPreviousCount, update));
    }
}
