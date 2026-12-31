// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;
import androidx.lifecycle.Observer;
import androidx.paging.CombinedLoadStates;
import androidx.paging.LoadState;
import androidx.paging.Pager;
import androidx.paging.PagingConfig;
import androidx.paging.PagingData;
import androidx.paging.PagingDataAdapter;
import androidx.paging.PagingLiveData;
import androidx.paging.PagingSource;
import androidx.paging.PagingState;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;

/** Shared failure, retry and placeholder behavior for the host and device tests. */
final class PagingBridgeFixture {
    private static final List<Long> IDS = Arrays.asList(7001L, 42L, 513L, 91L, 1301L, 22L);
    private static final int PAGE_SIZE = 3;
    static final int WIDTH = 120;
    static final int HEIGHT = 360;
    private final Activity mScreen;
    final RecyclerView mView;
    final Prints mPrints = new Prints();
    final Pages mPages = new Pages();
    private final Presenter mPresenter = new Presenter(mPrints);

    PagingBridgeFixture(final Activity screen) {
        mScreen = screen;
        mView = new RecyclerView(screen);
    }

    void stopCollecting() {
        mPrints.removeLoadStateListener(mPresenter);
        mPresenter.mLife.setCurrentState(Lifecycle.State.DESTROYED);
    }

    CombinedLoadStates states() {
        return mPresenter.mStates;
    }

