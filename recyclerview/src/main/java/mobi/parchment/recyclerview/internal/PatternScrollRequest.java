// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import android.graphics.PointF;
import android.view.View;
import androidx.annotation.RestrictTo;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;
import mobi.parchment.widget.adapterview.ScrollCompletion;

/**
 * Tracks a single smooth scroller through its final {@link RecyclerView} deceleration with an
 * injectable {@link MainThreadPoster} (zero static {@code Handler} fields).
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternScrollRequest extends RecyclerView.AdapterDataObserver
        implements Runnable {

    /** Callback contract supplied by {@code PatternLayoutManager}. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface Host {
        /**
         * Returns the owning {@link RecyclerView.LayoutManager}.
         *
         * @return layout manager
         */
        RecyclerView.LayoutManager layoutManager();

        /**
         * Returns the absolute pixel distance from the current scroll offset to {@code position}.
         *
         * @param position target adapter position
         * @return nonnegative distance in pixels
         */
        long distanceToTileStart(int position);

        /**
         * Returns the clamped scroll offset reached after applying {@code delta} pixels.
         *
         * @param delta signed scroll delta in pixels
         * @return clamped content offset
         */
        long scrollDestination(int delta);

        /**
         * Returns the signed snap delta in pixels for {@code position}.
         *
         * @param position target adapter position
         * @return signed snap delta in pixels
         */
        long snapDistance(int position);

        /**
         * Returns whether a pattern snap helper is currently attached to the host.
         *
         * @return {@code true} when pattern snapping is active
         */
        boolean hasSnapHelper();

        /**
         * Notifies the host that {@code request} has reached a terminal outcome.
         *
         * @param request completed scroll request
         */
        void onScrollRequestFinished(PatternScrollRequest request);
    }

    private final Host mLayout;
    private final RecyclerView mHost;
    private final RecyclerView.Adapter<?> mAdapter;
    private final ScrollCompletion mCompletion;
    private final MainThreadPoster mPoster;
    private int mPosition;
    private Scroller mScroller;
    private boolean mFound;
    private long mDestination;
    private ScrollCompletion.Outcome mOutcome;

    /**
     * Creates a smooth-scroll request using the provided main-thread poster.
     *
     * @param layout layout manager callback host
     * @param host attached RecyclerView
     * @param position initial target adapter position
     * @param completion completion callback
     * @param poster main-thread poster used to deliver terminal outcomes
     */
    public PatternScrollRequest(
            final Host layout,
            final RecyclerView host,
            final int position,
            final ScrollCompletion completion,
            final MainThreadPoster poster) {
        mLayout = layout;
        mHost = host;
        mAdapter = host.getAdapter();
        mPosition = position;
        mCompletion = completion;
        mPoster = poster;
    }

    /** Registers adapter observation and starts smooth scrolling toward the target position. */
    public void start() {
        mAdapter.registerAdapterDataObserver(this);
        seek();
    }

    private void seek() {
        if (mOutcome != null) return;
        mFound = false;
        mScroller = new Scroller(this);
        mScroller.setTargetPosition(mPosition);
        mLayout.layoutManager().startSmoothScroll(mScroller);
    }

    /**
     * Returns whether {@code scroller} was created by this request.
     *
     * @param scroller active smooth scroller
     * @return {@code true} if owned by this request
     */
    public boolean owns(final RecyclerView.SmoothScroller scroller) {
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

    /**
     * Processes a host scroll-state change for this in-flight request.
     *
     * @param state new {@link RecyclerView} scroll state
     */
    public void stateChanged(final int state) {
        if (state == RecyclerView.SCROLL_STATE_DRAGGING) {
            finish(ScrollCompletion.Outcome.INTERRUPTED);
        }
        if (state == RecyclerView.SCROLL_STATE_IDLE && mFound) settle();
    }

    private void stopped(final Scroller scroller) {
        if (scroller != mScroller || mOutcome != null) return;
        if (!mFound) finish(ScrollCompletion.Outcome.INTERRUPTED);
        else if (mHost.getScrollState() == RecyclerView.SCROLL_STATE_IDLE) settle();
    }

    private void settle() {
        final long current = mLayout.scrollDestination(0);
        boolean reached = mDestination == current;
        if (!reached
                && mLayout.hasSnapHelper()
                && mPosition >= 0
                && mPosition < mLayout.layoutManager().getItemCount()) {
            final long snapped =
                    mLayout.scrollDestination(clampDelta(mLayout.snapDistance(mPosition)));
            reached = current == snapped;
        }
        finish(reached ? ScrollCompletion.Outcome.COMPLETED : ScrollCompletion.Outcome.INTERRUPTED);
    }

    private static int clampDelta(final long distance) {
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, distance));
    }

    /**
     * Completes this request once with {@code outcome} and schedules callback delivery.
     *
     * @param outcome terminal scroll outcome
     */
    public void finish(final ScrollCompletion.Outcome outcome) {
        if (mOutcome != null) return;
        mOutcome = outcome;
        mLayout.onScrollRequestFinished(this);
        mAdapter.unregisterAdapterDataObserver(this);
        mPoster.post(this);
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
            if (direction == null || remaining == 0L) {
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
            final RecyclerView.LayoutManager layout = mRequest.mLayout.layoutManager();
            if (mRequest.mLayout.hasSnapHelper()) {
                final int position = layout.getPosition(target);
                final int delta = clampDelta(mRequest.mLayout.snapDistance(position));
                mRequest.mFound = true;
                mRequest.mDestination = mRequest.mLayout.scrollDestination(delta);
                final int time = calculateTimeForDeceleration(Math.abs(delta));
                if (time > 0) {
                    if (layout.canScrollVertically()) {
                        action.update(0, delta, time, mDecelerateInterpolator);
                    } else {
                        action.update(delta, 0, time, mDecelerateInterpolator);
                    }
                } else if (mRequest.mHost.getScrollState() != RecyclerView.SCROLL_STATE_IDLE) {
                    action.update(0, 0, 1, mDecelerateInterpolator);
                }
                return;
            }
            final int visibleAdjustment =
                    layout.canScrollVertically()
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
