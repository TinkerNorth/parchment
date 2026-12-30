// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.recycling;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.CancellationSignal;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Objects;
import java.util.concurrent.Executor;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.TideCard;
import mobi.parchment.widget.adapterview.ItemContentAdapter;
import mobi.parchment.widget.adapterview.StagedAdapter;
import mobi.parchment.widget.adapterview.TypedViewFactory;

public final class TideChartsAdapter extends BaseAdapter
        implements StagedAdapter, ItemContentAdapter<Integer, Bitmap> {
    private static final int DAYS = 90;
    private static final int WIDTH = 320;
    private static final int HEIGHT = 128;
    private static final int CREST = 0xff88c0d0;
    private static final int SEA = 0xff537285;
    private static final ThreadLocal<int[]> PIXEL_BUFFER = new ThreadLocal<>();
    private static int sBufferAllocationCountForTest;
    private final Executor mWorker;
    private final RecyclingCounters mTotals;
    private final TypedViewFactory mViewFactory;

    public TideChartsAdapter(
            final Executor worker,
            final RecyclingCounters totals,
            @Nullable final TypedViewFactory viewFactory) {
        mWorker = worker;
        mTotals = totals;
        mViewFactory = viewFactory;
    }

    public boolean usesCompiledFactory() {
        return mViewFactory != null;
    }

    @Override
    public int getCount() {
        return DAYS;
    }

    @Override
    public Integer getItem(final int position) {
        return position + 1;
    }

    @Override
    public long getItemId(final int position) {
        return getItem(position);
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public Executor getItemPreparationExecutor() {
        return mWorker;
    }

    @Override
    public Integer getItemPreparationKey(
            final int position, final int widthMeasureSpec, final int heightMeasureSpec) {
        if (isCollapsedSpec(widthMeasureSpec) || isCollapsedSpec(heightMeasureSpec)) {
            return null;
        }
        return getItem(position);
    }

    private static boolean isCollapsedSpec(final int measureSpec) {
        return View.MeasureSpec.getMode(measureSpec) == View.MeasureSpec.EXACTLY
                && View.MeasureSpec.getSize(measureSpec) == 0;
    }

    @Override
    public Bitmap prepareItemContent(final Integer day, final CancellationSignal stop) {
        return chart(day, stop);
    }

    @Override
    @NonNull
    public View createView(
            @NonNull final Context context, final ViewGroup parent, final int viewType) {
        if (viewType != 0) {
            throw new IllegalArgumentException("Unsupported viewType: " + viewType);
        }
        final TideCard card;
        if (mViewFactory != null) {
            card = (TideCard) mViewFactory.createView(context, parent, viewType);
        } else {
            final LayoutInflater inflater = LayoutInflater.from(context);
            card = (TideCard) inflater.inflate(R.layout.recycling_card, parent, false);
        }
        card.register(mTotals, mTotals.created());
        return card;
    }

    @Override
    public void bindView(
            final int position, @NonNull final View view, @NonNull final ViewGroup parent) {
        bindView(position, view, parent, null);
    }

    @Override
    public void bindView(
            final int position,
            @NonNull final View view,
            @NonNull final ViewGroup parent,
            final Object prepared) {
        Objects.requireNonNull(parent, "parent");
        final int day = getItem(position);
        final boolean hasPrepared = prepared instanceof Bitmap;
        final Bitmap chart = hasPrepared ? (Bitmap) prepared : chart(day, null);
        if (hasPrepared) {
            mTotals.prepared();
        }
        final TideCard card = (TideCard) view;
        if (card.markBound()) {
            mTotals.reused();
        }
        card.show(day, chart, mTotals.bound());
    }

    @Override
    public Object prepareItem(final int position) {
        return chart(getItem(position), null);
    }

    @Override
    public View bindPreparedItem(
            final int position, final View recycled, final ViewGroup parent, final Bitmap chart) {
        final View card = recycled != null ? recycled : createView(parent.getContext(), parent, 0);
        bindView(position, card, parent, chart);
        return card;
    }

    @Override
    public View getView(final int position, final View recycled, final ViewGroup parent) {
        final View card = recycled != null ? recycled : createView(parent.getContext(), parent, 0);
        bindView(position, card, parent, null);
        return card;
    }

    public static void clearPixelBuffer() {
        PIXEL_BUFFER.remove();
    }

    public static int getBufferAllocationCountForTest() {
        return sBufferAllocationCountForTest;
    }

    public static void resetBufferAllocationCountForTest() {
        PIXEL_BUFFER.remove();
        sBufferAllocationCountForTest = 0;
    }

    private static int[] acquirePixelBuffer() {
        int[] pixels = PIXEL_BUFFER.get();
        if (pixels == null || pixels.length != WIDTH * HEIGHT) {
            pixels = new int[WIDTH * HEIGHT];
            PIXEL_BUFFER.set(pixels);
            sBufferAllocationCountForTest++;
        }
        return pixels;
    }

    private static Bitmap chart(final int day, final CancellationSignal stop) {
        final int[] pixels = acquirePixelBuffer();
        for (int x = 0; x < WIDTH; x++) {
            if (stop != null && stop.isCanceled()) return null;
            final double time = day + (double) x / WIDTH;
            final double phase = 2 * Math.PI * time;
            final double primary = 0.31 * Math.sin(1.93 * phase);
            final double secondary = 0.16 * Math.sin(phase);
            final double level = 0.5 + primary + secondary;
            final int surface = Math.max(0, Math.min(HEIGHT, (int) (level * HEIGHT)));
            for (int y = 0; y < surface; y++) {
                pixels[y * WIDTH + x] = 0;
            }
            for (int y = surface; y < HEIGHT; y++) {
                pixels[y * WIDTH + x] = y < surface + 4 ? CREST : SEA;
            }
        }
        return Bitmap.createBitmap(pixels, WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
    }
}
