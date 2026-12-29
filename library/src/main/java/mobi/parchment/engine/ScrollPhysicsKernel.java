// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

/**
 * Pure-JVM internal nanosecond scroll-physics simulation kernel backing {@link ScrollPhysicsEngine}
 * with zero steady-state allocations.
 */
final class ScrollPhysicsKernel {
    private static final float GRAVITY_EARTH = 9.80665f;
    private static final long NANOS_PER_MILLI = 1_000_000L;
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;
    private static final double SECONDS_PER_NANO = 1e-9;
    private static final long MAX_DURATION_NANOS = (long) Integer.MAX_VALUE * NANOS_PER_MILLI;
    private static final long MAX_SPRING_NANOS =
            Math.round(ScrollPhysicsEngine.MAX_SPRING_SECONDS * NANOS_PER_SECOND);

    private static final float DEFAULT_DENSITY_DPI = 160f;
    private static final double INFLECTION = 0.35;
    private static final double START_TENSION = 0.5;
    private static final double END_TENSION = 1.0;
    private static final double P1 = START_TENSION * INFLECTION;
    private static final double P2 = 1.0 - END_TENSION * (1.0 - INFLECTION);
    private static final double DECELERATION_RATE = Math.log(0.78) / Math.log(0.9);
    private static final double IMPACT_VELOCITY_EXPONENT =
            (DECELERATION_RATE - 1.0) / DECELERATION_RATE;
    private static final double INCHES_PER_METER = 39.37;
    private static final double FLING_TUNING_FACTOR = 0.84;

    private static final double SNAP_MIN_TARGET_SECONDS = 0.22;
    private static final double SNAP_MAX_TARGET_SECONDS = 0.36;
    private static final double SNAP_SECONDS_PER_INCH = 0.08;
    private static final int SPRING_DURATION_SEARCH_STEPS = 32;

    private static final int NB_SAMPLES = 100;
    private static final float[] SPLINE_POSITION = new float[NB_SAMPLES + 1];

    static {
        SPLINE_POSITION[0] = 0.0f;
        double xMin = 0.0;
        for (int i = 1; i < NB_SAMPLES; i++) {
            final double alpha = (double) i / NB_SAMPLES;
            double xMax = 1.0;
            double x;
            double tx;
            double coef;
            while (true) {
                x = xMin + (xMax - xMin) * 0.5;
                coef = 3.0 * x * (1.0 - x);
                tx = coef * ((1.0 - x) * P1 + x * P2) + x * x * x;
                if (Math.abs(tx - alpha) < 1e-12 || xMax - xMin < 1e-14) {
                    break;
                }
                if (tx > alpha) {
                    xMax = x;
                } else {
                    xMin = x;
                }
            }
            SPLINE_POSITION[i] = (float) (coef * ((1.0 - x) * START_TENSION + x) + x * x * x);
        }
        SPLINE_POSITION[NB_SAMPLES] = 1.0f;
    }

    int mMode = ScrollPhysicsEngine.MODE_IDLE;
    boolean mFinished = true;
    long mStartNanos;
    private long mMaxElapsedNanos;
    long mDurationNanos;
    private double mStartOffset;
    double mTargetOffset;
    private double mTotalDistance;
    double mCurrentOffset;
    double mCurrentVelocity;
    private double mInitialVelocity;
    private double mSpringOmega;
    private double mSpringA;
    private double mSpringB;

    static float splinePositionSample(final int index) {
        return SPLINE_POSITION[index];
    }

    static long alignedStart(
            final double viewportFraction,
            final double cellFraction,
            final int offsetPx,
            final int viewportExtent,
            final long itemExtent) {
        if (viewportExtent <= 0) {
            return 0L;
        }
        final long distance =
                (long) (viewportExtent * viewportFraction - itemExtent * cellFraction);
        final long leadingLimit = itemExtent > 0L ? 1L - itemExtent : 0L;
        final long trailingLimit = itemExtent > 0L ? viewportExtent - 1L : viewportExtent;
        return Math.max(leadingLimit, Math.min(trailingLimit, distance + offsetPx));
    }

