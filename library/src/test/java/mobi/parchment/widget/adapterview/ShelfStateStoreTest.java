// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.os.Bundle;
import android.os.Parcel;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.Arrays;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
public final class ShelfStateStoreTest {
    private static final int SIZE = 192;
    private static final int TILE = 64;
    private final Cards mCards = new Cards();
    private final ShelfStateStore mStore = new ShelfStateStore();
    private FrameLayout mScreen;

    @Before
    public void openScreen() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mScreen = new FrameLayout(activity);
        activity.setContentView(mScreen);
    }

    @Test
    public void repeatedBindKeepsTheLiveRowAndAFreshKeyGetsTheInitialViewport() {
        final ListView<Cards> holder = newShelf();
        attach(holder);
        mStore.bind(10, holder, mCards);
        size(holder);
        move(holder, 5, 17);
        final View current = holder.getSelectedView();
        mStore.bind(10, holder, mCards);
        size(holder);
        assertSame(current, holder.getSelectedView());
        final ListView<Cards> fresh = newShelf();
        attach(fresh);
        mStore.bind(20, fresh, mCards);
        size(fresh);
        mStore.bind(30, holder, mCards);
        size(holder);
        assertEquals(fresh.getFirstVisiblePosition(), holder.getFirstVisiblePosition());
        assertEquals(fresh.getSelectedItemPosition(), holder.getSelectedItemPosition());
        assertEquals(fresh.getChildAt(0).getLeft(), holder.getChildAt(0).getLeft());
    }

    @Test
    @Config(sdk = {24, 33, 36})
    public void parcelRestoresLiveAndOffscreenStatesUnderSignedKeysWithOverlappingCardIds() {
        final ListView<Cards> holder = newShelf();
        attach(holder);
        mStore.bind(Long.MIN_VALUE, holder, mCards);
        size(holder);
        move(holder, 4, 13);
        final Snapshot first = new Snapshot(holder);
        mStore.bind(Long.MAX_VALUE, holder, mCards);
        size(holder);
        move(holder, 10, 29);
        final Snapshot second = new Snapshot(holder);
        final Bundle parcelled = roundTrip(mStore.saveState());
        parcelled.setClassLoader(null);
        mScreen.removeView(holder);
        final ShelfStateStore restored = new ShelfStateStore();
        restored.restoreState(parcelled);
        assertNull(parcelled.getClassLoader());
        final ListView<Cards> next = newShelf();
        attach(next);
        final Cards inserted = new Cards();
        inserted.mStart--;
        inserted.mCount++;
        restored.bind(Long.MAX_VALUE, next, inserted);
        size(next);
        second.check(next);
        restored.bind(Long.MIN_VALUE, next, inserted);
        size(next);
        first.check(next);
    }

    @Test
    public void aParcelRestoresTheFocusedShelfAndItsOwnCopyOfARepeatedButtonId() {
        final View outside = new View(mScreen.getContext());
        outside.setFocusableInTouchMode(true);
        mScreen.addView(outside, new FrameLayout.LayoutParams(8, 8));
        assertTrue(outside.requestFocus());
        final ButtonCards cards = new ButtonCards();
        final ListView<Cards> first = focusedShelf(mStore, Long.MIN_VALUE, cards);
        final ListView<Cards> second = focusedShelf(mStore, Long.MAX_VALUE, cards);
        move(first, 4, 13);
        move(second, 9, 25);
        assertTrue(buttonAt(second, 9).requestFocus());
        assertTrue(buttonAt(first, 4).requestFocus());
        assertTrue(outside.requestFocus());
        final Bundle saved = roundTrip(mStore.saveState());
        mScreen.removeView(first);
        mScreen.removeView(second);

        final ShelfStateStore restored = new ShelfStateStore();
        restored.restoreState(saved);
        final ListView<Cards> nextSecond = focusedShelf(restored, Long.MAX_VALUE, cards);
        final ListView<Cards> nextFirst = focusedShelf(restored, Long.MIN_VALUE, cards);
        assertFalse(restored.ownsFocus(nextSecond));
        assertTrue(restored.ownsFocus(nextFirst));
        assertSame(outside, mScreen.findFocus());
        assertTrue(nextFirst.requestFocus(View.FOCUS_DOWN));
        assertSame(buttonAt(nextFirst, 4), mScreen.findFocus());
        assertTrue(nextSecond.requestFocus(View.FOCUS_DOWN));
        assertSame(buttonAt(nextSecond, 9), mScreen.findFocus());
        assertFalse(restored.ownsFocus(nextFirst));
        assertTrue(restored.ownsFocus(nextSecond));
    }

    private ListView<Cards> focusedShelf(
            final ShelfStateStore store, final long key, final Cards cards) {
        final ListView<Cards> shelf = newShelf();
        shelf.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        attach(shelf);
        store.bind(key, shelf, cards);
        size(shelf);
        return shelf;
    }

    private static View buttonAt(final ListView<Cards> shelf, final int position) {
        final AbstractAdapterView<?, ?> host = shelf;
        return host.sceneLayout().getViewForPosition(position).findViewById(ButtonCards.SECONDARY);
    }

    @Test
    public void aFocusPositionWithoutAnIdDoesNotSignalAPendingSelection() {
        final StableLayoutManagerState state =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        0,
                        0,
                        null,
                        new UpdateTarget(0, 0L),
                        new UpdateTarget(Integer.MAX_VALUE, null),
                        View.NO_ID);
        final ShelfStateSnapshot snapshot = new ShelfStateSnapshot(1);
        snapshot.put(0, 1L, state);
        final Bundle bundle = roundTrip(snapshot.toBundle(null));
        final StableLayoutManagerState restored = ShelfStateSnapshot.fromBundle(bundle).stateAt(0);
        assertFalse(restored.alignsSelection());
        assertState(state, restored);
    }

    @Test
    @Config(sdk = {24, 33, 36})
    public void aPositionalSelectionSavedDuringRefreshKeepsTheFocusedButtonWhenDataArrives() {
        final Cards cards = new ButtonCards();
        cards.mStable = false;
        final ListView<Cards> shelf = snappingShelf();
        mStore.bind(-1, shelf, cards);
        size(shelf);
        shelf.setSelection(12);
        size(shelf);
        assertTrue(buttonAt(shelf, 12).requestFocus());
        assertSame(buttonAt(shelf, 12), mScreen.findFocus());
        cards.notifyDataSetChanged();
        shelf.setSelection(13);
        final Bundle saved = roundTrip(mStore.saveState());
        mScreen.removeView(shelf);

        final ShelfStateStore restored = new ShelfStateStore();
        restored.restoreState(saved);
        final Cards waiting = new ButtonCards();
        waiting.mStable = false;
        waiting.mCount = 0;
        final ListView<Cards> next = snappingShelf();
        restored.bind(-1, next, waiting);
        size(next);
        assertEquals(0, next.getChildCount());
        waiting.mStart = cards.mStart - 1;
        waiting.mCount = cards.mCount + 1;
        waiting.notifyDataSetChanged();
        size(next);
        assertEquals(13, next.getSelectedItemPosition());
        final View selected = next.getSelectedView();
        assertNotNull(selected);
        assertEquals(60, selected.getLeft());
        assertTrue(restored.ownsFocus(next));
        assertSame(buttonAt(next, 12), mScreen.findFocus());
    }

    @Test
    @Config(sdk = {24, 33, 36})
    public void aSelectionSavedBeforeFirstLayoutSnapsWhenThePrependedCardsArrive() {
        mCards.mStart = Long.MAX_VALUE - 11;
        final ListView<Cards> shelf = snappingShelf();
        mStore.bind(Long.MIN_VALUE, shelf, mCards);
        shelf.setSelection(12);
        assertEquals(0, shelf.getChildCount());
        final Bundle saved = roundTrip(mStore.saveState());
        mScreen.removeView(shelf);

        final ShelfStateStore restored = new ShelfStateStore();
        restored.restoreState(saved);
        final Cards waiting = new Cards();
        waiting.mCount = 0;
        final ListView<Cards> next = snappingShelf();
        restored.bind(Long.MIN_VALUE, next, waiting);
        size(next);
        assertEquals(0, next.getChildCount());
        waiting.mStart = mCards.mStart - 1;
        waiting.mCount = mCards.mCount + 1;
        waiting.notifyDataSetChanged();
        size(next);
        assertEquals(13, next.getSelectedItemPosition());
        assertEquals(Long.MIN_VALUE, next.getSelectedItemId());
        final View selected = next.getSelectedView();
        assertNotNull(selected);
        assertEquals(Long.MIN_VALUE, selected.getTag());
        assertEquals(60, selected.getLeft());
    }

    @Test
    @Config(sdk = {24, 33, 36})
    public void aSelectionSavedDuringRefreshKeepsTheFocusedButtonOnTheNeighborAfterAPrepend() {
        final Cards cards = new ButtonCards();
        cards.mStart = -14;
        final ListView<Cards> shelf = snappingShelf();
        mStore.bind(-1, shelf, cards);
        size(shelf);
        shelf.setSelection(12);
        size(shelf);
        assertTrue(buttonAt(shelf, 12).requestFocus());
        assertSame(buttonAt(shelf, 12), mScreen.findFocus());
        cards.notifyDataSetChanged();
        shelf.setSelection(13);
        final Bundle saved = roundTrip(mStore.saveState());
        mScreen.removeView(shelf);

        final ShelfStateStore restored = new ShelfStateStore();
        restored.restoreState(saved);
        final Cards inserted = new ButtonCards();
        inserted.mStart = cards.mStart - 1;
        inserted.mCount = cards.mCount + 1;
        final ListView<Cards> next = snappingShelf();
        restored.bind(-1, next, inserted);
        size(next);
        assertEquals(14, next.getSelectedItemPosition());
        assertEquals(-1L, next.getSelectedItemId());
        final View selected = next.getSelectedView();
        assertNotNull(selected);
        assertEquals(60, selected.getLeft());
        assertTrue(restored.ownsFocus(next));
        assertSame(buttonAt(next, 13), mScreen.findFocus());
    }

    private ListView<Cards> snappingShelf() {
        final View inflated =
                View.inflate(mScreen.getContext(), R.layout.reveal_selecting_horizontal, null);
        @SuppressWarnings("unchecked") // Each snapping shelf is populated only with Cards.
        final ListView<Cards> shelf = (ListView<Cards>) inflated;
        shelf.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        attach(shelf);
        return shelf;
    }

    @Test
    public void anEmptyRestoredShelfCanBeSavedAndRestoredAgainBeforeItsCardsArrive() {
        final ListView<Cards> holder = newShelf();
        attach(holder);
        mStore.bind(7, holder, mCards);
        size(holder);
        move(holder, 5, 19);
        final Snapshot first = new Snapshot(holder);
        final ShelfStateStore empty = new ShelfStateStore();
        empty.restoreState(roundTrip(mStore.saveState()));
        final Cards waiting = new Cards();
        waiting.mCount = 0;
        final ListView<Cards> pending = newShelf();
        attach(pending);
        empty.bind(7, pending, waiting);
        size(pending);
        final ShelfStateStore finalStore = new ShelfStateStore();
        finalStore.restoreState(roundTrip(empty.saveState()));
        final ListView<Cards> next = newShelf();
        attach(next);
        finalStore.bind(7, next, waiting);
        size(next);
        waiting.mCount = 20;
        waiting.notifyDataSetChanged();
        size(next);
        first.check(next);
    }

    @Test
    public void aSavedSnapshotSurvivesLaterScrollingAndMayRestoreTwoIndependentStores() {
        final ListView<Cards> holder = newShelf();
        attach(holder);
        mStore.bind(-11, holder, mCards);
        size(holder);
        move(holder, 5, 15);
        final Snapshot expected = new Snapshot(holder);
        final Bundle saved = mStore.saveState();
        move(holder, 10, 23);
        for (int i = 0; i < 2; i++) {
            final ShelfStateStore restored = new ShelfStateStore();
            restored.restoreState(saved);
            final ListView<Cards> next = newShelf();
            attach(next);
            restored.bind(-11, next, mCards);
            size(next);
            expected.check(next);
            move(next, 8, 9);
            mScreen.removeView(next);
        }
    }

    @Test
    public void aSnapshotRestoredAfterBindingReplacesAnAlreadyDrawnViewport() {
        final ListView<Cards> source = newShelf();
        attach(source);
        mStore.bind(17, source, mCards);
        size(source);
        move(source, 6, 11);
        final Snapshot expected = new Snapshot(source);
        final ShelfStateStore restored = new ShelfStateStore();
        final ListView<Cards> target = newShelf();
        attach(target);
        restored.bind(17, target, mCards);
        size(target);
        move(target, 10, 27);
        restored.restoreState(roundTrip(mStore.saveState()));
        size(target);
        expected.check(target);
    }

    @Test
    public void replacingTheAdapterForTheSameShelfResolvesItsOldCardsInTheNewAdapter() {
        final ListView<Cards> holder = newShelf();
        attach(holder);
        mStore.bind(24, holder, mCards);
        size(holder);
        move(holder, 8, 21);
        final Snapshot expected = new Snapshot(holder);
        final Cards inserted = new Cards();
        inserted.mStart -= 2;
        inserted.mCount += 2;
        mStore.bind(24, holder, inserted);
        size(holder);
        expected.check(holder);
    }

    @Test
    @Config(sdk = {24, 33, 36})
    public void malformedOrMissingSavedStatePreservesBothDrawnAndOffscreenShelves() {
        final View outside = new View(mScreen.getContext());
        outside.setFocusableInTouchMode(true);
        mScreen.addView(outside, new FrameLayout.LayoutParams(8, 8));
        assertTrue(outside.requestFocus());
        final Cards cards = new ButtonCards();
        final ListView<Cards> holder = newShelf();
        holder.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        attach(holder);
        mStore.bind(1, holder, cards);
        size(holder);
        move(holder, 4, 13);
        final Snapshot first = new Snapshot(holder);
        mStore.bind(2, holder, cards);
        size(holder);
        move(holder, 10, 25);
        final Snapshot second = new Snapshot(holder);
        assertTrue(buttonAt(holder, 10).requestFocus());
        assertTrue(outside.requestFocus());
        assertTrue(mStore.ownsFocus(holder));
        final Bundle saved = mStore.saveState();
        // A partial restore of even the first record would move the offscreen shelf.
        saved.getIntArray("fields")[0] = 47;
        saved.putInt("focus", 0);
        final Bundle wrongCount = new Bundle(saved);
        wrongCount.putLongArray("keys", new long[] {1});
        final Bundle wrongValues = new Bundle(saved);
        wrongValues.putString("fields", "wrong type");
        final Bundle truncated = new Bundle(saved);
        final int[] fields = saved.getIntArray("fields");
        truncated.putIntArray("fields", Arrays.copyOf(fields, fields.length - 1));
        final Bundle missingIds = new Bundle(saved);
        missingIds.remove("ids");
        final Bundle truncatedIds = new Bundle(saved);
        final long[] ids = saved.getLongArray("ids");
        truncatedIds.putLongArray("ids", Arrays.copyOf(ids, ids.length - 1));
        final Bundle duplicateKeys = new Bundle(saved);
        duplicateKeys.putLongArray("keys", new long[] {1, 1});
        final Bundle unorderedKeys = new Bundle(saved);
        unorderedKeys.putLongArray("keys", new long[] {2, 1});
        final Bundle wrongKeys = new Bundle(saved);
        wrongKeys.putStringArray("keys", new String[] {"1", "2"});
        final Bundle wrongFocus = new Bundle(saved);
        wrongFocus.putString("focus", "not an ordinal");
        final Bundle outsideFocus = new Bundle(saved);
        outsideFocus.putInt("focus", 2);
        final Bundle unknownVersion = new Bundle(saved);
        unknownVersion.putInt("version", 2);
        final Bundle badFlags = new Bundle(saved);
        final int[] unknownFlag = fields.clone();
        unknownFlag[unknownFlag.length - 4] = 8;
        badFlags.putIntArray("fields", unknownFlag);
        final Bundle missingTargetWithId = new Bundle(saved);
        final int[] absentFocus = fields.clone();
        absentFocus[absentFocus.length - 4] = 4;
        absentFocus[absentFocus.length - 1] = -1;
        missingTargetWithId.putIntArray("fields", absentFocus);
        final Bundle invalidPosition = new Bundle(saved);
        final int[] negativePosition = fields.clone();
        negativePosition[negativePosition.length - 1] = -2;
        invalidPosition.putIntArray("fields", negativePosition);
        for (final Bundle malformed :
                new Bundle[] {
                    null,
                    wrongCount,
                    wrongValues,
                    truncated,
                    missingIds,
                    truncatedIds,
                    duplicateKeys,
                    unorderedKeys,
                    wrongKeys,
                    wrongFocus,
                    outsideFocus,
                    unknownVersion,
                    badFlags,
                    missingTargetWithId,
                    invalidPosition
                }) {
            mStore.restoreState(malformed == null ? null : roundTrip(malformed));
            assertTrue(mStore.ownsFocus(holder));
            size(holder);
            second.check(holder);
            mStore.bind(1, holder, cards);
            size(holder);
            first.check(holder);
            mStore.bind(2, holder, cards);
            size(holder);
        }
    }

    @Test
    public void changingStoresOnOneHolderKeepsTheirMatchingKeysIndependent() {
        final ListView<Cards> holder = newShelf();
        attach(holder);
        mStore.bind(15, holder, mCards);
        size(holder);
        move(holder, 5, 12);
        final Snapshot first = new Snapshot(holder);
        final ShelfStateStore other = new ShelfStateStore();
        other.bind(15, holder, mCards);
        size(holder);
        move(holder, 11, 27);
        final Snapshot second = new Snapshot(holder);
        mStore.bind(15, holder, mCards);
        size(holder);
        first.check(holder);
        other.bind(15, holder, mCards);
        size(holder);
        second.check(holder);
    }

    @Test
    public void laterAttachmentWinsEvenWhenThePreviousHolderDetachesAfterTheNewOwner() {
        final ListView<Cards> old = newShelf();
        attach(old);
        mStore.bind(4, old, mCards);
        size(old);
        move(old, 4, 13);
        final ListView<Cards> replacement = newShelf();
        mStore.bind(4, replacement, mCards);
        attach(replacement);
        size(replacement);
        move(replacement, 12, 23);
        final Snapshot latest = new Snapshot(replacement);
        mScreen.removeView(replacement);
        mScreen.removeView(old);
        final ListView<Cards> next = newShelf();
        attach(next);
        mStore.bind(4, next, mCards);
        size(next);
        latest.check(next);
    }

    @Test
    public void merelyBindingAndMeasuringADuplicateCannotSupersedeItsLiveShelf() {
        final ListView<Cards> visible = newShelf();
        attach(visible);
        mStore.bind(5, visible, mCards);
        size(visible);
        final ListView<Cards> prefetched = newShelf();
        mStore.bind(5, prefetched, mCards);
        final int exact = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        prefetched.measure(exact, exact);
        move(visible, 11, 25);
        final Snapshot latest = new Snapshot(visible);
        final ShelfStateStore restored = new ShelfStateStore();
        restored.restoreState(roundTrip(mStore.saveState()));
        final ListView<Cards> next = newShelf();
        attach(next);
        restored.bind(5, next, mCards);
        size(next);
        latest.check(next);
        mScreen.removeView(visible);
        attach(prefetched);
        size(prefetched);
        latest.check(prefetched);
    }

    @Test
    public void aPreparedShelfRestoresItsLeadingStableCardAfterADetachedPrepend() {
        final ListView<Cards> visible = newShelf();
        attach(visible);
        mStore.bind(7, visible, mCards);
        size(visible);
        move(visible, 8, 21);
        final Snapshot expected = new Snapshot(visible);
        mScreen.removeView(visible);
        final ListView<Cards> prepared = newShelf();
        mStore.bind(7, prepared, mCards);
        size(prepared);
        mCards.mStart--;
        mCards.mCount++;
        mCards.notifyDataSetChanged();
        attach(prepared);
        size(prepared);
        expected.check(prepared);
    }

    @Test
    public void attachingAFreshPreparedShelfKeepsTheRowsMeasuredByTheOuterList() {
        final ListView<Cards> prepared = newShelf();
        mStore.bind(17, prepared, mCards);
        size(prepared);
        final View first = prepared.getChildAt(0);
        assertNotNull(first);
        attach(prepared);
        assertSame(first, prepared.getChildAt(0));
    }

    @Test
    public void detachedPrefetchCreatesNoSavedHistoryUntilAShelfIsVisited() {
        final ListView<Cards> prefetched = newShelf();
        for (int key = 0; key < 8; key++) {
            mStore.bind(key, prefetched, mCards);
            size(prefetched);
        }
        assertArrayEquals(new long[0], roundTrip(mStore.saveState()).getLongArray("keys"));
        attach(prefetched);
        size(prefetched);
        assertArrayEquals(new long[] {7}, roundTrip(mStore.saveState()).getLongArray("keys"));
        mStore.forget(7);
        assertArrayEquals(new long[0], roundTrip(mStore.saveState()).getLongArray("keys"));
    }

    @Test
    public void forgottenLiveAndPrefetchedHoldersCannotResurrectAKeyOrDiscardOtherShelves() {
        final ListView<Cards> holder = newShelf();
        attach(holder);
        mStore.bind(1, holder, mCards);
        size(holder);
        move(holder, 5, 17);
        final Snapshot retained = new Snapshot(holder);
        mStore.bind(0, holder, mCards);
        size(holder);
        move(holder, 7, 7);
        final ListView<Cards> prefetched = newShelf();
        mStore.bind(0, prefetched, mCards);
        mStore.forget(0);
        mScreen.removeView(holder);
        attach(prefetched);
        size(prefetched);
        mScreen.removeView(prefetched);
        final ShelfStateStore restored = new ShelfStateStore();
        restored.restoreState(roundTrip(mStore.saveState()));
        final ListView<Cards> next = newShelf();
        attach(next);
        restored.bind(0, next, mCards);
        size(next);
        assertEquals(0, next.getFirstVisiblePosition());
        assertEquals(0, next.getChildAt(0).getLeft());
        restored.bind(1, next, mCards);
        size(next);
        retained.check(next);
    }

    @Test
    @Config(sdk = {24, 33, 36})
    public void aPrimitiveSnapshotPreservesEveryTargetFormAndOwnsItsDecodedValues() {
        final ListView<Cards> shelf = newShelf();
        attach(shelf);
        mCards.mCount = 0;
        final AbstractAdapterView<?, ?> host = shelf;
        final StableLayoutManagerState a =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        Integer.MIN_VALUE,
                        13,
                        new UpdateTarget(0, Long.MIN_VALUE),
                        new UpdateTarget(8, null),
                        new UpdateTarget(Integer.MAX_VALUE, Long.MAX_VALUE),
                        Integer.MAX_VALUE);
        final StableLayoutManagerState b =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        Integer.MAX_VALUE,
                        0,
                        null,
                        new UpdateTarget(0, -1L),
                        new UpdateTarget(4, 0L),
                        View.NO_ID);
        mStore.bind(-1, shelf, mCards);
        host.restoreShelfState(a, false);
        mStore.bind(0, shelf, mCards);
        host.restoreShelfState(b, false);

        final Bundle saved = roundTrip(mStore.saveState());
        saved.setClassLoader(null);
        final long[] keys = saved.getLongArray("keys");
        final int[] fields = saved.getIntArray("fields");
        final long[] ids = saved.getLongArray("ids");
        final int[] originalFields = fields.clone();
        final long[] originalIds = ids.clone();
        final ShelfStateStore restored = new ShelfStateStore();
        restored.restoreState(saved);
        assertNull(saved.getClassLoader());
        assertArrayEquals(new long[] {-1, 0}, keys);
        assertArrayEquals(originalFields, fields);
        assertArrayEquals(originalIds, ids);
        Arrays.fill(keys, 71);
        Arrays.fill(fields, 71);
        Arrays.fill(ids, 71);
        final ListView<Cards> next = newShelf();
        attach(next);
        final AbstractAdapterView<?, ?> nextHost = next;
        restored.bind(-1, next, mCards);
        assertState(a, nextHost.sceneLayout().mState.captureShelfState());
        restored.bind(0, next, mCards);
        assertState(b, nextHost.sceneLayout().mState.captureShelfState());
    }

    private static void assertState(
            final StableLayoutManagerState expected, final StableLayoutManagerState actual) {
        assertEquals(expected.getOffset(), actual.getOffset());
        assertEquals(expected.getStartCellPosition(), actual.getStartCellPosition());
        assertEquals(expected.descendantId(), actual.descendantId());
        assertTarget(expected.anchor(), actual.anchor());
        assertTarget(expected.selection(), actual.selection());
        assertTarget(expected.focus(), actual.focus());
    }

    private static void assertTarget(final UpdateTarget expected, final UpdateTarget actual) {
        if (expected == null) {
            assertNull(actual);
        } else {
            assertNotNull(actual);
            assertEquals(expected.getPosition(), actual.getPosition());
            assertEquals(expected.getId(), actual.getId());
        }
    }

    @Test
    public void aThousandVisitedShelvesUseBoundedParcelSpaceAndPrefetchAddsNoBytes() {
        final int count = 1000;
        final ListView<Cards> shelf = newShelf();
        final int emptyBytes = parcelBytes(mStore.saveState());
        mStore.bind(0, shelf, mCards);
        assertEquals(emptyBytes, parcelBytes(mStore.saveState()));
        for (int i = 1; i < count; i++) mStore.bind(i, shelf, mCards);
        final int prefetchedBytes = parcelBytes(mStore.saveState());
        assertEquals(emptyBytes, prefetchedBytes);
        attach(shelf);
        size(shelf);
        final int oneVisited = parcelBytes(mStore.saveState());
        for (int i = count - 2; i >= 0; i--) mStore.bind(i, shelf, mCards);
        final Bundle saved = mStore.saveState();
        assertEquals(count, saved.getLongArray("keys").length);
        final int allVisited = parcelBytes(saved);
        assertTrue(
                "Empty "
                        + emptyBytes
                        + ", prefetched "
                        + prefetchedBytes
                        + ", one visited "
                        + oneVisited
                        + ", all visited "
                        + allVisited,
                allVisited <= oneVisited + 64 * (count - 1));
    }

    private static int parcelBytes(final Bundle state) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(state);
            return parcel.dataSize();
        } finally {
            parcel.recycle();
        }
    }

    private ListView<Cards> newShelf() {
        final View inflated = View.inflate(mScreen.getContext(), R.layout.surface_list_view, null);
        return inflated.findViewById(R.id.surface_list_view);
    }

    private void attach(final ListView<Cards> shelf) {
        mScreen.addView(shelf, new FrameLayout.LayoutParams(SIZE, SIZE));
    }

    private static void size(final View shelf) {
        final int exact = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        shelf.measure(exact, exact);
        shelf.layout(0, 0, SIZE, SIZE);
    }

    private static void move(final ListView<Cards> shelf, final int position, final int travel) {
        final AbstractAdapterView<?, ?> host = shelf;
        host.onRestoreInstanceState(
                new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, -travel, position - 1));
        size(shelf);
        shelf.setSelection(position);
        size(shelf);
        assertEquals(position, shelf.getSelectedItemPosition());
    }

    private static Bundle roundTrip(final Bundle state) {
        final Bundle outer = new Bundle();
        outer.putBundle("shelves", state);
        final Parcel outgoing = Parcel.obtain();
        final byte[] bytes;
        try {
            outgoing.writeBundle(outer);
            outgoing.writeInt(7011);
            assertFalse(outgoing.hasFileDescriptors());
            bytes = outgoing.marshall();
        } finally {
            outgoing.recycle();
        }
        final Parcel incoming = Parcel.obtain();
        try {
            incoming.unmarshall(bytes, 0, bytes.length);
            incoming.setDataPosition(0);
            final Bundle copied = incoming.readBundle(null);
            final Bundle saved = copied.getBundle("shelves");
            assertNotSame(state, saved);
            assertEquals(0, saved.describeContents());
            assertEquals(7011, incoming.readInt());
            return saved;
        } finally {
            incoming.recycle();
        }
    }

    private static final class Snapshot {
        private final long mSelectedId;
        private final long mAnchorId;
        private final int mOffset;

        private Snapshot(final ListView<Cards> shelf) {
            mSelectedId = shelf.getSelectedItemId();
            mAnchorId = (Long) shelf.getChildAt(0).getTag();
            mOffset = shelf.getChildAt(0).getLeft();
            assertTrue(mOffset < 0);
        }

        private void check(final ListView<Cards> shelf) {
            assertEquals(mSelectedId, shelf.getSelectedItemId());
            assertEquals(mAnchorId, shelf.getChildAt(0).getTag());
            assertEquals(mOffset, shelf.getChildAt(0).getLeft());
        }
    }

    private static final class ButtonCards extends Cards {
        static final int SECONDARY = 0x10010;

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final LinearLayout row;
            if (recycled == null) {
                row = new LinearLayout(parent.getContext());
                row.setLayoutParams(new ViewGroup.LayoutParams(TILE, TILE));
                row.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                final View primary = new View(parent.getContext());
                primary.setFocusableInTouchMode(true);
                row.addView(primary, new LinearLayout.LayoutParams(TILE / 2, TILE));
                final View secondary = new View(parent.getContext());
                secondary.setId(SECONDARY);
                secondary.setFocusableInTouchMode(true);
                row.addView(secondary, new LinearLayout.LayoutParams(TILE / 2, TILE));
            } else {
                row = (LinearLayout) recycled;
            }
            row.setTag(getItemId(position));
            return row;
        }
    }

    private static class Cards extends BaseAdapter {
        private boolean mStable = true;
        private int mCount = 20;
        private long mStart = 90;

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return mStart + position;
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View row = recycled == null ? new View(parent.getContext()) : recycled;
            row.setLayoutParams(new ViewGroup.LayoutParams(TILE, TILE));
            row.setTag(getItemId(position));
            return row;
        }
    }
}
