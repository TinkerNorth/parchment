// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.graphics.Matrix;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.engine.ScrollPhysicsEngine;

/**
 * Android interaction, physics, and child-parking engine behind {@link CardDeckTouchController},
 * registered directly as a {@link CollectionHostExtension}.
 */
final class CardDeckEngine extends CollectionHostExtension implements Runnable {
    private static final float DEFAULT_DENSITY_DPI = 160f;
    private static final long DISMISS_ANIMATION_DURATION_NANOS = 240_000_000L;
    private static final long DETACHED_FRAME_DELAY_MS = 16L;

    final CardDeckTouchController mController;
    final CardDeckStateMachine mState;
    private final ScrollPhysicsEngine mPhysicsX = new ScrollPhysicsEngine();
    private final ScrollPhysicsEngine mPhysicsY = new ScrollPhysicsEngine();
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final Matrix mInverseMatrix = new Matrix();
    private final float[] mTouchPoint = new float[2];
    private final ChildTransformArbiter.Lease mActiveLease = new ChildTransformArbiter.Lease();
    private final ChildTransformArbiter.Lease mNextLease = new ChildTransformArbiter.Lease();
    private View[] mParkedViews = new View[0];
    private int[] mParkedPos = new int[0];
    private long[] mParkedIds = new long[0];
    private long[] mParkedGens = new long[0];
    private float[] mParkedVisuals = new float[0];
    private int mParkedCount;

    AbstractAdapterView<?, ?> mHost;
    private int mTouchSlop = 8;
    private float mDensityDpi = DEFAULT_DENSITY_DPI;
    int mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;

    private final CardDeckPointer mPointer = new CardDeckPointer();
    View mActiveCard;
    View mNextCard;
    private View mTappedBackgroundCard;
    private int mTappedBackgroundPosition = AbstractAdapterView.INVALID_POSITION;
    private int mPendingFocusPosition = AbstractAdapterView.INVALID_POSITION;

    float mBaseTranslationX, mBaseTranslationY, mBaseRotation;
    float mBaseAlpha = 1f;
    float mNextBaseScaleX = 1f;
    float mNextBaseScaleY = 1f;
    private long mActiveBindGeneration, mNextBindGeneration;
    private float mAnimStartX, mAnimStartY;
    private int mLastCardWidth, mLastCardHeight;
    private boolean mAnimationPosted;

    CardDeckEngine(
            @NonNull final CardDeckTouchController controller,
            @NonNull final CardDeckStateMachine state) {
        super(
                CAP_TOUCH | CAP_KEY | CAP_HOST_A11Y | CAP_LIFECYCLE | CAP_CHILD_EVENTS,
                PRIORITY_CARD_DECK);
        mController = controller;
        mState = state;
    }

    void attach(@NonNull final AbstractAdapterView<?, ?> host) {
        if (mHost == host) return;
        final CardDeckTouchController previous = host.mCardDeckController;
        detach();
        // Either neutral progress callback may have installed a newer controller or host.
        if (mHost != null || host.mCardDeckController != previous) return;
        if (previous != null && previous != mController) {
            previous.detach();
            if (mHost != null || host.mCardDeckController != null) return;
        }
        mHost = host;
        final Context context = host.getContext();
        final ViewConfiguration config = ViewConfiguration.get(context);
        mTouchSlop = Math.max(1, config.getScaledTouchSlop());
        final DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        final float density =
                metrics != null && Float.isFinite(metrics.density) && metrics.density > 0f
                        ? metrics.density
                        : 1f;
        mDensityDpi =
                metrics != null && metrics.densityDpi > 0
                        ? metrics.densityDpi
                        : density * DEFAULT_DENSITY_DPI;
        if (!mState.mHasCustomVelocityThreshold) {
            mState.mDismissVelocityThresholdPxPerSec =
                    Math.max(
                            config.getScaledMinimumFlingVelocity() * 3f,
                            CardDeckStateMachine.DEFAULT_DISMISS_VELOCITY_DP_PER_SEC * density);
        }
        host.extensions().register(this);
        host.setCardDeckTouchController(mController);
    }

    void detach() {
        final int position = resetInteraction();
        mPendingFocusPosition = AbstractAdapterView.INVALID_POSITION;
        restoreParkedCards(
                AbstractAdapterView.INVALID_POSITION, AbstractAdapterView.INVALID_ROW_ID, true);
        unregisterFromHost();
        final AbstractAdapterView<?, ?> host = mHost;
        mHost = null;
        if (host != null && host.mCardDeckController == mController) {
            host.setCardDeckTouchController(null);
        }
        notifyNeutralProgress(position);
    }

    void cancelActiveInteraction() {
        notifyNeutralProgress(resetInteraction());
    }

