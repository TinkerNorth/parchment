// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.os.Build;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.robolectric.Robolectric;

abstract class CheckedItemsRestoreTestSupport {
    static final int SIDE = 300;
    static final int ROW = 64;
    static final int LARGE_COUNT = 10_000;
    static final int CATALOG_COUNT = 150_000;
    static final int SPARSE_STEP = 37;
    static final int DIRECT_LIMIT = 1_024;
    static final int OVER_DIRECT_LIMIT = 1_025;
    static final int MAX_VIEW_STATE_BYTES = 10 * 1_024;
    static final int MAX_ACTIVITY_STATE_BYTES = 16 * 1_024;
    static final int PREPENDED_UNRELATED_ID = 900_000;
    static final int MID_LIST_UNRELATED_ID = 900_001;
    static final int MID_LIST_INSERT_POSITION = 75_000;
    static final int SCROLL_OFFSET_EXTRA_PX = 17;
    static final int PRIMARY_SELECTION_POSITION = 5;
    static final int SECOND_LIST_VIEW_ID = 0x7f09_1234;
    static final int[] HOLE_POSITIONS = {0, 1, 50_000, 100_000, 149_999};
    static final long KEY_EVENT_DOWN_TIME = 1L;
    static final long KEY_EVENT_TIME = 2L;
    static final int FIRST_CHECKED_INDEX = 8_500;
    static final int SECOND_CHECKED_INDEX = 9_500;
    static final int LARGE_BASE_ID = 100_000;
    static final int MAX_GRANULAR_ID_CALLS = 16;
    static final int MAX_INDEXED_RESTORE_ID_CALLS = 64;
    static final long WORKER_TIMEOUT_SECONDS = 5L;
    static final String EVENT_WINDOW_CONTENT_CHANGED = "window_content_changed";
    static final String EVENT_LISTENER_PREFIX = "listener:";
    static final String STABLE_ID_ERROR = "Multi-selection requires stable adapter IDs.";
    static final String CHECKED_IDS_REQUIRED_ERROR = "Checked IDs must be supplied.";
    static final String DUPLICATE_ID_ERROR = "Multi-selection requires unique stable adapter IDs.";
    static final String ASYNC_DUPLICATE_PREFIX =
            "AsyncListAdapter requires unique stable IDs. Duplicate ID: ";

    final List<String> mTimeline = new ArrayList<>();
    final Changes mChanges = new Changes(mTimeline);
    final ContentEvents mAccessibilityEvents = new ContentEvents(mTimeline);
    FrameLayout mRoot;
    ListView<BaseAdapter> mList;

