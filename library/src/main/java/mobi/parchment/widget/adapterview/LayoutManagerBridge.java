// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;

/** Translates animator queries and gesture distances into layout-manager axis coordinates. */
public class LayoutManagerBridge {

    private final LayoutManager<?> mLayoutManager;

    /**
     * Wraps a layout manager for access by {@link AdapterAnimator}.
     *
     * @param layoutManager underlying layout manager
     */
    public LayoutManagerBridge(final LayoutManager<?> layoutManager) {
        mLayoutManager = layoutManager;
    }

    /**
     * Handles a single tap on {@code view}, updating selection and returning any snap translation.
     *
     * @param viewGroup host collection view
     * @param view tapped child view
     * @return signed snap translation in physical axis pixels
     */
    public int onSingleTapUp(final ViewGroup viewGroup, final View view) {
        if (mLayoutManager == null) return 0;

        final boolean requestLayout = mLayoutManager.setSelected(view);
        if (requestLayout) viewGroup.requestLayout();

        if (!mLayoutManager.mSnap.shouldSnapOnTap()) return 0;

        final int size = mLayoutManager.getSizeInsidePadding(viewGroup);
        final int distance = mLayoutManager.mSnap.getTapSnapDistanceForView(size, view);
        return mLayoutManager.axisDelta(distance);
    }

    /**
     * Computes the signed translation to snap the closest cell to the resting alignment.
     *
     * @param viewGroup host collection view
     * @return signed snap translation in physical axis pixels
     */
    public int snapTo(final ViewGroup viewGroup) {
        if (mLayoutManager == null) return 0;

        if (!mLayoutManager.isSnapToPosition()) return 0;

        return mLayoutManager.axisDelta(mLayoutManager.snapTo(viewGroup));
    }

    int projectedScrollItem(final ViewGroup viewGroup, final int displacement) {
        return mLayoutManager == null
                ? LayoutManager.INVALID_POSITION
                : mLayoutManager.mSnap.projectedScrollItem(
                        viewGroup, mLayoutManager.axisDelta(displacement));
    }

    boolean snapsToItem() {
        return mLayoutManager != null && mLayoutManager.mSnap.hasFlingSnapPosition();
    }

    boolean settlesFlingWithSpring() {
        return mLayoutManager != null && mLayoutManager.mSnap.hasReadingLineFlingSnap();
    }

    boolean hasPatternFlingTarget() {
        return mLayoutManager != null
                && mLayoutManager.usesDecelerateFlingSettle()
                && mLayoutManager.usesViewportTiles()
                && mLayoutManager.mSnap.hasFlingSnapPosition();
    }

    void onFlingStarted(final float launchVelocityPxPerSec) {
        if (mLayoutManager != null && mLayoutManager.mHostPort != null) {
            mLayoutManager.mHostPort.onFlingStarted(launchVelocityPxPerSec);
        }
    }

    Object adapterToken() {
        return mLayoutManager == null ? null : mLayoutManager.resolveHostAdapter();
    }

    int adapterCount() {
        return mLayoutManager == null ? 0 : mLayoutManager.getAdapterCount();
    }

    int bindingGeneration() {
        return mLayoutManager == null ? 0 : mLayoutManager.bindingGeneration();
    }

    int findStableId(final long id, final int previous) {
        if (mLayoutManager == null) return LayoutManager.INVALID_POSITION;
        return mLayoutManager.getAdapterViewManager().findStableIdPrimitive(id, previous);
    }

    void beginStableSeek(final SnapAlignment alignment) {
        if (mLayoutManager == null) return;
        mLayoutManager.mRequests.cancelReveal();
        mLayoutManager.mRequests.clearPendingJump();
        mLayoutManager.mSnap.setSeekLine(alignment);
    }

    void clearStableSeekLine() {
        if (mLayoutManager != null) mLayoutManager.mSnap.setSeekLine(null);
    }

    void finishStableSeek(final int position) {
        if (mLayoutManager == null) return;
        mLayoutManager.mSnap.setSeekLine(null);
        mLayoutManager.mRequests.selectStableSeekTarget(position);
    }

    /**
     * Computes the snap correction added to a projected fling displacement.
     *
     * @param viewGroup host collection view
     * @param displacement proposed physical fling displacement in pixels
     * @return signed snap adjustment in physical axis pixels
     */
    public int getFlingSnapAdjustment(final ViewGroup viewGroup, final int displacement) {
        if (mLayoutManager == null) return 0;

        return mLayoutManager.axisDelta(
                mLayoutManager.getFlingSnapAdjustment(
                        viewGroup, mLayoutManager.axisDelta(displacement)));
    }

    boolean hasFocalSnap() {
        return mLayoutManager != null && mLayoutManager.hasFocalSnap();
    }

    int getFocalSnapDistance() {
        if (mLayoutManager == null) return 0;
        return mLayoutManager.axisDelta(mLayoutManager.getFocalSnapDistance());
    }

    int getFocalFlingSnapAdjustment(final int displacement, final float velocityPxPerSec) {
        if (mLayoutManager == null) return 0;
        final float logicalVelocity = mLayoutManager.axisDelta(1) * velocityPxPerSec;
        return mLayoutManager.axisDelta(
                mLayoutManager.getFocalFlingSnapAdjustment(
                        mLayoutManager.axisDelta(displacement), logicalVelocity));
    }

