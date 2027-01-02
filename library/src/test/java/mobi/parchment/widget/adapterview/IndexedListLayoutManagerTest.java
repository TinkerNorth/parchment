// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AdapterViewSurfaceTest.SurfaceListView;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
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

    private static final int DRIFT_JUMP = 48_013;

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

    private void assertDriftingRoundTrip(
            final SurfaceListView oracle,
            final SurfaceListView list,
            final PrefixRows rows,
            final boolean programmatic) {
        rows.mBinds = 0;
        rows.mPrefixes = 0;
        assertJump(oracle, list, programmatic, rows.mVertical, DRIFT_JUMP);
        assertThat(rows.mPrefixes).isPositive();
        assertThat(rows.mBinds).isGreaterThan(900);

        rows.mPrefixes = 0;
        for (final int distance : new int[] {-DRIFT_JUMP, DRIFT_JUMP, -DRIFT_JUMP}) {
            assertJump(oracle, list, programmatic, rows.mVertical, distance);
            assertThat(rows.mPrefixes).isZero();
        }

        rows.mDriftPerRow = 0;
        rows.mGeneration++;
        rows.mBinds = 0;
        assertJump(oracle, list, programmatic, rows.mVertical, DRIFT_JUMP);
        assertThat(rows.mPrefixes).isPositive();
        assertThat(rows.mBinds).isLessThanOrEqualTo(oracle.getChildCount() + 4);
        assertJump(oracle, list, programmatic, rows.mVertical, -DRIFT_JUMP);
    }

    private SurfaceListView attachWindow(
            final FrameLayout root, final Rows rows, final int viewport) {
        final int resource =
                rows.mVertical ? R.layout.surface_vertical_list_view : R.layout.surface_list_view;
        final SurfaceListView list = (SurfaceListView) View.inflate(mActivity, resource, null);
        list.setAdapter(rows);
        final int width = rows.mVertical ? 48 : viewport;
        final int height = rows.mVertical ? viewport : 48;
        root.addView(list, new FrameLayout.LayoutParams(width, height));
        list.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, width, height);
        return list;
    }

    private static void assertJump(
            final AbstractAdapterView<?, ?> oracle,
            final AbstractAdapterView<?, ?> list,
            final boolean programmatic,
            final boolean vertical,
            final int distance) {
        assertThat(-oracle.scrollForInput(-distance)).isEqualTo(distance);
        final int consumed =
                programmatic ? list.scrollByPixels(distance) : -list.scrollForInput(-distance);
        assertThat(consumed).isEqualTo(distance);
        final View first = oracle.getChildAt(0);
        final int firstPosition = distance > 0 ? 1_200 : 0;
        assertThat(vertical ? first.getTop() : first.getLeft()).isEqualTo(distance > 0 ? -13 : 0);
        assertSameWindow(oracle, list);
        for (int index = 0; index < list.getChildCount(); index++) {
            final View child = list.getChildAt(index);
            assertThat(list.getPositionForView(child)).isEqualTo(firstPosition + index);
        }
    }

    @Test
    public void driftAfterAnAccurateSourceStillRejectsTheSkippedDistance() {
        for (final int viewport : new int[] {1, 128}) {
            for (final int drift : new int[] {-10, 10}) {
                final FrameLayout root = new FrameLayout(mActivity);
                mActivity.setContentView(root);
                final PrefixRows rows = new PrefixRows(true);
                rows.mDriftFromRow = 10;
                rows.mDriftPerRow = drift;
                final Rows measured = new Rows(true);
                measured.mCount = rows.mCount;
                final SurfaceListView oracle = attachWindow(root, measured, viewport);
                final SurfaceListView list = attachWindow(root, rows, viewport);
                assertDriftingRoundTrip(oracle, list, rows, true);
                assertThat(rows.mExtentReads).isZero();
            }
        }
    }

    @Test
    public void aStaleBoundaryOnEitherSideOfTheGapPatchesBothSteps() {
        for (final int boundary : new int[] {1, 1_200, 1_201}) {
            final PrefixRows rows = new PrefixRows(false);
            rows.mWrongBoundary = boundary;
            assertSparseJump(rows, 1);
        }
    }

    @Test
    public void isolatedCorrectionsAtBothEndsKeepThePrefixIndex() {
        for (final int viewport : new int[] {1, 128}) {
            final PrefixRows rows = new PrefixRows(true);
            rows.mCustomPrefix = new IsolatedShifts();
            assertSparseJump(rows, viewport);
        }
    }

    private void assertSparseJump(final PrefixRows rows, final int viewport) {
        final FrameLayout root = new FrameLayout(mActivity);
        mActivity.setContentView(root);
        final Rows measured = new Rows(rows.mVertical);
        measured.mCount = rows.mCount;
        final SurfaceListView oracle = attachWindow(root, measured, viewport);
        final SurfaceListView list = attachWindow(root, rows, viewport);
        for (final int distance : new int[] {DRIFT_JUMP, -DRIFT_JUMP}) {
            rows.mBinds = 0;
            rows.mPrefixes = 0;
            assertJump(oracle, list, true, rows.mVertical, distance);
            assertThat(rows.mBinds).isLessThanOrEqualTo(list.getChildCount() + 4);
            assertThat(rows.mPrefixes).isBetween(1, 128);
            assertThat(rows.mExtentReads).isZero();
        }
    }

    private static final class IsolatedShifts implements PrefixOverride {
        @Override
        public long prefix(final int end) {
            final long exact = (end / 2L) * 80L + (end % 2) * 32L;
            final long first = end > 0 ? 10L : 0L;
            final long distant = end > 1_200 ? 10L : 0L;
            return exact + first + distant;
        }
    }

    @Test
    public void gapProbeCannotReuseTheIndexAcrossAdapterReplacement() {
        for (final boolean atSource : new boolean[] {true, false}) {
            final FrameLayout root = new FrameLayout(mActivity);
            mActivity.setContentView(root);
            final PrefixRows rows = new PrefixRows(true);
            rows.mWrongBoundary = atSource ? 1 : 1_200;
            final SurfaceListView list = attachWindow(root, rows, 1);
            final Rows replacement = new Rows(true);
            final int probe = atSource ? 1 : 1_199;
            rows.mOnBind = new ReplaceDuringProbe(probe, list, replacement);
            rows.mBinds = 0;
            list.scrollByPixels(DRIFT_JUMP);
            assertThat(list.getAdapter()).isSameAs(replacement);
            assertThat(rows.mBinds).isLessThan(8);
            assertThat(replacement.mBinds).isLessThan(8);
            list.forceLayout();
            list.measure(
                    View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1, View.MeasureSpec.EXACTLY));
            list.layout(0, 0, 48, 1);
            assertThat(list.getChildCount()).isPositive();
            assertThat(replacement.mBinds).isLessThan(8);
        }
    }

    private static final class ReplaceDuringProbe implements BindHook {
        private final int mProbe;
        private final SurfaceListView mList;
        private final Rows mReplacement;

        ReplaceDuringProbe(final int probe, final SurfaceListView list, final Rows replacement) {
            mProbe = probe;
            mList = list;
            mReplacement = replacement;
        }

        @Override
        public void onBind(final int position) {
            if (position == mProbe) {
                mList.setAdapter(mReplacement);
            }
        }
    }

    @Test
    public void backwardDisjointJumpsDetectEitherDirectionOfDrift() {
        for (final int viewport : new int[] {1, 32, 128}) {
            for (final int drift : new int[] {-10, 10}) {
                final FrameLayout root = new FrameLayout(mActivity);
                mActivity.setContentView(root);
                final PrefixRows rows = new PrefixRows(true);
                final SurfaceListView list = attachWindow(root, rows, viewport);
                assertThat(list.scrollByPixels(96_013)).isEqualTo(96_013);
                rows.mDriftFromRow = 10;
                rows.mDriftPerRow = drift;
                rows.mGeneration++;
                assertThat(list.scrollByPixels(-48_000)).isEqualTo(-48_000);
                assertThat(list.getPositionForView(list.getChildAt(0))).isEqualTo(1_200);
                assertThat(list.getChildAt(0).getTop()).isEqualTo(-13);
            }
        }
    }

    @Test
    public void everyOtherIncorrectStepStillInvalidatesTheJumpAcrossShortWindows() {
        for (final int viewport : new int[] {1, 32, 128}) {
            for (final boolean even : new boolean[] {true, false}) {
                final FrameLayout root = new FrameLayout(mActivity);
                mActivity.setContentView(root);
                final PrefixRows rows = new PrefixRows(false);
                rows.mCustomPrefix = new AlternatingShifts(even);
                final Rows measured = new Rows(false);
                measured.mCount = rows.mCount;
                final SurfaceListView oracle = attachWindow(root, measured, viewport);
                final SurfaceListView list = attachWindow(root, rows, viewport);
                rows.mBinds = 0;
                assertJump(oracle, list, true, false, DRIFT_JUMP);
                assertThat(rows.mBinds).isGreaterThan(900);
                assertThat(rows.mExtentReads).isZero();
                rows.mPrefixes = 0;
                assertJump(oracle, list, false, false, -DRIFT_JUMP);
                assertThat(rows.mPrefixes).isZero();
            }
        }
    }

    private static final class AlternatingShifts implements PrefixOverride {
        private final boolean mEven;

        AlternatingShifts(final boolean even) {
            mEven = even;
        }

        @Override
        public long prefix(final int end) {
            final long exact = (end / 2L) * 80L + (end % 2) * 32L;
            final long shifted = mEven ? (end + 1L) / 2L : end / 2L;
            return exact + 10L * shifted;
        }
    }

    @Test
    public void multiContradictionAdversarialPrefixProviderFallsBackToMeasuredReplay() {
        for (final boolean atDestination : new boolean[] {false, true}) {
            final Rows measured = new Rows(false);
            final PrefixRows indexed = new PrefixRows(false);
            measured.mCount = indexed.mCount;
            final CountingListView oracle = list(R.layout.counting_list_view, measured);
            final CountingListView list = list(R.layout.counting_list_view, indexed);
            indexed.mDriftFromRow = atDestination ? 10 : 0;
            indexed.mDriftPerRow = 10;
            indexed.mBinds = 0;
            scroll(oracle, -48_013);
            scroll(list, -48_013);
            assertSameWindow(oracle, list);
            assertThat(indexed.mBinds).isGreaterThan(900);

            indexed.mPrefixes = 0;
            indexed.mBinds = 0;
            scroll(oracle, 48_013);
            scroll(list, 48_013);
            assertSameWindow(oracle, list);
            assertThat(indexed.mPrefixes).isZero();
            assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 1);
        }
    }

    @Test
    public void rejectedPrefixesReuseOnlyContiguousMeasurementsOnEitherAxis() {
        for (final boolean vertical : new boolean[] {false, true}) {
            for (final boolean atSource : new boolean[] {false, true}) {
                assertMeasuredReturn(vertical, atSource);
            }
        }
    }

    private void assertMeasuredReturn(final boolean vertical, final boolean atSource) {
        final int resource =
                vertical ? R.layout.counting_vertical_list_view : R.layout.counting_list_view;
        final Rows measured = new Rows(vertical);
        final PrefixRows indexed = new PrefixRows(vertical);
        measured.mCount = indexed.mCount;
        measured.mLarge = 421;
        indexed.mLarge = measured.mLarge;
        final CountingListView oracle = list(resource, measured);
        final CountingListView list = list(resource, indexed);
        indexed.mMissingBoundary = atSource ? 1 : 1201;
        scroll(oracle, -48_013);
        scroll(list, -48_013);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isGreaterThan(900);
        indexed.mPrefixes = 0;
        for (final int delta : new int[] {24_991, 23_022, -48_013, 48_013}) {
            indexed.mBinds = 0;
            scroll(oracle, delta);
            scroll(list, delta);
            assertSameWindow(oracle, list);
            assertThat(indexed.mPrefixes).isZero();
            assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 1);
        }
    }

    @Test
    public void aMeasuredReturnKeepsTheSameFocusAndSelectionAsAnUnindexedList() {
        final PrefixRows indexed = new PrefixRows(false);
        indexed.mMissingBoundary = 1;
        indexed.mFocusable = true;
        final Rows measured = new Rows(false);
        measured.mCount = indexed.mCount;
        measured.mFocusable = true;

        final FocusSnapshot oracleSnapshot =
                runOnScreenFocusReturn(measured, R.layout.counting_select_on_snap_list_view);
        final FocusSnapshot indexedSnapshot =
                runOnScreenFocusReturn(indexed, R.layout.counting_select_on_snap_list_view);

        assertThat(oracleSnapshot.mFocusedPosition).isEqualTo(1);
        assertThat(indexedSnapshot.mFocusedPosition).isEqualTo(oracleSnapshot.mFocusedPosition);
        assertThat(indexedSnapshot.mFocusedBounds).isEqualTo(oracleSnapshot.mFocusedBounds);
        assertThat(oracleSnapshot.mSelectedPosition).isGreaterThanOrEqualTo(0);
        assertThat(indexedSnapshot.mSelectedPosition).isEqualTo(oracleSnapshot.mSelectedPosition);
        assertThat(indexedSnapshot.mReturnBinds)
                .isLessThanOrEqualTo(indexedSnapshot.mChildCount + 1);
        assertSameWindow(oracleSnapshot.mList, indexedSnapshot.mList);

        final PrefixRows offscreenIndexed = new PrefixRows(true);
        offscreenIndexed.mMissingBoundary = 1;
        final Rows offscreenMeasured = new Rows(true);
        offscreenMeasured.mCount = offscreenIndexed.mCount;
        final FocusSnapshot oracleOffscreen =
                runOffscreenFocusReturn(offscreenMeasured, R.layout.counting_vertical_list_view);
        final FocusSnapshot indexedOffscreen =
                runOffscreenFocusReturn(offscreenIndexed, R.layout.counting_vertical_list_view);
        assertThat(indexedOffscreen.mFocusedPosition).isEqualTo(oracleOffscreen.mFocusedPosition);
        assertThat(indexedOffscreen.mSelectedPosition).isEqualTo(oracleOffscreen.mSelectedPosition);
        assertThat(indexedOffscreen.mReturnBinds)
                .isLessThanOrEqualTo(indexedOffscreen.mChildCount + 1);
        assertSameWindow(oracleOffscreen.mList, indexedOffscreen.mList);
    }

    private FocusSnapshot runOnScreenFocusReturn(final Rows rows, final int resource) {
        final FrameLayout root = new FrameLayout(mActivity);
        mActivity.setContentView(root);
        final View outside = new View(mActivity);
        outside.setFocusableInTouchMode(true);
        root.addView(outside, new FrameLayout.LayoutParams(10, 10));
        final CountingListView list = (CountingListView) View.inflate(mActivity, resource, null);
        list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        final ShelfStateStore store = new ShelfStateStore();
        store.bind(1, list, rows);
        root.addView(list, new FrameLayout.LayoutParams(192, 128));
        layout(list, 192);
        final View rowOne = list.mLayoutManager.getViewForPosition(1);
        assertThat(rowOne).isNotNull();
        list.setSelection(1);
        layout(list, 192);
        final View selectedRowOne = list.mLayoutManager.getViewForPosition(1);
        assertThat(selectedRowOne).isNotNull();
        assertThat(selectedRowOne.requestFocusFromTouch()).isTrue();
        assertThat(outside.requestFocus()).isTrue();
        scroll(list, -4_013);
        rows.mBinds = 0;
        scroll(list, 4_013);
        final int returnBinds = rows.mBinds;
        assertThat(list.requestFocus(View.FOCUS_FORWARD)).isTrue();
        scroll(list, -12);
        final View focus = list.getFocusedChild();
        assertThat(focus).isNotNull();
        final int focusedPosition = list.getPositionForView(focus);
        final Rect focusedBounds =
                new Rect(focus.getLeft(), focus.getTop(), focus.getRight(), focus.getBottom());
        final int selectedPosition = list.getSelectedItemPosition();
        final int childCount = list.getChildCount();
        root.removeView(list);
        return new FocusSnapshot(
                list, focusedPosition, focusedBounds, selectedPosition, returnBinds, childCount);
    }

    private FocusSnapshot runOffscreenFocusReturn(final Rows rows, final int resource) {
        final FrameLayout root = new FrameLayout(mActivity);
        mActivity.setContentView(root);
        final CountingListView list = (CountingListView) View.inflate(mActivity, resource, null);
        list.setAdapter(rows);
        root.addView(list, new FrameLayout.LayoutParams(192, 128));
        layout(list, 192);
        scroll(list, -4_013);
        final View child = list.getChildAt(1);
        child.setFocusableInTouchMode(true);
        assertThat(child.requestFocusFromTouch()).isTrue();
        rows.mBinds = 0;
        scroll(list, 4_013);
        final int returnBinds = rows.mBinds;
        final View focus = list.getFocusedChild();
        final int focusedPosition = focus == null ? -1 : list.getPositionForView(focus);
        final Rect focusedBounds =
                focus == null
                        ? new Rect()
                        : new Rect(
                                focus.getLeft(),
                                focus.getTop(),
                                focus.getRight(),
                                focus.getBottom());
        final int selectedPosition = list.getSelectedItemPosition();
        final int childCount = list.getChildCount();
        root.removeView(list);
        return new FocusSnapshot(
                list, focusedPosition, focusedBounds, selectedPosition, returnBinds, childCount);
    }

    @Test
    public void hugeForwardDisplacementPastRetainedSpanMatchesUnindexedGeometry() {
        final int rowCount = 4000;
        final int rowScale = 12_500;
        final Rows measured = new Rows(true);
        measured.mCount = rowCount;
        measured.mScale = rowScale;
        final PrefixRows indexed = new PrefixRows(true);
        indexed.mCount = rowCount;
        indexed.mScale = rowScale;
        indexed.mMissingBoundary = 1;

        final CountingListView oracle = list(R.layout.counting_vertical_list_view, measured);
        final CountingListView list = list(R.layout.counting_vertical_list_view, indexed);
        scroll(oracle, -20_000_000);
        scroll(list, -20_000_000);
        assertSameWindow(oracle, list);

        scroll(oracle, 20_000_000);
        scroll(list, 20_000_000);
        assertSameWindow(oracle, list);

        scroll(oracle, -1_500_000_000);
        scroll(list, -1_500_000_000);
        assertSameWindow(oracle, list);
    }

    @Test
    public void hugeBackwardDisplacementPastRetainedSpanMatchesUnindexedGeometry() {
        final int rowCount = 4000;
        final int rowScale = 12_500;
        final Rows measured = new Rows(true);
        measured.mCount = rowCount;
        measured.mScale = rowScale;
        final PrefixRows indexed = new PrefixRows(true);
        indexed.mCount = rowCount;
        indexed.mScale = rowScale;

        final CountingListView oracle = list(R.layout.counting_vertical_list_view, measured);
        final CountingListView list = list(R.layout.counting_vertical_list_view, indexed);
        scroll(oracle, -800_000_000);
        scroll(list, -800_000_000);
        scroll(oracle, -750_000_000);
        scroll(list, -750_000_000);
        assertSameWindow(oracle, list);

        final int firstDrawn = list.getPositionForView(list.getChildAt(0));
        indexed.mGeneration++;
        indexed.mMissingBoundary = firstDrawn + 1;
        scroll(oracle, -50_000_000);
        scroll(list, -50_000_000);
        assertSameWindow(oracle, list);

        scroll(oracle, 1_500_000_000);
        scroll(list, 1_500_000_000);
        assertSameWindow(oracle, list);
    }

    @Test
    public void missingOrOutOfBoundsPrefixDuringObservationActivatesMeasuredRecovery() {
        for (final boolean missing : new boolean[] {true, false}) {
            final Rows measured = new Rows(true);
            final PrefixRows indexed = new PrefixRows(true);
            measured.mCount = indexed.mCount;
            if (missing) {
                indexed.mMissingBoundary = 1;
            } else {
                indexed.mInvalidBoundary = 1;
            }
            final CountingListView oracle = list(R.layout.counting_vertical_list_view, measured);
            final CountingListView list = list(R.layout.counting_vertical_list_view, indexed);
            scroll(oracle, -48_013);
            scroll(list, -48_013);
            assertSameWindow(oracle, list);
            assertThat(indexed.mBinds).isGreaterThan(900);

            indexed.mPrefixes = 0;
            indexed.mBinds = 0;
            scroll(oracle, 48_013);
            scroll(list, 48_013);
            assertSameWindow(oracle, list);
            assertThat(indexed.mPrefixes).isZero();
            assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 1);
        }
    }

    @Test
    public void missingSearchPrefixDuringBinarySearchActivatesMeasuredRecovery() {
        final Rows measured = new Rows(false);
        final PrefixRows indexed = new PrefixRows(false);
        measured.mCount = indexed.mCount;
        indexed.mMissingMiddle = true;
        final CountingListView oracle = list(R.layout.counting_list_view, measured);
        final CountingListView list = list(R.layout.counting_list_view, indexed);

        scroll(oracle, -48_013);
        scroll(list, -48_013);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isGreaterThan(900);

        indexed.mPrefixes = 0;
        indexed.mBinds = 0;
        scroll(oracle, 48_013);
        scroll(list, 48_013);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isZero();
        assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 1);
    }

    @Test
    public void invalidStartPrefixDuringBuildActivatesMeasuredRecovery() {
        final Rows measured = new Rows(true);
        final PrefixRows indexed = new PrefixRows(true);
        measured.mCount = indexed.mCount;
        indexed.mWrongBoundary = 0;
        final CountingListView oracle = list(R.layout.counting_vertical_list_view, measured);
        final CountingListView list = list(R.layout.counting_vertical_list_view, indexed);

        scroll(oracle, -48_013);
        scroll(list, -48_013);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isGreaterThan(900);

        indexed.mPrefixes = 0;
        indexed.mBinds = 0;
        scroll(oracle, 48_013);
        scroll(list, 48_013);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isZero();
        assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 1);
    }

    @Test
    public void scalarItemExtentProviderPatchesSingleRowAndFallsBackOnMultiContradiction() {
        final Rows measured = new Rows(false);
        final ExactRows single = new ExactRows(false);
        single.mWrong = 1;
        final CountingListView oracle = list(R.layout.counting_list_view, measured);
        final CountingListView singleList = list(R.layout.counting_list_view, single);

        single.mBinds = 0;
        scroll(oracle, -4_013);
        scroll(singleList, -4_013);
        assertSameWindow(oracle, singleList);
        assertThat(single.mBinds).isLessThanOrEqualTo(singleList.getChildCount() + 4);

        single.mBinds = 0;
        scroll(oracle, 4_013);
        scroll(singleList, 4_013);
        assertSameWindow(oracle, singleList);
        assertThat(single.mBinds).isLessThanOrEqualTo(singleList.getChildCount() + 4);

        final ExactRows adversarial = new ExactRows(false);
        adversarial.mWrongFrom = 0;
        adversarial.mWrongTo = Integer.MAX_VALUE;
        final CountingListView adversarialList = list(R.layout.counting_list_view, adversarial);

        adversarial.mBinds = 0;
        scroll(oracle, -4_013);
        scroll(adversarialList, -4_013);
        assertSameWindow(oracle, adversarialList);
        assertThat(adversarial.mBinds).isGreaterThan(80);

        adversarial.mBinds = 0;
        scroll(oracle, 4_013);
        scroll(adversarialList, 4_013);
        assertSameWindow(oracle, adversarialList);
        assertThat(adversarial.mBinds).isGreaterThan(80);
    }

    @Test
    public void clippedIndexedOvershootsConsumeOnlyTheDistanceBetweenCellCenters() {
        final FixedRows rows = new FixedRows(true, 32);
        final CountingListView list = list(R.layout.counting_vertical_list_view, rows);
        final int travel = (rows.getCount() - 1) * 32;
        rows.mBinds = 0;

        assertThat(dragVertically(list, 1_500_000_000)).isEqualTo(travel);
        assertThat(dragVertically(list, -1_500_000_000)).isEqualTo(-travel);
        assertThat(rows.mBinds).isLessThan(rows.getCount());
        assertThat(dragVertically(list, 7)).isEqualTo(7);
    }

    @Test
    public void reversedOverlappingRowsConsumeOnlyTheirPhysicalTravelAtBothEnds() {
        final View root = View.inflate(mActivity, R.layout.passive_overlapping_list, null);
        final ListView<BaseAdapter> list = root.findViewById(R.id.overlapping_list);
        list.setReverseLayout(true);
        list.setAdapter(new ExplicitRows(new int[] {64, 96, 80, 112, 48}));
        layout(list, 192);
        final int travel = 64 + 96 + 80 + 112 + 48 - 4 * 20 - list.getHeight();

        assertThat(dragVertically(list, -2000)).isEqualTo(-travel);
        assertThat(dragVertically(list, 2000)).isEqualTo(travel);
    }

    private static int dragVertically(final AbstractAdapterView<?, ?> list, final int distance) {
        list.mAdapterViewInitializer.getChildTouchListener().accumulateDrag(0f, distance);
        return list.mFramePipeline.layoutTouchDrag();
    }

    @Test
    public void forwardOvershootWithSpacingExceedingHalfIntRangeMatchesUnindexedGeometry() {
        final int[] extents = new int[] {10, 25};
        final ExplicitRows measured = new ExplicitRows(extents);
        final ExplicitPrefixRows indexed = new ExplicitPrefixRows(extents);
        final SpacedListView oracle = new SpacedListView(mActivity);
        final SpacedListView list = new SpacedListView(mActivity);
        final ScrollRecorder oracleScroll = new ScrollRecorder();
        final ScrollRecorder listScroll = new ScrollRecorder();
        oracle.addOnScrollListener(oracleScroll);
        list.addOnScrollListener(listScroll);
        oracle.setAdapter(measured);
        list.setAdapter(indexed);
        layout(oracle, 192);
        layout(list, 192);
        assertSameWindow(oracle, list);

        measured.mBinds = 0;
        indexed.mBinds = 0;
        final int overshoot = -2_147_483_645;
        scroll(oracle, overshoot);
        scroll(list, overshoot);
        assertSameWindow(oracle, list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(oracle.getSelectedItemPosition());
        assertThat(listScroll.mTotalDisplacement).isEqualTo(oracleScroll.mTotalDisplacement);
        assertThat(indexed.mBinds).isEqualTo(measured.mBinds);
        final View lastRow = list.getChildAt(list.getChildCount() - 1);
        assertThat(list.getPositionForView(lastRow)).isEqualTo(1);
        assertThat(lastRow.getTop()).isGreaterThanOrEqualTo(0);
        assertThat(lastRow.getBottom()).isLessThanOrEqualTo(128);
    }

    @Test
    public void reentrantReverseLayoutDuringPrefixCallbackFallsBackWithoutCrash() {
        final PrefixRows onBuild = new PrefixRows(true);
        final CountingListView buildList = list(R.layout.counting_vertical_list_view, onBuild);
        onBuild.mReverseOnBoundary = 0;
        onBuild.mReverseHost = buildList;
        scroll(buildList, -4_013);
        assertThat(onBuild.mReverseHost).isNull();
        assertThat(buildList.getChildCount()).isPositive();

        final PrefixRows onObserve = new PrefixRows(true);
        final CountingListView observeList = list(R.layout.counting_vertical_list_view, onObserve);
        onObserve.mReverseOnBoundary = 1;
        onObserve.mReverseHost = observeList;
        scroll(observeList, -4_013);
        assertThat(onObserve.mReverseHost).isNull();
        assertThat(observeList.getChildCount()).isPositive();

        final PrefixRows onSearch = new PrefixRows(true);
        final CountingListView searchList = list(R.layout.counting_vertical_list_view, onSearch);
        onSearch.mReverseDuringSearch = true;
        onSearch.mReverseHost = searchList;
        scroll(searchList, -48_013);
        assertThat(onSearch.mReverseHost).isNull();
        assertThat(searchList.getChildCount()).isPositive();

        final PrefixRows onGeneration = new PrefixRows(true);
        final CountingListView generationList =
                list(R.layout.counting_vertical_list_view, onGeneration);
        scroll(generationList, -4_013);
        onGeneration.mStackFromEndHost = generationList;
        scroll(generationList, -4_013);
        assertThat(onGeneration.mStackFromEndHost).isNull();
        assertThat(generationList.getChildCount()).isPositive();
    }

    @Test
    public void staleReplayAndFixedItemStepDoNotPersistAfterFrameFinishes() {
        final PrefixRows indexed = new PrefixRows(true);
        indexed.mMissingBoundary = 1;
        final CountingListView list = list(R.layout.counting_vertical_list_view, indexed);
        scroll(list, -4_013);
        scroll(list, 4_013);
        assertThat(list.mLayoutManager.measuredIndexIsValid()).isFalse();
        assertThat(list.mLayoutManager.getIndexedCellStart(10)).isEqualTo(-1L);

        final FixedRows fixed = new FixedRows(false, 40);
        final CountingListView fixedList = list(R.layout.counting_list_view, fixed);
        scroll(fixedList, -4_000);
        fixed.mSize = 0;
        assertThat(fixedList.mLayoutManager.preparePixelIndex()).isFalse();
        assertThat(fixedList.mLayoutManager.measuredIndexIsValid()).isFalse();
        assertThat(fixedList.mLayoutManager.getIndexedCellStart(10)).isEqualTo(-1L);
    }

    @Test
    public void measuredRecoveryWithPositiveCellSpacingMatchesUnindexedGeometryOnBothAxes() {
        final Rows verticalMeasured = new Rows(true);
        final PrefixRows verticalIndexed = new PrefixRows(true);
        verticalMeasured.mCount = verticalIndexed.mCount;
        verticalIndexed.mMissingBoundary = 1;
        final SettleListView verticalOracle =
                settleList(R.layout.settle_list_stable_free, verticalMeasured);
        final SettleListView verticalList =
                settleList(R.layout.settle_list_stable_free, verticalIndexed);
        assertMeasuredSpacedRoundTrip(verticalOracle, verticalList, verticalIndexed);

        final Rows horizontalMeasured = new Rows(false);
        final PrefixRows horizontalIndexed = new PrefixRows(false);
        horizontalMeasured.mCount = horizontalIndexed.mCount;
        horizontalIndexed.mMissingBoundary = 1;
        final SurfaceListView horizontalOracle =
                surfaceList(R.layout.surface_spaced_list_view, horizontalMeasured);
        final SurfaceListView horizontalList =
                surfaceList(R.layout.surface_spaced_list_view, horizontalIndexed);
        assertMeasuredSpacedRoundTrip(horizontalOracle, horizontalList, horizontalIndexed);
    }

    private void assertMeasuredSpacedRoundTrip(
            final AbstractAdapterView<?, ?> oracle,
            final AbstractAdapterView<?, ?> list,
            final PrefixRows indexed) {
        scroll(oracle, -48_013);
        scroll(list, -48_013);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isGreaterThan(700);
        indexed.mPrefixes = 0;
        final int[] deltas = new int[] {24_991, 23_022, -48_013, 48_013};
        for (int index = 0; index < deltas.length; index++) {
            final int delta = deltas[index];
            indexed.mBinds = 0;
            scroll(oracle, delta);
            scroll(list, delta);
            assertSameWindow(oracle, list);
            assertThat(indexed.mPrefixes).isZero();
            assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 1);
        }
    }

    @Test
    public void measuredRecoveryMatchesUnindexedGeometryInReverseLayoutAndHorizontalRtl() {
        final Rows reverseMeasured = new Rows(true);
        final PrefixRows reverseIndexed = new PrefixRows(true);
        reverseMeasured.mCount = reverseIndexed.mCount;
        reverseIndexed.mMissingBoundary = 1;
        final CountingListView reverseOracle =
                (CountingListView)
                        View.inflate(mActivity, R.layout.counting_vertical_list_view, null);
        final CountingListView reverseList =
                (CountingListView)
                        View.inflate(mActivity, R.layout.counting_vertical_list_view, null);
        reverseOracle.setReverseLayout(true);
        reverseList.setReverseLayout(true);
        reverseOracle.setAdapter(reverseMeasured);
        reverseList.setAdapter(reverseIndexed);
        layout(reverseOracle, 192);
        layout(reverseList, 192);
        assertReversedMeasuredRoundTrip(reverseOracle, reverseList, reverseIndexed);

        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final Rows rtlMeasured = new Rows(false);
        final PrefixRows rtlIndexed = new PrefixRows(false);
        rtlMeasured.mCount = rtlIndexed.mCount;
        rtlIndexed.mMissingBoundary = 1;
        final CountingListView rtlOracle =
                (CountingListView) View.inflate(mActivity, R.layout.counting_list_view, null);
        final CountingListView rtlList =
                (CountingListView) View.inflate(mActivity, R.layout.counting_list_view, null);
        rtlOracle.setUseLogicalDirection(true);
        rtlList.setUseLogicalDirection(true);
        rtlOracle.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rtlList.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rtlOracle.setAdapter(rtlMeasured);
        rtlList.setAdapter(rtlIndexed);
        layout(rtlOracle, 192);
        layout(rtlList, 192);
        assertThat(rtlList.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        assertReversedMeasuredRoundTrip(rtlOracle, rtlList, rtlIndexed);
    }

    private void assertReversedMeasuredRoundTrip(
            final CountingListView oracle, final CountingListView list, final PrefixRows indexed) {
        scroll(oracle, 48_013);
        scroll(list, 48_013);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isGreaterThan(900);
        indexed.mPrefixes = 0;
        final int[] deltas = new int[] {-24_991, -23_022, 48_013, -48_013};
        for (int index = 0; index < deltas.length; index++) {
            final int delta = deltas[index];
            indexed.mBinds = 0;
            scroll(oracle, delta);
            scroll(list, delta);
            assertSameWindow(oracle, list);
            assertThat(indexed.mPrefixes).isZero();
            assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 1);
        }
    }

    @Test
    public void measuredRecoveryAcceleratesForwardJumpPastRetainedSpanFromInsideWindow() {
        final Rows measured = new Rows(true);
        final PrefixRows indexed = new PrefixRows(true);
        measured.mCount = 5000;
        indexed.mCount = 5000;
        indexed.mMissingBoundary = 1;
        final CountingListView oracle = list(R.layout.counting_vertical_list_view, measured);
        final CountingListView list = list(R.layout.counting_vertical_list_view, indexed);

        scroll(oracle, -20_000);
        scroll(list, -20_000);
        assertSameWindow(oracle, list);

        scroll(oracle, 20_000);
        scroll(list, 20_000);
        assertSameWindow(oracle, list);

        indexed.mPrefixes = 0;
        indexed.mBinds = 0;
        scroll(oracle, -35_000);
        scroll(list, -35_000);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isZero();
        assertThat(indexed.mBinds).isBetween(350, 420);
    }

    @Test
    public void measuredRecoveryMatchesUnindexedGeometryOnFiniteOvershootPastBothEndpoints() {
        final int rowCount = 800;
        final Rows measured = new Rows(true);
        final PrefixRows indexed = new PrefixRows(true);
        measured.mCount = rowCount;
        indexed.mCount = rowCount;
        indexed.mMissingBoundary = 1;
        final CountingListView oracle = list(R.layout.counting_vertical_list_view, measured);
        final CountingListView list = list(R.layout.counting_vertical_list_view, indexed);

        scroll(oracle, -20_000);
        scroll(list, -20_000);
        assertSameWindow(oracle, list);

        indexed.mPrefixes = 0;
        indexed.mBinds = 0;
        scroll(oracle, 60_000);
        scroll(list, 60_000);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isZero();
        assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 2);

        scroll(oracle, -20_000);
        scroll(list, -20_000);
        indexed.mBinds = 0;
        scroll(oracle, 1_500_000_000);
        scroll(list, 1_500_000_000);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 2);

        scroll(oracle, -40_000);
        scroll(list, -40_000);
        assertSameWindow(oracle, list);
        scroll(oracle, 20_000);
        scroll(list, 20_000);
        assertSameWindow(oracle, list);

        indexed.mPrefixes = 0;
        indexed.mBinds = 0;
        scroll(oracle, -60_000);
        scroll(list, -60_000);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isZero();
        assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 2);

        scroll(oracle, 20_000);
        scroll(list, 20_000);
        indexed.mBinds = 0;
        scroll(oracle, -1_500_000_000);
        scroll(list, -1_500_000_000);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 2);
    }

    @Test
    public void viewportResizePaddingAndLayoutDirectionEachInvalidateMeasuredRecovery() {
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final Rows measured = new Rows(false);
        final PrefixRows indexed = new PrefixRows(false);
        measured.mCount = indexed.mCount;
        final CountingListView oracle = list(R.layout.counting_list_view, measured);
        final CountingListView list = list(R.layout.counting_list_view, indexed);

        indexed.mMissingBoundary = 1;
        scroll(oracle, -4_103);
        scroll(list, -4_103);
        assertSameWindow(oracle, list);
        indexed.mMissingBoundary = -1;
        indexed.mPrefixes = 0;
        layout(oracle, 256);
        layout(list, 256);
        scroll(oracle, 4_103);
        scroll(list, 4_103);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isPositive();

        indexed.mMissingBoundary = 1;
        scroll(oracle, -4_103);
        scroll(list, -4_103);
        assertSameWindow(oracle, list);
        indexed.mMissingBoundary = -1;
        indexed.mPrefixes = 0;
        oracle.setPadding(8, 0, 8, 0);
        list.setPadding(8, 0, 8, 0);
        layout(oracle, 256);
        layout(list, 256);
        scroll(oracle, 4_103);
        scroll(list, 4_103);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isPositive();

        indexed.mMissingBoundary = 1;
        scroll(oracle, -4_103);
        scroll(list, -4_103);
        assertSameWindow(oracle, list);
        indexed.mMissingBoundary = -1;
        indexed.mPrefixes = 0;
        oracle.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        list.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layout(oracle, 256);
        layout(list, 256);
        assertThat(list.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        scroll(oracle, 4_103);
        scroll(list, 4_103);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isPositive();
    }

    @Test
    public void circularListRefusesMeasuredRecoveryAfterRejectedPrefix() {
        final int rowCount = 500;
        final Rows measured = new Rows(false);
        final PrefixRows indexed = new PrefixRows(false);
        measured.mCount = rowCount;
        indexed.mCount = rowCount;
        indexed.mMissingBoundary = 1;
        final CountingListView oracle = list(R.layout.counting_circular_list_view, measured);
        final CountingListView list = list(R.layout.counting_circular_list_view, indexed);

        scroll(oracle, -4_013);
        scroll(list, -4_013);
        assertSameWindow(oracle, list);

        indexed.mPrefixes = 0;
        indexed.mBinds = 0;
        scroll(oracle, 4_013);
        scroll(list, 4_013);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isZero();
        assertThat(indexed.mBinds).isGreaterThan(80);
    }

    @Test
    public void exactScrollOffsetMatchesUnindexedListAfterMeasuredRecoveryJump() {
        final Rows measured = new Rows(true);
        final PrefixRows indexed = new PrefixRows(true);
        measured.mCount = indexed.mCount;
        indexed.mMissingBoundary = 1;
        final FrameLayout root = new FrameLayout(mActivity);
        mActivity.setContentView(root);
        final CountingListView oracle =
                (CountingListView)
                        View.inflate(mActivity, R.layout.counting_vertical_list_view, null);
        final CountingListView list =
                (CountingListView)
                        View.inflate(mActivity, R.layout.counting_vertical_list_view, null);
        oracle.setAdapter(measured);
        list.setAdapter(indexed);
        root.addView(oracle, new FrameLayout.LayoutParams(192, 128));
        root.addView(list, new FrameLayout.LayoutParams(192, 128));
        layout(oracle, 192);
        layout(list, 192);

        scroll(oracle, -4_013);
        scroll(list, -4_013);
        assertSameWindow(oracle, list);

        indexed.mBinds = 0;
        scroll(oracle, 2_000);
        scroll(list, 2_000);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 1);
        assertThat(list.getScrollOffsetPixels())
                .isEqualTo(AbstractAdapterView.UNKNOWN_SCROLL_OFFSET);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(oracle.getScrollOffsetPixels());

        indexed.mBinds = 0;
        scroll(oracle, 2_013);
        scroll(list, 2_013);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isLessThanOrEqualTo(list.getChildCount() + 1);
        assertThat(list.getScrollOffsetPixels())
                .isNotEqualTo(AbstractAdapterView.UNKNOWN_SCROLL_OFFSET);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(oracle.getScrollOffsetPixels());
    }

    @Test
    public void aChangedDestinationInvalidatesTheRetainedMeasurementsAndReplaysTheSameDistance() {
        final Rows measured = new Rows(true);
        final PrefixRows indexed = new PrefixRows(true);
        measured.mCount = indexed.mCount;
        indexed.mMissingBoundary = 1;
        final CountingListView oracle = list(R.layout.counting_vertical_list_view, measured);
        final CountingListView list = list(R.layout.counting_vertical_list_view, indexed);
        scroll(oracle, -18_013);
        scroll(list, -18_013);
        assertSameWindow(oracle, list);
        measured.mLarge = 101;
        indexed.mLarge = 101;
        indexed.mBinds = 0;
        scroll(oracle, 14_013);
        scroll(list, 14_013);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isGreaterThan(300);
    }

    @Test
    public void replaysOnlyTheUnknownPartWhenReturningPastTheRetainedRange() {
        final PrefixRows indexed = new PrefixRows(true);
        indexed.mMissingBoundary = 1;
        final Rows measured = new Rows(true);
        measured.mCount = indexed.mCount;
        final CountingListView oracle = list(R.layout.counting_vertical_list_view, measured);
        final CountingListView list = list(R.layout.counting_vertical_list_view, indexed);
        scroll(oracle, -100_013);
        scroll(list, -100_013);
        assertSameWindow(oracle, list);
        indexed.mBinds = 0;
        scroll(oracle, 100_013);
        scroll(list, 100_013);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isBetween(400, 500);
    }

    @Test
    public void aChangedGenerationAndAnAdapterUpdateEachDiscardMeasuredRecovery() {
        final Rows measured = new Rows(false);
        final PrefixRows indexed = new PrefixRows(false);
        measured.mCount = indexed.mCount;
        final CountingListView oracle = list(R.layout.counting_list_view, measured);
        final CountingListView list = list(R.layout.counting_list_view, indexed);
        indexed.mMissingBoundary = 1;
        scroll(oracle, -4_103);
        scroll(list, -4_103);
        assertSameWindow(oracle, list);
        indexed.mPrefixes = 0;
        indexed.mGeneration++;
        indexed.mMissingBoundary = -1;
        scroll(oracle, 4_103);
        scroll(list, 4_103);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isPositive();
        indexed.mMissingBoundary = 1;
        scroll(oracle, -4_103);
        scroll(list, -4_103);
        assertSameWindow(oracle, list);
        indexed.mPrefixes = 0;
        indexed.mMissingBoundary = -1;
        indexed.notifyItemRangeChanged(17, 1, null);
        measured.notifyItemRangeChanged(17, 1, null);
        scroll(oracle, 4_103);
        scroll(list, 4_103);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isPositive();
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
    public void oneMillionRowScalarProviderJumpsLazilyWithoutUpfrontScan() {
        final ExactRows rows = new ExactRows(false);
        rows.mCount = 1_000_003;
        final Rows measured = new Rows(false);
        measured.mCount = 1_000_003;
        final CountingListView list = list(R.layout.counting_list_view, rows);
        final CountingListView oracle = list(R.layout.counting_list_view, measured);
        final int origin = list.mLayoutManager.getViewForPosition(0).getLeft();
        scroll(oracle, -1);
        scroll(list, -1);
        assertThat(rows.mReads).isZero();

        rows.mBinds = 0;
        scroll(oracle, -48_013);
        scroll(list, -48_013);
        assertSameWindow(oracle, list);
        assertThat(rows.mBinds).isLessThanOrEqualTo(12);
        assertThat(rows.mReads).isBetween(1_150, 1_300);
        final int afterFirstJump = rows.mReads;

        rows.mBinds = 0;
        scroll(oracle, 48_013);
        scroll(list, 48_013);
        assertSameWindow(oracle, list);
        assertThat(rows.mBinds).isLessThanOrEqualTo(12);
        assertThat(rows.mReads).isEqualTo(afterFirstJump);

        // Far jump well past the old 65,536 row cap still binds <= 12 views.
        rows.mBinds = 0;
        final int farJump = -4_000_000;
        scroll(list, farJump);
        assertThat(rows.mBinds).isLessThanOrEqualTo(12);
        assertThat(list.mLayoutManager.getViewForPosition(100_000).getLeft()).isEqualTo(origin - 1);
        assertThat(rows.mReads).isBetween(100_000, 100_050);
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
        final int afterFirst = indexed.mReads;
        assertThat(afterFirst).isBetween(60, 120);
        indexed.mFirstMovedTo = 275;
        measured.mFirstMovedTo = 275;
        measured.notifyItemRangeMoved(0, 275, 1);
        indexed.notifyItemRangeMoved(0, 275, 1);
        layout(list, 192);
        layout(oracle, 192);
        scroll(oracle, -5400);
        scroll(list, -5400);
        assertSameWindow(oracle, list);
        final int afterMove = indexed.mReads;
        assertThat(afterMove).isGreaterThanOrEqualTo(afterFirst + 200);
        assertThat(afterMove).isLessThan(indexed.mCount);
        oracle.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        list.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layout(oracle, 192);
        layout(list, 192);
        assertThat(list.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        scroll(oracle, 5100);
        scroll(list, 5100);
        assertSameWindow(oracle, list);
        assertThat(indexed.mReads).isGreaterThanOrEqualTo(afterMove + 200);
    }

    @Test
    public void reentrantReverseLayoutAndStackFromEndDuringReseekAndDestinationBindDoNotCrash() {
        // 1a-i: setReverseLayout(true) inside getItemExtentPrefix during reseekDisjointWindow.
        final PrefixRows onReseekPrefix = new PrefixRows(true);
        final CountingListView reseekList =
                list(R.layout.counting_vertical_list_view, onReseekPrefix);
        scroll(reseekList, -10_000);
        final int sourceBefore = reseekList.getPositionForView(reseekList.getChildAt(0));
        final Rows oracleRows = new Rows(true);
        oracleRows.mCount = onReseekPrefix.mCount;
        final CountingListView oracle = list(R.layout.counting_vertical_list_view, oracleRows);
        scroll(oracle, -10_000);
        scroll(oracle, 6_003);
        final int reverseDestLast =
                oracle.getPositionForView(oracle.getChildAt(oracle.getChildCount() - 1));
        onReseekPrefix.mWrongBoundary = reverseDestLast + 1;
        onReseekPrefix.mGeneration++;
        final boolean[] sawPatched = new boolean[1];
        onReseekPrefix.mOnPrefixQuery =
                new Runnable() {
                    @Override
                    public void run() {
                        if (sawPatched[0] && onReseekPrefix.mReverseHost != null) {
                            final ListView<?> host = onReseekPrefix.mReverseHost;
                            onReseekPrefix.mReverseHost = null;
                            host.setReverseLayout(true);
                        }
                    }
                };
        onReseekPrefix.mOnBind =
                new BindHook() {
                    @Override
                    public void onBind(final int position) {
                        if (position == reverseDestLast) {
                            sawPatched[0] = true;
                        }
                    }
                };
        onReseekPrefix.mReverseHost = reseekList;
        assertThat(sourceBefore).isGreaterThan(reverseDestLast);
        scroll(reseekList, 6_003);
        assertThat(onReseekPrefix.mReverseHost).isNull();
        assertThat(reseekList.getChildCount()).isPositive();

        // 1a-ii: setReverseLayout(true) inside getView during destination bind after a patch.
        final PrefixRows onBindReverse = new PrefixRows(true);
        final CountingListView bindReverseList =
                list(R.layout.counting_vertical_list_view, onBindReverse);
        scroll(bindReverseList, -10_000);
        onBindReverse.mWrongBoundary = reverseDestLast + 1;
        onBindReverse.mGeneration++;
        onBindReverse.mOnBind =
                new BindHook() {
                    private boolean mTriggered;

                    @Override
                    public void onBind(final int position) {
                        if (!mTriggered && position == reverseDestLast) {
                            mTriggered = true;
                            bindReverseList.setReverseLayout(true);
                        }
                    }
                };
        scroll(bindReverseList, 6_003);
        assertThat(bindReverseList.getChildCount()).isPositive();

        // 1a-iii: setStackFromEnd(true) inside getItemExtentPrefix during reseekDisjointWindow.
        final PrefixRows onReseekStack = new PrefixRows(true);
        final CountingListView stackList =
                list(R.layout.counting_vertical_list_view, onReseekStack);
        scroll(stackList, -10_000);
        onReseekStack.mWrongBoundary = reverseDestLast + 1;
        onReseekStack.mGeneration++;
        final boolean[] sawStackPatch = new boolean[1];
        onReseekStack.mOnPrefixQuery =
                new Runnable() {
                    @Override
                    public void run() {
                        if (sawStackPatch[0] && onReseekStack.mStackFromEndHost != null) {
                            final ListView<?> host = onReseekStack.mStackFromEndHost;
                            onReseekStack.mStackFromEndHost = null;
                            host.setStackFromEnd(true);
                        }
                    }
                };
        onReseekStack.mOnBind =
                new BindHook() {
                    @Override
                    public void onBind(final int position) {
                        if (position == reverseDestLast) {
                            sawStackPatch[0] = true;
                        }
                    }
                };
        onReseekStack.mStackFromEndHost = stackList;
        scroll(stackList, 6_003);
        assertThat(onReseekStack.mStackFromEndHost).isNull();
        assertThat(stackList.getChildCount()).isPositive();
    }

    @Test
    public void
            reentrantNotifyDataSetChangedAndSetAdapterDuringDestinationBindDoNotReplayStaleScene() {
        // 1b-i: notifyDataSetChanged() inside destination getView does not crash or replay gap.
        final PrefixRows refreshed = new PrefixRows(false);
        refreshed.mCount = 2000;
        final CountingListView refreshList = list(R.layout.counting_list_view, refreshed);
        refreshed.mBinds = 0;
        refreshed.mOnBind =
                new BindHook() {
                    private boolean mTriggered;

                    @Override
                    public void onBind(final int position) {
                        if (!mTriggered && position > 500) {
                            mTriggered = true;
                            refreshed.notifyDataSetChanged();
                        }
                    }
                };
        scroll(refreshList, -48_013);
        assertThat(refreshList.getChildCount()).isPositive();
        assertThat(refreshed.mBinds).isLessThan(30);

        // 1b-ii: setAdapter(replacement) inside destination getView does not NPE or replay gap.
        final PrefixRows replaced = new PrefixRows(false);
        replaced.mCount = 2000;
        final Rows replacement = new Rows(false);
        replacement.mCount = 2000;
        final CountingListView swapList = list(R.layout.counting_list_view, replaced);
        replaced.mBinds = 0;
        replaced.mOnBind =
                new BindHook() {
                    private boolean mTriggered;

                    @Override
                    public void onBind(final int position) {
                        if (!mTriggered && position > 500) {
                            mTriggered = true;
                            swapList.setAdapter(replacement);
                        }
                    }
                };
        scroll(swapList, -48_013);
        assertThat(swapList.getAdapter()).isSameAs(replacement);
        assertThat(swapList.getChildCount()).isPositive();
        assertThat(replaced.mBinds).isLessThan(30);
        assertThat(replacement.mBinds).isLessThan(30);
    }

    @Test
    public void reentrantNotifyItemRangeChangedDuringExtentQueriesDoesNotCrashOrCorrupt() {
        // 2a: notifyItemRangeChanged(0, 100, null) (clear) inside getItemExtent during
        // onRangeChanged.
        final Rows measured = new Rows(false);
        final ExactRows cleared = new ExactRows(false);
        final CountingListView oracle = list(R.layout.counting_list_view, measured);
        final CountingListView clearedList = list(R.layout.counting_list_view, cleared);
        scroll(oracle, -4_000);
        scroll(clearedList, -4_000);
        cleared.mOnExtentQuery =
                new Runnable() {
                    private boolean mTriggered;

                    @Override
                    public void run() {
                        if (!mTriggered) {
                            mTriggered = true;
                            cleared.notifyItemRangeChanged(0, 100, null);
                        }
                    }
                };
        cleared.notifyItemRangeChanged(10, 5, "payload");
        scroll(oracle, -2_000);
        scroll(clearedList, -2_000);
        assertSameWindow(oracle, clearedList);

        // 2b: notifyItemRangeChanged(10, 100, null) (truncate) inside getItemExtent during
        // onRangeChanged.
        final Rows measuredTrunc = new Rows(false);
        final ExactRows truncated = new ExactRows(false);
        final CountingListView oracleTrunc = list(R.layout.counting_list_view, measuredTrunc);
        final CountingListView truncatedList = list(R.layout.counting_list_view, truncated);
        scroll(oracleTrunc, -5_000);
        scroll(truncatedList, -5_000);
        truncated.mOnExtentQuery =
                new Runnable() {
                    private boolean mTriggered;

                    @Override
                    public void run() {
                        if (!mTriggered) {
                            mTriggered = true;
                            truncated.notifyItemRangeChanged(10, 100, null);
                        }
                    }
                };
        truncated.notifyItemRangeChanged(20, 5, "payload");
        scroll(oracleTrunc, 3_000);
        scroll(truncatedList, 3_000);
        assertSameWindow(oracleTrunc, truncatedList);

        // 2c: notifyItemRangeChanged(0, 100, null) inside getItemExtent during ensureThrough.
        final Rows measuredEnsure = new Rows(false);
        final ExactRows duringEnsure = new ExactRows(false);
        final CountingListView oracleEnsure = list(R.layout.counting_list_view, measuredEnsure);
        final CountingListView ensureList = list(R.layout.counting_list_view, duringEnsure);
        duringEnsure.mOnExtentQuery =
                new Runnable() {
                    private int mCalls;

                    @Override
                    public void run() {
                        mCalls++;
                        if (mCalls == 30) {
                            duringEnsure.notifyItemRangeChanged(0, 100, null);
                        }
                    }
                };
        scroll(oracleEnsure, -4_000);
        scroll(ensureList, -4_000);
        assertSameWindow(oracleEnsure, ensureList);

        // 2d: notifyItemRangeChanged inside getItemExtentPrefix during observePrefix / start.
        final Rows measuredPrefix = new Rows(false);
        final PrefixRows duringPrefix = new PrefixRows(false);
        measuredPrefix.mCount = 1000;
        duringPrefix.mCount = 1000;
        final CountingListView oraclePrefix = list(R.layout.counting_list_view, measuredPrefix);
        final CountingListView prefixList = list(R.layout.counting_list_view, duringPrefix);
        duringPrefix.mOnPrefixQuery =
                new Runnable() {
                    private int mCalls;

                    @Override
                    public void run() {
                        mCalls++;
                        if (mCalls == 4) {
                            duringPrefix.notifyItemRangeChanged(0, 10, "payload");
                        }
                    }
                };
        scroll(oraclePrefix, -4_000);
        scroll(prefixList, -4_000);
        assertSameWindow(oraclePrefix, prefixList);
        scroll(oraclePrefix, -2_000);
        scroll(prefixList, -2_000);
        assertSameWindow(oraclePrefix, prefixList);
    }

    @Test
    public void rawExpectedOverIntMaxAndZeroStartAfterDeltaRejectIntoMeasuredRecovery() {
        // 3a: rawExpected = P(2) - P(1) = Integer.MAX_VALUE + 1L > Integer.MAX_VALUE.
        final Rows measuredOverflow = new Rows(false);
        final PrefixRows rawOverflow = new PrefixRows(false);
        measuredOverflow.mCount = 200;
        rawOverflow.mCount = 200;
        rawOverflow.mCustomPrefix =
                new PrefixOverride() {
                    @Override
                    public long prefix(final int end) {
                        if (end == 0) return 0L;
                        if (end == 1) return 1L;
                        if (end == 2) return (long) Integer.MAX_VALUE + 2L;
                        return (long) Integer.MAX_VALUE + 2L + (end - 2L) * 40L;
                    }
                };
        final CountingListView oracleOverflow = list(R.layout.counting_list_view, measuredOverflow);
        final CountingListView overflowList = list(R.layout.counting_list_view, rawOverflow);
        scroll(oracleOverflow, -4_013);
        scroll(overflowList, -4_013);
        assertSameWindow(oracleOverflow, overflowList);
        assertThat(rawOverflow.mBinds).isGreaterThan(80);

        // 3b: patched delta at row 0 drives start(2) to 0L (<= 0) -> rejected into MeasuredRows.
        final Rows measuredZero = new Rows(false);
        final PrefixRows zeroStart = new PrefixRows(false);
        measuredZero.mCount = 200;
        zeroStart.mCount = 200;
        zeroStart.mCustomPrefix =
                new PrefixOverride() {
                    @Override
                    public long prefix(final int end) {
                        if (end == 0) return 0L;
                        if (end == 1) return 500L;
                        if (end == 2) return 468L;
                        return 500L + (end - 1L) * 40L;
                    }
                };
        final CountingListView oracleZero = list(R.layout.counting_list_view, measuredZero);
        final CountingListView zeroList = list(R.layout.counting_list_view, zeroStart);
        scroll(oracleZero, -4_013);
        scroll(zeroList, -4_013);
        assertSameWindow(oracleZero, zeroList);
        assertThat(zeroStart.mBinds).isGreaterThan(80);
    }

    @Test
    public void prepareRevealAndExactScrollOffsetStayLazyAndHandleFailuresSafely() {
        // 4a: scrollToPositionWithOffset(10, -500) on Integer.MAX_VALUE scalar list stays lazy.
        final ExactRows huge = new ExactRows(false);
        huge.mCount = Integer.MAX_VALUE;
        final Rows oracleRows = new Rows(false);
        oracleRows.mCount = Integer.MAX_VALUE;
        final CountingListView list = list(R.layout.counting_list_view, huge);
        final CountingListView oracle = list(R.layout.counting_list_view, oracleRows);
        list.scrollToPositionWithOffset(10, -500);
        oracle.scrollToPositionWithOffset(10, -500);
        layout(list, 192);
        layout(oracle, 192);
        assertThat(huge.mReads).isLessThan(100);
        assertSameWindow(oracle, list);

        huge.mBinds = 0;
        scroll(oracle, -4_000);
        scroll(list, -4_000);
        assertSameWindow(oracle, list);
        assertThat(huge.mBinds).isLessThanOrEqualTo(12);

        // 4b: out-of-cap exactScrollOffset returns UNKNOWN without discarding warm materialized
        // tree.
        final FrameLayout root = new FrameLayout(mActivity);
        mActivity.setContentView(root);
        root.addView(list, new FrameLayout.LayoutParams(192, 128));
        layout(list, 192);
        assertThat(list.getScrollOffsetPixels())
                .isNotEqualTo(AbstractAdapterView.UNKNOWN_SCROLL_OFFSET);
        final int warmReads = huge.mReads;
        list.setSelection(1_300_000);
        layout(list, 192);
        assertThat(list.getScrollOffsetPixels())
                .isEqualTo(AbstractAdapterView.UNKNOWN_SCROLL_OFFSET);
        assertThat(huge.mReads).isLessThanOrEqualTo(warmReads + list.getChildCount() + 2);

        list.setSelection(0);
        layout(list, 192);
        final int readsBeforeWarmJump = huge.mReads;
        huge.mBinds = 0;
        scroll(list, -2_000);
        assertThat(huge.mBinds).isLessThanOrEqualTo(12);
        assertThat(huge.mReads).isEqualTo(readsBeforeWarmJump);

        // 4c: exactScrollOffset under failing or re-entrant getItemExtentPrefix returns UNKNOWN.
        final PrefixRows failingPrefix = new PrefixRows(true);
        final CountingListView failingList =
                (CountingListView)
                        View.inflate(mActivity, R.layout.counting_vertical_list_view, null);
        failingList.setAdapter(failingPrefix);
        root.addView(failingList, new FrameLayout.LayoutParams(192, 128));
        layout(failingList, 192);
        scroll(failingList, -4_013);
        final int drawnFirst = failingList.getPositionForView(failingList.getChildAt(0));
        failingPrefix.mMissingBoundary = drawnFirst;
        assertThat(failingList.getScrollOffsetPixels())
                .isEqualTo(AbstractAdapterView.UNKNOWN_SCROLL_OFFSET);

        final PrefixRows reversingPrefix = new PrefixRows(true);
        final CountingListView reversingList =
                (CountingListView)
                        View.inflate(mActivity, R.layout.counting_vertical_list_view, null);
        reversingList.setAdapter(reversingPrefix);
        root.addView(reversingList, new FrameLayout.LayoutParams(192, 128));
        layout(reversingList, 192);
        scroll(reversingList, -4_013);
        reversingPrefix.mReverseOnBoundary =
                reversingList.getPositionForView(reversingList.getChildAt(0));
        reversingPrefix.mReverseHost = reversingList;
        assertThat(reversingList.getScrollOffsetPixels())
                .isEqualTo(AbstractAdapterView.UNKNOWN_SCROLL_OFFSET);
        assertThat(reversingPrefix.mReverseHost).isNull();
    }

    @Test
    public void setSelectionAndStackFromEndOnOneMillionScalarRowsDoNotEagerlyMaterialize() {
        // 5a: setSelection(900_000) on 1,000,003-row scalar list with warm index does 0 eager
        // reads.
        final ExactRows rows = new ExactRows(false);
        rows.mCount = 1_000_003;
        final CountingListView list = list(R.layout.counting_list_view, rows);
        scroll(list, -400);
        assertThat(rows.mReads).isBetween(1, 30);

        rows.mReads = 0;
        list.setSelection(900_000);
        layout(list, 192);
        assertThat(rows.mReads).isZero();
        assertThat(
                        list.mLayoutManager.usesSpatialPlacement()
                                || list.mLayoutManager.preparePixelIndex())
                .isTrue();
        assertThat(rows.mReads).isLessThanOrEqualTo(list.getChildCount() + 2);

        // 5b: setStackFromEnd(true) on 1,000,003-row scalar list does 0 reads.
        final ExactRows stacked = new ExactRows(true);
        stacked.mCount = 1_000_003;
        final CountingListView stackList =
                (CountingListView)
                        View.inflate(mActivity, R.layout.counting_vertical_list_view, null);
        stackList.setStackFromEnd(true);
        stackList.setAdapter(stacked);
        layout(stackList, 192);
        assertThat(stacked.mReads).isZero();
        assertThat(stackList.getChildCount()).isPositive();
    }

    @Test
    public void reentrantNotifyDataSetChangedDuringBackwardDisjointSeekDoesNotBlankViewport() {
        final PrefixRows shrinking = new PrefixRows(true);
        shrinking.mCount = 2000;
        final CountingListView shrinkList = list(R.layout.counting_vertical_list_view, shrinking);
        scroll(shrinkList, -10_000);
        final int[] shrunkLimit = new int[] {-1};
        shrinking.mOnBind =
                new BindHook() {
                    @Override
                    public void onBind(final int position) {
                        shrinking.mOnBind = null;
                        shrunkLimit[0] = position + 1;
                        shrinking.mCount = shrunkLimit[0];
                        shrinking.notifyDataSetChanged();
                    }
                };
        scroll(shrinkList, 6_003);
        assertThat(shrinking.mOnBind).isNull();
        assertThat(shrinkList.getChildCount()).isPositive();
        assertThat(shrinkList.getPositionForView(shrinkList.getChildAt(0))).isZero();
        assertThat(shrinkList.getChildAt(shrinkList.getChildCount() - 1).getBottom())
                .isGreaterThanOrEqualTo(128);
        for (int index = 0; index < shrinkList.getChildCount(); index++) {
            assertThat(shrinkList.getPositionForView(shrinkList.getChildAt(index)))
                    .isLessThan(shrunkLimit[0]);
        }

        final PrefixRows refreshing = new PrefixRows(true);
        refreshing.mCount = 2000;
        final CountingListView refreshList = list(R.layout.counting_vertical_list_view, refreshing);
        scroll(refreshList, -10_000);
        refreshing.mOnBind =
                new BindHook() {
                    @Override
                    public void onBind(final int position) {
                        refreshing.mOnBind = null;
                        refreshing.notifyDataSetChanged();
                    }
                };
        scroll(refreshList, 6_003);
        assertThat(refreshing.mOnBind).isNull();
        assertThat(refreshList.getChildCount()).isPositive();
        assertThat(refreshList.getPositionForView(refreshList.getChildAt(0))).isZero();
        assertThat(refreshList.getChildAt(refreshList.getChildCount() - 1).getBottom())
                .isGreaterThanOrEqualTo(128);
    }

    @Test
    public void reentrantMaterializationInsideUnmaterializedScalarObservePatchesTreeInPlace() {
        final Rows measured = new Rows(true);
        measured.mCount = 500;
        final ExactRows indexed = new ExactRows(true);
        indexed.mCount = 500;
        final CountingListView oracle = list(R.layout.counting_vertical_list_view, measured);
        final CountingListView list = list(R.layout.counting_vertical_list_view, indexed);

        scroll(oracle, -400);
        scroll(list, -400);
        oracle.setSelection(100);
        list.setSelection(100);
        layout(oracle, 192);
        layout(list, 192);

        indexed.mWrong = 100;
        indexed.mOnExtentQuery =
                new Runnable() {
                    @Override
                    public void run() {
                        indexed.mOnExtentQuery = null;
                        list.mLayoutManager.getIndexedCellStart(150);
                    }
                };
        scroll(oracle, -2_000);
        scroll(list, -2_000);
        assertThat(indexed.mOnExtentQuery).isNull();
        assertSameWindow(oracle, list);

        scroll(oracle, 2_000);
        scroll(list, 2_000);
        assertSameWindow(oracle, list);
    }

    @Test
    public void prependWithNewMetadataSeeksPastAnOffscreenRowAtItsNewSize() {
        verifyPrependSeek(new PrependRows(true), 36, true, false);
    }

    @Test
    public void prependCanChangeAnOffscreenPositionalExtentWithoutChangingItsGeneration() {
        final PrependRows rows = new PrependRows(false);
        rows.mPositional = true;
        verifyPrependSeek(rows, 36, false, false);
    }

    @Test
    public void prependWithNewMetadataRecomputesTheCurrentPhysicalOffset() {
        final PrependRows rows = new PrependRows(true);
        final SurfaceListView list = attachedList(rows);
        final PrependListener listener = new PrependListener();
        list.setPrependAnchorPolicy(PrependAnchorPolicy.PIN_TOP_IF_AT_TOP);
        list.setOnPrependAnchorListener(listener);
        assertThat(list.scrollByPixels(4531)).isEqualTo(4531);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(45);
        rows.mSpecialSize = 36;
        rows.prepend(true);
        layout(list, 192);
        assertThat(listener.mCalls).isOne();
        assertThat(list.getFirstVisiblePosition()).isEqualTo(46);
        assertThat(list.getChildAt(0).getTop()).isEqualTo(-11);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(4547);
    }

    @Test
    public void prependWithAFreshPrefixRetiresAnEarlierMeasurementCorrection() {
        final PrependRows rows = new PrependRows(true);
        rows.mPrefix = true;
        rows.mStalePrefix = true;
        final SurfaceListView list = attachedList(rows);
        assertThat(list.scrollByPixels(1801)).isEqualTo(1801);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(18);
        assertThat(list.scrollByPixels(900)).isEqualTo(900);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(26);
        assertThat(list.scrollByPixels(-2701)).isEqualTo(-2701);
        rows.mStalePrefix = false;
        rows.mSpecialSize = 36;
        rows.prepend(true);
        layout(list, 192);
        assertThat(list.getFirstVisiblePosition()).isOne();
        assertThat(list.scrollByPixels(2647)).isEqualTo(2647);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(28);
        assertThat(list.getChildAt(0).getTop()).isEqualTo(-11);
        assertThat(rows.mReads).isZero();
    }

    @Test
    public void localMovementAfterPrependDoesNotScanToTheCurrentRow() {
        final PrependRows rows = new PrependRows(true);
        final SurfaceListView list = attachedList(rows);
        assertThat(list.scrollByPixels(90031)).isEqualTo(90031);
        rows.mSpecialSize = 36;
        rows.mReads = 0;
        rows.prepend(true);
        assertThat(rows.mReads).isOne();
        assertThat(list.scrollByPixels(95)).isEqualTo(95);
        assertThat(list.scrollByPixels(-105)).isEqualTo(-105);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(901);
        assertThat(list.getChildAt(0).getTop()).isEqualTo(-1);
        assertThat(rows.mReads).isLessThanOrEqualTo(7);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(90037);
        assertThat(rows.mReads).isLessThan(910);
        final int reads = rows.mReads;
        assertThat(list.getScrollOffsetPixels()).isEqualTo(90037);
        assertThat(rows.mReads - reads).isLessThanOrEqualTo(3);
    }

    @Test
    public void touchingTheDrawnWindowAtEitherEdgeStillUsesLocalMovement() {
        for (final int distance : new int[] {189, -139}) {
            final PrependRows rows = new PrependRows(true);
            final SurfaceListView list = attachedList(rows);
            assertThat(list.scrollByPixels(90031)).isEqualTo(90031);
            rows.prepend(true);
            assertThat(list.getChildAt(0).getTop()).isEqualTo(-11);
            assertThat(list.getChildAt(list.getChildCount() - 1).getBottom()).isEqualTo(189);
            rows.mReads = 0;
            assertThat(list.scrollByPixels(distance)).isEqualTo(distance);
            assertThat(rows.mReads).isLessThanOrEqualTo(3);
            assertThat(list.getScrollOffsetPixels()).isEqualTo(90131L + distance);
        }
    }

    @Test
    public void prependCanStartUsingNewlyAvailablePrefixSumsWithoutScanningRows() {
        final PrependRows rows = new PrependRows(true);
        final SurfaceListView list = attachedList(rows);
        assertThat(list.scrollByPixels(4531)).isEqualTo(4531);
        rows.mReads = 0;
        rows.mPrefix = true;
        rows.prepend(true);
        layout(list, 192);
        assertThat(list.scrollByPixels(85000)).isEqualTo(85000);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(896);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(89631);
        assertThat(rows.mReads).isZero();
    }

    @Test
    public void prependCanFallBackToExactIndividualExtentsWhenPrefixSumsDisappear() {
        final PrependRows rows = new PrependRows(true);
        rows.mPrefix = true;
        final SurfaceListView list = attachedList(rows);
        assertThat(list.scrollByPixels(4531)).isEqualTo(4531);
        rows.mPrefix = false;
        rows.prepend(true);
        layout(list, 192);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(4631);
        rows.mBinds = 0;
        assertThat(list.scrollByPixels(85000)).isEqualTo(85000);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(896);
        assertThat(rows.mBinds).isLessThan(8);
    }

    @Test
    public void prefixCallbackCannotShiftASelectionOnTheReplacementAdapter() {
        final PrependRows rows = new PrependRows(true);
        final SettleListView list = settleList(R.layout.settle_list_start, rows);
        mActivity.setContentView(list);
        layout(list, 192);
        assertThat(list.scrollByPixels(4531)).isEqualTo(4531);
        rows.mReplaceOnPrefix = list;
        rows.mPrefix = true;
        rows.prepend(true);
        layout(list, 192);
        assertThat(list.getAdapter()).isNotSameAs(rows);
        assertThat(list.getSelectedItemPosition()).isEqualTo(5);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(5);
    }

    @Test
    public void sameAdapterSelectionDuringPrefixQueryUsesTheNewPositions() {
        final PrependRows rows = new PrependRows(true);
        final SettleListView list = settleList(R.layout.settle_list_start, rows);
        mActivity.setContentView(list);
        layout(list, 192);
        assertThat(list.scrollByPixels(4531)).isEqualTo(4531);
        rows.mSelectOnPrefix = list;
        rows.mPrefix = true;
        rows.prepend(true);
        layout(list, 192);
        assertThat(list.getSelectedItemPosition()).isEqualTo(5);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(5);
    }

    @Test
    public void changeDuringPrefixQueryRebindsTheShiftedRow() {
        final PrependRows rows = new PrependRows(true);
        final SurfaceListView list = attachedList(rows);
        assertThat(list.scrollByPixels(4531)).isEqualTo(4531);
        final View reader = list.getChildAt(0);
        assertThat(list.getPositionForView(reader)).isEqualTo(45);
        rows.mChangeOnPrefix = true;
        rows.mPrefix = true;
        rows.prepend(true);
        layout(list, 192);
        assertThat(list.getPositionForView(reader)).isEqualTo(46);
        assertThat(reader.getTag()).isEqualTo("changed");
        assertThat(list.getChildAt(1).getTag()).isNull();
    }

    @Test
    public void fullRefreshDuringPrefixQueryAppliesThePrependOnlyOnce() {
        final PrependRows rows = new PrependRows(true);
        final SurfaceListView list = attachedList(rows);
        final PrependListener listener = new PrependListener();
        list.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        list.setOnPrependAnchorListener(listener);
        assertThat(list.scrollByPixels(4531)).isEqualTo(4531);
        rows.mRefreshOnPrefix = true;
        rows.mPrefix = true;
        rows.prepend(true);
        layout(list, 192);
        assertThat(rows.mRefreshOnPrefix).isFalse();
        assertThat(listener.mCalls).isOne();
        assertThat(list.getFirstVisiblePosition()).isEqualTo(46);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(4631);
    }

    @Test
    public void prependListenerCanReadTheNewOffsetAndPrependAgain() {
        for (final boolean prefix : new boolean[] {false, true}) {
            final PrependRows rows = new PrependRows(true);
            rows.mPrefix = prefix;
            final SurfaceListView list = attachedList(rows);
            final ReadingPrependListener listener = new ReadingPrependListener(list, rows);
            list.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
            list.setOnPrependAnchorListener(listener);
            assertThat(list.scrollByPixels(4531)).isEqualTo(4531);
            rows.mSpecialSize = 36;
            rows.mPrefix = !prefix;
            rows.prepend(true);
            assertThat(listener.mCalls).isEqualTo(2);
            rows.mReads = 0;
            assertThat(list.getScrollOffsetPixels()).isEqualTo(4647);
            assertThat(rows.mReads).isLessThanOrEqualTo(3);
        }
    }

    @Test
    public void customLinearLayoutCanStillRegroupBeforeTheWindowShifts() {
        final RegroupingList list = new RegroupingList(mActivity);
        final PrependRows rows = new PrependRows(true);
        list.setAdapter(rows);
        mActivity.setContentView(list);
        layout(list, 192);
        assertThat(list.scrollByPixels(4531)).isEqualTo(4531);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(45);
        rows.prepend(true);
        assertThat(list.mLayout.mFirstAtPrepend).isEqualTo(45);
        assertThat(list.isLayoutRequested()).isTrue();
    }

    @Test
    public void pinnedStartRevealsNewRowsAfterTheExtentGenerationChanges() {
        for (final boolean prefix : new boolean[] {false, true}) {
            final PrependRows rows = new PrependRows(true);
            rows.mPrefix = prefix;
            final SurfaceListView list = attachedList(rows);
            final PrependListener listener = new PrependListener();
            list.setPrependAnchorPolicy(PrependAnchorPolicy.PIN_TOP_IF_AT_TOP);
            list.setOnPrependAnchorListener(listener);
            list.scrollByPixels(4531);
            list.scrollByPixels(-4531);
            rows.prepend(true);
            layout(list, 192);
            assertThat(listener.mCalls).isZero();
            assertThat(list.getFirstVisiblePosition()).isZero();
            assertThat(list.getScrollOffsetPixels()).isZero();
        }
    }

    @Test
    public void exactPrefixAndExplicitRebindAgreeWithStableKeyAndChangedSizeSeeks() {
        final PrependRows prefix = new PrependRows(true);
        prefix.mPrefix = true;
        verifyPrependSeek(prefix, 36, true, false);
        assertThat(prefix.mReads).isZero();
        verifyPrependSeek(new PrependRows(true), 36, false, true);
        verifyPrependSeek(new PrependRows(false), 120, false, false);
    }

    private void verifyPrependSeek(
            final PrependRows rows, final int size, final boolean bump, final boolean rebind) {
        final SurfaceListView list = attachedList(rows);
        final PrependListener listener = new PrependListener();
        list.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        list.setOnPrependAnchorListener(listener);
        final int step = rows.mVertical ? 100 : 120;
        final int initial = 45 * step + 20 + 11;
        assertThat(list.scrollByPixels(initial)).isEqualTo(initial);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(45);
        assertThat(list.scrollByPixels(-initial)).isEqualTo(-initial);
        assertThat(list.getFirstVisiblePosition()).isZero();
        if (!rows.mPositional) rows.mSpecialSize = size;
        rows.prepend(bump);
        assertThat(rows.getItemId(19)).isEqualTo(18L);
        assertThat(rows.extent(19)).isEqualTo(size);
        if (rebind) rows.notifyItemRangeChanged(19, 1, null);
        layout(list, 192);
        assertThat(listener.mCalls).isOne();
        assertThat(list.getFirstVisiblePosition()).isOne();
        assertThat(list.getScrollOffsetPixels()).isEqualTo(step);
        final int distance = 27 * step + size - 100 + 11;
        rows.mBinds = 0;
        assertThat(list.scrollByPixels(distance)).isEqualTo(distance);
        assertThat(rows.mBinds).isLessThan(8);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(28);
        final View first = list.getChildAt(0);
        assertThat(rows.mVertical ? first.getTop() : first.getLeft()).isEqualTo(-11);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(step + distance);
        assertThat(list.scrollByPixels(-distance)).isEqualTo(-distance);
        assertThat(list.getFirstVisiblePosition()).isOne();
    }

    private SurfaceListView attachedList(final PrependRows rows) {
        final int resource =
                rows.mVertical
                        ? R.layout.surface_vertical_list_view
                        : R.layout.surface_spaced_list_view;
        final SurfaceListView list = (SurfaceListView) View.inflate(mActivity, resource, null);
        list.setAdapter(rows);
        mActivity.setContentView(list);
        layout(list, 192);
        assertThat(list.isAttachedToWindow()).isTrue();
        return list;
    }

    private static final class ReadingPrependListener implements OnPrependAnchorListener {
        private final SurfaceListView mList;
        private final PrependRows mRows;
        private int mCalls;

        ReadingPrependListener(final SurfaceListView list, final PrependRows rows) {
            mList = list;
            mRows = rows;
        }

        @Override
        public void onItemsPrepended(final int count, final int firstPosition) {
            mCalls++;
            assertThat(mList.getFirstVisiblePosition()).isEqualTo(45 + mCalls);
            assertThat(mList.getScrollOffsetPixels()).isEqualTo(mCalls == 1 ? 4547 : 4647);
            if (mCalls == 1) mRows.prepend(true);
        }
    }

    private static final class RegroupingList extends ListView<BaseAdapter> {
        private RegroupingLayout mLayout;

        RegroupingList(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attrs) {
            final AdapterViewManager manager = new AdapterViewManager();
            mLayout = new RegroupingLayout(this, manager);
            return createAdapterViewInitializer(context, false, manager, mLayout, true, null, 0);
        }
    }

    private static final class RegroupingLayout extends ListLayoutManager {
        private int mFirstAtPrepend = -1;

        RegroupingLayout(final RegroupingList host, final AdapterViewManager manager) {
            super(
                    host,
                    host,
                    manager,
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true));
        }

        @Override
        protected boolean usesStandardLinearExtentIndex() {
            return true;
        }

        @Override
        protected boolean onItemsPrependedGeometry(final int count) {
            mFirstAtPrepend = getFirstVisibleAdapterPosition();
            return true;
        }
    }

    private static final class PrependListener implements OnPrependAnchorListener {
        private int mCalls;

        @Override
        public void onItemsPrepended(final int count, final int firstPosition) {
            assertThat(count).isOne();
            assertThat(firstPosition).isZero();
            mCalls++;
        }
    }

    private static final class PrependRows extends Rows implements ItemExtentProvider {
        private int mSpecialSize = 120;
        private int mInserted;
        private long mGeneration;
        private boolean mPositional;
        private boolean mPrefix;
        private boolean mStalePrefix;
        private boolean mRefreshOnPrefix;
        private SettleListView mReplaceOnPrefix;
        private SettleListView mSelectOnPrefix;
        private boolean mChangeOnPrefix;
        private int mReads;

        PrependRows(final boolean vertical) {
            super(vertical);
        }

        @Override
        public View getView(
                final int position, final View view, final ViewGroup parent, final Object payload) {
            view.setTag(payload);
            return view;
        }

        void prepend(final boolean bump) {
            if (bump) mGeneration++;
            mCount++;
            mInserted++;
            notifyItemRangeInserted(0, 1);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            return position - mInserted;
        }

        @Override
        int extent(final int position) {
            if (getItemId(position) != 18) return 100;
            if (mPositional) return position % 2 == 0 ? 120 : 36;
            return mSpecialSize;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            mReads++;
            return extent(position);
        }

        @Override
        public long getItemExtentPrefix(
                final int end, final ViewGroup viewport, final boolean vertical) {
            if (!mPrefix) return -1L;
            if (mReplaceOnPrefix != null) {
                final SettleListView list = mReplaceOnPrefix;
                mReplaceOnPrefix = null;
                list.setAdapter(new PrependRows(true));
                list.setSelection(5);
            }
            if (mSelectOnPrefix != null) {
                final SettleListView list = mSelectOnPrefix;
                mSelectOnPrefix = null;
                list.setSelection(5);
            }
            if (mChangeOnPrefix) {
                mChangeOnPrefix = false;
                notifyItemRangeChanged(46, 1, "changed");
            }
            if (mRefreshOnPrefix) {
                mRefreshOnPrefix = false;
                notifyDataSetChanged();
            }
            if (mStalePrefix) return end * 100L;
            final int special = mInserted + 18;
            return end * 100L + (end > special ? extent(special) - 100 : 0);
        }

        @Override
        public long getItemExtentGeneration() {
            return mGeneration;
        }
    }

    private CountingListView list(final int resource, final BaseAdapter rows) {
        final CountingListView list = (CountingListView) View.inflate(mActivity, resource, null);
        list.setAdapter(rows);
        layout(list, 192);
        return list;
    }

    private SettleListView settleList(final int resource, final BaseAdapter rows) {
        final SettleListView list = (SettleListView) View.inflate(mActivity, resource, null);
        list.setAdapter(rows);
        layout(list, 192);
        return list;
    }

    private SurfaceListView surfaceList(final int resource, final BaseAdapter rows) {
        final SurfaceListView list = (SurfaceListView) View.inflate(mActivity, resource, null);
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
            final AbstractAdapterView<?, ?> oracle, final AbstractAdapterView<?, ?> list) {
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

    private static final class FocusSnapshot {
        private final CountingListView mList;
        private final int mFocusedPosition;
        private final Rect mFocusedBounds;
        private final int mSelectedPosition;
        private final int mReturnBinds;
        private final int mChildCount;

        FocusSnapshot(
                final CountingListView list,
                final int focusedPosition,
                final Rect focusedBounds,
                final int selectedPosition,
                final int returnBinds,
                final int childCount) {
            mList = list;
            mFocusedPosition = focusedPosition;
            mFocusedBounds = focusedBounds;
            mSelectedPosition = selectedPosition;
            mReturnBinds = returnBinds;
            mChildCount = childCount;
        }
    }

    private interface BindHook {
        void onBind(int position);
    }

    private interface PrefixOverride {
        long prefix(int exclusiveEnd);
    }

    private static class Rows extends IncrementalAdapter {
        final boolean mVertical;
        int mCount = 1000;
        int mBinds;
        int mScale = 1;
        int mLarge = -1;
        int mFirstMovedTo = -1;
        boolean mFocusable;
        BindHook mOnBind;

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
            if (mOnBind != null) {
                mOnBind.onBind(position);
            }
            final View row = reusable == null ? new View(parent.getContext()) : reusable;
            if (mFocusable) {
                row.setFocusable(true);
                row.setFocusableInTouchMode(true);
            }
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
        private int mExtentReads;
        private boolean mMissingMiddle;
        private int mWrongBoundary = -1;
        private int mMissingBoundary = -1;
        private int mInvalidBoundary = -1;
        private int mDriftFromRow;
        private int mDriftPerRow;
        private int mReverseOnBoundary = -1;
        private boolean mReverseDuringSearch;
        private ListView<?> mReverseHost;
        private ListView<?> mStackFromEndHost;
        private Runnable mOnPrefixQuery;
        private PrefixOverride mCustomPrefix;
        private long mGeneration;
        private SectionAdapter mRemoveFrom;

        @Override
        public long getItemExtentGeneration() {
            if (mStackFromEndHost != null) {
                final ListView<?> host = mStackFromEndHost;
                mStackFromEndHost = null;
                host.setStackFromEnd(true);
            }
            return mGeneration;
        }

        PrefixRows(final boolean vertical) {
            super(vertical);
            mCount = Integer.MAX_VALUE;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            mExtentReads++;
            return extent(position);
        }

        @Override
        public long getItemExtentPrefix(
                final int end, final ViewGroup viewport, final boolean vertical) {
            assertThat(vertical).isEqualTo(mVertical);
            mPrefixes++;
            if (mReverseHost != null
                    && (end == mReverseOnBoundary
                            || (mReverseDuringSearch && end > 2000 && end < mCount))) {
                final ListView<?> host = mReverseHost;
                mReverseHost = null;
                host.setReverseLayout(true);
            }
            if (mRemoveFrom != null) {
                final SectionAdapter parent = mRemoveFrom;
                mRemoveFrom = null;
                parent.removeSection(0);
            }
            if (mOnPrefixQuery != null) {
                mOnPrefixQuery.run();
            }
            if (mCustomPrefix != null) {
                return mCustomPrefix.prefix(end);
            }
            if (end == mMissingBoundary) {
                return -1L;
            }
            if (end == mInvalidBoundary) {
                return 0L;
            }
            if (mMissingMiddle && end > 2000 && end < mCount) {
                return -1L;
            }
            final long scaled = ((end / 2L) * 80L + (end % 2) * 32L) * mScale;
            final long drift =
                    mDriftPerRow != 0 && end > mDriftFromRow
                            ? (long) (end - mDriftFromRow) * mDriftPerRow
                            : 0L;
            return scaled + drift + (end == mWrongBoundary ? 1L : 0L);
        }
    }

    private static final class ScrollRecorder implements OnScrollListener {
        private int mTotalDisplacement;

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            mTotalDisplacement += displacement;
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {}
    }

    private static final class SpacedListView extends ListView<BaseAdapter> {
        private static final int HUGE_SPACING = Integer.MAX_VALUE / 2 - 20;

        SpacedListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final LayoutManagerAttributes attributes =
                    new LayoutManagerAttributes(
                            false,
                            true,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            HUGE_SPACING,
                            true,
                            false,
                            true);
            final AdapterViewManager adapterViewManager = new AdapterViewManager();
            final ListLayoutManager layoutManager =
                    new ListLayoutManager(this, this, adapterViewManager, attributes);
            return createAdapterViewInitializer(
                    context, false, adapterViewManager, layoutManager, true, null, 0);
        }
    }

    private static class ExplicitRows extends BaseAdapter {
        final int[] mExtents;
        int mBinds;

        ExplicitRows(final int[] extents) {
            mExtents = extents;
        }

        @Override
        public int getCount() {
            return mExtents.length;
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
            final int height = mExtents[position];
            row.setLayoutParams(new ViewGroup.LayoutParams(48, height));
            return row;
        }
    }

    private static final class ExplicitPrefixRows extends ExplicitRows
            implements ItemExtentProvider {
        ExplicitPrefixRows(final int[] extents) {
            super(extents);
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            return mExtents[position];
        }

        @Override
        public long getItemExtentPrefix(
                final int end, final ViewGroup viewport, final boolean vertical) {
            long sum = 0L;
            for (int index = 0; index < end; index++) {
                sum += mExtents[index];
            }
            return sum;
        }
    }

    private static final class ExactRows extends Rows implements ItemExtentProvider {
        private int mReads;
        private int mUnknown = -1;
        private int mWrong = -1;
        private int mWrongFrom = -1;
        private int mWrongTo = -1;
        private Runnable mOnExtentQuery;
        private long mGeneration;

        ExactRows(final boolean vertical) {
            super(vertical);
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            assertThat(vertical).isEqualTo(mVertical);
            mReads++;
            if (mOnExtentQuery != null) {
                mOnExtentQuery.run();
            }
            if (position == mUnknown) return 0;
            final boolean isWrong =
                    position == mWrong
                            || (mWrongFrom >= 0 && position >= mWrongFrom && position < mWrongTo);
            return extent(position) + (isWrong ? 1 : 0);
        }

        @Override
        public long getItemExtentGeneration() {
            return mGeneration;
        }
    }
}
