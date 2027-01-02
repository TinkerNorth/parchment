// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.content.res.XmlResourceParser;
import android.os.Parcelable;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManager;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class AdaptiveGridLayoutManagerTest {

    @Test
    public void xmlMinimumOverridesFixedCountAtTheExactPaddingAndSpacingThreshold() {
        final GridView<BaseAdapter> grid = adaptiveGrid(8);
        size(grid, 415, 200);
        assertThat(topFromFirst(grid, 2)).isEqualTo(44);
        assertThat(child(grid, 0).getWidth()).isEqualTo(185);

        size(grid, 416, 200);
        assertThat(topFromFirst(grid, 2)).isZero();
        assertThat(topFromFirst(grid, 3)).isEqualTo(44);
        assertThat(child(grid, 2).getWidth()).isEqualTo(120);

        size(grid, 415, 200);
        assertThat(topFromFirst(grid, 2)).isEqualTo(44);
    }

    @Test
    public void widthAtMostChoosesCapacityFromTheOfferWhileWrappingItsSparseContent() {
        final GridView<BaseAdapter> grid = adaptiveGrid(2);
        grid.setAdapter(new Cards(2, 48));
        final int width = View.MeasureSpec.makeMeasureSpec(680, View.MeasureSpec.AT_MOST);
        grid.measure(width, exactly(200));
        grid.layout(0, 0, grid.getMeasuredWidth(), grid.getMeasuredHeight());

        assertThat(grid.getResolvedLaneCount()).isEqualTo(5);
        assertThat(grid.getMeasuredWidth()).isEqualTo(140);
        assertThat(child(grid, 0).getWidth()).isEqualTo(48);
        assertThat(child(grid, 1).getLeft() - child(grid, 0).getRight()).isEqualTo(12);

        grid.forceLayout();
        grid.measure(width, exactly(200));
        assertThat(grid.getResolvedLaneCount()).isEqualTo(5);
        assertThat(grid.getMeasuredWidth()).isEqualTo(140);
    }

    @Test
    public void bottomAlignedBandsKeepTheirOffsetThroughRepeatedLaneChanges() throws Exception {
        final GridView<BaseAdapter> grid = scrolledBottomAlignedGrid();
        final int top = child(grid, 12).getTop();

        size(grid, 316, 160);
        assertThat(grid.getResolvedLaneCount()).isEqualTo(3);
        assertThat(child(grid, 12).getTop()).isEqualTo(top);
        size(grid, 208, 160);
        assertThat(grid.getResolvedLaneCount()).isEqualTo(2);
        assertThat(child(grid, 12).getTop()).isEqualTo(top);
    }

    @Test
    public void restoringBottomAlignedBandsAtAnotherLaneCountKeepsTheOffset() throws Exception {
        final GridView<BaseAdapter> original = scrolledBottomAlignedGrid();
        final int top = child(original, 12).getTop();
        final AbstractAdapterView<?, ?> originalHost = original;
        final Parcelable state = originalHost.onSaveInstanceState();

        final GridView<BaseAdapter> restored = gridFromXml(R.layout.adaptive_grid_bottom);
        final AbstractAdapterView<?, ?> restoredHost = restored;
        restoredHost.onRestoreInstanceState(state);
        restored.setAdapter(new Cards(100));
        size(restored, 316, 160);

        assertThat(restored.getResolvedLaneCount()).isEqualTo(3);
        assertThat(child(restored, 12).getTop()).isEqualTo(top);
    }

    @Test
    public void sizingSparseMatchParentCardsDuringLayoutUsesTheSameOfferAsTheWrapMeasure() {
        final GridView<BaseAdapter> grid = adaptiveGrid(2);
        final int width = View.MeasureSpec.makeMeasureSpec(680, View.MeasureSpec.AT_MOST);
        grid.measure(width, exactly(200));
        grid.layout(0, 0, grid.getMeasuredWidth(), grid.getMeasuredHeight());

        assertThat(grid.getMeasuredWidth()).isEqualTo(284);
        assertThat(child(grid, 0).getWidth()).isEqualTo(120);
        assertThat(child(grid, 1).getWidth()).isEqualTo(120);
    }

    @Test
    public void widthUnspecifiedUsesOneLaneAndLetsContentMeasureItsIntrinsicWidth() {
        final GridView<BaseAdapter> grid = adaptiveGrid(2);
        grid.setAdapter(new Cards(2, 48));
        final int unbounded = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.UNSPECIFIED);

        grid.measure(unbounded, exactly(200));

        assertThat(grid.getResolvedLaneCount()).isOne();
        assertThat(grid.getMeasuredWidth()).isEqualTo(80);
    }

    @Test
    public void tinyPaddedGridKeepsOneLaneAndOffersZeroWidthWhenPaddingConsumesItsBreadth() {
        final GridView<BaseAdapter> grid = adaptiveGrid(0);
        size(grid, 20, 100);
        assertThat(grid.getResolvedLaneCount()).isOne();

        grid.setAdapter(new Cards(1));
        size(grid, 20, 100);
        assertThat(child(grid, 0).getWidth()).isZero();
    }

    @Test
    public void horizontalGridUsesItsHeightIncludingPaddingAndSpacing() {
        final Context context = ApplicationProvider.getApplicationContext();
        final View root =
                LayoutInflater.from(context).inflate(R.layout.wrap_content_horizontal_grid, null);
        final GridView<BaseAdapter> grid = root.findViewById(R.id.wrap_content_view);
        grid.setMinLaneSize(50);
        grid.setPadding(0, 7, 0, 3);
        grid.setAdapter(new Cards(6, 32));

        size(grid, 400, 179);
        assertThat(grid.getResolvedLaneCount()).isEqualTo(2);
        assertThat(child(grid, 2).getLeft()).isGreaterThan(child(grid, 0).getLeft());

        size(grid, 400, 180);
        assertThat(grid.getResolvedLaneCount()).isEqualTo(3);
        assertThat(child(grid, 2).getLeft()).isEqualTo(child(grid, 0).getLeft());
    }

    @Test
    public void changingPolicyAtRuntimeRegroupsAtTheSameWidthAndRetainsFixedCountOnResize() {
        final GridView<BaseAdapter> grid = adaptiveGrid(15);
        size(grid, 416, 180);
        grid.setFixedLaneCount(4);
        size(grid, 416, 180);

        assertThat(grid.getResolvedLaneCount()).isEqualTo(4);
        assertThat(topFromFirst(grid, 3)).isZero();
        assertThat(topFromFirst(grid, 4)).isEqualTo(44);
        grid.setFixedLaneCount(4);
        assertThat(grid.isLayoutRequested()).isFalse();
        size(grid, 620, 180);
        assertThat(grid.getResolvedLaneCount()).isEqualTo(4);

        grid.setMinLaneSize(120);
        size(grid, 416, 180);
        assertThat(grid.getResolvedLaneCount()).isEqualTo(3);
        grid.setMinLaneSize(120);
        assertThat(grid.isLayoutRequested()).isFalse();
    }

    @Test
    public void runtimeMinimumPlusGapCanExceedIntegerRange() {
        final GridView<BaseAdapter> grid = adaptiveGrid(1);
        grid.setMinLaneSize(Integer.MAX_VALUE);
        size(grid, 416, 180);

        assertThat(grid.getResolvedLaneCount()).isOne();
        assertThat(child(grid, 0).getWidth()).isEqualTo(384);
    }

    @Test(expected = IllegalArgumentException.class)
    public void zeroMinimumIsRejected() {
        adaptiveGrid(0).setMinLaneSize(0);
    }

    @Test(expected = IllegalArgumentException.class)
    public void zeroFixedCountIsRejected() {
        adaptiveGrid(0).setFixedLaneCount(0);
    }

    @Test(expected = IllegalArgumentException.class)
    public void negativeSpacingIsValidInFixedModeAndRejectedWhenEnablingAdaptiveMode()
            throws Exception {
        final GridView<BaseAdapter> grid = gridFromXml(R.layout.adaptive_grid_overlap);
        grid.setFixedLaneCount(2);
        grid.setAdapter(new Cards(2));
        size(grid, 150, 120);
        assertThat(child(grid, 1).getLeft() - child(grid, 0).getRight()).isEqualTo(-10);

        grid.setMinLaneSize(20);
    }

    @Test(expected = IllegalArgumentException.class)
    public void explicitZeroXmlMinimumIsRejectedAtConstruction() throws Exception {
        gridFromXml(R.layout.adaptive_grid_zero_minimum);
    }

    @Test
    public void subclassSuppliedGridLayoutManagerReceivesTheViewsLaneSizingRequests() {
        final GridView<BaseAdapter> grid =
                new FourLaneGrid(ApplicationProvider.getApplicationContext());
        assertThat(grid.getResolvedLaneCount()).isEqualTo(4);
        grid.setMinLaneSize(100);
        grid.setAdapter(new Cards(5));
        size(grid, 300, 200);
        assertThat(grid.getResolvedLaneCount()).isEqualTo(3);
        assertThat(topFromFirst(grid, 2)).isZero();
        assertThat(topFromFirst(grid, 3)).isEqualTo(32);
    }

    @Test
    public void resizingWithinOneCapacityRemeasuresTheAttachedCardsWithoutRebindingThem() {
        final GridView<BaseAdapter> grid = adaptiveGrid(0);
        final Cards cards = new Cards(4);
        grid.setAdapter(cards);
        size(grid, 412, 220);
        final View first = child(grid, 0);
        final int binds = cards.mBindings;
        assertThat(first.getWidth()).isEqualTo(184);
        size(grid, 415, 220);
        assertThat(child(grid, 0)).isSameAs(first);
        assertThat(first.getWidth()).isEqualTo(185);
        assertThat(cards.mBindings).isEqualTo(binds);
    }

    @Test
    public void regroupingAMillionItemAdapterReadsAndBindsOnlyTheVisibleWindow() {
        final GridView<BaseAdapter> grid = adaptiveGrid(0);
        final Cards cards = new Cards(1_000_000);
        grid.setAdapter(cards);
        size(grid, 415, 180);
        final int previousBindings = cards.mBindings;
        final int previousIdReads = cards.mIdReads;

        size(grid, 416, 180);

        final int visible = grid.getChildCount();
        assertThat(grid.getResolvedLaneCount()).isEqualTo(3);
        assertThat(visible).isBetween(3, 18);
        assertThat(cards.mBindings - previousBindings).isLessThanOrEqualTo(visible);
        assertThat(cards.mIdReads - previousIdReads).isLessThanOrEqualTo(visible * 3);
    }

    private static GridView<BaseAdapter> scrolledBottomAlignedGrid() throws Exception {
        final GridView<BaseAdapter> grid = gridFromXml(R.layout.adaptive_grid_bottom);
        grid.setAdapter(new Cards(100));
        size(grid, 208, 160);
        final AbstractAdapterView<?, ?> host = grid;
        host.scrollForInput(-247);
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(12);
        assertThat(child(grid, 12).getTop()).isBetween(-31, -1);
        return grid;
    }

    private static GridView<BaseAdapter> gridFromXml(final int resource) throws Exception {
        final Context context = ApplicationProvider.getApplicationContext();
        try (XmlResourceParser attributes = context.getResources().getLayout(resource)) {
            int event = attributes.next();
            while (event != XmlResourceParser.START_TAG
                    && event != XmlResourceParser.END_DOCUMENT) {
                event = attributes.next();
            }
            assertThat(event).isEqualTo(XmlResourceParser.START_TAG);
            return new GridView<>(context, attributes);
        }
    }

    private static GridView<BaseAdapter> adaptiveGrid(final int count) {
        final Context context = ApplicationProvider.getApplicationContext();
        final View root = LayoutInflater.from(context).inflate(R.layout.adaptive_grid, null);
        final GridView<BaseAdapter> grid = root.findViewById(R.id.adaptive_grid);
        grid.setAdapter(new Cards(count));
        return grid;
    }

    private static int topFromFirst(final GridView<?> grid, final int position) {
        return child(grid, position).getTop() - child(grid, 0).getTop();
    }

    private static View child(final GridView<?> grid, final int position) {
        for (int index = 0; index < grid.getChildCount(); index++) {
            final View candidate = grid.getChildAt(index);
            if (grid.getPositionForView(candidate) == position) return candidate;
        }
        throw new AssertionError("No attached card at " + position);
    }

    private static void size(final GridView<?> grid, final int width, final int height) {
        grid.measure(exactly(width), exactly(height));
        grid.layout(0, 0, grid.getMeasuredWidth(), grid.getMeasuredHeight());
    }

    private static int exactly(final int size) {
        return View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY);
    }

    private static final class FourLaneGrid extends GridView<BaseAdapter> {
        private FourLaneGrid(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<Group> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager views = new AdapterViewManager();
            final GridLayoutManagerAttributes options =
                    new GridLayoutManagerAttributes(
                            4,
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.start,
                            true,
                            0,
                            false,
                            false,
                            true,
                            true,
                            false,
                            true,
                            false);
            final GridLayoutManager layout = new GridLayoutManager(this, this, views, options);
            return createAdapterViewInitializer(context, false, views, layout, true, null, 0);
        }
    }

    private static final class Cards extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private int mBindings;
        private int mIdReads;

        private Cards(final int count) {
            this(count, ViewGroup.LayoutParams.MATCH_PARENT);
        }

        private Cards(final int count, final int width) {
            mCount = count;
            mWidth = width;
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
            mIdReads++;
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBindings++;
            if (convertView != null) return convertView;
            final View card = new View(parent.getContext());
            card.setLayoutParams(new ViewGroup.LayoutParams(mWidth, 32));
            return card;
        }
    }
}
