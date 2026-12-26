// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.View.MeasureSpec;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class SamePackageRecyclerMethodCompatibilityTest {

    @Test
    public void samePackageSubclassOwningUsesExactItemDimensionsAndRowsPreservesRtlPublicGetView() {
        final Context context = RuntimeEnvironment.getApplication();
        final CollidingGrid grid = new CollidingGrid(context);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        grid.setAdapter(new SimpleRows());

        final int widthSpec = MeasureSpec.makeMeasureSpec(300, MeasureSpec.EXACTLY);
        final int heightSpec = MeasureSpec.makeMeasureSpec(400, MeasureSpec.EXACTLY);
        grid.measure(widthSpec, heightSpec);
        grid.layout(0, 0, 300, 400);

        assertThat(grid.mRecycler.usesExactItemDimensions()).isTrue();
        assertThat(grid.mRecycler.rows()).isEqualTo("client-owned");
        assertThat(grid.mRecycler.mPublicGetViewPositions).isNotEmpty();
        assertThat(grid.getChildCount()).isGreaterThan(0);
    }

    @Test
    public void factoryExactItemDimensionsRecyclerStillMeasuresExactBoundsInRtl() {
        final Context context = RuntimeEnvironment.getApplication();
        final ExactGrid grid = new ExactGrid(context);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        grid.setAdapter(new SimpleRows());

        final int widthSpec = MeasureSpec.makeMeasureSpec(300, MeasureSpec.EXACTLY);
        final int heightSpec = MeasureSpec.makeMeasureSpec(400, MeasureSpec.EXACTLY);
        grid.measure(widthSpec, heightSpec);
        grid.layout(0, 0, 300, 400);

        assertThat(grid.getChildCount()).isGreaterThan(0);
        assertThat(grid.getChildAt(0).getMeasuredWidth()).isEqualTo(150);
        assertThat(grid.getChildAt(0).getMeasuredHeight()).isEqualTo(150);
    }

    private static final class CollidingRecycler extends AdapterViewManager {
        final List<Integer> mPublicGetViewPositions = new ArrayList<Integer>();

        boolean usesExactItemDimensions() {
            return true;
        }

        String rows() {
            return "client-owned";
        }

        @Override
        public View getView(
                final ViewGroup host, final int position, final int width, final int height) {
            mPublicGetViewPositions.add(position);
            return super.getView(host, position, width, height);
        }
    }

    private static final class CollidingGrid extends MasonryGridView<SimpleRows> {
        CollidingRecycler mRecycler;

        CollidingGrid(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            mRecycler = new CollidingRecycler();
            final MasonryLayoutManager manager =
                    new MasonryLayoutManager(this, this, mRecycler, 2, 0);
            return createAdapterViewInitializer(context, false, mRecycler, manager, true, null, 0);
        }
    }

    private static final class ExactGrid extends MasonryGridView<SimpleRows> {
        ExactGrid(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = AdapterViewManager.withExactItemDimensions();
            final MasonryLayoutManager manager =
                    new MasonryLayoutManager(this, this, recycler, 2, 0);
            return createAdapterViewInitializer(context, false, recycler, manager, true, null, 0);
        }
    }

    private static final class SimpleRows extends BaseAdapter implements ItemAspectRatios {
        @Override
        public int getCount() {
            return 12;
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
        public float getItemAspectRatio(final int position) {
            return 1.0f;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(150, 150));
            return view;
        }
    }
}
