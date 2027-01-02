// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.SpatialMotion3DTestSupport.advanceControllerAnimations;
import static mobi.parchment.widget.adapterview.SpatialMotion3DTestSupport.dispatchTouch;
import static mobi.parchment.widget.adapterview.SpatialMotion3DTestSupport.layoutView;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class CardDeckTouchControllerTest {

    private final SpatialMotion3DTestSupport mHost = new SpatialMotion3DTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @After
    public void tearDown() {
        mHost.tearDown();
    }

    @Test
    public void cardDeckTouchControllerDragTiltProgressUnderlyingScaleAndZeroOvershootSnapBack() {
        final ListView<BaseAdapter> listView = mHost.createStackedDeckHost(5);
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.setMaxTiltDegrees(20f);
        controller.setDismissThresholdFraction(0.4f);
        controller.setUnderlyingScaleStep(0.08f);
        controller.attach(listView);
        assertTrue(controller.isAttached());

        final List<Float> reportedSx = new ArrayList<>();
        final List<Float> reportedSy = new ArrayList<>();
        final List<CardDeckTouchController.SwipeDirection> dismissed = new ArrayList<>();
        controller.setOnSwipeProgressListener((position, sx, sy, direction) -> {
            reportedSx.add(sx);
            reportedSy.add(sy);
        });
        controller.setOnCardDismissedListener((pos, id, dir) -> dismissed.add(dir));

        final View frontCard = listView.getChildAt(0);
        final View underlyingCard = listView.getChildAt(1);
        assertNotNull(frontCard);
        assertNotNull(underlyingCard);

        // Card width is 200px, threshold = 80px. Drag right by 48px and up by 16px (below 80px).
        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, 100f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 100L, 148f, 104f);

        assertTrue(controller.isDragging());
        assertEquals(48f, frontCard.getTranslationX(), 0.01f);
        assertEquals(-16f, frontCard.getTranslationY(), 0.01f);
        // Torque: clamp(48 / 200, -1, 1) * 20 = 4.8 deg.
        assertEquals(4.8f, frontCard.getRotation(), 0.05f);
        // Normalized progress: sx = 48 / 80 = 0.6, sy = -16 / 80 = -0.2.
        assertEquals(0.6f, controller.getSwipeProgressX(), 0.01f);
        assertEquals(-0.2f, controller.getSwipeProgressY(), 0.01f);
        assertFalse(reportedSx.isEmpty());
        assertEquals(0.6f, reportedSx.get(reportedSx.size() - 1), 0.01f);
        assertEquals(-0.2f, reportedSy.get(reportedSy.size() - 1), 0.01f);
        // Underlying card scales by 1 - 0.08 + 0.08 * max(0.6, 0.2) = 0.968.
        assertEquals(0.968f, underlyingCard.getScaleX(), 0.005f);
        assertEquals(0.968f, underlyingCard.getScaleY(), 0.005f);

        // Hold stationary then release -> critically damped zero-overshoot snap-back!
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 300L, 148f, 104f);
        dispatchTouch(listView, MotionEvent.ACTION_UP, t0, t0 + 350L, 148f, 104f);
        assertFalse(controller.isDragging());
        assertTrue(controller.isAnimating());

        // Step frame-by-frame verifying zero overshoot past 0!
        for (int frame = 0; frame < 50 && controller.isAnimating(); frame++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
            assertTrue(
                    "Snap-back must not overshoot negative X: " + frontCard.getTranslationX(),
                    frontCard.getTranslationX() >= -0.01f);
            assertTrue(
                    "Snap-back must not overshoot positive Y: " + frontCard.getTranslationY(),
                    frontCard.getTranslationY() <= 0.01f);
        }
        assertFalse(controller.isAnimating());
        assertEquals(0f, frontCard.getTranslationX(), 0.01f);
        assertEquals(0f, frontCard.getTranslationY(), 0.01f);
        assertEquals(0f, frontCard.getRotation(), 0.01f);
        assertTrue(dismissed.isEmpty());
        assertFalse(controller.canUndo());

        controller.detach();
        assertFalse(controller.isAttached());
    }

    @Test
    public void deckDismissRefreshesExistingHubBeforeTheSettingsObserverRuns() {
        try (final ActivityController<Activity> activity =
                        Robolectric.buildActivity(Activity.class).setup();
                final CardDeckTouchController deck = new CardDeckTouchController()) {
            final AbstractAdapterView<?, ?> host = mHost.mountStackedDeck(activity.get());
            final SystemEnvironmentHub hub = host.systemEnvironmentHub();
            assertTrue(hub.isAttached());
            assertFalse(hub.isReducedMotion());
            deck.attach(host);
            final List<Integer> changes = new ArrayList<>();
            try (final SystemEnvironmentHub.Subscription subscription =
                    hub.subscribe(changes::add)) {
                Settings.Global.putFloat(
                        mHost.mContext.getContentResolver(),
                        Settings.Global.ANIMATOR_DURATION_SCALE,
                        0f);
                assertTrue(changes.isEmpty());
                assertTrue(deck.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
                assertFalse(deck.isAnimating());
                assertTrue(subscription.isActive());
                assertTrue(hub.isReducedMotion());
                assertEquals(
                        Collections.singletonList(SystemEnvironmentHub.CHANGE_REDUCED_MOTION),
                        changes);
                shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, changes.size());
            }
        }
    }

    @Test
    public void cardDeckTouchControllerCommitsThresholdVelocityUndoRingAndProgrammaticDismiss() {
        final ListView<BaseAdapter> listView = mHost.createStackedDeckHost(6);
        final CardDeckTouchController controller = new CardDeckTouchController(2);
        assertEquals(2, controller.getUndoCapacity());
        controller.attach(listView);

        final List<CardDeckTouchController.DismissedCard> dismissed = new ArrayList<>();
        final List<CardDeckTouchController.DismissedCard> undone = new ArrayList<>();
        controller.setOnCardDismissedListener((pos, id, dir) ->
                dismissed.add(new CardDeckTouchController.DismissedCard(pos, id, dir)));
        controller.setOnCardUndoListener((pos, id, prevDir) ->
                undone.add(new CardDeckTouchController.DismissedCard(pos, id, prevDir)));

        // 1. Distance threshold commit (> 38% of 200px = 76px) to RIGHT.
        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, 100f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t0, t0 + 100L, 200f, 125f);
        dispatchTouch(listView, MotionEvent.ACTION_UP, t0, t0 + 200L, 200f, 125f);
        advanceControllerAnimations(controller);

        assertEquals(1, dismissed.size());
        assertEquals(CardDeckTouchController.SwipeDirection.RIGHT, dismissed.get(0).getDirection());
        assertEquals(0, dismissed.get(0).getPosition());
        assertTrue(controller.canUndo());
        assertEquals(1, controller.getDismissedCount());

        // 2. Fast velocity throw (< 76px distance, high velocity) to LEFT.
        final long t1 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t1, t1, 100f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t1, t1 + 10L, 80f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_MOVE, t1, t1 + 20L, 60f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_UP, t1, t1 + 20L, 60f, 120f);
        advanceControllerAnimations(controller);

        assertEquals(2, dismissed.size());
        assertEquals(CardDeckTouchController.SwipeDirection.LEFT, dismissed.get(1).getDirection());
        assertEquals(2, controller.getDismissedCount());

        // 3. Programmatic dismiss UP overflows ring buffer capacity=2 (oldest RIGHT evicted!).
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.UP));
        advanceControllerAnimations(controller);
        assertEquals(3, dismissed.size());
        assertEquals(CardDeckTouchController.SwipeDirection.UP, dismissed.get(2).getDirection());
        assertEquals(2, controller.getDismissedCount());

        // Disallowed direction is rejected cleanly.
        controller.setAllowedDirections(true, true, true, false);
        assertFalse(controller.dismiss(CardDeckTouchController.SwipeDirection.DOWN));

        // Multi-step LIFO undo restores UP then LEFT, then exhausts cleanly.
        final CardDeckTouchController.DismissedCard firstUndo = controller.undoLastDismiss();
        assertNotNull(firstUndo);
        assertEquals(CardDeckTouchController.SwipeDirection.UP, firstUndo.getDirection());
        assertEquals(1, controller.getDismissedCount());

        final CardDeckTouchController.DismissedCard secondUndo = controller.undoLastDismiss();
        assertNotNull(secondUndo);
        assertEquals(CardDeckTouchController.SwipeDirection.LEFT, secondUndo.getDirection());
        assertEquals(0, controller.getDismissedCount());
        assertFalse(controller.canUndo());
        assertNull(controller.undoLastDismiss());
        assertEquals(2, undone.size());
        assertEquals(dismissed.get(2), undone.get(0));
        assertEquals(dismissed.get(1), undone.get(1));

        controller.detach();
    }

    @Test
    public void cardDeckTouchControllerBringToFrontBackgroundTapReducedMotionAndAccessibility() {
        final ListView<BaseAdapter> listView = mHost.createStackedDeckHost(5);
        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.attach(listView);

        final List<Integer> focusedPositions = new ArrayList<>();
        final List<CardDeckTouchController.SwipeDirection> dismissed = new ArrayList<>();
        controller.setOnCardFocusListener((position, itemId) -> focusedPositions.add(position));
        controller.setOnCardDismissedListener((pos, id, dir) -> dismissed.add(dir));

        // 1. Programmatic Apple Wallet bringToFront(3).
        assertTrue(controller.bringToFront(3));
        assertEquals(3, controller.getFocusedPosition());
        assertEquals(Collections.singletonList(3), focusedPositions);
        assertFalse(controller.bringToFront(99));

        // 2. Tap exposed background card (card 2 sits at [234, 406] x [34, 206]) -> focuses card 2!
        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(listView, MotionEvent.ACTION_DOWN, t0, t0, 320f, 120f);
        dispatchTouch(listView, MotionEvent.ACTION_UP, t0, t0 + 30L, 320f, 120f);
        assertEquals(2, controller.getFocusedPosition());
        assertEquals(2, focusedPositions.size());
        assertEquals(Integer.valueOf(2), focusedPositions.get(1));
        layoutView(listView, 480, 240);
        assertEquals(2, listView.getFirstVisiblePosition());

        // 3. Reduced motion: dismiss commits INSTANTLY without running animation frames!
        Settings.Global.putFloat(
                mHost.mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        assertTrue(controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
        assertFalse(controller.isAnimating());
        assertEquals(1, dismissed.size());
        assertEquals(CardDeckTouchController.SwipeDirection.RIGHT, dismissed.get(0));
        assertTrue(controller.canUndo());

        // 4. Accessibility info advertises swipe, dismiss, and undo actions and executes them.
        final AccessibilityNodeInfo nodeInfo = listView.createAccessibilityNodeInfo();
        final List<Integer> actionIds = new ArrayList<>();
        for (final AccessibilityNodeInfo.AccessibilityAction action : nodeInfo.getActionList()) {
            actionIds.add(action.getId());
        }
        assertTrue(
                actionIds.contains(
                        controller.getDismissActionId(
                                CardDeckTouchController.SwipeDirection.LEFT)));
        assertTrue(actionIds.contains(AccessibilityNodeInfo.ACTION_DISMISS));
        assertTrue(actionIds.contains(controller.getUndoActionId()));

        assertTrue(
                listView.performAccessibilityAction(
                        controller.getDismissActionId(CardDeckTouchController.SwipeDirection.LEFT),
                        null));
        assertEquals(2, dismissed.size());
        assertEquals(CardDeckTouchController.SwipeDirection.LEFT, dismissed.get(1));

        assertTrue(listView.performAccessibilityAction(controller.getUndoActionId(), null));
        assertEquals(1, controller.getDismissedCount());

        controller.detach();
    }
}
