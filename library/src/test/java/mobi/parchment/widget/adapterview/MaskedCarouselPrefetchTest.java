// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.STEP;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import java.util.Arrays;
import mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.Cards;
import mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.FactoryCards;
import mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.StagedCards;
import mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.Stripe;
import mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.TrackedStripe;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class MaskedCarouselPrefetchTest {
    private final MaskedCarouselTestSupport mHost = new MaskedCarouselTestSupport();

    @Test
    public void prefetchedLegacyPreviewInLtr() {
        mHost.mount(false);
        mHost.prefetchNextPreview(mHost.mCards, false);
    }

    @Test
    public void prefetchedLegacyPreviewInRtl() {
        mHost.mount(true);
        mHost.prefetchNextPreview(mHost.mCards, true);
    }

    @Test
    public void ignoredTypesStayOnTheOrdinaryBindingPath() {
        final Cards cards = new IgnoredCards();
        mHost.mount(true, cards);
        mHost.assertPreview(1, true);
        mHost.mCarousel.setItemPrefetchEnabled(true);
        final LayoutManager<?> layout = mHost.host().sceneLayout();
        final int binds = cards.mBinds;
        layout.mPrefetch.prefetchAdjacent(STEP, Long.MAX_VALUE);
        assertEquals(binds, cards.mBinds);
        assertNull(layout.getAdapterViewManager().peekBoundView(2));
    }

    @Test
    public void stagedFirstPreviewInLtr() {
        assertFirstPreview(new StagedCards(), false);
    }

    @Test
    public void stagedFirstPreviewInRtl() {
        assertFirstPreview(new StagedCards(), true);
    }

    @Test
    public void typedFirstPreviewInLtr() {
        assertFirstPreview(new FactoryCards(), false);
    }

    @Test
    public void typedFirstPreviewInRtl() {
        assertFirstPreview(new FactoryCards(), true);
    }

    private void assertFirstPreview(final FactoryCards cards, final boolean rtl) {
        mHost.mount(rtl, cards);
        final Stripe preview = mHost.openPreview(1, rtl);
        assertTrue(preview instanceof TrackedStripe);
        assertEquals(1, preview.mBinds);
        if (cards instanceof StagedCards) {
            assertEquals(Arrays.asList("bind 1"), ((TrackedStripe) preview).mEvents);
        } else {
            assertTrue(((TrackedStripe) preview).mEvents.isEmpty());
        }
    }

    @Test
    public void prefetchedLegacyPreviewReusesTheDonorContent() {
        mHost.mount(false);
        final Stripe donor = mHost.recycleDonor();
        assertSame(donor, mHost.prefetchNextPreview(mHost.mCards, false));
    }

    @Test
    public void stagedPrefetchRebindsDetachedContentAndReleasesItExactlyOnce() {
        final StagedCards cards = new StagedCards();
        mHost.mount(true, cards);
        final TrackedStripe donor = (TrackedStripe) mHost.recycleDonor();
        assertEquals(Arrays.asList("bind 6", "unbind"), donor.mEvents);
        assertSame(donor, mHost.prefetchNextPreview(cards, true));
        assertEquals(Arrays.asList("bind 6", "unbind", "bind 2"), donor.mEvents);
        mHost.mCarousel.setAdapter(null);
        assertNull(donor.getParent());
        assertEquals(
                Arrays.asList("bind 6", "unbind", "bind 2", "unbind", "release"), donor.mEvents);
    }

    @Test
    public void invalidatedPrefetchNeverPublishesTheOldPreview() {
        final RefreshingCards cards = new RefreshingCards();
        mHost.mount(false, cards);
        mHost.mCarousel.setItemViewCacheSize(3);
        mHost.mCarousel.setItemPrefetchEnabled(true);
        final LayoutManager<?> layout = mHost.host().sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        final int generation = recycler.bindingGeneration();
        cards.mRefresh = true;
        layout.mPrefetch.prefetchAdjacent(-STEP, Long.MAX_VALUE);
        assertFalse(cards.mRefresh);
        assertTrue(generation != recycler.bindingGeneration());
        assertNull(recycler.peekBoundView(2));
        assertNotNull(cards.mRetired);
        assertNull(cards.mRetired.getParent());
        assertEquals(Arrays.asList("bind 2", "unbind", "release"), cards.mRetired.mEvents);
        mHost.layout(320);
        assertEquals(-STEP, mHost.host().scrollForInput(-STEP));
        mHost.assertPreview(2, false);
        assertEquals(cards.getItemId(2), recycler.recordedId(mHost.tile(2)).longValue());
    }

    private static final class IgnoredCards extends FactoryCards implements StagedAdapter {
        @Override
        public int getItemViewType(final int position) {
            return IGNORE_ITEM_VIEW_TYPE;
        }

        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            throw new AssertionError("Ignored view type reached the staged binder");
        }
    }

    private static final class RefreshingCards extends Cards {
        private boolean mRefresh;
        private TrackedStripe mRetired;

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            if (!mRefresh || position != 2) return super.getView(position, convert, parent);
            mRefresh = false;
            mRetired = new TrackedStripe(parent.getContext(), this);
            final View card = super.getView(position, mRetired, parent);
            mRetired.mEvents.add("bind " + position);
            mBase += mCount;
            notifyDataSetChanged();
            return card;
        }
    }
}
