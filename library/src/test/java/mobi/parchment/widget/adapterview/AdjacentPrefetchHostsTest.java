// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class AdjacentPrefetchHostsTest {
    private static final int WIDTH = 100;
    private static final int CELL = 64;
    private static final int COST = 10;
    private final Clock mClock = new Clock();
    private FrameLayout mRoot;
    private Feed mFirst;
    private Feed mSecond;
    private Feed mIdle;

    @Before
    public void attach() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        mRoot = new FrameLayout(activity);
        activity.setContentView(mRoot);
        mFirst = new Feed(mRoot, mClock);
        mSecond = new Feed(mRoot, mClock);
        mIdle = new Feed(mRoot, mClock);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void twoMovingHostsEachReceiveTimeWhenOnlyOneBindFitsPerFrame() {
        assertFair(false);
    }

    @Test
    public void changingArrivalOrderCannotKeepTheSameHostFirstOnEveryTightFrame() {
        assertFair(true);
    }

    private void assertFair(final boolean alternateOrder) {
        int first = 0;
        int second = 0;
        for (int frame = 0; frame < 4; frame++) {
            mFirst.move();
            mSecond.move();
            final long start = mClock.mNow;
            if (alternateOrder && frame % 2 == 1) {
                mSecond.schedule(start);
                mFirst.schedule(start);
            } else {
                mFirst.schedule(start);
                mSecond.schedule(start);
            }
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(mFirst.mRows.mBinds + mSecond.mRows.mBinds).isOne();
            first += mFirst.mRows.mBinds;
            second += mSecond.mRows.mBinds;
        }
        assertThat(first).isEqualTo(2);
        assertThat(second).isEqualTo(2);
        assertThat(mIdle.mRows.mBinds).isZero();
    }

    @Test
    public void aStoppedOrDetachedHostYieldsItsTimeToTheRemainingMover() {
        mFirst.move();
        mSecond.move();
        mFirst.schedule(mClock.mNow);
        mSecond.schedule(mClock.mNow);
        mFirst.mPrefetch.cancel();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mFirst.mRows.mBinds).isZero();
        assertThat(mSecond.mRows.mBinds).isOne();
        mFirst.move();
        mSecond.move();
        mFirst.schedule(mClock.mNow);
        mSecond.schedule(mClock.mNow);
        mRoot.removeView(mFirst.mHost);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mFirst.mRows.mBinds).isZero();
        assertThat(mSecond.mRows.mBinds).isOne();
        assertThat(mIdle.mRows.mBinds).isZero();
    }

    @Test
    public void aBindCanStopAnotherReadyHostBeforeItsTurn() {
        mFirst.move();
        mSecond.move();
        mFirst.mRows.mStopDuringBind = mSecond.mPrefetch;
        final long start = mClock.mNow;
        mFirst.schedule(start, COST * 3);
        mSecond.schedule(start, COST * 3);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mFirst.mRows.mBinds).isOne();
        assertThat(mSecond.mRows.mBinds).isZero();
        assertThat(mIdle.mRows.mBinds).isZero();
    }

    private static final class Feed {
        final Host mHost;
        final Rows mRows;
        final LayoutManager<View> mLayout;
        final AdjacentPrefetch mPrefetch;
        final Animation mAnimation = new Animation();

        Feed(final FrameLayout root, final Clock clock) {
            mHost = new Host(root.getContext());
            root.addView(mHost, WIDTH, CELL);
            final TimedRecycler recycler = new TimedRecycler(clock);
            mRows = new Rows(clock);
            recycler.setAdapter(mRows);
            recycler.setItemPrefetchEnabled(true);
            final LayoutManagerAttributes attrs =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            false);
            mLayout = new ListLayoutManager(mHost, null, recycler, attrs);
            final int width = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY);
            final int height = View.MeasureSpec.makeMeasureSpec(CELL, View.MeasureSpec.EXACTLY);
            mHost.measure(width, height);
            mHost.layout(0, 0, WIDTH, CELL);
            mLayout.measure(mHost, width, height);
            mLayout.layout(mHost, mAnimation, 0, 0, WIDTH, CELL);
            mRows.mBinds = 0;
            mPrefetch = AdjacentPrefetch.create(mHost, mLayout);
        }

        void move() {
            mAnimation.setDisplacement(-CELL);
            mLayout.layout(mHost, mAnimation, 0, 0, WIDTH, CELL, true);
            mRows.mBinds = 0;
        }

        void schedule(final long start) {
            schedule(start, COST + 1);
        }

        void schedule(final long start, final long budget) {
            mPrefetch.schedule(-CELL);
            mPrefetch.removeFrame(Choreographer.getInstance());
            mPrefetch.afterVsync(start, start + budget);
        }
    }

    private static final class Clock {
        long mNow = 1_000_000L;
    }

    private static final class TimedRecycler extends AdapterViewManager {
        private final Clock mClock;

        TimedRecycler(final Clock clock) {
            mClock = clock;
        }

        @Override
        long nanoTime() {
            return mClock.mNow;
        }
    }

    private static final class Rows extends BaseAdapter {
        private final Clock mClock;
        int mBinds;
        private AdjacentPrefetch mStopDuringBind;

        Rows(final Clock clock) {
            mClock = clock;
        }

        @Override
        public int getCount() {
            return 100;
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
        public View getView(final int position, final View convert, final ViewGroup parent) {
            mBinds++;
            if (mStopDuringBind != null) mStopDuringBind.cancel();
            mClock.mNow += COST;
            if (convert != null) return convert;
            final View row = new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(CELL, CELL));
            return row;
        }
    }

    private static final class Host extends FrameLayout implements AdapterViewHandler {
        Host(final Context context) {
            super(context);
        }

        @Override
        public boolean addViewInAdapterView(
                final View view, final int index, final ViewGroup.LayoutParams params) {
            return addViewInLayout(view, Math.min(index, getChildCount()), params, true);
        }

        @Override
        public void removeViewInAdapterView(final View view) {
            removeViewInLayout(view);
        }
    }
}