    private int resetInteraction() {
        stopAnimationTicker();
        final int previousState = mState.mState;
        final int previousPosition = mState.mActivePosition;
        final boolean hadProgress =
                previousState == CardDeckStateMachine.STATE_DRAGGING
                        || previousState == CardDeckStateMachine.STATE_SNAPPING_BACK
                        || previousState == CardDeckStateMachine.STATE_DISMISSING
                        || mState.mSwipeProgressX != 0f
                        || mState.mSwipeProgressY != 0f;
        if (previousState == CardDeckStateMachine.STATE_DRAGGING) releaseParentDisallow();
        if (hadProgress) restoreActiveAndNextCards();
        clearTrackingState();
        return hadProgress ? previousPosition : AbstractAdapterView.INVALID_POSITION;
    }

    private void notifyNeutralProgress(final int position) {
        final CardDeckTouchController.OnSwipeProgressListener listener =
                mController.mOnSwipeProgressListener;
        if (listener != null && position != AbstractAdapterView.INVALID_POSITION) {
            listener.onSwipeProgress(position, 0f, 0f, CardDeckTouchController.SwipeDirection.NONE);
        }
    }

    boolean dismiss(@NonNull final CardDeckTouchController.SwipeDirection direction) {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null
                || !host.isEnabled()
                || direction == CardDeckTouchController.SwipeDirection.NONE
                || !mState.isDirectionAllowed(direction.ordinal())) {
            return false;
        }
        final LayoutManager<?> layoutBefore = host.sceneLayout();
        final int generationBefore = layoutBefore != null ? layoutBefore.bindingGeneration() : 0;
        flushOrCancelInFlight();
        final AbstractAdapterView<?, ?> currentHost = mHost;
        if (currentHost != host
                || !currentHost.isEnabled()
                || !mState.isDirectionAllowed(direction.ordinal())) {
            return false;
        }
        final View frontCard = mController.findCardInZOrder(null);
        if (frontCard == null
                || currentHost.mTransformArbiter.activeLeaseOwner(frontCard)
                        != ChildTransformArbiter.OWNER_NONE) return false;
        final int position = currentHost.getPositionForView(frontCard);
        if (position == AbstractAdapterView.INVALID_POSITION
                || !currentHost.isCardDeckTargetFresh(frontCard, position, generationBefore)) {
            return false;
        }
        mActiveCard = frontCard;
        mNextCard = mController.findCardInZOrder(frontCard);
        mState.mActivePosition = position;
        mState.mActiveItemId = mController.resolveItemId(position);
        takeControl(currentHost, frontCard);
        startDismissAnimation(direction, 0f, 0f);
        return true;
    }

    @Nullable
    CardDeckTouchController.DismissedCard undoLastDismiss() {
        if (mState.mUndoSize == 0) return null;
        final AbstractAdapterView<?, ?> host = mHost;
        flushOrCancelInFlight();
        if (mHost != host || !mState.popUndo()) return null;
        final int position = mState.mLastPoppedPosition;
        final long itemId = mState.mLastPoppedItemId;
        final CardDeckTouchController.SwipeDirection previousDirection =
                CardDeckTouchController.toSwipeDirection(mState.mLastPoppedDirection);
        final boolean hadFocus = host != null && host.hasFocus();
        restoreParkedCards(position, itemId, false);
        final CardDeckTouchController.OnCardUndoListener listener = mController.mOnCardUndoListener;
        if (listener != null) listener.onCardUndo(position, itemId, previousDirection);
        if (host != null && mHost == host) {
            scrollAndFocusCard(host, position, hadFocus);
        }
        return new CardDeckTouchController.DismissedCard(position, itemId, previousDirection);
    }

    boolean bringToFront(final int position) {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null || position < 0 || position >= host.getCount()) return false;
        final boolean hadFocus = host.hasFocus();
        flushOrCancelInFlight();
        if (mHost != host || position >= host.getCount()) return false;
        restoreParkedCards(position, Long.MIN_VALUE, false);
        mState.mFocusedPosition = position;
        final long itemId = mController.resolveItemId(position);
        scrollAndFocusCard(host, position, hadFocus);
        final CardDeckTouchController.OnCardFocusListener listener =
                mController.mOnCardFocusListener;
        if (mHost == host && listener != null) listener.onCardFocused(position, itemId);
        return true;
    }

    private void scrollAndFocusCard(
            @NonNull final AbstractAdapterView<?, ?> host,
            final int position,
            final boolean hadFocus) {
        if (position >= 0 && position < host.getCount()) {
            host.scrollToPositionWithOffset(
                    position,
                    mController.computeCenteredOffsetIfNeeded(
                            host, position, mLastCardWidth, mLastCardHeight));
        }
        if (mHost != host) return;
        host.refreshItemMotion();
        if (mHost == host && hadFocus) {
            mPendingFocusPosition = position;
            final LayoutManager<?> layout = host.sceneLayout();
            final View target =
                    layout != null && position >= 0 ? layout.getViewForPosition(position) : null;
            if (target != null && !isParkedDismissedChild(target)) {
                mController.transferFocusToCard(host, target, null);
            }
        }
        host.invalidate();
    }

    boolean isParkedDismissedChild(@Nullable final View view) {
        if (view == null || mParkedCount == 0) return false;
        final AbstractAdapterView<?, ?> host = mHost;
        for (int i = mParkedCount - 1; i >= 0; i--) {
            final View parked = mParkedViews[i];
            if (host == null || parked.getParent() != host) {
                restoreAndRemoveParkedSlot(host, i);
                continue;
            }
            if (parked == view) {
                if (host.mAdapterViewInitializer.getAdapterViewManager().bindGenerationForView(view)
                        != mParkedGens[i]) {
                    removeParkedSlot(i);
                    return false;
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public void run() {
        mAnimationPosted = false;
        final int st = mState.mState;
        if (mHost == null
                || (st != CardDeckStateMachine.STATE_SNAPPING_BACK
                        && st != CardDeckStateMachine.STATE_DISMISSING)
                || mActiveCard == null) {
            return;
        }
        final long nowNanos = ScrollAnimator.defaultNowNanos();
        mPhysicsX.step(nowNanos);
        mPhysicsY.step(nowNanos);
        if (st == CardDeckStateMachine.STATE_SNAPPING_BACK) {
            if (mPhysicsX.isFinished() && mPhysicsY.isFinished()) {
                finishSnapBack();
            } else {
                mController.applyDragVisuals(
                        (float) mPhysicsX.currentOffset(), (float) mPhysicsY.currentOffset(), true);
                scheduleNextAnimationFrame();
            }
            return;
        }
        if (mPhysicsX.isFinished() && mPhysicsY.isFinished()) {
            commitDismiss(
                    CardDeckTouchController.toSwipeDirection(mState.mPendingDismissDirection));
        } else {
            mController.applyDragVisuals(
                    mAnimStartX + (float) mPhysicsX.currentOffset(),
                    mAnimStartY + (float) mPhysicsY.currentOffset(),
                    true);
            scheduleNextAnimationFrame();
        }
    }

    @Override
    boolean onHostTouchEvent(@NonNull final MotionEvent event) {
        return mController.onHostTouchEvent(event);
    }

    @Override
    boolean onHostKeyEvent(
            @NonNull final KeyEvent event, @NonNull final CollectionNavigation navigation) {
        return mController.handleHostKeyEvent(event);
    }

    @Override
    void onPopulateHostAccessibility(@NonNull final AccessibilityNodeInfo info) {
        mController.populateAccessibilityNodeInfo(info);
    }

    @Override
    boolean onPerformHostAccessibilityAction(final int action) {
        return mController.performAccessibilityAction(action);
    }

    @Override
    void onHostEvent(final int event) {
        if (event == HostLifecycleHub.EVENT_LAYOUT_COMPLETE) {
            final int pending = mPendingFocusPosition;
            if (pending == AbstractAdapterView.INVALID_POSITION) return;
            final AbstractAdapterView<?, ?> host = mHost;
            if (host == null) {
                mPendingFocusPosition = AbstractAdapterView.INVALID_POSITION;
                return;
            }
            final LayoutManager<?> layout = host.sceneLayout();
            if (layout != null && layout.mRequests.hasPendingReveal()) return;
            mPendingFocusPosition = AbstractAdapterView.INVALID_POSITION;
            final View rootView = host.getRootView();
            final View rootFocus = rootView != null ? rootView.findFocus() : null;
            if (rootFocus != null && !host.hasFocus()) return;
            final View target = layout != null ? layout.getViewForPosition(pending) : null;
            mController.transferFocusToCard(
                    host, target != null && !isParkedDismissedChild(target) ? target : null, null);
        } else if (event == HostLifecycleHub.EVENT_MOTION_POLICY_CHANGED) {
            cancelActiveInteraction();
        } else if (event == HostLifecycleHub.EVENT_WINDOW_FOCUS_LOST
                || event == HostLifecycleHub.EVENT_DETACHED
                || event == HostLifecycleHub.EVENT_INTERACTION_CANCELLED
                || event == HostLifecycleHub.EVENT_GRID_REFLOW
                || event == HostLifecycleHub.EVENT_STOP_SCROLL) {
            mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;
            flushOrCancelInFlight();
        }
    }

    @Override
    void onItemsUpdated(@NonNull final AdapterUpdate update) {
        if (update.changesStructure()) {
            mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;
            flushOrCancelInFlight();
        }
    }

    @Override
    void onChildRemoved(@NonNull final View child) {
        final AbstractAdapterView<?, ?> host = mHost;
        for (int i = mParkedCount - 1; i >= 0; i--) {
            if (mParkedViews[i] == child) restoreAndRemoveParkedSlot(host, i);
        }
        if (mState.mState == CardDeckStateMachine.STATE_DISMISSING
                && child == mNextCard
                && child != mActiveCard) {
            restoreNextCardScale(
                    host, child, mNextBindGeneration, mNextBaseScaleX, mNextBaseScaleY);
            mNextLease.release();
            mNextCard = null;
            return;
        }
        if (child == mActiveCard || child == mNextCard || child == mTappedBackgroundCard) {
            if (mState.mState == CardDeckStateMachine.STATE_DISMISSING && child == mActiveCard) {
                flushOrCancelInFlight();
            } else {
                cancelActiveInteraction();
            }
        }
    }

    boolean handleActionDown(
            @NonNull final AbstractAdapterView<?, ?> host, @NonNull final MotionEvent event) {
        if (mState.mState == CardDeckStateMachine.STATE_SNAPPING_BACK
                && mActiveCard != null
                && mActiveCard.getParent() == host
                && ViewHitTest.isPointInTransformedChild(
                        host,
                        mActiveCard,
                        event.getX(),
                        event.getY(),
                        mInverseMatrix,
                        mTouchPoint)) {
            stopAnimationTicker();
            mPointer.begin(event, mState.mCurrentDx, mState.mCurrentDy);
            mState.mState = CardDeckStateMachine.STATE_DRAGGING;
            final ViewParent parent = host.getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
            return true;
        }
        flushOrCancelInFlight();
        final AbstractAdapterView<?, ?> currentHost = mHost;
        if (currentHost != host
                || !currentHost.isEnabled()
                || !currentHost.isCardDeckTargetFresh(null, 0, Integer.MIN_VALUE)) {
            return false;
        }
        final View frontCard = mController.findCardInZOrder(null);
        if (frontCard == null
                || currentHost.mTransformArbiter.activeLeaseOwner(frontCard)
                        != ChildTransformArbiter.OWNER_NONE) return false;
        final View hitCard =
                ViewHitTest.findTopTransformedChild(
                        currentHost,
                        event.getX(),
                        event.getY(),
                        null,
                        true,
                        mInverseMatrix,
                        mTouchPoint);
        if (hitCard == null) return false;
        if (hitCard == frontCard) {
            final int position = currentHost.getPositionForView(frontCard);
            if (position == AbstractAdapterView.INVALID_POSITION
                    || !currentHost.isCardDeckTargetFresh(frontCard, position, Integer.MIN_VALUE)) {
                return false;
            }
            mActiveCard = frontCard;
            mNextCard = mController.findCardInZOrder(frontCard);
            mState.mActivePosition = position;
            mState.mActiveItemId = mController.resolveItemId(position);
            mPointer.begin(event, 0f, 0f);
            mState.mState = CardDeckStateMachine.STATE_TRACKING_FRONT;
            return false;
        }
        if (mController.mTapBackgroundToFocusEnabled) {
            final int bgPosition = currentHost.getPositionForView(hitCard);
            if (bgPosition != AbstractAdapterView.INVALID_POSITION) {
                mTappedBackgroundCard = hitCard;
                mTappedBackgroundPosition = bgPosition;
                mPointer.select(event, 0, 0f, 0f);
                mState.mState = CardDeckStateMachine.STATE_TRACKING_BACKGROUND;
            }
        }
        return false;
    }

    @Override
    boolean canSwipeHorizontally(final int direction) {
        return mState.mState == CardDeckStateMachine.STATE_TRACKING_FRONT
                && mState.isDirectionAllowed(
                        direction == View.FOCUS_LEFT
                                ? CardDeckStateMachine.DIR_LEFT
                                : CardDeckStateMachine.DIR_RIGHT);
    }

    boolean handleActionMove(
            @NonNull final AbstractAdapterView<?, ?> host, @NonNull final MotionEvent event) {
        final int pointerIndex = event.findPointerIndex(mPointer.mId);
        if (pointerIndex < 0) return mState.mState == CardDeckStateMachine.STATE_DRAGGING;
        final float x = event.getX(pointerIndex);
        final float y = event.getY(pointerIndex);
        final float dx = x - mPointer.mDownX;
        final float dy = y - mPointer.mDownY;
        if (mState.mState == CardDeckStateMachine.STATE_TRACKING_BACKGROUND) {
            if (host.mTouchCoordinator.isDisallowInterceptActive()
                    || Math.hypot(dx, dy) > mTouchSlop) {
                clearTrackingState();
            }
            return false;
        }
        mPointer.move(event, x, y);
        if (mState.mState == CardDeckStateMachine.STATE_TRACKING_FRONT) {
            if (host.mTouchCoordinator.isDisallowInterceptActive()) {
                clearTrackingState();
                return false;
            }
            if (Math.hypot(dx, dy) <= mTouchSlop) return false;
            final int initialDir = CardDeckStateMachine.resolveDragDirection(dx, dy);
            if (!mState.isDirectionAllowed(initialDir)
                    || mActiveCard == null
                    || mActiveCard.getParent() != host
                    || host.mTransformArbiter.activeLeaseOwner(mActiveCard)
                            != ChildTransformArbiter.OWNER_NONE) {
                clearTrackingState();
                return false;
            }
            takeControl(host, mActiveCard);
            mState.mState = CardDeckStateMachine.STATE_DRAGGING;
            host.mTouchCoordinator.cancelCollectionTouch(event);
            if (mHost == null || mState.mState != CardDeckStateMachine.STATE_DRAGGING) return false;
            final ViewParent parent = mHost.getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
            mController.applyDragVisuals(dx, dy, true);
            return true;
        }
        if (mState.mState == CardDeckStateMachine.STATE_DRAGGING) {
            mController.applyDragVisuals(dx, dy, true);
            return true;
        }
        return false;
    }

    boolean handlePointerDown() {
        if (mState.mState == CardDeckStateMachine.STATE_TRACKING_BACKGROUND) {
            clearTrackingState();
            return false;
        }
        return mState.mState == CardDeckStateMachine.STATE_DRAGGING;
    }

    boolean handlePointerUp(@NonNull final MotionEvent event) {
        final int pointerIndex = event.getActionIndex();
        final boolean dragging = mState.mState == CardDeckStateMachine.STATE_DRAGGING;
        if (event.getPointerId(pointerIndex) != mPointer.mId) return dragging;
        if (mState.mState == CardDeckStateMachine.STATE_TRACKING_BACKGROUND) {
            clearTrackingState();
            return false;
        }
        if (event.getPointerCount() > 1
                && (dragging || mState.mState == CardDeckStateMachine.STATE_TRACKING_FRONT)) {
            mPointer.select(
                    event,
                    pointerIndex == 0 ? 1 : 0,
                    dragging ? mState.mCurrentDx : event.getX(pointerIndex) - mPointer.mDownX,
                    dragging ? mState.mCurrentDy : event.getY(pointerIndex) - mPointer.mDownY);
            return dragging;
        }
        if (dragging) return handleActionUp(event);
        clearTrackingState();
        return false;
    }

    boolean handleActionUp(@NonNull final MotionEvent event) {
        if (mState.mState == CardDeckStateMachine.STATE_TRACKING_BACKGROUND) {
            final int targetPosition = mTappedBackgroundPosition;
            final boolean disallowed =
                    mHost != null && mHost.mTouchCoordinator.isDisallowInterceptActive();
            clearTrackingState();
            if (!disallowed
                    && targetPosition >= 0
                    && mHost != null
                    && targetPosition < mHost.getCount()) {
                mHost.mTouchCoordinator.cancelCollectionTouch(event);
                bringToFront(targetPosition);
                return true;
            }
            return false;
        }
        if (mState.mState == CardDeckStateMachine.STATE_TRACKING_FRONT) {
            clearTrackingState();
            return false;
        }
        if (mState.mState != CardDeckStateMachine.STATE_DRAGGING) return false;
        mPointer.finish(event, mState);
        final float vx = mPointer.mVelocityX;
        final float vy = mPointer.mVelocityY;
        releaseParentDisallow();
        final float cardW = mActiveCard != null ? Math.max(1f, mActiveCard.getWidth()) : 1f;
        final float cardH = mActiveCard != null ? Math.max(1f, mActiveCard.getHeight()) : 1f;
        final int commitCode =
                mState.evaluateReleaseCommitDirection(
                        mState.mCurrentDx, mState.mCurrentDy, vx, vy, cardW, cardH);
        if (commitCode != CardDeckStateMachine.DIR_NONE) {
            startDismissAnimation(
                    CardDeckTouchController.toSwipeDirection(commitCode),
                    mState.mCurrentDx,
                    mState.mCurrentDy);
        } else {
            startSnapBackAnimation(mState.mCurrentDx, mState.mCurrentDy, vx, vy);
        }
        return true;
    }

    boolean handleActionCancel() {
        if (mState.mState == CardDeckStateMachine.STATE_DRAGGING) {
            mPointer.clear();
            releaseParentDisallow();
            startSnapBackAnimation(mState.mCurrentDx, mState.mCurrentDy, 0f, 0f);
            return true;
        }
        clearTrackingState();
        return false;
    }

    private void flushOrCancelInFlight() {
        if (mState.mState == CardDeckStateMachine.STATE_DISMISSING) {
            final int dirCode = mState.mPendingDismissDirection;
            if (dirCode == CardDeckStateMachine.DIR_NONE) cancelActiveInteraction();
            else commitDismiss(CardDeckTouchController.toSwipeDirection(dirCode));
        } else if (mState.mState != CardDeckStateMachine.STATE_IDLE) {
            cancelActiveInteraction();
        }
    }

    private void takeControl(final AbstractAdapterView<?, ?> host, final View activeCard) {
        final ChildTransformArbiter arbiter = host.mTransformArbiter;
        if (host.mItemTransitions != null) host.mItemTransitions.releaseTrack(activeCard);
        mActiveLease.claim(
                arbiter,
                activeCard,
                ChildTransformArbiter.OWNER_CARD_DECK,
                ChildTransformArbiter.PROP_ALL);
        mBaseTranslationX = activeCard.getTranslationX();
        mBaseTranslationY = activeCard.getTranslationY();
        mBaseRotation = activeCard.getRotation();
        mBaseAlpha = activeCard.getAlpha();
        mActiveBindGeneration =
                host.mAdapterViewInitializer
                        .getAdapterViewManager()
                        .bindGenerationForView(activeCard);
        if (activeCard.getWidth() > 0) mLastCardWidth = activeCard.getWidth();
        if (activeCard.getHeight() > 0) mLastCardHeight = activeCard.getHeight();
        if (mNextCard == null) return;
        if (arbiter.activeLeaseOwner(mNextCard) != ChildTransformArbiter.OWNER_NONE) {
            mNextCard = null;
            return;
        }
        mNextLease.claim(
                arbiter,
                mNextCard,
                ChildTransformArbiter.OWNER_CARD_DECK,
                ChildTransformArbiter.PROP_SCALE);
        mNextBaseScaleX = mNextCard.getScaleX();
        mNextBaseScaleY = mNextCard.getScaleY();
        mNextBindGeneration =
                host.mAdapterViewInitializer
                        .getAdapterViewManager()
                        .bindGenerationForView(mNextCard);
    }

    private void startSnapBackAnimation(
            final float startDx, final float startDy, final float vx, final float vy) {
        if ((mHost != null && mHost.refreshAndReadReducedMotion())
                || (startDx == 0f && startDy == 0f && vx == 0f && vy == 0f)) {
            finishSnapBack();
            return;
        }
        final long nowNanos = ScrollAnimator.defaultNowNanos();
        mPhysicsX.startCriticalSpring(
                startDx,
                0.0,
                vx,
                ScrollPhysicsEngine.chooseSnapOmega(-startDx, vx, mDensityDpi),
                nowNanos);
        mPhysicsY.startCriticalSpring(
                startDy,
                0.0,
                vy,
                ScrollPhysicsEngine.chooseSnapOmega(-startDy, vy, mDensityDpi),
                nowNanos);
        if (mPhysicsX.isFinished() && mPhysicsY.isFinished()) {
            finishSnapBack();
            return;
        }
        mState.mState = CardDeckStateMachine.STATE_SNAPPING_BACK;
        scheduleNextAnimationFrame();
    }

    private void startDismissAnimation(
            @NonNull final CardDeckTouchController.SwipeDirection direction,
            final float startDx,
            final float startDy) {
        mState.mPendingDismissDirection = direction.ordinal();
        final float hostW = mHost != null ? Math.max(1f, mHost.getWidth()) : 1f;
        final float hostH = mHost != null ? Math.max(1f, mHost.getHeight()) : 1f;
        final float cardW = mActiveCard != null ? Math.max(1f, mActiveCard.getWidth()) : hostW;
        final float cardH = mActiveCard != null ? Math.max(1f, mActiveCard.getHeight()) : hostH;
        if (!mState.computeExitTarget(
                direction.ordinal(), startDx, startDy, hostW, hostH, cardW, cardH)) {
            finishSnapBack();
            return;
        }
        if (mHost != null && mHost.refreshAndReadReducedMotion()) {
            commitDismiss(direction);
            return;
        }
        mAnimStartX = startDx;
        mAnimStartY = startDy;
        final long nowNanos = ScrollAnimator.defaultNowNanos();
        mPhysicsX.startDecelerate(
                mState.mDismissTargetX - startDx, DISMISS_ANIMATION_DURATION_NANOS, nowNanos);
        mPhysicsY.startDecelerate(
                mState.mDismissTargetY - startDy, DISMISS_ANIMATION_DURATION_NANOS, nowNanos);
        if (mPhysicsX.isFinished() && mPhysicsY.isFinished()) {
            commitDismiss(direction);
            return;
        }
        mState.mState = CardDeckStateMachine.STATE_DISMISSING;
        scheduleNextAnimationFrame();
    }

    private void finishSnapBack() {
        cancelActiveInteraction();
    }

    private void commitDismiss(@NonNull final CardDeckTouchController.SwipeDirection direction) {
        stopAnimationTicker();
        final View activeCard = mActiveCard;
        final View nextCard = mNextCard;
        final int position = mState.mActivePosition;
        final long itemId = mState.mActiveItemId;
        final AbstractAdapterView<?, ?> host = mHost;
        final float baseTx = mBaseTranslationX, baseTy = mBaseTranslationY;
        final float baseRot = mBaseRotation, baseAlpha = mBaseAlpha;
        final float nextBaseScaleX = mNextBaseScaleX, nextBaseScaleY = mNextBaseScaleY;
        final long activeBindGen = mActiveBindGeneration, nextBindGen = mNextBindGeneration;
        final float targetX = mState.mDismissTargetX, targetY = mState.mDismissTargetY;
        final boolean hadFocus =
                host != null && (host.hasFocus() || (activeCard != null && activeCard.hasFocus()));

        if (activeCard != null && host != null && activeCard.getParent() == host) {
            activeCard.setTranslationX(baseTx + targetX);
            activeCard.setTranslationY(baseTy + targetY);
            activeCard.setAlpha(0f);
            parkActiveCard(
                    activeCard,
                    position,
                    itemId,
                    baseTx,
                    baseTy,
                    baseRot,
                    baseAlpha,
                    host.mAdapterViewInitializer
                            .getAdapterViewManager()
                            .bindGenerationForView(activeCard));
        } else {
            restoreCardVisuals(host, activeCard, activeBindGen, baseTx, baseTy, baseRot, baseAlpha);
        }
        if (nextCard != null && (host == null || nextCard.getParent() == host)) {
            restoreNextCardScale(host, nextCard, nextBindGen, nextBaseScaleX, nextBaseScaleY);
        }
        clearTrackingState();
        mState.pushUndo(position, itemId, direction.ordinal());
        notifyNeutralProgress(position);
        final CardDeckTouchController.OnCardDismissedListener dismissedListener =
                mController.mOnCardDismissedListener;
        if (dismissedListener != null
                && position != AbstractAdapterView.INVALID_POSITION
                && direction != CardDeckTouchController.SwipeDirection.NONE) {
            dismissedListener.onCardDismissed(position, itemId, direction);
        }
        if (host != null && mHost == host) {
            if (!host.isLayoutRequested()) host.refreshItemMotion();
            if (mHost != host) return;
            if (hadFocus) mController.transferFocusToCard(host, null, activeCard);
            else if (activeCard != null && activeCard.hasFocus()) activeCard.clearFocus();
            host.invalidate();
        }
    }

    private void restoreParkedCards(final int position, final long itemId, final boolean clearAll) {
        if (mParkedCount == 0) return;
        final AbstractAdapterView<?, ?> host = mHost;
        if (clearAll) {
            for (int i = mParkedCount - 1; i >= 0; i--) restoreAndRemoveParkedSlot(host, i);
            return;
        }
        if (itemId == Long.MIN_VALUE) {
            for (int i = mParkedCount - 1; i >= 0; i--) {
                if (mParkedPos[i] == position
                        || (host != null
                                && mParkedViews[i].getParent() == host
                                && host.getPositionForView(mParkedViews[i]) == position)) {
                    restoreAndRemoveParkedSlot(host, i);
                }
            }
            return;
        }
        int matchIndex = -1;
        if (itemId != AbstractAdapterView.INVALID_ROW_ID) {
            for (int i = mParkedCount - 1; i >= 0; i--) {
                if (mParkedPos[i] == position && mParkedIds[i] == itemId) {
                    matchIndex = i;
                    break;
                }
                if (matchIndex < 0 && mParkedIds[i] == itemId) matchIndex = i;
            }
        }
        if (matchIndex < 0) {
            for (int i = mParkedCount - 1; i >= 0; i--) {
                if (mParkedPos[i] == position) {
                    matchIndex = i;
                    break;
                }
            }
        }
        if (matchIndex >= 0) restoreAndRemoveParkedSlot(host, matchIndex);
    }

    private void parkActiveCard(
            final View view,
            final int pos,
            final long id,
            final float tx,
            final float ty,
            final float rot,
            final float alpha,
            final long gen) {
        for (int i = mParkedCount - 1; i >= 0; i--) {
            if (mParkedViews[i] == view) removeParkedSlot(i);
        }
        final int n = mParkedCount;
        if (n == mParkedViews.length) {
            final int cap = Math.max(4, n * 2);
            mParkedViews = java.util.Arrays.copyOf(mParkedViews, cap);
            mParkedPos = java.util.Arrays.copyOf(mParkedPos, cap);
            mParkedIds = java.util.Arrays.copyOf(mParkedIds, cap);
            mParkedGens = java.util.Arrays.copyOf(mParkedGens, cap);
            mParkedVisuals = java.util.Arrays.copyOf(mParkedVisuals, cap * 4);
        }
        mParkedViews[n] = view;
        mParkedPos[n] = pos;
        mParkedIds[n] = id;
        mParkedGens[n] = gen;
        final int v = n * 4;
        mParkedVisuals[v] = tx;
        mParkedVisuals[v + 1] = ty;
        mParkedVisuals[v + 2] = rot;
        mParkedVisuals[v + 3] = alpha;
        mParkedCount = n + 1;
    }

    private void removeParkedSlot(final int idx) {
        final int last = --mParkedCount;
        if (idx != last) {
            mParkedViews[idx] = mParkedViews[last];
            mParkedPos[idx] = mParkedPos[last];
            mParkedIds[idx] = mParkedIds[last];
            mParkedGens[idx] = mParkedGens[last];
            System.arraycopy(mParkedVisuals, last * 4, mParkedVisuals, idx * 4, 4);
        }
        mParkedViews[last] = null;
    }

    private void restoreAndRemoveParkedSlot(final AbstractAdapterView<?, ?> host, final int idx) {
        final View view = mParkedViews[idx];
        final long gen = mParkedGens[idx];
        final int v = idx * 4;
        final float tx = mParkedVisuals[v];
        final float ty = mParkedVisuals[v + 1];
        final float rot = mParkedVisuals[v + 2];
        final float alpha = mParkedVisuals[v + 3];
        removeParkedSlot(idx);
        restoreCardVisuals(host, view, gen, tx, ty, rot, alpha);
    }

    private void restoreActiveAndNextCards() {
        restoreCardVisuals(
                mHost,
                mActiveCard,
                mActiveBindGeneration,
                mBaseTranslationX,
                mBaseTranslationY,
                mBaseRotation,
                mBaseAlpha);
        restoreNextCardScale(
                mHost, mNextCard, mNextBindGeneration, mNextBaseScaleX, mNextBaseScaleY);
    }

    private static void restoreCardVisuals(
            final AbstractAdapterView<?, ?> host,
            final View view,
            final long gen,
            final float tx,
            final float ty,
            final float rot,
            final float alpha) {
        if (view != null
                && (host == null
                        || host.mAdapterViewInitializer
                                        .getAdapterViewManager()
                                        .bindGenerationForView(view)
                                == gen)) {
            view.setTranslationX(tx);
            view.setTranslationY(ty);
            view.setRotation(rot);
            view.setAlpha(alpha);
        }
    }

    private static void restoreNextCardScale(
            final AbstractAdapterView<?, ?> host,
            final View card,
            final long gen,
            final float sx,
            final float sy) {
        if (card != null
                && (host == null
                        || host.mAdapterViewInitializer
                                        .getAdapterViewManager()
                                        .bindGenerationForView(card)
                                == gen)) {
            card.setScaleX(sx);
            card.setScaleY(sy);
        }
    }

    private void releaseParentDisallow() {
        final ViewParent parent = mHost != null ? mHost.getParent() : null;
        if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
    }

    private void clearTrackingState() {
        mPointer.clear();
        mActiveLease.release();
        mNextLease.release();
        mState.resetTracking();
        mActiveCard = null;
        mNextCard = null;
        mTappedBackgroundCard = null;
        mActiveBindGeneration = 0L;
        mNextBindGeneration = 0L;
        mTappedBackgroundPosition = AbstractAdapterView.INVALID_POSITION;
        mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    }

    private void scheduleNextAnimationFrame() {
        if (mAnimationPosted || mHost == null) return;
        mAnimationPosted = true;
        if (mHost.isAttachedToWindow()) mHost.postOnAnimation(this);
        else mMainHandler.postDelayed(this, DETACHED_FRAME_DELAY_MS);
    }

    private void stopAnimationTicker() {
        mAnimationPosted = false;
        if (mHost != null) mHost.removeCallbacks(this);
        mMainHandler.removeCallbacks(this);
    }
}
