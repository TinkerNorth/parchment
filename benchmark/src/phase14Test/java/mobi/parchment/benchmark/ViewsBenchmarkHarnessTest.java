// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Intent;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w1080dp-h1920dp-mdpi")
public final class ViewsBenchmarkHarnessTest {
    @Test
    @Config(sdk = 35)
    public void onlyToleratesTheDisplaysExactSixtyHertzRounding() {
        final float fixed = Math.nextUp(60f);
        assertThat(BenchmarkTelemetry.isTvRateAllowed(fixed, fixed)).isTrue();
        assertThat(BenchmarkTelemetry.isTvRateAllowed(fixed, 60f)).isFalse();
        assertThat(BenchmarkTelemetry.isTvRateAllowed(60.001f, 60.001f)).isFalse();
        assertThat(BenchmarkTelemetry.isTvRateAllowed(90f, 90f)).isFalse();
        assertThat(BenchmarkTelemetry.isTvRateAllowed(-4f, fixed)).isFalse();
    }

    @Test
    public void rejectsCrossedArmsUntrustedLogTokensAndMalformedExtras() {
        reject(valid().putExtra("arm", "deck"));
        reject(valid().putExtra("arm", "control"));
        reject(valid().putExtra("token", "ok\nBENCH32_RESULT spoof"));
        reject(valid().putExtra("token", "a".repeat(81)));
        reject(valid().putExtra("block", -1));
        reject(valid().putExtra("order_index", -1));
        reject(valid().putExtra("block", "2"));
        reject(valid().putExtra("order_index", 2.5f));
        reject(valid().putExtra("warmup", "not-boolean"));
        final Phase14AbBridge.TrialSpec trial =
                Phase14AbBridge.TrialSpec.fromIntent(valid().putExtra("warmup", true));
        assertThat(trial.mWarmup).isTrue();
        assertThat(trial.mOrderIndex).isZero();
        assertThat(trial.mBlock).isZero();
    }

    private static Intent valid() {
        return new Intent()
                .putExtra("scenario", "spatial-3d-coverflow")
                .putExtra("arm", "coverflow")
                .putExtra("token", "valid_token");
    }

    private static void reject(final Intent intent) {
        try {
            Phase14AbBridge.TrialSpec.fromIntent(intent);
            throw new AssertionError("Invalid extras accepted: " + intent.getExtras());
        } catch (final IllegalArgumentException rejected) {
            assertThat(rejected.getMessage()).isNotEmpty();
        }
    }

    @Test
    public void phaseWindowsUseOnlyValidSamplesInDisjointHalfOpenRanges() throws Exception {
        final Phase14FrameCollector collector = new Phase14FrameCollector();
        for (int i = 0; i < 10; i++) {
            collector.recordSample(
                    i, i * 1_000_000L, 5_000_000L, 0L, i * 100_000L, 0L, 0L, 0L, 0L, 0L, 0, i == 9);
        }
        final JSONObject result = new JSONObject().put("schemaVersion", 2);
        collector.writeWindowMetrics(result, 0, 10);
        assertThat(result.getDouble("layoutMeasureMsP99")).isEqualTo(0.8);
        collector.writeIntervalMetrics(result, "drag", new long[] {0, 6}, new long[] {3, 10}, 2);
        assertThat(result.getInt("dragFrameCount")).isEqualTo(5);
        assertThat(result.getDouble("dragTotalMsP50")).isEqualTo(6.0);
        assertThat(result.getDouble("dragTotalMsP95")).isEqualTo(8.0);
        assertThat(result.getDouble("dragTotalMsP99")).isEqualTo(8.0);
        collector.writeIntervalMetrics(result, "empty", new long[] {9}, new long[] {10}, 1);
        assertThat(result.getInt("emptyFrameCount")).isZero();
        assertThat(result.isNull("emptyTotalMsMax")).isTrue();
    }

    @Test
    public void coverFlowScrollFlingAndZOrder() throws Exception {
        final JSONObject result = run("spatial-3d-coverflow", "coverflow");
        assertThat(result.getInt("itemCount")).isEqualTo(120);
        assertThat(result.getInt("dragFrames")).isEqualTo(120);
        assertThat(result.getLong("scrollDistancePx")).isGreaterThan(120L * 18L);
        assertThat(result.getBoolean("flingSettled")).isTrue();
        assertThat(result.getBoolean("topZMatchesCenter")).isTrue();
        assertThat(result.getInt("saveLayerCount")).isZero();
        assertThat(result.getDouble("motionRefreshIncludingZSortUs")).isPositive();
        assertThat(result.has("zSortUs")).isFalse();
    }

