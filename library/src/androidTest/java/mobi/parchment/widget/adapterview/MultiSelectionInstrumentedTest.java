// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.database.DataSetObserver;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.testing.rules.AccessibilitySyncRule;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class MultiSelectionInstrumentedTest {
    @Rule public final AccessibilitySyncRule mAccessibility = new AccessibilitySyncRule();
    private static final int SURFACE_WIDTH = 180;
    private static final int SURFACE_HEIGHT = 180;
    private static final int ASYNC_SURFACE_WIDTH = 240;
    private static final int ASYNC_SURFACE_HEIGHT = 300;
    private static final int ROW_HEIGHT = 60;
    private static final long ASYNC_TIMEOUT_SECONDS = 15L;
    private static final long IDLE_DELAY_MS = 80L;
    private static final long IDLE_TIMEOUT_MS = 6000L;
    private static final int SPARSE_OVERFLOW_COUNT = 1_025;
    private static final int SPARSE_STEP = 37;
    private static final int DENSE_CATALOG_COUNT = 150_000;
    private static final int DENSE_STEP = 1;
    private static final int NO_UNCHECK_POSITION = -1;
    private static final int DENSE_HOLE_POSITION = 1;
    private static final long CATALOG_BASE_ID = 101L;
    private static final long KEY_EVENT_DOWN_TIME = 1L;
    private static final long KEY_EVENT_TIME = 2L;
    private static final String EXTRA_COUNT = "count";
    private static final String EXTRA_STEP = "step";

    private ActivityScenario<HarnessActivity> mHarness;

    @After
    public void closeHarness() {
        if (mHarness != null) {
            mHarness.close();
            mHarness = null;
        }
    }

    @Test
    public void hardwareModifierKeysGrowAndShrinkARangeAcrossAViewportBoundary() {
        final ParchmentViewHarness<ListView<BaseAdapter>> host = open();
        key(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON);
        for (int step = 0; step < 4; step++) {
            key(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON);
        }
        host.apply(new Checked(105, 101, 102, 103, 104, 105));
        key(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.META_SHIFT_ON);
        host.apply(new Checked(104, 101, 102, 103, 104));
        key(KeyEvent.KEYCODE_DPAD_UP, 0);
        host.apply(new Checked(103, 101, 102, 103, 104));
    }

    @Test
    public void serviceSelectsAndReordersTheSameKeyWithoutChangingItsFocusedSibling()
            throws TimeoutException {
        final UiAutomation service = enabledService();
        final ParchmentViewHarness<ListView<BaseAdapter>> host = open();
        AccessibilityNodeInfo item = item(service, 102);
        final AccessibilityNodeInfo parent = item.getParent();
        final AccessibilityNodeInfo.CollectionInfo collection = parent.getCollectionInfo();
        assertEquals(
                AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE,
                collection.getSelectionMode());
        assertTrue(item.performAction(AccessibilityNodeInfo.ACTION_SELECT));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        item = itemMatching(service, 102, node -> isCollectionItemSelected(node, true));
        assertTrue(item.getCollectionItemInfo().isSelected());
        assertTrue(item.performAction(mobi.parchment.R.id.parchment_move_later));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        item = itemMatching(service, 102, node -> hasCollectionItemRow(node, 2));
        final AccessibilityNodeInfo.CollectionItemInfo reordered = item.getCollectionItemInfo();
        assertEquals(2, reordered.getRowIndex());
        assertTrue(reordered.isSelected());
        host.apply(new Checked(101, 102));
        assertTrue(item.performAction(AccessibilityNodeInfo.ACTION_CLEAR_SELECTION));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        host.apply(new Checked(101));
    }

    @Test
    public void restoredChecksFollowTheFirstInsertedRowsIntoAccessibility()
            throws TimeoutException {
        final SparseArray<Parcelable> state = new SparseArray<>();
        final ParchmentViewHarness<ListView<BaseAdapter>> initial = open();
        initial.apply(new SaveChecks(state));
        mHarness.recreate();
        final ParchmentViewHarness<ListView<BaseAdapter>> restored =
                ParchmentViewHarness.attach(
                        mHarness,
                        R.layout.instrumented_surface_list,
                        SURFACE_WIDTH,
                        SURFACE_HEIGHT);
        final Prints prints = new Prints();
        prints.mIds.clear();
        restored.setAdapter(prints);
        restored.apply(new RestoreChecks(state, prints));
        final UiAutomation service = enabledService();
        final AccessibilityNodeInfo movedNode =
                itemMatching(
                        service,
                        102,
                        node ->
                                hasCollectionItemRow(node, 2)
                                        && isCollectionItemSelected(node, true));
        final AccessibilityNodeInfo.CollectionItemInfo moved = movedNode.getCollectionItemInfo();
        assertEquals(2, moved.getRowIndex());
        assertTrue(moved.isSelected());
        final AccessibilityNodeInfo uncheckedNode = item(service, 101);
        final AccessibilityNodeInfo.CollectionItemInfo unchecked =
                uncheckedNode.getCollectionItemInfo();
        assertFalse(unchecked.isSelected());
    }

    @Test
    public void recreatedActivityRestoresChecksAcrossRealAsyncSnapshot()
            throws InterruptedException, TimeoutException {
        try (final ActivityScenario<AsyncRestoreScreen> scenario =
                ActivityScenario.launch(AsyncRestoreScreen.class)) {
            final CountDownLatch initialCommit = new CountDownLatch(1);
            final List<Long> initialRows = Arrays.asList(101L, 102L, 103L, 104L);
            scenario.onActivity(new SubmitSnapshot(initialRows, initialCommit));
            assertTrue(
                    "Initial async snapshot committed",
                    initialCommit.await(ASYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            waitForLayout(scenario);

            scenario.onActivity(new CheckInitialRows());
            scenario.recreate();

            final CountDownLatch restoredCommit = new CountDownLatch(1);
            final List<Long> reorderedRows = Arrays.asList(103L, 101L, 104L, 102L);
            scenario.onActivity(new VerifyPendingAndSubmit(reorderedRows, restoredCommit));
            assertTrue(
                    "Reordered async snapshot committed",
                    restoredCommit.await(ASYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            waitForLayout(scenario);

            scenario.onActivity(new VerifyRestoredRows());
            verifyRestoredAccessibility();
        }
    }

    @Test
    public void
            recreatedActivityRequestsAppRestoreForOversizedSparseSelectionAndUpdatesAccessibility()
                    throws InterruptedException, TimeoutException {
        final Intent intent =
                new Intent(ApplicationProvider.getApplicationContext(), BoundedRestoreScreen.class);
        intent.putExtra(EXTRA_COUNT, SPARSE_OVERFLOW_COUNT);
        intent.putExtra(EXTRA_STEP, SPARSE_STEP);
        try (final ActivityScenario<BoundedRestoreScreen> scenario =
                ActivityScenario.launch(intent)) {
            waitForBoundedLayout(scenario);
            final SelectAllCapture capture = new SelectAllCapture(NO_UNCHECK_POSITION);
            scenario.onActivity(capture);
            assertEquals(SPARSE_OVERFLOW_COUNT, capture.mCheckedIds.length);

            scenario.recreate();
            waitForBoundedLayout(scenario);

            scenario.onActivity(new VerifySparseOverflowPending());
            verifyNodeSelected((int) CATALOG_BASE_ID, 0, false);

            scenario.onActivity(new RestoreSparseAndVerify(capture.mCheckedIds));
            verifyNodeSelected((int) CATALOG_BASE_ID, 0, true);
            verifyNodeSelected((int) (CATALOG_BASE_ID + SPARSE_STEP), 1, true);
        }
    }

    @Test
    public void recreatedActivityDirectlyRestoresLargeConsecutiveSelectionWithoutAppRestore()
            throws InterruptedException, TimeoutException {
        final Intent intent =
                new Intent(ApplicationProvider.getApplicationContext(), BoundedRestoreScreen.class);
        intent.putExtra(EXTRA_COUNT, DENSE_CATALOG_COUNT);
        intent.putExtra(EXTRA_STEP, DENSE_STEP);
        try (final ActivityScenario<BoundedRestoreScreen> scenario =
                ActivityScenario.launch(intent)) {
            waitForBoundedLayout(scenario);
            final SelectAllCapture capture = new SelectAllCapture(DENSE_HOLE_POSITION);
            scenario.onActivity(capture);
            assertEquals(DENSE_CATALOG_COUNT - 1, capture.mCheckedIds.length);

            scenario.recreate();
            waitForBoundedLayout(scenario);

            scenario.onActivity(new VerifyDenseRestoredDirectly(DENSE_CATALOG_COUNT - 1));
            verifyNodeSelected((int) CATALOG_BASE_ID, 0, true);
            verifyNodeSelected((int) (CATALOG_BASE_ID + 1L), 1, false);
            verifyNodeSelected((int) (CATALOG_BASE_ID + 2L), 2, true);
        }
    }

    private static final String EXTRA_ANCHOR_MODE = "anchorMode";
    private static final String WIDE = "wide";
    private static final int ORIGINAL_ROWS = 300;

    private enum AnchorMode {
        STABLE,
        LATE,
        UNSTABLE,
        NO_VIEW_ID
    }

    @Test
    public void checkedAnchorSurvivesResizeAndInsertionOnTwoRecreations()
            throws InterruptedException, TimeoutException {
        assertAnchorRecreation(AnchorMode.STABLE);
    }

    @Test
    public void checkedAnchorWaitsForTheFirstInsertionAfterEachRecreation()
            throws InterruptedException, TimeoutException {
        assertAnchorRecreation(AnchorMode.LATE);
    }

    @Test
    public void unstableIdsRestoreThePositionAndMissingViewIdsSkipHierarchyRestore()
            throws InterruptedException, TimeoutException {
        assertAnchorRecreation(AnchorMode.UNSTABLE);
        assertAnchorRecreation(AnchorMode.NO_VIEW_ID);
    }

    private static void assertAnchorRecreation(final AnchorMode mode)
            throws InterruptedException, TimeoutException {
        final Intent intent =
                new Intent(ApplicationProvider.getApplicationContext(), BoundedRestoreScreen.class);
        intent.putExtra(EXTRA_ANCHOR_MODE, mode.name());
        try (final ActivityScenario<BoundedRestoreScreen> scenario =
                ActivityScenario.launch(intent)) {
            waitForBoundedLayout(scenario);
            scenario.onActivity(MultiSelectionInstrumentedTest::checkAndScroll);
            for (int pass = 0; pass < 2; pass++) {
                scenario.recreate();
                if (mode == AnchorMode.LATE) {
                    scenario.onActivity(MultiSelectionInstrumentedTest::submitEditedRows);
                }
                waitForBoundedLayout(scenario);
                scenario.onActivity(new VerifyAnchor(mode, pass == 0));
                if (mode == AnchorMode.STABLE || mode == AnchorMode.LATE) {
                    verifyNodeSelected(42, 4, true);
                    verifyNodeSelected(43, 5, false);
                }
            }
        }
    }

    private static void checkAndScroll(final BoundedRestoreScreen screen) {
        final ListView<BaseAdapter> list = screen.mList;
        assertEquals(ORIGINAL_ROWS, list.getCount());
        if (list.getAdapter().hasStableIds()) {
            list.setMultiSelectEnabled(true);
            list.setItemChecked(2, true);
            list.setItemChecked(3, true);
            assertArrayEquals(new long[] {41, 42}, list.getCheckedItemIds());
        }
        assertEquals(105, list.scrollByPixels(105));
        assertAnchor(list, 3, 42, -5);
    }

    private static void submitEditedRows(final BoundedRestoreScreen screen) {
        final AnchorRows rows = (AnchorRows) screen.mList.getAdapter();
        assertEquals(0, rows.getCount());
        assertArrayEquals(new long[] {41, 42}, screen.mList.getCheckedItemIds());
        rows.mCount = ORIGINAL_ROWS + 1;
        rows.notifyItemRangeInserted(0, rows.mCount);
    }

    private static final class VerifyAnchor implements ActivityAction<BoundedRestoreScreen> {
        private final AnchorMode mMode;
        private final boolean mWide;

        VerifyAnchor(final AnchorMode mode, final boolean wide) {
            mMode = mode;
            mWide = wide;
        }

        @Override
        public void perform(final BoundedRestoreScreen screen) {
            final ListView<BaseAdapter> list = screen.mList;
            assertEquals(ORIGINAL_ROWS + 1, list.getCount());
            assertEquals(mWide ? ASYNC_SURFACE_WIDTH : SURFACE_WIDTH, list.getWidth());
            assertEquals(mWide ? SURFACE_HEIGHT : ASYNC_SURFACE_HEIGHT, list.getHeight());
            assertTrue(screen.mChanges.mCounts.isEmpty());
            if (mMode == AnchorMode.NO_VIEW_ID) {
                assertAnchor(list, 0, 39, 0);
                assertFalse(list.isMultiSelectEnabled());
                assertEquals(0, list.getCheckedItemIds().length);
                return;
            }
            if (mMode == AnchorMode.UNSTABLE) {
                assertAnchor(list, 3, 90, -5);
                return;
            }
            assertAnchor(list, 4, 42, -5);
            assertArrayEquals(new long[] {41, 42}, list.getCheckedItemIds());
            assertTrue(list.isItemChecked(2));
            assertFalse(list.isItemChecked(3));
            assertTrue(list.isItemChecked(4));
            assertTrue(list.getChildAt(0).isActivated());
        }
    }

    private static void assertAnchor(
            final ListView<BaseAdapter> list, final int position, final int id, final int top) {
        final TextView first = (TextView) list.getChildAt(0);
        assertEquals(position, list.getFirstVisiblePosition());
        assertEquals(position, list.getPositionForView(first));
        assertEquals(id, list.getItemIdAtPosition(position));
        assertEquals("Print " + id, first.getText().toString());
        assertEquals(top, first.getTop());
    }

    private static final class AnchorRows extends IncrementalAdapter {
        private final boolean mStable;
        private final boolean mEdited;
        private int mCount;

        AnchorRows(final AnchorMode mode, final boolean edited) {
            mStable = mode != AnchorMode.UNSTABLE;
            mEdited = edited;
            mCount = edited ? ORIGINAL_ROWS + 1 : ORIGINAL_ROWS;
            if (edited && mode == AnchorMode.LATE) mCount = 0;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public Integer getItem(final int position) {
            if (mEdited && position == 3) return 90;
            final int original = mEdited && position > 3 ? position - 1 : position;
            return original < 10 ? 39 + original : 100 + original;
        }

        @Override
        public long getItemId(final int position) {
            return getItem(position);
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final TextView row =
                    convert == null ? new TextView(parent.getContext()) : (TextView) convert;
            final int id = getItem(position);
            final int height =
                    switch (id) {
                        case 39 -> mEdited ? 40 : 30;
                        case 40 -> 50;
                        case 41 -> 20;
                        case 90 -> 35;
                        default -> ROW_HEIGHT;
                    };
            row.setText("Print " + id);
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height));
            return row;
        }
    }

    private static final String EXTRA_SWAP_FIRST_TWO = "swapFirstTwo";

    @Test
    public void theSameConsecutiveChecksInTwoOrdersRestoreAroundAMovedRow()
            throws InterruptedException, TimeoutException {
        final List<Integer> positions = new ArrayList<>();
        for (int position = 1; position <= SPARSE_OVERFLOW_COUNT; position++) {
            positions.add(position);
        }
        assertOrderedRecreation(positions, false);
        Collections.shuffle(positions, new Random(1));
        assertOrderedRecreation(positions, true);
    }

    private static void assertOrderedRecreation(
            final List<Integer> positions, final boolean external)
            throws InterruptedException, TimeoutException {
        final Intent intent =
                new Intent(ApplicationProvider.getApplicationContext(), BoundedRestoreScreen.class);
        intent.putExtra(EXTRA_COUNT, SPARSE_OVERFLOW_COUNT + 1);
        intent.putExtra(EXTRA_STEP, DENSE_STEP);
        intent.putExtra(EXTRA_SWAP_FIRST_TWO, true);
        try (final ActivityScenario<BoundedRestoreScreen> scenario =
                ActivityScenario.launch(intent)) {
            waitForBoundedLayout(scenario);
            final OrderedChecks checks = new OrderedChecks(positions, external);
            scenario.onActivity(checks::select);
            for (int pass = 0; pass < 2; pass++) {
                scenario.recreate();
                waitForBoundedLayout(scenario);
                scenario.onActivity(checks::verify);
                verifyNodeSelected((int) CATALOG_BASE_ID + 1, 0, true);
                verifyNodeSelected((int) CATALOG_BASE_ID, 1, false);
            }
        }
    }

    private static final class OrderedChecks {
        private final List<Integer> mPositions;
        private final boolean mExternal;
        private final long[] mExpected;

        OrderedChecks(final List<Integer> positions, final boolean external) {
            mPositions = positions;
            mExternal = external;
            mExpected = new long[positions.size()];
        }

        void select(final BoundedRestoreScreen screen) {
            final ListView<BaseAdapter> list = screen.mList;
            list.setMultiSelectEnabled(true);
            for (int index = 0; index < mPositions.size(); index++) {
                final int position = mPositions.get(index);
                mExpected[index] = CATALOG_BASE_ID + position;
                list.setItemChecked(position, true);
            }
            assertArrayEquals(mExpected, list.getCheckedItemIds());
            assertEquals(mPositions.size(), screen.mChanges.mCounts.size());
            assertFalse(list.isItemChecked(0));
            assertTrue(list.isItemChecked(1));
        }

        void verify(final BoundedRestoreScreen screen) {
            final ListView<BaseAdapter> list = screen.mList;
            assertEquals(mExternal, list.isCheckedItemRestoreRequired());
            assertTrue(screen.mChanges.mCounts.isEmpty());
            if (mExternal) {
                assertEquals(0, list.getCheckedItemIds().length);
                assertFalse(list.isItemChecked(0));
                list.restoreCheckedItemIds(mExpected);
            }
            assertFalse(list.isCheckedItemRestoreRequired());
            assertArrayEquals(mExpected, list.getCheckedItemIds());
            assertTrue(list.isItemChecked(0));
            assertFalse(list.isItemChecked(1));
            assertTrue(screen.mChanges.mCounts.isEmpty());

            // The saved leading ID can follow its move to position 1. Bring the moved
            // sibling on screen before asking the accessibility service for both nodes.
            final int first = list.getPositionForView(list.getChildAt(0));
            assertTrue(first == 0 || first == 1);
            if (first == 1) {
                assertEquals(-ROW_HEIGHT, list.scrollByPixels(-ROW_HEIGHT));
            }
            assertEquals(0, list.getPositionForView(list.getChildAt(0)));
            assertEquals(1, list.getPositionForView(list.getChildAt(1)));
        }
    }

    private static void verifyNodeSelected(
            final int id, final int expectedRowIndex, final boolean expectedSelected)
            throws TimeoutException {
        final UiAutomation service = enabledService();
        final AccessibilityNodeInfo node =
                itemMatching(
                        service,
                        id,
                        candidate ->
                                hasCollectionItemRow(candidate, expectedRowIndex)
                                        && isCollectionItemSelected(candidate, expectedSelected)
                                        && candidate.isSelected() == expectedSelected);
        final AccessibilityNodeInfo parent = node.getParent();
        final AccessibilityNodeInfo.CollectionInfo collection = parent.getCollectionInfo();
        assertEquals(
                AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE,
                collection.getSelectionMode());
        final AccessibilityNodeInfo.CollectionItemInfo itemInfo = node.getCollectionItemInfo();
        assertEquals(expectedRowIndex, itemInfo.getRowIndex());
        assertEquals(expectedSelected, itemInfo.isSelected());
        assertEquals(expectedSelected, node.isSelected());
    }

    private static void waitForBoundedLayout(final ActivityScenario<BoundedRestoreScreen> scenario)
            throws InterruptedException {
        final long timeoutMs = TimeUnit.SECONDS.toMillis(ASYNC_TIMEOUT_SECONDS);
        final long deadlineMs = SystemClock.uptimeMillis() + timeoutMs;
        while (true) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            final BoundedLayoutReady ready = new BoundedLayoutReady();
            scenario.onActivity(ready);
            if (ready.mLaidOut) return;
            final long remainingMs = deadlineMs - SystemClock.uptimeMillis();
            assertTrue("Bounded restore screen laid out rows", remainingMs > 0);
            final CountDownLatch nextFrame = new CountDownLatch(1);
            scenario.onActivity(new WaitForBoundedFrame(nextFrame));
            assertTrue(
                    "Bounded restore screen laid out rows",
                    nextFrame.await(remainingMs, TimeUnit.MILLISECONDS));
        }
    }

    private static void verifyRestoredAccessibility() throws TimeoutException {
        final UiAutomation service = enabledService();
        final AccessibilityNodeInfo firstCheckedNode =
                itemMatching(
                        service,
                        104,
                        candidate ->
                                hasCollectionItemRow(candidate, 2)
                                        && isCollectionItemSelected(candidate, true));
        final AccessibilityNodeInfo parentNode = firstCheckedNode.getParent();
        final AccessibilityNodeInfo.CollectionInfo collection = parentNode.getCollectionInfo();
        assertEquals(
                AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE,
                collection.getSelectionMode());
        final AccessibilityNodeInfo.CollectionItemInfo firstChecked =
                firstCheckedNode.getCollectionItemInfo();
        assertEquals(2, firstChecked.getRowIndex());
        assertTrue(firstChecked.isSelected());

        final AccessibilityNodeInfo secondCheckedNode = item(service, 102);
        final AccessibilityNodeInfo.CollectionItemInfo secondChecked =
                secondCheckedNode.getCollectionItemInfo();
        assertEquals(3, secondChecked.getRowIndex());
        assertTrue(secondChecked.isSelected());

        final AccessibilityNodeInfo firstUncheckedNode = item(service, 103);
        final AccessibilityNodeInfo.CollectionItemInfo firstUnchecked =
                firstUncheckedNode.getCollectionItemInfo();
        assertEquals(0, firstUnchecked.getRowIndex());
        assertFalse(firstUnchecked.isSelected());

        final AccessibilityNodeInfo secondUncheckedNode = item(service, 101);
        final AccessibilityNodeInfo.CollectionItemInfo secondUnchecked =
                secondUncheckedNode.getCollectionItemInfo();
        assertEquals(1, secondUnchecked.getRowIndex());
        assertFalse(secondUnchecked.isSelected());
    }

    private static void waitForLayout(final ActivityScenario<AsyncRestoreScreen> scenario)
            throws InterruptedException {
        final long timeoutMs = TimeUnit.SECONDS.toMillis(ASYNC_TIMEOUT_SECONDS);
        final long deadlineMs = SystemClock.uptimeMillis() + timeoutMs;
        while (true) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            final LayoutReady ready = new LayoutReady();
            scenario.onActivity(ready);
            if (ready.mLaidOut) return;
            final long remainingMs = deadlineMs - SystemClock.uptimeMillis();
            assertTrue("Activity laid out updated rows", remainingMs > 0);
            final CountDownLatch nextFrame = new CountDownLatch(1);
            scenario.onActivity(new WaitForNextFrame(nextFrame));
            assertTrue(
                    "Activity laid out updated rows",
                    nextFrame.await(remainingMs, TimeUnit.MILLISECONDS));
        }
    }

    public static final class AsyncRestoreScreen extends Activity {
        private final ExecutorService mWorker = Executors.newSingleThreadExecutor();
        private final AsyncChanges mChanges = new AsyncChanges();
        private AsyncPrints mAdapter;
        private ListView<BaseAdapter> mList;

        @Override
        protected void onCreate(final Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            mAdapter = new AsyncPrints(mWorker);
            final FrameLayout root = new FrameLayout(this);
            final LayoutInflater inflater = LayoutInflater.from(this);
            final View inflated = inflater.inflate(R.layout.instrumented_surface_list, root, false);
            mList = inflated.findViewById(R.id.parchment_view);
            mList.setAdapter(mAdapter);
            mList.setOnCheckedItemsChangedListener(mChanges);
            final FrameLayout.LayoutParams params =
                    new FrameLayout.LayoutParams(
                            ASYNC_SURFACE_WIDTH, ASYNC_SURFACE_HEIGHT, Gravity.CENTER);
            root.addView(mList, params);
            setContentView(root);
        }

        @Override
        protected void onDestroy() {
            mWorker.shutdownNow();
            super.onDestroy();
        }
    }

    public static final class BoundedRestoreScreen extends Activity {
        private final AsyncChanges mChanges = new AsyncChanges();
        private boolean mWide;
        private ListView<BaseAdapter> mList;

        @Override
        protected void onCreate(final Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            final Intent intent = getIntent();
            final FrameLayout root = new FrameLayout(this);
            final LayoutInflater inflater = LayoutInflater.from(this);
            final View inflated = inflater.inflate(R.layout.instrumented_surface_list, root, false);
            mList = inflated.findViewById(R.id.parchment_view);
            final String mode = intent.getStringExtra(EXTRA_ANCHOR_MODE);
            final int width;
            final int height;
            if (mode == null) {
                final int count = intent.getIntExtra(EXTRA_COUNT, SPARSE_OVERFLOW_COUNT);
                final int step = intent.getIntExtra(EXTRA_STEP, SPARSE_STEP);
                final boolean swap =
                        savedInstanceState != null
                                && intent.getBooleanExtra(EXTRA_SWAP_FIRST_TWO, false);
                mList.setAdapter(new IndexedCatalog(count, step, swap));
                width = ASYNC_SURFACE_WIDTH;
                height = ASYNC_SURFACE_HEIGHT;
            } else {
                final AnchorMode anchor = AnchorMode.valueOf(mode);
                if (anchor == AnchorMode.NO_VIEW_ID) mList.setId(View.NO_ID);
                mList.setAdapter(new AnchorRows(anchor, savedInstanceState != null));
                mWide = savedInstanceState != null && !savedInstanceState.getBoolean(WIDE);
                width = mWide ? ASYNC_SURFACE_WIDTH : SURFACE_WIDTH;
                height = mWide ? SURFACE_HEIGHT : ASYNC_SURFACE_HEIGHT;
            }
            mList.setOnCheckedItemsChangedListener(mChanges);
            root.addView(mList, new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
            setContentView(root);
        }

        @Override
        protected void onSaveInstanceState(final Bundle state) {
            super.onSaveInstanceState(state);
            state.putBoolean(WIDE, mWide);
        }
    }

    private static final class SelectAllCapture implements ActivityAction<BoundedRestoreScreen> {
        private final int mUncheckPosition;
        private long[] mCheckedIds;

        private SelectAllCapture(final int uncheckPosition) {
            mUncheckPosition = uncheckPosition;
        }

        @Override
        public void perform(final BoundedRestoreScreen screen) {
            screen.mList.setMultiSelectEnabled(true);
            final KeyEvent selectAll =
                    new KeyEvent(
                            KEY_EVENT_DOWN_TIME,
                            KEY_EVENT_TIME,
                            KeyEvent.ACTION_DOWN,
                            KeyEvent.KEYCODE_A,
                            0,
                            KeyEvent.META_CTRL_ON);
            assertTrue(screen.mList.dispatchKeyEvent(selectAll));
            if (mUncheckPosition >= 0) {
                screen.mList.setItemChecked(mUncheckPosition, false);
            }
            mCheckedIds = screen.mList.getCheckedItemIds();
        }
    }

    private static final class VerifySparseOverflowPending
            implements ActivityAction<BoundedRestoreScreen> {
        @Override
        public void perform(final BoundedRestoreScreen screen) {
            assertTrue(screen.mList.isMultiSelectEnabled());
            assertTrue(screen.mList.isCheckedItemRestoreRequired());
            assertEquals(0, screen.mList.getCheckedItemIds().length);
            assertTrue(screen.mChanges.mCounts.isEmpty());
        }
    }

    private static final class RestoreSparseAndVerify
            implements ActivityAction<BoundedRestoreScreen> {
        private final long[] mExpectedIds;

        private RestoreSparseAndVerify(final long[] expectedIds) {
            mExpectedIds = expectedIds;
        }

        @Override
        public void perform(final BoundedRestoreScreen screen) {
            screen.mList.restoreCheckedItemIds(mExpectedIds);
            assertFalse(screen.mList.isCheckedItemRestoreRequired());
            assertArrayEquals(mExpectedIds, screen.mList.getCheckedItemIds());
            assertTrue(screen.mList.isItemChecked(0));
            assertTrue(screen.mList.isItemChecked(SPARSE_OVERFLOW_COUNT - 1));
            assertTrue(screen.mList.getChildAt(0).isActivated());
            assertTrue(screen.mChanges.mCounts.isEmpty());
        }
    }

    private static final class VerifyDenseRestoredDirectly
            implements ActivityAction<BoundedRestoreScreen> {
        private final int mExpectedCount;

        private VerifyDenseRestoredDirectly(final int expectedCount) {
            mExpectedCount = expectedCount;
        }

        @Override
        public void perform(final BoundedRestoreScreen screen) {
            final ListView<BaseAdapter> list = screen.mList;
            assertTrue(list.isMultiSelectEnabled());
            assertFalse(list.isCheckedItemRestoreRequired());
            assertEquals(mExpectedCount, list.getCheckedItemIds().length);
            assertTrue(list.isItemChecked(0));
            assertFalse(list.isItemChecked(1));
            assertTrue(list.isItemChecked(2));
            assertTrue(list.isItemChecked(DENSE_CATALOG_COUNT - 1));
            assertTrue(screen.mChanges.mCounts.isEmpty());
        }
    }

    private static final class BoundedLayoutReady implements ActivityAction<BoundedRestoreScreen> {
        private boolean mLaidOut;

        @Override
        public void perform(final BoundedRestoreScreen screen) {
            final ListView<BaseAdapter> list = screen.mList;
            mLaidOut = list.isLaidOut() && !list.isLayoutRequested() && list.getChildCount() > 0;
        }
    }

    private static final class WaitForBoundedFrame implements ActivityAction<BoundedRestoreScreen> {
        private final CountDownLatch mFrame;

        private WaitForBoundedFrame(final CountDownLatch frame) {
            mFrame = frame;
        }

        @Override
        public void perform(final BoundedRestoreScreen screen) {
            final View decor = screen.getWindow().getDecorView();
            decor.postOnAnimation(new SignalFrame(mFrame));
        }
    }

    private static final class IndexedCatalog extends IncrementalAdapter implements StableIdLookup {
        private final int mCount;
        private final int mStep;

        private final boolean mSwap;

        private IndexedCatalog(final int count, final int step, final boolean swap) {
            mSwap = swap;
            mCount = count;
            mStep = step;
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
        public long getItemId(final int position) {
            return CATALOG_BASE_ID + (long) swapFirstTwo(position) * mStep;
        }

        private int swapFirstTwo(final int position) {
            return mSwap && position < 2 ? 1 - position : position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int positionForStableId(final long stableId) {
            final long delta = stableId - CATALOG_BASE_ID;
            if (delta < 0L || delta % mStep != 0L) return LayoutManager.INVALID_POSITION;
            final long position = delta / mStep;
            return position < mCount
                    ? swapFirstTwo((int) position)
                    : LayoutManager.INVALID_POSITION;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final TextView row =
                    convert == null ? new TextView(parent.getContext()) : (TextView) convert;
            row.setText("Print " + getItemId(position));
            row.setFocusableInTouchMode(true);
            row.setLayoutParams(new ViewGroup.LayoutParams(ASYNC_SURFACE_WIDTH, ROW_HEIGHT));
            return row;
        }
    }

    private static final class AsyncChanges
            implements AbstractAdapterView.OnCheckedItemsChangedListener {
        private final List<Integer> mCounts = new ArrayList<>();

        @Override
        public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> host) {
            final long[] ids = host.getCheckedItemIds();
            mCounts.add(ids.length);
        }
    }

    private static final class WaitForCommit extends DataSetObserver {
        private final AsyncPrints mAdapter;
        private final CountDownLatch mCommitted;

        private WaitForCommit(final AsyncPrints adapter, final CountDownLatch committed) {
            mAdapter = adapter;
            mCommitted = committed;
        }

        @Override
        public void onChanged() {
            mAdapter.unregisterDataSetObserver(this);
            mCommitted.countDown();
        }
    }

    private static final class SubmitSnapshot implements ActivityAction<AsyncRestoreScreen> {
        private final List<Long> mItems;
        private final CountDownLatch mCommitted;

        private SubmitSnapshot(final List<Long> items, final CountDownLatch committed) {
            mItems = items;
            mCommitted = committed;
        }

        @Override
        public void perform(final AsyncRestoreScreen screen) {
            final WaitForCommit observer = new WaitForCommit(screen.mAdapter, mCommitted);
            screen.mAdapter.registerDataSetObserver(observer);
            screen.mAdapter.submitList(mItems);
        }
    }

    private static final class CheckInitialRows implements ActivityAction<AsyncRestoreScreen> {
        @Override
        public void perform(final AsyncRestoreScreen screen) {
            screen.mList.setMultiSelectEnabled(true);
            screen.mList.setItemChecked(1, true);
            screen.mList.setItemChecked(3, true);
            assertArrayEquals(new long[] {102L, 104L}, screen.mList.getCheckedItemIds());
        }
    }

    private static final class VerifyPendingAndSubmit
            implements ActivityAction<AsyncRestoreScreen> {
        private final List<Long> mItems;
        private final CountDownLatch mCommitted;

        private VerifyPendingAndSubmit(final List<Long> items, final CountDownLatch committed) {
            mItems = items;
            mCommitted = committed;
        }

        @Override
        public void perform(final AsyncRestoreScreen screen) {
            assertEquals(0, screen.mAdapter.getCount());
            assertTrue(screen.mList.isMultiSelectEnabled());
            assertArrayEquals(new long[] {102L, 104L}, screen.mList.getCheckedItemIds());
            assertTrue(screen.mChanges.mCounts.isEmpty());
            final WaitForCommit observer = new WaitForCommit(screen.mAdapter, mCommitted);
            screen.mAdapter.registerDataSetObserver(observer);
            screen.mAdapter.submitList(mItems);
        }
    }

    private static final class VerifyRestoredRows implements ActivityAction<AsyncRestoreScreen> {
        @Override
        public void perform(final AsyncRestoreScreen screen) {
            final ListView<BaseAdapter> list = screen.mList;
            assertArrayEquals(new long[] {102L, 104L}, list.getCheckedItemIds());
            assertFalse(list.isItemChecked(0));
            assertFalse(list.isItemChecked(1));
            assertTrue(list.isItemChecked(2));
            assertTrue(list.isItemChecked(3));
            assertEquals(4, list.getChildCount());
            assertFalse(childAtPosition(list, 0).isActivated());
            assertFalse(childAtPosition(list, 1).isActivated());
            assertTrue(childAtPosition(list, 2).isActivated());
            assertTrue(childAtPosition(list, 3).isActivated());
            assertTrue(screen.mChanges.mCounts.isEmpty());
        }

        private static View childAtPosition(final ListView<BaseAdapter> list, final int position) {
            for (int index = 0; index < list.getChildCount(); index++) {
                final View child = list.getChildAt(index);
                if (list.getPositionForView(child) == position) return child;
            }
            throw new AssertionError("Missing attached child for position " + position);
        }
    }

    private static final class LayoutReady implements ActivityAction<AsyncRestoreScreen> {
        private boolean mLaidOut;

        @Override
        public void perform(final AsyncRestoreScreen screen) {
            final ListView<BaseAdapter> list = screen.mList;
            final int expectedChildren = screen.mAdapter.getCount();
            mLaidOut =
                    list.isLaidOut()
                            && !list.isLayoutRequested()
                            && list.getChildCount() == expectedChildren;
        }
    }

    private static final class WaitForNextFrame implements ActivityAction<AsyncRestoreScreen> {
        private final CountDownLatch mFrame;

        private WaitForNextFrame(final CountDownLatch frame) {
            mFrame = frame;
        }

        @Override
        public void perform(final AsyncRestoreScreen screen) {
            final View decor = screen.getWindow().getDecorView();
            decor.postOnAnimation(new SignalFrame(mFrame));
        }
    }

    private static final class SignalFrame implements Runnable {
        private final CountDownLatch mFrame;

        private SignalFrame(final CountDownLatch frame) {
            mFrame = frame;
        }

        @Override
        public void run() {
            mFrame.countDown();
        }
    }

    private static final class AsyncPrints extends AsyncListAdapter<Long> {
        private AsyncPrints(final Executor worker) {
            super(worker);
        }

        @Override
        protected long getStableId(final Long item) {
            return item;
        }

        @Override
        protected boolean areContentsTheSame(final Long previous, final Long next) {
            return previous.equals(next);
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final TextView row =
                    convert == null ? new TextView(parent.getContext()) : (TextView) convert;
            row.setText("Print " + getItemId(position));
            row.setFocusableInTouchMode(true);
            row.setLayoutParams(new ViewGroup.LayoutParams(ASYNC_SURFACE_WIDTH, ROW_HEIGHT));
            return row;
        }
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
        mHarness = ActivityScenario.launch(HarnessActivity.class);
        final ParchmentViewHarness<ListView<BaseAdapter>> host =
                ParchmentViewHarness.attach(
                        mHarness,
                        R.layout.instrumented_surface_list,
                        SURFACE_WIDTH,
                        SURFACE_HEIGHT);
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

    private static UiAutomation enabledService() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final UiAutomation service = instrumentation.getUiAutomation();
        AccessibilitySyncRule.awaitAccessibilityEnabled(
                instrumentation.getTargetContext(), IDLE_TIMEOUT_MS);
        return service;
    }

    private static AccessibilityNodeInfo item(final UiAutomation service, final int id)
            throws TimeoutException {
        return itemMatching(service, id, null);
    }

    private static AccessibilityNodeInfo itemMatching(
            final UiAutomation service,
            final int id,
            final Predicate<AccessibilityNodeInfo> extraCondition)
            throws TimeoutException {
        service.waitForIdle(IDLE_DELAY_MS, IDLE_TIMEOUT_MS);
        final String label = "Print " + id;
        final long deadline = SystemClock.uptimeMillis() + IDLE_TIMEOUT_MS;
        while (true) {
            final long remaining = Math.max(1L, deadline - SystemClock.uptimeMillis());
            final AccessibilityNodeInfo root =
                    AccessibilitySyncRule.awaitRootInActiveWindow(service, remaining);
            final List<AccessibilityNodeInfo> matches =
                    root.findAccessibilityNodeInfosByText(label);
            AccessibilityNodeInfo exactMatch = null;
            int exactCount = 0;
            if (matches != null) {
                for (int index = 0; index < matches.size(); index++) {
                    final AccessibilityNodeInfo candidate = matches.get(index);
                    if (candidate == null || !candidate.refresh()) {
                        continue;
                    }
                    if (TextUtils.equals(label, candidate.getText())) {
                        exactMatch = candidate;
                        exactCount++;
                    }
                }
            }
            if (exactCount == 1
                    && exactMatch != null
                    && (extraCondition == null || extraCondition.test(exactMatch))) {
                return exactMatch;
            }
            if (SystemClock.uptimeMillis() >= deadline) {
                throw new AssertionError(
                        "Timed out waiting for unique accessibility node '"
                                + label
                                + "' (last exact match count="
                                + exactCount
                                + ")");
            }
            SystemClock.sleep(16L);
        }
    }

    private static boolean hasCollectionItemRow(
            final AccessibilityNodeInfo node, final int expectedRow) {
        final AccessibilityNodeInfo.CollectionItemInfo info = node.getCollectionItemInfo();
        return info != null && info.getRowIndex() == expectedRow;
    }

    private static boolean isCollectionItemSelected(
            final AccessibilityNodeInfo node, final boolean expectedSelected) {
        final AccessibilityNodeInfo.CollectionItemInfo info = node.getCollectionItemInfo();
        return info != null && info.isSelected() == expectedSelected;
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
            final View focused = list.findFocus();
            final int focusedPosition = list.getPositionForView(focused);
            assertEquals(mFocused, list.getItemIdAtPosition(focusedPosition));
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
            final View firstRow = list.getChildAt(0);
            assertTrue(firstRow.requestFocusFromTouch());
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
            row.setLayoutParams(new ViewGroup.LayoutParams(SURFACE_WIDTH, ROW_HEIGHT));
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
