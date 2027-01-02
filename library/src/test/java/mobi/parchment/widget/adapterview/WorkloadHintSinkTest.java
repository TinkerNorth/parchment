// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class WorkloadHintSinkTest {

    private static final int VIEWPORT = 300;
    private static final int CELL_SIZE = 100;
    private static final long FRAME_120HZ_NANOS = 8_333_333L;

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void defaultSinkIsNullAndCanBeInstalledAndCleared() {
        final ProbeListView list = createMountedList(30);
        assertThat(list.getWorkloadHintSink()).isNull();

        final RecordingSink sink = new RecordingSink();
        list.setWorkloadHintSink(sink);
        assertThat(list.getWorkloadHintSink()).isSameAs(sink);

        list.setWorkloadHintSink(null);
        assertThat(list.getWorkloadHintSink()).isNull();

        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).isEmpty();
    }

    @Test
    public void touchDown_firstTouchQualifiesImmediately_andRespectsPostIdleRestAndCooldown() {
        final ProbeListView list = createMountedList(30);
        final RecordingSink sink = new RecordingSink();
        list.setWorkloadHintSink(sink);

        // First touch after attach qualifies immediately even with no prior idle dwell.
        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).hasSize(1);
        assertEvent(sink.mEvents.get(0), true, false, WorkloadHintSink.Reason.TOUCH_DOWN);

        // Second touch within 250 ms cooldown is suppressed.
        advanceMs(150);
        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).hasSize(1);

        // After 250 ms cooldown (with no intervening motion), touch-down qualifies again.
        advanceMs(120);
        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).hasSize(2);
        assertEvent(sink.mEvents.get(1), true, false, WorkloadHintSink.Reason.TOUCH_DOWN);

        // Direct onTouchEvent path also notifies after cooldown.
        advanceMs(260);
        final MotionEvent directDown = obtainMotion(MotionEvent.ACTION_DOWN, 150f, 150f);
        final MotionEvent directUp = obtainMotion(MotionEvent.ACTION_UP, 150f, 150f);
        try {
            list.onTouchEvent(directDown);
            list.onTouchEvent(directUp);
        } finally {
            directDown.recycle();
            directUp.recycle();
        }
        assertThat(sink.mEvents).hasSize(3);
        assertEvent(sink.mEvents.get(2), true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
    }

    @Test
    public void touchDown_suppressedDuringActiveMotionAndBefore100msPostIdleDwell() {
        final ProbeListView list = createMountedList(60);
        final RecordingSink sink = new RecordingSink();
        list.setWorkloadHintSink(sink);

        // Start a drag (emits initial TOUCH_DOWN), keep dragging past 250 ms cooldown, then lift.
        final MotionEvent down = obtainMotion(MotionEvent.ACTION_DOWN, 150f, 200f);
        try {
            list.dispatchTouchEvent(down);
        } finally {
            down.recycle();
        }
        assertThat(sink.mEvents).hasSize(1);
        assertEvent(sink.mEvents.get(0), true, false, WorkloadHintSink.Reason.TOUCH_DOWN);

        final MotionEvent move1 = obtainMotion(MotionEvent.ACTION_MOVE, 150f, 120f);
        try {
            list.dispatchTouchEvent(move1);
        } finally {
            move1.recycle();
        }
        advanceMs(300);
        final MotionEvent move2 = obtainMotion(MotionEvent.ACTION_MOVE, 150f, 80f);
        final MotionEvent up = obtainMotion(MotionEvent.ACTION_UP, 150f, 80f);
        try {
            list.dispatchTouchEvent(move2);
            list.dispatchTouchEvent(up);
        } finally {
            move2.recycle();
            up.recycle();
        }
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.idle);

        // 50 ms after drag ended: > 250 ms since last hint, but < 100 ms post-idle dwell -> blocked
        advanceMs(50);
        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).hasSize(1);

        // Reach >= 100 ms after drag ended -> allowed.
        advanceMs(60);
        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).hasSize(2);
        assertEvent(sink.mEvents.get(1), true, false, WorkloadHintSink.Reason.TOUCH_DOWN);

        // Touch-down while actively flinging (catching the fling) is NOT idle -> suppressed.
        advanceMs(300);
        triggerFling(list.mGestureListener, 0f, -1200f);
        assertThat(sink.mEvents).hasSize(3);
        assertEvent(sink.mEvents.get(2), true, false, WorkloadHintSink.Reason.FLING_START);

        advanceMs(300);
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.settling);
        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).hasSize(3);

        // Catching and lifting transitioned to idle; < 100 ms later is suppressed, >= 100 ms works.
        advanceMs(50);
        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).hasSize(3);

        advanceMs(60);
        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).hasSize(4);
        assertEvent(sink.mEvents.get(3), true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
    }

    @Test
    public void touchDragToFastFling_viaDispatchTouchEvent_emitsTouchDownThenFlingStart() {
        final ProbeListView list = createMountedList(120);
        final RecordingSink sink = new RecordingSink();
        list.setWorkloadHintSink(sink);

        final long downTime = SystemClock.uptimeMillis();
        dispatchMotion(list, downTime, MotionEvent.ACTION_DOWN, 150f, 280f);
        assertThat(sink.mEvents).hasSize(1);
        assertEvent(sink.mEvents.get(0), true, false, WorkloadHintSink.Reason.TOUCH_DOWN);

        // Drag past touch slop and beyond 250 ms cooldown, then accelerate into a -2000 dp/s fling.
        advanceMs(260);
        dispatchMotion(list, downTime, MotionEvent.ACTION_MOVE, 150f, 260f);
        advanceMs(10);
        dispatchMotion(list, downTime, MotionEvent.ACTION_MOVE, 150f, 240f);
        advanceMs(10);
        dispatchMotion(list, downTime, MotionEvent.ACTION_MOVE, 150f, 220f);
        advanceMs(10);
        dispatchMotion(list, downTime, MotionEvent.ACTION_MOVE, 150f, 200f);
        advanceMs(10);
        dispatchMotion(list, downTime, MotionEvent.ACTION_MOVE, 150f, 180f);
        dispatchMotion(list, downTime, MotionEvent.ACTION_UP, 150f, 180f);

        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.settling);
        assertThat(sink.mEvents).hasSize(2);
        assertEvent(sink.mEvents.get(1), true, false, WorkloadHintSink.Reason.FLING_START);
    }

    @Test
    public void flingStart_respectsVelocityThresholdCooldownSingleFireAndCatchReFling() {
        final ProbeListView list = createMountedList(120);
        final RecordingSink sink = new RecordingSink();
        list.setWorkloadHintSink(sink);

        // mdpi density == 1.0: 550 px/s == 550 dp/s < 600 dp/s -> suppressed.
        triggerFling(list.mGestureListener, 0f, -550f);
        assertThat(sink.mEvents).isEmpty();
        list.stopScroll();

        // 650 px/s == 650 dp/s >= 600 dp/s -> allowed.
        advanceMs(10);
        triggerFling(list.mGestureListener, 0f, -650f);
        assertThat(sink.mEvents).hasSize(1);
        assertEvent(sink.mEvents.get(0), true, false, WorkloadHintSink.Reason.FLING_START);

        // Driving multiple fling frames and adding a scroll listener mid-fling never double-fires.
        advanceFlingFrames(list, 40);
        list.addOnScrollListener(
                new OnScrollListener() {
                    @Override
                    public void onScrolled(final AbstractAdapterView<?, ?> view, final int delta) {}

                    @Override
                    public void onScrollStateChanged(
                            final AbstractAdapterView<?, ?> view, final ScrollState state) {}
                });
        assertThat(sink.mEvents).hasSize(1);

        // Quick catch-and-re-fling inside 250 ms cooldown -> suppressed.
        list.stopScroll();
        advanceMs(300);
        triggerFling(list.mGestureListener, 0f, -1500f);
        assertThat(sink.mEvents).hasSize(2);
        assertEvent(sink.mEvents.get(1), true, false, WorkloadHintSink.Reason.FLING_START);

        advanceMs(100);
        triggerFling(list.mGestureListener, 0f, -1500f);
        assertThat(sink.mEvents).hasSize(2);

        // Catch-and-re-fling after >= 250 ms cooldown -> fires FLING_START cleanly.
        advanceMs(260);
        triggerFling(list.mGestureListener, 0f, -1500f);
        assertThat(sink.mEvents).hasSize(3);
        assertEvent(sink.mEvents.get(2), true, false, WorkloadHintSink.Reason.FLING_START);
    }

    @Test
    @Config(qualifiers = "xxhdpi")
    public void flingStart_scalesVelocityThresholdByDisplayDensity() {
        final ProbeListView list = createMountedList(120);
        assertThat(list.getResources().getDisplayMetrics().density).isEqualTo(3.0f);

        final RecordingSink sink = new RecordingSink();
        list.setWorkloadHintSink(sink);

        // On xxhdpi (density 3.0), 1500 px/s == 500 dp/s < 600 dp/s -> suppressed.
        triggerFling(list.mGestureListener, 0f, -1500f);
        assertThat(sink.mEvents).isEmpty();
        list.stopScroll();

        // 1900 px/s == 633.3 dp/s >= 600 dp/s -> allowed.
        triggerFling(list.mGestureListener, 0f, -1900f);
        assertThat(sink.mEvents).hasSize(1);
        assertEvent(sink.mEvents.get(0), true, false, WorkloadHintSink.Reason.FLING_START);
    }

    @Test
    public void flingStart_supportsHorizontalAndReversedLayouts() {
        // Horizontal collection: evaluates X-axis velocity.
        final ProbeListView horizontal =
                mountList(
                        ProbeListView.create(mActivity, false, false, false, SnapPosition.onScreen),
                        new FixedRows(80, CELL_SIZE, VIEWPORT));
        final RecordingSink horizontalSink = new RecordingSink();
        horizontal.setWorkloadHintSink(horizontalSink);

        triggerFling(horizontal.mGestureListener, -400f, 0f);
        assertThat(horizontalSink.mEvents).isEmpty();
        horizontal.stopScroll();

        triggerFling(horizontal.mGestureListener, -1400f, 0f);
        assertThat(horizontalSink.mEvents).hasSize(1);
        assertEvent(
                horizontalSink.mEvents.get(0), true, false, WorkloadHintSink.Reason.FLING_START);

        // Reversed vertical collection: fast positive-direction fling and programmatic jump work.
        final ProbeListView reversed =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        reversed.setReverseLayout(true);
        mountList(reversed, new FixedRows(80, VIEWPORT, CELL_SIZE));
        final RecordingSink reversedSink = new RecordingSink();
        reversed.setWorkloadHintSink(reversedSink);

        triggerFling(reversed.mGestureListener, 0f, 1500f);
        assertThat(reversedSink.mEvents).hasSize(1);
        assertEvent(reversedSink.mEvents.get(0), true, false, WorkloadHintSink.Reason.FLING_START);

        reversed.stopScroll();
        advanceMs(260);
        reversed.scrollToPosition(20);
        layoutExact(reversed, VIEWPORT, VIEWPORT);
        assertThat(reversedSink.mEvents).hasSize(2);
        assertEvent(
                reversedSink.mEvents.get(1),
                true,
                false,
                WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
    }

    @Test
    public void flingStart_suppressesTapToSnapAndSlowViewPagerSwipes() {
        // 1. onSingleTapUp tap-to-snap animates without spuriously firing FLING_START.
        final ProbeListView snapping =
                mountList(
                        ProbeListView.create(mActivity, true, true, false, SnapPosition.center),
                        new FixedRows(30, VIEWPORT, CELL_SIZE));
        final RecordingSink snapSink = new RecordingSink();
        snapping.setWorkloadHintSink(snapSink);

        View offCenterChild = null;
        for (int i = 0; i < snapping.getChildCount(); i++) {
            final View child = snapping.getChildAt(i);
            final int centerY = child.getTop() + child.getHeight() / 2;
            if (centerY != VIEWPORT / 2) {
                offCenterChild = child;
                break;
            }
        }
        assertThat(offCenterChild).isNotNull();

        final MotionEvent tapUp = obtainMotion(MotionEvent.ACTION_UP, 150f, 250f);
        try {
            snapping.mGestureListener.onSingleTapUp(tapUp, offCenterChild);
        } finally {
            tapUp.recycle();
        }
        assertThat(host(snapping).currentScrollState()).isEqualTo(ScrollState.settling);
        assertThat(snapSink.mEvents).isEmpty();

        // 2. Slow ViewPager swipe (< 600 dp/s) animates a page transition with 0 FLING_START hints,
        // while a fast ViewPager fling (>= 600 dp/s) emits FLING_START.
        final ProbeListView pager =
                mountList(
                        ProbeListView.create(mActivity, false, true, true, SnapPosition.start),
                        new FixedRows(20, VIEWPORT, VIEWPORT));
        final RecordingSink pagerSink = new RecordingSink();
        pager.setWorkloadHintSink(pagerSink);

        triggerFling(pager.mGestureListener, -300f, 0f);
        assertThat(host(pager).currentScrollState()).isEqualTo(ScrollState.settling);
        assertThat(pagerSink.mEvents).isEmpty();

        pager.stopScroll();
        advanceMs(300);
        triggerFling(pager.mGestureListener, -1500f, 0f);
        assertThat(host(pager).currentScrollState()).isEqualTo(ScrollState.settling);
        assertThat(pagerSink.mEvents).hasSize(1);
        assertEvent(pagerSink.mEvents.get(0), true, false, WorkloadHintSink.Reason.FLING_START);
    }

    @Test
    public void aRevealFromTheSeekWorkloadCallbackKeepsItsOffset() {
        final ProbeListView list = createMountedList(50);
        final List<String> receipts = new ArrayList<>();
        final ScrollCompletion completion = new ScrollCompletionTest.Receipt(receipts, "seek");
        list.setWorkloadHintSink(new RevealOnJump(list));
        assertThat(list.smoothScrollToPosition(35, completion)).isTrue();
        assertThat(list.getWorkloadHintSink()).isNull();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        assertThat(receipts).containsExactly("seek REPLACED");
        final LayoutManager<?> layout = host(list).sceneLayout();
        assertThat(layout.getViewForPosition(35)).isNull();
        final View replacement = layout.getViewForPosition(14);
        assertThat(replacement).isNotNull();
        assertThat(replacement.getTop()).isEqualTo(13);
    }

    private static final class RevealOnJump implements WorkloadHintSink {
        private final ProbeListView mList;

        RevealOnJump(final ProbeListView list) {
            mList = list;
        }

        @Override
        public void notifyWorkloadIncrease(
                final boolean cpu, final boolean gpu, @NonNull final Reason reason) {
            if (reason != Reason.PROGRAMMATIC_JUMP) return;
            mList.setWorkloadHintSink(null);
            mList.scrollToPositionWithOffset(14, 13);
        }
    }

    @Test
    public void programmaticJump_triggersForRevealOffsetSmoothScrollSnapSelectionAndStableSeek() {
        final ProbeListView list = createMountedList(60);
        final RecordingSink sink = new RecordingSink();
        list.setWorkloadHintSink(sink);

        // 1. scrollToPosition
        list.scrollToPosition(20);
        layoutExact(list, VIEWPORT, VIEWPORT);
        assertThat(sink.mEvents).hasSize(1);
        assertEvent(sink.mEvents.get(0), true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);

        // Within cooldown -> suppressed.
        advanceMs(100);
        list.scrollToPositionWithOffset(25, 0);
        layoutExact(list, VIEWPORT, VIEWPORT);
        assertThat(sink.mEvents).hasSize(1);

        // 2. scrollToPositionWithOffset outside cooldown -> allowed.
        advanceMs(260);
        list.scrollToPositionWithOffset(25, 16);
        layoutExact(list, VIEWPORT, VIEWPORT);
        assertThat(sink.mEvents).hasSize(2);
        assertEvent(sink.mEvents.get(1), true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);

        // 3. smoothScrollToPosition (accepted settling seek)
        advanceMs(260);
        assertThat(list.smoothScrollToPosition(45, null)).isTrue();
        assertThat(sink.mEvents).hasSize(3);
        assertEvent(sink.mEvents.get(2), true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        list.stopScroll();

        // 4. Rejected/no-op setSelection on non-snapping list emits NO PROGRAMMATIC_JUMP hint.
        advanceMs(260);
        list.setSelection(10);
        layoutExact(list, VIEWPORT, VIEWPORT);
        assertThat(sink.mEvents).hasSize(3);

        // 5. seekStableItem
        advanceMs(260);
        assertThat(list.seekStableItemForTest(35L)).isTrue();
        assertThat(sink.mEvents).hasSize(4);
        assertEvent(sink.mEvents.get(3), true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        list.stopScroll();

        // Rejected seek (unknown stable ID) emits nothing.
        advanceMs(260);
        assertThat(list.seekStableItemForTest(9999L)).isFalse();
        assertThat(sink.mEvents).hasSize(4);

        // 6. Accepted setSelection on snap-enabled list schedules a pending jump and emits hint.
        final ProbeListView snapping =
                mountList(
                        ProbeListView.create(mActivity, true, true, false, SnapPosition.start),
                        new FixedRows(60, VIEWPORT, CELL_SIZE));
        final RecordingSink snapSink = new RecordingSink();
        snapping.setWorkloadHintSink(snapSink);

        snapping.setSelection(12);
        layoutExact(snapping, VIEWPORT, VIEWPORT);
        assertThat(snapSink.mEvents).hasSize(1);
        assertEvent(
                snapSink.mEvents.get(0), true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
    }

    @Test
    public void smoothScrollToPosition_alreadyAtTargetStopsActiveMotionAndRecordsPostIdleRest() {
        final ProbeListView list = createMountedList(60);
        final RecordingSink sink = new RecordingSink();
        list.setWorkloadHintSink(sink);

        // Start a slow fling (no hint emitted, but collection is actively settling).
        triggerFling(list.mGestureListener, 0f, -300f);
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.settling);
        assertThat(sink.mEvents).isEmpty();

        // Seeking to already-aligned position 0 stops the active fling immediately at rest without
        // emitting PROGRAMMATIC_JUMP, and records motion-end for post-idle TOUCH_DOWN dwell.
        advanceMs(300);
        assertThat(list.smoothScrollToPosition(0, null)).isTrue();
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(sink.mEvents).isEmpty();

        // 50 ms later (< 100 ms post-idle rest) -> TOUCH_DOWN suppressed.
        advanceMs(50);
        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).isEmpty();

        // 60 ms later (>= 100 ms post-idle rest) -> TOUCH_DOWN fires.
        advanceMs(60);
        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).hasSize(1);
        assertEvent(sink.mEvents.get(0), true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
    }

    @Test
    public void
            hardGuards_suppressHintsWhenPassiveDetachedHiddenWindowHiddenDisabledEmptyOrSevere() {
        final ProbeListView list = createMountedList(30);
        final RecordingSink sink = new RecordingSink();
        list.setWorkloadHintSink(sink);

        // Passive mode
        host(list).setSceneHost(null, true);
        dispatchDownUp(list, 150f, 150f);
        list.scrollToPosition(10);
        assertThat(sink.mEvents).isEmpty();
        host(list).setSceneHost(null, false);

        // Invisible / hidden view
        list.setVisibility(View.INVISIBLE);
        dispatchDownUp(list, 150f, 150f);
        list.scrollToPosition(10);
        assertThat(sink.mEvents).isEmpty();
        list.setVisibility(View.VISIBLE);

        // Parent hidden (!isShown())
        mRoot.setVisibility(View.GONE);
        dispatchDownUp(list, 150f, 150f);
        list.scrollToPosition(10);
        assertThat(sink.mEvents).isEmpty();
        mRoot.setVisibility(View.VISIBLE);

        // Window visibility GONE and INVISIBLE
        setWindowVisibility(list, View.GONE);
        dispatchDownUp(list, 150f, 150f);
        list.scrollToPosition(10);
        triggerFling(list.mGestureListener, 0f, -1500f);
        assertThat(sink.mEvents).isEmpty();
        list.stopScroll();

        setWindowVisibility(list, View.INVISIBLE);
        dispatchDownUp(list, 150f, 150f);
        list.scrollToPosition(10);
        assertThat(sink.mEvents).isEmpty();
        setWindowVisibility(list, View.VISIBLE);

        // Disabled
        list.setEnabled(false);
        dispatchDownUp(list, 150f, 150f);
        list.scrollToPosition(10);
        assertThat(sink.mEvents).isEmpty();
        list.setEnabled(true);

        // Empty adapter (getCount() == 0)
        list.setAdapter(new FixedRows(0, VIEWPORT, CELL_SIZE));
        layoutExact(list, VIEWPORT, VIEWPORT);
        dispatchDownUp(list, 150f, 150f);
        list.scrollToPosition(0);
        assertThat(sink.mEvents).isEmpty();
        list.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
        layoutExact(list, VIEWPORT, VIEWPORT);

        // ThermalGovernor SEVERE suppresses; MODERATE and NOMINAL allow.
        final MutableThermalSource thermal = new MutableThermalSource();
        host(list)
                .mFramePipeline
                .mTelemetry
                .installThermalGovernorForTest(new ThermalGovernor(thermal));
        thermal.mStatus = ThermalGovernor.STATUS_SEVERE;
        dispatchDownUp(list, 150f, 150f);
        list.scrollToPosition(10);
        triggerFling(list.mGestureListener, 0f, -1500f);
        assertThat(sink.mEvents).isEmpty();
        list.stopScroll();

        // Advance >= 1 s so ThermalGovernor status poll refreshes to MODERATE.
        advanceMs(1_100);
        thermal.mStatus = ThermalGovernor.STATUS_MODERATE;
        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).hasSize(1);
        assertEvent(sink.mEvents.get(0), true, false, WorkloadHintSink.Reason.TOUCH_DOWN);

        // Detached view suppresses all hints.
        advanceMs(300);
        mRoot.removeView(list);
        assertThat(list.isAttachedToWindow()).isFalse();
        dispatchDownUp(list, 150f, 150f);
        list.scrollToPosition(15);
        triggerFling(list.mGestureListener, 0f, -1500f);
        assertThat(sink.mEvents).hasSize(1);
    }

    @Test
    public void negativeClockSkew_failsClosedForBothPostIdleRestAndCooldown() {
        final ProbeListView list = createMountedList(60);
        final RecordingSink sink = new RecordingSink();
        list.setWorkloadHintSink(sink);

        // 1. Negative skew against mLastMotionEndNanos (Choreographer ahead of uptimeMillis):
        // Finish a slow fling at a future VSYNC frame timestamp so mLastMotionEndNanos is ahead.
        triggerFling(list.mGestureListener, 0f, -200f);
        final long futureMotionEndNanos = list.mGestureListener.nowNanos() + 2_000_000_000L;
        host(list)
                .mVsyncScheduler
                .dispatchFrameForTest(
                        futureMotionEndNanos,
                        futureMotionEndNanos,
                        futureMotionEndNanos + 4_000_000L);
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.idle);

        // Current uptime clock is 2 s behind mLastMotionEndNanos (elapsed < 0) -> fails closed.
        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).isEmpty();

        // Once clock advances past futureMotionEndNanos + 100 ms -> TOUCH_DOWN qualifies.
        advanceMs(2_150);
        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).hasSize(1);
        assertEvent(sink.mEvents.get(0), true, false, WorkloadHintSink.Reason.TOUCH_DOWN);

        // 2. Negative skew against mLastWorkloadHintNanos:
        // Flush any layout request queued by the tap above so the next VSYNC frame runs inline,
        // then emit a PROGRAMMATIC_JUMP during a future VSYNC frame so mLastWorkloadHintNanos is
        // ahead of uptimeMillis.
        layoutExact(list, VIEWPORT, VIEWPORT);
        advanceMs(300);
        final boolean[] triggered = new boolean[1];
        list.addOnScrollListener(
                new OnScrollListener() {
                    @Override
                    public void onScrolled(final AbstractAdapterView<?, ?> view, final int delta) {
                        if (!triggered[0] && delta != 0) {
                            triggered[0] = true;
                            list.scrollToPosition(15);
                        }
                    }

                    @Override
                    public void onScrollStateChanged(
                            final AbstractAdapterView<?, ?> view, final ScrollState state) {}
                });
        triggerFling(list.mGestureListener, 0f, -200f);
        final long futureHintNanos = list.mGestureListener.nowNanos() + 2_000_000_000L;
        host(list)
                .mVsyncScheduler
                .dispatchFrameForTest(
                        futureHintNanos, futureHintNanos, futureHintNanos + 4_000_000L);
        assertThat(triggered[0]).isTrue();
        assertThat(sink.mEvents).hasSize(2);
        assertEvent(sink.mEvents.get(1), true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);

        // Current uptime clock is 2 s behind mLastWorkloadHintNanos (elapsed < 0) -> fails closed.
        list.scrollToPosition(20);
        assertThat(sink.mEvents).hasSize(2);

        // Once clock advances past futureHintNanos + 250 ms -> PROGRAMMATIC_JUMP qualifies.
        advanceMs(2_300);
        list.scrollToPosition(25);
        assertThat(sink.mEvents).hasSize(3);
        assertEvent(sink.mEvents.get(2), true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
    }

    @Test
    public void detachAndReattach_resetsCooldownAndPostIdleState() {
        final ProbeListView list = createMountedList(40);
        final RecordingSink sink = new RecordingSink();
        list.setWorkloadHintSink(sink);

        // Emit a hint and record a motion end right now.
        triggerFling(list.mGestureListener, 0f, -1200f);
        assertThat(sink.mEvents).hasSize(1);
        list.stopScroll();

        // Immediately (0 ms elapsed): would normally be blocked by both 250 ms cooldown and
        // 100 ms post-idle rest. Detaching and re-attaching resets both timers.
        mRoot.removeView(list);
        mRoot.addView(list, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        layoutExact(list, VIEWPORT, VIEWPORT);
        setWindowVisibility(list, View.VISIBLE);
        assertThat(list.isAttachedToWindow()).isTrue();

        dispatchDownUp(list, 150f, 150f);
        assertThat(sink.mEvents).hasSize(2);
        assertEvent(sink.mEvents.get(1), true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
    }

    private ProbeListView createMountedList(final int count) {
        return mountList(
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen),
                new FixedRows(count, VIEWPORT, CELL_SIZE));
    }

    private ProbeListView mountList(final ProbeListView list, final FixedRows adapter) {
        list.setAdapter(adapter);
        mRoot.removeAllViews();
        mRoot.addView(list, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        layoutExact(list, VIEWPORT, VIEWPORT);
        // Robolectric's headless window leaves AttachInfo.mWindowVisibility as GONE after attach.
        setWindowVisibility(list, View.VISIBLE);
        return list;
    }

    private static void setWindowVisibility(final View view, final int visibility) {
        final Object attachment = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachment != null) {
            ReflectionHelpers.setField(attachment, "mWindowVisibility", visibility);
        }
        if (view instanceof AbstractAdapterView<?, ?>) {
            ((AbstractAdapterView<?, ?>) view).onWindowVisibilityChanged(visibility);
        }
    }

    private static void layoutExact(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static void advanceMs(final long millis) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(millis));
    }

    private static MotionEvent obtainMotion(final int action, final float x, final float y) {
        final long now = SystemClock.uptimeMillis();
        return MotionEvent.obtain(now, now, action, x, y, 0);
    }

    private static void dispatchMotion(
            final View view, final long downTime, final int action, final float x, final float y) {
        final long eventTime = SystemClock.uptimeMillis();
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            view.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void dispatchDownUp(final View view, final float x, final float y) {
        final MotionEvent down = obtainMotion(MotionEvent.ACTION_DOWN, x, y);
        final MotionEvent up = obtainMotion(MotionEvent.ACTION_UP, x, y);
        try {
            view.dispatchTouchEvent(down);
            view.dispatchTouchEvent(up);
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    private static void triggerFling(
            final ChildTouchGestureListener listener, final float vx, final float vy) {
        final MotionEvent down = obtainMotion(MotionEvent.ACTION_DOWN, 150f, 200f);
        final MotionEvent move = obtainMotion(MotionEvent.ACTION_MOVE, 150f, 100f);
        try {
            listener.onDown(down);
            listener.onFling(down, move, vx, vy);
            listener.onUp();
        } finally {
            down.recycle();
            move.recycle();
        }
    }

    private static void advanceFlingFrames(final ProbeListView list, final int frames) {
        long now = list.mGestureListener.nowNanos();
        for (int i = 0; i < frames; i++) {
            if (list.mGestureListener.getState() == AdapterAnimator.State.notMoving) {
                return;
            }
            now += FRAME_120HZ_NANOS;
            host(list).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
        }
    }

    private static AbstractAdapterView<?, ?> host(final ProbeListView list) {
        return list;
    }

    private static void assertEvent(
            final HintEvent event,
            final boolean expectedCpu,
            final boolean expectedGpu,
            final WorkloadHintSink.Reason expectedReason) {
        assertThat(event.mCpu).isEqualTo(expectedCpu);
        assertThat(event.mGpu).isEqualTo(expectedGpu);
        assertThat(event.mReason).isEqualTo(expectedReason);
    }

    private static final class HintEvent {
        final boolean mCpu;
        final boolean mGpu;
        final WorkloadHintSink.Reason mReason;

        HintEvent(final boolean cpu, final boolean gpu, final WorkloadHintSink.Reason reason) {
            mCpu = cpu;
            mGpu = gpu;
            mReason = reason;
        }
    }

    private static final class RecordingSink implements WorkloadHintSink {
        final List<HintEvent> mEvents = new ArrayList<>();

        @Override
        public void notifyWorkloadIncrease(
                final boolean cpu, final boolean gpu, @NonNull final Reason reason) {
            mEvents.add(new HintEvent(cpu, gpu, reason));
        }
    }

    private static final class MutableThermalSource implements ThermalGovernor.ThermalSignalSource {
        int mStatus = ThermalGovernor.STATUS_NONE;

        @Override
        public float getThermalHeadroom(final int forecastSeconds) {
            return Float.NaN;
        }

        @Override
        public int getCurrentThermalStatus() {
            return mStatus;
        }

        @Override
        public Map<Integer, Float> getThermalHeadroomThresholds() {
            return null;
        }
    }

    private static final class FixedRows extends BaseAdapter implements FixedItemExtentProvider {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        FixedRows(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup parent, final boolean isVertical) {
            return isVertical ? mHeight : mWidth;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) {
                return convertView;
            }
            final View row = new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return row;
        }
    }

    private static final class ProbeListView extends ListView<Adapter> {
        private static boolean sVertical = true;
        private static boolean sSnapToPosition;
        private static boolean sViewPager;
        private static SnapPosition sSnapPosition = SnapPosition.onScreen;

        private ChildTouchGestureListener mGestureListener;

        static ProbeListView create(
                final Context context,
                final boolean vertical,
                final boolean snapToPosition,
                final boolean viewPager,
                final SnapPosition snapPosition) {
            sVertical = vertical;
            sSnapToPosition = snapToPosition;
            sViewPager = viewPager;
            sSnapPosition = snapPosition;
            return new ProbeListView(context);
        }

        private ProbeListView(final Context context) {
            super(context);
        }

        boolean seekStableItemForTest(final long itemId) {
            return seekStableItem(itemId, null, null);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            sSnapToPosition,
                            sViewPager,
                            0,
                            sSnapPosition,
                            false,
                            0,
                            false,
                            false,
                            sVertical);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            final AdapterViewInitializer<View> init =
                    createAdapterViewInitializer(
                            context, sViewPager, recycler, layout, sVertical, null, 0);
            mGestureListener = init.getChildTouchListener();
            return init;
        }
    }
}
