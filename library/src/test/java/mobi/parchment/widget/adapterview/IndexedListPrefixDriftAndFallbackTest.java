// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AdapterViewSurfaceTest.SurfaceListView;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class IndexedListPrefixDriftAndFallbackTest
        extends IndexedListLayoutManagerTestSupport {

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

    private static int dragVertically(final AbstractAdapterView<?, ?> list, final int distance) {
        list.mAdapterViewInitializer.getChildTouchListener().accumulateDrag(0f, distance);
        return list.mFramePipeline.layoutTouchDrag();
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
}
