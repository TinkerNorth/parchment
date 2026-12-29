// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.bumptech.glide.Glide;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.SharedRowPoolProvider;
import mobi.parchment.widget.adapterview.ShelfStateStore;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.listview.ListView;

/**
 * 100% Parchment-dogfooded 10-foot Google TV / Android TV Browse Home for {@link MenuActivity}.
 *
 * <p>Uses an outer vertical Parchment {@link ListView} hosting 6 curated horizontal Parchment
 * {@link ListView} rails backed by {@link ShelfStateStore}, {@link SharedRowPool}, and {@link
 * SnapAlignment#keyline(double, int)} at {@code 0.16} with a dynamic top Instant Preview Hero
 * Banner and 48 kHz earcon feedback.
 */
final class TvBrowseHome {
    static final int RAIL_COUNT = 6;
    private static final String STATE_SHELVES = "tvBrowseShelves";
    private static final int SHARED_CARD_POOL_CAPACITY = 16;
    private static final int INNER_CACHE_SIZE = 4;
    private static final double KEYLINE_FRACTION = 0.16;
    private static final long HERO_FADE_MS = 140L;
    private static final float PILL_TEXT_SP = 14f;

    private final Activity mActivity;
    private final ShelfStateStore mShelfState = new ShelfStateStore();
    private final SharedRowPool mCardPool = new SharedRowPool(SHARED_CARD_POOL_CAPACITY);
    private final TvAudioFeedback mAudio;
    private final List<RailSpec> mRails;
    private final ListView<RailsAdapter> mOuterShelves;
    private final CoastImage mHeroBackdrop;
    private final TextView mHeroEyebrow;
    private final TextView mHeroTitle;
    private final TextView mHeroDescription;
    private final LinearLayout mHeroPills;
    private final TvControllerHintBar mHintBar;
    @Nullable private ObjectAnimator mHeroAnimator;
    private long mHeroItemId = -1L;
    private boolean mDestroyed;

    TvBrowseHome(@NonNull final Activity activity, @Nullable final Bundle savedState) {
        mActivity = activity;
        mActivity.setContentView(R.layout.activity_menu_tv);
        if (savedState != null) {
            mShelfState.restoreState(savedState.getBundle(STATE_SHELVES));
        }

        mAudio = new TvAudioFeedback(activity);
        mOuterShelves = activity.findViewById(R.id.tv_browse_shelves);
        mHeroBackdrop = activity.findViewById(R.id.tv_hero_backdrop);
        mHeroEyebrow = activity.findViewById(R.id.tv_hero_eyebrow);
        mHeroTitle = activity.findViewById(R.id.tv_hero_title);
        mHeroDescription = activity.findViewById(R.id.tv_hero_description);
        mHeroPills = activity.findViewById(R.id.tv_hero_pills);
        mHintBar = activity.findViewById(R.id.tv_hint_bar);

        final View searchButton = activity.findViewById(R.id.tv_home_search);
        searchButton.setOnClickListener(new SearchClickListener(this));
        mHintBar.setHintText(R.string.tv_hint_home);
        mHintBar.bindAudioFeedback(mAudio);
        mAudio.setOnStateChangedListener(new AudioSyncListener(this));
        syncSoundButtons();

        TvFocusHelper.disableClippingForFocus(mOuterShelves);
        mOuterShelves.setItemViewCacheSize(2);
        mOuterShelves.setItemPrefetchEnabled(true);
        mAudio.manageSystemSoundSuppression(mOuterShelves);

        mRails = buildRails(activity);
        mOuterShelves.setAdapter(new RailsAdapter(this, mRails));

        if (!mRails.isEmpty() && !mRails.get(0).mItems.isEmpty()) {
            showHero(mRails.get(0), mRails.get(0).mItems.get(0), false);
        }
        TvFocusHelper.requestInitialContentFocus(mOuterShelves);
    }

    void onStart() {
        mAudio.onStart();
    }

