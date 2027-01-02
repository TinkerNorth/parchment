// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.A_REST_PART_WAY_THROUGH_A_CELL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.A_WHOLE_VIEWPORT;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.CELLS_THAT_FIT_FROM_AN_OFF_SNAP_ANCHOR;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.CELL_SIZE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.CELL_SPACING;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.FIRST_CELL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.FOURTH_CELL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.FOUR_CELLS;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.HORIZONTAL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.LAST_OF_TEN_CELLS;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.MORE_CELLS_THAN_THE_ADAPTER_HAS;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.NEGATIVE_PAGE_ROOM;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.NO_DISTANCE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.OFF_SNAP_CELL_SIZE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.ONE_CELL_PER_GESTURE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.ONE_PAST_TEN_CELLS;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.PADDING_FIT_CELL_SIZE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.SMALL_VIEWPORT;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.THE_CENTRE_SNAP_POSITION;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.THE_DRAWABLE_LIMIT;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.THE_END_SNAP_POSITION;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.THE_VIEWPORT_INSIDE_THE_PADDING;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.THIRD_CELL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.THREE_CELLS_PER_GESTURE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.TWO_CELLS_PER_GESTURE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.VIEWPORT_PADDING;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.centreSnapHarness;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.circularEqualCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.circularFourCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.circularSpacedCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.endSnapHarness;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.equalCellHarness;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.equalCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.groupManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.intervalManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.notAViewPagerManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.offSnapCellHarness;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.paddedCellsThatFillInsideThePaddingManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.paddedManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.paddingLargerThanTheViewportManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.spacedCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.verticalEqualCellManager;
import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.PagingHarness;
import mobi.parchment.widget.adapterview.gridview.Group;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Exercises {@link LayoutManager} cell-start extrapolation, snap displacement, and ViewPager page
 * distance computation.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class LayoutManagerCellStartAndPageDistanceTest {

    private static final int A_DISTANCE_NOTHING_WOULD_MEASURE = 4321;
    private static final int A_SECOND_DISTANCE_NOTHING_WOULD_MEASURE = 8765;

    // ------------------------------------------------------------------ getCellStartAtIndex

    @Test
    public void getCellStartAtIndex_atTheFirstDrawnCell_returnsThatCellsStart() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(manager.getCellStartAtIndex(FIRST_CELL)).isEqualTo(NO_DISTANCE);
    }

    @Test
    public void getCellStartAtIndex_atADrawnCellInTheMiddle_returnsThatCellsStart() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(manager.getCellStartAtIndex(THIRD_CELL)).isEqualTo(THIRD_CELL * CELL_SIZE);
    }

    @Test
    public void getCellStartAtIndex_pastTheDrawnCells_continuesTheCellRun() {
        final LayoutManager<View> manager = equalCellManager();
        final int fifthCell = FOURTH_CELL + ONE_CELL_PER_GESTURE;

        assertThat(manager.getCellStartAtIndex(fifthCell)).isEqualTo(fifthCell * CELL_SIZE);
    }

    @Test
    public void getCellStartAtIndex_atTheLastAdapterCell_isThatCellsStart() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(manager.getCellStartAtIndex(LAST_OF_TEN_CELLS))
                .isEqualTo(LAST_OF_TEN_CELLS * CELL_SIZE);
    }

    @Test
    public void getCellStartAtIndex_oneCellPastTheAdapterEnd_isCappedAtTheLastCell() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(manager.getCellStartAtIndex(ONE_PAST_TEN_CELLS))
                .isEqualTo(LAST_OF_TEN_CELLS * CELL_SIZE);
    }

    @Test
    public void getCellStartAtIndex_farPastTheAdapterEnd_isCappedAtTheLastCell() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(manager.getCellStartAtIndex(MORE_CELLS_THAN_THE_ADAPTER_HAS))
                .isEqualTo(LAST_OF_TEN_CELLS * CELL_SIZE);
    }

    @Test
    public void getCellStartAtIndex_oneCellBeforeTheAdapterStart_isCappedAtTheFirstCell() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(manager.getCellStartAtIndex(-ONE_CELL_PER_GESTURE)).isEqualTo(NO_DISTANCE);
    }

    @Test
    public void getCellStartAtIndex_farBeforeTheAdapterStart_isCappedAtTheFirstCell() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(manager.getCellStartAtIndex(-MORE_CELLS_THAN_THE_ADAPTER_HAS))
                .isEqualTo(NO_DISTANCE);
    }

    @Test
    public void getCellStartAtIndex_withCellSpacing_stepsByTheCellSizeAndTheSpacing() {
        final LayoutManager<View> manager = spacedCellManager();

        assertThat(manager.getCellStartAtIndex(LAST_OF_TEN_CELLS))
                .isEqualTo(LAST_OF_TEN_CELLS * (CELL_SIZE + CELL_SPACING));
    }

    @Test
    public void getCellStartAtIndex_withCircularScroll_extrapolatesPastTheAdapterEnd() {
        final LayoutManager<View> manager = circularEqualCellManager();

        assertThat(manager.getCellStartAtIndex(MORE_CELLS_THAN_THE_ADAPTER_HAS))
                .isEqualTo(MORE_CELLS_THAN_THE_ADAPTER_HAS * CELL_SIZE);
    }

    @Test
    public void getCellStartAtIndex_withCircularScroll_extrapolatesBeforeTheAdapterStart() {
        final LayoutManager<View> manager = circularEqualCellManager();

        assertThat(manager.getCellStartAtIndex(-MORE_CELLS_THAN_THE_ADAPTER_HAS))
                .isEqualTo(-MORE_CELLS_THAN_THE_ADAPTER_HAS * CELL_SIZE);
    }

    @Test
    public void getCellStartAtIndex_withCircularScroll_keepsCountingRatherThanWrappingTheIndex() {
        final LayoutManager<View> manager = circularFourCellManager();
        final int oncePastTheAdapter = FOUR_CELLS + THREE_CELLS_PER_GESTURE;

        assertThat(manager.getCellStartAtIndex(oncePastTheAdapter))
                .isEqualTo(oncePastTheAdapter * CELL_SIZE);
    }

    @Test
    public void getCellStartAtIndex_farPastTheEndWithCircularScroll_isClampedToTheDrawableLimit() {
        final LayoutManager<View> manager = circularEqualCellManager();

        assertThat(manager.getCellStartAtIndex(Integer.MAX_VALUE)).isEqualTo(THE_DRAWABLE_LIMIT);
    }

    @Test
    public void getCellStartAtIndex_farBeforeTheStartWithCircularScroll_isClampedToTheLimit() {
        final LayoutManager<View> manager = circularEqualCellManager();

        assertThat(manager.getCellStartAtIndex(-(long) Integer.MAX_VALUE))
                .isEqualTo(-THE_DRAWABLE_LIMIT);
    }

    @Test
    public void getCellStartAtIndex_inAVerticalList_returnsTheTopOfTheCell() {
        final LayoutManager<View> manager = verticalEqualCellManager();

        assertThat(manager.getCellStartAtIndex(THIRD_CELL)).isEqualTo(THIRD_CELL * CELL_SIZE);
    }

    @Test
    public void getCellStartAtIndex_afterADrag_returnsTheMovedCellStarts() {
        final PagingHarness harness = equalCellHarness();
        harness.dragBy(A_REST_PART_WAY_THROUGH_A_CELL);
        final LayoutManager<View> manager = harness.manager();

        assertThat(manager.getCellStartAtIndex(FIRST_CELL))
                .isEqualTo(A_REST_PART_WAY_THROUGH_A_CELL);
        assertThat(manager.getCellStartAtIndex(FOURTH_CELL))
                .isEqualTo(FOURTH_CELL * CELL_SIZE + A_REST_PART_WAY_THROUGH_A_CELL);
    }

    @Test
    public void getCellStartExtrapolatedBeforeFirst_stepsBackByTheFirstCellSize() {
        final LayoutManager<View> manager = circularEqualCellManager();

        assertThat(manager.getCellStartExtrapolatedBeforeFirst(-ONE_CELL_PER_GESTURE))
                .isEqualTo(-CELL_SIZE);
    }

    @Test
    public void getCellStartExtrapolatedBeforeFirst_withCellSpacing_stepsBackBySizeAndSpacing() {
        final LayoutManager<View> manager = circularSpacedCellManager();

        assertThat(manager.getCellStartExtrapolatedBeforeFirst(-ONE_CELL_PER_GESTURE))
                .isEqualTo(-(CELL_SIZE + CELL_SPACING));
    }

    @Test
    public void
            getCellStartAtIndex_withCellSpacingAndCircularScroll_extrapolatesBackBySizeAndSpacing() {
        final LayoutManager<View> manager = circularSpacedCellManager();

        assertThat(manager.getCellStartAtIndex(-MORE_CELLS_THAN_THE_ADAPTER_HAS))
                .isEqualTo(-MORE_CELLS_THAN_THE_ADAPTER_HAS * (CELL_SIZE + CELL_SPACING));
    }

    @Test
    public void getCellStartExtrapolatedAfterLast_stepsOnByTheLastCellSize() {
        final LayoutManager<View> manager = circularEqualCellManager();

        assertThat(manager.getCellStartExtrapolatedAfterLast(MORE_CELLS_THAN_THE_ADAPTER_HAS))
                .isEqualTo(MORE_CELLS_THAN_THE_ADAPTER_HAS * CELL_SIZE);
    }

    @Test
    public void getCellStartExtrapolatedAfterLast_withCellSpacing_stepsOnBySizeAndSpacing() {
        final LayoutManager<View> manager = circularSpacedCellManager();

        assertThat(manager.getCellStartExtrapolatedAfterLast(MORE_CELLS_THAN_THE_ADAPTER_HAS))
                .isEqualTo(MORE_CELLS_THAN_THE_ADAPTER_HAS * (CELL_SIZE + CELL_SPACING));
    }

    // ---------------------------------------------------------------- getSnapDisplacement

    @Test
    public void getSnapDisplacement_forACellAlreadyAtTheSnapPosition_isZero() {
        final PagingHarness harness = equalCellHarness();
        final LayoutManager<View> manager = harness.manager();

        assertThat(manager.getSnapDisplacement(A_WHOLE_VIEWPORT, harness.cell(FIRST_CELL)))
                .isEqualTo(NO_DISTANCE);
    }

    @Test
    public void getSnapDisplacement_forACellRestingPartWayThrough_isTheDistanceBackToTheSnap() {
        final PagingHarness harness = equalCellHarness();
        harness.dragBy(A_REST_PART_WAY_THROUGH_A_CELL);
        final LayoutManager<View> manager = harness.manager();

        assertThat(manager.getSnapDisplacement(A_WHOLE_VIEWPORT, harness.cell(FIRST_CELL)))
                .isEqualTo(-A_REST_PART_WAY_THROUGH_A_CELL);
    }

    @Test
    public void getSnapDisplacement_withAnEndSnapPosition_measuresToTheEndOfTheViewport() {
        final PagingHarness harness = endSnapHarness();
        harness.dragBy(A_REST_PART_WAY_THROUGH_A_CELL);
        final LayoutManager<View> manager = harness.manager();

        assertThat(manager.getCellStartAtIndex(FIRST_CELL))
                .isEqualTo(THE_END_SNAP_POSITION + A_REST_PART_WAY_THROUGH_A_CELL);
        assertThat(manager.getSnapDisplacement(A_WHOLE_VIEWPORT, harness.cell(FIRST_CELL)))
                .isEqualTo(-A_REST_PART_WAY_THROUGH_A_CELL);
    }

    @Test
    public void getSnapDisplacement_withACentreSnapPosition_measuresToTheCentreOfTheViewport() {
        final PagingHarness harness = centreSnapHarness();
        harness.dragBy(A_REST_PART_WAY_THROUGH_A_CELL);
        final LayoutManager<View> manager = harness.manager();

        assertThat(manager.getCellStartAtIndex(FIRST_CELL))
                .isEqualTo(THE_CENTRE_SNAP_POSITION + A_REST_PART_WAY_THROUGH_A_CELL);
        assertThat(manager.getSnapDisplacement(A_WHOLE_VIEWPORT, harness.cell(FIRST_CELL)))
                .isEqualTo(-A_REST_PART_WAY_THROUGH_A_CELL);
    }

    @Test
    public void getSnapDisplacement_forACellWithNoViews_isZeroRatherThanACrash() {
        final LayoutManager<Group> manager = groupManager();
        final Group emptyGroup = new Group(HORIZONTAL);

        assertThat(manager.getView(emptyGroup)).isNull();
        assertThat(manager.getSnapDisplacement(A_WHOLE_VIEWPORT, emptyGroup))
                .isEqualTo(NO_DISTANCE);
    }

    @Test
    public void getSnapDisplacement_forAGroupOfZeroSizedViews_findsNoRepresentativeAndIsZero() {
        final LayoutManager<Group> manager = groupManager();
        final Group zeroSizedGroup = new Group(HORIZONTAL);
        zeroSizedGroup.addView(new View(ApplicationProvider.getApplicationContext()));

        assertThat(manager.getView(zeroSizedGroup)).isNull();
        assertThat(manager.getSnapDisplacement(A_WHOLE_VIEWPORT, zeroSizedGroup))
                .isEqualTo(NO_DISTANCE);
    }

    // --------------------------------------------------------------- setViewPageDistances

    @Test
    public void setViewPageDistances_whenTheViewIsNotAViewPager_leavesTheDistancesAlone() {
        final LayoutManager<View> manager = notAViewPagerManager();
        manager.mViewPageDistanceForward = A_DISTANCE_NOTHING_WOULD_MEASURE;
        manager.mViewPageDistanceBack = A_SECOND_DISTANCE_NOTHING_WOULD_MEASURE;

        manager.setViewPageDistances(A_WHOLE_VIEWPORT);

        assertThat(manager.mViewPageDistanceForward).isEqualTo(A_DISTANCE_NOTHING_WOULD_MEASURE);
        assertThat(manager.mViewPageDistanceBack)
                .isEqualTo(A_SECOND_DISTANCE_NOTHING_WOULD_MEASURE);
    }

    @Test
    public void setViewPageDistances_withViewportPaging_measuresAWholeViewportForward() {
        final LayoutManager<View> manager = equalCellManager();

        manager.setViewPageDistances(A_WHOLE_VIEWPORT);

        assertThat(manager.mViewPageDistanceForward).isEqualTo(A_WHOLE_VIEWPORT);
        assertThat(manager.mViewPageDistanceBack).isEqualTo(NO_DISTANCE);
    }

    @Test
    public void setViewPageDistances_withCellCountPaging_measuresThatManyCells() {
        final LayoutManager<View> manager = intervalManager(TWO_CELLS_PER_GESTURE);

        manager.setViewPageDistances(A_WHOLE_VIEWPORT);

        assertThat(manager.mViewPageDistanceForward).isEqualTo(TWO_CELLS_PER_GESTURE * CELL_SIZE);
        assertThat(manager.mViewPageDistanceBack).isEqualTo(NO_DISTANCE);
    }

    @Test
    public void setViewPageDistances_withViewportPadding_measuresThePageInsideThePadding() {
        final LayoutManager<View> manager = paddedManager();

        manager.setViewPageDistances(THE_VIEWPORT_INSIDE_THE_PADDING);

        assertThat(manager.mViewPageDistanceForward).isEqualTo(TWO_CELLS_PER_GESTURE * CELL_SIZE);
    }

    @Test
    public void setViewPageDistances_fromAnAnchorPartWayThroughACell_measuresFromTheSnappedStart() {
        final PagingHarness harness = equalCellHarness();
        harness.dragBy(A_REST_PART_WAY_THROUGH_A_CELL);
        final LayoutManager<View> manager = harness.manager();

        manager.setViewPageDistances(A_WHOLE_VIEWPORT);

        assertThat(manager.mViewPageDistanceForward)
                .isEqualTo(A_WHOLE_VIEWPORT + A_REST_PART_WAY_THROUGH_A_CELL);
        assertThat(manager.mViewPageDistanceBack).isEqualTo(-A_REST_PART_WAY_THROUGH_A_CELL);
    }

    @Test
    public void
            setViewPageDistances_withACentreSnapPosition_leavesThePageOnlyTheRoomAfterTheAnchor() {
        final LayoutManager<View> manager = centreSnapHarness().manager();

        assertThat(manager.getCellStartAtIndex(FIRST_CELL)).isEqualTo(THE_CENTRE_SNAP_POSITION);

        manager.setViewPageDistances(A_WHOLE_VIEWPORT);

        assertThat(manager.mViewPageDistanceForward).isEqualTo(TWO_CELLS_PER_GESTURE * CELL_SIZE);
    }

    @Test
    public void
            setViewPageDistances_withAnEndSnapPosition_leavesThePageOnlyTheRoomAfterTheAnchor() {
        final LayoutManager<View> manager = endSnapHarness().manager();

        assertThat(manager.getCellStartAtIndex(FIRST_CELL)).isEqualTo(THE_END_SNAP_POSITION);

        manager.setViewPageDistances(A_WHOLE_VIEWPORT);

        assertThat(manager.mViewPageDistanceForward).isEqualTo(ONE_CELL_PER_GESTURE * CELL_SIZE);
    }

    @Test
    public void setViewPageDistances_withViewportPadding_startsTheViewportAtThePaddingNotAtZero() {
        final LayoutManager<View> manager = paddedCellsThatFillInsideThePaddingManager();

        assertThat(manager.getCellStartAtIndex(FIRST_CELL)).isEqualTo(VIEWPORT_PADDING);

        manager.setViewPageDistances(THE_VIEWPORT_INSIDE_THE_PADDING);

        assertThat(manager.mViewPageDistanceForward)
                .isEqualTo(TWO_CELLS_PER_GESTURE * PADDING_FIT_CELL_SIZE);
    }

    @Test
    public void setViewPageDistances_fromAnAnchorPartWayThroughACell_countsFromWhereItSitsNow() {
        final PagingHarness harness = offSnapCellHarness();
        harness.dragBy(A_REST_PART_WAY_THROUGH_A_CELL);
        final LayoutManager<View> manager = harness.manager();

        assertThat(manager.getCellStartAtIndex(FIRST_CELL))
                .isEqualTo(A_REST_PART_WAY_THROUGH_A_CELL);

        manager.setViewPageDistances(A_WHOLE_VIEWPORT);

        assertThat(manager.mViewPageDistanceForward)
                .isEqualTo(
                        CELLS_THAT_FIT_FROM_AN_OFF_SNAP_ANCHOR * OFF_SNAP_CELL_SIZE
                                + A_REST_PART_WAY_THROUGH_A_CELL);
    }

    @Test
    public void setViewPageDistances_withASizeThePaddingHasEatenAway_stillAdvancesOneCell() {
        final LayoutManager<View> manager = equalCellManager();

        manager.setViewPageDistances(NEGATIVE_PAGE_ROOM);

        assertThat(manager.mViewPageDistanceForward).isEqualTo(CELL_SIZE);
        assertThat(manager.mViewPageDistanceBack).isEqualTo(NO_DISTANCE);
    }

    @Test
    public void paddingLargerThanTheViewport_leavesANegativePageRoomAndStillAdvancesOneCell() {
        final LayoutManager<View> manager = paddingLargerThanTheViewportManager();
        final int paddingTotal = manager.getStartSizePadding() + manager.getEndSizePadding();

        assertThat(paddingTotal).isGreaterThan(SMALL_VIEWPORT);
        assertThat(manager.mViewPageDistanceForward).isEqualTo(CELL_SIZE);
    }
}
