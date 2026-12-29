// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Handler;
import android.os.Looper;

/**
 * Coordinates programmatic position and stable-ID seeks, completion delivery, and seek-step
 * advancement on behalf of {@link AdapterAnimator}.
 */
final class AdapterAnimatorSeekCoordinator {

    private final AdapterAnimator mAnimator;
    private int mScrollToPosition;
    private StableSeek mStableSeek;
    private long mItemCommand;
    private ScrollCompletion mCompletion;
    private boolean mPositionChanged;
    private Handler mCompletionHandler;

    AdapterAnimatorSeekCoordinator(final AdapterAnimator animator) {
        mAnimator = animator;
    }

    long currentCommand() {
        return mItemCommand;
    }

    boolean isCurrentCommand(final long command) {
        return command == mItemCommand;
    }

    int scrollToPosition() {
        return mScrollToPosition;
    }

    boolean hasPendingTargetRefresh() {
        return mPositionChanged || (mStableSeek != null && !mStableSeek.isCurrent());
    }

    boolean smoothScrollToPosition(final int position, final ScrollCompletion completion) {
        final long command = mItemCommand;
        final LayoutManagerBridge bridge = mAnimator.mLayoutManagerBridge;
        if (mAnimator.mState == AdapterAnimator.State.scrolling || !bridge.hasAScrollTarget()) {
            return false;
        }
        final int target = bridge.clampToAdapter(position);
        if (!isCurrentCommand(command)) return false;
        cancelItemSeek(ScrollCompletion.Outcome.REPLACED);
        mCompletion = completion;
        beginSeekTo(target);
        completePositionAtRest();
        return true;
    }

    boolean smoothScrollToItemId(
            final long id, final SnapAlignment alignment, final ScrollCompletion completion) {
        final long command = mItemCommand;
        final LayoutManagerBridge bridge = mAnimator.mLayoutManagerBridge;
        if (mAnimator.mState == AdapterAnimator.State.scrolling || !bridge.hasAScrollTarget()) {
            return false;
        }
        final StableSeek request = new StableSeek(bridge, id);
        if (!request.resolve() || !isCurrentCommand(command)) return false;
        cancelItemSeek(ScrollCompletion.Outcome.REPLACED);
        mCompletion = completion;
        mStableSeek = request;
        bridge.beginStableSeek(alignment);
        mAnimator.mKeepItemAlignment = true;
        aimAtStableSeek(request);
        return true;
    }

    void updateTrackedPosition(final AdapterUpdate update) {
        if (mCompletion == null || mStableSeek != null) return;
        final long command = mItemCommand;
        final int mapped =
                update == null ? mScrollToPosition : update.mapPosition(mScrollToPosition);
        final boolean removed =
                mapped < 0
                        || (update == null
                                && mapped >= mAnimator.mLayoutManagerBridge.adapterCount());
        if (!isCurrentCommand(command)) return;
        if (removed) {
            cancelItemSeek(ScrollCompletion.Outcome.TARGET_REMOVED);
        } else {
            mScrollToPosition = mapped;
            mAnimator.mItemTarget = mapped;
            mPositionChanged = true;
        }
        mAnimator.mFrameScheduler.requestAnimationFrame();
    }

    void cancelItemSeek(final ScrollCompletion.Outcome outcome) {
        mAnimator.clearCaughtMomentum();
        mItemCommand++;
        mAnimator.mKeepItemAlignment = false;
        mPositionChanged = false;
        final boolean tracked = mCompletion != null;
        finishRequest(outcome);
        final StableSeek request = mStableSeek;
        mStableSeek = null;
        if (request != null) mAnimator.mLayoutManagerBridge.clearStableSeekLine();
        if (request != null || tracked) mAnimator.resetMotion(0);
    }

    boolean handleFrameLaidOutBeforeStateSwitch() {
        if (mPositionChanged) {
            mPositionChanged = false;
            beginSeekTo(mScrollToPosition);
            completePositionAtRest();
            return true;
        }
        final StableSeek request = mStableSeek;
        if (request != null && !request.isCurrent()) {
            refreshStableSeek(request);
            return true;
        }
        return false;
    }

    void finishFrameLaidOutAfterStateSwitch() {
        if (mAnimator.mState == AdapterAnimator.State.notMoving && mStableSeek != null) {
            completeStableSeek();
        } else {
            completePositionAtRest();
        }
    }

    int clampSeekDisplacement(final int step) {
        final LayoutManagerBridge bridge = mAnimator.mLayoutManagerBridge;
        if (!bridge.hasAScrollTarget()) return 0;
        final int stepLimit = bridge.getSeekStepLimit(mAnimator.mViewGroup, mScrollToPosition);
        if (Math.abs(step) > Math.abs(stepLimit)) return stepLimit;
        return step;
    }

    void continueTheSeek() {
        final long command = mItemCommand;
        final LayoutManagerBridge bridge = mAnimator.mLayoutManagerBridge;
        final boolean hasTarget = bridge.hasAScrollTarget();
        if (!isCurrentCommand(command)) return;
        if (!hasTarget) {
            interruptUnreachedSeek();
            return;
        }

        final int target = bridge.clampToAdapter(mScrollToPosition);
        final boolean isDrawn = bridge.isPositionDrawn(target);
        if (!isCurrentCommand(command)) return;
        mScrollToPosition = target;
        if (isDrawn) {
            landOnTheTarget();
            return;
        }

        final boolean seekMoved = mAnimator.mAnimation.getDisplacement() != 0;
        final boolean nothingMoved = bridge.getFrameDisplacement() == 0;
        if (seekMoved && nothingMoved) {
            interruptUnreachedSeek();
            return;
        }

        final int runway = bridge.getSeekRunway(mAnimator.mViewGroup);
        if (mAnimator.mScrollAnimator.getRemainingDistance() < runway) seekTheTarget();
    }

