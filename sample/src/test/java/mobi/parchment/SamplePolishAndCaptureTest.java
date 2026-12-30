// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Dialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.host.CaptureWalkHarness;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.Preset;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.demo.CoastalCarousel;
import mobi.parchment.widget.adapterview.CarouselIndicatorView;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.OnItemGestureListener;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
public final class SamplePolishAndCaptureTest {

    @Test
    public void missingOrInvalidIntentExtrasFallBackSafelyAcrossSampleActivities() {
        final Application app = RuntimeEnvironment.getApplication();

        final PlaygroundOptions fromNull = PlaygroundOptions.fromBundle(null);
        assertThat(fromNull.getViewKind()).isEqualTo(ViewKind.listView);

        final Bundle corrupt = new Bundle();
        corrupt.putString("viewKind", "BOGUS_KIND");
        corrupt.putString("orientation", "DIAGONAL");
        corrupt.putString("pattern", "NO_SUCH_PATTERN");
        final PlaygroundOptions fromCorrupt = PlaygroundOptions.fromBundle(corrupt);
        assertThat(fromCorrupt.getViewKind()).isEqualTo(ViewKind.listView);

        final Intent invalidDemo =
                new Intent(app, DemoActivity.class).putExtra("preset", "nonExistentPreset");
        final ActivityController<DemoActivity> demoController =
                Robolectric.buildActivity(DemoActivity.class, invalidDemo).setup();
        assertThat(demoController.get().<View>findViewById(R.id.parchment_view)).isNotNull();
        demoController.destroy();

        final Intent emptyDemo = new Intent(app, DemoActivity.class);
        final ActivityController<DemoActivity> emptyDemoController =
                Robolectric.buildActivity(DemoActivity.class, emptyDemo).setup();
        assertThat(emptyDemoController.get().<View>findViewById(R.id.parchment_view)).isNotNull();
        emptyDemoController.destroy();

        final ActivityController<AtlasSetupActivity> setupController =
                Robolectric.buildActivity(
                                AtlasSetupActivity.class, new Intent(app, AtlasSetupActivity.class))
                        .setup();
        assertThat(setupController.get().<View>findViewById(R.id.custom_preview_pair)).isNotNull();
        setupController.destroy();

        final Intent invalidWalk =
                new Intent(app, ParallaxGalleryActivity.class).putExtra("walk", "UNKNOWN_WALK");
        final ActivityController<ParallaxGalleryActivity> parallaxController =
                Robolectric.buildActivity(ParallaxGalleryActivity.class, invalidWalk).setup();
        assertThat(
                        parallaxController
                                .get()
                                .<TextView>findViewById(R.id.atlas_walk_title)
                                .getText()
                                .toString())
                .isEqualTo(app.getString(AtlasWalk.PASSAGE.mTitle));
        parallaxController.destroy();

        final Intent invalidTopic =
                new Intent(app, CatalogActivity.class).putExtra("topic", "INVALID_TOPIC");
        final ActivityController<CatalogActivity> catalogController =
                Robolectric.buildActivity(CatalogActivity.class, invalidTopic).setup();
        assertThat(catalogController.get().<View>findViewById(R.id.catalog_query).getVisibility())
                .isEqualTo(View.VISIBLE);
        catalogController.destroy();

        final Intent invalidPage =
                new Intent(app, PlaygroundActivity.class).putExtra("page", "INVALID_PAGE");
        final ActivityController<PlaygroundActivity> playgroundController =
                Robolectric.buildActivity(PlaygroundActivity.class, invalidPage).setup();
        assertThat(playgroundController.get().getTitle())
                .isEqualTo(app.getString(R.string.playground_title));
        playgroundController.destroy();
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void spatialGallerySupportsModeIntentExtraAliasesAndPreservesStateOnRecreate() {
        final Application app = RuntimeEnvironment.getApplication();
        final String[][] aliases = {
            {"coverflow", SpatialMode.COVER_FLOW_3D.name()},
            {"wheel", SpatialMode.CYLINDRICAL_WHEEL.name()},
            {"cube", SpatialMode.CARD_CUBE.name()},
            {"book", SpatialMode.BOOK_FLIP.name()},
            {"accordion", SpatialMode.ACCORDION_FOLD.name()},
            {"helix", SpatialMode.HELIX_DEPTH.name()},
            {"deck", SpatialMode.CARD_DECK.name()},
            {"CYLINDRICAL_WHEEL", SpatialMode.CYLINDRICAL_WHEEL.name()},
            {"unknown_alias", SpatialMode.COVER_FLOW_3D.name()},
        };
        for (final String[] pair : aliases) {
            final Intent intent =
                    new Intent(app, SpatialGalleryActivity.class)
                            .putExtra(SpatialGalleryActivity.EXTRA_MODE, pair[0]);
            final ActivityController<SpatialGalleryActivity> controller =
                    Robolectric.buildActivity(SpatialGalleryActivity.class, intent).setup();
            assertThat(controller.get().currentMode().name()).isEqualTo(pair[1]);
            controller.destroy();
        }

        // Recreation must keep user-selected mode instead of re-applying Intent extra.
        final Intent startBook =
                new Intent(app, SpatialGalleryActivity.class)
                        .putExtra(SpatialGalleryActivity.EXTRA_MODE, "book");
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class, startBook).setup();
        assertThat(controller.get().currentMode()).isEqualTo(SpatialMode.BOOK_FLIP);
        controller.get().findViewById(R.id.spatial_mode_helix).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(controller.get().currentMode()).isEqualTo(SpatialMode.HELIX_DEPTH);
        controller.recreate();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(controller.get().currentMode()).isEqualTo(SpatialMode.HELIX_DEPTH);
        controller.destroy();
    }

