// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.util.DisplayMetrics;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.Scroller;

/** Drives snap, seek, landing, and fling interpolation curves along one scroll axis. */
public class ScrollAnimator {
    private static final float SNAP_MILLISECONDS_PER_INCH = 100f;
    private static final float SCROLL_TO_POSITION_MILLISECONDS_PER_INCH = 25f;
    // RecyclerView's LinearSmoothScroller stretches a snap's time by this ratio so a
    // DecelerateInterpolator starts at the linear scrolling speed instead of faster.
    private static final float DECELERATION_TIME_RATIO = 0.3356f;
    // A DecelerateInterpolator's curve, 1 - (1 - t)^2, starts twice as steep as a straight line
    // through the same distance, so a landing that is to begin at the seek's speed takes twice
    // the seek's time.
    private static final float LANDING_TIME_RATIO = 0.5f;
    private static final int MAX_SNAP_DURATION_MILLISECONDS = 500;

    private final boolean mIsVertical;
    private final Scroller mDeceleratingScroller;
    private final Scroller mLinearScroller;
    private final float mSnapMillisecondsPerPixel;
    private final float mScrollToPositionMillisecondsPerPixel;
    // The scroller the last animation was started on; every accessor reads it, so a seek and a
    // snap never have to agree on one curve.
    private Scroller mActiveScroller;

    /**
     * Creates a scroll animator scaled to the display density of {@code context}.
     *
     * @param context view context supplying display metrics
     * @param isVertical {@code true} for vertical scrolling, {@code false} for horizontal
     */
    public ScrollAnimator(final Context context, final boolean isVertical) {
        mIsVertical = isVertical;
        mDeceleratingScroller = new Scroller(context, new DecelerateInterpolator());
        mLinearScroller = new Scroller(context, new LinearInterpolator());
        mActiveScroller = mDeceleratingScroller;
        final DisplayMetrics displayMetrics = context.getResources().getDisplayMetrics();
        mSnapMillisecondsPerPixel = SNAP_MILLISECONDS_PER_INCH / displayMetrics.densityDpi;
        mScrollToPositionMillisecondsPerPixel =
                SCROLL_TO_POSITION_MILLISECONDS_PER_INCH / displayMetrics.densityDpi;
    }

    /**
     * Starts a capped decelerating snap animation across {@code scrollDistance} pixels.
     *
     * @param scrollDistance signed distance in pixels
     */
    public void snapTo(final int scrollDistance) {
        final int duration =
                Math.min(getSnapDuration(scrollDistance), MAX_SNAP_DURATION_MILLISECONDS);
        mActiveScroller = mDeceleratingScroller;
        startScroll(scrollDistance, duration);
    }

    void settleFlingAt(final int target) {
        // The cap for a release snap would turn a long, fast fling into a half-second jump.
        final int snapDuration = getSnapDuration(target);
        if (snapDuration < getDuration()) {
            startScroll(target, snapDuration);
        } else {
            setFinalOffset(target);
        }
    }

    /**
     * Starts a linear seek animation across {@code scrollDistance} pixels.
     *
     * @param scrollDistance signed distance in pixels
     */
    public void seekBy(final int scrollDistance) {
        final int duration = getSeekDuration(scrollDistance);
        mActiveScroller = mLinearScroller;
        startScroll(scrollDistance, duration);
    }

    /**
     * Starts a decelerating landing animation matched to the linear seek velocity.
     *
     * @param scrollDistance signed landing distance in pixels
     */
    public void landBy(final int scrollDistance) {
        final int duration = getLandingDuration(scrollDistance);
        mActiveScroller = mDeceleratingScroller;
        startScroll(scrollDistance, duration);
    }

    private void startScroll(final int scrollDistance, final int duration) {
        if (mIsVertical) mActiveScroller.startScroll(0, 0, 0, scrollDistance, duration);
        else mActiveScroller.startScroll(0, 0, scrollDistance, 0, duration);
    }

