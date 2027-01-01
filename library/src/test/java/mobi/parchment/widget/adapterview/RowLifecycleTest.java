// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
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

    private void disablePrefetch() {
        mRecycler.setItemPrefetchEnabled(false);
    }

    private void shrinkCacheToOne() {
        mRecycler.setItemViewCacheSize(1);
    }

    private void removeAdapter() {
        mRecycler.setAdapter(null);
    }

    private void replaceAdapter() {
        mRecycler.setAdapter(new Rows());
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
        final Row replacement = obtain(1);
        assertThat(replacement).isNotSameAs(row);
        assertThat(row.mEvents).containsExactly("bind 0", "unbind", "release");
        mRecycler.recycle(replacement);
        mRows.mReject = false;
        assertThat(obtain(2)).isSameAs(replacement);
        assertThat(replacement.mEvents).containsExactly("bind 1", "unbind", "bind 2");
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
        first.mOnUnbind = mRecycler::clearRecycledViews;
        assertThat(mRecycler.prefetch(mParent, 1, 0, 0, Long.MAX_VALUE)).isFalse();
        assertThat(first.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(mRows.mLast).isSameAs(first);
    }

    @Test
    public void disablingPrefetchWhileReleasingATransientCacheHitSkipsTheNewBind() {
        mRecycler.setItemPrefetchEnabled(true);
        final Row cached = obtain(0);
        mRecycler.recycleDetached(cached);
        cached.setHasTransientState(true);
        cached.mOnRelease = this::disablePrefetch;

        assertThat(mRecycler.prefetch(mParent, 0, 0, 0, Long.MAX_VALUE)).isFalse();
        assertThat(cached.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(mRows.mLast).isSameAs(cached);
    }

    @Test
    public void releasingATransientCacheEntryCanClearTheRemainingEntriesDuringLookup() {
        mRecycler.setItemPrefetchEnabled(true);
        mRecycler.setItemViewCacheSize(2);
        final Row older = obtain(0);
        final Row newer = obtain(1);
        mRecycler.recycleDetached(older);
        mRecycler.recycleDetached(newer);
        newer.setHasTransientState(true);
        newer.mOnRelease = mRecycler::clearRecycledViews;

        assertThat(mRecycler.prefetch(mParent, 1, 0, 0, Long.MAX_VALUE)).isFalse();
        assertThat(newer.mEvents).containsExactly("bind 1", "unbind", "release");
        assertThat(older.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(mRows.mLast).isSameAs(newer);
    }

    @Test
    public void shrinkingTheCacheDuringTransientReleaseFindsTheSurvivingExactBinding() {
        mRecycler.setItemPrefetchEnabled(true);
        mRecycler.setItemViewCacheSize(3);
        final Row oldest = obtain(0);
        final Row survivor = obtain(1);
        final Row newest = obtain(1);
        mRecycler.recycleDetached(oldest);
        mRecycler.recycleDetached(survivor);
        mRecycler.recycleDetached(newest);
        newest.setHasTransientState(true);
        newest.mOnRelease = this::shrinkCacheToOne;

        assertThat(obtain(1)).isSameAs(survivor);
        assertThat(survivor.mEvents).containsExactly("bind 1");
        assertThat(oldest.mEvents).containsExactly("bind 0", "unbind");
        assertThat(newest.mEvents).containsExactly("bind 1", "unbind", "release");
    }

    @Test
    public void disablingPrefetchDuringTypeLookupDeclinesAnExistingCachedRow() {
        mRecycler.setItemPrefetchEnabled(true);
        final Row cached = obtain(0);
        mRecycler.recycleDetached(cached);
        mRows.mOnTypeRead = this::disablePrefetch;

        assertThat(mRecycler.prefetch(mParent, 0, 0, 0, Long.MAX_VALUE)).isFalse();
        assertThat(obtain(0)).isSameAs(cached);
        assertThat(cached.mEvents).containsExactly("bind 0");
    }

    @Test
    public void removingTheAdapterDuringCountLookupDeclinesPrefetch() {
        mRecycler.setItemPrefetchEnabled(true);
        mRows.mRemoveAdapterOnCount = mRecycler;
        assertThat(mRecycler.prefetch(mParent, 0, 0, 0, Long.MAX_VALUE)).isFalse();
        assertThat(mRows.mLast).isNull();
    }

    @Test
    public void disablingPrefetchDuringBindingReleasesTheNewRow() {
        mRecycler.setItemPrefetchEnabled(true);
        obtain(0);
        mRows.mDisablePrefetchOnBind = mRecycler;

        assertThat(mRecycler.prefetch(mParent, 1, 0, 0, Long.MAX_VALUE)).isFalse();
        final Row discarded = mRows.mLast;
        assertThat(discarded.mEvents).containsExactly("bind 1", "unbind", "release");
        assertThat(obtain(1)).isNotSameAs(discarded);
    }

    @Test
    public void disablingPrefetchWhileEvictingAnIncompatibleRowReleasesTheNewRow() {
        mRows.mTypeCount = 2;
        mRecycler.setAdapter(mRows);
        mRecycler.setItemPrefetchEnabled(true);
        obtain(1);
        final Row cached = obtain(0);
        mRecycler.recycleDetached(cached);
        cached.mOnUnbind = this::disablePrefetch;

        assertThat(mRecycler.prefetch(mParent, 3, 0, 0, Long.MAX_VALUE)).isFalse();
        final Row discarded = mRows.mLast;
        assertThat(cached.mEvents).containsExactly("bind 0", "unbind");
        assertThat(discarded.mEvents).containsExactly("bind 3", "unbind", "release");
        assertThat(obtain(3)).isNotSameAs(discarded);
    }

    @Test
    public void replacingTheAdapterWhileDrainingUpdateScrapReleasesEveryOldRow() {
        final Row first = obtain(0);
        final Row second = obtain(1);
        final RangeUpdate append = new RangeUpdate(RangeUpdate.Kind.INSERT, 7, 1, 0, null);
        mRecycler.scrapForUpdate(first, append);
        mRecycler.scrapForUpdate(second, append);
        first.mOnUnbind = this::removeAdapter;
        mRecycler.finishUpdateLayout();
        assertThat(first.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(second.mEvents).containsExactly("bind 1", "unbind", "release");
        mRecycler.setAdapter(new Rows());
        assertThat(obtain(0)).isNotSameAs(first).isNotSameAs(second);
    }

    @Test
    public void replacingTheAdapterDuringAnUpdateTypeLookupCannotRetainTheOldBinding() {
        final Row original = obtain(0);
        mRows.mOnTypeRead = this::replaceAdapter;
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
        first.mOnRelease = mRecycler::clearRecycledViews;
        mRecycler.detach();
        assertThat(first.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(second.mEvents).containsExactly("bind 1", "unbind", "release");
    }

    @Test
    public void compatibleSiblingTakesAnUnboundRowAndAlwaysRunsItsOwnFullBind() {
        final SharedRowPool pool = new SharedRowPool(2);
        final AdapterViewManager first = sharing(pool);
        final AdapterViewManager second = sharing(pool);
        final Row row = (Row) first.getView(mParent, 0, 32, 32);
        first.recycle(row);
        assertThat(row.mEvents).containsExactly("bind 0", "unbind");
        assertThat(second.getView(mParent, 7, 64, 64)).isSameAs(row);
        assertThat(row.mEvents).containsExactly("bind 0", "unbind", "bind 7");
        first.clearRecycledViews();
        assertThat(row.mEvents).doesNotContain("release");
        second.recycle(row);
        pool.clear();
        pool.clear();
        assertThat(row.mEvents).endsWith("bind 7", "unbind", "release");
    }

    @Test
    public void unrelatedRowTypesAndThemedContextsNeverReceiveTheDonorAndCapacityIsGlobal() {
        final SharedRowPool pool = new SharedRowPool(1);
        final AdapterViewManager first = sharing(pool);
        final AdapterViewManager other = sharing(new SharedRowPool(1));
        final Row donor = (Row) first.getView(mParent, 0, 0, 0);
        final Row overflow = (Row) first.getView(mParent, 1, 0, 0);
        first.recycle(donor);
        first.recycle(overflow);
        assertThat(overflow.mEvents).containsExactly("bind 1", "unbind", "release");
        assertThat(other.getView(mParent, 0, 0, 0)).isNotSameAs(donor);
        final FrameLayout themed =
                new FrameLayout(
                        new android.view.ContextThemeWrapper(
                                mParent.getContext(), android.R.style.Theme_Material));
        assertThat(sharing(pool).getView(themed, 0, 0, 0)).isNotSameAs(donor);
        assertThat(sharing(pool).getView(mParent, 2, 0, 0)).isSameAs(donor);
    }

    @Test
    public void transientOrRejectedSharedRowsReleaseOnceAndNeverReachAnotherBinder() {
        final SharedRowPool pool = new SharedRowPool(2);
        final AdapterViewManager first = sharing(pool);
        final Row transientRow = (Row) first.getView(mParent, 0, 0, 0);
        first.recycle(transientRow);
        transientRow.setHasTransientState(true);
        final AdapterViewManager second = sharing(pool);
        final Row good = (Row) second.getView(mParent, 1, 0, 0);
        assertThat(good).isNotSameAs(transientRow);
        assertThat(transientRow.mEvents).containsExactly("bind 0", "unbind", "release");
        second.recycle(good);
        final Rows rejecting = new SharedRows(pool);
        rejecting.mReject = true;
        first.setAdapter(rejecting);
        assertThat(first.getView(mParent, 2, 0, 0)).isNotSameAs(good);
        assertThat(good.mEvents).containsExactly("bind 1", "unbind", "release");
    }

    @Test
    public void closingTheScreenReleasesCurrentAndFutureOffersEvenWhenReleaseClearsThePool() {
        final SharedRowPool pool = new SharedRowPool(2);
        final AdapterViewManager first = sharing(pool);
        final Row retained = (Row) first.getView(mParent, 0, 0, 0);
        final Row attached = (Row) first.getView(mParent, 1, 0, 0);
        first.recycle(retained);
        retained.mOnRelease = pool::clear;
        pool.close();
        first.recycle(attached);
        pool.close();
        assertThat(retained.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(attached.mEvents).containsExactly("bind 1", "unbind", "release");
        assertThat(sharing(pool).getView(mParent, 2, 0, 0)).isNotIn(retained, attached);
    }

    @Test
    public void
            finishUpdateLayout_reentrantSetAdapterDuringFinalizeDetached_retiresEntryWithoutCorruptingNewScrap() {
        final AdapterViewManager recycler = new AdapterViewManager();
        final Rows firstAdapter = new Rows();
        final Rows secondAdapter = new Rows();
        recycler.setAdapter(firstAdapter);
        recycler.setItemViewCacheSize(2);

        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<Rows> host = new ListView<>(activity);
        activity.setContentView(host, new FrameLayout.LayoutParams(200, 200));
        final AbstractAdapterView<?, ?> hostView = host;
        recycler.setLifecycleHook(hostView.mHostPort);

        final Row row = (Row) recycler.getView(host, 0, 0, 0);
        hostView.addViewInAdapterView(row, 0, new ViewGroup.LayoutParams(200, 50));
        assertThat(row.isAttachedToWindow()).isTrue();
        hostView.mDetachedHost.detachViewForLayout(row, RemovalReason.SCROLL_OFF);
        recycler.scrapForUpdate(row, null);

        row.addOnAttachStateChangeListener(
                new View.OnAttachStateChangeListener() {
                    @Override
                    public void onViewAttachedToWindow(final View view) {}

                    @Override
                    public void onViewDetachedFromWindow(final View view) {
                        view.removeOnAttachStateChangeListener(this);
                        recycler.setAdapter(secondAdapter);
                    }
                });

        recycler.finishUpdateLayout();
        assertThat(row.mEvents).containsExactly("bind 0", "unbind", "release");
        final Row newRow = (Row) recycler.getView(host, 0, 0, 0);
        assertThat(newRow).isNotSameAs(row);
    }

    @Test
    public void
            updateScrapEntryFromRangeUpdate_survivesObtainViewAndRecycleMeasuredWithoutAdmittingToBound() {
        mRecycler.setItemViewCacheSize(2);
        final Row row = obtain(0);
        final RangeUpdate tailInsert = new RangeUpdate(RangeUpdate.Kind.INSERT, 6, 1, 0, null);
        mRecycler.scrapForUpdate(row, tailInsert);

        final int generation = mRecycler.bindingGeneration();
        assertThat(obtain(0)).isSameAs(row);
        mRecycler.recycleMeasured(row, generation);
        mRecycler.finishUpdateLayout();

        // Must have bypassed mBound (because mFromDataUpdate survived obtainView ->
        // recycleMeasured)
        // and transitioned to mScrap with onRowUnbound().
        assertThat(row.mEvents).containsExactly("bind 0", "unbind");
    }

    private static AdapterViewManager sharing(final SharedRowPool pool) {
        final AdapterViewManager recycler = new AdapterViewManager();
        recycler.setAdapter(new SharedRows(pool));
        return recycler;
    }

    private static final class SharedRows extends Rows implements SharedRowPoolProvider {
        private final SharedRowPool mPool;

        SharedRows(final SharedRowPool pool) {
            mPool = pool;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int type) {
            return mPool;
        }
    }

    static final class Row extends View implements RowLifecycle {
        final List<String> mEvents = new ArrayList<>();
        private Runnable mOnRelease;
        private Runnable mOnUnbind;
        private boolean mBecomeTransientOnUnbind;

        Row(final Context context) {
            super(context);
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbind");
            if (mBecomeTransientOnUnbind) setHasTransientState(true);
            if (mOnUnbind != null) mOnUnbind.run();
        }

        @Override
        public void onRowReleased() {
            mEvents.add("release");
            if (mOnRelease != null) mOnRelease.run();
        }
    }

    private static class Rows extends IncrementalAdapter {
        private int mTypeCount = 1;
        private boolean mIgnored;
        private boolean mReject;
        private boolean mFail;
        private AdapterViewManager mRemoveAdapterOnCount;
        private AdapterViewManager mDisablePrefetchOnBind;
        private Runnable mOnTypeRead;
        private Row mLast;

        @Override
        public int getCount() {
            if (mRemoveAdapterOnCount != null) mRemoveAdapterOnCount.setAdapter(null);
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
        public int getViewTypeCount() {
            return mTypeCount;
        }

        @Override
        public int getItemViewType(final int position) {
            if (mOnTypeRead != null) {
                final Runnable onRead = mOnTypeRead;
                mOnTypeRead = null;
                onRead.run();
            }
            return mIgnored ? Adapter.IGNORE_ITEM_VIEW_TYPE : position % mTypeCount;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            if (mFail) throw new IllegalStateException("test bind failure");
            final Row row =
                    convert == null || mReject ? new Row(parent.getContext()) : (Row) convert;
            row.mEvents.add("bind " + position);
            mLast = row;
            if (mDisablePrefetchOnBind != null)
                mDisablePrefetchOnBind.setItemPrefetchEnabled(false);
            return row;
        }
    }
}
