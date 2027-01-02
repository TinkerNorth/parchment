// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.ConditionVariable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import androidx.core.view.ViewCompat;
import androidx.core.widget.NestedScrollView;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.engine.ScrollPhysicsEngine;
import mobi.parchment.harness.FixedSizeAdapter;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.recyclerview.AndroidXNestedFling;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Checks controlled and delayed Android fling frames at the top of a list. */
@RunWith(AndroidJUnit4.class)
public final class FlingTimingInstrumentedTest implements CollectionEdgeEffectFactory {
    private static final int WIDTH = 900;
    private static final int HEIGHT = 600;
    private static final int ROW_HEIGHT = 200;
    private static final int START_OFFSET = 300;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private ParchmentViewHarness<ListView<BaseAdapter>> mHarness;
    private AbstractAdapterView<?, ?> mList;
    private ScrollingParent mParent;
    private int mAvailable;
    private long mEndNanos;
    private TopEdge mTop;

    @Before
    public void attachList() {
        mHarness =
                ParchmentViewHarness.attach(
                        mActivity.getScenario(), R.layout.instrumented_surface_list, WIDTH, HEIGHT);
        final Context context = ApplicationProvider.getApplicationContext();
        mHarness.setAdapter(
                new FixedSizeAdapter(context, 60, ViewGroup.LayoutParams.MATCH_PARENT, ROW_HEIGHT));
        mList = mHarness.view();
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

    @Test
    public void delayedFlingAtTheParentsLimitAbsorbsOnceAtTheTop() {
        checkScrollingParent(0, 3943);
    }

    @Test
    public void delayedFlingUsesTheRemainingParentRangeBeforeAbsorbing() {
        checkScrollingParent(516, 2646);
    }

    @Test
    public void delayedFlingMovesTheParentOnlyByTheExcessAndSkipsTheEdge() {
        // Leave room for more than the whole fling. Clipping must not hide a double count.
        checkScrollingParent(1400, 0);
    }

    private void checkScrollingParent(final int available, final int impactSpeed) {
        mAvailable = available;
        mHarness.apply(this::wrapList);
        mHarness.apply(this::releaseFling);
        assertTrue("The non-touch session did not finish", mParent.mSettled.block(5000L));
        mActivity.getScenario().onActivity(this::verifyHandoff);
        if (impactSpeed == 0) {
            assertNull(mTop);
        } else {
            assertNotNull(mTop);
            assertEquals(1, mTop.mHits);
            // Reference speeds for 202 and 718 consumed pixels, rounded to whole px/s.
            assertEquals(impactSpeed, mTop.mVelocity, 1.0);
        }
    }

    private void wrapList(final ListView<BaseAdapter> list) {
        final ViewGroup host = (ViewGroup) list.getParent();
        host.removeView(list);
        mParent = new ScrollingParent(list.getContext());
        final FrameLayout content = new FrameLayout(list.getContext());
        final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(WIDTH, HEIGHT);
        params.topMargin = mAvailable;
        content.addView(list, params);
        mParent.addView(content);
        host.addView(mParent, WIDTH, HEIGHT);
        list.setNestedScrollingEnabled(true);
        AndroidXNestedFling.install(list);
        list.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        list.setEdgeEffectFactory(this);
    }

    private void releaseFling(final ListView<BaseAdapter> list) {
        mParent.scrollTo(0, mAvailable);
        assertEquals(mAvailable, mParent.getScrollY());
        // Normalize the friction-density product to the 420 dpi reproduction. The platform
        // gesture detector supplies the velocity. No retargeting or synthetic frame times.
        final int dpi = list.getResources().getDisplayMetrics().densityDpi;
        list.setFlingFriction(0.015f * 420f / dpi);
        assertEquals(412, list.scrollByPixels(412));
        swipe(SystemClock.uptimeMillis() - 64L, 16f * 4368f / 1000f);
        assertNull(mTop);
        assertEquals(202, distanceToTop());
        assertEquals(ScrollState.settling, mList.currentScrollState());
        final ScrollAnimator fling =
                mList.mAdapterViewInitializer.getChildTouchListener().scrollAnimator();
        assertEquals(4368f, fling.getLastFlingVelocity(), 0.5f);
        assertEquals(1235, fling.getFinalOffset());
        mEndNanos = fling.remainingDurationNanos(0L);

        // Hold just this list's callback. The main looper and display keep running.
        final VsyncFrameScheduler frames = mList.mVsyncScheduler;
        assertTrue(frames.isScheduled());
        frames.cancel();
        assertTrue(list.postDelayed(frames::requestFrame, fling.getDuration() + 100L));
    }

    private void verifyHandoff(final HarnessActivity activity) {
        assertTrue(mParent.mFrameNanos > mEndNanos);
        assertEquals(1, mParent.mPosts);
        assertEquals(1, mParent.mStops);
        assertEquals(-202, mParent.mChildTravel);
        assertEquals(-1033, mParent.mRemainder);
        assertEquals(Math.max(0, mAvailable - 1033), mParent.getScrollY());
        assertEquals(0, distanceToTop());
        assertEquals(ScrollState.idle, mList.currentScrollState());
    }

    private static final class ScrollingParent extends NestedScrollView {
        private final ConditionVariable mSettled = new ConditionVariable();
        private long mFrameNanos;
        private int mPosts;
        private int mStops;
        private int mChildTravel;
        private int mRemainder;

        ScrollingParent(final Context context) {
            super(context);
        }

        @Override
        public void onNestedScroll(
                final View target,
                final int dx,
                final int dy,
                final int ux,
                final int uy,
                final int type,
                final int[] consumed) {
            if (type == ViewCompat.TYPE_NON_TOUCH) {
                mPosts++;
                final AbstractAdapterView<?, ?> list = (AbstractAdapterView<?, ?>) target;
                mFrameNanos = list.mVsyncScheduler.lastFrameTimeNanos();
                mChildTravel += dy;
                mRemainder += uy;
            }
            super.onNestedScroll(target, dx, dy, ux, uy, type, consumed);
        }

        @Override
        public void onStopNestedScroll(final View target, final int type) {
            super.onStopNestedScroll(target, type);
            if (type == ViewCompat.TYPE_NON_TOUCH) {
                mStops++;
                postOnAnimation(mSettled::open);
            }
        }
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
        swipe(SystemClock.uptimeMillis(), 255f / 4f);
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

    private void swipe(final long down, final float stepPx) {
        dispatch(down, 0, MotionEvent.ACTION_DOWN, stepPx);
        for (int i = 1; i < 4; i++) dispatch(down, i, MotionEvent.ACTION_MOVE, stepPx);
        dispatch(down, 4, MotionEvent.ACTION_UP, stepPx);
    }

    private void dispatch(final long down, final int step, final int action, final float stepPx) {
        final float y = 90f + stepPx * step;
        final MotionEvent event =
                MotionEvent.obtain(down, down + 16L * step, action, WIDTH / 2f, y, 0);
        try {
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            assertTrue(mList.dispatchTouchEvent(event));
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