    static double splineImpactVelocity(
            final double initialVelocityPxPerSec,
            final double traveledDistancePx,
            final double totalFlingDistancePx) {
        if (!Double.isFinite(initialVelocityPxPerSec)
                || initialVelocityPxPerSec == 0.0
                || !Double.isFinite(traveledDistancePx)
                || !Double.isFinite(totalFlingDistancePx)
                || !(totalFlingDistancePx > 0.0)) {
            return 0.0;
        }
        final double ratio = clamp(traveledDistancePx / totalFlingDistancePx, 0.0, 1.0);
        if (ratio >= 1.0) {
            return 0.0;
        }
        return initialVelocityPxPerSec * Math.pow(1.0 - ratio, IMPACT_VELOCITY_EXPONENT);
    }

    static double chooseSnapOmega(
            final double distancePx, final double initialVelocityPxPerSec, final float densityDpi) {
        final double absDistance = Double.isFinite(distancePx) ? Math.abs(distancePx) : 0.0;
        final double safeVelocity =
                Double.isFinite(initialVelocityPxPerSec) ? initialVelocityPxPerSec : 0.0;
        final double safeDpi =
                (densityDpi > 0f && Float.isFinite(densityDpi)) ? densityDpi : DEFAULT_DENSITY_DPI;

        if (absDistance <= ScrollPhysicsEngine.SPRING_POSITION_EPSILON) {
            if (Math.abs(safeVelocity) <= ScrollPhysicsEngine.SPRING_VELOCITY_EPSILON) {
                return ScrollPhysicsEngine.MAX_SNAP_OMEGA;
            }
            final double s =
                    Math.log(Math.abs(safeVelocity) / ScrollPhysicsEngine.SPRING_VELOCITY_EPSILON);
            return clamp(
                    s / SNAP_MIN_TARGET_SECONDS,
                    ScrollPhysicsEngine.MIN_SNAP_OMEGA,
                    ScrollPhysicsEngine.MAX_SNAP_OMEGA);
        }

        final double inches = absDistance / safeDpi;
        final double targetSeconds =
                clamp(
                        SNAP_MIN_TARGET_SECONDS + SNAP_SECONDS_PER_INCH * inches,
                        SNAP_MIN_TARGET_SECONDS,
                        SNAP_MAX_TARGET_SECONDS);

        final double ratio = absDistance / ScrollPhysicsEngine.SPRING_POSITION_EPSILON;
        double s = Math.log(Math.max(1.0, ratio));
        s = Math.log(ratio * (1.0 + Math.max(1.0, s)));
        s = Math.log(ratio * (1.0 + Math.max(1.0, s)));

        double omega = s / targetSeconds;
        double maxOmega = ScrollPhysicsEngine.MAX_SNAP_OMEGA;

        if (distancePx * safeVelocity > 0.0) {
            final double noOvershootOmega = Math.abs(safeVelocity) / absDistance;
            if (noOvershootOmega > ScrollPhysicsEngine.MAX_SNAP_OMEGA) {
                maxOmega =
                        Math.min(ScrollPhysicsEngine.MAX_HIGH_SPEED_SNAP_OMEGA, noOvershootOmega);
            }
            if (noOvershootOmega > omega) {
                omega = noOvershootOmega;
            }
            final double noBoostOmega = 2.0 * noOvershootOmega;
            if (noBoostOmega >= ScrollPhysicsEngine.MIN_SNAP_OMEGA && omega > noBoostOmega) {
                omega = noBoostOmega;
            }
        }

        return clamp(omega, ScrollPhysicsEngine.MIN_SNAP_OMEGA, maxOmega);
    }

