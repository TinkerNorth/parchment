// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.ViewConfiguration;
import java.util.Objects;
import mobi.parchment.engine.ScrollPhysicsEngine;

/** Drives snap, seek, landing, and fling interpolation curves along one scroll axis. */
public class ScrollAnimator {
    /** Lower bound applied to finite positive fling friction coefficients. */
    public static final float MIN_FLING_FRICTION = 0.001f;

    /** Upper bound applied to finite positive fling friction coefficients. */
    public static final float MAX_FLING_FRICTION = 1.0f;

    /** Minimum allowed maximum snap-settling duration in milliseconds. */
    public static final int MIN_SETTLE_DURATION_MS = 50;

    /** Maximum allowed maximum snap-settling duration in milliseconds. */
    public static final int MAX_SETTLE_DURATION_MS = 1000;

    /** Default maximum snap-settling duration in milliseconds. */
    public static final int DEFAULT_MAX_SNAP_DURATION_MS = 500;

    private static final float SNAP_MILLISECONDS_PER_INCH = 100f;
    private static final float SCROLL_TO_POSITION_MILLISECONDS_PER_INCH = 25f;
    // RecyclerView's LinearSmoothScroller stretches a snap's time by this ratio so a
    // DecelerateInterpolator starts at the linear scrolling speed instead of faster.
    private static final float DECELERATION_TIME_RATIO = 0.3356f;
    // A DecelerateInterpolator's curve, 1 - (1 - t)^2, starts twice as steep as a straight line
    // through the same distance, so a landing that is to begin at the seek's speed takes twice
    // the seek's time.
    private static final float LANDING_TIME_RATIO = 0.5f;
    private static final int MAX_SNAP_DURATION_MILLISECONDS = DEFAULT_MAX_SNAP_DURATION_MS;
    private static final long NANOS_PER_MILLI = 1_000_000L;
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;
    private static final long CLOCK_SYNC_TOLERANCE_NANOS = 50_000_000L;
    private static final float DEFAULT_DENSITY_DPI = 160f;
    private static final FrameClock DEFAULT_CLOCK = new DefaultFrameClock();

    interface FrameClock {
        long nowNanos();
    }

    private static final class DefaultFrameClock implements FrameClock {
        DefaultFrameClock() {}

        @Override
        public long nowNanos() {
            return defaultNowNanos();
        }
    }

    private final boolean mIsVertical;
    private final ScrollPhysicsEngine mPhysics = new ScrollPhysicsEngine();
    private final FrameClock mClock;
    private final float mDensityDpi;
    private final float mSnapMillisecondsPerPixel;
    private final float mScrollToPositionMillisecondsPerPixel;
    private float mFlingFriction = clampFlingFriction(ViewConfiguration.getScrollFriction());
    private int mMaxSnapDurationMillis = MAX_SNAP_DURATION_MILLISECONDS;
    private double mLastFlingVelocity;

    /**
     * Creates a scroll animator scaled to the display density of {@code context}.
     *
     * @param context view context supplying display metrics
     * @param isVertical {@code true} for vertical scrolling, {@code false} for horizontal
     */
    public ScrollAnimator(final Context context, final boolean isVertical) {
        this(context, isVertical, DEFAULT_CLOCK);
    }

    ScrollAnimator(final Context context, final boolean isVertical, final FrameClock clock) {
        mIsVertical = isVertical;
        mClock = Objects.requireNonNull(clock, "clock");
        final DisplayMetrics displayMetrics = context.getResources().getDisplayMetrics();
        final float densityDpi =
                displayMetrics.densityDpi > 0
                        ? displayMetrics.densityDpi
                        : displayMetrics.density > 0f
                                ? displayMetrics.density * DEFAULT_DENSITY_DPI
                                : DEFAULT_DENSITY_DPI;
        mDensityDpi = densityDpi;
        mSnapMillisecondsPerPixel = SNAP_MILLISECONDS_PER_INCH / densityDpi;
        mScrollToPositionMillisecondsPerPixel =
                SCROLL_TO_POSITION_MILLISECONDS_PER_INCH / densityDpi;
    }

    static long defaultNowNanos() {
        final long monoNanos = System.nanoTime();
        final long uptimeNanos = SystemClock.uptimeMillis() * NANOS_PER_MILLI;
        if (isClockSynced(monoNanos, uptimeNanos)) {
            return monoNanos;
        }
        final long monoNanos2 = System.nanoTime();
        final long uptimeNanos2 = SystemClock.uptimeMillis() * NANOS_PER_MILLI;
        if (isClockSynced(monoNanos2, uptimeNanos2)) {
            return monoNanos2;
        }
        return uptimeNanos2;
    }

