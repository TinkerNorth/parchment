// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade;

import static test.parchment.upgrade.JavaContractProbe.check;

import android.app.Activity;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Collections;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AsyncListAdapter;
import mobi.parchment.widget.adapterview.AsyncListAdapter.SubmitOutcome;
import mobi.parchment.widget.adapterview.NestedFlingConnection;
import mobi.parchment.widget.adapterview.OnItemGestureListener;
import mobi.parchment.widget.adapterview.WorkloadHintSink;
import mobi.parchment.widget.adapterview.listview.ListView;

final class CandidateCallbacks {
    private static final int ROW_HEIGHT = 60;
    private static final int MAX_FLING_ITEMS = 3;
    private static final int SNAP_DURATION_MS = 250;
    private static final int VIEWPORT_WIDTH = 360;
    private static final int VIEWPORT_HEIGHT = 256;
    private static final int PREFETCH_COUNT = 2;
    private static final int RESET_ANCHOR_POSITION = 7;
    private static final int RESET_ANCHOR_TOP = -13;
    private static final float FLING_FROM_Y = 220f;
    private static final float FLING_TO_Y = 40f;
    private static final int FLING_STEPS = 5;
    private static final long FLING_STEP_MILLIS = 8L;

    private CandidateCallbacks() {}

    static void verify(final Activity activity) {
        verifySubmissions();
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final ListView<Rows> list = JavaContractProbe.inflateVerticalList(activity, host);
        final Rows rows = new Rows(ROW_HEIGHT);
        list.setAdapter(rows);
        host.addView(list);
        JavaContractProbe.measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        verifySnapSettings(list);
        verifySelection(list);
        verifyGpuHints(list);
        verifyHookResetOnAttachedRows(list);
        verifyMove(activity, host);
    }

    private static void verifySubmissions() {
        final JavaContractProbe.DirectExecutor worker = new JavaContractProbe.DirectExecutor();
        final JavaContractProbe.TextAsyncAdapter adapter =
                new JavaContractProbe.TextAsyncAdapter(worker, ROW_HEIGHT);
        final Submission first = new Submission();
        final Submission second = new Submission();
        adapter.submitList(Collections.singletonList("alpha"), first);
        adapter.submitList(Collections.emptyList(), second);
        check(first.mOutcome == SubmitOutcome.SUPERSEDED, "Expected pending list superseded");
        check(second.mOutcome == SubmitOutcome.COMMITTED, "Expected empty list committed");
        check(adapter.getCount() == 0, "Superseded list became visible");
    }

    private static void verifyHookResetOnAttachedRows(final ListView<Rows> list) {
        final FlingParent parent = new FlingParent();
        list.setNestedScrollingEnabled(true);
        list.setNestedFlingConnection(parent);
        list.setItemPrefetchCount(PREFETCH_COUNT);
        Touches.fling(list, true, FLING_FROM_Y, FLING_TO_Y, FLING_STEPS, FLING_STEP_MILLIS);
        check(parent.mStarts == 1, "Expected the installed parent to receive the fling");
        list.scrollToPositionWithOffset(RESET_ANCHOR_POSITION, RESET_ANCHOR_TOP);
        verifyReadingPosition(list);
        list.setItemPrefetchCount(0);
        list.setNestedFlingConnection(null);
        verifyReadingPosition(list);
        Touches.fling(list, true, FLING_FROM_Y, FLING_TO_Y, FLING_STEPS, FLING_STEP_MILLIS);
        check(parent.mStarts == 1, "Disconnected parent received another fling");
    }

    private static void verifyReadingPosition(final ListView<Rows> list) {
        JavaContractProbe.measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final View row = list.getChildAt(0);
        check(row != null, "Expected an attached row");
        final int position = list.getFirstVisiblePosition();
        check(position == RESET_ANCHOR_POSITION, "Lost the reading position");
        final int top = row.getTop();
        check(top == RESET_ANCHOR_TOP, "Lost the first row's offset");
    }

    private static void verifySnapSettings(final ListView<Rows> list) {
        list.setMaxFlingItems(MAX_FLING_ITEMS);
        list.setTapToSnapEnabled(true);
        list.setMaxSnapDurationMillis(SNAP_DURATION_MS);
        check(list.getMaxFlingItems() == MAX_FLING_ITEMS, "Lost fling limit");
        check(list.isTapToSnapEnabled(), "Lost tap-to-snap");
        check(list.getMaxSnapDurationMillis() == SNAP_DURATION_MS, "Lost snap duration");
    }

