// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.data.AtlasPair;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.CaptureWalkHarness;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.host.TvMode;
import mobi.parchment.playground.OrientationOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.fakes.RoboMenu;
import org.robolectric.fakes.RoboMenuItem;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "en-rUS-w600dp-h700dp-port-mdpi")
public final class SampleActivitiesKeyAndOptionsTest {

    @After
    public void clearTvOverride() {
        TvMode.setOverrideForTest(null);
    }

    @Test
    public void parallaxGalleryCoversTvOptionsDialogWalkKeysCustomPairAndChooserRecreate() {
        final Application app = ApplicationProvider.getApplicationContext();
        final Intent intent =
                SampleNavigator.intent(app, SampleDestination.atlas(AtlasWalk.PASSAGE));
        try (final ActivityController<ParallaxGalleryActivity> controller =
                Robolectric.buildActivity(ParallaxGalleryActivity.class, intent).setup()) {
            final ParallaxGalleryActivity atlas = controller.get();
            final TextView title = atlas.findViewById(R.id.atlas_walk_title);

            // Repeat MENU / L1 / R1 keys are consumed without side effects.
            assertThat(atlas.onSampleKeyDown(KeyEvent.KEYCODE_MENU, repeat(KeyEvent.KEYCODE_MENU)))
                    .isTrue();
            assertThat(ShadowDialog.getLatestDialog()).isNull();
            assertThat(
                            atlas.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_L1, repeat(KeyEvent.KEYCODE_BUTTON_L1)))
                    .isTrue();
            assertThat(
                            atlas.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_R1, repeat(KeyEvent.KEYCODE_BUTTON_R1)))
                    .isTrue();
            assertThat(atlas.onSampleKeyDown(KeyEvent.KEYCODE_SPACE, down(KeyEvent.KEYCODE_SPACE)))
                    .isFalse();
            assertThat(title.getText().toString())
                    .isEqualTo(atlas.getString(AtlasWalk.PASSAGE.mTitle));

            // CHANNEL_DOWN steps backwards; CHANNEL_UP returns to PASSAGE.
            assertThat(
                            atlas.onSampleKeyDown(
                                    KeyEvent.KEYCODE_CHANNEL_DOWN,
                                    down(KeyEvent.KEYCODE_CHANNEL_DOWN)))
                    .isTrue();
            assertThat(title.getText().toString())
                    .isNotEqualTo(atlas.getString(AtlasWalk.PASSAGE.mTitle));
            assertThat(
                            atlas.onSampleKeyDown(
                                    KeyEvent.KEYCODE_CHANNEL_UP, down(KeyEvent.KEYCODE_CHANNEL_UP)))
                    .isTrue();
            assertThat(title.getText().toString())
                    .isEqualTo(atlas.getString(AtlasWalk.PASSAGE.mTitle));

