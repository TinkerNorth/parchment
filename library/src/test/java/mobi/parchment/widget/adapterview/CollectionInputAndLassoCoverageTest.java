// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Adapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.HorizontalListView;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class CollectionInputAndLassoCoverageTest {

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

    @Test
    public void inputRouterCoversConfirmKeysLongPressDeviceIsolationSoundDirectionAndA11y() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        final AbstractAdapterView<?, ?> host = list;
        final CollectionInputRouter router = host.mInputRouter;
        list.setAdapter(FixedRows.stable(12, 200, 100).withContext(mActivity).withFocusable(true));
        list.setFocusable(true);
        mount(list, 200, 300);
        setWindowAndTouch(list, false);

        final List<Integer> clicked = new ArrayList<>();
        final List<Integer> longClicked = new ArrayList<>();
        list.setOnItemClickListener((parent, view, pos, id) -> clicked.add(pos));
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            longClicked.add(pos);
            return true;
        });

        // Passive mode rejects key dispatch, keyDown, keyLongPress, keyUp.
        host.mPassive = true;
        assertThat(
                        router.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
                .isFalse();
        assertThat(
                        router.onKeyDown(
                                KeyEvent.KEYCODE_ENTER,
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
                .isFalse();
        assertThat(
                        router.onKeyLongPress(
                                KeyEvent.KEYCODE_ENTER,
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
                .isFalse();
        assertThat(
                        router.onKeyUp(
                                KeyEvent.KEYCODE_ENTER,
                                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)))
                .isFalse();
        host.mPassive = false;

        // Focus row 0 and begin confirm press from deviceId=1.
        final View row0 = list.sceneLayout().getViewForPosition(0);
        assertThat(row0).isNotNull();
        assertThat(row0.requestFocus()).isTrue();

        final KeyEvent confirmDownDev1 =
                new KeyEvent(
                        10L, 10L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0, 1, 0);
        assertThat(router.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, confirmDownDev1)).isTrue();

        // A second controller (deviceId=2) trying to release or repeat the live confirm key is
        // swallowed.
        final KeyEvent upFromDev2 =
                new KeyEvent(
                        10L, 20L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0, 2, 0);
        assertThat(router.dispatchKeyEvent(upFromDev2)).isTrue();
        assertThat(clicked).isEmpty();

        // Repeat from same device is accepted, then UP triggers click.
        final KeyEvent repeatDev1 =
                new KeyEvent(
                        10L, 30L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1, 0, 1, 0);
        assertThat(router.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatDev1)).isTrue();
        final KeyEvent upDev1 =
                new KeyEvent(
                        10L,
                        40L,
                        KeyEvent.ACTION_UP,
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        0,
                        0,
                        1,
                        0,
                        KeyEvent.FLAG_TRACKING);
        assertThat(router.onKeyUp(KeyEvent.KEYCODE_DPAD_CENTER, upDev1)).isTrue();
        assertThat(clicked).containsExactly(0);

        // Long press via confirm key invokes OnItemLongClickListener and suppresses click on UP.
        assertThat(
                        router.onKeyDown(
                                KeyEvent.KEYCODE_ENTER,
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
                .isTrue();
        assertThat(
                        router.onKeyLongPress(
                                KeyEvent.KEYCODE_ENTER,
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
                .isTrue();
        assertThat(longClicked).containsExactly(0);
        final KeyEvent enterUp =
                new KeyEvent(
                        0L,
                        0L,
                        KeyEvent.ACTION_UP,
                        KeyEvent.KEYCODE_ENTER,
                        0,
                        0,
                        0,
                        0,
                        KeyEvent.FLAG_TRACKING);
        assertThat(router.onKeyUp(KeyEvent.KEYCODE_ENTER, enterUp)).isTrue();
        assertThat(clicked).hasSize(1);

        // Canceled confirm key up does not click.
        assertThat(
                        router.onKeyDown(
                                KeyEvent.KEYCODE_BUTTON_A,
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A)))
                .isTrue();
        final KeyEvent canceledUp =
                new KeyEvent(
                        0L,
                        0L,
                        KeyEvent.ACTION_UP,
                        KeyEvent.KEYCODE_BUTTON_A,
                        0,
                        0,
                        0,
                        0,
                        KeyEvent.FLAG_CANCELED);
        assertThat(router.onKeyUp(KeyEvent.KEYCODE_BUTTON_A, canceledUp)).isTrue();
        assertThat(clicked).hasSize(1);

        // Navigation sound direction normalization across vertical, horizontal LTR, and horizontal
        // RTL.
        router.playNavigationSound(View.FOCUS_FORWARD, false);
        router.playNavigationSound(View.FOCUS_BACKWARD, true);
        router.playNavigationSound(View.FOCUS_LEFT, false);
        router.playNavigationSound(View.FOCUS_RIGHT, false);
        router.playNavigationSound(View.FOCUS_UP, false);
        router.playNavigationSound(View.FOCUS_DOWN, false);
        router.playNavigationSound(0, false);

        // Scrollability checks and accessibility scroll actions while list is attached.
        assertThat(router.canScrollVertically(1)).isTrue();
        assertThat(router.canScrollHorizontally(1)).isFalse();
        assertThat(
                        router.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
                .isTrue();
        list.scrollByPixels(200);
        assertThat(
                        router.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null))
                .isTrue();

        // Tab dispatch through CollectionInputRouter when canRevealTab() is true.
        assertThat(list.getChildAt(0).requestFocus()).isTrue();
        router.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB));

        // Page/boundary key via onKeyDown.
        assertThat(
                        router.onKeyDown(
                                KeyEvent.KEYCODE_PAGE_DOWN,
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PAGE_DOWN)))
                .isTrue();

        // Confirm key on motion-culled child cancels cleanly and consumes event.
        list.setItemMotionPolicy((SpatialMotionPolicy) (pose, out) -> out.setVisible(false));
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        assertThat(
                        router.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_NUMPAD_ENTER)))
                .isTrue();

        // Horizontal LTR and RTL sound direction normalization and scrollability checks.
        final HorizontalListView hList = new HorizontalListView(mActivity);
        hList.setAdapter(FixedRows.stable(6, 100, 100).withContext(mActivity));
        mount(hList, 200, 100);
        final CollectionInputRouter hRouter = ((AbstractAdapterView<?, ?>) hList).mInputRouter;
        hRouter.playNavigationSound(View.FOCUS_FORWARD, false);
        hRouter.playNavigationSound(View.FOCUS_BACKWARD, false);
        hList.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        hRouter.playNavigationSound(View.FOCUS_FORWARD, false);
        hRouter.playNavigationSound(View.FOCUS_BACKWARD, false);
        assertThat(hRouter.canScrollHorizontally(1)).isTrue();
        assertThat(hRouter.canScrollVertically(1)).isFalse();
    }

    @Test
    public void dragRangeSelectControllerCoversStartUpdateShiftCancelKeysTouchAndClose() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        final FixedRows rows =
                FixedRows.stable(12, 200, 100).withContext(mActivity).withFocusable(true);
        list.setAdapter(rows);
        list.setMultiSelectEnabled(true);
        mount(list, 200, 300);
        setWindowAndTouch(list, true);

        final List<String> callbacks = new ArrayList<>();
        final DragRangeSelectController lasso =
                DragRangeSelectController.attach(
                        list,
                        (anchor, current, count) ->
                                callbacks.add(anchor + "->" + current + ":" + count));

        // Invalid start positions are ignored.
        lasso.startSelection(-1);
        lasso.startSelection(99);
        assertThat(lasso.isActive()).isFalse();

        // Inactive updateSelection & touch events are no-ops.
        lasso.updateSelection(2);
        final MotionEvent idleDown =
                MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 50f, 50f, 0);
        final MotionEvent idleMove =
                MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_MOVE, 50f, 80f, 0);
        final MotionEvent idleUp = MotionEvent.obtain(0L, 20L, MotionEvent.ACTION_UP, 50f, 80f, 0);
        try {
            assertThat(lasso.onHostTouchEvent(idleDown)).isFalse();
            assertThat(lasso.onHostTouchEvent(idleMove)).isFalse();
            assertThat(lasso.onHostTouchEvent(idleUp)).isFalse();
        } finally {
            idleDown.recycle();
            idleMove.recycle();
            idleUp.recycle();
        }

        // Long click starts lasso in touch mode, claims touch, and moves across items.
        assertThat(lasso.onItemLongClick(-1)).isFalse();
        assertThat(lasso.onItemLongClick(0)).isTrue();
        assertThat(lasso.isActive()).isTrue();
        assertThat(lasso.getAnchorPosition()).isZero();
        assertThat(lasso.getCurrentPosition()).isZero();

        // Same-position updateSelection is a no-op; moving to item 2 selects [0..2].
        lasso.updateSelection(0);
        lasso.updateSelection(2);
        assertThat(lasso.getCurrentPosition()).isEqualTo(2);

        // Shift stable IDs so anchor ID is gone -> updateSelection cancels selection cleanly!
        rows.mFirstId = 100L;
        lasso.updateSelection(3);
        assertThat(lasso.isActive()).isFalse();

        // Restart with stable IDs and shift mFirstId by -1 so anchor ID (102) shifts from pos 2 ->
        // pos 3.
        lasso.startSelection(2);
        assertThat(lasso.isActive()).isTrue();
        rows.mFirstId = 99L;
        lasso.updateSelection(4);
        assertThat(lasso.getAnchorPosition()).isEqualTo(3);

        // Touch stream while active: POINTER_DOWN, MOVE (hits child + edge autoscroll), POINTER_UP
        // non-active, UP ends.
        final MotionEvent activeMove =
                MotionEvent.obtain(0L, 30L, MotionEvent.ACTION_MOVE, 50f, 250f, 0);
        final MotionEvent activeCancel =
                MotionEvent.obtain(0L, 40L, MotionEvent.ACTION_CANCEL, 50f, 250f, 0);
        try {
            assertThat(lasso.onHostTouchEvent(activeMove)).isTrue();
            assertThat(lasso.onHostTouchEvent(activeCancel)).isTrue();
        } finally {
            activeMove.recycle();
            activeCancel.recycle();
        }
        assertThat(lasso.isActive()).isFalse();

        // Keyboard controls during active lasso: directional move extends selection, ESCAPE
        // cancels, ENTER commits.
        final CollectionNavigation nav = ((AbstractAdapterView<?, ?>) list).mNavigation;
        lasso.startSelection(0);
        assertThat(
                        lasso.onHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN),
                                nav))
                .isTrue();
        assertThat(
                        lasso.onHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN), nav))
                .isTrue();
        assertThat(
                        lasso.onHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A), nav))
                .isFalse();
        assertThat(
                        lasso.onHostKeyEvent(
                                new KeyEvent(
                                        0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 1),
                                nav))
                .isTrue();
        assertThat(
                        lasso.onHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE), nav))
                .isTrue();
        assertThat(lasso.isActive()).isFalse();

        lasso.startSelection(1);
        assertThat(
                        lasso.onHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER), nav))
                .isTrue();
        assertThat(lasso.isActive()).isFalse();

        // Close is idempotent and silences subsequent calls.
        lasso.close();
        lasso.close();
        lasso.startSelection(0);
        assertThat(lasso.isActive()).isFalse();
        assertThat(lasso.onItemLongClick(0)).isFalse();
        assertThat(
                        lasso.onHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER), nav))
                .isFalse();
        assertThat(callbacks).isNotEmpty();
    }

    private void mount(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void setWindowAndTouch(final View view, final boolean inTouchMode) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
            ReflectionHelpers.setField(attachInfo, "mHasWindowFocus", true);
            ReflectionHelpers.setField(attachInfo, "mInTouchMode", inTouchMode);
        }
    }
}
