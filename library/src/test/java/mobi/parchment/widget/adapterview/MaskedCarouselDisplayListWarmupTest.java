// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.STEP;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.View;
import mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.Stripe;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class MaskedCarouselDisplayListWarmupTest {
    private final MaskedCarouselTestSupport mHost = new MaskedCarouselTestSupport();

    @Test
    public void plainCardInheritsRtlAfterLayoutForDisplayListWarmup() {
        checkWarmCard(true);
    }

    @Test
    public void warmCardKeepsItsMeasurementWhenTheDirectionMatches() {
        checkWarmCard(false);
    }

    private void checkWarmCard(final boolean rtl) {
        mHost.mount(rtl);
        mHost.mCarousel.setItemViewCacheSize(3);
        mHost.mCarousel.setItemPrefetchEnabled(true);
        final LayoutManager<?> layout = mHost.host().sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        final int position = 2;
        final int width = layout.prefetchWidthMeasureSpec(position);
        final int height = layout.prefetchHeightMeasureSpec(position);
        assertTrue(
                recycler.prefetchStep(
                        mHost.mCarousel, position, width, height, Long.MAX_VALUE, true));
        final View cached = recycler.peekBoundView(position);
        assertTrue(cached instanceof CarouselWindow);
        final Stripe card = (Stripe) CarouselWindow.contentOf(cached);
        assertTrue(card.isLaidOut());
        assertFalse(card.isLayoutRequested());
        final int measures = card.mMeasures;
        final int displacement = rtl ? STEP : -STEP;
        assertEquals(displacement, mHost.host().scrollForInput(displacement));
        assertSame(card, mHost.source(position));
        mHost.openPreview(position, rtl);
        assertEquals(rtl ? measures + 1 : measures, card.mMeasures);
    }
}
