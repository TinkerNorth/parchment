// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static mobi.parchment.TvExperienceTestFixture.dispatchKey;
import static mobi.parchment.TvExperienceTestFixture.openSpatialGallery;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.TvAudioEngine;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.recycling.TideChartsAdapter;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
public final class TvAudioAndMediaExperienceTest {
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
        TideChartsAdapter.clearPixelBuffer();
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
            assertThat(adapter.bufferAllocationCount()).isEqualTo(1);
            recyclingController.get().onTrimMemory(Activity.TRIM_MEMORY_UI_HIDDEN);
        } finally {
            recyclingController.pause().stop().destroy();
        }
    }

    private static void moveBrowseFocus(final ListView<?> rail, final int position) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        final View card = rail.getChildAt(position);
        assertThat(card.isFocused()).isFalse();
        assertThat(card.requestFocus()).isTrue();
        assertThat(rail.getPositionForView(rail.findFocus())).isEqualTo(position);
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
}
