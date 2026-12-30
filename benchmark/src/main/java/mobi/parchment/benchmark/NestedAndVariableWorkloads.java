// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.os.Parcelable;
import android.util.LongSparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mobi.parchment.widget.adapterview.IncrementalAdapter;

final class NestedAndVariableWorkloads {
    private static final int SHELF_COUNT = 12;
    private static final int ITEMS_PER_SHELF = 40;
    private static final int SHELF_VIEWPORT_WIDTH_PX = 320;
    private static final int SHELF_VIEWPORT_HEIGHT_PX = 360;
    private static final int SHELF_HEIGHT_PX = 128;
    private static final int SHELF_CARD_WIDTH_PX = 64;
    private static final int SHELF_ZERO_INDEX = 0;
    private static final int SHELF_ONE_INDEX = 1;
    private static final int SHELF_SIX_INDEX = 6;
    private static final int SHELF_ZERO_TARGET_PX = 320;
    private static final int SHELF_ONE_TARGET_PX = 512;
    private static final int SHELF_SIX_TARGET_PX = 256;
    private static final int OUTER_SCROLL_STEPS = 8;
    private static final int OUTER_STEP_PX = 80;
    private static final int OUTER_WARMUP_DELTA_PX = OUTER_STEP_PX * 2;

    private static final int VARIABLE_VIEWPORT_WIDTH_PX = 240;
    private static final int VARIABLE_VIEWPORT_HEIGHT_PX = 256;

    private NestedAndVariableWorkloads() {}

    static SuiteSession createNestedCarousels(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        return new NestedCarouselsSession(context, container, config, counters);
    }

    static SuiteSession createVariableHeightJump(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        return new VariableHeightJumpSession(context, container, config, counters);
    }

    private static boolean verifyVariableOracle(
            final ViewGroup host, final VariableExtentSpec spec, final int scrollOffsetPx) {
        int expectedPos = 0;
        int expectedTop = -scrollOffsetPx;
        while (expectedTop + spec.exactExtent(expectedPos) <= 0) {
            expectedTop += spec.exactExtent(expectedPos);
            expectedPos++;
        }
        final List<TrackedViews.SuiteCardView> visible = SuiteFixtures.visibleCards(host);
        if (visible.isEmpty()) {
            return false;
        }
        Collections.sort(visible, new SuiteFixtures.TopEdgeAscendingComparator());
        for (final TrackedViews.SuiteCardView card : visible) {
            if (card.mPosition != expectedPos) {
                return false;
            }
            if (card.getLeft() != 0 || card.getRight() != VARIABLE_VIEWPORT_WIDTH_PX) {
                return false;
            }
            final int expectedHeight = spec.exactExtent(expectedPos);
            if (card.getTop() != expectedTop || card.getBottom() != expectedTop + expectedHeight) {
                return false;
            }
            expectedTop += expectedHeight;
            expectedPos++;
        }
        return expectedTop >= VARIABLE_VIEWPORT_HEIGHT_PX;
    }

    private static int measureVariableScrollOffsetPx(
            final ViewGroup host, final VariableExtentSpec spec) {
        final List<TrackedViews.SuiteCardView> visible = SuiteFixtures.visibleCards(host);
        if (visible.isEmpty()) {
            return 0;
        }
        Collections.sort(visible, new SuiteFixtures.TopEdgeAscendingComparator());
        final TrackedViews.SuiteCardView topCard = visible.get(0);
        final long prefix = spec.exactPrefix(topCard.mPosition);
        return (int) (prefix - topCard.getTop());
    }

