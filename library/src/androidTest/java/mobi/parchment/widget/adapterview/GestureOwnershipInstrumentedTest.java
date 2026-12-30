// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.widget.adapterview.listview.ListView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** An attached host must respect the recipient of DOWN and the outcome of each scroll request. */
@RunWith(AndroidJUnit4.class)
public final class GestureOwnershipInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void shrinkingTheChildBeforeSlopLeavesItsDragInTheChild() {
        mRule.getScenario().onActivity(activity -> dragAcrossResize(activity, true));
    }

    @Test
    public void expandingTheChildOverAnOutsidePressLeavesTheDragInTheList() {
        mRule.getScenario().onActivity(activity -> dragAcrossResize(activity, false));
    }

    private static void dragAcrossResize(final HarnessActivity activity, final boolean inside) {
        final ListView<Rows> list =
                new ListView<>(activity, Orientation.vertical, SnapPosition.onScreen);
        final FrameLayout first = new FrameLayout(activity);
        first.setClickable(true);
        final ScrollView child = new ScrollView(activity);
        final View content = new View(activity);
        content.setMinimumHeight(1_200);
        child.addView(content, 100, 1_200);
        final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(100, 300);
        params.leftMargin = 100;
        first.addView(child, params);
        list.setAdapter(new Rows(first));
        activity.content().addView(list, 400, 600);
        layout(list, 400, 600);
        assertTrue(child.isAttachedToWindow());
        assertTrue(child.canScrollVertically(1));
        assertTrue(list.canScrollVertically(1));
        assertEquals(0, first.getTop());
        assertEquals(100, child.getLeft());

        // The left edge is 90 when expanded, 110 when shrunk. Keep the finger at the same x.
        final float x = inside ? 95f : 105f;
        child.setScaleX(inside ? 1.2f : 0.8f);
        final long down = SystemClock.uptimeMillis();
        send(list, down, 0, MotionEvent.ACTION_DOWN, x, 240);
        child.setScaleX(inside ? 0.8f : 1.2f);
        send(list, down, 16, MotionEvent.ACTION_MOVE, x, 180);
        send(list, down, 32, MotionEvent.ACTION_MOVE, x, 120);
        send(list, down, 48, MotionEvent.ACTION_MOVE, x, 60);
        send(list, down, 64, MotionEvent.ACTION_CANCEL, x, 60);
        assertTrue(first.isAttachedToWindow());
        if (inside) {
            assertTrue(child.getScrollY() > 0);
            assertEquals(0, first.getTop());
        } else {
            assertEquals(0, child.getScrollY());
            assertTrue(first.getTop() < 0);
        }
    }

    @Test
    public void anAdvanceRejectedBeforeLayoutDoesNotSkipTheFirstSlide() {
        mRule.getScenario()
                .onActivity(activity -> {
                    final MaskedCarouselView<Rows> carousel = new MaskedCarouselView<>(activity);
                    carousel.setPreset(MaskedCarouselView.Preset.FULL_SCREEN);
                    carousel.setAdapter(new Rows(new View(activity)));
                    activity.content().addView(carousel, 400, 300);
                    try (CarouselAutoPlayController controller = new CarouselAutoPlayController()) {
                        controller.setPauseOnFocus(false);
                        controller.attach(carousel);
                        assertTrue(carousel.isAttachedToWindow());
                        assertEquals(0, carousel.getChildCount());
                        assertFalse(controller.advanceNow());
                        assertEquals(0, controller.getCurrentPosition());

                        layout(carousel, 400, 300);
                        assertTrue(controller.advanceNow());
                        assertEquals(1, controller.getCurrentPosition());
                    }
                });
    }

    private static void layout(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static void send(
            final View view,
            final long down,
            final int delay,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(down, down + delay, action, x, y, 0);
        try {
            view.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static final class Rows extends BaseAdapter {
        private final View mFirst;

        Rows(final View first) {
            mFirst = first;
        }

        @Override
        public int getCount() {
            return 8;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == 0 ? 0 : 1;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) return convertView;
            final View row = position == 0 ? mFirst : new View(parent.getContext());
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 300));
            return row;
        }
    }
}
