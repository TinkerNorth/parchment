// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
public final class ReleaseSuiteWorkloadsTest {
    @Test
    public void dragReversalMatchesTravelAndParityAcrossEnginesAndAlternatesOrder() {
        final List<BenchmarkRecord> iter0 =
                ReleaseSuiteHarness.runCounterbalancedPair(
                        ReleaseSuiteConfig.Workload.DRAG_REVERSAL,
                        ReleaseSuiteConfig.ContentProfile.FIXED,
                        ReleaseSuiteConfig.Direction.LTR,
                        1.0f,
                        ReleaseSuiteConfig.RunKind.WARM,
                        0);
        final List<BenchmarkRecord> iter1 =
                ReleaseSuiteHarness.runCounterbalancedPair(
                        ReleaseSuiteConfig.Workload.DRAG_REVERSAL,
                        ReleaseSuiteConfig.ContentProfile.FIXED,
                        ReleaseSuiteConfig.Direction.LTR,
                        1.0f,
                        ReleaseSuiteConfig.RunKind.WARM,
                        1);
        assertThat(iter0.get(0).mEngine).isEqualTo("parchment");
        assertThat(iter0.get(1).mEngine).isEqualTo("recycler");
        assertThat(iter1.get(0).mEngine).isEqualTo("recycler");
        assertThat(iter1.get(1).mEngine).isEqualTo("parchment");
        for (final BenchmarkRecord record : iter0) {
            assertCleanParity(record);
            assertThat(record.mScrollDistancePx).isEqualTo(192);
        }
        for (final BenchmarkRecord record : iter1) {
            assertCleanParity(record);
            assertThat(record.mScrollDistancePx).isEqualTo(192);
        }
    }

    @Test
    public void flingSnapSettlesOnItemBoundaryWithParityForBothEngines() {
        for (final ReleaseSuiteConfig.RunKind runKind : ReleaseSuiteConfig.RunKind.values()) {
            final List<BenchmarkRecord> pair =
                    ReleaseSuiteHarness.runCounterbalancedPair(
                            ReleaseSuiteConfig.Workload.FLING_SNAP,
                            ReleaseSuiteConfig.ContentProfile.FIXED,
                            ReleaseSuiteConfig.Direction.LTR,
                            1.0f,
                            runKind,
                            0);
            for (final BenchmarkRecord record : pair) {
                assertCleanParity(record);
                assertThat(record.mScrollDistancePx)
                        .isGreaterThanOrEqualTo(SuiteFixtures.CARD_WIDTH_PX);
            }
        }
    }

    @Test
    public void edgeStretchEngagesStretchOnSupportedHostsAndKeepsOffsetPinned() {
        final List<BenchmarkRecord> pair =
                ReleaseSuiteHarness.runCounterbalancedPair(
                        ReleaseSuiteConfig.Workload.EDGE_STRETCH,
                        ReleaseSuiteConfig.ContentProfile.FIXED,
                        ReleaseSuiteConfig.Direction.LTR,
                        1.0f,
                        ReleaseSuiteConfig.RunKind.WARM,
                        0);
        for (final BenchmarkRecord record : pair) {
            assertCleanParity(record);
            assertThat(record.mScrollDistancePx).isZero();
            final boolean supported =
                    Boolean.TRUE.equals(record.mCapabilities.get("edgeStretchSupported"));
            if ("recycler".equals(record.mEngine) || ReleaseSuiteCompat.supportsEdgeStretch()) {
                assertThat(supported).isTrue();
                assertThat((Integer) record.mCapabilities.get("edgePullCount")).isPositive();
                assertThat((Integer) record.mCapabilities.get("edgeReleaseCount")).isPositive();
            } else {
                assertThat(supported).isFalse();
            }
        }
    }

    @Test
    public void edgeStretchTracksFirstNonzeroPullAfterWarmupEvenWhenEffectsAreReused() {
        final Context context = RuntimeEnvironment.getApplication();
        final EdgeStretchTracker tracker = new EdgeStretchTracker();
        final EdgeEffect start = tracker.createEffect(context, true);
        final EdgeEffect end = tracker.createEffect(context, false);
        start.onPull(0.1f);
        assertThat(tracker.pullCount()).isEqualTo(1);
        assertThat(tracker.firstPullAtStart()).isTrue();

        tracker.resetCounts();
        start.onPull(0f);
        end.onPull(0.2f);
        start.onPull(0.1f);
        assertThat(tracker.pullCount()).isEqualTo(2);
        assertThat(tracker.firstPullAtStart()).isFalse();
    }

