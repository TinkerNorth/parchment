// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class WorkingRangeAndParallaxPrefetchTest {
    private static final int VIEWPORT = 300;
    private static final int ROW_EXTENT = 100;
    private static final int CHAIN_LENGTH = 12;
    private static final Duration OBSERVER_FRAMES = Duration.ofMillis(500);

    private static final ParallaxOptions ONE_SCENE_START =
            new ParallaxOptions.Builder()
                    .alignment(ParallaxOptions.Alignment.START)
                    .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                    .build();

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        shadowOf(Looper.getMainLooper()).idle();
    }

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
        final VerticalListView listView = new VerticalListView(mActivity);
        listView.setAdapter(new FixedRowsAdapter(40, VIEWPORT, ROW_EXTENT));
        verifyWorkingRangeOnCollection(listView, spec, VIEWPORT, VIEWPORT, 250);

        // 2. GridView (vertical, 2 columns)
        final GridView<Adapter> gridView = new GridView<>(mActivity);
        gridView.setAdapter(new FixedRowsAdapter(60, VIEWPORT / 2, ROW_EXTENT));
        verifyWorkingRangeOnCollection(gridView, spec, VIEWPORT, VIEWPORT, 250);

        // 3. GridPatternView (vertical, repeating 2x1 mosaic)
        final GridPatternView<Adapter> patternView = new GridPatternView<>(mActivity);
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        tiles.add(new GridPatternItemDefinition(0, 0, 1, 1));
        tiles.add(new GridPatternItemDefinition(0, 1, 1, 1));
        patternView.addGridPatternGroupDefinition(tiles);
        patternView.setAdapter(new FixedRowsAdapter(60, VIEWPORT / 2, ROW_EXTENT));
        verifyWorkingRangeOnCollection(patternView, spec, VIEWPORT, VIEWPORT, 250);

        // 4. MasonryGridView (vertical, 2 columns)
        final MasonryGridView<Adapter> masonryView = new MasonryGridView<>(mActivity);
        masonryView.setAdapter(new AspectRatioRowsAdapter(60, 1.0f));
        verifyWorkingRangeOnCollection(masonryView, spec, VIEWPORT, VIEWPORT, 250);

        // 5. JustifiedGridView (vertical)
        final JustifiedGridView<Adapter> justifiedView = new JustifiedGridView<>(mActivity);
        justifiedView.setAdapter(new AspectRatioRowsAdapter(60, 1.5f));
        verifyWorkingRangeOnCollection(justifiedView, spec, VIEWPORT, VIEWPORT, 250);

        // 6. MaskedCarouselView (horizontal)
        final MaskedCarouselView<Adapter> carouselView = new MaskedCarouselView<>(mActivity);
        carouselView.setAdapter(new FixedRowsAdapter(30, 180, VIEWPORT));
        verifyWorkingRangeOnCollection(carouselView, spec, 400, VIEWPORT, 450);
    }

    @Test
    public void observerBeforeFirstAdapterWaitsForLayoutInsteadOfReceivingAnEmptyReset() {
        final VerticalListView list = new VerticalListView(mActivity);
        final RecordingRangeListener listener = new RecordingRangeListener();
        final WorkingRangeSubscription subscription = list.observeWorkingRange(listener);

        list.setAdapter(new FixedRowsAdapter(40, VIEWPORT, ROW_EXTENT));
        assertThat(listener.mSnapshots).isEmpty();
        assertThat(listener.mEntered).isEmpty();
        assertThat(listener.mExited).isEmpty();

        mountAndLayout(list, VIEWPORT, VIEWPORT);
        assertThat(listener.mSnapshots).hasSize(1);
        assertThat(listener.mLastSnapshot.getVisibleFirst()).isZero();
        assertThat(listener.mEntered).contains("PRELOAD:3", "DISPLAY:3");
        assertThat(listener.mExited).isEmpty();
        subscription.close();
        mRoot.removeView(list);
    }

    @Test
    public void observerAddedFromFirstLayoutSnapshotReceivesItsRangesInTheSamePass() {
        final ObserverChain chain = startObserverChain(2);
        final RecordingRangeListener first = chain.mListeners.get(0);
        final RecordingRangeListener late = chain.mListeners.get(1);

        assertThat(first.mSnapshots).hasSize(1);
        assertThat(late.mSnapshots).containsExactlyElementsOf(first.mSnapshots);
        assertThat(late.mEntered)
                .containsExactly("PRELOAD:3", "PRELOAD:4", "DISPLAY:3", "DISPLAY:4");
        assertThat(late.mExited).isEmpty();
        closeObserverChain(chain);
    }

    @Test
    public void observerChainFinishesOnLaterFramesWithoutAnotherLayoutOrScroll() {
        final ObserverChain chain = startObserverChain(CHAIN_LENGTH);
        assertThat(chain.mListeners).hasSizeLessThan(CHAIN_LENGTH);

        shadowOf(Looper.getMainLooper()).idleFor(OBSERVER_FRAMES);

        assertThat(chain.mListeners).hasSize(CHAIN_LENGTH);
        assertThat(chain.mMaxDepth).isLessThanOrEqualTo(2);
        final WorkingRangeSnapshot initial = chain.mListeners.get(0).mLastSnapshot;
        for (final RecordingRangeListener listener : chain.mListeners) {
            assertThat(listener.mSnapshots).containsExactly(initial);
            assertThat(listener.mEntered)
                    .containsExactly("PRELOAD:3", "PRELOAD:4", "DISPLAY:3", "DISPLAY:4");
            assertThat(listener.mExited).isEmpty();
        }
        closeObserverChain(chain);
    }

    @Test
    public void observerChainResetBeforeNextFrameWaitsForReplacementLayout() {
        final ObserverChain chain = startObserverChain(CHAIN_LENGTH);
        final RecordingRangeListener first = chain.mListeners.get(0);
        final int pendingIndex = chain.mListeners.size() - 1;
        final RecordingRangeListener pending = chain.mListeners.get(pendingIndex);
        assertThat(pending.mSnapshots).isEmpty();

        chain.mList.setAdapter(new FixedRowsAdapter(4, VIEWPORT, ROW_EXTENT));
        shadowOf(Looper.getMainLooper()).idleFor(OBSERVER_FRAMES);

        assertThat(first.mLastSnapshot).isSameAs(WorkingRangeSnapshot.EMPTY);
        assertThat(pending.mSnapshots).isEmpty();
        assertThat(pending.mEntered).isEmpty();
        assertThat(pending.mExited).isEmpty();

        ProfileViews.layoutExact(chain.mList, VIEWPORT, VIEWPORT);
        shadowOf(Looper.getMainLooper()).idleFor(OBSERVER_FRAMES);
        assertThat(chain.mListeners).hasSize(CHAIN_LENGTH);
        for (int i = pendingIndex; i < CHAIN_LENGTH; i++) {
            final RecordingRangeListener listener = chain.mListeners.get(i);
            assertThat(listener.mSnapshots).containsExactly(first.mLastSnapshot);
            assertThat(listener.mEntered).containsExactly("PRELOAD:3", "DISPLAY:3");
            assertThat(listener.mExited).isEmpty();
        }
        closeObserverChain(chain);
    }

    private ObserverChain startObserverChain(final int length) {
        final VerticalListView list = new VerticalListView(mActivity);
        list.setAdapter(new FixedRowsAdapter(5, VIEWPORT, ROW_EXTENT));
        final ObserverChain chain = new ObserverChain(list, length);
        chain.subscribeNext();
        // Keep the list attached for frame callbacks without incidental parent layouts.
        mRoot.suppressLayout(true);
        mRoot.addView(list, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        ProfileViews.layoutExact(list, VIEWPORT, VIEWPORT);
        return chain;
    }

    private void closeObserverChain(final ObserverChain chain) {
        for (final ChainedRangeListener listener : chain.mListeners) {
            listener.mSubscription.close();
        }
        assertThat(host(chain.mList).mPrefetchCoordinator.hasSubscribers()).isFalse();
        mRoot.removeView(chain.mList);
        mRoot.suppressLayout(false);
    }

    @Test
    public void adapterReplacementClearsExistingObserversAndKeepsNewObserversPending() {
        final VerticalListView list = mountedWorkingRangeList();
        final RecordingRangeListener existing = new RecordingRangeListener();
        final WorkingRangeSubscription first = list.observeWorkingRange(existing);
        assertThat(existing.mEntered).isNotEmpty();
        list.requestLayout();
        final RecordingRangeListener late = new RecordingRangeListener();
        final WorkingRangeSubscription second = list.observeWorkingRange(late);

        list.setAdapter(new FixedRowsAdapter(5, VIEWPORT, ROW_EXTENT));
        assertThat(existing.mLastSnapshot).isSameAs(WorkingRangeSnapshot.EMPTY);
        assertThat(existing.mExited).containsExactlyElementsOf(existing.mEntered);
        assertThat(late.mSnapshots).isEmpty();
        assertThat(late.mEntered).isEmpty();
        assertThat(late.mExited).isEmpty();

        ProfileViews.layoutExact(list, VIEWPORT, VIEWPORT);
        assertThat(late.mSnapshots).containsExactly(existing.mLastSnapshot);
        assertThat(late.mEntered)
                .containsExactly("PRELOAD:3", "PRELOAD:4", "DISPLAY:3", "DISPLAY:4");
        assertThat(late.mExited).isEmpty();
        second.close();
        first.close();
        mRoot.removeView(list);
    }

    @Test
    public void lateObserverDuringPendingLayoutReceivesInitialEntersEvenIfBoundsStayTheSame() {
        final VerticalListView list = mountedWorkingRangeList();
        final RecordingRangeListener existing = new RecordingRangeListener();
        final WorkingRangeSubscription first = list.observeWorkingRange(existing);
        assertThat(existing.mEntered).isNotEmpty();

        list.requestLayout();
        final RecordingRangeListener late = new RecordingRangeListener();
        final WorkingRangeSubscription second = list.observeWorkingRange(late);
        assertThat(late.mSnapshots).isEmpty();
        assertThat(late.mEntered).isEmpty();
        ProfileViews.layoutExact(list, VIEWPORT, VIEWPORT);

        assertThat(existing.mSnapshots).hasSize(1);
        assertThat(late.mSnapshots).containsExactly(existing.mLastSnapshot);
        assertThat(late.mEntered).containsExactlyElementsOf(existing.mEntered);
        assertThat(late.mExited).isEmpty();
        mRoot.removeView(list);
        assertThat(late.mExited).containsExactlyElementsOf(late.mEntered);
        second.close();
        first.close();
    }

    @Test
    public void lateObserverDuringPendingLayoutStartsWithSettledTiersAndNoInheritedExits() {
        final VerticalListView list = mountedWorkingRangeList();
        final RecordingRangeListener existing = new RecordingRangeListener();
        final WorkingRangeSubscription first = list.observeWorkingRange(existing);
        list.requestLayout();
        final RecordingRangeListener late = new RecordingRangeListener();
        final WorkingRangeSubscription second = list.observeWorkingRange(late);
        list.setWorkingRangeSpec(
                new WorkingRangeSpec.Builder()
                        .preloadLeadingScreens(1.0f)
                        .displayLeadingScreens(0.0f)
                        .build());
        assertThat(late.mSnapshots).isEmpty();
        ProfileViews.layoutExact(list, VIEWPORT, VIEWPORT);

        assertThat(existing.mExited).contains("DISPLAY:3");
        assertThat(late.mSnapshots).containsExactly(existing.mLastSnapshot);
        assertThat(late.mExited).isEmpty();
        assertThat(late.mEntered).containsExactly("PRELOAD:3", "PRELOAD:4", "PRELOAD:5");
        second.close();
        first.close();
        mRoot.removeView(list);
    }

    @Test
    public void throwingDuringInitialDeliveryReleasesOnlyTheUnreturnedSubscription() {
        final VerticalListView list = mountedWorkingRangeList();
        final RecordingRangeListener existing = new RecordingRangeListener();
        final WorkingRangeSubscription first = list.observeWorkingRange(existing);
        final IllegalStateException failure = new IllegalStateException("initial enter failed");
        final OnWorkingRangeListener failing =
                new OnWorkingRangeListener() {
                    @Override
                    public void onWorkingRangeChanged(
                            final View view, final WorkingRangeSnapshot snapshot) {}

                    @Override
                    public void onItemEnteredRange(
                            final int position, final WorkingRangeTier tier) {
                        throw failure;
                    }
                };
        assertThatThrownBy(() -> list.observeWorkingRange(failing)).isSameAs(failure);

        assertThat(list.scrollByPixels(ROW_EXTENT)).isPositive();
        assertThat(existing.mExited).isNotEmpty();
        first.close();
        assertThat(host(list).mPrefetchCoordinator.hasSubscribers()).isFalse();
        mRoot.removeView(list);
    }

    private VerticalListView mountedWorkingRangeList() {
        final VerticalListView list = new VerticalListView(mActivity);
        list.setAdapter(new FixedRowsAdapter(40, VIEWPORT, ROW_EXTENT));
        mountAndLayout(list, VIEWPORT, VIEWPORT);
        return list;
    }

    @Test
    public void workingRange_thermalScaling_clampsAtModerateClearsAtSevereAndRestoresOnCooling() {
        final FakeThermalSource thermalSource = new FakeThermalSource();
        final ThermalGovernor governor = new ThermalGovernor(thermalSource);

        final VerticalListView list = new VerticalListView(mActivity);
        host(list).mFramePipeline.mTelemetry.installThermalGovernorForTest(governor);
        list.setItemPrefetchCount(2);
        list.setWorkingRangeSpec(
                new WorkingRangeSpec.Builder()
                        .preloadLeadingScreens(3.0f)
                        .displayLeadingScreens(1.5f)
                        .trailingScreens(0.5f)
                        .displayListWarmupEnabled(true)
                        .build());
        list.setAdapter(new FixedRowsAdapter(60, VIEWPORT, ROW_EXTENT));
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
            final VerticalListView list = new VerticalListView(mActivity);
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
            final VerticalListView directList = new VerticalListView(mActivity);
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

            final VerticalListView sharedList = new VerticalListView(mActivity);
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
    public void
            parallaxView_passiveBackgroundPrefetch_optInPrePreparesNextSceneWithZeroHandoffCost() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final VerticalListView background = new VerticalListView(mActivity);
        final VerticalListView foreground = new VerticalListView(mActivity);

        final TrackingStagedAdapter bgAdapter =
                new TrackingStagedAdapter(10, VIEWPORT, VIEWPORT, false);
        final FixedRowsAdapter fgAdapter = new FixedRowsAdapter(10, VIEWPORT, VIEWPORT);
        background.setItemPrefetchEnabled(true);
        background.setItemViewCacheSize(4);
        background.setAdapter(bgAdapter);
        foreground.setAdapter(fgAdapter);

        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);
        assertThat(background.sceneLayout().mPassive.drawnScene(0)).isNotNull();
        assertThat(background.sceneLayout().mPassive.drawnScene(1)).isNull();

        final RecordingRangeListener bgRangeListener = new RecordingRangeListener();
        final WorkingRangeSubscription bgSub = background.observeWorkingRange(bgRangeListener);
        bgAdapter.resetCounters();

        // Drag foreground forward within scene 0 (approaching handoff to scene 1, before scene 1
        // enters the passive background).
        dragVertical(foreground, -80);
        assertThat(background.sceneLayout().mPassive.drawnScene(0)).isNotNull();
        assertThat(background.sceneLayout().mPassive.drawnScene(1)).isNull();

        // Run post-traversal ReadyHosts prefetch on background.
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(bgAdapter.mBoundPositions).contains(1);
        assertThat(bgRangeListener.mLastSnapshot).isNotNull();
        assertThat(bgRangeListener.mLastSnapshot.getDisplayFirst()).isEqualTo(1);

        // Reset counters and cross the handoff boundary onto scene 1 -> 0 creates, 0 binds!
        bgAdapter.resetCounters();
        dragVertical(foreground, -140);
        assertThat(background.sceneLayout().mPassive.drawnScene(1)).isNotNull();
        assertThat(bgAdapter.mCreateCalls).isZero();
        assertThat(bgAdapter.mBindCalls).isZero();

        bgSub.close();
        mRoot.removeView(stage);
    }

    @Test
    public void
            parallaxView_passiveBackgroundPrefetch_disabledByDefaultAndSuspendedUnderSevereThermal() {
        // Part A: Disabled by default -> 0 speculative background creates/binds.
        final ParallaxView defaultStage = new ParallaxView(mActivity);
        defaultStage.setOptions(ONE_SCENE_START);
        final VerticalListView defaultBg = new VerticalListView(mActivity);
        final VerticalListView defaultFg = new VerticalListView(mActivity);
        final TrackingStagedAdapter defaultBgAdapter =
                new TrackingStagedAdapter(10, VIEWPORT, VIEWPORT, false);
        defaultBg.setAdapter(defaultBgAdapter);
        defaultFg.setAdapter(new FixedRowsAdapter(10, VIEWPORT, VIEWPORT));
        defaultStage.addView(defaultBg);
        defaultStage.addView(defaultFg);
        mountAndLayout(defaultStage, VIEWPORT, VIEWPORT);
        defaultBgAdapter.resetCounters();

        dragVertical(defaultFg, -80);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(defaultBg.sceneLayout().mPassive.drawnScene(1)).isNull();
        assertThat(defaultBgAdapter.mCreateCalls).isZero();
        assertThat(defaultBgAdapter.mBindCalls).isZero();
        mRoot.removeView(defaultStage);

        // Part B: Opted-in background under SEVERE thermal pressure -> 0 speculative binds & empty
        // speculative working range.
        final FakeThermalSource severeSource = new FakeThermalSource();
        severeSource.mStatus = ThermalGovernor.STATUS_SEVERE;
        final ThermalGovernor fgGovernor = new ThermalGovernor(severeSource);
        fgGovernor.update(1L);
        final ThermalGovernor bgGovernor = new ThermalGovernor(severeSource);
        bgGovernor.update(1L);

        final ParallaxView severeStage = new ParallaxView(mActivity);
        severeStage.setOptions(ONE_SCENE_START);
        final VerticalListView severeBg = new VerticalListView(mActivity);
        final VerticalListView severeFg = new VerticalListView(mActivity);
        host(severeFg).mFramePipeline.mTelemetry.installThermalGovernorForTest(fgGovernor);
        host(severeBg).mFramePipeline.mTelemetry.installThermalGovernorForTest(bgGovernor);
        severeBg.setItemPrefetchEnabled(true);
        severeBg.setItemViewCacheSize(4);

        final TrackingStagedAdapter severeBgAdapter =
                new TrackingStagedAdapter(10, VIEWPORT, VIEWPORT, false);
        severeBg.setAdapter(severeBgAdapter);
        severeFg.setAdapter(new FixedRowsAdapter(10, VIEWPORT, VIEWPORT));
        severeStage.addView(severeBg);
        severeStage.addView(severeFg);
        mountAndLayout(severeStage, VIEWPORT, VIEWPORT);

        final RecordingRangeListener severeRangeListener = new RecordingRangeListener();
        final WorkingRangeSubscription severeSub =
                severeBg.observeWorkingRange(severeRangeListener);
        severeBgAdapter.resetCounters();

        dragVertical(severeFg, -80);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(severeBg.sceneLayout().mPassive.drawnScene(1)).isNull();
        assertThat(severeBgAdapter.mCreateCalls).isZero();
        assertThat(severeBgAdapter.mBindCalls).isZero();
        assertThat(severeRangeListener.mLastSnapshot).isNotNull();
        assertThat(severeRangeListener.mLastSnapshot.getDisplayFirst())
                .isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(severeRangeListener.mLastSnapshot.getPreloadFirst())
                .isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(severeRangeListener.mLastSnapshot.getLandingFirst())
                .isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);

        severeSub.close();
        mRoot.removeView(severeStage);
    }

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
        list.setAdapter(new FixedRowsAdapter(20, VIEWPORT, ROW_EXTENT));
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
        final FixedRowsAdapter pinnedSection = new FixedRowsAdapter(24, VIEWPORT / 2, ROW_EXTENT);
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
    public void
            parallaxView_passiveWorkingRange_separatesLandingAndStopsAtCircularWrapDiscontinuity() {
        // Part A: Fast settling fling with disjoint landing scene -> landing stays in landing
        // bounds and NEVER merges with sequential DISPLAY/PRELOAD.
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final VerticalListView background = new VerticalListView(mActivity);
        final VerticalListView foreground = new VerticalListView(mActivity);
        background.setItemPrefetchEnabled(true);
        background.setItemViewCacheSize(4);
        background.setAdapter(new FixedRowsAdapter(20, VIEWPORT, VIEWPORT));
        foreground.setAdapter(new FixedRowsAdapter(20, VIEWPORT, VIEWPORT));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);

        final RecordingRangeListener bgListener = new RecordingRangeListener();
        final WorkingRangeSubscription bgSub = background.observeWorkingRange(bgListener);

        flingVertical(foreground.mInitializer, -8000f);
        foreground.advanceSettlingFrame(16_666_667L);
        assertThat(host(foreground).currentScrollState()).isEqualTo(ScrollState.settling);

        final WorkingRangeSnapshot flingSnap = bgListener.mLastSnapshot;
        assertThat(flingSnap).isNotNull();
        assertThat(flingSnap.getLandingFirst()).isGreaterThan(flingSnap.getVisibleLast());
        if (flingSnap.getPreloadFirst() >= 0) {
            assertThat(flingSnap.getPreloadLast()).isLessThan(flingSnap.getLandingFirst());
        }
        if (flingSnap.getDisplayFirst() >= 0) {
            assertThat(flingSnap.getDisplayLast() - flingSnap.getDisplayFirst())
                    .isLessThanOrEqualTo(2);
            assertThat(flingSnap.getDisplayLast()).isLessThan(flingSnap.getLandingFirst());
        }

        foreground.stopScroll();
        bgSub.close();
        mRoot.removeView(stage);

        // Part B: Circular Seam.WRAP background -> upcoming sequential scenes [9, 0, 1] must stop
        // at wrap discontinuity so PRELOAD is [9..9] (NEVER merged into [0..9]).
        final ParallaxView wrapStage = new ParallaxView(mActivity);
        wrapStage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .seam(ParallaxOptions.Seam.WRAP)
                        .build());
        final CircularVerticalListView wrapBg = new CircularVerticalListView(mActivity);
        final CircularVerticalListView wrapFg = new CircularVerticalListView(mActivity);
        wrapBg.setAdapter(new FixedRowsAdapter(10, VIEWPORT, VIEWPORT));
        wrapFg.setAdapter(new FixedRowsAdapter(10, VIEWPORT, VIEWPORT));
        wrapStage.addView(wrapBg);
        wrapStage.addView(wrapFg);
        mountAndLayout(wrapStage, VIEWPORT, VIEWPORT);

        final RecordingRangeListener wrapListener = new RecordingRangeListener();
        final WorkingRangeSubscription wrapSub = wrapBg.observeWorkingRange(wrapListener);

        // Position foreground at scene 8 (upcoming sequential scenes are 9, 0, 1...).
        assertThat(wrapFg.scrollByPixels(8 * VIEWPORT)).isEqualTo(8 * VIEWPORT);
        dragVertical(wrapFg, -40);
        final WorkingRangeSnapshot beforeSeam = wrapListener.mLastSnapshot;
        assertThat(beforeSeam).isNotNull();
        assertThat(beforeSeam.getPreloadFirst()).isEqualTo(9);
        assertThat(beforeSeam.getPreloadLast()).isEqualTo(9);

        // Cross onto scene 9 -> upcoming sequential scenes are [0, 1, ...] (valid contiguous wrap).
        dragVertical(wrapFg, -VIEWPORT);
        final WorkingRangeSnapshot atSeam = wrapListener.mLastSnapshot;
        assertThat(atSeam).isNotNull();
        assertThat(atSeam.getDisplayFirst()).isEqualTo(0);
        assertThat(atSeam.getPreloadFirst()).isEqualTo(0);
        assertThat(atSeam.getPreloadLast()).isLessThan(9);

        wrapSub.close();
        mRoot.removeView(wrapStage);
    }

    @Test
    public void parallaxView_multiRowOneScene_startAlignmentBackward_prefetchesUpcomingOnly() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final TrackingStagedAdapter bgAdapter =
                new TrackingStagedAdapter(20, VIEWPORT, VIEWPORT, false);
        final VerticalListView background = new VerticalListView(mActivity);
        final VerticalListView foreground = new VerticalListView(mActivity);
        background.setItemPrefetchEnabled(true);
        background.setItemViewCacheSize(6);
        background.setAdapter(bgAdapter);
        foreground.setAdapter(new FixedRowsAdapter(20, VIEWPORT, ROW_EXTENT));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);

        // Position foreground so rows [5, 6, 7] fill the 300px viewport -> START projects scene 5.
        assertThat(foreground.scrollByPixels(5 * ROW_EXTENT)).isEqualTo(5 * ROW_EXTENT);
        assertThat(background.sceneLayout().mPassive.drawnScene(5)).isNotNull();

        final RecordingRangeListener bgListener = new RecordingRangeListener();
        final WorkingRangeSubscription bgSub = background.observeWorkingRange(bgListener);
        bgAdapter.resetCounters();

        // Drag backward (dir = -1): scene 4 must be first in DISPLAY/PRELOAD and prefetched, while
        // trailing visible foreground rows 6 and 7 must NOT appear in DISPLAY/PRELOAD or prefetch.
        dragVerticalDirected(foreground, 20);
        final WorkingRangeSnapshot backward = bgListener.mLastSnapshot;
        assertThat(backward).isNotNull();
        assertThat(backward.getScrollDirection()).isEqualTo(-1);
        assertThat(backward.getVisibleFirst()).isEqualTo(5);
        assertThat(backward.getVisibleLast()).isEqualTo(5);
        assertThat(backward.getDisplayLast()).isEqualTo(4);
        assertThat(backward.getDisplayFirst()).isLessThanOrEqualTo(4);
        assertThat(backward.getPreloadLast()).isEqualTo(4);

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(bgAdapter.mBoundPositions).contains(4);
        assertThat(bgAdapter.mBoundPositions).doesNotContain(6);
        assertThat(bgAdapter.mBoundPositions).doesNotContain(7);

        bgSub.close();
        mRoot.removeView(stage);
    }

    @Test
    public void
            parallaxView_multiRowOneScene_centerAndEndAlignmentForward_excludesAlreadyPassedScenes() {
        // Part A: Alignment.CENTER + ONE_SCENE scrolling forward from [5, 6, 7] (active scene 6).
        // Upcoming scenes 7 and 8 must be targeted, while already-passed scene 5 is excluded.
        final ParallaxView centerStage = new ParallaxView(mActivity);
        centerStage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.CENTER)
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build());
        final TrackingStagedAdapter centerBgAdapter =
                new TrackingStagedAdapter(20, VIEWPORT, VIEWPORT, false);
        final VerticalListView centerBg = new VerticalListView(mActivity);
        final VerticalListView centerFg = new VerticalListView(mActivity);
        centerBg.setItemPrefetchEnabled(true);
        centerBg.setItemViewCacheSize(6);
        centerBg.setAdapter(centerBgAdapter);
        centerFg.setAdapter(new FixedRowsAdapter(20, VIEWPORT, ROW_EXTENT));
        centerStage.addView(centerBg);
        centerStage.addView(centerFg);
        mountAndLayout(centerStage, VIEWPORT, VIEWPORT);

        assertThat(centerFg.scrollByPixels(5 * ROW_EXTENT)).isEqualTo(5 * ROW_EXTENT);
        assertThat(centerBg.sceneLayout().mPassive.drawnScene(6)).isNotNull();

        final RecordingRangeListener centerListener = new RecordingRangeListener();
        final WorkingRangeSubscription centerSub = centerBg.observeWorkingRange(centerListener);
        centerBgAdapter.resetCounters();

        dragVerticalDirected(centerFg, -20);
        final WorkingRangeSnapshot centerSnap = centerListener.mLastSnapshot;
        assertThat(centerSnap).isNotNull();
        assertThat(centerSnap.getScrollDirection()).isEqualTo(1);
        assertThat(centerSnap.getVisibleFirst()).isEqualTo(6);
        assertThat(centerSnap.getDisplayFirst()).isEqualTo(7);
        assertThat(centerSnap.getPreloadFirst()).isEqualTo(7);
        assertThat(centerSnap.getPreloadLast()).isGreaterThanOrEqualTo(8);

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(centerBgAdapter.mBoundPositions).contains(7, 8);
        assertThat(centerBgAdapter.mBoundPositions).doesNotContain(5);

        centerSub.close();
        mRoot.removeView(centerStage);

        // Part B: Alignment.END + ONE_SCENE scrolling forward from [5, 6, 7] (active scene 7).
        // Upcoming scene 8 must be first in DISPLAY/PRELOAD and prefetched, while already-passed
        // scenes 5 and 6 are excluded.
        final ParallaxView endStage = new ParallaxView(mActivity);
        endStage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.END)
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build());
        final TrackingStagedAdapter endBgAdapter =
                new TrackingStagedAdapter(20, VIEWPORT, VIEWPORT, false);
        final VerticalListView endBg = new VerticalListView(mActivity);
        final VerticalListView endFg = new VerticalListView(mActivity);
        endBg.setItemPrefetchEnabled(true);
        endBg.setItemViewCacheSize(6);
        endBg.setAdapter(endBgAdapter);
        endFg.setAdapter(new FixedRowsAdapter(20, VIEWPORT, ROW_EXTENT));
        endStage.addView(endBg);
        endStage.addView(endFg);
        mountAndLayout(endStage, VIEWPORT, VIEWPORT);

        assertThat(endFg.scrollByPixels(5 * ROW_EXTENT)).isEqualTo(5 * ROW_EXTENT);
        assertThat(endBg.sceneLayout().mPassive.drawnScene(7)).isNotNull();

        final RecordingRangeListener endListener = new RecordingRangeListener();
        final WorkingRangeSubscription endSub = endBg.observeWorkingRange(endListener);
        endBgAdapter.resetCounters();

        dragVerticalDirected(endFg, -20);
        final WorkingRangeSnapshot endSnap = endListener.mLastSnapshot;
        assertThat(endSnap).isNotNull();
        assertThat(endSnap.getScrollDirection()).isEqualTo(1);
        assertThat(endSnap.getVisibleFirst()).isEqualTo(7);
        assertThat(endSnap.getDisplayFirst()).isEqualTo(8);
        assertThat(endSnap.getPreloadFirst()).isEqualTo(8);

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(endBgAdapter.mBoundPositions).contains(8);
        assertThat(endBgAdapter.mBoundPositions).doesNotContain(5);
        assertThat(endBgAdapter.mBoundPositions).doesNotContain(6);

        endSub.close();
        mRoot.removeView(endStage);
    }

    @Test
    public void
            parallaxView_gridPatternForegroundWithPinnedStickyHeading_excludesStickySceneZero() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final FixedRowsAdapter sectionItems = new FixedRowsAdapter(26, VIEWPORT / 2, ROW_EXTENT);
        final SectionAdapter sections = new SectionAdapter(1, true);
        sections.insertSection(0, sectionItems);

        final GridPatternView<Adapter> foreground = new GridPatternView<>(mActivity);
        foreground.setSectionLayoutLookup(child -> SectionLayout.grid(2).withPinnedHeader(60));
        foreground.setAdapter(sections);

        final TrackingStagedAdapter bgAdapter =
                new TrackingStagedAdapter(14, VIEWPORT, VIEWPORT, false);
        final VerticalListView background = new VerticalListView(mActivity);
        background.setItemPrefetchEnabled(true);
        background.setItemViewCacheSize(6);
        background.setAdapter(bgAdapter);

        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);

        // Scroll past cell 0 so the sticky heading at position 0 is pinned while in-flow cells are
        // well down the list.
        assertThat(foreground.scrollByPixels(700)).isPositive();
        assertThat(host(foreground).sceneLayout().getPinnedHeading()).isNotNull();

        final RecordingRangeListener bgListener = new RecordingRangeListener();
        final WorkingRangeSubscription bgSub = background.observeWorkingRange(bgListener);
        final int activeScene = bgListener.mLastSnapshot.getVisibleFirst();
        assertThat(activeScene).isGreaterThanOrEqualTo(3);

        // Forward drag: upcoming scenes must be strictly > activeScene (never sticky scene 0 or
        // scrolled-past scenes).
        bgAdapter.resetCounters();
        dragVerticalDirected(foreground, -20);
        final WorkingRangeSnapshot fwd = bgListener.mLastSnapshot;
        assertThat(fwd.getScrollDirection()).isEqualTo(1);
        assertThat(fwd.getDisplayFirst()).isGreaterThan(activeScene);
        assertThat(fwd.getPreloadFirst()).isGreaterThan(activeScene);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(bgAdapter.mBoundPositions).contains(activeScene + 1);
        assertThat(bgAdapter.mBoundPositions).doesNotContain(0);
        for (final int boundPos : bgAdapter.mBoundPositions) {
            assertThat(boundPos).isGreaterThan(activeScene);
        }

        // Backward drag: upcoming scenes must be strictly < activeScene and must NOT jump to
        // pinned sticky scene 0.
        bgAdapter.resetCounters();
        dragVerticalDirected(foreground, 20);
        final WorkingRangeSnapshot rev = bgListener.mLastSnapshot;
        assertThat(rev.getScrollDirection()).isEqualTo(-1);
        assertThat(rev.getDisplayLast()).isLessThan(activeScene);
        assertThat(rev.getPreloadLast()).isLessThan(activeScene);
        assertThat(rev.getDisplayFirst()).isGreaterThan(0);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(bgAdapter.mBoundPositions).contains(activeScene - 1);
        assertThat(bgAdapter.mBoundPositions).doesNotContain(0);

        bgSub.close();
        mRoot.removeView(stage);
    }

    @Test
    public void dragReleaseAndCancel_withoutScrollListener_resetsDirectionToZeroAndCancelsPrefetch()
            throws Exception {
        final VerticalListView list = new VerticalListView(mActivity);
        list.setItemPrefetchEnabled(true);
        list.setItemViewCacheSize(4);
        list.setAdapter(new FixedRowsAdapter(30, VIEWPORT, ROW_EXTENT));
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

    @Test
    @Config(qualifiers = "mdpi", sdk = 30)
    public void
            displayListWarmupDisabledAndModerateThermal_clearsS3DoneJobsAndDoesNotBlockCandidates() {
        final Clock clock = new Clock();
        final FakeThermalSource thermalSource = new FakeThermalSource();
        final ThermalGovernor governor = new ThermalGovernor(thermalSource);
        final TimedStagedAdapter adapter =
                new TimedStagedAdapter(
                        30, VIEWPORT, ROW_EXTENT, clock, 1_000_000L, 1_000_000L, 500_000L);
        final TimedListView list = new TimedListView(mActivity, clock);
        host(list).mFramePipeline.mTelemetry.installThermalGovernorForTest(governor);
        list.setItemPrefetchEnabled(true);
        list.setItemViewCacheSize(6);
        final WorkingRangeSpec warmupSpec =
                new WorkingRangeSpec.Builder().displayListWarmupEnabled(true).build();
        list.setWorkingRangeSpec(warmupSpec);
        list.setAdapter(adapter);
        mountAndLayout(list, VIEWPORT, VIEWPORT);
        adapter.resetCounters();

        final LayoutManager<View> layout = list.sceneLayout();
        final AdapterViewManager recycler = list.mRecycler;

        // Supply budget finishing S1 (1ms) + S2 (1ms) + S3 (0.5ms) = 2.5ms, leaving 0.4ms < 0.5ms
        // COLD_WARMUP_NANOS so row 3 parks in STAGE_S3_DONE.
        assertThat(
                        recycler.prefetchStep(
                                list,
                                3,
                                layout.prefetchWidthMeasureSpec(3),
                                layout.prefetchHeightMeasureSpec(3),
                                clock.mNow + 2_900_000L,
                                true))
                .isTrue();
        assertThat(recycler.hasPendingPreparedJob(true)).isTrue();
        assertThat(recycler.hasPendingPreparedJob(false)).isFalse();

        // Disabling displayListWarmupEnabled must clear parked STAGE_S3_DONE jobs immediately.
        list.setWorkingRangeSpec(warmupSpec.toBuilder().displayListWarmupEnabled(false).build());
        assertThat(recycler.hasPendingPreparedJob(true)).isFalse();
        assertThat(layout.mPrefetch.shouldSchedulePrefetch(-1)).isFalse();

        // Re-enable warmup, park row 4 in STAGE_S3_DONE, then escalate thermal tier to MODERATE.
        list.setWorkingRangeSpec(warmupSpec);
        assertThat(
                        recycler.prefetchStep(
                                list,
                                4,
                                layout.prefetchWidthMeasureSpec(4),
                                layout.prefetchHeightMeasureSpec(4),
                                clock.mNow + 2_900_000L,
                                true))
                .isTrue();
        assertThat(recycler.hasPendingPreparedJob(true)).isTrue();

        final long baseTime = host(list).mFramePipeline.currentFrameTimeNanos();
        thermalSource.mStatus = ThermalGovernor.STATUS_MODERATE;
        governor.update(baseTime + ThermalGovernor.STATUS_POLL_INTERVAL_NANOS + 1L);
        host(list).mFramePipeline.mTelemetry.updateThermalTierAndApplyPrefetch();
        assertThat(recycler.hasPendingPreparedJob(true)).isFalse();

        // Under MODERATE with generous budget, prefetchPlanned must prepare BOTH candidate 5 and
        // candidate 6 in one pass (per-position hasIncompleteUiJob must not stall candidate 6).
        adapter.resetCounters();
        final ScrollTrajectoryPredictor predictor = host(list).mTrajectoryPredictor;
        predictor.beginPlan();
        predictor.offerCandidate(
                5,
                20_000_000L,
                200_000_000L,
                2_000_000L,
                1_000_000L,
                16_666_667L,
                500.0,
                VIEWPORT,
                500_000_000L,
                false,
                true,
                true);
        predictor.offerCandidate(
                6,
                30_000_000L,
                220_000_000L,
                2_000_000L,
                1_000_000L,
                16_666_667L,
                500.0,
                VIEWPORT,
                500_000_000L,
                false,
                true,
                true);
        layout.mPrefetch.setPlannedCandidates(predictor);
        layout.mPrefetch.prefetchAdjacent(-ROW_EXTENT, clock.mNow + 50_000_000L);
        assertThat(adapter.mBindCalls).isEqualTo(2);

        layout.mPrefetch.clearPlannedCandidates();
        mRoot.removeView(list);
    }

    @Test
    public void prefetchPlanned_zeroCacheSize_protectsLandingZoneEntryOnFirstCandidate() {
        final TrackingStagedAdapter adapter =
                new TrackingStagedAdapter(40, VIEWPORT, ROW_EXTENT, false);
        final VerticalListView list = new VerticalListView(mActivity);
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
        final VerticalListView sibling = new VerticalListView(mActivity);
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

    @Test
    public void
            reentrantSetWorkingRangeSpec_insideOnWorkingRangeChangedDuringLayout_emitsUpdatedWiderRangeImmediately() {
        final VerticalListView list = new VerticalListView(mActivity);
        final WorkingRangeSpec narrow =
                new WorkingRangeSpec.Builder()
                        .displayLeadingScreens(0.5f)
                        .preloadLeadingScreens(1.0f)
                        .trailingScreens(0.0f)
                        .build();
        final WorkingRangeSpec wide =
                new WorkingRangeSpec.Builder()
                        .displayLeadingScreens(2.0f)
                        .preloadLeadingScreens(4.0f)
                        .trailingScreens(0.0f)
                        .build();
        list.setWorkingRangeSpec(narrow);
        list.setAdapter(new FixedRowsAdapter(40, VIEWPORT, ROW_EXTENT));

        final List<WorkingRangeSnapshot> snapshots = new ArrayList<>();
        final boolean[] widened = {false};
        final WorkingRangeSubscription sub =
                list.observeWorkingRange((view, snapshot) -> {
                    snapshots.add(snapshot);
                    if (!widened[0] && !snapshot.isEmpty()) {
                        widened[0] = true;
                        list.setWorkingRangeSpec(wide);
                    }
                });

        // Single idle layout pass (no scroll): re-entrant spec update during onLayout() must be
        // drained immediately after layoutFrameInternal completes.
        mountAndLayout(list, VIEWPORT, VIEWPORT);

        assertThat(widened[0]).isTrue();
        assertThat(snapshots).hasSizeGreaterThanOrEqualTo(2);
        final WorkingRangeSnapshot latest = snapshots.get(snapshots.size() - 1);
        assertThat(latest.getVisibleFirst()).isEqualTo(0);
        assertThat(latest.getVisibleLast()).isEqualTo(2);
        // 3 items/screen * 2.0 display screens = 6 items ([3..8]); 4.0 preload screens = 12 items
        // ([3..14]).
        assertThat(latest.getDisplayFirst()).isEqualTo(3);
        assertThat(latest.getDisplayLast()).isEqualTo(8);
        assertThat(latest.getPreloadFirst()).isEqualTo(3);
        assertThat(latest.getPreloadLast()).isEqualTo(14);

        sub.close();
        mRoot.removeView(list);
    }

    @Test
    public void flingSnap_warmShortFling_neverDoubleBindsOrBindsPastLandingZone() {
        final int cardExtent = 64;
        final int viewport = 480;
        final TrackingStagedAdapter adapter =
                new TrackingStagedAdapter(80, VIEWPORT, cardExtent, false);
        final VerticalListView list = new VerticalListView(mActivity);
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
    public void parallaxViewPredictsTheNextCutWhileTheCurrentSceneIsStillPanning() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final VerticalListView foreground = new VerticalListView(mActivity);
        final VerticalListView background = new VerticalListView(mActivity);
        final TrackingStagedAdapter rows = new TrackingStagedAdapter(3, VIEWPORT, VIEWPORT, false);
        background.setItemViewCacheSize(2);
        background.setItemPrefetchEnabled(true);
        background.setItemPrefetchCount(1);
        background.setAdapter(rows);
        foreground.setAdapter(new FixedRowsAdapter(3, VIEWPORT, 2 * VIEWPORT));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);
        assertThat(foreground.sceneLayout().mPassive.sceneGeometry().extent(1))
                .isEqualTo(2 * VIEWPORT);
        rows.resetCounters();
        dragVerticalDirected(foreground, -260);
        assertThat(foreground.getChildAt(0).getTop()).isBetween(-299, -225);
        assertThat(background.sceneLayout().mPassive.drawnScene(0)).isNotNull();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(rows.mBoundPositions).containsExactly(1);
        rows.resetCounters();
        assertThat(foreground.scrollByPixels(220)).isEqualTo(220);
        assertThat(background.sceneLayout().mPassive.drawnScene(1)).isNotNull();
        assertThat(rows.mBindCalls).isZero();
        mRoot.removeView(stage);
    }

    @Test
    public void parallaxView_slowDragAndReversal_capsPassivePrefetchAndPreservesReversalCache() {
        // 1) STRIP presentation with default cache size 2 and prefetchCount 1.
        final ParallaxView stripStage = new ParallaxView(mActivity);
        stripStage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.STRIP)
                        .build());
        final TrackingStagedAdapter stripBgAdapter =
                new TrackingStagedAdapter(20, VIEWPORT, 96, false);
        final VerticalListView stripBg = new VerticalListView(mActivity);
        final VerticalListView stripFg = new VerticalListView(mActivity);
        stripBg.setItemViewCacheSize(2);
        stripBg.setItemPrefetchEnabled(true);
        stripBg.setItemPrefetchCount(1);
        stripBg.setAdapter(stripBgAdapter);
        stripFg.setAdapter(new FixedRowsAdapter(40, VIEWPORT, ROW_EXTENT));
        stripStage.addView(stripBg);
        stripStage.addView(stripFg);
        mountAndLayout(stripStage, VIEWPORT, VIEWPORT);

        stripBgAdapter.resetCounters();
        for (int step = 0; step < 12; step++) {
            dragVerticalDirected(stripFg, -8);
            shadowOf(Looper.getMainLooper()).idle();
        }
        final int fwdBinds = stripBgAdapter.mBindCalls;
        for (int step = 0; step < 12; step++) {
            dragVerticalDirected(stripFg, 8);
            shadowOf(Looper.getMainLooper()).idle();
        }
        // Slow 96px forward + 96px reverse must not thrash or evict the trailing reversal scene.
        assertThat(fwdBinds).isLessThanOrEqualTo(2);
        assertThat(stripBgAdapter.mBindCalls - fwdBinds).isLessThanOrEqualTo(1);
        mRoot.removeView(stripStage);

        // 2) ONE_SCENE presentation with default cache size 2 and prefetchCount 1.
        final ParallaxView oneStage = new ParallaxView(mActivity);
        oneStage.setOptions(ONE_SCENE_START);
        final TrackingStagedAdapter oneBgAdapter =
                new TrackingStagedAdapter(20, VIEWPORT, VIEWPORT, false);
        final VerticalListView oneBg = new VerticalListView(mActivity);
        final VerticalListView oneFg = new VerticalListView(mActivity);
        oneBg.setItemViewCacheSize(2);
        oneBg.setItemPrefetchEnabled(true);
        oneBg.setItemPrefetchCount(1);
        oneBg.setAdapter(oneBgAdapter);
        oneFg.setAdapter(new FixedRowsAdapter(40, VIEWPORT, ROW_EXTENT));
        oneStage.addView(oneBg);
        oneStage.addView(oneFg);
        mountAndLayout(oneStage, VIEWPORT, VIEWPORT);

        // Move past scene 0 into scene 1 so scene 0 rests in bg mBound.
        assertThat(oneFg.scrollByPixels(ROW_EXTENT)).isEqualTo(ROW_EXTENT);
        shadowOf(Looper.getMainLooper()).idle();
        oneBgAdapter.resetCounters();

        // Small non-imminent forward drag (8px) must not eagerly bind distant scenes or evict 0.
        dragVerticalDirected(oneFg, -8);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(oneBgAdapter.mBoundPositions).isEmpty();

        // Reverse back into scene 0 -> zero binds (preserved in mBound).
        assertThat(oneFg.scrollByPixels(-ROW_EXTENT)).isEqualTo(-ROW_EXTENT);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(oneBgAdapter.mBoundPositions).isEmpty();
        mRoot.removeView(oneStage);
    }

    @Test
    public void
            parallaxView_settlingPassivePrefetch_alreadyCachedUpcomingScenesNotEvictedByFurtherScene() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final TrackingStagedAdapter bgAdapter =
                new TrackingStagedAdapter(20, VIEWPORT, VIEWPORT, false);
        final VerticalListView bg = new VerticalListView(mActivity);
        final VerticalListView fg = new VerticalListView(mActivity);
        bg.setItemViewCacheSize(2);
        bg.setItemPrefetchEnabled(true);
        bg.setItemPrefetchCount(1);
        bg.setAdapter(bgAdapter);
        fg.setAdapter(new FixedRowsAdapter(20, VIEWPORT, VIEWPORT));
        stage.addView(bg);
        stage.addView(fg);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);

        final LayoutManager<?> bgLayout = host(bg).sceneLayout();
        final AdapterViewManager bgRecycler = bgLayout.getAdapterViewManager();
        // Pre-populate mBound (capacity 2) with already-cached upcoming scenes 2 and 3.
        assertThat(bgRecycler.prefetch(bg, 2, 0, 0, Long.MAX_VALUE)).isTrue();
        assertThat(bgRecycler.prefetch(bg, 3, 0, 0, Long.MAX_VALUE)).isTrue();
        bgAdapter.resetCounters();

        // Settling passive prefetch announces [2, 3, 4] as imminent; considering scene 4 must NOT
        // evict already-cached earlier upcoming scene 2 or 3.
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {2, 3, 4}, 3, 3);
        bgLayout.mPrefetch.prefetchAdjacent(0, Long.MAX_VALUE);

        assertThat(bgRecycler.hasBoundCached(2)).isTrue();
        assertThat(bgRecycler.hasBoundCached(3)).isTrue();
        assertThat(bgRecycler.hasBoundCached(4)).isFalse();
        assertThat(bgAdapter.mBoundPositions).isEmpty();
        mRoot.removeView(stage);
    }

    @Test
    public void parallaxView_pendingPassivePreparedJob_drainsWhenDragSlowsWithoutLooping() {
        final Clock clock = new Clock();
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final TimedListView bg = new TimedListView(mActivity, clock);
        final VerticalListView fg = new VerticalListView(mActivity);
        final TimedStagedAdapter bgAdapter =
                new TimedStagedAdapter(
                        20, VIEWPORT, VIEWPORT, clock, 1_000_000L, 1_000_000L, 1_000_000L);
        bg.setItemViewCacheSize(2);
        bg.setItemPrefetchEnabled(true);
        bg.setItemPrefetchCount(1);
        bg.setAdapter(bgAdapter);
        fg.setAdapter(new FixedRowsAdapter(20, VIEWPORT, VIEWPORT));
        stage.addView(bg);
        stage.addView(fg);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);

        final LayoutManager<?> bgLayout = host(bg).sceneLayout();
        final AdapterViewManager bgRecycler = bgLayout.getAdapterViewManager();
        bgAdapter.resetCounters();

        // Start a staged PreparedRowJob for imminent scene 1 with a tight deadline so it pauses
        // mid-preparation (after create/bind, before measure completes).
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {1}, 1, 1);
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 1_500_000L);
        assertThat(bgRecycler.hasPendingPreparedJob(false)).isTrue();
        assertThat(bgRecycler.hasBoundCached(1)).isFalse();

        // Drag slows so scene 1 is no longer imminent (imminentCount = 0) with boundCapacity == 2:
        // shouldSchedulePrefetch() must stay true to drain the pending job, prefetchAdjacent() must
        // finish draining it into mBound, and subsequent shouldSchedulePrefetch() must be false.
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {1}, 1, 0);
        assertThat(bgLayout.mPrefetch.shouldSchedulePrefetch(0)).isTrue();
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 10_000_000L);
        assertThat(bgRecycler.hasPendingPreparedJob(false)).isFalse();
        assertThat(bgRecycler.hasBoundCached(1)).isTrue();
        assertThat(bgLayout.mPrefetch.shouldSchedulePrefetch(0)).isFalse();
        mRoot.removeView(stage);
    }

    @Test
    public void
            parallaxView_pendingPassiveS2Job_cancelledWhenPromotingWouldEvictEarlierUpcomingOrReversalOrCached() {
        final Clock clock = new Clock();
        clock.mNow = 100_000_000_000L;
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final TimedListView bg = new TimedListView(mActivity, clock);
        final VerticalListView fg = new VerticalListView(mActivity);
        final TimedStagedAdapter bgAdapter =
                new TimedStagedAdapter(
                        20, VIEWPORT, VIEWPORT, clock, 1_000_000L, 1_000_000L, 1_000_000L);
        bg.setItemViewCacheSize(3);
        bg.setItemPrefetchEnabled(true);
        bg.setItemPrefetchCount(1);
        bg.setAdapter(bgAdapter);
        fg.setAdapter(new FixedRowsAdapter(20, VIEWPORT, VIEWPORT));
        stage.addView(bg);
        stage.addView(fg);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);

        final LayoutManager<?> bgLayout = host(bg).sceneLayout();
        final AdapterViewManager bgRecycler = bgLayout.getAdapterViewManager();

        // Case 1: Pending STAGE_S2_DONE job for scene 4 must be cancelled rather than evicting
        // earlier already-cached upcoming scenes [2, 3] when scenes = [2, 3, 4].
        assertThat(bgRecycler.prefetch(bg, 2, 0, 0, Long.MAX_VALUE)).isTrue();
        assertThat(bgRecycler.prefetch(bg, 3, 0, 0, Long.MAX_VALUE)).isTrue();
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {4}, 1, 1);
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 2_500_000L);
        bg.setItemViewCacheSize(2);
        assertThat(bgRecycler.hasBoundCached(2)).isTrue();
        assertThat(bgRecycler.hasBoundCached(3)).isTrue();
        assertThat(bgRecycler.nextPendingMeasurePosition()).isEqualTo(4);
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {2, 3, 4}, 3, 3);
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 10_000_000L);
        assertThat(bgRecycler.hasBoundCached(2)).isTrue();
        assertThat(bgRecycler.hasBoundCached(3)).isTrue();
        assertThat(bgRecycler.hasBoundCached(4)).isFalse();
        assertThat(bgRecycler.hasPendingPreparedJob(false)).isFalse();

        // Case 2: Pending STAGE_S2_DONE job for scene 5 when mBound is full of non-prefetched
        // reversal entries and drag slows (imminentCount = 0) must cancel without evicting.
        bg.setItemViewCacheSize(3);
        bgRecycler.clearRecycledViews();
        bg.setItemPrefetchEnabled(false);
        assertThat(fg.scrollByPixels(VIEWPORT)).isPositive();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(fg.scrollByPixels(VIEWPORT)).isPositive();
        shadowOf(Looper.getMainLooper()).idle();
        bg.setItemPrefetchEnabled(true);
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {5}, 1, 1);
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 2_500_000L);
        bg.setItemViewCacheSize(2);
        assertThat(bgRecycler.hasBoundCached(0)).isTrue();
        assertThat(bgRecycler.hasBoundCached(1)).isTrue();
        assertThat(bgRecycler.wouldEvictNonPrefetchedOnPrefetch()).isTrue();
        assertThat(bgRecycler.nextPendingMeasurePosition()).isEqualTo(5);
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {5}, 1, 0);
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 10_000_000L);
        assertThat(bgRecycler.hasBoundCached(0)).isTrue();
        assertThat(bgRecycler.hasBoundCached(1)).isTrue();
        assertThat(bgRecycler.hasBoundCached(5)).isFalse();
        assertThat(bgRecycler.hasPendingPreparedJob(false)).isFalse();
        assertThat(bgLayout.mPrefetch.shouldSchedulePrefetch(0)).isFalse();

        // Case 3: Stale non-S3 job on a currently drawn position that then recycles into mBound
        // must be cancelled cleanly without looping shouldSchedulePrefetch or evicting it.
        bg.setItemViewCacheSize(3);
        bgRecycler.clearRecycledViews();
        assertThat(bgLayout.getViewForPosition(2)).isNotNull();
        bgRecycler.prefetch(bg, 2, 0, 0, clock.mNow + 1_500_000L);
        assertThat(bgRecycler.nextPendingPreparedPosition(false)).isEqualTo(2);
        dragVerticalDirected(fg, -VIEWPORT);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(bgRecycler.hasBoundCached(2)).isTrue();
        assertThat(bgRecycler.nextPendingPreparedPosition(false)).isEqualTo(2);
        bg.setItemViewCacheSize(2);
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {2}, 1, 0);
        assertThat(bgLayout.mPrefetch.shouldSchedulePrefetch(0)).isTrue();
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 10_000_000L);
        assertThat(bgRecycler.hasBoundCached(2)).isTrue();
        assertThat(bgRecycler.hasPendingPreparedJob(false)).isFalse();
        assertThat(bgLayout.mPrefetch.shouldSchedulePrefetch(0)).isFalse();
        mRoot.removeView(stage);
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

    private static AbstractAdapterView<?, ?> host(final AbstractAdapterView<?, ?> view) {
        return view;
    }

    private void mountAndLayout(final View view, final int width, final int height) {
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        ProfileViews.layoutExact(view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void flingVertical(
            final AdapterViewInitializer<?> initializer, final float velocityY) {
        final long downTime = 1_000L;
        final MotionEvent down =
                MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 100f, 250f, 0);
        final MotionEvent up =
                MotionEvent.obtain(downTime, downTime + 20L, MotionEvent.ACTION_UP, 100f, 50f, 0);
        try {
            initializer.getChildTouchListener().onFling(down, up, 0f, velocityY);
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    private static void dragVerticalDirected(
            final AbstractAdapterView<?, ?> view, final int deltaY) {
        final long downTime = 2_000L;
        final float startY = 150f;
        final float sign = deltaY >= 0 ? 1f : -1f;
        final float slopY = startY + sign * 10f;
        final MotionEvent down =
                MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 100f, startY, 0);
        final MotionEvent slopMove =
                MotionEvent.obtain(
                        downTime, downTime + 16L, MotionEvent.ACTION_MOVE, 100f, slopY, 0);
        final MotionEvent targetMove =
                MotionEvent.obtain(
                        downTime, downTime + 32L, MotionEvent.ACTION_MOVE, 100f, slopY + deltaY, 0);
        try {
            view.dispatchTouchEvent(down);
            view.dispatchTouchEvent(slopMove);
            view.dispatchTouchEvent(targetMove);
        } finally {
            down.recycle();
            slopMove.recycle();
            targetMove.recycle();
        }
    }

    private static void dragVertical(final AbstractAdapterView<?, ?> view, final int deltaY) {
        final long downTime = 2_000L;
        final float startY = 180f;
        final MotionEvent down =
                MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 100f, startY, 0);
        // First move exceeds touch slop; second move applies the target displacement.
        final MotionEvent slopMove =
                MotionEvent.obtain(
                        downTime, downTime + 16L, MotionEvent.ACTION_MOVE, 100f, startY - 24f, 0);
        final MotionEvent targetMove =
                MotionEvent.obtain(
                        downTime,
                        downTime + 32L,
                        MotionEvent.ACTION_MOVE,
                        100f,
                        startY - 24f + deltaY,
                        0);
        try {
            view.dispatchTouchEvent(down);
            view.dispatchTouchEvent(slopMove);
            view.dispatchTouchEvent(targetMove);
        } finally {
            down.recycle();
            slopMove.recycle();
            targetMove.recycle();
        }
    }

    private static final class ObserverChain {
        final VerticalListView mList;
        final int mLength;
        final List<ChainedRangeListener> mListeners = new ArrayList<>();
        int mDepth;
        int mMaxDepth;

        ObserverChain(final VerticalListView list, final int length) {
            mList = list;
            mLength = length;
        }

        void subscribeNext() {
            if (mListeners.size() == mLength) return;
            final ChainedRangeListener listener = new ChainedRangeListener(this);
            mListeners.add(listener);
            listener.mSubscription = mList.observeWorkingRange(listener);
        }
    }

    private static final class ChainedRangeListener extends RecordingRangeListener {
        private final ObserverChain mChain;
        WorkingRangeSubscription mSubscription;

        ChainedRangeListener(final ObserverChain chain) {
            mChain = chain;
        }

        @Override
        public void onWorkingRangeChanged(final View view, final WorkingRangeSnapshot snapshot) {
            super.onWorkingRangeChanged(view, snapshot);
            if (mSnapshots.size() != 1) return;
            mChain.mDepth++;
            mChain.mMaxDepth = Math.max(mChain.mMaxDepth, mChain.mDepth);
            mChain.subscribeNext();
            mChain.mDepth--;
        }
    }

    private static class RecordingRangeListener implements OnWorkingRangeListener {
        final List<WorkingRangeSnapshot> mSnapshots = new ArrayList<>();
        final List<String> mEntered = new ArrayList<>();
        final List<String> mExited = new ArrayList<>();
        WorkingRangeSnapshot mLastSnapshot;

        @Override
        public void onWorkingRangeChanged(final View view, final WorkingRangeSnapshot snapshot) {
            mSnapshots.add(snapshot);
            mLastSnapshot = snapshot;
        }

        @Override
        public void onItemEnteredRange(final int position, final WorkingRangeTier tier) {
            mEntered.add(tier.name() + ":" + position);
        }

        @Override
        public void onItemExitedRange(final int position, final WorkingRangeTier tier) {
            mExited.add(tier.name() + ":" + position);
        }
    }

    private static final class FakeThermalSource implements ThermalGovernor.ThermalSignalSource {
        int mStatus = ThermalGovernor.STATUS_NONE;

        @Override
        public float getThermalHeadroom(final int forecastSeconds) {
            return Float.NaN;
        }

        @Override
        public int getCurrentThermalStatus() {
            return mStatus;
        }

        @Override
        public Map<Integer, Float> getThermalHeadroomThresholds() {
            return null;
        }
    }

    private static final class Clock {
        long mNow = 50_000_000L;
    }

    private static final class VerticalListView extends ListView<Adapter> {
        AdapterViewInitializer<View> mInitializer;

        VerticalListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            mInitializer =
                    createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
            return mInitializer;
        }

        void advanceSettlingFrame(final long deltaNanos) {
            final long base = mInitializer.getChildTouchListener().nowNanos();
            final long frameTime = base + deltaNanos;
            final long deadline = frameTime + 16_666_667L;
            host(this).mVsyncScheduler.dispatchFrameForTest(frameTime, frameTime, deadline);
        }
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

    private static final class CircularVerticalListView extends ListView<Adapter> {
        AdapterViewInitializer<View> mInitializer;

        CircularVerticalListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            true,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            mInitializer =
                    createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
            return mInitializer;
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

    private static final class TimedListView extends ListView<Adapter> {
        TimedRecycler mRecycler;

        TimedListView(final Context context, final Clock clock) {
            super(context);
            mRecycler.mClock = clock;
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            mRecycler = new TimedRecycler();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, mRecycler, layoutAttributes);
            return createAdapterViewInitializer(context, false, mRecycler, layout, true, null, 0);
        }
    }

    private static final class TimedRecycler extends AdapterViewManager {
        Clock mClock;

        @Override
        long nanoTime() {
            return mClock == null ? 0L : mClock.mNow;
        }
    }

    private static final class FixedRowsAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        FixedRowsAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View view = convert != null ? convert : new View(parent.getContext());
            if (view.getLayoutParams() == null) {
                view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            }
            return view;
        }
    }

    private static final class AspectRatioRowsAdapter extends BaseAdapter
            implements ItemAspectRatios, MasonryItemAspectRatios {
        private final int mCount;
        private final float mRatio;

        AspectRatioRowsAdapter(final int count, final float ratio) {
            mCount = count;
            mRatio = ratio;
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
            return mRatio;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            return convert != null ? convert : new View(parent.getContext());
        }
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

    private static final class TrackingStagedAdapter extends BaseAdapter implements StagedAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;
        private final boolean mAsyncPrepare;
        final List<Integer> mBoundPositions = new ArrayList<>();
        final List<Integer> mPreparedPositions = Collections.synchronizedList(new ArrayList<>());
        int mCreateCalls;
        int mBindCalls;

        TrackingStagedAdapter(
                final int count, final int width, final int height, final boolean asyncPrepare) {
            mCount = count;
            mWidth = width;
            mHeight = height;
            mAsyncPrepare = asyncPrepare;
        }

        void resetCounters() {
            mCreateCalls = 0;
            mBindCalls = 0;
            mBoundPositions.clear();
            mPreparedPositions.clear();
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public boolean supportsAsyncPreparation() {
            return mAsyncPrepare;
        }

        @Override
        public Object prepareItem(final int position) {
            mPreparedPositions.add(position);
            return "prepared-" + position;
        }

        @Override
        public View createView(final Context context, final ViewGroup parent, final int viewType) {
            mCreateCalls++;
            final View view = new View(context);
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }

        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            mBindCalls++;
            mBoundPositions.add(position);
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

    private static final class TimedStagedAdapter extends BaseAdapter implements StagedAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;
        private final Clock mClock;
        private final long mCreateCostNanos;
        private final long mBindCostNanos;
        private final long mMeasureCostNanos;
        int mCreateCalls;
        int mBindCalls;
        int mMeasureCalls;

        TimedStagedAdapter(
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

        void resetCounters() {
            mCreateCalls = 0;
            mBindCalls = 0;
            mMeasureCalls = 0;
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
            mCreateCalls++;
            mClock.mNow += mCreateCostNanos;
            final View view =
                    new View(context) {
                        @Override
                        protected void onMeasure(
                                final int widthMeasureSpec, final int heightMeasureSpec) {
                            mMeasureCalls++;
                            mClock.mNow += mMeasureCostNanos;
                            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                        }
                    };
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }

        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            mBindCalls++;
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
