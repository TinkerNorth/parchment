// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class ChildTouchHitTest {
    private static final int VIEWPORT_SIZE = 300;
    private static final int ROW_HEIGHT = 100;
    private static final int ITEM_COUNT = 6;
    private static final long TAP_UP_DELAY_MS = 16L;

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @Test
    public void invisibleAndGoneChildren_areSkippedInFavorOfVisibleSiblingBeneath() {
        final RecordingClickListener clicks = new RecordingClickListener();
        final DirectHostHarness harness = createDirectHarness(clicks);
        final View bottomVisible = addChild(harness.mHost, 0, 0, 100, 100);
        final View middleInvisible = addChild(harness.mHost, 0, 0, 100, 100);
        final View topGone = addChild(harness.mHost, 0, 0, 100, 100);
        middleInvisible.setVisibility(View.INVISIBLE);
        topGone.setVisibility(View.GONE);

        tapDirectListener(harness.mListener, 50f, 50f);

        assertThat(clicks.mClickedViews).containsExactly(bottomVisible);
    }

    @Test
    public void zeroWidthOrZeroHeightChild_isSkippedInFavorOfVisibleSiblingBeneath() {
        final RecordingClickListener clicks = new RecordingClickListener();
        final DirectHostHarness harness = createDirectHarness(clicks);
        final View bottomVisible = addChild(harness.mHost, 0, 0, 100, 100);
        addChild(harness.mHost, 50, 50, 50, 50);
        addChild(harness.mHost, 0, 0, 100, 0);

        tapDirectListener(harness.mListener, 50f, 50f);
        tapDirectListener(harness.mListener, 50f, 0f);

        assertThat(clicks.mClickedViews).containsExactly(bottomVisible, bottomVisible);
    }

    @Test
    public void translatedChild_isHitAtVisualBoundsAndNotAtOriginalLayoutBounds() {
        final RowsAdapter adapter = new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, ROW_HEIGHT);
        final ListView<RowsAdapter> listView = mountListView(adapter);
        final RecordingItemClicks clicks = new RecordingItemClicks();
        listView.setOnItemClickListener(clicks);

        final View row1 = viewAtPosition(listView, 1);
        row1.setTranslationX(40f);
        row1.setTranslationY(-100f);

        tapViewGroup(listView, 150f, 50f);
        tapViewGroup(listView, 20f, 50f);
        tapViewGroup(listView, 150f, 150f);

        assertThat(clicks.mPositions).containsExactly(1, 0);
    }

    @Test
    public void scaledAndRotatedChildAroundPivot_invertsTransformExactly() {
        final RecordingClickListener clicks = new RecordingClickListener();
        final DirectHostHarness harness = createDirectHarness(clicks);
        final View child = addChild(harness.mHost, 100, 100, 200, 200);
        child.setPivotX(50f);
        child.setPivotY(50f);
        child.setScaleX(0.5f);
        child.setScaleY(2.0f);
        child.setRotation(90f);

        tapDirectListener(harness.mListener, 70f, 150f);
        assertThat(clicks.mClickedViews).containsExactly(child);
        tapDirectListener(harness.mListener, 240f, 150f);
        assertThat(clicks.mClickedViews).containsExactly(child, child);
        tapDirectListener(harness.mListener, 150f, 110f);
        assertThat(clicks.mClickedViews).containsExactly(child, child);
        tapDirectListener(harness.mListener, 150f, 190f);
        assertThat(clicks.mClickedViews).containsExactly(child, child);
    }

    @Test
    public void singularTransformMatrix_scaleZero_isSafelySkippedWithoutThrowing() {
        final RecordingClickListener clicks = new RecordingClickListener();
        final DirectHostHarness harness = createDirectHarness(clicks);
        final View bottomVisible = addChild(harness.mHost, 0, 0, 100, 100);
        final View collapsedTop = addChild(harness.mHost, 0, 0, 100, 100);
        collapsedTop.setScaleX(0f);

        tapDirectListener(harness.mListener, 50f, 50f);

        assertThat(clicks.mClickedViews).containsExactly(bottomVisible);
    }

    @Test
    public void nonZeroHostScrollAndHalfOpenBounds_mapToExactChildWithoutTrailingEdgeHit() {
        final RecordingClickListener clicks = new RecordingClickListener();
        final DirectHostHarness harness = createDirectHarness(clicks);
        final View firstChild = addChild(harness.mHost, 20, 30, 120, 130);
        harness.mHost.scrollTo(20, 30);

        tapDirectListener(harness.mListener, 0f, 0f);
        tapDirectListener(harness.mListener, 99.5f, 99.5f);
        tapDirectListener(harness.mListener, 100f, 50f);
        tapDirectListener(harness.mListener, 50f, 100f);

        assertThat(clicks.mClickedViews).containsExactly(firstChild, firstChild);

        final View secondChild = addChild(harness.mHost, 120, 30, 220, 130);
        tapDirectListener(harness.mListener, 100f, 50f);

        assertThat(clicks.mClickedViews).containsExactly(firstChild, firstChild, secondChild);
    }

    @Test
    public void customChildDrawingOrder_hitsFrontmostDrawnTransformedChildFirst() {
        final ReversedDrawingOrderListView listView = new ReversedDrawingOrderListView(mActivity);
        mRoot.removeAllViews();
        mRoot.addView(listView, VIEWPORT_SIZE, VIEWPORT_SIZE);
        final RowsAdapter adapter = new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, ROW_HEIGHT);
        listView.setAdapter(adapter);
        measureAndLayout(listView, VIEWPORT_SIZE, VIEWPORT_SIZE);
        advanceMillis(32L);
        final RecordingItemClicks clicks = new RecordingItemClicks();
        listView.setOnItemClickListener(clicks);

        final View row0 = viewAtPosition(listView, 0);
        final View row1 = viewAtPosition(listView, 1);
        assertThat(row0.getTop()).isEqualTo(0);
        assertThat(row0.getBottom()).isEqualTo(ROW_HEIGHT);
        assertThat(row1.getTop()).isEqualTo(ROW_HEIGHT);
        assertThat(row1.getBottom()).isEqualTo(ROW_HEIGHT * 2);
        row0.setTranslationY(100f);

        tapViewGroup(listView, 150f, 150f);

        assertThat(clicks.mPositions).containsExactly(0);
    }

    @Test
    public void disabledTransformedChild_blocksClickThroughUntilHidden() {
        final RowsAdapter adapter = new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, ROW_HEIGHT);
        final ListView<RowsAdapter> listView = mountListView(adapter);
        final RecordingItemClicks clicks = new RecordingItemClicks();
        listView.setOnItemClickListener(clicks);

        final View row1 = viewAtPosition(listView, 1);
        row1.setTranslationY(-100f);
        row1.setEnabled(false);

        tapViewGroup(listView, 150f, 50f);
        assertThat(clicks.mPositions).isEmpty();

        row1.setVisibility(View.INVISIBLE);
        tapViewGroup(listView, 150f, 50f);
        assertThat(clicks.mPositions).containsExactly(0);
    }

    private DirectHostHarness createDirectHarness(final RecordingClickListener clicks) {
        mRoot.removeAllViews();
        final FrameLayout host = new FrameLayout(mActivity);
        mRoot.addView(host, VIEWPORT_SIZE, VIEWPORT_SIZE);
        measureAndLayout(host, VIEWPORT_SIZE, VIEWPORT_SIZE);
        final ChildTouchGestureListener listener =
                new ChildTouchGestureListener(
                        host,
                        new NoOpFrameScheduler(),
                        false,
                        true,
                        clicks,
                        null,
                        new NoOpLayoutManagerBridge(),
                        ViewConfiguration.get(mActivity),
                        new ScrollListenerDispatcher());
        return new DirectHostHarness(host, listener);
    }

    private View addChild(
            final FrameLayout host,
            final int left,
            final int top,
            final int right,
            final int bottom) {
        final View child = new View(mActivity);
        host.addView(child);
        final int widthSpec =
                View.MeasureSpec.makeMeasureSpec(right - left, View.MeasureSpec.EXACTLY);
        final int heightSpec =
                View.MeasureSpec.makeMeasureSpec(bottom - top, View.MeasureSpec.EXACTLY);
        child.measure(widthSpec, heightSpec);
        child.layout(left, top, right, bottom);
        return child;
    }

    @SuppressWarnings("unchecked") // Test helper inflating typed Parchment ListView layout.
    private ListView<RowsAdapter> mountListView(final RowsAdapter adapter) {
        mRoot.removeAllViews();
        final View inflated =
                mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.surface_vertical_list_view, mRoot, false);
        final ListView<RowsAdapter> listView =
                (ListView<RowsAdapter>) inflated.findViewById(R.id.surface_vertical_list_view);
        mRoot.addView(listView, VIEWPORT_SIZE, VIEWPORT_SIZE);
        listView.setAdapter(adapter);
        measureAndLayout(listView, VIEWPORT_SIZE, VIEWPORT_SIZE);
        advanceMillis(32L);
        return listView;
    }

    private static void measureAndLayout(final View view, final int width, final int height) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, width, height);
    }

    private static View viewAtPosition(final AbstractAdapterView<?, ?> view, final int position) {
        final int count = view.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = view.getChildAt(index);
            if (view.getPositionForView(child) == position) {
                return child;
            }
        }
        return null;
    }

    private static void tapDirectListener(
            final ChildTouchGestureListener listener, final float x, final float y) {
        final long now = SystemClock.uptimeMillis();
        final MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        final MotionEvent up =
                MotionEvent.obtain(now, now + TAP_UP_DELAY_MS, MotionEvent.ACTION_UP, x, y, 0);
        try {
            listener.onDown(down);
            listener.onSingleTapUp(up);
            listener.onUp();
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    private static void tapViewGroup(final View host, final float x, final float y) {
        final long downTime = SystemClock.uptimeMillis();
        final MotionEvent down =
                MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0);
        try {
            host.dispatchTouchEvent(down);
        } finally {
            down.recycle();
        }
        advanceMillis(TAP_UP_DELAY_MS);
        final MotionEvent up =
                MotionEvent.obtain(
                        downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0);
        try {
            host.dispatchTouchEvent(up);
        } finally {
            up.recycle();
        }
    }

    private static void advanceMillis(final long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    private static final class DirectHostHarness {
        private final FrameLayout mHost;
        private final ChildTouchGestureListener mListener;

        private DirectHostHarness(
                final FrameLayout host, final ChildTouchGestureListener listener) {
            mHost = host;
            mListener = listener;
        }
    }

    private static final class RecordingClickListener implements View.OnClickListener {
        private final List<View> mClickedViews = new ArrayList<>();

        @Override
        public void onClick(final View view) {
            mClickedViews.add(view);
        }
    }

    private static final class RecordingItemClicks implements AdapterView.OnItemClickListener {
        private final List<Integer> mPositions = new ArrayList<>();

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mPositions.add(position);
        }
    }

    private static final class NoOpFrameScheduler implements AnimationFrameScheduler {
        @Override
        public void requestAnimationFrame() {}
    }

    private static final class NoOpLayoutManagerBridge extends LayoutManagerBridge {
        private NoOpLayoutManagerBridge() {
            super(null);
        }

        @Override
        public void setAnimationStoppedListener(final AnimationStoppedListener listener) {}

        @Override
        public int onSingleTapUp(final ViewGroup parent, final View view) {
            return 0;
        }

        @Override
        public int snapTo(final ViewGroup parent) {
            return 0;
        }

        @Override
        public boolean snapsToItem() {
            return false;
        }
    }

    private static final class ReversedDrawingOrderListView
            extends AbstractAdapterView<RowsAdapter, View> {
        private ReversedDrawingOrderListView(final Context context) {
            super(context);
            setChildrenDrawingOrderEnabled(true);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final android.util.AttributeSet attributeSet) {
            final LayoutManagerAttributes attributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            true,
                            0,
                            false,
                            false,
                            true);
            final AdapterViewManager manager = new AdapterViewManager();
            final ListLayoutManager layoutManager =
                    new ListLayoutManager(this, this, manager, attributes);
            return createAdapterViewInitializer(
                    context, false, manager, layoutManager, true, null, CellDivider.INTRINSIC_SIZE);
        }

        @Override
        protected int getChildDrawingOrder(final int childCount, final int drawingPosition) {
            return childCount - 1 - drawingPosition;
        }
    }

    private static final class RowsAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        private RowsAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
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
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View row = convertView != null ? convertView : new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            row.setEnabled(true);
            row.setVisibility(View.VISIBLE);
            row.setTranslationX(0f);
            row.setTranslationY(0f);
            return row;
        }
    }
}
