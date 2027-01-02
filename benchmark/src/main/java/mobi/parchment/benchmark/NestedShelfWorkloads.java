// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.LinkedHashMap;
import java.util.Map;

final class NestedShelfWorkloads {
    static final int SHELF_COUNT = 12;
    static final int ITEMS_PER_SHELF = 40;
    static final int SHELF_VIEWPORT_WIDTH_PX = 320;
    static final int SHELF_VIEWPORT_HEIGHT_PX = 360;
    static final int SHELF_HEIGHT_PX = 128;
    static final int SHELF_CARD_WIDTH_PX = 64;
    private static final int SHELF_ZERO_INDEX = 0;
    private static final int SHELF_ONE_INDEX = 1;
    private static final int SHELF_SIX_INDEX = 6;
    private static final int SHELF_ZERO_TARGET_PX = 320;
    private static final int SHELF_ONE_TARGET_PX = 512;
    private static final int SHELF_SIX_TARGET_PX = 256;
    private static final int OUTER_SCROLL_STEPS = 8;
    private static final int OUTER_STEP_PX = 80;
    private static final int OUTER_WARMUP_DELTA_PX = OUTER_STEP_PX * 2;

    private NestedShelfWorkloads() {}

    static SuiteSession createNestedCarousels(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        return new NestedCarouselsSession(context, container, config, counters);
    }

    static int measureOuterShelfOffsetPx(final ViewGroup outerHost) {
        final int hostHeight = outerHost.getHeight();
        View topShelf = null;
        for (int index = 0; index < outerHost.getChildCount(); index++) {
            final View child = outerHost.getChildAt(index);
            final boolean visible = child.getBottom() > 0 && child.getTop() < hostHeight;
            if (!visible) {
                continue;
            }
            if (topShelf == null || child.getTop() < topShelf.getTop()) {
                topShelf = child;
            }
        }
        if (topShelf == null) {
            return 0;
        }
        final Object tag = topShelf.getTag();
        if (!(tag instanceof Integer)) {
            return 0;
        }
        final int shelfIndex = ((Integer) tag).intValue();
        return shelfIndex * SHELF_HEIGHT_PX - topShelf.getTop();
    }

    interface NestedRig {
        void mount();

        void syncLayout();

        void scrollOuterVertical(int deltaPx);

        void releaseOuter();

        void scrollShelfHorizontal(int shelfIndex, int deltaPx);

        boolean releaseShelf(int shelfIndex);

        int outerVerticalOffset();

        int shelfHorizontalOffset(int shelfIndex);

        ViewGroup outerHost();

        ViewGroup visibleShelfView(int shelfIndex);
    }

    private static final class NestedCarouselsSession implements SuiteSession {
        private static final int STAGE_MOUNT_SETTLE = 0;
        private static final int STAGE_WARMUP = 1;
        private static final int STAGE_START_MEASURE = 2;
        private static final int STAGE_AFTER_SHELF_ZERO = 3;
        private static final int STAGE_AFTER_SHELF_ONE = 4;
        private static final int STAGE_SCROLL_OUTER_DOWN = 5;
        private static final int STAGE_SCROLL_SHELF_SIX = 6;
        private static final int STAGE_AFTER_SHELF_SIX = 7;
        private static final int STAGE_SCROLL_OUTER_UP = 8;
        private static final int STAGE_FINAL_SETTLE = 9;

        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mRtl;

        private NestedRig mRig;
        private int mStage = STAGE_MOUNT_SETTLE;
        private int mWarmupStep;
        private int mOuterStepsRemaining;
        private int mLastShelfZeroOffset;
        private int mLastShelfOneOffset;
        private int mLastShelfSixOffset;
        private int mLastOuterOffset;
        private int mShelfSixReachedOffsetPx = -1;
        private boolean mReleasedExpectedShelves = true;
        private int mTotalTravelPx;
        private boolean mMeasuring;
        private long mMeasureStartNs;
        private long mFirstVisibleNs;
        private double mTimeToSettleMs;

        NestedCarouselsSession(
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
            mRig = NestedShelfRigs.create(mContext, mContainer, mConfig, mCounters, mRtl);
            mRig.mount();
            mStage = STAGE_MOUNT_SETTLE;
        }

        @Override
        public boolean isMeasuring() {
            return mMeasuring;
        }

