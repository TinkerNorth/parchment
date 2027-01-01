// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RenderNode;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.Xml;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AlphaAnimation;
import android.webkit.WebView;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.EdgeEffect;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.VideoView;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;
import org.xmlpull.v1.XmlPullParser;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "mdpi")
public final class FlingLayerCacheTest {

    private static final int VIEWPORT_W = 300;
    private static final int VIEWPORT_H = 300;
    private static final int ROW_H = 100;
    private static final long FRAME_60HZ_NANOS = 16_666_667L;

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @After
    public void tearDown() {
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void defaultsToOffAndLeavesZeroCachedLayersDuringFastFling() {
        final ProbeListView list = new ProbeListView(mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mount(list, VIEWPORT_W, VIEWPORT_H);

        assertThat(list.isFlingLayerCachingEnabled()).isFalse();
        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache()).isNull();

        startFastFling(list, -3000f);
        drawWithRealRecordingCanvas(list);

        assertThat(list.isFlingLayerCachingEnabled()).isFalse();
        assertThat(list.getCachedFlingLayerCount()).isZero();
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.N, qualifiers = "mdpi")
    public void api24_enablingIsSafeNoOpWithZeroCachedLayers() {
        assertThat(FlingLayerCache.defaultLayerFactory()).isNull();
        final ProbeListView list = new ProbeListView(mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        list.setFlingLayerCachingEnabled(true);
        mount(list, VIEWPORT_W, VIEWPORT_H);

        assertThat(list.isFlingLayerCachingEnabled()).isTrue();
        assertThat(list.getCachedFlingLayerCount()).isZero();

        startFastFling(list, -3000f);
        final Bitmap bitmap = Bitmap.createBitmap(VIEWPORT_W, VIEWPORT_H, Bitmap.Config.ARGB_8888);
        list.draw(new Canvas(bitmap));
        bitmap.recycle();

        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isSupported()).isFalse();
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()).isFalse();

        // Direct null-factory cache fast-returns without observer work or caching.
        final FlingLayerCache unsupported = new FlingLayerCache(mActivity, null);
        assertThat(unsupported.isSupported()).isFalse();
        unsupported.attach();
        final CountingRow row = makeMeasuredRow(VIEWPORT_W, ROW_H);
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

    @Test
    public void api35_realRenderNodeRecordsOnceReusesOnNextDrawAndRejectsSoftwareAndFakeHwCanvas() {
        final ProbeListView list = new ProbeListView(mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(500);
        list.setFlingLayerCachingEnabled(true);

        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(
                        host(list)
                                .mFramePipeline
                                .needsParentRedrawOnMove(Build.VERSION_CODES.VANILLA_ICE_CREAM))
                .isFalse();

        startFastFling(list, -3000f);
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()).isTrue();
        assertThat(
                        host(list)
                                .mFramePipeline
                                .needsParentRedrawOnMove(Build.VERSION_CODES.VANILLA_ICE_CREAM))
                .isTrue();

        final int visibleCount = list.getChildCount();
        assertThat(visibleCount).isGreaterThanOrEqualTo(3);

        resetChildDrawCounts(list);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(visibleCount);
        for (int i = 0; i < visibleCount; i++) {
            assertThat(((CountingRow) list.getChildAt(i)).mDrawCount).isEqualTo(1);
        }

        // Second draw with unchanged children reuses RenderNode display lists without child.draw().
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(visibleCount);
        for (int i = 0; i < visibleCount; i++) {
            assertThat(((CountingRow) list.getChildAt(i)).mDrawCount).isEqualTo(1);
        }

        // Multi-frame fling persistence: advancing 3 real VSYNC frames moves retained children via
        // offsetTopAndBottom without invalidating or re-recording their cached RenderNodes.
        final CountingRow retainedRow = (CountingRow) list.getChildAt(list.getChildCount() - 1);
        final int retainedInitialTop = retainedRow.getTop();
        final int retainedDrawsBefore = retainedRow.mDrawCount;
        long nextFrameNanos = host(list).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        for (int frame = 0; frame < 3; frame++) {
            host(list)
                    .mVsyncScheduler
                    .dispatchFrameForTest(
                            nextFrameNanos, nextFrameNanos, nextFrameNanos + 8_000_000L);
            drawWithRealRecordingCanvas(list);
            nextFrameNanos += FRAME_60HZ_NANOS;
        }
        assertThat(retainedRow.getParent()).isSameAs(list);
        assertThat(retainedRow.getTop()).isNotEqualTo(retainedInitialTop);
        assertThat(retainedRow.mDrawCount).isEqualTo(retainedDrawsBefore);
        assertThat(list.getCachedFlingLayerCount()).isGreaterThanOrEqualTo(3);

        // Software Canvas draw falls back cleanly to real View draw without throwing.
        final int currentVisible = list.getChildCount();
        resetChildDrawCounts(list);
        final Bitmap bitmap = Bitmap.createBitmap(VIEWPORT_W, VIEWPORT_H, Bitmap.Config.ARGB_8888);
        list.draw(new Canvas(bitmap));
        bitmap.recycle();
        for (int i = 0; i < currentVisible; i++) {
            assertThat(((CountingRow) list.getChildAt(i)).mDrawCount).isEqualTo(1);
        }

        // Direct FlingLayerCache.drawChildCached on a software Canvas also rejects cleanly.
        final Bitmap swBmp = Bitmap.createBitmap(VIEWPORT_W, VIEWPORT_H, Bitmap.Config.ARGB_8888);
        assertThat(
                        host(list)
                                .mFramePipeline
                                .mTelemetry
                                .flingLayerCache()
                                .drawChildCached(
                                        new Canvas(swBmp), list.getChildAt(0), 0f, 0f, true))
                .isFalse();
        swBmp.recycle();

        // A non-RecordingCanvas claiming isHardwareAccelerated() == true is safely rejected.
        drawWithRealRecordingCanvas(list);
        final int cachedBeforeFakeHw = list.getCachedFlingLayerCount();
        assertThat(cachedBeforeFakeHw).isGreaterThan(0);
        assertThat(
                        host(list)
                                .mFramePipeline
                                .mTelemetry
                                .flingLayerCache()
                                .drawChildCached(
                                        new FakeHardwareCanvas(), list.getChildAt(0), 0f, 0f, true))
                .isFalse();
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(cachedBeforeFakeHw - 1);
    }

    @Test
    public void hysteresisThresholdsAndStateGating_enterAt600ExitBelow250AndRejectNonFlingStates() {
        final FakeLayerFactory factory = new FakeLayerFactory();
        final FlingLayerCache cache = new FlingLayerCache(mActivity, factory);
        final float density = 2f;
        final CountingRow row = makeMeasuredRow(VIEWPORT_W, ROW_H);
        cache.onChildAttached(row);
        final FakeHardwareCanvas canvas = new FakeHardwareCanvas();

        // 599 dp/s does not activate.
        assertThat(
                        cache.updateMotionState(
                                AdapterAnimator.State.flinging,
                                599f * density,
                                density,
                                ThermalGovernor.Tier.NOMINAL,
                                false,
                                false,
                                false))
                .isFalse();
        assertThat(cache.isActive()).isFalse();

        // Non-finite velocities never activate.
        cache.updateMotionState(
                AdapterAnimator.State.flinging,
                Float.POSITIVE_INFINITY,
                density,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        assertThat(cache.isActive()).isFalse();
        cache.updateMotionState(
                AdapterAnimator.State.flinging,
                Float.NaN,
                density,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        assertThat(cache.isActive()).isFalse();

        // 600 dp/s activates (negative velocity too).
        assertThat(
                        cache.updateMotionState(
                                AdapterAnimator.State.flinging,
                                -600f * density,
                                density,
                                ThermalGovernor.Tier.NOMINAL,
                                false,
                                false,
                                false))
                .isFalse();
        assertThat(cache.isActive()).isTrue();
        assertThat(cache.drawChildCached(canvas, row, 0.25f, -0.5f, true)).isTrue();
        assertThat(cache.getLiveLayerCount()).isEqualTo(1);
        final FakeLayerHandle handle = factory.mCreated.get(0);
        assertThat(handle.hasDisplayList()).isTrue();

        // Decelerating to exactly 250 dp/s stays active and keeps live layer.
        assertThat(
                        cache.updateMotionState(
                                AdapterAnimator.State.flinging,
                                -250f * density,
                                density,
                                ThermalGovernor.Tier.NOMINAL,
                                false,
                                false,
                                false))
                .isFalse();
        assertThat(cache.isActive()).isTrue();
        assertThat(cache.getLiveLayerCount()).isEqualTo(1);

        // Dropping to 249 dp/s exits and immediately discards ALL display lists.
        assertThat(
                        cache.updateMotionState(
                                AdapterAnimator.State.flinging,
                                -249f * density,
                                density,
                                ThermalGovernor.Tier.NOMINAL,
                                false,
                                false,
                                false))
                .isTrue();
        assertThat(cache.isActive()).isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();
        assertThat(handle.hasDisplayList()).isFalse();

        // Every non-flinging AdapterAnimator.State never activates and immediately discards.
        final AdapterAnimator.State[] nonFlingStates = {
            AdapterAnimator.State.scrolling,
            AdapterAnimator.State.snapingTo,
            AdapterAnimator.State.animatingTo,
            AdapterAnimator.State.jumpingTo,
            AdapterAnimator.State.seekingTo,
            AdapterAnimator.State.notMoving
        };
        for (final AdapterAnimator.State rejected : nonFlingStates) {
            cache.updateMotionState(
                    rejected, 4000f, density, ThermalGovernor.Tier.NOMINAL, false, false, false);
            assertThat(cache.isActive()).as("state %s must not activate", rejected).isFalse();

            cache.updateMotionState(
                    AdapterAnimator.State.flinging,
                    1500f,
                    density,
                    ThermalGovernor.Tier.NOMINAL,
                    false,
                    false,
                    false);
            assertThat(cache.drawChildCached(canvas, row, 0f, 0f, true)).isTrue();
            assertThat(cache.getLiveLayerCount()).isEqualTo(1);

            final boolean discarded =
                    cache.updateMotionState(
                            rejected,
                            4000f,
                            density,
                            ThermalGovernor.Tier.NOMINAL,
                            false,
                            false,
                            false);
            assertThat(discarded).as("state %s must discard live layers", rejected).isTrue();
            assertThat(cache.isActive()).isFalse();
            assertThat(cache.getLiveLayerCount()).isZero();
            assertThat(handle.hasDisplayList()).isFalse();
        }
    }

    @Test
    public void dirtyInvalidation_discardsImmediatelyReRecordsOnceThenSuppressesUntilNextFling() {
        final ProbeListView list = new ProbeListView(mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(500);
        list.setFlingLayerCachingEnabled(true);

        startFastFling(list, -3000f);
        resetChildDrawCounts(list);
        drawWithRealRecordingCanvas(list);
        final int initialCount = list.getCachedFlingLayerCount();
        assertThat(initialCount).isGreaterThanOrEqualTo(2);

        final CountingRow row0 = (CountingRow) list.getChildAt(0);
        final CountingRow row1 = (CountingRow) list.getChildAt(1);
        assertThat(row0.mDrawCount).isEqualTo(1);
        assertThat(row1.mDrawCount).isEqualTo(1);

        // 1st invalidation: immediately discards row0, triggers host invalidate, leaves row1 live.
        list.mInvalidateCalls = 0;
        list.onDescendantInvalidated(row0, row0);
        assertThat(list.mInvalidateCalls).isGreaterThanOrEqualTo(1);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(initialCount - 1);

        // Next draw re-records row0 (invalidation #1 < MAX_INVALIDATIONS_PER_FLING == 2).
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(initialCount);
        assertThat(row0.mDrawCount).isEqualTo(2);
        assertThat(row1.mDrawCount).isEqualTo(1);

        // 2nd invalidation in same fling: discards row0 and suppresses it for remainder of fling.
        list.mInvalidateCalls = 0;
        list.onDescendantInvalidated(row0, row0);
        assertThat(list.mInvalidateCalls).isGreaterThanOrEqualTo(1);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(initialCount - 1);

        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(initialCount - 1);
        assertThat(row0.mDrawCount).isEqualTo(3);
        assertThat(row1.mDrawCount).isEqualTo(1);

        // Subsequent dirty draw still bypasses cache for noisy row0 without thrashing.
        row0.invalidate();
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(initialCount - 1);
        assertThat(row0.mDrawCount).isEqualTo(4);
        assertThat(row1.mDrawCount).isEqualTo(1);

        // Stop fling and start a new fling: suppression resets so row0 caches and reuses again.
        list.stopScroll();
        assertThat(list.getCachedFlingLayerCount()).isZero();
        startFastFling(list, 3000f);
        assertThat(row0.getParent()).isSameAs(list);
        row0.mDrawCount = 0;
        drawWithRealRecordingCanvas(list);
        assertThat(row0.mDrawCount).isEqualTo(1);
        assertThat(list.getCachedFlingLayerCount()).isGreaterThanOrEqualTo(2);
        drawWithRealRecordingCanvas(list);
        assertThat(row0.mDrawCount).isEqualTo(1);
    }

    @Test
    public void structuralAndDynamicEligibility_rejectsAllIneligibleViewsAndEnforcesCapOf24() {
        final View[] ineligibleViews = {
            new CarouselWindow(mActivity),
            new EditText(mActivity),
            new SurfaceView(mActivity),
            new VideoView(mActivity),
            new TextureView(mActivity),
            new WebView(mActivity),
            new ProgressBar(mActivity)
        };
        for (final View bad : ineligibleViews) {
            assertThat(FlingLayerCache.isStructurallyEligible(bad))
                    .as("direct %s must be ineligible", bad.getClass().getSimpleName())
                    .isFalse();
            final FrameLayout wrapper = new FrameLayout(mActivity);
            wrapper.addView(bad);
            assertThat(FlingLayerCache.isStructurallyEligible(wrapper))
                    .as("nested %s must be ineligible", bad.getClass().getSimpleName())
                    .isFalse();
        }
        final FrameLayout swDescendantHost = new FrameLayout(mActivity);
        final View swLeaf = new View(mActivity);
        swLeaf.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        swDescendantHost.addView(swLeaf);
        assertThat(FlingLayerCache.isStructurallyEligible(swDescendantHost)).isFalse();

        // MaskedCarouselView wraps rows in CarouselWindow, so it never caches layers.
        final MaskedCarouselView<CountingAdapter> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setAdapter(new CountingAdapter(10, 180, 180));
        mount(carousel, VIEWPORT_W, 200);
        carousel.setFlingLayerCachingEnabled(true);
        host(carousel)
                .mFramePipeline
                .mTelemetry
                .flingLayerCache()
                .updateMotionState(
                        AdapterAnimator.State.flinging,
                        2000f,
                        1f,
                        ThermalGovernor.Tier.NOMINAL,
                        false,
                        false,
                        false);
        drawWithRealRecordingCanvas(carousel);
        assertThat(carousel.getCachedFlingLayerCount()).isZero();

        // Dynamic eligibility checks (and discarding previously cached layer on dynamic change).
        final FakeLayerFactory factory = new FakeLayerFactory();
        final FlingLayerCache cache = new FlingLayerCache(mActivity, factory);
        cache.updateMotionState(
                AdapterAnimator.State.flinging,
                1500f,
                1f,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        final FakeHardwareCanvas hwCanvas = new FakeHardwareCanvas();

        assertDynamicRejection(cache, hwCanvas, v -> v.setVisibility(View.INVISIBLE));
        assertDynamicRejection(cache, hwCanvas, v -> v.setVisibility(View.GONE));
        assertDynamicRejection(cache, hwCanvas, v -> v.setAlpha(0.5f));
        assertDynamicRejection(cache, hwCanvas, v -> v.setElevation(4f));
        assertDynamicRejection(cache, hwCanvas, v -> v.setTranslationX(2f));
        assertDynamicRejection(cache, hwCanvas, v -> v.setTranslationY(-1f));
        assertDynamicRejection(cache, hwCanvas, v -> v.setTranslationZ(1f));
        assertDynamicRejection(cache, hwCanvas, v -> v.setScaleX(0.9f));
        assertDynamicRejection(cache, hwCanvas, v -> v.setScaleY(1.1f));
        assertDynamicRejection(cache, hwCanvas, v -> v.setRotation(5f));
        assertDynamicRejection(cache, hwCanvas, v -> v.setRotationX(5f));
        assertDynamicRejection(cache, hwCanvas, v -> v.setRotationY(5f));
        assertDynamicRejection(cache, hwCanvas, v -> v.setScrollX(3));
        assertDynamicRejection(cache, hwCanvas, v -> v.setScrollY(3));
        assertDynamicRejection(cache, hwCanvas, v -> v.setClipBounds(new Rect(0, 0, 10, 10)));
        assertDynamicRejection(cache, hwCanvas, v -> v.setClipToOutline(true));
        assertDynamicRejection(
                cache, hwCanvas, v -> v.setLayerType(View.LAYER_TYPE_SOFTWARE, null));
        assertDynamicRejection(
                cache, hwCanvas, v -> v.setLayerType(View.LAYER_TYPE_HARDWARE, null));
        assertDynamicRejection(cache, hwCanvas, v -> v.setTransitionAlpha(0.5f));
        assertDynamicRejection(cache, hwCanvas, v -> BlurEffects.apply(v, 8f));
        // Clearing BlurEffects restores eligibility cleanly.
        final CountingRow blurRow = makeMeasuredRow(120, 80);
        cache.onChildAttached(blurRow);
        assertThat(BlurEffects.apply(blurRow, 8f)).isTrue();
        assertThat(cache.drawChildCached(hwCanvas, blurRow, 0f, 0f, true)).isFalse();
        BlurEffects.clear(blurRow);
        assertThat(cache.drawChildCached(hwCanvas, blurRow, 0f, 0f, true)).isTrue();
        assertThat(cache.getLiveLayerCount()).isEqualTo(1);
        assertThat(BlurEffects.apply(blurRow, 6f)).isTrue();
        assertThat(cache.drawChildCached(hwCanvas, blurRow, 0f, 0f, true)).isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();
        assertThat(BlurEffects.apply(blurRow, 0f)).isFalse();
        assertThat(cache.drawChildCached(hwCanvas, blurRow, 0f, 0f, true)).isTrue();
        cache.removeChild(blurRow);

        // API 29+ getAnimationMatrix() != null is rejected and discards any live layer.
        // Robolectric's native RenderNode stubs nGetAnimationMatrix to false, so override
        // getAnimationMatrix() on a real View subclass to exercise the API 29+ check directly.
        final AnimationMatrixRow animMatrixRow = new AnimationMatrixRow(mActivity);
        animMatrixRow.measure(
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY));
        animMatrixRow.layout(0, 0, 120, 80);
        cache.onChildAttached(animMatrixRow);
        assertThat(cache.drawChildCached(hwCanvas, animMatrixRow, 0f, 0f, true)).isTrue();
        assertThat(cache.getLiveLayerCount()).isEqualTo(1);
        final Matrix animMatrix = new Matrix();
        animMatrix.setTranslate(4f, 0f);
        animMatrixRow.mAnimationMatrix = animMatrix;
        assertThat(cache.drawChildCached(hwCanvas, animMatrixRow, 0f, 0f, true)).isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();
        animMatrixRow.mAnimationMatrix = null;
        assertThat(cache.drawChildCached(hwCanvas, animMatrixRow, 0f, 0f, true)).isTrue();
        cache.removeChild(animMatrixRow);

        assertDynamicRejection(cache, hwCanvas, v -> v.setHasTransientState(true));
        assertDynamicRejection(cache, hwCanvas, View::requestLayout);
        assertDynamicRejection(cache, hwCanvas, v -> v.setAnimation(new AlphaAnimation(1f, 0f)));

        // Unclipped host (clipChildren == false) is rejected and discards any previously live slot.
        final CountingRow unclippedRow = makeMeasuredRow(120, 80);
        cache.onChildAttached(unclippedRow);
        assertThat(cache.drawChildCached(hwCanvas, unclippedRow, 0f, 0f, true)).isTrue();
        assertThat(cache.getLiveLayerCount()).isEqualTo(1);
        assertThat(cache.drawChildCached(hwCanvas, unclippedRow, 0f, 0f, false)).isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();
        cache.removeChild(unclippedRow);

        // Dimension and area caps: > 4096 px or > 2048 * 2048 px rejected; boundary allowed.
        assertThat(cache.drawChildCached(hwCanvas, makeMeasuredRow(4097, 100), 0f, 0f, true))
                .isFalse();
        assertThat(cache.drawChildCached(hwCanvas, makeMeasuredRow(100, 4097), 0f, 0f, true))
                .isFalse();
        assertThat(cache.drawChildCached(hwCanvas, makeMeasuredRow(2049, 2049), 0f, 0f, true))
                .isFalse();
        assertThat(cache.drawChildCached(hwCanvas, makeMeasuredRow(0, 100), 0f, 0f, true))
                .isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();

        final CountingRow maxSquare = makeMeasuredRow(2048, 2048);
        assertThat(cache.drawChildCached(hwCanvas, maxSquare, 0f, 0f, true)).isTrue();
        final CountingRow maxWide = makeMeasuredRow(4096, 1024);
        assertThat(cache.drawChildCached(hwCanvas, maxWide, 0f, 0f, true)).isTrue();
        assertThat(cache.getLiveLayerCount()).isEqualTo(2);
        cache.deactivateAndDiscard(true);

        // Hard VRAM cap: MAX_CACHED_LAYERS == 24.
        cache.updateMotionState(
                AdapterAnimator.State.flinging,
                1500f,
                1f,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        final List<CountingRow> rows = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            final CountingRow row = makeMeasuredRow(100, 100);
            rows.add(row);
            cache.onChildAttached(row);
            final boolean cached = cache.drawChildCached(hwCanvas, row, 0f, 0f, true);
            assertThat(cached).isEqualTo(i < FlingLayerCache.MAX_CACHED_LAYERS);
        }
        assertThat(cache.getLiveLayerCount()).isEqualTo(FlingLayerCache.MAX_CACHED_LAYERS);

        // Removing one cached child frees a slot for the 25th row.
        assertThat(cache.removeChild(rows.get(0))).isTrue();
        assertThat(cache.getLiveLayerCount()).isEqualTo(FlingLayerCache.MAX_CACHED_LAYERS - 1);
        assertThat(cache.drawChildCached(hwCanvas, rows.get(24), 0f, 0f, true)).isTrue();
        assertThat(cache.getLiveLayerCount()).isEqualTo(FlingLayerCache.MAX_CACHED_LAYERS);
    }

    @Test
    public void pinnedStickyHeadingIsBypassedWhileBodyTilesCache() {
        final ProbeGridPatternView grid = ProbeGridPatternView.createVertical(mActivity);
        final SectionAdapter sections = new SectionAdapter(4, false);
        sections.insertSection(0, new CountingAdapter(20, VIEWPORT_W, ROW_H));
        sections.insertSection(1, new CountingAdapter(20, VIEWPORT_W, ROW_H));
        grid.setSectionLayoutLookup(child -> SectionLayout.grid(1).withPinnedHeader(60));
        grid.setAdapter(sections);
        mount(grid, VIEWPORT_W, VIEWPORT_H);
        grid.setFlingLayerCachingEnabled(true);

        // Scroll slightly so the section header is actively pinned.
        grid.scrollByPixels(40);
        final View pinned = grid.sceneLayout().getPinnedHeading();
        assertThat(pinned).isNotNull();

        startFastFling(grid, -3000f);
        drawWithRealRecordingCanvas(grid);

        final View pinnedAfter = grid.sceneLayout().getPinnedHeading();
        assertThat(pinnedAfter).isNotNull();
        final int expectedBody = grid.getChildCount() - 1;
        assertThat(expectedBody).isGreaterThan(0);
        assertThat(grid.getCachedFlingLayerCount()).isEqualTo(expectedBody);

        // Advancing a real VSYNC frame offsets GridPatternView body tiles via
        // ScrollDirectionManager.offsetView without invalidating their cached layers.
        CountingRow retainedBody = null;
        for (int index = 0; index < grid.getChildCount(); index++) {
            final View candidate = grid.getChildAt(index);
            if (candidate != pinnedAfter && candidate instanceof CountingRow) {
                if (retainedBody == null || candidate.getTop() > retainedBody.getTop()) {
                    retainedBody = (CountingRow) candidate;
                }
            }
        }
        assertThat(retainedBody).isNotNull();
        final int bodyTopBefore = retainedBody.getTop();
        final int bodyDrawsBefore = retainedBody.mDrawCount;
        final long nextFrameNanos =
                host(grid).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        host(grid)
                .mVsyncScheduler
                .dispatchFrameForTest(nextFrameNanos, nextFrameNanos, nextFrameNanos + 8_000_000L);
        drawWithRealRecordingCanvas(grid);
        assertThat(retainedBody.getParent()).isSameAs(grid);
        assertThat(retainedBody.getTop()).isNotEqualTo(bodyTopBefore);
        assertThat(retainedBody.mDrawCount).isEqualTo(bodyDrawsBefore);
    }

    @Test
    public void rowInvalidationDuringLayoutFrame_isNotSwallowedAndNonMovementOnLayoutDiscards() {
        final ProbeListView list = new ProbeListView(mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(500);
        list.setFlingLayerCachingEnabled(true);

        final CountingRow targetRow = (CountingRow) list.getChildAt(list.getChildCount() - 1);
        final StateListDrawable statefulBg = new StateListDrawable();
        statefulBg.addState(
                new int[] {android.R.attr.state_selected}, new ColorDrawable(Color.BLUE));
        statefulBg.addState(new int[] {}, new ColorDrawable(Color.GRAY));
        targetRow.setBackground(statefulBg);
        mountLayout(list);

        startFastFling(list, -3000f);
        final int childCount = list.getChildCount();
        assertThat(childCount).isGreaterThanOrEqualTo(3);
        final CountingRow siblingRow = (CountingRow) list.getChildAt(childCount - 2);
        assertThat(siblingRow).isNotSameAs(targetRow);

        resetChildDrawCounts(list);
        drawWithRealRecordingCanvas(list);
        assertThat(targetRow.mDrawCount).isEqualTo(1);
        assertThat(siblingRow.mDrawCount).isEqualTo(1);

        // Trigger row-root setSelected(true) from inside OnScrollListener.onScrolled
        // (which executes while mInLayoutFrame == true): must invalidate targetRow without
        // disturbing siblingRow moved via ScrollDirectionManager.offsetView().
        final int[] listenerPhase = {0};
        list.addOnScrollListener(
                new OnScrollListener() {
                    @Override
                    public void onScrolled(
                            final AbstractAdapterView<?, ?> view, final int displacement) {
                        if (listenerPhase[0] == 0) {
                            listenerPhase[0] = 1;
                            targetRow.setSelected(true);
                        } else if (listenerPhase[0] == 1) {
                            listenerPhase[0] = 2;
                            targetRow.invalidate();
                        }
                    }

                    @Override
                    public void onScrollStateChanged(
                            final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {}
                });

        long frameNanos = host(list).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        host(list)
                .mVsyncScheduler
                .dispatchFrameForTest(frameNanos, frameNanos, frameNanos + 8_000_000L);
        assertThat(listenerPhase[0]).isEqualTo(1);
        drawWithRealRecordingCanvas(list);
        assertThat(targetRow.getParent()).isSameAs(list);
        assertThat(siblingRow.getParent()).isSameAs(list);
        assertThat(targetRow.mDrawCount).isEqualTo(2);
        assertThat(siblingRow.mDrawCount).isEqualTo(1);

        // Second frame: explicit row.invalidate() inside layoutFrameInternal also is NOT swallowed.
        frameNanos += FRAME_60HZ_NANOS;
        host(list)
                .mVsyncScheduler
                .dispatchFrameForTest(frameNanos, frameNanos, frameNanos + 8_000_000L);
        assertThat(listenerPhase[0]).isEqualTo(2);
        drawWithRealRecordingCanvas(list);
        assertThat(targetRow.mDrawCount).isEqualTo(3);
        assertThat(siblingRow.mDrawCount).isEqualTo(1);

        // Non-movement full onLayout() with unchanged outer bounds must discard all live layers.
        assertThat(list.getCachedFlingLayerCount()).isGreaterThan(0);
        list.requestLayout();
        mountLayout(list);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        drawWithRealRecordingCanvas(list);
        assertThat(siblingRow.mDrawCount).isEqualTo(2);
    }

    @Test
    public void clipChildrenFalseOnHost_rejectsCachingAndDiscardsLiveLayers() {
        final ProbeListView list = new ProbeListView(mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(500);
        list.setFlingLayerCachingEnabled(true);

        activateAndCache(list);
        assertThat(list.getCachedFlingLayerCount()).isGreaterThan(0);

        list.setClipChildren(false);
        resetChildDrawCounts(list);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        for (int i = 0; i < list.getChildCount(); i++) {
            assertThat(((CountingRow) list.getChildAt(i)).mDrawCount).isEqualTo(1);
        }

        list.setClipChildren(true);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(list.getChildCount());
    }

    @Test
    public void dynamicStructuralMutation_rejectsAddedIneligibleChildAndRecoversWhenRemoved() {
        final ProbeListView list = new ProbeListView(mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(500);
        list.setFlingLayerCachingEnabled(true);

        activateAndCache(list);
        final int visibleCount = list.getChildCount();
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(visibleCount);
        final CountingRow row = (CountingRow) list.getChildAt(visibleCount - 1);

        // Dynamically adding a ProgressBar after initial attach rejects caching on re-record.
        final ProgressBar spinner = new ProgressBar(mActivity);
        row.addView(spinner);
        relayoutChildInPlace(row);
        resetChildDrawCounts(list);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(visibleCount - 1);
        assertThat(row.mDrawCount).isEqualTo(1);
        row.invalidate();
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(visibleCount - 1);
        assertThat(row.mDrawCount).isEqualTo(2);

        // Removing the ProgressBar marks structural eligibility dirty and restores caching cleanly.
        row.removeView(spinner);
        relayoutChildInPlace(row);
        row.mDrawCount = 0;
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(visibleCount);
        assertThat(row.mDrawCount).isEqualTo(1);
        drawWithRealRecordingCanvas(list);
        assertThat(row.mDrawCount).isEqualTo(1);

        // Also verify EditText and LAYER_TYPE_SOFTWARE descendants added dynamically to a live
        // slot.
        final FakeLayerFactory factory = new FakeLayerFactory();
        final FlingLayerCache cache = new FlingLayerCache(mActivity, factory);
        cache.updateMotionState(
                AdapterAnimator.State.flinging,
                1500f,
                1f,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        final FakeHardwareCanvas hwCanvas = new FakeHardwareCanvas();
        final CountingRow editHost = makeMeasuredRow(120, 80);
        cache.onChildAttached(editHost);
        assertThat(cache.drawChildCached(hwCanvas, editHost, 0f, 0f, true)).isTrue();
        final EditText editor = new EditText(mActivity);
        editHost.addView(editor);
        relayoutChildInPlace(editHost);
        cache.onDescendantInvalidated(editHost);
        assertThat(cache.drawChildCached(hwCanvas, editHost, 0f, 0f, true)).isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();

        final CountingRow swHost = makeMeasuredRow(120, 80);
        cache.onChildAttached(swHost);
        assertThat(cache.drawChildCached(hwCanvas, swHost, 0f, 0f, true)).isTrue();
        final View swChild = new View(mActivity);
        swChild.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        swHost.addView(swChild);
        relayoutChildInPlace(swHost);
        cache.onDescendantInvalidated(swHost);
        assertThat(cache.drawChildCached(hwCanvas, swHost, 0f, 0f, true)).isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();
    }

    @Test
    public void windowVisibilityGoneAndDisabledState_stayInactiveAcrossCoastingFlingFrames() {
        final ProbeListView list = new ProbeListView(mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(500);
        list.setFlingLayerCachingEnabled(true);

        // Window visibility GONE tears down immediately and stays inactive across coasting frames.
        activateAndCache(list);
        setWindowVisibility(list, View.GONE);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()).isFalse();

        long frameNanos = host(list).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        for (int frame = 0; frame < 2; frame++) {
            host(list)
                    .mVsyncScheduler
                    .dispatchFrameForTest(frameNanos, frameNanos, frameNanos + 8_000_000L);
            drawWithRealRecordingCanvas(list);
            assertThat(list.getCachedFlingLayerCount()).isZero();
            assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()).isFalse();
            frameNanos += FRAME_60HZ_NANOS;
        }
        setWindowVisibility(list, View.VISIBLE);

        // setEnabled(false) tears down immediately and stays inactive across coasting fling frames.
        activateAndCache(list);
        list.setEnabled(false);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()).isFalse();

        frameNanos = host(list).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        for (int frame = 0; frame < 2; frame++) {
            host(list)
                    .mVsyncScheduler
                    .dispatchFrameForTest(frameNanos, frameNanos, frameNanos + 8_000_000L);
            drawWithRealRecordingCanvas(list);
            assertThat(list.getCachedFlingLayerCount()).isZero();
            assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()).isFalse();
            frameNanos += FRAME_60HZ_NANOS;
        }

        list.setEnabled(true);
        activateAndCache(list);
        assertThat(list.getCachedFlingLayerCount()).isGreaterThan(0);
    }

    @Test
    public void reentrantRecordInvalidationExceptionCleanupAndSameFrameDispatchDrawDeferral() {
        // 1. Re-entrant onDescendantInvalidated during real RenderNode recording safely defers
        // discardDisplayList until after endRecording() and returns false with 0 live layers.
        final FlingLayerCache realCache =
                new FlingLayerCache(mActivity, FlingLayerCache.defaultLayerFactory());
        realCache.updateMotionState(
                AdapterAnimator.State.flinging,
                2000f,
                1f,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        final SelfInvalidatingRow reentrantRow = new SelfInvalidatingRow(mActivity, realCache);
        reentrantRow.measure(
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY));
        reentrantRow.layout(0, 0, 120, 80);
        realCache.onChildAttached(reentrantRow);

        assertThat(drawSingleChildOnRealRecordingCanvas(realCache, reentrantRow)).isFalse();
        assertThat(reentrantRow.mInvalidatedDuringDraw).isTrue();
        assertThat(realCache.getLiveLayerCount()).isZero();

        // 2. Exception during child.draw() cleans up live count on both fresh and re-recorded
        // slots without leaking RenderNode state.
        final ThrowingRow throwingRow = new ThrowingRow(mActivity);
        throwingRow.measure(
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY));
        throwingRow.layout(0, 0, 120, 80);
        realCache.onChildAttached(throwingRow);
        assertThat(drawSingleChildOnRealRecordingCanvas(realCache, throwingRow)).isTrue();
        assertThat(realCache.getLiveLayerCount()).isEqualTo(1);

        // Resize to force re-record while slot.mLive == true, then throw during record.
        throwingRow.measure(
                View.MeasureSpec.makeMeasureSpec(140, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(90, View.MeasureSpec.EXACTLY));
        throwingRow.layout(0, 0, 140, 90);
        throwingRow.mShouldThrow = true;
        assertThatThrownBy(() -> drawSingleChildOnRealRecordingCanvas(realCache, throwingRow))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Simulated draw failure");
        assertThat(realCache.getLiveLayerCount()).isZero();

        throwingRow.mShouldThrow = false;
        assertThat(drawSingleChildOnRealRecordingCanvas(realCache, throwingRow)).isTrue();
        assertThat(realCache.getLiveLayerCount()).isEqualTo(1);
        realCache.deactivateAndDiscard(true);

        // 3. Unit-level same-frame dispatchDraw() discard deferral: invalidating a handle already
        // drawn in the current pass drops live count to 0 immediately while deferring
        // handle.discardDisplayList() until the posted post-frame flush runs.
        final FakeLayerFactory fakeFactory = new FakeLayerFactory();
        final RecordingHost recordingHost = new RecordingHost();
        final FlingLayerCache deferredCache =
                new FlingLayerCache(mActivity, fakeFactory, recordingHost);
        deferredCache.updateMotionState(
                AdapterAnimator.State.flinging,
                2000f,
                1f,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        final FakeHardwareCanvas hwCanvas = new FakeHardwareCanvas();
        final CountingRow row0 = makeMeasuredRow(120, 80);
        deferredCache.onChildAttached(row0);

        deferredCache.beginDispatchDraw();
        assertThat(deferredCache.drawChildCached(hwCanvas, row0, 0f, 0f, true)).isTrue();
        final FakeLayerHandle handle0 = fakeFactory.mCreated.get(0);
        assertThat(deferredCache.getLiveLayerCount()).isEqualTo(1);
        assertThat(handle0.mDiscardCount).isZero();

        assertThat(deferredCache.onDescendantInvalidated(row0)).isTrue();
        assertThat(deferredCache.getLiveLayerCount()).isZero();
        assertThat(handle0.mDiscardCount).isZero();
        assertThat(deferredCache.pendingDeferredDiscardCount()).isEqualTo(1);
        assertThat(recordingHost.mPostedActions).hasSize(1);
        deferredCache.endDispatchDraw();

        // Still deferred until post-frame flush runs.
        assertThat(handle0.mDiscardCount).isZero();
        recordingHost.mPostedActions.remove(0).run();
        assertThat(handle0.mDiscardCount).isEqualTo(1);
        assertThat(deferredCache.pendingDeferredDiscardCount()).isZero();

        // 4. End-to-end dispatchDraw() deferral on ProbeListView: sibling 1 invalidating
        // already-drawn sibling 0 during the same dispatchDraw() pass defers RenderNode discard
        // until main looper post-frame flush.
        final ProbeListView list = new ProbeListView(mActivity);
        final SiblingInvalidatingAdapter siblingAdapter =
                new SiblingInvalidatingAdapter(40, VIEWPORT_W, ROW_H);
        list.setAdapter(siblingAdapter);
        mount(list, VIEWPORT_W, VIEWPORT_H);
        list.setFlingLayerCachingEnabled(true);
        startFastFling(list, -3000f);

        // Arm sibling 1 (uncached via alpha=0.99f) to invalidate sibling 0 after sibling 0
        // records and draws cached earlier in the very same dispatchDraw() pass.
        final View child0 = list.getChildAt(0);
        final SiblingTriggerRow child1 = (SiblingTriggerRow) list.getChildAt(1);
        child1.setAlpha(0.99f);
        child1.mInvalidateTargetOnce = child0;
        final int totalVisible = list.getChildCount();
        assertThat(totalVisible).isGreaterThanOrEqualTo(3);

        drawWithRealRecordingCanvas(list);
        assertThat(child1.mTriggered).isTrue();
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(totalVisible - 2);
        assertThat(
                        host(list)
                                .mFramePipeline
                                .mTelemetry
                                .flingLayerCache()
                                .pendingDeferredDiscardCount())
                .isEqualTo(1);

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(
                        host(list)
                                .mFramePipeline
                                .mTelemetry
                                .flingLayerCache()
                                .pendingDeferredDiscardCount())
                .isZero();
    }

    @Test
    public void zeroPersistentVramTeardown_coversEveryLifecycleInputThermalAndMutationTrigger() {
        final ProbeListView list = new ProbeListView(mActivity);
        final IncrementalCountingAdapter adapter =
                new IncrementalCountingAdapter(200, VIEWPORT_W, ROW_H);
        list.setAdapter(adapter);
        mount(list, VIEWPORT_W, VIEWPORT_H);
        list.setFlingLayerCachingEnabled(true);

        // 1. ACTION_DOWN via dispatchTouchEvent.
        activateAndCache(list);
        final long now = SystemClock.uptimeMillis();
        final MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 50f, 50f, 0);
        try {
            list.dispatchTouchEvent(down);
        } finally {
            down.recycle();
        }
        assertThat(list.getCachedFlingLayerCount()).isZero();

        // 2. ACTION_DOWN directly via onTouchEvent (non-dispatched).
        activateAndCache(list);
        final MotionEvent rawDown =
                MotionEvent.obtain(now + 10, now + 10, MotionEvent.ACTION_DOWN, 50f, 50f, 0);
        try {
            list.onTouchEvent(rawDown);
        } finally {
            rawDown.recycle();
        }
        assertThat(list.getCachedFlingLayerCount()).isZero();

        // 3. stopScroll().
        activateAndCache(list);
        list.stopScroll();
        assertThat(list.getCachedFlingLayerCount()).isZero();

        // 4. scrollByPixels() (scrollForInput).
        activateAndCache(list);
        list.scrollByPixels(20);
        assertThat(list.getCachedFlingLayerCount()).isZero();

        // 5. setEnabled(false).
        activateAndCache(list);
        list.setEnabled(false);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        list.setEnabled(true);

        // 6. setFlingLayerCachingEnabled(false) discards and invalidates host.
        activateAndCache(list);
        list.mInvalidateCalls = 0;
        list.setFlingLayerCachingEnabled(false);
        assertThat(list.isFlingLayerCachingEnabled()).isFalse();
        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(list.mInvalidateCalls).isGreaterThanOrEqualTo(1);
        list.setFlingLayerCachingEnabled(true);

        // 7. onVisibilityChanged(INVISIBLE).
        activateAndCache(list);
        list.setVisibility(View.INVISIBLE);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        list.setVisibility(View.VISIBLE);

        // 8. setLayerType(LAYER_TYPE_SOFTWARE).
        activateAndCache(list);
        list.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        startFastFling(list, -3000f);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        list.setLayerType(View.LAYER_TYPE_NONE, null);

        // 9. ThermalGovernor.Tier.SEVERE discards and suppresses until cooled.
        final MutableThermalSource thermalSource = new MutableThermalSource();
        host(list)
                .mFramePipeline
                .mTelemetry
                .installThermalGovernorForTest(new ThermalGovernor(thermalSource));
        activateAndCache(list);
        thermalSource.mStatus = ThermalGovernor.STATUS_SEVERE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2));
        assertThat(host(list).mFramePipeline.mTelemetry.updateThermalTierAndApplyPrefetch())
                .isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        startFastFling(list, -3000f);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        thermalSource.mStatus = ThermalGovernor.STATUS_NONE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2));
        assertThat(host(list).mFramePipeline.mTelemetry.updateThermalTierAndApplyPrefetch())
                .isEqualTo(ThermalGovernor.Tier.NOMINAL);

        // 10. ANIMATOR_DURATION_SCALE == 0 live via ContentObserver + pre-attach.
        activateAndCache(list);
        list.mInvalidateCalls = 0;
        final ContentResolver resolver = mActivity.getContentResolver();
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(list.mInvalidateCalls).isGreaterThanOrEqualTo(1);
        startFastFling(list, -3000f);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isZero();

        // Preset reduced motion before attaching a fresh list also keeps caching off.
        final ProbeListView reducedList = new ProbeListView(mActivity);
        reducedList.setAdapter(new CountingAdapter(30, VIEWPORT_W, ROW_H));
        reducedList.setFlingLayerCachingEnabled(true);
        mount(reducedList, VIEWPORT_W, VIEWPORT_H);
        startFastFling(reducedList, -3000f);
        drawWithRealRecordingCanvas(reducedList);
        assertThat(reducedList.getCachedFlingLayerCount()).isZero();
        mRoot.removeView(reducedList);

        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        shadowOf(Looper.getMainLooper()).idle();

        // 11. mPassive = true via setSceneHost.
        activateAndCache(list);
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
        activateAndCache(list);
        host(list).edges().pull(40, 50f, true);
        assertThat(host(list).edges().isActive()).isTrue();
        startFastFling(list, -3000f);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        host(list).edges().finish();
        list.setEdgeEffectFactory(null);

        // 13. Granular adapter updates, notifyDataSetChanged(), swapAdapter(), and setAdapter().
        activateAndCache(list);
        adapter.notifyItemRangeChanged(0, 1, null);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        mountLayout(list);

        activateAndCache(list);
        adapter.insertAt(0, 1);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        mountLayout(list);

        activateAndCache(list);
        adapter.notifyDataSetChanged();
        assertThat(list.getCachedFlingLayerCount()).isZero();
        mountLayout(list);

        activateAndCache(list);
        list.swapAdapter(new CountingAdapter(200, VIEWPORT_W, ROW_H), true);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        mountLayout(list);

        activateAndCache(list);
        list.setAdapter(new CountingAdapter(200, VIEWPORT_W, ROW_H));
        assertThat(list.getCachedFlingLayerCount()).isZero();
        mountLayout(list);

        // 14. Child detach/recycle (detachViewForLayout & removeViewInAdapterView).
        activateAndCache(list);
        final int beforeChildRemoval = list.getCachedFlingLayerCount();
        assertThat(beforeChildRemoval).isGreaterThanOrEqualTo(2);
        final View firstChild = list.getChildAt(0);
        final View secondChild = list.getChildAt(1);
        host(list).mDetachedHost.detachViewForLayout(firstChild, RemovalReason.SCROLL_OFF);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(beforeChildRemoval - 1);
        list.removeViewInAdapterView(secondChild);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(beforeChildRemoval - 2);
        host(list).mDetachedHost.finishDetachedViews();
        mountLayout(list);

        // 15. onDetachedFromWindow() discards everything and clears slots cleanly.
        activateAndCache(list);
        mRoot.removeView(list);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache()).isNull();

        // Re-attaching re-creates cache cleanly.
        mount(list, VIEWPORT_W, VIEWPORT_H);
        activateAndCache(list);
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

    private static AbstractAdapterView<?, ?> host(final AbstractAdapterView<?, ?> view) {
        return view;
    }

    private void assertDynamicRejection(
            final FlingLayerCache cache,
            final FakeHardwareCanvas canvas,
            final java.util.function.Consumer<CountingRow> mutator) {
        final CountingRow row = makeMeasuredRow(120, 80);
        cache.onChildAttached(row);
        assertThat(cache.drawChildCached(canvas, row, 0f, 0f, true)).isTrue();
        assertThat(cache.getLiveLayerCount()).isEqualTo(1);
        mutator.accept(row);
        assertThat(cache.drawChildCached(canvas, row, 0f, 0f, true)).isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();
        cache.removeChild(row);
    }

    private void activateAndCache(final ProbeListView list) {
        startFastFling(list, -3000f);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isGreaterThan(0);
    }

    private void startFastFling(final ProbeListView view, final float velocityPxPerSec) {
        view.mTouchListener.fling(0f, velocityPxPerSec, false);
        final long nowNanos = host(view).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        host(view).mVsyncScheduler.dispatchFrameForTest(nowNanos, nowNanos, nowNanos + 8_000_000L);
    }

    private void startFastFling(final ProbeGridPatternView view, final float velocityPxPerSec) {
        view.mTouchListener.fling(0f, velocityPxPerSec, false);
        final long nowNanos = host(view).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        host(view).mVsyncScheduler.dispatchFrameForTest(nowNanos, nowNanos, nowNanos + 8_000_000L);
    }

    private static void drawWithRealRecordingCanvas(final View view) {
        final int w = Math.max(1, view.getWidth());
        final int h = Math.max(1, view.getHeight());
        final RenderNode parent = new RenderNode("TestParent");
        parent.setPosition(0, 0, w, h);
        final RecordingCanvas canvas = parent.beginRecording(w, h);
        try {
            view.draw(canvas);
        } finally {
            parent.endRecording();
            parent.discardDisplayList();
        }
    }

    private void mount(final View view, final int width, final int height) {
        if (view.getParent() != null) {
            ((ViewGroup) view.getParent()).removeView(view);
        }
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
        shadowOf(Looper.getMainLooper()).idle();
        // Robolectric's headless window leaves AttachInfo.mWindowVisibility as GONE after attach.
        setWindowVisibility(view, View.VISIBLE);
    }

    private static void setWindowVisibility(final View view, final int visibility) {
        final Object attachment = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachment != null) {
            ReflectionHelpers.setField(attachment, "mWindowVisibility", visibility);
        }
        if (view instanceof AbstractAdapterView<?, ?>) {
            ((AbstractAdapterView<?, ?>) view).onWindowVisibilityChanged(visibility);
        }
    }

    private void mountLayout(final View view) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(VIEWPORT_W, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEWPORT_H, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, VIEWPORT_W, VIEWPORT_H);
    }

