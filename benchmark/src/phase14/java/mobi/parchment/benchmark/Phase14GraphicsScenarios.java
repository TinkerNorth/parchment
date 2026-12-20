// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.BlurEffects;
import mobi.parchment.widget.adapterview.ChildTouchGestureListener;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.json.JSONException;
import org.json.JSONObject;

final class Phase14GraphicsScenarios {
    private Phase14GraphicsScenarios() {}

    static Phase14AbBridge.Scenario createAgslCarouselMask(final boolean treatment) {
        return new AgslCarouselMaskScenario(treatment);
    }

    static Phase14AbBridge.Scenario createDownsampledBlur(final boolean treatment) {
        return new DownsampledBlurScenario(treatment);
    }

    static Phase14AbBridge.Scenario createFlingLayerCache(final boolean treatment) {
        return new FlingLayerCacheScenario(treatment);
    }

    public static final class ControllableListView extends ListView<BaseAdapter> {
        ChildTouchGestureListener mController;
        private int[] mDispatchDrawCounter;
        private boolean[] mCountingDispatchDraw;

        public ControllableListView(final Context context) {
            super(context);
        }

        public ControllableListView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        public ControllableListView(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
        }

        void configureDispatchDrawCounter(final int[] counter, final boolean[] enabled) {
            mDispatchDrawCounter = counter;
            mCountingDispatchDraw = enabled;
        }

        @Override
        protected void dispatchDraw(final Canvas canvas) {
            if (mDispatchDrawCounter != null
                    && mCountingDispatchDraw != null
                    && mCountingDispatchDraw[0]) {
                mDispatchDrawCounter[0]++;
            }
            super.dispatchDraw(canvas);
        }

        @Override
        protected AdapterViewInitializer<View> createAdapterViewInitializer(
                final Context context,
                final boolean pager,
                final AdapterViewManager views,
                final LayoutManager<View> manager,
                final boolean vertical,
                final Drawable divider,
                final int size) {
            final AdapterViewInitializer<View> initializer =
                    super.createAdapterViewInitializer(
                            context, pager, views, manager, vertical, divider, size);
            mController = initializer.getChildTouchListener();
            return initializer;
        }
    }

    public static final class BenchmarkCarouselView extends MaskedCarouselView<BaseAdapter> {
        ChildTouchGestureListener mController;

        public BenchmarkCarouselView(final Context context) {
            super(context);
        }

        public BenchmarkCarouselView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        public BenchmarkCarouselView(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
        }

        @Override
        protected AdapterViewInitializer<View> createAdapterViewInitializer(
                final Context context,
                final boolean pager,
                final AdapterViewManager views,
                final LayoutManager<View> manager,
                final boolean vertical,
                final Drawable divider,
                final int size) {
            final AdapterViewInitializer<View> initializer =
                    super.createAdapterViewInitializer(
                            context, pager, views, manager, vertical, divider, size);
            mController = initializer.getChildTouchListener();
            return initializer;
        }
    }

    // -------------------------------------------------------------------------
    // Scenario 2: agsl-carousel-mask
    // -------------------------------------------------------------------------

    private static final class AgslCarouselMaskScenario implements Phase14AbBridge.Scenario {
        private static final int ITEM_COUNT = 60;
        private static final int WARMUP_FRAMES = 18;
        private static final int DRAG_FRAMES = 96;
        private static final int MAX_FLING_FRAMES = 200;
        private static final int SETTLE_QUIET_FRAMES = 6;
        private static final float FLING_VELOCITY_PX_PER_SEC = 5400f;

        private final boolean mTreatment;
        private final Phase14AbBridge.ScrollDistanceTracker mScrollTracker =
                new Phase14AbBridge.ScrollDistanceTracker();
        private BenchmarkCarouselView mCarousel;
        private int mStep;
        private int mMeasuredFrames;
        private int mDragStepPx;
        private boolean mFlingLaunched;
        private int mFlingFrames;
        private int mQuietFrames;
        private boolean mObservedMaskActive;

        AgslCarouselMaskScenario(final boolean treatment) {
            mTreatment = treatment;
        }

