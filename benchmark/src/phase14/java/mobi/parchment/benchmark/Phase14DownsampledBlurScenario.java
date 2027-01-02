// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.BlurEffects;
import org.json.JSONException;
import org.json.JSONObject;

final class Phase14DownsampledBlurScenario implements Phase14AbBridge.Scenario {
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
    private Phase14ControllableListView mListView;
    private float mBlurRadiusPx;
    private int mStep;
    private int mMeasuredFrames;
    private boolean mFullResBlurApplied;

    Phase14DownsampledBlurScenario(final boolean treatment) {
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
                (Phase14ControllableListView)
                        inflater.inflate(R.layout.phase14_vertical_list, mBlurHost, false);
        mListView.setItemViewCacheSize(4);
        mListView.setItemPrefetchCount(2);
        mListView.addOnScrollListener(mScrollTracker);
        mListView.setAdapter(
                Phase14CarouselCardView.createAdapter(
                        ITEM_COUNT, ViewGroup.LayoutParams.MATCH_PARENT, cardHeightPx));
        mBlurHost.addView(
                mListView,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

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
                        ViewGroup.LayoutParams.MATCH_PARENT, containerHeightPx, Gravity.CENTER));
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
        final boolean isAndroid = !BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment());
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
}
