// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.FULL_WIDTH;
import static mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.PREVIEW_WIDTH;
import static mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.STEP;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.Cards;
import mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.Stripe;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class MaskedCarouselTest {
    private final MaskedCarouselTestSupport mHost = new MaskedCarouselTestSupport();

    @Test
    public void upcomingMediaUsesTheFullSourceWidthInLtrAndRtlWithoutBinding() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mHost.mount(rtl);
            final int binds = mHost.mCards.mBinds;
            final Forecast reader = new Forecast();
            final MediaForecastSubscription observation =
                    mHost.mCarousel.observeUpcomingMedia(reader);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(binds, mHost.mCards.mBinds);
            assertEquals(2, reader.mLive.size());
            final MediaTarget next = reader.mLive.get(0);
            assertTrue(next.getPosition() > mHost.mCarousel.getLastVisiblePosition());
            assertEquals(mHost.mCards.getItemId(next.getPosition()), next.getItemId());
            assertEquals(mHost.source(1).getWidth(), next.getWidthPixels());
            assertEquals(mHost.source(1).getHeight(), next.getHeightPixels());
            observation.close();
            assertTrue(reader.mLive.isEmpty());
        }
    }

    @Test
    public void immediateRevealOpensTheLastAndFirstPreviewsInBothDirections() {
        mHost.mCards.mCount = 5;
        for (final boolean rtl : new boolean[] {false, true}) {
            mHost.mount(rtl);
            mHost.mCarousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
            mHost.mCarousel.setPreferredCardWidth(100);
            mHost.layout(508);
            final Stripe last = mHost.source(4);
            assertEquals(100, last.getWidth());
            assertEquals(PREVIEW_WIDTH, mHost.tile(4).getWidth());
            mHost.mCarousel.setSelection(2);
            mHost.mCarousel.scrollToPosition(4);
            mHost.layout(508);
            assertSame(last, mHost.source(4));
            assertEquals(100, mHost.tile(4).getWidth());
            assertEquals(rtl ? -110 : 110, mHost.mCarousel.getScrollOffsetPixels());
            assertEquals(2, mHost.mCarousel.getSelectedItemPosition());
            assertEquals(PREVIEW_WIDTH, mHost.tile(0).getWidth());
            mHost.mCarousel.scrollToPosition(0);
            mHost.layout(508);
            assertEquals(100, mHost.tile(0).getWidth());
            assertEquals(0, mHost.mCarousel.getScrollOffsetPixels());
        }
    }

    @Test
    public void immediateRevealMovesOnlyToTheNearestFullSlot() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mHost.mount(rtl);
            mHost.mCarousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
            mHost.mCarousel.setPreferredCardWidth(100);
            mHost.layout(508);
            final int sign = rtl ? -1 : 1;
            assertEquals(sign * 17, mHost.mCarousel.scrollByPixels(sign * 17));
            assertEquals(100, mHost.tile(2).getWidth());
            mHost.mCarousel.scrollToPosition(2);
            mHost.layout(508);
            assertEquals(sign * 17, mHost.mCarousel.getScrollOffsetPixels());
            assertTrue(mHost.tile(4).getWidth() < 100);
            mHost.mCarousel.scrollToPosition(4);
            mHost.layout(508);
            assertEquals(100, mHost.tile(4).getWidth());
            assertEquals(sign * 110, mHost.mCarousel.getScrollOffsetPixels());
        }
    }

    @Test
    public void pendingCarouselRevealFollowsTheCardAcrossAnInsertion() {
        for (final boolean rtl : new boolean[] {false, true}) {
            final Cards cards = new Cards();
            mHost.mount(rtl, cards);
            final long id = cards.getItemId(1);
            assertEquals(PREVIEW_WIDTH, mHost.tile(1).getWidth());
            mHost.mCarousel.scrollToPosition(1);
            cards.mBase--;
            cards.mCount++;
            cards.notifyItemRangeInserted(0, 1);
            mHost.layout(320);
            assertEquals(id, cards.getItemId(mHost.mCarousel.getPositionForView(mHost.source(2))));
            assertEquals(FULL_WIDTH, mHost.tile(2).getWidth());
            assertEquals((rtl ? -2 : 2) * STEP, mHost.mCarousel.getScrollOffsetPixels());
        }
    }

    @Test
    public void removingTheCarouselAdapterDuringRefreshedIdLookupStopsTheReveal() {
        final RefreshAndRemove cards = new RefreshAndRemove();
        mHost.mount(false, cards);
        cards.mHost = mHost.mCarousel;
        final LayoutManager<?> layout = mHost.host().sceneLayout();
        cards.unregisterDataSetObserver(layout.mObserver);
        cards.registerDataSetObserver(layout.mObserver);
        mHost.mCarousel.scrollToPosition(30);
        mHost.layout(320);
        mHost.layout(320);
        assertNull(mHost.mCarousel.getAdapter());
        assertEquals(0, mHost.mCarousel.getChildCount());
        assertFalse(layout.mRequests.hasPendingReveal());
    }

    @Test
    public void offscreenRevealFollowsTheCardWhenBindingItInsertsAnEarlierItem() {
        for (final boolean rtl : new boolean[] {false, true}) {
            final InsertingCards cards = new InsertingCards();
            mHost.mount(rtl, cards);
            final long id = cards.getItemId(30);
            mHost.mCarousel.scrollToPosition(30);
            mHost.layout(320);
            assertEquals(id, cards.getItemId(mHost.mCarousel.getPositionForView(mHost.source(31))));
            assertEquals(FULL_WIDTH, mHost.tile(31).getWidth());
            assertEquals((rtl ? -31 : 31) * STEP, mHost.mCarousel.getScrollOffsetPixels());
        }
    }

    @Test
    public void offscreenRevealOpensAtTheFirstFullSlotAcrossViewportChanges() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mHost.mount(rtl);
            mHost.mCarousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
            mHost.mCarousel.setPreferredCardWidth(100);
            mHost.layout(508);
            final int sign = rtl ? -1 : 1;
            mHost.mCarousel.scrollToPosition(30);
            mHost.layout(508);
            assertEquals(sign * 3300, mHost.mCarousel.getScrollOffsetPixels());
            assertEquals(100, mHost.tile(30).getWidth());
            mHost.mCarousel.scrollToPosition(29);
            mHost.layout(398);
            assertEquals(sign * 3190, mHost.mCarousel.getScrollOffsetPixels());
            assertEquals(100, mHost.tile(29).getWidth());
            mHost.mCarousel.scrollToPosition(78);
            mHost.layout(508);
            assertEquals(sign * 8360, mHost.mCarousel.getScrollOffsetPixels());
            assertEquals(100, mHost.tile(78).getWidth());
        }
    }

    @Test
    public void pendingRevealCanOpenADrawnCardWhileChangingPresets() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mHost.mount(rtl);
            mHost.mCarousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
            mHost.mCarousel.setPreferredCardWidth(100);
            mHost.layout(508);
            mHost.mCarousel.scrollToPosition(4);
            mHost.mCarousel.setPreset(MaskedCarouselView.Preset.HERO);
            mHost.layout(320);
            assertEquals(FULL_WIDTH, mHost.tile(4).getWidth());
            assertEquals((rtl ? -4 : 4) * STEP, mHost.mCarousel.getScrollOffsetPixels());
        }
    }

    @Test
    public void aRevealUsesTheCurrentPaddingWhenTheAvailableWidthIsUnchanged() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mHost.mount(rtl);
            mHost.mCarousel.setPadding(13, 3, 7, 5);
            mHost.mCarousel.scrollToPosition(1);
            mHost.layout(320);
            assertEquals(rtl ? -STEP : STEP, mHost.mCarousel.getScrollOffsetPixels());
            assertEquals(FULL_WIDTH, mHost.tile(1).getWidth());
        }
    }

    @Test
    public void anExplicitOffsetDuringResizeMatchesPlacementAfterResize() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mHost.mount(rtl);
            mHost.layout(420);
            mHost.mCarousel.scrollToPositionWithOffset(36, 39);
            mHost.layout(420);
            final long expected = mHost.mCarousel.getScrollOffsetPixels();
            final int left = mHost.tile(36).getLeft();
            final int width = mHost.tile(36).getWidth();
            mHost.mount(rtl);
            mHost.mCarousel.scrollToPositionWithOffset(36, 39);
            mHost.layout(420);
            assertEquals(expected, mHost.mCarousel.getScrollOffsetPixels());
            assertEquals(left, mHost.tile(36).getLeft());
            assertEquals(width, mHost.tile(36).getWidth());
        }
    }

    @Test
    public void swappedPaddingKeepsBothFullAndPartlyExposedCardsInTheSameSlots() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mHost.mount(rtl);
            mHost.mCarousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
            mHost.mCarousel.setPreferredCardWidth(100);
            mHost.layout(508);
            final int sign = rtl ? -1 : 1;
            assertEquals(sign * 17, mHost.mCarousel.scrollByPixels(sign * 17));
            final Stripe full = mHost.source(2);
            final Stripe clipped = mHost.source(4);
            assertEquals(100, mHost.tile(2).getWidth());
            assertTrue(mHost.tile(4).getWidth() < 100);
            mHost.mCarousel.setPadding(13, 3, 7, 5);
            mHost.mCarousel.scrollToPosition(2);
            mHost.layout(508);
            assertEquals(sign * 17, mHost.mCarousel.getScrollOffsetPixels());
            assertSame(full, mHost.source(2));
            mHost.mCarousel.setPadding(7, 3, 13, 5);
            mHost.mCarousel.scrollToPosition(4);
            mHost.layout(508);
            assertEquals(sign * 110, mHost.mCarousel.getScrollOffsetPixels());
            assertSame(clipped, mHost.source(4));
            assertEquals(100, mHost.tile(4).getWidth());
        }
    }

    @Test
    public void shrinkingTheViewportKeepsTheFocusedCardAtItsScaledOffset() {
        for (final boolean rtl : new boolean[] {false, true}) {
            final Cards cards = new Cards();
            cards.mTouchFocusable = true;
            mHost.mount(rtl, cards);
            mHost.layout(520);
            final int sign = rtl ? -1 : 1;
            final Stripe focused = mHost.source(0);
            assertTrue(focused.requestFocus());
            assertEquals(sign * 120, mHost.mCarousel.scrollByPixels(sign * 120));
            mHost.layout(150);
            assertTrue(focused.isFocused());
            assertSame(focused, mHost.source(0));
            assertEquals(57, mHost.tile(0).getWidth());
            assertEquals(sign * 23, mHost.mCarousel.getScrollOffsetPixels());
        }
    }

    @Test
    public void offsetPlacementUsesTheExposedMaskEdgeInBothLayoutDirections() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mHost.mount(rtl);
            mHost.mCarousel.scrollToPositionWithOffset(36, 39);
            mHost.layout(320);
            assertEquals(46, mHost.tile(36).getLeft());
            final long before = mHost.mCarousel.getScrollOffsetPixels();
            assertEquals(rtl, before < 0);
            assertEquals(18, mHost.mCarousel.scrollByPixels(18));
            assertEquals(before + 18, mHost.mCarousel.getScrollOffsetPixels());
        }
    }

    private static final class Forecast implements OnUpcomingMediaListener {
        private final ArrayList<MediaTarget> mLive = new ArrayList<>();

        @Override
        public void onMediaRequested(final MediaTarget target) {
            mLive.add(target);
        }

        @Override
        public void onMediaCancelled(final MediaTarget target) {
            assertTrue(mLive.remove(target));
        }
    }

    private static final class RefreshAndRemove extends Cards {
        private MaskedCarouselView<Cards> mHost;
        private boolean mRefreshing;

        @Override
        public View getView(final int pos, final View convert, final ViewGroup parent) {
            final View row = super.getView(pos, convert, parent);
            if (pos == 30 && mHost != null && !mRefreshing) {
                mRefreshing = true;
                mBase--;
                mCount++;
                notifyDataSetChanged();
            }
            return row;
        }

        @Override
        public long getItemId(final int pos) {
            if (mRefreshing && mHost != null) {
                final MaskedCarouselView<Cards> host = mHost;
                mHost = null;
                host.setAdapter(null);
            }
            return super.getItemId(pos);
        }
    }

    private static final class InsertingCards extends Cards {
        private boolean mInserted;

        @Override
        public View getView(final int pos, final View convert, final ViewGroup parent) {
            final View row = super.getView(pos, convert, parent);
            if (pos == 30 && !mInserted) {
                mInserted = true;
                mBase--;
                mCount++;
                notifyItemRangeInserted(0, 1);
            }
            return row;
        }
    }
}
