// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.data;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;

/** Ordered TV rows with stable IDs, resource metadata and deferred navigation routes. */
public final class TvBrowseCatalog {
    private TvBrowseCatalog() {}

    public static List<RailSpec> buildRails() {
        final int[] heroPills = {
            R.string.tv_pill_60fps, R.string.tv_pill_gamepad, R.string.tv_pill_zero_leanback
        };
        final int[] spatialPills = {R.string.tv_pill_60fps, R.string.tv_pill_earcons};
        final int[] corePills = {R.string.tv_pill_zero_leanback, R.string.tv_pill_gamepad};

        final RailSpec featured =
                new RailSpec(
                        100L,
                        R.string.tv_rail_featured,
                        Arrays.asList(
                                new BrowseItem(
                                        101L,
                                        R.string.spatial_gallery_title,
                                        R.string.spatial_gallery_description,
                                        R.string.tv_badge_3d,
                                        R.drawable.atlas_stacks,
                                        SampleDestination.SPATIAL,
                                        heroPills),
                                new BrowseItem(
                                        102L,
                                        R.string.coastal_cinema_title,
                                        R.string.coastal_cinema_description,
                                        R.string.tv_badge_play,
                                        R.drawable.atlas_pool,
                                        SampleDestination.CINEMA,
                                        heroPills),
                                new BrowseItem(
                                        103L,
                                        R.string.atlas_name,
                                        R.string.atlas_passage_hint,
                                        R.string.tv_badge_atlas,
                                        R.drawable.atlas_light,
                                        SampleDestination.atlas(AtlasWalk.PASSAGE),
                                        heroPills),
                                presetItem(
                                        104L,
                                        Preset.coastalCarousel,
                                        R.string.tv_badge_m3,
                                        R.drawable.atlas_arch,
                                        heroPills),
                                presetItem(
                                        105L,
                                        Preset.coastalShelves,
                                        R.string.tv_badge_tv,
                                        R.drawable.atlas_wharf,
                                        heroPills),
                                new BrowseItem(
                                        106L,
                                        R.string.editorial_issue_title,
                                        R.string.editorial_issue_description,
                                        R.string.tv_badge_1m,
                                        R.drawable.atlas_spruce,
                                        SampleDestination.EDITORIAL,
                                        heroPills)));

        final RailSpec spatial =
                new RailSpec(
                        200L,
                        R.string.tv_rail_spatial,
                        Arrays.asList(
                                spatialModeItem(
                                        201L,
                                        R.string.spatial_mode_cover_flow,
                                        R.string.tv_spatial_cover_flow_desc,
                                        R.string.tv_badge_3d,
                                        R.drawable.atlas_light,
                                        SpatialMode.COVER_FLOW_3D,
                                        spatialPills),
                                spatialModeItem(
                                        202L,
                                        R.string.spatial_mode_cylinder,
                                        R.string.tv_spatial_cylinder_desc,
                                        R.string.tv_badge_3d,
                                        R.drawable.atlas_arch,
                                        SpatialMode.CYLINDRICAL_WHEEL,
                                        spatialPills),
                                spatialModeItem(
                                        203L,
                                        R.string.spatial_mode_cube,
                                        R.string.tv_spatial_cube_desc,
                                        R.string.tv_badge_3d,
                                        R.drawable.atlas_spruce,
                                        SpatialMode.CARD_CUBE,
                                        spatialPills),
                                spatialModeItem(
                                        204L,
                                        R.string.spatial_mode_book,
                                        R.string.tv_spatial_book_desc,
                                        R.string.tv_badge_3d,
                                        R.drawable.atlas_wharf,
                                        SpatialMode.BOOK_FLIP,
                                        spatialPills),
                                spatialModeItem(
                                        205L,
                                        R.string.spatial_mode_accordion,
                                        R.string.tv_spatial_accordion_desc,
                                        R.string.tv_badge_3d,
                                        R.drawable.atlas_stacks,
                                        SpatialMode.ACCORDION_FOLD,
                                        spatialPills),
                                spatialModeItem(
                                        206L,
                                        R.string.spatial_mode_helix,
                                        R.string.tv_spatial_helix_desc,
                                        R.string.tv_badge_3d,
                                        R.drawable.atlas_pool,
                                        SpatialMode.HELIX_DEPTH,
                                        spatialPills),
                                spatialModeItem(
                                        207L,
                                        R.string.spatial_mode_deck,
                                        R.string.tv_spatial_deck_desc,
                                        R.string.tv_badge_deck,
                                        R.drawable.atlas_light,
                                        SpatialMode.CARD_DECK,
                                        spatialPills)));

        final RailSpec layouts =
                new RailSpec(
                        300L,
                        R.string.tv_rail_layouts,
                        Arrays.asList(
                                presetItem(
                                        301L,
                                        Preset.listView,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_light,
                                        corePills),
                                presetItem(
                                        302L,
                                        Preset.gridView,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_arch,
                                        corePills),
                                presetItem(
                                        303L,
                                        Preset.adaptiveGrid,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_spruce,
                                        corePills),
                                presetItem(
                                        304L,
                                        Preset.featuredPrints,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_wharf,
                                        corePills),
                                presetItem(
                                        305L,
                                        Preset.masonryPrints,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_stacks,
                                        corePills),
                                presetItem(
                                        306L,
                                        Preset.justifiedPrints,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_pool,
                                        corePills),
                                presetItem(
                                        307L,
                                        Preset.gridPatternView,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_light,
                                        corePills),
                                presetItem(
                                        308L,
                                        Preset.dividers,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_arch,
                                        corePills)));

        final RailSpec sections =
                new RailSpec(
                        400L,
                        R.string.tv_rail_sections,
                        Arrays.asList(
                                presetItem(
                                        401L,
                                        Preset.coastalShelves,
                                        R.string.tv_badge_tv,
                                        R.drawable.atlas_wharf,
                                        corePills),
                                new BrowseItem(
                                        402L,
                                        R.string.editorial_issue_title,
                                        R.string.editorial_issue_description,
                                        R.string.tv_badge_1m,
                                        R.drawable.atlas_light,
                                        SampleDestination.EDITORIAL,
                                        corePills),
                                presetItem(
                                        403L,
                                        Preset.gallerySections,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_arch,
                                        corePills),
                                presetItem(
                                        404L,
                                        Preset.chapterMosaics,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_spruce,
                                        corePills),
                                presetItem(
                                        405L,
                                        Preset.pinnedGalleryTitles,
                                        R.string.tv_badge_tv,
                                        R.drawable.atlas_stacks,
                                        corePills),
                                presetItem(
                                        406L,
                                        Preset.chapterFieldGuide,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_pool,
                                        corePills)));

        final RailSpec playbackData =
                new RailSpec(
                        500L,
                        R.string.tv_rail_playback_data,
                        Arrays.asList(
                                new BrowseItem(
                                        501L,
                                        R.string.coastal_cinema_title,
                                        R.string.coastal_cinema_description,
                                        R.string.tv_badge_play,
                                        R.drawable.atlas_pool,
                                        SampleDestination.CINEMA,
                                        heroPills),
                                new BrowseItem(
                                        502L,
                                        R.string.survey_index_title,
                                        R.string.survey_index_description,
                                        R.string.tv_badge_data,
                                        R.drawable.atlas_stacks,
                                        SampleDestination.SURVEY,
                                        corePills),
                                new BrowseItem(
                                        503L,
                                        R.string.dispatches_title,
                                        R.string.dispatches_description,
                                        R.string.tv_badge_data,
                                        R.drawable.atlas_spruce,
                                        SampleDestination.DISPATCHES,
                                        corePills),
                                new BrowseItem(
                                        504L,
                                        R.string.recycling_title,
                                        R.string.recycling_description,
                                        R.string.tv_badge_data,
                                        R.drawable.atlas_light,
                                        SampleDestination.RECYCLING,
                                        corePills),
                                new BrowseItem(
                                        505L,
                                        R.string.load_title,
                                        R.string.load_description,
                                        R.string.tv_badge_data,
                                        R.drawable.atlas_arch,
                                        SampleDestination.LOAD_STATES,
                                        corePills)));

        final RailSpec motionInput =
                new RailSpec(
                        600L,
                        R.string.tv_rail_motion_input,
                        Arrays.asList(
                                new BrowseItem(
                                        601L,
                                        R.string.print_selection_title,
                                        R.string.print_selection_description,
                                        R.string.tv_badge_input,
                                        R.drawable.atlas_wharf,
                                        SampleDestination.SELECTION,
                                        corePills),
                                new BrowseItem(
                                        602L,
                                        R.string.archive_title,
                                        R.string.archive_description,
                                        R.string.tv_badge_input,
                                        R.drawable.atlas_light,
                                        SampleDestination.ARCHIVE,
                                        corePills),
                                new BrowseItem(
                                        603L,
                                        R.string.motion_title,
                                        R.string.motion_description,
                                        R.string.tv_badge_input,
                                        R.drawable.atlas_arch,
                                        SampleDestination.MOTION,
                                        corePills),
                                presetItem(
                                        604L,
                                        Preset.editableFieldNotes,
                                        R.string.tv_badge_input,
                                        R.drawable.atlas_spruce,
                                        corePills),
                                new BrowseItem(
                                        605L,
                                        R.string.menu_custom_setup,
                                        R.string.menu_custom_description,
                                        R.string.tv_badge_tv,
                                        R.drawable.atlas_stacks,
                                        SampleDestination.PLAYGROUND,
                                        corePills),
                                new BrowseItem(
                                        606L,
                                        R.string.gallery_search,
                                        R.string.gallery_search_hint,
                                        R.string.tv_badge_tv,
                                        R.drawable.atlas_pool,
                                        SampleDestination.CATALOG,
                                        corePills)));

        return Collections.unmodifiableList(
                Arrays.asList(featured, spatial, layouts, sections, playbackData, motionInput));
    }

