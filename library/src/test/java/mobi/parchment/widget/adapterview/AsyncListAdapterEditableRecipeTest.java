// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.database.DataSetObserver;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class AsyncListAdapterEditableRecipeTest {
    private static final int HOST_WIDTH = 320;
    private static final int HOST_HEIGHT = 240;
    private static final int ROW_HEIGHT = 60;
    private static final String BADGE_PAYLOAD = "badge";

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private ListView<IncrementalAdapter> mList;
    private QueueExecutor mWorker;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mWorker = new QueueExecutor();
        mList =
                View.inflate(mActivity, R.layout.surface_vertical_list_view, null)
                        .findViewById(R.id.surface_vertical_list_view);
        final FrameLayout root = new FrameLayout(mActivity);
        mActivity.setContentView(root);
        root.addView(mList, HOST_WIDTH, HOST_HEIGHT);
        measureAndLayout();
    }

    @After
    public void tearDown() {
        mController.close();
    }

    @Test
    public void partialPayloadUpdatesAttachedRowInPlaceWhileNullPayloadTriggersFullRebind() {
        final EditableAdapter adapter = new EditableAdapter(mWorker);
        mList.setAdapter(adapter);
        commit(
                adapter,
                new EditableEntry(100L, "Alpha", 1),
                new EditableEntry(101L, "Beta", 2),
                new EditableEntry(102L, "Gamma", 3));

        final View row0 = mList.getChildAt(0);
        final View row1 = mList.getChildAt(1);
        final View row2 = mList.getChildAt(2);
        adapter.resetCounters();

        // Badge-only update produces a non-null payload -> partial bind in place, zero full bind.
        commit(
                adapter,
                new EditableEntry(100L, "Alpha", 9),
                new EditableEntry(101L, "Beta", 2),
                new EditableEntry(102L, "Gamma", 3));

        assertThat(mList.getChildAt(0)).isSameAs(row0);
        assertThat(mList.getChildAt(1)).isSameAs(row1);
        assertThat(mList.getChildAt(2)).isSameAs(row2);
        assertThat(adapter.mPartialBindIds).containsExactly(100L);
        assertThat(adapter.mFullBindIds).isEmpty();
        assertThat(((TextView) row0).getText().toString()).isEqualTo("Alpha #9");

        // Title change returns null payload -> full rebind ONLY for changed row; siblings stay
        // untouched.
        adapter.resetCounters();
        commit(
                adapter,
                new EditableEntry(100L, "Alpha", 9),
                new EditableEntry(101L, "Beta Renamed", 2),
                new EditableEntry(102L, "Gamma", 3));

        assertThat(adapter.mPartialBindIds).isEmpty();
        assertThat(adapter.mFullBindIds).containsExactly(101L);
        assertThat(((TextView) mList.getChildAt(1)).getText().toString())
                .isEqualTo("Beta Renamed #2");
    }

    @Test
    public void multiSelectionPreservesCheckedStableIdsAcrossInsertMoveAndPrunesOnRemoval() {
        final EditableAdapter adapter = new EditableAdapter(mWorker);
        mList.setAdapter(adapter);
        commit(
                adapter,
                new EditableEntry(100L, "A", 0),
                new EditableEntry(101L, "B", 0),
                new EditableEntry(102L, "C", 0),
                new EditableEntry(103L, "D", 0));

        final CheckedRecorder recorder = new CheckedRecorder();
        mList.setMultiSelectEnabled(true);
        mList.setOnCheckedItemsChangedListener(recorder);
        mList.setItemChecked(1, true);
        mList.setItemChecked(3, true);
        assertThat(mList.getCheckedItemIds()).containsExactlyInAnyOrder(101L, 103L);
        final int beforeEdits = recorder.mCount;

        // Prepend two items: checked stable IDs shift to positions 3 and 5 cleanly.
        commit(
                adapter,
                new EditableEntry(98L, "Pre1", 0),
                new EditableEntry(99L, "Pre2", 0),
                new EditableEntry(100L, "A", 0),
                new EditableEntry(101L, "B", 0),
                new EditableEntry(102L, "C", 0),
                new EditableEntry(103L, "D", 0));
        assertThat(mList.isItemChecked(3)).isTrue();
        assertThat(mList.isItemChecked(5)).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactlyInAnyOrder(101L, 103L);

        // Move checked item 103L to position 0: selection moves with its stable ID.
        commit(
                adapter,
                new EditableEntry(103L, "D", 0),
                new EditableEntry(98L, "Pre1", 0),
                new EditableEntry(99L, "Pre2", 0),
                new EditableEntry(100L, "A", 0),
                new EditableEntry(101L, "B", 0),
                new EditableEntry(102L, "C", 0));
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(4)).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactlyInAnyOrder(101L, 103L);

        // Remove checked item 101L: pruned from checked set and listener notified.
        commit(
                adapter,
                new EditableEntry(103L, "D", 0),
                new EditableEntry(98L, "Pre1", 0),
                new EditableEntry(99L, "Pre2", 0),
                new EditableEntry(100L, "A", 0),
                new EditableEntry(102L, "C", 0));
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactly(103L);
        assertThat(recorder.mCount).isGreaterThan(beforeEdits);
    }

    @Test
    public void prependingItemsPreservesClippedSignedViewportEdgeOffset() {
        final EditableAdapter adapter = new EditableAdapter(mWorker);
        mList.setAdapter(adapter);
        final List<EditableEntry> initial = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            initial.add(new EditableEntry(100L + i, "Row " + i, 0));
        }
        commitList(adapter, initial);

        mList.scrollToPositionWithOffset(4, -27);
        measureAndLayout();
        final ViewportState before = mList.getViewportState();
        assertThat(before.getFirstVisiblePosition()).isEqualTo(4);
        assertThat(before.getFirstVisibleEdgePixels()).isEqualTo(-27);
        assertThat(mList.getChildAt(0).getTop()).isEqualTo(-27);

        // Prepend 3 items ahead of the clipped anchor (ID 104L).
        final List<EditableEntry> prepended = new ArrayList<>();
        prepended.add(new EditableEntry(97L, "New -3", 0));
        prepended.add(new EditableEntry(98L, "New -2", 0));
        prepended.add(new EditableEntry(99L, "New -1", 0));
        prepended.addAll(initial);
        commitList(adapter, prepended);

        final ViewportState after = mList.getViewportState();
        assertThat(adapter.positionForStableId(104L)).isEqualTo(7);
        assertThat(after.getFirstVisiblePosition()).isEqualTo(7);
        assertThat(after.getFirstVisibleEdgePixels()).isEqualTo(-27);
        assertThat(mList.getChildAt(0).getTop()).isEqualTo(-27);
    }

    @Test
    public void listenerRemovalAndAdapterDetachStopCallbacksAndUnregisterObservers() {
        final EditableAdapter adapter = new EditableAdapter(mWorker);
        mList.setAdapter(adapter);
        commit(
                adapter,
                new EditableEntry(1L, "One", 0),
                new EditableEntry(2L, "Two", 0),
                new EditableEntry(3L, "Three", 0),
                new EditableEntry(4L, "Four", 0),
                new EditableEntry(5L, "Five", 0));
        assertThat(adapter.mObserverCount).isEqualTo(1);

        final ViewportRecorder viewportRecorder = new ViewportRecorder();
        final CheckedRecorder checkedRecorder = new CheckedRecorder();
        mList.addOnViewportChangedListener(viewportRecorder);
        mList.setMultiSelectEnabled(true);
        mList.setOnCheckedItemsChangedListener(checkedRecorder);

        mList.scrollByPixels(20);
        measureAndLayout();
        mList.setItemChecked(0, true);
        assertThat(viewportRecorder.mStates).isNotEmpty();
        assertThat(checkedRecorder.mCount).isEqualTo(1);

        // Remove both listeners and verify zero stale callbacks.
        final int viewportCount = viewportRecorder.mStates.size();
        final int checkedCount = checkedRecorder.mCount;
        mList.removeOnViewportChangedListener(viewportRecorder);
        mList.setOnCheckedItemsChangedListener(null);

        mList.scrollByPixels(20);
        measureAndLayout();
        mList.setItemChecked(1, true);
        assertThat(viewportRecorder.mStates).hasSize(viewportCount);
        assertThat(checkedRecorder.mCount).isEqualTo(checkedCount);

        // Detaching the adapter clears its registered DataSetObserver cleanly.
        mList.setAdapter(null);
        assertThat(adapter.mObserverCount).isZero();
    }

    @Test
    public void sectionedHeadersAndEditableAsyncBodyCoordinatePayloadsSelectionAndAnchors() {
        final HeaderSectionAdapter pinnedHeader = new HeaderSectionAdapter(1_000L, "Pinned");
        final EditableAdapter body1 = new EditableAdapter(mWorker);
        final HeaderSectionAdapter archiveHeader = new HeaderSectionAdapter(2_000L, "Archive");
        final EditableAdapter body2 = new EditableAdapter(mWorker);

        final SectionAdapter sections =
                new SectionAdapter(
                        4,
                        SectionAdapter.StableIdMode.SHARED,
                        SectionAdapter.ViewTypeMode.ISOLATED);
        sections.insertSection(0, pinnedHeader);
        sections.insertSection(1, body1);
        sections.insertSection(2, archiveHeader);
        sections.insertSection(3, body2);

        mList.setAdapter(sections);
        commit(
                body1,
                new EditableEntry(10L, "Pin 1", 1),
                new EditableEntry(11L, "Pin 2", 2),
                new EditableEntry(12L, "Pin 3", 3));
        commit(
                body2,
                new EditableEntry(20L, "Arc 1", 1),
                new EditableEntry(21L, "Arc 2", 2),
                new EditableEntry(22L, "Arc 3", 3),
                new EditableEntry(23L, "Arc 4", 4),
                new EditableEntry(24L, "Arc 5", 5),
                new EditableEntry(25L, "Arc 6", 6));

        assertThat(sections.getCount()).isEqualTo(11);
        assertThat(sections.getItemViewType(0)).isNotEqualTo(sections.getItemViewType(1));
        assertThat(sections.positionForStableId(2_000L)).isEqualTo(4);
        assertThat(sections.positionForStableId(21L)).isEqualTo(6);

        // Partial payload in Body 1 updates row in place without rebinding Header 0.
        pinnedHeader.mBindCount = 0;
        body1.resetCounters();
        commit(
                body1,
                new EditableEntry(10L, "Pin 1", 1),
                new EditableEntry(11L, "Pin 2", 42),
                new EditableEntry(12L, "Pin 3", 3));
        assertThat(body1.mPartialBindIds).containsExactly(11L);
        assertThat(body1.mFullBindIds).isEmpty();
        assertThat(pinnedHeader.mBindCount).isZero();

        // Check item 21L in Body 2, scroll to Archive item 20L at signed edge -19, then prepend
        // into Body 1.
        mList.setMultiSelectEnabled(true);
        mList.setItemChecked(6, true);
        mList.scrollToPositionWithOffset(5, -19);
        measureAndLayout();
        assertThat(mList.getViewportState().getFirstVisiblePosition()).isEqualTo(5);
        assertThat(mList.getViewportState().getFirstVisibleEdgePixels()).isEqualTo(-19);

        commit(
                body1,
                new EditableEntry(9L, "Pin 0", 0),
                new EditableEntry(10L, "Pin 1", 1),
                new EditableEntry(11L, "Pin 2", 42),
                new EditableEntry(12L, "Pin 3", 3));

        assertThat(sections.positionForStableId(2_000L)).isEqualTo(5);
        assertThat(sections.positionForStableId(20L)).isEqualTo(6);
        assertThat(sections.positionForStableId(21L)).isEqualTo(7);
        assertThat(mList.isItemChecked(7)).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactly(21L);
        assertThat(mList.getViewportState().getFirstVisiblePosition()).isEqualTo(6);
        assertThat(mList.getViewportState().getFirstVisibleEdgePixels()).isEqualTo(-19);
    }

    private void commit(final EditableAdapter adapter, final EditableEntry... entries) {
        commitList(adapter, Arrays.asList(entries));
    }

    private void commitList(final EditableAdapter adapter, final List<EditableEntry> entries) {
        adapter.submitList(entries);
        mWorker.drain();
        shadowOf(Looper.getMainLooper()).idle();
        measureAndLayout();
    }

    private void measureAndLayout() {
        final int widthSpec =
                View.MeasureSpec.makeMeasureSpec(HOST_WIDTH, View.MeasureSpec.EXACTLY);
        final int heightSpec =
                View.MeasureSpec.makeMeasureSpec(HOST_HEIGHT, View.MeasureSpec.EXACTLY);
        mList.measure(widthSpec, heightSpec);
        mList.layout(0, 0, HOST_WIDTH, HOST_HEIGHT);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class QueueExecutor implements Executor {
        private final List<Runnable> mTasks = new ArrayList<>();

        @Override
        public void execute(final Runnable command) {
            mTasks.add(command);
        }

        private void drain() {
            while (!mTasks.isEmpty()) {
                mTasks.remove(0).run();
            }
        }
    }

    private static final class EditableEntry {
        private final long mId;
        private final String mTitle;
        private final int mBadge;

        private EditableEntry(final long id, final String title, final int badge) {
            mId = id;
            mTitle = title;
            mBadge = badge;
        }
    }

    private static final class EditableAdapter extends AsyncListAdapter<EditableEntry> {
        private final List<Long> mFullBindIds = new ArrayList<>();
        private final List<Long> mPartialBindIds = new ArrayList<>();
        private int mObserverCount;

        private EditableAdapter(final Executor worker) {
            super(worker);
        }

        private void resetCounters() {
            mFullBindIds.clear();
            mPartialBindIds.clear();
        }

        @Override
        public void registerDataSetObserver(final DataSetObserver observer) {
            super.registerDataSetObserver(observer);
            mObserverCount++;
        }

        @Override
        public void unregisterDataSetObserver(final DataSetObserver observer) {
            super.unregisterDataSetObserver(observer);
            mObserverCount--;
        }

        @Override
        protected long getStableId(final EditableEntry item) {
            return item.mId;
        }

        @Override
        protected boolean areContentsTheSame(
                final EditableEntry previous, final EditableEntry next) {
            return previous.mTitle.equals(next.mTitle) && previous.mBadge == next.mBadge;
        }

        @Override
        protected Object getChangePayload(final EditableEntry previous, final EditableEntry next) {
            return previous.mTitle.equals(next.mTitle) ? BADGE_PAYLOAD : null;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final EditableEntry entry = getItem(position);
            mFullBindIds.add(entry.mId);
            final TextView row =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(HOST_WIDTH, ROW_HEIGHT));
            row.setText(entry.mTitle + " #" + entry.mBadge);
            return row;
        }

        @Override
        public View getView(
                final int position, final View view, final ViewGroup parent, final Object payload) {
            if (!BADGE_PAYLOAD.equals(payload) || !(view instanceof TextView)) {
                return getView(position, view, parent);
            }
            final EditableEntry entry = getItem(position);
            mPartialBindIds.add(entry.mId);
            ((TextView) view).setText(entry.mTitle + " #" + entry.mBadge);
            return view;
        }
    }

    private static final class HeaderSectionAdapter extends BaseAdapter {
        private final long mId;
        private final String mTitle;
        private int mBindCount;

        private HeaderSectionAdapter(final long id, final String title) {
            mId = id;
            mTitle = title;
        }

        @Override
        public int getCount() {
            return 1;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public String getItem(final int position) {
            return mTitle;
        }

        @Override
        public long getItemId(final int position) {
            return mId;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBindCount++;
            final TextView header =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(parent.getContext());
            header.setLayoutParams(new ViewGroup.LayoutParams(HOST_WIDTH, ROW_HEIGHT));
            header.setText(mTitle);
            return header;
        }
    }

    private static final class ViewportRecorder implements OnViewportChangedListener {
        private final List<ViewportState> mStates = new ArrayList<>();

        @Override
        public void onViewportChanged(final View host, final ViewportState state) {
            mStates.add(state);
        }
    }

    private static final class CheckedRecorder
            implements AbstractAdapterView.OnCheckedItemsChangedListener {
        private int mCount;

        @Override
        public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> host) {
            mCount++;
        }
    }
}
