// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import java.lang.reflect.Field;
import java.util.AbstractList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.PatternFixture;
import mobi.parchment.widget.adapterview.SnapPosition;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternWorkTest {
    private static final int BREADTH = 300;
    private static final int LAST = 99_999;
    private static final GridPatternItemDefinition TILE = new GridPatternItemDefinition(0, 0, 1, 1);
    private final Context mContext = ApplicationProvider.getApplicationContext();
    private final CountingViewport mViewport = new CountingViewport(mContext);
    private final AdapterViewManager mRecycler = new AdapterViewManager();

    private GridPatternLayoutManager manager(final int count) {
        return manager(count, 0);
    }

    private GridPatternLayoutManager manager(final int count, final int spacing) {
        final GridPatternLayoutManagerAttributes attributes =
                new GridPatternLayoutManagerAttributes(
                        false,
                        false,
                        false,
                        0,
                        SnapPosition.start,
                        false,
                        spacing,
                        false,
                        false,
                        true,
                        1f);
        mRecycler.setAdapter(new PatternFixture.ResizableAdapter(mContext, count));
        mViewport.resize(BREADTH);
        return new GridPatternLayoutManager(mViewport, null, mRecycler, attributes);
    }

    @Test
    public void chapterEndsClipEagerAndVirtualGroupsAndTheirPixelAndCollectionOffsets() {
        final GridPatternLayoutManager manager = manager(7);
        manager.addGridPatternGroupDefinition(
                new GridPatternGroupDefinition(
                        true,
                        Arrays.asList(
                                TILE,
                                new GridPatternItemDefinition(3, 1, 1, 1),
                                new GridPatternItemDefinition(8, 0, 1, 1))));
        manager.addGridPatternGroupDefinition(
                new GridPatternGroupDefinition(
                        true,
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 2))));
        manager.setPatternChapterStarts(2, 3);
        final int exact = View.MeasureSpec.makeMeasureSpec(BREADTH, View.MeasureSpec.EXACTLY);
        manager.measure(mViewport, exact, exact);

        assertThat(manager.getCellCount()).isEqualTo(4);
        assertThat(manager.getCell(0).getNumberOfItems()).isEqualTo(2);
        assertThat(manager.getLayoutCell(0).getLogicalItemCount()).isEqualTo(2);
        assertThat(manager.getCell(2).getNumberOfItems()).isOne();
        assertThat(manager.getLastAdapterPositionInCell(1)).isEqualTo(2);
        assertThat(manager.getFirstAdapterPositionInCell(2)).isEqualTo(3);
        assertThat(manager.getIndexedCellStart(1)).isEqualTo(600);
        assertThat(manager.getCollectionLine(1)).isEqualTo(4);
        assertThat(manager.getIndexedCellStart(2)).isEqualTo(750);
        assertThat(manager.getCollectionLine(2)).isEqualTo(5);
        assertThat(manager.getCollectionLine(manager.getCellCount())).isEqualTo(15);
        assertThat(manager.getIndexedCellStart(manager.getCellCount())).isEqualTo(2250);
    }

    @Test
    public void aSignedSpacingChapterUsesTheEagerPathAndCanReturnToTheFallbackPattern() {
        final GridPatternLayoutManager manager = manager(5, -4);
        final GridPatternGroupDefinition pair =
                new GridPatternGroupDefinition(
                        true, Arrays.asList(TILE, new GridPatternItemDefinition(1, 0, 1, 1)));
        manager.addGridPatternGroupDefinition(pair);
        manager.setPatternChapterStarts(1);
        final int exact = View.MeasureSpec.makeMeasureSpec(BREADTH, View.MeasureSpec.EXACTLY);
        manager.measure(mViewport, exact, exact);
        final GridPatternGroup prefix = manager.getLayoutCell(0);
        assertThat(prefix.getNumberOfItems()).isOne();
        assertThat(prefix.getHeight()).isEqualTo(BREADTH);
        assertThat(manager.getLayoutCell(1).getNumberOfItems()).isEqualTo(2);

        manager.setGridPatternGroupDefinitions(Collections.emptyList());
        assertThat(manager.getCellCount()).isEqualTo(5);
        assertThat(manager.getCollectionLine(5)).isEqualTo(5);
        assertThat(manager.getLayoutCell(1).getNumberOfItems()).isOne();
        manager.addGridPatternGroupDefinition(pair);
        assertThat(manager.getCellCount()).isEqualTo(3);
        assertThat(manager.getLayoutCell(1).getNumberOfItems()).isEqualTo(2);
    }

    @Test
    public void adapterGrowthReusesTheMeasuredChapterTemplatesUntilTheBreadthChanges() {
        final GridPatternLayoutManager manager = manager(LAST);
        final PatternFixture.ResizableAdapter rows =
                new PatternFixture.ResizableAdapter(mContext, LAST);
        mRecycler.setAdapter(rows);
        final GridPatternGroupDefinition single =
                new GridPatternGroupDefinition(true, Collections.singletonList(TILE));
        for (int i = 0; i < 32; i++) manager.addGridPatternGroupDefinition(single);
        manager.setPatternChapterStarts(17, 100_000);
        final int exact = View.MeasureSpec.makeMeasureSpec(BREADTH, View.MeasureSpec.EXACTLY);
        manager.measure(mViewport, exact, exact);
        assertThat(manager.getIndexedCellStart(manager.getCellCount()))
                .isEqualTo((long) LAST * BREADTH);

        mViewport.mBreadthReads = 0;
        rows.setCount(100_005);
        assertThat(manager.getIndexedCellStart(manager.getCellCount()))
                .isEqualTo(100_005L * BREADTH);
        assertThat(mViewport.mBreadthReads).isOne();
        mViewport.resize(2 * BREADTH);
        assertThat(manager.getIndexedCellStart(manager.getCellCount()))
                .isEqualTo(100_005L * 2 * BREADTH);
    }

    @Test
    public void enteringADeepGroupReadsOnlyOneRepetition() throws ReflectiveOperationException {
        final GridPatternLayoutManager manager = manager(LAST + 1);
        final GridPatternGroupDefinition definition =
                new GridPatternGroupDefinition(true, Collections.singletonList(TILE));
        manager.addGridPatternGroupDefinition(definition);
        final CountingReads reads = countDefinitions(manager);
        final GridPatternGroup group = manager.getCell(LAST);
        assertThat(group.getView(0).getTag()).isEqualTo(LAST);
        assertThat(reads.mReads).isOne();
    }

    private static CountingReads countDefinitions(final GridPatternLayoutManager manager)
            throws ReflectiveOperationException {
        final Field chaptersField = GridPatternLayoutManager.class.getDeclaredField("mChapters");
        chaptersField.setAccessible(true);
        final Object chapters = chaptersField.get(manager);
        final Field definitions = chapters.getClass().getDeclaredField("mDefinitions");
        definitions.setAccessible(true);
        final CountingReads reads = new CountingReads((List<?>) definitions.get(chapters));
        definitions.set(chapters, reads);
        return reads;
    }

    @Test
    public void findingTheLastGroupOfALongRepetitionReadsOnlyItsDefinition()
            throws ReflectiveOperationException {
        final int groups = 512;
        final GridPatternLayoutManager manager = manager(groups * 20);
        final GridPatternGroupDefinition single =
                new GridPatternGroupDefinition(true, Collections.singletonList(TILE));
        for (int index = 0; index < groups; index++) manager.addGridPatternGroupDefinition(single);
        final CountingReads reads = countDefinitions(manager);
        final int position = groups * 10 - 1;
        final GridPatternGroup group = manager.getCell(position);
        assertThat(group.getView(0).getTag()).isEqualTo(position);
        assertThat(reads.mReads).isOne();
    }

    @Test
    public void retainedTileGeometryIsSharedAcrossRepetitionsAndFollowsTheAvailableBreadth() {
        final GridPatternLayoutManager manager = manager(6);
        final GridPatternItemDefinition lower = new GridPatternItemDefinition(1, 0, 1, 1);
        manager.addGridPatternGroupDefinition(
                new GridPatternGroupDefinition(true, Arrays.asList(TILE, lower)));
        final GridPatternGroup first = manager.getCell(0);
        final GridPatternGroup second = manager.getCell(2);
        assertThat(first.getHeight()).isEqualTo(600);
        mViewport.mBreadthReads = 0;
        manager.layoutCell(second, 0, 600, 2, BREADTH, 0);
        assertThat(second.getHeight()).isEqualTo(600);
        assertThat(second.getView(1).getTop()).isEqualTo(300);
        assertThat(mViewport.mBreadthReads).isLessThanOrEqualTo(4);
        mViewport.setPadding(40, 0, 60, 0);
        assertThat(first.getHeight()).isEqualTo(400);
        mViewport.resize(250);
        manager.layoutCell(second, 0, 300, 2, 150, 0);
        assertThat(second.getView(1).getTop()).isEqualTo(150);
        assertThat(second.getHeight()).isEqualTo(300);
    }

    @Test
    public void readingCollectionMetadataKeepsTheCompiledPattern() {
        final GridPatternLayoutManager manager = manager(8);
        final GridPatternGroupDefinition pair =
                new GridPatternGroupDefinition(true, Arrays.asList(TILE, TILE));
        manager.addGridPatternGroupDefinition(pair);
        final GridPatternGroup group = manager.getCell(2);
        final Rect bounds = new Rect();
        manager.getItemBoundsInCell(3, bounds);
        mViewport.mBreadthReads = 0;
        assertThat(group.getHeight()).isEqualTo(BREADTH);
        assertThat(mViewport.mBreadthReads).isOne();
        assertThat(bounds).isEqualTo(new Rect(0, 0, 1, 1));
    }

    @Test
    public void finalPartialGroupNearTheIntegerLimitOnlyObtainsRealPositions() {
        final GridPatternLayoutManager manager = manager(Integer.MAX_VALUE);
        manager.addGridPatternGroupDefinition(
                new GridPatternGroupDefinition(true, Arrays.asList(TILE, TILE, TILE, TILE)));
        final int first = Integer.MAX_VALUE - 3;
        final GridPatternGroup group = manager.getCell(first);
        assertThat(group.getNumberOfItems()).isEqualTo(3);
        assertThat(group.getView(2).getTag()).isEqualTo(Integer.MAX_VALUE - 1);
    }

    @Test
    public void viewportMeasurementKeepsCustomOffsetsAndSizesSeparateFromTheLogicalSnapshot() {
        mViewport.resize(BREADTH);
        final GridPatternGroupDefinition source =
                new GridPatternGroupDefinition(true, Arrays.asList(TILE, TILE));
        final GridPatternGroupDefinition custom = new CustomMeasurements(source);
        final PatternGeometry measured = custom.geometry(mViewport, 0, 1f);
        final PatternGeometry.Tile second = measured.tile(1);
        assertThat(second.mWidth).isEqualTo(24);
        assertThat(second.mHeight).isEqualTo(18);
        assertThat(second.mOccupiedWidth).isEqualTo(29);
        assertThat(second.mOccupiedHeight).isEqualTo(25);
        final PatternGeometry logical = custom.geometry(BREADTH, 0, 1f);
        assertThat(logical.tile(1).mWidth).isEqualTo(BREADTH);
        assertThat(logical.tile(1).mHeight).isEqualTo(BREADTH);
        assertThat(custom.geometry(mViewport, 0, 1f)).isSameAs(measured);
    }

    private static final class CustomMeasurements extends GridPatternGroupDefinition {
        private CustomMeasurements(final GridPatternGroupDefinition source) {
            super(source, true);
        }

        @Override
        public int getItemWidth(
                final ViewGroup parent, final int spacing, final float ratio, final int index) {
            return 23 + index;
        }

        @Override
        public int getItemHeight(
                final ViewGroup parent, final int spacing, final float ratio, final int index) {
            return 17 + index;
        }

        @Override
        public int getLeftOffset(
                final ViewGroup parent, final int spacing, final float ratio, final int index) {
            return 5 * index;
        }

        @Override
        public int getTopOffset(
                final ViewGroup parent, final int spacing, final float ratio, final int index) {
            return 7 * index;
        }
    }

    private static final class CountingViewport extends FrameLayout {
        private int mBreadthReads;

        private CountingViewport(final Context context) {
            super(context);
        }

        private void resize(final int breadth) {
            final int exact = View.MeasureSpec.makeMeasureSpec(breadth, View.MeasureSpec.EXACTLY);
            measure(exact, exact);
        }

        @Override
        public int getPaddingLeft() {
            mBreadthReads++;
            return super.getPaddingLeft();
        }
    }

    private static final class CountingReads extends AbstractList<Object> {
        private final List<?> mValues;
        private int mReads;

        private CountingReads(final List<?> values) {
            mValues = values;
        }

        @Override
        public int size() {
            return mValues.size();
        }

        @Override
        public Object get(final int position) {
            mReads++;
            return mValues.get(position);
        }
    }
}
