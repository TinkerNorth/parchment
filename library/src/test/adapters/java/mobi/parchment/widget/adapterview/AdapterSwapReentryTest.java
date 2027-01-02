// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.database.DataSetObserver;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class AdapterSwapReentryTest {
    @Test
    public void transferringAnExistingObserverReusesItsRegistration() throws Throwable {
        final DataSetObserverManager manager = new DataSetObserverManager();
        final Observer observer = new Observer();
        final ObservedRows first = new ObservedRows(1);
        final ObservedRows second = new ObservedRows(2);
        manager.registerDataSetObserver(observer);
        HotPathAllocationLawsTest.setUpThreadAllocationTracking();
        HotPathAllocationLawsTest.assertZeroBytesAllocated(
                "Observer transfer",
                () -> {
                    for (int i = 0; i < 200; i++) {
                        manager.setAdapter(first);
                        manager.setAdapter(second);
                    }
                });
        assertThat(first.mObservers).isEmpty();
        assertThat(second.mObservers).containsExactly(observer);
    }

    @Test
    public void onlyTheLatestAdapterHasTheRequestedObserversAfterEachNestedChange() {
        final ObserverReplay replay = new ObserverReplay();
        for (int step = 0; step < 100_000; step++) {
            replay.changeAndCheck(step);
        }
        assertThat(replay.mNestedChanges).isGreaterThan(100_000);
    }

    private static final class ObserverReplay {
        private final Random mRandom = new Random(19948);
        private final DataSetObserverManager mManager = new DataSetObserverManager();
        private final Observer[] mObservers = new Observer[20];
        private final Set<DataSetObserver> mWanted = new HashSet<>();
        private final ObservedRows[] mAdapters = {
            new ObservedRows(1), new ObservedRows(2), new ObservedRows(3), new ObservedRows(4), null
        };
        private Rows mActive;
        private int mRemaining;
        private int mNestedChanges;

        ObserverReplay() {
            for (int i = 0; i < mObservers.length; i++) mObservers[i] = new Observer();
            for (final ObservedRows rows : mAdapters) {
                if (rows != null) rows.mOnObserverChange = this::maybeChange;
            }
        }

        void changeAndCheck(final int step) {
            mRemaining = mRandom.nextInt(12);
            change();
            for (final Rows rows : mAdapters) {
                if (rows == null) continue;
                final Set<DataSetObserver> expected =
                        rows == mActive ? mWanted : Collections.emptySet();
                if (rows.mObservers.size() != expected.size()
                        || !rows.mObservers.containsAll(expected)) {
                    assertThat(rows.mObservers)
                            .as("step %d, adapter %d", step, rows.mCount)
                            .containsExactlyInAnyOrderElementsOf(expected);
                }
            }
        }

        private void maybeChange() {
            if (mRemaining > 0 && mRandom.nextInt(3) == 0) {
                mRemaining--;
                mNestedChanges++;
                change();
            }
        }

        private void change() {
            final Observer observer = mObservers[mRandom.nextInt(mObservers.length)];
            switch (mRandom.nextInt(3)) {
                case 0:
                    mActive = mAdapters[mRandom.nextInt(mAdapters.length)];
                    mManager.setAdapter(mActive);
                    break;
                case 1:
                    mWanted.add(observer);
                    mManager.registerDataSetObserver(observer);
                    break;
                default:
                    mWanted.remove(observer);
                    mManager.unregisterDataSetObserver(observer);
            }
        }
    }

    // Keep the model and allocation checks independent of Android's own observer dispatch.
    private static final class ObservedRows extends Rows {
        Runnable mOnObserverChange;

        ObservedRows(final int count) {
            super(count);
        }

        @Override
        public void registerDataSetObserver(final DataSetObserver observer) {
            if (mOnObserverChange != null) mOnObserverChange.run();
            if (mObservers.contains(observer)) throw new AssertionError("Duplicate registration");
            mObservers.add(observer);
            if (mOnObserverChange != null) mOnObserverChange.run();
        }

        @Override
        public void unregisterDataSetObserver(final DataSetObserver observer) {
            if (mOnObserverChange != null) mOnObserverChange.run();
            if (!mObservers.remove(observer)) throw new AssertionError("No registration");
            if (mOnObserverChange != null) mOnObserverChange.run();
        }
    }

    @Test
    public void registrationCallbacksMoveOnlyTheCurrentObservers() {
        for (final Hook hook : Hook.values()) {
            final AdapterViewManager manager = new AdapterViewManager();
            final Rows first = new Rows(3);
            final Rows middle = new Rows(4);
            final Rows last = new Rows(5);
            final Observer removed = new Observer();
            final Observer retained = new Observer();
            final Observer added = new Observer();
            manager.registerDataSetObserver(removed);
            manager.registerDataSetObserver(retained);
            manager.setAdapter(first);
            hook.arm(
                    first,
                    middle,
                    () -> {
                        if (hook == Hook.BEFORE_REGISTER || hook == Hook.AFTER_REGISTER) {
                            assertThat(manager.getAdapterCount()).isEqualTo(4);
                        }
                        manager.unregisterDataSetObserver(removed);
                        manager.registerDataSetObserver(added);
                        manager.registerDataSetObserver(retained);
                        manager.setAdapter(last);
                    });
            manager.setAdapter(middle, true);
            assertThat(manager.getAdapterCount()).as(hook.name()).isEqualTo(5);
            assertThat(first.mObservers).isEmpty();
            assertThat(middle.mObservers).isEmpty();
            assertThat(last.mObservers).containsExactlyInAnyOrder(retained, added);
            last.notifyDataSetChanged();
            assertThat(removed.mChanges).isZero();
            assertThat(retained.mChanges).isOne();
            assertThat(added.mChanges).isOne();
            manager.setAdapter(null);
            assertThat(last.mObservers).isEmpty();
        }
    }

    @Test
    public void callbacksCanChangeObserverMembershipWithoutReplacingTheAdapter() {
        final DataSetObserverManager manager = new DataSetObserverManager();
        final Rows rows = new Rows(3);
        final Observer first = new Observer();
        final Observer second = new Observer();
        manager.setAdapter(rows);
        Hook.BEFORE_REGISTER.arm(
                rows,
                rows,
                () -> {
                    manager.unregisterDataSetObserver(first);
                    manager.registerDataSetObserver(second);
                });
        manager.registerDataSetObserver(first);
        assertThat(rows.mObservers).containsExactly(second);
        Hook.BEFORE_UNREGISTER.arm(rows, rows, () -> manager.registerDataSetObserver(second));
        manager.unregisterDataSetObserver(second);
        assertThat(rows.mObservers).containsExactly(second);
        manager.setAdapter(null);
        assertThat(rows.mObservers).isEmpty();
    }

    @Test
    public void returningToTheOriginalAdapterStillInvalidatesTheOuterSwap() {
        for (final Hook hook : Hook.values()) {
            final AdapterViewManager manager = new AdapterViewManager();
            final Rows first = new Rows(3);
            final Rows middle = new Rows(4);
            final Rows last = new Rows(5);
            final Observer observer = new Observer();
            manager.registerDataSetObserver(observer);
            manager.setAdapter(first);
            hook.arm(
                    first,
                    middle,
                    () -> {
                        manager.setAdapter(last);
                        manager.setAdapter(first);
                    });
            manager.setAdapter(middle, true);
            assertThat(manager.getAdapterCount()).as(hook.name()).isEqualTo(3);
            assertThat(first.mObservers).containsExactly(observer);
            assertThat(middle.mObservers).isEmpty();
            assertThat(last.mObservers).isEmpty();
        }
    }

    @Test
    public void attachedListBindsAndRefreshesTheMostRecentAdapter() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        for (final Hook hook : Hook.values()) {
            final AbstractAdapterView<Rows, ?> list =
                    new ListView<>(activity, Orientation.vertical, SnapPosition.onScreen);
            final Rows first = new Rows(3);
            final Rows middle = new Rows(4);
            final Rows last = new Rows(5);
            list.setAdapter(first);
            activity.setContentView(list, new ViewGroup.LayoutParams(360, 480));
            layout(list);
            hook.arm(first, middle, () -> list.setAdapter(last));
            list.swapAdapter(middle, true);
            assertThat(list.getAdapter()).as(hook.name()).isSameAs(last);
            assertThat(list.sceneLayout().getAdapterViewManager().getAdapterCount()).isEqualTo(5);
            assertThat(list.getCount()).isEqualTo(5);
            layout(list);
            assertThat(list.getChildAt(0).getTag()).isEqualTo("5:0");
            last.mCount++;
            last.notifyDataSetChanged();
            layout(list);
            assertThat(list.getChildAt(0).getTag()).isEqualTo("6:0");
            assertThat(first.mObservers).isEmpty();
            assertThat(middle.mObservers).isEmpty();
            assertThat(last.mObservers).hasSize(1);
            list.setAdapter(null);
            assertThat(last.mObservers).isEmpty();
        }
    }

    @Test
    public void clearingThePressedRowCannotUndoItsNestedSwap() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final AbstractAdapterView<Rows, ?> list =
                new ListView<>(activity, Orientation.vertical, SnapPosition.onScreen);
        final Rows last = new Rows(5);
        final Rows first = new Rows(3);
        list.setAdapter(first);
        activity.setContentView(list);
        layout(list);
        final View pressed = list.getChildAt(0);
        list.sceneLayout().onItemClick(pressed, 0, 0);
        first.mOnClearPress = () -> list.setAdapter(last);
        list.setAdapter(new Rows(4));
        layout(list);
        assertThat(list.getAdapter()).isSameAs(last);
        assertThat(list.getChildAt(0).getTag()).isEqualTo("5:0");
        assertThat(last.mObservers).hasSize(1);
    }

    @Test
    public void readingTheSelectedIdCannotUndoAReplacementAndItsNewSelection() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final AbstractAdapterView<Rows, ?> list =
                new ListView<>(activity, Orientation.vertical, SnapPosition.onScreen);
        final Rows first = new Rows(3);
        final Rows middle = new Rows(4);
        final Rows last = new Rows(5);
        middle.mIdOffset = 100;
        last.mIdOffset = 200;
        list.setAdapter(first);
        activity.setContentView(list);
        layout(list);
        list.sceneLayout().mRequests.selectPosition(1);
        middle.mOnId =
                () -> {
                    list.setAdapter(last);
                    list.sceneLayout().mRequests.selectPosition(3);
                };
        list.setAdapter(middle);
        assertThat(list.getAdapter()).isSameAs(last);
        assertThat(list.getSelectedItemPosition()).isEqualTo(3);
        last.notifyDataSetChanged();
        layout(list);
        assertThat(list.getSelectedItemId()).isEqualTo(203L);
        assertThat(middle.mObservers).isEmpty();
        assertThat(last.mObservers).hasSize(1);
    }

    @Test
    public void checkingStableKeysCannotDetachTheNestedShelfBinding() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final AbstractAdapterView<Rows, ?> list =
                new ListView<>(activity, Orientation.vertical, SnapPosition.onScreen);
        final Rows first = new Rows(3);
        final Rows middle = new Rows(4);
        final Rows last = new Rows(5);
        middle.mIdOffset = 100;
        list.setAdapter(first);
        activity.setContentView(list);
        layout(list);
        list.setMultiSelectEnabled(true);
        list.setItemChecked(1, true);
        final ShelfStateStore store = new ShelfStateStore();
        middle.mOnStable = () -> store.bind(7, list, last);
        list.setAdapter(middle);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(last);
        assertThat(list.mShelfBinding.store()).isSameAs(store);
        assertThat(list.getCheckedItemIds()).containsExactly(1L);
        assertThat(list.getChildAt(0).getTag()).isEqualTo("5:0");
        assertThat(middle.mObservers).isEmpty();
        assertThat(last.mObservers).hasSize(1);
    }

    @Test
    public void emptyCheckCannotHideTheNestedNonemptyAdapter() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final AbstractAdapterView<Rows, ?> list =
                new ListView<>(activity, Orientation.vertical, SnapPosition.onScreen);
        final View empty = new View(activity);
        list.setEmptyView(empty);
        final Rows first = new Rows(3);
        final Rows middle = new Rows(0);
        final Rows last = new Rows(5);
        list.setAdapter(first);
        activity.setContentView(list);
        layout(list);
        middle.mOnEmpty = () -> list.setAdapter(last);
        list.setAdapter(middle);
        assertThat(list.getAdapter()).isSameAs(last);
        assertThat(list.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(empty.getVisibility()).isEqualTo(View.GONE);
    }

    @Test
    public void reconcilingCheckedKeysCannotDropKeysFromNestedAdapter() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final AbstractAdapterView<Rows, ?> list =
                new ListView<>(activity, Orientation.vertical, SnapPosition.onScreen);
        final Rows first = new Rows(3);
        final Rows middle = new Rows(4);
        final Rows last = new Rows(5);
        middle.mIdOffset = 100;
        list.setAdapter(first);
        activity.setContentView(list);
        layout(list);
        list.setMultiSelectEnabled(true);
        list.setItemChecked(1, true);
        // The hinted position misses. Replace the adapter during the resulting full scan.
        middle.mOnId = () -> middle.mOnId = () -> list.setAdapter(last);
        list.setAdapter(middle);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(last);
        assertThat(list.getCheckedItemIds()).containsExactly(1L);
        assertThat(list.getChildAt(0).getTag()).isEqualTo("5:0");
        assertThat(middle.mObservers).isEmpty();
        assertThat(last.mObservers).hasSize(1);
    }

    @Test
    public void restoringCheckedKeysCannotOverwriteANestedAdaptersSelection() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final AbstractAdapterView<Rows, ?> list =
                new ListView<>(activity, Orientation.vertical, SnapPosition.onScreen);
        final Rows first = new Rows(3);
        final Rows last = new Rows(5);
        last.mIdOffset = 200;
        list.setAdapter(first);
        activity.setContentView(list);
        layout(list);
        list.setMultiSelectEnabled(true);
        first.mOnId =
                () -> {
                    list.setAdapter(last);
                    list.setItemChecked(2, true);
                };
        list.restoreCheckedItemIds(new long[] {1L});
        layout(list);
        assertThat(list.getAdapter()).isSameAs(last);
        assertThat(list.getCheckedItemIds()).containsExactly(202L);
        assertThat(list.isItemChecked(2)).isTrue();
    }

    private static void layout(final View view) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 360, 480);
    }

    private enum Hook {
        BEFORE_REGISTER,
        AFTER_REGISTER,
        BEFORE_UNREGISTER,
        AFTER_UNREGISTER,
        TYPES,
        OLD_TYPES;

        void arm(final Rows first, final Rows middle, final Runnable action) {
            final Rows target =
                    this == BEFORE_UNREGISTER || this == AFTER_UNREGISTER || this == OLD_TYPES
                            ? first
                            : middle;
            target.mHook = this == OLD_TYPES ? TYPES : this;
            target.mAction = action;
        }
    }

    private static final class Observer extends DataSetObserver {
        int mChanges;

        @Override
        public void onChanged() {
            mChanges++;
        }
    }

    private static class Rows extends BaseAdapter {
        final List<DataSetObserver> mObservers = new ArrayList<>();
        int mCount;
        long mIdOffset;
        Hook mHook;
        Runnable mAction;
        Runnable mOnClearPress;
        Runnable mOnId;
        Runnable mOnEmpty;
        Runnable mOnStable;

        Rows(final int count) {
            mCount = count;
        }

        private void fire(final Hook hook) {
            if (hook != mHook) return;
            mHook = null;
            mAction.run();
        }

        @Override
        public void registerDataSetObserver(final DataSetObserver observer) {
            fire(Hook.BEFORE_REGISTER);
            super.registerDataSetObserver(observer);
            mObservers.add(observer);
            fire(Hook.AFTER_REGISTER);
        }

        @Override
        public void unregisterDataSetObserver(final DataSetObserver observer) {
            fire(Hook.BEFORE_UNREGISTER);
            super.unregisterDataSetObserver(observer);
            mObservers.remove(observer);
            fire(Hook.AFTER_UNREGISTER);
        }

        @Override
        public int getViewTypeCount() {
            fire(Hook.TYPES);
            return 1;
        }

        @Override
        public boolean hasStableIds() {
            final Runnable action = mOnStable;
            mOnStable = null;
            if (action != null) action.run();
            return true;
        }

        @Override
        public boolean isEmpty() {
            final Runnable action = mOnEmpty;
            mOnEmpty = null;
            if (action != null) action.run();
            return super.isEmpty();
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public String getItem(final int position) {
            return mCount + ":" + position;
        }

        @Override
        public long getItemId(final int position) {
            final Runnable action = mOnId;
            mOnId = null;
            if (action != null) action.run();
            return mIdOffset + position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View row =
                    convertView != null
                            ? convertView
                            : new View(parent.getContext()) {
                                @Override
                                public void setPressed(final boolean pressed) {
                                    super.setPressed(pressed);
                                    if (!pressed && mOnClearPress != null) {
                                        final Runnable action = mOnClearPress;
                                        mOnClearPress = null;
                                        action.run();
                                    }
                                }
                            };
            row.setLayoutParams(new ViewGroup.LayoutParams(360, 240));
            row.setTag(getItem(position));
            return row;
        }
    }
}
