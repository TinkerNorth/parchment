// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static mobi.parchment.widget.adapterview.ParchmentViewTestFixtures.layoutExactly;
import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.graphics.Rect;
import android.view.View;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import mobi.parchment.widget.adapterview.ParchmentViewTestFixtures.FixedRowsAdapter;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.foldable.FoldHingeBounds;
import mobi.parchment.widget.foldable.HingeSpanPolicy;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class WrappedHingeGridTest {
    private ActivityController<Activity> mController;
    private FrameLayout mHost;
    private GridView<FixedRowsAdapter> mGrid;

    @Before
    public void mount() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        final Activity activity = mController.get();
        mHost = new FrameLayout(activity);
        activity.setContentView(mHost);
        mGrid = new GridView<>(activity, Orientation.vertical, SnapPosition.start);
        mGrid.setFixedLaneCount(4);
        mGrid.setFoldHingeBounds(new FoldHingeBounds(new Rect(480, 0, 520, 400), true, true));
        mGrid.setAdapter(new FixedRowsAdapter(3, MATCH_PARENT, 80, false));
        mHost.addView(mGrid, new FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT));
    }

    @After
    public void unmount() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void threeTilesWrapThroughTheFirstRightLane() {
        layoutExactly(mHost, 1000, 400);
        assertThat(mGrid.getWidth()).isEqualTo(760);
        assertTile(0, 0, 0, 240);
        assertTile(1, 240, 0, 480);
        assertTile(2, 520, 0, 760);
    }

    @Test
    public void leftBannerStartsANewRowBesideTheSingleRightTile() {
        mGrid.setSpanSizeLookup(new PaneSpans());
        layoutExactly(mHost, 1000, 400);
        assertThat(mGrid.getWidth()).isEqualTo(760);
        assertTile(0, 0, 0, 240);
        assertTile(1, 0, 80, 480);
        assertTile(2, 520, 80, 760);

        // A new 760 px offer changes the split to three left lanes and one right lane.
        layoutExactly(mHost, 760, 400);
        assertThat(mGrid.getWidth()).isEqualTo(760);
        assertTile(0, 0, 0, 160);
        assertTile(1, 0, 80, 480);
        assertTile(2, 520, 80, 760);
    }

    @Test
    public void leftOnlyBannerKeepsItsSlotsWhenTheGridEndsAtTheHinge() {
        mGrid.setAdapter(new FixedRowsAdapter(2, MATCH_PARENT, 80, false));
        mGrid.setSpanSizeLookup(new PaneSpans());
        layoutExactly(mHost, 1000, 400);
        assertThat(mGrid.getWidth()).isEqualTo(480);
        assertTile(0, 0, 0, 240);
        assertTile(1, 0, 80, 480);
    }

    @Test
    public void fixedTilesUseCompactWidthsUntilTheyReachTheRightPane() {
        mGrid.setAdapter(new FixedRowsAdapter(2, 40, 80, false));
        layoutExactly(mHost, 1000, 400);
        assertThat(mGrid.getWidth()).isEqualTo(80);
        assertTile(0, 0, 0, 40);
        assertTile(1, 40, 0, 80);

        mGrid.setPadding(16, 0, 24, 0);
        mGrid.setAdapter(new FixedRowsAdapter(3, 40, 80, false));
        layoutExactly(mHost, 1000, 400);
        assertThat(mGrid.getWidth()).isEqualTo(772);
        assertTile(0, 112, 0, 152);
        assertTile(1, 344, 0, 384);
        assertTile(2, 614, 0, 654);
    }

    private void assertTile(final int position, final int left, final int top, final int right) {
        final View tile = mGrid.sceneLayout().getViewForPosition(position);
        assertThat(tile.isAttachedToWindow()).isTrue();
        assertThat(tile.getMeasuredWidth()).isEqualTo(right - left);
        assertThat(new Rect(tile.getLeft(), tile.getTop(), tile.getRight(), tile.getBottom()))
                .as("item %d", position)
                .isEqualTo(new Rect(left, top, right, top + 80));
        assertThat(tile.getLeft()).isGreaterThanOrEqualTo(mGrid.getPaddingLeft());
        assertThat(tile.getRight()).isLessThanOrEqualTo(mGrid.getWidth() - mGrid.getPaddingRight());
    }

    private static final class PaneSpans implements GridSpanSizeLookup {
        @Override
        public int getSpanSize(final int position, final int laneCount) {
            return position == 1 ? laneCount : 1;
        }

        @NonNull
        @Override
        public HingeSpanPolicy getHingeSpanPolicy(final int position, final int laneCount) {
            return position == 2 ? HingeSpanPolicy.RIGHT_PANE_ONLY : HingeSpanPolicy.LEFT_PANE_ONLY;
        }
    }
}
