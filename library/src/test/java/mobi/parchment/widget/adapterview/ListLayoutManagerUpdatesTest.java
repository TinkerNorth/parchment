// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.robolectric.Shadows.shadowOf;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.database.DataSetObserver;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.concurrent.TimeUnit;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public class ListLayoutManagerUpdatesTest {
    private static final int SIZE = 300;
    private static final int CARD = 64;
    private final Rows mRows = new Rows();
    private ListView<Rows> mList;
    private FrameLayout mContent;

    @Before
    public void attach() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mContent = new FrameLayout(activity);
        activity.setContentView(mContent);
        final View inflated = View.inflate(activity, R.layout.surface_vertical_list_view, null);
        mList = inflated.findViewById(R.id.surface_vertical_list_view);
        mList.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mList.setAdapter(mRows);
        mContent.addView(mList, new FrameLayout.LayoutParams(SIZE, SIZE));
        layout();
        assertThat(mList.getChildCount()).isEqualTo(5);
        mRows.mBinds.clear();
    }

    private AdapterViewInitializer<?> initializer() {
        return ReflectionHelpers.getField(mList, "mAdapterViewInitializer");
    }

    private AdapterViewManager recycler() {
        return initializer().getAdapterViewManager();
    }

    private View obtain(final int position) {
        final int spec = View.MeasureSpec.makeMeasureSpec(CARD, View.MeasureSpec.EXACTLY);
        return recycler().getView(mList, position, spec, spec);
    }

    @Test
    public void checkedRowsRemainDistinctFromKeyboardSelectionThroughReorderAndRemoval() {
        mList.setMultiSelectEnabled(true);
        mList.setSelection(0);
        mList.setItemChecked(2, true);
        mList.setItemChecked(4, true);
        assertThat(mList.getCheckedItemIds()).containsExactly(12, 14);
        assertThat(mList.getSelectedItemId()).isEqualTo(10);
        assertThat(mList.findViewWithTag(12).isActivated()).isTrue();
        Collections.swap(mRows.mIds, 2, 3);
        mRows.notifyDataSetChanged();
        layout();
        assertThat(mList.isItemChecked(3)).isTrue();
        assertThat(mList.isItemChecked(2)).isFalse();
        mRows.mIds.remove(3);
        mRows.notifyItemRangeRemoved(3, 1);
        assertThat(mList.getCheckedItemIds()).containsExactly(14);
        layout();
        mList.setMultiSelectEnabled(false);
        assertThat(mList.findViewWithTag(14).isActivated()).isFalse();
    }

    @Test
    public void checkedRemovalCallbacksSeeNoCommittedViewportUntilTheNextLayout() {
        mList.setMultiSelectEnabled(true);
        mList.setItemChecked(1, true);
        mList.setItemChecked(2, true);
        final List<ScrollItemState> states = new ArrayList<>();
        mList.setOnCheckedItemsChangedListener(host -> states.add(host.getScrollItemState()));
        assertThat(mList.getScrollItemState().getSettledPosition()).isZero();

        mRows.mIds.remove(2);
        mRows.notifyItemRangeRemoved(2, 1);
        layout();
        assertThat(mList.getScrollItemState().getSettledPosition()).isZero();
        mRows.mIds.remove(1);
        mRows.notifyDataSetChanged();
        layout();

        assertThat(states).containsExactly(ScrollItemState.EMPTY, ScrollItemState.EMPTY);
        assertThat(mList.getScrollItemState().getSettledPosition()).isZero();
    }

    @Test
    public void modifierRangesExtendAndContractAroundTheirOriginalKey() {
        mList.setMultiSelectEnabled(true);
        mList.setSelection(1);
        assertThat(modifierKey(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON)).isTrue();
        assertThat(modifierKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON)).isTrue();
        assertThat(modifierKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON)).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactlyInAnyOrder(11, 12, 13);
        assertThat(modifierKey(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.META_SHIFT_ON)).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactlyInAnyOrder(11, 12);
        assertThat(mList.getSelectedItemId()).isEqualTo(12);
    }

    @Test
    @org.robolectric.annotation.Config(sdk = {24, 33, 35, 36})
    public void selectionActionsExposeIndependentCheckedStateToAService() {
        mList.setMultiSelectEnabled(true);
        final View row = mList.findViewWithTag(12);
        assertThat(mList.createAccessibilityNodeInfo().getCollectionInfo().getSelectionMode())
                .isEqualTo(AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE);
        assertThat(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SELECT, null))
                .isTrue();
        final AccessibilityNodeInfo info = row.createAccessibilityNodeInfo();
        assertThat(isNodeChecked(info)).isTrue();
        assertThat(info.getCollectionItemInfo().isSelected()).isTrue();
        assertThat(
                        row.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_CLEAR_SELECTION, null))
                .isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
    }

    private static boolean isNodeChecked(final AccessibilityNodeInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            return info.getChecked() == AccessibilityNodeInfo.CHECKED_STATE_TRUE;
        }
        return isLegacyChecked(info);
    }

    @SuppressWarnings("deprecation") // isChecked is the only checked getter on API 21–35.
    private static boolean isLegacyChecked(final AccessibilityNodeInfo info) {
        return info.isChecked();
    }

    @Test
    @org.robolectric.annotation.Config(sdk = {24, 33, 35, 36})
    public void checkedStateSurvivesRecreationBeforeTheAdapterArrives() {
        mList.setMultiSelectEnabled(true);
        mList.setItemChecked(1, true);
        mList.setItemChecked(5, true);
        final SparseArray<Parcelable> state = new SparseArray<>();
        mList.saveHierarchyState(state);
        final Parcel parcel = Parcel.obtain();
        try {
            final CheckedItemsState checked = (CheckedItemsState) state.get(mList.getId());
            checked.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            state.put(mList.getId(), CheckedItemsState.CREATOR.createFromParcel(parcel));
        } finally {
            parcel.recycle();
        }
        mContent.removeView(mList);
        final View inflated =
                View.inflate(mContent.getContext(), R.layout.surface_vertical_list_view, null);
        mList = inflated.findViewById(R.id.surface_vertical_list_view);
        mContent.addView(mList, new FrameLayout.LayoutParams(SIZE, SIZE));
        mList.restoreHierarchyState(state);
        Collections.swap(mRows.mIds, 1, 4);
        mList.setAdapter(mRows);
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mList.isItemChecked(4)).isTrue();
        assertThat(mList.isItemChecked(1)).isFalse();
    }

    @Test
    public void positionOnlyAdaptersCannotSilentlyAdoptAnUnrelatedCheckedRow() {
        mList.setMultiSelectEnabled(true);
        mList.setItemChecked(1, true);
        assertThatIllegalArgumentException().isThrownBy(this::installPositionOnlyAdapter);
        assertThat(mList.getAdapter()).isSameAs(mRows);
        assertThat(mList.getCheckedItemIds()).containsExactly(11);
    }

    private void installPositionOnlyAdapter() {
        final Rows other = new Rows();
        other.mStable = false;
        mList.setAdapter(other);
    }

    @Test
    public void bulkKeyboardActionsReportOneMembershipChangeAndKeepExistingFocus() {
        mList.setMultiSelectEnabled(true);
        final CheckedChanges changes = new CheckedChanges();
        mList.setOnCheckedItemsChangedListener(changes);
        mList.setSelection(2);
        assertThat(modifierKey(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)).isTrue();
        assertThat(changes.mCounts).containsExactly(8);
        assertThat(mList.getSelectedItemId()).isEqualTo(12);
        assertThat(modifierKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_CTRL_ON)).isTrue();
        assertThat(mList.getSelectedItemId()).isEqualTo(13);
        assertThat(changes.mCounts).containsExactly(8);
        assertThat(modifierKey(KeyEvent.KEYCODE_ESCAPE, 0)).isTrue();
        assertThat(changes.mCounts).containsExactly(8, 0);
    }

    private static final class CheckedChanges
            implements AbstractAdapterView.OnCheckedItemsChangedListener {
        private final List<Integer> mCounts = new ArrayList<>();

        @Override
        public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> host) {
            mCounts.add(host.getCheckedItemIds().length);
        }
    }

    private boolean modifierKey(final int key, final int modifiers) {
        final boolean handled =
                mList.dispatchKeyEvent(new KeyEvent(1, 2, KeyEvent.ACTION_DOWN, key, 0, modifiers));
        mList.dispatchKeyEvent(new KeyEvent(1, 3, KeyEvent.ACTION_UP, key, 0, modifiers));
        return handled;
    }

    @Test
    public void zeroAnimatorScaleFinishesRowTransitionsAndReleasesTheRemovedRow() {
        final float scale = ValueAnimator.getDurationScale();
        final boolean paused = ShadowChoreographer.isPaused();
        try {
            ShadowChoreographer.setPaused(true);
            setAnimatorScale(0f);
            assertThat(ValueAnimator.areAnimatorsEnabled()).isFalse();
            final Rows rows = new StyledRows();
            mList.setAdapter(rows);
            layout();
            mList.setItemAnimationsEnabled(true);
            final StyledRow removed = (StyledRow) mList.getChildAt(1);
            rows.mIds.remove(1);
            rows.notifyItemRangeRemoved(1, 1);
            layout();

            // Allow framework animation frames, well short of the regular 200ms transition.
            shadowOf(Looper.getMainLooper()).idleFor(48, TimeUnit.MILLISECONDS);

            assertThat(removed.getParent()).isNull();
            assertThat(removed.getAlpha()).isEqualTo(StyledRows.ALPHA);
            assertThat(removed.mReleases).isOne();
            final View survivor = mList.getChildAt(1);
            assertThat(survivor.getTag()).isEqualTo(12);
            assertThat(survivor.getTop()).isEqualTo(CARD);
            assertThat(survivor.getTranslationY()).isEqualTo(StyledRows.TRANSLATION);
            assertThat(survivor.getAlpha()).isEqualTo(StyledRows.ALPHA);
        } finally {
            setAnimatorScale(scale);
            ShadowChoreographer.setPaused(paused);
        }
    }

    private static void setAnimatorScale(final float scale) {
        // Android applies the system preference to each process through this framework method.
        ReflectionHelpers.callStaticMethod(
                ValueAnimator.class,
                "setDurationScale",
                ReflectionHelpers.ClassParameter.from(float.class, scale));
    }

    private static final class StyledRows extends Rows {
        private static final float ALPHA = 0.65f;
        private static final float TRANSLATION = 7f;

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View row = recycled == null ? new StyledRow(parent) : recycled;
            row.setTag(getItem(position));
            row.setAlpha(ALPHA);
            row.setTranslationY(TRANSLATION);
            return row;
        }
    }

    private static final class StyledRow extends View implements RowLifecycle {
        private int mReleases;

        private StyledRow(final ViewGroup parent) {
            super(parent.getContext());
            setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD));
        }

        @Override
        public void onRowReleased() {
            mReleases++;
        }
    }

    @Test
    public void adjacentPrefetchWaitsForAnEnteringRowAndReusesItsBindingAtTheEdge() {
        mList.setItemViewCacheSize(2);
        mList.setItemPrefetchEnabled(true);
        recycler().recycle(obtain(7));
        mRows.mBinds.clear();
        final AbstractAdapterView<?, ?> host = mList;
        final LayoutManager<?> layout = initializer().getLayoutManager();
        layout.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        assertThat(mRows.mBinds).isEmpty();
        host.scrollForInput(-16);
        layout.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        assertThat(mRows.mBinds).containsExactly(5);
        mRows.mBinds.clear();
        host.scrollForInput(-8);
        assertThat(layout.getViewForPosition(5)).isNotNull();
        assertThat(mRows.mBinds).isEmpty();
    }

    private View cache(final int position) {
        final View row = obtain(position);
        recycler().recycleDetached(row);
        return row;
    }

    @Test
    public void indexedIdentityLookupChecksOneCandidateAndFallsBackForAnIncorrectHint() {
        final IndexedRows rows = new IndexedRows();
        mList.setAdapter(rows);
        rows.mReads = 0;
        rows.mPosition = 7;
        assertThat(recycler().findStableId(17L, 1)).isEqualTo(7);
        assertThat(rows.mReads).isEqualTo(2);
        rows.mPosition = 2;
        assertThat(recycler().findStableId(17L, 1)).isEqualTo(7);
        rows.mPosition = rows.getCount();
        assertThat(recycler().findStableId(17L, 1)).isEqualTo(7);
        rows.mReads = 0;
        rows.mPosition = -1;
        assertThat(recycler().findStableId(100L, -1)).isEqualTo(-1);
        assertThat(rows.mReads).isZero();
    }

    @Test
    public void detachingDuringIndexLookupSkipsTheObsoleteCandidate() {
        final IndexedRows rows = new IndexedRows();
        mList.setAdapter(rows);
        rows.mReads = 0;
        rows.mPosition = 7;
        rows.mDetachOnLookup = mList;
        assertThat(recycler().findStableId(17L, -1)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(mList.getAdapter()).isNull();
        assertThat(rows.mReads).isZero();
    }

    @Test
    public void detachingWhileCheckingAnIndexDiscardsEvenAMatchingId() {
        final IndexedRows rows = new IndexedRows();
        mList.setAdapter(rows);
        rows.mPosition = 7;
        rows.mDetachOnRead = mList;
        assertThat(recycler().findStableId(17L, -1)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(mList.getAdapter()).isNull();
    }

    @Test
    public void detachingDuringTheFallbackScanStopsFurtherIdReads() {
        final IndexedRows rows = new IndexedRows();
        mList.setAdapter(rows);
        rows.mReads = 0;
        rows.mPosition = rows.getCount();
        rows.mDetachOnRead = mList;
        assertThat(recycler().findStableId(17L, -1)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(mList.getAdapter()).isNull();
        assertThat(rows.mReads).isOne();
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

    @Test
    public void changingOneDetachedRowPreservesTheUnchangedBinding() {
        mList.setItemViewCacheSize(2);
        final View unchanged = cache(5);
        cache(6);
        mRows.mBinds.clear();
        mRows.notifyItemRangeChanged(6, 1, "badge");
        assertThat(obtain(5)).isSameAs(unchanged);
        obtain(6);
        assertThat(mRows.mBinds).containsExactly(6);
    }

    @Test
    public void detachedRowsFollowInsertMoveAndRemovalWithoutStableIds() {
        mRows.mStable = false;
        mList.setItemViewCacheSize(2);
        final View survivor = cache(6);
        cache(7);
        mRows.mIds.add(5, 99);
        mRows.notifyItemRangeInserted(5, 1);
        Collections.swap(mRows.mIds, 7, 8);
        mRows.notifyItemRangeMoved(7, 8, 1);
        mRows.mIds.remove(7);
        mRows.notifyItemRangeRemoved(7, 1);
        mRows.mBinds.clear();
        assertThat(obtain(7)).isSameAs(survivor);
        assertThat(mRows.mBinds).isEmpty();
        obtain(6);
        assertThat(mRows.mBinds).containsExactly(6);
    }

    @Test
    public void aRetypedOrReidentifiedDetachedRowRebindsAndItsNeighborSurvives() {
        mList.setItemViewCacheSize(3);
        final View unchanged = cache(5);
        cache(6);
        cache(7);
        mRows.mAlternateAt = 6;
        mRows.mIds.set(7, 77);
        mRows.mBinds.clear();
        mRows.notifyItemRangeChanged(1, 1, null);
        assertThat(obtain(5)).isSameAs(unchanged);
        assertThat(obtain(6).getId()).isEqualTo(Rows.ALTERNATE);
        assertThat(obtain(7).getTag()).isEqualTo(77);
        assertThat(mRows.mBinds).containsExactly(1, 6, 7);
    }

    private void layout() {
        final int measure = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        mList.measure(measure, measure);
        mList.layout(0, 0, SIZE, SIZE);
    }

    @Test
    public void contentOnly_bindsOneOfFiveCardsWithNoLayout() {
        final CountingViewportEntries entries = CountingViewportEntries.install(mList);
        final View before = mList.getChildAt(2);
        mRows.notifyItemRangeChanged(2, 1, "badge");
        assertThat(entries.mScans).isZero();
        assertThat(mRows.mBinds).containsExactly(2);
        assertThat(before.getTag()).isEqualTo("badge");
        assertThat(mList.getChildAt(2)).isSameAs(before);
        assertThat(mList.isLayoutRequested()).isFalse();
    }

    @Test
    public void nullPayload_fullyBindsEachDrawnCardInRange() {
        mRows.notifyItemRangeChanged(3, 4, null);
        assertThat(mRows.mBinds).containsExactlyInAnyOrder(3, 4);
        assertThat(mList.isLayoutRequested()).isFalse();
    }

    @Test
    public void offscreenAndEmptyChanges_skipVisibleRows() {
        final CountingViewportEntries entries = CountingViewportEntries.install(mList);
        mRows.notifyItemRangeChanged(5, 2, "badge");
        mRows.notifyItemRangeChanged(0, 0, null);
        assertThat(entries.mScans).isZero();
        assertThat(mRows.mBinds).isEmpty();
        assertThat(mList.isLayoutRequested()).isFalse();
    }

    @Test
    public void aChangeInAnOffscreenSectionSkipsTheAttachedWindow() {
        final Rows first = new Rows();
        final Rows second = new Rows();
        final SectionAdapter sections = new SectionAdapter(4, false);
        sections.insertSection(0, first);
        sections.insertSection(1, second);
        final ListView<SectionAdapter> list =
                View.inflate(mList.getContext(), R.layout.surface_vertical_list_view, null)
                        .findViewById(R.id.surface_vertical_list_view);
        list.setAdapter(sections);
        mContent.addView(list, new FrameLayout.LayoutParams(SIZE, SIZE));
        final int spec = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        list.measure(spec, spec);
        list.layout(0, 0, SIZE, SIZE);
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
                                mList.getContext(), R.layout.counting_circular_list_view, null);
        mList.setAdapter(null);
        list.setAdapter(mRows);
        mContent.addView(list, new FrameLayout.LayoutParams(SIZE, SIZE));
        final int spec = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        list.measure(spec, spec);
        list.layout(0, 0, SIZE, SIZE);
        final AbstractAdapterView<?, ?> host = list;
        host.scrollForInput(16);
        final int first = list.getPositionForView(list.getChildAt(0));
        final int last = list.getPositionForView(list.getChildAt(list.getChildCount() - 1));
        assertThat(first).isGreaterThan(last + 1);
        final CountingViewportEntries entries = CountingViewportEntries.install(list);
        mRows.mBinds.clear();

        mRows.notifyItemRangeChanged(last + 1, first - last - 1, "offscreen");
        assertThat(entries.mScans).isZero();
        mRows.notifyItemRangeChanged(first, 1, "tail");
        mRows.notifyItemRangeChanged(last, 1, "head");
        assertThat(entries.mScans).isZero();
        assertThat(mRows.mBinds).containsExactly(first, last);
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

    @Test
    public void changedSize_isMeasuredAtTheNextLayout() {
        mRows.notifyItemRangeChanged(1, 1, "grow");
        assertThat(mList.isLayoutRequested()).isTrue();
        layout();
        assertThat(mList.getChildAt(1).getHeight()).isEqualTo(2 * CARD);
        assertThat(mList.getChildAt(2).getTop()).isEqualTo(3 * CARD);
    }

    @Test
    public void differentType_rebuildsUsingACompatibleView() {
        mRows.mAlternateAt = 1;
        mRows.notifyItemRangeChanged(1, 1, "badge");
        layout();
        assertThat(mList.getChildAt(1).getId()).isEqualTo(Rows.ALTERNATE);
    }

    @Test
    public void replacedView_isAdmittedThroughNormalLayout() {
        mRows.mReplace = true;
        final View before = mList.getChildAt(2);
        mRows.notifyItemRangeChanged(2, 1, null);
        layout();
        assertThat(mList.getChildAt(2)).isNotSameAs(before);
    }

    @Test
    public void coalescedInsertMoveAndRemoval_keepAnchorSelectionAndFocusedDescendant() {
        final View focused = mList.getChildAt(2).findViewById(Rows.CHILD);
        assertThat(focused.requestFocus()).isTrue();
        mList.setSelection(2);
        layout();
        mRows.mIds.add(0, 99);
        mRows.notifyItemRangeInserted(0, 1);
        Collections.swap(mRows.mIds, 3, 4);
        mRows.notifyItemRangeMoved(3, 4, 1);
        mRows.mIds.remove(2);
        mRows.notifyItemRangeRemoved(2, 1);
        layout();

        assertThat(mList.getSelectedItemPosition()).isEqualTo(3);
        assertThat(mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(mList.getChildAt(0).getTop()).isZero();
        assertThat(mList.findFocus()).isSameAs(mList.getSelectedView().findViewById(Rows.CHILD));
    }

    @Test
    public void fullReorderWithStableIds_keepsTheSelectedItemAndAnchorAcrossTwoNotifications() {
        mList.setSelection(2);
        layout();
        Collections.reverse(mRows.mIds);
        mRows.notifyDataSetChanged();
        Collections.swap(mRows.mIds, 7, 2);
        mRows.notifyDataSetChanged();
        layout();

        assertThat(mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(5);
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(2);
    }

    @Test
    public void removingTheSelectedItem_selectsTheFollowingItemOrTheNewLastOne() {
        mList.setSelection(2);
        layout();
        mRows.mIds.remove(2);
        mRows.notifyItemRangeRemoved(2, 1);
        assertThat(mList.getSelectedItemId()).isEqualTo(13);
        mRows.mIds.subList(1, mRows.getCount()).clear();
        mRows.notifyItemRangeRemoved(1, 6);
        assertThat(mList.getSelectedItemId()).isEqualTo(10);
    }

    @Test
    public void rangeMoveAcrossASelectionWithoutStableIds_mapsPositions() {
        mRows.mStable = false;
        mList.setSelection(2);
        layout();
        Collections.rotate(mRows.mIds.subList(1, 7), -2);
        mRows.notifyItemRangeMoved(1, 5, 2);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(6);
        Collections.rotate(mRows.mIds.subList(0, 7), 2);
        mRows.notifyItemRangeMoved(5, 0, 2);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(1);
    }

    @Test
    public void emptyAndRefill_updatesTheEmptyViewAndDropsSelection() {
        final View empty = new View(mList.getContext());
        mContent.addView(empty);
        mList.setEmptyView(empty);
        mList.setSelection(1);
        mRows.mIds.clear();
        mRows.notifyItemRangeRemoved(0, 8);
        assertThat(empty.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(-1);
        mRows.mIds.add(87);
        mRows.notifyItemRangeInserted(0, 1);
        layout();
        assertThat(empty.getVisibility()).isEqualTo(View.GONE);
        assertThat(mList.getChildCount()).isEqualTo(1);
    }

    @Test
    public void platformObservers_receiveOneChangePerEditAndUnregisterNormally() {
        final Counter counter = new Counter();
        mRows.registerDataSetObserver(counter);
        mRows.notifyItemRangeChanged(2, 1, null);
        mRows.unregisterDataSetObserver(counter);
        mRows.notifyItemRangeChanged(2, 1, null);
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
        mList.setAdapter(replacement);
        layout();
        replacement.mBinds.clear();
        mRows.notifyItemRangeChanged(0, 1, "old");
        assertThat(replacement.mBinds).isEmpty();
        assertThat(mList.getChildAt(0).getTag()).isEqualTo(10);
    }

    @Test
    public void invalidRangeFailsBeforeAnObserverUsesIt() {
        assertThatIllegalArgumentException().isThrownBy(this::changePastEnd);
        assertThatIllegalArgumentException().isThrownBy(this::changeWithOverflow);
        assertThatIllegalArgumentException().isThrownBy(this::moveBeforeStart);
    }

    @Test
    public void anAppendAtTheTailFollowsTheNewContentWithoutChangingSelection() {
        mList.setFollowTailThreshold(0);
        browse(-1000);
        mList.setSelection(6);
        layout();
        final long selected = mList.getSelectedItemId();
        assertThat(mList.<View>findViewWithTag(17).getBottom()).isEqualTo(SIZE);
        append(18, 19);
        assertThat(mList.getLastVisiblePosition()).isEqualTo(9);
        assertThat(mList.<View>findViewWithTag(19).getBottom()).isEqualTo(SIZE);
        assertThat(mList.getSelectedItemId()).isEqualTo(selected);
    }

    @Test
    public void anExplicitRevealBeforeTheAppendLayoutTakesTheReaderAwayFromTheTail() {
        mList.setFollowTailThreshold(0);
        browse(-1000);
        final int count = mRows.getCount();
        mRows.mIds.add(18);
        mRows.notifyItemRangeInserted(count, 1);
        mList.scrollToPosition(0);
        layout();
        assertThat(mList.getFirstVisiblePosition()).isZero();
        assertThat(mList.findViewWithTag(10).getTop()).isEqualTo(mList.getPaddingTop());
        append(19);
        assertThat(mList.getFirstVisiblePosition()).isZero();
    }

    @Test
    public void anAcceptedStableSeekWinsOverThePendingAppendedTail() {
        seekAfterAppend(false);
    }

    @Test
    public void aStableSeekAfterAFullRefreshWaitsForTheTailToBeLaidOut() {
        seekAfterAppend(true);
    }

    private void seekAfterAppend(final boolean fullRefresh) {
        mList.setFollowTailThreshold(0);
        browse(-1000);
        assertThat(mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE);
        final int count = mRows.getCount();
        for (int id = 18; id < 60; id++) mRows.mIds.add(id);
        final SnapAlignment line = new SnapAlignment(0, 0, 30);
        if (fullRefresh) {
            mRows.notifyDataSetChanged();
            // A full refresh releases all drawn rows until the next layout.
            assertThat(mList.smoothScrollToItemId(11, line)).isFalse();
            layout();
            assertThat(mList.findViewWithTag(59).getBottom()).isEqualTo(SIZE);
        } else {
            mRows.notifyItemRangeInserted(count, mRows.getCount() - count);
            assertThat(mList.isLayoutRequested()).isTrue();
        }
        assertThat(mList.smoothScrollToItemId(11, line)).isTrue();
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS);
        assertThat(mList.findViewWithTag(11).getTop()).isEqualTo(30);
        final ScrollItemState state = mList.getScrollItemState();
        assertThat(state.getScrollState()).isEqualTo(ScrollState.idle);
        assertThat(state.getTargetPosition()).isEqualTo(mList.getFirstVisiblePosition());
        assertThat(state.getSettledPosition()).isEqualTo(state.getTargetPosition());
    }

    @Test
    public void stoppingBetweenAnAppendAndLayoutKeepsTheCommittedReadingPosition() {
        mList.setFollowTailThreshold(0);
        browse(-1000);
        final int count = mRows.getCount();
        mRows.mIds.add(18);
        mRows.notifyItemRangeInserted(count, 1);
        mList.stopScroll();
        layout();
        assertThat(mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE);
        assertThat(mList.getLastVisiblePosition()).isEqualTo(count - 1);
        append(19);
        assertThat(mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE);
        mList.scrollByPixels(1000);
        append(20);
        assertThat(mList.findViewWithTag(20).getBottom()).isEqualTo(SIZE);
    }

    @Test
    public void anExplicitPixelMoveBeforeTheAppendLayoutUsesTheCommittedViewport() {
        mList.setFollowTailThreshold(0);
        browse(-1000);
        final int count = mRows.getCount();
        mRows.mIds.add(18);
        mRows.notifyItemRangeInserted(count, 1);
        assertThat(mList.scrollByPixels(-24)).isEqualTo(-24);
        layout();
        assertThat(mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE + 24);
        append(19);
        assertThat(mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE + 24);
    }

    @Test
    public void onePixelOutsideTheThresholdSuspendsFollowUntilTheReaderReturns() {
        mList.setFollowTailThreshold(24);
        browse(-1000);
        browse(25);
        final View reader = mList.getChildAt(1);
        final int edge = reader.getTop();
        append(18);
        assertThat(reader.getTop()).isEqualTo(edge);
        assertThat(mList.getLastVisiblePosition()).isLessThan(8);
        browse(-1000);
        browse(24);
        append(19);
        assertThat(mList.<View>findViewWithTag(19).getBottom()).isEqualTo(SIZE);
    }

    @Test
    public void aTailOutsideTheAttachedWindowCanStillBeWithinThePixelThreshold() {
        mList.setFollowTailThreshold(120);
        browse(-1000);
        browse(110);
        assertThat(mList.<View>findViewWithTag(17)).isNull();
        append(18);
        assertThat(mList.<View>findViewWithTag(18)).isNotNull();
        assertThat(mList.<View>findViewWithTag(18).getBottom()).isEqualTo(SIZE);
    }

    @Test
    public void defaultAndClearedTailFollowingLeaveTheReaderInPlace() {
        browse(-1000);
        final View before = mList.findViewWithTag(17);
        append(18);
        assertThat(before.getBottom()).isEqualTo(SIZE);
        mList.setFollowTailThreshold(50);
        mList.clearFollowTailThreshold();
        browse(-1000);
        final View back = mList.findViewWithTag(18);
        append(19);
        assertThat(back.getBottom()).isEqualTo(SIZE);
    }

    @Test
    public void aStableFullAppendFollowsButPrependingAtTheSameCountBoundaryDoesNot() {
        mList.setFollowTailThreshold(0);
        browse(-1000);
        mRows.mIds.add(18);
        mRows.notifyDataSetChanged();
        layout();
        assertThat(mList.<View>findViewWithTag(18)).isNotNull();
        assertThat(mList.<View>findViewWithTag(18).getBottom()).isEqualTo(SIZE);
        browse(40);
        final int edge = mList.findViewWithTag(17).getTop();
        mRows.mIds.add(0, 99);
        mRows.notifyDataSetChanged();
        layout();
        assertThat(mList.<View>findViewWithTag(17).getTop()).isEqualTo(edge);
    }

    @Test
    public void shortMessagesKeepTheirUsualCenterUntilTheContentCanReachTheEnd() {
        mRows.mIds.subList(3, mRows.getCount()).clear();
        mRows.notifyDataSetChanged();
        layout();
        mList.setFollowTailThreshold(0);
        append(18);
        assertThat(mList.findViewWithTag(10).getTop()).isEqualTo((SIZE - 4 * CARD) / 2);
        append(19);
        assertThat(mList.findViewWithTag(19).getBottom()).isEqualTo(SIZE);
    }

    @Test
    public void successiveAppendsCoalesceAndKeepAnExistingVisibleFieldFocused() {
        mRows.mStable = false;
        mList.setFollowTailThreshold(0);
        browse(-1000);
        final View field = mList.findViewWithTag(17).findViewById(Rows.CHILD);
        assertThat(field.requestFocusFromTouch()).isTrue();
        mRows.mIds.add(18);
        mRows.notifyItemRangeInserted(8, 1);
        append(19);
        assertThat(mList.findViewWithTag(19).getBottom()).isEqualTo(SIZE);
        assertThat(mList.findFocus()).isSameAs(mList.findViewWithTag(17).findViewById(Rows.CHILD));
    }

    @Test
    public void navigationAfterAnAppendSupersedesThePendingFollow() {
        mList.setFollowTailThreshold(40);
        browse(-1000);
        mRows.mIds.add(18);
        mRows.notifyItemRangeInserted(8, 1);
        browse(48);
        layout();
        assertThat(mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE + 48);
    }

    @Test
    public void disablingTheRuleDropsAnAlreadyQueuedAppend() {
        mList.setFollowTailThreshold(0);
        browse(-1000);
        mRows.mIds.add(18);
        mRows.notifyItemRangeInserted(8, 1);
        mList.clearFollowTailThreshold();
        layout();
        assertThat(mList.findViewWithTag(17).getBottom()).isEqualTo(SIZE);
        assertThatIllegalArgumentException().isThrownBy(this::setNegativeThreshold);
    }

    private void setNegativeThreshold() {
        mList.setFollowTailThreshold(-1);
    }

    private void browse(final int distance) {
        ((AbstractAdapterView<?, ?>) mList).scrollForInput(distance);
    }

    private void append(final Integer... ids) {
        final int start = mRows.getCount();
        mRows.mIds.addAll(Arrays.asList(ids));
        mRows.notifyItemRangeInserted(start, ids.length);
        layout();
    }

    @Test
    public void aLateImageInTheClippedLeadingRowKeepsTheNextReadingRowAtItsEdge() {
        showPartiallyScrolledWindow();
        final View image = mList.getChildAt(0);
        final View reading = mList.getChildAt(1);
        final View editor = reading.findViewById(Rows.CHILD);
        assertThat(editor.requestFocusFromTouch()).isTrue();
        mList.setSelection(2);
        layout();
        final int edge = reading.getTop();
        assertThat(edge).isEqualTo(48);

        image.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD * 2));
        layout();

        assertThat(reading.getTop()).isEqualTo(edge);
        assertThat(image.getBottom()).isEqualTo(edge);
        assertThat(mList.getItemIdAtPosition(mList.getPositionForView(reading))).isEqualTo(12);
        assertThat(mList.getSelectedItemId()).isEqualTo(12);
        assertThat(editor.hasFocus()).isTrue();

        image.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD));
        layout();
        assertThat(reading.getTop()).isEqualTo(edge);
    }

    @Test
    public void aLateImageAtTheTrueStartExpandsIntoTheFollowingRows() {
        final View image = mList.getChildAt(0);
        final View next = mList.getChildAt(1);
        image.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD * 2));
        layout();
        assertThat(image.getTop()).isZero();
        assertThat(next.getTop()).isEqualTo(CARD * 2);
    }

    @Test
    public void aLateImageInAFullStableSnapshotKeepsTheExistingReadingRow() {
        showPartiallyScrolledWindow();
        final int edge = mList.getChildAt(1).getTop();
        mRows.mExpandedId = 11;
        mRows.mIds.add(0, 99);
        mRows.notifyDataSetChanged();
        layout();
        final View reading = mList.findViewWithTag(12);
        assertThat(reading.getTop()).isEqualTo(edge);
    }

    @Test
    public void anOversizedReadingRowKeepsItsOwnOffsetAsItGrows() {
        final View image = mList.getChildAt(0);
        image.setLayoutParams(new ViewGroup.LayoutParams(CARD, SIZE * 2));
        layout();
        ((AbstractAdapterView<?, ?>) mList).scrollForInput(-20);
        assertThat(image.getTop()).isEqualTo(-20);
        image.setLayoutParams(new ViewGroup.LayoutParams(CARD, SIZE * 3));
        layout();
        assertThat(image.getTop()).isEqualTo(-20);
    }

    @Test
    public void aFullyVisibleImageGrowingBeforeTheFocusedFieldKeepsThatFieldInPlace() {
        showPartiallyScrolledWindow();
        final View image = mList.getChildAt(1);
        final View reading = mList.getChildAt(2);
        final View field = reading.findViewById(Rows.CHILD);
        assertThat(field.requestFocusFromTouch()).isTrue();
        final int edge = reading.getTop();
        image.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD * 2));
        layout();
        assertThat(reading.getTop()).isEqualTo(edge);
        assertThat(mList.findFocus()).isSameAs(field);
    }

    @Test
    public void aPrependAndLatePayloadPreserveTheSurvivingReadingRow() {
        showPartiallyScrolledWindow();
        final View reading = mList.getChildAt(1);
        final int edge = reading.getTop();
        mRows.mIds.add(0, 99);
        mRows.notifyItemRangeInserted(0, 1);
        mRows.notifyItemRangeChanged(2, 1, "grow");
        layout();
        assertThat(mList.getItemIdAtPosition(mList.getPositionForView(reading))).isEqualTo(12);
        assertThat(reading.getTop()).isEqualTo(edge);
    }

    @Test
    public void prependAndRemoveBeforeDrawnWindow_retainEveryCardWithoutBindOrLayout() {
        showPartiallyScrolledWindow();
        mList.setSelection(2);
        layout();
        final View first = mList.getChildAt(0);
        final View last = mList.getChildAt(4);
        final int top = first.getTop();
        mRows.mBinds.clear();
        mRows.mLayoutCalls = 0;
        mRows.mIds.add(0, 98);
        mRows.notifyItemRangeInserted(0, 1);
        layout();
        assertThat(Arrays.asList(mRows.mBinds.size(), mRows.mLayoutCalls)).containsExactly(0, 0);
        assertThat(mList.getChildAt(0)).isSameAs(first);
        assertThat(mList.getChildAt(4)).isSameAs(last);
        assertThat(first.getTop()).isEqualTo(top);
        assertThat(mList.getPositionForView(first)).isEqualTo(2);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(3);
        assertThat(mList.isLayoutRequested()).isFalse();
        mRows.mIds.remove(0);
        mRows.notifyItemRangeRemoved(0, 1);
        assertThat(mList.getPositionForView(first)).isEqualTo(1);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(2);
        assertThat(mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mList.isLayoutRequested()).isFalse();
        assertThat(mRows.mBinds).isEmpty();
    }

    @Test
    public void keyboardSelectionAfterAPrependUpdatesBothDrawnSelectionStates() {
        mList.setSelection(2);
        layout();
        final View selected = mList.getSelectedView();
        assertThat(selected.isSelected()).isTrue();
        mRows.mIds.add(0, 99);
        mRows.notifyItemRangeInserted(0, 1);
        assertThat(mList.getSelectedView()).isSameAs(selected);
        mList.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        mList.setFocusableInTouchMode(true);
        assertThat(mList.requestFocus()).isTrue();
        assertThat(
                        mList.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
                .isTrue();
        assertThat(mList.getSelectedItemPosition()).isEqualTo(2);
        assertThat(mList.getSelectedView().isSelected()).isTrue();
        assertThat(selected.isSelected()).isFalse();
    }

    @Test
    public void reattachingAfterAMissedShrinkKeepsTheSelectedIdQueryable() {
        mList.setSelection(2);
        layout();
        mContent.removeView(mList);
        mRows.mIds.subList(1, mRows.getCount()).clear();
        mRows.notifyDataSetChanged();
        assertThat(mList.getSelectedItemId()).isEqualTo(android.widget.AdapterView.INVALID_ROW_ID);
        mContent.addView(mList, new FrameLayout.LayoutParams(SIZE, SIZE));
        layout();
        assertThat(mList.getSelectedItemId()).isEqualTo(10);
        assertThat(mList.getSelectedItemPosition()).isZero();
    }

    @Test
    public void reattachingAfterAMissedReorderRecoversTheAnchorAndSelectedId() {
        showPartiallyScrolledWindow();
        mList.setSelection(2);
        layout();
        mContent.removeView(mList);
        Collections.rotate(mRows.mIds, 1);
        mRows.notifyDataSetChanged();
        mContent.addView(mList, new FrameLayout.LayoutParams(SIZE, SIZE));
        layout();
        assertThat(mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(3);
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(2);
        assertThat(mList.getChildAt(0).getTop()).isEqualTo(-16);
    }

    @Test
    public void appendPastTheWindow_reusesEveryCardWithoutBindsOrLayout() {
        final View last = mList.getChildAt(4);
        mRows.mLayoutCalls = 0;
        mRows.mIds.add(99);
        mRows.notifyItemRangeInserted(8, 1);
        layout();
        assertThat(Arrays.asList(mRows.mBinds.size(), mRows.mLayoutCalls)).containsExactly(0, 0);
        assertThat(mList.getChildAt(4)).isSameAs(last);
        assertThat(mRows.mBinds).isEmpty();
        assertThat(mList.isLayoutRequested()).isFalse();
    }

    @Test
    public void shiftedRowType_rebindsThroughTheCompatibleTypePool() {
        mRows.mAlternateAt = 1;
        mRows.notifyItemRangeChanged(1, 1, null);
        layout();
        mRows.mIds.add(0, 51);
        mRows.notifyItemRangeInserted(0, 1);
        assertThat(mList.isLayoutRequested()).isTrue();
        layout();
        assertThat(mList.getChildAt(0).getId()).isEqualTo(Rows.ALTERNATE);
    }

    @Test
    public void appendToAWindowWithRoom_admitsTheNewItem() {
        mRows.mIds.subList(2, 8).clear();
        mRows.notifyItemRangeRemoved(2, 6);
        layout();
        mRows.mIds.add(20);
        mRows.notifyItemRangeInserted(2, 1);
        layout();
        assertThat(mList.getChildCount()).isEqualTo(3);
    }

    @Test
    public void moveInsideTheWindow_changesOrderAndKeepsSelectedIdentity() {
        mList.setSelection(2);
        layout();
        final View moved = mList.getChildAt(2);
        mRows.mBinds.clear();
        Collections.swap(mRows.mIds, 2, 3);
        mRows.notifyItemRangeMoved(2, 3, 1);
        layout();
        assertThat(mList.getChildAt(2).getTag()).isEqualTo(13);
        assertThat(mList.getChildAt(3).getTag()).isEqualTo(12);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(3);
        assertThat(mList.getChildAt(3)).isSameAs(moved);
        assertThat(mRows.mBinds).isEmpty();
    }

    @Test
    public void insertAndRemoveBeforeTraversalBindOnlyTheNewVisibleRow() {
        final View survivor = mList.getChildAt(2);
        mRows.mIds.add(1, 88);
        mRows.notifyItemRangeInserted(1, 1);
        mRows.mIds.remove(2);
        mRows.notifyItemRangeRemoved(2, 1);
        layout();
        assertThat(mList.getChildAt(2)).isSameAs(survivor);
        assertThat(mList.getChildAt(1).getTag()).isEqualTo(88);
        assertThat(mRows.mBinds).containsExactly(1);
    }

    @Test
    public void hierarchyRestoresThePartialRowAndBothCheckedKeysAfterResizeAndInsertion() {
        restoreEditedHierarchy(true, R.id.surface_vertical_list_view);
        assertFirstRow(4, 42, -5);
        assertThat(mList.getCheckedItemIds()).containsExactly(41, 42);
        for (int position = 0; position < mList.getCount(); position++) {
            assertThat(mList.isItemChecked(position)).isEqualTo(position == 2 || position == 4);
        }
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
    }

    @Test
    public void hierarchyRestoresThePositionWhenAdapterIdsAreUnstable() {
        restoreEditedHierarchy(false, R.id.surface_vertical_list_view);
        assertFirstRow(3, 90, -5);
    }

    @Test
    public void hierarchyWithoutAViewIdRestoresNeitherTheAnchorNorTheChecks() {
        restoreEditedHierarchy(true, View.NO_ID);
        assertFirstRow(0, 39, 0);
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.isMultiSelectEnabled()).isFalse();
    }

    private void restoreEditedHierarchy(final boolean stable, final int viewId) {
        ReflectionHelpers.callInstanceMethod(
                mContent.getRootView().getParent(),
                "ensureTouchModeLocally",
                ReflectionHelpers.ClassParameter.from(boolean.class, true));
        recreate();
        mList.setId(viewId);
        mList.setAdapter(editedRows(stable, false));
        layout();
        assertThat(mList.scrollByPixels(105)).isEqualTo(105);
        if (stable) {
            mList.setMultiSelectEnabled(true);
            mList.setItemChecked(2, true);
            mList.setItemChecked(3, true);
            assertThat(mList.getCheckedItemIds()).containsExactly(41, 42);
        }
        assertThat(mList.isInTouchMode()).isTrue();
        assertFirstRow(3, 42, -5);
        final SparseArray<Parcelable> hierarchy = new SparseArray<>();
        mContent.saveHierarchyState(hierarchy);
        assertThat(hierarchy.size()).isEqualTo(viewId == View.NO_ID ? 0 : 1);
        final Bundle state = new Bundle();
        state.putSparseParcelableArray("rows", hierarchy);
        final Bundle restored = (Bundle) parcelRoundTrip(state);
        restored.setClassLoader(LayoutManagerState.class.getClassLoader());

        recreate();
        mList.setId(viewId);
        mList.setAdapter(editedRows(stable, true));
        mContent.restoreHierarchyState(restored.getSparseParcelableArray("rows", Parcelable.class));
        layout();
    }

    private static Rows editedRows(final boolean stable, final boolean edited) {
        final Rows rows = new VariableRows(edited);
        rows.mStable = stable;
        rows.mIds.clear();
        rows.mIds.addAll(Arrays.asList(39, 40, 41, 42, 43, 44, 45, 46, 47, 48));
        if (edited) rows.mIds.add(3, 90);
        return rows;
    }

    private static final class VariableRows extends Rows {
        private final boolean mEdited;

        VariableRows(final boolean edited) {
            mEdited = edited;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View row = recycled == null ? new View(parent.getContext()) : recycled;
            final int id = getItem(position);
            final int height =
                    switch (id) {
                        case 39 -> mEdited ? 40 : 30;
                        case 40 -> 50;
                        case 41 -> 20;
                        case 90 -> 35;
                        default -> 60;
                    };
            row.setTag(id);
            row.setLayoutParams(new ViewGroup.LayoutParams(SIZE, height));
            return row;
        }
    }

    private void assertFirstRow(final int position, final int id, final int top) {
        final View first = mList.getChildAt(0);
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(position);
        assertThat(mList.getPositionForView(first)).isEqualTo(position);
        assertThat(first.getTag()).isEqualTo(id);
        assertThat(first.getTop()).isEqualTo(top);
    }

    @Test
    public void parcelledStableState_restoresReorderedAnchorSelectionAndFocus() {
        showPartiallyScrolledWindow();
        mList.setSelection(2);
        layout();
        final View descendant = mList.getSelectedView().findViewById(Rows.CHILD);
        assertThat(descendant.requestFocus()).isTrue();
        final Parcelable state = parcelRoundTrip(mList.onSaveInstanceState());
        final Rows next = reorderedRows();
        recreate();
        mList.setAdapter(next);
        mList.onRestoreInstanceState(state);
        layout();
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(2);
        assertThat(mList.getChildAt(0).getTop()).isEqualTo(-16);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(3);
        assertThat(mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mList.findFocus()).isSameAs(mList.getSelectedView().findViewById(Rows.CHILD));
    }

    @Test
    public void pendingStableState_survivesEmptyLayoutResaveAndLateData() {
        mList.setSelection(1);
        layout();
        final Parcelable state = parcelRoundTrip(mList.onSaveInstanceState());
        recreate();
        mList.onRestoreInstanceState(state);
        layout();
        final Parcelable pending = parcelRoundTrip(mList.onSaveInstanceState());
        recreate();
        mList.onRestoreInstanceState(pending);
        final Rows empty = new Rows();
        empty.mIds.clear();
        mList.setAdapter(empty);
        layout();
        empty.mIds.addAll(reorderedRows().mIds);
        empty.notifyItemRangeInserted(0, empty.getCount());
        layout();
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(2);
        assertThat(mList.getSelectedItemId()).isEqualTo(11);
    }

    @Test
    public void missingSavedIds_clampToTheSurvivingRows() {
        mList.setSelection(3);
        layout();
        final Parcelable state = parcelRoundTrip(mList.onSaveInstanceState());
        recreate();
        final Rows next = new Rows();
        next.mIds.clear();
        next.mIds.addAll(Arrays.asList(91, 92));
        mList.setAdapter(next);
        mList.onRestoreInstanceState(state);
        layout();
        assertThat(mList.getSelectedItemPosition()).isEqualTo(1);
        assertThat(mList.getSelectedItemId()).isEqualTo(92);
    }

    @Test
    public void legacyParcelRestoresPositionAndConsumesOnlyItsOwnFields() {
        final Parcelable legacy = new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, -16, 1);
        final Parcelable restored = parcelRoundTrip(legacy);
        recreate();
        mList.setAdapter(mRows);
        mList.onRestoreInstanceState(restored);
        layout();
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(mList.getChildAt(0).getTop()).isEqualTo(-16);
    }

    @Test
    public void saveWhileStructuralLayoutIsPending_retainsTheRemappedIdentities() {
        mList.setSelection(2);
        layout();
        Collections.swap(mRows.mIds, 2, 3);
        mRows.notifyItemRangeMoved(2, 3, 1);
        assertThat(mList.getChildCount()).isZero();
        final Parcelable saved = parcelRoundTrip(mList.onSaveInstanceState());
        final Rows next = new Rows();
        Collections.rotate(next.mIds, 1);
        recreate();
        mList.setAdapter(next);
        mList.onRestoreInstanceState(saved);
        layout();
        assertThat(mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(1);
    }

    @Test
    public void restoringIntoAnAlreadyDrawnWindow_requestsAReplacementLayout() {
        mList.setSelection(2);
        layout();
        final Parcelable original = parcelRoundTrip(mList.onSaveInstanceState());
        mList.setSelection(3);
        layout();
        mList.onRestoreInstanceState(original);
        assertThat(mList.isLayoutRequested()).isTrue();
        layout();
        assertThat(mList.getSelectedItemId()).isEqualTo(12);
    }

    private void showPartiallyScrolledWindow() {
        recreate();
        mList.setAdapter(mRows);
        final Parcelable state = new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, -16, 1);
        mList.onRestoreInstanceState(state);
        layout();
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(mList.getChildAt(0).getTop()).isEqualTo(-16);
    }

    private Rows reorderedRows() {
        final Rows next = new Rows();
        next.mIds.add(0, 80);
        return next;
    }

    private void recreate() {
        mContent.removeView(mList);
        final View inflated =
                View.inflate(mContent.getContext(), R.layout.surface_vertical_list_view, null);
        mList = inflated.findViewById(R.id.surface_vertical_list_view);
        mList.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mContent.addView(mList, new FrameLayout.LayoutParams(SIZE, SIZE));
    }

    private Parcelable parcelRoundTrip(final Parcelable state) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeParcelable(state, 0);
            parcel.writeInt(9876);
            parcel.setDataPosition(0);
            final Parcelable result =
                    parcel.readParcelable(
                            LayoutManagerState.class.getClassLoader(), Parcelable.class);
            assertThat(parcel.readInt()).isEqualTo(9876);
            return result;
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void legacyFullShrinksBeforeLayout_keepTheSelectedPositionInRange() {
        mRows.mStable = false;
        mList.setSelection(3);
        layout();
        mRows.mIds.subList(6, 8).clear();
        mRows.notifyDataSetChanged();
        mRows.mIds.subList(1, 6).clear();
        mRows.notifyDataSetChanged();
        assertThat(mList.getSelectedItemPosition()).isZero();
        assertThat(mList.getSelectedItemId()).isEqualTo(10);
        layout();
        assertThat(mList.getSelectedView()).isSameAs(mList.getChildAt(0));
    }

    @Test
    public void removingTheSelectedStableId_notifiesItsReplacementAtTheSamePosition() {
        final Selections changes = new Selections();
        mList.setOnItemSelectedListener(changes);
        mList.setSelection(2);
        layout();
        mRows.mIds.remove(2);
        mRows.notifyItemRangeRemoved(2, 1);
        layout();
        assertThat(changes.mIds).containsExactly(12L, 13L);
    }

    private static final class Selections
            implements android.widget.AdapterView.OnItemSelectedListener {
        private final List<Long> mIds = new ArrayList<>();

        @Override
        public void onItemSelected(
                final android.widget.AdapterView<?> parent,
                final View view,
                final int position,
                final long id) {
            mIds.add(id);
        }

        @Override
        public void onNothingSelected(final android.widget.AdapterView<?> parent) {}
    }

    private void changePastEnd() {
        mRows.notifyItemRangeChanged(8, 1, null);
    }

    private void changeWithOverflow() {
        mRows.notifyItemRangeInserted(2, Integer.MAX_VALUE);
    }

    private void moveBeforeStart() {
        mRows.notifyItemRangeMoved(-1, 2, 1);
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

    private static final class CountedRow extends FrameLayout {
        private final Rows mRows;

        private CountedRow(final ViewGroup parent, final Rows rows) {
            super(parent.getContext());
            mRows = rows;
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mRows.mLayoutCalls++;
            super.onLayout(changed, left, top, right, bottom);
        }
    }

    private static class Rows extends IncrementalAdapter {
        private int mLayoutCalls;
        private static final int CHILD = 0x2030001;
        private static final int ORDINARY = 0x2030002;
        private static final int ALTERNATE = 0x2030003;
        private final List<Integer> mIds =
                new ArrayList<>(Arrays.asList(10, 11, 12, 13, 14, 15, 16, 17));
        private final List<Integer> mBinds = new ArrayList<>();
        private int mAlternateAt = -1;
        private boolean mReplace;
        private boolean mStable = true;
        private int mExpandedId = -1;

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Integer getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return getItem(position);
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == mAlternateAt ? 1 : 0;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds.add(position);
            final int type = getItemViewType(position);
            final int expectedId = type == 0 ? ORDINARY : ALTERNATE;
            final FrameLayout row;
            if (recycled == null || mReplace) {
                row = new CountedRow(parent, this);
                row.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD));
                row.setId(expectedId);
                final View child = new View(parent.getContext());
                child.setId(CHILD);
                child.setFocusableInTouchMode(true);
                row.addView(child);
            } else {
                row = (FrameLayout) recycled;
                assertThat(row.getId()).isEqualTo(expectedId);
            }
            if (mExpandedId >= 0) {
                final int height = getItemId(position) == mExpandedId ? CARD * 2 : CARD;
                row.setLayoutParams(new ViewGroup.LayoutParams(CARD, height));
            }
            row.setTag(getItem(position));
            return row;
        }

        @Override
        public View getView(
                final int position, final View view, final ViewGroup parent, final Object payload) {
            if (payload == null) return getView(position, view, parent);
            mBinds.add(position);
            view.setTag(payload);
            if ("grow".equals(payload)) {
                view.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD * 2));
            }
            return view;
        }
    }
}
