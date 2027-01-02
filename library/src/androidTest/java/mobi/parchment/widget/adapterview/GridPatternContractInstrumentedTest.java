// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.harness.PatternGroups.group;
import static mobi.parchment.harness.PatternItems.ITEM_AT_THE_ORIGIN;
import static mobi.parchment.harness.PatternItems.everyUndrawableItem;
import static mobi.parchment.harness.PatternItems.noItems;
import static mobi.parchment.harness.PatternItems.oneWideItem;
import static mobi.parchment.harness.PatternItems.secondOneByOneAcrossTheBreadth;
import static mobi.parchment.harness.PatternItems.twoOneByOnes;
import static mobi.parchment.harness.PatternRun.HORIZONTAL_VIEWPORT;
import static mobi.parchment.harness.PatternRun.ITEM_COUNT;
import static mobi.parchment.harness.PatternRun.VERTICAL_VIEWPORT;
import static mobi.parchment.harness.PatternRun.assertDragsForwardInTimeLikeTheOracle;
import static mobi.parchment.harness.PatternRun.assertRunsLikeTheOracle;
import static mobi.parchment.harness.PatternState.assertSameState;
import static mobi.parchment.harness.ReachableGridPatternView.layoutManagerOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Color;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.harness.Definitions;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.LaidOutChildren;
import mobi.parchment.harness.ListenForSelections;
import mobi.parchment.harness.NoGroup;
import mobi.parchment.harness.PaintedPixels;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.harness.PatternState;
import mobi.parchment.harness.RecordingItemSelectedListener;
import mobi.parchment.harness.ResizableAdapter;
import mobi.parchment.harness.SolidColourAdapter;
import mobi.parchment.harness.Viewport;
import mobi.parchment.harness.VisibleSurface;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Focused real-device Android integration suite for {@link GridPatternView}: XML inflation, Canvas
 * layout/draw, empty-group and no-definition fallbacks, undrawable-item filtering, defensive
 * admission snapshots, and real touch fling/drag snap settling.
 */
@RunWith(AndroidJUnit4.class)
public final class GridPatternContractInstrumentedTest {

    private static final int FLING_STEPS = 4;
    private static final int DRAG_STEPS = 8;
    private static final int START_EDGE = 0;
    private static final int FIRST_POSITION = 0;
    private static final int CELL_COLOUR = Color.rgb(0x2E, 0x7D, 0x32);

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivityRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void
            validPattern_verticalAndHorizontalStartSnap_inflatesMeasuresDrawsAndMatchesOracle() {
        assertRunsLikeTheOracle(
                mActivityRule.getScenario(),
                R.layout.instrumented_pattern_reachable_vertical_start,
                VERTICAL_VIEWPORT,
                new TwoItemsAdded(),
                new TwoItemsSet());
        assertDrawsPaintedCells(
                R.layout.instrumented_pattern_reachable_vertical_start,
                VERTICAL_VIEWPORT,
                new TwoItemsAdded());
        assertRunsLikeTheOracle(
                mActivityRule.getScenario(),
                R.layout.instrumented_pattern_reachable_horizontal_start,
                HORIZONTAL_VIEWPORT,
                new TwoItemsAdded(),
                new TwoItemsSet());
        assertDrawsPaintedCells(
                R.layout.instrumented_pattern_reachable_horizontal_start,
                HORIZONTAL_VIEWPORT,
                new TwoItemsAdded());
    }

    @Test
    public void validPattern_verticalAndHorizontalCircular_inflatesDrawsAndDragsForward() {
        assertDragsForwardInTimeLikeTheOracle(
                mActivityRule.getScenario(),
                R.layout.instrumented_pattern_reachable_vertical_circular,
                VERTICAL_VIEWPORT,
                new TwoItemsAdded(),
                new TwoItemsSet());
        assertDrawsPaintedCells(
                R.layout.instrumented_pattern_reachable_vertical_circular,
                VERTICAL_VIEWPORT,
                new TwoItemsAdded());
        assertDragsForwardInTimeLikeTheOracle(
                mActivityRule.getScenario(),
                R.layout.instrumented_pattern_reachable_horizontal_circular,
                HORIZONTAL_VIEWPORT,
                new TwoItemsAdded(),
                new TwoItemsSet());
        assertDrawsPaintedCells(
                R.layout.instrumented_pattern_reachable_horizontal_circular,
                HORIZONTAL_VIEWPORT,
                new TwoItemsAdded());
    }

