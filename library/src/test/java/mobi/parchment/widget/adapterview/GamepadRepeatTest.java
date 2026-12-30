// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.time.Duration;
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
public final class GamepadRepeatTest {
    private static final int SIZE = 240;
    private static final int ROW = 60;
    private static final Duration PAST_FIRST_REPEAT = Duration.ofMillis(400);

    private ActivityController<Activity> mController;
    private AbstractAdapterView<FixedRowsAdapter, View> mList;
    private View mRail;

    @Before
    public void mount() {
        mController = Robolectric.buildActivity(Activity.class);
        final Activity activity = mController.setup().visible().windowFocusChanged(true).get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        mList = new ListView<>(activity, Orientation.vertical, SnapPosition.start);
        mList.setAdapter(new FixedRowsAdapter(20, SIZE, ROW, true));
        ParchmentViewTestFixtures.mountAndLayout(root, mList, SIZE, SIZE);
        mRail = new View(activity);
        mRail.setFocusableInTouchMode(true);
        root.addView(mRail, 0, new FrameLayout.LayoutParams(ROW, ROW));
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mList.getChildAt(0).requestFocus()).isTrue();
        tiltDownTo(1);
    }

    @After
    public void close() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void hidingTheHostCancelsTheTiltEvenIfShownBeforeTheFirstRepeat() {
        mList.setVisibility(View.INVISIBLE);
        mList.setVisibility(View.VISIBLE);
        verifyFreshTilt();
    }

    @Test
    public void aHiddenWindowDoesNotAdvanceTheSelection() {
        mList.dispatchWindowVisibilityChanged(View.GONE);
        shadowOf(Looper.getMainLooper()).idleFor(PAST_FIRST_REPEAT);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(1);
        mList.dispatchWindowVisibilityChanged(View.VISIBLE);
        verifyFreshTilt();
    }

    @Test
    public void disablingAndEnablingTheHostDoesNotResumeTheOldTilt() {
        mList.setEnabled(false);
        mList.setEnabled(true);
        verifyFreshTilt();
    }

    @Test
    public void replacingTheActiveSceneCancelsTheTilt() {
        mList.setSceneHost(null, true);
        mList.setSceneHost(null, false);
        mList.forceLayout();
        ParchmentViewTestFixtures.layoutExactly(mList, SIZE, SIZE);
        verifyFreshTilt();
    }

    @Test
    public void aRepeatCannotReclaimFocusFromAnOutsideRail() {
        assertThat(mRail.requestFocus()).isTrue();
        shadowOf(Looper.getMainLooper()).idleFor(PAST_FIRST_REPEAT);
        assertThat(mRail.isFocused()).isTrue();
        verifyFreshTilt();
    }

    private void verifyFreshTilt() {
        assertThat(mList.getChildAt(1).requestFocus()).isTrue();
        shadowOf(Looper.getMainLooper()).idleFor(PAST_FIRST_REPEAT);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(1);
        assertThat(mList.findFocus()).isSameAs(mList.getChildAt(1));
        tiltDownTo(2);
        shadowOf(Looper.getMainLooper()).idleFor(PAST_FIRST_REPEAT);
        assertThat(mList.getPositionForView(mList.findFocus())).isEqualTo(3);
    }

    private void tiltDownTo(final int position) {
        final long now = SystemClock.uptimeMillis();
        final MotionEvent event =
                MotionEvent.obtain(now, now, MotionEvent.ACTION_MOVE, 0.1f, 0.85f, 0);
        event.setSource(InputDevice.SOURCE_JOYSTICK);
        try {
            assertThat(mList.dispatchGenericMotionEvent(event)).isTrue();
            assertThat(mList.getPositionForView(mList.findFocus())).isEqualTo(position);
            assertThat(mList.getSelectedItemPosition()).isEqualTo(position);
        } finally {
            event.recycle();
        }
    }

    @Test
    public void loseAndRegainFocusBeforeFirstRepeat() {
        assertThat(mRail.requestFocus()).isTrue();
        verifyFreshTilt();
    }

    @Test
    public void cancelQueuedInput() {
        mList.cancelPendingInputEvents();
        verifyFreshTilt();
    }

    @Test
    public void cancelByJoystickCancel() {
        final long now = SystemClock.uptimeMillis();
        final MotionEvent event =
                MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
        event.setSource(InputDevice.SOURCE_JOYSTICK);
        mList.dispatchGenericMotionEvent(event);
        event.recycle();
        verifyFreshTilt();
    }
}
