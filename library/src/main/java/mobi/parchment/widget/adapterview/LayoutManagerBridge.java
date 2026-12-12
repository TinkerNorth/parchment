// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManager;

public class LayoutManagerBridge {

    private final LayoutManager<?> mLayoutManager;

    public LayoutManagerBridge(final LayoutManager<?> layoutManager) {
        mLayoutManager = layoutManager;
    }

    public int onSingleTapUp(final ViewGroup viewGroup, final View view) {
        if (mLayoutManager == null) return 0;

        final boolean requestLayout = mLayoutManager.setSelected(view);
        if (requestLayout) viewGroup.requestLayout();

        if (!mLayoutManager.isSnapToPosition()) return 0;

        final int size = mLayoutManager.getSizeInsidePadding(viewGroup);
        final int distance = mLayoutManager.getSnapToPixelDistanceForView(size, view);
        return mLayoutManager.axisDelta(distance);
    }

    public int snapTo(final ViewGroup viewGroup) {
        if (mLayoutManager == null) return 0;

        if (!mLayoutManager.isSnapToPosition()) return 0;

        return mLayoutManager.axisDelta(mLayoutManager.snapTo(viewGroup));
    }

    int projectedScrollItem(final ViewGroup viewGroup, final int displacement) {
        return mLayoutManager == null
                ? LayoutManager.INVALID_POSITION
                : mLayoutManager.projectedScrollItem(
                        viewGroup, mLayoutManager.axisDelta(displacement));
    }

    boolean snapsToItem() {
        return mLayoutManager != null && mLayoutManager.hasFlingSnapPosition();
    }

    boolean hasPatternFlingTarget() {
        return mLayoutManager != null
                && mLayoutManager.getClass() == GridPatternLayoutManager.class
                && mLayoutManager.usesViewportTiles()
                && mLayoutManager.hasFlingSnapPosition();
    }

    public int getFlingSnapAdjustment(final ViewGroup viewGroup, final int displacement) {
        if (mLayoutManager == null) return 0;

        return mLayoutManager.axisDelta(
                mLayoutManager.getFlingSnapAdjustment(
                        viewGroup, mLayoutManager.axisDelta(displacement)));
    }

    public boolean hasAScrollTarget() {
        if (mLayoutManager == null) return false;

        return mLayoutManager.hasAScrollTarget();
    }

    public int clampToAdapter(final int position) {
        if (mLayoutManager == null) return position;

        return mLayoutManager.clampToAdapter(position);
    }

    public boolean isPositionDrawn(final int position) {
        if (mLayoutManager == null) return false;

        return mLayoutManager.isPositionDrawn(position);
    }

    public int getScrollToPositionDistance(final ViewGroup viewGroup, final int position) {
        if (mLayoutManager == null) return 0;

        return mLayoutManager.axisDelta(
                mLayoutManager.getScrollToPositionDistance(viewGroup, position));
    }

    public int getSeekDistance(final ViewGroup viewGroup, final int position) {
        if (mLayoutManager == null) return 0;

        return mLayoutManager.axisDelta(mLayoutManager.getSeekDistance(viewGroup, position));
    }

    public int getSeekStepLimit(final ViewGroup viewGroup, final int position) {
        if (mLayoutManager == null) return 0;

        return mLayoutManager.axisDelta(mLayoutManager.getSeekStepLimit(viewGroup, position));
    }

    public int getSeekRunway(final ViewGroup viewGroup) {
        if (mLayoutManager == null) return 0;

        return mLayoutManager.getSeekRunway(viewGroup);
    }

    public int getFrameDisplacement() {
        if (mLayoutManager == null) return 0;

        return mLayoutManager.getFrameDisplacement();
    }

    protected final int getViewPagerScrollDistance(
            final float velocityX, final float velocityY, final Animation animation) {
        if (mLayoutManager != null) mLayoutManager.preparePageFling(animation);
        return getViewPagerScrollDistance(velocityX, velocityY);
    }

    public int getViewPagerScrollDistance(final float velocityX, final float velocityY) {
        if (mLayoutManager == null) return 0;
        final Move move =
                getMove(
                        mLayoutManager.axisDelta(1)
                                * (mLayoutManager.isVerticalScroll() ? velocityY : velocityX));
        final int viewPagerScrollDistance = mLayoutManager.getViewPagerScrollDistance(move);
        return mLayoutManager.axisDelta(viewPagerScrollDistance);
    }

    private Move getMove(float velocityX) {
        if (velocityX < 0) return Move.forward;
        else if (velocityX > 0) return Move.back;

        return Move.none;
    }

    public void setAnimationStoppedListener(
            final AnimationStoppedListener animationStoppedListener) {
        mLayoutManager.setAnimationStoppedListener(animationStoppedListener);
    }

    public float getScrollDisplacement(final float distanceX, final float distanceY) {
        if (mLayoutManager == null) return 0;

        if (mLayoutManager.isVerticalScroll()) return -distanceY;
        return -distanceX;
    }
}
