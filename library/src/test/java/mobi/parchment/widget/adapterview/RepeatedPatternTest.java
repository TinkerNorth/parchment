// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class RepeatedPatternTest {
    private static final int COUNT = 31;
    private static final int HEIGHT = 194;
    private static final int LEFT = 7;
    private static final int TOP = 3;
    private static final int RIGHT = 11;
    private static final int BOTTOM = 5;
    private static final int GAP = 8;
    private static final int COLUMNS = 6;
    private static final int ROWS_PER_CYCLE = 16;
    private static final int[] GROUP = {0, 1, 1, 1, 1, 1, 2, 2, 2, 2, 2};
    private static final int[] FIRST_ROW = {0, 4, 10};
    private static final List<GridPatternItemDefinition> CYCLE =
            Arrays.asList(
                    tile(0, 0, 6, 4),
                    tile(0, 0, 2, 2),
                    tile(2, 0, 2, 2),
                    tile(4, 0, 2, 3),
                    tile(0, 2, 4, 4),
                    tile(4, 3, 2, 3),
                    tile(0, 0, 2, 3),
                    tile(2, 0, 4, 4),
                    tile(0, 3, 2, 3),
                    tile(2, 4, 2, 2),
                    tile(4, 4, 2, 2));

    private static GridPatternItemDefinition tile(
            final int x, final int y, final int width, final int height) {
        return new GridPatternItemDefinition(y, x, height, width);
    }

    @Test
    public void threeCyclesOfOneFiveFiveKeepTheLastThreeTilesAtEitherSideOfAUnitBoundary() {
        final int boundary = LEFT + RIGHT + COLUMNS * 32 + (COLUMNS - 1) * GAP;
        verifyRoundTrip(boundary - 1);
        verifyRoundTrip(boundary);
    }

    private static void verifyRoundTrip(final int width) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final View inflated = View.inflate(activity, R.layout.sticky_pattern_vertical, null);
        final GridPatternView<BaseAdapter> grid = inflated.findViewById(R.id.sticky_pattern);
        grid.setPadding(LEFT, TOP, RIGHT, BOTTOM);
        grid.addGridPatternGroupDefinition(CYCLE.subList(0, 1));
        grid.addGridPatternGroupDefinition(CYCLE.subList(1, 6));
        grid.addGridPatternGroupDefinition(CYCLE.subList(6, 11));
        grid.setAdapter(new Labels());
        activity.setContentView(grid, new FrameLayout.LayoutParams(width, HEIGHT));
        ProfileViews.layoutExact(grid, width, HEIGHT);
        final AbstractAdapterView<?, ?> host = grid;
        final GridPatternLayoutManager layout = (GridPatternLayoutManager) host.sceneLayout();
        for (int position = 0; position < COUNT; position++) {
            final int cell = 3 * (position / CYCLE.size()) + GROUP[position % CYCLE.size()];
            assertThat(layout.getCellPosition(position)).isEqualTo(cell);
        }
        final int unit = (width - LEFT - RIGHT - (COLUMNS - 1) * GAP) / COLUMNS;
        final int pitch = unit + GAP;
        final int end = 3 * ROWS_PER_CYCLE * pitch - GAP - (HEIGHT - TOP - BOTTOM);
        final BitSet visited = new BitSet();
        int offset = 0;
        checkWindow(grid, pitch, offset, visited);
        while (offset < end) {
            final int delta = Math.min(113, end - offset);
            assertThat(grid.scrollByPixels(delta)).isEqualTo(delta);
            offset += delta;
            checkWindow(grid, pitch, offset, visited);
        }
        assertThat(visited.cardinality()).isEqualTo(COUNT);
        assertThat(grid.getLastVisiblePosition()).isEqualTo(COUNT - 1);
        assertThat(grid.scrollByPixels(1)).isZero();
        assertThat(grid.scrollByPixels(-end)).isEqualTo(-end);
        checkWindow(grid, pitch, 0, visited);
    }

    private static void checkWindow(
            final GridPatternView<BaseAdapter> grid,
            final int pitch,
            final int offset,
            final BitSet visited) {
        assertThat(grid.getScrollOffsetPixels()).isEqualTo(offset);
        final BitSet attached = new BitSet();
        for (int index = 0; index < grid.getChildCount(); index++) {
            final View child = grid.getChildAt(index);
            final int position = grid.getPositionForView(child);
            assertThat(position).isBetween(0, COUNT - 1);
            assertThat(child.getTag()).isEqualTo(position);
            assertThat(attached.get(position)).isFalse();
            attached.set(position);
            final Rect actual = new Rect();
            child.getHitRect(actual);
            assertThat(actual)
                    .as("tile %d at offset %d", position, offset)
                    .isEqualTo(bounds(position, pitch, offset));
        }
        for (int position = 0; position < COUNT; position++) {
            final Rect expected = bounds(position, pitch, offset);
            if (expected.bottom <= TOP || expected.top >= HEIGHT - BOTTOM) continue;
            assertThat(attached.get(position))
                    .as("visible tile %d at offset %d", position, offset)
                    .isTrue();
            visited.set(position);
        }
    }

    private static Rect bounds(final int position, final int pitch, final int offset) {
        final int slot = position % CYCLE.size();
        final GridPatternItemDefinition tile = CYCLE.get(slot);
        final int cycleTop = (position / CYCLE.size()) * ROWS_PER_CYCLE;
        final int row = cycleTop + FIRST_ROW[GROUP[slot]] + tile.getTop();
        final int top = TOP + row * pitch - offset;
        final int left = LEFT + tile.getLeft() * pitch;
        return new Rect(
                left,
                top,
                left + tile.getWidth() * pitch - GAP,
                top + tile.getHeight() * pitch - GAP);
    }

    private static final class Labels extends BaseAdapter {
        @Override
        public int getCount() {
            return COUNT;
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
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            assertThat(position).isBetween(0, COUNT - 1);
            final View label = reusable == null ? new View(parent.getContext()) : reusable;
            label.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));
            label.setTag(position);
            return label;
        }
    }
}
