// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo.CollectionInfo;
import android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class GridSpanEditOracleTest {
    private static final int EXTENT = 50;
    private static final int STEPS = 400;
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final Random mRandom = new Random(143);
    private int mLanes = 3;
    private int mBreadth = 600;
    private int mLength = 360;
    private int mNextId;
    private GridView<Cards> mGrid;
    private Cards mCards;

    @Test
    public void checkAgainstIndependentPackingAfterMixedEditsAndResizes() {
        mGrid = new GridView<>(mActivity);
        exercise(true, 0);
    }

    @Test
    public void horizontalEditsKeepTheSamePackedRowsInTheGappedGridAndItsNodes() {
        final ViewGroup root =
                (ViewGroup) View.inflate(mActivity, R.layout.wrap_content_horizontal_grid, null);
        mGrid = root.findViewById(R.id.wrap_content_view);
        root.removeView(mGrid);
        exercise(false, 10);
    }

    private void exercise(final boolean vertical, final int gap) {
        mCards = new Cards(vertical);
        for (int index = 0; index < 60; index++) mCards.mItems.add(newCard());
        mGrid.setFixedLaneCount(mLanes);
        mGrid.setSpanSizeLookup(mCards);
        mGrid.setAdapter(mCards);
        mActivity.setContentView(mGrid);
        layout(vertical);
        for (int step = 0; step < STEPS; step++) {
            final int position = mRandom.nextInt(mCards.getCount());
            final int operation = mRandom.nextInt(9);
            try {
                edit(position, operation);
                layout(vertical);
                checkPacking(vertical, gap);
            } catch (final AssertionError | RuntimeException failure) {
                throw new AssertionError(
                        "Step "
                                + step
                                + ", operation "
                                + operation
                                + ", position "
                                + position
                                + ", lanes "
                                + mLanes
                                + ", breadth "
                                + mBreadth,
                        failure);
            }
        }
    }

    private Card newCard() {
        return new Card(mNextId++, 1 + mRandom.nextInt(6));
    }

    private void edit(final int position, final int operation) {
        final List<Card> items = mCards.mItems;
        switch (operation) {
            case 0:
                items.add(position, newCard());
                mCards.notifyItemRangeInserted(position, 1);
                break;
            case 1:
                if (items.size() > 1) {
                    items.remove(position);
                    mCards.notifyItemRangeRemoved(position, 1);
                }
                break;
            case 2:
                final int destination = mRandom.nextInt(items.size());
                if (destination != position) {
                    final Card moved = items.remove(position);
                    items.add(destination, moved);
                    mCards.notifyItemRangeMoved(position, destination, 1);
                }
                break;
            case 3:
                final int id = items.get(position).mId;
                items.set(position, new Card(id, 1 + mRandom.nextInt(6)));
                mCards.notifyItemRangeChanged(position, 1, null);
                break;
            case 4:
                mLanes = 1 + mRandom.nextInt(5);
                mGrid.setFixedLaneCount(mLanes);
                break;
            case 5:
                mGrid.setSelection(position);
                break;
            case 6:
                ((AbstractAdapterView<?, ?>) mGrid).scrollForInput(mRandom.nextInt(601) - 300);
                break;
            case 7:
                Collections.shuffle(items, mRandom);
                mCards.notifyDataSetChanged();
                break;
            default:
                mBreadth = mBreadth == 600 ? 367 : 600;
                mLength = mLength == 360 ? 242 : 360;
        }
    }

    private void layout(final boolean vertical) {
        final int width = vertical ? mBreadth : mLength;
        final int height = vertical ? mLength : mBreadth;
        mGrid.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mGrid.layout(0, 0, width, height);
    }

    private void checkPacking(final boolean vertical, final int gap) {
        final int count = mCards.getCount();
        final int[] bands = new int[count];
        final int[] lanes = new int[count];
        final int[] spans = new int[count];
        int band = 0;
        int lane = 0;
        for (int i = 0; i < count; i++) {
            final int span = Math.min(mLanes, mCards.mItems.get(i).mSpan);
            if (lane + span > mLanes) {
                band++;
                lane = 0;
            }
            bands[i] = band;
            lanes[i] = lane;
            spans[i] = span;
            lane += span;
        }
        assertThat(mGrid.getResolvedLaneCount()).isEqualTo(mLanes);
        final CollectionInfo collection = mGrid.createAccessibilityNodeInfo().getCollectionInfo();
        assertThat(collection.getRowCount()).isEqualTo(vertical ? band + 1 : mLanes);
        assertThat(collection.getColumnCount()).isEqualTo(vertical ? mLanes : band + 1);

        final int[] edges = laneEdges(gap);
        assertThat(mGrid.getChildCount()).isPositive();
        final View anchor = mGrid.getChildAt(0);
        final int anchorPosition = mGrid.getPositionForView(anchor);
        assertThat(anchorPosition).isBetween(0, count - 1);
        final int stride = EXTENT + gap;
        final int origin =
                (vertical ? anchor.getTop() : anchor.getLeft()) - bands[anchorPosition] * stride;
        final boolean[] attached = new boolean[count];
        for (int index = 0; index < mGrid.getChildCount(); index++) {
            final View view = mGrid.getChildAt(index);
            final int position = mGrid.getPositionForView(view);
            assertThat(position).isBetween(0, count - 1);
            assertThat(attached[position]).as("duplicate %s", position).isFalse();
            attached[position] = true;
            assertThat(view.getTag()).isEqualTo(mCards.getItemId(position));
            final int start = origin + bands[position] * stride;
            final int crossStart = edges[lanes[position]];
            final int crossEnd = edges[lanes[position] + spans[position]] - gap;
            assertThat(view.getLeft()).isEqualTo(vertical ? crossStart : start);
            assertThat(view.getRight()).isEqualTo(vertical ? crossEnd : start + EXTENT);
            assertThat(view.getTop()).isEqualTo(vertical ? start : crossStart);
            assertThat(view.getBottom()).isEqualTo(vertical ? start + EXTENT : crossEnd);
            checkNode(view, vertical, bands[position], lanes[position], spans[position]);
        }
        int visible = 0;
        for (int position = 0; position < count; position++) {
            final int start = origin + bands[position] * stride;
            if (start < mLength && start + EXTENT > 0) {
                assertThat(attached[position]).as("missing visible item %s", position).isTrue();
                visible++;
            }
        }
        assertThat(visible).isPositive();
    }

    private int[] laneEdges(final int gap) {
        // Carry fractional pixels forward as each lane receives its share of the usable breadth.
        final int room = mBreadth - (mLanes - 1) * gap;
        final int[] edges = new int[mLanes + 1];
        int remaining = 0;
        for (int i = 0; i < mLanes; i++) {
            remaining += room;
            edges[i + 1] = edges[i] + gap + remaining / mLanes;
            remaining %= mLanes;
        }
        return edges;
    }

    private static void checkNode(
            final View view,
            final boolean vertical,
            final int band,
            final int lane,
            final int span) {
        final CollectionItemInfo item = view.createAccessibilityNodeInfo().getCollectionItemInfo();
        assertThat(item.getRowIndex()).isEqualTo(vertical ? band : lane);
        assertThat(item.getColumnIndex()).isEqualTo(vertical ? lane : band);
        assertThat(item.getRowSpan()).isEqualTo(vertical ? 1 : span);
        assertThat(item.getColumnSpan()).isEqualTo(vertical ? span : 1);
    }

    private static final class Card {
        private final int mId;
        private final int mSpan;

        Card(final int id, final int span) {
            mId = id;
            mSpan = span;
        }
    }

    private static final class Cards extends IncrementalAdapter implements GridSpanSizeLookup {
        private final List<Card> mItems = new ArrayList<>();
        private final boolean mVertical;

        Cards(final boolean vertical) {
            mVertical = vertical;
        }

        @Override
        public int getCount() {
            return mItems.size();
        }

        @Override
        public Card getItem(final int position) {
            return mItems.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return getItem(position).mId;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getSpanSize(final int position, final int laneCount) {
            return Math.min(getItem(position).mSpan, laneCount);
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View card = recycled == null ? new View(parent.getContext()) : recycled;
            final int fill = ViewGroup.LayoutParams.MATCH_PARENT;
            card.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            mVertical ? fill : EXTENT, mVertical ? EXTENT : fill));
            card.setTag(getItemId(position));
            return card;
        }
    }
}
