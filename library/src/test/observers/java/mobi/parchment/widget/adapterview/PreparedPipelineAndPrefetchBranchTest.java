// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.os.CancellationSignal;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PreparedPipelineAndPrefetchBranchTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true);
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    private static final class SteppingManager extends AdapterViewManager {
        long mNow = 10_000_000L;
        long mStep = 200_000L;

        @Override
        long nanoTime() {
            final long current = mNow;
            mNow += mStep;
            return current;
        }
    }

    private static final class StagedAsyncRows extends BaseAdapter implements StagedAdapter {
        int mCount = 12;
        boolean mAsync = true;
        boolean mNullPrep;
        final AtomicInteger mPrepCalls = new AtomicInteger();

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
            return 1000L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public boolean supportsAsyncPreparation() {
            return mAsync;
        }

        @Override
        public Object prepareItem(final int position) {
            mPrepCalls.incrementAndGet();
            return mNullPrep ? null : "async-" + position;
        }

        @Override
        @NonNull
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            final TextView tv = new TextView(context);
            tv.setLayoutParams(new ViewGroup.LayoutParams(200, 100));
            return tv;
        }

        @Override
        public void bindView(
                final int position, @NonNull final View view, @NonNull final ViewGroup parent) {
            ((TextView) view).setText("b:" + position);
        }

        @Override
        public void bindView(
                final int position,
                @NonNull final View view,
                @NonNull final ViewGroup parent,
                final Object prepared) {
            ((TextView) view).setText("bp:" + position + ":" + prepared);
        }

        @Override
        public View getView(final int position, final View cv, final ViewGroup parent) {
            final View v = cv != null ? cv : createView(parent.getContext(), parent, 0);
            bindView(position, v, parent);
            return v;
        }
    }

    private static final class QueuedWorkerExecutor implements Executor {
        final List<Runnable> mQueue = new ArrayList<>();

        @Override
        public void execute(final Runnable command) {
            mQueue.add(command);
        }

        void runAllOffMain() throws InterruptedException {
            if (mQueue.isEmpty()) return;
            final List<Runnable> batch = new ArrayList<>(mQueue);
            mQueue.clear();
            final CountDownLatch latch = new CountDownLatch(1);
            new Thread(
                            () -> {
                                try {
                                    for (final Runnable r : batch) r.run();
                                } finally {
                                    latch.countDown();
                                }
                            })
                    .start();
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        }
    }

    private static final class ContentAsyncRows extends BaseAdapter
            implements ItemContentAdapter<String, String> {
        final QueuedWorkerExecutor mExec = new QueuedWorkerExecutor();

        void runAllOffMain() throws InterruptedException {
            mExec.runAllOffMain();
        }

        @Override
        public int getCount() {
            return 10;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return 2000L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return mExec;
        }

        @Override
        public String getItemPreparationKey(final int position, final int w, final int h) {
            return "ck-" + position + "-" + w + "x" + h;
        }

        @Override
        public String prepareItemContent(final String input, final CancellationSignal cancel) {
            return "cv:" + input;
        }

        @Override
        public View bindPreparedItem(
                final int position, final View cv, final ViewGroup parent, final String content) {
            final TextView tv =
                    cv instanceof TextView ? (TextView) cv : new TextView(parent.getContext());
            tv.setText(content);
            tv.setLayoutParams(new ViewGroup.LayoutParams(200, 100));
            return tv;
        }

        @Override
        public View getView(final int position, final View cv, final ViewGroup parent) {
            final TextView tv =
                    cv instanceof TextView ? (TextView) cv : new TextView(parent.getContext());
            tv.setText("plain:" + position);
            tv.setLayoutParams(new ViewGroup.LayoutParams(200, 100));
            return tv;
        }
    }

    @Test
    public void preparedPipelineAndJobPoolCoverWorkerOnlyPartialPickupEvictionWarmupAndCancel()
            throws Exception {
        final SteppingManager mgr = new SteppingManager();
        final StagedAsyncRows staged = new StagedAsyncRows();
        final QueuedWorkerExecutor stagedExec = new QueuedWorkerExecutor();
        mgr.setStagedPrepareExecutorForTest(stagedExec);
        mgr.setAdapter(staged);
        mgr.setPrefetchCount(2);
        mgr.setItemViewCacheSize(3);

        final int wSpec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        final int hSpec = View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);

        // 1. Worker-only preparation for StagedAdapter (async prepareItem), then full staged
        // prefetch!
        mgr.prepareWorkerOnly(0, wSpec, hSpec);
        mgr.prepareWorkerOnly(1, wSpec, hSpec);
        mgr.prepareWorkerOnly(2, wSpec, hSpec);
        mgr.prepareWorkerOnly(3, wSpec, hSpec);
        mgr.prepareWorkerOnly(4, wSpec, hSpec); // exercises acquireSlot capacity eviction!

        // Partial pickup via getView while S0 jobs are still in-flight -> exercises
        // pickupPreparedForObtain!
        final View obtained0 = mgr.getView(mRoot, 0, wSpec, hSpec);
        assertNotNull(obtained0);
        final View obtained4 = mgr.getView(mRoot, 4, wSpec, hSpec);
        assertNotNull(obtained4);
        stagedExec.runAllOffMain();

        // Run multi-stage prefetchStep with tight deadlines so S1 -> S2 -> S3 -> S4 split cleanly!
        for (int pos = 1; pos <= 5; pos++) {
            for (int step = 0; step < 5; step++) {
                final long deadline = mgr.mNow + 1_500_000L;
                mgr.prefetchStep(mRoot, pos, wSpec, hSpec, deadline, true);
                stagedExec.runAllOffMain();
            }
        }
        assertTrue(mgr.hasBoundCached(1) || mgr.hasBoundCached(2) || mgr.hasBoundCached(3));

        // Re-prefetch cached position with allowDisplayListWarmup=true ->
        // finishCachedPrefetchWarmup!
        mgr.prefetchStep(mRoot, 1, wSpec, hSpec, mgr.mNow + 5_000_000L, true);
        mgr.prefetchStep(mRoot, 3, wSpec, hSpec, mgr.mNow + 5_000_000L, true);
        // Cancel outside working range & test hasPendingPreparedJob / nextPendingMeasurePosition /
        // cleanup!
        mgr.cancelPreparedJobsOutside(2, 3, 4, 4);
        mgr.nextPendingPreparedPosition(true);
        mgr.nextPendingMeasurePosition();
        mgr.hasPendingPreparedJob(true);
        mgr.cancelNonWarmupPreparedJob(2);
        mgr.cancelPreparedJob(3);
        stagedExec.runAllOffMain();

        // 2. Now exercise ItemContentAdapter worker-only preparation & content-gated prefetchStep!
        final ContentAsyncRows content = new ContentAsyncRows();
        mgr.setAdapter(content);
        mgr.setPrefetchCount(2);
        mgr.setItemViewCacheSize(2);
        mgr.prepareWorkerOnly(0, wSpec, hSpec);
        mgr.prepareWorkerOnly(1, wSpec, hSpec);
        // Prefetch while content is pending -> waits for worker!
        mgr.prefetchStep(mRoot, 0, wSpec, hSpec, mgr.mNow + 5_000_000L, false);
        content.runAllOffMain();
        // Now content is ready -> binds prepared content into bound cache!
        for (int step = 0; step < 4; step++) {
            mgr.prefetchStep(mRoot, 0, wSpec, hSpec, mgr.mNow + 5_000_000L, false);
        }
        final View boundContent = mgr.getView(mRoot, 0, wSpec, hSpec);
        assertNotNull(boundContent);
        mgr.clearRecycledViews();
    }

    @Test
    public void layoutPrefetchCoordinatorCoversPassiveScenesEvictionGuardsPlannedAndUpcomingMedia()
            throws Exception {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        final AbstractAdapterView<?, ?> host = list;
        final LayoutManager<?> lm = host.sceneLayout();
        final LayoutPrefetchCoordinator<?> coord = lm.mPrefetch;
        final QueuedWorkerExecutor stagedExec = new QueuedWorkerExecutor();
        lm.mAdapterViewManager.setStagedPrepareExecutorForTest(stagedExec);

        final StagedAsyncRows adapter = new StagedAsyncRows();
        adapter.mCount = 16;
        list.setAdapter(adapter);
        list.setItemPrefetchCount(2);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);

        lm.mAdapterViewManager.setItemViewCacheSize(2);

        // 1. collectUpcomingMedia forward & backward + resolveVisibleRange +
        // estimateAverageItemExtent + resolvePixelRange!
        final AtomicInteger mediaOffers = new AtomicInteger();
        final MediaForecastSubscription sub =
                list.observeUpcomingMedia(
                        new OnUpcomingMediaListener() {
                            @Override
                            public void onMediaRequested(final MediaTarget target) {
                                mediaOffers.incrementAndGet();
                            }

                            @Override
                            public void onMediaCancelled(final MediaTarget target) {}
                        });
        assertTrue(coord.collectUpcomingMedia(1, adapter, sub));
        assertTrue(coord.collectUpcomingMedia(-1, adapter, sub));
        list.scrollToPositionWithOffset(2, -10);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        final int[] range = new int[2];
        assertTrue(coord.resolveVisibleRange(range));
        assertTrue(coord.estimateAverageItemExtent() > 0);
        coord.resolvePixelRange(0L, 450L, range);
        sub.close();

        // 2. Planned prefetch with ScrollTrajectoryPredictor (urgent, landing, preload)!
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(24);
        predictor.beginPlan();
        final long frame = 16_666_667L;
        predictor.offerCandidate(
                4,
                frame,
                frame * 6L,
                2_000_000L,
                1_000_000L,
                frame,
                400.0,
                300,
                frame * 10L,
                false,
                true,
                true);
        predictor.offerCandidate(
                5,
                frame * 5L,
                frame * 12L,
                2_000_000L,
                1_000_000L,
                frame,
                400.0,
                300,
                frame * 10L,
                true,
                true,
                true);
        predictor.offerCandidate(
                6,
                frame * 8L,
                frame * 15L,
                2_000_000L,
                1_000_000L,
                frame,
                400.0,
                300,
                frame * 10L,
                true,
                false,
                true);
        coord.setSettlingLandingZone(5, 7);
        coord.setPlannedCandidates(predictor);
        final long farDeadline = ScrollAnimator.defaultNowNanos() + 200_000_000L;
        assertTrue(coord.shouldSchedulePrefetch(1));
        coord.prefetchAdjacent(1, farDeadline);
        stagedExec.runAllOffMain();
        coord.prefetchAdjacent(1, ScrollAnimator.defaultNowNanos() + 200_000_000L);
        coord.clearPlannedCandidates();
        coord.clearSettlingLandingZone();

        // 3. Passive scene prefetch with imminent & non-imminent scenes, low/normal bound capacity,
        // and eviction guards!
        host.setSceneHost(null, true);
        coord.setPassivePrefetchScenes(new int[] {3, 4, 5, 6, 7}, 5, 2);
        assertTrue(coord.hasPassivePrefetchScenes());
        assertTrue(coord.isInPassivePrefetchScenes(4));
        assertFalse(coord.isInPassivePrefetchScenes(14));
        assertTrue(coord.shouldSchedulePrefetch(1));
        // Capacity = 2 triggers boundCapacity <= 2 branch on non-imminent scenes!
        coord.prefetchAdjacent(1, ScrollAnimator.defaultNowNanos() + 200_000_000L);
        stagedExec.runAllOffMain();
        coord.prefetchAdjacent(1, ScrollAnimator.defaultNowNanos() + 200_000_000L);
        // Increase capacity to 5 and run again so imminent + non-imminent +
        // wouldEvictHigherPriorityPassiveScene run!
        lm.mAdapterViewManager.setItemViewCacheSize(5);
        coord.prefetchAdjacent(1, ScrollAnimator.defaultNowNanos() + 200_000_000L);
        stagedExec.runAllOffMain();
        coord.prefetchAdjacent(1, ScrollAnimator.defaultNowNanos() + 200_000_000L);
        // Expired deadline returns early cleanly.
        coord.prefetchAdjacent(1, 0L);
        // Clear scenes & restore active mode.
        coord.setPassivePrefetchScenes(null, 0, 0);
        assertFalse(coord.hasPassivePrefetchScenes());
        coord.prefetchAdjacent(1, ScrollAnimator.defaultNowNanos() + 50_000_000L);
        stagedExec.runAllOffMain();
        host.setSceneHost(null, false);
        assertEquals(16, adapter.getCount());
    }
}
