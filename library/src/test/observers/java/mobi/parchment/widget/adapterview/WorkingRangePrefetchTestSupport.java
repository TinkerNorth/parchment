// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.robolectric.Robolectric;

abstract class WorkingRangePrefetchTestSupport {
    static final int VIEWPORT = 300;
    static final int ROW_EXTENT = 100;
    static final int CHAIN_LENGTH = 12;
    static final Duration OBSERVER_FRAMES = Duration.ofMillis(500);

    static final ParallaxOptions ONE_SCENE_START =
            new ParallaxOptions.Builder()
                    .alignment(ParallaxOptions.Alignment.START)
                    .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                    .build();

    Activity mActivity;
    FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        shadowOf(Looper.getMainLooper()).idle();
    }

    static AbstractAdapterView<?, ?> host(final AbstractAdapterView<?, ?> view) {
        return view;
    }

    void mountAndLayout(final View view, final int width, final int height) {
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        ProfileViews.layoutExact(view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    static void flingVertical(final AdapterViewInitializer<?> initializer, final float velocityY) {
        final long downTime = 1_000L;
        final MotionEvent down =
                MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 100f, 250f, 0);
        final MotionEvent up =
                MotionEvent.obtain(downTime, downTime + 20L, MotionEvent.ACTION_UP, 100f, 50f, 0);
        try {
            initializer.getChildTouchListener().onFling(down, up, 0f, velocityY);
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    static void dragVerticalDirected(final AbstractAdapterView<?, ?> view, final int deltaY) {
        final long downTime = 2_000L;
        final float startY = 150f;
        final float sign = deltaY >= 0 ? 1f : -1f;
        final float slopY = startY + sign * 10f;
        final MotionEvent down =
                MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 100f, startY, 0);
        final MotionEvent slopMove =
                MotionEvent.obtain(
                        downTime, downTime + 16L, MotionEvent.ACTION_MOVE, 100f, slopY, 0);
        final MotionEvent targetMove =
                MotionEvent.obtain(
                        downTime, downTime + 32L, MotionEvent.ACTION_MOVE, 100f, slopY + deltaY, 0);
        try {
            view.dispatchTouchEvent(down);
            view.dispatchTouchEvent(slopMove);
            view.dispatchTouchEvent(targetMove);
        } finally {
            down.recycle();
            slopMove.recycle();
            targetMove.recycle();
        }
    }

    static void dragVertical(final AbstractAdapterView<?, ?> view, final int deltaY) {
        final long downTime = 2_000L;
        final float startY = 180f;
        final MotionEvent down =
                MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 100f, startY, 0);
        // First move exceeds touch slop; second move applies the target displacement.
        final MotionEvent slopMove =
                MotionEvent.obtain(
                        downTime, downTime + 16L, MotionEvent.ACTION_MOVE, 100f, startY - 24f, 0);
        final MotionEvent targetMove =
                MotionEvent.obtain(
                        downTime,
                        downTime + 32L,
                        MotionEvent.ACTION_MOVE,
                        100f,
                        startY - 24f + deltaY,
                        0);
        try {
            view.dispatchTouchEvent(down);
            view.dispatchTouchEvent(slopMove);
            view.dispatchTouchEvent(targetMove);
        } finally {
            down.recycle();
            slopMove.recycle();
            targetMove.recycle();
        }
    }

    static class RecordingRangeListener implements OnWorkingRangeListener {
        final List<WorkingRangeSnapshot> mSnapshots = new ArrayList<>();
        final List<String> mEntered = new ArrayList<>();
        final List<String> mExited = new ArrayList<>();
        WorkingRangeSnapshot mLastSnapshot;

        @Override
        public void onWorkingRangeChanged(final View view, final WorkingRangeSnapshot snapshot) {
            mSnapshots.add(snapshot);
            mLastSnapshot = snapshot;
        }

        @Override
        public void onItemEnteredRange(final int position, final WorkingRangeTier tier) {
            mEntered.add(tier.name() + ":" + position);
        }

        @Override
        public void onItemExitedRange(final int position, final WorkingRangeTier tier) {
            mExited.add(tier.name() + ":" + position);
        }
    }

    static final class Clock {
        long mNow = 50_000_000L;
    }

    static final class CircularVerticalListView extends ListView<Adapter> {
        AdapterViewInitializer<View> mInitializer;

        CircularVerticalListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            true,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            mInitializer =
                    createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
            return mInitializer;
        }

        void advanceSettlingFrame(final long deltaNanos) {
            final long base = mInitializer.getChildTouchListener().nowNanos();
            final long frameTime = base + deltaNanos;
            final long deadline = frameTime + 16_666_667L;
            host(this).mVsyncScheduler.dispatchFrameForTest(frameTime, frameTime, deadline);
        }
    }

    static final class TimedListView extends ListView<Adapter> {
        TimedRecycler mRecycler;

        TimedListView(final Context context, final Clock clock) {
            super(context);
            mRecycler.mClock = clock;
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            mRecycler = new TimedRecycler();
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
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, mRecycler, layoutAttributes);
            return createAdapterViewInitializer(context, false, mRecycler, layout, true, null, 0);
        }
    }

    static final class TimedRecycler extends AdapterViewManager {
        Clock mClock;

        @Override
        long nanoTime() {
            return mClock == null ? 0L : mClock.mNow;
        }
    }

    static final class TrackingStagedAdapter extends BaseAdapter implements StagedAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;
        private final boolean mAsyncPrepare;
        final List<Integer> mBoundPositions = new ArrayList<>();
        final List<Integer> mPreparedPositions = Collections.synchronizedList(new ArrayList<>());
        int mCreateCalls;
        int mBindCalls;

        TrackingStagedAdapter(
                final int count, final int width, final int height, final boolean asyncPrepare) {
            mCount = count;
            mWidth = width;
            mHeight = height;
            mAsyncPrepare = asyncPrepare;
        }

        void resetCounters() {
            mCreateCalls = 0;
            mBindCalls = 0;
            mBoundPositions.clear();
            mPreparedPositions.clear();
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public boolean supportsAsyncPreparation() {
            return mAsyncPrepare;
        }

        @Override
        public Object prepareItem(final int position) {
            mPreparedPositions.add(position);
            return "prepared-" + position;
        }

        @Override
        public View createView(final Context context, final ViewGroup parent, final int viewType) {
            mCreateCalls++;
            final View view = new View(context);
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }

        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            mBindCalls++;
            mBoundPositions.add(position);
            view.setTag(position);
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View view =
                    convert != null ? convert : createView(parent.getContext(), parent, 0);
            bindView(position, view, parent);
            return view;
        }
    }

    static final class TimedStagedAdapter extends BaseAdapter implements StagedAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;
        private final Clock mClock;
        private final long mCreateCostNanos;
        private final long mBindCostNanos;
        private final long mMeasureCostNanos;
        int mCreateCalls;
        int mBindCalls;
        int mMeasureCalls;

        TimedStagedAdapter(
                final int count,
                final int width,
                final int height,
                final Clock clock,
                final long createCostNanos,
                final long bindCostNanos,
                final long measureCostNanos) {
            mCount = count;
            mWidth = width;
            mHeight = height;
            mClock = clock;
            mCreateCostNanos = createCostNanos;
            mBindCostNanos = bindCostNanos;
            mMeasureCostNanos = measureCostNanos;
        }

        void resetCounters() {
            mCreateCalls = 0;
            mBindCalls = 0;
            mMeasureCalls = 0;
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
        public View createView(final Context context, final ViewGroup parent, final int viewType) {
            mCreateCalls++;
            mClock.mNow += mCreateCostNanos;
            final View view =
                    new View(context) {
                        @Override
                        protected void onMeasure(
                                final int widthMeasureSpec, final int heightMeasureSpec) {
                            mMeasureCalls++;
                            mClock.mNow += mMeasureCostNanos;
                            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                        }
                    };
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }

        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            mBindCalls++;
            mClock.mNow += mBindCostNanos;
            view.setTag(position);
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View view =
                    convert != null ? convert : createView(parent.getContext(), parent, 0);
            bindView(position, view, parent);
            return view;
        }
    }
}