    private static int measureOuterShelfOffsetPx(final ViewGroup outerHost) {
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
            mRig =
                    mConfig.mEngine == ReleaseSuiteConfig.Engine.PARCHMENT
                            ? new ParchmentNestedRig(mContext, mContainer, mConfig, mCounters, mRtl)
                            : new RecyclerNestedRig(mContext, mContainer, mConfig, mCounters, mRtl);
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

    private static final class VariableHeightJumpSession implements SuiteSession {
        private static final int STAGE_WARMUP = 0;
        private static final int STAGE_START_MEASURE = 1;
        private static final int STAGE_AFTER_PHASE_1 = 2;
        private static final int STAGE_AFTER_PHASE_2 = 3;
        private static final int STAGE_AFTER_STALE_FORWARD = 4;
        private static final int STAGE_AFTER_STALE_REVERSE = 5;
        private static final int STAGE_AFTER_REPAIRED_FORWARD = 6;
        private static final int STAGE_AFTER_REPAIRED_REVERSE = 7;

        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;

        private VariableExtentSpec mSpec;
        private VariableJumpRig mRig;
        private int mStage = STAGE_WARMUP;
        private int mWarmupStep;
        private int mLastOffsetPx;
        private int mTotalTravelPx;
        private int mBindsBeforeStaleForward;
        private int mBindsBeforeStaleReverse;
        private int mBindsBeforeRepaired;
        private int mStaleForwardBinds;
        private int mStaleReverseBinds;
        private int mRepairedForwardBinds;
        private boolean mAllOracleOk = true;
        private boolean mMeasuring;
        private long mMeasureStartNs;
        private long mFirstVisibleNs;
        private double mTimeToSettleMs;

        VariableHeightJumpSession(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mCounters = counters;
        }

        @Override
        public void prepare() {
            mContainer.removeAllViews();
            mSpec =
                    new VariableExtentSpec(
                            VARIABLE_VIEWPORT_WIDTH_PX,
                            mConfig.mContentProfile,
                            mConfig.mFontScale);
            mRig =
                    mConfig.mEngine == ReleaseSuiteConfig.Engine.PARCHMENT
                            ? new ParchmentVariableRig(
                                    mContext, mContainer, mConfig, mSpec, mCounters)
                            : new RecyclerVariableRig(
                                    mContext, mContainer, mConfig, mSpec, mCounters);
            mRig.mount();
            if (mConfig.mRunKind != ReleaseSuiteConfig.RunKind.WARM) {
                mStage = STAGE_START_MEASURE;
            }
        }

        @Override
        public boolean isMeasuring() {
            return mMeasuring;
        }

        @Override
        public boolean step() {
            if (mStage == STAGE_WARMUP) {
                return stepWarmup();
            }
            if (mStage == STAGE_START_MEASURE) {
                mMeasuring = true;
                mMeasureStartNs = System.nanoTime();
                mLastOffsetPx = measureVariableScrollOffsetPx(mRig.host(), mSpec);
                mAllOracleOk = verifyVariableOracle(mRig.host(), mSpec, 0);
                mRig.scrollVertical(VariableExtentSpec.JUMP_DISTANCE_PX);
                mStage = STAGE_AFTER_PHASE_1;
                return true;
            }
            if (mStage == STAGE_AFTER_PHASE_1) {
                mFirstVisibleNs = System.nanoTime();
                observeJump(VariableExtentSpec.JUMP_DISTANCE_PX);
                mRig.scrollVertical(-VariableExtentSpec.JUMP_DISTANCE_PX);
                mStage = STAGE_AFTER_PHASE_2;
                return true;
            }
            if (mStage == STAGE_AFTER_PHASE_2) {
                observeJump(0);
                mSpec.injectStaleDestinationError();
                mBindsBeforeStaleForward = mCounters.mBinds;
                mRig.scrollVertical(VariableExtentSpec.JUMP_DISTANCE_PX);
                mStage = STAGE_AFTER_STALE_FORWARD;
                return true;
            }
            if (mStage == STAGE_AFTER_STALE_FORWARD) {
                mStaleForwardBinds = mCounters.mBinds - mBindsBeforeStaleForward;
                observeJump(VariableExtentSpec.JUMP_DISTANCE_PX);
                mBindsBeforeStaleReverse = mCounters.mBinds;
                mRig.scrollVertical(-VariableExtentSpec.JUMP_DISTANCE_PX);
                mStage = STAGE_AFTER_STALE_REVERSE;
                return true;
            }
            if (mStage == STAGE_AFTER_STALE_REVERSE) {
                mStaleReverseBinds = mCounters.mBinds - mBindsBeforeStaleReverse;
                observeJump(0);
                mSpec.repairMetadata();
                mBindsBeforeRepaired = mCounters.mBinds;
                mRig.scrollVertical(VariableExtentSpec.JUMP_DISTANCE_PX);
                mStage = STAGE_AFTER_REPAIRED_FORWARD;
                return true;
            }
            if (mStage == STAGE_AFTER_REPAIRED_FORWARD) {
                mRepairedForwardBinds = mCounters.mBinds - mBindsBeforeRepaired;
                observeJump(VariableExtentSpec.JUMP_DISTANCE_PX);
                mRig.scrollVertical(-VariableExtentSpec.JUMP_DISTANCE_PX);
                mStage = STAGE_AFTER_REPAIRED_REVERSE;
                return true;
            }
            mRig.release();
            observeJump(0);
            mTimeToSettleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mMeasureStartNs);
            return false;
        }

        private boolean stepWarmup() {
            if (mWarmupStep == 0) {
                mRig.scrollVertical(VariableExtentSpec.JUMP_DISTANCE_PX);
            } else if (mWarmupStep == 1) {
                mRig.scrollVertical(-VariableExtentSpec.JUMP_DISTANCE_PX);
            } else {
                mRig.release();
                mCounters.reset();
                mStage = STAGE_START_MEASURE;
            }
            mWarmupStep++;
            return true;
        }

        private void observeJump(final int expectedOffsetPx) {
            final int actualOffsetPx = measureVariableScrollOffsetPx(mRig.host(), mSpec);
            mTotalTravelPx += Math.abs(actualOffsetPx - mLastOffsetPx);
            mLastOffsetPx = actualOffsetPx;
            final boolean oracleMatched =
                    verifyVariableOracle(mRig.host(), mSpec, expectedOffsetPx);
            if (!oracleMatched) {
                mAllOracleOk = false;
            }
        }

        @Override
        public SuiteFixtures.WorkloadOutcome finish() {
            final double inputToVisibleMs =
                    mFirstVisibleNs == 0L
                            ? 0.0
                            : BenchmarkTelemetry.nanosToMs(mFirstVisibleNs - mMeasureStartNs);
            final boolean focusOk = SuiteFixtures.verifyFocusParity(mRig.host());
            final boolean accessibilityOk =
                    SuiteFixtures.verifyAccessibilityParity(mRig.host(), mConfig.mFontScale, false);
            final boolean settled = mAllOracleOk && !mRig.host().isLayoutRequested();
            final boolean usesMetadataIndex =
                    mConfig.mEngine == ReleaseSuiteConfig.Engine.PARCHMENT;
            final Map<String, Object> capabilities = new LinkedHashMap<>();
            capabilities.put(
                    "boundedExtentRecoverySupported",
                    usesMetadataIndex && ReleaseSuiteCompat.supportsBoundedExtentRecovery());
            capabilities.put("usesMetadataIndex", usesMetadataIndex);
            capabilities.put("staleWrongRow", mSpec.staleWrongRow());
            capabilities.put("staleForwardBinds", mStaleForwardBinds);
            capabilities.put("staleReverseBinds", mStaleReverseBinds);
            capabilities.put("repairedForwardBinds", mRepairedForwardBinds);
            capabilities.put("metadataReads", mCounters.mMetadataReads);
            capabilities.put("prefixReads", mCounters.mPrefixReads);
            capabilities.put("badPrefixReads", mCounters.mBadPrefixReads);
            return new SuiteFixtures.WorkloadOutcome(
                    mTotalTravelPx,
                    inputToVisibleMs,
                    mTimeToSettleMs,
                    mAllOracleOk,
                    focusOk,
                    accessibilityOk,
                    settled,
                    capabilities);
        }
    }

