// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;
import java.util.List;

final class PageSurface extends Surface {
    private final RecyclerView mList;
    private final LinearLayoutManager mLayout;
    private final Pages mAdapter;

    PageSurface(final Context context, final Cards cards) {
        super(cards);
        mList = new RecyclerView(context);
        mLayout = new LinearLayoutManager(context, RecyclerView.HORIZONTAL, false);
        mList.setLayoutManager(mLayout);
        mList.setItemAnimator(null);
        mList.setHasFixedSize(true);
        new PagerSnapHelper().attachToRecyclerView(mList);
        mAdapter = new Pages(cards);
        mList.setAdapter(mAdapter);
    }

    @Override
    RecyclerView view() {
        return mList;
    }

    @Override
    int cardCount() {
        return mList.getChildCount() * Cards.TILES_PER_PAGE;
    }

    @Override
    Cards.Card cardAt(final int index) {
        final ViewGroup page = (ViewGroup) mList.getChildAt(index / Cards.TILES_PER_PAGE);
        return (Cards.Card) page.getChildAt(index % Cards.TILES_PER_PAGE);
    }

    @Override
    int cardLeft(final Cards.Card card) {
        return ((View) card.getParent()).getLeft() + card.getLeft();
    }

    @Override
    int cardTop(final Cards.Card card) {
        return ((View) card.getParent()).getTop() + card.getTop();
    }

    @Override
    void scroll(final int pixels) {
        mList.scrollBy(pixels, 0);
    }

    @Override
    void release() {}

    @Override
    void fling(final int velocity) {
        mList.fling(velocity, 0);
    }

    @Override
    void jump(final int position) {
        final int page = (Cards.VIRTUAL_BASE + position) / Cards.TILES_PER_PAGE;
        mLayout.scrollToPositionWithOffset(page, 0);
    }

    @Override
    void changed(final int position) {
        mCards.update(position);
        final View wrapper = (View) firstVisible().getParent();
        final int page = mList.getChildAdapterPosition(wrapper);
        mAdapter.notifyItemChanged(page, position % Cards.TILES_PER_PAGE);
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        private final FrameLayout mPage;

        Holder(final FrameLayout page) {
            super(page);
            mPage = page;
        }

        Cards.Card tile(final int index) {
            return (Cards.Card) mPage.getChildAt(index);
        }
    }

    private static final class Pages extends RecyclerView.Adapter<Holder> {
        private final Cards mCards;

        Pages(final Cards cards) {
            mCards = cards;
            setHasStableIds(true);
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public int getItemCount() {
            return Cards.VIRTUAL_BASE * 2 / Cards.TILES_PER_PAGE;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int ignored) {
            final FrameLayout page = new FrameLayout(parent.getContext());
            page.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            page.setLayoutParams(new RecyclerView.LayoutParams(Cards.PAGE, Cards.BREADTH));
            for (int index = 0; index < Cards.TILES_PER_PAGE; index++) {
                final Cards.Card tile = mCards.create(page, mCards.type(index), false);
                final FrameLayout.LayoutParams params =
                        new FrameLayout.LayoutParams(mCards.width(index), mCards.height(index));
                params.leftMargin = mCards.start(index);
                params.topMargin = mCards.top(index);
                page.addView(tile, params);
            }
            return new Holder(page);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            for (int index = 0; index < Cards.TILES_PER_PAGE; index++) {
                mCards.bind(holder.tile(index), position * Cards.TILES_PER_PAGE + index);
            }
        }

        @Override
        public void onBindViewHolder(
                final Holder holder, final int position, final List<Object> payloads) {
            if (payloads.isEmpty()) {
                onBindViewHolder(holder, position);
                return;
            }
            for (final Object payload : payloads) {
                final int index = (Integer) payload;
                mCards.bind(holder.tile(index), position * Cards.TILES_PER_PAGE + index);
            }
        }
    }
}
