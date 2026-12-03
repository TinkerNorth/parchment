// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.Parcelable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;

@RunWith(RobolectricTestRunner.class)
public final class PairedInputParityTest {
    private static final int SIZE = 300;
    private static final int FOREGROUND_EXTENT = 100;
    private static final int BACKGROUND_EXTENT = 150;
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final ConsumeParent mParent = new ConsumeParent(mActivity);
    private final ParallaxView mStage = new ParallaxView(mActivity);
    private final ListView<Rows> mBack = new ListView<>(mActivity);
    private SettleListView mFront;

    @Before
    public void setUp() {
        final FrameLayout content = mActivity.findViewById(android.R.id.content);
        content.addView(mParent, SIZE, SIZE);
        mParent.addView(mStage, SIZE, SIZE);
        mFront = pager();
        mStage.addView(mBack);
        mStage.addView(mFront);
        mFront.setAdapter(new Rows(FOREGROUND_EXTENT, 0));
        mBack.setAdapter(new Rows(BACKGROUND_EXTENT, 0));
        layout(mParent);
    }

    @Test
    public void pagerFlingReachesTheSameForegroundSnapAndItsPairedArrival() {
        final SettleListView standalone = pager();
        mParent.addView(standalone, SIZE, SIZE);
        standalone.setAdapter(new Rows(FOREGROUND_EXTENT, 0));
        layout(mParent);
        fling(mFront);
        fling(standalone);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertThat(mFront.getGestureListener().getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mFront.getChildCount()).isEqualTo(standalone.getChildCount());
        for (int index = 0; index < standalone.getChildCount(); index++) {
            final View actual = mFront.getChildAt(index);
            final View expected = standalone.getChildAt(index);
            assertThat(mFront.getPositionForView(actual))
                    .isEqualTo(standalone.getPositionForView(expected));
            assertThat(actual.getTop()).isEqualTo(expected.getTop());
            assertThat(actual.getBottom()).isEqualTo(expected.getBottom());
        }
        assertThat(mFront.getLayoutManager().getViewForPosition(1).getTop()).isZero();
        assertThat(mBack.getPositionForView(mBack.getChildAt(0))).isEqualTo(1);
        assertThat(mBack.getChildAt(0).getTop()).isZero();
    }

    @Test
    public void nestedParentOnlyConsumptionLeavesBothPlanesAtTheirCommittedPose() {
        final View foreground = mFront.getLayoutManager().getViewForPosition(0);
        final View background = mBack.getChildAt(0);
        mParent.mConsume = true;
        touch(MotionEvent.ACTION_DOWN, 240);
        touch(MotionEvent.ACTION_MOVE, 160);
        touch(MotionEvent.ACTION_MOVE, 80);
        assertThat(mParent.mConsumed).isPositive();
        assertThat(mFront.getLayoutManager().getViewForPosition(0)).isSameAs(foreground);
        assertThat(foreground.getTop()).isZero();
        assertThat(mBack.getChildAt(0)).isSameAs(background);
        assertThat(background.getTop()).isZero();
        touch(MotionEvent.ACTION_CANCEL, 80);
    }

    @Test
    public void restoringBeforeDataArrivesBindsTheNewOrdinalOfTheSurvivingForegroundAnchor() {
        mFront.setSelection(12);
        layout(mParent);
        final View selected = mFront.getLayoutManager().getViewForPosition(12);
        assertThat(selected.getTop()).isZero();
        assertThat(mBack.getPositionForView(mBack.getChildAt(0))).isEqualTo(12);
        final AbstractAdapterView<?, ?> original = mFront;
        final Parcelable state = original.onSaveInstanceState();
        mStage.removeView(mFront);
        mFront = pager();
        mStage.addView(mFront);
        final AbstractAdapterView<?, ?> restored = mFront;
        restored.onRestoreInstanceState(state);
        layout(mParent);
        assertThat(mBack.getChildCount()).isZero();
        mFront.setAdapter(new Rows(FOREGROUND_EXTENT, -1));
        layout(mParent);
        assertThat(mFront.getSelectedItemId()).isEqualTo(12L);
        assertThat(mFront.getLayoutManager().getViewForPosition(13).getTop()).isZero();
        assertThat(mBack.getPositionForView(mBack.getChildAt(0))).isEqualTo(13);
        assertThat(mBack.getChildAt(0).getTop()).isZero();
    }

    private SettleListView pager() {
        return (SettleListView) View.inflate(mActivity, R.layout.settle_list_view_pager, null);
    }

    private static void layout(final View view) {
        final int exact = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        view.measure(exact, exact);
        view.layout(0, 0, SIZE, SIZE);
    }

    private static void fling(final SettleListView pager) {
        final ChildTouchGestureListener listener = pager.getGestureListener();
        final MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 100f, 240f, 0);
        final MotionEvent up = MotionEvent.obtain(0, 16, MotionEvent.ACTION_MOVE, 100f, 120f, 0);
        try {
            listener.onDown(down);
            listener.onFling(down, up, 0f, -4000f);
            listener.onUp();
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    private void touch(final int action, final int y) {
        final MotionEvent touch = MotionEvent.obtain(0, 16, action, 100f, y, 0);
        try {
            assertThat(mFront.dispatchTouchEvent(touch)).isTrue();
        } finally {
            touch.recycle();
        }
    }

    private static final class ConsumeParent extends FrameLayout {
        private boolean mConsume;
        private int mConsumed;

        ConsumeParent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(final View child, final View target, final int axes) {
            return mConsume && axes == View.SCROLL_AXIS_VERTICAL;
        }

        @Override
        public void onNestedPreScroll(
                final View target, final int dx, final int dy, final int[] consumed) {
            consumed[1] = dy;
            mConsumed += dy;
        }
    }

    private static final class Rows extends BaseAdapter {
        private final int mExtent;
        private final long mFirstId;

        Rows(final int extent, final long firstId) {
            mExtent = extent;
            mFirstId = firstId;
        }

        @Override
        public int getCount() {
            return 30;
        }

        @Override
        public Object getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return mFirstId + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View row = convert == null ? new View(parent.getContext()) : convert;
            row.setLayoutParams(new ViewGroup.LayoutParams(100, mExtent));
            return row;
        }
    }
}