    private interface NestedRig {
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

    private static final class ParchmentNestedRig implements NestedRig {
        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mRtl;
        private final ShelfBridge mShelfBridge;
        private final List<BaseAdapter> mShelfAdapters = new ArrayList<>();
        private TrackedViews.TrackedListView mOuterList;
        private SuiteFixtures.ControllerDrag mOuterDrag;
        private SuiteFixtures.ControllerDrag mActiveShelfDrag;

        ParchmentNestedRig(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters,
                final boolean rtl) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mCounters = counters;
            mRtl = rtl;
            mShelfBridge = ReleaseSuiteCompat.createShelfBridge();
        }

        @Override
        public void mount() {
            mContainer.removeAllViews();
            mShelfAdapters.clear();
            for (int shelf = 0; shelf < SHELF_COUNT; shelf++) {
                mShelfAdapters.add(
                        new SuiteFixtures.FixedCardAdapter(
                                ITEMS_PER_SHELF,
                                SHELF_CARD_WIDTH_PX,
                                SHELF_HEIGHT_PX,
                                mConfig.mContentProfile,
                                mCounters,
                                false));
            }
            mOuterList =
                    SuiteFixtures.inflateTrackedList(
                            mContext, mContainer, R.layout.suite_vertical_list);
            mOuterList.setCounters(mCounters);
            BenchmarkAdapter.configure(mOuterList, mConfig.mCacheSize, mConfig.mPrefetchCount);
            mOuterList.setAdapter(
                    new OuterParchmentAdapter(
                            mShelfAdapters, mShelfBridge, mConfig, mCounters, mRtl));
            mContainer.addView(
                    mOuterList,
                    new FrameLayout.LayoutParams(
                            SHELF_VIEWPORT_WIDTH_PX, SHELF_VIEWPORT_HEIGHT_PX));
            SuiteFixtures.measureAndLayout(
                    mContainer, SHELF_VIEWPORT_WIDTH_PX, SHELF_VIEWPORT_HEIGHT_PX);
            mOuterDrag = new SuiteFixtures.ControllerDrag(mOuterList.mController, true);
        }

