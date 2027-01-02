// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.Adapter;
import android.widget.AdapterView;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Objects;
import mobi.parchment.widget.haptics.HapticDetentController;
import mobi.parchment.widget.haptics.HapticDetentType;

/**
 * 2D drag-to-range-select lasso controller for multi-selection {@link AbstractAdapterView}
 * collections.
 *
 * <p>Captures a pre-lasso snapshot of checked items when selection begins (programmatically via
 * {@link #startSelection(int)} or via long-press touch interception on an item), determines {@code
 * targetCheckedState = !host.isItemChecked(anchorPosition)}, sets every enabled item inside {@code
 * [min(anchor, current) .. max(anchor, current)]} to {@code targetCheckedState}, and restores items
 * outside that range back to their pre-lasso checked state. While the pointer rests inside the
 * leading or trailing viewport edge zone, VSync proximity-ramped auto-scroll advances the viewport
 * and extends the selection seamlessly across off-screen cells.
 *
 * <p>Call {@link #close()} to detach touch interception and stop any active auto-scroll.
 */
public final class DragRangeSelectController implements AutoCloseable {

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

    final AbstractAdapterView<?, ?> mHost;
    private final ItemGestureBounds mBounds;
    private final HostCallbacks mCallbacks;
    private final EdgeAutoScroller mAutoScroller;

    @Nullable private OnRangeSelectListener mListener;
    @Nullable private CheckedItems.LongIntTable mPreLassoSnapshot;
    private boolean mTargetCheckedState;
    private int mSelectionRevision;
    private boolean mOwnsTouch;
    private boolean mClosed;
    private int mAnchorPosition = AdapterView.INVALID_POSITION;
    private long mAnchorStableId = AdapterView.INVALID_ROW_ID;
    private int mCurrentPosition = AdapterView.INVALID_POSITION;
    private int mActivePointerId = MotionEvent.INVALID_POINTER_ID;
    private int mHandledKey = KeyEvent.KEYCODE_UNKNOWN;
    private float mLastX;
    private float mLastY;

    private DragRangeSelectController(
            @NonNull final AbstractAdapterView<?, ?> host,
            @Nullable final OnRangeSelectListener listener) {
        mHost = host;
        mListener = listener;
        mBounds = new ItemGestureBounds(host);
        final int slop = ViewConfiguration.get(host.getContext()).getScaledTouchSlop();
        final float maxSpeed =
                EdgeAutoScrollMath.computeMaxSpeedPxPerSec(
                        host.getResources().getDisplayMetrics().density);
        mCallbacks = new HostCallbacks(this);
        mAutoScroller = new EdgeAutoScroller(host, mCallbacks, slop, maxSpeed);

        final DragRangeSelectController previous = host.mDragRangeSelectController;
        // Publish first. Rolling back the previous selection may attach another controller.
        host.mDragRangeSelectController = this;
        host.extensions().register(mCallbacks);
        if (previous != null) previous.close();
    }

    /**
     * Attaches a 2D range-select lasso controller to {@code host}, automatically enabling stable-ID
     * multi-selection on {@code host} if not already enabled.
     *
     * @param host non-null collection view hosting items
     * @param listener optional listener notified whenever the active lasso range changes
     * @return closeable {@link DragRangeSelectController}
     * @throws NullPointerException if {@code host} is {@code null}
     * @throws IllegalArgumentException if multi-selection cannot be enabled because the host's
     *     adapter does not report stable IDs
     */
    @MainThread
    @NonNull
    public static DragRangeSelectController attach(
            @NonNull final AbstractAdapterView<?, ?> host,
            @Nullable final OnRangeSelectListener listener) {
        Objects.requireNonNull(host, "host");
        if (host.mCheckedItems == null) {
            host.setMultiSelectEnabled(true);
        }
        return new DragRangeSelectController(host, listener);
    }

