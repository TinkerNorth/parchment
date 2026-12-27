// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.AdapterView;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Objects;

/**
 * 2D drag-to-range-select lasso controller for {@link AbstractAdapterView} collections backed by
 * {@link CheckedItems}.
 *
 * <p>Captures a pre-lasso snapshot of checked items when selection begins (programmatically via
 * {@link #startSelection(int)} or via long-press touch interception on an item), determines {@code
 * targetCheckedState = !checkedItems.isChecked(anchorPosition)}, sets every enabled item inside
 * {@code [min(anchor, current) .. max(anchor, current)]} to {@code targetCheckedState}, and
 * restores items outside that range back to their pre-lasso checked state. While the pointer rests
 * inside the leading or trailing viewport edge zone, VSync proximity-ramped auto-scroll advances
 * the viewport and extends the selection seamlessly across off-screen cells.
 *
 * <p>Call {@link #close()} to detach touch interception and stop any active auto-scroll.
 */
public final class DragRangeSelectController implements AutoCloseable {

    private static final float MIN_AUTO_SCROLL_SPEED_PX_PER_SEC = 480f;
    private static final float AUTO_SCROLL_SPEED_DP_PER_SEC = 960f;

    /** Receives notifications whenever the active lasso selection range changes. */
    public interface OnRangeSelectListener {
        /**
         * Called when a lasso selection starts or its active end position updates.
         *
         * @param anchorPosition starting adapter position of the lasso gesture
         * @param currentPosition current pointer adapter position of the lasso gesture
         * @param selectedCount total number of checked items after applying the range
         */
        void onRangeSelectionChanged(int anchorPosition, int currentPosition, int selectedCount);
    }

    private final AbstractAdapterView<?, ?> mHost;
    private final CheckedItems mCheckedItems;
    private final ItemGestureBounds mBounds;
    private final int mSlop;
    private final float mMaxAutoScrollSpeedPxPerSec;
    private final AutoScrollRunnable mAutoScrollRunnable;
    private final HostAttachListener mAttachListener;

    @Nullable private OnRangeSelectListener mListener;
    @Nullable private CheckedItems.LassoSnapshot mPreLassoSnapshot;
    private boolean mTargetCheckedState;
    private boolean mActive;
    private boolean mOwnsTouch;
    private boolean mClosed;
    private int mAnchorPosition = AdapterView.INVALID_POSITION;
    private int mCurrentPosition = AdapterView.INVALID_POSITION;

    private float mLastX;
    private float mLastY;
    private int mEdgeDirection;
    private float mEdgeProximity;
    private float mAutoScrollRemainder;
    private long mLastAutoScrollNanos;
    private boolean mAutoScrollScheduled;

    private DragRangeSelectController(
            @NonNull final AbstractAdapterView<?, ?> host,
            @NonNull final CheckedItems checkedItems,
            @Nullable final OnRangeSelectListener listener) {
        mHost = host;
        mCheckedItems = checkedItems;
        mListener = listener;
        mBounds = new ItemGestureBounds(host);
        mSlop = ViewConfiguration.get(host.getContext()).getScaledTouchSlop();
        final float rawDensity = host.getResources().getDisplayMetrics().density;
        final float density = rawDensity > 0f && Float.isFinite(rawDensity) ? rawDensity : 1f;
        mMaxAutoScrollSpeedPxPerSec =
                Math.max(MIN_AUTO_SCROLL_SPEED_PX_PER_SEC, AUTO_SCROLL_SPEED_DP_PER_SEC * density);
        mAutoScrollRunnable = new AutoScrollRunnable(this);
        mAttachListener = new HostAttachListener(this);
        host.setDragRangeSelectController(this);
        host.addOnAttachStateChangeListener(mAttachListener);
    }

