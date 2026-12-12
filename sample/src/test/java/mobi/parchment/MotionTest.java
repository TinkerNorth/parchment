// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w360dp-h720dp-mdpi")
public final class MotionTest {
    // Robolectric 4.18.1 can retain coordinates across tests in its pooled velocity tracker.
    // Fill its entire 20-sample history before releasing the finger.
    private static final int MOVES = 24;
    private static final int PIXELS_PER_MOVE = 4;
    private static final long MILLIS_PER_MOVE = 4L;

    private final ActivityController<MotionActivity> mScreen =
            Robolectric.buildActivity(MotionActivity.class).setup();

    @After
    public void closeScreen() {
        mScreen.pause().stop().destroy();
    }

    @Test
    public void effectAndStopKeepTheGestureInTheGridAndSwitchAndroidFeedback() {
        final GridView<?> prints = grid();
        assertThat(prints.getHeight()).isEqualTo(page().getHeight());
        assertThat(prints.isNestedScrollingEnabled()).isFalse();
        assertThat(prints.getOverScrollMode()).isEqualTo(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        assertThat(hint()).contains("wheel", "rotary");
        click(R.id.motion_stop);
        assertThat(prints.getOverScrollMode()).isEqualTo(View.OVER_SCROLL_NEVER);
        assertThat(hint()).contains("without");
        swipe(false);
        assertThat(prints.getChildAt(0).getTop()).isNegative();
        assertThat(page().getScrollY()).isZero();
        click(R.id.motion_effect);
        assertThat(prints.getOverScrollMode()).isEqualTo(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
    }

    @Test
    public void theSameGestureTravelsLessWithHigherFriction() {
        final int normal = flingDistance();
        click(R.id.motion_short);
        final int shortFling = flingDistance();
        assertThat(shortFling).isGreaterThan(MOVES * PIXELS_PER_MOVE).isLessThan(normal);
        click(R.id.motion_short);
        assertThat(flingDistance()).isEqualTo(normal);
    }

    @Test
    public void aDragAtTheLastPrintRevealsTheOuterPageAndTheButtonReturnsBothToTheStart() {
        click(R.id.motion_handoff);
        assertThat(grid().isNestedScrollingEnabled()).isTrue();
        assertThat(hint()).contains("outer page");
        click(R.id.motion_end);
        assertThat(grid().getLastVisiblePosition()).isEqualTo(grid().getCount() - 1);
        swipe(false);
        assertThat(page().getScrollY()).isPositive();
        click(R.id.motion_top);
        assertThat(page().getScrollY()).isZero();
        assertThat(grid().getFirstVisiblePosition()).isZero();
    }

    @Test
    public void afterFingerUpTheFlingPassesItsRemainingDistanceToTheParent() {
        click(R.id.motion_handoff);
        click(R.id.motion_end);
        assertThat(grid().scrollByPixels(-180)).isEqualTo(-180);
        swipe(true);
        assertThat(page().getScrollY()).isZero();
        settle();
        assertThat(page().getScrollY()).isPositive();
        click(R.id.motion_stop);
        assertThat(page().getScrollY()).isZero();
        assertThat(grid().isNestedScrollingEnabled()).isFalse();
        assertThat(mScreen.get().findViewById(R.id.motion_note).getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    public void reversingTheDragHidesTheFooterBeforeThePrintsStartMoving() {
        click(R.id.motion_handoff);
        click(R.id.motion_end);
        swipe(false);
        final int before = page().getScrollY();
        assertThat(before).isPositive();
        swipe(false, -2);
        assertThat(page().getScrollY()).isLessThan(before);
        assertThat(grid().canScrollVertically(1)).isFalse();
    }

    @Test
    @Config(qualifiers = "w320dp-h540dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theChoicesLeaveRoomToSwipeAtTwiceNormalTextSize() {
        RuntimeEnvironment.setFontScale(2f);
        mScreen.recreate();
        assertThat(grid().getHeight()).isGreaterThan(100);
        click(R.id.motion_handoff);
        assertThat(grid().getHeight()).isEqualTo(page().getHeight());
        assertThat(grid().getHeight()).isGreaterThan(100);
    }

    @Test
    public void aWheelOverTheGridAndRotaryInputOnTheFocusedGridMoveThePrints() {
        final GridView<?> prints = grid();
        scroll(InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_VSCROLL);
        final int first = prints.getChildAt(0).getTop();
        assertThat(first).isNegative();
        assertThat(prints.requestFocus()).isTrue();
        scroll(InputDevice.SOURCE_ROTARY_ENCODER, MotionEvent.AXIS_SCROLL);
        assertThat(prints.getChildAt(0).getTop()).isLessThan(first);
    }

    private void scroll(final int source, final int axis) {
        final MotionEvent.PointerProperties pointer = new MotionEvent.PointerProperties();
        pointer.id = 0;
        final MotionEvent.PointerCoords point = new MotionEvent.PointerCoords();
        point.x = 48;
        point.y = 48;
        point.setAxisValue(axis, -1f);
        final long now = SystemClock.uptimeMillis();
        final MotionEvent event =
                MotionEvent.obtain(
                        now,
                        now,
                        MotionEvent.ACTION_SCROLL,
                        1,
                        new MotionEvent.PointerProperties[] {pointer},
                        new MotionEvent.PointerCoords[] {point},
                        0,
                        0,
                        1,
                        1,
                        0,
                        0,
                        source,
                        0);
        try {
            assertThat(page().dispatchGenericMotionEvent(event)).isTrue();
        } finally {
            event.recycle();
        }
    }

    @Test
    public void theCheckedEdgeModeAndFrictionStillApplyAfterRecreation() {
        final int normal = flingDistance();
        click(R.id.motion_handoff);
        click(R.id.motion_short);
        mScreen.recreate();
        assertThat(grid().isNestedScrollingEnabled()).isTrue();
        assertThat(hint()).contains("outer page");
        assertThat(flingDistance()).isLessThan(normal);
    }

    private int flingDistance() {
        final GridView<?> prints = grid();
        prints.scrollToPosition(0);
        settle();
        assertThat(prints.canScrollVertically(1)).isTrue();
        assertThat(prints.canScrollVertically(-1)).isFalse();
        swipe(true);
        assertThat(prints.getChildAt(0).getTop())
                .as("dragged grid before first fling frame")
                .isNegative();
        settle();
        assertThat(prints.canScrollVertically(-1))
                .as(
                        "First %s, top %s, attached %s, height %s",
                        prints.getFirstVisiblePosition(),
                        prints.getChildAt(0).getTop(),
                        prints.isAttachedToWindow(),
                        prints.getHeight())
                .isTrue();
        final int distance = -prints.scrollByPixels(-10 * prints.getHeight());
        assertThat(distance).isPositive();
        return distance;
    }

    private void swipe(final boolean fling) {
        swipe(fling, PIXELS_PER_MOVE);
    }

    private void swipe(final boolean fling, final int delta) {
        final View parent = page();
        final long start = SystemClock.uptimeMillis();
        final float y = parent.getHeight() * (delta > 0 ? 0.75f : 0.25f);
        for (int step = 0; step <= MOVES + 1; step++) {
            final int action;
            if (step == 0) action = MotionEvent.ACTION_DOWN;
            else if (step <= MOVES) action = MotionEvent.ACTION_MOVE;
            else action = fling ? MotionEvent.ACTION_UP : MotionEvent.ACTION_CANCEL;
            final MotionEvent event =
                    MotionEvent.obtain(
                            start, start + step * MILLIS_PER_MOVE, action, 70, y - delta * step, 0);
            try {
                assertThat(parent.dispatchTouchEvent(event)).isTrue();
            } finally {
                event.recycle();
            }
        }
    }

    private String hint() {
        return mScreen.get().<TextView>findViewById(R.id.motion_hint).getText().toString();
    }

    private void click(final int id) {
        mScreen.get().findViewById(id).performClick();
        settle();
    }

    private View page() {
        return mScreen.get().findViewById(R.id.motion_page);
    }

    private GridView<?> grid() {
        shadowOf(Looper.getMainLooper()).idle();
        return mScreen.get().findViewById(R.id.parchment_view);
    }

    private static void settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
    }
}
