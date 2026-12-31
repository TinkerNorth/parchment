// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.ParchmentViewTestFixtures.FixedRowsAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class GamepadBoundaryTest {
    private static final int CARD = 80;
    private static final int RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT;
    private static final long DOWN = 1000L;
    private ActivityController<Activity> mController;
    private ListView<FixedRowsAdapter> mShelf;

    @Before
    public void focusLastCard() {
        mController = Robolectric.buildActivity(Activity.class);
        final Activity activity = mController.setup().visible().windowFocusChanged(true).get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        mShelf = new ListView<>(activity, Orientation.horizontal, SnapPosition.start);
        final ShelfStateStore store = new ShelfStateStore();
        store.bind(4L, mShelf, new FixedRowsAdapter(3, CARD, CARD, true));
        ParchmentViewTestFixtures.mountAndLayout(root, mShelf, 3 * CARD, CARD);
        assertThat(mShelf.getChildAt(2).requestFocus()).isTrue();
    }

    @After
    public void close() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void anUnhandledDpadPressAndItsHatSampleBothReachTheParent() {
        assertThat(key(RIGHT, DOWN, 0)).isFalse();
        assertThat(sendAxis(MotionEvent.AXIS_HAT_X, DOWN + 10)).isFalse();
    }

    @Test
    public void anUnhandledHatAndItsDpadPressBothReachTheParent() {
        assertThat(sendAxis(MotionEvent.AXIS_HAT_X, DOWN)).isFalse();
        assertThat(key(RIGHT, DOWN + 10, 0)).isFalse();
    }

    @Test
    public void anUnconsumedHatCanNavigateAfterFocusReturnsWithoutANeutralSample() {
        verifyFreshSample(MotionEvent.AXIS_HAT_X);
    }

    @Test
    public void anUnconsumedStickCanNavigateAfterFocusReturnsWithoutANeutralSample() {
        verifyFreshSample(MotionEvent.AXIS_X);
    }

    @Test
    public void anUnconsumedTriggerCanPageAfterFocusReturnsWithoutANeutralSample() {
        verifyFreshSample(MotionEvent.AXIS_RTRIGGER);
    }

    @Test
    public void anUnconsumedLeftTriggerCanPageBackFromTheMiddle() {
        assertThat(mShelf.getChildAt(0).requestFocus()).isTrue();
        assertThat(sendAxis(MotionEvent.AXIS_LTRIGGER, DOWN)).isFalse();
        assertThat(mShelf.getChildAt(1).requestFocus()).isTrue();
        assertThat(sendAxis(MotionEvent.AXIS_LTRIGGER, DOWN + 50)).isTrue();
        assertThat(mShelf.getChildAt(0).isFocused()).isTrue();
    }

    @Test
    public void aShelfThatHandledTheInitialKeyKeepsItsRepeatDuringLayout() {
        assertThat(key(KeyEvent.KEYCODE_DPAD_LEFT, DOWN, 0)).isTrue();
        assertThat(mShelf.getChildAt(1).isFocused()).isTrue();
        mShelf.requestLayout();
        assertThat(key(KeyEvent.KEYCODE_DPAD_LEFT, DOWN + 120, 1)).isTrue();
        assertThat(mShelf.getChildAt(1).isFocused()).isTrue();
    }

    @Test
    public void pendingLayoutCannotTrapCrossAxisRepeats() {
        verifyUnclaimedRepeat(KeyEvent.KEYCODE_DPAD_DOWN);
    }

    @Test
    public void pendingLayoutCannotTrapRepeatsAtTheShelfEnd() {
        verifyUnclaimedRepeat(RIGHT);
    }

    private void verifyUnclaimedRepeat(final int direction) {
        assertThat(key(direction, DOWN, 0)).isFalse();
        mShelf.requestLayout();
        assertThat(mShelf.isLayoutRequested()).isTrue();
        assertThat(key(direction, DOWN + 120, 1)).isFalse();
        assertThat(mShelf.getChildAt(2).isFocused()).isTrue();
    }

    private void verifyFreshSample(final int axis) {
        assertThat(sendAxis(axis, DOWN)).isFalse();
        assertThat(mShelf.getChildAt(1).requestFocus()).isTrue();
        assertThat(sendAxis(axis, DOWN + 50)).isTrue();
        assertThat(mShelf.getChildAt(2).isFocused()).isTrue();
    }

    private boolean key(final int key, final long time, final int repeat) {
        return mShelf.dispatchKeyEvent(new KeyEvent(DOWN, time, KeyEvent.ACTION_DOWN, key, repeat));
    }

    private boolean sendAxis(final int axis, final long time) {
        return ParchmentViewTestFixtures.dispatchJoystickAxis(mShelf, axis, 1f, time);
    }
}
