// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.A_PAGE_THAT_MISSES_BY_A_PIXEL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.A_REST_PART_WAY_THROUGH_A_CELL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.A_WHOLE_VIEWPORT;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.BEYOND_THE_INT_RANGE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.CELL_SIZE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.CELL_SPACING;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.FIRST_CELL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.FOURTH_CELL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.LARGE_CELL_SIZE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.LAST_OF_TEN_CELLS;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.NEGATIVE_PAGE_ROOM;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.NO_CELL_SPACING;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.NO_DISTANCE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.NO_PAGE_ROOM;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.ONE_CELL_PER_GESTURE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.ONE_PAST_TEN_CELLS;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.ONE_PIXEL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.ROOM_FOR_TWO_SPACED_CELLS;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.SECOND_CELL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.SMALL_VIEWPORT;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.SPACED_CELL_STEP;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.THE_DRAWABLE_LIMIT;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.THE_VIEWPORT_INSIDE_THE_PADDING;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.THIRD_CELL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.THREE_CELLS_PER_GESTURE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.TWO_CELLS_PER_GESTURE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.UNEQUAL_CELLS_THAT_FILL_THE_VIEWPORT;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.VIEWPORT_PADDING;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.circularFourCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.equalCellHarness;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.equalCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.largeCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.paddedManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.singleCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.spacedCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.unequalCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.verticalEqualCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.viewportBack;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.viewportForward;
import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.PagingHarness;
import mobi.parchment.widget.adapterview.pageinterval.ViewportPageInterval;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Exercises {@link ViewportPageInterval} forward/back walks, join predicates, and page fitting. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class ViewportPageIntervalTest {

    // ----------------------------------------------------------------- the viewport walks

    @Test
    public void forwardByViewport_withAPageThatFitsExactly_takesTheCellThatFits() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(viewportForward(manager, A_WHOLE_VIEWPORT, FIRST_CELL, NO_DISTANCE))
                .isEqualTo(FOURTH_CELL);
    }

    @Test
    public void forwardByViewport_withAPageThatMissesByOnePixel_leavesThatCellBehind() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(viewportForward(manager, A_PAGE_THAT_MISSES_BY_A_PIXEL, FIRST_CELL, NO_DISTANCE))
                .isEqualTo(THIRD_CELL);
    }

    @Test
    public void forwardByViewport_withASingleCellAdapter_findsNoFurtherCell() {
        final LayoutManager<View> manager = singleCellManager();

        assertThat(viewportForward(manager, A_WHOLE_VIEWPORT, FIRST_CELL, NO_DISTANCE))
                .isEqualTo(SECOND_CELL);
        assertThat(manager.getCellStartAtIndex(SECOND_CELL)).isEqualTo(NO_DISTANCE);
    }

    @Test
    public void forwardByViewport_withACellLargerThanTheViewport_advancesExactlyOneCell() {
        final LayoutManager<View> manager = largeCellManager();

        assertThat(viewportForward(manager, SMALL_VIEWPORT, FIRST_CELL, NO_DISTANCE))
                .isEqualTo(SECOND_CELL);
    }

    @Test
    public void forwardByViewport_withCellSpacing_countsTheSpacingThatComesWithEachCell() {
        final LayoutManager<View> manager = spacedCellManager();

        assertThat(viewportForward(manager, A_WHOLE_VIEWPORT, FIRST_CELL, NO_DISTANCE))
                .isEqualTo(THIRD_CELL);
    }

    @Test
    public void forwardByViewport_withAPageThatOnlyFitsBecauseTheSpacingIsNotPartOfIt_takesIt() {
        final LayoutManager<View> manager = spacedCellManager();

        assertThat(manager.getCellStartAtIndex(THIRD_CELL))
                .isEqualTo(ROOM_FOR_TWO_SPACED_CELLS + CELL_SPACING);
        assertThat(viewportForward(manager, ROOM_FOR_TWO_SPACED_CELLS, FIRST_CELL, NO_DISTANCE))
                .isEqualTo(THIRD_CELL);
    }

    @Test
    public void forwardByViewport_withCellsOfUnequalSize_fitsEachCellsOwnSize() {
        final LayoutManager<View> manager = unequalCellManager();

        assertThat(manager.getCellStartAtIndex(FOURTH_CELL))
                .isEqualTo(UNEQUAL_CELLS_THAT_FILL_THE_VIEWPORT);
        assertThat(viewportForward(manager, A_WHOLE_VIEWPORT, FIRST_CELL, NO_DISTANCE))
                .isEqualTo(FOURTH_CELL);
    }

    @Test
    public void forwardByViewport_withViewportPadding_fitsTheCellsInsideThePaddingOnly() {
        final LayoutManager<View> manager = paddedManager();

        assertThat(manager.getCellStartAtIndex(FIRST_CELL)).isEqualTo(VIEWPORT_PADDING);
        assertThat(
                        viewportForward(
                                manager,
                                THE_VIEWPORT_INSIDE_THE_PADDING,
                                FIRST_CELL,
                                VIEWPORT_PADDING))
                .isEqualTo(THIRD_CELL);
    }

    @Test
    public void forwardByViewport_fromAnAnchorPartWayThroughACell_measuresFromItsCurrentStart() {
        final PagingHarness harness = equalCellHarness();
        harness.dragBy(A_REST_PART_WAY_THROUGH_A_CELL);
        final LayoutManager<View> manager = harness.manager();

        assertThat(manager.getCellStartAtIndex(FIRST_CELL))
                .isEqualTo(A_REST_PART_WAY_THROUGH_A_CELL);
        assertThat(
                        viewportForward(
                                manager,
                                A_WHOLE_VIEWPORT,
                                FIRST_CELL,
                                A_REST_PART_WAY_THROUGH_A_CELL))
                .isEqualTo(FOURTH_CELL);
    }

    @Test
    public void forwardByViewport_withNoPageRoom_advancesExactlyOneCell() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(viewportForward(manager, NO_PAGE_ROOM, FIRST_CELL, NO_DISTANCE))
                .isEqualTo(SECOND_CELL);
    }

    @Test
    public void forwardByViewport_withNegativePageRoom_advancesExactlyOneCell() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(viewportForward(manager, NEGATIVE_PAGE_ROOM, FIRST_CELL, NO_DISTANCE))
                .isEqualTo(SECOND_CELL);
    }

    @Test
    public void forwardByViewport_atTheLastCellWithoutCircularScroll_findsNoFurtherCell() {
        final LayoutManager<View> manager = equalCellManager();
        final int lastCellStart = LAST_OF_TEN_CELLS * CELL_SIZE;

        final long index =
                viewportForward(manager, A_WHOLE_VIEWPORT, LAST_OF_TEN_CELLS, lastCellStart);

        assertThat(index).isEqualTo(ONE_PAST_TEN_CELLS);
        assertThat(manager.getCellStartAtIndex(index)).isEqualTo(lastCellStart);
    }

    @Test
    public void forwardByViewport_walkingIntoTheAdapterEnd_stopsWhenTheCapFreezesTheCellStarts() {
        final LayoutManager<View> manager = equalCellManager();
        final int anchorIndex = LAST_OF_TEN_CELLS - TWO_CELLS_PER_GESTURE;
        final int anchorStart = anchorIndex * CELL_SIZE;

        final long index = viewportForward(manager, A_WHOLE_VIEWPORT, anchorIndex, anchorStart);

        assertThat(index).isEqualTo(LAST_OF_TEN_CELLS);
        assertThat(manager.getCellStartAtIndex(index)).isEqualTo(LAST_OF_TEN_CELLS * CELL_SIZE);
    }

    @Test
    public void forwardByViewport_withCircularScroll_walksPastTheAdapterEnd() {
        final LayoutManager<View> manager = circularFourCellManager();
        final int anchorStart = FOURTH_CELL * CELL_SIZE;

        assertThat(viewportForward(manager, A_WHOLE_VIEWPORT, FOURTH_CELL, anchorStart))
                .isEqualTo(FOURTH_CELL + THREE_CELLS_PER_GESTURE);
    }

    @Test
    public void forwardByViewport_inAVerticalList_walksTheSameCells() {
        final LayoutManager<View> manager = verticalEqualCellManager();

        assertThat(viewportForward(manager, A_WHOLE_VIEWPORT, FIRST_CELL, NO_DISTANCE))
                .isEqualTo(FOURTH_CELL);
    }

    @Test
    public void backByViewport_withAPageThatFitsExactly_takesTheCellThatFits() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(viewportBack(manager, A_WHOLE_VIEWPORT, FOURTH_CELL, FOURTH_CELL * CELL_SIZE))
                .isEqualTo(FIRST_CELL);
    }

    @Test
    public void backByViewport_withAPageThatMissesByOnePixel_leavesThatCellBehind() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(
                        viewportBack(
                                manager,
                                A_PAGE_THAT_MISSES_BY_A_PIXEL,
                                FOURTH_CELL,
                                FOURTH_CELL * CELL_SIZE))
                .isEqualTo(SECOND_CELL);
    }

    @Test
    public void backByViewport_withASingleCellAdapter_findsNoFurtherCell() {
        final LayoutManager<View> manager = singleCellManager();

        assertThat(viewportBack(manager, A_WHOLE_VIEWPORT, FIRST_CELL, NO_DISTANCE))
                .isEqualTo(-ONE_CELL_PER_GESTURE);
        assertThat(manager.getCellStartAtIndex(-ONE_CELL_PER_GESTURE)).isEqualTo(NO_DISTANCE);
    }

    @Test
    public void backByViewport_withACellLargerThanTheViewport_advancesExactlyOneCell() {
        final LayoutManager<View> manager = largeCellManager();

        assertThat(viewportBack(manager, SMALL_VIEWPORT, SECOND_CELL, LARGE_CELL_SIZE))
                .isEqualTo(FIRST_CELL);
    }

    @Test
    public void backByViewport_withCellSpacing_countsTheSpacingThatComesWithEachCell() {
        final LayoutManager<View> manager = spacedCellManager();
        final int anchorStart = FOURTH_CELL * SPACED_CELL_STEP;

        assertThat(manager.getCellStartAtIndex(FOURTH_CELL)).isEqualTo(anchorStart);
        assertThat(viewportBack(manager, A_WHOLE_VIEWPORT, FOURTH_CELL, anchorStart))
                .isEqualTo(SECOND_CELL);
    }

    @Test
    public void backByViewport_withAPageThatOnlyFitsBecauseTheSpacingIsNotPartOfIt_takesIt() {
        final LayoutManager<View> manager = spacedCellManager();
        final int anchorStart = FOURTH_CELL * SPACED_CELL_STEP;

        assertThat(viewportBack(manager, ROOM_FOR_TWO_SPACED_CELLS, FOURTH_CELL, anchorStart))
                .isEqualTo(SECOND_CELL);
    }

    @Test
    public void backByViewport_withCellsOfUnequalSize_fitsEachCellsOwnSize() {
        final LayoutManager<View> manager = unequalCellManager();

        assertThat(
                        viewportBack(
                                manager,
                                A_WHOLE_VIEWPORT,
                                FOURTH_CELL,
                                UNEQUAL_CELLS_THAT_FILL_THE_VIEWPORT))
                .isEqualTo(FIRST_CELL);
    }

    @Test
    public void backByViewport_withViewportPadding_fitsTheCellsInsideThePaddingOnly() {
        final LayoutManager<View> manager = paddedManager();
        final int anchorStart = VIEWPORT_PADDING + FOURTH_CELL * CELL_SIZE;

        assertThat(viewportBack(manager, THE_VIEWPORT_INSIDE_THE_PADDING, FOURTH_CELL, anchorStart))
                .isEqualTo(SECOND_CELL);
    }

    @Test
    public void backByViewport_fromAnAnchorPartWayThroughACell_measuresToItsCurrentStart() {
        final PagingHarness harness = equalCellHarness();
        harness.dragBy(A_REST_PART_WAY_THROUGH_A_CELL);
        final LayoutManager<View> manager = harness.manager();
        final int anchorStart = FOURTH_CELL * CELL_SIZE + A_REST_PART_WAY_THROUGH_A_CELL;

        assertThat(manager.getCellStartAtIndex(FOURTH_CELL)).isEqualTo(anchorStart);
        assertThat(viewportBack(manager, A_WHOLE_VIEWPORT, FOURTH_CELL, anchorStart))
                .isEqualTo(FIRST_CELL);
    }

    @Test
    public void backByViewport_withNoPageRoom_advancesExactlyOneCell() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(viewportBack(manager, NO_PAGE_ROOM, FOURTH_CELL, FOURTH_CELL * CELL_SIZE))
                .isEqualTo(THIRD_CELL);
    }

    @Test
    public void backByViewport_withNegativePageRoom_advancesExactlyOneCell() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(viewportBack(manager, NEGATIVE_PAGE_ROOM, FOURTH_CELL, FOURTH_CELL * CELL_SIZE))
                .isEqualTo(THIRD_CELL);
    }

    @Test
    public void backByViewport_atTheFirstCellWithoutCircularScroll_findsNoFurtherCell() {
        final LayoutManager<View> manager = equalCellManager();

        final long index = viewportBack(manager, A_WHOLE_VIEWPORT, FIRST_CELL, NO_DISTANCE);

        assertThat(index).isEqualTo(-ONE_CELL_PER_GESTURE);
        assertThat(manager.getCellStartAtIndex(index)).isEqualTo(NO_DISTANCE);
    }

    @Test
    public void backByViewport_withCircularScroll_walksPastTheAdapterStart() {
        final LayoutManager<View> manager = circularFourCellManager();

        assertThat(viewportBack(manager, A_WHOLE_VIEWPORT, FIRST_CELL, NO_DISTANCE))
                .isEqualTo(-THREE_CELLS_PER_GESTURE);
    }

    @Test
    public void backByViewport_inAVerticalList_walksTheSameCells() {
        final LayoutManager<View> manager = verticalEqualCellManager();

        assertThat(viewportBack(manager, A_WHOLE_VIEWPORT, FOURTH_CELL, FOURTH_CELL * CELL_SIZE))
                .isEqualTo(FIRST_CELL);
    }

    // --------------------------------------------------------------- the join predicates

    @Test
    public void nextCellJoinsThePage_whenTheNextStartEqualsTheCurrentOne_hasNoFurtherCell() {
        assertThat(
                        ViewportPageInterval.nextCellJoinsThePage(
                                A_WHOLE_VIEWPORT,
                                NO_CELL_SPACING,
                                NO_DISTANCE,
                                CELL_SIZE,
                                CELL_SIZE))
                .isFalse();
    }

    @Test
    public void nextCellJoinsThePage_whenTheNextStartIsOnTheWrongSide_hasNoFurtherCell() {
        assertThat(
                        ViewportPageInterval.nextCellJoinsThePage(
                                A_WHOLE_VIEWPORT,
                                NO_CELL_SPACING,
                                NO_DISTANCE,
                                CELL_SIZE,
                                NO_DISTANCE))
                .isFalse();
    }

    @Test
    public void nextCellJoinsThePage_withAFurtherCellThatFits_joinsThePage() {
        assertThat(
                        ViewportPageInterval.nextCellJoinsThePage(
                                A_WHOLE_VIEWPORT,
                                NO_CELL_SPACING,
                                NO_DISTANCE,
                                CELL_SIZE,
                                CELL_SIZE + CELL_SIZE))
                .isTrue();
    }

    @Test
    public void nextCellJoinsThePage_withAFurtherCellThatFitsExactly_joinsThePage() {
        assertThat(
                        ViewportPageInterval.nextCellJoinsThePage(
                                A_WHOLE_VIEWPORT,
                                NO_CELL_SPACING,
                                NO_DISTANCE,
                                CELL_SIZE,
                                A_WHOLE_VIEWPORT))
                .isTrue();
    }

    @Test
    public void nextCellJoinsThePage_withAFurtherCellThatDoesNotFit_doesNotJoinThePage() {
        assertThat(
                        ViewportPageInterval.nextCellJoinsThePage(
                                A_WHOLE_VIEWPORT,
                                NO_CELL_SPACING,
                                NO_DISTANCE,
                                CELL_SIZE,
                                A_WHOLE_VIEWPORT + ONE_PIXEL))
                .isFalse();
    }

    @Test
    public void
            previousCellJoinsThePage_whenThePreviousStartEqualsTheCurrentOne_hasNoFurtherCell() {
        assertThat(
                        ViewportPageInterval.previousCellJoinsThePage(
                                A_WHOLE_VIEWPORT,
                                NO_CELL_SPACING,
                                A_WHOLE_VIEWPORT,
                                CELL_SIZE,
                                CELL_SIZE))
                .isFalse();
    }

    @Test
    public void previousCellJoinsThePage_whenThePreviousStartIsOnTheWrongSide_hasNoFurtherCell() {
        assertThat(
                        ViewportPageInterval.previousCellJoinsThePage(
                                A_WHOLE_VIEWPORT,
                                NO_CELL_SPACING,
                                A_WHOLE_VIEWPORT,
                                CELL_SIZE,
                                CELL_SIZE + CELL_SIZE))
                .isFalse();
    }

    @Test
    public void previousCellJoinsThePage_withAFurtherCellThatFits_joinsThePage() {
        assertThat(
                        ViewportPageInterval.previousCellJoinsThePage(
                                A_WHOLE_VIEWPORT,
                                NO_CELL_SPACING,
                                A_WHOLE_VIEWPORT,
                                CELL_SIZE,
                                CELL_SIZE / 2))
                .isTrue();
    }

    @Test
    public void previousCellJoinsThePage_withAFurtherCellThatFitsExactly_joinsThePage() {
        assertThat(
                        ViewportPageInterval.previousCellJoinsThePage(
                                A_WHOLE_VIEWPORT,
                                NO_CELL_SPACING,
                                A_WHOLE_VIEWPORT,
                                CELL_SIZE,
                                NO_DISTANCE))
                .isTrue();
    }

    @Test
    public void previousCellJoinsThePage_withAFurtherCellThatDoesNotFit_doesNotJoinThePage() {
        assertThat(
                        ViewportPageInterval.previousCellJoinsThePage(
                                A_WHOLE_VIEWPORT,
                                NO_CELL_SPACING,
                                A_WHOLE_VIEWPORT,
                                CELL_SIZE,
                                -ONE_PIXEL))
                .isFalse();
    }

    // -------------------------------------------------------------------------- pageFits

    @Test
    public void pageFits_withAPageExactlyTheMaximumSize_fits() {
        assertThat(
                        ViewportPageInterval.pageFits(
                                A_WHOLE_VIEWPORT, NO_CELL_SPACING, NO_DISTANCE, A_WHOLE_VIEWPORT))
                .isTrue();
    }

    @Test
    public void pageFits_withAPageOnePixelOverTheMaximum_doesNotFit() {
        assertThat(
                        ViewportPageInterval.pageFits(
                                A_WHOLE_VIEWPORT,
                                NO_CELL_SPACING,
                                NO_DISTANCE,
                                A_WHOLE_VIEWPORT + ONE_PIXEL))
                .isFalse();
    }

    @Test
    public void pageFits_withAPageOnePixelUnderTheMaximum_fits() {
        assertThat(
                        ViewportPageInterval.pageFits(
                                A_WHOLE_VIEWPORT,
                                NO_CELL_SPACING,
                                NO_DISTANCE,
                                A_WHOLE_VIEWPORT - ONE_PIXEL))
                .isTrue();
    }

    @Test
    public void pageFits_measuringBackwardsAtTheBoundary_fits() {
        assertThat(
                        ViewportPageInterval.pageFits(
                                A_WHOLE_VIEWPORT, NO_CELL_SPACING, -A_WHOLE_VIEWPORT, NO_DISTANCE))
                .isTrue();
    }

    @Test
    public void pageFits_measuringBackwardsOnePixelOverTheMaximum_doesNotFit() {
        assertThat(
                        ViewportPageInterval.pageFits(
                                A_WHOLE_VIEWPORT,
                                NO_CELL_SPACING,
                                -A_WHOLE_VIEWPORT - ONE_PIXEL,
                                NO_DISTANCE))
                .isFalse();
    }

    @Test
    public void pageFits_withANegativePageSize_fits() {
        assertThat(
                        ViewportPageInterval.pageFits(
                                NO_PAGE_ROOM, NO_CELL_SPACING, A_WHOLE_VIEWPORT, NO_DISTANCE))
                .isTrue();
    }

    @Test
    public void pageFits_withANegativeMaximumPageSize_rejectsAPageOfNoSize() {
        assertThat(
                        ViewportPageInterval.pageFits(
                                -ONE_PIXEL, NO_CELL_SPACING, NO_DISTANCE, NO_DISTANCE))
                .isFalse();
    }

    @Test
    public void pageFits_withANegativeMaximumPageSize_stillFitsAPageThatMeasuresLessThanIt() {
        assertThat(
                        ViewportPageInterval.pageFits(
                                NEGATIVE_PAGE_ROOM, NO_CELL_SPACING, A_WHOLE_VIEWPORT, NO_DISTANCE))
                .isTrue();
    }

    @Test
    public void pageFits_withCellSpacing_takesTheSpacingOffTheEndOfThePage() {
        assertThat(
                        ViewportPageInterval.pageFits(
                                A_WHOLE_VIEWPORT,
                                CELL_SPACING,
                                NO_DISTANCE,
                                A_WHOLE_VIEWPORT + CELL_SPACING))
                .isTrue();
    }

    @Test
    public void pageFits_withCellSpacing_rejectsThePixelPastTheSpacing() {
        assertThat(
                        ViewportPageInterval.pageFits(
                                A_WHOLE_VIEWPORT,
                                CELL_SPACING,
                                NO_DISTANCE,
                                A_WHOLE_VIEWPORT + CELL_SPACING + ONE_PIXEL))
                .isFalse();
    }

    @Test
    public void pageFits_withCellSpacingWiderThanTheGap_measuresANegativePageAndFits() {
        assertThat(
                        ViewportPageInterval.pageFits(
                                NO_PAGE_ROOM, CELL_SPACING, NO_DISTANCE, CELL_SPACING / 2))
                .isTrue();
    }

    @Test
    public void pageFits_acrossTheWholeDrawableRange_measuresItWithoutOverflowing() {
        final long wholeRange = (long) THE_DRAWABLE_LIMIT + THE_DRAWABLE_LIMIT;

        assertThat(
                        ViewportPageInterval.pageFits(
                                Integer.MAX_VALUE,
                                NO_CELL_SPACING,
                                -THE_DRAWABLE_LIMIT,
                                THE_DRAWABLE_LIMIT))
                .isTrue();
        assertThat(
                        ViewportPageInterval.pageFits(
                                (int) wholeRange - ONE_PIXEL,
                                NO_CELL_SPACING,
                                -THE_DRAWABLE_LIMIT,
                                THE_DRAWABLE_LIMIT))
                .isFalse();
    }

    @Test
    public void pageFits_withStartsBeyondTheIntRange_doesNotWrapToASmallPage() {
        assertThat(
                        ViewportPageInterval.pageFits(
                                Integer.MAX_VALUE,
                                NO_CELL_SPACING,
                                -BEYOND_THE_INT_RANGE,
                                BEYOND_THE_INT_RANGE))
                .isFalse();
    }

    @Test
    public void pageFits_withABackwardsPageBeyondTheIntRange_doesNotWrapToALargePage() {
        assertThat(
                        ViewportPageInterval.pageFits(
                                NO_PAGE_ROOM,
                                NO_CELL_SPACING,
                                BEYOND_THE_INT_RANGE,
                                -BEYOND_THE_INT_RANGE))
                .isTrue();
    }
}
