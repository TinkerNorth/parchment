// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertFalse;

import android.content.Context;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.annotation.Nullable;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

/**
 * Shared Robolectric test fixtures for {@code :library} view tests: deterministic monotonic clock,
 * exact measure/layout mounting, headless window visibility propagation, touch-event dispatch, and
 * lightweight fixed-extent rows adapter.
 */
public final class ParchmentViewTestFixtures {

    private ParchmentViewTestFixtures() {}

    /** Closes the test activity, if opened, and checks that its window detached. */
    public static void closeActivity(@Nullable final ActivityController<?> controller) {
        if (controller == null) return;
        final View decor = controller.get().getWindow().peekDecorView();
        controller.close();
        assertFalse(
                "Activity window is still attached", decor != null && decor.isAttachedToWindow());
    }

    /**
     * Attaches {@code child} to {@code host} at exact pixel dimensions and runs an immediate
     * measure + layout pass.
     */
    public static void mountAndLayout(
            final FrameLayout host, final View child, final int widthPx, final int heightPx) {
        host.removeAllViews();
        host.addView(child, new FrameLayout.LayoutParams(widthPx, heightPx));
        layoutExactly(child, widthPx, heightPx);
    }

    /** Measures and lays out {@code view} at exact pixel dimensions {@code (widthPx, heightPx)}. */
    public static void layoutExactly(final View view, final int widthPx, final int heightPx) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, widthPx, heightPx);
    }

    /** Marks a Robolectric attached view's window as {@link View#VISIBLE}. */
    public static void makeWindowVisible(final View view) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
        }
    }

    /** Dispatches a single touchscreen {@link MotionEvent} and recycles it immediately. */
    public static boolean dispatchTouch(
            final View target,
            final long downTimeMs,
            final long eventTimeMs,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTimeMs, eventTimeMs, action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            return target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    static boolean dispatchJoystickAxis(
            final View target, final int axis, final float value, final long time) {
        final MotionEvent.PointerProperties pointer = new MotionEvent.PointerProperties();
        pointer.id = 0;
        final MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
        coords.setAxisValue(axis, value);
        final MotionEvent event =
                MotionEvent.obtain(
                        time,
                        time,
                        MotionEvent.ACTION_MOVE,
                        1,
                        new MotionEvent.PointerProperties[] {pointer},
                        new MotionEvent.PointerCoords[] {coords},
                        0,
                        0,
                        1f,
                        1f,
                        7,
                        0,
                        InputDevice.SOURCE_JOYSTICK,
                        0);
        try {
            return target.dispatchGenericMotionEvent(event);
        } finally {
            event.recycle();
        }
    }

    /** Deterministic monotonic clock eliminating {@link System#nanoTime()} jitter. */
    public static final class FakeClock
            implements ScrollAnimator.FrameClock,
                    CarouselAutoPlayController.Clock,
                    HapticDetentController.Clock {
        private long mNowNanos;

        public FakeClock(final long initialNanos) {
            mNowNanos = initialNanos;
        }

        public static FakeClock fromMillis(final long initialMillis) {
            return new FakeClock(initialMillis * 1_000_000L);
        }

        @Override
        public long nowNanos() {
            return mNowNanos;
        }

        @Override
        public long uptimeMillis() {
            return mNowNanos / 1_000_000L;
        }

        @Override
        public long nowMs() {
            return mNowNanos / 1_000_000L;
        }

        public void setNanos(final long nowNanos) {
            mNowNanos = nowNanos;
        }

        public void setMillis(final long nowMillis) {
            mNowNanos = nowMillis * 1_000_000L;
        }

        public void advanceNanos(final long deltaNanos) {
            mNowNanos += deltaNanos;
        }

        public void advanceMillis(final long deltaMillis) {
            mNowNanos += deltaMillis * 1_000_000L;
        }
    }

    /** Minimal stable-ID fixed-size {@link BaseAdapter} for vertical or horizontal view tests. */
    public static final class FixedRowsAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidthPx;
        private final int mHeightPx;
        private final boolean mFocusable;

        public FixedRowsAdapter(
                final int count, final int widthPx, final int heightPx, final boolean focusable) {
            mCount = count;
            mWidthPx = widthPx;
            mHeightPx = heightPx;
            mFocusable = focusable;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return Integer.valueOf(position);
        }

        @Override
        public long getItemId(final int position) {
            return position + 1L;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final Context context = parent.getContext();
            final View row = convertView != null ? convertView : new View(context);
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidthPx, mHeightPx));
            row.setMinimumWidth(mWidthPx);
            row.setMinimumHeight(mHeightPx);
            row.setFocusable(mFocusable);
            row.setTag(Integer.valueOf(position));
            return row;
        }
    }
}
