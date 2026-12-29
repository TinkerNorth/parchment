// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.Adapter;
import android.widget.AdapterView;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import java.util.Arrays;
import java.util.Objects;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;

/**
 * Pinch-to-zoom continuous column-morphing controller for {@link GridView} and {@link
 * MasonryGridView}.
 *
 * <p>Spreading two fingers zooms in toward fewer, larger columns (lower tier index), while pinching
 * fingers together zooms out toward more, smaller columns (higher tier index). The item beneath the
 * pinch focus is captured on gesture begin and re-anchored at its viewport offset whenever a tier
 * boundary is crossed so the pinched item stays locked under the user's fingers.
 *
 * <p>Call {@link #close()} to detach touch interception, remove any installed accessibility
 * delegate, cancel settle animations, and restore neutral view scale.
 */
public final class GridPinchZoomController implements AutoCloseable {

    private static final float SCALE_PER_TIER = 1.4f;
    private static final double LOG_SCALE_PER_TIER = Math.log(SCALE_PER_TIER);
    private static final float MIN_VISUAL_SCALE = 0.75f;
    private static final float MAX_VISUAL_SCALE = 1.35f;
    private static final float SETTLE_EPSILON = 0.001f;
    private static final long SETTLE_DURATION_MS = 180L;
    private static final String STATE_COLUMN_COUNT = "parchment.pinch.column_count";
    private static final String STATE_TIER_INDEX = "parchment.pinch.tier_index";

    /** Receives notification when the active column tier changes. */
    public interface OnColumnTierChangedListener {
        /**
         * Called whenever the grid transitions to a new column tier via pinch, programmatic zoom,
         * or accessibility action.
         *
         * @param columnCount new positive column count
         * @param tierIndex zero-based index into the sorted ascending column tiers array
         * @param focalStableId stable item ID of the focal item, or {@link
         *     AdapterView#INVALID_ROW_ID} when unavailable
         * @param focalPosition adapter position of the focal item, or {@link
         *     AdapterView#INVALID_POSITION} when unavailable
         */
        void onColumnTierChanged(
                int columnCount, int tierIndex, long focalStableId, int focalPosition);
    }

    /** Receives continuous progress updates during active pinch gestures and settle animations. */
    public interface OnPinchProgressListener {
        /**
         * Called as pinch progress or visual scale updates.
         *
         * @param zoomProgress continuous tier index in {@code [0, tiers.length - 1]}
         * @param visualScale temporary visual scale factor applied around the pinch focus
         * @param isPinching {@code true} while a two-finger pinch gesture is active, {@code false}
         *     during or after settling
         */
        void onPinchProgress(float zoomProgress, float visualScale, boolean isPinching);
    }

    private final AbstractAdapterView<?, ?> mHost;
    @Nullable private final GridView<?> mGridView;
    @Nullable private final MasonryGridView<?> mMasonryGridView;
    private final int[] mTiers;
    @Nullable private final OnColumnTierChangedListener mTierListener;
    private final ScaleGestureDetector mScaleDetector;
    private final ValueAnimator mSettleAnimator;
    private final SettleListener mSettleListener;
    private final int mActionZoomInId = View.generateViewId();
    private final int mActionZoomOutId = View.generateViewId();

    @Nullable private OnPinchProgressListener mProgressListener;
    private int mCurrentTierIndex;
    private float mZoomProgress;
    private float mVisualScale = 1f;
    float mSettleStartScale = 1f;
    private boolean mPinching;
    private boolean mConsumingPinchGesture;
    private boolean mClosed;
    private boolean mCancellingSettle;

    private int mFocalPosition = AdapterView.INVALID_POSITION;
    private long mFocalStableId = AdapterView.INVALID_ROW_ID;
    private int mFocalViewportOffset;
    private float mFocusX;
    private float mFocusY;

    private boolean mAccessibilityInstalled;
    @Nullable private View.AccessibilityDelegate mPreviousAccessibilityDelegate;
    @Nullable private PinchAccessibilityDelegate mAccessibilityDelegate;

