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
import java.util.Collections;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleGridPatternView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleGridView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import org.assertj.core.api.Condition;
import org.junit.Before;
import org.robolectric.Robolectric;

abstract class SnapSettleTestSupport {
    static final int VIEW_BREADTH = 400;
    static final int VIEW_SIZE = 300;
    static final int LIST_CELL_SIZE = 101;
    static final int SHORT_ADAPTER_SIZE = 3;
    static final int ADAPTER_SIZE = 9;
    static final int FLING_THEN_SNAP_FRAME_REQUESTS = 36;
    static final int FRAME_BUDGET = FLING_THEN_SNAP_FRAME_REQUESTS * 3;
    static final float FLING_VELOCITY = -1000f;
    static final float DRAG_DISTANCE = 45f;
    static final int CENTRED_CELL_START = 48;
    static final int PADDED_CENTRED_CELL_START = 53;
    static final int PADDED_CELL_BREADTH_START = 15;
    static final int STARTED_CELL_START = 0;
    static final int ENDED_CELL_START = 96;
    static final int ON_SCREEN_CELL_START = 0;
    static final int HORIZONTAL_CENTRED_CELL_START = 123;
    static final int CENTRED_LIST_CELL_START = 99;
    static final int DRAGGED_CELL_START = -45;
    static final int ODD_TALL_CELL_SIZE = VIEW_SIZE + 5;
    static final int EVEN_TALL_CELL_SIZE = VIEW_SIZE + 6;
    static final int CENTRED_TALL_CELL_START = -2;
    static final int CENTRED_EVEN_TALL_CELL_START = -3;
    static final int FIRST_VIEW_OF_SECOND_CELL = 3;
    static final int LAST_VIEW_OF_SECOND_CELL = 5;
    static final int PADDED_STARTED_CELL_START = 20;
    static final int HORIZONTAL_PADDED_CENTRED_CELL_START = 118;
    static final float FLING_TO_THE_END_VELOCITY = -2500f;
    static final int WITHIN_CONTENT_CELL_SIZE = 100;
    static final int SHORT_WITHIN_CONTENT_ADAPTER_SIZE = 4;
    static final int UNEVEN_CELL_SIZE = 110;
    static final int FIRST_ROW_START = 0;
    static final int SECOND_ROW_START = WITHIN_CONTENT_CELL_SIZE;
    static final int THIRD_ROW_START = 2 * WITHIN_CONTENT_CELL_SIZE;
    static final int SECOND_UNEVEN_ROW_START = UNEVEN_CELL_SIZE;
    static final int THIRD_UNEVEN_ROW_START = 2 * UNEVEN_CELL_SIZE;
    static final int LAST_UNEVEN_ROW_START = VIEW_SIZE - UNEVEN_CELL_SIZE;
    static final int MIDDLE_UNEVEN_ROW_START = LAST_UNEVEN_ROW_START - UNEVEN_CELL_SIZE;
    static final int CUT_UNEVEN_ROW_START = MIDDLE_UNEVEN_ROW_START - UNEVEN_CELL_SIZE;
    static final int THIRD_CELL = 2;
    static final float DRAG_INTO_THE_CLAMP = 180f;
    static final float DRAG_FURTHER_INTO_THE_CLAMP = 20f;
    static final float DRAG_NEAR_THE_END = 650f;
    static final float DRAG_INTO_THE_END = 250f;
    static final int CENTRED_LAST_LIST_CELL_END = CENTRED_LIST_CELL_START + LIST_CELL_SIZE;
    static final int SECOND_CELL = 1;
    static final int LAST_CELL = ADAPTER_SIZE - 1;
    static final float DRAG_STEP_PAST_THE_LAST_CELL = 150f;
    static final int DRAG_STEPS_PAST_THE_LAST_CELL = 6;
    static final int SEVENTH_CELL = 6;
    static final int FIRST_CELL = 0;
    static final int FOURTH_CELL = 3;
    static final int SIXTH_CELL = 5;
    static final long A_LATE_FRAME = 5000;
    static final long ONE_FRAME = 16;
    static final int NINTH_CELL = 8;
    static final int A_CELL_HALF_WAY_ROUND = 4;
    static final int LAST_OF_THE_NINTH_CELLS_GROUP = 9;
    static final int MANY_GROUPS_ADAPTER_SIZE = 40;
    static final int A_POSITION_MANY_GROUPS_ON = 36;
    static final int FIRST_POSITION_OF_THAT_FAR_GROUP = 35;
    static final int DOUBLED_FRAME_LIMIT = FRAME_BUDGET;
    static final int FIRST_VIEW_OF_THE_THIRD_CELL = 6;
    static final int FIRST_VIEW_OF_THE_FOURTH_ROW = 6;
    static final int LAST_VIEW_OF_THE_FOURTH_ROW = 7;
    static final int NON_UNIFORM_ADAPTER_SIZE = 20;
    static final int LAST_NON_UNIFORM_CELL = NON_UNIFORM_ADAPTER_SIZE - 1;
    static final int A_POSITION_IN_A_LATE_TALL_GROUP = 16;
    static final int FIRST_POSITION_OF_THAT_TALL_GROUP = 15;
    static final int NARROW_CELL_BREADTH = 100;
    static final int WIDE_CELL_BREADTH = 200;
    static final int FIRST_WIDE_CELL = 6;
    static final int PATTERN_CELL_SPACING = 10;
    static final int PATTERN_COLUMNS = 2;
    static final int PATTERN_ROWS_PER_GROUP = 2;
    static final float PATTERN_RATIO = 0.5f;
    static final int PATTERN_COLUMN_BREADTH =
            (VIEW_BREADTH - PATTERN_CELL_SPACING) / PATTERN_COLUMNS;
    static final int PATTERN_ROW_SIZE = (int) (PATTERN_COLUMN_BREADTH * PATTERN_RATIO);
    static final int PATTERN_GROUP_SIZE =
            PATTERN_ROWS_PER_GROUP * PATTERN_ROW_SIZE + PATTERN_CELL_SPACING;
    static final int SECOND_PATTERN_GROUP_START = PATTERN_GROUP_SIZE + PATTERN_CELL_SPACING;
    static final int SECOND_PATTERN_GROUP_SNAPPED_START = VIEW_SIZE - PATTERN_GROUP_SIZE;
    static final int FIRST_PATTERN_GROUP_PUSHED_START =
            SECOND_PATTERN_GROUP_SNAPPED_START - SECOND_PATTERN_GROUP_START;
    static final float SHORT_PATTERN_RATIO = 0.25f;
    static final int SHORT_PATTERN_ROW_SIZE = (int) (PATTERN_COLUMN_BREADTH * SHORT_PATTERN_RATIO);
    static final int SHORT_PATTERN_GROUP_SIZE =
            PATTERN_ROWS_PER_GROUP * SHORT_PATTERN_ROW_SIZE + PATTERN_CELL_SPACING;
    static final int SECOND_SHORT_PATTERN_GROUP_START =
            SHORT_PATTERN_GROUP_SIZE + PATTERN_CELL_SPACING;
    // Legacy spline baseline on main at a0688d7: 36 frames + 1 listener dedup request = 37.
    static final int FLING_FRAME_REQUESTS = FLING_THEN_SNAP_FRAME_REQUESTS + 1;
    static final int DRAG_RELEASE_SNAP_FRAME_REQUESTS = 9;
    static final List<Integer> DRAG_RELEASE_SNAP_DISPLACEMENTS =
            Arrays.asList(-45, 15, 11, 9, 6, 3, 1);
    static final int TAP_TO_SNAP_FRAME_REQUESTS = 16;
    static final List<Integer> TAP_TO_SNAP_DISPLACEMENTS =
            Arrays.asList(-16, -14, -13, -12, -11, -10, -8, -7, -7, -5, -3, -3, -2);

