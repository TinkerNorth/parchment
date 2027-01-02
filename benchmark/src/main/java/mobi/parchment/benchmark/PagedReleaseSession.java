// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.LinkedHashMap;
import java.util.Map;

final class PagedReleaseSession implements SuiteSession {
    private static final int PAGE_COUNT = 48;
    private static final int PAGE_DRAG_STEPS = 12;
    private static final int PAGE_DRAG_STEP_PX = 12;
    private static final float PAGE_FORWARD_START_X = 220f;
    private static final float PAGE_BACKWARD_START_X = 20f;

    private static final int STAGE_WARMUP = 0;
    private static final int STAGE_DOWN = 1;
    private static final int STAGE_CROSS_SLOP = 2;
    private static final int STAGE_DRAG = 3;
    private static final int STAGE_HOLD = 4;
    private static final int STAGE_SETTLE = 5;

    private final Context mContext;
    private final FrameLayout mContainer;
    private final ReleaseSuiteConfig mConfig;
    private final SuiteCounters mCounters;
    private final boolean mRtl;
    private final int mForwardSign;
    private final Map<String, Object> mCapabilities = new LinkedHashMap<>();

    private ViewGroup mHost;
    private HorizontalMotionHost.HorizontalWarmup mWarmup;
    private int mStage = STAGE_WARMUP;
    private int mLegIndex;
    private int mSlop;
    private long mDownMs;
    private float mCurrentX;
    private int mDragStep;
    private int mHoldStep;
    private int mQuietFrames;
    private int mSettleFrames;
    private int mPreviousOffset;
    private int mTotalTravel;
    private int mAfterForwardOffset = -1;
    private int mAfterReturnOffset = -1;
    private boolean mForwardSettled;
    private boolean mReturnSettled;
    private long mMeasureStartNs;
    private long mInputDispatchNs;
    private double mInputToVisibleMs;
    private double mTimeToSettleMs;
    private boolean mMeasuring;

    PagedReleaseSession(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        mContext = context;
        mContainer = container;
        mConfig = config;
        mCounters = counters;
        mRtl = config.mDirection == ReleaseSuiteConfig.Direction.RTL;
        mForwardSign = mRtl ? 1 : -1;
    }

