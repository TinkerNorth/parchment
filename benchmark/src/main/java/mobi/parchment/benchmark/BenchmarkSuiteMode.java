// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.widget.FrameLayout;
import org.json.JSONException;

final class BenchmarkSuiteMode {
    private static final int MAX_SUITE_FRAMES = 4096;

    private final ReleaseSuiteConfig mConfig;
    private final SuiteCounters mCounters;
    private final FrameLayout mContainer;
    private final BenchmarkTelemetry.StepTimer mStepTimer;
    private final String mEnvironment;
    private SuiteSession mSession;
    private Long mAllocatedBefore;
    private long mMeasureStartNs;
    private int mFrameCount;
    private boolean mMeasuringStarted;

    private BenchmarkSuiteMode(
            final ReleaseSuiteConfig config,
            final SuiteCounters counters,
            final FrameLayout container,
            final BenchmarkTelemetry.StepTimer stepTimer,
            final String environment,
            final SuiteSession session) {
        mConfig = config;
        mCounters = counters;
        mContainer = container;
        mStepTimer = stepTimer;
        mEnvironment = environment;
        mSession = session;
    }

    static BenchmarkSuiteMode start(
            final BenchmarkActivity activity, final Intent intent, final FrameSamples frames) {
        final ReleaseSuiteConfig config = parseConfig(intent);
        final FrameLayout container = new FrameLayout(activity);
        final SuiteCounters counters = new SuiteCounters();
        final BenchmarkTelemetry.StepTimer stepTimer = new BenchmarkTelemetry.StepTimer();
        final String environment = BenchmarkTelemetry.detectEnvironment();
        final Context themedContext =
                SuiteFixtures.configuredContext(activity, config.mDirection, config.mFontScale);
        activity.setContentView(container);
        final SuiteSession session =
                ReleaseSuiteRunner.createSession(themedContext, container, config, counters);
        session.prepare();
        frames.attach(activity.getWindow());
        return new BenchmarkSuiteMode(config, counters, container, stepTimer, environment, session);
    }

    private static ReleaseSuiteConfig parseConfig(final Intent intent) {
        final String engineId = intent.getStringExtra("engine");
        final String workloadId = intent.getStringExtra("workload");
        final String profileId = intent.getStringExtra("content_profile");
        final String directionId = intent.getStringExtra("layout_direction");
        final float fontScale =
                intent.getFloatExtra("font_scale", ReleaseSuiteConfig.DEFAULT_FONT_SCALE);
        final String runKindId = intent.getStringExtra("run_kind");
        final int iteration = intent.getIntExtra("iteration", 0);
        final int orderIndex = intent.getIntExtra("order_index", 0);
        final int cacheSize =
                intent.getIntExtra("cache_size", ReleaseSuiteConfig.DEFAULT_CACHE_SIZE);
        final int prefetchCount =
                intent.getIntExtra("prefetch_count", ReleaseSuiteConfig.DEFAULT_PREFETCH_COUNT);
        final String motionMode = intent.getStringExtra("motion_mode");
        final ReleaseSuiteConfig.Builder builder =
                ReleaseSuiteConfig.builder(
                                ReleaseSuiteConfig.Workload.fromId(workloadId),
                                ReleaseSuiteConfig.Engine.fromId(engineId))
                        .contentProfile(ReleaseSuiteConfig.ContentProfile.fromId(profileId))
                        .direction(ReleaseSuiteConfig.Direction.fromId(directionId))
                        .fontScale(fontScale)
                        .runKind(ReleaseSuiteConfig.RunKind.fromId(runKindId))
                        .iteration(iteration)
                        .orderIndex(orderIndex)
                        .cacheSize(cacheSize)
                        .prefetchCount(prefetchCount);
        if (intent.hasExtra("motion_mode")) {
            if (!"ci-deterministic".equals(motionMode)
                    && !"real-motion".equals(motionMode)
                    && !"host-jvm-deterministic".equals(motionMode)) {
                throw new IllegalArgumentException("Unknown motion mode");
            }
            builder.motionMode(motionMode);
        }
        return builder.build();
    }

    boolean doFrame(final long frameTime, final BenchmarkActivity activity) {
        if (mFrameCount >= MAX_SUITE_FRAMES) {
            throw new IllegalStateException(
                    "Suite session exceeded frame limit: " + mConfig.mWorkload.id());
        }
        final boolean wasMeasuring = mMeasuringStarted;
        final Long preStepAllocated =
                wasMeasuring ? null : BenchmarkTelemetry.currentAllocatedBytes(mEnvironment);
        final long stepStartNs = System.nanoTime();
        final boolean more = mSession.step();
        final long stepEndNs = System.nanoTime();
        final boolean nowMeasuring = mSession.isMeasuring();
        if (!wasMeasuring && nowMeasuring) {
            mMeasuringStarted = true;
            activity.mStart = frameTime;
            mAllocatedBefore = preStepAllocated;
            mMeasureStartNs = stepStartNs;
        }
        if (nowMeasuring) {
            mStepTimer.record(stepEndNs - stepStartNs);
        }
        mFrameCount++;
        if (more) {
            return true;
        }
        activity.mEnd = frameTime;
        final Long allocatedAfter = BenchmarkTelemetry.currentAllocatedBytes(mEnvironment);
        final double elapsedMs =
                mMeasureStartNs > 0L
                        ? BenchmarkTelemetry.nanosToMs(stepEndNs - mMeasureStartNs)
                        : 0.0;
        final SuiteFixtures.WorkloadOutcome outcome = mSession.finish();
        mSession = null;
        activity.afterFrameReports(() -> report(activity, outcome, allocatedAfter, elapsedMs));
        return false;
    }

    private void report(
            final BenchmarkActivity activity,
            final SuiteFixtures.WorkloadOutcome outcome,
            final Long allocatedAfter,
            final double elapsedMs) {
        try {
            final Long allocatedDelta =
                    BenchmarkTelemetry.allocatedBytesDelta(mAllocatedBefore, allocatedAfter);
            final BenchmarkRecord record =
                    ReleaseSuiteRunner.buildRecord(
                            activity,
                            mContainer,
                            mConfig,
                            mCounters,
                            outcome,
                            mStepTimer,
                            elapsedMs,
                            allocatedDelta,
                            activity.mFrames,
                            activity.mStart,
                            activity.mEnd);
            Log.i(
                    BenchmarkActivity.TAG,
                    "SUITE_RESULT " + activity.mTrialId + " " + record.toJson());
        } catch (final JSONException | RuntimeException failure) {
            TrialLog.failed(activity.mTrialId, TrialLog.Stage.REPORT);
        }
    }
}
