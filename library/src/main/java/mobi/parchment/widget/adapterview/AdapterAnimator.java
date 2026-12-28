// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector.OnGestureListener;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Adapter;

/** State machine driving touch drags, flings, snapping, and programmatic position seeks. */
public class AdapterAnimator implements OnGestureListener, AnimationStoppedListener {

    /** Internal motion phase of an {@link AdapterAnimator}. */
    public static enum State {
        /** User is actively dragging the collection. */
        scrolling(true),
        /** Programmatic distance animation is running. */
        animatingTo(false),
        /** Programmatic jump landing animation is running. */
        jumpingTo(false),
        /** Post-release fling deceleration is running. */
        flinging(true),
        /** Resting snap correction is running. */
        snapingTo(true),
        /** Multi-frame programmatic seek toward an off-screen position is running. */
        seekingTo(false),
        /** Collection is stationary. */
        notMoving(true);

        private final boolean mIsAGesture;

        State(final boolean isAGesture) {
            mIsAGesture = isAGesture;
        }

        /**
         * Returns whether this state represents user-driven gesture motion.
         *
         * @return {@code true} for gesture states, {@code false} for programmatic seeks
         */
        public boolean isAGesture() {
            return mIsAGesture;
        }
    }

    private static final long MOMENTUM_CHAIN_WINDOW_NANOS = 350_000_000L;
    private static final float MOMENTUM_CHAIN_FACTOR = 0.65f;
    private static final float MIN_CHAIN_VELOCITY_PX_PER_SEC = 200f;

    private final int mScaledTouchSlop;
    private final int mMaxFlingVelocity;
    private final boolean mIsVerticalScroll;
    private final Animation mAnimation = new Animation();
    private final ScrollAnimator mScrollAnimator;
    private static final int MAX_CONSECUTIVE_SNAPS = 2;

    private final ViewGroup mViewGroup;
    private final AnimationFrameScheduler mFrameScheduler;
    private final LayoutManagerBridge mLayoutManagerBridge;
    private final ScrollListenerDispatcher mScrollListenerDispatcher;
    private final boolean mIsViewPager;
    private boolean mTouchSlopExceeded = false;
    private boolean mIsInsideAFrame;

    private float mCaughtFlingVelocity;
    private long mCaughtFlingTimeNanos;
    private int mItemTarget = LayoutManager.INVALID_POSITION;
    private int mPreviousDisplacement;
    private int mPendingScrollDisplacement;
    // Re-clamped on every seek frame because the adapter can shrink beneath it.
    private int mScrollToPosition;
    private State mState = State.notMoving;
    private StableSeek mStableSeek;
    private long mItemCommand;
    private ScrollCompletion mCompletion;
    private boolean mPositionChanged;
    private boolean mKeepItemAlignment;
    private MagneticSnapPolicy mMagneticSnapPolicy;
    private Handler mCompletionHandler;
    private int mConsecutiveSnaps;

    private boolean mComputedOffsetReady;

    /**
     * Creates a scroll animator controller for a Parchment collection.
     *
     * @param view host collection view
     * @param frameScheduler animation frame scheduler
     * @param isViewPager {@code true} for pager fling mode
     * @param isVerticalScroll {@code true} for vertical scrolling, {@code false} for horizontal
     * @param layoutManagerBridge bridge to layout queries and snap distances
     * @param viewConfiguration system view configuration supplying touch slop
     * @param scrollListenerDispatcher scroll event dispatcher
     */
    public AdapterAnimator(
            final ViewGroup view,
            final AnimationFrameScheduler frameScheduler,
            final boolean isViewPager,
            final boolean isVerticalScroll,
            final LayoutManagerBridge layoutManagerBridge,
            final ViewConfiguration viewConfiguration,
            final ScrollListenerDispatcher scrollListenerDispatcher) {
        mLayoutManagerBridge = layoutManagerBridge;
        mLayoutManagerBridge.setAnimationStoppedListener(this);
        mScrollListenerDispatcher = scrollListenerDispatcher;
        mViewGroup = view;
        mFrameScheduler = frameScheduler;
        mIsViewPager = isViewPager;
        mIsVerticalScroll = isVerticalScroll;
        mScrollAnimator = new ScrollAnimator(view.getContext(), isVerticalScroll);
        mScaledTouchSlop = viewConfiguration.getScaledTouchSlop();
        mMaxFlingVelocity = viewConfiguration.getScaledMaximumFlingVelocity();
    }

