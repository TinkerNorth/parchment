// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

final class BenchmarkRecord {
    static final int SCHEMA_VERSION = 1;

    final String mEnvironment;
    final String mDeviceModel;
    final int mSdkInt;
    final int mTargetSdk;
    final Double mRefreshRateHz;
    final Double mAnimationScale;
    final String mThermalStatus;
    final String mMotionMode;
    final String mRunKind;
    final int mIteration;
    final int mOrderIndex;
    final String mArtifactTrack;
    final String mEngine;
    final String mWorkload;
    final String mContentProfile;
    final String mLayoutDirection;
    final double mFontScale;
    final int mCacheSize;
    final int mPrefetchCount;
    final int mScrollDistancePx;

    final Double mP50Ms;
    final Double mP95Ms;
    final Double mP99Ms;
    final Integer mOverrunCount;
    final Integer mDroppedFrames;
    final double mInputToVisibleMs;
    final double mTimeToSettleMs;

    final Double mHostStepP50Ms;
    final Double mHostStepP95Ms;
    final Double mHostStepP99Ms;
    final Double mHostElapsedMs;

    final int mCreates;
    final int mBinds;
    final int mMeasures;
    final int mLayouts;
    final int mInvalidations;
    final long mHeapUsedBytes;
    final Long mAllocatedBytes;
    final Integer mAllocations;
    final Long mPssKb;

    final boolean mGeometryParity;
    final boolean mFocusParity;
    final boolean mAccessibilityParity;
    final boolean mSettled;

    final Map<String, Object> mCapabilities;

    private BenchmarkRecord(final Builder builder) {
        mEnvironment = builder.mEnvironment;
        mDeviceModel = builder.mDeviceModel;
        mSdkInt = builder.mSdkInt;
        mTargetSdk = builder.mTargetSdk;
        mRefreshRateHz = builder.mRefreshRateHz;
        mAnimationScale = builder.mAnimationScale;
        mThermalStatus = builder.mThermalStatus;
        mMotionMode = builder.mMotionMode;
        mRunKind = builder.mRunKind;
        mIteration = builder.mIteration;
        mOrderIndex = builder.mOrderIndex;
        mArtifactTrack = builder.mArtifactTrack;
        mEngine = builder.mEngine;
        mWorkload = builder.mWorkload;
        mContentProfile = builder.mContentProfile;
        mLayoutDirection = builder.mLayoutDirection;
        mFontScale = builder.mFontScale;
        mCacheSize = builder.mCacheSize;
        mPrefetchCount = builder.mPrefetchCount;
        mScrollDistancePx = builder.mScrollDistancePx;
        mP50Ms = builder.mP50Ms;
        mP95Ms = builder.mP95Ms;
        mP99Ms = builder.mP99Ms;
        mOverrunCount = builder.mOverrunCount;
        mDroppedFrames = builder.mDroppedFrames;
        mInputToVisibleMs = builder.mInputToVisibleMs;
        mTimeToSettleMs = builder.mTimeToSettleMs;
        mHostStepP50Ms = builder.mHostStepP50Ms;
        mHostStepP95Ms = builder.mHostStepP95Ms;
        mHostStepP99Ms = builder.mHostStepP99Ms;
        mHostElapsedMs = builder.mHostElapsedMs;
        mCreates = builder.mCreates;
        mBinds = builder.mBinds;
        mMeasures = builder.mMeasures;
        mLayouts = builder.mLayouts;
        mInvalidations = builder.mInvalidations;
        mHeapUsedBytes = builder.mHeapUsedBytes;
        mAllocatedBytes = builder.mAllocatedBytes;
        mAllocations = builder.mAllocations;
        mPssKb = builder.mPssKb;
        mGeometryParity = builder.mGeometryParity;
        mFocusParity = builder.mFocusParity;
        mAccessibilityParity = builder.mAccessibilityParity;
        mSettled = builder.mSettled;
        mCapabilities = Collections.unmodifiableMap(new LinkedHashMap<>(builder.mCapabilities));
    }