    @Test
    @Config(sdk = 35)
    public void edgeStretchCountsEachDelegatedPullOnce() {
        final EdgeStretchTracker tracker = new EdgeStretchTracker();
        final EdgeEffect edge = tracker.createEffect(RuntimeEnvironment.getApplication(), true);
        edge.onPullDistance(0.1f, 0.5f);
        assertThat(tracker.pullCount()).isEqualTo(1);
        edge.onPull(0.1f, 0.5f);
        assertThat(tracker.pullCount()).isEqualTo(2);
    }

    @Test
    public void pagedReleaseLandsAndReturnsCleanlyOnExactPageBoundaries() {
        final List<BenchmarkRecord> pair =
                ReleaseSuiteHarness.runCounterbalancedPair(
                        ReleaseSuiteConfig.Workload.PAGED_RELEASE,
                        ReleaseSuiteConfig.ContentProfile.FIXED,
                        ReleaseSuiteConfig.Direction.LTR,
                        1.0f,
                        ReleaseSuiteConfig.RunKind.WARM,
                        0);
        for (final BenchmarkRecord record : pair) {
            assertCleanParity(record);
            assertThat(record.mCapabilities.get("pageAfterForwardOffsetPx"))
                    .isEqualTo(SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX);
            assertThat(record.mCapabilities.get("pageAfterReturnOffsetPx")).isEqualTo(0);
        }
    }

    @Test
    public void parallaxContinuousAndSceneHandoffVerifyPairedBackgroundParity() {
        final ReleaseSuiteConfig.Workload[] workloads = {
            ReleaseSuiteConfig.Workload.PARALLAX_CONTINUOUS,
            ReleaseSuiteConfig.Workload.SCENE_HANDOFF
        };
        for (final ReleaseSuiteConfig.Workload workload : workloads) {
            final List<BenchmarkRecord> pair =
                    ReleaseSuiteHarness.runCounterbalancedPair(
                            workload,
                            ReleaseSuiteConfig.ContentProfile.FIXED,
                            ReleaseSuiteConfig.Direction.LTR,
                            1.0f,
                            ReleaseSuiteConfig.RunKind.WARM,
                            0);
            for (final BenchmarkRecord record : pair) {
                assertCleanParity(record);
                assertThat((Integer) record.mCapabilities.get("backgroundTransitions"))
                        .isGreaterThanOrEqualTo(2);
            }
        }
    }

    @Test
    public void resizeLaneBoundaryCrossesLaneThresholdCleanlyWithAnchorAndFocusParity() {
        final List<BenchmarkRecord> pair =
                ReleaseSuiteHarness.runCounterbalancedPair(
                        ReleaseSuiteConfig.Workload.RESIZE_LANE_BOUNDARY,
                        ReleaseSuiteConfig.ContentProfile.FIXED,
                        ReleaseSuiteConfig.Direction.LTR,
                        1.0f,
                        ReleaseSuiteConfig.RunKind.WARM,
                        0);
        assertResizePairParity(pair);
    }

    @Test
    @Config(qualifiers = "420dpi")
    public void resizeLaneBoundaryPassesAtPixel8Density420Dpi() {
        final List<BenchmarkRecord> pair =
                ReleaseSuiteHarness.runCounterbalancedPair(
                        ReleaseSuiteConfig.Workload.RESIZE_LANE_BOUNDARY,
                        ReleaseSuiteConfig.ContentProfile.FIXED,
                        ReleaseSuiteConfig.Direction.LTR,
                        1.0f,
                        ReleaseSuiteConfig.RunKind.WARM,
                        0);
        assertResizePairParity(pair);
        for (final BenchmarkRecord record : pair) {
            assertThat(record.mCapabilities.get("narrowWidthPx")).isEqualTo(1092);
            assertThat(record.mCapabilities.get("wideWidthPx")).isEqualTo(1093);
        }
    }

