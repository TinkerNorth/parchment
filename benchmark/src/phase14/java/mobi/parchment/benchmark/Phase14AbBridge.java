// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Choreographer;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.ScrollState;
import org.json.JSONException;
import org.json.JSONObject;

final class Phase14AbBridge {
    static final String TAG = "ParchmentBench";
    static final String RESULT_PREFIX = "PHASE14_RESULT ";
    static final String ACTIVE_PREFIX = "PHASE14_ACTIVE ";
    static final int SCHEMA_VERSION = 1;

    static final String SCENARIO_TOUCH_PREDICTION = "touch-prediction";
    static final String SCENARIO_AGSL_CAROUSEL_MASK = "agsl-carousel-mask";
    static final String SCENARIO_DOWNSAMPLED_BLUR = "downsampled-blur";
    static final String SCENARIO_FLING_LAYER_CACHE = "fling-layer-cache";
    static final String SCENARIO_HWC_PARALLAX_PLANE = "hwc-parallax-plane";
    static final String SCENARIO_ADPF_WORKLOAD_HINTS = "adpf-workload-hints";
    static final String SCENARIO_COMPILED_LAYOUT_FACTORY = "compiled-layout-factory";

    static final String ARM_CONTROL = "control";
    static final String ARM_TREATMENT = "treatment";

    private static final long REPORT_FLUSH_DELAY_MS = 180L;

    private static final Set<String> SUPPORTED_SCENARIOS =
            Set.of(
                    SCENARIO_TOUCH_PREDICTION,
                    SCENARIO_AGSL_CAROUSEL_MASK,
                    SCENARIO_DOWNSAMPLED_BLUR,
                    SCENARIO_FLING_LAYER_CACHE,
                    SCENARIO_HWC_PARALLAX_PLANE,
                    SCENARIO_ADPF_WORKLOAD_HINTS,
                    SCENARIO_COMPILED_LAYOUT_FACTORY);

    private static final Set<String> INSTRUMENTATION_SCENARIOS =
            Set.of(SCENARIO_TOUCH_PREDICTION, SCENARIO_ADPF_WORKLOAD_HINTS);

    private Phase14AbBridge() {}

    interface ScenarioOutcome {
        boolean isValid();

        String validationDetail();

        void writeMetrics(JSONObject target, Phase14FrameCollector collector) throws JSONException;

        default void cleanup() {}
    }

    interface Scenario {
        void mount(Session session, Phase14AbActivity activity, FrameLayout root);

        void onFrame(Session session, long frameTimeNanos);

        default void destroy() {}
    }

    static final class TrialSpec {
        final String mScenario;
        final String mArm;
        final boolean mTreatment;
        final boolean mViewsTrial;
        final String mToken;
        final int mBlock;
        final int mOrderIndex;
        final boolean mWarmup;

        TrialSpec(
                final String scenario,
                final String arm,
                final String token,
                final int block,
                final int orderIndex,
                final boolean warmup) {
            mViewsTrial = ViewsWorkload.supports(scenario);
            if (mViewsTrial) {
                ViewsWorkload.validate(scenario, arm, token, block);
            } else if (scenario == null || !SUPPORTED_SCENARIOS.contains(scenario)) {
                throw new IllegalArgumentException("Unsupported Phase 14 scenario: " + scenario);
            } else if (!ARM_CONTROL.equals(arm) && !ARM_TREATMENT.equals(arm)) {
                throw new IllegalArgumentException(
                        "Unsupported Phase 14 arm (expected control|treatment): " + arm);
            }
            if (token == null || token.isEmpty()) {
                throw new IllegalArgumentException("Phase 14 trial token is required");
            }
            if (orderIndex < 0) {
                throw new IllegalArgumentException(
                        "Phase 14 order_index must be nonnegative: " + orderIndex);
            }
            mScenario = scenario;
            mArm = arm;
            mTreatment = ARM_TREATMENT.equals(arm);
            mToken = token;
            mBlock = block;
            mOrderIndex = orderIndex;
            mWarmup = warmup;
        }

