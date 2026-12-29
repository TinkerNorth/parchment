// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Pure-JVM, zero-allocation edge auto-scroll math and sub-pixel step accumulator shared by drag
 * reorder and lasso range-select controllers.
 */
final class EdgeAutoScrollMath {
    static final long MAX_FRAME_DELTA_NANOS = 32_000_000L;
    static final long DEFAULT_FRAME_DELTA_NANOS = 16_666_667L;
    static final float MIN_AUTO_SCROLL_SPEED_PX_PER_SEC = 480f;
    static final float AUTO_SCROLL_SPEED_DP_PER_SEC = 960f;
    static final int STEP_STOPPED = Integer.MIN_VALUE;

    private int mDirection;
    private float mProximity;
    private float mRemainder;
    private long mLastFrameNanos;

    static float computeMaxSpeedPxPerSec(final float rawDensity) {
        final float density = rawDensity > 0f && Float.isFinite(rawDensity) ? rawDensity : 1f;
        return Math.max(MIN_AUTO_SCROLL_SPEED_PX_PER_SEC, AUTO_SCROLL_SPEED_DP_PER_SEC * density);
    }

    static int computeEdgeZonePx(final int touchSlop, final int axisLength) {
        if (touchSlop <= 0 || axisLength <= 0) {
            return 0;
        }
        return Math.min(2 * touchSlop, axisLength / 4);
    }

    static float computeProximity(final float coordinate, final int length, final int zone) {
        if (!Float.isFinite(coordinate) || length <= 0 || zone <= 0) {
            return 0f;
        }
        final float distFromEdge;
        if (coordinate < zone) {
            distFromEdge = Math.max(0f, coordinate);
        } else if (coordinate > length - zone) {
            distFromEdge = Math.max(0f, length - coordinate);
        } else {
            return 0f;
        }
        final float raw = (zone - distFromEdge) / (float) zone;
        return Math.max(0f, Math.min(1f, raw));
    }

    static int computeDirection(final float coordinate, final int length, final int zone) {
        final float proximity = computeProximity(coordinate, length, zone);
        if (proximity <= 0f) {
            return 0;
        }
        if (coordinate < zone) {
            return 1;
        }
        if (coordinate > length - zone) {
            return -1;
        }
        return 0;
    }

    static float computeSpeedPxPerSec(final float proximity, final float maxSpeedPxPerSec) {
        if (!Float.isFinite(proximity)
                || !Float.isFinite(maxSpeedPxPerSec)
                || maxSpeedPxPerSec <= 0f) {
            return 0f;
        }
        final float clamped = Math.max(0f, Math.min(1f, proximity));
        return maxSpeedPxPerSec * clamped * clamped;
    }

    static long computeClampedFrameDeltaNanos(final long lastNanos, final long nowNanos) {
        if (lastNanos == 0L) {
            return DEFAULT_FRAME_DELTA_NANOS;
        }
        final long delta = nowNanos - lastNanos;
        if (delta <= 0L) {
            return 0L;
        }
        return Math.min(delta, MAX_FRAME_DELTA_NANOS);
    }

    /**
     * Updates the tracked edge zone from the pointer coordinate along the scroll axis.
     *
     * @return {@code true} when inside an active edge auto-scroll zone
     */
    boolean updatePointer(final float coordinate, final int axisLength, final int touchSlop) {
        final int zone = computeEdgeZonePx(touchSlop, axisLength);
        final float proximity = computeProximity(coordinate, axisLength, zone);
        final int direction;
        if (proximity > 0f && coordinate < zone) {
            direction = 1;
        } else if (proximity > 0f && coordinate > axisLength - zone) {
            direction = -1;
        } else {
            direction = 0;
        }
        if (direction == 0) {
            reset();
            return false;
        }
        if (direction != mDirection) {
            mRemainder = 0f;
            mLastFrameNanos = 0L;
        }
        mDirection = direction;
        mProximity = proximity;
        return true;
    }

    /**
     * Advances the accumulator by one frame timestamp.
     *
     * @return signed integer pixels to scroll, {@code 0} when sub-pixel remainder accumulated but
     *     stays active, or {@link #STEP_STOPPED} when auto-scroll should stop
     */
    int step(
            final long nowNanos, final float maxSpeedPxPerSec, final boolean canScrollInDirection) {
        if (mDirection == 0 || mProximity <= 0f || !canScrollInDirection) {
            mLastFrameNanos = 0L;
            mRemainder = 0f;
            return STEP_STOPPED;
        }
        final long dtNanos = computeClampedFrameDeltaNanos(mLastFrameNanos, nowNanos);
        mLastFrameNanos = nowNanos;
        final float speedPxPerSec = computeSpeedPxPerSec(mProximity, maxSpeedPxPerSec);
        mRemainder += mDirection * speedPxPerSec * (dtNanos * 1e-9f);
        final int step = (int) mRemainder;
        mRemainder -= step;
        return step;
    }

    void reset() {
        mDirection = 0;
        mProximity = 0f;
        mRemainder = 0f;
        mLastFrameNanos = 0L;
    }

    int direction() {
        return mDirection;
    }

    float proximity() {
        return mProximity;
    }

    boolean isActive() {
        return mDirection != 0 && mProximity > 0f;
    }
}
