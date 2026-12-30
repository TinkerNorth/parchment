// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public final class WorkingRangeMathTest {

    @Test
    public void finiteForwardReverseAndThermalScalingComputeExactBounds() {
        final WorkingRangeMath.Bounds bounds = new WorkingRangeMath.Bounds();
        final int[] scratch = new int[4];

        // 100 items, viewport 1000, avg item 200 -> 5 items/screen.
        WorkingRangeMath.computeBounds(
                WorkingRangeSpec.DEFAULT,
                ThermalPolicyMachine.TIER_NOMINAL,
                10,
                14,
                100,
                1000,
                200,
                1,
                30,
                34,
                false,
                scratch,
                bounds);
        assertThat(bounds.mVisibleFirst).isEqualTo(10);
        assertThat(bounds.mVisibleLast).isEqualTo(14);
        assertThat(bounds.mDisplayFirst).isEqualTo(15);
        assertThat(bounds.mDisplayLast).isEqualTo(19);
        assertThat(bounds.mPreloadFirst).isEqualTo(15);
        assertThat(bounds.mPreloadLast).isEqualTo(27);
        assertThat(bounds.mTrailingFirst).isEqualTo(8);
        assertThat(bounds.mTrailingLast).isEqualTo(9);
        assertThat(bounds.mLandingFirst).isEqualTo(30);
        assertThat(bounds.mLandingLast).isEqualTo(34);
        assertThat(bounds.containsVisible(12)).isTrue();
        assertThat(bounds.containsTier(20, WorkingRangeMath.TIER_PRELOAD)).isTrue();
        assertThat(bounds.containsTier(20, WorkingRangeMath.TIER_DISPLAY)).isFalse();
        assertThat(bounds.containsLanding(32)).isTrue();
        assertThat(bounds.containsAnyWorkingPosition(8)).isTrue();
        assertThat(bounds.containsAnyWorkingPosition(7)).isFalse();

        // MODERATE clamps preload to 1.0 screen (5 items) and display to 0.5 screen (3 items).
        WorkingRangeMath.computeBounds(
                WorkingRangeSpec.DEFAULT,
                ThermalPolicyMachine.TIER_MODERATE,
                10,
                14,
                100,
                1000,
                200,
                1,
                30,
                34,
                false,
                scratch,
                bounds);
        assertThat(bounds.mPreloadFirst).isEqualTo(15);
        assertThat(bounds.mPreloadLast).isEqualTo(19);
        assertThat(bounds.mDisplayFirst).isEqualTo(15);
        assertThat(bounds.mDisplayLast).isEqualTo(17);

        // SEVERE clears speculative tiers and landing while preserving visible range.
        WorkingRangeMath.computeBounds(
                WorkingRangeSpec.DEFAULT,
                ThermalPolicyMachine.TIER_SEVERE,
                10,
                14,
                100,
                1000,
                200,
                1,
                30,
                34,
                false,
                scratch,
                bounds);
        assertThat(bounds.mVisibleFirst).isEqualTo(10);
        assertThat(bounds.mVisibleLast).isEqualTo(14);
        assertThat(bounds.mPreloadFirst).isEqualTo(WorkingRangeMath.EMPTY);
        assertThat(bounds.mDisplayFirst).isEqualTo(WorkingRangeMath.EMPTY);
        assertThat(bounds.mTrailingFirst).isEqualTo(WorkingRangeMath.EMPTY);
        assertThat(bounds.mLandingFirst).isEqualTo(WorkingRangeMath.EMPTY);
    }

    @Test
    public void everySmallVisibleIntervalMatchesAnItemWalkInBothDirections() {
        final WorkingRangeMath.Bounds bounds = new WorkingRangeMath.Bounds();
        final int[] scratch = new int[4];
        for (int count = 1; count <= 8; count++) {
            for (int first = 0; first < count; first++) {
                for (int last = 0; last < count; last++) {
                    for (int direction = -1; direction <= 1; direction++) {
                        for (final boolean circular : new boolean[] {false, true}) {
                            WorkingRangeMath.computeBounds(
                                    WorkingRangeSpec.DEFAULT,
                                    ThermalPolicyMachine.TIER_NOMINAL,
                                    first,
                                    last,
                                    count,
                                    2,
                                    1,
                                    direction,
                                    -1,
                                    -1,
                                    circular,
                                    scratch,
                                    bounds);
                            if (!circular && last < first) {
                                assertThat(bounds.isEmpty()).isTrue();
                                continue;
                            }
                            final int step = direction < 0 ? -1 : 1;
                            assertThat(
                                            new int[] {
                                                bounds.mPreloadFirst,
                                                bounds.mPreloadLast,
                                                bounds.mPreloadWrapFirst,
                                                bounds.mPreloadWrapLast
                                            })
                                    .containsExactly(walk(first, last, count, step, circular, 5));
                            assertThat(
                                            new int[] {
                                                bounds.mDisplayFirst,
                                                bounds.mDisplayLast,
                                                bounds.mDisplayWrapFirst,
                                                bounds.mDisplayWrapLast
                                            })
                                    .containsExactly(walk(first, last, count, step, circular, 2));
                            assertThat(
                                            new int[] {
                                                bounds.mTrailingFirst,
                                                bounds.mTrailingLast,
                                                bounds.mTrailingWrapFirst,
                                                bounds.mTrailingWrapLast
                                            })
                                    .containsExactly(walk(first, last, count, -step, circular, 1));
                        }
                    }
                }
            }
        }
    }

    private static int[] walk(
            final int first,
            final int last,
            final int count,
            final int step,
            final boolean circular,
            final int horizon) {
        final int[] result = {-1, -1, -1, -1};
        int position = step > 0 ? last : first;
        int segment = 0;
        for (int i = 0; i < horizon; i++) {
            position += step;
            if (position < 0 || position >= count) {
                if (!circular) break;
                if (i != 0) segment = 2;
                position = step > 0 ? 0 : count - 1;
            }
            if (position == (step > 0 ? first : last)) break;
            if (result[segment] < 0) {
                result[segment] = position;
                result[segment + 1] = position;
            } else {
                result[segment + (step > 0 ? 1 : 0)] = position;
            }
        }
        return result;
    }

    @Test
    public void wrappedGapAtMaximumAdapterSizeStopsBeforeEitherVisibleEdge() {
        final WorkingRangeMath.Bounds bounds = new WorkingRangeMath.Bounds();
        final int[] scratch = new int[4];
        final int count = Integer.MAX_VALUE;
        for (final int direction : new int[] {-1, 1}) {
            WorkingRangeMath.computeBounds(
                    WorkingRangeSpec.DEFAULT,
                    ThermalPolicyMachine.TIER_NOMINAL,
                    count - 2,
                    count - 5,
                    count,
                    count,
                    1,
                    direction,
                    count - 1,
                    0,
                    true,
                    scratch,
                    bounds);
            assertThat(bounds.mPreloadFirst).isEqualTo(count - 4);
            assertThat(bounds.mPreloadLast).isEqualTo(count - 3);
            assertThat(bounds.mDisplayFirst).isEqualTo(count - 4);
            assertThat(bounds.mDisplayLast).isEqualTo(count - 3);
            assertThat(bounds.mTrailingFirst).isEqualTo(count - 4);
            assertThat(bounds.mTrailingLast).isEqualTo(count - 3);
            assertThat(bounds.mPreloadWrapFirst).isEqualTo(WorkingRangeMath.EMPTY);
            assertThat(bounds.mLandingFirst).isEqualTo(count - 1);
            assertThat(bounds.mLandingWrapLast).isZero();
        }
    }

    @Test
    public void circularSeamWrappingAndTwoSegmentDiffEmitExactDeltaEvents() {
        final WorkingRangeMath.Bounds bounds = new WorkingRangeMath.Bounds();
        final int[] scratch = new int[4];

        // 20 items, 2 items/screen -> display=2, preload=5, trailing=1.
        // Forward near end seam: visible [17..18] -> preload primary [19..19] + wrap [0..3].
        WorkingRangeMath.computeBounds(
                WorkingRangeSpec.DEFAULT,
                ThermalPolicyMachine.TIER_NOMINAL,
                17,
                18,
                20,
                400,
                200,
                1,
                -1,
                -1,
                true,
                scratch,
                bounds);
        assertThat(bounds.mPreloadFirst).isEqualTo(19);
        assertThat(bounds.mPreloadLast).isEqualTo(19);
        assertThat(bounds.mPreloadWrapFirst).isEqualTo(0);
        assertThat(bounds.mPreloadWrapLast).isEqualTo(3);
        assertThat(bounds.containsTier(19, WorkingRangeMath.TIER_PRELOAD)).isTrue();
        assertThat(bounds.containsTier(2, WorkingRangeMath.TIER_PRELOAD)).isTrue();

        final WorkingRangeMath.Bounds next = new WorkingRangeMath.Bounds();
        // Advance to [18..19] -> preload becomes [0..4] (no wrap segment).
        WorkingRangeMath.computeBounds(
                WorkingRangeSpec.DEFAULT,
                ThermalPolicyMachine.TIER_NOMINAL,
                18,
                19,
                20,
                400,
                200,
                1,
                -1,
                -1,
                true,
                scratch,
                next);

        final RecordingDiffConsumer exits = new RecordingDiffConsumer(-1);
        WorkingRangeMath.dispatchTierDiff(
                exits,
                WorkingRangeMath.TIER_PRELOAD,
                bounds.mPreloadFirst,
                bounds.mPreloadLast,
                bounds.mPreloadWrapFirst,
                bounds.mPreloadWrapLast,
                next.mPreloadFirst,
                next.mPreloadLast,
                next.mPreloadWrapFirst,
                next.mPreloadWrapLast,
                false);
        assertThat(exits.mEvents).containsExactly("EXIT:19");

        final RecordingDiffConsumer enters = new RecordingDiffConsumer(-1);
        WorkingRangeMath.dispatchTierDiff(
                enters,
                WorkingRangeMath.TIER_PRELOAD,
                next.mPreloadFirst,
                next.mPreloadLast,
                next.mPreloadWrapFirst,
                next.mPreloadWrapLast,
                bounds.mPreloadFirst,
                bounds.mPreloadLast,
                bounds.mPreloadWrapFirst,
                bounds.mPreloadWrapLast,
                true);
        assertThat(enters.mEvents).containsExactly("ENTER:4");

        // Early abort stops diff traversal immediately.
        final RecordingDiffConsumer aborting = new RecordingDiffConsumer(2);
        final boolean completed =
                WorkingRangeMath.dispatchTierDiff(
                        aborting,
                        WorkingRangeMath.TIER_PRELOAD,
                        0,
                        10,
                        WorkingRangeMath.EMPTY,
                        WorkingRangeMath.EMPTY,
                        WorkingRangeMath.EMPTY,
                        WorkingRangeMath.EMPTY,
                        WorkingRangeMath.EMPTY,
                        WorkingRangeMath.EMPTY,
                        true);
        assertThat(completed).isFalse();
        assertThat(aborting.mEvents).containsExactly("ENTER:0", "ENTER:1");
    }

    @Test
    public void inclusiveDiffAtMaximumPositionStopsWithoutOverflow() {
        final RecordingDiffConsumer consumer = new RecordingDiffConsumer(2);
        assertThat(
                        WorkingRangeMath.dispatchTierDiff(
                                consumer,
                                WorkingRangeMath.TIER_TRAILING,
                                Integer.MAX_VALUE,
                                Integer.MAX_VALUE,
                                -1,
                                -1,
                                -1,
                                -1,
                                -1,
                                -1,
                                true))
                .isTrue();
        assertThat(consumer.mEvents).containsExactly("ENTER:" + Integer.MAX_VALUE);
    }

    private static final class RecordingDiffConsumer implements WorkingRangeMath.DiffConsumer {
        final List<String> mEvents = new ArrayList<>();
        private final int mAbortAfter;

        RecordingDiffConsumer(final int abortAfter) {
            mAbortAfter = abortAfter;
        }

        @Override
        public boolean onPosition(final int position, final int tier, final boolean entering) {
            mEvents.add((entering ? "ENTER:" : "EXIT:") + position);
            return mAbortAfter < 0 || mEvents.size() < mAbortAfter;
        }
    }
}