    @Test
    public void peelDismissUndoReturnsToExactTopTenTimes() throws Exception {
        final JSONObject result = run("card-deck-peel-undo", "deck");
        assertThat(result.getInt("cycleCount")).isEqualTo(10);
        assertThat(result.getInt("dismissCount")).isEqualTo(10);
        assertThat(result.getInt("undoCount")).isEqualTo(10);
        assertThat(result.getInt("dragFrames")).isEqualTo(380);
        assertThat(result.getInt("topIndex")).isZero();
        assertThat(result.getDouble("residualOffsetPx")).isZero();
        assertThat(result.getDouble("undoSettleMsP95")).isPositive();
        assertThat(result.getDouble("snapBackSettleMsP95")).isPositive();
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xxhdpi")
    public void densePhoneUsesDpDimensionsAndFixedPixelReflow() throws Exception {
        final JSONObject cover = run("spatial-3d-coverflow", "coverflow");
        assertThat(cover.getInt("viewportWidthPx")).isEqualTo(1080);
        assertThat(cover.getLong("scrollDistancePx")).isGreaterThan(120L * 54L);
        final JSONObject phone = run("m3-carousel-centered-hero", "phone-outline");
        assertThat(phone.getInt("preferredCardWidthPx")).isEqualTo(780);
        assertThat(phone.getInt("cardCornerRadiusPx")).isEqualTo(48);
        for (final String arm : new String[] {"masonry", "justified"}) {
            final JSONObject grid = run("masonry-justified-10k", arm);
            assertThat(grid.getInt("scrollDistancePx")).isEqualTo(180 * 54);
            assertThat(grid.getInt("reflowCount")).isEqualTo(2);
        }
    }

    @Test
    @Config(sdk = 31)
    public void unsupportedAgslArmIsInvalidInsteadOfSilentlyTimingTheFallback() throws Exception {
        final JSONObject result =
                Phase14AbHarnessTest.runTrial(
                        "m3-carousel-centered-hero",
                        "phone-agsl",
                        "unsupported",
                        0,
                        0,
                        "BENCH32_RESULT ",
                        800);
        assertThat(result.getBoolean("agslMaskActive")).isFalse();
        assertThat(result.getInt("shaderInstanceCount")).isZero();
        assertThat(result.getBoolean("scenarioValid")).isFalse();
        assertThat(result.getString("validationDetail")).contains("mask unavailable");
    }

    @Test
    public void centeredHeroCoversBothWidthsAndMaskRequests() throws Exception {
        for (final String arm :
                new String[] {"phone-outline", "phone-agsl", "tv-outline", "tv-agsl"}) {
            final JSONObject result = run("m3-carousel-centered-hero", arm);
            assertThat(result.getInt("preferredCardWidthPx"))
                    .isEqualTo(arm.startsWith("tv-") ? 340 : 260);
            assertThat(result.getInt("dragFrames")).isEqualTo(96);
            assertThat(result.getInt("cardCornerRadiusPx")).isEqualTo(16);
            assertThat(result.getBoolean("agslMaskEnabled")).isEqualTo(arm.endsWith("-agsl"));
            assertThat(result.getBoolean("agslMaskActive")).isEqualTo(arm.endsWith("-agsl"));
            assertThat(result.getInt("shaderInstanceCount"))
                    .isEqualTo(arm.endsWith("-agsl") ? 1 : 0);
            assertThat(result.getBoolean("symmetricPreviews")).isTrue();
            assertThat(result.getBoolean("flingSettled")).isTrue();
            assertThat(result.getLong("scrollDistancePx")).isGreaterThan(96L * 18L);
            assertThat(result.getInt("focalErrorPx")).isLessThanOrEqualTo(2);
        }
    }

    @Test
    public void bothSpatialGridsSurviveReflowAndIncrementalAppend() throws Exception {
        for (final String arm : new String[] {"masonry", "justified"}) {
            final JSONObject result = run("masonry-justified-10k", arm);
            assertThat(result.getInt("scrollFrames")).isEqualTo(180);
            assertThat(result.getLong("scrollDistancePx")).isEqualTo(180L * 18L);
            assertThat(result.getInt("reflowCount")).isEqualTo(2);
            assertThat(result.getInt("anchorDriftPx")).isLessThanOrEqualTo(2);
            assertThat(result.getInt("unchangedTileLayouts")).isZero();
            assertThat(result.getInt("itemCount")).isEqualTo(11000);
        }
    }

    @Test
    @Config(qualifiers = "w1920dp-h1080dp-land-television-mdpi-dpad")
    public void listRetainsFocusOnRepeatAndPageDown() throws Exception {
        verifyTv("list");
    }

    @Test
    @Config(qualifiers = "w1920dp-h1080dp-land-television-mdpi-dpad")
    public void gridRetainsFocusOnRepeatAndPageDown() throws Exception {
        verifyTv("grid");
    }

    @Test
    @Config(qualifiers = "w1920dp-h1080dp-land-television-mdpi-dpad")
    public void carouselRetainsFocusOnRepeatAndPageDown() throws Exception {
        verifyTv("carousel");
    }

    @Test
    @Config(qualifiers = "w1920dp-h1080dp-land-television-mdpi-dpad")
    public void shelvesRetainsFocusOnRepeatAndPageDown() throws Exception {
        verifyTv("shelves");
    }

    private static void verifyTv(final String arm) throws Exception {
        final JSONObject result = run("tv-10ft-dpad-traversal", arm);
        assertThat(result.getInt("repeatCount")).isEqualTo(100);
        assertThat(result.getInt("focusMoves")).isEqualTo(50);
        assertThat(result.getInt("lastRepeatedIndex")).isEqualTo("grid".equals(arm) ? 150 : 50);
        assertThat(result.getString("inputMode")).isEqualTo("dpad");
        assertThat(result.getDouble("keyEventToFocusSettleMsP95")).isPositive();
        assertThat(result.getInt("focusLossCount")).isZero();
        assertThat(result.getInt("beyondBoundsRemeasureCount")).isPositive();
        if (arm.equals("list") || arm.equals("shelves")) {
            assertThat(result.getInt("saveLayerCount")).isZero();
        }
        assertThat(result.getBoolean("pageAdvanced")).isTrue();
        assertThat(result.getInt("pivotErrorPx")).isLessThanOrEqualTo(2);
        assertThat(result.getInt("restoreCount")).isEqualTo(arm.equals("shelves") ? 5 : 0);
    }

    private static JSONObject run(final String scenario, final String arm) throws Exception {
        final String token = "tok-views-" + arm;
        final JSONObject result =
                Phase14AbHarnessTest.runTrial(scenario, arm, token, 4, 1, "BENCH32_RESULT ", 4500);
        assertThat(result.getInt("schemaVersion")).isEqualTo(2);
        assertThat(result.getString("trialId")).isEqualTo(token);
        assertThat(result.getString("scenario")).isEqualTo(scenario);
        assertThat(result.getString("arm")).isEqualTo(arm);
        assertThat(result.getString("engine")).isEqualTo("views");
        assertThat(result.getString("artifactTrack")).isEqualTo("candidate");
        assertThat(result.getString("environment")).isEqualTo("host-jvm");
        assertThat(result.getInt("block")).isEqualTo(4);
        assertThat(result.getInt("orderIndex")).isEqualTo(1);
        assertThat(result.getBoolean("warmup")).isFalse();
        assertThat(result.getBoolean("scenarioValid")).as(result.toString()).isTrue();
        assertThat(result.getInt("frameCount")).isZero();
        assertThat(result.isNull("allocatedBytesPerFrame")).isTrue();
        assertThat(result.has("layoutMeasureMsP99")).isTrue();
        assertThat(result.isNull("layoutMeasureMsP99")).isTrue();
        assertThat(result.isNull("totalMsP95")).isTrue();
        assertThat(result.isNull("pssKb")).isTrue();
        int active = 0;
        for (final ShadowLog.LogItem item : ShadowLog.getLogsForTag("ParchmentBench")) {
            if (("BENCH32_ACTIVE " + token).equals(item.msg)) {
                active++;
            }
        }
        assertThat(active).isOne();
        return result;
    }
}
