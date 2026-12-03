// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSnapHelper;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Arrays;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ChildTouchGestureListener;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;

abstract class Surface {
    final Cards mCards;

    Surface(final Cards cards) {
        mCards = cards;
    }

    abstract ViewGroup view();

    abstract void scroll(int pixels);

    abstract void release();

    abstract void fling(int velocity);

    abstract void jump(int position);

    abstract void changed(int position);

    int cardCount() {
        return view().getChildCount();
    }

    Cards.Card cardAt(final int index) {
        return (Cards.Card) view().getChildAt(index);
    }

    int cardLeft(final Cards.Card card) {
        return card.getLeft();
    }

    int cardTop(final Cards.Card card) {
        return card.getTop();
    }

    final Cards.Card firstVisible() {
        final ViewGroup host = view();
        for (int index = 0; index < cardCount(); index++) {
            final Cards.Card card = cardAt(index);
            final int left = cardLeft(card);
            if (left + card.getWidth() > 0 && left < host.getWidth()) return card;
        }
        throw new IllegalStateException("Empty viewport");
    }

    final int offset() {
        final Cards.Card first = firstVisible();
        final int logical = mCards.start(first.mPosition) - cardLeft(first);
        return Math.floorMod(logical, Cards.COUNT * Cards.UNIT);
    }

    final void checkGeometry() {
        final ViewGroup host = view();
        final int offset = offset();
        // The small top and bottom cards and the full-height card must cover both scanlines.
        for (int y = Cards.UNIT / 2; y < Cards.BREADTH; y += Cards.UNIT) {
            int covered = 0;
            for (int index = 0; index < cardCount(); index++) {
                final Cards.Card card = cardAt(index);
                final int left = cardLeft(card);
                final int right = left + card.getWidth();
                if (right <= 0 || left >= host.getWidth()) continue;
                final int top = cardTop(card);
                final int position = card.mPosition;
                if (card.getWidth() != mCards.width(position)
                        || card.getHeight() != mCards.height(position)
                        || top != mCards.top(position))
                    throw new IllegalStateException("Wrong card size or row at " + position);
                final int logical =
                        Math.floorMod(mCards.start(position) - left, Cards.COUNT * Cards.UNIT);
                if (logical != offset)
                    throw new IllegalStateException("Wrong card column at " + position);
                if (top <= y && top + card.getHeight() > y) {
                    if (Math.max(0, left) != covered)
                        throw new IllegalStateException("Gap or overlap at " + position);
                    covered = Math.min(host.getWidth(), right);
                }
            }
            if (covered != host.getWidth()) throw new IllegalStateException("Viewport not filled");
        }
    }

    static final class Parchment extends Surface {
        private final AbstractAdapterView<Cards.PlatformAdapter, ?> mView;
        private final ChildTouchGestureListener mController;
        private final Cards.PlatformAdapter mAdapter;
        private final MotionEvent mDown;
        private final MotionEvent mMove;
        private boolean mDragging;