        static TrialSpec fromIntent(final Intent intent) {
            if (intent == null) {
                throw new IllegalArgumentException("Phase 14 intent is required");
            }
            final String scenario = intent.getStringExtra("scenario");
            final String arm = intent.getStringExtra("arm");
            final String token = intent.getStringExtra("token");
            if (ViewsWorkload.supports(scenario)) {
                final int block = intent.hasExtra("block") ? intent.getIntExtra("block", -1) : 0;
                final int order =
                        intent.hasExtra("order_index") ? intent.getIntExtra("order_index", -1) : 0;
                final boolean warmup = intent.getBooleanExtra("warmup", false);
                if (intent.hasExtra("warmup") && warmup != intent.getBooleanExtra("warmup", true)) {
                    throw new IllegalArgumentException("Invalid warmup flag");
                }
                return new TrialSpec(scenario, arm, token, block, order, warmup);
            }
            final int block = readIntExtra(intent, "block", 0);
            final int orderIndex = readIntExtra(intent, "order_index", 0);
            final boolean warmup = readBooleanExtra(intent, "warmup", false);
            return new TrialSpec(scenario, arm, token, block, orderIndex, warmup);
        }

        static TrialSpec fromBundle(final Bundle args) {
            if (args == null) {
                throw new IllegalArgumentException("Phase 14 instrumentation args are required");
            }
            final String scenario = args.getString("scenario");
            final String arm = args.getString("arm");
            final String token = args.getString("token");
            final int block = parseIntArg(args.getString("block", "0"), "block");
            final int orderIndex = parseIntArg(args.getString("order_index", "0"), "order_index");
            final boolean warmup = Boolean.parseBoolean(args.getString("warmup", "false"));
            return new TrialSpec(scenario, arm, token, block, orderIndex, warmup);
        }

        private static int readIntExtra(
                final Intent intent, final String key, final int defaultValue) {
            if (!intent.hasExtra(key)) {
                return defaultValue;
            }
            final String asString = intent.getStringExtra(key);
            if (asString != null) {
                return parseIntArg(asString, key);
            }
            return intent.getIntExtra(key, defaultValue);
        }

        private static boolean readBooleanExtra(
                final Intent intent, final String key, final boolean defaultValue) {
            if (!intent.hasExtra(key)) {
                return defaultValue;
            }
            final String asString = intent.getStringExtra(key);
            if (asString != null) {
                return Boolean.parseBoolean(asString);
            }
            return intent.getBooleanExtra(key, defaultValue);
        }

        private static int parseIntArg(final String raw, final String key) {
            try {
                return Integer.parseInt(raw);
            } catch (final NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid integer for " + key + ": " + raw, ex);
            }
        }
    }

    static Object onCreate(final Phase14AbActivity activity, final Bundle savedInstanceState) {
        final Intent intent = activity.getIntent();
        final String rawToken = intent == null ? "" : intent.getStringExtra("token");
        final String safeToken =
                rawToken == null || rawToken.indexOf('\n') >= 0 || rawToken.indexOf('\r') >= 0
                        ? ""
                        : rawToken;
        try {
            final TrialSpec spec = TrialSpec.fromIntent(intent);
            final Scenario scenario = createScenario(spec);
            final Session session = new Session(activity, spec, scenario);
            try {
                session.start();
                return session;
            } catch (final RuntimeException failure) {
                session.destroy();
                throw failure;
            }
        } catch (final RuntimeException failure) {
            Log.e(TAG, "FAILED " + safeToken + " " + failure, failure);
            if (!activity.isFinishing() && !activity.isDestroyed()) {
                activity.finish();
            }
            return null;
        }
    }

    static void onDestroy(final Phase14AbActivity activity, final Object rawSession) {
        if (rawSession instanceof Session) {
            ((Session) rawSession).destroy();
        }
    }

