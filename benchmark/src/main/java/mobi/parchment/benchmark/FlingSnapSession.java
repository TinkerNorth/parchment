// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.LinkedHashMap;
import java.util.Map;

final class FlingSnapSession implements SuiteSession {
    private final Context mContext;
    private final FrameLayout mContainer;
    private final ReleaseSuiteConfig mConfig;
    private final SuiteCounters mCounters;
    private final boolean mRtl;
    private final Map<String, Object> mCapabilities = new LinkedHashMap<>();

    private ViewGroup mHost;
    private HorizontalMotionHost.HorizontalWarmup mWarmup;
    private int mVelocity;
    private int mPreviousOffset;
    private int mTotalTravel;
    private int mQuietFrames;
    private int mElapsedFrames;
    private long mMeasureStartNs;
    private long mFirstMoveNs;
    private double mTimeToSettleMs;
    private boolean mFlingStarted;
    private boolean mMeasuring;

    FlingSnapSession(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        mContext = context;
        mContainer = container;
        mConfig = config;
        mCounters = counters;
        mRtl = config.mDirection == ReleaseSuiteConfig.Direction.RTL;
    }

    @Override
    public void prepare() {
        mHost =
                HorizontalMotionHost.mount(
                        mContext,
                        mContainer,
                        mConfig,
                        mCounters,
                        R.layout.suite_horizontal_snap_list,
                        SuiteFixtures.DEFAULT_ITEM_COUNT,
                        SuiteFixtures.CARD_WIDTH_PX,
                        SuiteFixtures.VIEWPORT_WIDTH_PX,
                        HorizontalMotionHost.SnapMode.START,
                        null,
                        mCapabilities);
        mVelocity = SuiteFixtures.matchedFlingVelocity(mContext);
        final boolean warm = mConfig.mRunKind == ReleaseSuiteConfig.RunKind.WARM;
        mWarmup =
                new HorizontalMotionHost.HorizontalWarmup(
                        mHost, mConfig.mEngine, mRtl, SuiteFixtures.CARD_WIDTH_PX, warm);
    }

    @Override
    public boolean isMeasuring() {
        return mMeasuring;
    }

    @Override
    public boolean step() {
        if (!mWarmup.isFinished()) {
            mWarmup.step();
            if (mWarmup.isFinished()) {
                mCounters.reset();
            }
            return true;
        }
        if (!mFlingStarted) {
            mMeasuring = true;
            mMeasureStartNs = System.nanoTime();
            mPreviousOffset =
                    SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
            HorizontalMotionHost.triggerHorizontalFling(mHost, mConfig.mEngine, mVelocity, mRtl);
            mFlingStarted = true;
            return true;
        }
        final int currentOffset =
                SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
        final int delta = currentOffset - mPreviousOffset;
        if (delta != 0) {
            if (mFirstMoveNs == 0L) {
                mFirstMoveNs = System.nanoTime();
            }
            mTotalTravel += Math.abs(delta);
            mQuietFrames = 0;
        } else {
            mQuietFrames++;
        }
        mPreviousOffset = currentOffset;
        mElapsedFrames++;
        final boolean doneQuiet =
                mQuietFrames >= HorizontalMotionHost.SETTLE_QUIET_FRAMES && mTotalTravel > 0;
        if (doneQuiet || mElapsedFrames >= HorizontalMotionHost.MAX_SETTLE_FRAMES) {
            mTimeToSettleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mMeasureStartNs);
            return false;
        }
        return true;
    }

    @Override
    public SuiteFixtures.WorkloadOutcome finish() {
        final int endOffset =
                SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
        final boolean snappedOnBoundary = endOffset % SuiteFixtures.CARD_WIDTH_PX == 0;
        final boolean settled =
                mQuietFrames >= HorizontalMotionHost.SETTLE_QUIET_FRAMES && snappedOnBoundary;
        final boolean geometryValid =
                SuiteFixtures.verifyHorizontalListGeometry(
                        mHost,
                        SuiteFixtures.CARD_WIDTH_PX,
                        SuiteFixtures.CARD_HEIGHT_PX,
                        SuiteFixtures.DEFAULT_ITEM_COUNT,
                        mRtl);
        final boolean geometryOk =
                mTotalTravel >= SuiteFixtures.CARD_WIDTH_PX && snappedOnBoundary && geometryValid;
        final boolean focusOk = SuiteFixtures.verifyFocusParity(mHost);
        final boolean accessibilityOk =
                SuiteFixtures.verifyAccessibilityParity(mHost, mConfig.mFontScale, false);
        final double inputToVisibleMs =
                mFirstMoveNs == 0L
                        ? 0.0
                        : BenchmarkTelemetry.nanosToMs(mFirstMoveNs - mMeasureStartNs);
        mCapabilities.put("flingVelocityPxPerSec", mVelocity);
        mCapabilities.put("settledOffsetPx", endOffset);
        return new SuiteFixtures.WorkloadOutcome(
                mTotalTravel,
                inputToVisibleMs,
                mTimeToSettleMs,
                geometryOk,
                focusOk,
                accessibilityOk,
                settled,
                mCapabilities);
    }
}
