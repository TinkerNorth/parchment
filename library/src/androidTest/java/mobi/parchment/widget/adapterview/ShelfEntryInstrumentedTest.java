// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Debug;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.LinearInterpolator;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ShelfEntryInstrumentedTest {
    private static final int WIDTH = 240;
    private static final int HEIGHT = 80;
    private static final int CARD_WIDTH = 72;
    private static final int SHELVES = 12;
    private static final int CARDS = 20;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void enteringShelvesDrawTheirOwnCardsWithAndWithoutPrefetch()
            throws InterruptedException {
        final boolean reverse =
                "true"
                        .equals(
                                androidx.test.platform.app.InstrumentationRegistry.getArguments()
                                        .getString("reverseShelfOrder"));
        if (reverse) {
            measure(false, 2);
            measure(true, 0);
            measure(true, 3);
            measure(false, 0);
        } else {
            measure(false, 0);
            measure(true, 3);
            measure(true, 0);
            measure(false, 2);
        }
    }

    private void measure(final boolean recycler, final int prefetch) throws InterruptedException {
        final Trial trial = new Trial(recycler, prefetch);
        mActivity.getScenario().onActivity(trial);
        assertTrue(
                "The outer feed reached its final shelf", trial.mDone.await(12, TimeUnit.SECONDS));
        assertTrue("Several new shelves reached a draw", trial.mEntries >= 4);
        Log.i(
                "ParchmentShelfEntry",
                "host="
                        + (recycler ? "RecyclerView" : "Parchment")
                        + " prefetch="
                        + prefetch
                        + " shelves="
                        + trial.mEntries
                        + " bindsBeforeFirstDraw="
                        + trial.mBinds
                        + " bindsWhileDetached="
                        + trial.mDetachedBinds
                        + " entryFrameBindCpuUs="
                        + trial.mEntryCpu / 1000
                        + " entryFrameMeasureLayoutCpuUs="
                        + trial.mLayoutCpu / 1000);
    }

    private static final class Trial
            implements ActivityAction<HarnessActivity>, ViewTreeObserver.OnPreDrawListener {
        private final boolean mRecycler;
        private final int mPrefetch;
        private final Entry[] mShelves = new Entry[SHELVES];
        private final CountDownLatch mDone = new CountDownLatch(1);
        private RecyclerView mFeed;
        private boolean mStarted;
        private int mEntries;
        private int mBinds;
        private int mDetachedBinds;
        private long mEntryCpu;
        private long mLayoutCpu;

        Trial(final boolean recycler, final int prefetch) {
            mRecycler = recycler;
            mPrefetch = prefetch;
            for (int i = 0; i < SHELVES; i++) mShelves[i] = new Entry(i);
        }

        @Override
        public void perform(final HarnessActivity activity) {
            activity.content().removeAllViews();
            mFeed = new RecyclerView(activity);
            mFeed.setLayoutManager(new LinearLayoutManager(activity));
            mFeed.setItemAnimator(null);
            mFeed.setAdapter(new Shelves(this));
            activity.content().addView(mFeed, WIDTH, HEIGHT);
            mFeed.getViewTreeObserver().addOnPreDrawListener(this);
        }

        @Override
        public boolean onPreDraw() {
            for (int i = 0; i < mFeed.getChildCount(); i++) {
                final ShelfFrame frame = (ShelfFrame) mFeed.getChildAt(i);
                if (frame.getBottom() <= 0 || frame.getTop() >= HEIGHT) continue;
                final int position = mFeed.getChildAdapterPosition(frame);
                if (position == RecyclerView.NO_POSITION) continue;
                final Entry entry = mShelves[position];
                if (entry.mDrawn) continue;
                final TextView first = (TextView) frame.mShelf.getChildAt(0);
                assertTrue(
                        "Visible shelf has laid out its first card",
                        first != null && first.getWidth() > 0);
                assertEquals(entry.title(0), first.getText().toString());
                entry.mDrawn = true;
                if (position > 0) {
                    mEntries++;
                    mBinds += entry.mBinds;
                    mDetachedBinds += entry.mDetached;
                    mEntryCpu += entry.mCpuSinceDraw;
                    mLayoutCpu += entry.mLayoutSinceDraw;
                }
            }
            for (Entry entry : mShelves) {
                entry.mCpuSinceDraw = 0;
                entry.mLayoutSinceDraw = 0;
            }
            if (!mStarted) {
                mStarted = true;
                mFeed.postOnAnimation(this::scroll);
            } else if (mShelves[SHELVES - 1].mDrawn) {
                mFeed.getViewTreeObserver().removeOnPreDrawListener(this);
                mDone.countDown();
            }
            return true;
        }

        private void scroll() {
            mFeed.smoothScrollBy(0, HEIGHT * (SHELVES - 1), new LinearInterpolator(), 1200);
        }
    }

    private static final class Entry {
        private final int mPosition;
        private boolean mDrawn;
        private int mBinds;
        private int mDetached;
        private long mCpuSinceDraw;
        private long mLayoutSinceDraw;

        Entry(final int position) {
            mPosition = position;
        }

        String title(final int card) {
            return "Shelf " + mPosition + " card " + card;
        }

        void bind(final TextView view, final int card, final ViewGroup shelf) {
            final long start = Debug.threadCpuTimeNanos();
            view.setText(title(card));
            if (!mDrawn) {
                mBinds++;
                if (!shelf.isAttachedToWindow()) mDetached++;
                mCpuSinceDraw += Debug.threadCpuTimeNanos() - start;
            }
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View view) {
            super(view);
        }
    }

    private static final class ShelfFrame extends FrameLayout {
        private final ViewGroup mShelf;
        private Entry mEntry;

        ShelfFrame(final ViewGroup shelf) {
            super(shelf.getContext());
            mShelf = shelf;
            addView(shelf, WIDTH, HEIGHT);
            setLayoutParams(new RecyclerView.LayoutParams(WIDTH, HEIGHT));
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            final long start = Debug.threadCpuTimeNanos();
            super.onMeasure(width, height);
            mEntry.mLayoutSinceDraw += Debug.threadCpuTimeNanos() - start;
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            final long start = Debug.threadCpuTimeNanos();
            super.onLayout(changed, left, top, right, bottom);
            mEntry.mLayoutSinceDraw += Debug.threadCpuTimeNanos() - start;
        }
    }

    private static final class Shelves extends RecyclerView.Adapter<Holder> {
        private final Trial mTrial;

        Shelves(final Trial trial) {
            mTrial = trial;
        }

        @Override
        public int getItemCount() {
            return SHELVES;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            final Context context = parent.getContext();
            final ViewGroup shelf;
            if (mTrial.mRecycler) {
                final RecyclerView recycler = new RecyclerView(context);
                final LinearLayoutManager layout =
                        new LinearLayoutManager(context, RecyclerView.HORIZONTAL, false);
                layout.setInitialPrefetchItemCount(mTrial.mPrefetch);
                recycler.setLayoutManager(layout);
                recycler.setItemAnimator(null);
                shelf = recycler;
            } else {
                final ListView<?> nativeShelf =
                        (ListView<?>)
                                LayoutInflater.from(context)
                                        .inflate(
                                                R.layout.instrumented_orientation_horizontal,
                                                parent,
                                                false);
                nativeShelf.setItemPrefetchCount(mTrial.mPrefetch);
                shelf = nativeShelf;
            }
            return new Holder(new ShelfFrame(shelf));
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            final Entry entry = mTrial.mShelves[position];
            final ShelfFrame frame = (ShelfFrame) holder.itemView;
            frame.mEntry = entry;
            if (frame.mShelf instanceof RecyclerView) {
                final RecyclerView shelf = (RecyclerView) frame.mShelf;
                shelf.setAdapter(new RecyclerCards(entry, shelf));
            } else {
                @SuppressWarnings(
                        "unchecked") // Native shelf layouts inflate ListView for BaseAdapter.
                final ListView<BaseAdapter> nativeShelf = (ListView<BaseAdapter>) frame.mShelf;
                nativeShelf.setAdapter(new NativeCards(entry));
            }
        }
    }

    private static final class RecyclerCards extends RecyclerView.Adapter<Holder> {
        private final Entry mEntry;
        private final ViewGroup mShelf;

        RecyclerCards(final Entry entry, final ViewGroup shelf) {
            mEntry = entry;
            mShelf = shelf;
        }

        @Override
        public int getItemCount() {
            return CARDS;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            final TextView card = new TextView(parent.getContext());
            card.setLayoutParams(new RecyclerView.LayoutParams(CARD_WIDTH, HEIGHT));
            return new Holder(card);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            mEntry.bind((TextView) holder.itemView, position, mShelf);
        }
    }

    private static final class NativeCards extends BaseAdapter {
        private final Entry mEntry;

        NativeCards(final Entry entry) {
            mEntry = entry;
        }

        @Override
        public int getCount() {
            return CARDS;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View reused, final ViewGroup parent) {
            final TextView card =
                    reused == null ? new TextView(parent.getContext()) : (TextView) reused;
            if (reused == null)
                card.setLayoutParams(new ViewGroup.LayoutParams(CARD_WIDTH, HEIGHT));
            mEntry.bind(card, position, parent);
            return card;
        }
    }
}
