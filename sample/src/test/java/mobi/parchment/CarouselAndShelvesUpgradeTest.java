// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.os.Looper;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.generated.CoastalCarouselPrintFactory;
import mobi.parchment.generated.CoastalShelfPrintFactory;
import mobi.parchment.generated.ListItemGridPatternViewPictureFactory;
import mobi.parchment.generated.ListItemGridViewPictureFactory;
import mobi.parchment.generated.ListItemHorizontalPictureFactory;
import mobi.parchment.generated.ListItemVerticalPictureFactory;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.playground.PlaygroundXml;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.demo.CoastalCarousel;
import mobi.parchment.ui.feature.demo.CoastalShelves;
import mobi.parchment.ui.widget.CoastAdapter;
import mobi.parchment.widget.adapterview.CarouselIndicatorView;
import mobi.parchment.widget.adapterview.GridPinchZoomController;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.fakes.RoboMenu;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
public final class CarouselAndShelvesUpgradeTest {

    @Test
    public void coastAdapterWiresAllSixCompiledFactories() {
        assertThat(CoastAdapter.factoryForLayout(R.layout.list_item_horizontal_picture))
                .isSameAs(ListItemHorizontalPictureFactory.INSTANCE);
        assertThat(CoastAdapter.factoryForLayout(R.layout.list_item_vertical_picture))
                .isSameAs(ListItemVerticalPictureFactory.INSTANCE);
        assertThat(CoastAdapter.factoryForLayout(R.layout.list_item_gridview_picture))
                .isSameAs(ListItemGridViewPictureFactory.INSTANCE);
        assertThat(CoastAdapter.factoryForLayout(R.layout.list_item_gridpatternview_picture))
                .isSameAs(ListItemGridPatternViewPictureFactory.INSTANCE);
        assertThat(CoastAdapter.factoryForLayout(R.layout.coastal_carousel_print))
                .isSameAs(CoastalCarouselPrintFactory.INSTANCE);
        assertThat(CoastAdapter.factoryForLayout(R.layout.coastal_shelf_print))
                .isSameAs(CoastalShelfPrintFactory.INSTANCE);
    }

    @Test
    @Config(qualifiers = "w600dp-h700dp-port-mdpi")
    public void carouselSupportsAllFivePresetsIndicatorAndXmlExport() {
        final Intent intent =
                SampleNavigator.intent(
                        RuntimeEnvironment.getApplication(),
                        SampleDestination.demo(Preset.coastalCarousel));
        final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(DemoActivity.class, intent).setup();
        final DemoActivity demo = controller.get();
        final MaskedCarouselView<?> gallery = demo.findViewById(R.id.parchment_view);
        final CarouselIndicatorView indicator = demo.findViewById(R.id.carousel_indicator);
        final CoastalCarousel carousel = demo.coastalCarousel();

        assertThat(carousel).isNotNull();
        assertThat(carousel.adapter().viewFactory()).isSameAs(CoastalCarouselPrintFactory.INSTANCE);
        assertThat(indicator).isNotNull();
        assertThat(indicator.getPageCount()).isEqualTo(carousel.adapter().getCount());
        assertThat(gallery.isGpuWorkloadHintsEnabled()).isTrue();
        assertThat(gallery.isTouchPredictionEnabled()).isTrue();
        assertThat(gallery.getWorkloadHintSink()).isSameAs(demo.adpfSink());

        final MaskedCarouselView.Preset[] presets = MaskedCarouselView.Preset.values();
        final String[] expectedXmlValues = {
            "hero", "multiBrowse", "centeredHero", "uncontained", "fullScreen"
        };
        for (int index = 0; index < presets.length; index++) {
            shadowOf(demo).clickMenuItem(R.id.demo_carousel_preset);
            shadowOf(Looper.getMainLooper()).idle();
            final Dialog dialog = ShadowDialog.getLatestDialog();
            assertThat(dialog).isInstanceOf(AlertDialog.class);
            final android.widget.ListView listView = ((AlertDialog) dialog).getListView();
            listView.performItemClick(null, index, index);
            shadowOf(Looper.getMainLooper()).idle();

            assertThat(gallery.getPreset()).isEqualTo(presets[index]);
            final String xml = PlaygroundXml.carousel(demo.getResources(), presets[index]);
            assertThat(xml)
                    .contains("parchment_carouselPreset=\"" + expectedXmlValues[index] + "\"");
        }

        // Select CENTERED_HERO and verify it survives recreation.
        carousel.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
        controller.recreate();
        final DemoActivity restored = controller.get();
        final MaskedCarouselView<?> restoredGallery = restored.findViewById(R.id.parchment_view);
        assertThat(restoredGallery.getPreset()).isEqualTo(MaskedCarouselView.Preset.CENTERED_HERO);

        controller.destroy();
        assertThat(restoredGallery.getWorkloadHintSink()).isNull();
        assertThat(restored.adpfSink()).isNull();
    }

