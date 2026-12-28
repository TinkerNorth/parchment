// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.playground;

import android.content.res.Resources;
import android.util.TypedValue;
import java.util.Locale;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.CarouselIndicatorView;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;

public final class PlaygroundXml {

    private static final String INDENT = "    ";
    private static final String ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android";
    private static final String PARCHMENT_NAMESPACE = "http://schemas.android.com/apk/res-auto";
    private static final String PARCHMENT_PREFIX = "parchment:parchment_";
    private static final String MATCH_PARENT = "match_parent";
    private static final String TRUE = "true";
    private static final String DP = "dp";
    private static final String COLOUR_FORMAT = "#%08x";
    private static final String CLOSING_TAG = " />";
    private static final String PATTERN_COMMENT_START =
            "<!-- The pattern groups are added in code; see PatternOption.";
    private static final String PATTERN_COMMENT_END = " -->";

    private PlaygroundXml() {}

    public static String of(final PlaygroundOptions options, final Resources resources) {
        return of(options, resources, null);
    }

    public static String of(
            final PlaygroundOptions options, final Resources resources, final Preset preset) {
        if (preset == Preset.coastalCarousel) return carousel(resources, false);
        if (preset != null && preset.usesPhotoRatios()) return photoGrid(preset, resources);
        final StringBuilder xml = new StringBuilder();
        appendOpeningTag(xml, options.getViewKind().getXmlTag());
        appendSharedAttributes(xml, options, resources);
        if (preset == Preset.circularScroll) flag(xml, "alignCircularItems", true);
        appendGridAttributes(xml, options, resources);
        appendGridPatternAttributes(xml, options, resources);
        xml.append(CLOSING_TAG);
        if (preset == Preset.pinnedGalleryTitles)
            xml.append(
                    "\n"
                            + "<!-- Each section uses"
                            + " SectionLayout.grid(2).withPinnedHeader(titleHeightPx). -->");
        if (preset == Preset.chapterFieldGuide) {
            xml.append(
                    "\n"
                            + "<!-- The four-column chapter uses withHeader, withFooter and"
                            + " withDecoration. -->");
        } else if (preset == Preset.coastalShelves) {
            xml.append(
                    "\n<!-- Each row contains a horizontal ListView. CoastalShelves binds it"
                            + " to a stable shelf ID with ShelfStateStore.bind. -->");
        } else if (preset == Preset.gallerySections) {
            xml.append(
                    "\n"
                        + "<!-- GallerySections installs full-width rows, a two-column grid and a"
                        + " mosaic with setSectionLayoutLookup. -->");
        } else if (options.getViewKind() == ViewKind.gridPatternView) {
            xml.append('\n')
                    .append(PATTERN_COMMENT_START)
                    .append(options.getPattern().name())
                    .append(PATTERN_COMMENT_END);
        }
        return xml.toString();
    }

    public static String carousel(final Resources resources, final boolean multi) {
        return carousel(
                resources,
                multi ? MaskedCarouselView.Preset.MULTI_BROWSE : MaskedCarouselView.Preset.HERO);
    }

    public static String carousel(
            final Resources resources, final MaskedCarouselView.Preset preset) {
        return carousel(
                resources,
                preset,
                false,
                false,
                true,
                false,
                false,
                false,
                CarouselIndicatorView.Style.WORM);
    }