        Parchment(
                final Context context,
                final Cards cards,
                final int cacheSize,
                final int prefetchCount) {
            super(cards);
            if (cards.mPattern) {
                final BenchmarkActivity.BenchPattern grid =
                        (BenchmarkActivity.BenchPattern)
                                LayoutInflater.from(context).inflate(R.layout.bench_pattern, null);
                grid.addGridPatternGroupDefinition(
                        Arrays.asList(
                                new GridPatternItemDefinition(0, 0, 2, 2),
                                new GridPatternItemDefinition(0, 2, 1, 1),
                                new GridPatternItemDefinition(1, 2, 1, 1)));
                mView = grid;
                mController = grid.mController;
            } else {
                final BenchmarkActivity.BenchList list =
                        (BenchmarkActivity.BenchList)
                                LayoutInflater.from(context).inflate(R.layout.bench_list, null);
                mView = list;
                mController = list.mController;
            }
            BenchmarkAdapter.configure(mView, cacheSize, prefetchCount);
            mAdapter =
                    cards.mIndexed
                            ? BenchmarkAdapter.indexedAdapter(cards)
                            : new Cards.PlatformAdapter(cards);
            mView.setAdapter(mAdapter);
            final long now = SystemClock.uptimeMillis();
            mDown = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 160, 40, 0);
            mMove = MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_MOVE, 40, 40, 0);
        }

        @Override
        ViewGroup view() {
            return mView;
        }

        @Override
        void scroll(final int pixels) {
            if (!mDragging) {
                mController.onDown(mDown);
                mDragging = true;
            }
            mController.onScroll(mDown, mMove, pixels, 0);
        }

        @Override
        void release() {
            mController.onUp();
            mDragging = false;
        }

        @Override
        void fling(final int velocity) {
            mController.onDown(mDown);
            mController.onFling(mDown, mMove, -velocity, 0);
            mController.onUp();
        }

        @Override
        void jump(final int position) {
            mView.setSelection(position);
        }

        @Override
        void changed(final int position) {
            mCards.update(position);
            mAdapter.changed(position, mCards.mPayloadUpdates ? Boolean.TRUE : null);
        }
    }

    static final class AndroidX extends Surface {
        private final RecyclerView mView;
        private final LinearLayoutManager mLayout;
        private final Cards.RecyclerAdapter mAdapter;

        AndroidX(final Context context, final Cards cards) {
            super(cards);
            mView = new RecyclerView(context);
            if (cards.mPattern) {
                final GridLayoutManager grid =
                        new GridLayoutManager(context, 2, RecyclerView.HORIZONTAL, false);
                grid.setSpanSizeLookup(new Cards.Spans());
                mLayout = grid;
                new GroupSnap().attachToRecyclerView(mView);
            } else {
                mLayout = new LinearLayoutManager(context, RecyclerView.HORIZONTAL, false);
            }
            mView.setLayoutManager(mLayout);
            // Content-only updates use the same fixed geometry and never animate changed rows.
            mView.setItemAnimator(null);
            mAdapter = new Cards.RecyclerAdapter(cards);
            mView.setAdapter(mAdapter);
        }

        @Override
        ViewGroup view() {
            return mView;
        }

        @Override
        void scroll(final int pixels) {
            mView.scrollBy(pixels, 0);
        }

        @Override
        void release() {}

        @Override
        void fling(final int velocity) {
            mView.fling(velocity, 0);
        }

        private int virtual(final int position) {
            return mCards.mPattern ? Cards.VIRTUAL_BASE + position : position;
        }

        @Override
        void jump(final int position) {
            mLayout.scrollToPositionWithOffset(virtual(position), 0);
        }

        @Override
        void changed(final int position) {
            mCards.update(position);
            final int drawn = mView.getChildAdapterPosition(firstVisible());
            mAdapter.notifyItemChanged(drawn, mCards.mPayloadUpdates ? Boolean.TRUE : null);
        }
    }

    private static final class GroupSnap extends LinearSnapHelper {
        private static int start(final View card) {
            return card.getLeft() - (((Cards.Card) card).mPosition % 3 == 0 ? 0 : Cards.BREADTH);
        }

        @Override
        public View findSnapView(final RecyclerView.LayoutManager layout) {
            View nearest = null;
            int distance = Integer.MAX_VALUE;
            for (int i = 0; i < layout.getChildCount(); i++) {
                final View child = layout.getChildAt(i);
                final int candidate = Math.abs(start(child));
                if (candidate < distance) {
                    nearest = child;
                    distance = candidate;
                }
            }
            return nearest;
        }

        @Override
        public int[] calculateDistanceToFinalSnap(
                final RecyclerView.LayoutManager layout, final View view) {
            return new int[] {start(view), 0};
        }

        @Override
        public int findTargetSnapPosition(
                final RecyclerView.LayoutManager layout, final int vx, final int vy) {
            final View nearest = findSnapView(layout);
            if (nearest == null) return RecyclerView.NO_POSITION;
            final int position = layout.getPosition(nearest);
            final int group = position / 3;
            final int projected = calculateScrollDistance(vx, vy)[0] - start(nearest);
            final int pages = Math.round((float) projected / Cards.PAGE);
            return Math.max(0, Math.min(layout.getItemCount() - 1, (group + pages) * 3));
        }
    }
}
