// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.core.view.NestedScrollingParent2;
import androidx.core.view.NestedScrollingParent3;
import androidx.core.view.NestedScrollingParentHelper;
import androidx.core.view.ViewCompat;
import mobi.parchment.widget.adapterview.NestedFlingConnection;
import mobi.parchment.widget.adapterview.NestedTouchConnection;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class AndroidXNestedFlingHorizontalTest {

    @Test
    public void horizontalFlingStartPreScrollScrollAndStopUseXAxis() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final AxisParent3 parent = new AxisParent3(activity, ViewCompat.SCROLL_AXIS_HORIZONTAL);
        final HostListView list = mount(activity, parent);
        final NestedFlingConnection connection = list.mConnection;
        assertThat(connection).isNotNull();

        assertThat(connection.start(View.SCROLL_AXIS_HORIZONTAL)).isTrue();
        assertThat(parent.mLastNonTouchAxes).isEqualTo(ViewCompat.SCROLL_AXIS_HORIZONTAL);

        final int preConsumed = connection.preScroll(40);
        assertThat(preConsumed).isEqualTo(10);
        assertThat(parent.mLastPreDx).isEqualTo(40);
        assertThat(parent.mLastPreDy).isZero();

        final int postConsumed = connection.scroll(30, 20);
        assertThat(postConsumed).isEqualTo(20);
        assertThat(parent.mLastPostDxConsumed).isEqualTo(30);
        assertThat(parent.mLastPostDyConsumed).isZero();
        assertThat(parent.mLastPostDxUnconsumed).isEqualTo(20);
        assertThat(parent.mLastPostDyUnconsumed).isZero();

        connection.stop();
        assertThat(parent.mNonTouchStops).isEqualTo(1);
    }

    @Test
    public void nestedTouchScrollCoversHorizontalAxesNullOffsetNoParentAndFallbackPaths() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final AxisParent3 parent =
                new AxisParent3(
                        activity,
                        ViewCompat.SCROLL_AXIS_HORIZONTAL | ViewCompat.SCROLL_AXIS_VERTICAL);
        final HostListView list = mount(activity, parent);
        final NestedTouchConnection bridge = (NestedTouchConnection) list.mConnection;
        final int[] consumed = new int[2];

        // Enabled nested scrolling without an active nested scrolling parent -> returns false.
        assertThat(list.hasNestedScrollingParent()).isFalse();
        assertThat(bridge.dispatchNestedTouchScroll(5, 0, 10, 0, null, consumed)).isFalse();

        // Start horizontal touch nested scroll.
        assertThat(list.startNestedScroll(View.SCROLL_AXIS_HORIZONTAL)).isTrue();

        // Zero delta with null offsetInWindow returns false without throwing.
        assertThat(bridge.dispatchNestedTouchScroll(0, 0, 0, 0, null, consumed)).isFalse();

        // Horizontal consumed-only and unconsumed-only dispatches with null offsetInWindow.
        assertThat(bridge.dispatchNestedTouchScroll(12, 0, 0, 0, null, consumed)).isTrue();
        assertThat(parent.mLastTouchDxConsumed).isEqualTo(12);
        assertThat(parent.mLastTouchDyConsumed).isZero();

        consumed[0] = 0;
        assertThat(bridge.dispatchNestedTouchScroll(0, 0, 18, 0, null, consumed)).isTrue();
        assertThat(consumed[0]).isEqualTo(18);

        // Vertical consumed-only dispatch while parent accepts vertical axis.
        list.stopNestedScroll();
        assertThat(list.startNestedScroll(View.SCROLL_AXIS_VERTICAL)).isTrue();
        assertThat(bridge.dispatchNestedTouchScroll(0, 14, 0, 0, null, consumed)).isTrue();
        assertThat(parent.mLastTouchDyConsumed).isEqualTo(14);

        // Horizontal-only dispatch when parent only started vertical walks all ancestors
        // (including non-ViewGroup ViewRootImpl) and falls back to platform dispatchNestedScroll.
        consumed[0] = 0;
        consumed[1] = 0;
        assertThat(bridge.dispatchNestedTouchScroll(0, 0, 22, 0, null, consumed)).isTrue();
        assertThat(consumed[0]).isEqualTo(22);

        list.stopNestedScroll();
    }

    @Test
    public void nestedTouchScrollHandlesParent2FallbackAndRejectedDispatch() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final LegacyParent2 parent2 = new LegacyParent2(activity);
        final HostListView list = new HostListView(activity);
        list.setNestedScrollingEnabled(true);
        activity.setContentView(parent2);
        parent2.addView(list, new FrameLayout.LayoutParams(200, 200));
        list.setAdapter(new SimpleRows());
        final int spec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        parent2.measure(spec, spec);
        parent2.layout(0, 0, 200, 200);
        shadowOf(Looper.getMainLooper()).idle();
        AndroidXNestedFling.install(list);

        final NestedTouchConnection bridge = (NestedTouchConnection) list.mConnection;
        assertThat(list.startNestedScroll(View.SCROLL_AXIS_VERTICAL)).isTrue();

        // When platform dispatchNestedScroll returns false (overridden below), consumed stays 0.
        list.mForceDispatchFalse = true;
        final int[] consumed = new int[2];
        assertThat(bridge.dispatchNestedTouchScroll(0, 0, 0, 30, null, consumed)).isFalse();
        assertThat(consumed).containsExactly(0, 0);

        list.mForceDispatchFalse = false;
        assertThat(bridge.dispatchNestedTouchScroll(0, 0, 0, 30, null, consumed)).isTrue();
        assertThat(consumed).containsExactly(0, 30);
        list.stopNestedScroll();
    }

    private static HostListView mount(final Activity activity, final ViewGroup parent) {
        final HostListView list = new HostListView(activity);
        list.setNestedScrollingEnabled(true);
        activity.setContentView(parent);
        parent.addView(list, new FrameLayout.LayoutParams(200, 200));
        list.setAdapter(new SimpleRows());
        final int spec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        parent.measure(spec, spec);
        parent.layout(0, 0, 200, 200);
        shadowOf(Looper.getMainLooper()).idle();
        AndroidXNestedFling.install(list);
        return list;
    }

    private static final class HostListView extends ListView<BaseAdapter> {
        NestedFlingConnection mConnection;
        boolean mForceDispatchFalse;

        HostListView(final Context context) {
            super(context);
        }

        @Override
        public void setNestedFlingConnection(final NestedFlingConnection connection) {
            mConnection = connection;
            super.setNestedFlingConnection(connection);
        }

        @Override
        public boolean dispatchNestedScroll(
                final int dxConsumed,
                final int dyConsumed,
                final int dxUnconsumed,
                final int dyUnconsumed,
                final int[] offsetInWindow) {
            if (mForceDispatchFalse) return false;
            return super.dispatchNestedScroll(
                    dxConsumed, dyConsumed, dxUnconsumed, dyUnconsumed, offsetInWindow);
        }
    }

    private static final class AxisParent3 extends FrameLayout implements NestedScrollingParent3 {
        private final NestedScrollingParentHelper mHelper = new NestedScrollingParentHelper(this);
        private final int mAcceptedAxes;
        int mLastNonTouchAxes;
        int mLastPreDx;
        int mLastPreDy;
        int mLastPostDxConsumed;
        int mLastPostDyConsumed;
        int mLastPostDxUnconsumed;
        int mLastPostDyUnconsumed;
        int mLastTouchDxConsumed;
        int mLastTouchDyConsumed;
        int mNonTouchStops;

        AxisParent3(final Context context, final int acceptedAxes) {
            super(context);
            mAcceptedAxes = acceptedAxes;
        }

        @Override
        public int getNestedScrollAxes() {
            return mHelper.getNestedScrollAxes();
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int axes, final int type) {
            if ((axes & mAcceptedAxes) == 0) return false;
            if (type == ViewCompat.TYPE_NON_TOUCH) mLastNonTouchAxes = axes;
            return true;
        }

        @Override
        public void onNestedScrollAccepted(
                final View child, final View target, final int axes, final int type) {
            mHelper.onNestedScrollAccepted(child, target, axes, type);
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int nestedScrollAxes) {
            return onStartNestedScroll(child, target, nestedScrollAxes, ViewCompat.TYPE_TOUCH);
        }

        @Override
        public void onNestedScrollAccepted(
                final View child, final View target, final int nestedScrollAxes) {
            onNestedScrollAccepted(child, target, nestedScrollAxes, ViewCompat.TYPE_TOUCH);
        }

        @Override
        public void onStopNestedScroll(final View target, final int type) {
            mHelper.onStopNestedScroll(target, type);
            if (type == ViewCompat.TYPE_NON_TOUCH) mNonTouchStops++;
        }

        @Override
        public void onStopNestedScroll(final View child) {
            onStopNestedScroll(child, ViewCompat.TYPE_TOUCH);
        }

        @Override
        public void onNestedPreScroll(
                final View target,
                final int dx,
                final int dy,
                final int[] consumed,
                final int type) {
            mLastPreDx = dx;
            mLastPreDy = dy;
            consumed[0] = dx / 4;
            consumed[1] = dy / 4;
        }

        @Override
        public void onNestedScroll(
                final View target,
                final int dxConsumed,
                final int dyConsumed,
                final int dxUnconsumed,
                final int dyUnconsumed,
                final int type,
                final int[] consumed) {
            if (type == ViewCompat.TYPE_NON_TOUCH) {
                mLastPostDxConsumed = dxConsumed;
                mLastPostDyConsumed = dyConsumed;
                mLastPostDxUnconsumed = dxUnconsumed;
                mLastPostDyUnconsumed = dyUnconsumed;
            } else {
                mLastTouchDxConsumed = dxConsumed;
                mLastTouchDyConsumed = dyConsumed;
            }
            consumed[0] += dxUnconsumed;
            consumed[1] += dyUnconsumed;
        }

        @Override
        public void onNestedScroll(
                final View target,
                final int dxConsumed,
                final int dyConsumed,
                final int dxUnconsumed,
                final int dyUnconsumed,
                final int type) {}
    }

    private static final class LegacyParent2 extends FrameLayout implements NestedScrollingParent2 {
        private final NestedScrollingParentHelper mHelper = new NestedScrollingParentHelper(this);

        LegacyParent2(final Context context) {
            super(context);
        }

        @Override
        public int getNestedScrollAxes() {
            return mHelper.getNestedScrollAxes();
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int axes, final int type) {
            return (axes & ViewCompat.SCROLL_AXIS_VERTICAL) != 0;
        }

        @Override
        public void onNestedScrollAccepted(
                final View child, final View target, final int axes, final int type) {
            mHelper.onNestedScrollAccepted(child, target, axes, type);
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int nestedScrollAxes) {
            return onStartNestedScroll(child, target, nestedScrollAxes, ViewCompat.TYPE_TOUCH);
        }

        @Override
        public void onNestedScrollAccepted(
                final View child, final View target, final int nestedScrollAxes) {
            onNestedScrollAccepted(child, target, nestedScrollAxes, ViewCompat.TYPE_TOUCH);
        }

        @Override
        public void onStopNestedScroll(final View target, final int type) {
            mHelper.onStopNestedScroll(target, type);
        }

        @Override
        public void onStopNestedScroll(final View child) {
            onStopNestedScroll(child, ViewCompat.TYPE_TOUCH);
        }

        @Override
        public void onNestedScroll(
                final View target,
                final int dxConsumed,
                final int dyConsumed,
                final int dxUnconsumed,
                final int dyUnconsumed,
                final int type) {}

        @Override
        public void onNestedPreScroll(
                final View target,
                final int dx,
                final int dy,
                final int[] consumed,
                final int type) {}
    }

    private static final class SimpleRows extends BaseAdapter {
        @Override
        public int getCount() {
            return 10;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) return convertView;
            final View view = new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            return view;
        }
    }
}
