// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.test.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class MaskedCarouselTest {
    private static final int SOURCE = 0x19007;
    private static final int FULL_WIDTH = 242;
    private static final int PREVIEW_WIDTH = 48;
    private static final int STEP = 252;
    private final Cards mCards = new Cards();
    private MaskedCarouselView<Cards> mCarousel;
    private FrameLayout mScreen;

    @Test
    public void upcomingMediaUsesTheFullSourceWidthInLtrAndRtlWithoutBinding() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mount(rtl);
            final int binds = mCards.mBinds;
            final Forecast reader = new Forecast();
            final MediaForecastSubscription observation = mCarousel.observeUpcomingMedia(reader);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(binds, mCards.mBinds);
            assertEquals(2, reader.mLive.size());
            final MediaTarget next = reader.mLive.get(0);
            assertTrue(next.getPosition() > mCarousel.getLastVisiblePosition());
            assertEquals(mCards.getItemId(next.getPosition()), next.getItemId());
            assertEquals(source(1).getWidth(), next.getWidthPixels());
            assertEquals(source(1).getHeight(), next.getHeightPixels());
            observation.close();
            assertTrue(reader.mLive.isEmpty());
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

    @Test
    public void immediateRevealOpensTheLastAndFirstPreviewsInBothDirections() {
        mCards.mCount = 5;
        for (final boolean rtl : new boolean[] {false, true}) {
            mount(rtl);
            mCarousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
            mCarousel.setPreferredCardWidth(100);
            layout(508);
            final Stripe last = source(4);
            assertEquals(100, last.getWidth());
            assertEquals(PREVIEW_WIDTH, tile(4).getWidth());
            mCarousel.setSelection(2);
            mCarousel.scrollToPosition(4);
            layout(508);
            assertSame(last, source(4));
            assertEquals(100, tile(4).getWidth());
            assertEquals(rtl ? -110 : 110, mCarousel.getScrollOffsetPixels());
            assertEquals(2, mCarousel.getSelectedItemPosition());
            assertEquals(PREVIEW_WIDTH, tile(0).getWidth());
            mCarousel.scrollToPosition(0);
            layout(508);
            assertEquals(100, tile(0).getWidth());
            assertEquals(0, mCarousel.getScrollOffsetPixels());
        }
    }

    @Test
    public void immediateRevealMovesOnlyToTheNearestFullSlot() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mount(rtl);
            mCarousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
            mCarousel.setPreferredCardWidth(100);
            layout(508);
            final int sign = rtl ? -1 : 1;
            assertEquals(sign * 17, mCarousel.scrollByPixels(sign * 17));
            assertEquals(100, tile(2).getWidth());
            mCarousel.scrollToPosition(2);
            layout(508);
            assertEquals(sign * 17, mCarousel.getScrollOffsetPixels());
            assertTrue(tile(4).getWidth() < 100);
            mCarousel.scrollToPosition(4);
            layout(508);
            assertEquals(100, tile(4).getWidth());
            assertEquals(sign * 110, mCarousel.getScrollOffsetPixels());
        }
    }

    @Test
    public void pendingCarouselRevealFollowsTheCardAcrossAnInsertion() {
        for (final boolean rtl : new boolean[] {false, true}) {
            final Cards cards = new Cards();
            mount(rtl, cards);
            final long id = cards.getItemId(1);
            assertEquals(PREVIEW_WIDTH, tile(1).getWidth());
            mCarousel.scrollToPosition(1);
            cards.mBase--;
            cards.mCount++;
            cards.notifyItemRangeInserted(0, 1);
            layout(320);
            assertEquals(id, cards.getItemId(mCarousel.getPositionForView(source(2))));
            assertEquals(FULL_WIDTH, tile(2).getWidth());
            assertEquals((rtl ? -2 : 2) * STEP, mCarousel.getScrollOffsetPixels());
        }
    }

    @Test
    public void removingTheCarouselAdapterDuringRefreshedIdLookupStopsTheReveal() {
        final RefreshAndRemove cards = new RefreshAndRemove();
        mount(false, cards);
        cards.mHost = mCarousel;
        final LayoutManager<?> layout = host().sceneLayout();
        cards.unregisterDataSetObserver(layout.mObserver);
        cards.registerDataSetObserver(layout.mObserver);
        mCarousel.scrollToPosition(30);
        layout(320);
        layout(320);
        assertNull(mCarousel.getAdapter());
        assertEquals(0, mCarousel.getChildCount());
        assertFalse(layout.mRequests.hasPendingReveal());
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

    @Test
    public void offscreenRevealFollowsTheCardWhenBindingItInsertsAnEarlierItem() {
        for (final boolean rtl : new boolean[] {false, true}) {
            final InsertingCards cards = new InsertingCards();
            mount(rtl, cards);
            final long id = cards.getItemId(30);
            mCarousel.scrollToPosition(30);
            layout(320);
            assertEquals(id, cards.getItemId(mCarousel.getPositionForView(source(31))));
            assertEquals(FULL_WIDTH, tile(31).getWidth());
            assertEquals((rtl ? -31 : 31) * STEP, mCarousel.getScrollOffsetPixels());
        }
    }

    @Test
    public void offscreenRevealOpensAtTheFirstFullSlotAcrossViewportChanges() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mount(rtl);
            mCarousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
            mCarousel.setPreferredCardWidth(100);
            layout(508);
            final int sign = rtl ? -1 : 1;
            mCarousel.scrollToPosition(30);
            layout(508);
            assertEquals(sign * 3300, mCarousel.getScrollOffsetPixels());
            assertEquals(100, tile(30).getWidth());
            mCarousel.scrollToPosition(29);
            layout(398);
            assertEquals(sign * 3190, mCarousel.getScrollOffsetPixels());
            assertEquals(100, tile(29).getWidth());
            mCarousel.scrollToPosition(78);
            layout(508);
            assertEquals(sign * 8360, mCarousel.getScrollOffsetPixels());
            assertEquals(100, tile(78).getWidth());
        }
    }

    @Test
    public void pendingRevealCanOpenADrawnCardWhileChangingPresets() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mount(rtl);
            mCarousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
            mCarousel.setPreferredCardWidth(100);
            layout(508);
            mCarousel.scrollToPosition(4);
            mCarousel.setPreset(MaskedCarouselView.Preset.HERO);
            layout(320);
            assertEquals(FULL_WIDTH, tile(4).getWidth());
            assertEquals((rtl ? -4 : 4) * STEP, mCarousel.getScrollOffsetPixels());
        }
    }

    @Test
    public void aRevealUsesTheCurrentPaddingWhenTheAvailableWidthIsUnchanged() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mount(rtl);
            mCarousel.setPadding(13, 3, 7, 5);
            mCarousel.scrollToPosition(1);
            layout(320);
            assertEquals(rtl ? -STEP : STEP, mCarousel.getScrollOffsetPixels());
            assertEquals(FULL_WIDTH, tile(1).getWidth());
        }
    }

    @Test
    public void anExplicitOffsetDuringResizeMatchesPlacementAfterResize() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mount(rtl);
            layout(420);
            mCarousel.scrollToPositionWithOffset(36, 39);
            layout(420);
            final long expected = mCarousel.getScrollOffsetPixels();
            final int left = tile(36).getLeft();
            final int width = tile(36).getWidth();
            mount(rtl);
            mCarousel.scrollToPositionWithOffset(36, 39);
            layout(420);
            assertEquals(expected, mCarousel.getScrollOffsetPixels());
            assertEquals(left, tile(36).getLeft());
            assertEquals(width, tile(36).getWidth());
        }
    }

    @Test
    public void swappedPaddingKeepsBothFullAndPartlyExposedCardsInTheSameSlots() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mount(rtl);
            mCarousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
            mCarousel.setPreferredCardWidth(100);
            layout(508);
            final int sign = rtl ? -1 : 1;
            assertEquals(sign * 17, mCarousel.scrollByPixels(sign * 17));
            final Stripe full = source(2);
            final Stripe clipped = source(4);
            assertEquals(100, tile(2).getWidth());
            assertTrue(tile(4).getWidth() < 100);
            mCarousel.setPadding(13, 3, 7, 5);
            mCarousel.scrollToPosition(2);
            layout(508);
            assertEquals(sign * 17, mCarousel.getScrollOffsetPixels());
            assertSame(full, source(2));
            mCarousel.setPadding(7, 3, 13, 5);
            mCarousel.scrollToPosition(4);
            layout(508);
            assertEquals(sign * 110, mCarousel.getScrollOffsetPixels());
            assertSame(clipped, source(4));
            assertEquals(100, tile(4).getWidth());
        }
    }

    @Test
    public void shrinkingTheViewportKeepsTheFocusedCardAtItsScaledOffset() {
        for (final boolean rtl : new boolean[] {false, true}) {
            final Cards cards = new Cards();
            cards.mTouchFocusable = true;
            mount(rtl, cards);
            layout(520);
            final int sign = rtl ? -1 : 1;
            final Stripe focused = source(0);
            assertTrue(focused.requestFocus());
            assertEquals(sign * 120, mCarousel.scrollByPixels(sign * 120));
            layout(150);
            assertTrue(focused.isFocused());
            assertSame(focused, source(0));
            assertEquals(57, tile(0).getWidth());
            assertEquals(sign * 23, mCarousel.getScrollOffsetPixels());
        }
    }

    @Test
    public void offsetPlacementUsesTheExposedMaskEdgeInBothLayoutDirections() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mount(rtl);
            mCarousel.scrollToPositionWithOffset(36, 39);
            layout(320);
            assertEquals(46, tile(36).getLeft());
            final long before = mCarousel.getScrollOffsetPixels();
            assertEquals(rtl, before < 0);
            assertEquals(18, mCarousel.scrollByPixels(18));
            assertEquals(before + 18, mCarousel.getScrollOffsetPixels());
        }
    }

    @Test
    public void stripsOpenByCroppingTheSameSourcePixelsWithoutRescalingOrRebinding() {
        mount(false);
        final Stripe card = source(1);
        assertEquals(242, card.getMeasuredWidth());
        assertEquals(242, card.getWidth());
        assertEquals(48, tile(1).getWidth());
        assertEquals(259, tile(1).getLeft());
        assertPixel(1, 1);
        assertPixel(1, tile(1).getWidth() - 3);
        final int binds = mCards.mBinds;
        final int measures = card.mMeasures;
        assertEquals(-126, host().scrollForInput(-126));
        assertSame(card, source(1));
        assertEquals(145, tile(1).getWidth());
        assertEquals(242, card.getWidth());
        assertEquals(measures, card.mMeasures);
        assertTrue(mCards.mBinds <= binds + 1);
        assertPixel(1, 1);
        assertPixel(1, tile(1).getWidth() - 3);
        host().scrollForInput(-126);
        assertEquals(242, tile(1).getWidth());
        assertPixel(1, 1);
        assertPixel(1, tile(1).getWidth() - 3);
        host().scrollForInput(-30000);
        assertEquals(242, tile(79).getWidth());
        assertEquals(307, tile(79).getRight());
        assertPixel(79, 1);
    }

    @Test
    public void previewExposureUsesTheFullAdapterCardAsItsDenominator() {
        mount(false);
        final Object info =
                org.robolectric.util.ReflectionHelpers.getField(mCarousel, "mAttachInfo");
        org.robolectric.util.ReflectionHelpers.setField(info, "mWindowVisibility", View.VISIBLE);
        final PreviewExposure events = new PreviewExposure();
        final TileExposureSubscription watch = mCarousel.observeTileExposure(0, 0, events);
        shadowOf(Looper.getMainLooper()).idle();
        final TileExposure preview = events.mPreview;
        assertNotNull(preview);
        assertEquals(tile(1).getWidth(), preview.getVisibleBounds().width());
        assertEquals(
                (double) tile(1).getWidth() / source(1).getWidth(),
                preview.getVisibleFraction(),
                .000001);
        watch.close();
    }

    private static final class PreviewExposure implements OnTileExposureListener {
        private TileExposure mPreview;

        @Override
        public void onTileEntered(final TileExposure tile) {
            if (tile.getPosition() == 1) mPreview = tile;
        }

        @Override
        public void onTileExited(final TileExposure tile) {}
    }

    @Test
    public void realHitAndAccessibilityBoundsAgreeWithTheExposedPreviewAndGap() {
        mount(false);
        tap(264);
        assertEquals(1, mCards.mClicked);
        mCards.mClicked = -1;
        tap(254);
        assertEquals(-1, mCards.mClicked);
        final Stripe source = source(1);
        final Rect bounds = new Rect();
        source.createAccessibilityNodeInfo().getBoundsInScreen(bounds);
        final int[] origin = new int[2];
        mCarousel.getLocationOnScreen(origin);
        assertEquals(origin[0] + 259, bounds.left);
        assertEquals(origin[0] + 307, bounds.right);
        assertTrue(source.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
        assertEquals(1, mCards.mClicked);
    }

    @Test
    public void rtlPutsThePreviewAtThePhysicalLeftAndMovesToLaterItemsWithRightwardDrag() {
        mount(true);
        assertEquals(View.LAYOUT_DIRECTION_RTL, mCarousel.getLayoutDirection());
        assertEquals(7, tile(1).getLeft());
        assertEquals(48, tile(1).getWidth());
        tap(11);
        assertEquals(1, mCards.mClicked);
        host().scrollForInput(252);
        assertEquals(242, tile(1).getWidth());
        source(1).setFocusableInTouchMode(true);
        source(2).setFocusableInTouchMode(true);
        assertTrue(source(1).requestFocus());
        assertTrue(
                mCarousel.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)));
        assertEquals(2, mCarousel.getPositionForView(mCarousel.findFocus()));
    }

    @Test
    public void focalAndClippedCardsInheritRtlDuringMeasurementAndLayout() {
        mount(true);
        final Stripe focal = source(0);
        final Stripe preview = source(1);
        assertDirection(focal, View.LAYOUT_DIRECTION_RTL);
        assertDirection(preview, View.LAYOUT_DIRECTION_RTL);
        assertEquals(242, focal.getWidth());
        assertEquals(focal.getWidth(), preview.getMeasuredWidth());
        assertEquals(48, tile(1).getWidth());
        assertPixel(1, 1);
        final int measures = preview.mMeasures;
        final int layouts = preview.mLayouts;
        assertEquals(126, host().scrollForInput(126));
        assertSame(preview, source(1));
        assertEquals(145, tile(1).getWidth());
        assertEquals(242, preview.getWidth());
        assertEquals(measures, preview.mMeasures);
        assertEquals(layouts, preview.mLayouts);
        assertDirection(preview, View.LAYOUT_DIRECTION_RTL);
        assertPixel(1, 1);
    }

    @Test
    public void cardsKeepTheirExplicitDirectionInsideAnOppositeFacingWindow() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mCards.mDirection = rtl ? View.LAYOUT_DIRECTION_LTR : View.LAYOUT_DIRECTION_RTL;
            mount(rtl);
            assertDirection(source(0), mCards.mDirection);
            assertDirection(source(1), mCards.mDirection);
        }
    }

    private static void assertDirection(final Stripe card, final int expected) {
        assertEquals(expected, card.mMeasuredDirection);
        assertEquals(expected, card.getLayoutDirection());
    }

    @Test
    public void prefetchedLegacyPreviewInLtr() {
        mount(false);
        prefetchNextPreview(mCards, false);
    }

    @Test
    public void prefetchedLegacyPreviewInRtl() {
        mount(true);
        prefetchNextPreview(mCards, true);
    }

    private Stripe prefetchNextPreview(final Cards cards, final boolean rtl) {
        mCarousel.setItemViewCacheSize(3);
        mCarousel.setItemPrefetchEnabled(true);
        final LayoutManager<?> layout = host().sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        final int displacement = rtl ? STEP : -STEP;
        final int logicalDisplacement = layout.axisDelta(displacement);
        final int position = 2;
        assertNull(layout.getViewForPosition(position));
        assertEquals(position, layout.mPrefetch.adjacentPosition(logicalDisplacement));
        assertNull(recycler.peekBoundView(position));
        final int binds = cards.mBinds;
        layout.mPrefetch.prefetchAdjacent(logicalDisplacement, Long.MAX_VALUE);
        final View cached = recycler.peekBoundView(position);
        assertNotNull(cached);
        assertNull(cached.getParent());
        final View content = CarouselWindow.contentOf(cached);
        assertEquals(binds + 1, cards.mBinds);
        assertEquals(FULL_WIDTH, content.getMeasuredWidth());
        assertEquals(displacement, host().scrollForInput(displacement));
        assertNull(recycler.peekBoundView(position));
        assertSame(cached, tile(position));
        assertSame(content, source(position));
        assertEquals(binds + 1, cards.mBinds);
        return openPreview(position, rtl);
    }

    @Test
    @Config(sdk = 35)
    public void plainCardInheritsRtlAfterLayoutForDisplayListWarmup() {
        checkWarmCard(true);
    }

    @Test
    @Config(sdk = 35)
    public void warmCardKeepsItsMeasurementWhenTheDirectionMatches() {
        checkWarmCard(false);
    }

    private void checkWarmCard(final boolean rtl) {
        mount(rtl);
        mCarousel.setItemViewCacheSize(3);
        mCarousel.setItemPrefetchEnabled(true);
        final LayoutManager<?> layout = host().sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        final int position = 2;
        final int width = layout.prefetchWidthMeasureSpec(position);
        final int height = layout.prefetchHeightMeasureSpec(position);
        assertTrue(recycler.prefetchStep(mCarousel, position, width, height, Long.MAX_VALUE, true));
        final View cached = recycler.peekBoundView(position);
        assertTrue(cached instanceof CarouselWindow);
        final Stripe card = (Stripe) CarouselWindow.contentOf(cached);
        assertTrue(card.isLaidOut());
        assertFalse(card.isLayoutRequested());
        final int measures = card.mMeasures;
        final int displacement = rtl ? STEP : -STEP;
        assertEquals(displacement, host().scrollForInput(displacement));
        assertSame(card, source(position));
        openPreview(position, rtl);
        assertEquals(rtl ? measures + 1 : measures, card.mMeasures);
    }

    @Test
    public void ignoredTypesStayOnTheOrdinaryBindingPath() {
        final Cards cards = new IgnoredCards();
        mount(true, cards);
        assertPreview(1, true);
        mCarousel.setItemPrefetchEnabled(true);
        final LayoutManager<?> layout = host().sceneLayout();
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
        mount(rtl, cards);
        final Stripe preview = openPreview(1, rtl);
        assertTrue(preview instanceof TrackedStripe);
        assertEquals(1, preview.mBinds);
        if (cards instanceof StagedCards) {
            assertEquals(Arrays.asList("bind 1"), ((TrackedStripe) preview).mEvents);
        } else {
            assertTrue(((TrackedStripe) preview).mEvents.isEmpty());
        }
    }

    private Stripe openPreview(final int position, final boolean rtl) {
        assertPreview(position, rtl);
        final View window = tile(position);
        final Stripe card = source(position);
        final int binds = card.mBinds;
        final int measures = card.mMeasures;
        final int layouts = card.mLayouts;
        final int drag = rtl ? STEP / 2 : -STEP / 2;
        assertEquals(drag, host().scrollForInput(drag));
        assertSame(window, tile(position));
        assertSame(card, source(position));
        assertEquals(145, window.getWidth());
        assertEquals(FULL_WIDTH, card.getWidth());
        assertEquals(binds, card.mBinds);
        assertEquals(measures, card.mMeasures);
        assertEquals(layouts, card.mLayouts);
        assertPixel(position, 1);
        return card;
    }

    private void assertPreview(final int position, final boolean rtl) {
        final View window = tile(position);
        assertTrue("Preview was " + window.getClass().getName(), window instanceof CarouselWindow);
        final Stripe card = source(position);
        assertNotNull(card);
        assertSame(mCarousel, window.getParent());
        assertSame(card, CarouselWindow.contentOf(window));
        assertSame(window, card.getParent());
        assertEquals(position, card.mPosition);
        assertEquals(FULL_WIDTH, window.getMeasuredWidth());
        assertEquals(FULL_WIDTH, card.getMeasuredWidth());
        assertEquals(FULL_WIDTH, card.getWidth());
        assertEquals(PREVIEW_WIDTH, window.getWidth());
        assertEquals(rtl ? 7 : 259, window.getLeft());
        assertEquals((PREVIEW_WIDTH - FULL_WIDTH) / 2, card.getLeft());
        assertDirection(card, rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        assertPixel(position, 1);
        assertPixel(position, PREVIEW_WIDTH - 3);
    }

    @Test
    public void prefetchedLegacyPreviewReusesTheDonorContent() {
        mount(false);
        final Stripe donor = recycleDonor();
        assertSame(donor, prefetchNextPreview(mCards, false));
    }

    @Test
    public void stagedPrefetchRebindsDetachedContentAndReleasesItExactlyOnce() {
        final StagedCards cards = new StagedCards();
        mount(true, cards);
        final TrackedStripe donor = (TrackedStripe) recycleDonor();
        assertEquals(Arrays.asList("bind 6", "unbind"), donor.mEvents);
        assertSame(donor, prefetchNextPreview(cards, true));
        assertEquals(Arrays.asList("bind 6", "unbind", "bind 2"), donor.mEvents);
        mCarousel.setAdapter(null);
        assertNull(donor.getParent());
        assertEquals(
                Arrays.asList("bind 6", "unbind", "bind 2", "unbind", "release"), donor.mEvents);
    }

    private Stripe recycleDonor() {
        final LayoutManager<?> layout = host().sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        final int width = layout.prefetchWidthMeasureSpec(6);
        final int height = layout.prefetchHeightMeasureSpec(6);
        final View donor = recycler.getView(mCarousel, 6, width, height);
        final Stripe content = (Stripe) CarouselWindow.contentOf(donor);
        recycler.recycle(donor);
        assertNull(content.getParent());
        return content;
    }

    @Test
    public void invalidatedPrefetchNeverPublishesTheOldPreview() {
        final RefreshingCards cards = new RefreshingCards();
        mount(false, cards);
        mCarousel.setItemViewCacheSize(3);
        mCarousel.setItemPrefetchEnabled(true);
        final LayoutManager<?> layout = host().sceneLayout();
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
        layout(320);
        assertEquals(-STEP, host().scrollForInput(-STEP));
        assertPreview(2, false);
        assertEquals(cards.getItemId(2), recycler.recordedId(tile(2)).longValue());
    }

    @Test
    public void aFocusedStableCardSurvivesTheThresholdAndAnInsertBeforeIt() {
        mCards.mTouchFocusable = true;
        mount(false);
        mCarousel.setPreferredCardWidth(100);
        mCarousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
        layout(400);
        host().scrollForInput(-1100);
        final int pos = host().getFirstVisiblePosition() + 1;
        assertTrue(source(pos).requestFocus());
        final long id = mCards.getItemId(pos);
        layout(250);
        final int after = mCarousel.getPositionForView(mCarousel.findFocus());
        assertEquals(id, mCards.getItemId(after));
        assertTrue(tile(after).getWidth() > 0);
        mCards.mBase--;
        mCards.mCount++;
        mCards.notifyItemRangeInserted(0, 1);
        layout(250);
        assertEquals(id, mCards.getItemId(mCarousel.getPositionForView(mCarousel.findFocus())));
        host().scrollForInput(-1000000);
        assertTrue(mCards.mBinds < 35);
        mCards.mCount = 1;
        mCards.notifyDataSetChanged();
        layout(250);
        assertEquals(230, tile(0).getWidth());
        assertEquals(230, source(0).getMeasuredWidth());
    }

    @Test
    public void continuousDragMovesMaskEdgesWithoutRebindingOrRelayingOutTheSameContent() {
        mount(false);
        final Stripe photo = source(1);
        final int layouts = photo.mLayouts;
        final int measures = photo.mMeasures;
        final int binds = mCards.mBinds;
        final Rect authored = new Rect(4, 0, 238, 80);
        photo.setClipBounds(authored);
        for (int i = 0; i < 120; i++) host().scrollForInput(-2);
        assertSame(photo, source(1));
        assertEquals(layouts, photo.mLayouts);
        assertEquals(measures, photo.mMeasures);
        assertTrue(mCards.mBinds <= binds + 1);
        assertEquals(authored, photo.getClipBounds());
        host().scrollForInput(-20000);
        assertEquals(authored, photo.getClipBounds());
        assertTrue(mCards.mReused > 0);
    }

    @Test
    public void semanticAccessibilityForwardUsesTheNextAdapterCardsInRtl() {
        mount(true);
        final AccessibilityNodeInfo node = mCarousel.createAccessibilityNodeInfo();
        assertTrue(
                node.getActionList()
                        .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD));
        assertFalse(
                node.getActionList()
                        .contains(
                                AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD));
        assertTrue(
                node.getActionList()
                        .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT));
        assertTrue(
                mCarousel.performAccessibilityAction(
                        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null));
        assertTrue(host().getFirstVisiblePosition() > 0);
        assertTrue(
                mCarousel.performAccessibilityAction(
                        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null));
        assertEquals(0, host().getFirstVisiblePosition());
    }

    @Test
    public void partiallyMaskedCardOffersOnlyExposedKeyboardTargets() {
        mCards.mControls = true;
        mount(false);
        final View preview = tile(1);
        final Controls controls = (Controls) CarouselWindow.contentOf(preview);
        final ArrayList<View> candidates = preview.getFocusables(View.FOCUS_FORWARD);
        assertFalse(
                "leading control is entirely outside the preview",
                candidates.contains(controls.mLeading));
        assertTrue(candidates.contains(controls.mCenter));
        assertTrue(preview.requestFocus(View.FOCUS_FORWARD));
        assertSame(controls.mCenter, mCarousel.findFocus());
        host().scrollForInput(-252);
        assertTrue(preview.getFocusables(View.FOCUS_FORWARD).contains(controls.mLeading));
    }

    @Test
    public void largerSystemTextKeepsItsFullLayoutAndReducedMotionTracksTheDrag() {
        RuntimeEnvironment.setFontScale(1.8f);
        Settings.Global.putFloat(
                RuntimeEnvironment.getApplication().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE,
                0f);
        mCards.mControls = true;
        mount(false);
        final Controls controls = (Controls) CarouselWindow.contentOf(tile(1));
        assertTrue(controls.mLabel.getTextSize() > 20f);
        final int labelWidth = controls.mLabel.getWidth();
        final int lineCount = controls.mLabel.getLineCount();
        assertEquals(242, labelWidth);
        host().scrollForInput(-126);
        assertEquals(145, tile(1).getWidth());
        assertEquals(labelWidth, controls.mLabel.getWidth());
        assertEquals(lineCount, controls.mLabel.getLineCount());
        host().scrollForInput(-126);
        assertEquals(242, tile(1).getWidth());
        assertSame(controls, CarouselWindow.contentOf(tile(1)));
    }

    @Test
    public void itemListenersAndSelectionExposeTheSourceRow() {
        mount(false);
        final Callbacks listeners = new Callbacks();
        mCarousel.setOnItemClickListener(listeners);
        mCarousel.setOnItemLongClickListener(listeners);
        mCarousel.setOnItemSelectedListener(listeners);
        mCarousel.setSelection(1);
        layout(320);
        final Stripe card = source(1);
        assertSame(card, mCarousel.getSelectedView());
        assertSame(card, listeners.mSelected);
        assertTrue(mCarousel.performItemClick(tile(1), 1, mCards.getItemId(1)));
        assertSame(card, listeners.mClicked);
        assertTrue(mCarousel.onLongClick(tile(1)));
        assertSame(card, listeners.mHeld);
    }

    @Test
    public void parcelledStableSelectionAndHalfOpenCropSurviveInsertionAndRecreation() {
        mount(true);
        mCarousel.setSelection(16);
        layout(320);
        host().scrollForInput(93);
        final int first = host().getFirstVisiblePosition();
        final Rect before = new Rect();
        tile(first).getHitRect(before);
        final StableLayoutManagerState saved =
                (StableLayoutManagerState) host().onSaveInstanceState();
        final Parcel parcel = Parcel.obtain();
        final StableLayoutManagerState copy;
        try {
            saved.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            copy = StableLayoutManagerState.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
        final long selection = mCarousel.getSelectedItemId();
        mScreen.removeView(mCarousel);
        mCards.mBase--;
        mCards.mCount++;
        mount(true);
        host().onRestoreInstanceState(copy);
        layout(320);
        final Rect restored = new Rect();
        tile(first + 1).getHitRect(restored);
        assertEquals(selection, mCarousel.getSelectedItemId());
        assertEquals(before, restored);
    }

    @Test
    public void publicConfigurationReadsStyledAttributesAndDocumentsFiniteDefaults() {
        final Context context = RuntimeEnvironment.getApplication();
        final MaskedCarouselView<Cards> defaults = new MaskedCarouselView<>(context);
        assertEquals(MaskedCarouselView.Preset.HERO, defaults.getPreset());
        assertEquals(180, defaults.getPreferredCardWidth());
        final View inflated =
                LayoutInflater.from(context)
                        .inflate(R.layout.masked_carousel_multi, new FrameLayout(context), false);
        final MaskedCarouselView<Cards> carousel = inflated.findViewById(R.id.masked_carousel);
        assertEquals(MaskedCarouselView.Preset.MULTI_BROWSE, carousel.getPreset());
        assertEquals(99, carousel.getPreferredCardWidth());
        org.junit.Assert.assertThrows(IllegalArgumentException.class, new BadWidth(carousel));
    }

    @Test
    public void verticalCarouselSupportsRealDragFlingMomentumScrollStatesEdgesNestedAndAutoPlay() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecordingNestedParent nestedParent = new RecordingNestedParent(activity);
        activity.setContentView(nestedParent);

        final MaskedCarouselView<Cards> carousel = new MaskedCarouselView<>(activity);
        carousel.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        final List<Integer> edgeGravities = new ArrayList<>();
        // Install edge factory before switching to vertical to verify dynamic axis update.
        carousel.setEdgeEffectFactory((host, gravity) -> {
            edgeGravities.add(gravity);
            return new EdgeEffect(host.getContext());
        });
        carousel.setVertical(true);
        carousel.setPreset(MaskedCarouselView.Preset.HERO);
        carousel.setAdapter(mCards);
        nestedParent.addView(carousel, new FrameLayout.LayoutParams(200, 400));
        shadowOf(Looper.getMainLooper()).idle();
        layoutSize(carousel, 200, 400);
        final Object attachInfo = ReflectionHelpers.getField(carousel, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
        }

        // Verify vertical overscroll at top pulls Gravity.TOP (never Gravity.LEFT) and dispatches
        // vertical nested scroll axis to parent.
        nestedParent.mAcceptNested = false;
        performSwipe(carousel, false, 100f, 100f, 220f, 4, 15L, true);
        assertEquals(0L, carousel.getScrollOffsetPixels());
        assertTrue(edgeGravities.contains(Gravity.TOP));
        assertFalse(edgeGravities.contains(Gravity.LEFT));

        nestedParent.mAcceptNested = true;
        nestedParent.mStartedAxes.clear();
        nestedParent.mPreScrollDy = 0;
        performSwipe(carousel, false, 100f, 340f, 240f, 3, 20L, true);
        assertTrue(nestedParent.mStartedAxes.contains(View.SCROLL_AXIS_VERTICAL));
        assertFalse(nestedParent.mStartedAxes.contains(View.SCROLL_AXIS_HORIZONTAL));
        assertTrue(nestedParent.mPreScrollDy > 0);
        nestedParent.mAcceptNested = false;

        // Reset to top and verify real drag + fling momentum, ScrollState transitions, and
        // CarouselAutoPlayController pause-on-drag.
        carousel.scrollToPosition(0);
        layoutSize(carousel, 200, 400);
        final List<ScrollState> states = new ArrayList<>();
        carousel.addOnScrollListener(
                new OnScrollListener() {
                    @Override
                    public void onScrolled(
                            final AbstractAdapterView<?, ?> view, final int displacement) {}

                    @Override
                    public void onScrollStateChanged(
                            final AbstractAdapterView<?, ?> view, final ScrollState state) {
                        states.add(state);
                    }
                });
        final CarouselAutoPlayController autoPlay = new CarouselAutoPlayController();
        autoPlay.setPauseOnReducedMotion(false);
        autoPlay.setPauseOnTalkBack(false);
        autoPlay.attach(carousel);
        assertTrue(autoPlay.isRunning());

        final long downTime = SystemClock.uptimeMillis();
        dispatchTouch(carousel, downTime, downTime, MotionEvent.ACTION_DOWN, 100f, 360f);
        dispatchTouch(carousel, downTime, downTime + 10L, MotionEvent.ACTION_MOVE, 100f, 320f);
        assertFalse("Auto-play must pause immediately on vertical drag", autoPlay.isRunning());
        dispatchTouch(carousel, downTime, downTime + 20L, MotionEvent.ACTION_MOVE, 100f, 280f);
        dispatchTouch(carousel, downTime, downTime + 30L, MotionEvent.ACTION_MOVE, 100f, 240f);
        dispatchTouch(carousel, downTime, downTime + 40L, MotionEvent.ACTION_MOVE, 100f, 200f);
        final long scrollAtRelease = carousel.getScrollOffsetPixels();
        assertTrue(scrollAtRelease > 100L);
        assertEquals(ScrollState.dragging, carousel.currentScrollState());

        dispatchTouch(carousel, downTime, downTime + 45L, MotionEvent.ACTION_UP, 100f, 180f);
        assertEquals(ScrollState.settling, carousel.currentScrollState());
        driveToRest(carousel, 200, 400);

        final long scrollAfterFling = carousel.getScrollOffsetPixels();
        assertTrue(
                "Vertical fling must carry momentum past release ("
                        + scrollAfterFling
                        + " <= "
                        + scrollAtRelease
                        + ")",
                scrollAfterFling > scrollAtRelease + 100L);
        assertEquals(ScrollState.idle, carousel.currentScrollState());
        assertEquals(
                Arrays.asList(ScrollState.dragging, ScrollState.settling, ScrollState.idle),
                states);
        autoPlay.detach();
    }

    @Test
    public void verticalCarouselMultiTouchPointerLiftDoesNotTeleport() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final MaskedCarouselView<Cards> carousel = new MaskedCarouselView<>(activity);
        carousel.setVertical(true);
        carousel.setPreset(MaskedCarouselView.Preset.HERO);
        carousel.setAdapter(mCards);
        root.addView(carousel, new FrameLayout.LayoutParams(200, 400));
        shadowOf(Looper.getMainLooper()).idle();
        layoutSize(carousel, 200, 400);

        final long downTime = SystemClock.uptimeMillis();
        // Pointer 0 down and drag vertically past touch slop.
        dispatchTouch(carousel, downTime, downTime, MotionEvent.ACTION_DOWN, 100f, 350f);
        dispatchTouch(carousel, downTime, downTime + 10L, MotionEvent.ACTION_MOVE, 100f, 300f);
        assertTrue(carousel.getScrollOffsetPixels() > 0L);

        // Pointer 1 lands 200px higher on screen; both pointers move up 10px together.
        dispatchMultiTouch(
                carousel,
                downTime,
                downTime + 20L,
                MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                new int[] {0, 1},
                new float[] {100f, 100f},
                new float[] {300f, 100f});
        dispatchMultiTouch(
                carousel,
                downTime,
                downTime + 30L,
                MotionEvent.ACTION_MOVE,
                new int[] {0, 1},
                new float[] {100f, 100f},
                new float[] {290f, 90f});
        final long scrollBeforeLift = carousel.getScrollOffsetPixels();

        // Lift pointer 0 while pointer 1 stays down at y = 90.
        dispatchMultiTouch(
                carousel,
                downTime,
                downTime + 40L,
                MotionEvent.ACTION_POINTER_UP | (0 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                new int[] {0, 1},
                new float[] {100f, 100f},
                new float[] {290f, 90f});

        // Remaining pointer 1 moves up 20px (90 -> 70); scroll must advance by 20px, not 220px.
        dispatchMultiTouch(
                carousel,
                downTime,
                downTime + 50L,
                MotionEvent.ACTION_MOVE,
                new int[] {1},
                new float[] {100f},
                new float[] {70f});
        final long scrollAfterLiftMove = carousel.getScrollOffsetPixels();
        assertEquals(scrollBeforeLift + 20L, scrollAfterLiftMove);

        dispatchMultiTouch(
                carousel,
                downTime,
                downTime + 400L,
                MotionEvent.ACTION_UP,
                new int[] {1},
                new float[] {100f},
                new float[] {70f});
    }

    @Test
    public void verticalCarouselPassesTapsThroughToChildButtonAndInterceptsVerticalDrags() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final int[] buttonClicks = new int[1];
        final ButtonCards buttonCards = new ButtonCards(buttonClicks);
        final MaskedCarouselView<ButtonCards> carousel = new MaskedCarouselView<>(activity);
        carousel.setVertical(true);
        carousel.setPreset(MaskedCarouselView.Preset.FULL_SCREEN);
        carousel.setAdapter(buttonCards);
        root.addView(carousel, new FrameLayout.LayoutParams(200, 400));
        shadowOf(Looper.getMainLooper()).idle();
        layoutSize(carousel, 200, 400);

        // Tap inside child Button with minor sub-slop jitter delivers click without scrolling.
        final long tapDown = SystemClock.uptimeMillis();
        dispatchTouch(carousel, tapDown, tapDown, MotionEvent.ACTION_DOWN, 100f, 100f);
        dispatchTouch(carousel, tapDown, tapDown + 10L, MotionEvent.ACTION_MOVE, 100f, 102f);
        dispatchTouch(carousel, tapDown, tapDown + 20L, MotionEvent.ACTION_UP, 100f, 102f);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, buttonClicks[0]);
        assertEquals(0L, carousel.getScrollOffsetPixels());

        // Vertical drag starting on child Button past slop intercepts and scrolls without clicking.
        final long dragDown = tapDown + 100L;
        dispatchTouch(carousel, dragDown, dragDown, MotionEvent.ACTION_DOWN, 100f, 300f);
        dispatchTouch(carousel, dragDown, dragDown + 20L, MotionEvent.ACTION_MOVE, 100f, 250f);
        dispatchTouch(carousel, dragDown, dragDown + 40L, MotionEvent.ACTION_MOVE, 100f, 180f);
        dispatchTouch(carousel, dragDown, dragDown + 400L, MotionEvent.ACTION_UP, 100f, 180f);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, buttonClicks[0]);
        assertTrue(carousel.getScrollOffsetPixels() > 80L);
    }

    @Test
    public void dynamicHorizontalToVerticalToHorizontalOrientationToggleWorksNatively() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final MaskedCarouselView<Cards> carousel = new MaskedCarouselView<>(activity);
        carousel.setPreset(MaskedCarouselView.Preset.HERO);
        carousel.setAdapter(mCards);
        root.addView(carousel, new FrameLayout.LayoutParams(300, 300));
        shadowOf(Looper.getMainLooper()).idle();
        layoutSize(carousel, 300, 300);

        // 1. Starts HORIZONTAL: horizontal drag + fling works; vertical cross-axis ignored.
        assertFalse(carousel.isVertical());
        performSwipe(carousel, false, 150f, 260f, 140f, 3, 15L, true);
        assertEquals(0L, carousel.getScrollOffsetPixels());
        final long horizontalRelease =
                performSwipe(carousel, true, 150f, 260f, 120f, 4, 10L, false);
        assertEquals(ScrollState.settling, carousel.currentScrollState());
        driveToRest(carousel, 300, 300);
        assertTrue(carousel.getScrollOffsetPixels() > horizontalRelease + 50L);

        // 2. Toggle to VERTICAL: horizontal cross-axis ignored; vertical drag + fling works.
        carousel.setVertical(true);
        layoutSize(carousel, 300, 300);
        assertTrue(carousel.isVertical());
        assertTrue(carousel.canScrollVertically(1));
        assertFalse(carousel.canScrollHorizontally(1));
        carousel.scrollToPosition(0);
        layoutSize(carousel, 300, 300);
        performSwipe(carousel, true, 150f, 260f, 140f, 3, 15L, true);
        assertEquals(0L, carousel.getScrollOffsetPixels());
        final long verticalRelease = performSwipe(carousel, false, 150f, 260f, 120f, 4, 10L, false);
        assertEquals(ScrollState.settling, carousel.currentScrollState());
        driveToRest(carousel, 300, 300);
        assertTrue(carousel.getScrollOffsetPixels() > verticalRelease + 50L);

        // 3. Toggle back to HORIZONTAL: vertical cross-axis ignored; horizontal drag + fling works.
        carousel.setVertical(false);
        layoutSize(carousel, 300, 300);
        assertFalse(carousel.isVertical());
        assertTrue(carousel.canScrollHorizontally(1));
        assertFalse(carousel.canScrollVertically(1));
        carousel.scrollToPosition(0);
        layoutSize(carousel, 300, 300);
        performSwipe(carousel, false, 150f, 260f, 140f, 3, 15L, true);
        assertEquals(0L, carousel.getScrollOffsetPixels());
        final long secondHorizontalRelease =
                performSwipe(carousel, true, 150f, 260f, 120f, 4, 10L, false);
        assertEquals(ScrollState.settling, carousel.currentScrollState());
        driveToRest(carousel, 300, 300);
        assertTrue(carousel.getScrollOffsetPixels() > secondHorizontalRelease + 50L);
    }

    @Test
    public void uncontainedPixel8GeometryNeverSnapsBackwardAtEndAndIndicatorAgreesAtEveryStop() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final Cards cards = new Cards();
        cards.mCount = 5;
        final View inflated =
                activity.getLayoutInflater().inflate(R.layout.masked_carousel, root, false);
        final MaskedCarouselView<Cards> carousel = inflated.findViewById(R.id.masked_carousel);
        carousel.setPreset(MaskedCarouselView.Preset.UNCONTAINED);
        carousel.setPreferredCardWidth(525);
        carousel.setFocalSnapEnabled(true);
        carousel.setAdapter(cards);
        root.addView(carousel, new FrameLayout.LayoutParams(1080, 400));
        shadowOf(Looper.getMainLooper()).idle();
        layoutSize(carousel, 1080, 400);

        final MaskedCarouselLayout layout = (MaskedCarouselLayout) carousel.sceneLayout();
        assertEquals(10, layout.getCellSpacing());
        assertEquals(0L, carousel.focalOffsetForPosition(0));
        assertEquals(535L, carousel.focalOffsetForPosition(1));
        assertEquals(1070L, carousel.focalOffsetForPosition(2));
        assertEquals(1585L, carousel.focalOffsetForPosition(3));
        assertEquals(1585L, carousel.focalOffsetForPosition(4));

        // Verify focalPosition(focalScroll(pos)), projectedFocalScrollItem, and indicator agree at
        // every reachable focal stop (0..3).
        final int[] countAndPage = new int[2];
        final float[] offsetFrac = new float[1];
        for (int pos = 0; pos <= 3; pos++) {
            carousel.scrollToPositionWithOffset(pos, 0);
            layoutSize(carousel, 1080, 400);
            final long focalOffset = carousel.focalOffsetForPosition(pos);
            assertEquals(focalOffset, carousel.getScrollOffsetPixels());
            assertEquals(pos, carousel.getCurrentFocalPosition());
            assertEquals(pos, layout.projectedFocalScrollItem(0));
            assertEquals(0, layout.getFocalSnapDistance());
            assertTrue(carousel.readIndicatorPageState(countAndPage, offsetFrac));
            assertEquals(5, countAndPage[0]);
            assertEquals(pos, countAndPage[1]);
            assertEquals(0f, offsetFrac[0], 0.0001f);
        }

        // Verify intermediate midpoint on final partial span [1070, 1585] agrees across APIs.
        carousel.scrollToPosition(0);
        layoutSize(carousel, 1080, 400);
        carousel.scrollByPixels(1327);
        assertEquals(2, carousel.getCurrentFocalPosition());
        assertTrue(carousel.readIndicatorPageState(countAndPage, offsetFrac));
        assertEquals(2, countAndPage[1]);
        assertEquals(257f / 515f, offsetFrac[0], 0.001f);

        carousel.scrollByPixels(1);
        assertEquals(3, carousel.getCurrentFocalPosition());
        assertTrue(carousel.readIndicatorPageState(countAndPage, offsetFrac));
        assertEquals(2, countAndPage[1]);
        assertEquals(258f / 515f, offsetFrac[0], 0.001f);

        // Scroll to end (maxScroll = 1585) and release drag: must stay at 1585, NEVER snap back!
        carousel.scrollByPixels(5000);
        assertEquals(1585L, carousel.getScrollOffsetPixels());
        assertEquals(3, layout.projectedFocalScrollItem(0));
        assertEquals(1585L, carousel.focalOffsetForPosition(layout.projectedFocalScrollItem(0)));

        performSwipe(carousel, true, 200f, 600f, 520f, 2, 100L, true);
        driveToRest(carousel, 1080, 400);
        assertEquals(1585L, carousel.getScrollOffsetPixels());
        assertEquals(3, carousel.getCurrentFocalPosition());

        // Drag released past final midpoint (1450) snaps forward to maxScroll (1585), never back.
        carousel.scrollToPosition(0);
        layoutSize(carousel, 1080, 400);
        carousel.scrollByPixels(1400);
        final int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        final long downTime = SystemClock.uptimeMillis();
        dispatchTouch(carousel, downTime, downTime, MotionEvent.ACTION_DOWN, 600f, 200f);
        dispatchTouch(
                carousel,
                downTime,
                downTime + 100L,
                MotionEvent.ACTION_MOVE,
                600f - (50 + slop),
                200f);
        dispatchTouch(
                carousel,
                downTime,
                downTime + 450L,
                MotionEvent.ACTION_MOVE,
                600f - (50 + slop),
                200f);
        dispatchTouch(
                carousel,
                downTime,
                downTime + 500L,
                MotionEvent.ACTION_UP,
                600f - (50 + slop),
                200f);
        driveToRest(carousel, 1080, 400);
        assertEquals(1585L, carousel.getScrollOffsetPixels());
        assertEquals(3, carousel.getCurrentFocalPosition());
    }

    @Test
    public void twoItemCircularCenteredHeroNeverRendersDuplicateItemOnScreen() {
        final Cards twoCards = new Cards();
        twoCards.mCount = 2;
        mount(false, twoCards);
        mCarousel.setPadding(0, 0, 0, 0);
        mCarousel.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
        mCarousel.setCircularScroll(true);
        layoutSize(mCarousel, 300, 100);

        final int step = (int) mCarousel.focalOffsetForPosition(1);
        assertTrue(step > 0);
        assertDistinctTwoChildren(mCarousel);

        mCarousel.scrollByPixels(step);
        assertDistinctTwoChildren(mCarousel);

        mCarousel.scrollByPixels(-2 * step);
        assertDistinctTwoChildren(mCarousel);
    }

    private static void assertDistinctTwoChildren(final MaskedCarouselView<?> carousel) {
        assertEquals(2, carousel.getChildCount());
        final Set<Integer> positions = new HashSet<>();
        for (int i = 0; i < carousel.getChildCount(); i++) {
            final int pos = carousel.getPositionForView(carousel.getChildAt(i));
            assertTrue("Duplicate rendered adapter position: " + pos, positions.add(pos));
        }
        assertEquals(2, positions.size());
    }

    private static void layoutSize(final View view, final int width, final int height) {
        view.forceLayout();
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static void dispatchTouch(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void dispatchMultiTouch(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final int[] ids,
            final float[] xs,
            final float[] ys) {
        final int count = ids.length;
        final MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
        final MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            props[i] = new MotionEvent.PointerProperties();
            props[i].id = ids[i];
            props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = xs[i];
            coords[i].y = ys[i];
            coords[i].pressure = 1f;
            coords[i].size = 1f;
        }
        final MotionEvent event =
                MotionEvent.obtain(
                        downTime, eventTime, action, count, props, coords, 0, 0, 1f, 1f, 0, 0, 0,
                        0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static long performSwipe(
            final MaskedCarouselView<?> carousel,
            final boolean horizontal,
            final float fixedCross,
            final float startMain,
            final float endMain,
            final int steps,
            final long stepMillis,
            final boolean pauseBeforeUp) {
        final long downTime = SystemClock.uptimeMillis();
        dispatchTouch(
                carousel,
                downTime,
                downTime,
                MotionEvent.ACTION_DOWN,
                horizontal ? startMain : fixedCross,
                horizontal ? fixedCross : startMain);
        long t = downTime;
        for (int i = 1; i <= steps; i++) {
            t += stepMillis;
            final float main = startMain + (endMain - startMain) * ((float) i / steps);
            dispatchTouch(
                    carousel,
                    downTime,
                    t,
                    MotionEvent.ACTION_MOVE,
                    horizontal ? main : fixedCross,
                    horizontal ? fixedCross : main);
        }
        final long releaseScroll = carousel.getScrollOffsetPixels();
        final float upMain;
        if (pauseBeforeUp) {
            t += 400L;
            dispatchTouch(
                    carousel,
                    downTime,
                    t,
                    MotionEvent.ACTION_MOVE,
                    horizontal ? endMain : fixedCross,
                    horizontal ? fixedCross : endMain);
            t += 5L;
            upMain = endMain;
        } else {
            t += stepMillis;
            upMain = endMain + (endMain - startMain) / steps;
        }
        dispatchTouch(
                carousel,
                downTime,
                t,
                MotionEvent.ACTION_UP,
                horizontal ? upMain : fixedCross,
                horizontal ? fixedCross : upMain);
        return releaseScroll;
    }

    private static void driveToRest(
            final AbstractAdapterView<?, ?> view, final int width, final int height) {
        long now =
                Math.max(
                        view.mFramePipeline.currentFrameTimeNanos(),
                        ScrollAnimator.defaultNowNanos());
        for (int frame = 0; frame < 400; frame++) {
            if (view.currentScrollState() == ScrollState.idle) {
                break;
            }
            now += 8_333_333L;
            view.mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
        }
        shadowOf(Looper.getMainLooper()).idle();
        layoutSize(view, width, height);
    }

    private static final class RecordingNestedParent extends FrameLayout {
        boolean mAcceptNested;
        final List<Integer> mStartedAxes = new ArrayList<>();
        int mPreScrollDy;

        RecordingNestedParent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int nestedScrollAxes) {
            mStartedAxes.add(nestedScrollAxes);
            return mAcceptNested;
        }

        @Override
        public void onNestedPreScroll(
                final View target, final int dx, final int dy, final int[] consumed) {
            mPreScrollDy += dy;
            if (dy != 0) {
                consumed[1] = dy / 2;
            }
        }
    }

    private static final class ButtonCards extends BaseAdapter {
        private final int[] mClicks;

        ButtonCards(final int[] clicks) {
            mClicks = clicks;
        }

        @Override
        public int getCount() {
            return 10;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final FrameLayout container =
                    convertView instanceof FrameLayout
                            ? (FrameLayout) convertView
                            : createContainer(parent.getContext());
            return container;
        }

        private FrameLayout createContainer(final Context context) {
            final FrameLayout frame = new FrameLayout(context);
            final Button button = new Button(context);
            button.setOnClickListener(view -> mClicks[0]++);
            frame.addView(
                    button,
                    new FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT));
            return frame;
        }
    }

    private static final class BadWidth implements org.junit.function.ThrowingRunnable {
        private final MaskedCarouselView<?> mView;

        BadWidth(final MaskedCarouselView<?> view) {
            mView = view;
        }

        @Override
        public void run() {
            mView.setPreferredCardWidth(0);
        }
    }

    private static final class Callbacks
            implements AdapterView.OnItemSelectedListener,
                    AdapterView.OnItemClickListener,
                    AdapterView.OnItemLongClickListener {
        View mSelected;
        View mClicked;
        View mHeld;

        @Override
        public void onNothingSelected(final AdapterView<?> parent) {
            mSelected = null;
        }

        @Override
        public void onItemSelected(
                final AdapterView<?> parent, final View row, final int position, final long id) {
            mSelected = row;
        }

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View row, final int position, final long id) {
            mClicked = row;
        }

        @Override
        public boolean onItemLongClick(
                final AdapterView<?> parent, final View row, final int position, final long id) {
            mHeld = row;
            return true;
        }
    }

    private void assertPixel(final int pos, final int local) {
        final View row = tile(pos);
        final Bitmap bitmap =
                Bitmap.createBitmap(
                        mCarousel.getWidth(), mCarousel.getHeight(), Bitmap.Config.ARGB_8888);
        mCarousel.draw(new Canvas(bitmap));
        final int sourcePixel = (source(pos).getWidth() - row.getWidth()) / 2 + local;
        assertEquals(Stripe.color(sourcePixel), bitmap.getPixel(row.getLeft() + local, 30));
    }

    private void mount(final boolean rtl) {
        mount(rtl, mCards);
    }

    private void mount(final boolean rtl, final Cards cards) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mScreen = new FrameLayout(activity);
        activity.setContentView(mScreen);
        final View inflated =
                activity.getLayoutInflater().inflate(R.layout.masked_carousel, mScreen, false);
        mCarousel = inflated.findViewById(R.id.masked_carousel);
        mCarousel.setPadding(7, 3, 13, 5);
        mCarousel.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        mCarousel.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mScreen.addView(mCarousel, new FrameLayout.LayoutParams(320, 88));
        mCarousel.setAdapter(cards);
        shadowOf(Looper.getMainLooper()).idle();
        layout(320);
    }

    private void layout(final int width) {
        mCarousel.forceLayout();
        mCarousel.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(88, View.MeasureSpec.EXACTLY));
        mCarousel.layout(0, 0, width, 88);
    }

    private AbstractAdapterView<?, ?> host() {
        return mCarousel;
    }

    private View tile(final int pos) {
        final View tile = host().sceneLayout().getViewForPosition(pos);
        assertNotNull("tile " + pos, tile);
        return tile;
    }

    private Stripe source(final int pos) {
        return tile(pos).findViewById(SOURCE);
    }

    private void tap(final int x) {
        for (final int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            final MotionEvent e = MotionEvent.obtain(1, 2 + action, action, x, 30, 0);
            mCarousel.dispatchTouchEvent(e);
            e.recycle();
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
    }

    private static class Cards extends IncrementalAdapter {
        int mCount = 80, mBase = 100, mBinds, mClicked = -1, mReused;
        int mDirection = View.LAYOUT_DIRECTION_INHERIT;
        boolean mTouchFocusable, mControls;

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Long getItem(final int pos) {
            return getItemId(pos);
        }

        @Override
        public long getItemId(final int pos) {
            return mBase + (long) pos;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int pos, final View convert, final ViewGroup parent) {
            mBinds++;
            if (convert != null) {
                assertNull(convert.getParent());
                mReused++;
            }
            if (mControls) return convert == null ? new Controls(parent.getContext()) : convert;
            final Stripe row =
                    convert == null ? new Stripe(parent.getContext(), this) : (Stripe) convert;
            row.mBinds++;
            row.mPosition = pos;
            return row;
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

    private static class FactoryCards extends Cards implements TypedViewFactory {
        @Override
        public View createView(final Context context, final ViewGroup parent, final int type) {
            return new TrackedStripe(context, this);
        }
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

    private static final class StagedCards extends FactoryCards implements StagedAdapter {
        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            assertSame(view, super.getView(position, view, parent));
            ((TrackedStripe) view).mEvents.add("bind " + position);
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

    private static final class TrackedStripe extends Stripe implements RowLifecycle {
        private final ArrayList<String> mEvents = new ArrayList<>();

        private TrackedStripe(final Context context, final Cards cards) {
            super(context, cards);
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbind");
        }

        @Override
        public void onRowReleased() {
            mEvents.add("release");
        }
    }

    private static final class Controls extends FrameLayout {
        final View mLeading;
        final View mCenter;
        final TextView mLabel;

        Controls(final Context context) {
            super(context);
            mLeading = new View(context);
            mCenter = new View(context);
            mLabel = new TextView(context);
            mLabel.setTextSize(20);
            mLabel.setText("Coastal photographs");
            addView(mLabel, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            mLeading.setFocusableInTouchMode(true);
            mCenter.setFocusableInTouchMode(true);
            addView(mLeading, new LayoutParams(15, 30, Gravity.LEFT | Gravity.BOTTOM));
            addView(mCenter, new LayoutParams(15, 30, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM));
        }
    }

    private static class Stripe extends View implements View.OnClickListener {
        private final Cards mCards;
        private final Paint mPaint = new Paint();
        private int mBinds;
        int mPosition, mMeasures, mLayouts;
        int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayouts++;
            super.onLayout(changed, left, top, right, bottom);
        }

        Stripe(final Context context, final Cards cards) {
            super(context);
            mCards = cards;
            if (cards.mDirection != LAYOUT_DIRECTION_INHERIT) setLayoutDirection(cards.mDirection);
            setId(SOURCE);
            setFocusable(true);
            setFocusableInTouchMode(cards.mTouchFocusable);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setOnClickListener(this);
            setLayoutParams(new ViewGroup.LayoutParams(242, 80));
        }

        @Override
        protected void onMeasure(final int w, final int h) {
            mMeasures++;
            mMeasuredDirection = getLayoutDirection();
            super.onMeasure(w, h);
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            for (int x = 0; x < getWidth(); x++) {
                mPaint.setColor(color(x));
                canvas.drawRect(x, 0, x + 1, getHeight(), mPaint);
            }
        }

        static int color(final int x) {
            return Color.rgb(x & 255, (x * 3) & 255, 17);
        }

        @Override
        public void onClick(final View view) {
            mCards.mClicked = mPosition;
        }
    }
}