    @Override
    public void prepare() {
        mHost =
                HorizontalMotionHost.mount(
                        mContext,
                        mContainer,
                        mConfig,
                        mCounters,
                        R.layout.suite_horizontal_pager,
                        PAGE_COUNT,
                        SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX,
                        SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX,
                        HorizontalMotionHost.SnapMode.PAGER,
                        null,
                        mCapabilities);
        mSlop = ViewConfiguration.get(mContext).getScaledTouchSlop();
        final boolean warm = mConfig.mRunKind == ReleaseSuiteConfig.RunKind.WARM;
        mWarmup =
                new HorizontalMotionHost.HorizontalWarmup(
                        mHost, mConfig.mEngine, mRtl, SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX, warm);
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
                mStage = STAGE_DOWN;
            }
            return true;
        }
        final int directionSign = mLegIndex == 0 ? mForwardSign : -mForwardSign;
        if (mStage == STAGE_DOWN) {
            startPageLeg(directionSign);
            return true;
        }
        if (mStage == STAGE_CROSS_SLOP) {
            crossPageSlop(directionSign);
            return true;
        }
        if (mStage == STAGE_DRAG) {
            advancePageDrag(directionSign);
            return true;
        }
        if (mStage == STAGE_HOLD) {
            advancePageHold();
            return true;
        }
        return advancePageSettle();
    }

    private void startPageLeg(final int directionSign) {
        if (!mMeasuring) {
            mMeasuring = true;
            mMeasureStartNs = System.nanoTime();
        }
        mDownMs = SuiteFixtures.uptimeMillis();
        mCurrentX = directionSign < 0 ? PAGE_FORWARD_START_X : PAGE_BACKWARD_START_X;
        mPreviousOffset =
                SuiteFixtures.horizontalLogicalOffset(
                        mHost, SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX, mRtl);
        mDragStep = 0;
        mHoldStep = 0;
        mQuietFrames = 0;
        mSettleFrames = 0;
        SuiteFixtures.dispatchTouch(
                mHost,
                mDownMs,
                mDownMs,
                MotionEvent.ACTION_DOWN,
                mCurrentX,
                HorizontalMotionHost.CENTER_Y);
        mStage = STAGE_CROSS_SLOP;
    }

    private void crossPageSlop(final int directionSign) {
        mCurrentX += directionSign * (mSlop + PAGE_DRAG_STEP_PX);
        if (mLegIndex == 0) {
            mInputDispatchNs = System.nanoTime();
        }
        final long nowMs = SuiteFixtures.uptimeMillis();
        SuiteFixtures.dispatchTouch(
                mHost,
                mDownMs,
                nowMs,
                MotionEvent.ACTION_MOVE,
                mCurrentX,
                HorizontalMotionHost.CENTER_Y);
        mStage = STAGE_DRAG;
    }

    private void advancePageDrag(final int directionSign) {
        final int currentOffset =
                SuiteFixtures.horizontalLogicalOffset(
                        mHost, SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX, mRtl);
        if (mLegIndex == 0 && mDragStep == 0) {
            mInputToVisibleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mInputDispatchNs);
        }
        mTotalTravel += Math.abs(currentOffset - mPreviousOffset);
        mPreviousOffset = currentOffset;
        if (mDragStep < PAGE_DRAG_STEPS) {
            mCurrentX += directionSign * PAGE_DRAG_STEP_PX;
            final long nowMs = SuiteFixtures.uptimeMillis();
            SuiteFixtures.dispatchTouch(
                    mHost,
                    mDownMs,
                    nowMs,
                    MotionEvent.ACTION_MOVE,
                    mCurrentX,
                    HorizontalMotionHost.CENTER_Y);
            mDragStep++;
            return;
        }
        mStage = STAGE_HOLD;
    }

    private void advancePageHold() {
        final long nowMs = SuiteFixtures.uptimeMillis();
        if (mHoldStep < HorizontalMotionHost.HOLD_FRAMES) {
            SuiteFixtures.dispatchTouch(
                    mHost,
                    mDownMs,
                    nowMs,
                    MotionEvent.ACTION_MOVE,
                    mCurrentX,
                    HorizontalMotionHost.CENTER_Y);
            mHoldStep++;
            return;
        }
        SuiteFixtures.dispatchTouch(
                mHost,
                mDownMs,
                nowMs,
                MotionEvent.ACTION_UP,
                mCurrentX,
                HorizontalMotionHost.CENTER_Y);
        mStage = STAGE_SETTLE;
    }

    private boolean advancePageSettle() {
        final int currentOffset =
                SuiteFixtures.horizontalLogicalOffset(
                        mHost, SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX, mRtl);
        final int delta = currentOffset - mPreviousOffset;
        mTotalTravel += Math.abs(delta);
        mPreviousOffset = currentOffset;
        if (delta == 0) {
            mQuietFrames++;
        } else {
            mQuietFrames = 0;
        }
        mSettleFrames++;
        final boolean legComplete =
                mQuietFrames >= HorizontalMotionHost.SETTLE_QUIET_FRAMES
                        || mSettleFrames >= HorizontalMotionHost.MAX_SETTLE_FRAMES;
        if (!legComplete) {
            return true;
        }
        final boolean onBoundary = currentOffset % SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX == 0;
        final boolean legSettled =
                mQuietFrames >= HorizontalMotionHost.SETTLE_QUIET_FRAMES && onBoundary;
        if (mLegIndex == 0) {
            mAfterForwardOffset = currentOffset;
            mForwardSettled = legSettled;
            mLegIndex = 1;
            mStage = STAGE_DOWN;
            return true;
        }
        mAfterReturnOffset = currentOffset;
        mReturnSettled = legSettled;
        mTimeToSettleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mMeasureStartNs);
        return false;
    }

    @Override
    public SuiteFixtures.WorkloadOutcome finish() {
        final boolean settled = mForwardSettled && mReturnSettled;
        final boolean landedPagesCorrectly =
                mAfterForwardOffset == SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX
                        && mAfterReturnOffset == 0;
        final boolean geometryValid =
                SuiteFixtures.verifyHorizontalListGeometry(
                        mHost,
                        SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX,
                        SuiteFixtures.CARD_HEIGHT_PX,
                        PAGE_COUNT,
                        mRtl);
        final boolean geometryOk = landedPagesCorrectly && geometryValid;
        final boolean focusOk = SuiteFixtures.verifyFocusParity(mHost);
        final boolean accessibilityOk =
                SuiteFixtures.verifyAccessibilityParity(mHost, mConfig.mFontScale, false);
        mCapabilities.put("pageAfterForwardOffsetPx", mAfterForwardOffset);
        mCapabilities.put("pageAfterReturnOffsetPx", mAfterReturnOffset);
        return new SuiteFixtures.WorkloadOutcome(
                mTotalTravel,
                mInputToVisibleMs,
                mTimeToSettleMs,
                geometryOk,
                focusOk,
                accessibilityOk,
                settled,
                mCapabilities);
    }
}
