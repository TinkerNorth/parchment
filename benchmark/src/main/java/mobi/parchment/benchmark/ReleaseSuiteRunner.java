// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.widget.FrameLayout;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

final class ReleaseSuiteRunner {
    private static final int MAX_SESSION_FRAMES = 4096;

    private ReleaseSuiteRunner() {}

    static SuiteSession createSession(
            final Context themedContext,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        switch (config.mWorkload) {
            case DRAG_REVERSAL:
                return MotionWorkloads.createDragReversal(
                        themedContext, container, config, counters);
            case FLING_SNAP:
                return MotionWorkloads.createFlingSnap(themedContext, container, config, counters);
            case EDGE_STRETCH:
                return MotionWorkloads.createEdgeStretch(
                        themedContext, container, config, counters);
            case PAGED_RELEASE:
                return MotionWorkloads.createPagedRelease(
                        themedContext, container, config, counters);
            case PARALLAX_CONTINUOUS:
                return ParallaxWorkloads.createParallaxContinuous(
                        themedContext, container, config, counters);
            case SCENE_HANDOFF:
                return ParallaxWorkloads.createSceneHandoff(
                        themedContext, container, config, counters);
            case RESIZE_LANE_BOUNDARY:
                return AdaptiveAndSectionWorkloads.createResizeLaneBoundary(
                        themedContext, container, config, counters);
            case STICKY_HEADERS_MUTATION:
                return AdaptiveAndSectionWorkloads.createStickyHeadersMutation(
                        themedContext, container, config, counters);
            case NESTED_CAROUSELS:
                return NestedAndVariableWorkloads.createNestedCarousels(
                        themedContext, container, config, counters);
            case VARIABLE_HEIGHT_JUMP:
                return NestedAndVariableWorkloads.createVariableHeightJump(
                        themedContext, container, config, counters);
            default:
                throw new IllegalArgumentException("Unhandled workload: " + config.mWorkload);
        }
    }

    static BenchmarkRecord run(
            final Context baseContext,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteFixtures.FrameDriver driver,
            final FrameSamples frameSamples,
            final long frameStartNs,
            final long frameEndNs) {
        final Context themedContext =
                SuiteFixtures.configuredContext(baseContext, config.mDirection, config.mFontScale);
        final SuiteCounters counters = new SuiteCounters();
        final BenchmarkTelemetry.StepTimer stepTimer = new BenchmarkTelemetry.StepTimer();
        final String environment = BenchmarkTelemetry.detectEnvironment();
        final SuiteSession session = createSession(themedContext, container, config, counters);
        session.prepare();

        boolean measuringStarted = false;
        Long allocatedBefore = null;
        long measureStartNs = 0L;
        long lastMeasuredEndNs = 0L;
        int framesExecuted = 0;

        while (framesExecuted < MAX_SESSION_FRAMES) {
            final Long preStepAllocated =
                    measuringStarted ? null : BenchmarkTelemetry.currentAllocatedBytes(environment);
            final long stepStartNs = System.nanoTime();
            final boolean more = session.step();
            if (more) {
                driver.advanceFrameMillis(SuiteFixtures.FRAME_MS);
            }
            final long stepEndNs = System.nanoTime();
            final boolean nowMeasuring = session.isMeasuring();
            if (!measuringStarted && nowMeasuring) {
                measuringStarted = true;
                allocatedBefore = preStepAllocated;
                measureStartNs = stepStartNs;
            }
            if (nowMeasuring) {
                stepTimer.record(stepEndNs - stepStartNs);
                lastMeasuredEndNs = stepEndNs;
            }
            framesExecuted++;
            if (!more) {
                break;
            }
        }
        if (framesExecuted >= MAX_SESSION_FRAMES) {
            throw new IllegalStateException(
                    "Suite session exceeded frame limit: " + config.mWorkload.id());
        }

        final Long allocatedAfter = BenchmarkTelemetry.currentAllocatedBytes(environment);
        final Long allocatedDelta =
                BenchmarkTelemetry.allocatedBytesDelta(allocatedBefore, allocatedAfter);
        final double elapsedMs =
                measureStartNs > 0L
                        ? BenchmarkTelemetry.nanosToMs(lastMeasuredEndNs - measureStartNs)
                        : 0.0;
        final SuiteFixtures.WorkloadOutcome outcome = session.finish();
        return buildRecord(
                baseContext,
                container,
                config,
                counters,
                outcome,
                stepTimer,
                elapsedMs,
                allocatedDelta,
                frameSamples,
                frameStartNs,
                frameEndNs);
    }

