// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.SectionAdapter;

final class AdaptiveAndSectionWorkloads {
    private static final int MIN_LANE_DP = 120;
    private static final int HORIZONTAL_PADDING_DP = 16;
    private static final int CELL_SPACING_DP = 12;
    private static final int GRID_HEIGHT_DP = 240;
    private static final int GRID_ITEM_HEIGHT_DP = 56;
    private static final int GRID_ITEM_COUNT = 120;
    private static final int GRID_ANCHOR_POSITION = 8;
    private static final int NARROW_LANES = 2;
    private static final int WIDE_LANES = 3;

    private static final int SECTION_COUNT = 8;
    private static final int INITIAL_BODY_ROWS_PER_SECTION = 10;
    private static final long SECTION_ID_STRIDE = 1000L;
    private static final int MUTATION_INSERT_INDEX = 2;
    private static final int MUTATION_INSERT_COUNT = 2;
    private static final int STICKY_VIEWPORT_WIDTH_PX = 240;
    private static final int STICKY_VIEWPORT_HEIGHT_PX = 360;
    private static final int STICKY_HEADER_HEIGHT_PX = 48;
    private static final int STICKY_ROW_HEIGHT_PX = 60;
    private static final int STICKY_SCROLL_STEP_PX = 84;
    private static final int STICKY_WARMUP_DELTA_PX = 120;
    private static final int SECTION_ZERO_HEIGHT_PX =
            STICKY_HEADER_HEIGHT_PX + INITIAL_BODY_ROWS_PER_SECTION * STICKY_ROW_HEIGHT_PX;

    private AdaptiveAndSectionWorkloads() {}

    static SuiteSession createResizeLaneBoundary(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        return new ResizeLaneSession(context, container, config, counters);
    }