    JSONObject toJson() throws JSONException {
        final JSONObject json = new JSONObject();
        json.put("schemaVersion", SCHEMA_VERSION);
        json.put("environment", mEnvironment);
        json.put("deviceModel", mDeviceModel);
        json.put("sdkInt", mSdkInt);
        json.put("targetSdk", mTargetSdk);
        putNullable(json, "refreshRateHz", mRefreshRateHz);
        putNullable(json, "animationScale", mAnimationScale);
        putNullable(json, "thermalStatus", mThermalStatus);
        json.put("motionMode", mMotionMode);
        json.put("runKind", mRunKind);
        json.put("iteration", mIteration);
        json.put("orderIndex", mOrderIndex);
        json.put("artifactTrack", mArtifactTrack);
        json.put("engine", mEngine);
        json.put("workload", mWorkload);
        json.put("contentProfile", mContentProfile);
        json.put("layoutDirection", mLayoutDirection);
        json.put("fontScale", mFontScale);
        json.put("cacheSize", mCacheSize);
        json.put("prefetchCount", mPrefetchCount);
        json.put("scrollDistancePx", mScrollDistancePx);
        putNullable(json, "p50Ms", mP50Ms);
        putNullable(json, "p95Ms", mP95Ms);
        putNullable(json, "p99Ms", mP99Ms);
        putNullable(json, "overrunCount", mOverrunCount);
        putNullable(json, "droppedFrames", mDroppedFrames);
        json.put("inputToVisibleMs", mInputToVisibleMs);
        json.put("timeToSettleMs", mTimeToSettleMs);
        putNullable(json, "hostStepP50Ms", mHostStepP50Ms);
        putNullable(json, "hostStepP95Ms", mHostStepP95Ms);
        putNullable(json, "hostStepP99Ms", mHostStepP99Ms);
        putNullable(json, "hostElapsedMs", mHostElapsedMs);
        json.put("creates", mCreates);
        json.put("binds", mBinds);
        json.put("measures", mMeasures);
        json.put("layouts", mLayouts);
        json.put("invalidations", mInvalidations);
        json.put("heapUsedBytes", mHeapUsedBytes);
        putNullable(json, "allocatedBytes", mAllocatedBytes);
        putNullable(json, "allocations", mAllocations);
        putNullable(json, "pssKb", mPssKb);
        json.put("geometryParity", mGeometryParity);
        json.put("focusParity", mFocusParity);
        json.put("accessibilityParity", mAccessibilityParity);
        json.put("settled", mSettled);
        final JSONObject caps = new JSONObject();
        for (final Map.Entry<String, Object> entry : mCapabilities.entrySet()) {
            caps.put(entry.getKey(), entry.getValue());
        }
        json.put("capabilities", caps);
        return json;
    }

    private static void putNullable(final JSONObject json, final String key, final Object value)
            throws JSONException {
        if (value == null) {
            json.put(key, JSONObject.NULL);
        } else {
            json.put(key, value);
        }
    }

    static Builder builder(final ReleaseSuiteConfig config) {
        return new Builder(config);
    }

    static final class Builder {
        private final String mRunKind;
        private final int mIteration;
        private final int mOrderIndex;
        private final String mArtifactTrack;
        private final String mEngine;
        private final String mWorkload;
        private final String mContentProfile;
        private final String mLayoutDirection;
        private final double mFontScale;
        private final int mCacheSize;
        private final int mPrefetchCount;
        private String mMotionMode;

