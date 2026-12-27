// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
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
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {24, 36})
public final class PagingBridgeTest {
    private static final List<Long> IDS = Arrays.asList(7001L, 42L, 513L, 91L, 1301L, 22L);
    private static final int WIDTH = 120;
    private static final int HEIGHT = 360;
    private final Activity mScreen = Robolectric.buildActivity(Activity.class).setup().get();
    private final RecyclerView mView = new RecyclerView(mScreen);
    private final Prints mPrints = new Prints();
    private final Pages mPages = new Pages();
    private final Presenter mPresenter = new Presenter(mPrints);

    @After
    public void stopCollecting() {
        mPresenter.mLife.setCurrentState(Lifecycle.State.DESTROYED);
    }

    @Test
    public void placeholdersHaveNoModelActionAndRetryLoadsThemInTheSameGeneration()
            throws InterruptedException {
        verifyPlaceholderLifecycle(null);
    }

    @Test
    public void placeholdersAndRetryWorkWithDefaultItemAnimatorEnabled()
            throws InterruptedException {
        final DefaultItemAnimator animator = new DefaultItemAnimator();
        verifyPlaceholderLifecycle(animator);
        animator.endAnimations();
        shadowOf(Looper.getMainLooper()).idle();
        mView.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        mView.layout(0, 0, WIDTH, HEIGHT);
        assertThat(animator.isRunning()).isFalse();
        assertThat(mView.getChildCount()).isGreaterThan(0);
    }

    private void verifyPlaceholderLifecycle(final RecyclerView.ItemAnimator animator)
            throws InterruptedException {
        final GridPatternGroupDefinition row =
                new GridPatternGroupDefinition(
                        true, Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        mView.setLayoutManager(
                new PatternLayoutManager(
                        RecyclerView.VERTICAL, 0, 0.35f, Collections.singletonList(row)));
        mView.setItemAnimator(animator);
        mView.setAdapter(mPrints);
        mScreen.setContentView(mView, new ViewGroup.LayoutParams(WIDTH, HEIGHT));
        final Pager<Integer, Long> pager = new Pager<>(new PagingConfig(3, 1, true, 3), mPages);
        mPresenter.mLife.setCurrentState(Lifecycle.State.STARTED);
        mPrints.addLoadStateListener(mPresenter);
        PagingLiveData.getLiveData(pager).observe(mPresenter, mPresenter);
        await(Stage.REFRESH_ERROR);
        assertThat(mPrints.getItemCount()).isZero();
        mPrints.retry();
        await(Stage.APPEND_ERROR);
        assertThat(mPrints.getItemCount()).isEqualTo(IDS.size());
        assertThat(mPrints.snapshot().getItems()).containsExactlyElementsOf(IDS.subList(0, 3));
        assertThat(mPrints.hasStableIds()).isFalse();
        assertThat(mPrints.getItemId(0)).isEqualTo(RecyclerView.NO_ID);
        assertThat(mPrints.peek(3)).isNull();
        assertThat(mView.findViewHolderForAdapterPosition(3)).isNotNull();
        final Holder card = mPrints.createViewHolder(mView, mPrints.getItemViewType(0));
        mPrints.onBindViewHolder(card, 0);
        card.mButton.performClick();
        assertThat(mPrints.mOpened).isEqualTo(IDS.get(0));
        mPrints.mOpened = null;
        mPrints.onBindViewHolder(card, 3);
        assertThat(card.mButton.getText().toString()).isEqualTo("Loading");
        card.mButton.performClick();
        assertThat(mPrints.mOpened).isNull();
        assertThat(card.mButton.isEnabled()).isFalse();
        assertThat(card.mButton.isFocusable()).isFalse();
        assertThat(card.mButton.isClickable()).isFalse();
        mPrints.retry();
        await(Stage.ALL_PRESENTED);
        final Holder loaded = (Holder) mView.findViewHolderForAdapterPosition(3);
        assertThat(loaded).isNotNull();
        assertThat(loaded.mButton.isEnabled()).isTrue();
        assertThat(loaded.mButton.isFocusable()).isTrue();
        assertThat(loaded.mButton.performClick()).isTrue();
        assertThat(mPrints.mOpened).isEqualTo(IDS.get(3));
        assertThat(mPages.mCreated).isEqualTo(1);
        mPrints.refresh();
        await(Stage.REFRESH_ERROR);
        assertThat(mPages.mCreated).isEqualTo(2);
        assertThat(mPrints.snapshot().getItems()).containsExactlyElementsOf(IDS);
    }

    private enum Stage {
        REFRESH_ERROR,
        APPEND_ERROR,
        ALL_PRESENTED
    }

    private void await(final Stage stage) throws InterruptedException {
        final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        do {
            shadowOf(Looper.getMainLooper()).idle();
            mView.measure(
                    View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
            mView.layout(0, 0, WIDTH, HEIGHT);
            if (hasPresented(stage)) return;
            Thread.sleep(10L);
        } while (System.nanoTime() < until);
        fail("Timed out waiting for " + stage + " with " + mPresenter.mStates);
    }

    private boolean hasPresented(final Stage stage) {
        final CombinedLoadStates states = mPresenter.mStates;
        if (states == null) return false;
        if (stage == Stage.REFRESH_ERROR) return states.getRefresh() instanceof LoadState.Error;
        final Holder next = (Holder) mView.findViewHolderForAdapterPosition(3);
        if (next == null) return false;
        if (stage == Stage.APPEND_ERROR) return states.getAppend() instanceof LoadState.Error;
        return mPrints.snapshot().getItems().size() == IDS.size() && next.mButton.isEnabled();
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

    private static final class Pages implements Function0<PagingSource<Integer, Long>> {
        private int mCreated;

        @Override
        public PagingSource<Integer, Long> invoke() {
            mCreated++;
            return new CountedPrints();
        }
    }

    private static final class CountedPrints extends PagingSource<Integer, Long> {
        private boolean mFailRefresh = true;
        private boolean mFailAppend = true;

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
            final int end = Math.min(IDS.size(), start + params.getLoadSize());
            final Integer next = end == IDS.size() ? null : end;
            return new LoadResult.Page<>(
                    IDS.subList(start, end), null, next, start, IDS.size() - end);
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

    private static final class Prints extends PagingDataAdapter<Long, Holder> {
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
        private final Button mButton;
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
