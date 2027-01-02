// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.Assert.assertThrows;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.core.app.ApplicationProvider;
import java.util.Arrays;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PassiveLayoutManagerTest {
    private final Context mContext = ApplicationProvider.getApplicationContext();
    private final Rows mRows = new Rows();

    @Test
    public void stripAdmitsOnlyPositiveIntersectionsAndRetainsTheSharedRowOnReverse() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        prepare(plane);
        plane.placeScene(3500, 0, false, false, 100);
        assertThat(plane.getChildCount()).isEqualTo(2);
        assertThat(plane.getPositionForView(plane.getChildAt(0))).isEqualTo(3500);
        final View retained = plane.getChildAt(1);
        plane.placeScene(3501, -1, false, false, 100);
        assertThat(plane.getChildAt(0)).isSameAs(retained);
        assertThat(plane.getChildCount()).isEqualTo(3);
        plane.placeScene(3500, 0, true, false, 100);
        assertThat(plane.getChildCount()).isEqualTo(1);
        assertThat(mRows.mBinds).isLessThan(15);
    }

    @Test
    public void isolatedGridBandUsesItsLargestMemberAndClipsShortMembers() {
        final AbstractAdapterView<BaseAdapter, ?> plane =
                View.inflate(mContext, R.layout.wrap_content_vertical_grid, null)
                        .findViewById(R.id.wrap_content_view);
        mRows.mShortEven = true;
        prepare(plane);
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().extent(2)).isEqualTo(100L);
        plane.placeScene(2, -85, true, false, 100);
        assertThat(plane.getChildCount()).isEqualTo(1);
        assertThat(plane.getPositionForView(plane.getChildAt(0))).isEqualTo(5);
        plane.placeScene(2, 0, true, false, 100);
        assertThat(plane.getChildCount()).isEqualTo(2);
        assertThat(plane.getPositionForView(plane.getChildAt(0))).isEqualTo(4);
        plane.clearScene();
        assertThat(plane.getChildCount()).isZero();
    }

    @Test
    public void bottomAlignedGridUsesTheTrailingGapAtTheFirstVisiblePixel() {
        final View root = View.inflate(mContext, R.layout.adaptive_grid_bottom, null);
        final GridView<BaseAdapter> grid = root.findViewById(R.id.adaptive_grid);
        grid.setFixedLaneCount(2);
        final AbstractAdapterView<BaseAdapter, ?> plane = grid;
        mRows.mShortEven = true;
        prepare(plane);
        plane.placeScene(0, 118, true, false, 100);
        assertThat(plane.getChildCount()).isOne();
        final View tall = plane.getChildAt(0);
        assertThat(tall.getTop()).isEqualTo(110);
        assertThat(tall.getBottom()).isEqualTo(210);
        final int binds = mRows.mBinds;
        plane.placeScene(0, 117, true, false, 100);
        assertThat(plane.getChildCount()).isEqualTo(2);
        assertThat(plane.getChildAt(1)).isSameAs(tall);
        assertThat(plane.getChildAt(0).getTop()).isEqualTo(199);
        assertThat(mRows.mBinds).isEqualTo(binds);
    }

    @Test
    public void forwardFillRejectsDecreasingStartsButAdmitsCoincidentAndOverlappingRows() {
        final View stage = View.inflate(mContext, R.layout.passive_overlapping_list, null);
        final AbstractAdapterView<BaseAdapter, ?> plane = stage.findViewById(R.id.overlapping_list);
        mRows.mCount = 3;
        mRows.mSize = 10;
        prepare(plane);
        assertThrows(IllegalArgumentException.class, new PlaceFirst(plane));
        mRows.mSize = 20;
        mRows.notifyDataSetChanged();
        plane.placeScene(0, 0, false, false, 100);
        assertThat(plane.getChildCount()).isEqualTo(3);
        assertThat(plane.getChildAt(2).getTop()).isZero();
        mRows.mSize = 100;
        mRows.notifyDataSetChanged();
        plane.placeScene(1, 0, false, false, 100);
        assertThat(plane.getPositionForView(plane.getChildAt(0))).isZero();
        assertThat(plane.getChildAt(0).getBottom()).isEqualTo(20);
        assertThat(plane.getChildAt(2).getTop()).isEqualTo(80);
    }

    private static final class PlaceFirst implements org.junit.function.ThrowingRunnable {
        private final AbstractAdapterView<BaseAdapter, ?> mPlane;

        PlaceFirst(final AbstractAdapterView<BaseAdapter, ?> plane) {
            mPlane = plane;
        }

        @Override
        public void run() {
            mPlane.placeScene(0, 0, false, false, 100);
        }
    }

    @Test
    public void paddingClipsToTheDeclaredPaintAreaAndDoesNotChangeThePaddedOrigin() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        plane.setPadding(0, 30, 0, 20);
        prepare(plane);
        plane.placeScene(5, 0, false, false, 75);
        assertThat(plane.getChildAt(0).getTop()).isEqualTo(30);
        assertThat(plane.getPositionForView(plane.getChildAt(0))).isEqualTo(5);
        plane.setClipToPadding(false);
        plane.placeScene(5, 0, false, false, 75);
        assertThat(plane.getPositionForView(plane.getChildAt(0))).isEqualTo(4);
        assertThat(plane.getChildAt(0).getTop()).isEqualTo(-70);
    }

    @Test
    public void duplicateOccurrenceNearestTheReadingLineWinsTiesInPhysicalSequenceOrder() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        mRows.mCount = 2;
        mRows.mSize = 120;
        prepare(plane);
        plane.placeScene(0, -80, false, true, 100);
        assertThat(plane.getChildCount()).isEqualTo(2);
        assertThat(plane.getPositionForView(plane.getChildAt(0))).isZero();
        assertThat(plane.getChildAt(0).getTop()).isEqualTo(-80);
        final View first = plane.getChildAt(0);
        plane.placeScene(0, -81, false, true, 100);
        assertThat(plane.getPositionForView(plane.getChildAt(0))).isEqualTo(1);
        assertThat(plane.getChildAt(1)).isSameAs(first);
        assertThat(first.getTop()).isEqualTo(159);
    }

    @Test
    public void zeroExtentInAWideCircularPaintClipStillAdmitsEachOrdinalOnlyOnce() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        mRows.mCount = 3;
        mRows.mSize = 50;
        mRows.mZeroPosition = 1;
        plane.setPadding(0, 70, 0, 130);
        plane.setClipToPadding(false);
        prepare(plane);
        final int spec = View.MeasureSpec.makeMeasureSpec(250, View.MeasureSpec.EXACTLY);
        plane.measure(spec, spec);
        plane.layout(0, 0, 250, 250);
        plane.placeScene(0, -15, false, true, 25);
        assertThat(plane.getChildCount()).isEqualTo(2);
        assertThat(plane.getPositionForView(plane.getChildAt(0))).isZero();
        assertThat(plane.getChildAt(0).getTop()).isEqualTo(55);
        assertThat(plane.getPositionForView(plane.getChildAt(1))).isEqualTo(2);
        assertThat(plane.getChildAt(1).getTop()).isEqualTo(105);
    }

    @Test
    public void indexedPlacementAcrossAnUnseenIntervalBindsOnlyTheDestinationAndLocalProbes() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        final IndexedRows indexed = new IndexedRows();
        prepare(plane);
        plane.setAdapter(indexed);
        plane.placeScene(0, -300050, false, false, 100);
        assertThat(plane.getChildCount()).isEqualTo(3);
        assertThat(plane.getPositionForView(plane.getChildAt(0))).isEqualTo(3000);
        assertThat(plane.getChildAt(0).getTop()).isEqualTo(-50);
        assertThat(((Rows) indexed).mBinds).isLessThan(10);
    }

    @Test
    public void sparsePatternHoldsItsLogicalExtentWhenNeitherTileIsVisible() {
        final GridPatternView<BaseAdapter> pattern = new GridPatternView<>(mContext);
        pattern.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(4, 0, 1, 1)));
        mRows.mCount = 3;
        final AbstractAdapterView<BaseAdapter, ?> plane = pattern;
        prepare(plane);
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().extent(0)).isEqualTo(1000L);
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().extent(1)).isEqualTo(200L);
        plane.placeScene(0, -350, true, false, 100);
        assertThat(plane.getChildCount()).isZero();
        plane.placeScene(1, -50, false, true, 100);
        assertThat(plane.getChildCount()).isEqualTo(2);
        assertThat(plane.getPositionForView(plane.getChildAt(0))).isEqualTo(2);
        assertThat(plane.getPositionForView(plane.getChildAt(1))).isZero();
        assertThat(plane.getChildAt(1).getTop()).isEqualTo(150);
    }

    @Test
    public void fallbackPatternAdmitsOneLogicalCellPerItemAfterDefinitionsAreCleared() {
        final GridPatternView<BaseAdapter> pattern = new GridPatternView<>(mContext);
        final AbstractAdapterView<BaseAdapter, ?> plane = pattern;
        pattern.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(0, 1, 1, 1)));
        prepare(plane);
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().count()).isEqualTo(2000);
        pattern.clear();
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().count()).isEqualTo(4000);
        plane.placeScene(3999, 0, true, false, 100);
        assertThat(plane.getChildCount()).isEqualTo(1);
        assertThat(plane.getPositionForView(plane.getChildAt(0))).isEqualTo(3999);
        assertThat(plane.getChildAt(0).getBottom()).isEqualTo(200);
    }

    @Test
    public void verifiedIndexBindsOnlyAdmittedRowsAndRetainsTheirLayoutThroughoutAnInteriorPan() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        final IndexedRows indexed = new IndexedRows();
        final Rows rows = indexed;
        rows.mSize = 400;
        prepare(plane);
        plane.setAdapter(indexed);
        final SceneGeometry<?> geometry = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(geometry.extent(237)).isEqualTo(400L);
        assertThat(rows.mBinds).isZero();
        plane.placeScene(237, -10, true, false, 100);
        final CountingView row = (CountingView) plane.getChildAt(0);
        final int layouts = row.mLayouts;
        plane.placeScene(237, -10, true, false, 100);
        plane.placeScene(237, -100, true, false, 100);
        assertThat(row.mLayouts).isEqualTo(layouts);
        assertThat(row.getTop()).isEqualTo(-100);
        assertThat(rows.mBinds).isEqualTo(1);
    }

    @Test
    public void clearDuringExtentLookupDiscardsTheProbeAndReusesOnlyTheRetry() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        prepare(plane);
        plane.setItemPrefetchCount(1);
        final SceneGeometry<?> geometry = plane.sceneLayout().mPassive.sceneGeometry();
        final long generation = geometry.generation();
        mRows.mClearOnMeasure = plane;
        assertThat(geometry.extent(37)).isEqualTo(-1L);
        assertThat(geometry.generation()).isEqualTo(generation);
        assertThat(mRows.mBinds).isEqualTo(1);
        assertThat(plane.getChildCount()).isZero();

        mRows.mSize = 175;
        assertThat(geometry.extent(37)).isEqualTo(175L);
        assertThat(mRows.mBinds).isEqualTo(2);
        assertThat(geometry.extent(37)).isEqualTo(175L);
        plane.placeScene(37, 0, true, false, 100);
        assertThat(plane.getChildCount()).isEqualTo(1);
        assertThat(plane.getChildAt(0).getHeight()).isEqualTo(175);
        assertThat(mRows.mBinds).isEqualTo(2);
    }

    @Test
    public void dataChangeDiscardsOldDetachedBindingsEvenWithABackgroundViewCache() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        prepare(plane);
        plane.setItemViewCacheSize(3);
        plane.placeScene(2, 0, true, false, 100);
        mRows.mSize = 175;
        mRows.notifyDataSetChanged();
        plane.placeScene(2, 0, true, false, 100);
        assertThat(plane.getChildAt(0).getHeight()).isEqualTo(175);
    }

    @Test
    public void aDisprovedHintDropsTheFrameAndResolvesAgainUsingTheMeasuredExtent() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        prepare(plane);
        final IndexedRows rows = new IndexedRows();
        rows.mHint = 150;
        plane.setAdapter(rows);
        final SceneGeometry<?> geometry = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(geometry.extent(20)).isEqualTo(150L);
        final long generation = geometry.generation();
        plane.placeScene(20, 0, true, false, 100);
        assertThat(plane.getChildCount()).isZero();
        assertThat(geometry.generation()).isNotEqualTo(generation);
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().extent(20)).isEqualTo(100L);
        plane.placeScene(20, 0, true, false, 100);
        assertThat(plane.getChildAt(0).getHeight()).isEqualTo(100);
        rows.mHint = 100;
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().distance(20, 3020, false))
                .isEqualTo(300000L);
    }

    @Test
    public void destroyingAPassiveManagerUnbindsAndReleasesCachedAndAdmittedRowsOnce() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        prepare(plane);
        plane.setAdapter(new IndexedRows());
        plane.setItemViewCacheSize(2);
        plane.placeScene(0, 0, true, false, 100);
        final CountingView first = (CountingView) plane.getChildAt(0);
        plane.placeScene(1, 0, true, false, 100);
        final CountingView second = (CountingView) plane.getChildAt(0);
        assertThat(first.mUnbound).isZero();
        plane.sceneLayout().destroy();
        assertThat(first.mUnbound).isEqualTo(1);
        assertThat(first.mReleased).isEqualTo(1);
        assertThat(second.mUnbound).isEqualTo(1);
        assertThat(second.mReleased).isEqualTo(1);
        assertThat(plane.getChildCount()).isZero();
    }

    @Test
    public void adapterCanEmptyTheBackgroundDuringALocalMeasurementOrABind() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        prepare(plane);
        final ReplacingRows rows = new ReplacingRows(plane);
        plane.setAdapter(rows);
        plane.placeScene(3500, 0, false, false, 100);
        assertThat(plane.getChildCount()).isZero();
        assertThat(plane.getAdapter()).isNull();
        plane.setAdapter(mRows);
        plane.placeScene(3500, 0, true, false, 100);
        assertThat(plane.getPositionForView(plane.getChildAt(0))).isEqualTo(3500);
    }

    @Test
    public void adapterCanReplaceThePairedForegroundDuringItsFirstBinding() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        plane.setSceneHost(new Events(), false);
        plane.setAdapter(new ReplacingRows(plane));
        final int spec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        plane.measure(spec, spec);
        plane.layout(0, 0, 200, 200);
        assertThat(plane.getChildCount()).isZero();
        plane.setAdapter(mRows);
        plane.measure(spec, spec);
        plane.layout(0, 0, 200, 200);
        assertThat(plane.getChildCount()).isPositive();
    }

    private static final class Events implements SceneHost {
        @Override
        public void onForegroundCommitted() {}

        @Override
        public void onSceneDataChanged() {}
    }

    private static final class ReplacingRows extends Rows {
        private final AbstractAdapterView<BaseAdapter, ?> mPlane;

        ReplacingRows(final AbstractAdapterView<BaseAdapter, ?> plane) {
            mPlane = plane;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            mPlane.setAdapter(null);
            return super.getView(position, convert, parent);
        }
    }

    private static final class CountingView extends View implements RowLifecycle {
        private final Rows mRows;
        private int mLayouts;
        private int mUnbound;
        private int mReleased;

        @Override
        public void onRowUnbound() {
            mUnbound++;
        }

        @Override
        public void onRowReleased() {
            mReleased++;
        }

        CountingView(final Context context, final Rows rows) {
            super(context);
            mRows = rows;
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            super.onMeasure(width, height);
            final AbstractAdapterView<?, ?> plane = mRows.mClearOnMeasure;
            if (plane != null) {
                mRows.mClearOnMeasure = null;
                plane.clearScene();
            }
        }

        @Override
        public void layout(final int left, final int top, final int right, final int bottom) {
            mLayouts++;
            super.layout(left, top, right, bottom);
        }
    }

    private void prepare(final AbstractAdapterView<BaseAdapter, ?> plane) {
        plane.setSceneHost(null, true);
        plane.setAdapter(mRows);
        final int spec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        plane.measure(spec, spec);
        plane.layout(0, 0, 200, 200);
        assertThat(plane.getChildCount()).isZero();
    }

    private static final class IndexedRows extends Rows implements FixedItemExtentProvider {
        private int mHint;

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mHint == 0 ? mSize : mHint;
        }
    }

    private static class Rows extends BaseAdapter {
        private int mCount = 4000;
        private int mZeroPosition = -1;
        int mSize = 100;
        private int mBinds;
        private boolean mShortEven;
        private AbstractAdapterView<?, ?> mClearOnMeasure;

        @Override
        public int getCount() {
            return mCount;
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
            mBinds++;
            final View view =
                    convert == null ? new CountingView(parent.getContext(), this) : convert;
            final int size = mShortEven && position % 2 == 0 ? 10 : mSize;
            final int extent = position == mZeroPosition ? 0 : size;
            view.setLayoutParams(new ViewGroup.LayoutParams(extent, extent));
            return view;
        }
    }
}
