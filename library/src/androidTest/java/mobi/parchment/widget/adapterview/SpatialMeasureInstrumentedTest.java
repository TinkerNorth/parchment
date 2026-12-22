// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class SpatialMeasureInstrumentedTest implements ActivityAction<HarnessActivity> {
    private static final int SIDE = 64;
    private static final int WIDTH = 2 * SIDE;
    private static final int HEIGHT = SIDE + SIDE / 2;
    private static final int COUNT = 4;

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
    public void masonryMeasuresEachCardOnceInTheHostDirectionAndReusesItDuringScroll() {
        checkGrid(View.LAYOUT_DIRECTION_LTR);
        checkGrid(View.LAYOUT_DIRECTION_RTL);
    }

    private void checkGrid(final int direction) {
        final MasonryGridView<Cards> grid = mount(direction, COUNT);
        assertCards(grid, 0);
        assertEquals(COUNT, grid.getAdapter().mMeasures);
        final int consumed = grid.scrollByPixels(1);
        assertEquals(1, consumed);
        assertCards(grid, 1);
        assertEquals(COUNT, grid.getAdapter().mMeasures);
    }

    @Test
    @UiThreadTest
    public void visibleCardsMeasureInTheNewDirectionWithoutLosingTheirClippedEdge() {
        final MasonryGridView<Cards> grid = mount(View.LAYOUT_DIRECTION_RTL, COUNT);
        assertEquals(1, grid.scrollByPixels(1));
        assertCards(grid, 1);
        layout(grid, View.LAYOUT_DIRECTION_LTR);
        assertCards(grid, 1);
        layout(grid, View.LAYOUT_DIRECTION_RTL);
        assertCards(grid, 1);
    }

    @Test
    @UiThreadTest
    public void cachedCardsMeasureInTheNewDirectionWhenTheyReturn() {
        checkReturn(View.LAYOUT_DIRECTION_RTL, View.LAYOUT_DIRECTION_LTR);
        checkReturn(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL);
    }

    @Test
    @UiThreadTest
    public void reversingTheWindowOnlyRemeasuresCardsWhoseInheritedDirectionWasCleared() {
        checkReversal(View.LAYOUT_DIRECTION_LTR);
        checkReversal(View.LAYOUT_DIRECTION_RTL);
    }

    private void checkReversal(final int direction) {
        final MasonryGridView<Cards> grid = mount(direction, 2 * COUNT);
        grid.setItemViewCacheSize(2 * COUNT);
        final Card[] original = new Card[COUNT];
        for (int i = 0; i < COUNT; i++) {
            original[i] = (Card) grid.getChildAt(i);
            assertEquals(1, original[i].mMeasures);
        }
        final int distance = 2 * SIDE;
        assertEquals(distance, grid.scrollByPixels(distance));
        assertCards(grid, distance);
        assertEquals(2 * COUNT, grid.getAdapter().mMeasures);
        final int binds = grid.getAdapter().mBinds;
        assertEquals(-distance, grid.scrollByPixels(-distance));
        assertCards(grid, 0);
        assertEquals(binds, grid.getAdapter().mBinds);
        for (int i = 0; i < COUNT; i++) {
            assertSame(original[i], grid.getChildAt(i));
            assertEquals(1, original[i].mDetaches);
            assertEquals(direction == View.LAYOUT_DIRECTION_RTL ? 2 : 1, original[i].mMeasures);
        }
    }

    @Test
    @UiThreadTest
    public void temporaryReattachmentPreservesTheMeasurementOnlyForUnchangedSpecs() {
        final SamePassHost host = new SamePassHost(mActivity);
        host.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mActivity.content().addView(host, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layout(host, View.LAYOUT_DIRECTION_RTL);
        final Cards cards = new Cards(COUNT);
        final AdapterViewManager recycler = AdapterViewManager.withExactItemDimensions();
        recycler.setAdapter(cards);
        recycler.setItemViewCacheSize(1);
        final int spec = View.MeasureSpec.makeMeasureSpec(SIDE, View.MeasureSpec.EXACTLY);
        final View card = recycler.getView(host, 0, spec, spec, true);
        host.addView(card);
        recycler.measureAfterAttachment(card, spec, spec);
        card.layout(0, 0, SIDE, SIDE);
        assertEquals(1, cards.mMeasures);
        host.reattach(recycler, card, spec);
        assertEquals(1, cards.mMeasures);
        assertEquals(SIDE, card.getMeasuredWidth());
        host.reattach(
                recycler, card, View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY));
        assertEquals(2, cards.mMeasures);
        assertEquals(WIDTH, card.getMeasuredWidth());
        assertEquals(1, cards.mBinds);
        assertEquals(0, ((Card) card).mDetaches);
    }

    @Test
    @UiThreadTest
    public void replacementDuringAttachedMeasureCannotLayOutAStaleCard() {
        final MasonryGridView<Cards> grid = new MasonryGridView<>(mActivity);
        final Cards first = new Cards(COUNT);
        first.mReplaceOnMeasure = grid;
        grid.setAdapter(first);
        mActivity.content().addView(grid, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layout(grid, View.LAYOUT_DIRECTION_RTL);
        assertEquals(1, first.mMeasures);
        grid.requestLayout();
        layout(grid, View.LAYOUT_DIRECTION_RTL);
        assertCards(grid, 0);
        for (int i = 0; i < COUNT; i++) {
            final Card card = (Card) grid.getChildAt(i);
            assertSame(grid.getAdapter(), card.mCards);
        }
    }

    private void checkReturn(final int start, final int end) {
        final MasonryGridView<Cards> grid = mount(start, 2 * COUNT);
        grid.setItemViewCacheSize(2 * COUNT);
        assertCards(grid, 0);
        final View first = grid.getChildAt(0);
        final int distance = 2 * SIDE;
        assertEquals(distance, grid.scrollByPixels(distance));
        assertCards(grid, distance);
        final int binds = grid.getAdapter().mBinds;
        layout(grid, end);
        assertEquals(distance, grid.getScrollOffsetPixels());
        assertEquals(-distance, grid.scrollByPixels(-distance));
        assertSame(first, grid.getChildAt(0));
        assertEquals(binds, grid.getAdapter().mBinds);
        assertCards(grid, 0);
    }

    private MasonryGridView<Cards> mount(final int direction, final int count) {
        final MasonryGridView<Cards> grid = new MasonryGridView<>(mActivity);
        grid.setAdapter(new Cards(count));
        mActivity.content().addView(grid, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layout(grid, direction);
        return grid;
    }

    private static void layout(final View grid, final int direction) {
        grid.setLayoutDirection(direction);
        final int width = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY);
        grid.measure(width, height);
        grid.layout(0, 0, WIDTH, HEIGHT);
        assertEquals(direction, grid.getLayoutDirection());
    }

    private static void assertCards(final MasonryGridView<Cards> grid, final int offset) {
        assertEquals(COUNT, grid.getChildCount());
        assertEquals(offset, grid.getScrollOffsetPixels());
        final int first = offset / SIDE * 2;
        for (int index = 0; index < COUNT; index++) {
            final Card card = (Card) grid.getChildAt(index);
            final int position = grid.getPositionForView(card);
            assertEquals(first + index, position);
            final int left = position % 2 * SIDE;
            final int top = position / 2 * SIDE - offset;
            assertEquals(
                    "Attached direction of card "
                            + position
                            + ", resolved "
                            + card.isLayoutDirectionResolved(),
                    grid.getLayoutDirection(),
                    card.getLayoutDirection());
            assertEquals(
                    "Measured direction of card " + position,
                    grid.getLayoutDirection(),
                    card.mMeasuredDirection);
            assertEquals(left, card.getLeft());
            assertEquals(top, card.getTop());
            assertEquals(SIDE, card.getWidth());
            assertEquals(SIDE, card.getHeight());
        }
    }

    private static final class SamePassHost extends FrameLayout {
        SamePassHost(final Context context) {
            super(context);
        }

        void reattach(final AdapterViewManager recycler, final View card, final int spec) {
            detachViewFromParent(card);
            recycler.recycleDetached(card);
            final View cached = recycler.getView(this, 0, spec, spec, true);
            assertSame(card, cached);
            attachViewToParent(cached, 0, cached.getLayoutParams());
            recycler.measureAfterAttachment(cached, spec, spec);
            assertEquals(LAYOUT_DIRECTION_RTL, cached.getLayoutDirection());
        }
    }

    private static final class Cards extends BaseAdapter {
        private final int mCount;
        private int mMeasures;
        private int mBinds;
        private MasonryGridView<Cards> mReplaceOnMeasure;

        Cards(final int count) {
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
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
        public View getView(final int position, final View convert, final ViewGroup parent) {
            mBinds++;
            if (convert != null) return convert;
            return new Card(parent.getContext(), this);
        }
    }

    private static final class Card extends View {
        private final Cards mCards;
        private int mDetaches;
        private int mMeasures;
        private int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;

        Card(final Context context, final Cards cards) {
            super(context);
            mCards = cards;
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            mDetaches++;
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            mCards.mMeasures++;
            mMeasuredDirection = getLayoutDirection();
            super.onMeasure(width, height);
            if (mCards.mReplaceOnMeasure != null && getParent() == mCards.mReplaceOnMeasure) {
                final MasonryGridView<Cards> grid = mCards.mReplaceOnMeasure;
                mCards.mReplaceOnMeasure = null;
                grid.setAdapter(new Cards(COUNT));
            }
        }
    }
}