    public static String carousel(
            final Resources resources,
            final MaskedCarouselView.Preset preset,
            final boolean vertical,
            final boolean circular,
            final boolean agslMaskEnabled,
            final boolean tapToFocus,
            final boolean parallax,
            final boolean autoPlay,
            final CarouselIndicatorView.Style indicatorStyle) {
        final StringBuilder xml = new StringBuilder();
        appendOpeningTag(xml, MaskedCarouselView.class.getName());
        parchment(xml, "carouselPreset", carouselPresetValue(preset));
        parchment(xml, "preferredCardWidth", dp(resources, R.dimen.carousel_preferred_width));
        parchment(
                xml,
                "cellSpacing",
                dp(
                        resources,
                        Preset.coastalCarousel
                                .getOptions()
                                .getCellSpacing()
                                .getDimensionResourceId()));
        parchment(xml, "cardCornerRadius", dp(resources, R.dimen.carousel_card_corner_radius));
        xml.append(CLOSING_TAG);
        final StringBuilder codeConfig = new StringBuilder();
        if (vertical) appendStatement(codeConfig, "carousel.setVertical(true);");
        if (circular) appendStatement(codeConfig, "carousel.setCircularScroll(true);");
        if (!agslMaskEnabled) {
            appendStatement(codeConfig, "carousel.setHardwareShaderMaskingEnabled(false);");
        }
        if (tapToFocus) appendStatement(codeConfig, "carousel.setTapToFocusEnabled(true);");
        if (parallax) {
            appendStatement(
                    codeConfig,
                    "carousel.setItemMaskParallaxFactor(1.0f);"
                            + " carousel.setFocalSnapEnabled(true);");
        }
        if (indicatorStyle != null && indicatorStyle != CarouselIndicatorView.Style.WORM) {
            appendStatement(
                    codeConfig,
                    "indicator.setStyle(CarouselIndicatorView.Style."
                            + indicatorStyle.name()
                            + ");");
        }
        if (autoPlay) appendStatement(codeConfig, "autoPlay.attach(carousel);");
        if (codeConfig.length() > 0) {
            xml.append("\n<!-- ").append(codeConfig).append(" -->");
        }
        return xml.toString();
    }

    private static void appendStatement(final StringBuilder builder, final String statement) {
        if (builder.length() > 0) builder.append(' ');
        builder.append(statement);
    }

    private static String carouselPresetValue(final MaskedCarouselView.Preset preset) {
        switch (preset) {
            case MULTI_BROWSE:
                return "multiBrowse";
            case CENTERED_HERO:
                return "centeredHero";
            case UNCONTAINED:
                return "uncontained";
            case FULL_SCREEN:
                return "fullScreen";
            case HERO:
            default:
                return "hero";
        }
    }

    private static String photoGrid(final Preset preset, final Resources resources) {
        final PlaygroundOptions options = preset.getOptions();
        final StringBuilder xml = new StringBuilder();
        if (preset == Preset.justifiedPrints) {
            appendOpeningTag(xml, JustifiedGridView.class.getName());
            parchment(xml, "targetRowHeight", dp(resources, R.dimen.justified_print_row_height));
        } else {
            appendOpeningTag(xml, MasonryGridView.class.getName());
            parchment(xml, "numberOfViewsPerCell", options.getViewsPerCell().getXmlValue());
        }
        parchment(
                xml,
                "cellSpacing",
                dp(resources, options.getCellSpacing().getDimensionResourceId()));
        xml.append(CLOSING_TAG);
        return xml.toString();
    }

    private static void appendOpeningTag(final StringBuilder xml, final String tag) {
        xml.append('<').append(tag);
        attribute(xml, "xmlns:android", ANDROID_NAMESPACE);
        attribute(xml, "xmlns:parchment", PARCHMENT_NAMESPACE);
        attribute(xml, "android:layout_width", MATCH_PARENT);
        attribute(xml, "android:layout_height", MATCH_PARENT);
    }

    private static void appendSharedAttributes(
            final StringBuilder xml, final PlaygroundOptions options, final Resources resources) {
        final int cellSpacingDimension = options.getCellSpacing().getDimensionResourceId();
        parchment(xml, "orientation", options.getOrientation().name());
        parchment(xml, "cellSpacing", dp(resources, cellSpacingDimension));
        parchment(xml, "snapPosition", options.getSnapPosition().name());
        flag(xml, "snapToPosition", options.isSnapToPosition());
        flag(xml, "reverseLayout", options.reverseLayout());
        flag(xml, "stackFromEnd", options.stackFromEnd());
        flag(xml, "useLogicalDirection", options.useLogicalDirection());
        flag(xml, "isCircularScroll", options.isCircularScroll());
        flag(xml, "isViewPager", options.isViewPager());
        appendEffectiveAttributes(xml, options);
        if (options.hasDivider()) {
            appendDividerAttributes(xml, resources);
        }
    }

