// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.core.view.ViewCompat;
import androidx.core.widget.NestedScrollView;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.ChildTouchGestureListener;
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
        final RowsView list = new RowsView(activity);
        activity.setContentView(parent);
        parent.addView(list, new FrameLayout.LayoutParams(300, 300));
        list.setAdapter(new Rows());
        final int size = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        list.measure(size, size);
        list.layout(0, 0, 300, 300);
        shadowOf(Looper.getMainLooper()).idle();
        AndroidXNestedFling.install(list);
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

    private static final class Parent extends NestedScrollView {
        private int mStarts;
        private int mStops;
        private int mAxis;
        private int mPre;
        private int mPost;

        private Parent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int axes, final int type) {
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
            final boolean vertical = mAxis == View.SCROLL_AXIS_VERTICAL;
            assertThat(vertical ? dx : dy).isZero();
            mPre += vertical ? dy : dx;
            consumed[vertical ? 1 : 0] = (vertical ? dy : dx) / 2;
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
            final boolean vertical = mAxis == View.SCROLL_AXIS_VERTICAL;
            assertThat(vertical ? dx : dy).isZero();
            assertThat(vertical ? ux : uy).isZero();
            mPost += vertical ? dy + uy : dx + ux;
            consumed[vertical ? 1 : 0] += vertical ? uy : ux;
        }

        @Override
        public void onStopNestedScroll(final View target, final int type) {
            assertThat(type).isEqualTo(ViewCompat.TYPE_NON_TOUCH);
            mStops++;
            super.onStopNestedScroll(target, type);
        }
    }

    private static final class RowsView extends ListView<BaseAdapter> {
        private ChildTouchGestureListener mController;

        private RowsView(final Context context) {
            super(context);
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
}
