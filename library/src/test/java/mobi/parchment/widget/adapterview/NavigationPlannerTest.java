// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public final class NavigationPlannerTest {

    @Test
    public void keyClassificationAxisMappingAndPageStepWorkPureJvm() {
        assertThat(NavigationPlanner.isDirectionalKey(InputModalityArbiter.KEY_DPAD_LEFT)).isTrue();
        assertThat(NavigationPlanner.isPageOrBoundaryKey(InputModalityArbiter.KEY_BUTTON_R1))
                .isTrue();
        assertThat(NavigationPlanner.isNavigationKey(InputModalityArbiter.KEY_MOVE_END)).isTrue();
        assertThat(NavigationPlanner.isNavigationKey(66 /* KeyEvent.KEYCODE_ENTER */)).isFalse();

        assertThat(NavigationPlanner.focusDirection(InputModalityArbiter.KEY_DPAD_UP))
                .isEqualTo(NavigationPlanner.FOCUS_UP);
        assertThat(NavigationPlanner.resolveLogicalForward(true, true, -1)).isFalse();
        assertThat(NavigationPlanner.resolveLogicalForward(true, false, -1)).isTrue();
        assertThat(NavigationPlanner.axisFocusDirection(true, true, 1))
                .isEqualTo(NavigationPlanner.FOCUS_DOWN);
        assertThat(NavigationPlanner.axisFocusDirection(true, true, -1))
                .isEqualTo(NavigationPlanner.FOCUS_UP);
        assertThat(NavigationPlanner.axisFocusDirection(true, false, -1))
                .isEqualTo(NavigationPlanner.FOCUS_LEFT);

        assertThat(NavigationPlanner.singleOversizedItemStepPx(300)).isEqualTo(60);
        assertThat(NavigationPlanner.singleOversizedItemStepPx(2)).isEqualTo(1);
        assertThat(NavigationPlanner.estimatePageStep(0, 3, 4, 400, 400)).isEqualTo(4);
        assertThat(NavigationPlanner.estimatePageStep(0, 3, 4, 300, 600)).isEqualTo(2);
    }

    @Test
    public void pageBoundaryAndFirstEnabledSkipDisabledItemsAndWrapCircularly() {
        final NavigationPlanner.PositionPredicate evenOnly = pos -> (pos % 2) == 0;

        assertThat(NavigationPlanner.findBoundaryTarget(false, 6, evenOnly)).isEqualTo(0);
        assertThat(NavigationPlanner.findBoundaryTarget(true, 6, evenOnly)).isEqualTo(4);
        assertThat(NavigationPlanner.findFirstEnabled(1, 5, true, 6, false, evenOnly)).isEqualTo(2);
        assertThat(NavigationPlanner.findFirstEnabled(1, 5, false, 6, false, evenOnly))
                .isEqualTo(4);

        // Finite page target skips disabled item 3 and picks 4.
        assertThat(NavigationPlanner.resolvePageTarget(0, 3, true, 6, false, evenOnly))
                .isEqualTo(4);
        // Circular wrap from 4 forward by 3 -> 1 (disabled) -> picks 2.
        assertThat(NavigationPlanner.resolvePageTarget(4, 3, true, 6, true, evenOnly)).isEqualTo(2);
        // Already at boundary in finite list -> INVALID_POSITION.
        assertThat(NavigationPlanner.resolvePageTarget(5, 2, true, 6, false, pos -> true))
                .isEqualTo(NavigationPlanner.INVALID_POSITION);
    }

    @Test
    public void findCellNeighborResolvesTwoColumnGridSameCellCrossCellAndCircularWrap() {
        // 3 rows x 2 columns = 6 items:
        // cell 0: pos 0 [0,0,1,1], pos 1 [1,0,2,1]
        // cell 1: pos 2 [0,0,1,1], pos 3 [1,0,2,1]
        // cell 2: pos 4 [0,0,1,1], pos 5 [1,0,2,1]
        final TwoColumnGridGeometry grid = new TwoColumnGridGeometry(3);
        final int[] src = new int[4];
        final int[] cand = new int[4];
        final NavigationPlanner.PositionPredicate allEnabled = pos -> true;

        // Horizontal within row 0: pos 0 -> right -> pos 1.
        assertThat(
                        NavigationPlanner.findCellNeighbor(
                                0, true, true, false, 6, false, grid, allEnabled, src, cand))
                .isEqualTo(1);
        // Vertical along rows: pos 1 -> down -> pos 3 (matching column overlap!).
        assertThat(
                        NavigationPlanner.findCellNeighbor(
                                1, false, true, true, 6, false, grid, allEnabled, src, cand))
                .isEqualTo(3);
        // Vertical circular wrap: pos 5 -> down -> pos 1.
        assertThat(
                        NavigationPlanner.findCellNeighbor(
                                5, false, true, true, 6, true, grid, allEnabled, src, cand))
                .isEqualTo(1);
        // Disabled item 3 skipped -> pos 1 down lands on pos 2 (same cell 1) or next cell.
        assertThat(
                        NavigationPlanner.findCellNeighbor(
                                1, false, true, true, 6, false, grid, pos -> pos != 3, src, cand))
                .isEqualTo(2);
    }

    private static final class TwoColumnGridGeometry
            implements NavigationPlanner.CellGeometrySource {
        private final int mRows;

        TwoColumnGridGeometry(final int rows) {
            mRows = rows;
        }

        @Override
        public int windowCellLimit() {
            return mRows;
        }

        @Override
        public int getCellPosition(final int adapterPosition) {
            return adapterPosition / 2;
        }

        @Override
        public int getCellBreadthUnits(final int cell) {
            return 2;
        }

        @Override
        public int getFirstAdapterPositionInCell(final int cell) {
            return cell * 2;
        }

        @Override
        public int getLastAdapterPositionInCell(final int cell) {
            return cell * 2 + 1;
        }

        @Override
        public void getItemBoundsInCell(final int adapterPosition, final int[] out) {
            final int col = adapterPosition % 2;
            out[0] = col;
            out[1] = 0;
            out[2] = col + 1;
            out[3] = 1;
        }
    }
}
