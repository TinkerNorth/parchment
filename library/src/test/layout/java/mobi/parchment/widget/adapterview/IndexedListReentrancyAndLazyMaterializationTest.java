// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import android.widget.FrameLayout;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class IndexedListReentrancyAndLazyMaterializationTest
        extends IndexedListLayoutManagerTestSupport {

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
}
