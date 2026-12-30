// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.os.Looper;
import android.os.PowerManager;
import java.time.Duration;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowLog;

@RunWith(RobolectricTestRunner.class)
public final class ReleaseSuiteTelemetryTest {
    @Test
    public void environmentClassifierSeparatesHostJvmEmulatorAndPhysicalHardware() {
        final String robolectricEnv =
                BenchmarkTelemetry.classifyEnvironment(
                        "robolectric",
                        "robolectric",
                        "robolectric",
                        "robolectric",
                        "OpenJDK 64-Bit");
        assertThat(robolectricEnv).isEqualTo(BenchmarkTelemetry.ENV_HOST_JVM);

        final String jvmEnv =
                BenchmarkTelemetry.classifyEnvironment(
                        "google/shiba/shiba",
                        "Pixel 8",
                        "shiba",
                        "shiba",
                        "OpenJDK 64-Bit Server VM");
        assertThat(jvmEnv).isEqualTo(BenchmarkTelemetry.ENV_HOST_JVM);

        final String emulatorEnv =
                BenchmarkTelemetry.classifyEnvironment(
                        "google/sdk_gphone64_arm64/emu64a:15/AE3A",
                        "sdk_gphone64_arm64",
                        "ranchu",
                        "sdk_gphone64_arm64",
                        "Dalvik");
        assertThat(emulatorEnv).isEqualTo(BenchmarkTelemetry.ENV_EMULATOR);

        final String hardwareEnv =
                BenchmarkTelemetry.classifyEnvironment(
                        "google/shiba/shiba:15/AP3A", "Pixel 8", "shiba", "shiba", "ART");
        assertThat(hardwareEnv).isEqualTo(BenchmarkTelemetry.ENV_PHYSICAL_HARDWARE);
    }

    @Test
    public void thermalStatusNamesCoverEveryPlatformConstant() {
        assertThat(BenchmarkTelemetry.thermalStatusName(PowerManager.THERMAL_STATUS_NONE))
                .isEqualTo("NONE");
        assertThat(BenchmarkTelemetry.thermalStatusName(PowerManager.THERMAL_STATUS_LIGHT))
                .isEqualTo("LIGHT");
        assertThat(BenchmarkTelemetry.thermalStatusName(PowerManager.THERMAL_STATUS_MODERATE))
                .isEqualTo("MODERATE");
        assertThat(BenchmarkTelemetry.thermalStatusName(PowerManager.THERMAL_STATUS_SEVERE))
                .isEqualTo("SEVERE");
        assertThat(BenchmarkTelemetry.thermalStatusName(PowerManager.THERMAL_STATUS_CRITICAL))
                .isEqualTo("CRITICAL");
        assertThat(BenchmarkTelemetry.thermalStatusName(PowerManager.THERMAL_STATUS_EMERGENCY))
                .isEqualTo("EMERGENCY");
        assertThat(BenchmarkTelemetry.thermalStatusName(PowerManager.THERMAL_STATUS_SHUTDOWN))
                .isEqualTo("SHUTDOWN");
    }

