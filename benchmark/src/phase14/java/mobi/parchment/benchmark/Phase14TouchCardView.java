// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;

public final class Phase14TouchCardView extends View {
    private static final int[] PALETTE = {
        0xFF234E70, 0xFF2E6F5E, 0xFF7B3E4A, 0xFF4A4E69, 0xFF8C5A32, 0xFF355C7D
    };

    private final Paint mCardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mAccentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mRect = new RectF();
    private final RectF mBarRect = new RectF();
    private int mPosition;
    private String mTitle = "";

    public Phase14TouchCardView(final Context context) {
        super(context);
        init(context);
    }

    public Phase14TouchCardView(final Context context, final AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public Phase14TouchCardView(
            final Context context, final AttributeSet attrs, final int defStyle) {
        super(context, attrs, defStyle);
        init(context);
    }

    static BaseAdapter createAdapter(final int count, final int cardHeightPx) {
        return new Adapter(count, cardHeightPx);
    }

    private void init(final Context context) {
        final float density = context.getResources().getDisplayMetrics().density;
        mCardPaint.setColor(0xFFF6F2EA);
        mLinePaint.setColor(0xFFD6CCB8);
        mLinePaint.setStrokeWidth(Math.max(1f, density));
        mTextPaint.setColor(Color.WHITE);
        mTextPaint.setTextSize(15f * density);
    }

    void bind(final int position) {
        mPosition = position;
        mAccentPaint.setColor(PALETTE[position % PALETTE.length]);
        mTitle = "Entry #" + position;
        invalidate();
    }

    @Override
    protected void onDraw(final Canvas canvas) {
        final int w = getWidth();
        final int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        final float pad = 16f;
        mRect.set(pad, 8f, w - pad, h - 8f);
        canvas.drawRoundRect(mRect, 18f, 18f, mCardPaint);
        mBarRect.set(pad + 18f, 24f, w - pad - 18f, h * 0.56f);
        canvas.drawRoundRect(mBarRect, 12f, 12f, mAccentPaint);
        canvas.drawText(mTitle, pad + 36f, h * 0.42f, mTextPaint);
        final float fillRatio = 0.25f + ((mPosition * 17) % 65) / 100f;
        canvas.drawLine(
                pad + 18f,
                h * 0.78f,
                pad + 18f + (w - 2f * pad - 36f) * fillRatio,
                h * 0.78f,
                mLinePaint);
    }

    private static final class Adapter extends BaseAdapter {
        private final int mCount;
        private final int mCardHeightPx;

        Adapter(final int count, final int cardHeightPx) {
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
            final Phase14TouchCardView card =
                    convertView instanceof Phase14TouchCardView
                            ? (Phase14TouchCardView) convertView
                            : new Phase14TouchCardView(parent.getContext());
            card.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mCardHeightPx));
            card.bind(position);
            return card;
        }
    }
}
