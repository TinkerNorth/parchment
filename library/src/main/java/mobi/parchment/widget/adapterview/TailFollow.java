// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.widget.Adapter;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;

/** Compares the previous end to the last committed viewport before an append remaps its views. */
final class TailFollow<Cell> {
    private final LayoutManager<Cell> mLayout;
    private final AbstractAdapterView<?, ?> mHost;
    private final int mThreshold;
    private int mCount;
    private Long mLastId;
    private boolean mPending;

    TailFollow(final LayoutManager<Cell> layout, final int threshold) {
        mLayout = layout;
        mHost = (AbstractAdapterView<?, ?>) layout.mViewGroup;
        mThreshold = threshold;
        reset();
    }

    void reset() {
        mCount = mLayout.getAdapterCount();
        mLastId = mLayout.stableIdAt(mCount - 1);
        mPending = false;
    }

    boolean consume() {
        final boolean pending = mPending;
        mPending = false;
        return pending && !mHost.hasSceneHost();
    }

    void onChanged(final AdapterUpdate update, final boolean touching) {
        final int last = mCount - 1;
        final int count = mLayout.getAdapterCount();
        final boolean appended =
                count > mCount
                        && last >= 0
                        && (update == null
                                ? mLastId != null && mLastId.equals(mLayout.stableIdAt(last))
                                : update.mapPosition(last) == last);
        final boolean pending = mPending;
        reset();
        if (!appended
                || touching
                || mHost.hasSceneHost()
                || mLayout.isCircular()
                || mLayout.isSnapToPosition()
                || mLayout.getCellSpacing() < 0) return;
        final int generation = mLayout.bindingGeneration();
        if ((pending || withinThreshold(last, generation))
                && generation == mLayout.bindingGeneration()) {
            mPending = true;
            mHost.requestLayout();
        }
    }

    private boolean withinThreshold(final int last, final int generation) {
        if (mLayout.mCells.isEmpty()) return false;
        final Cell trailing = mLayout.mCells.get(mLayout.mCells.size() - 1);
        final int position = mLayout.getLastPositionInDrawnCell(trailing);
        if (position < 0 || position > last) return false;
        final int end =
                mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mHost)
                        - mLayout.getEndSizePadding();
        long distance = (long) mLayout.getCellEnd(trailing) - end;
        if (position < last && distance <= mThreshold) {
            final Adapter adapter = mHost.getAdapter();
            final int spacing = mLayout.getCellSpacing();
            if (adapter instanceof FixedItemExtentProvider) {
                final int fixed =
                        ((FixedItemExtentProvider) adapter)
                                .getFixedItemExtent(mHost, mLayout.isVerticalScroll());
                if (fixed > 0 && fixed == mLayout.getCellSize(trailing))
                    return distance + (last - (long) position) * (fixed + (long) spacing)
                            <= mThreshold;
            }
            for (int row = position + 1; row <= last && distance <= mThreshold; row++) {
                final int extent = extent(row);
                if (extent < 0 || generation != mLayout.bindingGeneration()) return false;
                distance += (long) extent + spacing;
            }
        }
        return distance <= mThreshold;
    }

    private int extent(final int position) {
        final Adapter adapter = mHost.getAdapter();
        if (adapter instanceof ItemExtentProvider) {
            final int hint =
                    ((ItemExtentProvider) adapter)
                            .getItemExtent(position, mHost, mLayout.isVerticalScroll());
            if (hint > 0) return hint;
        }
        return measure(position);
    }

    int measure(final int position) {
        final int generation = mLayout.bindingGeneration();
        mLayout.mAdapterViewManager.beginSceneBindings();
        try {
            final int extent = mLayout.measureScene(position);
            return generation == mLayout.bindingGeneration() ? extent : -1;
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            return -1;
        } finally {
            mLayout.mAdapterViewManager.endSceneBindings();
        }
    }
}
