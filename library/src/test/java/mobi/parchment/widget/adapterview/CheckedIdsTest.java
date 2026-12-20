// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.os.BadParcelableException;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.View;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {24, 36})
public final class CheckedIdsTest {
    private static final int MAX_DIRECT_IDS = 1_024;
    private static final int OVER_DIRECT_IDS = 1_025;
    private static final int MAX_RUNS = 512;
    private static final int MAX_RUN_WORDS = 1_024;
    private static final int OVER_MAX_RUN_WORDS = 1_026;
    private static final int MAX_EXPANDED_IDS = 1_000_000;
    private static final int OVER_EXPANDED_IDS = 1_000_001;
    private static final int HALF_MAX_EXPANDED_IDS = 500_000;
    private static final int OVER_HALF_MAX_EXPANDED_IDS = 500_001;
    private static final int LARGE_CATALOG_COUNT = 150_000;
    private static final int MAX_ENCODED_PARCEL_BYTES = 8_208;
    private static final int MAX_SINGLE_RUN_PARCEL_BYTES = 64;
    private static final int MAX_EXTERNAL_PARCEL_BYTES = 16;
    private static final int MAX_STATE_PARCEL_BYTES = 10 * 1_024;
    private static final int SPARSE_STEP = 37;
    private static final int RUN_GAP = 10;
    private static final int TRAILING_SENTINEL = 97;
    private static final int CREATOR_ARRAY_SIZE = 3;
    private static final int DESCENDING_SAMPLE_COUNT = 1_200;
    private static final int ASCENDING_SAMPLE_COUNT = 2_500;
    private static final int NEGATIVE_SAMPLE_COUNT = 155;
    private static final int RUN_ENCODED_SAMPLE_COUNT = 2_000;
    private static final long SINGLE_GAP_ID = 53L;
    private static final long SINGLE_TEST_ID = 42L;
    private static final long REVERSAL_BASE = 10L;
    private static final long TWO_ASCENDING_LENGTH = 2L;
    private static final long THREE_ASCENDING_LENGTH = 3L;
    private static final long SINGLE_LENGTH = 1L;
    private static final long INVALID_ZERO_LENGTH = 0L;
    private static final long INVALID_NEGATIVE_ONE_LENGTH = -1L;
    private static final long TWO_DESCENDING_LENGTH = -2L;
    private static final long THREE_DESCENDING_LENGTH = -3L;
    private static final int LAYOUT_OFFSET = 18;
    private static final int LAYOUT_START = 3;
    private static final long ANCHOR_ID = 13L;
    private static final long SELECTION_ID = 11L;
    private static final int VIEW_ID_DIRECT = 101;
    private static final int VIEW_ID_RUNS = 102;
    private static final int VIEW_ID_EXTERNAL = 103;
    private static final int VIEW_ID_EMPTY = 104;
    private static final int VIEW_ID_SINGLE = 105;
    private static final int VIEW_ID_EMPTY_SUPER = 106;
    private static final String BUNDLE_STATES_KEY = "checked_states";