    void startDecelerate(final double distance, final long durationNanos, final long startNanos) {
        if (!Double.isFinite(distance)) {
            finishImmediately(ScrollPhysicsEngine.MODE_DECELERATE, 0.0, startNanos);
            return;
        }
        final double clampedDistance = normalizeZero(clampToIntRange(distance));
        if (durationNanos <= 0L || clampedDistance == 0.0) {
            finishImmediately(ScrollPhysicsEngine.MODE_DECELERATE, clampedDistance, startNanos);
            return;
        }
        mMode = ScrollPhysicsEngine.MODE_DECELERATE;
        mFinished = false;
        mStartNanos = startNanos;
        mMaxElapsedNanos = 0L;
        mDurationNanos = Math.min(durationNanos, MAX_DURATION_NANOS);
        mStartOffset = 0.0;
        mTargetOffset = clampedDistance;
        mTotalDistance = clampedDistance;
        mCurrentOffset = 0.0;
        mInitialVelocity = 2.0 * clampedDistance / (mDurationNanos * SECONDS_PER_NANO);
        mCurrentVelocity = mInitialVelocity;
        mSpringOmega = 0.0;
        mSpringA = 0.0;
        mSpringB = 0.0;
    }

    void startLinear(final double distance, final long durationNanos, final long startNanos) {
        if (!Double.isFinite(distance)) {
            finishImmediately(ScrollPhysicsEngine.MODE_LINEAR, 0.0, startNanos);
            return;
        }
        final double clampedDistance = normalizeZero(clampToIntRange(distance));
        if (durationNanos <= 0L || clampedDistance == 0.0) {
            finishImmediately(ScrollPhysicsEngine.MODE_LINEAR, clampedDistance, startNanos);
            return;
        }
        mMode = ScrollPhysicsEngine.MODE_LINEAR;
        mFinished = false;
        mStartNanos = startNanos;
        mMaxElapsedNanos = 0L;
        mDurationNanos = Math.min(durationNanos, MAX_DURATION_NANOS);
        mStartOffset = 0.0;
        mTargetOffset = clampedDistance;
        mTotalDistance = clampedDistance;
        mCurrentOffset = 0.0;
        mInitialVelocity = clampedDistance / (mDurationNanos * SECONDS_PER_NANO);
        mCurrentVelocity = mInitialVelocity;
        mSpringOmega = 0.0;
        mSpringA = 0.0;
        mSpringB = 0.0;
    }

    void startFling(
            final double initialVelocityPxPerSec,
            final double friction,
            final float densityDpi,
            final long startNanos) {
        if (!Double.isFinite(initialVelocityPxPerSec)
                || initialVelocityPxPerSec == 0.0
                || !Double.isFinite(friction)
                || !(friction > 0.0)
                || !Float.isFinite(densityDpi)
                || !(densityDpi > 0f)) {
            finishImmediately(ScrollPhysicsEngine.MODE_SPLINE_FLING, 0.0, startNanos);
            return;
        }

        final double physicalCoeff =
                GRAVITY_EARTH * INCHES_PER_METER * densityDpi * FLING_TUNING_FACTOR;
        final double decelBase = friction * physicalCoeff;
        final double absVelocity = Math.abs(initialVelocityPxPerSec);
        final double splineRatio = (INFLECTION * absVelocity) / decelBase;

        final double signedDistance;
        final long durationNanos;
        if (!Double.isFinite(splineRatio)) {
            signedDistance = initialVelocityPxPerSec < 0.0 ? Integer.MIN_VALUE : Integer.MAX_VALUE;
            durationNanos = MAX_DURATION_NANOS;
        } else {
            final double l = Math.log(splineRatio);
            final double decelMinusOne = DECELERATION_RATE - 1.0;
            final double rawDistance =
                    decelBase * Math.exp((DECELERATION_RATE / decelMinusOne) * l);
            if (!Double.isFinite(rawDistance)) {
                signedDistance =
                        initialVelocityPxPerSec < 0.0 ? Integer.MIN_VALUE : Integer.MAX_VALUE;
            } else if (initialVelocityPxPerSec < 0.0) {
                signedDistance = Math.max(Integer.MIN_VALUE, -rawDistance);
            } else {
                signedDistance = Math.min(Integer.MAX_VALUE, rawDistance);
            }

            final double rawDurationMillis = 1000.0 * Math.exp(l / decelMinusOne);
            if (!Double.isFinite(rawDurationMillis) || rawDurationMillis >= Integer.MAX_VALUE) {
                durationNanos = MAX_DURATION_NANOS;
            } else if (rawDurationMillis <= 0.0) {
                durationNanos = 0L;
            } else {
                durationNanos = ((long) rawDurationMillis) * NANOS_PER_MILLI;
            }
        }

        final double normalizedDistance = normalizeZero(signedDistance);
        if (durationNanos <= 0L || normalizedDistance == 0.0) {
            finishImmediately(
                    ScrollPhysicsEngine.MODE_SPLINE_FLING, normalizedDistance, startNanos);
            return;
        }

        mMode = ScrollPhysicsEngine.MODE_SPLINE_FLING;
        mFinished = false;
        mStartNanos = startNanos;
        mMaxElapsedNanos = 0L;
        mDurationNanos = durationNanos;
        mStartOffset = 0.0;
        mTargetOffset = normalizedDistance;
        mTotalDistance = normalizedDistance;
        mCurrentOffset = 0.0;
        mInitialVelocity = initialVelocityPxPerSec;
        mSpringOmega = 0.0;
        mSpringA = 0.0;
        mSpringB = 0.0;
        mCurrentVelocity = velocityAtNanos(startNanos);
    }