    @Test
    @Config(qualifiers = "w600dp-h700dp-port-mdpi")
    public void carouselIntentExtrasAndShortLoopConfigureCarouselAndSyncShowXml() {
        final Application app = RuntimeEnvironment.getApplication();
        final Intent intent =
                SampleNavigator.intent(app, SampleDestination.demo(Preset.coastalCarousel))
                        .putExtra(DemoActivity.EXTRA_CAROUSEL_PRESET, "CENTERED_HERO")
                        .putExtra(DemoActivity.EXTRA_CAROUSEL_VERTICAL, true)
                        .putExtra(DemoActivity.EXTRA_CAROUSEL_CIRCULAR, true)
                        .putExtra(DemoActivity.EXTRA_CAROUSEL_AUTOPLAY, true)
                        .putExtra(DemoActivity.EXTRA_CAROUSEL_INDICATOR, "SEGMENTED_BAR")
                        .putExtra(DemoActivity.EXTRA_CAROUSEL_PARALLAX, true)
                        .putExtra(DemoActivity.EXTRA_SHORT_LOOP, true);
        final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(DemoActivity.class, intent).setup();
        final DemoActivity demo = controller.get();
        final MaskedCarouselView<?> gallery = demo.findViewById(R.id.parchment_view);
        final CoastalCarousel carousel = demo.coastalCarousel();

        assertThat(carousel).isNotNull();
        assertThat(carousel.adapter().getCount()).isEqualTo(6);
        assertThat(gallery.getPreset()).isEqualTo(MaskedCarouselView.Preset.CENTERED_HERO);
        assertThat(gallery.isVertical()).isTrue();
        assertThat(gallery.isCircularScroll()).isTrue();
        assertThat(carousel.isAutoPlayEnabled()).isTrue();
        assertThat(carousel.indicatorStyle()).isEqualTo(CarouselIndicatorView.Style.SEGMENTED_BAR);
        assertThat(carousel.isParallaxEnabled()).isTrue();

        demo.findViewById(R.id.demo_show_xml).performClick();
        final Dialog dialog = ShadowDialog.getLatestDialog();
        final String xml = dialog.<TextView>findViewById(R.id.demo_xml).getText().toString();
        assertThat(xml)
                .contains(
                        "parchment_carouselPreset=\"centeredHero\"",
                        "carousel.setVertical(true);",
                        "carousel.setCircularScroll(true);",
                        "carousel.setFocalSnapEnabled(true);",
                        "SEGMENTED_BAR",
                        "autoPlay.attach(carousel);");
        dialog.dismiss();
        controller.destroy();
    }

