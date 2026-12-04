// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.content.res.XmlResourceParser;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class SpanGridLayoutManagerTest {
    @Test
    public void fixedAndAdaptiveGridsPackHeadersFeaturesAndTrailingItemsInBothOrientations()
            throws Exception {
        for (final boolean vertical : new boolean[] {true, false}) {
            for (final boolean adaptive : new boolean[] {true, false}) {
                final GridView<BaseAdapter> grid = grid(vertical);
                final int gap = vertical ? 12 : 10;
                grid.setAdapter(new Cards(7, vertical, ViewGroup.LayoutParams.MATCH_PARENT));
                grid.setSpanSizeLookup(new Gallery());
                if (adaptive) grid.setMinLaneSize(100);
                for (int lanes = 1; lanes <= 3; lanes++) {
                    if (!adaptive) grid.setFixedLaneCount(lanes);
                    final int width = 100 * lanes + gap * (lanes - 1);
                    layout(grid, vertical, width + 18);
                    assertThat(grid.getResolvedLaneCount()).isEqualTo(lanes);
                    final int step = 36 + gap;
                    final int feature = Math.min(2, lanes);
                    final int origin = sizeStart(card(grid, 0), vertical);
                    assertCard(grid, 0, vertical, 7, width, origin);
                    assertCard(
                            grid,
                            1,
                            vertical,
                            7,
                            feature * 100 + (feature - 1) * gap,
                            origin + step);
                    final int ordinaryBand = lanes == 3 ? 1 : 2;
                    final int ordinaryLane = lanes == 3 ? 2 : 0;
                    assertCard(
                            grid,
                            2,
                            vertical,
                            7 + ordinaryLane * (100 + gap),
                            100,
                            origin + ordinaryBand * step);
                    final int partial = sizeStart(card(grid, 4), vertical);
                    assertCard(grid, 5, vertical, 7, width, partial + step);
                    assertCard(grid, 6, vertical, 7, 100, partial + 2 * step);
                }
            }
        }
    }

    @Test
    public void fixedAndWrappingCardsUseGravityInsideTheirOwnReservedSlots() throws Exception {
        final GridView<BaseAdapter> grid = grid(true);
        grid.setFixedLaneCount(3);
        grid.setSpanSizeLookup(new Gallery());
        for (final int breadth : new int[] {40, ViewGroup.LayoutParams.WRAP_CONTENT}) {
            grid.setAdapter(new Cards(7, true, breadth));
            layout(grid, true, 342);
            assertThat(card(grid, 1).getWidth()).isEqualTo(40);
            assertThat(card(grid, 1).getLeft()).isEqualTo(93);
            assertThat(card(grid, 2).getLeft()).isEqualTo(261);
        }

        final GridView<BaseAdapter> horizontal = grid(false);
        horizontal.setFixedLaneCount(3);
        horizontal.setSpanSizeLookup(new Gallery());
        horizontal.setAdapter(new Cards(7, false, 40));
        layout(horizontal, false, 338);
        assertThat(card(horizontal, 1).getTop()).isEqualTo(7);
        assertThat(card(horizontal, 2).getTop()).isEqualTo(227);
    }

    @Test
    public void remainderPixelsStayInsidePaddingAndClearingLookupRestoresUniformBands()
            throws Exception {
        final GridView<BaseAdapter> grid = grid(true);
        grid.setFixedLaneCount(3);
        grid.setAdapter(new Cards(7, true, ViewGroup.LayoutParams.MATCH_PARENT));
        grid.setSpanSizeLookup(new Gallery());
        layout(grid, true, 344);
        assertThat(card(grid, 0).getLeft()).isEqualTo(7);
        assertThat(card(grid, 0).getRight()).isEqualTo(333);
        assertThat(card(grid, 1).getRight() + 12).isEqualTo(card(grid, 2).getLeft());
        assertThat(card(grid, 2).getRight()).isEqualTo(333);
        grid.setSpanSizeLookup(null);
        layout(grid, true, 344);
        assertThat(card(grid, 0).getWidth()).isEqualTo(100);
        assertThat(card(grid, 2).getTop()).isEqualTo(card(grid, 0).getTop());
    }

    @Test
    public void anOutOfRangeSeekUsesTheLastExistingBandWithoutReadingPastTheAdapter()
            throws Exception {
        final GridView<BaseAdapter> grid = grid(true);
        final Gallery spans = new Gallery();
        grid.setFixedLaneCount(3);
        grid.setSpanSizeLookup(spans);
        grid.setAdapter(new Cards(7, true, ViewGroup.LayoutParams.MATCH_PARENT));
        layout(grid, true, 342);
        final LayoutManager<?> manager = grid.sceneLayout();
        final int lastBand = manager.getCellPosition(6);
        final int reads = spans.mReads;
        assertThat(manager.getCellPosition(25)).isEqualTo(lastBand);
        assertThat(manager.getCellPosition(-1)).isZero();
        assertThat(spans.mReads).isEqualTo(reads);
    }

    @Test
    public void millionItemGridMeasuresMetadataAndBindingsSeparatelyForColdAndWarmJumps()
            throws Exception {
        final GridView<BaseAdapter> grid = fromXml(R.layout.settle_grid_start_within_content);
        grid.setFixedLaneCount(3);
        final Cards cards = new Cards(1_000_000, true, ViewGroup.LayoutParams.MATCH_PARENT);
        final Gallery lookup = new Gallery();
        grid.setAdapter(cards);
        grid.setSpanSizeLookup(lookup);
        layout(grid, true, 318);
        assertThat(lookup.mReads).isBetween(1, 100);
        assertThat(cards.mBindings).isBetween(1, 100);
        final int initialBindings = cards.mBindings;
        grid.setSelection(800_000);
        layout(grid, true, 318);
        assertThat(grid.getFirstVisiblePosition()).isBetween(799_998, 800_000);
        assertThat(lookup.mReads).isBetween(800_001, 800_100);
        assertThat(cards.mBindings - initialBindings).isBetween(1, 100);
        final int filledReads = lookup.mReads;
        final int filledBindings = cards.mBindings;
        grid.setSelection(300_000);
        layout(grid, true, 318);
        grid.setSelection(800_000);
        layout(grid, true, 318);
        assertThat(lookup.mReads).isEqualTo(filledReads);
        assertThat(cards.mBindings - filledBindings).isBetween(1, 200);
    }

    @Test
    public void movingFocusAcrossAndDownTheVisibleLanesReadsOnlyTheVisiblePrefix()
            throws Exception {
        final GridView<BaseAdapter> grid = grid(true);
        final Gallery spans = new Gallery();
        grid.setFixedLaneCount(3);
        grid.setSpanSizeLookup(spans);
        grid.setAdapter(new Cards(1_000_000, true, ViewGroup.LayoutParams.MATCH_PARENT));
        layout(grid, true, 342);
        grid.setSelection(1);
        layout(grid, true, 342);
        assertThat(spans.mReads).isLessThan(100);

        grid.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertThat(grid.getSelectedItemPosition()).isEqualTo(2);
        grid.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN));
        assertThat(grid.getSelectedItemPosition()).isEqualTo(4);
        assertThat(spans.mReads).isLessThan(100);
    }

    @Test
    public void changeAtDistantPositionRetainsSpanMetadataBeforeTheUpdate() throws Exception {
        final GridView<BaseAdapter> grid = fromXml(R.layout.settle_grid_start_within_content);
        grid.setFixedLaneCount(3);
        final Cards cards = new Cards(1_000_000, true, ViewGroup.LayoutParams.MATCH_PARENT);
        final Gallery lookup = new Gallery();
        grid.setAdapter(cards);
        grid.setSpanSizeLookup(lookup);
        layout(grid, true, 318);
        grid.setSelection(800_000);
        layout(grid, true, 318);
        final int reads = lookup.mReads;
        lookup.mChangedPosition = 799_990;
        cards.notifyItemRangeChanged(799_990, 1, null);
        layout(grid, true, 318);
        assertThat(lookup.mReads - reads).isBetween(1, 100);
    }

    @Test
    public void atMostSparseBandReservesOfferedSlotsAndPositionsSmallChildrenWithGravity()
            throws Exception {
        final GridView<BaseAdapter> centered = grid(true);
        centered.setFixedLaneCount(3);
        centered.setSpanSizeLookup(new FeatureOnly());
        centered.setAdapter(new Cards(1, true, 40));
        final int offer = View.MeasureSpec.makeMeasureSpec(342, View.MeasureSpec.AT_MOST);
        final int exact = View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY);
        centered.measure(offer, exact);
        centered.layout(0, 0, centered.getMeasuredWidth(), 400);
        assertThat(centered.getMeasuredWidth()).isEqualTo(230);
        assertThat(card(centered, 0).getLeft()).isEqualTo(93);
        centered.setAdapter(new Cards(1, true, ViewGroup.LayoutParams.MATCH_PARENT));
        centered.measure(offer, exact);
        centered.layout(0, 0, centered.getMeasuredWidth(), 400);
        assertThat(card(centered, 0).getWidth()).isEqualTo(212);
        final GridView<BaseAdapter> bottom = fromXml(R.layout.attribute_parsing_grid_view);
        bottom.setFixedLaneCount(3);
        bottom.setSpanSizeLookup(new FeatureOnly());
        bottom.setAdapter(new Cards(1, false, ViewGroup.LayoutParams.WRAP_CONTENT));
        bottom.measure(exact, View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.AT_MOST));
        bottom.layout(0, 0, 400, bottom.getMeasuredHeight());
        assertThat(bottom.getMeasuredHeight()).isEqualTo(200);
        assertThat(card(bottom, 0).getTop()).isEqualTo(160);
        assertThat(card(bottom, 0).getBottom()).isEqualTo(200);
    }

    @Test
    public void unboundedCrossAxisDerivesLanesFromIntrinsicSizeAndSpan() throws Exception {
        final GridView<BaseAdapter> grid = grid(true);
        grid.setFixedLaneCount(3);
        grid.setSpanSizeLookup(new FeatureOnly());
        grid.setAdapter(new Cards(1, true, ViewGroup.LayoutParams.WRAP_CONTENT));
        grid.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        grid.layout(0, 0, grid.getMeasuredWidth(), 400);
        assertThat(grid.getMeasuredWidth()).isEqualTo(84);
        assertThat(card(grid, 0).getWidth()).isEqualTo(40);
        assertThat(card(grid, 0).getLeft()).isEqualTo(7);
    }

    @Test
    public void newlyInstalledPolicyUsesThePendingLaneCountOnALaidOutGrid() throws Exception {
        final GridView<BaseAdapter> grid = grid(true);
        grid.setFixedLaneCount(1);
        grid.setAdapter(new Cards(7, true, ViewGroup.LayoutParams.MATCH_PARENT));
        layout(grid, true, 342);
        grid.setSpanSizeLookup(new FeatureOnly());
        grid.setFixedLaneCount(3);
        layout(grid, true, 342);
        assertThat(card(grid, 0).getWidth()).isEqualTo(212);
    }

    @Test
    public void movingAHeadingRecomputesFromTheEarlierOfItsSourceAndDestination() throws Exception {
        final GridView<BaseAdapter> grid = grid(true);
        grid.setFixedLaneCount(3);
        final Cards cards = new Cards(8, true, ViewGroup.LayoutParams.MATCH_PARENT);
        final MovableHeading lookup = new MovableHeading();
        grid.setAdapter(cards);
        grid.setSpanSizeLookup(lookup);
        layout(grid, true, 342);
        assertThat(card(grid, 5).getWidth()).isEqualTo(324);
        lookup.mHeading = 1;
        cards.notifyItemRangeMoved(5, 1, 1);
        layout(grid, true, 342);
        assertThat(card(grid, 1).getWidth()).isEqualTo(324);
        assertThat(card(grid, 5).getWidth()).isEqualTo(100);
        lookup.mHeading = 6;
        cards.notifyItemRangeMoved(1, 6, 1);
        layout(grid, true, 342);
        assertThat(card(grid, 1).getWidth()).isEqualTo(100);
        assertThat(card(grid, 6).getWidth()).isEqualTo(324);
    }

    @Test
    public void oversizedNextItemLeavesTheEarlierOpeningEmptyEvenWhenALaterCardFits()
            throws Exception {
        final GridView<BaseAdapter> grid = grid(true);
        grid.setFixedLaneCount(3);
        grid.setSpanSizeLookup(new ItemSpans(1, 1, 2, 3, 1));
        grid.setAdapter(new Cards(5, true, ViewGroup.LayoutParams.MATCH_PARENT));
        layout(grid, true, 342);
        final int start = card(grid, 0).getTop();
        assertCard(grid, 1, true, 119, 100, start);
        assertCard(grid, 2, true, 7, 212, start + 48);
        assertCard(grid, 3, true, 7, 324, start + 96);
        assertCard(grid, 4, true, 7, 100, start + 144);
    }

    @Test
    public void fixedGridIncludesTheNegativeInteriorGapOnceAndOverlapsTheNextLane()
            throws Exception {
        final GridView<BaseAdapter> grid = fromXml(R.layout.adaptive_grid_overlap);
        grid.setFixedLaneCount(3);
        grid.setSpanSizeLookup(new ItemSpans(2, 1, 3));
        grid.setAdapter(new Cards(3, true, ViewGroup.LayoutParams.MATCH_PARENT));
        layout(grid, true, 280);
        final int start = card(grid, 0).getTop();
        assertCard(grid, 0, true, 0, 190, start);
        assertCard(grid, 1, true, 180, 100, start);
        assertCard(grid, 2, true, 0, 280, start + 26);
    }

    @Test
    public void circularGridWrapsMixedBandsAndPassesOnlyAdapterPositionsToLookup()
            throws Exception {
        final GridView<BaseAdapter> grid = fromXml(R.layout.adaptive_grid_circular);
        grid.setFixedLaneCount(3);
        grid.setSpanSizeLookup(new ItemSpans(3, 2, 1, 2, 2, 1, 3, 1));
        grid.setAdapter(new Cards(8, false, ViewGroup.LayoutParams.MATCH_PARENT));
        layout(grid, false, 300);
        grid.setSelection(-1);
        layout(grid, false, 300);
        assertThat(grid.getSelectedItemPosition()).isEqualTo(7);
        assertThat(card(grid, 7).getHeight()).isEqualTo(100);
        assertThat(card(grid, 0).getHeight()).isEqualTo(300);
        grid.setSelection(9);
        layout(grid, false, 300);
        assertThat(grid.getSelectedItemPosition()).isEqualTo(1);
        assertThat(card(grid, 1).getHeight()).isEqualTo(200);
        assertThat(card(grid, 2).getLeft()).isEqualTo(card(grid, 1).getLeft());
    }

    private static final class ItemSpans implements GridSpanSizeLookup {
        private final int[] mSpans;

        private ItemSpans(final int... spans) {
            mSpans = spans;
        }

        @Override
        public int getSpanSize(final int position, final int laneCount) {
            return mSpans[position];
        }
    }

    private static final class MovableHeading implements GridSpanSizeLookup {
        private int mHeading = 5;

        @Override
        public int getSpanSize(final int position, final int laneCount) {
            return position == mHeading ? laneCount : 1;
        }
    }

    private static final class FeatureOnly implements GridSpanSizeLookup {
        @Override
        public int getSpanSize(final int position, final int laneCount) {
            return 2;
        }
    }

    private static void assertCard(
            final GridView<?> grid,
            final int position,
            final boolean vertical,
            final int laneStart,
            final int breadth,
            final int bandStart) {
        final View view = card(grid, position);
        assertThat(vertical ? view.getLeft() : view.getTop()).isEqualTo(laneStart);
        assertThat(vertical ? view.getWidth() : view.getHeight()).isEqualTo(breadth);
        assertThat(sizeStart(view, vertical)).isEqualTo(bandStart);
    }

    private static int sizeStart(final View view, final boolean vertical) {
        return vertical ? view.getTop() : view.getLeft();
    }

    private static GridView<BaseAdapter> grid(final boolean vertical) throws Exception {
        final GridView<BaseAdapter> grid =
                fromXml(vertical ? R.layout.adaptive_grid : R.layout.wrap_content_horizontal_grid);
        if (vertical) grid.setPadding(7, 0, 11, 0);
        else grid.setPadding(0, 7, 0, 11);
        return grid;
    }

    private static GridView<BaseAdapter> fromXml(final int layout) throws Exception {
        final Context context = ApplicationProvider.getApplicationContext();
        try (XmlResourceParser parser = context.getResources().getLayout(layout)) {
            while (parser.next() != XmlResourceParser.END_DOCUMENT) {
                if (parser.getEventType() == XmlResourceParser.START_TAG
                        && (parser.getName().endsWith(".GridView")
                                || parser.getName().equals("view"))) {
                    return new GridView<>(context, parser);
                }
            }
        }
        throw new AssertionError("Missing grid in layout " + layout);
    }

    private static void layout(final GridView<?> grid, final boolean vertical, final int breadth) {
        final int width = vertical ? breadth : 400;
        final int height = vertical ? 400 : breadth;
        grid.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        grid.layout(0, 0, width, height);
    }

    private static View card(final GridView<?> grid, final int position) {
        for (int index = 0; index < grid.getChildCount(); index++) {
            final View row = grid.getChildAt(index);
            if (grid.getPositionForView(row) == position) return row;
        }
        throw new AssertionError("Missing card " + position);
    }

    private static final class Gallery implements GridSpanSizeLookup {
        private int mReads;
        private int mChangedPosition = -1;

        @Override
        public int getSpanSize(final int position, final int laneCount) {
            mReads++;
            if (position == mChangedPosition) return laneCount;
            switch (position % 7) {
                case 0:
                case 5:
                    return laneCount;
                case 1:
                case 4:
                    return Math.min(2, laneCount);
                default:
                    return 1;
            }
        }
    }

    private static final class IntrinsicCard extends View {
        private IntrinsicCard(final Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(final int widthSpec, final int heightSpec) {
            setMeasuredDimension(resolveSize(40, widthSpec), resolveSize(40, heightSpec));
        }
    }

    private static final class Cards extends IncrementalAdapter {
        private final int mCount;
        private final boolean mVertical;
        private final int mBreadth;
        private int mBindings;

        private Cards(final int count, final boolean vertical, final int breadth) {
            mCount = count;
            mVertical = vertical;
            mBreadth = breadth;
        }

        @Override
        public int getCount() {
            return mCount;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBindings++;
            if (convertView != null) return convertView;
            final View view = new IntrinsicCard(parent.getContext());
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            mVertical ? mBreadth : 36, mVertical ? 36 : mBreadth));
            return view;
        }
    }
}
