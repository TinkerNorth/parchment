// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import mobi.parchment.widget.adapterview.SharedTestViews.FakeThermalSource;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "mdpi")
public final class WorkingRangeDisplayListWarmupApi30Test extends WorkingRangePrefetchTestSupport {

    @Test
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
}