    static SuiteSession createStickyHeadersMutation(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        return new StickyHeadersSession(context, container, config, counters);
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

    private static TrackedViews.SuiteCardView findVisibleCardByItemId(
            final ViewGroup host, final long itemId) {
        for (final TrackedViews.SuiteCardView card : SuiteFixtures.visibleCards(host)) {
            if (card.mItemId == itemId) {
                return card;
            }
        }
        return null;
    }

    private static TrackedViews.SuiteCardView firstVisibleVerticalCard(final ViewGroup host) {
        final List<TrackedViews.SuiteCardView> visible = SuiteFixtures.visibleCards(host);
        if (visible.isEmpty()) {
            return null;
        }
        Collections.sort(visible, new SuiteFixtures.TopEdgeAscendingComparator());
        return visible.get(0);
    }

    private static boolean verifySectionBodyVisible(
            final ViewGroup host, final int expectedSection, final boolean nativePinned) {
        final List<TrackedViews.SuiteCardView> visible = SuiteFixtures.visibleCards(host);
        if (visible.isEmpty()) {
            return false;
        }
        Collections.sort(visible, new SuiteFixtures.TopEdgeAscendingComparator());
        int sectionBodyCount = 0;
        int previousBottom = Integer.MIN_VALUE;
        for (final TrackedViews.SuiteCardView card : visible) {
            if (nativePinned && card.mHeading && card.getTop() == 0) {
                continue;
            }
            if (!card.mHeading) {
                final int cardSection = (int) (card.mItemId / SECTION_ID_STRIDE);
                if (cardSection == expectedSection) {
                    sectionBodyCount++;
                }
                if (previousBottom != Integer.MIN_VALUE && card.getTop() < previousBottom) {
                    return false;
                }
                previousBottom = card.getBottom();
            }
        }
        return sectionBodyCount >= 2;
    }

    private static int measureVerticalScrollOffsetPx(
            final ViewGroup host, final List<SectionModel> models, final boolean nativePinned) {
        final List<TrackedViews.SuiteCardView> visible = SuiteFixtures.visibleCards(host);
        if (visible.isEmpty()) {
            return 0;
        }
        Collections.sort(visible, new SuiteFixtures.TopEdgeAscendingComparator());
        TrackedViews.SuiteCardView reference = null;
        for (final TrackedViews.SuiteCardView card : visible) {
            if (nativePinned && card.mHeading && card.getTop() == 0) {
                continue;
            }
            reference = card;
            break;
        }
        if (reference == null) {
            return 0;
        }
        final int exactTop = exactTopForItemId(models, reference.mItemId);
        if (exactTop < 0) {
            return 0;
        }
        return Math.max(0, exactTop - reference.getTop());
    }

    private static int exactTopForItemId(final List<SectionModel> models, final long targetId) {
        int cursor = 0;
        for (final SectionModel model : models) {
            for (final SectionItem item : model.mItems) {
                if (item.mId == targetId) {
                    return cursor;
                }
                cursor += item.mHeading ? STICKY_HEADER_HEIGHT_PX : STICKY_ROW_HEIGHT_PX;
            }
        }
        return -1;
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
        public boolean step(final long frameTimeNanos) {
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
                        findVisibleCardByItemId(mRig.currentHost(), GRID_ANCHOR_POSITION);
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

    private static final class StickyHeadersSession implements SuiteSession {
        private static final int STAGE_WARMUP = 0;
        private static final int STAGE_SCROLL_SECTION_ONE = 1;
        private static final int STAGE_CHECK_SECTION_ONE = 2;
        private static final int STAGE_INSERT = 3;
        private static final int STAGE_VERIFY_INSERT_AND_UPDATE = 4;
        private static final int STAGE_VERIFY_UPDATE_AND_REMOVE = 5;
        private static final int STAGE_VERIFY_REMOVE_AND_SCROLL_TWO = 6;
        private static final int STAGE_RELEASE = 7;

        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;

        private StickyRig mRig;
        private int mStage = STAGE_WARMUP;
        private int mWarmupStep;
        private int mRemainingScroll;
        private int mPreviousOffsetPx;
        private int mTotalTravelPx;
        private long mInsertedItemId = -1L;
        private long mRemovedItemId = -1L;
        private boolean mSectionOnePinnedBeforeMutation;
        private boolean mSectionOneBodyBeforeMutation;
        private boolean mInsertedVisibleInHost;
        private boolean mSectionOneHeaderUpdated;
        private boolean mRemovedGoneFromHost;
        private boolean mSectionTwoPinned;
        private boolean mSectionTwoBodyVisible;
        private boolean mMeasuring;
        private long mMeasureStartNs;
        private long mFirstMoveNs;
        private double mTimeToSettleMs;

        StickyHeadersSession(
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
            mRig = createStickyRig();
            mRig.mount();
            mRemainingScroll = SECTION_ZERO_HEIGHT_PX + STICKY_ROW_HEIGHT_PX;
            if (mConfig.mRunKind != ReleaseSuiteConfig.RunKind.WARM) {
                mStage = STAGE_SCROLL_SECTION_ONE;
            }
        }

        private StickyRig createStickyRig() {
            if (mConfig.mEngine == ReleaseSuiteConfig.Engine.RECYCLER) {
                return new RecyclerStickyRig(mContext, mContainer, mConfig, mCounters);
            }
            if (ReleaseSuiteCompat.supportsPinnedSectionHeaders()) {
                return new NativePinnedStickyRig(mContext, mContainer, mConfig, mCounters);
            }
            return new OverlayParchmentStickyRig(mContext, mContainer, mConfig, mCounters);
        }

        @Override
        public boolean isMeasuring() {
            return mMeasuring;
        }

        @Override
        public boolean step(final long frameTimeNanos) {
            if (mStage == STAGE_WARMUP) {
                return stepWarmup();
            }
            if (mStage == STAGE_SCROLL_SECTION_ONE) {
                return stepScrollToSectionOne();
            }
            if (mStage == STAGE_CHECK_SECTION_ONE) {
                checkSectionOneAndStartInsert();
                return true;
            }
            if (mStage == STAGE_INSERT) {
                mInsertedVisibleInHost = mRig.containsVisibleItemId(mInsertedItemId);
                mRig.updateSectionHeader(1);
                mStage = STAGE_VERIFY_INSERT_AND_UPDATE;
                return true;
            }
            if (mStage == STAGE_VERIFY_INSERT_AND_UPDATE) {
                mRig.syncAfterLayout();
                mSectionOneHeaderUpdated = mRig.isSectionHeaderPinned(1, 1);
                mRemovedItemId = mRig.removeBodyRow(1);
                mStage = STAGE_VERIFY_UPDATE_AND_REMOVE;
                return true;
            }
            if (mStage == STAGE_VERIFY_UPDATE_AND_REMOVE) {
                mRig.syncAfterLayout();
                mRemovedGoneFromHost =
                        mRemovedItemId >= 0L && !mRig.containsVisibleItemId(mRemovedItemId);
                mRemainingScroll =
                        STICKY_HEADER_HEIGHT_PX
                                + (INITIAL_BODY_ROWS_PER_SECTION + 1) * STICKY_ROW_HEIGHT_PX;
                mPreviousOffsetPx = mRig.currentScrollOffsetPx();
                mStage = STAGE_VERIFY_REMOVE_AND_SCROLL_TWO;
                return true;
            }
            if (mStage == STAGE_VERIFY_REMOVE_AND_SCROLL_TWO) {
                return stepScrollToSectionTwo();
            }
            observeTravel();
            mRig.releaseScroll();
            mRig.syncAfterLayout();
            mSectionTwoPinned = mRig.isSectionHeaderPinned(2, 0);
            mSectionTwoBodyVisible = mRig.verifySectionBody(2);
            mTimeToSettleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mMeasureStartNs);
            return false;
        }

        private boolean stepWarmup() {
            if (mWarmupStep == 0) {
                mRig.scrollVertical(STICKY_WARMUP_DELTA_PX);
            } else if (mWarmupStep == 1) {
                mRig.scrollVertical(-STICKY_WARMUP_DELTA_PX);
            } else if (mWarmupStep == 2) {
                mRig.releaseScroll();
                mRig.syncAfterLayout();
            } else {
                mCounters.reset();
                mStage = STAGE_SCROLL_SECTION_ONE;
            }
            mWarmupStep++;
            return true;
        }

        private boolean stepScrollToSectionOne() {
            if (!mMeasuring) {
                mMeasuring = true;
                mMeasureStartNs = System.nanoTime();
                mPreviousOffsetPx = mRig.currentScrollOffsetPx();
            } else {
                observeTravel();
            }
            if (mRemainingScroll > 0) {
                final int delta = Math.min(STICKY_SCROLL_STEP_PX, mRemainingScroll);
                mRig.scrollVertical(delta);
                mRemainingScroll -= delta;
                return true;
            }
            mRig.releaseScroll();
            mStage = STAGE_CHECK_SECTION_ONE;
            return true;
        }

        private void checkSectionOneAndStartInsert() {
            observeTravel();
            mRig.syncAfterLayout();
            mSectionOnePinnedBeforeMutation = mRig.isSectionHeaderPinned(1, 0);
            mSectionOneBodyBeforeMutation = mRig.verifySectionBody(1);
            mInsertedItemId = mRig.insertBodyRows(1, MUTATION_INSERT_COUNT);
            mStage = STAGE_INSERT;
        }

        private boolean stepScrollToSectionTwo() {
            observeTravel();
            if (mRemainingScroll > 0) {
                final int delta = Math.min(STICKY_SCROLL_STEP_PX, mRemainingScroll);
                mRig.scrollVertical(delta);
                mRemainingScroll -= delta;
                return true;
            }
            mStage = STAGE_RELEASE;
            return true;
        }

        private void observeTravel() {
            mRig.syncAfterLayout();
            final int currentOffset = mRig.currentScrollOffsetPx();
            final int delta = Math.abs(currentOffset - mPreviousOffsetPx);
            if (delta > 0 && mFirstMoveNs == 0L) {
                mFirstMoveNs = System.nanoTime();
            }
            mTotalTravelPx += delta;
            mPreviousOffsetPx = currentOffset;
        }

        @Override
        public SuiteFixtures.WorkloadOutcome finish() {
            final double inputToVisibleMs =
                    mFirstMoveNs == 0L
                            ? 0.0
                            : BenchmarkTelemetry.nanosToMs(mFirstMoveNs - mMeasureStartNs);
            final boolean headingAccessibilityOk =
                    mRig.verifyStickyAccessibility(mConfig.mFontScale);
            final boolean focusOk = SuiteFixtures.verifyFocusParity(mRig.scrollHost());
            final boolean geometryOk =
                    mSectionOnePinnedBeforeMutation
                            && mSectionOneBodyBeforeMutation
                            && mInsertedVisibleInHost
                            && mSectionOneHeaderUpdated
                            && mRemovedGoneFromHost
                            && mSectionTwoPinned
                            && mSectionTwoBodyVisible
                            && mTotalTravelPx > SECTION_ZERO_HEIGHT_PX;
            final boolean settled = geometryOk && !mRig.scrollHost().isLayoutRequested();
            final Map<String, Object> capabilities = new LinkedHashMap<>();
            capabilities.put("nativePinnedHeadersSupported", mRig.usesNativePinnedHeaders());
            capabilities.put("sectionOnePinnedBeforeMutation", mSectionOnePinnedBeforeMutation);
            capabilities.put("sectionOneBodyBeforeMutation", mSectionOneBodyBeforeMutation);
            capabilities.put("insertedVisibleInHost", mInsertedVisibleInHost);
            capabilities.put("sectionOneHeaderUpdated", mSectionOneHeaderUpdated);
            capabilities.put("removedGoneFromHost", mRemovedGoneFromHost);
            capabilities.put("sectionTwoPinned", mSectionTwoPinned);
            capabilities.put("sectionTwoBodyVisible", mSectionTwoBodyVisible);
            return new SuiteFixtures.WorkloadOutcome(
                    mTotalTravelPx,
                    inputToVisibleMs,
                    mTimeToSettleMs,
                    geometryOk,
                    focusOk,
                    headingAccessibilityOk,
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
        private int mCurrentLanes = NARROW_LANES;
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
            mCurrentLanes = NARROW_LANES;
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
                resizeInPlace(widthPx, heightPx, targetLanes);
            } else {
                recreateFixedGrid(widthPx, heightPx, targetLanes);
            }
        }

        private void resizeInPlace(final int widthPx, final int heightPx, final int targetLanes) {
            final ViewGroup.LayoutParams params = mGrid.getLayoutParams();
            params.width = widthPx;
            params.height = heightPx;
            mGrid.setLayoutParams(params);
            SuiteFixtures.measureAndLayout(mContainer, widthPx, heightPx);
            mCurrentLanes = targetLanes;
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
            mCurrentLanes = targetLanes;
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
            return ReleaseSuiteCompat.resolvedLaneCount(mGrid, mCurrentLanes);
        }

        @Override
        public boolean isPositionVisible(final int position) {
            return findVisibleCardByItemId(mGrid, position) != null;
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
            return findVisibleCardByItemId(mRecycler, position) != null;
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

    private interface StickyRig {
        void mount();

        void scrollVertical(int deltaPx);

        void releaseScroll();

        void syncAfterLayout();

        int currentScrollOffsetPx();

        long insertBodyRows(int sectionIndex, int count);

        void updateSectionHeader(int sectionIndex);

        long removeBodyRow(int sectionIndex);

        boolean isSectionHeaderPinned(int sectionIndex, int expectedRevision);

        boolean verifySectionBody(int sectionIndex);

        boolean containsVisibleItemId(long itemId);

        boolean verifyStickyAccessibility(float expectedFontScale);

        boolean usesNativePinnedHeaders();

        ViewGroup scrollHost();
    }

    private static final class SectionModel {
        final int mSectionIndex;
        final List<SectionItem> mItems = new ArrayList<>();
        int mNextId;
        int mHeaderRevision;

        SectionModel(final int sectionIndex, final int bodyRows) {
            mSectionIndex = sectionIndex;
            mItems.add(new SectionItem(sectionIndex * SECTION_ID_STRIDE, true, sectionIndex, 0));
            for (int row = 0; row < bodyRows; row++) {
                mNextId++;
                mItems.add(
                        new SectionItem(
                                sectionIndex * SECTION_ID_STRIDE + mNextId, false, mNextId, 0));
            }
        }
    }

    private static final class SectionItem {
        final long mId;
        final boolean mHeading;
        final int mOrdinal;
        int mRevision;

        SectionItem(final long id, final boolean heading, final int ordinal, final int revision) {
            mId = id;
            mHeading = heading;
            mOrdinal = ordinal;
            mRevision = revision;
        }
    }

    private static final class ParchmentSectionChildAdapter extends IncrementalAdapter {
        private final SectionModel mModel;
        private final ReleaseSuiteConfig.ContentProfile mProfile;
        private final SuiteCounters mCounters;
        private final boolean mExplicitHeights;

        ParchmentSectionChildAdapter(
                final SectionModel model,
                final ReleaseSuiteConfig.ContentProfile profile,
                final SuiteCounters counters,
                final boolean explicitHeights) {
            mModel = model;
            mProfile = profile;
            mCounters = counters;
            mExplicitHeights = explicitHeights;
        }

        @Override
        public int getCount() {
            return mModel.mItems.size();
        }

        @Override
        public Object getItem(final int position) {
            return mModel.mItems.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mModel.mItems.get(position).mId;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return mModel.mItems.get(position).mHeading ? 0 : 1;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final SectionItem item = mModel.mItems.get(position);
            final int height = item.mHeading ? STICKY_HEADER_HEIGHT_PX : STICKY_ROW_HEIGHT_PX;
            final TrackedViews.SuiteCardView card;
            if (convertView instanceof TrackedViews.SuiteCardView) {
                card = (TrackedViews.SuiteCardView) convertView;
                if (mExplicitHeights && card.getLayoutParams() != null) {
                    card.getLayoutParams().height = height;
                }
            } else {
                card = new TrackedViews.SuiteCardView(parent.getContext());
                card.setCounters(mCounters);
                final int layoutHeight =
                        mExplicitHeights ? height : ViewGroup.LayoutParams.MATCH_PARENT;
                card.setLayoutParams(
                        new ViewGroup.LayoutParams(STICKY_VIEWPORT_WIDTH_PX, layoutHeight));
                mCounters.mCreates++;
            }
            final String text =
                    SuiteFixtures.itemText(item.mOrdinal, item.mRevision, mProfile, item.mHeading);
            card.bindContent(position, item.mId, item.mRevision, text, item.mHeading);
            mCounters.mBinds++;
            return card;
        }

        long insertBodyRows(final int count) {
            long lastInsertedId = -1L;
            for (int index = 0; index < count; index++) {
                mModel.mNextId++;
                lastInsertedId = mModel.mSectionIndex * SECTION_ID_STRIDE + mModel.mNextId;
                mModel.mItems.add(
                        MUTATION_INSERT_INDEX,
                        new SectionItem(lastInsertedId, false, mModel.mNextId, 0));
            }
            notifyItemRangeInserted(MUTATION_INSERT_INDEX, count);
            return lastInsertedId;
        }

        void updateHeader() {
            mModel.mHeaderRevision++;
            final SectionItem header = mModel.mItems.get(0);
            header.mRevision = mModel.mHeaderRevision;
            notifyItemRangeChanged(0, 1, null);
        }

        long removeBodyRow() {
            if (mModel.mItems.size() <= MUTATION_INSERT_INDEX + 1) {
                return -1L;
            }
            final SectionItem removed = mModel.mItems.remove(MUTATION_INSERT_INDEX);
            notifyItemRangeRemoved(MUTATION_INSERT_INDEX, 1);
            return removed.mId;
        }
    }

    private static final class NativePinnedStickyRig implements StickyRig {
        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final List<SectionModel> mModels = new ArrayList<>();
        private final List<ParchmentSectionChildAdapter> mChildAdapters = new ArrayList<>();
        private final SectionAdapter mSections =
                new SectionAdapter(
                        2, SectionAdapter.StableIdMode.SHARED, SectionAdapter.ViewTypeMode.SHARED);
        private TrackedViews.TrackedGridPatternView mPatternView;
        private SuiteFixtures.ControllerDrag mDrag;

        NativePinnedStickyRig(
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
        public void mount() {
            mContainer.removeAllViews();
            mModels.clear();
            mChildAdapters.clear();
            for (int section = 0; section < SECTION_COUNT; section++) {
                final SectionModel model = new SectionModel(section, INITIAL_BODY_ROWS_PER_SECTION);
                mModels.add(model);
                final ParchmentSectionChildAdapter adapter =
                        new ParchmentSectionChildAdapter(
                                model, mConfig.mContentProfile, mCounters, false);
                mChildAdapters.add(adapter);
                mSections.insertSection(section, adapter);
            }
            mPatternView =
                    SuiteFixtures.inflateTrackedPattern(
                            mContext, mContainer, R.layout.suite_vertical_pattern);
            mPatternView.setCounters(mCounters);
            BenchmarkAdapter.configure(mPatternView, mConfig.mCacheSize, mConfig.mPrefetchCount);
            ReleaseSuiteCompat.installPinnedSectionHeaders(mPatternView, STICKY_HEADER_HEIGHT_PX);
            mPatternView.setAdapter(mSections);
            mDrag = new SuiteFixtures.ControllerDrag(mPatternView.mController, true);
            mContainer.addView(
                    mPatternView,
                    new FrameLayout.LayoutParams(
                            STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX));
            SuiteFixtures.measureAndLayout(
                    mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
        }

        @Override
        public void scrollVertical(final int deltaPx) {
            mDrag.scroll(0, deltaPx);
        }

        @Override
        public void releaseScroll() {
            mDrag.release();
        }

        @Override
        public void syncAfterLayout() {
            if (mPatternView.isLayoutRequested()) {
                SuiteFixtures.measureAndLayout(
                        mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
            }
        }

        @Override
        public int currentScrollOffsetPx() {
            return measureVerticalScrollOffsetPx(mPatternView, mModels, true);
        }

        @Override
        public long insertBodyRows(final int sectionIndex, final int count) {
            final long insertedId = mChildAdapters.get(sectionIndex).insertBodyRows(count);
            SuiteFixtures.measureAndLayout(
                    mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
            return insertedId;
        }

        @Override
        public void updateSectionHeader(final int sectionIndex) {
            mChildAdapters.get(sectionIndex).updateHeader();
            SuiteFixtures.measureAndLayout(
                    mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
        }

        @Override
        public long removeBodyRow(final int sectionIndex) {
            final long removedId = mChildAdapters.get(sectionIndex).removeBodyRow();
            SuiteFixtures.measureAndLayout(
                    mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
            return removedId;
        }

        @Override
        public boolean isSectionHeaderPinned(final int sectionIndex, final int expectedRevision) {
            final String expected =
                    SuiteFixtures.itemText(
                            sectionIndex, expectedRevision, mConfig.mContentProfile, true);
            for (final TrackedViews.SuiteCardView card : SuiteFixtures.visibleCards(mPatternView)) {
                final boolean matches =
                        card.mHeading
                                && card.getTop() == 0
                                && card.getHeight() == STICKY_HEADER_HEIGHT_PX
                                && expected.contentEquals(card.labelView().getText());
                if (matches) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean verifySectionBody(final int sectionIndex) {
            return verifySectionBodyVisible(mPatternView, sectionIndex, true);
        }

        @Override
        public boolean containsVisibleItemId(final long itemId) {
            return findVisibleCardByItemId(mPatternView, itemId) != null;
        }

        @Override
        public boolean verifyStickyAccessibility(final float expectedFontScale) {
            return SuiteFixtures.verifyAccessibilityParity(mPatternView, expectedFontScale, true);
        }

        @Override
        public boolean usesNativePinnedHeaders() {
            return true;
        }

        @Override
        public ViewGroup scrollHost() {
            return mPatternView;
        }
    }

    private static final class OverlayParchmentStickyRig implements StickyRig {
        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final List<SectionModel> mModels = new ArrayList<>();
        private final List<ParchmentSectionChildAdapter> mChildAdapters = new ArrayList<>();
        private final SectionAdapter mSections =
                new SectionAdapter(
                        2, SectionAdapter.StableIdMode.SHARED, SectionAdapter.ViewTypeMode.SHARED);
        private TrackedViews.TrackedListView mList;
        private TrackedViews.SuiteCardView mOverlayHeader;
        private SuiteFixtures.ControllerDrag mDrag;

        OverlayParchmentStickyRig(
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
        public void mount() {
            mContainer.removeAllViews();
            mModels.clear();
            mChildAdapters.clear();
            for (int section = 0; section < SECTION_COUNT; section++) {
                final SectionModel model = new SectionModel(section, INITIAL_BODY_ROWS_PER_SECTION);
                mModels.add(model);
                final ParchmentSectionChildAdapter adapter =
                        new ParchmentSectionChildAdapter(
                                model, mConfig.mContentProfile, mCounters, true);
                mChildAdapters.add(adapter);
                mSections.insertSection(section, adapter);
            }
            final FrameLayout stage = new FrameLayout(mContext);
            mList = SuiteFixtures.inflateTrackedList(mContext, stage, R.layout.suite_vertical_list);
            mList.setCounters(mCounters);
            BenchmarkAdapter.configure(mList, mConfig.mCacheSize, mConfig.mPrefetchCount);
            mList.setAdapter(mSections);
            mDrag = new SuiteFixtures.ControllerDrag(mList.mController, true);
            mOverlayHeader = new TrackedViews.SuiteCardView(mContext);
            mOverlayHeader.setCounters(mCounters);
            stage.addView(
                    mList,
                    new FrameLayout.LayoutParams(
                            STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX));
            stage.addView(
                    mOverlayHeader,
                    new FrameLayout.LayoutParams(
                            STICKY_VIEWPORT_WIDTH_PX, STICKY_HEADER_HEIGHT_PX));
            mContainer.addView(
                    stage,
                    new FrameLayout.LayoutParams(
                            STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX));
            SuiteFixtures.measureAndLayout(
                    mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
            syncOverlayFromHost();
        }

        @Override
        public void scrollVertical(final int deltaPx) {
            mDrag.scroll(0, deltaPx);
        }

        @Override
        public void releaseScroll() {
            mDrag.release();
        }

        @Override
        public void syncAfterLayout() {
            if (mList.isLayoutRequested()) {
                SuiteFixtures.measureAndLayout(
                        mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
            }
            syncOverlayFromHost();
        }

        @Override
        public int currentScrollOffsetPx() {
            return measureVerticalScrollOffsetPx(mList, mModels, false);
        }

        @Override
        public long insertBodyRows(final int sectionIndex, final int count) {
            final long insertedId = mChildAdapters.get(sectionIndex).insertBodyRows(count);
            SuiteFixtures.measureAndLayout(
                    mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
            syncOverlayFromHost();
            return insertedId;
        }

        @Override
        public void updateSectionHeader(final int sectionIndex) {
            mChildAdapters.get(sectionIndex).updateHeader();
            SuiteFixtures.measureAndLayout(
                    mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
            syncOverlayFromHost();
        }

        @Override
        public long removeBodyRow(final int sectionIndex) {
            final long removedId = mChildAdapters.get(sectionIndex).removeBodyRow();
            SuiteFixtures.measureAndLayout(
                    mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
            syncOverlayFromHost();
            return removedId;
        }

        private void syncOverlayFromHost() {
            final TrackedViews.SuiteCardView first = firstVisibleVerticalCard(mList);
            if (first == null) {
                return;
            }
            final int activeSection = (int) (first.mItemId / SECTION_ID_STRIDE);
            if (activeSection < 0 || activeSection >= mModels.size()) {
                return;
            }
            final SectionItem header = mModels.get(activeSection).mItems.get(0);
            final String text =
                    SuiteFixtures.itemText(
                            header.mOrdinal, header.mRevision, mConfig.mContentProfile, true);
            mOverlayHeader.bindContent(0, header.mId, header.mRevision, text, true);
        }

        @Override
        public boolean isSectionHeaderPinned(final int sectionIndex, final int expectedRevision) {
            final String expected =
                    SuiteFixtures.itemText(
                            sectionIndex, expectedRevision, mConfig.mContentProfile, true);
            return mOverlayHeader.getTop() == 0
                    && mOverlayHeader.getHeight() == STICKY_HEADER_HEIGHT_PX
                    && expected.contentEquals(mOverlayHeader.labelView().getText());
        }

        @Override
        public boolean verifySectionBody(final int sectionIndex) {
            return verifySectionBodyVisible(mList, sectionIndex, false);
        }

        @Override
        public boolean containsVisibleItemId(final long itemId) {
            return findVisibleCardByItemId(mList, itemId) != null;
        }

        @Override
        public boolean verifyStickyAccessibility(final float expectedFontScale) {
            final boolean listOk =
                    SuiteFixtures.verifyAccessibilityParity(mList, expectedFontScale, true);
            final AccessibilityNodeInfo overlayNode = mOverlayHeader.createAccessibilityNodeInfo();
            return listOk && overlayNode != null && overlayNode.isHeading();
        }

        @Override
        public boolean usesNativePinnedHeaders() {
            return false;
        }

        @Override
        public ViewGroup scrollHost() {
            return mList;
        }
    }

    private static final class RecyclerStickyRig implements StickyRig {
        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final List<SectionModel> mModels = new ArrayList<>();
        private TrackedViews.TrackedRecyclerView mRecycler;
        private FlatSectionRecyclerAdapter mAdapter;
        private TrackedViews.SuiteCardView mOverlayHeader;

        RecyclerStickyRig(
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
        public void mount() {
            mContainer.removeAllViews();
            mModels.clear();
            for (int section = 0; section < SECTION_COUNT; section++) {
                mModels.add(new SectionModel(section, INITIAL_BODY_ROWS_PER_SECTION));
            }
            final FrameLayout stage = new FrameLayout(mContext);
            mRecycler = new TrackedViews.TrackedRecyclerView(mContext);
            mRecycler.setCounters(mCounters);
            final LinearLayoutManager layout =
                    new LinearLayoutManager(mContext, RecyclerView.VERTICAL, false);
            layout.setItemPrefetchEnabled(mConfig.mPrefetchCount > 0);
            mRecycler.setLayoutManager(layout);
            mRecycler.setItemViewCacheSize(mConfig.mCacheSize);
            mRecycler.setItemAnimator(null);
            mAdapter = new FlatSectionRecyclerAdapter(mModels, mConfig.mContentProfile, mCounters);
            mRecycler.setAdapter(mAdapter);
            mOverlayHeader = new TrackedViews.SuiteCardView(mContext);
            mOverlayHeader.setCounters(mCounters);
            stage.addView(
                    mRecycler,
                    new FrameLayout.LayoutParams(
                            STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX));
            stage.addView(
                    mOverlayHeader,
                    new FrameLayout.LayoutParams(
                            STICKY_VIEWPORT_WIDTH_PX, STICKY_HEADER_HEIGHT_PX));
            mContainer.addView(
                    stage,
                    new FrameLayout.LayoutParams(
                            STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX));
            SuiteFixtures.measureAndLayout(
                    mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
            syncOverlayFromHost();
        }

        @Override
        public void scrollVertical(final int deltaPx) {
            mRecycler.scrollBy(0, deltaPx);
            syncOverlayFromHost();
        }

        @Override
        public void releaseScroll() {}

        @Override
        public void syncAfterLayout() {
            if (mRecycler.isLayoutRequested()) {
                SuiteFixtures.measureAndLayout(
                        mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
            }
            syncOverlayFromHost();
        }

        @Override
        public int currentScrollOffsetPx() {
            return measureVerticalScrollOffsetPx(mRecycler, mModels, false);
        }

        @Override
        public long insertBodyRows(final int sectionIndex, final int count) {
            final int flatBase = flatSectionStart(mModels, sectionIndex);
            final SectionModel model = mModels.get(sectionIndex);
            long lastInsertedId = -1L;
            for (int index = 0; index < count; index++) {
                model.mNextId++;
                lastInsertedId = sectionIndex * SECTION_ID_STRIDE + model.mNextId;
                model.mItems.add(
                        MUTATION_INSERT_INDEX,
                        new SectionItem(lastInsertedId, false, model.mNextId, 0));
            }
            mAdapter.notifyItemRangeInserted(flatBase + MUTATION_INSERT_INDEX, count);
            SuiteFixtures.measureAndLayout(
                    mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
            syncOverlayFromHost();
            return lastInsertedId;
        }

        @Override
        public void updateSectionHeader(final int sectionIndex) {
            final int flatBase = flatSectionStart(mModels, sectionIndex);
            final SectionModel model = mModels.get(sectionIndex);
            model.mHeaderRevision++;
            model.mItems.get(0).mRevision = model.mHeaderRevision;
            mAdapter.notifyItemChanged(flatBase);
            SuiteFixtures.measureAndLayout(
                    mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
            syncOverlayFromHost();
        }

        @Override
        public long removeBodyRow(final int sectionIndex) {
            final int flatBase = flatSectionStart(mModels, sectionIndex);
            final SectionModel model = mModels.get(sectionIndex);
            if (model.mItems.size() <= MUTATION_INSERT_INDEX + 1) {
                return -1L;
            }
            final SectionItem removed = model.mItems.remove(MUTATION_INSERT_INDEX);
            mAdapter.notifyItemRemoved(flatBase + MUTATION_INSERT_INDEX);
            SuiteFixtures.measureAndLayout(
                    mContainer, STICKY_VIEWPORT_WIDTH_PX, STICKY_VIEWPORT_HEIGHT_PX);
            syncOverlayFromHost();
            return removed.mId;
        }

        private void syncOverlayFromHost() {
            final TrackedViews.SuiteCardView first = firstVisibleVerticalCard(mRecycler);
            if (first == null) {
                return;
            }
            final int activeSection = (int) (first.mItemId / SECTION_ID_STRIDE);
            if (activeSection < 0 || activeSection >= mModels.size()) {
                return;
            }
            final SectionItem header = mModels.get(activeSection).mItems.get(0);
            final String text =
                    SuiteFixtures.itemText(
                            header.mOrdinal, header.mRevision, mConfig.mContentProfile, true);
            mOverlayHeader.bindContent(0, header.mId, header.mRevision, text, true);
        }

        @Override
        public boolean isSectionHeaderPinned(final int sectionIndex, final int expectedRevision) {
            final String expected =
                    SuiteFixtures.itemText(
                            sectionIndex, expectedRevision, mConfig.mContentProfile, true);
            return mOverlayHeader.getTop() == 0
                    && mOverlayHeader.getHeight() == STICKY_HEADER_HEIGHT_PX
                    && expected.contentEquals(mOverlayHeader.labelView().getText());
        }

        @Override
        public boolean verifySectionBody(final int sectionIndex) {
            return verifySectionBodyVisible(mRecycler, sectionIndex, false);
        }

        @Override
        public boolean containsVisibleItemId(final long itemId) {
            return findVisibleCardByItemId(mRecycler, itemId) != null;
        }

        @Override
        public boolean verifyStickyAccessibility(final float expectedFontScale) {
            final boolean listOk =
                    SuiteFixtures.verifyAccessibilityParity(mRecycler, expectedFontScale, true);
            final AccessibilityNodeInfo node = mOverlayHeader.createAccessibilityNodeInfo();
            return listOk && node != null && node.isHeading();
        }

        @Override
        public boolean usesNativePinnedHeaders() {
            return false;
        }

        @Override
        public ViewGroup scrollHost() {
            return mRecycler;
        }
    }

    private static int flatSectionStart(final List<SectionModel> models, final int targetSection) {
        int total = 0;
        for (int index = 0; index < targetSection; index++) {
            total += models.get(index).mItems.size();
        }
        return total;
    }

    private static final class FlatSectionRecyclerAdapter
            extends RecyclerView.Adapter<SuiteFixtures.CardViewHolder> {
        private final List<SectionModel> mModels;
        private final ReleaseSuiteConfig.ContentProfile mProfile;
        private final SuiteCounters mCounters;

        FlatSectionRecyclerAdapter(
                final List<SectionModel> models,
                final ReleaseSuiteConfig.ContentProfile profile,
                final SuiteCounters counters) {
            mModels = models;
            mProfile = profile;
            mCounters = counters;
            setHasStableIds(true);
        }

        private SectionItem itemAt(final int flatPosition) {
            int remaining = flatPosition;
            for (final SectionModel model : mModels) {
                if (remaining < model.mItems.size()) {
                    return model.mItems.get(remaining);
                }
                remaining -= model.mItems.size();
            }
            throw new IndexOutOfBoundsException("Flat position " + flatPosition);
        }

        @Override
        public int getItemCount() {
            int total = 0;
            for (final SectionModel model : mModels) {
                total += model.mItems.size();
            }
            return total;
        }

        @Override
        public long getItemId(final int position) {
            return itemAt(position).mId;
        }

        @Override
        public int getItemViewType(final int position) {
            return itemAt(position).mHeading ? 0 : 1;
        }

        @Override
        public SuiteFixtures.CardViewHolder onCreateViewHolder(
                final ViewGroup parent, final int viewType) {
            final int height = viewType == 0 ? STICKY_HEADER_HEIGHT_PX : STICKY_ROW_HEIGHT_PX;
            final TrackedViews.SuiteCardView card =
                    new TrackedViews.SuiteCardView(parent.getContext());
            card.setCounters(mCounters);
            card.setLayoutParams(new RecyclerView.LayoutParams(STICKY_VIEWPORT_WIDTH_PX, height));
            mCounters.mCreates++;
            return new SuiteFixtures.CardViewHolder(card);
        }

        @Override
        public void onBindViewHolder(
                final SuiteFixtures.CardViewHolder holder, final int position) {
            final SectionItem item = itemAt(position);
            final String text =
                    SuiteFixtures.itemText(item.mOrdinal, item.mRevision, mProfile, item.mHeading);
            holder.mCard.bindContent(position, item.mId, item.mRevision, text, item.mHeading);
            mCounters.mBinds++;
        }
    }
}
