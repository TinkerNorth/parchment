// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class StickyHeadersWorkloads {
    static final int SECTION_COUNT = 8;
    static final int INITIAL_BODY_ROWS_PER_SECTION = 10;
    static final long SECTION_ID_STRIDE = 1000L;
    static final int MUTATION_INSERT_INDEX = 2;
    static final int MUTATION_INSERT_COUNT = 2;
    static final int STICKY_VIEWPORT_WIDTH_PX = 240;
    static final int STICKY_VIEWPORT_HEIGHT_PX = 360;
    static final int STICKY_HEADER_HEIGHT_PX = 48;
    static final int STICKY_ROW_HEIGHT_PX = 60;
    private static final int STICKY_SCROLL_STEP_PX = 84;
    private static final int STICKY_WARMUP_DELTA_PX = 120;
    private static final int SECTION_ZERO_HEIGHT_PX =
            STICKY_HEADER_HEIGHT_PX + INITIAL_BODY_ROWS_PER_SECTION * STICKY_ROW_HEIGHT_PX;

    private StickyHeadersWorkloads() {}

    static SuiteSession createStickyHeadersMutation(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        return new StickyHeadersSession(context, container, config, counters);
    }

    static boolean verifySectionBodyVisible(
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

    static int measureVerticalScrollOffsetPx(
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

    static int flatSectionStart(final List<SectionModel> models, final int targetSection) {
        int total = 0;
        for (int index = 0; index < targetSection; index++) {
            total += models.get(index).mItems.size();
        }
        return total;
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

    interface StickyRig {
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

    static final class SectionModel {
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

    static final class SectionItem {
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
            mRig = StickyHeaderRigs.create(mContext, mContainer, mConfig, mCounters);
            mRig.mount();
            mRemainingScroll = SECTION_ZERO_HEIGHT_PX + STICKY_ROW_HEIGHT_PX;
            if (mConfig.mRunKind != ReleaseSuiteConfig.RunKind.WARM) {
                mStage = STAGE_SCROLL_SECTION_ONE;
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
}
