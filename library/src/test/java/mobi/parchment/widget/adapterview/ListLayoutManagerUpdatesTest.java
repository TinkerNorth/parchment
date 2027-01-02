// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.ListLayoutManagerUpdatesTestSupport.CARD;
import static mobi.parchment.widget.adapterview.ListLayoutManagerUpdatesTestSupport.SIZE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.robolectric.Shadows.shadowOf;

import android.animation.ValueAnimator;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.ListLayoutManagerUpdatesTestSupport.Rows;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class ListLayoutManagerUpdatesTest {

    private final ListLayoutManagerUpdatesTestSupport mHost =
            new ListLayoutManagerUpdatesTestSupport();

    @Before
    public void attach() {
        mHost.attach();
    }

    @Test
    public void checkedRowsRemainDistinctFromKeyboardSelectionThroughReorderAndRemoval() {
        mHost.mList.setMultiSelectEnabled(true);
        mHost.mList.setSelection(0);
        mHost.mList.setItemChecked(2, true);
        mHost.mList.setItemChecked(4, true);
        assertThat(mHost.mList.getCheckedItemIds()).containsExactly(12, 14);
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(10);
        assertThat(mHost.mList.findViewWithTag(12).isActivated()).isTrue();
        Collections.swap(mHost.mRows.mIds, 2, 3);
        mHost.mRows.notifyDataSetChanged();
        mHost.layout();
        assertThat(mHost.mList.isItemChecked(3)).isTrue();
        assertThat(mHost.mList.isItemChecked(2)).isFalse();
        mHost.mRows.mIds.remove(3);
        mHost.mRows.notifyItemRangeRemoved(3, 1);
        assertThat(mHost.mList.getCheckedItemIds()).containsExactly(14);
        mHost.layout();
        mHost.mList.setMultiSelectEnabled(false);
        assertThat(mHost.mList.findViewWithTag(14).isActivated()).isFalse();
    }

    @Test
    public void checkedRemovalCallbacksSeeNoCommittedViewportUntilTheNextLayout() {
        mHost.mList.setMultiSelectEnabled(true);
        mHost.mList.setItemChecked(1, true);
        mHost.mList.setItemChecked(2, true);
        final List<ScrollItemState> states = new ArrayList<>();
        mHost.mList.setOnCheckedItemsChangedListener(host -> states.add(host.getScrollItemState()));
        assertThat(mHost.mList.getScrollItemState().getSettledPosition()).isZero();

        mHost.mRows.mIds.remove(2);
        mHost.mRows.notifyItemRangeRemoved(2, 1);
        mHost.layout();
        assertThat(mHost.mList.getScrollItemState().getSettledPosition()).isZero();
        mHost.mRows.mIds.remove(1);
        mHost.mRows.notifyDataSetChanged();
        mHost.layout();

        assertThat(states).containsExactly(ScrollItemState.EMPTY, ScrollItemState.EMPTY);
        assertThat(mHost.mList.getScrollItemState().getSettledPosition()).isZero();
    }

    @Test
    public void modifierRangesExtendAndContractAroundTheirOriginalKey() {
        mHost.mList.setMultiSelectEnabled(true);
        mHost.mList.setSelection(1);
        assertThat(mHost.modifierKey(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON)).isTrue();
        assertThat(mHost.modifierKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON)).isTrue();
        assertThat(mHost.modifierKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON)).isTrue();
        assertThat(mHost.mList.getCheckedItemIds()).containsExactlyInAnyOrder(11, 12, 13);
        assertThat(mHost.modifierKey(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.META_SHIFT_ON)).isTrue();
        assertThat(mHost.mList.getCheckedItemIds()).containsExactlyInAnyOrder(11, 12);
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(12);
    }

    @Test
    public void positionOnlyAdaptersCannotSilentlyAdoptAnUnrelatedCheckedRow() {
        mHost.mList.setMultiSelectEnabled(true);
        mHost.mList.setItemChecked(1, true);
        assertThatIllegalArgumentException().isThrownBy(this::installPositionOnlyAdapter);
        assertThat(mHost.mList.getAdapter()).isSameAs(mHost.mRows);
        assertThat(mHost.mList.getCheckedItemIds()).containsExactly(11);
    }

    private void installPositionOnlyAdapter() {
        final Rows other = new Rows();
        other.mStable = false;
        mHost.mList.setAdapter(other);
    }

    @Test
    public void bulkKeyboardActionsReportOneMembershipChangeAndKeepExistingFocus() {
        mHost.mList.setMultiSelectEnabled(true);
        final CheckedChanges changes = new CheckedChanges();
        mHost.mList.setOnCheckedItemsChangedListener(changes);
        mHost.mList.setSelection(2);
        assertThat(mHost.modifierKey(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)).isTrue();
        assertThat(changes.mCounts).containsExactly(8);
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mHost.modifierKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_CTRL_ON)).isTrue();
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(13);
        assertThat(changes.mCounts).containsExactly(8);
        assertThat(mHost.modifierKey(KeyEvent.KEYCODE_ESCAPE, 0)).isTrue();
        assertThat(changes.mCounts).containsExactly(8, 0);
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
            mHost.mList.setAdapter(rows);
            mHost.layout();
            mHost.mList.setItemAnimationsEnabled(true);
            final StyledRow removed = (StyledRow) mHost.mList.getChildAt(1);
            rows.mIds.remove(1);
            rows.notifyItemRangeRemoved(1, 1);
            mHost.layout();

            // Allow framework animation frames, well short of the regular 200ms transition.
            shadowOf(Looper.getMainLooper()).idleFor(48, TimeUnit.MILLISECONDS);

            assertThat(removed.getParent()).isNull();
            assertThat(removed.getAlpha()).isEqualTo(StyledRows.ALPHA);
            assertThat(removed.mReleases).isOne();
            final View survivor = mHost.mList.getChildAt(1);
            assertThat(survivor.getTag()).isEqualTo(12);
            assertThat(survivor.getTop()).isEqualTo(CARD);
            assertThat(survivor.getTranslationY()).isEqualTo(StyledRows.TRANSLATION);
            assertThat(survivor.getAlpha()).isEqualTo(StyledRows.ALPHA);
        } finally {
            setAnimatorScale(scale);
            ShadowChoreographer.setPaused(paused);
        }
    }

    @Test
    public void hierarchyRestoresThePartialRowAndBothCheckedKeysAfterResizeAndInsertion() {
        restoreEditedHierarchy(true, R.id.surface_vertical_list_view);
        assertFirstRow(4, 42, -5);
        assertThat(mHost.mList.getCheckedItemIds()).containsExactly(41, 42);
        for (int position = 0; position < mHost.mList.getCount(); position++) {
            assertThat(mHost.mList.isItemChecked(position))
                    .isEqualTo(position == 2 || position == 4);
        }
        assertThat(mHost.mList.getChildAt(0).isActivated()).isTrue();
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
        assertThat(mHost.mList.getCheckedItemIds()).isEmpty();
        assertThat(mHost.mList.isMultiSelectEnabled()).isFalse();
    }

    @Test
    public void parcelledStableState_restoresReorderedAnchorSelectionAndFocus() {
        mHost.showPartiallyScrolledWindow();
        mHost.mList.setSelection(2);
        mHost.layout();
        final View descendant = mHost.mList.getSelectedView().findViewById(Rows.CHILD);
        assertThat(descendant.requestFocus()).isTrue();
        final Parcelable state = mHost.parcelRoundTrip(mHost.mList.onSaveInstanceState());
        final Rows next = mHost.reorderedRows();
        mHost.recreate();
        mHost.mList.setAdapter(next);
        mHost.mList.onRestoreInstanceState(state);
        mHost.layout();
        assertThat(mHost.mList.getFirstVisiblePosition()).isEqualTo(2);
        assertThat(mHost.mList.getChildAt(0).getTop()).isEqualTo(-16);
        assertThat(mHost.mList.getSelectedItemPosition()).isEqualTo(3);
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mHost.mList.findFocus())
                .isSameAs(mHost.mList.getSelectedView().findViewById(Rows.CHILD));
    }

    @Test
    public void pendingStableState_survivesEmptyLayoutResaveAndLateData() {
        mHost.mList.setSelection(1);
        mHost.layout();
        final Parcelable state = mHost.parcelRoundTrip(mHost.mList.onSaveInstanceState());
        mHost.recreate();
        mHost.mList.onRestoreInstanceState(state);
        mHost.layout();
        final Parcelable pending = mHost.parcelRoundTrip(mHost.mList.onSaveInstanceState());
        mHost.recreate();
        mHost.mList.onRestoreInstanceState(pending);
        final Rows empty = new Rows();
        empty.mIds.clear();
        mHost.mList.setAdapter(empty);
        mHost.layout();
        empty.mIds.addAll(mHost.reorderedRows().mIds);
        empty.notifyItemRangeInserted(0, empty.getCount());
        mHost.layout();
        assertThat(mHost.mList.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(mHost.mList.getSelectedItemPosition()).isEqualTo(2);
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(11);
    }

    @Test
    public void missingSavedIds_clampToTheSurvivingRows() {
        mHost.mList.setSelection(3);
        mHost.layout();
        final Parcelable state = mHost.parcelRoundTrip(mHost.mList.onSaveInstanceState());
        mHost.recreate();
        final Rows next = new Rows();
        next.mIds.clear();
        next.mIds.addAll(Arrays.asList(91, 92));
        mHost.mList.setAdapter(next);
        mHost.mList.onRestoreInstanceState(state);
        mHost.layout();
        assertThat(mHost.mList.getSelectedItemPosition()).isEqualTo(1);
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(92);
    }

    @Test
    public void legacyParcelRestoresPositionAndConsumesOnlyItsOwnFields() {
        final Parcelable legacy = new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, -16, 1);
        final Parcelable restored = mHost.parcelRoundTrip(legacy);
        mHost.recreate();
        mHost.mList.setAdapter(mHost.mRows);
        mHost.mList.onRestoreInstanceState(restored);
        mHost.layout();
        assertThat(mHost.mList.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(mHost.mList.getChildAt(0).getTop()).isEqualTo(-16);
    }

    @Test
    public void saveWhileStructuralLayoutIsPending_retainsTheRemappedIdentities() {
        mHost.mList.setSelection(2);
        mHost.layout();
        Collections.swap(mHost.mRows.mIds, 2, 3);
        mHost.mRows.notifyItemRangeMoved(2, 3, 1);
        assertThat(mHost.mList.getChildCount()).isZero();
        final Parcelable saved = mHost.parcelRoundTrip(mHost.mList.onSaveInstanceState());
        final Rows next = new Rows();
        Collections.rotate(next.mIds, 1);
        mHost.recreate();
        mHost.mList.setAdapter(next);
        mHost.mList.onRestoreInstanceState(saved);
        mHost.layout();
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mHost.mList.getFirstVisiblePosition()).isEqualTo(1);
    }

    @Test
    public void restoringIntoAnAlreadyDrawnWindow_requestsAReplacementLayout() {
        mHost.mList.setSelection(2);
        mHost.layout();
        final Parcelable original = mHost.parcelRoundTrip(mHost.mList.onSaveInstanceState());
        mHost.mList.setSelection(3);
        mHost.layout();
        mHost.mList.onRestoreInstanceState(original);
        assertThat(mHost.mList.isLayoutRequested()).isTrue();
        mHost.layout();
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(12);
    }

    @Test
    public void legacyFullShrinksBeforeLayout_keepTheSelectedPositionInRange() {
        mHost.mRows.mStable = false;
        mHost.mList.setSelection(3);
        mHost.layout();
        mHost.mRows.mIds.subList(6, 8).clear();
        mHost.mRows.notifyDataSetChanged();
        mHost.mRows.mIds.subList(1, 6).clear();
        mHost.mRows.notifyDataSetChanged();
        assertThat(mHost.mList.getSelectedItemPosition()).isZero();
        assertThat(mHost.mList.getSelectedItemId()).isEqualTo(10);
        mHost.layout();
        assertThat(mHost.mList.getSelectedView()).isSameAs(mHost.mList.getChildAt(0));
    }

    @Test
    public void removingTheSelectedStableId_notifiesItsReplacementAtTheSamePosition() {
        final Selections changes = new Selections();
        mHost.mList.setOnItemSelectedListener(changes);
        mHost.mList.setSelection(2);
        mHost.layout();
        mHost.mRows.mIds.remove(2);
        mHost.mRows.notifyItemRangeRemoved(2, 1);
        mHost.layout();
        assertThat(changes.mIds).containsExactly(12L, 13L);
    }

    private void restoreEditedHierarchy(final boolean stable, final int viewId) {
        ReflectionHelpers.callInstanceMethod(
                mHost.mContent.getRootView().getParent(),
                "ensureTouchModeLocally",
                ReflectionHelpers.ClassParameter.from(boolean.class, true));
        mHost.recreate();
        mHost.mList.setId(viewId);
        mHost.mList.setAdapter(editedRows(stable, false));
        mHost.layout();
        assertThat(mHost.mList.scrollByPixels(105)).isEqualTo(105);
        if (stable) {
            mHost.mList.setMultiSelectEnabled(true);
            mHost.mList.setItemChecked(2, true);
            mHost.mList.setItemChecked(3, true);
            assertThat(mHost.mList.getCheckedItemIds()).containsExactly(41, 42);
        }
        assertThat(mHost.mList.isInTouchMode()).isTrue();
        assertFirstRow(3, 42, -5);
        final SparseArray<Parcelable> hierarchy = new SparseArray<>();
        mHost.mContent.saveHierarchyState(hierarchy);
        assertThat(hierarchy.size()).isEqualTo(viewId == View.NO_ID ? 0 : 1);
        final Bundle state = new Bundle();
        state.putSparseParcelableArray("rows", hierarchy);
        final Bundle restored = (Bundle) mHost.parcelRoundTrip(state);
        restored.setClassLoader(LayoutManagerState.class.getClassLoader());

        mHost.recreate();
        mHost.mList.setId(viewId);
        mHost.mList.setAdapter(editedRows(stable, true));
        mHost.mContent.restoreHierarchyState(
                restored.getSparseParcelableArray("rows", Parcelable.class));
        mHost.layout();
    }

    private static Rows editedRows(final boolean stable, final boolean edited) {
        final Rows rows = new VariableRows(edited);
        rows.mStable = stable;
        rows.mIds.clear();
        rows.mIds.addAll(Arrays.asList(39, 40, 41, 42, 43, 44, 45, 46, 47, 48));
        if (edited) rows.mIds.add(3, 90);
        return rows;
    }

    private void assertFirstRow(final int position, final int id, final int top) {
        final View first = mHost.mList.getChildAt(0);
        assertThat(mHost.mList.getFirstVisiblePosition()).isEqualTo(position);
        assertThat(mHost.mList.getPositionForView(first)).isEqualTo(position);
        assertThat(first.getTag()).isEqualTo(id);
        assertThat(first.getTop()).isEqualTo(top);
    }

    private static void setAnimatorScale(final float scale) {
        // Android applies the system preference to each process through this framework method.
        ReflectionHelpers.callStaticMethod(
                ValueAnimator.class,
                "setDurationScale",
                ReflectionHelpers.ClassParameter.from(float.class, scale));
    }

    private static final class CheckedChanges
            implements AbstractAdapterView.OnCheckedItemsChangedListener {
        private final List<Integer> mCounts = new ArrayList<>();

        @Override
        public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> host) {
            mCounts.add(host.getCheckedItemIds().length);
        }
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
}