    @Before
    public void selectTwoModels() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(activity);
        activity.setContentView(mRoot);
        final Rows rows = new Rows();
        rows.mIds.addAll(Arrays.asList(10, 11, 12, 13, 14, 15, 16, 17));
        attach(rows);
        mList.setMultiSelectEnabled(true);
        mList.setItemChecked(1, true);
        mList.setItemChecked(5, true);
    }

    void verifyRestored() {
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(1)).isFalse();
        assertThat(mList.isItemChecked(2)).isTrue();
        assertThat(mList.isItemChecked(3)).isFalse();
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        assertThat(mList.getChildAt(2).isActivated()).isTrue();
        assertThat(mList.getChildAt(3).isActivated()).isFalse();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();
        verifyHostSelectionMode(AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE);
        verifyMultiSelectRowAccessibility(0, true, true);
        verifyMultiSelectRowAccessibility(1, false, true);
        verifyMultiSelectRowAccessibility(2, true, true);
        verifyMultiSelectRowAccessibility(3, false, true);
    }

    void verifyHostSelectionMode(final int expectedMode) {
        final AccessibilityNodeInfo hostInfo = mList.createAccessibilityNodeInfo();
        final AccessibilityNodeInfo.CollectionInfo collection = hostInfo.getCollectionInfo();
        assertThat(collection).isNotNull();
        assertThat(collection.getSelectionMode()).isEqualTo(expectedMode);
    }

    void verifyMultiSelectRowAccessibility(
            final int childIndex, final boolean expectedChecked, final boolean hostEnabled) {
        final View child = mList.getChildAt(childIndex);
        final AccessibilityNodeInfo info = child.createAccessibilityNodeInfo();
        assertThat(info.isCheckable()).isTrue();
        assertCheckedNode(info, expectedChecked);
        assertThat(info.isSelected()).isEqualTo(expectedChecked);
        final AccessibilityNodeInfo.CollectionItemInfo itemInfo = info.getCollectionItemInfo();
        assertThat(itemInfo).isNotNull();
        assertThat(itemInfo.isSelected()).isEqualTo(expectedChecked);
        final List<AccessibilityNodeInfo.AccessibilityAction> actions = info.getActionList();
        if (!hostEnabled) {
            assertThat(actions)
                    .doesNotContain(
                            AccessibilityNodeInfo.AccessibilityAction.ACTION_SELECT,
                            AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION);
        } else if (expectedChecked) {
            assertThat(actions)
                    .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION)
                    .doesNotContain(AccessibilityNodeInfo.AccessibilityAction.ACTION_SELECT);
        } else {
            assertThat(actions)
                    .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SELECT)
                    .doesNotContain(
                            AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION);
        }
    }

    static void assertCheckedNode(final AccessibilityNodeInfo info, final boolean expected) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            final int expectedState =
                    expected
                            ? AccessibilityNodeInfo.CHECKED_STATE_TRUE
                            : AccessibilityNodeInfo.CHECKED_STATE_FALSE;
            assertThat(info.getChecked()).isEqualTo(expectedState);
        } else {
            assertThat(isLegacyChecked(info)).isEqualTo(expected);
        }
    }

    @SuppressWarnings("deprecation") // isChecked is the only checked getter on API 21–35.
    private static boolean isLegacyChecked(final AccessibilityNodeInfo info) {
        return info.isChecked();
    }

    static CheckedIds checkedIdsOf(final long... ids) {
        final Set<Long> set = new LinkedHashSet<>(ids.length);
        for (final long id : ids) set.add(id);
        return CheckedIds.capture(set);
    }

    Rows selectAllRows(final int count, final int step) {
        mList.clearChoices();
        final Rows rows = new Rows();
        for (int pos = 0; pos < count; pos++) {
            rows.mIds.add(1 + pos * step);
        }
        mList.setAdapter(rows);
        layout();
        selectAllOn(mList);
        assertThat(mList.getCheckedItemIds()).hasSize(count);
        return rows;
    }

    static void selectAllOn(final ListView<BaseAdapter> list) {
        final KeyEvent selectAll =
                new KeyEvent(
                        KEY_EVENT_DOWN_TIME,
                        KEY_EVENT_TIME,
                        KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_A,
                        0,
                        KeyEvent.META_CTRL_ON);
        assertThat(list.dispatchKeyEvent(selectAll)).isTrue();
    }

    boolean dispatchKey(final int keyCode, final int modifiers) {
        final KeyEvent event =
                new KeyEvent(
                        KEY_EVENT_DOWN_TIME,
                        KEY_EVENT_TIME,
                        KeyEvent.ACTION_DOWN,
                        keyCode,
                        0,
                        modifiers);
        return mList.dispatchKeyEvent(event);
    }

    SparseArray<Parcelable> saveStateWithinBudget() {
        final SparseArray<Parcelable> state = new SparseArray<>();
        mList.saveHierarchyState(state);
        final int viewId = mList.getId();
        final CheckedItemsState selection = (CheckedItemsState) state.get(viewId);
        final Parcel parcel = Parcel.obtain();
        try {
            selection.writeToParcel(parcel, 0);
            assertThat(parcel.dataSize()).isLessThan(MAX_VIEW_STATE_BYTES);
            parcel.setDataPosition(0);
            state.put(viewId, CheckedItemsState.CREATOR.createFromParcel(parcel));
        } finally {
            parcel.recycle();
        }
        return state;
    }

    static SparseArray<Parcelable> roundTripHierarchyWithinBudget(
            final SparseArray<Parcelable> source, final int maxBytes) {
        final Parcel parcel = Parcel.obtain();
        try {
            final int count = source.size();
            parcel.writeInt(count);
            for (int index = 0; index < count; index++) {
                parcel.writeInt(source.keyAt(index));
                final CheckedItemsState item = (CheckedItemsState) source.valueAt(index);
                item.writeToParcel(parcel, 0);
            }
            assertThat(parcel.dataSize()).isLessThan(maxBytes);
            parcel.setDataPosition(0);
            final int restoredCount = parcel.readInt();
            final SparseArray<Parcelable> restored = new SparseArray<>(restoredCount);
            final ClassLoader loader = CheckedItemsState.class.getClassLoader();
            for (int index = 0; index < restoredCount; index++) {
                final int key = parcel.readInt();
                final CheckedItemsState item =
                        CheckedItemsState.CREATOR.createFromParcel(parcel, loader);
                restored.put(key, item);
            }
            return restored;
        } finally {
            parcel.recycle();
        }
    }

    SparseArray<Parcelable> saveState() {
        final SparseArray<Parcelable> state = new SparseArray<>();
        mList.saveHierarchyState(state);
        final int viewId = mList.getId();
        final CheckedItemsState selection = (CheckedItemsState) state.get(viewId);
        state.put(viewId, roundTripState(selection));
        return state;
    }

    static CheckedItemsState roundTripState(final CheckedItemsState selection) {
        final Parcel parcel = Parcel.obtain();
        try {
            selection.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return CheckedItemsState.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }

    void recreate(final BaseAdapter adapter) {
        final SparseArray<Parcelable> state = saveState();
        restoreStateOntoNewList(adapter, state);
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
    }

    void restoreStateOntoNewList(final BaseAdapter adapter, final SparseArray<Parcelable> state) {
        mRoot.removeView(mList);
        attach(adapter);
        mChanges.reset();
        mTimeline.clear();
        mList.setOnCheckedItemsChangedListener(mChanges);
        mList.restoreHierarchyState(state);
    }

    void attach(final BaseAdapter adapter) {
        final View view =
                View.inflate(mRoot.getContext(), R.layout.surface_vertical_list_view, null);
        mList = view.findViewById(R.id.surface_vertical_list_view);
        mList.setAdapter(adapter);
        mList.setAccessibilityDelegate(mAccessibilityEvents);
        mRoot.addView(mList, new FrameLayout.LayoutParams(SIDE, SIDE));
        layout();
    }

    void layout() {
        layoutView(mList);
    }

    static void layoutView(final View view) {
        ParchmentViewTestFixtures.layoutExactly(view, SIDE, SIDE);
    }

    static List<Integer> buildLargeIds() {
        final List<Integer> ids = new ArrayList<>(LARGE_COUNT);
        for (int index = 0; index < LARGE_COUNT; index++) {
            ids.add(LARGE_BASE_ID + index);
        }
        ids.set(FIRST_CHECKED_INDEX, 11);
        ids.set(SECOND_CHECKED_INDEX, 15);
        return ids;
    }

    static Rows rowsOf(final Integer... ids) {
        final Rows rows = new Rows();
        rows.mIds.addAll(Arrays.asList(ids));
        return rows;
    }

    static View row(final View recycled, final ViewGroup parent) {
        if (recycled != null) return recycled;
        final View view = new View(parent.getContext());
        view.setLayoutParams(new ViewGroup.LayoutParams(ROW, ROW));
        return view;
    }

    static final class ContentEvents extends View.AccessibilityDelegate {
        final List<String> mTimeline;

        ContentEvents(final List<String> timeline) {
            mTimeline = timeline;
        }

        @Override
        public void sendAccessibilityEvent(final View host, final int eventType) {
            if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
                mTimeline.add(EVENT_WINDOW_CONTENT_CHANGED);
            }
            super.sendAccessibilityEvent(host, eventType);
        }
    }

    static final class Changes implements AbstractAdapterView.OnCheckedItemsChangedListener {
        final List<String> mTimeline;
        final List<Integer> mCounts = new ArrayList<>();

        Changes(final List<String> timeline) {
            mTimeline = timeline;
        }

        @Override
        public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> host) {
            final int count = host.getCheckedItemIds().length;
            mCounts.add(count);
            mTimeline.add(EVENT_LISTENER_PREFIX + count);
        }

        void reset() {
            mCounts.clear();
        }
    }

    static final class PlainRows extends BaseAdapter {
        final List<Integer> mIds = new ArrayList<>();
        boolean mStable = true;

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
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return row(recycled, parent);
        }
    }

    static final class Rows extends IncrementalAdapter {
        final List<Integer> mIds = new ArrayList<>();
        final Set<Integer> mDisabledPositions = new HashSet<>();
        int mGetItemIdCalls;

        void insert(final Integer... ids) {
            final int start = mIds.size();
            mIds.addAll(Arrays.asList(ids));
            notifyItemRangeInserted(start, ids.length);
        }

        @Override
        public boolean isEnabled(final int position) {
            return !mDisabledPositions.contains(position);
        }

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
            mGetItemIdCalls++;
            return getItem(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return row(recycled, parent);
        }
    }

    static final class IndexedRows extends IncrementalAdapter implements StableIdLookup {
        final List<Integer> mIds = new ArrayList<>();
        final Map<Long, Integer> mIndex = new HashMap<>();
        final Map<Long, Integer> mLookupsById = new HashMap<>();
        int mLookupCalls;
        int mGetItemIdCalls;

        void resetCounts() {
            mLookupCalls = 0;
            mGetItemIdCalls = 0;
            mLookupsById.clear();
        }

        int lookupCountFor(final long id) {
            final Integer count = mLookupsById.get(id);
            return count == null ? 0 : count;
        }

        void insertAll(final List<Integer> items) {
            final int start = mIds.size();
            mIds.addAll(items);
            rebuildIndex();
            notifyItemRangeInserted(start, items.size());
        }

        void insertAt(final int index, final int id) {
            mIds.add(index, id);
            rebuildIndex();
            notifyItemRangeInserted(index, 1);
        }

        void move(final int from, final int to) {
            final Integer item = mIds.remove(from);
            mIds.add(to, item);
            rebuildIndex();
            notifyItemRangeMoved(from, to, 1);
        }

        void removeAt(final int index) {
            mIds.remove(index);
            rebuildIndex();
            notifyItemRangeRemoved(index, 1);
        }

        void rebuildIndex() {
            mIndex.clear();
            for (int index = 0; index < mIds.size(); index++) {
                mIndex.put((long) mIds.get(index), index);
            }
        }

        @Override
        public int positionForStableId(final long id) {
            mLookupCalls++;
            final Integer existing = mLookupsById.get(id);
            mLookupsById.put(id, existing == null ? 1 : existing + 1);
            final Integer position = mIndex.get(id);
            return position == null ? LayoutManager.INVALID_POSITION : position;
        }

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
            mGetItemIdCalls++;
            return getItem(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return row(recycled, parent);
        }
    }

    static final class Immediate implements Executor {
        @Override
        public void execute(final Runnable work) {
            work.run();
        }
    }

    static final class QueuedExecutor implements Executor {
        final List<Runnable> mTasks = new ArrayList<>();

        @Override
        public void execute(final Runnable work) {
            mTasks.add(work);
        }

        void runNext() {
            assertThat(mTasks).isNotEmpty();
            mTasks.remove(0).run();
        }
    }

    static final class Snapshots extends AsyncListAdapter<Integer> {
        int mStableIdCalls;

        Snapshots(final Executor executor) {
            super(executor);
        }

        @Override
        protected long getStableId(final Integer item) {
            mStableIdCalls++;
            return item;
        }

        @Override
        protected boolean areContentsTheSame(final Integer previous, final Integer next) {
            return previous.equals(next);
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return row(recycled, parent);
        }
    }

    static final class ArithmeticCatalog extends IncrementalAdapter implements StableIdLookup {
        final int mCount;
        final int mStep;

        ArithmeticCatalog(final int count, final int step) {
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
            return 1L + (long) position * mStep;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int positionForStableId(final long stableId) {
            final long delta = stableId - 1L;
            if (delta < 0L || delta % mStep != 0L) return LayoutManager.INVALID_POSITION;
            final long position = delta / mStep;
            return position < mCount ? (int) position : LayoutManager.INVALID_POSITION;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return row(recycled, parent);
        }
    }
}