    private static void appendEffectiveAttributes(
            final StringBuilder xml, final PlaygroundOptions options) {
        final boolean intervalHasAnEffect = PlaygroundRules.viewPagerIntervalHasAnEffect(options);
        final boolean selectOnSnapHasAnEffect = PlaygroundRules.selectOnSnapHasAnEffect(options);
        final boolean selectWhileScrollingHasAnEffect =
                PlaygroundRules.selectWhileScrollingHasAnEffect(options);
        final boolean scrollWithinContentHasAnEffect =
                PlaygroundRules.scrollWithinContentHasAnEffect(options);
        final boolean printsSelectOnSnap = options.selectOnSnap() && selectOnSnapHasAnEffect;
        final boolean printsSelectWhileScrolling =
                options.selectWhileScrolling() && selectWhileScrollingHasAnEffect;
        final boolean printsScrollWithinContent =
                options.scrollWithinContent() && scrollWithinContentHasAnEffect;
        if (intervalHasAnEffect) {
            parchment(xml, "viewPagerInterval", options.getViewPagerInterval().getXmlValue());
        }
        flag(xml, "selectOnSnap", printsSelectOnSnap);
        flag(xml, "selectWhileScrolling", printsSelectWhileScrolling);
        flag(xml, "scrollWithinContent", printsScrollWithinContent);
    }

    private static void appendDividerAttributes(
            final StringBuilder xml, final Resources resources) {
        parchment(xml, "divider", colour(resources, R.color.cell_divider));
        parchment(
                xml, "dividerSize", dp(resources, R.dimen.activity_sample_parchment_divider_size));
    }

    private static void appendGridAttributes(
            final StringBuilder xml, final PlaygroundOptions options, final Resources resources) {
        final boolean isGridView = options.getViewKind() == ViewKind.gridView;
        if (isGridView) {
            if (options.hasAdaptiveLanes()) {
                parchment(xml, "minLaneSize", dp(resources, R.dimen.playground_min_lane_size));
            } else {
                parchment(xml, "numberOfViewsPerCell", options.getViewsPerCell().getXmlValue());
            }
            parchment(xml, "gravity", options.getGravity().name());
        }
    }

    private static void appendGridPatternAttributes(
            final StringBuilder xml, final PlaygroundOptions options, final Resources resources) {
        final boolean isGridPatternView = options.getViewKind() == ViewKind.gridPatternView;
        if (isGridPatternView) {
            parchment(xml, "ratio", ratio(resources, options.getRatio().getFloatResourceId()));
        }
    }

    private static void flag(final StringBuilder xml, final String name, final boolean isOn) {
        if (isOn) {
            parchment(xml, name, TRUE);
        }
    }

    private static void parchment(final StringBuilder xml, final String name, final String value) {
        attribute(xml, PARCHMENT_PREFIX + name, value);
    }

    private static void attribute(final StringBuilder xml, final String name, final String value) {
        xml.append('\n').append(INDENT).append(name).append("=\"").append(value).append('"');
    }

    private static String dp(final Resources resources, final int dimensionResourceId) {
        final float pixels = resources.getDimension(dimensionResourceId);
        final float density = resources.getDisplayMetrics().density;
        final int dp = Math.round(pixels / density);
        return dp + DP;
    }

    private static String ratio(final Resources resources, final int floatResourceId) {
        final TypedValue value = new TypedValue();
        resources.getValue(floatResourceId, value, true);
        return Float.toString(value.getFloat());
    }

    private static String colour(final Resources resources, final int colourResourceId) {
        final TypedValue value = new TypedValue();
        resources.getValue(colourResourceId, value, true);
        return String.format(Locale.ROOT, COLOUR_FORMAT, value.data);
    }
}
