// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.benchmark.StickyHeaderAdapters.FlatSectionRecyclerAdapter;
import mobi.parchment.benchmark.StickyHeaderAdapters.ParchmentSectionChildAdapter;
import mobi.parchment.benchmark.StickyHeadersWorkloads.SectionItem;
import mobi.parchment.benchmark.StickyHeadersWorkloads.SectionModel;
import mobi.parchment.benchmark.StickyHeadersWorkloads.StickyRig;
import mobi.parchment.widget.adapterview.SectionAdapter;

final class StickyHeaderRigs {
    private StickyHeaderRigs() {}

    static StickyRig create(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        if (config.mEngine == ReleaseSuiteConfig.Engine.RECYCLER) {
            return new RecyclerStickyRig(context, container, config, counters);
        }
        if (ReleaseSuiteCompat.supportsPinnedSectionHeaders()) {
            return new NativePinnedStickyRig(context, container, config, counters);
        }
        return new OverlayParchmentStickyRig(context, container, config, counters);
    }

    private static void layoutStickyContainer(final FrameLayout container) {
        SuiteFixtures.measureAndLayout(
                container,
                StickyHeadersWorkloads.STICKY_VIEWPORT_WIDTH_PX,
                StickyHeadersWorkloads.STICKY_VIEWPORT_HEIGHT_PX);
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
            for (int section = 0; section < StickyHeadersWorkloads.SECTION_COUNT; section++) {
                final SectionModel model =
                        new SectionModel(
                                section, StickyHeadersWorkloads.INITIAL_BODY_ROWS_PER_SECTION);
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
            ReleaseSuiteCompat.installPinnedSectionHeaders(
                    mPatternView, StickyHeadersWorkloads.STICKY_HEADER_HEIGHT_PX);
            mPatternView.setAdapter(mSections);
            mDrag = new SuiteFixtures.ControllerDrag(mPatternView.mController, true);
            mContainer.addView(
                    mPatternView,
                    new FrameLayout.LayoutParams(
                            StickyHeadersWorkloads.STICKY_VIEWPORT_WIDTH_PX,
                            StickyHeadersWorkloads.STICKY_VIEWPORT_HEIGHT_PX));
            layoutStickyContainer(mContainer);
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
                layoutStickyContainer(mContainer);
            }
        }

        @Override
        public int currentScrollOffsetPx() {
            return StickyHeadersWorkloads.measureVerticalScrollOffsetPx(
                    mPatternView, mModels, true);
        }

        @Override
        public long insertBodyRows(final int sectionIndex, final int count) {
            final long insertedId = mChildAdapters.get(sectionIndex).insertBodyRows(count);
            layoutStickyContainer(mContainer);
            return insertedId;
        }

        @Override
        public void updateSectionHeader(final int sectionIndex) {
            mChildAdapters.get(sectionIndex).updateHeader();
            layoutStickyContainer(mContainer);
        }

