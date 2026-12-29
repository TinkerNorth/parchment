// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.GestureDetector.OnGestureListener;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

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

    private enum SettlePolicy {
        AUTO_SNAP,
        KEEP_ALIGNMENT
    }

    private static final long MOMENTUM_CHAIN_WINDOW_NANOS = 350_000_000L;
    private static final float MOMENTUM_CHAIN_FACTOR = 0.65f;
    private static final float MIN_CHAIN_VELOCITY_PX_PER_SEC = 200f;
    private static final int MAX_CONSECUTIVE_SNAPS = 2;

    private final int mScaledTouchSlop;
    private final int mMaxFlingVelocity;
    private final boolean mIsVerticalScroll;
    private final Animation mAnimation = new Animation();
    private final ScrollAnimator mScrollAnimator;
    private final ViewGroup mViewGroup;
    private final AnimationFrameScheduler mFrameScheduler;
    private final LayoutManagerBridge mLayoutManagerBridge;
    private final ScrollListenerDispatcher mScrollListenerDispatcher;
    private final AdapterAnimatorSeekCoordinator mSeek;
    private final boolean mIsViewPager;

    private boolean mTouchSlopExceeded = false;
    private boolean mIsInsideAFrame;
    private float mCaughtFlingVelocity;
    private long mCaughtFlingTimeNanos;
    private int mItemTarget = LayoutManager.INVALID_POSITION;
    private int mPreviousDisplacement;
    private int mPendingScrollDisplacement;
    private State mState = State.notMoving;
    private SettlePolicy mSettlePolicy = SettlePolicy.AUTO_SNAP;
    private MagneticSnapPolicy mMagneticSnapPolicy;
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
        mSeek = new AdapterAnimatorSeekCoordinator(new SeekHost(this));
    }

    @Override
    public boolean onDown(final MotionEvent motionEvent) {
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
            final long command = mSeek.currentCommand();
            final int distance =
                    mLayoutManagerBridge.getViewPagerScrollDistance(
                            velocityX, velocityY, mAnimation);
            if (!mSeek.isCurrentCommand(command)) return true;
            final int target = mLayoutManagerBridge.projectedScrollItem(mViewGroup, distance);
            snapIfCurrent(command, target, distance);
            if (mSeek.isCurrentCommand(command)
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
                    if (vertical) effectiveVelocityY = chained;
                    else effectiveVelocityX = chained;
                }
            }
        }

        mScrollAnimator.flingBy(effectiveVelocityX, effectiveVelocityY, vertical);
        if (!sharedDistance) endTheFlingOnASnapPosition();
        mFrameScheduler.requestAnimationFrame();
        if (mState == State.flinging && !mScrollAnimator.isFinished()) {
            notifyFlingStarted(vertical ? effectiveVelocityY : effectiveVelocityX);
        }
        return true;
    }

    private void notifyFlingStarted(final float launchVelocityPxPerSec) {
        if (mLayoutManagerBridge != null) {
            mLayoutManagerBridge.onFlingStarted(launchVelocityPxPerSec);
        }
    }

    private void endTheFlingOnASnapPosition() {
        final long command = mSeek.currentCommand();
        final int finalOffset = mScrollAnimator.getFinalOffset();
        if (mMagneticSnapPolicy != null) {
            final float launchVelocity = mScrollAnimator.getLastFlingVelocity();
            final int candidateAdjustment =
                    mLayoutManagerBridge.getMagneticSnapAdjustment(
                            mViewGroup, finalOffset, launchVelocity);
            if (!mSeek.isCurrentCommand(command)) return;
            final int candidateTarget = saturatingAdd(finalOffset, candidateAdjustment);
            final int target =
                    mMagneticSnapPolicy.evaluateTarget(
                            finalOffset, candidateTarget, launchVelocity);
            if (target != finalOffset) {
                if (mLayoutManagerBridge.hasFocalSnap()) {
                    final int position = mLayoutManagerBridge.projectedFocalScrollItem(target);
                    if (!mSeek.isCurrentCommand(command)) return;
                    mItemTarget = position;
                } else if (mLayoutManagerBridge.snapsToItem()) {
                    final int position =
                            mLayoutManagerBridge.projectedScrollItem(mViewGroup, target);
                    if (!mSeek.isCurrentCommand(command)) return;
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
            if (!mSeek.isCurrentCommand(command)) return;
            final int target = saturatingAdd(finalOffset, adjustment);
            final int position = mLayoutManagerBridge.projectedFocalScrollItem(target);
            if (!mSeek.isCurrentCommand(command)) return;
            mItemTarget = position;
            mScrollAnimator.settleFlingWithSpring(target);
            return;
        }
        final int adjustment = mLayoutManagerBridge.getFlingSnapAdjustment(mViewGroup, finalOffset);
        if (!mSeek.isCurrentCommand(command)) return;
        final int target = saturatingAdd(finalOffset, adjustment);
        if (mLayoutManagerBridge.snapsToItem()) {
            final int position = mLayoutManagerBridge.projectedScrollItem(mViewGroup, target);
            if (!mSeek.isCurrentCommand(command)) return;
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
        if (isVertical()) updateYTouchSlop(e1, e2);
        else updateXTouchSlop(e1, e2);

        if (!mTouchSlopExceeded) return false;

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

        final long command = mSeek.currentCommand();
        final int scrollDistance = mLayoutManagerBridge.onSingleTapUp(mViewGroup, view);
        if (!mSeek.isCurrentCommand(command)) return true;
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
        if (getState() == State.scrolling) setState(State.notMoving);
    }

    final void cancelTouchWithoutSnap() {
        clearCaughtMomentum();
        mTouchSlopExceeded = false;
        if (getState() != State.notMoving || !mScrollAnimator.isFinished()) {
            final SettlePolicy previous = mSettlePolicy;
            mSettlePolicy = SettlePolicy.KEEP_ALIGNMENT;
            try {
                setState(State.notMoving);
            } finally {
                mSettlePolicy = previous;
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
                || (mState == State.scrolling && mLayoutManagerBridge.snapsToItem())) {
            return current;
        }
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

    void setState(final State state) {
        moveToState(state);
        requestFrameForUndispatchedScrollState();
    }

    private void moveToState(final State state) {
        if (!mScrollAnimator.isFinished()) mScrollAnimator.forceFinished(true);

        final State previousState = mState;
        final boolean isLeavingRest = previousState.equals(State.notMoving);
        final boolean isChangingHands = state.isAGesture() != mAnimation.isAGesture();
        if (isLeavingRest || isChangingHands) mAnimation.newAnimation(state.isAGesture());

        final int completedDisplacement = mPreviousDisplacement;
        mState = state;
        mItemTarget = LayoutManager.INVALID_POSITION;
        mAnimation.setSeekTarget(
                state == State.seekingTo ? mSeek.scrollToPosition() : Animation.NO_SEEK_TARGET);
        mPreviousDisplacement = 0;
        if (state == State.snapingTo) mConsecutiveSnaps++;
        else if (state != State.notMoving) mConsecutiveSnaps = 0;
        if (state != State.scrolling) mPendingScrollDisplacement = 0;

        if (state != State.notMoving
                || mLayoutManagerBridge == null
                || mSettlePolicy == SettlePolicy.KEEP_ALIGNMENT) {
            if (state == State.notMoving) mConsecutiveSnaps = 0;
            return;
        }
        if (previousState == State.snapingTo
                && (completedDisplacement == 0 || mConsecutiveSnaps >= MAX_CONSECUTIVE_SNAPS)) {
            mConsecutiveSnaps = 0;
            return;
        }

        final long command = mSeek.currentCommand();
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
        if (scrollDistance == 0 || !mSeek.isCurrentCommand(command)) {
            mConsecutiveSnaps = 0;
            return;
        }

        moveToState(State.snapingTo);
        snapIfCurrent(command, target, scrollDistance);
    }

    private void snapIfCurrent(final long command, final int target, final int distance) {
        if (!mSeek.isCurrentCommand(command)) return;
        mItemTarget = target;
        mScrollAnimator.snapTo(distance);
        mFrameScheduler.requestAnimationFrame();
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
        if (mSeek.hasPendingTargetRefresh()) {
            resetMotion(0);
            return;
        }
        if (mScrollAnimator.isFinished()) setState(State.notMoving);
        if (mState == State.notMoving) return;
        if (!mScrollAnimator.computeScrollOffset(frameTimeNanos)) return;

        final long command = mSeek.currentCommand();
        final int currentOffset = mScrollAnimator.getCurrrentOffset();
        final int step = currentOffset - mPreviousDisplacement;
        final int displacement =
                mState == State.seekingTo ? mSeek.clampSeekDisplacement(step) : step;
        if (!mSeek.isCurrentCommand(command)) return;
        mComputedOffsetReady = true;
        mAnimation.setDisplacement(displacement);
        mPreviousDisplacement = currentOffset;
    }

    /** Finalizes frame motion state after layout completes, advancing or settling active seeks. */
    public void onFrameLaidOut() {
        if (mSeek.handleFrameLaidOutBeforeStateSwitch()) {
            mIsInsideAFrame = false;
            return;
        }
        switch (mState) {
            case seekingTo:
                mSeek.continueTheSeek();
                break;
            case animatingTo:
            case flinging:
            case jumpingTo:
            case snapingTo:
                if (mScrollAnimator.isFinished()) setState(State.notMoving);
                break;
            case scrolling:
            case notMoving:
            default:
                break;
        }
        mSeek.finishFrameLaidOutAfterStateSwitch();
        mIsInsideAFrame = false;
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
        return mSeek.smoothScrollToPosition(position, completion);
    }

    final boolean smoothScrollToItemId(
            final long id, final SnapAlignment alignment, final ScrollCompletion completion) {
        return mSeek.smoothScrollToItemId(id, alignment, completion);
    }

    final void updateTrackedPosition(final AdapterUpdate update) {
        mSeek.updateTrackedPosition(update);
    }

    final void cancelItemSeek() {
        cancelItemSeek(ScrollCompletion.Outcome.INTERRUPTED);
    }

    final void cancelItemSeek(final ScrollCompletion.Outcome outcome) {
        mSeek.cancelItemSeek(outcome);
    }

    void clearCaughtMomentum() {
        mCaughtFlingVelocity = 0f;
        mCaughtFlingTimeNanos = 0L;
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

    Animation resetMotion(final int displacement) {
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
        if (e1 == null || e2 == null) return 0;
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
        if (e1 == null || e2 == null) return 0;
        return Math.abs(e1.getY() - e2.getY());
    }

    private void updateYTouchSlop(final MotionEvent e1, final MotionEvent e2) {
        if (!mTouchSlopExceeded) {
            mTouchSlopExceeded = getYTouchSlop(e1, e2) > mScaledTouchSlop;
        }
    }

    private void updateXTouchSlop(final MotionEvent e1, final MotionEvent e2) {
        if (!mTouchSlopExceeded) {
            mTouchSlopExceeded = getXTouchSlop(e1, e2) > mScaledTouchSlop;
        }
    }

    private static final class SeekHost implements AdapterAnimatorSeekCoordinator.Host {
        private final AdapterAnimator mOwner;

        SeekHost(final AdapterAnimator owner) {
            mOwner = owner;
        }

        @Override
        public ViewGroup viewGroup() {
            return mOwner.mViewGroup;
        }

        @Override
        public LayoutManagerBridge bridge() {
            return mOwner.mLayoutManagerBridge;
        }

        @Override
        public ScrollAnimator scroller() {
            return mOwner.mScrollAnimator;
        }

        @Override
        public AnimationFrameScheduler frameScheduler() {
            return mOwner.mFrameScheduler;
        }

        @Override
        public Animation animation() {
            return mOwner.mAnimation;
        }

        @Override
        public State state() {
            return mOwner.mState;
        }

        @Override
        public void setState(final State state) {
            mOwner.setState(state);
        }

        @Override
        public void setItemTarget(final int target) {
            mOwner.mItemTarget = target;
        }

        @Override
        public void setKeepItemAlignment(final boolean keep) {
            mOwner.mSettlePolicy = keep ? SettlePolicy.KEEP_ALIGNMENT : SettlePolicy.AUTO_SNAP;
        }

        @Override
        public void resetMotion(final int displacement) {
            mOwner.resetMotion(displacement);
        }

        @Override
        public void clearCaughtMomentum() {
            mOwner.clearCaughtMomentum();
        }
    }
}
