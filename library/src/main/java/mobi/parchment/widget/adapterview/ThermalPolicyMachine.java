// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.Map;

/**
 * Pure-JVM thermal degradation policy machine with rate-limited polling gates, hysteresis,
 * device-calibrated thresholds, monotonic {@code sessionToken} protection against stale async
 * pushes, and clean state reset on detach.
 */
final class ThermalPolicyMachine {
    static final int TIER_NOMINAL = 0;
    static final int TIER_MODERATE = 1;
    static final int TIER_SEVERE = 2;

    static final long HEADROOM_POLL_INTERVAL_NANOS = 10_000_000_000L;
    static final long STATUS_POLL_INTERVAL_NANOS = 1_000_000_000L;
    static final int HEADROOM_FORECAST_SECONDS = 10;

    static final float DEFAULT_MODERATE_THRESHOLD = 0.70f;
    static final float DEFAULT_SEVERE_THRESHOLD = 0.85f;
    static final float MIN_MODERATE_THRESHOLD = 0.50f;
    static final float MAX_MODERATE_THRESHOLD = 0.90f;
    static final float MIN_THRESHOLD_GAP = 0.05f;
    static final float MAX_SEVERE_THRESHOLD = 1.00f;
    static final float HYSTERESIS = 0.04f;

    static final float NOMINAL_MAX_FRAME_RATE_HZ = 0f;
    static final float MODERATE_MAX_FRAME_RATE_HZ = 90f;
    static final float SEVERE_MAX_FRAME_RATE_HZ = 60f;

    static final int STATUS_NONE = 0;
    static final int STATUS_LIGHT = 1;
    static final int STATUS_MODERATE = 2;
    static final int STATUS_SEVERE = 3;

    private int mTier = TIER_NOMINAL;
    private float mModerateThreshold = DEFAULT_MODERATE_THRESHOLD;
    private float mSevereThreshold = DEFAULT_SEVERE_THRESHOLD;
    private boolean mThresholdsCalibrated;

    private boolean mHasPolledHeadroom;
    private long mLastHeadroomPollNanos;
    private boolean mHasPolledStatus;
    private long mLastStatusPollNanos;

    private float mLastValidHeadroom = Float.NaN;
    private int mLastThermalStatus = STATUS_NONE;

    private boolean mAttached;
    private long mSessionToken;
    private boolean mHeadroomListenerActive;
    private boolean mReceivedHeadroomPush;
    private boolean mStatusListenerActive;
    private boolean mReceivedStatusPush;

    /** Starts a new attach session and returns its unique monotonic session token. */
    long beginAttach() {
        if (mAttached) {
            return mSessionToken;
        }
        mAttached = true;
        mSessionToken++;
        mReceivedHeadroomPush = false;
        mReceivedStatusPush = false;
        mHeadroomListenerActive = false;
        mStatusListenerActive = false;
        return mSessionToken;
    }

    void setListenersActive(final boolean headroomActive, final boolean statusActive) {
        if (!mAttached) {
            return;
        }
        mHeadroomListenerActive = headroomActive;
        mStatusListenerActive = statusActive;
    }

    /**
     * Ends the current attach session, advances the monotonic session token so any late async
     * callbacks are ignored, and resets listener and poll-gate state so re-attachment samples fresh
     * immediately without transiently dropping an active thermal cap.
     */
    boolean detach() {
        if (!mAttached) {
            return false;
        }
        mAttached = false;
        mSessionToken++;
        mHeadroomListenerActive = false;
        mReceivedHeadroomPush = false;
        mStatusListenerActive = false;
        mReceivedStatusPush = false;
        mHasPolledHeadroom = false;
        mLastHeadroomPollNanos = 0L;
        mHasPolledStatus = false;
        mLastStatusPollNanos = 0L;
        return true;
    }

    boolean isAttached() {
        return mAttached;
    }

    long sessionToken() {
        return mSessionToken;
    }

    boolean needsThresholdCalibration() {
        if (mThresholdsCalibrated) {
            return false;
        }
        mThresholdsCalibrated = true;
        return true;
    }

