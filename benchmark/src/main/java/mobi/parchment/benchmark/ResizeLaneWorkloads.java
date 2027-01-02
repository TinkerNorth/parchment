// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ResizeLaneWorkloads {
    private static final int MIN_LANE_DP = 120;
    private static final int HORIZONTAL_PADDING_DP = 16;
    private static final int CELL_SPACING_DP = 12;
    private static final int GRID_HEIGHT_DP = 240;
    private static final int GRID_ITEM_HEIGHT_DP = 56;
    private static final int GRID_ITEM_COUNT = 120;
    private static final int GRID_ANCHOR_POSITION = 8;
    private static final int NARROW_LANES = 2;
    private static final int WIDE_LANES = 3;

    private ResizeLaneWorkloads() {}

    static SuiteSession createResizeLaneBoundary(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        return new ResizeLaneSession(context, container, config, counters);
    }

    private static boolean verifyGridGeometry(
            final ViewGroup host,
            final int expectedLanes,
            final int padPx,
            final int itemHeightPx) {
        final List<TrackedViews.SuiteCardView> visible = SuiteFixtures.visibleCards(host);
        if (visible.size() < expectedLanes) {
            return false;
        }
        Collections.sort(visible, new SuiteFixtures.TopEdgeAscendingComparator());
        int distinctLanesInFirstBand = 0;
        final int firstBandTop = visible.get(0).getTop();
        int previousRight = padPx - 1;
        for (final TrackedViews.SuiteCardView card : visible) {
            if (card.getHeight() != itemHeightPx || card.getWidth() <= 0) {
                return false;
            }
            if (card.getTop() == firstBandTop) {
                if (card.getLeft() < previousRight) {
                    return false;
                }
                previousRight = card.getRight();
                distinctLanesInFirstBand++;
            }
        }
        return distinctLanesInFirstBand == expectedLanes;
    }

    private static final class ResizeLaneSession implements SuiteSession {
        private static final int STAGE_WARMUP = 0;
        private static final int STAGE_FOCUS_ANCHOR = 1;
        private static final int STAGE_RESIZE = 2;

        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;

        private int mNarrowPx;
        private int mWidePx;
        private int mPadPx;
        private int mHeightPx;
        private int mItemHeightPx;
        private int[] mSequenceWidths;
        private int[] mSequenceLanes;
        private LaneResizeRig mRig;
        private int mStage = STAGE_WARMUP;
        private int mWarmupStep;
        private int mResizeIndex;
        private boolean mMeasuring;
        private long mMeasureStartNs;
        private long mFirstResizeNs;
        private double mTimeToSettleMs;
        private boolean mAllGeometryOk = true;
        private boolean mFocusInitiallyGranted;
        private boolean mAllFocusPreserved = true;
        private int mFailedLanes;
        private int mFailedAnchor;
        private int mFailedGrid;

        ResizeLaneSession(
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
            mPadPx = SuiteFixtures.dpToPx(mContext, HORIZONTAL_PADDING_DP);
            final int minLanePx = SuiteFixtures.dpToPx(mContext, MIN_LANE_DP);
            final int actualSpacingPx = SuiteFixtures.dpToPx(mContext, CELL_SPACING_DP);
            mHeightPx = SuiteFixtures.dpToPx(mContext, GRID_HEIGHT_DP);
            mItemHeightPx = SuiteFixtures.dpToPx(mContext, GRID_ITEM_HEIGHT_DP);
            mWidePx = 2 * mPadPx + WIDE_LANES * minLanePx + (WIDE_LANES - 1) * actualSpacingPx;
            mNarrowPx = mWidePx - 1;
            mSequenceWidths = new int[] {mWidePx, mNarrowPx, mWidePx, mNarrowPx};
            mSequenceLanes = new int[] {WIDE_LANES, NARROW_LANES, WIDE_LANES, NARROW_LANES};
            mRig =
                    mConfig.mEngine == ReleaseSuiteConfig.Engine.PARCHMENT
                            ? new ParchmentLaneRig(
                                    mContext,
                                    mContainer,
                                    mConfig,
                                    mCounters,
                                    minLanePx,
                                    mPadPx,
                                    mItemHeightPx)
                            : new RecyclerLaneRig(
                                    mContext,
                                    mContainer,
                                    mConfig,
                                    mCounters,
                                    mPadPx,
                                    mItemHeightPx,
                                    actualSpacingPx);
            mRig.mountInitial(mNarrowPx, mHeightPx);
            mRig.anchorAt(GRID_ANCHOR_POSITION, mNarrowPx, mHeightPx);
            if (mConfig.mRunKind != ReleaseSuiteConfig.RunKind.WARM) {
                mStage = STAGE_FOCUS_ANCHOR;
            }
        }

        @Override
        public boolean isMeasuring() {
            return mMeasuring;
        }

        @Override
        public boolean step() {
            if (mStage == STAGE_WARMUP) {
                if (mWarmupStep == 0) {
                    mRig.resizeTo(mWidePx, mHeightPx, WIDE_LANES);
                } else if (mWarmupStep == 1) {
                    mRig.resizeTo(mNarrowPx, mHeightPx, NARROW_LANES);
                } else {
                    mRig.anchorAt(GRID_ANCHOR_POSITION, mNarrowPx, mHeightPx);
                    mCounters.reset();
                    mRig.resetMetrics();
                    mStage = STAGE_FOCUS_ANCHOR;
                }
                mWarmupStep++;
                return true;
            }
            if (mStage == STAGE_FOCUS_ANCHOR) {
                final TrackedViews.SuiteCardView anchorCard =
                        SuiteHostFixtures.findVisibleCardByItemId(
                                mRig.currentHost(), GRID_ANCHOR_POSITION);
                mFocusInitiallyGranted = anchorCard != null && anchorCard.requestFocus();
                mAllFocusPreserved = mFocusInitiallyGranted;
                mMeasuring = true;
                mMeasureStartNs = System.nanoTime();
                mStage = STAGE_RESIZE;
                return true;
            }
            if (mResizeIndex < mSequenceWidths.length) {
                executeResizeStep(mSequenceWidths[mResizeIndex], mSequenceLanes[mResizeIndex]);
                mResizeIndex++;
                if (mResizeIndex >= mSequenceWidths.length) {
                    mTimeToSettleMs =
                            BenchmarkTelemetry.nanosToMs(System.nanoTime() - mMeasureStartNs);
                    return false;
                }
                return true;
            }
            return false;
        }

        private void executeResizeStep(final int targetWidth, final int expectedLanes) {
            mRig.resizeTo(targetWidth, mHeightPx, expectedLanes);
            if (mFirstResizeNs == 0L) {
                mFirstResizeNs = System.nanoTime();
            }
            final int resolvedLanes = mRig.resolvedLanes();
            final boolean lanesMatched = resolvedLanes == expectedLanes;
            final boolean anchorVisible = mRig.isPositionVisible(GRID_ANCHOR_POSITION);
            final boolean gridValid =
                    verifyGridGeometry(mRig.currentHost(), expectedLanes, mPadPx, mItemHeightPx);
            if (!lanesMatched) {
                mFailedLanes++;
            }
            if (!anchorVisible) {
                mFailedAnchor++;
            }
            if (!gridValid) {
                mFailedGrid++;
            }
            if (!lanesMatched || !anchorVisible || !gridValid) {
                mAllGeometryOk = false;
            }
            final View focused = mRig.currentHost().findFocus();
            final boolean preserved =
                    focused instanceof TrackedViews.SuiteCardView
                            && ((TrackedViews.SuiteCardView) focused).mItemId
                                    == GRID_ANCHOR_POSITION;
            if (!preserved) {
                mAllFocusPreserved = false;
            }
        }

        @Override
        public SuiteFixtures.WorkloadOutcome finish() {
            final double inputToVisibleMs =
                    mFirstResizeNs == 0L
                            ? 0.0
                            : BenchmarkTelemetry.nanosToMs(mFirstResizeNs - mMeasureStartNs);
            final boolean accessibilityOk =
                    SuiteFixtures.verifyAccessibilityParity(
                            mRig.currentHost(), mConfig.mFontScale, false);
            final int finalExpectedLanes = mSequenceLanes[mSequenceLanes.length - 1];
            final boolean settled =
                    mRig.resolvedLanes() == finalExpectedLanes
                            && mAllGeometryOk
                            && !mRig.currentHost().isLayoutRequested();
            final boolean adaptiveSupported =
                    mConfig.mEngine == ReleaseSuiteConfig.Engine.RECYCLER
                            || ReleaseSuiteCompat.supportsAdaptiveLanes();
            final Map<String, Object> capabilities = new LinkedHashMap<>();
            capabilities.put("narrowWidthPx", mNarrowPx);
            capabilities.put("wideWidthPx", mWidePx);
            capabilities.put("resizeTransitions", mSequenceWidths.length);
            capabilities.put("adaptiveLanesSupported", adaptiveSupported);
            capabilities.put("focusPreservedAcrossResize", mAllFocusPreserved);
            capabilities.put("hostRecreations", mRig.hostRecreations());
            capabilities.put("failedLanes", mFailedLanes);
            capabilities.put("failedAnchor", mFailedAnchor);
            capabilities.put("failedGrid", mFailedGrid);
            return new SuiteFixtures.WorkloadOutcome(
                    0,
                    inputToVisibleMs,
                    mTimeToSettleMs,
                    mAllGeometryOk,
                    mAllFocusPreserved,
                    accessibilityOk,
                    settled,
                    capabilities);
        }
    }

    private interface LaneResizeRig {
        void mountInitial(int widthPx, int heightPx);

        void anchorAt(int position, int widthPx, int heightPx);

        void resizeTo(int widthPx, int heightPx, int targetLanes);

        void resetMetrics();

        int resolvedLanes();

        boolean isPositionVisible(int position);

        ViewGroup currentHost();

        int hostRecreations();
    }

    private static final class ParchmentLaneRig implements LaneResizeRig {
        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final int mMinLanePx;
        private final int mPadPx;
        private final int mItemHeightPx;
        private SuiteFixtures.FixedCardAdapter mAdapter;
        private TrackedViews.TrackedGridView mGrid;
        private int mHostRecreations;

        ParchmentLaneRig(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters,
                final int minLanePx,
                final int padPx,
                final int itemHeightPx) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mCounters = counters;
            mMinLanePx = minLanePx;
            mPadPx = padPx;
            mItemHeightPx = itemHeightPx;
        }

        @Override
        public void mountInitial(final int widthPx, final int heightPx) {
            mContainer.removeAllViews();
            mAdapter =
                    new SuiteFixtures.FixedCardAdapter(
                            GRID_ITEM_COUNT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            mItemHeightPx,
                            mConfig.mContentProfile,
                            mCounters,
                            true);
            mGrid = createGrid(R.layout.suite_vertical_grid_2);
            mContainer.addView(mGrid, new FrameLayout.LayoutParams(widthPx, heightPx));
            SuiteFixtures.measureAndLayout(mContainer, widthPx, heightPx);
        }

        private TrackedViews.TrackedGridView createGrid(final int layoutRes) {
            final TrackedViews.TrackedGridView grid =
                    SuiteFixtures.inflateTrackedGrid(mContext, mContainer, layoutRes);
            grid.setCounters(mCounters);
            grid.setPadding(mPadPx, 0, mPadPx, 0);
            BenchmarkAdapter.configure(grid, mConfig.mCacheSize, mConfig.mPrefetchCount);
            ReleaseSuiteCompat.configureAdaptiveGrid(grid, mMinLanePx);
            grid.setAdapter(mAdapter);
            return grid;
        }

        @Override
        public void anchorAt(final int position, final int widthPx, final int heightPx) {
            mGrid.setSelection(position);
            SuiteFixtures.measureAndLayout(mContainer, widthPx, heightPx);
        }

        @Override
        public void resizeTo(final int widthPx, final int heightPx, final int targetLanes) {
            if (ReleaseSuiteCompat.supportsAdaptiveLanes()) {
                resizeInPlace(widthPx, heightPx);
            } else {
                recreateFixedGrid(widthPx, heightPx, targetLanes);
            }
        }

        private void resizeInPlace(final int widthPx, final int heightPx) {
            final ViewGroup.LayoutParams params = mGrid.getLayoutParams();
            params.width = widthPx;
            params.height = heightPx;
            mGrid.setLayoutParams(params);
            SuiteFixtures.measureAndLayout(mContainer, widthPx, heightPx);
        }

        private void recreateFixedGrid(
                final int widthPx, final int heightPx, final int targetLanes) {
            final int anchor = Math.max(GRID_ANCHOR_POSITION, mGrid.getFirstVisiblePosition());
            mContainer.removeAllViews();
            final int layoutRes =
                    targetLanes == WIDE_LANES
                            ? R.layout.suite_vertical_grid_3
                            : R.layout.suite_vertical_grid_2;
            mGrid = createGrid(layoutRes);
            mHostRecreations++;
            mContainer.addView(mGrid, new FrameLayout.LayoutParams(widthPx, heightPx));
            SuiteFixtures.measureAndLayout(mContainer, widthPx, heightPx);
            mGrid.setSelection(anchor);
            SuiteFixtures.measureAndLayout(mContainer, widthPx, heightPx);
        }

        @Override
        public void resetMetrics() {
            mHostRecreations = 0;
        }

        @Override
        public int resolvedLanes() {
            return mGrid.mGridLayout.getNumberOfViewsPerCell();
        }

        @Override
        public boolean isPositionVisible(final int position) {
            return SuiteHostFixtures.findVisibleCardByItemId(mGrid, position) != null;
        }

        @Override
        public ViewGroup currentHost() {
            return mGrid;
        }

        @Override
        public int hostRecreations() {
            return mHostRecreations;
        }
    }

    private static final class RecyclerLaneRig implements LaneResizeRig {
        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final int mPadPx;
        private final int mItemHeightPx;
        private final int mSpacingPx;
        private TrackedViews.TrackedRecyclerView mRecycler;
        private GridLayoutManager mLayout;

        RecyclerLaneRig(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters,
                final int padPx,
                final int itemHeightPx,
                final int spacingPx) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mCounters = counters;
            mPadPx = padPx;
            mItemHeightPx = itemHeightPx;
            mSpacingPx = spacingPx;
        }

        @Override
        public void mountInitial(final int widthPx, final int heightPx) {
            mContainer.removeAllViews();
            mRecycler = new TrackedViews.TrackedRecyclerView(mContext);
            mRecycler.setCounters(mCounters);
            mRecycler.setPadding(mPadPx, 0, mPadPx, 0);
            mRecycler.setClipToPadding(false);
            mLayout = new GridLayoutManager(mContext, NARROW_LANES, RecyclerView.VERTICAL, false);
            mLayout.setItemPrefetchEnabled(mConfig.mPrefetchCount > 0);
            mRecycler.setLayoutManager(mLayout);
            mRecycler.setItemViewCacheSize(mConfig.mCacheSize);
            mRecycler.setItemAnimator(null);
            mRecycler.addItemDecoration(new GridSpacingDecoration(mSpacingPx));
            mRecycler.setAdapter(
                    new SuiteFixtures.FixedCardRecyclerAdapter(
                            GRID_ITEM_COUNT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            mItemHeightPx,
                            mConfig.mContentProfile,
                            mCounters));
            mContainer.addView(mRecycler, new FrameLayout.LayoutParams(widthPx, heightPx));
            SuiteFixtures.measureAndLayout(mContainer, widthPx, heightPx);
        }

        @Override
        public void anchorAt(final int position, final int widthPx, final int heightPx) {
            mLayout.scrollToPositionWithOffset(position, 0);
            SuiteFixtures.measureAndLayout(mContainer, widthPx, heightPx);
        }

        @Override
        public void resizeTo(final int widthPx, final int heightPx, final int targetLanes) {
            mLayout.setSpanCount(targetLanes);
            final ViewGroup.LayoutParams params = mRecycler.getLayoutParams();
            params.width = widthPx;
            params.height = heightPx;
            mRecycler.setLayoutParams(params);
            SuiteFixtures.measureAndLayout(mContainer, widthPx, heightPx);
        }

        @Override
        public void resetMetrics() {}

        @Override
        public int resolvedLanes() {
            return mLayout.getSpanCount();
        }

        @Override
        public boolean isPositionVisible(final int position) {
            return SuiteHostFixtures.findVisibleCardByItemId(mRecycler, position) != null;
        }

        @Override
        public ViewGroup currentHost() {
            return mRecycler;
        }

        @Override
        public int hostRecreations() {
            return 0;
        }
    }

    private static final class GridSpacingDecoration extends RecyclerView.ItemDecoration {
        private final int mSpacingPx;

        GridSpacingDecoration(final int spacingPx) {
            mSpacingPx = spacingPx;
        }

        @Override
        public void getItemOffsets(
                final Rect outRect,
                final View view,
                final RecyclerView parent,
                final RecyclerView.State state) {
            final RecyclerView.LayoutManager manager = parent.getLayoutManager();
            if (!(manager instanceof GridLayoutManager)) {
                return;
            }
            final int spanCount = ((GridLayoutManager) manager).getSpanCount();
            final int position = parent.getChildAdapterPosition(view);
            if (position == RecyclerView.NO_POSITION || spanCount <= 0) {
                return;
            }
            final int column = position % spanCount;
            outRect.left = column * mSpacingPx / spanCount;
            outRect.right = mSpacingPx - (column + 1) * mSpacingPx / spanCount;
            if (position >= spanCount) {
                outRect.top = mSpacingPx;
            }
        }
    }
}