    void onResume() {
        mAudio.onResume();
        syncSoundButtons();
    }

    void onStop() {
        mAudio.onStop();
    }

    void onSaveInstanceState(@NonNull final Bundle outState) {
        outState.putBundle(STATE_SHELVES, mShelfState.saveState());
    }

    void onTrimMemory(final int level) {
        Glide.get(mActivity).trimMemory(level);
        if (level >= Activity.TRIM_MEMORY_UI_HIDDEN) {
            mCardPool.clear();
        }
    }

    void onLowMemory() {
        Glide.get(mActivity).clearMemory();
        mCardPool.clear();
    }

    void onDestroy() {
        mDestroyed = true;
        if (mHeroAnimator != null) {
            mHeroAnimator.cancel();
            mHeroAnimator = null;
        }
        final int railCount = mOuterShelves.getChildCount();
        for (int index = 0; index < railCount; index++) {
            final View row = mOuterShelves.getChildAt(index);
            final ListView<?> railList = row.findViewById(R.id.tv_rail_list);
            if (railList != null) {
                railList.setOnItemClickListener(null);
                railList.setAdapter(null);
            }
        }
        mOuterShelves.setAdapter(null);
        mAudio.setOnStateChangedListener(null);
        mAudio.release();
        mCardPool.close();
    }