    @Test
    public void captureWalkHarnessScheduleMatchesManifestFrameCountsAndHidesChrome() {
        assertThat(CaptureWalkHarness.buildScrollSchedule(new int[] {0, 569, 1138}, 52, 18))
                .hasSize(150);
        assertThat(CaptureWalkHarness.buildScrollSchedule(new int[] {0, 800, 1600, 2400}, 34, 13))
                .hasSize(148);
        assertThat(
                        CaptureWalkHarness.buildScrollSchedule(
                                new int[] {0, 616, 1232, 1848, 2464, 3080, 3696}, 29, 9))
                .hasSize(233);
        assertThat(CaptureWalkHarness.buildScrollSchedule(new int[] {0, 1192, 2192, 3384}, 46, 16))
                .hasSize(195);
        assertThat(CaptureWalkHarness.buildScrollSchedule(new int[] {0, 1068}, 74, 22))
                .hasSize(108);
        assertThat(CaptureWalkHarness.buildScrollSchedule(new int[] {1200, 2010, 2870}, 49, 8))
                .hasSize(119);
        assertThat(CaptureWalkHarness.buildScrollSchedule(new int[] {0, 662, 1616}, 49, 15))
                .hasSize(136);
        assertThat(CaptureWalkHarness.buildCardDeckSchedule(20, 8)).isNotEmpty();

        final Application app = RuntimeEnvironment.getApplication();
        final Intent hideChromeIntent =
                new Intent(app, SpatialGalleryActivity.class)
                        .putExtra(SpatialGalleryActivity.EXTRA_MODE, "deck")
                        .putExtra(CaptureWalkHarness.EXTRA_HIDE_CHROME, true);
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class, hideChromeIntent).setup();
        final SpatialGalleryActivity activity = controller.get();
        assertThat(activity.<View>findViewById(R.id.spatial_status).getVisibility())
                .isEqualTo(View.GONE);
        assertThat(activity.<View>findViewById(R.id.spatial_mode_strip).getVisibility())
                .isEqualTo(View.GONE);
        assertThat(activity.<View>findViewById(R.id.spatial_deck_controls).getVisibility())
                .isEqualTo(View.GONE);
        assertThat(activity.getActionBar().isShowing()).isFalse();
        controller.destroy();
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h720dp-mdpi")
    public void editorialCollapsingHeroReclaimsHeightWithoutLeavingBlankHole() {
        final ActivityController<EditorialIssueActivity> controller =
                Robolectric.buildActivity(EditorialIssueActivity.class).setup();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        final EditorialIssueActivity activity = controller.get();
        final View heroSlot = activity.findViewById(R.id.editorial_hero_slot);
        final View primaryControls = activity.findViewById(R.id.editorial_controls_primary);
        final ListView<?> list = activity.findViewById(R.id.parchment_view);
        final int expandedSlotHeight = heroSlot.getLayoutParams().height;
        final int expandedControlsTop = primaryControls.getTop();

        assertThat(expandedSlotHeight).isPositive();

        assertThat(list.scrollByPixels(140)).isEqualTo(140);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));

        assertThat(heroSlot.getLayoutParams().height).isZero();
        assertThat(
                        ((android.view.ViewGroup.MarginLayoutParams) heroSlot.getLayoutParams())
                                .bottomMargin)
                .isZero();
        assertThat(primaryControls.getTop()).isLessThan(expandedControlsTop);
        controller.destroy();
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w360dp-h640dp-mdpi")
    public void rtlSpatialBadgesStayPhysicallyAlignedAndArchiveSwipeMirrors() {
        final ActivityController<SpatialGalleryActivity> spatialController =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        final SpatialGalleryActivity spatial = spatialController.get();
        final FrameLayout.LayoutParams likeParams =
                (FrameLayout.LayoutParams)
                        spatial.findViewById(R.id.spatial_badge_like).getLayoutParams();
        final FrameLayout.LayoutParams nopeParams =
                (FrameLayout.LayoutParams)
                        spatial.findViewById(R.id.spatial_badge_nope).getLayoutParams();
        assertThat(likeParams.gravity & Gravity.HORIZONTAL_GRAVITY_MASK).isEqualTo(Gravity.LEFT);
        assertThat(nopeParams.gravity & Gravity.HORIZONTAL_GRAVITY_MASK).isEqualTo(Gravity.RIGHT);

        // Card Deck stage resize re-centers without throwing.
        spatial.findViewById(R.id.spatial_mode_deck).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        spatial.findViewById(R.id.spatial_stage).layout(0, 0, 420, 520);
        assertThat(spatial.activeHost().getFirstVisiblePosition()).isZero();
        spatialController.destroy();

        final ActivityController<ArchivePrintsActivity> archiveController =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup();
        final ArchivePrintsActivity archive = archiveController.get();
        final ListView<?> list = archive.findViewById(R.id.parchment_view);
        list.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        final OnItemGestureListener gestures = (OnItemGestureListener) list.getAdapter();
        assertThat(gestures.canSwipe(0, View.FOCUS_RIGHT)).isTrue();
        assertThat(gestures.canSwipe(0, View.FOCUS_LEFT)).isFalse();
        assertThat(gestures.onSwipe(0, View.FOCUS_RIGHT)).isTrue();
        assertThat(gestures.canSwipe(0, View.FOCUS_LEFT)).isTrue();
        assertThat(gestures.canSwipe(0, View.FOCUS_RIGHT)).isFalse();
        archiveController.destroy();
    }

    @Test
    public void catalogSearchTermsMapPinchFoldToPrintSelectionAndCarouselFeaturesToCarousel() {
        final CatalogActivity index = GalleryDriver.search().get();
        final EditText query = index.findViewById(R.id.catalog_query);
        query.setText("pinch zoom fold hinge lasso");
        assertThat(GalleryDriver.titles(index)).containsExactly("Print selection");

        query.setText("centered hero uncontained vertical autoplay agsl");
        assertThat(GalleryDriver.titles(index)).containsExactly("Coastal carousel");
    }
}