    void startCollecting(final RecyclerView.ItemAnimator animator) {
        final GridPatternGroupDefinition row =
                new GridPatternGroupDefinition(
                        true, Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        mView.setLayoutManager(
                new PatternLayoutManager(
                        RecyclerView.VERTICAL, 0, 0.35f, Collections.singletonList(row)));
        mView.setItemAnimator(animator);
        mView.setAdapter(mPrints);
        mScreen.setContentView(mView, new ViewGroup.LayoutParams(WIDTH, HEIGHT));
        final Pager<Integer, Long> pager =
                new Pager<>(new PagingConfig(PAGE_SIZE, 1, true, PAGE_SIZE), mPages);
        mPresenter.mLife.setCurrentState(Lifecycle.State.STARTED);
        mPrints.addLoadStateListener(mPresenter);
        PagingLiveData.getLiveData(pager).observe(mPresenter, mPresenter);
    }

    enum Stage {
        REFRESH_ERROR,
        APPEND_ERROR,
        ALL_PRESENTED
    }

    boolean hasPresented(final Stage stage) {
        final CombinedLoadStates states = mPresenter.mStates;
        if (states == null) return false;
        if (stage == Stage.REFRESH_ERROR) return states.getRefresh() instanceof LoadState.Error;
        final Holder next = (Holder) mView.findViewHolderForAdapterPosition(PAGE_SIZE);
        if (next == null) return false;
        if (stage == Stage.APPEND_ERROR) return states.getAppend() instanceof LoadState.Error;
        return mPrints.snapshot().getItems().equals(mPages.mIds)
                && !mView.hasPendingAdapterUpdates()
                && next.mButton.isEnabled();
    }

    void retryInitialLoad() {
        assertEquals(1, mPages.mCreated);
        assertEquals(0, mPrints.getItemCount());
        mPrints.retry();
    }

    void checkPlaceholdersAndRetryAppend() {
        assertEquals(IDS.size(), mPrints.getItemCount());
        assertEquals(IDS.subList(0, PAGE_SIZE), mPrints.snapshot().getItems());
        assertFalse(mPrints.hasStableIds());
        assertEquals(RecyclerView.NO_ID, mPrints.getItemId(0));
        assertNull(mPrints.peek(PAGE_SIZE));
        checkPlaceholder(visibleCard(PAGE_SIZE));

        // Also force reuse of a holder whose previous model had a working click action.
        final Holder reused = mPrints.createViewHolder(mView, mPrints.getItemViewType(0));
        mPrints.onBindViewHolder(reused, 0);
        assertTrue(reused.mButton.performClick());
        assertEquals(IDS.get(0), mPrints.mOpened);
        mPrints.mOpened = null;
        mPrints.onBindViewHolder(reused, PAGE_SIZE);
        checkPlaceholder(reused);
        mPrints.retry();
    }

    private void checkPlaceholder(final Holder card) {
        assertEquals("Loading", card.mButton.getText().toString());
        assertFalse(card.mButton.isEnabled());
        assertFalse(card.mButton.isFocusable());
        assertFalse(card.mButton.isClickable());
        assertFalse(card.mButton.performClick());
        assertNull(mPrints.mOpened);
    }

    void openLoadedCardAndRefresh() {
        assertEquals(1, mPages.mCreated);
        assertLoadedCard(PAGE_SIZE, IDS.get(PAGE_SIZE));
        mPrints.refresh();
    }

    void assertLoadedCard(final int position, final long id) {
        final Holder card = visibleCard(position);
        assertEquals(RecyclerView.NO_ID, card.getItemId());
        assertEquals(Long.toString(id), card.mButton.getText().toString());
        assertTrue(card.mButton.isEnabled());
        assertTrue(card.mButton.isFocusable());
        assertTrue(card.mButton.isClickable());
        mPrints.mOpened = null;
        assertTrue(card.mButton.performClick());
        assertEquals(Long.valueOf(id), mPrints.mOpened);
    }

    private Holder visibleCard(final int position) {
        final Holder card = (Holder) mView.findViewHolderForAdapterPosition(position);
        assertNotNull(card);
        assertTrue(card.itemView.isAttachedToWindow());
        assertTrue(card.itemView.getTop() < mView.getHeight());
        assertTrue(card.itemView.getBottom() > 0);
        return card;
    }

    void checkRetainedSnapshotAfterRefreshError() {
        assertEquals(2, mPages.mCreated);
        assertEquals(IDS, mPrints.snapshot().getItems());
        assertLoadedCard(PAGE_SIZE, IDS.get(PAGE_SIZE));
    }

    private static final class Presenter
            implements LifecycleOwner,
                    Observer<PagingData<Long>>,
                    Function1<CombinedLoadStates, Unit> {
        private final LifecycleRegistry mLife = new LifecycleRegistry(this);
        private final Prints mPrints;
        private CombinedLoadStates mStates;

        Presenter(final Prints prints) {
            mPrints = prints;
        }

        @Override
        public Lifecycle getLifecycle() {
            return mLife;
        }

        @Override
        public void onChanged(final PagingData<Long> data) {
            mPrints.submitData(mLife, data);
        }

        @Override
        public Unit invoke(final CombinedLoadStates states) {
            mStates = states;
            return Unit.INSTANCE;
        }
    }

    static final class Pages implements Function0<PagingSource<Integer, Long>> {
        volatile int mCreated;
        boolean mInjectFailures = true;
        volatile List<Long> mIds = IDS;

        @Override
        public PagingSource<Integer, Long> invoke() {
            mCreated++;
            return new CountedPrints(mIds, mInjectFailures);
        }
    }

    private static final class CountedPrints extends PagingSource<Integer, Long> {
        private final List<Long> mIds;
        private boolean mFailRefresh;
        private boolean mFailAppend;

        CountedPrints(final List<Long> ids, final boolean injectFailures) {
            mIds = ids;
            mFailRefresh = injectFailures;
            mFailAppend = injectFailures;
        }

        @Override
        public Object load(
                final LoadParams<Integer> params,
                final Continuation<? super LoadResult<Integer, Long>> continuation) {
            if (params instanceof LoadParams.Refresh && mFailRefresh) {
                mFailRefresh = false;
                return new LoadResult.Error<Integer, Long>(
                        new IllegalStateException("Initial load failed"));
            }
            if (params instanceof LoadParams.Append && mFailAppend) {
                mFailAppend = false;
                return new LoadResult.Error<Integer, Long>(
                        new IllegalStateException("Next page failed"));
            }
            final int start = params.getKey() == null ? 0 : params.getKey();
            final int end = Math.min(mIds.size(), start + params.getLoadSize());
            final Integer next = end == mIds.size() ? null : end;
            return new LoadResult.Page<>(
                    mIds.subList(start, end), null, next, start, mIds.size() - end);
        }

        @Override
        public Integer getRefreshKey(final PagingState<Integer, Long> state) {
            return null;
        }
    }

    private static final class Keys extends DiffUtil.ItemCallback<Long> {
        @Override
        public boolean areItemsTheSame(final Long old, final Long next) {
            return old.equals(next);
        }

        @Override
        public boolean areContentsTheSame(final Long old, final Long next) {
            return old.equals(next);
        }
    }

    static final class Prints extends PagingDataAdapter<Long, Holder> {
        private Long mOpened;

        Prints() {
            super(new Keys());
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            return new Holder(new Button(parent.getContext()), this);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            final Long key = getItem(position);
            final boolean loaded = key != null;
            holder.mKey = key;
            holder.mButton.setText(loaded ? key.toString() : "Loading");
            holder.mButton.setOnClickListener(loaded ? holder : null);
            holder.mButton.setClickable(loaded);
            holder.mButton.setFocusable(loaded);
            holder.mButton.setEnabled(loaded);
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder
            implements View.OnClickListener {
        final Button mButton;
        private final Prints mPrints;
        private Long mKey;

        Holder(final Button button, final Prints prints) {
            super(button);
            mButton = button;
            mPrints = prints;
        }

        @Override
        public void onClick(final View v) {
            mPrints.mOpened = mKey;
        }
    }
}
