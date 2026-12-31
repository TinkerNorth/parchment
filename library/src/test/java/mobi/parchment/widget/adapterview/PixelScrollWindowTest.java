// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import java.util.Arrays;
import java.util.Random;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AdapterViewSurfaceTest.SurfaceGridPatternView;
import mobi.parchment.widget.adapterview.AdapterViewSurfaceTest.SurfaceGridView;
import mobi.parchment.widget.adapterview.AdapterViewSurfaceTest.SurfaceListView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PixelScrollWindowTest {
    private static final int VIEWPORT = 200;
    private static final int EXTENT = 100;
    private static final int[] BOUNDARIES = {0, 200, -200, 199, -199, 201, -201, 1, -1, 320, -320};
    private static final int MOVES = 300;
    private static final long SEED = 781567L;
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();

    @Test
    public void paddedTwoLaneGridsConsumeTheDrawnDistanceForEveryReverseAndStackCombination() {
        for (final boolean reverse : new boolean[] {false, true}) {
            for (final boolean stack : new boolean[] {false, true}) {
                final SurfaceGridView grid =
                        (SurfaceGridView) View.inflate(mActivity, R.layout.surface_grid_view, null);
                final Rows rows = new Rows(false);
                grid.setAdapter(rows);
                grid.setReverseLayout(reverse);
                grid.setStackFromEnd(stack);
                grid.setPadding(13, 7, 29, 9);
                verify(grid, rows, reverse, "grid reverse=" + reverse + " stack=" + stack);
            }
        }
    }

    @Test
    public void patternedPairsConsumeTheDrawnDistanceAcrossPrepends() {
        final SurfaceGridPatternView grid =
                (SurfaceGridPatternView)
                        View.inflate(mActivity, R.layout.surface_grid_pattern_view, null);
        grid.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(1, 0, 1, 1)));
        final Rows rows = new Rows(false);
        grid.setAdapter(rows);
        verify(grid, rows, false, "pattern");
    }

    @Test
    public void paddedAndSnappedListsConsumeTheDrawnDistanceInBothDirectionsAcrossPrepends() {
        final int[] layouts = {
            R.layout.surface_vertical_padded_list_view,
            R.layout.settle_list_center,
            R.layout.settle_list_start,
            R.layout.settle_list_end
        };
        for (final int resource : layouts) {
            for (final boolean reverse : new boolean[] {false, true}) {
                final View inflated = View.inflate(mActivity, resource, null);
                final ListView<BaseAdapter> list =
                        inflated instanceof SurfaceListView surface
                                ? surface
                                : (SettleListView) inflated;
                final Rows rows = new Rows(true);
                list.setAdapter(rows);
                list.setReverseLayout(reverse);
                list.setStackFromEnd(reverse);
                final String name = mActivity.getResources().getResourceEntryName(resource);
                verify(list, rows, reverse, name + " reverse=" + reverse);
            }
        }
    }

    private void verify(
            final AbstractAdapterView<?, ?> host,
            final Rows rows,
            final boolean reverse,
            final String configuration) {
        mActivity.setContentView(host);
        ProfileViews.layoutExact(host, VIEWPORT, VIEWPORT);
        final Random random = new Random(SEED);
        boolean forwardRetained = false;
        boolean backwardRetained = false;
        for (int step = 0; step < MOVES; step++) {
            if (step % 60 == 58) {
                rows.prependPair();
                ProfileViews.layoutExact(host, VIEWPORT, VIEWPORT);
            }
            final int index = step % 49;
            final int delta =
                    index < BOUNDARIES.length ? BOUNDARIES[index] : random.nextInt(420) - 210;
            final String sample = configuration + " step=" + step + " delta=" + delta;
            final long before = host.getScrollOffsetPixels();
            final View row = host.getChildAt(host.getChildCount() / 2);
            assertNotNull(sample, row);
            final long id = (long) row.getTag();
            final int start = rows.coordinate(row);
            final int gridStart = rows.gridOffset(host, reverse);
            final int consumed = host.scrollByPixels(delta);
            final long after = host.getScrollOffsetPixels();
            assertTrue(sample, consumed >= Math.min(delta, 0) && consumed <= Math.max(delta, 0));
            if (host instanceof SurfaceGridView) {
                assertEquals(sample, rows.gridOffset(host, reverse) - gridStart, consumed);
            } else {
                assertTrue(sample, before != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET);
                assertTrue(sample, after != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET);
            }
            if (before != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET
                    && after != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
                assertEquals(sample, after - before, consumed);
            }
            if (host.indexOfChild(row) >= 0 && id == (long) row.getTag()) {
                assertEquals(sample, rows.getItemId(host.getPositionForView(row)), id);
                assertEquals(sample, start - rows.coordinate(row), consumed);
                if (rows.mCount > Rows.INITIAL_COUNT) {
                    forwardRetained |= consumed > 0;
                    backwardRetained |= consumed < 0;
                }
            }
        }
        assertTrue(
                configuration + " retained a row while moving forward after prepend",
                forwardRetained);
        assertTrue(
                configuration + " retained a row while moving back after prepend",
                backwardRetained);
    }

    private static final class Rows extends IncrementalAdapter implements ItemExtentProvider {
        private static final int INITIAL_COUNT = 99;
        private static final long END_ID = 2_000_000L;
        private final boolean mVertical;
        private int mCount = INITIAL_COUNT;

        Rows(final boolean vertical) {
            mVertical = vertical;
        }

        void prependPair() {
            mCount += 2;
            notifyItemRangeInserted(0, 2);
        }

        int coordinate(final View row) {
            return mVertical ? row.getTop() : row.getLeft();
        }

        // A grid can lack an absolute offset even when a jump replaces every child.
        int gridOffset(final AbstractAdapterView<?, ?> host, final boolean reverse) {
            if (!(host instanceof SurfaceGridView)) return 0;
            final View tile = host.getChildAt(0);
            final long id = (long) tile.getTag();
            final int position = (int) (id - END_ID + mCount);
            final int distance = position / 2 * EXTENT;
            return (reverse ? -distance : distance) - tile.getLeft();
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            return END_ID + position - mCount;
        }

        @Override
        public Object getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            return EXTENT;
        }

        @Override
        public long getItemExtentGeneration() {
            return mCount;
        }

        @Override
        public long getItemExtentPrefix(
                final int end, final ViewGroup viewport, final boolean vertical) {
            return mVertical ? (long) EXTENT * end : -1L;
        }

        @Override
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            final View item = reusable == null ? new View(parent.getContext()) : reusable;
            item.setTag(getItemId(position));
            item.setLayoutParams(
                    new ViewGroup.LayoutParams(mVertical ? 48 : EXTENT, mVertical ? EXTENT : 48));
            return item;
        }
    }
}