    @Test
    public void emptySelectionRoundTripsAsFlatEmptyArrayAndLeavesTrailingParcelFieldIntact() {
        final Set<Long> empty = Collections.emptySet();
        final Parcel parcel = Parcel.obtain();
        try {
            CheckedIds.capture(empty).writeTo(parcel);
            parcel.writeInt(TRAILING_SENTINEL);
            parcel.setDataPosition(0);
            final CheckedIds restored = CheckedIds.readFrom(parcel);
            assertThat(restored.ids()).isNotNull().isEmpty();
            assertThat(parcel.readInt()).isEqualTo(TRAILING_SENTINEL);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void singleIdRoundTripsAsFlatArrayAndLeavesTrailingParcelFieldIntact() {
        final long[] singles = {Long.MIN_VALUE, 0L, SINGLE_TEST_ID, Long.MAX_VALUE};
        for (final long id : singles) {
            final Set<Long> set = Collections.singleton(id);
            final Parcel parcel = Parcel.obtain();
            try {
                CheckedIds.capture(set).writeTo(parcel);
                parcel.writeInt(TRAILING_SENTINEL);
                parcel.setDataPosition(0);
                final CheckedIds restored = CheckedIds.readFrom(parcel);
                assertThat(restored.ids()).containsExactly(id);
                assertThat(parcel.readInt()).isEqualTo(TRAILING_SENTINEL);
            } finally {
                parcel.recycle();
            }
        }
    }

    @Test
    public void existingFlatSelectionsLeaveTheNextParcelFieldIntact() {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeLongArray(new long[] {Long.MIN_VALUE, 23L, Long.MAX_VALUE});
            parcel.writeInt(TRAILING_SENTINEL);
            parcel.setDataPosition(0);
            assertThat(CheckedIds.readFrom(parcel).ids())
                    .containsExactly(Long.MIN_VALUE, 23L, Long.MAX_VALUE);
            assertThat(parcel.readInt()).isEqualTo(TRAILING_SENTINEL);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void runEncodedAndExternalPayloadsLeaveTheNextParcelFieldIntactAndReuseExternal() {
        final Set<Long> consecutive = consecutiveAscending(1L, RUN_ENCODED_SAMPLE_COUNT);
        final Parcel runParcel = Parcel.obtain();
        try {
            CheckedIds.capture(consecutive).writeTo(runParcel);
            assertThat(runParcel.dataSize()).isLessThanOrEqualTo(MAX_SINGLE_RUN_PARCEL_BYTES);
            runParcel.writeInt(TRAILING_SENTINEL);
            runParcel.setDataPosition(0);
            final CheckedIds restored = CheckedIds.readFrom(runParcel);
            assertThat(restored.ids()).isEqualTo(orderedIds(consecutive));
            assertThat(runParcel.readInt()).isEqualTo(TRAILING_SENTINEL);
        } finally {
            runParcel.recycle();
        }

        final Set<Long> sparse = sparseIds(OVER_DIRECT_IDS, SPARSE_STEP);
        final CheckedIds captured = CheckedIds.capture(sparse);
        assertThat(captured).isSameAs(CheckedIds.EXTERNAL);
        final Parcel externalParcel = Parcel.obtain();
        try {
            captured.writeTo(externalParcel);
            assertThat(externalParcel.dataSize()).isLessThanOrEqualTo(MAX_EXTERNAL_PARCEL_BYTES);
            externalParcel.writeInt(TRAILING_SENTINEL);
            externalParcel.setDataPosition(0);
            final CheckedIds restored = CheckedIds.readFrom(externalParcel);
            assertThat(restored).isSameAs(CheckedIds.EXTERNAL);
            assertThat(restored.ids()).isNull();
            assertThat(externalParcel.readInt()).isEqualTo(TRAILING_SENTINEL);
        } finally {
            externalParcel.recycle();
        }
    }

    @Test
    public void exactFlatBoundaryStores1024SparseIdsDirectlyAnd1025RequestsExternalRestore() {
        final Set<Long> exactFlat = sparseIds(MAX_DIRECT_IDS, SPARSE_STEP);
        final CheckedIds restoredFlat = roundTrip(exactFlat, MAX_ENCODED_PARCEL_BYTES);
        assertThat(restoredFlat.ids()).isEqualTo(orderedIds(exactFlat));

        final Set<Long> oneOverFlat = sparseIds(OVER_DIRECT_IDS, SPARSE_STEP);
        final CheckedIds capturedOver = CheckedIds.capture(oneOverFlat);
        assertThat(capturedOver).isSameAs(CheckedIds.EXTERNAL);
        final CheckedIds restoredOver = roundTrip(oneOverFlat, MAX_EXTERNAL_PARCEL_BYTES);
        assertThat(restoredOver).isSameAs(CheckedIds.EXTERNAL);
        assertThat(restoredOver.ids()).isNull();
    }

    @Test
    public void exactExpandedIdLimitAcceptsOneMillionAscendingAndDescendingAndRejectsOneMore() {
        final Set<Long> oneMillionAscending = consecutiveAscending(0L, MAX_EXPANDED_IDS);
        final CheckedIds restoredAsc = roundTrip(oneMillionAscending, MAX_SINGLE_RUN_PARCEL_BYTES);
        final long[] expandedAsc = restoredAsc.ids();
        assertThat(expandedAsc).hasSize(MAX_EXPANDED_IDS);
        assertThat(expandedAsc[0]).isEqualTo(0L);
        assertThat(expandedAsc[MAX_EXPANDED_IDS - 1]).isEqualTo(MAX_EXPANDED_IDS - 1L);

        final Set<Long> oneMillionDescending =
                consecutiveDescending(MAX_EXPANDED_IDS, MAX_EXPANDED_IDS);
        final CheckedIds restoredDesc =
                roundTrip(oneMillionDescending, MAX_SINGLE_RUN_PARCEL_BYTES);
        final long[] expandedDesc = restoredDesc.ids();
        assertThat(expandedDesc).hasSize(MAX_EXPANDED_IDS);
        assertThat(expandedDesc[0]).isEqualTo((long) MAX_EXPANDED_IDS);
        assertThat(expandedDesc[MAX_EXPANDED_IDS - 1]).isEqualTo(1L);

        final Set<Long> overLimit = consecutiveAscending(0L, OVER_EXPANDED_IDS);
        assertThat(CheckedIds.capture(overLimit)).isSameAs(CheckedIds.EXTERNAL);
        assertThat(roundTrip(overLimit, MAX_EXTERNAL_PARCEL_BYTES).ids()).isNull();
    }

    @Test
    public void fullRunBudgetExtends512thRunBothAscendingAndDescendingAnd513thRequestsExternal() {
        final Set<Long> ascendingRuns = new LinkedHashSet<>();
        for (int run = 0; run < MAX_RUNS; run++) {
            final long first = (long) run * RUN_GAP;
            ascendingRuns.add(first);
            ascendingRuns.add(first + 1L);
            ascendingRuns.add(first + 2L);
        }
        final long lastAscFirst = (long) (MAX_RUNS - 1) * RUN_GAP;
        ascendingRuns.add(lastAscFirst + 3L);
        assertThat(roundTrip(ascendingRuns, MAX_ENCODED_PARCEL_BYTES).ids())
                .isEqualTo(orderedIds(ascendingRuns));

        ascendingRuns.add((long) MAX_RUNS * RUN_GAP);
        assertThat(CheckedIds.capture(ascendingRuns)).isSameAs(CheckedIds.EXTERNAL);
        assertThat(roundTrip(ascendingRuns, MAX_EXTERNAL_PARCEL_BYTES).ids()).isNull();

        final Set<Long> descendingRuns = new LinkedHashSet<>();
        for (int run = 0; run < MAX_RUNS; run++) {
            final long first = (long) (run + 1) * RUN_GAP;
            descendingRuns.add(first);
            descendingRuns.add(first - 1L);
            descendingRuns.add(first - 2L);
        }
        final long lastDescFirst = (long) MAX_RUNS * RUN_GAP;
        descendingRuns.add(lastDescFirst - 3L);
        assertThat(roundTrip(descendingRuns, MAX_ENCODED_PARCEL_BYTES).ids())
                .isEqualTo(orderedIds(descendingRuns));

        descendingRuns.add((long) (MAX_RUNS + 2) * RUN_GAP);
        assertThat(CheckedIds.capture(descendingRuns)).isSameAs(CheckedIds.EXTERNAL);
        assertThat(roundTrip(descendingRuns, MAX_EXTERNAL_PARCEL_BYTES).ids()).isNull();
    }

    @Test
    public void mixedDirectionsGapsDirectionReversalsAndExtremesPreserveSelectionOrder() {
        final Set<Long> ids = new LinkedHashSet<>();
        for (int index = 0; index < DESCENDING_SAMPLE_COUNT; index++) {
            ids.add(Long.MAX_VALUE - index);
        }
        ids.add(SINGLE_GAP_ID);
        ids.add(REVERSAL_BASE);
        ids.add(REVERSAL_BASE + 1L);
        ids.add(REVERSAL_BASE - 1L);
        ids.add(REVERSAL_BASE - 2L);
        final long secondReversalBase = REVERSAL_BASE + RUN_GAP;
        ids.add(secondReversalBase);
        ids.add(secondReversalBase - 1L);
        ids.add(secondReversalBase + 1L);
        ids.add(secondReversalBase + 2L);
        for (int index = 0; index < ASCENDING_SAMPLE_COUNT; index++) {
            ids.add(Long.MIN_VALUE + index);
        }
        for (int index = 0; index < NEGATIVE_SAMPLE_COUNT; index++) {
            ids.add(-((long) index + 100L));
        }

        final CheckedIds snapshot = roundTrip(ids, MAX_ENCODED_PARCEL_BYTES);
        assertThat(snapshot.ids()).isEqualTo(orderedIds(ids));
    }

    @Test
    public void signed64BitBoundariesNeverWrapAcrossMaxAndMinLong() {
        final Set<Long> ascAcrossBoundary = new LinkedHashSet<>();
        for (int run = 0; run < MAX_RUNS - 1; run++) {
            final long first = (long) run * RUN_GAP;
            ascAcrossBoundary.add(first);
            ascAcrossBoundary.add(first + 1L);
            ascAcrossBoundary.add(first + 2L);
        }
        ascAcrossBoundary.add(Long.MAX_VALUE - 1L);
        ascAcrossBoundary.add(Long.MAX_VALUE);
        assertThat(roundTrip(ascAcrossBoundary, MAX_ENCODED_PARCEL_BYTES).ids())
                .isEqualTo(orderedIds(ascAcrossBoundary));

        ascAcrossBoundary.add(Long.MIN_VALUE);
        ascAcrossBoundary.add(Long.MIN_VALUE + 1L);
        assertThat(CheckedIds.capture(ascAcrossBoundary)).isSameAs(CheckedIds.EXTERNAL);

        final Set<Long> ascWithinBudget = consecutiveAscending(0L, RUN_ENCODED_SAMPLE_COUNT);
        ascWithinBudget.add(Long.MAX_VALUE - 1L);
        ascWithinBudget.add(Long.MAX_VALUE);
        ascWithinBudget.add(Long.MIN_VALUE);
        ascWithinBudget.add(Long.MIN_VALUE + 1L);
        assertThat(roundTrip(ascWithinBudget, MAX_ENCODED_PARCEL_BYTES).ids())
                .isEqualTo(orderedIds(ascWithinBudget));

        final Set<Long> descAcrossBoundary = new LinkedHashSet<>();
        for (int run = 0; run < MAX_RUNS - 1; run++) {
            final long first = (long) run * RUN_GAP;
            descAcrossBoundary.add(first);
            descAcrossBoundary.add(first + 1L);
            descAcrossBoundary.add(first + 2L);
        }
        descAcrossBoundary.add(Long.MIN_VALUE + 1L);
        descAcrossBoundary.add(Long.MIN_VALUE);
        assertThat(roundTrip(descAcrossBoundary, MAX_ENCODED_PARCEL_BYTES).ids())
                .isEqualTo(orderedIds(descAcrossBoundary));

        descAcrossBoundary.add(Long.MAX_VALUE);
        descAcrossBoundary.add(Long.MAX_VALUE - 1L);
        assertThat(CheckedIds.capture(descAcrossBoundary)).isSameAs(CheckedIds.EXTERNAL);

        final Set<Long> descWithinBudget = consecutiveAscending(0L, RUN_ENCODED_SAMPLE_COUNT);
        descWithinBudget.add(Long.MIN_VALUE + 1L);
        descWithinBudget.add(Long.MIN_VALUE);
        descWithinBudget.add(Long.MAX_VALUE);
        descWithinBudget.add(Long.MAX_VALUE - 1L);
        assertThat(roundTrip(descWithinBudget, MAX_ENCODED_PARCEL_BYTES).ids())
                .isEqualTo(orderedIds(descWithinBudget));

        final Set<Long> singleMaxThenMin = new LinkedHashSet<>();
        for (int run = 0; run < MAX_RUNS - 1; run++) {
            final long first = (long) run * RUN_GAP;
            singleMaxThenMin.add(first);
            singleMaxThenMin.add(first + 1L);
            singleMaxThenMin.add(first + 2L);
        }
        singleMaxThenMin.add(Long.MAX_VALUE);
        assertThat(roundTrip(singleMaxThenMin, MAX_ENCODED_PARCEL_BYTES).ids())
                .isEqualTo(orderedIds(singleMaxThenMin));
        singleMaxThenMin.add(Long.MIN_VALUE);
        assertThat(CheckedIds.capture(singleMaxThenMin)).isSameAs(CheckedIds.EXTERNAL);

        final Set<Long> singleMinThenMax = new LinkedHashSet<>();
        for (int run = 0; run < MAX_RUNS - 1; run++) {
            final long first = (long) run * RUN_GAP;
            singleMinThenMax.add(first);
            singleMinThenMax.add(first + 1L);
            singleMinThenMax.add(first + 2L);
        }
        singleMinThenMax.add(Long.MIN_VALUE);
        assertThat(roundTrip(singleMinThenMax, MAX_ENCODED_PARCEL_BYTES).ids())
                .isEqualTo(orderedIds(singleMinThenMax));
        singleMinThenMax.add(Long.MAX_VALUE);
        assertThat(CheckedIds.capture(singleMinThenMax)).isSameAs(CheckedIds.EXTERNAL);
    }

    @Test
    public void expandedCountRejectsAllMalformedOversizedAndWrappingRuns() {
        assertThat(expand()).isNull();

        final long[] oversizedWordArray = new long[OVER_MAX_RUN_WORDS];
        for (int index = 0; index < OVER_MAX_RUN_WORDS; index += 2) {
            oversizedWordArray[index] = index;
            oversizedWordArray[index + 1] = SINGLE_LENGTH;
        }
        assertThat(expand(oversizedWordArray)).isNull();

        final long[] exactMaxWordArray = new long[MAX_RUN_WORDS];
        for (int index = 0; index < MAX_RUN_WORDS; index += 2) {
            exactMaxWordArray[index] = index;
            exactMaxWordArray[index + 1] = SINGLE_LENGTH;
        }
        assertThat(expand(exactMaxWordArray)).hasSize(MAX_RUNS);

        assertThat(expand(1L, 50L, 4L)).isNull();
        assertThat(expand(15L, INVALID_ZERO_LENGTH)).isNull();
        assertThat(expand(15L, INVALID_NEGATIVE_ONE_LENGTH)).isNull();
        assertThat(expand(1L, OVER_EXPANDED_IDS)).isNull();
        assertThat(expand(OVER_EXPANDED_IDS, -OVER_EXPANDED_IDS)).isNull();
        assertThat(expand(1L, Long.MAX_VALUE)).isNull();
        assertThat(expand(1L, Long.MIN_VALUE)).isNull();

        final long[] exactCumulative =
                expand(0L, HALF_MAX_EXPANDED_IDS, 1_000_000L, HALF_MAX_EXPANDED_IDS);
        assertThat(exactCumulative).hasSize(MAX_EXPANDED_IDS);
        assertThat(expand(0L, HALF_MAX_EXPANDED_IDS, 1_000_000L, OVER_HALF_MAX_EXPANDED_IDS))
                .isNull();

        assertThat(expand(Long.MAX_VALUE, SINGLE_LENGTH)).containsExactly(Long.MAX_VALUE);
        assertThat(expand(Long.MAX_VALUE - 1L, TWO_ASCENDING_LENGTH))
                .containsExactly(Long.MAX_VALUE - 1L, Long.MAX_VALUE);
        assertThat(expand(Long.MAX_VALUE, TWO_ASCENDING_LENGTH)).isNull();
        assertThat(expand(Long.MAX_VALUE - 1L, THREE_ASCENDING_LENGTH)).isNull();

        assertThat(expand(Long.MIN_VALUE + 1L, TWO_DESCENDING_LENGTH))
                .containsExactly(Long.MIN_VALUE + 1L, Long.MIN_VALUE);
        assertThat(expand(Long.MIN_VALUE, TWO_DESCENDING_LENGTH)).isNull();
        assertThat(expand(Long.MIN_VALUE + 1L, THREE_DESCENDING_LENGTH)).isNull();
    }

    @Test
    public void checkedItemsStateSupportsLegacyModernCreatorsBundleAndSparseArrayAcrossAllModes() {
        final StableLayoutManagerState layoutState =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        LAYOUT_OFFSET,
                        LAYOUT_START,
                        new UpdateTarget(LAYOUT_START, ANCHOR_ID),
                        new UpdateTarget(1, SELECTION_ID),
                        null,
                        View.NO_ID);
        final Set<Long> directSet = setOf(SELECTION_ID, 15L);
        final Set<Long> denseSet = consecutiveAscending(1L, LARGE_CATALOG_COUNT);
        final Set<Long> singleSet = Collections.singleton(SINGLE_TEST_ID);

        final CheckedItemsState directState =
                new CheckedItemsState(layoutState, CheckedIds.capture(directSet));
        final CheckedItemsState runState =
                new CheckedItemsState(layoutState, CheckedIds.capture(denseSet));
        final CheckedItemsState externalState =
                new CheckedItemsState(layoutState, CheckedIds.EXTERNAL);
        final CheckedItemsState emptyState =
                new CheckedItemsState(
                        layoutState, CheckedIds.capture(Collections.<Long>emptySet()));
        final CheckedItemsState singleState =
                new CheckedItemsState(layoutState, CheckedIds.capture(singleSet));
        final CheckedItemsState emptySuperState =
                new CheckedItemsState(
                        View.BaseSavedState.EMPTY_STATE, CheckedIds.capture(directSet));

        verifyModernCreators(directState, new long[] {SELECTION_ID, 15L}, true);
        verifyModernCreators(runState, orderedIds(denseSet), true);
        verifyModernCreators(externalState, null, true);
        verifyModernCreators(emptyState, new long[0], true);
        verifyModernCreators(singleState, new long[] {SINGLE_TEST_ID}, true);
        verifyModernCreators(emptySuperState, new long[] {SELECTION_ID, 15L}, false);

        verifyWireFormat(
                layoutState, CheckedIds.capture(directSet), new long[] {SELECTION_ID, 15L}, true);
        verifyWireFormat(layoutState, CheckedIds.capture(denseSet), orderedIds(denseSet), true);
        verifyWireFormat(layoutState, CheckedIds.EXTERNAL, null, true);
        verifyWireFormat(
                layoutState, CheckedIds.capture(Collections.<Long>emptySet()), new long[0], true);
        verifyWireFormat(
                layoutState, CheckedIds.capture(singleSet), new long[] {SINGLE_TEST_ID}, true);
        verifyWireFormat(
                View.BaseSavedState.EMPTY_STATE,
                CheckedIds.capture(directSet),
                new long[] {SELECTION_ID, 15L},
                false);
        verifyWireFormat(null, CheckedIds.EXTERNAL, null, false);

        final CheckedItemsState[] array = CheckedItemsState.CREATOR.newArray(CREATOR_ARRAY_SIZE);
        assertThat(array).hasSize(CREATOR_ARRAY_SIZE).containsOnlyNulls();

        final SparseArray<CheckedItemsState> states = new SparseArray<>();
        states.put(VIEW_ID_DIRECT, directState);
        states.put(VIEW_ID_RUNS, runState);
        states.put(VIEW_ID_EXTERNAL, externalState);
        states.put(VIEW_ID_EMPTY, emptyState);
        states.put(VIEW_ID_SINGLE, singleState);
        states.put(VIEW_ID_EMPTY_SUPER, emptySuperState);

        final Bundle bundle = new Bundle();
        bundle.putSparseParcelableArray(BUNDLE_STATES_KEY, states);
        final Parcel bundleParcel = Parcel.obtain();
        try {
            bundleParcel.writeBundle(bundle);
            assertThat(bundleParcel.dataSize()).isLessThan(MAX_STATE_PARCEL_BYTES);
            bundleParcel.setDataPosition(0);
            final Bundle restoredBundle =
                    bundleParcel.readBundle(CheckedItemsState.class.getClassLoader());
            assertThat(restoredBundle).isNotNull();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                final SparseArray<CheckedItemsState> fromBundle =
                        restoredBundle.getSparseParcelableArray(
                                BUNDLE_STATES_KEY, CheckedItemsState.class);
                assertAllModes(fromBundle, orderedIds(denseSet));
            }
        } finally {
            bundleParcel.recycle();
        }

        final Parcel sparseParcel = Parcel.obtain();
        try {
            sparseParcel.writeSparseArray(states);
            assertThat(sparseParcel.dataSize()).isLessThan(MAX_STATE_PARCEL_BYTES);
            sparseParcel.setDataPosition(0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                final SparseArray<CheckedItemsState> fromSparse =
                        sparseParcel.readSparseArray(
                                CheckedItemsState.class.getClassLoader(), CheckedItemsState.class);
                assertAllModes(fromSparse, orderedIds(denseSet));
            }
        } finally {
            sparseParcel.recycle();
        }
    }

    private static void assertAllModes(
            final SparseArray<CheckedItemsState> states, final long[] expectedDense) {
        assertThat(states).isNotNull();
        assertThat(states.get(VIEW_ID_DIRECT).ids()).containsExactly(SELECTION_ID, 15L);
        assertThat(states.get(VIEW_ID_RUNS).ids()).isEqualTo(expectedDense);
        assertThat(states.get(VIEW_ID_EXTERNAL).ids()).isNull();
        assertThat(states.get(VIEW_ID_EMPTY).ids()).isNotNull().isEmpty();
        assertThat(states.get(VIEW_ID_SINGLE).ids()).containsExactly(SINGLE_TEST_ID);
        assertThat(states.get(VIEW_ID_EMPTY_SUPER).ids()).containsExactly(SELECTION_ID, 15L);
    }

    private static void verifyModernCreators(
            final CheckedItemsState state,
            final long[] expectedIds,
            final boolean expectStableSuper) {
        final Parcel parcel = Parcel.obtain();
        try {
            state.writeToParcel(parcel, 0);
            assertThat(parcel.dataSize()).isLessThan(MAX_STATE_PARCEL_BYTES);
            parcel.writeInt(TRAILING_SENTINEL);

            parcel.setDataPosition(0);
            final CheckedItemsState explicit =
                    CheckedItemsState.CREATOR.createFromParcel(
                            parcel, CheckedItemsState.class.getClassLoader());
            assertRestoredState(explicit, expectedIds, expectStableSuper);
            assertThat(parcel.readInt()).isEqualTo(TRAILING_SENTINEL);

            parcel.setDataPosition(0);
            final CheckedItemsState nullLoader =
                    CheckedItemsState.CREATOR.createFromParcel(parcel, null);
            assertRestoredState(nullLoader, expectedIds, expectStableSuper);
            assertThat(parcel.readInt()).isEqualTo(TRAILING_SENTINEL);

            parcel.setDataPosition(0);
            final CheckedItemsState singleArg = CheckedItemsState.CREATOR.createFromParcel(parcel);
            assertRestoredState(singleArg, expectedIds, expectStableSuper);
            assertThat(parcel.readInt()).isEqualTo(TRAILING_SENTINEL);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    @Config(sdk = 24)
    public void directParcelWireFormatRoundTripsDirectIdsWithoutRunMisinterpretation() {
        final StableLayoutManagerState layoutState =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        LAYOUT_OFFSET,
                        LAYOUT_START,
                        new UpdateTarget(LAYOUT_START, ANCHOR_ID),
                        new UpdateTarget(1, SELECTION_ID),
                        null,
                        View.NO_ID);
        final CheckedItemsState saved =
                new CheckedItemsState(layoutState, CheckedIds.capture(setOf(2L, 5L)));
        assertThat(saved.describeContents()).isZero();
        final Parcel parcel = Parcel.obtain();
        try {
            saved.writeToParcel(parcel, 0);
            parcel.writeInt(TRAILING_SENTINEL);
            parcel.setDataPosition(0);
            final CheckedItemsState explicit =
                    CheckedItemsState.readFromParcel(
                            parcel, CheckedItemsState.class.getClassLoader());
            assertRestoredState(explicit, new long[] {2L, 5L}, true);
            assertThat(parcel.readInt()).isEqualTo(TRAILING_SENTINEL);

            parcel.setDataPosition(0);
            final CheckedItemsState nullLoader = CheckedItemsState.readFromParcel(parcel, null);
            assertRestoredState(nullLoader, new long[] {2L, 5L}, true);
            assertThat(parcel.readInt()).isEqualTo(TRAILING_SENTINEL);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void superStateWireFormatCoversEmptyStableLayoutPlainLayoutAndValueKinds() {
        final StableLayoutManagerState stableState =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        LAYOUT_OFFSET,
                        LAYOUT_START,
                        new UpdateTarget(LAYOUT_START, ANCHOR_ID),
                        new UpdateTarget(1, SELECTION_ID),
                        null,
                        View.NO_ID);
        final LayoutManagerState<Object> plainLayoutState =
                new LayoutManagerState<>(
                        View.BaseSavedState.EMPTY_STATE, LAYOUT_OFFSET, LAYOUT_START);
        final Bundle customBundle = new Bundle();
        customBundle.putString("origin", "custom-super");
        customBundle.putInt("page", 4);
        final CustomLayoutManagerState customSubclassState =
                new CustomLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE, LAYOUT_OFFSET, LAYOUT_START, 73);
        final CheckedIds checked = CheckedIds.capture(setOf(SELECTION_ID, 15L));

        assertEncodedSuperKind(View.BaseSavedState.EMPTY_STATE, CheckedItemsState.SUPER_EMPTY);
        assertEncodedSuperKind(null, CheckedItemsState.SUPER_EMPTY);
        assertEncodedSuperKind(stableState, CheckedItemsState.SUPER_STABLE_LAYOUT);
        assertEncodedSuperKind(plainLayoutState, CheckedItemsState.SUPER_LAYOUT);
        assertEncodedSuperKind(customBundle, CheckedItemsState.SUPER_VALUE);
        assertEncodedSuperKind(customSubclassState, CheckedItemsState.SUPER_VALUE);

        final CheckedItemsState plainSaved = new CheckedItemsState(plainLayoutState, checked);
        verifySuperStateRoundTrip(
                plainSaved,
                new long[] {SELECTION_ID, 15L},
                restored -> {
                    assertThat(restored.getSuperState().getClass())
                            .isEqualTo(LayoutManagerState.class);
                    final LayoutManagerState<?> layout =
                            (LayoutManagerState<?>) restored.getSuperState();
                    assertThat(layout.getOffset()).isEqualTo(LAYOUT_OFFSET);
                    assertThat(layout.getStartCellPosition()).isEqualTo(LAYOUT_START);
                });

        final CheckedItemsState bundleSaved = new CheckedItemsState(customBundle, checked);
        verifySuperStateRoundTrip(
                bundleSaved,
                new long[] {SELECTION_ID, 15L},
                restored -> {
                    assertThat(restored.getSuperState()).isInstanceOf(Bundle.class);
                    final Bundle restoredBundle = (Bundle) restored.getSuperState();
                    assertThat(restoredBundle.getString("origin")).isEqualTo("custom-super");
                    assertThat(restoredBundle.getInt("page")).isEqualTo(4);
                });

        final CheckedItemsState subclassSaved = new CheckedItemsState(customSubclassState, checked);
        verifySuperStateRoundTrip(
                subclassSaved,
                new long[] {SELECTION_ID, 15L},
                restored -> {
                    assertThat(restored.getSuperState().getClass())
                            .isEqualTo(CustomLayoutManagerState.class);
                    final CustomLayoutManagerState subclass =
                            (CustomLayoutManagerState) restored.getSuperState();
                    assertThat(subclass.getOffset()).isEqualTo(LAYOUT_OFFSET);
                    assertThat(subclass.getStartCellPosition()).isEqualTo(LAYOUT_START);
                    assertThat(subclass.tag()).isEqualTo(73);
                });
    }

    @Test
    public void superValueNullAndNonParcelableNormalizeToEmptyState() {
        final Parcel nullValueParcel = Parcel.obtain();
        try {
            nullValueParcel.writeInt(CheckedItemsState.SUPER_VALUE);
            nullValueParcel.writeValue(null);
            CheckedIds.capture(setOf(7L, 9L)).writeTo(nullValueParcel);
            nullValueParcel.writeInt(TRAILING_SENTINEL);

            nullValueParcel.setDataPosition(0);
            final CheckedItemsState explicit =
                    CheckedItemsState.readFromParcel(
                            nullValueParcel, CheckedItemsState.class.getClassLoader());
            assertThat(explicit.getSuperState()).isSameAs(View.BaseSavedState.EMPTY_STATE);
            assertThat(explicit.ids()).containsExactly(7L, 9L);
            assertThat(nullValueParcel.readInt()).isEqualTo(TRAILING_SENTINEL);

            nullValueParcel.setDataPosition(0);
            final CheckedItemsState nullLoader =
                    CheckedItemsState.readFromParcel(nullValueParcel, null);
            assertThat(nullLoader.getSuperState()).isSameAs(View.BaseSavedState.EMPTY_STATE);
            assertThat(nullLoader.ids()).containsExactly(7L, 9L);
            assertThat(nullValueParcel.readInt()).isEqualTo(TRAILING_SENTINEL);
        } finally {
            nullValueParcel.recycle();
        }

        final Parcel nonParcelableParcel = Parcel.obtain();
        try {
            nonParcelableParcel.writeInt(CheckedItemsState.SUPER_VALUE);
            nonParcelableParcel.writeValue("not-a-parcelable");
            CheckedIds.EXTERNAL.writeTo(nonParcelableParcel);
            nonParcelableParcel.writeInt(TRAILING_SENTINEL);

            nonParcelableParcel.setDataPosition(0);
            final CheckedItemsState restored =
                    CheckedItemsState.CREATOR.createFromParcel(nonParcelableParcel);
            assertThat(restored.getSuperState()).isSameAs(View.BaseSavedState.EMPTY_STATE);
            assertThat(restored.ids()).isNull();
            assertThat(nonParcelableParcel.readInt()).isEqualTo(TRAILING_SENTINEL);
        } finally {
            nonParcelableParcel.recycle();
        }
    }

    @Test
    public void unknownSuperStateKindThrowsBadParcelableException() {
        for (final int invalidKind : new int[] {-1, 99}) {
            final Parcel parcel = Parcel.obtain();
            try {
                parcel.writeInt(invalidKind);
                CheckedIds.EXTERNAL.writeTo(parcel);

                parcel.setDataPosition(0);
                assertThatThrownBy(() ->
                                CheckedItemsState.readFromParcel(
                                        parcel, CheckedItemsState.class.getClassLoader()))
                        .isInstanceOf(BadParcelableException.class)
                        .hasMessageContaining(String.valueOf(invalidKind));

                parcel.setDataPosition(0);
                assertThatThrownBy(() -> CheckedItemsState.CREATOR.createFromParcel(parcel))
                        .isInstanceOf(BadParcelableException.class)
                        .hasMessageContaining(String.valueOf(invalidKind));
            } finally {
                parcel.recycle();
            }
        }
    }

    private interface StateAssertion {
        void verify(CheckedItemsState state);
    }

    private static void assertEncodedSuperKind(
            final Parcelable superState, final int expectedKind) {
        final Parcel parcel = Parcel.obtain();
        try {
            CheckedItemsState.writeSuperState(parcel, superState, 0);
            parcel.setDataPosition(0);
            assertThat(parcel.readInt()).isEqualTo(expectedKind);
        } finally {
            parcel.recycle();
        }
    }

    private static void verifySuperStateRoundTrip(
            final CheckedItemsState saved,
            final long[] expectedIds,
            final StateAssertion assertion) {
        final Parcel parcel = Parcel.obtain();
        try {
            saved.writeToParcel(parcel, 0);
            parcel.writeInt(TRAILING_SENTINEL);

            parcel.setDataPosition(0);
            final CheckedItemsState explicit =
                    CheckedItemsState.CREATOR.createFromParcel(
                            parcel, CheckedItemsState.class.getClassLoader());
            assertThat(explicit.ids()).isEqualTo(expectedIds);
            assertion.verify(explicit);
            assertThat(parcel.readInt()).isEqualTo(TRAILING_SENTINEL);

            parcel.setDataPosition(0);
            final CheckedItemsState nullLoader =
                    CheckedItemsState.CREATOR.createFromParcel(parcel, null);
            assertThat(nullLoader.ids()).isEqualTo(expectedIds);
            assertion.verify(nullLoader);
            assertThat(parcel.readInt()).isEqualTo(TRAILING_SENTINEL);

            parcel.setDataPosition(0);
            final CheckedItemsState singleArg = CheckedItemsState.CREATOR.createFromParcel(parcel);
            assertThat(singleArg.ids()).isEqualTo(expectedIds);
            assertion.verify(singleArg);
            assertThat(parcel.readInt()).isEqualTo(TRAILING_SENTINEL);
        } finally {
            parcel.recycle();
        }
    }

    private static void verifyWireFormat(
            final Parcelable superState,
            final CheckedIds ids,
            final long[] expectedIds,
            final boolean expectStableSuper) {
        final Parcel parcel = Parcel.obtain();
        try {
            CheckedItemsState.writeSuperState(parcel, superState, 0);
            ids.writeTo(parcel);
            assertThat(parcel.dataSize()).isLessThan(MAX_STATE_PARCEL_BYTES);
            parcel.writeInt(TRAILING_SENTINEL);

            parcel.setDataPosition(0);
            final CheckedItemsState explicit =
                    CheckedItemsState.readFromParcel(
                            parcel, CheckedItemsState.class.getClassLoader());
            assertRestoredState(explicit, expectedIds, expectStableSuper);
            assertThat(parcel.readInt()).isEqualTo(TRAILING_SENTINEL);

            parcel.setDataPosition(0);
            final CheckedItemsState nullLoader = CheckedItemsState.readFromParcel(parcel, null);
            assertRestoredState(nullLoader, expectedIds, expectStableSuper);
            assertThat(parcel.readInt()).isEqualTo(TRAILING_SENTINEL);
        } finally {
            parcel.recycle();
        }
    }

    private static void assertRestoredState(
            final CheckedItemsState restored,
            final long[] expectedIds,
            final boolean expectStableSuper) {
        if (expectedIds == null) {
            assertThat(restored.ids()).isNull();
        } else {
            assertThat(restored.ids()).isEqualTo(expectedIds);
        }
        if (expectStableSuper) {
            assertThat(restored.getSuperState()).isInstanceOf(StableLayoutManagerState.class);
            final StableLayoutManagerState layout =
                    (StableLayoutManagerState) restored.getSuperState();
            assertThat(layout.getOffset()).isEqualTo(LAYOUT_OFFSET);
            assertThat(layout.getStartCellPosition()).isEqualTo(LAYOUT_START);
            assertThat(layout.anchor().getId()).isEqualTo(ANCHOR_ID);
            assertThat(layout.selection().getId()).isEqualTo(SELECTION_ID);
        }
    }

    private static Set<Long> setOf(final long... ids) {
        final Set<Long> set = new LinkedHashSet<>(ids.length);
        for (final long id : ids) set.add(id);
        return set;
    }

    private static Set<Long> sparseIds(final int count, final int step) {
        final Set<Long> ids = new LinkedHashSet<>(count);
        for (int index = 0; index < count; index++) {
            ids.add(1L + (long) index * step);
        }
        return ids;
    }

    private static Set<Long> consecutiveAscending(final long start, final int count) {
        final Set<Long> ids = new LinkedHashSet<>(count);
        for (int index = 0; index < count; index++) {
            ids.add(start + index);
        }
        return ids;
    }

    private static Set<Long> consecutiveDescending(final long start, final int count) {
        final Set<Long> ids = new LinkedHashSet<>(count);
        for (int index = 0; index < count; index++) {
            ids.add(start - index);
        }
        return ids;
    }

    private static long[] orderedIds(final Set<Long> ids) {
        final long[] keys = new long[ids.size()];
        int index = 0;
        for (final long id : ids) keys[index++] = id;
        return keys;
    }

    private static long[] expand(final long... runs) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeLongArray(null);
            parcel.writeLongArray(runs);
            parcel.setDataPosition(0);
            return CheckedIds.readFrom(parcel).ids();
        } finally {
            parcel.recycle();
        }
    }

