// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.ScrollCompletionTest.Receipt;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.assertj.core.api.Condition;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
public class SnapSettleTest {

    private static final int VIEW_BREADTH = 400;
    private static final int VIEW_SIZE = 300;
    private static final int LIST_CELL_SIZE = 101;
    private static final int SHORT_ADAPTER_SIZE = 3;
    private static final int ADAPTER_SIZE = 9;
    private static final int FLING_THEN_SNAP_FRAME_REQUESTS = 36;
    private static final int FRAME_BUDGET = FLING_THEN_SNAP_FRAME_REQUESTS * 3;
    private static final float FLING_VELOCITY = -1000f;
    private static final float DRAG_DISTANCE = 45f;
    private static final int CENTRED_CELL_START = 48;
    private static final int PADDED_CENTRED_CELL_START = 53;
    private static final int PADDED_CELL_BREADTH_START = 15;
    private static final int STARTED_CELL_START = 0;
    private static final int ENDED_CELL_START = 96;
    private static final int ON_SCREEN_CELL_START = 0;
    private static final int HORIZONTAL_CENTRED_CELL_START = 123;
    private static final int CENTRED_LIST_CELL_START = 99;
    private static final int DRAGGED_CELL_START = -45;
    private static final int ODD_TALL_CELL_SIZE = VIEW_SIZE + 5;
    private static final int EVEN_TALL_CELL_SIZE = VIEW_SIZE + 6;
    private static final int CENTRED_TALL_CELL_START = -2;
    private static final int CENTRED_EVEN_TALL_CELL_START = -3;
    private static final int FIRST_VIEW_OF_SECOND_CELL = 3;
    private static final int LAST_VIEW_OF_SECOND_CELL = 5;
    private static final int PADDED_STARTED_CELL_START = 20;
    private static final int HORIZONTAL_PADDED_CENTRED_CELL_START = 118;
    private static final float FLING_TO_THE_END_VELOCITY = -2500f;
    private static final int WITHIN_CONTENT_CELL_SIZE = 100;
    private static final int SHORT_WITHIN_CONTENT_ADAPTER_SIZE = 4;
    private static final int UNEVEN_CELL_SIZE = 110;
    private static final int FIRST_ROW_START = 0;
    private static final int SECOND_ROW_START = WITHIN_CONTENT_CELL_SIZE;
    private static final int THIRD_ROW_START = 2 * WITHIN_CONTENT_CELL_SIZE;
    private static final int SECOND_UNEVEN_ROW_START = UNEVEN_CELL_SIZE;
    private static final int THIRD_UNEVEN_ROW_START = 2 * UNEVEN_CELL_SIZE;
    private static final int LAST_UNEVEN_ROW_START = VIEW_SIZE - UNEVEN_CELL_SIZE;
    private static final int MIDDLE_UNEVEN_ROW_START = LAST_UNEVEN_ROW_START - UNEVEN_CELL_SIZE;
    private static final int CUT_UNEVEN_ROW_START = MIDDLE_UNEVEN_ROW_START - UNEVEN_CELL_SIZE;
    private static final int THIRD_CELL = 2;
    private static final float DRAG_INTO_THE_CLAMP = 180f;
    private static final float DRAG_FURTHER_INTO_THE_CLAMP = 20f;
    private static final float DRAG_NEAR_THE_END = 650f;
    private static final float DRAG_INTO_THE_END = 250f;
    private static final int CENTRED_LAST_LIST_CELL_END = CENTRED_LIST_CELL_START + LIST_CELL_SIZE;
    private static final int SECOND_CELL = 1;
    private static final int LAST_CELL = ADAPTER_SIZE - 1;
    private static final float DRAG_STEP_PAST_THE_LAST_CELL = 150f;
    private static final int DRAG_STEPS_PAST_THE_LAST_CELL = 6;
    private static final int SEVENTH_CELL = 6;
    private static final int FIRST_CELL = 0;
    private static final int FOURTH_CELL = 3;
    private static final int SIXTH_CELL = 5;
    private static final long A_LATE_FRAME = 5000;
    private static final long ONE_FRAME = 16;
    private static final int NINTH_CELL = 8;
    private static final int A_CELL_HALF_WAY_ROUND = 4;
    private static final int LAST_OF_THE_NINTH_CELLS_GROUP = 9;
    private static final int MANY_GROUPS_ADAPTER_SIZE = 40;
    private static final int A_POSITION_MANY_GROUPS_ON = 36;
    private static final int FIRST_POSITION_OF_THAT_FAR_GROUP = 35;
    private static final int DOUBLED_FRAME_LIMIT = FRAME_BUDGET;
    private static final int FIRST_VIEW_OF_THE_THIRD_CELL = 6;
    private static final int FIRST_VIEW_OF_THE_FOURTH_ROW = 6;
    private static final int LAST_VIEW_OF_THE_FOURTH_ROW = 7;
    private static final int NON_UNIFORM_ADAPTER_SIZE = 20;
    private static final int LAST_NON_UNIFORM_CELL = NON_UNIFORM_ADAPTER_SIZE - 1;
    private static final int A_POSITION_IN_A_LATE_TALL_GROUP = 16;
    private static final int FIRST_POSITION_OF_THAT_TALL_GROUP = 15;
    private static final int NARROW_CELL_BREADTH = 100;
    private static final int WIDE_CELL_BREADTH = 200;
    private static final int FIRST_WIDE_CELL = 6;
    private static final int PATTERN_CELL_SPACING = 10;
    private static final int PATTERN_COLUMNS = 2;
    private static final int PATTERN_ROWS_PER_GROUP = 2;
    private static final float PATTERN_RATIO = 0.5f;
    private static final int PATTERN_COLUMN_BREADTH =
            (VIEW_BREADTH - PATTERN_CELL_SPACING) / PATTERN_COLUMNS;
    private static final int PATTERN_ROW_SIZE = (int) (PATTERN_COLUMN_BREADTH * PATTERN_RATIO);
    private static final int PATTERN_GROUP_SIZE =
            PATTERN_ROWS_PER_GROUP * PATTERN_ROW_SIZE + PATTERN_CELL_SPACING;
    private static final int SECOND_PATTERN_GROUP_START = PATTERN_GROUP_SIZE + PATTERN_CELL_SPACING;
    private static final int SECOND_PATTERN_GROUP_SNAPPED_START = VIEW_SIZE - PATTERN_GROUP_SIZE;
    private static final int FIRST_PATTERN_GROUP_PUSHED_START =
            SECOND_PATTERN_GROUP_SNAPPED_START - SECOND_PATTERN_GROUP_START;
    private static final float SHORT_PATTERN_RATIO = 0.25f;
    private static final int SHORT_PATTERN_ROW_SIZE =
            (int) (PATTERN_COLUMN_BREADTH * SHORT_PATTERN_RATIO);
    private static final int SHORT_PATTERN_GROUP_SIZE =
            PATTERN_ROWS_PER_GROUP * SHORT_PATTERN_ROW_SIZE + PATTERN_CELL_SPACING;
    private static final int SECOND_SHORT_PATTERN_GROUP_START =
            SHORT_PATTERN_GROUP_SIZE + PATTERN_CELL_SPACING;
    // Legacy spline baseline on main at a0688d7: 36 frames + 1 listener dedup request = 37.
    private static final int FLING_FRAME_REQUESTS = FLING_THEN_SNAP_FRAME_REQUESTS + 1;
    private static final int DRAG_RELEASE_SNAP_FRAME_REQUESTS = 9;
    private static final List<Integer> DRAG_RELEASE_SNAP_DISPLACEMENTS =
            Arrays.asList(-45, 15, 11, 9, 6, 3, 1);
    private static final int TAP_TO_SNAP_FRAME_REQUESTS = 16;
    private static final List<Integer> TAP_TO_SNAP_DISPLACEMENTS =
            Arrays.asList(-16, -14, -13, -12, -11, -10, -8, -7, -7, -5, -3, -3, -2);

    private Activity mActivity;
    private FrameLayout mContent;

