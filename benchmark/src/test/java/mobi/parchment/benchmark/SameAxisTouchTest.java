// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class SameAxisTouchTest {
    @Test
    public void parchmentAccountsForBothDirectionsBeforeTheDisplayFrameAndStopsOnCancel() {
        exercise(false);
    }

    @Test
    public void recyclerViewAccountsForBothDirectionsBeforeTheDisplayFrameAndStopsOnCancel() {
        exercise(true);
    }

    private static void exercise(final boolean androidX) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        final Parent parent = new Parent(activity);
        activity.setContentView(parent);
        final Cards cards = new Cards(false);
        final Surface target =
                androidX
                        ? new Surface.AndroidX(activity, cards)
                        : new Surface.Parchment(activity, cards, 2, 1);
        parent.addView(target.view(), 480, Cards.BREADTH);
        final int width = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY);
        final int height =
                View.MeasureSpec.makeMeasureSpec(Cards.BREADTH, View.MeasureSpec.EXACTLY);
        parent.measure(width, height);
        parent.layout(0, 0, 480, Cards.BREADTH);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
        final int x = 300;
        final long start = SystemClock.uptimeMillis();
        touch(target, start, 0, MotionEvent.ACTION_DOWN, x);
        final int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        final int primeX = x - slop - 16;
        touch(target, start, 10, MotionEvent.ACTION_MOVE, primeX);
        final int prime = target.offset();
        assertThat(prime).isPositive();
        parent.mOffered.clear();
        parent.mChild.clear();
        parent.mRemaining.clear();
        touch(target, start, 12, MotionEvent.ACTION_MOVE, primeX - 30);
        assertThat(target.offset()).isEqualTo(prime + 23);
        touch(target, start, 14, MotionEvent.ACTION_MOVE, primeX);
        assertThat(target.offset()).isEqualTo(prime);
        assertThat(parent.mOffered).containsExactly(30, -30);
        assertThat(parent.mChild).containsExactly(23, -23);
        assertThat(parent.mRemaining).containsExactly(0, 0);
        final int stops = parent.mStops;
        touch(target, start, 16, MotionEvent.ACTION_CANCEL, primeX);
        assertThat(parent.mStops).isGreaterThan(stops);
        assertThat(target.view().hasNestedScrollingParent()).isFalse();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
        assertThat(target.offset()).isEqualTo(prime);
        target.checkGeometry();
    }

    @Test
    public void fractionalNestedMotionConservesEveryOfferedPixelForBothEngines() {
        for (final boolean recycler : new boolean[] {true, false}) {
            final Activity activity =
                    Robolectric.buildActivity(Activity.class).setup().visible().get();
            final Parent parent = new Parent(activity);
            activity.setContentView(parent);
            final Cards cards = new Cards(false);
            final Surface target =
                    recycler
                            ? new Surface.AndroidX(activity, cards)
                            : new Surface.Parchment(activity, cards, 2, 1);
            parent.addView(target.view(), 480, Cards.BREADTH);
            parent.measure(
                    View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(Cards.BREADTH, View.MeasureSpec.EXACTLY));
            parent.layout(0, 0, 480, Cards.BREADTH);
            final long start = SystemClock.uptimeMillis();
            final float down = 300.25f;
            final int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
            final float prime = down - slop - 16;
            touch(target, start, 0, MotionEvent.ACTION_DOWN, down);
            touch(target, start, 4, MotionEvent.ACTION_MOVE, prime);
            final int afterPrime = target.offset();
            if (!recycler) assertThat(parent.mOffered).containsExactly(slop + 16);
            for (final boolean reverse : new boolean[] {false, true}) {
                parent.mOffered.clear();
                parent.mChild.clear();
                parent.mRemaining.clear();
                for (int n = 1; n <= 20; n++) {
                    parent.mPreLimit = n <= 10 ? 0 : 7;
                    final int i = reverse ? 20 - n : n;
                    touch(
                            target,
                            start,
                            (n + (reverse ? 21 : 1)) * 4,
                            MotionEvent.ACTION_MOVE,
                            prime - i * .6f);
                }
                int offered = 0;
                for (final int distance : parent.mOffered) offered += distance;
                assertThat(offered)
                        .as("recycler=%s reverse=%s", recycler, reverse)
                        .isEqualTo(reverse ? -12 : 12);
                int child = 0;
                for (final int distance : parent.mChild) child += distance;
                assertThat(child).isEqualTo(reverse ? -6 : 6);
                assertThat(parent.mRemaining).containsOnly(0);
                assertThat(target.offset()).isEqualTo(afterPrime + (reverse ? 0 : 6));
            }
            parent.mPreLimit = Integer.MAX_VALUE;
            touch(target, start, 170, MotionEvent.ACTION_MOVE, 10.25f);
            parent.mOffered.clear();
            touch(target, start, 174, MotionEvent.ACTION_MOVE, -90);
            touch(target, start, 178, MotionEvent.ACTION_MOVE, -90.6f);
            touch(target, start, 182, MotionEvent.ACTION_MOVE, 10.25f);
            // AndroidX casts (x + .5f) to int. Parchment's nested offer preserves signed pixels.
            final int crossing = recycler ? 99 : 100;
            assertThat(parent.mOffered).containsExactly(crossing, 1, -crossing - 1);
            touch(target, start, 186, MotionEvent.ACTION_CANCEL, 10.25f);
            if (!recycler) {
                parent.mOffered.clear();
                final long next = start + 700;
                touch(target, next, 0, MotionEvent.ACTION_DOWN, -10.25f);
                touch(target, next, 4, MotionEvent.ACTION_MOVE, 100.75f);
                assertThat(parent.mOffered).containsExactly(-111);
                touch(target, next, 8, MotionEvent.ACTION_CANCEL, 100.75f);
            }
        }
    }

    private static void touch(
            final Surface target,
            final long start,
            final int elapsed,
            final int action,
            final float x) {
        final MotionEvent event = MotionEvent.obtain(start, start + elapsed, action, x, 30, 0);
        try {
            assertThat(target.view().dispatchTouchEvent(event)).isTrue();
        } finally {
            event.recycle();
        }
    }

    private static final class Parent extends FrameLayout {
        final List<Integer> mOffered = new ArrayList<>();
        final List<Integer> mChild = new ArrayList<>();
        final List<Integer> mRemaining = new ArrayList<>();
        private int mStops;
        private int mPreLimit = 7;

        Parent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(final View child, final View target, final int axes) {
            return axes == View.SCROLL_AXIS_HORIZONTAL;
        }

        @Override
        public void onNestedPreScroll(
                final View child, final int dx, final int dy, final int[] consumed) {
            mOffered.add(dx);
            consumed[0] = Integer.signum(dx) * Math.min(Math.abs(dx), mPreLimit);
        }

        @Override
        public void onNestedScroll(
                final View target,
                final int dx,
                final int dy,
                final int remainingX,
                final int remainingY) {
            mChild.add(dx);
            mRemaining.add(remainingX);
        }

        @Override
        public void onStopNestedScroll(final View child) {
            mStops++;
            super.onStopNestedScroll(child);
        }
    }
}