    void startCriticalSpring(
            final double startOffset,
            final double targetOffset,
            final double initialVelocityPxPerSec,
            final double angularFrequencyRadPerSec,
            final long startNanos) {
        if (!Double.isFinite(startOffset)
                || !Double.isFinite(targetOffset)
                || !Double.isFinite(initialVelocityPxPerSec)
                || !Double.isFinite(angularFrequencyRadPerSec)
                || !(angularFrequencyRadPerSec > 0.0)) {
            final double fallbackTarget =
                    Double.isFinite(targetOffset) ? clampToIntRange(targetOffset) : 0.0;
            finishImmediately(ScrollPhysicsEngine.MODE_CRITICAL_SPRING, fallbackTarget, startNanos);
            return;
        }

        final double clampedStart = normalizeZero(clampToIntRange(startOffset));
        final double clampedTarget = normalizeZero(clampToIntRange(targetOffset));
        final double a = clampedTarget - clampedStart;
        final double b = angularFrequencyRadPerSec * a - initialVelocityPxPerSec;
        final double omegaB = angularFrequencyRadPerSec * b;
        if (!isFiniteSpringCoefficients(b, omegaB, initialVelocityPxPerSec)) {
            finishImmediately(ScrollPhysicsEngine.MODE_CRITICAL_SPRING, clampedTarget, startNanos);
            return;
        }

        mMode = ScrollPhysicsEngine.MODE_CRITICAL_SPRING;
        mStartNanos = startNanos;
        mMaxElapsedNanos = 0L;
        mStartOffset = clampedStart;
        mTargetOffset = clampedTarget;
        mTotalDistance = a;
        mInitialVelocity = initialVelocityPxPerSec;
        mSpringOmega = angularFrequencyRadPerSec;
        mSpringA = a;
        mSpringB = b;

        if (isSpringSettled(a, initialVelocityPxPerSec)) {
            mFinished = true;
            mDurationNanos = 0L;
            mCurrentOffset = clampedTarget;
            mCurrentVelocity = 0.0;
            return;
        }

        mDurationNanos = computeSpringSettleDurationNanos();
        mFinished = false;
        mCurrentOffset = clampedStart;
        mCurrentVelocity = initialVelocityPxPerSec;
    }

