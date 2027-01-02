// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxView;
import org.json.JSONException;
import org.json.JSONObject;

final class Phase14HwcParallaxPlaneScenario implements Phase14AbBridge.Scenario {
    private static final int ITEM_COUNT = 24;
    private static final int TARGET_STAGE_WIDTH_PX = 1080;
    private static final int TARGET_STAGE_HEIGHT_PX = 1100;
    private static final int BACKGROUND_SCENE_WIDTH_PX = 1440;
    private static final int FOREGROUND_CARD_WIDTH_DP = 160;
    private static final int BACKDROP_COLOR = 0xFF1A2634;
    private static final int SHARED_WARMUP_FRAMES = 20;
    private static final int MAX_TREATMENT_WARMUP_FRAMES = 90;
    private static final int MEASURE_FRAMES = 180;
    private static final int ANDROID_LIVE_VERIFY_TAIL_FRAMES = 240;
    private static final int HOST_JVM_LIVE_VERIFY_TAIL_FRAMES = 4;
    private static final int SCROLL_PX_PER_FRAME = 6;

    private final boolean mTreatment;
    private final Phase14AbBridge.ScrollDistanceTracker mScrollTracker =
            new Phase14AbBridge.ScrollDistanceTracker();
    private final int[] mBackgroundOnDrawCount = new int[1];
    private final int[] mBackgroundDispatchDrawCount = new int[1];
    private final boolean[] mCountingDraws = new boolean[1];

    private ParallaxView mStage;
    private Phase14ControllableListView mBackground;
    private Phase14ControllableListView mForeground;
    private int mWarmupFrames;
    private boolean mWarmupComplete;
    private int mMeasuredFrames;
    private int mActiveFrames;
    private boolean mMeasurementFrozen;
    private long mFrozenEndNanos;
    private int mFrozenBgOnDrawCount;
    private int mFrozenBgDispatchDrawCount;
    private int mFrozenActiveFrames;
    private boolean mFrozenActiveAtEnd;
    private long mFrozenScrollDistancePx;
    private int mTailFrames;

    Phase14HwcParallaxPlaneScenario(final boolean treatment) {
        mTreatment = treatment;
    }

    @Override
    public void mount(
            final Phase14AbBridge.Session session,
            final Phase14AbActivity activity,
            final FrameLayout root) {
        final DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        final int stageW =
                metrics.widthPixels > 0
                        ? Math.min(TARGET_STAGE_WIDTH_PX, metrics.widthPixels)
                        : TARGET_STAGE_WIDTH_PX;
        final int stageH =
                metrics.heightPixels > 0
                        ? Math.min(TARGET_STAGE_HEIGHT_PX, metrics.heightPixels)
                        : TARGET_STAGE_HEIGHT_PX;
        final int fgCardWidthPx =
                Math.max(120, Math.round(FOREGROUND_CARD_WIDTH_DP * metrics.density));

        mStage = new ParallaxView(activity);
        mStage.setOptions(
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.STRIP)
                        .alignment(ParallaxOptions.Alignment.CENTER)
                        .edges(ParallaxOptions.Edges.CONTENT)
                        .build());
        mStage.setMotionEnabled(true);
        mStage.setHardwareBackgroundPlaneEnabled(mTreatment);

        final LayoutInflater inflater = LayoutInflater.from(activity);
        mBackground =
                (Phase14ControllableListView)
                        inflater.inflate(R.layout.phase14_horizontal_list, mStage, false);
        mBackground.setBackground(new ColorDrawable(BACKDROP_COLOR));
        mBackground.setClipChildren(true);
        mBackground.setHorizontalScrollBarEnabled(false);
        mBackground.setVerticalScrollBarEnabled(false);
        mBackground.setItemPrefetchEnabled(false);
        mBackground.setItemPrefetchCount(0);
        mBackground.setItemViewCacheSize(2);
        mBackground.configureDispatchDrawCounter(mBackgroundDispatchDrawCount, mCountingDraws);
        mBackground.setAdapter(
                Phase14ParallaxSceneViews.createLandscapeAdapter(
                        ITEM_COUNT,
                        BACKGROUND_SCENE_WIDTH_PX,
                        stageH,
                        mBackgroundOnDrawCount,
                        mCountingDraws));

        mForeground =
                (Phase14ControllableListView)
                        inflater.inflate(R.layout.phase14_horizontal_list, mStage, false);
        mForeground.setBackground(null);
        mForeground.setHorizontalScrollBarEnabled(false);
        mForeground.setVerticalScrollBarEnabled(false);
        mForeground.setItemViewCacheSize(4);
        mForeground.setItemPrefetchCount(1);
        mForeground.addOnScrollListener(mScrollTracker);
        mForeground.setAdapter(
                Phase14ParallaxSceneViews.createForegroundAdapter(
                        ITEM_COUNT, fgCardWidthPx, stageH));

