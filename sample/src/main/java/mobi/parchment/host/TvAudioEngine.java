// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.SystemClock;
import android.provider.Settings;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.domain.tv.TvAudioPolicy;
import mobi.parchment.sample.R;

/** Application-scoped TV earcons. The first enabled, visible screen loads the sounds. */
public final class TvAudioEngine {
    public static final String PREFS_NAME = "parchment_tv_prefs";
    static final String KEY_SOUND_ENABLED = "tv_sound_enabled";

    private static final int MAX_STREAMS = 4;
    private static final float FOCUS_TICK_VOLUME = 0.38f;
    private static final float SELECT_CHIME_VOLUME = 0.55f;
    private static final float DECK_CUE_VOLUME = 0.60f;

    private static final int SOUND_FOCUS_TICK = 0;
    private static final int SOUND_SELECT_CHIME = 1;
    private static final int SOUND_DECK_LIKE = 2;
    private static final int SOUND_DECK_NOPE = 3;
    private static final int SOUND_DECK_SUPER = 4;
    private static final int SOUND_DECK_UNDO = 5;
    private static final int SOUND_COUNT = 6;

    interface Listener {
        void onAudioStateChanged();
    }

    private final Context mAppContext;
    private final SharedPreferences mPrefs;
    private final AudioAttributes mAudioAttributes;
    private final int[] mSoundIds = new int[SOUND_COUNT];
    private final boolean[] mLoaded = new boolean[SOUND_COUNT];
    private final List<Listener> mListeners = new ArrayList<>();
    private final TvAudioPolicy mPolicy;
    @Nullable private SoundPool mSoundPool;
    private boolean mReleased;
    private int mPlayCountForTest;

    TvAudioEngine(final Context application) {
        mAppContext = application;
        mPrefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        final boolean enabled = mPrefs.getBoolean(KEY_SOUND_ENABLED, true);
        mPolicy = new TvAudioPolicy(enabled, readSystemSoundEffectsEnabled(application));
        mAudioAttributes =
                new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
    }

    private void loadSounds() {
        mSoundPool =
                new SoundPool.Builder()
                        .setMaxStreams(MAX_STREAMS)
                        .setAudioAttributes(mAudioAttributes)
                        .build();
        mSoundPool.setOnLoadCompleteListener(new LoadCompleteListener(this));
        mSoundIds[SOUND_FOCUS_TICK] = mSoundPool.load(mAppContext, R.raw.earcon_focus_tick, 1);
        mSoundIds[SOUND_SELECT_CHIME] = mSoundPool.load(mAppContext, R.raw.earcon_select_chime, 1);
        mSoundIds[SOUND_DECK_LIKE] = mSoundPool.load(mAppContext, R.raw.earcon_deck_like, 1);
        mSoundIds[SOUND_DECK_NOPE] = mSoundPool.load(mAppContext, R.raw.earcon_deck_nope, 1);
        mSoundIds[SOUND_DECK_SUPER] = mSoundPool.load(mAppContext, R.raw.earcon_deck_super, 1);
        mSoundIds[SOUND_DECK_UNDO] = mSoundPool.load(mAppContext, R.raw.earcon_deck_undo, 1);
    }

    void addListener(final Listener listener) {
        mListeners.add(listener);
    }

    void removeListener(final Listener listener) {
        mListeners.remove(listener);
        if (mListeners.isEmpty()) {
            mReleased = true;
            if (mSoundPool != null) {
                mSoundPool.setOnLoadCompleteListener(null);
                mSoundPool.release();
                mSoundPool = null;
            }
        }
    }

    void startScreen() {
        mPolicy.startScreen();
        syncPlayback();
    }

    void stopScreen() {
        mPolicy.stopScreen();
        syncPlayback();
    }

    void refreshSystemSetting() {
        mPolicy.setSystemEnabled(readSystemSoundEffectsEnabled(mAppContext));
        syncPlayback();
    }

    private void syncPlayback() {
        if (isActive()) {
            if (mSoundPool == null) {
                loadSounds();
            } else {
                mSoundPool.autoResume();
            }
        } else if (mSoundPool != null) {
            mSoundPool.autoPause();
        }
        for (final Listener listener : mListeners) {
            listener.onAudioStateChanged();
        }
    }

    public boolean isUserEnabled() {
        return mPolicy.isUserEnabled();
    }

    public boolean isSystemSoundEffectsEnabled() {
        return mPolicy.isSystemEnabled();
    }

    public boolean isActive() {
        return !mReleased && mPolicy.isActive();
    }

    public boolean isReleased() {
        return mReleased;
    }

    @NonNull
    public AudioAttributes getAudioAttributes() {
        return mAudioAttributes;
    }

    public void setUserEnabled(final boolean enabled) {
        if (isUserEnabled() == enabled) {
            return;
        }
        mPolicy.setUserEnabled(enabled);
        mPrefs.edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply();
        syncPlayback();
    }

    public void playFocusTick() {
        final long now = SystemClock.uptimeMillis();
        if (!mPolicy.canTick(now)) {
            return;
        }
        if (playInternal(SOUND_FOCUS_TICK, FOCUS_TICK_VOLUME)) {
            mPolicy.recordTick(now);
        }
    }

    public void playSelectChime() {
        playInternal(SOUND_SELECT_CHIME, SELECT_CHIME_VOLUME);
    }

    public void playDeckLike() {
        playInternal(SOUND_DECK_LIKE, DECK_CUE_VOLUME);
    }

    public void playDeckNope() {
        playInternal(SOUND_DECK_NOPE, DECK_CUE_VOLUME);
    }

    public void playDeckSuper() {
        playInternal(SOUND_DECK_SUPER, DECK_CUE_VOLUME);
    }

    public void playDeckUndo() {
        playInternal(SOUND_DECK_UNDO, DECK_CUE_VOLUME);
    }

    public int getPlayCountForTest() {
        return mPlayCountForTest;
    }

    public void markAllLoadedForTest() {
        for (int index = 0; index < SOUND_COUNT; index++) {
            mLoaded[index] = true;
        }
    }

    private boolean playInternal(final int slot, final float volume) {
        if (!isActive() || mSoundPool == null || !mLoaded[slot]) {
            return false;
        }
        final int soundId = mSoundIds[slot];
        if (soundId <= 0) {
            return false;
        }
        mSoundPool.play(soundId, volume, volume, 1, 0, 1.0f);
        mPlayCountForTest++;
        return true;
    }

    private void onSoundLoaded(final int sampleId, final int status) {
        if (status != 0 || mReleased) {
            return;
        }
        for (int index = 0; index < SOUND_COUNT; index++) {
            if (mSoundIds[index] == sampleId) {
                mLoaded[index] = true;
                return;
            }
        }
    }

    private static boolean readSystemSoundEffectsEnabled(final Context context) {
        return Settings.System.getInt(
                        context.getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, 1)
                != 0;
    }

    private static final class LoadCompleteListener implements SoundPool.OnLoadCompleteListener {
        private final TvAudioEngine mOwner;

        private LoadCompleteListener(final TvAudioEngine owner) {
            mOwner = owner;
        }

        @Override
        public void onLoadComplete(
                final SoundPool soundPool, final int sampleId, final int status) {
            mOwner.onSoundLoaded(sampleId, status);
        }
    }
}
