// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.widget.CheckBox;
import android.widget.TextView;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class CoastalCarouselTest {

    @Test
    @Config(qualifiers = "w600dp-h700dp-port-mdpi")
    public void defaultCornerRadiusAndAgslToggleUpdateStatusSurviveRecreationAndPresetSwitch() {
        final Intent intent =
                SampleNavigator.intent(
                        RuntimeEnvironment.getApplication(),
                        SampleDestination.demo(Preset.coastalCarousel));
        final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(DemoActivity.class, intent).setup();
        final DemoActivity demo = controller.get();
        final MaskedCarouselView<?> gallery = demo.findViewById(R.id.parchment_view);
        final CheckBox agslToggle = demo.findViewById(R.id.carousel_agsl_mask);
        final TextView maskStatus = demo.findViewById(R.id.carousel_mask_status);
        final TextView presetSwitch = demo.findViewById(R.id.demo_edit_chapter);

        assertThat(gallery.getCardCornerRadius()).isEqualTo(20f);
        assertThat(agslToggle).isNotNull();
        assertThat(agslToggle.isChecked()).isTrue();
        assertThat(gallery.isHardwareShaderMaskingEnabled()).isTrue();
        final String initialStatus = maskStatus.getText().toString();
        assertThat(initialStatus).contains("20dp");

        // Toggle AGSL off -> updates carousel property and status label.
        agslToggle.performClick();
        assertThat(agslToggle.isChecked()).isFalse();
        assertThat(gallery.isHardwareShaderMaskingEnabled()).isFalse();
        assertThat(gallery.isHardwareShaderMaskingActive()).isFalse();
        final String disabledStatus = maskStatus.getText().toString();
        assertThat(disabledStatus).contains("Outline fallback", "20dp");
        assertThat(disabledStatus).isNotEqualTo(initialStatus);

        // Switching preset preserves disabled toggle and status label.
        assertThat(presetSwitch.performClick()).isTrue();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(gallery.getPreset()).isEqualTo(MaskedCarouselView.Preset.MULTI_BROWSE);
        assertThat(agslToggle.isChecked()).isFalse();
        assertThat(gallery.isHardwareShaderMaskingEnabled()).isFalse();
        assertThat(maskStatus.getText().toString()).isEqualTo(disabledStatus);

        // Recreation preserves both preset and AGSL toggle state.
        controller.recreate();
        final DemoActivity restored = controller.get();
        final MaskedCarouselView<?> restoredGallery = restored.findViewById(R.id.parchment_view);
        final CheckBox restoredToggle = restored.findViewById(R.id.carousel_agsl_mask);
        final TextView restoredStatus = restored.findViewById(R.id.carousel_mask_status);
        assertThat(restoredGallery.getPreset()).isEqualTo(MaskedCarouselView.Preset.MULTI_BROWSE);
        assertThat(restoredToggle.isChecked()).isFalse();
        assertThat(restoredGallery.isHardwareShaderMaskingEnabled()).isFalse();
        assertThat(restoredStatus.getText().toString()).isEqualTo(disabledStatus);

        // Toggle back on -> restores enabled state and updates status label.
        restoredToggle.performClick();
        assertThat(restoredToggle.isChecked()).isTrue();
        assertThat(restoredGallery.isHardwareShaderMaskingEnabled()).isTrue();
        assertThat(restoredStatus.getText().toString()).isEqualTo(initialStatus);

        // Exported layout XML includes the 20dp cardCornerRadius attribute.
        restored.findViewById(R.id.demo_show_xml).performClick();
        final Dialog dialog = ShadowDialog.getLatestDialog();
        final String xml = dialog.<TextView>findViewById(R.id.demo_xml).getText().toString();
        assertThat(xml)
                .contains(
                        "MaskedCarouselView",
                        "parchment_carouselPreset=\"multiBrowse\"",
                        "parchment_cardCornerRadius=\"20dp\"");
        dialog.dismiss();
    }

    @Test
    @Config(qualifiers = "w600dp-h700dp-port-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void hardwareAcceleratedCarouselDisplaysActiveAgslStatusAndTogglesToFallback() {
        final Intent intent =
                SampleNavigator.intent(
                        RuntimeEnvironment.getApplication(),
                        SampleDestination.demo(Preset.coastalCarousel));
        final DemoActivity demo =
                Robolectric.buildActivity(DemoActivity.class, intent).setup().get();
        final MaskedCarouselView<?> gallery = demo.findViewById(R.id.parchment_view);
        final CheckBox agslToggle = demo.findViewById(R.id.carousel_agsl_mask);
        final TextView maskStatus = demo.findViewById(R.id.carousel_mask_status);

        if (!gallery.isHardwareAccelerated()) {
            final Object attachInfo = ReflectionHelpers.getField(gallery, "mAttachInfo");
            if (attachInfo != null) {
                ReflectionHelpers.setField(attachInfo, "mHardwareAccelerated", true);
            }
            agslToggle.performClick();
            agslToggle.performClick();
        }
        assertThat(gallery.isHardwareShaderMaskingActive()).isTrue();
        assertThat(maskStatus.getText().toString()).isEqualTo("AGSL SDF · 20dp");

        agslToggle.performClick();
        assertThat(gallery.isHardwareShaderMaskingActive()).isFalse();
        assertThat(maskStatus.getText().toString()).isEqualTo("Outline fallback · 20dp");

        agslToggle.performClick();
        assertThat(gallery.isHardwareShaderMaskingActive()).isTrue();
        assertThat(maskStatus.getText().toString()).isEqualTo("AGSL SDF · 20dp");

        // When an ancestor enters LAYER_TYPE_SOFTWARE and layout runs, status updates truthfully.
        final View container = (View) gallery.getParent();
        container.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        gallery.layout(
                gallery.getLeft(), gallery.getTop(), gallery.getRight() - 1, gallery.getBottom());
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(gallery.isHardwareShaderMaskingActive()).isFalse();
        assertThat(maskStatus.getText().toString()).isEqualTo("Outline (API 33+ HW) · 20dp");
    }

    @Test
    @Config(sdk = 33, qualifiers = "w600dp-h700dp-port-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void maskStatusReflectsUnavailableAgslTruthfullyOnFirstLayout() {
        final Intent intent =
                SampleNavigator.intent(
                        RuntimeEnvironment.getApplication(),
                        SampleDestination.demo(Preset.coastalCarousel));
        final DemoActivity demo =
                Robolectric.buildActivity(DemoActivity.class, intent).setup().get();
        final MaskedCarouselView<?> gallery = demo.findViewById(R.id.parchment_view);
        final CheckBox agslToggle = demo.findViewById(R.id.carousel_agsl_mask);
        final TextView maskStatus = demo.findViewById(R.id.carousel_mask_status);

        if (!gallery.isHardwareAccelerated()) {
            final Object attachInfo = ReflectionHelpers.getField(gallery, "mAttachInfo");
            if (attachInfo != null) {
                ReflectionHelpers.setField(attachInfo, "mHardwareAccelerated", true);
            }
        }
        gallery.layout(
                gallery.getLeft(), gallery.getTop(), gallery.getRight() - 1, gallery.getBottom());
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(agslToggle.isChecked()).isTrue();
        assertThat(gallery.isHardwareShaderMaskingEnabled()).isTrue();
        if (gallery.isHardwareShaderMaskingActive()) {
            assertThat(maskStatus.getText().toString()).isEqualTo("AGSL SDF · 20dp");
        } else {
            assertThat(maskStatus.getText().toString()).isEqualTo("Outline (API 33+ HW) · 20dp");
        }
    }

    @Test
    public void nonCarouselPresetDoesNotInflateCarouselControls() {
        final Intent intent =
                SampleNavigator.intent(
                        RuntimeEnvironment.getApplication(),
                        SampleDestination.demo(Preset.listView));
        final DemoActivity demo =
                Robolectric.buildActivity(DemoActivity.class, intent).setup().get();
        assertThat(demo.<View>findViewById(R.id.carousel_agsl_mask)).isNull();
        assertThat(demo.<View>findViewById(R.id.carousel_mask_status)).isNull();
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void portraitLargeTextFitsCarouselControlsAndVisibleCardsWithoutClipping() {
        assertFitsAtDoubleFontScale();
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void landscapeLargeTextFitsCarouselControlsAndVisibleCardsWithoutClipping() {
        assertFitsAtDoubleFontScale();
    }

    private static void assertFitsAtDoubleFontScale() {
        RuntimeEnvironment.setFontScale(2f);
        final Intent intent =
                SampleNavigator.intent(
                        RuntimeEnvironment.getApplication(),
                        SampleDestination.demo(Preset.coastalCarousel));
        final DemoActivity demo =
                Robolectric.buildActivity(DemoActivity.class, intent).setup().get();
        final CheckBox toggle = demo.findViewById(R.id.carousel_agsl_mask);
        final TextView status = demo.findViewById(R.id.carousel_mask_status);
        final MaskedCarouselView<?> gallery = demo.findViewById(R.id.parchment_view);
        final View parent = (View) toggle.getParent();

        assertTextFits(toggle, parent.getWidth());
        assertTextFits(status, parent.getWidth());
        assertThat(gallery.getWidth()).isPositive();
        assertThat(gallery.getHeight()).isPositive();
        assertThat(gallery.getChildCount()).isPositive();
    }

    private static void assertTextFits(final TextView view, final int parentWidth) {
        assertThat(view.getLayout()).isNotNull();
        final int lines = view.getLayout().getLineCount();
        assertThat(lines).isPositive();
        assertThat(view.getLayout().getLineEnd(lines - 1)).isEqualTo(view.length());
        assertThat(view.getHeight()).isGreaterThanOrEqualTo(view.getLayout().getHeight());
        assertThat(view.getRight()).isLessThanOrEqualTo(parentWidth);
    }
}
