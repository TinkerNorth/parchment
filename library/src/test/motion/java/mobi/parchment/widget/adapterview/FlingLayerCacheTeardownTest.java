// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.FRAME_60HZ_NANOS;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.ROW_H;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.VIEWPORT_H;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.VIEWPORT_W;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.drawWithRealRecordingCanvas;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.host;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.ContentResolver;
import android.content.Context;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EdgeEffect;
import java.time.Duration;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.CountingAdapter;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.CountingRow;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.ProbeListView;
import mobi.parchment.widget.adapterview.SharedTestViews.FakeThermalSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "mdpi")
public final class FlingLayerCacheTeardownTest {

    private final FlingLayerCacheTestSupport mHost = new FlingLayerCacheTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @After
    public void tearDown() {
        mHost.tearDown();
    }

    @Test
    public void zeroPersistentVramTeardown_coversEveryLifecycleInputThermalAndMutationTrigger() {
        final ProbeListView list = new ProbeListView(mHost.mActivity);
        final IncrementalCountingAdapter adapter =
                new IncrementalCountingAdapter(200, VIEWPORT_W, ROW_H);
        list.setAdapter(adapter);
        mHost.mount(list, VIEWPORT_W, VIEWPORT_H);
        list.setFlingLayerCachingEnabled(true);

        // 1. ACTION_DOWN via dispatchTouchEvent.
        mHost.activateAndCache(list);
        final long now = SystemClock.uptimeMillis();
        final MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 50f, 50f, 0);
        try {
            list.dispatchTouchEvent(down);
        } finally {
            down.recycle();
        }
        assertThat(list.getCachedFlingLayerCount()).isZero();

        // 2. ACTION_DOWN directly via onTouchEvent (non-dispatched).
        mHost.activateAndCache(list);
        final MotionEvent rawDown =
                MotionEvent.obtain(now + 10, now + 10, MotionEvent.ACTION_DOWN, 50f, 50f, 0);
        try {
            list.onTouchEvent(rawDown);
        } finally {
            rawDown.recycle();
        }
        assertThat(list.getCachedFlingLayerCount()).isZero();

        // 3. stopScroll().
        mHost.activateAndCache(list);
        list.stopScroll();
        assertThat(list.getCachedFlingLayerCount()).isZero();

        // 4. scrollByPixels() (scrollForInput).
        mHost.activateAndCache(list);
        list.scrollByPixels(20);
        assertThat(list.getCachedFlingLayerCount()).isZero();

        // 5. setEnabled(false).
        mHost.activateAndCache(list);
        list.setEnabled(false);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        list.setEnabled(true);

        // 6. setFlingLayerCachingEnabled(false) discards and invalidates host.
        mHost.activateAndCache(list);
        list.mInvalidateCalls = 0;
        list.setFlingLayerCachingEnabled(false);
        assertThat(list.isFlingLayerCachingEnabled()).isFalse();
        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(list.mInvalidateCalls).isGreaterThanOrEqualTo(1);
        list.setFlingLayerCachingEnabled(true);

        // 7. onVisibilityChanged(INVISIBLE).
        mHost.activateAndCache(list);
        list.setVisibility(View.INVISIBLE);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        list.setVisibility(View.VISIBLE);

        // 8. setLayerType(LAYER_TYPE_SOFTWARE).
        mHost.activateAndCache(list);
        list.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        mHost.startFastFling(list, -3000f);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        list.setLayerType(View.LAYER_TYPE_NONE, null);

