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
import mobi.parchment.R;

final class ItemGestures implements Runnable {
    private static final long MAX_FRAME_DELTA_NANOS = 32_000_000L;
    private static final long DEFAULT_FRAME_DELTA_NANOS = 16_666_667L;
    private static final float MIN_AUTO_SCROLL_SPEED_PX_PER_SEC = 480f;
    private static final float AUTO_SCROLL_SPEED_DP_PER_SEC = 960f;

    private enum State {
        IDLE,
        TRACKING,
        DRAGGING,
        SWIPING
    }

    private final AbstractAdapterView<?, ?> mView;
    private final OnItemGestureListener mListener;
    private final ItemGestureBounds mBounds;
    private final LayoutManager<?> mLayout;
    private final int mSlop;
    private final float mMaxAutoScrollSpeedPxPerSec;
    private State mState = State.IDLE;
    private View mRow;
    private View mDropTarget;
    private int mDropPosition = LayoutManager.INVALID_POSITION;
    private int mPosition;
    private float mStartX, mStartY, mX, mY, mTranslationX, mTranslationY;
    private float mTranslationZ;
    private boolean mOwnsTouch;
    private int mEdgeDirection;
    private float mEdgeProximity;
    private float mAutoScrollRemainder;
    private long mLastAutoScrollNanos;
    private boolean mAutoScrollScheduled;
    private boolean mSwipeThresholdCrossed;
    private int mScrolled;
    private boolean mKeyboardReordering;
    private int mHandledKey = KeyEvent.KEYCODE_UNKNOWN;

    ItemGestures(
            final AbstractAdapterView<?, ?> view,
            final OnItemGestureListener listener,
            final LayoutManager<?> layout) {
        mView = view;
        mListener = listener;
        mBounds = new ItemGestureBounds(view);
        mLayout = layout;
        mSlop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
        final float rawDensity = view.getResources().getDisplayMetrics().density;
        final float density = rawDensity > 0f && Float.isFinite(rawDensity) ? rawDensity : 1f;
        mMaxAutoScrollSpeedPxPerSec =
                Math.max(MIN_AUTO_SCROLL_SPEED_PX_PER_SEC, AUTO_SCROLL_SPEED_DP_PER_SEC * density);
    }

