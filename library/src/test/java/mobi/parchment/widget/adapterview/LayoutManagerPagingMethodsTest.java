// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.A_NEGATIVE_INTERVAL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.CELL_SIZE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.FIRST_CELL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.FOURTH_CELL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.LAST_OF_TEN_CELLS;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.MORE_CELLS_THAN_THE_ADAPTER_HAS;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.NO_DISTANCE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.ONE_CELL_PER_GESTURE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.ONE_PAST_TEN_CELLS;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.SECOND_CELL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.THIRD_CELL;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.THREE_CELLS_PER_GESTURE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.TWO_CELLS_PER_GESTURE;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.VIEWPORT_PAGING;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.back;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.backByCellCount;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.circularEqualCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.equalCellManager;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.forward;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.forwardByCellCount;
import static mobi.parchment.widget.adapterview.LayoutManagerPagingTestSupport.intervalAfterAttributeParsing;
import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import mobi.parchment.widget.adapterview.pageinterval.PageIntervalSelector;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Exercises ViewPager page-interval selector dispatch and cell-count paging arithmetic. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class LayoutManagerPagingMethodsTest {

    // ------------------------------------------------------------------- pagesByCellCount

    @Test
    public void pagesByCellCount_withAnIntervalOfZero_choosesTheViewportAlgorithm() {
        assertThat(PageIntervalSelector.pagesByCellCount(VIEWPORT_PAGING)).isFalse();
    }

    @Test
    public void pagesByCellCount_withAnIntervalOfOne_choosesTheCellCountAlgorithm() {
        assertThat(PageIntervalSelector.pagesByCellCount(ONE_CELL_PER_GESTURE)).isTrue();
    }

    @Test
    public void pagesByCellCount_withAnIntervalOfTwo_choosesTheCellCountAlgorithm() {
        assertThat(PageIntervalSelector.pagesByCellCount(TWO_CELLS_PER_GESTURE)).isTrue();
    }

    @Test
    public void pagesByCellCount_withAnIntervalLargerThanTheAdapter_choosesTheCellCountAlgorithm() {
        assertThat(PageIntervalSelector.pagesByCellCount(MORE_CELLS_THAN_THE_ADAPTER_HAS)).isTrue();
    }

    @Test
    public void pagesByCellCount_withTheLargestInterval_choosesTheCellCountAlgorithm() {
        assertThat(PageIntervalSelector.pagesByCellCount(Integer.MAX_VALUE)).isTrue();
    }

    @Test
    public void pagesByCellCount_withANegativeInterval_choosesTheCellCountAlgorithm() {
        assertThat(PageIntervalSelector.pagesByCellCount(A_NEGATIVE_INTERVAL)).isTrue();
    }

    @Test
    public void pagesByCellCount_withTheMostNegativeInterval_choosesTheCellCountAlgorithm() {
        assertThat(PageIntervalSelector.pagesByCellCount(Integer.MIN_VALUE)).isTrue();
    }

    @Test
    public void anAttributeIntervalOfZero_reachesTheDispatchUnchanged() {
        assertThat(intervalAfterAttributeParsing(VIEWPORT_PAGING)).isEqualTo(VIEWPORT_PAGING);
    }

    @Test
    public void anAttributeIntervalOfOne_reachesTheDispatchUnchanged() {
        assertThat(intervalAfterAttributeParsing(ONE_CELL_PER_GESTURE))
                .isEqualTo(ONE_CELL_PER_GESTURE);
    }

    @Test
    public void theLargestAttributeInterval_reachesTheDispatchUnchanged() {
        assertThat(intervalAfterAttributeParsing(Integer.MAX_VALUE)).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    public void aNegativeAttributeInterval_isClampedToViewportPagingBeforeTheDispatchSeesIt() {
        assertThat(intervalAfterAttributeParsing(A_NEGATIVE_INTERVAL)).isEqualTo(VIEWPORT_PAGING);
    }

    @Test
    public void
            theMostNegativeAttributeInterval_isClampedToViewportPagingBeforeTheDispatchSeesIt() {
        assertThat(intervalAfterAttributeParsing(Integer.MIN_VALUE)).isEqualTo(VIEWPORT_PAGING);
    }

    // ------------------------------------------ the selected strategy, paging forward

    @Test
    public void getPageCellIndexForward_withAnIntervalOfZero_runsTheViewportWalk() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(forward(manager, VIEWPORT_PAGING)).isEqualTo(FOURTH_CELL);
    }

    @Test
    public void getPageCellIndexForward_withAnIntervalOfOne_countsOneCell() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(forward(manager, ONE_CELL_PER_GESTURE)).isEqualTo(SECOND_CELL);
    }

    @Test
    public void getPageCellIndexForward_withAnIntervalOfTwo_countsTwoCells() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(forward(manager, TWO_CELLS_PER_GESTURE)).isEqualTo(THIRD_CELL);
    }

    @Test
    public void getPageCellIndexForward_withALargeInterval_countsThatManyCells() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(forward(manager, MORE_CELLS_THAN_THE_ADAPTER_HAS))
                .isEqualTo(MORE_CELLS_THAN_THE_ADAPTER_HAS);
    }

    @Test
    public void getPageCellIndexForward_withANegativeInterval_countsBackwards() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(forward(manager, A_NEGATIVE_INTERVAL)).isEqualTo(A_NEGATIVE_INTERVAL);
    }

    @Test
    public void getPageCellIndexForward_atTheIntervalThatSelectsEachMode_switchesAlgorithms() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(forward(manager, VIEWPORT_PAGING)).isEqualTo(FOURTH_CELL);
        assertThat(forward(manager, VIEWPORT_PAGING + ONE_CELL_PER_GESTURE)).isEqualTo(SECOND_CELL);
    }

    // --------------------------------------------- the selected strategy, paging back

    @Test
    public void getPageCellIndexBack_withAnIntervalOfZero_runsTheViewportWalk() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(back(manager, VIEWPORT_PAGING)).isEqualTo(FIRST_CELL);
    }

    @Test
    public void getPageCellIndexBack_withAnIntervalOfOne_countsOneCell() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(back(manager, ONE_CELL_PER_GESTURE)).isEqualTo(THIRD_CELL);
    }

    @Test
    public void getPageCellIndexBack_withAnIntervalOfTwo_countsTwoCells() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(back(manager, TWO_CELLS_PER_GESTURE)).isEqualTo(SECOND_CELL);
    }

    @Test
    public void getPageCellIndexBack_withALargeInterval_countsThatManyCells() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(back(manager, MORE_CELLS_THAN_THE_ADAPTER_HAS))
                .isEqualTo(FOURTH_CELL - MORE_CELLS_THAN_THE_ADAPTER_HAS);
    }

    @Test
    public void getPageCellIndexBack_withANegativeInterval_countsForwards() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(back(manager, A_NEGATIVE_INTERVAL)).isEqualTo(FOURTH_CELL - A_NEGATIVE_INTERVAL);
    }

    @Test
    public void getPageCellIndexBack_atTheIntervalThatSelectsEachMode_switchesAlgorithms() {
        final LayoutManager<View> manager = equalCellManager();

        assertThat(back(manager, VIEWPORT_PAGING)).isEqualTo(FIRST_CELL);
        assertThat(back(manager, VIEWPORT_PAGING + ONE_CELL_PER_GESTURE)).isEqualTo(THIRD_CELL);
    }

    // --------------------------------------------------------------- the cell count counts

    @Test
    public void forwardByCellCount_fromTheFirstCell_addsTheInterval() {
        assertThat(forwardByCellCount(ONE_CELL_PER_GESTURE, FIRST_CELL)).isEqualTo(SECOND_CELL);
    }

    @Test
    public void forwardByCellCount_fromACellInTheMiddle_addsTheInterval() {
        assertThat(forwardByCellCount(THREE_CELLS_PER_GESTURE, FOURTH_CELL))
                .isEqualTo(FOURTH_CELL + THREE_CELLS_PER_GESTURE);
    }

    @Test
    public void forwardByCellCount_fromTheLastCell_namesACellBeyondTheAdapterEnd() {
        assertThat(forwardByCellCount(ONE_CELL_PER_GESTURE, LAST_OF_TEN_CELLS))
                .isEqualTo(ONE_PAST_TEN_CELLS);
    }

    @Test
    public void forwardByCellCount_withAnIntervalLargerThanTheAdapter_namesACellFarBeyondTheEnd() {
        assertThat(forwardByCellCount(MORE_CELLS_THAN_THE_ADAPTER_HAS, FIRST_CELL))
                .isEqualTo(MORE_CELLS_THAN_THE_ADAPTER_HAS);
    }

    @Test
    public void forwardByCellCount_withTheLargestInterval_doesNotWrapToANegativeIndex() {
        final long index = forwardByCellCount(Integer.MAX_VALUE, FOURTH_CELL);

        assertThat(index).isEqualTo((long) FOURTH_CELL + Integer.MAX_VALUE);
        assertThat(index).isGreaterThan(Integer.MAX_VALUE);
    }

    @Test
    public void forwardByCellCount_withTheMostNegativeInterval_doesNotWrapToAPositiveIndex() {
        final long index = forwardByCellCount(Integer.MIN_VALUE, FOURTH_CELL);

        assertThat(index).isEqualTo((long) FOURTH_CELL + Integer.MIN_VALUE);
        assertThat(index).isLessThan(0L);
    }

    @Test
    public void backByCellCount_fromTheFirstCell_namesACellBeforeTheAdapterStart() {
        assertThat(backByCellCount(ONE_CELL_PER_GESTURE, FIRST_CELL))
                .isEqualTo(-ONE_CELL_PER_GESTURE);
    }

    @Test
    public void backByCellCount_fromACellInTheMiddle_subtractsTheInterval() {
        assertThat(backByCellCount(THREE_CELLS_PER_GESTURE, FOURTH_CELL))
                .isEqualTo(FOURTH_CELL - THREE_CELLS_PER_GESTURE);
    }

    @Test
    public void backByCellCount_fromTheLastCell_subtractsTheInterval() {
        assertThat(backByCellCount(ONE_CELL_PER_GESTURE, LAST_OF_TEN_CELLS))
                .isEqualTo(LAST_OF_TEN_CELLS - ONE_CELL_PER_GESTURE);
    }

    @Test
    public void backByCellCount_withTheLargestInterval_doesNotWrapToAPositiveIndex() {
        final long index = backByCellCount(Integer.MAX_VALUE, FOURTH_CELL);

        assertThat(index).isEqualTo((long) FOURTH_CELL - Integer.MAX_VALUE);
        assertThat(index).isLessThan(0L);
    }

    @Test
    public void backByCellCount_withTheMostNegativeInterval_doesNotWrapToANegativeIndex() {
        final long index = backByCellCount(Integer.MIN_VALUE, FOURTH_CELL);

        assertThat(index).isEqualTo((long) FOURTH_CELL - Integer.MIN_VALUE);
        assertThat(index).isGreaterThan(Integer.MAX_VALUE);
    }

    @Test
    public void cellCountPaging_pastTheAdapterEndWithoutCircularScroll_isCappedAtTheLastCell() {
        final LayoutManager<View> manager = equalCellManager();
        final long index = forwardByCellCount(MORE_CELLS_THAN_THE_ADAPTER_HAS, FIRST_CELL);

        assertThat(manager.getCellStartAtIndex(index)).isEqualTo(LAST_OF_TEN_CELLS * CELL_SIZE);
    }

    @Test
    public void cellCountPaging_pastTheAdapterEndWithCircularScroll_keepsExtrapolating() {
        final LayoutManager<View> manager = circularEqualCellManager();
        final long index = forwardByCellCount(MORE_CELLS_THAN_THE_ADAPTER_HAS, FIRST_CELL);

        assertThat(manager.getCellStartAtIndex(index))
                .isEqualTo(MORE_CELLS_THAN_THE_ADAPTER_HAS * CELL_SIZE);
    }

    @Test
    public void
            cellCountPaging_beforeTheAdapterStartWithoutCircularScroll_isCappedAtTheFirstCell() {
        final LayoutManager<View> manager = equalCellManager();
        final long index = backByCellCount(MORE_CELLS_THAN_THE_ADAPTER_HAS, FIRST_CELL);

        assertThat(manager.getCellStartAtIndex(index)).isEqualTo(NO_DISTANCE);
    }

    @Test
    public void cellCountPaging_beforeTheAdapterStartWithCircularScroll_keepsExtrapolating() {
        final LayoutManager<View> manager = circularEqualCellManager();
        final long index = backByCellCount(MORE_CELLS_THAN_THE_ADAPTER_HAS, FIRST_CELL);

        assertThat(manager.getCellStartAtIndex(index))
                .isEqualTo(-MORE_CELLS_THAN_THE_ADAPTER_HAS * CELL_SIZE);
    }

    @Test
    public void cellCountPaging_withTheLargestIntervalPastTheEnd_isStillCappedAtTheLastCell() {
        final LayoutManager<View> manager = equalCellManager();
        final long index = forwardByCellCount(Integer.MAX_VALUE, FIRST_CELL);

        assertThat(manager.getCellStartAtIndex(index)).isEqualTo(LAST_OF_TEN_CELLS * CELL_SIZE);
    }
}