        @Override
        public boolean step() {
            if (mStage == STAGE_MOUNT_SETTLE) {
                mRig.syncLayout();
                if (mConfig.mRunKind == ReleaseSuiteConfig.RunKind.WARM) {
                    mStage = STAGE_WARMUP;
                } else {
                    mStage = STAGE_START_MEASURE;
                }
                return true;
            }
            if (mStage == STAGE_WARMUP) {
                return stepWarmup();
            }
            if (mStage == STAGE_START_MEASURE) {
                mMeasuring = true;
                mMeasureStartNs = System.nanoTime();
                mLastShelfZeroOffset = Math.max(0, mRig.shelfHorizontalOffset(SHELF_ZERO_INDEX));
                mRig.scrollShelfHorizontal(SHELF_ZERO_INDEX, SHELF_ZERO_TARGET_PX);
                mStage = STAGE_AFTER_SHELF_ZERO;
                return true;
            }
            if (mStage == STAGE_AFTER_SHELF_ZERO) {
                return stepAfterShelfZero();
            }
            if (mStage == STAGE_AFTER_SHELF_ONE) {
                return stepAfterShelfOne();
            }
            if (mStage == STAGE_SCROLL_OUTER_DOWN) {
                return stepScrollOuterDown();
            }
            if (mStage == STAGE_SCROLL_SHELF_SIX) {
                return stepScrollShelfSix();
            }
            if (mStage == STAGE_AFTER_SHELF_SIX) {
                return stepAfterShelfSix();
            }
            if (mStage == STAGE_SCROLL_OUTER_UP) {
                return stepScrollOuterUp();
            }
            mRig.syncLayout();
            recordOuterTravel();
            mTimeToSettleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mMeasureStartNs);
            return false;
        }

        private boolean stepWarmup() {
            if (mWarmupStep == 0) {
                mRig.scrollOuterVertical(OUTER_WARMUP_DELTA_PX);
            } else if (mWarmupStep == 1) {
                mRig.syncLayout();
                mRig.scrollOuterVertical(-OUTER_WARMUP_DELTA_PX);
            } else {
                mRig.releaseOuter();
                mRig.syncLayout();
                mCounters.reset();
                mStage = STAGE_START_MEASURE;
            }
            mWarmupStep++;
            return true;
        }

        private boolean stepAfterShelfZero() {
            mReleasedExpectedShelves &= mRig.releaseShelf(SHELF_ZERO_INDEX);
            final int shelfZeroNow = mRig.shelfHorizontalOffset(SHELF_ZERO_INDEX);
            if (shelfZeroNow >= 0) {
                mTotalTravelPx += Math.abs(shelfZeroNow - mLastShelfZeroOffset);
            }
            mFirstVisibleNs = System.nanoTime();
            mLastShelfOneOffset = Math.max(0, mRig.shelfHorizontalOffset(SHELF_ONE_INDEX));
            mRig.scrollShelfHorizontal(SHELF_ONE_INDEX, SHELF_ONE_TARGET_PX);
            mStage = STAGE_AFTER_SHELF_ONE;
            return true;
        }

        private boolean stepAfterShelfOne() {
            mReleasedExpectedShelves &= mRig.releaseShelf(SHELF_ONE_INDEX);
            final int shelfOneNow = mRig.shelfHorizontalOffset(SHELF_ONE_INDEX);
            if (shelfOneNow >= 0) {
                mTotalTravelPx += Math.abs(shelfOneNow - mLastShelfOneOffset);
            }
            mLastOuterOffset = mRig.outerVerticalOffset();
            mOuterStepsRemaining = OUTER_SCROLL_STEPS - 1;
            mRig.scrollOuterVertical(OUTER_STEP_PX);
            mStage = STAGE_SCROLL_OUTER_DOWN;
            return true;
        }

        private boolean stepScrollOuterDown() {
            mRig.syncLayout();
            recordOuterTravel();
            if (mOuterStepsRemaining > 0) {
                mRig.scrollOuterVertical(OUTER_STEP_PX);
                mOuterStepsRemaining--;
                return true;
            }
            mRig.releaseOuter();
            mRig.syncLayout();
            mStage = STAGE_SCROLL_SHELF_SIX;
            return true;
        }

        private boolean stepScrollShelfSix() {
            mRig.syncLayout();
            mLastShelfSixOffset = Math.max(0, mRig.shelfHorizontalOffset(SHELF_SIX_INDEX));
            mRig.scrollShelfHorizontal(SHELF_SIX_INDEX, SHELF_SIX_TARGET_PX);
            mStage = STAGE_AFTER_SHELF_SIX;
            return true;
        }

