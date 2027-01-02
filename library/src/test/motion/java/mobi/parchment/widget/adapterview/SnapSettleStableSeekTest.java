// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.widget.AdapterView;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.ScrollCompletionTest.Receipt;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleGridPatternView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleGridView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class SnapSettleStableSeekTest extends SnapSettleTestSupport {

    @Test
    public void stableSeekUsesItsOwnLineAndTheNextOrdinarySeekUsesTheConfiguredCenter() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 60);
        final SeekRows rows = new SeekRows(mActivity, 60);
        rows.mWatchedId = 1021;
        view.setAdapter(rows);
        layOutAtRest(view);
        assertThat(view.smoothScrollToItemId(1021, new SnapAlignment(.25, 0, 4))).isTrue();
        idleMainLooper();
        assertSettled(view);
        assertThat(topOfPosition(view, 21)).isEqualTo(79);
        assertThat(rows.mLookups).isOne();
        assertThat(view.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        smoothScroll(view, 7);
        assertThat(topOfPosition(view, 7)).isEqualTo(110);
    }

    @Test
    public void anAcceptedStableSeekKeepsItsReadingLineWhenTheTailAppends() {
        final SettleListView view = listView(R.layout.settle_list_stable_free, 80, 3);
        final SeekRows rows = new SeekRows(mActivity, 3);
        view.setAdapter(rows);
        layOutAtRest(view);
        view.setFollowTailThreshold(0);
        assertThat(view.smoothScrollToItemId(1001, new SnapAlignment(0, 0, 30))).isTrue();
        rows.setCount(50);
        layOutAtRest(view);
        idleMainLooper();
        assertThat(topOfPosition(view, 1)).isEqualTo(30);
        assertThat(view.getScrollItemState().getScrollState()).isEqualTo(ScrollState.idle);
    }

    @Test
    public void stableSeekFollowsTheItemAfterRefreshAndStopsWhenTheIdentityIsRemoved() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 100);
        final SeekRows rows = new SeekRows(mActivity, 100);
        rows.mWatchedId = 1089;
        view.setAdapter(rows);
        layOutAtRest(view);
        final SnapAlignment start = new SnapAlignment(0, 0, 0);
        assertThat(view.smoothScrollToItemId(1089, start)).isTrue();
        rows.mBase = 1020;
        rows.notifyDataSetChanged();
        layOutAtRest(view);
        idleMainLooper();
        assertThat(topOfPosition(view, 69)).isZero();
        assertThat(rows.mLookups).isEqualTo(2);
        assertThat(view.smoothScrollToItemId(1021, start)).isTrue();
        rows.mBase = 1040;
        rows.notifyDataSetChanged();
        layOutAtRest(view);
        idleMainLooper();
        assertSettled(view);
        assertThat(view.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void latestAcceptedStableSeekWinsAndUnknownIdsLeaveItRunning() {
        final SettleListView view = listView(R.layout.settle_list_centered_loop, 80, 30);
        final SeekRows rows = new SeekRows(mActivity, 30);
        view.setAdapter(rows);
        layOutAtRest(view);
        assertThat(view.smoothScrollToItemId(1017, new SnapAlignment(0, 0, 0))).isTrue();
        assertThat(view.smoothScrollToItemId(1029, new SnapAlignment(1, 1, 0))).isTrue();
        assertThat(view.smoothScrollToItemId(987654321L, null)).isFalse();
        idleMainLooper();
        assertThat(topOfPosition(view, 29)).isEqualTo(192);
        assertThat(view.getSelectedItemId()).isEqualTo(1029);
        assertThat(view.getSelectedItemPosition()).isEqualTo(29);
    }

    @Test
    public void adapterReplacementCancelsAStableSeekEvenWhenTheNewAdapterContainsThatId() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 60);
        view.setAdapter(new SeekRows(mActivity, 60));
        layOutAtRest(view);
        assertThat(view.smoothScrollToItemId(1029, new SnapAlignment(1, 1, 0))).isTrue();
        view.setAdapter(new SeekRows(mActivity, 60));
        layOutAtRest(view);
        idleMainLooper();
        assertSettled(view);
        assertThat(view.getLayoutManager().getViewForPosition(29)).isNull();
    }

    @Test
    public void stableSeekAcceptsTheFirstFallbackMatchAndRejectsUnknownOrUnstableIds() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 45);
        final SnapAlignment line = new SnapAlignment(.25, 0, 0);
        assertThat(view.smoothScrollToItemId(3, line)).isFalse();
        view.setAdapter(new DuplicateRows(mActivity));
        layOutAtRest(view);
        assertThat(view.smoothScrollToItemId(77, line)).isTrue();
        idleMainLooper();
        assertThat(topOfPosition(view, 3)).isEqualTo(75);
        assertThat(view.smoothScrollToItemId(-1, line)).isFalse();
        assertThat(topOfPosition(view, 3)).isEqualTo(75);
    }

    @Test
    public void aStableSeekInAFreeScrollingListKeepsExternalFocusAndDoesNotSelect() {
        final SettleListView view = listView(R.layout.settle_list_stable_free, 80, 37);
        view.setAdapter(new SeekRows(mActivity, 37));
        layOutAtRest(view);
        final android.widget.Button editor = new android.widget.Button(mActivity);
        editor.setFocusableInTouchMode(true);
        mContent.addView(editor);
        assertThat(editor.requestFocusFromTouch()).isTrue();
        assertThat(view.smoothScrollToItemId(1025, new SnapAlignment(1, 1, 0))).isTrue();
        idleMainLooper();
        assertThat(topOfPosition(view, 25)).isEqualTo(220);
        assertThat(view.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(editor.hasFocus()).isTrue();
    }

    @Test
    public void stableSeekAlignsTheWholeGridBandAndTheWholePatternGroup() {
        final SnapAlignment line = new SnapAlignment(.25, 0, 0);
        final SettleGridView grid =
                gridView(R.layout.settle_grid_center, new SeekRows(mActivity, 54));
        assertThat(grid.smoothScrollToItemId(1017, line)).isTrue();
        idleMainLooper();
        assertThat(topOfPosition(grid, 17)).isEqualTo(75);
        final SettleGridPatternView pattern = centerGridPatternView(54);
        pattern.setAdapter(new SeekRows(mActivity, 54));
        layOutAtRest(pattern);
        assertThat(pattern.smoothScrollToItemId(1022, line)).isTrue();
        idleMainLooper();
        assertThat(topOfPosition(pattern, 21)).isEqualTo(75);
        assertThat(topOfPosition(pattern, 22)).isGreaterThan(75);
    }

    @Test
    public void aStableLookupThatAcceptsANewerSeekCannotReplaceItWithItsOlderResult() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 50);
        final SeekRows rows = new SeekRows(mActivity, 50);
        view.setAdapter(rows);
        layOutAtRest(view);
        final List<String> receipts = new ArrayList<>();
        rows.mDuringLookup = new NestedItemSeek(view, 1013, true, new Receipt(receipts, "nested"));
        assertThat(
                        view.smoothScrollToItemId(
                                1033, new SnapAlignment(0, 0), new Receipt(receipts, "outer")))
                .isFalse();
        idleMainLooper();
        assertThat(topOfPosition(view, 13)).isEqualTo(75);
        assertThat(receipts).containsExactly("nested COMPLETED");
    }

    @Test
    public void aRejectedNestedIdLookupLeavesTheValidOuterSeekInControl() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 50);
        final SeekRows rows = new SeekRows(mActivity, 50);
        view.setAdapter(rows);
        layOutAtRest(view);
        final List<String> receipts = new ArrayList<>();
        rows.mDuringLookup = new NestedItemSeek(view, -987, false, new Receipt(receipts, "nested"));

        assertThat(
                        view.smoothScrollToItemId(
                                1033, new SnapAlignment(0, 0), new Receipt(receipts, "outer")))
                .isTrue();
        idleMainLooper();
        assertThat(topOfPosition(view, 33)).isZero();
        assertThat(receipts).containsExactly("outer COMPLETED");
    }

    @Test
    public void stableSeekDoesNotScanAMillionIdsWhenTheAdapterSuppliesItsIndex() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 7);
        final SeekRows rows = new SeekRows(mActivity, 1_000_000);
        view.setAdapter(rows);
        layOutAtRest(view);
        final long id = 999_999;
        rows.mWatchedId = id;
        final int reads = rows.mIdReads;
        assertThat(view.smoothScrollToItemId(id, new SnapAlignment(0, 0))).isTrue();
        assertThat(rows.mLookups).isOne();
        assertThat(rows.mIdReads - reads).isLessThan(8);
        assertThat(view.smoothScrollToItemId(-987, null)).isFalse();
        assertThat(rows.mIdReads - reads).isLessThan(8);
        view.scrollToPosition(0);
        layOutAtRest(view);
    }

    @Test
    public void stableSeekPublishesItsTargetAndAnImmediateRevealCancelsIt() {
        final SettleListView view = listView(R.layout.settle_list_center, 80, 50);
        final SeekRows rows = new SeekRows(mActivity, 50);
        view.setAdapter(rows);
        layOutAtRest(view);
        final TargetUpdates updates = new TargetUpdates();
        view.setOnScrollListener(updates);
        view.scrollToPosition(7);
        assertThat(view.smoothScrollToItemId(1043, new SnapAlignment(0, 0))).isTrue();
        assertThat(updates.mLast.getTargetPosition()).isEqualTo(43);
        assertThat(updates.mLast.getScrollState()).isEqualTo(ScrollState.settling);
        rows.mBase = 1010;
        rows.notifyDataSetChanged();
        layOutAtRest(view);
        assertThat(view.getScrollItemState().getTargetPosition()).isEqualTo(33);
        view.scrollToPosition(15);
        layOutAtRest(view);
        idleMainLooper();
        assertThat(topOfPosition(view, 15)).isZero();
        assertThat(view.getScrollItemState().getScrollState()).isEqualTo(ScrollState.idle);
        assertThat(view.getLayoutManager().getViewForPosition(33)).isNull();
    }

    private static final class TargetUpdates implements OnScrollListener {
        private ScrollItemState mLast;

        @Override
        public void onScrollItemsChanged(
                final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
            mLast = state;
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {}

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }

    private static final class NestedItemSeek implements Runnable {
        private final SettleListView mHost;
        private final long mId;
        private final boolean mExpectedAcceptance;
        private final ScrollCompletion mCompletion;

        NestedItemSeek(
                final SettleListView host,
                final long id,
                final boolean expectedAcceptance,
                final ScrollCompletion completion) {
            mHost = host;
            mId = id;
            mExpectedAcceptance = expectedAcceptance;
            mCompletion = completion;
        }

        @Override
        public void run() {
            final boolean accepted =
                    mHost.smoothScrollToItemId(mId, new SnapAlignment(.25, 0), mCompletion);
            assertThat(accepted).isEqualTo(mExpectedAcceptance);
        }
    }

    private static final class DuplicateRows extends FixedSizeAdapter {
        DuplicateRows(final Context context) {
            super(context, 45, 80);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            return position == 3 || position == 8 ? 77 : 4000L + position;
        }
    }

    private static final class SeekRows extends FixedSizeAdapter implements StableIdLookup {
        private int mBase = 1000;
        private int mLookups;
        private int mIdReads;
        private long mWatchedId;
        private Runnable mDuringLookup;

        SeekRows(final Context context, final int count) {
            super(context, count, 80);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            mIdReads++;
            return (long) mBase + position;
        }

        @Override
        public int positionForStableId(final long id) {
            final Runnable callback = mDuringLookup;
            mDuringLookup = null;
            if (callback != null) callback.run();
            if (id == mWatchedId) mLookups++;
            final long position = id - mBase;
            return position >= 0 && position < getCount() ? (int) position : -1;
        }
    }
}
