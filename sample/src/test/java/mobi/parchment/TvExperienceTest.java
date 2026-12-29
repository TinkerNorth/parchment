// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.media.AudioAttributes;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import com.bumptech.glide.Glide;
import java.time.Duration;
import java.util.List;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
public final class TvExperienceTest {

    @Before
    public void resetTvState() {
        TvMode.setOverrideForTest(null);
        Glide.tearDown();
        final Context app = ApplicationProvider.getApplicationContext();
        app.getSharedPreferences(TvAudioFeedback.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit();
        Settings.System.putInt(app.getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, 1);
    }

    @After
    public void tearDownTvState() {
        TvMode.setOverrideForTest(null);
    }

    @Test
    public void manifestDeclaresLeanbackBannerOptionalHardwareAndZeroOrientationLocks()
            throws Exception {
        final Context context = ApplicationProvider.getApplicationContext();
        final PackageManager pm = context.getPackageManager();
        final PackageInfo info =
                pm.getPackageInfo(
                        context.getPackageName(),
                        PackageManager.GET_ACTIVITIES | PackageManager.GET_CONFIGURATIONS);

        final ApplicationInfo appInfo = info.applicationInfo;
        assertThat(appInfo.banner).isEqualTo(R.drawable.tv_banner);
        final Drawable banner = context.getDrawable(R.drawable.tv_banner);
        assertThat(banner).isNotNull();
        // 160dp x 90dp vector rasterizes to exact 320x180px on xhdpi Google TV launcher.
        assertThat(banner.getIntrinsicWidth()).isEqualTo(320);
        assertThat(banner.getIntrinsicHeight()).isEqualTo(180);

        assertOptionalFeature(info.reqFeatures, PackageManager.FEATURE_LEANBACK);
        assertOptionalFeature(info.reqFeatures, PackageManager.FEATURE_TOUCHSCREEN);
        assertOptionalFeature(info.reqFeatures, PackageManager.FEATURE_GAMEPAD);

        final Intent leanbackLaunch =
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        final List<ResolveInfo> resolved = pm.queryIntentActivities(leanbackLaunch, 0);
        assertThat(resolved).isNotEmpty();
        assertThat(resolved.get(0).activityInfo.name).isEqualTo(MenuActivity.class.getName());

        assertThat(info.activities).isNotEmpty();
        for (final ActivityInfo activity : info.activities) {
            assertThat(activity.screenOrientation)
                    .as("Activity %s must not lock screenOrientation for TV", activity.name)
                    .isEqualTo(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }
    }

    @Test
    public void televisionQualifiersApplyOverscanCompactCardHeightAnd10FootCopy() {
        final Context context = ApplicationProvider.getApplicationContext();
        assertThat(TvMode.isTelevision(context)).isTrue();
        final float density = context.getResources().getDisplayMetrics().density;
        assertThat(Math.round(TvMode.overscanHorizontalPx(context) / density)).isEqualTo(48);
        assertThat(Math.round(TvMode.overscanVerticalPx(context) / density)).isEqualTo(27);
        // sw540dp-television overrides values-sw540dp's 400dp height down to 220dp.
        final int cardHeightDp =
                Math.round(
                        context.getResources()
                                        .getDimensionPixelSize(
                                                R.dimen.list_item_vertical_picture_height)
                                / density);
        assertThat(cardHeightDp).isEqualTo(220);
        assertThat(context.getString(R.string.preset_list_view_description))
                .contains("D-pad")
                .doesNotContain("Swipe");
    }

    @Test
    public void menuActivityLaunches10FootParchmentBrowseHomeWithSixRailsHeroPreviewAndCleanBack() {
        final ActivityController<MenuActivity> controller =
                Robolectric.buildActivity(MenuActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final MenuActivity activity = controller.get();
            final TvBrowseHome tvHome = activity.tvHomeForTest();
            assertThat(tvHome).isNotNull();
            assertThat(tvHome.railsForTest()).hasSize(TvBrowseHome.RAIL_COUNT);

            final ListView<?> outer = tvHome.outerShelvesForTest();
            assertThat(outer.getCount()).isEqualTo(TvBrowseHome.RAIL_COUNT);
            assertThat(outer.getClipChildren()).isFalse();
            assertThat(outer.getClipToPadding()).isFalse();
            assertThat(outer.getChildCount()).isPositive();

            final View firstRailRow = outer.getChildAt(0);
            final ListView<?> firstRail = firstRailRow.findViewById(R.id.tv_rail_list);
            assertThat(firstRail).isNotNull();
            assertThat(firstRail.getClipChildren()).isFalse();
            assertThat(firstRail.getClipToPadding()).isFalse();
            assertThat(firstRail.getChildCount()).isGreaterThanOrEqualTo(2);

            final TextView heroTitle = activity.findViewById(R.id.tv_hero_title);
            final String initialHero = heroTitle.getText().toString();
            assertThat(initialHero).isEqualTo(activity.getString(R.string.spatial_gallery_title));

            // Focusing the second card updates the top Instant Preview Hero Banner dynamically
            // and applies GPU-only ObjectAnimator focus lift without setting hasTransientState.
            final View secondCard = firstRail.getChildAt(1);
            assertThat(secondCard.requestFocus()).isTrue();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(heroTitle.getText().toString())
                    .isEqualTo(activity.getString(R.string.coastal_cinema_title))
                    .isNotEqualTo(initialHero);
            assertThat(secondCard.hasTransientState()).isFalse();

            // Recycling resets lift cleanly to 1.0x and 0f translationZ.
            TvFocusHelper.resetForRecycle(secondCard);
            assertThat(secondCard.getScaleX()).isEqualTo(1.0f);
            assertThat(secondCard.getScaleY()).isEqualTo(1.0f);
            assertThat(secondCard.getTranslationZ()).isZero();

            // Confirm key on focused card launches the target activity.
            dispatchKey(firstRail, KeyEvent.KEYCODE_BUTTON_A);
            shadowOf(Looper.getMainLooper()).idle();
            final Intent launched = shadowOf(activity).getNextStartedActivity();
            assertThat(launched).isNotNull();
            assertThat(launched.getComponent().getClassName())
                    .isEqualTo(CoastalCinemaActivity.class.getName());

            // Back key exits cleanly to Google TV launcher without any exit dialog trap.
            dispatchKey(activity, KeyEvent.KEYCODE_BACK);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(ShadowDialog.getLatestDialog()).isNull();
            assertThat(activity.isFinishing()).isTrue();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void allFiveFixedActivitiesSurviveNoActionBarThemeWithoutNullPointer() {
        final Application app = RuntimeEnvironment.getApplication();
        launchWithNoActionBar(
                ArchivePrintsActivity.class, new Intent(app, ArchivePrintsActivity.class));
        launchWithNoActionBar(MotionActivity.class, new Intent(app, MotionActivity.class));
        launchWithNoActionBar(
                SurveyIndexActivity.class, new Intent(app, SurveyIndexActivity.class));
        launchWithNoActionBar(
                CollectionLoadStatesActivity.class,
                new Intent(app, CollectionLoadStatesActivity.class));
        launchWithNoActionBar(FieldNoteActivity.class, FieldNoteActivity.intentFor(app, 0));
    }

    @Test
    public void spatialGalleryClampsWideDeckWidthCyclesModesWithShouldersAndSupportsDeckGamepad() {
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final SpatialGalleryActivity activity = controller.get();
            assertThat(activity.currentMode()).isEqualTo(SpatialGalleryActivity.Mode.COVER_FLOW_3D);

            // Compact TV chrome leaves >= 62% of the 540dp viewport for the 3D stage.
            final View stage = activity.findViewById(R.id.spatial_stage);
            final int rootHeight = activity.<View>findViewById(R.id.spatial_root).getHeight();
            assertThat(rootHeight).isPositive();
            assertThat((float) stage.getHeight() / rootHeight).isGreaterThanOrEqualTo(0.62f);

            // R1 / L1 cycle through all 7 modes.
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_R1);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode())
                    .isEqualTo(SpatialGalleryActivity.Mode.CYLINDRICAL_WHEEL);

            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_L1);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialGalleryActivity.Mode.COVER_FLOW_3D);

            // Wrapping backward from COVER_FLOW_3D reaches CARD_DECK directly.
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_L1);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialGalleryActivity.Mode.CARD_DECK);

            // Card Deck width is clamped to balanced editorial proportions, never 912dp pancake.
            final float density = activity.getResources().getDisplayMetrics().density;
            final int deckWidthDp = Math.round(activity.activeCardWidthPxForTest() / density);
            assertThat(deckWidthDp).isBetween(240, 420);

            // Verify DPAD_LEFT, DPAD_RIGHT, DPAD_UP, BUTTON_X, BUTTON_A, BUTTON_Y, BUTTON_B undo.
            final int initialCount = activity.deckRemainingCount();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_LEFT);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 1);

            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 2);

            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_UP);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 3);

            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_X);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 4);

            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_A);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 5);

            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 6);

            // BUTTON_B undoes the last dismiss when undo stack is non-empty.
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 5);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void coastalCinemaUsesSideBySideLandscapeLayoutAndHandlesMediaAndGamepadKeys() {
        final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final CoastalCinemaActivity activity = controller.get();
            final View header = activity.findViewById(R.id.cinema_player_header);
            final View list = activity.findViewById(R.id.parchment_view);
            // Side-by-side 16:9 split places playlist to the right of hero stage in window coords.
            final int[] headerLoc = new int[2];
            final int[] listLoc = new int[2];
            header.getLocationInWindow(headerLoc);
            list.getLocationInWindow(listLoc);
            assertThat(listLoc[0]).isGreaterThanOrEqualTo(headerLoc[0] + header.getWidth());
            // Clear playlist is surfaced on-screen (not trapped in overflow).
            assertThat(activity.<View>findViewById(R.id.cinema_clear_playlist).getVisibility())
                    .isEqualTo(View.VISIBLE);

            // Media / gamepad keys drive play/pause, seek, flush, next page, and offline toggle.
            assertThat(activity.isManuallyPausedForTest()).isFalse();
            dispatchKey(activity, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            assertThat(activity.isManuallyPausedForTest()).isTrue();

            dispatchKey(activity, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);
            assertThat(activity.seekCoalescerForTest().getPendingPositionMs()).isEqualTo(30_000L);
            dispatchKey(activity, KeyEvent.KEYCODE_MEDIA_REWIND);
            assertThat(activity.seekCoalescerForTest().getAppliedPositionMs()).isEqualTo(30_000L);

            final int countBefore = activity.adapterForTest().getCount();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_X);
            assertThat(activity.adapterForTest().getCount())
                    .isEqualTo(countBefore + CinemaClip.NEXT_PAGE_SIZE);

            final CheckBox offline = activity.findViewById(R.id.cinema_offline);
            assertThat(offline.isChecked()).isFalse();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
            assertThat(offline.isChecked()).isTrue();

            // onTrimMemory(TRIM_MEMORY_UI_HIDDEN) clears prefetched Glide targets cleanly.
            activity.onTrimMemory(Activity.TRIM_MEMORY_UI_HIDDEN);
            assertThat(activity.prefetchTargetCountForTest()).isZero();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void editorialIssueHandsOffFloatingBarFocusAndSupportsShoulderJumps() {
        final ActivityController<EditorialIssueActivity> controller =
                Robolectric.buildActivity(EditorialIssueActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            final EditorialIssueActivity activity = controller.get();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            final int rootHeight = activity.<View>findViewById(R.id.editorial_root).getHeight();
            assertThat((float) list.getHeight() / rootHeight).isGreaterThanOrEqualTo(0.60f);

            // Focus floating Top button, then scroll down to collapse chrome: focus hands off.
            final View floatingTop = activity.findViewById(R.id.editorial_floating_top);
            assertThat(floatingTop.requestFocus()).isTrue();
            list.scrollByPixels(160);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            assertThat(activity.<View>findViewById(R.id.editorial_floating_bar).getVisibility())
                    .isEqualTo(View.GONE);
            assertThat(list.hasFocus()).isTrue();

            // BUTTON_Y switches to 1M mode and R1 jumps forward across 250K milestones.
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            assertThat(activity.isMillionMode()).isTrue();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_R1);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            assertThat(list.getFirstVisiblePosition()).isEqualTo(250_000);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void archivePrintsSupportsDpadReorderArchiveAndUndoWithoutTouch() {
        final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final ArchivePrintsActivity activity = controller.get();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            final long firstId = list.getItemIdAtPosition(0);
            final long secondId = list.getItemIdAtPosition(1);
            assertThat(activity.<View>findViewById(R.id.archive_move_mode).getVisibility())
                    .isEqualTo(View.VISIBLE);

            // Enter reorder mode via BUTTON_Y, move item 0 down to 1, exit via DPAD_CENTER.
            list.getChildAt(0).requestFocus();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
            assertThat(activity.isReorderingForTest()).isTrue();

            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_DOWN);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(list.getItemIdAtPosition(0)).isEqualTo(secondId);
            assertThat(list.getItemIdAtPosition(1)).isEqualTo(firstId);

            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER);
            assertThat(activity.isReorderingForTest()).isFalse();

            // BUTTON_X archives focused row; BUTTON_L1 undoes.
            final int beforeArchive = list.getCount();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getCount()).isEqualTo(beforeArchive - 1);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_L1);
            assertThat(list.getCount()).isEqualTo(beforeArchive);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void printSelectionSupportsConfirmCheckGamepadRangeClearAndZoom() {
        final ActivityController<PrintSelectionActivity> controller =
                Robolectric.buildActivity(PrintSelectionActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final PrintSelectionActivity activity = controller.get();
            final GridView<?> grid = activity.findViewById(R.id.parchment_view);
            assertThat(activity.<View>findViewById(R.id.print_selection_tv_options).getVisibility())
                    .isEqualTo(View.VISIBLE);

            // Confirm key toggles check on focused tile via library #549.
            grid.getChildAt(0).requestFocus();
            dispatchKey(grid, KeyEvent.KEYCODE_DPAD_CENTER);
            assertThat(grid.getCheckedItemIds()).containsExactly(0L);

            // BUTTON_X range-selects from anchor (0) to focused tile (2).
            grid.getChildAt(2).requestFocus();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_X);
            assertThat(grid.getCheckedItemIds()).containsExactly(0L, 1L, 2L);

            // BUTTON_Y clears selection cleanly.
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
            assertThat(grid.getCheckedItemIds()).isEmpty();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void catalogDoesNotAutoFocusImeAndGuideDisablesTextSelectionTrapOnTv() {
        final ActivityController<CatalogActivity> catalogController =
                Robolectric.buildActivity(CatalogActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final CatalogActivity catalog = catalogController.get();
            final EditText query = catalog.findViewById(R.id.catalog_query);
            assertThat(query.isFocused()).isFalse();
            assertThat(query.getImeOptions() & EditorInfo.IME_FLAG_NO_EXTRACT_UI)
                    .isEqualTo(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        } finally {
            catalogController.pause().stop().destroy();
        }

        final Application app = RuntimeEnvironment.getApplication();
        final ActivityController<GuideActivity> guideController =
                Robolectric.buildActivity(
                                GuideActivity.class, GuideActivity.intentFor(app, Guide.COMPOSE))
                        .setup();
        try {
            final GuideActivity guide = guideController.get();
            assertThat(guide.<TextView>findViewById(R.id.guide_source).isTextSelectable())
                    .isFalse();
            assertThat(guide.<TextView>findViewById(R.id.guide_command).isTextSelectable())
                    .isFalse();
        } finally {
            guideController.pause().stop().destroy();
        }
    }

    @Test
    public void demoCarouselShelvesAndParallaxExposeTvOptionsAndShoulderControls() {
        final Application app = RuntimeEnvironment.getApplication();

        // 1. CoastalCarousel: L1/R1 cycles presets, KEYCODE_MENU opens TV options dialog.
        final ActivityController<DemoActivity> carouselController =
                Robolectric.buildActivity(
                                DemoActivity.class,
                                DemoActivity.intentFor(app, Preset.coastalCarousel))
                        .setup();
        try {
            final DemoActivity demo = carouselController.get();
            final MaskedCarouselView<?> gallery = demo.findViewById(R.id.parchment_view);
            final MaskedCarouselView.Preset startPreset = gallery.getPreset();
            dispatchKey(demo, KeyEvent.KEYCODE_BUTTON_R1);
            assertThat(gallery.getPreset()).isNotEqualTo(startPreset);
            dispatchKey(demo, KeyEvent.KEYCODE_MENU);
            final Dialog options = ShadowDialog.getLatestDialog();
            assertThat(options).isNotNull();
            assertThat(options.isShowing()).isTrue();
            options.dismiss();
        } finally {
            carouselController.pause().stop().destroy();
        }

        // 2. CoastalShelves: card root takes 1-step focus and BUTTON_Y opens field note.
        final ActivityController<DemoActivity> shelvesController =
                Robolectric.buildActivity(
                                DemoActivity.class,
                                DemoActivity.intentFor(app, Preset.coastalShelves))
                        .setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final DemoActivity demo = shelvesController.get();
            final ListView<?> outer = demo.findViewById(R.id.parchment_view);
            final ListView<?> firstShelf = outer.getChildAt(0).findViewById(R.id.coastal_shelf);
            final View firstCard = firstShelf.getChildAt(0);
            assertThat(firstCard.findViewById(R.id.coastal_note).isFocusable()).isFalse();
            assertThat(firstCard.requestFocus()).isTrue();
            dispatchKey(demo, KeyEvent.KEYCODE_BUTTON_Y);
            assertThat(demo.<TextView>findViewById(R.id.demo_status).getText().toString())
                    .isEqualTo(demo.getResources().getStringArray(R.array.atlas_notes)[0]);
        } finally {
            shelvesController.pause().stop().destroy();
        }

        // 3. ParallaxGalleryActivity: R1 cycles walks cleanly.
        final ActivityController<ParallaxGalleryActivity> parallaxController =
                Robolectric.buildActivity(
                                ParallaxGalleryActivity.class,
                                ParallaxGalleryActivity.intentFor(app, AtlasWalk.PASSAGE))
                        .setup();
        try {
            final ParallaxGalleryActivity atlas = parallaxController.get();
            final TextView title = atlas.findViewById(R.id.atlas_walk_title);
            assertThat(title.getText().toString())
                    .isEqualTo(atlas.getString(AtlasWalk.PASSAGE.mTitle));
            dispatchKey(atlas, KeyEvent.KEYCODE_BUTTON_R1);
            assertThat(title.getText().toString())
                    .isEqualTo(atlas.getString(AtlasWalk.FIELD_CARDS.mTitle));
        } finally {
            parallaxController.pause().stop().destroy();
        }
    }

    @Test
    public void tvAudioFeedbackUsesSonificationHonorsGatesSuppressesSystemSoundAndReleases() {
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        final SpatialGalleryActivity activity = controller.get();
        final TvAudioFeedback audio = activity.audioForTest();
        assertThat(audio).isNotNull();

        // AudioAttributes use USAGE_ASSISTANCE_SONIFICATION + CONTENT_TYPE_SONIFICATION.
        final AudioAttributes attrs = audio.getAudioAttributes();
        assertThat(attrs.getUsage()).isEqualTo(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);
        assertThat(attrs.getContentType()).isEqualTo(AudioAttributes.CONTENT_TYPE_SONIFICATION);

        // Suppresses duplicate system click sounds while active.
        final View host = activity.activeHost();
        assertThat(host.isSoundEffectsEnabled()).isFalse();

        // Honors user toggle and restores system sound when turned off.
        audio.markAllLoadedForTest();
        audio.playSelectChime();
        assertThat(audio.getPlayCountForTest()).isEqualTo(1);

        audio.setUserEnabled(false);
        assertThat(audio.isActive()).isFalse();
        assertThat(host.isSoundEffectsEnabled()).isTrue();
        audio.playSelectChime();
        assertThat(audio.getPlayCountForTest()).isEqualTo(1);

        // Re-enable user pref, then mute Android system SOUND_EFFECTS_ENABLED=0.
        audio.setUserEnabled(true);
        assertThat(audio.isActive()).isTrue();
        Settings.System.putInt(
                activity.getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, 0);
        audio.onResume();
        assertThat(audio.isSystemSoundEffectsEnabled()).isFalse();
        assertThat(audio.isActive()).isFalse();
        audio.playSelectChime();
        assertThat(audio.getPlayCountForTest()).isEqualTo(1);

        // Releases SoundPool cleanly on onDestroy().
        controller.pause().stop().destroy();
        assertThat(audio.isReleased()).isTrue();
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void coastImageUsesRgb565Caps4KAndTvDecodeBoundsAndRecyclingReusesPixelBuffer() {
        final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).setup();
        try {
            final Activity activity = controller.get();
            final FrameLayout parent = new FrameLayout(activity);
            activity.setContentView(parent);
            final CoastImage image = new CoastImage(activity, null);
            parent.addView(image, 400, 300);
            image.layout(0, 0, 400, 300);
            image.showCentered(R.drawable.atlas_arch);
            final Bitmap decoded = CoastImageTest.awaitBitmap(image);
            assertThat(decoded.getConfig()).isEqualTo(Bitmap.Config.RGB_565);

            // 4K card and tall atlas_pool (724x2172) stay strictly within 1280px card & 1920x1080
            // backdrop bounds on TV.
            final int[] cardBounds =
                    CoastImage.computeDecodeDimensions(
                            activity, R.drawable.atlas_pool, 3840, 2160, false);
            assertThat(cardBounds[0]).isLessThanOrEqualTo(CoastImage.MAX_CARD_DIMENSION_PX);
            assertThat(cardBounds[1]).isLessThanOrEqualTo(CoastImage.MAX_CARD_DIMENSION_PX);

            final int[] backdropBounds =
                    CoastImage.computeDecodeDimensions(
                            activity, R.drawable.atlas_pool, 3840, 2160, true);
            assertThat(backdropBounds[0]).isLessThanOrEqualTo(CoastImage.MAX_BACKDROP_WIDTH_PX);
            assertThat(backdropBounds[1]).isLessThanOrEqualTo(CoastImage.MAX_BACKDROP_HEIGHT_PX);
        } finally {
            controller.pause().stop().destroy();
        }

        // RecyclingActivity.Tides reuses its 160 KB pixel buffer across repeated chart binds.
        RecyclingActivity.Tides.resetBufferAllocationCountForTest();
        final ActivityController<RecyclingActivity> recyclingController =
                Robolectric.buildActivity(RecyclingActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final ListView<RecyclingActivity.Tides> strip =
                    recyclingController.get().findViewById(R.id.parchment_view);
            final RecyclingActivity.Tides adapter = strip.getAdapter();
            for (int day = 0; day < 8; day++) {
                final Object bitmap = adapter.prepareItem(day);
                assertThat(bitmap).isInstanceOf(Bitmap.class);
            }
            assertThat(RecyclingActivity.Tides.getBufferAllocationCountForTest()).isEqualTo(1);
            recyclingController.get().onTrimMemory(Activity.TRIM_MEMORY_UI_HIDDEN);
        } finally {
            recyclingController.pause().stop().destroy();
        }
    }

    private static <T extends Activity> void launchWithNoActionBar(
            final Class<T> clazz, final Intent intent) {
        final ActivityController<T> controller = Robolectric.buildActivity(clazz, intent);
        controller.get().setTheme(android.R.style.Theme_Material_NoActionBar);
        controller.setup();
        assertThat(controller.get().getActionBar()).isNull();
        controller.pause().stop().destroy();
    }

    private static void assertOptionalFeature(
            final FeatureInfo[] features, final String featureName) {
        assertThat(features).isNotNull();
        for (final FeatureInfo feature : features) {
            if (featureName.equals(feature.name)) {
                assertThat(feature.flags & FeatureInfo.FLAG_REQUIRED)
                        .as("Feature %s must be required=false", featureName)
                        .isZero();
                return;
            }
        }
        throw new AssertionError("Missing <uses-feature> declaration for " + featureName);
    }

    private static void dispatchKey(final Activity activity, final int keyCode) {
        final KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
        final KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, keyCode);
        activity.dispatchKeyEvent(down);
        activity.dispatchKeyEvent(up);
    }

    private static void dispatchKey(final View view, final int keyCode) {
        final KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
        final KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, keyCode);
        view.dispatchKeyEvent(down);
        view.dispatchKeyEvent(up);
    }

    private static void advanceDeck(final CardDeckTouchController controller) {
        for (int step = 0; step < 60 && controller.isAnimating(); step++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        shadowOf(Looper.getMainLooper()).idle();
    }
}
