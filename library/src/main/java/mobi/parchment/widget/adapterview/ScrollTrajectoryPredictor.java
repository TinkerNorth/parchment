// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Zero-allocation dual-mode scroll trajectory predictor and 4-tier candidate priority planner.
 *
 * <p>During active touch drags ({@link ScrollState#dragging}), a scalar 3-state
 * constant-acceleration Kalman filter tracks position, velocity, and damped acceleration with
 * reversal hysteresis. During settling animations ({@link ScrollState#settling}), an exact
 * read-only {@link ScrollAnimator} physics oracle estimates item entry and exit timestamps without
 * mutating physics state.
 */
final class ScrollTrajectoryPredictor {
    static final int MAX_CANDIDATES = 32;

    static final int TIER_URGENT = 0;
    static final int TIER_LANDING = 1;
    static final int TIER_DISPLAY = 2;
    static final int TIER_PRELOAD = 3;

    static final long MIN_DT_NANOS = 100_000L; // 0.1 ms
    static final long MAX_DT_NANOS = 100_000_000L; // 100 ms
    static final double ACCEL_DECAY_TAU_SECONDS = 0.08;
    static final double MEASUREMENT_NOISE_R = 4.0;
    static final double MAX_DRAG_HORIZON_SECONDS = 0.35;

    static final double FAST_FLING_VIEWPORTS_PER_SEC = 3.0;
    static final double LANDING_PRIORITY_SPEED_VIEWPORTS_PER_SEC = 2.5;
    static final long LANDING_PRIORITY_MAX_REMAINING_NANOS = 1_200_000_000L; // 1.2 s
    static final long URGENT_HORIZON_FRAMES = 4L;
    static final int CONSECUTIVE_OPPOSITE_FRAMES_THRESHOLD = 2;
    static final float DEFAULT_HYSTERESIS_DP = 8f;

    private static final double NANOS_PER_SECOND = 1_000_000_000.0;
    private static final double SECONDS_PER_NANO = 1e-9;
    private static final double INITIAL_VELOCITY_VARIANCE = 1.0e7;
    private static final double INITIAL_ACCEL_VARIANCE = 1.0e7;
    private static final double JERK_SPECTRAL_DENSITY = 1.0e9;
    private static final int ORACLE_SEARCH_STEPS = 4;
    private static final double ORACLE_CONVERGENCE_PX = 0.25;

    private final int mHysteresisThresholdPx;

    // 3-state constant-acceleration Kalman state (zero heap allocation).
    private boolean mHasSample;
    private int mDragSampleCount;
    private long mLastTimeNanos;
    private double mObservedX;
    private double mX;
    private double mV;
    private double mA;

    // Symmetric 3x3 covariance matrix stored as 6 primitive scalars.
    private double mP00;
    private double mP01;
    private double mP02;
    private double mP11;
    private double mP12;
    private double mP22;

    // Reversal hysteresis state.
    private int mConfirmedDirection;
    private double mOppositeAccumPx;
    private int mConsecutiveOppositeFrames;
    private boolean mReversalTriggered;
    private boolean mReversalPending;

    // Fixed-capacity 4-tier candidate buffers (zero steady-state allocation).
    private final int[] mCandidatePositions = new int[MAX_CANDIDATES];
    private final int[] mCandidateTiers = new int[MAX_CANDIDATES];
    private final long[] mCandidateEnterNanos = new long[MAX_CANDIDATES];
    private final boolean[] mCandidateWorkerOnly = new boolean[MAX_CANDIDATES];
    private int mCandidateCount;

    ScrollTrajectoryPredictor(final int hysteresisThresholdPx) {
        mHysteresisThresholdPx = Math.max(1, hysteresisThresholdPx);
    }

    static int defaultHysteresisThresholdPx(final int touchSlopPx, final float density) {
        final float safeDensity =
                (density > 0f && !Float.isNaN(density) && !Float.isInfinite(density))
                        ? density
                        : 1f;
        final int minDpPx = Math.round(DEFAULT_HYSTERESIS_DP * safeDensity);
        final int halfSlop = Math.max(0, touchSlopPx) / 2;
        return Math.max(1, Math.max(halfSlop, minDpPx));
    }

    int hysteresisThresholdPx() {
        return mHysteresisThresholdPx;
    }

    /** Resets Kalman kinematics, reversal hysteresis, and planned candidates. */
    void reset() {
        mHasSample = false;
        mDragSampleCount = 0;
        mLastTimeNanos = 0L;
        mObservedX = 0.0;
        mX = 0.0;
        mV = 0.0;
        mA = 0.0;
        mP00 = 0.0;
        mP01 = 0.0;
        mP02 = 0.0;
        mP11 = 0.0;
        mP12 = 0.0;
        mP22 = 0.0;
        mConfirmedDirection = 0;
        mOppositeAccumPx = 0.0;
        mConsecutiveOppositeFrames = 0;
        mReversalTriggered = false;
        mReversalPending = false;
        mCandidateCount = 0;
    }

    /**
     * Incorporates one touch-drag displacement sample into the 3-state Kalman filter and updates
     * reversal hysteresis.
     *
     * @param displacementPx signed per-frame drag displacement in pixels
     * @param nowNanos monotonic sample timestamp in nanoseconds
     */
    void observeDrag(final int displacementPx, final long nowNanos) {
        observeDrag((double) displacementPx, nowNanos);
    }

    /**
     * Incorporates one sub-pixel or high-rate touch-drag displacement sample into the 3-state
     * Kalman filter and updates reversal hysteresis.
     *
     * @param displacementPx signed drag displacement in pixels
     * @param nowNanos monotonic sample timestamp in nanoseconds
     */
    void observeDrag(final double displacementPx, final long nowNanos) {
        if (!Double.isFinite(displacementPx)) {
            return;
        }
        updateDirectionHysteresis(displacementPx);

        if (!mHasSample) {
            initializeKinematics(displacementPx, nowNanos);
            return;
        }

        final long rawDtNanos = nowNanos - mLastTimeNanos;
        if (rawDtNanos < 0L || rawDtNanos > MAX_DT_NANOS) {
            initializeKinematics(displacementPx, nowNanos);
            return;
        }

        final long clampedDtNanos = Math.max(MIN_DT_NANOS, rawDtNanos);
        final double dt = clampedDtNanos * SECONDS_PER_NANO;
        mLastTimeNanos = nowNanos;
        mObservedX += displacementPx;
        if (mReversalTriggered) {
            mDragSampleCount = 1;
        } else if (displacementPx != 0.0) {
            final int sign = displacementPx > 0.0 ? 1 : -1;
            if (sign == mConfirmedDirection && mDragSampleCount < Integer.MAX_VALUE) {
                mDragSampleCount++;
            }
        }

        // Predict step with light acceleration decay: F = [[1, dt, 0.5*dt^2], [0, 1, dt], [0, 0,
        // g]]
        final double dt2 = dt * dt;
        final double h = 0.5 * dt2;
        final double g = Math.exp(-dt / ACCEL_DECAY_TAU_SECONDS);

        final double xPred = mX + mV * dt + mA * h;
        final double vPred = mV + mA * dt;
        final double aPred = g * mA;

        // A = F * P
        final double a00 = mP00 + dt * mP01 + h * mP02;
        final double a01 = mP01 + dt * mP11 + h * mP12;
        final double a02 = mP02 + dt * mP12 + h * mP22;
        final double a11 = mP11 + dt * mP12;
        final double a12 = mP12 + dt * mP22;
        final double a22 = g * mP22;

        // Continuous white-noise jerk process covariance Q(dt).
        final double dt3 = dt2 * dt;
        final double dt4 = dt3 * dt;
        final double dt5 = dt4 * dt;
        final double q00 = JERK_SPECTRAL_DENSITY * (dt5 / 20.0);
        final double q01 = JERK_SPECTRAL_DENSITY * (dt4 / 8.0);
        final double q02 = JERK_SPECTRAL_DENSITY * (dt3 / 6.0);
        final double q11 = JERK_SPECTRAL_DENSITY * (dt3 / 3.0);
        final double q12 = JERK_SPECTRAL_DENSITY * (dt2 / 2.0);
        final double q22 = JERK_SPECTRAL_DENSITY * dt;

        // P^- = A * F^T + Q
        final double p00Pred = a00 + dt * a01 + h * a02 + q00;
        final double p01Pred = a01 + dt * a02 + q01;
        final double p02Pred = g * a02 + q02;
        final double p11Pred = a11 + dt * a12 + q11;
        final double p12Pred = g * a12 + q12;
        final double p22Pred = g * a22 + q22;

        // Measurement update with H = [1, 0, 0] and R = MEASUREMENT_NOISE_R.
        final double innovation = mObservedX - xPred;
        final double s = p00Pred + MEASUREMENT_NOISE_R;
        final double invS = 1.0 / s;
        final double k0 = p00Pred * invS;
        final double k1 = p01Pred * invS;
        final double k2 = p02Pred * invS;

        mX = xPred + k0 * innovation;
        mV = vPred + k1 * innovation;
        mA = aPred + k2 * innovation;

        // Joseph-form covariance update for numerical positive semi-definiteness.
        final double c = 1.0 - k0;
        final double m00 = c * p00Pred;
        final double m01 = c * p01Pred;
        final double m02 = c * p02Pred;
        final double m10 = p01Pred - k1 * p00Pred;
        final double m11 = p11Pred - k1 * p01Pred;
        final double m12 = p12Pred - k1 * p02Pred;
        final double m20 = p02Pred - k2 * p00Pred;
        final double m22 = p22Pred - k2 * p02Pred;

        mP00 = Math.max(0.0, m00 * c + k0 * k0 * MEASUREMENT_NOISE_R);
        mP01 = m01 - m00 * k1 + k0 * k1 * MEASUREMENT_NOISE_R;
        mP02 = m02 - m00 * k2 + k0 * k2 * MEASUREMENT_NOISE_R;
        mP11 = Math.max(0.0, m11 - m10 * k1 + k1 * k1 * MEASUREMENT_NOISE_R);
        mP12 = m12 - m10 * k2 + k1 * k2 * MEASUREMENT_NOISE_R;
        mP22 = Math.max(0.0, m22 - m20 * k2 + k2 * k2 * MEASUREMENT_NOISE_R);
    }

    private void initializeKinematics(final double displacementPx, final long nowNanos) {
        mHasSample = true;
        mDragSampleCount = displacementPx == 0.0 ? 0 : 1;
        mLastTimeNanos = nowNanos;
        mObservedX = displacementPx;
        mX = displacementPx;
        mV = 0.0;
        mA = 0.0;
        mP00 = MEASUREMENT_NOISE_R;
        mP01 = 0.0;
        mP02 = 0.0;
        mP11 = INITIAL_VELOCITY_VARIANCE;
        mP12 = 0.0;
        mP22 = INITIAL_ACCEL_VARIANCE;
    }

    private void updateDirectionHysteresis(final double displacementPx) {
        mReversalTriggered = false;
        if (displacementPx == 0.0) {
            mOppositeAccumPx = 0.0;
            mConsecutiveOppositeFrames = 0;
            return;
        }
        final int sign = displacementPx > 0.0 ? 1 : -1;
        if (mConfirmedDirection == 0) {
            mConfirmedDirection = sign;
            mOppositeAccumPx = 0.0;
            mConsecutiveOppositeFrames = 0;
            return;
        }
        if (sign == mConfirmedDirection) {
            mOppositeAccumPx = 0.0;
            mConsecutiveOppositeFrames = 0;
            return;
        }
        mOppositeAccumPx += displacementPx;
        mConsecutiveOppositeFrames++;
        if (Math.abs(mOppositeAccumPx) >= mHysteresisThresholdPx
                || mConsecutiveOppositeFrames >= CONSECUTIVE_OPPOSITE_FRAMES_THRESHOLD) {
            mConfirmedDirection = sign;
            mOppositeAccumPx = 0.0;
            mConsecutiveOppositeFrames = 0;
            mReversalTriggered = true;
            mReversalPending = true;
        }
    }

    /**
     * Predicts signed drag displacement over {@code horizonSeconds}, clamped to {@link
     * #MAX_DRAG_HORIZON_SECONDS} and truncated at the velocity zero-crossing when acceleration
     * opposes velocity so reverse snapback is never predicted.
     *
     * @param horizonSeconds prediction horizon in seconds
     * @return predicted signed displacement in pixels
     */
    double predictDragDisplacement(final double horizonSeconds) {
        if (!mHasSample
                || Double.isNaN(horizonSeconds)
                || Double.isInfinite(horizonSeconds)
                || horizonSeconds <= 0.0
                || mV == 0.0) {
            return 0.0;
        }
        double t = Math.min(horizonSeconds, MAX_DRAG_HORIZON_SECONDS);
        if (mA != 0.0 && mV * mA < 0.0) {
            final double tStop = -mV / mA;
            if (tStop < t) {
                t = tStop;
            }
        }
        return mV * t + 0.5 * mA * t * t;
    }

    int confirmedDirection() {
        return mConfirmedDirection;
    }

    int oppositeAccumPx() {
        return (int) Math.round(mOppositeAccumPx);
    }

    int consecutiveOppositeFrames() {
        return mConsecutiveOppositeFrames;
    }

    boolean shouldCancelOnReversal() {
        return mReversalTriggered;
    }

    boolean consumePendingReversal() {
        final boolean pending = mReversalPending;
        mReversalPending = false;
        return pending;
    }

    double estimatedPositionPx() {
        return mX;
    }

    double estimatedVelocityPxPerSec() {
        return mV;
    }

    double estimatedAccelerationPxPerSecSq() {
        return mA;
    }

    double dragVelocityPxPerSec() {
        return mHasSample ? mV : 0.0;
    }

    double dragAccelerationPxPerSecSq() {
        return mHasSample ? mA : 0.0;
    }

    boolean hasDragSample() {
        return mHasSample;
    }

    boolean hasSustainedDrag() {
        return mDragSampleCount >= 2;
    }

    /**
     * Read-only 4-step safeguarded secant/Newton search over {@code [nowNanos, nowNanos +
     * remainingDurationNanos]} returning nanoseconds until {@code oracle} advances by {@code
     * leadDistancePx}, or {@link Long#MAX_VALUE} if never reached.
     */
    static long estimateEntryTimeNanos(
            final double leadDistancePx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final ScrollAnimator oracle) {
        if (Double.isNaN(leadDistancePx) || Double.isInfinite(leadDistancePx)) {
            return Long.MAX_VALUE;
        }
        if (leadDistancePx <= 0.0) {
            return 0L;
        }
        if (oracle == null
                || remainingDurationNanos <= 0L
                || Double.isNaN(totalRemainingPx)
                || Double.isInfinite(totalRemainingPx)
                || Math.abs(totalRemainingPx) < leadDistancePx) {
            return Long.MAX_VALUE;
        }

        final double baseOffset = oracle.predictOffsetAtNanos(nowNanos);
        final long endTimeNanos = safeAddNanos(nowNanos, remainingDurationNanos);
        final double endOffset = oracle.predictOffsetAtNanos(endTimeNanos);
        return estimateEntryTimeNanos(
                leadDistancePx,
                nowNanos,
                totalRemainingPx,
                remainingDurationNanos,
                oracle,
                baseOffset,
                endOffset - baseOffset);
    }

    /**
     * Hoisted-endpoint overload of {@link #estimateEntryTimeNanos(double, long, double, long,
     * ScrollAnimator)} avoiding repeated {@code baseOffset} and {@code endOffset} oracle queries
     * across candidate loops.
     */
    static long estimateEntryTimeNanos(
            final double leadDistancePx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final ScrollAnimator oracle,
            final double baseOffset,
            final double signedSpan) {
        if (Double.isNaN(leadDistancePx) || Double.isInfinite(leadDistancePx)) {
            return Long.MAX_VALUE;
        }
        if (leadDistancePx <= 0.0) {
            return 0L;
        }
        if (oracle == null
                || remainingDurationNanos <= 0L
                || Double.isNaN(totalRemainingPx)
                || Double.isInfinite(totalRemainingPx)
                || Math.abs(totalRemainingPx) < leadDistancePx) {
            return Long.MAX_VALUE;
        }

        final double absSpan = Math.abs(signedSpan);
        if (!Double.isFinite(signedSpan) || absSpan < leadDistancePx || absSpan <= 0.0) {
            return Long.MAX_VALUE;
        }

        final double direction = signedSpan >= 0.0 ? 1.0 : -1.0;
        long tLo = 0L;
        double fLo = 0.0;
        long tHi = remainingDurationNanos;
        double fHi = absSpan;

        if (tHi <= 1L) {
            return tHi;
        }

        long tCandidate = Math.round((leadDistancePx / absSpan) * (double) tHi);
        tCandidate = Math.max(1L, Math.min(tHi - 1L, tCandidate));

        for (int step = 0; step < ORACLE_SEARCH_STEPS; step++) {
            final long evalTime = safeAddNanos(nowNanos, tCandidate);
            final double fMid = direction * (oracle.predictOffsetAtNanos(evalTime) - baseOffset);
            final double err = fMid - leadDistancePx;
            if (Math.abs(err) <= ORACLE_CONVERGENCE_PX) {
                return tCandidate;
            }
            if (fMid < leadDistancePx) {
                if (tCandidate > tLo) {
                    tLo = tCandidate;
                    fLo = fMid;
                }
            } else {
                if (tCandidate < tHi) {
                    tHi = tCandidate;
                    fHi = fMid;
                }
            }
            if (tHi - tLo <= 1L) {
                break;
            }

            // Try a safeguarded Newton step using the exact curve derivative first.
            final double vel = direction * oracle.predictVelocityAtNanos(evalTime);
            long nextCandidate = -1L;
            if (!Double.isNaN(vel) && !Double.isInfinite(vel) && vel > 1e-6) {
                final double newtonDouble = (double) tCandidate + (-err / vel) * NANOS_PER_SECOND;
                if (newtonDouble > (double) tLo && newtonDouble < (double) tHi) {
                    final long rounded = Math.round(newtonDouble);
                    if (rounded > tLo && rounded < tHi) {
                        nextCandidate = rounded;
                    }
                }
            }

            if (nextCandidate < 0L) {
                final double frac =
                        fHi > fLo ? clamp((leadDistancePx - fLo) / (fHi - fLo), 0.1, 0.9) : 0.5;
                nextCandidate = tLo + Math.round(frac * (double) (tHi - tLo));
                if (nextCandidate <= tLo) {
                    nextCandidate = tLo + 1L;
                } else if (nextCandidate >= tHi) {
                    nextCandidate = tHi - 1L;
                }
            }
            tCandidate = nextCandidate;
        }

        if (fHi > fLo) {
            final double frac = clamp((leadDistancePx - fLo) / (fHi - fLo), 0.0, 1.0);
            return tLo + Math.round(frac * (double) (tHi - tLo));
        }
        return tLo + ((tHi - tLo) >>> 1);
    }

    /**
     * Read-only exit timestamp estimate returning nanoseconds until an item at {@code
     * leadDistancePx} completely finishes crossing the viewport ({@code leadDistancePx +
     * viewportExtentPx + itemExtentPx}), or {@link Long#MAX_VALUE} if the scroll stops before it
     * exits.
     */
    static long estimateExitTimeNanos(
            final double leadDistancePx,
            final int itemExtentPx,
            final int viewportExtentPx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final ScrollAnimator oracle) {
        if (Double.isNaN(leadDistancePx) || Double.isInfinite(leadDistancePx)) {
            return Long.MAX_VALUE;
        }
        final double exitDistancePx =
                leadDistancePx + Math.max(0, viewportExtentPx) + Math.max(0, itemExtentPx);
        return estimateEntryTimeNanos(
                exitDistancePx, nowNanos, totalRemainingPx, remainingDurationNanos, oracle);
    }

    /** Hoisted-endpoint overload of {@link #estimateExitTimeNanos}. */
    static long estimateExitTimeNanos(
            final double leadDistancePx,
            final int itemExtentPx,
            final int viewportExtentPx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final ScrollAnimator oracle,
            final double baseOffset,
            final double signedSpan) {
        if (Double.isNaN(leadDistancePx) || Double.isInfinite(leadDistancePx)) {
            return Long.MAX_VALUE;
        }
        final double exitDistancePx =
                leadDistancePx + Math.max(0, viewportExtentPx) + Math.max(0, itemExtentPx);
        return estimateEntryTimeNanos(
                exitDistancePx,
                nowNanos,
                totalRemainingPx,
                remainingDurationNanos,
                oracle,
                baseOffset,
                signedSpan);
    }

    /**
     * Determines whether a speculative item would blur past uncatchably and should be skipped.
     *
     * <p>Items in the predicted landing zone are never skipped. Non-landing items are skipped if
     * they exit the viewport before total preparation can complete, or during fast flings ({@code
     * |speed| > 3 * viewportExtentPx}) if UI-thread preparation cannot finish before entry.
     */
    static boolean isUncatchable(
            final long enterNanos,
            final long exitNanos,
            final long totalPrepNanos,
            final long uiPrepNanos,
            final double currentSpeedPxPerSec,
            final int viewportExtentPx,
            final boolean inLandingZone) {
        if (inLandingZone) {
            return false;
        }
        final long safeTotalPrep = Math.max(0L, totalPrepNanos);
        if (exitNanos < safeTotalPrep) {
            return true;
        }
        final long safeUiPrep = Math.max(0L, uiPrepNanos);
        if (viewportExtentPx > 0
                && !Double.isNaN(currentSpeedPxPerSec)
                && !Double.isInfinite(currentSpeedPxPerSec)
                && Math.abs(currentSpeedPxPerSec)
                        > FAST_FLING_VIEWPORTS_PER_SEC * (double) viewportExtentPx
                && enterNanos < safeUiPrep) {
            return true;
        }
        return false;
    }

    /** Clears the fixed-array candidate planner buffer without allocating. */
    void beginPlan() {
        mCandidateCount = 0;
    }

    /**
     * Classifies, filters, deduplicates, and inserts a candidate into the 4-tier priority buffer.
     *
     * @return {@code true} if the candidate is present in the priority buffer after this call
     */
    boolean offerCandidate(
            final int position,
            final long enterNanos,
            final long exitNanos,
            final long totalPrepNanos,
            final long uiPrepNanos,
            final long frameIntervalNanos,
            final double currentSpeedPxPerSec,
            final int viewportExtentPx,
            final long remainingDurationNanos,
            final boolean inLandingZone,
            final boolean inDisplayRange,
            final boolean inPreloadRange) {
        if (position < 0) {
            return false;
        }
        if (isUncatchable(
                enterNanos,
                exitNanos,
                totalPrepNanos,
                uiPrepNanos,
                currentSpeedPxPerSec,
                viewportExtentPx,
                inLandingZone)) {
            return false;
        }

        final long safeTotalPrep = Math.max(0L, totalPrepNanos);
        final long urgentHorizonNanos = URGENT_HORIZON_FRAMES * Math.max(1L, frameIntervalNanos);
        final boolean urgentCatchable =
                enterNanos != Long.MAX_VALUE
                        && enterNanos >= safeTotalPrep
                        && enterNanos <= urgentHorizonNanos;
        final boolean prioritizeLanding =
                inLandingZone
                        && (remainingDurationNanos <= LANDING_PRIORITY_MAX_REMAINING_NANOS
                                || (viewportExtentPx > 0
                                        && !Double.isNaN(currentSpeedPxPerSec)
                                        && !Double.isInfinite(currentSpeedPxPerSec)
                                        && Math.abs(currentSpeedPxPerSec)
                                                > LANDING_PRIORITY_SPEED_VIEWPORTS_PER_SEC
                                                        * (double) viewportExtentPx));

        final int tier;
        final boolean workerOnly;
        if (urgentCatchable && (inDisplayRange || inLandingZone)) {
            tier = TIER_URGENT;
            workerOnly = false;
        } else if (prioritizeLanding) {
            tier = TIER_LANDING;
            workerOnly = false;
        } else if (inDisplayRange && enterNanos != Long.MAX_VALUE) {
            tier = TIER_DISPLAY;
            workerOnly = false;
        } else if (inPreloadRange) {
            tier = TIER_PRELOAD;
            workerOnly = true;
        } else {
            return false;
        }

        return insertCandidate(position, tier, enterNanos, workerOnly);
    }

    /**
     * Computes non-negative item steps ahead of the visible window along the active scroll
     * direction, supporting modular wrap distances on circular collections (including visible
     * windows straddling the wrap seam where {@code visFirst > visLast}).
     *
     * @return non-negative steps ahead of the leading edge, or {@code -1} if visible or behind
     */
    static int computeStepsAhead(
            final int position,
            final int visFirst,
            final int visLast,
            final boolean forward,
            final boolean circular,
            final int itemCount) {
        if (position < 0 || visFirst < 0 || visLast < 0) {
            return -1;
        }
        if (circular && itemCount > 0) {
            if (position >= itemCount) {
                return -1;
            }
            final boolean visible =
                    visFirst <= visLast
                            ? (position >= visFirst && position <= visLast)
                            : (position >= visFirst || position <= visLast);
            if (visible) {
                return -1;
            }
            final long rawDelta =
                    forward
                            ? (long) position - (long) visLast - 1L
                            : (long) visFirst - 1L - (long) position;
            final long mod = rawDelta % itemCount;
            return (int) (mod < 0L ? mod + itemCount : mod);
        }
        if (visLast < visFirst) {
            return -1;
        }
        return forward ? position - (visLast + 1) : (visFirst - 1) - position;
    }

    /**
     * Populates the 4-tier candidate priority plan for a settling scroll directly from a {@link
     * WorkingRangeSnapshot} and {@link ScrollAnimator} oracle with zero heap allocations.
     */
    int planSettlingCandidates(
            final WorkingRangeSnapshot snapshot,
            final int leadingEdgeRemainingPx,
            final int averageItemExtentPx,
            final int viewportExtentPx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final double currentSpeedPxPerSec,
            final ScrollAnimator oracle,
            final long totalPrepNanos,
            final long uiPrepNanos,
            final long frameIntervalNanos) {
        return planSettlingCandidates(
                snapshot,
                leadingEdgeRemainingPx,
                averageItemExtentPx,
                viewportExtentPx,
                nowNanos,
                totalRemainingPx,
                remainingDurationNanos,
                currentSpeedPxPerSec,
                oracle,
                totalPrepNanos,
                uiPrepNanos,
                frameIntervalNanos,
                false,
                0);
    }

    /**
     * Populates the 4-tier candidate priority plan for a linear or circular settling scroll with
     * zero heap allocations.
     */
    int planSettlingCandidates(
            final WorkingRangeSnapshot snapshot,
            final int leadingEdgeRemainingPx,
            final int averageItemExtentPx,
            final int viewportExtentPx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final double currentSpeedPxPerSec,
            final ScrollAnimator oracle,
            final long totalPrepNanos,
            final long uiPrepNanos,
            final long frameIntervalNanos,
            final boolean circular,
            final int itemCount) {
        beginPlan();
        if (snapshot == null || snapshot.isEmpty() || averageItemExtentPx <= 0) {
            return 0;
        }
        final int visFirst = snapshot.getVisibleFirst();
        final int visLast = snapshot.getVisibleLast();
        final int dir = snapshot.getScrollDirection();
        final boolean forward = dir >= 0;
        final boolean hasOracleSpan = oracle != null && remainingDurationNanos > 0L;
        final double baseOffset = hasOracleSpan ? oracle.predictOffsetAtNanos(nowNanos) : 0.0;
        final double signedSpan =
                hasOracleSpan
                        ? oracle.predictOffsetAtNanos(
                                        safeAddNanos(nowNanos, remainingDurationNanos))
                                - baseOffset
                        : 0.0;

        planSettlingRange(
                snapshot.getLandingFirst(),
                snapshot.getLandingLast(),
                snapshot,
                visFirst,
                visLast,
                forward,
                circular,
                itemCount,
                leadingEdgeRemainingPx,
                averageItemExtentPx,
                viewportExtentPx,
                nowNanos,
                totalRemainingPx,
                remainingDurationNanos,
                currentSpeedPxPerSec,
                oracle,
                baseOffset,
                signedSpan,
                totalPrepNanos,
                uiPrepNanos,
                frameIntervalNanos,
                TIER_LANDING);
        planSettlingRange(
                snapshot.getDisplayFirst(),
                snapshot.getDisplayLast(),
                snapshot,
                visFirst,
                visLast,
                forward,
                circular,
                itemCount,
                leadingEdgeRemainingPx,
                averageItemExtentPx,
                viewportExtentPx,
                nowNanos,
                totalRemainingPx,
                remainingDurationNanos,
                currentSpeedPxPerSec,
                oracle,
                baseOffset,
                signedSpan,
                totalPrepNanos,
                uiPrepNanos,
                frameIntervalNanos,
                TIER_DISPLAY);
        if (!isFullAtOrAboveTier(TIER_DISPLAY)) {
            planSettlingRange(
                    snapshot.getPreloadFirst(),
                    snapshot.getPreloadLast(),
                    snapshot,
                    visFirst,
                    visLast,
                    forward,
                    circular,
                    itemCount,
                    leadingEdgeRemainingPx,
                    averageItemExtentPx,
                    viewportExtentPx,
                    nowNanos,
                    totalRemainingPx,
                    remainingDurationNanos,
                    currentSpeedPxPerSec,
                    oracle,
                    baseOffset,
                    signedSpan,
                    totalPrepNanos,
                    uiPrepNanos,
                    frameIntervalNanos,
                    TIER_PRELOAD);
        }
        return mCandidateCount;
    }

    private void planSettlingRange(
            final int rangeFirst,
            final int rangeLast,
            final WorkingRangeSnapshot snapshot,
            final int visFirst,
            final int visLast,
            final boolean forward,
            final boolean circular,
            final int itemCount,
            final int leadingEdgeRemainingPx,
            final int averageItemExtentPx,
            final int viewportExtentPx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final double currentSpeedPxPerSec,
            final ScrollAnimator oracle,
            final double baseOffset,
            final double signedSpan,
            final long totalPrepNanos,
            final long uiPrepNanos,
            final long frameIntervalNanos,
            final int passTier) {
        if (rangeFirst < 0 || rangeLast < rangeFirst) {
            return;
        }
        final int landFirst = snapshot.getLandingFirst();
        final int landLast = snapshot.getLandingLast();
        final int dispFirst = snapshot.getDisplayFirst();
        final int dispLast = snapshot.getDisplayLast();
        final int preFirst = snapshot.getPreloadFirst();
        final int preLast = snapshot.getPreloadLast();
        final double absRemaining = Math.abs(totalRemainingPx);
        final long urgentHorizonNanos = URGENT_HORIZON_FRAMES * Math.max(1L, frameIntervalNanos);

        int effectiveFirst = rangeFirst;
        int effectiveLast = rangeLast;
        if (passTier == TIER_PRELOAD && dispFirst >= 0 && dispLast >= dispFirst) {
            if (forward && effectiveFirst >= dispFirst && effectiveFirst <= dispLast) {
                effectiveFirst = dispLast + 1;
            } else if (!forward && effectiveLast >= dispFirst && effectiveLast <= dispLast) {
                effectiveLast = dispFirst - 1;
            }
            if (effectiveLast < effectiveFirst) {
                return;
            }
        }

        final int start = forward ? effectiveFirst : effectiveLast;
        final int step = forward ? 1 : -1;
        final int count = effectiveLast - effectiveFirst + 1;
        for (int i = 0; i < count; i++) {
            final int pos = start + i * step;
            final boolean inLanding = landFirst >= 0 && pos >= landFirst && pos <= landLast;
            if (passTier != TIER_LANDING && inLanding) {
                continue;
            }
            final boolean inDisplay = dispFirst >= 0 && pos >= dispFirst && pos <= dispLast;
            if (passTier == TIER_PRELOAD && inDisplay) {
                continue;
            }
            final int stepsAhead =
                    computeStepsAhead(pos, visFirst, visLast, forward, circular, itemCount);
            if (stepsAhead < 0) {
                continue;
            }
            final boolean inPreload = preFirst >= 0 && pos >= preFirst && pos <= preLast;
            double leadDistancePx =
                    Math.max(
                            0.0,
                            (double) leadingEdgeRemainingPx
                                    + (double) stepsAhead * (double) averageItemExtentPx);
            if (inLanding && leadDistancePx > absRemaining) {
                leadDistancePx = absRemaining;
            }
            final long enterNanos =
                    estimateEntryTimeNanos(
                            leadDistancePx,
                            nowNanos,
                            totalRemainingPx,
                            remainingDurationNanos,
                            oracle,
                            baseOffset,
                            signedSpan);
            if (!circular) {
                if (passTier == TIER_DISPLAY
                        && isFullAtOrAboveTier(TIER_LANDING)
                        && enterNanos > urgentHorizonNanos) {
                    break;
                }
                if (passTier == TIER_PRELOAD
                        && isFullAtOrAboveTier(TIER_PRELOAD)
                        && (forward || enterNanos > worstCandidateEnterNanos())) {
                    break;
                }
            }
            final long exitNanos =
                    inLanding
                            ? Long.MAX_VALUE
                            : estimateExitTimeNanos(
                                    leadDistancePx,
                                    averageItemExtentPx,
                                    viewportExtentPx,
                                    nowNanos,
                                    totalRemainingPx,
                                    remainingDurationNanos,
                                    oracle,
                                    baseOffset,
                                    signedSpan);
            offerCandidate(
                    pos,
                    enterNanos,
                    exitNanos,
                    totalPrepNanos,
                    uiPrepNanos,
                    frameIntervalNanos,
                    currentSpeedPxPerSec,
                    viewportExtentPx,
                    remainingDurationNanos,
                    inLanding,
                    inDisplay,
                    inPreload);
        }
    }

    private boolean insertCandidate(
            final int position, final int tier, final long enterNanos, final boolean workerOnly) {
        // Deduplicate: upgrade priority if already present, otherwise keep existing.
        for (int i = 0; i < mCandidateCount; i++) {
            if (mCandidatePositions[i] == position) {
                if (compareCandidate(
                                tier,
                                enterNanos,
                                position,
                                mCandidateTiers[i],
                                mCandidateEnterNanos[i],
                                mCandidatePositions[i])
                        < 0) {
                    removeCandidateAt(i);
                    break;
                }
                return true;
            }
        }

        // Find sorted insertion position.
        int insertIndex = mCandidateCount;
        for (int i = 0; i < mCandidateCount; i++) {
            if (compareCandidate(
                            tier,
                            enterNanos,
                            position,
                            mCandidateTiers[i],
                            mCandidateEnterNanos[i],
                            mCandidatePositions[i])
                    < 0) {
                insertIndex = i;
                break;
            }
        }

        if (insertIndex >= MAX_CANDIDATES) {
            return false;
        }

        final int newCount = Math.min(mCandidateCount + 1, MAX_CANDIDATES);
        for (int i = newCount - 1; i > insertIndex; i--) {
            mCandidatePositions[i] = mCandidatePositions[i - 1];
            mCandidateTiers[i] = mCandidateTiers[i - 1];
            mCandidateEnterNanos[i] = mCandidateEnterNanos[i - 1];
            mCandidateWorkerOnly[i] = mCandidateWorkerOnly[i - 1];
        }
        mCandidatePositions[insertIndex] = position;
        mCandidateTiers[insertIndex] = tier;
        mCandidateEnterNanos[insertIndex] = enterNanos;
        mCandidateWorkerOnly[insertIndex] = workerOnly;
        mCandidateCount = newCount;
        return true;
    }

    private void removeCandidateAt(final int index) {
        for (int i = index; i < mCandidateCount - 1; i++) {
            mCandidatePositions[i] = mCandidatePositions[i + 1];
            mCandidateTiers[i] = mCandidateTiers[i + 1];
            mCandidateEnterNanos[i] = mCandidateEnterNanos[i + 1];
            mCandidateWorkerOnly[i] = mCandidateWorkerOnly[i + 1];
        }
        mCandidateCount--;
    }

    private static int compareCandidate(
            final int tierA,
            final long enterA,
            final int posA,
            final int tierB,
            final long enterB,
            final int posB) {
        if (tierA != tierB) {
            return tierA < tierB ? -1 : 1;
        }
        if (enterA != enterB) {
            return enterA < enterB ? -1 : 1;
        }
        return Integer.compare(posA, posB);
    }

    boolean isFullAtOrAboveTier(final int maxTier) {
        return mCandidateCount >= MAX_CANDIDATES && mCandidateTiers[MAX_CANDIDATES - 1] <= maxTier;
    }

    long worstCandidateEnterNanos() {
        return mCandidateCount > 0 ? mCandidateEnterNanos[mCandidateCount - 1] : Long.MAX_VALUE;
    }

    int candidateCount() {
        return mCandidateCount;
    }

    int candidatePosition(final int index) {
        return mCandidatePositions[index];
    }

    int candidateTier(final int index) {
        return mCandidateTiers[index];
    }

    long candidateEnterNanos(final int index) {
        return mCandidateEnterNanos[index];
    }

    boolean isCandidateWorkerOnly(final int index) {
        return mCandidateWorkerOnly[index];
    }

    static long safeAddNanos(final long base, final long delta) {
        if (delta >= 0L && base > Long.MAX_VALUE - delta) {
            return Long.MAX_VALUE;
        }
        if (delta < 0L && base < Long.MIN_VALUE - delta) {
            return Long.MIN_VALUE;
        }
        return base + delta;
    }

    private static double clamp(final double value, final double min, final double max) {
        if (Double.isNaN(value) || value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }
}