    @Test
    public void emptyGroup_verticalAndHorizontalStartSnap_fallsBackToNoDefinitionAndDraws() {
        assertRunsLikeTheOracle(
                mActivityRule.getScenario(),
                R.layout.instrumented_pattern_reachable_vertical_start,
                VERTICAL_VIEWPORT,
                new EmptyGroupAdded(),
                new NoGroup());
        assertDrawsPaintedCells(
                R.layout.instrumented_pattern_reachable_vertical_start,
                VERTICAL_VIEWPORT,
                new EmptyGroupAdded());
        assertRunsLikeTheOracle(
                mActivityRule.getScenario(),
                R.layout.instrumented_pattern_reachable_horizontal_start,
                HORIZONTAL_VIEWPORT,
                new EmptyGroupAdded(),
                new NoGroup());
    }

    @Test
    public void emptyGroup_verticalAndHorizontalCircular_dragsForwardInTimeLikeNoDefinition() {
        assertDragsForwardInTimeLikeTheOracle(
                mActivityRule.getScenario(),
                R.layout.instrumented_pattern_reachable_vertical_circular_no_spacing,
                VERTICAL_VIEWPORT,
                new EmptyGroupAdded(),
                new NoGroup());
        assertDragsForwardInTimeLikeTheOracle(
                mActivityRule.getScenario(),
                R.layout.instrumented_pattern_reachable_horizontal_circular_no_spacing,
                HORIZONTAL_VIEWPORT,
                new EmptyGroupAdded(),
                new NoGroup());
    }

    @Test
    public void
            noDefinition_verticalAndHorizontalStartSnap_inflatesDrawsAndMatchesOneByOneOracle() {
        assertNoDefinitionMatchesOneByOne(
                R.layout.instrumented_pattern_no_definition_vertical_start, VERTICAL_VIEWPORT);
        assertDrawsPaintedCells(
                R.layout.instrumented_pattern_no_definition_vertical_start,
                VERTICAL_VIEWPORT,
                new NoGroup());
        assertNoDefinitionMatchesOneByOne(
                R.layout.instrumented_pattern_no_definition_horizontal_start, HORIZONTAL_VIEWPORT);
        assertDrawsPaintedCells(
                R.layout.instrumented_pattern_no_definition_horizontal_start,
                HORIZONTAL_VIEWPORT,
                new NoGroup());
    }

    @Test
    public void
            noDefinition_verticalStartSnap_fling_restsOnTheSnapPositionLikeOneOneByOneDefinition() {
        assertNoDefinitionFlingsOntoStartSnapLikeOneByOne(
                R.layout.instrumented_pattern_no_definition_vertical_start, VERTICAL_VIEWPORT);
    }

    @Test
    public void
            noDefinition_horizontalStartSnap_fling_restsOnTheSnapPositionLikeOneOneByOneDefinition() {
        assertNoDefinitionFlingsOntoStartSnapLikeOneByOne(
                R.layout.instrumented_pattern_no_definition_horizontal_start, HORIZONTAL_VIEWPORT);
    }

    @Test
    public void undrawableItems_verticalAndHorizontal_filteredOutMatchesValidOracleAndDraws() {
        assertRunsLikeTheOracle(
                mActivityRule.getScenario(),
                R.layout.instrumented_pattern_reachable_vertical_start,
                VERTICAL_VIEWPORT,
                new UndrawableMixedWithTwoValidItems(),
                new TwoItemsAdded());
        assertDrawsPaintedCells(
                R.layout.instrumented_pattern_reachable_vertical_start,
                VERTICAL_VIEWPORT,
                new UndrawableMixedWithTwoValidItems());
        assertRunsLikeTheOracle(
                mActivityRule.getScenario(),
                R.layout.instrumented_pattern_reachable_horizontal_start,
                HORIZONTAL_VIEWPORT,
                new UndrawableMixedWithTwoValidItems(),
                new TwoItemsAdded());
    }

