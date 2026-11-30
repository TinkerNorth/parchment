// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.graphics.Rect;
import android.view.View;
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
        final GridPatternLayoutManagerAttributes attributes =
                new GridPatternLayoutManagerAttributes(
                        false,
                        false,
                        false,
                        0,
                        SnapPosition.start,
                        false,
                        0,
                        false,
                        false,
                        true,
                        1f);
        mRecycler.setAdapter(new PatternFixture.ResizableAdapter(mContext, count));
        mViewport.resize(BREADTH);
        return new GridPatternLayoutManager(mViewport, null, mRecycler, attributes);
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
        assertThat(reads.mReads).isLessThanOrEqualTo(2);
    }

    private static CountingReads countDefinitions(final GridPatternLayoutManager manager)
            throws ReflectiveOperationException {
        final Field definitions =
                GridPatternLayoutManager.class.getDeclaredField("mGridPatternGroupDefinitions");
        definitions.setAccessible(true);
        final CountingReads reads = new CountingReads((List<?>) definitions.get(manager));
        definitions.set(manager, reads);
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