        private String mEnvironment = BenchmarkTelemetry.ENV_HOST_JVM;
        private String mDeviceModel = "unknown";
        private int mSdkInt;
        private int mTargetSdk;
        private Double mRefreshRateHz;
        private Double mAnimationScale;
        private String mThermalStatus;
        private int mScrollDistancePx;
        private Double mP50Ms;
        private Double mP95Ms;
        private Double mP99Ms;
        private Integer mOverrunCount;
        private Integer mDroppedFrames;
        private double mInputToVisibleMs;
        private double mTimeToSettleMs;
        private Double mHostStepP50Ms;
        private Double mHostStepP95Ms;
        private Double mHostStepP99Ms;
        private Double mHostElapsedMs;
        private int mCreates;
        private int mBinds;
        private int mMeasures;
        private int mLayouts;
        private int mInvalidations;
        private long mHeapUsedBytes;
        private Long mAllocatedBytes;
        private Integer mAllocations;
        private Long mPssKb;
        private boolean mGeometryParity;
        private boolean mFocusParity;
        private boolean mAccessibilityParity;
        private boolean mSettled;
        private final Map<String, Object> mCapabilities = new LinkedHashMap<>();

        private Builder(final ReleaseSuiteConfig config) {
            mRunKind = config.mRunKind.id();
            mIteration = config.mIteration;
            mOrderIndex = config.mOrderIndex;
            mArtifactTrack = config.artifactTrack();
            mEngine = config.mEngine.id();
            mWorkload = config.mWorkload.id();
            mContentProfile = config.mContentProfile.id();
            mLayoutDirection = config.mDirection.id();
            mFontScale = config.mFontScale;
            mCacheSize = config.mCacheSize;
            mPrefetchCount = config.mPrefetchCount;
            mMotionMode = config.mMotionMode;
        }

        Builder environment(
                final String environment,
                final String deviceModel,
                final int sdkInt,
                final int targetSdk,
                final Double refreshRateHz,
                final Double animationScale,
                final String thermalStatus) {
            mEnvironment = environment;
            mDeviceModel = deviceModel;
            mSdkInt = sdkInt;
            mTargetSdk = targetSdk;
            mRefreshRateHz = refreshRateHz;
            mAnimationScale = animationScale;
            mThermalStatus = thermalStatus;
            return this;
        }

        Builder androidFrameMetrics(
                final Double p50Ms,
                final Double p95Ms,
                final Double p99Ms,
                final Integer overrunCount,
                final Integer droppedFrames) {
            mP50Ms = p50Ms;
            mP95Ms = p95Ms;
            mP99Ms = p99Ms;
            mOverrunCount = overrunCount;
            mDroppedFrames = droppedFrames;
            return this;
        }

        Builder hostStepTimings(
                final Double stepP50Ms,
                final Double stepP95Ms,
                final Double stepP99Ms,
                final Double elapsedMs) {
            mHostStepP50Ms = stepP50Ms;
            mHostStepP95Ms = stepP95Ms;
            mHostStepP99Ms = stepP99Ms;
            mHostElapsedMs = elapsedMs;
            return this;
        }

        Builder latency(final double inputToVisibleMs, final double timeToSettleMs) {
            mInputToVisibleMs = inputToVisibleMs;
            mTimeToSettleMs = timeToSettleMs;
            return this;
        }

        Builder scrollDistancePx(final int scrollDistancePx) {
            mScrollDistancePx = scrollDistancePx;
            return this;
        }

        Builder counters(final SuiteCounters counters) {
            mCreates = counters.mCreates;
            mBinds = counters.mBinds;
            mMeasures = counters.mMeasures;
            mLayouts = counters.mLayouts;
            mInvalidations = counters.mInvalidations;
            return this;
        }

        Builder memory(
                final long heapUsedBytes,
                final Long allocatedBytes,
                final Integer allocations,
                final Long pssKb) {
            mHeapUsedBytes = heapUsedBytes;
            mAllocatedBytes = allocatedBytes;
            mAllocations = allocations;
            mPssKb = pssKb;
            return this;
        }

        Builder parity(
                final boolean geometryParity,
                final boolean focusParity,
                final boolean accessibilityParity,
                final boolean settled) {
            mGeometryParity = geometryParity;
            mFocusParity = focusParity;
            mAccessibilityParity = accessibilityParity;
            mSettled = settled;
            return this;
        }

        Builder capability(final String key, final Object value) {
            mCapabilities.put(key, value);
            return this;
        }

        BenchmarkRecord build() {
            return new BenchmarkRecord(this);
        }
    }
}
