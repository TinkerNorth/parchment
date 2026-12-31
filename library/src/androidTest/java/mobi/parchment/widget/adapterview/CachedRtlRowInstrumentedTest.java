// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class CachedRtlRowInstrumentedTest {
    private static final int SIZE = 64;
    private static final int WIDTH = 3 * SIZE;
    private static final int TRAVEL = 2 * SIZE + SIZE / 2;
    private static final int INSET = 10;
    private static final int CACHE = 4;
    private static final int COUNT = 12;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void cachedRtlCardAppliesPaddingRequestedWhenItReturnsInTheSameDirection() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivity.getScenario(),
                        R.layout.instrumented_orientation_horizontal,
                        WIDTH,
                        SIZE);
        final Cards cards = new Cards();
        harness.apply(cards::mount);
        harness.apply(cards::scrollAway);
        harness.apply(cards::scrollBack);
        harness.settle();
        harness.apply(cards::checkReturn);
    }

    private static final class Cards extends BaseAdapter {
        private Card mFirst;
        private Card mSecond;

        private void mount(final ListView<BaseAdapter> list) {
            list.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            list.setUseLogicalDirection(true);
            list.setItemViewCacheSize(CACHE);
            list.setItemPrefetchCount(0);
            list.setAdapter(this);
        }

        private void scrollAway(final ListView<BaseAdapter> list) {
            assertEquals(View.LAYOUT_DIRECTION_RTL, list.getLayoutDirection());
            mFirst = (Card) list.sceneLayout().getViewForPosition(0);
            mSecond = (Card) list.sceneLayout().getViewForPosition(1);
            mFirst.check(0, 0);
            mSecond.check(1, 0);
            assertEquals(-TRAVEL, list.scrollByPixels(-TRAVEL));
        }

        private void scrollBack(final ListView<BaseAdapter> list) {
            final AdapterViewManager cache = list.sceneLayout().getAdapterViewManager();
            assertFalse(mFirst.isAttachedToWindow());
            assertFalse(mSecond.isAttachedToWindow());
            assertSame(mFirst, cache.peekBoundView(0));
            assertSame(mSecond, cache.peekBoundView(1));
            mFirst.mInsetOnAttach = true;
            assertEquals(TRAVEL, list.scrollByPixels(TRAVEL));
        }

        private void checkReturn(final ListView<BaseAdapter> list) {
            assertFalse(list.isLayoutRequested());
            assertEquals(0, list.getScrollOffsetPixels());
            assertSame(mFirst, list.sceneLayout().getViewForPosition(0));
            assertSame(mSecond, list.sceneLayout().getViewForPosition(1));
            mSecond.check(1, 0);
            mFirst.check(0, INSET);
            assertEquals(View.LAYOUT_DIRECTION_RTL, mFirst.getLayoutDirection());
            assertEquals(View.LAYOUT_DIRECTION_RTL, mFirst.mLabel.getLayoutDirection());
        }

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
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return new Card(parent.getContext(), position);
        }
    }

    private static final class Card extends FrameLayout {
        private final TextView mLabel;
        private boolean mInsetOnAttach;

        Card(final Context context, final int position) {
            super(context);
            setLayoutParams(new ViewGroup.LayoutParams(SIZE, SIZE));
            mLabel = new TextView(context);
            mLabel.setText(String.valueOf(position));
            addView(mLabel, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (mInsetOnAttach) {
                setPadding(INSET, 0, 0, 0);
                setLayoutDirection(LAYOUT_DIRECTION_RTL);
            }
        }

        private void check(final int position, final int inset) {
            assertTrue(isAttachedToWindow());
            assertFalse(isLayoutRequested());
            final int right = WIDTH - position * SIZE;
            assertEquals(right - SIZE, getLeft());
            assertEquals(0, getTop());
            assertEquals(SIZE, getWidth());
            assertEquals(SIZE, getHeight());
            assertEquals(inset, getPaddingLeft());
            assertEquals(String.valueOf(position), mLabel.getText().toString());
            assertEquals("Label " + position + " left", inset, mLabel.getLeft());
            assertEquals(0, mLabel.getTop());
            assertEquals(SIZE - inset, mLabel.getWidth());
            assertEquals(SIZE, mLabel.getHeight());
        }
    }
}
