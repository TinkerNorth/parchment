// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.playground;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.sample.R;

public enum Preset {
    listView(
            Group.views,
            R.string.preset_list_view,
            R.string.preset_list_view_description,
            R.drawable.atlas_arch,
            example(ViewKind.listView, OrientationOption.horizontal)
                    .snapToPosition(true)
                    .snapPosition(SnapPositionOption.start)),
    gridView(
            Group.views,
            R.string.preset_grid_view,
            R.string.preset_grid_view_description,
            R.drawable.atlas_wharf,
            example(ViewKind.gridView, OrientationOption.vertical).hasDivider(true)),
    gridPatternView(
            Group.views,
            R.string.preset_grid_pattern_view,
            R.string.preset_grid_pattern_view_description,
            R.drawable.atlas_spruce,
            example(ViewKind.gridPatternView, OrientationOption.horizontal)
                    .ratio(RatioOption.inverseGolden)
                    .pattern(PatternOption.mosaic)),
    masonryPrints(
            Group.views,
            R.string.preset_masonry_prints,
            R.string.preset_masonry_prints_description,
            R.drawable.atlas_stacks,
            example(ViewKind.gridView, OrientationOption.vertical)),
    justifiedPrints(
            Group.views,
            R.string.preset_justified_prints,
            R.string.preset_justified_prints_description,
            R.drawable.atlas_wharf,
            example(ViewKind.gridView, OrientationOption.vertical)),
    coastalCarousel(
            Group.views,
            R.string.preset_coastal_carousel,
            R.string.preset_coastal_carousel_description,
            R.drawable.atlas_light,
            example(ViewKind.listView, OrientationOption.horizontal)),
    coastalShelves(
            Group.views,
            R.string.preset_coastal_shelves,
            R.string.preset_coastal_shelves_description,
            R.drawable.atlas_spruce,
            example(ViewKind.listView, OrientationOption.vertical)),
    pinnedGalleryTitles(
            Group.views,
            R.string.preset_pinned_gallery_titles,
            R.string.preset_pinned_gallery_description,
            R.drawable.atlas_arch,
            example(ViewKind.gridPatternView, OrientationOption.vertical)),
    chapterFieldGuide(
            Group.views,
            R.string.preset_chapter_field_guide,
            R.string.preset_chapter_field_guide_description,
            R.drawable.atlas_wharf,
            example(ViewKind.gridPatternView, OrientationOption.vertical)),
    gallerySections(
            Group.views,
            R.string.preset_gallery_sections,
            R.string.preset_gallery_sections_description,
            R.drawable.atlas_arch,
            example(ViewKind.gridPatternView, OrientationOption.vertical)
                    .ratio(RatioOption.inverseGolden)),
    chapterMosaics(
            Group.views,
            R.string.preset_chapter_mosaics,
            R.string.preset_chapter_mosaics_description,
            R.drawable.atlas_spruce,
            example(ViewKind.gridPatternView, OrientationOption.vertical)
                    .ratio(RatioOption.inverseGolden)
                    .snapToPosition(true)
                    .snapPosition(SnapPositionOption.start)
                    .scrollWithinContent(true)
                    .pattern(PatternOption.mosaic)),
    adaptiveGrid(
            Group.views,
            R.string.preset_adaptive_grid,
            R.string.preset_adaptive_grid_description,
            R.drawable.atlas_pool,
            example(ViewKind.gridView, OrientationOption.vertical).adaptiveLanes(true)),
    featuredPrints(
            Group.views,
            R.string.preset_featured_prints,
            R.string.preset_featured_prints_description,
            R.drawable.atlas_arch,
            example(ViewKind.gridView, OrientationOption.vertical).adaptiveLanes(true)),
    viewPager(
            Group.features,
            R.string.preset_view_pager,
            R.string.preset_view_pager_description,
            R.drawable.menu_page,
            example(ViewKind.listView, OrientationOption.vertical)
                    .snapToPosition(true)
                    .snapPosition(SnapPositionOption.start)
                    .isViewPager(true)
                    .viewPagerInterval(ViewPagerIntervalOption.one)),
    snapping(
            Group.features,
            R.string.preset_snapping,
            R.string.preset_snapping_description,
            R.drawable.menu_snap,
            example(ViewKind.listView, OrientationOption.horizontal)
                    .snapToPosition(true)
                    .snapPosition(SnapPositionOption.center)),
    circularScroll(
            Group.features,
            R.string.preset_circular_scroll,
            R.string.preset_circular_scroll_description,
            R.drawable.menu_loop,
            example(ViewKind.listView, OrientationOption.horizontal)
                    .isCircularScroll(true)
                    .snapToPosition(true)
                    .snapPosition(SnapPositionOption.center)
                    .selectOnSnap(true)),
    dividers(
            Group.features,
            R.string.preset_dividers,
            R.string.preset_dividers_description,
            R.drawable.menu_dividers,
            example(ViewKind.gridPatternView, OrientationOption.vertical)
                    .hasDivider(true)
                    .ratio(RatioOption.square)
                    .pattern(PatternOption.hero)),
    editableFieldNotes(
            Group.features,
            R.string.preset_editable_field_notes,
            R.string.preset_editable_field_notes_description,
            R.drawable.atlas_light,
            example(ViewKind.listView, OrientationOption.vertical)),
    selection(
            Group.features,
            R.string.preset_selection,
            R.string.preset_selection_description,
            R.drawable.menu_selection,
            example(ViewKind.listView, OrientationOption.horizontal)
                    .snapToPosition(true)
                    .snapPosition(SnapPositionOption.center)
                    .selectOnSnap(true)
                    .selectWhileScrolling(true)),
    pixelControls(
            Group.features,
            R.string.pixel_controls_title,
            R.string.pixel_controls_description,
            R.drawable.menu_listener,
            example(ViewKind.gridPatternView, OrientationOption.vertical)
                    .scrollWithinContent(true)
                    .pattern(PatternOption.mosaic)),
    scrollListener(
            Group.features,
            R.string.preset_scroll_listener,
            R.string.preset_scroll_listener_description,
            R.drawable.menu_listener,
            example(ViewKind.listView, OrientationOption.horizontal));

