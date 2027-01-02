// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AdapterViewSurfaceTest.SurfaceListView;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class IndexedListLayoutManagerTest extends IndexedListLayoutManagerTestSupport {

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
            assertThat(second.mReads).isBetween(1, second.mCount - 1);
            final int afterFirstJump = second.mReads;
            assertThat(first.mBinds + second.mBinds).isLessThanOrEqualTo(8);
            scroll(indexed, -3000);
            scroll(measured, -3000);
            assertSameWindow(measured, indexed);
            assertThat(first.mReads).isEqualTo(first.mCount);
            assertThat(second.mReads).isBetween(afterFirstJump + 1, second.mCount - 1);
            final int afterSecondJump = second.mReads;
            second.mGeneration++;
            second.mLarge = 307;
            measuredSecond.mLarge = 307;
            scroll(indexed, -5800);
            scroll(measured, -5800);
            assertSameWindow(measured, indexed);
            assertThat(first.mReads).isEqualTo(2 * first.mCount);
            assertThat(second.mReads).isGreaterThan(afterSecondJump);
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

    @Test
    public void finiteVariableRowsMatchMeasuredWalkInBothDirectionsAndAtBothEndpoints() {
        assertFiniteJumps(R.layout.counting_list_view, false);
        assertFiniteJumps(R.layout.counting_vertical_list_view, true);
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
        indexed.mUnknown = 20;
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
        indexed.mWrongFrom = 0;
        indexed.mWrongTo = Integer.MAX_VALUE;
        indexed.mGeneration++;
        indexed.mBinds = 0;
        scroll(oracle, -1234);
        scroll(list, -1234);
        assertSameWindow(oracle, list);
        assertThat(indexed.mReads).isGreaterThan(reads);
        assertThat(indexed.mBinds).isGreaterThan(25);
        indexed.mWrongFrom = -1;
        indexed.mWrongTo = -1;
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
        assertThat(reads).isBetween(60, 120);
        list.getChildAt(0).requestLayout();
        layout(list, 192);
        scroll(list, -3000);
        assertThat(rows.mReads).isGreaterThanOrEqualTo(reads + 140);
        final int rebuilt = rows.mReads;
        layout(list, 256);
        scroll(list, -3000);
        assertThat(rows.mReads).isGreaterThanOrEqualTo(rebuilt + 210);
    }

    @Test
    public void aHugeVirtualAdapterMaterializesLazilyAndRefusesCircularFullTableScan() {
        final ExactRows rows = new ExactRows(false);
        rows.mCount = Integer.MAX_VALUE;
        final Rows measured = new Rows(false);
        measured.mCount = Integer.MAX_VALUE;
        final CountingListView list = list(R.layout.counting_list_view, rows);
        final CountingListView oracle = list(R.layout.counting_list_view, measured);
        rows.mBinds = 0;
        scroll(oracle, -4000);
        scroll(list, -4000);
        assertSameWindow(oracle, list);
        assertThat(rows.mBinds).isLessThanOrEqualTo(8);
        assertThat(rows.mReads).isBetween(95, 130);

        final ExactRows circularRows = new ExactRows(false);
        circularRows.mCount = Integer.MAX_VALUE;
        final CountingListView circularList =
                list(R.layout.counting_circular_list_view, circularRows);
        circularRows.mBinds = 0;
        scroll(circularList, -4000);
        assertThat(circularRows.mBinds).isGreaterThan(90);
        assertThat(circularRows.mReads).isZero();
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
        final int readsBeforeUnmaterializedChange = indexed.mReads;
        measured.mLarge = 83;
        indexed.mLarge = 83;
        measured.notifyItemRangeChanged(83, 1, "size");
        indexed.notifyItemRangeChanged(83, 1, "size");
        assertThat(indexed.mReads).isEqualTo(readsBeforeUnmaterializedChange);
        indexed.mBinds = 0;
        scroll(oracle, -7000);
        scroll(list, -7000);
        assertSameWindow(oracle, list);
        assertThat(indexed.mReads).isLessThan(indexed.mCount);
        assertThat(indexed.mBinds).isLessThanOrEqualTo(8);

        // Changing a single already-materialized offscreen row re-reads ONLY that row.
        final int readsBeforeMaterializedChange = indexed.mReads;
        measured.mLarge = 42;
        indexed.mLarge = 42;
        measured.notifyItemRangeChanged(83, 1, "size");
        indexed.notifyItemRangeChanged(83, 1, "size");
        measured.notifyItemRangeChanged(42, 1, "size");
        indexed.notifyItemRangeChanged(42, 1, "size");
        assertThat(indexed.mReads).isEqualTo(readsBeforeMaterializedChange + 2);
        indexed.mBinds = 0;
        scroll(oracle, 7700);
        scroll(list, 7700);
        assertSameWindow(oracle, list);
        assertThat(indexed.mReads).isEqualTo(readsBeforeMaterializedChange + 2);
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
        indexed.mBinds = 0;
        scroll(list, 6_003);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() * 2 + 4);
        indexed.mBinds = 0;
        scroll(oracle, -1000);
        scroll(list, -1000);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 2);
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
            missingSearchPrefixesReplayWhileSingleRowDestinationContradictionPatchesBoundedly() {
        for (final boolean missing : new boolean[] {true, false}) {
            final PrefixRows indexed = new PrefixRows(false);
            final Rows measured = new Rows(false);
            measured.mCount = Integer.MAX_VALUE;
            final CountingListView list = list(R.layout.counting_list_view, indexed);
            final CountingListView oracle = list(R.layout.counting_list_view, measured);
            scroll(oracle, -48_013);
            indexed.mMissingMiddle = missing;
            indexed.mWrongBoundary = missing ? -1 : oracle.getPositionForView(oracle.getChildAt(2));
            indexed.mBinds = 0;
            scroll(list, -48_013);
            assertSameWindow(oracle, list);
            if (missing) {
                assertThat(indexed.mBinds).isGreaterThan(900);
            } else {
                assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 4);
            }
        }
    }

    @Test
    public void singleRowStalePrefixContradictionsPatchWithoutFullReplayOnEitherAxis() {
        for (final boolean vertical : new boolean[] {false, true}) {
            for (final boolean atSource : new boolean[] {true, false}) {
                final int resource =
                        vertical
                                ? R.layout.counting_vertical_list_view
                                : R.layout.counting_list_view;
                final Rows measured = new Rows(vertical);
                final PrefixRows indexed = new PrefixRows(vertical);
                measured.mCount = indexed.mCount;
                final CountingListView oracle = list(resource, measured);
                final CountingListView list = list(resource, indexed);
                indexed.mWrongBoundary = atSource ? 1 : 1201;
                indexed.mBinds = 0;
                scroll(oracle, -48_013);
                scroll(list, -48_013);
                assertSameWindow(oracle, list);
                assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 4);
                for (final int delta : new int[] {24_991, 23_022, -48_013, 48_013}) {
                    indexed.mBinds = 0;
                    scroll(oracle, delta);
                    scroll(list, delta);
                    assertSameWindow(oracle, list);
                    assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 4);
                }
            }
        }
    }

    @Test
    public void programmaticJumpsRejectColdAndLatePrefixDriftInATallWindow() {
        assertDriftingJumps(true, 1_000);
    }

    @Test
    public void programmaticJumpsRejectColdAndLatePrefixDriftInAShortWindow() {
        assertDriftingJumps(true, 128);
    }

    @Test
    public void inputJumpsRejectColdAndLatePrefixDriftAcrossWindowSizes() {
        assertDriftingJumps(false, 128);
        assertDriftingJumps(false, 1_000);
    }

    @Test
    public void disjointWindowsWithOnlyOneRowStillDetectPrefixDrift() {
        assertDriftingJumps(true, 24);
        assertDriftingJumps(false, 24);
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

    private void assertDriftingJumps(final boolean programmatic, final int viewport) {
        for (final int count : new int[] {1_000_003, Integer.MAX_VALUE}) {
            for (final boolean vertical : new boolean[] {true, false}) {
                final FrameLayout root = new FrameLayout(mActivity);
                mActivity.setContentView(root);
                final Rows measured = new Rows(vertical);
                measured.mCount = count;
                final SurfaceListView oracle = attachWindow(root, measured, viewport);
                for (final boolean cold : new boolean[] {true, false}) {
                    final PrefixRows rows = new PrefixRows(vertical);
                    rows.mCount = count;
                    rows.mDriftPerRow = cold ? 10 : 0;
                    final SurfaceListView list = attachWindow(root, rows, viewport);
                    rows.mDriftPerRow = 10;
                    assertDriftingRoundTrip(oracle, list, rows, programmatic);
                    root.removeView(list);
                }
            }
        }
    }
}