    private static boolean isClockSynced(final long monoNanos, final long uptimeNanos) {
        if (monoNanos < 0L || uptimeNanos < 0L) {
            return false;
        }
        final long delta = monoNanos - uptimeNanos;
        return delta > -CLOCK_SYNC_TOLERANCE_NANOS && delta < CLOCK_SYNC_TOLERANCE_NANOS;
    }

    long nowNanos() {
        return mClock.nowNanos();
    }

    /**
     * Starts a capped decelerating snap animation across {@code scrollDistance} pixels.
     *
     * @param scrollDistance signed distance in pixels
     */
    public void snapTo(final int scrollDistance) {
        final int duration = Math.min(getSnapDuration(scrollDistance), mMaxSnapDurationMillis);
        mPhysics.startDecelerate(scrollDistance, duration * NANOS_PER_MILLI, nowNanos());
    }

    void settleFlingAt(final int target) {
        // The cap for a release snap would turn a long, fast fling into a half-second jump.
        final int snapDuration = getSnapDuration(target);
        if (snapDuration < getDuration()) {
            mPhysics.startDecelerate(target, snapDuration * NANOS_PER_MILLI, mPhysics.startNanos());
        } else {
            setFinalOffset(target);
        }
    }

    void settleFlingWithSpring(final int target) {
        final long startNanos = mPhysics.startNanos();
        if (target == 0) {
            mPhysics.startDecelerate(0.0, 0L, startNanos);
            return;
        }
        final long splineDurationNanos = mPhysics.durationNanos();
        final double velocity = mLastFlingVelocity;
        if ((double) target * velocity > 0.0) {
            final double matchedSeconds = (2.0 * Math.abs((double) target)) / Math.abs(velocity);
            final double matchedNanosDouble = matchedSeconds * NANOS_PER_SECOND;
            final long maxDecelNanos =
                    Math.max(splineDurationNanos, (long) mMaxSnapDurationMillis * NANOS_PER_MILLI);
            if (Double.isFinite(matchedNanosDouble) && matchedNanosDouble <= maxDecelNanos) {
                final long matchedNanos = Math.max(1L, Math.round(matchedNanosDouble));
                mPhysics.startDecelerate(target, matchedNanos, startNanos);
                return;
            }
        }
        final double omega = ScrollPhysicsEngine.chooseSnapOmega(target, velocity, mDensityDpi);
        mPhysics.startCriticalSpring(0.0, target, velocity, omega, startNanos);
    }

    /**
     * Starts a linear seek animation across {@code scrollDistance} pixels.
     *
     * @param scrollDistance signed distance in pixels
     */
    public void seekBy(final int scrollDistance) {
        final int duration = getSeekDuration(scrollDistance);
        mPhysics.startLinear(scrollDistance, duration * NANOS_PER_MILLI, nowNanos());
    }

    /**
     * Starts a decelerating landing animation matched to the linear seek velocity.
     *
     * @param scrollDistance signed landing distance in pixels
     */
    public void landBy(final int scrollDistance) {
        final int duration = getLandingDuration(scrollDistance);
        mPhysics.startDecelerate(scrollDistance, duration * NANOS_PER_MILLI, nowNanos());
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
        final double distance = Math.abs((double) scrollDistance);
        return (float) (distance * mScrollToPositionMillisecondsPerPixel);
    }

    /**
     * Returns the duration of the active scroll animation in milliseconds.
     *
     * @return animation duration in milliseconds
     */
    public int getDuration() {
        return mPhysics.durationMillis();
    }

    /**
     * Returns whether the active scroller has completed its animation.
     *
     * @return {@code true} when finished
     */
    public boolean isFinished() {
        return mPhysics.isFinished();
    }

    /**
     * Forces the active scroller into the finished or unfinished state.
     *
     * @param finished {@code true} to terminate the active animation immediately
     */
    public void forceFinished(final boolean finished) {
        mPhysics.forceFinished(finished);
    }

    /**
     * Advances the active scroller to the current frame timestamp.
     *
     * @return {@code true} if the animation is still running
     */
    public boolean computeScrollOffset() {
        return computeScrollOffset(nowNanos());
    }

    boolean computeScrollOffset(final long frameTimeNanos) {
        return mPhysics.step(frameTimeNanos);
    }

    /**
     * Returns the current interpolated offset along the active scroll axis.
     *
     * @return current offset in pixels
     */
    public int getCurrrentOffset() {
        return mPhysics.currentOffsetInt();
    }

    double getCurrentExactOffset() {
        return mPhysics.currentOffset();
    }

    float getSubpixelResidual() {
        return mPhysics.subpixelResidual();
    }

    float getCurrentSignedVelocity() {
        return (float) mPhysics.currentVelocity();
    }