    static BenchmarkRecord buildRecord(
            final Context baseContext,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters,
            final SuiteFixtures.WorkloadOutcome outcome,
            final BenchmarkTelemetry.StepTimer stepTimer,
            final double elapsedMs,
            final Long allocatedBytes,
            final FrameSamples frameSamples,
            final long frameStartNs,
            final long frameEndNs) {
        final String environment = BenchmarkTelemetry.detectEnvironment();
        final String deviceModel = BenchmarkTelemetry.deviceModel();
        final int sdkInt = BenchmarkTelemetry.sdkInt();
        final int targetSdk = BenchmarkTelemetry.targetSdk(baseContext);
        final Double refreshRateHz = BenchmarkTelemetry.refreshRateHz(environment, container);
        final Double animationScale = BenchmarkTelemetry.animationScale(environment, baseContext);
        final String thermalStatus = BenchmarkTelemetry.thermalStatus(environment, baseContext);
        final long heapUsedBytes = BenchmarkTelemetry.heapUsedBytes();
        final Long pssKb = BenchmarkTelemetry.pssKb(environment);

        final BenchmarkRecord.Builder builder =
                BenchmarkRecord.builder(config)
                        .environment(
                                environment,
                                deviceModel,
                                sdkInt,
                                targetSdk,
                                refreshRateHz,
                                animationScale,
                                thermalStatus)
                        .scrollDistancePx(outcome.mScrollDistancePx)
                        .latency(outcome.mInputToVisibleMs, outcome.mTimeToSettleMs)
                        .counters(counters)
                        .memory(heapUsedBytes, allocatedBytes, null, pssKb)
                        .parity(
                                outcome.mGeometryParity,
                                outcome.mFocusParity,
                                outcome.mAccessibilityParity,
                                outcome.mSettled);

        for (final Map.Entry<String, Object> entry : outcome.mCapabilities.entrySet()) {
            builder.capability(entry.getKey(), entry.getValue());
        }

        if (BenchmarkTelemetry.ENV_HOST_JVM.equals(environment)) {
            builder.androidFrameMetrics(null, null, null, null, null);
            builder.hostStepTimings(
                    stepTimer.p50Ms(), stepTimer.p95Ms(), stepTimer.p99Ms(), elapsedMs);
        } else {
            attachAndroidFrameMetrics(builder, frameSamples, frameStartNs, frameEndNs);
            builder.hostStepTimings(null, null, null, null);
        }
        return builder.build();
    }

    static void attachAndroidFrameMetrics(
            final BenchmarkRecord.Builder builder,
            final FrameSamples frameSamples,
            final long frameStartNs,
            final long frameEndNs) {
        if (frameSamples == null || frameEndNs <= frameStartNs) {
            throw new IllegalStateException(
                    "Android FrameMetrics window missing for non-host-jvm trial");
        }
        try {
            final JSONObject snapshot = new JSONObject();
            frameSamples.report(snapshot, frameStartNs, frameEndNs);
            if (snapshot.getInt("invalid_reports") != 0) {
                throw new IllegalStateException("Android FrameMetrics reported an invalid frame");
            }
            final int frames = snapshot.optInt("frames", 0);
            if (frames <= 0) {
                throw new IllegalStateException(
                        "Android FrameMetrics recorded zero frames for suite trial");
            }
            final double p50Ms = snapshot.getDouble("p50_ms");
            final double p95Ms = snapshot.getDouble("p95_ms");
            final double p99Ms = snapshot.getDouble("p99_ms");
            final int overruns = snapshot.optInt("missed_deadline", 0);
            final int dropped = snapshot.optInt("dropped_reports", 0);
            builder.androidFrameMetrics(p50Ms, p95Ms, p99Ms, overruns, dropped);
        } catch (final JSONException failure) {
            throw new IllegalStateException("Failed to snapshot Android FrameMetrics", failure);
        }
    }
}
