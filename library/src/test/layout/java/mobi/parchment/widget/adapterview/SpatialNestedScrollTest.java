// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class SpatialNestedScrollTest {
    @Test
    public void ratioProviderCanScrollWhileResolvingASmoothSeek() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        checkNestedScroll(root, new MasonryGridView<>(activity));
        final JustifiedGridView<Photos> justified = new JustifiedGridView<>(activity);
        justified.setTargetRowHeight(120);
        checkNestedScroll(root, justified);
    }

    private static void checkNestedScroll(
            final FrameLayout root, final AbstractAdapterView<Photos, View> grid) {
        root.addView(grid);
        final Photos adapter = new Photos();
        grid.setAdapter(adapter);
        layout(grid);
        adapter.mScroll = grid;
        grid.smoothScrollToPosition(35);
        assertThat(adapter.mConsumed).isEqualTo(120);
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(2);
        // Check the row packed by the callback after jumping away and back.
        grid.scrollToPositionWithOffset(80, 0);
        layout(grid);
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(80);
        grid.scrollToPositionWithOffset(4, 0);
        layout(grid);
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(4);
        assertThat(grid.getLastVisiblePosition()).isEqualTo(7);
        assertThat(grid.getChildAt(0).getLeft()).isZero();
        assertThat(grid.getChildAt(1).getLeft()).isEqualTo(120);
        assertThat(grid.getChildAt(2).getTop()).isEqualTo(120);
        root.removeView(grid);
    }

    private static void layout(final View grid) {
        final int spec = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY);
        grid.measure(spec, spec);
        grid.layout(0, 0, 240, 240);
    }

    private static final class Photos extends IncrementalAdapter implements ItemAspectRatios {
        private AbstractAdapterView<?, ?> mScroll;
        private int mConsumed;

        @Override
        public int getCount() {
            return 100;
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
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return recycled == null ? new View(parent.getContext()) : recycled;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            final AbstractAdapterView<?, ?> grid = mScroll;
            if (grid != null) {
                mScroll = null;
                mConsumed = grid.scrollByPixels(120);
            }
            return 1f;
        }
    }
}