    @Override
    public boolean onDown(MotionEvent motionEvent) {
        final float caughtVelocity;
        final long caughtTimeNanos;
        if (mState == State.flinging && !mScrollAnimator.isFinished()) {
            final float signedVelocity = mScrollAnimator.getInstantaneousSignedVelocity();
            if (Math.abs(signedVelocity) >= MIN_CHAIN_VELOCITY_PX_PER_SEC) {
                caughtVelocity = signedVelocity;
                caughtTimeNanos = mScrollAnimator.nowNanos();
            } else {
                caughtVelocity = 0f;
                caughtTimeNanos = 0L;
            }
        } else {
            caughtVelocity = 0f;
            caughtTimeNanos = 0L;
        }
        cancelItemSeek();
        mCaughtFlingVelocity = caughtVelocity;
        mCaughtFlingTimeNanos = caughtTimeNanos;
        mTouchSlopExceeded = false;
        setState(State.notMoving);
        return false;
    }

    @Override
    public boolean onFling(
            final MotionEvent e1,
            final MotionEvent e2,
            final float velocityX,
            final float velocityY) {
        return fling(velocityX, velocityY, false);
    }

    final boolean fling(
            final float velocityX, final float velocityY, final boolean sharedDistance) {
        final float caughtVelocity = mCaughtFlingVelocity;
        final long caughtTimeNanos = mCaughtFlingTimeNanos;
        mCaughtFlingVelocity = 0f;
        mCaughtFlingTimeNanos = 0L;
        cancelItemSeek();
        setState(State.flinging);
        final boolean vertical = isVertical();
        if (mIsViewPager) {
            final long command = mItemCommand;
            final int distance =
                    mLayoutManagerBridge.getViewPagerScrollDistance(
                            velocityX, velocityY, mAnimation);
            if (!isCurrentItemCommand(command)) return true;
            final int target = mLayoutManagerBridge.projectedScrollItem(mViewGroup, distance);
            snapIfCurrent(command, target, distance);
            if (isCurrentItemCommand(command)
                    && mState == State.flinging
                    && !mScrollAnimator.isFinished()) {
                notifyFlingStarted(vertical ? velocityY : velocityX);
            }
            return true;
        }

        float effectiveVelocityX = velocityX;
        float effectiveVelocityY = velocityY;
        if (caughtVelocity != 0f) {
            final long elapsed = mScrollAnimator.nowNanos() - caughtTimeNanos;
            if (elapsed >= 0L && elapsed <= MOMENTUM_CHAIN_WINDOW_NANOS) {
                final float incoming = vertical ? velocityY : velocityX;
                if (Float.isFinite(incoming) && incoming * caughtVelocity > 0f) {
                    float chained = incoming + MOMENTUM_CHAIN_FACTOR * caughtVelocity;
                    if (mMaxFlingVelocity > 0) {
                        chained =
                                Math.max(-mMaxFlingVelocity, Math.min(mMaxFlingVelocity, chained));
                    }
                    if (vertical) {
                        effectiveVelocityY = chained;
                    } else {
                        effectiveVelocityX = chained;
                    }
                }
            }
        }

        mScrollAnimator.flingBy(effectiveVelocityX, effectiveVelocityY, vertical);
        // The parent and child share this trajectory. The child snaps after their consumption.
        if (!sharedDistance) endTheFlingOnASnapPosition();
        mFrameScheduler.requestAnimationFrame();
        if (mState == State.flinging && !mScrollAnimator.isFinished()) {
            notifyFlingStarted(vertical ? effectiveVelocityY : effectiveVelocityX);
        }
        return true;
    }

    private void notifyFlingStarted(final float launchVelocityPxPerSec) {
        if (mViewGroup instanceof AbstractAdapterView) {
            ((AbstractAdapterView<?, ?>) mViewGroup).onFlingStarted(launchVelocityPxPerSec);
        }
    }

