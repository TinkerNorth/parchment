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
        indexed.mWrongBoundary = atSource ? 1 : 1201;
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
        indexed.mWrongBoundary = 1;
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
        offscreenIndexed.mWrongBoundary = 1;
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
        indexed.mWrongBoundary = 1;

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
        indexed.mWrongBoundary = firstDrawn + 1;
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
    public void scalarItemExtentProviderContradictionUsesMeasuredWalkWithoutMeasuredRecovery() {
        final Rows measured = new Rows(false);
        final ExactRows indexed = new ExactRows(false);
        indexed.mWrong = 1;
        final CountingListView oracle = list(R.layout.counting_list_view, measured);
        final CountingListView list = list(R.layout.counting_list_view, indexed);

        scroll(oracle, -4_013);
        scroll(list, -4_013);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isGreaterThan(80);

        indexed.mBinds = 0;
        scroll(oracle, 4_013);
        scroll(list, 4_013);
        assertSameWindow(oracle, list);
        assertThat(indexed.mBinds).isGreaterThan(80);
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
        indexed.mWrongBoundary = 1;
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
        verticalIndexed.mWrongBoundary = 1;
        final SettleListView verticalOracle =
                settleList(R.layout.settle_list_stable_free, verticalMeasured);
        final SettleListView verticalList =
                settleList(R.layout.settle_list_stable_free, verticalIndexed);
        assertMeasuredSpacedRoundTrip(verticalOracle, verticalList, verticalIndexed);

        final Rows horizontalMeasured = new Rows(false);
        final PrefixRows horizontalIndexed = new PrefixRows(false);
        horizontalMeasured.mCount = horizontalIndexed.mCount;
        horizontalIndexed.mWrongBoundary = 1;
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
        reverseIndexed.mWrongBoundary = 1;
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
        rtlIndexed.mWrongBoundary = 1;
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
        indexed.mWrongBoundary = 1;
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
        indexed.mWrongBoundary = 1;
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

        indexed.mWrongBoundary = 1;
        scroll(oracle, -4_103);
        scroll(list, -4_103);
        assertSameWindow(oracle, list);
        indexed.mWrongBoundary = -1;
        indexed.mPrefixes = 0;
        layout(oracle, 256);
        layout(list, 256);
        scroll(oracle, 4_103);
        scroll(list, 4_103);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isPositive();

        indexed.mWrongBoundary = 1;
        scroll(oracle, -4_103);
        scroll(list, -4_103);
        assertSameWindow(oracle, list);
        indexed.mWrongBoundary = -1;
        indexed.mPrefixes = 0;
        oracle.setPadding(8, 0, 8, 0);
        list.setPadding(8, 0, 8, 0);
        layout(oracle, 256);
        layout(list, 256);
        scroll(oracle, 4_103);
        scroll(list, 4_103);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isPositive();

        indexed.mWrongBoundary = 1;
        scroll(oracle, -4_103);
        scroll(list, -4_103);
        assertSameWindow(oracle, list);
        indexed.mWrongBoundary = -1;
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
        indexed.mWrongBoundary = 1;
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
        indexed.mWrongBoundary = 1;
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
        indexed.mWrongBoundary = 1;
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
        indexed.mWrongBoundary = 1;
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
        indexed.mWrongBoundary = 1;
        scroll(oracle, -4_103);
        scroll(list, -4_103);
        assertSameWindow(oracle, list);
        indexed.mPrefixes = 0;
        indexed.mGeneration++;
        indexed.mWrongBoundary = -1;
        scroll(oracle, 4_103);
        scroll(list, 4_103);
        assertSameWindow(oracle, list);
        assertThat(indexed.mPrefixes).isPositive();
        indexed.mWrongBoundary = 1;
        scroll(oracle, -4_103);
        scroll(list, -4_103);
        assertSameWindow(oracle, list);
        indexed.mPrefixes = 0;
        indexed.mWrongBoundary = -1;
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

    private static class Rows extends IncrementalAdapter {
        final boolean mVertical;
        int mCount = 1000;
        int mBinds;
        int mScale = 1;
        int mLarge = -1;
        int mFirstMovedTo = -1;
        boolean mFocusable;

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
        private boolean mMissingMiddle;
        private int mWrongBoundary = -1;
        private int mMissingBoundary = -1;
        private int mInvalidBoundary = -1;
        private int mReverseOnBoundary = -1;
        private boolean mReverseDuringSearch;
        private ListView<?> mReverseHost;
        private ListView<?> mStackFromEndHost;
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
            return scaled + (end == mWrongBoundary ? 1L : 0L);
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
