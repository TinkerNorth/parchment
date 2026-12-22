// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Canvas;
import android.os.CancellationSignal;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.HeaderViewListAdapter;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
public final class StagedAdapterAndPreparedRowJobTest {
    private static final int SPEC_W =
            View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY);
    private static final int SPEC_H =
            View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY);
    private static final long CREATE_NS = 500_000L;
    private static final long BIND_NS = 300_000L;
    private static final long MEASURE_NS = 200_000L;
    private static final long ATTACH_DELAY_NS = 5_000_000L;

    private final Context mContext = ApplicationProvider.getApplicationContext();
    private final FrameLayout mParent = new FrameLayout(mContext);

    @Test
    @Config(sdk = 35)
    public void stagedDemandChargesTheSameWorkWhenMeasuredAfterAttachment() {
        compareDemandCosts(true);
    }

    @Test
    @Config(sdk = 35)
    public void legacyDemandIncludesTheDeferredMeasureInItsCombinedCost() {
        compareDemandCosts(false);
    }

    private static void compareDemandCosts(final boolean staged) {
        final FrameLayout parent = rtlParent();
        final ClockRecycler eager = timedRecycler(new StagedRows(3, false), staged);
        final TrackedRow first = (TrackedRow) eager.getView(parent, 0, SPEC_W, SPEC_H);
        assertThat(first.mMeasures).isEqualTo(1);
        final long cost = eager.estimateUiPrepNanos(1);
        assertThat(cost).isEqualTo(CREATE_NS + BIND_NS + MEASURE_NS);

        final ClockRecycler deferred = timedRecycler(new StagedRows(3, false), staged);
        attachAndMeasure(parent, deferred, 0);
        assertThat(deferred.estimateUiPrepNanos(1)).isEqualTo(cost);
    }

    @Test
    @Config(sdk = 35)
    public void demandPickupOfBoundS2RowCalibratesItsRemainingMeasureAfterAttachment() {
        final FrameLayout parent = rtlParent();
        final StagedRows rows = new StagedRows(3, false);
        final ClockRecycler recycler = timedRecycler(rows, true);
        recycler.getView(parent, 0, SPEC_W, SPEC_H);
        recycler.setItemViewCacheSize(2);
        recycler.setItemPrefetchEnabled(true);
        final long initial = recycler.estimateUiPrepNanos(2);
        rows.mOnMeasure = new Charge(recycler, 2 * MEASURE_NS);
        final long deadline = recycler.mNow + CREATE_NS + BIND_NS + MEASURE_NS / 2;
        assertThat(recycler.prefetchStep(parent, 1, SPEC_W, SPEC_H, deadline, false)).isTrue();
        assertThat(recycler.estimateUiPrepNanos(1)).isEqualTo(MEASURE_NS);
        final TrackedRow bound = rows.mLastCreated;
        assertThat(attachAndMeasure(parent, recycler, 1)).isSameAs(bound);
        assertThat(rows.mCreates).isEqualTo(2);
        assertThat(rows.mBinds).isEqualTo(2);
        assertThat(recycler.estimateUiPrepNanos(2)).isEqualTo(initial + MEASURE_NS / 4);
    }

    private static FrameLayout rtlParent() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final FrameLayout parent = new FrameLayout(activity);
        parent.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        activity.setContentView(parent);
        return parent;
    }

    private static ClockRecycler timedRecycler(final StagedRows rows, final boolean staged) {
        final ClockRecycler recycler = new ClockRecycler();
        recycler.mAutoStep = 0L;
        rows.mOnCreate = new Charge(recycler, CREATE_NS);
        rows.mOnBind = new Charge(recycler, BIND_NS);
        rows.mOnMeasure = new Charge(recycler, MEASURE_NS);
        final Adapter adapter =
                staged
                        ? rows
                        : new HeaderViewListAdapter(new ArrayList<>(), new ArrayList<>(), rows);
        recycler.setAdapter(adapter);
        return recycler;
    }

    private static TrackedRow attachAndMeasure(
            final FrameLayout parent, final ClockRecycler recycler, final int position) {
        final TrackedRow row =
                (TrackedRow) recycler.getView(parent, position, SPEC_W, SPEC_H, true);
        assertThat(row.mMeasures).isZero();
        parent.addView(row);
        assertThat(row.isAttachedToWindow()).isTrue();
        recycler.mNow += ATTACH_DELAY_NS;
        recycler.measureAfterAttachment(row, SPEC_W, SPEC_H);
        assertThat(row.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        assertThat(row.mMeasures).isEqualTo(1);
        return row;
    }

    private static final class Charge implements Runnable {
        private final ClockRecycler mRecycler;
        private final long mNanos;

        Charge(final ClockRecycler recycler, final long nanos) {
            mRecycler = recycler;
            mNanos = nanos;
        }

        @Override
        public void run() {
            mRecycler.mNow += mNanos;
        }
    }

    @Test
    public void coldStartPrefetchSucceedsOnFrameOneWithoutDeadlockAndCalibratesBeforeEnable() {
        final ClockRecycler recycler = new ClockRecycler();
        final StagedRows adapter = new StagedRows(20, false);
        recycler.setAdapter(adapter);
        recycler.setItemViewCacheSize(4);
        recycler.setItemPrefetchEnabled(true);

        // Brand-new cold adapter (0 prior obtainView calls) with realistic 4 ms idle budget.
        recycler.mNow = 10_000_000L;
        recycler.mAutoStep = 100_000L;
        final boolean didWork =
                recycler.prefetchStep(
                        mParent, 0, SPEC_W, SPEC_H, recycler.mNow + 4_000_000L, false);
        assertThat(didWork).isTrue();
        assertThat(adapter.mCreates).isEqualTo(1);
        assertThat(adapter.mBinds).isEqualTo(1);
        assertThat(adapter.mLastCreated.mMeasures).isEqualTo(1);

        // Demand pickup hits mBound with 0 extra creates, binds, or measures.
        final TrackedRow row0 = (TrackedRow) recycler.getView(mParent, 0, SPEC_W, SPEC_H);
        assertThat(row0).isSameAs(adapter.mLastCreated);
        assertThat(adapter.mCreates).isEqualTo(1);
        assertThat(adapter.mBinds).isEqualTo(1);
        assertThat(row0.mMeasures).isEqualTo(1);

        // Cold legacy adapter also succeeds on frame 1 with 4 ms gap, but rejects tiny 500 ns gap.
        final ClockRecycler legacyRecycler = new ClockRecycler();
        final LegacyRows legacy = new LegacyRows(10);
        legacyRecycler.setAdapter(legacy);
        legacyRecycler.setItemPrefetchEnabled(true);
        legacyRecycler.mNow = 1_000_000L;
        legacyRecycler.mAutoStep = 10L;
        assertThat(
                        legacyRecycler.prefetchStep(
                                mParent, 0, SPEC_W, SPEC_H, legacyRecycler.mNow + 500L, false))
                .isFalse();
        assertThat(legacy.mBinds).isZero();
        assertThat(
                        legacyRecycler.prefetchStep(
                                mParent,
                                0,
                                SPEC_W,
                                SPEC_H,
                                legacyRecycler.mNow + 4_000_000L,
                                false))
                .isTrue();
        assertThat(legacy.mBinds).isEqualTo(1);

        // Stage observations are recorded during initial screen render while mPrefetchCount == 0.
        final ClockRecycler preRender = new ClockRecycler();
        final StagedRows preAdapter = new StagedRows(10, false);
        preRender.setAdapter(preAdapter);
        preRender.mAutoStep = 50_000L;
        preRender.getView(mParent, 0, SPEC_W, SPEC_H);
        preRender.setItemPrefetchEnabled(true);
        // Tight 400 us deadline (< 1.5 ms cold prior) succeeds immediately thanks to pre-enable
        // calibration (~50 us per stage).
        assertThat(
                        preRender.prefetchStep(
                                mParent, 1, SPEC_W, SPEC_H, preRender.mNow + 400_000L, false))
                .isTrue();
        assertThat(preAdapter.mCreates).isEqualTo(2);
        assertThat(preAdapter.mBinds).isEqualTo(2);
    }

    @Test
    public void gcSpikeIsClampedAfterTwoSamplesSoSubsequentFramesContinuePrefetching() {
        final ClockRecycler recycler = new ClockRecycler();
        final StagedRows adapter = new StagedRows(20, false);
        recycler.setAdapter(adapter);
        recycler.setItemViewCacheSize(4);
        recycler.setItemPrefetchEnabled(true);

        // Two normal samples of 200 us per stage.
        recycler.mAutoStep = 200_000L;
        recycler.getView(mParent, 0, SPEC_W, SPEC_H);
        recycler.getView(mParent, 1, SPEC_W, SPEC_H);

        // Inject a huge 50 ms GC pause spike on the 3rd sample.
        recycler.mAutoStep = 50_000_000L;
        recycler.getView(mParent, 2, SPEC_W, SPEC_H);

        // Clamped EWMA must stay well under 1 ms per stage (200k + (600k - 200k)/4 = 300k),
        // so a normal 2 ms idle slice still completes S1+S2+S3.
        recycler.mAutoStep = 200_000L;
        assertThat(recycler.estimateUiPrepNanos(3)).isLessThan(1_500_000L);
        assertThat(
                        recycler.prefetchStep(
                                mParent, 3, SPEC_W, SPEC_H, recycler.mNow + 2_000_000L, false))
                .isTrue();
        assertThat(adapter.mBinds).isEqualTo(4);
    }

    @Test
    @Config(sdk = 35)
    public void tightDeadlinePausesCleanlyAcrossS1S2S3S4AndPrioritizesPendingS2OverNewWork() {
        final ClockRecycler recycler = new ClockRecycler();
        final StagedRows adapter = new StagedRows(20, false);
        recycler.setAdapter(adapter);
        recycler.setItemViewCacheSize(4);
        recycler.setItemPrefetchEnabled(true);

        // Calibrate exact per-stage costs: S1=500us, S2=300us, S3=200us.
        recycler.mAutoStep = 0L;
        adapter.mOnCreate = () -> recycler.mNow += 500_000L;
        adapter.mOnBind = () -> recycler.mNow += 300_000L;
        adapter.mOnMeasure = () -> recycler.mNow += 200_000L;
        adapter.mOnDraw = () -> recycler.mNow += 250_000L;
        recycler.getView(mParent, 0, SPEC_W, SPEC_H);
        assertThat(adapter.mCreates).isEqualTo(1);
        assertThat(adapter.mBinds).isEqualTo(1);

        // Frame 1 (budget 700us): fits S1 (500us), remaining 200us <= S2 (300us) -> pauses at S1!
        final long deadline1 = recycler.mNow + 700_000L;
        assertThat(recycler.prefetchStep(mParent, 1, SPEC_W, SPEC_H, deadline1, true)).isTrue();
        assertThat(recycler.mNow).isLessThanOrEqualTo(deadline1);
        assertThat(adapter.mCreates).isEqualTo(2);
        assertThat(adapter.mBinds).isEqualTo(1);
        assertThat(adapter.mLastCreated.mMeasures).isZero();
        assertThat(recycler.hasPendingPreparedJob()).isTrue();
        final TrackedRow row1 = adapter.mLastCreated;

        // Frame 2 (budget 450us): resumes S1->S2 (300us), remaining 150us <= S3 (200us) -> pauses
        // at S2!
        final long deadline2 = recycler.mNow + 450_000L;
        assertThat(recycler.prefetchStep(mParent, 1, SPEC_W, SPEC_H, deadline2, true)).isTrue();
        assertThat(recycler.mNow).isLessThanOrEqualTo(deadline2);
        assertThat(adapter.mCreates).isEqualTo(2);
        assertThat(adapter.mBinds).isEqualTo(2);
        assertThat(row1.mMeasures).isZero();
        assertThat(recycler.hasPendingPreparedJob()).isTrue();

        // Frame 2b (tiny 100us budget for a DIFFERENT position 2): pending S2 (pos 1) needs 200us,
        // so returns false and NEVER starts a second S2 for pos 2.
        assertThat(
                        recycler.prefetchStep(
                                mParent, 2, SPEC_W, SPEC_H, recycler.mNow + 100_000L, true))
                .isFalse();
        assertThat(adapter.mCreates).isEqualTo(2);
        assertThat(adapter.mBinds).isEqualTo(2);

        // Frame 3 (budget 350us, called with pos 2!): prioritizes pending S2 (pos 1) FIRST,
        // finishes
        // S3 (200us) -> promotes pos 1 to mBound, remaining 150us <= S4 cold prior (500us) & <= S1
        // (500us) -> pauses cleanly at S3_DONE!
        final long deadline3 = recycler.mNow + 350_000L;
        assertThat(recycler.prefetchStep(mParent, 2, SPEC_W, SPEC_H, deadline3, true)).isTrue();
        assertThat(recycler.mNow).isLessThanOrEqualTo(deadline3);
        assertThat(row1.mMeasures).isEqualTo(1);
        assertThat(row1.mDraws).isZero();
        assertThat(adapter.mCreates).isEqualTo(2);
        assertThat(recycler.hasPendingPreparedJob()).isTrue();

        // Frame 4 (budget 600us for pos 1): finishes S4 RenderNode warmup (cold prior 500us)!
        final long deadline4 = recycler.mNow + 600_000L;
        assertThat(recycler.prefetchStep(mParent, 1, SPEC_W, SPEC_H, deadline4, true)).isTrue();
        assertThat(row1.mDraws).isEqualTo(1);
        assertThat(recycler.hasPendingPreparedJob()).isFalse();

        // Repeating prefetchStep for pos 1 does NOT re-warm an already warmed view.
        assertThat(
                        recycler.prefetchStep(
                                mParent, 1, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, true))
                .isTrue();
        assertThat(row1.mDraws).isEqualTo(1);

        // Demand obtainView(1) hits mBound with 0 extra creates, binds, or measures.
        assertThat(recycler.getView(mParent, 1, SPEC_W, SPEC_H)).isSameAs(row1);
        assertThat(adapter.mCreates).isEqualTo(2);
        assertThat(adapter.mBinds).isEqualTo(2);
        assertThat(row1.mMeasures).isEqualTo(1);
    }

    @Test
    public void demandObtainViewSeamlesslyPicksUpPartialS0S1S2AndS3Jobs() {
        final ClockRecycler recycler = new ClockRecycler();
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        recycler.setStagedPrepareExecutorForTest(executor);
        final StagedRows adapter = new StagedRows(20, true);
        recycler.setAdapter(adapter);
        recycler.setItemViewCacheSize(4);
        recycler.setItemPrefetchEnabled(true);

        recycler.mAutoStep = 0L;
        adapter.mOnCreate = () -> recycler.mNow += 500_000L;
        adapter.mOnBind = () -> recycler.mNow += 300_000L;
        adapter.mOnMeasure = () -> recycler.mNow += 200_000L;
        // Calibrate stage costs on pos 0.
        recycler.getView(mParent, 0, SPEC_W, SPEC_H);
        adapter.resetCounts();

        // Case 1: S0 in-flight -> demand cancels worker signal and binds on demand via 3-arg bind.
        assertThat(recycler.prepareWorkerOnly(1, SPEC_W, SPEC_H)).isTrue();
        assertThat(adapter.mCreates).isZero();
        assertThat(adapter.mBinds).isZero();
        final TrackedRow row1 = (TrackedRow) recycler.getView(mParent, 1, SPEC_W, SPEC_H);
        executor.runNextOnBackgroundThread();
        assertThat(adapter.mPrepares).isZero();
        assertThat(row1.mBoundPrepared).isNull();
        assertThat(adapter.mCreates).isEqualTo(1);
        assertThat(adapter.mBinds).isEqualTo(1);
        assertThat(row1.mMeasures).isEqualTo(1);
        adapter.resetCounts();

        // Case 2: S0 done (S1 pending) -> demand consumes prepared payload (0 worker re-run).
        assertThat(recycler.prepareWorkerOnly(2, SPEC_W, SPEC_H)).isTrue();
        executor.runNextOnBackgroundThread();
        assertThat(adapter.mPrepares).isEqualTo(1);
        assertThat(adapter.mCreates).isZero();
        final TrackedRow row2 = (TrackedRow) recycler.getView(mParent, 2, SPEC_W, SPEC_H);
        assertThat(adapter.mPrepares).isEqualTo(1);
        assertThat(row2.mBoundPrepared).isEqualTo("prepared-2");
        assertThat(adapter.mCreates).isEqualTo(1);
        assertThat(adapter.mBinds).isEqualTo(1);
        assertThat(row2.mMeasures).isEqualTo(1);
        adapter.resetCounts();

        // Case 3: S0 + S1 done (S2 pending) -> demand claims S1 view (0 create) + S0 payload!
        assertThat(
                        recycler.prefetchStep(
                                mParent, 3, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, false))
                .isTrue();
        executor.runNextOnBackgroundThread();
        // Tight 650us budget fits S1 (500us) but pauses before S2 (300us).
        assertThat(
                        recycler.prefetchStep(
                                mParent, 3, SPEC_W, SPEC_H, recycler.mNow + 650_000L, false))
                .isTrue();
        assertThat(adapter.mPrepares).isEqualTo(1);
        assertThat(adapter.mCreates).isEqualTo(1);
        assertThat(adapter.mBinds).isZero();
        final TrackedRow s1View = adapter.mLastCreated;
        final TrackedRow row3 = (TrackedRow) recycler.getView(mParent, 3, SPEC_W, SPEC_H);
        assertThat(row3).isSameAs(s1View);
        assertThat(row3.mBoundPrepared).isEqualTo("prepared-3");
        assertThat(adapter.mPrepares).isEqualTo(1);
        assertThat(adapter.mCreates).isEqualTo(1);
        assertThat(adapter.mBinds).isEqualTo(1);
        assertThat(row3.mMeasures).isEqualTo(1);
        adapter.resetCounts();

        // Case 4: S0 + S1 + S2 done (S3 pending) -> demand runs measureView() ONLY!
        assertThat(
                        recycler.prefetchStep(
                                mParent, 4, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, false))
                .isTrue();
        executor.runNextOnBackgroundThread();
        // Budget 900us fits S1 (500us) + S2 (300us) = 800us, remaining 100us <= S3 (200us)!
        assertThat(
                        recycler.prefetchStep(
                                mParent, 4, SPEC_W, SPEC_H, recycler.mNow + 900_000L, false))
                .isTrue();
        final TrackedRow s2View = adapter.mLastCreated;
        assertThat(adapter.mCreates).isEqualTo(1);
        assertThat(adapter.mBinds).isEqualTo(1);
        assertThat(s2View.mMeasures).isZero();
        final TrackedRow row4 = (TrackedRow) recycler.getView(mParent, 4, SPEC_W, SPEC_H);
        assertThat(row4).isSameAs(s2View);
        assertThat(row4.mBoundPrepared).isEqualTo("prepared-4");
        assertThat(adapter.mCreates).isEqualTo(1);
        assertThat(adapter.mBinds).isEqualTo(1);
        assertThat(row4.mMeasures).isEqualTo(1);
        adapter.resetCounts();

        // Case 5: S3 done -> mBound hit (0 create, 0 bind, 0 measure!).
        assertThat(
                        recycler.prefetchStep(
                                mParent, 5, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, false))
                .isTrue();
        executor.runNextOnBackgroundThread();
        assertThat(
                        recycler.prefetchStep(
                                mParent, 5, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, false))
                .isTrue();
        final TrackedRow s3View = adapter.mLastCreated;
        assertThat(adapter.mCreates).isEqualTo(1);
        assertThat(adapter.mBinds).isEqualTo(1);
        assertThat(s3View.mMeasures).isEqualTo(1);
        assertThat(recycler.estimateRemainingPrepNanos(5)).isZero();
        assertThat(recycler.estimateUiPrepNanos(5)).isZero();
        final TrackedRow row5 = (TrackedRow) recycler.getView(mParent, 5, SPEC_W, SPEC_H);
        assertThat(row5).isSameAs(s3View);
        assertThat(adapter.mCreates).isEqualTo(1);
        assertThat(adapter.mBinds).isEqualTo(1);
        assertThat(row5.mMeasures).isEqualTo(1);
    }

    @Test
    @Config(sdk = 24)
    public void displayListWarmupSkipsOnPreApi29EvenWhenAllowed() {
        final ClockRecycler recycler = new ClockRecycler();
        final StagedRows adapter = new StagedRows(10, false);
        recycler.setAdapter(adapter);
        recycler.setItemViewCacheSize(2);
        recycler.setItemPrefetchEnabled(true);
        recycler.mAutoStep = 50_000L;

        assertThat(
                        recycler.prefetchStep(
                                mParent, 0, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, true))
                .isTrue();
        assertThat(adapter.mLastCreated.mMeasures).isEqualTo(1);
        assertThat(adapter.mLastCreated.mDraws).isZero();
        assertThat(recycler.hasPendingPreparedJob()).isFalse();
    }

    @Test
    @Config(sdk = 35)
    public void displayListWarmupSkipsWhenDisallowedAndIsSafeNoOpIfClaimedOrEvicted() {
        final ClockRecycler recycler = new ClockRecycler();
        final StagedRows adapter = new StagedRows(10, false);
        recycler.setAdapter(adapter);
        recycler.setItemViewCacheSize(1);
        recycler.setItemPrefetchEnabled(true);
        recycler.mAutoStep = 0L;
        adapter.mOnCreate = () -> recycler.mNow += 200_000L;
        adapter.mOnBind = () -> recycler.mNow += 200_000L;
        adapter.mOnMeasure = () -> recycler.mNow += 200_000L;

        // Disallowed S4 performs zero draws.
        assertThat(
                        recycler.prefetchStep(
                                mParent, 0, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, false))
                .isTrue();
        assertThat(adapter.mLastCreated.mDraws).isZero();
        recycler.getView(mParent, 0, SPEC_W, SPEC_H);

        // Allowed S4 paused after S3, then claimed by obtainView before next frame -> safe no-op.
        assertThat(
                        recycler.prefetchStep(
                                mParent, 1, SPEC_W, SPEC_H, recycler.mNow + 800_000L, true))
                .isTrue();
        final TrackedRow claimed = adapter.mLastCreated;
        assertThat(claimed.mDraws).isZero();
        assertThat(recycler.hasPendingPreparedJob()).isTrue();
        assertThat(recycler.getView(mParent, 1, SPEC_W, SPEC_H)).isSameAs(claimed);
        assertThat(recycler.hasPendingPreparedJob()).isFalse();
        assertThat(claimed.mDraws).isZero();

        // Allowed S4 paused after S3, then evicted from mBound -> safe no-op on next frame.
        assertThat(
                        recycler.prefetchStep(
                                mParent, 2, SPEC_W, SPEC_H, recycler.mNow + 800_000L, true))
                .isTrue();
        final TrackedRow evicted = adapter.mLastCreated;
        assertThat(evicted.mDraws).isZero();
        assertThat(recycler.hasPendingPreparedJob()).isTrue();
        // Evict pos 2 by admitting pos 3 into capacity-1 mBound.
        final TrackedRow other = (TrackedRow) recycler.getView(mParent, 3, SPEC_W, SPEC_H);
        recycler.recycleDetached(other);
        assertThat(recycler.hasPendingPreparedJob()).isFalse();
        // Calling prefetchStep with allowDisplayListWarmup=true warms live pos 3 while leaving
        // evicted pos 2 untouched (0 draws).
        recycler.prefetchStep(mParent, 3, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, true);
        assertThat(other.mDraws).isEqualTo(1);
        assertThat(evicted.mDraws).isZero();
    }

    @Test
    public void rowLifecycleParityAndGenerationFencingOnCancelSwapDetachAndInvalidation() {
        final ClockRecycler recycler = new ClockRecycler();
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        recycler.setStagedPrepareExecutorForTest(executor);
        final StagedRows adapter = new StagedRows(20, false);
        recycler.setAdapter(adapter);
        recycler.setItemViewCacheSize(4);
        recycler.setItemPrefetchEnabled(true);
        recycler.mAutoStep = 0L;
        adapter.mOnCreate = () -> recycler.mNow += 500_000L;
        adapter.mOnBind = () -> recycler.mNow += 300_000L;
        adapter.mOnMeasure = () -> recycler.mNow += 200_000L;
        recycler.getView(mParent, 0, SPEC_W, SPEC_H);

        // 1. S1 cancel on adapter swap calls onRowReleased and NEVER onRowUnbound.
        assertThat(
                        recycler.prefetchStep(
                                mParent, 1, SPEC_W, SPEC_H, recycler.mNow + 650_000L, false))
                .isTrue();
        final TrackedRow s1SwapRow = adapter.mLastCreated;
        assertThat(s1SwapRow.mEvents).isEmpty();
        final StagedRows adapter2 = new StagedRows(20, false);
        adapter2.mOnCreate = () -> recycler.mNow += 500_000L;
        adapter2.mOnBind = () -> recycler.mNow += 300_000L;
        adapter2.mOnMeasure = () -> recycler.mNow += 200_000L;
        recycler.setAdapter(adapter2);
        assertThat(s1SwapRow.mEvents).containsExactly("release");

        // 2. S1 cancel on detach calls onRowReleased and NEVER onRowUnbound.
        recycler.getView(mParent, 0, SPEC_W, SPEC_H);
        assertThat(
                        recycler.prefetchStep(
                                mParent, 1, SPEC_W, SPEC_H, recycler.mNow + 650_000L, false))
                .isTrue();
        final TrackedRow s1DetachRow = adapter2.mLastCreated;
        recycler.detach();
        assertThat(s1DetachRow.mEvents).containsExactly("release");

        // 3. S1 cancel via cancelAllPreparedJobs when scrap is full releases immediately without
        // unbind; when scrap has room, returns to scrap without unbind and releases on clear.
        final TrackedRow[] scrapFill = new TrackedRow[5];
        for (int i = 0; i < 5; i++) {
            scrapFill[i] = (TrackedRow) recycler.getView(mParent, i, SPEC_W, SPEC_H);
        }
        assertThat(
                        recycler.prefetchStep(
                                mParent, 6, SPEC_W, SPEC_H, recycler.mNow + 650_000L, false))
                .isTrue();
        final TrackedRow s1FullScrapRow = adapter2.mLastCreated;
        for (final TrackedRow row : scrapFill) {
            recycler.recycle(row);
        }
        recycler.cancelAllPreparedJobs();
        assertThat(s1FullScrapRow.mEvents).containsExactly("release");
        recycler.clearRecycledViews();

        // 4. S2 cancel on invalidateBoundViews (notifyDataSetChanged) and cancelAllPreparedJobs
        // calls onRowUnbound!
        recycler.getView(mParent, 0, SPEC_W, SPEC_H);
        assertThat(
                        recycler.prefetchStep(
                                mParent, 2, SPEC_W, SPEC_H, recycler.mNow + 900_000L, false))
                .isTrue();
        final TrackedRow s2InvalidateRow = adapter2.mLastCreated;
        assertThat(s2InvalidateRow.mEvents).containsExactly("bind 2");
        recycler.invalidateBoundViews();
        assertThat(s2InvalidateRow.mEvents).containsExactly("bind 2", "unbind");
        recycler.clearRecycledViews();
        assertThat(s2InvalidateRow.mEvents).containsExactly("bind 2", "unbind", "release");

        // 5. Stale S0 worker finishing after invalidateBoundViews is fenced and discarded.
        final StagedRows asyncAdapter = new StagedRows(20, true);
        recycler.setAdapter(asyncAdapter);
        assertThat(recycler.prepareWorkerOnly(3, SPEC_W, SPEC_H)).isTrue();
        recycler.invalidateBoundViews();
        executor.runNextOnBackgroundThread();
        assertThat(asyncAdapter.mPrepares).isZero();
        final TrackedRow row3 = (TrackedRow) recycler.getView(mParent, 3, SPEC_W, SPEC_H);
        assertThat(row3.mBoundPrepared).isNull();
    }

    @Test
    public void cancelPreparedJobsOutsideAndExpandedPreparationCapacityWorkCleanly() {
        final ClockRecycler recycler = new ClockRecycler();
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        recycler.setStagedPrepareExecutorForTest(executor);
        final StagedRows adapter = new StagedRows(40, true);
        recycler.setAdapter(adapter);
        recycler.setItemPrefetchEnabled(true);
        recycler.setPreparationCapacity(6);

        // Queue 5 S0 jobs: positions 2, 5, 10, 20, 30.
        assertThat(recycler.prepareWorkerOnly(2, SPEC_W, SPEC_H)).isTrue();
        assertThat(recycler.prepareWorkerOnly(5, SPEC_W, SPEC_H)).isTrue();
        assertThat(recycler.prepareWorkerOnly(10, SPEC_W, SPEC_H)).isTrue();
        assertThat(recycler.prepareWorkerOnly(20, SPEC_W, SPEC_H)).isTrue();
        assertThat(recycler.prepareWorkerOnly(30, SPEC_W, SPEC_H)).isTrue();

        // Keep [4..12] and landing [19..21] -> cancels 2 and 30, keeps 5, 10, 20!
        recycler.cancelPreparedJobsOutside(4, 12, 19, 21);
        while (!executor.mQueue.isEmpty()) {
            executor.runNextOnBackgroundThread();
        }
        assertThat(adapter.mPreparedPositions).containsExactly(5, 10, 20);
        assertThat(((TrackedRow) recycler.getView(mParent, 5, SPEC_W, SPEC_H)).mBoundPrepared)
                .isEqualTo("prepared-5");
        assertThat(((TrackedRow) recycler.getView(mParent, 20, SPEC_W, SPEC_H)).mBoundPrepared)
                .isEqualTo("prepared-20");
        assertThat(((TrackedRow) recycler.getView(mParent, 2, SPEC_W, SPEC_H)).mBoundPrepared)
                .isNull();
    }

    @Test
    public void stagedAdapterAndItemContentAdapterComposeCleanlyWithZeroExtraCreates() {
        final ClockRecycler recycler = new ClockRecycler();
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        final CombinedStagedContentAdapter adapter = new CombinedStagedContentAdapter(executor);
        recycler.setAdapter(adapter);
        recycler.setItemViewCacheSize(2);
        recycler.setItemPrefetchEnabled(true);
        recycler.mAutoStep = 0L;
        adapter.mOnCreate = () -> recycler.mNow += 500_000L;
        adapter.mOnBind = () -> recycler.mNow += 300_000L;
        recycler.getView(mParent, 0, SPEC_W, SPEC_H);
        adapter.mCreates = 0;
        adapter.mPreparedBinds = 0;
        adapter.mFallbackBinds = 0;

        // S0 dispatches through ItemContentAdapter.
        assertThat(
                        recycler.prefetchStep(
                                mParent, 1, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, false))
                .isTrue();
        executor.runNextOnBackgroundThread();

        // Tight 650us budget runs S1 via StagedAdapter.createView and pauses before S2.
        assertThat(
                        recycler.prefetchStep(
                                mParent, 1, SPEC_W, SPEC_H, recycler.mNow + 650_000L, false))
                .isTrue();
        assertThat(adapter.mCreates).isEqualTo(1);
        assertThat(adapter.mPreparedBinds).isZero();
        final TrackedRow s1View = adapter.mLastCreated;

        // Demand obtainView passes the S1 view to ItemContentAdapter.bindPreparedItem (0 extra
        // creates).
        final TrackedRow bound = (TrackedRow) recycler.getView(mParent, 1, SPEC_W, SPEC_H);
        assertThat(bound).isSameAs(s1View);
        assertThat(bound.getTag()).isEqualTo("content-1");
        assertThat(adapter.mCreates).isEqualTo(1);
        assertThat(adapter.mPreparedBinds).isEqualTo(1);
        assertThat(adapter.mFallbackBinds).isZero();
    }

    @Test
    public void sectionAdapterStagedDelegationPreservesIsolatedAndSharedOwnership() {
        // 1. ISOLATED mode: views created for section 0 are NEVER recycled into replacement section
        // even when composite view type index 0 is reused, and removing a section fences S0.
        final ClockRecycler isolatedRecycler = new ClockRecycler();
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        isolatedRecycler.setStagedPrepareExecutorForTest(executor);
        final StagedRows first = new StagedRows(5, true);
        final StagedRows replacement = new StagedRows(5, true);
        final SectionAdapter isolated =
                new SectionAdapter(
                        2, SectionAdapter.StableIdMode.NONE, SectionAdapter.ViewTypeMode.ISOLATED);
        isolated.insertSection(0, first);
        isolatedRecycler.setAdapter(isolated);
        isolatedRecycler.setItemPrefetchEnabled(true);

        final View firstRow = isolatedRecycler.getView(mParent, 0, SPEC_W, SPEC_H);
        isolatedRecycler.recycle(firstRow);
        assertThat(isolatedRecycler.prepareWorkerOnly(1, SPEC_W, SPEC_H)).isTrue();
        isolated.removeSection(0);
        isolated.insertSection(0, replacement);
        executor.runNextOnBackgroundThread();

        final TrackedRow replacementRow =
                (TrackedRow) isolatedRecycler.getView(mParent, 1, SPEC_W, SPEC_H);
        assertThat(replacementRow).isNotSameAs(firstRow);
        assertThat(replacementRow.mBoundPrepared).isNull();
        assertThat(replacement.mCreates).isEqualTo(1);

        // 2. SHARED mode: S1/S2 views from section 0 ARE cleanly reused by section 1 with 0 extra
        // creates!
        final ClockRecycler sharedRecycler = new ClockRecycler();
        sharedRecycler.setStagedPrepareExecutorForTest(executor);
        final StagedRows secA = new StagedRows(5, true);
        final StagedRows secB = new StagedRows(5, true);
        final SectionAdapter shared =
                new SectionAdapter(
                        1, SectionAdapter.StableIdMode.NONE, SectionAdapter.ViewTypeMode.SHARED);
        shared.insertSection(0, secA);
        shared.insertSection(1, secB);
        sharedRecycler.setAdapter(shared);
        sharedRecycler.setItemPrefetchEnabled(true);

        final TrackedRow rowA = (TrackedRow) sharedRecycler.getView(mParent, 0, SPEC_W, SPEC_H);
        assertThat(secA.mCreates).isEqualTo(1);
        sharedRecycler.recycle(rowA);

        // Section B (position 6 -> local 1) prepares async S0 and reuses rowA in S2 with 0 creates!
        assertThat(sharedRecycler.prepareWorkerOnly(6, SPEC_W, SPEC_H)).isTrue();
        executor.runNextOnBackgroundThread();
        final TrackedRow rowB = (TrackedRow) sharedRecycler.getView(mParent, 6, SPEC_W, SPEC_H);
        assertThat(rowB).isSameAs(rowA);
        assertThat(rowB.mBoundPrepared).isEqualTo("prepared-1");
        assertThat(secB.mCreates).isZero();
        assertThat(secB.mBinds).isEqualTo(1);
    }

    @Test
    public void defaultPrefetchExecutorUsesNamedDaemonBackgroundThreads() throws Exception {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<Thread> workerThread = new AtomicReference<>();
        final AdapterViewManager recycler = new AdapterViewManager();
        final StagedRows adapter =
                new StagedRows(10, true) {
                    @Override
                    public Object prepareItem(final int position) {
                        workerThread.set(Thread.currentThread());
                        final Object value = super.prepareItem(position);
                        done.countDown();
                        return value;
                    }
                };
        recycler.setAdapter(adapter);
        recycler.setItemPrefetchEnabled(true);
        assertThat(recycler.prepareWorkerOnly(2, SPEC_W, SPEC_H)).isTrue();
        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        final Thread thread = workerThread.get();
        assertThat(thread).isNotNull();
        assertThat(thread).isNotSameAs(Thread.currentThread());
        assertThat(thread.isDaemon()).isTrue();
        assertThat(thread.getName()).startsWith("parchment-prefetch-");
    }

    @Test
    public void sectionAdapterWithIgnoredViewTypeDoesNotLivelockAndNullCreateViewFailsFast() {
        // 1. Direct StagedAdapter returning IGNORE_ITEM_VIEW_TYPE (-1) must bind without livelock.
        final AdapterViewManager directRecycler = new AdapterViewManager();
        final StagedRows ignoredDirect =
                new StagedRows(4, false) {
                    @Override
                    public int getItemViewType(final int position) {
                        return Adapter.IGNORE_ITEM_VIEW_TYPE;
                    }
                };
        directRecycler.setAdapter(ignoredDirect);
        directRecycler.setItemPrefetchEnabled(true);
        assertThat(directRecycler.prefetchStep(mParent, 0, SPEC_W, SPEC_H, Long.MAX_VALUE, false))
                .isFalse();
        assertThat(directRecycler.getView(mParent, 0, SPEC_W, SPEC_H)).isNotNull();
        assertThat(ignoredDirect.mCreates).isEqualTo(1);
        assertThat(ignoredDirect.mBinds).isEqualTo(1);

        // 2. SectionAdapter wrapping a StagedAdapter returning IGNORE_ITEM_VIEW_TYPE (-1) must not
        // livelock inside AdapterViewManager.getView().
        final AdapterViewManager sectionRecycler = new AdapterViewManager();
        final StagedRows ignoredLeaf =
                new StagedRows(4, false) {
                    @Override
                    public int getItemViewType(final int position) {
                        return Adapter.IGNORE_ITEM_VIEW_TYPE;
                    }
                };
        final SectionAdapter sections = new SectionAdapter(1, false);
        sections.insertSection(0, ignoredLeaf);
        sectionRecycler.setAdapter(sections);
        sectionRecycler.setItemPrefetchEnabled(true);
        assertThat(sectionRecycler.prefetchStep(mParent, 0, SPEC_W, SPEC_H, Long.MAX_VALUE, false))
                .isFalse();
        assertThat(sectionRecycler.getView(mParent, 0, SPEC_W, SPEC_H)).isNotNull();
        assertThat(ignoredLeaf.mCreates).isEqualTo(1);
        assertThat(ignoredLeaf.mBinds).isEqualTo(1);

        // 3. SectionAdapter wrapping a TypedViewFactory whose createView() returns null must fail
        // fast with NullPointerException rather than spinning getView() forever.
        final AdapterViewManager nullRecycler = new AdapterViewManager();
        final BaseAdapter nullFactory = new NullCreateFactoryAdapter();
        final SectionAdapter nullSections = new SectionAdapter(1, false);
        nullSections.insertSection(0, nullFactory);
        nullRecycler.setAdapter(nullSections);
        assertThatNullPointerException()
                .isThrownBy(() -> nullRecycler.getView(mParent, 0, SPEC_W, SPEC_H));
    }

    @Test
    @Config(sdk = 35)
    public void reentrantCallbacksInCreateBindMeasureDrawAndLifecycleCannotCorruptSlots() {
        final ClockRecycler recycler = new ClockRecycler();
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        recycler.setStagedPrepareExecutorForTest(executor);
        final StagedRows adapter = new StagedRows(20, true);
        recycler.setAdapter(adapter);
        recycler.setItemViewCacheSize(4);
        recycler.setItemPrefetchEnabled(true);
        recycler.mAutoStep = 0L;
        adapter.mOnCreate = () -> recycler.mNow += 500_000L;
        adapter.mOnBind = () -> recycler.mNow += 300_000L;
        adapter.mOnMeasure = () -> recycler.mNow += 200_000L;
        recycler.getView(mParent, 0, SPEC_W, SPEC_H);

        // 1. Re-entrant cancelAllPreparedJobs + prepareWorkerOnly(5) inside createView() does not
        // corrupt slot 5.
        final AtomicBoolean createFired = new AtomicBoolean(false);
        adapter.mOnCreate =
                () -> {
                    recycler.mNow += 500_000L;
                    if (createFired.compareAndSet(false, true)) {
                        recycler.cancelAllPreparedJobs();
                        recycler.prepareWorkerOnly(5, SPEC_W, SPEC_H);
                    }
                };
        assertThat(recycler.prepareWorkerOnly(1, SPEC_W, SPEC_H)).isTrue();
        executor.runNextOnBackgroundThread();
        assertThat(
                        recycler.prefetchStep(
                                mParent, 1, SPEC_W, SPEC_H, recycler.mNow + 650_000L, false))
                .isTrue();
        // Pos 5's re-entrantly created S0 job must still be intact and deliver prepared payload!
        executor.runNextOnBackgroundThread();
        final TrackedRow row5 = (TrackedRow) recycler.getView(mParent, 5, SPEC_W, SPEC_H);
        assertThat(row5.mBoundPrepared).isEqualTo("prepared-5");
        adapter.mOnCreate = () -> recycler.mNow += 500_000L;

        // 2. Re-entrant cancelAllPreparedJobs + prepareWorkerOnly(6) inside bindView() does not
        // corrupt slot 6.
        final AtomicBoolean bindFired = new AtomicBoolean(false);
        adapter.mOnBind =
                () -> {
                    recycler.mNow += 300_000L;
                    if (bindFired.compareAndSet(false, true)) {
                        recycler.cancelAllPreparedJobs();
                        recycler.prepareWorkerOnly(6, SPEC_W, SPEC_H);
                    }
                };
        assertThat(recycler.prepareWorkerOnly(2, SPEC_W, SPEC_H)).isTrue();
        executor.runNextOnBackgroundThread();
        assertThat(
                        recycler.prefetchStep(
                                mParent, 2, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, false))
                .isTrue();
        executor.runNextOnBackgroundThread();
        final TrackedRow row6 = (TrackedRow) recycler.getView(mParent, 6, SPEC_W, SPEC_H);
        assertThat(row6.mBoundPrepared).isEqualTo("prepared-6");
        adapter.mOnBind = () -> recycler.mNow += 300_000L;

        // 3. Re-entrant setAdapter() inside onMeasure during S3 retires the old bound entry with
        // unbind+release and does not pollute the new adapter.
        final StagedRows replacement = new StagedRows(20, false);
        final AtomicBoolean measureSwapFired = new AtomicBoolean(false);
        adapter.mOnMeasure =
                () -> {
                    recycler.mNow += 200_000L;
                    if (measureSwapFired.compareAndSet(false, true)) {
                        recycler.setAdapter(replacement);
                    }
                };
        assertThat(recycler.prepareWorkerOnly(3, SPEC_W, SPEC_H)).isTrue();
        executor.runNextOnBackgroundThread();
        assertThat(
                        recycler.prefetchStep(
                                mParent, 3, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, false))
                .isFalse();
        final TrackedRow swappedRow = adapter.mLastCreated;
        assertThat(swappedRow.mEvents).containsExactly("bind 3", "unbind", "release");

        // 4. S4 safety: re-entrant warmup attempt during onDraw() is guarded by sRecording,
        // speculative onDraw() RuntimeException is caught gracefully, and post-S4 requestLayout()
        // causes obtainView() to re-measure cleanly.
        replacement.mOnCreate = () -> recycler.mNow += 200_000L;
        replacement.mOnBind = () -> recycler.mNow += 200_000L;
        replacement.mOnMeasure = () -> recycler.mNow += 200_000L;
        final AtomicBoolean throwOnDraw = new AtomicBoolean(true);
        replacement.mOnDraw =
                () -> {
                    if (throwOnDraw.compareAndSet(true, false)) {
                        throw new IllegalStateException("off-tree draw quirk");
                    }
                };
        assertThat(
                        recycler.prefetchStep(
                                mParent, 0, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, true))
                .isTrue();
        final TrackedRow failedDrawRow = replacement.mLastCreated;
        assertThat(failedDrawRow.mDraws).isEqualTo(1);
        // Because draw threw, mDisplayListWarmed stayed false; next call retries and succeeds!
        final AtomicBoolean reentrantDrawFired = new AtomicBoolean(false);
        replacement.mOnDraw =
                () -> {
                    if (reentrantDrawFired.compareAndSet(false, true)) {
                        // Nested warmup call while sRecording == true must safely no-op.
                        recycler.prefetchStep(
                                mParent,
                                LayoutManager.INVALID_POSITION,
                                0,
                                0,
                                recycler.mNow + 5_000_000L,
                                true);
                    }
                };
        assertThat(
                        recycler.prefetchStep(
                                mParent, 0, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, true))
                .isTrue();
        assertThat(failedDrawRow.mDraws).isEqualTo(2);
        // Post-S4 requestLayout() on cached entry clears mPrefetchMeasured so obtainView()
        // re-measures!
        final int measuresBefore = failedDrawRow.mMeasures;
        failedDrawRow.requestLayout();
        final TrackedRow claimed = (TrackedRow) recycler.getView(mParent, 0, SPEC_W, SPEC_H);
        assertThat(claimed).isSameAs(failedDrawRow);
        assertThat(claimed.mMeasures).isEqualTo(measuresBefore + 1);
    }

    @Test
    public void exceptionsInMeasureOrSectionBindReleaseViewsWithoutLifecycleLeaks() {
        // 1. Exception in onMeasure during S3 retires bound entry with unbind+release.
        final ClockRecycler recycler = new ClockRecycler();
        final StagedRows adapter = new StagedRows(10, false);
        recycler.setAdapter(adapter);
        recycler.setItemViewCacheSize(2);
        recycler.setItemPrefetchEnabled(true);
        recycler.mAutoStep = 10_000L;
        adapter.mOnMeasure =
                () -> {
                    throw new IllegalStateException("measure failed");
                };
        assertThatIllegalStateException()
                .isThrownBy(() ->
                        recycler.prefetchStep(
                                mParent, 0, SPEC_W, SPEC_H, recycler.mNow + 5_000_000L, false))
                .withMessage("measure failed");
        assertThat(adapter.mLastCreated.mEvents).containsExactly("bind 0", "unbind", "release");

        // 2. Exception in SectionAdapter.bindSectionView() after fresh createView() releases the
        // created view without calling onRowUnbound().
        final AdapterViewManager sectionRecycler = new AdapterViewManager();
        final StagedRows failingSection = new StagedRows(5, false);
        failingSection.mOnBind =
                () -> {
                    throw new IllegalStateException("section bind failed");
                };
        final SectionAdapter sections = new SectionAdapter(1, false);
        sections.insertSection(0, failingSection);
        sectionRecycler.setAdapter(sections);
        // Force recycled == null inside bindSectionView by calling it directly with null convert.
        assertThatIllegalStateException()
                .isThrownBy(() -> sections.bindSectionView(0, null, mParent, false, null))
                .withMessage("section bind failed");
        assertThat(failingSection.mLastCreated.mEvents).containsExactly("release");
    }

    @Test
    @Config(sdk = 35)
    public void warmupDrainResizeSpecsCapacityTrimAndEvictedEstimatesBehaveCleanly() {
        final ClockRecycler recycler = new ClockRecycler();
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        recycler.setStagedPrepareExecutorForTest(executor);
        final StagedRows adapter = new StagedRows(20, false);
        recycler.setAdapter(adapter);
        recycler.setItemViewCacheSize(2);
        recycler.setItemPrefetchEnabled(true);
        recycler.mAutoStep = 0L;
        adapter.mOnCreate = () -> recycler.mNow += 200_000L;
        adapter.mOnBind = () -> recycler.mNow += 200_000L;
        adapter.mOnMeasure = () -> recycler.mNow += 200_000L;
        adapter.mOnDraw = () -> recycler.mNow += 300_000L;
        recycler.getView(mParent, 0, SPEC_W, SPEC_H);

        // 1. Pause at STAGE_S3_DONE (budget 800us leaves 200us < 500us cold warmup), verify
        // hasPendingPreparedJob(true) vs (false), hasIncompleteUiJob(pos), and drain via
        // prefetchStep(INVALID_POSITION).
        assertThat(
                        recycler.prefetchStep(
                                mParent, 1, SPEC_W, SPEC_H, recycler.mNow + 800_000L, true))
                .isTrue();
        final TrackedRow row1 = adapter.mLastCreated;
        assertThat(row1.mDraws).isZero();
        assertThat(recycler.hasPendingPreparedJob(true)).isTrue();
        assertThat(recycler.hasPendingPreparedJob(false)).isFalse();
        assertThat(recycler.hasIncompleteUiJob(1, true)).isTrue();
        assertThat(recycler.hasIncompleteUiJob(1, false)).isFalse();

        assertThat(
                        recycler.prefetchStep(
                                mParent,
                                LayoutManager.INVALID_POSITION,
                                0,
                                0,
                                recycler.mNow + 5_000_000L,
                                true))
                .isTrue();
        assertThat(row1.mDraws).isEqualTo(1);
        assertThat(recycler.hasPendingPreparedJob(true)).isFalse();

        // 2. clearDisplayListWarmupJobs() drops pending STAGE_S3_DONE bookmarks cleanly.
        assertThat(
                        recycler.prefetchStep(
                                mParent, 2, SPEC_W, SPEC_H, recycler.mNow + 800_000L, true))
                .isTrue();
        assertThat(recycler.hasPendingPreparedJob(true)).isTrue();
        recycler.clearDisplayListWarmupJobs();
        assertThat(recycler.hasPendingPreparedJob(true)).isFalse();

        // 3. Evicted STAGE_S3_DONE returns positive prep estimate (NOT 0L).
        recycler.setItemViewCacheSize(1);
        assertThat(
                        recycler.prefetchStep(
                                mParent, 3, SPEC_W, SPEC_H, recycler.mNow + 800_000L, true))
                .isTrue();
        final View evictor = recycler.getView(mParent, 4, SPEC_W, SPEC_H);
        recycler.recycleDetached(evictor);
        assertThat(recycler.estimateRemainingPrepNanos(3)).isGreaterThan(0L);
        assertThat(recycler.estimateUiPrepNanos(3)).isGreaterThan(0L);

        // 4. pendingMeasure (STAGE_S2_DONE) adopts updated resize specs when resumed for same pos.
        recycler.clearRecycledViews();
        recycler.setItemViewCacheSize(2);
        // Budget 500us fits S1 (200us) + S2 (200us) = 400us, remaining 100us <= S3 (200us).
        assertThat(
                        recycler.prefetchStep(
                                mParent, 5, SPEC_W, SPEC_H, recycler.mNow + 500_000L, false))
                .isTrue();
        assertThat(recycler.hasIncompleteUiJob(5, false)).isTrue();
        final TrackedRow pendingRow = adapter.mLastCreated;
        pendingRow.setLayoutParams(
                new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final int resizedW = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        final int resizedH = View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY);
        assertThat(
                        recycler.prefetchStep(
                                mParent, 5, resizedW, resizedH, recycler.mNow + 5_000_000L, false))
                .isTrue();
        assertThat(pendingRow.mMeasures).isEqualTo(1);
        final TrackedRow resizedRow = (TrackedRow) recycler.getView(mParent, 5, resizedW, resizedH);
        assertThat(resizedRow).isSameAs(pendingRow);
        assertThat(resizedRow.mMeasures).isEqualTo(1);
        assertThat(resizedRow.getMeasuredWidth()).isEqualTo(200);
        assertThat(resizedRow.getMeasuredHeight()).isEqualTo(80);

        // 5. Rejected prepareWorkerOnly leaves zero zombie STAGE_S0_DONE slot.
        final StagedRows asyncAdapter = new StagedRows(20, true);
        recycler.setAdapter(asyncAdapter);
        recycler.setStagedPrepareExecutorForTest(command -> {
            throw new RejectedExecutionException("full");
        });
        assertThat(recycler.prepareWorkerOnly(1, SPEC_W, SPEC_H)).isFalse();
        assertThat(recycler.hasPendingPreparedJob(true)).isFalse();

        // 6. setPreparationCapacity() trims active jobs above the new limit.
        recycler.setStagedPrepareExecutorForTest(executor);
        recycler.setPreparationCapacity(6);
        for (int pos = 0; pos < 6; pos++) {
            assertThat(recycler.prepareWorkerOnly(pos, SPEC_W, SPEC_H)).isTrue();
        }
        recycler.setPreparationCapacity(4);
        while (!executor.mQueue.isEmpty()) {
            executor.runNextOnBackgroundThread();
        }
        // Only the first 4 jobs (0..3) survived; trimmed slots (4, 5) were cancelled.
        assertThat(asyncAdapter.mPreparedPositions).containsExactly(0, 1, 2, 3);

        // 7. SectionAdapter with a plain non-ItemContentAdapter child does not charge S0 cost.
        final SectionAdapter plainSections = new SectionAdapter(1, false);
        plainSections.insertSection(0, new LegacyRows(10));
        recycler.setAdapter(plainSections);
        assertThat(recycler.estimateRemainingPrepNanos(0))
                .isEqualTo(recycler.estimateUiPrepNanos(0));
    }

    private static final class ClockRecycler extends AdapterViewManager {
        private long mNow = 1_000_000L;
        private long mAutoStep = 10_000L;

        @Override
        long nanoTime() {
            mNow += mAutoStep;
            return mNow;
        }
    }

    private static final class ManualBackgroundExecutor implements Executor {
        private final ArrayDeque<Runnable> mQueue = new ArrayDeque<>();

        @Override
        public void execute(final Runnable command) {
            mQueue.addLast(command);
        }

        void runNextOnBackgroundThread() {
            final Runnable task = mQueue.removeFirst();
            final Thread worker = new Thread(task, "test-worker");
            worker.start();
            try {
                worker.join(5000L);
            } catch (final InterruptedException interrupted) {
                throw new AssertionError(interrupted);
            }
            assertThat(worker.isAlive()).isFalse();
        }
    }

    private static final class TrackedRow extends View implements RowLifecycle {
        private final List<String> mEvents = new ArrayList<>();
        private final Runnable mOnMeasure;
        private final Runnable mOnDraw;
        private int mMeasures;
        private int mDraws;
        private Object mBoundPrepared;

        TrackedRow(final Context context, final Runnable onMeasure, final Runnable onDraw) {
            super(context);
            mOnMeasure = onMeasure;
            mOnDraw = onDraw;
        }

        @Override
        protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
            mMeasures++;
            if (mOnMeasure != null) mOnMeasure.run();
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            mDraws++;
            if (mOnDraw != null) mOnDraw.run();
            super.onDraw(canvas);
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbind");
        }

        @Override
        public void onRowReleased() {
            mEvents.add("release");
        }
    }

    private static class StagedRows extends BaseAdapter implements StagedAdapter {
        private final int mCount;
        private final boolean mAsyncPrep;
        private final List<Integer> mPreparedPositions = new ArrayList<>();
        private int mCreates;
        private int mBinds;
        private int mPrepares;
        private TrackedRow mLastCreated;
        private Runnable mOnCreate;
        private Runnable mOnBind;
        private Runnable mOnMeasure;
        private Runnable mOnDraw;

        StagedRows(final int count, final boolean asyncPrep) {
            mCount = count;
            mAsyncPrep = asyncPrep;
        }

        void resetCounts() {
            mCreates = 0;
            mBinds = 0;
            mPrepares = 0;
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
        public boolean supportsAsyncPreparation() {
            return mAsyncPrep;
        }

        @Override
        public Object prepareItem(final int position) {
            mPrepares++;
            mPreparedPositions.add(position);
            return "prepared-" + position;
        }

        @NonNull
        @Override
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            mCreates++;
            if (mOnCreate != null) mOnCreate.run();
            final TrackedRow row = new TrackedRow(context, mOnMeasure, mOnDraw);
            row.setLayoutParams(new ViewGroup.LayoutParams(120, 48));
            mLastCreated = row;
            return row;
        }

        @Override
        public void bindView(
                final int position, @NonNull final View view, @NonNull final ViewGroup parent) {
            mBinds++;
            if (mOnBind != null) mOnBind.run();
            final TrackedRow row = (TrackedRow) view;
            row.mBoundPrepared = null;
            row.mEvents.add("bind " + position);
        }

        @Override
        public void bindView(
                final int position,
                @NonNull final View view,
                @NonNull final ViewGroup parent,
                final Object prepared) {
            mBinds++;
            if (mOnBind != null) mOnBind.run();
            final TrackedRow row = (TrackedRow) view;
            row.mBoundPrepared = prepared;
            row.mEvents.add("bind " + position);
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view =
                    convertView != null
                            ? convertView
                            : createView(parent.getContext(), parent, getItemViewType(position));
            bindView(position, view, parent);
            return view;
        }
    }

    private static final class LegacyRows extends BaseAdapter {
        private final int mCount;
        private int mBinds;

        LegacyRows(final int count) {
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBinds++;
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(120, 48));
            return view;
        }
    }

    private static final class NullCreateFactoryAdapter extends BaseAdapter
            implements TypedViewFactory {
        @Override
        public int getCount() {
            return 2;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @NonNull
        @Override
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            return null;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return new View(parent.getContext());
        }
    }

    private static final class CombinedStagedContentAdapter extends BaseAdapter
            implements StagedAdapter, ItemContentAdapter<String, String> {
        private final Executor mExecutor;
        private int mCreates;
        private int mPreparedBinds;
        private int mFallbackBinds;
        private TrackedRow mLastCreated;
        private Runnable mOnCreate;
        private Runnable mOnBind;

        CombinedStagedContentAdapter(final Executor executor) {
            mExecutor = executor;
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
            return position;
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return mExecutor;
        }

        @Override
        public String getItemPreparationKey(
                final int position, final int widthMeasureSpec, final int heightMeasureSpec) {
            return "key-" + position;
        }

        @Override
        public String prepareItemContent(
                final String input, final CancellationSignal cancellation) {
            return input.replace("key-", "content-");
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View convertView,
                final ViewGroup parent,
                final String content) {
            mPreparedBinds++;
            if (mOnBind != null) mOnBind.run();
            final View target =
                    convertView != null
                            ? convertView
                            : createView(parent.getContext(), parent, getItemViewType(position));
            target.setTag(content);
            return target;
        }

        @NonNull
        @Override
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            mCreates++;
            if (mOnCreate != null) mOnCreate.run();
            final TrackedRow row = new TrackedRow(context, null, null);
            row.setLayoutParams(new ViewGroup.LayoutParams(120, 48));
            mLastCreated = row;
            return row;
        }

        @Override
        public void bindView(
                final int position, @NonNull final View view, @NonNull final ViewGroup parent) {
            mFallbackBinds++;
            if (mOnBind != null) mOnBind.run();
            view.setTag("fallback-" + position);
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view =
                    convertView != null
                            ? convertView
                            : createView(parent.getContext(), parent, getItemViewType(position));
            bindView(position, view, parent);
            return view;
        }
    }
}