    private void endTheFlingOnASnapPosition() {
        final long command = mItemCommand;
        final int finalOffset = mScrollAnimator.getFinalOffset();
        if (mMagneticSnapPolicy != null) {
            final float launchVelocity = mScrollAnimator.getLastFlingVelocity();
            final int candidateAdjustment =
                    mLayoutManagerBridge.getMagneticSnapAdjustment(
                            mViewGroup, finalOffset, launchVelocity);
            if (!isCurrentItemCommand(command)) return;
            final int candidateTarget = saturatingAdd(finalOffset, candidateAdjustment);
            final int target =
                    mMagneticSnapPolicy.evaluateTarget(
                            finalOffset, candidateTarget, launchVelocity);
            if (target != finalOffset) {
                if (mLayoutManagerBridge.hasFocalSnap()) {
                    final int position = mLayoutManagerBridge.projectedFocalScrollItem(target);
                    if (!isCurrentItemCommand(command)) return;
                    mItemTarget = position;
                } else if (mLayoutManagerBridge.snapsToItem()) {
                    final int position =
                            mLayoutManagerBridge.projectedScrollItem(mViewGroup, target);
                    if (!isCurrentItemCommand(command)) return;
                    mItemTarget = position;
                }
                if (mLayoutManagerBridge.hasPatternFlingTarget()) {
                    mScrollAnimator.settleFlingAt(target);
                } else {
                    mScrollAnimator.settleFlingWithSpring(target);
                }
            }
            return;
        }
        if (mLayoutManagerBridge.hasFocalSnap()) {
            final float launchVelocity = mScrollAnimator.getLastFlingVelocity();
            final int adjustment =
                    mLayoutManagerBridge.getFocalFlingSnapAdjustment(finalOffset, launchVelocity);
            if (!isCurrentItemCommand(command)) return;
            final int target = saturatingAdd(finalOffset, adjustment);
            final int position = mLayoutManagerBridge.projectedFocalScrollItem(target);
            if (!isCurrentItemCommand(command)) return;
            mItemTarget = position;
            mScrollAnimator.settleFlingWithSpring(target);
            return;
        }
        final int adjustment = mLayoutManagerBridge.getFlingSnapAdjustment(mViewGroup, finalOffset);
        if (!isCurrentItemCommand(command)) return;
        final int target = saturatingAdd(finalOffset, adjustment);
        if (mLayoutManagerBridge.snapsToItem()) {
            final int position = mLayoutManagerBridge.projectedScrollItem(mViewGroup, target);
            if (!isCurrentItemCommand(command)) return;
            mItemTarget = position;
        }
        if (mLayoutManagerBridge.hasPatternFlingTarget()) {
            mScrollAnimator.settleFlingAt(target);
        } else if (mLayoutManagerBridge.settlesFlingWithSpring()) {
            mScrollAnimator.settleFlingWithSpring(target);
        } else if (adjustment != 0) {
            mScrollAnimator.setFinalOffset(target);
        }
    }

    @Override
    public void onLongPress(final MotionEvent e) {
        clearCaughtMomentum();
        setState(State.notMoving);
    }

    @Override
    public boolean onScroll(
            final MotionEvent e1,
            final MotionEvent e2,
            final float distanceX,
            final float distanceY) {
        if (isVertical()) {
            updateYTouchSlop(e1, e2);
        } else {
            updateXTouchSlop(e1, e2);
        }

        if (!mTouchSlopExceeded) {
            return false;
        }

        accumulateDrag(distanceX, distanceY);
        requestFrameForUndispatchedScrollState();
        mFrameScheduler.requestAnimationFrame();
        return true;
    }

    final void accumulateDrag(final float distanceX, final float distanceY) {
        final float caughtVelocity = mCaughtFlingVelocity;
        final long caughtTimeNanos = mCaughtFlingTimeNanos;
        cancelItemSeek();
        mCaughtFlingVelocity = caughtVelocity;
        mCaughtFlingTimeNanos = caughtTimeNanos;
        moveToState(State.scrolling);
        final int displacement =
                (int) mLayoutManagerBridge.getScrollDisplacement(distanceX, distanceY);
        if (mCaughtFlingVelocity != 0f
                && displacement != 0
                && ((displacement > 0 && mCaughtFlingVelocity < 0f)
                        || (displacement < 0 && mCaughtFlingVelocity > 0f))) {
            clearCaughtMomentum();
        }
        mPendingScrollDisplacement += displacement;
    }

    @Override
    public void onShowPress(final MotionEvent e) {
        setState(State.notMoving);
    }

    /**
     * Handles a single tap on a specific child view, snapping to it when snap mode is active.
     *
     * @param motionEvent tap up motion event
     * @param view tapped child view
     * @return {@code true} if the tap was consumed
     */
    public boolean onSingleTapUp(final MotionEvent motionEvent, final View view) {
        cancelItemSeek();
        if (mLayoutManagerBridge == null) return onSingleTapUp(motionEvent);

        final long command = mItemCommand;
        final int scrollDistance = mLayoutManagerBridge.onSingleTapUp(mViewGroup, view);
        if (!isCurrentItemCommand(command)) return true;
        setState(State.flinging);
        final int target =
                mLayoutManagerBridge.snapsToItem()
                        ? mLayoutManagerBridge.projectedScrollItem(mViewGroup, scrollDistance)
                        : LayoutManager.INVALID_POSITION;
        snapIfCurrent(command, target, scrollDistance);

        return true;
    }

    @Override
    public boolean onSingleTapUp(final MotionEvent e) {
        clearCaughtMomentum();
        setState(State.notMoving);
        return false;
    }