            // TV options dialog: exercise options 4 (crop), 2 (hardware plane), 3 (depth),
            // 1 (reduced motion while crop & hardware plane active), and 0 (choose walk).
            assertThat(
                            atlas.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_START,
                                    down(KeyEvent.KEYCODE_BUTTON_START)))
                    .isTrue();
            final AlertDialog firstDialog = ShadowAlertDialog.getLatestAlertDialog();
            assertThat(firstDialog.isShowing()).isTrue();
            // Reopening dismisses the previous dialog cleanly.
            atlas.showTvOptionsDialog();
            assertThat(firstDialog.isShowing()).isFalse();
            shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(4);

            atlas.showTvOptionsDialog();
            shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(2);
            assertThat(atlas.hasPlaneStatusAttachListener()).isTrue();

            atlas.showTvOptionsDialog();
            shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(3);
            assertThat(atlas.depthBackdropForTest()).isNotNull();

            atlas.showTvOptionsDialog();
            shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(1);
            assertThat(atlas.isMotionReduced()).isTrue();

            // Choose walk option (index 0) opens walk chooser; picking same walk is a no-op;
            // reopening and recreating restores the chooser dialog.
            atlas.showTvOptionsDialog();
            shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(0);
            final AlertDialog chooser = ShadowAlertDialog.getLatestAlertDialog();
            assertThat(chooser.isShowing()).isTrue();
            shadowOf(chooser).clickOnItem(AtlasWalk.PASSAGE.ordinal());

            atlas.findViewById(R.id.atlas_navigate).performClick();
            assertThat(ShadowAlertDialog.getLatestAlertDialog().isShowing()).isTrue();
            controller.recreate();
            assertThat(ShadowAlertDialog.getLatestAlertDialog().isShowing()).isTrue();
            ShadowAlertDialog.getLatestAlertDialog().dismiss();

            // Unknown menu item falls through to super.
            assertThat(controller.get().onOptionsItemSelected(new RoboMenuItem(android.R.id.copy)))
                    .isFalse();
        }

        // Custom pair mode: vertical orientation + depth backdrop + crop + TV option 0 finishes.
        final PlaygroundOptions verticalOpts =
                new PlaygroundOptions.Builder().orientation(OrientationOption.vertical).build();
        final AtlasPair pair =
                new AtlasPair(
                        verticalOpts,
                        verticalOpts,
                        ParallaxOptions.Presentation.ONE_SCENE,
                        ParallaxOptions.Alignment.CENTER,
                        ParallaxOptions.Curve.LINEAR,
                        ParallaxOptions.Edges.CONTENT,
                        ParallaxOptions.Interior.PAN,
                        ParallaxOptions.Gravity.CENTER,
                        ParallaxOptions.Seam.WRAP,
                        0.5,
                        ParallaxOptions.Fallback.LOCAL);
        final Intent customIntent =
                new Intent(app, ParallaxGalleryActivity.class)
                        .putExtra(ParallaxGalleryActivity.CUSTOM, pair.toBundle());
        try (final ActivityController<ParallaxGalleryActivity> controller =
                Robolectric.buildActivity(ParallaxGalleryActivity.class, customIntent).setup()) {
            final ParallaxGalleryActivity atlas = controller.get();
            // Shoulder keys do not step walks in custom pair mode.
            assertThat(
                            atlas.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_R1, down(KeyEvent.KEYCODE_BUTTON_R1)))
                    .isFalse();
            final Menu menu = new RoboMenu(atlas);
            atlas.onCreateOptionsMenu(menu);
            assertThat(atlas.onOptionsItemSelected(menu.findItem(R.id.atlas_depth_backdrop)))
                    .isTrue();
            assertThat(atlas.depthBackdropForTest().isVertical()).isTrue();
            // TV option 0 finishes custom pair preview cleanly.
            atlas.showTvOptionsDialog();
            shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(0);
            assertThat(atlas.isFinishing()).isTrue();
        }

        // Destroying an uncreated ParallaxGalleryActivity is a clean no-op.
        Robolectric.buildActivity(ParallaxGalleryActivity.class).destroy();
    }

    @Test
    public void archivePrintsCoversReorderBoundsButtonsOptionsMenuAndLastRemainingItem() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);

            // Options menu toggles item animations and falls through for unknown items.
            final Menu menu = new RoboMenu(activity);
            assertThat(activity.onCreateOptionsMenu(menu)).isTrue();
            final MenuItem animateItem = menu.findItem(R.id.archive_animate);
            assertThat(activity.onOptionsItemSelected(animateItem)).isTrue();
            assertThat(animateItem.getTitle().toString())
                    .isEqualTo(activity.getString(R.string.archive_no_animations));
            assertThat(activity.onOptionsItemSelected(animateItem)).isTrue();
            assertThat(animateItem.getTitle().toString())
                    .isEqualTo(activity.getString(R.string.archive_animate));
            assertThat(activity.onOptionsItemSelected(new RoboMenuItem(android.R.id.copy)))
                    .isFalse();

            // Repeating Y / X / L1 keys and L1 with nothing archived are handled safely.
            assertThat(
                            activity.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_Y, repeat(KeyEvent.KEYCODE_BUTTON_Y)))
                    .isTrue();
            assertThat(
                            activity.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_X, repeat(KeyEvent.KEYCODE_BUTTON_X)))
                    .isTrue();
            assertThat(
                            activity.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_L1, down(KeyEvent.KEYCODE_BUTTON_L1)))
                    .isTrue();
            assertThat(
                            activity.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_L1, repeat(KeyEvent.KEYCODE_BUTTON_L1)))
                    .isTrue();
            assertThat(activity.isReorderingForTest()).isFalse();

            // Move mode button enters and exits reorder mode; DPAD_UP at top boundary stays at 0;
            // repeating BACK in reorder mode is ignored; non-repeat BUTTON_B exits reorder mode;
            // unhandled key in reorder mode returns false.
            final View moveButton = activity.findViewById(R.id.archive_move_mode);
            moveButton.performClick();
            assertThat(activity.isReorderingForTest()).isTrue();
            assertThat(
                            activity.onSampleKeyDown(
                                    KeyEvent.KEYCODE_DPAD_UP, down(KeyEvent.KEYCODE_DPAD_UP)))
                    .isTrue();
            assertThat(
                            activity.onSampleKeyDown(
                                    KeyEvent.KEYCODE_SPACE, down(KeyEvent.KEYCODE_SPACE)))
                    .isFalse();
            assertThat(
                            activity.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BACK, repeat(KeyEvent.KEYCODE_BACK)))
                    .isTrue();
            assertThat(activity.isReorderingForTest()).isTrue();
            assertThat(
                            activity.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_B, down(KeyEvent.KEYCODE_BUTTON_B)))
                    .isTrue();
            assertThat(activity.isReorderingForTest()).isFalse();

            // Enter reorder mode again via button and exit via button.
            moveButton.performClick();
            assertThat(activity.isReorderingForTest()).isTrue();
            moveButton.performClick();
            assertThat(activity.isReorderingForTest()).isFalse();

            // DPAD / TAB keys outside reorder mode cancel pending focus and return false.
            assertThat(
                            activity.onSampleKeyDown(
                                    KeyEvent.KEYCODE_DPAD_LEFT, down(KeyEvent.KEYCODE_DPAD_LEFT)))
                    .isFalse();
            assertThat(
                            activity.onSampleKeyDown(
                                    KeyEvent.KEYCODE_DPAD_RIGHT, down(KeyEvent.KEYCODE_DPAD_RIGHT)))
                    .isFalse();
            assertThat(activity.onSampleKeyDown(KeyEvent.KEYCODE_TAB, down(KeyEvent.KEYCODE_TAB)))
                    .isFalse();

            // Archive down to 1 remaining print (mOrder.size() == 1 branch), verify reorder mode
            // cannot start with 1 item, then undo back to 2 (mOrder.size() == 2 branch).
            // First verify DPAD_DOWN at bottom boundary stays clamped inside reorder mode.
            final View lastRowToggle =
                    list.getChildAt(list.getChildCount() - 1).findViewById(R.id.archive_toggle);
            lastRowToggle.setFocusableInTouchMode(true);
            assertThat(lastRowToggle.requestFocus()).isTrue();
            moveButton.performClick();
            assertThat(activity.isReorderingForTest()).isTrue();
            for (int step = 0; step < list.getCount() + 2; step++) {
                assertThat(
                                activity.onSampleKeyDown(
                                        KeyEvent.KEYCODE_DPAD_DOWN,
                                        down(KeyEvent.KEYCODE_DPAD_DOWN)))
                        .isTrue();
            }
            assertThat(
                            activity.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_Y, down(KeyEvent.KEYCODE_BUTTON_Y)))
                    .isTrue();
            assertThat(activity.isReorderingForTest()).isFalse();
            shadowOf(Looper.getMainLooper()).idle();

            // Non-reorder DPAD_UP/DOWN cancel pending focus and return false.
            assertThat(
                            activity.onSampleKeyDown(
                                    KeyEvent.KEYCODE_DPAD_UP, down(KeyEvent.KEYCODE_DPAD_UP)))
                    .isFalse();
            assertThat(
                            activity.onSampleKeyDown(
                                    KeyEvent.KEYCODE_DPAD_DOWN, down(KeyEvent.KEYCODE_DPAD_DOWN)))
                    .isFalse();

            while (list.getCount() > 1) {
                final View row = list.getChildAt(0);
                row.findViewById(R.id.archive_toggle).performClick();
                shadowOf(Looper.getMainLooper()).idle();
                list.getChildAt(0).findViewById(R.id.archive_confirm).performClick();
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertThat(list.getCount()).isEqualTo(1);
            moveButton.performClick();
            assertThat(activity.isReorderingForTest()).isFalse();

            activity.findViewById(R.id.archive_undo).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(list.getCount()).isEqualTo(2);
        }
    }

    @Test
    public void demoActivityCoversMasonryShoulderZoomCarouselButtonYHideChromeAndTrimMemory() {
        final Application app = ApplicationProvider.getApplicationContext();

        // 1. Masonry preset: L1/R1 zoom out/in, repeat keys ignored, BUTTON_Y returns false.
        final Intent masonryIntent =
                SampleNavigator.intent(app, SampleDestination.demo(Preset.masonryPrints));
        try (final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(DemoActivity.class, masonryIntent).setup()) {
            final DemoActivity demo = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(demo.pinchZoomController()).isNotNull();
            final int startCols = demo.pinchZoomController().getCurrentColumnCount();

            assertThat(
                            demo.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_L1, repeat(KeyEvent.KEYCODE_BUTTON_L1)))
                    .isTrue();
            assertThat(demo.pinchZoomController().getCurrentColumnCount()).isEqualTo(startCols);

            assertThat(
                            demo.onSampleKeyDown(
                                    KeyEvent.KEYCODE_CHANNEL_DOWN,
                                    down(KeyEvent.KEYCODE_CHANNEL_DOWN)))
                    .isTrue();
            assertThat(
                            demo.onSampleKeyDown(
                                    KeyEvent.KEYCODE_CHANNEL_UP, down(KeyEvent.KEYCODE_CHANNEL_UP)))
                    .isTrue();
            assertThat(
                            demo.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_Y, down(KeyEvent.KEYCODE_BUTTON_Y)))
                    .isFalse();
            assertThat(demo.onSampleKeyDown(KeyEvent.KEYCODE_MENU, repeat(KeyEvent.KEYCODE_MENU)))
                    .isTrue();
            assertThat(ShadowDialog.getLatestDialog()).isNull();

            final Menu menu = new RoboMenu(demo);
            assertThat(demo.onCreateOptionsMenu(menu)).isTrue();
            assertThat(demo.onPrepareOptionsMenu(menu)).isTrue();
            assertThat(demo.onOptionsItemSelected(new RoboMenuItem(android.R.id.copy))).isFalse();
            assertThat(demo.onOptionsItemSelected(new RoboMenuItem(android.R.id.home))).isTrue();
            assertThat(demo.isFinishing()).isTrue();
        }

        // 2. Carousel preset with hide_chrome hides carousel controls, supports L1/R1 & BUTTON_Y.
        final Intent carouselIntent =
                SampleNavigator.intent(app, SampleDestination.demo(Preset.coastalCarousel))
                        .putExtra(CaptureWalkHarness.EXTRA_HIDE_CHROME, true);
        try (final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(DemoActivity.class, carouselIntent).setup()) {
            final DemoActivity demo = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(demo.<View>findViewById(R.id.carousel_agsl_mask).isShown()).isFalse();
            final MaskedCarouselView.Preset start = demo.coastalCarousel().preset();
            assertThat(
                            demo.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_L1, down(KeyEvent.KEYCODE_BUTTON_L1)))
                    .isTrue();
            assertThat(demo.coastalCarousel().preset()).isNotEqualTo(start);
            assertThat(
                            demo.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_Y, repeat(KeyEvent.KEYCODE_BUTTON_Y)))
                    .isTrue();
            assertThat(
                            demo.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_Y, down(KeyEvent.KEYCODE_BUTTON_Y)))
                    .isTrue();
        }

        // 3. JustifiedPrints onTrimMemory exercises onSampleMemoryPressure().
        final Intent justifiedIntent =
                SampleNavigator.intent(app, SampleDestination.demo(Preset.justifiedPrints));
        try (final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(DemoActivity.class, justifiedIntent).setup()) {
            final DemoActivity demo = controller.get();
            demo.onTrimMemory(Activity.TRIM_MEMORY_UI_HIDDEN);
            assertThat(demo.adpfSink()).isNotNull();
        }

        // 4. Custom vertical options + uncreated destroy.
        final PlaygroundOptions vertical =
                new PlaygroundOptions.Builder().orientation(OrientationOption.vertical).build();
        final Intent customVertical =
                new Intent(app, DemoActivity.class)
                        .putExtra(DemoActivity.EXTRA_OPTIONS, vertical.toBundle());
        try (final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(DemoActivity.class, customVertical).setup()) {
            final DemoActivity demo = controller.get();
            assertThat(demo.<TextView>findViewById(R.id.demo_description).getText().toString())
                    .isNotEmpty();
            assertThat(
                            demo.onSampleKeyDown(
                                    KeyEvent.KEYCODE_BUTTON_R1, down(KeyEvent.KEYCODE_BUTTON_R1)))
                    .isFalse();
        }
        Robolectric.buildActivity(DemoActivity.class).destroy();
    }

    private static KeyEvent down(final int keyCode) {
        return new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
    }

    private static KeyEvent repeat(final int keyCode) {
        return new KeyEvent(0L, 10L, KeyEvent.ACTION_DOWN, keyCode, 1);
    }
}
