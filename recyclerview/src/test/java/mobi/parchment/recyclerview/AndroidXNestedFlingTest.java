// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import androidx.core.view.ViewCompat;
import androidx.core.widget.NestedScrollView;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.ChildTouchGestureListener;
import mobi.parchment.widget.adapterview.CollectionEdgeEffectFactory;
import mobi.parchment.widget.adapterview.NestedFlingConnection;
import mobi.parchment.widget.adapterview.NestedTouchConnection;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class AndroidXNestedFlingTest {
    @Test
    public void aParent3ReceivesTypedAxisMotionUntilTheConnectionIsRemoved() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final Parent parent = new Parent(activity);
        final RowsView list = attach(activity, parent);
        list.mController.onFling(null, null, -9000, -9000);
        list.mController.onUp();
        for (int frame = 0; frame < 12 && parent.mPost == 0; frame++) {
            shadowOf(Looper.getMainLooper()).runOneTask();
        }
        assertThat(parent.mStarts).isOne();
        assertThat(parent.mPre).isPositive();
        assertThat(parent.mPost).isPositive();
        assertThat(parent.mStops).isZero();
        list.setNestedFlingConnection(null);
        assertThat(parent.mStops).isOne();
        final int pre = parent.mPre;
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(parent.mPre).isEqualTo(pre);
    }

    @Test
    public void backwardFlingSharesSignedDistanceAtTheLeadingEdgeAndStopsNaturally() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final Parent parent = new Parent(activity);
        final RowsView list = attach(activity, parent);
        assertThat(list.getFirstVisiblePosition()).isZero();
        final int leadingEdge = list.getChildAt(0).getTop();
        list.smoothScrollToPosition(5);
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS);
        final View first = list.getChildAt(0);
        final int start =
                list.getPositionForView(first) * first.getHeight() + leadingEdge - first.getTop();
        assertThat(start).isPositive();

        list.mController.onFling(null, null, 0, 9000);
        list.mController.onUp();
        shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.SECONDS);

        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(list.getChildAt(0).getTop()).isEqualTo(leadingEdge);
        assertThat(parent.mAxis).isEqualTo(View.SCROLL_AXIS_VERTICAL);
        assertThat(parent.mStarts).isOne();
        assertThat(parent.mPreConsumed).isNegative();
        assertThat(parent.mChildConsumed).isEqualTo(-start);
        assertThat(parent.mRemainder).isNegative();
        assertThat(parent.mPre)
                .isEqualTo(parent.mPreConsumed + parent.mChildConsumed + parent.mRemainder);
        assertThat(parent.mStops).isOne();

        assertNextDownStopsTheNewFling(list, parent);
    }

    private static void assertNextDownStopsTheNewFling(final RowsView list, final Parent parent) {
        final int previousPre = parent.mPre;
        final int previousPost = parent.mPost;
        list.mController.onFling(null, null, 0, -9000);
        list.mController.onUp();
        for (int frame = 0; frame < 12 && parent.mPost == previousPost; frame++) {
            shadowOf(Looper.getMainLooper()).runOneTask();
        }
        assertThat(parent.mStarts).isEqualTo(2);
        assertThat(parent.mAxis).isEqualTo(View.SCROLL_AXIS_VERTICAL);
        assertThat(parent.mPre).isGreaterThan(previousPre);
        assertThat(parent.mPost).isGreaterThan(previousPost);
        assertThat(parent.mStops).isOne();

        final int pre = parent.mPre;
        final int post = parent.mPost;
        parent.mExpectTouch = true;
        dispatchTouch(list, MotionEvent.ACTION_DOWN, 0L, 100f, 100f);
        assertThat(parent.mStops).isEqualTo(2);
        assertThat(parent.mTouchActive).isTrue();
        dispatchTouch(list, MotionEvent.ACTION_CANCEL, 16L, 100f, 100f);
        shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.SECONDS);
        assertThat(parent.mTouchActive).isFalse();
        assertThat(parent.mStarts).isEqualTo(2);
        assertThat(parent.mStops).isEqualTo(2);
        assertThat(parent.mPre).isEqualTo(pre);
        assertThat(parent.mPost).isEqualTo(post);
    }

    @Test
    public void nestedTouchScrollRestoresEdgeEffectStretchWhenParent3ConsumesZeroPixels() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final TouchParent3 parent = new TouchParent3(activity);
        parent.mConsumeMode = TouchParent3.CONSUME_NONE;
        final RowsView list = attachTouch(activity, parent);
        final RecordingEdgeFactory edges = new RecordingEdgeFactory(activity);
        list.setEdgeEffectFactory(edges);

        final float drag = ViewConfiguration.get(activity).getScaledTouchSlop() + 80f;
        dispatchTouch(list, MotionEvent.ACTION_DOWN, 0L, 100f, 100f);
        dispatchTouch(list, MotionEvent.ACTION_MOVE, 16L, 100f, 100f + drag);
        dispatchTouch(list, MotionEvent.ACTION_UP, 32L, 100f, 100f + drag);

        assertThat(parent.mTouchPostCalls).isPositive();
        assertThat(parent.mLastTouchType).isEqualTo(ViewCompat.TYPE_TOUCH);
        assertThat(parent.mTotalUnconsumedY).isNegative();
        assertThat(edges.mPullCount).isPositive();
    }

    @Test
    public void nestedTouchScrollSuppressesEdgeEffectWhenParent3ConsumesAllUnconsumedPixels() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final TouchParent3 parent = new TouchParent3(activity);
        parent.mConsumeMode = TouchParent3.CONSUME_ALL;
        final RowsView list = attachTouch(activity, parent);
        final RecordingEdgeFactory edges = new RecordingEdgeFactory(activity);
        list.setEdgeEffectFactory(edges);

        final float drag = ViewConfiguration.get(activity).getScaledTouchSlop() + 80f;
        dispatchTouch(list, MotionEvent.ACTION_DOWN, 0L, 100f, 100f);
        dispatchTouch(list, MotionEvent.ACTION_MOVE, 16L, 100f, 100f + drag);
        dispatchTouch(list, MotionEvent.ACTION_UP, 32L, 100f, 100f + drag);

        assertThat(parent.mTouchPostCalls).isPositive();
        assertThat(parent.mLastTouchType).isEqualTo(ViewCompat.TYPE_TOUCH);
        assertThat(edges.mPullCount).isZero();
    }

    @Test
    public void nestedTouchScrollPassesResidualToEdgeEffectAndTracksOffsetInWindow() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final TouchParent3 parent = new TouchParent3(activity);
        parent.mConsumeMode = TouchParent3.CONSUME_HALF;
        parent.mWindowShiftOnScrollY = 12;
        final RowsView list = attachTouch(activity, parent);
        final RecordingEdgeFactory edges = new RecordingEdgeFactory(activity);
        list.setEdgeEffectFactory(edges);

        final NestedTouchConnection bridge = (NestedTouchConnection) list.mConnection;
        assertThat(bridge).isNotNull();
        assertThat(list.startNestedScroll(View.SCROLL_AXIS_VERTICAL)).isTrue();
        final int[] offsetInWindow = new int[2];
        final int[] consumed = new int[2];
        assertThat(bridge.dispatchNestedTouchScroll(0, 0, 0, -40, offsetInWindow, consumed))
                .isTrue();
        assertThat(consumed[1]).isEqualTo(-20);
        assertThat(offsetInWindow[1]).isEqualTo(12);
        list.stopNestedScroll();

        // Real drag with partial parent consumption still pulls EdgeEffect for residual pixels.
        parent.mWindowShiftOnScrollY = 0;
        final float drag = ViewConfiguration.get(activity).getScaledTouchSlop() + 80f;
        dispatchTouch(list, MotionEvent.ACTION_DOWN, 100L, 100f, 100f);
        dispatchTouch(list, MotionEvent.ACTION_MOVE, 116L, 100f, 100f + drag);
        dispatchTouch(list, MotionEvent.ACTION_UP, 132L, 100f, 100f + drag);
        assertThat(edges.mPullCount).isPositive();
    }

    @Test
    public void nestedTouchScrollFallsBackToPlatformV1WhenNearestActiveParentIsNotParent3() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final TouchParent3 outerParent3 = new TouchParent3(activity);
        outerParent3.mConsumeMode = TouchParent3.CONSUME_NONE;
        final LegacyV1Parent innerV1 = new LegacyV1Parent(activity);
        final RowsView list = new RowsView(activity);
        list.setNestedScrollingEnabled(true);
        activity.setContentView(outerParent3);
        outerParent3.addView(innerV1, new FrameLayout.LayoutParams(300, 300));
        innerV1.addView(list, new FrameLayout.LayoutParams(300, 300));
        list.setAdapter(new Rows());
        final int size = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        outerParent3.measure(size, size);
        outerParent3.layout(0, 0, 300, 300);
        shadowOf(Looper.getMainLooper()).idle();
        AndroidXNestedFling.install(list);
        final RecordingEdgeFactory edges = new RecordingEdgeFactory(activity);
        list.setEdgeEffectFactory(edges);

        final float drag = ViewConfiguration.get(activity).getScaledTouchSlop() + 80f;
        dispatchTouch(list, MotionEvent.ACTION_DOWN, 0L, 100f, 100f);
        dispatchTouch(list, MotionEvent.ACTION_MOVE, 16L, 100f, 100f + drag);
        dispatchTouch(list, MotionEvent.ACTION_UP, 32L, 100f, 100f + drag);

        // Inner legacy v1 parent accepted the scroll: bridge must dispatch to it (not skip to outer
        // Parent3) and honor legacy v1 all-or-nothing consumption semantics.
        assertThat(innerV1.mScrollCalls).isPositive();
        assertThat(outerParent3.mTouchPostCalls).isZero();
        assertThat(edges.mPullCount).isZero();
    }

    @Test
    public void nestedTouchScrollReturnsFalseForZeroDeltaOrDisabledNestedScrolling() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final TouchParent3 parent = new TouchParent3(activity);
        final RowsView list = attachTouch(activity, parent);
        final NestedTouchConnection bridge = (NestedTouchConnection) list.mConnection;
        assertThat(bridge).isNotNull();

        assertThat(list.startNestedScroll(View.SCROLL_AXIS_VERTICAL)).isTrue();
        final int[] offset = new int[] {7, 9};
        final int[] consumed = new int[2];
        assertThat(bridge.dispatchNestedTouchScroll(0, 0, 0, 0, offset, consumed)).isFalse();
        assertThat(offset).containsExactly(0, 0);
        assertThat(consumed).containsExactly(0, 0);

        list.setNestedScrollingEnabled(false);
        assertThat(bridge.dispatchNestedTouchScroll(0, 0, 0, -25, offset, consumed)).isFalse();
        assertThat(parent.mTouchPostCalls).isZero();
    }

    private static RowsView attachTouch(final Activity activity, final TouchParent3 parent) {
        final RowsView list = new RowsView(activity);
        list.setNestedScrollingEnabled(true);
        activity.setContentView(parent);
        final FrameLayout content = new FrameLayout(activity);
        parent.addView(content);
        content.addView(list, new FrameLayout.LayoutParams(300, 300));
        list.setAdapter(new Rows());
        final int size = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        parent.measure(size, size);
        parent.layout(0, 0, 300, 300);
        shadowOf(Looper.getMainLooper()).idle();
        AndroidXNestedFling.install(list);
        return list;
    }

    private static void dispatchTouch(
            final View target, final int action, final long time, final float x, final float y) {
        final MotionEvent event = MotionEvent.obtain(0L, time, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static RowsView attach(final Activity activity, final Parent parent) {
        final RowsView list = new RowsView(activity);
        activity.setContentView(parent);
        final FrameLayout content = new FrameLayout(activity);
        parent.addView(content);
        content.addView(list, new FrameLayout.LayoutParams(300, 300));
        list.setAdapter(new Rows());
        final int size = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        list.measure(size, size);
        list.layout(0, 0, 300, 300);
        shadowOf(Looper.getMainLooper()).idle();
        AndroidXNestedFling.install(list);
        return list;
    }

    private static final class Parent extends NestedScrollView {
        private boolean mExpectTouch;
        private boolean mTouchActive;
        private int mStarts;
        private int mStops;
        private int mAxis;
        private int mPre;
        private int mPost;
        private int mPreConsumed;
        private int mChildConsumed;
        private int mRemainder;

        private Parent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int axes, final int type) {
            if (mExpectTouch && type == ViewCompat.TYPE_TOUCH) {
                assertThat(mStops).isEqualTo(mStarts);
                mExpectTouch = false;
                mTouchActive = true;
                return true;
            }
            assertThat(type).isEqualTo(ViewCompat.TYPE_NON_TOUCH);
            mAxis = axes;
            mStarts++;
            return true;
        }

        @Override
        public void onNestedPreScroll(
                final View target,
                final int dx,
                final int dy,
                final int[] consumed,
                final int type) {
            assertThat(type).isEqualTo(ViewCompat.TYPE_NON_TOUCH);
            assertThat(mStarts).isEqualTo(mStops + 1);
            final boolean vertical = mAxis == View.SCROLL_AXIS_VERTICAL;
            assertThat(vertical ? dx : dy).isZero();
            mPre += vertical ? dy : dx;
            consumed[vertical ? 1 : 0] = (vertical ? dy : dx) / 2;
            mPreConsumed += consumed[vertical ? 1 : 0];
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
            assertThat(type).isEqualTo(ViewCompat.TYPE_NON_TOUCH);
            assertThat(mStarts).isEqualTo(mStops + 1);
            final boolean vertical = mAxis == View.SCROLL_AXIS_VERTICAL;
            assertThat(vertical ? dx : dy).isZero();
            assertThat(vertical ? ux : uy).isZero();
            mPost += vertical ? dy + uy : dx + ux;
            mChildConsumed += vertical ? dy : dx;
            mRemainder += vertical ? uy : ux;
            consumed[vertical ? 1 : 0] += vertical ? uy : ux;
        }

        @Override
        public void onStopNestedScroll(final View target, final int type) {
            if (mTouchActive && type == ViewCompat.TYPE_TOUCH) {
                mTouchActive = false;
            } else {
                assertThat(type).isEqualTo(ViewCompat.TYPE_NON_TOUCH);
                mStops++;
            }
            super.onStopNestedScroll(target, type);
        }
    }

    private static final class RowsView extends ListView<BaseAdapter> {
        private ChildTouchGestureListener mController;
        private NestedFlingConnection mConnection;

        private RowsView(final Context context) {
            super(context);
        }

        @Override
        public void setNestedFlingConnection(final NestedFlingConnection connection) {
            mConnection = connection;
            super.setNestedFlingConnection(connection);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attrs) {
            final AdapterViewInitializer<View> initializer =
                    super.getAdapterViewInitializer(context, attrs);
            mController = initializer.getChildTouchListener();
            return initializer;
        }
    }

    private static final class Rows extends BaseAdapter {
        @Override
        public int getCount() {
            return 40;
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
        public View getView(final int position, final View convert, final ViewGroup parent) {
            if (convert != null) return convert;
            final View row = new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            return row;
        }
    }

    private static final class TouchParent3 extends NestedScrollView {
        static final int CONSUME_NONE = 0;
        static final int CONSUME_HALF = 1;
        static final int CONSUME_ALL = 2;

        int mConsumeMode;
        int mWindowShiftOnScrollY;
        int mTouchPostCalls;
        int mLastTouchType = -1;
        int mTotalUnconsumedY;

        private TouchParent3(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int axes, final int type) {
            return (axes & ViewCompat.SCROLL_AXIS_VERTICAL) != 0;
        }

        @Override
        public void onNestedPreScroll(
                final View target,
                final int dx,
                final int dy,
                final int[] consumed,
                final int type) {
            // Do not consume in pre-scroll so unconsumed delta reaches post-scroll.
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
            if (type == ViewCompat.TYPE_TOUCH) {
                mTouchPostCalls++;
                mLastTouchType = type;
                mTotalUnconsumedY += dyUnconsumed;
                if (mWindowShiftOnScrollY != 0) {
                    offsetTopAndBottom(mWindowShiftOnScrollY);
                }
                if (mConsumeMode == CONSUME_ALL) {
                    consumed[1] += dyUnconsumed;
                } else if (mConsumeMode == CONSUME_HALF) {
                    consumed[1] += dyUnconsumed / 2;
                }
            }
        }
    }

    private static final class LegacyV1Parent extends FrameLayout {
        int mScrollCalls;

        private LegacyV1Parent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(final View child, final View target, final int axes) {
            return (axes & SCROLL_AXIS_VERTICAL) != 0;
        }

        @Override
        public void onNestedScroll(
                final View target,
                final int dxConsumed,
                final int dyConsumed,
                final int dxUnconsumed,
                final int dyUnconsumed) {
            mScrollCalls++;
        }
    }

    private static final class RecordingEdgeFactory implements CollectionEdgeEffectFactory {
        private final Context mContext;
        int mPullCount;

        private RecordingEdgeFactory(final Context context) {
            mContext = context;
        }

        @Override
        public EdgeEffect createEdgeEffect(final AbstractAdapterView<?, ?> host, final int edge) {
            return new EdgeEffect(mContext) {
                @Override
                public void onPull(final float deltaDistance) {
                    mPullCount++;
                    super.onPull(deltaDistance);
                }

                @Override
                public void onPull(final float deltaDistance, final float displacement) {
                    mPullCount++;
                    super.onPull(deltaDistance, displacement);
                }
            };
        }
    }
}