        @Override
        public long removeBodyRow(final int sectionIndex) {
            final long removedId = mChildAdapters.get(sectionIndex).removeBodyRow();
            layoutStickyContainer(mContainer);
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
                                && card.getHeight()
                                        == StickyHeadersWorkloads.STICKY_HEADER_HEIGHT_PX
                                && expected.contentEquals(card.labelView().getText());
                if (matches) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean verifySectionBody(final int sectionIndex) {
            return StickyHeadersWorkloads.verifySectionBodyVisible(
                    mPatternView, sectionIndex, true);
        }

        @Override
        public boolean containsVisibleItemId(final long itemId) {
            return SuiteHostFixtures.findVisibleCardByItemId(mPatternView, itemId) != null;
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

    private abstract static class OverlayStickyRig implements StickyRig {
        final Context mContext;
        final FrameLayout mContainer;
        final ReleaseSuiteConfig mConfig;
        final SuiteCounters mCounters;
        final List<SectionModel> mModels = new ArrayList<>();
        private TrackedViews.SuiteCardView mOverlayHeader;

        OverlayStickyRig(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mCounters = counters;
        }

        final void mountOverlayStage(final ViewGroup host) {
            final FrameLayout stage = new FrameLayout(mContext);
            mOverlayHeader = new TrackedViews.SuiteCardView(mContext);
            mOverlayHeader.setCounters(mCounters);
            stage.addView(
                    host,
                    new FrameLayout.LayoutParams(
                            StickyHeadersWorkloads.STICKY_VIEWPORT_WIDTH_PX,
                            StickyHeadersWorkloads.STICKY_VIEWPORT_HEIGHT_PX));
            stage.addView(
                    mOverlayHeader,
                    new FrameLayout.LayoutParams(
                            StickyHeadersWorkloads.STICKY_VIEWPORT_WIDTH_PX,
                            StickyHeadersWorkloads.STICKY_HEADER_HEIGHT_PX));
            mContainer.addView(
                    stage,
                    new FrameLayout.LayoutParams(
                            StickyHeadersWorkloads.STICKY_VIEWPORT_WIDTH_PX,
                            StickyHeadersWorkloads.STICKY_VIEWPORT_HEIGHT_PX));
            layoutStickyContainer(mContainer);
            syncOverlayFromHost();
        }

        final void syncOverlayFromHost() {
            final TrackedViews.SuiteCardView first =
                    SuiteHostFixtures.firstVisibleVerticalCard(scrollHost());
            if (first == null) {
                return;
            }
            final int activeSection =
                    (int) (first.mItemId / StickyHeadersWorkloads.SECTION_ID_STRIDE);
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
        public void syncAfterLayout() {
            if (scrollHost().isLayoutRequested()) {
                layoutStickyContainer(mContainer);
            }
            syncOverlayFromHost();
        }

        @Override
        public int currentScrollOffsetPx() {
            return StickyHeadersWorkloads.measureVerticalScrollOffsetPx(
                    scrollHost(), mModels, false);
        }

        @Override
        public boolean isSectionHeaderPinned(final int sectionIndex, final int expectedRevision) {
            final String expected =
                    SuiteFixtures.itemText(
                            sectionIndex, expectedRevision, mConfig.mContentProfile, true);
            return mOverlayHeader.getTop() == 0
                    && mOverlayHeader.getHeight() == StickyHeadersWorkloads.STICKY_HEADER_HEIGHT_PX
                    && expected.contentEquals(mOverlayHeader.labelView().getText());
        }

        @Override
        public boolean verifySectionBody(final int sectionIndex) {
            return StickyHeadersWorkloads.verifySectionBodyVisible(
                    scrollHost(), sectionIndex, false);
        }

        @Override
        public boolean containsVisibleItemId(final long itemId) {
            return SuiteHostFixtures.findVisibleCardByItemId(scrollHost(), itemId) != null;
        }

        @Override
        public boolean verifyStickyAccessibility(final float expectedFontScale) {
            final boolean listOk =
                    SuiteFixtures.verifyAccessibilityParity(scrollHost(), expectedFontScale, true);
            final AccessibilityNodeInfo node = mOverlayHeader.createAccessibilityNodeInfo();
            return listOk && node != null && node.isHeading();
        }

        @Override
        public boolean usesNativePinnedHeaders() {
            return false;
        }
    }

    private static final class OverlayParchmentStickyRig extends OverlayStickyRig {
        private final List<ParchmentSectionChildAdapter> mChildAdapters = new ArrayList<>();
        private final SectionAdapter mSections =
                new SectionAdapter(
                        2, SectionAdapter.StableIdMode.SHARED, SectionAdapter.ViewTypeMode.SHARED);
        private TrackedViews.TrackedListView mList;
        private SuiteFixtures.ControllerDrag mDrag;

        OverlayParchmentStickyRig(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters) {
            super(context, container, config, counters);
        }

        @Override
        public void mount() {
            mContainer.removeAllViews();
            mModels.clear();
            mChildAdapters.clear();
            for (int section = 0; section < StickyHeadersWorkloads.SECTION_COUNT; section++) {
                final SectionModel model =
                        new SectionModel(
                                section, StickyHeadersWorkloads.INITIAL_BODY_ROWS_PER_SECTION);
                mModels.add(model);
                final ParchmentSectionChildAdapter adapter =
                        new ParchmentSectionChildAdapter(
                                model, mConfig.mContentProfile, mCounters, true);
                mChildAdapters.add(adapter);
                mSections.insertSection(section, adapter);
            }
            mList =
                    SuiteFixtures.inflateTrackedList(
                            mContext, mContainer, R.layout.suite_vertical_list);
            mList.setCounters(mCounters);
            BenchmarkAdapter.configure(mList, mConfig.mCacheSize, mConfig.mPrefetchCount);
            mList.setAdapter(mSections);
            mDrag = new SuiteFixtures.ControllerDrag(mList.mController, true);
            mountOverlayStage(mList);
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
        public long insertBodyRows(final int sectionIndex, final int count) {
            final long insertedId = mChildAdapters.get(sectionIndex).insertBodyRows(count);
            layoutStickyContainer(mContainer);
            syncOverlayFromHost();
            return insertedId;
        }

        @Override
        public void updateSectionHeader(final int sectionIndex) {
            mChildAdapters.get(sectionIndex).updateHeader();
            layoutStickyContainer(mContainer);
            syncOverlayFromHost();
        }

        @Override
        public long removeBodyRow(final int sectionIndex) {
            final long removedId = mChildAdapters.get(sectionIndex).removeBodyRow();
            layoutStickyContainer(mContainer);
            syncOverlayFromHost();
            return removedId;
        }

        @Override
        public ViewGroup scrollHost() {
            return mList;
        }
    }

    private static final class RecyclerStickyRig extends OverlayStickyRig {
        private TrackedViews.TrackedRecyclerView mRecycler;
        private FlatSectionRecyclerAdapter mAdapter;

        RecyclerStickyRig(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters) {
            super(context, container, config, counters);
        }

        @Override
        public void mount() {
            mContainer.removeAllViews();
            mModels.clear();
            for (int section = 0; section < StickyHeadersWorkloads.SECTION_COUNT; section++) {
                mModels.add(
                        new SectionModel(
                                section, StickyHeadersWorkloads.INITIAL_BODY_ROWS_PER_SECTION));
            }
            mRecycler =
                    SuiteHostFixtures.createLinearRecycler(
                            mContext, mCounters, RecyclerView.VERTICAL, mConfig);
            mAdapter = new FlatSectionRecyclerAdapter(mModels, mConfig.mContentProfile, mCounters);
            mRecycler.setAdapter(mAdapter);
            mountOverlayStage(mRecycler);
        }

        @Override
        public void scrollVertical(final int deltaPx) {
            mRecycler.scrollBy(0, deltaPx);
            syncOverlayFromHost();
        }

        @Override
        public void releaseScroll() {}

        @Override
        public long insertBodyRows(final int sectionIndex, final int count) {
            final int flatBase = StickyHeadersWorkloads.flatSectionStart(mModels, sectionIndex);
            final SectionModel model = mModels.get(sectionIndex);
            long lastInsertedId = -1L;
            for (int index = 0; index < count; index++) {
                model.mNextId++;
                lastInsertedId =
                        sectionIndex * StickyHeadersWorkloads.SECTION_ID_STRIDE + model.mNextId;
                model.mItems.add(
                        StickyHeadersWorkloads.MUTATION_INSERT_INDEX,
                        new SectionItem(lastInsertedId, false, model.mNextId, 0));
            }
            mAdapter.notifyItemRangeInserted(
                    flatBase + StickyHeadersWorkloads.MUTATION_INSERT_INDEX, count);
            layoutStickyContainer(mContainer);
            syncOverlayFromHost();
            return lastInsertedId;
        }

        @Override
        public void updateSectionHeader(final int sectionIndex) {
            final int flatBase = StickyHeadersWorkloads.flatSectionStart(mModels, sectionIndex);
            final SectionModel model = mModels.get(sectionIndex);
            model.mHeaderRevision++;
            model.mItems.get(0).mRevision = model.mHeaderRevision;
            mAdapter.notifyItemChanged(flatBase);
            layoutStickyContainer(mContainer);
            syncOverlayFromHost();
        }

        @Override
        public long removeBodyRow(final int sectionIndex) {
            final int flatBase = StickyHeadersWorkloads.flatSectionStart(mModels, sectionIndex);
            final SectionModel model = mModels.get(sectionIndex);
            if (model.mItems.size() <= StickyHeadersWorkloads.MUTATION_INSERT_INDEX + 1) {
                return -1L;
            }
            final SectionItem removed =
                    model.mItems.remove(StickyHeadersWorkloads.MUTATION_INSERT_INDEX);
            mAdapter.notifyItemRemoved(flatBase + StickyHeadersWorkloads.MUTATION_INSERT_INDEX);
            layoutStickyContainer(mContainer);
            syncOverlayFromHost();
            return removed.mId;
        }

        @Override
        public ViewGroup scrollHost() {
            return mRecycler;
        }
    }
}
