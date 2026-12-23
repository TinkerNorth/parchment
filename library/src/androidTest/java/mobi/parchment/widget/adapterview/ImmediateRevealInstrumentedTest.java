// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.Parcel;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.core.os.ParcelCompat;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.FixedSizeAdapter;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.LaidOutChildren;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ImmediateRevealInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void immediateReplacesAnimatedSeekAndKeepsTheExistingSelection() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness = open();
        harness.setSelection(3);
        harness.smoothScrollToPosition(85);
        harness.apply(new Reveal(32));
        assertEquals(32, harness.children().topOfAdapterPosition(32));
        assertEquals(32, harness.settle().topOfAdapterPosition(32));
        assertEquals(3, harness.selectedItemPosition());
    }

    @Test
    public void clippedThenFullyVisibleRowMovesOnlyOnce() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness = open();
        harness.apply(new Reveal(40));
        final LaidOutChildren before = harness.children();
        final int clipped = 42;
        final int end = before.viewHeight() - 54;
        assertTrue(before.bottom(before.indexOfAdapterPosition(clipped)) > end);
        harness.apply(new Reveal(clipped));
        final LaidOutChildren revealed = harness.children();
        assertEquals(end, revealed.bottom(revealed.indexOfAdapterPosition(clipped)));
        harness.apply(new Reveal(clipped));
        assertTrue(revealed.sameGeometryAs(harness.children()));
    }

    @Test
    public void aSelectionSavedBeforeLayoutCentersTheSameIdWhenPrependedRowsArrive() {
        assertRestoredSelection(true, 13, 1012L);
    }

    @Test
    public void aSelectionSavedBeforeLayoutCentersTheSamePositionWithoutStableIds() {
        assertRestoredSelection(false, 12, 1011L);
    }

    private void assertRestoredSelection(
            final boolean stable, final int expectedPosition, final long expectedId) {
        final SavedSelection selection = new SavedSelection(stable, expectedId);
        final ParchmentViewHarness<ListView<BaseAdapter>> original = open();
        original.apply(selection::saveBeforeLayout);
        final ParchmentViewHarness<ListView<BaseAdapter>> restored = emptyList();
        restored.apply(selection::restore);
        assertEquals(0, restored.children().count());
        restored.apply(selection::publishRows);
        assertEquals(expectedPosition, restored.selectedItemPosition());
        assertEquals(133, restored.children().topOfAdapterPosition(expectedPosition));
        restored.apply(selection::checkSelectedRow);
    }

    private static final class SavedSelection {
        private final SparseArray<Parcelable> mState = new SparseArray<>();
        private final Rows mOriginal;
        private final Rows mWaiting;
        private final long mExpectedId;

        SavedSelection(final boolean stable, final long expectedId) {
            mExpectedId = expectedId;
            mOriginal = new Rows(stable, 1000, 40);
            mWaiting = new Rows(stable, 999, 0);
        }

        void saveBeforeLayout(final ListView<BaseAdapter> view) {
            view.setAdapter(mOriginal);
            view.setSelection(12);
            view.saveHierarchyState(mState);
            assertEquals(0, view.getChildCount());
        }

        void restore(final ListView<BaseAdapter> view) {
            view.setAdapter(mWaiting);
            final Parcel parcel = Parcel.obtain();
            try {
                parcel.writeSparseArray(mState);
                parcel.setDataPosition(0);
                final ClassLoader loader = view.getClass().getClassLoader();
                final SparseArray<Parcelable> state =
                        ParcelCompat.readSparseArray(parcel, loader, Parcelable.class);
                view.restoreHierarchyState(state);
            } finally {
                parcel.recycle();
            }
        }

        void publishRows(final ListView<BaseAdapter> view) {
            mWaiting.mCount = 41;
            mWaiting.notifyDataSetChanged();
        }

        void checkSelectedRow(final ListView<BaseAdapter> view) {
            assertEquals(mExpectedId, view.getSelectedItemId());
            final View selected = view.getSelectedView();
            assertNotNull(selected);
            assertEquals(mExpectedId, selected.getTag());
        }
    }

    private static final class Rows extends BaseAdapter {
        private static final int ROW_HEIGHT = 32;
        private final boolean mStable;
        private final long mFirstId;
        private int mCount;

        Rows(final boolean stable, final long firstId, final int count) {
            mStable = stable;
            mFirstId = firstId;
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public long getItemId(final int position) {
            return mFirstId + position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View row = recycled == null ? new View(parent.getContext()) : recycled;
            row.setTag(getItemId(position));
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ROW_HEIGHT));
            return row;
        }
    }

    private ParchmentViewHarness<ListView<BaseAdapter>> open() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness = emptyList();
        harness.setAdapter(
                new FixedSizeAdapter(
                        ApplicationProvider.getApplicationContext(),
                        100,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        100));
        return harness;
    }

    private ParchmentViewHarness<ListView<BaseAdapter>> emptyList() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivity.getScenario(),
                        R.layout.instrumented_settle_list_center,
                        420,
                        320);
        harness.apply(new Insets());
        return harness;
    }

    private static final class Insets
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            view.setPadding(0, 32, 0, 54);
        }
    }

    private static final class Reveal
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final int mPosition;

        Reveal(final int position) {
            mPosition = position;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            view.scrollToPosition(mPosition);
        }
    }
}
