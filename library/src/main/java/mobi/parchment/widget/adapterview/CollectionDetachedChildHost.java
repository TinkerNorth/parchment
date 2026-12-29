// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;

/**
 * Manages temporary layout-time view detachment, permanent removal cleanup, and re-entrancy-safe
 * batch finalization via an integer {@code mFinishingDetachedViews} depth counter.
 */
final class CollectionDetachedChildHost {
    private final AbstractAdapterView<?, ?> mHost;
    private final ArrayList<View> mDetachedViews = new ArrayList<>();
    private final Runnable mScheduleCleanupRunnable;
    private final Runnable mCleanupRunnable;
    private boolean mDetachedCleanupPosted;
    private int mFinishingDetachedViews;
    private View mDeferredFocusDetachCandidate;

    CollectionDetachedChildHost(
            final AbstractAdapterView<?, ?> host,
            final Runnable scheduleCleanupRunnable,
            final Runnable cleanupRunnable) {
        mHost = host;
        mScheduleCleanupRunnable = scheduleCleanupRunnable;
        mCleanupRunnable = cleanupRunnable;
    }

    boolean isFinishingDetachedViews() {
        return mFinishingDetachedViews > 0;
    }

    boolean isEmpty() {
        return mDetachedViews.isEmpty();
    }

    ArrayList<View> detachedViewsForTest() {
        return mDetachedViews;
    }

    void detachViewForLayout(final View view, final int removalReason) {
        if (view.getParent() == mHost) {
            final boolean mustRemoveNow =
                    !mHost.isAttachedToWindow()
                            || view.hasTransientState()
                            || view.getAnimation() != null
                            || mHost.mItemTransitions != null;
            if (mustRemoveNow) {
                removeViewInAdapterView(view);
                return;
            }
        }
        prepareForChildRemoval(view, removalReason);
        if (view.getParent() != mHost) {
            mHost.mMotionHost.onChildRemoved(view);
            mHost.extensions().dispatchChildRemoved(view, removalReason);
            return;
        }
        mHost.detachViewFromParentInternal(view);
        mDetachedViews.add(view);
        mHost.mMotionHost.onChildRemoved(view);
        mHost.markChildrenChanged();
        mHost.extensions().dispatchChildRemoved(view, removalReason);
        if (mHost.mAdapterViewInitializer != null
                && !mHost.mAdapterViewInitializer.getAdapterViewManager().isInLayoutPass()
                && !mDetachedCleanupPosted) {
            mDetachedCleanupPosted = true;
            if (mHost.mInMeasurePass) {
                mHost.post(mCleanupRunnable);
            } else {
                mHost.postOnAnimation(mScheduleCleanupRunnable);
            }
        }
    }

    void finishDetachedViews() {
        cancelPendingDetachedCleanup();
        mFinishingDetachedViews++;
        try {
            while (!mDetachedViews.isEmpty()) {
                final int lastIndex = mDetachedViews.size() - 1;
                final View detached = mDetachedViews.remove(lastIndex);
                removeTemporarilyDetachedView(detached);
            }
        } finally {
            mFinishingDetachedViews--;
            if (mFinishingDetachedViews == 0) {
                flushDeferredFocusAnchor();
            }
        }
    }

    void finishDetachedView(final View view) {
        if (!takeDetachedView(view)) {
            return;
        }
        mFinishingDetachedViews++;
        try {
            removeTemporarilyDetachedView(view);
        } finally {
            mFinishingDetachedViews--;
            if (mFinishingDetachedViews == 0) {
                flushDeferredFocusAnchor();
            }
        }
    }

    void cleanupPendingDetachedViews() {
        cancelPendingDetachedCleanup();
        if (mHost.mAdapterViewInitializer != null) {
            mHost.mAdapterViewInitializer.getAdapterViewManager().finishUpdateLayout(false);
        }
        finishDetachedViews();
    }

    void cancelPendingDetachedCleanup() {
        if (mDetachedCleanupPosted) {
            mDetachedCleanupPosted = false;
            mHost.removeCallbacks(mScheduleCleanupRunnable);
            mHost.removeCallbacks(mCleanupRunnable);
        }
    }

    void runScheduleCleanup() {
        if (!mDetachedCleanupPosted || mDetachedViews.isEmpty()) {
            mDetachedCleanupPosted = false;
            return;
        }
        mHost.post(mCleanupRunnable);
    }

    void runCleanup() {
        mDetachedCleanupPosted = false;
        if (!mDetachedViews.isEmpty()) {
            cleanupPendingDetachedViews();
        }
    }

