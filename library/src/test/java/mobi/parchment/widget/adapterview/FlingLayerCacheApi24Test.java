// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.ROW_H;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.VIEWPORT_H;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.VIEWPORT_W;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.host;
import static org.assertj.core.api.Assertions.assertThat;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.CountingAdapter;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.CountingRow;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.ProbeListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.N, qualifiers = "mdpi")
public final class FlingLayerCacheApi24Test {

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
    public void api24_enablingIsSafeNoOpWithZeroCachedLayers() {
        assertThat(FlingLayerCache.defaultLayerFactory()).isNull();
        final ProbeListView list = new ProbeListView(mHost.mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        list.setFlingLayerCachingEnabled(true);
        mHost.mount(list, VIEWPORT_W, VIEWPORT_H);

        assertThat(list.isFlingLayerCachingEnabled()).isTrue();
        assertThat(list.getCachedFlingLayerCount()).isZero();

        mHost.startFastFling(list, -3000f);
        final Bitmap bitmap = Bitmap.createBitmap(VIEWPORT_W, VIEWPORT_H, Bitmap.Config.ARGB_8888);
        list.draw(new Canvas(bitmap));
        bitmap.recycle();

        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isSupported()).isFalse();
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()).isFalse();

        // Direct null-factory cache fast-returns without observer work or caching.
        final FlingLayerCache unsupported = new FlingLayerCache(mHost.mActivity, null);
        assertThat(unsupported.isSupported()).isFalse();
        unsupported.attach();
        final CountingRow row = mHost.makeMeasuredRow(VIEWPORT_W, ROW_H);
        unsupported.onChildAttached(row);
        assertThat(
                        unsupported.updateMotionState(
                                AdapterAnimator.State.flinging,
                                2000f,
                                1f,
                                ThermalGovernor.Tier.NOMINAL,
                                false,
                                false,
                                false))
                .isFalse();
        assertThat(unsupported.isActive()).isFalse();
        assertThat(unsupported.onDescendantInvalidated(row)).isFalse();
        assertThat(unsupported.getLiveLayerCount()).isZero();
        unsupported.detach();
    }
}