    /**
     * Begins a lasso range selection anchored at {@code anchorPosition}.
     *
     * @param anchorPosition starting adapter position in {@code [0, host.getCount())}
     */
    @MainThread
    public void startSelection(final int anchorPosition) {
        final CheckedItems store = mHost.mCheckedItems;
        if (mClosed || !mHost.isEnabled() || store == null) {
            return;
        }
        final int count = mHost.getCount();
        if (anchorPosition < 0
                || anchorPosition >= count
                || !mHost.isItemEnabled(null, anchorPosition)) {
            return;
        }
        mAutoScroller.stop();
        mPreLassoSnapshot = store.captureLassoSnapshot();
        mTargetCheckedState = !store.checked(anchorPosition);
        mAnchorPosition = anchorPosition;
        final Adapter adapter = mHost.getAdapter();
        mAnchorStableId =
                adapter != null && adapter.hasStableIds()
                        ? adapter.getItemId(anchorPosition)
                        : AdapterView.INVALID_ROW_ID;
        mCurrentPosition = anchorPosition;
        applySelection(store, HapticDetentType.DRAG_START);
    }

    /**
     * Extends or contracts an active lasso selection to {@code currentPosition}.
     *
     * @param currentPosition adapter position currently under the pointer in {@code [0,
     *     host.getCount())}
     */
    @MainThread
    public void updateSelection(final int currentPosition) {
        final CheckedItems store = mHost.mCheckedItems;
        if (mClosed || !isActive() || store == null) {
            return;
        }
        final int count = mHost.getCount();
        if (currentPosition < 0 || currentPosition >= count) {
            return;
        }
        final int previousAnchor = mAnchorPosition;
        final Adapter adapter = mHost.getAdapter();
        boolean anchorLive = false;
        if (adapter != null) {
            if (mAnchorStableId != AdapterView.INVALID_ROW_ID && adapter.hasStableIds()) {
                if (mAnchorPosition >= 0
                        && mAnchorPosition < count
                        && adapter.getItemId(mAnchorPosition) == mAnchorStableId) {
                    anchorLive = true;
                } else {
                    final int hint = Math.max(0, Math.min(count - 1, mAnchorPosition));
                    final int found =
                            mHost.sceneLayout()
                                    .getAdapterViewManager()
                                    .findStableIdPrimitive(mAnchorStableId, hint);
                    if (found >= 0 && found < count) {
                        mAnchorPosition = found;
                        anchorLive = true;
                    }
                }
            } else {
                anchorLive = mAnchorPosition >= 0 && mAnchorPosition < count;
            }
        }
        if (!anchorLive) {
            cancelSelection();
            return;
        }
        if (currentPosition == mCurrentPosition && mAnchorPosition == previousAnchor) {
            return;
        }
        mCurrentPosition = currentPosition;
        applySelection(store, HapticDetentType.SNAP_TICK);
    }

    private void applySelection(final CheckedItems store, final HapticDetentType detent) {
        // Checked-item listeners can synchronously end, replace or extend this range.
        final int revision = ++mSelectionRevision;
        final int selectedCount =
                store.applyLassoRange(
                        mPreLassoSnapshot, mAnchorPosition, mCurrentPosition, mTargetCheckedState);
        if (revision != mSelectionRevision) return;
        final HapticDetentController haptic =
                mHost.mFramePipeline.mTelemetry.getHapticDetentController();
        if (haptic != null) haptic.trigger(mHost, detent);
        notifyIfCurrent(revision, selectedCount);
    }

    private void notifyIfCurrent(final int revision, final int selectedCount) {
        // Haptics can call back into application code and start another selection.
        if (revision == mSelectionRevision && mListener != null) {
            mListener.onRangeSelectionChanged(mAnchorPosition, mCurrentPosition, selectedCount);
        }
    }

    /**
     * Commits and ends the active lasso selection, stops edge auto-scrolling, and releases touch
     * ownership.
     */
    @MainThread
    public void endSelection() {
        finishSelection(false, KeyEvent.KEYCODE_UNKNOWN);
    }

    /**
     * Cancels the active lasso selection, restores the pre-lasso checked state filtered against
     * live adapter items, stops edge auto-scrolling, and releases touch ownership.
     */
    @MainThread
    public void cancelSelection() {
        finishSelection(true, KeyEvent.KEYCODE_UNKNOWN);
    }