    private static CheckedIds roundTrip(final Set<Long> ids, final int maxBytes) {
        final Parcel parcel = Parcel.obtain();
        try {
            CheckedIds.capture(ids).writeTo(parcel);
            assertThat(parcel.dataSize()).isLessThanOrEqualTo(maxBytes);
            parcel.setDataPosition(0);
            return CheckedIds.readFrom(parcel);
        } finally {
            parcel.recycle();
        }
    }

    public static final class CustomLayoutManagerState extends LayoutManagerState<Object> {
        private final int mTag;

        CustomLayoutManagerState(
                final Parcelable superState,
                final int offset,
                final int startOffset,
                final int tag) {
            super(superState, offset, startOffset);
            mTag = tag;
        }

        private CustomLayoutManagerState(final Parcel in) {
            super(in);
            mTag = in.readInt();
        }

        int tag() {
            return mTag;
        }

        @Override
        public void writeToParcel(final Parcel out, final int flags) {
            super.writeToParcel(out, flags);
            out.writeInt(mTag);
        }

        public static final Parcelable.Creator<CustomLayoutManagerState> CREATOR =
                new Parcelable.Creator<CustomLayoutManagerState>() {
                    @Override
                    public CustomLayoutManagerState createFromParcel(final Parcel in) {
                        return new CustomLayoutManagerState(in);
                    }

                    @Override
                    public CustomLayoutManagerState[] newArray(final int size) {
                        return new CustomLayoutManagerState[size];
                    }
                };
    }
}