    @Test
    @Config(qualifiers = "w600dp-h700dp-port-mdpi")
    public void carouselMenuTogglesVerticalCircularAutoPlayStylesTapFocusAndParallax() {
        final Intent intent =
                SampleNavigator.intent(
                        RuntimeEnvironment.getApplication(),
                        SampleDestination.demo(Preset.coastalCarousel));
        final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(DemoActivity.class, intent).setup();
        final DemoActivity demo = controller.get();
        final MaskedCarouselView<?> gallery = demo.findViewById(R.id.parchment_view);
        final CarouselIndicatorView indicator = demo.findViewById(R.id.carousel_indicator);
        final CoastalCarousel carousel = demo.coastalCarousel();

        // Vertical orientation toggle
        assertThat(gallery.isVertical()).isFalse();
        shadowOf(demo).clickMenuItem(R.id.demo_carousel_vertical);
        assertThat(gallery.isVertical()).isTrue();
        shadowOf(demo).clickMenuItem(R.id.demo_carousel_vertical);
        assertThat(gallery.isVertical()).isFalse();

        // Circular wraparound toggle
        assertThat(gallery.isCircularScroll()).isFalse();
        shadowOf(demo).clickMenuItem(R.id.demo_carousel_circular);
        assertThat(gallery.isCircularScroll()).isTrue();
        assertThat(indicator.isCircular()).isTrue();

        // Cycle through all 4 indicator styles
        assertThat(indicator.getStyle()).isEqualTo(CarouselIndicatorView.Style.WORM);
        shadowOf(demo).clickMenuItem(R.id.demo_carousel_indicator_style);
        assertThat(indicator.getStyle()).isEqualTo(CarouselIndicatorView.Style.EXPANDING_PILL);
        shadowOf(demo).clickMenuItem(R.id.demo_carousel_indicator_style);
        assertThat(indicator.getStyle()).isEqualTo(CarouselIndicatorView.Style.SCROLLING_DOTS);
        shadowOf(demo).clickMenuItem(R.id.demo_carousel_indicator_style);
        assertThat(indicator.getStyle()).isEqualTo(CarouselIndicatorView.Style.SEGMENTED_BAR);
        shadowOf(demo).clickMenuItem(R.id.demo_carousel_indicator_style);
        assertThat(indicator.getStyle()).isEqualTo(CarouselIndicatorView.Style.WORM);

        // Auto-play toggle attaches and feeds indicator segment progress and active note
        final TextView status = demo.findViewById(R.id.demo_status);
        assertThat(carousel.autoPlayController().isAttached()).isFalse();
        shadowOf(demo).clickMenuItem(R.id.demo_carousel_autoplay);
        assertThat(carousel.isAutoPlayEnabled()).isTrue();
        assertThat(carousel.autoPlayController().isAttached()).isTrue();
        assertThat(carousel.autoPlayController().getOnAutoPlayProgressListener()).isNotNull();
        carousel.autoPlayController().getOnAutoPlayProgressListener().onAutoPlayProgress(1, 0.45f);
        assertThat(indicator.getSegmentProgress()).isCloseTo(0.45f, within(0.01f));
        assertThat(carousel.lastAutoPlayPosition()).isEqualTo(1);
        assertThat(status.getText().toString()).isEqualTo(carousel.adapter().noteAt(1));
        shadowOf(demo).clickMenuItem(R.id.demo_carousel_autoplay);
        assertThat(carousel.isAutoPlayEnabled()).isFalse();
        assertThat(carousel.autoPlayController().isAttached()).isFalse();
        assertThat(carousel.lastAutoPlayPosition()).isEqualTo(-1);
        assertThat(indicator.getSegmentProgress()).isZero();

        // Tap-to-focus toggle
        assertThat(gallery.isTapToFocusEnabled()).isFalse();
        shadowOf(demo).clickMenuItem(R.id.demo_carousel_tap_focus);
        assertThat(gallery.isTapToFocusEnabled()).isTrue();

        // Parallax + mask listener + focal snap toggle
        assertThat(gallery.getItemMaskParallaxFactor()).isCloseTo(0.5f, within(0.01f));
        assertThat(gallery.isFocalSnapEnabled()).isFalse();
        assertThat(gallery.getOnCarouselItemMaskListener()).isNull();
        shadowOf(demo).clickMenuItem(R.id.demo_carousel_parallax);
        assertThat(gallery.getItemMaskParallaxFactor()).isCloseTo(1.0f, within(0.01f));
        assertThat(gallery.isFocalSnapEnabled()).isTrue();
        final MaskedCarouselView.OnCarouselItemMaskListener maskListener =
                gallery.getOnCarouselItemMaskListener();
        assertThat(maskListener).isNotNull();
        final int focalPos = gallery.getCurrentFocalPosition();
        final View sampleCard = gallery.getChildAt(0);
        final View sampleNote = sampleCard.findViewById(R.id.coastal_note);
        maskListener.onCarouselItemMaskChanged(
                gallery, sampleCard, focalPos, 0.6f, 0.85f, 180, 300);
        assertThat(sampleNote.getAlpha()).isCloseTo(0.6f, within(0.01f));
        assertThat(status.getText().toString()).isEqualTo("Mask 60% (180/300 px) · Focal 85%");
        assertThat(carousel.maskCallbackCount()).isPositive();

        // Survives recreation
        shadowOf(demo).clickMenuItem(R.id.demo_carousel_indicator_style);
        controller.recreate();
        final DemoActivity restored = controller.get();
        final MaskedCarouselView<?> restoredGallery = restored.findViewById(R.id.parchment_view);
        final CarouselIndicatorView restoredIndicator =
                restored.findViewById(R.id.carousel_indicator);
        assertThat(restoredGallery.isCircularScroll()).isTrue();
        assertThat(restoredGallery.isTapToFocusEnabled()).isTrue();
        assertThat(restoredGallery.isFocalSnapEnabled()).isTrue();
        assertThat(restoredGallery.getItemMaskParallaxFactor()).isCloseTo(1.0f, within(0.01f));
        assertThat(restoredIndicator.getStyle())
                .isEqualTo(CarouselIndicatorView.Style.EXPANDING_PILL);

        // Toggle parallax off cleanly restores defaults and note alphas
        shadowOf(restored).clickMenuItem(R.id.demo_carousel_parallax);
        assertThat(restoredGallery.getItemMaskParallaxFactor()).isCloseTo(0.5f, within(0.01f));
        assertThat(restoredGallery.isFocalSnapEnabled()).isFalse();
        assertThat(restoredGallery.getOnCarouselItemMaskListener()).isNull();
        assertThat(restoredGallery.getChildAt(0).findViewById(R.id.coastal_note).getAlpha())
                .isCloseTo(1.0f, within(0.01f));

        // Destroy detaches auto-play and indicator cleanly
        shadowOf(restored).clickMenuItem(R.id.demo_carousel_autoplay);
        final CoastalCarousel restoredCarousel = restored.coastalCarousel();
        assertThat(restoredCarousel.autoPlayController().isAttached()).isTrue();
        controller.destroy();
        assertThat(restoredCarousel.autoPlayController().isAttached()).isFalse();
    }

