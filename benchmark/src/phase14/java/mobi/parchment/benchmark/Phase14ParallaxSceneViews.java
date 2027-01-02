// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;

final class Phase14ParallaxSceneViews {
    private Phase14ParallaxSceneViews() {}

    static BaseAdapter createLandscapeAdapter(
            final int count,
            final int widthPx,
            final int heightPx,
            final int[] drawCount,
            final boolean[] counting) {
        return new LandscapeSceneAdapter(count, widthPx, heightPx, drawCount, counting);
    }

    static BaseAdapter createForegroundAdapter(
            final int count, final int widthPx, final int heightPx) {
        return new ForegroundCardAdapter(count, widthPx, heightPx);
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
}
