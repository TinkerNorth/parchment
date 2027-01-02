// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleGridPatternView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleGridView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class SnapSettleReadingLineAndLoopTest extends SnapSettleTestSupport {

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
}