    private CountingRow makeMeasuredRow(final int width, final int height) {
        final CountingRow row = new CountingRow(mActivity);
        row.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        row.layout(0, 0, width, height);
        return row;
    }

    private static void relayoutChildInPlace(final View child) {
        child.measure(
                View.MeasureSpec.makeMeasureSpec(child.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(child.getHeight(), View.MeasureSpec.EXACTLY));
        child.layout(child.getLeft(), child.getTop(), child.getRight(), child.getBottom());
    }

    private static boolean drawSingleChildOnRealRecordingCanvas(
            final FlingLayerCache cache, final View child) {
        final int w = Math.max(1, child.getWidth());
        final int h = Math.max(1, child.getHeight());
        final RenderNode parent = new RenderNode("SingleChildParent");
        parent.setPosition(0, 0, w, h);
        final RecordingCanvas canvas = parent.beginRecording(w, h);
        try {
            return cache.drawChildCached(canvas, child, 0f, 0f, true);
        } finally {
            parent.endRecording();
            parent.discardDisplayList();
        }
    }

    private static void resetChildDrawCounts(final ViewGroup parent) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            final View child = parent.getChildAt(i);
            if (child instanceof CountingRow) {
                ((CountingRow) child).mDrawCount = 0;
            }
        }
    }

    private static final class ProbeListView extends ListView<Adapter> {
        ChildTouchGestureListener mTouchListener;
        int mInvalidateCalls;

        ProbeListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attrs) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttrs =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttrs);
            final AdapterViewInitializer<View> initializer =
                    createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
            mTouchListener = initializer.getChildTouchListener();
            return initializer;
        }

        @Override
        public void invalidate() {
            mInvalidateCalls++;
            super.invalidate();
        }
    }

    private static final class ProbeGridPatternView extends GridPatternView<Adapter> {
        ChildTouchGestureListener mTouchListener;

        static ProbeGridPatternView createVertical(final Context context) {
            try (XmlResourceParser parser =
                    context.getResources()
                            .getLayout(mobi.parchment.test.R.layout.sticky_pattern_vertical)) {
                int event = parser.getEventType();
                while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT) {
                    event = parser.next();
                }
                return new ProbeGridPatternView(context, Xml.asAttributeSet(parser));
            } catch (final Exception failure) {
                throw new AssertionError("Failed to parse vertical pattern attributes", failure);
            }
        }

        private ProbeGridPatternView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        @Override
        protected AdapterViewInitializer<
                        mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup>
                getAdapterViewInitializer(final Context context, final AttributeSet attrs) {
            final AdapterViewInitializer<
                            mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup>
                    initializer = super.getAdapterViewInitializer(context, attrs);
            mTouchListener = initializer.getChildTouchListener();
            return initializer;
        }
    }

    private static class CountingRow extends FrameLayout {
        private final Paint mPaint = new Paint();
        int mDrawCount;

        CountingRow(final Context context) {
            super(context);
            setWillNotDraw(false);
            mPaint.setColor(Color.DKGRAY);
        }

        @Override
        public void draw(final Canvas canvas) {
            mDrawCount++;
            super.draw(canvas);
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            canvas.drawRect(0f, 0f, getWidth(), getHeight(), mPaint);
        }
    }

    private static final class SelfInvalidatingRow extends CountingRow {
        private final FlingLayerCache mCache;
        boolean mInvalidatedDuringDraw;

        SelfInvalidatingRow(final Context context, final FlingLayerCache cache) {
            super(context);
            mCache = cache;
        }

        @Override
        public void draw(final Canvas canvas) {
            super.draw(canvas);
            if (!mInvalidatedDuringDraw) {
                mInvalidatedDuringDraw = true;
                mCache.onDescendantInvalidated(this);
            }
        }
    }

    private static final class ThrowingRow extends CountingRow {
        boolean mShouldThrow;

        ThrowingRow(final Context context) {
            super(context);
        }

        @Override
        public void draw(final Canvas canvas) {
            if (mShouldThrow) {
                throw new IllegalStateException("Simulated draw failure");
            }
            super.draw(canvas);
        }
    }

    private static final class AnimationMatrixRow extends CountingRow {
        Matrix mAnimationMatrix;

        AnimationMatrixRow(final Context context) {
            super(context);
        }

        @Override
        public Matrix getAnimationMatrix() {
            return mAnimationMatrix;
        }
    }

    private static final class SiblingTriggerRow extends CountingRow {
        View mInvalidateTargetOnce;
        boolean mTriggered;

        SiblingTriggerRow(final Context context) {
            super(context);
        }

        @Override
        public void draw(final Canvas canvas) {
            super.draw(canvas);
            if (mInvalidateTargetOnce != null) {
                final View target = mInvalidateTargetOnce;
                mInvalidateTargetOnce = null;
                mTriggered = true;
                target.invalidate();
            }
        }
    }

    private static final class SiblingInvalidatingAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        SiblingInvalidatingAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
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
            final SiblingTriggerRow row =
                    convertView instanceof SiblingTriggerRow
                            ? (SiblingTriggerRow) convertView
                            : new SiblingTriggerRow(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return row;
        }
    }

    private static final class RecordingHost implements FlingLayerCache.Host {
        final List<Runnable> mPostedActions = new ArrayList<>();
        int mInvalidateCount;

        @Override
        public void invalidateHost() {
            mInvalidateCount++;
        }

        @Override
        public void postDeferredDiscard(final Runnable action) {
            mPostedActions.add(action);
        }

        @Override
        public void removeDeferredDiscard(final Runnable action) {
            mPostedActions.remove(action);
        }
    }

    private static final class CountingAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        CountingAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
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

    private static final class FakeHardwareCanvas extends Canvas {
        FakeHardwareCanvas() {
            super(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888));
        }

        @Override
        public boolean isHardwareAccelerated() {
            return true;
        }
    }

    private static final class FakeLayerFactory implements FlingLayerCache.LayerFactory {
        final List<FakeLayerHandle> mCreated = new ArrayList<>();

        @Override
        public FlingLayerCache.LayerHandle create() {
            final FakeLayerHandle handle = new FakeLayerHandle();
            mCreated.add(handle);
            return handle;
        }
    }

    private static final class FakeLayerHandle implements FlingLayerCache.LayerHandle {
        private boolean mHasDisplayList;
        int mRecordCount;
        int mDrawCount;
        int mDiscardCount;

        @Override
        public void record(
                final View child, final int width, final int height, final boolean clipToBounds) {
            mRecordCount++;
            mHasDisplayList = true;
        }

        @Override
        public boolean draw(final Canvas canvas) {
            if (!mHasDisplayList) {
                return false;
            }
            mDrawCount++;
            return true;
        }

        @Override
        public boolean hasDisplayList() {
            return mHasDisplayList;
        }

        @Override
        public void discardDisplayList() {
            mDiscardCount++;
            mHasDisplayList = false;
        }
    }

    private static final class MutableThermalSource implements ThermalGovernor.ThermalSignalSource {
        int mStatus = ThermalGovernor.STATUS_NONE;

        @Override
        public float getThermalHeadroom(final int forecastSeconds) {
            return Float.NaN;
        }

        @Override
        public int getCurrentThermalStatus() {
            return mStatus;
        }

        @Override
        public Map<Integer, Float> getThermalHeadroomThresholds() {
            return null;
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
