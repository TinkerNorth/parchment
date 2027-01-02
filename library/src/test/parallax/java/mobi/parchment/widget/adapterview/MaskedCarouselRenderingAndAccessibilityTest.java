// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.assertDirection;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.graphics.Rect;
import android.os.Looper;
import android.os.Parcel;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import java.util.ArrayList;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.Cards;
import mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.Controls;
import mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.Stripe;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class MaskedCarouselRenderingAndAccessibilityTest {
    private final MaskedCarouselTestSupport mHost = new MaskedCarouselTestSupport();

    @Test
    public void stripsOpenByCroppingTheSameSourcePixelsWithoutRescalingOrRebinding() {
        mHost.mount(false);
        final Stripe card = mHost.source(1);
        assertEquals(242, card.getMeasuredWidth());
        assertEquals(242, card.getWidth());
        assertEquals(48, mHost.tile(1).getWidth());
        assertEquals(259, mHost.tile(1).getLeft());
        mHost.assertPixel(1, 1);
        mHost.assertPixel(1, mHost.tile(1).getWidth() - 3);
        final int binds = mHost.mCards.mBinds;
        final int measures = card.mMeasures;
        assertEquals(-126, mHost.host().scrollForInput(-126));
        assertSame(card, mHost.source(1));
        assertEquals(145, mHost.tile(1).getWidth());
        assertEquals(242, card.getWidth());
        assertEquals(measures, card.mMeasures);
        assertTrue(mHost.mCards.mBinds <= binds + 1);
        mHost.assertPixel(1, 1);
        mHost.assertPixel(1, mHost.tile(1).getWidth() - 3);
        mHost.host().scrollForInput(-126);
        assertEquals(242, mHost.tile(1).getWidth());
        mHost.assertPixel(1, 1);
        mHost.assertPixel(1, mHost.tile(1).getWidth() - 3);
        mHost.host().scrollForInput(-30000);
        assertEquals(242, mHost.tile(79).getWidth());
        assertEquals(307, mHost.tile(79).getRight());
        mHost.assertPixel(79, 1);
    }

    @Test
    public void previewExposureUsesTheFullAdapterCardAsItsDenominator() {
        mHost.mount(false);
        ParchmentViewTestFixtures.makeWindowVisible(mHost.mCarousel);
        final PreviewExposure events = new PreviewExposure();
        final TileExposureSubscription watch = mHost.mCarousel.observeTileExposure(0, 0, events);
        shadowOf(Looper.getMainLooper()).idle();
        final TileExposure preview = events.mPreview;
        assertNotNull(preview);
        assertEquals(mHost.tile(1).getWidth(), preview.getVisibleBounds().width());
        assertEquals(
                (double) mHost.tile(1).getWidth() / mHost.source(1).getWidth(),
                preview.getVisibleFraction(),
                .000001);
        watch.close();
    }

    @Test
    public void realHitAndAccessibilityBoundsAgreeWithTheExposedPreviewAndGap() {
        mHost.mount(false);
        mHost.tap(264);
        assertEquals(1, mHost.mCards.mClicked);
        mHost.mCards.mClicked = -1;
        mHost.tap(254);
        assertEquals(-1, mHost.mCards.mClicked);
        final Stripe source = mHost.source(1);
        final Rect bounds = new Rect();
        source.createAccessibilityNodeInfo().getBoundsInScreen(bounds);
        final int[] origin = new int[2];
        mHost.mCarousel.getLocationOnScreen(origin);
        assertEquals(origin[0] + 259, bounds.left);
        assertEquals(origin[0] + 307, bounds.right);
        assertTrue(source.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
        assertEquals(1, mHost.mCards.mClicked);
    }

    @Test
    public void rtlPutsThePreviewAtThePhysicalLeftAndMovesToLaterItemsWithRightwardDrag() {
        mHost.mount(true);
        assertEquals(View.LAYOUT_DIRECTION_RTL, mHost.mCarousel.getLayoutDirection());
        assertEquals(7, mHost.tile(1).getLeft());
        assertEquals(48, mHost.tile(1).getWidth());
        mHost.tap(11);
        assertEquals(1, mHost.mCards.mClicked);
        mHost.host().scrollForInput(252);
        assertEquals(242, mHost.tile(1).getWidth());
        mHost.source(1).setFocusableInTouchMode(true);
        mHost.source(2).setFocusableInTouchMode(true);
        assertTrue(mHost.source(1).requestFocus());
        assertTrue(
                mHost.mCarousel.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)));
        assertEquals(2, mHost.mCarousel.getPositionForView(mHost.mCarousel.findFocus()));
    }

    @Test
    public void focalAndClippedCardsInheritRtlDuringMeasurementAndLayout() {
        mHost.mount(true);
        final Stripe focal = mHost.source(0);
        final Stripe preview = mHost.source(1);
        assertDirection(focal, View.LAYOUT_DIRECTION_RTL);
        assertDirection(preview, View.LAYOUT_DIRECTION_RTL);
        assertEquals(242, focal.getWidth());
        assertEquals(focal.getWidth(), preview.getMeasuredWidth());
        assertEquals(48, mHost.tile(1).getWidth());
        mHost.assertPixel(1, 1);
        final int measures = preview.mMeasures;
        final int layouts = preview.mLayouts;
        assertEquals(126, mHost.host().scrollForInput(126));
        assertSame(preview, mHost.source(1));
        assertEquals(145, mHost.tile(1).getWidth());
        assertEquals(242, preview.getWidth());
        assertEquals(measures, preview.mMeasures);
        assertEquals(layouts, preview.mLayouts);
        assertDirection(preview, View.LAYOUT_DIRECTION_RTL);
        mHost.assertPixel(1, 1);
    }

    @Test
    public void cardsKeepTheirExplicitDirectionInsideAnOppositeFacingWindow() {
        for (final boolean rtl : new boolean[] {false, true}) {
            mHost.mCards.mDirection = rtl ? View.LAYOUT_DIRECTION_LTR : View.LAYOUT_DIRECTION_RTL;
            mHost.mount(rtl);
            assertDirection(mHost.source(0), mHost.mCards.mDirection);
            assertDirection(mHost.source(1), mHost.mCards.mDirection);
        }
    }

    @Test
    public void aFocusedStableCardSurvivesTheThresholdAndAnInsertBeforeIt() {
        mHost.mCards.mTouchFocusable = true;
        mHost.mount(false);
        mHost.mCarousel.setPreferredCardWidth(100);
        mHost.mCarousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
        mHost.layout(400);
        mHost.host().scrollForInput(-1100);
        final int pos = mHost.host().getFirstVisiblePosition() + 1;
        assertTrue(mHost.source(pos).requestFocus());
        final long id = mHost.mCards.getItemId(pos);
        mHost.layout(250);
        final int after = mHost.mCarousel.getPositionForView(mHost.mCarousel.findFocus());
        assertEquals(id, mHost.mCards.getItemId(after));
        assertTrue(mHost.tile(after).getWidth() > 0);
        mHost.mCards.mBase--;
        mHost.mCards.mCount++;
        mHost.mCards.notifyItemRangeInserted(0, 1);
        mHost.layout(250);
        assertEquals(
                id,
                mHost.mCards.getItemId(
                        mHost.mCarousel.getPositionForView(mHost.mCarousel.findFocus())));
        mHost.host().scrollForInput(-1000000);
        assertTrue(mHost.mCards.mBinds < 35);
        mHost.mCards.mCount = 1;
        mHost.mCards.notifyDataSetChanged();
        mHost.layout(250);
        assertEquals(230, mHost.tile(0).getWidth());
        assertEquals(230, mHost.source(0).getMeasuredWidth());
    }

    @Test
    public void continuousDragMovesMaskEdgesWithoutRebindingOrRelayingOutTheSameContent() {
        mHost.mount(false);
        final Stripe photo = mHost.source(1);
        final int layouts = photo.mLayouts;
        final int measures = photo.mMeasures;
        final int binds = mHost.mCards.mBinds;
        final Rect authored = new Rect(4, 0, 238, 80);
        photo.setClipBounds(authored);
        for (int i = 0; i < 120; i++) mHost.host().scrollForInput(-2);
        assertSame(photo, mHost.source(1));
        assertEquals(layouts, photo.mLayouts);
        assertEquals(measures, photo.mMeasures);
        assertTrue(mHost.mCards.mBinds <= binds + 1);
        assertEquals(authored, photo.getClipBounds());
        mHost.host().scrollForInput(-20000);
        assertEquals(authored, photo.getClipBounds());
        assertTrue(mHost.mCards.mReused > 0);
    }

    @Test
    public void semanticAccessibilityForwardUsesTheNextAdapterCardsInRtl() {
        mHost.mount(true);
        final AccessibilityNodeInfo node = mHost.mCarousel.createAccessibilityNodeInfo();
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
                mHost.mCarousel.performAccessibilityAction(
                        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null));
        assertTrue(mHost.host().getFirstVisiblePosition() > 0);
        assertTrue(
                mHost.mCarousel.performAccessibilityAction(
                        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null));
        assertEquals(0, mHost.host().getFirstVisiblePosition());
    }

    @Test
    public void partiallyMaskedCardOffersOnlyExposedKeyboardTargets() {
        mHost.mCards.mControls = true;
        mHost.mount(false);
        final View preview = mHost.tile(1);
        final Controls controls = (Controls) CarouselWindow.contentOf(preview);
        final ArrayList<View> candidates = preview.getFocusables(View.FOCUS_FORWARD);
        assertFalse(
                "leading control is entirely outside the preview",
                candidates.contains(controls.mLeading));
        assertTrue(candidates.contains(controls.mCenter));
        assertTrue(preview.requestFocus(View.FOCUS_FORWARD));
        assertSame(controls.mCenter, mHost.mCarousel.findFocus());
        mHost.host().scrollForInput(-252);
        assertTrue(preview.getFocusables(View.FOCUS_FORWARD).contains(controls.mLeading));
    }

    @Test
    public void largerSystemTextKeepsItsFullLayoutAndReducedMotionTracksTheDrag() {
        RuntimeEnvironment.setFontScale(1.8f);
        Settings.Global.putFloat(
                RuntimeEnvironment.getApplication().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE,
                0f);
        mHost.mCards.mControls = true;
        mHost.mount(false);
        final Controls controls = (Controls) CarouselWindow.contentOf(mHost.tile(1));
        assertTrue(controls.mLabel.getTextSize() > 20f);
        final int labelWidth = controls.mLabel.getWidth();
        final int lineCount = controls.mLabel.getLineCount();
        assertEquals(242, labelWidth);
        mHost.host().scrollForInput(-126);
        assertEquals(145, mHost.tile(1).getWidth());
        assertEquals(labelWidth, controls.mLabel.getWidth());
        assertEquals(lineCount, controls.mLabel.getLineCount());
        mHost.host().scrollForInput(-126);
        assertEquals(242, mHost.tile(1).getWidth());
        assertSame(controls, CarouselWindow.contentOf(mHost.tile(1)));
    }

    @Test
    public void itemListenersAndSelectionExposeTheSourceRow() {
        mHost.mount(false);
        final Callbacks listeners = new Callbacks();
        mHost.mCarousel.setOnItemClickListener(listeners);
        mHost.mCarousel.setOnItemLongClickListener(listeners);
        mHost.mCarousel.setOnItemSelectedListener(listeners);
        mHost.mCarousel.setSelection(1);
        mHost.layout(320);
        final Stripe card = mHost.source(1);
        assertSame(card, mHost.mCarousel.getSelectedView());
        assertSame(card, listeners.mSelected);
        assertTrue(mHost.mCarousel.performItemClick(mHost.tile(1), 1, mHost.mCards.getItemId(1)));
        assertSame(card, listeners.mClicked);
        assertTrue(mHost.mCarousel.onLongClick(mHost.tile(1)));
        assertSame(card, listeners.mHeld);
    }

    @Test
    public void parcelledStableSelectionAndHalfOpenCropSurviveInsertionAndRecreation() {
        mHost.mount(true);
        mHost.mCarousel.setSelection(16);
        mHost.layout(320);
        mHost.host().scrollForInput(93);
        final int first = mHost.host().getFirstVisiblePosition();
        final Rect before = new Rect();
        mHost.tile(first).getHitRect(before);
        final StableLayoutManagerState saved =
                (StableLayoutManagerState) mHost.host().onSaveInstanceState();
        final Parcel parcel = Parcel.obtain();
        final StableLayoutManagerState copy;
        try {
            saved.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            copy = StableLayoutManagerState.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
        final long selection = mHost.mCarousel.getSelectedItemId();
        mHost.mScreen.removeView(mHost.mCarousel);
        mHost.mCards.mBase--;
        mHost.mCards.mCount++;
        mHost.mount(true);
        mHost.host().onRestoreInstanceState(copy);
        mHost.layout(320);
        final Rect restored = new Rect();
        mHost.tile(first + 1).getHitRect(restored);
        assertEquals(selection, mHost.mCarousel.getSelectedItemId());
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

    private static final class PreviewExposure implements OnTileExposureListener {
        private TileExposure mPreview;

        @Override
        public void onTileEntered(final TileExposure tile) {
            if (tile.getPosition() == 1) mPreview = tile;
        }

        @Override
        public void onTileExited(final TileExposure tile) {}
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
}
