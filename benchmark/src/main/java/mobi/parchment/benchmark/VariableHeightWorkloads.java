// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class VariableHeightWorkloads {
    private static final int VARIABLE_VIEWPORT_WIDTH_PX = 240;
    private static final int VARIABLE_VIEWPORT_HEIGHT_PX = 256;

    private VariableHeightWorkloads() {}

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
            mRecycler =
                    SuiteHostFixtures.createLinearRecycler(
                            mContext, mCounters, RecyclerView.VERTICAL, mConfig);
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