    private GridPinchZoomController(
            @NonNull final AbstractAdapterView<?, ?> host,
            @Nullable final GridView<?> gridView,
            @Nullable final MasonryGridView<?> masonryGridView,
            @NonNull final int[] sortedUniqueTiers,
            @Nullable final OnColumnTierChangedListener listener) {
        mHost = host;
        mGridView = gridView;
        mMasonryGridView = masonryGridView;
        mTiers = sortedUniqueTiers;
        mTierListener = listener;

        final int hostLanes = readHostLaneCount();
        mCurrentTierIndex = findNearestTierIndex(sortedUniqueTiers, hostLanes);
        mZoomProgress = mCurrentTierIndex;

        final ScaleListener scaleListener = new ScaleListener(this);
        mScaleDetector = new ScaleGestureDetector(host.getContext(), scaleListener);
        mScaleDetector.setQuickScaleEnabled(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Api23ScaleDetector.disableStylusScale(mScaleDetector);
        }

        mSettleListener = new SettleListener(this);
        mSettleAnimator = ValueAnimator.ofFloat(0f, 1f);
        mSettleAnimator.setDuration(SETTLE_DURATION_MS);
        mSettleAnimator.setInterpolator(new DecelerateInterpolator());
        mSettleAnimator.addUpdateListener(mSettleListener);
        mSettleAnimator.addListener(mSettleListener);

        final GridPinchZoomController previous = host.getPinchZoomController();
        if (previous != null) {
            previous.close();
        }
        host.setPinchZoomController(this);
        host.addOnAttachStateChangeListener(mSettleListener);
    }

    /**
     * Attaches a pinch-to-zoom column controller to {@code gridView}.
     *
     * @param gridView non-null target {@link GridView}
     * @param columnTiers array containing at least 2 distinct positive column counts (sorted
     *     ascending and deduplicated internally)
     * @param listener optional listener notified when the active column tier changes
     * @return closeable {@link GridPinchZoomController}
     * @throws NullPointerException if {@code gridView} is {@code null}
     * @throws IllegalArgumentException if {@code columnTiers} is null, contains non-positive
     *     values, or has fewer than 2 distinct entries
     */
    @MainThread
    @NonNull
    public static GridPinchZoomController attach(
            @NonNull final GridView<?> gridView,
            @NonNull final int[] columnTiers,
            @Nullable final OnColumnTierChangedListener listener) {
        Objects.requireNonNull(gridView, "gridView");
        final int[] normalized = normalizeTiers(columnTiers);
        return new GridPinchZoomController(gridView, gridView, null, normalized, listener);
    }

    /**
     * Attaches a pinch-to-zoom column controller to {@code masonryGridView}.
     *
     * @param masonryGridView non-null target {@link MasonryGridView}
     * @param columnTiers array containing at least 2 distinct positive column counts (sorted
     *     ascending and deduplicated internally)
     * @param listener optional listener notified when the active column tier changes
     * @return closeable {@link GridPinchZoomController}
     * @throws NullPointerException if {@code masonryGridView} is {@code null}
     * @throws IllegalArgumentException if {@code columnTiers} is null, contains non-positive
     *     values, or has fewer than 2 distinct entries
     */
    @MainThread
    @NonNull
    public static GridPinchZoomController attach(
            @NonNull final MasonryGridView<?> masonryGridView,
            @NonNull final int[] columnTiers,
            @Nullable final OnColumnTierChangedListener listener) {
        Objects.requireNonNull(masonryGridView, "masonryGridView");
        final int[] normalized = normalizeTiers(columnTiers);
        return new GridPinchZoomController(
                masonryGridView, null, masonryGridView, normalized, listener);
    }

    /**
     * Moves one tier toward fewer, larger columns while preserving the viewport center focal item.
     *
     * @return {@code true} if the column tier changed, {@code false} if closed or already at the
     *     most zoomed-in tier
     */
    @MainThread
    public boolean zoomIn() {
        if (mClosed) {
            return false;
        }
        syncTierFromHost();
        if (mCurrentTierIndex <= 0) {
            return false;
        }
        return transitionDiscreteToTier(mCurrentTierIndex - 1);
    }

    /**
     * Moves one tier toward more, smaller columns while preserving the viewport center focal item.
     *
     * @return {@code true} if the column tier changed, {@code false} if closed or already at the
     *     most zoomed-out tier
     */
    @MainThread
    public boolean zoomOut() {
        if (mClosed) {
            return false;
        }
        syncTierFromHost();
        if (mCurrentTierIndex >= mTiers.length - 1) {
            return false;
        }
        return transitionDiscreteToTier(mCurrentTierIndex + 1);
    }

    /**
     * Switches directly to {@code columnCount} if it matches one of the configured tiers,
     * preserving the viewport center focal item.
     *
     * @param columnCount target positive column count from the configured tier list
     * @return {@code true} if the tier or host lane count changed, {@code false} if closed,
     *     unconfigured, or already active
     */
    @MainThread
    public boolean setColumnCount(final int columnCount) {
        if (mClosed || columnCount <= 0) {
            return false;
        }
        final int targetTier = Arrays.binarySearch(mTiers, columnCount);
        if (targetTier < 0) {
            return false;
        }
        if (targetTier == mCurrentTierIndex && readHostLaneCount() == columnCount) {
            return false;
        }
        return transitionDiscreteToTier(targetTier);
    }

