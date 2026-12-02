// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import java.util.Map;

public class SelectedPositionManager {
    private final OnSelectedListener mOnSelectedListener;

    private int mSelectedPosition;
    private boolean mItemSelectedListenerCalled = false;

    public SelectedPositionManager(final OnSelectedListener onSelectedListener) {
        mOnSelectedListener = onSelectedListener;
        mSelectedPosition = -1;
    }

    public boolean setSelectedPosition(final int position) {
        return setSelectedPosition(position, false);
    }

    boolean setSelectedPosition(final int position, final boolean identityChanged) {
        if (mSelectedPosition == position && !identityChanged) return false;
        mSelectedPosition = position;
        mItemSelectedListenerCalled = false;
        return true;
    }

    public void setSelectNothing() {
        mSelectedPosition = -1;
        if (mOnSelectedListener != null) mOnSelectedListener.onSelected(null);
    }

    public void onViewsDrawn(final Map<View, Integer> positions) {
        if (mSelectedPosition < 0 || mItemSelectedListenerCalled) return;

        View selectedView = null;
        for (final View view : positions.keySet())
            if (mSelectedPosition == positions.get(view)) {
                selectedView = view;
                break;
            }

        if (selectedView == null) return;

        if (mOnSelectedListener != null) mOnSelectedListener.onSelected(selectedView);
        mItemSelectedListenerCalled = true;
    }

    public int getSelectedPosition() {
        return mSelectedPosition;
    }
}
