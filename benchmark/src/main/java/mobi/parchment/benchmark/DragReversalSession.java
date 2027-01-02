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

final class DragReversalSession implements SuiteSession {
    private static final int DRAG_LEG_STEPS = 16;
    private static final int DRAG_STEP_PX = 6;

    private static final int STAGE_WARMUP = 0;
    private static final int STAGE_DOWN = 1;
    private static final int STAGE_CROSS_SLOP = 2;
    private static final int STAGE_ALIGN_PRIME = 3;
    private static final int STAGE_MOVE = 4;
    private static final int STAGE_HOLD = 5;
    private static final int STAGE_SETTLE = 6;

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
    private int mSlop;
    private long mDownMs;
    private float mCurrentX;
    private int mInitialOffset;
    private int mBaseOffset;
    private int mPreviousOffset;
    private int mTotalTravel;
    private int mOffsetAtTurn;
    private int mMoveStep;
    private int mHoldStep;
    private int mQuietFrames;
    private int mSettleFrames;
    private long mMeasureStartNs;
    private long mInputDispatchNs;
    private double mInputToVisibleMs;
    private double mTimeToSettleMs;
    private boolean mMeasuring;
    private boolean mSettled;

    DragReversalSession(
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
                        R.layout.suite_horizontal_list,
                        SuiteFixtures.DEFAULT_ITEM_COUNT,
                        SuiteFixtures.CARD_WIDTH_PX,
                        SuiteFixtures.VIEWPORT_WIDTH_PX,
                        HorizontalMotionHost.SnapMode.NONE,
                        null,
                        mCapabilities);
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
                mStage = STAGE_DOWN;
            }
            return true;
        }
        if (mStage == STAGE_DOWN) {
            beginDrag();
            return true;
        }
        if (mStage == STAGE_CROSS_SLOP) {
            crossTouchSlop();
            return true;
        }
        if (mStage == STAGE_ALIGN_PRIME) {
            alignAfterPrime();
            return true;
        }
        if (mStage == STAGE_MOVE) {
            advanceMoveStep();
            return true;
        }
        if (mStage == STAGE_HOLD) {
            advanceHoldStep();
            return true;
        }
        return advanceSettleStep();
    }

    private void beginDrag() {
        mMeasuring = true;
        mMeasureStartNs = System.nanoTime();
        mDownMs = SuiteFixtures.uptimeMillis();
        mCurrentX =
                mRtl
                        ? HorizontalMotionHost.RTL_DRAG_START_X
                        : HorizontalMotionHost.LTR_DRAG_START_X;
        mInitialOffset =
                SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
        SuiteFixtures.dispatchTouch(
                mHost,
                mDownMs,
                mDownMs,
                MotionEvent.ACTION_DOWN,
                mCurrentX,
                HorizontalMotionHost.CENTER_Y);
        mStage = STAGE_CROSS_SLOP;
    }

    private void crossTouchSlop() {
        mCurrentX += mForwardSign * (mSlop + DRAG_STEP_PX);
        mInputDispatchNs = System.nanoTime();
        final long nowMs = SuiteFixtures.uptimeMillis();
        SuiteFixtures.dispatchTouch(
                mHost,
                mDownMs,
                nowMs,
                MotionEvent.ACTION_MOVE,
                mCurrentX,
                HorizontalMotionHost.CENTER_Y);
        mStage = STAGE_ALIGN_PRIME;
    }

    private void alignAfterPrime() {
        mInputToVisibleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mInputDispatchNs);
        final int primedOffset =
                SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
        final int primeDelta = primedOffset - mInitialOffset;
        if (primeDelta > 0) {
            mCurrentX -= mForwardSign * primeDelta;
            final long nowMs = SuiteFixtures.uptimeMillis();
            SuiteFixtures.dispatchTouch(
                    mHost,
                    mDownMs,
                    nowMs,
                    MotionEvent.ACTION_MOVE,
                    mCurrentX,
                    HorizontalMotionHost.CENTER_Y);
        }
        mStage = STAGE_MOVE;
    }

    private void advanceMoveStep() {
        final int currentBefore =
                SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
        if (mMoveStep == 0) {
            mBaseOffset = currentBefore;
            mPreviousOffset = currentBefore;
        } else {
            mTotalTravel += Math.abs(currentBefore - mPreviousOffset);
            mPreviousOffset = currentBefore;
            if (mMoveStep == DRAG_LEG_STEPS) {
                mOffsetAtTurn = currentBefore;
            }
        }
        final int totalMoves = DRAG_LEG_STEPS * 2;
        if (mMoveStep < totalMoves) {
            final int directionSign = mMoveStep < DRAG_LEG_STEPS ? mForwardSign : -mForwardSign;
            mCurrentX += directionSign * DRAG_STEP_PX;
            final long nowMs = SuiteFixtures.uptimeMillis();
            SuiteFixtures.dispatchTouch(
                    mHost,
                    mDownMs,
                    nowMs,
                    MotionEvent.ACTION_MOVE,
                    mCurrentX,
                    HorizontalMotionHost.CENTER_Y);
            mMoveStep++;
            return;
        }
        mStage = STAGE_HOLD;
    }

    private void advanceHoldStep() {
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

    private boolean advanceSettleStep() {
        final int currentOffset =
                SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
        final int delta = currentOffset - mPreviousOffset;
        mTotalTravel += Math.abs(delta);
        mPreviousOffset = currentOffset;
        if (delta == 0) {
            mQuietFrames++;
        } else {
            mQuietFrames = 0;
        }
        mSettleFrames++;
        if (mQuietFrames >= HorizontalMotionHost.SETTLE_QUIET_FRAMES
                || mSettleFrames >= HorizontalMotionHost.MAX_SETTLE_FRAMES) {
            mSettled = mQuietFrames >= HorizontalMotionHost.SETTLE_QUIET_FRAMES;
            mTimeToSettleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mMeasureStartNs);
            return false;
        }
        return true;
    }

    @Override
    public SuiteFixtures.WorkloadOutcome finish() {
        final int endOffset =
                SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
        final int expectedLeg = DRAG_LEG_STEPS * DRAG_STEP_PX;
        final boolean motionMatched =
                mOffsetAtTurn == mBaseOffset + expectedLeg
                        && endOffset == mBaseOffset
                        && mTotalTravel == expectedLeg * 2;
        final boolean geometryValid =
                SuiteFixtures.verifyHorizontalListGeometry(
                        mHost,
                        SuiteFixtures.CARD_WIDTH_PX,
                        SuiteFixtures.CARD_HEIGHT_PX,
                        SuiteFixtures.DEFAULT_ITEM_COUNT,
                        mRtl);
        final boolean geometryOk = motionMatched && geometryValid;
        final boolean focusOk = SuiteFixtures.verifyFocusParity(mHost);
        final boolean accessibilityOk =
                SuiteFixtures.verifyAccessibilityParity(mHost, mConfig.mFontScale, false);
        return new SuiteFixtures.WorkloadOutcome(
                mTotalTravel,
                mInputToVisibleMs,
                mTimeToSettleMs,
                geometryOk,
                focusOk,
                accessibilityOk,
                mSettled,
                mCapabilities);
    }
}