    /** Completes a touch drag when the pointer lifts, transitioning to rest or snap. */
    public void onUp() {
        clearCaughtMomentum();
        mTouchSlopExceeded = false;
        if (getState() == State.scrolling) {
            setState(State.notMoving);
        }
    }

    final void cancelTouchWithoutSnap() {
        clearCaughtMomentum();
        mTouchSlopExceeded = false;
        if (getState() != State.notMoving || !mScrollAnimator.isFinished()) {
            final boolean previousKeep = mKeepItemAlignment;
            mKeepItemAlignment = true;
            try {
                setState(State.notMoving);
            } finally {
                mKeepItemAlignment = previousKeep;
            }
        }
    }

    private static int saturatingAdd(final int a, final int b) {
        final long sum = (long) a + (long) b;
        if (sum > Integer.MAX_VALUE) return Integer.MAX_VALUE;
        if (sum < Integer.MIN_VALUE) return Integer.MIN_VALUE;
        return (int) sum;
    }

    final int itemTarget(final int current) {
        if (mState == State.notMoving
                || (mState == State.scrolling && mLayoutManagerBridge.snapsToItem()))
            return current;
        return mItemTarget < 0
                ? LayoutManager.INVALID_POSITION
                : mLayoutManagerBridge.clampToAdapter(mItemTarget);
    }

    /**
     * Returns the current internal animator motion state.
     *
     * @return current animator state
     */
    public State getState() {
        return mState;
    }

    private void setState(final State state) {
        moveToState(state);
        requestFrameForUndispatchedScrollState();
    }

    private void moveToState(final State state) {
        if (!mScrollAnimator.isFinished()) mScrollAnimator.forceFinished(true);

        final State previousState = mState;
        final boolean isLeavingRest = previousState.equals(State.notMoving);
        final boolean isChangingHands = state.isAGesture() != mAnimation.isAGesture();
        final boolean needsAnAnimationOfItsOwn = isLeavingRest || isChangingHands;
        if (needsAnAnimationOfItsOwn) mAnimation.newAnimation(state.isAGesture());

        final int completedDisplacement = mPreviousDisplacement;
        mState = state;
        mItemTarget = LayoutManager.INVALID_POSITION;
        mAnimation.setSeekTarget(getSeekTargetOf(state));
        mPreviousDisplacement = 0;
        if (state == State.snapingTo) {
            mConsecutiveSnaps++;
        } else if (state != State.notMoving) {
            mConsecutiveSnaps = 0;
        }
        if (state != State.scrolling) mPendingScrollDisplacement = 0;

        // This snaps to the position when the animation is finished.
        if (state != State.notMoving || mLayoutManagerBridge == null || mKeepItemAlignment) {
            if (state == State.notMoving) mConsecutiveSnaps = 0;
            return;
        }
        if (previousState == State.snapingTo
                && (completedDisplacement == 0 || mConsecutiveSnaps >= MAX_CONSECUTIVE_SNAPS)) {
            mConsecutiveSnaps = 0;
            return;
        }

        final long command = mItemCommand;
        final int scrollDistance;
        final int target;
        if (mMagneticSnapPolicy != null) {
            if (previousState != State.scrolling) {
                mConsecutiveSnaps = 0;
                return;
            }
            final int candidate = mLayoutManagerBridge.getMagneticSnapAdjustment(mViewGroup, 0, 0f);
            scrollDistance = mMagneticSnapPolicy.shouldCapture(candidate, 0f) ? candidate : 0;
            target =
                    mLayoutManagerBridge.hasFocalSnap()
                            ? mLayoutManagerBridge.projectedFocalScrollItem(scrollDistance)
                            : mLayoutManagerBridge.projectedScrollItem(mViewGroup, scrollDistance);
        } else if (mLayoutManagerBridge.hasFocalSnap()) {
            scrollDistance = mLayoutManagerBridge.getFocalSnapDistance();
            target = mLayoutManagerBridge.projectedFocalScrollItem(scrollDistance);
        } else {
            scrollDistance = mLayoutManagerBridge.snapTo(mViewGroup);
            target = mLayoutManagerBridge.projectedScrollItem(mViewGroup, 0);
        }
        if (scrollDistance == 0 || !isCurrentItemCommand(command)) {
            mConsecutiveSnaps = 0;
            return;
        }

        moveToState(State.snapingTo);
        snapIfCurrent(command, target, scrollDistance);
    }

    private void snapIfCurrent(final long command, final int target, final int distance) {
        if (!isCurrentItemCommand(command)) return;
        mItemTarget = target;
        mScrollAnimator.snapTo(distance);
        mFrameScheduler.requestAnimationFrame();
    }