    void setFinalOffset(final double newFinalOffset) {
        if (!Double.isFinite(newFinalOffset)) {
            return;
        }
        final double clamped = normalizeZero(clampToIntRange(newFinalOffset));
        mTargetOffset = clamped;
        mTotalDistance = clamped - mStartOffset;
        if (mMode == ScrollPhysicsEngine.MODE_IDLE) {
            mCurrentOffset = clamped;
            mCurrentVelocity = 0.0;
            mFinished = true;
            return;
        }
        if (mMode == ScrollPhysicsEngine.MODE_CRITICAL_SPRING) {
            final double a = mTargetOffset - mStartOffset;
            final double b = mSpringOmega * a - mInitialVelocity;
            final double omegaB = mSpringOmega * b;
            if (!isFiniteSpringCoefficients(b, omegaB, mInitialVelocity)) {
                mSpringA = a;
                mSpringB = 0.0;
                mDurationNanos = 0L;
                completeAtTarget();
                return;
            }
            mSpringA = a;
            mSpringB = b;
            if (isSpringSettled(mSpringA, mInitialVelocity)) {
                mDurationNanos = 0L;
                completeAtTarget();
            } else {
                mDurationNanos = computeSpringSettleDurationNanos();
                mFinished = false;
            }
            return;
        }
        if (mDurationNanos > 0L) {
            mFinished = false;
        } else {
            mCurrentOffset = clamped;
            mCurrentVelocity = 0.0;
            mFinished = true;
        }
    }

    boolean step(final long nowNanos) {
        if (mFinished) {
            return false;
        }
        final long elapsedNanos =
                Math.max(mMaxElapsedNanos, clampElapsedNanos(nowNanos, mStartNanos));
        mMaxElapsedNanos = elapsedNanos;
        switch (mMode) {
            case ScrollPhysicsEngine.MODE_DECELERATE:
                if (elapsedNanos >= mDurationNanos) {
                    completeAtTarget();
                } else {
                    final double u = (double) elapsedNanos / (double) mDurationNanos;
                    final double oneMinusU = 1.0 - u;
                    mCurrentOffset =
                            clampToIntRange(
                                    mStartOffset + mTotalDistance * (1.0 - oneMinusU * oneMinusU));
                    mCurrentVelocity =
                            2.0 * mTotalDistance * oneMinusU / (mDurationNanos * SECONDS_PER_NANO);
                }
                return true;
            case ScrollPhysicsEngine.MODE_LINEAR:
                if (elapsedNanos >= mDurationNanos) {
                    completeAtTarget();
                } else {
                    final double u = (double) elapsedNanos / (double) mDurationNanos;
                    mCurrentOffset = clampToIntRange(mStartOffset + mTotalDistance * u);
                    mCurrentVelocity = mTotalDistance / (mDurationNanos * SECONDS_PER_NANO);
                }
                return true;
            case ScrollPhysicsEngine.MODE_SPLINE_FLING:
                if (elapsedNanos >= mDurationNanos) {
                    completeAtTarget();
                } else {
                    final double u = (double) elapsedNanos / (double) mDurationNanos;
                    final int index = (int) (u * NB_SAMPLES);
                    if (index < NB_SAMPLES) {
                        final double tInf = (double) index / NB_SAMPLES;
                        final double dInf = SPLINE_POSITION[index];
                        final double dSup = SPLINE_POSITION[index + 1];
                        final double velocityCoef = (dSup - dInf) * NB_SAMPLES;
                        final double distanceCoef = dInf + (u - tInf) * velocityCoef;
                        mCurrentOffset =
                                clampToIntRange(mStartOffset + mTotalDistance * distanceCoef);
                        mCurrentVelocity =
                                velocityCoef * mTotalDistance / (mDurationNanos * SECONDS_PER_NANO);
                    } else {
                        completeAtTarget();
                    }
                }
                return true;
            case ScrollPhysicsEngine.MODE_CRITICAL_SPRING:
                if (mDurationNanos <= 0L
                        || elapsedNanos >= mDurationNanos
                        || !(mSpringOmega > 0.0)) {
                    completeAtTarget();
                } else if (elapsedNanos == 0L) {
                    mCurrentOffset = mStartOffset;
                    mCurrentVelocity = mInitialVelocity;
                } else {
                    final double t = elapsedNanos * SECONDS_PER_NANO;
                    final double exp = Math.exp(-mSpringOmega * t);
                    final double remaining = (mSpringA + mSpringB * t) * exp;
                    final double velocity = (mInitialVelocity + mSpringOmega * mSpringB * t) * exp;
                    mCurrentOffset = clampToIntRange(mTargetOffset - remaining);
                    mCurrentVelocity = velocity;
                }
                return true;
            case ScrollPhysicsEngine.MODE_IDLE:
            default:
                mFinished = true;
                mCurrentVelocity = 0.0;
                return false;
        }
    }

