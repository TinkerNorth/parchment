// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.benchmark.generated.Phase14BenchCardFactory;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowLog;

@RunWith(RobolectricTestRunner.class)
public final class Phase14AbHarnessTest {
    @Test
    public void compiledFactoryMatchesLayoutInflaterStructureIdsAndDimensions() {
        final Context context = RuntimeEnvironment.getApplication();
        final FrameLayout parent = new FrameLayout(context);

        final Phase14CompiledLayoutScenario.ParityResult parity =
                Phase14CompiledLayoutScenario.verifyStructuralParity(context, parent, 1080);

        assertThat(parity.mMatched).as("mismatch=%s", parity.mDetail).isTrue();
        assertThat(parity.mInflatedViewCount)
                .isEqualTo(Phase14CompiledLayoutScenario.EXPECTED_CARD_VIEW_COUNT);
        assertThat(parity.mCompiledViewCount)
                .isEqualTo(Phase14CompiledLayoutScenario.EXPECTED_CARD_VIEW_COUNT);

        final View inflated =
                LayoutInflater.from(context).inflate(R.layout.phase14_bench_card, parent, false);
        final View compiled = Phase14BenchCardFactory.INSTANCE.createView(context, parent, 0);

        final int[] expectedIds = {
            R.id.phase14_card_header,
            R.id.phase14_card_icon,
            R.id.phase14_card_spacer,
            R.id.phase14_card_title,
            R.id.phase14_card_body,
            R.id.phase14_card_footer,
            R.id.phase14_card_meta,
            R.id.phase14_card_badge
        };
        for (final int id : expectedIds) {
            final View a = inflated.findViewById(id);
            final View b = compiled.findViewById(id);
            assertThat(a).isNotNull();
            assertThat(b).isNotNull();
            assertThat(b.getClass()).isEqualTo(a.getClass());
            if (a instanceof TextView && b instanceof TextView) {
                assertThat(((TextView) b).getText().toString())
                        .isEqualTo(((TextView) a).getText().toString());
            }
        }
    }

    @Test
    public void compiledLayoutScenarioEmitsValidJsonSchemaForControlAndTreatment()
            throws Exception {
        for (final String arm :
                new String[] {Phase14AbBridge.ARM_CONTROL, Phase14AbBridge.ARM_TREATMENT}) {
            final String token = "tok-compiled-" + arm;
            final JSONObject result =
                    runActivityScenario(
                            Phase14AbBridge.SCENARIO_COMPILED_LAYOUT_FACTORY, arm, token, 2, 1);

            assertThat(result.getInt("schemaVersion")).isEqualTo(Phase14AbBridge.SCHEMA_VERSION);
            assertThat(result.getString("scenario"))
                    .isEqualTo(Phase14AbBridge.SCENARIO_COMPILED_LAYOUT_FACTORY);
            assertThat(result.getString("arm")).isEqualTo(arm);
            assertThat(result.getString("trialId")).isEqualTo(token);
            assertThat(result.getInt("block")).isEqualTo(2);
            assertThat(result.getInt("orderIndex")).isEqualTo(1);
            assertThat(result.getBoolean("warmup")).isFalse();
            assertThat(result.getString("artifactTrack")).isEqualTo(BuildConfig.ARTIFACT_TRACK);
            assertThat(result.getString("environment")).isEqualTo(BenchmarkTelemetry.ENV_HOST_JVM);
            assertThat(result.getBoolean("scenarioValid"))
                    .as("detail=%s", result.getString("validationDetail"))
                    .isTrue();
            assertThat(result.getBoolean("compiledFactoryEnabled"))
                    .isEqualTo(Phase14AbBridge.ARM_TREATMENT.equals(arm));
            assertThat(result.getBoolean("structuralParity")).isTrue();
            assertThat(result.getInt("cardViewCount"))
                    .isEqualTo(Phase14CompiledLayoutScenario.EXPECTED_CARD_VIEW_COUNT);
            assertThat(result.getInt("inflateBatchCount")).isEqualTo(200);
            assertThat(result.getDouble("inflateWallUsPerCard")).isGreaterThan(0.0);
            assertThat(result.getInt("createViewCount")).isGreaterThanOrEqualTo(40);
            assertThat(result.getLong("scrollDistancePx")).isGreaterThan(0L);
            assertThat(result.has("frameCount")).isTrue();
        }
    }