    static void runInstrumentation(final Instrumentation instrumentation, final Bundle arguments) {
        final TrialSpec spec = TrialSpec.fromBundle(arguments);
        if (!INSTRUMENTATION_SCENARIOS.contains(spec.mScenario)) {
            throw new IllegalArgumentException(
                    "Scenario does not use Phase14AbInjector: " + spec.mScenario);
        }
        final UiAutomation automation = instrumentation.getUiAutomation();
        if (automation == null) {
            throw new IllegalStateException("am instrument -w is required");
        }
        final Intent intent =
                new Intent(instrumentation.getTargetContext(), Phase14AbActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.putExtra("scenario", spec.mScenario);
        intent.putExtra("arm", spec.mArm);
        intent.putExtra("token", spec.mToken);
        intent.putExtra("block", spec.mBlock);
        intent.putExtra("order_index", spec.mOrderIndex);
        intent.putExtra("warmup", spec.mWarmup);

        final Phase14AbActivity activity =
                (Phase14AbActivity) instrumentation.startActivitySync(intent);
        final Object rawSession = activity.session();
        if (!(rawSession instanceof Session)) {
            throw new IllegalStateException("Phase14AbActivity did not initialize session");
        }
        final Session session = (Session) rawSession;
        try {
            if (!session.awaitInputReady(15, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for scenario input readiness");
            }
            session.rethrowIfFailed();
            if (SCENARIO_TOUCH_PREDICTION.equals(spec.mScenario)) {
                Phase14TouchPredictionScenario.driveInstrumentation(automation, activity, session);
            } else if (SCENARIO_ADPF_WORKLOAD_HINTS.equals(spec.mScenario)) {
                Phase14ParallaxAndAdpfScenarios.driveAdpfInstrumentation(
                        instrumentation, automation, activity, session);
            }
            if (!session.awaitDone(35, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for Phase 14 trial completion");
            }
            session.rethrowIfFailed();
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during Phase 14 trial", interrupted);
        }
    }

    static Scenario createScenario(final TrialSpec spec) {
        if (spec.mViewsTrial) {
            return ViewsWorkload.create(spec);
        }
        switch (spec.mScenario) {
            case SCENARIO_TOUCH_PREDICTION:
                return new Phase14TouchPredictionScenario(spec.mTreatment);
            case SCENARIO_AGSL_CAROUSEL_MASK:
                return Phase14GraphicsScenarios.createAgslCarouselMask(spec.mTreatment);
            case SCENARIO_DOWNSAMPLED_BLUR:
                return Phase14GraphicsScenarios.createDownsampledBlur(spec.mTreatment);
            case SCENARIO_FLING_LAYER_CACHE:
                return Phase14GraphicsScenarios.createFlingLayerCache(spec.mTreatment);
            case SCENARIO_HWC_PARALLAX_PLANE:
                return Phase14ParallaxAndAdpfScenarios.createHwcParallaxPlane(spec.mTreatment);
            case SCENARIO_ADPF_WORKLOAD_HINTS:
                return Phase14ParallaxAndAdpfScenarios.createAdpfWorkloadHints(spec.mTreatment);
            case SCENARIO_COMPILED_LAYOUT_FACTORY:
                return new Phase14CompiledLayoutScenario(spec.mTreatment);
            default:
                throw new IllegalArgumentException(
                        "Unsupported Phase 14 scenario: " + spec.mScenario);
        }
    }

    static final class Session implements Choreographer.FrameCallback {
        private final Phase14AbActivity mActivity;
        private final TrialSpec mSpec;
        private final Scenario mScenario;
        private final Phase14FrameCollector mFrameCollector = new Phase14FrameCollector();
        private final Handler mMainHandler = new Handler(Looper.getMainLooper());
        private final CountDownLatch mInputReadyLatch = new CountDownLatch(1);
        private final CountDownLatch mDoneLatch = new CountDownLatch(1);

        private FrameLayout mRoot;
        private String mEnvironment;
        private String mThermalBefore;
        private Long mAllocatedBefore;
        private Long mFrozenAllocatedAfter;
        private long mMeasureStartNanos;
        private long mMeasureEndNanos;
        private boolean mMeasuring;
        private boolean mMeasurementFrozen;
        private boolean mFrameLoopActive;
        private boolean mFinished;
        private boolean mDestroyed;
        private volatile Throwable mFailure;
        private Runnable mPendingReportRunnable;

        Session(final Phase14AbActivity activity, final TrialSpec spec, final Scenario scenario) {
            mActivity = activity;
            mSpec = spec;
            mScenario = scenario;
        }

        TrialSpec spec() {
            return mSpec;
        }

        Scenario scenario() {
            return mScenario;
        }

        Phase14AbActivity activity() {
            return mActivity;
        }

        String environment() {
            return mEnvironment;
        }

        void start() {
            mEnvironment = BenchmarkTelemetry.detectEnvironment();
            mThermalBefore = BenchmarkTelemetry.thermalStatus(mEnvironment, mActivity);
            mRoot = new FrameLayout(mActivity);
            mRoot.setBackgroundColor(Color.WHITE);
            mScenario.mount(this, mActivity, mRoot);
            mActivity.setContentView(mRoot);
            if (!BenchmarkTelemetry.ENV_HOST_JVM.equals(mEnvironment)) {
                mFrameCollector.attach(mActivity.getWindow());
            }
            startFrameLoop();
        }

        void startFrameLoop() {
            if (mFinished || mDestroyed || mFrameLoopActive) {
                return;
            }
            mFrameLoopActive = true;
            Choreographer.getInstance().postFrameCallback(this);
        }

        void stopFrameLoop() {
            if (!mFrameLoopActive) {
                return;
            }
            mFrameLoopActive = false;
            Choreographer.getInstance().removeFrameCallback(this);
        }

        void markInputReady() {
            mInputReadyLatch.countDown();
        }

        boolean awaitInputReady(final long timeout, final TimeUnit unit)
                throws InterruptedException {
            return mInputReadyLatch.await(timeout, unit);
        }

        boolean awaitDone(final long timeout, final TimeUnit unit) throws InterruptedException {
            return mDoneLatch.await(timeout, unit);
        }

        void rethrowIfFailed() {
            final Throwable failure = mFailure;
            if (failure != null) {
                if (failure instanceof RuntimeException) {
                    throw (RuntimeException) failure;
                }
                throw new IllegalStateException("Phase 14 trial failed", failure);
            }
        }

        void beginMeasurement(final long startVsyncNanos) {
            mMeasureStartNanos = startVsyncNanos;
            mAllocatedBefore = BenchmarkTelemetry.currentAllocatedBytes(mEnvironment);
            mFrozenAllocatedAfter = null;
            mMeasurementFrozen = false;
            mMeasuring = true;
        }

        void freezeMeasurement(final long endVsyncNanos) {
            if (mMeasurementFrozen) {
                return;
            }
            mMeasuring = false;
            mMeasureEndNanos = endVsyncNanos;
            mFrozenAllocatedAfter = BenchmarkTelemetry.currentAllocatedBytes(mEnvironment);
            mMeasurementFrozen = true;
        }

        boolean isMeasuring() {
            return mMeasuring;
        }

        void emitActiveMarker() {
            Log.i(TAG, (mSpec.mViewsTrial ? "BENCH32_ACTIVE " : ACTIVE_PREFIX) + mSpec.mToken);
        }

        void completeMeasurement(final long endVsyncNanos, final ScenarioOutcome outcome) {
            if (mFinished || mDestroyed) {
                return;
            }
            mFinished = true;
            mMeasuring = false;
            if (!mMeasurementFrozen) {
                mMeasureEndNanos = endVsyncNanos;
            }
            stopFrameLoop();
            final Long allocatedAfter =
                    mMeasurementFrozen
                            ? mFrozenAllocatedAfter
                            : BenchmarkTelemetry.currentAllocatedBytes(mEnvironment);
            final Long allocatedDelta =
                    BenchmarkTelemetry.allocatedBytesDelta(mAllocatedBefore, allocatedAfter);
            final Runnable emit = () -> emitFinalResult(allocatedDelta, outcome);
            if (BenchmarkTelemetry.ENV_HOST_JVM.equals(mEnvironment)) {
                emit.run();
            } else {
                mPendingReportRunnable = emit;
                mMainHandler.postDelayed(emit, REPORT_FLUSH_DELAY_MS);
            }
        }

        void fail(final Throwable error) {
            if (mFinished) {
                return;
            }
            mFinished = true;
            mMeasuring = false;
            mFailure = error;
            stopFrameLoop();
            mFrameCollector.detach(mActivity.getWindow());
            Log.e(TAG, "FAILED " + mSpec.mToken + " " + error, error);
            mInputReadyLatch.countDown();
            mDoneLatch.countDown();
            if (!mActivity.isFinishing() && !mActivity.isDestroyed()) {
                mActivity.finish();
            }
        }

        @Override
        public void doFrame(final long frameTimeNanos) {
            if (!mFrameLoopActive || mFinished || mDestroyed) {
                return;
            }
            try {
                mScenario.onFrame(this, frameTimeNanos);
                if (mFrameLoopActive && !mFinished && !mDestroyed) {
                    Choreographer.getInstance().postFrameCallback(this);
                }
            } catch (final RuntimeException failure) {
                fail(failure);
            }
        }

        private void emitFinalResult(final Long allocatedDelta, final ScenarioOutcome outcome) {
            if (mDestroyed) {
                outcome.cleanup();
                return;
            }
            mPendingReportRunnable = null;
            try {
                mFrameCollector.detach(mActivity.getWindow());
                final JSONObject json = buildResultJson(allocatedDelta, outcome);
                outcome.cleanup();
                final String prefix = mSpec.mViewsTrial ? "BENCH32_RESULT " : RESULT_PREFIX;
                Log.i(TAG, prefix + mSpec.mToken + " " + json);
                mDoneLatch.countDown();
                if (!mActivity.isFinishing() && !mActivity.isDestroyed()) {
                    mActivity.finish();
                }
            } catch (final JSONException | RuntimeException failure) {
                outcome.cleanup();
                mFailure = failure;
                Log.e(TAG, "FAILED " + mSpec.mToken + " " + failure, failure);
                mDoneLatch.countDown();
                if (!mActivity.isFinishing() && !mActivity.isDestroyed()) {
                    mActivity.finish();
                }
            }
        }

        JSONObject buildResultJson(final Long allocatedDelta, final ScenarioOutcome outcome)
                throws JSONException {
            final View anchor = mRoot != null ? mRoot : mActivity.getWindow().getDecorView();
            final Double refreshRateHz = BenchmarkTelemetry.refreshRateHz(mEnvironment, anchor);
            final Double animationScale =
                    BenchmarkTelemetry.animationScale(mEnvironment, mActivity);
            final String thermalAfter = BenchmarkTelemetry.thermalStatus(mEnvironment, mActivity);
            final Long pssKb = BenchmarkTelemetry.pssKb(mEnvironment);

            final JSONObject json = new JSONObject();
            json.put("schemaVersion", mSpec.mViewsTrial ? 2 : SCHEMA_VERSION);
            json.put("scenario", mSpec.mScenario);
            json.put("arm", mSpec.mArm);
            json.put("trialId", mSpec.mToken);
            json.put("block", mSpec.mBlock);
            json.put("orderIndex", mSpec.mOrderIndex);
            json.put("warmup", mSpec.mWarmup);
            json.put("artifactTrack", BuildConfig.ARTIFACT_TRACK);
            json.put("environment", mEnvironment);
            json.put("deviceModel", BenchmarkTelemetry.deviceModel());
            json.put("sdkInt", BenchmarkTelemetry.sdkInt());
            json.put("targetSdk", BenchmarkTelemetry.targetSdk(mActivity));
            putNullable(json, "refreshRateHz", refreshRateHz);
            putNullable(json, "animationScale", animationScale);
            putNullable(json, "thermalStatusBefore", mThermalBefore);
            putNullable(json, "thermalStatusAfter", thermalAfter);
            putNullable(json, "pssKb", pssKb);
            putNullable(json, "allocatedBytes", allocatedDelta);
            json.put("scenarioValid", outcome.isValid());
            json.put("validationDetail", outcome.validationDetail());
            mFrameCollector.writeWindowMetrics(json, mMeasureStartNanos, mMeasureEndNanos);
            outcome.writeMetrics(json, mFrameCollector);
            return json;
        }

        void destroy() {
            if (mDestroyed) {
                return;
            }
            mDestroyed = true;
            stopFrameLoop();
            if (mPendingReportRunnable != null) {
                mMainHandler.removeCallbacks(mPendingReportRunnable);
                mPendingReportRunnable = null;
            }
            mFrameCollector.detach(mActivity.getWindow());
            mScenario.destroy();
            if (!mFinished && mFailure == null) {
                mFailure =
                        new IllegalStateException(
                                "Phase14AbActivity destroyed before completing trial "
                                        + mSpec.mToken);
            }
            mInputReadyLatch.countDown();
            mDoneLatch.countDown();
        }

        static void putNullable(final JSONObject target, final String key, final Object value)
                throws JSONException {
            target.put(key, value == null ? JSONObject.NULL : value);
        }
    }

    static final class ScrollDistanceTracker implements OnScrollListener {
        private boolean mActive;
        private long mTotalPx;
        private long mLastFramePx;

        void start() {
            mTotalPx = 0L;
            mLastFramePx = 0L;
            mActive = true;
        }

        void stop() {
            mActive = false;
        }

        long totalPx() {
            return mTotalPx;
        }

        long consumeFrameDeltaPx() {
            final long delta = mLastFramePx;
            mLastFramePx = 0L;
            return delta;
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            if (mActive && displacement != 0) {
                final long mag = Math.abs((long) displacement);
                mTotalPx += mag;
                mLastFramePx += mag;
            }
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {}
    }
}
