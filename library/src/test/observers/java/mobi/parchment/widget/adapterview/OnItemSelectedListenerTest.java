// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.widget.adapterview.SharedTestAdapters.TestAdapter;
import mobi.parchment.widget.adapterview.SharedTestViews.MyViewGroup;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class OnItemSelectedListenerTest {

    public static final int VIEW_GROUP_SIZE = 299;
    public static final int VIEW_SIZE = 10;
    public static final int CELL_SPACING = 10;
    final MyViewGroup mViewGroup = new MyViewGroup(ApplicationProvider.getApplicationContext());
    final AdapterViewManager adapterViewManager = new AdapterViewManager();
    TestAdapter mTestAdapter;
    LayoutManagerAttributes attributes;
    ListLayoutManager listLayoutManager;
    private boolean mWasSelected;

    @Test
    public void setOnItemSelectedTest() {

        attributes =
                new LayoutManagerAttributes(
                        false,
                        true,
                        false,
                        0,
                        SnapPosition.center,
                        false,
                        CELL_SPACING,
                        true,
                        true,
                        false);

        final OnSelectedListener onSelectedListener =
                new OnSelectedListener() {
                    @Override
                    public void onSelected(View view) {
                        mWasSelected = true;
                        assertThat(view).isNotNull();
                        assertThat(view.getTag()).isEqualTo(0);
                    }
                };

        listLayoutManager =
                new ListLayoutManager(
                        mViewGroup, onSelectedListener, adapterViewManager, attributes);
        mTestAdapter = new TestAdapter(VIEW_SIZE);
        mTestAdapter.setAdapterSize(10);
        adapterViewManager.setAdapter(mTestAdapter);
        doFirstLayout(VIEW_GROUP_SIZE);
        doLayout();
        assertThat(mWasSelected).isTrue();
    }

    private void doLayout() {
        doLayout(new Animation());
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
