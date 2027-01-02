// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Rect;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Collections;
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
public class FocusInputAndItemGesturesBranchTest {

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
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void
            nestedBoundKeylineShelfCoversInFocusedKeylineContainsBoundShelfAndNativeFocusKeyline() {
        final ShelfStateStore store = new ShelfStateStore(8);
        final SharedTestViews.HorizontalListView[] shelves =
                new SharedTestViews.HorizontalListView[3];
        final SharedTestViews.VerticalListView<BaseAdapter> outer =
                new SharedTestViews.VerticalListView<>(mActivity);
        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 4;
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
                    public View getView(final int position, final View cv, final ViewGroup parent) {
                        if (position < 3) {
                            final FrameLayout wrapper = new FrameLayout(parent.getContext());
                            wrapper.setLayoutParams(new ViewGroup.LayoutParams(300, 120));
                            final SharedTestViews.HorizontalListView shelf =
                                    new SharedTestViews.HorizontalListView(parent.getContext());
                            shelf.setFocusAlignment(SnapAlignment.keyline(0.0, 0));
                            store.bind(
                                    100L + position,
                                    shelf,
                                    SharedTestAdapters.FixedRows.stable(6, 100, 100)
                                            .withFocusable(true));
                            shelves[position] = shelf;
                            wrapper.addView(shelf, new FrameLayout.LayoutParams(300, 120));
                            return wrapper;
                        }
                        final FrameLayout plain = new FrameLayout(parent.getContext());
                        plain.setLayoutParams(new ViewGroup.LayoutParams(300, 120));
                        final View child = new View(parent.getContext());
                        child.setFocusable(true);
                        plain.addView(child, new FrameLayout.LayoutParams(300, 120));
                        return plain;
                    }
                });
        outer.setFocusAlignment(SnapAlignment.keyline(0.0, 0));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, outer, 300, 360);

        final SharedTestViews.HorizontalListView shelf0 = shelves[0];
        assertNotNull(shelf0);
        final View shelfTile0 = shelf0.getChildAt(0);
        final View shelfTile1 = shelf0.getChildAt(1);
        assertNotNull(shelfTile0);
        assertNotNull(shelfTile1);

        final AbstractAdapterView<?, ?> outerHost = outer;
        final AbstractAdapterView<?, ?> shelfHost = shelf0;

        // Focus tile inside bound keyline shelf -> triggers inFocusedKeylineShelf &
        // containsBoundShelf & NativeFocusKeyline!
        shelfTile0.requestFocus();
        outer.requestChildFocus(outer.getChildAt(0), shelfTile0);
        outer.requestChildRectangleOnScreen(outer.getChildAt(0), new Rect(0, 0, 100, 100), false);
        outer.requestChildRectangleOnScreen(outer.getChildAt(2), new Rect(0, 0, 100, 200), true);
        shelfTile1.requestFocus();
        shelf0.requestChildFocus(shelfTile1, shelfTile1);

        // Exercise NativeFocusKeyline distance when reversed vs passive!
        shelf0.setReverseLayout(true);
        ParchmentViewTestFixtures.layoutExactly(outer, 300, 360);
        if (shelf0.getChildCount() > 0) {
            shelf0.getChildAt(0).requestFocus();
        }
        shelfHost.setSceneHost(null, true); // passive -> NativeFocusKeyline returns 0!
        if (shelf0.getChildCount() > 0) {
            shelfHost.mFocusCoordinator.requestChildFocus(
                    shelf0.getChildAt(0), shelf0.getChildAt(0));
        }
        shelfHost.setSceneHost(null, false);
        shelf0.setReverseLayout(false);

        // Exercise TabReveal & restoreDefaultFocus & focusSearch across outer rows including
        // non-shelf row!
        final ArrayList<View> focusables = new ArrayList<>();
        outer.addFocusables(focusables, View.FOCUS_FORWARD, View.FOCUSABLES_ALL);
        assertFalse(focusables.isEmpty());
        outerHost.mFocusCoordinator.onFocusSearch(shelfTile0, View.FOCUS_DOWN);
        outerHost.mFocusCoordinator.restoreDefaultFocus();
        outerHost.mFocusCoordinator.anchorFocusAfterChildDetach(outer.getChildAt(0));
        outerHost.mFocusCoordinator.clearChildFocus(outer.getChildAt(0));
    }

    @Test
    public void
            collectionInputRouterCoversConfirmKeysTextEditorSelectedRowDisabledAndGenericMotion() {
        final boolean[] rowEnabled = {true, false, true, true, true};
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return rowEnabled.length;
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
                    public boolean areAllItemsEnabled() {
                        return false;
                    }

                    @Override
                    public boolean isEnabled(final int position) {
                        return rowEnabled[position];
                    }

                    @Override
                    public View getView(final int position, final View cv, final ViewGroup parent) {
                        final View v =
                                position == 2
                                        ? new EditText(parent.getContext())
                                        : new View(parent.getContext());
                        v.setFocusable(true);
                        v.setLayoutParams(new ViewGroup.LayoutParams(200, 100));
                        return v;
                    }
                });
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 350);
        final AbstractAdapterView<?, ?> host = list;

        final AtomicInteger clicks = new AtomicInteger();
        final AtomicInteger longClicks = new AtomicInteger();
        list.setOnItemClickListener((parent, view, pos, id) -> clicks.incrementAndGet());
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            longClicks.incrementAndGet();
            return true;
        });

        // 1. Selected position (no focused child) resolves via resolveConfirmTargetRow -> ENTER
        // down/longPress/up!
        list.setSelection(0);
        final KeyEvent enterDown = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER);
        assertTrue(list.dispatchKeyEvent(enterDown));
        final KeyEvent enterUp = new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER);
        assertTrue(list.dispatchKeyEvent(enterUp));
        assertTrue(clicks.get() >= 1);

        // Long press via confirm key!
        final KeyEvent centerDown =
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(list.dispatchKeyEvent(centerDown));
        assertTrue(list.onKeyLongPress(KeyEvent.KEYCODE_DPAD_CENTER, centerDown));
        assertTrue(longClicks.get() >= 1);
        assertTrue(
                list.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)));

        // 2. Disabled row (position 1) rejected by resolveConfirmTargetRow & onClick!
        list.setSelection(1);
        assertFalse(
                list.onKeyDown(
                        KeyEvent.KEYCODE_BUTTON_A,
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A)));
        final View row1 = list.getChildAt(1);
        if (row1 != null) {
            host.mInputRouter.onClick(row1);
            host.mInputRouter.onLongClick(row1);
        }

        // 3. EditText row (position 2) returns false from beginConfirmKey (onCheckIsTextEditor ==
        // true)!
        final View row2 = list.getChildAt(2);
        if (row2 != null) {
            row2.requestFocus();
            assertFalse(
                    list.onKeyDown(
                            KeyEvent.KEYCODE_ENTER,
                            new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)));
        }

        // 4. Generic motion scroll wheel + scroll direction queries + disabled/passive router
        // guards!
        final MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties()};
        props[0].id = 0;
        final MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};
        coords[0].setAxisValue(MotionEvent.AXIS_VSCROLL, -1f);
        final MotionEvent wheel =
                MotionEvent.obtain(
                        100,
                        100,
                        MotionEvent.ACTION_SCROLL,
                        1,
                        props,
                        coords,
                        0,
                        0,
                        1f,
                        1f,
                        0,
                        0,
                        InputDevice.SOURCE_CLASS_POINTER,
                        0);
        list.onGenericMotionEvent(wheel);
        wheel.recycle();

        assertTrue(list.canScrollVertically(1) || list.canScrollVertically(-1));
        assertFalse(list.canScrollHorizontally(1));
        host.mInputRouter.cancelPendingInput();
        list.setEnabled(false);
        assertFalse(
                list.onKeyDown(
                        KeyEvent.KEYCODE_DPAD_DOWN,
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)));
        list.setEnabled(true);
    }

    @Test
    public void itemGesturesCoversKeyboardPickupMoveDropCancelAndUnstableAdapter() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        final ReorderRows adapter = new ReorderRows(6, true);
        list.setAdapter(adapter);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 350);

        final AtomicInteger moves = new AtomicInteger();
        final boolean[] canDrag = {true};
        final boolean[] acceptMove = {true};
        final OnItemGestureListener listener =
                new OnItemGestureListener() {
                    @Override
                    public boolean canDrag(final int position) {
                        return canDrag[0];
                    }

                    @Override
                    public boolean onMove(final int fromPosition, final int toPosition) {
                        if (!acceptMove[0]) return false;
                        moves.incrementAndGet();
                        adapter.move(fromPosition, toPosition);
                        return true;
                    }

                    @Override
                    public boolean canSwipe(final int position, final int direction) {
                        return false;
                    }

                    @Override
                    public boolean onSwipe(final int position, final int direction) {
                        return false;
                    }
                };
        list.setOnItemGestureListener(listener);

        final AbstractAdapterView<?, ?> host = list;
        final ItemGestures gestures = host.mItemGestures;
        assertNotNull(gestures);
        final View row0 = list.getChildAt(0);
        assertNotNull(row0);
        row0.requestFocus();

        // Pick up via keyboard, move down, then drop with ENTER (repeated & fresh)!
        assertTrue(gestures.pickUpFromKeyboard(row0));
        assertFalse(gestures.pickUpFromKeyboard(row0)); // already dragging
        assertTrue(
                list.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)));
        assertTrue(
                list.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN)));
        assertTrue(moves.get() >= 1);

        // Repeat ENTER keeps handledKey without canceling; fresh ENTER cancels/drops!
        assertTrue(
                list.dispatchKeyEvent(
                        new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 1)));
        assertTrue(
                list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)));
        assertTrue(list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)));

        // Pick up again and cancel with ESCAPE; also test rejected onMove and disabled canDrag!
        final View freshRow0 = list.getChildAt(0);
        freshRow0.requestFocus();
        assertTrue(gestures.pickUpFromKeyboard(freshRow0));
        acceptMove[0] = false;
        assertTrue(
                list.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)));
        acceptMove[0] = true;
        assertTrue(
                list.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)));

        // Direct moveItem guards (same pos, invalid pos, valid pos) & unstable-ID keyboard move!
        assertFalse(gestures.moveItem(0, 0));
        assertFalse(gestures.moveItem(-1, 1));
        assertTrue(gestures.moveItem(0, 1));

        final ReorderRows unstable = new ReorderRows(5, false);
        list.setAdapter(unstable);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 350);
        final View u0 = list.getChildAt(0);
        u0.requestFocus();
        assertTrue(gestures.pickUpFromKeyboard(u0));
        assertTrue(
                list.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)));
        canDrag[0] = false;
        assertFalse(
                gestures.onHostKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN),
                        host.mNavigation));
        assertFalse(gestures.pickUpFromKeyboard(null));
    }

    private static final class ReorderRows extends IncrementalAdapter {
        private final ArrayList<Long> mIds = new ArrayList<>();
        private final boolean mStable;

        ReorderRows(final int count, final boolean stable) {
            mStable = stable;
            for (int i = 0; i < count; i++) mIds.add(500L + i);
        }

        void move(final int from, final int to) {
            Collections.swap(mIds, from, to);
            notifyItemRangeMoved(from, to, 1);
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
            return mStable;
        }

        @Override
        public View getView(final int position, final View cv, final ViewGroup parent) {
            final View v = cv != null ? cv : new View(parent.getContext());
            v.setFocusable(true);
            v.setLayoutParams(new ViewGroup.LayoutParams(200, 100));
            return v;
        }
    }
}
