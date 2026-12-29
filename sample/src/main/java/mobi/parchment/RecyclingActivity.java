// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.os.Bundle;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.TextView;
import androidx.annotation.NonNull;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import mobi.parchment.generated.RecyclingCardFactory;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.host.PreDrawTelemetryThrottle;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.recycling.RecyclingCounters;
import mobi.parchment.ui.feature.recycling.TideChartsAdapter;
import mobi.parchment.ui.feature.recycling.WorkingRangeObserver;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.WorkingRangeSnapshot;
import mobi.parchment.widget.adapterview.WorkingRangeSubscription;
import mobi.parchment.widget.adapterview.WorkingRangeTier;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class RecyclingActivity extends BaseSampleActivity
        implements CompoundButton.OnCheckedChangeListener,
                View.OnClickListener,
                OnScrollListener,
                ViewTreeObserver.OnPreDrawListener {
    private static final String STATE_PEAK_FLING_LAYERS = "peakFlingLayers";
    private static final String STATE_COMPILED_FACTORY = "compiledFactory";
    private static final int CACHE_SLOTS = 4;
    private final ExecutorService mWorker = Executors.newSingleThreadExecutor();
    private View mPage;
    private ListView<TideChartsAdapter> mCharts;
    private CheckBox mFlingLayers;
    private TextView mFlingLayersStatus;
    private CheckBox mCompiledFactory;
    private TextView mCompiledFactoryStatus;
    private boolean mUseCompiledFactory;
    private RecyclingCounters mTotals;
    private WorkingRangeObserver mRangeObserver;
    private WorkingRangeSubscription mWorkingRange;
    private int mPeakFlingLayers;
    private boolean mHasRenderedFlingStatus;
    private boolean mLastDisplayedFlingEnabled;
    private int mLastDisplayedLiveLayers;
    private int mLastDisplayedPeakLayers;
    private final PreDrawTelemetryThrottle mFlingStatusRunnable = new FlingStatusRunnable(this);

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_recycling);
        if (state != null) {
            mPeakFlingLayers = Math.max(0, state.getInt(STATE_PEAK_FLING_LAYERS, 0));
        }
        mUseCompiledFactory = state != null && state.getBoolean(STATE_COMPILED_FACTORY, false);
        mPage = findViewById(R.id.recycling_page);
        mCharts = findViewById(R.id.parchment_view);
        mFlingLayers = findViewById(R.id.recycling_fling_layers);
        mFlingLayersStatus = findViewById(R.id.recycling_fling_layers_status);
        mCompiledFactory = findViewById(R.id.recycling_compiled_factory);
        mCompiledFactoryStatus = findViewById(R.id.recycling_compiled_factory_status);
        mTotals = new RecyclingCounters(mPage);
        mCharts.setAdapter(newTidesAdapter());
        mCharts.addOnScrollListener(this);
        mCharts.getViewTreeObserver().addOnPreDrawListener(this);
        mRangeObserver = new WorkingRangeObserver(mCharts);
        mWorkingRange = mCharts.observeWorkingRange(mRangeObserver);
        mCompiledFactory.setChecked(mUseCompiledFactory);
        renderCompiledFactoryStatus();
        this.<CheckBox>findViewById(R.id.recycling_cache).setOnCheckedChangeListener(this);
        this.<CheckBox>findViewById(R.id.recycling_prefetch).setOnCheckedChangeListener(this);
        mFlingLayers.setOnCheckedChangeListener(this);
        mCompiledFactory.setOnCheckedChangeListener(this);
        findViewById(R.id.recycling_replace).setOnClickListener(this);
        mCharts.setFlingLayerCachingEnabled(mFlingLayers.isChecked());
        updateFlingLayerStatus(mCharts, true);
    }

    @Override
    protected void onSaveInstanceState(@NonNull final Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mCharts != null && mCharts.isFlingLayerCachingEnabled()) {
            mPeakFlingLayers = Math.max(mPeakFlingLayers, mCharts.getCachedFlingLayerCount());
        }
        outState.putInt(STATE_PEAK_FLING_LAYERS, mPeakFlingLayers);
        outState.putBoolean(STATE_COMPILED_FACTORY, mUseCompiledFactory);
    }

    @Override
    protected void onRestoreInstanceState(@NonNull final Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        if (mCharts != null && mFlingLayers != null) {
            mCharts.setFlingLayerCachingEnabled(mFlingLayers.isChecked());
            if (!mCharts.isFlingLayerCachingEnabled()) {
                mPeakFlingLayers = 0;
            }
            updateFlingLayerStatus(mCharts, true);
        }
    }

    @Override
    public void onCheckedChanged(final CompoundButton option, final boolean checked) {
        final int id = option.getId();
        if (id == R.id.recycling_cache) {
            mCharts.setItemViewCacheSize(checked ? CACHE_SLOTS : 0);
        } else if (id == R.id.recycling_prefetch) {
            mCharts.setItemPrefetchEnabled(checked);
        } else if (id == R.id.recycling_fling_layers) {
            applyFlingLayerCaching(checked);
        } else if (id == R.id.recycling_compiled_factory) {
            if (checked == mUseCompiledFactory) {
                return;
            }
            mUseCompiledFactory = checked;
            mTotals.detach();
            mTotals = new RecyclingCounters(mPage);
            mTotals.changed();
            mCharts.setAdapter(newTidesAdapter());
            renderCompiledFactoryStatus();
            updateFlingLayerStatus(mCharts, false);
        }
    }

    @Override
    public void onClick(final View control) {
        mCharts.setAdapter(newTidesAdapter());
        updateFlingLayerStatus(mCharts, false);
    }

    @Override
    public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
        scheduleFlingLayerStatus(view, false);
    }

    @Override
    public void onScrollStateChanged(
            final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
        scheduleFlingLayerStatus(view, false);
    }

    @Override
    public boolean onPreDraw() {
        if (mCharts != null) {
            scheduleFlingLayerStatus(mCharts, false);
        }
        return true;
    }

    @Override
    protected void onDestroy() {
        try {
            cancelPendingFlingLayerStatus();
            if (mWorkingRange != null) {
                mWorkingRange.close();
            }
            if (mTotals != null) {
                mTotals.detach();
            }
            if (mCharts != null) {
                mCharts.removeOnScrollListener(this);
                final ViewTreeObserver observer = mCharts.getViewTreeObserver();
                if (observer.isAlive()) {
                    observer.removeOnPreDrawListener(this);
                }
                mCharts.setAdapter(null);
            }
            TideChartsAdapter.clearPixelBuffer();
        } finally {
            mWorker.shutdownNow();
            super.onDestroy();
        }
    }

    @Override
    protected void onSampleMemoryPressure() {
        TideChartsAdapter.clearPixelBuffer();
        if (!mWorker.isShutdown()) {
            mWorker.execute(new ReleaseWorkerBuffer());
        }
    }

    private static final class ReleaseWorkerBuffer implements Runnable {
        @Override
        public void run() {
            TideChartsAdapter.clearPixelBuffer();
        }
    }

    private TideChartsAdapter newTidesAdapter() {
        return new TideChartsAdapter(
                mWorker, mTotals, mUseCompiledFactory ? RecyclingCardFactory.INSTANCE : null);
    }

    private void renderCompiledFactoryStatus() {
        if (mCompiledFactoryStatus == null) {
            return;
        }
        mCompiledFactoryStatus.setText(
                mUseCompiledFactory
                        ? R.string.recycling_compiled_factory_on
                        : R.string.recycling_compiled_factory_off);
    }

    private void applyFlingLayerCaching(final boolean enabled) {
        mCharts.setFlingLayerCachingEnabled(enabled);
        if (!enabled) {
            mPeakFlingLayers = 0;
        }
        updateFlingLayerStatus(mCharts, false);
    }

    private void updateFlingLayerStatus(final AbstractAdapterView<?, ?> view, final boolean force) {
        if (mFlingLayersStatus == null || view == null) {
            return;
        }
        if (view.isInLayout()) {
            scheduleFlingLayerStatus(view, force);
            return;
        }
        cancelPendingFlingLayerStatus();
        renderFlingLayerStatus(view, force);
    }

    private void scheduleFlingLayerStatus(
            final AbstractAdapterView<?, ?> view, final boolean force) {
        if (mFlingLayersStatus == null || view == null) {
            return;
        }
        final boolean enabled = view.isFlingLayerCachingEnabled();
        final int live = enabled ? view.getCachedFlingLayerCount() : 0;
        if (enabled && live > mPeakFlingLayers) {
            mPeakFlingLayers = live;
        }
        if (!force && !needsFlingStatusRender(enabled, live, mPeakFlingLayers)) {
            return;
        }
        mFlingStatusRunnable.schedule(mFlingLayersStatus, force);
    }

    private void cancelPendingFlingLayerStatus() {
        mFlingStatusRunnable.cancel();
    }

    private void runPendingFlingLayerStatus(final boolean force) {
        if (isDestroyed() || mCharts == null || mFlingLayersStatus == null) {
            return;
        }
        renderFlingLayerStatus(mCharts, force);
    }

    private boolean needsFlingStatusRender(final boolean enabled, final int live, final int peak) {
        if (!mHasRenderedFlingStatus || enabled != mLastDisplayedFlingEnabled) {
            return true;
        }
        return enabled && (live != mLastDisplayedLiveLayers || peak != mLastDisplayedPeakLayers);
    }

    private void renderFlingLayerStatus(final AbstractAdapterView<?, ?> view, final boolean force) {
        if (mFlingLayersStatus == null) {
            return;
        }
        final boolean enabled = view.isFlingLayerCachingEnabled();
        if (!enabled) {
            if (!force && !needsFlingStatusRender(false, 0, 0)) {
                return;
            }
            mHasRenderedFlingStatus = true;
            mLastDisplayedFlingEnabled = false;
            mLastDisplayedLiveLayers = 0;
            mLastDisplayedPeakLayers = 0;
            mFlingLayersStatus.setText(R.string.recycling_fling_layers_off);
            return;
        }
        final int live = view.getCachedFlingLayerCount();
        if (live > mPeakFlingLayers) {
            mPeakFlingLayers = live;
        }
        if (!force && !needsFlingStatusRender(true, live, mPeakFlingLayers)) {
            return;
        }
        mHasRenderedFlingStatus = true;
        mLastDisplayedFlingEnabled = true;
        mLastDisplayedLiveLayers = live;
        mLastDisplayedPeakLayers = mPeakFlingLayers;
        mFlingLayersStatus.setText(
                getString(R.string.recycling_fling_layers_active, live, mPeakFlingLayers));
    }

    boolean isWorkerShutdown() {
        return mWorker.isShutdown();
    }

    boolean isWorkingRangeClosed() {
        return mWorkingRange != null && mWorkingRange.isClosed();
    }

    WorkingRangeSnapshot workingRangeSnapshot() {
        return mRangeObserver == null ? WorkingRangeSnapshot.EMPTY : mRangeObserver.snapshot();
    }

    boolean isPositionInWorkingRangeTier(final int position, final WorkingRangeTier tier) {
        return mRangeObserver != null && mRangeObserver.isInTier(position, tier);
    }

    private static final class FlingStatusRunnable extends PreDrawTelemetryThrottle {
        private final RecyclingActivity mActivity;

        FlingStatusRunnable(final RecyclingActivity activity) {
            mActivity = activity;
        }

        @Override
        protected void render(final boolean force) {
            mActivity.runPendingFlingLayerStatus(force);
        }
    }
}
