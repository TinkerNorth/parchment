// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.widget.adapterview.SharedTestAdapters.TestAdapter;
import mobi.parchment.widget.adapterview.SharedTestViews.MyViewGroup;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class ListLayoutPaddingTest {

    public static final int VIEW_GROUP_SIZE = 299;
    public static final int VIEW_SIZE = 100;
    public static final int CELL_SPACING = 10;
    final MyViewGroup mViewGroup = new MyViewGroup(ApplicationProvider.getApplicationContext(), 30);
    final AdapterViewManager adapterViewManager = new AdapterViewManager();
    TestAdapter mTestAdapter;
    LayoutManagerAttributes attributes;
    ListLayoutManager listLayoutManager;

    @Before
    public void setup() {
        attributes =
                new LayoutManagerAttributes(
                        true,
                        true,
                        true,
                        0,
                        SnapPosition.onScreen,
                        false,
                        CELL_SPACING,
                        true,
                        true,
                        false);
        listLayoutManager = new ListLayoutManager(mViewGroup, null, adapterViewManager, attributes);
        mTestAdapter = new TestAdapter(VIEW_SIZE);
        adapterViewManager.setAdapter(mTestAdapter);
        doFirstLayout(VIEW_GROUP_SIZE);
    }

    @Test
    public void paddingRespectedOnFirstDraw() {
        mTestAdapter.setAdapterSize(2);
        doLayout(new Animation());

        final View firstView = mViewGroup.mViews.get(0);
        assertThat(firstView.getLeft()).isEqualTo(30);
    }

    private void doLayout(Animation animation) {
        listLayoutManager.layout(mViewGroup, animation, 0, 0, VIEW_GROUP_SIZE, VIEW_GROUP_SIZE);
    }

    private void doFirstLayout(int viewGroupSize) {
        final int measureSpec =
                View.MeasureSpec.makeMeasureSpec(VIEW_GROUP_SIZE, View.MeasureSpec.EXACTLY);
        mViewGroup.measure(measureSpec, measureSpec);
        mViewGroup.layout(0, 0, viewGroupSize, viewGroupSize);
    }
}
