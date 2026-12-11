// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class IndexedListLayoutManagerTest {
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();

    @Test
    public void nestedSectionExtentsMatchMeasuredRowsWithoutBindingTheSkippedWindow() {
        for (final boolean vertical : new boolean[] {false, true}) {
            final int resource =
                    vertical ? R.layout.counting_vertical_list_view : R.layout.counting_list_view;
            final ExactRows first = new ExactRows(vertical);
            final ExactRows second = new ExactRows(vertical);
            first.mCount = 30;
            second.mCount = 400;
            final Rows measuredFirst = new Rows(vertical);
            final Rows measuredSecond = new Rows(vertical);
            measuredFirst.mCount = first.mCount;
            measuredSecond.mCount = second.mCount;
            final CountingListView indexed = list(resource, chapters(first, second));
            final CountingListView measured =
                    list(resource, chapters(measuredFirst, measuredSecond));
            first.mBinds = 0;
            second.mBinds = 0;
            scroll(indexed, -4200);
            scroll(measured, -4200);
            assertSameWindow(measured, indexed);
            assertThat(first.mReads).isEqualTo(first.mCount);
            assertThat(second.mReads).isEqualTo(second.mCount);
            assertThat(first.mBinds + second.mBinds).isLessThanOrEqualTo(8);
            scroll(indexed, -3000);
            scroll(measured, -3000);
            assertSameWindow(measured, indexed);
            assertThat(second.mReads).isEqualTo(second.mCount);
            second.mGeneration++;
            second.mLarge = 307;
            measuredSecond.mLarge = 307;
            scroll(indexed, -5800);
            scroll(measured, -5800);
            assertSameWindow(measured, indexed);
            assertThat(second.mReads).isEqualTo(2 * second.mCount);
        }
    }

    @Test
    public void uniformChaptersKeepTheFixedIndexAboveTheVariableSizeLimit() {
        final FixedRows first = new FixedRows(false, 32);
        final FixedRows second = new FixedRows(false, 32);
        first.mCount = 30_000;
        second.mCount = 70_000;
        final Rows empty = new Rows(false);
        empty.mCount = 0;
        final SectionAdapter sections = chapters(first, second);
        final SectionAdapter all = chapters(empty, sections);
        final CountingListView list = list(R.layout.counting_list_view, all);
        first.mBinds = 0;
        second.mBinds = 0;
        final int origin = list.mLayoutManager.getViewForPosition(0).getLeft();
        scroll(list, -32 * 60_000);
        assertThat(list.mLayoutManager.getViewForPosition(60_000).getLeft()).isEqualTo(origin);
        assertThat(first.mBinds + second.mBinds).isLessThanOrEqualTo(12);
    }

    @Test
    public void unobservedChaptersForwardFixedAndVariableMetadataUsingLiveLocalPositions() {
        final FixedRows fixed = new FixedRows(true, 25);
        fixed.mCount = 2;
        final ExactRows variable = new ExactRows(true);
        final SectionAdapter sections = chapters(fixed, variable);
        final android.widget.FrameLayout viewport = new android.widget.FrameLayout(mActivity);
        assertThat(sections.getFixedItemExtent(viewport, true)).isZero();
        assertThat(sections.getItemExtent(1, viewport, true)).isEqualTo(25);
        assertThat(sections.getItemExtent(2, viewport, true)).isEqualTo(32);
        assertThat(sections.getItemExtent(3, viewport, true)).isEqualTo(48);
        final long original = sections.getItemExtentGeneration(viewport, true);
        assertThat(sections.getItemExtentGeneration(viewport, true)).isEqualTo(original);
        fixed.mSize = 36;
        final long resized = sections.getItemExtentGeneration(viewport, true);
        assertThat(resized).isNotEqualTo(original);
        fixed.mCount++;
        assertThat(sections.getItemExtentGeneration(viewport, true)).isNotEqualTo(resized);
        assertThat(sections.getItemExtent(2, viewport, true)).isEqualTo(36);
        assertThat(sections.getItemExtent(3, viewport, true)).isEqualTo(32);
        variable.mUnknown = 0;
        assertThat(sections.getItemExtent(3, viewport, true)).isZero();
        sections.removeSection(0);
        assertThat(sections.getItemExtent(1, viewport, true)).isEqualTo(48);
        assertThat(fixed.mBinds + variable.mBinds).isZero();
    }

    @Test
    public void mixedFixedChaptersRebuildAnOffscreenSizeChangeWithoutNotification() {
        final FixedRows first = new FixedRows(false, 32);
        final FixedRows second = new FixedRows(false, 48);
        final SectionAdapter sections = chapters(first, second);
        final CountingListView list = list(R.layout.counting_list_view, sections);
        final int origin = list.mLayoutManager.getViewForPosition(0).getLeft();
        scroll(list, -32 * 800);
        assertThat(list.mLayoutManager.getViewForPosition(800).getLeft()).isEqualTo(origin);
        second.mSize = 96;
        scroll(list, -(32 * 200 + 96 * 300));
        assertThat(list.mLayoutManager.getViewForPosition(1300).getLeft()).isEqualTo(origin);
    }

    private static SectionAdapter chapters(final BaseAdapter first, final BaseAdapter second) {
        final SectionAdapter nested = new SectionAdapter(second.getViewTypeCount(), false);
        nested.insertSection(0, second);
        final SectionAdapter chapters =
                new SectionAdapter(first.getViewTypeCount() + nested.getViewTypeCount(), false);
        chapters.insertSection(0, first);
        chapters.insertSection(1, nested);
        return chapters;
    }

    @Test
    public void finiteVariableRowsMatchMeasuredWalkInBothDirectionsAndAtBothEndpoints() {
        assertFiniteJumps(R.layout.counting_list_view, false);
        assertFiniteJumps(R.layout.counting_vertical_list_view, true);
    }

    private void assertFiniteJumps(final int resource, final boolean vertical) {
        final Rows measured = new Rows(vertical);
        final ExactRows indexed = new ExactRows(vertical);
        final CountingListView oracle = list(resource, measured);
        final CountingListView list = list(resource, indexed);
        assertThat(indexed.mReads).isZero();
        for (final int delta : new int[] {-17933, 12498, -40000, 40000}) {
            indexed.mBinds = 0;
            scroll(oracle, delta);
            scroll(list, delta);
            assertSameWindow(oracle, list);
            assertThat(indexed.mBinds).isLessThanOrEqualTo(12);
        }
        assertThat(indexed.mReads).isEqualTo(indexed.getCount());
    }

    @Test
    public void circularJumpsUseTheWholeVariablePeriodAndWarmIndex() {
        final ExactRows rows = new ExactRows(false);
        rows.mCount = 500;
        final CountingListView list = list(R.layout.counting_circular_list_view, rows);
        final Rows oracleRows = new Rows(false);
        oracleRows.mCount = rows.mCount;
        final CountingListView oracle = list(R.layout.counting_circular_list_view, oracleRows);
        final int cycle = rows.mCount / 2 * (32 + 48);
        scroll(oracle, -149);
        scroll(list, -100 * cycle - 149);
        assertSameWindow(oracle, list);
        rows.mBinds = 0;
        scroll(oracle, 232);
        scroll(list, 25 * cycle + 232);
        assertSameWindow(oracle, list);
        assertThat(rows.mBinds).isLessThanOrEqualTo(8);
        assertThat(rows.mReads).isEqualTo(rows.mCount);
    }

    @Test
    public void unknownOrContradictoryMetadataUsesMeasuredRowsAndRetriesAfterNotification() {
        final Rows measured = new Rows(false);
        final ExactRows indexed = new ExactRows(false);
        indexed.mUnknown = 300;
        final CountingListView oracle = list(R.layout.counting_list_view, measured);
        final CountingListView list = list(R.layout.counting_list_view, indexed);
        scroll(oracle, -1234);
        scroll(list, -1234);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isGreaterThan(25);
        final int reads = indexed.mReads;
        scroll(oracle, -1234);
        scroll(list, -1234);
        assertSameWindow(oracle, list);
        assertThat(indexed.mReads).isEqualTo(reads);
        indexed.mUnknown = -1;
        indexed.mWrong = list.getPositionForView(list.getChildAt(0));
        indexed.mGeneration++;
        scroll(oracle, -1234);
        scroll(list, -1234);
        assertSameWindow(oracle, list);
        assertThat(indexed.mReads).isGreaterThan(reads);
        indexed.mWrong = -1;
        indexed.notifyItemRangeChanged(800, 1, null);
        indexed.mBinds = 0;
        scroll(oracle, -1234);
        scroll(list, -1234);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isLessThanOrEqualTo(8);
    }

    @Test
    public void childLayoutRequestAndViewportResizeInvalidateAnIndexDespiteStableGeneration() {
        final ExactRows rows = new ExactRows(false);
        final CountingListView list = list(R.layout.counting_list_view, rows);
        scroll(list, -3000);
        final int reads = rows.mReads;
        list.getChildAt(0).requestLayout();
        layout(list, 192);
        scroll(list, -3000);
        assertThat(rows.mReads).isGreaterThanOrEqualTo(reads + rows.mCount);
        final int rebuilt = rows.mReads;
        layout(list, 256);
        scroll(list, -3000);
        assertThat(rows.mReads).isGreaterThanOrEqualTo(rebuilt + rows.mCount);
    }

    @Test
    public void aHugeVirtualAdapterUsesMeasuredWalkWithoutAllocatingPerItemMetadata() {
        final ExactRows rows = new ExactRows(false);
        rows.mCount = Integer.MAX_VALUE;
        final CountingListView list = list(R.layout.counting_list_view, rows);
        rows.mBinds = 0;
        scroll(list, -4000);
        assertThat(rows.mBinds).isGreaterThan(90);
        assertThat(rows.mReads).isZero();
    }

    @Test
    public void circularPrefixesRemainExactBeyondTheIntegerPixelRange() {
        final ExactRows rows = new ExactRows(false);
        rows.mCount = 60_000;
        rows.mScale = 1500;
        final CountingListView list = list(R.layout.counting_circular_list_view, rows);
        final int start = list.mLayoutManager.getViewForPosition(0).getLeft();
        rows.mBinds = 0;
        for (int jump = 0; jump < 3; jump++) scroll(list, -1_200_000_000);
        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(list.mLayoutManager.getViewForPosition(0).getLeft()).isEqualTo(start);
        assertThat(rows.mReads).isEqualTo(rows.mCount);
        assertThat(rows.mBinds).isLessThanOrEqualTo(6);
    }

    @Test
    public void changedOffscreenSizeUpdatesTheNextPixelDestinationAfterAPayload() {
        final Rows measured = new Rows(false);
        final ExactRows indexed = new ExactRows(false);
        final CountingListView oracle = list(R.layout.counting_list_view, measured);
        final CountingListView list = list(R.layout.counting_list_view, indexed);
        scroll(oracle, -700);
        scroll(list, -700);
        measured.mLarge = 83;
        indexed.mLarge = 83;
        measured.notifyItemRangeChanged(83, 1, "size");
        indexed.notifyItemRangeChanged(83, 1, "size");
        indexed.mBinds = 0;
        scroll(oracle, -7000);
        scroll(list, -7000);
        assertSameWindow(oracle, list);
        assertThat(indexed.mReads).isEqualTo(2 * indexed.mCount);
        assertThat(indexed.mBinds).isLessThanOrEqualTo(8);
    }

    @Test
    public void
            reverseJumpThatFirstObservesTheWrongDestinationExtentUsesMeasuredGeometryImmediately() {
        final Rows measured = new Rows(false);
        final ExactRows indexed = new ExactRows(false);
        final CountingListView oracle = list(R.layout.counting_list_view, measured);
        final CountingListView list = list(R.layout.counting_list_view, indexed);
        scroll(oracle, -10_000);
        scroll(list, -10_000);
        scroll(oracle, 6_003);
        final int lastIndex = oracle.getChildCount() - 1;
        indexed.mWrong = oracle.getPositionForView(oracle.getChildAt(lastIndex));
        indexed.mGeneration++;
        scroll(list, 6_003);
        assertSameWindow(oracle, list);
        indexed.mBinds = 0;
        scroll(oracle, -1000);
        scroll(list, -1000);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isGreaterThan(20);
    }

    @Test
    public void applicationIndexUsesLogarithmicQueriesAndFullWidthTotalsOnBothAxes() {
        for (final boolean vertical : new boolean[] {false, true}) {
            final int resource =
                    vertical ? R.layout.counting_vertical_list_view : R.layout.counting_list_view;
            final PrefixRows indexed = new PrefixRows(vertical);
            final Rows measured = new Rows(vertical);
            measured.mCount = Integer.MAX_VALUE;
            final CountingListView list = list(resource, indexed);
            final CountingListView oracle = list(resource, measured);
            for (final int delta : new int[] {-48_013, 36_001, -42_006}) {
                indexed.mBinds = 0;
                indexed.mPrefixes = 0;
                scroll(oracle, delta);
                scroll(list, delta);
                assertSameWindow(oracle, list);
                assertThat(indexed.mPrefixes).isBetween(1, 128);
                assertThat(indexed.mBinds).isLessThan(12);
            }
        }
    }

    @Test
    public void
            missingSearchPrefixesAndMeasuredDestinationDisagreementsReplayTheOriginalDistance() {
        for (final boolean missing : new boolean[] {true, false}) {
            final PrefixRows indexed = new PrefixRows(false);
            final Rows measured = new Rows(false);
            measured.mCount = Integer.MAX_VALUE;
            final CountingListView list = list(R.layout.counting_list_view, indexed);
            final CountingListView oracle = list(R.layout.counting_list_view, measured);
            scroll(oracle, -48_013);
            indexed.mMissingMiddle = missing;
            indexed.mWrongBoundary = missing ? -1 : oracle.getPositionForView(oracle.getChildAt(2));
            scroll(list, -48_013);
            assertSameWindow(oracle, list);
            assertThat(indexed.mBinds).isGreaterThan(900);
        }
    }

    @Test
    public void aNestedCatalogSumsFixedAndIndexedSectionsAndHonorsMissingOrChangedChildren() {
        final SectionAdapter root = new SectionAdapter(4, false);
        final SectionAdapter nested = new SectionAdapter(2, false);
        final FixedRows first = new FixedRows(false, 44);
        first.mCount = 3;
        final PrefixRows tail = new PrefixRows(false);
        tail.mCount = 100_000;
        nested.insertSection(0, tail);
        root.insertSection(0, first);
        root.insertSection(1, nested);
        final CountingListView host = list(R.layout.counting_list_view, root);
        assertThat(root.getItemExtentPrefix(5, host, false)).isEqualTo(3L * 44 + 80);
        assertThat(root.getItemExtentPrefix(3, host, false)).isEqualTo(132);
        assertThat(root.getItemExtentPrefix(100_004, host, false)).isEqualTo(-1);
        tail.mRemoveFrom = nested;
        assertThat(root.getItemExtentPrefix(5, host, false)).isEqualTo(-1);
        assertThat(root.getSectionCount()).isEqualTo(2);
        assertThat(nested.getSectionCount()).isZero();
    }

    @Test
    public void onlyTheFirstDisjointMoveAtTheCapBuysTheBoundedColdTable() {
        final ExactRows capped = new ExactRows(false);
        capped.mCount = 65_536;
        final CountingListView list = list(R.layout.counting_list_view, capped);
        scroll(list, -1);
        assertThat(capped.mReads).isZero();
        scroll(list, -801);
        assertThat(capped.mReads).isEqualTo(65_536);
        scroll(list, -801);
        assertThat(capped.mReads).isEqualTo(65_536);
        final ExactRows beyond = new ExactRows(false);
        beyond.mCount = 65_537;
        list.setAdapter(beyond);
        layout(list, 192);
        scroll(list, -801);
        assertThat(beyond.mReads).isZero();
        assertThat(beyond.mBinds).isGreaterThan(15);
    }

    @Test
    public void moveAndRtlLayoutEachStartANewPrefixGeneration() {
        mActivity.getApplicationInfo().flags |=
                android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
        final Rows measured = new Rows(false);
        final ExactRows indexed = new ExactRows(false);
        final CountingListView oracle = list(R.layout.counting_list_view, measured);
        final CountingListView list = list(R.layout.counting_list_view, indexed);
        scroll(oracle, -3000);
        scroll(list, -3000);
        indexed.mFirstMovedTo = 275;
        measured.mFirstMovedTo = 275;
        measured.notifyItemRangeMoved(0, 275, 1);
        indexed.notifyItemRangeMoved(0, 275, 1);
        layout(list, 192);
        layout(oracle, 192);
        scroll(oracle, -5400);
        scroll(list, -5400);
        assertSameWindow(oracle, list);
        assertThat(indexed.mReads).isEqualTo(2 * indexed.mCount);
        oracle.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        list.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layout(oracle, 192);
        layout(list, 192);
        assertThat(list.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        scroll(oracle, 5100);
        scroll(list, 5100);
        assertSameWindow(oracle, list);
        assertThat(indexed.mReads).isEqualTo(3 * indexed.mCount);
    }

    private CountingListView list(final int resource, final BaseAdapter rows) {
        final CountingListView list = (CountingListView) View.inflate(mActivity, resource, null);
        list.setAdapter(rows);
        layout(list, 192);
        return list;
    }

    private static void layout(final View list, final int width) {
        list.forceLayout();
        list.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(128, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, width, 128);
    }

    private static void scroll(final AbstractAdapterView<?, ?> list, final int delta) {
        list.scrollForInput(delta);
    }

    private static void assertSameWindow(
            final CountingListView oracle, final CountingListView list) {
        assertThat(list.getChildCount()).isEqualTo(oracle.getChildCount());
        for (int index = 0; index < list.getChildCount(); index++) {
            final View row = list.getChildAt(index);
            final View expected = oracle.getChildAt(index);
            assertThat(list.getPositionForView(row)).isEqualTo(oracle.getPositionForView(expected));
            assertThat(row.getLeft()).isEqualTo(expected.getLeft());
            assertThat(row.getTop()).isEqualTo(expected.getTop());
            assertThat(row.getRight()).isEqualTo(expected.getRight());
            assertThat(row.getBottom()).isEqualTo(expected.getBottom());
        }
    }

    private static class Rows extends IncrementalAdapter {
        final boolean mVertical;
        int mCount = 1000;
        int mBinds;
        int mScale = 1;
        int mLarge = -1;
        int mFirstMovedTo = -1;

        Rows(final boolean vertical) {
            mVertical = vertical;
        }

        int extent(final int position) {
            final int original =
                    position == mFirstMovedTo
                            ? 0
                            : position < mFirstMovedTo ? position + 1 : position;
            return (original % 2 == 0 ? 32 : 48) * mScale + (position == mLarge ? 577 : 0);
        }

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
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            mBinds++;
            final View row = reusable == null ? new View(parent.getContext()) : reusable;
            final int size = extent(position);
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(mVertical ? 48 : size, mVertical ? size : 48));
            return row;
        }
    }

    private static final class FixedRows extends Rows implements FixedItemExtentProvider {
        private int mSize;

        FixedRows(final boolean vertical, final int size) {
            super(vertical);
            mSize = size;
        }

        @Override
        int extent(final int position) {
            return mSize;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            assertThat(vertical).isEqualTo(mVertical);
            return mSize;
        }
    }

    private static final class PrefixRows extends Rows implements ItemExtentProvider {
        private int mPrefixes;
        private boolean mMissingMiddle;
        private int mWrongBoundary = -1;
        private SectionAdapter mRemoveFrom;

        PrefixRows(final boolean vertical) {
            super(vertical);
            mCount = Integer.MAX_VALUE;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            return extent(position);
        }

        @Override
        public long getItemExtentPrefix(
                final int end, final ViewGroup viewport, final boolean vertical) {
            assertThat(vertical).isEqualTo(mVertical);
            mPrefixes++;
            if (mRemoveFrom != null) {
                final SectionAdapter parent = mRemoveFrom;
                mRemoveFrom = null;
                parent.removeSection(0);
            }
            if (mMissingMiddle && end > 2000 && end < mCount) return -1;
            return (end / 2L) * 80 + (end % 2) * 32L + (end == mWrongBoundary ? 1 : 0);
        }
    }

    private static final class ExactRows extends Rows implements ItemExtentProvider {
        private int mReads;
        private int mUnknown = -1;
        private int mWrong = -1;
        private long mGeneration;

        ExactRows(final boolean vertical) {
            super(vertical);
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            assertThat(vertical).isEqualTo(mVertical);
            mReads++;
            if (position == mUnknown) return 0;
            return extent(position) + (position == mWrong ? 1 : 0);
        }

        @Override
        public long getItemExtentGeneration() {
            return mGeneration;
        }
    }
}