    /**
     * Returns the currently active column count.
     *
     * @return active column count from the configured tiers
     */
    public int getCurrentColumnCount() {
        return mTiers[mCurrentTierIndex];
    }

    /**
     * Returns the zero-based index of the active column count in the sorted ascending tiers array.
     *
     * @return active tier index
     */
    public int getCurrentTierIndex() {
        return mCurrentTierIndex;
    }

    /**
     * Returns the continuous zoom progress in {@code [0, tiers.length - 1]}.
     *
     * @return continuous zoom progress
     */
    public float getZoomProgress() {
        return mZoomProgress;
    }

    /**
     * Returns whether a two-finger pinch gesture is currently active.
     *
     * @return {@code true} while actively pinching
     */
    public boolean isPinching() {
        return mPinching;
    }

    /**
     * Registers or clears the listener notified of continuous pinch progress and settle updates.
     *
     * @param listener progress listener, or {@code null} to clear
     */
    public void setOnPinchProgressListener(@Nullable final OnPinchProgressListener listener) {
        mProgressListener = listener;
    }

    /**
     * Returns the custom accessibility action ID registered for {@link #zoomIn()}.
     *
     * @return accessibility action ID for zooming in
     */
    public int getZoomInActionId() {
        return mActionZoomInId;
    }

    /**
     * Returns the custom accessibility action ID registered for {@link #zoomOut()}.
     *
     * @return accessibility action ID for zooming out
     */
    public int getZoomOutActionId() {
        return mActionZoomOutId;
    }

    /**
     * Saves the controller's active column count and tier index into a {@link Bundle} suitable for
     * configuration-change or process-death persistence.
     *
     * @return non-null state bundle
     */
    @NonNull
    public Bundle saveState() {
        syncTierFromHost();
        final Bundle state = new Bundle();
        state.putInt(STATE_COLUMN_COUNT, mTiers[mCurrentTierIndex]);
        state.putInt(STATE_TIER_INDEX, mCurrentTierIndex);
        return state;
    }

    /**
     * Restores a previously saved column tier from {@code state} if this controller is still open
     * and the bundle contains a valid tier entry.
     *
     * <p>Matches by saved column count first, falling back to the nearest configured tier or a
     * clamped saved tier index if the configured tier list changed. Passing {@code null} or an
     * empty bundle is a no-op.
     *
     * @param state state bundle previously returned by {@link #saveState()}, or {@code null}
     */
    @MainThread
    public void restoreState(@Nullable final Bundle state) {
        if (mClosed || state == null) {
            return;
        }
        final int savedColumns = state.getInt(STATE_COLUMN_COUNT, -1);
        final int savedIndex = state.getInt(STATE_TIER_INDEX, Integer.MIN_VALUE);
        final int targetTier;
        if (savedColumns > 0) {
            final int exact = Arrays.binarySearch(mTiers, savedColumns);
            targetTier = exact >= 0 ? exact : findNearestTierIndex(mTiers, savedColumns);
        } else if (savedIndex != Integer.MIN_VALUE) {
            targetTier = Math.max(0, Math.min(mTiers.length - 1, savedIndex));
        } else {
            return;
        }
        cancelSettleAnimator();
        mPinching = false;
        mConsumingPinchGesture = false;
        resetVisualScale();
        final int targetColumns = mTiers[targetTier];
        final boolean changed =
                targetTier != mCurrentTierIndex || readHostLaneCount() != targetColumns;
        mCurrentTierIndex = targetTier;
        mZoomProgress = targetTier;
        if (changed) {
            if (mGridView != null) {
                mGridView.setFixedLaneCount(targetColumns);
            } else if (mMasonryGridView != null) {
                mMasonryGridView.setFixedLaneCount(targetColumns);
            }
            notifyProgress(mZoomProgress, 1f, false);
        }
    }

    /**
     * Installs custom zoom-in and zoom-out accessibility actions on the host collection view,
     * chaining cleanly with any existing {@link View.AccessibilityDelegate}. Calling more than once
     * is safe; the previous delegate is restored when {@link #close()} is called.
     */
    @MainThread
    public void installAccessibilityActions() {
        if (mClosed || mAccessibilityInstalled) {
            return;
        }
        mPreviousAccessibilityDelegate = mHost.getCurrentAccessibilityDelegate();
        mAccessibilityDelegate =
                new PinchAccessibilityDelegate(this, mPreviousAccessibilityDelegate);
        mHost.setAccessibilityDelegate(mAccessibilityDelegate);
        mAccessibilityInstalled = true;
    }