        @Override
        public void syncLayout() {
            SuiteFixtures.measureAndLayout(
                    mContainer, SHELF_VIEWPORT_WIDTH_PX, SHELF_VIEWPORT_HEIGHT_PX);
        }

        @Override
        public void scrollOuterVertical(final int deltaPx) {
            mOuterDrag.scroll(0, deltaPx);
        }

        @Override
        public void releaseOuter() {
            if (mOuterDrag != null) {
                mOuterDrag.release();
            }
        }

        @Override
        public void scrollShelfHorizontal(final int shelfIndex, final int deltaPx) {
            final TrackedViews.TrackedListView shelf = findShelf(shelfIndex);
            if (shelf == null) {
                return;
            }
            final int signed = mRtl ? -deltaPx : deltaPx;
            mActiveShelfDrag = new SuiteFixtures.ControllerDrag(shelf.mController, false);
            mActiveShelfDrag.scroll(signed, 0);
        }

        @Override
        public boolean releaseShelf(final int shelfIndex) {
            if (mActiveShelfDrag != null) {
                mActiveShelfDrag.release();
                mActiveShelfDrag = null;
            }
            final TrackedViews.TrackedListView shelf = findShelf(shelfIndex);
            return shelf != null && mShelfBridge.release(shelfIndex, shelf);
        }

        @Override
        public int outerVerticalOffset() {
            return measureOuterShelfOffsetPx(mOuterList);
        }

        @Override
        public int shelfHorizontalOffset(final int shelfIndex) {
            final TrackedViews.TrackedListView shelf = findShelf(shelfIndex);
            if (shelf == null) {
                return -1;
            }
            return SuiteFixtures.horizontalLogicalOffset(shelf, SHELF_CARD_WIDTH_PX, mRtl);
        }

        @Override
        public ViewGroup outerHost() {
            return mOuterList;
        }

        @Override
        public ViewGroup visibleShelfView(final int shelfIndex) {
            return findShelf(shelfIndex);
        }

