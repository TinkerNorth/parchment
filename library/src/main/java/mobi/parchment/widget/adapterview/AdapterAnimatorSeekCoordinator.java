// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;

/**
 * Coordinates programmatic position and stable-ID seeks, completion delivery, and seek-step
 * advancement on behalf of {@link AdapterAnimator}.
 */
final class AdapterAnimatorSeekCoordinator {

    interface Host {
        ViewGroup viewGroup();

        LayoutManagerBridge bridge();

        ScrollAnimator scroller();

        AnimationFrameScheduler frameScheduler();

        Animation animation();

        AdapterAnimator.State state();

        void setState(AdapterAnimator.State state);

        void setItemTarget(int target);

        void setKeepItemAlignment(boolean keep);

        void resetMotion(int displacement);

        void clearCaughtMomentum();
    }

    private final Host mHost;
    private int mScrollToPosition;
    private StableSeek mStableSeek;
    private long mItemCommand;
    private ScrollCompletion mCompletion;
    private boolean mPositionChanged;
    private Handler mCompletionHandler;

    AdapterAnimatorSeekCoordinator(final Host host) {
        mHost = host;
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
        final LayoutManagerBridge bridge = mHost.bridge();
        if (mHost.state() == AdapterAnimator.State.scrolling || !bridge.hasAScrollTarget()) {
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
        final LayoutManagerBridge bridge = mHost.bridge();
        if (mHost.state() == AdapterAnimator.State.scrolling || !bridge.hasAScrollTarget()) {
            return false;
        }
        final StableSeek request = new StableSeek(bridge, id);
        if (!request.resolve() || !isCurrentCommand(command)) return false;
        cancelItemSeek(ScrollCompletion.Outcome.REPLACED);
        mCompletion = completion;
        mStableSeek = request;
        bridge.beginStableSeek(alignment);
        mHost.setKeepItemAlignment(true);
        aimAtStableSeek(request);
        return true;
    }

    void updateTrackedPosition(final AdapterUpdate update) {
        if (mCompletion == null || mStableSeek != null) return;
        final long command = mItemCommand;
        final int mapped =
                update == null ? mScrollToPosition : update.mapPosition(mScrollToPosition);
        final boolean removed =
                mapped < 0 || (update == null && mapped >= mHost.bridge().adapterCount());
        if (!isCurrentCommand(command)) return;
        if (removed) {
            cancelItemSeek(ScrollCompletion.Outcome.TARGET_REMOVED);
        } else {
            mScrollToPosition = mapped;
            mHost.setItemTarget(mapped);
            mPositionChanged = true;
        }
        mHost.frameScheduler().requestAnimationFrame();
    }

    void cancelItemSeek(final ScrollCompletion.Outcome outcome) {
        mHost.clearCaughtMomentum();
        mItemCommand++;
        mHost.setKeepItemAlignment(false);
        mPositionChanged = false;
        final boolean tracked = mCompletion != null;
        finishRequest(outcome);
        final StableSeek request = mStableSeek;
        mStableSeek = null;
        if (request != null) mHost.bridge().clearStableSeekLine();
        if (request != null || tracked) mHost.resetMotion(0);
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
        if (mHost.state() == AdapterAnimator.State.notMoving && mStableSeek != null) {
            completeStableSeek();
        } else {
            completePositionAtRest();
        }
    }

    int clampSeekDisplacement(final int step) {
        final LayoutManagerBridge bridge = mHost.bridge();
        if (!bridge.hasAScrollTarget()) return 0;
        final int stepLimit = bridge.getSeekStepLimit(mHost.viewGroup(), mScrollToPosition);
        if (Math.abs(step) > Math.abs(stepLimit)) return stepLimit;
        return step;
    }

    void continueTheSeek() {
        final long command = mItemCommand;
        final LayoutManagerBridge bridge = mHost.bridge();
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

        final boolean seekMoved = mHost.animation().getDisplacement() != 0;
        final boolean nothingMoved = bridge.getFrameDisplacement() == 0;
        if (seekMoved && nothingMoved) {
            interruptUnreachedSeek();
            return;
        }

        final int runway = bridge.getSeekRunway(mHost.viewGroup());
        if (mHost.scroller().getRemainingDistance() < runway) seekTheTarget();
    }

    private void refreshStableSeek(final StableSeek request) {
        final boolean valid = request.resolve() && mHost.bridge().hasAScrollTarget();
        if (request != mStableSeek) return;
        if (!valid) {
            cancelItemSeek(ScrollCompletion.Outcome.TARGET_REMOVED);
            mHost.setKeepItemAlignment(true);
            return;
        }
        aimAtStableSeek(request);
    }

    private void aimAtStableSeek(final StableSeek request) {
        beginSeekTo(request.mPosition);
        if (mHost.state() == AdapterAnimator.State.notMoving && mStableSeek == request) {
            completeStableSeek();
        }
    }

    private void completeStableSeek() {
        final StableSeek request = mStableSeek;
        if (!request.isCurrent()) {
            mHost.frameScheduler().requestAnimationFrame();
            return;
        }
        mStableSeek = null;
        finishRequest(ScrollCompletion.Outcome.COMPLETED);
        mHost.bridge().finishStableSeek(request.mPosition);
    }

    private void completePositionAtRest() {
        if (mStableSeek == null
                && !mPositionChanged
                && mHost.state() == AdapterAnimator.State.notMoving) {
            finishRequest(ScrollCompletion.Outcome.COMPLETED);
        }
    }

    private void beginSeekTo(final int position) {
        final long command = mItemCommand;
        mScrollToPosition = position;
        final boolean isDrawn = mHost.bridge().isPositionDrawn(position);
        if (!isCurrentCommand(command)) return;
        if (isDrawn) landOnTheTarget();
        else seekTheTarget();
    }

    private void landOnTheTarget() {
        final long command = mItemCommand;
        final int distance =
                mHost.bridge().getScrollToPositionDistance(mHost.viewGroup(), mScrollToPosition);
        if (!isCurrentCommand(command)) return;
        if (distance == 0) {
            if (mHost.state() != AdapterAnimator.State.notMoving) {
                mHost.setState(AdapterAnimator.State.notMoving);
            }
            return;
        }
        mHost.setState(AdapterAnimator.State.animatingTo);
        mHost.setItemTarget(mScrollToPosition);
        mHost.scroller().landBy(distance);
        mHost.frameScheduler().requestAnimationFrame();
    }

    private void seekTheTarget() {
        final long command = mItemCommand;
        final int seekDistance =
                mHost.bridge().getSeekDistance(mHost.viewGroup(), mScrollToPosition);
        if (!isCurrentCommand(command)) return;
        mHost.setState(AdapterAnimator.State.seekingTo);
        mHost.setItemTarget(mScrollToPosition);
        mHost.scroller().seekBy(seekDistance);
        mHost.frameScheduler().requestAnimationFrame();
    }

    private void interruptUnreachedSeek() {
        cancelItemSeek(ScrollCompletion.Outcome.INTERRUPTED);
        mHost.setState(AdapterAnimator.State.notMoving);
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
