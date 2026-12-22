// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class SpatialDirectionInstrumentedTest implements ActivityAction<HarnessActivity> {
    private static final int TILE = 96;
    private static final int COLUMNS = 2;
    private static final int SIZE = COLUMNS * TILE;
    private static final int JUMP_ROWS = 24;
    private static final int START = 7;
    private static final int END = 19;
    private static final int NESTED = 1;
    private static final int EXPLICIT_LTR = 2;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivityRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;

    @Before
    public void findActivity() {
        mActivityRule.getScenario().onActivity(this);
    }

    @Override
    public void perform(final HarnessActivity activity) {
        mActivity = activity;
    }

    @Test
    @UiThreadTest
    public void masonryCardsInheritDirectionAcrossAttachmentChangesAndReuse() {
        final MasonryGridView<Cards> grid = new MasonryGridView<>(mActivity);
        grid.setFixedLaneCount(COLUMNS);
        exercise(grid);
    }

    @Test
    @UiThreadTest
    public void justifiedCardsInheritDirectionAcrossAttachmentChangesAndReuse() {
        final JustifiedGridView<Cards> grid = new JustifiedGridView<>(mActivity);
        grid.setTargetRowHeight(TILE);
        exercise(grid);
    }

    private void exercise(final AbstractAdapterView<Cards, View> grid) {
        final Cards cards = new Cards();
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        grid.setAdapter(cards);
        mActivity.content().addView(grid, new FrameLayout.LayoutParams(SIZE, SIZE));
        layout(grid);
        assertWindow(grid, 0, View.LAYOUT_DIRECTION_RTL);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        layout(grid);
        assertWindow(grid, 0, View.LAYOUT_DIRECTION_LTR);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layout(grid);
        assertWindow(grid, 0, View.LAYOUT_DIRECTION_RTL);

        final int reuses = cards.mReuses;
        final int distance = JUMP_ROWS * TILE;
        assertEquals(distance, grid.scrollByPixels(distance));
        assertWindow(grid, JUMP_ROWS * COLUMNS, View.LAYOUT_DIRECTION_RTL);
        assertTrue("Expected a recycled card", cards.mReuses > reuses);
        assertEquals(-distance, grid.scrollByPixels(-distance));
        assertWindow(grid, 0, View.LAYOUT_DIRECTION_RTL);
    }

    private static void layout(final View grid) {
        final int exact = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        grid.measure(exact, exact);
        grid.layout(0, 0, SIZE, SIZE);
    }

    private static void assertWindow(
            final AbstractAdapterView<Cards, View> grid, final int first, final int direction) {
        assertEquals(direction, grid.getLayoutDirection());
        assertEquals(COLUMNS * COLUMNS, grid.getChildCount());
        for (int index = 0; index < grid.getChildCount(); index++) {
            final View card = grid.getChildAt(index);
            final int position = first + index;
            assertEquals(position, grid.getPositionForView(card));
            assertEquals(position, card.getTag());
            final int type = grid.getAdapter().getItemViewType(position);
            final int expected = type == EXPLICIT_LTR ? View.LAYOUT_DIRECTION_LTR : direction;
            assertEquals("Card " + position, expected, card.getLayoutDirection());
            final View label = type == NESTED ? ((FrameLayout) card).getChildAt(0) : card;
            assertLabel((TextView) label, expected);
        }
    }

    private static void assertLabel(final TextView label, final int direction) {
        assertTrue(label.isAttachedToWindow());
        assertEquals(direction, label.getLayoutDirection());
        final boolean rtl = direction == View.LAYOUT_DIRECTION_RTL;
        assertEquals(rtl ? END : START, label.getPaddingLeft());
        assertEquals(rtl ? START : END, label.getPaddingRight());
    }

    private static final class Cards extends BaseAdapter {
        private static final int COUNT = 96;
        private static final int TYPES = 3;
        private int mReuses;

        @Override
        public int getCount() {
            return COUNT;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public int getViewTypeCount() {
            return TYPES;
        }

        @Override
        public int getItemViewType(final int position) {
            return position % TYPES;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View card;
            if (recycled == null) {
                card = createCard(parent.getContext(), getItemViewType(position));
            } else {
                card = recycled;
                mReuses++;
            }
            card.setTag(position);
            return card;
        }

        private static View createCard(final Context context, final int type) {
            final TextView label = new TextView(context);
            label.setText(android.R.string.ok);
            label.setPaddingRelative(START, 0, END, 0);
            if (type == EXPLICIT_LTR) label.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            if (type != NESTED) return label;
            final FrameLayout frame = new FrameLayout(context);
            frame.addView(label);
            return frame;
        }
    }
}