    public enum Group {
        views(R.string.menu_views),
        features(R.string.menu_features);

        private final int mTitleResourceId;

        Group(final int titleResourceId) {
            mTitleResourceId = titleResourceId;
        }

        public int getTitleResourceId() {
            return mTitleResourceId;
        }
    }

    private final Group mGroup;
    private final int mTitleResourceId;
    private final int mDescriptionResourceId;
    private final int mArtworkResourceId;
    private final PlaygroundOptions mOptions;

    Preset(
            final Group group,
            final int titleResourceId,
            final int descriptionResourceId,
            final int artworkResourceId,
            final PlaygroundOptions.Builder options) {
        mGroup = group;
        mTitleResourceId = titleResourceId;
        mDescriptionResourceId = descriptionResourceId;
        mArtworkResourceId = artworkResourceId;
        mOptions = options.build();
    }

    // Keep the catalog independent of the designer's initial settings.
    private static PlaygroundOptions.Builder example(
            final ViewKind viewKind, final OrientationOption axis) {
        return new PlaygroundOptions.Builder()
                .viewKind(viewKind)
                .orientation(axis)
                .cellSpacing(CellSpacingOption.small)
                .hasDivider(false)
                .snapToPosition(false)
                .snapPosition(SnapPositionOption.onScreen)
                .scrollWithinContent(false)
                .isCircularScroll(false)
                .isViewPager(false)
                .viewPagerInterval(ViewPagerIntervalOption.viewport)
                .selectOnSnap(false)
                .selectWhileScrolling(false)
                .viewsPerCell(ViewsPerCellOption.two)
                .gravity(GravityOption.top)
                .ratio(RatioOption.golden)
                .pattern(PatternOption.magazine);
    }

    public int getTitleResourceId() {
        return mTitleResourceId;
    }

    public int getDescriptionResourceId() {
        return mDescriptionResourceId;
    }

    public int getArtworkResourceId() {
        return mArtworkResourceId;
    }

    public PlaygroundOptions getOptions() {
        return mOptions;
    }

    public int getLayoutResourceId() {
        if (this == coastalCarousel) return R.layout.demo_masked_carousel;
        if (this == justifiedPrints) return R.layout.demo_justified_grid;
        if (this == masonryPrints) return R.layout.demo_masonry_grid;
        return mOptions.getViewKind().getLayoutResourceId();
    }

    public boolean usesPhotoRatios() {
        return this == masonryPrints || this == justifiedPrints;
    }

    public static List<Preset> in(final Group group) {
        final List<Preset> presets = new ArrayList<>();
        for (final Preset preset : values()) {
            final boolean isInGroup = preset.mGroup == group;
            if (isInGroup) {
                presets.add(preset);
            }
        }
        return Collections.unmodifiableList(presets);
    }
}
