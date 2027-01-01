// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Path;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.os.Build;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.FrameLayout;
import mobi.parchment.test.R;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class MaskedCarouselAgslTest {
    private static final int CARD_COLOR = Color.rgb(34, 140, 198);

    @Test
    @Config(sdk = 35, qualifiers = "television-mdpi")
    public void televisionMasksPreferOutlinesUnlessExplicitlyEnabled() {
        final MaskedCarouselView<SolidCards> view =
                new MaskedCarouselView<>(RuntimeEnvironment.getApplication());
        assertFalse(view.isHardwareShaderMaskingEnabled());
        view.setHardwareShaderMaskingEnabled(true);
        assertTrue(view.isHardwareShaderMaskingEnabled());
        view.setHardwareShaderMaskingEnabled(false);
        assertFalse(view.isHardwareShaderMaskingEnabled());
    }

    @Test
    @Config(sdk = 35)
    public void maskEligibilityUsesTheHostDisplayCacheBetweenConfigurationChanges() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final CountingCarousel view = new CountingCarousel(activity);
        activity.setContentView(view);
        assertTrue(view.isAttachedToWindow());
        assertTrue(view.isHardwareShaderMaskingEnabled());
        final int queries = view.mResourceQueries;
        for (int i = 0; i < 1000; i++) assertTrue(view.isHardwareShaderMaskingEnabled());
        assertEquals(queries, view.mResourceQueries);
        view.systemEnvironmentHub().onConfigurationChanged();
        assertTrue(view.isHardwareShaderMaskingEnabled());
        assertTrue(view.mResourceQueries > queries);
        activity.finish();
    }

    private static final class CountingCarousel extends MaskedCarouselView<SolidCards> {
        private int mResourceQueries;

        CountingCarousel(final Context context) {
            super(context);
        }

        @Override
        public android.content.res.Resources getResources() {
            mResourceQueries++;
            return super.getResources();
        }
    }

    @Test
    @Config(sdk = 35, qualifiers = "mdpi")
    public void xmlCornerRadiusAndDefaultsValidateInputsWithZeroOverheadWhenZero() {
        final Context context = RuntimeEnvironment.getApplication();
        final MaskedCarouselView<SolidCards> defaults = new MaskedCarouselView<>(context);
        assertEquals(0f, defaults.getCardCornerRadius(), 0f);
        assertTrue(defaults.isHardwareShaderMaskingEnabled());
        assertFalse(defaults.isHardwareShaderMaskingActive());

        final View inflated =
                LayoutInflater.from(context)
                        .inflate(R.layout.masked_carousel_rounded, new FrameLayout(context), false);
        final MaskedCarouselView<SolidCards> rounded = inflated.findViewById(R.id.masked_carousel);
        assertEquals(20f, rounded.getCardCornerRadius(), 0.001f);
        assertTrue(rounded.isHardwareShaderMaskingEnabled());

        assertInvalidRadius(rounded, -1f);
        assertInvalidRadius(rounded, Float.NaN);
        assertInvalidRadius(rounded, Float.POSITIVE_INFINITY);
        assertInvalidRadius(rounded, Float.NEGATIVE_INFINITY);

        rounded.setCardCornerRadius(-0.0f);
        assertEquals(0, Float.compare(rounded.getCardCornerRadius(), 0f));

        final Mounted mounted = mount(R.layout.masked_carousel, true);
        assertEquals(0f, mounted.mCarousel.getCardCornerRadius(), 0f);
        assertFalse(mounted.mCarousel.isHardwareShaderMaskingActive());
        final CarouselWindow hero = mounted.window(0);
        assertEquals(CarouselWindow.MASK_MODE_NONE, hero.activeMaskModeForTest());
        assertFalse(hero.hasAgslMaskForTest());
        assertFalse(hero.hasAppliedRenderEffectForTest());
        assertNull(hero.appliedRenderEffectForTest());
        assertFalse(hero.getClipToOutline());
        assertSame(ViewOutlineProvider.BACKGROUND, hero.getOutlineProvider());
        assertNull(hero.softwareClipPathForTest());
    }

    @Test
    @Config(sdk = 24, qualifiers = "mdpi")
    public void api24UsesOutlineFallbackClipsSoftwarePixelsAndDisablesBlur() {
        final Mounted mounted = mount(R.layout.masked_carousel_rounded, true);
        assertEquals(20f, mounted.mCarousel.getCardCornerRadius(), 0.001f);
        assertFalse(mounted.mCarousel.isHardwareShaderMaskingActive());

        final CarouselWindow hero = mounted.window(0);
        final CarouselWindow preview = mounted.window(1);
        assertEquals(CarouselWindow.MASK_MODE_OUTLINE, hero.activeMaskModeForTest());
        assertEquals(CarouselWindow.MASK_MODE_OUTLINE, preview.activeMaskModeForTest());
        assertTrue(hero.getClipToOutline());
        assertTrue(preview.getClipToOutline());
        assertFalse(hero.hasAgslMaskForTest());
        assertFalse(preview.hasAgslMaskForTest());

        final Outline outline = new Outline();
        preview.getOutlineProvider().getOutline(preview, outline);
        final float expectedPreviewR =
                Math.min(20f, 0.5f * Math.min(preview.getWidth(), preview.getHeight()));
        assertEquals(expectedPreviewR, outline.getRadius(), 0.01f);

        final View content = CarouselWindow.contentOf(hero);
        final Rect authoredClip = new Rect(2, 2, 240, 78);
        content.setClipBounds(authoredClip);

        // API 24 software Canvas exercises Path clipping with lazy single allocation and reuse.
        drawSoftware(mounted.mCarousel);
        assertEquals(authoredClip, content.getClipBounds());
        final Path pathInstance = hero.softwareClipPathForTest();
        assertNotNull(pathInstance);
        assertEquals(1, hero.softwarePathRebuildCountForTest());
        drawSoftware(mounted.mCarousel);
        assertSame(pathInstance, hero.softwareClipPathForTest());
        assertEquals(1, hero.softwarePathRebuildCountForTest());

        content.setClipBounds(null);
        mounted.mCarousel.setCardCornerRadius(0f);
        assertFalse(hero.getClipToOutline());
        assertSame(ViewOutlineProvider.BACKGROUND, hero.getOutlineProvider());
        assertNull(hero.softwareClipPathForTest());

        // BlurEffects on API 24 is a clean no-op with full input validation and zero keyed-tag
        // allocation on untouched views.
        assertFalse(BlurEffects.isBlurSupported());
        assertFalse(BlurEffects.hasAppliedEffect(null));
        final View target = new View(mounted.mActivity);
        target.layout(0, 0, 120, 80);
        assertFalse(BlurEffects.apply(target, 16f));
        BlurEffects.clear(target);
        assertFalse(BlurEffects.hasAppliedEffect(target));
        assertNull(ReflectionHelpers.getField(target, "mKeyedTags"));
        assertBlurValidation(target);

        final BlurEffects.DownsampledBlur blur = new BlurEffects.DownsampledBlur();
        assertEquals(BlurEffects.DEFAULT_DOWNSAMPLE_SCALE, blur.getScale(), 0f);
        final Bitmap dest = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888);
        assertFalse(blur.draw(new Canvas(dest), target, 16f));
        assertFalse(blur.hasEngineForTest());
        blur.discard();
        blur.close();

        assertInvalidDownsampleScale(0f);
        assertInvalidDownsampleScale(-0.25f);
        assertInvalidDownsampleScale(1.1f);
        assertInvalidDownsampleScale(Float.NaN);
        assertInvalidDownsampleScale(Float.POSITIVE_INFINITY);
    }

    @Test
    @Config(sdk = 31, qualifiers = "mdpi")
    public void api31UsesOutlineForCarouselClipsRealPixelsAndEnablesBlurEffects() {
        final Mounted mounted = mount(R.layout.masked_carousel_rounded, true);
        assertFalse(mounted.mCarousel.isHardwareShaderMaskingActive());
        final CarouselWindow hero = mounted.window(0);
        final CarouselWindow preview = mounted.window(1);
        assertEquals(CarouselWindow.MASK_MODE_OUTLINE, hero.activeMaskModeForTest());
        assertTrue(hero.getClipToOutline());
        assertFalse(hero.hasAgslMaskForTest());
        assertNull(hero.appliedRenderEffectForTest());

        // Real Skia pixel verification on API 31 (pre-AGSL fallback path).
        final Bitmap roundedBitmap = drawSoftware(mounted.mCarousel);
        assertEquals(Color.TRANSPARENT, roundedBitmap.getPixel(hero.getLeft(), hero.getTop()));
        assertEquals(
                CARD_COLOR,
                roundedBitmap.getPixel(
                        hero.getLeft() + hero.getWidth() / 2,
                        hero.getTop() + hero.getHeight() / 2));
        assertEquals(
                Color.TRANSPARENT, roundedBitmap.getPixel(preview.getLeft(), preview.getTop()));
        assertEquals(
                CARD_COLOR,
                roundedBitmap.getPixel(
                        preview.getLeft() + preview.getWidth() / 2,
                        preview.getTop() + preview.getHeight() / 2));

        mounted.mCarousel.setCardCornerRadius(0f);
        final Bitmap squareBitmap = drawSoftware(mounted.mCarousel);
        assertEquals(CARD_COLOR, squareBitmap.getPixel(hero.getLeft(), hero.getTop()));

        verifyBlurEffectsOnApi31Plus(mounted.mActivity);
    }

    @Test
    @Config(sdk = 33, qualifiers = "mdpi")
    public void api33EnablesAgslGateAndFallsBackCleanlyIfHostRuntimeRejectsShader() {
        // Verify API 33 boundary activates the AGSL pipeline and manages all state transitions.
        final RecordingMaskFactory recording = new RecordingMaskFactory();
        CarouselWindow.sShaderMaskFactoryForTest = recording;
        try {
            verifyAgslEndToEnd();
            assertTrue(recording.mCreated > 0);
        } finally {
            CarouselWindow.sShaderMaskFactoryForTest = null;
        }

        // Without test injection, isHardwareShaderMaskingActive() probes runtime AGSL support
        // truthfully even before first layout / with an empty adapter.
        final Mounted preLayout = mountWithoutAdapter(R.layout.masked_carousel_rounded, true);
        assertEquals(
                CarouselWindow.isAgslRuntimeSupported(),
                preLayout.mCarousel.isHardwareShaderMaskingActive());

        final Mounted mounted = mount(R.layout.masked_carousel_rounded, true);
        final CarouselWindow hero = mounted.window(0);
        if (mounted.mCarousel.isHardwareShaderMaskingActive()) {
            assertEquals(CarouselWindow.MASK_MODE_AGSL, hero.activeMaskModeForTest());
            assertFalse(hero.getClipToOutline());
        } else {
            assertEquals(CarouselWindow.MASK_MODE_OUTLINE, hero.activeMaskModeForTest());
            assertTrue(hero.getClipToOutline());
        }
    }

    @Test
    @Config(sdk = 35, qualifiers = "mdpi")
    public void api35ActivatesRealAgslSdfClipsSoftwarePixelsAndSupportsBlurEffects() {
        verifyAgslEndToEnd();

        final Mounted mounted = mount(R.layout.masked_carousel_rounded, true);
        final CarouselWindow hero = mounted.window(0);
        final CarouselWindow preview = mounted.window(1);
        final Bitmap softwareBitmap = drawSoftware(mounted.mCarousel);
        assertEquals(Color.TRANSPARENT, softwareBitmap.getPixel(hero.getLeft(), hero.getTop()));
        assertEquals(
                CARD_COLOR,
                softwareBitmap.getPixel(
                        hero.getLeft() + hero.getWidth() / 2,
                        hero.getTop() + hero.getHeight() / 2));
        assertEquals(
                Color.TRANSPARENT, softwareBitmap.getPixel(preview.getLeft(), preview.getTop()));

        final Path previewPath = preview.softwareClipPathForTest();
        assertNotNull(previewPath);
        final int previewRebuilds = preview.softwarePathRebuildCountForTest();
        mounted.mCarousel.scrollForInput(-126);
        drawSoftware(mounted.mCarousel);
        assertSame(previewPath, preview.softwareClipPathForTest());
        assertEquals(previewRebuilds + 1, preview.softwarePathRebuildCountForTest());

        mounted.mCarousel.setCardCornerRadius(0f);
        assertFalse(hero.hasAppliedRenderEffectForTest());
        assertNull(hero.appliedRenderEffectForTest());
        assertFalse(hero.getClipToOutline());
        assertSame(ViewOutlineProvider.BACKGROUND, hero.getOutlineProvider());
        final Bitmap unrounded = drawSoftware(mounted.mCarousel);
        assertEquals(CARD_COLOR, unrounded.getPixel(hero.getLeft(), hero.getTop()));

        verifyBlurEffectsOnApi31Plus(mounted.mActivity);
    }

    @Test
    @Config(sdk = 36, qualifiers = "mdpi")
    public void api36ActivatesRealAgslSdfAndSupportsDownsampledBlur() {
        verifyAgslEndToEnd();
        final Mounted mounted = mount(R.layout.masked_carousel_rounded, true);
        verifyBlurEffectsOnApi31Plus(mounted.mActivity);
    }

    @Test
    @Config(sdk = 35, qualifiers = "mdpi")
    public void thermalChangesRefreshCommittedMasksWithoutMovementAndRespectExplicitMode() {
        CarouselWindow.sShaderMaskFactoryForTest = new RecordingMaskFactory();
        try {
            final Mounted mounted = mount(R.layout.masked_carousel_rounded, true);
            final ThermalGovernor governor = ThermalGovernor.create(null);
            mounted.mCarousel.mFramePipeline.mTelemetry.installThermalGovernorForTest(governor);
            final CarouselWindow hero = mounted.window(0);
            final CarouselWindow preview = mounted.window(1);
            final long token = governor.sessionToken();
            assertEquals(CarouselWindow.MASK_MODE_AGSL, hero.activeMaskModeForTest());

            governor.onStatusPush(token, ThermalGovernor.STATUS_SEVERE);
            assertFalse(mounted.mCarousel.isHardwareShaderMaskingEnabled());
            assertEquals(CarouselWindow.MASK_MODE_OUTLINE, hero.activeMaskModeForTest());
            assertEquals(CarouselWindow.MASK_MODE_OUTLINE, preview.activeMaskModeForTest());
            assertFalse(hero.hasAppliedRenderEffectForTest());

            governor.onStatusPush(token, ThermalGovernor.STATUS_NONE);
            assertEquals(CarouselWindow.MASK_MODE_AGSL, hero.activeMaskModeForTest());
            governor.onHeadroomPush(token, 1.1f, null);
            assertEquals(CarouselWindow.MASK_MODE_OUTLINE, hero.activeMaskModeForTest());
            mounted.mCarousel.setHardwareShaderMaskingEnabled(true);
            governor.onHeadroomPush(token, 0f, null);
            governor.onStatusPush(token, ThermalGovernor.STATUS_SEVERE);
            assertEquals(CarouselWindow.MASK_MODE_AGSL, hero.activeMaskModeForTest());
        } finally {
            CarouselWindow.sShaderMaskFactoryForTest = null;
        }
    }

    @Test
    @Config(sdk = 35, qualifiers = "mdpi")
    public void agslFailureImmediatelyFallsBackToOutlineAcrossAllWindows() {
        assertNull(CarouselWindow.createAgslMaskForSourceForTest("invalid agsl shader $$$"));

        final FailingMaskFactory factory = new FailingMaskFactory();
        CarouselWindow.sShaderMaskFactoryForTest = factory;
        try {
            final Mounted mounted = mount(R.layout.masked_carousel_rounded, true);
            assertTrue(factory.mCreateCalls > 0);
            assertFalse(mounted.mCarousel.isHardwareShaderMaskingActive());
            final CarouselWindow hero = mounted.window(0);
            final CarouselWindow preview = mounted.window(1);
            assertEquals(CarouselWindow.MASK_MODE_OUTLINE, hero.activeMaskModeForTest());
            assertEquals(CarouselWindow.MASK_MODE_OUTLINE, preview.activeMaskModeForTest());
            assertTrue(hero.getClipToOutline());
            assertTrue(preview.getClipToOutline());
            assertFalse(hero.hasAppliedRenderEffectForTest());
            assertFalse(preview.hasAppliedRenderEffectForTest());
            assertNull(hero.appliedRenderEffectForTest());
            assertNull(preview.appliedRenderEffectForTest());
        } finally {
            CarouselWindow.sShaderMaskFactoryForTest = null;
        }
    }

    @Test
    @Config(sdk = 35, qualifiers = "mdpi")
    public void ancestorSoftwareLayerDisablesAgslAndSkipsShaderCreation() {
        // Mounting directly inside a software-layered ancestor skips AGSL creation completely.
        final Mounted softwareParent = mount(R.layout.masked_carousel_rounded, true, true);
        assertFalse(softwareParent.mCarousel.isHardwareShaderMaskingActive());
        final CarouselWindow initialHero = softwareParent.window(0);
        assertEquals(CarouselWindow.MASK_MODE_OUTLINE, initialHero.activeMaskModeForTest());
        assertTrue(initialHero.getClipToOutline());
        assertFalse(initialHero.hasAgslMaskForTest());

        // Switching an ancestor to LAYER_TYPE_SOFTWARE at runtime disables AGSL cleanly.
        final Mounted mounted = mount(R.layout.masked_carousel_rounded, true, false);
        assertTrue(mounted.mCarousel.isHardwareShaderMaskingActive());
        final CarouselWindow hero = mounted.window(0);
        assertEquals(CarouselWindow.MASK_MODE_AGSL, hero.activeMaskModeForTest());

        mounted.mScreen.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        assertFalse(mounted.mCarousel.isHardwareShaderMaskingActive());
        ((MaskedCarouselLayout) mounted.mCarousel.sceneLayout()).syncWindowMasks();
        assertEquals(CarouselWindow.MASK_MODE_OUTLINE, hero.activeMaskModeForTest());
        assertTrue(hero.getClipToOutline());
        assertFalse(hero.hasAppliedRenderEffectForTest());

        mounted.mScreen.setLayerType(View.LAYER_TYPE_NONE, null);
        assertTrue(mounted.mCarousel.isHardwareShaderMaskingActive());
        ((MaskedCarouselLayout) mounted.mCarousel.sceneLayout()).syncWindowMasks();
        assertEquals(CarouselWindow.MASK_MODE_AGSL, hero.activeMaskModeForTest());
        assertFalse(hero.getClipToOutline());
        assertTrue(hero.hasAppliedRenderEffectForTest());
    }

    @Test
    @Config(sdk = 35, qualifiers = "mdpi")
    public void scrapRecycleAppliesRenderEffectOnceAndHonorsChangedHostSettings() {
        final Mounted mounted = mount(R.layout.masked_carousel_rounded, true);
        final MaskedCarouselView<SolidCards> carousel = mounted.mCarousel;
        carousel.setItemViewCacheSize(0);

        final CarouselWindow hero = mounted.window(0);
        final CarouselWindow preview = mounted.window(1);
        final int heroWidthBefore = hero.getWidth();
        final int previewWidthBefore = preview.getWidth();
        assertEquals(242, heroWidthBefore);
        assertEquals(48, previewWidthBefore);
        final int heroApplyBefore = hero.agslApplyCountForTest();
        final int previewApplyBefore = preview.agslApplyCountForTest();
        final Object heroShader = hero.agslShaderForTest();

        // Jump to an intermediate scroll offset so both pos 0 (242px) and pos 1 (48px) exit to
        // scrap and are immediately recycled into new windows with different widths.
        carousel.scrollForInput(-600);
        assertSame(carousel, hero.getParent());
        assertSame(carousel, preview.getParent());
        assertNotEquals(heroWidthBefore, hero.getWidth());
        assertNotEquals(previewWidthBefore, preview.getWidth());
        assertSame(heroShader, hero.agslShaderForTest());
        assertEquals(heroApplyBefore + 1, hero.agslApplyCountForTest());
        assertEquals(previewApplyBefore + 1, preview.agslApplyCountForTest());
        assertEquals(CarouselWindow.MASK_MODE_AGSL, hero.activeMaskModeForTest());
        assertTrue(hero.hasAppliedRenderEffectForTest());

        // Jump back to scroll 0 (only 2 visible windows instead of 3), leaving one window idle in
        // mScrap, then change host corner radius to 0f and verify reuse clears all mask state.
        final CarouselWindow[] trio = {
            mounted.window(2), mounted.window(3), mounted.window(4),
        };
        carousel.scrollForInput(600);
        CarouselWindow idleScrap = null;
        for (final CarouselWindow candidate : trio) {
            if (candidate.getParent() == null) {
                idleScrap = candidate;
                break;
            }
        }
        assertNotNull(idleScrap);
        assertEquals(0f, idleScrap.cornerRadiusForTest(), 0f);
        assertFalse(idleScrap.hasUnavailableCallbackForTest());
        assertFalse(idleScrap.hasAppliedRenderEffectForTest());
        assertTrue(idleScrap.hasAgslMaskForTest());

        carousel.setCardCornerRadius(0f);
        carousel.scrollForInput(-600);
        for (int i = 0; i < carousel.getChildCount(); i++) {
            final CarouselWindow window = (CarouselWindow) carousel.getChildAt(i);
            assertEquals(CarouselWindow.MASK_MODE_NONE, window.activeMaskModeForTest());
            assertFalse(window.getClipToOutline());
            assertSame(ViewOutlineProvider.BACKGROUND, window.getOutlineProvider());
            assertFalse(window.hasAppliedRenderEffectForTest());
            assertNull(window.softwareClipPathForTest());
        }
    }

    @Test
    @Config(sdk = 35, qualifiers = "mdpi")
    public void boundViewCacheRecycleHonorsChangedHostSettings() {
        final Mounted mounted = mount(R.layout.masked_carousel_rounded, true);
        final MaskedCarouselView<SolidCards> carousel = mounted.mCarousel;
        carousel.setItemViewCacheSize(4);

        final CarouselWindow cachedHero = mounted.window(0);
        assertEquals(CarouselWindow.MASK_MODE_AGSL, cachedHero.activeMaskModeForTest());

        // 1. Hardware shader toggle disabled while window sits in BoundViewCache.
        carousel.scrollForInput(-504);
        assertNull(cachedHero.getParent());
        carousel.setHardwareShaderMaskingEnabled(false);
        carousel.scrollForInput(504);
        assertSame(cachedHero, mounted.window(0));
        assertEquals(CarouselWindow.MASK_MODE_OUTLINE, cachedHero.activeMaskModeForTest());
        assertTrue(cachedHero.getClipToOutline());
        assertFalse(cachedHero.hasAppliedRenderEffectForTest());

        // 2. Host LAYER_TYPE_SOFTWARE enabled while window sits in BoundViewCache.
        carousel.setHardwareShaderMaskingEnabled(true);
        assertEquals(CarouselWindow.MASK_MODE_AGSL, cachedHero.activeMaskModeForTest());
        carousel.scrollForInput(-504);
        assertNull(cachedHero.getParent());
        carousel.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        carousel.scrollForInput(504);
        assertSame(cachedHero, mounted.window(0));
        assertEquals(CarouselWindow.MASK_MODE_OUTLINE, cachedHero.activeMaskModeForTest());
        assertTrue(cachedHero.getClipToOutline());
        assertFalse(cachedHero.hasAppliedRenderEffectForTest());

        // 3. Corner radius cleared to 0f while window sits in BoundViewCache.
        carousel.setLayerType(View.LAYER_TYPE_NONE, null);
        assertEquals(CarouselWindow.MASK_MODE_AGSL, cachedHero.activeMaskModeForTest());
        carousel.scrollForInput(-504);
        assertNull(cachedHero.getParent());
        carousel.setCardCornerRadius(0f);
        carousel.scrollForInput(504);
        assertSame(cachedHero, mounted.window(0));
        assertEquals(CarouselWindow.MASK_MODE_NONE, cachedHero.activeMaskModeForTest());
        assertFalse(cachedHero.getClipToOutline());
        assertSame(ViewOutlineProvider.BACKGROUND, cachedHero.getOutlineProvider());
        assertFalse(cachedHero.hasAppliedRenderEffectForTest());
    }

    @Test
    @Config(sdk = 35, qualifiers = "mdpi")
    public void blurEffectsAndDownsampledBlurHandleEdgeCasesSafely() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();

        // BlurEffects.apply() failure on one view must NOT poison BlurEffects.isBlurSupported().
        assertTrue(BlurEffects.isBlurSupported());
        assertFalse(BlurEffects.hasAppliedEffect(null));
        final ThrowingRenderEffectView throwingTarget = new ThrowingRenderEffectView(activity);
        throwingTarget.layout(0, 0, 100, 100);
        assertFalse(BlurEffects.apply(throwingTarget, 16f));
        assertFalse(BlurEffects.hasAppliedEffect(throwingTarget));
        assertTrue(BlurEffects.isBlurSupported());

        // Untouched view clear() / apply(0f) must not allocate View.mKeyedTags SparseArray.
        final View untouched = new View(activity);
        untouched.layout(0, 0, 100, 100);
        BlurEffects.clear(untouched);
        assertFalse(BlurEffects.apply(untouched, 0f));
        assertFalse(BlurEffects.hasAppliedEffect(untouched));
        assertNull(ReflectionHelpers.getField(untouched, "mKeyedTags"));

        // hasAppliedEffect tracks apply(>0), apply(0), clear(), and failing transitions accurately.
        final ConfigurableEffectView effectView = new ConfigurableEffectView(activity);
        effectView.layout(0, 0, 100, 100);
        assertFalse(BlurEffects.hasAppliedEffect(effectView));

        // (a) Standard apply(>0) -> true, apply(0) -> false, apply(>0) + clear() -> false.
        assertTrue(BlurEffects.apply(effectView, 16f));
        assertNotNull(effectView.mLastEffect);
        assertTrue(BlurEffects.hasAppliedEffect(effectView));
        assertFalse(BlurEffects.apply(effectView, 0f));
        assertNull(effectView.mLastEffect);
        assertFalse(BlurEffects.hasAppliedEffect(effectView));
        assertTrue(BlurEffects.apply(effectView, 12f));
        assertTrue(BlurEffects.hasAppliedEffect(effectView));
        BlurEffects.clear(effectView);
        assertNull(effectView.mLastEffect);
        assertFalse(BlurEffects.hasAppliedEffect(effectView));

        // (b) Failing second apply() when fallback setRenderEffect(null) succeeds clears both.
        assertTrue(BlurEffects.apply(effectView, 16f));
        assertTrue(BlurEffects.hasAppliedEffect(effectView));
        effectView.mThrowOnApply = true;
        effectView.mThrowOnClear = false;
        assertFalse(BlurEffects.apply(effectView, 24f));
        assertNull(effectView.mLastEffect);
        assertFalse(BlurEffects.hasAppliedEffect(effectView));

        // (c) Failing second apply() when fallback setRenderEffect(null) ALSO throws preserves tag.
        effectView.mThrowOnApply = false;
        effectView.mThrowOnClear = false;
        assertTrue(BlurEffects.apply(effectView, 16f));
        final RenderEffect liveEffect = effectView.mLastEffect;
        assertNotNull(liveEffect);
        assertTrue(BlurEffects.hasAppliedEffect(effectView));
        effectView.mThrowOnApply = true;
        effectView.mThrowOnClear = true;
        assertFalse(BlurEffects.apply(effectView, 24f));
        assertSame(liveEffect, effectView.mLastEffect);
        assertTrue(BlurEffects.hasAppliedEffect(effectView));

        // (d) Throwing clear() preserves hasAppliedEffect == true until clear succeeds.
        assertThrows(
                IllegalStateException.class,
                new ThrowingRunnable() {
                    @Override
                    public void run() {
                        BlurEffects.clear(effectView);
                    }
                });
        assertSame(liveEffect, effectView.mLastEffect);
        assertTrue(BlurEffects.hasAppliedEffect(effectView));

        effectView.mThrowOnClear = false;
        BlurEffects.clear(effectView);
        assertNull(effectView.mLastEffect);
        assertFalse(BlurEffects.hasAppliedEffect(effectView));

        final TrackingView healthyTarget = new TrackingView(activity);
        healthyTarget.layout(0, 0, 100, 100);
        assertTrue(BlurEffects.apply(healthyTarget, 16f));
        assertNotNull(healthyTarget.mLastEffect);
        assertTrue(BlurEffects.hasAppliedEffect(healthyTarget));

        // Non-RecordingCanvas hardware Canvas returns false without allocating DownsampledEngine.
        final SolidCard source = new SolidCard(activity);
        source.measure(
                View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY));
        source.layout(0, 0, 160, 120);
        final BlurEffects.DownsampledBlur unallocated = new BlurEffects.DownsampledBlur();
        assertFalse(unallocated.draw(new NonRecordingHardwareCanvas(), source, 16f));
        assertFalse(unallocated.hasEngineForTest());
        assertFalse(unallocated.hasDisplayListForTest());

        // Float.MIN_VALUE radius underflows quantized blur radius to 0f without allocating engine.
        final RenderNode hostNode = new RenderNode("blur-edge-host");
        hostNode.setPosition(0, 0, 160, 120);
        final RecordingCanvas rcMin = hostNode.beginRecording(160, 120);
        try {
            assertFalse(unallocated.draw(rcMin, source, Float.MIN_VALUE));
        } finally {
            hostNode.endRecording();
        }
        assertFalse(unallocated.hasEngineForTest());
        assertFalse(unallocated.hasDisplayListForTest());
        unallocated.close();

        // Scrolled source applies (-scrollX, -scrollY) translation before source.draw(recording).
        final ClipObservingView scrolledSource = new ClipObservingView(activity);
        scrolledSource.measure(
                View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY));
        scrolledSource.layout(0, 0, 160, 120);
        scrolledSource.scrollTo(24, 12);

        final BlurEffects.DownsampledBlur blur = new BlurEffects.DownsampledBlur();
        final RecordingCanvas rcScrolled = hostNode.beginRecording(160, 120);
        try {
            assertTrue(blur.draw(rcScrolled, scrolledSource, 16f));
        } finally {
            hostNode.endRecording();
        }
        assertTrue(blur.hasDisplayListForTest());
        assertEquals(24, scrolledSource.mObservedClip.left);
        assertEquals(12, scrolledSource.mObservedClip.top);
        assertEquals(184, scrolledSource.mObservedClip.right);
        assertEquals(132, scrolledSource.mObservedClip.bottom);

        // Throwing source.draw() propagates and discards any corrupted display list.
        final ThrowingDrawView failingSource = new ThrowingDrawView(activity);
        failingSource.measure(
                View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY));
        failingSource.layout(0, 0, 160, 120);
        final RecordingCanvas rcThrow = hostNode.beginRecording(160, 120);
        try {
            assertThrows(
                    IllegalStateException.class,
                    new ThrowingRunnable() {
                        @Override
                        public void run() {
                            blur.draw(rcThrow, failingSource, 16f);
                        }
                    });
        } finally {
            hostNode.endRecording();
        }
        assertFalse(blur.hasDisplayListForTest());

        // Non-multiple-of-4 dimensions (10x2) scale X/Y blur radii by actual quantized ratios.
        final SolidCard tiny = new SolidCard(activity);
        tiny.measure(
                View.MeasureSpec.makeMeasureSpec(10, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2, View.MeasureSpec.EXACTLY));
        tiny.layout(0, 0, 10, 2);
        final RenderNode tinyHost = new RenderNode("tiny-host");
        tinyHost.setPosition(0, 0, 10, 2);
        final RecordingCanvas rcTiny = tinyHost.beginRecording(10, 2);
        try {
            assertTrue(blur.draw(rcTiny, tiny, 20f));
        } finally {
            tinyHost.endRecording();
        }
        assertEquals(3, blur.renderNodeWidthForTest());
        assertEquals(1, blur.renderNodeHeightForTest());
        assertEquals(6f, blur.cachedRadiusXForTest(), 0.001f);
        assertEquals(10f, blur.cachedRadiusYForTest(), 0.001f);

        blur.close();
        assertFalse(blur.hasDisplayListForTest());
        hostNode.discardDisplayList();
        tinyHost.discardDisplayList();
    }

    private void verifyAgslEndToEnd() {
        assertTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU);
        final Mounted preLayout = mountWithoutAdapter(R.layout.masked_carousel_rounded, true);
        assertTrue(preLayout.mCarousel.isHardwareShaderMaskingActive());

        final Mounted mounted = mount(R.layout.masked_carousel_rounded, true);
        final MaskedCarouselView<SolidCards> carousel = mounted.mCarousel;
        assertTrue(carousel.isHardwareAccelerated());
        assertTrue(carousel.isHardwareShaderMaskingActive());

        final CarouselWindow hero = mounted.window(0);
        final CarouselWindow preview = mounted.window(1);
        assertEquals(CarouselWindow.MASK_MODE_AGSL, hero.activeMaskModeForTest());
        assertEquals(CarouselWindow.MASK_MODE_AGSL, preview.activeMaskModeForTest());
        assertFalse(hero.getClipToOutline());
        assertFalse(preview.getClipToOutline());
        assertTrue(hero.hasAppliedRenderEffectForTest());
        assertTrue(preview.hasAppliedRenderEffectForTest());
        assertNotNull(hero.appliedRenderEffectForTest());
        assertNotNull(preview.appliedRenderEffectForTest());
        assertNotNull(hero.agslShaderForTest());
        assertNotNull(preview.agslShaderForTest());
        assertTrue(hero.getOutlineProvider() != ViewOutlineProvider.BACKGROUND);

        final View previewContent = CarouselWindow.contentOf(preview);
        final Rect authored = new Rect(3, 1, 200, 70);
        previewContent.setClipBounds(authored);

        // Unchanged geometry must not re-apply uniforms or re-create the shader.
        final Object heroShader = hero.agslShaderForTest();
        final int heroApplyBefore = hero.agslApplyCountForTest();
        ((MaskedCarouselLayout) carousel.sceneLayout()).syncWindowMasks();
        assertSame(heroShader, hero.agslShaderForTest());
        assertEquals(heroApplyBefore, hero.agslApplyCountForTest());

        // Scroll-driven crop change updates preview uniforms without recreating RuntimeShader.
        final Object previewShader = preview.agslShaderForTest();
        final int previewApplyBefore = preview.agslApplyCountForTest();
        final int previewWidthBefore = preview.getWidth();
        carousel.scrollForInput(-126);
        assertTrue(preview.getWidth() > previewWidthBefore);
        assertSame(previewShader, preview.agslShaderForTest());
        assertTrue(preview.agslApplyCountForTest() > previewApplyBefore);
        assertEquals(authored, previewContent.getClipBounds());

        // Runtime toggle switches cleanly to Outline clip and back using the same shader.
        carousel.setHardwareShaderMaskingEnabled(false);
        assertFalse(carousel.isHardwareShaderMaskingEnabled());
        assertFalse(carousel.isHardwareShaderMaskingActive());
        assertEquals(CarouselWindow.MASK_MODE_OUTLINE, preview.activeMaskModeForTest());
        assertTrue(preview.getClipToOutline());
        assertFalse(preview.hasAppliedRenderEffectForTest());
        assertNull(preview.appliedRenderEffectForTest());

        carousel.setHardwareShaderMaskingEnabled(true);
        assertTrue(carousel.isHardwareShaderMaskingEnabled());
        assertTrue(carousel.isHardwareShaderMaskingActive());
        assertEquals(CarouselWindow.MASK_MODE_AGSL, preview.activeMaskModeForTest());
        assertFalse(preview.getClipToOutline());
        assertTrue(preview.hasAppliedRenderEffectForTest());
        assertNotNull(preview.appliedRenderEffectForTest());
        assertSame(previewShader, preview.agslShaderForTest());

        // Host software layer falls back to Outline and recovers on LAYER_TYPE_NONE.
        carousel.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        assertFalse(carousel.isHardwareShaderMaskingActive());
        assertEquals(CarouselWindow.MASK_MODE_OUTLINE, preview.activeMaskModeForTest());
        assertTrue(preview.getClipToOutline());
        assertFalse(preview.hasAppliedRenderEffectForTest());
        assertNull(preview.appliedRenderEffectForTest());

        carousel.setLayerType(View.LAYER_TYPE_NONE, null);
        assertTrue(carousel.isHardwareShaderMaskingActive());
        assertEquals(CarouselWindow.MASK_MODE_AGSL, preview.activeMaskModeForTest());
        assertFalse(preview.getClipToOutline());
        assertTrue(preview.hasAppliedRenderEffectForTest());
        assertNotNull(preview.appliedRenderEffectForTest());

        // Individual window software layer falls back cleanly without breaking siblings.
        preview.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        assertEquals(CarouselWindow.MASK_MODE_OUTLINE, preview.activeMaskModeForTest());
        assertFalse(preview.hasAppliedRenderEffectForTest());
        assertNull(preview.appliedRenderEffectForTest());
        assertTrue(preview.getClipToOutline());
        preview.setLayerType(View.LAYER_TYPE_NONE, null);
        assertEquals(CarouselWindow.MASK_MODE_AGSL, preview.activeMaskModeForTest());
        assertTrue(preview.hasAppliedRenderEffectForTest());
        assertNotNull(preview.appliedRenderEffectForTest());

        // onRowUnbound() clears RenderEffect, corner radius, and host callback while retaining
        // compiled RuntimeShader for reuse.
        final int applyBeforeUnbind = preview.agslApplyCountForTest();
        preview.onRowUnbound();
        assertFalse(preview.hasAppliedRenderEffectForTest());
        assertNull(preview.appliedRenderEffectForTest());
        assertEquals(0f, preview.cornerRadiusForTest(), 0f);
        assertFalse(preview.hasUnavailableCallbackForTest());
        assertTrue(preview.hasAgslMaskForTest());
        assertSame(previewShader, preview.agslShaderForTest());

        ((MaskedCarouselLayout) carousel.sceneLayout()).syncWindowMasks();
        assertTrue(preview.hasAppliedRenderEffectForTest());
        assertNotNull(preview.appliedRenderEffectForTest());
        assertSame(previewShader, preview.agslShaderForTest());
        assertEquals(applyBeforeUnbind + 1, preview.agslApplyCountForTest());

        // onRowReleased() clears RenderEffect, host config, shader mask, and restores outline/path.
        preview.onRowReleased();
        assertFalse(preview.hasAppliedRenderEffectForTest());
        assertNull(preview.appliedRenderEffectForTest());
        assertEquals(0f, preview.cornerRadiusForTest(), 0f);
        assertFalse(preview.hasUnavailableCallbackForTest());
        assertFalse(preview.hasAgslMaskForTest());
        assertFalse(preview.getClipToOutline());
        assertSame(ViewOutlineProvider.BACKGROUND, preview.getOutlineProvider());
        assertNull(preview.softwareClipPathForTest());
    }

    private void verifyBlurEffectsOnApi31Plus(final Activity activity) {
        assertTrue(BlurEffects.isBlurSupported());
        final TrackingView target = new TrackingView(activity);
        target.layout(0, 0, 160, 120);
        assertBlurValidation(target);

        assertTrue(BlurEffects.apply(target, 16f));
        assertNotNull(target.mLastEffect);
        assertFalse(BlurEffects.apply(target, 0f));
        assertNull(target.mLastEffect);

        assertTrue(BlurEffects.apply(target, 12f));
        assertNotNull(target.mLastEffect);
        BlurEffects.clear(target);
        assertNull(target.mLastEffect);

        final SolidCard source = new SolidCard(activity);
        source.measure(
                View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY));
        source.layout(0, 0, 160, 120);

        final BlurEffects.DownsampledBlur blur = new BlurEffects.DownsampledBlur();
        assertEquals(0.25f, blur.getScale(), 0f);

        // Software Canvas must return false without creating a RenderNode or engine.
        final Bitmap swBitmap = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888);
        assertFalse(blur.draw(new Canvas(swBitmap), source, 16f));
        assertFalse(blur.hasEngineForTest());
        assertFalse(blur.hasDisplayListForTest());

        // Hardware RecordingCanvas records at 0.25x scale and reuses RenderNode & RenderEffect.
        final RenderNode hostNode = new RenderNode("blur-test-host");
        hostNode.setPosition(0, 0, 160, 120);
        final RecordingCanvas rc1 = hostNode.beginRecording(160, 120);
        try {
            assertTrue(blur.draw(rc1, source, 16f));
        } finally {
            hostNode.endRecording();
        }
        assertTrue(blur.hasDisplayListForTest());
        assertEquals(40, blur.renderNodeWidthForTest());
        assertEquals(30, blur.renderNodeHeightForTest());
        assertEquals(1, blur.effectUpdateCountForTest());
        final Object firstNode = blur.renderNodeForTest();
        assertNotNull(firstNode);

        // Same radius reuses both RenderNode and cached RenderEffect.
        final RecordingCanvas rc2 = hostNode.beginRecording(160, 120);
        try {
            assertTrue(blur.draw(rc2, source, 16f));
        } finally {
            hostNode.endRecording();
        }
        assertSame(firstNode, blur.renderNodeForTest());
        assertEquals(1, blur.effectUpdateCountForTest());

        // Changing radius updates the cached RenderEffect once.
        final RecordingCanvas rc3 = hostNode.beginRecording(160, 120);
        try {
            assertTrue(blur.draw(rc3, source, 24f));
        } finally {
            hostNode.endRecording();
        }
        assertSame(firstNode, blur.renderNodeForTest());
        assertEquals(2, blur.effectUpdateCountForTest());

        // Zero radius discards display list and returns false.
        final RecordingCanvas rc4 = hostNode.beginRecording(160, 120);
        try {
            assertFalse(blur.draw(rc4, source, 0f));
        } finally {
            hostNode.endRecording();
        }
        assertFalse(blur.hasDisplayListForTest());

        // Re-drawing after discard recreates display list and effect cleanly; close() releases
        // after the frame ends (outside the live draw pass).
        final RecordingCanvas rc5 = hostNode.beginRecording(160, 120);
        try {
            assertTrue(blur.draw(rc5, source, 24f));
        } finally {
            hostNode.endRecording();
        }
        assertTrue(blur.hasDisplayListForTest());
        assertEquals(3, blur.effectUpdateCountForTest());

        blur.close();
        assertFalse(blur.hasDisplayListForTest());
        hostNode.discardDisplayList();

        // Zero-dimension source returns false cleanly.
        final View empty = new View(activity);
        final RenderNode emptyHost = new RenderNode("empty-host");
        emptyHost.setPosition(0, 0, 10, 10);
        final RecordingCanvas emptyCanvas = emptyHost.beginRecording(10, 10);
        try {
            assertFalse(blur.draw(emptyCanvas, empty, 16f));
        } finally {
            emptyHost.endRecording();
            emptyHost.discardDisplayList();
        }
    }

    private static void assertBlurValidation(final View target) {
        assertThrows(
                NullPointerException.class,
                new ThrowingRunnable() {
                    @Override
                    public void run() {
                        BlurEffects.apply(null, 8f);
                    }
                });
        assertThrows(
                NullPointerException.class,
                new ThrowingRunnable() {
                    @Override
                    public void run() {
                        BlurEffects.clear(null);
                    }
                });
        assertInvalidBlurRadius(target, -1f);
        assertInvalidBlurRadius(target, Float.NaN);
        assertInvalidBlurRadius(target, Float.POSITIVE_INFINITY);
        assertInvalidBlurRadius(target, Float.NEGATIVE_INFINITY);

        final BlurEffects.DownsampledBlur blur = new BlurEffects.DownsampledBlur();
        final Bitmap bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        assertThrows(
                NullPointerException.class,
                new ThrowingRunnable() {
                    @Override
                    public void run() {
                        blur.draw(null, target, 8f);
                    }
                });
        assertThrows(
                NullPointerException.class,
                new ThrowingRunnable() {
                    @Override
                    public void run() {
                        blur.draw(canvas, null, 8f);
                    }
                });
        assertThrows(
                IllegalArgumentException.class,
                new ThrowingRunnable() {
                    @Override
                    public void run() {
                        blur.draw(canvas, target, -2f);
                    }
                });
        blur.close();
    }

    private static void assertInvalidBlurRadius(final View target, final float radius) {
        assertThrows(
                IllegalArgumentException.class,
                new ThrowingRunnable() {
                    @Override
                    public void run() {
                        BlurEffects.apply(target, radius);
                    }
                });
    }

    private static void assertInvalidDownsampleScale(final float scale) {
        assertThrows(
                IllegalArgumentException.class,
                new ThrowingRunnable() {
                    @Override
                    public void run() {
                        new BlurEffects.DownsampledBlur(scale);
                    }
                });
    }

    private static void assertInvalidRadius(
            final MaskedCarouselView<?> view, final float badRadius) {
        assertThrows(
                IllegalArgumentException.class,
                new ThrowingRunnable() {
                    @Override
                    public void run() {
                        view.setCardCornerRadius(badRadius);
                    }
                });
    }

    private static Bitmap drawSoftware(final View view) {
        final Bitmap bitmap =
                Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        return bitmap;
    }

    private static Mounted mount(final int layoutRes, final boolean hardwareAccelerated) {
        return mount(layoutRes, hardwareAccelerated, false);
    }

    private static Mounted mount(
            final int layoutRes,
            final boolean hardwareAccelerated,
            final boolean softwareParentLayer) {
        final Mounted mounted =
                mountWithoutAdapter(layoutRes, hardwareAccelerated, softwareParentLayer);
        final MaskedCarouselView<SolidCards> carousel = mounted.mCarousel;
        carousel.setAdapter(new SolidCards());
        shadowOf(Looper.getMainLooper()).idle();
        carousel.forceLayout();
        carousel.measure(
                View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(88, View.MeasureSpec.EXACTLY));
        carousel.layout(0, 0, 320, 88);
        return mounted;
    }

    private static Mounted mountWithoutAdapter(
            final int layoutRes, final boolean hardwareAccelerated) {
        return mountWithoutAdapter(layoutRes, hardwareAccelerated, false);
    }

    private static Mounted mountWithoutAdapter(
            final int layoutRes,
            final boolean hardwareAccelerated,
            final boolean softwareParentLayer) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        if (hardwareAccelerated) {
            activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        }
        final FrameLayout screen = new FrameLayout(activity);
        if (softwareParentLayer) {
            screen.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }
        activity.setContentView(screen);
        final View inflated = activity.getLayoutInflater().inflate(layoutRes, screen, false);
        final MaskedCarouselView<SolidCards> carousel = inflated.findViewById(R.id.masked_carousel);
        carousel.setPadding(7, 3, 13, 5);
        screen.addView(carousel, new FrameLayout.LayoutParams(320, 88));
        if (hardwareAccelerated && !carousel.isHardwareAccelerated()) {
            final Object attachInfo = ReflectionHelpers.getField(carousel, "mAttachInfo");
            if (attachInfo != null) {
                ReflectionHelpers.setField(attachInfo, "mHardwareAccelerated", true);
            }
        }
        return new Mounted(activity, screen, carousel);
    }

    private static final class Mounted {
        final Activity mActivity;
        final FrameLayout mScreen;
        final MaskedCarouselView<SolidCards> mCarousel;

        Mounted(
                final Activity activity,
                final FrameLayout screen,
                final MaskedCarouselView<SolidCards> carousel) {
            mActivity = activity;
            mScreen = screen;
            mCarousel = carousel;
        }

        CarouselWindow window(final int position) {
            final View tile = mCarousel.sceneLayout().getViewForPosition(position);
            assertNotNull("tile " + position, tile);
            return (CarouselWindow) tile;
        }
    }

    private static final class SolidCards extends IncrementalAdapter {
        @Override
        public int getCount() {
            return 20;
        }

        @Override
        public Long getItem(final int position) {
            return (long) position;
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
        public View getView(final int position, final View convert, final ViewGroup parent) {
            return convert != null ? convert : new SolidCard(parent.getContext());
        }
    }

    private static final class SolidCard extends View {
        SolidCard(final Context context) {
            super(context);
            setLayoutParams(new ViewGroup.LayoutParams(242, 80));
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            canvas.drawColor(CARD_COLOR);
        }
    }

    private static final class ClipObservingView extends View {
        final Rect mObservedClip = new Rect();

        ClipObservingView(final Context context) {
            super(context);
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            canvas.getClipBounds(mObservedClip);
        }
    }

    private static final class ThrowingDrawView extends View {
        ThrowingDrawView(final Context context) {
            super(context);
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            throw new IllegalStateException("Simulated draw failure");
        }
    }

    private static final class ThrowingRenderEffectView extends View {
        ThrowingRenderEffectView(final Context context) {
            super(context);
        }

        @Override
        public void setRenderEffect(final RenderEffect renderEffect) {
            throw new IllegalStateException("Simulated RenderEffect failure");
        }
    }

    private static final class ConfigurableEffectView extends View {
        RenderEffect mLastEffect;
        boolean mThrowOnApply;
        boolean mThrowOnClear;

        ConfigurableEffectView(final Context context) {
            super(context);
        }

        @Override
        public void setRenderEffect(final RenderEffect renderEffect) {
            if (renderEffect != null && mThrowOnApply) {
                throw new IllegalStateException("Simulated apply failure");
            }
            if (renderEffect == null && mThrowOnClear) {
                throw new IllegalStateException("Simulated clear failure");
            }
            mLastEffect = renderEffect;
            super.setRenderEffect(renderEffect);
        }
    }

    private static final class NonRecordingHardwareCanvas extends Canvas {
        @Override
        public boolean isHardwareAccelerated() {
            return true;
        }
    }

    private static final class TrackingView extends View {
        RenderEffect mLastEffect;

        TrackingView(final Context context) {
            super(context);
        }

        @Override
        public void setRenderEffect(final RenderEffect renderEffect) {
            mLastEffect = renderEffect;
            super.setRenderEffect(renderEffect);
        }
    }

    private static final class RecordingMaskFactory implements CarouselWindow.ShaderMaskFactory {
        int mCreated;

        @Override
        public CarouselWindow.ShaderMask create() {
            mCreated++;
            return new RecordingShaderMask();
        }
    }

    private static final class RecordingShaderMask implements CarouselWindow.ShaderMask {
        private final Object mShaderToken = new Object();
        private Object mEffectToken;
        private int mLastW = -1;
        private int mLastH = -1;
        private float mLastR = Float.NaN;
        private boolean mApplied;
        private int mApplyCount;

        @Override
        public boolean apply(
                final View target, final int width, final int height, final float radiusPx) {
            if (mApplied
                    && mLastW == width
                    && mLastH == height
                    && Float.compare(mLastR, radiusPx) == 0) {
                return true;
            }
            mLastW = width;
            mLastH = height;
            mLastR = radiusPx;
            mEffectToken = new Object();
            mApplied = true;
            mApplyCount++;
            return true;
        }

        @Override
        public void clearEffect(final View target) {
            mApplied = false;
            mEffectToken = null;
            mLastW = -1;
            mLastH = -1;
            mLastR = Float.NaN;
        }

        @Override
        public boolean isEffectApplied() {
            return mApplied;
        }

        @Override
        public int applyCount() {
            return mApplyCount;
        }

        @Override
        public Object shaderInstance() {
            return mShaderToken;
        }

        @Override
        public Object appliedEffectInstance() {
            return mEffectToken;
        }
    }

    private static final class FailingMaskFactory implements CarouselWindow.ShaderMaskFactory {
        int mCreateCalls;

        @Override
        public CarouselWindow.ShaderMask create() {
            mCreateCalls++;
            return new FailingShaderMask();
        }
    }

    private static final class FailingShaderMask implements CarouselWindow.ShaderMask {
        @Override
        public boolean apply(
                final View target, final int width, final int height, final float radiusPx) {
            return false;
        }

        @Override
        public void clearEffect(final View target) {}

        @Override
        public boolean isEffectApplied() {
            return false;
        }

        @Override
        public int applyCount() {
            return 0;
        }

        @Override
        public Object shaderInstance() {
            return null;
        }

        @Override
        public Object appliedEffectInstance() {
            return null;
        }
    }
}
