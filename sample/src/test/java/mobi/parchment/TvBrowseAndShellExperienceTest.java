// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static mobi.parchment.TvExperienceTestFixture.assertContentOverscan;
import static mobi.parchment.TvExperienceTestFixture.dispatchKey;
import static mobi.parchment.TvExperienceTestFixture.launchWithNoActionBar;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import java.util.List;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.data.TvBrowseCatalog;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.home.TvBrowseHome;
import mobi.parchment.ui.widget.TvFocusHelper;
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
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
public final class TvBrowseAndShellExperienceTest {
    private final TvExperienceTestFixture mFixture = new TvExperienceTestFixture();

    @Before
    public void resetTvState() {
        mFixture.setUp();
    }

    @After
    public void tearDownTvState() {
        mFixture.tearDown();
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
}
