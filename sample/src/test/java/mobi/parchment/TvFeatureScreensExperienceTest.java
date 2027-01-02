// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static mobi.parchment.TvExperienceTestFixture.assertContentOverscan;
import static mobi.parchment.TvExperienceTestFixture.dispatchKey;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.CinemaClip;
import mobi.parchment.data.Guide;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.host.TvMode;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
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
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
public final class TvFeatureScreensExperienceTest {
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
}