    private int getSnapDuration(final int scrollDistance) {
        final float scrollTime = Math.abs((float) scrollDistance) * mSnapMillisecondsPerPixel;
        return (int) Math.ceil(scrollTime / DECELERATION_TIME_RATIO);
    }

    private int getSeekDuration(final int scrollDistance) {
        final float scrollTime = getScrollToPositionTime(scrollDistance);
        return (int) Math.ceil(scrollTime);
    }

    private int getLandingDuration(final int scrollDistance) {
        final float scrollTime = getScrollToPositionTime(scrollDistance);
        return (int) Math.ceil(scrollTime / LANDING_TIME_RATIO);
    }

    private float getScrollToPositionTime(final int scrollDistance) {
        final int distance = Math.abs(scrollDistance);
        return distance * mScrollToPositionMillisecondsPerPixel;
    }

    /**
     * Returns the duration of the active scroll animation in milliseconds.
     *
     * @return animation duration in milliseconds
     */
    public int getDuration() {
        return mActiveScroller.getDuration();
    }

    /**
     * Returns whether the active scroller has completed its animation.
     *
     * @return {@code true} when finished
     */
    public boolean isFinished() {
        return mActiveScroller.isFinished();
    }

    /**
     * Forces the active scroller into the finished or unfinished state.
     *
     * @param finished {@code true} to terminate the active animation immediately
     */
    public void forceFinished(final boolean finished) {
        mActiveScroller.forceFinished(finished);
    }

    /**
     * Advances the active scroller to the current frame timestamp.
     *
     * @return {@code true} if the animation is still running
     */
    public boolean computeScrollOffset() {
        return mActiveScroller.computeScrollOffset();
    }

    /**
     * Returns the current interpolated offset along the active scroll axis.
     *
     * @return current offset in pixels
     */
    public int getCurrrentOffset() {
        if (mIsVertical) return mActiveScroller.getCurrY();
        else return mActiveScroller.getCurrX();
    }

    /**
     * Returns the target final offset along the active scroll axis.
     *
     * @return final offset in pixels
     */
    public int getFinalOffset() {
        if (mIsVertical) return mActiveScroller.getFinalY();
        else return mActiveScroller.getFinalX();
    }

    /**
     * Returns the unsigned pixel distance remaining until the final offset.
     *
     * @return nonnegative remaining distance in pixels
     */
    public int getRemainingDistance() {
        final int finalOffset = getFinalOffset();
        final int currentOffset = getCurrrentOffset();
        final int remaining = finalOffset - currentOffset;
        return Math.abs(remaining);
    }

    /**
     * Adjusts the final target offset of the active scroller.
     *
     * @param finalOffset new final offset in pixels
     */
    public void setFinalOffset(final int finalOffset) {
        if (mIsVertical) mActiveScroller.setFinalY(finalOffset);
        else mActiveScroller.setFinalX(finalOffset);
    }

    void setFlingFriction(final float friction) {
        if (!(friction > 0) || Float.isInfinite(friction))
            throw new IllegalArgumentException("Fling friction must be positive and finite");
        mDeceleratingScroller.setFriction(friction);
    }

    int currentSpeed() {
        return Math.round(mActiveScroller.getCurrVelocity());
    }

    /**
     * Starts an unbounded decelerating fling along the active scroll axis.
     *
     * @param velocityX horizontal velocity in pixels per second
     * @param velocityY vertical velocity in pixels per second
     */
    public void flingBy(final float velocityX, final float velocityY) {
        mActiveScroller = mDeceleratingScroller;
        if (mIsVertical)
            mActiveScroller.fling(
                    0, 0, 0, (int) velocityY, 0, 0, Integer.MIN_VALUE, Integer.MAX_VALUE);
        else
            mActiveScroller.fling(
                    0, 0, (int) velocityX, 0, Integer.MIN_VALUE, Integer.MAX_VALUE, 0, 0);
    }
}
