// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import java.util.Map;

/** Tracks the selected adapter position and notifies {@link OnSelectedListener} when drawn. */
public class SelectedPositionManager {
    private final OnSelectedListener mOnSelectedListener;

    private int mSelectedPosition;
    private boolean mItemSelectedListenerCalled = false;

    /**
     * Creates a selected-position tracker.
     *
     * @param onSelectedListener callback notified when the selected child view becomes available
     */
    public SelectedPositionManager(final OnSelectedListener onSelectedListener) {
        mOnSelectedListener = onSelectedListener;
        mSelectedPosition = -1;
    }

    /**
     * Updates the selected adapter position.
     *
     * @param position adapter position to select
     * @return {@code true} if the selected position changed
     */
    public boolean setSelectedPosition(final int position) {
        return setSelectedPosition(position, false);
    }

    boolean setSelectedPosition(final int position, final boolean identityChanged) {
        if (mSelectedPosition == position && !identityChanged) return false;
        mSelectedPosition = position;
        mItemSelectedListenerCalled = false;
        return true;
    }

    /** Clears the current selection and notifies the listener with {@code null}. */
    public void setSelectNothing() {
        mSelectedPosition = -1;
        if (mOnSelectedListener != null) mOnSelectedListener.onSelected(null);
    }

    /**
     * Dispatches the selection callback once the currently selected position appears among drawn
     * views.
     *
     * @param positions map from drawn child views to their adapter positions
     */
    public void onViewsDrawn(final Map<View, Integer> positions) {
        if (mSelectedPosition < 0 || mItemSelectedListenerCalled) {
            return;
        }

        View selectedView = null;
        for (final Map.Entry<View, Integer> entry : positions.entrySet()) {
            final Integer drawnPosition = entry.getValue();
            if (drawnPosition != null && drawnPosition.intValue() == mSelectedPosition) {
                selectedView = entry.getKey();
                break;
            }
        }

        if (selectedView == null) {
            return;
        }

        if (mOnSelectedListener != null) {
            mOnSelectedListener.onSelected(selectedView);
        }
        mItemSelectedListenerCalled = true;
    }

    void onViewsDrawn(final LayoutManager<?> layout) {
        if (mSelectedPosition < 0 || mItemSelectedListenerCalled) {
            return;
        }
        final View selectedView = layout.getViewForPosition(mSelectedPosition);
        if (selectedView == null) {
            return;
        }
        if (mOnSelectedListener != null) {
            mOnSelectedListener.onSelected(selectedView);
        }
        mItemSelectedListenerCalled = true;
    }

    /**
     * Returns the currently selected adapter position.
     *
     * @return selected adapter position, or {@code -1} when nothing is selected
     */
    public int getSelectedPosition() {
        return mSelectedPosition;
    }
}
