// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.atlas;

import android.app.Activity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.TextView;
import androidx.annotation.Nullable;
import mobi.parchment.host.PreDrawTelemetryThrottle;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.RecyclerParallaxView;

/** Observes just the active Atlas pair and publishes changes after layout has finished. */
public final class HardwarePlaneStatusMonitor extends PreDrawTelemetryThrottle
        implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
    private final Activity mActivity;
    private final TextView mStatus;
    private View mPair;
    private ViewTreeObserver mTree;
    private boolean mHasRendered;
    private boolean mDisplayedActive;
    private ActivePlaneProbe mProbe;
    private int mDispatchCount;

    public HardwarePlaneStatusMonitor(final Activity activity, final TextView status) {
        mActivity = activity;
        mStatus = status;
    }

    public void observe(@Nullable final View pair) {
        clear();
        if (pair == null) {
            mStatus.setVisibility(View.GONE);
            return;
        }
        mPair = pair;
        pair.addOnAttachStateChangeListener(this);
        if (pair.isAttachedToWindow()) {
            attachObserver(pair);
        }
        mStatus.setVisibility(View.VISIBLE);
        update();
    }

    public void clear() {
        cancel();
        if (mPair != null) {
            mPair.removeOnAttachStateChangeListener(this);
            removeObserver(mPair);
            mPair = null;
        }
        mHasRendered = false;
    }

    public void update() {
        if (!canRender()) {
            return;
        }
        if (mPair.isInLayout() || mStatus.isInLayout()) {
            scheduleIfChanged();
            return;
        }
        cancel();
        display(isActive());
    }

    @Override
    public void onViewAttachedToWindow(final View view) {
        if (view == mPair && canRender()) {
            attachObserver(view);
            update();
        }
    }

    @Override
    public void onViewDetachedFromWindow(final View view) {
        if (view == mPair) {
            clear();
        }
    }

    @Override
    public boolean onPreDraw() {
        mDispatchCount++;
        if (canRender()) {
            scheduleIfChanged();
        }
        return true;
    }

    @Override
    protected void render(final boolean force) {
        if (canRender()) {
            display(isActive());
        }
    }

    private void attachObserver(final View pair) {
        removeObserver(pair);
        final ViewTreeObserver tree = pair.getViewTreeObserver();
        if (tree.isAlive()) {
            mTree = tree;
            tree.addOnPreDrawListener(this);
        }
    }

    private void removeObserver(final View pair) {
        if (mTree != null && mTree.isAlive()) {
            mTree.removeOnPreDrawListener(this);
        }
        final ViewTreeObserver current = pair.getViewTreeObserver();
        if (current != mTree && current.isAlive()) {
            current.removeOnPreDrawListener(this);
        }
        mTree = null;
    }

    private boolean canRender() {
        return mPair != null && !mActivity.isFinishing() && !mActivity.isDestroyed();
    }

    private boolean isActive() {
        if (mProbe != null) {
            return mProbe.isHardwarePlaneActive(mPair);
        }
        if (mPair instanceof RecyclerParallaxView) {
            return ((RecyclerParallaxView) mPair).isHardwareBackgroundPlaneActive();
        }
        return mPair instanceof ParallaxView
                && ((ParallaxView) mPair).isHardwareBackgroundPlaneActive();
    }

    private void scheduleIfChanged() {
        if (!isPending() && (!mHasRendered || mDisplayedActive != isActive())) {
            schedule(mStatus, false);
        }
    }

    private void display(final boolean active) {
        if (mHasRendered && mDisplayedActive == active) {
            return;
        }
        mHasRendered = true;
        mDisplayedActive = active;
        mStatus.setText(
                active
                        ? R.string.atlas_hardware_plane_active
                        : R.string.atlas_hardware_plane_fallback);
    }

    public interface ActivePlaneProbe {
        boolean isHardwarePlaneActive(View pair);
    }

    public void setProbeForTest(final ActivePlaneProbe probe) {
        mProbe = probe;
    }

    public int dispatchCountForTest() {
        return mDispatchCount;
    }

    public boolean isObserving() {
        return mTree != null;
    }

    public boolean hasAttachListener() {
        return mPair != null;
    }
}
