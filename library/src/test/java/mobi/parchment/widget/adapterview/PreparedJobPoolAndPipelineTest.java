// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PreparedJobPoolAndPipelineTest {

    private static final int SPEC_100 =
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);

    private Context mContext;
    private FrameLayout mParent;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mParent = new FrameLayout(mContext);
    }

    private static final class ClockManager extends AdapterViewManager {
        long mNowNanos = 1_000_000L;
        long mStepNanos;

        @Override
        long nanoTime() {
            final long current = mNowNanos;
            mNowNanos += mStepNanos;
            return current;
        }
    }

    private static final class QueueExecutor implements Executor {
        final List<Runnable> mTasks = new ArrayList<>();
        boolean mReject;

        @Override
        public void execute(final Runnable command) {
            if (mReject) throw new RejectedExecutionException("full");
            mTasks.add(command);
        }

        void runAllOnWorkerThread() throws InterruptedException {
            final List<Runnable> batch = new ArrayList<>(mTasks);
            mTasks.clear();
            final CountDownLatch latch = new CountDownLatch(1);
            final Thread worker =
                    new Thread(() -> {
                        try {
                            for (final Runnable task : batch) task.run();
                        } finally {
                            latch.countDown();
                        }
                    });
            worker.start();
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        }

        void runAllOnMainThread() {
            final List<Runnable> batch = new ArrayList<>(mTasks);
            mTasks.clear();
            for (final Runnable task : batch) task.run();
        }
    }

    private static final class StagedAsyncAdapter extends BaseAdapter implements StagedAdapter {
        int mCount = 24;
        boolean mThrowPrepare;
        boolean mTransientOnCreate;
        boolean mZeroSizeView;
        final AtomicInteger mPrepareCount = new AtomicInteger();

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
        public boolean supportsAsyncPreparation() {
            return true;
        }

        @Override
        public Object prepareItem(final int position) {
            mPrepareCount.incrementAndGet();
            if (mThrowPrepare) throw new IllegalStateException("prepare fail");
            return "prep-" + position;
        }

        @Override
        @NonNull
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            final TextView tv = new TextView(context);
            final int dim = mZeroSizeView ? 0 : 100;
            tv.setLayoutParams(new ViewGroup.LayoutParams(dim, dim));
            if (mTransientOnCreate) tv.setHasTransientState(true);
            return tv;
        }

        @Override
        public void bindView(
                final int position, @NonNull final View view, @NonNull final ViewGroup parent) {
            bindView(position, view, parent, null);
        }

        @Override
        public void bindView(
                final int position,
                @NonNull final View view,
                @NonNull final ViewGroup parent,
                final Object prepared) {
            ((TextView) view).setText(position + ":" + prepared);
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View v =
                    convertView != null ? convertView : createView(parent.getContext(), parent, 0);
            bindView(position, v, parent, null);
            return v;
        }
    }

    @Test
    public void warmupDisplayListCoversAllApi29GuardAndErrorBranches() {
        assertTrue(PreparedRowJob.supportsDisplayListWarmup());

        // Invalid dimensions return false.
        final View detached = new View(mContext);
        assertFalse(PreparedRowJob.warmupDisplayList(detached, 0, 50));
        assertFalse(PreparedRowJob.warmupDisplayList(detached, 50, 0));

        // Detached healthy view runs through RenderNode recording.
        PreparedRowJob.warmupDisplayList(detached, 80, 40);

        // View with transient state is skipped.
        final View transientView = new View(mContext);
        transientView.setHasTransientState(true);
        assertFalse(PreparedRowJob.warmupDisplayList(transientView, 80, 40));

        // View with parent is skipped.
        final View child = new View(mContext);
        mParent.addView(child);
        assertFalse(PreparedRowJob.warmupDisplayList(child, 80, 40));
        mParent.removeAllViews();

        // View that sets transient state during layout trips post-layout guard.
        final View becomesTransient =
                new View(mContext) {
                    @Override
                    protected void onLayout(
                            final boolean changed,
                            final int l,
                            final int t,
                            final int r,
                            final int b) {
                        setHasTransientState(true);
                    }
                };
        assertFalse(PreparedRowJob.warmupDisplayList(becomesTransient, 80, 40));

        // View that throws inside draw() is safely caught.
        final View throwingDraw =
                new View(mContext) {
                    @Override
                    public void draw(final Canvas canvas) {
                        super.draw(canvas);
                        throw new RuntimeException("draw boom");
                    }
                };
        assertFalse(PreparedRowJob.warmupDisplayList(throwingDraw, 80, 40));

        // View that throws inside layout() is safely caught.
        final View throwingLayout =
                new View(mContext) {
                    @Override
                    protected void onLayout(
                            final boolean changed,
                            final int l,
                            final int t,
                            final int r,
                            final int b) {
                        throw new RuntimeException("layout boom");
                    }
                };
        assertFalse(PreparedRowJob.warmupDisplayList(throwingLayout, 80, 40));
    }

    @Test
    public void pipelineAdvancesAcrossAllFiveStagesEstimatesCostsAndHandlesPickup()
            throws Exception {
        final ClockManager manager = new ClockManager();
        final StagedAsyncAdapter adapter = new StagedAsyncAdapter();
        final QueueExecutor exec = new QueueExecutor();
        manager.setAdapter(adapter);
        manager.setItemViewCacheSize(4);
        manager.setPrefetchCount(2);
        manager.setStagedPrepareExecutorForTest(exec);

        // Baseline estimate before any jobs (includes S0 worker cost vs UI-only cost).
        final long fullEst0 = manager.estimateRemainingPrepNanos(0);
        final long uiEst0 = manager.estimateUiPrepNanos(0);
        assertTrue(fullEst0 >= uiEst0 && uiEst0 > 0L);

        // Step 1: S0 dispatch via prepareWorkerOnly -> STAGE_S0_PENDING.
        assertTrue(manager.prepareWorkerOnly(0, SPEC_100, SPEC_100));
        assertTrue(manager.prepareWorkerOnly(0, SPEC_100, SPEC_100)); // already tracked
        assertFalse(manager.hasIncompleteUiJob(0, true));
        assertTrue(manager.estimateRemainingPrepNanos(0) >= manager.estimateUiPrepNanos(0));

        // Run S0 worker on background thread, then prefetchStep with tight deadline to stop after
        // S1 or S2.
        exec.runAllOnWorkerThread();
        assertEquals(manager.estimateUiPrepNanos(0), manager.estimateRemainingPrepNanos(0));

        // Harvest S0 -> S1 -> S2 -> S3 -> S4 with generous deadline.
        final long generous = manager.mNowNanos + 500_000_000L;
        assertTrue(manager.prefetchStep(mParent, 0, SPEC_100, SPEC_100, generous, true));
        assertTrue(manager.hasBoundCached(0));
        assertEquals(0L, manager.estimateRemainingPrepNanos(0));

        // Now test S0_PENDING pickup directly via getView when task succeeded vs still running.
        assertTrue(manager.prepareWorkerOnly(1, SPEC_100, SPEC_100));
        exec.runAllOnWorkerThread();
        final View v1 = manager.getView(mParent, 1, SPEC_100, SPEC_100);
        assertEquals("1:prep-1", ((TextView) v1).getText().toString());

        assertTrue(manager.prepareWorkerOnly(2, SPEC_100, SPEC_100));
        // Still pending -> getView cancels pending task and binds with null payload.
        final View v2 = manager.getView(mParent, 2, SPEC_100, SPEC_100);
        assertEquals("2:null", ((TextView) v2).getText().toString());
        exec.runAllOnWorkerThread(); // cancelled task exits cleanly

        // Test RejectedExecutionException fallback in prepareWorkerOnly and prefetchStep.
        exec.mReject = true;
        assertFalse(manager.prepareWorkerOnly(3, SPEC_100, SPEC_100));
        assertTrue(manager.prefetchStep(mParent, 3, SPEC_100, SPEC_100, generous, false));
        exec.mReject = false;

        // Test AsyncPrepareTask failure on worker thread & running on main thread (rejected by
        // thread check).
        adapter.mThrowPrepare = true;
        assertTrue(manager.prepareWorkerOnly(4, SPEC_100, SPEC_100));
        exec.runAllOnWorkerThread();
        assertTrue(manager.prefetchStep(mParent, 4, SPEC_100, SPEC_100, generous, false));
        adapter.mThrowPrepare = false;

        assertTrue(manager.prepareWorkerOnly(5, SPEC_100, SPEC_100));
        exec.runAllOnMainThread();
        assertTrue(manager.prefetchStep(mParent, 5, SPEC_100, SPEC_100, generous, false));
    }

    @Test
    public void jobPoolSlotPriorityCancellationEvictionAndTightDeadlinesExercised()
            throws Exception {
        final ClockManager manager = new ClockManager();
        final StagedAsyncAdapter adapter = new StagedAsyncAdapter();
        final QueueExecutor exec = new QueueExecutor();
        manager.setAdapter(adapter);
        manager.setItemViewCacheSize(2);
        manager.setPrefetchCount(2);
        manager.setPreparationCapacity(4);
        manager.setStagedPrepareExecutorForTest(exec);

        // Seed pool timing samples so deadlines can cleanly split S1, S2, S3, and S4.
        final ScrapPoolRegistry.Pool pool = manager.scrapPoolsForTest().get(0);
        pool.recordCreate(1_000_000L);
        pool.recordBind(1_000_000L);
        pool.recordMeasure(1_000_000L);
        pool.recordWarmup(5_000_000L);
        manager.mStepNanos = 900_000L;

        // Dispatch pos 10 -> S0_PENDING, complete S0, then step with budget enough for S1 (create)
        // only.
        assertTrue(manager.prepareWorkerOnly(10, SPEC_100, SPEC_100));
        exec.runAllOnWorkerThread();
        final long s1OnlyDeadline = manager.mNowNanos + 1_500_000L;
        assertTrue(manager.prefetchStep(mParent, 10, SPEC_100, SPEC_100, s1OnlyDeadline, true));
        assertTrue(manager.hasIncompleteUiJob(10, true));
        assertEquals(10, manager.nextPendingPreparedPosition(true));
        assertTrue(manager.estimateUiPrepNanos(10) > 0L);

        // Advance pos 10 from S1_DONE -> S2_DONE with budget enough for bind only (stops before
        // measure).
        final long s2OnlyDeadline = manager.mNowNanos + 1_500_000L;
        assertTrue(manager.prefetchStep(mParent, 10, SPEC_100, SPEC_100, s2OnlyDeadline, true));
        assertEquals(10, manager.nextPendingMeasurePosition());
        assertEquals(10, manager.nextPendingPreparedPosition(true));
        assertTrue(manager.hasIncompleteUiJob(10, true));
        assertTrue(manager.estimateRemainingPrepNanos(10) > 0L);

        // Pickup S2_DONE directly via getView!
        final View picked10 = manager.getView(mParent, 10, SPEC_100, SPEC_100);
        assertEquals("10:prep-10", ((TextView) picked10).getText().toString());
        assertEquals(LayoutManager.INVALID_POSITION, manager.nextPendingMeasurePosition());

        // Test S1_DONE pickup directly via getView!
        assertTrue(manager.prepareWorkerOnly(11, SPEC_100, SPEC_100));
        exec.runAllOnWorkerThread();
        assertTrue(
                manager.prefetchStep(
                        mParent, 11, SPEC_100, SPEC_100, manager.mNowNanos + 1_500_000L, true));
        final View picked11 = manager.getView(mParent, 11, SPEC_100, SPEC_100);
        assertEquals("11:prep-11", ((TextView) picked11).getText().toString());

        // Test S3_DONE slot left behind when deadline covers measure (1ms) but NOT warmup (5ms)!
        assertTrue(manager.prepareWorkerOnly(12, SPEC_100, SPEC_100));
        exec.runAllOnWorkerThread();
        assertTrue(
                manager.prefetchStep(
                        mParent, 12, SPEC_100, SPEC_100, manager.mNowNanos + 1_500_000L, true));
        assertTrue(
                manager.prefetchStep(
                        mParent, 12, SPEC_100, SPEC_100, manager.mNowNanos + 1_500_000L, true));
        // Now at S2_DONE -> give 2ms budget (> 1ms measure, <= 5ms warmup) so S3_DONE is parked!
        assertTrue(
                manager.prefetchStep(
                        mParent, 12, SPEC_100, SPEC_100, manager.mNowNanos + 2_500_000L, true));
        assertTrue(manager.hasBoundCached(12));
        // Calling cancelNonWarmupPreparedJob on S3_DONE returns false; position=-1 drains pending
        // warmup!
        assertFalse(manager.cancelNonWarmupPreparedJob(12));
        assertTrue(manager.hasPendingPreparedJob(true));
        assertEquals(12, manager.nextPendingPreparedPosition(true));
        assertTrue(manager.hasIncompleteUiJob(12, true));
        manager.mStepNanos = 0L;
        manager.prefetchStep(mParent, -1, 0, 0, manager.mNowNanos + 50_000_000L, true);

        // Fill all 4 job slots, then shrink preparationCapacity to 2 and test
        // cancelPreparedJobsOutside.
        for (int pos = 14; pos <= 17; pos++) {
            assertTrue(manager.prepareWorkerOnly(pos, SPEC_100, SPEC_100));
        }
        // Acquiring a 5th slot evicts oldest S0!
        assertTrue(manager.prepareWorkerOnly(18, SPEC_100, SPEC_100));
        manager.cancelPreparedJobsOutside(16, 17, 18, 18);
        assertFalse(manager.cancelPreparedJob(14));
        assertTrue(manager.cancelPreparedJob(16));
        manager.setPreparationCapacity(1); // clamps to 2
        manager.setPreparationCapacity(99); // clamps to 16
        manager.clearDisplayListWarmupJobs();

        // Prefetch eviction when bound cache is full (capacity 2) and scrap pool is empty.
        final View b0 = manager.getView(mParent, 0, SPEC_100, SPEC_100);
        final View b1 = manager.getView(mParent, 1, SPEC_100, SPEC_100);
        manager.recycleDetached(b0);
        manager.recycleDetached(b1);
        manager.scrapPoolsForTest().get(0).mViews.clear();
        assertTrue(
                manager.prefetchStep(
                        mParent, 19, SPEC_100, SPEC_100, manager.mNowNanos + 50_000_000L, false));
        exec.runAllOnWorkerThread();
        assertTrue(
                manager.prefetchStep(
                        mParent, 19, SPEC_100, SPEC_100, manager.mNowNanos + 50_000_000L, false));
        assertTrue(manager.hasBoundCached(19));

        // Zero-sized view exercises width <= 0 warmup early-exit.
        adapter.mZeroSizeView = true;
        final View zero =
                manager.getView(
                        mParent,
                        20,
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.EXACTLY));
        assertNotNull(zero);
        manager.recycleDetached(zero);
        manager.prefetchStep(
                mParent, 20, SPEC_100, SPEC_100, manager.mNowNanos + 50_000_000L, true);
        adapter.mZeroSizeView = false;

        // Transient view on S1 create is released instead of retained (clear bound & scrap first so
        // S1 create runs).
        manager.clearRecycledViews();
        adapter.mTransientOnCreate = true;
        assertTrue(manager.prepareWorkerOnly(21, SPEC_100, SPEC_100));
        exec.runAllOnWorkerThread();
        assertFalse(
                manager.prefetchStep(
                        mParent, 21, SPEC_100, SPEC_100, manager.mNowNanos + 50_000_000L, true));
        adapter.mTransientOnCreate = false;

        // cancelAllPreparedJobs cleans remaining tasks.
        manager.cancelAllPreparedJobs();
        assertFalse(manager.hasPendingPreparedJob(true));
        assertEquals(LayoutManager.INVALID_POSITION, manager.nextPendingPreparedPosition(true));
    }

    @Test
    public void sectionAdapterAsyncPreparationAndStalePickupPathsCovered() throws Exception {
        final ClockManager manager = new ClockManager();
        final QueueExecutor exec = new QueueExecutor();
        final StagedAsyncAdapter child = new StagedAsyncAdapter();
        child.mCount = 4;
        final SectionAdapter sectionAdapter = new SectionAdapter(4, false);
        sectionAdapter.insertSection(0, child);
        manager.setAdapter(sectionAdapter);
        manager.setPrefetchCount(2);
        manager.setItemViewCacheSize(2);
        manager.setStagedPrepareExecutorForTest(exec);

        assertTrue(manager.prepareWorkerOnly(0, SPEC_100, SPEC_100));
        exec.runAllOnWorkerThread();
        final View bound0 = manager.getView(mParent, 0, SPEC_100, SPEC_100);
        assertEquals("0:prep-0", ((TextView) bound0).getText().toString());

        // Stale SectionAdapter mutation invalidates pending AsyncPreparation.
        assertTrue(manager.prepareWorkerOnly(1, SPEC_100, SPEC_100));
        child.notifyDataSetChanged();
        exec.runAllOnWorkerThread();
        final View bound1 = manager.getView(mParent, 1, SPEC_100, SPEC_100);
        assertNotNull(bound1);
        assertNull(manager.peekBoundView(1));
    }
}
