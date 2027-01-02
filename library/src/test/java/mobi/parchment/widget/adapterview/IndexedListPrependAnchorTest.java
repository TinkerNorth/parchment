// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AdapterViewSurfaceTest.SurfaceListView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class IndexedListPrependAnchorTest extends IndexedListLayoutManagerTestSupport {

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
}