    double positionAtNanos(final long timeNanos) {
        switch (mMode) {
            case ScrollPhysicsEngine.MODE_DECELERATE:
                if (mDurationNanos <= 0L) {
                    return mTargetOffset;
                }
                final long decelElapsed = clampElapsedNanos(timeNanos, mStartNanos);
                if (decelElapsed >= mDurationNanos) {
                    return mTargetOffset;
                }
                final double decelOneMinusU = 1.0 - (double) decelElapsed / (double) mDurationNanos;
                return mStartOffset + mTotalDistance * (1.0 - decelOneMinusU * decelOneMinusU);
            case ScrollPhysicsEngine.MODE_LINEAR:
                if (mDurationNanos <= 0L) {
                    return mTargetOffset;
                }
                final long linearElapsed = clampElapsedNanos(timeNanos, mStartNanos);
                if (linearElapsed >= mDurationNanos) {
                    return mTargetOffset;
                }
                return mStartOffset
                        + mTotalDistance * ((double) linearElapsed / (double) mDurationNanos);
            case ScrollPhysicsEngine.MODE_SPLINE_FLING:
                if (mDurationNanos <= 0L) {
                    return mTargetOffset;
                }
                final long flingElapsed = clampElapsedNanos(timeNanos, mStartNanos);
                if (flingElapsed >= mDurationNanos) {
                    return mTargetOffset;
                }
                final double u = (double) flingElapsed / (double) mDurationNanos;
                final int index = (int) (u * NB_SAMPLES);
                if (index >= NB_SAMPLES) {
                    return mTargetOffset;
                }
                final double tInf = (double) index / NB_SAMPLES;
                final double dInf = SPLINE_POSITION[index];
                final double dSup = SPLINE_POSITION[index + 1];
                final double velocityCoef = (dSup - dInf) * NB_SAMPLES;
                final double distanceCoef = dInf + (u - tInf) * velocityCoef;
                return mStartOffset + mTotalDistance * distanceCoef;
            case ScrollPhysicsEngine.MODE_CRITICAL_SPRING:
                if (mDurationNanos <= 0L || !(mSpringOmega > 0.0)) {
                    return mTargetOffset;
                }
                final long springElapsed = clampElapsedNanos(timeNanos, mStartNanos);
                if (springElapsed >= mDurationNanos) {
                    return mTargetOffset;
                }
                if (springElapsed == 0L) {
                    return mStartOffset;
                }
                final double t = springElapsed * SECONDS_PER_NANO;
                final double exp = Math.exp(-mSpringOmega * t);
                final double remaining = (mSpringA + mSpringB * t) * exp;
                return clampToIntRange(mTargetOffset - remaining);
            case ScrollPhysicsEngine.MODE_IDLE:
            default:
                return mCurrentOffset;
        }
    }