    boolean shouldPollHeadroom(final long nowNanos) {
        final boolean pushActive = mHeadroomListenerActive && mReceivedHeadroomPush;
        return !pushActive
                && (!mHasPolledHeadroom
                        || nowNanos - mLastHeadroomPollNanos >= HEADROOM_POLL_INTERVAL_NANOS);
    }

    void recordHeadroomPoll(final long nowNanos, final float headroom) {
        mHasPolledHeadroom = true;
        mLastHeadroomPollNanos = nowNanos;
        if (isValidHeadroom(headroom)) {
            mLastValidHeadroom = headroom;
        }
    }

    boolean shouldPollStatus(final long nowNanos) {
        final boolean statusPushActive =
                mStatusListenerActive && (mReceivedStatusPush || mHasPolledStatus);
        return !statusPushActive
                && (!mHasPolledStatus
                        || nowNanos - mLastStatusPollNanos >= STATUS_POLL_INTERVAL_NANOS);
    }

    void recordStatusPoll(final long nowNanos, final int status) {
        mHasPolledStatus = true;
        mLastStatusPollNanos = nowNanos;
        mLastThermalStatus = status;
    }

    /**
     * Applies an asynchronous headroom push if and only if the governor is still attached to the
     * matching session token.
     */
    boolean onHeadroomPush(
            final long sessionToken, final float headroom, final Map<Integer, Float> thresholds) {
        if (!mAttached || sessionToken != mSessionToken) {
            return false;
        }
        if (thresholds != null && !thresholds.isEmpty()) {
            mThresholdsCalibrated = true;
            applyThresholds(thresholds);
        }
        if (isValidHeadroom(headroom)) {
            mLastValidHeadroom = headroom;
            mReceivedHeadroomPush = true;
        }
        evaluateTier();
        return true;
    }

    /**
     * Applies an asynchronous thermal status push if and only if the governor is still attached to
     * the matching session token.
     */
    boolean onStatusPush(final long sessionToken, final int status) {
        if (!mAttached || sessionToken != mSessionToken) {
            return false;
        }
        mLastThermalStatus = status;
        mHasPolledStatus = true;
        mReceivedStatusPush = true;
        evaluateTier();
        return true;
    }

    /**
     * Synchronously seeds a policy machine from a live shared hub's state so joining or sibling
     * views inherit active degradation tiers and poll gates immediately without redundant IPCs.
     */
    void seedFrom(final ThermalPolicyMachine src) {
        if (mAttached) {
            mHeadroomListenerActive = src.mHeadroomListenerActive;
            mStatusListenerActive = src.mStatusListenerActive;
            mReceivedHeadroomPush = src.mReceivedHeadroomPush;
            mReceivedStatusPush = src.mReceivedStatusPush;
        }
        if (src.mThresholdsCalibrated) {
            mThresholdsCalibrated = true;
            mModerateThreshold = src.mModerateThreshold;
            mSevereThreshold = src.mSevereThreshold;
        }
        if (src.mHasPolledHeadroom) {
            mHasPolledHeadroom = true;
            mLastHeadroomPollNanos = src.mLastHeadroomPollNanos;
        }
        if (isValidHeadroom(src.mLastValidHeadroom)) {
            mLastValidHeadroom = src.mLastValidHeadroom;
        }
        if (src.mHasPolledStatus) {
            mHasPolledStatus = true;
            mLastStatusPollNanos = src.mLastStatusPollNanos;
            mLastThermalStatus = src.mLastThermalStatus;
        }
        if (src.mHasPolledHeadroom || src.mReceivedHeadroomPush || src.mHasPolledStatus) {
            mTier = src.mTier;
            evaluateTier();
        }
    }

