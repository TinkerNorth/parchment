// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

final class NestedDrag {
    private final AbstractAdapterView<?, ?> mView;
    private final boolean mVertical;
    private final int[] mConsumed = new int[2];
    private final int[] mOffset = new int[2];
    private int mWindowX;
    private int mWindowY;

    NestedDrag(final AbstractAdapterView<?, ?> view, final boolean vertical) {
        mView = view;
        mVertical = vertical;
    }

    void start() {
        mWindowX = 0;
        mWindowY = 0;
        mView.startNestedScroll(
                mVertical ? View.SCROLL_AXIS_VERTICAL : View.SCROLL_AXIS_HORIZONTAL);
    }

    boolean observe(final GestureDetector detector, final MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN || mWindowX == 0 && mWindowY == 0) {
            return detector.onTouchEvent(event);
        }
        final MotionEvent adjusted = MotionEvent.obtain(event);
        try {
            adjusted.offsetLocation(mWindowX, mWindowY);
            return detector.onTouchEvent(adjusted);
        } finally {
            adjusted.recycle();
        }
    }

    int afterPreScroll(final int distance) {
        mConsumed[0] = 0;
        mConsumed[1] = 0;
        mOffset[0] = 0;
        mOffset[1] = 0;
        mView.dispatchNestedPreScroll(
                mVertical ? 0 : distance, mVertical ? distance : 0, mConsumed, mOffset);
        accumulateOffset();
        return distance - mConsumed[mVertical ? 1 : 0];
    }

    void finishScroll(final int distance) {
        final int applied = mView.layoutNestedDrag();
        final int consumed =
                distance > 0
                        ? Math.max(0, Math.min(distance, applied))
                        : Math.min(0, Math.max(distance, applied));
        final int remainder = distance - consumed;
        mOffset[0] = 0;
        mOffset[1] = 0;
        mView.dispatchNestedScroll(
                mVertical ? 0 : consumed,
                mVertical ? consumed : 0,
                mVertical ? 0 : remainder,
                mVertical ? remainder : 0,
                mOffset);
        accumulateOffset();
    }

    private void accumulateOffset() {
        mWindowX += mOffset[0];
        mWindowY += mOffset[1];
    }

    boolean offerFling(final float velocityX, final float velocityY) {
        final float x = mVertical ? 0 : -velocityX;
        final float y = mVertical ? -velocityY : 0;
        if (mView.dispatchNestedPreFling(x, y)) return true;
        final float velocity = mVertical ? y : x;
        final int direction = Float.compare(velocity, 0);
        final boolean childCanFling = mView.canScrollInDirection(direction);
        mView.dispatchNestedFling(x, y, childCanFling);
        return !childCanFling;
    }
}
