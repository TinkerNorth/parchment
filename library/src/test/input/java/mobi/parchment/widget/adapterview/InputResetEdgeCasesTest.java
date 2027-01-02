// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class InputResetEdgeCasesTest {
    private static final int ROW_H = 100;
    private static final int VIEWPORT = 300;
    private static final int LANE = 100;

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class);
        mActivity = mController.setup().visible().windowFocusChanged(true).get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void notifyDataSetChangedResetsHeldJoystickStickRepeatAndSubpixelFraction() {
        final TouchModeListView list = new TouchModeListView(mActivity);
        final FocusRowsAdapter adapter = new FocusRowsAdapter(20, ROW_H, true);
        list.setAdapter(adapter);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, VIEWPORT, VIEWPORT);
        assertThat(rowAt(list, 0).requestFocus()).isTrue();

        final float subpx = -0.4f / verticalFactor();
        engageStickAndAccumulateSubpixel(list, subpx);
        final int offsetBefore = scrollOffset(list, ROW_H);

        adapter.notifyDataSetChanged();
        relayout(list, VIEWPORT, VIEWPORT);

        assertStickResetAndIdle(list);
        assertThat(padScroll(list, subpx)).isTrue();
        assertThat(scrollOffset(list, ROW_H)).isEqualTo(offsetBefore);

        final int posBefore = list.getPositionForView(list.findFocus());
        assertThat(stickY(list, 0.85f, 2000L)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(posBefore + 1);
    }

    @Test
    public void gridReflowResetsHeldJoystickStickRepeatAndSubpixelFraction() {
        final GridView<FocusRowsAdapter> grid = new GridView<>(mActivity);
        grid.setMinLaneSize(LANE);
        grid.setAdapter(new FocusRowsAdapter(30, LANE, true));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, grid, LANE * 2, LANE * 3);
        assertThat(rowAt(grid, 0).requestFocus()).isTrue();

        final float subpx = -0.4f / verticalFactor();
        engageStickAndAccumulateSubpixel(grid, subpx);

        // Resizing from 2 lanes (200px) to 3 lanes (300px) triggers adaptive grid reflow.
        relayout(grid, LANE * 3, LANE * 3);

        assertStickResetAndIdle(grid);
        final int topBefore = grid.getChildAt(0).getTop();
        assertThat(padScroll(grid, subpx)).isTrue();
        assertThat(grid.getChildAt(0).getTop()).isEqualTo(topBefore);

        final int posBefore = grid.getPositionForView(grid.findFocus());
        assertThat(stickY(grid, 0.85f, 2000L)).isTrue();
        assertThat(grid.getPositionForView(grid.findFocus())).isGreaterThan(posBefore);
    }

    @Test
    public void touchActionDownInTouchModeResetsHeldConfirmKeyWithoutFocusChange() {
        final TouchModeListView list = new TouchModeListView(mActivity);
        list.mForceTouchMode = true;
        list.setAdapter(new FocusRowsAdapter(6, ROW_H, true));
        final List<Integer> clicks = new ArrayList<>();
        final List<Integer> longClicks = new ArrayList<>();
        list.setOnItemClickListener((p, v, pos, id) -> clicks.add(pos));
        list.setOnItemLongClickListener((p, v, pos, id) -> longClicks.add(pos));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, VIEWPORT, VIEWPORT);

        final View row1 = rowAt(list, 1);
        assertThat(row1.requestFocus()).isTrue();
        assertThat(list.isInTouchMode()).isTrue();

        final int center = KeyEvent.KEYCODE_DPAD_CENTER;
        assertThat(key(list, 1000L, 1000L, KeyEvent.ACTION_DOWN, center)).isTrue();
        assertThat(row1.isPressed()).isTrue();

        // Touch ACTION_DOWN while already in touch mode keeps focus on row1 and resets confirm key.
        assertThat(touch(list, 1010L, 1010L, MotionEvent.ACTION_DOWN)).isTrue();
        assertThat(list.findFocus()).isSameAs(row1);
        assertThat(row1.isPressed()).isFalse();
        touch(list, 1010L, 1020L, MotionEvent.ACTION_CANCEL);

        // Stale long-press repeat and ACTION_UP from the interrupted confirm key must not fire.
        final int lpFlag = KeyEvent.FLAG_LONG_PRESS;
        final KeyEvent lp =
                new KeyEvent(1000L, 1500L, KeyEvent.ACTION_DOWN, center, 1, 0, -1, 0, lpFlag);
        assertThat(list.dispatchKeyEvent(lp)).isFalse();
        assertThat(key(list, 1000L, 1550L, KeyEvent.ACTION_UP, center)).isFalse();
        assertThat(clicks).isEmpty();
        assertThat(longClicks).isEmpty();

        // Fresh confirm key press still clicks normally.
        assertThat(key(list, 2000L, 2000L, KeyEvent.ACTION_DOWN, center)).isTrue();
        assertThat(key(list, 2000L, 2020L, KeyEvent.ACTION_UP, center)).isTrue();
        assertThat(clicks).containsExactly(1);

        // Host-focused non-focusable rows in touch mode also clear confirm state on ACTION_DOWN.
        final TouchModeListView host = new TouchModeListView(mActivity);
        host.mForceTouchMode = true;
        host.setFocusableInTouchMode(true);
        host.setAdapter(new FocusRowsAdapter(5, ROW_H, false));
        final List<Integer> hostClicks = new ArrayList<>();
        host.setOnItemClickListener((p, v, pos, id) -> hostClicks.add(pos));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, host, VIEWPORT, VIEWPORT);
        assertThat(host.requestFocus()).isTrue();
        host.setSelection(1);

        final View selected = rowAt(host, 1);
        final int btnA = KeyEvent.KEYCODE_BUTTON_A;
        assertThat(key(host, 3000L, 3000L, KeyEvent.ACTION_DOWN, btnA)).isTrue();
        assertThat(selected.isPressed()).isTrue();
        touch(host, 3010L, 3010L, MotionEvent.ACTION_DOWN);
        assertThat(selected.isPressed()).isFalse();
        touch(host, 3010L, 3020L, MotionEvent.ACTION_CANCEL);
        assertThat(key(host, 3000L, 3050L, KeyEvent.ACTION_UP, btnA)).isFalse();
        assertThat(hostClicks).isEmpty();
    }

    @Test
    public void stopScrollClearsSubpixelFractionRemainderWithoutBreakingRotaryOrTrackpadScroll() {
        final TouchModeListView list = new TouchModeListView(mActivity);
        list.setAdapter(new FocusRowsAdapter(30, ROW_H, true));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, VIEWPORT, VIEWPORT);
        ((AbstractAdapterView<?, ?>) list).scrollForInput(-200);

        final float factor = verticalFactor();
        final float fwd = -0.4f / factor;
        final float back = 0.4f / factor;

        final int start = scrollOffset(list, ROW_H);
        assertThat(padScroll(list, fwd) && padScroll(list, fwd)).isTrue();
        assertThat(scrollOffset(list, ROW_H)).isEqualTo(start);
        list.stopScroll();
        assertThat(padScroll(list, fwd)).isTrue();
        assertThat(scrollOffset(list, ROW_H)).isEqualTo(start);

        // Normal subpixel accumulation still crosses 1px after 3x 0.4px = 1.2px.
        assertThat(padScroll(list, fwd) && padScroll(list, fwd)).isTrue();
        assertThat(scrollOffset(list, ROW_H)).isEqualTo(start + 1);

        // Negative remainder cleared by stopScroll().
        final int revStart = scrollOffset(list, ROW_H);
        assertThat(padScroll(list, back) && padScroll(list, back)).isTrue();
        list.stopScroll();
        assertThat(padScroll(list, back)).isTrue();
        assertThat(scrollOffset(list, ROW_H)).isEqualTo(revStart);

        // Rotary remainder cleared by stopScroll(), normal rotary scroll intact.
        final int rotStart = scrollOffset(list, ROW_H);
        assertThat(rotaryScroll(list, fwd) && rotaryScroll(list, fwd)).isTrue();
        list.stopScroll();
        assertThat(rotaryScroll(list, fwd)).isTrue();
        assertThat(scrollOffset(list, ROW_H)).isEqualTo(rotStart);
        assertThat(rotaryScroll(list, -1f)).isTrue();
        assertThat(scrollOffset(list, ROW_H) - rotStart).isEqualTo((int) factor);
    }

    @Test
    public void arbiterClearScrollFractionPreservesJoystickLatchAndDedupeState() {
        final InputModalityArbiter arbiter = new InputModalityArbiter();
        arbiter.onJoystickMove(0f, 1f, 0f, 0.85f, 0f, 0f, 0f, 0f, 1000L);
        arbiter.releaseTape();
        arbiter.recordNavigationOutcome(
                InputModalityArbiter.SOURCE_HAT, InputModalityArbiter.KEY_DPAD_DOWN, 1000L, true);
        arbiter.markStickRepeatScheduled(true);
        arbiter.onScrollAxis(1, 100, 9, 0.8, 1.0f, true);
        arbiter.releaseTape();

        arbiter.clearScrollFraction();

        assertThat(arbiter.stickDirection()).isEqualTo(InputModalityArbiter.KEY_DPAD_DOWN);
        assertThat(arbiter.isStickRepeatScheduled()).isTrue();
        assertThat(arbiter.shouldDedupeDpadKey(InputModalityArbiter.KEY_DPAD_DOWN, 1015L)).isTrue();
        final InputModalityArbiter.EffectTape t = arbiter.onScrollAxis(1, 100, 9, 0.4, 1.0f, true);
        try {
            assertThat(t.size()).isEqualTo(1);
            assertThat(t.op(0)).isEqualTo(InputModalityArbiter.OP_CONSUME_NOOP);
            assertThat(t.arg0(0))
                    .isEqualTo(InputModalityArbiter.CONSUME_REASON_SUBPIXEL_ACCUMULATED);
        } finally {
            arbiter.releaseTape();
        }
    }

    private void engageStickAndAccumulateSubpixel(
            final AbstractAdapterView<?, ?> view, final float subpx) {
        assertThat(stickY(view, 0.85f, 1000L)).isTrue();
        assertThat(view.getPositionForView(view.findFocus())).isGreaterThan(0);
        assertThat(view.mGenericScroll.arbiter().isStickRepeatScheduled()).isTrue();
        assertThat(padScroll(view, subpx) && padScroll(view, subpx)).isTrue();
    }

    private static void assertStickResetAndIdle(final AbstractAdapterView<?, ?> view) {
        assertThat(view.mGenericScroll.arbiter().stickDirection())
                .isEqualTo(InputModalityArbiter.KEY_UNKNOWN);
        assertThat(view.mGenericScroll.arbiter().isStickRepeatScheduled()).isFalse();
        final int posAfter = view.getPositionForView(view.findFocus());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
        assertThat(view.getPositionForView(view.findFocus())).isEqualTo(posAfter);
    }

    private float verticalFactor() {
        return ViewConfiguration.get(mActivity).getScaledVerticalScrollFactor();
    }

    private static void relayout(final View view, final int w, final int h) {
        view.forceLayout();
        ParchmentViewTestFixtures.layoutExactly(view, w, h);
    }

    private static View rowAt(final AbstractAdapterView<?, ?> view, final int pos) {
        final View row = view.sceneLayout().getViewForPosition(pos);
        assertThat(row).isNotNull();
        return row;
    }

    private static int scrollOffset(final AbstractAdapterView<?, ?> view, final int rowHeight) {
        final View first = view.getChildAt(0);
        return view.getPositionForView(first) * rowHeight - first.getTop();
    }

    private static boolean stickY(final View view, final float y, final long time) {
        return ParchmentViewTestFixtures.dispatchJoystickAxis(view, MotionEvent.AXIS_Y, y, time);
    }

    private static boolean padScroll(final View view, final float amount) {
        return GenericScrollInputTest.send(
                view, InputDevice.SOURCE_TOUCHPAD, MotionEvent.AXIS_VSCROLL, amount, 3, 0);
    }

    private static boolean rotaryScroll(final View view, final float amount) {
        return GenericScrollInputTest.send(
                view, InputDevice.SOURCE_ROTARY_ENCODER, MotionEvent.AXIS_SCROLL, amount, 4, 0);
    }

    private static boolean touch(final View view, final long downT, final long t, final int act) {
        return ParchmentViewTestFixtures.dispatchTouch(view, downT, t, act, 50f, 150f);
    }

    private static boolean key(
            final View view, final long downT, final long t, final int act, final int code) {
        return view.dispatchKeyEvent(new KeyEvent(downT, t, act, code, 0));
    }

    private static final class TouchModeListView extends ListView<Adapter> {
        boolean mForceTouchMode;

        TouchModeListView(final Context context) {
            super(context);
            setSnapAlignment(SnapAlignment.START);
        }

        @Override
        public boolean isInTouchMode() {
            return mForceTouchMode || super.isInTouchMode();
        }
    }

    private static final class FocusRowsAdapter extends BaseAdapter {
        private final int mCount;
        private final int mRowHeight;
        private final boolean mFocusable;

        FocusRowsAdapter(final int count, final int rowHeight, final boolean focusable) {
            mCount = count;
            mRowHeight = rowHeight;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View row = convertView != null ? convertView : new View(parent.getContext());
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mRowHeight));
            row.setMinimumHeight(mRowHeight);
            row.setFocusable(mFocusable);
            row.setFocusableInTouchMode(mFocusable);
            return row;
        }
    }
}
