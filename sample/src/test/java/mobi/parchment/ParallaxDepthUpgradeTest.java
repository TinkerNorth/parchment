// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Build;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.ui.widget.CropParallaxPolicy;
import mobi.parchment.ui.widget.DepthBackdropDrawable;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.BlurEffects;
import mobi.parchment.widget.adapterview.ItemMotionPose;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.RecyclerParallaxView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.fakes.RoboMenu;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
public final class ParallaxDepthUpgradeTest {

    @Test
    public void optInDepthBackdropAndCropParallaxDefaultOffAndPreserveStageChild() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.PASSAGE);
        try {
            final ParallaxGalleryActivity activity = controller.get();
            final Menu menu = createOptionsMenu(activity);
            final MenuItem backdrop = menu.findItem(R.id.atlas_depth_backdrop);
            final MenuItem crop = menu.findItem(R.id.atlas_crop_parallax);
            assertThat(backdrop).isNotNull();
            assertThat(backdrop.isCheckable()).isTrue();
            assertThat(backdrop.isChecked()).isFalse();
            assertThat(crop).isNotNull();
            assertThat(crop.isCheckable()).isTrue();
            assertThat(crop.isChecked()).isFalse();

            final FrameLayout stage = activity.findViewById(R.id.atlas_stage);
            assertThat(stage.getChildAt(0)).isInstanceOf(ParallaxView.class);
            assertThat(stage.getBackground()).isNotInstanceOf(DepthBackdropDrawable.class);

            final AbstractAdapterView<?, ?> background =
                    activity.findViewById(R.id.atlas_background);
            assertThat(background.getItemMotionPolicy()).isNull();

            final AbstractAdapterView<?, ?> foreground =
                    activity.findViewById(R.id.atlas_foreground);
            assertThat(foreground.getWorkloadHintSink()).isInstanceOf(AdpfWorkloadHintSink.class);
            assertThat(foreground.isGpuWorkloadHintsEnabled()).isTrue();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void depthBackdropDrawableDrawsCoastalStrataAndFreezesUnderReducedMotion() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.PASSAGE);
        try {
            final ParallaxGalleryActivity activity = controller.get();
            final DepthBackdropDrawable drawable = new DepthBackdropDrawable(activity);
            assertThat(drawable.getLayerCount()).isEqualTo(3);

            drawable.setBounds(0, 0, 320, 180);
            drawable.setScrollOffset(120L);
            assertThat(drawable.getScrollOffset()).isEqualTo(120L);
            assertThat(drawable.computeLayerPhasePx(0)).isPositive();
            assertThat(drawable.computeLayerPhasePx(1))
                    .isGreaterThan(drawable.computeLayerPhasePx(0));
            assertThat(drawable.computeLayerPhasePx(2))
                    .isGreaterThan(drawable.computeLayerPhasePx(1));

            final Bitmap bitmap = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
            final Canvas canvas = new Canvas(bitmap);
            drawable.draw(canvas);
            assertThat(bitmap.getPixel(160, 90)).isNotEqualTo(Color.TRANSPARENT);

            drawable.setVertical(true);
            assertThat(drawable.isVertical()).isTrue();
            drawable.draw(canvas);

            drawable.setReducedMotion(true);
            assertThat(drawable.isReducedMotion()).isTrue();
            for (int layer = 0; layer < drawable.getLayerCount(); layer++) {
                assertThat(drawable.computeLayerPhasePx(layer)).isZero();
            }
            bitmap.recycle();

            // Opt-in menu toggle installs DepthBackdropDrawable on #atlas_stage without wrapping
            // ParallaxView, responds to reduce motion, survives recreate(), and clears cleanly.
            final Menu menu = createOptionsMenu(activity);
            final MenuItem backdropItem = menu.findItem(R.id.atlas_depth_backdrop);
            assertThat(activity.onOptionsItemSelected(backdropItem)).isTrue();
            assertThat(backdropItem.isChecked()).isTrue();

            final FrameLayout stage = activity.findViewById(R.id.atlas_stage);
            assertThat(stage.getChildAt(0)).isInstanceOf(ParallaxView.class);
            assertThat(stage.getBackground()).isInstanceOf(DepthBackdropDrawable.class);
            assertThat(activity.depthBackdropForTest().isReducedMotion()).isFalse();

            final MenuItem reduceItem = menu.findItem(R.id.atlas_reduce_motion);
            assertThat(activity.onOptionsItemSelected(reduceItem)).isTrue();
            assertThat(activity.depthBackdropForTest().isReducedMotion()).isTrue();

            controller.recreate();
            final ParallaxGalleryActivity recreated = controller.get();
            final FrameLayout recreatedStage = recreated.findViewById(R.id.atlas_stage);
            assertThat(recreatedStage.getChildAt(0)).isInstanceOf(ParallaxView.class);
            assertThat(recreatedStage.getBackground()).isInstanceOf(DepthBackdropDrawable.class);
            assertThat(recreated.depthBackdropForTest().isReducedMotion()).isTrue();

            final Menu recreatedMenu = createOptionsMenu(recreated);
            final MenuItem restoredBackdrop = recreatedMenu.findItem(R.id.atlas_depth_backdrop);
            assertThat(restoredBackdrop.isChecked()).isTrue();
            assertThat(recreated.onOptionsItemSelected(restoredBackdrop)).isTrue();
            assertThat(restoredBackdrop.isChecked()).isFalse();
            assertThat(recreatedStage.getBackground()).isNotInstanceOf(DepthBackdropDrawable.class);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.S, qualifiers = "mdpi")
    public void blurEffectsApplyOnToggleAndClearOnToggleOffWalkSwitchAndDestroy() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.PASSAGE);
        final ParallaxGalleryActivity activity = controller.get();
        final Menu menu = createOptionsMenu(activity);
        final MenuItem backdropItem = menu.findItem(R.id.atlas_depth_backdrop);
        final View passageBackground = activity.findViewById(R.id.atlas_background);
        assertThat(passageBackground.getTag(mobi.parchment.R.id.parchment_blur_effect)).isNull();

        assertThat(activity.onOptionsItemSelected(backdropItem)).isTrue();
        assertThat(activity.blurredBackgroundForTest()).isSameAs(passageBackground);
        if (BlurEffects.isBlurSupported()) {
            assertThat(passageBackground.getTag(mobi.parchment.R.id.parchment_blur_effect))
                    .isNotNull();
        }

        // Switching walks clears BlurEffects from the previous background plane and applies it to
        // the new background plane.
        activity.findViewById(R.id.atlas_navigate).performClick();
        final AlertDialog chooser = ShadowAlertDialog.getLatestAlertDialog();
        shadowOf(chooser).clickOnItem(AtlasWalk.FIELD_LOG.ordinal());
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(passageBackground.getTag(mobi.parchment.R.id.parchment_blur_effect)).isNull();
        final View fieldLogBackground = activity.findViewById(R.id.atlas_background);
        assertThat(activity.blurredBackgroundForTest()).isSameAs(fieldLogBackground);
        if (BlurEffects.isBlurSupported()) {
            assertThat(fieldLogBackground.getTag(mobi.parchment.R.id.parchment_blur_effect))
                    .isNotNull();
        }

        // Toggle off clears BlurEffects immediately.
        assertThat(activity.onOptionsItemSelected(backdropItem)).isTrue();
        assertThat(fieldLogBackground.getTag(mobi.parchment.R.id.parchment_blur_effect)).isNull();
        assertThat(activity.blurredBackgroundForTest()).isNull();

        // Re-enable and verify onDestroy() clears BlurEffects cleanly.
        assertThat(activity.onOptionsItemSelected(backdropItem)).isTrue();
        assertThat(activity.blurredBackgroundForTest()).isSameAs(fieldLogBackground);
        controller.pause().stop().destroy();
        assertThat(fieldLogBackground.getTag(mobi.parchment.R.id.parchment_blur_effect)).isNull();
        assertThat(activity.blurredBackgroundForTest()).isNull();
    }

    @Test
    public void cropParallaxPolicyShiftsCoastImageAndClearsOnToggleOffAndWalkSwitch() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.PASSAGE);
        try {
            final ParallaxGalleryActivity activity = controller.get();
            final CropParallaxPolicy policy = new CropParallaxPolicy(24f);
            assertThat(policy.getCropParallax().getSpeed())
                    .isEqualTo(CropParallaxPolicy.DEFAULT_SPEED);
            assertThat(policy.getCropParallax().getMaxTravelPx()).isEqualTo(24f);

            final FrameLayout card = new FrameLayout(activity);
            final CoastImage image = new CoastImage(activity, null);
            image.layout(0, 0, 200, 200);
            card.addView(image);

            final ItemMotionPose pose =
                    new ItemMotionPose(0, 80f, 0.4f, 1f, 400f, 0f, false, false);
            policy.apply(card, pose);
            assertThat(image.getTranslationX()).isCloseTo(-16f, within(1e-4f));
            assertThat(image.getTranslationY()).isZero();

            policy.setReducedMotion(true);
            policy.apply(card, pose);
            assertThat(image.getTranslationX()).isZero();
            assertThat(image.getTranslationY()).isZero();

            policy.setReducedMotion(false);
            policy.apply(card, pose);
            assertThat(image.getTranslationX()).isCloseTo(-16f, within(1e-4f));
            policy.reset(card);
            assertThat(image.getTranslationX()).isZero();
            assertThat(image.getTranslationY()).isZero();

            // Opt-in menu toggle installs CropParallaxPolicy on atlas_background, transfers cleanly
            // across walk switch, survives recreate(), and clears on toggle-off.
            final Menu menu = createOptionsMenu(activity);
            final MenuItem cropItem = menu.findItem(R.id.atlas_crop_parallax);
            final AbstractAdapterView<?, ?> passageBack =
                    activity.findViewById(R.id.atlas_background);
            assertThat(activity.onOptionsItemSelected(cropItem)).isTrue();
            assertThat(cropItem.isChecked()).isTrue();
            assertThat(passageBack.getItemMotionPolicy()).isInstanceOf(CropParallaxPolicy.class);

            activity.findViewById(R.id.atlas_navigate).performClick();
            final AlertDialog chooser = ShadowAlertDialog.getLatestAlertDialog();
            shadowOf(chooser).clickOnItem(AtlasWalk.FIELD_LOG.ordinal());
            shadowOf(Looper.getMainLooper()).idle();

            assertThat(passageBack.getItemMotionPolicy()).isNull();
            final FrameLayout stage = activity.findViewById(R.id.atlas_stage);
            assertThat(stage.getChildAt(0)).isInstanceOf(RecyclerParallaxView.class);
            final AbstractAdapterView<?, ?> fieldLogBack =
                    activity.findViewById(R.id.atlas_background);
            assertThat(fieldLogBack.getItemMotionPolicy()).isInstanceOf(CropParallaxPolicy.class);

            controller.recreate();
            final ParallaxGalleryActivity recreated = controller.get();
            final AbstractAdapterView<?, ?> restoredBack =
                    recreated.findViewById(R.id.atlas_background);
            assertThat(restoredBack.getItemMotionPolicy()).isInstanceOf(CropParallaxPolicy.class);

            final Menu recreatedMenu = createOptionsMenu(recreated);
            final MenuItem restoredCrop = recreatedMenu.findItem(R.id.atlas_crop_parallax);
            assertThat(restoredCrop.isChecked()).isTrue();
            assertThat(recreated.onOptionsItemSelected(restoredCrop)).isTrue();
            assertThat(restoredBack.getItemMotionPolicy()).isNull();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void adpfSinkDetachesOnWalkSwitchAndClosesOnDestroy() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.PASSAGE);
        final ParallaxGalleryActivity activity = controller.get();
        final AbstractAdapterView<?, ?> passageFront = activity.findViewById(R.id.atlas_foreground);
        final Object sink = passageFront.getWorkloadHintSink();
        assertThat(sink).isInstanceOf(AdpfWorkloadHintSink.class);
        assertThat(passageFront.isGpuWorkloadHintsEnabled()).isTrue();

        activity.findViewById(R.id.atlas_navigate).performClick();
        final AlertDialog chooser = ShadowAlertDialog.getLatestAlertDialog();
        shadowOf(chooser).clickOnItem(AtlasWalk.FIELD_LOG.ordinal());
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(passageFront.getWorkloadHintSink()).isNull();
        final AbstractAdapterView<?, ?> fieldLogBack = activity.findViewById(R.id.atlas_background);
        assertThat(fieldLogBack.getWorkloadHintSink()).isSameAs(sink);
        assertThat(fieldLogBack.isGpuWorkloadHintsEnabled()).isTrue();

        controller.pause().stop().destroy();
        assertThat(fieldLogBack.getWorkloadHintSink()).isNull();
        assertThat(activity.isAdpfTornDownForTest()).isTrue();
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-mdpi")
    public void landscapeWithDepthBackdropAndCropParallaxKeepsStageBesideNavigation() {
        RuntimeEnvironment.setFontScale(2f);
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.SOUNDINGS);
        try {
            final ParallaxGalleryActivity activity = controller.get();
            final Menu menu = createOptionsMenu(activity);
            assertThat(activity.onOptionsItemSelected(menu.findItem(R.id.atlas_depth_backdrop)))
                    .isTrue();
            assertThat(activity.onOptionsItemSelected(menu.findItem(R.id.atlas_crop_parallax)))
                    .isTrue();

            final FrameLayout stage = activity.findViewById(R.id.atlas_stage);
            assertThat(stage.getLeft()).isPositive();
            assertThat(stage.getHeight()).isGreaterThan(150);
            assertThat(stage.getChildAt(0)).isInstanceOf(ParallaxView.class);
            assertThat(stage.getBackground()).isInstanceOf(DepthBackdropDrawable.class);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    private static Menu createOptionsMenu(final ParallaxGalleryActivity activity) {
        final Menu menu = new RoboMenu(activity);
        assertThat(activity.onCreateOptionsMenu(menu)).isTrue();
        assertThat(activity.onPrepareOptionsMenu(menu)).isTrue();
        return menu;
    }

    private static ActivityController<ParallaxGalleryActivity> open(final AtlasWalk walk) {
        final Intent intent =
                SampleNavigator.intent(
                        ApplicationProvider.getApplicationContext(), SampleDestination.atlas(walk));
        return Robolectric.buildActivity(ParallaxGalleryActivity.class, intent).setup();
    }
}
