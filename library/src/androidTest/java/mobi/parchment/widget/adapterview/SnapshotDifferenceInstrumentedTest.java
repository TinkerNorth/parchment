// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.os.Debug;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import androidx.recyclerview.widget.DiffUtil;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class SnapshotDifferenceInstrumentedTest {
    private static final int COUNT = 512;
    private static final String TAG = "ParchmentSnapshot";

    @Test
    public void stableIdMapAndAndroidxEditScriptAgreeOnEverySurvivingIdentity() {
        final List<Integer> original = new ArrayList<>(COUNT);
        for (int id = 0; id < COUNT; id++) original.add(id);
        final List<Integer> sparse = new ArrayList<>(original);
        sparse.remove(23);
        sparse.add(30, COUNT);
        Collections.swap(sparse, 4, 430);
        final List<Integer> reversed = new ArrayList<>(original);
        Collections.reverse(reversed);
        for (int iteration = 0; iteration < 3; iteration++) {
            compare(original, sparse, "sparse");
            compare(original, reversed, "reverse");
        }
    }

    private static void compare(
            final List<Integer> original, final List<Integer> next, final String workload) {
        final Tasks tasks = new Tasks();
        final Rows rows = new Rows(tasks);
        final Changes changes = new Changes();
        rows.registerDataSetObserver(changes);
        submit(rows, tasks, original);
        rows.mIdReads = 0;
        rows.mContentReads = 0;
        final long nativeCpu = submit(rows, tasks, next);
        final Reference reference = new Reference(original, next);
        final long start = Debug.threadCpuTimeNanos();
        final DiffUtil.DiffResult script = DiffUtil.calculateDiff(reference, true);
        final long scriptCpu = Debug.threadCpuTimeNanos() - start;
        assertEquals(2, changes.mPublications);
        assertEquals(next.size(), rows.mIdReads);
        for (int index = 0; index < original.size(); index++) {
            final int expected = next.indexOf(original.get(index));
            assertEquals(expected, changes.mUpdate.mapPosition(index));
            assertEquals(expected, script.convertOldPositionToNew(index));
        }
        Log.i(
                TAG,
                workload
                        + " native_ids="
                        + rows.mIdReads
                        + " native_contents="
                        + rows.mContentReads
                        + " native_worker_cpu_ns="
                        + nativeCpu
                        + " diff_id_pairs="
                        + reference.mIdComparisons
                        + " diff_contents="
                        + reference.mContentComparisons
                        + " diff_worker_cpu_ns="
                        + scriptCpu);
    }

    private static long submit(final Rows rows, final Tasks tasks, final List<Integer> next) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(new Submit(rows, next));
        final Runnable comparison = tasks.mWork;
        assertNotNull(comparison);
        tasks.mWork = null;
        final long start = Debug.threadCpuTimeNanos();
        comparison.run();
        final long cpu = Debug.threadCpuTimeNanos() - start;
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        return cpu;
    }

    private static final class Tasks implements Executor {
        private volatile Runnable mWork;

        @Override
        public void execute(final Runnable work) {
            mWork = work;
        }
    }

    private static final class Submit implements Runnable {
        private final Rows mRows;
        private final List<Integer> mItems;

        Submit(final Rows rows, final List<Integer> items) {
            mRows = rows;
            mItems = items;
        }

        @Override
        public void run() {
            mRows.submitList(mItems);
        }
    }

    private static final class Changes extends ItemUpdateObserver {
        private int mPublications;
        private AdapterUpdate mUpdate;

        @Override
        void onItemsUpdated(final AdapterUpdate update) {
            mPublications++;
            mUpdate = update;
        }
    }

    private static final class Rows extends AsyncListAdapter<Integer> {
        private int mIdReads;
        private int mContentReads;

        Rows(final Executor executor) {
            super(executor);
        }

        @Override
        protected long getStableId(final Integer item) {
            mIdReads++;
            return item;
        }

        @Override
        protected boolean areContentsTheSame(final Integer previous, final Integer next) {
            mContentReads++;
            return previous.equals(next);
        }

        @Override
        public View getView(final int position, final View view, final ViewGroup parent) {
            throw new AssertionError("A worker comparison bound a row");
        }
    }

    private static final class Reference extends DiffUtil.Callback {
        private final List<Integer> mOld, mNew;
        private int mIdComparisons, mContentComparisons;

        Reference(final List<Integer> oldItems, final List<Integer> newItems) {
            mOld = oldItems;
            mNew = newItems;
        }

        @Override
        public int getOldListSize() {
            return mOld.size();
        }

        @Override
        public int getNewListSize() {
            return mNew.size();
        }

        @Override
        public boolean areItemsTheSame(final int oldPosition, final int newPosition) {
            mIdComparisons++;
            return mOld.get(oldPosition).equals(mNew.get(newPosition));
        }

        @Override
        public boolean areContentsTheSame(final int oldPosition, final int newPosition) {
            mContentComparisons++;
            return mOld.get(oldPosition).equals(mNew.get(newPosition));
        }
    }
}
