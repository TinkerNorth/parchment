// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Canvas;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.R;
import mobi.parchment.widget.haptics.HapticDetentConfig;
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
public class ItemGesturesAndCheckedItemsTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    private static final class LookupRows extends BaseAdapter implements StableIdLookup {
        final List<Long> mIds = new ArrayList<>();
        boolean mStableIds = true;
        boolean mDisableAll;
        int mDisabledPosition = -1;
        boolean mEditorChild;

        LookupRows(final int count) {
            for (int i = 0; i < count; i++) mIds.add(100L + i);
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
            return mStableIds;
        }

        @Override
        public int positionForStableId(final long id) {
            return mIds.indexOf(id);
        }

        @Override
        public boolean isEnabled(final int position) {
            return !mDisableAll && position != mDisabledPosition;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View v =
                    convertView != null
                            ? convertView
                            : (mEditorChild
                                    ? new EditText(parent.getContext())
                                    : new View(parent.getContext()));
            v.setLayoutParams(new ViewGroup.LayoutParams(200, 60));
            v.setFocusable(true);
            return v;
        }
    }

    @Test
    public void itemGesturesCoversTouchSwipeDragKeyboardReorderOverlayAndA11y() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        final LookupRows rows = new LookupRows(12);
        list.setAdapter(rows);
        list.setHapticDetentConfig(HapticDetentConfig.defaults());
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 360);
        final AbstractAdapterView<?, ?> host = list;

        final AtomicInteger moves = new AtomicInteger();
        final AtomicInteger swipes = new AtomicInteger();
        final AtomicInteger overlays = new AtomicInteger();
        final boolean[] allowDrag = {true};
        final boolean[] nullHandle = {false};
        final CharSequence[] customLabel = {"Archive"};

        final OnItemGestureListener listener =
                new OnItemGestureListener() {
                    @Override
                    public boolean canDrag(final int position) {
                        return allowDrag[0];
                    }

                    @Override
                    public View getDragHandle(final View row, final int position) {
                        return nullHandle[0] ? null : row;
                    }

                    @Override
                    public void onDrawDropTarget(
                            final Canvas canvas, final View target, final int from, final int to) {
                        overlays.incrementAndGet();
                    }

                    @Override
                    public boolean canSwipe(final int position, final int direction) {
                        return true;
                    }

                    @Override
                    public CharSequence getSwipeActionLabel(
                            final int position, final int direction) {
                        return customLabel[0];
                    }

                    @Override
                    public boolean onMove(final int from, final int to) {
                        final long moved = rows.mIds.remove(from);
                        rows.mIds.add(to, moved);
                        moves.incrementAndGet();
                        return true;
                    }

                    @Override
                    public boolean onSwipe(final int position, final int direction) {
                        swipes.incrementAndGet();
                        return true;
                    }
                };

        final ItemGestures gestures = new ItemGestures(host, listener, host.sceneLayout());

        // Static auto-scroll math delegates.
        assertTrue(ItemGestures.computeAutoScrollProximity(5f, 360, 48) >= 0f);
        assertTrue(ItemGestures.computeAutoScrollSpeedPxPerSec(0.5f, 500f) > 0f);
        assertTrue(ItemGestures.computeClampedFrameDeltaNanos(1_000_000L, 17_000_000L) > 0L);

        // Touch swipe across row 0 -> crosses threshold, uncrosses, recrosses, then drops ->
        // onSwipe!
        final MotionEvent down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 20f, 30f, 0);
        assertFalse(gestures.touch(down));
        assertTrue(gestures.canSwipeHorizontally(View.FOCUS_RIGHT));
        final MotionEvent moveBig =
                MotionEvent.obtain(0L, 16L, MotionEvent.ACTION_MOVE, 150f, 30f, 0);
        assertTrue(gestures.touch(moveBig));
        final MotionEvent moveBack =
                MotionEvent.obtain(0L, 32L, MotionEvent.ACTION_MOVE, 35f, 30f, 0);
        assertTrue(gestures.touch(moveBack));
        final MotionEvent moveEnd =
                MotionEvent.obtain(0L, 48L, MotionEvent.ACTION_MOVE, 160f, 30f, 0);
        assertTrue(gestures.touch(moveEnd));
        final MotionEvent up = MotionEvent.obtain(0L, 64L, MotionEvent.ACTION_UP, 160f, 30f, 0);
        assertTrue(gestures.touch(up));
        assertEquals(1, swipes.get());
        down.recycle();
        moveBig.recycle();
        moveBack.recycle();
        moveEnd.recycle();
        up.recycle();

        // Touch long-press drag pickup -> followPointer -> updateDropTarget -> onDrawOverlay ->
        // onAutoScrolled -> drop -> onMove!
        final View row0 = host.getChildAt(0);
        final MotionEvent d2 = MotionEvent.obtain(100L, 100L, MotionEvent.ACTION_DOWN, 50f, 30f, 0);
        gestures.touch(d2);
        assertTrue(gestures.pickUp(row0));
        assertTrue(gestures.isAutoScrollActive());
        final MotionEvent dragMove =
                MotionEvent.obtain(100L, 120L, MotionEvent.ACTION_MOVE, 50f, 95f, 0);
        assertTrue(gestures.touch(dragMove));
        assertTrue(gestures.hasActiveDropTarget());
        final Canvas overlayCanvas =
                new Canvas(
                        android.graphics.Bitmap.createBitmap(
                                200, 360, android.graphics.Bitmap.Config.ARGB_8888)) {
                    @Override
                    public boolean clipRect(
                            final int left, final int top, final int right, final int bottom) {
                        return left < right && top < bottom;
                    }
                };
        gestures.onDrawOverlay(overlayCanvas);
        assertTrue(overlays.get() >= 1);
        gestures.onAutoScrolled(10);
        gestures.stepAutoScroll(1_000_000_000L);
        final MotionEvent dragUp =
                MotionEvent.obtain(100L, 140L, MotionEvent.ACTION_UP, 50f, 95f, 0);
        assertTrue(gestures.touch(dragUp));
        assertEquals(1, moves.get());
        d2.recycle();
        dragMove.recycle();
        dragUp.recycle();

        // Pointer cancel & removal paths.
        final MotionEvent d3 = MotionEvent.obtain(200L, 200L, MotionEvent.ACTION_DOWN, 50f, 30f, 0);
        gestures.touch(d3);
        assertTrue(gestures.pickUp(host.getChildAt(0)));
        gestures.removed(host.getChildAt(0));
        final MotionEvent cancelEv =
                MotionEvent.obtain(200L, 210L, MotionEvent.ACTION_CANCEL, 50f, 30f, 0);
        gestures.touch(cancelEv);
        d3.recycle();
        cancelEv.recycle();

        // Keyboard reordering: pickUpFromKeyboard (null handle rejected, valid accepted), DPAD_DOWN
        // move, ESCAPE finish, ACTION_UP consumed.
        nullHandle[0] = true;
        assertFalse(gestures.pickUpFromKeyboard(host.getChildAt(0)));
        nullHandle[0] = false;
        final View child0 = host.getChildAt(0);
        child0.requestFocus();
        assertTrue(gestures.pickUpFromKeyboard(child0));
        assertTrue(
                gestures.onHostKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN),
                        host.mNavigation));
        assertTrue(
                gestures.onHostKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN),
                        host.mNavigation));
        // Also test moveFromKeyboard without stable IDs.
        rows.mStableIds = false;
        assertTrue(
                gestures.onHostKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP),
                        host.mNavigation));
        rows.mStableIds = true;
        assertTrue(
                gestures.onHostKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE),
                        host.mNavigation));
        assertTrue(
                gestures.onHostKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE),
                        host.mNavigation));
        assertFalse(
                gestures.onHostKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN),
                        host.mNavigation));

        // Accessibility populate (custom & default labels) and perform actions.
        final AccessibilityNodeInfo info = new AccessibilityNodeInfo();
        gestures.onPopulateItemAccessibility(1, info);
        customLabel[0] = null;
        gestures.onPopulateItemAccessibility(1, new AccessibilityNodeInfo());
        assertTrue(gestures.onPerformItemAccessibilityAction(1, R.id.parchment_move_earlier));
        assertTrue(gestures.onPerformItemAccessibilityAction(0, R.id.parchment_move_later));
        assertTrue(gestures.onPerformItemAccessibilityAction(0, R.id.parchment_swipe_start));
        assertTrue(gestures.onPerformItemAccessibilityAction(0, R.id.parchment_swipe_end));
        assertFalse(gestures.onPerformItemAccessibilityAction(0, android.R.id.copy));
        assertFalse(gestures.onPerformItemAccessibilityAction(-1, R.id.parchment_swipe_start));

        // Host lifecycle cancellation and detach.
        gestures.onHostEvent(HostLifecycleHub.EVENT_WINDOW_FOCUS_LOST);
        gestures.cancelKeyboardMove();
        gestures.detach();
    }

    @Test
    public void
            checkedItemsCoversKeysShiftClickLassoSnapshotStableLookupReconcileAndLongIntTable() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        final LookupRows rows = new LookupRows(24);
        list.setAdapter(rows);
        list.setMultiSelectEnabled(true);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 360);
        final AbstractAdapterView<?, ?> host = list;
        final CheckedItems checked = host.mCheckedItems;

        // onItemClick normal toggle, SHIFT range, CTRL+SHIFT additive range.
        checked.onItemClick(1, 0);
        assertTrue(checked.checked(1));
        checked.onItemClick(4, KeyEvent.META_SHIFT_ON);
        assertTrue(checked.checked(2) && checked.checked(4));
        checked.onItemClick(6, KeyEvent.META_SHIFT_ON | KeyEvent.META_CTRL_ON);
        assertTrue(checked.checked(6));

        // Keyboard shortcuts: CTRL+A (presized > 16!), ESCAPE clear, CTRL+SPACE toggle,
        // SHIFT+DPAD_DOWN, CTRL+DPAD_DOWN, ACTION_UP.
        final View child0 = host.getChildAt(0);
        child0.requestFocus();
        assertTrue(
                checked.onHostKeyEvent(
                        new KeyEvent(
                                0,
                                0,
                                KeyEvent.ACTION_DOWN,
                                KeyEvent.KEYCODE_A,
                                0,
                                KeyEvent.META_CTRL_ON),
                        host.mNavigation));
        assertEquals(24, checked.ids().length);
        assertTrue(
                checked.onHostKeyEvent(
                        new KeyEvent(
                                0,
                                0,
                                KeyEvent.ACTION_UP,
                                KeyEvent.KEYCODE_A,
                                0,
                                KeyEvent.META_CTRL_ON),
                        host.mNavigation));

        assertTrue(
                checked.onHostKeyEvent(
                        new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE, 0, 0),
                        host.mNavigation));
        assertEquals(0, checked.ids().length);
        assertTrue(
                checked.onHostKeyEvent(
                        new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE, 1, 0),
                        host.mNavigation));
        assertTrue(
                checked.onHostKeyEvent(
                        new KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE, 0, 0),
                        host.mNavigation));

        assertTrue(
                checked.onHostKeyEvent(
                        new KeyEvent(
                                0,
                                0,
                                KeyEvent.ACTION_DOWN,
                                KeyEvent.KEYCODE_SPACE,
                                0,
                                KeyEvent.META_CTRL_ON),
                        host.mNavigation));
        assertTrue(checked.checked(0));
        assertTrue(
                checked.onHostKeyEvent(
                        new KeyEvent(
                                0,
                                0,
                                KeyEvent.ACTION_DOWN,
                                KeyEvent.KEYCODE_DPAD_DOWN,
                                0,
                                KeyEvent.META_SHIFT_ON),
                        host.mNavigation));
        assertTrue(
                checked.onHostKeyEvent(
                        new KeyEvent(
                                0,
                                0,
                                KeyEvent.ACTION_DOWN,
                                KeyEvent.KEYCODE_DPAD_DOWN,
                                0,
                                KeyEvent.META_CTRL_ON),
                        host.mNavigation));
        assertFalse(
                checked.onHostKeyEvent(
                        new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0, 0),
                        host.mNavigation));

        // Lasso snapshot apply & restore with StableIdLookup AND with non-lookup shifted adapter.
        final CheckedItems.LongIntTable snap = checked.captureLassoSnapshot();
        assertTrue(checked.applyLassoRange(snap, 2, 5, true) >= 4);
        checked.applyLassoRange(snap, 3, 4, false);
        checked.restoreLassoSnapshot(snap);
        checked.restoreLassoSnapshot(snap); // idempotent equal path

        // Swap to non-StableIdLookup adapter to cover full-scan populateLiveFromSnapshot +
        // reconcile!
        final SharedTestAdapters.FixedRows plain = SharedTestAdapters.FixedRows.stable(20, 200, 60);
        list.setAdapter(plain);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 360);
        checked.set(0, true);
        checked.set(3, true);
        final CheckedItems.LongIntTable plainSnap = checked.captureLassoSnapshot();
        // Shift IDs so hint fails and triggers scan path!
        plain.mFirstId = 2L;
        checked.restoreLassoSnapshot(plainSnap);
        // Restore with missing & present IDs via reconcile (non-StableIdLookup).
        checked.restore(new long[] {2L, 5L, 999L});
        assertEquals(2, checked.ids().length);

        // Duplicate stable IDs during reconcile throws IllegalArgumentException.
        final BaseAdapter dupAdapter =
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 2;
                    }

                    @Override
                    public Object getItem(final int position) {
                        return position;
                    }

                    @Override
                    public long getItemId(final int position) {
                        return 42L;
                    }

                    @Override
                    public boolean hasStableIds() {
                        return true;
                    }

                    @Override
                    public View getView(final int position, final View cv, final ViewGroup p) {
                        return cv != null ? cv : new View(p.getContext());
                    }
                };
        list.setAdapter(dupAdapter);
        assertThrows(IllegalArgumentException.class, () -> checked.restore(new long[] {42L}));

        // Accessibility action SELECT / CLEAR_SELECTION / unknown + requireRestore +
        // restoreState(null).
        list.setAdapter(rows);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 360);
        checked.clear();
        assertTrue(checked.action(0, AccessibilityNodeInfo.ACTION_SELECT));
        assertFalse(checked.action(0, AccessibilityNodeInfo.ACTION_SELECT));
        assertTrue(checked.action(0, AccessibilityNodeInfo.ACTION_CLEAR_SELECTION));
        assertFalse(checked.action(0, AccessibilityNodeInfo.ACTION_CLICK));
        checked.onPopulateItemAccessibility(0, new AccessibilityNodeInfo());
        checked.restoreState(null);
        assertTrue(checked.restoreRequired());

        // All-disabled selectAll clears presized table; empty adapter lasso clears checked.
        rows.mDisableAll = true;
        checked.onHostKeyEvent(
                new KeyEvent(
                        0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A, 0, KeyEvent.META_CTRL_ON),
                host.mNavigation);
        assertEquals(0, checked.ids().length);
        rows.mDisableAll = false;
        checked.set(0, true);
        rows.mIds.clear();
        rows.notifyDataSetChanged();
        assertEquals(0, checked.applyLassoRange(snap, 0, 1, true));
        list.setAdapter(null);
        checked.restoreLassoSnapshot(snap);
    }
}