    private void refreshStableSeek(final StableSeek request) {
        final boolean valid =
                request.resolve() && mAnimator.mLayoutManagerBridge.hasAScrollTarget();
        if (request != mStableSeek) return;
        if (!valid) {
            cancelItemSeek(ScrollCompletion.Outcome.TARGET_REMOVED);
            mAnimator.mKeepItemAlignment = true;
            return;
        }
        aimAtStableSeek(request);
    }

    private void aimAtStableSeek(final StableSeek request) {
        beginSeekTo(request.mPosition);
        if (mAnimator.mState == AdapterAnimator.State.notMoving && mStableSeek == request) {
            completeStableSeek();
        }
    }

    private void completeStableSeek() {
        final StableSeek request = mStableSeek;
        if (!request.isCurrent()) {
            mAnimator.mFrameScheduler.requestAnimationFrame();
            return;
        }
        mStableSeek = null;
        finishRequest(ScrollCompletion.Outcome.COMPLETED);
        mAnimator.mLayoutManagerBridge.finishStableSeek(request.mPosition);
    }

    private void completePositionAtRest() {
        if (mStableSeek == null
                && !mPositionChanged
                && mAnimator.mState == AdapterAnimator.State.notMoving) {
            finishRequest(ScrollCompletion.Outcome.COMPLETED);
        }
    }

    private void beginSeekTo(final int position) {
        final long command = mItemCommand;
        mScrollToPosition = position;
        final boolean isDrawn = mAnimator.mLayoutManagerBridge.isPositionDrawn(position);
        if (!isCurrentCommand(command)) return;
        if (isDrawn) landOnTheTarget();
        else seekTheTarget();
    }

    private void landOnTheTarget() {
        final long command = mItemCommand;
        final int distance =
                mAnimator.mLayoutManagerBridge.getScrollToPositionDistance(
                        mAnimator.mViewGroup, mScrollToPosition);
        if (!isCurrentCommand(command)) return;
        if (distance == 0) {
            if (mAnimator.mState != AdapterAnimator.State.notMoving) {
                mAnimator.setState(AdapterAnimator.State.notMoving);
            }
            return;
        }
        mAnimator.setState(AdapterAnimator.State.animatingTo);
        mAnimator.mItemTarget = mScrollToPosition;
        mAnimator.mScrollAnimator.landBy(distance);
        mAnimator.mFrameScheduler.requestAnimationFrame();
    }

    private void seekTheTarget() {
        final long command = mItemCommand;
        final int seekDistance =
                mAnimator.mLayoutManagerBridge.getSeekDistance(
                        mAnimator.mViewGroup, mScrollToPosition);
        if (!isCurrentCommand(command)) return;
        mAnimator.setState(AdapterAnimator.State.seekingTo);
        mAnimator.mItemTarget = mScrollToPosition;
        mAnimator.mScrollAnimator.seekBy(seekDistance);
        mAnimator.mFrameScheduler.requestAnimationFrame();
    }

    private void interruptUnreachedSeek() {
        cancelItemSeek(ScrollCompletion.Outcome.INTERRUPTED);
        mAnimator.setState(AdapterAnimator.State.notMoving);
    }

    private void finishRequest(final ScrollCompletion.Outcome outcome) {
        final ScrollCompletion observer = mCompletion;
        if (observer == null) return;
        mCompletion = null;
        if (mCompletionHandler == null) {
            mCompletionHandler = new Handler(Looper.getMainLooper());
        }
        mCompletionHandler.post(new DeliverCompletion(observer, outcome));
    }

    private static final class DeliverCompletion implements Runnable {
        private final ScrollCompletion mObserver;
        private final ScrollCompletion.Outcome mOutcome;

        DeliverCompletion(final ScrollCompletion observer, final ScrollCompletion.Outcome outcome) {
            mObserver = observer;
            mOutcome = outcome;
        }

        @Override
        public void run() {
            mObserver.onFinished(mOutcome);
        }
    }

    private static final class StableSeek {
        private final LayoutManagerBridge mBridge;
        private final Object mAdapterToken;
        private final long mId;
        private int mGeneration;
        int mPosition = LayoutManager.INVALID_POSITION;

        StableSeek(final LayoutManagerBridge bridge, final long id) {
            mBridge = bridge;
            mAdapterToken = bridge.adapterToken();
            mId = id;
        }

        boolean isCurrent() {
            return mBridge.adapterToken() == mAdapterToken
                    && mBridge.bindingGeneration() == mGeneration;
        }

        boolean resolve() {
            mGeneration = mBridge.bindingGeneration();
            if (mAdapterToken == null || mBridge.adapterToken() != mAdapterToken) return false;
            mPosition = mBridge.findStableId(mId, mPosition);
            return isCurrent() && mPosition >= 0;
        }
    }
}
