// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.sample;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.core.view.OneShotPreDrawListener;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import mobi.parchment.ArchivePrintsActivity;
import mobi.parchment.CoastalCinemaActivity;
import mobi.parchment.DemoActivity;
import mobi.parchment.DispatchesActivity;
import mobi.parchment.EditorialIssueActivity;
import mobi.parchment.MenuActivity;
import mobi.parchment.ParallaxGalleryActivity;
import mobi.parchment.PrintSelectionActivity;
import mobi.parchment.SpatialGalleryActivity;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.host.TvMode;
import mobi.parchment.playground.Preset;
import mobi.parchment.ui.widget.CropParallaxPolicy;
import mobi.parchment.ui.widget.DepthBackdropDrawable;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.CarouselIndicatorView;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.ParallaxView;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class SampleFlagshipInstrumentedTest {
    private static final long LAUNCH_TIMEOUT_MS = 5_000L;
    private static final long POLL_TIMEOUT_MS = 3_000L;
    private static final long POLL_STEP_MS = 50L;
    private static final long DECK_SETTLE_MS = 350L;
    private static final int EXPECTED_BROWSE_ITEMS = 8;
    private static final int ONE_MILLION = 1_000_000;
    private static final int JUMP_TARGET = 750_000;
    private static final Pattern PIN_COUNT_PATTERN = Pattern.compile("(?i)([0-9]+)\\s+pinned");

    @Test
    public void menuRendersEightTopicsAndLaunchesAllThreeFlagshipActivities() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        try (ActivityScenario<MenuActivity> scenario =
                ActivityScenario.launch(MenuActivity.class)) {
            instrumentation.waitForIdleSync();
            final AtomicInteger topicCount = new AtomicInteger();
            scenario.onActivity(new InspectMenuAction(topicCount));
            assertEquals(EXPECTED_BROWSE_ITEMS, topicCount.get());

            verifyFlagshipLaunch(
                    instrumentation, scenario, R.id.open_spatial, SpatialGalleryActivity.class);
            verifyFlagshipLaunch(
                    instrumentation, scenario, R.id.open_editorial, EditorialIssueActivity.class);
            verifyFlagshipLaunch(
                    instrumentation, scenario, R.id.open_cinema, CoastalCinemaActivity.class);
        }
    }

    @Test
    public void spatialGalleryCyclesAllSevenModesPinsTransformedCardAndRunsDeckControls() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        try (ActivityScenario<SpatialGalleryActivity> scenario =
                ActivityScenario.launch(SpatialGalleryActivity.class)) {
            instrumentation.waitForIdleSync();

            // Verify tapping the Pin button inside a transformed 3D card increments pinned count.
            clickView(scenario, instrumentation, R.id.spatial_mode_cover_flow);
            final String statusBeforePin = readText(scenario, R.id.spatial_status);
            final AtomicBoolean tapped = new AtomicBoolean(false);
            scenario.onActivity(new TapTransformedPinAction(tapped));
            assertTrue("Expected a visible 3D card pin target", tapped.get());
            instrumentation.waitForIdleSync();

            final String statusAfterPin = readText(scenario, R.id.spatial_status);
            final int beforeCount = parsePinCount(statusBeforePin);
            final int afterCount = parsePinCount(statusAfterPin);
            assertTrue("Expected pinned count in status: " + statusBeforePin, beforeCount >= 0);
            assertEquals(beforeCount + 1, afterCount);

            final int[] modes = {
                R.id.spatial_mode_cover_flow,
                R.id.spatial_mode_cylinder,
                R.id.spatial_mode_cube,
                R.id.spatial_mode_book,
                R.id.spatial_mode_accordion,
                R.id.spatial_mode_helix,
                R.id.spatial_mode_deck
            };
            for (final int modeId : modes) {
                clickView(scenario, instrumentation, modeId);
                final String status = readText(scenario, R.id.spatial_status);
                assertFalse(status.isEmpty());
            }

            // Card Deck dismissals (LEFT, RIGHT, UP), Undo, and Reset.
            clickView(scenario, instrumentation, R.id.spatial_deck_nope);
            SystemClock.sleep(DECK_SETTLE_MS);
            instrumentation.waitForIdleSync();

            clickView(scenario, instrumentation, R.id.spatial_deck_like);
            SystemClock.sleep(DECK_SETTLE_MS);
            instrumentation.waitForIdleSync();

            clickView(scenario, instrumentation, R.id.spatial_deck_super);
            SystemClock.sleep(DECK_SETTLE_MS);
            instrumentation.waitForIdleSync();
            assertTrue(readText(scenario, R.id.spatial_status).contains("3 dismissed"));

            clickView(scenario, instrumentation, R.id.spatial_deck_undo);
            instrumentation.waitForIdleSync();
            assertTrue(readText(scenario, R.id.spatial_status).contains("2 dismissed"));

            clickView(scenario, instrumentation, R.id.spatial_deck_reset);
            instrumentation.waitForIdleSync();
            assertTrue(readText(scenario, R.id.spatial_status).contains("0 dismissed"));
        }
    }

    @Test
    public void editorialIssueCollapsesExpandsInsertsPrefaceAndJumpsTo750kInMillionRowMode() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        try (ActivityScenario<EditorialIssueActivity> scenario =
                ActivityScenario.launch(EditorialIssueActivity.class)) {
            instrumentation.waitForIdleSync();

            final AtomicInteger initialCount = new AtomicInteger();
            scenario.onActivity(new InspectEditorialViewsAction(initialCount));
            assertTrue(initialCount.get() > 0);

            // Collapse first chapter header (KEEP_FIRST_ROW_HEADER) and re-expand it.
            final AtomicBoolean headerClicked = new AtomicBoolean(false);
            scenario.onActivity(new ClickFirstChapterHeaderAction(headerClicked));
            assertTrue("Expected visible chapter header row", headerClicked.get());
            instrumentation.waitForIdleSync();

            final int collapsedCount = readAdapterCount(scenario, R.id.parchment_view);
            assertTrue(
                    "Expected row count to decrease on collapse",
                    collapsedCount < initialCount.get());

            headerClicked.set(false);
            scenario.onActivity(new ClickFirstChapterHeaderAction(headerClicked));
            assertTrue("Expected visible collapsed chapter header row", headerClicked.get());
            instrumentation.waitForIdleSync();

            final int expandedCount = readAdapterCount(scenario, R.id.parchment_view);
            assertEquals(initialCount.get(), expandedCount);

            // Insert Preface and verify row count increases.
            clickView(scenario, instrumentation, R.id.editorial_add_preface);
            final int afterPreface = readAdapterCount(scenario, R.id.parchment_view);
            assertTrue(afterPreface > expandedCount);

            // Exercise toggle all and jump feature controls cleanly.
            clickView(scenario, instrumentation, R.id.editorial_toggle_all);
            clickView(scenario, instrumentation, R.id.editorial_toggle_all);
            clickView(scenario, instrumentation, R.id.editorial_jump_feature);

            // Toggle 1,000,000-row survey mode and jump directly to 750,000.
            clickView(scenario, instrumentation, R.id.editorial_million_toggle);
            final int millionCount = readAdapterCount(scenario, R.id.parchment_view);
            assertTrue("Expected >= 1,000,000 rows", millionCount >= ONE_MILLION);

            clickView(scenario, instrumentation, R.id.editorial_jump_750k);
            final int landed = waitForFirstVisiblePosition(scenario, instrumentation, JUMP_TARGET);
            assertEquals(JUMP_TARGET, landed);
        }
    }

    @Test
    public void rapidArchiveCannotRemoveTheNeighborBeforeTheNextFrame()
            throws InterruptedException {
        checkArchiveBurst();
    }

    @Test
    public void choosingSoundAfterAMoveCancelsThePendingArchiveBeforeDraw()
            throws InterruptedException {
        checkArchiveBurst(R.id.tv_sound_toggle);
    }

    @Test
    public void returningToMoveAfterChoosingSoundDoesNotReviveThePendingArchive()
            throws InterruptedException {
        checkArchiveBurst(R.id.tv_sound_toggle, R.id.archive_move_mode);
    }

    private static void checkArchiveBurst(final int... focusChanges) throws InterruptedException {
        final Context context = ApplicationProvider.getApplicationContext();
        final Intent intent = SampleNavigator.intent(context, SampleDestination.ARCHIVE);
        intent.putExtra(TvMode.EXTRA_TV_MODE, true);
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        try (final ActivityScenario<ArchivePrintsActivity> scenario =
                ActivityScenario.launch(intent)) {
            instrumentation.waitForIdleSync();
            final ArchiveBurst burst = new ArchiveBurst(focusChanges);
            scenario.onActivity(burst);
            assertTrue("Archive did not redraw", burst.mDrawn.await(10, TimeUnit.SECONDS));
            instrumentation.waitForIdleSync();
            scenario.onActivity(burst);
        }
    }

    private static final class ArchiveBurst
            implements ActivityScenario.ActivityAction<ArchivePrintsActivity>, Runnable {
        private final int[] mFocusChanges;
        private final CountDownLatch mDrawn = new CountDownLatch(1);
        private long[] mOriginal;

        private ArchiveBurst(final int[] focusChanges) {
            mFocusChanges = focusChanges;
        }

        @Override
        public void run() {
            mDrawn.countDown();
        }

        @Override
        public void perform(final ArchivePrintsActivity activity) {
            final AbstractAdapterView<?, ?> list = activity.findViewById(R.id.parchment_view);
            if (mOriginal == null) {
                assertTrue(list.getAdapter().hasStableIds());
                mOriginal = new long[list.getCount()];
                assertTrue(mOriginal.length > 2);
                for (int index = 0; index < mOriginal.length; index++) {
                    mOriginal[index] = list.getItemIdAtPosition(index);
                }
                final View toggle = list.getChildAt(0).findViewById(R.id.archive_toggle);
                assertTrue(toggle.requestFocusFromTouch());
                press(activity, KeyEvent.KEYCODE_BUTTON_Y);
                press(activity, KeyEvent.KEYCODE_DPAD_DOWN);
                press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
                assertEquals(mOriginal[0], list.getItemIdAtPosition(1));
                for (final int id : mFocusChanges) {
                    assertTrue(activity.findViewById(id).requestFocusFromTouch());
                }
                press(activity, KeyEvent.KEYCODE_BUTTON_X);
                if (mFocusChanges.length == 0) press(activity, KeyEvent.KEYCODE_BUTTON_X);
                OneShotPreDrawListener.add(list, this);
                list.invalidate();
                return;
            }
            if (mFocusChanges.length > 0) {
                final int last = mFocusChanges[mFocusChanges.length - 1];
                assertTrue(activity.findViewById(last).isFocused());
                assertEquals(View.GONE, activity.findViewById(R.id.archive_result).getVisibility());
            } else {
                // Undo could also restore the right order after archiving the wrong later print.
                assertEquals(mOriginal.length - 1, list.getCount());
                for (int index = 0; index < list.getCount(); index++) {
                    assertEquals(mOriginal[index + 1], list.getItemIdAtPosition(index));
                }
                press(activity, KeyEvent.KEYCODE_BUTTON_L1);
            }
            assertEquals(mOriginal.length, list.getCount());
            assertEquals(mOriginal[1], list.getItemIdAtPosition(0));
            assertEquals(mOriginal[0], list.getItemIdAtPosition(1));
            for (int index = 2; index < list.getCount(); index++) {
                assertEquals(mOriginal[index], list.getItemIdAtPosition(index));
            }
        }

        private static void press(final Activity activity, final int code) {
            assertTrue(activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code)));
            assertTrue(activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code)));
        }
    }

    @Test
    public void cinemaMediaKeysKeepPosterAndActiveRowInSyncAcrossRecreation() {
        final Context context = ApplicationProvider.getApplicationContext();
        final Intent intent = SampleNavigator.intent(context, SampleDestination.CINEMA);
        intent.putExtra(TvMode.EXTRA_TV_MODE, true);
        try (ActivityScenario<CoastalCinemaActivity> scenario = ActivityScenario.launch(intent)) {
            awaitPlaybackBadges(scenario, R.string.cinema_badge_playing);
            scenario.onActivity(new CinemaMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE));
            awaitPlaybackBadges(scenario, R.string.cinema_badge_paused);
            scenario.recreate();
            awaitPlaybackBadges(scenario, R.string.cinema_badge_paused);
            scenario.onActivity(new CinemaMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY));
            awaitPlaybackBadges(scenario, R.string.cinema_badge_playing);
        }
    }

    private static void awaitPlaybackBadges(
            final ActivityScenario<CoastalCinemaActivity> scenario, final int badge) {
        final String expected = ApplicationProvider.getApplicationContext().getString(badge);
        final ReadCinemaBadges check = new ReadCinemaBadges(expected);
        final long deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS;
        while (SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity(check);
            if (check.mMatched) {
                return;
            }
            SystemClock.sleep(POLL_STEP_MS);
        }
        throw new AssertionError("Expected poster and matching playlist row to show " + expected);
    }

    private static final class CinemaMediaKey
            implements ActivityScenario.ActivityAction<CoastalCinemaActivity> {
        private final int mKey;

        private CinemaMediaKey(final int key) {
            mKey = key;
        }

        @Override
        public void perform(final CoastalCinemaActivity activity) {
            assertTrue(activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, mKey)));
            assertTrue(activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, mKey)));
        }
    }

    private static final class ReadCinemaBadges
            implements ActivityScenario.ActivityAction<CoastalCinemaActivity> {
        private final String mExpected;
        private boolean mMatched;

        private ReadCinemaBadges(final String expected) {
            mExpected = expected;
        }

        @Override
        public void perform(final CoastalCinemaActivity activity) {
            final TextView poster = activity.findViewById(R.id.cinema_poster_badge);
            final Rect bounds = new Rect();
            if (!poster.isShown()
                    || !poster.getGlobalVisibleRect(bounds)
                    || !mExpected.contentEquals(poster.getText())) {
                return;
            }
            final TextView title = activity.findViewById(R.id.cinema_poster_title);
            final ViewGroup list = activity.findViewById(R.id.parchment_view);
            final String playing = activity.getString(R.string.cinema_badge_playing);
            final String paused = activity.getString(R.string.cinema_badge_paused);
            int activeRows = 0;
            for (int index = 0; index < list.getChildCount(); index++) {
                final View row = list.getChildAt(index);
                final TextView rowTitle = row.findViewById(R.id.cinema_row_title);
                final TextView badge = row.findViewById(R.id.cinema_row_badge);
                if (!badge.isShown() || !badge.getGlobalVisibleRect(bounds)) continue;
                if (playing.contentEquals(badge.getText())
                        || paused.contentEquals(badge.getText())) {
                    activeRows++;
                }
                if (mExpected.contentEquals(badge.getText())
                        && title.getText().toString().contentEquals(rowTitle.getText())) {
                    final TextView meta = row.findViewById(R.id.cinema_row_meta);
                    final View header = activity.findViewById(R.id.cinema_player_header);
                    assertEquals(
                            activity.getString(
                                    R.string.cinema_poster_description, title.getText(), mExpected),
                            header.getContentDescription());
                    assertEquals(
                            activity.getString(
                                    R.string.cinema_row_description,
                                    rowTitle.getText(),
                                    meta.getText(),
                                    mExpected),
                            row.getContentDescription());
                    mMatched = true;
                }
            }
            if (mMatched) assertEquals("Only one visible clip can own playback", 1, activeRows);
        }
    }

    @Test
    public void coastalCinemaDrivesPlaybackFocusSeekCoalescingAndOfflineErrorRecovery() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        try (ActivityScenario<CoastalCinemaActivity> scenario =
                ActivityScenario.launch(CoastalCinemaActivity.class)) {
            instrumentation.waitForIdleSync();

            // Wait for dwell-committed live playback focus winner.
            final String playingBadge =
                    ApplicationProvider.getApplicationContext()
                            .getString(R.string.cinema_badge_playing);
            final boolean becamePlaying =
                    waitForTextEquals(
                            scenario, instrumentation, R.id.cinema_poster_badge, playingBadge);
            assertTrue("Expected active PLAYING focus winner", becamePlaying);
            assertFalse(readText(scenario, R.id.cinema_poster_title).isEmpty());

            // Seek 15s, then 30s, then flush, then replace source.
            clickView(scenario, instrumentation, R.id.cinema_seek_15);
            clickView(scenario, instrumentation, R.id.cinema_seek_30);
            clickView(scenario, instrumentation, R.id.cinema_flush_seek);
            final String flushedTimecode = readText(scenario, R.id.cinema_timecode);
            assertTrue(flushedTimecode.contains("00:30"));

            clickView(scenario, instrumentation, R.id.cinema_seek_15);
            clickView(scenario, instrumentation, R.id.cinema_replace_src);
            final String replacedTimecode = readText(scenario, R.id.cinema_timecode);
            assertTrue(replacedTimecode.contains("00:00"));
            assertTrue(replacedTimecode.contains("gen 1"));

            // Simulate error, retry, then enable offline cache and verify error is bypassed.
            clickView(scenario, instrumentation, R.id.cinema_simulate_error);
            assertEquals(View.VISIBLE, readVisibility(scenario, R.id.cinema_error_panel));
            assertEquals(View.GONE, readVisibility(scenario, R.id.parchment_view));

            clickView(scenario, instrumentation, R.id.cinema_retry);
            assertEquals(View.GONE, readVisibility(scenario, R.id.cinema_error_panel));
            assertEquals(View.VISIBLE, readVisibility(scenario, R.id.parchment_view));

            clickView(scenario, instrumentation, R.id.cinema_offline);
            clickView(scenario, instrumentation, R.id.cinema_simulate_error);
            assertEquals(View.GONE, readVisibility(scenario, R.id.cinema_error_panel));
            assertEquals(View.VISIBLE, readVisibility(scenario, R.id.parchment_view));

            final int beforePage = readAdapterCount(scenario, R.id.parchment_view);
            clickView(scenario, instrumentation, R.id.cinema_next_page);
            assertTrue(readAdapterCount(scenario, R.id.parchment_view) > beforePage);
        }
    }

    @Test
    public void coastalCarouselExercisesIndicatorPresetsVerticalCircularAndAutoPlay() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final Context context = ApplicationProvider.getApplicationContext();
        final Intent intent =
                SampleNavigator.intent(context, SampleDestination.demo(Preset.coastalCarousel));
        try (ActivityScenario<DemoActivity> scenario = ActivityScenario.launch(intent)) {
            instrumentation.waitForIdleSync();
            final AtomicReference<DemoActivity> activityRef = new AtomicReference<>();
            scenario.onActivity(new CaptureActivityAction<DemoActivity>(activityRef));
            final DemoActivity activity = activityRef.get();
            assertNotNull(activity);

            final AtomicInteger pageCount = new AtomicInteger();
            scenario.onActivity(new InspectCarouselIndicatorAction(pageCount));
            assertTrue("Expected indicator page count > 0", pageCount.get() > 0);

            // Switch through CENTERED_HERO, UNCONTAINED, and FULL_SCREEN via preset menu dialog.
            chooseCarouselPreset(
                    instrumentation,
                    scenario,
                    activity,
                    R.string.carousel_preset_centered_hero,
                    MaskedCarouselView.Preset.CENTERED_HERO);
            chooseCarouselPreset(
                    instrumentation,
                    scenario,
                    activity,
                    R.string.carousel_preset_uncontained,
                    MaskedCarouselView.Preset.UNCONTAINED);
            chooseCarouselPreset(
                    instrumentation,
                    scenario,
                    activity,
                    R.string.carousel_preset_full_screen,
                    MaskedCarouselView.Preset.FULL_SCREEN);

            // Toggle vertical, circular, auto-play, indicator style, tap-to-focus, parallax.
            final AtomicBoolean verticalBefore = new AtomicBoolean();
            final AtomicBoolean verticalAfter = new AtomicBoolean();
            scenario.onActivity(new ReadCarouselVerticalAction(verticalBefore));
            invokeMenuAction(instrumentation, activity, R.id.demo_carousel_vertical);
            scenario.onActivity(new ReadCarouselVerticalAction(verticalAfter));
            assertNotEquals(verticalBefore.get(), verticalAfter.get());
            invokeMenuAction(instrumentation, activity, R.id.demo_carousel_vertical);

            final AtomicBoolean circularBefore = new AtomicBoolean();
            final AtomicBoolean circularAfter = new AtomicBoolean();
            scenario.onActivity(new ReadCarouselCircularAction(circularBefore));
            invokeMenuAction(instrumentation, activity, R.id.demo_carousel_circular);
            scenario.onActivity(new ReadCarouselCircularAction(circularAfter));
            assertNotEquals(circularBefore.get(), circularAfter.get());

            invokeMenuAction(instrumentation, activity, R.id.demo_carousel_autoplay);
            SystemClock.sleep(200L);
            instrumentation.waitForIdleSync();
            invokeMenuAction(instrumentation, activity, R.id.demo_carousel_autoplay);

            invokeMenuAction(instrumentation, activity, R.id.demo_carousel_indicator_style);
            invokeMenuAction(instrumentation, activity, R.id.demo_carousel_tap_focus);
            invokeMenuAction(instrumentation, activity, R.id.demo_carousel_parallax);
        }
    }

    @Test
    public void printSelectionDispatchesAndParallaxUpgradesRunCleanlyEndToEnd() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();

        // 1. PrintSelectionActivity: zoom in/out, lasso, hinge menu actions.
        try (ActivityScenario<PrintSelectionActivity> scenario =
                ActivityScenario.launch(PrintSelectionActivity.class)) {
            instrumentation.waitForIdleSync();
            final AtomicReference<PrintSelectionActivity> activityRef = new AtomicReference<>();
            scenario.onActivity(new CaptureActivityAction<PrintSelectionActivity>(activityRef));
            final PrintSelectionActivity activity = activityRef.get();
            assertNotNull(activity);

            invokeMenuAction(instrumentation, activity, R.id.print_selection_zoom_in);
            invokeMenuAction(instrumentation, activity, R.id.print_selection_zoom_out);
            invokeMenuAction(instrumentation, activity, R.id.print_selection_lasso);
            invokeMenuAction(instrumentation, activity, R.id.print_selection_hinge);
            assertTrue(readAdapterCount(scenario, R.id.parchment_view) > 0);
        }

        // 2. DispatchesActivity: prepend anchor menu toggle + older prepend.
        try (ActivityScenario<DispatchesActivity> scenario =
                ActivityScenario.launch(DispatchesActivity.class)) {
            instrumentation.waitForIdleSync();
            final AtomicReference<DispatchesActivity> activityRef = new AtomicReference<>();
            scenario.onActivity(new CaptureActivityAction<DispatchesActivity>(activityRef));
            final DispatchesActivity activity = activityRef.get();
            assertNotNull(activity);

            final int countBefore = waitForPositiveAdapterCount(scenario, instrumentation);
            assertTrue(countBefore > 0);
            invokeMenuAction(instrumentation, activity, R.id.dispatches_anchor_mode);
            clickView(scenario, instrumentation, R.id.dispatches_older);
            final int countAfter = waitForAdapterCountAbove(scenario, instrumentation, countBefore);
            assertTrue(countAfter > countBefore);
        }

        // 3. ParallaxGalleryActivity: opt-in depth backdrop + crop parallax.
        try (ActivityScenario<ParallaxGalleryActivity> scenario =
                ActivityScenario.launch(ParallaxGalleryActivity.class)) {
            instrumentation.waitForIdleSync();
            final AtomicReference<ParallaxGalleryActivity> activityRef = new AtomicReference<>();
            scenario.onActivity(new CaptureActivityAction<ParallaxGalleryActivity>(activityRef));
            final ParallaxGalleryActivity activity = activityRef.get();
            assertNotNull(activity);

            invokeMenuAction(instrumentation, activity, R.id.atlas_depth_backdrop);
            invokeMenuAction(instrumentation, activity, R.id.atlas_crop_parallax);
            scenario.onActivity(new AssertParallaxUpgradesAction(true));

            invokeMenuAction(instrumentation, activity, R.id.atlas_depth_backdrop);
            invokeMenuAction(instrumentation, activity, R.id.atlas_crop_parallax);
            scenario.onActivity(new AssertParallaxUpgradesAction(false));
        }
    }

    private static void chooseCarouselPreset(
            final Instrumentation instrumentation,
            final ActivityScenario<DemoActivity> scenario,
            final DemoActivity activity,
            final int labelResId,
            final MaskedCarouselView.Preset expectedPreset) {
        invokeMenuAction(instrumentation, activity, R.id.demo_carousel_preset);
        onView(withText(labelResId)).inRoot(isDialog()).perform(click());
        instrumentation.waitForIdleSync();
        final AtomicReference<MaskedCarouselView.Preset> actual = new AtomicReference<>();
        scenario.onActivity(new ReadCarouselPresetAction(actual));
        assertEquals(expectedPreset, actual.get());
    }

    private static void invokeMenuAction(
            final Instrumentation instrumentation, final Activity activity, final int menuItemId) {
        assertTrue(
                "Expected menu action to succeed for id " + menuItemId,
                instrumentation.invokeMenuActionSync(activity, menuItemId, 0));
        instrumentation.waitForIdleSync();
    }

    private static <T extends Activity> void verifyFlagshipLaunch(
            final Instrumentation instrumentation,
            final ActivityScenario<MenuActivity> scenario,
            final int cardId,
            final Class<T> targetClass) {
        final Instrumentation.ActivityMonitor monitor =
                instrumentation.addMonitor(targetClass.getName(), null, false);
        try {
            clickView(scenario, instrumentation, cardId);
            final Activity launched =
                    instrumentation.waitForMonitorWithTimeout(monitor, LAUNCH_TIMEOUT_MS);
            assertNotNull("Expected " + targetClass.getSimpleName() + " to launch", launched);
            assertFalse(launched.isFinishing());
            launched.finish();
            instrumentation.waitForIdleSync();
        } finally {
            instrumentation.removeMonitor(monitor);
        }
    }

    private static <T extends Activity> void clickView(
            final ActivityScenario<T> scenario,
            final Instrumentation instrumentation,
            final int viewId) {
        scenario.onActivity(new ClickViewAction<T>(viewId));
        instrumentation.waitForIdleSync();
    }

    private static <T extends Activity> String readText(
            final ActivityScenario<T> scenario, final int viewId) {
        final AtomicReference<String> ref = new AtomicReference<>("");
        scenario.onActivity(new ReadTextAction<T>(viewId, ref));
        return ref.get();
    }

    private static <T extends Activity> int readVisibility(
            final ActivityScenario<T> scenario, final int viewId) {
        final AtomicInteger ref = new AtomicInteger(View.GONE);
        scenario.onActivity(new ReadVisibilityAction<T>(viewId, ref));
        return ref.get();
    }

    private static <T extends Activity> int readAdapterCount(
            final ActivityScenario<T> scenario, final int viewId) {
        final AtomicInteger ref = new AtomicInteger(0);
        scenario.onActivity(new ReadAdapterCountAction<T>(viewId, ref));
        return ref.get();
    }

    private static int waitForFirstVisiblePosition(
            final ActivityScenario<EditorialIssueActivity> scenario,
            final Instrumentation instrumentation,
            final int expectedPosition) {
        final long deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS;
        final AtomicInteger current = new AtomicInteger(-1);
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync();
            scenario.onActivity(new ReadFirstVisibleAction(current));
            if (current.get() == expectedPosition) {
                return current.get();
            }
            SystemClock.sleep(POLL_STEP_MS);
        }
        return current.get();
    }

    private static boolean waitForTextEquals(
            final ActivityScenario<CoastalCinemaActivity> scenario,
            final Instrumentation instrumentation,
            final int viewId,
            final String expected) {
        final long deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS;
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync();
            if (expected.equals(readText(scenario, viewId))) {
                return true;
            }
            SystemClock.sleep(POLL_STEP_MS);
        }
        return expected.equals(readText(scenario, viewId));
    }

    private static int waitForPositiveAdapterCount(
            final ActivityScenario<DispatchesActivity> scenario,
            final Instrumentation instrumentation) {
        final long deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS;
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync();
            final int count = readAdapterCount(scenario, R.id.parchment_view);
            if (count > 0) {
                return count;
            }
            SystemClock.sleep(POLL_STEP_MS);
        }
        return readAdapterCount(scenario, R.id.parchment_view);
    }

    private static int waitForAdapterCountAbove(
            final ActivityScenario<DispatchesActivity> scenario,
            final Instrumentation instrumentation,
            final int baseline) {
        final long deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS;
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync();
            final int count = readAdapterCount(scenario, R.id.parchment_view);
            if (count > baseline) {
                return count;
            }
            SystemClock.sleep(POLL_STEP_MS);
        }
        return readAdapterCount(scenario, R.id.parchment_view);
    }

    private static int parsePinCount(final String status) {
        final Matcher matcher = PIN_COUNT_PATTERN.matcher(status);
        if (matcher.find()) {
            return Integer.parseInt(matcher.group(1));
        }
        return -1;
    }

    private static float[] mapCenterToAncestor(final View target, final View ancestor) {
        final float[] point = new float[] {target.getWidth() * 0.5f, target.getHeight() * 0.5f};
        View current = target;
        while (current != null && current != ancestor) {
            point[0] -= current.getScrollX();
            point[1] -= current.getScrollY();
            final Matrix matrix = current.getMatrix();
            if (matrix != null && !matrix.isIdentity()) {
                matrix.mapPoints(point);
            }
            point[0] += current.getLeft();
            point[1] += current.getTop();
            final ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return point;
    }

    private static boolean isOccludedByHigherSibling(
            final ViewGroup host, final View candidateCard, final float x, final float y) {
        final float candidateZ = candidateCard.getZ();
        final RectF bounds = new RectF();
        final int count = host.getChildCount();
        for (int index = 0; index < count; index++) {
            final View sibling = host.getChildAt(index);
            if (sibling == candidateCard || sibling.getVisibility() != View.VISIBLE) {
                continue;
            }
            if (sibling.getZ() <= candidateZ) {
                continue;
            }
            bounds.set(0f, 0f, sibling.getWidth(), sibling.getHeight());
            final Matrix matrix = sibling.getMatrix();
            if (matrix != null && !matrix.isIdentity()) {
                matrix.mapRect(bounds);
            }
            bounds.offset(sibling.getLeft(), sibling.getTop());
            if (bounds.contains(x, y)) {
                return true;
            }
        }
        return false;
    }

    private static void dispatchTap(final View target, final float x, final float y) {
        final long downTime = SystemClock.uptimeMillis();
        final MotionEvent down =
                MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0);
        final MotionEvent up =
                MotionEvent.obtain(downTime, downTime + 40L, MotionEvent.ACTION_UP, x, y, 0);
        try {
            target.dispatchTouchEvent(down);
            target.dispatchTouchEvent(up);
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    private static final class ClickViewAction<T extends Activity>
            implements ActivityScenario.ActivityAction<T> {
        private final int mViewId;

        private ClickViewAction(final int viewId) {
            mViewId = viewId;
        }

        @Override
        public void perform(final T activity) {
            final View view = activity.findViewById(mViewId);
            assertNotNull("Expected view with id " + mViewId, view);
            view.performClick();
        }
    }

    private static final class ReadTextAction<T extends Activity>
            implements ActivityScenario.ActivityAction<T> {
        private final int mViewId;
        private final AtomicReference<String> mOut;

        private ReadTextAction(final int viewId, final AtomicReference<String> out) {
            mViewId = viewId;
            mOut = out;
        }

        @Override
        public void perform(final T activity) {
            final TextView text = activity.findViewById(mViewId);
            assertNotNull(text);
            mOut.set(text.getText().toString());
        }
    }

    private static final class ReadVisibilityAction<T extends Activity>
            implements ActivityScenario.ActivityAction<T> {
        private final int mViewId;
        private final AtomicInteger mOut;

        private ReadVisibilityAction(final int viewId, final AtomicInteger out) {
            mViewId = viewId;
            mOut = out;
        }

        @Override
        public void perform(final T activity) {
            final View view = activity.findViewById(mViewId);
            assertNotNull(view);
            mOut.set(view.getVisibility());
        }
    }

    private static final class ReadAdapterCountAction<T extends Activity>
            implements ActivityScenario.ActivityAction<T> {
        private final int mViewId;
        private final AtomicInteger mOut;

        private ReadAdapterCountAction(final int viewId, final AtomicInteger out) {
            mViewId = viewId;
            mOut = out;
        }

        @Override
        public void perform(final T activity) {
            final AbstractAdapterView<?, ?> view = activity.findViewById(mViewId);
            assertNotNull(view);
            mOut.set(view.getCount());
        }
    }

    private static final class CaptureActivityAction<T extends Activity>
            implements ActivityScenario.ActivityAction<T> {
        private final AtomicReference<T> mOut;

        private CaptureActivityAction(final AtomicReference<T> out) {
            mOut = out;
        }

        @Override
        public void perform(final T activity) {
            mOut.set(activity);
        }
    }

    private static final class InspectMenuAction
            implements ActivityScenario.ActivityAction<MenuActivity> {
        private final AtomicInteger mTopicCount;

        private InspectMenuAction(final AtomicInteger topicCount) {
            mTopicCount = topicCount;
        }

        @Override
        public void perform(final MenuActivity activity) {
            assertEquals(
                    View.VISIBLE, activity.<View>findViewById(R.id.open_spatial).getVisibility());
            assertEquals(
                    View.VISIBLE, activity.<View>findViewById(R.id.open_editorial).getVisibility());
            assertEquals(
                    View.VISIBLE, activity.<View>findViewById(R.id.open_cinema).getVisibility());
            final ViewGroup items = activity.findViewById(R.id.menu_items);
            assertNotNull(items);
            int browseRows = 0;
            for (int index = 0; index < items.getChildCount(); index++) {
                final View child = items.getChildAt(index);
                if (child.findViewById(R.id.menu_row_title) != null) {
                    browseRows++;
                }
            }
            mTopicCount.set(browseRows);
        }
    }

    private static final class TapTransformedPinAction
            implements ActivityScenario.ActivityAction<SpatialGalleryActivity> {
        private final AtomicBoolean mTapped;

        private TapTransformedPinAction(final AtomicBoolean tapped) {
            mTapped = tapped;
        }

        @Override
        public void perform(final SpatialGalleryActivity activity) {
            final ViewGroup stage = activity.findViewById(R.id.spatial_stage);
            assertNotNull(stage);
            final AbstractAdapterView<?, ?> collection = findAdapterView(stage);
            final ViewGroup host = collection != null ? collection : stage;
            View bestPin = null;
            float bestX = 0f;
            float bestY = 0f;
            boolean foundRotated = false;
            final int count = host.getChildCount();
            for (int index = 0; index < count; index++) {
                final View card = host.getChildAt(index);
                if (card.getVisibility() != View.VISIBLE) {
                    continue;
                }
                final View pin = card.findViewById(R.id.spatial_card_pin);
                if (pin == null
                        || pin.getVisibility() != View.VISIBLE
                        || pin.getWidth() <= 0
                        || pin.getHeight() <= 0) {
                    continue;
                }
                final float[] point = mapCenterToAncestor(pin, host);
                if (point[0] < 0f
                        || point[0] > host.getWidth()
                        || point[1] < 0f
                        || point[1] > host.getHeight()) {
                    continue;
                }
                if (isOccludedByHigherSibling(host, card, point[0], point[1])) {
                    continue;
                }
                final boolean rotated =
                        Math.abs(card.getRotationY()) > 1f
                                || Math.abs(card.getRotationX()) > 1f
                                || Math.abs(card.getRotation()) > 1f;
                if (bestPin == null || (rotated && !foundRotated)) {
                    bestPin = pin;
                    bestX = point[0];
                    bestY = point[1];
                    foundRotated = rotated;
                }
            }
            if (bestPin != null) {
                dispatchTap(host, bestX, bestY);
                mTapped.set(true);
            }
        }

        private static AbstractAdapterView<?, ?> findAdapterView(final View view) {
            if (view instanceof AbstractAdapterView<?, ?>) {
                return (AbstractAdapterView<?, ?>) view;
            }
            if (view instanceof ViewGroup) {
                final ViewGroup group = (ViewGroup) view;
                for (int index = 0; index < group.getChildCount(); index++) {
                    final AbstractAdapterView<?, ?> found =
                            findAdapterView(group.getChildAt(index));
                    if (found != null) {
                        return found;
                    }
                }
            }
            return null;
        }
    }

    private static final class InspectEditorialViewsAction
            implements ActivityScenario.ActivityAction<EditorialIssueActivity> {
        private final AtomicInteger mInitialCount;

        private InspectEditorialViewsAction(final AtomicInteger initialCount) {
            mInitialCount = initialCount;
        }

        @Override
        public void perform(final EditorialIssueActivity activity) {
            assertNotNull(activity.findViewById(R.id.editorial_status));
            assertNotNull(activity.findViewById(R.id.editorial_hero_banner));
            assertNotNull(activity.findViewById(R.id.editorial_floating_bar));
            assertNotNull(activity.findViewById(R.id.editorial_scrubber));
            final AbstractAdapterView<?, ?> list = activity.findViewById(R.id.parchment_view);
            assertNotNull(list);
            mInitialCount.set(list.getCount());
        }
    }

    private static final class ClickFirstChapterHeaderAction
            implements ActivityScenario.ActivityAction<EditorialIssueActivity> {
        private final AtomicBoolean mClicked;

        private ClickFirstChapterHeaderAction(final AtomicBoolean clicked) {
            mClicked = clicked;
        }

        @Override
        public void perform(final EditorialIssueActivity activity) {
            final AbstractAdapterView<?, ?> list = activity.findViewById(R.id.parchment_view);
            assertNotNull(list);
            for (int index = 0; index < list.getChildCount(); index++) {
                final View row = list.getChildAt(index);
                final View headerTitle = row.findViewById(R.id.editorial_chapter_header_title);
                if (headerTitle != null) {
                    if (headerTitle.hasOnClickListeners()) {
                        headerTitle.performClick();
                    } else if (row.hasOnClickListeners()) {
                        row.performClick();
                    } else {
                        final int position = list.getPositionForView(row);
                        final long id = list.getItemIdAtPosition(position);
                        list.performItemClick(row, position, id);
                    }
                    mClicked.set(true);
                    return;
                }
            }
        }
    }

    private static final class ReadFirstVisibleAction
            implements ActivityScenario.ActivityAction<EditorialIssueActivity> {
        private final AtomicInteger mPosition;

        private ReadFirstVisibleAction(final AtomicInteger position) {
            mPosition = position;
        }

        @Override
        public void perform(final EditorialIssueActivity activity) {
            final AbstractAdapterView<?, ?> list = activity.findViewById(R.id.parchment_view);
            assertNotNull(list);
            mPosition.set(list.getFirstVisiblePosition());
        }
    }

    private static final class InspectCarouselIndicatorAction
            implements ActivityScenario.ActivityAction<DemoActivity> {
        private final AtomicInteger mPageCount;

        private InspectCarouselIndicatorAction(final AtomicInteger pageCount) {
            mPageCount = pageCount;
        }

        @Override
        public void perform(final DemoActivity activity) {
            final View indicatorView = activity.findViewById(R.id.carousel_indicator);
            assertNotNull(indicatorView);
            assertTrue(indicatorView instanceof CarouselIndicatorView);
            mPageCount.set(((CarouselIndicatorView) indicatorView).getPageCount());
        }
    }

    private static final class ReadCarouselPresetAction
            implements ActivityScenario.ActivityAction<DemoActivity> {
        private final AtomicReference<MaskedCarouselView.Preset> mOut;

        private ReadCarouselPresetAction(final AtomicReference<MaskedCarouselView.Preset> out) {
            mOut = out;
        }

        @Override
        public void perform(final DemoActivity activity) {
            final MaskedCarouselView<?> carousel = activity.findViewById(R.id.parchment_view);
            assertNotNull(carousel);
            mOut.set(carousel.getPreset());
        }
    }

    private static final class ReadCarouselVerticalAction
            implements ActivityScenario.ActivityAction<DemoActivity> {
        private final AtomicBoolean mOut;

        private ReadCarouselVerticalAction(final AtomicBoolean out) {
            mOut = out;
        }

        @Override
        public void perform(final DemoActivity activity) {
            final MaskedCarouselView<?> carousel = activity.findViewById(R.id.parchment_view);
            assertNotNull(carousel);
            mOut.set(carousel.isVertical());
        }
    }

    private static final class ReadCarouselCircularAction
            implements ActivityScenario.ActivityAction<DemoActivity> {
        private final AtomicBoolean mOut;

        private ReadCarouselCircularAction(final AtomicBoolean out) {
            mOut = out;
        }

        @Override
        public void perform(final DemoActivity activity) {
            final MaskedCarouselView<?> carousel = activity.findViewById(R.id.parchment_view);
            assertNotNull(carousel);
            mOut.set(carousel.isCircularScroll());
        }
    }

    private static final class AssertParallaxUpgradesAction
            implements ActivityScenario.ActivityAction<ParallaxGalleryActivity> {
        private final boolean mExpectedEnabled;

        private AssertParallaxUpgradesAction(final boolean expectedEnabled) {
            mExpectedEnabled = expectedEnabled;
        }

        @Override
        public void perform(final ParallaxGalleryActivity activity) {
            final FrameLayout stage = activity.findViewById(R.id.atlas_stage);
            assertNotNull(stage);
            assertTrue(stage.getChildAt(0) instanceof ParallaxView);
            final AbstractAdapterView<?, ?> background =
                    activity.findViewById(R.id.atlas_background);
            assertNotNull(background);
            if (mExpectedEnabled) {
                assertTrue(stage.getBackground() instanceof DepthBackdropDrawable);
                assertTrue(background.getItemMotionPolicy() instanceof CropParallaxPolicy);
            } else {
                assertFalse(stage.getBackground() instanceof DepthBackdropDrawable);
                assertNull(background.getItemMotionPolicy());
            }
        }
    }
}
