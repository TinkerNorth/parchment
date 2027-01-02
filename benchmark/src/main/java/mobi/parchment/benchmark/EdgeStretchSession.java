// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.LinkedHashMap;
import java.util.Map;

final class EdgeStretchSession implements SuiteSession {
    private static final int EDGE_PULL_STEPS = 12;
    private static final int EDGE_PULL_STEP_PX = 8;

    private static final int STAGE_WARMUP = 0;
    private static final int STAGE_DOWN = 1;
    private static final int STAGE_CROSS_SLOP = 2;
    private static final int STAGE_PULL = 3;
    private static final int STAGE_SETTLE = 4;

    private final Context mContext;
    private final FrameLayout mContainer;
    private final ReleaseSuiteConfig mConfig;
    private final SuiteCounters mCounters;
    private final boolean mRtl;
    private final int mOutwardSign;
    private final EdgeStretchTracker mTracker = new EdgeStretchTracker();
    private final Map<String, Object> mCapabilities = new LinkedHashMap<>();

    private ViewGroup mHost;
    private HorizontalMotionHost.HorizontalWarmup mWarmup;
    private int mStage = STAGE_WARMUP;
    private int mSlop;
    private long mDownMs;
    private float mCurrentX;
    private int mPullStep;
    private int mQuietFrames;
    private int mPreviousOffset;
    private long mMeasureStartNs;
    private long mPullStartNs;
    private double mInputToVisibleMs;
    private double mTimeToSettleMs;
    private boolean mMeasuring;
    private boolean mSettled;

    EdgeStretchSession(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        mContext = context;
        mContainer = container;
        mConfig = config;
        mCounters = counters;
        mRtl = config.mDirection == ReleaseSuiteConfig.Direction.RTL;
        mOutwardSign = mRtl ? -1 : 1;
    }

    @Override
    public void prepare() {
        mHost =
                HorizontalMotionHost.mount(
                        mContext,
                        mContainer,
                        mConfig,
                        mCounters,
                        R.layout.suite_horizontal_list,
                        SuiteFixtures.DEFAULT_ITEM_COUNT,
                        SuiteFixtures.CARD_WIDTH_PX,
                        SuiteFixtures.VIEWPORT_WIDTH_PX,
                        HorizontalMotionHost.SnapMode.NONE,
                        mTracker,
                        mCapabilities);
        mHost.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        mSlop = ViewConfiguration.get(mContext).getScaledTouchSlop();
        final boolean warm = mConfig.mRunKind == ReleaseSuiteConfig.RunKind.WARM;
        mWarmup =
                new HorizontalMotionHost.HorizontalWarmup(
                        mHost, mConfig.mEngine, mRtl, SuiteFixtures.CARD_WIDTH_PX, warm);
        if (!warm) {
            mStage = STAGE_DOWN;
        }
    }

    @Override
    public boolean isMeasuring() {
        return mMeasuring;
    }

    @Override
    public boolean step() {
        if (mStage == STAGE_WARMUP) {
            mWarmup.step();
            if (mWarmup.isFinished()) {
                mCounters.reset();
                mTracker.resetCounts();
                mStage = STAGE_DOWN;
            }
            return true;
        }
        if (mStage == STAGE_DOWN) {
            mMeasuring = true;
            mMeasureStartNs = System.nanoTime();
            mDownMs = SuiteFixtures.uptimeMillis();
            mCurrentX =
                    mRtl
                            ? HorizontalMotionHost.LTR_DRAG_START_X
                            : HorizontalMotionHost.RTL_DRAG_START_X;
            SuiteFixtures.dispatchTouch(
                    mHost,
                    mDownMs,
                    mDownMs,
                    MotionEvent.ACTION_DOWN,
                    mCurrentX,
                    HorizontalMotionHost.CENTER_Y);
            mStage = STAGE_CROSS_SLOP;
            return true;
        }
        if (mStage == STAGE_CROSS_SLOP) {
            mCurrentX += mOutwardSign * (mSlop + EDGE_PULL_STEP_PX);
            mPullStartNs = System.nanoTime();
            final long nowMs = SuiteFixtures.uptimeMillis();
            SuiteFixtures.dispatchTouch(
                    mHost,
                    mDownMs,
                    nowMs,
                    MotionEvent.ACTION_MOVE,
                    mCurrentX,
                    HorizontalMotionHost.CENTER_Y);
            mStage = STAGE_PULL;
            return true;
        }
        if (mStage == STAGE_PULL) {
            if (mPullStep == 0) {
                mInputToVisibleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mPullStartNs);
            }
            final long nowMs = SuiteFixtures.uptimeMillis();
            if (mPullStep < EDGE_PULL_STEPS) {
                mCurrentX += mOutwardSign * EDGE_PULL_STEP_PX;
                SuiteFixtures.dispatchTouch(
                        mHost,
                        mDownMs,
                        nowMs,
                        MotionEvent.ACTION_MOVE,
                        mCurrentX,
                        HorizontalMotionHost.CENTER_Y);
                mPullStep++;
                return true;
            }
            SuiteFixtures.dispatchTouch(
                    mHost,
                    mDownMs,
                    nowMs,
                    MotionEvent.ACTION_UP,
                    mCurrentX,
                    HorizontalMotionHost.CENTER_Y);
            mPreviousOffset =
                    SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
            mStage = STAGE_SETTLE;
            return true;
        }
        final int currentOffset =
                SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
        if (currentOffset == mPreviousOffset) {
            mQuietFrames++;
        } else {
            mQuietFrames = 0;
        }
        mPreviousOffset = currentOffset;
        if (mQuietFrames >= HorizontalMotionHost.SETTLE_QUIET_FRAMES) {
            mSettled = true;
            mTimeToSettleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mMeasureStartNs);
            return false;
        }
        return true;
    }

    @Override
    public SuiteFixtures.WorkloadOutcome finish() {
        final int endOffset =
                SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
        final boolean stretchEngaged =
                !mTracker.isSupported()
                        || (mTracker.firstPullAtStart()
                                && mTracker.releaseCount() > 0
                                && mTracker.maxPullDistance() > 0f);
        final boolean geometryValid =
                SuiteFixtures.verifyHorizontalListGeometry(
                        mHost,
                        SuiteFixtures.CARD_WIDTH_PX,
                        SuiteFixtures.CARD_HEIGHT_PX,
                        SuiteFixtures.DEFAULT_ITEM_COUNT,
                        mRtl);
        final boolean geometryOk = endOffset == 0 && stretchEngaged && geometryValid;
        final boolean focusOk = SuiteFixtures.verifyFocusParity(mHost);
        final boolean accessibilityOk =
                SuiteFixtures.verifyAccessibilityParity(mHost, mConfig.mFontScale, false);
        mCapabilities.put("edgeStretchSupported", mTracker.isSupported());
        mCapabilities.put("edgePullCount", mTracker.pullCount());
        mCapabilities.put("edgeReleaseCount", mTracker.releaseCount());
        mCapabilities.put("maxEdgePullDistance", (double) mTracker.maxPullDistance());
        return new SuiteFixtures.WorkloadOutcome(
                0,
                mInputToVisibleMs,
                mTimeToSettleMs,
                geometryOk,
                focusOk,
                accessibilityOk,
                mSettled,
                mCapabilities);
    }
}