    @Test
    public void
            dynamicMutationAfterAdmission_verticalAndHorizontal_defensiveSnapshotMatchesOriginalAndDraws() {
        assertRunsLikeTheOracle(
                mActivityRule.getScenario(),
                R.layout.instrumented_pattern_reachable_vertical_start,
                VERTICAL_VIEWPORT,
                new MutatedGroupAfterAdmission(),
                new TwoItemsAdded());
        assertDrawsPaintedCells(
                R.layout.instrumented_pattern_reachable_vertical_start,
                VERTICAL_VIEWPORT,
                new MutatedGroupAfterAdmission());
        assertRunsLikeTheOracle(
                mActivityRule.getScenario(),
                R.layout.instrumented_pattern_reachable_horizontal_start,
                HORIZONTAL_VIEWPORT,
                new MutatedGroupAfterAdmission(),
                new TwoItemsAdded());
    }

    @Test
    public void dynamicMutation_realTouchDragAndSnapSettle_settlesCleanlyOnMutatedPatternView() {
        final ParchmentViewHarness<GridPatternView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivityRule.getScenario(),
                        R.layout.instrumented_pattern_reachable_vertical_start,
                        VERTICAL_VIEWPORT.width(),
                        VERTICAL_VIEWPORT.height());
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        harness.apply(new ApplyDefinitions(new TwoItemsAdded(), true));
        harness.apply(new ListenForSelections<>(selections));
        final Context context = ApplicationProvider.getApplicationContext();
        harness.setAdapter(
                new SolidColourAdapter(
                        context,
                        ITEM_COUNT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        CELL_COLOUR));
        harness.settle();

        harness.apply(new ReplaceWithWidePatternThenMutateCallerList());
        harness.settle();
        VERTICAL_VIEWPORT.dragForward(harness, DRAG_STEPS);
        harness.settle();

