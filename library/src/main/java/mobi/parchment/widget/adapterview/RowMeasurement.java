// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManager;

final class RowMeasurement {
    private final AbstractAdapterView<?, ?> mHost;
    private final LayoutManager<?> mLayout;
    private final AdapterViewManager mViews;
    private final boolean mGrid;
    private int mIndex = -1;
    private long mMinimum;
    private boolean mResolving;
    private boolean mPending;

    RowMeasurement(final AbstractAdapterView<?, ?> host) {
        mHost = host;
        mLayout = host.sceneLayout();
        mViews = mLayout.getAdapterViewManager();
        mGrid = mLayout.getClass() == GridLayoutManager.class;
    }

    boolean isGrid() {
        return mGrid;
    }

    boolean needsDirection(final View row) {
        return (mHost.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                        || row.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL)
                && !row.canResolveLayoutDirection();
    }

    boolean needsPassiveProbe(final View row) {
        return row.getParent() == null
                && !row.isAttachedToWindow()
                && mLayout.isPassive()
                && needsDirection(row);
    }

    void admit(final int index, final long minimum) {
        mIndex = index;
        mMinimum = minimum;
    }

    void endAdmission() {
        mIndex = -1;
    }

    boolean coalesceLayoutRequest() {
        if (!mResolving) return false;
        mPending = true;
        return true;
    }

    void finishPass() {
        if (!mPending) return;
        mPending = false;
        if (mHost.isLayoutRequested()) return;
        for (int index = 0; index < mHost.getChildCount(); index++) {
            if (mHost.getChildAt(index).isLayoutRequested()) {
                mHost.requestLayout();
                return;
            }
        }
    }

    View obtain(final int position, final int width, final int height) {
        final int index = mIndex;
        final long minimum = mMinimum;
        endAdmission();
        try {
            return obtain(position, width, height, index, minimum);
        } finally {
            if (mGrid && index >= 0) admit(index, minimum);
        }
    }

    private View obtain(
            final int position,
            final int width,
            final int height,
            final int index,
            final long minimum) {
        final int generation = mLayout.bindingGeneration();
        final int clears = mLayout.passiveClearCount();
        final int direction = mHost.getLayoutDirection();
        final View row = mViews.getView(mHost, position, width, height, true);
        if (!needsDirection(row)
                && direction == mHost.getLayoutDirection()
                && clears == mLayout.passiveClearCount()) return row;
        final AdapterViewManager.Entry entry = mViews.beginRowMeasurement(row);
        final boolean previous = mResolving;
        mResolving = false;
        boolean complete = false;
        try {
            checkBinding(generation, direction);
            if (clears != mLayout.passiveClearCount())
                throw new AdapterViewManager.StaleSceneBinding();
            if (row.isAttachedToWindow() && row.getLayoutDirection() != direction) {
                mHost.finishDetachedView(row);
                checkBinding(generation, direction);
            }
            final boolean probe = index < 0 || minimum > 0;
            if (probe) {
                measureProbe(entry, width, height, false);
                checkBinding(generation, direction);
                if (clears != mLayout.passiveClearCount())
                    throw new AdapterViewManager.StaleSceneBinding();
            }
            if (!mGrid && index >= 0 && (!probe || mLayout.getViewSize(row) >= minimum)) {
                LayoutManager.prepareNestedCollectionViewForReattach(row);
                checkBinding(generation, direction);
                mLayout.attachViewportView(row, position, index);
                checkBinding(generation, direction);
                measureEntering(row, width, height, probe);
                checkBinding(generation, direction);
            }
            complete = true;
            return row;
        } finally {
            mResolving = previous;
            try {
                if (!complete) mLayout.releaseSupersededViewportView(row);
            } finally {
                mViews.endRowMeasurement(entry);
            }
        }
    }

