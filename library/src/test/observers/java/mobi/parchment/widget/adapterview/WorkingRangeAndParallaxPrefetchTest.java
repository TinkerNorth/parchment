// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.adapterview.SharedTestAdapters.AspectRatioRows;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.FakeThermalSource;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class WorkingRangeAndParallaxPrefetchTest extends WorkingRangePrefetchTestSupport {

    @Test
    public void workingRange_allSixCollectionTypes_emitInitialAndScrollDeltas() {
        final WorkingRangeSpec spec =
                new WorkingRangeSpec.Builder()
                        .preloadLeadingScreens(2.0f)
                        .displayLeadingScreens(1.0f)
                        .trailingScreens(0.5f)
                        .maxConcurrentPreparations(6)
                        .build();

        // 1. ListView (vertical)
        final VerticalListView<Adapter> listView = new VerticalListView<Adapter>(mActivity);
        listView.setAdapter(FixedRows.stable(40, VIEWPORT, ROW_EXTENT));
        verifyWorkingRangeOnCollection(listView, spec, VIEWPORT, VIEWPORT, 250);

        // 2. GridView (vertical, 2 columns)
        final GridView<Adapter> gridView = new GridView<>(mActivity);
        gridView.setAdapter(FixedRows.stable(60, VIEWPORT / 2, ROW_EXTENT));
        verifyWorkingRangeOnCollection(gridView, spec, VIEWPORT, VIEWPORT, 250);

        // 3. GridPatternView (vertical, repeating 2x1 mosaic)
        final GridPatternView<Adapter> patternView = new GridPatternView<>(mActivity);
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        tiles.add(new GridPatternItemDefinition(0, 0, 1, 1));
        tiles.add(new GridPatternItemDefinition(0, 1, 1, 1));
        patternView.addGridPatternGroupDefinition(tiles);
        patternView.setAdapter(FixedRows.stable(60, VIEWPORT / 2, ROW_EXTENT));
        verifyWorkingRangeOnCollection(patternView, spec, VIEWPORT, VIEWPORT, 250);

        // 4. MasonryGridView (vertical, 2 columns)
        final MasonryGridView<Adapter> masonryView = new MasonryGridView<>(mActivity);
        masonryView.setAdapter(new AspectRatioRows(60, 1.0f));
        verifyWorkingRangeOnCollection(masonryView, spec, VIEWPORT, VIEWPORT, 250);

        // 5. JustifiedGridView (vertical)
        final JustifiedGridView<Adapter> justifiedView = new JustifiedGridView<>(mActivity);
        justifiedView.setAdapter(new AspectRatioRows(60, 1.5f));
        verifyWorkingRangeOnCollection(justifiedView, spec, VIEWPORT, VIEWPORT, 250);

        // 6. MaskedCarouselView (horizontal)
        final MaskedCarouselView<Adapter> carouselView = new MaskedCarouselView<>(mActivity);
        carouselView.setAdapter(FixedRows.stable(30, 180, VIEWPORT));
        verifyWorkingRangeOnCollection(carouselView, spec, 400, VIEWPORT, 450);
    }

    @Test
    public void workingRange_thermalScaling_clampsAtModerateClearsAtSevereAndRestoresOnCooling() {
        final FakeThermalSource thermalSource = new FakeThermalSource();
        final ThermalGovernor governor = new ThermalGovernor(thermalSource);

        final VerticalListView<Adapter> list = new VerticalListView<Adapter>(mActivity);
        host(list).mFramePipeline.mTelemetry.installThermalGovernorForTest(governor);
        list.setItemPrefetchCount(2);
        list.setWorkingRangeSpec(
                new WorkingRangeSpec.Builder()
                        .preloadLeadingScreens(3.0f)
                        .displayLeadingScreens(1.5f)
                        .trailingScreens(0.5f)
                        .displayListWarmupEnabled(true)
                        .build());
        list.setAdapter(FixedRows.stable(60, VIEWPORT, ROW_EXTENT));
        mountAndLayout(list, VIEWPORT, VIEWPORT);
        assertThat(list.scrollByPixels(300)).isEqualTo(300);

        final RecordingRangeListener listener = new RecordingRangeListener();
        final WorkingRangeSubscription sub = list.observeWorkingRange(listener);

        assertThat(listener.mLastSnapshot).isNotNull();
        final WorkingRangeSnapshot nominal = listener.mLastSnapshot;
        assertThat(nominal.isEmpty()).isFalse();
        final int nominalDisplayCount = nominal.getDisplayLast() - nominal.getDisplayFirst() + 1;
        final int nominalPreloadCount = nominal.getPreloadLast() - nominal.getPreloadFirst() + 1;
        assertThat(nominalDisplayCount).isGreaterThan(2);
        assertThat(nominalPreloadCount).isGreaterThan(nominalDisplayCount);
        assertThat(host(list).mPrefetchCoordinator.effectivePrefetchCount()).isEqualTo(2);

        // Escalate to MODERATE: preload <= 1.0 screen (3 items), display <= 0.5 screen (2 items).
        final long baseTimeNanos = host(list).mFramePipeline.currentFrameTimeNanos();
        thermalSource.mStatus = ThermalGovernor.STATUS_MODERATE;
        governor.update(baseTimeNanos + ThermalGovernor.STATUS_POLL_INTERVAL_NANOS + 1L);
        host(list).mFramePipeline.mTelemetry.updateThermalTierAndApplyPrefetch();
        assertThat(host(list).mPrefetchCoordinator.effectivePrefetchCount()).isEqualTo(1);
        final WorkingRangeSnapshot moderate = listener.mLastSnapshot;
        assertThat(moderate.getDisplayLast() - moderate.getDisplayFirst() + 1)
                .isLessThan(nominalDisplayCount);
        assertThat(moderate.getPreloadLast() - moderate.getPreloadFirst() + 1)
                .isLessThan(nominalPreloadCount);

        // Escalate to SEVERE: speculative tiers cleared, prefetch suspended, exits emitted.
        listener.mExited.clear();
        thermalSource.mStatus = ThermalGovernor.STATUS_SEVERE;
        governor.update(baseTimeNanos + 2L * ThermalGovernor.STATUS_POLL_INTERVAL_NANOS + 2L);
        host(list).mFramePipeline.mTelemetry.updateThermalTierAndApplyPrefetch();
        assertThat(host(list).mPrefetchCoordinator.effectivePrefetchCount()).isZero();
        assertThat(list.sceneLayout().getAdapterViewManager().hasPendingPreparedJob()).isFalse();
        final WorkingRangeSnapshot severe = listener.mLastSnapshot;
        assertThat(severe.getDisplayFirst()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(severe.getPreloadFirst()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(severe.getTrailingFirst()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(listener.mExited).isNotEmpty();

        // Cool back down to NOMINAL: full ranges and prefetch count restored.
        listener.mEntered.clear();
        thermalSource.mStatus = ThermalGovernor.STATUS_NONE;
        governor.update(baseTimeNanos + 3L * ThermalGovernor.STATUS_POLL_INTERVAL_NANOS + 3L);
        host(list).mFramePipeline.mTelemetry.updateThermalTierAndApplyPrefetch();
        assertThat(host(list).mPrefetchCoordinator.effectivePrefetchCount()).isEqualTo(2);
        final WorkingRangeSnapshot restored = listener.mLastSnapshot;
        assertThat(restored.getDisplayFirst()).isEqualTo(nominal.getDisplayFirst());
        assertThat(restored.getDisplayLast()).isEqualTo(nominal.getDisplayLast());
        assertThat(restored.getPreloadFirst()).isEqualTo(nominal.getPreloadFirst());
        assertThat(restored.getPreloadLast()).isEqualTo(nominal.getPreloadLast());
        assertThat(listener.mEntered).isNotEmpty();

        sub.close();
        mRoot.removeView(list);
    }

    @Test
    public void settlingFling_prioritizesLandingZoneSkipsUncatchableAndClearsOnStop()
            throws Exception {
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final TrackingStagedAdapter adapter =
                    new TrackingStagedAdapter(80, VIEWPORT, ROW_EXTENT, true);
            final VerticalListView<Adapter> list = new VerticalListView<Adapter>(mActivity);
            list.setItemPrefetchEnabled(true);
            list.setItemViewCacheSize(6);
            list.setWorkingRangeSpec(
                    new WorkingRangeSpec.Builder()
                            .preloadLeadingScreens(3.0f)
                            .displayLeadingScreens(1.0f)
                            .trailingScreens(0.4f)
                            .maxConcurrentPreparations(8)
                            .build());
            final FramePreparations pending = new FramePreparations();
            list.sceneLayout().getAdapterViewManager().setStagedPrepareExecutorForTest(pending);
            list.setAdapter(adapter);
            mountAndLayout(list, VIEWPORT, VIEWPORT);
            adapter.resetCounters();

            final RecordingRangeListener listener = new RecordingRangeListener();
            final WorkingRangeSubscription sub = list.observeWorkingRange(listener);

            assertThat(pending.mTasks).isEmpty();
            flingVertical(list.mInitializer, -6000f);
            list.advanceSettlingFrame(16_666_667L);
            assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.settling);
            final VsyncFrameScheduler frames = host(list).mVsyncScheduler;
            final long frameTime = frames.lastFrameTimeNanos();

            final WorkingRangeSnapshot settlingSnapshot = listener.mLastSnapshot;
            assertThat(settlingSnapshot).isNotNull();
            assertThat(settlingSnapshot.getLandingFirst())
                    .isGreaterThan(settlingSnapshot.getVisibleLast());
            assertThat(settlingSnapshot.getLandingLast())
                    .isGreaterThanOrEqualTo(settlingSnapshot.getLandingFirst());

            final ScrollTrajectoryPredictor predictor = host(list).mTrajectoryPredictor;
            assertThat(predictor.candidateCount()).isPositive();
            final List<Integer> landing = new ArrayList<>();
            final List<Integer> preload = new ArrayList<>();
            for (int index = 0; index < predictor.candidateCount(); index++) {
                final int pos = predictor.candidatePosition(index);
                final int tier = predictor.candidateTier(index);
                if (tier == ScrollTrajectoryPredictor.TIER_LANDING
                        && pos >= settlingSnapshot.getLandingFirst()
                        && pos <= settlingSnapshot.getLandingLast()) {
                    landing.add(pos);
                }
                if (tier == ScrollTrajectoryPredictor.TIER_PRELOAD
                        && predictor.isCandidateWorkerOnly(index)) {
                    preload.add(pos);
                }
            }
            assertThat(landing).isNotEmpty();
            assertThat(preload).isNotEmpty();

            assertThat(frames.isScheduled()).isTrue();
            frames.cancel();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(frames.lastFrameTimeNanos()).isEqualTo(frameTime);
            assertThat(listener.mLastSnapshot).isEqualTo(settlingSnapshot);
            assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.settling);
            assertThat(pending.mTasks).isNotEmpty();
            assertThat(adapter.mPreparedPositions).isEmpty();
            worker.submit(pending).get(5, TimeUnit.SECONDS);
            assertThat(adapter.mPreparedPositions).containsAnyElementsOf(landing);
            assertThat(adapter.mPreparedPositions).containsAnyElementsOf(preload);

            list.stopScroll();
            assertThat(listener.mLastSnapshot.getLandingFirst())
                    .isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
            assertThat(listener.mLastSnapshot.getLandingLast())
                    .isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
            assertThat(listener.mLastSnapshot.getScrollDirection()).isZero();

            sub.close();
            mRoot.removeView(list);
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    public void stagedPrefetch_tight120HzBudget_pausesBetweenStagesAndResumesAcrossFrames() {
        final Clock clock = new Clock();
        final TimedStagedAdapter adapter =
                new TimedStagedAdapter(
                        20, VIEWPORT, ROW_EXTENT, clock, 2_500_000L, 2_500_000L, 1_500_000L);
        final TimedListView list = new TimedListView(mActivity, clock);
        list.setItemPrefetchEnabled(true);
        list.setItemViewCacheSize(4);
        list.setAdapter(adapter);
        mountAndLayout(list, VIEWPORT, VIEWPORT);
        adapter.resetCounters();

        // Move slightly so row 3 (next adjacent row) is approaching; supply tight 120 Hz budget
        // that fits S1 create (2.5 ms) on Frame 1, S2 bind (2.5 ms) on Frame 2, S3 measure (1.5 ms)
        // on Frame 3.
        final LayoutManager<View> layout = list.sceneLayout();
        final AdapterViewManager recycler = list.mRecycler;

        // Frame 1: deadline gives 3.5 ms -> fits S1 create (2.5 ms), pauses before S2 bind (2.5
        // ms).
        final long f1Deadline = clock.mNow + 3_500_000L;
        layout.mPrefetch.prefetchAdjacent(-ROW_EXTENT, f1Deadline);
        assertThat(adapter.mCreateCalls).isEqualTo(1);
        assertThat(adapter.mBindCalls).isZero();
        assertThat(adapter.mMeasureCalls).isZero();
        assertThat(recycler.hasPendingPreparedJob()).isTrue();

        // Frame 2: deadline gives 3.5 ms -> resumes S2 bind (2.5 ms), pauses before S3 measure (1.5
        // ms).
        final long f2Deadline = clock.mNow + 3_500_000L;
        layout.mPrefetch.prefetchAdjacent(-ROW_EXTENT, f2Deadline);
        assertThat(adapter.mCreateCalls).isEqualTo(1);
        assertThat(adapter.mBindCalls).isEqualTo(1);
        assertThat(adapter.mMeasureCalls).isZero();
        assertThat(recycler.hasPendingPreparedJob()).isTrue();

        // Frame 3: deadline gives 3.5 ms -> finishes S3 measure (1.5 ms) and promotes to mBound.
        final long f3Deadline = clock.mNow + 3_500_000L;
        layout.mPrefetch.prefetchAdjacent(-ROW_EXTENT, f3Deadline);
        assertThat(adapter.mCreateCalls).isEqualTo(1);
        assertThat(adapter.mBindCalls).isEqualTo(1);
        assertThat(adapter.mMeasureCalls).isEqualTo(1);
        assertThat(recycler.hasPendingPreparedJob()).isFalse();

        // Now scroll row 3 into viewport: hits mBound with 0 creates, 0 binds, and 0 measures!
        adapter.resetCounters();
        assertThat(list.scrollByPixels(ROW_EXTENT)).isEqualTo(ROW_EXTENT);
        assertThat(list.getLastVisiblePosition()).isEqualTo(3);
        assertThat(adapter.mCreateCalls).isZero();
        assertThat(adapter.mBindCalls).isZero();
        assertThat(adapter.mMeasureCalls).isZero();

        mRoot.removeView(list);
    }

    @Test
    public void asyncPoolWarmer_directHostAndSharedRowPool_eliminatesUiCreateSpikesDuringScroll()
            throws Exception {
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            // Part A: Direct host warming into local scrap pool.
            final ThreadTrackingStagedAdapter directAdapter =
                    new ThreadTrackingStagedAdapter(30, VIEWPORT, ROW_EXTENT, null);
            final VerticalListView<Adapter> directList = new VerticalListView<Adapter>(mActivity);
            directList.setAdapter(directAdapter);
            mountAndLayout(directList, VIEWPORT, VIEWPORT);
            directAdapter.resetUiCreateCount();

            final CountDownLatch directWarmed = new CountDownLatch(1);
            final Executor directTrackingExecutor =
                    task ->
                            worker.execute(() -> {
                                task.run();
                                directWarmed.countDown();
                            });
            try (AsyncPoolWarmer warmer = new AsyncPoolWarmer(mActivity, directTrackingExecutor)) {
                warmer.warm(directList, 0, 5);
                assertThat(directWarmed.await(5, TimeUnit.SECONDS)).isTrue();
                shadowOf(Looper.getMainLooper()).idle();
            }

            assertThat(directAdapter.mBgCreates.get()).isEqualTo(5);
            assertThat(directAdapter.mUiCreates.get()).isZero();

            // Scroll across 5 brand-new rows -> 0 UI-thread createView calls!
            for (int step = 0; step < 5; step++) {
                assertThat(directList.scrollByPixels(ROW_EXTENT)).isEqualTo(ROW_EXTENT);
            }
            assertThat(directAdapter.mUiCreates.get()).isZero();
            assertThat(directAdapter.mBindCount.get()).isGreaterThanOrEqualTo(5);
            mRoot.removeView(directList);

            // Part B: SharedRowPool warming used by SharedRowPoolProvider StagedAdapter.
            final SharedRowPool sharedPool = new SharedRowPool(8);
            final ThreadTrackingStagedAdapter sharedAdapter =
                    new ThreadTrackingStagedAdapter(30, VIEWPORT, ROW_EXTENT, sharedPool);
            final CountDownLatch poolWarmed = new CountDownLatch(1);
            final Executor poolTrackingExecutor =
                    task ->
                            worker.execute(() -> {
                                task.run();
                                poolWarmed.countDown();
                            });
            try (AsyncPoolWarmer warmer = new AsyncPoolWarmer(mActivity, poolTrackingExecutor)) {
                warmer.warm(sharedPool, sharedAdapter, 0, 5);
                assertThat(poolWarmed.await(5, TimeUnit.SECONDS)).isTrue();
                shadowOf(Looper.getMainLooper()).idle();
            }

            final VerticalListView<Adapter> sharedList = new VerticalListView<Adapter>(mActivity);
            sharedList.setAdapter(sharedAdapter);
            mountAndLayout(sharedList, VIEWPORT, VIEWPORT);
            // Initial 3 visible rows + 2 scrolled rows = 5 warmed donors -> 0 UI-thread creates!
            assertThat(sharedList.scrollByPixels(ROW_EXTENT)).isEqualTo(ROW_EXTENT);
            assertThat(sharedList.scrollByPixels(ROW_EXTENT)).isEqualTo(ROW_EXTENT);
            assertThat(sharedAdapter.mBgCreates.get()).isEqualTo(5);
            assertThat(sharedAdapter.mUiCreates.get()).isZero();
            mRoot.removeView(sharedList);
            sharedPool.close();
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    public void flingSnap_warmShortFling_neverDoubleBindsOrBindsPastLandingZone() {
        final int cardExtent = 64;
        final int viewport = 480;
        final TrackingStagedAdapter adapter =
                new TrackingStagedAdapter(80, VIEWPORT, cardExtent, false);
        final VerticalListView<Adapter> list = new VerticalListView<Adapter>(mActivity);
        list.setItemViewCacheSize(2);
        list.setItemPrefetchEnabled(true);
        list.setItemPrefetchCount(1);
        list.setAdapter(adapter);
        mountAndLayout(list, VIEWPORT, viewport);

        // Warmup scroll forward and back so scrap/bound caches are warm, then reset counters.
        assertThat(list.scrollByPixels(cardExtent * 2)).isEqualTo(cardExtent * 2);
        assertThat(list.scrollByPixels(-cardExtent * 2)).isEqualTo(-cardExtent * 2);
        shadowOf(Looper.getMainLooper()).idle();
        adapter.resetCounters();

        // Short out-of-phase fling (~448px = 7 cards, landing around [7..14]): must never
        // double-bind any entering card or bind unreachable items past the landing zone.
        flingVertical(list.mInitializer, -1500f);
        for (int frame = 0;
                frame < 60 && host(list).currentScrollState() == ScrollState.settling;
                frame++) {
            list.advanceSettlingFrame(16_666_667L);
            shadowOf(Looper.getMainLooper()).idle();
        }
        final int lastVisible = list.getLastVisiblePosition();
        assertThat(lastVisible).isGreaterThan(7);
        final java.util.Set<Integer> distinctBound =
                new java.util.HashSet<>(adapter.mBoundPositions);
        assertThat(adapter.mBoundPositions).hasSameSizeAs(distinctBound);
        for (final int pos : adapter.mBoundPositions) {
            assertThat(pos).isLessThanOrEqualTo(lastVisible + 1);
        }

        // Long fast fling from a higher velocity still prepares landing-zone rows across frames.
        adapter.resetCounters();
        final RecordingRangeListener listener = new RecordingRangeListener();
        final WorkingRangeSubscription sub = list.observeWorkingRange(listener);
        flingVertical(list.mInitializer, -4500f);
        int landingLastSeen = -1;
        for (int frame = 0;
                frame < 120 && host(list).currentScrollState() == ScrollState.settling;
                frame++) {
            list.advanceSettlingFrame(16_666_667L);
            if (listener.mLastSnapshot != null && listener.mLastSnapshot.getLandingLast() > 0) {
                landingLastSeen = listener.mLastSnapshot.getLandingLast();
            }
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertThat(landingLastSeen).isGreaterThan(lastVisible + 5);
        assertThat(list.getLastVisiblePosition()).isGreaterThan(lastVisible + 5);
        sub.close();
        mRoot.removeView(list);
    }

    @Test
    public void dragReleaseAndCancel_withoutScrollListener_resetsDirectionToZeroAndCancelsPrefetch()
            throws Exception {
        final VerticalListView<Adapter> list = new VerticalListView<Adapter>(mActivity);
        list.setItemPrefetchEnabled(true);
        list.setItemViewCacheSize(4);
        list.setAdapter(FixedRows.stable(30, VIEWPORT, ROW_EXTENT));
        mountAndLayout(list, VIEWPORT, VIEWPORT);

        final RecordingRangeListener listener = new RecordingRangeListener();
        final WorkingRangeSubscription sub = list.observeWorkingRange(listener);

        // Drag forward by one row extent (guaranteed approaching next cell) and lift finger with
        // zero fling velocity (ACTION_UP -> idle).
        dragVertical(list, -ROW_EXTENT);
        assertThat(listener.mLastSnapshot.getScrollDirection()).isEqualTo(1);
        assertThat(ProfileViews.isPrefetchScheduled(list)).isTrue();

        // Hold finger stationary so VelocityTracker decays to zero before ACTION_UP (-> idle).
        final MotionEvent hold =
                MotionEvent.obtain(2_000L, 2_400L, MotionEvent.ACTION_MOVE, 100f, 56f, 0);
        final MotionEvent up =
                MotionEvent.obtain(2_000L, 2_420L, MotionEvent.ACTION_UP, 100f, 56f, 0);
        try {
            list.dispatchTouchEvent(hold);
            list.dispatchTouchEvent(up);
        } finally {
            hold.recycle();
            up.recycle();
        }
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(listener.mLastSnapshot.getScrollDirection()).isZero();
        assertThat(ProfileViews.isPrefetchScheduled(list)).isFalse();

        // Repeat with ACTION_CANCEL.
        dragVertical(list, -ROW_EXTENT);
        assertThat(listener.mLastSnapshot.getScrollDirection()).isEqualTo(1);
        assertThat(ProfileViews.isPrefetchScheduled(list)).isTrue();

        final MotionEvent cancel =
                MotionEvent.obtain(2_000L, 2_050L, MotionEvent.ACTION_CANCEL, 100f, 56f, 0);
        try {
            list.dispatchTouchEvent(cancel);
        } finally {
            cancel.recycle();
        }
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(listener.mLastSnapshot.getScrollDirection()).isZero();
        assertThat(ProfileViews.isPrefetchScheduled(list)).isFalse();
        shadowOf(Looper.getMainLooper()).idle();

        sub.close();
        mRoot.removeView(list);
    }

    private void verifyWorkingRangeOnCollection(
            final AbstractAdapterView<?, ?> view,
            final WorkingRangeSpec spec,
            final int width,
            final int height,
            final int scrollPixels) {
        view.setWorkingRangeSpec(spec);
        assertThat(view.getWorkingRangeSpec()).isEqualTo(spec);
        mountAndLayout(view, width, height);

        final RecordingRangeListener listener = new RecordingRangeListener();
        final WorkingRangeSubscription sub = view.observeWorkingRange(listener);

        assertThat(listener.mSnapshots).hasSize(1);
        final WorkingRangeSnapshot initial = listener.mLastSnapshot;
        assertThat(initial.isEmpty()).isFalse();
        assertThat(initial.getVisibleFirst()).isEqualTo(0);
        assertThat(initial.getVisibleLast()).isGreaterThanOrEqualTo(0);
        assertThat(initial.getDisplayFirst()).isEqualTo(initial.getVisibleLast() + 1);
        assertThat(initial.getPreloadFirst()).isEqualTo(initial.getVisibleLast() + 1);
        assertThat(initial.getPreloadLast()).isGreaterThanOrEqualTo(initial.getDisplayLast());
        assertThat(initial.getTrailingFirst()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(listener.mEntered).isNotEmpty();

        listener.mEntered.clear();
        listener.mExited.clear();
        assertThat(view.scrollByPixels(scrollPixels)).isPositive();
        final WorkingRangeSnapshot scrolled = listener.mLastSnapshot;
        assertThat(scrolled.getVisibleFirst()).isGreaterThan(0);
        assertThat(scrolled.getTrailingFirst()).isGreaterThanOrEqualTo(0);
        assertThat(scrolled.getTrailingLast()).isEqualTo(scrolled.getVisibleFirst() - 1);
        assertThat(listener.mEntered).isNotEmpty();
        assertThat(listener.mExited).isNotEmpty();

        final int countBeforeClose = listener.mSnapshots.size();
        sub.close();
        assertThat(sub.isClosed()).isTrue();
        view.scrollByPixels(100);
        assertThat(listener.mSnapshots).hasSize(countBeforeClose);

        mRoot.removeView(view);
    }

    private static final class FramePreparations implements Executor, Runnable {
        private final List<Runnable> mTasks = new ArrayList<>();

        @Override
        public void execute(final Runnable task) {
            mTasks.add(task);
        }

        @Override
        public void run() {
            for (final Runnable task : mTasks) task.run();
        }
    }

    private static final class ThreadTrackingStagedAdapter extends BaseAdapter
            implements StagedAdapter, SharedRowPoolProvider {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;
        private final SharedRowPool mSharedPool;
        final AtomicInteger mUiCreates = new AtomicInteger();
        final AtomicInteger mBgCreates = new AtomicInteger();
        final AtomicInteger mBindCount = new AtomicInteger();

        ThreadTrackingStagedAdapter(
                final int count,
                final int width,
                final int height,
                final SharedRowPool sharedPool) {
            mCount = count;
            mWidth = width;
            mHeight = height;
            mSharedPool = sharedPool;
        }

        void resetUiCreateCount() {
            mUiCreates.set(0);
            mBindCount.set(0);
        }

        @Override
        public SharedRowPool getSharedRowPool(final int viewType) {
            return mSharedPool;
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
            if (Looper.myLooper() == Looper.getMainLooper()) {
                mUiCreates.incrementAndGet();
            } else {
                mBgCreates.incrementAndGet();
            }
            final View view = new View(context);
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }

        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            mBindCount.incrementAndGet();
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
}