    @Test
    public void hostJvmRecordLeavesAndroidOnlyHardwareMetricsExplicitlyNull() throws Exception {
        final ReleaseSuiteConfig config =
                ReleaseSuiteConfig.builder(
                                ReleaseSuiteConfig.Workload.DRAG_REVERSAL,
                                ReleaseSuiteConfig.Engine.PARCHMENT)
                        .runKind(ReleaseSuiteConfig.RunKind.WARM)
                        .iteration(0)
                        .orderIndex(0)
                        .build();
        final BenchmarkRecord record = ReleaseSuiteHarness.runCase(config);
        final JSONObject json = record.toJson();

        assertThat(json.getString("environment")).isEqualTo("host-jvm");
        assertThat(json.isNull("p50Ms")).isTrue();
        assertThat(json.isNull("p95Ms")).isTrue();
        assertThat(json.isNull("p99Ms")).isTrue();
        assertThat(json.isNull("overrunCount")).isTrue();
        assertThat(json.isNull("droppedFrames")).isTrue();
        assertThat(json.isNull("refreshRateHz")).isTrue();
        assertThat(json.isNull("animationScale")).isTrue();
        assertThat(json.isNull("thermalStatus")).isTrue();
        assertThat(json.isNull("pssKb")).isTrue();
        assertThat(json.isNull("allocations")).isTrue();
        assertThat(json.isNull("allocatedBytes")).isFalse();
        assertThat(json.getLong("allocatedBytes")).isGreaterThanOrEqualTo(0L);

        assertThat(json.isNull("hostStepP50Ms")).isFalse();
        assertThat(json.isNull("hostStepP95Ms")).isFalse();
        assertThat(json.isNull("hostStepP99Ms")).isFalse();
        assertThat(json.isNull("hostElapsedMs")).isFalse();
        assertThat(json.getBoolean("geometryParity")).isTrue();
        assertThat(json.getBoolean("focusParity")).isTrue();
        assertThat(json.getBoolean("accessibilityParity")).isTrue();
        assertThat(json.getBoolean("settled")).isTrue();
    }

    @Test
    public void stepTimerComputesMonotonicPercentiles() {
        final BenchmarkTelemetry.StepTimer timer = new BenchmarkTelemetry.StepTimer();
        timer.record(1_000_000L);
        timer.record(5_000_000L);
        timer.record(2_000_000L);
        timer.record(4_000_000L);
        timer.record(3_000_000L);
        assertThat(timer.count()).isEqualTo(5);
        assertThat(timer.p50Ms()).isEqualTo(3.0);
        assertThat(timer.p95Ms()).isEqualTo(5.0);
        assertThat(timer.p99Ms()).isEqualTo(5.0);
    }

    @Test
    public void benchmarkActivitySuiteModeStepsResizeFlingAndPagerAsynchronously()
            throws Exception {
        final String[] engines = {"parchment", "recycler"};
        final String[] workloads = {"resize-lane-boundary", "fling-snap", "paged-release"};
        for (final String workload : workloads) {
            for (final String engine : engines) {
                final JSONObject found = runActivitySuiteTrial(engine, workload);
                assertThat(found).as("SUITE_RESULT for %s/%s", engine, workload).isNotNull();
                assertThat(found.getString("environment")).isEqualTo("host-jvm");
                assertThat(found.getString("workload")).isEqualTo(workload);
                assertThat(found.getBoolean("geometryParity"))
                        .as("geometryParity for %s/%s", engine, workload)
                        .isTrue();
                assertThat(found.getBoolean("accessibilityParity"))
                        .as("accessibilityParity for %s/%s", engine, workload)
                        .isTrue();
                assertThat(found.getBoolean("settled"))
                        .as("settled for %s/%s", engine, workload)
                        .isTrue();
                assertThat(found.isNull("p50Ms")).isTrue();
                assertThat(found.isNull("pssKb")).isTrue();
                assertThat(found.isNull("animationScale")).isTrue();
                if ("resize-lane-boundary".equals(workload)) {
                    assertThat(found.getInt("scrollDistancePx")).isZero();
                    final boolean expectedFocus =
                            "recycler".equals(engine) || ReleaseSuiteCompat.supportsAdaptiveLanes();
                    assertThat(found.getBoolean("focusParity")).isEqualTo(expectedFocus);
                } else if ("fling-snap".equals(workload)) {
                    assertThat(found.getBoolean("focusParity")).isTrue();
                    assertThat(found.getInt("scrollDistancePx"))
                            .isGreaterThanOrEqualTo(SuiteFixtures.CARD_WIDTH_PX);
                } else {
                    assertThat(found.getBoolean("focusParity")).isTrue();
                    assertThat(found.getInt("scrollDistancePx"))
                            .isGreaterThanOrEqualTo(SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX * 2);
                }
            }
        }
    }

