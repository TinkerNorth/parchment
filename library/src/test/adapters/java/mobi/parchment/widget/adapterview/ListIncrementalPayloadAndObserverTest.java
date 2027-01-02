// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.ListLayoutManagerUpdatesTestSupport.CARD;
import static mobi.parchment.widget.adapterview.ListLayoutManagerUpdatesTestSupport.SIZE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import android.database.DataSetObserver;
import android.view.View;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.ListLayoutManagerUpdatesTestSupport.Rows;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class ListIncrementalPayloadAndObserverTest {

    private final ListLayoutManagerUpdatesTestSupport mHost =
            new ListLayoutManagerUpdatesTestSupport();

    @Before
    public void attach() {
        mHost.attach();
    }

    @Test
    public void adjacentPrefetchWaitsForAnEnteringRowAndReusesItsBindingAtTheEdge() {
        mHost.mList.setItemViewCacheSize(2);
        mHost.mList.setItemPrefetchEnabled(true);
        mHost.recycler().recycle(mHost.obtain(7));
        mHost.mRows.mBinds.clear();
        final AbstractAdapterView<?, ?> host = mHost.mList;
        final LayoutManager<?> layout = mHost.initializer().getLayoutManager();
        layout.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        assertThat(mHost.mRows.mBinds).isEmpty();
        host.scrollForInput(-16);
        layout.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        assertThat(mHost.mRows.mBinds).containsExactly(5);
        mHost.mRows.mBinds.clear();
        host.scrollForInput(-8);
        assertThat(layout.getViewForPosition(5)).isNotNull();
        assertThat(mHost.mRows.mBinds).isEmpty();
    }

    @Test
    public void indexedIdentityLookupChecksOneCandidateAndFallsBackForAnIncorrectHint() {
        final IndexedRows rows = new IndexedRows();
        mHost.mList.setAdapter(rows);
        rows.mReads = 0;
        rows.mPosition = 7;
        assertThat(mHost.recycler().findStableId(17L, 1)).isEqualTo(7);
        assertThat(rows.mReads).isEqualTo(2);
        rows.mPosition = 2;
        assertThat(mHost.recycler().findStableId(17L, 1)).isEqualTo(7);
        rows.mPosition = rows.getCount();
        assertThat(mHost.recycler().findStableId(17L, 1)).isEqualTo(7);
        rows.mReads = 0;
        rows.mPosition = -1;
        assertThat(mHost.recycler().findStableId(100L, -1)).isEqualTo(-1);
        assertThat(rows.mReads).isZero();
    }

    @Test
    public void detachingDuringIndexLookupSkipsTheObsoleteCandidate() {
        final IndexedRows rows = new IndexedRows();
        mHost.mList.setAdapter(rows);
        rows.mReads = 0;
        rows.mPosition = 7;
        rows.mDetachOnLookup = mHost.mList;
        assertThat(mHost.recycler().findStableId(17L, -1))
                .isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(mHost.mList.getAdapter()).isNull();
        assertThat(rows.mReads).isZero();
    }

    @Test
    public void detachingWhileCheckingAnIndexDiscardsEvenAMatchingId() {
        final IndexedRows rows = new IndexedRows();
        mHost.mList.setAdapter(rows);
        rows.mPosition = 7;
        rows.mDetachOnRead = mHost.mList;
        assertThat(mHost.recycler().findStableId(17L, -1))
                .isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(mHost.mList.getAdapter()).isNull();
    }

    @Test
    public void detachingDuringTheFallbackScanStopsFurtherIdReads() {
        final IndexedRows rows = new IndexedRows();
        mHost.mList.setAdapter(rows);
        rows.mReads = 0;
        rows.mPosition = rows.getCount();
        rows.mDetachOnRead = mHost.mList;
        assertThat(mHost.recycler().findStableId(17L, -1))
                .isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(mHost.mList.getAdapter()).isNull();
        assertThat(rows.mReads).isOne();
    }

    @Test
    public void changingOneDetachedRowPreservesTheUnchangedBinding() {
        mHost.mList.setItemViewCacheSize(2);
        final View unchanged = mHost.cache(5);
        mHost.cache(6);
        mHost.mRows.mBinds.clear();
        mHost.mRows.notifyItemRangeChanged(6, 1, "badge");
        assertThat(mHost.obtain(5)).isSameAs(unchanged);
        mHost.obtain(6);
        assertThat(mHost.mRows.mBinds).containsExactly(6);
    }

    @Test
    public void detachedRowsFollowInsertMoveAndRemovalWithoutStableIds() {
        mHost.mRows.mStable = false;
        mHost.mList.setItemViewCacheSize(2);
        final View survivor = mHost.cache(6);
        mHost.cache(7);
        mHost.mRows.mIds.add(5, 99);
        mHost.mRows.notifyItemRangeInserted(5, 1);
        Collections.swap(mHost.mRows.mIds, 7, 8);
        mHost.mRows.notifyItemRangeMoved(7, 8, 1);
        mHost.mRows.mIds.remove(7);
        mHost.mRows.notifyItemRangeRemoved(7, 1);
        mHost.mRows.mBinds.clear();
        assertThat(mHost.obtain(7)).isSameAs(survivor);
        assertThat(mHost.mRows.mBinds).isEmpty();
        mHost.obtain(6);
        assertThat(mHost.mRows.mBinds).containsExactly(6);
    }

    @Test
    public void aRetypedOrReidentifiedDetachedRowRebindsAndItsNeighborSurvives() {
        mHost.mList.setItemViewCacheSize(3);
        final View unchanged = mHost.cache(5);
        mHost.cache(6);
        mHost.cache(7);
        mHost.mRows.mAlternateAt = 6;
        mHost.mRows.mIds.set(7, 77);
        mHost.mRows.mBinds.clear();
        mHost.mRows.notifyItemRangeChanged(1, 1, null);
        assertThat(mHost.obtain(5)).isSameAs(unchanged);
        assertThat(mHost.obtain(6).getId()).isEqualTo(Rows.ALTERNATE);
        assertThat(mHost.obtain(7).getTag()).isEqualTo(77);
        assertThat(mHost.mRows.mBinds).containsExactly(1, 6, 7);
    }

    @Test
    public void contentOnly_bindsOneOfFiveCardsWithNoLayout() {
        final CountingViewportEntries entries = CountingViewportEntries.install(mHost.mList);
        final View before = mHost.mList.getChildAt(2);
        mHost.mRows.notifyItemRangeChanged(2, 1, "badge");
        assertThat(entries.mScans).isZero();
        assertThat(mHost.mRows.mBinds).containsExactly(2);
        assertThat(before.getTag()).isEqualTo("badge");
        assertThat(mHost.mList.getChildAt(2)).isSameAs(before);
        assertThat(mHost.mList.isLayoutRequested()).isFalse();
    }

    @Test
    public void nullPayload_fullyBindsEachDrawnCardInRange() {
        mHost.mRows.notifyItemRangeChanged(3, 4, null);
        assertThat(mHost.mRows.mBinds).containsExactlyInAnyOrder(3, 4);
        assertThat(mHost.mList.isLayoutRequested()).isFalse();
    }

    @Test
    public void offscreenAndEmptyChanges_skipVisibleRows() {
        final CountingViewportEntries entries = CountingViewportEntries.install(mHost.mList);
        mHost.mRows.notifyItemRangeChanged(5, 2, "badge");
        mHost.mRows.notifyItemRangeChanged(0, 0, null);
        assertThat(entries.mScans).isZero();
        assertThat(mHost.mRows.mBinds).isEmpty();
        assertThat(mHost.mList.isLayoutRequested()).isFalse();
    }

    @Test
    public void aChangeInAnOffscreenSectionSkipsTheAttachedWindow() {
        final Rows first = new Rows();
        final Rows second = new Rows();
        final SectionAdapter sections = new SectionAdapter(4, false);
        sections.insertSection(0, first);
        sections.insertSection(1, second);
        final ListView<SectionAdapter> list =
                View.inflate(mHost.mList.getContext(), R.layout.surface_vertical_list_view, null)
                        .findViewById(R.id.surface_vertical_list_view);
        list.setAdapter(sections);
        mHost.mContent.addView(list, new FrameLayout.LayoutParams(SIZE, SIZE));
        ParchmentViewTestFixtures.layoutExactly(list, SIZE, SIZE);
        final CountingViewportEntries entries = CountingViewportEntries.install(list);
        first.mBinds.clear();

        second.notifyItemRangeChanged(0, 1, "other section");
        first.notifyItemRangeChanged(6, 1, "past window");
        assertThat(entries.mScans).isZero();
        first.notifyItemRangeChanged(1, 1, "visible");
        assertThat(entries.mScans).isZero();
        assertThat(first.mBinds).containsExactly(1);
        assertThat(second.mBinds).isEmpty();
    }

    @Test
    public void aRangeInTheGapAcrossTheCircularSeamSkipsTheWindowButBothEndsStillRebind() {
        final AnimationFrameSchedulingTest.CountingListView list =
                (AnimationFrameSchedulingTest.CountingListView)
                        View.inflate(
                                mHost.mList.getContext(),
                                R.layout.counting_circular_list_view,
                                null);
        mHost.mList.setAdapter(null);
        list.setAdapter(mHost.mRows);
        mHost.mContent.addView(list, new FrameLayout.LayoutParams(SIZE, SIZE));
        ParchmentViewTestFixtures.layoutExactly(list, SIZE, SIZE);
        final AbstractAdapterView<?, ?> host = list;
        host.scrollForInput(16);
        final int first = list.getPositionForView(list.getChildAt(0));
        final int last = list.getPositionForView(list.getChildAt(list.getChildCount() - 1));
        assertThat(first).isGreaterThan(last + 1);
        final CountingViewportEntries entries = CountingViewportEntries.install(list);
        mHost.mRows.mBinds.clear();

        mHost.mRows.notifyItemRangeChanged(last + 1, first - last - 1, "offscreen");
        assertThat(entries.mScans).isZero();
        mHost.mRows.notifyItemRangeChanged(first, 1, "tail");
        mHost.mRows.notifyItemRangeChanged(last, 1, "head");
        assertThat(entries.mScans).isZero();
        assertThat(mHost.mRows.mBinds).containsExactly(first, last);
    }

    @Test
    public void changedSize_isMeasuredAtTheNextLayout() {
        mHost.mRows.notifyItemRangeChanged(1, 1, "grow");
        assertThat(mHost.mList.isLayoutRequested()).isTrue();
        mHost.layout();
        assertThat(mHost.mList.getChildAt(1).getHeight()).isEqualTo(2 * CARD);
        assertThat(mHost.mList.getChildAt(2).getTop()).isEqualTo(3 * CARD);
    }

    @Test
    public void differentType_rebuildsUsingACompatibleView() {
        mHost.mRows.mAlternateAt = 1;
        mHost.mRows.notifyItemRangeChanged(1, 1, "badge");
        mHost.layout();
        assertThat(mHost.mList.getChildAt(1).getId()).isEqualTo(Rows.ALTERNATE);
    }

    @Test
    public void replacedView_isAdmittedThroughNormalLayout() {
        mHost.mRows.mReplace = true;
        final View before = mHost.mList.getChildAt(2);
        mHost.mRows.notifyItemRangeChanged(2, 1, null);
        mHost.layout();
        assertThat(mHost.mList.getChildAt(2)).isNotSameAs(before);
    }

    @Test
    public void coalescedInsertMoveAndRemoval_keepAnchorSelectionAndFocusedDescendant() {
        final View focused = mHost.mList.getChildAt(2).findViewById(Rows.CHILD);
        assertThat(focused.requestFocus()).isTrue();
        mHost.mList.setSelection(2);
        mHost.layout();
        mHost.mRows.mIds.add(0, 99);
        mHost.mRows.notifyItemRangeInserted(0, 1);
        Collections.swap(mHost.mRows.mIds, 3, 4);
        mHost.mRows.notifyItemRangeMoved(3, 4, 1);
        mHost.mRows.mIds.remove(2);
        mHost.mRows.notifyItemRangeRemoved(2, 1);
        mHost.layout();

        assertThat(mHost.mList.getSelectedItemPosition()).isEqualTo(3);
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mHost.mList.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(mHost.mList.getChildAt(0).getTop()).isZero();
        assertThat(mHost.mList.findFocus())
                .isSameAs(mHost.mList.getSelectedView().findViewById(Rows.CHILD));
    }

    @Test
    public void fullReorderWithStableIds_keepsTheSelectedItemAndAnchorAcrossTwoNotifications() {
        mHost.mList.setSelection(2);
        mHost.layout();
        Collections.reverse(mHost.mRows.mIds);
        mHost.mRows.notifyDataSetChanged();
        Collections.swap(mHost.mRows.mIds, 7, 2);
        mHost.mRows.notifyDataSetChanged();
        mHost.layout();

        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mHost.mList.getSelectedItemPosition()).isEqualTo(5);
        assertThat(mHost.mList.getFirstVisiblePosition()).isEqualTo(2);
    }

    @Test
    public void removingTheSelectedItem_selectsTheFollowingItemOrTheNewLastOne() {
        mHost.mList.setSelection(2);
        mHost.layout();
        mHost.mRows.mIds.remove(2);
        mHost.mRows.notifyItemRangeRemoved(2, 1);
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(13);
        mHost.mRows.mIds.subList(1, mHost.mRows.getCount()).clear();
        mHost.mRows.notifyItemRangeRemoved(1, 6);
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(10);
    }

    @Test
    public void rangeMoveAcrossASelectionWithoutStableIds_mapsPositions() {
        mHost.mRows.mStable = false;
        mHost.mList.setSelection(2);
        mHost.layout();
        Collections.rotate(mHost.mRows.mIds.subList(1, 7), -2);
        mHost.mRows.notifyItemRangeMoved(1, 5, 2);
        assertThat(mHost.mList.getSelectedItemPosition()).isEqualTo(6);
        Collections.rotate(mHost.mRows.mIds.subList(0, 7), 2);
        mHost.mRows.notifyItemRangeMoved(5, 0, 2);
        assertThat(mHost.mList.getSelectedItemPosition()).isEqualTo(1);
    }

    @Test
    public void emptyAndRefill_updatesTheEmptyViewAndDropsSelection() {
        final View empty = new View(mHost.mList.getContext());
        mHost.mContent.addView(empty);
        mHost.mList.setEmptyView(empty);
        mHost.mList.setSelection(1);
        mHost.mRows.mIds.clear();
        mHost.mRows.notifyItemRangeRemoved(0, 8);
        assertThat(empty.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mHost.mList.getSelectedItemPosition()).isEqualTo(-1);
        mHost.mRows.mIds.add(87);
        mHost.mRows.notifyItemRangeInserted(0, 1);
        mHost.layout();
        assertThat(empty.getVisibility()).isEqualTo(View.GONE);
        assertThat(mHost.mList.getChildCount()).isEqualTo(1);
    }

    @Test
    public void platformObservers_receiveOneChangePerEditAndUnregisterNormally() {
        final Counter counter = new Counter();
        mHost.mRows.registerDataSetObserver(counter);
        mHost.mRows.notifyItemRangeChanged(2, 1, null);
        mHost.mRows.unregisterDataSetObserver(counter);
        mHost.mRows.notifyItemRangeChanged(2, 1, null);
        assertThat(counter.mChanges).isEqualTo(1);
    }

    @Test
    public void aFullRefreshSkipsRemovedObserversAndWaitsToNotifyNewOnes() {
        final Rows rows = new Rows();
        final Counter removed = new Counter();
        final Counter added = new Counter();
        final Counter shifted = new Counter();
        final ReplacingObserver retained = new ReplacingObserver(rows, removed, added);
        rows.registerDataSetObserver(removed);
        rows.registerDataSetObserver(shifted);
        rows.registerDataSetObserver(retained);
        rows.notifyDataSetChanged();
        assertThat(retained.mChanges).isEqualTo(1);
        assertThat(shifted.mChanges).isEqualTo(1);
        assertThat(removed.mChanges).isZero();
        assertThat(added.mChanges).isZero();
        rows.notifyDataSetInvalidated();
        assertThat(retained.mInvalidations).isEqualTo(1);
        assertThat(shifted.mInvalidations).isEqualTo(1);
        assertThat(removed.mInvalidations).isZero();
        assertThat(added.mInvalidations).isEqualTo(1);
    }

    @Test
    public void aFullRefreshDefersAnEqualReplacementAndSkipsTheRemovedObserver() {
        final Rows rows = new Rows();
        final EqualObserver removed = new EqualObserver();
        final EqualObserver added = new EqualObserver();
        rows.registerDataSetObserver(removed);
        final ReplacingObserver retained = new ReplacingObserver(rows, removed, added);
        rows.registerDataSetObserver(retained);
        rows.notifyDataSetChanged();
        assertThat(retained.mChanges).isEqualTo(1);
        assertThat(removed.mChanges).isZero();
        assertThat(added.mChanges).isZero();
        rows.notifyDataSetChanged();
        assertThat(retained.mChanges).isEqualTo(2);
        assertThat(removed.mChanges).isZero();
        assertThat(added.mChanges).isEqualTo(1);
    }

    @Test
    public void invalidationDefersAnEqualReplacementAndSkipsTheRemovedObserver() {
        final Rows rows = new Rows();
        final EqualObserver removed = new EqualObserver();
        final EqualObserver added = new EqualObserver();
        rows.registerDataSetObserver(removed);
        final ReplacingObserver retained = new ReplacingObserver(rows, removed, added);
        rows.registerDataSetObserver(retained);
        rows.notifyDataSetInvalidated();
        assertThat(retained.mInvalidations).isEqualTo(1);
        assertThat(removed.mInvalidations).isZero();
        assertThat(added.mInvalidations).isZero();
        rows.unregisterDataSetObserver(added);
    }

    @Test
    public void anEditDefersAnEqualReplacementAndSkipsTheRemovedObserver() {
        final Rows rows = new Rows();
        final EqualObserver removed = new EqualObserver();
        final EqualObserver added = new EqualObserver();
        rows.registerDataSetObserver(removed);
        final ReplacingObserver retained = new ReplacingObserver(rows, removed, added);
        rows.registerDataSetObserver(retained);
        rows.notifyItemRangeChanged(2, 1, null);
        assertThat(retained.mChanges).isEqualTo(1);
        assertThat(removed.mEdits).isZero();
        assertThat(added.mEdits).isZero();
        rows.notifyItemRangeChanged(2, 1, null);
        assertThat(retained.mChanges).isEqualTo(2);
        assertThat(removed.mEdits).isZero();
        assertThat(added.mEdits).isEqualTo(1);
    }

    @Test
    public void oldAdapterNotificationsAfterReplacementLeaveTheNewViewsAlone() {
        final Rows replacement = new Rows();
        mHost.mList.setAdapter(replacement);
        mHost.layout();
        replacement.mBinds.clear();
        mHost.mRows.notifyItemRangeChanged(0, 1, "old");
        assertThat(replacement.mBinds).isEmpty();
        assertThat(mHost.mList.getChildAt(0).getTag()).isEqualTo(10);
    }

    @Test
    public void invalidRangeFailsBeforeAnObserverUsesIt() {
        assertThatIllegalArgumentException().isThrownBy(this::changePastEnd);
        assertThatIllegalArgumentException().isThrownBy(this::changeWithOverflow);
        assertThatIllegalArgumentException().isThrownBy(this::moveBeforeStart);
    }

    private void changePastEnd() {
        mHost.mRows.notifyItemRangeChanged(8, 1, null);
    }

    private void changeWithOverflow() {
        mHost.mRows.notifyItemRangeInserted(2, Integer.MAX_VALUE);
    }

    private void moveBeforeStart() {
        mHost.mRows.notifyItemRangeMoved(-1, 2, 1);
    }

    private static final class IndexedRows extends Rows implements StableIdLookup {
        private int mPosition;
        private int mReads;
        private ListView<Rows> mDetachOnLookup;
        private ListView<Rows> mDetachOnRead;

        @Override
        public int positionForStableId(final long id) {
            if (mDetachOnLookup != null) mDetachOnLookup.setAdapter(null);
            return mPosition;
        }

        @Override
        public long getItemId(final int position) {
            mReads++;
            if (mDetachOnRead != null) mDetachOnRead.setAdapter(null);
            return super.getItemId(position);
        }
    }

    private static final class CountingViewportEntries extends ArrayList<Object> {
        private static final long serialVersionUID = 1L;
        private int mScans;

        private static CountingViewportEntries install(final AbstractAdapterView<?, ?> host) {
            final AdapterViewInitializer<?> initializer =
                    ReflectionHelpers.getField(host, "mAdapterViewInitializer");
            final AdapterViewManager recycler = initializer.getAdapterViewManager();
            final Object cache = ReflectionHelpers.getField(recycler, "mCache");
            final List<?> viewportEntries = recycler.viewportEntriesForTest();
            final CountingViewportEntries counting = new CountingViewportEntries();
            counting.addAll(viewportEntries);
            ReflectionHelpers.setField(cache, "mViewportEntries", counting);
            return counting;
        }

        @Override
        public Object get(final int index) {
            mScans++;
            return super.get(index);
        }

        @Override
        public Iterator<Object> iterator() {
            mScans++;
            return super.iterator();
        }

        @Override
        public ListIterator<Object> listIterator() {
            mScans++;
            return super.listIterator();
        }

        @Override
        public ListIterator<Object> listIterator(final int index) {
            mScans++;
            return super.listIterator(index);
        }
    }

    private static final class Counter extends DataSetObserver {
        private int mChanges;
        private int mInvalidations;

        @Override
        public void onChanged() {
            mChanges++;
        }

        @Override
        public void onInvalidated() {
            mInvalidations++;
        }
    }

    private static final class ReplacingObserver extends DataSetObserver {
        private final Rows mRows;
        private final DataSetObserver mRemoved;
        private final DataSetObserver mAdded;
        private int mChanges;
        private int mInvalidations;

        private ReplacingObserver(
                final Rows rows, final DataSetObserver removed, final DataSetObserver added) {
            mRows = rows;
            mRemoved = removed;
            mAdded = added;
        }

        @Override
        public void onChanged() {
            mChanges++;
            replaceOnce();
        }

        @Override
        public void onInvalidated() {
            mInvalidations++;
            replaceOnce();
        }

        private void replaceOnce() {
            if (mChanges + mInvalidations != 1) return;
            mRows.unregisterDataSetObserver(mRemoved);
            mRows.registerDataSetObserver(mAdded);
        }
    }

    private static final class EqualObserver extends ItemUpdateObserver {
        private int mChanges;
        private int mInvalidations;
        private int mEdits;

        @Override
        public void onChanged() {
            mChanges++;
        }

        @Override
        public void onInvalidated() {
            mInvalidations++;
        }

        @Override
        void onItemsUpdated(final AdapterUpdate update) {
            mEdits++;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof EqualObserver;
        }

        @Override
        public int hashCode() {
            return EqualObserver.class.hashCode();
        }
    }
}
