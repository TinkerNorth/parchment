// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternLayoutManagerTest {
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final Rows mRows = new Rows();
    private final RecyclerView mView = new RecyclerView(mActivity);
    private PatternLayoutManager mLayout;

    @Test
    public void horizontalGroupsUseCoreTileBoundsPaddingAndARealRecycler() {
        setup(false);
        assertBounds(0, 5, 3, 53, 51);
        assertBounds(1, 5, 55, 53, 103);
        assertBounds(2, 57, 3, 261, 103);
        final View survivor = mLayout.findViewByPosition(2);
        final int binds = mRows.mBinds;
        mView.scrollBy(20, 10);
        assertThat(mLayout.findViewByPosition(2)).isSameAs(survivor);
        assertThat(mRows.mBinds).isEqualTo(binds);
        assertBounds(2, 37, 3, 241, 103);
        mView.scrollBy(50000, 0);
        assertThat(mView.getChildCount()).isLessThanOrEqualTo(5);
        assertThat(mRows.mBinds - binds).isLessThanOrEqualTo(5);
        mView.scrollBy(-50020, 0);
        assertBounds(0, 5, 3, 53, 51);
    }

    @Test
    public void verticalGroupsSnapOncePerGroupAndRespectTheScrollEdges() {
        setup(true);
        assertBounds(0, 5, 3, 53, 51);
        assertBounds(1, 57, 3, 105, 51);
        final PatternSnapHelper snap = new PatternSnapHelper();
        snap.attachToRecyclerView(mView);
        mView.scrollBy(0, 34);
        final View nearest = snap.findSnapView(mLayout);
        assertThat(mLayout.getPosition(nearest)).isEqualTo(2);
        assertThat(snap.calculateDistanceToFinalSnap(mLayout, nearest)).containsExactly(0, 18);
        assertThat(snap.findTargetSnapPosition(mLayout, 0, 900)).isEqualTo(2);
        assertThat(snap.findTargetSnapPosition(mLayout, 0, -900)).isZero();
        mView.scrollBy(0, Integer.MAX_VALUE);
        final View end = snap.findSnapView(mLayout);
        assertThat(snap.calculateDistanceToFinalSnap(mLayout, end)).containsExactly(0, 0);
        assertThat(mView.canScrollVertically(1)).isFalse();
        mView.scrollBy(0, Integer.MIN_VALUE);
        assertThat(mView.canScrollVertically(-1)).isFalse();
    }

    @Test
    public void editRestoreAndEmptyStatesKeepPositionsAndPixelRemainderInBounds() {
        setup(false);
        mView.scrollToPosition(121);
        layout(false);
        assertThat(mLayout.findViewByPosition(121)).isNotNull();
        mView.scrollBy(17, 0);
        final int first = mLayout.getPosition(mView.getChildAt(0));
        final int left = mView.getChildAt(0).getLeft();
        final Parcelable saved = mLayout.onSaveInstanceState();
        mLayout = manager(false);
        mView.setLayoutManager(mLayout);
        mRows.mCount = 0;
        mRows.notifyDataSetChanged();
        mLayout.onRestoreInstanceState(saved);
        layout(false);
        assertThat(mView.getChildCount()).isZero();
        mRows.mCount = 3000;
        mRows.notifyDataSetChanged();
        layout(false);
        assertThat(mLayout.findViewByPosition(first).getLeft()).isEqualTo(left);
        mRows.mCount++;
        mRows.notifyItemInserted(0);
        layout(false);
        assertThat(mLayout.findViewByPosition(first + 1)).isNotNull();
        mRows.mCount = 1;
        mRows.notifyDataSetChanged();
        layout(false);
        assertThat(mView.getChildCount()).isOne();
        assertBounds(0, 5, 3, 53, 51);
    }

    @Test
    public void groupWithManyTilesAttachesOnlyIntersectionsAndCanRevealAnInteriorTile() {
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        }
        final GridPatternGroupDefinition group = new GridPatternGroupDefinition(false, tiles);
        mLayout =
                new PatternLayoutManager(
                        RecyclerView.HORIZONTAL, 0, 1f, Collections.singletonList(group));
        mount(false);
        assertThat(mView.getChildCount()).isEqualTo(2);
        mView.scrollToPosition(950);
        layout(false);
        assertBounds(950, 5, 3, 105, 103);
        assertThat(mRows.mBinds).isLessThanOrEqualTo(4);
        final AccessibilityEvent event = new AccessibilityEvent();
        mLayout.onInitializeAccessibilityEvent(event);
        assertThat(event.getFromIndex()).isEqualTo(950);
        assertThat(event.getToIndex()).isEqualTo(951);
    }

    @Test
    public void collectionAndItemBoundsDescribeRealPatternRowsColumnsAndSpans() {
        final android.view.accessibility.AccessibilityManager accessibility =
                (android.view.accessibility.AccessibilityManager)
                        mActivity.getSystemService(Activity.ACCESSIBILITY_SERVICE);
        org.robolectric.Shadows.shadowOf(accessibility).setEnabled(true);
        setup(true);
        final android.view.accessibility.AccessibilityNodeInfo.CollectionInfo collection =
                mView.createAccessibilityNodeInfo().getCollectionInfo();
        assertThat(collection.getColumnCount()).isEqualTo(2);
        assertThat(collection.getRowCount()).isEqualTo(3000);
        final android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo item =
                mLayout.findViewByPosition(2).createAccessibilityNodeInfo().getCollectionItemInfo();
        assertThat(item.getColumnIndex()).isZero();
        assertThat(item.getRowIndex()).isEqualTo(1);
        assertThat(item.getRowSpan()).isEqualTo(2);
        assertThat(item.getColumnSpan()).isEqualTo(1);
    }

    @Test
    public void focusSearchRevealsTheNextTileAndStopsAtTheLastItem() {
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        }
        final GridPatternGroupDefinition group = new GridPatternGroupDefinition(false, tiles);
        mLayout =
                new PatternLayoutManager(
                        RecyclerView.HORIZONTAL, 0, 1f, Collections.singletonList(group));
        mRows.mCount = 6;
        mount(false);
        final View second = mLayout.findViewByPosition(1);
        second.setFocusableInTouchMode(true);
        assertThat(second.requestFocus()).isTrue();
        final View next = mView.focusSearch(second, View.FOCUS_RIGHT);
        assertThat(next).isSameAs(mLayout.findViewByPosition(2)).isNotNull();
        final AccessibilityEvent visible = new AccessibilityEvent();
        mLayout.onInitializeAccessibilityEvent(visible);
        assertThat(visible.getToIndex()).isEqualTo(1);
        mView.scrollToPosition(5);
        layout(false);
        final View last = mLayout.findViewByPosition(5);
        assertThat(mView.focusSearch(last, View.FOCUS_RIGHT)).isNull();
    }

    @Test
    public void rtlKeepsPhysicalCoordinatesAndMarginsAndDecorationsInsideEachTile() {
        mView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mView.addItemDecoration(new Insets());
        mRows.mMargin = 2;
        setup(false);
        assertBounds(0, 10, 9, 46, 43);
        assertBounds(1, 10, 61, 46, 95);
        mView.scrollBy(10, 0);
        assertBounds(0, 0, 9, 36, 43);
    }

    @Test
    public void maximumCountPartialFinalGroupHasReachableTilesAndBoundedMetadata() {
        mRows.mCount = Integer.MAX_VALUE;
        setup(false);
        mView.scrollToPosition(Integer.MAX_VALUE - 1);
        layout(false);
        final View last = mLayout.findViewByPosition(Integer.MAX_VALUE - 1);
        assertThat(last).isNotNull();
        assertThat(last.getRight()).isEqualTo(205);
        assertThat(mView.canScrollHorizontally(1)).isFalse();
        assertThat(mRows.mBinds).isLessThanOrEqualTo(8);
    }

    private static final class Insets extends RecyclerView.ItemDecoration {
        @Override
        public void getItemOffsets(
                final android.graphics.Rect rect,
                final View view,
                final RecyclerView parent,
                final RecyclerView.State state) {
            rect.set(3, 4, 5, 6);
        }
    }

    private void setup(final boolean vertical) {
        mLayout = manager(vertical);
        mount(vertical);
    }

    private void mount(final boolean vertical) {
        mActivity.setContentView(mView);
        mView.setPadding(5, 3, 7, 9);
        mView.setItemAnimator(null);
        mView.setLayoutManager(mLayout);
        mView.setAdapter(mRows);
        layout(vertical);
    }

    private static PatternLayoutManager manager(final boolean vertical) {
        final GridPatternItemDefinition square = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternItemDefinition second =
                new GridPatternItemDefinition(vertical ? 0 : 1, vertical ? 1 : 0, 1, 1);
        final GridPatternItemDefinition wide =
                new GridPatternItemDefinition(0, 0, vertical ? 2 : 1, vertical ? 1 : 2);
        final GridPatternGroupDefinition pair =
                new GridPatternGroupDefinition(vertical, Arrays.asList(square, second));
        final GridPatternGroupDefinition large =
                new GridPatternGroupDefinition(vertical, Collections.singletonList(wide));
        return new PatternLayoutManager(
                vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                4,
                1f,
                Arrays.asList(pair, large));
    }

    private void layout(final boolean vertical) {
        final int width = vertical ? 112 : 212;
        final int height = vertical ? 212 : 112;
        mView.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mView.layout(0, 0, width, height);
    }

    private void assertBounds(
            final int position, final int left, final int top, final int right, final int bottom) {
        final View child = mLayout.findViewByPosition(position);
        assertThat(child).isNotNull();
        assertThat(child.getLeft()).isEqualTo(left);
        assertThat(child.getTop()).isEqualTo(top);
        assertThat(child.getRight()).isEqualTo(right);
        assertThat(child.getBottom()).isEqualTo(bottom);
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View row) {
            super(row);
        }
    }

    private static final class Rows extends RecyclerView.Adapter<Holder> {
        private int mCount = 3000;
        private int mBinds;
        private int mMargin;

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            final View row = new View(parent.getContext());
            row.setFocusable(true);
            final RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(-2, -2);
            params.setMargins(mMargin, mMargin, mMargin, mMargin);
            row.setLayoutParams(params);
            return new Holder(row);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            mBinds++;
        }
    }
}
