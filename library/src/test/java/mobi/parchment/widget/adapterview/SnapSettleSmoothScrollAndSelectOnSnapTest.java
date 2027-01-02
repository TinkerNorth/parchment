// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleGridPatternView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleGridView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class SnapSettleSmoothScrollAndSelectOnSnapTest extends SnapSettleTestSupport {

    @Test
    public void listCenterSnap_smoothScrollToACellOffScreen_settlesWithThatCellCentred() {
        final SettleListView view = listView();
        assertThat(view.getLayoutManager().getViewForPosition(SEVENTH_CELL)).isNull();

        smoothScroll(view, SEVENTH_CELL);

        assertSettled(view);
        assertThat(topOfPosition(view, SEVENTH_CELL)).isEqualTo(CENTRED_LIST_CELL_START);
    }

    @Test
    public void listStartSnap_smoothScrollBackToAnEarlierCell_settlesWithItAtTheStart() {
        final SettleListView view =
                listView(R.layout.settle_list_start, WITHIN_CONTENT_CELL_SIZE, ADAPTER_SIZE);
        select(view, SEVENTH_CELL);
        assertThat(topOfPosition(view, SEVENTH_CELL)).isEqualTo(FIRST_ROW_START);

        smoothScroll(view, THIRD_CELL);

        assertSettled(view);
        assertThat(topOfPosition(view, THIRD_CELL)).isEqualTo(FIRST_ROW_START);
    }

    @Test
    public void listEndSnap_smoothScrollToALaterCell_settlesWithItsEndAtTheViewEnd() {
        final SettleListView view =
                listView(R.layout.settle_list_end, WITHIN_CONTENT_CELL_SIZE, ADAPTER_SIZE);

        smoothScroll(view, SEVENTH_CELL);

        assertSettled(view);
        assertThat(bottomOfPosition(view, SEVENTH_CELL)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void listOnScreenSnap_smoothScrollToACellPastTheEnd_settlesWithItsEndAtTheViewEnd() {
        final SettleListView view =
                listView(R.layout.settle_list_on_screen, WITHIN_CONTENT_CELL_SIZE, ADAPTER_SIZE);

        smoothScroll(view, SEVENTH_CELL);

        assertSettled(view);
        assertThat(bottomOfPosition(view, SEVENTH_CELL)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void
            listOnScreenSnap_smoothScrollWhoseFrameCarriesTheWholeSeek_settlesWithItsEndAtTheViewEnd() {
        final SettleListView view =
                listView(R.layout.settle_list_on_screen, WITHIN_CONTENT_CELL_SIZE, ADAPTER_SIZE);
        view.reset();

        view.smoothScrollToPosition(SEVENTH_CELL);
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertSettled(view);
        assertThat(bottomOfPosition(view, SEVENTH_CELL)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void
            listOnScreenSnap_smoothScrollToACellBeforeTheStart_settlesWithItsStartAtTheViewStart() {
        final SettleListView view =
                listView(R.layout.settle_list_on_screen, WITHIN_CONTENT_CELL_SIZE, ADAPTER_SIZE);
        smoothScroll(view, SEVENTH_CELL);
        assertThat(view.getLayoutManager().getViewForPosition(THIRD_CELL)).isNull();

        smoothScroll(view, THIRD_CELL);

        assertSettled(view);
        assertThat(topOfPosition(view, THIRD_CELL)).isEqualTo(FIRST_ROW_START);
    }

    @Test
    public void gridCenterSnap_smoothScrollToAPositionInALaterRow_settlesWithThatRowCentred() {
        final SettleGridView view = gridView();

        smoothScroll(view, LAST_VIEW_OF_THE_FOURTH_ROW);

        assertSettled(view);
        assertThat(topOfPosition(view, FIRST_VIEW_OF_THE_FOURTH_ROW))
                .isEqualTo(CENTRED_LIST_CELL_START);
    }

    @Test
    public void
            gridPatternCenterSnap_smoothScrollToAPositionInALaterGroup_settlesWithThatGroupCentred() {
        final SettleGridPatternView view = nonUniformGridPatternView();
        assertThat(view.getLayoutManager().getViewForPosition(A_POSITION_IN_A_LATE_TALL_GROUP))
                .isNull();

        smoothScroll(view, A_POSITION_IN_A_LATE_TALL_GROUP);

        assertSettled(view);
        assertThat(topOfPosition(view, FIRST_POSITION_OF_THAT_TALL_GROUP))
                .isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void
            gridPatternCenterSnap_scrollingHorizontally_smoothScroll_settlesWithTheGroupCentred() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_horizontal, ADAPTER_SIZE, false);

        smoothScroll(view, FIRST_VIEW_OF_THE_THIRD_CELL);

        assertSettled(view);
        assertThat(leftOfPosition(view, FIRST_VIEW_OF_THE_THIRD_CELL))
                .isEqualTo(HORIZONTAL_CENTRED_CELL_START);
    }

    @Test
    public void listStartSnap_scrollWithinContent_smoothScrollToTheLastCell_restsAtTheContentEnd() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_start_within_content,
                        WITHIN_CONTENT_CELL_SIZE,
                        ADAPTER_SIZE);

        smoothScroll(view, LAST_CELL);

        assertSettled(view);
        assertThat(topOfPosition(view, LAST_CELL)).isEqualTo(THIRD_ROW_START);
        assertThat(contentEnd(view)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void circularScroll_smoothScrollToTheLastCellFromTheFirst_goesBackOneCell() {
        final SettleListView view =
                listView(R.layout.settle_list_circular, WITHIN_CONTENT_CELL_SIZE, ADAPTER_SIZE);

        smoothScroll(view, LAST_CELL);

        assertSettled(view);
        assertThat(topOfPosition(view, LAST_CELL)).isEqualTo(FIRST_ROW_START);
        assertThat(topOfPosition(view, FIRST_CELL)).isEqualTo(SECOND_ROW_START);
    }

    @Test
    public void viewPager_smoothScrollToACellThreePagesAway_crossesThePages() {
        final SettleListView view =
                listView(R.layout.settle_list_view_pager, WITHIN_CONTENT_CELL_SIZE, ADAPTER_SIZE);
        layOutAtRest(view);

        smoothScroll(view, FOURTH_CELL);

        assertSettled(view);
        assertThat(topOfPosition(view, FOURTH_CELL)).isEqualTo(FIRST_ROW_START);
    }

    @Test
    public void viewPager_smoothScrollDuringAPageFling_landsOnTheTargetWithOneSettling() {
        final SettleListView view =
                listView(R.layout.settle_list_view_pager, WITHIN_CONTENT_CELL_SIZE, ADAPTER_SIZE);
        layOutAtRest(view);
        final RecordingScrollListener scrollStates = new RecordingScrollListener();
        view.setOnScrollListener(scrollStates);
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onDown(down());
        gestureListener.onFling(down(), moveBy(DRAG_DISTANCE), FLING_VELOCITY, FLING_VELOCITY);
        gestureListener.onUp();
        runOneFrame();
        runOneFrame();

        smoothScroll(view, SIXTH_CELL);

        assertSettled(view);
        assertThat(topOfPosition(view, SIXTH_CELL)).isEqualTo(FIRST_ROW_START);
        assertThat(scrollStates.mStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void
            gridPatternEndSnap_smoothScrollWithEveryFrameDoubled_restsOnTheTargetWithoutAReversal() {
        final SettleGridPatternView view =
                nonUniformGridPatternView(
                        R.layout.settle_grid_pattern_end, NON_UNIFORM_ADAPTER_SIZE);
        view.setSelection(FOURTH_CELL);
        layOutAtRest(view);
        final RecordingScrollListener scrollListener = new RecordingScrollListener();
        view.setOnScrollListener(scrollListener);
        view.reset();

        view.smoothScrollToPosition(NINTH_CELL);
        runFramesDoubled(view);

        assertSettled(view);
        assertThat(bottomOfPosition(view, LAST_OF_THE_NINTH_CELLS_GROUP)).isEqualTo(VIEW_SIZE);
        assertThat(scrollListener.mDisplacements).are(new IsNegative());
        assertThat(scrollListener.mStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void
            gridPatternCenterSnap_smoothScrollAcrossManyGroupsAfterAStall_restsOnTheTargetAndReportsSettlingThenIdle() {
        final SettleGridPatternView view =
                nonUniformGridPatternView(
                        R.layout.settle_grid_pattern_center, MANY_GROUPS_ADAPTER_SIZE);
        view.setSelection(FOURTH_CELL);
        layOutAtRest(view);
        final RecordingScrollListener scrollListener = new RecordingScrollListener();
        view.setOnScrollListener(scrollListener);
        view.reset();

        view.smoothScrollToPosition(A_POSITION_MANY_GROUPS_ON);
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertSettled(view);
        assertThat(topOfPosition(view, FIRST_POSITION_OF_THAT_FAR_GROUP))
                .isEqualTo(CENTRED_CELL_START);
        assertThat(scrollListener.mStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void listCenterSnap_stalledSmoothScrollsThereAndBack_neverResetTheContent() {
        assertStalledScrollsThereAndBack(listView(), LAST_CELL);
    }

    @Test
    public void listStartSnap_stalledSmoothScrollsThereAndBack_neverResetTheContent() {
        assertStalledScrollsThereAndBack(
                listView(R.layout.settle_list_start, WITHIN_CONTENT_CELL_SIZE, ADAPTER_SIZE),
                LAST_CELL);
    }

    @Test
    public void listEndSnap_stalledSmoothScrollsThereAndBack_neverResetTheContent() {
        assertStalledScrollsThereAndBack(
                listView(R.layout.settle_list_end, WITHIN_CONTENT_CELL_SIZE, ADAPTER_SIZE),
                LAST_CELL);
    }

    @Test
    public void listOnScreenSnap_stalledSmoothScrollsThereAndBack_neverResetTheContent() {
        assertStalledScrollsThereAndBack(
                listView(R.layout.settle_list_on_screen, WITHIN_CONTENT_CELL_SIZE, ADAPTER_SIZE),
                LAST_CELL);
    }

    @Test
    public void circularScroll_stalledSmoothScrollsThereAndBack_neverResetTheContent() {
        assertStalledScrollsThereAndBack(
                listView(R.layout.settle_list_circular, WITHIN_CONTENT_CELL_SIZE, ADAPTER_SIZE),
                A_CELL_HALF_WAY_ROUND);
    }

    @Test
    public void viewPager_stalledSmoothScrollsThereAndBack_neverResetTheContent() {
        final SettleListView view =
                listView(R.layout.settle_list_view_pager, WITHIN_CONTENT_CELL_SIZE, ADAPTER_SIZE);
        layOutAtRest(view);
        assertStalledScrollsThereAndBack(view, LAST_CELL);
    }

    @Test
    public void
            listStartSnap_scrollWithinContent_stalledSmoothScrollsThereAndBack_neverResetTheContent() {
        assertStalledScrollsThereAndBack(
                listView(
                        R.layout.settle_list_start_within_content,
                        WITHIN_CONTENT_CELL_SIZE,
                        ADAPTER_SIZE),
                LAST_CELL);
    }

    @Test
    public void gridCenterSnap_stalledSmoothScrollsThereAndBack_neverResetTheContent() {
        assertStalledScrollsThereAndBack(gridView(), LAST_CELL);
    }

    @Test
    public void gridPatternCenterSnap_stalledSmoothScrollsThereAndBack_neverResetTheContent() {
        assertStalledScrollsThereAndBack(centerGridPatternView(ADAPTER_SIZE), LAST_CELL);
    }

    @Test
    public void gridPatternEndSnap_stalledSmoothScrollsThereAndBack_neverResetTheContent() {
        assertStalledScrollsThereAndBack(
                gridPatternView(R.layout.settle_grid_pattern_end, ADAPTER_SIZE, true), LAST_CELL);
    }

    @Test
    public void
            gridPatternCenterSnap_nonUniformGroups_stalledSmoothScrollsThereAndBack_neverResetTheContent() {
        assertStalledScrollsThereAndBack(nonUniformGridPatternView(), LAST_NON_UNIFORM_CELL);
    }

    @Test
    public void smoothScroll_thenATouchDown_settlesOnTheNearestCell() {
        final SettleListView view = listView();
        view.smoothScrollToPosition(SEVENTH_CELL);
        runOneFrame();
        runOneFrame();
        assertThat(childTops(view)).doesNotContain(CENTRED_LIST_CELL_START);

        touch(view);

        assertSettled(view);
        assertThat(childTops(view)).contains(CENTRED_LIST_CELL_START);
    }

    @Test
    public void smoothScroll_withSelectOnSnap_selectsTheTargetOnce() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_start_select_on_snap,
                        WITHIN_CONTENT_CELL_SIZE,
                        ADAPTER_SIZE);
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        view.setOnItemSelectedListener(selections);

        smoothScroll(view, SEVENTH_CELL);

        assertSettled(view);
        assertThat(topOfPosition(view, SEVENTH_CELL)).isEqualTo(FIRST_ROW_START);
        assertThat(selections.mSelectionCount).isEqualTo(1);
        assertThat(selections.mLastPosition).isEqualTo(SEVENTH_CELL);
    }

    @Test
    public void circularScroll_withSelectOnSnap_aTapOnACellFullyOnScreen_keepsThatCellSelected() {
        final SettleListView view = circularSelectOnSnapListView();
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        view.setOnItemSelectedListener(selections);
        final View cellFullyOnScreen = childAtTop(view, SECOND_UNEVEN_ROW_START);

        tap(view, cellFullyOnScreen);

        assertSettled(view);
        assertThat(cellFullyOnScreen.getTop()).isEqualTo(SECOND_UNEVEN_ROW_START);
        assertThat(selections.mPositions).containsExactly(SECOND_CELL);
    }

    @Test
    public void
            circularScroll_withSelectOnSnap_aTapOnACellPartlyOffScreen_snapsItOnAndKeepsItSelected() {
        final SettleListView view = circularSelectOnSnapListView();
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        view.setOnItemSelectedListener(selections);
        final View cellPartlyOffScreen = childAtTop(view, THIRD_UNEVEN_ROW_START);

        tap(view, cellPartlyOffScreen);

        assertSettled(view);
        assertThat(cellPartlyOffScreen.getTop()).isEqualTo(LAST_UNEVEN_ROW_START);
        assertThat(selections.mPositions).containsExactly(THIRD_CELL);
    }

    @Test
    public void
            circularScroll_withSelectOnSnap_aFlingWithSeveralCellsFullyOnScreen_selectsNothing() {
        final SettleListView view = circularSelectOnSnapListView();
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        view.setOnItemSelectedListener(selections);

        fling(view, FLING_VELOCITY);

        assertSettled(view);
        assertThat(selections.mPositions).isEmpty();
    }

    @Test
    public void
            circularScroll_withSelectOnSnap_cellsTheSizeOfTheView_aFlingSelectsTheCellItSnapsOn() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_circular_start_select_on_snap,
                        VIEW_SIZE,
                        ADAPTER_SIZE);
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        view.setOnItemSelectedListener(selections);

        fling(view, FLING_VELOCITY);

        assertSettled(view);
        assertThat(topOfPosition(view, SECOND_CELL)).isEqualTo(FIRST_ROW_START);
        assertThat(selections.mPositions).containsExactly(FIRST_CELL, SECOND_CELL);
    }

    @Test
    public void
            gridPatternCircularScroll_withSelectOnSnap_aTapOnAGroupPartlyOffScreen_snapsItOnAndKeepsItSelected() {
        final SettleGridPatternView view =
                gridPatternView(
                        R.layout.settle_grid_pattern_circular_select_on_snap, ADAPTER_SIZE, true);
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        view.setOnItemSelectedListener(selections);
        final View firstViewOfTheSecondGroup = childOfPosition(view, FIRST_VIEW_OF_SECOND_CELL);
        assertThat(cellStarts(view)).containsExactly(FIRST_ROW_START, SECOND_PATTERN_GROUP_START);

        tap(view, firstViewOfTheSecondGroup);

        assertSettled(view);
        assertThat(cellStarts(view))
                .containsExactly(
                        FIRST_PATTERN_GROUP_PUSHED_START, SECOND_PATTERN_GROUP_SNAPPED_START);
        assertThat(firstViewOfTheSecondGroup.getTop())
                .isEqualTo(SECOND_PATTERN_GROUP_SNAPPED_START);
        assertThat(selections.mPositions).containsExactly(FIRST_VIEW_OF_SECOND_CELL);
    }

    @Test
    public void
            gridPatternCircularScroll_withSelectOnSnap_aTapOnAGroupFullyOnScreen_keepsThatGroupSelected() {
        final SettleGridPatternView view = shortGroupsCircularSelectOnSnapGridPatternView();
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        view.setOnItemSelectedListener(selections);
        final View firstViewOfTheSecondGroup = childOfPosition(view, FIRST_VIEW_OF_SECOND_CELL);
        assertThat(firstViewOfTheSecondGroup.getTop()).isEqualTo(SECOND_SHORT_PATTERN_GROUP_START);

        tap(view, firstViewOfTheSecondGroup);

        assertSettled(view);
        assertThat(firstViewOfTheSecondGroup.getTop()).isEqualTo(SECOND_SHORT_PATTERN_GROUP_START);
        assertThat(selections.mPositions).containsExactly(FIRST_VIEW_OF_SECOND_CELL);
    }

    @Test
    public void
            gridPatternCircularScroll_withSelectOnSnap_aFlingWithSeveralGroupsFullyOnScreen_selectsNothing() {
        final SettleGridPatternView view = shortGroupsCircularSelectOnSnapGridPatternView();
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        view.setOnItemSelectedListener(selections);

        fling(view, FLING_VELOCITY);

        assertSettled(view);
        assertThat(selections.mPositions).isEmpty();
    }

    @Test
    public void smoothScroll_toTheCellAlreadyAtTheSnapPosition_requestsNoFrame() {
        final SettleListView view = listView();
        assertThat(topOfPosition(view, FIRST_CELL)).isEqualTo(CENTRED_LIST_CELL_START);

        smoothScroll(view, FIRST_CELL);

        assertThat(view.getFrameRequests()).isEqualTo(0);
        assertThat(view.getGestureListener().getState()).isEqualTo(AdapterAnimator.State.notMoving);
    }

    @Test
    public void smoothScroll_onAWrapContentViewThatRevealsALargerCell_stillSettlesOnTheTarget() {
        final SettleListView view = wrappingListView();
        assertThat(view.getWidth()).isEqualTo(NARROW_CELL_BREADTH);

        smoothScroll(view, LAST_CELL);

        assertSettled(view);
        assertThat(view.getWidth()).isEqualTo(WIDE_CELL_BREADTH);
        assertThat(topOfPosition(view, LAST_CELL)).isEqualTo(SECOND_ROW_START);
    }

    private SettleListView wrappingListView() {
        final SettleListView view =
                (SettleListView) View.inflate(mActivity, R.layout.settle_list_wrap_content, null);
        view.setAdapter(new WideningAdapter(mActivity, ADAPTER_SIZE));
        mContent.addView(
                view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, VIEW_SIZE));
        layOutWrapping(view);
        return view;
    }

    private void layOutWrapping(final View view) {
        final int breadthSpec =
                View.MeasureSpec.makeMeasureSpec(VIEW_BREADTH, View.MeasureSpec.AT_MOST);
        final int sizeSpec = View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(breadthSpec, sizeSpec);
        final int measuredBreadth = view.getMeasuredWidth();
        view.layout(0, 0, measuredBreadth, VIEW_SIZE);
    }

    private SettleGridPatternView shortGroupsCircularSelectOnSnapGridPatternView() {
        return gridPatternView(
                R.layout.settle_grid_pattern_circular_select_on_snap_short_groups,
                ADAPTER_SIZE,
                true);
    }

    private SettleListView circularSelectOnSnapListView() {
        return listView(
                R.layout.settle_list_circular_start_select_on_snap, UNEVEN_CELL_SIZE, ADAPTER_SIZE);
    }

    private void assertStalledScrollsThereAndBack(final SettleView view, final int lastPosition) {
        final RecordingScrollListener scrollListener = new RecordingScrollListener();
        view.setOnScrollListener(scrollListener);

        stalledSmoothScroll(view, lastPosition);
        assertSettled(view);
        assertThat(childOfPosition((ViewGroup) view, lastPosition)).isNotNull();
        assertThat(scrollListener.mStates).containsExactly(ScrollState.settling, ScrollState.idle);

        stalledSmoothScroll(view, FIRST_CELL);
        assertSettled(view);
        assertThat(childOfPosition((ViewGroup) view, FIRST_CELL)).isNotNull();
        assertThat(scrollListener.mStates)
                .containsExactly(
                        ScrollState.settling,
                        ScrollState.idle,
                        ScrollState.settling,
                        ScrollState.idle);
    }

    private void stalledSmoothScroll(final SettleView view, final int position) {
        view.reset();
        view.smoothScrollToPosition(position);
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();
    }

    private void runFramesDoubled(final SettleView view) {
        for (int frame = 0; frame < DOUBLED_FRAME_LIMIT; frame++) {
            final boolean isAtRest =
                    view.getGestureListener().getState() == AdapterAnimator.State.notMoving;
            if (isAtRest) return;
            ShadowSystemClock.advanceBy(Duration.ofMillis(ONE_FRAME));
            runOneFrame();
        }
    }

    private void runOneFrame() {
        shadowOf(Looper.getMainLooper()).runOneTask();
    }

    /** Cells of one height whose breadth doubles from the seventh cell on. */
    private static final class WideningAdapter extends BaseAdapter {
        private static final int NARROW_VIEW_TYPE = 0;
        private static final int WIDE_VIEW_TYPE = 1;
        private static final int VIEW_TYPE_COUNT = 2;
        private final Context mContext;
        private final int mCount;

        WideningAdapter(final Context context, final int count) {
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
            return VIEW_TYPE_COUNT;
        }

        @Override
        public int getItemViewType(final int position) {
            if (isWide(position)) return WIDE_VIEW_TYPE;
            return NARROW_VIEW_TYPE;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = viewToFill(position, convertView);
            view.setTag(position);
            return view;
        }

        private View viewToFill(final int position, final View convertView) {
            if (convertView != null) return convertView;
            final int breadth = breadthOf(position);
            final FrameLayout view = new FrameLayout(mContext);
            view.setLayoutParams(new ViewGroup.LayoutParams(breadth, WITHIN_CONTENT_CELL_SIZE));
            return view;
        }

        private static int breadthOf(final int position) {
            if (isWide(position)) return WIDE_CELL_BREADTH;
            return NARROW_CELL_BREADTH;
        }

        private static boolean isWide(final int position) {
            return position >= FIRST_WIDE_CELL;
        }
    }
}