    /**
     * Detaches touch interception, restores any chained accessibility delegate, cancels settle
     * animations, and restores neutral view scale. Calling {@code close()} more than once is safe.
     */
    @Override
    @MainThread
    public void close() {
        if (mClosed) {
            return;
        }
        mClosed = true;
        cancelActiveInteraction();
        mHost.removeOnAttachStateChangeListener(mSettleListener);
        if (mHost.getPinchZoomController() == this) {
            mHost.setPinchZoomController(null);
        }
        if (mAccessibilityInstalled) {
            mAccessibilityInstalled = false;
            if (mHost.getCurrentAccessibilityDelegate() == mAccessibilityDelegate) {
                mHost.setAccessibilityDelegate(mPreviousAccessibilityDelegate);
            }
            if (mAccessibilityDelegate != null) {
                mAccessibilityDelegate.clearOwner();
                mAccessibilityDelegate = null;
            }
            mPreviousAccessibilityDelegate = null;
        }
        mProgressListener = null;
    }

    boolean onHostTouchEvent(@NonNull final MotionEvent event) {
        if (mClosed || !mHost.isEnabled()) {
            return false;
        }
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (mSettleAnimator.isRunning() || mSettleAnimator.isStarted()) {
                cancelSettleAnimator();
                mZoomProgress = mCurrentTierIndex;
                resetVisualScale();
                notifyProgress(mZoomProgress, 1f, false);
            }
            mConsumingPinchGesture = false;
            mScaleDetector.onTouchEvent(event);
            return false;
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount() >= 2) {
            if (!mConsumingPinchGesture) {
                if (mHost.isDisallowInterceptActive()) {
                    return false;
                }
                mConsumingPinchGesture = true;
                mHost.cancelCollectionTouchWithoutSnap(event);
                requestParentDisallowIntercept(true);
            }
            mScaleDetector.onTouchEvent(event);
            return true;
        }
        if (!mConsumingPinchGesture && !mPinching) {
            return false;
        }
        mScaleDetector.onTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (mPinching) {
                finishPinch();
            }
            mConsumingPinchGesture = false;
            requestParentDisallowIntercept(false);
        }
        return true;
    }

    void cancelActiveInteraction() {
        cancelSettleAnimator();
        final boolean wasPinching = mPinching;
        mPinching = false;
        mConsumingPinchGesture = false;
        mZoomProgress = mCurrentTierIndex;
        resetVisualScale();
        requestParentDisallowIntercept(false);
        if (wasPinching) {
            notifyProgress(mZoomProgress, 1f, false);
        }
    }

    private boolean transitionDiscreteToTier(final int targetTierIndex) {
        cancelSettleAnimator();
        mPinching = false;
        resetVisualScale();
        captureDiscreteFocalItem();
        mCurrentTierIndex = targetTierIndex;
        mZoomProgress = targetTierIndex;
        applyTierAndReanchor(targetTierIndex);
        notifyProgress(mZoomProgress, 1f, false);
        return true;
    }

    private void captureDiscreteFocalItem() {
        if (!mHost.isInTouchMode()) {
            final LayoutManager<?> layout = mHost.sceneLayout();
            final View focused = mHost.getFocusedChild();
            if (focused != null && focused != layout.getPinnedHeading() && focused.isShown()) {
                final int position = mHost.getPositionForView(focused);
                if (position != AdapterView.INVALID_POSITION) {
                    mFocalPosition = position;
                    mFocalStableId = resolveFocalStableId(position);
                    mFocalViewportOffset =
                            layout.getScrollDirectionManager().getViewStart(focused)
                                    - layout.getStartSizePadding();
                    return;
                }
            }
        }
        captureCenterFocalItem();
    }

    boolean onScaleBeginInternal(@NonNull final ScaleGestureDetector detector) {
        if (mClosed) {
            return false;
        }
        final boolean wasSettling = mSettleAnimator.isRunning() || mSettleAnimator.isStarted();
        cancelSettleAnimator();
        final boolean tierChanged = syncTierFromHost();
        if (tierChanged
                || !wasSettling
                || ItemMotionPose.isSystemReducedMotion(mHost.getContext())
                || Float.compare(mVisualScale, 1f) == 0) {
            mZoomProgress = mCurrentTierIndex;
            if (Float.compare(mVisualScale, 1f) != 0) {
                resetVisualScale();
            }
        } else {
            final float clampedScale = clamp(mVisualScale, MIN_VISUAL_SCALE, MAX_VISUAL_SCALE);
            mVisualScale = clampedScale;
            final float fractional = (float) (Math.log(clampedScale) / LOG_SCALE_PER_TIER);
            mZoomProgress = clamp(mCurrentTierIndex - fractional, 0f, mTiers.length - 1);
        }
        mPinching = true;
        mFocusX = sanitizeCoordinate(detector.getFocusX(), mHost.getWidth() * 0.5f);
        mFocusY = sanitizeCoordinate(detector.getFocusY(), mHost.getHeight() * 0.5f);
        captureFocalItemAt(mFocusX, mFocusY);
        notifyProgress(mZoomProgress, mVisualScale, true);
        return true;
    }

    private boolean syncTierFromHost() {
        final int nearest = findNearestTierIndex(mTiers, readHostLaneCount());
        if (nearest != mCurrentTierIndex) {
            mCurrentTierIndex = nearest;
            mZoomProgress = nearest;
            return true;
        }
        return false;
    }

    boolean onScaleInternal(@NonNull final ScaleGestureDetector detector) {
        if (mClosed || !mPinching) {
            return false;
        }
        final float scaleFactor = detector.getScaleFactor();
        if (!Float.isFinite(scaleFactor) || scaleFactor <= 0f) {
            return false;
        }
        mFocusX = sanitizeCoordinate(detector.getFocusX(), mFocusX);
        mFocusY = sanitizeCoordinate(detector.getFocusY(), mFocusY);

        final float deltaTiers = (float) (Math.log(scaleFactor) / LOG_SCALE_PER_TIER);
        final float maxProgress = mTiers.length - 1;
        mZoomProgress = clamp(mZoomProgress - deltaTiers, 0f, maxProgress);

        final int nextTier = Math.max(0, Math.min(mTiers.length - 1, Math.round(mZoomProgress)));
        if (nextTier != mCurrentTierIndex) {
            mCurrentTierIndex = nextTier;
            applyTierAndReanchor(nextTier);
        }

        if (ItemMotionPose.isSystemReducedMotion(mHost.getContext())) {
            resetVisualScale();
        } else {
            final float fractional = mCurrentTierIndex - mZoomProgress;
            final float rawScale = (float) Math.pow(SCALE_PER_TIER, fractional);
            mVisualScale = clamp(rawScale, MIN_VISUAL_SCALE, MAX_VISUAL_SCALE);
            applyVisualScale(mVisualScale, mFocusX, mFocusY);
        }
        notifyProgress(mZoomProgress, mVisualScale, true);
        return true;
    }

    void onScaleEndInternal() {
        if (mPinching) {
            finishPinch();
        }
    }

    private void finishPinch() {
        mPinching = false;
        mZoomProgress = mCurrentTierIndex;
        if (mClosed
                || ItemMotionPose.isSystemReducedMotion(mHost.getContext())
                || Math.abs(mVisualScale - 1f) < SETTLE_EPSILON) {
            cancelSettleAnimator();
            resetVisualScale();
            notifyProgress(mZoomProgress, 1f, false);
            return;
        }
        cancelSettleAnimator();
        mSettleStartScale = mVisualScale;
        mSettleAnimator.setFloatValues(0f, 1f);
        mSettleAnimator.start();
    }

    private void applyTierAndReanchor(final int tierIndex) {
        final int newColumns = mTiers[tierIndex];
        final int resolvedPosition = resolveFocalPosition();
        final long resolvedStableId = resolveFocalStableId(resolvedPosition);
        mFocalPosition = resolvedPosition;
        mFocalStableId = resolvedStableId;

        if (mGridView != null) {
            mGridView.setFixedLaneCount(newColumns);
        } else if (mMasonryGridView != null) {
            mMasonryGridView.setFixedLaneCount(newColumns);
        }
        if (resolvedPosition != AdapterView.INVALID_POSITION && mHost.getCount() > 0) {
            mHost.scrollToPositionWithOffset(resolvedPosition, mFocalViewportOffset);
        }
        final OnColumnTierChangedListener listener = mTierListener;
        if (listener != null) {
            listener.onColumnTierChanged(newColumns, tierIndex, resolvedStableId, resolvedPosition);
        }
    }

    private void captureCenterFocalItem() {
        final float paddedWidth =
                Math.max(0f, mHost.getWidth() - mHost.getPaddingLeft() - mHost.getPaddingRight());
        final float paddedHeight =
                Math.max(0f, mHost.getHeight() - mHost.getPaddingTop() - mHost.getPaddingBottom());
        final float centerX = mHost.getPaddingLeft() + paddedWidth * 0.5f;
        final float centerY = mHost.getPaddingTop() + paddedHeight * 0.5f;
        captureFocalItemAt(centerX, centerY);
    }

    private void captureFocalItemAt(final float focusX, final float focusY) {
        final LayoutManager<?> layout = mHost.sceneLayout();
        final View pinnedHeading = layout.getPinnedHeading();
        final int childCount = mHost.getChildCount();

        View bestChild = null;
        int bestPosition = AdapterView.INVALID_POSITION;
        float bestDistSq = Float.POSITIVE_INFINITY;

        for (int index = 0; index < childCount; index++) {
            final View child = mHost.getChildAt(index);
            if (child == null || child == pinnedHeading || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            final int position = mHost.getPositionForView(child);
            if (position == AdapterView.INVALID_POSITION) {
                continue;
            }
            final float dx;
            if (focusX < child.getLeft()) {
                dx = child.getLeft() - focusX;
            } else if (focusX > child.getRight()) {
                dx = focusX - child.getRight();
            } else {
                dx = 0f;
            }
            final float dy;
            if (focusY < child.getTop()) {
                dy = child.getTop() - focusY;
            } else if (focusY > child.getBottom()) {
                dy = focusY - child.getBottom();
            } else {
                dy = 0f;
            }
            final float distSq = dx * dx + dy * dy;
            if (distSq < bestDistSq || (distSq == bestDistSq && position < bestPosition)) {
                bestDistSq = distSq;
                bestChild = child;
                bestPosition = position;
                if (distSq == 0f) {
                    break;
                }
            }
        }

        if (bestChild == null) {
            mFocalPosition = AdapterView.INVALID_POSITION;
            mFocalStableId = AdapterView.INVALID_ROW_ID;
            mFocalViewportOffset = 0;
            return;
        }
        mFocalPosition = bestPosition;
        mFocalStableId = resolveFocalStableId(bestPosition);
        mFocalViewportOffset =
                layout.getScrollDirectionManager().getViewStart(bestChild)
                        - layout.getStartSizePadding();
    }

    private int resolveFocalPosition() {
        final Adapter adapter = mHost.getAdapter();
        if (adapter == null) {
            return AdapterView.INVALID_POSITION;
        }
        final int count = adapter.getCount();
        if (count <= 0) {
            return AdapterView.INVALID_POSITION;
        }
        if (mFocalStableId != AdapterView.INVALID_ROW_ID && adapter.hasStableIds()) {
            if (mFocalPosition >= 0
                    && mFocalPosition < count
                    && adapter.getItemId(mFocalPosition) == mFocalStableId) {
                return mFocalPosition;
            }
            final int found =
                    mHost.sceneLayout()
                            .getAdapterViewManager()
                            .findStableId(
                                    Long.valueOf(mFocalStableId), Math.max(0, mFocalPosition));
            if (found != LayoutManager.INVALID_POSITION && found < count) {
                return found;
            }
        }
        if (mFocalPosition == AdapterView.INVALID_POSITION) {
            return AdapterView.INVALID_POSITION;
        }
        return Math.max(0, Math.min(count - 1, mFocalPosition));
    }

    private long resolveFocalStableId(final int position) {
        final Adapter adapter = mHost.getAdapter();
        if (adapter == null || !adapter.hasStableIds() || position < 0) {
            return AdapterView.INVALID_ROW_ID;
        }
        if (position >= adapter.getCount()) {
            return AdapterView.INVALID_ROW_ID;
        }
        return adapter.getItemId(position);
    }

    private int readHostLaneCount() {
        if (mGridView != null) {
            return mGridView.sceneLayout().getRequestedOrResolvedLaneCount();
        }
        return mMasonryGridView != null ? mMasonryGridView.getLaneCount() : mTiers[0];
    }

    private void applyVisualScale(final float scale, final float pivotX, final float pivotY) {
        if (Float.compare(mHost.getPivotX(), pivotX) != 0) {
            mHost.setPivotX(pivotX);
        }
        if (Float.compare(mHost.getPivotY(), pivotY) != 0) {
            mHost.setPivotY(pivotY);
        }
        if (Float.compare(mHost.getScaleX(), scale) != 0) {
            mHost.setScaleX(scale);
        }
        if (Float.compare(mHost.getScaleY(), scale) != 0) {
            mHost.setScaleY(scale);
        }
    }

    private void resetVisualScale() {
        mVisualScale = 1f;
        if (Float.compare(mHost.getScaleX(), 1f) != 0) {
            mHost.setScaleX(1f);
        }
        if (Float.compare(mHost.getScaleY(), 1f) != 0) {
            mHost.setScaleY(1f);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Api28Pivot.resetPivot(mHost);
        } else {
            final float centerX = mHost.getWidth() * 0.5f;
            final float centerY = mHost.getHeight() * 0.5f;
            if (Float.compare(mHost.getPivotX(), centerX) != 0) {
                mHost.setPivotX(centerX);
            }
            if (Float.compare(mHost.getPivotY(), centerY) != 0) {
                mHost.setPivotY(centerY);
            }
        }
    }

    private void cancelSettleAnimator() {
        if (mSettleAnimator.isRunning() || mSettleAnimator.isStarted()) {
            mCancellingSettle = true;
            try {
                mSettleAnimator.cancel();
            } finally {
                mCancellingSettle = false;
            }
        }
    }

    void onSettleUpdate(final float scale) {
        if (mClosed || mPinching) {
            return;
        }
        mVisualScale = scale;
        applyVisualScale(scale, mFocusX, mFocusY);
        notifyProgress(mZoomProgress, scale, false);
    }

    void onSettleEnd() {
        if (mClosed || mCancellingSettle || mPinching) {
            return;
        }
        resetVisualScale();
        notifyProgress(mZoomProgress, 1f, false);
    }

    private void notifyProgress(
            final float zoomProgress, final float visualScale, final boolean isPinching) {
        final OnPinchProgressListener listener = mProgressListener;
        if (listener != null) {
            listener.onPinchProgress(zoomProgress, visualScale, isPinching);
        }
    }

    private void requestParentDisallowIntercept(final boolean disallow) {
        final ViewParent parent = mHost.getParent();
        if (parent != null) {
            parent.requestDisallowInterceptTouchEvent(disallow);
        }
    }

    void populateAccessibilityActions(@NonNull final AccessibilityNodeInfo info) {
        if (mClosed || !mHost.isEnabled()) {
            return;
        }
        syncTierFromHost();
        if (mCurrentTierIndex > 0) {
            info.addAction(
                    new AccessibilityNodeInfo.AccessibilityAction(mActionZoomInId, "Zoom in"));
        }
        if (mCurrentTierIndex < mTiers.length - 1) {
            info.addAction(
                    new AccessibilityNodeInfo.AccessibilityAction(mActionZoomOutId, "Zoom out"));
        }
    }

    boolean performAccessibilityActionInternal(final int action) {
        if (mClosed || !mHost.isEnabled()) {
            return false;
        }
        if (action == mActionZoomInId) {
            return zoomIn();
        }
        if (action == mActionZoomOutId) {
            return zoomOut();
        }
        return false;
    }

    @NonNull
    private static int[] normalizeTiers(@Nullable final int[] columnTiers) {
        if (columnTiers == null || columnTiers.length < 2) {
            throw new IllegalArgumentException(
                    "columnTiers must contain at least 2 positive column counts");
        }
        final int[] copy = Arrays.copyOf(columnTiers, columnTiers.length);
        for (int index = 0; index < copy.length; index++) {
            if (copy[index] <= 0) {
                throw new IllegalArgumentException("All column tier counts must be positive");
            }
        }
        Arrays.sort(copy);
        int uniqueCount = 1;
        for (int index = 1; index < copy.length; index++) {
            if (copy[index] != copy[uniqueCount - 1]) {
                copy[uniqueCount++] = copy[index];
            }
        }
        if (uniqueCount < 2) {
            throw new IllegalArgumentException(
                    "columnTiers must contain at least 2 distinct positive column counts");
        }
        return uniqueCount == copy.length ? copy : Arrays.copyOf(copy, uniqueCount);
    }

    private static int findNearestTierIndex(@NonNull final int[] tiers, final int currentLanes) {
        int bestIndex = 0;
        int bestDistance = Math.abs(tiers[0] - currentLanes);
        for (int index = 1; index < tiers.length; index++) {
            final int distance = Math.abs(tiers[index] - currentLanes);
            if (distance < bestDistance) {
                bestDistance = distance;
                bestIndex = index;
            }
        }
        return bestIndex;
    }

    private static float sanitizeCoordinate(final float value, final float fallback) {
        return Float.isFinite(value) ? value : fallback;
    }

    private static float clamp(final float value, final float min, final float max) {
        if (!Float.isFinite(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static final class ScaleListener
            extends ScaleGestureDetector.SimpleOnScaleGestureListener {
        private final GridPinchZoomController mOwner;

        ScaleListener(@NonNull final GridPinchZoomController owner) {
            mOwner = owner;
        }

        @Override
        public boolean onScaleBegin(final ScaleGestureDetector detector) {
            return mOwner.onScaleBeginInternal(detector);
        }

        @Override
        public boolean onScale(final ScaleGestureDetector detector) {
            return mOwner.onScaleInternal(detector);
        }

        @Override
        public void onScaleEnd(final ScaleGestureDetector detector) {
            mOwner.onScaleEndInternal();
        }
    }

    private static final class SettleListener extends AnimatorListenerAdapter
            implements ValueAnimator.AnimatorUpdateListener, View.OnAttachStateChangeListener {
        private final GridPinchZoomController mOwner;

        SettleListener(@NonNull final GridPinchZoomController owner) {
            mOwner = owner;
        }

        @Override
        public void onAnimationUpdate(final ValueAnimator animation) {
            final float fraction = animation.getAnimatedFraction();
            final float value =
                    mOwner.mSettleStartScale + (1f - mOwner.mSettleStartScale) * fraction;
            mOwner.onSettleUpdate(value);
        }

        @Override
        public void onAnimationEnd(final Animator animation) {
            mOwner.onSettleEnd();
        }

        @Override
        public void onViewAttachedToWindow(final View view) {}

        @Override
        public void onViewDetachedFromWindow(final View view) {
            mOwner.cancelActiveInteraction();
        }
    }

    private static final class PinchAccessibilityDelegate extends View.AccessibilityDelegate {
        @Nullable private GridPinchZoomController mOwner;
        @Nullable private final View.AccessibilityDelegate mWrapped;

        PinchAccessibilityDelegate(
                @NonNull final GridPinchZoomController owner,
                @Nullable final View.AccessibilityDelegate wrapped) {
            mOwner = owner;
            mWrapped = wrapped;
        }

        void clearOwner() {
            mOwner = null;
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(
                final View host, final AccessibilityNodeInfo info) {
            if (mWrapped != null) {
                mWrapped.onInitializeAccessibilityNodeInfo(host, info);
            } else {
                super.onInitializeAccessibilityNodeInfo(host, info);
            }
            final GridPinchZoomController owner = mOwner;
            if (owner != null) {
                owner.populateAccessibilityActions(info);
            }
        }

        @Override
        public boolean performAccessibilityAction(
                final View host, final int action, final Bundle args) {
            final GridPinchZoomController owner = mOwner;
            if (owner != null && owner.performAccessibilityActionInternal(action)) {
                return true;
            }
            if (mWrapped != null) {
                return mWrapped.performAccessibilityAction(host, action, args);
            }
            return super.performAccessibilityAction(host, action, args);
        }

        @Override
        public void sendAccessibilityEvent(final View host, final int eventType) {
            if (mWrapped != null) {
                mWrapped.sendAccessibilityEvent(host, eventType);
            } else {
                super.sendAccessibilityEvent(host, eventType);
            }
        }

        @Override
        public void sendAccessibilityEventUnchecked(
                final View host, final AccessibilityEvent event) {
            if (mWrapped != null) {
                mWrapped.sendAccessibilityEventUnchecked(host, event);
            } else {
                super.sendAccessibilityEventUnchecked(host, event);
            }
        }

        @Override
        public boolean dispatchPopulateAccessibilityEvent(
                final View host, final AccessibilityEvent event) {
            if (mWrapped != null) {
                return mWrapped.dispatchPopulateAccessibilityEvent(host, event);
            }
            return super.dispatchPopulateAccessibilityEvent(host, event);
        }

        @Override
        public void onPopulateAccessibilityEvent(final View host, final AccessibilityEvent event) {
            if (mWrapped != null) {
                mWrapped.onPopulateAccessibilityEvent(host, event);
            } else {
                super.onPopulateAccessibilityEvent(host, event);
            }
        }

        @Override
        public void onInitializeAccessibilityEvent(
                final View host, final AccessibilityEvent event) {
            if (mWrapped != null) {
                mWrapped.onInitializeAccessibilityEvent(host, event);
            } else {
                super.onInitializeAccessibilityEvent(host, event);
            }
        }

        @Override
        public boolean onRequestSendAccessibilityEvent(
                final ViewGroup host, final View child, final AccessibilityEvent event) {
            if (mWrapped != null) {
                return mWrapped.onRequestSendAccessibilityEvent(host, child, event);
            }
            return super.onRequestSendAccessibilityEvent(host, child, event);
        }

        @Override
        public AccessibilityNodeProvider getAccessibilityNodeProvider(final View host) {
            if (mWrapped != null) {
                return mWrapped.getAccessibilityNodeProvider(host);
            }
            return super.getAccessibilityNodeProvider(host);
        }

        @Override
        @RequiresApi(Build.VERSION_CODES.O)
        public void addExtraDataToAccessibilityNodeInfo(
                final View host,
                final AccessibilityNodeInfo info,
                final String extraDataKey,
                final Bundle arguments) {
            if (mWrapped != null) {
                mWrapped.addExtraDataToAccessibilityNodeInfo(host, info, extraDataKey, arguments);
            } else {
                super.addExtraDataToAccessibilityNodeInfo(host, info, extraDataKey, arguments);
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private static final class Api23ScaleDetector {
        private Api23ScaleDetector() {}

        static void disableStylusScale(@NonNull final ScaleGestureDetector detector) {
            detector.setStylusScaleEnabled(false);
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private static final class Api28Pivot {
        private Api28Pivot() {}

        static void resetPivot(@NonNull final View view) {
            view.resetPivot();
        }
    }
}
