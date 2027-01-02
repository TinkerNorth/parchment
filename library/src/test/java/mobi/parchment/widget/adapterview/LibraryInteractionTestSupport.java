// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import org.robolectric.Robolectric;

/** Shared host activity, touch helpers, and adapters for interaction and core guard tests. */
final class LibraryInteractionTestSupport {

    Activity mActivity;
    FrameLayout mRoot;

    void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    static Row row(final long id, final String label) {
        return new Row(id, label);
    }

    static void idleMain() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    static void relayout(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.layoutExactly(view, width, height);
        idleMain();
    }

    static void makeWindowVisible(final View view) {
        ParchmentViewTestFixtures.makeWindowVisible(view);
    }

    static void dispatchTouch(
            final View target, final long timeMs, final int action, final float x, final float y) {
        final MotionEvent event = MotionEvent.obtain(timeMs, timeMs, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    static MotionEvent obtainTwoPointerEvent(
            final long downTime,
            final long eventTime,
            final int action,
            final float x0,
            final float y0,
            final float x1,
            final float y1) {
        final MotionEvent.PointerProperties[] props =
                new MotionEvent.PointerProperties[] {
                    new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()
                };
        props[0].id = 0;
        props[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
        props[1].id = 1;
        props[1].toolType = MotionEvent.TOOL_TYPE_FINGER;

        final MotionEvent.PointerCoords[] coords =
                new MotionEvent.PointerCoords[] {
                    new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()
                };
        coords[0].x = x0;
        coords[0].y = y0;
        coords[0].pressure = 1f;
        coords[0].size = 1f;
        coords[1].x = x1;
        coords[1].y = y1;
        coords[1].pressure = 1f;
        coords[1].size = 1f;

        return MotionEvent.obtain(
                downTime, eventTime, action, 2, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0);
    }

    static final class Row {
        final long mId;
        final String mLabel;

        Row(final long id, final String label) {
            mId = id;
            mLabel = label;
        }
    }

    static final class ManualExecutor implements Executor {
        final List<Runnable> mQueue = new ArrayList<>();
        boolean mReject;

        @Override
        public void execute(final Runnable command) {
            if (mReject) throw new RejectedExecutionException("rejected");
            mQueue.add(command);
        }

        void runNext() {
            mQueue.remove(0).run();
        }

        void runAll() {
            while (!mQueue.isEmpty()) {
                mQueue.remove(0).run();
            }
        }
    }

    static final class TestAsyncAdapter extends AsyncListAdapter<Row> {
        TestAsyncAdapter(final Executor worker) {
            super(worker);
        }

        @Override
        protected long getStableId(final Row item) {
            return item.mId;
        }

        @Override
        protected boolean areContentsTheSame(final Row previous, final Row next) {
            return previous.mLabel.equals(next.mLabel);
        }

        @Override
        protected Object getChangePayload(final Row previous, final Row next) {
            return previous.mLabel + "->" + next.mLabel;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 80));
            return view;
        }
    }

    static final class RecordingUpdateObserver extends ItemUpdateObserver {
        AdapterUpdate mLastUpdate;

        @Override
        void onItemsUpdated(final AdapterUpdate update) {
            mLastUpdate = update;
        }
    }

    static final class FixedRowsAdapter extends IncrementalAdapter
            implements FixedItemExtentProvider {
        private final int mCount;
        private final int mExtent;
        private final boolean mStableIds;
        private final int mWidthParam;
        private final int mHeightParam;

        FixedRowsAdapter(final int count, final int extent, final boolean stableIds) {
            this(count, extent, stableIds, ViewGroup.LayoutParams.MATCH_PARENT, extent);
        }

        FixedRowsAdapter(
                final int count,
                final int extent,
                final boolean stableIds,
                final int widthParam,
                final int heightParam) {
            mCount = count;
            mExtent = extent;
            mStableIds = stableIds;
            mWidthParam = widthParam;
            mHeightParam = heightParam;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position + 1000L;
        }

        @Override
        public boolean hasStableIds() {
            return mStableIds;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mExtent;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidthParam, mHeightParam));
            if (mHeightParam > 0) view.setMinimumHeight(mHeightParam);
            if (mWidthParam > 0) view.setMinimumWidth(mWidthParam);
            return view;
        }
    }

    static final class MutableRowsAdapter extends IncrementalAdapter
            implements FixedItemExtentProvider {
        final List<Long> mIds = new ArrayList<>();
        final List<Integer> mDisabledPositions = new ArrayList<>();
        private final int mExtent;
        private long mNextPrependId = -1L;

        MutableRowsAdapter(final int count, final int extent) {
            mExtent = extent;
            for (int i = 0; i < count; i++) {
                mIds.add(1000L + i);
            }
        }

        void prepend(final int count) {
            final List<Long> added = new ArrayList<>(count);
            for (int i = count - 1; i >= 0; i--) {
                added.add(mNextPrependId - i);
            }
            mNextPrependId -= count;
            mIds.addAll(0, added);
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Object getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return mDisabledPositions.isEmpty();
        }

        @Override
        public boolean isEnabled(final int position) {
            return !mDisabledPositions.contains(position);
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mExtent;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mExtent));
            return view;
        }
    }
}
