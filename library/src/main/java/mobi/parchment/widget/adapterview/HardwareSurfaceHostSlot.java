// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import java.util.ArrayList;

/**
 * Manages the internal {@link HardwareParallaxPlane.ParallaxSurfaceHost} child inside {@link
 * ParallaxStage}, isolating hierarchy mutations, drawing order, layout bounds, accessibility
 * exclusion, and deferred pre-draw synchronization.
 */
final class HardwareSurfaceHostSlot {
    private final ParallaxStage mStage;
    private final Runnable mDeferredSyncRunnable;
    private HardwareParallaxPlane.ParallaxSurfaceHost mSurfaceHost;
    private boolean mMutatingSurfaceHost;
    private boolean mInHardwarePreDraw;
    private boolean mDeferredSyncPosted;

    HardwareSurfaceHostSlot(final ParallaxStage stage) {
        mStage = stage;
        mDeferredSyncRunnable = new DeferredSyncRunnable(this);
    }

    HardwareParallaxPlane.ParallaxSurfaceHost surfaceHost() {
        return mSurfaceHost;
    }

    boolean isInternalHardwareHost(final View view) {
        return mSurfaceHost != null && view == mSurfaceHost;
    }

    void setInHardwarePreDraw(final boolean inPreDraw) {
        mInHardwarePreDraw = inPreDraw;
    }

    void attach(final HardwareParallaxPlane.ParallaxSurfaceHost host) {
        cancelDeferredDetach();
        if (mSurfaceHost == host && host.getParent() == mStage) {
            layoutToMatch(mStage.backgroundPlaneView());
            return;
        }
        if (mInHardwarePreDraw) {
            scheduleDeferredSync();
            return;
        }
        if (mSurfaceHost != null && mSurfaceHost != host) {
            detachNow(mSurfaceHost);
        }
        mSurfaceHost = host;
        mMutatingSurfaceHost = true;
        try {
            mStage.addInternalSurfaceHostView(host);
        } finally {
            mMutatingSurfaceHost = false;
        }
        mStage.updateChildrenDrawingOrderEnabled(true);
        layoutToMatch(mStage.backgroundPlaneView());
        mStage.invalidate();
    }

    void detach(final HardwareParallaxPlane.ParallaxSurfaceHost host) {
        if (host == null) {
            return;
        }
        if (mInHardwarePreDraw) {
            scheduleDeferredSync();
            return;
        }
        detachNow(host);
    }

    void detachNow(final HardwareParallaxPlane.ParallaxSurfaceHost host) {
        cancelDeferredDetach();
        if (host == null) {
            return;
        }
        if (mSurfaceHost == host) {
            mSurfaceHost = null;
        }
        mStage.updateChildrenDrawingOrderEnabled(mSurfaceHost != null);
        if (host.getParent() == mStage) {
            mMutatingSurfaceHost = true;
            try {
                mStage.removeInternalSurfaceHostView(host);
            } finally {
                mMutatingSurfaceHost = false;
            }
        }
    }

    void cancelDeferredDetach() {
        if (mDeferredSyncPosted) {
            mStage.removeCallbacks(mDeferredSyncRunnable);
            mDeferredSyncPosted = false;
        }
    }

    void measureToMatch(final AbstractAdapterView<?, ?> background) {
        final HardwareParallaxPlane.ParallaxSurfaceHost host = mSurfaceHost;
        if (host == null || host.getParent() != mStage) {
            return;
        }
        final boolean hasVisibleBackground =
                background != null && background.getVisibility() != View.GONE;
        final int hostWidth = hasVisibleBackground ? background.getMeasuredWidth() : 0;
        final int hostHeight = hasVisibleBackground ? background.getMeasuredHeight() : 0;
        host.measure(
                View.MeasureSpec.makeMeasureSpec(hostWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(hostHeight, View.MeasureSpec.EXACTLY));
    }

    void layoutToMatch(final AbstractAdapterView<?, ?> background) {
        final HardwareParallaxPlane.ParallaxSurfaceHost host = mSurfaceHost;
        if (host == null || host.getParent() != mStage) {
            return;
        }
        if (background != null && background.getVisibility() != View.GONE) {
            final int width = Math.max(0, background.getRight() - background.getLeft());
            final int height = Math.max(0, background.getBottom() - background.getTop());
            if (host.getMeasuredWidth() != width || host.getMeasuredHeight() != height) {
                host.measure(
                        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            }
            host.layout(
                    background.getLeft(),
                    background.getTop(),
                    background.getRight(),
                    background.getBottom());
        } else {
            if (host.getMeasuredWidth() != 0 || host.getMeasuredHeight() != 0) {
                host.measure(
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.EXACTLY));
            }
            host.layout(0, 0, 0, 0);
        }
    }

    int planeChildCount() {
        final int total = mStage.getChildCount();
        if (mSurfaceHost != null && mSurfaceHost.getParent() == mStage) {
            return Math.max(0, total - 1);
        }
        return total;
    }

    View planeChildAt(final int logicalIndex) {
        int seen = 0;
        final int total = mStage.getChildCount();
        for (int i = 0; i < total; i++) {
            final View child = mStage.getChildAt(i);
            if (child == mSurfaceHost) {
                continue;
            }
            if (seen == logicalIndex) {
                return child;
            }
            seen++;
        }
        return null;
    }

    boolean onInternalHierarchyChange(final View child, final boolean added) {
        if (mMutatingSurfaceHost) {
            return true;
        }
        if (child == mSurfaceHost) {
            if (!added) {
                mSurfaceHost = null;
                mStage.updateChildrenDrawingOrderEnabled(false);
                mStage.onExternalSurfaceHostRemoved();
            }
            return true;
        }
        return false;
    }

    void removeFromAccessibility(final ArrayList<View> children) {
        if (mSurfaceHost != null) {
            children.remove(mSurfaceHost);
        }
    }

    int resolveChildDrawingOrder(final int childCount, final int drawingPosition) {
        if (mSurfaceHost != null
                && childCount > 1
                && mStage.getChildAt(childCount - 1) == mSurfaceHost) {
            if (drawingPosition == 0) {
                return childCount - 1;
            }
            return drawingPosition - 1;
        }
        return -1;
    }

    private void scheduleDeferredSync() {
        if (mDeferredSyncPosted) {
            return;
        }
        mDeferredSyncPosted = true;
        mStage.post(mDeferredSyncRunnable);
    }

    private void syncDeferred() {
        mDeferredSyncPosted = false;
        final HardwareParallaxPlane.ParallaxSurfaceHost desired =
                mStage.desiredSurfaceHostForDeferredSync();
        if (mSurfaceHost != null && mSurfaceHost != desired) {
            detachNow(mSurfaceHost);
        }
        if (desired != null && desired.getParent() != mStage) {
            attach(desired);
        }
    }

    private static final class DeferredSyncRunnable implements Runnable {
        private final HardwareSurfaceHostSlot mSlot;

        DeferredSyncRunnable(final HardwareSurfaceHostSlot slot) {
            mSlot = slot;
        }

        @Override
        public void run() {
            mSlot.syncDeferred();
        }
    }
}
