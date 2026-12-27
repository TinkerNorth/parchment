// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Immutable opt-in magnetic capture policy for scroll and fling settling.
 *
 * <p>When installed on an {@link AbstractAdapterView}, a projected landing within {@code
 * captureRadiusPx} (inclusive) of the nearest snap candidate and at or below {@code
 * escapeVelocityPxPerSec} (inclusive) captures that candidate and settles through the view's normal
 * settle engine. Projected landings outside the capture radius, flings launching faster than the
 * escape velocity, and candidates that would reverse the fling past its launch origin leave free
 * scrolling untouched.
 */
public final class MagneticSnapPolicy {
    private final int mCaptureRadiusPx;
    private final float mEscapeVelocityPxPerSec;

    /**
     * Creates a magnetic capture policy with a positive capture radius and nonnegative escape
     * velocity threshold.
     *
     * @param captureRadiusPx positive inclusive capture band in pixels around the projected landing
     * @param escapeVelocityPxPerSec nonnegative finite inclusive speed ceiling in pixels per second
     *     above which flings escape magnetic capture
     * @throws IllegalArgumentException if {@code captureRadiusPx <= 0} or {@code
     *     escapeVelocityPxPerSec} is negative, NaN, or infinite
     */
    public MagneticSnapPolicy(final int captureRadiusPx, final float escapeVelocityPxPerSec) {
        if (captureRadiusPx <= 0) {
            throw new IllegalArgumentException(
                    "Capture radius must be positive: " + captureRadiusPx);
        }
        if (!Float.isFinite(escapeVelocityPxPerSec) || escapeVelocityPxPerSec < 0f) {
            throw new IllegalArgumentException(
                    "Escape velocity must be finite and nonnegative: " + escapeVelocityPxPerSec);
        }
        mCaptureRadiusPx = captureRadiusPx;
        mEscapeVelocityPxPerSec = escapeVelocityPxPerSec == 0f ? 0f : escapeVelocityPxPerSec;
    }

    /**
     * Returns the inclusive capture radius in pixels around a projected landing.
     *
     * @return positive capture radius in pixels
     */
    public int getCaptureRadiusPx() {
        return mCaptureRadiusPx;
    }

    /**
     * Returns the inclusive launch-velocity threshold in pixels per second above which flings
     * escape magnetic capture.
     *
     * @return nonnegative finite escape velocity in pixels per second
     */
    public float getEscapeVelocityPxPerSec() {
        return mEscapeVelocityPxPerSec;
    }

    /**
     * Returns whether a candidate at signed {@code distancePx} from the projected landing should be
     * captured at {@code velocityPxPerSec}.
     *
     * @param distancePx signed distance in pixels from projected landing to candidate target
     * @param velocityPxPerSec signed launch velocity in pixels per second ({@code 0f} at rest)
     * @return {@code true} when inside or on both capture boundaries
     */
    public boolean shouldCapture(final int distancePx, final float velocityPxPerSec) {
        if (!Float.isFinite(velocityPxPerSec)) {
            return false;
        }
        if (Math.abs(velocityPxPerSec) > mEscapeVelocityPxPerSec) {
            return false;
        }
        return Math.abs((long) distancePx) <= (long) mCaptureRadiusPx;
    }

    /**
     * Evaluates whether {@code candidateTarget} should replace {@code projectedOffset} for a fling
     * or release with signed {@code launchVelocityPxPerSec}.
     *
     * <p>Candidates outside the capture radius, launches exceeding the escape velocity, or
     * candidates whose sign opposes a non-zero launch velocity return {@code projectedOffset} so
     * free scrolling continues without reversing direction.
     *
     * @param projectedOffset projected resting displacement in pixels before magnetic capture
     * @param candidateTarget candidate snap displacement in pixels
     * @param launchVelocityPxPerSec signed launch velocity in pixels per second
     * @return {@code candidateTarget} if captured, or {@code projectedOffset} if free scrolling
     *     continues
     */
    public int evaluateTarget(
            final int projectedOffset,
            final int candidateTarget,
            final float launchVelocityPxPerSec) {
        if (!isVelocityCompatible(candidateTarget, launchVelocityPxPerSec)) {
            return projectedOffset;
        }
        final long delta = (long) candidateTarget - (long) projectedOffset;
        if (Math.abs(launchVelocityPxPerSec) > mEscapeVelocityPxPerSec
                || Math.abs(delta) > (long) mCaptureRadiusPx) {
            return projectedOffset;
        }
        return candidateTarget;
    }

