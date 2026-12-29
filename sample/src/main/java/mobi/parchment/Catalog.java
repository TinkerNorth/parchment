// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.content.Intent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;

final class Catalog {
    private final Context mContext;
    private final List<Entry> mEntries = new ArrayList<>();

    Catalog(final Context context) {
        mContext = context;
        layouts();
        sections();
        parallax();
        motion();
        input();
        data();
        for (final Guide guide : Guide.values()) {
            add(
                    Topic.GUIDES,
                    guide.mTitle,
                    guide.mDetail,
                    R.drawable.gallery_code,
                    GuideActivity.intentFor(context, guide),
                    context.getString(guide.mBody));
        }
    }

    List<Entry> entries() {
        return Collections.unmodifiableList(mEntries);
    }

    private void layouts() {
        final Topic topic = Topic.LAYOUTS;
        configure(topic, SetupPage.GRID);
        configure(topic, SetupPage.MOSAIC);
        example(topic, Preset.listView, "ListView horizontal list wheel trackpad rotary");
        example(topic, Preset.gridView, "GridView vertical scroll capture long screenshot");
        example(topic, Preset.adaptiveGrid, "responsive lanes span count");
        example(topic, Preset.featuredPrints, "GridSpanSizeLookup item spans");
        example(topic, Preset.gridPatternView, "GridPatternView mosaic pattern tile sequence");
        example(topic, Preset.masonryPrints, "staggered visibility exposure dwell impressions");
        example(topic, Preset.justifiedPrints, "upcoming media glide prefetch dimensions");
        example(
                topic,
                Preset.coastalCarousel,
                "masked hero multi browse centered hero uncontained full screen vertical circular"
                        + " autoplay indicator parallax agsl");
        example(topic, Preset.dividers, "spacing");
        add(
                topic,
                R.string.menu_custom_setup,
                R.string.menu_custom_description,
                R.drawable.menu_customize,
                PlaygroundActivity.intentFor(mContext),
                "XML designer");
    }

    private void sections() {
        final Topic topic = Topic.SECTIONS;
        example(
                topic,
                Preset.gallerySections,
                "SectionAdapter SectionLayoutLookup reflow switch mixed layouts");
        example(
                topic,
                Preset.chapterMosaics,
                "SectionScrubber SnapAlignment smoothScrollToItemId fast scroll insert stable id"
                        + " jump");
        example(
                topic,
                Preset.pinnedGalleryTitles,
                "sticky headers headings TalkBack accessibility");
        example(topic, Preset.chapterFieldGuide, "SectionAdapter SectionDecoration header footer");
        example(
                topic,
                Preset.coastalShelves,
                "SnapAlignment nested focus d-pad dpad keyboard TV shared pool keyline");
        add(
                topic,
                R.string.editorial_issue_title,
                R.string.editorial_issue_description,
                R.drawable.atlas_light,
                new Intent(mContext, EditorialIssueActivity.class),
                "editorial issue chapters collapsing chrome survey");
    }

    private void parallax() {
        add(
                Topic.PARALLAX,
                R.string.atlas_pair_setup,
                R.string.configure_pair_detail,
                R.drawable.menu_customize,
                AtlasSetupActivity.intentFor(mContext, Preset.listView.getOptions()),
                "configure layers");
        walk(AtlasWalk.PASSAGE, R.drawable.atlas_light, "tidal atlas strip reduced motion");
        walk(AtlasWalk.FIELD_CARDS, R.drawable.atlas_spruce, "pattern");
        walk(AtlasWalk.CONTACT_SHEETS, R.drawable.atlas_arch, "scene");
        walk(AtlasWalk.SOUNDINGS, R.drawable.atlas_pool, "oversized");
        walk(
                AtlasWalk.FIELD_LOG,
                R.drawable.atlas_wharf,
                "androidx recyclerview bridge scene mapping");
    }

    private void motion() {
        final Topic topic = Topic.MOTION;
        configure(topic, SetupPage.PAGING);
        configure(topic, SetupPage.DIRECTION);
        example(topic, Preset.snapping, "setSnapAlignment custom");
        example(
                topic,
                Preset.viewPager,
                withActions(
                        "fling current target settled position",
                        R.string.demo_scroll_to,
                        R.string.demo_reveal));
        example(topic, Preset.circularScroll, "loop infinite wrap");
        example(topic, Preset.pixelControls, "offset delta seek stop");
        example(
                topic,
                Preset.scrollListener,
                "listeners observer viewport state smooth jump completion");
        add(
                Topic.MOTION,
                R.string.motion_title,
                R.string.motion_description,
                R.drawable.gallery_motion,
                new Intent(mContext, MotionActivity.class),
                withActions(
                        "setFlingFriction setOverScrollMode setNestedScrollingEnabled feedback"
                                + " physics drag mouse wheel rotary",
                        R.string.motion_short,
                        R.string.motion_end,
                        R.string.motion_handoff,
                        R.string.motion_stop,
                        R.string.motion_top));
        add(
                Topic.MOTION,
                R.string.spatial_gallery_title,
                R.string.spatial_gallery_description,
                R.drawable.atlas_stacks,
                new Intent(mContext, SpatialGalleryActivity.class),
                "3d spatial cover flow cylindrical wheel cube book flip accordion fold helix card"
                        + " deck swipe undo");
    }