        final PatternState settled = PatternState.of(harness, selections);
        assertRestsForwardOnStartSnap(settled, VERTICAL_VIEWPORT);
        final PaintedPixels pixels = harness.paint();
        assertTrue(
                "Expected painted cells after dynamic mutation drag (center=0x"
                        + Integer.toHexString(
                                pixels.colourAt(pixels.width() / 2, pixels.height() / 2))
                        + ", children="
                        + settled.children()
                        + ")",
                pixels.countOfColour(CELL_COLOUR) > 0);
    }

    private void assertNoDefinitionMatchesOneByOne(
            final int layoutResource, final Viewport viewport) {
        final PatternState oracle = runOneByOneScenario(layoutResource, viewport, true, false);
        final PatternState fallback = runOneByOneScenario(layoutResource, viewport, false, false);
        assertTrue(oracle.toString(), oracle.children().count() > 0);
        assertSameState(fallback, oracle);
    }

    private void assertNoDefinitionFlingsOntoStartSnapLikeOneByOne(
            final int layoutResource, final Viewport viewport) {
        final PatternState oracle = runOneByOneScenario(layoutResource, viewport, true, true);
        final PatternState fallback = runOneByOneScenario(layoutResource, viewport, false, true);
        assertRestsForwardOnStartSnap(oracle, viewport);
        assertRestsForwardOnStartSnap(fallback, viewport);
    }

    private PatternState runOneByOneScenario(
            final int layoutResource,
            final Viewport viewport,
            final boolean addOneByOne,
            final boolean flingForward) {
        final ParchmentViewHarness<GridPatternView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivityRule.getScenario(),
                        layoutResource,
                        viewport.width(),
                        viewport.height());
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        if (addOneByOne) {
            harness.apply(new AddOneByOne());
        }
        harness.apply(new ListenForSelections<>(selections));
        final Context context = ApplicationProvider.getApplicationContext();
        harness.setAdapter(new ResizableAdapter(context, ITEM_COUNT));
        if (flingForward) {
            viewport.flingForward(harness, FLING_STEPS);
        }
        harness.settle();
        return PatternState.of(harness, selections);
    }

    private void assertDrawsPaintedCells(
            final int layoutResource, final Viewport viewport, final Definitions definitions) {
        final ParchmentViewHarness<GridPatternView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivityRule.getScenario(),
                        layoutResource,
                        viewport.width(),
                        viewport.height());
        harness.apply(new ApplyDefinitions(definitions, viewport.isVertical()));
        final Context context = ApplicationProvider.getApplicationContext();
        harness.setAdapter(
                new SolidColourAdapter(
                        context,
                        ITEM_COUNT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        CELL_COLOUR));
        final LaidOutChildren children = harness.settle();
        assertTrue("Expected laid-out pattern children", children.count() > 0);
        final PaintedPixels pixels = harness.paint();
        assertTrue(
                "Expected Canvas draw to paint pattern cells (center=0x"
                        + Integer.toHexString(
                                pixels.colourAt(pixels.width() / 2, pixels.height() / 2))
                        + ", children="
                        + children
                        + ")",
                pixels.countOfColour(CELL_COLOUR) > 0);
    }

    private static void assertRestsForwardOnStartSnap(
            final PatternState state, final Viewport viewport) {
        final VisibleSurface surface = state.surface();
        final LaidOutChildren children = state.children();
        final int firstVisible = surface.firstVisiblePosition();
        final int indexOfFirst = children.indexOfAdapterPosition(firstVisible);
        assertTrue(state.toString(), firstVisible > FIRST_POSITION);
        assertEquals(state.toString(), START_EDGE, viewport.startOf(children, indexOfFirst));
        assertEquals(state.toString(), firstVisible, state.selectedPosition());
        assertTrue(state.toString(), state.selections().contains(firstVisible));
    }

    private static final class ApplyDefinitions
            implements ParchmentViewHarness.ViewSetup<GridPatternView<BaseAdapter>> {
        private final Definitions mDefinitions;
        private final boolean mVertical;

        ApplyDefinitions(final Definitions definitions, final boolean vertical) {
            mDefinitions = definitions;
            mVertical = vertical;
        }

        @Override
        public void setUp(final GridPatternView<BaseAdapter> view) {
            ParchmentViewHarness.excludeDefaultFocusHighlight(view);
            mDefinitions.defineOn(view, mVertical);
        }
    }

    private static final class AddOneByOne
            implements ParchmentViewHarness.ViewSetup<GridPatternView<BaseAdapter>> {
        @Override
        public void setUp(final GridPatternView<BaseAdapter> view) {
            view.addGridPatternGroupDefinition(Collections.singletonList(ITEM_AT_THE_ORIGIN));
        }
    }

    private static final class ReplaceWithWidePatternThenMutateCallerList
            implements ParchmentViewHarness.ViewSetup<GridPatternView<BaseAdapter>> {
        @Override
        public void setUp(final GridPatternView<BaseAdapter> view) {
            final List<GridPatternItemDefinition> items = new ArrayList<>(oneWideItem(true));
            view.clear();
            view.addGridPatternGroupDefinition(items);
            items.clear();
        }
    }

    private static final class TwoItemsAdded implements Definitions {
        @Override
        public void defineOn(final GridPatternView<BaseAdapter> view, final boolean isVertical) {
            layoutManagerOf(view)
                    .addGridPatternGroupDefinition(group(isVertical, twoOneByOnes(isVertical)));
        }
    }

    private static final class TwoItemsSet implements Definitions {
        @Override
        public void defineOn(final GridPatternView<BaseAdapter> view, final boolean isVertical) {
            layoutManagerOf(view)
                    .setGridPatternGroupDefinitions(
                            Collections.singletonList(group(isVertical, twoOneByOnes(isVertical))));
        }
    }

    private static final class EmptyGroupAdded implements Definitions {
        @Override
        public void defineOn(final GridPatternView<BaseAdapter> view, final boolean isVertical) {
            layoutManagerOf(view).addGridPatternGroupDefinition(group(isVertical, noItems()));
        }
    }

    private static final class UndrawableMixedWithTwoValidItems implements Definitions {
        @Override
        public void defineOn(final GridPatternView<BaseAdapter> view, final boolean isVertical) {
            final List<GridPatternItemDefinition> items = new ArrayList<>();
            items.add(ITEM_AT_THE_ORIGIN);
            items.addAll(everyUndrawableItem());
            items.add(secondOneByOneAcrossTheBreadth(isVertical));
            layoutManagerOf(view).addGridPatternGroupDefinition(group(isVertical, items));
        }
    }

    private static final class MutatedGroupAfterAdmission implements Definitions {
        @Override
        public void defineOn(final GridPatternView<BaseAdapter> view, final boolean isVertical) {
            final List<GridPatternItemDefinition> items = new ArrayList<>(twoOneByOnes(isVertical));
            final GridPatternGroupDefinition definition = group(isVertical, items);
            layoutManagerOf(view).addGridPatternGroupDefinition(definition);
            items.clear();
        }
    }
}
