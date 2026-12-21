// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowMetrics;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxView;
import org.json.JSONException;
import org.json.JSONObject;

final class Phase14ParallaxAndAdpfScenarios {
    private Phase14ParallaxAndAdpfScenarios() {}

    static Phase14AbBridge.Scenario createHwcParallaxPlane(final boolean treatment) {
        return new HwcParallaxPlaneScenario(treatment);
    }

    static Phase14AbBridge.Scenario createAdpfWorkloadHints(final boolean treatment) {
        return new AdpfWorkloadHintsScenario(treatment);
    }

    static void driveAdpfInstrumentation(
            final Instrumentation instrumentation,
            final UiAutomation automation,
            final Phase14AbActivity activity,
            final Phase14AbBridge.Session session)
            throws InterruptedException {
        AdpfWorkloadHintsScenario.driveInstrumentation(
                instrumentation, automation, activity, session);
    }

    // -------------------------------------------------------------------------
    // Scenario 5: hwc-parallax-plane
    // -------------------------------------------------------------------------

    private static final class HwcParallaxPlaneScenario implements Phase14AbBridge.Scenario {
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
        private Phase14GraphicsScenarios.ControllableListView mBackground;
        private Phase14GraphicsScenarios.ControllableListView mForeground;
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

        HwcParallaxPlaneScenario(final boolean treatment) {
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
                    (Phase14GraphicsScenarios.ControllableListView)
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
                    new LandscapeSceneAdapter(
                            ITEM_COUNT,
                            BACKGROUND_SCENE_WIDTH_PX,
                            stageH,
                            mBackgroundOnDrawCount,
                            mCountingDraws));

            mForeground =
                    (Phase14GraphicsScenarios.ControllableListView)
                            inflater.inflate(R.layout.phase14_horizontal_list, mStage, false);
            mForeground.setBackground(null);
            mForeground.setHorizontalScrollBarEnabled(false);
            mForeground.setVerticalScrollBarEnabled(false);
            mForeground.setItemViewCacheSize(4);
            mForeground.setItemPrefetchCount(1);
            mForeground.addOnScrollListener(mScrollTracker);
            mForeground.setAdapter(new ForegroundCardAdapter(ITEM_COUNT, fgCardWidthPx, stageH));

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
            final boolean isAndroid =
                    !BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment());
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

    private static final class LandscapeSceneAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidthPx;
        private final int mHeightPx;
        private final int[] mDrawCount;
        private final boolean[] mCounting;

