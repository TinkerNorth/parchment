// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.util.IdentityHashMap;
import mobi.parchment.benchmark.Phase14GraphicsScenarios.BenchmarkCarouselView;
import mobi.parchment.benchmark.Phase14GraphicsScenarios.ControllableListView;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.BenchmarkInspection;
import mobi.parchment.widget.adapterview.CardTransformPresets;
import mobi.parchment.widget.adapterview.ChildTouchGestureListener;
import mobi.parchment.widget.adapterview.ScrollState;
import org.json.JSONException;
import org.json.JSONObject;

final class ViewsFlingWorkload extends ViewsWorkload {
    private static final int REFRESH_SAMPLES = 32;
    private static final float VELOCITY = 5400f;
    private static final int QUIET_FRAMES = 6;
    private final Phase14AbBridge.ScrollDistanceTracker mDistance =
            new Phase14AbBridge.ScrollDistanceTracker();
    private final IdentityHashMap<Object, Boolean> mShaders = new IdentityHashMap<>();
    private final boolean mCover;
    private final boolean mTv;
    private final boolean mShader;
    private AbstractAdapterView<?, ?> mHost;
    private BenchmarkCarouselView mCarousel;
    private ChildTouchGestureListener mController;
    private int mDragFrames;
    private int mStep;
    private boolean mLaunched;
    private long mDragTravel;
    private int mQuiet;
    private int mFlingFrames;
    private boolean mTopMatches = true;

    ViewsFlingWorkload(final String arm) {
        mCover = "coverflow".equals(arm);
        mTv = arm.startsWith("tv-");
        mShader = arm.endsWith("-agsl");
    }