    @Test
    public void downsampledBlurScenarioEmitsValidSchemaOnHostJvm() throws Exception {
        final JSONObject result =
                runActivityScenario(
                        Phase14AbBridge.SCENARIO_DOWNSAMPLED_BLUR,
                        Phase14AbBridge.ARM_CONTROL,
                        "tok-blur-control",
                        0,
                        0);
        assertThat(result.getString("scenario"))
                .isEqualTo(Phase14AbBridge.SCENARIO_DOWNSAMPLED_BLUR);
        assertThat(result.getBoolean("scenarioValid")).isTrue();
        assertThat(result.getDouble("downsampledScale")).isEqualTo(1.0);
        assertThat(result.getLong("scrollDistancePx")).isGreaterThan(0L);
    }

    @Test
    public void frameCollectorComputesPhasePercentilesOverrunsAndBurstSlices() throws Exception {
        final Phase14FrameCollector collector = new Phase14FrameCollector();
        final long deadlineNs = 8_333_333L;
        // Outside window (before)
        collector.recordSample(
                500L,
                12_000_000L,
                deadlineNs,
                100_000L,
                200_000L,
                300_000L,
                400_000L,
                500_000L,
                600_000L,
                1_100_000L,
                1);

        // First-draw frame inside window MUST be excluded from percentiles, overruns, and burst
        // slices, while still counted in firstDrawFrames.
        collector.recordSample(
                1_500L,
                50_000_000L,
                deadlineNs,
                9_000_000L,
                9_000_000L,
                9_000_000L,
                9_000_000L,
                9_000_000L,
                9_000_000L,
                9_000_000L,
                5,
                true);

        // 10 frames inside [1000..10000], frames 9 and 10 overrun deadline
        for (int i = 1; i <= 10; i++) {
            final long vsync = i * 1_000L;
            final long total = i <= 8 ? i * 1_000_000L : (9 + (i - 8)) * 1_000_000L;
            collector.recordSample(
                    vsync,
                    total,
                    deadlineNs,
                    i * 100_000L,
                    i * 200_000L,
                    i * 300_000L,
                    i * 150_000L,
                    i * 250_000L,
                    i * 400_000L,
                    i * 450_000L,
                    i == 10 ? 2 : 0);
        }

        final JSONObject out = new JSONObject();
        collector.writeWindowMetrics(out, 1_000L, 10_000L);
        assertThat(out.getInt("frameCount")).isEqualTo(10);
        assertThat(out.getInt("firstDrawFrames")).isEqualTo(1);
        assertThat(out.getInt("overrunCount")).isEqualTo(2);
        assertThat(out.getDouble("missedDeadlineFraction")).isEqualTo(0.2);
        assertThat(out.getInt("droppedFrames")).isEqualTo(2);
        assertThat(out.getDouble("totalMsP50")).isEqualTo(5.0);
        assertThat(out.getDouble("totalMsP95")).isEqualTo(11.0);
        assertThat(out.getDouble("totalMsMax")).isEqualTo(11.0);
        assertThat(out.getDouble("drawMsP50")).isEqualTo(1.5);
        assertThat(out.getDouble("gpuMsP50")).isEqualTo(2.0);
        assertThat(out.getDouble("renderThreadMsP50")).isEqualTo(2.25);

        final long[] burstStarts = new long[] {1_000L, 8_000L};
        final long[] burstEnds = new long[] {4_000L, 10_000L};
        collector.writeBurstSliceMetrics(out, burstStarts, burstEnds, 2, 2);
        // Burst 0 takes vsync 1000 (1ms) and 2000 (2ms); Burst 1 takes 8000 (8ms) and 9000 (10ms)
        assertThat(out.getInt("burstFirst6FrameCount")).isEqualTo(4);
        assertThat(out.getInt("burstFirst6Overruns")).isEqualTo(1);
        assertThat(out.getDouble("burstFirst6FramesP50Ms")).isEqualTo(2.0);
        assertThat(out.getDouble("burstFirst6FramesMaxMs")).isEqualTo(10.0);
    }

