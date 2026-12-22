// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;

final class ListRowMeasurement {
    private final AbstractAdapterView<?, ?> mHost;
    private final LayoutManager<?> mLayout;
    private final AdapterViewManager mViews;
    private int mIndex = -1;
    private long mMinimum;
    private boolean mResolving;
    private boolean mPending;

    ListRowMeasurement(final AbstractAdapterView<?, ?> host) {
        mHost = host;
        mLayout = host.sceneLayout();
        mViews = mLayout.getAdapterViewManager();
    }

    boolean needsDirection(final View row) {
        return (mHost.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                        || row.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL)
                && !row.canResolveLayoutDirection();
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
        final int generation = mLayout.bindingGeneration();
        final int direction = mHost.getLayoutDirection();
        final View row = mViews.getView(mHost, position, width, height, true);
        if (!needsDirection(row)) return row;
        final AdapterViewManager.Entry entry = mViews.beginRowMeasurement(row);
        final boolean previous = mResolving;
        mResolving = false;
        boolean complete = false;
        try {
            checkBinding(generation, direction);
            if (row.isAttachedToWindow() && row.getLayoutDirection() != direction) {
                mHost.finishDetachedView(row);
                checkBinding(generation, direction);
            }
            final boolean probe = index < 0 || minimum > 0;
            if (probe) {
                measureProbe(row, width, height, generation, direction);
                checkBinding(generation, direction);
            }
            if (index >= 0 && (!probe || mLayout.getViewSize(row) >= minimum)) {
                LayoutManager.prepareNestedCollectionViewForReattach(row);
                checkBinding(generation, direction);
                mLayout.attachViewportView(row, position, index);
                checkBinding(generation, direction);
                mResolving = !row.isLayoutDirectionResolved();
                if (probe && mResolving) {
                    try {
                        row.setLayoutDirection(direction);
                    } finally {
                        row.setLayoutDirection(View.LAYOUT_DIRECTION_INHERIT);
                    }
                    checkBinding(generation, direction);
                }
                mViews.measureAfterAttachment(row, width, height);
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

    private void measureProbe(
            final View row,
            final int width,
            final int height,
            final int generation,
            final int direction) {
        final boolean temporary = !row.isAttachedToWindow();
        try {
            if (temporary) {
                row.setLayoutDirection(direction);
                checkBinding(generation, direction);
            }
            mViews.measureAfterAttachment(row, width, height);
        } finally {
            if (temporary && row.getLayoutDirection() == direction) {
                row.setLayoutDirection(View.LAYOUT_DIRECTION_INHERIT);
            }
        }
    }

    private void checkBinding(final int generation, final int direction) {
        if (generation != mLayout.bindingGeneration() || direction != mHost.getLayoutDirection()) {
            throw new AdapterViewManager.StaleSceneBinding();
        }
    }
}
