// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.List;

final class Cards {
    static final int COUNT = 1200;
    static final int UNIT = 64;
    static final int TILES_PER_PAGE = 3;
    static final int PAGE = TILES_PER_PAGE * UNIT;
    static final int BREADTH = 2 * UNIT;
    static final int VIRTUAL_BASE = COUNT * 1000;
    final boolean mPattern;
    private final String[] mTitles = new String[COUNT];
    private final int[] mRevisions = new int[COUNT];
    int mListWidth = UNIT;
    boolean mIndexed;
    int mMetadataReads;
    boolean mStyled;
    StyledListing.Cache mLayoutCache;
    boolean mPayloadUpdates;
    int mPayloadBinds;
    long mTextNanos;
    long mTextCpuNanos;
    int mCreates;
    int mBinds;
    int mLayouts;
    int mMeasures;

    Cards(final boolean pattern) {
        mPattern = pattern;
        for (int i = 0; i < COUNT; i++) mTitles[i] = Integer.toString(i);
    }

    int type(final int position) {
        return mPattern && position % 3 != 0 ? 1 : 0;
    }

    int width(final int position) {
        if (!mPattern) return mListWidth;
        return type(position) == 0 ? BREADTH : UNIT;
    }

    int height(final int position) {
        return type(position) == 0 ? BREADTH : UNIT;
    }

    int top(final int position) {
        return mPattern && position % 3 == 2 ? UNIT : 0;
    }

    int start(final int position) {
        if (!mPattern) return position * mListWidth;
        return position / 3 * PAGE + (type(position) == 0 ? 0 : BREADTH);
    }

    void update(final int position) {
        mRevisions[position]++;
    }

    void resetOperations() {
        if (mLayoutCache != null) {
            mLayoutCache.mBuilds = 0;
            mLayoutCache.mHits = 0;
        }
        mMetadataReads = 0;
        mPayloadBinds = 0;
        mTextNanos = 0;
        mTextCpuNanos = 0;
        mCreates = 0;
        mBinds = 0;
        mLayouts = 0;
        mMeasures = 0;
    }

    Card create(final ViewGroup host, final int type, final boolean recycler) {
        final int height = type == 0 ? BREADTH : UNIT;
        final int width = mPattern && type == 0 ? BREADTH : mListWidth;
        final Card view = new Card(host.getContext(), this);
        final ViewGroup.LayoutParams params =
                recycler
                        ? new RecyclerView.LayoutParams(width, height)
                        : new ViewGroup.LayoutParams(width, height);
        view.setLayoutParams(params);
        mCreates++;
        return view;
    }

    void bind(final Card view, final int virtualPosition) {
        final int position = Math.floorMod(virtualPosition, COUNT);
        view.mPosition = position;
        view.mRevision = mRevisions[position];
        if (mStyled) {
            final long wall = System.nanoTime();
            final long cpu = android.os.Debug.threadCpuTimeNanos();
            final String label =
                    ((StyledListing) view.getChildAt(0))
                            .bind(position, view.mRevision, width(position), mLayoutCache);
            mTextCpuNanos += android.os.Debug.threadCpuTimeNanos() - cpu;
            mTextNanos += System.nanoTime() - wall;
            view.setContentDescription(label);
        } else {
            ((TextView) view.getChildAt(0)).setText(mTitles[position]);
            view.setContentDescription(mTitles[position]);
        }
        color(view, position);
        mBinds++;
    }

    void bindPayload(final Card view, final int position) {
        if (mStyled || view.mPosition != position)
            throw new IllegalStateException("Invalid color payload");
        view.mRevision = mRevisions[position];
        color(view, position);
        mPayloadBinds++;
    }

    private static void color(final Card view, final int position) {
        view.setBackgroundColor(
                Color.rgb(58 + position % 90, 76 + view.mRevision % 48, 112 + position % 100));
    }

    static final class Card extends FrameLayout {
        private final Cards mCards;
        int mPosition;
        int mRevision;

        Card(final Context context, final Cards cards) {
            super(context);
            mCards = cards;
            final View label;
            if (cards.mStyled) {
                label = new StyledListing(context);
            } else {
                final TextView text = new TextView(context);
                text.setGravity(Gravity.CENTER);
                text.setTextSize(12);
                label = text;
            }
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            setScreenReaderFocusable(true);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(label, new LayoutParams(-1, -1));
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mCards.mLayouts++;
            super.onLayout(changed, left, top, right, bottom);
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mCards.mMeasures++;
            super.onMeasure(width, height);
        }
    }

    static class PlatformAdapter extends BenchmarkAdapter {
        private final Cards mCards;

        PlatformAdapter(final Cards cards) {
            mCards = cards;
        }

        @Override
        public int getCount() {
            return COUNT;
        }

        @Override
        public Object getItem(final int position) {
            return mCards.mTitles[position];
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return mCards.type(position);
        }

        @Override
        public View getView(
                final int position,
                final View recycled,
                final ViewGroup parent,
                final Object payload) {
            if (Boolean.TRUE.equals(payload) && recycled instanceof Card) {
                mCards.bindPayload((Card) recycled, position);
                return recycled;
            }
            return getView(position, recycled, parent);
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final Card view =
                    recycled == null
                            ? mCards.create(parent, getItemViewType(position), false)
                            : (Card) recycled;
            mCards.bind(view, position);
            return view;
        }
    }

    static final class Holder extends RecyclerView.ViewHolder {
        private final Card mCard;

        Holder(final Card view) {
            super(view);
            mCard = view;
        }
    }

    static final class RecyclerAdapter extends RecyclerView.Adapter<Holder> {
        private final Cards mCards;

        RecyclerAdapter(final Cards cards) {
            mCards = cards;
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return mCards.mPattern ? VIRTUAL_BASE * 2 : COUNT;
        }

        @Override
        public int getItemViewType(final int position) {
            return mCards.type(position);
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            return new Holder(mCards.create(parent, type, true));
        }

        @Override
        public void onBindViewHolder(
                final Holder holder, final int position, final List<Object> payloads) {
            if (!payloads.isEmpty() && Boolean.TRUE.equals(payloads.get(0))) {
                mCards.bindPayload(holder.mCard, Math.floorMod(position, COUNT));
            } else {
                onBindViewHolder(holder, position);
            }
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            mCards.bind(holder.mCard, position);
        }
    }

    static final class Spans extends GridLayoutManager.SpanSizeLookup {
        @Override
        public int getSpanSize(final int position) {
            return position % 3 == 0 ? 2 : 1;
        }

        @Override
        public int getSpanIndex(final int position, final int spanCount) {
            return position % 3 == 2 ? 1 : 0;
        }

        @Override
        public int getSpanGroupIndex(final int position, final int spanCount) {
            return position / 3 * 2 + (position % 3 == 0 ? 0 : 1);
        }
    }
}