    @Test
    public void stickyHeadersWithLiveMutationPreserveHeadingSemanticsAndPinning() {
        final List<BenchmarkRecord> pair =
                ReleaseSuiteHarness.runCounterbalancedPair(
                        ReleaseSuiteConfig.Workload.STICKY_HEADERS_MUTATION,
                        ReleaseSuiteConfig.ContentProfile.FIXED,
                        ReleaseSuiteConfig.Direction.LTR,
                        1.0f,
                        ReleaseSuiteConfig.RunKind.WARM,
                        0);
        for (final BenchmarkRecord record : pair) {
            assertCleanParity(record);
            assertThat(record.mCapabilities.get("sectionOnePinnedBeforeMutation")).isEqualTo(true);
            assertThat(record.mCapabilities.get("sectionOneBodyBeforeMutation")).isEqualTo(true);
            assertThat(record.mCapabilities.get("insertedVisibleInHost")).isEqualTo(true);
            assertThat(record.mCapabilities.get("sectionOneHeaderUpdated")).isEqualTo(true);
            assertThat(record.mCapabilities.get("removedGoneFromHost")).isEqualTo(true);
            assertThat(record.mCapabilities.get("sectionTwoPinned")).isEqualTo(true);
            assertThat(record.mCapabilities.get("sectionTwoBodyVisible")).isEqualTo(true);
        }
    }

    @Test
    public void nestedCarouselsRetainIndependentHorizontalOffsetsAcrossOuterRecycling() {
        for (final ReleaseSuiteConfig.RunKind runKind : ReleaseSuiteConfig.RunKind.values()) {
            final List<BenchmarkRecord> pair =
                    ReleaseSuiteHarness.runCounterbalancedPair(
                            ReleaseSuiteConfig.Workload.NESTED_CAROUSELS,
                            ReleaseSuiteConfig.ContentProfile.FIXED,
                            ReleaseSuiteConfig.Direction.LTR,
                            1.0f,
                            runKind,
                            0);
            for (final BenchmarkRecord record : pair) {
                assertCleanParity(record);
                assertThat(record.mCapabilities.get("shelfZeroRetainedOffsetPx")).isEqualTo(320);
                assertThat(record.mCapabilities.get("shelfOneRetainedOffsetPx")).isEqualTo(512);
                assertThat(record.mCapabilities.get("shelfSixReachedOffsetPx")).isEqualTo(256);
                assertThat(record.mScrollDistancePx).isGreaterThan(2000);
            }
        }
    }

    @Test
    public void shelfReleaseChecksTheBoundKeyEvenIfTheViewTagIsStale() {
        final Context context = RuntimeEnvironment.getApplication();
        final FrameLayout container = new FrameLayout(context);
        final TrackedViews.TrackedListView outer =
                SuiteFixtures.inflateTrackedList(context, container, R.layout.suite_vertical_list);
        final TrackedViews.TrackedListView shelf =
                SuiteFixtures.inflateTrackedList(context, outer, R.layout.suite_horizontal_list);
        final ShelfBridge bridge = ReleaseSuiteCompat.createShelfBridge();
        bridge.bind(0L, shelf, new Cards.PlatformAdapter(new Cards(false)));
        outer.setAdapter(
                new ArrayAdapter<String>(context, 0, new String[] {"shelf"}) {
                    @Override
                    public View getView(
                            final int position, final View recycled, final ViewGroup parent) {
                        return shelf;
                    }
                });
        container.addView(outer);
        SuiteFixtures.measureAndLayout(container, 320, Cards.BREADTH);
        shelf.setTag(1);
        assertThat(bridge.release(1L, shelf)).isFalse();
        assertThat(bridge.release(0L, shelf)).isTrue();
    }

