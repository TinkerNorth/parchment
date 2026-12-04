// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.Assert.assertThrows;

import android.os.CancellationSignal;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class ItemPreparationReentryTest {
    private final Rows mRows = new Rows();
    private final ItemPreparations<Key, Integer> mItems = new ItemPreparations<>(mRows);
    private final FrameLayout mHost = new FrameLayout(ApplicationProvider.getApplicationContext());

    @Test
    public void aKeyGetterThatClearsTheQueueCannotScheduleItsDisplacedPrediction() {
        mRows.mOnKey = new Replace(mItems, mRows, true);
        assertThat(predict()).isFalse();
        assertThat(mRows.preparedKeys()).containsExactly(2);
    }

    @Test
    public void aKeyGetterThatPredictsAgainKeepsItsNewerJobAtTheSamePosition() {
        mRows.mOnKey = new Replace(mItems, mRows, false);
        assertThat(predict()).isFalse();
        assertThat(mRows.preparedKeys()).containsExactly(2);
    }

    @Test
    public void equalityThatReplacesAReadyJobCannotReportTheOldResultAsReady() {
        predict();
        mRows.runWorker();
        mRows.mOnEquality = new Replace(mItems, mRows, false);
        assertThat(predict()).isFalse();
        assertThat(mRows.preparedKeys()).containsExactly(1, 2);
    }

    @Test
    public void unequalKeyRetiringThePreviousPredictionLeavesItsReplacementAlone() {
        predict();
        mRows.mRevision = 3;
        mRows.mOnEquality = new Replace(mItems, mRows, true);
        assertThat(predict()).isFalse();
        assertThat(mRows.preparedKeys()).containsExactly(2);
    }

    @Test
    public void equalityClearingTheQueueWithoutReplacementCannotRemoveTheOldSlotTwice() {
        predict();
        mRows.mRevision = 3;
        mRows.mOnEquality = new Clear(mItems);
        assertThat(predict()).isFalse();
        assertThat(mRows.preparedKeys()).isEmpty();
    }

    @Test
    public void aFinalKeyGetterThatClearsAndReplacesTheQueueCannotBindTheRetiredJob() {
        predict();
        mRows.runWorker();
        mRows.mOnKey = new Replace(mItems, mRows, true);
        assertThat(demand()).isNull();
        mRows.runWorker();
        assertThat(demand().getTag()).isEqualTo(2);
    }

    @Test
    public void aFinalKeyGetterThatPredictsANewerJobCannotBindTheOldContent() {
        predict();
        mRows.runWorker();
        mRows.mOnKey = new Replace(mItems, mRows, false);
        assertThat(demand()).isNull();
        mRows.runWorker();
        assertThat(demand().getTag()).isEqualTo(2);
    }

    @Test
    public void equalityDuringFinalValidationCannotBindRetiredContent() {
        predict();
        mRows.runWorker();
        mRows.mOnEquality = new Replace(mItems, mRows, false);
        assertThat(demand()).isNull();
        mRows.runWorker();
        assertThat(demand().getTag()).isEqualTo(2);
    }

    @Test
    public void nestedDemandDuringFinalValidationCannotBindTheSameCompletedJobTwice() {
        predict();
        mRows.runWorker();
        final Demand nested = new Demand(mItems, mHost);
        mRows.mOnKey = nested;
        final View outer = demand();
        assertThat(nested.mBound).isNull();
        assertThat(outer.getTag()).isEqualTo(1);
        assertThat(mRows.mBinds).isOne();
    }

    @Test
    public void aFailingFinalEqualityDiscardsTheClaimAndPropagatesTheApplicationError() {
        predict();
        mRows.runWorker();
        mRows.mOnEquality = new FailingEquality();
        final Demand request = new Demand(mItems, mHost);
        assertThat(assertThrows(IllegalStateException.class, request)).hasMessage("key failure");
        assertThat(demand()).isNull();
        predict();
        mRows.runWorker();
        assertThat(demand().getTag()).isEqualTo(1);
    }

    @Test
    public void cancellationDuringClearCanEnqueueNewWorkThatSurvivesTheClear() {
        predict();
        mRows.runWorker();
        mRows.mSignal.setOnCancelListener(new Replace(mItems, mRows, false));
        mItems.clear();
        mRows.runWorker();
        assertThat(demand().getTag()).isEqualTo(2);
    }

    @Test
    public void replacingTheRecyclerAdapterFromFinalEqualitySkipsTheRetiredBinder() {
        final AdapterViewManager recycler = new AdapterViewManager();
        recycler.setAdapter(mRows);
        recycler.setItemPrefetchEnabled(true);
        recycler.recycle(recycler.getView(mHost, 0, 100, 40));
        assertThat(recycler.prefetch(mHost, 1, 100, 40, Long.MAX_VALUE)).isTrue();
        mRows.runWorker();
        final Rows replacement = new Rows();
        mRows.mOnEquality = new InstallRows(recycler, replacement);

        final View bound = recycler.getView(mHost, 1, 100, 40);

        assertThat(bound.getTag()).isSameAs(replacement);
        assertThat(mRows.mBinds).isZero();
    }

    private boolean predict() {
        return mItems.readyForView(0, 100, 40);
    }

    private View demand() {
        return mItems.bindIfReady(0, 100, 40, null, mHost);
    }

    private static final class Demand implements Runnable, ThrowingRunnable {
        private final ItemPreparations<Key, Integer> mItems;
        private final ViewGroup mHost;
        private View mBound;

        Demand(final ItemPreparations<Key, Integer> items, final ViewGroup host) {
            mItems = items;
            mHost = host;
        }

        @Override
        public void run() {
            mBound = mItems.bindIfReady(0, 100, 40, null, mHost);
        }
    }

    private static final class InstallRows implements Runnable {
        private final AdapterViewManager mRecycler;
        private final Rows mRows;

        InstallRows(final AdapterViewManager recycler, final Rows rows) {
            mRecycler = recycler;
            mRows = rows;
        }

        @Override
        public void run() {
            mRecycler.setAdapter(mRows);
        }
    }

    private static final class FailingEquality implements Runnable {
        @Override
        public void run() {
            throw new IllegalStateException("key failure");
        }
    }

    private static final class Clear implements Runnable {
        private final ItemPreparations<Key, Integer> mItems;

        Clear(final ItemPreparations<Key, Integer> items) {
            mItems = items;
        }

        @Override
        public void run() {
            mItems.clear();
        }
    }

    private static final class Replace implements Runnable, CancellationSignal.OnCancelListener {
        private final ItemPreparations<Key, Integer> mItems;
        private final Rows mRows;
        private final boolean mClear;

        Replace(final ItemPreparations<Key, Integer> items, final Rows rows, final boolean clear) {
            mItems = items;
            mRows = rows;
            mClear = clear;
        }

        @Override
        public void onCancel() {
            run();
        }

        @Override
        public void run() {
            if (mClear) mItems.clear();
            mRows.mRevision = 2;
            mItems.readyForView(0, 100, 40);
        }
    }

    private static final class Key {
        private final Rows mRows;
        private final int mRevision;

        Key(final Rows rows) {
            mRows = rows;
            mRevision = rows.mRevision;
        }

        @Override
        public boolean equals(final Object other) {
            final Runnable callback = mRows.mOnEquality;
            if (callback != null) {
                mRows.mOnEquality = null;
                callback.run();
            }
            return other instanceof Key && ((Key) other).mRevision == mRevision;
        }

        @Override
        public int hashCode() {
            return mRevision;
        }
    }

    private static final class Rows extends BaseAdapter
            implements ItemContentAdapter<Key, Integer>, Executor {
        private final ArrayDeque<Runnable> mWorkers = new ArrayDeque<>();
        private final List<Integer> mPrepared = new ArrayList<>();
        private int mRevision = 1;
        private int mBinds;
        private Runnable mOnKey;
        private Runnable mOnEquality;
        private CancellationSignal mSignal;

        @Override
        public int getCount() {
            return 2;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View row = convert == null ? new View(parent.getContext()) : convert;
            row.setTag(this);
            return row;
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return this;
        }

        @Override
        public void execute(final Runnable worker) {
            mWorkers.add(worker);
        }

        @Override
        public Key getItemPreparationKey(final int position, final int width, final int height) {
            final Key key = new Key(this);
            if (mOnKey != null) {
                final Runnable callback = mOnKey;
                mOnKey = null;
                callback.run();
            }
            return key;
        }

        @Override
        public Integer prepareItemContent(final Key key, final CancellationSignal signal) {
            mSignal = signal;
            mPrepared.add(key.mRevision);
            return key.mRevision;
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View convert,
                final ViewGroup parent,
                final Integer content) {
            mBinds++;
            final View bound = new View(parent.getContext());
            bound.setTag(content);
            return bound;
        }

        List<Integer> preparedKeys() {
            if (!mWorkers.isEmpty()) runWorker();
            return mPrepared;
        }

        void runWorker() {
            assertThat(mWorkers).hasSize(1);
            final Thread worker = new Thread(mWorkers.remove());
            worker.start();
            try {
                worker.join(5000);
            } catch (final InterruptedException interrupted) {
                throw new AssertionError(interrupted);
            }
            assertThat(worker.isAlive()).isFalse();
        }
    }
}
