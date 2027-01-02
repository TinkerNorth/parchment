// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.ViewGroup;

/** Compares the previous end to the last committed viewport before an append remaps its views. */
final class TailFollow<Cell> {
    private final LayoutManager<Cell> mLayout;
    private final LayoutHostPort mHost;
    private final ViewGroup mViewGroup;
    private final int mThreshold;
    private int mCount;
    private Long mLastId;
    private boolean mPending;

    TailFollow(final LayoutManager<Cell> layout, final int threshold) {
        mLayout = layout;
        mHost = layout.mHostPort;
        mViewGroup = layout.mViewGroup;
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
        return pending && (mHost == null || !mHost.hasSceneHost());
    }

    /**
     * Returns whether the viewport was idle and within the tail-follow threshold of the end before
     * an IME or container shrink reduced {@code previousViewportEnd}.
     */
    boolean isNearTailForViewportShrink(final int previousViewportEnd) {
        if (mHost != null && (mHost.hasSceneHost() || mHost.isUserActivelyScrolling())) {
            return false;
        }
        if (mLayout.isCircular() || mLayout.isSnapToPosition() || mLayout.getCellSpacing() < 0) {
            return false;
        }
        final int last = mLayout.getAdapterCount() - 1;
        if (last < 0 || mLayout.mCells.isEmpty()) return false;
        final int generation = mLayout.bindingGeneration();
        return withinThresholdAt(last, previousViewportEnd, generation)
                && generation == mLayout.bindingGeneration();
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
                || (mHost != null && mHost.hasSceneHost())
                || mLayout.isCircular()
                || mLayout.isSnapToPosition()
                || mLayout.getCellSpacing() < 0) return;
        final int generation = mLayout.bindingGeneration();
        if ((pending || withinThreshold(last, generation))
                && generation == mLayout.bindingGeneration()) {
            mPending = true;
            mViewGroup.requestLayout();
        }
    }

    private boolean withinThreshold(final int last, final int generation) {
        final int end =
                mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup)
                        - mLayout.getEndSizePadding();
        return withinThresholdAt(last, end, generation);
    }

    private boolean withinThresholdAt(final int last, final int end, final int generation) {
        if (mLayout.mCells.isEmpty()) return false;
        final Cell trailing = mLayout.mCells.get(mLayout.mCells.size() - 1);
        final int position = mLayout.getLastPositionInDrawnCell(trailing);
        if (position < 0 || position > last) return false;
        long distance = (long) mLayout.getCellEnd(trailing) - end;
        if (position < last && distance <= mThreshold) {
            final int spacing = mLayout.getCellSpacing();
            final int fixed = mLayout.tailFixedItemExtent();
            if (fixed > 0 && fixed == mLayout.getCellSize(trailing)) {
                return distance + (last - (long) position) * (fixed + (long) spacing) <= mThreshold;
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
        final int hint = mLayout.tailHintedItemExtent(position);
        if (hint > 0) return hint;
        return measure(position);
    }

    int measure(final int position) {
        final int generation = mLayout.bindingGeneration();
        mLayout.mAdapterViewManager.beginSceneBindings();
        try {
            final int extent = mLayout.mPassive.measureScene(position, false);
            return generation == mLayout.bindingGeneration() ? extent : -1;
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            return -1;
        } finally {
            mLayout.mAdapterViewManager.endSceneBindings();
        }
    }
}