    @Before
    public void setup() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mContent = new FrameLayout(mActivity);
        mActivity.setContentView(mContent);
    }

    @Test
    @Config(qualifiers = "420dpi")
    public void circularPatternFling_landsAcrossTheSeamOnTheDistanceBasedSnapCurve() {
        final int width = 192;
        final int height = 128;
        final int count = 1200;
        final int lastPage = count - 3;
        final SettleGridPatternView view =
                (SettleGridPatternView)
                        View.inflate(mActivity, R.layout.settle_grid_pattern_carousel, null);
        view.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 2, 2),
                        new GridPatternItemDefinition(0, 2, 1, 1),
                        new GridPatternItemDefinition(1, 2, 1, 1)));
        view.setAdapter(new StretchAdapter(mActivity, count));
        mContent.addView(view, new FrameLayout.LayoutParams(width, height));
        layoutAtSize(view, width, height);
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        view.setOnItemSelectedListener(selections);
        view.setSelection(lastPage);
        layoutAtSize(view, width, height);
        assertThat(leftOfPosition(view, lastPage)).isZero();
        assertThat(selections.mPositions).containsExactly(lastPage);

        final int velocity = -2402;
        final ScrollAnimator flight = new ScrollAnimator(mActivity, false);
        flight.flingBy(velocity, 0);
        final int naturalEnd = flight.getFinalOffset();
        final int adjustment = view.getLayoutManager().getFlingSnapAdjustment(view, naturalEnd);
        final int target = naturalEnd + adjustment;
        assertThat(target).isEqualTo(-2 * width);
        final ScrollAnimator landing = new ScrollAnimator(mActivity, false);
        landing.snapTo(target);
        assertThat(landing.getDuration()).isLessThan(flight.getDuration());

        final RecordingScrollListener scroll = new RecordingScrollListener();
        view.setOnScrollListener(scroll);
        final ChildTouchGestureListener gesture = view.getGestureListener();
        gesture.onDown(down());
        gesture.onFling(down(), moveBy(DRAG_DISTANCE), velocity, 0);
        gesture.onUp();
        final int half = landing.getDuration() / 2;
        ShadowSystemClock.advanceBy(Duration.ofMillis(half));
        landing.computeScrollOffset();
        layoutAtSize(view, width, height);
        assertThat(gesture.getState()).isEqualTo(AdapterAnimator.State.flinging);
        assertThat(view.getLayoutManager().getFrameDisplacement())
                .isEqualTo(landing.getCurrrentOffset());

        // The rounded page can already be flush while the deceleration is still running.
        // Keep driving those zero-displacement frames through the actual end of the curve.
        final int duration = landing.getDuration();
        final int tail = duration - duration / 8;
        int remaining = leftOfPosition(view, 3);
        int previous = half;
        boolean flushWhileSettling = false;
        for (int elapsed = tail; elapsed <= duration; elapsed++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(elapsed - previous));
            previous = elapsed;
            layoutAtSize(view, width, height);
            final int left = leftOfPosition(view, 3);
            assertThat(left).as("remaining at %d ms", elapsed).isBetween(0, remaining);
            final double timeLeft = (double) (duration - elapsed) / duration;
            assertThat(left).isEqualTo((int) Math.round(-target * timeLeft * timeLeft));
            assertThat(view.getLayoutManager().getFrameDisplacement()).isEqualTo(left - remaining);
            remaining = left;
            if (elapsed < duration) {
                assertThat(gesture.getState()).isEqualTo(AdapterAnimator.State.flinging);
                assertThat(scroll.mStates).containsExactly(ScrollState.settling);
                if (left == 0) flushWhileSettling = true;
            }
        }
        assertThat(flushWhileSettling).isTrue();
        assertThat(remaining).isZero();
        assertThat(gesture.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(scroll.mStates).containsExactly(ScrollState.settling, ScrollState.idle);
        assertThat(selections.mPositions).containsExactly(lastPage);

        ShadowSystemClock.advanceBy(Duration.ofMillis(ONE_FRAME));
        layoutAtSize(view, width, height);
        assertThat(gesture.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(leftOfPosition(view, 3)).isZero();
        assertThat(scroll.mStates).containsExactly(ScrollState.settling, ScrollState.idle);
        assertThat(scroll.mDisplacements).are(new IsNegative());
        int delivered = 0;
        for (final int delta : scroll.mDisplacements) delivered += delta;
        assertThat(delivered).isEqualTo(target);
        assertThat(selections.mPositions).containsExactly(lastPage);
    }

    @Test
    public void onScreenPatternFlingContinuesToFollowTheNaturalSpline() {
        final SettleGridPatternView view =
                gridPatternView(
                        R.layout.settle_grid_pattern_on_screen, MANY_GROUPS_ADAPTER_SIZE, true);
        final ScrollAnimator flight = new ScrollAnimator(mActivity, true);
        flight.flingBy(0, FLING_VELOCITY);
        final ScrollAnimator snap = new ScrollAnimator(mActivity, true);
        snap.snapTo(flight.getFinalOffset());
        assertThat(snap.getDuration()).isLessThan(flight.getDuration());

        final ChildTouchGestureListener gesture = view.getGestureListener();
        gesture.onDown(down());
        gesture.onFling(down(), moveBy(DRAG_DISTANCE), 0, FLING_VELOCITY);
        gesture.onUp();
        ShadowSystemClock.advanceBy(Duration.ofMillis(snap.getDuration()));
        flight.computeScrollOffset();
        layOutAtRest(view);
        assertThat(gesture.getState()).isEqualTo(AdapterAnimator.State.flinging);
        assertThat(view.getLayoutManager().getFrameDisplacement())
                .isEqualTo(flight.getCurrrentOffset());

        ShadowSystemClock.advanceBy(Duration.ofMillis(flight.getDuration() - snap.getDuration()));
        layOutAtRest(view);
        assertSettled(view);
    }

    @Test
    public void flingingAcrossAlternatingGroupExtentsSettlesOnTheMeasuredGroup() {
        final SettleGridPatternView view = nonUniformGridPatternView();

        fling(view, -1400f);

        assertSettled(view);
        assertThat(view.getLayoutManager().snapTo(view)).isZero();
        assertThat(topOfPosition(view, 5)).isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_afterADrag_settlesWithTheCellCentred() {
        final SettleGridPatternView view = centerGridPatternView(ADAPTER_SIZE);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(CENTRED_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_afterAFling_settlesWithTheCellCentred() {
        final SettleGridPatternView view = centerGridPatternView(ADAPTER_SIZE);

        fling(view, FLING_VELOCITY);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(CENTRED_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_afterTappingACell_settlesWithThatCellCentred() {
        final SettleGridPatternView view = centerGridPatternView(ADAPTER_SIZE);
        final View firstViewOfTheSecondCell = view.getChildAt(FIRST_VIEW_OF_SECOND_CELL);

        tap(view, firstViewOfTheSecondCell);

        assertSettled(view);
        assertThat(firstViewOfTheSecondCell.getTop()).isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_onceTheCellIsCentred_asksForNoFurtherMovement() {
        final SettleGridPatternView view = centerGridPatternView(ADAPTER_SIZE);

        drag(view);

        assertThat(view.getLayoutManager().snapTo(view)).isEqualTo(0);
    }

    @Test
    public void gridPatternEndSnap_onceTheCellIsAtTheEnd_asksForNoFurtherMovement() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_end, ADAPTER_SIZE, true);

        drag(view);

        assertThat(view.getLayoutManager().snapTo(view)).isEqualTo(0);
    }

    @Test
    public void gridPatternCenterSnap_withContentShorterThanTheViewport_centresTheOnlyCell() {
        final SettleGridPatternView view = centerGridPatternView(SHORT_ADAPTER_SIZE);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).containsExactly(CENTRED_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_withPadding_centresTheCellInsideThePadding() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_padded, ADAPTER_SIZE, true);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(PADDED_CENTRED_CELL_START);
        assertThat(view.getChildAt(0).getLeft()).isEqualTo(PADDED_CELL_BREADTH_START);
    }

    @Test
    public void gridPatternCenterSnap_withCircularScroll_settlesWithTheCellOnScreen() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_circular, ADAPTER_SIZE, true);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(ON_SCREEN_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_scrollingHorizontally_settlesWithTheCellCentred() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_horizontal, ADAPTER_SIZE, false);

        drag(view);

        assertSettled(view);
        assertThat(horizontalCellStarts(view)).contains(HORIZONTAL_CENTRED_CELL_START);
    }

    @Test
    public void gridPatternStartSnap_afterADrag_settlesWithTheCellAtTheStart() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_start, ADAPTER_SIZE, true);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(STARTED_CELL_START);
    }

    @Test
    public void gridPatternEndSnap_afterADrag_settlesWithTheCellAtTheEnd() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_end, ADAPTER_SIZE, true);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(ENDED_CELL_START);
    }

    @Test
    public void gridPatternStartSnap_withPadding_settlesWithTheCellAtThePaddingEdge() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_start_padded, ADAPTER_SIZE, true);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(PADDED_STARTED_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_scrollingHorizontallyWithPadding_centresInsideThePadding() {
        final SettleGridPatternView view =
                gridPatternView(
                        R.layout.settle_grid_pattern_horizontal_padded, ADAPTER_SIZE, false);

        drag(view);

        assertSettled(view);
        assertThat(horizontalCellStarts(view)).contains(HORIZONTAL_PADDED_CENTRED_CELL_START);
    }

    @Test
    public void gridPatternOnScreenSnap_afterADrag_settlesWhereTheDragLeftIt() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_on_screen, ADAPTER_SIZE, true);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(DRAGGED_CELL_START);
    }

    @Test
    public void centerSnap_cellTallerThanTheViewportByAnOddNumberOfPixels_settles() {
        final SettleListView view = tallCellListView();

        drag(view);

        assertSettled(view);
        assertThat(childTops(view)).contains(CENTRED_TALL_CELL_START);
    }

    @Test
    public void centerSnap_cellTallerThanTheViewportByAnEvenNumberOfPixels_settles() {
        final SettleListView view = evenTallCellListView();

        drag(view);

        assertSettled(view);
        assertThat(childTops(view)).contains(CENTRED_EVEN_TALL_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_afterTappingAViewThatIsNotItsCellsFirst_centresThatCell() {
        final SettleGridPatternView view = centerGridPatternView(ADAPTER_SIZE);
        // Move the second row of the second group into reach before tapping its trailing tile.
        final AbstractAdapterView<?, ?> viewport = view;
        viewport.scrollForInput(-PATTERN_ROW_SIZE);
        final View lastViewOfTheSecondCell = childOfPosition(view, LAST_VIEW_OF_SECOND_CELL);
        assertThat(lastViewOfTheSecondCell.getTop()).isLessThan(view.getHeight());
        final int startInsideItsCell = lastViewOfTheSecondCell.getTop() - cellStarts(view).get(1);

        tap(view, lastViewOfTheSecondCell);

        assertSettled(view);
        assertThat(lastViewOfTheSecondCell.getTop())
                .isEqualTo(CENTRED_CELL_START + startInsideItsCell);
    }

    @Test
    public void snapping_toAViewThatBelongsToNoDrawnCell_asksForNoMovement() {
        final SettleGridPatternView view = centerGridPatternView(ADAPTER_SIZE);
        final View viewOutsideTheAdapter = new FrameLayout(mActivity);
        final LayoutManager<?> layoutManager = view.getLayoutManager();
        final int size = layoutManager.getSizeInsidePadding(view);

        final int distance =
                layoutManager.getSnapToPixelDistanceForView(size, viewOutsideTheAdapter);

        assertThat(distance).isEqualTo(0);
    }

    @Test
    public void listCenterSnap_afterADrag_settlesWithTheCellCentred() {
        final SettleListView view = listView();

        drag(view);

        assertSettled(view);
        assertThat(childTops(view)).contains(CENTRED_LIST_CELL_START);
    }

    @Test
    public void listCenterSnap_afterAFling_settlesWithTheCellCentred() {
        final SettleListView view = listView();

        fling(view, FLING_VELOCITY);

        assertSettled(view);
        assertThat(childTops(view)).contains(CENTRED_LIST_CELL_START);
    }

    @Test
    public void listCenterSnap_draggedIntoTheEnd_holdsTheLastCellCentredUnderTheFinger() {
        final SettleListView view = listView();

        pressAndDragBy(view, DRAG_NEAR_THE_END);
        dragOnBy(view, DRAG_INTO_THE_END);
        assertThat(contentEnd(view)).isEqualTo(CENTRED_LAST_LIST_CELL_END);

        release(view);

        assertSettled(view);
        assertThat(contentEnd(view)).isEqualTo(CENTRED_LAST_LIST_CELL_END);
    }

    @Test
    public void gridCenterSnap_afterADrag_settlesWithTheTallestViewOfTheCellCentred() {
        final SettleGridView view = gridView();

        drag(view);

        assertSettled(view);
        assertThat(childTops(view)).contains(CENTRED_LIST_CELL_START);
    }

    @Test
    public void gridCenterSnap_afterAFling_settlesWithTheTallestViewOfTheCellCentred() {
        final SettleGridView view = gridView();

        fling(view, FLING_VELOCITY);

        assertSettled(view);
        assertThat(childTops(view)).contains(CENTRED_LIST_CELL_START);
    }

    @Test
    public void
            listStartSnap_scrollWithinContent_afterAFlingToTheEnd_restsWithTheContentEndAtTheViewEnd() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_start_within_content,
                        WITHIN_CONTENT_CELL_SIZE,
                        ADAPTER_SIZE);

        fling(view, FLING_TO_THE_END_VELOCITY);

        assertSettled(view);
        assertThat(childTops(view)).contains(FIRST_ROW_START, SECOND_ROW_START, THIRD_ROW_START);
        assertThat(contentEnd(view)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void
            listEndSnap_scrollWithinContent_afterAFlingToTheEnd_restsWithTheContentEndAtTheViewEnd() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_end_within_content,
                        WITHIN_CONTENT_CELL_SIZE,
                        ADAPTER_SIZE);

        fling(view, FLING_TO_THE_END_VELOCITY);

        assertSettled(view);
        assertThat(childTops(view)).contains(FIRST_ROW_START, SECOND_ROW_START, THIRD_ROW_START);
        assertThat(contentEnd(view)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void
            listCenterSnap_scrollWithinContent_afterAFlingToTheEnd_restsWithTheContentEndAtTheViewEnd() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_center_within_content,
                        WITHIN_CONTENT_CELL_SIZE,
                        ADAPTER_SIZE);

        fling(view, FLING_TO_THE_END_VELOCITY);

        assertSettled(view);
        assertThat(childTops(view)).contains(FIRST_ROW_START, SECOND_ROW_START, THIRD_ROW_START);
        assertThat(contentEnd(view)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void
            listStartSnap_scrollWithinContent_cellsThatDoNotTileTheView_afterAFlingToTheEnd_restsAtTheContentEnd() {
        final SettleListView view =
                listView(R.layout.settle_list_start_within_content, UNEVEN_CELL_SIZE, ADAPTER_SIZE);

        fling(view, FLING_TO_THE_END_VELOCITY);

        assertSettled(view);
        assertThat(childTops(view))
                .contains(CUT_UNEVEN_ROW_START, MIDDLE_UNEVEN_ROW_START, LAST_UNEVEN_ROW_START);
        assertThat(contentEnd(view)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void
            listEndSnap_scrollWithinContent_cellsThatDoNotTileTheView_afterAFlingToTheEnd_restsAtTheContentEnd() {
        final SettleListView view =
                listView(R.layout.settle_list_end_within_content, UNEVEN_CELL_SIZE, ADAPTER_SIZE);

        fling(view, FLING_TO_THE_END_VELOCITY);

        assertSettled(view);
        assertThat(childTops(view))
                .contains(CUT_UNEVEN_ROW_START, MIDDLE_UNEVEN_ROW_START, LAST_UNEVEN_ROW_START);
        assertThat(contentEnd(view)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void
            listCenterSnap_scrollWithinContent_cellsThatDoNotTileTheView_afterAFlingToTheEnd_restsAtTheContentEnd() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_center_within_content, UNEVEN_CELL_SIZE, ADAPTER_SIZE);

        fling(view, FLING_TO_THE_END_VELOCITY);

        assertSettled(view);
        assertThat(childTops(view))
                .contains(CUT_UNEVEN_ROW_START, MIDDLE_UNEVEN_ROW_START, LAST_UNEVEN_ROW_START);
        assertThat(contentEnd(view)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void
            listStartSnap_scrollWithinContent_scrollingHorizontallyWithCellsThatDoNotTileTheView_afterAFlingToTheEnd_restsAtTheContentEnd() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_start_within_content_horizontal,
                        UNEVEN_CELL_SIZE,
                        ADAPTER_SIZE);

        fling(view, FLING_TO_THE_END_VELOCITY);

        assertSettled(view);
        assertThat(horizontalContentEnd(view)).isEqualTo(VIEW_BREADTH);
    }

    @Test
    public void
            listEndSnap_scrollWithinContent_cellsThatDoNotTileTheView_aTouchAfterTheFirstLayoutMovesNothing() {
        final SettleListView view =
                listView(R.layout.settle_list_end_within_content, UNEVEN_CELL_SIZE, ADAPTER_SIZE);
        final List<Integer> topsAfterTheFirstLayout = childTops(view);

        touch(view);

        assertSettled(view);
        assertThat(childTops(view)).isEqualTo(topsAfterTheFirstLayout);
    }

    @Test
    public void listStartSnap_scrollWithinContent_draggingFurtherIntoTheClamp_neverMovesBack() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_start_within_content,
                        UNEVEN_CELL_SIZE,
                        SHORT_WITHIN_CONTENT_ADAPTER_SIZE);

        pressAndDragBy(view, DRAG_INTO_THE_CLAMP);
        assertThat(childTops(view))
                .contains(CUT_UNEVEN_ROW_START, MIDDLE_UNEVEN_ROW_START, LAST_UNEVEN_ROW_START);

        dragOnBy(view, DRAG_FURTHER_INTO_THE_CLAMP);
        assertThat(childTops(view))
                .contains(CUT_UNEVEN_ROW_START, MIDDLE_UNEVEN_ROW_START, LAST_UNEVEN_ROW_START);

        release(view);
        assertSettled(view);
        assertThat(contentEnd(view)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void
            listStartSnap_scrollWithinContent_afterTappingACellBeyondTheClamp_restsAtTheContentEnd() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_start_within_content,
                        WITHIN_CONTENT_CELL_SIZE,
                        SHORT_WITHIN_CONTENT_ADAPTER_SIZE);
        final int lastChildIndex = view.getChildCount() - 1;
        final View lastCell = view.getChildAt(lastChildIndex);
        assertThat(lastCell.getTop()).isEqualTo(VIEW_SIZE);

        tap(view, lastCell);

        assertSettled(view);
        assertThat(lastCell.getBottom()).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void
            listStartSnap_scrollWithinContent_withSelectOnSnap_tappingACellBeyondTheClamp_restsAtTheClampAndSelectsItOnce() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_start_within_content_select_on_snap,
                        UNEVEN_CELL_SIZE,
                        SHORT_WITHIN_CONTENT_ADAPTER_SIZE);
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        view.setOnItemSelectedListener(selections);
        final View cellBeyondTheClamp = childAtTop(view, THIRD_UNEVEN_ROW_START);

        tap(view, cellBeyondTheClamp);

        assertSettled(view);
        assertThat(contentEnd(view)).isEqualTo(VIEW_SIZE);
        assertThat(cellBeyondTheClamp.getTop()).isEqualTo(MIDDLE_UNEVEN_ROW_START);
        assertThat(selections.mSelectionCount).isEqualTo(1);
        assertThat(selections.mLastPosition).isEqualTo(THIRD_CELL);
    }

    @Test
    public void
            viewPagerStartSnap_scrollWithinContent_cellsThatDoNotTileTheView_pagesOntoTheLastPageAndStaysThere() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_view_pager_within_content,
                        UNEVEN_CELL_SIZE,
                        SHORT_WITHIN_CONTENT_ADAPTER_SIZE);

        page(view);
        assertSettled(view);
        assertThat(childTops(view))
                .contains(FIRST_ROW_START, SECOND_UNEVEN_ROW_START, THIRD_UNEVEN_ROW_START);

        page(view);
        assertSettled(view);
        assertThat(childTops(view))
                .contains(CUT_UNEVEN_ROW_START, MIDDLE_UNEVEN_ROW_START, LAST_UNEVEN_ROW_START);

        page(view);
        assertSettled(view);
        assertThat(childTops(view))
                .contains(CUT_UNEVEN_ROW_START, MIDDLE_UNEVEN_ROW_START, LAST_UNEVEN_ROW_START);
        assertThat(contentEnd(view)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void
            viewPagerStartSnap_scrollWithinContent_backFromTheContentEnd_returnsToTheCellItCameFrom() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_view_pager_within_content,
                        UNEVEN_CELL_SIZE,
                        SHORT_WITHIN_CONTENT_ADAPTER_SIZE);
        page(view);
        assertThat(topOfPosition(view, SECOND_CELL)).isEqualTo(FIRST_ROW_START);
        page(view);
        assertThat(topOfPosition(view, SECOND_CELL)).isEqualTo(CUT_UNEVEN_ROW_START);

        pageBack(view);

        assertSettled(view);
        assertThat(topOfPosition(view, SECOND_CELL)).isEqualTo(FIRST_ROW_START);
    }

    @Test
    public void
            listStartSnap_scrollWithinContent_setSelectionFromTheEndBound_putsTheCellAtTheStartAndATouchMovesNothing() {
        final SettleListView view =
                listView(R.layout.settle_list_start_within_content, UNEVEN_CELL_SIZE, ADAPTER_SIZE);
        select(view, LAST_CELL);
        assertThat(topOfPosition(view, LAST_CELL)).isEqualTo(LAST_UNEVEN_ROW_START);

        select(view, SEVENTH_CELL);
        assertThat(topOfPosition(view, SEVENTH_CELL)).isEqualTo(FIRST_ROW_START);

        touch(view);

        assertSettled(view);
        assertThat(topOfPosition(view, SEVENTH_CELL)).isEqualTo(FIRST_ROW_START);
    }

    @Test
    public void
            listStartSnap_withSelectOnSnap_draggedPastTheLastCell_staysHeldOnItAndSelectsItOnce() {
        final SettleListView view =
                listView(
                        R.layout.settle_list_start_select_on_snap,
                        WITHIN_CONTENT_CELL_SIZE,
                        ADAPTER_SIZE);
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        final RecordingScrollListener scrollStates = new RecordingScrollListener();
        view.setOnItemSelectedListener(selections);
        view.setOnScrollListener(scrollStates);

        pressAndDragBy(view, DRAG_STEP_PAST_THE_LAST_CELL);
        for (int step = 1; step < DRAG_STEPS_PAST_THE_LAST_CELL; step++) {
            dragOnBy(view, DRAG_STEP_PAST_THE_LAST_CELL);
        }
        assertThat(topOfPosition(view, LAST_CELL)).isEqualTo(FIRST_ROW_START);

        release(view);

        assertSettled(view);
        assertThat(topOfPosition(view, LAST_CELL)).isEqualTo(FIRST_ROW_START);
        assertThat(selections.mSelectionCount).isEqualTo(1);
        assertThat(selections.mLastPosition).isEqualTo(LAST_CELL);
        assertThat(scrollStates.mStates).doesNotContain(ScrollState.settling);
    }

    @Test
    public void
            gridStartSnap_scrollWithinContent_withSpacingAndAShortLastRow_afterAFlingToTheEnd_restsAtTheContentEnd() {
        final SettleGridView view =
                gridView(R.layout.settle_grid_start_within_content, fixedSizeCells());

        fling(view, FLING_TO_THE_END_VELOCITY);

        assertSettled(view);
        assertThat(contentEnd(view)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void
            gridPatternStartSnap_scrollWithinContent_afterAFlingToTheEnd_restsWithTheContentEndAtTheViewEnd() {
        final SettleGridPatternView view =
                gridPatternView(
                        R.layout.settle_grid_pattern_start_within_content, ADAPTER_SIZE, true);

        fling(view, FLING_TO_THE_END_VELOCITY);

        assertSettled(view);
        assertThat(contentEnd(view)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void aFling_settlesMonotonicallyFasterThanTheLegacySplineWithoutVelocityBoost() {
        final SettleListView view = listView();
        final RecordingScrollListener scrollListener = new RecordingScrollListener();
        view.setOnScrollListener(scrollListener);

        view.reset();
        final ChildTouchGestureListener gesture = view.getGestureListener();
        gesture.onDown(down());
        gesture.onFling(down(), moveBy(DRAG_DISTANCE), FLING_VELOCITY, FLING_VELOCITY);
        gesture.onUp();

        final VsyncFrameScheduler scheduler = ((AbstractAdapterView<?, ?>) view).mVsyncScheduler;
        long frameNanos = gesture.nowNanos();
        final long frame60HzNanos = 16_666_667L;
        float prevSpeed = Math.abs(gesture.currentSignedVelocityPxPerSec());
        assertThat(prevSpeed).isLessThanOrEqualTo(Math.abs(FLING_VELOCITY) + 1e-2f);
        double prevExactOffset = 0.0;
        double prevExactStepMagnitude = Double.POSITIVE_INFINITY;
        int cumulativeIntOffset = 0;
        int recordedIndex = 0;

        for (int frame = 0; frame < FRAME_BUDGET && scheduler.isScheduled(); frame++) {
            frameNanos += frame60HzNanos;
            scheduler.dispatchFrameForTest(frameNanos, frameNanos, frameNanos + frame60HzNanos);

            final float speed = Math.abs(gesture.currentSignedVelocityPxPerSec());
            assertThat(speed).isLessThanOrEqualTo(prevSpeed + 1e-2f);
            assertThat(speed).isLessThanOrEqualTo(Math.abs(FLING_VELOCITY) + 1e-2f);
            prevSpeed = speed;

            while (recordedIndex < scrollListener.mDisplacements.size()) {
                final int step = scrollListener.mDisplacements.get(recordedIndex++);
                assertThat(step).isNegative();
                cumulativeIntOffset += step;
            }
            final double exactOffset =
                    cumulativeIntOffset
                            + (double)
                                    ((AbstractAdapterView<?, ?>) view)
                                            .mFramePipeline.subpixelOffset();
            final double exactDelta = exactOffset - prevExactOffset;
            assertThat(exactDelta).isLessThanOrEqualTo(1e-4);
            final double exactMagnitude = Math.abs(exactDelta);
            if (exactMagnitude > 0.0) {
                assertThat(exactMagnitude).isLessThanOrEqualTo(prevExactStepMagnitude + 1e-2);
                prevExactStepMagnitude = exactMagnitude;
            }
            prevExactOffset = exactOffset;
        }

        assertSettled(view);
        assertThat(topOfPosition(view, THIRD_CELL)).isEqualTo(CENTRED_LIST_CELL_START);
        assertThat(((AbstractAdapterView<?, ?>) view).mFramePipeline.subpixelOffset()).isZero();
        assertThat(view.getFrameRequests()).isPositive().isLessThan(FLING_FRAME_REQUESTS);
        assertThat(scrollListener.mDisplacements).isNotEmpty();
        assertThat(cumulativeIntOffset).isEqualTo(-2 * (LIST_CELL_SIZE + PATTERN_CELL_SPACING));
    }

    @Test
    public void momentumChaining_worksForHorizontalLtrRtlAndReversedLayouts() {
        for (final int direction :
                new int[] {View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
            final float flingVelocity = direction == View.LAYOUT_DIRECTION_LTR ? -1200f : 1200f;
            final int baseline =
                    measureSingleHorizontalFlingTravel(direction, false, flingVelocity);
            final int chained =
                    measureChainedHorizontalFlingTravel(direction, false, flingVelocity);
            assertThat(baseline).isPositive();
            assertThat(chained).isGreaterThan(baseline);
        }

        final int reversedHorizontalBaseline =
                measureSingleHorizontalFlingTravel(View.LAYOUT_DIRECTION_LTR, true, 1200f);
        final int reversedHorizontalChained =
                measureChainedHorizontalFlingTravel(View.LAYOUT_DIRECTION_LTR, true, 1200f);
        assertThat(reversedHorizontalBaseline).isPositive();
        assertThat(reversedHorizontalChained).isGreaterThan(reversedHorizontalBaseline);

        final int reversedBaseline = measureSingleVerticalReversedFlingTravel(1200f);
        final int reversedChained = measureChainedVerticalReversedFlingTravel(1200f);
        assertThat(reversedBaseline).isPositive();
        assertThat(reversedChained).isGreaterThan(reversedBaseline);
    }

    @Test
    public void momentumChaining_ignoresSubThresholdVelocityAndClearsOnStopScrollAndDetach() {
        // Below 200 px/s catch threshold does not chain.
        final int baseline = measureSingleVerticalFlingTravel(-1200f);
        final SettleListView slowCatchView =
                listView(R.layout.settle_list_on_screen, WITHIN_CONTENT_CELL_SIZE, 60);
        final ChildTouchGestureListener slowGesture = slowCatchView.getGestureListener();
        slowGesture.onDown(down());
        slowGesture.onFling(down(), moveBy(DRAG_DISTANCE), 0f, -150f);
        slowGesture.onUp();
        stepOneFrame(slowCatchView);
        assertThat(slowGesture.getState()).isEqualTo(AdapterAnimator.State.flinging);
        assertThat(Math.abs(slowGesture.currentSignedVelocityPxPerSec()))
                .isPositive()
                .isLessThan(200f);

        final RecordingScrollListener slowListener = new RecordingScrollListener();
        slowCatchView.setOnScrollListener(slowListener);
        slowGesture.onDown(down());
        slowGesture.onFling(down(), moveBy(DRAG_DISTANCE), 0f, -1200f);
        slowGesture.onUp();
        idleMainLooper();
        assertThat(sumMagnitudes(slowListener.mDisplacements)).isEqualTo(baseline);

        // stopScroll() after catching clears stored momentum before the next fling.
        final SettleListView stoppedView =
                listView(R.layout.settle_list_on_screen, WITHIN_CONTENT_CELL_SIZE, 60);
        final ChildTouchGestureListener stoppedGesture = stoppedView.getGestureListener();
        stoppedGesture.onDown(down());
        stoppedGesture.onFling(down(), moveBy(DRAG_DISTANCE), 0f, -1800f);
        stoppedGesture.onUp();
        stepOneFrame(stoppedView);
        assertThat(stoppedGesture.getState()).isEqualTo(AdapterAnimator.State.flinging);
        assertThat(Math.abs(stoppedGesture.currentSignedVelocityPxPerSec()))
                .isGreaterThanOrEqualTo(200f);
        stoppedGesture.onDown(down());
        stoppedView.stopScroll();

        final RecordingScrollListener stoppedListener = new RecordingScrollListener();
        stoppedView.setOnScrollListener(stoppedListener);
        stoppedGesture.onFling(down(), moveBy(DRAG_DISTANCE), 0f, -1200f);
        stoppedGesture.onUp();
        idleMainLooper();
        assertThat(sumMagnitudes(stoppedListener.mDisplacements)).isEqualTo(baseline);

        // Detaching the view after catching clears stored momentum before a subsequent fling.
        final SettleListView detachedView =
                listView(R.layout.settle_list_on_screen, WITHIN_CONTENT_CELL_SIZE, 60);
        final ChildTouchGestureListener detachedGesture = detachedView.getGestureListener();
        detachedGesture.onDown(down());
        detachedGesture.onFling(down(), moveBy(DRAG_DISTANCE), 0f, -1800f);
        detachedGesture.onUp();
        stepOneFrame(detachedView);
        assertThat(detachedGesture.getState()).isEqualTo(AdapterAnimator.State.flinging);
        assertThat(Math.abs(detachedGesture.currentSignedVelocityPxPerSec()))
                .isGreaterThanOrEqualTo(200f);
        detachedGesture.onDown(down());
        mContent.removeView(detachedView);
        mContent.addView(detachedView, new FrameLayout.LayoutParams(VIEW_BREADTH, VIEW_SIZE));
        layOutAtRest(detachedView);

        final RecordingScrollListener detachedListener = new RecordingScrollListener();
        detachedView.setOnScrollListener(detachedListener);
        detachedGesture.onFling(down(), moveBy(DRAG_DISTANCE), 0f, -1200f);
        detachedGesture.onUp();
        idleMainLooper();
        assertThat(sumMagnitudes(detachedListener.mDisplacements)).isEqualTo(baseline);
    }

    private void stepOneFrame(final SettleListView view) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(ONE_FRAME));
        final long nowNanos = view.getGestureListener().nowNanos();
        ((AbstractAdapterView<?, ?>) view)
                .mVsyncScheduler.dispatchFrameForTest(
                        nowNanos, nowNanos, nowNanos + ONE_FRAME * 1_000_000L);
    }

    private int measureSingleVerticalFlingTravel(final float velocity) {
        final SettleListView view =
                listView(R.layout.settle_list_on_screen, WITHIN_CONTENT_CELL_SIZE, 60);
        final RecordingScrollListener listener = new RecordingScrollListener();
        view.setOnScrollListener(listener);
        final ChildTouchGestureListener gesture = view.getGestureListener();
        gesture.onDown(down());
        gesture.onFling(down(), moveBy(DRAG_DISTANCE), 0f, velocity);
        gesture.onUp();
        idleMainLooper();
        return sumMagnitudes(listener.mDisplacements);
    }

    private int measureSingleVerticalReversedFlingTravel(final float velocity) {
        final SettleListView view =
                listView(R.layout.settle_list_on_screen, WITHIN_CONTENT_CELL_SIZE, 60);
        view.setReverseLayout(true);
        view.setSelection(0);
        layOutAtRest(view);
        final RecordingScrollListener listener = new RecordingScrollListener();
        view.setOnScrollListener(listener);
        final ChildTouchGestureListener gesture = view.getGestureListener();
        gesture.onDown(down());
        gesture.onFling(down(), moveBy(DRAG_DISTANCE), 0f, velocity);
        gesture.onUp();
        idleMainLooper();
        return sumMagnitudes(listener.mDisplacements);
    }

    private int measureChainedVerticalReversedFlingTravel(final float velocity) {
        final SettleListView view =
                listView(R.layout.settle_list_on_screen, WITHIN_CONTENT_CELL_SIZE, 60);
        view.setReverseLayout(true);
        view.setSelection(0);
        layOutAtRest(view);
        final ChildTouchGestureListener gesture = view.getGestureListener();
        gesture.onDown(down());
        gesture.onFling(down(), moveBy(DRAG_DISTANCE), 0f, velocity);
        gesture.onUp();
        stepOneFrame(view);
        assertThat(gesture.getState()).isEqualTo(AdapterAnimator.State.flinging);
        assertThat(Math.abs(gesture.currentSignedVelocityPxPerSec())).isGreaterThanOrEqualTo(200f);

        final RecordingScrollListener listener = new RecordingScrollListener();
        view.setOnScrollListener(listener);
        gesture.onDown(down());
        gesture.onFling(down(), moveBy(DRAG_DISTANCE), 0f, velocity);
        gesture.onUp();
        idleMainLooper();
        return sumMagnitudes(listener.mDisplacements);
    }

    private SettleListView horizontalListView(
            final int layoutDirection, final boolean reversed, final int adapterSize) {
        if (layoutDirection == View.LAYOUT_DIRECTION_RTL) {
            mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        }
        final SettleListView view =
                (SettleListView)
                        View.inflate(
                                mActivity,
                                R.layout.settle_list_start_within_content_horizontal,
                                null);
        view.setLayoutDirection(layoutDirection);
        view.setUseLogicalDirection(true);
        if (reversed) view.setReverseLayout(true);
        view.setAdapter(new FixedSizeAdapter(mActivity, adapterSize, WITHIN_CONTENT_CELL_SIZE));
        attachAndLayout(view);
        final int expectedAxisSign =
                (layoutDirection == View.LAYOUT_DIRECTION_RTL) ^ reversed ? -1 : 1;
        assertThat(view.getLayoutDirection()).isEqualTo(layoutDirection);
        assertThat(view.getLayoutManager().axisDelta(1)).isEqualTo(expectedAxisSign);
        return view;
    }

    private int measureSingleHorizontalFlingTravel(
            final int layoutDirection, final boolean reversed, final float velocityX) {
        final SettleListView view = horizontalListView(layoutDirection, reversed, 60);
        final RecordingScrollListener listener = new RecordingScrollListener();
        view.setOnScrollListener(listener);
        final ChildTouchGestureListener gesture = view.getGestureListener();
        gesture.onDown(down());
        gesture.onFling(down(), moveBy(DRAG_DISTANCE), velocityX, 0f);
        gesture.onUp();
        idleMainLooper();
        return sumMagnitudes(listener.mDisplacements);
    }

    private int measureChainedHorizontalFlingTravel(
            final int layoutDirection, final boolean reversed, final float velocityX) {
        final SettleListView view = horizontalListView(layoutDirection, reversed, 60);
        final ChildTouchGestureListener gesture = view.getGestureListener();
        gesture.onDown(down());
        gesture.onFling(down(), moveBy(DRAG_DISTANCE), velocityX, 0f);
        gesture.onUp();
        stepOneFrame(view);
        assertThat(gesture.getState()).isEqualTo(AdapterAnimator.State.flinging);
        assertThat(Math.abs(gesture.currentSignedVelocityPxPerSec())).isGreaterThanOrEqualTo(200f);

        final RecordingScrollListener listener = new RecordingScrollListener();
        view.setOnScrollListener(listener);
        gesture.onDown(down());
        gesture.onFling(down(), moveBy(DRAG_DISTANCE), velocityX, 0f);
        gesture.onUp();
        idleMainLooper();
        return sumMagnitudes(listener.mDisplacements);
    }

    private static int sumMagnitudes(final List<Integer> displacements) {
        int sum = 0;
        for (final int step : displacements) sum += Math.abs(step);
        return sum;
    }

    @Test
    public void aDragReleaseSnap_runsTheSameFramesAndDisplacementsAsBefore() {
        final SettleListView view = listView();
        final RecordingScrollListener scrollListener = new RecordingScrollListener();
        view.setOnScrollListener(scrollListener);

        drag(view);

        assertSettled(view);
        assertThat(view.getFrameRequests()).isEqualTo(DRAG_RELEASE_SNAP_FRAME_REQUESTS);
        assertThat(scrollListener.mDisplacements).isEqualTo(DRAG_RELEASE_SNAP_DISPLACEMENTS);
    }

    @Test
    public void aTapToSnap_runsTheSameFramesAndDisplacementsAsBefore() {
        final SettleListView view = listView();
        final RecordingScrollListener scrollListener = new RecordingScrollListener();
        view.setOnScrollListener(scrollListener);
        final View secondCell = view.getChildAt(SECOND_CELL);

        tap(view, secondCell);

        assertSettled(view);
        assertThat(view.getFrameRequests()).isEqualTo(TAP_TO_SNAP_FRAME_REQUESTS);
        assertThat(scrollListener.mDisplacements).isEqualTo(TAP_TO_SNAP_DISPLACEMENTS);
    }

    @Test
    public void customReadingLinePlacesAProgrammaticTargetInsideCurrentPadding() {
        final SettleListView view = listView(R.layout.settle_list_start, 80, 80);
        view.setPadding(0, 12, 0, 28);
        layOutAtRest(view);
        installReadingLine(view);
        smoothScroll(view, 64);
        assertSettled(view);
        assertThat(topOfPosition(view, 64)).isEqualTo(43);
        select(view, 12);
        assertThat(topOfPosition(view, 12)).isEqualTo(43);
    }

    @Test
    public void customReadingLineControlsTapDragAndFlingWithTheDeclaredMinimumReveal() {
        final SettleListView view = listView(R.layout.settle_list_on_screen, 80, 80);
        installReadingLine(view);
        smoothScroll(view, 40);
        assertThat(topOfPosition(view, 40)).isEqualTo(41);
        tap(view, childOfPosition(view, 41));
        assertThat(topOfPosition(view, 41)).isEqualTo(41);
        pressAndDragBy(view, 56f);
        release(view);
        assertThat(topOfPosition(view, 42)).isEqualTo(41);
        fling(view, FLING_VELOCITY);
        assertSettled(view);
        boolean reachedLine = false;
        for (int index = 0; index < view.getChildCount(); index++)
            if (view.getChildAt(index).getTop() == 41) reachedLine = true;
        assertThat(reachedLine).isTrue();
    }

    @Test
    public void customReadingLineUpdatesTheSelectedCellAfterResizeAndClear() {
        final SettleListView view = listView(R.layout.settle_list_start, 81, 100);
        select(view, 31);
        installReadingLine(view);
        layOutAtRest(view);
        assertThat(topOfPosition(view, 31)).isEqualTo(40);
        view.setPadding(0, 12, 0, 28);
        layoutAtSize(view, 400, 341);
        assertThat(topOfPosition(view, 31)).isEqualTo(52);
        view.setSnapAlignment(null);
        layoutAtSize(view, 400, 341);
        assertThat(topOfPosition(view, 31)).isEqualTo(12);
        assertThat(view.getSelectedItemPosition()).isEqualTo(31);
    }

    @Test
    public void customReadingLineUsesOnePhysicalPixelAtEitherExtreme() {
        final SettleListView view = listView(R.layout.settle_list_start, 81, 100);
        view.setSnapAlignment(new SnapAlignment(1, 0, Integer.MAX_VALUE));
        select(view, 40);
        assertThat(topOfPosition(view, 40)).isEqualTo(299);
        view.setSnapAlignment(new SnapAlignment(0, 1, Integer.MIN_VALUE));
        select(view, 61);
        assertThat(topOfPosition(view, 61)).isEqualTo(-80);
    }

    @Test
    public void customReadingLineUnderfillAlignsTheWholeStripAndSharedEndsSelectOnce() {
        final SettleListView shortList = listView(R.layout.settle_list_start_within_content, 80, 2);
        installReadingLine(shortList);
        layOutAtRest(shortList);
        final int shortExtent = bottomOfPosition(shortList, 1) - topOfPosition(shortList, 0);
        assertThat(topOfPosition(shortList, 0)).isEqualTo(Math.max(0, 81 - shortExtent / 2));
        shortList.setSnapAlignment(new SnapAlignment(1, 0, Integer.MAX_VALUE));
        layOutAtRest(shortList);
        assertThat(bottomOfPosition(shortList, 1)).isEqualTo(300);
        shortList.setSnapAlignment(new SnapAlignment(0, 1, Integer.MIN_VALUE));
        layOutAtRest(shortList);
        assertThat(topOfPosition(shortList, 0)).isZero();
        final SettleListView view =
                listView(R.layout.settle_list_start_within_content_select_on_snap, 80, 30);
        installReadingLine(view);
        select(view, 29);
        assertThat(bottomOfPosition(view, 29)).isEqualTo(300);
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        view.setOnItemSelectedListener(selections);
        tap(view, childOfPosition(view, 28));
        assertThat(selections.mPositions).containsExactly(28);
        assertThat(selections.mLastPosition).isEqualTo(28);
        assertThat(bottomOfPosition(view, 29)).isEqualTo(300);
    }

    @Test
    public void customReadingLineUsesTallestBandAndWholeMultilineGroup() {
        final SettleGridView grid =
                gridView(R.layout.settle_grid_center, new UnevenAdapter(mActivity, 80));
        grid.setSnapAlignment(new SnapAlignment(.25, .5, 6));
        smoothScroll(grid, 12);
        final int tallest =
                Math.max(
                        childOfPosition(grid, 12).getHeight(),
                        childOfPosition(grid, 13).getHeight());
        assertThat(topOfPosition(grid, 12)).isEqualTo((int) (75 - tallest * .5) + 6);
        final SettleGridPatternView pattern = nonUniformGridPatternView();
        pattern.setSnapAlignment(new SnapAlignment(.25, .5, 6));
        pattern.setSelection(17);
        layOutAtRest(pattern);
        final int expected = (int) (75 - PATTERN_GROUP_SIZE * .5) + 6;
        assertThat(topOfPosition(pattern, 15)).isEqualTo(expected);
        assertThat(topOfPosition(pattern, 17)).isGreaterThan(expected);
        assertThat(pattern.getSelectedItemPosition()).isEqualTo(17);
    }

    @Test
    public void customReadingLineMatchesLegacyStartCenterAndEndForOversizedOddCells() {
        final int[] resources = {
            R.layout.settle_list_start, R.layout.settle_list_center, R.layout.settle_list_end
        };
        final double[] points = {0, .5, 1};
        for (int i = 0; i < points.length; i++) {
            final SettleListView view = listView(resources[i], 305, 80);
            smoothScroll(view, 31);
            final int legacy = topOfPosition(view, 31);
            view.setSnapAlignment(new SnapAlignment(points[i], points[i]));
            smoothScroll(view, 42);
            assertThat(topOfPosition(view, 42)).isEqualTo(legacy);
        }
    }

    @Test
    public void centerEquivalentChoosesTheSameOddCellOnTheHalfwayPixel() {
        final SettleListView legacy = listView(R.layout.settle_list_center, 81, 80);
        final SettleListView custom = listView(R.layout.settle_list_center, 81, 80);
        custom.setSnapAlignment(new SnapAlignment(.5, .5));
        smoothScroll(legacy, 31);
        smoothScroll(custom, 31);
        pressAndDragBy(legacy, 45);
        release(legacy);
        pressAndDragBy(custom, 45);
        release(custom);
        assertThat(topOfPosition(custom, 31)).isEqualTo(topOfPosition(legacy, 31));
    }

    @Test
    public void customReadingLineLeavesCircularMinimumRevealInPlace() {
        final SettleListView view = listView(R.layout.settle_list_circular, 80, 30);
        smoothScroll(view, 12);
        final List<Integer> previous = childTops(view);
        installReadingLine(view);
        layOutAtRest(view);
        assertThat(childTops(view)).isEqualTo(previous);
    }

    @Test
    public void customReadingLineReevaluatesTheSelectedPatternExtentOnABreadthOnlyResize() {
        final SettleGridPatternView view = centerGridPatternView(80);
        view.setSnapAlignment(new SnapAlignment(.25, .5, 6));
        view.setSelection(13);
        layOutAtRest(view);
        final int before = topOfPosition(view, 12);
        layoutAtSize(view, 300, VIEW_SIZE);
        final int start = topOfPosition(view, 12);
        final int extent = bottomOfPosition(view, 14) - start;
        assertThat(start).isEqualTo((int) (VIEW_SIZE * .25 - extent * .5) + 6);
        assertThat(start).isNotEqualTo(before);
        assertThat(view.getSelectedItemPosition()).isEqualTo(13);
    }

    @Test
    public void selectOnSnapKeepsTheSelectedItemAndItsCallbacksQuietDuringResize() {
        final SettleListView view = listView(R.layout.settle_list_start_select_on_snap, 40, 80);
        view.setPadding(0, 12, 0, 28);
        installReadingLine(view);
        final RecordingItemSelectedListener listener = new RecordingItemSelectedListener();
        view.setOnItemSelectedListener(listener);
        select(view, 6);
        assertThat(topOfPosition(view, 6)).isEqualTo(63);
        listener.mPositions.clear();
        view.setPadding(0, 26, 0, 10);
        layoutAtSize(view, 400, 360);
        assertThat(listener.mPositions).isEmpty();
        assertThat(view.getSelectedItemPosition()).isEqualTo(6);
        assertThat(topOfPosition(view, 6)).isEqualTo(93);
    }

    @Test
    public void customReadingLineUsesPhysicalLeftInBothLayoutDirections() {
        for (final int direction :
                new int[] {View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
            final SettleGridPatternView view =
                    gridPatternView(R.layout.settle_grid_pattern_horizontal_padded, 80, false);
            view.setLayoutDirection(direction);
            view.setSnapAlignment(new SnapAlignment(.25, .5, 6));
            view.setSelection(46);
            layOutAtRest(view);
            final int start = leftOfPosition(view, 45);
            final int end = childOfPosition(view, 47).getRight();
            final int padded = view.getWidth() - view.getPaddingLeft() - view.getPaddingRight();
            assertThat(start)
                    .isEqualTo(
                            view.getPaddingLeft() + (int) (padded * .25 - (end - start) * .5) + 6);
        }
    }

    @Test
    public void invalidReadingLineFractionsAreRejectedAtConstruction() {
        for (final double value :
                new double[] {
                    -.01, 1.01, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY
                }) {
            rejectsReadingLine(value, .5);
            rejectsReadingLine(.5, value);
        }
    }

    private static void rejectsReadingLine(final double viewport, final double cell) {
        try {
            new SnapAlignment(viewport, cell);
            throw new AssertionError("Invalid snap fraction accepted");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessageContaining("fractions");
        }
    }

    private static void installReadingLine(final SettleListView view) {
        view.setSnapAlignment(new SnapAlignment(.25, .5, 6));
    }

    @Test
    public void centeredLoopKeepsTheRealFirstAndLastRowsAtThePaddedReadingLine() {
        final SettleListView view = listView(R.layout.settle_list_centered_loop, 80, 9);
        select(view, 8);
        assertThat(topOfPosition(view, 8)).isEqualTo(102);
        pressAndDragBy(view, 50f);
        release(view);
        assertSettled(view);
        assertThat(topOfPosition(view, 0)).isEqualTo(102);
        assertThat(view.getSelectedItemPosition()).isZero();
        pressAndDragBy(view, -50f);
        release(view);
        assertSettled(view);
        assertThat(topOfPosition(view, 8)).isEqualTo(102);
        assertThat(view.getSelectedItemPosition()).isEqualTo(8);
        final Set<Object> attached = new HashSet<>();
        for (int index = 0; index < view.getChildCount(); index++)
            assertThat(attached.add(view.getChildAt(index).getTag())).isTrue();
    }

    @Test
    public void centeredLoopRepositionsTheSelectedCardWhenPaddingAndSizeChange() {
        final SettleListView view = listView(R.layout.settle_list_centered_loop, 80, 9);
        select(view, 6);
        assertThat(view.getSelectedItemPosition()).isEqualTo(6);
        assertThat(topOfPosition(view, 6)).isEqualTo(102);
        view.setPadding(0, 26, 0, 10);
        layoutAtSize(view, VIEW_BREADTH, 360);
        assertThat(topOfPosition(view, 6)).isEqualTo(148);
        assertThat(view.getSelectedItemPosition()).isEqualTo(6);
    }

    @Test
    public void centeredLoopWithZeroOrOneItemHasNoSyntheticRows() {
        final SettleListView view = listView(R.layout.settle_list_centered_loop, 80, 0);
        assertThat(view.getChildCount()).isZero();
        view.setAdapter(new FixedSizeAdapter(mActivity, 1, 80));
        layOutAtRest(view);
        assertThat(view.getChildCount()).isOne();
        assertThat(topOfPosition(view, 0)).isEqualTo(102);
        pressAndDragBy(view, 25f);
        release(view);
        assertSettled(view);
        assertThat(view.getChildCount()).isOne();
        assertThat(topOfPosition(view, 0)).isEqualTo(102);
    }

    @Test
    public void centeredLoopMeasuresEachIncomingCardAtAnUnequalSeam() {
        final SettleListView view =
                (SettleListView) View.inflate(mActivity, R.layout.settle_list_centered_loop, null);
        view.setAdapter(new UnevenAdapter(mActivity, 10));
        attachAndLayout(view);
        select(view, 9);
        assertThat(topOfPosition(view, 9)).isEqualTo(112);
        pressAndDragBy(view, 55f);
        release(view);
        assertSettled(view);
        assertThat(view.getSelectedItemPosition()).isZero();
        assertThat(topOfPosition(view, 0)).isEqualTo(91);
        pressAndDragBy(view, -55f);
        release(view);
        assertSettled(view);
        assertThat(view.getSelectedItemPosition()).isEqualTo(9);
        assertThat(topOfPosition(view, 9)).isEqualTo(112);
    }

    @Test
    public void centeredLoopWithSpacingLargerThanACardCanSeekBothWaysAcrossTheSeam() {
        final SettleListView view = listView(R.layout.settle_list_centered_loop_large_gap, 80, 9);
        select(view, 8);
        smoothScroll(view, 0);
        assertSettled(view);
        assertThat(topOfPosition(view, 0)).isEqualTo(102);
        smoothScroll(view, 8);
        assertSettled(view);
        assertThat(topOfPosition(view, 8)).isEqualTo(102);
        assertThat(view.getSelectedItemPosition()).isEqualTo(8);
    }

    @Test
    public void shortAndExactlyFittingLoopsCanCenterEitherRealItemWithoutCopies() {
        for (final int extent : new int[] {80, 130}) {
            final SettleListView view = listView(R.layout.settle_list_centered_loop, extent, 2);
            for (final int position : new int[] {1, 0}) {
                select(view, position);
                assertThat(topOfPosition(view, position)).isEqualTo(12 + (260 - extent) / 2);
                assertThat(view.getChildCount()).isEqualTo(2);
                assertThat(view.getChildAt(0).getTag()).isNotEqualTo(view.getChildAt(1).getTag());
            }
        }
    }

    @Test
    public void replacingTheAdapterDuringACenteredLoopSeekDropsTheOutgoingTarget() {
        final SettleListView view = listView(R.layout.settle_list_centered_loop, 80, 81);
        view.smoothScrollToPosition(39);
        view.setAdapter(new FixedSizeAdapter(mActivity, 1, 120));
        layOutAtRest(view);
        idleMainLooper();
        assertSettled(view);
        assertThat(view.getChildCount()).isOne();
        assertThat(topOfPosition(view, 0)).isEqualTo(82);
        assertThat(view.getSelectedItemPosition()).isNotEqualTo(39);
    }

    @Test
    public void emptyingTheAdapterDuringACenteredSeekStopsItBeforeNewRowsArrive() {
        final SettleListView view = listView(R.layout.settle_list_centered_loop, 80, 81);
        final FixedSizeAdapter rows = (FixedSizeAdapter) view.getAdapter();
        view.smoothScrollToPosition(37);
        rows.setCount(0);
        layOutAtRest(view);
        idleMainLooper();
        assertThat(view.getChildCount()).isZero();
        rows.setCount(5);
        layOutAtRest(view);
        select(view, 3);
        assertSettled(view);
        assertThat(topOfPosition(view, 3)).isEqualTo(102);
        assertThat(view.getSelectedItemId()).isEqualTo(3);
    }

    @Test
    public void explicitReadingLineWorksAcrossBothSeamsAndClearingItReturnsToCenter() {
        final SettleListView view = listView(R.layout.settle_list_centered_loop, 80, 9);
        view.setSnapAlignment(new SnapAlignment(.25, .5, 6));
        layOutAtRest(view);
        select(view, 8);
        assertThat(topOfPosition(view, 8)).isEqualTo(43);
        smoothScroll(view, 0);
        assertSettled(view);
        assertThat(topOfPosition(view, 0)).isEqualTo(43);
        smoothScroll(view, 8);
        assertSettled(view);
        assertThat(topOfPosition(view, 8)).isEqualTo(43);
        view.setSnapAlignment(null);
        layOutAtRest(view);
        assertThat(topOfPosition(view, 8)).isEqualTo(102);
    }

    @Test
    public void centeredLoopKeepsMinimumRevealForExistingCenterConfigurations() {
        final SettleListView view = listView(R.layout.settle_list_legacy_loop_center, 80, 9);
        select(view, 8);
        assertThat(topOfPosition(view, 8)).isNotEqualTo(102);
    }

    @Test
    public void stableSeekUsesItsOwnLineAndTheNextOrdinarySeekUsesTheConfiguredCenter() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 60);
        final SeekRows rows = new SeekRows(mActivity, 60);
        rows.mWatchedId = 1021;
        view.setAdapter(rows);
        layOutAtRest(view);
        assertThat(view.smoothScrollToItemId(1021, new SnapAlignment(.25, 0, 4))).isTrue();
        idleMainLooper();
        assertSettled(view);
        assertThat(topOfPosition(view, 21)).isEqualTo(79);
        assertThat(rows.mLookups).isOne();
        assertThat(view.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        smoothScroll(view, 7);
        assertThat(topOfPosition(view, 7)).isEqualTo(110);
    }

    @Test
    public void anAcceptedStableSeekKeepsItsReadingLineWhenTheTailAppends() {
        final SettleListView view = listView(R.layout.settle_list_stable_free, 80, 3);
        final SeekRows rows = new SeekRows(mActivity, 3);
        view.setAdapter(rows);
        layOutAtRest(view);
        view.setFollowTailThreshold(0);
        assertThat(view.smoothScrollToItemId(1001, new SnapAlignment(0, 0, 30))).isTrue();
        rows.setCount(50);
        layOutAtRest(view);
        idleMainLooper();
        assertThat(topOfPosition(view, 1)).isEqualTo(30);
        assertThat(view.getScrollItemState().getScrollState()).isEqualTo(ScrollState.idle);
    }

    @Test
    public void stableSeekFollowsTheItemAfterRefreshAndStopsWhenTheIdentityIsRemoved() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 100);
        final SeekRows rows = new SeekRows(mActivity, 100);
        rows.mWatchedId = 1089;
        view.setAdapter(rows);
        layOutAtRest(view);
        final SnapAlignment start = new SnapAlignment(0, 0, 0);
        assertThat(view.smoothScrollToItemId(1089, start)).isTrue();
        rows.mBase = 1020;
        rows.notifyDataSetChanged();
        layOutAtRest(view);
        idleMainLooper();
        assertThat(topOfPosition(view, 69)).isZero();
        assertThat(rows.mLookups).isEqualTo(2);
        assertThat(view.smoothScrollToItemId(1021, start)).isTrue();
        rows.mBase = 1040;
        rows.notifyDataSetChanged();
        layOutAtRest(view);
        idleMainLooper();
        assertSettled(view);
        assertThat(view.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void latestAcceptedStableSeekWinsAndUnknownIdsLeaveItRunning() {
        final SettleListView view = listView(R.layout.settle_list_centered_loop, 80, 30);
        final SeekRows rows = new SeekRows(mActivity, 30);
        view.setAdapter(rows);
        layOutAtRest(view);
        assertThat(view.smoothScrollToItemId(1017, new SnapAlignment(0, 0, 0))).isTrue();
        assertThat(view.smoothScrollToItemId(1029, new SnapAlignment(1, 1, 0))).isTrue();
        assertThat(view.smoothScrollToItemId(987654321L, null)).isFalse();
        idleMainLooper();
        assertThat(topOfPosition(view, 29)).isEqualTo(192);
        assertThat(view.getSelectedItemId()).isEqualTo(1029);
        assertThat(view.getSelectedItemPosition()).isEqualTo(29);
    }

    @Test
    public void adapterReplacementCancelsAStableSeekEvenWhenTheNewAdapterContainsThatId() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 60);
        view.setAdapter(new SeekRows(mActivity, 60));
        layOutAtRest(view);
        assertThat(view.smoothScrollToItemId(1029, new SnapAlignment(1, 1, 0))).isTrue();
        view.setAdapter(new SeekRows(mActivity, 60));
        layOutAtRest(view);
        idleMainLooper();
        assertSettled(view);
        assertThat(view.getLayoutManager().getViewForPosition(29)).isNull();
    }

    @Test
    public void stableSeekAcceptsTheFirstFallbackMatchAndRejectsUnknownOrUnstableIds() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 45);
        final SnapAlignment line = new SnapAlignment(.25, 0, 0);
        assertThat(view.smoothScrollToItemId(3, line)).isFalse();
        view.setAdapter(new DuplicateRows(mActivity));
        layOutAtRest(view);
        assertThat(view.smoothScrollToItemId(77, line)).isTrue();
        idleMainLooper();
        assertThat(topOfPosition(view, 3)).isEqualTo(75);
        assertThat(view.smoothScrollToItemId(-1, line)).isFalse();
        assertThat(topOfPosition(view, 3)).isEqualTo(75);
    }

    @Test
    public void aStableSeekInAFreeScrollingListKeepsExternalFocusAndDoesNotSelect() {
        final SettleListView view = listView(R.layout.settle_list_stable_free, 80, 37);
        view.setAdapter(new SeekRows(mActivity, 37));
        layOutAtRest(view);
        final android.widget.Button editor = new android.widget.Button(mActivity);
        editor.setFocusableInTouchMode(true);
        mContent.addView(editor);
        assertThat(editor.requestFocusFromTouch()).isTrue();
        assertThat(view.smoothScrollToItemId(1025, new SnapAlignment(1, 1, 0))).isTrue();
        idleMainLooper();
        assertThat(topOfPosition(view, 25)).isEqualTo(220);
        assertThat(view.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(editor.hasFocus()).isTrue();
    }

    @Test
    public void stableSeekAlignsTheWholeGridBandAndTheWholePatternGroup() {
        final SnapAlignment line = new SnapAlignment(.25, 0, 0);
        final SettleGridView grid =
                gridView(R.layout.settle_grid_center, new SeekRows(mActivity, 54));
        assertThat(grid.smoothScrollToItemId(1017, line)).isTrue();
        idleMainLooper();
        assertThat(topOfPosition(grid, 17)).isEqualTo(75);
        final SettleGridPatternView pattern = centerGridPatternView(54);
        pattern.setAdapter(new SeekRows(mActivity, 54));
        layOutAtRest(pattern);
        assertThat(pattern.smoothScrollToItemId(1022, line)).isTrue();
        idleMainLooper();
        assertThat(topOfPosition(pattern, 21)).isEqualTo(75);
        assertThat(topOfPosition(pattern, 22)).isGreaterThan(75);
    }

    @Test
    public void aStableLookupThatAcceptsANewerSeekCannotReplaceItWithItsOlderResult() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 50);
        final SeekRows rows = new SeekRows(mActivity, 50);
        view.setAdapter(rows);
        layOutAtRest(view);
        final List<String> receipts = new ArrayList<>();
        rows.mDuringLookup = new NestedItemSeek(view, 1013, true, new Receipt(receipts, "nested"));
        assertThat(
                        view.smoothScrollToItemId(
                                1033, new SnapAlignment(0, 0), new Receipt(receipts, "outer")))
                .isFalse();
        idleMainLooper();
        assertThat(topOfPosition(view, 13)).isEqualTo(75);
        assertThat(receipts).containsExactly("nested COMPLETED");
    }

    @Test
    public void aRejectedNestedIdLookupLeavesTheValidOuterSeekInControl() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 50);
        final SeekRows rows = new SeekRows(mActivity, 50);
        view.setAdapter(rows);
        layOutAtRest(view);
        final List<String> receipts = new ArrayList<>();
        rows.mDuringLookup = new NestedItemSeek(view, -987, false, new Receipt(receipts, "nested"));

        assertThat(
                        view.smoothScrollToItemId(
                                1033, new SnapAlignment(0, 0), new Receipt(receipts, "outer")))
                .isTrue();
        idleMainLooper();
        assertThat(topOfPosition(view, 33)).isZero();
        assertThat(receipts).containsExactly("outer COMPLETED");
    }

    @Test
    public void stableSeekDoesNotScanAMillionIdsWhenTheAdapterSuppliesItsIndex() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 7);
        final SeekRows rows = new SeekRows(mActivity, 1_000_000);
        view.setAdapter(rows);
        layOutAtRest(view);
        final long id = 999_999;
        rows.mWatchedId = id;
        final int reads = rows.mIdReads;
        assertThat(view.smoothScrollToItemId(id, new SnapAlignment(0, 0))).isTrue();
        assertThat(rows.mLookups).isOne();
        assertThat(rows.mIdReads - reads).isLessThan(8);
        assertThat(view.smoothScrollToItemId(-987, null)).isFalse();
        assertThat(rows.mIdReads - reads).isLessThan(8);
        view.scrollToPosition(0);
        layOutAtRest(view);
    }

    @Test
    public void stableSeekPublishesItsTargetAndAnImmediateRevealCancelsIt() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 50);
        final SeekRows rows = new SeekRows(mActivity, 50);
        view.setAdapter(rows);
        layOutAtRest(view);
        final TargetUpdates updates = new TargetUpdates();
        view.setOnScrollListener(updates);
        view.scrollToPosition(7);
        assertThat(view.smoothScrollToItemId(1043, new SnapAlignment(0, 0))).isTrue();
        assertThat(updates.mLast.getTargetPosition()).isEqualTo(43);
        assertThat(updates.mLast.getScrollState()).isEqualTo(ScrollState.settling);
        rows.mBase = 1010;
        rows.notifyDataSetChanged();
        layOutAtRest(view);
        assertThat(view.getScrollItemState().getTargetPosition()).isEqualTo(33);
        view.scrollToPosition(15);
        layOutAtRest(view);
        idleMainLooper();
        assertThat(topOfPosition(view, 15)).isZero();
        assertThat(view.getScrollItemState().getScrollState()).isEqualTo(ScrollState.idle);
        assertThat(view.getLayoutManager().getViewForPosition(33)).isNull();
    }

    private static final class TargetUpdates implements OnScrollListener {
        private ScrollItemState mLast;

        @Override
        public void onScrollItemsChanged(
                final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
            mLast = state;
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {}

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }

    private static final class NestedItemSeek implements Runnable {
        private final SettleListView mHost;
        private final long mId;
        private final boolean mExpectedAcceptance;
        private final ScrollCompletion mCompletion;

        NestedItemSeek(
                final SettleListView host,
                final long id,
                final boolean expectedAcceptance,
                final ScrollCompletion completion) {
            mHost = host;
            mId = id;
            mExpectedAcceptance = expectedAcceptance;
            mCompletion = completion;
        }

        @Override
        public void run() {
            final boolean accepted =
                    mHost.smoothScrollToItemId(mId, new SnapAlignment(.25, 0), mCompletion);
            assertThat(accepted).isEqualTo(mExpectedAcceptance);
        }
    }

    private static final class DuplicateRows extends FixedSizeAdapter {
        DuplicateRows(final Context context) {
            super(context, 45, 80);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            return position == 3 || position == 8 ? 77 : 4000L + position;
        }
    }

    private static final class SeekRows extends FixedSizeAdapter implements StableIdLookup {
        private int mBase = 1000;
        private int mLookups;
        private int mIdReads;
        private long mWatchedId;
        private Runnable mDuringLookup;

        SeekRows(final Context context, final int count) {
            super(context, count, 80);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            mIdReads++;
            return (long) mBase + position;
        }

        @Override
        public int positionForStableId(final long id) {
            final Runnable callback = mDuringLookup;
            mDuringLookup = null;
            if (callback != null) callback.run();
            if (id == mWatchedId) mLookups++;
            final long position = id - mBase;
            return position >= 0 && position < getCount() ? (int) position : -1;
        }
    }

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

    private void assertSettled(final SettleView view) {
        assertThat(view.getFrameRequests()).isLessThanOrEqualTo(FRAME_BUDGET);
        assertThat(view.getGestureListener().getState()).isEqualTo(AdapterAnimator.State.notMoving);
    }

    private List<Integer> cellStarts(final SettleGridPatternView view) {
        final List<Integer> starts = new ArrayList<Integer>();
        final LayoutManager<?> layout = view.getLayoutManager();
        for (int index = 0; index < layout.getDrawnCellCount(); index++) {
            starts.add(layout.getDrawnCellStart(index));
        }
        return starts;
    }

    private List<Integer> horizontalCellStarts(final SettleGridPatternView view) {
        final List<Integer> starts = new ArrayList<Integer>();
        for (int index = 0; index < view.getChildCount(); index++) {
            final View child = view.getChildAt(index);
            final int childBreadth = child.getBottom() - child.getTop();
            final boolean isTheCellsFirstView = childBreadth == VIEW_SIZE;
            if (isTheCellsFirstView) starts.add(child.getLeft());
        }
        return starts;
    }

    private int contentEnd(final ViewGroup view) {
        return Collections.max(childBottoms(view));
    }

    private int horizontalContentEnd(final ViewGroup view) {
        final List<Integer> rights = new ArrayList<Integer>();
        for (int index = 0; index < view.getChildCount(); index++) {
            rights.add(view.getChildAt(index).getRight());
        }
        return Collections.max(rights);
    }

    private int topOfPosition(final ViewGroup view, final int position) {
        final View child = childOfPosition(view, position);
        return child.getTop();
    }

    private int bottomOfPosition(final ViewGroup view, final int position) {
        final View child = childOfPosition(view, position);
        return child.getBottom();
    }

    private int leftOfPosition(final ViewGroup view, final int position) {
        final View child = childOfPosition(view, position);
        return child.getLeft();
    }

    private View childOfPosition(final ViewGroup view, final int position) {
        for (int index = 0; index < view.getChildCount(); index++) {
            final View child = view.getChildAt(index);
            final boolean isThePosition = child.getTag().equals(position);
            if (isThePosition) return child;
        }
        throw new IllegalStateException("position " + position + " is not laid out");
    }

    private View childAtTop(final ViewGroup view, final int top) {
        for (int index = 0; index < view.getChildCount(); index++) {
            final View child = view.getChildAt(index);
            final boolean isAtTheTop = child.getTop() == top;
            if (isAtTheTop) return child;
        }
        throw new IllegalStateException("no child starts at " + top);
    }

    private List<Integer> childBottoms(final ViewGroup view) {
        final List<Integer> bottoms = new ArrayList<Integer>();
        for (int index = 0; index < view.getChildCount(); index++) {
            bottoms.add(view.getChildAt(index).getBottom());
        }
        return bottoms;
    }

    private List<Integer> childTops(final ViewGroup view) {
        final List<Integer> tops = new ArrayList<Integer>();
        for (int index = 0; index < view.getChildCount(); index++) {
            tops.add(view.getChildAt(index).getTop());
        }
        return tops;
    }

    private SettleGridPatternView centerGridPatternView(final int adapterSize) {
        return gridPatternView(R.layout.settle_grid_pattern_center, adapterSize, true);
    }

    private SettleGridPatternView gridPatternView(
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
    private SettleGridPatternView nonUniformGridPatternView() {
        return nonUniformGridPatternView(
                R.layout.settle_grid_pattern_center, NON_UNIFORM_ADAPTER_SIZE);
    }

    private SettleGridPatternView nonUniformGridPatternView(
            final int layoutId, final int adapterSize) {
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

    private SettleListView listView() {
        return listView(R.layout.settle_list_center, LIST_CELL_SIZE, ADAPTER_SIZE);
    }

    private SettleListView tallCellListView() {
        return listView(R.layout.settle_list_tall_cells, ODD_TALL_CELL_SIZE, ADAPTER_SIZE);
    }

    private SettleListView evenTallCellListView() {
        return listView(R.layout.settle_list_tall_cells, EVEN_TALL_CELL_SIZE, ADAPTER_SIZE);
    }

    private SettleListView listView(final int layoutId, final int cellSize, final int adapterSize) {
        final SettleListView view = (SettleListView) View.inflate(mActivity, layoutId, null);
        view.setAdapter(new FixedSizeAdapter(mActivity, adapterSize, cellSize));
        attachAndLayout(view);
        return view;
    }

    private SettleGridView gridView() {
        return gridView(R.layout.settle_grid_center, new UnevenAdapter(mActivity, ADAPTER_SIZE));
    }

    private SettleGridView gridView(final int layoutId, final BaseAdapter adapter) {
        final SettleGridView view = (SettleGridView) View.inflate(mActivity, layoutId, null);
        view.setAdapter(adapter);
        attachAndLayout(view);
        return view;
    }

    private BaseAdapter fixedSizeCells() {
        return new FixedSizeAdapter(mActivity, ADAPTER_SIZE, WITHIN_CONTENT_CELL_SIZE);
    }

    private void attachAndLayout(final View view) {
        mContent.addView(view, new FrameLayout.LayoutParams(VIEW_BREADTH, VIEW_SIZE));
        layOutAtRest(view);
    }

    private void layOutAtRest(final View view) {
        layoutAtSize(view, VIEW_BREADTH, VIEW_SIZE);
    }

    private void layoutAtSize(final View view, final int width, final int height) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, width, height);
    }

    private void drag(final SettleView view) {
        view.reset();
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onDown(down());
        gestureListener.onScroll(down(), moveBy(DRAG_DISTANCE), DRAG_DISTANCE, DRAG_DISTANCE);
        idleMainLooper();
        gestureListener.onUp();
        idleMainLooper();
    }

    private void fling(final SettleView view, final float velocity) {
        view.reset();
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onDown(down());
        gestureListener.onFling(down(), moveBy(DRAG_DISTANCE), velocity, velocity);
        gestureListener.onUp();
        idleMainLooper();
    }

    // A pager measures its page on a layout taken at rest, which the framework gives a resting view
    // and this harness does not, so each page gesture starts from one.
    private void page(final SettleListView view) {
        layOutAtRest(view);
        fling(view, FLING_VELOCITY);
    }

    private void pageBack(final SettleListView view) {
        layOutAtRest(view);
        fling(view, -FLING_VELOCITY);
    }

    private void select(final SettleListView view, final int position) {
        view.setSelection(position);
        layOutAtRest(view);
    }

    private void touch(final SettleView view) {
        view.reset();
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onDown(down());
        idleMainLooper();
    }

    private void pressAndDragBy(final SettleView view, final float distance) {
        view.reset();
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onDown(down());
        dragOnBy(view, distance);
    }

    private void dragOnBy(final SettleView view, final float distance) {
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onScroll(down(), moveBy(distance), distance, distance);
        idleMainLooper();
    }

    private void release(final SettleView view) {
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onUp();
        idleMainLooper();
    }

    private void tap(final SettleView view, final View child) {
        view.reset();
        final ChildTouchGestureListener gestureListener = view.getGestureListener();
        gestureListener.onDown(down());
        gestureListener.onSingleTapUp(down(), child);
        gestureListener.onUp();
        idleMainLooper();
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

    private void smoothScroll(final SettleView view, final int position) {
        view.reset();
        view.smoothScrollToPosition(position);
        idleMainLooper();
    }

    private void runOneFrame() {
        shadowOf(Looper.getMainLooper()).runOneTask();
    }

    private void idleMainLooper() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static MotionEvent down() {
        return MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 200f, 150f, 0);
    }

    private static MotionEvent moveBy(final float distance) {
        return MotionEvent.obtain(
                0, 10, MotionEvent.ACTION_MOVE, 200f - distance, 150f - distance, 0);
    }

    private static final class RecordingItemSelectedListener
            implements AdapterView.OnItemSelectedListener {
        private final List<Integer> mPositions = new ArrayList<Integer>();
        private int mSelectionCount;
        private int mLastPosition = AdapterView.INVALID_POSITION;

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

    private static final class IsNegative extends Condition<Integer> {
        @Override
        public boolean matches(final Integer displacement) {
            return displacement < 0;
        }
    }

    private static final class RecordingScrollListener implements OnScrollListener {
        private final List<ScrollState> mStates = new ArrayList<ScrollState>();
        private final List<Integer> mDisplacements = new ArrayList<Integer>();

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

    private interface SettleView {
        void reset();

        void smoothScrollToPosition(int position);

        void setOnScrollListener(OnScrollListener onScrollListener);

        int getFrameRequests();

        ChildTouchGestureListener getGestureListener();

        LayoutManager<?> getLayoutManager();
    }

    public static final class SettleGridPatternView extends GridPatternView<BaseAdapter>
            implements SettleView {
        private int mFrameRequests;
        private ChildTouchGestureListener mGestureListener;
        private LayoutManager<GridPatternGroup> mLayoutManager;

        public SettleGridPatternView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        @Override
        public void reset() {
            mFrameRequests = 0;
        }

        @Override
        public int getFrameRequests() {
            return mFrameRequests;
        }

        @Override
        public ChildTouchGestureListener getGestureListener() {
            return mGestureListener;
        }

        @Override
        public LayoutManager<?> getLayoutManager() {
            return mLayoutManager;
        }

        @Override
        protected AdapterViewInitializer<GridPatternGroup> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<GridPatternGroup> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            final AdapterViewInitializer<GridPatternGroup> initializer =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = initializer.getChildTouchListener();
            mLayoutManager = initializer.getLayoutManager();
            return initializer;
        }

        @Override
        public void requestAnimationFrame() {
            mFrameRequests++;
            if (mFrameRequests > FRAME_BUDGET) return;
            super.requestAnimationFrame();
        }
    }

    public static final class SettleListView extends ListView<BaseAdapter> implements SettleView {
        private int mFrameRequests;
        private ChildTouchGestureListener mGestureListener;
        private LayoutManager<View> mLayoutManager;

        public SettleListView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        @Override
        public void reset() {
            mFrameRequests = 0;
        }

        @Override
        public int getFrameRequests() {
            return mFrameRequests;
        }

        @Override
        public ChildTouchGestureListener getGestureListener() {
            return mGestureListener;
        }

        @Override
        public LayoutManager<?> getLayoutManager() {
            return mLayoutManager;
        }

        @Override
        protected AdapterViewInitializer<View> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<View> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            final AdapterViewInitializer<View> initializer =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = initializer.getChildTouchListener();
            mLayoutManager = initializer.getLayoutManager();
            return initializer;
        }

        @Override
        public void requestAnimationFrame() {
            mFrameRequests++;
            if (mFrameRequests > FRAME_BUDGET) return;
            super.requestAnimationFrame();
        }
    }

    public static final class SettleGridView extends GridView<BaseAdapter> implements SettleView {
        private int mFrameRequests;
        private ChildTouchGestureListener mGestureListener;
        private LayoutManager<Group> mLayoutManager;

        public SettleGridView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        @Override
        public void reset() {
            mFrameRequests = 0;
        }

        @Override
        public int getFrameRequests() {
            return mFrameRequests;
        }

        @Override
        public ChildTouchGestureListener getGestureListener() {
            return mGestureListener;
        }

        @Override
        public LayoutManager<?> getLayoutManager() {
            return mLayoutManager;
        }

        @Override
        protected AdapterViewInitializer<Group> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<Group> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            final AdapterViewInitializer<Group> initializer =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = initializer.getChildTouchListener();
            mLayoutManager = initializer.getLayoutManager();
            return initializer;
        }

        @Override
        public void requestAnimationFrame() {
            mFrameRequests++;
            if (mFrameRequests > FRAME_BUDGET) return;
            super.requestAnimationFrame();
        }
    }

    private static final class StretchAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;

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

        private View viewToFill(final View convertView) {
            if (convertView != null) return convertView;
            final FrameLayout view = new FrameLayout(mContext);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
            return view;
        }
    }

    private static class FixedSizeAdapter extends BaseAdapter {
        private final Context mContext;
        private int mCount;
        private final int mCellSize;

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

        private View viewToFill(final View convertView) {
            if (convertView != null) return convertView;
            final FrameLayout view = new FrameLayout(mContext);
            view.setLayoutParams(new ViewGroup.LayoutParams(mCellSize, mCellSize));
            return view;
        }
    }

    private static final class UnevenAdapter extends BaseAdapter {
        private static final int SHORT_SIZE = 60;
        private static final int TALL_SIZE = 101;
        private final Context mContext;
        private final int mCount;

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

        private View viewToFill(final int position, final View convertView) {
            if (convertView != null) return convertView;
            final boolean isTall = position % 2 == 0;
            final int size = isTall ? TALL_SIZE : SHORT_SIZE;
            final FrameLayout view = new FrameLayout(mContext);
            view.setLayoutParams(new ViewGroup.LayoutParams(size, size));
            return view;
        }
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
