// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CardDeckAndDragSelectBranchTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true);
        mActivity = mController.get();
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    private static MotionEvent touch(
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        return MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
    }

    private static MotionEvent twoPointer(
            final long downTime,
            final long eventTime,
            final int action,
            final float x0,
            final float y0,
            final float x1,
            final float y1) {
        final MotionEvent.PointerProperties[] props = {
            new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()
        };
        props[0].id = 0;
        props[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
        props[1].id = 1;
        props[1].toolType = MotionEvent.TOOL_TYPE_FINGER;
        final MotionEvent.PointerCoords[] coords = {
            new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()
        };
        coords[0].x = x0;
        coords[0].y = y0;
        coords[1].x = x1;
        coords[1].y = y1;
        return MotionEvent.obtain(
                downTime, eventTime, action, 2, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0);
    }

    @Test
    public void
            cardDeckEngineCoversSnapBackInterruptMultitouchBackgroundTapDismissUndoAndParkedRestore() {
        final SharedTestViews.HorizontalListView deck =
                new SharedTestViews.HorizontalListView(mActivity);
        final SharedTestAdapters.FixedRows rows =
                SharedTestAdapters.FixedRows.stable(6, 200, 200).withFocusable(true);
        deck.setAdapter(rows);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, deck, 400, 240);

        final AtomicInteger dismissed = new AtomicInteger();
        final CardDeckTouchController ctrl = new CardDeckTouchController();
        ctrl.setAllowedDirections(true, true, false, false);
        ctrl.setTapBackgroundToFocusEnabled(true);
        ctrl.setOnCardDismissedListener((pos, id, dir) -> dismissed.incrementAndGet());
        ctrl.attach(deck);
        final CardDeckEngine engine = ctrl.mEngine;

        // 1. Small drag on front card -> release triggers startSnapBackAnimation; interrupt
        // mid-snap-back with ACTION_DOWN!
        final View front = ctrl.findCardInZOrder(null);
        assertNotNull(front);
        final float fx = front.getLeft() + front.getWidth() * 0.5f;
        final float fy = front.getTop() + front.getHeight() * 0.5f;

        final MotionEvent d1 = touch(100, 100, MotionEvent.ACTION_DOWN, fx, fy);
        engine.handleActionDown(deck, d1);
        assertTrue(engine.canSwipeHorizontally(View.FOCUS_RIGHT));
        assertTrue(engine.canSwipeHorizontally(View.FOCUS_LEFT));
        final MotionEvent m1 = touch(100, 350, MotionEvent.ACTION_MOVE, fx + 25f, fy);
        assertTrue(engine.handleActionMove(deck, m1));
        final MotionEvent u1 = touch(100, 500, MotionEvent.ACTION_UP, fx + 25f, fy);
        engine.handleActionUp(u1);
        d1.recycle();
        m1.recycle();
        u1.recycle();

        // Catch front card mid-snap-back!
        final MotionEvent catchDown = touch(510, 510, MotionEvent.ACTION_DOWN, fx + 20f, fy);
        assertTrue(engine.handleActionDown(deck, catchDown));
        // Add second pointer, lift primary pointer (pointerId 0), then finish with pointer 1!
        assertTrue(engine.handlePointerDown());
        final MotionEvent ptrUp =
                twoPointer(
                        510,
                        520,
                        MotionEvent.ACTION_POINTER_UP
                                | (0 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        fx + 30f,
                        fy,
                        fx + 40f,
                        fy);
        assertTrue(engine.handlePointerUp(ptrUp));
        final MotionEvent dragEnd =
                twoPointer(510, 536, MotionEvent.ACTION_UP, fx + 30f, fy, fx + 260f, fy);
        engine.handleActionUp(dragEnd);
        catchDown.recycle();
        ptrUp.recycle();
        dragEnd.recycle();

        // Advance animation ticker until dismiss commits, then check parked state & undo!
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
        assertTrue(dismissed.get() >= 1);
        assertTrue(engine.isParkedDismissedChild(front));

        // 2. Tap a background card -> tracking background -> move past slop cancels; clean tap
        // bringsToFront!
        final View bgCard = ctrl.findCardInZOrder(front);
        if (bgCard != null) {
            final float bx = bgCard.getLeft() + bgCard.getWidth() * 0.5f;
            final float by = bgCard.getTop() + bgCard.getHeight() * 0.5f;
            final MotionEvent bd1 = touch(300, 300, MotionEvent.ACTION_DOWN, bx, by);
            engine.handleActionDown(deck, bd1);
            assertFalse(engine.handlePointerDown()); // cancels background tracking!
            bd1.recycle();

            final MotionEvent bd2 = touch(310, 310, MotionEvent.ACTION_DOWN, bx, by);
            engine.handleActionDown(deck, bd2);
            final MotionEvent bm2 = touch(310, 320, MotionEvent.ACTION_MOVE, bx + 60f, by);
            assertFalse(engine.handleActionMove(deck, bm2)); // slop cancels background tracking
            bd2.recycle();
            bm2.recycle();

            final MotionEvent bd3 = touch(330, 330, MotionEvent.ACTION_DOWN, bx, by);
            engine.handleActionDown(deck, bd3);
            final MotionEvent bu3 = touch(330, 340, MotionEvent.ACTION_UP, bx, by);
            engine.handleActionUp(bu3);
            bd3.recycle();
            bu3.recycle();
        }

        // 3. Programmatic dismiss under reduced motion (instant commitDismiss) + undoLastDismiss +
        // bringToFront + onHostEvent!
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        assertTrue(engine.dismiss(CardDeckTouchController.SwipeDirection.LEFT));
        assertNotNull(engine.undoLastDismiss());
        assertNotNull(engine.undoLastDismiss());
        rows.notifyDataSetChanged();
        mRoot.removeView(deck);
        mRoot.addView(deck, new FrameLayout.LayoutParams(400, 240));
        deck.setAdapter(SharedTestAdapters.FixedRows.stable(6, 200, 200).withFocusable(true));
        ParchmentViewTestFixtures.layoutExactly(deck, 400, 240);

        // 4. Disallowed vertical direction drag rejects tracking; disabled host rejects down;
        // detach cleans up!
        deck.setEnabled(false);
        final MotionEvent disDown = touch(500, 500, MotionEvent.ACTION_DOWN, fx, fy);
        assertFalse(engine.handleActionDown(deck, disDown));
        disDown.recycle();
        deck.setEnabled(true);

        final MotionEvent vDown = touch(510, 510, MotionEvent.ACTION_DOWN, fx, fy);
        engine.handleActionDown(deck, vDown);
        final MotionEvent vMove = touch(510, 520, MotionEvent.ACTION_MOVE, fx, fy + 60f);
        assertFalse(engine.handleActionMove(deck, vMove)); // vertical not allowed
        vDown.recycle();
        vMove.recycle();

        ctrl.detach();
        ctrl.detach(); // idempotent
    }

    @Test
    public void
            dragRangeSelectControllerCoversStableIdRelocationKeysMultitouchAutoScrollAndCancel() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        final MutableStableRows rows = new MutableStableRows(8);
        list.setAdapter(rows);
        list.setMultiSelectEnabled(true);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);

        final AtomicInteger changes = new AtomicInteger();
        final DragRangeSelectController lasso =
                DragRangeSelectController.attach(
                        list, (anchor, cur, count) -> changes.incrementAndGet());

        // Invalid long-click positions and disabled host return false.
        assertFalse(lasso.onItemLongClick(-1));
        assertFalse(lasso.onItemLongClick(99));
        list.setEnabled(false);
        assertFalse(lasso.onItemLongClick(0));
        list.setEnabled(true);

        // Start selection via long click in touch mode, extend via touch move, pointer down/up,
        // edge auto-scroll!
        final MotionEvent d0 = touch(100, 100, MotionEvent.ACTION_DOWN, 100f, 50f);
        assertFalse(lasso.onHostTouchEvent(d0));
        assertTrue(lasso.onItemLongClick(0));
        assertTrue(lasso.isActive());
        assertEquals(0, lasso.getAnchorPosition());

        final MotionEvent m0 = touch(100, 116, MotionEvent.ACTION_MOVE, 100f, 250f);
        assertTrue(lasso.onHostTouchEvent(m0));
        assertTrue(lasso.getCurrentPosition() >= 1);

        // Step auto-scroll while pointer is near bottom edge.
        lasso.stepAutoScroll(1_000_000_000L);

        // Secondary pointer down and lift (non-active pointer does not end; active pointer ends!).
        assertTrue(
                lasso.onHostTouchEvent(
                        twoPointer(
                                100, 130, MotionEvent.ACTION_POINTER_DOWN, 100f, 250f, 50f, 50f)));
        assertTrue(
                lasso.onHostTouchEvent(
                        twoPointer(
                                100,
                                140,
                                MotionEvent.ACTION_POINTER_UP
                                        | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                                100f,
                                250f,
                                50f,
                                50f)));
        assertTrue(lasso.isActive());
        assertTrue(
                lasso.onHostTouchEvent(
                        twoPointer(
                                100,
                                150,
                                MotionEvent.ACTION_POINTER_UP
                                        | (0 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                                100f,
                                250f,
                                50f,
                                50f)));
        assertFalse(lasso.isActive());
        d0.recycle();
        m0.recycle();

        // Stable-ID relocation during active lasso: prepend an item so anchor ID moves from pos 1
        // -> pos 2!
        lasso.startSelection(1);
        assertTrue(lasso.isActive());
        rows.prependItem(999L);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        lasso.updateSelection(3);
        assertEquals(2, lasso.getAnchorPosition());

        // Remove anchor stable ID completely -> updateSelection cancels cleanly!
        rows.removeId(101L);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        lasso.updateSelection(2);
        assertFalse(lasso.isActive());

        // Keyboard lasso navigation: DPAD_DOWN extends, ENTER confirms (repeat & non-repeat),
        // ESCAPE cancels!
        lasso.startSelection(0);
        assertTrue(
                list.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)));
        assertTrue(
                list.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN)));
        // Repeated ENTER sets handledKey without ending; fresh ENTER ends selection.
        assertTrue(
                list.dispatchKeyEvent(
                        new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 1)));
        assertTrue(
                list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)));
        assertFalse(lasso.isActive());
        assertTrue(list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)));

        // ESCAPE cancels and restores pre-lasso snapshot; modified key ignored; ACTION_CANCEL
        // cancels!
        lasso.startSelection(1);
        assertFalse(
                list.dispatchKeyEvent(
                        new KeyEvent(
                                0,
                                0,
                                KeyEvent.ACTION_DOWN,
                                KeyEvent.KEYCODE_B,
                                0,
                                KeyEvent.META_CTRL_ON)));
        assertTrue(lasso.isActive());
        assertTrue(
                list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)));
        assertFalse(lasso.isActive());

        lasso.startSelection(1);
        final MotionEvent cancelEv = touch(200, 200, MotionEvent.ACTION_CANCEL, 100f, 100f);
        assertTrue(lasso.onHostTouchEvent(cancelEv));
        assertFalse(lasso.isActive());
        cancelEv.recycle();

        lasso.close();
        lasso.close();
        assertFalse(lasso.onHostTouchEvent(touch(300, 300, MotionEvent.ACTION_DOWN, 10f, 10f)));
        assertFalse(
                lasso.onHostKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER),
                        ((AbstractAdapterView<?, ?>) list).mNavigation));
    }

    private static final class MutableStableRows extends IncrementalAdapter {
        private final java.util.ArrayList<Long> mIds = new java.util.ArrayList<>();

        MutableStableRows(final int count) {
            for (int i = 0; i < count; i++) mIds.add(100L + i);
        }

        void prependItem(final long id) {
            mIds.add(0, id);
            notifyItemRangeInserted(0, 1);
        }

        void removeId(final long id) {
            final int idx = mIds.indexOf(id);
            if (idx >= 0) {
                mIds.remove(idx);
                notifyItemRangeRemoved(idx, 1);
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
        public View getView(
                final int position, final View cv, final android.view.ViewGroup parent) {
            final View v = cv != null ? cv : new View(parent.getContext());
            v.setFocusable(true);
            v.setLayoutParams(new android.view.ViewGroup.LayoutParams(200, 100));
            return v;
        }
    }
}