        private boolean stepAfterShelfSix() {
            mReleasedExpectedShelves &= mRig.releaseShelf(SHELF_SIX_INDEX);
            mShelfSixReachedOffsetPx = mRig.shelfHorizontalOffset(SHELF_SIX_INDEX);
            if (mShelfSixReachedOffsetPx >= 0) {
                mTotalTravelPx += Math.abs(mShelfSixReachedOffsetPx - mLastShelfSixOffset);
            }
            mLastOuterOffset = mRig.outerVerticalOffset();
            mOuterStepsRemaining = OUTER_SCROLL_STEPS - 1;
            mRig.scrollOuterVertical(-OUTER_STEP_PX);
            mStage = STAGE_SCROLL_OUTER_UP;
            return true;
        }

        private boolean stepScrollOuterUp() {
            mRig.syncLayout();
            recordOuterTravel();
            if (mOuterStepsRemaining > 0) {
                mRig.scrollOuterVertical(-OUTER_STEP_PX);
                mOuterStepsRemaining--;
                return true;
            }
            mRig.releaseOuter();
            mRig.syncLayout();
            mStage = STAGE_FINAL_SETTLE;
            return true;
        }

        private void recordOuterTravel() {
            final int currentOffset = mRig.outerVerticalOffset();
            mTotalTravelPx += Math.abs(currentOffset - mLastOuterOffset);
            mLastOuterOffset = currentOffset;
        }

        @Override
        public SuiteFixtures.WorkloadOutcome finish() {
            final double inputToVisibleMs =
                    mFirstVisibleNs == 0L
                            ? 0.0
                            : BenchmarkTelemetry.nanosToMs(mFirstVisibleNs - mMeasureStartNs);
            final int shelfZeroOffset = mRig.shelfHorizontalOffset(SHELF_ZERO_INDEX);
            final int shelfOneOffset = mRig.shelfHorizontalOffset(SHELF_ONE_INDEX);
            final boolean retainedZero = shelfZeroOffset == SHELF_ZERO_TARGET_PX;
            final boolean retainedOne = shelfOneOffset == SHELF_ONE_TARGET_PX;
            final boolean shelfSixReached = mShelfSixReachedOffsetPx == SHELF_SIX_TARGET_PX;
            final ViewGroup shelfZeroView = mRig.visibleShelfView(SHELF_ZERO_INDEX);
            final boolean shelfGeometryOk =
                    mReleasedExpectedShelves
                            && retainedZero
                            && retainedOne
                            && shelfSixReached
                            && shelfZeroView != null
                            && SuiteFixtures.verifyHorizontalListGeometry(
                                    shelfZeroView,
                                    SHELF_CARD_WIDTH_PX,
                                    SHELF_HEIGHT_PX,
                                    ITEMS_PER_SHELF,
                                    mRtl);
            final boolean focusOk =
                    shelfZeroView != null && SuiteFixtures.verifyFocusParity(shelfZeroView);
            final boolean accessibilityOk =
                    shelfZeroView != null
                            && SuiteFixtures.verifyAccessibilityParity(
                                    shelfZeroView, mConfig.mFontScale, false);
            final boolean settled =
                    retainedZero
                            && retainedOne
                            && shelfSixReached
                            && !mRig.outerHost().isLayoutRequested();
            final Map<String, Object> capabilities = new LinkedHashMap<>();
            capabilities.put(
                    "shelfStateStoreSupported",
                    mConfig.mEngine == ReleaseSuiteConfig.Engine.RECYCLER
                            || ReleaseSuiteCompat.supportsShelfStateStore());
            capabilities.put("shelfZeroRetainedOffsetPx", shelfZeroOffset);
            capabilities.put("shelfOneRetainedOffsetPx", shelfOneOffset);
            capabilities.put("shelfSixReachedOffsetPx", mShelfSixReachedOffsetPx);
            if (mRtl) {
                capabilities.put(
                        "logicalRtlSupported",
                        mConfig.mEngine == ReleaseSuiteConfig.Engine.RECYCLER
                                || ReleaseSuiteCompat.supportsLogicalRtl());
            }
            return new SuiteFixtures.WorkloadOutcome(
                    mTotalTravelPx,
                    inputToVisibleMs,
                    mTimeToSettleMs,
                    shelfGeometryOk,
                    focusOk,
                    accessibilityOk,
                    settled,
                    capabilities);
        }
    }
}
