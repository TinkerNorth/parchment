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
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.R;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class SpatialMotionAndCardDeckFixesTest {

    private Context mContext;
    private int mOriginalAppFlags;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mOriginalAppFlags = mContext.getApplicationInfo().flags;
        mContext.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @After
    public void tearDown() {
        mContext.getApplicationInfo().flags = mOriginalAppFlags;
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    // --- Item 1 [P0]: Recycled / removed Card Deck views must not leak transforms into scrap ---

    @Test
    public void parkedAndMidFlightRemovedCardDeckViewsRestoreBaselinesWithoutMotionPolicy() {
        // 1a. Parked dismissed view without ItemMotionPolicy restores tx/ty/rot/alpha on removal
        // before entering scrap.
        final MutableDeckAdapter adapter = new MutableDeckAdapter(mContext, 8, 200);
        final ListView<BaseAdapter> listView = createHorizontalListView(adapter, 480, 240);
        assertNull(listView.getItemMotionPolicy());

        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.attach(listView);

        final View frontCard = listView.getChildAt(listView.getChildCount() - 1);
        assertNotNull(frontCard);
        final int dismissedPos = listView.getPositionForView(frontCard);
        final AtomicInteger dismissedCallbackPos = new AtomicInteger(-1);
        controller.setOnCardDismissedListener(
                (position, itemId, direction) -> dismissedCallbackPos.set(position));

        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        advanceAnimations(controller);
        assertEquals(dismissedPos, dismissedCallbackPos.get());
        assertEquals(0f, frontCard.getAlpha(), 0.001f);
        assertTrue(frontCard.getTranslationX() >= 200f);

        // Remove the dismissed item -> onHostChildRemoved must restore baseline visuals before
        // scrap!
        adapter.removeAt(dismissedPos);
        layoutView(listView, 480, 240);
        assertEquals(1f, frontCard.getAlpha(), 0.001f);
        assertEquals(0f, frontCard.getTranslationX(), 0.001f);
        assertEquals(0f, frontCard.getTranslationY(), 0.001f);
        assertEquals(0f, frontCard.getRotation(), 0.001f);
        assertTrue(adapter.mAllRecycledViewsWereClean);

        controller.detach();

        // 1b. Removing activeCard mid-flight during State.DISMISSING (activeCard.getParent() !=
        // host inside commitDismiss) restores BOTH activeCard baseline and mNextCard scaleX/Y.
        final MutableDeckAdapter midAdapter = new MutableDeckAdapter(mContext, 4, 200);
        final ListView<BaseAdapter> midList = createHorizontalListView(midAdapter, 480, 240);
        final View active = midList.getChildAt(midList.getChildCount() - 1);
        final View next = midList.getChildAt(midList.getChildCount() - 2);
        assertNotNull(active);
        assertNotNull(next);
        next.setScaleX(0.9f);
        next.setScaleY(0.9f);

        final CardDeckTouchController midController = new CardDeckTouchController();
        midController.setUnderlyingScaleStep(0.08f);
        midController.attach(midList);

        final boolean wasPaused = ShadowChoreographer.isPaused();
        final Duration prevDelay = ShadowChoreographer.getFrameDelay();
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        try {
            assertTrue(midController.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
            assertTrue(midController.isAnimating());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
            assertTrue("Expected active card to move mid-flight", active.getTranslationX() > 10f);
            assertTrue("Expected next card to scale up mid-flight", next.getScaleX() > 0.905f);

            // Detach active mid-flight -> commitDismiss runs with active.getParent() != host!
            midList.removeViewInAdapterView(active);
            assertFalse(midController.isAnimating());
            assertEquals(0f, active.getTranslationX(), 0.001f);
            assertEquals(0f, active.getTranslationY(), 0.001f);
            assertEquals(0f, active.getRotation(), 0.001f);
            assertEquals(1f, active.getAlpha(), 0.001f);
            assertEquals(0.9f, next.getScaleX(), 0.001f);
            assertEquals(0.9f, next.getScaleY(), 0.001f);
        } finally {
            ShadowChoreographer.setFrameDelay(prevDelay);
            ShadowChoreographer.setPaused(wasPaused);
        }
        midController.detach();
    }

    // --- Item 2 [P0]: RTL / reverseLayout axis-sign parity on mounted ListView ---

    @Test
    public void mountedListViewSpatialAndStackedPoliciesRespectLogicalRtlAndReverseLayout() {
        // 2a. CardDeckStack under RTL + useLogicalDirection=false (physical LTR layout) vs
        // RTL + useLogicalDirection=true (mirrored layout) vs reverseLayout=true (horiz & vert).
        final ListView<BaseAdapter> rtlPhysical =
                createHorizontalListView(new MutableDeckAdapter(mContext, 5, 200), 480, 240);
        rtlPhysical.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rtlPhysical.setUseLogicalDirection(false);
        layoutView(rtlPhysical, 480, 240);
        rtlPhysical.setItemMotionPolicy(CardTransformPresets.cardDeckStack(4, 0.06f, 20f, 3f));

        final View phys0 = rtlPhysical.sceneLayout().getViewForPosition(0);
        final View phys1 = rtlPhysical.sceneLayout().getViewForPosition(1);
        assertNotNull(phys0);
        assertNotNull(phys1);
        assertTrue(
                "Physical LTR lays pos 1 to the right of pos 0", phys1.getLeft() > phys0.getLeft());
        assertFalse(
                ((AbstractAdapterView<?, ?>) rtlPhysical)
                        .mMotionHost.mHitTestRouter.isMotionCulledChild(phys1));
        assertTrue("Card 1 must stack visibly instead of being peeled", phys1.getAlpha() > 0.5f);
        assertTrue("Card 1 must scale down in depth", phys1.getScaleX() < 1f);
        assertTrue("Card 1 must fan positively in physical LTR", phys1.getRotation() > 0f);

        // Now enable logical RTL -> pos 1 is laid out to the LEFT of pos 0 and stacks leftward!
        rtlPhysical.setUseLogicalDirection(true);
        layoutView(rtlPhysical, 480, 240);
        final View log0 = rtlPhysical.sceneLayout().getViewForPosition(0);
        final View log1 = rtlPhysical.sceneLayout().getViewForPosition(1);
        assertNotNull(log0);
        assertNotNull(log1);
        assertTrue("Logical RTL lays pos 1 to the left of pos 0", log1.getLeft() < log0.getLeft());
        assertFalse(
                ((AbstractAdapterView<?, ?>) rtlPhysical)
                        .mMotionHost.mHitTestRouter.isMotionCulledChild(log1));
        assertTrue("Logical RTL card 1 must stack visibly", log1.getAlpha() > 0.5f);
        assertTrue("Logical RTL card 1 must fan negatively", log1.getRotation() < 0f);
        final float log0Left = log0.getLeft() + log0.getTranslationX();
        final float log1VisualCenter =
                (log1.getLeft() + log1.getRight()) * 0.5f + log1.getTranslationX();
        final float log1Left = log1VisualCenter - (0.5f * log1.getWidth() * log1.getScaleX());
        assertTrue("Logical RTL card 1 must peek to the left of card 0", log1Left < log0Left);

        // 2b. Vertical reverseLayout=true with cardDeckStack, bookFlip, and stackedCards.
        final ListView<BaseAdapter> vertReversed =
                createVerticalListView(new MutableDeckAdapter(mContext, 5, 160), 240, 480);
        vertReversed.setReverseLayout(true);
        layoutView(vertReversed, 240, 480);
        vertReversed.setItemMotionPolicy(CardTransformPresets.cardDeckStack(4, 0.06f, 20f, 3f));

        final View vr0 = vertReversed.sceneLayout().getViewForPosition(0);
        final View vr1 = vertReversed.sceneLayout().getViewForPosition(1);
        final View vr2 = vertReversed.sceneLayout().getViewForPosition(2);
        assertNotNull(vr0);
        assertNotNull(vr1);
        assertNotNull(vr2);
        assertTrue("Vertical reverseLayout lays pos 1 above pos 0", vr1.getTop() < vr0.getTop());
        assertTrue("Vertical reverseLayout lays pos 2 above pos 1", vr2.getTop() < vr1.getTop());
        // With height=480 and itemHeight=160, pos 1 sits dead-center (depth=0) and pos 2 stacks
        // behind it at depth=1 (above pos 1, scaled down, negative fan rotation).
        assertFalse(
                ((AbstractAdapterView<?, ?>) vertReversed)
                        .mMotionHost.mHitTestRouter.isMotionCulledChild(vr1));
        assertFalse(
                ((AbstractAdapterView<?, ?>) vertReversed)
                        .mMotionHost.mHitTestRouter.isMotionCulledChild(vr2));
        assertEquals(1f, vr1.getScaleY(), 0.001f);
        assertTrue(vr2.getAlpha() > 0.5f);
        assertTrue(vr2.getScaleY() < 1f);
        assertTrue("Vertical reverseLayout card 2 fans negatively", vr2.getRotation() < 0f);

        // BookFlip under vertical reverseLayout=true: pos 1 centered (depth 0), pos 2 above is
        // incoming (flat).
        vertReversed.setItemMotionPolicy(CardTransformPresets.bookFlip());
        assertEquals(0f, vr2.getRotationX(), 0.01f);

        // StackedCards under RTL physical vs RTL logical vs vertical reverseLayout=true.
        final ListView<BaseAdapter> stackedHost =
                createHorizontalListView(new MutableDeckAdapter(mContext, 5, 120), 480, 240);
        stackedHost.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        stackedHost.setUseLogicalDirection(false);
        layoutView(stackedHost, 480, 240);
        stackedHost.setItemMotionPolicy(CardTransformPresets.stackedCards(3, 0.08f, 18f));
        final View stPhysTrailing = stackedHost.sceneLayout().getViewForPosition(3);
        assertNotNull(stPhysTrailing);
        assertTrue(
                "Physical LTR stackedCards pulls right-side cards leftward",
                stPhysTrailing.getTranslationX() < 0f);

        stackedHost.setUseLogicalDirection(true);
        layoutView(stackedHost, 480, 240);
        final View stLogTrailing = stackedHost.sceneLayout().getViewForPosition(3);
        assertNotNull(stLogTrailing);
        assertTrue(
                "Logical RTL stackedCards pulls left-side cards rightward",
                stLogTrailing.getTranslationX() > 0f);

        vertReversed.setItemMotionPolicy(CardTransformPresets.stackedCards(3, 0.08f, 18f));
        final View stVertTrailing = vertReversed.sceneLayout().getViewForPosition(2);
        assertNotNull(stVertTrailing);
        assertTrue(
                "Vertical reverseLayout stackedCards pulls upper cards downward",
                stVertTrailing.getTranslationY() > 0f);

        // BookFlip under RTL with useLogicalDirection=false vs true on mounted ListView.
        // Use 360px items in a 480px viewport so pos 0 sits at centerDist = +-60px (flip = 1/6 <
        // 0.5, visibly mid-flip and not back-face culled).
        final ListView<BaseAdapter> bookHost =
                createHorizontalListView(new MutableDeckAdapter(mContext, 4, 360), 480, 240);
        bookHost.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bookHost.setUseLogicalDirection(false);
        layoutView(bookHost, 480, 240);
        bookHost.setItemMotionPolicy(CardTransformPresets.bookFlip());
        final View bookPhys0 = bookHost.sceneLayout().getViewForPosition(0);
        final View bookPhys1 = bookHost.sceneLayout().getViewForPosition(1);
        assertNotNull(bookPhys0);
        assertNotNull(bookPhys1);
        assertTrue(
                "Physical LTR pos 0 is left of center (outgoing)", bookPhys0.getRotationY() < 0f);
        assertEquals(
                "Physical LTR pos 1 is right of center (flat incoming)",
                0f,
                bookPhys1.getRotationY(),
                0.01f);

        bookHost.setUseLogicalDirection(true);
        layoutView(bookHost, 480, 240);
        final View bookLog0 = bookHost.sceneLayout().getViewForPosition(0);
        final View bookLog1 = bookHost.sceneLayout().getViewForPosition(1);
        assertNotNull(bookLog0);
        assertNotNull(bookLog1);
        assertTrue("Logical RTL pos 0 is right of center (outgoing)", bookLog0.getRotationY() > 0f);
        assertEquals(
                "Logical RTL pos 1 is left of center (flat incoming)",
                0f,
                bookLog1.getRotationY(),
                0.01f);
    }

    // --- Item 3 [P1]: Zero setVisibility churn + generic motion / hover / touch / focus filter ---

    @Test
    public void culledChildrenHaveZeroVisibilityChurnAndNeverReceiveEventsOrClobberAppVisibility() {
        final VisibilitySpyAdapter adapter = new VisibilitySpyAdapter(mContext, 4, 120);
        final ListView<BaseAdapter> listView = createHorizontalListView(adapter, 480, 240);

        // Cull card 0 with higher Z-order (10f) while translating visible card 1 (zOrder=1f)
        // directly onto [0, 120].
        listView.setItemMotionPolicy(
                new SpatialMotionPolicy() {
                    @Override
                    public void evaluate(
                            @NonNull final ItemMotionPose pose,
                            @NonNull final MotionTransform3D out) {
                        if (pose.getPosition() == 0) {
                            out.setVisible(false);
                            out.setZOrder(10f);
                        } else if (pose.getPosition() == 1) {
                            out.setTranslationX(-120f);
                            out.setVisible(true);
                            out.setZOrder(1f);
                        }
                    }
                });

        final VisibilitySpyFrameLayout culledCard =
                (VisibilitySpyFrameLayout) listView.getChildAt(0);
        final VisibilitySpyFrameLayout visibleCard =
                (VisibilitySpyFrameLayout) listView.getChildAt(1);
        assertNotNull(culledCard);
        assertNotNull(visibleCard);
        culledCard.resetVisibilityCounts();
        visibleCard.resetVisibilityCounts();

        // 3a. Touch tap -> hits card 1's Button, NEVER card 0, ZERO visibility churn!
        dispatchTap(listView, 60f, 100f);
        assertEquals(0, adapter.mClicks[0]);
        assertEquals(1, adapter.mClicks[1]);
        assertEquals(0, culledCard.mVisibilityChangedCount);
        assertEquals(0, culledCard.mVisibilityAggregatedCount);

        // 3b. Hover ENTER / MOVE / EXIT -> hits card 1, NEVER card 0, ZERO visibility churn!
        final long tHover = SystemClock.uptimeMillis();
        final MotionEvent hoverMove =
                MotionEvent.obtain(tHover, tHover, MotionEvent.ACTION_HOVER_MOVE, 60f, 100f, 0);
        final MotionEvent hoverExit =
                MotionEvent.obtain(
                        tHover, tHover + 16L, MotionEvent.ACTION_HOVER_EXIT, 60f, 100f, 0);
        try {
            listView.dispatchHoverEvent(hoverMove);
            listView.dispatchHoverEvent(hoverExit);
        } finally {
            hoverMove.recycle();
            hoverExit.recycle();
        }
        assertEquals(0, adapter.mHovers[0]);
        assertTrue(adapter.mHovers[1] > 0);
        assertEquals(0, culledCard.mVisibilityChangedCount);
        assertEquals(0, culledCard.mVisibilityAggregatedCount);

        // 3c. Generic motion pointer scroll (SOURCE_MOUSE + ACTION_SCROLL) -> hits card 1,
        // NEVER culled card 0, ZERO visibility churn!
        final long tScroll = SystemClock.uptimeMillis();
        final MotionEvent genericScroll =
                MotionEvent.obtain(tScroll, tScroll, MotionEvent.ACTION_SCROLL, 60f, 100f, 0);
        genericScroll.setSource(InputDevice.SOURCE_MOUSE);
        try {
            assertTrue(listView.dispatchGenericMotionEvent(genericScroll));
        } finally {
            genericScroll.recycle();
        }
        assertEquals(0, adapter.mGenericMotions[0]);
        assertEquals(1, adapter.mGenericMotions[1]);
        assertEquals(0, culledCard.mVisibilityChangedCount);
        assertEquals(0, culledCard.mVisibilityAggregatedCount);

        // 3d. Focus request -> never focuses culled card 0, ZERO visibility churn!
        listView.setFocusableInTouchMode(false);
        assertTrue(listView.onRequestFocusInDescendants(View.FOCUS_FORWARD, null));
        assertFalse(culledCard.hasFocus());
        assertTrue(visibleCard.hasFocus());
        assertEquals(0, culledCard.mVisibilityChangedCount);
        assertEquals(0, culledCard.mVisibilityAggregatedCount);

        // 3e. App sets child.setVisibility(INVISIBLE) during click -> NOT clobbered back to
        // VISIBLE!
        adapter.mHideCulledOnCard1Click = culledCard;
        dispatchTap(listView, 60f, 100f);
        assertEquals(2, adapter.mClicks[1]);
        assertEquals(
                "App-set INVISIBLE during click must not be clobbered back to VISIBLE",
                View.INVISIBLE,
                culledCard.getVisibility());
    }

    // --- Item 4 [P1]: Multi-step undoLastDismiss & bringToFront selective unparking ---

    @Test
    public void multiStepUndoAndBringToFrontOnlyUnparkMatchingDismissedCard() {
        final MutableDeckAdapter adapter = new MutableDeckAdapter(mContext, 5, 200);
        final ListView<BaseAdapter> listView = createStackedDeckHostWithAdapter(adapter);
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.attach(listView);

        // Deferred adapter update: dismiss card 0, then dismiss card 1. Both stay parked.
        final View card0 = listView.sceneLayout().getViewForPosition(0);
        final View card1 = listView.sceneLayout().getViewForPosition(1);
        assertNotNull(card0);
        assertNotNull(card1);

        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        advanceAnimations(controller);
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.LEFT));
        advanceAnimations(controller);

        assertEquals(0f, card0.getAlpha(), 0.001f);
        assertEquals(0f, card1.getAlpha(), 0.001f);
        assertTrue(
                ((AbstractAdapterView<?, ?>) listView)
                        .mMotionHost.mHitTestRouter.isMotionCulledChild(card0));
        assertTrue(
                ((AbstractAdapterView<?, ?>) listView)
                        .mMotionHost.mHitTestRouter.isMotionCulledChild(card1));

        // First undo restores ONLY card 1; card 0 remains parked!
        final CardDeckTouchController.DismissedCard undone1 = controller.undoLastDismiss();
        assertNotNull(undone1);
        assertEquals(1, undone1.getPosition());
        assertEquals(1f, card1.getAlpha(), 0.001f);
        assertFalse(
                ((AbstractAdapterView<?, ?>) listView)
                        .mMotionHost.mHitTestRouter.isMotionCulledChild(card1));
        assertEquals(0f, card0.getAlpha(), 0.001f);
        assertTrue(
                ((AbstractAdapterView<?, ?>) listView)
                        .mMotionHost.mHitTestRouter.isMotionCulledChild(card0));

        // Second undo restores card 0!
        final CardDeckTouchController.DismissedCard undone0 = controller.undoLastDismiss();
        assertNotNull(undone0);
        assertEquals(0, undone0.getPosition());
        assertEquals(1f, card0.getAlpha(), 0.001f);
        assertFalse(
                ((AbstractAdapterView<?, ?>) listView)
                        .mMotionHost.mHitTestRouter.isMotionCulledChild(card0));

        // Dismiss both again, then bringToFront(2) -> NEITHER card 0 nor card 1 is unparked!
        layoutView(listView, 480, 240);
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        advanceAnimations(controller);
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.LEFT));
        advanceAnimations(controller);
        final View parked0 = listView.sceneLayout().getViewForPosition(0);
        final View parked1 = listView.sceneLayout().getViewForPosition(1);
        assertNotNull(parked0);
        assertNotNull(parked1);

        assertTrue(controller.bringToFront(2));
        assertEquals(0f, parked0.getAlpha(), 0.001f);
        assertEquals(0f, parked1.getAlpha(), 0.001f);

        // bringToFront(1) unparks ONLY card 1; card 0 remains parked!
        assertTrue(controller.bringToFront(1));
        assertEquals(1f, parked1.getAlpha(), 0.001f);
        assertEquals(0f, parked0.getAlpha(), 0.001f);

        controller.detach();
    }

    // --- Item 5 [P1]: Z-order hit-testing parity with translationZ / elevation ---

    @Test
    public void zOrderHitTestingHonorsTranslationZAndElevationAcrossListenersAndCardDeck() {
        // 5a. Elevated child at index 0 overlapping index 1 in ListView hits index 0.
        final MutableDeckAdapter adapter = new MutableDeckAdapter(mContext, 4, 120);
        final ListView<BaseAdapter> listView = createHorizontalListView(adapter, 480, 240);
        final View card0 = listView.getChildAt(0);
        final View card1 = listView.getChildAt(1);
        assertNotNull(card0);
        assertNotNull(card1);
        card0.setTranslationX(120f);
        card0.setElevation(12f);
        card1.setElevation(2f);

        final AbstractAdapterView<?, ?> host = listView;
        assertSame(
                card0,
                host.mMotionHost.mHitTestRouter.childInDrawingOrder(
                        listView.getChildCount(), listView.getChildCount() - 1));

        final AtomicInteger clickedPos = new AtomicInteger(-1);
        listView.setOnItemClickListener((parent, view, position, id) -> clickedPos.set(position));
        dispatchTap(listView, 180f, 100f);
        assertEquals(0, clickedPos.get());

        // CardDeckTouchController also recognizes elevated card0 as frontmost card.
        final CardDeckTouchController deck = new CardDeckTouchController();
        deck.attach(listView);
        final AtomicInteger dismissedPos = new AtomicInteger(-1);
        deck.setOnCardDismissedListener((pos, id, dir) -> dismissedPos.set(pos));
        assertTrue(deck.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        advanceAnimations(deck);
        assertEquals(0, dismissedPos.get());
        deck.detach();

        // 5b. Legacy CoverFlowPolicy (uses translationZ, not SpatialMotionPolicy) sorts center card
        // frontmost for childInDrawingOrder.
        final ListView<BaseAdapter> legacyFlow =
                createHorizontalListView(new MutableDeckAdapter(mContext, 5, 100), 500, 240);
        legacyFlow.setItemMotionPolicy(CardTransformPresets.coverFlow(30f, 0.8f, 0.6f, 4f));
        final View centerCard = legacyFlow.getChildAt(2);
        assertNotNull(centerCard);
        assertSame(
                centerCard,
                ((AbstractAdapterView<?, ?>) legacyFlow)
                        .mMotionHost.mHitTestRouter.childInDrawingOrder(5, 4));

        // 5c. Generic ViewGroup direct ChildTouchGestureListener honors elevation Z-order.
        final FrameLayout directHost = new FrameLayout(mContext);
        layoutView(directHost, 200, 200);
        final View bottomElevated = new View(mContext);
        final View topFlat = new View(mContext);
        directHost.addView(bottomElevated);
        directHost.addView(topFlat);
        bottomElevated.layout(0, 0, 100, 100);
        topFlat.layout(0, 0, 100, 100);
        bottomElevated.setElevation(8f);
        topFlat.setElevation(0f);

        final AtomicReference<View> directClicked = new AtomicReference<>();
        final ChildTouchGestureListener listener =
                new ChildTouchGestureListener(
                        directHost,
                        () -> {},
                        false,
                        true,
                        directClicked::set,
                        null,
                        new NoOpLayoutManagerBridge(),
                        ViewConfiguration.get(mContext),
                        new ScrollListenerDispatcher());
        final long now = SystemClock.uptimeMillis();
        final MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 50f, 50f, 0);
        final MotionEvent up =
                MotionEvent.obtain(now, now + 20L, MotionEvent.ACTION_UP, 50f, 50f, 0);
        try {
            listener.onDown(down);
            listener.onSingleTapUp(up);
            listener.onUp();
        } finally {
            down.recycle();
            up.recycle();
        }
        assertSame(bottomElevated, directClicked.get());
    }

    // --- Item 6 [P1]: Rapid chained dismiss() after adapter mutation ---

    @Test
    public void rapidChainedDismissRevalidatesHostAndRejectsStalePreLayoutAdapterMutation() {
        final MutableDeckAdapter adapter = new MutableDeckAdapter(mContext, 5, 200);
        final ListView<BaseAdapter> listView = createStackedDeckHostWithAdapter(adapter);
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.attach(listView);

        final List<Long> dismissedIds = new ArrayList<>();
        controller.setOnCardDismissedListener((position, itemId, direction) -> {
            dismissedIds.add(itemId);
            adapter.removeAt(position);
        });

        // Start dismiss #1 (card id=0), then IMMEDIATELY chain dismiss #2 before relayout!
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        assertTrue(controller.isAnimating());
        assertFalse(
                "Chained dismiss must be rejected while relayout is pending after adapter mutation",
                controller.dismiss(CardDeckTouchController.SwipeDirection.LEFT));
        assertEquals(1, dismissedIds.size());
        assertEquals(Long.valueOf(0L), dismissedIds.get(0));

        // After relayout completes, next dismiss cleanly dismisses id=1 at position 0.
        layoutView(listView, 480, 240);
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.LEFT));
        advanceAnimations(controller);
        assertEquals(2, dismissedIds.size());
        assertEquals(Long.valueOf(1L), dismissedIds.get(1));

        // Re-validation when onCardDismissed detaches the controller -> no NPE, returns false.
        layoutView(listView, 480, 240);
        controller.setOnCardDismissedListener((position, itemId, direction) -> controller.detach());
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        assertFalse(controller.dismiss(CardDeckTouchController.SwipeDirection.LEFT));
        assertFalse(controller.isAttached());
    }

    // --- Item 7 [P1]: Preserve committed State.DISMISSING on mNextCard removal & detach ---

    @Test
    public void committedDismissSurvivesNextCardRemovalAndCommitsOnDetachOrDisable() {
        // 7a. Removing mNextCard mid-flight restores mNextCard scale without cancelling dismiss.
        // Test with plain host (no ItemMotionPolicy) so CardDeckTouchController itself must restore
        // mNextCard's baseline scale.
        final MutableDeckAdapter adapter = new MutableDeckAdapter(mContext, 4, 200);
        final ListView<BaseAdapter> listView = createHorizontalListView(adapter, 480, 240);
        final View nextCard = listView.getChildAt(listView.getChildCount() - 2);
        assertNotNull(nextCard);
        nextCard.setScaleX(0.92f);
        nextCard.setScaleY(0.92f);
        final float nextBaseScale = nextCard.getScaleX();
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.attach(listView);

        final AtomicInteger dismissCount = new AtomicInteger();
        controller.setOnCardDismissedListener((pos, id, dir) -> dismissCount.incrementAndGet());

        final boolean wasPaused = ShadowChoreographer.isPaused();
        final Duration prevDelay = ShadowChoreographer.getFrameDelay();
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        try {
            assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
            assertTrue(controller.isAnimating());
            assertTrue(nextCard.getScaleX() > nextBaseScale);

            listView.removeViewInAdapterView(nextCard);
            assertTrue(
                    "Dismissal must remain in flight when mNextCard is removed",
                    controller.isAnimating());
            assertEquals(nextBaseScale, nextCard.getScaleX(), 0.001f);
            assertEquals(nextBaseScale, nextCard.getScaleY(), 0.001f);
            assertEquals(0, dismissCount.get());

            advanceAnimations(controller);
            assertEquals(1, dismissCount.get());
        } finally {
            ShadowChoreographer.setFrameDelay(prevDelay);
            ShadowChoreographer.setPaused(wasPaused);
        }
        controller.detach();

        // 7b. Detaching host from window during State.DISMISSING commits immediately.
        final ActivityController<Activity> activityController =
                Robolectric.buildActivity(Activity.class).create().start().resume();
        final Activity activity = activityController.get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        activityController.visible();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
        final ListView<BaseAdapter> detachList = new HorizontalListView(activity);
        detachList.setAdapter(new MutableDeckAdapter(activity, 4, 200));
        root.addView(detachList, new FrameLayout.LayoutParams(480, 240));
        layoutView(detachList, 480, 240);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
        assertTrue(detachList.isAttachedToWindow());
        final CardDeckTouchController detachController = new CardDeckTouchController();
        detachController.attach(detachList);

        final AtomicInteger detachDismissed = new AtomicInteger();
        detachController.setOnCardDismissedListener(
                (pos, id, dir) -> detachDismissed.incrementAndGet());
        assertTrue(detachController.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        assertTrue(detachController.isAnimating());
        root.removeView(detachList);
        assertFalse(detachController.isAnimating());
        assertEquals(1, detachDismissed.get());
        assertEquals(1, detachController.getDismissedCount());
        detachController.detach();

        // 7c. Disabling host (cancelItemInteractions) during State.DISMISSING commits immediately.
        final ListView<BaseAdapter> disableList =
                createStackedDeckHostWithAdapter(new MutableDeckAdapter(mContext, 4, 200));
        final CardDeckTouchController disableController = new CardDeckTouchController();
        disableController.attach(disableList);
        final AtomicInteger disableDismissed = new AtomicInteger();
        disableController.setOnCardDismissedListener(
                (pos, id, dir) -> disableDismissed.incrementAndGet());
        assertTrue(disableController.dismiss(CardDeckTouchController.SwipeDirection.LEFT));
        assertTrue(disableController.isAnimating());
        disableList.setEnabled(false);
        assertFalse(disableController.isAnimating());
        assertEquals(1, disableDismissed.get());
        assertEquals(1, disableController.getDismissedCount());
        disableController.detach();
    }

    // --- Item 8 [P1]: Saved-state persistence on CardDeckTouchController ---

    @Test
    public void cardDeckSaveAndRestoreStatePreservesUndoOrderFocusAndBoundsCapacity() {
        final ListView<BaseAdapter> listView =
                createStackedDeckHostWithAdapter(new MutableDeckAdapter(mContext, 6, 200));
        final CardDeckTouchController source = new CardDeckTouchController(8);
        source.attach(listView);

        assertTrue(source.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        advanceAnimations(source);
        assertTrue(source.dismiss(CardDeckTouchController.SwipeDirection.LEFT));
        advanceAnimations(source);
        assertTrue(source.dismiss(CardDeckTouchController.SwipeDirection.UP));
        advanceAnimations(source);
        assertTrue(source.bringToFront(4));

        final Bundle saved = source.saveState();
        source.detach();

        // Full capacity restoration preserves LIFO order and focusedPosition.
        final CardDeckTouchController restored = new CardDeckTouchController(8);
        restored.restoreState(null); // no-op
        restored.restoreState(saved);
        assertEquals(4, restored.getFocusedPosition());
        assertEquals(3, restored.getDismissedCount());
        assertTrue(restored.canUndo());

        final CardDeckTouchController.DismissedCard top = restored.undoLastDismiss();
        final CardDeckTouchController.DismissedCard mid = restored.undoLastDismiss();
        final CardDeckTouchController.DismissedCard oldest = restored.undoLastDismiss();
        assertNotNull(top);
        assertNotNull(mid);
        assertNotNull(oldest);
        assertEquals(CardDeckTouchController.SwipeDirection.UP, top.getDirection());
        assertEquals(2, top.getPosition());
        assertEquals(2L, top.getItemId());
        assertEquals(CardDeckTouchController.SwipeDirection.LEFT, mid.getDirection());
        assertEquals(1, mid.getPosition());
        assertEquals(CardDeckTouchController.SwipeDirection.RIGHT, oldest.getDirection());
        assertEquals(0, oldest.getPosition());
        assertFalse(restored.canUndo());

        // Smaller capacity bounds safely to the 2 most recent entries.
        final CardDeckTouchController bounded = new CardDeckTouchController(2);
        bounded.restoreState(saved);
        assertEquals(2, bounded.getDismissedCount());
        assertEquals(4, bounded.getFocusedPosition());
        assertEquals(
                CardDeckTouchController.SwipeDirection.UP,
                bounded.undoLastDismiss().getDirection());
        assertEquals(
                CardDeckTouchController.SwipeDirection.LEFT,
                bounded.undoLastDismiss().getDirection());
        assertNull(bounded.undoLastDismiss());
    }

    // --- Item 9 [P1]: API 21-27 pivot reset safety ---

    @Test
    @Config(sdk = {26, 35, 36})
    public void legacyApiPivotResetAvoidsExplicitLatchOnCenteredAndCleansZeroSizedEdgePivots() {
        final PivotCountingView oddView = new PivotCountingView(mContext);
        oddView.layout(0, 0, 121, 81);
        oddView.mSetPivotXCalls = 0;
        oddView.mSetPivotYCalls = 0;

        // Centered transform & reset must NOT call setPivotX/Y on an already-centered view!
        final MotionTransform3D centered = new MotionTransform3D();
        centered.applyToView(oddView, 2f);
        ItemMotionPose.resetCameraDistanceAndPivot(oddView);
        assertEquals(0, oddView.mSetPivotXCalls);
        assertEquals(0, oddView.mSetPivotYCalls);

        // Fresh unmeasured 0x0 view must NOT get setPivotX/Y latched during reset.
        final PivotCountingView freshZero = new PivotCountingView(mContext);
        freshZero.mSetPivotXCalls = 0;
        freshZero.mSetPivotYCalls = 0;
        ItemMotionPose.resetCameraDistanceAndPivot(freshZero);
        assertEquals(0, freshZero.mSetPivotXCalls);
        assertEquals(0, freshZero.mSetPivotYCalls);

        // View with explicit left-edge pivot (0f) applied by MotionTransform3D must recenter
        // cleanly when centered transform or reset runs!
        final PivotCountingView leftEdge = new PivotCountingView(mContext);
        leftEdge.layout(0, 0, 200, 100);
        final MotionTransform3D edgeTransform = new MotionTransform3D();
        edgeTransform.setPivotFractionX(0f);
        edgeTransform.setPivotFractionY(1f);
        edgeTransform.applyToView(leftEdge, 2f);
        assertEquals(0f, leftEdge.getPivotX(), 0.001f);
        assertEquals(100f, leftEdge.getPivotY(), 0.001f);
        ItemMotionPose.resetCameraDistanceAndPivot(leftEdge);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            assertFalse(leftEdge.isPivotSet());
        } else {
            assertEquals(100f, leftEdge.getPivotX(), 0.001f);
            assertEquals(50f, leftEdge.getPivotY(), 0.001f);
        }

        // View with stale non-zero edge pivot collapsed to 0x0 MUST clear stale edge pivot!
        final PivotCountingView collapsedEdge = new PivotCountingView(mContext);
        collapsedEdge.layout(0, 0, 200, 100);
        collapsedEdge.setPivotX(200f);
        collapsedEdge.setPivotY(100f);
        collapsedEdge.layout(0, 0, 0, 0);
        ItemMotionPose.resetCameraDistanceAndPivot(collapsedEdge);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            assertFalse(collapsedEdge.isPivotSet());
        } else {
            assertEquals(0f, collapsedEdge.getPivotX(), 0.001f);
            assertEquals(0f, collapsedEdge.getPivotY(), 0.001f);
        }
    }

    // --- Item 10 [P1]: Finite guards for pivot & camera distance + CoverFlowPolicy ---

    @Test
    public void finiteGuardsClampExtremeCameraDistanceAndSkipNonFinitePivots() {
        final MotionTransform3D transform = new MotionTransform3D();
        transform.setCameraDistanceMultiplier(Float.MAX_VALUE);
        final float camPx = transform.computeCameraDistancePx(3f);
        assertTrue("Camera distance must be finite", Float.isFinite(camPx));
        assertTrue(camPx > 0f);

        final PivotCountingView view = new PivotCountingView(mContext);
        view.layout(0, 0, 200, 100);
        transform.setPivotFractionX(Float.MAX_VALUE);
        transform.setPivotFractionY(-Float.MAX_VALUE);
        view.mSetPivotXCalls = 0;
        view.mSetPivotYCalls = 0;
        transform.applyToView(view, 3f);
        assertTrue(Float.isFinite(view.getCameraDistance()));
        assertEquals("Overflowing pivotX must not be written", 0, view.mSetPivotXCalls);
        assertEquals("Overflowing pivotY must not be written", 0, view.mSetPivotYCalls);

        // CoverFlowPolicy with Float.MAX_VALUE multiplier also produces finite camera distance.
        final ItemMotionPolicy extremeCoverFlow =
                CardTransformPresets.coverFlow(30f, 0.8f, 0.5f, Float.MAX_VALUE);
        extremeCoverFlow.apply(view, new ItemMotionPose(0, 100f, 0.5f, 1f, 400f, 0f, false, false));
        assertTrue(Float.isFinite(view.getCameraDistance()));
    }

    // --- Item 11 [P2]: Additional spatial, deck, backdrop, settings, a11y, TileClipping fixes ---

    @Test
    public void cardDeckProgressCancelGatingPointerMissingUndoOffsetAndLocalizedA11y() {
        // 11a. cancelActiveInteraction resets OnSwipeProgressListener to (pos, 0, 0, NONE).
        final ListView<BaseAdapter> listView =
                createStackedDeckHostWithAdapter(new MutableDeckAdapter(mContext, 4, 200));
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.setAllowedDirections(false, true, false, false); // RIGHT-only
        controller.attach(listView);

        final List<String> progressEvents = new ArrayList<>();
        controller.setOnSwipeProgressListener(
                (pos, sx, sy, dir) -> progressEvents.add(pos + ":" + sx + ":" + sy + ":" + dir));

        final View underlying = listView.getChildAt(1);
        assertNotNull(underlying);
        final float baseScale = underlying.getScaleX();

        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, 100f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 16L, 140f, 150f);
        assertTrue(controller.isDragging());
        // Vertical DOWN is disallowed -> sy must be gated to 0f!
        assertTrue(controller.getSwipeProgressX() > 0f);
        assertEquals(0f, controller.getSwipeProgressY(), 0.001f);

        // Reversing drag into disallowed LEFT -> sx == 0f, sy == 0f, dir == NONE, underlying back
        // to baseScale!
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 32L, 60f, 120f);
        assertEquals(0f, controller.getSwipeProgressX(), 0.001f);
        assertEquals(0f, controller.getSwipeProgressY(), 0.001f);
        assertEquals(baseScale, underlying.getScaleX(), 0.001f);
        assertTrue(progressEvents.get(progressEvents.size() - 1).endsWith(":0.0:0.0:NONE"));

        // Drag right again, then verify handleActionMove with missing pointerId returns true while
        // dragging.
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 48L, 145f, 120f);
        final MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties()};
        props[0].id = 99;
        props[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
        final MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};
        coords[0].x = 150f;
        coords[0].y = 120f;
        final MotionEvent foreignMove =
                MotionEvent.obtain(
                        t0,
                        t0 + 56L,
                        MotionEvent.ACTION_MOVE,
                        1,
                        props,
                        coords,
                        0,
                        0,
                        1f,
                        1f,
                        0,
                        0,
                        0,
                        0);
        try {
            assertTrue(controller.onHostTouchEvent(foreignMove));
        } finally {
            foreignMove.recycle();
        }

        // Cancel active interaction -> emits (0, 0f, 0f, NONE)!
        controller.cancelActiveInteraction();
        assertEquals("0:0.0:0.0:NONE", progressEvents.get(progressEvents.size() - 1));

        // 11b. Localized accessibility labels come from R.string.parchment_card_deck_*.
        controller.setAllowedDirections(true, true, true, true);
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        advanceAnimations(controller);
        final AccessibilityNodeInfo info = listView.createAccessibilityNodeInfo();
        String leftLabel = null;
        String undoLabel = null;
        for (final AccessibilityNodeInfo.AccessibilityAction action : info.getActionList()) {
            if (action.getId() == R.id.parchment_card_deck_dismiss_left) {
                leftLabel = String.valueOf(action.getLabel());
            } else if (action.getId() == R.id.parchment_card_deck_undo) {
                undoLabel = String.valueOf(action.getLabel());
            }
        }
        assertEquals(mContext.getString(R.string.parchment_card_deck_dismiss_left), leftLabel);
        assertEquals(mContext.getString(R.string.parchment_card_deck_undo), undoLabel);
        controller.detach();

        // 11c. undoLastDismiss gates centering by shouldCenterOnFocus (non-centered onScreen plain
        // list scrolls with offset 0 instead of centering!).
        final ListView<BaseAdapter> plainList =
                createHorizontalListView(new MutableDeckAdapter(mContext, 6, 200), 480, 240);
        final CardDeckTouchController plainDeck = new CardDeckTouchController();
        plainDeck.attach(plainList);
        assertTrue(plainDeck.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        advanceAnimations(plainDeck);
        final CardDeckTouchController.DismissedCard undone = plainDeck.undoLastDismiss();
        assertNotNull(undone);
        layoutView(plainList, 480, 240);
        final View restoredView = plainList.sceneLayout().getViewForPosition(undone.getPosition());
        assertNotNull(restoredView);
        assertEquals(0, restoredView.getLeft());
        plainDeck.detach();
    }

    @Test
    public void depthBackdropClampsBandsAndTileClippingAvoidsNaN() {
        // 11d. DepthBackdropRenderer clamps every band strictly within [0, W] x [0, H].
        final DepthBackdropRenderer renderer =
                new DepthBackdropRenderer(
                        Arrays.asList(new DepthBackdropLayer(0.5f, 100f, 0xFF112233, 0xFF445566)));
        final Bitmap bitmap = Bitmap.createBitmap(200, 150, Bitmap.Config.ARGB_8888);
        final RecordingBoundsCanvas canvas = new RecordingBoundsCanvas(bitmap);
        renderer.draw(canvas, 200, 150, 75L, false, false);
        assertFalse(canvas.mRects.isEmpty());
        for (final RectF rect : canvas.mRects) {
            assertTrue("Left bleed: " + rect, rect.left >= 0f);
            assertTrue("Top bleed: " + rect, rect.top >= 0f);
            assertTrue("Right bleed: " + rect, rect.right <= 200f);
            assertTrue("Bottom bleed: " + rect, rect.bottom <= 150f);
            assertTrue("Non-empty width expected: " + rect, rect.right > rect.left);
        }
        canvas.mRects.clear();
        renderer.draw(canvas, 200, 150, 75L, true, false);
        assertFalse(canvas.mRects.isEmpty());
        for (final RectF rect : canvas.mRects) {
            assertTrue("Vertical left bleed: " + rect, rect.left >= 0f);
            assertTrue("Vertical top bleed: " + rect, rect.top >= 0f);
            assertTrue("Vertical right bleed: " + rect, rect.right <= 200f);
            assertTrue("Vertical bottom bleed: " + rect, rect.bottom <= 150f);
            assertTrue("Non-empty height expected: " + rect, rect.bottom > rect.top);
        }
        bitmap.recycle();

        // 11f. TileClipping.fraction guards 0/0 fullArea against NaN.
        final TileClipping clipping = new TileClipping();
        final double frac = clipping.fraction(false);
        assertFalse("TileClipping.fraction must never return NaN", Double.isNaN(frac));
        assertEquals(0.0, frac, 0.0);
    }

    @Test
    public void motionChecksHandleRestrictedApplicationResolversAndNonFiniteScales() {
        final Context throwingContext =
                new ContextWrapper(mContext) {
                    @Override
                    public Context getApplicationContext() {
                        return this;
                    }

                    @Override
                    public ContentResolver getContentResolver() {
                        throw new SecurityException("Blocked ContentResolver");
                    }
                };
        assertFalse(MotionSettings.isSystemReducedMotion(throwingContext));
        final View hostWithThrowingContext = new View(throwingContext);
        final ParallaxMotionPreference pref = new ParallaxMotionPreference(hostWithThrowingContext);
        pref.observe();
        assertTrue(pref.isEnabled());
        pref.stop();
        final FlingLayerCache cache =
                new FlingLayerCache(throwingContext, FlingLayerCache.defaultLayerFactory());
        cache.attach();
        try {
            assertTrue(cache.isSupported());
            assertFalse(cache.isReducedMotionEnabled());
        } finally {
            cache.detach();
        }

        Settings.Global.putString(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, "NaN");
        assertTrue(MotionSettings.isSystemReducedMotion(mContext));
        final ParallaxMotionPreference nanPref = new ParallaxMotionPreference(new View(mContext));
        assertTrue(nanPref.isReducedMotion());
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @Test
    public void itemTransitionsAnimatingChildParticipatesInSpatialDrawOrderDetection() {
        final ListView<BaseAdapter> listView =
                createHorizontalListView(new MutableDeckAdapter(mContext, 3, 120), 360, 200);
        listView.setItemAnimationsEnabled(true);
        final View child0 = listView.getChildAt(0);
        assertNotNull(child0);
        // Simulate an active ItemTransitions animation on child0 while all other cards have
        // uniform zOrder == 5f (> 0f).
        final ItemTransitions transitions =
                ReflectionHelpers.getField(listView, "mItemTransitions");
        assertNotNull(transitions);
        transitions.beforeUpdate(
                new AdapterUpdate() {
                    @Override
                    public boolean changesStructure() {
                        return false;
                    }

                    @Override
                    public int mapPosition(final int previous) {
                        return previous;
                    }

                    @Override
                    public Object payloadAt(final int position) {
                        return position == 0 ? "payload" : UNCHANGED;
                    }
                });
        transitions.finishWhenLaidOut();
        assertTrue(transitions.isAnimating(child0));

        listView.setItemMotionPolicy(
                new SpatialMotionPolicy() {
                    @Override
                    public void evaluate(
                            @NonNull final ItemMotionPose pose,
                            @NonNull final MotionTransform3D out) {
                        out.setZOrder(5f);
                    }
                });

        final AbstractAdapterView<?, ?> host = listView;
        assertTrue(
                "Varying Z between animating child (0f) and policy cards (5f) must enable draw"
                        + " order",
                Boolean.TRUE.equals(
                        ReflectionHelpers.callInstanceMethod(
                                host, "isChildrenDrawingOrderEnabled")));
        assertEquals(0, listView.getChildDrawingOrder(3, 0));
    }

    // --- Helpers ---

    private ListView<BaseAdapter> createHorizontalListView(
            final BaseAdapter adapter, final int widthPx, final int heightPx) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final ListView<BaseAdapter> listView = new HorizontalListView(activity);
        listView.setAdapter(adapter);
        root.addView(listView, new FrameLayout.LayoutParams(widthPx, heightPx));
        layoutView(listView, widthPx, heightPx);
        return listView;
    }

    private ListView<BaseAdapter> createVerticalListView(
            final BaseAdapter adapter, final int widthPx, final int heightPx) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final ListView<BaseAdapter> listView = new VerticalListView(activity);
        listView.setAdapter(adapter);
        root.addView(listView, new FrameLayout.LayoutParams(widthPx, heightPx));
        layoutView(listView, widthPx, heightPx);
        return listView;
    }

    private ListView<BaseAdapter> createStackedDeckHostWithAdapter(final BaseAdapter adapter) {
        final ListView<BaseAdapter> listView = createHorizontalListView(adapter, 480, 240);
        listView.setItemMotionPolicy(
                new SpatialMotionPolicy() {
                    @Override
                    public void evaluate(
                            @NonNull final ItemMotionPose pose,
                            @NonNull final MotionTransform3D out) {
                        final int pos = pose.getPosition();
                        out.setZOrder(10f - pos);
                        if (pos == 1) {
                            out.setTranslationX(-200f);
                            out.setScaleX(0.92f);
                            out.setScaleY(0.92f);
                        } else if (pos == 2) {
                            out.setTranslationX(-180f);
                            out.setScaleX(0.86f);
                            out.setScaleY(0.86f);
                        }
                    }
                });
        return listView;
    }

    private static void layoutView(final View view, final int widthPx, final int heightPx) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, widthPx, heightPx);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void advanceAnimations(final CardDeckTouchController controller) {
        for (int step = 0; step < 60 && controller.isAnimating(); step++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        assertFalse(controller.isAnimating());
    }

    private static void dispatchTap(final View target, final float x, final float y) {
        final long downTime = SystemClock.uptimeMillis();
        dispatchTouch(target, MotionEvent.ACTION_DOWN, downTime, downTime, x, y);
        dispatchTouch(target, MotionEvent.ACTION_UP, downTime, downTime + 40L, x, y);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void dispatchTouch(
            final View target,
            final int action,
            final long downTime,
            final long eventTime,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static final class PivotCountingView extends View {
        int mSetPivotXCalls;
        int mSetPivotYCalls;

        PivotCountingView(final Context context) {
            super(context);
        }

        @Override
        public void setPivotX(final float pivotX) {
            mSetPivotXCalls++;
            super.setPivotX(pivotX);
        }

        @Override
        public void setPivotY(final float pivotY) {
            mSetPivotYCalls++;
            super.setPivotY(pivotY);
        }
    }

    private static final class RecordingBoundsCanvas extends Canvas {
        final List<RectF> mRects = new ArrayList<>();

        RecordingBoundsCanvas(final Bitmap bitmap) {
            super(bitmap);
        }

        @Override
        public void drawRect(@NonNull final RectF rect, @NonNull final Paint paint) {
            mRects.add(new RectF(rect));
            super.drawRect(rect, paint);
        }
    }

    private static final class VisibilitySpyFrameLayout extends FrameLayout {
        int mVisibilityChangedCount;
        int mVisibilityAggregatedCount;

        VisibilitySpyFrameLayout(final Context context) {
            super(context);
        }

        void resetVisibilityCounts() {
            mVisibilityChangedCount = 0;
            mVisibilityAggregatedCount = 0;
        }

        @Override
        protected void onVisibilityChanged(@NonNull final View changedView, final int visibility) {
            mVisibilityChangedCount++;
            super.onVisibilityChanged(changedView, visibility);
        }

        @Override
        public void onVisibilityAggregated(final boolean isVisible) {
            mVisibilityAggregatedCount++;
            super.onVisibilityAggregated(isVisible);
        }
    }

    private static final class VisibilitySpyAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mWidthPx;
        final int[] mClicks;
        final int[] mHovers;
        final int[] mGenericMotions;
        View mHideCulledOnCard1Click;

        VisibilitySpyAdapter(final Context context, final int count, final int widthPx) {
            mContext = context;
            mCount = count;
            mWidthPx = widthPx;
            mClicks = new int[count];
            mHovers = new int[count];
            mGenericMotions = new int[count];
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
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
            final VisibilitySpyFrameLayout container = new VisibilitySpyFrameLayout(mContext);
            container.setLayoutParams(new ViewGroup.LayoutParams(mWidthPx, 200));
            final Button button = new Button(mContext);
            button.setText("Card " + position);
            button.setFocusable(true);
            button.setOnClickListener(v -> {
                mClicks[position]++;
                if (position == 1 && mHideCulledOnCard1Click != null) {
                    mHideCulledOnCard1Click.setVisibility(View.INVISIBLE);
                }
            });
            button.setOnHoverListener((v, event) -> {
                mHovers[position]++;
                return true;
            });
            button.setOnGenericMotionListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_SCROLL) {
                    mGenericMotions[position]++;
                    return true;
                }
                return false;
            });
            container.addView(
                    button,
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
            return container;
        }
    }

    private static final class MutableDeckAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mExtentPx;
        private final List<Integer> mIds = new ArrayList<>();
        boolean mAllRecycledViewsWereClean = true;

        MutableDeckAdapter(final Context context, final int count, final int extentPx) {
            mContext = context;
            mExtentPx = extentPx;
            for (int i = 0; i < count; i++) {
                mIds.add(i);
            }
        }

        void removeAt(final int position) {
            if (position >= 0 && position < mIds.size()) {
                mIds.remove(position);
                notifyDataSetChanged();
            }
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Object getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) {
                if (convertView.getAlpha() != 1f
                        || convertView.getTranslationX() != 0f
                        || convertView.getTranslationY() != 0f
                        || convertView.getRotation() != 0f
                        || convertView.getScaleX() != 1f
                        || convertView.getScaleY() != 1f) {
                    mAllRecycledViewsWereClean = false;
                }
            }
            final FrameLayout container =
                    convertView instanceof FrameLayout
                            ? (FrameLayout) convertView
                            : new FrameLayout(mContext);
            if (container.getChildCount() == 0) {
                container.addView(new TextView(mContext));
            }
            ((TextView) container.getChildAt(0)).setText("Deck " + mIds.get(position));
            container.setLayoutParams(new ViewGroup.LayoutParams(mExtentPx, mExtentPx));
            return container;
        }
    }

    private static final class HorizontalListView extends ListView<BaseAdapter> {
        HorizontalListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            false);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            return createAdapterViewInitializer(context, false, recycler, layout, false, null, 0);
        }
    }

    private static final class VerticalListView extends ListView<BaseAdapter> {
        VerticalListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            return createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
        }
    }

    private static final class NoOpLayoutManagerBridge extends LayoutManagerBridge {
        private NoOpLayoutManagerBridge() {
            super(null);
        }

        @Override
        public void setAnimationStoppedListener(final AnimationStoppedListener listener) {}

        @Override
        public int onSingleTapUp(final ViewGroup parent, final View view) {
            return 0;
        }

        @Override
        public int snapTo(final ViewGroup parent) {
            return 0;
        }

        @Override
        public boolean snapsToItem() {
            return false;
        }
    }
}
