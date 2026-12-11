// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class GenericScrollInputTest {
    private static final int ROW = 48;
    private static final int WINDOW = 192;
    private final Activity mActivity =
            Robolectric.buildActivity(Activity.class).setup().visible().get();

    @Test
    public void verticalWheelAndHorizontalWheelMoveByTheirPlatformFactors() {
        final ListView<Rows> vertical = list(true);
        final ViewConfiguration config = ViewConfiguration.get(mActivity);
        final int verticalFactor = (int) config.getScaledVerticalScrollFactor();
        assertThat(verticalFactor).isPositive();
        final int first = offset(vertical, true);
        assertThat(send(vertical, InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_VSCROLL, -1f, 1, 0))
                .isTrue();
        assertThat(offset(vertical, true) - first).isEqualTo(verticalFactor);
        assertThat(send(vertical, InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_VSCROLL, 1f, 1, 0))
                .isTrue();
        assertThat(offset(vertical, true)).isEqualTo(first);
        assertThat(send(vertical, InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_VSCROLL, 1f, 1, 0))
                .isFalse();
        final ListView<Rows> horizontal = list(false);
        final int left = offset(horizontal, false);
        assertThat(send(horizontal, InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_HSCROLL, 1f, 1, 0))
                .isTrue();
        assertThat(offset(horizontal, false) - left)
                .isEqualTo((int) config.getScaledHorizontalScrollFactor());
    }

    @Test
    public void horizontalShelfLeavesVerticalWheelForItsParentAndHonorsShiftAndRotaryInput() {
        final ListView<Rows> horizontal = list(false);
        final int start = offset(horizontal, false);
        final int factor = (int) ViewConfiguration.get(mActivity).getScaledHorizontalScrollFactor();
        assertThat(send(horizontal, InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_VSCROLL, -1f, 1, 0))
                .isFalse();
        assertThat(offset(horizontal, false)).isEqualTo(start);
        assertThat(
                        send(
                                horizontal,
                                InputDevice.SOURCE_MOUSE,
                                MotionEvent.AXIS_VSCROLL,
                                -1f,
                                1,
                                KeyEvent.META_SHIFT_ON))
                .isTrue();
        assertThat(offset(horizontal, false) - start).isEqualTo(factor);
        assertThat(
                        send(
                                horizontal,
                                InputDevice.SOURCE_ROTARY_ENCODER,
                                MotionEvent.AXIS_SCROLL,
                                1f,
                                2,
                                0))
                .isTrue();
        assertThat(offset(horizontal, false) - start).isEqualTo(2 * factor);
        final ListView<Rows> vertical = list(true);
        final int top = offset(vertical, true);
        assertThat(
                        send(
                                vertical,
                                InputDevice.SOURCE_ROTARY_ENCODER,
                                MotionEvent.AXIS_SCROLL,
                                -1f,
                                2,
                                0))
                .isTrue();
        assertThat(offset(vertical, true) - top)
                .isEqualTo((int) ViewConfiguration.get(mActivity).getScaledVerticalScrollFactor());
    }

    @Test
    public void fractionalTrackpadDeltasAccumulateOnlyWithinTheSameDeviceAndBinding() {
        final ListView<Rows> list = list(true);
        final float fraction =
                -0.4f / ViewConfiguration.get(mActivity).getScaledVerticalScrollFactor();
        final int initial = offset(list, true);
        for (int index = 0; index < 2; index++)
            assertThat(
                            send(
                                    list,
                                    InputDevice.SOURCE_TOUCHPAD,
                                    MotionEvent.AXIS_VSCROLL,
                                    fraction,
                                    1,
                                    0))
                    .isTrue();
        assertThat(offset(list, true)).isEqualTo(initial);
        assertThat(
                        send(
                                list,
                                InputDevice.SOURCE_TOUCHPAD,
                                MotionEvent.AXIS_VSCROLL,
                                fraction,
                                2,
                                0))
                .isTrue();
        assertThat(offset(list, true)).isEqualTo(initial);
        for (int index = 0; index < 2; index++)
            send(list, InputDevice.SOURCE_TOUCHPAD, MotionEvent.AXIS_VSCROLL, fraction, 2, 0);
        assertThat(offset(list, true) - initial).isOne();
        send(list, InputDevice.SOURCE_TOUCHPAD, MotionEvent.AXIS_VSCROLL, fraction, 2, 0);
        list.setAdapter(new Rows());
        layout(list);
        final int replaced = offset(list, true);
        send(list, InputDevice.SOURCE_TOUCHPAD, MotionEvent.AXIS_VSCROLL, fraction, 2, 0);
        assertThat(offset(list, true)).isEqualTo(replaced);
    }

    @Test
    @Config(sdk = 24)
    public void olderDevicesReadTheScrollDistanceFromTheCurrentTheme() {
        final ListView<Rows> list = list(true);
        final TypedValue size = new TypedValue();
        assertThat(
                        mActivity
                                .getTheme()
                                .resolveAttribute(
                                        android.R.attr.listPreferredItemHeight, size, true))
                .isTrue();
        final int factor = (int) size.getDimension(mActivity.getResources().getDisplayMetrics());
        final int initial = offset(list, true);
        assertThat(send(list, InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_VSCROLL, -1f, 1, 0))
                .isTrue();
        assertThat(offset(list, true) - initial).isEqualTo(factor);
    }

    @Test
    public void disabledHostsAndUnrelatedAxesLeaveTheWindowInPlace() {
        final ListView<Rows> list = list(true);
        final int start = offset(list, true);
        assertThat(send(list, InputDevice.SOURCE_JOYSTICK, MotionEvent.AXIS_SCROLL, -1f, 1, 0))
                .isFalse();
        assertThat(send(list, InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_HSCROLL, 1f, 1, 0))
                .isFalse();
        list.setEnabled(false);
        assertThat(send(list, InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_VSCROLL, -1f, 1, 0))
                .isFalse();
        assertThat(offset(list, true)).isEqualTo(start);
    }

    private ListView<Rows> list(final boolean vertical) {
        final FrameLayout content = new FrameLayout(mActivity);
        mActivity.setContentView(content);
        final int resource =
                vertical ? R.layout.surface_vertical_list_view : R.layout.surface_list_view;
        final int id = vertical ? R.id.surface_vertical_list_view : R.id.surface_list_view;
        final ListView<Rows> list =
                mActivity.getLayoutInflater().inflate(resource, content, false).findViewById(id);
        list.setAdapter(new Rows());
        content.addView(list, WINDOW, WINDOW);
        layout(list);
        return list;
    }

    private static void layout(final View list) {
        final int spec = View.MeasureSpec.makeMeasureSpec(WINDOW, View.MeasureSpec.EXACTLY);
        list.measure(spec, spec);
        list.layout(0, 0, WINDOW, WINDOW);
    }

    private static int offset(final ListView<?> list, final boolean vertical) {
        final View row = list.getChildAt(0);
        return list.getPositionForView(row) * ROW - (vertical ? row.getTop() : row.getLeft());
    }

    private static boolean send(
            final View view,
            final int source,
            final int axis,
            final float amount,
            final int device,
            final int modifiers) {
        final MotionEvent.PointerProperties pointer = new MotionEvent.PointerProperties();
        pointer.id = 0;
        pointer.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        final MotionEvent.PointerCoords coordinates = new MotionEvent.PointerCoords();
        coordinates.x = 12;
        coordinates.y = 12;
        coordinates.setAxisValue(axis, amount);
        final long now = SystemClock.uptimeMillis();
        final MotionEvent event =
                MotionEvent.obtain(
                        now,
                        now,
                        MotionEvent.ACTION_SCROLL,
                        1,
                        new MotionEvent.PointerProperties[] {pointer},
                        new MotionEvent.PointerCoords[] {coordinates},
                        modifiers,
                        0,
                        1f,
                        1f,
                        device,
                        0,
                        source,
                        0);
        try {
            return view.dispatchGenericMotionEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static final class Rows extends BaseAdapter {
        @Override
        public int getCount() {
            return 200;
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
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            final View row = reusable == null ? new View(parent.getContext()) : reusable;
            row.setLayoutParams(new ViewGroup.LayoutParams(ROW, ROW));
            return row;
        }
    }
}