        private TrackedViews.TrackedListView findShelf(final int shelfIndex) {
            for (int index = 0; index < mOuterList.getChildCount(); index++) {
                final View child = mOuterList.getChildAt(index);
                if (child instanceof TrackedViews.TrackedListView) {
                    final Object tag = child.getTag();
                    if (tag instanceof Integer && ((Integer) tag).intValue() == shelfIndex) {
                        return (TrackedViews.TrackedListView) child;
                    }
                }
            }
            return null;
        }
    }

    private static final class OuterParchmentAdapter extends IncrementalAdapter {
        private final List<BaseAdapter> mShelfAdapters;
        private final ShelfBridge mShelfBridge;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mRtl;

        OuterParchmentAdapter(
                final List<BaseAdapter> shelfAdapters,
                final ShelfBridge shelfBridge,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters,
                final boolean rtl) {
            mShelfAdapters = shelfAdapters;
            mShelfBridge = shelfBridge;
            mConfig = config;
            mCounters = counters;
            mRtl = rtl;
        }

        @Override
        public int getCount() {
            return mShelfAdapters.size();
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TrackedViews.TrackedListView shelf;
            if (convertView instanceof TrackedViews.TrackedListView) {
                shelf = (TrackedViews.TrackedListView) convertView;
            } else {
                shelf =
                        SuiteFixtures.inflateTrackedList(
                                parent.getContext(), parent, R.layout.suite_horizontal_list);
                shelf.setCounters(mCounters);
                BenchmarkAdapter.configure(shelf, mConfig.mCacheSize, mConfig.mPrefetchCount);
                if (mRtl) {
                    SuiteFixtures.applyLayoutDirection(shelf, mConfig.mDirection);
                    ReleaseSuiteCompat.enableLogicalDirection(shelf);
                }
                shelf.setLayoutParams(
                        new ViewGroup.LayoutParams(SHELF_VIEWPORT_WIDTH_PX, SHELF_HEIGHT_PX));
                mCounters.mCreates++;
            }
            shelf.setTag(position);
            mShelfBridge.bind(position, shelf, mShelfAdapters.get(position));
            mCounters.mBinds++;
            return shelf;
        }
    }

    private static final class RecyclerNestedRig implements NestedRig {
        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mRtl;
        private final LongSparseArray<Parcelable> mSavedStates = new LongSparseArray<>();
        private final List<SuiteFixtures.FixedCardRecyclerAdapter> mShelfAdapters =
                new ArrayList<>();
        private TrackedViews.TrackedRecyclerView mOuterRecycler;

        RecyclerNestedRig(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters,
                final boolean rtl) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mCounters = counters;
            mRtl = rtl;
        }

        @Override
        public void mount() {
            mContainer.removeAllViews();
            mShelfAdapters.clear();
            for (int shelf = 0; shelf < SHELF_COUNT; shelf++) {
                mShelfAdapters.add(
                        new SuiteFixtures.FixedCardRecyclerAdapter(
                                ITEMS_PER_SHELF,
                                SHELF_CARD_WIDTH_PX,
                                SHELF_HEIGHT_PX,
                                mConfig.mContentProfile,
                                mCounters));
            }
            mOuterRecycler = new TrackedViews.TrackedRecyclerView(mContext);
            mOuterRecycler.setCounters(mCounters);
            final LinearLayoutManager outerLayout =
                    new LinearLayoutManager(mContext, RecyclerView.VERTICAL, false);
            outerLayout.setItemPrefetchEnabled(mConfig.mPrefetchCount > 0);
            mOuterRecycler.setLayoutManager(outerLayout);
            mOuterRecycler.setItemViewCacheSize(mConfig.mCacheSize);
            mOuterRecycler.setItemAnimator(null);
            mOuterRecycler.setAdapter(
                    new OuterRecyclerAdapter(
                            mShelfAdapters, mSavedStates, mConfig, mCounters, mRtl));
            mContainer.addView(
                    mOuterRecycler,
                    new FrameLayout.LayoutParams(
                            SHELF_VIEWPORT_WIDTH_PX, SHELF_VIEWPORT_HEIGHT_PX));
            SuiteFixtures.measureAndLayout(
                    mContainer, SHELF_VIEWPORT_WIDTH_PX, SHELF_VIEWPORT_HEIGHT_PX);
        }