    Activity mActivity;
    FrameLayout mContent;

    @Before
    public void setup() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mContent = new FrameLayout(mActivity);
        mActivity.setContentView(mContent);
    }

    void assertSettled(final SettleView view) {
        assertThat(view.getFrameRequests()).isLessThanOrEqualTo(FRAME_BUDGET);
        assertThat(view.getGestureListener().getState()).isEqualTo(AdapterAnimator.State.notMoving);
    }

    List<Integer> cellStarts(final SettleGridPatternView view) {
        final List<Integer> starts = new ArrayList<Integer>();
        final LayoutManager<?> layout = view.getLayoutManager();
        for (int index = 0; index < layout.getDrawnCellCount(); index++) {
            starts.add(layout.getDrawnCellStart(index));
        }
        return starts;
    }

    int contentEnd(final ViewGroup view) {
        return Collections.max(childBottoms(view));
    }

    int topOfPosition(final ViewGroup view, final int position) {
        final View child = childOfPosition(view, position);
        return child.getTop();
    }

    int bottomOfPosition(final ViewGroup view, final int position) {
        final View child = childOfPosition(view, position);
        return child.getBottom();
    }

    int leftOfPosition(final ViewGroup view, final int position) {
        final View child = childOfPosition(view, position);
        return child.getLeft();
    }

    View childOfPosition(final ViewGroup view, final int position) {
        for (int index = 0; index < view.getChildCount(); index++) {
            final View child = view.getChildAt(index);
            final boolean isThePosition = child.getTag().equals(position);
            if (isThePosition) return child;
        }
        throw new IllegalStateException("position " + position + " is not laid out");
    }

    View childAtTop(final ViewGroup view, final int top) {
        for (int index = 0; index < view.getChildCount(); index++) {
            final View child = view.getChildAt(index);
            final boolean isAtTheTop = child.getTop() == top;
            if (isAtTheTop) return child;
        }
        throw new IllegalStateException("no child starts at " + top);
    }

    List<Integer> childBottoms(final ViewGroup view) {
        final List<Integer> bottoms = new ArrayList<Integer>();
        for (int index = 0; index < view.getChildCount(); index++) {
            bottoms.add(view.getChildAt(index).getBottom());
        }
        return bottoms;
    }

    List<Integer> childTops(final ViewGroup view) {
        final List<Integer> tops = new ArrayList<Integer>();
        for (int index = 0; index < view.getChildCount(); index++) {
            tops.add(view.getChildAt(index).getTop());
        }
        return tops;
    }

    SettleGridPatternView centerGridPatternView(final int adapterSize) {
        return gridPatternView(R.layout.settle_grid_pattern_center, adapterSize, true);
    }

    SettleGridPatternView gridPatternView(
            final int layoutId, final int adapterSize, final boolean isVertical) {
        final SettleGridPatternView view =
                (SettleGridPatternView) View.inflate(mActivity, layoutId, null);
        final List<GridPatternItemDefinition> definitions =
                new ArrayList<GridPatternItemDefinition>();
        if (isVertical) {
            definitions.add(new GridPatternItemDefinition(0, 0, 1, 2));
            definitions.add(new GridPatternItemDefinition(1, 0, 1, 1));
            definitions.add(new GridPatternItemDefinition(1, 1, 1, 1));
        } else {
            definitions.add(new GridPatternItemDefinition(0, 0, 2, 1));
            definitions.add(new GridPatternItemDefinition(0, 1, 1, 1));
            definitions.add(new GridPatternItemDefinition(1, 1, 1, 1));
        }
        view.addGridPatternGroupDefinition(definitions);
        view.setAdapter(new StretchAdapter(mActivity, adapterSize));
        attachAndLayout(view);
        return view;
    }

    /**
     * Groups of two rows and groups of one row in turn, so an estimate made from the size of one
     * kind of group runs short or long of the other.
     */
    SettleGridPatternView nonUniformGridPatternView() {
        return nonUniformGridPatternView(
                R.layout.settle_grid_pattern_center, NON_UNIFORM_ADAPTER_SIZE);
    }

    SettleGridPatternView nonUniformGridPatternView(final int layoutId, final int adapterSize) {
        final SettleGridPatternView view =
                (SettleGridPatternView) View.inflate(mActivity, layoutId, null);
        final List<GridPatternItemDefinition> twoRows = new ArrayList<GridPatternItemDefinition>();
        twoRows.add(new GridPatternItemDefinition(0, 0, 1, 2));
        twoRows.add(new GridPatternItemDefinition(1, 0, 1, 1));
        twoRows.add(new GridPatternItemDefinition(1, 1, 1, 1));
        view.addGridPatternGroupDefinition(twoRows);
        final List<GridPatternItemDefinition> oneRow = new ArrayList<GridPatternItemDefinition>();
        oneRow.add(new GridPatternItemDefinition(0, 0, 1, 1));
        oneRow.add(new GridPatternItemDefinition(0, 1, 1, 1));
        view.addGridPatternGroupDefinition(oneRow);
        view.setAdapter(new StretchAdapter(mActivity, adapterSize));
        attachAndLayout(view);
        return view;
    }

    SettleListView listView() {
        return listView(R.layout.settle_list_center, LIST_CELL_SIZE, ADAPTER_SIZE);
    }

    SettleListView listView(final int layoutId, final int cellSize, final int adapterSize) {
        final SettleListView view = (SettleListView) View.inflate(mActivity, layoutId, null);
        view.setAdapter(new FixedSizeAdapter(mActivity, adapterSize, cellSize));
        attachAndLayout(view);
        return view;
    }

    SettleGridView gridView() {
        return gridView(R.layout.settle_grid_center, new UnevenAdapter(mActivity, ADAPTER_SIZE));
    }

    SettleGridView gridView(final int layoutId, final BaseAdapter adapter) {
        final SettleGridView view = (SettleGridView) View.inflate(mActivity, layoutId, null);
        view.setAdapter(adapter);
        attachAndLayout(view);
        return view;
    }

    void attachAndLayout(final View view) {
        mContent.addView(view, new FrameLayout.LayoutParams(VIEW_BREADTH, VIEW_SIZE));
        layOutAtRest(view);
    }

    void layOutAtRest(final View view) {
        layoutAtSize(view, VIEW_BREADTH, VIEW_SIZE);
    }

    void layoutAtSize(final View view, final int width, final int height) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, width, height);
    }

    void drag(final SettleView view) {
        view.reset();
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onDown(down());
        gestureListener.onScroll(down(), moveBy(DRAG_DISTANCE), DRAG_DISTANCE, DRAG_DISTANCE);
        idleMainLooper();
        gestureListener.onUp();
        idleMainLooper();
    }

    void fling(final SettleView view, final float velocity) {
        view.reset();
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onDown(down());
        gestureListener.onFling(down(), moveBy(DRAG_DISTANCE), velocity, velocity);
        gestureListener.onUp();
        idleMainLooper();
    }

    // A pager measures its page on a layout taken at rest, which the framework gives a resting view
    // and this harness does not, so each page gesture starts from one.
    void page(final SettleListView view) {
        layOutAtRest(view);
        fling(view, FLING_VELOCITY);
    }

    void select(final SettleListView view, final int position) {
        view.setSelection(position);
        layOutAtRest(view);
    }

    void touch(final SettleView view) {
        view.reset();
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onDown(down());
        idleMainLooper();
    }

    void pressAndDragBy(final SettleView view, final float distance) {
        view.reset();
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onDown(down());
        dragOnBy(view, distance);
    }

    void dragOnBy(final SettleView view, final float distance) {
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onScroll(down(), moveBy(distance), distance, distance);
        idleMainLooper();
    }

    void release(final SettleView view) {
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onUp();
        idleMainLooper();
    }

    void tap(final SettleView view, final View child) {
        view.reset();
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onDown(down());
        gestureListener.onSingleTapUp(down(), child);
        gestureListener.onUp();
        idleMainLooper();
    }

    void smoothScroll(final SettleView view, final int position) {
        view.reset();
        view.smoothScrollToPosition(position);
        idleMainLooper();
    }

    void idleMainLooper() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    static MotionEvent down() {
        return MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 200f, 150f, 0);
    }

    static MotionEvent moveBy(final float distance) {
        return MotionEvent.obtain(
                0, 10, MotionEvent.ACTION_MOVE, 200f - distance, 150f - distance, 0);
    }

    static final class RecordingItemSelectedListener implements AdapterView.OnItemSelectedListener {
        final List<Integer> mPositions = new ArrayList<Integer>();
        int mSelectionCount;
        int mLastPosition = AdapterView.INVALID_POSITION;

        @Override
        public void onItemSelected(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mSelectionCount++;
            mLastPosition = position;
            mPositions.add(position);
        }

        @Override
        public void onNothingSelected(final AdapterView<?> parent) {
            mLastPosition = AdapterView.INVALID_POSITION;
        }
    }

    static final class IsNegative extends Condition<Integer> {
        @Override
        public boolean matches(final Integer displacement) {
            return displacement < 0;
        }
    }

    static final class RecordingScrollListener implements OnScrollListener {
        final List<ScrollState> mStates = new ArrayList<ScrollState>();
        final List<Integer> mDisplacements = new ArrayList<Integer>();

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            mDisplacements.add(displacement);
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            mStates.add(scrollState);
        }
    }

    interface SettleView {
        void reset();

        void smoothScrollToPosition(int position);

        void setOnScrollListener(OnScrollListener onScrollListener);

        int getFrameRequests();

        ChildTouchGestureListener getGestureListener();

        LayoutManager<?> getLayoutManager();
    }

    static final class StretchAdapter extends BaseAdapter {
        final Context mContext;
        final int mCount;

        StretchAdapter(final Context context, final int count) {
            mContext = context;
            mCount = count;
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
            final View view = viewToFill(convertView);
            view.setTag(position);
            return view;
        }

        View viewToFill(final View convertView) {
            if (convertView != null) return convertView;
            final FrameLayout view = new FrameLayout(mContext);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
            return view;
        }
    }

    static class FixedSizeAdapter extends BaseAdapter {
        final Context mContext;
        int mCount;
        final int mCellSize;

        FixedSizeAdapter(final Context context, final int count, final int cellSize) {
            mContext = context;
            mCount = count;
            mCellSize = cellSize;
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
            final View view = viewToFill(convertView);
            view.setTag(position);
            return view;
        }

        View viewToFill(final View convertView) {
            if (convertView != null) return convertView;
            final FrameLayout view = new FrameLayout(mContext);
            view.setLayoutParams(new ViewGroup.LayoutParams(mCellSize, mCellSize));
            return view;
        }
    }

    static final class UnevenAdapter extends BaseAdapter {
        static final int SHORT_SIZE = 60;
        static final int TALL_SIZE = 101;
        final Context mContext;
        final int mCount;

        UnevenAdapter(final Context context, final int count) {
            mContext = context;
            mCount = count;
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
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position % 2;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = viewToFill(position, convertView);
            view.setTag(position);
            return view;
        }

        View viewToFill(final int position, final View convertView) {
            if (convertView != null) return convertView;
            final boolean isTall = position % 2 == 0;
            final int size = isTall ? TALL_SIZE : SHORT_SIZE;
            final FrameLayout view = new FrameLayout(mContext);
            view.setLayoutParams(new ViewGroup.LayoutParams(size, size));
            return view;
        }
    }
}