    void applyThresholds(final Map<Integer, Float> thresholds) {
        float moderate = DEFAULT_MODERATE_THRESHOLD;
        float severeCandidate = DEFAULT_SEVERE_THRESHOLD;
        if (thresholds != null) {
            final Float rawModerate = thresholds.get(STATUS_MODERATE);
            if (rawModerate != null && isFinite(rawModerate)) {
                moderate = clamp(rawModerate, MIN_MODERATE_THRESHOLD, MAX_MODERATE_THRESHOLD);
            }
            final Float rawSevere = thresholds.get(STATUS_SEVERE);
            if (rawSevere != null && isFinite(rawSevere)) {
                severeCandidate = rawSevere;
            }
        }
        final float severe =
                clamp(severeCandidate, moderate + MIN_THRESHOLD_GAP, MAX_SEVERE_THRESHOLD);
        mModerateThreshold = moderate;
        mSevereThreshold = severe;
    }

    int evaluateTier() {
        final int statusTier = tierFromStatus(mLastThermalStatus);
        final int headroomTier = tierFromHeadroom(mLastValidHeadroom, mTier);
        mTier = Math.max(statusTier, headroomTier);
        return mTier;
    }

    int tier() {
        return mTier;
    }

    float moderateThreshold() {
        return mModerateThreshold;
    }

    float severeThreshold() {
        return mSevereThreshold;
    }

    float lastValidHeadroom() {
        return mLastValidHeadroom;
    }

    static int clampPrefetchCount(final int tier, final int configured) {
        final int nonNegative = Math.max(0, configured);
        if (tier == TIER_SEVERE) {
            return 0;
        }
        if (tier == TIER_MODERATE) {
            return Math.min(nonNegative, 1);
        }
        return nonNegative;
    }

    static float maxFrameRateHz(final int tier, final float suggestedNormalHz) {
        if (tier == TIER_SEVERE) {
            return SEVERE_MAX_FRAME_RATE_HZ;
        }
        if (tier == TIER_MODERATE) {
            if (isFinite(suggestedNormalHz)
                    && suggestedNormalHz > 0f
                    && suggestedNormalHz <= MODERATE_MAX_FRAME_RATE_HZ) {
                return suggestedNormalHz;
            }
            return MODERATE_MAX_FRAME_RATE_HZ;
        }
        return NOMINAL_MAX_FRAME_RATE_HZ;
    }

    static float maxFrameRateHz(
            final int tier, final float suggestedNormalHz, final float displayRefreshRateHz) {
        final float cap = maxFrameRateHz(tier, suggestedNormalHz);
        if (cap > 0f && isFinite(displayRefreshRateHz) && displayRefreshRateHz > 0f) {
            return Math.min(cap, displayRefreshRateHz);
        }
        return cap;
    }

    static boolean forceReducedParallaxMotion(final int tier) {
        return tier == TIER_SEVERE;
    }

    private static int tierFromStatus(final int status) {
        if (status >= STATUS_SEVERE) {
            return TIER_SEVERE;
        }
        if (status == STATUS_MODERATE) {
            return TIER_MODERATE;
        }
        return TIER_NOMINAL;
    }

    private int tierFromHeadroom(final float headroom, final int currentTier) {
        if (!isValidHeadroom(headroom)) {
            return TIER_NOMINAL;
        }
        final float moderateExit = mModerateThreshold - HYSTERESIS;
        final float severeExit = mSevereThreshold - HYSTERESIS;
        if (currentTier == TIER_SEVERE) {
            if (headroom >= severeExit) {
                return TIER_SEVERE;
            }
            if (headroom >= moderateExit) {
                return TIER_MODERATE;
            }
            return TIER_NOMINAL;
        }
        if (currentTier == TIER_MODERATE) {
            if (headroom >= mSevereThreshold) {
                return TIER_SEVERE;
            }
            if (headroom < moderateExit) {
                return TIER_NOMINAL;
            }
            return TIER_MODERATE;
        }
        if (headroom >= mSevereThreshold) {
            return TIER_SEVERE;
        }
        if (headroom >= mModerateThreshold) {
            return TIER_MODERATE;
        }
        return TIER_NOMINAL;
    }

    static boolean isValidHeadroom(final float value) {
        return isFinite(value) && value >= 0f;
    }

    private static boolean isFinite(final float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }

    private static float clamp(final float value, final float min, final float max) {
        return Math.max(min, Math.min(max, value));
    }
}
