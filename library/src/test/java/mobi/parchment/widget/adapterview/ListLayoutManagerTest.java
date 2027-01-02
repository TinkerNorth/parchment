// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.os.Parcelable;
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
public class ListLayoutManagerTest {

    public static final int VIEW_GROUP_SIZE = 299;
    public static final int VIEW_SIZE = 100;
    public static final int CELL_SPACING = 10;
    final MyViewGroup mViewGroup = new MyViewGroup(ApplicationProvider.getApplicationContext());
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
    public void layout_addsViewsToAdapterViewHandler() {
        assertThat(mViewGroup.mViews.size()).isEqualTo(0);
        mTestAdapter.setAdapterSize(1);
        doLayout(new Animation());
        assertThat(mViewGroup.mViews.size()).isEqualTo(1);
    }

    @Test
    public void layout_shouldMeasureTheChildViews() {
        mTestAdapter.setAdapterSize(1);
        doLayout(new Animation());
        assertThat(mViewGroup.mViews.get(0).getMeasuredWidth()).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void layout_shouldOnlyAddViewsThatCanBeVisible() {
        mTestAdapter.setAdapterSize(4);
        doLayout(new Animation());
        assertThat(mViewGroup.mViews.size()).isEqualTo(3);
    }

    @Test
    public void layout_shouldLayoutTheChildViews() {
        mTestAdapter.setAdapterSize(4);
        doLayout(new Animation());
        final View firstView = mViewGroup.mViews.get(0);
        final View secondView = mViewGroup.mViews.get(1);
        assertThat(firstView.getLeft()).isEqualTo(0);
        assertThat(firstView.getRight()).isEqualTo(VIEW_SIZE);
        assertThat(secondView.getLeft()).isEqualTo(VIEW_SIZE + CELL_SPACING);
        assertThat(secondView.getRight()).isEqualTo(VIEW_SIZE + CELL_SPACING + VIEW_SIZE);
    }

    @Test
    public void layout_shouldDisplaceBasedOnTheAnimation() {
        mTestAdapter.setAdapterSize(5);
        final Animation animation = new Animation();

        animation.newAnimation();
        doLayout(animation);

        animation.newAnimation();
        animation.setDisplacement(-20);
        doLayout(animation);

        final View firstView = mViewGroup.forPosition(0);
        assertThat(firstView.getLeft()).isEqualTo(-20);
    }

    @Test
    public void layout_shouldStartFirstViewInRightPlace_afterAdapterIsCleared() {
        mTestAdapter.setAdapterSize(2);
        doLayout();
        mTestAdapter.setAdapterSize(0);
        doLayout();
        mTestAdapter.setAdapterSize(1);
        doLayout();

        final View firstView = mViewGroup.forPosition(0);
        assertThat(firstView.getLeft()).isEqualTo(0);
    }

    @Test
    public void layouts_removedFromViewGroupAfterAdapterClear() {
        final Animation animation = new Animation();

        mTestAdapter.setAdapterSize(4);
        animation.newAnimation();
        doLayout(animation);

        mTestAdapter.setAdapterSize(0);
        animation.newAnimation();
        doLayout(animation);

        assertThat(mViewGroup.mViews).isEmpty();
    }

    @Test
    public void layouts_removedFromViewGroupAfterAdapterSizeChange() {
        final Animation animation = new Animation();

        mTestAdapter.setAdapterSize(4);
        animation.newAnimation();
        doLayout(animation);

        mTestAdapter.setAdapterSize(3);
        animation.newAnimation();
        doLayout(animation);

        assertThat(mViewGroup.mViews.size()).isEqualTo(3);
    }

    @Test
    public void layout_shouldStartFirstViewInRightPlace_afterDisplacing_andAdapterIsCleared() {
        final Animation animation = new Animation();
        mTestAdapter.setAdapterSize(4);

        animation.newAnimation();
        doLayout(animation);

        final int displacement = -20;
        animation.newAnimation();
        animation.setDisplacement(displacement);
        doLayout(animation);

        mTestAdapter.setAdapterSize(0);
        animation.newAnimation();
        doLayout(animation);

        mTestAdapter.setAdapterSize(1);
        animation.newAnimation();
        doLayout(animation);

        View firstView = mViewGroup.forPosition(0);
        assertThat(firstView.getLeft()).isEqualTo(0);
    }

    @Test
    public void onRestoreInstanceState_resumesFromTheSavedScrollPosition() {
        mTestAdapter.setAdapterSize(10);
        final Animation animation = new Animation();
        animation.newAnimation();
        doLayout(animation);
        animation.newAnimation();
        animation.setDisplacement(-120);
        doLayout(animation);
        final Parcelable state =
                listLayoutManager.onSaveInstanceState(View.BaseSavedState.EMPTY_STATE);

        final MyViewGroup restoredViewGroup =
                new MyViewGroup(ApplicationProvider.getApplicationContext());
        final AdapterViewManager restoredAdapterViewManager = new AdapterViewManager();
        restoredAdapterViewManager.setAdapter(mTestAdapter);
        final ListLayoutManager restoredLayoutManager =
                new ListLayoutManager(
                        restoredViewGroup, null, restoredAdapterViewManager, attributes);
        restoredLayoutManager.onRestoreInstanceState(state);
        final int measureSpec =
                View.MeasureSpec.makeMeasureSpec(VIEW_GROUP_SIZE, View.MeasureSpec.EXACTLY);
        restoredViewGroup.measure(measureSpec, measureSpec);
        restoredViewGroup.layout(0, 0, VIEW_GROUP_SIZE, VIEW_GROUP_SIZE);
        restoredLayoutManager.layout(
                restoredViewGroup, new Animation(), 0, 0, VIEW_GROUP_SIZE, VIEW_GROUP_SIZE);

        assertThat(mViewGroup.forPosition(0).getLeft()).isLessThan(0);
        assertThat(restoredViewGroup.mViews.size()).isEqualTo(mViewGroup.mViews.size());
        assertThat(restoredViewGroup.forPosition(0).getLeft())
                .isEqualTo(mViewGroup.forPosition(0).getLeft());
    }

    @Test
    public void onRestoreInstanceState_ignoresForeignState() {
        mTestAdapter.setAdapterSize(3);
        doLayout();
        listLayoutManager.onRestoreInstanceState(View.BaseSavedState.EMPTY_STATE);
        doLayout();

        assertThat(mViewGroup.forPosition(0).getLeft()).isEqualTo(0);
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