    @Test
    public void scrollSetupRejectsMissingOrMalformedTrialIdsBeforeStartingProbes() {
        final Intent request =
                new Intent(RuntimeEnvironment.getApplication(), BenchmarkActivity.class)
                        .putExtra("engine", "parchment")
                        .putExtra("workload", "jump")
                        .putExtra("phase_probe", true);
        assertRejected(request, "Rejected benchmark trial ID");
        assertRejected(
                request.putExtra("token", "private\nRESULT forged {}"),
                "Rejected benchmark trial ID");
    }

    @Test
    public void scrollSetupRejectsUnknownEnginesAndPairedArmsWithoutEchoingArguments() {
        final Intent request =
                new Intent(RuntimeEnvironment.getApplication(), BenchmarkActivity.class)
                        .putExtra("token", "input.1")
                        .putExtra("workload", "steady");
        assertRejected(request.putExtra("engine", "private-engine"), "FAILED input.1 setup");
        assertRejected(
                request.putExtra("engine", "parchment").putExtra("paired_arm", "private-arm"),
                "FAILED input.1 setup");
    }

    @Test
    public void benchmarkActivitySuiteModeLogsFailedAndDestroysCleanlyOnInvalidWorkload() {
        assertRejected(
                suiteRequest("parchment", "unknown-workload", "suite-invalid"),
                "FAILED suite-invalid setup");
    }

    @Test
    public void suiteModeRejectsPrivateInputsWithoutLoggingTheirValuesOrExceptions() {
        assertRejected(
                suiteRequest("parchment", "fling-snap", "private\rSUITE_RESULT forged {}"),
                "Rejected benchmark trial ID");
        assertRejected(
                suiteRequest("parchment", "fling-snap", "public-id")
                        .putExtra("motion_mode", "private-motion-mode"),
                "FAILED public-id setup");
    }

    private static void assertRejected(final Intent intent, final String message) {
        ShadowLog.clear();
        final ActivityController<BenchmarkActivity> controller =
                Robolectric.buildActivity(BenchmarkActivity.class, intent).create();
        try {
            assertThat(controller.get().isFinishing()).isTrue();
            assertThat(ShadowLog.getLogsForTag("ParchmentBench"))
                    .singleElement()
                    .satisfies(item -> {
                        assertThat(item.msg).isEqualTo(message);
                        assertThat(item.throwable).isNull();
                    });
        } finally {
            controller.destroy();
        }
    }

    private static Intent suiteRequest(
            final String engine, final String workload, final String trialId) {
        final Intent intent =
                new Intent(RuntimeEnvironment.getApplication(), BenchmarkActivity.class);
        intent.putExtra("suite_mode", true);
        intent.putExtra("engine", engine);
        intent.putExtra("workload", workload);
        intent.putExtra("content_profile", "fixed");
        intent.putExtra("layout_direction", "ltr");
        intent.putExtra("font_scale", 1.0f);
        intent.putExtra("run_kind", "warm");
        intent.putExtra("iteration", 0);
        intent.putExtra("order_index", 0);
        intent.putExtra("token", trialId);
        return intent;
    }

    private static JSONObject runActivitySuiteTrial(final String engine, final String workload)
            throws Exception {
        final String trialId = "suite-" + engine + "-" + workload;
        final Intent intent = suiteRequest(engine, workload, trialId);
        ShadowLog.clear();
        final ActivityController<BenchmarkActivity> controller =
                Robolectric.buildActivity(BenchmarkActivity.class, intent).setup().visible();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));
        controller.destroy();
        final String marker = "SUITE_RESULT " + trialId + " ";
        for (final ShadowLog.LogItem item : ShadowLog.getLogsForTag("ParchmentBench")) {
            if (item.msg.startsWith(marker)) {
                return new JSONObject(item.msg.substring(marker.length()));
            }
            if (item.throwable != null) {
                throw new AssertionError(item.msg, item.throwable);
            }
        }
        return null;
    }
}
