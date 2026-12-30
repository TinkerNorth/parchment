// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.app.ActivityManager;
import android.content.res.Configuration;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Map;
import java.util.Set;
import org.json.JSONException;
import org.json.JSONObject;

abstract class ViewsWorkload implements Phase14AbBridge.Scenario, Phase14AbBridge.ScenarioOutcome {
    static final String COVER = "spatial-3d-coverflow";
    static final String DECK = "card-deck-peel-undo";
    static final String CAROUSEL = "m3-carousel-centered-hero";
    static final String GRID = "masonry-justified-10k";
    static final String TV = "tv-10ft-dpad-traversal";

    private static final Map<String, Set<String>> ARMS =
            Map.of(
                    COVER,
                    Set.of("coverflow"),
                    DECK,
                    Set.of("deck"),
                    CAROUSEL,
                    Set.of("phone-outline", "phone-agsl", "tv-outline", "tv-agsl"),
                    GRID,
                    Set.of("masonry", "justified"),
                    TV,
                    Set.of("list", "grid", "carousel", "shelves"));

    private static final long TRIAL_TIMEOUT_NS = 45_000_000_000L;
    private FrameLayout mRoot;
    private Long mColdPssKb;
    private long mFirstFrame;
    private String mFailure = "";
    private boolean mHost;
    private int mWarmupFrames;
    private boolean mLowRamTv;

    static boolean supports(final String scenario) {
        return scenario != null && ARMS.containsKey(scenario);
    }

    static void validate(
            final String scenario, final String arm, final String token, final int block) {
        if (arm == null || !ARMS.get(scenario).contains(arm)) {
            throw new IllegalArgumentException("Unsupported arm for " + scenario);
        }
        if (token == null || !token.matches("[A-Za-z0-9_.-]{1,80}") || block < 0) {
            throw new IllegalArgumentException("Invalid trial token or block");
        }
    }

    static ViewsWorkload create(final Phase14AbBridge.TrialSpec spec) {
        switch (spec.mScenario) {
            case COVER:
            case CAROUSEL:
                return new ViewsFlingWorkload(spec.mArm);
            case DECK:
                return new ViewsDeckWorkload();
            case GRID:
                return new ViewsGridWorkload(spec.mArm);
            case TV:
                return new ViewsTvWorkload(spec.mArm);
            default:
                throw new IllegalArgumentException("Unknown workload");
        }
    }

    @Override
    public final void mount(
            final Phase14AbBridge.Session session,
            final Phase14AbActivity activity,
            final FrameLayout root) {
        mRoot = root;
        mHost = BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment());
        mColdPssKb = BenchmarkTelemetry.pssKb(session.environment());
        final ActivityManager manager = activity.getSystemService(ActivityManager.class);
        final int mode =
                activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
        mLowRamTv =
                mode == Configuration.UI_MODE_TYPE_TELEVISION
                        && manager != null
                        && manager.isLowRamDevice();
        install(root);
    }

    abstract void install(FrameLayout root);

    abstract boolean ready();

    int warmupFrames() {
        return 20;
    }

    void warmup(final int frame) {}

    abstract boolean advance(long vsync);

    abstract void report(JSONObject result, Phase14FrameCollector frames) throws JSONException;

    @Override
    public final void onFrame(final Phase14AbBridge.Session session, final long vsync) {
        if (mFirstFrame == 0) {
            mFirstFrame = vsync;
        }
        if (vsync - mFirstFrame > TRIAL_TIMEOUT_NS) {
            throw new IllegalStateException("Workload failed to settle before timeout");
        }
        if (!session.isMeasuring()) {
            if (!ready() || (!mHost && !session.activity().hasWindowFocus())) {
                return;
            }
            if (mWarmupFrames < warmupFrames()) {
                warmup(mWarmupFrames++);
                return;
            }
            session.emitActiveMarker();
            session.beginMeasurement(vsync);
        }
        if (advance(vsync)) {
            session.completeMeasurement(vsync, this);
        }
    }

    final void require(final boolean valid, final String detail) {
        if (!valid && mFailure.isEmpty()) {
            mFailure = detail;
        }
    }

    @Override
    public final boolean isValid() {
        return mFailure.isEmpty();
    }

    @Override
    public final String validationDetail() {
        return mFailure;
    }

    @Override
    public final void writeMetrics(final JSONObject result, final Phase14FrameCollector frames)
            throws JSONException {
        result.put("engine", "views");
        result.put("warmupFrames", warmupFrames());
        result.put("viewportWidthPx", mRoot.getWidth());
        result.put("viewportHeightPx", mRoot.getHeight());
        result.put("inputMode", mRoot.isInTouchMode() ? "touch" : "dpad");
        result.put("lowRamTv", mLowRamTv);
        result.put("densityDpi", mRoot.getResources().getDisplayMetrics().densityDpi);
        Phase14AbBridge.Session.putNullable(result, "coldPssKb", mColdPssKb);
        result.put(
                "pssDeltaKb",
                mColdPssKb == null || result.isNull("pssKb")
                        ? JSONObject.NULL
                        : result.getLong("pssKb") - mColdPssKb);
        final int count = result.getInt("frameCount");
        result.put(
                "allocatedBytesPerFrame",
                count == 0 || result.isNull("allocatedBytes")
                        ? JSONObject.NULL
                        : result.getDouble("allocatedBytes") / count);
        require(mHost || count > 0, "No measured frames");
        require(result.getInt("invalidFrameReports") == 0, "Invalid frame reports");
        require(result.getInt("droppedFrames") == 0, "Dropped frame reports");
        report(result, frames);
        require(result.optInt("saveLayerCount", 0) == 0, "Unexpected saveLayer on opaque cards");
        result.put("scenarioValid", isValid());
        result.put("validationDetail", validationDetail());
    }

    static int dp(final View view, final int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }
}