    private void input() {
        final Topic topic = Topic.INPUT;
        configure(topic, SetupPage.SELECTION);
        example(topic, Preset.selection, "snap");
        add(
                topic,
                R.string.archive_title,
                R.string.archive_description,
                R.drawable.menu_dividers,
                new Intent(mContext, ArchivePrintsActivity.class),
                "swipe drag reorder move undo animations transitions");
        example(topic, Preset.editableFieldNotes, "restore text cursor keyboard state");
        add(
                Topic.INPUT,
                R.string.print_selection_title,
                R.string.print_selection_description,
                R.drawable.atlas_wharf,
                new Intent(mContext, PrintSelectionActivity.class),
                withActions(
                        "setMultiSelectEnabled setItemChecked multi select keyboard range Ctrl"
                                + " Shift pinch zoom fold hinge lasso drag",
                        R.string.print_selection_clear,
                        R.string.print_selection_help));
    }

    private void data() {
        add(
                Topic.DATA,
                R.string.load_title,
                R.string.load_description,
                R.drawable.gallery_data,
                new Intent(mContext, CollectionLoadStatesActivity.class),
                "empty error loading refresh retry");
        add(
                Topic.DATA,
                R.string.dispatches_title,
                R.string.dispatches_description,
                R.drawable.atlas_spruce,
                new Intent(mContext, DispatchesActivity.class),
                withActions(
                        "AsyncListAdapter submitList setFollowTailThreshold feed history prepend"
                                + " chat new messages anchor snapshot stable",
                        R.string.dispatches_latest_action));
        add(
                Topic.DATA,
                R.string.recycling_title,
                R.string.recycling_description,
                R.drawable.gallery_data,
                new Intent(mContext, RecyclingActivity.class),
                withActions(
                        "RowLifecycle ItemContentAdapter setItemViewCacheSize"
                                + " setItemPrefetchEnabled release bind background preparation",
                        R.string.recycling_cache,
                        R.string.recycling_prefetch,
                        R.string.recycling_replace));
        add(
                Topic.DATA,
                R.string.survey_index_title,
                R.string.survey_index_description,
                R.drawable.menu_page,
                new Intent(mContext, SurveyIndexActivity.class),
                withActions(
                        "SectionAdapter FixedItemExtentProvider IncrementalAdapter StableIdLookup"
                            + " large collection metadata known extents payload composite identity"
                            + " key partial updates long pixel jump",
                        R.string.survey_jump_action,
                        R.string.survey_start_action,
                        R.string.survey_swap_action));
        add(
                Topic.DATA,
                R.string.coastal_cinema_title,
                R.string.coastal_cinema_description,
                R.drawable.atlas_pool,
                new Intent(mContext, CoastalCinemaActivity.class),
                "coastal cinema playback focus video feed autoplay active clip working range");
    }

    private String withActions(final String terms, final int... labels) {
        final StringBuilder index = new StringBuilder(terms);
        for (final int label : labels) index.append(' ').append(mContext.getString(label));
        return index.toString();
    }

    private void example(final Topic topic, final Preset preset, final String terms) {
        add(
                topic,
                preset.getTitleResourceId(),
                preset.getDescriptionResourceId(),
                preset.getArtworkResourceId(),
                DemoActivity.intentFor(mContext, preset),
                terms);
    }

    private void configure(final Topic topic, final SetupPage page) {
        add(
                topic,
                page.mTitle,
                page.mDetail,
                R.drawable.menu_customize,
                PlaygroundActivity.intentFor(mContext, page),
                page == SetupPage.MOSAIC
                        ? "pattern pinwheel sparse holes leading space partial groups"
                        : "configure");
    }

    private void walk(final AtlasWalk walk, final int artwork, final String terms) {
        add(
                Topic.PARALLAX,
                walk.mTitle,
                walk.mHint,
                artwork,
                ParallaxGalleryActivity.intentFor(mContext, walk),
                terms);
    }

    private void add(
            final Topic topic,
            final int title,
            final int detail,
            final int art,
            final Intent intent,
            final String terms) {
        mEntries.add(new Entry(topic, title, detail, art, intent, terms));
    }

    static final class Entry {
        final Topic mTopic;
        final int mTitle;
        final int mDetail;
        final int mArt;
        final Intent mIntent;
        final String mTerms;

        Entry(
                final Topic topic,
                final int title,
                final int detail,
                final int art,
                final Intent intent,
                final String terms) {
            mTopic = topic;
            mTitle = title;
            mDetail = detail;
            mArt = art;
            mIntent = intent;
            mTerms = terms;
        }
    }
}
