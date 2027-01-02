// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Adapter;
import android.widget.ListAdapter;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.R;
import mobi.parchment.widget.haptics.HapticDetentController;
import mobi.parchment.widget.haptics.HapticDetentType;

final class ItemGestures extends CollectionHostExtension implements EdgeAutoScroller.Host {
    private static final int STATE_IDLE = 0;
    private static final int STATE_TRACKING = 1;
    private static final int STATE_DRAGGING = 2;
    private static final int STATE_SWIPING = 3;

    private final AbstractAdapterView<?, ?> mView;
    private final OnItemGestureListener mListener;
    private final ItemGestureBounds mBounds;
    private final LayoutManager<?> mLayout;
    private final int mSlop;
    final EdgeAutoScroller mAutoScroller;
    private final ChildTransformArbiter.Lease mTransformLease = new ChildTransformArbiter.Lease();

    private int mState = STATE_IDLE;
    private View mRow;
    private View mDropTarget;
    private int mDropPosition = LayoutManager.INVALID_POSITION;
    private int mPosition;
    private float mStartX, mStartY, mX, mY, mTranslationX, mTranslationY;
    private float mTranslationZ;
    private boolean mOwnsTouch;
    private boolean mSwipeThresholdCrossed;
    private int mScrolled;
    private boolean mKeyboardReordering;
    private int mMoveTarget = LayoutManager.INVALID_POSITION;
    private boolean mMoveNotified;
    private int mSession;
    private int mHandledKey = KeyEvent.KEYCODE_UNKNOWN;

    ItemGestures(
            final AbstractAdapterView<?, ?> view,
            final OnItemGestureListener listener,
            final LayoutManager<?> layout) {
        super(
                CAP_TOUCH
                        | CAP_MODAL_KEY
                        | CAP_LONG_CLICK
                        | CAP_OVERLAY
                        | CAP_ITEM_A11Y
                        | CAP_LIFECYCLE,
                PRIORITY_ITEM_GESTURE);
        mView = view;
        mListener = listener;
        mBounds = new ItemGestureBounds(view);
        mLayout = layout;
        mSlop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
        final float maxSpeed =
                EdgeAutoScrollMath.computeMaxSpeedPxPerSec(
                        view.getResources().getDisplayMetrics().density);
        mAutoScroller = new EdgeAutoScroller(view, this, mSlop, maxSpeed);
        view.extensions().register(this);
    }

    void detach() {
        cancel();
        unregisterFromHost();
    }

    @Override
    boolean onHostTouchEvent(@NonNull final MotionEvent event) {
        return touch(event);
    }

    @Override
    boolean onItemLongClick(@NonNull final View row, final int position) {
        return pickUp(row);
    }

    @Override
    void onHostEvent(final int event) {
        if (event == HostLifecycleHub.EVENT_MOTION_POLICY_CHANGED
                || event == HostLifecycleHub.EVENT_WINDOW_FOCUS_LOST
                || event == HostLifecycleHub.EVENT_DETACHED
                || event == HostLifecycleHub.EVENT_INTERACTION_CANCELLED
                || event == HostLifecycleHub.EVENT_GRID_REFLOW
                || event == HostLifecycleHub.EVENT_STOP_SCROLL) {
            cancel();
        }
    }

    @Override
    void onItemsUpdated(@NonNull final AdapterUpdate update) {
        if (!acceptMoveNotification(update)) cancel();
    }

    boolean acceptMoveNotification(@Nullable final AdapterUpdate update) {
        if (mMoveTarget == LayoutManager.INVALID_POSITION || mMoveNotified) return false;
        if (update != null && update.mapPosition(mPosition) != mMoveTarget) return false;
        mMoveNotified = true;
        return true;
    }

