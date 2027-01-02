// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {24, 36})
public final class CheckedItemsParcelAndMultiHostBudgetTest extends CheckedItemsRestoreTestSupport {

    @Test
    public void checkedIdsAndASignedLayoutOffsetSurviveTheSameParcel() {
        final StableLayoutManagerState layout =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        -36,
                        17,
                        new UpdateTarget(17, 198L),
                        null,
                        null,
                        View.NO_ID);
        final CheckedItemsState result =
                roundTripState(new CheckedItemsState(layout, checkedIdsOf(1_001L, 5_017L)));
        assertThat(result.ids()).containsExactly(1_001L, 5_017L);
        final StableLayoutManagerState restored = (StableLayoutManagerState) result.getSuperState();
        assertThat(restored.getOffset()).isEqualTo(-36);
        assertThat(restored.anchor().getId()).isEqualTo(198L);
    }

    @Test
    public void checkedItemsStateNormalizesNullIdsToExternalAndSupportsCreatorMethods() {
        final CheckedItemsState fromNull =
                new CheckedItemsState(View.BaseSavedState.EMPTY_STATE, null);
        assertThat(fromNull.ids()).isNull();

        final StableLayoutManagerState layoutState =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        12,
                        2,
                        new UpdateTarget(2, 12L),
                        null,
                        null,
                        View.NO_ID);
        final CheckedItemsState original =
                new CheckedItemsState(layoutState, checkedIdsOf(11L, 15L));

        final Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);

            parcel.setDataPosition(0);
            final CheckedItemsState explicitLoader =
                    CheckedItemsState.CREATOR.createFromParcel(
                            parcel, CheckedItemsState.class.getClassLoader());
            assertThat(explicitLoader.ids()).containsExactly(11L, 15L);
            assertThat(explicitLoader.getSuperState()).isInstanceOf(StableLayoutManagerState.class);

            parcel.setDataPosition(0);
            final CheckedItemsState nullLoader =
                    CheckedItemsState.CREATOR.createFromParcel(parcel, null);
            assertThat(nullLoader.ids()).containsExactly(11L, 15L);
            assertThat(nullLoader.getSuperState()).isInstanceOf(StableLayoutManagerState.class);

            parcel.setDataPosition(0);
            final CheckedItemsState singleArg = CheckedItemsState.CREATOR.createFromParcel(parcel);
            assertThat(singleArg.ids()).containsExactly(11L, 15L);
            assertThat(singleArg.getSuperState()).isInstanceOf(StableLayoutManagerState.class);
        } finally {
            parcel.recycle();
        }

        final Parcel externalParcel = Parcel.obtain();
        try {
            CheckedItemsState.writeSuperState(externalParcel, layoutState, 0);
            externalParcel.writeLongArray(null);
            externalParcel.writeLongArray(null);
            externalParcel.setDataPosition(0);
            final CheckedItemsState restoredExternal =
                    CheckedItemsState.CREATOR.createFromParcel(
                            externalParcel, CheckedItemsState.class.getClassLoader());
            assertThat(restoredExternal.ids()).isNull();
        } finally {
            externalParcel.recycle();
        }

        final CheckedItemsState[] array = CheckedItemsState.CREATOR.newArray(3);
        assertThat(array).hasSize(3).containsOnlyNulls();
    }

    @Test
    public void legacyParcelPathReadsStableLayoutStateWithExplicitAndNullClassLoader() {
        final StableLayoutManagerState layoutState =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        18,
                        3,
                        new UpdateTarget(3, 13L),
                        new UpdateTarget(1, 11L),
                        null,
                        View.NO_ID);
        final Parcel parcel = Parcel.obtain();
        try {
            CheckedItemsState.writeSuperState(parcel, layoutState, 0);
            parcel.writeLongArray(new long[] {11L, 15L});

            parcel.setDataPosition(0);
            final CheckedItemsState explicit =
                    CheckedItemsState.readFromParcel(
                            parcel, CheckedItemsState.class.getClassLoader());
            assertLegacyStableState(explicit);

            parcel.setDataPosition(0);
            final CheckedItemsState fallbackLoader = CheckedItemsState.readFromParcel(parcel, null);
            assertLegacyStableState(fallbackLoader);

            final SparseArray<Parcelable> state = new SparseArray<>();
            state.put(mList.getId(), fallbackLoader);
            final Rows rows = new Rows();
            restoreStateOntoNewList(rows, state);
            assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
            rows.insert(15, 12, 11, 13);
            verifyRestored();
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void legacyParcelPathHandlesEmptySuperStateEmptyIdsAndExternalIds() {
        final CheckedItemsState constructedNull = new CheckedItemsState(null, null);
        assertThat(constructedNull.ids()).isNull();

        final Parcel nullSuperEmptyIds = Parcel.obtain();
        try {
            CheckedItemsState.writeSuperState(nullSuperEmptyIds, null, 0);
            nullSuperEmptyIds.writeLongArray(new long[0]);
            nullSuperEmptyIds.setDataPosition(0);
            final CheckedItemsState restored =
                    CheckedItemsState.readFromParcel(
                            nullSuperEmptyIds, CheckedItemsState.class.getClassLoader());
            assertThat(restored.getSuperState()).isSameAs(View.BaseSavedState.EMPTY_STATE);
            assertThat(restored.ids()).isNotNull().isEmpty();
        } finally {
            nullSuperEmptyIds.recycle();
        }

        final Parcel emptySuperExternalIds = Parcel.obtain();
        try {
            CheckedItemsState.writeSuperState(
                    emptySuperExternalIds, View.BaseSavedState.EMPTY_STATE, 0);
            emptySuperExternalIds.writeLongArray(null);
            emptySuperExternalIds.writeLongArray(null);
            emptySuperExternalIds.setDataPosition(0);
            final CheckedItemsState restored =
                    CheckedItemsState.readFromParcel(emptySuperExternalIds, null);
            assertThat(restored.getSuperState()).isSameAs(View.BaseSavedState.EMPTY_STATE);
            assertThat(restored.ids()).isNull();
        } finally {
            emptySuperExternalIds.recycle();
        }
    }

    @Test
    public void restoringCheckedItemsStateWithEmptyOrNullSuperStateRestoresChecksCleanly() {
        final CheckedItemsState emptySuperWithIds =
                roundTripState(
                        new CheckedItemsState(
                                View.BaseSavedState.EMPTY_STATE, checkedIdsOf(11L, 15L)));
        final SparseArray<Parcelable> stateWithIds = new SparseArray<>();
        stateWithIds.put(mList.getId(), emptySuperWithIds);
        final Rows rowsForEmptySuper = new Rows();
        restoreStateOntoNewList(rowsForEmptySuper, stateWithIds);
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        rowsForEmptySuper.insert(15, 12, 11, 13);
        verifyRestored();

        final CheckedItemsState emptySuperNoIds =
                roundTripState(
                        new CheckedItemsState(View.BaseSavedState.EMPTY_STATE, checkedIdsOf()));
        final SparseArray<Parcelable> stateNoIds = new SparseArray<>();
        stateNoIds.put(mList.getId(), emptySuperNoIds);
        final Rows rowsForEmptyNoIds = new Rows();
        restoreStateOntoNewList(rowsForEmptyNoIds, stateNoIds);
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        rowsForEmptyNoIds.insert(15, 11);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();

        final Parcel legacyNullSuper = Parcel.obtain();
        final CheckedItemsState legacyWithIds;
        try {
            CheckedItemsState.writeSuperState(legacyNullSuper, null, 0);
            legacyNullSuper.writeLongArray(new long[] {11L, 15L});
            legacyNullSuper.setDataPosition(0);
            legacyWithIds =
                    CheckedItemsState.readFromParcel(
                            legacyNullSuper, CheckedItemsState.class.getClassLoader());
        } finally {
            legacyNullSuper.recycle();
        }
        final SparseArray<Parcelable> legacyState = new SparseArray<>();
        legacyState.put(mList.getId(), legacyWithIds);
        final Rows rowsForLegacyNull = new Rows();
        restoreStateOntoNewList(rowsForLegacyNull, legacyState);
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        rowsForLegacyNull.insert(15, 12, 11, 13);
        verifyRestored();

        final CheckedItemsState constructedNullEmpty = new CheckedItemsState(null, checkedIdsOf());
        final SparseArray<Parcelable> nullEmptyState = new SparseArray<>();
        nullEmptyState.put(mList.getId(), constructedNullEmpty);
        final Rows rowsForNullEmpty = new Rows();
        restoreStateOntoNewList(rowsForNullEmpty, nullEmptyState);
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        rowsForNullEmpty.insert(15, 11);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
    }

    @Test
    public void multipleViewsInOneActivityShareSingleSparseArrayAndBundleWithinBudget() {
        final TwoListHostActivity.Config denseAndSparse =
                new TwoListHostActivity.Config(CATALOG_COUNT, 1, CATALOG_COUNT, SPARSE_STEP);
        TwoListHostActivity.sConfig = denseAndSparse;
        try {
            final ActivityController<TwoListHostActivity> first =
                    Robolectric.buildActivity(TwoListHostActivity.class).setup();
            final TwoListHostActivity initial = first.get();
            layoutView(initial.mDenseList);
            layoutView(initial.mSparseList);
            initial.mDenseList.setMultiSelectEnabled(true);
            initial.mSparseList.setMultiSelectEnabled(true);
            selectAllOn(initial.mDenseList);
            selectAllOn(initial.mSparseList);
            final long[] expectedDense = initial.mDenseList.getCheckedItemIds();
            final long[] expectedSparse = initial.mSparseList.getCheckedItemIds();
            assertThat(expectedDense).hasSize(CATALOG_COUNT);
            assertThat(expectedSparse).hasSize(CATALOG_COUNT);

            final Bundle savedBundle = new Bundle();
            first.saveInstanceState(savedBundle);
            final Parcel activityParcel = Parcel.obtain();
            final Bundle unparceledBundle;
            try {
                activityParcel.writeBundle(savedBundle);
                assertThat(activityParcel.dataSize()).isLessThan(MAX_ACTIVITY_STATE_BYTES);
                activityParcel.setDataPosition(0);
                unparceledBundle =
                        activityParcel.readBundle(CheckedItemsState.class.getClassLoader());
                assertThat(unparceledBundle).isNotNull();
            } finally {
                activityParcel.recycle();
            }

            final SparseArray<Parcelable> hierarchy = new SparseArray<>();
            initial.mContainer.saveHierarchyState(hierarchy);
            final SparseArray<Parcelable> unparceledHierarchy =
                    roundTripHierarchyWithinBudget(hierarchy, MAX_ACTIVITY_STATE_BYTES);

            first.pause().stop().destroy();

            final ActivityController<TwoListHostActivity> second =
                    Robolectric.buildActivity(TwoListHostActivity.class)
                            .create(unparceledBundle)
                            .start()
                            .restoreInstanceState(unparceledBundle)
                            .resume()
                            .visible();
            final TwoListHostActivity recreated = second.get();
            layoutView(recreated.mDenseList);
            layoutView(recreated.mSparseList);

            assertThat(recreated.mDenseList.isCheckedItemRestoreRequired()).isFalse();
            assertThat(recreated.mDenseList.getCheckedItemIds()).isEqualTo(expectedDense);
            assertThat(recreated.mSparseList.isCheckedItemRestoreRequired()).isTrue();
            assertThat(recreated.mSparseList.getCheckedItemIds()).isEmpty();

            recreated.mSparseList.restoreCheckedItemIds(expectedSparse);
            assertThat(recreated.mSparseList.isCheckedItemRestoreRequired()).isFalse();
            assertThat(recreated.mSparseList.getCheckedItemIds()).isEqualTo(expectedSparse);
            assertThat(recreated.mDenseList.getCheckedItemIds()).isEqualTo(expectedDense);
            second.pause().stop().destroy();

            final ActivityController<TwoListHostActivity> third =
                    Robolectric.buildActivity(TwoListHostActivity.class).setup();
            final TwoListHostActivity fromHierarchy = third.get();
            fromHierarchy.mContainer.restoreHierarchyState(unparceledHierarchy);
            layoutView(fromHierarchy.mDenseList);
            layoutView(fromHierarchy.mSparseList);
            assertThat(fromHierarchy.mDenseList.isCheckedItemRestoreRequired()).isFalse();
            assertThat(fromHierarchy.mDenseList.getCheckedItemIds()).isEqualTo(expectedDense);
            assertThat(fromHierarchy.mSparseList.isCheckedItemRestoreRequired()).isTrue();
            assertThat(fromHierarchy.mSparseList.getCheckedItemIds()).isEmpty();
            third.pause().stop().destroy();
        } finally {
            TwoListHostActivity.sConfig = null;
        }
    }

    @Test
    public void exactBoundary1024Vs1025AndSupersedingByAllUserChoicesAndNoOps() {
        final Rows rows = selectAllRows(DIRECT_LIMIT, SPARSE_STEP);
        final long[] exactFlat = mList.getCheckedItemIds();
        restoreStateOntoNewList(rows, saveStateWithinBudget());
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).isEqualTo(exactFlat);

        rows.insert(PREPENDED_UNRELATED_ID);
        mList.setItemChecked(DIRECT_LIMIT, true);
        assertThat(mList.getCheckedItemIds()).hasSize(OVER_DIRECT_LIMIT);
        final SparseArray<Parcelable> overflowState = saveStateWithinBudget();

        final Rows disabledFirst = rowsWithDisabled(rows.mIds, 0);
        restoreStateOntoNewList(disabledFirst, overflowState);
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();

        mList.setItemChecked(1, false);
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        mList.onClick(mList.getChildAt(0));
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();

        mList.setItemChecked(1, true);
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).containsExactly(1L + SPARSE_STEP);

        restoreStateOntoNewList(rows, overflowState);
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        mList.onClick(mList.getChildAt(1));
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).containsExactly(1L + SPARSE_STEP);

        restoreStateOntoNewList(rows, overflowState);
        layout();
        mList.setSelection(1);
        assertThat(dispatchKey(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON)).isTrue();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).containsExactly(1L + SPARSE_STEP);

        restoreStateOntoNewList(rows, overflowState);
        layout();
        assertThat(dispatchKey(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)).isTrue();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).hasSize(OVER_DIRECT_LIMIT);

        restoreStateOntoNewList(rows, overflowState);
        layout();
        mList.setSelection(0);
        assertThat(dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON)).isTrue();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).containsExactly(1L, 1L + SPARSE_STEP);

        restoreStateOntoNewList(rows, overflowState);
        layout();
        final View row = mList.getChildAt(1);
        assertThat(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SELECT, null))
                .isTrue();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).containsExactly(1L + SPARSE_STEP);

        restoreStateOntoNewList(rows, overflowState);
        layout();
        mList.clearChoices();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        restoreStateOntoNewList(rows, saveStateWithinBudget());
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).isEmpty();

        restoreStateOntoNewList(rows, overflowState);
        layout();
        mList.setMultiSelectEnabled(false);
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        mList.setMultiSelectEnabled(true);
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
    }

    private static void assertLegacyStableState(final CheckedItemsState state) {
        assertThat(state.ids()).containsExactly(11L, 15L);
        assertThat(state.getSuperState()).isInstanceOf(StableLayoutManagerState.class);
        final StableLayoutManagerState restoredLayout =
                (StableLayoutManagerState) state.getSuperState();
        assertThat(restoredLayout.getOffset()).isEqualTo(18);
        assertThat(restoredLayout.getStartCellPosition()).isEqualTo(3);
        assertThat(restoredLayout.anchor().getId()).isEqualTo(13L);
        assertThat(restoredLayout.selection().getId()).isEqualTo(11L);
    }

    private static Rows rowsWithDisabled(final List<Integer> ids, final int disabledPosition) {
        final Rows rows = new Rows();
        rows.mIds.addAll(ids);
        rows.mDisabledPositions.add(disabledPosition);
        return rows;
    }

    public static final class TwoListHostActivity extends Activity {
        private static final class Config {
            private final int mDenseCount;
            private final int mDenseStep;
            private final int mSparseCount;
            private final int mSparseStep;

            private Config(
                    final int denseCount,
                    final int denseStep,
                    final int sparseCount,
                    final int sparseStep) {
                mDenseCount = denseCount;
                mDenseStep = denseStep;
                mSparseCount = sparseCount;
                mSparseStep = sparseStep;
            }
        }

        private static Config sConfig;
        private FrameLayout mContainer;
        private ListView<BaseAdapter> mDenseList;
        private ListView<BaseAdapter> mSparseList;

        @Override
        protected void onCreate(final Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            mContainer = new FrameLayout(this);
            setContentView(mContainer);
            final View firstInflated =
                    View.inflate(this, R.layout.surface_vertical_list_view, null);
            mDenseList = firstInflated.findViewById(R.id.surface_vertical_list_view);
            final View secondInflated =
                    View.inflate(this, R.layout.surface_vertical_list_view, null);
            mSparseList = secondInflated.findViewById(R.id.surface_vertical_list_view);
            mSparseList.setId(SECOND_LIST_VIEW_ID);
            mDenseList.setAdapter(new ArithmeticCatalog(sConfig.mDenseCount, sConfig.mDenseStep));
            mSparseList.setAdapter(
                    new ArithmeticCatalog(sConfig.mSparseCount, sConfig.mSparseStep));
            mContainer.addView(mDenseList, new FrameLayout.LayoutParams(SIDE, SIDE));
            mContainer.addView(mSparseList, new FrameLayout.LayoutParams(SIDE, SIDE));
        }
    }
}
