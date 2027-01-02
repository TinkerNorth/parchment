// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import java.util.Arrays;
import java.util.Collections;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class GridPatternLayoutManagerGeometryTest {

    private static final boolean VERTICAL = true;
    private static final boolean HORIZONTAL = false;
    private static final int NONE = -1;
    private static final int BREADTH = 300;
    private static final int NO_SPACING = 0;
    private static final float SQUARE = 1f;
    private static final GridPatternItemDefinition THIRD_ROW_FOURTH_COLUMN =
            new GridPatternItemDefinition(2, 3, 1, 1);

    @Test
    public void anEmptyGroupHasNoFirstPosition() {
        final GridPatternGroupDefinition group = new GridPatternGroupDefinition(VERTICAL, null);

        assertThat(group.getFirstGridGroupPosition()).isEqualTo(NONE);
    }

    @Test
    public void aGroupHoldingOnlyIgnoredItemsHasNoLastPosition() {
        final GridPatternItemDefinition noRows = new GridPatternItemDefinition(0, 0, 0, 1);
        final GridPatternGroupDefinition group = definition(HORIZONTAL, noRows);

        assertThat(group.getLastGridGroupPosition()).isEqualTo(NONE);
    }

    @Test
    public void clearingTheItemsMakesBothGroupPositionsAbsent() {
        final GridPatternGroupDefinition group = definition(VERTICAL, THIRD_ROW_FOURTH_COLUMN);
        group.getGridPatternItemDefinitions().clear();

        assertThat(group.getFirstGridGroupPosition()).isEqualTo(NONE);
        assertThat(group.getLastGridGroupPosition()).isEqualTo(NONE);
    }

    @Test
    public void aHorizontalGroupStartsAtItsOwnLeftAndIncludesEmptyLeadingColumns() {
        final GridPatternGroup group = offOriginGroup(HORIZONTAL);
        final int start = 11;
        group.setStartOffset(start);

        assertThat(group.getLeft()).isEqualTo(start);
        assertThat(group.getWidth()).isEqualTo(400);
        assertThat(group.getRight()).isEqualTo(411);
    }

    @Test
    public void aVerticalGroupStartsAtItsOwnTopAndIncludesEmptyLeadingRows() {
        final GridPatternGroup group = offOriginGroup(VERTICAL);
        final int start = 11;
        group.setStartOffset(start);

        assertThat(group.getTop()).isEqualTo(start);
        assertThat(group.getHeight()).isEqualTo(225);
        assertThat(group.getBottom()).isEqualTo(236);
    }

    @Test
    public void aGroupTooDenseForWholeColumnsSpansTheAvailableWidth() {
        final FrameLayout viewport = measuredViewport();
        final GridPatternItemDefinition item = new GridPatternItemDefinition(0, 0, 1, 301);
        final GridPatternGroupDefinition group = definition(VERTICAL, item);

        assertThat(group.getItemWidth(viewport, NO_SPACING, SQUARE, 0)).isEqualTo(BREADTH);
        assertThat(group.getItemHeight(viewport, NO_SPACING, SQUARE, 0)).isOne();
    }

    @Test
    public void aGroupTooDenseForWholeRowsSpansTheAvailableHeight() {
        final FrameLayout viewport = measuredViewport();
        final GridPatternItemDefinition item = new GridPatternItemDefinition(0, 0, 1000, 1);
        final GridPatternGroupDefinition group = definition(HORIZONTAL, item);

        assertThat(group.getItemHeight(viewport, NO_SPACING, SQUARE, 0)).isEqualTo(BREADTH);
        assertThat(group.getItemWidth(viewport, NO_SPACING, SQUARE, 0)).isOne();
    }

    @Test
    public void theLastColumnInADenseGroupDrawsInTheLastPixel() {
        final FrameLayout viewport = measuredViewport();
        final GridPatternItemDefinition item = new GridPatternItemDefinition(0, 999, 1, 1);
        final GridPatternGroupDefinition group = definition(VERTICAL, item);

        assertThat(group.getLeftOffset(viewport, NO_SPACING, SQUARE, 0)).isEqualTo(BREADTH - 1);
        assertThat(group.getItemWidth(viewport, NO_SPACING, SQUARE, 0)).isOne();
    }

    @Test
    public void aRatioThatMakesOneGridRowShorterThanAPixelStillAdvancesAPixel() {
        final FrameLayout viewport = measuredViewport();
        final GridPatternItemDefinition item = new GridPatternItemDefinition(0, 0, 1, BREADTH);
        final GridPatternGroupDefinition group = definition(VERTICAL, item);

        assertThat(group.getGroupHeight(viewport, NO_SPACING, 0.25f)).isOne();
    }

    @Test
    public void aGridWithOneWholePixelPerColumnKeepsItsExactWidth() {
        final FrameLayout viewport = measuredViewport();
        final GridPatternItemDefinition item = new GridPatternItemDefinition(0, 0, 1, BREADTH);
        final GridPatternGroupDefinition group = definition(VERTICAL, item);

        assertThat(group.getItemWidth(viewport, NO_SPACING, SQUARE, 0)).isEqualTo(BREADTH);
        assertThat(group.getItemHeight(viewport, NO_SPACING, SQUARE, 0)).isOne();
    }

    @Test
    public void anItemWhoseRowsCannotBeCountedDoesNotEnterTheGroup() {
        final GridPatternItemDefinition item =
                new GridPatternItemDefinition(1, 0, Integer.MAX_VALUE, 1);
        final GridPatternGroupDefinition group = definition(VERTICAL, item);

        assertThat(group.getNumberOfItems()).isZero();
    }

    @Test
    public void anItemWhoseColumnsCannotBeCountedDoesNotEnterTheGroup() {
        final GridPatternItemDefinition item =
                new GridPatternItemDefinition(0, Integer.MAX_VALUE, 1, 1);
        final GridPatternGroupDefinition group = definition(HORIZONTAL, item);

        assertThat(group.getNumberOfItems()).isZero();
    }

    @Test
    public void aTallItemStopsAtAndroidsMaximumMeasuredHeight() {
        final FrameLayout viewport = measuredViewport();
        final GridPatternItemDefinition item =
                new GridPatternItemDefinition(0, 0, Integer.MAX_VALUE, 1);
        final GridPatternGroupDefinition group = definition(VERTICAL, item);

        assertThat(group.getGroupHeight(viewport, NO_SPACING, SQUARE))
                .isEqualTo(View.MEASURED_SIZE_MASK);
        assertThat(group.getItemHeight(viewport, NO_SPACING, SQUARE, 0))
                .isEqualTo(View.MEASURED_SIZE_MASK);
    }

    @Test
    public void aWideItemBeginningBeyondTheLastMeasurablePixelOccupiesThatPixel() {
        final FrameLayout viewport = measuredViewport();
        final GridPatternItemDefinition item =
                new GridPatternItemDefinition(0, Integer.MAX_VALUE - 1, 1, 1);
        final GridPatternGroupDefinition group = definition(HORIZONTAL, item);

        assertThat(group.getLeftOffset(viewport, NO_SPACING, SQUARE, 0))
                .isEqualTo(View.MEASURED_SIZE_MASK - 1);
        assertThat(group.getItemWidth(viewport, NO_SPACING, SQUARE, 0)).isOne();
    }

    @Test
    public void anOffOriginHorizontalGroupKeepsItsAnchorThroughJumpsScrollingAndRestore() {
        PatternViewJourney.assertJumpsScrollsAndRestoresTheGroup(
                PatternViewJourney.HORIZONTAL_PATTERN, new AddOffOriginItem());
    }

    @Test
    public void anOffOriginVerticalGroupKeepsItsAnchorThroughJumpsScrollingAndRestore() {
        PatternViewJourney.assertJumpsScrollsAndRestoresTheGroup(
                PatternViewJourney.VERTICAL_PATTERN, new AddOffOriginItem());
    }

    private static final class AddOffOriginItem implements PatternViewJourney.ViewDefinitions {
        @Override
        public void defineOn(
                final PatternViewJourney.InflatedGridPatternView view, final boolean vertical) {
            view.addGridPatternGroupDefinition(Collections.singletonList(THIRD_ROW_FOURTH_COLUMN));
        }
    }

    @Test
    public void theFirstAndLastItemsAreTheGeometricExtremesOfThePopulatedRows() {
        final GridPatternItemDefinition upper = new GridPatternItemDefinition(1, 0, 10, 1);
        final GridPatternItemDefinition middle = new GridPatternItemDefinition(4, 0, 4, 1);
        final GridPatternItemDefinition lower = new GridPatternItemDefinition(5, 0, 1, 1);
        final GridPatternGroupDefinition definition =
                new GridPatternGroupDefinition(VERTICAL, Arrays.asList(lower, upper, middle));

        assertThat(definition.getFirstGridGroupPosition(1)).isZero();
        assertThat(definition.getLastGridGroupPosition(1)).isZero();
        assertThat(definition.getFirstGridGroupPosition(2)).isOne();
        assertThat(definition.getLastGridGroupPosition(2)).isOne();
        assertThat(definition.getFirstGridGroupPosition()).isOne();
        assertThat(definition.getLastGridGroupPosition()).isOne();
    }

    @Test
    public void equalEdgesBelongToTheLastPresentItemOnThatEdge() {
        final GridPatternItemDefinition outer = new GridPatternItemDefinition(0, 0, 1, 4);
        final GridPatternItemDefinition inner = new GridPatternItemDefinition(0, 1, 1, 1);
        final GridPatternGroupDefinition definition =
                new GridPatternGroupDefinition(HORIZONTAL, Arrays.asList(outer, inner, outer));

        assertThat(definition.getFirstGridGroupPosition(2)).isZero();
        assertThat(definition.getLastGridGroupPosition(2)).isZero();
        assertThat(definition.getFirstGridGroupPosition()).isEqualTo(2);
        assertThat(definition.getLastGridGroupPosition()).isEqualTo(2);
    }

    private static GridPatternGroup offOriginGroup(final boolean vertical) {
        final FrameLayout viewport = measuredViewport();
        final GridPatternGroupDefinition definition = definition(vertical, THIRD_ROW_FOURTH_COLUMN);
        final GridPatternGroup group =
                new GridPatternGroup(definition, viewport, vertical, SQUARE, NO_SPACING);
        final View item = new View(viewport.getContext());
        group.addView(item);
        return group;
    }

    private static GridPatternGroupDefinition definition(
            final boolean vertical, final GridPatternItemDefinition item) {
        return new GridPatternGroupDefinition(vertical, Collections.singletonList(item));
    }

    private static FrameLayout measuredViewport() {
        final Context context = ApplicationProvider.getApplicationContext();
        final FrameLayout viewport = new FrameLayout(context);
        final int spec = View.MeasureSpec.makeMeasureSpec(BREADTH, View.MeasureSpec.EXACTLY);
        viewport.measure(spec, spec);
        viewport.layout(0, 0, BREADTH, BREADTH);
        return viewport;
    }
}