    void attachGridMember(
            final View view,
            final int position,
            final int index,
            final boolean probe,
            final boolean retained) {
        final int generation = mLayout.bindingGeneration();
        final int clears = mLayout.passiveClearCount();
        final int direction = mHost.getLayoutDirection();
        final boolean inherited = needsDirection(view);
        final AdapterViewManager.Entry entry = mViews.beginRowMeasurement(view);
        try {
            final int nested = LayoutManager.prepareNestedCollectionViewForReattach(view);
            checkViewport(generation, clears, direction);
            mLayout.attachViewportView(view, position, index);
            checkViewport(generation, clears, direction);
            final int width = mLayout.prefetchWidthMeasureSpec(position);
            final int height = mLayout.prefetchHeightMeasureSpec(position);
            final boolean resolve =
                    inherited
                            || (direction == View.LAYOUT_DIRECTION_RTL
                                    && !view.isLayoutDirectionResolved());
            if (retained && resolve) {
                measureAttachedProbe(view, width, height, true);
            } else {
                measureEntering(view, width, height, probe && resolve);
            }
            if (nested != LayoutManager.REATTACH_NONE && view.isLayoutRequested()) {
                checkViewport(generation, clears, direction);
                mViews.measureView(view, width, height);
            }
        } finally {
            mViews.endRowMeasurement(entry);
        }
        checkViewport(generation, clears, direction);
    }

    private void measureEntering(
            final View row, final int width, final int height, final boolean probe) {
        if (probe) {
            measureAttachedProbe(row, width, height, false);
            return;
        }
        final boolean previous = mResolving;
        mResolving = !row.isLayoutDirectionResolved();
        try {
            mViews.measureAfterAttachment(row, width, height);
        } finally {
            mResolving = previous;
        }
    }

    void measureAttachedProbe(
            final View row, final int width, final int height, final boolean retained) {
        final boolean previous = mResolving;
        mResolving = !row.isLayoutDirectionResolved();
        try {
            if (retained) {
                row.forceLayout();
                mViews.measureView(row, width, height);
                return;
            }
            if (mResolving) {
                final int generation = mLayout.bindingGeneration();
                final int clears = mLayout.passiveClearCount();
                final int direction = mHost.getLayoutDirection();
                try {
                    row.setLayoutDirection(direction);
                } finally {
                    row.setLayoutDirection(View.LAYOUT_DIRECTION_INHERIT);
                }
                checkBinding(generation, direction);
                if (clears != mLayout.passiveClearCount()) return;
            }
            mViews.measureAfterAttachment(row, width, height);
        } finally {
            mResolving = previous;
        }
    }

    void measureProbe(
            final AdapterViewManager.Entry entry,
            final int width,
            final int height,
            final boolean retained) {
        final View row = entry.mView;
        final boolean temporary = !row.isAttachedToWindow();
        final int generation = mLayout.bindingGeneration();
        final int direction = mHost.getLayoutDirection();
        final int clears = mLayout.passiveClearCount();
        try {
            if (temporary) {
                row.setLayoutDirection(direction);
                checkBinding(generation, direction);
            }
            if (clears != mLayout.passiveClearCount()) return;
            if (retained) mViews.measureEntry(entry, width, height);
            else mViews.measureAfterAttachment(row, width, height);
        } finally {
            if (temporary && row.getLayoutDirection() == direction) {
                row.setLayoutDirection(View.LAYOUT_DIRECTION_INHERIT);
            }
        }
        if (retained) checkBinding(generation, direction);
    }

    private void checkViewport(final int generation, final int clears, final int direction) {
        if (!mLayout.isViewportPassValid(generation, clears))
            throw new AdapterViewManager.StaleSceneBinding();
        checkDirection(direction);
    }

    private void checkBinding(final int generation, final int direction) {
        if (generation != mLayout.bindingGeneration())
            throw new AdapterViewManager.StaleSceneBinding();
        checkDirection(direction);
    }

    private void checkDirection(final int direction) {
        if (direction != mHost.getLayoutDirection()) {
            if (mLayout.isPassive()) {
                mLayout.reconfigureSceneGeometry();
                mHost.clearScene();
            }
            mLayout.postRequestLayout();
            throw new AdapterViewManager.StaleSceneBinding();
        }
    }
}