    private static BrowseItem presetItem(
            final long id,
            final Preset preset,
            final int badgeRes,
            final int artworkRes,
            final int[] pills) {
        return new BrowseItem(
                id,
                preset.getTitleResourceId(),
                preset.getDescriptionResourceId(),
                badgeRes,
                artworkRes,
                SampleDestination.demo(preset),
                pills);
    }

    private static BrowseItem spatialModeItem(
            final long id,
            final int titleRes,
            final int descriptionRes,
            final int badgeRes,
            final int artworkRes,
            final SpatialMode mode,
            final int[] pills) {
        return new BrowseItem(
                id,
                titleRes,
                descriptionRes,
                badgeRes,
                artworkRes,
                SampleDestination.spatial(mode),
                pills);
    }

    public static final class RailSpec {
        public final long mId;
        public final int mTitleRes;
        public final List<BrowseItem> mItems;

        RailSpec(final long id, final int titleRes, final List<BrowseItem> items) {
            mId = id;
            mTitleRes = titleRes;
            mItems = Collections.unmodifiableList(items);
        }
    }

    public static final class BrowseItem {
        public final long mId;
        public final int mTitleRes;
        public final int mDescriptionRes;
        public final int mBadgeRes;
        public final int mArtworkRes;
        public final SampleDestination mDestination;
        private final int[] mPillResIds;

        public int pillCount() {
            return mPillResIds.length;
        }

        public int pillAt(final int index) {
            return mPillResIds[index];
        }

        BrowseItem(
                final long id,
                final int titleRes,
                final int descriptionRes,
                final int badgeRes,
                final int artworkRes,
                final SampleDestination destination,
                final int[] pillResIds) {
            mId = id;
            mTitleRes = titleRes;
            mDescriptionRes = descriptionRes;
            mBadgeRes = badgeRes;
            mArtworkRes = artworkRes;
            mDestination = destination;
            mPillResIds = pillResIds;
        }
    }
}
