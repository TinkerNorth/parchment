// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.pm.ApplicationInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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
public class SnapSettleWithinContentAndChainingTest extends SnapSettleTestSupport {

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

    private int horizontalContentEnd(final ViewGroup view) {
        final List<Integer> rights = new ArrayList<Integer>();
        for (int index = 0; index < view.getChildCount(); index++) {
            rights.add(view.getChildAt(index).getRight());
        }
        return Collections.max(rights);
    }

    private BaseAdapter fixedSizeCells() {
        return new FixedSizeAdapter(mActivity, ADAPTER_SIZE, WITHIN_CONTENT_CELL_SIZE);
    }

    private void pageBack(final SettleListView view) {
        layOutAtRest(view);
        fling(view, -FLING_VELOCITY);
    }
}
