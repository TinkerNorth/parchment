// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class WorkingRangeCollectionTopologyTest extends WorkingRangePrefetchTestSupport {

    @Test
    public void circularListView_forwardAndReverseWrap_preservesLandingZoneAndSeamWorkingRanges() {
        final CircularVerticalListView list = new CircularVerticalListView(mActivity);
        list.setItemPrefetchEnabled(true);
        list.setItemViewCacheSize(6);
        list.setWorkingRangeSpec(
                new WorkingRangeSpec.Builder()
                        .preloadLeadingScreens(2.0f)
                        .displayLeadingScreens(1.0f)
                        .trailingScreens(0.4f)
                        .build());
        list.setAdapter(FixedRows.stable(20, VIEWPORT, ROW_EXTENT));
        mountAndLayout(list, VIEWPORT, VIEWPORT);

        final RecordingRangeListener listener = new RecordingRangeListener();
        final WorkingRangeSubscription sub = list.observeWorkingRange(listener);

        // Scroll to the end seam: visible [17..19] on 20 items -> DISPLAY wraps cleanly to [0..2].
        assertThat(list.scrollByPixels(17 * ROW_EXTENT)).isEqualTo(17 * ROW_EXTENT);
        final WorkingRangeSnapshot atEndSeam = listener.mLastSnapshot;
        assertThat(atEndSeam.getVisibleFirst()).isEqualTo(17);
        assertThat(atEndSeam.getVisibleLast()).isEqualTo(19);
        assertThat(atEndSeam.getDisplayFirst()).isEqualTo(0);
        assertThat(atEndSeam.getDisplayLast()).isEqualTo(2);
        assertThat(atEndSeam.getPreloadFirst()).isEqualTo(0);
        assertThat(atEndSeam.getTrailingLast()).isEqualTo(16);

        // Step one row across the wrap seam -> drawn cells [18, 19, 0].
        // LayoutManager.resolveVisibleRange preserves raw [18, 0] so DISPLAY starts at 1 (not 0).
        assertThat(list.scrollByPixels(ROW_EXTENT)).isEqualTo(ROW_EXTENT);
        final int[] rawVisible = new int[2];
        assertThat(host(list).sceneLayout().resolveVisibleRange(rawVisible)).isTrue();
        assertThat(rawVisible[0]).isEqualTo(18);
        assertThat(rawVisible[1]).isEqualTo(0);
        final WorkingRangeSnapshot straddling = listener.mLastSnapshot;
        assertThat(straddling.getDisplayFirst()).isEqualTo(1);
        assertThat(straddling.getDisplayLast()).isEqualTo(3);
        assertThat(straddling.getTrailingLast()).isEqualTo(17);

        // Forward fling from near the seam landing across wrap (< 17): wrapped landing candidates
        // must NOT be dropped by stepsAhead < 0.
        flingVertical(list.mInitializer, -2600f);
        list.advanceSettlingFrame(16_666_667L);
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.settling);
        final WorkingRangeSnapshot fwdSettling = listener.mLastSnapshot;
        assertThat(fwdSettling.getLandingFirst()).isGreaterThanOrEqualTo(0);
        assertThat(fwdSettling.getLandingFirst()).isLessThan(17);
        final ScrollTrajectoryPredictor predictor = host(list).mTrajectoryPredictor;
        assertThat(predictor.candidateCount()).isPositive();
        boolean sawForwardWrappedLanding = false;
        for (int i = 0; i < predictor.candidateCount(); i++) {
            final int pos = predictor.candidatePosition(i);
            if (pos >= fwdSettling.getLandingFirst() && pos <= fwdSettling.getLandingLast()) {
                sawForwardWrappedLanding = true;
                break;
            }
        }
        assertThat(sawForwardWrappedLanding).isTrue();
        list.stopScroll();

        // Reposition to [0..2] and fling backward (+2600f) across the 0 -> 19 seam.
        list.scrollToPositionWithOffset(0, 0);
        ProfileViews.layoutExact(list, VIEWPORT, VIEWPORT);
        flingVertical(list.mInitializer, 2600f);
        list.advanceSettlingFrame(16_666_667L);
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.settling);
        final WorkingRangeSnapshot revSettling = listener.mLastSnapshot;
        assertThat(revSettling.getLandingFirst()).isGreaterThan(2);
        boolean sawReverseWrappedLanding = false;
        for (int i = 0; i < predictor.candidateCount(); i++) {
            final int pos = predictor.candidatePosition(i);
            if (pos >= revSettling.getLandingFirst() && pos <= revSettling.getLandingLast()) {
                sawReverseWrappedLanding = true;
                break;
            }
        }
        assertThat(sawReverseWrappedLanding).isTrue();

        list.stopScroll();
        sub.close();
        mRoot.removeView(list);
    }

    @Test
    public void
            gridPatternView_pinnedStickyHeadingAndTallVirtualGroup_resolvesInFlowTilesAndPrefetchesEnteringTiles() {
        // Part A: Pinned sticky heading must NOT pull visibleFirst back to 0 when body has
        // scrolled far down, and backward working range must remain non-empty.
        final FixedRows pinnedSection = FixedRows.stable(24, VIEWPORT / 2, ROW_EXTENT);
        final SectionAdapter sections = new SectionAdapter(1, true);
        sections.insertSection(0, pinnedSection);
        final GridPatternView<Adapter> pinnedPattern = new GridPatternView<>(mActivity);
        pinnedPattern.setSectionLayoutLookup(child -> SectionLayout.grid(2).withPinnedHeader(60));
        pinnedPattern.setAdapter(sections);
        mountAndLayout(pinnedPattern, VIEWPORT, VIEWPORT);

        final RecordingRangeListener pinnedListener = new RecordingRangeListener();
        final WorkingRangeSubscription pinnedSub =
                pinnedPattern.observeWorkingRange(pinnedListener);

        assertThat(pinnedPattern.scrollByPixels(500)).isPositive();
        assertThat(host(pinnedPattern).sceneLayout().getPinnedHeading()).isNotNull();
        final WorkingRangeSnapshot afterScroll = pinnedListener.mLastSnapshot;
        assertThat(afterScroll.getVisibleFirst()).isGreaterThan(0);
        assertThat(afterScroll.getTrailingFirst()).isGreaterThanOrEqualTo(0);
        assertThat(afterScroll.getTrailingLast()).isEqualTo(afterScroll.getVisibleFirst() - 1);

        // Drag backward slightly -> backward leading DISPLAY range must be non-empty (< visFirst).
        dragVertical(pinnedPattern, 40);
        final WorkingRangeSnapshot backward = pinnedListener.mLastSnapshot;
        assertThat(backward.getScrollDirection()).isEqualTo(-1);
        assertThat(backward.getDisplayFirst()).isGreaterThanOrEqualTo(0);
        assertThat(backward.getDisplayLast()).isLessThan(backward.getVisibleFirst());

        pinnedSub.close();
        mRoot.removeView(pinnedPattern);

        // Part B: Tall 10-row single-column virtual-tile group taller than viewport:
        // resolveVisibleRange must report only intersecting tiles [0..1] (NOT [0..9]), and
        // settling prefetch must bind unmaterialized entering tile 2 inside the active group.
        final VerticalPatternView tallPattern = new VerticalPatternView(mActivity);
        final List<GridPatternItemDefinition> tallGroup = new ArrayList<>();
        for (int row = 0; row < 10; row++) {
            tallGroup.add(new GridPatternItemDefinition(row, 0, 1, 2));
        }
        tallPattern.addVerticalGroup(tallGroup);
        final TrackingStagedAdapter tallAdapter =
                new TrackingStagedAdapter(20, VIEWPORT, 150, false);
        tallPattern.setItemPrefetchEnabled(true);
        tallPattern.setItemViewCacheSize(4);
        tallPattern.setAdapter(tallAdapter);
        mountAndLayout(tallPattern, VIEWPORT, VIEWPORT);

        final int[] vis = new int[2];
        assertThat(host(tallPattern).sceneLayout().resolveVisibleRange(vis)).isTrue();
        assertThat(vis[0]).isEqualTo(0);
        assertThat(vis[1]).isEqualTo(1);
        assertThat(host(tallPattern).sceneLayout().getViewForPosition(2)).isNull();

        tallAdapter.resetCounters();
        final RecordingRangeListener tallListener = new RecordingRangeListener();
        final WorkingRangeSubscription tallSub = tallPattern.observeWorkingRange(tallListener);
        assertThat(tallListener.mLastSnapshot.getVisibleFirst()).isEqualTo(0);
        assertThat(tallListener.mLastSnapshot.getVisibleLast()).isEqualTo(1);
        assertThat(tallListener.mLastSnapshot.getDisplayFirst()).isEqualTo(2);

        // Short settling fling forward inside active tall group 0 -> tile 2 is unmaterialized and
        // must be planned and prefetched into mBound.
        flingVertical(tallPattern.mInitializer, -1800f);
        tallPattern.advanceSettlingFrame(16_666_667L);
        assertThat(host(tallPattern).currentScrollState()).isEqualTo(ScrollState.settling);
        final ScrollTrajectoryPredictor tallPredictor = host(tallPattern).mTrajectoryPredictor;
        assertThat(tallPredictor.candidateCount()).isPositive();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(tallAdapter.mBoundPositions).contains(2);

        tallPattern.stopScroll();
        tallSub.close();
        mRoot.removeView(tallPattern);
    }

    @Test
    public void prefetchPlanned_zeroCacheSize_protectsLandingZoneEntryOnFirstCandidate() {
        final TrackingStagedAdapter adapter =
                new TrackingStagedAdapter(40, VIEWPORT, ROW_EXTENT, false);
        final VerticalListView<Adapter> list = new VerticalListView<Adapter>(mActivity);
        list.setItemPrefetchEnabled(true);
        list.setItemViewCacheSize(0); // capacity() == 1
        list.setAdapter(adapter);
        mountAndLayout(list, VIEWPORT, VIEWPORT);

        final LayoutManager<View> layout = list.sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        layout.mPrefetch.setSettlingLandingZone(25, 27);

        // Pre-populate the single mBound slot with landing-zone position 25.
        final long farDeadline = recycler.nanoTime() + 1_000_000_000L;
        assertThat(
                        recycler.prefetchStep(
                                list,
                                25,
                                layout.prefetchWidthMeasureSpec(25),
                                layout.prefetchHeightMeasureSpec(25),
                                farDeadline,
                                false))
                .isTrue();
        adapter.resetCounters();

        // Plan a single TIER_DISPLAY candidate (pos 4) at index 0 (uiPreparedCount == 0).
        // Eviction guard must run unconditionally and protect cached landing item 25.
        final ScrollTrajectoryPredictor predictor = host(list).mTrajectoryPredictor;
        predictor.beginPlan();
        predictor.offerCandidate(
                4,
                100_000_000L,
                400_000_000L,
                4_000_000L,
                2_000_000L,
                16_666_667L,
                500.0,
                VIEWPORT,
                500_000_000L,
                false,
                true,
                true);
        assertThat(predictor.candidateCount()).isEqualTo(1);
        assertThat(predictor.candidateTier(0)).isEqualTo(ScrollTrajectoryPredictor.TIER_DISPLAY);

        layout.mPrefetch.setPlannedCandidates(predictor);
        layout.mPrefetch.prefetchAdjacent(-ROW_EXTENT, recycler.nanoTime() + 1_000_000_000L);
        assertThat(adapter.mBoundPositions).doesNotContain(4);

        // Verify position 25 is still cached in mBound (0 creates, 0 binds on retrieval).
        adapter.resetCounters();
        final View cached =
                recycler.getView(
                        list,
                        25,
                        layout.prefetchWidthMeasureSpec(25),
                        layout.prefetchHeightMeasureSpec(25));
        assertThat(cached.getTag()).isEqualTo(25);
        assertThat(adapter.mCreateCalls).isZero();
        assertThat(adapter.mBindCalls).isZero();

        recycler.recycle(cached);
        layout.mPrefetch.clearPlannedCandidates();
        layout.mPrefetch.clearSettlingLandingZone();
        mRoot.removeView(list);
    }

    @Test
    public void structuralAdapterRemoval_clearsSettlingLandingZonePlannedCandidatesAndPreparedJobs()
            throws Exception {
        final Clock clock = new Clock();
        final MutableIncrementalStagedAdapter adapter =
                new MutableIncrementalStagedAdapter(
                        40, VIEWPORT, ROW_EXTENT, clock, 2_500_000L, 2_500_000L, 1_500_000L);
        final TimedListView list = new TimedListView(mActivity, clock);
        list.setItemPrefetchEnabled(true);
        list.setItemViewCacheSize(4);
        list.setAdapter(adapter);
        mountAndLayout(list, VIEWPORT, VIEWPORT);
        // Move into row 3's interior (mNextCellOffset = 380 > 300) so a -1px delta is strictly
        // interior and only planned candidates / paused jobs can trigger shouldSchedulePrefetch.
        assertThat(list.scrollByPixels(20)).isEqualTo(20);

        final LayoutManager<View> layout = list.sceneLayout();
        final AdapterViewManager recycler = list.mRecycler;

        // Park a paused S1 job and install active settling landing zone + planned candidates.
        layout.mPrefetch.prefetchAdjacent(-ROW_EXTENT, clock.mNow + 3_500_000L);
        assertThat(recycler.hasPendingPreparedJob(false)).isTrue();

        final ScrollTrajectoryPredictor predictor = host(list).mTrajectoryPredictor;
        predictor.beginPlan();
        predictor.offerCandidate(
                10,
                100_000_000L,
                400_000_000L,
                4_000_000L,
                2_000_000L,
                16_666_667L,
                500.0,
                VIEWPORT,
                500_000_000L,
                true,
                false,
                false);
        layout.mPrefetch.setSettlingLandingZone(25, 27);
        layout.mPrefetch.setPlannedCandidates(predictor);
        assertThat(layout.mPrefetch.shouldSchedulePrefetch(-1)).isTrue();

        // Dispatch a granular structural removal of offscreen item 30 so visible window [0..3]
        // stays at interior offset (-20px, mNextCellOffset = 380 > 300).
        adapter.removeAt(30);

        assertThat(recycler.hasPendingPreparedJob(true)).isFalse();
        assertThat(ProfileViews.isPrefetchScheduled(list)).isFalse();
        // Complete pending layout pass after structural mutation, then verify tiny interior move
        // does not schedule from stale planned candidates or paused jobs.
        ProfileViews.layoutExact(list, VIEWPORT, VIEWPORT);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(layout.mPrefetch.shouldSchedulePrefetch(-1)).isFalse();

        // Verify settling landing zone [25..27] was also cleared from BoundViewCache: with
        // capacity 2, caching farther pos 25 and closer pos 10 must evict farther pos 25 (not
        // closer pos 10) now that landing-zone protection on [25..27] is cleared.
        list.setItemViewCacheSize(2);
        final long generous = clock.mNow + 100_000_000L;
        assertThat(
                        recycler.prefetchStep(
                                list,
                                25,
                                layout.prefetchWidthMeasureSpec(25),
                                layout.prefetchHeightMeasureSpec(25),
                                generous,
                                false))
                .isTrue();
        assertThat(
                        recycler.prefetchStep(
                                list,
                                10,
                                layout.prefetchWidthMeasureSpec(10),
                                layout.prefetchHeightMeasureSpec(10),
                                generous,
                                false))
                .isTrue();
        assertThat(recycler.getPrefetchEvictionPosition()).isEqualTo(25);

        mRoot.removeView(list);
    }

    @Test
    public void
            spatialPrefetch_staleSceneBindingDuringAspectRatioLookup_abortsCleanlyWithoutWedgingReadyHosts() {
        final StaleAspectRatioAdapter staleAdapter = new StaleAspectRatioAdapter(30);
        final MasonryGridView<Adapter> masonry = new MasonryGridView<>(mActivity);
        masonry.setItemPrefetchEnabled(true);
        masonry.setItemViewCacheSize(4);
        masonry.setAdapter(staleAdapter);

        final TrackingStagedAdapter siblingAdapter =
                new TrackingStagedAdapter(30, VIEWPORT, ROW_EXTENT, false);
        final VerticalListView<Adapter> sibling = new VerticalListView<Adapter>(mActivity);
        sibling.setItemPrefetchEnabled(true);
        sibling.setItemViewCacheSize(4);
        sibling.setAdapter(siblingAdapter);

        mountAndLayout(masonry, VIEWPORT, VIEWPORT);
        mountAndLayout(sibling, VIEWPORT, VIEWPORT);
        siblingAdapter.resetCounters();

        // Trigger StaleSceneBinding during MasonryGridView's prefetch aspect-ratio lookup while a
        // sibling ListView shares the same ReadyHosts queue.
        staleAdapter.mThrowStaleOnNextLookup = true;
        dragVertical(masonry, -ROW_EXTENT);
        dragVertical(sibling, -ROW_EXTENT);

        // Main looper must NOT crash, and sibling ListView must still complete its prefetch!
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(staleAdapter.mStaleThrownCount).isPositive();
        assertThat(siblingAdapter.mBoundPositions).isNotEmpty();

        // ReadyHosts must remain healthy for subsequent frames on MasonryGridView.
        staleAdapter.mThrowStaleOnNextLookup = false;
        dragVertical(masonry, -40);
        shadowOf(Looper.getMainLooper()).idle();

        mRoot.removeView(masonry);
        mRoot.removeView(sibling);
    }

    private static final class VerticalPatternView
            extends AbstractAdapterView<Adapter, GridPatternGroup> {
        AdapterViewInitializer<GridPatternGroup> mInitializer;
        private GridPatternLayoutManager mPatternLayout;

        VerticalPatternView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<GridPatternGroup> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final GridPatternLayoutManagerAttributes layoutAttributes =
                    new GridPatternLayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true,
                            1.0f);
            mPatternLayout = new GridPatternLayoutManager(this, this, recycler, layoutAttributes);
            mInitializer =
                    createAdapterViewInitializer(
                            context, false, recycler, mPatternLayout, true, null, 0);
            return mInitializer;
        }

        void addVerticalGroup(final List<GridPatternItemDefinition> items) {
            mPatternLayout.addGridPatternGroupDefinition(
                    new GridPatternGroupDefinition(true, items));
        }

        void advanceSettlingFrame(final long deltaNanos) {
            final long base = mInitializer.getChildTouchListener().nowNanos();
            final long frameTime = base + deltaNanos;
            final long deadline = frameTime + 16_666_667L;
            host(this).mVsyncScheduler.dispatchFrameForTest(frameTime, frameTime, deadline);
        }
    }

    private static final class MutableIncrementalStagedAdapter extends IncrementalAdapter
            implements StagedAdapter {
        private int mCount;
        private final int mWidth;
        private final int mHeight;
        private final Clock mClock;
        private final long mCreateCostNanos;
        private final long mBindCostNanos;
        private final long mMeasureCostNanos;

        MutableIncrementalStagedAdapter(
                final int count,
                final int width,
                final int height,
                final Clock clock,
                final long createCostNanos,
                final long bindCostNanos,
                final long measureCostNanos) {
            mCount = count;
            mWidth = width;
            mHeight = height;
            mClock = clock;
            mCreateCostNanos = createCostNanos;
            mBindCostNanos = bindCostNanos;
            mMeasureCostNanos = measureCostNanos;
        }

        void removeAt(final int position) {
            mCount--;
            notifyItemRangeRemoved(position, 1);
        }

        @Override
        public int getCount() {
            return mCount;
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
        public View createView(final Context context, final ViewGroup parent, final int viewType) {
            mClock.mNow += mCreateCostNanos;
            final View view =
                    new View(context) {
                        @Override
                        protected void onMeasure(
                                final int widthMeasureSpec, final int heightMeasureSpec) {
                            mClock.mNow += mMeasureCostNanos;
                            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                        }
                    };
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }

        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            mClock.mNow += mBindCostNanos;
            view.setTag(position);
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View view =
                    convert != null ? convert : createView(parent.getContext(), parent, 0);
            bindView(position, view, parent);
            return view;
        }
    }

    private static final class StaleAspectRatioAdapter extends BaseAdapter
            implements MasonryItemAspectRatios {
        private final int mCount;
        boolean mThrowStaleOnNextLookup;
        int mStaleThrownCount;

        StaleAspectRatioAdapter(final int count) {
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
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
        public float getItemAspectRatio(final int position) {
            if (mThrowStaleOnNextLookup) {
                mStaleThrownCount++;
                throw new AdapterViewManager.StaleSceneBinding();
            }
            return 1.0f;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            return convert != null ? convert : new View(parent.getContext());
        }
    }
}