    private void finishSelection(final boolean restoreSnapshot, final int handledKey) {
        final CheckedItems.LongIntTable snapshot = restoreSnapshot ? mPreLassoSnapshot : null;
        final int revision = ++mSelectionRevision;
        mPreLassoSnapshot = null;
        mAutoScroller.stop();
        mAnchorPosition = AdapterView.INVALID_POSITION;
        mAnchorStableId = AdapterView.INVALID_ROW_ID;
        mCurrentPosition = AdapterView.INVALID_POSITION;
        mActivePointerId = MotionEvent.INVALID_POINTER_ID;
        mHandledKey = handledKey;
        if (mOwnsTouch) {
            mOwnsTouch = false;
            final ViewParent parent = mHost.getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
        }
        final CheckedItems store = mHost.mCheckedItems;
        if (revision == mSelectionRevision && snapshot != null && store != null) {
            store.restoreLassoSnapshot(snapshot);
        }
    }

    /**
     * Returns whether a lasso range selection gesture is currently active.
     *
     * @return {@code true} while active
     */
    public boolean isActive() {
        return mPreLassoSnapshot != null;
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
        if (mClosed) return;
        mClosed = true;
        mListener = null;
        mCallbacks.unregisterFromHost();
        if (mHost.mDragRangeSelectController == this) {
            mHost.mDragRangeSelectController = null;
        }
        cancelSelection();
    }