        @Override
        public void syncLayout() {
            SuiteFixtures.measureAndLayout(
                    mContainer, SHELF_VIEWPORT_WIDTH_PX, SHELF_VIEWPORT_HEIGHT_PX);
        }

        @Override
        public void scrollOuterVertical(final int deltaPx) {
            mOuterRecycler.scrollBy(0, deltaPx);
        }

        @Override
        public void releaseOuter() {}

        @Override
        public void scrollShelfHorizontal(final int shelfIndex, final int deltaPx) {
            final TrackedViews.TrackedRecyclerView shelf = findShelf(shelfIndex);
            if (shelf == null) {
                return;
            }
            final int signed = mRtl ? -deltaPx : deltaPx;
            shelf.scrollBy(signed, 0);
        }

        @Override
        public boolean releaseShelf(final int shelfIndex) {
            final TrackedViews.TrackedRecyclerView shelf = findShelf(shelfIndex);
            if (shelf == null || shelf.getAdapter() != mShelfAdapters.get(shelfIndex)) return false;
            final RecyclerView.LayoutManager layout = shelf.getLayoutManager();
            if (layout == null) return false;
            mSavedStates.put(shelfIndex, layout.onSaveInstanceState());
            return true;
        }

        @Override
        public int outerVerticalOffset() {
            return measureOuterShelfOffsetPx(mOuterRecycler);
        }

        @Override
        public int shelfHorizontalOffset(final int shelfIndex) {
            final TrackedViews.TrackedRecyclerView shelf = findShelf(shelfIndex);
            if (shelf == null) {
                return -1;
            }
            return SuiteFixtures.horizontalLogicalOffset(shelf, SHELF_CARD_WIDTH_PX, mRtl);
        }

        @Override
        public ViewGroup outerHost() {
            return mOuterRecycler;
        }

        @Override
        public ViewGroup visibleShelfView(final int shelfIndex) {
            return findShelf(shelfIndex);
        }