        @Override
        public void mount(
                final Phase14AbBridge.Session session,
                final Phase14AbActivity activity,
                final FrameLayout root) {
            final LayoutInflater inflater = LayoutInflater.from(activity);
            mCarousel =
                    (BenchmarkCarouselView)
                            inflater.inflate(R.layout.phase14_carousel, root, false);
            mCarousel.setHardwareShaderMaskingEnabled(mTreatment);
            mCarousel.addOnScrollListener(mScrollTracker);
            final float density = activity.getResources().getDisplayMetrics().density;
            final int cardHeightPx =
                    activity.getResources().getDimensionPixelSize(R.dimen.phase14_carousel_height);
            final int cardWidthPx =
                    activity.getResources()
                            .getDimensionPixelSize(R.dimen.phase14_carousel_card_width);
            mDragStepPx = Math.max(12, Math.round(21f * density));
            mCarousel.setAdapter(new CarouselCardAdapter(ITEM_COUNT, cardWidthPx, cardHeightPx));
            final FrameLayout.LayoutParams params =
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, cardHeightPx, Gravity.CENTER);
            root.addView(mCarousel, params);
        }

        @Override
        public void onFrame(final Phase14AbBridge.Session session, final long frameTimeNanos) {
            if (mCarousel == null || mCarousel.getChildCount() == 0) {
                return;
            }
            if (mStep < WARMUP_FRAMES) {
                if (mStep < WARMUP_FRAMES / 2) {
                    mCarousel.scrollByPixels(12);
                } else if (mStep < WARMUP_FRAMES - 2) {
                    mCarousel.scrollByPixels(-12);
                } else if (mStep == WARMUP_FRAMES - 2) {
                    mCarousel.scrollToPosition(0);
                }
                mStep++;
                return;
            }
            if (!session.isMeasuring()) {
                mObservedMaskActive = mCarousel.isHardwareShaderMaskingActive();
                mScrollTracker.start();
                session.beginMeasurement(frameTimeNanos);
            }
            if (mMeasuredFrames < DRAG_FRAMES) {
                mCarousel.scrollByPixels(mDragStepPx);
                mScrollTracker.consumeFrameDeltaPx();
                mMeasuredFrames++;
                return;
            }
            if (!mFlingLaunched) {
                launchHorizontalFling(mCarousel, FLING_VELOCITY_PX_PER_SEC);
                mFlingLaunched = true;
                return;
            }
            final long delta = mScrollTracker.consumeFrameDeltaPx();
            if (delta == 0L) {
                mQuietFrames++;
            } else {
                mQuietFrames = 0;
            }
            mFlingFrames++;
            if (mQuietFrames >= SETTLE_QUIET_FRAMES || mFlingFrames >= MAX_FLING_FRAMES) {
                mScrollTracker.stop();
                final long distance = mScrollTracker.totalPx();
                final boolean maskActiveEnd = mCarousel.isHardwareShaderMaskingActive();
                final boolean maskActive = mObservedMaskActive && maskActiveEnd;
                final boolean isAndroid =
                        !BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment());
                final boolean expectedMatch = !isAndroid || (maskActive == mTreatment);
                final boolean valid = expectedMatch && distance > 0L;
                final String detail =
                        valid
                                ? ""
                                : "agslMaskActive="
                                        + maskActive
                                        + " expected="
                                        + mTreatment
                                        + " scrollDistancePx="
                                        + distance;
                final float cornerRadiusPx = mCarousel.getCardCornerRadius();
                final boolean flingSettled = mQuietFrames >= SETTLE_QUIET_FRAMES;
                session.completeMeasurement(
                        frameTimeNanos,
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
                                target.put("agslMaskEnabled", mTreatment);
                                target.put("agslMaskActive", maskActive);
                                target.put("cardCornerRadiusPx", (double) cornerRadiusPx);
                                target.put("flingSettled", flingSettled);
                                target.put("scrollDistancePx", distance);
                            }
                        });
            }
        }

        private static void launchHorizontalFling(
                final BenchmarkCarouselView carousel, final float velocityPxPerSec) {
            final long now = SystemClock.uptimeMillis();
            final float cy = Math.max(1f, carousel.getHeight() * 0.5f);
            final MotionEvent down =
                    MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 640f, cy, 0);
            final MotionEvent move =
                    MotionEvent.obtain(now, now + 10L, MotionEvent.ACTION_MOVE, 520f, cy, 0);
            try {
                carousel.mController.onDown(down);
                carousel.mController.onFling(down, move, -velocityPxPerSec, 0f);
                carousel.mController.onUp();
            } finally {
                down.recycle();
                move.recycle();
            }
        }
    }

    private static final class CarouselCardAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidthPx;
        private final int mHeightPx;

        CarouselCardAdapter(final int count, final int widthPx, final int heightPx) {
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
            final CarouselCardView card =
                    convertView instanceof CarouselCardView
                            ? (CarouselCardView) convertView
                            : new CarouselCardView(parent.getContext());
            card.setLayoutParams(new ViewGroup.LayoutParams(mWidthPx, mHeightPx));
            card.bind(position);
            return card;
        }
    }

    public static final class CarouselCardView extends View {
        private static final int[][] GRADIENTS = {
            {0xFF173F5F, 0xFF20639B},
            {0xFF2B5876, 0xFF4E4376},
            {0xFF134E5E, 0xFF71B280},
            {0xFF614385, 0xFF516395},
            {0xFF8E2DE2, 0xFF4A00E0},
            {0xFF833AB4, 0xFFFD1D1D},
            {0xFF1D4350, 0xFFA43931},
            {0xFF0F2027, 0xFF2C5364}
        };

        private final Paint mBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mOverlayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mBadgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mTitlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mSubPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mBadgeRect = new RectF();
        private final RectF mAccentRect = new RectF();
        private int mColorStart;
        private int mColorEnd;
        private int mLastShaderWidth;
        private int mLastShaderHeight;
        private String mTitle = "";
        private String mBadge = "";

        public CarouselCardView(final Context context) {
            super(context);
            init(context);
        }

        public CarouselCardView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
            init(context);
        }

        public CarouselCardView(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
            init(context);
        }

        private void init(final Context context) {
            final float density = context.getResources().getDisplayMetrics().density;
            mOverlayPaint.setColor(0x38FFFFFF);
            mBadgePaint.setColor(0xCC111827);
            mTitlePaint.setColor(Color.WHITE);
            mTitlePaint.setTypeface(Typeface.DEFAULT_BOLD);
            mTitlePaint.setTextSize(17f * density);
            mSubPaint.setColor(0xFFE5E7EB);
            mSubPaint.setTextSize(12f * density);
        }

        void bind(final int position) {
            final int[] pair = GRADIENTS[position % GRADIENTS.length];
            mColorStart = pair[0];
            mColorEnd = pair[1];
            mLastShaderWidth = -1;
            mLastShaderHeight = -1;
            mTitle = "Coastal #" + position;
            mBadge = "AGSL " + (position % 9 + 1);
            invalidate();
        }

        @Override
        protected void onSizeChanged(final int w, final int h, final int oldw, final int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            updateShader(w, h);
        }

        private void updateShader(final int w, final int h) {
            if (w <= 0 || h <= 0) {
                return;
            }
            if (w == mLastShaderWidth && h == mLastShaderHeight && mBgPaint.getShader() != null) {
                return;
            }
            mLastShaderWidth = w;
            mLastShaderHeight = h;
            mBgPaint.setShader(
                    new LinearGradient(
                            0f, 0f, w, h, mColorStart, mColorEnd, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            final int w = getWidth();
            final int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            updateShader(w, h);
            canvas.drawRect(0f, 0f, w, h, mBgPaint);
            canvas.drawCircle(w * 0.78f, h * 0.28f, Math.min(w, h) * 0.26f, mOverlayPaint);
            mAccentRect.set(w * 0.08f, h * 0.52f, w * 0.92f, h * 0.72f);
            canvas.drawRoundRect(mAccentRect, 14f, 14f, mOverlayPaint);
            mBadgeRect.set(w * 0.08f, h * 0.08f, w * 0.56f, h * 0.20f);
            canvas.drawRoundRect(mBadgeRect, 16f, 16f, mBadgePaint);
            canvas.drawText(mBadge, w * 0.14f, h * 0.16f, mSubPaint);
            canvas.drawText(mTitle, w * 0.08f, h * 0.86f, mTitlePaint);
        }
    }

    // -------------------------------------------------------------------------
    // Scenario 3: downsampled-blur
    // -------------------------------------------------------------------------

    private static final class DownsampledBlurScenario implements Phase14AbBridge.Scenario {
        private static final int ITEM_COUNT = 60;
        private static final int CONTAINER_HEIGHT_DP = 480;
        private static final int BLUR_RADIUS_DP = 24;
        private static final int CARD_HEIGHT_DP = 136;
        private static final int WARMUP_FRAMES = 16;
        private static final int MEASURE_FRAMES = 180;
        private static final int SCROLL_PX_PER_FRAME = 10;

        private final boolean mTreatment;
        private final Phase14AbBridge.ScrollDistanceTracker mScrollTracker =
                new Phase14AbBridge.ScrollDistanceTracker();
        private BlurBackdropFrameLayout mBlurHost;
        private ControllableListView mListView;
        private float mBlurRadiusPx;
        private int mStep;
        private int mMeasuredFrames;
        private boolean mFullResBlurApplied;

        DownsampledBlurScenario(final boolean treatment) {
            mTreatment = treatment;
        }

        @Override
        public void mount(
                final Phase14AbBridge.Session session,
                final Phase14AbActivity activity,
                final FrameLayout root) {
            final float density = activity.getResources().getDisplayMetrics().density;
            final int containerHeightPx = Math.max(1, Math.round(CONTAINER_HEIGHT_DP * density));
            final int cardHeightPx = Math.max(1, Math.round(CARD_HEIGHT_DP * density));
            mBlurRadiusPx = BLUR_RADIUS_DP * density;

            mBlurHost = new BlurBackdropFrameLayout(activity);
            final LayoutInflater inflater = LayoutInflater.from(activity);
            mListView =
                    (ControllableListView)
                            inflater.inflate(R.layout.phase14_vertical_list, mBlurHost, false);
            mListView.setItemViewCacheSize(4);
            mListView.setItemPrefetchCount(2);
            mListView.addOnScrollListener(mScrollTracker);
            mListView.setAdapter(new RichBlurCardAdapter(ITEM_COUNT, cardHeightPx));
            mBlurHost.addView(
                    mListView,
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));

            if (mTreatment) {
                BlurEffects.clear(mListView);
                mBlurHost.configureDownsampledBlur(mListView, mBlurRadiusPx);
                mFullResBlurApplied = false;
            } else {
                mBlurHost.configureFullResBlur(mListView);
                mFullResBlurApplied = BlurEffects.apply(mListView, mBlurRadiusPx);
            }

            root.addView(
                    mBlurHost,
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            containerHeightPx,
                            Gravity.CENTER));
        }

        @Override
        public void onFrame(final Phase14AbBridge.Session session, final long frameTimeNanos) {
            if (mListView == null || mListView.getChildCount() == 0) {
                return;
            }
            if (mStep < WARMUP_FRAMES) {
                mListView.scrollByPixels(SCROLL_PX_PER_FRAME);
                mBlurHost.invalidate();
                mStep++;
                return;
            }
            if (!session.isMeasuring()) {
                mBlurHost.resetDrawCount();
                mScrollTracker.start();
                session.beginMeasurement(frameTimeNanos);
            }
            if (mMeasuredFrames < MEASURE_FRAMES) {
                mListView.scrollByPixels(SCROLL_PX_PER_FRAME);
                mBlurHost.invalidate();
                mMeasuredFrames++;
                return;
            }
            mScrollTracker.stop();
            final long distance = mScrollTracker.totalPx();
            final int downsampledDraws = mBlurHost.downsampledDrawCount();
            final boolean isAndroid =
                    !BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment());
            final boolean blurPathOk =
                    !isAndroid
                            || (mTreatment
                                    ? downsampledDraws >= MEASURE_FRAMES / 2
                                    : (mFullResBlurApplied && downsampledDraws == 0));
            final boolean valid = blurPathOk && distance > 0L;
            final String detail =
                    valid
                            ? ""
                            : "treatment="
                                    + mTreatment
                                    + " fullResBlurApplied="
                                    + mFullResBlurApplied
                                    + " downsampledDraws="
                                    + downsampledDraws
                                    + " scrollDistancePx="
                                    + distance;
            final double scale = mTreatment ? BlurEffects.DEFAULT_DOWNSAMPLE_SCALE : 1.0;
            session.completeMeasurement(
                    frameTimeNanos,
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
                            target.put("blurRadiusPx", (double) mBlurRadiusPx);
                            target.put("downsampledScale", scale);
                            target.put("downsampledDrawCount", downsampledDraws);
                            target.put("fullResBlurApplied", mFullResBlurApplied);
                            target.put("scrollDistancePx", distance);
                        }
                    });
        }
    }

    public static final class BlurBackdropFrameLayout extends FrameLayout {
        private final BlurEffects.DownsampledBlur mDownsampledBlur =
                new BlurEffects.DownsampledBlur(BlurEffects.DEFAULT_DOWNSAMPLE_SCALE);
        private View mSource;
        private boolean mUseDownsampled;
        private float mRadiusPx;
        private int mDownsampledDrawCount;

        public BlurBackdropFrameLayout(final Context context) {
            super(context);
            setWillNotDraw(false);
        }

        public BlurBackdropFrameLayout(final Context context, final AttributeSet attrs) {
            super(context, attrs);
            setWillNotDraw(false);
        }

        public BlurBackdropFrameLayout(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
            setWillNotDraw(false);
        }

        void configureDownsampledBlur(final View source, final float radiusPx) {
            mSource = source;
            mRadiusPx = radiusPx;
            mUseDownsampled = true;
        }

        void configureFullResBlur(final View source) {
            mSource = source;
            mRadiusPx = 0f;
            mUseDownsampled = false;
        }

        void resetDrawCount() {
            mDownsampledDrawCount = 0;
        }

        int downsampledDrawCount() {
            return mDownsampledDrawCount;
        }

        @Override
        public void onDescendantInvalidated(final View child, final View target) {
            super.onDescendantInvalidated(child, target);
            if (mUseDownsampled) {
                invalidate();
            }
        }

        @Override
        protected void dispatchDraw(final Canvas canvas) {
            if (mUseDownsampled && mSource != null && mRadiusPx > 0f) {
                if (mDownsampledBlur.draw(canvas, mSource, mRadiusPx)) {
                    mDownsampledDrawCount++;
                    return;
                }
            }
            super.dispatchDraw(canvas);
        }

        @Override
        protected void onDetachedFromWindow() {
            mDownsampledBlur.discard();
            super.onDetachedFromWindow();
        }
    }

    private static final class RichBlurCardAdapter extends BaseAdapter {
        private final int mCount;
        private final int mCardHeightPx;

        RichBlurCardAdapter(final int count, final int cardHeightPx) {
            mCount = count;
            mCardHeightPx = cardHeightPx;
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
            final CarouselCardView card =
                    convertView instanceof CarouselCardView
                            ? (CarouselCardView) convertView
                            : new CarouselCardView(parent.getContext());
            card.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mCardHeightPx));
            card.bind(position);
            return card;
        }
    }

    // -------------------------------------------------------------------------
    // Scenario 4: fling-layer-cache
    // -------------------------------------------------------------------------

    private static final class FlingLayerCacheScenario implements Phase14AbBridge.Scenario {
        private static final int ITEM_COUNT = 400;
        private static final int CARD_HEIGHT_DP = 148;
        private static final int WARMUP_FRAMES = 14;
        private static final int WARMUP_QUIET_FRAMES = 6;
        private static final int SETTLE_QUIET_FRAMES = 8;
        private static final int MAX_FLING_FRAMES = 240;
        private static final float FLING_VELOCITY_PX_PER_SEC = 6500f;

        private final boolean mTreatment;
        private final Phase14AbBridge.ScrollDistanceTracker mScrollTracker =
                new Phase14AbBridge.ScrollDistanceTracker();
        private final int[] mChildOnDrawCount = new int[1];
        private final boolean[] mCountingDraws = new boolean[1];
        private ControllableListView mListView;
        private int mStep;
        private boolean mFlingLaunched;
        private int mFlingFrames;
        private int mQuietFrames;
        private int mPeakCachedLayers;

        FlingLayerCacheScenario(final boolean treatment) {
            mTreatment = treatment;
        }

        @Override
        public void mount(
                final Phase14AbBridge.Session session,
                final Phase14AbActivity activity,
                final FrameLayout root) {
            final LayoutInflater inflater = LayoutInflater.from(activity);
            mListView =
                    (ControllableListView)
                            inflater.inflate(R.layout.phase14_vertical_list, root, false);
            mListView.setClipChildren(true);
            mListView.setItemViewCacheSize(6);
            mListView.setItemPrefetchCount(2);
            mListView.setFlingLayerCachingEnabled(mTreatment);
            mListView.addOnScrollListener(mScrollTracker);
            final int cardHeightPx =
                    Math.max(
                            1,
                            Math.round(
                                    CARD_HEIGHT_DP
                                            * activity.getResources().getDisplayMetrics().density));
            mListView.setAdapter(
                    new SparklineCardAdapter(
                            ITEM_COUNT, cardHeightPx, mChildOnDrawCount, mCountingDraws));
            root.addView(
                    mListView,
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
        }

        @Override
        public void onFrame(final Phase14AbBridge.Session session, final long frameTimeNanos) {
            if (mListView == null || mListView.getChildCount() == 0) {
                return;
            }
            if (mStep < WARMUP_FRAMES) {
                if (mStep < WARMUP_FRAMES / 2) {
                    mListView.scrollByPixels(16);
                } else {
                    mListView.scrollByPixels(-16);
                }
                mStep++;
                return;
            }
            if (mStep < WARMUP_FRAMES + WARMUP_QUIET_FRAMES) {
                if (mStep == WARMUP_FRAMES) {
                    mListView.scrollToPosition(0);
                }
                mStep++;
                return;
            }
            if (!mFlingLaunched) {
                mChildOnDrawCount[0] = 0;
                mCountingDraws[0] = true;
                mPeakCachedLayers = 0;
                mScrollTracker.start();
                session.beginMeasurement(frameTimeNanos);
                launchVerticalFling(mListView, FLING_VELOCITY_PX_PER_SEC);
                mFlingLaunched = true;
                return;
            }
            final int liveLayers = mListView.getCachedFlingLayerCount();
            if (liveLayers > mPeakCachedLayers) {
                mPeakCachedLayers = liveLayers;
            }
            final long delta = mScrollTracker.consumeFrameDeltaPx();
            if (delta == 0L) {
                mQuietFrames++;
            } else {
                mQuietFrames = 0;
            }
            mFlingFrames++;
            if ((mQuietFrames >= SETTLE_QUIET_FRAMES && mScrollTracker.totalPx() > 0L)
                    || mFlingFrames >= MAX_FLING_FRAMES) {
                mCountingDraws[0] = false;
                mScrollTracker.stop();
                final int postSettleLayers = mListView.getCachedFlingLayerCount();
                final int childDraws = mChildOnDrawCount[0];
                final int peakLayers = mPeakCachedLayers;
                final long distance = mScrollTracker.totalPx();
                final boolean isAndroid =
                        !BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment());
                final boolean cacheStateOk =
                        !isAndroid
                                || (mTreatment
                                        ? (peakLayers > 0 && postSettleLayers == 0)
                                        : (peakLayers == 0 && postSettleLayers == 0));
                final boolean valid = cacheStateOk && distance > 0L;
                final String detail =
                        valid
                                ? ""
                                : "treatment="
                                        + mTreatment
                                        + " peakCachedLayers="
                                        + peakLayers
                                        + " postSettleCachedLayers="
                                        + postSettleLayers
                                        + " scrollDistancePx="
                                        + distance;
                session.completeMeasurement(
                        frameTimeNanos,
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
                                target.put("flingLayerCachingEnabled", mTreatment);
                                target.put("childOnDrawCount", childDraws);
                                target.put("peakCachedLayers", peakLayers);
                                target.put("postSettleCachedLayers", postSettleLayers);
                                target.put("scrollDistancePx", distance);
                            }
                        });
            }
        }

        private static void launchVerticalFling(
                final ControllableListView listView, final float velocityPxPerSec) {
            final long now = SystemClock.uptimeMillis();
            final float cx = Math.max(1f, listView.getWidth() * 0.5f);
            final MotionEvent down =
                    MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, cx, 900f, 0);
            final MotionEvent move =
                    MotionEvent.obtain(now, now + 10L, MotionEvent.ACTION_MOVE, cx, 780f, 0);
            try {
                listView.mController.onDown(down);
                listView.mController.onFling(down, move, 0f, -velocityPxPerSec);
                listView.mController.onUp();
            } finally {
                down.recycle();
                move.recycle();
            }
        }
    }

    private static final class SparklineCardAdapter extends BaseAdapter {
        private static final String[] SECTORS = {
            "North Harbour", "East Basin", "South Channel", "West Ridge"
        };

        private final int mCount;
        private final int mCardHeightPx;
        private final int[] mChildOnDrawCount;
        private final boolean[] mCountingDraws;

        SparklineCardAdapter(
                final int count,
                final int cardHeightPx,
                final int[] childOnDrawCount,
                final boolean[] countingDraws) {
            mCount = count;
            mCardHeightPx = cardHeightPx;
            mChildOnDrawCount = childOnDrawCount;
            mCountingDraws = countingDraws;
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
            final SparklineCardView card =
                    convertView instanceof SparklineCardView
                            ? (SparklineCardView) convertView
                            : new SparklineCardView(parent.getContext());
            card.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mCardHeightPx));
            card.configureCounters(mChildOnDrawCount, mCountingDraws);
            final String title =
                    String.format(
                            Locale.US,
                            "%s · Station %03d",
                            SECTORS[position % SECTORS.length],
                            position);
            final String metric =
                    String.format(
                            Locale.US,
                            "+%.2f m · %.1f kn",
                            1.2 + (position % 19) * 0.15,
                            6.0 + (position % 13) * 0.7);
            final String region =
                    String.format(
                            Locale.US,
                            "Sector %d · Depth %d m",
                            position % 12 + 1,
                            14 + position % 40);
            final String footer =
                    String.format(Locale.US, "24-segment telemetry series #%d", position);
            card.bind(position, title, metric, region, footer);
            return card;
        }
    }

    public static final class SparklineCardView extends LinearLayout {
        private TextView mTitleView;
        private TextView mMetricView;
        private TextView mRegionView;
        private TextView mFooterView;
        private SparklineView mSparkline;

        public SparklineCardView(final Context context) {
            super(context);
            init(context);
        }

        public SparklineCardView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
            init(context);
        }

        public SparklineCardView(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
            init(context);
        }

        private void init(final Context context) {
            final float density = context.getResources().getDisplayMetrics().density;
            final int padH = Math.round(14f * density);
            final int padV = Math.round(8f * density);
            setOrientation(VERTICAL);
            setPadding(padH, padV, padH, padV);
            setBackgroundColor(0xFFF6F2EA);

            final LinearLayout header = new LinearLayout(context);
            header.setOrientation(HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);

            mTitleView = createRowText(context, 15f, 0xFF16212C, true);
            mMetricView = createRowText(context, 13f, 0xFF1F4E5F, true);
            header.addView(
                    mTitleView,
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            header.addView(
                    mMetricView,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
            addView(
                    header,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));

            mRegionView = createRowText(context, 12f, 0xFF4A5568, false);
            addView(
                    mRegionView,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));

            mSparkline = new SparklineView(context);
            final LinearLayout.LayoutParams sparkParams =
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            sparkParams.topMargin = Math.round(4f * density);
            sparkParams.bottomMargin = Math.round(4f * density);
            addView(mSparkline, sparkParams);

            mFooterView = createRowText(context, 12f, 0xFF64748B, false);
            addView(
                    mFooterView,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        private static TextView createRowText(
                final Context context, final float sp, final int color, final boolean bold) {
            final TextView view = new TextView(context);
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
            view.setTextColor(color);
            if (bold) {
                view.setTypeface(Typeface.DEFAULT_BOLD);
            }
            view.setMaxLines(1);
            view.setEllipsize(TextUtils.TruncateAt.END);
            view.setIncludeFontPadding(false);
            return view;
        }

        void configureCounters(final int[] counter, final boolean[] enabled) {
            mSparkline.configureCounters(counter, enabled);
        }

        void bind(
                final int seed,
                final String title,
                final String metric,
                final String region,
                final String footer) {
            setBackgroundColor((seed & 1) == 0 ? 0xFFF6F2EA : 0xFFEDE8DC);
            mTitleView.setText(title);
            mMetricView.setText(metric);
            mRegionView.setText(region);
            mFooterView.setText(footer);
            mSparkline.setSeed(seed);
        }
    }

    public static final class SparklineView extends View {
        private static final int SEGMENTS = 24;

        private final Paint mGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mPointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mLinePath = new Path();
        private final Path mFillPath = new Path();
        private final float[] mValues = new float[SEGMENTS + 1];
        private int[] mDrawCounter;
        private boolean[] mCountingEnabled;

        public SparklineView(final Context context) {
            super(context);
            init(context);
        }

        public SparklineView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
            init(context);
        }

        public SparklineView(final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
            init(context);
        }

        private void init(final Context context) {
            final float density = context.getResources().getDisplayMetrics().density;
            mGridPaint.setColor(0xFFD2C8B4);
            mGridPaint.setStrokeWidth(Math.max(1f, density * 0.75f));
            mFillPaint.setColor(0x331F4E5F);
            mFillPaint.setStyle(Paint.Style.FILL);
            mStrokePaint.setColor(0xFF1F4E5F);
            mStrokePaint.setStyle(Paint.Style.STROKE);
            mStrokePaint.setStrokeWidth(Math.max(2f, density * 1.6f));
            mStrokePaint.setStrokeJoin(Paint.Join.ROUND);
            mStrokePaint.setStrokeCap(Paint.Cap.ROUND);
            mPointPaint.setColor(0xFFC46D3B);
            mPointPaint.setStyle(Paint.Style.FILL);
            setSeed(0);
        }

        void configureCounters(final int[] counter, final boolean[] enabled) {
            mDrawCounter = counter;
            mCountingEnabled = enabled;
        }

        void setSeed(final int seed) {
            for (int i = 0; i <= SEGMENTS; i++) {
                final double phase = (seed * 0.37) + (i * 0.42);
                final double wave = 0.5 + 0.32 * Math.sin(phase) + 0.14 * Math.cos(phase * 1.9);
                mValues[i] = (float) Math.max(0.08, Math.min(0.92, wave));
            }
            invalidate();
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            if (mDrawCounter != null && mCountingEnabled != null && mCountingEnabled[0]) {
                mDrawCounter[0]++;
            }
            final int w = getWidth();
            final int h = getHeight();
            if (w <= 4 || h <= 4) {
                return;
            }
            for (int row = 1; row <= 3; row++) {
                final float y = (h * row) / 4f;
                canvas.drawLine(0f, y, w, y, mGridPaint);
            }
            for (int col = 1; col <= 3; col++) {
                final float x = (w * col) / 4f;
                canvas.drawLine(x, 0f, x, h, mGridPaint);
            }

            mLinePath.rewind();
            mFillPath.rewind();
            final float stepX = (float) w / (float) SEGMENTS;
            final float firstY = h * (1f - mValues[0]);
            mLinePath.moveTo(0f, firstY);
            mFillPath.moveTo(0f, h);
            mFillPath.lineTo(0f, firstY);
            for (int i = 1; i <= SEGMENTS; i++) {
                final float x = i * stepX;
                final float y = h * (1f - mValues[i]);
                mLinePath.lineTo(x, y);
                mFillPath.lineTo(x, y);
            }
            mFillPath.lineTo(w, h);
            mFillPath.close();

            canvas.drawPath(mFillPath, mFillPaint);
            canvas.drawPath(mLinePath, mStrokePaint);
            for (int i = 0; i <= SEGMENTS; i += 4) {
                canvas.drawCircle(i * stepX, h * (1f - mValues[i]), 3.5f, mPointPaint);
            }
        }
    }
}
