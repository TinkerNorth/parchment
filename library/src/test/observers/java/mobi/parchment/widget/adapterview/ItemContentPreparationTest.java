// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import android.os.CancellationSignal;
import android.text.PrecomputedText;
import android.text.TextPaint;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class ItemContentPreparationTest {
    private final AdapterViewManager mRecycler = new AdapterViewManager();
    private final FrameLayout mHost = new FrameLayout(ApplicationProvider.getApplicationContext());
    private final Rows mRows = new Rows();
    private static final int WIDTH =
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);
    private static final int HEIGHT =
            View.MeasureSpec.makeMeasureSpec(40, View.MeasureSpec.EXACTLY);

    @Before
    public void attach() {
        mRecycler.setItemViewCacheSize(2);
        mRecycler.setItemPrefetchEnabled(true);
        mRecycler.setAdapter(mRows);
        mRecycler.recycle(mRecycler.getView(mHost, 0, WIDTH, HEIGHT));
        mRows.mBinds = 0;
    }

    private void predict(final int position) {
        mRecycler.prefetch(mHost, position, WIDTH, HEIGHT, Long.MAX_VALUE);
    }

    private View demand(final int position) {
        return mRecycler.getView(mHost, position, WIDTH, HEIGHT);
    }

    private void disablePrefetch() {
        mRecycler.setItemPrefetchEnabled(false);
    }

    @Test
    public void nestedChildPredictionsKeepEqualKeysOnTheirOwnExecutorsAndBinders()
            throws Exception {
        final Rows second = new Rows();
        final SectionAdapter nested = new SectionAdapter(1, false);
        nested.insertSection(0, second);
        final SectionAdapter composite = new SectionAdapter(2, false);
        composite.insertSection(0, mRows);
        composite.insertSection(1, nested);
        mRecycler.setAdapter(composite);
        predict(1);
        predict(11);
        assertThat(mRows.mJobs).hasSize(1);
        assertThat(second.mJobs).hasSize(1);
        second.runWorker();
        assertThat(demand(11).getTag().toString()).isEqualTo("listing 1/0");
        assertThat(second.mBinder).isSameAs(Thread.currentThread());
        assertThat(mRows.mBinder).isNull();
        mRows.runWorker();
        assertThat(demand(1).getTag().toString()).isEqualTo("listing 1/0");
        assertThat(mRows.mBinder).isSameAs(Thread.currentThread());
    }

    @Test
    public void aThirdSectionEvictsTheFirstPredictionAcrossIndependentExecutors() throws Exception {
        final Rows second = new Rows();
        final Rows third = new Rows();
        final SectionAdapter composite = new SectionAdapter(3, false);
        composite.insertSection(0, mRows);
        composite.insertSection(1, second);
        composite.insertSection(2, third);
        mRecycler.setAdapter(composite);
        predict(1);
        predict(11);
        predict(21);
        mRows.runWorker();
        second.runWorker();
        third.runWorker();
        assertThat(mRows.mPrepared).isZero();
        assertThat(demand(1).getTag()).isEqualTo("full");
        assertThat(demand(11).getTag()).isInstanceOf(PrecomputedText.class);
        assertThat(demand(21).getTag()).isInstanceOf(PrecomputedText.class);
    }

    @Test
    public void aRemovedChildCannotSupplyPreparedContentForAnEqualReplacementKey()
            throws Exception {
        final Rows replacement = new Rows();
        final SectionAdapter composite = new SectionAdapter(1, false);
        composite.insertSection(0, mRows);
        mRecycler.setAdapter(composite);
        predict(1);
        mRows.runWorker();
        composite.removeSection(0);
        composite.insertSection(0, replacement);
        assertThat(demand(1).getTag()).isEqualTo("full");
        assertThat(mRows.mBinder).isNull();
        assertThat(replacement.mBinds).isOne();
    }

    @Test
    public void aRejectingChildLeavesTheOtherChildsWorkerAvailableForDemand() throws Exception {
        final Rows rejecting = new Rows();
        rejecting.mReject = true;
        final SectionAdapter sections = new SectionAdapter(2, false);
        sections.insertSection(0, mRows);
        sections.insertSection(1, rejecting);
        mRecycler.setAdapter(sections);
        predict(1);
        predict(11);
        mRows.runWorker();
        assertThat(demand(1).getTag()).isInstanceOf(PrecomputedText.class);
        assertThat(demand(11).getTag()).isEqualTo("full");
        assertThat(rejecting.mBinder).isNull();
    }

    @Test
    public void preparedBindingsUseAndRecordTheSameRowTypeOwnershipAsOrdinaryBindings()
            throws Exception {
        for (final SectionAdapter.ViewTypeMode mode : SectionAdapter.ViewTypeMode.values()) {
            final Rows first = new Rows();
            final Rows second = new Rows();
            final SectionAdapter sections =
                    new SectionAdapter(2, SectionAdapter.StableIdMode.NONE, mode);
            sections.insertSection(0, first);
            sections.insertSection(1, second);
            final View donor = sections.getView(0, null, mHost);
            final ItemPreparations<?, ?> preparations = ItemPreparations.forAdapter(sections);
            assertThat(preparations.readyForView(11, WIDTH, HEIGHT)).isFalse();
            second.runWorker();
            final View bound = preparations.bindIfReady(11, WIDTH, HEIGHT, donor, mHost);
            assertThat(bound.getTag()).isInstanceOf(PrecomputedText.class);
            if (mode == SectionAdapter.ViewTypeMode.SHARED) assertThat(bound).isSameAs(donor);
            else assertThat(bound).isNotSameAs(donor);
            assertThat(sections.getView(10, bound, mHost)).isSameAs(bound);
        }
    }

    @Test
    public void aNestedViewTypeQueryCannotBindAPreparedLeafAfterItsAncestorWasRemoved()
            throws Exception {
        final SectionAdapter nested = new SectionAdapter(1, false);
        nested.insertSection(0, mRows);
        final SectionAdapter sections = new SectionAdapter(1, false);
        sections.insertSection(0, nested);
        final ItemPreparations<?, ?> preparations = ItemPreparations.forAdapter(sections);
        preparations.readyForView(1, WIDTH, HEIGHT);
        mRows.runWorker();
        mRows.mRemoveOnType = sections;
        mRows.mTypeCallsBeforeRemoval = 2;
        assertThat(preparations.bindIfReady(1, WIDTH, HEIGHT, null, mHost)).isNull();
        assertThat(sections.getCount()).isZero();
        assertThat(mRows.mBinder).isNull();
    }

    @Test
    public void predictionCapturesImmutableInputAndDemandBindsTheCompletedContentOnMain()
            throws Exception {
        predict(1);
        predict(1);
        assertThat(mRows.mBinds).isZero();
        assertThat(mRows.mJobs.size()).isOne();
        mRows.runWorker();
        assertThat(mRows.mPrepared).isOne();
        assertThat(mRows.mWorker).isNotSameAs(Thread.currentThread());
        assertThat(demand(1).getTag()).isInstanceOf(PrecomputedText.class);
        assertThat(mRows.mBinder).isSameAs(Thread.currentThread());
        assertThat(mRows.mBinds).isZero();
        assertThat(demand(1).getTag()).isEqualTo("full");
    }

    @Test
    public void demandBeforeCompletionBindsImmediatelyAndCancelsQueuedWork() throws Exception {
        predict(1);
        assertThat(demand(1).getTag()).isEqualTo("full");
        mRows.runWorker();
        assertThat(mRows.mPrepared).isZero();
    }

    @Test
    public void anAcceptedBackgroundPredictionLeavesTheFrameEligibleForAnotherCandidate() {
        assertThat(mRecycler.prefetch(mHost, 1, WIDTH, HEIGHT, Long.MAX_VALUE)).isTrue();
        assertThat(mRows.mJobs).hasSize(1);
        assertThat(mRows.mBinds).isZero();
    }

    @Test
    public void notificationDuringSnapshotCannotPublishOrBindTheOldPosition() throws Exception {
        mRows.mOnSnapshot = mRecycler::invalidateBoundViews;
        assertThat(mRecycler.prefetch(mHost, 1, WIDTH, HEIGHT, Long.MAX_VALUE)).isFalse();
        if (!mRows.mJobs.isEmpty()) mRows.runWorker();
        assertThat(mRows.mPrepared).isZero();
        assertThat(mRows.mBinds).isZero();
        assertThat(demand(1).getTag()).isEqualTo("full");
    }

    @Test
    public void disablingPrefetchDuringSnapshotDeclinesThePrediction() {
        mRows.mOnSnapshot = this::disablePrefetch;
        assertThat(mRecycler.prefetch(mHost, 1, WIDTH, HEIGHT, Long.MAX_VALUE)).isFalse();
        assertThat(mRows.mJobs).isEmpty();
        assertThat(mRows.mBinds).isZero();
    }

    @Test
    public void invalidationDuringWorkDiscardsEvenAResultReturnedAfterCancellation()
            throws Exception {
        mRows.mStarted = new CountDownLatch(1);
        mRows.mResume = new CountDownLatch(1);
        predict(1);
        final Thread worker = mRows.startWorker();
        try {
            assertThat(mRows.mStarted.await(5, TimeUnit.SECONDS)).isTrue();
            mRecycler.invalidateBoundViews();
            assertThat(mRows.mSignal.isCanceled()).isTrue();
            assertThat(demand(1).getTag()).isEqualTo("full");
            predict(2);
        } finally {
            mRows.mResume.countDown();
            worker.join(5000);
        }
        assertThat(worker.isAlive()).isFalse();
        assertThat(demand(1).getTag()).isEqualTo("full");
        assertThat(demand(2).getTag()).isInstanceOf(PrecomputedText.class);
    }

    @Test
    public void changedRevisionOrConstraintsUseOrdinaryBinding() throws Exception {
        predict(1);
        predict(2);
        mRows.runWorker();
        mRows.mRevision++;
        assertThat(demand(1).getTag()).isEqualTo("full");
        mRows.mRevision--;
        final View resized = mRecycler.getView(mHost, 2, WIDTH + 1, HEIGHT);
        assertThat(resized.getTag()).isEqualTo("full");
    }

    @Test
    public void onlyLatestTwoPredictionsReachTheWorkerAndReplacementAdapterDiscardsResults()
            throws Exception {
        predict(1);
        predict(2);
        predict(3);
        assertThat(mRows.mJobs.size()).isOne();
        mRows.runWorker();
        assertThat(mRows.mPrepared).isEqualTo(2);
        assertThat(demand(1).getTag()).isEqualTo("full");
        assertThat(demand(2).getTag()).isInstanceOf(PrecomputedText.class);
        mRecycler.setAdapter(new Rows());
        assertThat(demand(3).getTag()).isEqualTo("full");
    }

    @Test
    public void clearingTheRecyclerAndDisablingPrefetchCancelPendingInputs() throws Exception {
        predict(1);
        mRecycler.clearRecycledViews();
        mRows.runWorker();
        assertThat(mRows.mPrepared).isZero();
        predict(2);
        mRecycler.setItemPrefetchEnabled(false);
        mRows.runWorker();
        assertThat(mRows.mPrepared).isZero();
    }

    @Test
    public void rejectedOrInlineExecutorKeepsTheMainThreadOnTheStandardBinder() {
        mRows.mReject = true;
        predict(1);
        assertThat(demand(1).getTag()).isEqualTo("full");
        mRows.mReject = false;
        mRows.mInline = true;
        predict(2);
        assertThat(demand(2).getTag()).isEqualTo("full");
        assertThat(mRows.mPrepared).isZero();
    }

    @Test
    public void unavailableOrFailedPreparationFallsBackAndTheNextKeyCanSucceed() throws Exception {
        mRows.mFail = true;
        predict(1);
        mRows.runWorker();
        assertThat(demand(1).getTag()).isEqualTo("full");
        mRows.mFail = false;
        mRows.mNoResult = true;
        predict(2);
        mRows.runWorker();
        assertThat(demand(2).getTag()).isEqualTo("full");
        mRows.mNoResult = false;
        predict(3);
        mRows.runWorker();
        assertThat(demand(3).getTag()).isInstanceOf(PrecomputedText.class);
    }

    @Test
    public void declinedContentUsesNormalViewPrefetch() {
        mRows.mDecline = true;
        predict(1);
        assertThat(mRows.mBinds).isOne();
        assertThat(mRows.mJobs).isEmpty();
        demand(1);
        assertThat(mRows.mBinds).isOne();
    }

    @Test
    public void clearingTheRecyclerDuringAPreparedPrefetchCannotRepopulateTheDetachedHost()
            throws Exception {
        predict(1);
        mRows.runWorker();
        mRows.mClearDuringBind = mRecycler;
        assertThat(mRecycler.prefetch(mHost, 1, WIDTH, HEIGHT, Long.MAX_VALUE)).isFalse();
        assertThat(demand(1).getTag()).isEqualTo("full");
    }

    @Test
    public void replacingAdapterDuringTheLastKeyCheckSkipsTheSupersededPrefetch() throws Exception {
        predict(1);
        mRows.runWorker();
        mRows.mClearAdapter = mRecycler;
        mRows.mChecksBeforeClear = 2;
        assertThat(mRecycler.prefetch(mHost, 1, WIDTH, HEIGHT, Long.MAX_VALUE)).isFalse();
        assertThat(mRows.mBinds).isZero();
    }

    @Test
    public void aDemandBindRestartsWithTheNewAdaptersViewTypeAfterKeyValidationReplacesIt()
            throws Exception {
        predict(1);
        mRows.runWorker();
        final Rows replacement = new Rows();
        replacement.mRejectOldConvert = true;
        mRows.mReplacement = replacement;
        mRows.mClearAdapter = mRecycler;
        mRows.mChecksBeforeClear = 1;
        assertThat(demand(1).getTag()).isEqualTo("full");
        assertThat(replacement.mBinds).isOne();
        assertThat(mRows.mBinds).isZero();
    }

    @Test
    public void demandForARowRemovedDuringFinalKeyValidationReportsItsMissingPosition()
            throws Exception {
        predict(1);
        mRows.runWorker();
        mRows.mClearAdapter = mRecycler;
        mRows.mChecksBeforeClear = 1;
        assertThatIllegalStateException()
                .isThrownBy(this::demandRemovedRow)
                .withMessageContaining("position 1");
    }

    private void demandRemovedRow() {
        demand(1);
    }

    private static final class Rows extends BaseAdapter
            implements ItemContentAdapter<String, PrecomputedText>, Executor {
        private final ArrayDeque<Runnable> mJobs = new ArrayDeque<>();
        private final PrecomputedText.Params mParams =
                new PrecomputedText.Params.Builder(new TextPaint()).build();
        private int mRevision;
        private int mBinds;
        private int mPrepared;
        private boolean mReject;
        private boolean mInline;
        private boolean mFail;
        private boolean mNoResult;
        private boolean mDecline;
        private Thread mWorker;
        private Thread mBinder;
        private Runnable mOnSnapshot;
        private AdapterViewManager mClearDuringBind;
        private AdapterViewManager mClearAdapter;
        private int mChecksBeforeClear;
        private Rows mReplacement;
        private SectionAdapter mRemoveOnType;
        private int mTypeCallsBeforeRemoval;
        private boolean mRejectOldConvert;
        private CountDownLatch mStarted;
        private CountDownLatch mResume;
        private CancellationSignal mSignal;

        @Override
        public int getCount() {
            return 10;
        }

        @Override
        public String getItem(final int position) {
            return "listing " + position + "/" + mRevision;
        }

        @Override
        public int getItemViewType(final int position) {
            if (mRemoveOnType != null && --mTypeCallsBeforeRemoval == 0) {
                final SectionAdapter sections = mRemoveOnType;
                mRemoveOnType = null;
                sections.removeSection(0);
            }
            return 0;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return this;
        }

        @Override
        public String getItemPreparationKey(final int position, final int width, final int height) {
            if (mClearAdapter != null && --mChecksBeforeClear == 0)
                mClearAdapter.setAdapter(mReplacement);
            if (mOnSnapshot != null) {
                mOnSnapshot.run();
                mOnSnapshot = null;
            }
            return mDecline ? null : getItem(position);
        }

        @Override
        public PrecomputedText prepareItemContent(
                final String key, final CancellationSignal signal) {
            mWorker = Thread.currentThread();
            mPrepared++;
            signal.throwIfCanceled();
            if (mStarted != null) {
                mSignal = signal;
                mStarted.countDown();
                try {
                    if (!mResume.await(5, TimeUnit.SECONDS))
                        throw new AssertionError("worker timed out");
                } catch (final InterruptedException interrupted) {
                    throw new AssertionError(interrupted);
                }
            }
            if (mFail) throw new IllegalStateException("unavailable");
            return mNoResult ? null : PrecomputedText.create(key, mParams);
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View convert,
                final ViewGroup parent,
                final PrecomputedText content) {
            if (mClearDuringBind != null) mClearDuringBind.clearRecycledViews();
            mBinder = Thread.currentThread();
            return bind(convert, parent, content);
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            if (mRejectOldConvert) assertThat(convert).isNull();
            mBinds++;
            return bind(convert, parent, "full");
        }

        private static View bind(final View convert, final ViewGroup parent, final Object value) {
            final View view = convert == null ? new View(parent.getContext()) : convert;
            view.setTag(value);
            return view;
        }

        @Override
        public void execute(final Runnable task) {
            if (mReject) throw new RejectedExecutionException();
            if (mInline) task.run();
            else mJobs.add(task);
        }

        private Thread startWorker() {
            assertThat(mJobs).hasSize(1);
            final Thread thread = new Thread(mJobs.remove());
            thread.start();
            return thread;
        }

        private void runWorker() throws InterruptedException {
            final Thread thread = startWorker();
            thread.join(5000);
            assertThat(thread.isAlive()).isFalse();
        }
    }
}
