// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.util.SparseIntArray;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import mobi.parchment.generated.RecyclingCardFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ItemContentAdapter;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.OnWorkingRangeListener;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.StagedAdapter;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import mobi.parchment.widget.adapterview.WorkingRangeSnapshot;
import mobi.parchment.widget.adapterview.WorkingRangeSubscription;
import mobi.parchment.widget.adapterview.WorkingRangeTier;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class RecyclingActivity extends Activity
        implements CompoundButton.OnCheckedChangeListener,
                View.OnClickListener,
                OnScrollListener,
                ViewTreeObserver.OnPreDrawListener {
    private static final String STATE_PEAK_FLING_LAYERS = "peakFlingLayers";
    private static final String STATE_COMPILED_FACTORY = "compiledFactory";
    private static final int CACHE_SLOTS = 4;
    private final ExecutorService mWorker = Executors.newSingleThreadExecutor();
    private View mPage;
    private ListView<Tides> mCharts;
    private CheckBox mFlingLayers;
    private TextView mFlingLayersStatus;
    private CheckBox mCompiledFactory;
    private TextView mCompiledFactoryStatus;
    private boolean mUseCompiledFactory;
    private Totals mTotals;
    private WorkingRangeObserver mRangeObserver;
    private WorkingRangeSubscription mWorkingRange;
    private int mPeakFlingLayers;
    private boolean mHasRenderedFlingStatus;
    private boolean mLastDisplayedFlingEnabled;
    private int mLastDisplayedLiveLayers;
    private int mLastDisplayedPeakLayers;
    private boolean mFlingStatusPending;
    private boolean mFlingStatusForcePending;
    private final Runnable mFlingStatusRunnable = new FlingStatusRunnable(this);

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_recycling);
        final ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }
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
        mTotals = new Totals(mPage);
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
        TvMode.applyOverscanToActivityRoot(this);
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
            mTotals = new Totals(mPage);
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
            Tides.clearPixelBuffer();
        } finally {
            mWorker.shutdownNow();
            super.onDestroy();
        }
    }

    @Override
    public void onTrimMemory(final int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            Tides.clearPixelBuffer();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        Tides.clearPixelBuffer();
    }

    private Tides newTidesAdapter() {
        return new Tides(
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
        if (force) {
            mFlingStatusForcePending = true;
        }
        if (mFlingStatusPending) {
            return;
        }
        mFlingStatusPending = true;
        mFlingLayersStatus.post(mFlingStatusRunnable);
    }

    private void cancelPendingFlingLayerStatus() {
        mFlingStatusPending = false;
        mFlingStatusForcePending = false;
        if (mFlingLayersStatus != null) {
            mFlingLayersStatus.removeCallbacks(mFlingStatusRunnable);
        }
    }

    private void runPendingFlingLayerStatus() {
        final boolean force = mFlingStatusForcePending;
        mFlingStatusPending = false;
        mFlingStatusForcePending = false;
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

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    static final class WorkingRangeObserver implements OnWorkingRangeListener {
        private final View mHost;
        private final SparseIntArray mActiveTiers = new SparseIntArray();
        private WorkingRangeSnapshot mSnapshot = WorkingRangeSnapshot.EMPTY;

        WorkingRangeObserver(final View host) {
            mHost = host;
        }

        @Override
        public void onWorkingRangeChanged(
                @NonNull final View view, @NonNull final WorkingRangeSnapshot snapshot) {
            if (view == mHost) {
                mSnapshot = snapshot;
            }
        }

        @Override
        public void onItemEnteredRange(final int position, @NonNull final WorkingRangeTier tier) {
            final int mask = mActiveTiers.get(position, 0) | (1 << tier.ordinal());
            mActiveTiers.put(position, mask);
        }

        @Override
        public void onItemExitedRange(final int position, @NonNull final WorkingRangeTier tier) {
            final int mask = mActiveTiers.get(position, 0) & ~(1 << tier.ordinal());
            if (mask == 0) {
                mActiveTiers.delete(position);
            } else {
                mActiveTiers.put(position, mask);
            }
        }

        WorkingRangeSnapshot snapshot() {
            return mSnapshot;
        }

        boolean isInTier(final int position, final WorkingRangeTier tier) {
            return (mActiveTiers.get(position, 0) & (1 << tier.ordinal())) != 0;
        }
    }

    static final class Tides extends BaseAdapter
            implements StagedAdapter, ItemContentAdapter<Integer, Bitmap> {
        private static final int DAYS = 90;
        private static final int WIDTH = 320;
        private static final int HEIGHT = 128;
        private static final int CREST = 0xff88c0d0;
        private static final int SEA = 0xff537285;
        private static final ThreadLocal<int[]> PIXEL_BUFFER = new ThreadLocal<>();
        private static int sBufferAllocationCountForTest;
        private final Executor mWorker;
        private final Totals mTotals;
        private final TypedViewFactory mViewFactory;

        Tides(final Executor worker, final Totals totals) {
            this(worker, totals, null);
        }

        Tides(
                final Executor worker,
                final Totals totals,
                @Nullable final TypedViewFactory viewFactory) {
            mWorker = worker;
            mTotals = totals;
            mViewFactory = viewFactory;
        }

        boolean usesCompiledFactory() {
            return mViewFactory != null;
        }

        @Override
        public int getCount() {
            return DAYS;
        }

        @Override
        public Integer getItem(final int position) {
            return position + 1;
        }

        @Override
        public long getItemId(final int position) {
            return getItem(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return mWorker;
        }

        @Override
        public Integer getItemPreparationKey(
                final int position, final int widthMeasureSpec, final int heightMeasureSpec) {
            if (isCollapsedSpec(widthMeasureSpec) || isCollapsedSpec(heightMeasureSpec)) {
                return null;
            }
            return getItem(position);
        }

        private static boolean isCollapsedSpec(final int measureSpec) {
            return View.MeasureSpec.getMode(measureSpec) == View.MeasureSpec.EXACTLY
                    && View.MeasureSpec.getSize(measureSpec) == 0;
        }

        @Override
        public Bitmap prepareItemContent(final Integer day, final CancellationSignal stop) {
            return chart(day, stop);
        }

        @Override
        @NonNull
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            if (viewType != 0) {
                throw new IllegalArgumentException("Unsupported viewType: " + viewType);
            }
            final TideCard card;
            if (mViewFactory != null) {
                card = (TideCard) mViewFactory.createView(context, parent, viewType);
            } else {
                final LayoutInflater inflater = LayoutInflater.from(context);
                card = (TideCard) inflater.inflate(R.layout.recycling_card, parent, false);
            }
            card.register(mTotals, mTotals.created());
            return card;
        }

        @Override
        public void bindView(
                final int position, @NonNull final View view, @NonNull final ViewGroup parent) {
            bindView(position, view, parent, null);
        }

        @Override
        public void bindView(
                final int position,
                @NonNull final View view,
                @NonNull final ViewGroup parent,
                final Object prepared) {
            Objects.requireNonNull(parent, "parent");
            final int day = getItem(position);
            final boolean hasPrepared = prepared instanceof Bitmap;
            final Bitmap chart = hasPrepared ? (Bitmap) prepared : chart(day, null);
            if (hasPrepared) {
                mTotals.prepared();
            }
            final TideCard card = (TideCard) view;
            if (card.markBound()) {
                mTotals.reused();
            }
            card.show(day, chart, mTotals.bound());
        }

        @Override
        public Object prepareItem(final int position) {
            return chart(getItem(position), null);
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View recycled,
                final ViewGroup parent,
                final Bitmap chart) {
            final View card =
                    recycled != null ? recycled : createView(parent.getContext(), parent, 0);
            bindView(position, card, parent, chart);
            return card;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View card =
                    recycled != null ? recycled : createView(parent.getContext(), parent, 0);
            bindView(position, card, parent, null);
            return card;
        }

        static void clearPixelBuffer() {
            PIXEL_BUFFER.remove();
        }

        static int getBufferAllocationCountForTest() {
            return sBufferAllocationCountForTest;
        }

        static void resetBufferAllocationCountForTest() {
            PIXEL_BUFFER.remove();
            sBufferAllocationCountForTest = 0;
        }

        private static int[] acquirePixelBuffer() {
            int[] pixels = PIXEL_BUFFER.get();
            if (pixels == null || pixels.length != WIDTH * HEIGHT) {
                pixels = new int[WIDTH * HEIGHT];
                PIXEL_BUFFER.set(pixels);
                sBufferAllocationCountForTest++;
            }
            return pixels;
        }

        private static Bitmap chart(final int day, final CancellationSignal stop) {
            final int[] pixels = acquirePixelBuffer();
            for (int x = 0; x < WIDTH; x++) {
                if (stop != null && stop.isCanceled()) return null;
                final double time = day + (double) x / WIDTH;
                final double phase = 2 * Math.PI * time;
                final double primary = 0.31 * Math.sin(1.93 * phase);
                final double secondary = 0.16 * Math.sin(phase);
                final double level = 0.5 + primary + secondary;
                final int surface = Math.max(0, Math.min(HEIGHT, (int) (level * HEIGHT)));
                for (int y = 0; y < surface; y++) {
                    pixels[y * WIDTH + x] = 0;
                }
                for (int y = surface; y < HEIGHT; y++) {
                    pixels[y * WIDTH + x] = y < surface + 4 ? CREST : SEA;
                }
            }
            return Bitmap.createBitmap(pixels, WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        }
    }

    static final class Totals implements Runnable {
        private final View mPage;
        private boolean mPending;
        private boolean mDetached;
        private int mCreated;
        private int mReused;
        private int mPrepared;
        private int mUnbound;
        private int mReleased;

        Totals(final View page) {
            mPage = page;
        }

        int created() {
            if (mDetached) {
                return 0;
            }
            mCreated++;
            changed();
            return mCreated;
        }

        void reused() {
            if (mDetached) {
                return;
            }
            mReused++;
            changed();
        }

        int bound() {
            if (mDetached) {
                return 0;
            }
            changed();
            return binds();
        }

        void prepared() {
            if (mDetached) {
                return;
            }
            mPrepared++;
            changed();
        }

        void unbound() {
            if (mDetached) {
                return;
            }
            mUnbound++;
            changed();
        }

        void released() {
            if (mDetached) {
                return;
            }
            mReleased++;
            changed();
        }

        void detach() {
            mDetached = true;
            mPending = false;
            mPage.removeCallbacks(this);
        }

        private int binds() {
            return mCreated + mReused;
        }

        void changed() {
            if (mDetached || mPending) {
                return;
            }
            mPending = true;
            mPage.post(this);
        }

        @Override
        public void run() {
            mPending = false;
            if (mDetached) {
                return;
            }
            display(R.id.recycling_created, R.string.recycling_created, mCreated);
            display(R.id.recycling_reused, R.string.recycling_reused, mReused);
            display(R.id.recycling_binds, R.string.recycling_binds, binds());
            display(R.id.recycling_prepared, R.string.recycling_prepared, mPrepared);
            display(R.id.recycling_unbound, R.string.recycling_unbound, mUnbound);
            display(R.id.recycling_released, R.string.recycling_released, mReleased);
        }

        private void display(final int target, final int label, final int count) {
            final TextView text = mPage.findViewById(target);
            text.setText(mPage.getResources().getString(label, count));
        }
    }

    private static final class FlingStatusRunnable implements Runnable {
        private final RecyclingActivity mActivity;

        FlingStatusRunnable(final RecyclingActivity activity) {
            mActivity = activity;
        }

        @Override
        public void run() {
            mActivity.runPendingFlingLayerStatus();
        }
    }
}