        private TrackedViews.TrackedRecyclerView findShelf(final int shelfIndex) {
            for (int index = 0; index < mOuterRecycler.getChildCount(); index++) {
                final View child = mOuterRecycler.getChildAt(index);
                final Object tag = child.getTag();
                if (!(tag instanceof Integer) || ((Integer) tag).intValue() != shelfIndex) {
                    continue;
                }
                if (child instanceof TrackedViews.TrackedRecyclerView) {
                    return (TrackedViews.TrackedRecyclerView) child;
                }
                if (child instanceof ViewGroup) {
                    final ViewGroup wrapper = (ViewGroup) child;
                    if (wrapper.getChildCount() > 0
                            && wrapper.getChildAt(0) instanceof TrackedViews.TrackedRecyclerView) {
                        return (TrackedViews.TrackedRecyclerView) wrapper.getChildAt(0);
                    }
                }
            }
            return null;
        }
    }

    private static final class ShelfViewHolder extends RecyclerView.ViewHolder {
        final FrameLayout mWrapper;
        final TrackedViews.TrackedRecyclerView mShelf;
        final LinearLayoutManager mLayout;
        long mBoundShelfKey = -1L;

        ShelfViewHolder(
                final FrameLayout wrapper,
                final TrackedViews.TrackedRecyclerView shelf,
                final LinearLayoutManager layout) {
            super(wrapper);
            mWrapper = wrapper;
            mShelf = shelf;
            mLayout = layout;
        }
    }

    private static final class OuterRecyclerAdapter extends RecyclerView.Adapter<ShelfViewHolder> {
        private final List<SuiteFixtures.FixedCardRecyclerAdapter> mShelfAdapters;
        private final LongSparseArray<Parcelable> mSavedStates;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mRtl;

        OuterRecyclerAdapter(
                final List<SuiteFixtures.FixedCardRecyclerAdapter> shelfAdapters,
                final LongSparseArray<Parcelable> savedStates,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters,
                final boolean rtl) {
            mShelfAdapters = shelfAdapters;
            mSavedStates = savedStates;
            mConfig = config;
            mCounters = counters;
            mRtl = rtl;
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return mShelfAdapters.size();
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public ShelfViewHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final Context context = parent.getContext();
            final FrameLayout wrapper = new FrameLayout(context);
            wrapper.setLayoutParams(
                    new RecyclerView.LayoutParams(SHELF_VIEWPORT_WIDTH_PX, SHELF_HEIGHT_PX));
            final TrackedViews.TrackedRecyclerView shelf =
                    new TrackedViews.TrackedRecyclerView(context);
            shelf.setCounters(mCounters);
            final LinearLayoutManager layout =
                    new LinearLayoutManager(context, RecyclerView.HORIZONTAL, false);
            layout.setItemPrefetchEnabled(mConfig.mPrefetchCount > 0);
            shelf.setLayoutManager(layout);
            shelf.setItemViewCacheSize(mConfig.mCacheSize);
            shelf.setItemAnimator(null);
            if (mRtl) {
                SuiteFixtures.applyLayoutDirection(shelf, mConfig.mDirection);
            }
            wrapper.addView(
                    shelf, new FrameLayout.LayoutParams(SHELF_VIEWPORT_WIDTH_PX, SHELF_HEIGHT_PX));
            mCounters.mCreates++;
            return new ShelfViewHolder(wrapper, shelf, layout);
        }

        @Override
        public void onBindViewHolder(final ShelfViewHolder holder, final int position) {
            final long shelfKey = getItemId(position);
            final int shelfIndex = (int) shelfKey;
            if (holder.mBoundShelfKey >= 0L && holder.mBoundShelfKey != shelfKey) {
                mSavedStates.put(holder.mBoundShelfKey, holder.mLayout.onSaveInstanceState());
            }
            holder.mBoundShelfKey = shelfKey;
            holder.mWrapper.setTag(shelfIndex);
            holder.mShelf.setTag(shelfIndex);
            holder.mShelf.setAdapter(mShelfAdapters.get(shelfIndex));
            final Parcelable saved = mSavedStates.get(shelfKey);
            if (saved != null) {
                holder.mLayout.onRestoreInstanceState(saved);
            } else {
                holder.mLayout.scrollToPositionWithOffset(0, 0);
            }
            mCounters.mBinds++;
        }

        @Override
        public void onViewRecycled(final ShelfViewHolder holder) {
            if (holder.mBoundShelfKey >= 0L) {
                mSavedStates.put(holder.mBoundShelfKey, holder.mLayout.onSaveInstanceState());
            }
            super.onViewRecycled(holder);
        }
    }

    private interface VariableJumpRig {
        void mount();

        void scrollVertical(int deltaPx);

        void release();

        ViewGroup host();
    }

    private static final class ParchmentVariableRig implements VariableJumpRig {
        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final VariableExtentSpec mSpec;
        private final SuiteCounters mCounters;
        private TrackedViews.TrackedListView mList;
        private SuiteFixtures.ControllerDrag mDrag;

        ParchmentVariableRig(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final VariableExtentSpec spec,
                final SuiteCounters counters) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mSpec = spec;
            mCounters = counters;
        }

        @Override
        public void mount() {
            mList =
                    SuiteFixtures.inflateTrackedList(
                            mContext, mContainer, R.layout.suite_vertical_list);
            mList.setCounters(mCounters);
            BenchmarkAdapter.configure(mList, mConfig.mCacheSize, mConfig.mPrefetchCount);
            mList.setAdapter(
                    ReleaseSuiteCompat.createVariableExtentAdapter(mSpec, mCounters, true));
            mContainer.addView(
                    mList,
                    new FrameLayout.LayoutParams(
                            VARIABLE_VIEWPORT_WIDTH_PX, VARIABLE_VIEWPORT_HEIGHT_PX));
            SuiteFixtures.measureAndLayout(
                    mContainer, VARIABLE_VIEWPORT_WIDTH_PX, VARIABLE_VIEWPORT_HEIGHT_PX);
            mDrag = new SuiteFixtures.ControllerDrag(mList.mController, true);
        }

        @Override
        public void scrollVertical(final int deltaPx) {
            mDrag.scroll(0, deltaPx);
        }

        @Override
        public void release() {
            if (mDrag != null) {
                mDrag.release();
            }
        }

        @Override
        public ViewGroup host() {
            return mList;
        }
    }

    private static final class RecyclerVariableRig implements VariableJumpRig {
        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final VariableExtentSpec mSpec;
        private final SuiteCounters mCounters;
        private TrackedViews.TrackedRecyclerView mRecycler;

        RecyclerVariableRig(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final VariableExtentSpec spec,
                final SuiteCounters counters) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mSpec = spec;
            mCounters = counters;
        }

        @Override
        public void mount() {
            mRecycler = new TrackedViews.TrackedRecyclerView(mContext);
            mRecycler.setCounters(mCounters);
            final LinearLayoutManager layout =
                    new LinearLayoutManager(mContext, RecyclerView.VERTICAL, false);
            layout.setItemPrefetchEnabled(mConfig.mPrefetchCount > 0);
            mRecycler.setLayoutManager(layout);
            mRecycler.setItemViewCacheSize(mConfig.mCacheSize);
            mRecycler.setItemAnimator(null);
            mRecycler.setAdapter(new VariableRecyclerAdapter(mSpec, mCounters));
            mContainer.addView(
                    mRecycler,
                    new FrameLayout.LayoutParams(
                            VARIABLE_VIEWPORT_WIDTH_PX, VARIABLE_VIEWPORT_HEIGHT_PX));
            SuiteFixtures.measureAndLayout(
                    mContainer, VARIABLE_VIEWPORT_WIDTH_PX, VARIABLE_VIEWPORT_HEIGHT_PX);
        }

        @Override
        public void scrollVertical(final int deltaPx) {
            mRecycler.scrollBy(0, deltaPx);
        }

        @Override
        public void release() {}

        @Override
        public ViewGroup host() {
            return mRecycler;
        }
    }

    private static final class VariableRecyclerAdapter
            extends RecyclerView.Adapter<SuiteFixtures.CardViewHolder> {
        private final VariableExtentSpec mSpec;
        private final SuiteCounters mCounters;
        private RecyclerView mAttachedRecycler;

        VariableRecyclerAdapter(final VariableExtentSpec spec, final SuiteCounters counters) {
            mSpec = spec;
            mCounters = counters;
            setHasStableIds(true);
        }

        @Override
        public void onAttachedToRecyclerView(final RecyclerView recyclerView) {
            super.onAttachedToRecyclerView(recyclerView);
            mAttachedRecycler = recyclerView;
        }

        @Override
        public void onDetachedFromRecyclerView(final RecyclerView recyclerView) {
            super.onDetachedFromRecyclerView(recyclerView);
            mAttachedRecycler = null;
        }

        @Override
        public int getItemCount() {
            return mSpec.count();
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public SuiteFixtures.CardViewHolder onCreateViewHolder(
                final ViewGroup parent, final int viewType) {
            final TrackedViews.SuiteCardView card =
                    new TrackedViews.SuiteCardView(parent.getContext());
            card.setCounters(mCounters);
            card.setLayoutParams(
                    new RecyclerView.LayoutParams(
                            mSpec.widthPx(), ViewGroup.LayoutParams.WRAP_CONTENT));
            mCounters.mCreates++;
            return new SuiteFixtures.CardViewHolder(card);
        }

        @Override
        public void onBindViewHolder(
                final SuiteFixtures.CardViewHolder holder, final int position) {
            final ViewGroup parent =
                    mAttachedRecycler != null
                            ? mAttachedRecycler
                            : (ViewGroup) holder.mCard.getParent();
            mSpec.bindRow(holder.mCard, parent, position, mCounters, true);
        }
    }
}
