// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.LaidOutChildren;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PixelScrollInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void signedPixelPlacementAndConsumptionMatchBothPhysicalAxes() {
        checkAxis(true);
        checkAxis(false);
    }

    @Test
    public void stoppingMidDragKeepsTheDrawnViewportDespiteFurtherMovesAndRelease() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness = open(true);
        final StopDrag stop = new StopDrag();
        harness.dragAndRelease(200, 275, 200, 48, 12, stop);
        final LaidOutChildren settled = harness.settle();
        assertTrue(stop.mOffset > 0);
        final int first = settled.lowestAdapterPosition();
        assertEquals(stop.mOffset, 100L * first + 50 - settled.topOfAdapterPosition(first));
    }

    private void checkAxis(final boolean vertical) {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness = open(vertical);
        final int position = 41_000_000;
        harness.apply(new Place(position));
        final LaidOutChildren laidOut = harness.children();
        final int index = laidOut.indexOfAdapterPosition(position);
        final int padding = vertical ? 50 : 0;
        assertEquals(padding - 13, vertical ? laidOut.top(index) : laidOut.left(index));
        harness.apply(new Nudge());
        final LaidOutChildren moved = harness.children();
        final int movedIndex = moved.indexOfAdapterPosition(position);
        assertEquals(padding - 32, vertical ? moved.top(movedIndex) : moved.left(movedIndex));
    }

    private ParchmentViewHarness<ListView<BaseAdapter>> open(final boolean vertical) {
        final int layout =
                vertical
                        ? R.layout.instrumented_surface_padded_list
                        : R.layout.instrumented_orientation_horizontal;
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(mActivity.getScenario(), layout, 420, 320);
        harness.setAdapter(new IndexedRows());
        return harness;
    }

    private static final class IndexedRows extends BaseAdapter implements FixedItemExtentProvider {
        @Override
        public int getCount() {
            return 50_000_000;
        }

        @Override
        public Integer getItem(final int p) {
            return p;
        }

        @Override
        public long getItemId(final int p) {
            return p;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup host, final boolean vertical) {
            return 100;
        }

        @Override
        public View getView(final int p, final View convert, final ViewGroup host) {
            if (convert != null) return convert;
            final View view = new View(host.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            return view;
        }
    }

    private static final class Place
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final int mPosition;

        Place(final int position) {
            mPosition = position;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            view.scrollToPositionWithOffset(mPosition, -13);
        }
    }

    private static final class Nudge
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            assertEquals(4_100_000_013L, view.getScrollOffsetPixels());
            assertEquals(19, view.scrollByPixels(19));
            assertEquals(4_100_000_032L, view.getScrollOffsetPixels());
        }
    }

    private static final class StopDrag
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private long mOffset;

        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            mOffset = view.getScrollOffsetPixels();
            view.stopScroll();
            assertEquals(ScrollState.idle, view.getScrollItemState().getScrollState());
            assertEquals(mOffset, view.getScrollOffsetPixels());
        }
    }
}