    private int getSeekTargetOf(final State state) {
        final boolean isSeeking = state == State.seekingTo;
        if (isSeeking) return mScrollToPosition;
        return Animation.NO_SEEK_TARGET;
    }

    /** Requests a frame callback if any scroll listener has not yet seen the current state. */
    public void requestFrameForUndispatchedScrollState() {
        if (mIsInsideAFrame) return;

        final ScrollState scrollState = ScrollState.from(mState);
        if (!mScrollListenerDispatcher.hasUndispatchedScrollState(scrollState)) return;
        mFrameScheduler.requestAnimationFrame();
    }

    /** Advances the active scroller and records the per-frame displacement for layout. */
    public void computeScrollOffset() {
        computeScrollOffset(mScrollAnimator.nowNanos());
    }

    final void computeScrollOffset(final long frameTimeNanos) {
        mIsInsideAFrame = true;
        mComputedOffsetReady = false;
        if (mState == State.scrolling) return;
        if (mPositionChanged || (mStableSeek != null && !mStableSeek.isCurrent())) {
            resetMotion(0);
            return;
        }

        if (mScrollAnimator.isFinished()) setState(State.notMoving);
        if (mState == State.notMoving) return;

        if (!mScrollAnimator.computeScrollOffset(frameTimeNanos)) return;

        final long command = mItemCommand;
        final int currentOffset = mScrollAnimator.getCurrrentOffset();
        final int step = currentOffset - mPreviousDisplacement;
        final int displacement = getDisplacementOf(step);
        if (!isCurrentItemCommand(command)) return;
        mComputedOffsetReady = true;
        mAnimation.setDisplacement(displacement);
        mPreviousDisplacement = currentOffset;
    }

    private int getDisplacementOf(final int step) {
        final boolean isSeeking = mState == State.seekingTo;
        if (isSeeking) return getSeekDisplacementOf(step);
        return step;
    }

    private int getSeekDisplacementOf(final int step) {
        final boolean theTargetCanBeMeasured = mLayoutManagerBridge.hasAScrollTarget();
        if (!theTargetCanBeMeasured) return 0;

        final int stepLimit = mLayoutManagerBridge.getSeekStepLimit(mViewGroup, mScrollToPosition);
        final int stepMagnitude = Math.abs(step);
        final int limitMagnitude = Math.abs(stepLimit);
        final boolean theStepWouldPassTheLimit = stepMagnitude > limitMagnitude;
        if (theStepWouldPassTheLimit) return stepLimit;
        return step;
    }

    /** Finalizes frame motion state after layout completes, advancing or settling active seeks. */
    public void onFrameLaidOut() {
        if (mPositionChanged) {
            mPositionChanged = false;
            beginSeekTo(mScrollToPosition);
            completePositionAtRest();
            mIsInsideAFrame = false;
            return;
        }
        final StableSeek request = mStableSeek;
        if (request != null && !request.isCurrent()) {
            refreshStableSeek(request);
            mIsInsideAFrame = false;
            return;
        }
        switch (mState) {
            case seekingTo:
                continueTheSeek();
                break;
            case animatingTo:
            case flinging:
            case jumpingTo:
            case snapingTo:
                restWhenTheAnimationHasEnded();
                break;
            case scrolling:
            case notMoving:
            default:
                break;
        }
        if (mState == State.notMoving && mStableSeek != null) completeStableSeek();
        else completePositionAtRest();
        mIsInsideAFrame = false;
    }

    private void restWhenTheAnimationHasEnded() {
        final boolean hasEnded = mScrollAnimator.isFinished();
        if (hasEnded) setState(State.notMoving);
    }

    private void continueTheSeek() {
        final long command = mItemCommand;
        final boolean hasAScrollTarget = mLayoutManagerBridge.hasAScrollTarget();
        if (!isCurrentItemCommand(command)) return;
        if (!hasAScrollTarget) {
            interruptUnreachedSeek();
            return;
        }

        final int target = mLayoutManagerBridge.clampToAdapter(mScrollToPosition);
        final boolean isDrawn = mLayoutManagerBridge.isPositionDrawn(target);
        if (!isCurrentItemCommand(command)) return;
        mScrollToPosition = target;
        if (isDrawn) {
            landOnTheTarget();
            return;
        }

        final boolean theSeekMoved = mAnimation.getDisplacement() != 0;
        final boolean nothingMoved = mLayoutManagerBridge.getFrameDisplacement() == 0;
        final boolean theLayoutRefusedTheFrame = theSeekMoved && nothingMoved;
        if (theLayoutRefusedTheFrame) {
            interruptUnreachedSeek();
            return;
        }

        final int runway = mLayoutManagerBridge.getSeekRunway(mViewGroup);
        final int remainingDistance = mScrollAnimator.getRemainingDistance();
        final boolean theRunwayIsShort = remainingDistance < runway;
        if (theRunwayIsShort) seekTheTarget();
    }