    int projectedFocalScrollItem(final int displacement) {
        if (mLayoutManager == null) return LayoutManager.INVALID_POSITION;
        return mLayoutManager.projectedFocalScrollItem(mLayoutManager.axisDelta(displacement));
    }

    int getMagneticSnapAdjustment(
            final ViewGroup viewGroup, final int displacement, final float velocityPxPerSec) {
        if (mLayoutManager == null) return 0;
        final float logicalVelocity = mLayoutManager.axisDelta(1) * velocityPxPerSec;
        return mLayoutManager.axisDelta(
                mLayoutManager.getMagneticSnapAdjustment(
                        viewGroup, mLayoutManager.axisDelta(displacement), logicalVelocity));
    }

    /**
     * Returns whether the layout manager currently has drawn items to scroll toward.
     *
     * @return {@code true} when a scroll target exists
     */
    public boolean hasAScrollTarget() {
        if (mLayoutManager == null) return false;

        return mLayoutManager.hasAScrollTarget();
    }

    /**
     * Clamps an adapter position to the valid adapter range.
     *
     * @param position requested adapter position
     * @return valid clamped adapter position
     */
    public int clampToAdapter(final int position) {
        if (mLayoutManager == null) return position;

        return mLayoutManager.clampToAdapter(position);
    }

    /**
     * Returns whether an adapter position is currently bound and drawn.
     *
     * @param position adapter position
     * @return {@code true} if currently drawn
     */
    public boolean isPositionDrawn(final int position) {
        if (mLayoutManager == null) return false;

        return mLayoutManager.isPositionDrawn(position);
    }

    /**
     * Computes the signed scroll distance to reach an already-drawn adapter position.
     *
     * @param viewGroup host collection view
     * @param position target adapter position
     * @return signed distance in physical axis pixels
     */
    public int getScrollToPositionDistance(final ViewGroup viewGroup, final int position) {
        if (mLayoutManager == null) return 0;

        return mLayoutManager.axisDelta(
                mLayoutManager.getScrollToPositionDistance(viewGroup, position));
    }

    /**
     * Estimates the signed scroll distance to seek toward an off-screen adapter position.
     *
     * @param viewGroup host collection view
     * @param position target adapter position
     * @return signed seek distance in physical axis pixels
     */
    public int getSeekDistance(final ViewGroup viewGroup, final int position) {
        if (mLayoutManager == null) return 0;

        return mLayoutManager.axisDelta(mLayoutManager.getSeekDistance(viewGroup, position));
    }

    /**
     * Returns the signed single-frame distance ceiling for seeking toward {@code position}.
     *
     * @param viewGroup host collection view
     * @param position target adapter position
     * @return signed step limit in physical axis pixels
     */
    public int getSeekStepLimit(final ViewGroup viewGroup, final int position) {
        if (mLayoutManager == null) return 0;

        return mLayoutManager.axisDelta(mLayoutManager.getSeekStepLimit(viewGroup, position));
    }

    /**
     * Returns the viewport-sized seek runway used to stage multi-frame jumps.
     *
     * @param viewGroup host collection view
     * @return seek runway distance in pixels
     */
    public int getSeekRunway(final ViewGroup viewGroup) {
        if (mLayoutManager == null) return 0;

        return mLayoutManager.getSeekRunway(viewGroup);
    }

    /**
     * Returns the actual pixel displacement applied during the most recent layout frame.
     *
     * @return signed frame displacement in pixels
     */
    public int getFrameDisplacement() {
        if (mLayoutManager == null) return 0;

        return mLayoutManager.getFrameDisplacement();
    }

    /**
     * Prepares pager fling state on {@code animation} and computes the page scroll distance.
     *
     * @param velocityX horizontal fling velocity in pixels per second
     * @param velocityY vertical fling velocity in pixels per second
     * @param animation animation sequence receiving pager metadata
     * @return signed page translation in physical axis pixels
     */
    protected final int getViewPagerScrollDistance(
            final float velocityX, final float velocityY, final Animation animation) {
        if (mLayoutManager != null) mLayoutManager.preparePageFling(animation);
        return getViewPagerScrollDistance(velocityX, velocityY);
    }

    /**
     * Computes the signed pager scroll distance for a fling velocity.
     *
     * @param velocityX horizontal fling velocity in pixels per second
     * @param velocityY vertical fling velocity in pixels per second
     * @return signed page translation in physical axis pixels
     */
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

    /**
     * Registers the listener notified when layout stops an animation.
     *
     * @param animationStoppedListener callback notified when animation stops
     */
    public void setAnimationStoppedListener(
            final AnimationStoppedListener animationStoppedListener) {
        mLayoutManager.setAnimationStoppedListener(animationStoppedListener);
    }

    /**
     * Projects a two-dimensional gesture delta onto the active scroll axis.
     *
     * @param distanceX horizontal gesture delta from {@code onScroll}
     * @param distanceY vertical gesture delta from {@code onScroll}
     * @return signed displacement along the active scroll axis
     */
    public float getScrollDisplacement(final float distanceX, final float distanceY) {
        if (mLayoutManager == null) return 0;

        if (mLayoutManager.isVerticalScroll()) return -distanceY;
        return -distanceX;
    }

    boolean isVerticalScroll(final boolean fallback) {
        return mLayoutManager != null ? mLayoutManager.isVerticalScroll() : fallback;
    }
}
