// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.app.UiModeManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.media.SoundPool;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.sample.R;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowSoundPool;
import org.robolectric.shadows.ShadowUIModeManager;

@RunWith(RobolectricTestRunner.class)
public final class TvHostAndAudioTest {

    @Before
    public void resetOverrides() {
        TvMode.setOverrideForTest(null);
        RecordingSoundPoolShadow.reset();
    }

    @After
    public void tearDownOverrides() {
        TvMode.setOverrideForTest(null);
        RecordingSoundPoolShadow.reset();
    }

    @Test
    public void tvModeDetectionCoversNullOverrideIntentUnwrapUiModeManagerAndLeanback() {
        final Application app = ApplicationProvider.getApplicationContext();
        assertThat(TvMode.isTelevision(null)).isFalse();

        TvMode.setOverrideForTest(Boolean.TRUE);
        assertThat(TvMode.isTelevision(null)).isTrue();
        TvMode.setOverrideForTest(Boolean.FALSE);
        assertThat(TvMode.isTelevision(app)).isFalse();
        TvMode.setOverrideForTest(null);

        // Non-activity context falls through hostActivity() cleanly.
        assertThat(TvMode.isTelevision(new ContextWrapper(app))).isFalse();

        // Wrapped Activity intent extra wins over config/system features.
        final Intent forcedOn =
                new Intent(app, Activity.class).putExtra(TvMode.EXTRA_TV_MODE, true);
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class, forcedOn).setup()) {
            final Context wrapped = new ContextThemeWrapper(controller.get(), R.style.AppTheme);
            assertThat(TvMode.isTelevision(wrapped)).isTrue();

            controller.get().setIntent(new Intent().putExtra(TvMode.EXTRA_TV_MODE, false));
            assertThat(TvMode.isTelevision(wrapped)).isFalse();

            // Null intent on Activity falls through to UiModeManager / Leanback checks.
            controller.get().setIntent(null);
            assertThat(TvMode.isTelevision(wrapped)).isFalse();
        }

        // UiModeManager reporting television mode triggers TV detection.
        final UiModeManager uiMode = (UiModeManager) app.getSystemService(Context.UI_MODE_SERVICE);
        final ShadowUIModeManager shadowUiMode = shadowOf(uiMode);
        shadowUiMode.setCurrentModeType(Configuration.UI_MODE_TYPE_TELEVISION);
        assertThat(TvMode.isTelevision(app)).isTrue();
        shadowUiMode.setCurrentModeType(Configuration.UI_MODE_TYPE_NORMAL);
        assertThat(TvMode.isTelevision(app)).isFalse();

        // PackageManager FEATURE_LEANBACK triggers TV detection.
        shadowOf(app.getPackageManager()).setSystemFeature(PackageManager.FEATURE_LEANBACK, true);
        assertThat(TvMode.isTelevision(app)).isTrue();
        shadowOf(app.getPackageManager()).setSystemFeature(PackageManager.FEATURE_LEANBACK, false);
        assertThat(TvMode.isTelevision(app)).isFalse();
    }

    @Test
    public void tvModeConfirmKeysAndOverscanPaddingRespectNonTvAndTvModes() {
        assertThat(TvMode.isConfirmKey(KeyEvent.KEYCODE_DPAD_CENTER)).isTrue();
        assertThat(TvMode.isConfirmKey(KeyEvent.KEYCODE_ENTER)).isTrue();
        assertThat(TvMode.isConfirmKey(KeyEvent.KEYCODE_NUMPAD_ENTER)).isTrue();
        assertThat(TvMode.isConfirmKey(KeyEvent.KEYCODE_BUTTON_A)).isTrue();
        assertThat(TvMode.isConfirmKey(KeyEvent.KEYCODE_DPAD_UP)).isFalse();

        final Application app = ApplicationProvider.getApplicationContext();
        assertThat(TvMode.overscanHorizontalPx(app)).isZero();
        assertThat(TvMode.overscanVerticalPx(app)).isZero();

        final View view = new View(app);
        view.setPadding(4, 6, 8, 10);
        TvMode.applyHorizontalOverscanPadding(view);
        TvMode.applyTopAndHorizontalOverscanPadding(view);
        assertThat(view.getPaddingLeft()).isEqualTo(4);
        assertThat(view.getPaddingTop()).isEqualTo(6);
        assertThat(view.getPaddingRight()).isEqualTo(8);
        assertThat(view.getPaddingBottom()).isEqualTo(10);

        TvMode.setOverrideForTest(Boolean.TRUE);
        final int overscanH = TvMode.overscanHorizontalPx(app);
        final int overscanV = TvMode.overscanVerticalPx(app);
        assertThat(overscanH).isPositive();
        assertThat(overscanV).isPositive();
        TvMode.applyHorizontalOverscanPadding(view);
        assertThat(view.getPaddingLeft()).isEqualTo(overscanH);
        assertThat(view.getPaddingRight()).isEqualTo(overscanH);
        assertThat(view.getPaddingTop()).isEqualTo(6);
        TvMode.applyTopAndHorizontalOverscanPadding(view);
        assertThat(view.getPaddingTop()).isEqualTo(overscanV);
        assertThat(view.getPaddingBottom()).isEqualTo(10);
    }

    @Test
    @Config(shadows = RecordingSoundPoolShadow.class)
    public void tvAudioEngineHandlesSoundLoadCallbacksThrottleAllEarconsAndRelease() {
        final Application app = ApplicationProvider.getApplicationContext();
        app.getSharedPreferences(TvAudioEngine.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit();
        final TvAudioEngine engine = new TvAudioEngine(app);
        final CountingAudioListener listener = new CountingAudioListener();
        engine.addListener(listener);

        // setUserEnabled with unchanged value is a no-op.
        engine.setUserEnabled(true);
        assertThat(listener.mChanges).isZero();

        // Start screen loads all 6 earcons.
        engine.startScreen();
        assertThat(engine.isActive()).isTrue();
        assertThat(RecordingSoundPoolShadow.sLastShadow).isNotNull();
        assertThat(RecordingSoundPoolShadow.sLastListener).isNotNull();

        // Unloaded sound returns without playing.
        engine.playSelectChime();
        assertThat(engine.getPlayCountForTest()).isZero();

        // Failed status (non-zero) and unknown sample id do not mark slots loaded.
        RecordingSoundPoolShadow.sLastShadow.notifyResourceLoaded(R.raw.earcon_select_chime, false);
        RecordingSoundPoolShadow.sLastListener.onLoadComplete(null, 99_999, 0);
        engine.playSelectChime();
        assertThat(engine.getPlayCountForTest()).isZero();

        // Successful load callbacks unlock each earcon.
        RecordingSoundPoolShadow.sLastShadow.notifyResourceLoaded(R.raw.earcon_focus_tick, true);
        RecordingSoundPoolShadow.sLastShadow.notifyResourceLoaded(R.raw.earcon_select_chime, true);
        RecordingSoundPoolShadow.sLastShadow.notifyResourceLoaded(R.raw.earcon_deck_like, true);
        RecordingSoundPoolShadow.sLastShadow.notifyResourceLoaded(R.raw.earcon_deck_nope, true);
        RecordingSoundPoolShadow.sLastShadow.notifyResourceLoaded(R.raw.earcon_deck_super, true);
        RecordingSoundPoolShadow.sLastShadow.notifyResourceLoaded(R.raw.earcon_deck_undo, true);

        // Focus tick enforces debounce window (second immediate tick is suppressed).
        SystemClock.setCurrentTimeMillis(10_000L);
        engine.playFocusTick();
        engine.playFocusTick();
        assertThat(engine.getPlayCountForTest()).isEqualTo(1);

        engine.playSelectChime();
        engine.playDeckLike();
        engine.playDeckNope();
        engine.playDeckSuper();
        engine.playDeckUndo();
        assertThat(engine.getPlayCountForTest()).isEqualTo(6);

        // Stop & restart pauses and resumes existing SoundPool.
        engine.stopScreen();
        assertThat(engine.isActive()).isFalse();
        engine.startScreen();
        assertThat(engine.isActive()).isTrue();

        // Release clears pool and ignores late onLoadComplete callbacks.
        final SoundPool.OnLoadCompleteListener capturedListener =
                RecordingSoundPoolShadow.sLastListener;
        engine.removeListener(listener);
        assertThat(engine.isReleased()).isTrue();
        assertThat(engine.isActive()).isFalse();
        capturedListener.onLoadComplete(null, 1, 0);
        engine.playSelectChime();
        assertThat(engine.getPlayCountForTest()).isEqualTo(6);
    }

    @Test
    public void sampleTvHostHandlesHiddenChromeCustomHintRepeatKeysAndIdempotentLifecycle() {
        final Application app = ApplicationProvider.getApplicationContext();
        final TvAudioEngine engine = new TvAudioEngine(app);
        final SampleTvHost host = new SampleTvHost(engine);

        // Before attach: onSoundToggle is a no-op, onAudioStateChanged does not crash.
        host.onSoundToggle();
        host.onAudioStateChanged();
        assertThat(engine.isUserEnabled()).isTrue();

        // Attach with hideChrome = true skips hint bar inflation.
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = controller.get();
            final ViewGroup scaffold =
                    (ViewGroup)
                            LayoutInflater.from(activity)
                                    .inflate(R.layout.sample_screen_scaffold, null, false);
            host.attach(scaffold, true);
            host.setHint("Hidden bar hint");
            final View content = scaffold.findViewById(R.id.sample_content);
            host.applyContentOverscan(content);

            // Idempotent start and stop calls.
            host.onStart();
            host.onStart();
            host.onStop();
            host.onStop();

            // Sound key handling for text editor, repeat press, and first press.
            final EditText editor = new EditText(activity);
            assertThat(host.handleSoundKey(editor, 0)).isFalse();
            assertThat(host.handleSoundKey(null, 1)).isTrue();
            assertThat(engine.isUserEnabled()).isTrue();
            assertThat(host.handleSoundKey(null, 0)).isTrue();
            assertThat(engine.isUserEnabled()).isFalse();

            host.detach();
            assertThat(engine.isReleased()).isTrue();
        }
    }

    private static final class CountingAudioListener implements TvAudioEngine.Listener {
        private int mChanges;

        @Override
        public void onAudioStateChanged() {
            mChanges++;
        }
    }

    @Implements(SoundPool.class)
    public static final class RecordingSoundPoolShadow extends ShadowSoundPool {
        static RecordingSoundPoolShadow sLastShadow;
        static SoundPool.OnLoadCompleteListener sLastListener;

        static void reset() {
            sLastShadow = null;
            sLastListener = null;
        }

        @Override
        @Implementation
        protected void setOnLoadCompleteListener(final SoundPool.OnLoadCompleteListener listener) {
            super.setOnLoadCompleteListener(listener);
            if (listener != null) {
                sLastShadow = this;
                sLastListener = listener;
            }
        }

        @Override
        @Implementation
        protected int load(final Context context, final int resId, final int priority) {
            sLastShadow = this;
            return super.load(context, resId, priority);
        }
    }
}
