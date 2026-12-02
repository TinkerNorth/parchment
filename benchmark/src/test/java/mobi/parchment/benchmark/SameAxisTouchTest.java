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

    private static void touch(
            final Surface target,
            final long start,
            final int elapsed,
            final int action,
            final int x) {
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
            consumed[0] = Integer.signum(dx) * Math.min(Math.abs(dx), 7);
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
