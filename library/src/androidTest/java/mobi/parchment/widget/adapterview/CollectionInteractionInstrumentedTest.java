// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.*;

import android.content.Context;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class CollectionInteractionInstrumentedTest
        implements ActivityAction<HarnessActivity> {
    private static final int SIZE = 300;
    private static final int ITEM = 100;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;
    private NestedParent mParent;

    @Before
    public void attachParent() {
        mRule.getScenario().onActivity(this);
    }

    @Override
    public void perform(final HarnessActivity activity) {
        mActivity = activity;
        mParent = new NestedParent(activity);
        activity.content().addView(mParent, SIZE, SIZE);
    }

    @UiThreadTest
    @Test
    public void horizontalReadingDirectionMovesActualCardsAndKeepsRemoteFocusOnDirectionChange() {
        mParent.mAccepts = false;
        final mobi.parchment.widget.adapterview.listview.ListView<BaseAdapter> view =
                inflate(R.layout.instrumented_orientation_horizontal);
        view.setPadding(9, 0, 17, 0);
        view.setUseLogicalDirection(true);
        view.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bind(view, 24, true);
        final AbstractAdapterView<?, ?> host = view;
        final View first = host.sceneLayout().getViewForPosition(0);
        assertEquals(SIZE - 17, first.getRight());
        final long down = SystemClock.uptimeMillis();
        event(view, down, 0, MotionEvent.ACTION_DOWN, 85, false);
        event(view, down, 18, MotionEvent.ACTION_MOVE, 135, false);
        event(view, down, 30, MotionEvent.ACTION_MOVE, 155, false);
        final int forwardRight = first.getRight();
        assertTrue(forwardRight > SIZE - 17);
        event(view, down, 49, MotionEvent.ACTION_MOVE, 130, false);
        assertEquals(forwardRight - 25, first.getRight());
        event(view, down, 65, MotionEvent.ACTION_CANCEL, 130, false);
        focus(first);
        for (int position = 1; position <= 5; position++) {
            assertTrue(press(view, KeyEvent.KEYCODE_DPAD_LEFT));
            assertEquals(position, view.getPositionForView(view.findFocus()));
        }
        final int inset = SIZE - 17 - host.sceneLayout().getViewForPosition(5).getRight();
        view.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        measure();
        assertEquals(5, view.getPositionForView(view.findFocus()));
        assertEquals(inset, host.sceneLayout().getViewForPosition(5).getLeft() - 9);
        assertTrue(press(view, KeyEvent.KEYCODE_DPAD_LEFT));
        assertEquals(4, view.getPositionForView(view.findFocus()));
        assertTrue(press(view, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertEquals(5, view.getPositionForView(view.findFocus()));
    }

    @UiThreadTest
    @Test
    public void horizontalPatternReadsFromRightAndPreservesSparseCoordinatesAfterRtlChange() {
        mParent.mAccepts = false;
        final GridPatternGroupDefinition pair =
                new GridPatternGroupDefinition(
                        false,
                        Arrays.asList(
                                new GridPatternItemDefinition(0, 0, 1, 1),
                                new GridPatternItemDefinition(1, 1, 1, 1)));
        final PatternLayoutManager manager =
                new PatternLayoutManager(
                        RecyclerView.HORIZONTAL, 0, 1, java.util.Collections.singletonList(pair));
        manager.setUseLogicalDirection(true);
        final RecyclerView gallery = new RecyclerView(mActivity);
        gallery.setPadding(9, 0, 17, 0);
        gallery.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        gallery.setLayoutManager(manager);
        gallery.setAdapter(new TouchRows());
        mParent.addView(gallery, SIZE, SIZE);
        measure();
        final View first = manager.findViewByPosition(0);
        assertEquals(SIZE - 17, first.getRight());
        assertTrue(manager.findViewByPosition(1).getRight() <= first.getLeft());
        final long down = SystemClock.uptimeMillis();
        event(gallery, down, 0, MotionEvent.ACTION_DOWN, 70, false);
        event(gallery, down, 20, MotionEvent.ACTION_MOVE, 135, false);
        event(gallery, down, 35, MotionEvent.ACTION_MOVE, 150, false);
        final int lead = first.getRight();
        assertTrue(lead > SIZE - 17);
        event(gallery, down, 51, MotionEvent.ACTION_MOVE, 130, false);
        assertEquals(lead - 20, first.getRight());
        event(gallery, down, 63, MotionEvent.ACTION_CANCEL, 130, false);
        final int inset = SIZE - 17 - first.getRight();
        gallery.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        measure();
        assertEquals(inset, manager.findViewByPosition(0).getLeft() - 9);
        assertTrue(
                manager.findViewByPosition(0).getRight()
                        <= manager.findViewByPosition(1).getLeft());
    }

    @UiThreadTest
    @Test
    public void reversedRecyclerPatternFollowsDragAndFocusInBothDirections() {
        mParent.mAccepts = false;
        for (final boolean vertical : new boolean[] {true, false}) {
            mParent.removeAllViews();
            final GridPatternGroupDefinition band =
                    new GridPatternGroupDefinition(
                            vertical,
                            Arrays.asList(
                                    new GridPatternItemDefinition(0, 0, 1, 1),
                                    new GridPatternItemDefinition(
                                            vertical ? 0 : 1, vertical ? 1 : 0, 1, 1),
                                    new GridPatternItemDefinition(
                                            vertical ? 0 : 2, vertical ? 2 : 0, 1, 1)));
            final PatternLayoutManager manager =
                    new PatternLayoutManager(
                            vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                            0,
                            1,
                            java.util.Collections.singletonList(band));
            manager.setReverseLayout(true);
            final RecyclerView gallery = new RecyclerView(mActivity);
            gallery.setLayoutManager(manager);
            gallery.setAdapter(new TouchRows());
            gallery.setItemAnimator(null);
            mParent.addView(gallery, SIZE, SIZE);
            measure();
            final View first = manager.findViewByPosition(0);
            assertEquals(SIZE, vertical ? first.getBottom() : first.getRight());
            final int start = vertical ? first.getTop() : first.getLeft();
            final long down = SystemClock.uptimeMillis();
            event(gallery, down, 0, MotionEvent.ACTION_DOWN, 75, vertical);
            event(gallery, down, 24, MotionEvent.ACTION_MOVE, 145, vertical);
            event(gallery, down, 38, MotionEvent.ACTION_MOVE, 155, vertical);
            final int moved = vertical ? first.getTop() : first.getLeft();
            assertTrue("forward drag, vertical=" + vertical, moved > SIZE - ITEM);
            assertEquals(start - moved, manager.getViewportState().getScrollOffsetPixels());
            event(gallery, down, 55, MotionEvent.ACTION_MOVE, 120, vertical);
            assertEquals(moved - 35, vertical ? first.getTop() : first.getLeft());
            event(gallery, down, 65, MotionEvent.ACTION_CANCEL, 120, vertical);
            for (int i = 0; i < gallery.getChildCount(); i++)
                gallery.getChildAt(i).setFocusableInTouchMode(true);
            focus(first);
            final View next = first.focusSearch(vertical ? View.FOCUS_UP : View.FOCUS_LEFT);
            assertTrue("forward focus, vertical=" + vertical, next.requestFocus());
            assertEquals(3, gallery.getChildAdapterPosition(next));
            final View previous = next.focusSearch(vertical ? View.FOCUS_DOWN : View.FOCUS_RIGHT);
            assertTrue("backward focus, vertical=" + vertical, previous.requestFocus());
            assertEquals(0, gallery.getChildAdapterPosition(previous));
        }
    }

    @UiThreadTest
    @Test
    public void reversedRowsFollowBothPhysicalDragAndKeyboardDirectionsOnEachAxis() {
        mParent.mAccepts = false;
        for (final boolean vertical : new boolean[] {true, false}) {
            mParent.removeAllViews();
            final mobi.parchment.widget.adapterview.listview.ListView<BaseAdapter> view =
                    inflate(
                            vertical
                                    ? R.layout.instrumented_surface_list
                                    : R.layout.instrumented_orientation_horizontal);
            view.setPadding(7, 13, 19, 23);
            view.setReverseLayout(true);
            bind(view, 30, true);
            final View first = view.getChildAt(0);
            assertEquals(
                    vertical ? SIZE - 23 : SIZE - 19,
                    vertical ? first.getBottom() : first.getRight());
            final int start = vertical ? first.getTop() : first.getLeft();
            final int padding = vertical ? view.getPaddingTop() : view.getPaddingLeft();
            assertEquals(start - padding, view.getViewportState().getFirstVisibleEdgePixels());
            final long down = SystemClock.uptimeMillis();
            event(view, down, 0, MotionEvent.ACTION_DOWN, 75, vertical);
            event(view, down, 20, MotionEvent.ACTION_MOVE, 150, vertical);
            final int outward = vertical ? first.getTop() : first.getLeft();
            assertEquals(start - outward, view.getViewportState().getScrollOffsetPixels());
            event(view, down, 55, MotionEvent.ACTION_MOVE, 120, vertical);
            assertEquals(outward - 30, vertical ? first.getTop() : first.getLeft());
            event(view, down, 60, MotionEvent.ACTION_CANCEL, 120, vertical);
            final int forward = vertical ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_LEFT;
            final int back = vertical ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_RIGHT;
            focus(first);
            for (int position = 1; position <= 6; position++) {
                assertTrue(press(view, forward));
                assertEquals(position, view.getPositionForView(view.findFocus()));
            }
            for (int position = 5; position >= 0; position--) {
                assertTrue(press(view, back));
                assertEquals(position, view.getPositionForView(view.findFocus()));
            }
            assertTrue(
                    view.performAccessibilityAction(
                            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null));
            assertTrue(view.getFirstVisiblePosition() > 0);
            assertTrue(
                    view.performAccessibilityAction(
                            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null));
            assertEquals(0, view.getFirstVisiblePosition());
        }
    }

    @UiThreadTest
    @Test
    public void fractionalMovesMatchRecyclerViewAtEveryEventOnBothAxes() {
        mParent.mAccepts = false;
        for (final boolean vertical : new boolean[] {false, true}) {
            mParent.removeAllViews();
            final int fixture =
                    vertical
                            ? R.layout.instrumented_surface_list
                            : R.layout.instrumented_orientation_horizontal;
            final ViewGroup parchment = attach(fixture, 20, false);
            final RecyclerView stock = new RecyclerView(mActivity);
            stock.setLayoutManager(
                    new LinearLayoutManager(
                            mActivity,
                            vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                            false));
            stock.setAdapter(new TouchRows());
            mParent.addView(stock, SIZE, SIZE);
            measure();
            final float start = 150.25f;
            final float prime = start - ViewConfiguration.get(mActivity).getScaledTouchSlop() - 9;
            final long down = SystemClock.uptimeMillis();
            for (final ViewGroup view : new ViewGroup[] {stock, parchment}) {
                event(view, down, 0, MotionEvent.ACTION_DOWN, start, vertical);
                event(view, down, 4, MotionEvent.ACTION_MOVE, prime, vertical);
                assertEquals(9, touchOffset(view, vertical));
            }
            for (int i = 1; i <= 40; i++) {
                final int step = i <= 20 ? i : 40 - i;
                final float position = prime - step * .6f;
                final int elapsed = 4 * (i + 1);
                event(stock, down, elapsed, MotionEvent.ACTION_MOVE, position, vertical);
                event(parchment, down, elapsed, MotionEvent.ACTION_MOVE, position, vertical);
                final int reference = touchOffset(stock, vertical);
                if (i == 20) assertEquals(21, reference);
                assertEquals(
                        "vertical=" + vertical + " sample=" + i,
                        reference,
                        touchOffset(parchment, vertical));
            }
            event(stock, down, 170, MotionEvent.ACTION_CANCEL, prime, vertical);
            event(parchment, down, 170, MotionEvent.ACTION_CANCEL, prime, vertical);
        }
    }

    private static int touchOffset(final ViewGroup view, final boolean vertical) {
        final View first = view.getChildAt(0);
        return vertical ? -first.getTop() : -first.getLeft();
    }

    private static final class TouchHolder extends RecyclerView.ViewHolder {
        TouchHolder(final View view) {
            super(view);
        }
    }

    private static final class TouchRows extends RecyclerView.Adapter<TouchHolder> {
        @Override
        public TouchHolder onCreateViewHolder(final ViewGroup parent, final int type) {
            final View view = new View(parent.getContext());
            view.setLayoutParams(new RecyclerView.LayoutParams(ITEM, ITEM));
            return new TouchHolder(view);
        }

        @Override
        public void onBindViewHolder(final TouchHolder holder, final int position) {}

        @Override
        public int getItemCount() {
            return 20;
        }
    }

    @UiThreadTest
    @Test
    public void verticalDpadMovesFocusToAnUndrawnItemAndReleasesTheEnd() {
        assertListNavigation(R.layout.instrumented_surface_list, KeyEvent.KEYCODE_DPAD_DOWN);
    }

    @UiThreadTest
    @Test
    public void horizontalDpadMovesFocusToAnUndrawnItemAndReleasesTheEnd() {
        assertListNavigation(
                R.layout.instrumented_orientation_horizontal, KeyEvent.KEYCODE_DPAD_RIGHT);
    }

    private void assertListNavigation(final int resource, final int key) {
        final AbstractAdapterView<BaseAdapter, ?> view = attach(resource, 9, true);
        focus(view.getChildAt(0));
        for (int position = 1; position < 9; position++) {
            assertTrue("key to position " + position, press(view, key));
            final View focused = view.findFocus();
            assertNotNull(focused);
            assertEquals(position, view.getPositionForView(focused));
            assertEquals(position, view.getSelectedItemPosition());
            assertTrue(view.getLastVisiblePosition() >= position);
        }
        assertFalse(press(view, key));
    }

    @Test
    public void scrollingTheFocusedCardOffscreenKeepsFocusInTheListBesideTheRail() {
        verifyFocusAfterScroll(true);
    }

    @Test
    public void scrollingAnUnfocusedListLeavesFocusOnTheRail() {
        verifyFocusAfterScroll(false);
    }

    private void verifyFocusAfterScroll(final boolean focusList) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
        final RailScroll operation = new RailScroll(focusList);
        mRule.getScenario().onActivity(operation);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        mRule.getScenario().onActivity(operation);
    }

    private final class RailScroll implements ActivityAction<HarnessActivity> {
        private final boolean mFocusList;
        private AbstractAdapterView<BaseAdapter, ?> mList;
        private View mRail;

        RailScroll(final boolean focusList) {
            mFocusList = focusList;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            if (mList == null) {
                mList = attach(R.layout.instrumented_surface_list, 12, true);
                mRail = new View(activity);
                mRail.setFocusable(true);
                mParent.addView(mRail, 0, new FrameLayout.LayoutParams(ITEM, ITEM));
                measure();
                assertFalse(mList.isInTouchMode());
                focus(mRail);
                if (mFocusList) {
                    focus(mList.getChildAt(1));
                    assertEquals(1, mList.getPositionForView(mList.findFocus()));
                }
                final int distance = 2 * ITEM + ITEM / 2;
                assertEquals(distance, mList.scrollByPixels(distance));
                return;
            }
            assertEquals(2, mList.getFirstVisiblePosition());
            if (mFocusList) {
                final View focused = mList.findFocus();
                assertNotNull(focused);
                assertSame(focused, activity.getCurrentFocus());
                assertTrue(mList.getPositionForView(focused) >= 2);
                assertTrue(focused.getBottom() > 0 && focused.getTop() < SIZE);
            } else {
                assertSame(mRail, activity.getCurrentFocus());
            }
        }
    }

    @UiThreadTest
    @Test
    public void releasingConfirmAfterMovingDownCannotActivateEitherCard() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                attach(R.layout.instrumented_surface_list, 9, true);
        final ActivatedCards activated = new ActivatedCards();
        list.setOnItemClickListener(activated);
        final View first = list.getChildAt(0);
        focus(first);
        final long down = SystemClock.uptimeMillis();
        final int confirm = KeyEvent.KEYCODE_BUTTON_A;
        assertTrue(
                list.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, confirm, 0)));
        assertTrue(first.isPressed());
        assertTrue(press(list, KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(1, list.getPositionForView(list.findFocus()));
        final KeyEvent release =
                new KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, confirm, 0);
        assertTrue(list.dispatchKeyEvent(release));
        assertFalse(first.isPressed());
        assertEquals(0, activated.mCount);
        assertTrue(press(list, confirm));
        assertEquals(1, activated.mCount);
        assertSame(list.findFocus(), activated.mLast);
    }

    @UiThreadTest
    @Test
    public void pairedHatAndDpadExtendTheCheckedRangeOnceInEitherOrder() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                inflate(R.layout.instrumented_surface_list);
        list.setAdapter(new StableCards());
        measure();
        focus(list.getChildAt(0));
        try (DragRangeSelectController range = DragRangeSelectController.attach(list, null)) {
            range.startSelection(0);
            // Keep each pair 10 ms apart in event time regardless of how long dispatch takes.
            final long first = SystemClock.uptimeMillis() - 120;
            assertTrue(joystick(MotionEvent.ACTION_MOVE, MotionEvent.AXIS_HAT_Y, 1f, first));
            assertEquals(1, range.getCurrentPosition());
            pressDown(first + 10);
            assertEquals(1, list.getPositionForView(mActivity.getCurrentFocus()));
            assertArrayEquals(new long[] {41, 42}, list.getCheckedItemIds());

            joystick(MotionEvent.ACTION_MOVE, MotionEvent.AXIS_HAT_Y, 0f, first + 20);
            pressDown(first + 100);
            assertEquals(2, range.getCurrentPosition());
            assertTrue(joystick(MotionEvent.ACTION_MOVE, MotionEvent.AXIS_HAT_Y, 1f, first + 110));
            assertEquals(2, list.getPositionForView(mActivity.getCurrentFocus()));
            assertArrayEquals(new long[] {41, 42, 43}, list.getCheckedItemIds());
        }
    }

    private static final class StableCards extends Items {
        StableCards() {
            super(6, true);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            return 41L + position;
        }
    }

    private void pressDown(final long time) {
        final KeyEvent down =
                new KeyEvent(
                        time,
                        time,
                        KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_DPAD_DOWN,
                        0,
                        0,
                        17,
                        0,
                        0,
                        InputDevice.SOURCE_DPAD);
        assertTrue(mActivity.dispatchKeyEvent(down));
        assertTrue(mActivity.dispatchKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP)));
    }

    @Test
    public void cancellingTheStickStopsRepeatsUntilAFreshTilt() throws InterruptedException {
        final ActivityScenario<HarnessActivity> scenario = mRule.getScenario();
        final StickRepeat sequence = new StickRepeat();
        scenario.onActivity(sequence::tiltAndCancel);
        assertTrue(
                "Missing callback after cancellation",
                sequence.mAfterCancel.await(5, TimeUnit.SECONDS));
        scenario.onActivity(sequence::tiltAgain);
        assertTrue(
                "Missing callback after fresh tilt",
                sequence.mAfterRepeat.await(5, TimeUnit.SECONDS));
        scenario.onActivity(sequence::verifyRepeat);
    }

    private final class StickRepeat {
        private final CountDownLatch mAfterCancel = new CountDownLatch(1);
        private final CountDownLatch mAfterRepeat = new CountDownLatch(1);
        private AbstractAdapterView<BaseAdapter, ?> mList;

        void tiltAndCancel(final HarnessActivity activity) {
            // Bound the list so further repeats cannot overshoot the expected last card.
            mList = attach(R.layout.instrumented_surface_list, 4, true);
            focus(mList.getChildAt(0));
            tiltTo(1);
            joystick(MotionEvent.ACTION_CANCEL, MotionEvent.AXIS_Y, 1f, SystemClock.uptimeMillis());
            afterFirstRepeat(mAfterCancel);
        }

        void tiltAgain(final HarnessActivity activity) {
            assertPosition(1);
            tiltTo(2);
            afterFirstRepeat(mAfterRepeat);
        }

        void verifyRepeat(final HarnessActivity activity) {
            assertPosition(3);
            joystick(MotionEvent.ACTION_MOVE, MotionEvent.AXIS_Y, 0f, SystemClock.uptimeMillis());
        }

        private void tiltTo(final int position) {
            assertTrue(
                    joystick(
                            MotionEvent.ACTION_MOVE,
                            MotionEvent.AXIS_Y,
                            1f,
                            SystemClock.uptimeMillis()));
            assertPosition(position);
        }

        private void assertPosition(final int position) {
            assertEquals(position, mList.getPositionForView(mActivity.getCurrentFocus()));
            assertEquals(position, mList.getSelectedItemPosition());
        }

        private void afterFirstRepeat(final CountDownLatch latch) {
            final long delay =
                    InputModalityArbiter.STICK_REPEAT_INITIAL_MS
                            + InputModalityArbiter.STICK_REPEAT_STEADY_MS;
            assertTrue(mList.postDelayed(latch::countDown, delay));
        }
    }

    private boolean joystick(final int action, final int axis, final float value, final long time) {
        final MotionEvent.PointerProperties pointer = new MotionEvent.PointerProperties();
        pointer.id = 0;
        final MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
        coords.setAxisValue(axis, value);
        final MotionEvent motion =
                MotionEvent.obtain(
                        time,
                        time,
                        action,
                        1,
                        new MotionEvent.PointerProperties[] {pointer},
                        new MotionEvent.PointerCoords[] {coords},
                        0,
                        0,
                        1f,
                        1f,
                        17,
                        0,
                        InputDevice.SOURCE_JOYSTICK,
                        0);
        try {
            return mActivity.dispatchGenericMotionEvent(motion);
        } finally {
            motion.recycle();
        }
    }

    @Test
    public void onlyTheControllerThatPressedTheCurrentCardCanReleaseIt()
            throws InterruptedException {
        final ControllerPress sequence = new ControllerPress();
        final ActivityScenario<HarnessActivity> scenario = mRule.getScenario();
        scenario.onActivity(sequence::dispatch);
        final boolean complete = sequence.mFeedback.await(5, TimeUnit.SECONDS);
        assertTrue("Missing click feedback callback", complete);
        scenario.onActivity(sequence::verifyReleased);
    }

    private final class ControllerPress {
        private final CountDownLatch mFeedback = new CountDownLatch(1);
        private final ActivatedCards mActivated = new ActivatedCards();
        private View mSecond;

        void dispatch(final HarnessActivity activity) {
            final AbstractAdapterView<BaseAdapter, ?> list =
                    attach(R.layout.instrumented_surface_list, 9, true);
            list.setOnItemClickListener(mActivated);
            final View first = list.getChildAt(0);
            mSecond = list.getChildAt(1);
            focus(first);
            final KeyEvent firstPress = gamepadConfirm(17);
            final boolean firstHandled = activity.dispatchKeyEvent(firstPress);
            assertTrue(firstHandled);
            assertTrue(first.isPressed());
            focus(mSecond);
            final KeyEvent secondPress = gamepadConfirm(29);
            final boolean secondHandled = activity.dispatchKeyEvent(secondPress);
            assertTrue(secondHandled);
            assertTrue(mSecond.isPressed());
            final KeyEvent firstUp = KeyEvent.changeAction(firstPress, KeyEvent.ACTION_UP);
            final boolean firstReleased = activity.dispatchKeyEvent(firstUp);
            assertTrue(firstReleased);
            assertEquals(0, mActivated.mCount);
            assertTrue(mSecond.isPressed());
            final KeyEvent secondUp = KeyEvent.changeAction(secondPress, KeyEvent.ACTION_UP);
            final boolean secondReleased = activity.dispatchKeyEvent(secondUp);
            assertTrue(secondReleased);
            assertEquals(1, mActivated.mCount);
            assertSame(mSecond, mActivated.mLast);
            // A successful click schedules a fresh press for the platform feedback interval.
            assertTrue(mSecond.isPressed());
            final int duration = ViewConfiguration.getPressedStateDuration();
            final boolean posted = list.postDelayed(mFeedback::countDown, duration);
            assertTrue(posted);
        }

        void verifyReleased(final HarnessActivity activity) {
            assertTrue(mSecond.isAttachedToWindow());
            assertFalse(mSecond.isPressed());
            assertEquals(1, mActivated.mCount);
        }
    }

    private static KeyEvent gamepadConfirm(final int device) {
        final long now = SystemClock.uptimeMillis();
        return new KeyEvent(
                now,
                now,
                KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_BUTTON_A,
                0,
                0,
                device,
                0,
                0,
                InputDevice.SOURCE_GAMEPAD);
    }

    @UiThreadTest
    @Test
    public void hidingTheParentEndsKeyboardReorderBeforeTheNextMove() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                attach(R.layout.instrumented_surface_list, 9, true);
        final RecordedMoves moves = new RecordedMoves();
        list.setOnItemGestureListener(moves);
        final View first = list.getChildAt(0);
        focus(first);
        final KeyEvent press = gamepadConfirm(17);
        assertTrue(mActivity.dispatchKeyEvent(press));
        final KeyEvent hold =
                KeyEvent.changeTimeRepeat(
                        press, SystemClock.uptimeMillis(), 1, KeyEvent.FLAG_LONG_PRESS);
        assertTrue(mActivity.dispatchKeyEvent(hold));
        assertTrue(first.getTranslationZ() > 0f);
        assertTrue(mActivity.dispatchKeyEvent(KeyEvent.changeAction(press, KeyEvent.ACTION_UP)));
        mParent.setVisibility(View.INVISIBLE);
        mParent.setVisibility(View.VISIBLE);
        focus(first);
        assertEquals(0f, first.getTranslationZ(), 0f);
        assertTrue(press(list, KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(0, moves.mCount);
        assertEquals(1, list.getPositionForView(list.findFocus()));
    }

    private static final class RecordedMoves implements OnItemGestureListener {
        private int mCount;

        @Override
        public boolean canDrag(final int position) {
            return true;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            mCount++;
            return false;
        }

        @Override
        public boolean canSwipe(final int position, final int direction) {
            return false;
        }

        @Override
        public boolean onSwipe(final int position, final int direction) {
            return false;
        }
    }

    private static final class ActivatedCards implements AdapterView.OnItemClickListener {
        private int mCount;
        private View mLast;

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mCount++;
            mLast = view;
        }
    }

    @UiThreadTest
    @Test
    public void circularKeysWrapAtBothEnds() {
        final AbstractAdapterView<BaseAdapter, ?> view =
                attach(R.layout.instrumented_surface_circular, 9, true);
        focus(view.getChildAt(0));
        assertTrue(press(view, KeyEvent.KEYCODE_DPAD_UP));
        assertEquals(8, view.getPositionForView(view.findFocus()));
        assertTrue(press(view, KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(0, view.getPositionForView(view.findFocus()));
    }

    @UiThreadTest
    @Test
    public void regularGridKeepsTheColumnAndSkipsDisabledItems() {
        final AbstractAdapterView<BaseAdapter, ?> view =
                attach(R.layout.instrumented_surface_grid, 14, true);
        ((Items) view.getAdapter()).mDisabled = 4;
        focus(view.getChildAt(1));
        assertTrue(press(view, KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(3, view.getPositionForView(view.findFocus()));
        assertTrue(press(view, KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(6, view.getPositionForView(view.findFocus()));
        assertFalse(press(view, KeyEvent.KEYCODE_DPAD_LEFT));
    }

    @UiThreadTest
    @Test
    public void aCollectionOfTextItemsCanTakeKeyboardFocusAndSelect() {
        final AbstractAdapterView<BaseAdapter, ?> view =
                attach(R.layout.instrumented_surface_list, 8, false);
        assertTrue(view.isFocusable());
        focus(view);
        assertTrue(press(view, KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(0, view.getSelectedItemPosition());
        assertTrue(press(view, KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(1, view.getSelectedItemPosition());
        assertFalse(press(view, KeyEvent.KEYCODE_DPAD_RIGHT));
    }

    @UiThreadTest
    @Test
    public void patternedKeysFollowPhysicalNeighborsAndCrossGroups() {
        final GridPatternView<BaseAdapter> view = pattern();
        focus(view.getChildAt(1));
        assertTrue(press(view, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertEquals(2, view.getPositionForView(view.findFocus()));
        assertTrue(press(view, KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(0, view.getPositionForView(view.findFocus()));
        assertTrue(press(view, KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(3, view.getPositionForView(view.findFocus()));
    }

    @UiThreadTest
    @Test
    public void patternedNodesDescribeGlobalRowsColumnsAndSpansAcrossDifferentGroups() {
        final GridPatternView<BaseAdapter> view = pattern();
        final AccessibilityNodeInfo collection = view.createAccessibilityNodeInfo();
        assertNotNull(collection.getCollectionInfo());
        assertEquals(8, collection.getCollectionInfo().getRowCount());
        assertEquals(3, collection.getCollectionInfo().getColumnCount());
        assertItem(view.getChildAt(0), 1, 0, 1, 3);
        assertItem(view.getChildAt(2), 0, 1, 1, 2);
        focus(view.getChildAt(0));
        assertTrue(press(view, KeyEvent.KEYCODE_DPAD_DOWN));
        assertItem(view.findFocus(), 2, 0, 1, 1);
    }

    @UiThreadTest
    @Test
    public void gridNodesDescribeThePartialFinalRowAndSelectedItem() {
        final AbstractAdapterView<BaseAdapter, ?> view =
                attach(R.layout.instrumented_surface_grid, 8, true);
        final AccessibilityNodeInfo collection = view.createAccessibilityNodeInfo();
        assertNotNull(collection.getCollectionInfo());
        assertEquals(3, collection.getCollectionInfo().getRowCount());
        assertEquals(3, collection.getCollectionInfo().getColumnCount());
        view.setSelection(7);
        assertItem(view.getChildAt(7), 2, 1, 1, 1);
        assertTrue(
                view.getChildAt(7)
                        .createAccessibilityNodeInfo()
                        .getCollectionItemInfo()
                        .isSelected());
    }

    @UiThreadTest
    @Test
    public void horizontalNodesPageToTheEndAndRemoveUnavailableActions() {
        final AbstractAdapterView<BaseAdapter, ?> view =
                attach(R.layout.instrumented_orientation_horizontal, 5, false);
        assertItem(view.getChildAt(2), 0, 2, 1, 1);
        final AccessibilityNodeInfo before = view.createAccessibilityNodeInfo();
        assertTrue(before.getActionList().contains(AccessibilityAction.ACTION_SCROLL_FORWARD));
        assertFalse(before.getActionList().contains(AccessibilityAction.ACTION_SCROLL_BACKWARD));
        assertTrue(
                view.performAccessibilityAction(
                        AccessibilityAction.ACTION_SCROLL_FORWARD.getId(), null));
        assertEquals(4, view.getLastVisiblePosition());
        assertFalse(
                view.performAccessibilityAction(
                        AccessibilityAction.ACTION_SCROLL_FORWARD.getId(), null));
        assertTrue(
                view.performAccessibilityAction(
                        AccessibilityAction.ACTION_SCROLL_BACKWARD.getId(), null));
        assertEquals(0, view.getFirstVisiblePosition());
    }

    @UiThreadTest
    @Test
    public void emptyAndShortCollectionsExposeNoScrollActions() {
        final AbstractAdapterView<BaseAdapter, ?> view =
                attach(R.layout.instrumented_surface_list, 1, false);
        assertFalse(view.createAccessibilityNodeInfo().isScrollable());
        assertFalse(
                view.performAccessibilityAction(
                        AccessibilityAction.ACTION_SCROLL_FORWARD.getId(), null));
        view.setAdapter(null);
        measure();
        final AccessibilityNodeInfo node = view.createAccessibilityNodeInfo();
        assertNotNull(node.getCollectionInfo());
        assertEquals(0, node.getCollectionInfo().getRowCount());
        assertFalse(node.isScrollable());
    }

    @UiThreadTest
    @Test
    public void verticalNestedDragsAccountForEveryPixelIncludingTheTrailingEdge() {
        assertNestedDrag(R.layout.instrumented_surface_list, true);
    }

    @UiThreadTest
    @Test
    public void horizontalNestedDragsAccountForEveryPixelIncludingTheTrailingEdge() {
        assertNestedDrag(R.layout.instrumented_orientation_horizontal, false);
    }

    private void assertNestedDrag(final int layout, final boolean vertical) {
        final AbstractAdapterView<BaseAdapter, ?> view = attach(layout, 5, false);
        mParent.mVertical = vertical;
        mParent.mPreLimit = 20;
        final long down = SystemClock.uptimeMillis();
        event(view, down, 0, MotionEvent.ACTION_DOWN, 250, vertical);
        event(view, down, 150, MotionEvent.ACTION_MOVE, 150, vertical);
        event(view, down, 300, MotionEvent.ACTION_MOVE, 10, vertical);
        event(view, down, 450, MotionEvent.ACTION_MOVE, -90, vertical);
        event(view, down, 650, MotionEvent.ACTION_UP, -90, vertical);
        assertEquals(
                vertical ? View.SCROLL_AXIS_VERTICAL : View.SCROLL_AXIS_HORIZONTAL, mParent.mAxes);
        assertEquals(60, mParent.mPre);
        assertEquals(200, mParent.mConsumed);
        assertEquals(80, mParent.mRemainder);
        assertEquals(1, mParent.mStops);
        assertFalse(view.hasNestedScrollingParent());
    }

    @UiThreadTest
    @Test
    public void parentCanConsumeTheWholeDragAndFlingBeforeTheChildMoves() {
        final AbstractAdapterView<BaseAdapter, ?> view =
                attach(R.layout.instrumented_surface_list, 20, false);
        mParent.mPreLimit = Integer.MAX_VALUE;
        mParent.mInterceptFling = true;
        final long down = SystemClock.uptimeMillis();
        event(view, down, 0, MotionEvent.ACTION_DOWN, 250, true);
        event(view, down, 10, MotionEvent.ACTION_MOVE, 150, true);
        event(view, down, 20, MotionEvent.ACTION_MOVE, 50, true);
        event(view, down, 30, MotionEvent.ACTION_UP, 0, true);
        assertEquals(200, mParent.mPre);
        assertEquals(0, mParent.mConsumed);
        assertTrue(mParent.mFlingVelocity > 0);
        assertFalse(mParent.mFlingOffered);
        assertEquals(0, view.getFirstVisiblePosition());
    }

    @UiThreadTest
    @Test
    public void anEdgeFlingIsOfferedUnconsumedAndCancelEndsTheNextGesture() {
        final AbstractAdapterView<BaseAdapter, ?> view =
                attach(R.layout.instrumented_surface_list, 20, false);
        final long down = SystemClock.uptimeMillis();
        event(view, down, 0, MotionEvent.ACTION_DOWN, 50, true);
        event(view, down, 10, MotionEvent.ACTION_MOVE, 150, true);
        event(view, down, 20, MotionEvent.ACTION_UP, 250, true);
        assertTrue(mParent.mFlingVelocity < 0);
        assertTrue(mParent.mFlingOffered);
        assertFalse(mParent.mChildTookFling);
        event(view, down + 100, 0, MotionEvent.ACTION_DOWN, 250, true);
        event(view, down + 100, 30, MotionEvent.ACTION_CANCEL, 250, true);
        assertEquals(2, mParent.mStops);
    }

    @UiThreadTest
    @Test
    public void customItemDelegatesKeepTheirActionsAndReceiveCollectionCoordinates() {
        final AbstractAdapterView<BaseAdapter, ?> view =
                inflate(R.layout.instrumented_surface_list);
        final Items items = new Items(6, false);
        items.mCustomAccessibility = true;
        view.setAdapter(items);
        measure();
        for (int page = 0; page < 2; page++) {
            final View child = view.getChildAt(1);
            final AccessibilityNodeInfo node = child.createAccessibilityNodeInfo();
            assertEquals("custom", node.getContentDescription());
            assertItem(child, view.getPositionForView(child), 0, 1, 1);
            assertTrue(child.performAccessibilityAction(99, null));
            view.performAccessibilityAction(
                    AccessibilityAction.ACTION_SCROLL_FORWARD.getId(), null);
        }
    }

    @UiThreadTest
    @Test
    public void arrowMovesBetweenControlsInOneAdapterItemBeforeLeavingTheCollection() {
        final AbstractAdapterView<BaseAdapter, ?> view =
                inflate(R.layout.instrumented_surface_list);
        final Items items = new Items(6, true);
        items.mHasControls = true;
        view.setAdapter(items);
        measure();
        final ViewGroup row = (ViewGroup) view.getChildAt(0);
        focus(row.getChildAt(0));
        assertTrue(press(view, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertSame(row.getChildAt(1), view.findFocus());
        assertEquals(0, view.getPositionForView(view.findFocus()));
    }

    @UiThreadTest
    @Test
    public void crossAxisGestureKeepsItsDirectionAndNeverOffersAScrollAxisFling() {
        final AbstractAdapterView<BaseAdapter, ?> view =
                attach(R.layout.instrumented_surface_list, 20, false);
        final long down = SystemClock.uptimeMillis();
        pointer(view, down, 0, MotionEvent.ACTION_DOWN, 270, 250);
        pointer(view, down, 10, MotionEvent.ACTION_MOVE, 70, 200);
        pointer(view, down, 20, MotionEvent.ACTION_MOVE, 50, 40);
        pointer(view, down, 30, MotionEvent.ACTION_UP, 40, 0);
        assertEquals(0, mParent.mConsumed);
        assertFalse(mParent.mFlingOffered);
        assertEquals(0, view.getFirstVisiblePosition());
    }

    @UiThreadTest
    @Test
    public void nestedParentMovingTheChildDoesNotCreateExtraDragDistance() {
        final AbstractAdapterView<BaseAdapter, ?> view =
                attach(R.layout.instrumented_surface_list, 20, false);
        mParent.mShift = 30;
        final long down = SystemClock.uptimeMillis();
        event(view, down, 0, MotionEvent.ACTION_DOWN, 280, true);
        event(view, down, 100, MotionEvent.ACTION_MOVE, 180, true);
        event(view, down, 200, MotionEvent.ACTION_MOVE, 50, true);
        event(view, down, 300, MotionEvent.ACTION_CANCEL, 50, true);
        assertEquals(200, mParent.mConsumed);
        assertEquals(1, mParent.mStops);
    }

    @UiThreadTest
    @Test
    public void aRejectedNestedParentLeavesOrdinaryTouchesAndClicksWorking() {
        final AbstractAdapterView<BaseAdapter, ?> view =
                attach(R.layout.instrumented_surface_list, 8, false);
        mParent.mAccepts = false;
        final long down = SystemClock.uptimeMillis();
        pointer(view, down, 0, MotionEvent.ACTION_DOWN, 150, 150);
        pointer(view, down, 30, MotionEvent.ACTION_UP, 150, 150);
        assertEquals(1, view.getSelectedItemPosition());
        assertEquals(0, mParent.mStops);
        assertFalse(view.hasNestedScrollingParent());
    }

    private static final class ItemDelegate extends View.AccessibilityDelegate {
        @Override
        public boolean performAccessibilityAction(
                final View host, final int action, final android.os.Bundle args) {
            return action == 99 || super.performAccessibilityAction(host, action, args);
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(
                final View host, final AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            info.setContentDescription("custom");
        }
    }

    private GridPatternView<BaseAdapter> pattern() {
        final GridPatternView<BaseAdapter> view = inflate(R.layout.instrumented_surface_pattern);
        view.add(
                Arrays.asList(
                        new GridPatternItemDefinition(1, 0, 1, 3),
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(0, 1, 1, 2)));
        view.add(Arrays.asList(new GridPatternItemDefinition(0, 0, 1, 1)));
        bind(view, 9, true);
        return view;
    }

    private static void focus(final View view) {
        view.setFocusableInTouchMode(true);
        assertTrue(view.requestFocus());
    }

    private static boolean press(final View view, final int key) {
        final boolean consumed = view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
        return consumed;
    }

    private static void assertItem(
            final View view, final int row, final int column, final int rows, final int columns) {
        final CollectionItemInfo item = view.createAccessibilityNodeInfo().getCollectionItemInfo();
        assertNotNull(item);
        assertEquals(row, item.getRowIndex());
        assertEquals(column, item.getColumnIndex());
        assertEquals(rows, item.getRowSpan());
        assertEquals(columns, item.getColumnSpan());
    }

    private AbstractAdapterView<BaseAdapter, ?> attach(
            final int layout, final int count, final boolean focusable) {
        final AbstractAdapterView<BaseAdapter, ?> view = inflate(layout);
        bind(view, count, focusable);
        return view;
    }

    private <T extends AbstractAdapterView<BaseAdapter, ?>> T inflate(final int layout) {
        final View root = mActivity.getLayoutInflater().inflate(layout, mParent, false);
        mParent.addView(root, SIZE, SIZE);
        return root.findViewById(R.id.parchment_view);
    }

    private void bind(
            final AbstractAdapterView<BaseAdapter, ?> view,
            final int count,
            final boolean focusable) {
        view.setAdapter(new Items(count, focusable));
        measure();
    }

    private void measure() {
        final int spec = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        mParent.measure(spec, spec);
        mParent.layout(0, 0, SIZE, SIZE);
    }

    private static void event(
            final View view,
            final long down,
            final int elapsed,
            final int action,
            final float position,
            final boolean vertical) {
        pointer(view, down, elapsed, action, vertical ? 50 : position, vertical ? position : 50);
    }

    private static void pointer(
            final View view,
            final long down,
            final int elapsed,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(down, down + elapsed, action, x, y, 0);
        try {
            view.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static class Items extends BaseAdapter {
        private final int mCount;
        private final boolean mFocusable;
        private int mDisabled = -1;
        private boolean mCustomAccessibility;
        private boolean mHasControls;

        Items(final int count, final boolean focusable) {
            mCount = count;
            mFocusable = focusable;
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
        public boolean isEnabled(final int position) {
            return position != mDisabled;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            if (mHasControls) {
                if (convert != null) return convert;
                final LinearLayout row = new LinearLayout(parent.getContext());
                row.setLayoutParams(new ViewGroup.LayoutParams(2 * ITEM, ITEM));
                for (int index = 0; index < 2; index++) {
                    final TextView control = new TextView(parent.getContext());
                    control.setFocusableInTouchMode(true);
                    row.addView(control, ITEM, ITEM);
                }
                return row;
            }
            final TextView view =
                    convert == null ? new TextView(parent.getContext()) : (TextView) convert;
            if (mCustomAccessibility) view.setAccessibilityDelegate(new ItemDelegate());
            view.setText(String.valueOf(position));
            view.setFocusable(mFocusable);
            view.setFocusableInTouchMode(mFocusable);
            view.setLayoutParams(new ViewGroup.LayoutParams(ITEM, ITEM));
            return view;
        }
    }

    private static final class NestedParent extends FrameLayout {
        boolean mVertical = true;
        boolean mAccepts = true;
        int mShift;
        int mAxes, mPreLimit, mPre, mConsumed, mRemainder, mStops;
        boolean mInterceptFling, mFlingOffered, mChildTookFling;
        float mFlingVelocity;

        NestedParent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(final View child, final View target, final int axes) {
            mAxes = axes;
            return mAccepts;
        }

        @Override
        public void onNestedPreScroll(
                final View target, final int dx, final int dy, final int[] consumed) {
            assertEquals(0, mVertical ? dx : dy);
            final int distance = mVertical ? dy : dx;
            final int amount = Integer.signum(distance) * Math.min(Math.abs(distance), mPreLimit);
            consumed[mVertical ? 1 : 0] = amount;
            mPre += amount;
            target.offsetTopAndBottom(mShift);
        }

        @Override
        public void onNestedScroll(
                final View target,
                final int dx,
                final int dy,
                final int remainingX,
                final int remainingY) {
            mConsumed += mVertical ? dy : dx;
            mRemainder += mVertical ? remainingY : remainingX;
        }

        @Override
        public boolean onNestedPreFling(final View target, final float vx, final float vy) {
            mFlingVelocity = mVertical ? vy : vx;
            return mInterceptFling;
        }

        @Override
        public boolean onNestedFling(
                final View target, final float vx, final float vy, final boolean consumed) {
            mFlingOffered = true;
            mChildTookFling = consumed;
            return true;
        }

        @Override
        public void onStopNestedScroll(final View child) {
            mStops++;
            super.onStopNestedScroll(child);
        }
    }
}
