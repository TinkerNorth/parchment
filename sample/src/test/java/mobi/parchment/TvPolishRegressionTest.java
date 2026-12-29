// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.Insets;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;
import android.view.ContextThemeWrapper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import com.bumptech.glide.Glide;
import java.time.Duration;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.PlaybackFocusConfig;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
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
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class TvPolishRegressionTest {

    @Before
    public void resetState() {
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
    public void tearDownState() {
        TvMode.setOverrideForTest(null);
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void spatialGalleryR1CycleInNonTouchTvModeKeepsFocusOnCardsHandlesEmptyDeckAndCenters() {
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final SpatialGalleryActivity activity = controller.get();
            setNonTouchMode(activity);
            assertThat(activity.findViewById(R.id.spatial_root).isInTouchMode()).isFalse();
            assertThat(activity.activeHost().hasFocus()).isTrue();

            // Cycle R1 x6 all the way from COVER_FLOW_3D into CARD_DECK in non-touch TV mode.
            for (int step = 0; step < 6; step++) {
                dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_R1);
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(activity.findViewById(R.id.spatial_mode_cover_flow).isFocused())
                        .as("Step %d must not drop focus onto spatial_mode_cover_flow", step + 1)
                        .isFalse();
                assertThat(activity.findViewById(R.id.spatial_mode_strip).hasFocus())
                        .as("Step %d must keep focus out of mode strip", step + 1)
                        .isFalse();
                assertThat(activity.activeHost().hasFocus())
                        .as("Step %d must keep focus on card content", step + 1)
                        .isTrue();
            }

            assertThat(activity.currentMode()).isEqualTo(SpatialGalleryActivity.Mode.CARD_DECK);
            final View topCard = findChildForPosition(activity.activeHost(), 0);
            assertThat(topCard).isNotNull();
            assertThat(topCard.getTop()).isPositive();

            // Dismiss all cards and assert focus lands on spatial_deck_empty_reset.
            for (int guard = 0; guard < 20 && activity.deckRemainingCount() > 0; guard++) {
                dispatchKey(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
                advanceDeck(activity.deckController());
            }
            assertThat(activity.deckRemainingCount()).isZero();
            assertThat(activity.findViewById(R.id.spatial_deck_empty_reset).isFocused()).isTrue();

            // Leaving and re-entering an empty CARD_DECK focuses spatial_deck_empty_reset.
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_L1);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialGalleryActivity.Mode.HELIX_DEPTH);
            assertThat(activity.activeHost().hasFocus()).isTrue();

            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_R1);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialGalleryActivity.Mode.CARD_DECK);
            assertThat(activity.findViewById(R.id.spatial_deck_empty_reset).isFocused()).isTrue();

            // Undoing from empty deck returns focus cleanly to the restored top card.
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.deckRemainingCount()).isEqualTo(1);
            assertThat(activity.activeHost().hasFocus()).isTrue();

            // Focusing a mode chip intentionally keeps focus in spatial_mode_strip on click.
            final View cubeChip = activity.findViewById(R.id.spatial_mode_cube);
            assertThat(cubeChip.requestFocus()).isTrue();
            cubeChip.performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialGalleryActivity.Mode.CARD_CUBE);
            assertThat(activity.findViewById(R.id.spatial_mode_strip).hasFocus()).isTrue();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void spatialGalleryCardDeckDpadDownEscapesToHintBarWithoutDismissing() {
        final Application app = RuntimeEnvironment.getApplication();
        final Intent intent =
                new Intent(app, SpatialGalleryActivity.class)
                        .putExtra(SpatialGalleryActivity.EXTRA_MODE, "deck");
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class, intent).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final SpatialGalleryActivity activity = controller.get();
            setNonTouchMode(activity);
            assertThat(
                            activity.deckController()
                                    .isDirectionAllowed(
                                            CardDeckTouchController.SwipeDirection.DOWN))
                    .isFalse();
            assertThat(activity.deckController().isKeyboardControlEnabled()).isFalse();
            assertThat(activity.activeHost().hasFocus()).isTrue();

            final int countBefore = activity.deckRemainingCount();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_DOWN);
            advanceDeck(activity.deckController());

            assertThat(activity.deckRemainingCount()).isEqualTo(countBefore);
            assertThat(activity.findViewById(R.id.tv_hint_bar).hasFocus()).isTrue();
            assertThat(activity.findViewById(R.id.tv_sound_toggle).isFocused()).isTrue();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void tvAudioFeedbackSyncsAcrossActivitiesOnResume() {
        final ActivityController<MenuActivity> menuController =
                Robolectric.buildActivity(MenuActivity.class).setup();
        final ActivityController<SpatialGalleryActivity> spatialController =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final MenuActivity menu = menuController.get();
            final SpatialGalleryActivity spatial = spatialController.get();
            final TvBrowseHome tvHome = menu.tvHomeForTest();
            assertThat(tvHome).isNotNull();
            assertThat(tvHome.audioForTest().isUserEnabled()).isTrue();
            assertThat(spatial.audioForTest().isUserEnabled()).isTrue();

            // Toggle Sound: Off inside SpatialGalleryActivity.
            dispatchKey(spatial, KeyEvent.KEYCODE_M);
            assertThat(spatial.audioForTest().isUserEnabled()).isFalse();
            assertThat(spatial.<Button>findViewById(R.id.tv_sound_toggle).getText().toString())
                    .isEqualTo(spatial.getString(R.string.tv_sound_off));

            // Returning to MenuActivity refreshes both earcon state and Sound chip on onResume().
            menuController.pause().resume();
            assertThat(tvHome.audioForTest().isUserEnabled()).isFalse();
            assertThat(menu.<Button>findViewById(R.id.tv_sound_toggle).getText().toString())
                    .isEqualTo(menu.getString(R.string.tv_sound_off));

            // Toggle back on in MenuActivity and resume SpatialGalleryActivity.
            dispatchKey(menu, KeyEvent.KEYCODE_M);
            assertThat(tvHome.audioForTest().isUserEnabled()).isTrue();
            spatialController.pause().resume();
            assertThat(spatial.audioForTest().isUserEnabled()).isTrue();
            assertThat(spatial.<Button>findViewById(R.id.tv_sound_toggle).getText().toString())
                    .isEqualTo(spatial.getString(R.string.tv_sound_on));
        } finally {
            spatialController.pause().stop().destroy();
            menuController.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void keycodeMAndMenuAreNotStolenOnPhoneAndAudioIsNotAllocatedOnNonTv() {
        final Application app = RuntimeEnvironment.getApplication();

        final ActivityController<DemoActivity> demoController =
                Robolectric.buildActivity(
                                DemoActivity.class,
                                DemoActivity.intentFor(app, Preset.editableFieldNotes))
                        .setup();
        try {
            final DemoActivity demo = demoController.get();
            assertThat(demo.audioForTest()).isNull();
            final ListView<?> list = demo.findViewById(R.id.parchment_view);
            final EditText editor = list.getChildAt(0).findViewById(R.id.field_note_text);
            assertThat(editor.requestFocus()).isTrue();
            assertThat(TvMode.findCurrentFocus(demo)).isSameAs(editor);
            assertThat(TvMode.isEditingText(demo)).isTrue();

            // Typing 'm' must not be stolen by DemoActivity.
            final KeyEvent downM = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_M);
            demo.dispatchKeyEvent(downM);
            assertThat(ShadowDialog.getLatestDialog()).isNull();

            // KEYCODE_MENU on phone must not pop TV options dialog.
            dispatchKey(demo, KeyEvent.KEYCODE_MENU);
            assertThat(ShadowDialog.getLatestDialog()).isNull();
        } finally {
            demoController.pause().stop().destroy();
        }

        // Verify all 6 other activities also avoid TvAudioFeedback allocation and M/MENU theft.
        assertNonTvActivityBehavior(
                SpatialGalleryActivity.class,
                new Intent(app, SpatialGalleryActivity.class),
                activity -> assertThat(activity.audioForTest()).isNull());
        assertNonTvActivityBehavior(
                CoastalCinemaActivity.class,
                new Intent(app, CoastalCinemaActivity.class),
                activity -> assertThat(activity.audioForTest()).isNull());
        assertNonTvActivityBehavior(
                EditorialIssueActivity.class,
                new Intent(app, EditorialIssueActivity.class),
                activity -> assertThat(activity.audioForTest()).isNull());
        assertNonTvActivityBehavior(
                ParallaxGalleryActivity.class,
                ParallaxGalleryActivity.intentFor(app, AtlasWalk.PASSAGE),
                activity -> assertThat(activity.audioForTest()).isNull());
        assertNonTvActivityBehavior(
                PrintSelectionActivity.class,
                new Intent(app, PrintSelectionActivity.class),
                activity -> assertThat(activity.audioForTest()).isNull());
        assertNonTvActivityBehavior(
                ArchivePrintsActivity.class,
                new Intent(app, ArchivePrintsActivity.class),
                activity -> assertThat(activity.audioForTest()).isNull());
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void keycodeMAndMenuAreNotStolenInsideFocusedTextEditorOnTv() {
        final Application app = RuntimeEnvironment.getApplication();
        final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(
                                DemoActivity.class,
                                DemoActivity.intentFor(app, Preset.editableFieldNotes))
                        .setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final DemoActivity demo = controller.get();
            final TvAudioFeedback audio = demo.audioForTest();
            assertThat(audio).isNotNull();
            assertThat(audio.isUserEnabled()).isTrue();

            final ListView<?> list = demo.findViewById(R.id.parchment_view);
            final EditText editor = list.getChildAt(0).findViewById(R.id.field_note_text);
            assertThat(editor.requestFocus()).isTrue();
            assertThat(TvMode.findCurrentFocus(demo)).isSameAs(editor);
            assertThat(TvMode.isEditingText(demo)).isTrue();

            dispatchKey(demo, KeyEvent.KEYCODE_M);
            assertThat(audio.isUserEnabled()).isTrue();

            dispatchKey(demo, KeyEvent.KEYCODE_MENU);
            assertThat(ShadowDialog.getLatestDialog()).isNull();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(
            sdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void tvOverscanSurvivesEmptyWindowInsetsOnFitsSystemWindowsRoot() {
        final ActivityController<MotionActivity> controller =
                Robolectric.buildActivity(MotionActivity.class).setup();
        try {
            final MotionActivity activity = controller.get();
            final ViewGroup content = activity.findViewById(android.R.id.content);
            final View root = content.getChildAt(0);
            assertThat(root.getFitsSystemWindows()).isTrue();

            final int overscanH = TvMode.overscanHorizontalPx(activity);
            final int overscanV = TvMode.overscanVerticalPx(activity);

            // Dispatching empty (0, 0, 0, 0) TV WindowInsets must NOT wipe overscan back to 0.
            final WindowInsets empty = new WindowInsets.Builder().build();
            root.dispatchApplyWindowInsets(empty);
            assertThat(root.getPaddingLeft()).isGreaterThanOrEqualTo(overscanH);
            assertThat(root.getPaddingTop()).isGreaterThanOrEqualTo(overscanV);
            assertThat(root.getPaddingRight()).isGreaterThanOrEqualTo(overscanH);
            assertThat(root.getPaddingBottom()).isGreaterThanOrEqualTo(overscanV);

            // Larger system insets must still be respected without shrinking below overscan.
            final WindowInsets tallTop =
                    new WindowInsets.Builder()
                            .setInsets(WindowInsets.Type.systemBars(), Insets.of(0, 120, 0, 0))
                            .build();
            root.dispatchApplyWindowInsets(tallTop);
            assertThat(root.getPaddingTop()).isGreaterThanOrEqualTo(120);
            assertThat(root.getPaddingLeft()).isGreaterThanOrEqualTo(overscanH);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void tvNavigationFocusMovesPlayEarconsWhenOnStaySilentWhenOffAndUnmanageDetachedHosts() {
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final SpatialGalleryActivity activity = controller.get();
            final TvAudioFeedback audio = activity.audioForTest();
            assertThat(audio).isNotNull();
            audio.markAllLoadedForTest();

            final SpatialHostViews.BaseSpatialHostView initialHost = activity.activeHost();
            assertThat(initialHost).isNotNull();
            assertThat(initialHost.isSoundEffectsEnabled()).isFalse();
            assertThat(audio.managedViewCountForTest()).isEqualTo(1);
            assertThat(audio.focusTickHostCountForTest()).isEqualTo(1);

            final View card0 = findChildForPosition(initialHost, 0);
            final View card1 = findChildForPosition(initialHost, 1);
            final View card2 = findChildForPosition(initialHost, 2);
            assertThat(card0).isNotNull();
            assertThat(card1).isNotNull();
            assertThat(card2).isNotNull();

            card0.requestFocus();
            final int beforeMove = audio.getPlayCountForTest();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            card1.requestFocus();
            assertThat(audio.getPlayCountForTest()).isEqualTo(beforeMove + 1);

            // Turning Sound: Off silences earcon focus ticks AND keeps system sounds suppressed.
            audio.setUserEnabled(false);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            card2.requestFocus();
            assertThat(audio.getPlayCountForTest()).isEqualTo(beforeMove + 1);
            assertThat(initialHost.isSoundEffectsEnabled()).isFalse();

            // Mode switching unmanages detached hosts so no host leaks in TvAudioFeedback.
            for (int step = 0; step < 6; step++) {
                dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_R1);
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertThat(initialHost.isSoundEffectsEnabled()).isTrue();
            assertThat(audio.managedViewCountForTest()).isEqualTo(1);
            assertThat(audio.focusTickHostCountForTest()).isZero();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void tvFocusHelperSkipsNonFocusableHeadersAndCleansUpAnimatorsOnDetach() {
        final Application app = RuntimeEnvironment.getApplication();

        // FeaturedPrints has a non-focusable TextView heading at adapter position 0.
        final ActivityController<DemoActivity> featuredController =
                Robolectric.buildActivity(
                                DemoActivity.class,
                                DemoActivity.intentFor(app, Preset.featuredPrints))
                        .setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final GridView<?> grid = featuredController.get().findViewById(R.id.parchment_view);
            assertThat(grid.hasFocus()).isTrue();
            assertThat(grid.getPositionForView(grid.findFocus())).isEqualTo(1);
        } finally {
            featuredController.pause().stop().destroy();
        }

        // ChapterFieldGuide has a non-focusable chapter header at adapter position 0.
        final ActivityController<DemoActivity> chapterController =
                Robolectric.buildActivity(
                                DemoActivity.class,
                                DemoActivity.intentFor(app, Preset.chapterFieldGuide))
                        .setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final GridPatternView<?> grid =
                    chapterController.get().findViewById(R.id.parchment_view);
            assertThat(grid.hasFocus()).isTrue();
            assertThat(grid.getPositionForView(grid.findFocus())).isEqualTo(1);
        } finally {
            chapterController.pause().stop().destroy();
        }

        // Focus-lift animator cancels and clears tag on detach and on normal animation end.
        final ActivityController<Activity> hostController =
                Robolectric.buildActivity(Activity.class).setup();
        try {
            final Activity hostActivity = hostController.get();
            final FrameLayout parent = new FrameLayout(hostActivity);
            final View card = new View(hostActivity);
            parent.addView(card, 100, 100);
            hostActivity.setContentView(parent);
            assertThat(card.isAttachedToWindow()).isTrue();

            TvFocusHelper.applyFocusLift(card, true);
            assertThat(card.getTag(R.id.tv_focus_animator_tag)).isNotNull();

            parent.removeView(card);
            assertThat(card.getTag(R.id.tv_focus_animator_tag)).isNull();

            // Re-attach and let animation run to completion: onAnimationEnd clears the tag.
            parent.addView(card, 100, 100);
            TvFocusHelper.applyFocusLift(card, true);
            assertThat(card.getTag(R.id.tv_focus_animator_tag)).isNotNull();
            shadowOf(Looper.getMainLooper())
                    .idleFor(Duration.ofMillis(TvFocusHelper.ANIMATION_DURATION_MS + 50L));
            assertThat(card.getTag(R.id.tv_focus_animator_tag)).isNull();
        } finally {
            hostController.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void parallaxArchiveAndLandscapeCinemaApplyCorrectTvOverscan() {
        final Application app = RuntimeEnvironment.getApplication();

        final ActivityController<ParallaxGalleryActivity> parallaxController =
                Robolectric.buildActivity(
                                ParallaxGalleryActivity.class,
                                ParallaxGalleryActivity.intentFor(app, AtlasWalk.PASSAGE))
                        .setup();
        try {
            final ParallaxGalleryActivity atlas = parallaxController.get();
            final ViewGroup content = atlas.findViewById(android.R.id.content);
            final View root = content.getChildAt(0);
            assertThat(root.getPaddingLeft())
                    .isGreaterThanOrEqualTo(TvMode.overscanHorizontalPx(atlas));
            assertThat(root.getPaddingTop())
                    .isGreaterThanOrEqualTo(TvMode.overscanVerticalPx(atlas));
        } finally {
            parallaxController.pause().stop().destroy();
        }

        final ActivityController<ArchivePrintsActivity> archiveController =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup();
        try {
            final ArchivePrintsActivity archive = archiveController.get();
            final View header = archive.findViewById(R.id.archive_header);
            final ViewGroup.MarginLayoutParams lp =
                    (ViewGroup.MarginLayoutParams) header.getLayoutParams();
            assertThat(lp.getMarginStart()).isZero();
            assertThat(lp.getMarginEnd()).isZero();
            assertThat(header.getPaddingLeft()).isEqualTo(TvMode.overscanHorizontalPx(archive));
            assertThat(header.getPaddingTop()).isEqualTo(TvMode.overscanVerticalPx(archive));
        } finally {
            archiveController.pause().stop().destroy();
        }

        final ActivityController<CoastalCinemaActivity> cinemaController =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        try {
            final CoastalCinemaActivity cinema = cinemaController.get();
            final View cinemaContent = cinema.findViewById(R.id.cinema_content);
            assertThat(cinemaContent).isNotNull();
            assertThat(cinemaContent.getPaddingLeft())
                    .isGreaterThanOrEqualTo(TvMode.overscanHorizontalPx(cinema));
            assertThat(cinemaContent.getPaddingTop())
                    .isGreaterThanOrEqualTo(TvMode.overscanVerticalPx(cinema));
        } finally {
            cinemaController.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w540dp-h960dp-port-television-xhdpi")
    public void portraitTvCoastalCinemaAppliesOverscanToRootNotStatusText() {
        final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        try {
            final CoastalCinemaActivity cinema = controller.get();
            assertThat(cinema.<View>findViewById(R.id.cinema_content)).isNull();
            final View root = cinema.findViewById(R.id.cinema_root);
            final View status = cinema.findViewById(R.id.cinema_status);
            assertThat(root.getPaddingLeft())
                    .isGreaterThanOrEqualTo(TvMode.overscanHorizontalPx(cinema));
            assertThat(root.getPaddingTop())
                    .isGreaterThanOrEqualTo(TvMode.overscanVerticalPx(cinema));
            assertThat(status.getPaddingTop()).isLessThan(TvMode.overscanVerticalPx(cinema));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-mdpi")
    public void landscapePhonePreserves48dpTouchTargetsAndHidesClearPlaylistButton() {
        final ActivityController<EditorialIssueActivity> editorialController =
                Robolectric.buildActivity(EditorialIssueActivity.class).setup();
        try {
            final EditorialIssueActivity editorial = editorialController.get();
            assertThat(editorial.findViewById(R.id.editorial_add_preface).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
            assertThat(editorial.findViewById(R.id.editorial_toggle_all).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
            assertThat(editorial.findViewById(R.id.editorial_jump_feature).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
            assertThat(editorial.findViewById(R.id.editorial_million_toggle).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
            assertThat(editorial.findViewById(R.id.editorial_jump_750k).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
            assertThat(editorial.findViewById(R.id.editorial_scrubber).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
            assertThat(editorial.findViewById(R.id.editorial_floating_top).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
        } finally {
            editorialController.pause().stop().destroy();
        }

        final ActivityController<CoastalCinemaActivity> cinemaController =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        try {
            final CoastalCinemaActivity cinema = cinemaController.get();
            assertThat(cinema.findViewById(R.id.cinema_clear_playlist).getVisibility())
                    .isEqualTo(View.GONE);
            assertThat(cinema.<CheckBox>findViewById(R.id.cinema_offline).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
            assertThat(cinema.findViewById(R.id.cinema_seek_15).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
            assertThat(cinema.findViewById(R.id.cinema_seek_30).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
            assertThat(cinema.findViewById(R.id.cinema_flush_seek).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
            assertThat(cinema.findViewById(R.id.cinema_replace_src).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
            assertThat(cinema.findViewById(R.id.cinema_next_page).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
            assertThat(cinema.findViewById(R.id.cinema_simulate_error).getMinimumHeight())
                    .isGreaterThanOrEqualTo(48);
        } finally {
            cinemaController.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void coastalCinemaSavesManualPauseAndSyncsActivePlaylistRowBadge() {
        final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        try {
            final CoastalCinemaActivity activity = controller.get();
            final ListView<CinemaAdapter> list = activity.findViewById(R.id.parchment_view);
            final ActivePlaybackFocusController focus = activity.playbackFocusForTest();
            makeWindowVisible(list);
            focus.evaluateNow();
            shadowOf(Looper.getMainLooper())
                    .idleFor(Duration.ofMillis(PlaybackFocusConfig.DEFAULT_DWELL_MILLIS + 50L));
            focus.evaluateNow();
            shadowOf(Looper.getMainLooper()).idle();

            final int activePos = focus.getActivePosition();
            assertThat(activePos).isNotEqualTo(AdapterView.INVALID_POSITION);
            final View activeRow = findChildForPosition(list, activePos);
            assertThat(activeRow).isNotNull();
            assertThat(activeRow.<TextView>findViewById(R.id.cinema_row_badge).getText().toString())
                    .isEqualTo(activity.getString(R.string.cinema_badge_playing));

            // Pause via media key: both poster and playlist row switch to Paused.
            dispatchKey(activity, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            assertThat(activity.isManuallyPausedForTest()).isTrue();
            assertThat(
                            activity.<TextView>findViewById(R.id.cinema_poster_badge)
                                    .getText()
                                    .toString())
                    .isEqualTo(activity.getString(R.string.cinema_badge_paused));
            assertThat(activeRow.<TextView>findViewById(R.id.cinema_row_badge).getText().toString())
                    .isEqualTo(activity.getString(R.string.cinema_badge_paused));

            // Survives recreation and keeps active row badge Paused.
            controller.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            final CoastalCinemaActivity restored = controller.get();
            assertThat(restored.isManuallyPausedForTest()).isTrue();
            final ListView<CinemaAdapter> restoredList = restored.findViewById(R.id.parchment_view);
            final ActivePlaybackFocusController restoredFocus = restored.playbackFocusForTest();
            makeWindowVisible(restoredList);
            restoredFocus.evaluateNow();
            shadowOf(Looper.getMainLooper())
                    .idleFor(Duration.ofMillis(PlaybackFocusConfig.DEFAULT_DWELL_MILLIS + 50L));
            restoredFocus.evaluateNow();
            shadowOf(Looper.getMainLooper()).idle();
            final int restoredPos = restoredFocus.getActivePosition();
            assertThat(restoredPos).isNotEqualTo(AdapterView.INVALID_POSITION);
            final View restoredRow = findChildForPosition(restoredList, restoredPos);
            assertThat(restoredRow).isNotNull();
            assertThat(
                            restoredRow
                                    .<TextView>findViewById(R.id.cinema_row_badge)
                                    .getText()
                                    .toString())
                    .isEqualTo(restored.getString(R.string.cinema_badge_paused));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void spatialGalleryRestoresCardDeckTouchControllerUndoStackAcrossRecreation() {
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        try {
            final SpatialGalleryActivity activity = controller.get();
            activity.findViewById(R.id.spatial_mode_deck).performClick();
            shadowOf(Looper.getMainLooper()).idle();

            activity.findViewById(R.id.spatial_deck_like).performClick();
            advanceDeck(activity.deckController());
            activity.findViewById(R.id.spatial_deck_nope).performClick();
            advanceDeck(activity.deckController());
            assertThat(activity.deckController().canUndo()).isTrue();
            assertThat(activity.deckController().getDismissedCount()).isEqualTo(2);

            controller.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            final SpatialGalleryActivity restored = controller.get();
            assertThat(restored.deckController().canUndo()).isTrue();
            assertThat(restored.deckController().getDismissedCount()).isEqualTo(2);
            final int remainingBeforeUndo = restored.deckRemainingCount();
            assertThat(restored.deckController().undoLastDismiss()).isNotNull();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(restored.deckRemainingCount()).isEqualTo(remainingBeforeUndo + 1);
            assertThat(restored.deckController().getDismissedCount()).isEqualTo(1);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void tvModeUnwrapsNestedContextWrapperToReadActivityExtra() {
        final Application app = RuntimeEnvironment.getApplication();
        final Intent tvIntent =
                new Intent(app, FieldNoteActivity.class).putExtra(TvMode.EXTRA_TV_MODE, true);
        final ActivityController<FieldNoteActivity> controller =
                Robolectric.buildActivity(FieldNoteActivity.class, tvIntent).setup();
        try {
            final Context wrapped =
                    new ContextThemeWrapper(
                            new ContextThemeWrapper(controller.get(), R.style.AppTheme),
                            R.style.Playground_AlignedLoop);
            assertThat(TvMode.isTelevision(wrapped)).isTrue();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void tvBrowseHomeDetachesAdapterAndGuardsPostDestroyCallbacks() {
        final ActivityController<MenuActivity> controller =
                Robolectric.buildActivity(MenuActivity.class).setup();
        shadowOf(Looper.getMainLooper()).idle();
        final MenuActivity activity = controller.get();
        final TvBrowseHome tvHome = activity.tvHomeForTest();
        assertThat(tvHome).isNotNull();
        final ListView<?> outer = tvHome.outerShelvesForTest();
        final ListView<?> firstRail = outer.getChildAt(0).findViewById(R.id.tv_rail_list);
        final View secondCard = firstRail.getChildAt(1);
        final TextView heroTitle = activity.findViewById(R.id.tv_hero_title);
        final String beforeDestroyTitle = heroTitle.getText().toString();

        controller.pause().stop().destroy();
        assertThat(outer.getAdapter()).isNull();
        assertThat(firstRail.getAdapter()).isNull();

        // Firing the stale card focus listener after destroy must be a safe no-op.
        final View.OnFocusChangeListener listener = secondCard.getOnFocusChangeListener();
        if (listener != null) {
            listener.onFocusChange(secondCard, true);
        }
        assertThat(heroTitle.getText().toString()).isEqualTo(beforeDestroyTitle);
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void archivePrintsExitsMoveModeWhenArchivedAndScrollsOffscreenReorderIntoView() {
        final ActivityController<ArchivePrintsActivity> controller =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final ArchivePrintsActivity activity = controller.get();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);

            // Layout list with a short viewport so later positions are off-screen.
            final int widthSpec = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY);
            final int heightSpec = View.MeasureSpec.makeMeasureSpec(180, View.MeasureSpec.EXACTLY);
            list.measure(widthSpec, heightSpec);
            list.layout(0, 0, 800, 180);
            final int visibleCount = list.getChildCount();
            assertThat(visibleCount).isLessThan(list.getCount());

            final long movedId = list.getItemIdAtPosition(0);
            list.getChildAt(0).findViewById(R.id.archive_toggle).requestFocus();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
            assertThat(activity.isReorderingForTest()).isTrue();

            // Move item 0 past the initial visible viewport.
            final int steps = Math.min(list.getCount() - 1, visibleCount + 2);
            for (int step = 0; step < steps; step++) {
                dispatchKey(activity, KeyEvent.KEYCODE_DPAD_DOWN);
                list.measure(widthSpec, heightSpec);
                list.layout(0, 0, 800, 180);
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertThat(list.getItemIdAtPosition(steps)).isEqualTo(movedId);
            final View movedRow = findChildForPosition(list, steps);
            assertThat(movedRow).isNotNull();
            assertThat(movedRow.hasFocus()).isTrue();

            // Archiving the print currently in Move mode cleanly exits Move mode.
            movedRow.findViewById(R.id.archive_toggle).performClick();
            list.measure(widthSpec, heightSpec);
            list.layout(0, 0, 800, 180);
            final View openedRow = findChildForPosition(list, steps);
            assertThat(openedRow).isNotNull();
            openedRow.findViewById(R.id.archive_confirm).performClick();
            assertThat(activity.isReorderingForTest()).isFalse();
            assertThat(activity.<Button>findViewById(R.id.archive_move_mode).getText().toString())
                    .isEqualTo(activity.getString(R.string.archive_move_mode));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void captureWalkHarnessCloseDefersBitmapRecycleUntilInFlightPixelCopyCompletes() {
        final Application app = RuntimeEnvironment.getApplication();
        final Intent intent =
                new Intent(app, SpatialGalleryActivity.class)
                        .putExtra(CaptureWalkHarness.EXTRA_CAPTURE, "test_race_clip")
                        .putExtra(CaptureWalkHarness.EXTRA_POSITIONS, "0,100");
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class, intent).setup();
        try {
            final SpatialGalleryActivity activity = controller.get();
            final CaptureWalkHarness harness =
                    ReflectionHelpers.getField(activity, "mCaptureHarness");
            assertThat(harness).isNotNull();

            final android.graphics.Bitmap bitmap =
                    android.graphics.Bitmap.createBitmap(
                            16, 16, android.graphics.Bitmap.Config.ARGB_8888);
            ReflectionHelpers.setField(harness, "mFrameBitmap", bitmap);
            ReflectionHelpers.setField(harness, "mCopyInFlight", true);

            // Closing while a PixelCopy is in flight must not recycle the shared bitmap yet.
            harness.close();
            assertThat(bitmap.isRecycled()).isFalse();

            // Completing the in-flight PixelCopy callback after close recycles the bitmap safely.
            ReflectionHelpers.callInstanceMethod(
                    harness,
                    "onPixelCopyCompleted",
                    ReflectionHelpers.ClassParameter.from(int.class, 0),
                    ReflectionHelpers.ClassParameter.from(android.graphics.Bitmap.class, bitmap),
                    ReflectionHelpers.ClassParameter.from(int.class, 0));
            assertThat(bitmap.isRecycled()).isTrue();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    private interface ActivityAssertion<T extends Activity> {
        void check(T activity);
    }

    private static <T extends Activity> void assertNonTvActivityBehavior(
            final Class<T> clazz, final Intent intent, final ActivityAssertion<T> assertion) {
        final ActivityController<T> controller = Robolectric.buildActivity(clazz, intent).setup();
        try {
            final T activity = controller.get();
            assertion.check(activity);
            dispatchKey(activity, KeyEvent.KEYCODE_M);
            dispatchKey(activity, KeyEvent.KEYCODE_MENU);
            assertThat(ShadowDialog.getLatestDialog()).isNull();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    private static void setNonTouchMode(final Activity activity) {
        final View decor = activity.getWindow().getDecorView();
        final Object attachInfo = ReflectionHelpers.getField(decor, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mInTouchMode", false);
        }
        final Object viewRoot = ReflectionHelpers.callInstanceMethod(decor, "getViewRootImpl");
        if (viewRoot != null) {
            try {
                ReflectionHelpers.callInstanceMethod(
                        viewRoot,
                        "ensureTouchModeLocally",
                        ReflectionHelpers.ClassParameter.from(boolean.class, false));
            } catch (final RuntimeException ignored) {
                // Fallback already updated mAttachInfo.mInTouchMode directly.
            }
        }
    }

    private static void makeWindowVisible(final View view) {
        final Object attachment = ReflectionHelpers.getField(view, "mAttachInfo");
        ReflectionHelpers.setField(attachment, "mWindowVisibility", View.VISIBLE);
    }

    private static View findChildForPosition(final ViewGroup parent, final int targetPosition) {
        final mobi.parchment.widget.adapterview.AbstractAdapterView<?, ?> host =
                (mobi.parchment.widget.adapterview.AbstractAdapterView<?, ?>) parent;
        final int count = host.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = host.getChildAt(index);
            if (host.getPositionForView(child) == targetPosition) {
                return child;
            }
        }
        return null;
    }

    private static void dispatchKey(final Activity activity, final int keyCode) {
        final KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
        final KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, keyCode);
        activity.dispatchKeyEvent(down);
        activity.dispatchKeyEvent(up);
    }

    private static void advanceDeck(final CardDeckTouchController controller) {
        for (int step = 0; step < 60 && controller.isAnimating(); step++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        shadowOf(Looper.getMainLooper()).idle();
    }
}
