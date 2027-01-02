// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class AdjacentPrefetchHostsTest {
    private static final int WIDTH = 100;
    private static final int CELL = 64;
    private static final int VIEWPORT = 128;
    private static final int PROBE_ITEM_COUNT = 20;
    private static final int SINGLE_ITEM_COUNT = 1;
    private static final int EMPTY_ITEM_COUNT = 0;
    private static final int INTERIOR_STEP = 6;
    private static final int COST = 2_500_000;
    private static final long SINGLE_BIND_BUDGET_NANOS = COST + 500_000L;
    private static final long FRAME_BUDGET_NANOS = 1_000_000L;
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

    @Test
    public void pendingInitialLayout_schedulesAndPrefetchesAdjacentRowAfterTraversal() {
        final ProbeListView view = new ProbeListView(mRoot.getContext());
        view.setAdapter(new FixedRows(PROBE_ITEM_COUNT, VIEWPORT, CELL));
        mRoot.addView(view, VIEWPORT, VIEWPORT);
        assertThat(view.isAttachedToWindow()).isTrue();
        assertThat(view.isLayoutRequested()).isTrue();
        assertThat(view.getChildCount()).isZero();

        view.mPrefetch.schedule(-VIEWPORT);
        assertThat(view.mPrefetch.isScheduled()).isTrue();

        shadowOf(Looper.getMainLooper()).idle();

        final int attachedRows = view.getChildCount();
        assertThat(view.isLayoutRequested()).isFalse();
        assertThat(attachedRows).isGreaterThan(0);
        assertThat(view.mRecycler.mPrefetchCalls).isOne();
        assertThat(view.mRecycler.mLastPosition).isEqualTo(attachedRows);
        assertThat(view.mRecycler.mLastDeadline).isPositive();
        assertThat(view.mPrefetch.isScheduled()).isFalse();
    }

    @Test
    public void detachedHostWithPendingLayout_doesNotScheduleFrame() {
        final ProbeListView view = new ProbeListView(mRoot.getContext());
        view.setAdapter(new FixedRows(PROBE_ITEM_COUNT, VIEWPORT, CELL));
        assertThat(view.isAttachedToWindow()).isFalse();
        assertThat(view.isLayoutRequested()).isTrue();
        assertThat(view.getChildCount()).isZero();

        assertThat(view.mLayout.mPrefetch.shouldSchedulePrefetch(-VIEWPORT)).isFalse();
        view.mPrefetch.schedule(-VIEWPORT);
        assertThat(view.mPrefetch.isScheduled()).isFalse();
        assertThat(view.mRecycler.mPrefetchCalls).isZero();
    }

    @Test
    public void pendingLayoutWithEmptyOrNullAdapter_doesNotScheduleFrame() {
        final ProbeListView emptyView = new ProbeListView(mRoot.getContext());
        emptyView.setAdapter(new FixedRows(EMPTY_ITEM_COUNT, VIEWPORT, CELL));
        mRoot.addView(emptyView, VIEWPORT, VIEWPORT);
        assertThat(emptyView.isAttachedToWindow()).isTrue();
        assertThat(emptyView.isLayoutRequested()).isTrue();

        emptyView.mPrefetch.schedule(-VIEWPORT);
        assertThat(emptyView.mPrefetch.isScheduled()).isFalse();

        final ProbeListView nullAdapterView = new ProbeListView(mRoot.getContext());
        mRoot.addView(nullAdapterView, VIEWPORT, VIEWPORT);
        assertThat(nullAdapterView.isAttachedToWindow()).isTrue();
        assertThat(nullAdapterView.isLayoutRequested()).isTrue();

        nullAdapterView.mPrefetch.schedule(-VIEWPORT);
        assertThat(nullAdapterView.mPrefetch.isScheduled()).isFalse();

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(emptyView.mRecycler.mPrefetchCalls).isZero();
        assertThat(nullAdapterView.mRecycler.mPrefetchCalls).isZero();
    }

    @Test
    public void emptyCellsWithoutPendingLayout_doesNotScheduleFrame() {
        final ProbeListView view = new ProbeListView(mRoot.getContext());
        view.setAdapter(new FixedRows(PROBE_ITEM_COUNT, VIEWPORT, CELL));
        mRoot.addView(view, VIEWPORT, VIEWPORT);
        shadowOf(Looper.getMainLooper()).idle();
        view.mLayout.destroy();
        assertThat(view.isAttachedToWindow()).isTrue();
        assertThat(view.isLayoutRequested()).isFalse();
        assertThat(view.getChildCount()).isZero();
        assertThat(view.mLayout.getAdapterCount()).isEqualTo(PROBE_ITEM_COUNT);

        view.mPrefetch.schedule(-VIEWPORT);
        assertThat(view.mPrefetch.isScheduled()).isFalse();

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(view.mRecycler.mPrefetchCalls).isZero();
    }

    @Test
    public void pendingLayoutWithSingleItemAdapter_safelyNoOpsAfterTraversal() {
        final ProbeListView view = new ProbeListView(mRoot.getContext());
        view.setAdapter(new FixedRows(SINGLE_ITEM_COUNT, VIEWPORT, CELL));
        mRoot.addView(view, VIEWPORT, VIEWPORT);
        assertThat(view.isAttachedToWindow()).isTrue();
        assertThat(view.isLayoutRequested()).isTrue();

        view.mPrefetch.schedule(-VIEWPORT);
        assertThat(view.mPrefetch.isScheduled()).isTrue();

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(view.getChildCount()).isOne();
        assertThat(view.mRecycler.mPrefetchCalls).isZero();
        assertThat(view.mPrefetch.isScheduled()).isFalse();
    }

    @Test
    public void pendingLayoutStillUnfinishedAtPostTraversal_noOpsAndClearsScheduled() {
        final ProbeListView view = new ProbeListView(mRoot.getContext());
        view.setAdapter(new FixedRows(PROBE_ITEM_COUNT, VIEWPORT, CELL));
        mRoot.addView(view, VIEWPORT, VIEWPORT);
        assertThat(view.isAttachedToWindow()).isTrue();
        assertThat(view.isLayoutRequested()).isTrue();

        view.mPrefetch.schedule(-VIEWPORT);
        assertThat(view.mPrefetch.isScheduled()).isTrue();

        view.setVisibility(View.GONE);
        view.mPrefetch.removeFrame(Choreographer.getInstance());
        final long frameStart = mClock.mNow;
        view.mPrefetch.afterVsync(
                frameStart, frameStart + AdjacentPrefetch.RENDER_MARGIN_NANOS + FRAME_BUDGET_NANOS);
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(view.isLayoutRequested()).isTrue();
        assertThat(view.getChildCount()).isZero();
        assertThat(view.mRecycler.mPrefetchCalls).isZero();
        assertThat(view.mPrefetch.isScheduled()).isFalse();
    }

    @Test
    public void steadyStateInteriorMovement_skipsScheduleUntilApproachingAdjacentCell() {
        final ProbeListView view = new ProbeListView(mRoot.getContext());
        view.setAdapter(new FixedRows(PROBE_ITEM_COUNT, VIEWPORT, VIEWPORT));
        mRoot.addView(view, VIEWPORT, VIEWPORT);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(view.isLayoutRequested()).isFalse();
        assertThat(view.getChildCount()).isEqualTo(2);

        view.mPrefetch.schedule(-INTERIOR_STEP);
        assertThat(view.mPrefetch.isScheduled()).isFalse();

        view.mPrefetch.schedule(-VIEWPORT);
        assertThat(view.mPrefetch.isScheduled()).isTrue();

        shadowOf(Looper.getMainLooper()).idle();

        assertThat(view.mRecycler.mPrefetchCalls).isOne();
        assertThat(view.mRecycler.mLastPosition).isEqualTo(2);
        assertThat(view.mPrefetch.isScheduled()).isFalse();
    }

    @Test
    public void scheduleWithDeadline_preservesMultiHostFairnessWithoutChoreographerDoublePost() {
        int first = 0;
        int second = 0;
        for (int frame = 0; frame < 4; frame++) {
            mFirst.move();
            mSecond.move();
            final long start = mClock.mNow;
            final long preferred =
                    start + AdjacentPrefetch.RENDER_MARGIN_NANOS + SINGLE_BIND_BUDGET_NANOS;
            if (frame % 2 == 1) {
                mSecond.mPrefetch.scheduleWithDeadline(-CELL, start, preferred);
                mFirst.mPrefetch.scheduleWithDeadline(-CELL, start, preferred);
            } else {
                mFirst.mPrefetch.scheduleWithDeadline(-CELL, start, preferred);
                mSecond.mPrefetch.scheduleWithDeadline(-CELL, start, preferred);
            }
            assertThat(mFirst.mPrefetch.isScheduled()).isTrue();
            assertThat(mSecond.mPrefetch.isScheduled()).isTrue();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(mFirst.mRows.mBinds + mSecond.mRows.mBinds).isOne();
            first += mFirst.mRows.mBinds;
            second += mSecond.mRows.mBinds;
        }
        assertThat(first).isEqualTo(2);
        assertThat(second).isEqualTo(2);
    }

    @Test
    public void schedule_suppressesReversalCancellationWhenHysteresisDisallowsIt() {
        final ProbeListView view = new ProbeListView(mRoot.getContext());
        view.setAdapter(new FixedRows(PROBE_ITEM_COUNT, VIEWPORT, CELL));
        mRoot.addView(view, VIEWPORT, VIEWPORT);
        shadowOf(Looper.getMainLooper()).idle();

        view.mPrefetch.schedule(-VIEWPORT, true);
        assertThat(view.mPrefetch.isScheduled()).isTrue();

        // Single-frame jitter opposite sign with allowReversalCancel=false keeps schedule intact.
        view.mPrefetch.schedule(1, false);
        assertThat(view.mPrefetch.isScheduled()).isTrue();

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(view.mRecycler.mPrefetchCalls).isOne();
        assertThat(view.mPrefetch.isScheduled()).isFalse();
    }

    private static final class ProbeListView extends ListView<Adapter> {
        private RecordingRecycler mRecycler;
        private LayoutManager<View> mLayout;
        private AdjacentPrefetch mPrefetch;

        private ProbeListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            mRecycler = new RecordingRecycler();
            final LayoutManagerAttributes layoutAttributes =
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
                            true);
            mLayout = new ListLayoutManager(this, this, mRecycler, layoutAttributes);
            mPrefetch = AdjacentPrefetch.create(this, mLayout);
            return createAdapterViewInitializer(context, false, mRecycler, mLayout, true, null, 0);
        }
    }

    private static final class RecordingRecycler extends AdapterViewManager {
        private int mPrefetchCalls;
        private int mLastPosition = LayoutManager.INVALID_POSITION;
        private long mLastDeadline;

        @Override
        long nanoTime() {
            return 0L;
        }

        @Override
        boolean prefetch(
                final ViewGroup parent,
                final int position,
                final int width,
                final int height,
                final long deadline) {
            mPrefetchCalls++;
            mLastPosition = position;
            mLastDeadline = deadline;
            return true;
        }
    }

    private static final class FixedRows extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        private FixedRows(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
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
        public View getView(final int position, final View convert, final ViewGroup parent) {
            if (convert != null) {
                return convert;
            }
            final View row = new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return row;
        }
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
            schedule(start, SINGLE_BIND_BUDGET_NANOS);
        }

        void schedule(final long start, final long budget) {
            mPrefetch.schedule(-CELL);
            mPrefetch.removeFrame(Choreographer.getInstance());
            mPrefetch.afterVsync(start, start + AdjacentPrefetch.RENDER_MARGIN_NANOS + budget);
        }
    }

    private static final class Clock {
        long mNow = 10_000_000L;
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