    boolean onItemLongClick(final int position) {
        if (mClosed || !mHost.isEnabled() || position < 0 || position >= mHost.getCount()) {
            return false;
        }
        startSelection(position);
        if (!isActive()) return false;
        if (mHost.isInTouchMode()) {
            mOwnsTouch = true;
            final ViewParent parent = mHost.getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(true);
            }
        }
        return true;
    }

    boolean onHostKeyEvent(
            @NonNull final KeyEvent event, @NonNull final CollectionNavigation navigation) {
        if (mClosed) return false;
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && mHandledKey == keyCode) {
            mHandledKey = KeyEvent.KEYCODE_UNKNOWN;
            return true;
        }
        if (!isActive() || action != KeyEvent.ACTION_DOWN || !mHost.isEnabled()) {
            return false;
        }
        if (!event.hasNoModifiers()) return false;
        final boolean cancel =
                keyCode == KeyEvent.KEYCODE_BACK
                        || keyCode == KeyEvent.KEYCODE_BUTTON_B
                        || keyCode == KeyEvent.KEYCODE_ESCAPE;
        if (cancel
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                || keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            if (event.getRepeatCount() == 0) {
                finishSelection(cancel, keyCode);
                mHost.playSoundEffect(SoundEffectConstants.CLICK);
            } else {
                mHandledKey = keyCode;
            }
            return true;
        }
        if (CollectionNavigation.isDirectionalKey(keyCode)) {
            mHandledKey = keyCode;
            if (mHost.findFocus() == null
                    && mHost.getSelectedItemPosition() == AdapterView.INVALID_POSITION
                    && mCurrentPosition >= 0) {
                mHost.sceneLayout().mRequests.selectPosition(mCurrentPosition);
            }
            if (navigation.move(keyCode, event.getRepeatCount() > 0)) {
                final View focused = mHost.findFocus();
                final int pos =
                        focused != null
                                ? mHost.getPositionForView(focused)
                                : mHost.getSelectedItemPosition();
                if (pos != AdapterView.INVALID_POSITION) {
                    updateSelection(pos);
                }
            }
            return true;
        }
        return false;
    }

    boolean onHostTouchEvent(@NonNull final MotionEvent event) {
        if (mClosed) return false;
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mActivePointerId = event.getPointerId(0);
            mLastX = event.getX(0);
            mLastY = event.getY(0);
        }
        if (!isActive()) {
            if (action == MotionEvent.ACTION_MOVE) {
                updateTrackedPointerCoords(event);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                mActivePointerId = MotionEvent.INVALID_POINTER_ID;
            }
            return false;
        }
        // A long press claims the stream after the collection already received DOWN.
        final CheckedItems.LongIntTable snapshot = mPreLassoSnapshot;
        final boolean collectionDown = mHost.mTouchCoordinator.isPointerDown();
        if (collectionDown) {
            mHost.mTouchCoordinator.cancelCollectionTouchWithoutSnap(event);
            if (snapshot != mPreLassoSnapshot) return true;
        }
        if (action == MotionEvent.ACTION_CANCEL || !mHost.isEnabled()) {
            cancelSelection();
            return true;
        }
        if (action == MotionEvent.ACTION_UP) {
            endSelection();
            return true;
        }
        if (collectionDown || (!mOwnsTouch && action == MotionEvent.ACTION_MOVE)) {
            mOwnsTouch = true;
            final ViewParent parent = mHost.getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN) return true;
        if (action == MotionEvent.ACTION_POINTER_UP) {
            if (event.getPointerId(event.getActionIndex()) == mActivePointerId) {
                endSelection();
            }
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            updateTrackedPointerCoords(event);
            updateHitSelection(mLastX, mLastY);
            if (snapshot == mPreLassoSnapshot) updateEdgeAutoScroll(mLastX, mLastY);
            return true;
        }
        return true;
    }

    private void updateTrackedPointerCoords(@NonNull final MotionEvent event) {
        if (event.getPointerCount() <= 0) return;
        int pointerIndex =
                mActivePointerId != MotionEvent.INVALID_POINTER_ID
                        ? event.findPointerIndex(mActivePointerId)
                        : 0;
        if (pointerIndex < 0) {
            pointerIndex = 0;
            mActivePointerId = event.getPointerId(0);
        }
        mLastX = event.getX(pointerIndex);
        mLastY = event.getY(pointerIndex);
    }

    void updateHitSelection(final float x, final float y) {
        final int width = mHost.getWidth();
        final int height = mHost.getHeight();
        if (width <= 0 || height <= 0) return;
        final float clampedX = Math.max(0f, Math.min(width - 1f, x));
        final float clampedY = Math.max(0f, Math.min(height - 1f, y));
        final View hit =
                ViewHitTest.findTopBoundsHitChild(mHost, mBounds, clampedX, clampedY, null);
        if (hit == null) return;
        final int pos = mHost.getPositionForView(hit);
        if (pos >= 0 && pos < mHost.getCount()) {
            updateSelection(pos);
        }
    }

    private void updateEdgeAutoScroll(final float x, final float y) {
        final boolean vertical = mHost.sceneLayout().isVerticalScroll();
        mAutoScroller.updatePointer(
                vertical ? y : x, vertical ? mHost.getHeight() : mHost.getWidth());
    }

    boolean stepAutoScroll(final long nowNanos) {
        return mAutoScroller.step(nowNanos);
    }

    private static final class HostCallbacks extends CollectionHostExtension
            implements EdgeAutoScroller.Host {
        private final DragRangeSelectController mController;

        HostCallbacks(@NonNull final DragRangeSelectController controller) {
            super(CAP_TOUCH | CAP_MODAL_KEY | CAP_LONG_CLICK | CAP_LIFECYCLE, PRIORITY_DRAG_SELECT);
            mController = controller;
        }

        @Override
        boolean onHostTouchEvent(@NonNull final MotionEvent event) {
            return mController.onHostTouchEvent(event);
        }

        @Override
        boolean onHostKeyEvent(
                @NonNull final KeyEvent event, @NonNull final CollectionNavigation navigation) {
            return mController.onHostKeyEvent(event, navigation);
        }

        @Override
        boolean onItemLongClick(@NonNull final View row, final int position) {
            return mController.onItemLongClick(position);
        }

        @Override
        void onHostEvent(final int event) {
            if (event == HostLifecycleHub.EVENT_DETACHED
                    || event == HostLifecycleHub.EVENT_WINDOW_FOCUS_LOST
                    || event == HostLifecycleHub.EVENT_INTERACTION_CANCELLED
                    || event == HostLifecycleHub.EVENT_GRID_REFLOW
                    || event == HostLifecycleHub.EVENT_STOP_SCROLL) {
                if (mController.isActive()) mController.cancelSelection();
                else mController.mHandledKey = KeyEvent.KEYCODE_UNKNOWN;
            }
        }

        @Override
        public boolean isAutoScrollActive() {
            return mController.isActive();
        }

        @Override
        public boolean canScrollInDirection(final int direction) {
            return mController.mHost.mInputRouter.canScrollInDirection(direction);
        }

        @Override
        public int scrollBy(final int pixels) {
            return mController.mHost.scrollForInput(pixels);
        }

        @Override
        public void onAutoScrolled(final int appliedPixels) {
            mController.updateHitSelection(mController.mLastX, mController.mLastY);
        }
    }
}