    boolean touch(final MotionEvent event) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            begin(event);
            return false;
        }
        if (mState == State.IDLE) return false;
        mX = event.getX();
        mY = event.getY();
        if (action == MotionEvent.ACTION_POINTER_DOWN
                || action == MotionEvent.ACTION_CANCEL
                || !mView.isEnabled()) {
            final boolean consumed = mOwnsTouch;
            cancel();
            return consumed;
        }
        if (action == MotionEvent.ACTION_MOVE && mState == State.TRACKING) classifyMove();
        if (mState == State.TRACKING || mState == State.IDLE) {
            if (action == MotionEvent.ACTION_UP) cancel();
            return false;
        }
        if (!mOwnsTouch) {
            mOwnsTouch = true;
            mView.cancelCollectionTouch(event);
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
        mTranslationX = mRow.getTranslationX();
        mTranslationY = mRow.getTranslationY();
        mState = State.TRACKING;
    }

    private void classifyMove() {
        final float across = crossDistance();
        final float along = mLayout.isVerticalScroll() ? mY - mStartY : mX - mStartX;
        if (Math.max(Math.abs(across), Math.abs(along)) <= mSlop) return;
        if (Math.abs(across) > Math.abs(along)
                && mListener.canSwipe(mPosition, swipeDirection(across))) {
            mState = State.SWIPING;
        } else {
            cancel();
        }
    }

    private boolean tracking(final View row) {
        return mState == State.TRACKING && row == mRow;
    }

    boolean pickUp(final View row) {
        if (!tracking(row)) return false;
        final boolean allowed = mListener.canDrag(mPosition);
        if (!allowed || !tracking(row)) return false;
        final View item = mView.adapterContent(row);
        final View handle = mListener.getDragHandle(item, mPosition);
        if (!tracking(row) || handle == null || !handle.isEnabled()) return false;
        if (!mBounds.contains(item, handle, mStartX, mStartY)) return false;
        beginDragElevation(row, true);
        return true;
    }

    boolean pickUpFromKeyboard(final View row) {
        if (mState != State.IDLE || row == null || !mView.isEnabled()) return false;
        final int pos = mView.getPositionForView(row);
        if (!eligible(pos) || !mListener.canDrag(pos)) return false;
        final View item = mView.adapterContent(row);
        final View handle = mListener.getDragHandle(item, pos);
        if (handle == null || !handle.isEnabled()) return false;
        mRow = row;
        mPosition = pos;
        mTranslationX = row.getTranslationX();
        mTranslationY = row.getTranslationY();
        mKeyboardReordering = true;
        beginDragElevation(row, false);
        return true;
    }

    private void beginDragElevation(final View row, final boolean disallowParentIntercept) {
        mState = State.DRAGGING;
        mTranslationZ = row.getTranslationZ();
        float front = row.getZ();
        for (int index = 0; index < mView.getChildCount(); index++) {
            front = Math.max(front, mView.getChildAt(index).getZ());
        }
        row.setTranslationZ(front - row.getElevation() + 1f);
        if (disallowParentIntercept) {
            final ViewParent parent = mView.getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
        }
        triggerHaptic(HapticDetentType.DRAG_START);
    }

    boolean moveItem(final int fromPosition, final int toPosition) {
        if (fromPosition == toPosition
                || !eligible(fromPosition)
                || !eligible(toPosition)
                || !mListener.canDrag(fromPosition)) {
            return false;
        }
        cancel();
        if (!mListener.onMove(fromPosition, toPosition)) {
            return false;
        }
        triggerHaptic(HapticDetentType.SNAP_TICK);
        return true;
    }

    boolean key(final KeyEvent event, final CollectionNavigation navigation) {
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && mHandledKey == keyCode) {
            mHandledKey = KeyEvent.KEYCODE_UNKNOWN;
            return true;
        }
        if (!mKeyboardReordering || action != KeyEvent.ACTION_DOWN || !mView.isEnabled()) {
            return false;
        }
        if (!event.hasNoModifiers()) {
            return false;
        }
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
                    && eligible(mPosition)
                    && mListener.canDrag(mPosition)
                    && mListener.onMove(mPosition, target)) {
                restoreTranslation();
                mPosition = target;
                final int direction = CollectionNavigation.focusDirection(keyCode);
                final boolean repeating = event.getRepeatCount() > 0;
                mView.focusItem(target, direction, repeating, false);
                mRow = mLayout.getViewForPosition(target);
                if (mRow != null) {
                    mTranslationX = mRow.getTranslationX();
                    mTranslationY = mRow.getTranslationY();
                    mTranslationZ = mRow.getTranslationZ();
                    float front = mRow.getZ();
                    for (int index = 0; index < mView.getChildCount(); index++) {
                        front = Math.max(front, mView.getChildAt(index).getZ());
                    }
                    mRow.setTranslationZ(front - mRow.getElevation() + 1f);
                }
                triggerHaptic(HapticDetentType.SNAP_TICK);
                mView.playNavigationSound(direction, repeating);
            }
            mHandledKey = keyCode;
            return true;
        }
        return false;
    }

    private void followPointer() {
        final boolean vertical = mLayout.isVerticalScroll();
        if (mRow != null) {
            if (mState == State.DRAGGING || vertical)
                mRow.setTranslationX(mTranslationX + mX - mStartX - (vertical ? 0 : mScrolled));
            if (mState == State.DRAGGING || !vertical)
                mRow.setTranslationY(mTranslationY + mY - mStartY - (vertical ? mScrolled : 0));
        }
        if (mState == State.SWIPING) {
            if (mRow != null) {
                final float distance = crossDistance();
                final int breadth = vertical ? mRow.getWidth() : mRow.getHeight();
                final boolean crossed = Math.abs(distance) >= Math.max(mSlop, breadth / 2f);
                if (crossed && !mSwipeThresholdCrossed) {
                    mSwipeThresholdCrossed = true;
                    triggerHaptic(HapticDetentType.SWIPE_THRESHOLD);
                } else if (!crossed && mSwipeThresholdCrossed) {
                    mSwipeThresholdCrossed = false;
                }
            }
            return;
        }
        if (mState != State.DRAGGING) return;
        final int length = vertical ? mView.getHeight() : mView.getWidth();
        final float coordinate = vertical ? mY : mX;
        final int zone = Math.min(2 * mSlop, length / 4);
        final float proximity = computeAutoScrollProximity(coordinate, length, zone);
        final int direction;
        if (proximity > 0f && coordinate < zone) direction = 1;
        else if (proximity > 0f && coordinate > length - zone) direction = -1;
        else direction = 0;

        if (direction == 0) {
            stopAutoScroll();
        } else {
            if (direction != mEdgeDirection) {
                mAutoScrollRemainder = 0f;
                mLastAutoScrollNanos = 0L;
            }
            mEdgeDirection = direction;
            mEdgeProximity = proximity;
            if (!mAutoScrollScheduled) {
                mAutoScrollScheduled = true;
                mView.postOnAnimation(this);
            }
        }
        updateDropTarget();
    }

    static float computeAutoScrollProximity(
            final float coordinate, final int length, final int zone) {
        if (length <= 0 || zone <= 0) return 0f;
        final float distFromEdge;
        if (coordinate < zone) {
            distFromEdge = Math.max(0f, coordinate);
        } else if (coordinate > length - zone) {
            distFromEdge = Math.max(0f, length - coordinate);
        } else {
            return 0f;
        }
        final float raw = (zone - distFromEdge) / (float) zone;
        return Math.max(0f, Math.min(1f, raw));
    }

    static float computeAutoScrollSpeedPxPerSec(
            final float proximity, final float maxSpeedPxPerSec) {
        final float clamped = Math.max(0f, Math.min(1f, proximity));
        return maxSpeedPxPerSec * clamped * clamped;
    }

    static long computeClampedFrameDeltaNanos(final long lastNanos, final long nowNanos) {
        if (lastNanos == 0L) {
            return DEFAULT_FRAME_DELTA_NANOS;
        }
        final long delta = nowNanos - lastNanos;
        if (delta <= 0L) {
            return 0L;
        }
        return Math.min(delta, MAX_FRAME_DELTA_NANOS);
    }

    private void stopAutoScroll() {
        mView.removeCallbacks(this);
        mAutoScrollScheduled = false;
        mEdgeDirection = 0;
        mEdgeProximity = 0f;
        mAutoScrollRemainder = 0f;
        mLastAutoScrollNanos = 0L;
    }

    @Override
    public void run() {
        mAutoScrollScheduled = false;
        if (stepAutoScroll(System.nanoTime())) {
            mAutoScrollScheduled = true;
            mView.postOnAnimation(this);
        }
    }

    boolean stepAutoScroll(final long nowNanos) {
        if (mState != State.DRAGGING
                || mEdgeDirection == 0
                || mEdgeProximity <= 0f
                || !mView.canScrollInDirection(-mEdgeDirection)) {
            mLastAutoScrollNanos = 0L;
            mAutoScrollRemainder = 0f;
            return false;
        }
        final long dtNanos = computeClampedFrameDeltaNanos(mLastAutoScrollNanos, nowNanos);
        mLastAutoScrollNanos = nowNanos;
        final float speedPxPerSec =
                computeAutoScrollSpeedPxPerSec(mEdgeProximity, mMaxAutoScrollSpeedPxPerSec);
        mAutoScrollRemainder += mEdgeDirection * speedPxPerSec * (dtNanos * 1e-9f);
        final int step = (int) mAutoScrollRemainder;
        mAutoScrollRemainder -= step;
        if (step == 0) {
            return true;
        }
        final int applied = mView.scrollForInput(step);
        if (applied == 0 || mState != State.DRAGGING) return false;
        if (mRow != null) {
            mScrolled += applied;
            if (mLayout.isVerticalScroll())
                mRow.setTranslationY(mTranslationY + mY - mStartY - mScrolled);
            else mRow.setTranslationX(mTranslationX + mX - mStartX - mScrolled);
        }
        updateDropTarget();
        return mState == State.DRAGGING;
    }

    private void updateDropTarget() {
        final View target = hit(mRow);
        final int to =
                target == null ? LayoutManager.INVALID_POSITION : mView.getPositionForView(target);
        final boolean accepted = isDestination(to);
        if (mState != State.DRAGGING) return;
        final boolean targetChanged = accepted && (mDropTarget == null || to != mDropPosition);
        mDropTarget = accepted ? target : null;
        mDropPosition = accepted ? to : LayoutManager.INVALID_POSITION;
        if (targetChanged) {
            triggerHaptic(HapticDetentType.SNAP_TICK);
        }
        mView.invalidate();
    }

    private void triggerHaptic(final HapticDetentType type) {
        final HapticDetentController controller = mView.getHapticDetentController();
        if (controller != null) {
            controller.trigger(mView, type);
        }
    }

    boolean hasActiveDropTarget() {
        return mDropTarget != null;
    }

    void drawDropTarget(final Canvas canvas) {
        final View target = mDropTarget;
        if (target == null || !target.isEnabled() || target != hit(mRow)) return;
        final View content = mView.adapterContent(target);
        final int save = canvas.save();
        try {
            if (mBounds.clipTo(canvas, content)) {
                mListener.onDrawDropTarget(canvas, content, mPosition, mDropPosition);
            }
        } finally {
            canvas.restoreToCount(save);
        }
    }

    private boolean isDestination(final int to) {
        return to != mPosition && eligible(to);
    }

    private void drop() {
        final int from = mPosition;
        if (mState == State.DRAGGING) {
            final View target = hit(mRow);
            final int to = target == null ? -1 : mView.getPositionForView(target);
            final boolean accepted = isDestination(to) && eligible(from) && mListener.canDrag(from);
            if (mState != State.DRAGGING) return;
            cancel();
            if (accepted) mListener.onMove(from, to);
            return;
        }
        final float distance = crossDistance();
        final int direction = swipeDirection(distance);
        final int breadth = mLayout.isVerticalScroll() ? mRow.getWidth() : mRow.getHeight();
        final boolean complete = Math.abs(distance) >= Math.max(mSlop, breadth / 2f);
        cancel();
        if (complete && eligible(from) && mListener.canSwipe(from, direction)) {
            triggerHaptic(HapticDetentType.CONFIRM);
            mListener.onSwipe(from, direction);
        }
    }

    private float crossDistance() {
        return mLayout.isVerticalScroll() ? mX - mStartX : mY - mStartY;
    }

    private int swipeDirection(final float distance) {
        if (mLayout.isVerticalScroll()) return distance < 0 ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
        return distance < 0 ? View.FOCUS_UP : View.FOCUS_DOWN;
    }

    private View hit(final View exclude) {
        if (mX < 0 || mY < 0 || mX >= mView.getWidth() || mY >= mView.getHeight()) return null;
        final int childCount = mView.getChildCount();
        for (int index = childCount - 1; index >= 0; index--) {
            final View child = mView.childInDrawingOrder(childCount, index);
            if (child == null || child == exclude) continue;
            if (mBounds.contains(child, child, mX, mY)) return child;
        }
        return null;
    }

    void removed(final View row) {
        if (row == mDropTarget) mDropTarget = null;
        if (row != mRow) return;
        if (mState == State.DRAGGING) {
            restoreTranslation();
            mRow = null;
        } else {
            cancel();
        }
    }

    private void restoreTranslation() {
        if (mRow == null || mState == State.TRACKING) return;
        mRow.setTranslationX(mTranslationX);
        mRow.setTranslationY(mTranslationY);
        if (mState == State.DRAGGING) mRow.setTranslationZ(mTranslationZ);
    }

    void cancel() {
        stopAutoScroll();
        if (mDropTarget != null) mView.invalidate();
        mDropTarget = null;
        mDropPosition = LayoutManager.INVALID_POSITION;
        if (mState == State.DRAGGING || mOwnsTouch) {
            final ViewParent parent = mView.getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
        }
        restoreTranslation();
        mState = State.IDLE;
        mRow = null;
        mOwnsTouch = false;
        mSwipeThresholdCrossed = false;
        mScrolled = 0;
        mKeyboardReordering = false;
        mHandledKey = KeyEvent.KEYCODE_UNKNOWN;
    }

    void describe(final int position, final AccessibilityNodeInfo info) {
        if (!eligible(position)) return;
        if (mListener.canDrag(position)) {
            if (eligible(position - 1))
                add(info, R.id.parchment_move_earlier, R.string.parchment_move_earlier);
            if (eligible(position + 1))
                add(info, R.id.parchment_move_later, R.string.parchment_move_later);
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
        if (label == null || label.length() == 0) add(info, id, fallback);
        else info.addAction(new AccessibilityNodeInfo.AccessibilityAction(id, label));
    }

    private boolean eligible(final int position) {
        if (!mView.isEnabled() || position < 0 || position >= mView.getCount()) return false;
        final Adapter adapter = mView.getAdapter();
        if (adapter instanceof ListAdapter && !((ListAdapter) adapter).isEnabled(position))
            return false;
        final View row = mLayout.getViewForPosition(position);
        return row == null || row.isEnabled();
    }

    private void add(final AccessibilityNodeInfo info, final int id, final int label) {
        info.addAction(
                new AccessibilityNodeInfo.AccessibilityAction(
                        id, mView.getResources().getText(label)));
    }

    boolean perform(final int position, final int action) {
        if (!eligible(position)) return false;
        if (action == R.id.parchment_move_earlier || action == R.id.parchment_move_later) {
            final int to = position + (action == R.id.parchment_move_earlier ? -1 : 1);
            return moveItem(position, to);
        }
        if (action != R.id.parchment_swipe_start && action != R.id.parchment_swipe_end)
            return false;
        final int direction = swipeDirection(action == R.id.parchment_swipe_start ? -1 : 1);
        return mListener.canSwipe(position, direction) && mListener.onSwipe(position, direction);
    }
}