    boolean touch(final MotionEvent event) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            begin(event);
            return false;
        }
        if (mState == STATE_IDLE) return false;
        mX = event.getX();
        mY = event.getY();
        if (action == MotionEvent.ACTION_POINTER_DOWN
                || action == MotionEvent.ACTION_CANCEL
                || !mView.isEnabled()) {
            final boolean consumed = mOwnsTouch;
            cancel();
            return consumed;
        }
        if (action == MotionEvent.ACTION_MOVE && mState == STATE_TRACKING) classifyMove();
        if (mState == STATE_TRACKING || mState == STATE_IDLE) {
            if (action == MotionEvent.ACTION_UP) cancel();
            return false;
        }
        if (!mOwnsTouch) {
            mOwnsTouch = true;
            mView.mTouchCoordinator.cancelCollectionTouch(event);
            if (!mOwnsTouch) return true;
            final ViewParent parent = mView.getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
        }
        if (action == MotionEvent.ACTION_UP) {
            drop();
        } else if (action == MotionEvent.ACTION_MOVE) {
            followPointer();
        }
        return true;
    }

    private void begin(final MotionEvent event) {
        cancel();
        if (!mView.isEnabled()) return;
        mX = event.getX();
        mY = event.getY();
        mStartX = mX;
        mStartY = mY;
        mRow = hit(null);
        if (mRow == null) return;
        mPosition = mView.getPositionForView(mRow);
        if (!eligible(mPosition)) {
            mRow = null;
            return;
        }
        mState = STATE_TRACKING;
    }

    @Override
    boolean canSwipeHorizontally(final int direction) {
        return mState == STATE_TRACKING
                && mLayout.isVerticalScroll()
                && permitsSwipe(mPosition, direction);
    }

    // Permission and handle callbacks can cancel this gesture or install a new one on the same row.
    private boolean isCurrent(final int session) {
        return session == mSession;
    }

    private boolean permitsSwipe(final int position, final int direction) {
        final int session = mSession;
        return mListener.canSwipe(position, direction) && isCurrent(session);
    }

    private void classifyMove() {
        final float across = mLayout.isVerticalScroll() ? mX - mStartX : mY - mStartY;
        final float along = mLayout.isVerticalScroll() ? mY - mStartY : mX - mStartX;
        final float absAcross = Math.abs(across);
        final float absAlong = Math.abs(along);
        if (Math.max(absAcross, absAlong) <= mSlop) return;
        final int session = mSession;
        final boolean accepted =
                absAcross > absAlong && mListener.canSwipe(mPosition, swipeDirection(across));
        if (!isCurrent(session)) return;
        if (accepted && claimRowLease()) {
            mState = STATE_SWIPING;
        } else {
            cancel();
        }
    }

    private boolean claimRowLease() {
        final ChildTransformArbiter arbiter = mView.mTransformArbiter;
        if (mRow == null || arbiter.activeLeaseOwner(mRow) != ChildTransformArbiter.OWNER_NONE) {
            return false;
        }
        if (mView.mItemTransitions != null) mView.mItemTransitions.releaseTrack(mRow);
        mTranslationX = mRow.getTranslationX();
        mTranslationY = mRow.getTranslationY();
        mTransformLease.claim(
                arbiter,
                mRow,
                ChildTransformArbiter.OWNER_ITEM_GESTURE,
                ChildTransformArbiter.PROP_TRANSLATION | ChildTransformArbiter.PROP_ELEVATION);
        return true;
    }

    boolean pickUp(final View row) {
        if (mState != STATE_TRACKING || row != mRow) return false;
        final int session = mSession;
        if (!mListener.canDrag(mPosition) || !isCurrent(session)) return false;
        final View item = mView.mAdapterViewInitializer.getAdapterViewManager().adapterContent(row);
        final View handle = mListener.getDragHandle(item, mPosition);
        if (!isCurrent(session) || handle == null || !handle.isEnabled()) {
            return false;
        }
        if (!mBounds.contains(item, handle, mStartX, mStartY)) return false;
        if (!claimRowLease()) return false;
        beginDragElevation(row, true);
        return true;
    }

    boolean pickUpFromKeyboard(final View row) {
        if (mState != STATE_IDLE || row == null || !mView.isEnabled()) return false;
        final int pos = mView.getPositionForView(row);
        final int session = mSession;
        if (!eligible(pos) || !mListener.canDrag(pos) || !isCurrent(session)) return false;
        final View item = mView.mAdapterViewInitializer.getAdapterViewManager().adapterContent(row);
        final View handle = mListener.getDragHandle(item, pos);
        if (handle == null || !handle.isEnabled() || !isCurrent(session)) return false;
        mRow = row;
        if (!claimRowLease()) {
            mRow = null;
            return false;
        }
        mPosition = pos;
        mKeyboardReordering = true;
        beginDragElevation(row, false);
        return true;
    }

    private void beginDragElevation(final View row, final boolean disallowParentIntercept) {
        mState = STATE_DRAGGING;
        elevate(row);
        if (disallowParentIntercept) {
            final ViewParent parent = mView.getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
        }
        final HapticDetentController haptic =
                mView.mFramePipeline.mTelemetry.getHapticDetentController();
        if (haptic != null) haptic.trigger(mView, HapticDetentType.DRAG_START);
    }

    private void elevate(final View row) {
        mTranslationZ = row.getTranslationZ();
        float front = row.getZ();
        for (int index = 0; index < mView.getChildCount(); index++) {
            front = Math.max(front, mView.getChildAt(index).getZ());
        }
        row.setTranslationZ(front - row.getElevation() + 1f);
    }

    boolean moveItem(final int fromPosition, final int toPosition) {
        final int session = mSession;
        if (fromPosition == toPosition
                || !eligible(fromPosition)
                || !eligible(toPosition)
                || !mListener.canDrag(fromPosition)
                || !isCurrent(session)) {
            return false;
        }
        cancel();
        if (!mListener.onMove(fromPosition, toPosition)) return false;
        final HapticDetentController haptic =
                mView.mFramePipeline.mTelemetry.getHapticDetentController();
        if (haptic != null) haptic.trigger(mView, HapticDetentType.SNAP_TICK);
        return true;
    }

    // The listener owns adapter mutations. Accept one synchronous publication only when
    // it moves this exact stable item to the requested destination.
    private boolean moveFromKeyboard(final int target, final int session) {
        if (!isCurrent(session) || mMoveTarget != LayoutManager.INVALID_POSITION) return false;
        final Adapter adapter = mView.getAdapter();
        if (adapter == null) return false;
        final boolean stable = adapter.hasStableIds();
        if (!isCurrent(session)) return false;
        if (!stable) return mListener.onMove(mPosition, target);
        final long id = adapter.getItemId(mPosition);
        if (!isCurrent(session)) return false;
        mMoveTarget = target;
        mMoveNotified = false;
        boolean accepted = false;
        try {
            accepted =
                    mListener.onMove(mPosition, target)
                            && isCurrent(session)
                            && (!mMoveNotified
                                    || (target < adapter.getCount()
                                            && adapter.getItemId(target) == id));
            return accepted;
        } finally {
            if (isCurrent(session)) {
                mMoveTarget = LayoutManager.INVALID_POSITION;
                if (!accepted && mMoveNotified) cancel();
            }
        }
    }

    @Override
    boolean onHostKeyEvent(
            @NonNull final KeyEvent event, @NonNull final CollectionNavigation navigation) {
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && mHandledKey == keyCode) {
            mHandledKey = KeyEvent.KEYCODE_UNKNOWN;
            return true;
        }
        if (!mKeyboardReordering || action != KeyEvent.ACTION_DOWN || !mView.isEnabled()) {
            return false;
        }
        final View focused = mView.getFocusedChild();
        if (focused != null && mView.getPositionForView(focused) != mPosition) {
            cancel();
            return false;
        }
        final int session = mSession;
        if (!eligible(mPosition) || !mListener.canDrag(mPosition)) {
            if (isCurrent(session)) cancel();
            return false;
        }
        if (!isCurrent(session) || !event.hasNoModifiers()) return false;
        if (keyCode == KeyEvent.KEYCODE_BACK
                || keyCode == KeyEvent.KEYCODE_BUTTON_B
                || keyCode == KeyEvent.KEYCODE_ESCAPE
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                || keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            if (event.getRepeatCount() == 0) {
                cancel();
                mView.playSoundEffect(SoundEffectConstants.CLICK);
            }
            mHandledKey = keyCode;
            return true;
        }
        if (CollectionNavigation.isDirectionalKey(keyCode)) {
            final int target = navigation.neighborForKey(mPosition, keyCode);
            if (target != LayoutManager.INVALID_POSITION
                    && eligible(target)
                    && moveFromKeyboard(target, session)) {
                if (!isCurrent(session)) return true;
                restoreTranslation();
                mTransformLease.release();
                mPosition = target;
                final int direction = CollectionNavigation.focusDirection(keyCode);
                final boolean repeating = event.getRepeatCount() > 0;
                mView.mFocusCoordinator.focusItem(target, direction, repeating, false);
                if (!isCurrent(session)) return true;
                mRow = mLayout.getViewForPosition(target);
                if (mRow != null) {
                    if (!claimRowLease()) {
                        mRow = null;
                        cancel();
                        return true;
                    }
                    elevate(mRow);
                }
                final HapticDetentController haptic =
                        mView.mFramePipeline.mTelemetry.getHapticDetentController();
                if (haptic != null) haptic.trigger(mView, HapticDetentType.SNAP_TICK);
                mView.mInputRouter.playNavigationSound(direction, repeating);
            }
            if (mSession == session) mHandledKey = keyCode;
            return true;
        }
        return false;
    }

    private void followPointer() {
        final boolean vertical = mLayout.isVerticalScroll();
        if (mRow != null) {
            if (mState == STATE_DRAGGING || vertical)
                mRow.setTranslationX(mTranslationX + mX - mStartX - (vertical ? 0 : mScrolled));
            if (mState == STATE_DRAGGING || !vertical)
                mRow.setTranslationY(mTranslationY + mY - mStartY - (vertical ? mScrolled : 0));
        }
        if (mState == STATE_SWIPING) {
            if (mRow != null) {
                final float distance = vertical ? mX - mStartX : mY - mStartY;
                final int breadth = vertical ? mRow.getWidth() : mRow.getHeight();
                final boolean crossed = Math.abs(distance) >= Math.max(mSlop, breadth / 2f);
                if (crossed && !mSwipeThresholdCrossed) {
                    mSwipeThresholdCrossed = true;
                    final HapticDetentController haptic =
                            mView.mFramePipeline.mTelemetry.getHapticDetentController();
                    if (haptic != null) haptic.trigger(mView, HapticDetentType.SWIPE_THRESHOLD);
                } else if (!crossed && mSwipeThresholdCrossed) {
                    mSwipeThresholdCrossed = false;
                }
            }
            return;
        }
        if (mState != STATE_DRAGGING) return;
        mAutoScroller.updatePointer(
                vertical ? mY : mX, vertical ? mView.getHeight() : mView.getWidth());
        updateDropTarget();
    }

    static float computeAutoScrollProximity(
            final float coordinate, final int length, final int zone) {
        return EdgeAutoScrollMath.computeProximity(coordinate, length, zone);
    }

    static float computeAutoScrollSpeedPxPerSec(
            final float proximity, final float maxSpeedPxPerSec) {
        return EdgeAutoScrollMath.computeSpeedPxPerSec(proximity, maxSpeedPxPerSec);
    }

    static long computeClampedFrameDeltaNanos(final long lastNanos, final long nowNanos) {
        return EdgeAutoScrollMath.computeClampedFrameDeltaNanos(lastNanos, nowNanos);
    }

    boolean stepAutoScroll(final long nowNanos) {
        return mAutoScroller.step(nowNanos);
    }

    @Override
    public boolean isAutoScrollActive() {
        return mState == STATE_DRAGGING;
    }

    @Override
    public boolean canScrollInDirection(final int direction) {
        return mView.mInputRouter.canScrollInDirection(direction);
    }

    @Override
    public int scrollBy(final int pixels) {
        return mView.scrollForInput(pixels);
    }

    @Override
    public void onAutoScrolled(final int appliedPixels) {
        if (mRow != null) {
            mScrolled += appliedPixels;
            if (mLayout.isVerticalScroll())
                mRow.setTranslationY(mTranslationY + mY - mStartY - mScrolled);
            else mRow.setTranslationX(mTranslationX + mX - mStartX - mScrolled);
        }
        updateDropTarget();
    }

    private void updateDropTarget() {
        final View target = hit(mRow);
        final int to =
                target == null ? LayoutManager.INVALID_POSITION : mView.getPositionForView(target);
        final boolean accepted = to != mPosition && eligible(to);
        if (mState != STATE_DRAGGING) return;
        final boolean targetChanged = accepted && (mDropTarget == null || to != mDropPosition);
        mDropTarget = accepted ? target : null;
        mDropPosition = accepted ? to : LayoutManager.INVALID_POSITION;
        if (targetChanged) {
            final HapticDetentController haptic =
                    mView.mFramePipeline.mTelemetry.getHapticDetentController();
            if (haptic != null) haptic.trigger(mView, HapticDetentType.SNAP_TICK);
        }
        mView.invalidate();
    }

    boolean hasActiveDropTarget() {
        return mDropTarget != null;
    }

    @Override
    void onDrawOverlay(@NonNull final Canvas canvas) {
        final View target = mDropTarget;
        if (target == null || !target.isEnabled() || target != hit(mRow)) return;
        final View content =
                mView.mAdapterViewInitializer.getAdapterViewManager().adapterContent(target);
        final int save = canvas.save();
        try {
            if (mBounds.clipTo(canvas, content)) {
                mListener.onDrawDropTarget(canvas, content, mPosition, mDropPosition);
            }
        } finally {
            canvas.restoreToCount(save);
        }
    }

    private void drop() {
        final int from = mPosition;
        if (mState == STATE_DRAGGING) {
            final int session = mSession;
            final View target = hit(mRow);
            final int to = target == null ? -1 : mView.getPositionForView(target);
            final boolean accepted =
                    to != mPosition && eligible(to) && eligible(from) && mListener.canDrag(from);
            if (!isCurrent(session)) return;
            cancel();
            if (accepted) mListener.onMove(from, to);
            return;
        }
        final float distance = mLayout.isVerticalScroll() ? mX - mStartX : mY - mStartY;
        final int direction = swipeDirection(distance);
        final int breadth = mLayout.isVerticalScroll() ? mRow.getWidth() : mRow.getHeight();
        final boolean complete = Math.abs(distance) >= Math.max(mSlop, breadth / 2f);
        cancel();
        if (complete && eligible(from) && permitsSwipe(from, direction)) {
            final int session = mSession;
            final HapticDetentController haptic =
                    mView.mFramePipeline.mTelemetry.getHapticDetentController();
            if (haptic != null) haptic.trigger(mView, HapticDetentType.CONFIRM);
            if (isCurrent(session)) mListener.onSwipe(from, direction);
        }
    }

    private int swipeDirection(final float distance) {
        if (mLayout.isVerticalScroll()) return distance < 0 ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
        return distance < 0 ? View.FOCUS_UP : View.FOCUS_DOWN;
    }

    private View hit(final View exclude) {
        if (mX < 0 || mY < 0 || mX >= mView.getWidth() || mY >= mView.getHeight()) return null;
        return ViewHitTest.findTopBoundsHitChild(mView, mBounds, mX, mY, exclude);
    }

    void removed(final View row) {
        if (row == mDropTarget) mDropTarget = null;
        if (row != mRow) return;
        if (mState == STATE_DRAGGING) {
            restoreTranslation();
            mTransformLease.release();
            mRow = null;
        } else {
            cancel();
        }
    }

    private void restoreTranslation() {
        if (mRow == null || mState == STATE_TRACKING) return;
        mRow.setTranslationX(mTranslationX);
        mRow.setTranslationY(mTranslationY);
        if (mState == STATE_DRAGGING) mRow.setTranslationZ(mTranslationZ);
    }

    void cancelKeyboardMove() {
        if (mKeyboardReordering) cancel();
    }

    void cancel() {
        mSession++;
        mAutoScroller.stop();
        if (mDropTarget != null) mView.invalidate();
        mDropTarget = null;
        mDropPosition = LayoutManager.INVALID_POSITION;
        if (mState == STATE_DRAGGING || mOwnsTouch) {
            final ViewParent parent = mView.getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
        }
        restoreTranslation();
        mTransformLease.release();
        mState = STATE_IDLE;
        mRow = null;
        mOwnsTouch = false;
        mSwipeThresholdCrossed = false;
        mScrolled = 0;
        mKeyboardReordering = false;
        mMoveTarget = LayoutManager.INVALID_POSITION;
        mHandledKey = KeyEvent.KEYCODE_UNKNOWN;
    }

    @Override
    void onPopulateItemAccessibility(
            final int position, @NonNull final AccessibilityNodeInfo info) {
        if (!eligible(position)) return;
        if (mListener.canDrag(position)) {
            if (eligible(position - 1)) {
                info.addAction(
                        new AccessibilityNodeInfo.AccessibilityAction(
                                R.id.parchment_move_earlier,
                                mView.getResources().getText(R.string.parchment_move_earlier)));
            }
            if (eligible(position + 1)) {
                info.addAction(
                        new AccessibilityNodeInfo.AccessibilityAction(
                                R.id.parchment_move_later,
                                mView.getResources().getText(R.string.parchment_move_later)));
            }
        }
        final boolean vertical = mLayout.isVerticalScroll();
        addSwipe(
                info,
                position,
                -1,
                R.id.parchment_swipe_start,
                vertical ? R.string.parchment_swipe_left : R.string.parchment_swipe_up);
        addSwipe(
                info,
                position,
                1,
                R.id.parchment_swipe_end,
                vertical ? R.string.parchment_swipe_right : R.string.parchment_swipe_down);
    }

    private void addSwipe(
            final AccessibilityNodeInfo info,
            final int position,
            final int sign,
            final int id,
            final int fallback) {
        final int direction = swipeDirection(sign);
        if (!mListener.canSwipe(position, direction)) return;
        final CharSequence label = mListener.getSwipeActionLabel(position, direction);
        info.addAction(
                new AccessibilityNodeInfo.AccessibilityAction(
                        id,
                        label == null || label.length() == 0
                                ? mView.getResources().getText(fallback)
                                : label));
    }

    private boolean eligible(final int position) {
        if (!mView.isEnabled() || position < 0 || position >= mView.getCount()) return false;
        final Adapter adapter = mView.getAdapter();
        if (adapter instanceof ListAdapter && !((ListAdapter) adapter).isEnabled(position))
            return false;
        final View row = mLayout.getViewForPosition(position);
        return row == null || row.isEnabled();
    }

    @Override
    boolean onPerformItemAccessibilityAction(final int position, final int action) {
        if (!eligible(position)) return false;
        if (action == R.id.parchment_move_earlier || action == R.id.parchment_move_later) {
            final int to = position + (action == R.id.parchment_move_earlier ? -1 : 1);
            return moveItem(position, to);
        }
        if (action != R.id.parchment_swipe_start && action != R.id.parchment_swipe_end) {
            return false;
        }
        final int direction = swipeDirection(action == R.id.parchment_swipe_start ? -1 : 1);
        return permitsSwipe(position, direction) && mListener.onSwipe(position, direction);
    }
}
