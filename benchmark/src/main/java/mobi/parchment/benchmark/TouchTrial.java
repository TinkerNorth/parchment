// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import org.json.JSONException;
import org.json.JSONObject;

final class TouchTrial {
    static final int LEG_STEPS = 16;
    private static final int STEP_PX = 6;
    private static final int HOLD_MS = 250;
    private final Surface mTarget;
    private final Surface mSibling;
    private final ViewGroup mHost;
    private final boolean mReverse;
    private int mStart, mX, mY, mSiblingOffset, mParentOffset;
    private long mDown, mLastMove;
    private int mReleaseStep = -1;
    int mPrimeTravel, mParentTravel, mSiblingTravel;

    TouchTrial(final Surface target, final Surface sibling, final boolean reverse) {
        mTarget = target;
        mSibling = sibling;
        mReverse = reverse;
        mHost = sibling == null ? target.view() : nestedHost(target, sibling);
    }

    private static ViewGroup nestedHost(final Surface target, final Surface sibling) {
        final Context context = target.view().getContext();
        final ScrollView parent = new ScrollView(context);
        final LinearLayout feed = new LinearLayout(context);
        feed.setOrientation(LinearLayout.VERTICAL);
        feed.addView(sibling.view(), Cards.PAGE, Cards.BREADTH);
        feed.addView(target.view(), Cards.PAGE, Cards.BREADTH);
        parent.addView(feed);
        return parent;
    }

    ViewGroup view() {
        return mHost;
    }

    int height() {
        return mSibling == null ? Cards.BREADTH : Cards.BREADTH + Cards.BREADTH * 3 / 4;
    }

    void down() {
        mStart = mTarget.offset();
        mX = mHost.getWidth() - 4;
        mY = mSibling == null ? Cards.BREADTH / 4 : Cards.BREADTH + Cards.BREADTH / 4;
        if (mSibling != null) {
            mSiblingOffset = mSibling.offset();
            mParentOffset = mHost.getScrollY();
        }
        mDown = SystemClock.uptimeMillis();
        dispatch(MotionEvent.ACTION_DOWN);
    }

    void crossSlop() {
        final int slop = ViewConfiguration.get(mHost.getContext()).getScaledTouchSlop();
        move(-slop - STEP_PX);
    }

    void advance() {
        move(-STEP_PX);
    }

    void align() {
        final int length = Cards.COUNT * Cards.UNIT;
        mPrimeTravel = Math.floorMod(mTarget.offset() - mStart, length);
        if (mPrimeTravel <= 0 || mPrimeTravel >= mHost.getWidth())
            throw new IllegalStateException("Invalid drag priming distance " + mPrimeTravel);
        move(mPrimeTravel);
    }

    int step(final int step) {
        observeFeed();
        final int moves = mReverse ? LEG_STEPS * 2 : LEG_STEPS;
        if (step < moves) {
            move(step < LEG_STEPS ? -STEP_PX : STEP_PX);
        } else if (mReleaseStep < 0) {
            dispatch(MotionEvent.ACTION_MOVE);
            if (SystemClock.uptimeMillis() - mLastMove >= HOLD_MS) {
                dispatch(MotionEvent.ACTION_UP);
                mReleaseStep = step;
            }
        }
        return mReleaseStep < 0 ? step : mReleaseStep;
    }

    private void observeFeed() {
        if (mSibling == null) return;
        final int siblingOffset = mSibling.offset();
        final int parentOffset = mHost.getScrollY();
        mSiblingTravel += Math.abs(siblingOffset - mSiblingOffset);
        mParentTravel += Math.abs(parentOffset - mParentOffset);
        mSiblingOffset = siblingOffset;
        mParentOffset = parentOffset;
    }

    boolean released() {
        return mReleaseStep >= 0;
    }

    void report(final JSONObject result) throws JSONException {
        result.put("input_dispatch", "MotionEvent");
        result.put("prime_travel_px", mPrimeTravel);
        if (mSibling != null) {
            mSibling.checkGeometry();
            result.put("sibling_travel_px", mSiblingTravel);
            result.put("parent_travel_px", mParentTravel);
        }
    }

    private void move(final int distance) {
        mX += distance;
        mLastMove = SystemClock.uptimeMillis();
        dispatch(MotionEvent.ACTION_MOVE);
    }

    private void dispatch(final int action) {
        final MotionEvent event =
                MotionEvent.obtain(mDown, SystemClock.uptimeMillis(), action, mX, mY, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            if (!mHost.dispatchTouchEvent(event))
                throw new IllegalStateException("Touch event was rejected: " + action);
        } finally {
            event.recycle();
        }
    }
}
