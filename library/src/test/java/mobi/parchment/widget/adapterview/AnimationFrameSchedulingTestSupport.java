// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import org.junit.Before;
import org.robolectric.Robolectric;

abstract class AnimationFrameSchedulingTestSupport {
    static final int VIEW_SIZE = 300;
    static final int CELL_SIZE = 100;
    static final int ADAPTER_SIZE = 10;
    static final float FLING_VELOCITY = -1000f;
    static final int FIRST_CELL = 0;
    static final int SECOND_CELL = 1;
    static final int THIRD_CELL = 2;
    static final int SEVENTH_CELL = 6;
    static final int LAST_CELL = ADAPTER_SIZE - 1;
    static final int CENTRED_CELL_START = (VIEW_SIZE - CELL_SIZE) / 2;
    static final int TWO_CELLS_OF_MOVEMENT = 2 * CELL_SIZE;
    static final int FRAMES_INTO_THE_FLING = 3;
    static final int SHRUNK_ADAPTER_SIZE = 8;
    static final int EMPTY_ADAPTER = 0;
    static final long A_LATE_FRAME = 5000;
    static final int A_LONG_ADAPTER = 30;
    static final int A_CELL_FAR_DOWN_THE_LIST = 20;
    static final int FOURTH_CELL = 3;
    static final int FIFTH_CELL = 4;
    static final int TWO_CELLS = 2;
    static final int START_OF_THE_VIEW = 0;
    static final List<Integer> A_DRAG_JUMP_DRAG_AND_RELEASE =
            Arrays.asList(-45, -20, -14, -11, -6, -4);

    FrameLayout mContent;
    CountingListView mListView;

    @Before
    public void setup() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mContent = new FrameLayout(activity);
        activity.setContentView(mContent);
        mListView = (CountingListView) View.inflate(activity, R.layout.counting_list_view, null);
        mListView.setAdapter(new FixedSizeAdapter(activity));
        mContent.addView(mListView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        assertThat(mListView.isAttachedToWindow()).isTrue();
        measureAndLayout();
        mListView.reset();
    }

    TouchParent attachTouchParent() {
        mContent.removeView(mListView);
        final TouchParent parent = new TouchParent(mListView.getContext());
        mContent.addView(parent, VIEW_SIZE, VIEW_SIZE);
        parent.addView(mListView, VIEW_SIZE, VIEW_SIZE);
        measureAndLayout();
        return parent;
    }

    static final class ReportingDetector extends AdapterViewGestureDetector {
        boolean mReturnUnhandled;

        ReportingDetector(final Context context, final ChildTouchGestureListener listener) {
            super(context, listener);
        }

        @Override
        public boolean onTouchEvent(final MotionEvent event) {
            final boolean unhandled =
                    mReturnUnhandled && event.getActionMasked() == MotionEvent.ACTION_MOVE;
            if (unhandled) mReturnUnhandled = false;
            final boolean handled = super.onTouchEvent(event);
            return !unhandled && handled;
        }
    }

    static final class TouchParent extends FrameLayout {
        boolean mOffsetBeforeRestart;
        boolean mOffsetAfterRestart;

        boolean mCancelDuringPre;
        boolean mRestartDuringPre;
        final List<Integer> mOffered = new ArrayList<>();
        final List<Integer> mChild = new ArrayList<>();
        final List<Integer> mRemainders = new ArrayList<>();

        TouchParent(final Context context) {
            super(context);
        }

        void moveThenRestart(final View target) {
            target.offsetLeftAndRight(35);
            final CountingListView list = (CountingListView) target;
            touch(list, MotionEvent.ACTION_CANCEL, 150, 150);
            touch(list, MotionEvent.ACTION_DOWN, 280, 150);
            touch(list, MotionEvent.ACTION_MOVE, 250, 150);
        }

        @Override
        public boolean onStartNestedScroll(final View child, final View target, final int axes) {
            return axes == View.SCROLL_AXIS_HORIZONTAL;
        }

        @Override
        public void onNestedPreScroll(
                final View target, final int dx, final int dy, final int[] consumed) {
            mOffered.add(dx);
            if (mOffsetBeforeRestart) {
                mOffsetBeforeRestart = false;
                moveThenRestart(target);
            }
            if (mRestartDuringPre) {
                mRestartDuringPre = false;
                final CountingListView list = (CountingListView) target;
                touch(list, MotionEvent.ACTION_CANCEL, 150, 150);
                touch(list, MotionEvent.ACTION_DOWN, 280, 150);
                touch(list, MotionEvent.ACTION_MOVE, 250, 150);
            }
            if (mCancelDuringPre)
                touch((CountingListView) target, MotionEvent.ACTION_CANCEL, 150, 150);
            consumed[0] = Integer.signum(dx) * Math.min(7, Math.abs(dx));
        }

        @Override
        public void onNestedScroll(
                final View target,
                final int dx,
                final int dy,
                final int remainingX,
                final int remainingY) {
            mChild.add(dx);
            if (mOffsetAfterRestart) {
                mOffsetAfterRestart = false;
                moveThenRestart(target);
            }
            mRemainders.add(remainingX);
        }
    }

