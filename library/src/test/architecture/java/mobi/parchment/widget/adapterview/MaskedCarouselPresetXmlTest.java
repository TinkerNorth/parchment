// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.widget.Adapter;
import mobi.parchment.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.AttributeSetBuilderImpl;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class MaskedCarouselPresetXmlTest {

    @Test
    public void defaultCarouselPresetIsHeroWhenAttributeIsOmitted() {
        final Context context = RuntimeEnvironment.getApplication();
        final MaskedCarouselView<Adapter> withoutAttrs = new MaskedCarouselView<>(context);
        assertEquals(MaskedCarouselView.Preset.HERO, withoutAttrs.getPreset());

        final AttributeSet emptyAttrs = new PresetAttributeSetBuilder(context).build();
        final MaskedCarouselView<Adapter> withEmptyAttrs =
                new MaskedCarouselView<>(context, emptyAttrs);
        assertEquals(MaskedCarouselView.Preset.HERO, withEmptyAttrs.getPreset());

        final MaskedCarouselView<Adapter> withEmptyAttrsAndStyle =
                new MaskedCarouselView<>(context, emptyAttrs, 0);
        assertEquals(MaskedCarouselView.Preset.HERO, withEmptyAttrsAndStyle.getPreset());
    }

    @Test
    public void allFiveCarouselPresetXmlEnumsResolveToExpectedPresets() {
        final Context context = RuntimeEnvironment.getApplication();
        final PresetCase[] cases =
                new PresetCase[] {
                    new PresetCase("hero", 0, MaskedCarouselView.Preset.HERO),
                    new PresetCase("multiBrowse", 1, MaskedCarouselView.Preset.MULTI_BROWSE),
                    new PresetCase("centeredHero", 2, MaskedCarouselView.Preset.CENTERED_HERO),
                    new PresetCase("uncontained", 3, MaskedCarouselView.Preset.UNCONTAINED),
                    new PresetCase("fullScreen", 4, MaskedCarouselView.Preset.FULL_SCREEN)
                };

        for (final PresetCase presetCase : cases) {
            final AttributeSet attrs = buildPresetAttributes(context, presetCase.mXmlName);
            final TypedArray values =
                    context.obtainStyledAttributes(attrs, R.styleable.MaskedCarouselView);
            try {
                final int rawValue =
                        values.getInt(R.styleable.MaskedCarouselView_parchment_carouselPreset, -1);
                assertEquals(
                        "Unexpected XML enum integer for " + presetCase.mXmlName,
                        presetCase.mExpectedXmlValue,
                        rawValue);
            } finally {
                values.recycle();
            }

            final MaskedCarouselView<Adapter> twoArgView = new MaskedCarouselView<>(context, attrs);
            assertEquals(
                    "Unexpected 2-arg preset for " + presetCase.mXmlName,
                    presetCase.mExpectedPreset,
                    twoArgView.getPreset());

            final MaskedCarouselView<Adapter> threeArgView =
                    new MaskedCarouselView<>(context, attrs, 0);
            assertEquals(
                    "Unexpected 3-arg preset for " + presetCase.mXmlName,
                    presetCase.mExpectedPreset,
                    threeArgView.getPreset());
        }
    }

    private static AttributeSet buildPresetAttributes(
            final Context context, final String presetXmlName) {
        final PresetAttributeSetBuilder builder = new PresetAttributeSetBuilder(context);
        builder.putPreset(presetXmlName);
        return builder.build();
    }

    private static final class PresetCase {
        private final String mXmlName;
        private final int mExpectedXmlValue;
        private final MaskedCarouselView.Preset mExpectedPreset;

        private PresetCase(
                final String xmlName,
                final int expectedXmlValue,
                final MaskedCarouselView.Preset expectedPreset) {
            mXmlName = xmlName;
            mExpectedXmlValue = expectedXmlValue;
            mExpectedPreset = expectedPreset;
        }
    }

    private static final class PresetAttributeSetBuilder extends AttributeSetBuilderImpl {
        private PresetAttributeSetBuilder(final Context context) {
            super(new ArscResourceResolver(context));
        }

        private void putPreset(final String xmlValue) {
            addAttribute(R.attr.parchment_carouselPreset, xmlValue);
        }
    }
}
