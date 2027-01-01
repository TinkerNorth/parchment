// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EdgeEffect;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.engine.ScrollPhysicsEngine;
import mobi.parchment.harness.FixedSizeAdapter;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Replays one Android fling at the boundary between a live and a finished spline. */
@RunWith(AndroidJUnit4.class)
public final class FlingTimingInstrumentedTest implements CollectionEdgeEffectFactory {
    private static final int WIDTH = 900;
    private static final int HEIGHT = 600;
    private static final int ROW_HEIGHT = 200;
    private static final int START_OFFSET = 300;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private AbstractAdapterView<?, ?> mList;
    private TopEdge mTop;

    @Before
    public void attachList() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivity.getScenario(), R.layout.instrumented_surface_list, WIDTH, HEIGHT);
        final Context context = ApplicationProvider.getApplicationContext();
        harness.setAdapter(
                new FixedSizeAdapter(context, 60, ViewGroup.LayoutParams.MATCH_PARENT, ROW_HEIGHT));
        mList = harness.view();
    }

    @Test
    @UiThreadTest
    public void oneNanosecondBeforeTheEndUsesTheLiveSpeed() {
        checkImpact(-1L, false, null);
    }

    @Test
    @UiThreadTest
    public void theFirstFrameAtTheEndPreservesTheImpact() {
        checkImpact(0L, false, null);
    }

    @Test
    @UiThreadTest
    public void theFirstFrameAfterTheEndPreservesTheImpact() {
        checkImpact(1L, false, null);
    }

    @Test
    @UiThreadTest
    public void aLateFrameAfterProgressCountsTheWholeDistanceToTheEdge() {
        checkImpact(1L, true, null);
    }

    @Test
    @UiThreadTest
    public void aParentTakingHalfTheExcessReducesTheImpactSpeed() {
        checkImpact(1L, false, new Parent(false));
    }

    @Test
    @UiThreadTest
    public void aParentTakingAllTheExcessLeavesNoImpact() {
        checkImpact(1L, false, new Parent(true));
    }

    @Test
    @UiThreadTest
    public void skippingEveryVisibleRowStillAccountsForTravelBeforeTheParentTakesHalf() {
        checkImpact(1L, false, new Parent(false), HEIGHT);
    }

    private void checkImpact(final long afterEndNanos, final boolean advance, final Parent parent) {
        checkImpact(afterEndNanos, advance, parent, START_OFFSET);
    }

    private void checkImpact(
            final long afterEndNanos,
            final boolean advance,
            final Parent parent,
            final int offset) {
        mList.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        mList.setEdgeEffectFactory(this);
        if (parent != null) {
            mList.setNestedScrollingEnabled(true);
            mList.setNestedFlingConnection(parent);
        }
        assertEquals(offset, mList.scrollByPixels(offset));

        // Keep release and frame delivery in one main-thread turn so no VSYNC can win the race.
        final long down = SystemClock.uptimeMillis();
        dispatch(down, 0, MotionEvent.ACTION_DOWN);
        for (int i = 1; i < 4; i++) dispatch(down, i, MotionEvent.ACTION_MOVE);
        dispatch(down, 4, MotionEvent.ACTION_UP);
        assertNull(mTop);
        assertEquals(ScrollState.settling, mList.currentScrollState());
        final int toEdge = distanceToTop();
        assertTrue(toEdge > 0 && toEdge < offset);
        if (offset == HEIGHT) {
            assertTrue("the first row left the window", toEdge > ROW_HEIGHT);
        } else {
            assertTrue("the first row is still visible", toEdge < ROW_HEIGHT);
        }

        // From time zero, the remaining duration includes the lead up to the fling's start.
        final ScrollAnimator fling =
                mList.mAdapterViewInitializer.getChildTouchListener().scrollAnimator();
        // Force an overshoot beyond every mounted row, independent of display density.
        if (offset == HEIGHT) fling.setFinalOffset(3 * HEIGHT);
        final long end = fling.remainingDurationNanos(0L);
        final long start = end - fling.getDuration() * 1_000_000L;
        final long sample = end + afterEndNanos;
        final double target = fling.predictOffsetAtNanos(end);
        final double speed = fling.predictVelocityAtNanos(sample);
        final double launch = fling.predictVelocityAtNanos(start);
        assertTrue(target > toEdge);
        assertTrue(launch > 0.0);
        if (advance) {
            frame(start + 8_000_000L);
            final int remaining = distanceToTop();
            assertTrue(remaining > 0 && remaining < toEdge);
            assertNull(mTop);
        }
        frame(sample);
        assertEquals(0, distanceToTop());
        assertEquals(ScrollState.idle, mList.currentScrollState());

        if (parent != null) {
            assertEquals(1, parent.mStops);
            assertEquals(-toEdge, parent.mConsumed);
            assertEquals(toEdge - Math.round(target), parent.mExcess);
            assertTrue(parent.mTaken > 0);
            if (parent.mTakeAll) {
                assertNull(mTop);
                return;
            }
        }
        assertNotNull("The list reached the top with excess fling travel", mTop);
        assertEquals(1, mTop.mHits);
        assertTrue(mTop.mVelocity > 0);
        if (afterEndNanos < 0L) {
            assertEquals(Math.round((float) speed), mTop.mVelocity);
        } else {
            assertEquals(0.0, speed, 0.0);
            final int traveled = toEdge + (parent == null ? 0 : parent.mTaken);
            final double impact =
                    ScrollPhysicsEngine.splineImpactVelocity(launch, traveled, target);
            assertEquals(Math.round((float) impact), mTop.mVelocity);
        }
    }

    private void dispatch(final long down, final int step, final int action) {
        final float y = 90f + 255f * step / 4f;
        final MotionEvent event =
                MotionEvent.obtain(down, down + 16L * step, action, WIDTH / 2f, y, 0);
        try {
            mList.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private void frame(final long time) {
        assertFalse(mList.isLayoutRequested());
        final VsyncFrameScheduler frames = mList.mVsyncScheduler;
        assertTrue(frames.isScheduled());
        frames.dispatchFrameForTest(time, time, 0L);
    }

    private int distanceToTop() {
        final View row = mList.getChildAt(0);
        final int position = mList.getPositionForView(row);
        assertTrue(position >= 0);
        return position * ROW_HEIGHT - row.getTop();
    }

    @Override
    public EdgeEffect createEdgeEffect(final AbstractAdapterView<?, ?> host, final int edge) {
        assertEquals(Gravity.TOP, edge);
        assertNull(mTop);
        mTop = new TopEdge(host.getContext());
        return mTop;
    }

    private static final class TopEdge extends EdgeEffect {
        private int mHits;
        private int mVelocity;

        TopEdge(final Context context) {
            super(context);
        }

        @Override
        public void onAbsorb(final int velocity) {
            mHits++;
            mVelocity = velocity;
            super.onAbsorb(velocity);
        }
    }

    private static final class Parent implements NestedFlingConnection {
        private final boolean mTakeAll;
        private int mConsumed;
        private int mExcess;
        private int mTaken;
        private int mStops;

        Parent(final boolean takeAll) {
            mTakeAll = takeAll;
        }

        @Override
        public boolean start(final int axis) {
            assertEquals(View.SCROLL_AXIS_VERTICAL, axis);
            return true;
        }

        @Override
        public int preScroll(final int distance) {
            return 0;
        }

        @Override
        public int scroll(final int consumed, final int unconsumed) {
            mConsumed += consumed;
            mExcess += unconsumed;
            final int taken = mTakeAll ? unconsumed : unconsumed / 2;
            mTaken -= taken;
            return taken;
        }

        @Override
        public void stop() {
            mStops++;
        }
    }
}