    float getInstantaneousSignedVelocity() {
        return mPhysics.isFinished() ? 0f : (float) mPhysics.velocityAtNanos(nowNanos());
    }

    double predictOffsetAtNanos(final long timeNanos) {
        return mPhysics.isFinished()
                ? mPhysics.currentOffset()
                : mPhysics.positionAtNanos(timeNanos);
    }

    double predictVelocityAtNanos(final long timeNanos) {
        return mPhysics.isFinished() ? 0.0 : mPhysics.velocityAtNanos(timeNanos);
    }

    long remainingDurationNanos(final long nowNanos) {
        if (mPhysics.isFinished()) {
            return 0L;
        }
        final long durationNanos = mPhysics.durationNanos();
        if (durationNanos <= 0L) {
            return 0L;
        }
        final long startNanos = mPhysics.startNanos();
        if (nowNanos < startNanos) {
            final long leadNanos = startNanos - nowNanos;
            if (leadNanos < 0L) {
                return Long.MAX_VALUE;
            }
            return safeAddNanos(leadNanos, durationNanos);
        }
        if (nowNanos == startNanos) {
            return durationNanos;
        }
        final long elapsedNanos = nowNanos - startNanos;
        if (elapsedNanos < 0L || elapsedNanos >= durationNanos) {
            return 0L;
        }
        return durationNanos - elapsedNanos;
    }

    private static long safeAddNanos(final long a, final long b) {
        if (b >= 0L && a > Long.MAX_VALUE - b) {
            return Long.MAX_VALUE;
        }
        return a + b;
    }

    double predictRemainingTotalOffset() {
        if (mPhysics.isFinished()) {
            return 0.0;
        }
        return mPhysics.targetOffset() - mPhysics.currentOffset();
    }

    /**
     * Returns the target final offset along the active scroll axis.
     *
     * @return final offset in pixels
     */
    public int getFinalOffset() {
        return mPhysics.targetOffsetInt();
    }

    /**
     * Returns the unsigned pixel distance remaining until the final offset.
     *
     * @return nonnegative remaining distance in pixels
     */
    public int getRemainingDistance() {
        final long remaining = Math.abs((long) getFinalOffset() - (long) getCurrrentOffset());
        return (int) Math.min((long) Integer.MAX_VALUE, remaining);
    }

    /**
     * Adjusts the final target offset of the active scroller.
     *
     * @param finalOffset new final offset in pixels
     */
    public void setFinalOffset(final int finalOffset) {
        mPhysics.setFinalOffset(finalOffset);
    }

    private static float clampFlingFriction(final float friction) {
        return Math.max(MIN_FLING_FRICTION, Math.min(MAX_FLING_FRICTION, friction));
    }

    void setFlingFriction(final float friction) {
        if (!(friction > 0f) || Float.isInfinite(friction)) {
            throw new IllegalArgumentException("Fling friction must be positive and finite");
        }
        mFlingFriction = clampFlingFriction(friction);
    }

    float getFlingFriction() {
        return mFlingFriction;
    }

    void setMaxSnapDurationMillis(final int durationMillis) {
        if (durationMillis < MIN_SETTLE_DURATION_MS || durationMillis > MAX_SETTLE_DURATION_MS) {
            throw new IllegalArgumentException(
                    "Max snap duration must be within ["
                            + MIN_SETTLE_DURATION_MS
                            + ", "
                            + MAX_SETTLE_DURATION_MS
                            + "]: "
                            + durationMillis);
        }
        mMaxSnapDurationMillis = durationMillis;
    }

    int getMaxSnapDurationMillis() {
        return mMaxSnapDurationMillis;
    }

    float getLastFlingVelocity() {
        return (float) mLastFlingVelocity;
    }

    double completedSplineTarget() {
        return mPhysics.isFinished() && mPhysics.mode() == ScrollPhysicsEngine.MODE_SPLINE_FLING
                ? mPhysics.targetOffset()
                : 0.0;
    }

    double initialSplineVelocity() {
        return mPhysics.velocityAtNanos(mPhysics.startNanos());
    }

    int currentSpeed() {
        return Math.round(Math.abs(getCurrentSignedVelocity()));
    }

    /**
     * Starts an unbounded decelerating fling along the active scroll axis.
     *
     * @param velocityX horizontal velocity in pixels per second
     * @param velocityY vertical velocity in pixels per second
     */
    public void flingBy(final float velocityX, final float velocityY) {
        flingBy(velocityX, velocityY, mIsVertical);
    }

    void flingBy(final float velocityX, final float velocityY, final boolean vertical) {
        final double velocity = vertical ? velocityY : velocityX;
        mLastFlingVelocity = Double.isFinite(velocity) ? velocity : 0.0;
        mPhysics.startFling(velocity, mFlingFriction, mDensityDpi, nowNanos());
    }
}
