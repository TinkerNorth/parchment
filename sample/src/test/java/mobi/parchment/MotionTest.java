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
import android.widget.CheckBox;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.WorkloadHintSink;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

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

    @Before
    public void ensureWindowVisible() {
        markWindowVisible(mScreen.get().findViewById(R.id.parchment_view));
    }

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

    @Test
    public void touchPredictionDefaultsToOffAndLeavesLiveOffsetZero() {
        final CheckBox toggle = mScreen.get().findViewById(R.id.motion_touch_prediction);
        final GridView<?> prints = grid();
        assertThat(toggle.isChecked()).isFalse();
        assertThat(prints.isTouchPredictionEnabled()).isFalse();
        assertThat(prints.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(predictionStatus())
                .isEqualTo(mScreen.get().getString(R.string.motion_prediction_off));

        final DragResult drag = fastDragWithFingerDown();
        try {
            assertThat(drag.mLiveOffsetPx).isZero();
            assertThat(prints.getVisualDragPredictionOffsetPx()).isZero();
            assertThat(predictionStatus())
                    .isEqualTo(mScreen.get().getString(R.string.motion_prediction_off));
        } finally {
            cancelDrag(drag);
        }
    }

    @Test
    public void touchPredictionShowsLiveAndPeakOffsetSurvivesRecreationAndResetsWhenDisabled() {
        final String offText = mScreen.get().getString(R.string.motion_prediction_off);
        final String zeroActiveText =
                mScreen.get().getString(R.string.motion_prediction_active, 0f, 0f);

        click(R.id.motion_touch_prediction);
        assertThat(grid().isTouchPredictionEnabled()).isTrue();
        assertThat(predictionStatus()).isEqualTo(zeroActiveText);

        final DragResult firstDrag = fastDragWithFingerDown();
        final float firstLive = firstDrag.mLiveOffsetPx;
        final float firstPeak = firstDrag.mPeakOffsetPx;
        try {
            assertThat(firstLive).isNegative();
            assertThat(firstPeak).isGreaterThanOrEqualTo(Math.abs(firstLive));
            assertThat(predictionStatus())
                    .isEqualTo(
                            mScreen.get()
                                    .getString(
                                            R.string.motion_prediction_active,
                                            firstLive,
                                            firstPeak));
        } finally {
            cancelDrag(firstDrag);
        }
        assertThat(grid().getVisualDragPredictionOffsetPx()).isZero();
        final String retainedPeakText =
                mScreen.get().getString(R.string.motion_prediction_active, 0f, firstPeak);
        assertThat(predictionStatus()).isEqualTo(retainedPeakText);

        // Checked state, enabled prediction, and non-zero peak survive activity recreation.
        assertThat(firstPeak).isPositive();
        mScreen.recreate();
        final CheckBox restoredToggle = mScreen.get().findViewById(R.id.motion_touch_prediction);
        assertThat(restoredToggle.isChecked()).isTrue();
        assertThat(grid().isTouchPredictionEnabled()).isTrue();
        assertThat(predictionStatus()).isEqualTo(retainedPeakText);

        // A fresh slow drag resets the restored peak from the previous drag.
        slowDragAndCancel();
        assertThat(predictionStatus()).isEqualTo(zeroActiveText);

        // A stationary hold mid-drag clears prediction outside onScrolled; onPreDraw syncs status.
        final DragResult heldDrag = fastDragWithFingerDown();
        final float heldPeak = heldDrag.mPeakOffsetPx;
        try {
            assertThat(heldDrag.mLiveOffsetPx).isNegative();
            assertThat(heldPeak).isPositive();
            ShadowSystemClock.advanceBy(Duration.ofMillis(20));
            dispatchPointer(
                    page(),
                    heldDrag.mDownTime,
                    SystemClock.uptimeMillis(),
                    MotionEvent.ACTION_MOVE,
                    70f,
                    heldDrag.mLastY);
            final GridView<?> heldPrints = mScreen.get().findViewById(R.id.parchment_view);
            assertThat(heldPrints.getVisualDragPredictionOffsetPx()).isZero();
            heldPrints.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(predictionStatus())
                    .isEqualTo(
                            mScreen.get()
                                    .getString(R.string.motion_prediction_active, 0f, heldPeak));
        } finally {
            cancelDrag(heldDrag);
        }

        // Live prediction still works after recreation, and unchecking resets everything
        // immediately.
        final DragResult recreatedDrag = fastDragWithFingerDown();
        try {
            assertThat(recreatedDrag.mLiveOffsetPx).isNegative();
            assertThat(predictionStatus()).isNotEqualTo(zeroActiveText).isNotEqualTo(offText);
            click(R.id.motion_touch_prediction);
            assertThat(restoredToggle.isChecked()).isFalse();
            assertThat(grid().isTouchPredictionEnabled()).isFalse();
            assertThat(grid().getVisualDragPredictionOffsetPx()).isZero();
            assertThat(predictionStatus()).isEqualTo(offText);
        } finally {
            cancelDrag(recreatedDrag);
        }
        assertThat(predictionStatus()).isEqualTo(offText);

        // Re-enabling starts cleanly with zeroed live and peak values.
        click(R.id.motion_touch_prediction);
        assertThat(grid().isTouchPredictionEnabled()).isTrue();
        assertThat(predictionStatus()).isEqualTo(zeroActiveText);
    }

    @Test
    @Config(qualifiers = "w540dp-h320dp-mdpi")
    public void landscapeInstructionsFillFullAllocatedHeightWithoutPortraitTruncation() {
        final View instructions = mScreen.get().findViewById(R.id.demo_instructions);
        final View windowRoot = (View) instructions.getParent();
        final int availableHeight =
                windowRoot.getHeight() - windowRoot.getPaddingTop() - windowRoot.getPaddingBottom();
        assertThat(availableHeight).isPositive();
        assertThat(instructions.getHeight()).isEqualTo(availableHeight);
        assertThat(instructions.getHeight()).isEqualTo(page().getHeight());
        assertThat(instructions.getHeight()).isGreaterThan(availableHeight / 2);
    }

    @Test
    @Config(qualifiers = "w540dp-h320dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void landscapeInstructionsAndGridRetainUsableDimensionsAtTwiceNormalTextSize() {
        RuntimeEnvironment.setFontScale(2f);
        mScreen.recreate();
        final View instructions = mScreen.get().findViewById(R.id.demo_instructions);
        final View windowRoot = (View) instructions.getParent();
        final int availableHeight =
                windowRoot.getHeight() - windowRoot.getPaddingTop() - windowRoot.getPaddingBottom();
        assertThat(availableHeight).isPositive();
        assertThat(instructions.getHeight()).isEqualTo(availableHeight);
        assertThat(instructions.getHeight()).isEqualTo(page().getHeight());
        assertThat(grid().getHeight()).isEqualTo(page().getHeight());
        assertThat(grid().getHeight()).isGreaterThan(100);
        assertThat(grid().getWidth()).isGreaterThan(100);
        assertThat(mScreen.get().<View>findViewById(R.id.motion_adpf_hints).getVisibility())
                .isEqualTo(View.VISIBLE);
        assertThat(mScreen.get().<View>findViewById(R.id.motion_adpf_status).getVisibility())
                .isEqualTo(View.VISIBLE);
    }

    @Test
    public void handoffModeKeepsVisualDragPredictionZeroAcrossNestedScrolling() {
        final String zeroActiveText =
                mScreen.get().getString(R.string.motion_prediction_active, 0f, 0f);
        click(R.id.motion_touch_prediction);
        click(R.id.motion_handoff);
        assertThat(grid().isTouchPredictionEnabled()).isTrue();
        assertThat(grid().isNestedScrollingEnabled()).isTrue();
        assertThat(predictionStatus()).isEqualTo(zeroActiveText);

        // Mid-grid drag under nested scrolling parent yields 0.0 px prediction.
        final DragResult midDrag = fastDragWithFingerDown();
        try {
            assertThat(midDrag.mLiveOffsetPx).isZero();
            assertThat(midDrag.mPeakOffsetPx).isZero();
            assertThat(grid().getVisualDragPredictionOffsetPx()).isZero();
            assertThat(predictionStatus()).isEqualTo(zeroActiveText);
        } finally {
            cancelDrag(midDrag);
        }

        // Post-scroll handoff into MotionPage also yields 0.0 px prediction.
        click(R.id.motion_end);
        final DragResult handoffDrag = fastDragFromCurrentPositionWithFingerDown(10f);
        try {
            assertThat(page().getScrollY()).isPositive();
            assertThat(handoffDrag.mLiveOffsetPx).isZero();
            assertThat(handoffDrag.mPeakOffsetPx).isZero();
            assertThat(grid().getVisualDragPredictionOffsetPx()).isZero();
            assertThat(predictionStatus()).isEqualTo(zeroActiveText);
        } finally {
            cancelDrag(handoffDrag);
        }

        // Pre-scroll return consumed by MotionPage keeps prediction strictly 0.0 px.
        final int beforeReturn = page().getScrollY();
        assertThat(beforeReturn).isPositive();
        final DragResult returnDrag = fastDragFromCurrentPositionWithFingerDown(-10f);
        try {
            assertThat(page().getScrollY()).isLessThan(beforeReturn);
            assertThat(returnDrag.mLiveOffsetPx).isZero();
            assertThat(returnDrag.mPeakOffsetPx).isZero();
            assertThat(grid().getVisualDragPredictionOffsetPx()).isZero();
            assertThat(predictionStatus()).isEqualTo(zeroActiveText);
        } finally {
            cancelDrag(returnDrag);
        }
    }

    @Test
    public void adpfWorkloadHintsDefaultToOffAndLeaveGridSinkUnset() {
        final CheckBox toggle = mScreen.get().findViewById(R.id.motion_adpf_hints);
        final String offText = mScreen.get().getString(R.string.motion_adpf_off);
        assertThat(toggle.isChecked()).isFalse();
        assertThat(grid().getWorkloadHintSink()).isNull();
        assertThat(adpfStatus()).isEqualTo(offText);

        click(R.id.motion_end);
        assertThat(grid().getWorkloadHintSink()).isNull();
        assertThat(adpfStatus()).isEqualTo(offText);
    }

    @Test
    public void adpfWorkloadHintsTrackJumpTouchRecreationAndCleanReset() {
        final String offText = mScreen.get().getString(R.string.motion_adpf_off);
        final String idleLabel = mScreen.get().getString(R.string.motion_adpf_reason_none);
        final String zeroUnavailable =
                mScreen.get()
                        .getResources()
                        .getQuantityString(R.plurals.motion_adpf_unavailable, 0, 0, idleLabel);

        click(R.id.motion_adpf_hints);
        final CheckBox toggle = mScreen.get().findViewById(R.id.motion_adpf_hints);
        assertThat(toggle.isChecked()).isTrue();
        assertThat(grid().getWindowVisibility()).isEqualTo(View.VISIBLE);
        assertThat(grid().getWorkloadHintSink()).isNotNull();
        assertThat(mScreen.get().isAdpfStatusPending()).isFalse();
        assertThat(adpfStatus()).isEqualTo(zeroUnavailable);

        // Clicking Last print emits PROGRAMMATIC_JUMP and queues an async status update.
        mScreen.get().findViewById(R.id.motion_end).performClick();
        assertThat(mScreen.get().isAdpfStatusPending()).isTrue();
        assertThat(adpfStatus()).isEqualTo(zeroUnavailable);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mScreen.get().isAdpfStatusPending()).isFalse();
        final String jumpReason = WorkloadHintSink.Reason.PROGRAMMATIC_JUMP.name();
        final String afterJump =
                mScreen.get()
                        .getResources()
                        .getQuantityString(R.plurals.motion_adpf_unavailable, 1, 1, jumpReason);
        assertThat(adpfStatus()).isEqualTo(afterJump);

        // Advance past the burst cooldown, then verify a post-idle touch emits TOUCH_DOWN.
        settle();
        final View parent = page();
        final long downTime = SystemClock.uptimeMillis();
        final float y = parent.getHeight() * 0.5f;
        dispatchPointer(parent, downTime, downTime, MotionEvent.ACTION_DOWN, 70f, y);
        dispatchPointer(parent, downTime, downTime + 4L, MotionEvent.ACTION_CANCEL, 70f, y);
        assertThat(mScreen.get().isAdpfStatusPending()).isTrue();
        assertThat(adpfStatus()).isEqualTo(afterJump);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mScreen.get().isAdpfStatusPending()).isFalse();
        final String touchReason = WorkloadHintSink.Reason.TOUCH_DOWN.name();
        final String afterTouch =
                mScreen.get()
                        .getResources()
                        .getQuantityString(R.plurals.motion_adpf_unavailable, 2, 2, touchReason);
        assertThat(adpfStatus()).isEqualTo(afterTouch);

        // Checked state, attached sink, burst count, and last reason survive activity recreation.
        mScreen.recreate();
        markWindowVisible(grid());
        final CheckBox restoredToggle = mScreen.get().findViewById(R.id.motion_adpf_hints);
        assertThat(restoredToggle.isChecked()).isTrue();
        assertThat(grid().getWorkloadHintSink()).isNotNull();
        assertThat(adpfStatus()).isEqualTo(afterTouch);

        // Unchecking detaches the sink and resets telemetry back to off.
        click(R.id.motion_adpf_hints);
        assertThat(restoredToggle.isChecked()).isFalse();
        assertThat(grid().getWorkloadHintSink()).isNull();
        assertThat(adpfStatus()).isEqualTo(offText);

        // Re-enabling starts cleanly with zero bursts and idle reason.
        click(R.id.motion_adpf_hints);
        assertThat(restoredToggle.isChecked()).isTrue();
        assertThat(grid().getWorkloadHintSink()).isNotNull();
        assertThat(adpfStatus()).isEqualTo(zeroUnavailable);
    }

    @Test
    public void destroyingWhileAdpfHintsEnabledDetachesSinkWithoutCrashing() {
        final ActivityController<MotionActivity> controller =
                Robolectric.buildActivity(MotionActivity.class).setup();
        final MotionActivity activity = controller.get();
        final GridView<?> prints = activity.findViewById(R.id.parchment_view);
        markWindowVisible(prints);
        final String idleLabel = activity.getString(R.string.motion_adpf_reason_none);
        final String zeroUnavailable =
                activity.getResources()
                        .getQuantityString(R.plurals.motion_adpf_unavailable, 0, 0, idleLabel);
        activity.findViewById(R.id.motion_adpf_hints).performClick();
        final TextView status = activity.findViewById(R.id.motion_adpf_status);
        assertThat(prints.getWorkloadHintSink()).isNotNull();
        assertThat(activity.isAdpfStatusPending()).isFalse();
        assertThat(status.getText().toString()).isEqualTo(zeroUnavailable);
        // Queue a burst status update and destroy before the posted runnable runs.
        activity.findViewById(R.id.motion_end).performClick();
        assertThat(activity.isAdpfStatusPending()).isTrue();
        assertThat(status.getText().toString()).isEqualTo(zeroUnavailable);
        controller.pause().stop().destroy();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(activity.isAdpfStatusPending()).isFalse();
        assertThat(status.getText().toString()).isEqualTo(zeroUnavailable);
        assertThat(prints.getWorkloadHintSink()).isNull();
    }

    @Test
    public void adpfStatusFormatterCoversActiveAndUnavailablePluralsAndReasons() {
        final MotionActivity activity = mScreen.get();
        final WorkloadHintSink.Reason jump = WorkloadHintSink.Reason.PROGRAMMATIC_JUMP;
        final WorkloadHintSink.Reason touch = WorkloadHintSink.Reason.TOUCH_DOWN;
        final WorkloadHintSink.Reason fling = WorkloadHintSink.Reason.FLING_START;

        assertThat(activity.formatAdpfStatus(true, 0, 0, null))
                .isEqualTo("ADPF active · 0 bursts (0 accepted) · idle");
        assertThat(activity.formatAdpfStatus(true, 1, 1, jump))
                .isEqualTo("ADPF active · 1 burst (1 accepted) · PROGRAMMATIC_JUMP");
        assertThat(activity.formatAdpfStatus(true, 2, 1, touch))
                .isEqualTo("ADPF active · 2 bursts (1 accepted) · TOUCH_DOWN");
        assertThat(activity.formatAdpfStatus(true, 2, 2, fling))
                .isEqualTo("ADPF active · 2 bursts (2 accepted) · FLING_START");

        assertThat(activity.formatAdpfStatus(false, 0, 0, null))
                .isEqualTo("ADPF unavailable · 0 SPI bursts · idle");
        assertThat(activity.formatAdpfStatus(false, 1, 0, jump))
                .isEqualTo("ADPF unavailable · 1 SPI burst · PROGRAMMATIC_JUMP");
        assertThat(activity.formatAdpfStatus(false, 2, 0, touch))
                .isEqualTo("ADPF unavailable · 2 SPI bursts · TOUCH_DOWN");
        assertThat(activity.formatAdpfStatus(false, 2, 0, fling))
                .isEqualTo("ADPF unavailable · 2 SPI bursts · FLING_START");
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

    private String predictionStatus() {
        return mScreen.get()
                .<TextView>findViewById(R.id.motion_prediction_status)
                .getText()
                .toString();
    }

    private String adpfStatus() {
        return mScreen.get().<TextView>findViewById(R.id.motion_adpf_status).getText().toString();
    }

    private DragResult fastDragWithFingerDown() {
        final GridView<?> prints = grid();
        prints.scrollToPosition(0);
        settle();
        return fastDragFromCurrentPositionWithFingerDown(10f);
    }

    private DragResult fastDragFromCurrentPositionWithFingerDown(final float stepPx) {
        final View parent = page();
        final GridView<?> prints = grid();
        final boolean wasPaused = ShadowChoreographer.isPaused();
        final Duration previousFrameDelay = ShadowChoreographer.getFrameDelay();
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(8));
        try {
            final long downTime = SystemClock.uptimeMillis();
            float y = parent.getHeight() * (stepPx > 0f ? 0.8f : 0.2f);
            dispatchPointer(parent, downTime, downTime, MotionEvent.ACTION_DOWN, 70f, y);
            float peak = 0f;
            final int steps = 16;
            for (int step = 1; step <= steps; step++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MILLIS_PER_MOVE));
                final float beforeMove = Math.abs(prints.getVisualDragPredictionOffsetPx());
                if (beforeMove > peak) {
                    peak = beforeMove;
                }
                y -= stepPx;
                dispatchPointer(
                        parent,
                        downTime,
                        SystemClock.uptimeMillis(),
                        MotionEvent.ACTION_MOVE,
                        70f,
                        y);
            }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MILLIS_PER_MOVE));
            final float live = prints.getVisualDragPredictionOffsetPx();
            final float finalCandidate = Math.abs(live);
            if (finalCandidate > peak) {
                peak = finalCandidate;
            }
            return new DragResult(downTime, y, live, peak);
        } finally {
            ShadowChoreographer.setFrameDelay(previousFrameDelay);
            ShadowChoreographer.setPaused(wasPaused);
        }
    }

    private void cancelDrag(final DragResult drag) {
        dispatchPointer(
                page(),
                drag.mDownTime,
                SystemClock.uptimeMillis(),
                MotionEvent.ACTION_CANCEL,
                70f,
                drag.mLastY);
        settle();
    }

    private void slowDragAndCancel() {
        final View parent = page();
        final long downTime = SystemClock.uptimeMillis();
        float y = parent.getHeight() * 0.8f;
        dispatchPointer(parent, downTime, downTime, MotionEvent.ACTION_DOWN, 70f, y);
        for (int step = 1; step <= 16; step++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20));
            y -= 1.5f;
            dispatchPointer(
                    parent, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, 70f, y);
        }
        dispatchPointer(
                parent, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 70f, y);
        settle();
    }

    private static void dispatchPointer(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            assertThat(target.dispatchTouchEvent(event)).isTrue();
        } finally {
            event.recycle();
        }
    }

    private static final class DragResult {
        final long mDownTime;
        final float mLastY;
        final float mLiveOffsetPx;
        final float mPeakOffsetPx;

        DragResult(
                final long downTime,
                final float lastY,
                final float liveOffsetPx,
                final float peakOffsetPx) {
            mDownTime = downTime;
            mLastY = lastY;
            mLiveOffsetPx = liveOffsetPx;
            mPeakOffsetPx = peakOffsetPx;
        }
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

    private static void markWindowVisible(final View view) {
        final Object attachment = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachment != null) {
            ReflectionHelpers.setField(attachment, "mWindowVisibility", View.VISIBLE);
        }
    }

    private static void settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
    }
}