    private void interruptUnreachedSeek() {
        cancelItemSeek(ScrollCompletion.Outcome.INTERRUPTED);
        setState(State.notMoving);
    }

    final boolean hasPendingScrollDisplacement() {
        return mState == State.scrolling && mPendingScrollDisplacement != 0;
    }

    final int pendingScrollDisplacement() {
        return mState == State.scrolling ? mPendingScrollDisplacement : 0;
    }

    final void clearPendingScrollDisplacement() {
        mPendingScrollDisplacement = 0;
    }

    /**
     * Returns the {@link Animation} object carrying the displacement for the current layout frame.
     *
     * @return current animation frame descriptor
     */
    public Animation getAnimation() {
        switch (mState) {
            case scrolling:
                mAnimation.setDisplacement(mPendingScrollDisplacement);
                mPendingScrollDisplacement = 0;
                return mAnimation;
            case jumpingTo:
            case animatingTo:
            case snapingTo:
            case flinging:
            case seekingTo:
                if (!mComputedOffsetReady) mAnimation.setDisplacement(0);
                return mAnimation;
            case notMoving:
            default:
                mAnimation.newAnimation();
                return mAnimation;
        }
    }

    /**
     * Begins an animated scroll toward {@code position}.
     *
     * @param position target adapter position
     */
    public void smoothScrollToPosition(final int position) {
        smoothScrollToPosition(position, null);
    }

    final boolean smoothScrollToPosition(final int position, final ScrollCompletion completion) {
        final long command = mItemCommand;
        if (mState == State.scrolling || !mLayoutManagerBridge.hasAScrollTarget()) return false;
        final int target = mLayoutManagerBridge.clampToAdapter(position);
        if (!isCurrentItemCommand(command)) return false;
        cancelItemSeek(ScrollCompletion.Outcome.REPLACED);
        mCompletion = completion;
        beginSeekTo(target);
        completePositionAtRest();
        return true;
    }

    final boolean smoothScrollToItemId(
            final AbstractAdapterView<?, ?> host,
            final long id,
            final SnapAlignment alignment,
            final ScrollCompletion completion) {
        final long command = mItemCommand;
        if (mState == State.scrolling || !mLayoutManagerBridge.hasAScrollTarget()) return false;
        final StableSeek request = new StableSeek(host, id);
        if (!request.resolve() || !isCurrentItemCommand(command)) return false;
        cancelItemSeek(ScrollCompletion.Outcome.REPLACED);
        mCompletion = completion;
        mStableSeek = request;
        request.mLayout.cancelReveal();
        request.mLayout.clearPendingJump();
        mKeepItemAlignment = true;
        request.mLayout.setSeekLine(alignment);
        aimAtStableSeek(request);
        return true;
    }

    private void refreshStableSeek(final StableSeek request) {
        final boolean valid = request.resolve() && mLayoutManagerBridge.hasAScrollTarget();
        if (request != mStableSeek) return;
        if (!valid) {
            cancelItemSeek(ScrollCompletion.Outcome.TARGET_REMOVED);
            mKeepItemAlignment = true;
            return;
        }
        aimAtStableSeek(request);
    }

    private void aimAtStableSeek(final StableSeek request) {
        beginSeekTo(request.mPosition);
        if (mState == State.notMoving && mStableSeek == request) completeStableSeek();
    }

    private void completeStableSeek() {
        final StableSeek request = mStableSeek;
        if (!request.isCurrent()) {
            mFrameScheduler.requestAnimationFrame();
            return;
        }
        mStableSeek = null;
        finishRequest(ScrollCompletion.Outcome.COMPLETED);
        request.mLayout.setSeekLine(null);
        request.mLayout.selectStableSeekTarget(request.mPosition);
    }

    // An adapter or layout callback can synchronously issue a newer scroll command.
    private boolean isCurrentItemCommand(final long command) {
        return command == mItemCommand;
    }

    private void completePositionAtRest() {
        if (mStableSeek == null && !mPositionChanged && mState == State.notMoving)
            finishRequest(ScrollCompletion.Outcome.COMPLETED);
    }

    final void updateTrackedPosition(
            final AbstractAdapterView<?, ?> host, final AdapterUpdate update) {
        if (mCompletion == null || mStableSeek != null) return;
        final long command = mItemCommand;
        final int mapped =
                update == null ? mScrollToPosition : update.mapPosition(mScrollToPosition);
        final boolean removed = mapped < 0 || (update == null && mapped >= host.getCount());
        if (!isCurrentItemCommand(command)) return;
        if (removed) {
            cancelItemSeek(ScrollCompletion.Outcome.TARGET_REMOVED);
        } else {
            mScrollToPosition = mapped;
            mItemTarget = mapped;
            mPositionChanged = true;
        }
        mFrameScheduler.requestAnimationFrame();
    }