    double velocityAtNanos(final long timeNanos) {
        switch (mMode) {
            case ScrollPhysicsEngine.MODE_DECELERATE:
                if (mDurationNanos <= 0L) {
                    return 0.0;
                }
                final long decelElapsed = clampElapsedNanos(timeNanos, mStartNanos);
                if (decelElapsed >= mDurationNanos) {
                    return 0.0;
                }
                final double oneMinusU = 1.0 - (double) decelElapsed / (double) mDurationNanos;
                return 2.0 * mTotalDistance * oneMinusU / (mDurationNanos * SECONDS_PER_NANO);
            case ScrollPhysicsEngine.MODE_LINEAR:
                if (mDurationNanos <= 0L) {
                    return 0.0;
                }
                final long linearElapsed = clampElapsedNanos(timeNanos, mStartNanos);
                if (linearElapsed >= mDurationNanos) {
                    return 0.0;
                }
                return mTotalDistance / (mDurationNanos * SECONDS_PER_NANO);
            case ScrollPhysicsEngine.MODE_SPLINE_FLING:
                if (mDurationNanos <= 0L) {
                    return 0.0;
                }
                final long flingElapsed = clampElapsedNanos(timeNanos, mStartNanos);
                if (flingElapsed >= mDurationNanos) {
                    return 0.0;
                }
                final double u = (double) flingElapsed / (double) mDurationNanos;
                final int index = (int) (u * NB_SAMPLES);
                if (index >= NB_SAMPLES) {
                    return 0.0;
                }
                final double velocityCoef =
                        (SPLINE_POSITION[index + 1] - (double) SPLINE_POSITION[index]) * NB_SAMPLES;
                return velocityCoef * mTotalDistance / (mDurationNanos * SECONDS_PER_NANO);
            case ScrollPhysicsEngine.MODE_CRITICAL_SPRING:
                if (mDurationNanos <= 0L || !(mSpringOmega > 0.0)) {
                    return 0.0;
                }
                final long springElapsed = clampElapsedNanos(timeNanos, mStartNanos);
                if (springElapsed >= mDurationNanos) {
                    return 0.0;
                }
                if (springElapsed == 0L) {
                    return mInitialVelocity;
                }
                final double t = springElapsed * SECONDS_PER_NANO;
                final double exp = Math.exp(-mSpringOmega * t);
                return (mInitialVelocity + mSpringOmega * mSpringB * t) * exp;
            case ScrollPhysicsEngine.MODE_IDLE:
            default:
                return 0.0;
        }
    }

    int currentOffsetInt() {
        return roundToInt(mCurrentOffset);
    }

    float subpixelResidual() {
        if (mFinished) {
            return 0f;
        }
        final float residual = (float) (mCurrentOffset - roundToInt(mCurrentOffset));
        return residual == 0f ? 0f : residual;
    }

    int targetOffsetInt() {
        return roundToInt(mTargetOffset);
    }