    /**
     * Selects the preferred velocity-compatible candidate between two snap offsets around {@code
     * projectedOffset} and applies {@link #evaluateTarget(int, int, float)}.
     *
     * <p>Candidates whose sign opposes a non-zero launch velocity are rejected before distance
     * selection so a velocity-compatible second candidate within capture radius can still capture.
     * Exact distance ties break deterministically along {@code launchVelocityPxPerSec} when
     * non-zero, or toward zero (then smaller offset) when at rest.
     *
     * @param projectedOffset projected resting displacement in pixels
     * @param firstCandidate first candidate snap displacement in pixels
     * @param secondCandidate second candidate snap displacement in pixels
     * @param launchVelocityPxPerSec signed launch velocity in pixels per second
     * @return captured candidate displacement, or {@code projectedOffset} if neither is captured
     */
    public int selectCandidateTarget(
            final int projectedOffset,
            final int firstCandidate,
            final int secondCandidate,
            final float launchVelocityPxPerSec) {
        if (!Float.isFinite(launchVelocityPxPerSec)
                || Math.abs(launchVelocityPxPerSec) > mEscapeVelocityPxPerSec) {
            return projectedOffset;
        }
        final boolean firstCompatible =
                isVelocityCompatible(firstCandidate, launchVelocityPxPerSec);
        final boolean secondCompatible =
                isVelocityCompatible(secondCandidate, launchVelocityPxPerSec);
        if (!firstCompatible && !secondCompatible) {
            return projectedOffset;
        }
        if (firstCompatible && !secondCompatible) {
            return evaluateTarget(projectedOffset, firstCandidate, launchVelocityPxPerSec);
        }
        if (secondCompatible && !firstCompatible) {
            return evaluateTarget(projectedOffset, secondCandidate, launchVelocityPxPerSec);
        }
        final int preferred =
                preferCandidate(
                        projectedOffset, firstCandidate, secondCandidate, launchVelocityPxPerSec);
        return evaluateTarget(projectedOffset, preferred, launchVelocityPxPerSec);
    }

    static int preferCandidate(
            final int projectedOffset,
            final int firstCandidate,
            final int secondCandidate,
            final float launchVelocityPxPerSec) {
        if (Float.isFinite(launchVelocityPxPerSec) && launchVelocityPxPerSec != 0f) {
            final boolean firstCompatible =
                    isVelocityCompatible(firstCandidate, launchVelocityPxPerSec);
            final boolean secondCompatible =
                    isVelocityCompatible(secondCandidate, launchVelocityPxPerSec);
            if (firstCompatible && !secondCompatible) {
                return firstCandidate;
            }
            if (secondCompatible && !firstCompatible) {
                return secondCandidate;
            }
        }
        final long firstDistance = Math.abs((long) firstCandidate - (long) projectedOffset);
        final long secondDistance = Math.abs((long) secondCandidate - (long) projectedOffset);
        if (firstDistance < secondDistance) {
            return firstCandidate;
        }
        if (secondDistance < firstDistance) {
            return secondCandidate;
        }
        if (Float.isFinite(launchVelocityPxPerSec) && launchVelocityPxPerSec != 0f) {
            return launchVelocityPxPerSec > 0f
                    ? Math.max(firstCandidate, secondCandidate)
                    : Math.min(firstCandidate, secondCandidate);
        }
        final long firstFromOrigin = Math.abs((long) firstCandidate);
        final long secondFromOrigin = Math.abs((long) secondCandidate);
        if (firstFromOrigin < secondFromOrigin) {
            return firstCandidate;
        }
        if (secondFromOrigin < firstFromOrigin) {
            return secondCandidate;
        }
        return Math.min(firstCandidate, secondCandidate);
    }

    private static boolean isVelocityCompatible(
            final int candidateTarget, final float launchVelocityPxPerSec) {
        if (!Float.isFinite(launchVelocityPxPerSec)) {
            return false;
        }
        return launchVelocityPxPerSec == 0f
                || candidateTarget == 0
                || (double) candidateTarget * (double) launchVelocityPxPerSec >= 0.0;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof MagneticSnapPolicy)) {
            return false;
        }
        final MagneticSnapPolicy that = (MagneticSnapPolicy) other;
        return mCaptureRadiusPx == that.mCaptureRadiusPx
                && Float.compare(mEscapeVelocityPxPerSec, that.mEscapeVelocityPxPerSec) == 0;
    }

    @Override
    public int hashCode() {
        int result = mCaptureRadiusPx;
        result = 31 * result + Float.floatToIntBits(mEscapeVelocityPxPerSec);
        return result;
    }

    @Override
    public String toString() {
        return "MagneticSnapPolicy{captureRadiusPx="
                + mCaptureRadiusPx
                + ", escapeVelocityPxPerSec="
                + mEscapeVelocityPxPerSec
                + '}';
    }
}