    @Test
    @Config(qualifiers = "w393dp-h873dp-port-mdpi")
    public void masonryDemoHidesCarouselMenuAndAttachesPinchZoomWithTwoInitialLanes() {
        final Intent intent =
                SampleNavigator.intent(
                        RuntimeEnvironment.getApplication(),
                        SampleDestination.demo(Preset.masonryPrints));
        final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(DemoActivity.class, intent).setup();
        final DemoActivity demo = controller.get();
        final MasonryGridView<?> masonry = demo.findViewById(R.id.parchment_view);
        final GridPinchZoomController pinchZoom = demo.pinchZoomController();

        assertThat(masonry.getLaneCount()).isEqualTo(2);
        assertThat(pinchZoom).isNotNull();
        assertThat(pinchZoom.getCurrentColumnCount()).isEqualTo(2);
        assertThat(pinchZoom.zoomOut()).isTrue();
        assertThat(masonry.getLaneCount()).isEqualTo(3);
        assertThat(pinchZoom.zoomIn()).isTrue();
        assertThat(masonry.getLaneCount()).isEqualTo(2);

        final Menu menu = new RoboMenu(demo);
        assertThat(demo.onCreateOptionsMenu(menu)).isTrue();
        assertThat(menu.findItem(R.id.demo_carousel_preset).isVisible()).isFalse();
        assertThat(menu.findItem(R.id.demo_carousel_vertical).isVisible()).isFalse();
        assertThat(menu.findItem(R.id.demo_carousel_circular).isVisible()).isFalse();
        assertThat(menu.findItem(R.id.demo_carousel_autoplay).isVisible()).isFalse();
        assertThat(menu.findItem(R.id.demo_carousel_indicator_style).isVisible()).isFalse();
        assertThat(menu.findItem(R.id.demo_carousel_tap_focus).isVisible()).isFalse();
        assertThat(menu.findItem(R.id.demo_carousel_parallax).isVisible()).isFalse();

        controller.destroy();
        assertThat(demo.pinchZoomController()).isNull();
        assertThat(masonry.getWorkloadHintSink()).isNull();
        assertThat(demo.adpfSink()).isNull();
    }

