// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.BitSet;
import mobi.parchment.widget.adapterview.SharedTestAdapters.AspectRatioRows;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class SpatialAndMasonryLayoutTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void resolvePixelRangeUpcomingPositionAndFindAdjacentCoverForwardBackwardAndGuards() {
        final MasonryGridView<Adapter> grid = new MasonryGridView<>(mActivity);
        final MasonryLayoutManager layout = (MasonryLayoutManager) grid.sceneLayout();
        final int[] range = new int[2];

        // Empty adapter / zero width / inverted range return false with INVALID_POSITION.
        assertThat(layout.resolvePixelRange(0L, 100L, 300, range)).isFalse();
        assertThat(range)
                .containsExactly(LayoutManager.INVALID_POSITION, LayoutManager.INVALID_POSITION);
        assertThat(layout.getCollectionBreadth()).isEqualTo(2);
        assertThat(layout.getCollectionLine(0)).isZero();
        assertThat(layout.getScrollBarRange()).isZero();
        assertThat(layout.getScrollBarOffset()).isZero();
        assertThat(layout.getScrollBarExtent()).isZero();
        assertThat(layout.getChildWidthMeasureSpecSize(0)).isZero();
        assertThat(layout.getChildHeightMeasureSpecSize(0)).isZero();
        assertThat(layout.getScrollToPositionDistance(grid, 0)).isZero();
        assertThat(layout.adjacentFocusScrollDelta(grid, 0)).isZero();

        grid.setFixedLaneCount(2);
        grid.setFixedLaneCount(3);
        assertThat(grid.getLaneCount()).isEqualTo(3);

        // 3 columns in 300px width -> each item is 100x100 (ratio 1.0f); 30 items = 10 rows =
        // 1000px total.
        grid.setAdapter(new AspectRatioRows(30, 1.0f));
        mount(grid, 300, 250);

        assertThat(layout.getCollectionBreadth()).isEqualTo(3);
        assertThat(layout.resolvePixelRange(200L, 100L, 250, range)).isFalse();

        // Normal forward range at scrollY = 0.
        assertThat(layout.resolvePixelRange(0L, 250L, 250, range)).isTrue();
        assertThat(range[0]).isZero();
        assertThat(range[1]).isGreaterThanOrEqualTo(6);

        // Negative range before start clamps qStart/qEnd cleanly to [0, span].
        assertThat(layout.resolvePixelRange(-200L, -50L, 250, range)).isTrue();
        assertThat(range[0]).isZero();
        assertThat(layout.resolvePixelRange(-50L, 150L, 250, range)).isTrue();
        assertThat(range[0]).isZero();

        // Range past knownHeight clamps to tail of knownHeight.
        assertThat(layout.resolvePixelRange(5000L, 5200L, 250, range)).isTrue();
        assertThat(range[1]).isEqualTo(29);

        // upcomingPosition forward (displacement < 0) finds nearest offscreen item below viewport.
        final int nextForward = layout.upcomingPosition(-200, 250, LayoutManager.INVALID_POSITION);
        assertThat(nextForward).isGreaterThanOrEqualTo(0);
        assertThat(layout.isPositionDrawn(nextForward)).isFalse();
        // Passing that position as `previous` skips it and chooses the next candidate.
        final int altForward = layout.upcomingPosition(-200, 250, nextForward);
        assertThat(altForward).isNotEqualTo(nextForward);

        // Scroll down mid-list and test backward upcomingPosition & findAdjacentPosition.
        grid.scrollByPixels(400);
        final int nextBackward = layout.upcomingPosition(200, 250, LayoutManager.INVALID_POSITION);
        assertThat(nextBackward).isGreaterThanOrEqualTo(0);
        assertThat(layout.isPositionDrawn(nextBackward)).isFalse();

        final int adjForward =
                layout.findAdjacentPosition(-200, 250, LayoutManager.INVALID_POSITION);
        assertThat(adjForward).isGreaterThanOrEqualTo(0);
        final int adjBackward =
                layout.findAdjacentPosition(200, 250, LayoutManager.INVALID_POSITION);
        assertThat(adjBackward).isGreaterThanOrEqualTo(0);

        // Scroll metrics, headroom, media dimensions, seek distances, and collection lines.
        assertThat(layout.getRemainingDragHeadroomPx(0)).isZero();
        assertThat(layout.getRemainingDragHeadroomPx(1)).isPositive();
        assertThat(layout.getRemainingDragHeadroomPx(-1)).isPositive();
        assertThat(layout.canScrollForInput(0)).isFalse();
        assertThat(layout.canScrollForInput(-1)).isTrue();
        assertThat(layout.canScrollForInput(1)).isTrue();
        assertThat(layout.mediaDimension(0, true)).isEqualTo(100);
        assertThat(layout.mediaDimension(0, false)).isEqualTo(100);
        assertThat(layout.estimateAverageItemExtent()).isPositive();
        assertThat(layout.getSeekDistance(grid, 0))
                .isEqualTo(layout.getScrollToPositionDistance(grid, 0));
        assertThat(layout.getSeekStepLimit(grid, 29))
                .isEqualTo(layout.getScrollToPositionDistance(grid, 29));
        assertThat(layout.adjacentFocusScrollDelta(grid, 0)).isPositive();
        assertThat(layout.adjacentFocusScrollDelta(grid, 29)).isNegative();
        assertThat(layout.getCollectionLine(0)).isZero();
        assertThat(layout.getCollectionLine(30)).isPositive();
        assertThat(layout.getScrollBarRange()).isPositive();
        assertThat(layout.getScrollBarOffset()).isPositive();
        assertThat(layout.getScrollBarExtent()).isPositive();

        final Rect cellBounds = new Rect();
        layout.getItemBoundsInCell(1, cellBounds);
        assertThat(cellBounds).isEqualTo(new Rect(1, 0, 2, 1));
    }

    @Test
    public void masonryResizeViewportReflowAnchorAndStaleBindingGenerationGuards() {
        final MasonryGridView<Adapter> grid = new MasonryGridView<>(mActivity);
        final MasonryLayoutManager layout = (MasonryLayoutManager) grid.sceneLayout();
        final StaleRatioAdapter adapter = new StaleRatioAdapter(30);
        grid.setAdapter(adapter);
        mount(grid, 300, 300);

        // Scroll mid-list, resize viewport with no focused child -> remembers reflow anchor.
        grid.scrollByPixels(200);
        ParchmentViewTestFixtures.layoutExactly(grid, 300, 240);
        assertThat(grid.getChildCount()).isPositive();

        // Resize viewport while a child is focused -> discards reflow anchor cleanly.
        final View child = grid.getChildAt(0);
        child.setFocusable(true);
        child.setFocusableInTouchMode(true);
        assertThat(child.requestFocusFromTouch()).isTrue();
        ParchmentViewTestFixtures.layoutExactly(grid, 300, 280);
        assertThat(grid.getChildCount()).isPositive();

        // Resize to zero height -> triggers empty-viewport reflow branch.
        ParchmentViewTestFixtures.layoutExactly(grid, 300, 0);
        assertThat(grid.getChildCount()).isZero();
        ParchmentViewTestFixtures.layoutExactly(grid, 300, 300);
        assertThat(grid.getChildCount()).isPositive();

        // Trigger StaleSceneBinding during ratio lookup inside resolvePixelRange, upcomingPosition,
        // findAdjacentPosition, adjacentFocusScrollDelta, getScrollToPositionDistance, and
        // neighbor.
        layout.invalidatePixelIndex();
        adapter.mMutateOnNextRatioRead = true;
        final int[] range = new int[2];
        assertThat(layout.resolvePixelRange(0L, 200L, 300, range)).isFalse();

        layout.invalidatePixelIndex();
        adapter.mMutateOnNextRatioRead = true;
        assertThat(layout.upcomingPosition(-200, 300, LayoutManager.INVALID_POSITION))
                .isEqualTo(LayoutManager.INVALID_POSITION);

        layout.invalidatePixelIndex();
        adapter.mMutateOnNextRatioRead = true;
        assertThat(layout.findAdjacentPosition(-200, 300, LayoutManager.INVALID_POSITION))
                .isEqualTo(LayoutManager.INVALID_POSITION);

        layout.invalidatePixelIndex();
        adapter.mMutateOnNextRatioRead = true;
        assertThat(layout.adjacentFocusScrollDelta(grid, 25)).isZero();

        layout.invalidatePixelIndex();
        adapter.mMutateOnNextRatioRead = true;
        assertThat(layout.getScrollToPositionDistance(grid, 25)).isZero();

        layout.invalidatePixelIndex();
        adapter.mMutateOnNextRatioRead = true;
        assertThat(layout.neighbor(0, View.FOCUS_DOWN)).isEqualTo(LayoutManager.INVALID_POSITION);
    }

    @Test
    public void masonryEnabledNeighborSkipsDisabledItemsAcrossLanesAndValidatesConstructor() {
        final MasonryGridView<Adapter> grid = new MasonryGridView<>(mActivity);
        final MasonryLayoutManager layout = (MasonryLayoutManager) grid.sceneLayout();

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> new MasonryLayoutManager(grid, grid, new AdapterViewManager(), 0, 0));
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new MasonryLayoutManager(grid, grid, new AdapterViewManager(), 2, -1));
        assertThatIllegalArgumentException().isThrownBy(() -> grid.setFixedLaneCount(0));

        // 3 lanes x 5 rows = 15 square items; disable selective items in adjacent lanes to test
        // above-only, below-only, both-above-and-below closer pick, and completely disabled lane
        // skip.
        grid.setFixedLaneCount(3);
        final DisabledMasonryAdapter adapter = new DisabledMasonryAdapter(15);
        // Lane 0: 0, 3, 6, 9, 12
        // Lane 1: 1, 4, 7, 10, 13
        // Lane 2: 2, 5, 8, 11, 14
        adapter.disable(3); // Skip disabled below in same lane (0 -> 6).
        adapter.disable(4); // Adjacent to 3/6; for source=3 or 6 -> checks above (1) and below (7).
        adapter.disable(1); // For lane 1 adjacent to row 0: only below (7) enabled.
        adapter.disable(7); // Now 1, 4, 7 disabled -> for source=0 moving right: finds 10 below!
        adapter.disable(10);
        adapter.disable(
                13); // Entire lane 1 disabled -> source=0 moving right skips lane 1 -> hits lane 2
        // (2)!

        grid.setAdapter(adapter);
        mount(grid, 300, 300);

        // Out-of-bounds source returns INVALID_POSITION.
        assertThat(layout.neighbor(-1, View.FOCUS_DOWN)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(layout.neighbor(15, View.FOCUS_DOWN)).isEqualTo(LayoutManager.INVALID_POSITION);

        // Vertical in lane 0 skips disabled position 3 and lands on 6; UP from 6 skips 3 to 0.
        assertThat(layout.neighbor(0, View.FOCUS_DOWN)).isEqualTo(6);
        assertThat(layout.neighbor(6, View.FOCUS_UP)).isZero();
        assertThat(layout.neighbor(0, View.FOCUS_UP)).isEqualTo(LayoutManager.INVALID_POSITION);

        // Right from 0 skips entirely disabled lane 1 and lands in lane 2 (pos 2).
        assertThat(layout.neighbor(0, View.FOCUS_RIGHT)).isEqualTo(2);
        // Left from 0 has no lane -> INVALID_POSITION.
        assertThat(layout.neighbor(0, View.FOCUS_LEFT)).isEqualTo(LayoutManager.INVALID_POSITION);

        // Re-enable only pos 1 (above) in lane 1: right from pos 6 (row 2) finds above-only pos 1.
        adapter.enable(1);
        assertThat(layout.neighbor(6, View.FOCUS_RIGHT)).isEqualTo(1);

        // Also enable pos 10 (below row 2): right from pos 6 compares distance(above=1 vs below=10)
        // -> 10 is closer!
        adapter.enable(10);
        assertThat(layout.neighbor(6, View.FOCUS_RIGHT)).isEqualTo(10);

        // Enable pos 4 (above row 2, closer than 10) while 7 is still disabled: right from 6 picks
        // 4!
        adapter.enable(4);
        assertThat(layout.neighbor(6, View.FOCUS_RIGHT)).isEqualTo(4);

        // Disable 1 and 4 so only below (10) exists for source=0 moving right.
        adapter.disable(1);
        adapter.disable(4);
        assertThat(layout.neighbor(0, View.FOCUS_RIGHT)).isEqualTo(10);

        // RTL layout direction exercises exact-dimensions RTL attachment path.
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        grid.setAdapter(new AspectRatioRows(10, 1.0f));
        ParchmentViewTestFixtures.layoutExactly(grid, 300, 300);
        assertThat(grid.getChildCount()).isPositive();
    }

    private void mount(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class StaleRatioAdapter extends BaseAdapter
            implements MasonryItemAspectRatios {
        private final int mCount;
        boolean mMutateOnNextRatioRead;

        StaleRatioAdapter(final int count) {
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return Integer.valueOf(position);
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            if (mMutateOnNextRatioRead) {
                mMutateOnNextRatioRead = false;
                notifyDataSetChanged();
            }
            return 1.0f;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView != null ? convertView : new View(parent.getContext());
        }
    }

    private static final class DisabledMasonryAdapter extends BaseAdapter
            implements MasonryItemAspectRatios {
        private final int mCount;
        private final BitSet mDisabled = new BitSet();

        DisabledMasonryAdapter(final int count) {
            mCount = count;
        }

        void disable(final int position) {
            mDisabled.set(position);
        }

        void enable(final int position) {
            mDisabled.clear(position);
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return Integer.valueOf(position);
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean isEnabled(final int position) {
            return !mDisabled.get(position);
        }

        @Override
        public float getItemAspectRatio(final int position) {
            return 1.0f;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView != null ? convertView : new View(parent.getContext());
        }
    }
}