    /**
     * Attaches a 2D range-select lasso controller to {@code host}.
     *
     * @param host non-null collection view hosting items
     * @param checkedItems non-null multi-selection store backing {@code host}
     * @param listener optional listener notified whenever the active lasso range changes
     * @return closeable {@link DragRangeSelectController}
     * @throws NullPointerException if {@code host} or {@code checkedItems} is {@code null}
     */
    @MainThread
    @NonNull
    public static DragRangeSelectController attach(
            @NonNull final AbstractAdapterView<?, ?> host,
            @NonNull final CheckedItems checkedItems,
            @Nullable final OnRangeSelectListener listener) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(checkedItems, "checkedItems");
        return new DragRangeSelectController(host, checkedItems, listener);
    }

    /**
     * Begins a lasso range selection anchored at {@code anchorPosition}.
     *
     * <p>Captures the pre-lasso checked snapshot, sets {@code targetCheckedState =
     * !checkedItems.isChecked(anchorPosition)}, applies it to {@code anchorPosition}, and notifies
     * the listener.
     *
     * @param anchorPosition starting adapter position in {@code [0, host.getCount())}
     */
    @MainThread
    public void startSelection(final int anchorPosition) {
        if (mClosed || !mHost.isEnabled()) {
            return;
        }
        final int count = mHost.getCount();
        if (anchorPosition < 0 || anchorPosition >= count) {
            return;
        }
        stopAutoScroll();
        mPreLassoSnapshot = mCheckedItems.captureLassoSnapshot();
        mTargetCheckedState = !mCheckedItems.isChecked(anchorPosition);
        mAnchorPosition = anchorPosition;
        mCurrentPosition = anchorPosition;
        mActive = true;
        final int selectedCount =
                mCheckedItems.applyLassoRange(
                        mPreLassoSnapshot, anchorPosition, anchorPosition, mTargetCheckedState);
        triggerHaptic(HapticDetentType.DRAG_START);
        if (mListener != null) {
            mListener.onRangeSelectionChanged(mAnchorPosition, mCurrentPosition, selectedCount);
        }
    }

    /**
     * Extends or contracts an active lasso selection to {@code currentPosition}.
     *
     * <p>Every enabled item in {@code [min(anchor, current) .. max(anchor, current)]} receives the
     * target checked state captured at {@link #startSelection(int)}, while all items outside that
     * range are restored to their pre-lasso snapshot state.
     *
     * @param currentPosition adapter position currently under the pointer in {@code [0,
     *     host.getCount())}
     */
    @MainThread
    public void updateSelection(final int currentPosition) {
        if (mClosed || !mActive || mPreLassoSnapshot == null) {
            return;
        }
        final int count = mHost.getCount();
        if (currentPosition < 0
                || currentPosition >= count
                || currentPosition == mCurrentPosition) {
            return;
        }
        mCurrentPosition = currentPosition;
        final int selectedCount =
                mCheckedItems.applyLassoRange(
                        mPreLassoSnapshot, mAnchorPosition, mCurrentPosition, mTargetCheckedState);
        triggerHaptic(HapticDetentType.SNAP_TICK);
        if (mListener != null) {
            mListener.onRangeSelectionChanged(mAnchorPosition, mCurrentPosition, selectedCount);
        }
    }

    /** Ends the active lasso selection, stops edge auto-scrolling, and releases touch ownership. */
    @MainThread
    public void endSelection() {
        stopAutoScroll();
        if (mOwnsTouch) {
            final ViewParent parent = mHost.getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(false);
            }
            mOwnsTouch = false;
        }
        mActive = false;
        mAnchorPosition = AdapterView.INVALID_POSITION;
        mCurrentPosition = AdapterView.INVALID_POSITION;
        mPreLassoSnapshot = null;
    }

    /**
     * Returns whether a lasso range selection gesture is currently active.
     *
     * @return {@code true} while active
     */
    public boolean isActive() {
        return mActive;
    }

    /**
     * Returns the starting anchor adapter position of the active lasso gesture, or {@link
     * AdapterView#INVALID_POSITION} when inactive.
     *
     * @return anchor adapter position, or {@link AdapterView#INVALID_POSITION}
     */
    public int getAnchorPosition() {
        return mAnchorPosition;
    }

    /**
     * Returns the current end adapter position of the active lasso gesture, or {@link
     * AdapterView#INVALID_POSITION} when inactive.
     *
     * @return current adapter position, or {@link AdapterView#INVALID_POSITION}
     */
    public int getCurrentPosition() {
        return mCurrentPosition;
    }

    /** Detaches this controller from its host view and cancels any active selection. */
    @Override
    @MainThread
    public void close() {
        if (mClosed) {
            return;
        }
        endSelection();
        mClosed = true;
        mListener = null;
        mHost.removeOnAttachStateChangeListener(mAttachListener);
        if (mHost.getDragRangeSelectController() == this) {
            mHost.setDragRangeSelectController(null);
        }
    }

    void cancelActiveSelection() {
        if (mActive) {
            endSelection();
        }
    }

    boolean onItemLongClick(final int position) {
        if (mClosed || !mHost.isEnabled() || position < 0 || position >= mHost.getCount()) {
            return false;
        }
        startSelection(position);
        if (!mActive) {
            return false;
        }
        mOwnsTouch = true;
        final ViewParent parent = mHost.getParent();
        if (parent != null) {
            parent.requestDisallowInterceptTouchEvent(true);
        }
        return true;
    }

    boolean onHostTouchEvent(@NonNull final MotionEvent event) {
        if (mClosed) {
            return false;
        }
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            mLastX = event.getX();
            mLastY = event.getY();
        }
        if (!mActive) {
            return false;
        }
        if (action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_POINTER_DOWN
                || !mHost.isEnabled()) {
            endSelection();
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            if (!mOwnsTouch) {
                mOwnsTouch = true;
                mHost.cancelCollectionTouch(event);
                final ViewParent parent = mHost.getParent();
                if (parent != null) {
                    parent.requestDisallowInterceptTouchEvent(true);
                }
            }
            updateHitSelection(mLastX, mLastY);
            updateEdgeAutoScroll(mLastX, mLastY);
            return true;
        }
        return true;
    }

    private void updateHitSelection(final float x, final float y) {
        final int position = hitTestPosition(x, y);
        if (position != AdapterView.INVALID_POSITION) {
            updateSelection(position);
        }
    }

    private int hitTestPosition(final float x, final float y) {
        final int width = mHost.getWidth();
        final int height = mHost.getHeight();
        if (width <= 0 || height <= 0) {
            return AdapterView.INVALID_POSITION;
        }
        final float clampedX = Math.max(0f, Math.min(width - 1f, x));
        final float clampedY = Math.max(0f, Math.min(height - 1f, y));
        final int childCount = mHost.getChildCount();
        for (int index = childCount - 1; index >= 0; index--) {
            final View child = mHost.childInDrawingOrder(childCount, index);
            if (child == null || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            if (mBounds.contains(child, child, clampedX, clampedY)) {
                final int pos = mHost.getPositionForView(child);
                if (pos >= 0 && pos < mHost.getCount()) {
                    return pos;
                }
            }
        }
        return AdapterView.INVALID_POSITION;
    }

    private void updateEdgeAutoScroll(final float x, final float y) {
        final boolean vertical = mHost.sceneLayout().isVerticalScroll();
        final int length = vertical ? mHost.getHeight() : mHost.getWidth();
        final float coordinate = vertical ? y : x;
        final int zone = Math.min(2 * mSlop, length / 4);
        final float proximity = ItemGestures.computeAutoScrollProximity(coordinate, length, zone);
        final int direction;
        if (proximity > 0f && coordinate < zone) {
            direction = 1;
        } else if (proximity > 0f && coordinate > length - zone) {
            direction = -1;
        } else {
            direction = 0;
        }

        if (direction == 0) {
            stopAutoScroll();
            return;
        }
        if (direction != mEdgeDirection) {
            mAutoScrollRemainder = 0f;
            mLastAutoScrollNanos = 0L;
        }
        mEdgeDirection = direction;
        mEdgeProximity = proximity;
        if (!mAutoScrollScheduled) {
            mAutoScrollScheduled = true;
            mHost.postOnAnimation(mAutoScrollRunnable);
        }
    }

    boolean stepAutoScroll(final long nowNanos) {
        if (!mActive
                || mClosed
                || mEdgeDirection == 0
                || mEdgeProximity <= 0f
                || !mHost.canScrollInDirection(-mEdgeDirection)) {
            mLastAutoScrollNanos = 0L;
            mAutoScrollRemainder = 0f;
            return false;
        }
        final long dtNanos =
                ItemGestures.computeClampedFrameDeltaNanos(mLastAutoScrollNanos, nowNanos);
        mLastAutoScrollNanos = nowNanos;
        final float speedPxPerSec =
                ItemGestures.computeAutoScrollSpeedPxPerSec(
                        mEdgeProximity, mMaxAutoScrollSpeedPxPerSec);
        mAutoScrollRemainder += mEdgeDirection * speedPxPerSec * (dtNanos * 1e-9f);
        final int step = (int) mAutoScrollRemainder;
        mAutoScrollRemainder -= step;
        if (step == 0) {
            return true;
        }
        final int applied = mHost.scrollForInput(step);
        if (applied == 0 || !mActive) {
            return false;
        }
        updateHitSelection(mLastX, mLastY);
        return mActive;
    }

    private void stopAutoScroll() {
        mHost.removeCallbacks(mAutoScrollRunnable);
        mAutoScrollScheduled = false;
        mEdgeDirection = 0;
        mEdgeProximity = 0f;
        mAutoScrollRemainder = 0f;
        mLastAutoScrollNanos = 0L;
    }

    private void triggerHaptic(@NonNull final HapticDetentType type) {
        final HapticDetentController controller = mHost.getHapticDetentController();
        if (controller != null) {
            controller.trigger(mHost, type);
        }
    }

    private static final class AutoScrollRunnable implements Runnable {
        private final DragRangeSelectController mController;

        private AutoScrollRunnable(@NonNull final DragRangeSelectController controller) {
            mController = controller;
        }

        @Override
        public void run() {
            mController.mAutoScrollScheduled = false;
            if (mController.stepAutoScroll(System.nanoTime())) {
                mController.mAutoScrollScheduled = true;
                mController.mHost.postOnAnimation(this);
            }
        }
    }

    private static final class HostAttachListener implements View.OnAttachStateChangeListener {
        private final DragRangeSelectController mController;

        private HostAttachListener(@NonNull final DragRangeSelectController controller) {
            mController = controller;
        }

        @Override
        public void onViewAttachedToWindow(final View v) {}

        @Override
        public void onViewDetachedFromWindow(final View v) {
            mController.cancelActiveSelection();
        }
    }
}