    @Override
    void install(final FrameLayout root) {
        final int height = dp(root, 320);
        if (mCover) {
            final ControllableListView list = ViewsCards.horizontal(root);
            list.setAdapter(new ViewsCards(120, dp(root, 240), height, dp(root, 16), false));
            list.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
            mController = list.mController;
            mHost = list;
        } else {
            mCarousel = ViewsCards.carousel(root, mTv, mShader);
            mCarousel.setAdapter(
                    new ViewsCards(60, mCarousel.getPreferredCardWidth(), height, 0, false));
            mController = mCarousel.mController;
            mHost = mCarousel;
        }
        mStep = dp(root, 18);
        mHost.addOnScrollListener(mDistance);
        root.addView(
                mHost,
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, height, Gravity.CENTER));
    }

    @Override
    boolean ready() {
        return mHost.getChildCount() > 0;
    }

    @Override
    int warmupFrames() {
        return mCover ? 20 : 18;
    }

    @Override
    void warmup(final int frame) {
        mHost.scrollByPixels(frame < warmupFrames() / 2 ? mStep : -mStep);
    }

    @Override
    boolean advance(final long vsync) {
        if (mDragFrames == 0) {
            mDistance.start();
        }
        if (mCover) {
            inspectOrder();
        } else {
            inspectMasks();
        }
        if (mDragFrames < (mCover ? 120 : 96)) {
            mHost.scrollByPixels(mStep);
            mDistance.consumeFrameDeltaPx();
            mDragFrames++;
            return false;
        }
        if (!mLaunched) {
            mDragTravel = mDistance.totalPx();
            launch();
            mLaunched = true;
            return false;
        }
        final boolean idle = mHost.getScrollItemState().getScrollState() == ScrollState.idle;
        mQuiet = mDistance.consumeFrameDeltaPx() == 0L && idle ? mQuiet + 1 : 0;
        mFlingFrames++;
        return mQuiet >= QUIET_FRAMES || mFlingFrames >= 600;
    }

    private void inspectOrder() {
        final int count = mHost.getChildCount();
        final View top = BenchmarkInspection.front(mHost);
        final int distance = centerDistance(top);
        for (int i = 0; i < count; i++) {
            if (centerDistance(mHost.getChildAt(i)) < distance) {
                mTopMatches = false;
            }
        }
    }

    private int centerDistance(final View child) {
        return Math.abs(child.getLeft() + child.getRight() - mHost.getWidth());
    }

    private void inspectMasks() {
        require(mCarousel.isHardwareShaderMaskingActive() == mShader, "Requested mask unavailable");
        for (int i = 0; i < mCarousel.getChildCount(); i++) {
            final View child = mCarousel.getChildAt(i);
            final Object shader = BenchmarkInspection.shader(child);
            if (shader != null) {
                mShaders.put(shader, Boolean.TRUE);
            }
            if (child.getWidth() > 0 && child.getHeight() > 0) {
                require(mShader ? shader != null : child.getClipToOutline(), "Unmasked card");
            }
        }
    }

    private void launch() {
        final long now = SystemClock.uptimeMillis();
        final float cy = mHost.getHeight() * 0.5f;
        final float cx = mHost.getWidth() * 0.5f;
        final MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, cx, cy, 0);
        final MotionEvent move =
                MotionEvent.obtain(now, now + 10L, MotionEvent.ACTION_MOVE, cx - 54f, cy, 0);
        try {
            mController.onDown(down);
            mController.onFling(down, move, -VELOCITY, 0f);
            mController.onUp();
        } finally {
            down.recycle();
            move.recycle();
        }
    }

    @Override
    void report(final JSONObject result, final Phase14FrameCollector frames) throws JSONException {
        require(mDragTravel == (long) mDragFrames * mStep, "Incomplete drag");
        require(
                mQuiet >= QUIET_FRAMES && mDistance.totalPx() > mDragTravel,
                "Fling did not travel and settle");
        result.put("dragFrames", mDragFrames);
        result.put("scrollDistancePx", mDistance.totalPx());
        result.put("itemCount", mHost.getCount());
        result.put("flingSettled", mQuiet >= QUIET_FRAMES);
        if (mCover) {
            require(mTopMatches, "Top child missed center");
            result.put("topZMatchesCenter", mTopMatches);
            inspectLayers(result, mHost);
            final long start = System.nanoTime();
            for (int sample = 0; sample < REFRESH_SAMPLES; sample++) {
                mHost.refreshItemMotion();
            }
            final long duration = System.nanoTime() - start;
            result.put("motionRefreshIncludingZSortUs", duration / (1000.0 * REFRESH_SAMPLES));
        } else {
            reportCarousel(result);
        }
    }

    private void reportCarousel(final JSONObject result) throws JSONException {
        final int focal = mCarousel.getCurrentFocalPosition();
        final long error =
                Math.abs(
                        mCarousel.focalOffsetForPosition(focal)
                                - mCarousel.getScrollOffsetPixels());
        final View lead = BenchmarkInspection.item(mCarousel, focal - 1);
        final View trail = BenchmarkInspection.item(mCarousel, focal + 1);
        final boolean previews =
                lead != null && trail != null && Math.abs(lead.getWidth() - trail.getWidth()) <= 2;
        require(previews && error <= 2, "Not centered at the focal keyline");
        require(mShaders.size() == (mShader ? 1 : 0), "Unexpected shader instance count");
        result.put("symmetricPreviews", previews);
        result.put("focalErrorPx", error);
        result.put("shaderInstanceCount", mShaders.size());
        result.put("agslMaskEnabled", mShader);
        result.put("agslMaskActive", mCarousel.isHardwareShaderMaskingActive());
        result.put("preferredCardWidthPx", mCarousel.getPreferredCardWidth());
        result.put("cardCornerRadiusPx", mCarousel.getCardCornerRadius());
    }

    static void inspectLayers(final JSONObject result, final View host) throws JSONException {
        if (!BenchmarkTelemetry.ENV_HOST_JVM.equals(result.getString("environment"))) {
            result.put("saveLayerCount", JSONObject.NULL);
            return;
        }
        final Bitmap bitmap =
                Bitmap.createBitmap(host.getWidth(), host.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            final CountingCanvas canvas = new CountingCanvas(bitmap);
            host.draw(canvas);
            result.put("saveLayerCount", canvas.mLayers);
        } finally {
            bitmap.recycle();
        }
    }

    private static final class CountingCanvas extends Canvas {
        private int mLayers;

        CountingCanvas(final Bitmap bitmap) {
            super(bitmap);
        }

        @Override
        public int saveLayer(final RectF bounds, final Paint paint) {
            mLayers++;
            return super.saveLayer(bounds, paint);
        }

        @Override
        public int saveLayer(
                final float left,
                final float top,
                final float right,
                final float bottom,
                final Paint paint) {
            mLayers++;
            return super.saveLayer(left, top, right, bottom, paint);
        }
    }
}
