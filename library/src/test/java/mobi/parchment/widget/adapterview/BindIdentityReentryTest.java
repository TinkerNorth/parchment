// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class BindIdentityReentryTest {
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final ListView<Rows> mHost =
            new ListView<>(mActivity, Orientation.vertical, SnapPosition.onScreen);
    private final Rows mNext = new Rows();

    @Test
    public void replacingDuringStableIdCheckSkipsObsoleteCountAndMeasurement() {
        verifySwap(new Rows(), Read.STABLE);
    }

    @Test
    public void replacingDuringCountReadSkipsObsoleteIdAndMeasurement() {
        verifySwap(new Rows(), Read.COUNT);
    }

    @Test
    public void replacingDuringIdReadRetiresBeforeMeasurement() {
        verifySwap(new Rows(), Read.ID);
    }

    @Test
    public void replacingDuringStagedIdReadRetiresBeforeMeasurement() {
        verifySwap(new StagedRows(), Read.ID);
    }

    @Test
    public void replacingDuringMeasurementDefersReleaseUntilTheCallbackReturns() {
        verifySwap(new Rows(), Read.MEASURE);
    }

    @Test
    public void retryUsesTheFinalAdapterWhenCountReplacesTheIntermediateAdapter() {
        final Rows original = new Rows();
        final AdapterViewManager recycler = withDonor(original);
        original.mRead = Read.ID;
        original.mNext =
                new Rows() {
                    @Override
                    public int getCount() {
                        recycler.setAdapter(BindIdentityReentryTest.this.mNext);
                        return 0;
                    }
                };
        final View row = recycler.getView(mHost, 1, 0, 0);
        assertThat(row.getTag()).isSameAs(mNext);
        assertThat(recycler.attachedCountForTest()).isOne();
        assertThat(original.mEvents).containsExactly("rebind", "swap", "unbind", "release");
    }

    @Test
    public void retryStopsWhenEveryCountInvalidatesItsBinding() {
        final Rows original = new Rows();
        final AdapterViewManager recycler = withDonor(original);
        original.mRead = Read.ID;
        original.mNext =
                new Rows() {
                    private int mReads;

                    @Override
                    public int getCount() {
                        if (++mReads > 32) throw new AssertionError("Unbounded retry");
                        recycler.clearRecycledViews();
                        return 2;
                    }
                };
        assertThatThrownBy(() -> recycler.getView(mHost, 1, 0, 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("changed repeatedly");
        assertThat(recycler.attachedCountForTest()).isZero();
        assertThat(original.mEvents).containsExactly("rebind", "swap", "unbind", "release");
    }

    @Test
    public void replacingDuringNestedAttachedMeasurementWaitsForTheOuterCallback() {
        final Rows original = new Rows();
        final AdapterViewManager recycler = new AdapterViewManager();
        recycler.setAdapter(original);
        final View row = recycler.getView(mHost, 0, 0, 0, true);
        original.mRecycler = recycler;
        original.mNext = mNext;
        original.mRead = Read.MEASURE;
        final AdapterViewManager.Entry outer = recycler.beginRowMeasurement(row);
        try {
            final AdapterViewManager.Entry inner = recycler.beginRowMeasurement(row);
            try {
                row.forceLayout();
                recycler.measureAfterAttachment(row, 0, 0);
            } finally {
                recycler.endRowMeasurement(inner);
            }
            assertThat(original.mEvents).containsExactly("swap");
        } finally {
            recycler.endRowMeasurement(outer);
        }
        assertThat(original.mEvents).containsExactly("swap", "unbind", "release");
        assertThat(recycler.attachedCountForTest()).isZero();
    }

    @Test
    public void replacingDuringRetainedRowMeasurementWaitsForTheCallbackToReturn() {
        final Rows original = new Rows();
        mActivity.setContentView(mHost);
        mHost.setAdapter(original);
        layout();
        original.mHost = mHost;
        original.mNext = mNext;
        original.mRead = Read.MEASURE;
        mHost.getChildAt(0).requestLayout();
        layout();
        mHost.requestLayout();
        layout();
        assertThat(mHost.getAdapter()).isSameAs(mNext);
        assertThat(mHost.getChildAt(0).getTag()).isSameAs(mNext);
        assertThat(Collections.frequency(original.mEvents, "unbind")).isEqualTo(2);
        assertThat(Collections.frequency(original.mEvents, "release")).isEqualTo(2);
    }

    @Test
    public void replacingDuringAttachedRtlTileMeasurementWaitsForTheCallbackToReturn() {
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final GridPatternView<Rows> grid =
                new GridPatternView<>(mActivity, Orientation.horizontal, SnapPosition.onScreen);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        grid.addGridPatternGroupDefinition(
                Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        mActivity.setContentView(grid);
        final Rows original = new Rows();
        grid.setAdapter(original);
        original.mHost = grid;
        original.mNext = mNext;
        original.mRead = Read.MEASURE;
        layout(grid);
        grid.requestLayout();
        layout(grid);
        assertThat(grid.getAdapter()).isSameAs(mNext);
        assertThat(grid.getChildAt(0).getTag()).isSameAs(mNext);
        assertThat(original.mEvents).containsOnlyOnce("swap", "unbind", "release");
    }

    @Test
    public void replacingDuringAProbeCountSkipsTheOldAdaptersTypeLookup() {
        final AdapterViewManager recycler = new AdapterViewManager();
        final Rows original =
                new Rows() {
                    @Override
                    public int getCount() {
                        recycler.setAdapter(BindIdentityReentryTest.this.mNext);
                        return 2;
                    }

                    @Override
                    public int getItemViewType(final int position) {
                        throw new AssertionError("Obsolete type lookup");
                    }
                };
        recycler.setAdapter(original);
        assertThat(recycler.hasBoundCached(0)).isFalse();
        recycler.setAdapter(original);
        assertThat(recycler.estimateRemainingPrepNanos(0)).isZero();
        recycler.setAdapter(original);
        assertThat(recycler.estimateUiPrepNanos(0)).isZero();
    }

    @Test
    public void replacingDuringATypeLookupDropsTheObsoleteEstimate() {
        final AdapterViewManager recycler = new AdapterViewManager();
        recycler.setAdapter(
                new Rows() {
                    @Override
                    public int getItemViewType(final int position) {
                        recycler.setAdapter(BindIdentityReentryTest.this.mNext);
                        return 0;
                    }
                });
        assertThat(recycler.estimateUiPrepNanos(0)).isZero();
    }

    @Test
    public void replacingDuringAnIdLookupCannotReturnTheOldId() {
        final AdapterViewManager recycler = new AdapterViewManager();
        recycler.setAdapter(
                new Rows() {
                    @Override
                    public long getItemId(final int position) {
                        recycler.setAdapter(BindIdentityReentryTest.this.mNext);
                        return position;
                    }
                });
        assertThat(recycler.stableIdAt(1)).isNull();
    }

    @Test
    public void replacingDuringScrollLookupSkipsTheReplacementCountAfterTheSwap() {
        final Rows original =
                new Rows() {
                    @Override
                    public boolean hasStableIds() {
                        if (mNext != null) {
                            mHost.setAdapter(mNext);
                            mNext.mEvents.clear();
                        }
                        return true;
                    }
                };
        mActivity.setContentView(mHost);
        mHost.setAdapter(original);
        layout();
        original.mHost = mHost;
        original.mNext =
                new Rows() {
                    @Override
                    public int getCount() {
                        mEvents.add("count");
                        return 2;
                    }
                };
        mHost.scrollToPosition(1);
        assertThat(mHost.getAdapter()).isSameAs(original.mNext);
        assertThat(original.mNext.mEvents).isEmpty();
    }

    @Test
    public void aReboundLocalDonorCannotBecomeAHitForTheReplacement() {
        verifyDonor(new Rows(), Read.ID);
    }

    @Test
    public void aReboundStagedDonorCannotBecomeAHitForTheReplacement() {
        verifyDonor(new StagedRows(), Read.ID);
    }

    @Test
    public void measuringAReboundDonorCannotReturnTheReleasedRow() {
        verifyDonor(new Rows(), Read.MEASURE);
    }

    @Test
    public void measuringAStagedDonorCannotReturnTheReleasedRow() {
        verifyDonor(new StagedRows(), Read.MEASURE);
    }

    @Test
    public void invalidatingDuringMeasurementDiscardsOnlyTheObsoleteBinding() {
        final Rows original = new Rows();
        final AdapterViewManager recycler = withDonor(original);
        original.mRead = Read.MEASURE;
        original.mNext = null;
        final View current = recycler.getView(mHost, 1, 0, 0);
        assertThat(current).isNotSameAs(original.mDonor);
        assertThat(recycler.isAttached(original.mDonor)).isFalse();
        assertThat(recycler.isAttached(current)).isTrue();
        assertThat(recycler.attachedCountForTest()).isOne();
        assertThat(original.mEvents).startsWith("rebind", "clear", "unbind", "release");
        assertThat(original.mEvents).containsOnlyOnce("unbind", "release");
    }

    @Test
    public void remeasuringAnExactHitCannotReturnTheReleasedRow() {
        final Rows original = new Rows();
        final AdapterViewManager recycler = new AdapterViewManager();
        recycler.setAdapter(original);
        recycler.setItemViewCacheSize(1);
        final View first = recycler.getView(mHost, 0, 0, 0);
        recycler.recycleDetached(first);
        first.forceLayout();
        original.mRecycler = recycler;
        original.mNext = mNext;
        original.mRead = Read.MEASURE;
        final View result = recycler.getView(mHost, 0, 0, 0);
        assertThat(result.getTag()).isSameAs(mNext);
        assertThat(recycler.isAttached(first)).isFalse();
        assertThat(original.mEvents).containsExactly("swap", "unbind", "release");
    }

    @Test
    public void invalidatingPrefetchDuringCountSkipsIdLookupAndRetiresTheDonor() {
        final Rows original = new Rows();
        final AdapterViewManager recycler = withDonor(original);
        recycler.setItemPrefetchEnabled(true);
        original.mRead = Read.COUNT;
        original.mNext = null;
        assertThat(recycler.prefetch(mHost, 1, 0, 0, Long.MAX_VALUE)).isFalse();
        assertThat(recycler.boundEntriesForTest()).isEmpty();
        recycler.clearRecycledViews();
        assertThat(original.mEvents).containsExactly("rebind", "clear", "unbind", "release");
    }

    private AdapterViewManager withDonor(final Rows original) {
        final AdapterViewManager recycler = new AdapterViewManager();
        recycler.setAdapter(original);
        recycler.setItemViewCacheSize(1);
        final View donor = recycler.getView(mHost, 0, 0, 0);
        donor.forceLayout();
        recycler.recycle(donor);
        original.mEvents.clear();
        original.mDonor = donor;
        original.mBound = false;
        original.mRecycler = recycler;
        original.mNext = mNext;
        return recycler;
    }

    private void verifyDonor(final Rows original, final Read read) {
        final AdapterViewManager recycler = withDonor(original);
        original.mRead = read;
        final View result = recycler.getView(mHost, 1, 0, 0);
        assertThat(result.getTag()).isSameAs(mNext);
        recycler.recycleDetached(result);
        assertThat(recycler.getView(mHost, 1, 0, 0)).isSameAs(result);
        recycler.setAdapter(null);
        assertThat(original.mEvents).containsExactly("rebind", "swap", "unbind", "release");
    }

    private void verifySwap(final Rows original, final Read read) {
        mActivity.setContentView(mHost);
        mHost.setAdapter(original);
        original.mHost = mHost;
        original.mNext = mNext;
        original.mRead = read;
        layout();
        assertThat(mHost.getAdapter()).isSameAs(mNext);
        mHost.requestLayout();
        layout();
        assertThat(mHost.getChildCount()).isEqualTo(2);
        assertThat(mHost.getChildAt(0).getTag()).isSameAs(mNext);
        assertThat(mHost.getChildAt(1).getTag()).isSameAs(mNext);
        assertThat(original.mEvents).containsExactly("swap", "unbind", "release");
    }

    private void layout() {
        layout(mHost);
    }

    private static void layout(final View host) {
        final int spec = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY);
        host.measure(spec, spec);
        host.layout(0, 0, 240, 240);
    }

    private enum Read {
        STABLE,
        COUNT,
        ID,
        MEASURE
    }

    private static class Rows extends BaseAdapter {
        final List<String> mEvents = new ArrayList<>();
        AbstractAdapterView<Rows, ?> mHost;
        AdapterViewManager mRecycler;
        Rows mNext;
        Read mRead;
        boolean mBound;
        View mDonor;

        final void bound(final View row) {
            if (row == mDonor) mEvents.add("rebind");
            mBound = true;
        }

        private void inspect(final Read read) {
            if (!mBound || (mHost == null && mRecycler == null)) return;
            if (mRead == null) {
                mEvents.add(read.name());
            } else if (read == mRead) {
                mRead = null;
                if (mNext == null) {
                    mEvents.add("clear");
                    mRecycler.clearRecycledViews();
                } else {
                    mEvents.add("swap");
                    if (mHost != null) mHost.setAdapter(mNext);
                    else mRecycler.setAdapter(mNext);
                }
            }
        }

        @Override
        public boolean hasStableIds() {
            inspect(Read.STABLE);
            return true;
        }

        @Override
        public int getCount() {
            inspect(Read.COUNT);
            return 2;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            inspect(Read.ID);
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View row = recycled != null ? recycled : new Card(parent.getContext(), this);
            bound(row);
            return row;
        }
    }

    private static final class StagedRows extends Rows implements StagedAdapter {
        @Override
        public View createView(final Context context, final ViewGroup parent, final int type) {
            return new Card(context, this);
        }

        @Override
        public void bindView(final int position, final View row, final ViewGroup parent) {
            bound(row);
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            throw new AssertionError("Expected a staged bind");
        }
    }

    private static final class Card extends View implements RowLifecycle {
        private final Rows mRows;
        private boolean mReleased;

        Card(final Context context, final Rows rows) {
            super(context);
            mRows = rows;
            setTag(rows);
            setLayoutParams(new ViewGroup.LayoutParams(240, 80));
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mRows.inspect(Read.MEASURE);
            super.onMeasure(width, height);
            assertThat(mReleased).isFalse();
        }

        @Override
        public void onRowUnbound() {
            mRows.mEvents.add("unbind");
        }

        @Override
        public void onRowReleased() {
            mReleased = true;
            mRows.mEvents.add("release");
        }
    }
}
