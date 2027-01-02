// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.Nullable;

/**
 * Pure-JVM zero-allocation 4-tier settling candidate planner and safeguarded secant/Newton entry
 * and exit timestamp solver.
 */
final class TrajectoryPlannerKernel {
    interface DistanceOracle {
        /**
         * Predicts offset in pixels at {@code timeNanos} without mutating oracle state.
         *
         * @param timeNanos monotonic timestamp in nanoseconds
         * @return predicted scroll offset in pixels
         */
        double predictOffsetAtNanos(long timeNanos);

        /**
         * Predicts signed velocity in px/s at {@code timeNanos} without mutating oracle state.
         *
         * @param timeNanos monotonic timestamp in nanoseconds
         * @return predicted signed velocity in px/s
         */
        double predictVelocityAtNanos(long timeNanos);
    }

    static final int MAX_CANDIDATES = 32;
    static final int TIER_URGENT = 0;
    static final int TIER_LANDING = 1;
    static final int TIER_DISPLAY = 2;
    static final int TIER_PRELOAD = 3;

    static final double FAST_FLING_VIEWPORTS_PER_SEC = 3.0;
    static final double LANDING_PRIORITY_SPEED_VIEWPORTS_PER_SEC = 2.5;
    static final long LANDING_PRIORITY_MAX_REMAINING_NANOS = 1_200_000_000L;
    static final long URGENT_HORIZON_FRAMES = 4L;

    private static final double NANOS_PER_SECOND = 1_000_000_000.0;
    private static final int ORACLE_SEARCH_STEPS = 4;
    private static final double ORACLE_CONVERGENCE_PX = 0.25;

    private final int[] mCandidatePositions = new int[MAX_CANDIDATES];
    private final int[] mCandidateTiers = new int[MAX_CANDIDATES];
    private final long[] mCandidateEnterNanos = new long[MAX_CANDIDATES];
    private final boolean[] mCandidateWorkerOnly = new boolean[MAX_CANDIDATES];
    private int mCandidateCount;

    void beginPlan() {
        mCandidateCount = 0;
    }

    static long estimateEntryTimeNanos(
            final double leadDistancePx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            @Nullable final DistanceOracle oracle) {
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

    static long estimateEntryTimeNanos(
            final double leadDistancePx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            @Nullable final DistanceOracle oracle,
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

    static long estimateExitTimeNanos(
            final double leadDistancePx,
            final int itemExtentPx,
            final int viewportExtentPx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            @Nullable final DistanceOracle oracle) {
        if (Double.isNaN(leadDistancePx) || Double.isInfinite(leadDistancePx)) {
            return Long.MAX_VALUE;
        }
        final double exitDistancePx =
                leadDistancePx + Math.max(0, viewportExtentPx) + Math.max(0, itemExtentPx);
        return estimateEntryTimeNanos(
                exitDistancePx, nowNanos, totalRemainingPx, remainingDurationNanos, oracle);
    }

    static long estimateExitTimeNanos(
            final double leadDistancePx,
            final int itemExtentPx,
            final int viewportExtentPx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            @Nullable final DistanceOracle oracle,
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

    int planSettlingCandidates(
            final int visFirst,
            final int visLast,
            final int landFirst,
            final int landLast,
            final int dispFirst,
            final int dispLast,
            final int preFirst,
            final int preLast,
            final int scrollDirection,
            final int leadingEdgeRemainingPx,
            final int averageItemExtentPx,
            final int viewportExtentPx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final double currentSpeedPxPerSec,
            @Nullable final DistanceOracle oracle,
            final long totalPrepNanos,
            final long uiPrepNanos,
            final long frameIntervalNanos,
            final boolean circular,
            final int itemCount) {
        beginPlan();
        if (averageItemExtentPx <= 0) {
            return 0;
        }
        final boolean forward = scrollDirection >= 0;
        final boolean hasOracleSpan = oracle != null && remainingDurationNanos > 0L;
        final double baseOffset = hasOracleSpan ? oracle.predictOffsetAtNanos(nowNanos) : 0.0;
        final double signedSpan =
                hasOracleSpan
                        ? oracle.predictOffsetAtNanos(
                                        safeAddNanos(nowNanos, remainingDurationNanos))
                                - baseOffset
                        : 0.0;

        planSettlingRange(
                landFirst,
                landLast,
                landFirst,
                landLast,
                dispFirst,
                dispLast,
                preFirst,
                preLast,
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
                dispFirst,
                dispLast,
                landFirst,
                landLast,
                dispFirst,
                dispLast,
                preFirst,
                preLast,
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
                    preFirst,
                    preLast,
                    landFirst,
                    landLast,
                    dispFirst,
                    dispLast,
                    preFirst,
                    preLast,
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
            final int landFirst,
            final int landLast,
            final int dispFirst,
            final int dispLast,
            final int preFirst,
            final int preLast,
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
            @Nullable final DistanceOracle oracle,
            final double baseOffset,
            final double signedSpan,
            final long totalPrepNanos,
            final long uiPrepNanos,
            final long frameIntervalNanos,
            final int passTier) {
        if (rangeFirst < 0 || rangeLast < rangeFirst) {
            return;
        }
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