    @Test
    @Config(qualifiers = "w393dp-h873dp-port-mdpi")
    public void coastalShelvesUsesCompiledFactoryWarmsPoolAndInstallsMagneticSnapAndHaptics() {
        final Intent intent =
                SampleNavigator.intent(
                        RuntimeEnvironment.getApplication(),
                        SampleDestination.demo(Preset.coastalShelves));
        final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(DemoActivity.class, intent).setup();
        final DemoActivity demo = controller.get();
        shadowOf(Looper.getMainLooper()).idle();

        final CoastalShelves shelves = demo.coastalShelves();
        assertThat(shelves).isNotNull();
        assertThat(shelves.photosAdapter().viewFactory())
                .isSameAs(CoastalShelfPrintFactory.INSTANCE);
        assertThat(shelves.sharedPool()).isNotNull();

        final ListView<?> outer = demo.findViewById(R.id.parchment_view);
        assertThat(outer.getChildCount()).isPositive();
        final ListView<?> firstShelf = innerShelf(outer.getChildAt(0));
        assertThat(firstShelf.getMagneticSnapPolicy()).isEqualTo(shelves.magneticSnapPolicy());
        assertThat(firstShelf.getHapticDetentConfig()).isEqualTo(HapticDetentConfig.defaults());
        final TextView summary = demo.findViewById(R.id.demo_status);
        assertThat(summary.getText().toString()).contains("shelves");

        controller.destroy();
        assertThat(outer.getWorkloadHintSink()).isNull();
        assertThat(demo.adpfSink()).isNull();
    }

    private static ListView<?> innerShelf(final View row) {
        final ViewGroup group = (ViewGroup) row;
        for (int index = 0; index < group.getChildCount(); index++) {
            final View child = group.getChildAt(index);
            if (child instanceof ListView) {
                return (ListView<?>) child;
            }
        }
        throw new AssertionError("Missing nested horizontal shelf ListView");
    }
}
