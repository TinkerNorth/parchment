// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.atlas;

import android.view.View;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.DepthBackdropDrawable;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.BlurEffects;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.ScrollState;

/** Owns the depth drawable, foreground listener and background blur of one Atlas stage. */
public final class AtlasDepthBackdropController extends RecyclerView.OnScrollListener
        implements OnScrollListener {
    private static final float DEPTH_BLUR_RADIUS_DP = 10f;
    private final FrameLayout mStage;
    private DepthBackdropDrawable mBackdrop;
    private View mBlurredBackground;
    private AbstractAdapterView<?, ?> mParchment;
    private RecyclerView mRecycler;
    private long mScrollOffsetPx;

    public AtlasDepthBackdropController(final FrameLayout stage) {
        mStage = stage;
    }

    public void show(final View pair, final boolean vertical, final boolean reduced) {
        clear();
        if (mBackdrop == null) {
            mBackdrop = new DepthBackdropDrawable(mStage.getContext());
        }
        mBackdrop.setVertical(vertical);
        mBackdrop.setReducedMotion(reduced);
        mBackdrop.setScrollOffset(0L);
        mStage.setBackground(mBackdrop);
        observe(pair.findViewById(R.id.atlas_foreground));
        final View background = pair.findViewById(R.id.atlas_background);
        if (background != null) {
            final float density = mStage.getResources().getDisplayMetrics().density;
            final float radius = DEPTH_BLUR_RADIUS_DP * density;
            BlurEffects.apply(background, radius);
            mBlurredBackground = background;
        }
    }

    private void observe(final View foreground) {
        if (foreground instanceof AbstractAdapterView<?, ?>) {
            mParchment = (AbstractAdapterView<?, ?>) foreground;
            mParchment.addOnScrollListener(this);
        } else if (foreground instanceof RecyclerView) {
            mRecycler = (RecyclerView) foreground;
            mRecycler.addOnScrollListener(this);
        }
    }

    public void clear() {
        if (mBlurredBackground != null) {
            BlurEffects.clear(mBlurredBackground);
            mBlurredBackground = null;
        }
        if (mParchment != null) {
            mParchment.removeOnScrollListener(this);
            mParchment = null;
        }
        if (mRecycler != null) {
            mRecycler.removeOnScrollListener(this);
            mRecycler = null;
        }
        mScrollOffsetPx = 0L;
        if (mBackdrop != null && mStage.getBackground() == mBackdrop) {
            mStage.setBackgroundResource(R.color.suite_canvas);
        }
    }

    public void setReducedMotion(final boolean reduced) {
        if (mBackdrop != null) {
            mBackdrop.setReducedMotion(reduced);
        }
    }

    @Override
    public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
        if (view != mParchment) {
            return;
        }
        final long exact = view.getScrollOffsetPixels();
        if (exact != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
            mScrollOffsetPx = exact;
        } else {
            mScrollOffsetPx -= displacement;
        }
        mBackdrop.setScrollOffset(mScrollOffsetPx);
    }

    @Override
    public void onScrollStateChanged(
            final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {}

    @Override
    public void onScrolled(@NonNull final RecyclerView view, final int dx, final int dy) {
        if (view != mRecycler) {
            return;
        }
        final int displacement = mBackdrop.isVertical() ? dy : dx;
        mScrollOffsetPx += displacement;
        mBackdrop.setScrollOffset(mScrollOffsetPx);
    }

    @Nullable
    public DepthBackdropDrawable backdrop() {
        return mBackdrop;
    }

    @Nullable
    public View blurredBackground() {
        return mBlurredBackground;
    }
}
