// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.pm.ApplicationInfo;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AdapterViewSurfaceTest.SurfaceListView;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class IndexedListMeasuredRecoveryTest extends IndexedListLayoutManagerTestSupport {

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

    private SurfaceListView surfaceList(final int resource, final BaseAdapter rows) {
        final SurfaceListView list = (SurfaceListView) View.inflate(mActivity, resource, null);
        list.setAdapter(rows);
        layout(list, 192);
        return list;
    }
}
