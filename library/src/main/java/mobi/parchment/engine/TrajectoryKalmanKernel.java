// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

/**
 * Pure-JVM zero-allocation scalar 3-state constant-acceleration Kalman filter with reversal
 * hysteresis for active touch-drag kinematics.
 */
final class TrajectoryKalmanKernel {
    static final long MIN_DT_NANOS = 100_000L;
    static final long MAX_DT_NANOS = 100_000_000L;
    static final double ACCEL_DECAY_TAU_SECONDS = 0.08;
    static final double MEASUREMENT_NOISE_R = 4.0;
    static final double MAX_DRAG_HORIZON_SECONDS = 0.35;
    static final int CONSECUTIVE_OPPOSITE_FRAMES_THRESHOLD = 2;
    static final float DEFAULT_HYSTERESIS_DP = 8f;

    private static final double SECONDS_PER_NANO = 1e-9;
    private static final double INITIAL_VELOCITY_VARIANCE = 1.0e7;
    private static final double INITIAL_ACCEL_VARIANCE = 1.0e7;
    private static final double JERK_SPECTRAL_DENSITY = 1.0e9;

    private final int mHysteresisThresholdPx;

    private boolean mHasSample;
    private int mDragSampleCount;
    private long mLastTimeNanos;
    private double mObservedX;
    private double mX;
    private double mV;
    private double mA;

    private double mP00;
    private double mP01;
    private double mP02;
    private double mP11;
    private double mP12;
    private double mP22;

    private int mConfirmedDirection;
    private double mOppositeAccumPx;
    private int mConsecutiveOppositeFrames;
    private boolean mReversalTriggered;
    private boolean mReversalPending;

    TrajectoryKalmanKernel(final int hysteresisThresholdPx) {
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
    }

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

        final double dt2 = dt * dt;
        final double h = 0.5 * dt2;
        final double g = Math.exp(-dt / ACCEL_DECAY_TAU_SECONDS);

        final double xPred = mX + mV * dt + mA * h;
        final double vPred = mV + mA * dt;
        final double aPred = g * mA;

        final double a00 = mP00 + dt * mP01 + h * mP02;
        final double a01 = mP01 + dt * mP11 + h * mP12;
        final double a02 = mP02 + dt * mP12 + h * mP22;
        final double a11 = mP11 + dt * mP12;
        final double a12 = mP12 + dt * mP22;
        final double a22 = g * mP22;

        final double dt3 = dt2 * dt;
        final double dt4 = dt3 * dt;
        final double dt5 = dt4 * dt;
        final double q00 = JERK_SPECTRAL_DENSITY * (dt5 / 20.0);
        final double q01 = JERK_SPECTRAL_DENSITY * (dt4 / 8.0);
        final double q02 = JERK_SPECTRAL_DENSITY * (dt3 / 6.0);
        final double q11 = JERK_SPECTRAL_DENSITY * (dt3 / 3.0);
        final double q12 = JERK_SPECTRAL_DENSITY * (dt2 / 2.0);
        final double q22 = JERK_SPECTRAL_DENSITY * dt;

        final double p00Pred = a00 + dt * a01 + h * a02 + q00;
        final double p01Pred = a01 + dt * a02 + q01;
        final double p02Pred = g * a02 + q02;
        final double p11Pred = a11 + dt * a12 + q11;
        final double p12Pred = g * a12 + q12;
        final double p22Pred = g * a22 + q22;

        final double innovation = mObservedX - xPred;
        final double s = p00Pred + MEASUREMENT_NOISE_R;
        final double invS = 1.0 / s;
        final double k0 = p00Pred * invS;
        final double k1 = p01Pred * invS;
        final double k2 = p02Pred * invS;

        mX = xPred + k0 * innovation;
        mV = vPred + k1 * innovation;
        mA = aPred + k2 * innovation;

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
}