    @Test
    public void variableHeightJumpRecoversFromStaleExtentContradictionWithExactOracleParity() {
        final List<BenchmarkRecord> pair =
                ReleaseSuiteHarness.runCounterbalancedPair(
                        ReleaseSuiteConfig.Workload.VARIABLE_HEIGHT_JUMP,
                        ReleaseSuiteConfig.ContentProfile.FIXED,
                        ReleaseSuiteConfig.Direction.LTR,
                        1.0f,
                        ReleaseSuiteConfig.RunKind.COLD,
                        0);
        for (final BenchmarkRecord record : pair) {
            assertCleanParity(record);
            assertThat(record.mScrollDistancePx).isEqualTo(VariableExtentSpec.JUMP_DISTANCE_PX * 6);
            assertThat(record.mCapabilities.get("staleWrongRow")).isEqualTo(980);
            if ("parchment".equals(record.mEngine)) {
                assertThat(record.mCapabilities.get("usesMetadataIndex")).isEqualTo(true);
                if (ReleaseSuiteCompat.supportsBoundedExtentRecovery()) {
                    assertThat((Integer) record.mCapabilities.get("badPrefixReads"))
                            .isGreaterThan(0);
                    assertThat((Integer) record.mCapabilities.get("staleForwardBinds"))
                            .isLessThanOrEqualTo(20);
                    assertThat((Integer) record.mCapabilities.get("staleReverseBinds"))
                            .isLessThanOrEqualTo(20);
                    assertThat((Integer) record.mCapabilities.get("repairedForwardBinds"))
                            .isLessThanOrEqualTo(20);
                } else {
                    assertThat((Integer) record.mCapabilities.get("staleForwardBinds"))
                            .isGreaterThan(100);
                }
            } else {
                assertThat(record.mCapabilities.get("usesMetadataIndex")).isEqualTo(false);
                assertThat(record.mCapabilities.get("metadataReads")).isEqualTo(0);
            }
        }
    }

    private static void assertResizePairParity(final List<BenchmarkRecord> pair) {
        for (final BenchmarkRecord record : pair) {
            assertThat(record.mGeometryParity)
                    .as(
                            "geometryParity for %s/%s caps=%s",
                            record.mArtifactTrack, record.mWorkload, record.mCapabilities)
                    .isTrue();
            assertThat(record.mAccessibilityParity)
                    .as(
                            "accessibilityParity for %s/%s caps=%s",
                            record.mArtifactTrack, record.mWorkload, record.mCapabilities)
                    .isTrue();
            assertThat(record.mSettled)
                    .as(
                            "settled for %s/%s caps=%s",
                            record.mArtifactTrack, record.mWorkload, record.mCapabilities)
                    .isTrue();
            assertThat(record.mScrollDistancePx).isZero();
            assertThat(record.mCapabilities.get("resizeTransitions")).isEqualTo(4);
            final int narrowPx = (Integer) record.mCapabilities.get("narrowWidthPx");
            final int widePx = (Integer) record.mCapabilities.get("wideWidthPx");
            assertThat(widePx - narrowPx).isEqualTo(1);
            final boolean expectsInPlaceFocus =
                    "recycler".equals(record.mEngine) || ReleaseSuiteCompat.supportsAdaptiveLanes();
            assertThat(record.mFocusParity)
                    .as(
                            "focusParity for %s/%s caps=%s",
                            record.mArtifactTrack, record.mWorkload, record.mCapabilities)
                    .isEqualTo(expectsInPlaceFocus);
            assertThat(record.mCapabilities.get("focusPreservedAcrossResize"))
                    .isEqualTo(expectsInPlaceFocus);
            if (expectsInPlaceFocus) {
                assertThat(record.mCapabilities.get("hostRecreations")).isEqualTo(0);
            } else {
                assertThat(record.mCapabilities.get("hostRecreations")).isEqualTo(4);
            }
        }
    }

    private static void assertCleanParity(final BenchmarkRecord record) {
        assertThat(record.mGeometryParity)
                .as(
                        "geometryParity for %s/%s caps=%s",
                        record.mArtifactTrack, record.mWorkload, record.mCapabilities)
                .isTrue();
        assertThat(record.mFocusParity)
                .as(
                        "focusParity for %s/%s caps=%s",
                        record.mArtifactTrack, record.mWorkload, record.mCapabilities)
                .isTrue();
        assertThat(record.mAccessibilityParity)
                .as(
                        "accessibilityParity for %s/%s caps=%s",
                        record.mArtifactTrack, record.mWorkload, record.mCapabilities)
                .isTrue();
        assertThat(record.mSettled)
                .as(
                        "settled for %s/%s caps=%s",
                        record.mArtifactTrack, record.mWorkload, record.mCapabilities)
                .isTrue();
    }
}