    private static void verifySelection(final ListView<Rows> list) {
        final Selection listener = new Selection();
        list.setMultiSelectEnabled(true);
        list.addOnCheckedItemsChangedListener(listener);
        list.setItemChecked(0, true);
        check(listener.mCalls == 1, "Missing selection callback");
        list.removeOnCheckedItemsChangedListener(listener);
        list.clearChoices();
        check(listener.mCalls == 1, "Retired listener received a change");
    }

    private static void verifyGpuHints(final ListView<Rows> list) {
        check(list.isAttachedToWindow(), "Detached GPU hint probe");
        check(list.getWindowVisibility() == View.VISIBLE, "GPU probe window is hidden");
        check(list.isShown(), "GPU hint probe is hidden");
        final GpuHints sink = new GpuHints();
        list.setWorkloadHintSink(sink);
        list.setGpuWorkloadHintsEnabled(false);
        list.notifyGpuWorkloadIncrease();
        check(sink.mCalls == 0, "Disabled GPU hint delivered");
        list.setGpuWorkloadHintsEnabled(true);
        list.notifyGpuWorkloadIncrease(0L);
        check(sink.mCalls == 1, "Missing GPU-only burst");
        list.setWorkloadHintSink(null);
    }

    private static void verifyMove(final Activity activity, final FrameLayout host) {
        final ListView<JavaContractProbe.MutableIncrementalAdapter> list =
                JavaContractProbe.inflateVerticalList(activity, host);
        final JavaContractProbe.MutableIncrementalAdapter adapter =
                new JavaContractProbe.MutableIncrementalAdapter(ROW_HEIGHT);
        list.setAdapter(adapter);
        host.removeAllViews();
        host.addView(list);
        JavaContractProbe.measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final String original = adapter.getItem(0);
        check(!list.moveItem(0, 1), "Move accepted without a handler");
        list.setOnItemGestureListener(new Reorder(adapter));
        check(list.moveItem(0, 1), "Expected programmatic move");
        check(original.equals(adapter.getItem(1)), "Moved item lost");
    }

    private static final class FlingParent implements NestedFlingConnection {
        private int mStarts;

        @Override
        public boolean start(final int axis) {
            mStarts++;
            return axis == View.SCROLL_AXIS_VERTICAL;
        }

        @Override
        public int preScroll(final int distance) {
            return 0;
        }

        @Override
        public int scroll(final int consumed, final int unconsumed) {
            return 0;
        }

        @Override
        public void stop() {}
    }

    private static final class Submission implements AsyncListAdapter.OnListSubmittedListener {
        private SubmitOutcome mOutcome;

        @Override
        public void onListSubmitted(final SubmitOutcome outcome) {
            check(mOutcome == null, "Duplicate terminal outcome");
            mOutcome = outcome;
        }
    }

    private static final class Selection
            implements AbstractAdapterView.OnCheckedItemsChangedListener {
        private int mCalls;

        @Override
        public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> host) {
            check(host.isItemChecked(0), "Expected checked item in callback");
            mCalls++;
        }
    }

    private static final class GpuHints implements WorkloadHintSink {
        private int mCalls;

        @Override
        public void notifyWorkloadIncrease(
                final boolean cpu, final boolean gpu, final Reason reason) {
            check(!cpu && gpu, "Expected GPU-only burst");
            check(reason == Reason.PROGRAMMATIC_JUMP, "Unexpected default GPU reason");
            mCalls++;
        }
    }

    private static final class Reorder implements OnItemGestureListener {
        private final JavaContractProbe.MutableIncrementalAdapter mAdapter;

        Reorder(final JavaContractProbe.MutableIncrementalAdapter adapter) {
            mAdapter = adapter;
        }

        @Override
        public boolean canDrag(final int position) {
            return position == 0;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            mAdapter.moveItem(from, to);
            return true;
        }

        @Override
        public boolean canSwipe(final int position, final int direction) {
            return false;
        }

        @Override
        public boolean onSwipe(final int position, final int direction) {
            return false;
        }
    }
}
