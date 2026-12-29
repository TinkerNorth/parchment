// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.View;
import mobi.parchment.widget.adapterview.ParchmentViewTestFixtures.FixedRowsAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class InteractiveTransformTest {
    private AbstractAdapterView<FixedRowsAdapter, View> mHost;
    private ItemGestures mGestures;

    @Before
    public void setUp() {
        mHost = new ListView<>(RuntimeEnvironment.getApplication());
        mHost.setAdapter(new FixedRowsAdapter(6, 200, 100, true));
        ParchmentViewTestFixtures.layoutExactly(mHost, 200, 400);
        mHost.setOnItemGestureListener(new DetachOnMove(mHost));
        mGestures = mHost.mItemGestures;
    }

    @Test
    public void keyboardMoveCannotReviveDetachedGestureOrElevateDestination() {
        final View source = mHost.sceneLayout().getViewForPosition(0);
        final View target = mHost.sceneLayout().getViewForPosition(1);
        assertTrue(mGestures.pickUpFromKeyboard(source));
        assertTrue(
                mGestures.onHostKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN),
                        mHost.mNavigation));
        assertNull(mHost.mItemGestures);
        assertTrue(mHost.transformArbiter().isPlainListBypass());
        assertEquals(0f, source.getTranslationZ(), 0f);
        assertEquals(0f, target.getTranslationZ(), 0f);
    }

    @Test
    public void clearingTheMotionPolicyDuringDragDoesNotRestoreObsoleteOffsets() {
        mHost.setItemMotionPolicy(new OffsetPolicy());
        final View source = mHost.sceneLayout().getViewForPosition(0);
        assertEquals(12f, source.getTranslationX(), 0f);
        assertTrue(mGestures.pickUpFromKeyboard(source));
        final float elevation = source.getTranslationZ();
        mHost.refreshItemMotion();
        assertEquals(elevation, source.getTranslationZ(), 0f);
        mHost.setItemMotionPolicy(null);
        mGestures.cancel();
        assertEquals(0f, source.getTranslationX(), 0f);
        assertEquals(0f, source.getTranslationZ(), 0f);
        assertTrue(mHost.transformArbiter().isPlainListBypass());
    }

    @Test
    public void pickupEndsTheCurrentTrackBeforeSavingGestureBaselines() {
        try (final ActivityController<Activity> activity =
                Robolectric.buildActivity(Activity.class).setup()) {
            activity.get().setContentView(mHost);
            ParchmentViewTestFixtures.layoutExactly(mHost, 200, 400);
            ParchmentViewTestFixtures.makeWindowVisible(mHost);
            mHost.setItemAnimationsEnabled(true);
            final View source = mHost.sceneLayout().getViewForPosition(0);
            startTransition(source);
            assertTrue(mHost.mItemTransitions.isAnimating(source));
            assertTrue(mGestures.pickUpFromKeyboard(source));
            assertFalse(mHost.mItemTransitions.isAnimating(source));
            startTransition(source);
            assertFalse(mHost.mItemTransitions.isAnimating(source));
            mGestures.cancel();
            assertEquals(0f, source.getTranslationY(), 0f);
        }
    }

    private void startTransition(final View row) {
        final int count = mHost.getCount();
        final ListDiffEngine.Difference update = new ListDiffEngine.Difference(count, count);
        for (int position = 0; position < count; position++) {
            update.mPositions[position] = position;
        }
        mHost.mItemTransitions.beforeUpdate(update);
        row.offsetTopAndBottom(20);
        mHost.mItemTransitions.finishWhenLaidOut();
    }

    @Test
    public void deckCannotDismissAnItemAlreadyBeingReordered() {
        try (final CardDeckTouchController deck = new CardDeckTouchController()) {
            deck.attach(mHost);
            final View source = deck.findCardInZOrder(null);
            assertTrue(mGestures.pickUpFromKeyboard(source));
            assertFalse(deck.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
            mGestures.cancel();
            assertTrue(deck.dismiss(CardDeckTouchController.SwipeDirection.RIGHT));
            deck.cancelActiveInteraction();
            assertTrue(mHost.transformArbiter().isPlainListBypass());
        }
    }

    private static final class OffsetPolicy implements ItemMotionPolicy {
        @Override
        public void apply(final View child, final ItemMotionPose pose) {
            child.setTranslationX(12f);
            child.setTranslationZ(2f);
        }

        @Override
        public void reset(final View child) {
            child.setTranslationX(0f);
            child.setTranslationZ(0f);
        }
    }

    private static final class DetachOnMove implements OnItemGestureListener {
        private final AbstractAdapterView<?, ?> mHost;

        DetachOnMove(final AbstractAdapterView<?, ?> host) {
            mHost = host;
        }

        @Override
        public boolean canDrag(final int position) {
            return true;
        }

        @Override
        public boolean canSwipe(final int position, final int direction) {
            return false;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            mHost.setOnItemGestureListener(null);
            return true;
        }

        @Override
        public boolean onSwipe(final int position, final int direction) {
            return false;
        }
    }
}