        mStage.addView(mBackground, new FrameLayout.LayoutParams(stageW, stageH));
        mStage.addView(mForeground, new FrameLayout.LayoutParams(stageW, stageH));
        root.addView(mStage, new FrameLayout.LayoutParams(stageW, stageH, Gravity.CENTER));
    }

    @Override
    public void onFrame(final Phase14AbBridge.Session session, final long frameTimeNanos) {
        if (mStage == null
                || mForeground == null
                || mBackground == null
                || mForeground.getChildCount() == 0
                || mBackground.getChildCount() == 0) {
            return;
        }
        final boolean isAndroid = !BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment());
        final boolean api34Plus =
                isAndroid && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
        if (!mWarmupComplete) {
            mWarmupFrames++;
            // Run the identical foreground scroll warmup in BOTH Control and Treatment.
            if (mWarmupFrames <= 6) {
                mForeground.scrollByPixels(4);
            } else if (mWarmupFrames <= 12) {
                mForeground.scrollByPixels(-4);
            } else if (mWarmupFrames == 13) {
                mForeground.scrollToPosition(0);
            }
            if (mWarmupFrames < SHARED_WARMUP_FRAMES) {
                return;
            }
            if (!mTreatment || !api34Plus || mStage.isHardwareBackgroundPlaneActive()) {
                mWarmupComplete = true;
                return;
            }
            mStage.invalidate();
            if (mWarmupFrames >= MAX_TREATMENT_WARMUP_FRAMES) {
                session.fail(
                        new IllegalStateException(
                                "ParallaxView.isHardwareBackgroundPlaneActive() remained"
                                        + " false after "
                                        + mWarmupFrames
                                        + " warmup frames on API "
                                        + Build.VERSION.SDK_INT));
            }
            return;
        }

        if (!mMeasurementFrozen && !session.isMeasuring()) {
            mBackgroundOnDrawCount[0] = 0;
            mBackgroundDispatchDrawCount[0] = 0;
            mCountingDraws[0] = true;
            mActiveFrames = 0;
            mScrollTracker.start();
            session.beginMeasurement(frameTimeNanos);
        }

        if (mMeasuredFrames < MEASURE_FRAMES) {
            mForeground.scrollByPixels(SCROLL_PX_PER_FRAME);
            if (mStage.isHardwareBackgroundPlaneActive()) {
                mActiveFrames++;
            }
            mMeasuredFrames++;
            return;
        }

        if (!mMeasurementFrozen) {
            // Freeze FrameMetrics + allocation + draw counters BEFORE emitting PHASE14_ACTIVE
            // so host `dumpsys SurfaceFlinger` never contaminates measured performance data.
            mCountingDraws[0] = false;
            mScrollTracker.stop();
            mFrozenEndNanos = frameTimeNanos;
            mFrozenBgOnDrawCount = mBackgroundOnDrawCount[0];
            mFrozenBgDispatchDrawCount = mBackgroundDispatchDrawCount[0];
            mFrozenActiveFrames = mActiveFrames;
            mFrozenActiveAtEnd = mStage.isHardwareBackgroundPlaneActive();
            mFrozenScrollDistancePx = mScrollTracker.totalPx();
            mMeasurementFrozen = true;
            session.freezeMeasurement(mFrozenEndNanos);
            session.emitActiveMarker();
            return;
        }

        final int tailLimit =
                isAndroid ? ANDROID_LIVE_VERIFY_TAIL_FRAMES : HOST_JVM_LIVE_VERIFY_TAIL_FRAMES;
        if (mTailFrames < tailLimit) {
            mForeground.scrollByPixels(SCROLL_PX_PER_FRAME);
            mTailFrames++;
            return;
        }

        final boolean hardwarePlaneActive = mFrozenActiveFrames > 0 || mFrozenActiveAtEnd;
        final int activeFrames = mFrozenActiveFrames;
        final int bgOnDraws = mFrozenBgOnDrawCount;
        final int bgDispatchDraws = mFrozenBgDispatchDrawCount;
        final long distance = mFrozenScrollDistancePx;
        final boolean planeOk =
                !api34Plus
                        || (mTreatment
                                ? (hardwarePlaneActive && activeFrames >= MEASURE_FRAMES / 2)
                                : (!hardwarePlaneActive && activeFrames == 0));
        final boolean valid = planeOk && distance > 0L;
        final String detail =
                valid
                        ? ""
                        : "treatment="
                                + mTreatment
                                + " hardwarePlaneActive="
                                + hardwarePlaneActive
                                + " activeFrames="
                                + activeFrames
                                + " scrollDistancePx="
                                + distance;
        session.completeMeasurement(
                mFrozenEndNanos,
                new Phase14AbBridge.ScenarioOutcome() {
                    @Override
                    public boolean isValid() {
                        return valid;
                    }

                    @Override
                    public String validationDetail() {
                        return detail;
                    }

                    @Override
                    public void writeMetrics(
                            final JSONObject target, final Phase14FrameCollector collector)
                            throws JSONException {
                        target.put("hardwarePlaneEnabled", mTreatment);
                        target.put("hardwarePlaneActive", hardwarePlaneActive);
                        target.put("hardwarePlaneActiveFrames", activeFrames);
                        target.put("backgroundDispatchDrawCount", bgDispatchDraws);
                        target.put("backgroundOnDrawCount", bgOnDraws);
                        target.put("scrollDistancePx", distance);
                    }
                });
    }
}
