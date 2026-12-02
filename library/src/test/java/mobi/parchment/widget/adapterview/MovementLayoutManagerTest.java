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
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.Arrays;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingGridPatternView;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingGridView;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class MovementLayoutManagerTest {
    private static final int LENGTH = 300;
    private static final int BREADTH = 64;
    private static final int EIGHT_CARD_VIEWPORT = 480;
    private final CountingAdapter mAdapter = new CountingAdapter();
    private FrameLayout mContent;

    @Before
    public void setUp() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mContent = new FrameLayout(activity);
        activity.setContentView(mContent);
    }

    @Test
    public void
            horizontalScrollInsideTheWindow_offsetsWithoutBindingMeasuringOrLayingOutChildren() {
        final CountingListView list = list(R.layout.counting_circular_list_view, LENGTH, BREADTH);
        final Row first = (Row) list.getChildAt(0);
        final int left = first.getLeft();
        final int childCount = list.getChildCount();
        drag(list.mGestureListener, 8, 0);
        assertThat(first.getLeft()).isEqualTo(left - 8);
        assertThat(list.getChildCount()).isEqualTo(childCount);
        assertThat(mAdapter.mBinds).isZero();
        assertThat(mAdapter.mMeasures).isZero();
        assertThat(mAdapter.mLayouts).isZero();
    }

    @Test
    public void verticalScroll_movesOnlyTheScrollAxisAndLaysOutOnlyEnteringItems() {
        final CountingListView list = list(R.layout.counting_vertical_list_view, BREADTH, LENGTH);
        final Row first = (Row) list.getChildAt(0);
        final int top = first.getTop();
        final int left = first.getLeft();
        drag(list.mGestureListener, 0, BREADTH);
        assertThat(first.getTop()).isEqualTo(top - BREADTH);
        assertThat(first.getLeft()).isEqualTo(left);
        assertThat(mAdapter.mBinds).isEqualTo(1);
        assertThat(mAdapter.mLayouts).isEqualTo(1);
    }

    @Test
    public void
            circularScrollAcrossTheSeam_recyclesAndLaysOutOnlyTheEnteringItemInBothDirections() {
        final CountingListView list = list(R.layout.counting_circular_list_view, LENGTH, BREADTH);
        final View first = list.getChildAt(0);
        drag(list.mGestureListener, -32, 0);
        assertThat(list.getPositionForView(list.getChildAt(0))).isEqualTo(mAdapter.getCount() - 1);
        assertThat(first.getLeft()).isEqualTo(32);
        assertThat(mAdapter.mLayouts).isEqualTo(1);

        mAdapter.resetOperations();
        drag(list.mGestureListener, 65, 0);
        assertThat(list.getPositionForView(list.getChildAt(0))).isZero();
        assertThat(first.getLeft()).isEqualTo(-33);
        assertThat(mAdapter.mLayouts).isEqualTo(mAdapter.mBinds);
    }

    @Test
    public void gridMovementIntoAPartialLastGroup_laysOutOnlyItsSingleEnteringChild() {
        mAdapter.mCount = 7;
        final CountingGridView grid =
                (CountingGridView)
                        View.inflate(mContent.getContext(), R.layout.counting_grid_view, null);
        grid.setAdapter(mAdapter);
        attach(grid, LENGTH, BREADTH);
        final View retained = grid.getChildAt(1);
        final int left = retained.getLeft();
        drag(grid.mGestureListener, BREADTH, 0);
        assertThat(retained.getLeft()).isEqualTo(left - BREADTH);
        assertThat(grid.getPositionForView(grid.getChildAt(grid.getChildCount() - 1))).isEqualTo(6);
        assertThat(mAdapter.mBinds).isOne();
        assertThat(mAdapter.mLayouts).isOne();
    }

    @Test
    public void patternedGroups_keepTheirLogicalStartAndChildInsetsOnForwardAndBackwardFills() {
        final CountingGridPatternView grid =
                (CountingGridPatternView)
                        View.inflate(
                                mContent.getContext(), R.layout.counting_grid_pattern_view, null);
        grid.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(0, 1, 1, 1)));
        grid.setAdapter(mAdapter);
        attach(grid, LENGTH, BREADTH);
        final View retained = grid.getChildAt(2);
        final int initialLeft = retained.getLeft();
        drag(grid.mGestureListener, 140, 0);
        assertThat(retained.getLeft()).isEqualTo(initialLeft - 140);
        assertThat(grid.mLayoutManager.getDrawnCellStart(0)).isEqualTo(retained.getLeft());
        assertThat(mAdapter.mLayouts).isEqualTo(mAdapter.mBinds);
        mAdapter.resetOperations();
        drag(grid.mGestureListener, -140, 0);
        assertThat(retained.getLeft()).isEqualTo(initialLeft);
        assertThat(grid.getPositionForView(grid.getChildAt(0))).isZero();
        assertThat(grid.mLayoutManager.getDrawnCellStart(0)).isZero();
        assertThat(mAdapter.mLayouts).isEqualTo(mAdapter.mBinds);
    }

    @Test
    public void aRealLayoutAfterASizeChange_remeasuresAndRepositionsRetainedChildren() {
        final CountingListView list = list(R.layout.counting_circular_list_view, LENGTH, BREADTH);
        final View first = list.getChildAt(0);
        final ViewGroup.LayoutParams params = first.getLayoutParams();
        params.width = BREADTH + 12;
        first.setLayoutParams(params);
        layout(list, LENGTH, BREADTH);
        assertThat(first.getWidth()).isEqualTo(BREADTH + 12);
        assertThat(list.getChildAt(1).getLeft()).isEqualTo(BREADTH + 12);
        assertThat(mAdapter.mMeasures).isPositive();
        assertThat(mAdapter.mLayouts).isPositive();
    }

    @Test
    public void repeatedOffscreenSnapJumps_reuseTheirTemporaryMeasurementViews() {
        final CountingListView list = list(R.layout.counting_list_view, LENGTH, BREADTH);
        jump(list, 200);
        jump(list, 400);
        final int createdAfterWarmUp = mAdapter.mCreates;
        for (int jump = 0; jump < 50; jump++) {
            final int target = jump % 2 == 0 ? 200 : 400;
            jump(list, target);
        }
        assertThat(mAdapter.mCreates).isEqualTo(createdAfterWarmUp);
    }

    @Test
    public void anOffscreenSizingProbeWithTransientStateIsNeverReattached() {
        final CountingListView list = list(R.layout.counting_list_view, LENGTH, BREADTH);
        mAdapter.mTransientProbePosition = 200;
        jump(list, mAdapter.mTransientProbePosition);
        assertThat(mAdapter.mTransientProbe).isNotNull();
        assertThat(list.mLayoutManager.getViewForPosition(mAdapter.mTransientProbePosition))
                .isNotSameAs(mAdapter.mTransientProbe);
    }

    @Test
    public void repeatedDeepJumpsReuseAllEightCardsInTheOutgoingViewport() {
        final SettleListView list = eightCardList();
        int createdAfterWarmup = 0;
        for (int jump = 0; jump < 18; jump++) {
            final int position = jump % 2 == 0 ? 900 : 60;
            list.setSelection(position);
            layout(list, BREADTH, EIGHT_CARD_VIEWPORT);
            assertThat(list.getChildCount()).isEqualTo(8);
            assertThat(list.getFirstVisiblePosition()).isEqualTo(position);
            if (jump == 1) createdAfterWarmup = mAdapter.mCreates;
        }
        assertThat(mAdapter.mCreates - createdAfterWarmup).isZero();
    }

    @Test
    public void aJumpWithAnIncompatibleTargetTypeKeepsOnlyFiveUnusedOutgoingCards() {
        mAdapter.mDeepType = 1;
        final SettleListView list = eightCardList();
        list.setSelection(900);
        layout(list, BREADTH, EIGHT_CARD_VIEWPORT);
        final int creations = mAdapter.mCreates;
        list.setSelection(60);
        layout(list, BREADTH, EIGHT_CARD_VIEWPORT);
        assertThat(mAdapter.mCreates - creations).isEqualTo(3);
    }

    @Test
    public void ignoredJumpRowsAlwaysReceiveANewView() {
        mAdapter.mDeepType = Adapter.IGNORE_ITEM_VIEW_TYPE;
        final SettleListView list = eightCardList();
        list.setSelection(900);
        layout(list, BREADTH, EIGHT_CARD_VIEWPORT);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(900);
        final int creations = mAdapter.mCreates;
        list.setSelection(800);
        layout(list, BREADTH, EIGHT_CARD_VIEWPORT);
        // One offscreen sizing probe and eight newly attached ignored rows.
        assertThat(mAdapter.mCreates - creations).isEqualTo(9);
    }

    @Test
    public void detachingBeforeAJumpLayoutDropsTheExtraScrap() {
        final SettleListView list = eightCardList();
        list.setSelection(900);
        mContent.removeView(list);
        final int creations = mAdapter.mCreates;
        final AdapterViewManager recycler = list.getLayoutManager().getAdapterViewManager();
        final int spec = View.MeasureSpec.makeMeasureSpec(BREADTH, View.MeasureSpec.EXACTLY);
        for (int position = 0; position < 8; position++)
            recycler.getView(mContent, position, spec, spec);
        assertThat(mAdapter.mCreates - creations).isEqualTo(3);
    }

    @Test
    public void replacingTheAdapterBeforeAJumpLayoutClearsEveryOldView() {
        final SettleListView list = eightCardList();
        list.setSelection(900);
        final CountingAdapter replacement = new CountingAdapter();
        list.setAdapter(replacement);
        layout(list, BREADTH, EIGHT_CARD_VIEWPORT);
        assertThat(replacement.mCreates).isEqualTo(8);
        for (int index = 0; index < list.getChildCount(); index++) {
            final Row row = (Row) list.getChildAt(index);
            assertThat(row.mCounter).isSameAs(replacement);
        }
    }

    private SettleListView eightCardList() {
        final SettleListView list =
                (SettleListView)
                        View.inflate(mContent.getContext(), R.layout.settle_list_on_screen, null);
        list.setAdapter(mAdapter);
        attach(list, BREADTH, EIGHT_CARD_VIEWPORT);
        list.setItemViewCacheSize(2);
        list.setItemPrefetchEnabled(true);
        return list;
    }

    @Test
    public void overshootingBothEnds_reusesTheEndpointCellsMeasuredDuringRecovery() {
        mAdapter.mCount = 12;
        final CountingListView list = list(R.layout.counting_list_view, LENGTH, BREADTH);
        drag(list.mGestureListener, 2000, 0);
        drag(list.mGestureListener, -2000, 0);
        final int createdAfterWarmUp = mAdapter.mCreates;
        for (int sweep = 0; sweep < 5; sweep++) {
            drag(list.mGestureListener, 2000, 0);
            assertThat(list.mLayoutManager.getViewForPosition(11).getLeft()).isEqualTo(118);
            drag(list.mGestureListener, -2000, 0);
            assertThat(list.mLayoutManager.getViewForPosition(0).getLeft()).isEqualTo(118);
        }
        assertThat(mAdapter.mCreates).isEqualTo(createdAfterWarmUp);
    }

    @Test
    public void aBoundCacheReversalRestoresTheSameRowWithoutRebinding() {
        final CountingListView list = list(R.layout.counting_circular_list_view, LENGTH, BREADTH);
        list.setItemViewCacheSize(2);
        final View first = list.getChildAt(0);
        drag(list.mGestureListener, 70, 0);
        assertThat(list.mLayoutManager.getViewForPosition(0)).isNull();
        mAdapter.resetOperations();
        drag(list.mGestureListener, -70, 0);
        assertThat(list.mLayoutManager.getViewForPosition(0)).isSameAs(first);
        assertThat(mAdapter.mBinds).isZero();
    }

    @Test
    public void prefetchPredictsTheFirstUnattachedPositionInTheScrollDirection() {
        final CountingListView list = list(R.layout.counting_circular_list_view, LENGTH, BREADTH);
        assertThat(list.mLayoutManager.adjacentPosition(-8)).isEqualTo(5);
        assertThat(list.mLayoutManager.adjacentPosition(8)).isEqualTo(mAdapter.getCount() - 1);
        assertThat(list.mLayoutManager.adjacentPosition(0))
                .isEqualTo(LayoutManager.INVALID_POSITION);
        final CountingListView finite = list(R.layout.counting_list_view, LENGTH, BREADTH);
        assertThat(finite.mLayoutManager.adjacentPosition(8))
                .isEqualTo(LayoutManager.INVALID_POSITION);
        finite.setAdapter(null);
        assertThat(finite.mLayoutManager.adjacentPosition(-8))
                .isEqualTo(LayoutManager.INVALID_POSITION);
    }

    private void jump(final CountingListView list, final int target) {
        assertThat(list.mLayoutManager.getViewForPosition(target)).isNull();
        list.setSelection(target);
        layout(list, LENGTH, BREADTH);
        assertThat(list.mLayoutManager.getViewForPosition(target)).isNotNull();
    }

    private CountingListView list(final int resource, final int width, final int height) {
        final CountingListView list =
                (CountingListView) View.inflate(mContent.getContext(), resource, null);
        list.setAdapter(mAdapter);
        attach(list, width, height);
        return list;
    }

    private void attach(final View view, final int width, final int height) {
        mContent.addView(view, new FrameLayout.LayoutParams(width, height));
        shadowOf(Looper.getMainLooper()).idle();
        layout(view, width, height);
        mAdapter.resetOperations();
    }

    private static void layout(final View view, final int width, final int height) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, width, height);
    }

    private static void drag(final ChildTouchGestureListener listener, final int x, final int y) {
        final MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 160, 160, 0);
        final MotionEvent move =
                MotionEvent.obtain(
                        0,
                        10,
                        MotionEvent.ACTION_MOVE,
                        160 - 80 * Integer.signum(x),
                        160 - 80 * Integer.signum(y),
                        0);
        listener.onDown(down);
        listener.onScroll(down, move, x, y);
        shadowOf(Looper.getMainLooper()).idle();
        down.recycle();
        move.recycle();
    }

    private static final class CountingAdapter extends BaseAdapter {
        private int mCount = 1000;
        private int mCreates;
        private int mDeepType;
        private int mTransientProbePosition = -1;
        private View mTransientProbe;
        private int mBinds;
        private int mLayouts;
        private int mMeasures;

        private void resetOperations() {
            mBinds = 0;
            mLayouts = 0;
            mMeasures = 0;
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
            return position >= 500 ? mDeepType : 0;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds++;
            final int type = getItemViewType(position);
            final View view;
            if (recycled != null) {
                assertThat(type).isNotEqualTo(Adapter.IGNORE_ITEM_VIEW_TYPE);
                assertThat(recycled.getTag()).isEqualTo(type);
                view = recycled;
            } else {
                mCreates++;
                view = new Row(parent.getContext(), this);
                view.setTag(type);
            }
            if (position == mTransientProbePosition && mTransientProbe == null) {
                mTransientProbe = view;
                view.setHasTransientState(true);
            }
            return view;
        }
    }

    private static final class Row extends View {
        private final CountingAdapter mCounter;

        private Row(final Context context, final CountingAdapter counter) {
            super(context);
            mCounter = counter;
            setLayoutParams(new ViewGroup.LayoutParams(BREADTH, BREADTH));
        }

        @Override
        public void layout(final int left, final int top, final int right, final int bottom) {
            mCounter.mLayouts++;
            super.layout(left, top, right, bottom);
        }

        @Override
        protected void onMeasure(final int widthSpec, final int heightSpec) {
            mCounter.mMeasures++;
            super.onMeasure(widthSpec, heightSpec);
        }
    }
}