    @Test
    public void trialSpecRejectsInvalidScenarioArmTokenAndOrderIndex() {
        assertThatThrownBy(() ->
                        new Phase14AbBridge.TrialSpec(
                                "unknown-scenario", "control", "tok", 0, 0, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported Phase 14 scenario");

        assertThatThrownBy(() ->
                        new Phase14AbBridge.TrialSpec(
                                Phase14AbBridge.SCENARIO_TOUCH_PREDICTION,
                                "baseline",
                                "tok",
                                0,
                                0,
                                false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported Phase 14 arm");

        assertThatThrownBy(() ->
                        new Phase14AbBridge.TrialSpec(
                                Phase14AbBridge.SCENARIO_TOUCH_PREDICTION,
                                "control",
                                "",
                                0,
                                0,
                                false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("token");

        assertThatThrownBy(() ->
                        new Phase14AbBridge.TrialSpec(
                                Phase14AbBridge.SCENARIO_TOUCH_PREDICTION,
                                "treatment",
                                "tok",
                                0,
                                -1,
                                false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("order_index");

        final Bundle badBundle = new Bundle();
        badBundle.putString("scenario", Phase14AbBridge.SCENARIO_TOUCH_PREDICTION);
        badBundle.putString("arm", "control");
        badBundle.putString("token", "tok");
        badBundle.putString("block", "not-an-int");
        assertThatThrownBy(() -> Phase14AbBridge.TrialSpec.fromBundle(badBundle))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("block");
    }

    @Test
    public void trialIdsUseTheSamePublicGrammarForLegacyViewsAndInstrumentation() {
        final Intent intent = new Intent();
        intent.putExtra("arm", "control");
        intent.putExtra("scenario", Phase14AbBridge.SCENARIO_TOUCH_PREDICTION);
        for (final String invalid :
                new String[] {null, "", " ", "a:b", "a\tb", "a\rb", "a\nb", "é", "A".repeat(81)}) {
            intent.putExtra("token", invalid);
            assertThatThrownBy(() -> Phase14AbBridge.TrialSpec.fromIntent(intent))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("token");
            assertThatThrownBy(() -> Phase14AbBridge.TrialSpec.fromBundle(intent.getExtras()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("token");
        }
    }

    @Test
    public void malformedTrialIdsNeverAppearInFailureOutput() {
        final Intent intent =
                new Intent(RuntimeEnvironment.getApplication(), Phase14AbActivity.class);
        intent.putExtra("scenario", "untrusted-input");
        intent.putExtra("token", "private detail");
        assertLaunchRejected(intent, "Rejected benchmark trial ID");
    }

    @Test
    public void invalidLaunchIntentLogsFailedAndFinishesCleanly() {
        final String token = "tok-invalid-intent";
        final Intent intent =
                new Intent(RuntimeEnvironment.getApplication(), Phase14AbActivity.class);
        intent.putExtra("scenario", "nonexistent-scenario");
        intent.putExtra("arm", "control");
        intent.putExtra("token", token);
        assertLaunchRejected(intent, "FAILED " + token + " setup");
    }

    private static void assertLaunchRejected(final Intent intent, final String expected) {
        ShadowLog.clear();
        final ActivityController<Phase14AbActivity> controller =
                Robolectric.buildActivity(Phase14AbActivity.class, intent).create();
        try {
            assertThat(controller.get().isFinishing()).isTrue();
            assertThat(controller.get().session()).isNull();
            assertThat(ShadowLog.getLogsForTag(Phase14AbBridge.TAG))
                    .singleElement()
                    .satisfies(item -> {
                        assertThat(item.msg).isEqualTo(expected);
                        assertThat(item.throwable).isNull();
                    });
        } finally {
            controller.destroy();
        }
    }

    @Test
    public void hwcParallaxScenarioEmitsActiveBeforeResultAndRecordsDispatchDrawCount()
            throws Exception {
        final String token = "tok-parallax-control";
        final JSONObject result =
                runActivityScenario(
                        Phase14AbBridge.SCENARIO_HWC_PARALLAX_PLANE,
                        Phase14AbBridge.ARM_CONTROL,
                        token,
                        0,
                        0);
        assertThat(result.getBoolean("scenarioValid"))
                .as("detail=%s", result.getString("validationDetail"))
                .isTrue();
        assertThat(result.has("backgroundDispatchDrawCount")).isTrue();
        assertThat(result.getInt("backgroundDispatchDrawCount")).isGreaterThanOrEqualTo(0);
        assertThat(result.getLong("scrollDistancePx")).isGreaterThan(0L);

        int activeIdx = -1;
        int resultIdx = -1;
        final var logs = ShadowLog.getLogsForTag(Phase14AbBridge.TAG);
        for (int i = 0; i < logs.size(); i++) {
            final String msg = logs.get(i).msg;
            if (msg == null) {
                continue;
            }
            if (msg.equals(Phase14AbBridge.ACTIVE_PREFIX + token)) {
                activeIdx = i;
            } else if (msg.startsWith(Phase14AbBridge.RESULT_PREFIX + token + " ")) {
                resultIdx = i;
            }
        }
        assertThat(activeIdx).isGreaterThanOrEqualTo(0);
        assertThat(resultIdx).isGreaterThan(activeIdx);
    }

    @Test
    public void agslBothArmsReportRequestedMaskRadiusTravelAndSettledFling() throws Exception {
        for (final String arm : new String[] {"control", "treatment"}) {
            final JSONObject result =
                    runActivityScenario(
                            Phase14AbBridge.SCENARIO_AGSL_CAROUSEL_MASK,
                            arm,
                            "tok-agsl-" + arm,
                            1,
                            0);
            assertThat(result.getBoolean("scenarioValid")).isTrue();
            assertThat(result.getBoolean("agslMaskEnabled")).isEqualTo("treatment".equals(arm));
            assertThat(result.getBoolean("agslMaskActive")).isEqualTo("treatment".equals(arm));
            assertThat(result.getDouble("cardCornerRadiusPx")).isEqualTo(24.0);
            assertThat(result.getBoolean("flingSettled")).isTrue();
            assertThat(result.getLong("scrollDistancePx")).isPositive();
        }
    }

    @Test
    public void flingLayerCacheBothArmsScrollAndReleaseLayersAfterSettling() throws Exception {
        for (final String arm : new String[] {"control", "treatment"}) {
            final JSONObject result =
                    runActivityScenario(
                            Phase14AbBridge.SCENARIO_FLING_LAYER_CACHE,
                            arm,
                            "tok-layers-" + arm,
                            1,
                            0);
            assertThat(result.getBoolean("scenarioValid"))
                    .as(result.getString("validationDetail"))
                    .isTrue();
            assertThat(result.getBoolean("flingLayerCachingEnabled"))
                    .isEqualTo("treatment".equals(arm));
            assertThat(result.getInt("postSettleCachedLayers")).isZero();
            // The host uses a software canvas, even when the cache is requested.
            assertThat(result.getInt("peakCachedLayers")).isZero();
            assertThat(result.getLong("scrollDistancePx")).isPositive();
        }
    }

    @Test
    @org.robolectric.annotation.Config(qualifiers = "w360dp-h780dp")
    public void adpfStopsFrameLoopForInjectorAndRemovesTreatmentSinkEvenWhenAborted()
            throws Exception {
        for (final String arm : new String[] {"control", "treatment"}) {
            final Intent intent =
                    new Intent(RuntimeEnvironment.getApplication(), Phase14AbActivity.class)
                            .putExtra("scenario", Phase14AbBridge.SCENARIO_ADPF_WORKLOAD_HINTS)
                            .putExtra("arm", arm)
                            .putExtra("token", "tok-adpf-" + arm);
            final ActivityController<Phase14AbActivity> controller =
                    Robolectric.buildActivity(Phase14AbActivity.class, intent).setup();
            final Phase14AbBridge.Session session =
                    (Phase14AbBridge.Session) controller.get().session();
            final ViewGroup content = controller.get().findViewById(android.R.id.content);
            final ViewGroup root = (ViewGroup) content.getChildAt(0);
            final Phase14GraphicsScenarios.ControllableListView list =
                    (Phase14GraphicsScenarios.ControllableListView) root.getChildAt(0);
            try {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
                session.rethrowIfFailed();
                assertThat(session.awaitInputReady(0, TimeUnit.MILLISECONDS)).isTrue();
                assertThat(session.isMeasuring()).isFalse();
                assertThat(session.awaitDone(0, TimeUnit.MILLISECONDS)).isFalse();
                assertThat(list.getAdapter().getCount()).isEqualTo(300);
                if ("treatment".equals(arm)) {
                    assertThat(list.getWorkloadHintSink()).isInstanceOf(AdpfWorkloadHintSink.class);
                } else {
                    assertThat(list.getWorkloadHintSink()).isNull();
                }
            } finally {
                controller.destroy();
            }
            assertThat(list.getWorkloadHintSink()).isNull();
            assertThat(session.awaitDone(0, TimeUnit.MILLISECONDS)).isTrue();
        }
    }

    private static JSONObject runActivityScenario(
            final String scenario,
            final String arm,
            final String token,
            final int block,
            final int orderIndex)
            throws Exception {
        return runTrial(
                scenario, arm, token, block, orderIndex, Phase14AbBridge.RESULT_PREFIX, 480);
    }

    static JSONObject runTrial(
            final String scenario,
            final String arm,
            final String token,
            final int block,
            final int orderIndex,
            final String prefix,
            final int frameLimit)
            throws Exception {
        ShadowLog.clear();
        final Intent intent =
                new Intent(RuntimeEnvironment.getApplication(), Phase14AbActivity.class);
        intent.putExtra("scenario", scenario);
        intent.putExtra("arm", arm);
        intent.putExtra("token", token);
        intent.putExtra("block", block);
        intent.putExtra("order_index", orderIndex);
        intent.putExtra("warmup", false);

        final ActivityController<Phase14AbActivity> controller =
                Robolectric.buildActivity(Phase14AbActivity.class, intent).setup();
        final String marker = prefix + token + " ";
        String matchedPayload = null;
        try {
            for (int step = 0; step < frameLimit; step++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
                for (final ShadowLog.LogItem item : ShadowLog.getLogsForTag(Phase14AbBridge.TAG)) {
                    if (item.msg != null && item.msg.startsWith(marker)) {
                        matchedPayload = item.msg.substring(marker.length());
                        break;
                    }
                    if (item.msg != null && item.msg.startsWith("FAILED " + token)) {
                        throw new AssertionError("Scenario failed: " + item.msg, item.throwable);
                    }
                }
                if (matchedPayload != null) {
                    break;
                }
            }
        } finally {
            controller.destroy();
        }
        assertThat(matchedPayload).as("Missing %s for %s/%s", prefix, scenario, arm).isNotNull();
        return new JSONObject(matchedPayload);
    }
}
