// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.database.DataSetObserver;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class AsyncListAdapterTest {
    private final Tasks mTasks = new Tasks();
    private final Labels mLabels = new Labels(mTasks);
    private final Changes mChanges = new Changes();

    @Test
    public void submittedList_isCopiedAndBecomesVisibleOnlyOnMainThreadCommit() {
        final List<String> items = new ArrayList<>(Arrays.asList("apple", "banana"));
        mLabels.submitList(items);
        items.clear();
        assertThat(mLabels.getCount()).isZero();
        mTasks.run(0);
        assertThat(mLabels.getCount()).isZero();
        idle();
        assertThat(mLabels.getCount()).isEqualTo(2);
        assertThat(mLabels.getItem(1)).isEqualTo("banana");
        assertThat(mLabels.getItemId(0)).isEqualTo('a');
        assertThat(mLabels.hasStableIds()).isTrue();
    }

    @Test
    public void olderWorkFinishingLast_cannotReplaceNewerSubmission() {
        mLabels.registerDataSetObserver(mChanges);
        mLabels.submitList(Collections.singletonList("apple"));
        mLabels.submitList(Collections.singletonList("banana"));
        mTasks.run(1);
        mTasks.run(0);
        idle();
        assertThat(mLabels.getItem(0)).isEqualTo("banana");
        assertThat(mChanges.mCount).isEqualTo(1);
    }

    @Test
    public void equalContents_commitNewObjectsWithoutNotifying() {
        mLabels.registerDataSetObserver(mChanges);
        final String first = new String("apple");
        final String next = new String("apple");
        submit(first);
        submit(next);
        assertThat(mLabels.getItem(0)).isSameAs(next);
        assertThat(mChanges.mCount).isEqualTo(1);
    }

    @Test
    public void changedContentComputesThePayloadAndStructuralChangesPublishOnce() {
        mLabels.registerDataSetObserver(mChanges);
        submit("apple", "banana");
        submit("apricot", "banana");
        assertThat(mLabels.mPayloads).containsExactly("apricot");
        submit("banana", "cherry", "apricot");
        assertThat(mChanges.mCount).isEqualTo(3);
        assertThat(mLabels.getItemId(2)).isEqualTo('a');
        submit();
        assertThat(mLabels.getCount()).isZero();
    }

    private void submit(final String... labels) {
        mLabels.submitList(Arrays.asList(labels));
        mTasks.run(0);
        idle();
    }

    private void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class Changes extends DataSetObserver {
        private int mCount;

        @Override
        public void onChanged() {
            mCount++;
        }
    }

    private static final class Tasks implements Executor {
        private final List<Runnable> mPending = new ArrayList<>();

        @Override
        public void execute(final Runnable command) {
            mPending.add(command);
        }

        private void run(final int index) {
            mPending.remove(index).run();
        }
    }

    private static final class Labels extends AsyncListAdapter<String> {
        private final List<String> mPayloads = new ArrayList<>();

        private Labels(final Executor executor) {
            super(executor);
        }

        @Override
        protected long getStableId(final String item) {
            return item.charAt(0);
        }

        @Override
        protected boolean areContentsTheSame(final String previous, final String next) {
            return previous.equals(next);
        }

        @Override
        protected Object getChangePayload(final String previous, final String next) {
            mPayloads.add(next);
            return next;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return new View(parent.getContext());
        }
    }
}