    final void cancelItemSeek() {
        cancelItemSeek(ScrollCompletion.Outcome.INTERRUPTED);
    }

    final void cancelItemSeek(final ScrollCompletion.Outcome outcome) {
        clearCaughtMomentum();
        mItemCommand++;
        mKeepItemAlignment = false;
        mPositionChanged = false;
        final boolean tracked = mCompletion != null;
        finishRequest(outcome);
        final StableSeek request = mStableSeek;
        mStableSeek = null;
        if (request != null) request.mLayout.setSeekLine(null);
        if (request != null || tracked) resetMotion(0);
    }

    private void clearCaughtMomentum() {
        mCaughtFlingVelocity = 0f;
        mCaughtFlingTimeNanos = 0L;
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
        private final AbstractAdapterView<?, ?> mHost;
        private final Adapter mAdapter;
        final LayoutManager<?> mLayout;
        private final long mId;
        private int mGeneration;
        int mPosition = LayoutManager.INVALID_POSITION;

        StableSeek(final AbstractAdapterView<?, ?> host, final long id) {
            mHost = host;
            mAdapter = host.getAdapter();
            mLayout = host.sceneLayout();
            mId = id;
        }

        boolean isCurrent() {
            return mHost.getAdapter() == mAdapter && mLayout.bindingGeneration() == mGeneration;
        }

        boolean resolve() {
            mGeneration = mLayout.bindingGeneration();
            if (mAdapter == null || mHost.getAdapter() != mAdapter) return false;
            mPosition = mLayout.getAdapterViewManager().findStableId(mId, mPosition);
            return isCurrent() && mPosition >= 0;
        }
    }

    private void beginSeekTo(final int position) {
        final long command = mItemCommand;
        mScrollToPosition = position;
        final boolean isDrawn = mLayoutManagerBridge.isPositionDrawn(position);
        if (!isCurrentItemCommand(command)) return;
        if (isDrawn) {
            landOnTheTarget();
        } else {
            seekTheTarget();
        }
    }

    private void landOnTheTarget() {
        final long command = mItemCommand;
        final int distance =
                mLayoutManagerBridge.getScrollToPositionDistance(mViewGroup, mScrollToPosition);
        if (!isCurrentItemCommand(command)) return;
        final boolean isAlreadyThere = distance == 0;
        if (isAlreadyThere) {
            restOnTheTarget();
            return;
        }

        setState(State.animatingTo);
        mItemTarget = mScrollToPosition;
        mScrollAnimator.landBy(distance);
        mFrameScheduler.requestAnimationFrame();
    }

    private void restOnTheTarget() {
        final boolean isAtRest = mState == State.notMoving;
        if (isAtRest) return;
        setState(State.notMoving);
    }

    private void seekTheTarget() {
        final long command = mItemCommand;
        final int seekDistance =
                mLayoutManagerBridge.getSeekDistance(mViewGroup, mScrollToPosition);
        if (!isCurrentItemCommand(command)) return;
        setState(State.seekingTo);
        mItemTarget = mScrollToPosition;
        mScrollAnimator.seekBy(seekDistance);
        mFrameScheduler.requestAnimationFrame();
    }

    /**
     * Starts an animated snap translation across {@code animate} pixels.
     *
     * @param animate signed translation in pixels
     */
    public void setAnimateToDistance(final int animate) {
        clearCaughtMomentum();
        setState(State.animatingTo);
        mScrollAnimator.snapTo(animate);
        mFrameScheduler.requestAnimationFrame();
    }

    final void setFlingFriction(final float friction) {
        mScrollAnimator.setFlingFriction(friction);
    }

    final float getFlingFriction() {
        return mScrollAnimator.getFlingFriction();
    }

    final void setMaxSnapDurationMillis(final int durationMillis) {
        mScrollAnimator.setMaxSnapDurationMillis(durationMillis);
    }

    final int getMaxSnapDurationMillis() {
        return mScrollAnimator.getMaxSnapDurationMillis();
    }

    final void setMagneticSnapPolicy(final MagneticSnapPolicy policy) {
        mMagneticSnapPolicy = policy;
    }

    final MagneticSnapPolicy getMagneticSnapPolicy() {
        return mMagneticSnapPolicy;
    }

    final int flingVelocity() {
        return mScrollAnimator.currentSpeed();
    }