    boolean addViewInAdapterView(
            final View child, final int index, final ViewGroup.LayoutParams layoutParams) {
        final ItemTransitions transitions = mHost.mItemTransitions;
        if (transitions != null) transitions.beforeAttach(child);
        ItemAccessibilityDelegate.bind(child);
        final int childCount = mHost.getChildCount();
        final int drawPosition = Math.min(index, childCount);
        mHost.extensions().dispatchChildAttached(child);
        mHost.markChildrenChanged();
        final boolean added;
        if (takeDetachedView(child)) {
            mHost.attachViewToParentInternal(child, drawPosition, layoutParams);
            added = true;
        } else {
            added = mHost.addViewInLayoutInternal(child, drawPosition, layoutParams, true);
        }
        if (added) {
            mHost.mFramePipeline.mTelemetry.onChildAttachedForFlingCache(child);
        }
        return added;
    }

    void removeViewInAdapterView(final View view) {
        prepareForChildRemoval(view, HostLifecycleHub.REMOVAL_TEARDOWN);
        if (takeDetachedView(view)) {
            mFinishingDetachedViews++;
            try {
                removeTemporarilyDetachedView(view);
            } finally {
                mFinishingDetachedViews--;
                if (mFinishingDetachedViews == 0) {
                    flushDeferredFocusAnchor();
                }
            }
        } else {
            mHost.removeViewInLayoutInternal(view);
        }
        mHost.mMotionHost.onChildRemoved(view);
        mHost.extensions().dispatchChildRemoved(view, HostLifecycleHub.REMOVAL_TEARDOWN);
        final ItemTransitions transitions = mHost.mItemTransitions;
        final boolean inOverlay = transitions != null && transitions.removed(view);
        // ViewGroup continues to draw a removed child until its legacy Animation finishes.
        if ((inOverlay || view.getAnimation() != null) && mHost.mAdapterViewInitializer != null) {
            mHost.mAdapterViewInitializer.getAdapterViewManager().discard(view);
        }
        mHost.markChildrenChanged();
    }

    private void prepareForChildRemoval(final View view, final int removalReason) {
        if (mHost.mAdapterViewInitializer != null) {
            mHost.mAdapterViewInitializer.getLayoutManager().clearPressedView(view);
        }
        mHost.mFramePipeline.mTelemetry.removeChildFromFlingCache(view);
        if (removalReason != RemovalReason.UPDATE_REBUILD) {
            mHost.notifyItemGesturesRemoved(view);
        }
        mHost.mMotionHost.mSpatialHost.clearSkippedPinnedHeadingIfMatches(view);
        mHost.mInputRouter.clearConfirmTargetIfMatches(view);
        if (mHost.checkedItems() != null) {
            view.setActivated(false);
        }
        if (mHost.mPassive && view.getAnimation() != null) {
            view.clearAnimation();
        }
    }

    private void removeTemporarilyDetachedView(final View view) {
        mHost.notifyItemGesturesRemoved(view);
        final boolean hadFocus = view == mHost.getFocusedChild() || view.hasFocus();
        if (view == mHost.getFocusedChild()) {
            mHost.clearChildFocus(view);
        }
        if (view.hasFocus()) {
            view.clearFocus();
        }
        if (view.getParent() == null) {
            if (view.getAnimation() != null) {
                view.clearAnimation();
            }
            final ViewGroup.LayoutParams params =
                    view.getLayoutParams() != null
                            ? view.getLayoutParams()
                            : mHost.generateDefaultLayoutParamsInternal();
            mHost.attachViewToParentInternal(view, 0, params);
            mHost.removeViewInLayoutInternal(view);
        }
        if (hadFocus) {
            if (mFinishingDetachedViews > 0) {
                mDeferredFocusDetachCandidate = view;
            } else {
                mHost.focusCoordinator().anchorFocusAfterChildDetach(view);
            }
        }
    }

    private void flushDeferredFocusAnchor() {
        final View candidate = mDeferredFocusDetachCandidate;
        mDeferredFocusDetachCandidate = null;
        if (candidate != null) {
            mHost.focusCoordinator().anchorFocusAfterChildDetach(candidate);
        }
    }

    private boolean takeDetachedView(final View child) {
        if (mDetachedViews.isEmpty()) {
            return false;
        }
        final int lastIndex = mDetachedViews.size() - 1;
        for (int index = lastIndex; index >= 0; index--) {
            if (mDetachedViews.get(index) == child) {
                if (index != lastIndex) {
                    mDetachedViews.set(index, mDetachedViews.get(lastIndex));
                }
                mDetachedViews.remove(lastIndex);
                if (mDetachedViews.isEmpty()) {
                    cancelPendingDetachedCleanup();
                }
                return true;
            }
        }
        return false;
    }
}