    static void touch(final CountingListView list, final int action, final int x, final int y) {
        final MotionEvent event = MotionEvent.obtain(0, 16, action, x, y, 0);
        try {
            assertThat(list.dispatchTouchEvent(event)).isTrue();
        } finally {
            event.recycle();
        }
    }

    void measureAndLayout() {
        final int measureSpec =
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY);
        mListView.forceLayout();
        mListView.measure(measureSpec, measureSpec);
        mListView.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
    }

    void idleMainLooper() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    View firstChild() {
        return mListView.getChildAt(0);
    }

    static void layOut(final View view) {
        final int measureSpec =
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(measureSpec, measureSpec);
        view.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
    }

    void runFrames(final int frames) {
        for (int frame = 0; frame < frames; frame++) {
            runOneFrame();
        }
    }

    CountingListView withinContentListView() {
        return countingListView(R.layout.counting_within_content_list_view);
    }

    CountingListView countingListView(final int layoutId) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout content = new FrameLayout(activity);
        activity.setContentView(content);
        final CountingListView listView = (CountingListView) View.inflate(activity, layoutId, null);
        listView.setAdapter(new FixedSizeAdapter(activity));
        content.addView(listView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        layOut(listView);
        return listView;
    }

    CountingListView selectOnSnapListView() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout content = new FrameLayout(activity);
        activity.setContentView(content);
        final CountingListView listView =
                (CountingListView)
                        View.inflate(activity, R.layout.counting_select_on_snap_list_view, null);
        listView.setAdapter(new FixedSizeAdapter(activity));
        content.addView(listView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        layOut(listView);
        return listView;
    }

    static void fling(final CountingListView listView) {
        listView.mGestureListener.onDown(down());
        listView.mGestureListener.onFling(down(), moveTo(100f), FLING_VELOCITY, 0f);
        listView.mGestureListener.onUp();
    }

    void fling() {
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onFling(down(), moveTo(100f), FLING_VELOCITY, 0f);
        mListView.mGestureListener.onUp();
        assertThat(mListView.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.flinging);
    }

    void runOneFrame() {
        shadowOf(Looper.getMainLooper()).runOneTask();
    }

    static MotionEvent down() {
        return MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 200f, 150f, 0);
    }

    static MotionEvent moveTo(final float x) {
        return MotionEvent.obtain(0, 10, MotionEvent.ACTION_MOVE, x, 150f, 0);
    }

    static final class RecordingScrollListener implements OnScrollListener {
        static final int NOT_RECORDED = Integer.MIN_VALUE;

        final List<ScrollState> mScrollStates = new ArrayList<ScrollState>();
        final List<String> mCalls = new ArrayList<String>();
        final List<Integer> mDisplacements = new ArrayList<Integer>();
        final List<AbstractAdapterView<?, ?>> mMovementSources = new ArrayList<>();
        final List<AbstractAdapterView<?, ?>> mStateSources = new ArrayList<>();
        int mDisplacementSum;
        int mFirstChildLeftAtFirstCallback = NOT_RECORDED;

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            mMovementSources.add(view);
            mDisplacementSum += displacement;
            mDisplacements.add(displacement);
            mCalls.add("scrolled:" + displacement);
            recordFirstChildLeft(view);
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            mStateSources.add(view);
            mScrollStates.add(scrollState);
            mCalls.add("state:" + scrollState);
            recordFirstChildLeft(view);
        }

        void recordFirstChildLeft(final AbstractAdapterView<?, ?> view) {
            if (mFirstChildLeftAtFirstCallback != NOT_RECORDED) return;
            if (view.getChildCount() == 0) return;
            mFirstChildLeftAtFirstCallback = view.getChildAt(0).getLeft();
        }
    }

    static final class RecordingItemSelectedListener implements AdapterView.OnItemSelectedListener {
        final List<Integer> mPositions = new ArrayList<Integer>();

        @Override
        public void onItemSelected(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mPositions.add(position);
        }

        @Override
        public void onNothingSelected(final AdapterView<?> parent) {}
    }

    static final class ResizableAdapter extends BaseAdapter {
        final Context mContext;
        int mCount = ADAPTER_SIZE;

        ResizableAdapter(final Context context) {
            mContext = context;
        }

        void setCount(final int count) {
            mCount = count;
            notifyDataSetChanged();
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
            if (convertView != null) return convertView;
            final FrameLayout view = new FrameLayout(mContext);
            view.setLayoutParams(new ViewGroup.LayoutParams(CELL_SIZE, CELL_SIZE));
            return view;
        }
    }

    static final class FixedSizeAdapter extends BaseAdapter {
        final Context mContext;

        FixedSizeAdapter(final Context context) {
            mContext = context;
        }

        @Override
        public int getCount() {
            return ADAPTER_SIZE;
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
            if (convertView != null) return convertView;
            final FrameLayout view = new FrameLayout(mContext);
            view.setLayoutParams(new ViewGroup.LayoutParams(CELL_SIZE, CELL_SIZE));
            return view;
        }
    }
}
