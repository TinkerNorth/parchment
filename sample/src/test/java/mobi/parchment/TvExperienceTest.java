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
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.media.AudioAttributes;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import com.bumptech.glide.Glide;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.CinemaClip;
import mobi.parchment.data.Guide;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.data.TvBrowseCatalog;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.host.TvAudioEngine;
import mobi.parchment.host.TvMode;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.home.TvBrowseHome;
import mobi.parchment.ui.feature.recycling.TideChartsAdapter;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.ui.widget.SpatialHostViews;
import mobi.parchment.ui.widget.TvFocusHelper;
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

    private Integer mPreviousSoundEffectsEnabled;

    @Before
    public void resetTvState() {
        TvMode.setOverrideForTest(null);
        Glide.tearDown();
        final Context app = ApplicationProvider.getApplicationContext();
        app.getSharedPreferences(TvAudioEngine.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit();
        try {
            mPreviousSoundEffectsEnabled =
                    Integer.valueOf(
                            Settings.System.getInt(
                                    app.getContentResolver(),
                                    Settings.System.SOUND_EFFECTS_ENABLED));
        } catch (final Settings.SettingNotFoundException ignored) {
            mPreviousSoundEffectsEnabled = null;
        }
        Settings.System.putInt(app.getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, 1);
    }

    @After
    public void tearDownTvState() {
        final Context app = ApplicationProvider.getApplicationContext();
        if (mPreviousSoundEffectsEnabled != null) {
            Settings.System.putInt(
                    app.getContentResolver(),
                    Settings.System.SOUND_EFFECTS_ENABLED,
                    mPreviousSoundEffectsEnabled.intValue());
        } else {
            Settings.System.putString(
                    app.getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, null);
        }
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
    public void systemInsetsCanComeAndGoWithoutErasingTvContentOverscan() {
        try (final ActivityController<MotionActivity> controller =
                Robolectric.buildActivity(MotionActivity.class).setup()) {
            final MotionActivity activity = controller.get();
            final View scaffold = activity.findViewById(R.id.sample_scaffold);
            final FrameLayout content = activity.findViewById(R.id.sample_content);
            final View screen = content.getChildAt(0);
            final int top = 2 * TvMode.overscanVerticalPx(activity);
            final WindowInsets systemBars =
                    new WindowInsets.Builder()
                            .setInsets(WindowInsets.Type.systemBars(), Insets.of(0, top, 0, 0))
                            .build();
            scaffold.dispatchApplyWindowInsets(systemBars);
            assertThat(scaffold.getPaddingTop()).isEqualTo(top);
            assertContentOverscan(screen);
            scaffold.dispatchApplyWindowInsets(new WindowInsets.Builder().build());
            assertThat(scaffold.getPaddingTop()).isZero();
            assertContentOverscan(screen);
        }
    }

    private static void assertContentOverscan(final View screen) {
        final Context context = screen.getContext();
        final int horizontal = TvMode.overscanHorizontalPx(context);
        final int vertical = TvMode.overscanVerticalPx(context);
        assertThat(horizontal).isPositive();
        assertThat(vertical).isPositive();
        assertThat(screen.getPaddingLeft()).isGreaterThanOrEqualTo(horizontal);
        assertThat(screen.getPaddingRight()).isGreaterThanOrEqualTo(horizontal);
        assertThat(screen.getPaddingTop()).isGreaterThanOrEqualTo(vertical);
    }

    @Test
    public void retiredBrowseCardCannotReplaceTheHeroAfterDestruction() {
        final ActivityController<MenuActivity> controller =
                Robolectric.buildActivity(MenuActivity.class).setup();
        shadowOf(Looper.getMainLooper()).idle();
        final MenuActivity activity = controller.get();
        final ListView<?> outer = activity.tvHomeForTest().outerShelvesForTest();
        final ListView<?> rail = outer.getChildAt(0).findViewById(R.id.tv_rail_list);
        final View second = rail.getChildAt(1);
        final View.OnFocusChangeListener focus = second.getOnFocusChangeListener();
        final TextView title = activity.findViewById(R.id.tv_hero_title);
        final String before = title.getText().toString();
        assertThat(before).isEqualTo(activity.getString(R.string.spatial_gallery_title));
        assertThat(focus).isNotNull();

        controller.pause().stop().destroy();
        focus.onFocusChange(second, true);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(title.getText().toString()).isEqualTo(before);
        assertThat(second.getTag(R.id.tv_focus_animator_tag)).isNull();
        assertThat(second.getScaleX()).isEqualTo(1f);
    }

    @Test
    public void retiredBrowseCardCannotLaunchADestinationAfterDestruction() {
        final ActivityController<MenuActivity> controller =
                Robolectric.buildActivity(MenuActivity.class).setup();
        shadowOf(Looper.getMainLooper()).idle();
        final MenuActivity activity = controller.get();
        final ListView<?> outer = activity.tvHomeForTest().outerShelvesForTest();
        final ListView<?> rail = outer.getChildAt(0).findViewById(R.id.tv_rail_list);
        final View second = rail.getChildAt(1);
        final long id = rail.getItemIdAtPosition(1);
        final AdapterView.OnItemClickListener activate = rail.getOnItemClickListener();
        assertThat(activate).isNotNull();

        controller.pause().stop().destroy();
        activate.onItemClick(rail, second, 1, id);
        assertThat(shadowOf(activity).getNextStartedActivity()).isNull();
    }

    @Test
    public void destroyedBrowseHomeReleasesSearchAndRailListeners() {
        final ActivityController<MenuActivity> controller =
                Robolectric.buildActivity(MenuActivity.class).setup();
        shadowOf(Looper.getMainLooper()).idle();
        final MenuActivity activity = controller.get();
        final View search = activity.findViewById(R.id.tv_home_search);
        final ListView<?> outer = activity.tvHomeForTest().outerShelvesForTest();
        final ListView<?> rail = outer.getChildAt(0).findViewById(R.id.tv_rail_list);
        final View card = rail.getChildAt(0);
        assertThat(search.hasOnClickListeners()).isTrue();
        assertThat(card.getOnFocusChangeListener()).isNotNull();
        controller.pause().stop().destroy();
        assertThat(search.performClick()).isFalse();
        assertThat(shadowOf(activity).getNextStartedActivity()).isNull();
        assertThat(rail.getOnItemClickListener()).isNull();
        assertThat(rail.getAdapter()).isNull();
        assertThat(outer.getAdapter()).isNull();
        assertThat(card.getTag(R.id.tv_focus_animator_tag)).isNull();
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
            assertThat(tvHome.railsForTest()).hasSize(6);

            // S1 & S4: Clipping container separates shelves from Hero Banner and opaque Hint Bar;
            // no duplicate top-right sound button; all Rail 0 cards use distinct coastal plates.
            final View shelvesContainer = activity.findViewById(R.id.tv_browse_shelves_container);
            final View heroBanner = activity.findViewById(R.id.tv_hero_banner);
            assertThat(shelvesContainer).isNotNull();
            assertThat(((android.view.ViewGroup) shelvesContainer).getClipChildren()).isTrue();
            assertThat(((android.view.ViewGroup) shelvesContainer).getClipToPadding()).isTrue();
            assertThat(shelvesContainer.getTop()).isGreaterThanOrEqualTo(heroBanner.getBottom());
            assertThat(activity.getResources().getColor(R.color.tv_hint_bar_surface, null) >>> 24)
                    .isEqualTo(0xFF);
            assertThat(
                            ((android.view.ViewGroup) activity.findViewById(R.id.tv_home_header))
                                    .getChildCount())
                    .isEqualTo(3);
            final List<TvBrowseCatalog.BrowseItem> rail0Items = tvHome.railsForTest().get(0).mItems;
            for (int index = 1; index < rail0Items.size(); index++) {
                assertThat(rail0Items.get(index).mArtworkRes)
                        .as(
                                "Adjacent Rail 0 cards %d and %d must use distinct plates",
                                index - 1, index)
                        .isNotEqualTo(rail0Items.get(index - 1).mArtworkRes);
            }

            final ListView<?> outer = tvHome.outerShelvesForTest();
            assertThat(outer.getCount()).isEqualTo(6);
            assertThat(outer.getClipChildren()).isFalse();
            assertThat(outer.getClipToPadding()).isFalse();
            assertThat(outer.getChildCount()).isPositive();

            final View firstRailRow = outer.getChildAt(0);
            final ListView<?> firstRail = firstRailRow.findViewById(R.id.tv_rail_list);
            assertThat(firstRail).isNotNull();
            assertThat(firstRail.getClipChildren()).isFalse();
            assertThat(firstRail.getClipToPadding()).isFalse();
            assertThat(firstRail.getChildCount()).isGreaterThanOrEqualTo(2);

            // S2: Cold launch lands initial focus on Rail 0 Card 0 (not top Search button).
            assertThat(firstRail.hasFocus()).isTrue();
            assertThat(firstRail.getPositionForView(firstRail.findFocus())).isZero();

            // S3: Per-rail focus memory restores Rail 0's remembered card across vertical D-pad.
            dispatchKey(firstRail, KeyEvent.KEYCODE_DPAD_RIGHT);
            dispatchKey(firstRail, KeyEvent.KEYCODE_DPAD_RIGHT);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(firstRail.getPositionForView(firstRail.findFocus())).isEqualTo(2);
            dispatchKey(outer, KeyEvent.KEYCODE_DPAD_DOWN);
            shadowOf(Looper.getMainLooper()).idle();
            final View secondRailRow = outer.getChildAt(1);
            final ListView<?> secondRail = secondRailRow.findViewById(R.id.tv_rail_list);
            assertThat(secondRail.hasFocus()).isTrue();
            dispatchKey(outer, KeyEvent.KEYCODE_DPAD_UP);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(firstRail.hasFocus()).isTrue();
            assertThat(firstRail.getPositionForView(firstRail.findFocus())).isEqualTo(2);
            dispatchKey(firstRail, KeyEvent.KEYCODE_DPAD_LEFT);
            dispatchKey(firstRail, KeyEvent.KEYCODE_DPAD_LEFT);
            shadowOf(Looper.getMainLooper()).idle();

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
    public void atlasNavigationRemainsInsideTheOverscanArea() {
        final Application app = RuntimeEnvironment.getApplication();
        final Intent intent =
                SampleNavigator.intent(app, SampleDestination.atlas(AtlasWalk.PASSAGE));
        try (final ActivityController<ParallaxGalleryActivity> controller =
                Robolectric.buildActivity(ParallaxGalleryActivity.class, intent).setup()) {
            final ParallaxGalleryActivity atlas = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            final View heading = atlas.findViewById(R.id.atlas_walk_title);
            final int[] location = new int[2];
            heading.getLocationInWindow(location);
            assertThat(location[0]).isGreaterThanOrEqualTo(TvMode.overscanHorizontalPx(atlas));
            assertThat(location[1]).isGreaterThanOrEqualTo(TvMode.overscanVerticalPx(atlas));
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
        launchWithNoActionBar(
                FieldNoteActivity.class,
                SampleNavigator.intent(app, SampleDestination.fieldNote(0)));
    }

    @Test
    public void channelSwitchFromPinnedPlateKeepsDeckActionsOnTopCard() {
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(SampleDestination.SPATIAL)) {
            final SpatialGalleryActivity activity = controller.get();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.activeHost().getPositionForView(activity.getCurrentFocus()))
                    .isEqualTo(1);
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER);
            assertThat(activity.pinnedCount()).isEqualTo(1);

            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_DOWN);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.CARD_DECK);
            final SpatialHostViews.BaseSpatialHostView deck = activity.activeHost();
            assertThat(deck.hasFocus()).isTrue();
            assertThat(deck.getPositionForView(activity.getCurrentFocus())).isZero();
            final int initialCount = activity.deckRemainingCount();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 1);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount);
            assertThat(deck.getPositionForView(activity.getCurrentFocus())).isZero();
            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_UP);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.COVER_FLOW_3D);
            assertThat(activity.activeHost().getPositionForView(activity.getCurrentFocus()))
                    .isZero();
        }
    }

    @Test
    public void centerPinsTheRestoredSecondPlateWithoutDismissingItOrLeavingTheDeck() {
        final SampleDestination deck = SampleDestination.spatial(SpatialMode.CARD_DECK);
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(deck)) {
            final SpatialGalleryActivity activity = controller.get();
            final int initial = activity.deckRemainingCount();
            final long secondId = activity.activeAdapter().getItemId(1);
            dismissFirstTwoPlates(activity);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            final View restored = assertFocusedPlate(activity, 2);
            assertThat(activity.activeAdapter().getItemId(0)).isEqualTo(secondId);
            assertThat(activity.deckRemainingCount()).isEqualTo(initial - 1);
            assertThat(restored.<TextView>findViewById(R.id.spatial_card_pin).getText().toString())
                    .isEqualTo(activity.getString(R.string.spatial_pin));

            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER);
            shadowOf(Looper.getMainLooper()).idle();
            final View pinned = assertFocusedPlate(activity, 2);
            assertThat(activity.deckRemainingCount()).isEqualTo(initial - 1);
            assertThat(activity.undoCount()).isEqualTo(1);
            assertThat(activity.pinnedCount()).isEqualTo(1);
            assertThat(pinned.<TextView>findViewById(R.id.spatial_card_pin).getText().toString())
                    .isEqualTo(activity.getString(R.string.spatial_pinned));
        }
    }

    @Test
    public void recreatedDeckRestoresDismissedPlatesInReverseOrder() {
        final SampleDestination deck = SampleDestination.spatial(SpatialMode.CARD_DECK);
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(deck)) {
            final int initial = controller.get().deckRemainingCount();
            dismissFirstTwoPlates(controller.get());
            controller.recreate();
            final SpatialGalleryActivity activity = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            trackWindowFocus(activity);
            assertFocusedPlate(activity, 3);
            assertThat(activity.undoCount()).isEqualTo(2);

            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            assertFocusedPlate(activity, 2);
            assertThat(activity.deckRemainingCount()).isEqualTo(initial - 1);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            assertFocusedPlate(activity, 1);
            assertThat(activity.deckRemainingCount()).isEqualTo(initial);
            assertThat(activity.undoCount()).isZero();
        }
    }

    private static void dismissFirstTwoPlates(final SpatialGalleryActivity activity) {
        assertFocusedPlate(activity, 1);
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        advanceDeck(activity.deckController());
        assertFocusedPlate(activity, 2);
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_LEFT);
        advanceDeck(activity.deckController());
        assertFocusedPlate(activity, 3);
        assertThat(activity.undoCount()).isEqualTo(2);
    }

    private static View assertFocusedPlate(final SpatialGalleryActivity activity, final int plate) {
        assertThat(activity.currentMode()).isEqualTo(SpatialMode.CARD_DECK);
        final View focused = activity.getCurrentFocus();
        assertThat(focused).isNotNull();
        assertThat(activity.activeHost().getPositionForView(focused)).isZero();
        final TextView badge = focused.findViewById(R.id.spatial_card_badge);
        assertThat(badge.getText().toString())
                .isEqualTo(activity.getString(R.string.spatial_card_badge, plate));
        return focused;
    }

    @Test
    public void cyclingEveryModeWithTheRightShoulderKeepsFocusOnAPlate() {
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(SampleDestination.SPATIAL)) {
            final SpatialGalleryActivity activity = controller.get();
            final SpatialMode[] modes = SpatialMode.values();
            for (int step = 1; step <= modes.length; step++) {
                dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_R1);
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(activity.currentMode()).isEqualTo(modes[step % modes.length]);
                final View focused = activity.getCurrentFocus();
                final int position = activity.activeHost().getPositionForView(focused);
                assertThat(position)
                        .as("Focused plate in %s", activity.currentMode())
                        .isBetween(0, activity.activeAdapter().getCount() - 1);
                if (activity.currentMode() == SpatialMode.CARD_DECK) {
                    assertFocusedPlate(activity, 1);
                }
            }
        }
    }

    @Test
    public void shoulderSwitchFromModeStripKeepsFocusOnTheChosenChip() {
        final SampleDestination deck = SampleDestination.spatial(SpatialMode.CARD_DECK);
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(deck)) {
            final SpatialGalleryActivity activity = controller.get();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.CARD_DECK);
            assertThat(activity.activeHost().hasFocus())
                    .as("Current focus %s", activity.getCurrentFocus())
                    .isTrue();
            assertThat(activity.activeHost().getPositionForView(activity.getCurrentFocus()))
                    .isZero();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_UP);
            final View chip = activity.findViewById(R.id.spatial_mode_deck);
            assertThat(activity.getCurrentFocus()).isSameAs(chip);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_L1);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.HELIX_DEPTH);
            assertThat(activity.getCurrentFocus()).isSameAs(chip);
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void spatialGalleryDownShelvesTheTopCardAndAdvertisesItsAction() {
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(SampleDestination.SPATIAL)) {
            final SpatialGalleryActivity activity = controller.get();
            assertThat(activity.activeHost().requestFocusFromTouch()).isTrue();
            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_DOWN);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.activeHost().hasFocus()).isTrue();
            final int initialCount = activity.deckRemainingCount();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_DOWN);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 1);
            assertThat(activity.undoCount()).isEqualTo(1);
            final TextView status = activity.findViewById(R.id.spatial_status);
            assertThat(status.getText().toString()).contains("Shelved");
            final TextView hint = activity.findViewById(R.id.tv_hint_text);
            assertThat(hint.getText().toString()).contains("Shelve");
            assertThat(hint.getLayout().getEllipsisCount(0)).isZero();
        }
    }

    @Test
    public void spatialGalleryFocusBeforeWindowAttachmentDoesNotCancelFirstCardFocus() {
        final Context app = ApplicationProvider.getApplicationContext();
        final FrameLayout root = new FrameLayout(app);
        final FrameLayout host = new FrameLayout(app);
        final View strip = new View(app);
        root.addView(strip);
        root.addView(host);
        host.setFocusableInTouchMode(true);
        strip.setFocusableInTouchMode(true);
        assertThat(host.requestFocus()).isTrue();
        TvFocusHelper.requestInitialContentFocus(host);
        assertThat(strip.requestFocus()).isTrue();
        final View card = new View(app);
        card.setFocusableInTouchMode(true);
        host.addView(card);
        final int size = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY);
        root.measure(size, size);
        root.layout(0, 0, 480, 480);
        assertThat(root.findFocus()).isSameAs(card);
    }

    @Test
    public void spatialGalleryConsecutiveChannelSwitchesBeforeLayoutKeepStageFocus() {
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(SampleDestination.SPATIAL)) {
            final SpatialGalleryActivity activity = controller.get();
            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_DOWN);
            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_UP);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.COVER_FLOW_3D);
            assertThat(activity.activeHost().hasFocus()).isTrue();
        }
    }

    @Test
    public void spatialGalleryUpBeforeFirstDeckLayoutKeepsFocusOnTheModeStrip() {
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(SampleDestination.SPATIAL)) {
            final SpatialGalleryActivity activity = controller.get();
            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_DOWN);
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_UP);
            final View chip = activity.findViewById(R.id.spatial_mode_deck);
            assertThat(activity.getCurrentFocus()).isSameAs(chip);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.getCurrentFocus()).isSameAs(chip);
        }
    }

    @Test
    public void lastDismissalMovesFocusToResetAndUndoReturnsItToTheRestoredPlate() {
        final SampleDestination deck = SampleDestination.spatial(SpatialMode.CARD_DECK);
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(deck)) {
            final SpatialGalleryActivity activity = controller.get();
            final int count = activity.deckRemainingCount();
            for (int plate = 1; plate <= count; plate++) {
                assertFocusedPlate(activity, plate);
                dispatchKey(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
                advanceDeck(activity.deckController());
            }
            assertThat(activity.deckRemainingCount()).isZero();
            final View reset = activity.findViewById(R.id.spatial_deck_empty_reset);
            assertThat(reset.isShown()).isTrue();
            assertThat(reset.isFocused()).isTrue();
            controller.recreate();
            final SpatialGalleryActivity restored = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            trackWindowFocus(restored);
            assertThat(restored.deckRemainingCount()).isZero();
            assertThat(restored.findViewById(R.id.spatial_deck_empty_reset).isShown()).isTrue();
            assertThat(restored.getCurrentFocus())
                    .isSameAs(restored.findViewById(R.id.spatial_deck_empty_reset));
            dispatchKey(restored, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(restored.deckRemainingCount()).isEqualTo(1);
            assertFocusedPlate(restored, count);
        }
    }

    @Test
    public void spatialGalleryUpAfterUndoKeepsFocusOnTheModeStrip() {
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(SampleDestination.SPATIAL)) {
            final SpatialGalleryActivity activity = controller.get();
            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_DOWN);
            shadowOf(Looper.getMainLooper()).idle();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
            advanceDeck(activity.deckController());
            assertThat(activity.undoCount()).isEqualTo(1);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            assertThat(activity.undoCount()).isZero();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_UP);
            final View chip = activity.findViewById(R.id.spatial_mode_deck);
            assertThat(activity.getCurrentFocus()).isSameAs(chip);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.getCurrentFocus()).isSameAs(chip);
        }
    }

    @Test
    public void spatialGalleryClampsWideDeckWidthCyclesModesWithShouldersAndSupportsDeckGamepad() {
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final SpatialGalleryActivity activity = controller.get();
            trackWindowFocus(activity);
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.COVER_FLOW_3D);

            // S5a & S5c: Cold launch focuses Card 0 inside spatial_stage and applies 48dp/27dp
            // overscan.
            final View statusView = activity.findViewById(R.id.spatial_status);
            assertThat(statusView.getPaddingLeft())
                    .isGreaterThanOrEqualTo(TvMode.overscanHorizontalPx(activity));
            assertThat(statusView.getPaddingTop())
                    .isGreaterThanOrEqualTo(TvMode.overscanVerticalPx(activity));
            assertThat(activity.activeHost().hasFocus()).isTrue();
            assertThat(activity.activeHost().getPositionForView(activity.activeHost().findFocus()))
                    .isZero();

            // Compact TV chrome leaves >= 62% of the 540dp viewport for the 3D stage.
            final View stage = activity.findViewById(R.id.spatial_stage);
            final int rootHeight = activity.<View>findViewById(R.id.spatial_root).getHeight();
            assertThat(rootHeight).isPositive();
            assertThat((float) stage.getHeight() / rootHeight).isGreaterThanOrEqualTo(0.62f);

            // R1 / L1 cycle through all 7 modes.
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_R1);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.CYLINDRICAL_WHEEL);
            assertThat(activity.activeHost().hasFocus()).isTrue();

            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_L1);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.COVER_FLOW_3D);

            // Wrapping backward from COVER_FLOW_3D reaches CARD_DECK directly.
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_L1);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.CARD_DECK);

            // Card Deck width is clamped to balanced editorial proportions, never 912dp pancake.
            final float density = activity.getResources().getDisplayMetrics().density;
            final int deckWidthDp = Math.round(activity.activeCardWidthPxForTest() / density);
            assertThat(deckWidthDp).isBetween(240, 420);

            // S5c: Buried Card Deck cards (depth > 0) hide subtitle text while top card shows it.
            final SpatialHostViews.BaseSpatialHostView deckHost = activity.activeHost();
            assertThat(deckHost).isNotNull();
            assertThat(deckHost.hasFocus()).isTrue();
            for (int index = 0; index < deckHost.getChildCount(); index++) {
                final View card = deckHost.getChildAt(index);
                final int pos = deckHost.getPositionForView(card);
                final View subtitle = card.findViewById(R.id.spatial_card_subtitle);
                if (pos == 0) {
                    assertThat(subtitle.getAlpha()).isEqualTo(1f);
                } else if (pos > 0) {
                    assertThat(subtitle.getAlpha()).isZero();
                }
            }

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
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 2);
            assertThat(activity.<View>findViewById(R.id.spatial_mode_strip).hasFocus()).isTrue();
            assertThat(deckHost.getChildAt(0).requestFocus()).isTrue();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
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

            // S5b: BUTTON_B undoes the last dismiss and keeps focus firmly on restored top deck
            // card
            // (never jumping up to Cover Flow 3D in spatial_mode_strip!).
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 5);
            assertThat(activity.activeHost().hasFocus()).isTrue();
            assertThat(activity.activeHost().getPositionForView(activity.activeHost().findFocus()))
                    .isZero();
            assertThat(activity.<View>findViewById(R.id.spatial_mode_strip).hasFocus()).isFalse();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w540dp-h960dp-port-television-xhdpi")
    public void portraitCinemaInsetsTheWholePlayerWithoutAddingOverscanTwiceToStatus() {
        try (final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup()) {
            final CoastalCinemaActivity activity = controller.get();
            assertContentOverscan(activity.findViewById(R.id.cinema_root));
            final View status = activity.findViewById(R.id.cinema_status);
            assertThat(status.getPaddingTop()).isLessThan(TvMode.overscanVerticalPx(activity));
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-mdpi")
    public void landscapePhoneRetainsFingerSizedCinemaControls() {
        try (final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup()) {
            final CoastalCinemaActivity cinema = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(TvMode.isTelevision(cinema)).isFalse();
            final int[] controls = {
                R.id.cinema_seek_15,
                R.id.cinema_seek_30,
                R.id.cinema_flush_seek,
                R.id.cinema_replace_src,
                R.id.cinema_next_page,
                R.id.cinema_simulate_error,
                R.id.cinema_clear_playlist,
                R.id.cinema_offline
            };
            final Rect visible = new Rect();
            for (final int id : controls) {
                final View control = cinema.findViewById(id);
                final String name = cinema.getResources().getResourceEntryName(id);
                assertThat(control.isShown()).as(name).isTrue();
                assertThat(control.getGlobalVisibleRect(visible)).as(name).isTrue();
                assertThat(Math.min(visible.width(), visible.height()))
                        .as(name)
                        .isGreaterThanOrEqualTo(TvMode.dpPx(cinema, 48));
            }
        }
    }

    @Test
    public void coastalCinemaUsesSideBySideLandscapeLayoutAndHandlesMediaAndGamepadKeys() {
        final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final CoastalCinemaActivity activity = controller.get();
            assertContentOverscan(activity.findViewById(R.id.cinema_root));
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

            // S6a & S6b: Cold launch focuses Clip 0 in playlist; left-pane buttons & Offline cache
            // fit completely inside the left pane without right-edge clipping.
            final ListView<?> playlist = activity.findViewById(R.id.parchment_view);
            assertThat(playlist.hasFocus()).isTrue();
            assertThat(playlist.getPositionForView(playlist.findFocus())).isZero();
            final View leftPane = (View) header.getParent();
            final View replaceBtn = activity.findViewById(R.id.cinema_replace_src);
            final CheckBox offlineCheck = activity.findViewById(R.id.cinema_offline);
            final int[] leftPaneLoc = new int[2];
            final int[] replaceLoc = new int[2];
            final int[] offlineLoc = new int[2];
            leftPane.getLocationInWindow(leftPaneLoc);
            replaceBtn.getLocationInWindow(replaceLoc);
            offlineCheck.getLocationInWindow(offlineLoc);
            assertThat(replaceLoc[0] + replaceBtn.getWidth())
                    .isLessThanOrEqualTo(leftPaneLoc[0] + leftPane.getWidth());
            assertThat(offlineLoc[0] + offlineCheck.getWidth())
                    .isLessThanOrEqualTo(leftPaneLoc[0] + leftPane.getWidth());

            // Media / gamepad keys drive play/pause, seek, flush, next page, and offline toggle
            // even while paused and while focus is on a playlist clip row (S6c).
            assertThat(activity.isManuallyPausedForTest()).isFalse();
            dispatchKey(activity, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            assertThat(activity.isManuallyPausedForTest()).isTrue();

            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_R1);
            assertThat(activity.seekCoalescerForTest().getPendingPositionMs()).isEqualTo(30_000L);
            dispatchKey(activity, KeyEvent.KEYCODE_MEDIA_REWIND);
            assertThat(activity.seekCoalescerForTest().getAppliedPositionMs()).isEqualTo(30_000L);

            final int countBefore = activity.adapterForTest().getCount();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_X);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.adapterForTest().getCount())
                    .isEqualTo(countBefore + CinemaClip.NEXT_PAGE_SIZE);
            assertThat(playlist.hasFocus()).isTrue();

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
            final View status = activity.findViewById(R.id.editorial_status);
            assertThat(status.getPaddingLeft())
                    .isGreaterThanOrEqualTo(TvMode.overscanHorizontalPx(activity));
            assertThat(status.getPaddingTop())
                    .isGreaterThanOrEqualTo(TvMode.overscanVerticalPx(activity));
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
    public void archivingTheMovingPrintExitsMoveModeAndUndoKeepsItClosed() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            final long first = list.getItemIdAtPosition(0);
            final View toggle = list.getChildAt(0).findViewById(R.id.archive_toggle);
            assertThat(toggle.requestFocusFromTouch()).isTrue();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
            assertThat(activity.isReorderingForTest()).isTrue();
            assertThat(toggle.performClick()).isTrue();
            shadowOf(Looper.getMainLooper()).idle();
            final View confirm = list.getChildAt(0).findViewById(R.id.archive_confirm);
            assertThat(confirm.isShown()).isTrue();
            assertThat(confirm.performClick()).isTrue();
            assertThat(list.getItemIdAtPosition(0)).isNotEqualTo(first);
            assertThat(activity.isReorderingForTest()).isFalse();
            final TextView move = activity.findViewById(R.id.archive_move_mode);
            assertThat(move.getText().toString())
                    .isEqualTo(activity.getString(R.string.archive_move_mode));
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_L1);
            assertThat(list.getItemIdAtPosition(0)).isEqualTo(first);
            assertThat(activity.isReorderingForTest()).isFalse();
        }
    }

    @Test
    public void movingAPrintPastTheVisibleRowsKeepsTheMovedPrintInFocus() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            final int target = list.getChildCount();
            assertThat(target).isBetween(1, list.getCount() - 1);
            final long moved = list.getItemIdAtPosition(0);
            final View toggle = list.getChildAt(0).findViewById(R.id.archive_toggle);
            assertThat(toggle.requestFocusFromTouch()).isTrue();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
            assertThat(activity.isReorderingForTest()).isTrue();
            for (int index = 0; index < target; index++) {
                dispatchKey(activity, KeyEvent.KEYCODE_DPAD_DOWN);
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertThat(list.getItemIdAtPosition(target)).isEqualTo(moved);
            assertThat(list.getLastVisiblePosition()).isGreaterThanOrEqualTo(target);
            assertThat(list.getPositionForView(list.findFocus())).isEqualTo(target);
            assertThat(list.findFocus().getTag()).isEqualTo((int) moved);
            for (int index = target; index > 0; index--) {
                dispatchKey(activity, KeyEvent.KEYCODE_DPAD_UP);
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertThat(list.getItemIdAtPosition(0)).isEqualTo(moved);
            assertThat(list.getPositionForView(list.findFocus())).isZero();
            assertThat(list.findFocus().getTag()).isEqualTo((int) moved);
        }
    }

    @Test
    public void confirmingBeforeLayoutStillFocusesTheMovedPrint() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ListView<?> list = moveAndConfirmBeforeLayout(controller.get());
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(list.getPositionForView(list.findFocus())).isEqualTo(1);
            assertThat(list.findFocus().getTag()).isEqualTo((int) list.getItemIdAtPosition(1));

            // A subsequent choice supersedes the move once its focus has landed.
            final View other = list.getChildAt(1).findViewById(R.id.archive_toggle);
            final long selected = (Integer) other.getTag();
            assertThat(selected).isNotEqualTo(list.getItemIdAtPosition(1));
            assertThat(other.requestFocus()).isTrue();
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            for (int index = 0; index < list.getCount(); index++) {
                assertThat(list.getItemIdAtPosition(index)).isNotEqualTo(selected);
            }
        }
    }

    @Test
    public void archiveBeforeTheNextFrameUsesTheConfirmedPrintInsteadOfItsNeighbor() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ListView<?> list = moveAndConfirmBeforeLayout(controller.get());
            final long moved = list.getItemIdAtPosition(1);
            final long neighbor = list.getItemIdAtPosition(0);
            final long following = list.getItemIdAtPosition(2);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(list.getItemIdAtPosition(0)).isEqualTo(neighbor);
            assertThat(list.getItemIdAtPosition(1)).isEqualTo(following);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_L1);
            assertThat(list.getItemIdAtPosition(1)).isEqualTo(moved);
        }
    }

    private static ListView<?> moveAndConfirmBeforeLayout(final ArchivePrintsActivity activity) {
        shadowOf(Looper.getMainLooper()).idle();
        final ListView<?> list = activity.findViewById(R.id.parchment_view);
        final long moved = list.getItemIdAtPosition(0);
        final View toggle = list.getChildAt(0).findViewById(R.id.archive_toggle);
        assertThat(toggle.requestFocusFromTouch()).isTrue();
        dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_DOWN);
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(activity.isReorderingForTest()).isFalse();
        assertThat(list.getItemIdAtPosition(1)).isEqualTo(moved);
        return list;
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
            // S9: 48dp/27dp overscan on header and cold-launch initial focus on Grid tile 00.
            final View selectionHeader = activity.findViewById(R.id.print_selection_header);
            assertThat(selectionHeader.getPaddingLeft())
                    .isGreaterThanOrEqualTo(TvMode.overscanHorizontalPx(activity));
            assertThat(selectionHeader.getPaddingTop())
                    .isGreaterThanOrEqualTo(TvMode.overscanVerticalPx(activity));
            assertThat(grid.hasFocus()).isTrue();
            assertThat(grid.getPositionForView(grid.findFocus())).isZero();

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
                                GuideActivity.class,
                                SampleNavigator.intent(app, SampleDestination.guide(Guide.COMPOSE)))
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
    public void tvGridSkipsTheNoninteractiveHeadingToFocusTheFirstPrint() {
        final Application app = RuntimeEnvironment.getApplication();
        final Intent intent =
                SampleNavigator.intent(app, SampleDestination.demo(Preset.featuredPrints));
        try (final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(DemoActivity.class, intent).setup()) {
            shadowOf(Looper.getMainLooper()).idle();
            final GridView<?> gallery = controller.get().findViewById(R.id.parchment_view);
            assertThat(gallery.getChildAt(0).isFocusable()).isFalse();
            assertThat(gallery.hasFocus()).isTrue();
            assertThat(gallery.getPositionForView(gallery.findFocus())).isEqualTo(1);
        }
    }

    @Test
    public void demoCarouselShelvesAndParallaxExposeTvOptionsAndShoulderControls() {
        final Application app = RuntimeEnvironment.getApplication();

        // 1. CoastalCarousel: initial focus on Card 0, overscan 48dp/27dp, DPAD_RIGHT expands
        //    Hero card 1 to full width, L1/R1 cycles presets, KEYCODE_MENU opens TV options.
        final ActivityController<DemoActivity> carouselController =
                Robolectric.buildActivity(
                                DemoActivity.class,
                                SampleNavigator.intent(
                                        app, SampleDestination.demo(Preset.coastalCarousel)))
                        .setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final DemoActivity demo = carouselController.get();
            final MaskedCarouselView<?> gallery = demo.findViewById(R.id.parchment_view);
            final View desc = demo.findViewById(R.id.demo_description);
            assertThat(desc.getPaddingLeft())
                    .isGreaterThanOrEqualTo(TvMode.overscanHorizontalPx(demo));
            assertThat(desc.getPaddingTop())
                    .isGreaterThanOrEqualTo(TvMode.overscanVerticalPx(demo));
            assertThat(gallery.hasFocus()).isTrue();
            assertThat(gallery.getPositionForView(gallery.findFocus())).isZero();

            final int heroWidth = gallery.getChildAt(0).getWidth();
            assertThat(gallery.getChildAt(1).getWidth()).isLessThan(heroWidth);
            dispatchKey(demo, KeyEvent.KEYCODE_DPAD_RIGHT);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(gallery.getPositionForView(gallery.findFocus())).isEqualTo(1);
            assertThat(gallery.getCurrentFocalPosition()).isEqualTo(1);
            View card1 = null;
            for (int index = 0; index < gallery.getChildCount(); index++) {
                final View child = gallery.getChildAt(index);
                if (gallery.getPositionForView(child) == 1) {
                    card1 = child;
                    break;
                }
            }
            assertThat(card1).isNotNull();
            assertThat(card1.getWidth()).isEqualTo(heroWidth);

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
                                SampleNavigator.intent(
                                        app, SampleDestination.demo(Preset.coastalShelves)))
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
                                SampleNavigator.intent(
                                        app, SampleDestination.atlas(AtlasWalk.PASSAGE)))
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
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void phoneFieldNotesAcceptTypingAndMenuKeysWithoutTvAudio() {
        assertFieldNoteAcceptsInput(false);
    }

    @Test
    public void tvFieldNotesAcceptTypingAndMenuKeysWithoutTogglingSound() {
        assertFieldNoteAcceptsInput(true);
    }

    private static void assertFieldNoteAcceptsInput(final boolean television) {
        final Application app = RuntimeEnvironment.getApplication();
        final Intent intent =
                SampleNavigator.intent(app, SampleDestination.demo(Preset.editableFieldNotes));
        try (final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(DemoActivity.class, intent).setup()) {
            shadowOf(Looper.getMainLooper()).idle();
            final DemoActivity activity = controller.get();
            final ListView<?> notes = activity.findViewById(R.id.parchment_view);
            final EditText editor = notes.getChildAt(0).findViewById(R.id.field_note_text);
            assertThat(editor.requestFocus()).isTrue();
            dispatchKey(activity, KeyEvent.KEYCODE_M);
            assertThat(editor.getText().toString()).isEqualTo("m");
            if (television) {
                assertThat(activity.tvAudio().isUserEnabled()).isTrue();
            } else {
                assertThat(activity.tvAudio()).isNull();
            }
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_START);
            dispatchKey(activity, KeyEvent.KEYCODE_MENU);
            assertThat(ShadowDialog.getLatestDialog()).isNull();
        }
    }

    @Test
    public void catalogShortcutOnlyConsumesUnmodifiedMOutsideTextEditors() {
        final ActivityController<CatalogActivity> controller =
                Robolectric.buildActivity(CatalogActivity.class).setup();
        try {
            final CatalogActivity activity = controller.get();
            final TextView toggle = activity.findViewById(R.id.tv_sound_toggle);
            assertThat(toggle).isNotNull();
            assertThat(toggle.getText().toString())
                    .isEqualTo(activity.getString(R.string.tv_sound_on));
            final EditText query = activity.findViewById(R.id.catalog_query);
            assertThat(query.requestFocus()).isTrue();
            // Test dispatch independently of the Robolectric keyboard's character map.
            final EditorKeyRecorder keys = new EditorKeyRecorder();
            query.setOnKeyListener(keys);
            assertThat(query.hasFocus()).isTrue();
            dispatchKey(activity, KeyEvent.KEYCODE_M);
            assertThat(keys.mActions).containsExactly(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP);
            assertThat(query.getText().toString()).isEqualTo("m");
            assertThat(toggle.getText().toString())
                    .isEqualTo(activity.getString(R.string.tv_sound_on));
            toggle.setFocusableInTouchMode(true);
            assertThat(toggle.requestFocus()).isTrue();
            final KeyEvent modified =
                    new KeyEvent(
                            0,
                            1,
                            KeyEvent.ACTION_DOWN,
                            KeyEvent.KEYCODE_M,
                            0,
                            KeyEvent.META_CTRL_ON);
            activity.dispatchKeyEvent(modified);
            assertThat(toggle.getText().toString())
                    .isEqualTo(activity.getString(R.string.tv_sound_on));
            final KeyEvent press = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_M);
            final KeyEvent repeat = new KeyEvent(0, 2, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_M, 1);
            assertThat(activity.dispatchKeyEvent(press)).isTrue();
            assertThat(toggle.getText().toString())
                    .isEqualTo(activity.getString(R.string.tv_sound_off));
            assertThat(activity.dispatchKeyEvent(repeat)).isTrue();
            assertThat(toggle.getText().toString())
                    .isEqualTo(activity.getString(R.string.tv_sound_off));
            final KeyEvent release = new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_M);
            assertThat(activity.dispatchKeyEvent(release)).isTrue();
            assertThat(toggle.performClick()).isTrue();
            assertThat(toggle.getText().toString())
                    .isEqualTo(activity.getString(R.string.tv_sound_on));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void resumedBrowseScreenHonorsSoundChangedElsewhereAndMutesOnlyAppCues() {
        try (final ActivityController<MenuActivity> home =
                Robolectric.buildActivity(MenuActivity.class).setup()) {
            final MenuActivity activity = home.get();
            shadowOf(Looper.getMainLooper()).idle();
            final ListView<?> shelves = activity.tvHomeForTest().outerShelvesForTest();
            final ListView<?> rail = shelves.getChildAt(0).findViewById(R.id.tv_rail_list);
            final TvAudioEngine audio = activity.tvAudio();
            audio.markAllLoadedForTest();
            final int initial = audio.getPlayCountForTest();
            moveBrowseFocus(rail, 1);
            assertThat(audio.getPlayCountForTest()).isEqualTo(initial + 1);

            home.pause().stop();
            try (final ActivityController<SpatialGalleryActivity> gallery =
                    openSpatialGallery(SampleDestination.SPATIAL)) {
                dispatchKey(gallery.get(), KeyEvent.KEYCODE_M);
            }
            home.restart().start().resume();
            shadowOf(Looper.getMainLooper()).idle();
            final TextView toggle = activity.findViewById(R.id.tv_sound_toggle);
            assertThat(toggle.getText().toString())
                    .isEqualTo(activity.getString(R.string.tv_sound_off));
            assertThat(rail.isSoundEffectsEnabled()).isTrue();
            final int muted = audio.getPlayCountForTest();
            moveBrowseFocus(rail, 0);
            assertThat(audio.getPlayCountForTest()).isEqualTo(muted);

            dispatchKey(activity, KeyEvent.KEYCODE_M);
            assertThat(rail.isSoundEffectsEnabled()).isFalse();
            final int enabled = audio.getPlayCountForTest();
            moveBrowseFocus(rail, 1);
            assertThat(audio.getPlayCountForTest()).isEqualTo(enabled + 1);
        }
    }

    private static void moveBrowseFocus(final ListView<?> rail, final int position) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        final View card = rail.getChildAt(position);
        assertThat(card.isFocused()).isFalse();
        assertThat(card.requestFocus()).isTrue();
        assertThat(rail.getPositionForView(rail.findFocus())).isEqualTo(position);
    }

    @Test
    public void retiredSoundButtonCannotChangeAnotherScreensPreference() {
        try (final ActivityController<MenuActivity> home =
                Robolectric.buildActivity(MenuActivity.class).setup()) {
            final TvAudioEngine audio = home.get().tvAudio();
            final TextView current = home.get().findViewById(R.id.tv_sound_toggle);
            final View retired;
            final View.OnClickListener listener;
            try (final ActivityController<SpatialGalleryActivity> gallery =
                    openSpatialGallery(SampleDestination.SPATIAL)) {
                assertThat(gallery.get().tvAudio()).isSameAs(audio);
                retired = gallery.get().findViewById(R.id.tv_sound_toggle);
                listener = shadowOf(retired).getOnClickListener();
                assertThat(retired.performClick()).isTrue();
                assertThat(audio.isUserEnabled()).isFalse();
            }
            listener.onClick(retired);
            assertThat(audio.isUserEnabled()).isFalse();
            assertThat(retired.performClick()).isFalse();
            assertThat(current.getText().toString())
                    .isEqualTo(home.get().getString(R.string.tv_sound_off));
            assertThat(current.performClick()).isTrue();
            assertThat(audio.isUserEnabled()).isTrue();
        }
    }

    @Test
    public void aNewAudioEngineRestoresTheLastSoundChoiceAfterAllActivitiesClose() {
        final TvAudioEngine audio;
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(SampleDestination.SPATIAL)) {
            audio = controller.get().tvAudio();
            dispatchKey(controller.get(), KeyEvent.KEYCODE_M);
            assertThat(audio.isUserEnabled()).isFalse();
        }
        assertThat(audio.isReleased()).isTrue();

        try (final ActivityController<MenuActivity> controller =
                Robolectric.buildActivity(MenuActivity.class).setup()) {
            final MenuActivity home = controller.get();
            assertThat(home.tvAudio()).isNotSameAs(audio);
            assertThat(home.tvAudio().isUserEnabled()).isFalse();
            final TextView toggle = home.findViewById(R.id.tv_sound_toggle);
            assertThat(toggle.getText().toString())
                    .isEqualTo(home.getString(R.string.tv_sound_off));
        }
    }

    @Test
    public void simultaneousTvScreensShareAudioAndReleaseItOnlyWithLastOwner() {
        final ActivityController<SpatialGalleryActivity> first =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        final TvAudioEngine audio = first.get().tvAudio();
        final ActivityController<SpatialGalleryActivity> second =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        try {
            assertThat(second.get().tvAudio()).isSameAs(audio);
            dispatchKey(second.get(), KeyEvent.KEYCODE_M);
            final TextView firstToggle = first.get().findViewById(R.id.tv_sound_toggle);
            assertThat(firstToggle.getText().toString())
                    .isEqualTo(first.get().getString(R.string.tv_sound_off));
            dispatchKey(first.get(), KeyEvent.KEYCODE_M);
            second.pause().stop();
            assertThat(audio.isReleased()).isFalse();
            audio.markAllLoadedForTest();
            final int played = audio.getPlayCountForTest();
            audio.playSelectChime();
            assertThat(audio.getPlayCountForTest()).isEqualTo(played + 1);
            first.pause().stop();
            audio.playSelectChime();
            assertThat(audio.getPlayCountForTest()).isEqualTo(played + 1);
            first.restart().start().resume();
            audio.playSelectChime();
            assertThat(audio.getPlayCountForTest()).isEqualTo(played + 2);
        } finally {
            second.destroy();
            assertThat(audio.isReleased()).isFalse();
            first.pause().stop().destroy();
        }
        assertThat(audio.isReleased()).isTrue();
    }

    @Test
    public void tvAudioFeedbackUsesSonificationHonorsGatesSuppressesSystemSoundAndReleases() {
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        final SpatialGalleryActivity activity = controller.get();
        final TvAudioEngine audio = activity.tvAudio();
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
        controller.pause().resume();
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

        // TideChartsAdapter reuses its 160 KB pixel buffer across repeated chart binds.
        TideChartsAdapter.resetBufferAllocationCountForTest();
        final ActivityController<RecyclingActivity> recyclingController =
                Robolectric.buildActivity(RecyclingActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final ListView<TideChartsAdapter> strip =
                    recyclingController.get().findViewById(R.id.parchment_view);
            final TideChartsAdapter adapter = strip.getAdapter();
            for (int day = 0; day < 8; day++) {
                final Object bitmap = adapter.prepareItem(day);
                assertThat(bitmap).isInstanceOf(Bitmap.class);
            }
            assertThat(TideChartsAdapter.getBufferAllocationCountForTest()).isEqualTo(1);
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

    private static ActivityController<SpatialGalleryActivity> openSpatialGallery(
            final SampleDestination destination) {
        final Context app = ApplicationProvider.getApplicationContext();
        final Intent intent = SampleNavigator.intent(app, destination);
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class, intent).setup();
        shadowOf(Looper.getMainLooper()).idle();
        trackWindowFocus(controller.get());
        return controller;
    }

    // Robolectric keeps Activity.getCurrentFocus() separate from the window's focus.
    private static void trackWindowFocus(final Activity activity) {
        final View decor = activity.getWindow().getDecorView();
        shadowOf(activity).setCurrentFocus(decor.findFocus());
        decor.getViewTreeObserver().addOnGlobalFocusChangeListener(new WindowFocus(activity));
    }

    private static final class WindowFocus implements ViewTreeObserver.OnGlobalFocusChangeListener {
        private final Activity mActivity;

        WindowFocus(final Activity activity) {
            mActivity = activity;
        }

        @Override
        public void onGlobalFocusChanged(final View oldFocus, final View newFocus) {
            shadowOf(mActivity).setCurrentFocus(newFocus);
        }
    }

    private static final class EditorKeyRecorder implements View.OnKeyListener {
        private final List<Integer> mActions = new ArrayList<>();

        @Override
        public boolean onKey(final View view, final int keyCode, final KeyEvent event) {
            assertThat(keyCode).isEqualTo(KeyEvent.KEYCODE_M);
            mActions.add(event.getAction());
            return false;
        }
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

    @Test
    public void theNewlyFocusedPrintSupersedesTheConfirmedMoveBeforePreDraw() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ListView<?> list = moveAndConfirmBeforeLayout(controller.get());
            focusThirdPrintBeforeDraw(list);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getItemIdAtPosition(1)).isZero();
            assertThat(list.getItemIdAtPosition(2)).isEqualTo(3L);
        }
    }

    @Test
    public void pendingFocusDoesNotStealTheNewlyFocusedPrintAtPreDraw() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ListView<?> list = moveAndConfirmBeforeLayout(controller.get());
            focusThirdPrintBeforeDraw(list);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(list.findFocus()).isNotNull();
            assertThat(list.findFocus().getTag()).isEqualTo(2);
        }
    }

    private static void focusThirdPrintBeforeDraw(final ListView<?> list) {
        list.measure(
                View.MeasureSpec.makeMeasureSpec(list.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(list.getHeight(), View.MeasureSpec.EXACTLY));
        list.layout(list.getLeft(), list.getTop(), list.getRight(), list.getBottom());
        for (int index = 0; index < list.getChildCount(); index++) {
            final View toggle = list.getChildAt(index).findViewById(R.id.archive_toggle);
            if (Integer.valueOf(2).equals(toggle.getTag())) {
                assertThat(toggle.requestFocusFromTouch()).isTrue();
                assertThat(list.findFocus()).isSameAs(toggle);
                return;
            }
        }
        throw new AssertionError("Expected print 2 to be bound");
    }

    @Test
    public void choosingSoundBeforePreDrawCancelsTheArchiveShortcutTarget() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            final ListView<?> list = moveAndConfirmBeforeLayout(activity);
            final int count = list.getCount();
            final View sound = activity.findViewById(R.id.tv_sound_toggle);
            assertThat(sound.requestFocusFromTouch()).isTrue();
            assertThat(sound.isFocused()).isTrue();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getCount()).isEqualTo(count);
            assertThat(list.getItemIdAtPosition(1)).isZero();
            assertThat(activity.findViewById(R.id.archive_result).getVisibility())
                    .isEqualTo(View.GONE);
        }
    }

    @Test
    public void pendingMoveCannotTakeFocusBackFromTheSoundControl() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            moveAndConfirmBeforeLayout(activity);
            final View sound = activity.findViewById(R.id.tv_sound_toggle);
            assertThat(sound.requestFocusFromTouch()).isTrue();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.getWindow().getDecorView().findFocus()).isSameAs(sound);
        }
    }

    @Test
    public void returningToMoveBeforeDrawDoesNotReviveTheArchiveShortcut() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            final ListView<?> list = moveAndConfirmBeforeLayout(activity);
            final int count = list.getCount();
            chooseSoundThenMove(activity);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getCount()).isEqualTo(count);
            assertThat(list.getItemIdAtPosition(1)).isZero();
        }
    }

    @Test
    public void returningToMoveBeforeDrawKeepsFocusOnMove() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            moveAndConfirmBeforeLayout(activity);
            chooseSoundThenMove(activity);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.findViewById(R.id.archive_move_mode).isFocused()).isTrue();
        }
    }

    private static void chooseSoundThenMove(final ArchivePrintsActivity activity) {
        assertThat(activity.findViewById(R.id.tv_sound_toggle).requestFocusFromTouch()).isTrue();
        assertThat(activity.findViewById(R.id.archive_move_mode).requestFocusFromTouch()).isTrue();
    }

    @Test
    public void reattachingPrintsBeforeDrawDropsThePendingArchiveTarget() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ArchivePrintsActivity activity = controller.get();
            final ListView<?> list = moveAndConfirmBeforeLayout(activity);
            final int count = list.getCount();
            final ViewGroup parent = (ViewGroup) list.getParent();
            final int index = parent.indexOfChild(list);
            parent.removeView(list);
            parent.addView(list, index);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getCount()).isEqualTo(count);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.findViewById(R.id.archive_move_mode).isFocused()).isTrue();
        }
    }

    @Test
    public void secondArchiveBeforeLayoutLeavesTheNeighborAndUndoTargetAlone() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            final ListView<?> list = moveAndConfirmBeforeLayout(controller.get());
            final int original = list.getCount();
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(list.getCount()).isEqualTo(original - 1);
            assertThat(list.getItemIdAtPosition(0)).isEqualTo(1L);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_L1);
            assertThat(list.getItemIdAtPosition(1)).isZero();
        }
    }

    @Test
    public void archiveShortcutLeavesPrintsAloneWhenTheHeaderHasFocus() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            shadowOf(Looper.getMainLooper()).idle();
            final ListView<?> list = controller.get().findViewById(R.id.parchment_view);
            final int original = list.getCount();
            final View header = controller.get().findViewById(R.id.archive_move_mode);
            assertThat(header.requestFocusFromTouch()).isTrue();
            assertThat(header.isFocused()).isTrue();
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getCount()).isEqualTo(original);
            assertThat(list.getItemIdAtPosition(0)).isZero();
        }
    }

    @Test
    public void confirmingWithoutMovingStillArchivesTheFocusedPrint() {
        try (final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup()) {
            shadowOf(Looper.getMainLooper()).idle();
            final ListView<?> list = controller.get().findViewById(R.id.parchment_view);
            final View toggle = list.getChildAt(2).findViewById(R.id.archive_toggle);
            assertThat(toggle.requestFocusFromTouch()).isTrue();
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_Y);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_DPAD_CENTER);
            dispatchKey(controller.get(), KeyEvent.KEYCODE_BUTTON_X);
            assertThat(list.getItemIdAtPosition(0)).isZero();
            assertThat(list.getItemIdAtPosition(2)).isEqualTo(3L);
        }
    }
}
