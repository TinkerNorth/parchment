// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class CarouselDonorInstrumentedTest implements ActivityAction<HarnessActivity> {
    private static final int WIDTH = 300;
    private static final int HEIGHT = 160;
    private static final int ROW = 96;
    private static final int PREVIEW = 1;
    private static final int START = 7;
    private static final int END = 19;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;

    @Before
    public void findActivity() {
        mRule.getScenario().onActivity(this);
    }

    @Override
    public void perform(final HarnessActivity activity) {
        mActivity = activity;
    }

    @Test
    @UiThreadTest
    public void oneCardMovesFromAnRtlPreviewToAListAndBackThroughTheScreenPool() {
        final Card donor;
        try (final SharedRowPool pool = new SharedRowPool(1)) {
            donor = preview(pool);
            assertEquals(1, donor.mUnbinds);
            final ListView<Rows> list = new ListView<>(mActivity);
            final Card row = mount(list, pool, View.LAYOUT_DIRECTION_LTR);
            assertSame(donor, row);
            assertSame(list, row.getParent());
            assertEquals(0, row.getLeft());
            assertEquals(WIDTH, row.getWidth());
            assertEquals(ROW, row.getHeight());
            list.setSelection(PREVIEW);
            layout(list);
            assertSame(donor, list.getSelectedView());
            assertTrue(donor.isSelected());
            unbind(list, row);
            assertEquals(2, donor.mUnbinds);
            assertSame(donor, preview(pool));
            assertEquals(3, donor.mUnbinds);
            assertEquals(0, donor.mReleases);
        }
        assertEquals(1, donor.mReleases);
    }

    @Test
    @UiThreadTest
    public void aRejectedPreviewIsReleasedOnceBeforeThePoolCloses() {
        final Card donor;
        try (final SharedRowPool pool = new SharedRowPool(0)) {
            donor = preview(pool);
            assertEquals(1, donor.mUnbinds);
            assertEquals(1, donor.mReleases);
        }
        assertEquals(1, donor.mReleases);
    }

    private Card preview(final SharedRowPool pool) {
        final MaskedCarouselView<Rows> carousel = new MaskedCarouselView<>(mActivity);
        final Card card = mount(carousel, pool, View.LAYOUT_DIRECTION_RTL);
        final View window = (View) card.getParent();
        assertSame(carousel, window.getParent());
        assertFalse(window.isSelected());
        assertFalse(card.isSelected());
        assertEquals(0, window.getLeft());
        final int visible = window.getWidth();
        final int full = WIDTH - visible;
        assertTrue(visible > 0 && visible < full);
        assertEquals(full, card.getWidth());
        assertEquals((visible - full) / 2, card.getLeft());
        unbind(carousel, card);
        return card;
    }

    private Card mount(
            final AbstractAdapterView<Rows, View> host,
            final SharedRowPool pool,
            final int direction) {
        final Rows rows = new Rows(pool);
        host.setLayoutDirection(direction);
        host.setAdapter(rows);
        mActivity.content().addView(host, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layout(host);
        final Card card = rows.mPreview;
        assertNotNull(card);
        assertTrue(card.isAttachedToWindow());
        assertEquals(PREVIEW, host.getPositionForView(card));
        assertEquals(direction, host.getLayoutDirection());
        assertEquals(direction, card.getLayoutDirection());
        final boolean rtl = direction == View.LAYOUT_DIRECTION_RTL;
        assertEquals(rtl ? END : START, card.getPaddingLeft());
        assertEquals(rtl ? START : END, card.getPaddingRight());
        return card;
    }

    private static void layout(final View host) {
        final int width = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY);
        host.measure(width, height);
        host.layout(0, 0, WIDTH, HEIGHT);
    }

    private static void unbind(final AbstractAdapterView<Rows, View> host, final Card card) {
        host.setAdapter(null);
        assertNull(card.getParent());
        assertFalse(card.isAttachedToWindow());
    }

    private static final class Card extends View implements RowLifecycle {
        private int mUnbinds;
        private int mReleases;

        Card(final Context context) {
            super(context);
            setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ROW));
            setPaddingRelative(START, 0, END, 0);
        }

        @Override
        public void onRowUnbound() {
            assertSame(Looper.getMainLooper(), Looper.myLooper());
            assertEquals(0, mReleases);
            mUnbinds++;
        }

        @Override
        public void onRowReleased() {
            assertSame(Looper.getMainLooper(), Looper.myLooper());
            assertTrue(mUnbinds > 0);
            mReleases++;
        }
    }

    private static final class Rows extends BaseAdapter implements SharedRowPoolProvider {
        private static final int SHARED = 1;
        private final SharedRowPool mPool;
        private Card mPreview;

        Rows(final SharedRowPool pool) {
            mPool = pool;
        }

        @Override
        public int getCount() {
            return 4;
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
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == PREVIEW ? SHARED : 0;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int type) {
            return type == SHARED ? mPool : null;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final Card card = convert == null ? new Card(parent.getContext()) : (Card) convert;
            assertNull(card.getParent());
            if (position == PREVIEW) mPreview = card;
            return card;
        }
    }
}
