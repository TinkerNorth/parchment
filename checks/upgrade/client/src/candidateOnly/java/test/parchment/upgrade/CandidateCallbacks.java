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
import mobi.parchment.widget.adapterview.OnItemGestureListener;
import mobi.parchment.widget.adapterview.WorkloadHintSink;
import mobi.parchment.widget.adapterview.listview.ListView;

final class CandidateCallbacks {
    private static final int ROW_HEIGHT = 60;
    private static final int MAX_FLING_ITEMS = 3;
    private static final int SNAP_DURATION_MS = 250;
    private static final int VIEWPORT_WIDTH = 360;
    private static final int VIEWPORT_HEIGHT = 256;

    private CandidateCallbacks() {}

    static void verify(final Activity activity) {
        verifySubmissions();
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final ListView<Rows> list = JavaContractProbe.inflateVerticalList(activity, host);
        list.setAdapter(new Rows(ROW_HEIGHT));
        host.addView(list);
        JavaContractProbe.measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        verifySnapSettings(list);
        verifySelection(list);
        verifyGpuHints(list);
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
