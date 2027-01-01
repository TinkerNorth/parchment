// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import androidx.test.core.app.ApplicationProvider;
import com.bumptech.glide.Glide;
import java.time.Duration;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.host.TvAudioEngine;
import mobi.parchment.host.TvMode;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;

final class TvExperienceTestFixture {
    private Integer mPreviousSoundEffectsEnabled;

    void setUp() {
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

    void tearDown() {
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

    static void assertContentOverscan(final View screen) {
        final Context context = screen.getContext();
        final int horizontal = TvMode.overscanHorizontalPx(context);
        final int vertical = TvMode.overscanVerticalPx(context);
        assertThat(horizontal).isPositive();
        assertThat(vertical).isPositive();
        assertThat(screen.getPaddingLeft()).isGreaterThanOrEqualTo(horizontal);
        assertThat(screen.getPaddingRight()).isGreaterThanOrEqualTo(horizontal);
        assertThat(screen.getPaddingTop()).isGreaterThanOrEqualTo(vertical);
    }

    static <T extends Activity> void launchWithNoActionBar(
            final Class<T> clazz, final Intent intent) {
        final ActivityController<T> controller = Robolectric.buildActivity(clazz, intent);
        controller.get().setTheme(android.R.style.Theme_Material_NoActionBar);
        controller.setup();
        assertThat(controller.get().getActionBar()).isNull();
        controller.pause().stop().destroy();
    }

    static ActivityController<SpatialGalleryActivity> openSpatialGallery(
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
    static void trackWindowFocus(final Activity activity) {
        final View decor = activity.getWindow().getDecorView();
        shadowOf(activity).setCurrentFocus(decor.findFocus());
        decor.getViewTreeObserver().addOnGlobalFocusChangeListener(new WindowFocus(activity));
    }

    static void dispatchKey(final Activity activity, final int keyCode) {
        final KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
        final KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, keyCode);
        activity.dispatchKeyEvent(down);
        activity.dispatchKeyEvent(up);
    }

    static void dispatchKey(final View view, final int keyCode) {
        final KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
        final KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, keyCode);
        view.dispatchKeyEvent(down);
        view.dispatchKeyEvent(up);
    }

    static void advanceDeck(final CardDeckTouchController controller) {
        for (int step = 0; step < 60 && controller.isAnimating(); step++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        shadowOf(Looper.getMainLooper()).idle();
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
}