    final float currentSignedVelocityPxPerSec() {
        if (mState == State.notMoving
                || mState == State.scrolling
                || mScrollAnimator.isFinished()) {
            return 0f;
        }
        return mScrollAnimator.getCurrentSignedVelocity();
    }

    final float getSubpixelResidual() {
        if (mState == State.notMoving
                || mState == State.scrolling
                || mScrollAnimator.isFinished()) {
            return 0f;
        }
        return mScrollAnimator.getSubpixelResidual();
    }

    final boolean isScrollAnimatorFinished() {
        return mScrollAnimator.isFinished();
    }

    final double predictOffsetAtNanos(final long timeNanos) {
        if (mState == State.notMoving
                || mState == State.scrolling
                || mScrollAnimator.isFinished()) {
            return mScrollAnimator.getCurrentExactOffset();
        }
        return mScrollAnimator.predictOffsetAtNanos(timeNanos);
    }

    final double predictVelocityAtNanos(final long timeNanos) {
        if (mState == State.notMoving
                || mState == State.scrolling
                || mScrollAnimator.isFinished()) {
            return 0.0;
        }
        return mScrollAnimator.predictVelocityAtNanos(timeNanos);
    }

    final long remainingDurationNanos(final long nowNanos) {
        if (mState == State.notMoving
                || mState == State.scrolling
                || mScrollAnimator.isFinished()) {
            return 0L;
        }
        return mScrollAnimator.remainingDurationNanos(nowNanos);
    }

    final double predictRemainingTotalOffset() {
        if (mState == State.notMoving
                || mState == State.scrolling
                || mScrollAnimator.isFinished()) {
            return 0.0;
        }
        return mScrollAnimator.predictRemainingTotalOffset();
    }

    final ScrollAnimator scrollAnimator() {
        return mScrollAnimator;
    }

    final long nowNanos() {
        return mScrollAnimator.nowNanos();
    }

    final boolean isVertical() {
        return mLayoutManagerBridge != null
                ? mLayoutManagerBridge.isVerticalScroll(mIsVerticalScroll)
                : mIsVerticalScroll;
    }

    final Animation discreteScroll(final int displacement) {
        return discreteScroll(displacement, ScrollCompletion.Outcome.INTERRUPTED);
    }

    final Animation discreteScroll(final int displacement, final ScrollCompletion.Outcome outcome) {
        cancelItemSeek(outcome);
        return resetMotion(displacement);
    }

    private Animation resetMotion(final int displacement) {
        clearCaughtMomentum();
        mScrollAnimator.forceFinished(true);
        mPendingScrollDisplacement = 0;
        mState = State.notMoving;
        mItemTarget = LayoutManager.INVALID_POSITION;
        mAnimation.newAnimation(false);
        mAnimation.setSeekTarget(Animation.NO_SEEK_TARGET);
        mAnimation.setDisplacement(displacement);
        return mAnimation;
    }

    /**
     * Returns the host collection view group.
     *
     * @return host view group
     */
    protected ViewGroup getViewGroup() {
        return mViewGroup;
    }

    @Override
    public void onAnimationStopped() {
        clearCaughtMomentum();
        setState(State.notMoving);
    }

    @Override
    public boolean isAFingerDown() {
        return mState == State.scrolling;
    }

    /**
     * Returns the unsigned horizontal distance between two motion events.
     *
     * @param e1 first motion event, or {@code null}
     * @param e2 second motion event, or {@code null}
     * @return horizontal distance in pixels, or {@code 0} if either event is {@code null}
     */
    public static float getXTouchSlop(final MotionEvent e1, final MotionEvent e2) {
        if (e1 == null || e2 == null) {
            return 0;
        }
        return Math.abs(e1.getX() - e2.getX());
    }

    /**
     * Returns the unsigned vertical distance between two motion events.
     *
     * @param e1 first motion event, or {@code null}
     * @param e2 second motion event, or {@code null}
     * @return vertical distance in pixels, or {@code 0} if either event is {@code null}
     */
    public static float getYTouchSlop(final MotionEvent e1, final MotionEvent e2) {
        if (e1 == null || e2 == null) {
            return 0;
        }
        return Math.abs(e1.getY() - e2.getY());
    }

    private void updateYTouchSlop(final MotionEvent e1, final MotionEvent e2) {
        if (!mTouchSlopExceeded) {
            final float eventDifference = getYTouchSlop(e1, e2);
            mTouchSlopExceeded = eventDifference > mScaledTouchSlop;
        }
    }

    private void updateXTouchSlop(final MotionEvent e1, final MotionEvent e2) {
        if (!mTouchSlopExceeded) {
            final float eventDifference = getXTouchSlop(e1, e2);
            mTouchSlopExceeded = eventDifference > mScaledTouchSlop;
        }
    }
}
