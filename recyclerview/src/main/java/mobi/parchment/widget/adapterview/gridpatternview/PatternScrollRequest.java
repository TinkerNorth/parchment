// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.PointF;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;
import mobi.parchment.widget.adapterview.ScrollCompletion;

/** Tracks a single smooth scroller through its final RecyclerView deceleration. */
final class PatternScrollRequest extends RecyclerView.AdapterDataObserver implements Runnable {
    private final PatternLayoutManager mLayout;
    private final RecyclerView mHost;
    private final RecyclerView.Adapter<?> mAdapter;
    private final ScrollCompletion mCompletion;
    private int mPosition;
    private Scroller mScroller;
    private boolean mFound;
    private long mDestination;
    private ScrollCompletion.Outcome mOutcome;

    PatternScrollRequest(
            final PatternLayoutManager layout,
            final RecyclerView host,
            final int position,
            final ScrollCompletion completion) {
        mLayout = layout;
        mHost = host;
        mAdapter = host.getAdapter();
        mPosition = position;
        mCompletion = completion;
    }

    void start() {
        mAdapter.registerAdapterDataObserver(this);
        seek();
    }

    private void seek() {
        if (mOutcome != null) return;
        mFound = false;
        mScroller = new Scroller(this);
        mScroller.setTargetPosition(mPosition);
        mLayout.startSmoothScroll(mScroller);
    }

    boolean owns(final RecyclerView.SmoothScroller scroller) {
        return scroller == mScroller;
    }

    @Override
    public void onItemRangeInserted(final int start, final int count) {
        retarget(start <= mPosition ? mPosition + count : mPosition);
    }

    @Override
    public void onItemRangeRemoved(final int start, final int count) {
        if (mPosition >= start && mPosition - start < count) remove();
        else retarget(mPosition >= start ? mPosition - count : mPosition);
    }

    @Override
    public void onItemRangeMoved(final int from, final int to, final int count) {
        if (mPosition >= from && mPosition - from < count) retarget(to + mPosition - from);
        else {
            final int afterRemoval = mPosition < from ? mPosition : mPosition - count;
            retarget(afterRemoval < to ? afterRemoval : afterRemoval + count);
        }
    }

    @Override
    public void onChanged() {
        if (mPosition >= mAdapter.getItemCount()) remove();
        else retarget(mPosition);
    }

    private void remove() {
        finish(ScrollCompletion.Outcome.TARGET_REMOVED);
        mHost.stopScroll();
    }

    private void retarget(final int position) {
        mPosition = position;
        seek();
    }

    void stateChanged(final int state) {
        if (state == RecyclerView.SCROLL_STATE_DRAGGING)
            finish(ScrollCompletion.Outcome.INTERRUPTED);
        if (state == RecyclerView.SCROLL_STATE_IDLE && mFound) settle();
    }

    private void stopped(final Scroller scroller) {
        if (scroller != mScroller || mOutcome != null) return;
        if (!mFound) finish(ScrollCompletion.Outcome.INTERRUPTED);
        else if (mHost.getScrollState() == RecyclerView.SCROLL_STATE_IDLE) settle();
    }

    private void settle() {
        final boolean reached = mDestination == mLayout.scrollDestination(0);
        finish(reached ? ScrollCompletion.Outcome.COMPLETED : ScrollCompletion.Outcome.INTERRUPTED);
    }

    void finish(final ScrollCompletion.Outcome outcome) {
        if (mOutcome != null) return;
        mOutcome = outcome;
        mLayout.finished(this);
        mAdapter.unregisterAdapterDataObserver(this);
        new Handler(Looper.getMainLooper()).post(this);
    }

    @Override
    public void run() {
        mCompletion.onFinished(mOutcome);
    }

    private static final class Scroller extends LinearSmoothScroller {
        private static final int MAX_INTERIM_PIXELS = 10_000;
        private final PatternScrollRequest mRequest;

        Scroller(final PatternScrollRequest request) {
            super(request.mHost.getContext());
            mRequest = request;
        }

        @Override
        protected void updateActionForInterimTarget(final Action action) {
            final int position = getTargetPosition();
            final PointF direction = computeScrollVectorForPosition(position);
            final long remaining = mRequest.mLayout.distanceToTileStart(position);
            if (direction == null || remaining == 0) {
                super.updateActionForInterimTarget(action);
                return;
            }
            final int step = (int) Math.min(MAX_INTERIM_PIXELS, remaining);
            mTargetVector = direction;
            mInterimTargetDx = Math.round(direction.x * step);
            mInterimTargetDy = Math.round(direction.y * step);
            action.update(
                    mInterimTargetDx,
                    mInterimTargetDy,
                    calculateTimeForScrolling(step),
                    mLinearInterpolator);
        }

        @Override
        protected void onTargetFound(
                final View target, final RecyclerView.State state, final Action action) {
            final int visibleAdjustment =
                    mRequest.mLayout.canScrollVertically()
                            ? calculateDyToMakeVisible(target, getVerticalSnapPreference())
                            : calculateDxToMakeVisible(target, getHorizontalSnapPreference());
            mRequest.mFound = true;
            mRequest.mDestination = mRequest.mLayout.scrollDestination(-visibleAdjustment);
            super.onTargetFound(target, state, action);
        }

        @Override
        protected void onStop() {
            super.onStop();
            mRequest.stopped(this);
        }
    }
}
