// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.Arrays;
import java.util.Collections;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.LaidOutChildren;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.harness.ParchmentViewHarness.ViewSetup;
import mobi.parchment.harness.PositionRecordingAdapter;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class RepeatedPatternInstrumentedTest {
    private static final int COUNT = 31;
    private static final int LEFT = 7;
    private static final int RIGHT = 11;
    private static final int GAP = 4;
    private static final int PITCH = 36;
    private static final int HEIGHT = 6 * PITCH - GAP;
    private static final int WIDTH = LEFT + HEIGHT + RIGHT;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void visibleOneFiveFivePatternResizesAndEndsWithOnlyThreeLabelsInItsLastGroup() {
        final ParchmentViewHarness<GridPatternView<BaseAdapter>> host =
                ParchmentViewHarness.attach(
                        mActivity.getScenario(),
                        R.layout.instrumented_chapter_pattern_vertical,
                        WIDTH - 1,
                        HEIGHT);
        final int fill = ViewGroup.LayoutParams.MATCH_PARENT;
        final PositionRecordingAdapter labels =
                new PositionRecordingAdapter(host.view().getContext(), COUNT, fill, fill);
        host.apply(new MixedGroups());
        host.setAdapter(labels);
        host.apply(new ScrollToOffset(10 * (PITCH - 1)));
        assertRepeatedTile(host, 7, PITCH - 1, 0);

        host.apply(new Widen());
        assertRepeatedTile(host, 7, PITCH, 0);
        host.apply(new ScrollToOffset(26 * PITCH + 11));
        assertRepeatedTile(host, 18, PITCH, -11);
        host.apply(new ScrollToOffset(42 * PITCH));
        assertRepeatedTile(host, 29, PITCH, 0);
        final LaidOutChildren last = host.children();
        assertEquals(3, last.count());
        assertEquals(1, last.occurrencesOfAdapterPosition(28));
        assertEquals(HEIGHT, last.bottom(last.indexOfAdapterPosition(30)));
        host.apply(new ScrollToOffset(0));
        host.apply(new CheckLabels());
        assertEquals(0, host.children().topOfAdapterPosition(0));
        assertEquals(0, labels.lowestRequestedPosition());
        assertEquals(COUNT - 1, labels.highestRequestedPosition());
    }

    private static void assertRepeatedTile(
            final ParchmentViewHarness<GridPatternView<BaseAdapter>> host,
            final int position,
            final int pitch,
            final int top) {
        host.apply(new CheckLabels());
        final LaidOutChildren window = host.children();
        assertEquals(1, window.occurrencesOfAdapterPosition(position));
        final int index = window.indexOfAdapterPosition(position);
        assertEquals(LEFT + 2 * pitch, window.left(index));
        assertEquals(top, window.top(index));
        assertEquals(4 * pitch - GAP, window.width(index));
        assertEquals(4 * pitch - GAP, window.height(index));
    }

    private static final class MixedGroups implements ViewSetup<GridPatternView<BaseAdapter>> {
        @Override
        public void setUp(final GridPatternView<BaseAdapter> grid) {
            grid.setPadding(LEFT, 0, RIGHT, 0);
            grid.setItemViewCacheSize(0);
            grid.setItemPrefetchEnabled(false);
            grid.addGridPatternGroupDefinition(
                    Collections.singletonList(new GridPatternItemDefinition(0, 0, 4, 6)));
            grid.addGridPatternGroupDefinition(
                    Arrays.asList(
                            new GridPatternItemDefinition(0, 0, 2, 2),
                            new GridPatternItemDefinition(0, 2, 2, 2),
                            new GridPatternItemDefinition(0, 4, 3, 2),
                            new GridPatternItemDefinition(2, 0, 4, 4),
                            new GridPatternItemDefinition(3, 4, 3, 2)));
            grid.addGridPatternGroupDefinition(
                    Arrays.asList(
                            new GridPatternItemDefinition(0, 0, 3, 2),
                            new GridPatternItemDefinition(0, 2, 4, 4),
                            new GridPatternItemDefinition(3, 0, 3, 2),
                            new GridPatternItemDefinition(4, 2, 2, 2),
                            new GridPatternItemDefinition(4, 4, 2, 2)));
        }
    }

    private static final class Widen implements ViewSetup<GridPatternView<BaseAdapter>> {
        @Override
        public void setUp(final GridPatternView<BaseAdapter> grid) {
            grid.getLayoutParams().width = WIDTH;
            grid.requestLayout();
        }
    }

    private static final class ScrollToOffset implements ViewSetup<GridPatternView<BaseAdapter>> {
        private final int mTarget;

        ScrollToOffset(final int target) {
            mTarget = target;
        }

        @Override
        public void setUp(final GridPatternView<BaseAdapter> grid) {
            final long before = grid.getScrollOffsetPixels();
            assertTrue(before >= 0 && before <= 42 * PITCH);
            final int distance = mTarget - (int) before;
            assertEquals(distance, grid.scrollByPixels(distance));
            assertEquals(mTarget, grid.getScrollOffsetPixels());
        }
    }

    private static final class CheckLabels implements ViewSetup<GridPatternView<BaseAdapter>> {
        @Override
        public void setUp(final GridPatternView<BaseAdapter> grid) {
            for (int index = 0; index < grid.getChildCount(); index++) {
                final TextView label = (TextView) grid.getChildAt(index);
                final int position = grid.getPositionForView(label);
                assertTrue(position >= 0 && position < COUNT);
                assertEquals(Integer.toString(position), label.getText().toString());
            }
        }
    }
}
