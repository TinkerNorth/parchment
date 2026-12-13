// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.os.Parcelable;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.TextView;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeoutException;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class MultiSelectionInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void hardwareModifierKeysGrowAndShrinkARangeAcrossAViewportBoundary() {
        final ParchmentViewHarness<ListView<BaseAdapter>> host = open();
        key(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON);
        for (int step = 0; step < 4; step++)
            key(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON);
        host.apply(new Checked(105, 101, 102, 103, 104, 105));
        key(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.META_SHIFT_ON);
        host.apply(new Checked(104, 101, 102, 103, 104));
        key(KeyEvent.KEYCODE_DPAD_UP, 0);
        host.apply(new Checked(103, 101, 102, 103, 104));
    }

    @Test
    public void serviceSelectsAndReordersTheSameKeyWithoutChangingItsFocusedSibling()
            throws TimeoutException {
        final UiAutomation service = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        final ParchmentViewHarness<ListView<BaseAdapter>> host = open();
        AccessibilityNodeInfo item = item(service, 102);
        assertEquals(
                AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE,
                item.getParent().getCollectionInfo().getSelectionMode());
        assertTrue(item.performAction(AccessibilityNodeInfo.ACTION_SELECT));
        item = item(service, 102);
        assertTrue(item.getCollectionItemInfo().isSelected());
        assertTrue(item.performAction(mobi.parchment.R.id.parchment_move_later));
        item = item(service, 102);
        assertEquals(2, item.getCollectionItemInfo().getRowIndex());
        assertTrue(item.getCollectionItemInfo().isSelected());
        host.apply(new Checked(101, 102));
        assertTrue(item.performAction(AccessibilityNodeInfo.ACTION_CLEAR_SELECTION));
        host.apply(new Checked(101));
    }

    @Test
    public void restoredChecksFollowTheFirstInsertedRowsIntoAccessibility()
            throws TimeoutException {
        final SparseArray<Parcelable> state = new SparseArray<>();
        open().apply(new SaveChecks(state));
        mRule.getScenario().recreate();
        final ParchmentViewHarness<ListView<BaseAdapter>> restored =
                ParchmentViewHarness.attach(
                        mRule.getScenario(), R.layout.instrumented_surface_list, 180, 180);
        final Prints prints = new Prints();
        prints.mIds.clear();
        restored.setAdapter(prints);
        restored.apply(new RestoreChecks(state, prints));
        final UiAutomation service = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        final AccessibilityNodeInfo.CollectionItemInfo moved =
                item(service, 102).getCollectionItemInfo();
        assertEquals(2, moved.getRowIndex());
        assertTrue(moved.isSelected());
        assertFalse(item(service, 101).getCollectionItemInfo().isSelected());
    }

    private static final class SaveChecks
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final SparseArray<Parcelable> mState;

        SaveChecks(final SparseArray<Parcelable> state) {
            mState = state;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            list.setItemChecked(1, true);
            list.saveHierarchyState(mState);
        }
    }

    private static final class RestoreChecks
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final SparseArray<Parcelable> mState;
        private final Prints mPrints;

        RestoreChecks(final SparseArray<Parcelable> state, final Prints prints) {
            mState = state;
            mPrints = prints;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            list.restoreHierarchyState(mState);
            mPrints.mIds.addAll(Arrays.asList(103L, 101L, 102L, 104L));
            mPrints.notifyItemRangeInserted(0, mPrints.getCount());
            assertArrayEquals(new long[] {102L}, list.getCheckedItemIds());
        }
    }

    private ParchmentViewHarness<ListView<BaseAdapter>> open() {
        final ParchmentViewHarness<ListView<BaseAdapter>> host =
                ParchmentViewHarness.attach(
                        mRule.getScenario(), R.layout.instrumented_surface_list, 180, 180);
        final Prints prints = new Prints();
        host.setAdapter(prints);
        host.apply(prints);
        return host;
    }

    private static void key(final int key, final int modifiers) {
        final Instrumentation input = InstrumentationRegistry.getInstrumentation();
        final long down = SystemClock.uptimeMillis();
        input.sendKeySync(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, key, 0, modifiers));
        input.sendKeySync(
                new KeyEvent(
                        down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, key, 0, modifiers));
        input.waitForIdleSync();
    }

    private static AccessibilityNodeInfo item(final UiAutomation service, final int id)
            throws TimeoutException {
        service.waitForIdle(80, 6000);
        final AccessibilityNodeInfo root = service.getRootInActiveWindow();
        assertNotNull(root);
        final List<AccessibilityNodeInfo> matches =
                root.findAccessibilityNodeInfosByText("Print " + id);
        assertEquals(1, matches.size());
        final AccessibilityNodeInfo item = matches.get(0);
        assertTrue(item.refresh());
        return item;
    }

    private static final class Checked
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final long mFocused;
        private final long[] mIds;

        Checked(final long focused, final long... ids) {
            mFocused = focused;
            mIds = ids;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            assertArrayEquals(mIds, list.getCheckedItemIds());
            assertEquals(
                    mFocused, list.getItemIdAtPosition(list.getPositionForView(list.findFocus())));
        }
    }

    private static final class Prints extends IncrementalAdapter
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>>,
                    OnItemGestureListener {
        private final List<Long> mIds =
                new ArrayList<>(Arrays.asList(101L, 102L, 103L, 104L, 105L, 106L, 107L, 108L));

        @Override
        public void setUp(final ListView<BaseAdapter> list) {
            list.setMultiSelectEnabled(true);
            list.setOnItemGestureListener(this);
            assertTrue(list.getChildAt(0).requestFocusFromTouch());
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Object getItem(final int pos) {
            return mIds.get(pos);
        }

        @Override
        public long getItemId(final int pos) {
            return mIds.get(pos);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int pos, final View convert, final ViewGroup parent) {
            final TextView row =
                    convert == null ? new TextView(parent.getContext()) : (TextView) convert;
            row.setText("Print " + getItemId(pos));
            row.setFocusableInTouchMode(true);
            row.setLayoutParams(new ViewGroup.LayoutParams(180, 60));
            return row;
        }

        @Override
        public boolean canDrag(final int pos) {
            return true;
        }

        @Override
        public boolean canSwipe(final int pos, final int direction) {
            return false;
        }

        @Override
        public boolean onSwipe(final int pos, final int direction) {
            return false;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            mIds.add(to, mIds.remove(from));
            notifyItemRangeMoved(from, to, 1);
            return true;
        }
    }
}
