// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class RowLifecycleTest {
    private final AdapterViewManager mRecycler = new AdapterViewManager();
    private final FrameLayout mParent =
            new FrameLayout(ApplicationProvider.getApplicationContext());
    private final Rows mRows = new Rows();

    @Before
    public void install() {
        mRecycler.setAdapter(mRows);
        mRecycler.setItemViewCacheSize(1);
    }

    private Row obtain(final int position) {
        return (Row) mRecycler.getView(mParent, position, 0, 0);
    }

    @Test
    public void exactCacheKeepsItemWorkUntilTheRowBecomesTypedScrap() {
        final Row row = obtain(0);
        mRecycler.recycleDetached(row);
        assertThat(obtain(0)).isSameAs(row);
        assertThat(row.mEvents).containsExactly("bind 0");
        mRecycler.recycleDetached(row);
        mRecycler.invalidateBoundViews();
        assertThat(row.mEvents).containsExactly("bind 0", "unbind");
        assertThat(obtain(2)).isSameAs(row);
        mRecycler.discard(row);
        mRecycler.recycle(row);
        assertThat(row.mEvents).containsExactly("bind 0", "unbind", "bind 2", "unbind", "release");
    }

    @Test
    public void rejectedConvertIsReleasedEvenWhenTheAdapterReturnsAnotherView() {
        final Row row = obtain(0);
        mRecycler.recycle(row);
        mRows.mReject = true;
        assertThat(obtain(1)).isNotSameAs(row);
        assertThat(row.mEvents).containsExactly("bind 0", "unbind", "release");
    }

    @Test
    public void aPrefetchEvictionUnbindsTheOldItemAndReleasesARejectedDonor() {
        mRecycler.setItemPrefetchEnabled(true);
        final Row first = obtain(0);
        mRecycler.recycleDetached(first);
        mRows.mReject = true;
        assertThat(mRecycler.prefetch(mParent, 1, 0, 0, Long.MAX_VALUE)).isTrue();
        assertThat(first.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(obtain(1).mEvents).containsExactly("bind 1");
    }

    @Test
    public void aDonorThatBecomesTransientOnUnbindCannotAdmitAPrefetchCreate() {
        mRecycler.setItemPrefetchEnabled(true);
        final Row first = obtain(0);
        mRecycler.recycleDetached(first);
        first.mBecomeTransientOnUnbind = true;
        assertThat(mRecycler.prefetch(mParent, 1, 0, 0, Long.MAX_VALUE)).isFalse();
        assertThat(first.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(mRows.mLast).isSameAs(first);
    }

    @Test
    public void aPrefetchDonorCanInvalidateTheGenerationDuringItsUnbind() {
        mRecycler.setItemPrefetchEnabled(true);
        final Row first = obtain(0);
        mRecycler.recycleDetached(first);
        first.mClearOnUnbind = mRecycler;
        assertThat(mRecycler.prefetch(mParent, 1, 0, 0, Long.MAX_VALUE)).isFalse();
        assertThat(first.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(mRows.mLast).isSameAs(first);
    }

    @Test
    public void replacingTheAdapterWhileDrainingUpdateScrapReleasesEveryOldRow() {
        final Row first = obtain(0);
        final Row second = obtain(1);
        final RangeUpdate append = new RangeUpdate(RangeUpdate.Kind.INSERT, 7, 1, 0, null);
        mRecycler.scrapForUpdate(first, append);
        mRecycler.scrapForUpdate(second, append);
        first.mRemoveAdapterOnUnbind = mRecycler;
        mRecycler.finishUpdateLayout();
        assertThat(first.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(second.mEvents).containsExactly("bind 1", "unbind", "release");
        mRecycler.setAdapter(new Rows());
        assertThat(obtain(0)).isNotSameAs(first).isNotSameAs(second);
    }

    @Test
    public void replacingTheAdapterDuringAnUpdateTypeLookupCannotRetainTheOldBinding() {
        final Row original = obtain(0);
        mRows.mReplaceOnTypeRead = mRecycler;
        final RangeUpdate append = new RangeUpdate(RangeUpdate.Kind.INSERT, 7, 1, 0, null);
        mRecycler.scrapForUpdate(original, append);
        assertThat(obtain(0)).isNotSameAs(original);
        assertThat(original.mEvents).containsExactly("bind 0", "unbind", "release");
    }

    @Test
    public void throwingBindReleasesTheOfferedConvert() {
        final Row row = obtain(0);
        mRecycler.recycle(row);
        mRows.mFail = true;
        assertThatIllegalStateException().isThrownBy(this::obtainNext);
        assertThat(row.mEvents).containsExactly("bind 0", "unbind", "release");
    }

    private void obtainNext() {
        obtain(1);
    }

    @Test
    public void aReplacementReturnedDuringAPayloadBindIsReleasedWhenLayoutTakesOver() {
        final Row row = obtain(0);
        mRows.mReject = true;
        assertThat(mRecycler.rebind(mParent, row, 0, "change")).isFalse();
        assertThat(mRows.mLast.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(row.mEvents).containsExactly("bind 0");
    }

    @Test
    public void transientRowsAreReleasedFromTheBoundCacheAndTheTypedPool() {
        final Row cached = obtain(0);
        final Row pooled = obtain(1);
        mRecycler.recycleDetached(cached);
        mRecycler.recycle(pooled);
        cached.setHasTransientState(true);
        pooled.setHasTransientState(true);
        final Row next = obtain(0);
        assertThat(next).isNotSameAs(cached).isNotSameAs(pooled);
        assertThat(cached.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(pooled.mEvents).containsExactly("bind 1", "unbind", "release");
    }

    @Test
    public void ignoredAndTransientRowsNeverEnterEitherJumpCache() {
        mRows.mIgnored = true;
        final Row probe = obtain(0);
        final Row outgoing = obtain(1);
        mRecycler.beginJump(1, true);
        mRecycler.keepJumpTarget(probe);
        mRecycler.recycleOutgoing(outgoing);
        mRecycler.finishJump();
        assertThat(probe.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(outgoing.mEvents).containsExactly("bind 1", "unbind", "release");
        mRows.mIgnored = false;
        final Row transientRow = obtain(2);
        transientRow.setHasTransientState(true);
        mRecycler.recycleDetached(transientRow);
        assertThat(transientRow.mEvents).containsExactly("bind 2", "unbind", "release");
    }

    @Test
    public void jumpDonorsLoseTheirItemBeforeReuseAndAnExactProbeKeepsItsBinding() {
        final Row donor = obtain(0);
        final Row outgoing = obtain(1);
        mRecycler.recycleDetached(donor);
        mRecycler.beginJump(1, true);
        mRecycler.recycleOutgoing(outgoing);
        assertThat(obtain(2)).isSameAs(donor);
        assertThat(donor.mEvents).containsExactly("bind 0", "unbind", "bind 2");
        mRecycler.keepJumpTarget(donor);
        assertThat(obtain(2)).isSameAs(donor);
        mRecycler.finishJump();
        assertThat(donor.mEvents).containsExactly("bind 0", "unbind", "bind 2");
        assertThat(obtain(1)).isSameAs(outgoing);
        assertThat(outgoing.mEvents).containsExactly("bind 1");
    }

    @Test
    public void aTransientPriorJumpDonorIsReleasedInsteadOfRebound() {
        final Row donor = obtain(0);
        mRecycler.recycleDetached(donor);
        donor.setHasTransientState(true);
        mRecycler.beginJump(1, true);
        assertThat(obtain(1)).isNotSameAs(donor);
        assertThat(donor.mEvents).containsExactly("bind 0", "unbind", "release");
    }

    @Test
    public void unusedProbeAndExcessScrapAreReleasedWhenTheWindowSettles() {
        final Row probe = obtain(0);
        final Row retained = obtain(1);
        mRecycler.beginJump(1, true);
        mRecycler.keepJumpTarget(probe);
        mRecycler.recycleOutgoing(retained);
        mRecycler.finishJump();
        assertThat(probe.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(retained.mEvents).containsExactly("bind 1");
    }

    @Test
    public void fullScrapPoolReleasesOverflowImmediatelyAndOthersOnClear() {
        final Row[] rows = new Row[6];
        for (int index = 0; index < rows.length; index++) rows[index] = obtain(index);
        for (final Row row : rows) mRecycler.recycle(row);
        assertThat(rows[0].mEvents).containsExactly("bind 0", "unbind");
        assertThat(rows[5].mEvents).containsExactly("bind 5", "unbind", "release");
        mRecycler.clearRecycledViews();
        mRecycler.clearRecycledViews();
        for (int index = 0; index < rows.length; index++) {
            assertThat(rows[index].mEvents).containsExactly("bind " + index, "unbind", "release");
        }
    }

    @Test
    public void replacementReleasesEachAttachedCachedPooledAndProbedRowOnce() {
        final Row visible = obtain(0);
        final Row cached = obtain(1);
        final Row pooled = obtain(2);
        final Row probe = obtain(3);
        mRecycler.recycleDetached(cached);
        mRecycler.recycle(pooled);
        mRecycler.keepJumpTarget(probe);
        mRecycler.setAdapter(null);
        mRecycler.setAdapter(mRows);
        assertThat(visible.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(cached.mEvents).containsExactly("bind 1", "unbind", "release");
        assertThat(pooled.mEvents).containsExactly("bind 2", "unbind", "release");
        assertThat(probe.mEvents).containsExactly("bind 3", "unbind", "release");
    }

    @Test
    public void detachingRowsCanClearThePoolFromAnApplicationReleaseCallback() {
        final Row first = obtain(0);
        final Row second = obtain(1);
        mRecycler.recycle(first);
        mRecycler.recycle(second);
        first.mClearOnRelease = mRecycler;
        mRecycler.detach();
        assertThat(first.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(second.mEvents).containsExactly("bind 1", "unbind", "release");
    }

    static final class Row extends View implements RowLifecycle {
        final List<String> mEvents = new ArrayList<>();
        private AdapterViewManager mClearOnRelease;
        private AdapterViewManager mClearOnUnbind;
        private AdapterViewManager mRemoveAdapterOnUnbind;
        private boolean mBecomeTransientOnUnbind;

        Row(final Context context) {
            super(context);
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbind");
            if (mBecomeTransientOnUnbind) setHasTransientState(true);
            if (mClearOnUnbind != null) mClearOnUnbind.clearRecycledViews();
            if (mRemoveAdapterOnUnbind != null) mRemoveAdapterOnUnbind.setAdapter(null);
        }

        @Override
        public void onRowReleased() {
            mEvents.add("release");
            if (mClearOnRelease != null) mClearOnRelease.clearRecycledViews();
        }
    }

    private static final class Rows extends IncrementalAdapter {
        private boolean mIgnored;
        private boolean mReject;
        private boolean mFail;
        private AdapterViewManager mReplaceOnTypeRead;
        private Row mLast;

        @Override
        public int getCount() {
            return 8;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public int getItemViewType(final int position) {
            if (mReplaceOnTypeRead != null) {
                final AdapterViewManager manager = mReplaceOnTypeRead;
                mReplaceOnTypeRead = null;
                manager.setAdapter(new Rows());
            }
            return mIgnored ? Adapter.IGNORE_ITEM_VIEW_TYPE : 0;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            if (mFail) throw new IllegalStateException("test bind failure");
            final Row row =
                    convert == null || mReject ? new Row(parent.getContext()) : (Row) convert;
            row.mEvents.add("bind " + position);
            mLast = row;
            return row;
        }
    }
}