    int durationMillis() {
        if (mDurationNanos <= 0L) {
            return 0;
        }
        final long millis = (mDurationNanos + NANOS_PER_MILLI - 1L) / NANOS_PER_MILLI;
        return millis >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) millis;
    }

    void forceFinished(final boolean finished) {
        if (finished) {
            mFinished = true;
            mCurrentVelocity = 0.0;
        } else if (mMode != ScrollPhysicsEngine.MODE_IDLE) {
            mFinished = false;
        }
    }

    private void finishImmediately(final int mode, final double target, final long startNanos) {
        final double normalizedTarget = normalizeZero(clampToIntRange(target));
        mMode = mode;
        mFinished = true;
        mStartNanos = startNanos;
        mMaxElapsedNanos = 0L;
        mDurationNanos = 0L;
        mStartOffset = 0.0;
        mTargetOffset = normalizedTarget;
        mTotalDistance = normalizedTarget;
        mCurrentOffset = normalizedTarget;
        mCurrentVelocity = 0.0;
        mInitialVelocity = 0.0;
        mSpringOmega = 0.0;
        mSpringA = 0.0;
        mSpringB = 0.0;
    }

    private void completeAtTarget() {
        mCurrentOffset = mTargetOffset;
        mCurrentVelocity = 0.0;
        mFinished = true;
    }

    private long computeSpringSettleDurationNanos() {
        if (mSpringB == 0.0) {
            final double absA = Math.abs(mSpringA);
            final double absV = Math.abs(mInitialVelocity);
            final double tPos =
                    absA > ScrollPhysicsEngine.SPRING_POSITION_EPSILON
                            ? Math.log(absA / ScrollPhysicsEngine.SPRING_POSITION_EPSILON)
                                    / mSpringOmega
                            : 0.0;
            final double tVel =
                    absV > ScrollPhysicsEngine.SPRING_VELOCITY_EPSILON
                            ? Math.log(absV / ScrollPhysicsEngine.SPRING_VELOCITY_EPSILON)
                                    / mSpringOmega
                            : 0.0;
            final double t = Math.min(ScrollPhysicsEngine.MAX_SPRING_SECONDS, Math.max(tPos, tVel));
            return Math.min(MAX_SPRING_NANOS, (long) Math.ceil(t * NANOS_PER_SECOND));
        }

        final double omegaB = mSpringOmega * mSpringB;
        final double t1 =
                omegaB == 0.0
                        ? 0.0
                        : clamp(
                                -mInitialVelocity / omegaB,
                                0.0,
                                ScrollPhysicsEngine.MAX_SPRING_SECONDS);
        final double t2 =
                omegaB == 0.0
                        ? 0.0
                        : clamp(
                                (mSpringB - mInitialVelocity) / omegaB,
                                0.0,
                                ScrollPhysicsEngine.MAX_SPRING_SECONDS);

        double lo;
        double hi;
        if (!isSpringSettledAt(t2)) {
            if (!isSpringSettledAt(ScrollPhysicsEngine.MAX_SPRING_SECONDS)) {
                return MAX_SPRING_NANOS;
            }
            lo = t2;
            hi = ScrollPhysicsEngine.MAX_SPRING_SECONDS;
        } else if (t1 > 0.0 && !isSpringSettledAt(t1)) {
            lo = t1;
            hi = t2;
        } else {
            lo = 0.0;
            hi = t1 > 0.0 ? t1 : t2;
        }

        for (int i = 0; i < SPRING_DURATION_SEARCH_STEPS; i++) {
            final double mid = 0.5 * (lo + hi);
            if (isSpringSettledAt(mid)) {
                hi = mid;
            } else {
                lo = mid;
            }
        }
        return Math.min(MAX_SPRING_NANOS, (long) Math.ceil(hi * NANOS_PER_SECOND));
    }

    private boolean isSpringSettledAt(final double seconds) {
        final double exp = Math.exp(-mSpringOmega * seconds);
        final double remaining = (mSpringA + mSpringB * seconds) * exp;
        final double velocity = (mInitialVelocity + mSpringOmega * mSpringB * seconds) * exp;
        return isSpringSettled(remaining, velocity);
    }

    private static boolean isSpringSettled(final double remaining, final double velocity) {
        return Math.abs(remaining) <= ScrollPhysicsEngine.SPRING_POSITION_EPSILON
                && Math.abs(velocity) <= ScrollPhysicsEngine.SPRING_VELOCITY_EPSILON;
    }

    private static boolean isFiniteSpringCoefficients(
            final double b, final double omegaB, final double initialVelocity) {
        return Double.isFinite(b)
                && Double.isFinite(omegaB)
                && Double.isFinite(b - initialVelocity)
                && Double.isFinite(b * ScrollPhysicsEngine.MAX_SPRING_SECONDS)
                && Double.isFinite(omegaB * ScrollPhysicsEngine.MAX_SPRING_SECONDS);
    }

    private static double normalizeZero(final double value) {
        return value == 0.0 ? 0.0 : value;
    }

    private static long clampElapsedNanos(final long nowNanos, final long startNanos) {
        if (nowNanos <= startNanos) {
            return 0L;
        }
        final long diff = nowNanos - startNanos;
        return diff < 0L ? Long.MAX_VALUE : diff;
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

    private static double clampToIntRange(final double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        if (value > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        if (value < Integer.MIN_VALUE) {
            return Integer.MIN_VALUE;
        }
        return value;
    }

    private static int roundToInt(final double value) {
        if (value >= Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        if (value <= Integer.MIN_VALUE) {
            return Integer.MIN_VALUE;
        }
        return (int) Math.round(value);
    }
}