    boolean handleKeyEvent(@NonNull final KeyEvent event) {
        if (mDestroyed || mActivity.isDestroyed()) {
            return false;
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_M && event.hasNoModifiers()) {
            if (TvMode.isEditingText(mActivity)) {
                return false;
            }
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                toggleSound();
            }
            return true;
        }
        return false;
    }

    ListView<RailsAdapter> outerShelvesForTest() {
        return mOuterShelves;
    }

    TvAudioFeedback audioForTest() {
        return mAudio;
    }

    SharedRowPool cardPoolForTest() {
        return mCardPool;
    }

    List<RailSpec> railsForTest() {
        return mRails;
    }

    private void openSearch() {
        if (mDestroyed || mActivity.isDestroyed()) {
            return;
        }
        mAudio.playSelectChime();
        mActivity.startActivity(new Intent(mActivity, CatalogActivity.class));
    }

    private void toggleSound() {
        if (mDestroyed || mActivity.isDestroyed()) {
            return;
        }
        final boolean nowOn = mAudio.toggleUserEnabled();
        syncSoundButtons();
        if (nowOn) {
            mAudio.playSelectChime();
        }
    }

    private void syncSoundButtons() {
        if (mDestroyed || mActivity.isDestroyed()) {
            return;
        }
        mHintBar.refreshSoundChip();
    }

    private void onCardFocused(@NonNull final RailSpec rail, @NonNull final BrowseItem item) {
        if (mDestroyed || mActivity.isDestroyed()) {
            return;
        }
        showHero(rail, item, true);
        mAudio.playFocusTick();
    }

    private void onCardActivated(@NonNull final BrowseItem item) {
        if (mDestroyed || mActivity.isDestroyed()) {
            return;
        }
        mAudio.playSelectChime();
        mActivity.startActivity(item.mIntent);
    }

    private void showHero(
            @NonNull final RailSpec rail, @NonNull final BrowseItem item, final boolean animate) {
        if (mDestroyed || mActivity.isDestroyed()) {
            return;
        }
        if (mHeroItemId == item.mId) {
            return;
        }
        mHeroItemId = item.mId;
        mHeroEyebrow.setText(rail.mTitleRes);
        mHeroTitle.setText(item.mTitleRes);
        mHeroDescription.setText(item.mDescriptionRes);
        mHeroBackdrop.showBackdrop(item.mArtworkRes);
        renderPills(item.mPillResIds);
        if (animate) {
            if (mHeroAnimator != null) {
                mHeroAnimator.cancel();
            }
            mHeroBackdrop.setAlpha(0.72f);
            mHeroAnimator = ObjectAnimator.ofFloat(mHeroBackdrop, View.ALPHA, 0.72f, 1f);
            mHeroAnimator.setDuration(HERO_FADE_MS);
            mHeroAnimator.start();
        } else {
            mHeroBackdrop.setAlpha(1f);
        }
    }

    private void renderPills(final int[] pillResIds) {
        mHeroPills.removeAllViews();
        final Context context = mActivity;
        final int padH = TvMode.dpPx(context, 10);
        final int padV = TvMode.dpPx(context, 3);
        final int gap = TvMode.dpPx(context, 6);
        final int textColor = resolveColor(context, R.color.suite_accent);
        for (int index = 0; index < pillResIds.length; index++) {
            final TextView pill = new TextView(context);
            pill.setText(pillResIds[index]);
            pill.setTextColor(textColor);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, PILL_TEXT_SP);
            pill.setBackground(context.getDrawable(R.drawable.tv_pill_background));
            pill.setPadding(padH, padV, padH, padV);
            final LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            if (index > 0) {
                params.setMarginStart(gap);
            }
            mHeroPills.addView(pill, params);
        }
    }

    private static List<RailSpec> buildRails(final Context context) {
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
                                        new Intent(context, SpatialGalleryActivity.class),
                                        heroPills),
                                new BrowseItem(
                                        102L,
                                        R.string.coastal_cinema_title,
                                        R.string.coastal_cinema_description,
                                        R.string.tv_badge_play,
                                        R.drawable.atlas_pool,
                                        new Intent(context, CoastalCinemaActivity.class),
                                        heroPills),
                                new BrowseItem(
                                        103L,
                                        R.string.atlas_name,
                                        R.string.atlas_passage_hint,
                                        R.string.tv_badge_atlas,
                                        R.drawable.atlas_light,
                                        ParallaxGalleryActivity.intentFor(
                                                context, AtlasWalk.PASSAGE),
                                        heroPills),
                                presetItem(
                                        context,
                                        104L,
                                        Preset.coastalCarousel,
                                        R.string.tv_badge_m3,
                                        R.drawable.atlas_arch,
                                        heroPills),
                                presetItem(
                                        context,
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
                                        new Intent(context, EditorialIssueActivity.class),
                                        heroPills)));

        final RailSpec spatial =
                new RailSpec(
                        200L,
                        R.string.tv_rail_spatial,
                        Arrays.asList(
                                spatialModeItem(
                                        context,
                                        201L,
                                        R.string.spatial_mode_cover_flow,
                                        R.string.tv_spatial_cover_flow_desc,
                                        R.string.tv_badge_3d,
                                        R.drawable.atlas_light,
                                        SpatialGalleryActivity.Mode.COVER_FLOW_3D,
                                        spatialPills),
                                spatialModeItem(
                                        context,
                                        202L,
                                        R.string.spatial_mode_cylinder,
                                        R.string.tv_spatial_cylinder_desc,
                                        R.string.tv_badge_3d,
                                        R.drawable.atlas_arch,
                                        SpatialGalleryActivity.Mode.CYLINDRICAL_WHEEL,
                                        spatialPills),
                                spatialModeItem(
                                        context,
                                        203L,
                                        R.string.spatial_mode_cube,
                                        R.string.tv_spatial_cube_desc,
                                        R.string.tv_badge_3d,
                                        R.drawable.atlas_spruce,
                                        SpatialGalleryActivity.Mode.CARD_CUBE,
                                        spatialPills),
                                spatialModeItem(
                                        context,
                                        204L,
                                        R.string.spatial_mode_book,
                                        R.string.tv_spatial_book_desc,
                                        R.string.tv_badge_3d,
                                        R.drawable.atlas_wharf,
                                        SpatialGalleryActivity.Mode.BOOK_FLIP,
                                        spatialPills),
                                spatialModeItem(
                                        context,
                                        205L,
                                        R.string.spatial_mode_accordion,
                                        R.string.tv_spatial_accordion_desc,
                                        R.string.tv_badge_3d,
                                        R.drawable.atlas_stacks,
                                        SpatialGalleryActivity.Mode.ACCORDION_FOLD,
                                        spatialPills),
                                spatialModeItem(
                                        context,
                                        206L,
                                        R.string.spatial_mode_helix,
                                        R.string.tv_spatial_helix_desc,
                                        R.string.tv_badge_3d,
                                        R.drawable.atlas_pool,
                                        SpatialGalleryActivity.Mode.HELIX_DEPTH,
                                        spatialPills),
                                spatialModeItem(
                                        context,
                                        207L,
                                        R.string.spatial_mode_deck,
                                        R.string.tv_spatial_deck_desc,
                                        R.string.tv_badge_deck,
                                        R.drawable.atlas_light,
                                        SpatialGalleryActivity.Mode.CARD_DECK,
                                        spatialPills)));

        final RailSpec layouts =
                new RailSpec(
                        300L,
                        R.string.tv_rail_layouts,
                        Arrays.asList(
                                presetItem(
                                        context,
                                        301L,
                                        Preset.listView,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_light,
                                        corePills),
                                presetItem(
                                        context,
                                        302L,
                                        Preset.gridView,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_arch,
                                        corePills),
                                presetItem(
                                        context,
                                        303L,
                                        Preset.adaptiveGrid,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_spruce,
                                        corePills),
                                presetItem(
                                        context,
                                        304L,
                                        Preset.featuredPrints,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_wharf,
                                        corePills),
                                presetItem(
                                        context,
                                        305L,
                                        Preset.masonryPrints,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_stacks,
                                        corePills),
                                presetItem(
                                        context,
                                        306L,
                                        Preset.justifiedPrints,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_pool,
                                        corePills),
                                presetItem(
                                        context,
                                        307L,
                                        Preset.gridPatternView,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_light,
                                        corePills),
                                presetItem(
                                        context,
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
                                        context,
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
                                        new Intent(context, EditorialIssueActivity.class),
                                        corePills),
                                presetItem(
                                        context,
                                        403L,
                                        Preset.gallerySections,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_arch,
                                        corePills),
                                presetItem(
                                        context,
                                        404L,
                                        Preset.chapterMosaics,
                                        R.string.tv_badge_grid,
                                        R.drawable.atlas_spruce,
                                        corePills),
                                presetItem(
                                        context,
                                        405L,
                                        Preset.pinnedGalleryTitles,
                                        R.string.tv_badge_tv,
                                        R.drawable.atlas_stacks,
                                        corePills),
                                presetItem(
                                        context,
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
                                        new Intent(context, CoastalCinemaActivity.class),
                                        heroPills),
                                new BrowseItem(
                                        502L,
                                        R.string.survey_index_title,
                                        R.string.survey_index_description,
                                        R.string.tv_badge_data,
                                        R.drawable.atlas_stacks,
                                        new Intent(context, SurveyIndexActivity.class),
                                        corePills),
                                new BrowseItem(
                                        503L,
                                        R.string.dispatches_title,
                                        R.string.dispatches_description,
                                        R.string.tv_badge_data,
                                        R.drawable.atlas_spruce,
                                        new Intent(context, DispatchesActivity.class),
                                        corePills),
                                new BrowseItem(
                                        504L,
                                        R.string.recycling_title,
                                        R.string.recycling_description,
                                        R.string.tv_badge_data,
                                        R.drawable.atlas_light,
                                        new Intent(context, RecyclingActivity.class),
                                        corePills),
                                new BrowseItem(
                                        505L,
                                        R.string.load_title,
                                        R.string.load_description,
                                        R.string.tv_badge_data,
                                        R.drawable.atlas_arch,
                                        new Intent(context, CollectionLoadStatesActivity.class),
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
                                        new Intent(context, PrintSelectionActivity.class),
                                        corePills),
                                new BrowseItem(
                                        602L,
                                        R.string.archive_title,
                                        R.string.archive_description,
                                        R.string.tv_badge_input,
                                        R.drawable.atlas_light,
                                        new Intent(context, ArchivePrintsActivity.class),
                                        corePills),
                                new BrowseItem(
                                        603L,
                                        R.string.motion_title,
                                        R.string.motion_description,
                                        R.string.tv_badge_input,
                                        R.drawable.atlas_arch,
                                        new Intent(context, MotionActivity.class),
                                        corePills),
                                presetItem(
                                        context,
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
                                        PlaygroundActivity.intentFor(context),
                                        corePills),
                                new BrowseItem(
                                        606L,
                                        R.string.gallery_search,
                                        R.string.gallery_search_hint,
                                        R.string.tv_badge_tv,
                                        R.drawable.atlas_pool,
                                        new Intent(context, CatalogActivity.class),
                                        corePills)));

        return Collections.unmodifiableList(
                Arrays.asList(featured, spatial, layouts, sections, playbackData, motionInput));
    }

    private static BrowseItem presetItem(
            final Context context,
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
                DemoActivity.intentFor(context, preset),
                pills);
    }

    private static BrowseItem spatialModeItem(
            final Context context,
            final long id,
            final int titleRes,
            final int descriptionRes,
            final int badgeRes,
            final int artworkRes,
            final SpatialGalleryActivity.Mode mode,
            final int[] pills) {
        final Intent intent =
                new Intent(context, SpatialGalleryActivity.class)
                        .putExtra(SpatialGalleryActivity.EXTRA_MODE, mode.name());
        return new BrowseItem(id, titleRes, descriptionRes, badgeRes, artworkRes, intent, pills);
    }

    private static int resolveColor(final Context context, final int colorRes) {
        final TypedValue value = new TypedValue();
        context.getResources().getValue(colorRes, value, true);
        return value.data;
    }

    static final class RailSpec {
        final long mId;
        final int mTitleRes;
        final List<BrowseItem> mItems;

        RailSpec(final long id, final int titleRes, final List<BrowseItem> items) {
            mId = id;
            mTitleRes = titleRes;
            mItems = Collections.unmodifiableList(items);
        }
    }

    static final class BrowseItem {
        final long mId;
        final int mTitleRes;
        final int mDescriptionRes;
        final int mBadgeRes;
        final int mArtworkRes;
        final Intent mIntent;
        final int[] mPillResIds;

        BrowseItem(
                final long id,
                final int titleRes,
                final int descriptionRes,
                final int badgeRes,
                final int artworkRes,
                final Intent intent,
                final int[] pillResIds) {
            mId = id;
            mTitleRes = titleRes;
            mDescriptionRes = descriptionRes;
            mBadgeRes = badgeRes;
            mArtworkRes = artworkRes;
            mIntent = intent;
            mPillResIds = pillResIds;
        }
    }

    static final class RailsAdapter extends BaseAdapter {
        private final TvBrowseHome mOwner;
        private final List<RailSpec> mRails;
        private final RailCardsAdapter[] mRailAdapters;
        private final SnapAlignment mKeylineAlignment = SnapAlignment.keyline(KEYLINE_FRACTION, 0);

        RailsAdapter(final TvBrowseHome owner, final List<RailSpec> rails) {
            mOwner = owner;
            mRails = rails;
            mRailAdapters = new RailCardsAdapter[rails.size()];
            for (int index = 0; index < rails.size(); index++) {
                mRailAdapters[index] = new RailCardsAdapter(owner, rails.get(index));
            }
        }

        @Override
        public int getCount() {
            return mRails.size();
        }

        @Override
        public RailSpec getItem(final int position) {
            return mRails.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mRails.get(position).mId;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View row =
                    recycled == null
                            ? LayoutInflater.from(parent.getContext())
                                    .inflate(R.layout.tv_browse_rail, parent, false)
                            : recycled;
            final RailSpec rail = mRails.get(position);
            final TextView title = row.findViewById(R.id.tv_rail_title);
            title.setText(rail.mTitleRes);
            MenuCard.heading(title);
            final ListView<RailCardsAdapter> list = row.findViewById(R.id.tv_rail_list);
            if (recycled == null) {
                TvFocusHelper.disableClippingForFocus(list);
                list.setFocusAlignment(mKeylineAlignment);
                list.setItemViewCacheSize(INNER_CACHE_SIZE);
                list.setItemPrefetchEnabled(true);
                mOwner.mAudio.manageSystemSoundSuppression(list);
            }
            final RailCardsAdapter cardAdapter = mRailAdapters[position];
            list.setOnItemClickListener(cardAdapter);
            mOwner.mShelfState.bind(rail.mId, list, cardAdapter);
            return row;
        }
    }

    static final class RailCardsAdapter extends BaseAdapter
            implements SharedRowPoolProvider, AdapterView.OnItemClickListener {
        private final TvBrowseHome mOwner;
        private final RailSpec mRail;

        RailCardsAdapter(final TvBrowseHome owner, final RailSpec rail) {
            mOwner = owner;
            mRail = rail;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int type) {
            return type == 0 ? mOwner.mCardPool : null;
        }

        @Override
        public int getCount() {
            return mRail.mItems.size();
        }

        @Override
        public BrowseItem getItem(final int position) {
            return mRail.mItems.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mRail.mItems.get(position).mId;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View card;
            final CardHolder holder;
            if (recycled == null) {
                card =
                        LayoutInflater.from(parent.getContext())
                                .inflate(R.layout.tv_browse_card, parent, false);
                card.setClipToOutline(true);
                holder = new CardHolder(card, mOwner);
                card.setTag(holder);
                TvFocusHelper.installFocusLift(card, holder);
            } else {
                card = recycled;
                holder = (CardHolder) card.getTag();
                TvFocusHelper.resetForRecycle(card);
            }
            final BrowseItem item = mRail.mItems.get(position);
            holder.mRail = mRail;
            holder.mItem = item;
            holder.mArt.showCentered(item.mArtworkRes);
            holder.mTitle.setText(item.mTitleRes);
            holder.mBadge.setText(item.mBadgeRes);
            final Context context = card.getContext();
            card.setContentDescription(
                    context.getString(
                            R.string.menu_card_description,
                            context.getString(item.mTitleRes),
                            context.getString(item.mDescriptionRes)));
            card.setSoundEffectsEnabled(!mOwner.mAudio.shouldSuppressSystemSounds());
            return card;
        }

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            if (position >= 0 && position < mRail.mItems.size()) {
                mOwner.onCardActivated(mRail.mItems.get(position));
            }
        }
    }

    private static final class CardHolder implements TvFocusHelper.FocusCallback {
        final CoastImage mArt;
        final TextView mBadge;
        final TextView mTitle;
        final TvBrowseHome mOwner;
        RailSpec mRail;
        BrowseItem mItem;

        CardHolder(final View root, final TvBrowseHome owner) {
            mOwner = owner;
            mArt = root.findViewById(R.id.tv_card_art);
            mBadge = root.findViewById(R.id.tv_card_badge);
            mTitle = root.findViewById(R.id.tv_card_title);
        }

        @Override
        public void onFocusChanged(final boolean hasFocus) {
            if (hasFocus && mRail != null && mItem != null) {
                mOwner.onCardFocused(mRail, mItem);
            }
        }
    }

    private static final class SearchClickListener implements View.OnClickListener {
        private final TvBrowseHome mHome;

        private SearchClickListener(final TvBrowseHome home) {
            mHome = home;
        }

        @Override
        public void onClick(final View view) {
            mHome.openSearch();
        }
    }

    private static final class AudioSyncListener implements TvAudioFeedback.OnStateChangedListener {
        private final TvBrowseHome mHome;

        private AudioSyncListener(final TvBrowseHome home) {
            mHome = home;
        }

        @Override
        public void onAudioStateChanged() {
            mHome.syncSoundButtons();
        }
    }
}
