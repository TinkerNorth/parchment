// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.graphics.Outline;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import mobi.parchment.benchmark.Phase14GraphicsScenarios.BenchmarkCarouselView;
import mobi.parchment.benchmark.Phase14GraphicsScenarios.ControllableListView;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.ItemAspectRatios;
import mobi.parchment.widget.adapterview.MaskedCarouselView;

final class ViewsCards extends IncrementalAdapter implements ItemAspectRatios {
    private static final int[] COLORS = {0xff185779, 0xff277e82, 0xffc4683f, 0xff803248};
    private final int mWidth;
    private final int mHeight;
    private final RoundedOutline mOutline;
    private final boolean mFocusable;
    private int mStart;
    private int mSize;
    int mUnchangedLayouts;
    int mMeasures;

    ViewsCards(
            final int count,
            final int width,
            final int height,
            final int radius,
            final boolean focusable) {
        mSize = count;
        mWidth = width;
        mHeight = height;
        mOutline = radius > 0 ? new RoundedOutline(radius) : null;
        mFocusable = focusable;
    }

    static ControllableListView horizontal(final ViewGroup parent) {
        return (ControllableListView)
                LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.bench32_horizontal, parent, false);
    }

    static BenchmarkCarouselView carousel(
            final ViewGroup parent, final boolean tv, final boolean shader) {
        final BenchmarkCarouselView view =
                (BenchmarkCarouselView)
                        LayoutInflater.from(parent.getContext())
                                .inflate(R.layout.phase14_carousel, parent, false);
        view.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
        view.setPreferredCardWidth(ViewsWorkload.dp(parent, tv ? 340 : 260));
        view.setCardCornerRadius(ViewsWorkload.dp(parent, 16));
        view.setFocalSnapEnabled(true);
        view.setHardwareShaderMaskingEnabled(shader);
        return view;
    }

    void append(final int count) {
        final int previous = mSize;
        mSize += count;
        notifyItemRangeInserted(previous, count);
    }

    void shiftTop(final int start) {
        mSize += mStart - start;
        mStart = start;
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return mSize;
    }

    @Override
    public Object getItem(final int position) {
        return getItemId(position);
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public long getItemId(final int position) {
        return mStart + position;
    }

    @Override
    public float getItemAspectRatio(final int position) {
        return (60 + (position * 37) % 121) / 100f;
    }

    @Override
    public View getView(final int position, final View recycled, final ViewGroup parent) {
        final Tile card;
        if (recycled == null) {
            card = new Tile(parent.getContext());
            card.setFocusable(mFocusable);
            card.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            if (mOutline != null) {
                card.setOutlineProvider(mOutline);
                card.setClipToOutline(true);
            }
        } else {
            card = (Tile) recycled;
        }
        card.mCards = this;
        card.setBackgroundColor(COLORS[(mStart + position) % COLORS.length]);
        card.mBoundId = getItemId(position);
        card.mFresh = true;
        return card;
    }

    private static final class RoundedOutline extends ViewOutlineProvider {
        private final float mRadius;

        RoundedOutline(final float radius) {
            mRadius = radius;
        }

        @Override
        public void getOutline(final View view, final Outline outline) {
            outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), mRadius);
        }
    }

    static final class Tile extends View {
        private ViewsCards mCards;
        private boolean mFresh;
        long mBoundId;

        public Tile(final Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            if (mCards != null) mCards.mMeasures++;
            super.onMeasure(width, height);
        }

        @Override
        public void layout(final int left, final int top, final int right, final int bottom) {
            if (mCards != null
                    && !mFresh
                    && getWidth() == right - left
                    && getHeight() == bottom - top) {
                mCards.mUnchangedLayouts++;
            }
            mFresh = false;
            super.layout(left, top, right, bottom);
        }
    }
}
