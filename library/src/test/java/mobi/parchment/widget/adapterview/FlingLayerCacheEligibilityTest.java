// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.FRAME_60HZ_NANOS;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.ROW_H;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.VIEWPORT_H;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.VIEWPORT_W;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.drawWithRealRecordingCanvas;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.host;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.relayoutChildInPlace;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.resetChildDrawCounts;
import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.os.Build;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.VideoView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.CountingAdapter;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.CountingRow;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.FakeHardwareCanvas;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.FakeLayerFactory;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.ProbeGridPatternView;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.ProbeListView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "mdpi")
public final class FlingLayerCacheEligibilityTest {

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
    public void structuralAndDynamicEligibility_rejectsAllIneligibleViewsAndEnforcesCapOf24() {
        final View[] ineligibleViews = {
            new CarouselWindow(mHost.mActivity),
            new EditText(mHost.mActivity),
            new SurfaceView(mHost.mActivity),
            new VideoView(mHost.mActivity),
            new TextureView(mHost.mActivity),
            new WebView(mHost.mActivity),
            new ProgressBar(mHost.mActivity)
        };
        for (final View bad : ineligibleViews) {
            assertThat(FlingLayerCache.isStructurallyEligible(bad))
                    .as("direct %s must be ineligible", bad.getClass().getSimpleName())
                    .isFalse();
            final FrameLayout wrapper = new FrameLayout(mHost.mActivity);
            wrapper.addView(bad);
            assertThat(FlingLayerCache.isStructurallyEligible(wrapper))
                    .as("nested %s must be ineligible", bad.getClass().getSimpleName())
                    .isFalse();
        }
        final FrameLayout swDescendantHost = new FrameLayout(mHost.mActivity);
        final View swLeaf = new View(mHost.mActivity);
        swLeaf.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        swDescendantHost.addView(swLeaf);
        assertThat(FlingLayerCache.isStructurallyEligible(swDescendantHost)).isFalse();

        // MaskedCarouselView wraps rows in CarouselWindow, so it never caches layers.
        final MaskedCarouselView<CountingAdapter> carousel =
                new MaskedCarouselView<>(mHost.mActivity);
        carousel.setAdapter(new CountingAdapter(10, 180, 180));
        mHost.mount(carousel, VIEWPORT_W, 200);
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
        final FlingLayerCache cache = new FlingLayerCache(mHost.mActivity, factory);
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
        final CountingRow blurRow = mHost.makeMeasuredRow(120, 80);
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
        final AnimationMatrixRow animMatrixRow = new AnimationMatrixRow(mHost.mActivity);
        ParchmentViewTestFixtures.layoutExactly(animMatrixRow, 120, 80);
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
        final CountingRow unclippedRow = mHost.makeMeasuredRow(120, 80);
        cache.onChildAttached(unclippedRow);
        assertThat(cache.drawChildCached(hwCanvas, unclippedRow, 0f, 0f, true)).isTrue();
        assertThat(cache.getLiveLayerCount()).isEqualTo(1);
        assertThat(cache.drawChildCached(hwCanvas, unclippedRow, 0f, 0f, false)).isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();
        cache.removeChild(unclippedRow);

        // Dimension and area caps: > 4096 px or > 2048 * 2048 px rejected; boundary allowed.
        assertThat(cache.drawChildCached(hwCanvas, mHost.makeMeasuredRow(4097, 100), 0f, 0f, true))
                .isFalse();
        assertThat(cache.drawChildCached(hwCanvas, mHost.makeMeasuredRow(100, 4097), 0f, 0f, true))
                .isFalse();
        assertThat(cache.drawChildCached(hwCanvas, mHost.makeMeasuredRow(2049, 2049), 0f, 0f, true))
                .isFalse();
        assertThat(cache.drawChildCached(hwCanvas, mHost.makeMeasuredRow(0, 100), 0f, 0f, true))
                .isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();

        final CountingRow maxSquare = mHost.makeMeasuredRow(2048, 2048);
        assertThat(cache.drawChildCached(hwCanvas, maxSquare, 0f, 0f, true)).isTrue();
        final CountingRow maxWide = mHost.makeMeasuredRow(4096, 1024);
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
            final CountingRow row = mHost.makeMeasuredRow(100, 100);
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
        final ProbeGridPatternView grid = ProbeGridPatternView.createVertical(mHost.mActivity);
        final SectionAdapter sections = new SectionAdapter(4, false);
        sections.insertSection(0, new CountingAdapter(20, VIEWPORT_W, ROW_H));
        sections.insertSection(1, new CountingAdapter(20, VIEWPORT_W, ROW_H));
        grid.setSectionLayoutLookup(child -> SectionLayout.grid(1).withPinnedHeader(60));
        grid.setAdapter(sections);
        mHost.mount(grid, VIEWPORT_W, VIEWPORT_H);
        grid.setFlingLayerCachingEnabled(true);

        // Scroll slightly so the section header is actively pinned.
        grid.scrollByPixels(40);
        final View pinned = grid.sceneLayout().getPinnedHeading();
        assertThat(pinned).isNotNull();

        mHost.startFastFling(grid, -3000f);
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
    public void clipChildrenFalseOnHost_rejectsCachingAndDiscardsLiveLayers() {
        final ProbeListView list = new ProbeListView(mHost.mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mHost.mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(500);
        list.setFlingLayerCachingEnabled(true);

        mHost.activateAndCache(list);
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
        final ProbeListView list = new ProbeListView(mHost.mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mHost.mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(500);
        list.setFlingLayerCachingEnabled(true);

        mHost.activateAndCache(list);
        final int visibleCount = list.getChildCount();
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(visibleCount);
        final CountingRow row = (CountingRow) list.getChildAt(visibleCount - 1);

        // Dynamically adding a ProgressBar after initial attach rejects caching on re-record.
        final ProgressBar spinner = new ProgressBar(mHost.mActivity);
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
        final FlingLayerCache cache = new FlingLayerCache(mHost.mActivity, factory);
        cache.updateMotionState(
                AdapterAnimator.State.flinging,
                1500f,
                1f,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        final FakeHardwareCanvas hwCanvas = new FakeHardwareCanvas();
        final CountingRow editHost = mHost.makeMeasuredRow(120, 80);
        cache.onChildAttached(editHost);
        assertThat(cache.drawChildCached(hwCanvas, editHost, 0f, 0f, true)).isTrue();
        final EditText editor = new EditText(mHost.mActivity);
        editHost.addView(editor);
        relayoutChildInPlace(editHost);
        cache.onDescendantInvalidated(editHost);
        assertThat(cache.drawChildCached(hwCanvas, editHost, 0f, 0f, true)).isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();

        final CountingRow swHost = mHost.makeMeasuredRow(120, 80);
        cache.onChildAttached(swHost);
        assertThat(cache.drawChildCached(hwCanvas, swHost, 0f, 0f, true)).isTrue();
        final View swChild = new View(mHost.mActivity);
        swChild.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        swHost.addView(swChild);
        relayoutChildInPlace(swHost);
        cache.onDescendantInvalidated(swHost);
        assertThat(cache.drawChildCached(hwCanvas, swHost, 0f, 0f, true)).isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();
    }

    private void assertDynamicRejection(
            final FlingLayerCache cache,
            final FakeHardwareCanvas canvas,
            final Consumer<CountingRow> mutator) {
        final CountingRow row = mHost.makeMeasuredRow(120, 80);
        cache.onChildAttached(row);
        assertThat(cache.drawChildCached(canvas, row, 0f, 0f, true)).isTrue();
        assertThat(cache.getLiveLayerCount()).isEqualTo(1);
        mutator.accept(row);
        assertThat(cache.drawChildCached(canvas, row, 0f, 0f, true)).isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();
        cache.removeChild(row);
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
}
