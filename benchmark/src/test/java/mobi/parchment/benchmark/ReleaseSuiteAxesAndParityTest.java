// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class ReleaseSuiteAxesAndParityTest {
    @Test
    public void variableTextLengthProfileMaintainsParityAcrossWorkloads() {
        final ReleaseSuiteConfig.Workload[] workloads = {
            ReleaseSuiteConfig.Workload.DRAG_REVERSAL,
            ReleaseSuiteConfig.Workload.STICKY_HEADERS_MUTATION,
            ReleaseSuiteConfig.Workload.VARIABLE_HEIGHT_JUMP
        };
        for (final ReleaseSuiteConfig.Workload workload : workloads) {
            final List<BenchmarkRecord> pair =
                    ReleaseSuiteHarness.runCounterbalancedPair(
                            workload,
                            ReleaseSuiteConfig.ContentProfile.VARIABLE_TEXT,
                            ReleaseSuiteConfig.Direction.LTR,
                            1.0f,
                            ReleaseSuiteConfig.RunKind.WARM,
                            0);
            for (final BenchmarkRecord record : pair) {
                assertThat(record.mContentProfile).isEqualTo("variable-text");
                assertThat(record.mGeometryParity).isTrue();
                assertThat(record.mFocusParity).isTrue();
                assertThat(record.mAccessibilityParity).isTrue();
                assertThat(record.mSettled).isTrue();
                if (workload == ReleaseSuiteConfig.Workload.VARIABLE_HEIGHT_JUMP
                        && "parchment".equals(record.mEngine)) {
                    if (ReleaseSuiteCompat.supportsBoundedExtentRecovery()) {
                        assertThat((Integer) record.mCapabilities.get("badPrefixReads"))
                                .isGreaterThan(0);
                        assertThat((Integer) record.mCapabilities.get("staleForwardBinds"))
                                .as(
                                        "staleForwardBinds for variable-text/1.0x %s",
                                        record.mArtifactTrack)
                                .isLessThanOrEqualTo(20);
                    } else {
                        assertThat((Integer) record.mCapabilities.get("staleForwardBinds"))
                                .as(
                                        "staleForwardBinds for variable-text/1.0x %s",
                                        record.mArtifactTrack)
                                .isGreaterThan(100);
                    }
                }
            }
        }
    }

    @Test
    public void rtlLayoutDirectionMirrorsHorizontalGeometryAndNavigationOnSupportedTracks() {
        final ReleaseSuiteConfig.Workload[] workloads = {
            ReleaseSuiteConfig.Workload.DRAG_REVERSAL,
            ReleaseSuiteConfig.Workload.PAGED_RELEASE,
            ReleaseSuiteConfig.Workload.EDGE_STRETCH
        };
        for (final ReleaseSuiteConfig.Workload workload : workloads) {
            final List<BenchmarkRecord> pair =
                    ReleaseSuiteHarness.runCounterbalancedPair(
                            workload,
                            ReleaseSuiteConfig.ContentProfile.VARIABLE_TEXT,
                            ReleaseSuiteConfig.Direction.RTL,
                            1.0f,
                            ReleaseSuiteConfig.RunKind.WARM,
                            0);
            for (final BenchmarkRecord record : pair) {
                assertThat(record.mLayoutDirection).isEqualTo("rtl");
                final boolean rtlSupported =
                        "recycler".equals(record.mEngine)
                                || ReleaseSuiteCompat.supportsLogicalRtl();
                assertThat(record.mCapabilities.get("logicalRtlSupported")).isEqualTo(rtlSupported);
                if (rtlSupported) {
                    assertThat(record.mGeometryParity)
                            .as("RTL geometryParity %s/%s", record.mArtifactTrack, record.mWorkload)
                            .isTrue();
                    assertThat(record.mFocusParity).isTrue();
                    assertThat(record.mAccessibilityParity).isTrue();
                    assertThat(record.mSettled).isTrue();
                }
            }
        }
    }

    @Test
    public void largeFontScalesOnePointFiveAndTwoPointZeroPreserveParityAcrossHosts() {
        final float[] scales = {1.5f, 2.0f};
        for (final float scale : scales) {
            final List<BenchmarkRecord> pair =
                    ReleaseSuiteHarness.runCounterbalancedPair(
                            ReleaseSuiteConfig.Workload.DRAG_REVERSAL,
                            ReleaseSuiteConfig.ContentProfile.VARIABLE_TEXT,
                            ReleaseSuiteConfig.Direction.LTR,
                            scale,
                            ReleaseSuiteConfig.RunKind.WARM,
                            0);
            for (final BenchmarkRecord record : pair) {
                assertThat(record.mFontScale).isEqualTo((double) scale);
                assertThat(record.mGeometryParity).isTrue();
                assertThat(record.mFocusParity).isTrue();
                assertThat(record.mAccessibilityParity).isTrue();
                assertThat(record.mSettled).isTrue();
            }

            final List<BenchmarkRecord> variablePair =
                    ReleaseSuiteHarness.runCounterbalancedPair(
                            ReleaseSuiteConfig.Workload.VARIABLE_HEIGHT_JUMP,
                            ReleaseSuiteConfig.ContentProfile.VARIABLE_TEXT,
                            ReleaseSuiteConfig.Direction.LTR,
                            scale,
                            ReleaseSuiteConfig.RunKind.WARM,
                            0);
            for (final BenchmarkRecord record : variablePair) {
                assertThat(record.mFontScale).isEqualTo((double) scale);
                assertThat(record.mGeometryParity).isTrue();
                assertThat(record.mFocusParity).isTrue();
                assertThat(record.mAccessibilityParity).isTrue();
                assertThat(record.mSettled).isTrue();
                if ("parchment".equals(record.mEngine)) {
                    if (ReleaseSuiteCompat.supportsBoundedExtentRecovery()) {
                        assertThat((Integer) record.mCapabilities.get("badPrefixReads"))
                                .isGreaterThan(0);
                        assertThat((Integer) record.mCapabilities.get("staleForwardBinds"))
                                .as(
                                        "staleForwardBinds for variable-text/%.1fx %s",
                                        scale, record.mArtifactTrack)
                                .isLessThanOrEqualTo(20);
                    } else {
                        assertThat((Integer) record.mCapabilities.get("staleForwardBinds"))
                                .as(
                                        "staleForwardBinds for variable-text/%.1fx %s",
                                        scale, record.mArtifactTrack)
                                .isGreaterThan(100);
                    }
                }
            }
        }
    }
}
