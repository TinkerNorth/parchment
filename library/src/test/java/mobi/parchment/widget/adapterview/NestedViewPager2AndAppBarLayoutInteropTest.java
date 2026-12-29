// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/**
 * Empirical ecosystem interop tests covering the 3-layer touch-intercept contract ({@code
 * ViewPager2} scoped pre-slop disallow with sub-slop boundary/cross-axis release, outer {@link
 * AbstractAdapterView} child-scroll deferral, and {@code NestedVerticalListTest} vertical
 * non-regression), the zero-dependency {@link NestedTouchConnection} SPI (restoring {@code
 * EdgeEffect} stretch), deferred {@code dispatchNestedFling(..., true)} at natural fling completion
 * (M3 {@code TopAppBar}), and index-0 {@code TYPE_NON_TOUCH} fling ({@code AppBarLayout}
 * expansion).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class NestedViewPager2AndAppBarLayoutInteropTest {
    private static final int WIDTH = 400;
    private static final int HEIGHT = 600;
    private static final int ITEM_EXTENT = 120;

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;
    private int mTouchSlop;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        mTouchSlop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
    }

    @After
    public void tearDown() {
        if (mController != null) {
            mController.destroy();
        }
    }

    @Test
    public void layerCClaimsPreSlopInsideHorizontalPagerAndReleasesSubSlopOnCrossAxisOrBoundary() {
        final RecordingPagerParent pager = new RecordingPagerParent(mActivity, true, false);
        final ListView<AxisAdapter> carousel = inflateHorizontalList();
        carousel.setNestedScrollingEnabled(false);
        carousel.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, false));
        pager.addView(carousel, new FrameLayout.LayoutParams(WIDTH, 200));
        mRoot.addView(pager, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(pager, WIDTH, HEIGHT);

        // At index 0: canScrollHorizontally(+1) is true, canScrollHorizontally(-1) is false.
        assertThat(carousel.canScrollHorizontally(1)).isTrue();
        assertThat(carousel.canScrollHorizontally(-1)).isFalse();

        // 1. ACTION_DOWN inside ViewPager2-like horizontal ancestor claims pre-slop disallow.
        final float subSlop = Math.max(2f, mTouchSlop * 0.6f);
        dispatch(carousel, MotionEvent.ACTION_DOWN, 0L, 200f, 100f);
        assertThat(pager.mDisallowHistory).containsExactly(true);

        // Sub-slop drag RIGHT (dx > 0 -> scrollDir = -1, at start boundary!) must release!
        dispatch(carousel, MotionEvent.ACTION_MOVE, 16L, 200f + subSlop, 100f);
        assertThat(pager.mDisallowHistory).containsExactly(true, false);
        dispatch(carousel, MotionEvent.ACTION_UP, 32L, 200f + subSlop, 100f);

        // 2. Sub-slop VERTICAL (cross-axis) drag must also release to vertical scroll parent.
        pager.mDisallowHistory.clear();
        dispatch(carousel, MotionEvent.ACTION_DOWN, 100L, 200f, 100f);
        assertThat(pager.mDisallowHistory).containsExactly(true);
        dispatch(carousel, MotionEvent.ACTION_MOVE, 116L, 200f, 100f + subSlop);
        assertThat(pager.mDisallowHistory).containsExactly(true, false);
        dispatch(carousel, MotionEvent.ACTION_UP, 132L, 200f, 100f + subSlop);

        // 3. Scrollable horizontal drag LEFT (dx < 0 -> scrollDir = +1) keeps disallow held.
        pager.mDisallowHistory.clear();
        dispatch(carousel, MotionEvent.ACTION_DOWN, 200L, 200f, 100f);
        dispatch(carousel, MotionEvent.ACTION_MOVE, 216L, 200f - subSlop, 100f);
        assertThat(pager.mDisallowHistory).containsExactly(true);
        dispatch(carousel, MotionEvent.ACTION_UP, 232L, 200f - subSlop, 100f);
    }

    @Test
    public void layerCNeverClaimsActionDownInsideVerticalOrNonHorizontalParents() {
        // Regression guard for NestedVerticalListTest / DrawerLayout / SwipeRefreshLayout:
        // vertical ListView with nestedScrollingEnabled=false inside vertical-only parent must NOT
        // claim requestDisallowInterceptTouchEvent(true) on ACTION_DOWN.
        final RecordingPagerParent verticalParent =
                new RecordingPagerParent(mActivity, false, true);
        final ListView<AxisAdapter> verticalChild = new ListView<>(mActivity);
        verticalChild.setNestedScrollingEnabled(false);
        verticalChild.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, true));
        verticalParent.addView(verticalChild, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        mRoot.addView(verticalParent, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(verticalParent, WIDTH, HEIGHT);

        dispatch(verticalChild, MotionEvent.ACTION_DOWN, 0L, 200f, 300f);
        assertThat(verticalParent.mDisallowHistory).isEmpty();
        dispatch(verticalChild, MotionEvent.ACTION_CANCEL, 16L, 200f, 300f);

        // Even a horizontal child inside a DrawerLayout/SwipeRefreshLayout-like parent that
        // reports canScrollHorizontally == false must NOT claim ACTION_DOWN pre-slop disallow.
        final RecordingPagerParent drawerLikeParent =
                new RecordingPagerParent(mActivity, false, false);
        final ListView<AxisAdapter> horizontalChild = inflateHorizontalList();
        horizontalChild.setNestedScrollingEnabled(false);
        horizontalChild.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, false));
        drawerLikeParent.addView(horizontalChild, new FrameLayout.LayoutParams(WIDTH, 200));
        mRoot.addView(drawerLikeParent, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(drawerLikeParent, WIDTH, HEIGHT);

        dispatch(horizontalChild, MotionEvent.ACTION_DOWN, 100L, 20f, 100f);
        assertThat(drawerLikeParent.mDisallowHistory).isEmpty();
        dispatch(horizontalChild, MotionEvent.ACTION_CANCEL, 116L, 20f, 100f);
    }

    @Test
    public void layerBOuterAdapterViewDefersInterceptToScrollableSameAxisInnerCollection() {
        final ListView<NestedListAdapter> outer = new ListView<>(mActivity);
        final ListView<AxisAdapter> inner = new ListView<>(mActivity);
        inner.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, true));
        outer.setAdapter(new NestedListAdapter(mActivity, inner, 8));
        mRoot.addView(outer, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(outer, WIDTH, HEIGHT);
        layoutExact(inner, WIDTH, 300);

        assertThat(inner.canScrollVertically(1)).isTrue();
        final float dragY = mTouchSlop + 30f;
        final MotionEvent down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 100f, 200f, 0);
        final MotionEvent move =
                MotionEvent.obtain(0L, 16L, MotionEvent.ACTION_MOVE, 100f, 200f - dragY, 0);
        try {
            assertThat(outer.onInterceptTouchEvent(down)).isFalse();
            // Dragging upward inside the scrollable inner vertical list: outer must NOT intercept.
            assertThat(outer.onInterceptTouchEvent(move)).isFalse();
        } finally {
            down.recycle();
            move.recycle();
        }
    }

    @Test
    public void nestedTouchConnectionRestoresEdgeEffectStretchWhenParentConsumesZeroPixels() {
        final NestedScrollParent parent = new NestedScrollParent(mActivity);
        final ListView<AxisAdapter> list = new ListView<>(mActivity);
        list.setNestedScrollingEnabled(true);
        list.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, true));
        parent.addView(list, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        mRoot.addView(parent, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(parent, WIDTH, HEIGHT);

        final RecordingEdgeFactory edges1 = new RecordingEdgeFactory(mActivity);
        list.setEdgeEffectFactory(edges1);
        final RecordingNestedConnection conn = new RecordingNestedConnection();
        conn.mParentTouchConsumeY = 0; // Parent accepts session but consumes 0px!
        list.setNestedTouchConnection(conn);

        // Overscroll downward at index 0 -> unconsumed dy < 0, parent consumes 0 -> EdgeEffect
        // pulls cleanly!
        final float drag = mTouchSlop + 80f;
        dispatch(list, MotionEvent.ACTION_DOWN, 0L, 100f, 100f);
        dispatch(list, MotionEvent.ACTION_MOVE, 16L, 100f, 100f + drag);
        assertThat(conn.mTouchScrollCalls).isGreaterThan(0);
        assertThat(edges1.mPullCount).isGreaterThan(0);
        dispatch(list, MotionEvent.ACTION_UP, 32L, 100f, 100f + drag);

        // Now configure parent to consume 100% of unconsumed delta -> EdgeEffect must NOT pull.
        final ListView<AxisAdapter> list2 = new ListView<>(mActivity);
        final RecordingEdgeFactory edges2 = new RecordingEdgeFactory(mActivity);
        list2.setEdgeEffectFactory(edges2);
        list2.setNestedScrollingEnabled(true);
        list2.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, true));
        parent.removeAllViews();
        parent.addView(list2, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(parent, WIDTH, HEIGHT);

        final RecordingNestedConnection consumingConn = new RecordingNestedConnection();
        consumingConn.mConsumeAllUnconsumed = true;
        list2.setNestedTouchConnection(consumingConn);

        dispatch(list2, MotionEvent.ACTION_DOWN, 100L, 100f, 100f);
        dispatch(list2, MotionEvent.ACTION_MOVE, 116L, 100f, 100f + drag);
        assertThat(consumingConn.mTouchScrollCalls).isGreaterThan(0);
        assertThat(edges2.mPullCount).isZero();
        dispatch(list2, MotionEvent.ACTION_UP, 132L, 100f, 100f + drag);
    }

    @Test
    public void indexZeroFlingStartsNonTouchAndDefersDispatchNestedFlingUntilNaturalCompletion() {
        final NestedScrollParent parent = new NestedScrollParent(mActivity);
        final ListView<AxisAdapter> list = new ListView<>(mActivity);
        list.setNestedScrollingEnabled(true);
        list.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, true));
        parent.addView(list, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        mRoot.addView(parent, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(parent, WIDTH, HEIGHT);

        // At index 0, child cannot scroll further downward (direction = -1).
        assertThat(list.canScrollVertically(-1)).isFalse();

        final RecordingNestedConnection conn = new RecordingNestedConnection();
        list.setNestedFlingConnection(conn);
        final NestedDrag nestedDrag = ((AbstractAdapterView<?, ?>) list).nestedDrag();
        nestedDrag.start();

        // Prepare downward fling (velocityY = +2400 -> nested y = -2400, direction = -1).
        // With mFlingConnection != null, must return FLING_SHARED even at index 0 and DEFER
        // dispatchNestedFling(..., true) until natural completeFling().
        final int mode = nestedDrag.prepareFling(0f, 2_400f);
        assertThat(mode).isEqualTo(NestedDrag.FLING_SHARED);
        assertThat(conn.mFlingStarts).isOne();
        assertThat(parent.mNestedFlingCalls).isZero();

        // Natural completion closes TYPE_NON_TOUCH and dispatches deferred
        // post-fling(consumed=true).
        nestedDrag.completeFling();
        assertThat(conn.mFlingStops).isOne();
        assertThat(parent.mNestedFlingCalls).isOne();
        assertThat(parent.mLastFlingConsumed).isTrue();
        assertThat(parent.mLastFlingVelocityY).isEqualTo(-2_400f);

        // Interrupting a fling via stopFling() (e.g., ACTION_DOWN / stopScroll) must NOT fire
        // the deferred dispatchNestedFling.
        parent.mNestedFlingCalls = 0;
        nestedDrag.start();
        assertThat(nestedDrag.prepareFling(0f, 1_800f)).isEqualTo(NestedDrag.FLING_SHARED);
        nestedDrag.stopFling();
        assertThat(conn.mFlingStops).isEqualTo(2);
        assertThat(parent.mNestedFlingCalls).isZero();
    }

    @SuppressWarnings("unchecked")
    private ListView<AxisAdapter> inflateHorizontalList() {
        return (ListView<AxisAdapter>)
                View.inflate(mActivity, R.layout.attribute_parsing_inflated_horizontal, null);
    }

    private static void dispatch(
            final View target, final int action, final long timeMs, final float x, final float y) {
        final MotionEvent event = MotionEvent.obtain(0L, timeMs, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void layoutExact(final View view, final int width, final int height) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, width, height);
    }

    private static final class RecordingEdgeFactory implements CollectionEdgeEffectFactory {
        private final Context mContext;
        int mPullCount;

        RecordingEdgeFactory(final Context context) {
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

    private static final class RecordingPagerParent extends FrameLayout {
        private final boolean mCanScrollH;
        private final boolean mCanScrollV;
        final List<Boolean> mDisallowHistory = new ArrayList<>();

        RecordingPagerParent(
                final Context context, final boolean canScrollH, final boolean canScrollV) {
            super(context);
            mCanScrollH = canScrollH;
            mCanScrollV = canScrollV;
        }

        @Override
        public boolean canScrollHorizontally(final int direction) {
            return mCanScrollH;
        }

        @Override
        public boolean canScrollVertically(final int direction) {
            return mCanScrollV;
        }

        @Override
        public void requestDisallowInterceptTouchEvent(final boolean disallowIntercept) {
            mDisallowHistory.add(disallowIntercept);
            super.requestDisallowInterceptTouchEvent(disallowIntercept);
        }
    }

    private static final class NestedScrollParent extends FrameLayout {
        int mNestedFlingCalls;
        boolean mLastFlingConsumed;
        float mLastFlingVelocityY;

        NestedScrollParent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int nestedScrollAxes) {
            return (nestedScrollAxes & View.SCROLL_AXIS_VERTICAL) != 0;
        }

        @Override
        public boolean onNestedPreFling(
                final View target, final float velocityX, final float velocityY) {
            return false;
        }

        @Override
        public boolean onNestedFling(
                final View target,
                final float velocityX,
                final float velocityY,
                final boolean consumed) {
            mNestedFlingCalls++;
            mLastFlingVelocityY = velocityY;
            mLastFlingConsumed = consumed;
            return true;
        }
    }

    private static final class RecordingNestedConnection
            implements NestedFlingConnection, NestedTouchConnection {
        int mFlingStarts;
        int mFlingStops;
        int mTouchScrollCalls;
        int mParentTouchConsumeY;
        boolean mConsumeAllUnconsumed;

        @Override
        public boolean start(final int axis) {
            mFlingStarts++;
            return true;
        }

        @Override
        public int preScroll(final int distance) {
            return 0;
        }

        @Override
        public int scroll(final int consumed, final int unconsumed) {
            return unconsumed;
        }

        @Override
        public void stop() {
            mFlingStops++;
        }

        @Override
        public boolean dispatchNestedTouchScroll(
                final int dxConsumed,
                final int dyConsumed,
                final int dxUnconsumed,
                final int dyUnconsumed,
                @Nullable final int[] offsetInWindow,
                @NonNull final int[] consumed) {
            mTouchScrollCalls++;
            consumed[0] = 0;
            consumed[1] = mConsumeAllUnconsumed ? dyUnconsumed : mParentTouchConsumeY;
            return true;
        }
    }

    private static final class AxisAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mExtent;
        private final boolean mVertical;

        AxisAdapter(
                final Context context, final int count, final int extent, final boolean vertical) {
            mContext = context;
            mCount = count;
            mExtent = extent;
            mVertical = vertical;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position + 1L;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView row =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(mContext);
            row.setText("Item " + position);
            row.setLayoutParams(
                    mVertical
                            ? new ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, mExtent)
                            : new ViewGroup.LayoutParams(
                                    mExtent, ViewGroup.LayoutParams.MATCH_PARENT));
            return row;
        }
    }

    private static final class NestedListAdapter extends BaseAdapter {
        private final Context mContext;
        private final View mNested;
        private final int mCount;

        NestedListAdapter(final Context context, final View nested, final int count) {
            mContext = context;
            mNested = nested;
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position + 1L;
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
            if (position == 0) {
                mNested.setLayoutParams(
                        new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 300));
                return mNested;
            }
            final TextView row =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(mContext);
            row.setText("Outer " + position);
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 200));
            return row;
        }
    }
}