        LandscapeSceneAdapter(
                final int count,
                final int widthPx,
                final int heightPx,
                final int[] drawCount,
                final boolean[] counting) {
            mCount = count;
            mWidthPx = widthPx;
            mHeightPx = heightPx;
            mDrawCount = drawCount;
            mCounting = counting;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final LandscapeSceneView scene =
                    convertView instanceof LandscapeSceneView
                            ? (LandscapeSceneView) convertView
                            : new LandscapeSceneView(parent.getContext());
            scene.setLayoutParams(new ViewGroup.LayoutParams(mWidthPx, mHeightPx));
            scene.configureCounters(mDrawCount, mCounting);
            scene.bind(position);
            return scene;
        }
    }

    public static final class LandscapeSceneView extends View {
        private static final int[][] SKY_COLORS = {
            {0xFF102542, 0xFF2B5876},
            {0xFF1A2A3A, 0xFF3E6B89},
            {0xFF232946, 0xFF5D5E8B},
            {0xFF16324F, 0xFF2A628F}
        };

        private final Paint mSkyPaint = new Paint();
        private final Paint mSunPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mRidgeFarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mRidgeMidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mRidgeNearPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mContourPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mFarPath = new Path();
        private final Path mMidPath = new Path();
        private final Path mNearPath = new Path();
        private int mSeed;
        private int mShaderW;
        private int mShaderH;
        private int[] mDrawCount;
        private boolean[] mCounting;

        public LandscapeSceneView(final Context context) {
            super(context);
            init();
        }

        public LandscapeSceneView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
            init();
        }

        public LandscapeSceneView(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
            init();
        }

        private void init() {
            mSunPaint.setColor(0xFFE8C57B);
            mRidgeFarPaint.setColor(0xFF243B55);
            mRidgeMidPaint.setColor(0xFF1D3248);
            mRidgeNearPaint.setColor(0xFF132232);
            mContourPaint.setColor(0x33F1EFEA);
            mContourPaint.setStrokeWidth(2f);
        }

        void configureCounters(final int[] drawCount, final boolean[] counting) {
            mDrawCount = drawCount;
            mCounting = counting;
        }

        void bind(final int seed) {
            mSeed = seed;
            mShaderW = -1;
            mShaderH = -1;
            rebuildRidges(getWidth(), getHeight());
            invalidate();
        }

        @Override
        protected void onSizeChanged(final int w, final int h, final int oldw, final int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            updateShader(w, h);
            rebuildRidges(w, h);
        }

        private void updateShader(final int w, final int h) {
            if (w <= 0 || h <= 0) {
                return;
            }
            if (w == mShaderW && h == mShaderH && mSkyPaint.getShader() != null) {
                return;
            }
            mShaderW = w;
            mShaderH = h;
            final int[] pair = SKY_COLORS[mSeed % SKY_COLORS.length];
            mSkyPaint.setShader(
                    new LinearGradient(0f, 0f, 0f, h, pair[0], pair[1], Shader.TileMode.CLAMP));
        }

        private void rebuildRidges(final int w, final int h) {
            if (w <= 0 || h <= 0) {
                return;
            }
            buildRidgePath(mFarPath, w, h, 0.44f, 0.12f, mSeed * 0.7);
            buildRidgePath(mMidPath, w, h, 0.58f, 0.11f, mSeed * 1.1 + 1.3);
            buildRidgePath(mNearPath, w, h, 0.72f, 0.09f, mSeed * 1.5 + 2.7);
        }

        private static void buildRidgePath(
                final Path path,
                final int w,
                final int h,
                final float baseFraction,
                final float ampFraction,
                final double phaseOffset) {
            path.rewind();
            path.moveTo(0f, h);
            final int segments = 16;
            for (int i = 0; i <= segments; i++) {
                final float x = (float) w * i / (float) segments;
                final double angle = phaseOffset + i * 0.55;
                final float y =
                        h * (baseFraction - ampFraction * (float) (0.5 + 0.5 * Math.sin(angle)));
                path.lineTo(x, y);
            }
            path.lineTo(w, h);
            path.close();
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            if (mDrawCount != null && mCounting != null && mCounting[0]) {
                mDrawCount[0]++;
            }
            final int w = getWidth();
            final int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            updateShader(w, h);
            if (mFarPath.isEmpty()) {
                rebuildRidges(w, h);
            }
            canvas.drawRect(0f, 0f, w, h, mSkyPaint);
            final float sunX = w * (0.22f + 0.14f * (mSeed % 4));
            canvas.drawCircle(sunX, h * 0.24f, Math.min(w, h) * 0.09f, mSunPaint);
            canvas.drawPath(mFarPath, mRidgeFarPaint);
            canvas.drawPath(mMidPath, mRidgeMidPaint);
            canvas.drawPath(mNearPath, mRidgeNearPaint);
            for (int line = 0; line < 6; line++) {
                final float y = h * (0.78f + line * 0.035f);
                canvas.drawLine(0f, y, w, y, mContourPaint);
            }
        }
    }

    private static final class ForegroundCardAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidthPx;
        private final int mHeightPx;

        ForegroundCardAdapter(final int count, final int widthPx, final int heightPx) {
            mCount = count;
            mWidthPx = widthPx;
            mHeightPx = heightPx;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final ForegroundOverlayCardView card =
                    convertView instanceof ForegroundOverlayCardView
                            ? (ForegroundOverlayCardView) convertView
                            : new ForegroundOverlayCardView(parent.getContext());
            card.setLayoutParams(new ViewGroup.LayoutParams(mWidthPx, mHeightPx));
            card.bind(position);
            return card;
        }
    }

    public static final class ForegroundOverlayCardView extends View {
        private final Paint mCardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mStripePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mCardRect = new RectF();
        private final RectF mStripeRect = new RectF();
        private String mLabel = "";

        public ForegroundOverlayCardView(final Context context) {
            super(context);
            init(context);
        }

        public ForegroundOverlayCardView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
            init(context);
        }

        public ForegroundOverlayCardView(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
            init(context);
        }

        private void init(final Context context) {
            final float density = context.getResources().getDisplayMetrics().density;
            mCardPaint.setColor(0xFFF6F2EA);
            mStripePaint.setColor(0xFFC46D3B);
            mTextPaint.setColor(0xFF16212C);
            mTextPaint.setTypeface(Typeface.DEFAULT_BOLD);
            mTextPaint.setTextSize(16f * density);
        }

        void bind(final int position) {
            mLabel = "Scene " + (position + 1);
            invalidate();
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            final int w = getWidth();
            final int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            final float marginH = 16f;
            final float top = h * 0.34f;
            final float bottom = h * 0.68f;
            mCardRect.set(marginH, top, w - marginH, bottom);
            canvas.drawRoundRect(mCardRect, 20f, 20f, mCardPaint);
            mStripeRect.set(marginH + 18f, top + 24f, w - marginH - 18f, top + 46f);
            canvas.drawRoundRect(mStripeRect, 10f, 10f, mStripePaint);
            canvas.drawText(mLabel, marginH + 22f, top + 108f, mTextPaint);
        }
    }

    // -------------------------------------------------------------------------
    // Scenario 6: adpf-workload-hints
    // -------------------------------------------------------------------------

    private static final class AdpfWorkloadHintsScenario implements Phase14AbBridge.Scenario {
        private static final int ITEM_COUNT = 300;
        private static final int CARD_HEIGHT_DP = 112;
        private static final int WARMUP_FRAMES = 12;
        private static final int BURST_COUNT = 5;
        private static final int BURST_SLICE_FRAMES = 6;
        private static final long IDLE_DWELL_MS = 1500L;
        private static final long BURST_SETTLE_MS = 650L;
        private static final int JUMP_DELTA_ITEMS = 35;

        private final boolean mTreatment;
        private final Phase14AbBridge.ScrollDistanceTracker mScrollTracker =
                new Phase14AbBridge.ScrollDistanceTracker();
        private Phase14GraphicsScenarios.ControllableListView mListView;
        private AdpfWorkloadHintSink mAdpfSink;
        private int mWarmupFrames;
        private boolean mReadySignaled;
        private int mGestureX;
        private int mGestureStartY;
        private int mGestureTopSafeY;

        AdpfWorkloadHintsScenario(final boolean treatment) {
            mTreatment = treatment;
        }

        @Override
        public void mount(
                final Phase14AbBridge.Session session,
                final Phase14AbActivity activity,
                final FrameLayout root) {
            final LayoutInflater inflater = LayoutInflater.from(activity);
            mListView =
                    (Phase14GraphicsScenarios.ControllableListView)
                            inflater.inflate(R.layout.phase14_vertical_list, root, false);
            mListView.setItemViewCacheSize(0);
            mListView.setItemPrefetchEnabled(false);
            mListView.setItemPrefetchCount(0);
            mListView.addOnScrollListener(mScrollTracker);
            if (mTreatment) {
                mAdpfSink = AdpfWorkloadHintSink.create();
                mListView.setWorkloadHintSink(mAdpfSink);
            } else {
                mListView.setWorkloadHintSink(null);
            }
            final DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
            final int cardHeightPx = Math.max(1, Math.round(CARD_HEIGHT_DP * metrics.density));
            final int fallbackWidthPx = Math.max(360, metrics.widthPixels);
            mListView.setAdapter(
                    new HeavyListingAdapter(ITEM_COUNT, cardHeightPx, fallbackWidthPx));
            root.addView(
                    mListView,
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
        }

        @Override
        public void onFrame(final Phase14AbBridge.Session session, final long frameTimeNanos) {
            if (mListView == null || mListView.getChildCount() == 0 || mReadySignaled) {
                return;
            }
            if (!BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment())
                    && !session.activity().hasWindowFocus()) {
                return;
            }
            mWarmupFrames++;
            if (mWarmupFrames >= WARMUP_FRAMES) {
                computeTouchBounds(session.activity());
                mReadySignaled = true;
                // Stop the Choreographer callback loop so 1,500 ms dwells are genuinely idle.
                session.stopFrameLoop();
                session.markInputReady();
            }
        }

        @Override
        public void destroy() {
            closeSink();
        }

        void closeSink() {
            if (mListView != null) {
                mListView.setWorkloadHintSink(null);
            }
            if (mAdpfSink != null) {
                mAdpfSink.close();
                mAdpfSink = null;
            }
        }

        private void computeTouchBounds(final Phase14AbActivity activity) {
            final int[] origin = new int[2];
            mListView.getLocationOnScreen(origin);
            final WindowMetrics metrics = activity.getWindowManager().getCurrentWindowMetrics();
            final Rect bounds = metrics.getBounds();
            final Insets gestures =
                    metrics.getWindowInsets().getInsets(WindowInsets.Type.systemGestures());
            final int safeLeft = Math.max(origin[0], bounds.left + gestures.left);
            final int safeRight =
                    Math.min(origin[0] + mListView.getWidth(), bounds.right - gestures.right);
            final int safeTop = Math.max(origin[1], bounds.top + gestures.top) + 48;
            final int safeBottom =
                    Math.min(origin[1] + mListView.getHeight(), bounds.bottom - gestures.bottom)
                            - 48;
            if (safeRight <= safeLeft || safeBottom - safeTop < 320) {
                throw new IllegalStateException(
                        "Insufficient gesture-safe vertical viewport for adpf-workload-hints");
            }
            mGestureX = (safeLeft + safeRight) / 2;
            mGestureStartY = safeBottom;
            mGestureTopSafeY = safeTop;
        }

        static void driveInstrumentation(
                final Instrumentation instrumentation,
                final UiAutomation automation,
                final Phase14AbActivity activity,
                final Phase14AbBridge.Session session)
                throws InterruptedException {
            final AdpfWorkloadHintsScenario scenario =
                    (AdpfWorkloadHintsScenario) session.scenario();

            final CountDownLatch started = new CountDownLatch(1);
            activity.runOnUiThread(() -> {
                scenario.mScrollTracker.start();
                session.beginMeasurement(System.nanoTime());
                started.countDown();
            });
            if (!started.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out starting ADPF measurement");
            }

            final long[] burstStarts = new long[BURST_COUNT];
            final long[] burstEnds = new long[BURST_COUNT];

            for (int burst = 0; burst < BURST_COUNT; burst++) {
                // Ensure the collection is fully stopped before starting the 1,500 ms idle dwell.
                instrumentation.runOnMainSync(() -> scenario.mListView.stopScroll());
                SystemClock.sleep(IDLE_DWELL_MS);

                burstStarts[burst] = System.nanoTime();
                if ((burst & 1) == 0) {
                    injectTouchAndFastFling(automation, scenario);
                } else {
                    instrumentation.runOnMainSync(() -> {
                        final int first = Math.max(0, scenario.mListView.getFirstVisiblePosition());
                        final int target = Math.min(ITEM_COUNT - 10, first + JUMP_DELTA_ITEMS);
                        scenario.mListView.smoothScrollToPosition(target);
                    });
                }
                SystemClock.sleep(BURST_SETTLE_MS);
                burstEnds[burst] = System.nanoTime();
            }

            activity.runOnUiThread(() -> {
                scenario.mListView.stopScroll();
                scenario.mScrollTracker.stop();
                final boolean available = AdpfWorkloadHintSink.isAvailable();
                final boolean sessionActive =
                        scenario.mAdpfSink != null && scenario.mAdpfSink.isActive();
                final int dispatched =
                        scenario.mAdpfSink == null
                                ? 0
                                : scenario.mAdpfSink.getDispatchedHintCount();
                final int accepted =
                        scenario.mAdpfSink == null ? 0 : scenario.mAdpfSink.getAcceptedHintCount();
                final int rateLimited =
                        scenario.mAdpfSink == null
                                ? 0
                                : scenario.mAdpfSink.getRateLimitedHintCount();
                final int lastResultCode =
                        scenario.mAdpfSink == null
                                ? AdpfWorkloadHintSink.RESULT_UNAVAILABLE
                                : scenario.mAdpfSink.getLastResultCode();
                final long scrollDistance = scenario.mScrollTracker.totalPx();
                final boolean api36Plus =
                        !BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment())
                                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA;
                final boolean adpfOk =
                        !api36Plus
                                || (scenario.mTreatment
                                        ? (available && sessionActive && dispatched >= BURST_COUNT)
                                        : (!sessionActive && dispatched == 0));
                final boolean valid = adpfOk && scrollDistance > 0L;
                final String detail =
                        valid
                                ? ""
                                : "treatment="
                                        + scenario.mTreatment
                                        + " adpfAvailable="
                                        + available
                                        + " adpfSessionActive="
                                        + sessionActive
                                        + " dispatched="
                                        + dispatched
                                        + " scrollDistancePx="
                                        + scrollDistance;

                session.completeMeasurement(
                        System.nanoTime(),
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
                                collector.writeBurstSliceMetrics(
                                        target,
                                        burstStarts,
                                        burstEnds,
                                        BURST_COUNT,
                                        BURST_SLICE_FRAMES);
                                target.put("adpfEnabled", scenario.mTreatment);
                                target.put("adpfAvailable", available);
                                target.put("adpfSessionActive", sessionActive);
                                target.put("adpfDispatchedHints", dispatched);
                                target.put("adpfAcceptedHints", accepted);
                                target.put("adpfRateLimitedHints", rateLimited);
                                target.put("adpfLastResultCode", lastResultCode);
                                target.put("burstCycleCount", BURST_COUNT);
                                target.put("scrollDistancePx", scrollDistance);
                            }

                            @Override
                            public void cleanup() {
                                scenario.closeSink();
                            }
                        });
            });
        }

        private static void injectTouchAndFastFling(
                final UiAutomation automation, final AdpfWorkloadHintsScenario scenario) {
            final float x = scenario.mGestureX;
            final float safeSpan = scenario.mGestureStartY - scenario.mGestureTopSafeY;
            final float slowStep = Math.min(10f, (safeSpan * 0.25f) / 22f);
            final float fastStep = Math.min(60f, (safeSpan * 0.55f) / 6f);
            final long downTime = SystemClock.uptimeMillis();
            long lastEventTime = downTime;
            float y = scenario.mGestureStartY;
            Phase14TouchPredictionScenario.injectTouch(
                    automation, downTime, downTime, MotionEvent.ACTION_DOWN, x, y);

            // Drag 220 ms slowly + 60 ms fast (>250 ms cooldown) so BOTH TOUCH_DOWN and FLING_START
            // fire when launching into a >= 1000 dp/s fling.
            for (int step = 0; step < 28; step++) {
                final long targetMs = downTime + (step + 1L) * 10L;
                final long sleepMs = targetMs - SystemClock.uptimeMillis();
                if (sleepMs > 0L) {
                    SystemClock.sleep(sleepMs);
                }
                while (SystemClock.uptimeMillis() <= lastEventTime) {
                    SystemClock.sleep(1L);
                }
                y = Math.max(scenario.mGestureTopSafeY, y - (step < 22 ? slowStep : fastStep));
                lastEventTime = SystemClock.uptimeMillis();
                Phase14TouchPredictionScenario.injectTouch(
                        automation, downTime, lastEventTime, MotionEvent.ACTION_MOVE, x, y);
            }
            while (SystemClock.uptimeMillis() <= lastEventTime) {
                SystemClock.sleep(1L);
            }
            Phase14TouchPredictionScenario.injectTouch(
                    automation, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y);
        }
    }

    private static final class HeavyListingAdapter extends BaseAdapter {
        private final int mCount;
        private final int mCardHeightPx;
        private final int mFallbackWidthPx;

        HeavyListingAdapter(final int count, final int cardHeightPx, final int fallbackWidthPx) {
            mCount = count;
            mCardHeightPx = cardHeightPx;
            mFallbackWidthPx = fallbackWidthPx;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final StyledListing view =
                    convertView instanceof StyledListing
                            ? (StyledListing) convertView
                            : new StyledListing(parent.getContext());
            final int width = parent.getWidth() > 0 ? parent.getWidth() : mFallbackWidthPx;
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mCardHeightPx));
            view.setBackgroundColor((position & 1) == 0 ? 0xFF1F2A36 : 0xFF283645);
            view.bind(position, position % 7 + 1, width, null);
            return view;
        }
    }
}
