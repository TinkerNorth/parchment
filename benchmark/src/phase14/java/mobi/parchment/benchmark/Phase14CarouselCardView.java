// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;

public final class Phase14CarouselCardView extends View {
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

    public Phase14CarouselCardView(final Context context) {
        super(context);
        init(context);
    }

    public Phase14CarouselCardView(final Context context, final AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public Phase14CarouselCardView(
            final Context context, final AttributeSet attrs, final int defStyle) {
        super(context, attrs, defStyle);
        init(context);
    }

    static BaseAdapter createAdapter(final int count, final int widthPx, final int heightPx) {
        return new Adapter(count, widthPx, heightPx);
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
                new LinearGradient(0f, 0f, w, h, mColorStart, mColorEnd, Shader.TileMode.CLAMP));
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

    private static final class Adapter extends BaseAdapter {
        private final int mCount;
        private final int mWidthPx;
        private final int mHeightPx;

        Adapter(final int count, final int widthPx, final int heightPx) {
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
            final Phase14CarouselCardView card =
                    convertView instanceof Phase14CarouselCardView
                            ? (Phase14CarouselCardView) convertView
                            : new Phase14CarouselCardView(parent.getContext());
            card.setLayoutParams(new ViewGroup.LayoutParams(mWidthPx, mHeightPx));
            card.bind(position);
            return card;
        }
    }
}