        // 9. ThermalGovernor.Tier.SEVERE discards and suppresses until cooled.
        final FakeThermalSource thermalSource = new FakeThermalSource();
        host(list)
                .mFramePipeline
                .mTelemetry
                .installThermalGovernorForTest(new ThermalGovernor(thermalSource));
        mHost.activateAndCache(list);
        thermalSource.mStatus = ThermalGovernor.STATUS_SEVERE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2));
        assertThat(host(list).mFramePipeline.mTelemetry.updateThermalTierAndApplyPrefetch())
                .isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        mHost.startFastFling(list, -3000f);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        thermalSource.mStatus = ThermalGovernor.STATUS_NONE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2));
        assertThat(host(list).mFramePipeline.mTelemetry.updateThermalTierAndApplyPrefetch())
                .isEqualTo(ThermalGovernor.Tier.NOMINAL);

        // 10. ANIMATOR_DURATION_SCALE == 0 live via ContentObserver + pre-attach.
        mHost.activateAndCache(list);
        list.mInvalidateCalls = 0;
        final ContentResolver resolver = mHost.mActivity.getContentResolver();
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(list.mInvalidateCalls).isGreaterThanOrEqualTo(1);
        mHost.startFastFling(list, -3000f);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isZero();

        // Preset reduced motion before attaching a fresh list also keeps caching off.
        final ProbeListView reducedList = new ProbeListView(mHost.mActivity);
        reducedList.setAdapter(new CountingAdapter(30, VIEWPORT_W, ROW_H));
        reducedList.setFlingLayerCachingEnabled(true);
        mHost.mount(reducedList, VIEWPORT_W, VIEWPORT_H);
        mHost.startFastFling(reducedList, -3000f);
        drawWithRealRecordingCanvas(reducedList);
        assertThat(reducedList.getCachedFlingLayerCount()).isZero();
        mHost.mRoot.removeView(reducedList);

        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        shadowOf(Looper.getMainLooper()).idle();

        // 11. mPassive = true via setSceneHost.
        mHost.activateAndCache(list);
        host(list)
                .setSceneHost(
                        new SceneHost() {
                            @Override
                            public void onForegroundCommitted() {}

                            @Override
                            public void onSceneDataChanged() {}
                        },
                        true);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        host(list).setSceneHost(null, false);

        // 12. Active EdgeEffect prevents caching and discards.
        list.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        list.setEdgeEffectFactory((h, e) -> new ActiveEdgeEffect(h.getContext()));
        mHost.activateAndCache(list);
        host(list).edges().pull(40, 50f, true);
        assertThat(host(list).edges().isActive()).isTrue();
        mHost.startFastFling(list, -3000f);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        host(list).edges().finish();
        list.setEdgeEffectFactory(null);

        // 13. Granular adapter updates, notifyDataSetChanged(), swapAdapter(), and setAdapter().
        mHost.activateAndCache(list);
        adapter.notifyItemRangeChanged(0, 1, null);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        mHost.mountLayout(list);

        mHost.activateAndCache(list);
        adapter.insertAt(0, 1);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        mHost.mountLayout(list);

        mHost.activateAndCache(list);
        adapter.notifyDataSetChanged();
        assertThat(list.getCachedFlingLayerCount()).isZero();
        mHost.mountLayout(list);

        mHost.activateAndCache(list);
        list.swapAdapter(new CountingAdapter(200, VIEWPORT_W, ROW_H), true);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        mHost.mountLayout(list);

        mHost.activateAndCache(list);
        list.setAdapter(new CountingAdapter(200, VIEWPORT_W, ROW_H));
        assertThat(list.getCachedFlingLayerCount()).isZero();
        mHost.mountLayout(list);

        // 14. Child detach/recycle (detachViewForLayout & removeViewInAdapterView).
        mHost.activateAndCache(list);
        final int beforeChildRemoval = list.getCachedFlingLayerCount();
        assertThat(beforeChildRemoval).isGreaterThanOrEqualTo(2);
        final View firstChild = list.getChildAt(0);
        final View secondChild = list.getChildAt(1);
        host(list).mDetachedHost.detachViewForLayout(firstChild, RemovalReason.SCROLL_OFF);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(beforeChildRemoval - 1);
        list.removeViewInAdapterView(secondChild);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(beforeChildRemoval - 2);
        host(list).mDetachedHost.finishDetachedViews();
        mHost.mountLayout(list);

        // 15. onDetachedFromWindow() discards everything and clears slots cleanly.
        mHost.activateAndCache(list);
        mHost.mRoot.removeView(list);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache()).isNull();

        // Re-attaching re-creates cache cleanly.
        mHost.mount(list, VIEWPORT_W, VIEWPORT_H);
        mHost.activateAndCache(list);
        assertThat(list.getCachedFlingLayerCount()).isGreaterThan(0);

        // 16. Natural fling deceleration below 250 dp/s exits and leaves 0 VRAM at rest.
        long frameNanos = host(list).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        int steps = 0;
        while (host(list).currentScrollState() != ScrollState.idle && steps < 400) {
            host(list)
                    .mVsyncScheduler
                    .dispatchFrameForTest(frameNanos, frameNanos, frameNanos + 8_000_000L);
            if (host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()) {
                drawWithRealRecordingCanvas(list);
            }
            frameNanos += FRAME_60HZ_NANOS;
            steps++;
        }
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()).isFalse();
    }

    private static final class IncrementalCountingAdapter extends IncrementalAdapter {
        private int mCount;
        private final int mWidth;
        private final int mHeight;

        IncrementalCountingAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
        }

        void insertAt(final int position, final int count) {
            mCount += count;
            notifyItemRangeInserted(position, count);
        }

        @Override
        public int getCount() {
            return mCount;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final CountingRow row =
                    convertView instanceof CountingRow
                            ? (CountingRow) convertView
                            : new CountingRow(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return row;
        }
    }

    private static final class ActiveEdgeEffect extends EdgeEffect {
        private boolean mActive;

        ActiveEdgeEffect(final Context context) {
            super(context);
        }

        @Override
        public void onPull(final float deltaDistance) {
            super.onPull(deltaDistance);
            mActive = true;
        }

        @Override
        public void onPull(final float deltaDistance, final float displacement) {
            super.onPull(deltaDistance, displacement);
            mActive = true;
        }

        @Override
        public void finish() {
            mActive = false;
            super.finish();
        }

        @Override
        public boolean isFinished() {
            return !mActive;
        }
    }
}
